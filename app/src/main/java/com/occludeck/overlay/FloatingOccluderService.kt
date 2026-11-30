package com.occludeck.overlay

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.occludeck.MainActivity
import com.occludeck.OccluDeckApplication
import com.occludeck.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Foreground Service managing the floating OccluDeck assistant ball, quick-action menu,
 * MediaProjection screenshot capture, and the Mini Occluder Tab that floats over PDF apps.
 */
class FloatingOccluderService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var windowManager: WindowManager
    private lateinit var projectionManager: MediaProjectionManager

    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureWidth = 0
    private var captureHeight = 0
    private var captureDensityDpi = 0

    @Volatile
    private var acceptFreshFrames = false

    @Volatile
    private var pendingCaptureDeferred: CompletableDeferred<Bitmap?>? = null

    @Volatile
    private var lastCleanBitmap: Bitmap? = null
    private val bitmapLock = Any()

    private var ballView: View? = null
    private var ballParams: WindowManager.LayoutParams? = null
    private var pendingCountBadge: TextView? = null

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var miniTabView: View? = null
    private var miniTabController: FloatingMiniTabController? = null

    private var isCapturing = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            mainHandler.post {
                teardownVirtualDisplayOnly()
                mediaProjection = null
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        captureThread = HandlerThread("OccluDeckCaptureThread").apply { start() }
        captureHandler = Handler(captureThread!!.looper)

        createNotificationChannel()
        _isRunning.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Overlay permission is required for the floating assistant.", Toast.LENGTH_SHORT).show()
            stopSelf()
            return START_NOT_STICKY
        }

        val safeIntent = intent ?: run {
            if (mediaProjection == null) {
                stopSelf()
                return START_NOT_STICKY
            }
            return START_STICKY
        }

        when (safeIntent.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_ANKI_PERMISSION_RESULT -> {
                val granted = safeIntent.getBooleanExtra(EXTRA_ANKI_PERMISSION_GRANTED, false)
                if (granted) {
                    miniTabController?.retryPendingAnkiPush()
                } else {
                    Toast.makeText(
                        this,
                        "AnkiDroid permission is required to push cards into Occluder Droid.",
                        Toast.LENGTH_LONG
                    ).show()
                }
                return START_STICKY
            }

            ACTION_START, ACTION_REFRESH_PROJECTION_AND_CAPTURE -> {
                val entitlement = (application as OccluDeckApplication).container.entitlementRepository.refreshState()
                if (!entitlement.hasAssistantAccess) {
                    Toast.makeText(
                        this,
                        "Your 3-day free trial has ended. Subscribe to OccluDeck Pro to use the Floating Assistant.",
                        Toast.LENGTH_LONG
                    ).show()
                    stopSelf()
                    return START_NOT_STICKY
                }

                val resultCode = safeIntent.getIntExtra(EXTRA_PROJECTION_RESULT_CODE, Activity.RESULT_CANCELED)
                val projectionData = IntentCompat.getParcelableExtra(
                    safeIntent,
                    EXTRA_PROJECTION_DATA,
                    Intent::class.java
                )

                if (resultCode != Activity.RESULT_OK || projectionData == null) {
                    if (mediaProjection == null) {
                        stopSelf()
                        return START_NOT_STICKY
                    }
                } else {
                    startAsMediaProjectionForeground()
                    if (!initMediaProjection(resultCode, projectionData)) {
                        Toast.makeText(
                            this,
                            "Screen capture permission could not be started. Please try again.",
                            Toast.LENGTH_SHORT
                        ).show()
                        stopSelf()
                        return START_NOT_STICKY
                    }
                }

                ensureAssistantBallShown()
                refreshPendingCountBadge()

                if (safeIntent.action == ACTION_REFRESH_PROJECTION_AND_CAPTURE) {
                    mainHandler.postDelayed({ captureScreenshotAndOpenMiniTab() }, 180L)
                }
            }
        }
        return START_STICKY
    }

    private fun startAsMediaProjectionForeground() {
        val notification = buildForegroundNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildForegroundNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, FloatingOccluderService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("OccluDeck Floating Assistant")
            .setContentText("Tap the floating ball over any PDF to capture & occlude.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPendingIntent)
            .addAction(0, "Stop Assistant", stopPendingIntent)
            .build()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Floating PDF Occluder",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the OccluDeck assistant ball floating while reading PDFs."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun initMediaProjection(resultCode: Int, data: Intent): Boolean {
        teardownProjectionCompletely()

        val projection = projectionManager.getMediaProjection(resultCode, data) ?: return false
        projection.registerCallback(projectionCallback, mainHandler)
        mediaProjection = projection

        val (w, h, dpi) = currentScreenMetrics()
        captureWidth = w
        captureHeight = h
        captureDensityDpi = dpi

        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ imgReader ->
            val image = runCatching { imgReader.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                if (acceptFreshFrames || pendingCaptureDeferred != null) {
                    val bmp = imageToBitmap(image, w, h)
                    if (bmp != null) {
                        val deferred = pendingCaptureDeferred
                        if (acceptFreshFrames && deferred != null && !deferred.isCompleted) {
                            deferred.complete(bmp)
                        } else {
                            synchronized(bitmapLock) {
                                lastCleanBitmap?.recycle()
                                lastCleanBitmap = bmp
                            }
                        }
                    }
                }
            } finally {
                image.close()
            }
        }, captureHandler)
        imageReader = reader

        virtualDisplay = projection.createVirtualDisplay(
            "OccluDeckPdfCapture",
            w,
            h,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            captureHandler
        )
        return true
    }

    private fun currentScreenMetrics(): Triple<Int, Int, Int> {
        val dpi = resources.configuration.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            Triple(bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1), dpi)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels.coerceAtLeast(1), metrics.heightPixels.coerceAtLeast(1), metrics.densityDpi)
        }
    }

    private fun imageToBitmap(image: Image, targetW: Int, targetH: Int): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        if (pixelStride <= 0) return null
        val rowPadding = rowStride - pixelStride * targetW
        val paddedWidth = targetW + rowPadding / pixelStride
        val raw = Bitmap.createBitmap(paddedWidth, targetH, Bitmap.Config.ARGB_8888)
        raw.copyPixelsFromBuffer(buffer)
        return if (rowPadding == 0) {
            raw
        } else {
            Bitmap.createBitmap(raw, 0, 0, targetW, targetH).also {
                raw.recycle()
            }
        }
    }

    private fun ensureAssistantBallShown() {
        if (ballView != null) {
            ballView?.visibility = View.VISIBLE
            return
        }

        val density = resources.displayMetrics.density
        val ballSizePx = (58 * density).toInt()
        val (screenW, screenH, _) = currentScreenMetrics()

        val container = FrameLayout(this)

        val orbView = AssistantOrbView(this).apply {
            layoutParams = FrameLayout.LayoutParams(ballSizePx, ballSizePx)
            elevation = 10f * density
        }
        container.addView(orbView)

        val badge = TextView(this).apply {
            textSize = 10f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#0D9488"))
                setStroke((1.5f * density).toInt(), Color.WHITE)
            }
            val size = (20 * density).toInt()
            layoutParams = FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.END)
        }
        container.addView(badge)
        pendingCountBadge = badge

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenW - ballSizePx - (12 * density).toInt()).coerceAtLeast(0)
            y = (screenH * 0.42f).toInt()
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        var initialX = 0
        var initialY = 0
        var downRawX = 0f
        var downRawY = 0f
        var isDragging = false

        container.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    isDragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!isDragging && hypot(dx, dy) > touchSlop) {
                        isDragging = true
                        dismissBubble()
                    }
                    if (isDragging) {
                        val (curW, curH, _) = currentScreenMetrics()
                        val minY = (40 * density).toInt()
                        val maxY = (curH - ballSizePx - minY).coerceAtLeast(minY)
                        params.x = (initialX + dx.toInt()).coerceIn(0, (curW - ballSizePx).coerceAtLeast(0))
                        params.y = (initialY + dy.toInt()).coerceIn(minY, maxY)
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        val (curW, _, _) = currentScreenMetrics()
                        val marginPx = (10 * density).toInt()
                        params.x = if (params.x + ballSizePx / 2 < curW / 2) {
                            marginPx
                        } else {
                            (curW - ballSizePx - marginPx).coerceAtLeast(0)
                        }
                        runCatching { windowManager.updateViewLayout(container, params) }
                    } else {
                        toggleQuickActionBubble()
                    }
                    true
                }

                else -> false
            }
        }

        ballView = container
        ballParams = params
        windowManager.addView(container, params)
    }

    private fun refreshPendingCountBadge() {
        val badge = pendingCountBadge ?: return
        val repo = (application as OccluDeckApplication).container.projectRepository
        serviceScope.launch {
            val pendingCount = runCatching {
                repo.loadAllProjects().count { it.isPendingAnkiPush }
            }.getOrDefault(0)
            if (pendingCount > 0) {
                badge.text = if (pendingCount > 9) "9+" else pendingCount.toString()
                badge.visibility = View.VISIBLE
            } else {
                badge.visibility = View.GONE
            }
        }
    }

    private fun toggleQuickActionBubble() {
        val entitlement = (application as OccluDeckApplication).container.entitlementRepository.refreshState()
        if (!entitlement.hasAssistantAccess) {
            dismissBubble()
            Toast.makeText(
                this,
                "Your 3-day free trial has ended. Subscribe to OccluDeck Pro to continue.",
                Toast.LENGTH_LONG
            ).show()
            stopSelf()
            return
        }
        if (bubbleView != null) {
            dismissBubble()
            return
        }
        val bParams = ballParams ?: return
        val density = resources.displayMetrics.density
        val (screenW, _, _) = currentScreenMetrics()
        val dp = { v: Int -> (v * density).toInt() }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 16f * density
                setStroke((1.2f * density).toInt(), Color.parseColor("#CBD5E1"))
            }
            elevation = 12f * density
        }

        val header = TextView(this).apply {
            text = "OccluDeck PDF Tool"
            textSize = 13f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.parseColor("#0F172A"))
            setPadding(0, 0, 0, dp(8))
        }
        card.addView(header)

        val screenshotBtn = makeBubbleButton("Take Screenshot", "#0F5B94", "#FFFFFF") {
            dismissBubble()
            captureScreenshotAndOpenMiniTab()
        }
        card.addView(screenshotBtn, LinearLayout.LayoutParams(dp(172), dp(42)).apply {
            bottomMargin = dp(6)
        })

        val openAppBtn = makeBubbleButton("Open OccluDeck App", "#EEF2F7", "#0F172A") {
            dismissBubble()
            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(openIntent)
        }
        card.addView(openAppBtn, LinearLayout.LayoutParams(dp(172), dp(40)).apply {
            bottomMargin = dp(6)
        })

        val stopBtn = makeBubbleButton("Close Assistant", "#FEE2E2", "#B91C1C") {
            dismissBubble()
            stopSelf()
        }
        card.addView(stopBtn, LinearLayout.LayoutParams(dp(172), dp(38)))

        val bubbleW = dp(196)
        val ballSize = dp(58)
        val isOnLeft = bParams.x < screenW / 2
        val targetX = if (isOnLeft) {
            (bParams.x + ballSize + dp(8)).coerceAtMost(screenW - bubbleW - dp(8))
        } else {
            (bParams.x - bubbleW - dp(8)).coerceAtLeast(dp(8))
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = targetX
            y = (bParams.y - dp(24)).coerceAtLeast(dp(40))
        }

        card.setOnTouchListener { _, ev ->
            if (ev.action == MotionEvent.ACTION_OUTSIDE) {
                dismissBubble()
                true
            } else {
                false
            }
        }

        bubbleView = card
        bubbleParams = params
        windowManager.addView(card, params)
    }

    private fun dismissBubble() {
        bubbleView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        bubbleView = null
        bubbleParams = null
    }

    private fun captureScreenshotAndOpenMiniTab() {
        val entitlement = (application as OccluDeckApplication).container.entitlementRepository.refreshState()
        if (!entitlement.hasAssistantAccess) {
            dismissBubble()
            Toast.makeText(
                this,
                "Your 3-day free trial has ended. Subscribe to OccluDeck Pro to continue.",
                Toast.LENGTH_LONG
            ).show()
            stopSelf()
            return
        }
        if (isCapturing || miniTabView != null) return

        val (curW, curH, _) = currentScreenMetrics()
        if (mediaProjection == null || virtualDisplay == null || curW != captureWidth || curH != captureHeight) {
            FloatingPermissionActivity.launchForMediaProjection(this)
            return
        }

        isCapturing = true
        ballView?.visibility = View.INVISIBLE

        serviceScope.launch {
            try {
                // Allow SurfaceFlinger to render a clean frame without the assistant ball
                delay(90L)
                val deferred = CompletableDeferred<Bitmap?>()
                pendingCaptureDeferred = deferred
                acceptFreshFrames = true

                val captured = withTimeoutOrNull(380L) { deferred.await() }
                    ?: withContext(Dispatchers.IO) {
                        val reader = imageReader
                        val latest = reader?.let { runCatching { it.acquireLatestImage() }.getOrNull() }
                        if (latest != null) {
                            try {
                                imageToBitmap(latest, captureWidth, captureHeight)
                            } finally {
                                latest.close()
                            }
                        } else {
                            synchronized(bitmapLock) {
                                val cached = lastCleanBitmap
                                if (cached != null && !cached.isRecycled) {
                                    cached.copy(Bitmap.Config.ARGB_8888, false)
                                } else {
                                    null
                                }
                            }
                        }
                    }

                acceptFreshFrames = false
                pendingCaptureDeferred = null

                if (captured == null) {
                    Toast.makeText(
                        this@FloatingOccluderService,
                        "Could not capture screen frame. Try tapping Screenshot again.",
                        Toast.LENGTH_SHORT
                    ).show()
                    ballView?.visibility = View.VISIBLE
                    return@launch
                }

                val savedResult = withContext(Dispatchers.IO) {
                    val tempDir = File(cacheDir, "overlay_capture")
                    if (!tempDir.exists()) tempDir.mkdirs()
                    val tempFile = File(tempDir, "capture_${System.currentTimeMillis()}.png")
                    FileOutputStream(tempFile).use { out ->
                        captured.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    val appContainer = (application as OccluDeckApplication).container
                    val displayBmp = appContainer.imageProcessor.loadDisplayBitmap(tempFile.absolutePath)
                        ?: captured
                    if (displayBmp !== captured) {
                        captured.recycle()
                    }
                    Triple(tempFile, displayBmp, captureWidth to captureHeight)
                }

                showMiniOccluderTab(
                    capturedFile = savedResult.first,
                    displayBitmap = savedResult.second,
                    origWidth = savedResult.third.first,
                    origHeight = savedResult.third.second
                )
            } finally {
                isCapturing = false
            }
        }
    }

    private fun showMiniOccluderTab(
        capturedFile: File,
        displayBitmap: Bitmap,
        origWidth: Int,
        origHeight: Int
    ) {
        dismissMiniTab()
        ballView?.visibility = View.GONE

        val container = (application as OccluDeckApplication).container
        val controller = FloatingMiniTabController(
            context = this,
            scope = serviceScope,
            imageProcessor = container.imageProcessor,
            projectRepository = container.projectRepository,
            ankiDroidExporter = container.ankiDroidExporter,
            onRequestAnkiPermission = {
                FloatingPermissionActivity.launchForAnkiPermission(this)
            },
            onSavedOrPushed = { message ->
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                _lastSavedEventEpochMs.value = System.currentTimeMillis()
                refreshPendingCountBadge()
                dismissMiniTab()
            },
            onCloseRequested = {
                dismissMiniTab()
            }
        )

        val view = controller.createView(capturedFile, displayBitmap, origWidth, origHeight)
        val (screenW, screenH, _) = currentScreenMetrics()
        val params = WindowManager.LayoutParams(
            (screenW * 0.92f).toInt(),
            (screenH * 0.78f).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            dimAmount = 0.48f
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }

        miniTabController = controller
        miniTabView = view
        windowManager.addView(view, params)
    }

    private fun dismissMiniTab() {
        miniTabController?.cleanupTempFiles()
        miniTabController = null
        miniTabView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        miniTabView = null
        ballView?.visibility = View.VISIBLE
    }

    private fun makeBubbleButton(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        val density = resources.displayMetrics.density
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 12.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.parseColor(textHex))
            setPadding((10 * density).toInt(), 0, (10 * density).toInt(), 0)
            stateListAnimator = null
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 10f * density
            }
            setOnClickListener { onClick() }
        }
    }

    private fun teardownVirtualDisplayOnly() {
        acceptFreshFrames = false
        pendingCaptureDeferred?.cancel()
        pendingCaptureDeferred = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
    }

    private fun teardownProjectionCompletely() {
        teardownVirtualDisplayOnly()
        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        synchronized(bitmapLock) {
            lastCleanBitmap?.recycle()
            lastCleanBitmap = null
        }
    }

    override fun onDestroy() {
        _isRunning.value = false
        dismissBubble()
        dismissMiniTab()
        ballView?.let { runCatching { windowManager.removeView(it) } }
        ballView = null
        ballParams = null
        teardownProjectionCompletely()
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private class AssistantOrbView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#0F5B94")
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
            color = Color.WHITE
        }
        private val cardWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        private val cardTealPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#0D9488")
        }
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val r = (minOf(width, height) / 2f) - 2f * density
            canvas.drawCircle(cx, cy, r, circlePaint)
            canvas.drawCircle(cx, cy, r, ringPaint)

            val w = width.toFloat()
            val h = height.toFloat()
            rect.set(w * 0.28f, h * 0.30f, w * 0.64f, h * 0.48f)
            canvas.drawRoundRect(rect, 3f * density, 3f * density, cardWhitePaint)

            rect.set(w * 0.38f, h * 0.53f, w * 0.72f, h * 0.70f)
            canvas.drawRoundRect(rect, 3f * density, 3f * density, cardTealPaint)
        }
    }

    companion object {
        const val ACTION_START = "com.occludeck.overlay.START"
        const val ACTION_STOP = "com.occludeck.overlay.STOP"
        const val ACTION_REFRESH_PROJECTION_AND_CAPTURE = "com.occludeck.overlay.REFRESH_AND_CAPTURE"
        const val ACTION_ANKI_PERMISSION_RESULT = "com.occludeck.overlay.ANKI_PERMISSION_RESULT"

        const val EXTRA_PROJECTION_RESULT_CODE = "projection_result_code"
        const val EXTRA_PROJECTION_DATA = "projection_data"
        const val EXTRA_ANKI_PERMISSION_GRANTED = "anki_permission_granted"

        private const val CHANNEL_ID = "occludeck_floating_assistant"
        private const val NOTIFICATION_ID = 4102

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _lastSavedEventEpochMs = MutableStateFlow(0L)
        val lastSavedEventEpochMs: StateFlow<Long> = _lastSavedEventEpochMs.asStateFlow()

        fun startWithProjection(context: Context, resultCode: Int, projectionData: Intent) {
            val intent = Intent(context, FloatingOccluderService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PROJECTION_RESULT_CODE, resultCode)
                putExtra(EXTRA_PROJECTION_DATA, projectionData)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingOccluderService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
