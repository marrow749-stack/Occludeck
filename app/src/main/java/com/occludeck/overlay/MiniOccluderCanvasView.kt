package com.occludeck.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.occludeck.domain.model.MaskColor
import com.occludeck.domain.model.OcclusionMask
import com.occludeck.geometry.ImageCoordinateMapper
import com.occludeck.geometry.Point2D
import com.occludeck.geometry.Rect2D
import com.occludeck.geometry.ResizeHandle
import com.occludeck.geometry.ViewportTransform
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * High-precision interactive canvas view for the floating Mini Occluder Tab.
 * Shares exact coordinate math with the main Compose editor via [ImageCoordinateMapper].
 */
class MiniOccluderCanvasView(context: Context) : View(context) {

    interface Listener {
        fun onSelectMask(maskId: String?)
        fun onMaskCreated(rectInImage: Rect2D)
        fun onDoubleTapImage(tapImage: Point2D, hitToleranceImage: Float)
        fun onBeginMaskTransform()
        fun onPreviewMaskTransform(updatedMask: OcclusionMask)
        fun onCommitMaskTransform()
        fun onCancelMaskTransform()
        fun onDeleteMask(maskId: String)
        fun onCropRectChanged(rectInImage: Rect2D)
    }

    var listener: Listener? = null

    private var bitmap: Bitmap? = null
    private var originalWidth: Float = 0f
    private var originalHeight: Float = 0f
    private var masks: List<OcclusionMask> = emptyList()
    private var selectedMaskId: String? = null
    private var activeDrawColor: MaskColor = MaskColor.COBALT

    private var isCropping: Boolean = false
    private var cropRect: Rect2D? = null

    private var zoom: Float = ImageCoordinateMapper.MIN_ZOOM
    private var panX: Float = 0f
    private var panY: Float = 0f

    private var draftRectInImage: Rect2D? = null

    private enum class Mode {
        NONE,
        DRAW_PENDING,
        DRAWING,
        MOVE_PENDING,
        MOVING,
        RESIZING,
        DELETE_PENDING,
        CROP_RESIZING,
        CROP_MOVING,
        PANNING,
        MULTI_TOUCH
    }

    private var mode = Mode.NONE
    private var downScreen = Point2D(0f, 0f)
    private var downImagePt = Point2D(0f, 0f)
    private var drawStartScreen = Point2D(0f, 0f)
    private var drawStartImage = Point2D(0f, 0f)
    private var drawEndScreen = Point2D(0f, 0f)
    private var drawEndImage = Point2D(0f, 0f)
    private var moveStartImage = Point2D(0f, 0f)
    private var lastSingleScreen = Point2D(0f, 0f)

    private var activeMaskBaseline: OcclusionMask? = null
    private var activeResizeHandle: ResizeHandle? = null
    private var pendingDeleteMaskId: String? = null
    private var cropBaseline: Rect2D? = null

    private var prevMultiCentroidX = 0f
    private var prevMultiCentroidY = 0f
    private var prevMultiSpan = 0f

    private var lastUnmaskedTapMs = 0L
    private var lastUnmaskedTapScreen: Point2D? = null

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val doubleTapTimeoutMs = ViewConfiguration.getDoubleTapTimeout().toLong()
    private val handleTouchRadiusPx = 30f * density
    private val maskTouchPaddingPx = 12f * density
    private val minDrawScreenPx = 12f * density
    private val doubleTapMaxDistPx = 48f * density
    private val doubleTapLabelTolPx = 16f * density
    private val tinyScreenThresholdPx = 22f * density
    private val tinyHaloPadPx = 4f * density
    private val handleDrawRadiusPx = 7f * density
    private val deleteButtonDrawRadiusPx = 10f * density
    private val deleteButtonTouchRadiusPx = 24f * density
    private val deleteButtonGapPx = 6f * density
    private val cropHandleDrawRadiusPx = 9f * density

