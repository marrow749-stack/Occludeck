package com.occludeck.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.occludeck.data.export.AnkiDroidExporter
import com.occludeck.data.export.AnkiExportHelper
import com.occludeck.data.export.AnkiExportResult
import com.occludeck.data.image.ImageProcessor
import com.occludeck.data.storage.LocalProjectRepository
import com.occludeck.domain.history.MaskHistoryState
import com.occludeck.domain.model.ColorCardMetadata
import com.occludeck.domain.model.MaskColor
import com.occludeck.domain.model.OccluDeckProject
import com.occludeck.domain.model.OcclusionMask
import com.occludeck.domain.model.groupIntoColorCards
import com.occludeck.geometry.ImageCoordinateMapper
import com.occludeck.geometry.Point2D
import com.occludeck.geometry.Rect2D
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Self-contained Mini Occluder Tab controller displayed directly over PDF readers.
 * Lets the user quickly crop the captured screenshot, draw/move/resize/double-tap masks,
 * and either save the card into OccluDeck for later transfer or push directly to AnkiDroid's
 * "OccluDeck::<subdeck>" deck and hidden folder.
 */
class FloatingMiniTabController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val imageProcessor: ImageProcessor,
    private val projectRepository: LocalProjectRepository,
    private val ankiDroidExporter: AnkiDroidExporter,
    private val onRequestAnkiPermission: () -> Unit,
    private val onSavedOrPushed: (message: String) -> Unit,
    private val onCloseRequested: () -> Unit
) {
    private val density = context.resources.displayMetrics.density

    private var workingImageFile: File? = null
    private var displayBitmap: Bitmap? = null
    private var originalWidth = 0
    private var originalHeight = 0
    private var untouchedImageFile: File? = null
    private var untouchedBitmap: Bitmap? = null
    private var untouchedWidth = 0
    private var untouchedHeight = 0
    private var appliedCropRect: Rect2D? = null
    private var detectedLabelBounds: List<Rect2D> = emptyList()

    private var history = MaskHistoryState()
    private var preTransformMasks: List<OcclusionMask>? = null
    private var selectedMaskId: String? = null
    private var activeColor = MaskColor.COBALT
    private var isCropping = false
    private var cropRect: Rect2D? = null
    private var isBusy = false

    private var captureSessionTitle = ""
    private var previewAutoTitle = AnkiExportHelper.formatAutoOcclusionTitle(1)
    private var frontQuestion = ""
    private var extraContent = ""
    private val colorCardMetadata = mutableMapOf<MaskColor, ColorCardMetadata>()
    private var tags: List<String> = emptyList()

    private var ocrJob: Job? = null
    private var activeColorDropdownPopup: PopupWindow? = null

    private lateinit var rootContainer: FrameLayout
    private lateinit var deckBadgeText: TextView
    private lateinit var subtitleText: TextView
    private lateinit var optionalMetadataRow: LinearLayout
    private lateinit var fieldsBtn: Button
    private lateinit var tagsBtn: Button
    private lateinit var metadataOverlayBackdrop: FrameLayout
    private lateinit var metadataPanelTitle: TextView
    private lateinit var metadataColorChipsScroll: HorizontalScrollView
    private lateinit var metadataColorChipsRow: LinearLayout
    private lateinit var metadataScopeHint: TextView
    private lateinit var deckNameEditText: EditText
    private lateinit var frontQuestionEditText: EditText
    private lateinit var extraContentEditText: EditText
    private lateinit var tagsEditText: EditText
    private lateinit var metadataClearBtn: Button
    private lateinit var metadataDoneBtn: Button
    private var editingTagsMode = false
    private var editingDeckMode = false
    private var editingTargetColor: MaskColor? = null
    private lateinit var selectedMaskRow: LinearLayout
    private lateinit var selectedMaskLabel: TextView
    private lateinit var selectedMaskFieldsBtn: Button
    private lateinit var selectedMaskColorBtn: LinearLayout
    private lateinit var selectedMaskColorSwatch: View
    private lateinit var selectedMaskColorText: TextView
    private lateinit var canvasView: MiniOccluderCanvasView
    private lateinit var colorSwatchView: View
    private lateinit var cropToggleBtn: Button
    private lateinit var undoBtn: Button
    private lateinit var clearBtn: Button
    private lateinit var cancelCropBtn: Button
    private lateinit var fullCropBtn: Button
    private lateinit var applyCropBtn: Button
    private lateinit var normalToolsRow: LinearLayout
    private lateinit var cropToolsRow: LinearLayout
    private lateinit var saveAppBtn: Button
    private lateinit var pushAnkiBtn: Button
    private lateinit var hintText: TextView

    fun createView(capturedFile: File, initialBitmap: Bitmap, origWidth: Int, origHeight: Int): View {
        workingImageFile = capturedFile
        displayBitmap = initialBitmap
        originalWidth = origWidth
        originalHeight = origHeight
        untouchedImageFile = capturedFile
        untouchedBitmap = initialBitmap
        untouchedWidth = origWidth
        untouchedHeight = origHeight
        appliedCropRect = null
        history = MaskHistoryState()
        selectedMaskId = null
        activeColor = MaskColor.COBALT
        isCropping = false
        cropRect = null
        isBusy = false
        captureSessionTitle = ""
        previewAutoTitle = AnkiExportHelper.formatAutoOcclusionTitle(1)
        frontQuestion = ""
        extraContent = ""
        colorCardMetadata.clear()
        editingTagsMode = false
        editingDeckMode = false
        editingTargetColor = null
        tags = emptyList()

        rootContainer = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    if (::metadataOverlayBackdrop.isInitialized && metadataOverlayBackdrop.visibility == View.VISIBLE) {
                        closeMetadataOverlay(commit = true)
                    } else if (isCropping) {
                        exitCropMode()
                    } else {
                        cleanupTempFiles()
                        onCloseRequested()
                    }
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            isFocusableInTouchMode = true
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F8FAFC"))
                cornerRadius = 18f * density
                setStroke((1.5f * density).toInt(), Color.parseColor("#CBD5E1"))
            }
            elevation = 14f * density
        }

        val contentColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        // 1. Header bar
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val headerTitle = TextView(context).apply {
            text = "PDF Quick Occluder"
            textSize = 16f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.parseColor("#0F172A"))
        }
        deckBadgeText = TextView(context).apply {
            text = "Deck: ${AnkiExportHelper.buildProjectDeckName(previewAutoTitle)} ✎"
            textSize = 12f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.parseColor("#0F5B94"))
            setPadding(0, dp(2), 0, dp(2))
            setOnClickListener {
                if (!isBusy) {
                    openDeckNameOverlay()
                }
            }
        }
        subtitleText = TextView(context).apply {
            text = "${origWidth} × ${origHeight} px"
            textSize = 11.5f
            setTextColor(Color.parseColor("#475569"))
        }
        titleCol.addView(headerTitle)
        titleCol.addView(deckBadgeText)
        titleCol.addView(subtitleText)

        val closeBtn = makeActionButton(
            label = "✕",
            bgHex = "#E2E8F0",
            textHex = "#0F172A",
            widthDp = 40,
            heightDp = 36
        ) {
            cleanupTempFiles()
            onCloseRequested()
        }
        headerRow.addView(titleCol)
        headerRow.addView(closeBtn)
        contentColumn.addView(headerRow)

        // 2. Slim optional Front / Extra & Tags strip (metadata is never mandatory)
        optionalMetadataRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }
        fieldsBtn = makeActionButton(
            label = "Front / Extra",
            bgHex = "#FFFFFF",
            textHex = "#0F172A",
            heightDp = 34,
            weight = 1.15f
        ) {
            openMetadataOverlay(tagsMode = false)
        }
        tagsBtn = makeActionButton(
            label = "Tags",
            bgHex = "#FFFFFF",
            textHex = "#0F172A",
            heightDp = 34,
            weight = 0.85f
        ) {
            openMetadataOverlay(tagsMode = true)
        }
        optionalMetadataRow.addView(fieldsBtn, weightedParams(1.15f, marginEnd = dp(6), heightDp = 34))
        optionalMetadataRow.addView(tagsBtn, weightedParams(0.85f, marginEnd = 0, heightDp = 34))
        contentColumn.addView(optionalMetadataRow)

        // 2b. Selected Mask color bar (shown when a mask is selected)
        selectedMaskRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 10f * density
                setStroke(dp(1), Color.parseColor("#CBD5E1"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        }
        selectedMaskLabel = TextView(context).apply {
            text = "Mask #1"
            textSize = 12f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.parseColor("#0F172A"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        selectedMaskFieldsBtn = makeActionButton(
            label = "Front/Extra",
            bgHex = "#EEF2F7",
            textHex = "#0F172A",
            heightDp = 30
        ) {
            val targetId = selectedMaskId ?: return@makeActionButton
            val targetMask = history.current.firstOrNull { it.id == targetId } ?: return@makeActionButton
            openMetadataOverlay(tagsMode = false, targetColor = targetMask.color)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(30)
            ).apply {
                marginEnd = dp(6)
            }
        }
        selectedMaskColorBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(5), dp(8), dp(5))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EEF2F7"))
                cornerRadius = 8f * density
                setStroke(dp(1), Color.parseColor("#CBD5E1"))
            }
            setOnClickListener {
                val targetId = selectedMaskId ?: return@setOnClickListener
                val targetMask = history.current.firstOrNull { it.id == targetId } ?: return@setOnClickListener
                showColorDropdown(anchor = this, currentColor = targetMask.color) { chosen ->
                    val nextMasks = history.current.map {
                        if (it.id == targetId) it.copy(color = chosen) else it
                    }
                    if (nextMasks != history.current) {
                        history = history.commit(nextMasks)
                        syncUi()
                    }
                }
            }
        }
        selectedMaskColorSwatch = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(12), dp(12)).apply {
                marginEnd = dp(6)
            }
        }
        selectedMaskColorText = TextView(context).apply {
            text = activeColor.displayName
            textSize = 12f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.parseColor("#0F172A"))
        }
        val selectedCaret = TextView(context).apply {
            text = " ▾"
            textSize = 12f
            setTextColor(Color.parseColor("#475569"))
        }
        selectedMaskColorBtn.addView(selectedMaskColorSwatch)
        selectedMaskColorBtn.addView(selectedMaskColorText)
        selectedMaskColorBtn.addView(selectedCaret)
        selectedMaskRow.addView(selectedMaskLabel)
        selectedMaskRow.addView(selectedMaskFieldsBtn)
        selectedMaskRow.addView(selectedMaskColorBtn)
        contentColumn.addView(selectedMaskRow)

        // 3. Interactive Canvas
        canvasView = MiniOccluderCanvasView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                topMargin = dp(8)
            }
            listener = object : MiniOccluderCanvasView.Listener {
                override fun onSelectMask(maskId: String?) {
                    selectedMaskId = maskId
                    syncUi()
                }

                override fun onMaskCreated(rectInImage: Rect2D) {
                    val newMask = OcclusionMask(
                        id = UUID.randomUUID().toString(),
                        left = rectInImage.left,
                        top = rectInImage.top,
                        right = rectInImage.right,
                        bottom = rectInImage.bottom,
                        color = activeColor
                    )
                    history = history.commit(history.current + newMask)
                    selectedMaskId = newMask.id
                    syncUi()
                }

                override fun onDoubleTapImage(tapImage: Point2D, hitToleranceImage: Float) {
                    val imgW = originalWidth.toFloat()
                    val imgH = originalHeight.toFloat()
                    val matched = ImageCoordinateMapper.findBestLabelMatch(
                        tapImage = tapImage,
                        labelRects = detectedLabelBounds,
                        hitToleranceImage = hitToleranceImage
                    ) ?: ImageCoordinateMapper.createDefaultBoxAt(tapImage, imgW, imgH)
                        ?: return
                    onMaskCreated(matched)
                }

                override fun onBeginMaskTransform() {
                    preTransformMasks = history.current
                }

                override fun onPreviewMaskTransform(updatedMask: OcclusionMask) {
                    val next = history.current.map { if (it.id == updatedMask.id) updatedMask else it }
                    history = history.copy(current = next)
                    syncCanvasOnly()
                }

                override fun onCommitMaskTransform() {
                    val base = preTransformMasks ?: return
                    preTransformMasks = null
                    val current = history.current
                    if (current != base) {
                        history = history.copy(current = base).commit(current)
                    }
                    syncUi()
                }

                override fun onCancelMaskTransform() {
                    val base = preTransformMasks ?: return
                    preTransformMasks = null
                    history = history.copy(current = base)
                    syncUi()
                }

                override fun onDeleteMask(maskId: String) {
                    val updated = history.current.filterNot { it.id == maskId }
                    if (updated.size != history.current.size) {
                        history = history.commit(updated)
                        if (selectedMaskId == maskId) {
                            selectedMaskId = null
                        }
                        syncUi()
                    }
                }

                override fun onCropRectChanged(rectInImage: Rect2D) {
                    cropRect = rectInImage
                    subtitleText.text = "Crop: ${rectInImage.width.toInt()} × ${rectInImage.height.toInt()} px"
                }
            }
        }
        contentColumn.addView(canvasView)

        hintText = TextView(context).apply {
            text = "Drag to mask • Tap mask to move/resize • Double-tap text to auto-mask"
            textSize = 11f
            setTextColor(Color.parseColor("#64748B"))
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        }
        contentColumn.addView(hintText)

        // 4. Normal editing tool row
        normalToolsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }
        val colorBtnContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(38)).apply {
                marginEnd = dp(6)
            }
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EEF2F7"))
                cornerRadius = 10f * density
                setStroke(dp(1), Color.parseColor("#CBD5E1"))
            }
            setOnClickListener {
                showColorDropdown(anchor = this, currentColor = activeColor) { chosen ->
                    activeColor = chosen
                    syncUi()
                }
            }
        }
        colorSwatchView = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(17), dp(17)).apply {
                marginEnd = dp(4)
            }
        }
        val drawCaretView = TextView(context).apply {
            text = "▾"
            textSize = 12f
            setTextColor(Color.parseColor("#334155"))
        }
        colorBtnContainer.addView(colorSwatchView)
        colorBtnContainer.addView(drawCaretView)

        cropToggleBtn = makeActionButton("Crop", "#EEF2F7", "#0F172A", weight = 1f) {
            enterCropMode()
        }
        undoBtn = makeActionButton("Undo", "#EEF2F7", "#0F172A", weight = 1f) {
            if (history.canUndo) {
                history = history.undo()
                if (selectedMaskId != null && history.current.none { it.id == selectedMaskId }) {
                    selectedMaskId = null
                }
                syncUi()
            }
        }
        clearBtn = makeActionButton("Clear", "#EEF2F7", "#B91C1C", weight = 1f) {
            if (history.current.isNotEmpty()) {
                history = history.commit(emptyList())
                selectedMaskId = null
                syncUi()
            }
        }

        normalToolsRow.addView(colorBtnContainer)
        normalToolsRow.addView(cropToggleBtn, weightedParams(1f, marginEnd = dp(5)))
        normalToolsRow.addView(undoBtn, weightedParams(1f, marginEnd = dp(5)))
        normalToolsRow.addView(clearBtn, weightedParams(1f, marginEnd = 0))
        contentColumn.addView(normalToolsRow)

        // 5. Crop action row (hidden initially)
        cropToolsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }
        cancelCropBtn = makeActionButton("Cancel", "#EEF2F7", "#0F172A", heightDp = 42, weight = 0.9f) {
            exitCropMode()
        }
        fullCropBtn = makeActionButton("Full", "#EEF2F7", "#0F5B94", heightDp = 42, weight = 0.7f) {
            resetCropToFull()
        }
        applyCropBtn = makeActionButton("Apply Crop", "#0F5B94", "#FFFFFF", heightDp = 42, weight = 1.25f) {
            applyCrop()
        }
        cropToolsRow.addView(cancelCropBtn, weightedParams(0.9f, marginEnd = dp(6), heightDp = 42))
        cropToolsRow.addView(fullCropBtn, weightedParams(0.7f, marginEnd = dp(6), heightDp = 42))
        cropToolsRow.addView(applyCropBtn, weightedParams(1.25f, marginEnd = 0, heightDp = 42))
        contentColumn.addView(cropToolsRow)

        // 6. Save / Push actions row
        val savePushRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }
        saveAppBtn = makeActionButton("Save to App", "#0F5B94", "#FFFFFF", heightDp = 44, weight = 1f) {
            saveToAppOnly()
        }
        pushAnkiBtn = makeActionButton("Push to OccluDeck", "#0D9488", "#FFFFFF", heightDp = 44, weight = 1.25f) {
            pushDirectlyToAnkiDroid()
        }
        savePushRow.addView(saveAppBtn, weightedParams(1f, marginEnd = dp(8), heightDp = 44))
        savePushRow.addView(pushAnkiBtn, weightedParams(1.25f, marginEnd = 0, heightDp = 44))
        contentColumn.addView(savePushRow)

        rootContainer.addView(contentColumn)
        metadataOverlayBackdrop = buildMetadataOverlay()
        rootContainer.addView(metadataOverlayBackdrop)
        syncUi()
        runOcrInBackground()
        scope.launch {
            previewAutoTitle = withContext(Dispatchers.IO) {
                projectRepository.peekNextAutoOcclusionTitle()
            }
            if (::rootContainer.isInitialized) {
                syncUi()
            }
        }
        return rootContainer
    }

    private fun buildMetadataOverlay(): FrameLayout {
        val backdrop = FrameLayout(context).apply {
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.argb(130, 15, 23, 42))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(14), dp(18), dp(14), dp(18))
            setOnClickListener { closeMetadataOverlay(commit = true) }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 14f * density
                setStroke(dp(1), Color.parseColor("#CBD5E1"))
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }

        metadataPanelTitle = TextView(context).apply {
            textSize = 15f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.parseColor("#0F172A"))
        }
        card.addView(metadataPanelTitle)

        metadataColorChipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        metadataColorChipsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
            addView(metadataColorChipsRow)
        }
        card.addView(metadataColorChipsScroll)

        metadataScopeHint = TextView(context).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#475569"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        }
        card.addView(metadataScopeHint)

        deckNameEditText = EditText(context).apply {
            hint = "Subdeck name (optional, e.g. respi, renal)"
            textSize = 13f
            setTextColor(Color.parseColor("#0F172A"))
            setHintTextColor(Color.parseColor("#94A3B8"))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F8FAFC"))
                cornerRadius = 10f * density
                setStroke(dp(1), Color.parseColor("#CBD5E1"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }
        card.addView(deckNameEditText)

        frontQuestionEditText = EditText(context).apply {
            hint = "Front question (optional — leave blank for image only)"
            textSize = 13f
            setTextColor(Color.parseColor("#0F172A"))
            setHintTextColor(Color.parseColor("#94A3B8"))
            minLines = 2
            maxLines = 4
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F8FAFC"))
                cornerRadius = 10f * density
                setStroke(dp(1), Color.parseColor("#CBD5E1"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }
        card.addView(frontQuestionEditText)

        extraContentEditText = EditText(context).apply {
            hint = "Extra comments or HTML (optional)"
            textSize = 13f
            setTextColor(Color.parseColor("#0F172A"))
            setHintTextColor(Color.parseColor("#94A3B8"))
            minLines = 2
            maxLines = 5
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F8FAFC"))
                cornerRadius = 10f * density
                setStroke(dp(1), Color.parseColor("#CBD5E1"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }
        card.addView(extraContentEditText)

        tagsEditText = EditText(context).apply {
            hint = "Tags separated by space or comma (optional)"
            textSize = 13f
            setTextColor(Color.parseColor("#0F172A"))
            setHintTextColor(Color.parseColor("#94A3B8"))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F8FAFC"))
                cornerRadius = 10f * density
                setStroke(dp(1), Color.parseColor("#CBD5E1"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }
        card.addView(tagsEditText)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }
        metadataClearBtn = makeActionButton("Clear", "#EEF2F7", "#B91C1C", heightDp = 38, weight = 0.8f) {
            if (editingDeckMode) {
                captureSessionTitle = ""
                deckNameEditText.setText("")
            } else if (editingTagsMode) {
                tags = emptyList()
                tagsEditText.setText("")
            } else {
                val targetColor = editingTargetColor
                if (targetColor == null) {
                    frontQuestion = ""
                    extraContent = ""
                } else {
                    colorCardMetadata.remove(targetColor)
                }
                frontQuestionEditText.setText("")
                extraContentEditText.setText("")
            }
            closeMetadataOverlay(commit = false)
        }
        metadataDoneBtn = makeActionButton("Done", "#0F5B94", "#FFFFFF", heightDp = 38, weight = 1.2f) {
            closeMetadataOverlay(commit = true)
        }
        btnRow.addView(metadataClearBtn, weightedParams(0.8f, marginEnd = dp(8), heightDp = 38))
        btnRow.addView(metadataDoneBtn, weightedParams(1.2f, marginEnd = 0, heightDp = 38))
        card.addView(btnRow)

        backdrop.addView(card)
        return backdrop
    }

    private fun openDeckNameOverlay() {
        editingDeckMode = true
        editingTagsMode = false
        editingTargetColor = null
        metadataPanelTitle.text = "Subdeck / Project Name (Optional)"
        metadataColorChipsScroll.visibility = View.GONE
        metadataScopeHint.visibility = View.VISIBLE
        metadataScopeHint.text = "Exports into ${AnkiExportHelper.OCCLUDECK_PARENT_DECK}::<name>. Leave blank for $previewAutoTitle."
        deckNameEditText.visibility = View.VISIBLE
        frontQuestionEditText.visibility = View.GONE
        extraContentEditText.visibility = View.GONE
        tagsEditText.visibility = View.GONE
        deckNameEditText.setText(captureSessionTitle)
        deckNameEditText.setSelection(deckNameEditText.text?.length ?: 0)
        metadataOverlayBackdrop.visibility = View.VISIBLE
    }

    private fun openMetadataOverlay(tagsMode: Boolean, targetColor: MaskColor? = null) {
        editingDeckMode = false
        editingTagsMode = tagsMode
        editingTargetColor = if (tagsMode) null else targetColor
        deckNameEditText.visibility = View.GONE
        if (tagsMode) {
            metadataPanelTitle.text = "Tags (Optional)"
            metadataColorChipsScroll.visibility = View.GONE
            metadataScopeHint.visibility = View.GONE
            frontQuestionEditText.visibility = View.GONE
            extraContentEditText.visibility = View.GONE
            tagsEditText.visibility = View.VISIBLE
            tagsEditText.setText(tags.joinToString(" "))
            tagsEditText.setSelection(tagsEditText.text?.length ?: 0)
        } else {
            tagsEditText.visibility = View.GONE
            frontQuestionEditText.visibility = View.VISIBLE
            extraContentEditText.visibility = View.VISIBLE
            refreshMetadataColorOverlayUi()
        }
        metadataOverlayBackdrop.visibility = View.VISIBLE
    }

    private fun saveCurrentFieldInputsToState() {
        val front = frontQuestionEditText.text?.toString().orEmpty()
        val extra = extraContentEditText.text?.toString().orEmpty()
        val targetColor = editingTargetColor
        if (targetColor == null) {
            frontQuestion = front
            extraContent = extra
        } else {
            val updated = ColorCardMetadata(frontQuestion = front, extraContent = extra)
            if (updated.isEmpty) {
                colorCardMetadata.remove(targetColor)
            } else {
                colorCardMetadata[targetColor] = updated
            }
        }
    }

    private fun refreshMetadataColorOverlayUi() {
        val groups = history.current.groupIntoColorCards()
        val counts = groups.associate { it.color to it.masks.size }
        val availableColors = buildList {
            groups.forEach { add(it.color) }
            colorCardMetadata.keys.forEach { if (it !in this) add(it) }
            editingTargetColor?.let { if (it !in this) add(it) }
        }

        metadataColorChipsRow.removeAllViews()
        if (availableColors.isNotEmpty()) {
            metadataColorChipsScroll.visibility = View.VISIBLE
            metadataColorChipsRow.addView(
                makeMetadataColorChip(
                    label = if (frontQuestion.isNotBlank() || extraContent.isNotBlank()) "Default •" else "Default",
                    swatchColor = null,
                    isSelected = editingTargetColor == null
                ) {
                    if (editingTargetColor != null) {
                        saveCurrentFieldInputsToState()
                        editingTargetColor = null
                        refreshMetadataColorOverlayUi()
                    }
                }
            )
            availableColors.forEach { color ->
                val count = counts[color] ?: 0
                val hasCustom = colorCardMetadata[color]?.hasAnyMetadata == true
                val label = buildString {
                    append(color.displayName)
                    if (count > 0) append(" ($count)")
                    if (hasCustom) append(" •")
                }
                metadataColorChipsRow.addView(
                    makeMetadataColorChip(
                        label = label,
                        swatchColor = color.argbHex.toInt(),
                        isSelected = editingTargetColor == color
                    ) {
                        if (editingTargetColor != color) {
                            saveCurrentFieldInputsToState()
                            editingTargetColor = color
                            refreshMetadataColorOverlayUi()
                        }
                    }
                )
            }
        } else {
            metadataColorChipsScroll.visibility = View.GONE
        }

        val targetColor = editingTargetColor
        metadataScopeHint.visibility = View.VISIBLE
        if (targetColor == null) {
            metadataPanelTitle.text = "Front & Extra (Optional)"
            metadataScopeHint.text = if (availableColors.isNotEmpty()) {
                "Shared default for cards without unique text. Tap a color above to customize one card."
            } else {
                "Leave blank for pure image occlusion."
            }
            frontQuestionEditText.setText(frontQuestion)
            extraContentEditText.setText(extraContent)
        } else {
            val count = counts[targetColor] ?: 0
            metadataPanelTitle.text = "${targetColor.displayName} Card • Front & Extra"
            metadataScopeHint.text = if (count > 0) {
                "Applies to all $count ${targetColor.displayName} ${if (count == 1) "mask" else "masks"} (1 card). Leave blank to use Default / pure image."
            } else {
                "Unique Front & Extra for ${targetColor.displayName} cards."
            }
            val meta = colorCardMetadata[targetColor]
            frontQuestionEditText.setText(meta?.frontQuestion.orEmpty())
            extraContentEditText.setText(meta?.extraContent.orEmpty())
        }
    }

    private fun makeMetadataColorChip(
        label: String,
        swatchColor: Int?,
        isSelected: Boolean,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            val borderHex = if (isSelected) (swatchColor ?: Color.parseColor("#0F5B94")) else Color.parseColor("#CBD5E1")
            val bgColor = if (isSelected) {
                Color.argb(28, Color.red(borderHex), Color.green(borderHex), Color.blue(borderHex))
            } else {
                Color.parseColor("#F1F5F9")
            }
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = 8f * density
                setStroke(dp(if (isSelected) 2 else 1), borderHex)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(6)
            }
            if (swatchColor != null) {
                addView(
                    View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply {
                            marginEnd = dp(5)
                        }
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(swatchColor)
                        }
                    }
                )
            }
            addView(
                TextView(context).apply {
                    text = label
                    textSize = 11f
                    setTypeface(if (isSelected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT)
                    setTextColor(Color.parseColor("#0F172A"))
                }
            )
            setOnClickListener { onClick() }
        }
    }

    private fun closeMetadataOverlay(commit: Boolean) {
        if (commit) {
            if (editingDeckMode) {
                captureSessionTitle = deckNameEditText.text?.toString()?.trim().orEmpty()
            } else if (editingTagsMode) {
                tags = AnkiExportHelper.parseTagsInput(tagsEditText.text?.toString().orEmpty())
            } else {
                saveCurrentFieldInputsToState()
            }
        }
        editingDeckMode = false
        metadataOverlayBackdrop.visibility = View.GONE
        syncUi()
    }

    fun retryPendingAnkiPush() {
        if (!isBusy && history.current.isNotEmpty()) {
            pushDirectlyToAnkiDroid()
        }
    }

    private fun runOcrInBackground() {
        val bmp = displayBitmap ?: return
        val w = originalWidth
        val h = originalHeight
        ocrJob?.cancel()
        ocrJob = scope.launch {
            detectedLabelBounds = imageProcessor.detectTextLabelBounds(bmp, w, h)
        }
    }

    private fun enterCropMode() {
        val w = untouchedWidth.toFloat()
        val h = untouchedHeight.toFloat()
        if (w <= 0f || h <= 0f) return
        val minSize = ImageCoordinateMapper.minCropSizeInImagePixels(w, h)
        val initialCrop = appliedCropRect?.let { existing ->
            val l = existing.left.coerceIn(0f, (w - minSize).coerceAtLeast(0f))
            val t = existing.top.coerceIn(0f, (h - minSize).coerceAtLeast(0f))
            val r = existing.right.coerceIn((l + minSize).coerceAtMost(w), w)
            val b = existing.bottom.coerceIn((t + minSize).coerceAtMost(h), h)
            Rect2D(l, t, r, b)
        } ?: run {
            val ix = w * 0.05f
            val iy = h * 0.08f
            Rect2D(ix, iy, (w - ix).coerceAtLeast(ix + 32f), (h - iy).coerceAtLeast(iy + 32f))
        }
        isCropping = true
        selectedMaskId = null
        cropRect = initialCrop
        syncUi()
    }

    private fun resetCropToFull() {
        val w = untouchedWidth.toFloat()
        val h = untouchedHeight.toFloat()
        if (w <= 0f || h <= 0f) return
        cropRect = Rect2D(0f, 0f, w, h)
        syncUi()
    }

    private fun exitCropMode() {
        isCropping = false
        cropRect = null
        syncUi()
    }

    private data class MiniCropOutcome(
        val targetFile: File,
        val bitmap: Bitmap,
        val width: Int,
        val height: Int,
        val appliedCrop: Rect2D?,
        val adjustedMasks: List<OcclusionMask>
    )

    private fun applyCrop() {
        val untouchedFile = untouchedImageFile ?: workingImageFile ?: return
        val crop = cropRect ?: return
        if (isBusy) return
        isBusy = true
        applyCropBtn.text = "Cropping..."
        syncUi()

        val fullW = untouchedWidth
        val fullH = untouchedHeight
        val previousCrop = appliedCropRect
        val currentMasks = history.current

        scope.launch {
            val result = runCatching {
                val masksInOriginal = ImageCoordinateMapper.remapMasksToOriginalSpace(
                    masks = currentMasks,
                    previousCropRect = previousCrop
                )
                val isFullOriginal = crop.left <= 2f &&
                    crop.top <= 2f &&
                    crop.right >= fullW - 2f &&
                    crop.bottom >= fullH - 2f

                if (isFullOriginal) {
                    val fullRect = Rect2D(0f, 0f, fullW.toFloat(), fullH.toFloat())
                    val fullBmp = untouchedBitmap?.takeIf { !it.isRecycled }
                        ?: imageProcessor.loadDisplayBitmap(untouchedFile.absolutePath)
                        ?: error("Could not decode original screenshot.")
                    val adjustedMasks = ImageCoordinateMapper.adjustMasksAfterCrop(
                        masks = masksInOriginal,
                        cropRect = fullRect
                    )
                    MiniCropOutcome(
                        targetFile = untouchedFile,
                        bitmap = fullBmp,
                        width = fullW,
                        height = fullH,
                        appliedCrop = null,
                        adjustedMasks = adjustedMasks
                    )
                } else {
                    val cropped = imageProcessor.cropLocalImage(
                        sourceImagePath = untouchedFile.absolutePath,
                        cropRect = crop,
                        projectDir = untouchedFile.parentFile ?: context.cacheDir
                    )
                    val newBmp = imageProcessor.loadDisplayBitmap(cropped.localImagePath)
                        ?: error("Could not decode cropped screenshot.")
                    val adjustedMasks = ImageCoordinateMapper.adjustMasksAfterCrop(
                        masks = masksInOriginal,
                        cropRect = crop
                    )
                    MiniCropOutcome(
                        targetFile = File(cropped.localImagePath),
                        bitmap = newBmp,
                        width = cropped.width,
                        height = cropped.height,
                        appliedCrop = crop,
                        adjustedMasks = adjustedMasks
                    )
                }
            }

            isBusy = false
            applyCropBtn.text = "Apply Crop"
            result.fold(
                onSuccess = { outcome ->
                    val oldFile = workingImageFile
                    val oldBitmap = displayBitmap
                    workingImageFile = outcome.targetFile
                    if (oldFile != null &&
                        oldFile.absolutePath != untouchedFile.absolutePath &&
                        oldFile.absolutePath != outcome.targetFile.absolutePath
                    ) {
                        runCatching { oldFile.delete() }
                    }
                    if (oldBitmap != null &&
                        oldBitmap !== untouchedBitmap &&
                        oldBitmap !== outcome.bitmap
                    ) {
                        oldBitmap.recycle()
                    }
                    if (outcome.appliedCrop == null && untouchedBitmap == null) {
                        untouchedBitmap = outcome.bitmap
                    }
                    displayBitmap = outcome.bitmap
                    originalWidth = outcome.width
                    originalHeight = outcome.height
                    appliedCropRect = outcome.appliedCrop
                    history = MaskHistoryState(current = outcome.adjustedMasks)
                    selectedMaskId = null
                    isCropping = false
                    cropRect = null
                    canvasView.resetViewport()
                    syncUi()
                    runOcrInBackground()
                },
                onFailure = { err ->
                    Toast.makeText(context, err.message ?: "Crop failed", Toast.LENGTH_SHORT).show()
                    syncUi()
                }
            )
        }
    }

    private fun saveToAppOnly() {
        val file = workingImageFile ?: return
        val masks = history.current
        if (masks.isEmpty() || isBusy) return

        isBusy = true
        saveAppBtn.text = "Saving..."
        syncUi()

        scope.launch {
            val title = captureSessionTitle.trim()
            val result = runCatching {
                projectRepository.createProjectFromImageFile(
                    sourceImageFile = file,
                    title = title,
                    imageFileName = "pdf_capture_${System.currentTimeMillis()}.png",
                    masks = masks,
                    sourceType = OccluDeckProject.SOURCE_OVERLAY,
                    lastPushedAtEpochMs = null,
                    untouchedSourceFile = untouchedImageFile,
                    appliedCropRect = appliedCropRect,
                    frontQuestion = frontQuestion,
                    extraContent = extraContent,
                    colorCardMetadata = colorCardMetadata.toMap(),
                    tags = tags
                )
            }
            isBusy = false
            saveAppBtn.text = "Save to App"
            result.fold(
                onSuccess = {
                    cleanupTempFiles()
                    onSavedOrPushed("Saved \"${it.title}\" (${masks.size} masks) inside OccluDeck.")
                },
                onFailure = { err ->
                    Toast.makeText(context, err.message ?: "Save failed", Toast.LENGTH_SHORT).show()
                    syncUi()
                }
            )
        }
    }

    private fun pushDirectlyToAnkiDroid() {
        val file = workingImageFile ?: return
        val masks = history.current
        if (masks.isEmpty() || isBusy) return

        if (ankiDroidExporter.isAnkiDroidAvailable() && !ankiDroidExporter.hasAnkiPermission()) {
            onRequestAnkiPermission()
            return
        }

        isBusy = true
        pushAnkiBtn.text = "Pushing..."
        syncUi()

        scope.launch {
            val title = captureSessionTitle.trim()
            val savedProjectResult = runCatching {
                projectRepository.createProjectFromImageFile(
                    sourceImageFile = file,
                    title = title,
                    imageFileName = "pdf_capture_${System.currentTimeMillis()}.png",
                    masks = masks,
                    sourceType = OccluDeckProject.SOURCE_OVERLAY,
                    lastPushedAtEpochMs = null,
                    untouchedSourceFile = untouchedImageFile,
                    appliedCropRect = appliedCropRect,
                    frontQuestion = frontQuestion,
                    extraContent = extraContent,
                    colorCardMetadata = colorCardMetadata.toMap(),
                    tags = tags
                )
            }
            val project = savedProjectResult.getOrElse { err ->
                isBusy = false
                pushAnkiBtn.text = "Push to OccluDeck"
                Toast.makeText(context, err.message ?: "Failed to prepare card.", Toast.LENGTH_SHORT).show()
                syncUi()
                return@launch
            }

            when (val exportResult = ankiDroidExporter.exportProjectToAnkiDroid(project)) {
                is AnkiExportResult.Success -> {
                    runCatching {
                        projectRepository.saveProject(
                            project.copy(lastPushedAtEpochMs = System.currentTimeMillis())
                        )
                    }
                    isBusy = false
                    pushAnkiBtn.text = "Push to OccluDeck"
                    cleanupTempFiles()
                    onSavedOrPushed(
                        "Pushed ${exportResult.pushedCards} ${if (exportResult.pushedCards == 1) "card" else "cards"} to ${exportResult.deckName}."
                    )
                }

                is AnkiExportResult.PermissionRequired -> {
                    // Delete temporary unpushed duplicate project before asking permission
                    runCatching { projectRepository.deleteProject(project.id) }
                    isBusy = false
                    pushAnkiBtn.text = "Push to OccluDeck"
                    syncUi()
                    onRequestAnkiPermission()
                }

                is AnkiExportResult.AnkiDroidNotInstalled -> {
                    isBusy = false
                    pushAnkiBtn.text = "Push to OccluDeck"
                    cleanupTempFiles()
                    onSavedOrPushed(
                        "AnkiDroid not found. Saved in OccluDeck & ${exportResult.folderDisplayPath}."
                    )
                }

                is AnkiExportResult.Failure -> {
                    isBusy = false
                    pushAnkiBtn.text = "Push to OccluDeck"
                    Toast.makeText(
                        context,
                        "${exportResult.message} Saved inside OccluDeck.",
                        Toast.LENGTH_LONG
                    ).show()
                    syncUi()
                }
            }
        }
    }

    private fun syncCanvasOnly() {
        val activeBmp = if (isCropping) {
            untouchedBitmap?.takeIf { !it.isRecycled } ?: displayBitmap
        } else {
            displayBitmap
        }
        val activeW = if (isCropping && untouchedWidth > 0) untouchedWidth else originalWidth
        val activeH = if (isCropping && untouchedHeight > 0) untouchedHeight else originalHeight
        canvasView.setState(
            bitmap = activeBmp,
            originalWidth = activeW,
            originalHeight = activeH,
            masks = history.current,
            selectedMaskId = selectedMaskId,
            activeDrawColor = activeColor,
            isCropping = isCropping,
            cropRect = cropRect
        )
    }

    private fun syncUi() {
        syncCanvasOnly()

        val activeSubdeck = AnkiExportHelper.buildProjectDeckName(
            captureSessionTitle.ifBlank { previewAutoTitle }
        )
        deckBadgeText.text = "Deck: $activeSubdeck ✎"

        colorSwatchView.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(activeColor.argbHex.toInt())
        }

        if (isCropping) {
            optionalMetadataRow.visibility = View.GONE
            selectedMaskRow.visibility = View.GONE
            normalToolsRow.visibility = View.GONE
            cropToolsRow.visibility = View.VISIBLE
            hintText.text = "Grey area is cropped out • Normal area stays in final card"
            cropRect?.let {
                subtitleText.text = "Crop: ${it.width.toInt()} × ${it.height.toInt()} px"
            }
        } else {
            optionalMetadataRow.visibility = View.VISIBLE
            val hasFields = frontQuestion.isNotBlank() ||
                extraContent.isNotBlank() ||
                colorCardMetadata.values.any { it.hasAnyMetadata }
            fieldsBtn.text = if (hasFields) "Front / Extra • Set" else "Front / Extra"
            fieldsBtn.setTextColor(Color.parseColor(if (hasFields) "#0F5B94" else "#0F172A"))
            fieldsBtn.background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 10f * density
                setStroke(dp(1), Color.parseColor(if (hasFields) "#0F5B94" else "#CBD5E1"))
            }
            tagsBtn.text = if (tags.isNotEmpty()) "Tags (${tags.size})" else "Tags"
            tagsBtn.setTextColor(Color.parseColor(if (tags.isNotEmpty()) "#0F5B94" else "#0F172A"))
            tagsBtn.background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 10f * density
                setStroke(dp(1), Color.parseColor(if (tags.isNotEmpty()) "#0F5B94" else "#CBD5E1"))
            }

            val selectedIdx = selectedMaskId?.let { id -> history.current.indexOfFirst { it.id == id } } ?: -1
            val selectedMask = if (selectedIdx >= 0) history.current[selectedIdx] else null
            if (selectedMask != null) {
                selectedMaskRow.visibility = View.VISIBLE
                val hasCustomColorFields = colorCardMetadata[selectedMask.color]?.hasAnyMetadata == true
                selectedMaskLabel.text = "Mask #${selectedIdx + 1}"
                selectedMaskFieldsBtn.text = if (hasCustomColorFields) "Fields •" else "Front/Extra"
                selectedMaskFieldsBtn.setTextColor(
                    Color.parseColor(if (hasCustomColorFields) "#0F5B94" else "#0F172A")
                )
                selectedMaskFieldsBtn.background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (hasCustomColorFields) "#E0F2FE" else "#EEF2F7"))
                    cornerRadius = 8f * density
                    setStroke(dp(1), Color.parseColor(if (hasCustomColorFields) "#0F5B94" else "#CBD5E1"))
                }
                selectedMaskColorText.text = selectedMask.color.displayName
                selectedMaskColorSwatch.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(selectedMask.color.argbHex.toInt())
                }
            } else {
                selectedMaskRow.visibility = View.GONE
            }

            val cardCount = history.current.groupIntoColorCards().size
            normalToolsRow.visibility = View.VISIBLE
            cropToolsRow.visibility = View.GONE
            hintText.text = "Same color = 1 card • Different colors = separate cards • Double-tap text"
            subtitleText.text = "${originalWidth} × ${originalHeight} px • ${history.current.size} masks ($cardCount ${if (cardCount == 1) "card" else "cards"})"
        }

        val hasMasks = history.current.isNotEmpty()
        val cardCount = history.current.groupIntoColorCards().size
        undoBtn.isEnabled = history.canUndo && !isBusy
        undoBtn.alpha = if (undoBtn.isEnabled) 1f else 0.45f
        clearBtn.isEnabled = hasMasks && !isBusy
        clearBtn.alpha = if (clearBtn.isEnabled) 1f else 0.45f

        saveAppBtn.isEnabled = hasMasks && !isCropping && !isBusy
        saveAppBtn.alpha = if (saveAppBtn.isEnabled) 1f else 0.45f
        pushAnkiBtn.isEnabled = hasMasks && !isCropping && !isBusy
        pushAnkiBtn.alpha = if (pushAnkiBtn.isEnabled) 1f else 0.45f
        pushAnkiBtn.text = if (isBusy && pushAnkiBtn.text == "Pushing...") {
            "Pushing..."
        } else if (cardCount > 0) {
            "Push $cardCount ${if (cardCount == 1) "Card" else "Cards"} to OccluDeck"
        } else {
            "Push to OccluDeck"
        }
    }

    private fun showColorDropdown(
        anchor: View,
        currentColor: MaskColor,
        onSelected: (MaskColor) -> Unit
    ) {
        activeColorDropdownPopup?.dismiss()

        val listColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }

        var popupWindow: PopupWindow? = null
        MaskColor.entries.forEach { option ->
            val isSelected = option == currentColor
            val itemRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(10), dp(9))
                if (isSelected) {
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#E0F2FE"))
                        cornerRadius = 8f * density
                    }
                }
                setOnClickListener {
                    popupWindow?.dismiss()
                    onSelected(option)
                }
            }
            val swatch = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply {
                    marginEnd = dp(10)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(option.argbHex.toInt())
                    setStroke(dp(1), Color.argb(45, 0, 0, 0))
                }
            }
            val label = TextView(context).apply {
                text = option.displayName
                textSize = 13f
                setTypeface(if (isSelected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT)
                setTextColor(Color.parseColor(if (isSelected) "#0F5B94" else "#0F172A"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            itemRow.addView(swatch)
            itemRow.addView(label)
            if (isSelected) {
                val check = TextView(context).apply {
                    text = "✓"
                    textSize = 13f
                    setTypeface(Typeface.DEFAULT_BOLD)
                    setTextColor(Color.parseColor("#0F5B94"))
                }
                itemRow.addView(check)
            }
            listColumn.addView(itemRow)
        }

        val scrollContainer = ScrollView(context).apply {
            addView(listColumn)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 12f * density
                setStroke(dp(1), Color.parseColor("#CBD5E1"))
            }
        }

        popupWindow = PopupWindow(
            scrollContainer,
            dp(168),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            elevation = 16f * density
            setOnDismissListener {
                if (activeColorDropdownPopup === this) {
                    activeColorDropdownPopup = null
                }
            }
        }
        activeColorDropdownPopup = popupWindow
        popupWindow.showAsDropDown(anchor, 0, dp(4))
    }

    fun cleanupTempFiles() {
        activeColorDropdownPopup?.dismiss()
        activeColorDropdownPopup = null
        ocrJob?.cancel()
        val disp = displayBitmap
        val untouch = untouchedBitmap
        if (disp != null && !disp.isRecycled) {
            disp.recycle()
        }
        if (untouch != null && untouch !== disp && !untouch.isRecycled) {
            untouch.recycle()
        }
        displayBitmap = null
        untouchedBitmap = null

        val working = workingImageFile
        val untouched = untouchedImageFile
        if (working != null && working.absolutePath.contains("overlay_capture")) {
            runCatching { working.delete() }
        }
        if (untouched != null &&
            untouched.absolutePath != working?.absolutePath &&
            untouched.absolutePath.contains("overlay_capture")
        ) {
            runCatching { untouched.delete() }
        }
        workingImageFile = null
        untouchedImageFile = null
    }

    private fun makeActionButton(
        label: String,
        bgHex: String,
        textHex: String,
        widthDp: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
        heightDp: Int = 38,
        weight: Float = 0f,
        onClick: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.parseColor(textHex))
            setPadding(dp(8), 0, dp(8), 0)
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 10f * density
            }
            if (weight == 0f) {
                layoutParams = LinearLayout.LayoutParams(
                    if (widthDp > 0) dp(widthDp) else widthDp,
                    dp(heightDp)
                )
            }
            setOnClickListener { onClick() }
        }
    }

    private fun weightedParams(
        weight: Float,
        marginEnd: Int,
        heightDp: Int = 38
    ): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(0, dp(heightDp), weight).apply {
            this.marginEnd = marginEnd
        }
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