    private val bgPaint = Paint().apply { color = Color.parseColor("#E2E8F0") }
    private val imageBgPaint = Paint().apply { color = Color.WHITE }
    private val imageBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.parseColor("#CBD5E1")
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val grayscaleBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setToSaturation(0f) })
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tinyHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = Color.parseColor("#D97706")
        pathEffect = DashPathEffect(floatArrayOf(8f * density, 6f * density), 0f)
    }
    private val draftStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        pathEffect = DashPathEffect(floatArrayOf(10f * density, 6f * density), 0f)
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * resources.displayMetrics.scaledDensity
        typeface = Typeface.DEFAULT_BOLD
    }
    private val handleWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private val deleteBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#DC2626")
    }
    private val deleteBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        color = Color.WHITE
    }
    private val deleteMinusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }
    private val scrimPaint = Paint().apply {
        style = Paint.Style.FILL
        color = Color.argb(102, 30, 41, 59)
    }
    private val cropGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.argb(115, 255, 255, 255)
    }
    private val cropFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        color = Color.WHITE
    }
    private val cropCornerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        color = Color.parseColor("#0F5B94")
    }

    private val dstRect = RectF()
    private val badgeRect = RectF()

    fun setState(
        bitmap: Bitmap?,
        originalWidth: Int,
        originalHeight: Int,
        masks: List<OcclusionMask>,
        selectedMaskId: String?,
        activeDrawColor: MaskColor,
        isCropping: Boolean,
        cropRect: Rect2D?
    ) {
        val imageChanged = this.originalWidth != originalWidth.toFloat() ||
            this.originalHeight != originalHeight.toFloat() ||
            this.bitmap !== bitmap
        this.bitmap = bitmap
        this.originalWidth = originalWidth.toFloat()
        this.originalHeight = originalHeight.toFloat()
        this.masks = masks
        this.selectedMaskId = selectedMaskId
        this.activeDrawColor = activeDrawColor
        this.isCropping = isCropping
        this.cropRect = cropRect
        if (imageChanged || isCropping) {
            if (isCropping || imageChanged) {
                zoom = ImageCoordinateMapper.MIN_ZOOM
                panX = 0f
                panY = 0f
            }
        }
        invalidate()
    }

    fun resetViewport() {
        zoom = ImageCoordinateMapper.MIN_ZOOM
        panX = 0f
        panY = 0f
        invalidate()
    }

    private fun computeTransform(): ViewportTransform {
        return ImageCoordinateMapper.computeTransform(
            viewportWidth = width.toFloat(),
            viewportHeight = height.toFloat(),
            imageWidth = originalWidth,
            imageHeight = originalHeight,
            zoom = zoom,
            panX = panX,
            panY = panY
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val bmp = bitmap ?: return
        val t = computeTransform()
        if (!t.isValid) return

        dstRect.set(
            t.originX,
            t.originY,
            t.originX + t.renderedWidth,
            t.originY + t.renderedHeight
        )
        canvas.drawRect(dstRect, imageBgPaint)
        if (isCropping) {
            canvas.drawBitmap(bmp, null, dstRect, grayscaleBitmapPaint)
            drawCropOverlay(canvas, bmp, t)
            canvas.drawRect(dstRect, imageBorderPaint)
            return
        }
        canvas.drawBitmap(bmp, null, dstRect, bitmapPaint)
        canvas.drawRect(dstRect, imageBorderPaint)

        masks.forEachIndexed { index, mask ->
            val sc = ImageCoordinateMapper.maskToScreenRect(mask, t)
            val isSelected = mask.id == selectedMaskId
            val isTiny = ImageCoordinateMapper.isTinyMask(mask, originalWidth, originalHeight) ||
                sc.width < tinyScreenThresholdPx ||
                sc.height < tinyScreenThresholdPx
            val baseColor = mask.color.argbHex.toInt()
            val warningAmber = Color.parseColor("#D97706")

            if (isTiny && !isSelected) {
                canvas.drawRect(
                    sc.left - tinyHaloPadPx,
                    sc.top - tinyHaloPadPx,
                    sc.right + tinyHaloPadPx,
                    sc.bottom + tinyHaloPadPx,
                    tinyHaloPaint
                )
            }

            fillPaint.color = withAlpha(baseColor, if (isSelected) 115 else 88)
            canvas.drawRect(sc.left, sc.top, sc.right, sc.bottom, fillPaint)

            if (isSelected) {
                strokePaint.color = Color.argb(235, 255, 255, 255)
                strokePaint.strokeWidth = 3.8f * density
                canvas.drawRect(sc.left, sc.top, sc.right, sc.bottom, strokePaint)
                strokePaint.color = baseColor
                strokePaint.strokeWidth = 2.2f * density
                canvas.drawRect(sc.left, sc.top, sc.right, sc.bottom, strokePaint)
            } else {
                strokePaint.color = baseColor
                strokePaint.strokeWidth = 1.8f * density
                canvas.drawRect(sc.left, sc.top, sc.right, sc.bottom, strokePaint)
            }

            val badge = computeBadgePlacement(index, mask, sc, t, isTiny)
            badgeBgPaint.color = if (isTiny && !isSelected) warningAmber else baseColor
            badgeRect.set(badge.left, badge.top, badge.left + badge.width, badge.top + badge.height)
            canvas.drawRoundRect(badgeRect, 5f * density, 5f * density, badgeBgPaint)
            canvas.drawText(badge.label, badge.left + badge.padH, badge.top + badge.padV - badge.fontAscent, badgeTextPaint)

            if (isSelected) {
                val corners = arrayOf(
                    sc.left to sc.top,
                    sc.right to sc.top,
                    sc.left to sc.bottom,
                    sc.right to sc.bottom
                )
                handleStrokePaint.color = baseColor
                for ((cx, cy) in corners) {
                    canvas.drawCircle(cx, cy, handleDrawRadiusPx, handleWhitePaint)
                    canvas.drawCircle(cx, cy, handleDrawRadiusPx, handleStrokePaint)
                }

                val deleteCenter = ImageCoordinateMapper.maskDeleteButtonCenter(
                    screenRect = sc,
                    transform = t,
                    badgeLeft = badge.left,
                    badgeTop = badge.top,
                    badgeWidth = badge.width,
                    badgeHeight = badge.height,
                    buttonRadiusPx = deleteButtonDrawRadiusPx,
                    gapPx = deleteButtonGapPx
                )
                canvas.drawCircle(deleteCenter.x, deleteCenter.y, deleteButtonDrawRadiusPx, deleteBgPaint)
                canvas.drawCircle(deleteCenter.x, deleteCenter.y, deleteButtonDrawRadiusPx, deleteBorderPaint)
                val halfMinus = deleteButtonDrawRadiusPx * 0.48f
                canvas.drawLine(
                    deleteCenter.x - halfMinus,
                    deleteCenter.y,
                    deleteCenter.x + halfMinus,
                    deleteCenter.y,
                    deleteMinusPaint
                )
            }
        }

        val draft = draftRectInImage
        if (draft != null) {
            val sc = ImageCoordinateMapper.rectImageToScreen(draft, t)
            val c = activeDrawColor.argbHex.toInt()
            fillPaint.color = withAlpha(c, 72)
            canvas.drawRect(sc.left, sc.top, sc.right, sc.bottom, fillPaint)
            draftStrokePaint.color = c
            canvas.drawRect(sc.left, sc.top, sc.right, sc.bottom, draftStrokePaint)
        }
    }

    private fun drawCropOverlay(canvas: Canvas, bmp: Bitmap, t: ViewportTransform) {
        val crop = cropRect ?: return
        val sc = ImageCoordinateMapper.rectImageToScreen(crop, t)
        val imgLeft = t.originX
        val imgTop = t.originY
        val imgRight = imgLeft + t.renderedWidth
        val imgBottom = imgTop + t.renderedHeight

        if (sc.top > imgTop) {
            canvas.drawRect(imgLeft, imgTop, imgRight, sc.top, scrimPaint)
        }
        if (sc.bottom < imgBottom) {
            canvas.drawRect(imgLeft, sc.bottom, imgRight, imgBottom, scrimPaint)
        }
        if (sc.left > imgLeft) {
            canvas.drawRect(imgLeft, sc.top, sc.left, sc.bottom, scrimPaint)
        }
        if (sc.right < imgRight) {
            canvas.drawRect(sc.right, sc.top, imgRight, sc.bottom, scrimPaint)
        }

        // Reveal the selected crop portion in normal full color on top of the greyscale original
        canvas.save()
        canvas.clipRect(sc.left, sc.top, sc.right, sc.bottom)
        canvas.drawBitmap(bmp, null, dstRect, bitmapPaint)
        canvas.restore()

        val thirdW = sc.width / 3f
        val thirdH = sc.height / 3f
        for (i in 1..2) {
            canvas.drawLine(sc.left + thirdW * i, sc.top, sc.left + thirdW * i, sc.bottom, cropGuidePaint)
            canvas.drawLine(sc.left, sc.top + thirdH * i, sc.right, sc.top + thirdH * i, cropGuidePaint)
        }

        canvas.drawRect(sc.left, sc.top, sc.right, sc.bottom, cropFramePaint)

        val corners = arrayOf(
            sc.left to sc.top,
            sc.right to sc.top,
            sc.left to sc.bottom,
            sc.right to sc.bottom
        )
        for ((cx, cy) in corners) {
            canvas.drawCircle(cx, cy, cropHandleDrawRadiusPx, handleWhitePaint)
            canvas.drawCircle(cx, cy, cropHandleDrawRadiusPx, cropCornerStrokePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val t = computeTransform()
        if (!t.isValid) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downScreen = Point2D(event.x, event.y)
                lastSingleScreen = downScreen
                downImagePt = ImageCoordinateMapper.screenToClampedImage(downScreen, t)

                if (isCropping) {
                    val currentCrop = cropRect
                    if (currentCrop != null) {
                        val cropHandle = ImageCoordinateMapper.hitTestRectHandle(
                            screenPoint = downScreen,
                            rectInImage = currentCrop,
                            transform = t,
                            handleTouchRadiusPx = handleTouchRadiusPx
                        )
                        if (cropHandle != null) {
                            mode = Mode.CROP_RESIZING
                            cropBaseline = currentCrop
                            activeResizeHandle = cropHandle
                        } else {
                            val sc = ImageCoordinateMapper.rectImageToScreen(currentCrop, t)
                            if (downScreen.x in sc.left..sc.right && downScreen.y in sc.top..sc.bottom) {
                                mode = Mode.CROP_MOVING
                                cropBaseline = currentCrop
                                moveStartImage = downImagePt
                            } else {
                                mode = Mode.NONE
                            }
                        }
                    }
                } else {
                    val selectedIndex = selectedMaskId?.let { id -> masks.indexOfFirst { it.id == id } } ?: -1
                    val selected = if (selectedIndex >= 0) masks[selectedIndex] else null
                    val deleteCenter = if (selected != null) {
                        computeDeleteButtonCenter(selectedIndex, selected, t)
                    } else {
                        null
                    }
                    if (selected != null && deleteCenter != null &&
                        ImageCoordinateMapper.isPointNearCenter(downScreen, deleteCenter, deleteButtonTouchRadiusPx)
                    ) {
                        mode = Mode.DELETE_PENDING
                        pendingDeleteMaskId = selected.id
                    } else {
                        val hitHandle = selected?.let {
                            ImageCoordinateMapper.hitTestHandle(downScreen, it, t, handleTouchRadiusPx)
                        }
                        if (hitHandle != null && selected != null) {
                            mode = Mode.RESIZING
                            activeMaskBaseline = selected
                            activeResizeHandle = hitHandle
                            listener?.onBeginMaskTransform()
                        } else {
                            val hitMask = ImageCoordinateMapper.hitTestMask(
                                screenPoint = downScreen,
                                masks = masks,
                                transform = t,
                                touchPaddingPx = maskTouchPaddingPx
                            )
                            if (hitMask != null) {
                                mode = Mode.MOVE_PENDING
                                activeMaskBaseline = hitMask
                                moveStartImage = downImagePt
                            } else {
                                mode = Mode.DRAW_PENDING
                                drawStartScreen = downScreen
                                drawStartImage = downImagePt
                                drawEndScreen = downScreen
                                drawEndImage = downImagePt
                            }
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (isCropping) return true
                lastUnmaskedTapMs = 0L
                lastUnmaskedTapScreen = null
                pendingDeleteMaskId = null
                if (mode == Mode.DRAWING || mode == Mode.DRAW_PENDING) {
                    draftRectInImage = null
                    invalidate()
                } else if (mode == Mode.MOVING || mode == Mode.RESIZING) {
                    listener?.onCancelMaskTransform()
                }
                mode = Mode.MULTI_TOUCH
                if (event.pointerCount >= 2) {
                    prevMultiCentroidX = (event.getX(0) + event.getX(1)) / 2f
                    prevMultiCentroidY = (event.getY(0) + event.getY(1)) / 2f
                    prevMultiSpan = hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0))
                        .coerceAtLeast(1f)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2 && mode == Mode.MULTI_TOUCH && !isCropping) {
                    val cx = (event.getX(0) + event.getX(1)) / 2f
                    val cy = (event.getY(0) + event.getY(1)) / 2f
                    val span = hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0))
                        .coerceAtLeast(1f)
                    val zoomChange = (span / prevMultiSpan).coerceIn(0.6f, 1.8f)
                    val panDx = cx - prevMultiCentroidX
                    val panDy = cy - prevMultiCentroidY

                    val (newZoom, newPan) = ImageCoordinateMapper.zoomAndPanAroundCentroid(
                        currentTransform = t,
                        zoomChange = zoomChange,
                        panDeltaX = panDx,
                        panDeltaY = panDy,
                        centroidX = cx,
                        centroidY = cy
                    )
                    zoom = newZoom
                    panX = newPan.x
                    panY = newPan.y
                    prevMultiCentroidX = cx
                    prevMultiCentroidY = cy
                    prevMultiSpan = span
                    invalidate()
                    return true
                }

                if (mode == Mode.MULTI_TOUCH) return true

                val curScreen = Point2D(event.x, event.y)
                when (mode) {
                    Mode.CROP_RESIZING -> {
                        val base = cropBaseline
                        val handle = activeResizeHandle
                        if (base != null && handle != null) {
                            val curImg = ImageCoordinateMapper.screenToImage(curScreen, t)
                            val nextCrop = ImageCoordinateMapper.resizeCropRect(
                                base,
                                handle,
                                curImg,
                                originalWidth,
                                originalHeight
                            )
                            cropRect = nextCrop
                            listener?.onCropRectChanged(nextCrop)
                            invalidate()
                        }
                    }

                    Mode.CROP_MOVING -> {
                        val base = cropBaseline
                        if (base != null) {
                            val curImg = ImageCoordinateMapper.screenToImage(curScreen, t)
                            val nextCrop = ImageCoordinateMapper.moveCropRect(
                                base,
                                curImg.x - moveStartImage.x,
                                curImg.y - moveStartImage.y,
                                originalWidth,
                                originalHeight
                            )
                            cropRect = nextCrop
                            listener?.onCropRectChanged(nextCrop)
                            invalidate()
                        }
                    }

                    Mode.DRAW_PENDING -> {
                        val dist = hypot(curScreen.x - downScreen.x, curScreen.y - downScreen.y)
                        if (dist >= touchSlop) {
                            if (ImageCoordinateMapper.isPointInsideImageScreenBounds(downScreen, t) ||
                                ImageCoordinateMapper.isPointInsideImageScreenBounds(curScreen, t)
                            ) {
                                mode = Mode.DRAWING
                                drawEndScreen = curScreen
                                drawEndImage = ImageCoordinateMapper.screenToClampedImage(curScreen, t)
                                draftRectInImage = Rect2D(
                                    min(drawStartImage.x, drawEndImage.x),
                                    min(drawStartImage.y, drawEndImage.y),
                                    max(drawStartImage.x, drawEndImage.x),
                                    max(drawStartImage.y, drawEndImage.y)
                                )
                                invalidate()
                            } else {
                                mode = Mode.PANNING
                            }
                        }
                    }

                    Mode.DRAWING -> {
                        drawEndScreen = curScreen
                        drawEndImage = ImageCoordinateMapper.screenToClampedImage(curScreen, t)
                        draftRectInImage = Rect2D(
                            min(drawStartImage.x, drawEndImage.x),
                            min(drawStartImage.y, drawEndImage.y),
                            max(drawStartImage.x, drawEndImage.x),
                            max(drawStartImage.y, drawEndImage.y)
                        )
                        invalidate()
                    }

                    Mode.MOVE_PENDING -> {
                        val dist = hypot(curScreen.x - downScreen.x, curScreen.y - downScreen.y)
                        if (dist >= touchSlop) {
                            mode = Mode.MOVING
                            activeMaskBaseline?.let { listener?.onSelectMask(it.id) }
                            listener?.onBeginMaskTransform()
                            val base = activeMaskBaseline
                            if (base != null) {
                                val curImg = ImageCoordinateMapper.screenToImage(curScreen, t)
                                val moved = ImageCoordinateMapper.moveMask(
                                    base,
                                    curImg.x - moveStartImage.x,
                                    curImg.y - moveStartImage.y,
                                    originalWidth,
                                    originalHeight
                                )
                                listener?.onPreviewMaskTransform(moved)
                            }
                        }
                    }

                    Mode.MOVING -> {
                        val base = activeMaskBaseline
                        if (base != null) {
                            val curImg = ImageCoordinateMapper.screenToImage(curScreen, t)
                            val moved = ImageCoordinateMapper.moveMask(
                                base,
                                curImg.x - moveStartImage.x,
                                curImg.y - moveStartImage.y,
                                originalWidth,
                                originalHeight
                            )
                            listener?.onPreviewMaskTransform(moved)
                        }
                    }

                    Mode.RESIZING -> {
                        val base = activeMaskBaseline
                        val handle = activeResizeHandle
                        if (base != null && handle != null) {
                            val curImg = ImageCoordinateMapper.screenToImage(curScreen, t)
                            val resized = ImageCoordinateMapper.resizeMask(
                                base,
                                handle,
                                curImg,
                                originalWidth,
                                originalHeight
                            )
                            listener?.onPreviewMaskTransform(resized)
                        }
                    }

                    Mode.PANNING -> {
                        val dx = curScreen.x - lastSingleScreen.x
                        val dy = curScreen.y - lastSingleScreen.y
                        val clamped = ImageCoordinateMapper.clampPan(
                            t.viewportWidth,
                            t.viewportHeight,
                            t.renderedWidth,
                            t.renderedHeight,
                            panX + dx,
                            panY + dy
                        )
                        panX = clamped.x
                        panY = clamped.y
                        invalidate()
                    }

                    else -> Unit
                }
                lastSingleScreen = curScreen
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (mode == Mode.MULTI_TOUCH && event.pointerCount - 1 >= 2) {
                    val remaining = (0 until event.pointerCount).filter { it != event.actionIndex }
                    val i0 = remaining[0]
                    val i1 = remaining[1]
                    prevMultiCentroidX = (event.getX(i0) + event.getX(i1)) / 2f
                    prevMultiCentroidY = (event.getY(i0) + event.getY(i1)) / 2f
                    prevMultiSpan = hypot(event.getX(i1) - event.getX(i0), event.getY(i1) - event.getY(i0))
                        .coerceAtLeast(1f)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                when (mode) {
                    Mode.DRAWING -> {
                        lastUnmaskedTapMs = 0L
                        lastUnmaskedTapScreen = null
                        val screenDist = hypot(
                            drawEndScreen.x - drawStartScreen.x,
                            drawEndScreen.y - drawStartScreen.y
                        )
                        val rect = if (screenDist >= minDrawScreenPx) {
                            ImageCoordinateMapper.createNormalizedRect(
                                drawStartImage,
                                drawEndImage,
                                originalWidth,
                                originalHeight
                            )
                        } else {
                            null
                        }
                        draftRectInImage = null
                        invalidate()
                        if (rect != null) {
                            listener?.onMaskCreated(rect)
                        }
                    }

                    Mode.DRAW_PENDING -> {
                        draftRectInImage = null
                        if (ImageCoordinateMapper.isPointInsideImageScreenBounds(downScreen, t)) {
                            val now = System.currentTimeMillis()
                            val prev = lastUnmaskedTapScreen
                            val isDoubleTap = prev != null &&
                                (now - lastUnmaskedTapMs) <= doubleTapTimeoutMs &&
                                hypot(downScreen.x - prev.x, downScreen.y - prev.y) <= doubleTapMaxDistPx

                            if (isDoubleTap) {
                                lastUnmaskedTapMs = 0L
                                lastUnmaskedTapScreen = null
                                val tapImg = ImageCoordinateMapper.screenToClampedImage(downScreen, t)
                                val tolImg = doubleTapLabelTolPx / t.effectiveScale
                                listener?.onDoubleTapImage(tapImg, tolImg)
                            } else {
                                lastUnmaskedTapMs = now
                                lastUnmaskedTapScreen = downScreen
                                listener?.onSelectMask(null)
                            }
                        } else {
                            lastUnmaskedTapMs = 0L
                            lastUnmaskedTapScreen = null
                            listener?.onSelectMask(null)
                        }
                    }

                    Mode.MOVE_PENDING -> {
                        lastUnmaskedTapMs = 0L
                        lastUnmaskedTapScreen = null
                        activeMaskBaseline?.let { listener?.onSelectMask(it.id) }
                    }

                    Mode.DELETE_PENDING -> {
                        lastUnmaskedTapMs = 0L
                        lastUnmaskedTapScreen = null
                        val targetId = pendingDeleteMaskId
                        if (event.actionMasked == MotionEvent.ACTION_UP && targetId != null) {
                            val idx = masks.indexOfFirst { it.id == targetId }
                            if (idx >= 0) {
                                val center = computeDeleteButtonCenter(idx, masks[idx], t)
                                if (ImageCoordinateMapper.isPointNearCenter(
                                        Point2D(event.x, event.y),
                                        center,
                                        deleteButtonTouchRadiusPx
                                    )
                                ) {
                                    listener?.onDeleteMask(targetId)
                                }
                            }
                        }
                    }

                    Mode.MOVING, Mode.RESIZING -> {
                        lastUnmaskedTapMs = 0L
                        lastUnmaskedTapScreen = null
                        listener?.onCommitMaskTransform()
                    }

                    else -> {
                        lastUnmaskedTapMs = 0L
                        lastUnmaskedTapScreen = null
                    }
                }
                mode = Mode.NONE
                activeMaskBaseline = null
                activeResizeHandle = null
                pendingDeleteMaskId = null
                cropBaseline = null
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private data class BadgePlacement(
        val label: String,
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
        val padH: Float,
        val padV: Float,
        val fontAscent: Float
    )

    private fun computeBadgePlacement(
        index: Int,
        mask: OcclusionMask,
        sc: Rect2D,
        t: ViewportTransform,
        isTiny: Boolean
    ): BadgePlacement {
        val label = if (isTiny) "${index + 1}!" else "${index + 1}"
        val textW = badgeTextPaint.measureText(label)
        val fm = badgeTextPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val padH = 5f * density
        val padV = 2f * density
        val bw = textW + padH * 2f
        val bh = textH + padV * 2f
        val bTopCandidate = sc.top - bh - (if (isTiny) tinyHaloPadPx + 2f else 2f)
        val bTop = if (bTopCandidate >= t.originY) bTopCandidate else sc.bottom + 3f
        val bLeft = sc.left.coerceIn(
            t.originX,
            (t.originX + t.renderedWidth - bw).coerceAtLeast(t.originX)
        )
        return BadgePlacement(
            label = label,
            left = bLeft,
            top = bTop,
            width = bw,
            height = bh,
            padH = padH,
            padV = padV,
            fontAscent = fm.ascent
        )
    }

    private fun computeDeleteButtonCenter(
        index: Int,
        mask: OcclusionMask,
        t: ViewportTransform
    ): Point2D {
        val sc = ImageCoordinateMapper.maskToScreenRect(mask, t)
        val isTiny = ImageCoordinateMapper.isTinyMask(mask, originalWidth, originalHeight) ||
            sc.width < tinyScreenThresholdPx ||
            sc.height < tinyScreenThresholdPx
        val badge = computeBadgePlacement(index, mask, sc, t, isTiny)
        return ImageCoordinateMapper.maskDeleteButtonCenter(
            screenRect = sc,
            transform = t,
            badgeLeft = badge.left,
            badgeTop = badge.top,
            badgeWidth = badge.width,
            badgeHeight = badge.height,
            buttonRadiusPx = deleteButtonDrawRadiusPx,
            gapPx = deleteButtonGapPx
        )
    }

    private fun withAlpha(argb: Int, alpha: Int): Int {
        return Color.argb(
            alpha.coerceIn(0, 255),
            Color.red(argb),
            Color.green(argb),
            Color.blue(argb)
        )
    }
}
