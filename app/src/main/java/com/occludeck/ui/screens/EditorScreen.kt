package com.occludeck.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.occludeck.data.export.AnkiDroidExporter
import com.occludeck.data.export.AnkiExportHelper
import com.occludeck.domain.model.MaskColor
import com.occludeck.domain.model.OcclusionMask
import com.occludeck.geometry.ImageCoordinateMapper
import com.occludeck.geometry.Point2D
import com.occludeck.geometry.Rect2D
import com.occludeck.geometry.ResizeHandle
import com.occludeck.geometry.ViewportTransform
import com.occludeck.ui.components.MaskColorDropdownMenu
import com.occludeck.ui.components.OptionalCardFieldsDialog
import com.occludeck.ui.components.OptionalTagsDialog
import com.occludeck.ui.theme.ClinicalCanvasBackdrop
import com.occludeck.ui.theme.ClinicalOutline
import com.occludeck.ui.theme.ClinicalSurfaceVariant
import com.occludeck.ui.theme.MedicalBlue
import com.occludeck.ui.theme.MedicalTeal
import com.occludeck.ui.viewmodel.EditorUiState
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class ActiveGestureMode {
    NONE,
    DELETE_PENDING,
    DRAW_PENDING,
    DRAWING,
    MOVE_PENDING,
    MOVING,
    RESIZING,
    CROP_RESIZING,
    CROP_MOVING,
    PANNING,
    MULTI_TOUCH
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    uiState: EditorUiState,
    onBackClick: () -> Unit,
    onOpenMaskManagement: () -> Unit,
    onSelectDrawColor: (MaskColor) -> Unit,
    onSelectMask: (String?) -> Unit,
    onAddMask: (Rect2D) -> Unit,
    onDoubleTapMaskAt: (Point2D, Float) -> Unit,
    onBeginMaskTransform: () -> Unit,
    onPreviewMaskTransform: (OcclusionMask) -> Unit,
    onCommitMaskTransform: () -> Unit,
    onCancelMaskTransform: () -> Unit,
    onDeleteMask: (String) -> Unit,
    onSelectSelectedMaskColor: (MaskColor) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClearAllMasks: () -> Unit,
    onEnterCropMode: () -> Unit,
    onUpdateCropRect: (Rect2D) -> Unit,
    onResetCropToFull: () -> Unit,
    onCancelCropMode: () -> Unit,
    onApplyCrop: () -> Unit,
    onPushToAnkiDroid: () -> Unit,
    onAnkiPermissionResult: (Boolean) -> Unit,
    onCommitTitle: (String) -> Unit,
    onFrontQuestionChange: (String) -> Unit,
    onExtraContentChange: (String) -> Unit,
    onAddExtraImage: (Uri) -> Unit,
    onRemoveExtraImage: (String) -> Unit,
    onColorFrontQuestionChange: (MaskColor, String) -> Unit,
    onColorExtraContentChange: (MaskColor, String) -> Unit,
    onAddColorExtraImage: (MaskColor, Uri) -> Unit,
    onRemoveColorExtraImage: (MaskColor, String) -> Unit,
    onClearColorCardMetadata: (MaskColor) -> Unit,
    onAddTags: (String) -> Unit,
    onRemoveTag: (String) -> Unit,
    onClearTags: () -> Unit,
    onViewportTransformChange: (Float, Float, Float) -> Unit,
    onResetViewport: () -> Unit,
    onDismissError: () -> Unit,
    onDismissStatus: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf("") }
    var showCardFieldsDialog by remember { mutableStateOf(false) }
    var cardFieldsTargetColor by remember { mutableStateOf<MaskColor?>(null) }
    var pendingExtraImageTargetColor by remember { mutableStateOf<MaskColor?>(null) }
    var showTagsDialog by remember { mutableStateOf(false) }

    val extraImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val targetColor = pendingExtraImageTargetColor
        pendingExtraImageTargetColor = null
        if (uri != null) {
            if (targetColor != null) {
                onAddColorExtraImage(targetColor, uri)
            } else {
                onAddExtraImage(uri)
            }
        }
    }

    val ankiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onAnkiPermissionResult(granted)
    }

    LaunchedEffect(uiState.needsAnkiPermission) {
        if (uiState.needsAnkiPermission) {
            ankiPermissionLauncher.launch(AnkiDroidExporter.ANKI_PERMISSION)
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        val message = uiState.errorMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Long)
            onDismissError()
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Long)
            onDismissStatus()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (uiState.isCropping) onCancelCropMode() else onBackClick()
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = if (uiState.isCropping) "Cancel crop" else "Back to Home"
                            )
                        }
                    },
                    title = {
                        Column(
                            modifier = Modifier.clickable(
                                enabled = uiState.project != null && !uiState.isCropping,
                                onClick = {
                                    renameInput = uiState.project?.title.orEmpty()
                                    showRenameDialog = true
                                }
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (uiState.isCropping) {
                                        "Crop Image"
                                    } else {
                                        uiState.project?.title ?: "Image Editor"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!uiState.isCropping && uiState.project != null) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = "Rename project subdeck",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            val project = uiState.project
                            if (project != null) {
                                val crop = uiState.cropRect
                                val sub = if (uiState.isCropping && crop != null) {
                                    "Selection: ${crop.width.roundToInt()} × ${crop.height.roundToInt()} px"
                                } else {
                                    "${AnkiExportHelper.buildProjectDeckName(project.title)} • ${project.originalWidth} × ${project.originalHeight} px"
                                }
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        if (!uiState.isCropping) {
                            Button(
                                onClick = onOpenMaskManagement,
                                enabled = uiState.project != null,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .height(42.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Layers,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Masks (${uiState.masks.size})",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                )
                HorizontalDivider(color = ClinicalOutline)
            }
        },
        bottomBar = {
            if (uiState.isCropping) {
                CropBottomDock(
                    cropRect = uiState.cropRect,
                    isApplyingCrop = uiState.isApplyingCrop,
                    onResetToFull = onResetCropToFull,
                    onCancel = onCancelCropMode,
                    onApply = onApplyCrop
                )
            } else {
                EditorBottomDock(
                    activeDrawColor = uiState.activeDrawColor,
                    canUndo = uiState.canUndo,
                    canRedo = uiState.canRedo,
                    hasMasks = uiState.masks.isNotEmpty(),
                    cardCount = uiState.cardCount,
                    canCrop = uiState.project != null && uiState.displayBitmap != null,
                    hasFrontOrExtra = uiState.project?.hasFrontOrExtraMetadata == true,
                    tagsCount = uiState.project?.tags?.size ?: 0,
                    isExportingToAnki = uiState.isExportingToAnki,
                    isZoomedOrPanned = uiState.zoom > 1.01f || abs(uiState.panX) > 1f || abs(uiState.panY) > 1f,
                    onSelectDrawColor = onSelectDrawColor,
                    onEnterCropMode = onEnterCropMode,
                    onUndo = onUndo,
                    onRedo = onRedo,
                    onClearAllClick = { showClearConfirmDialog = true },
                    onResetViewport = onResetViewport,
                    onOpenFieldsModal = {
                        cardFieldsTargetColor = null
                        showCardFieldsDialog = true
                    },
                    onOpenTagsModal = { showTagsDialog = true },
                    onPushToAnkiDroid = onPushToAnkiDroid
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val selectedMask = uiState.selectedMask
            if (!uiState.isCropping && selectedMask != null) {
                SelectedMaskActionBar(
                    maskNumber = uiState.selectedMaskIndex + 1,
                    mask = selectedMask,
                    isTiny = selectedMask.id in uiState.tinyMaskIds,
                    hasCustomColorFields = uiState.project?.hasCustomMetadataForColor(selectedMask.color) == true,
                    onOpenColorFields = {
                        cardFieldsTargetColor = selectedMask.color
                        showCardFieldsDialog = true
                    },
                    onSelectColor = onSelectSelectedMaskColor
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(ClinicalCanvasBackdrop)
            ) {
                when {
                    uiState.isLoading -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }

                    uiState.project == null || uiState.displayBitmap == null -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Unable to load project image.",
                                style = MaterialTheme.typography.titleMedium
                            )
                            OutlinedButton(onClick = onBackClick) {
                                Text("Return Home")
                            }
                        }
                    }

                    else -> {
                        OcclusionEditorCanvas(
                            uiState = uiState,
                            onSelectMask = onSelectMask,
                            onAddMask = onAddMask,
                            onDoubleTapMaskAt = onDoubleTapMaskAt,
                            onBeginMaskTransform = onBeginMaskTransform,
                            onPreviewMaskTransform = onPreviewMaskTransform,
                            onCommitMaskTransform = onCommitMaskTransform,
                            onCancelMaskTransform = onCancelMaskTransform,
                            onDeleteMask = onDeleteMask,
                            onUpdateCropRect = onUpdateCropRect,
                            onViewportTransformChange = onViewportTransformChange
                        )

                        if (!uiState.isCropping) {
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(
                                        enabled = uiState.zoom > 1.01f || abs(uiState.panX) > 1f || abs(uiState.panY) > 1f,
                                        onClick = onResetViewport
                                    ),
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                border = BorderStroke(1.dp, ClinicalOutline)
                            ) {
                                Text(
                                    text = "${(uiState.zoom * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }

                            if (uiState.masks.isEmpty()) {
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 14.dp, start = 16.dp, end = 16.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                    border = BorderStroke(1.dp, ClinicalOutline)
                                ) {
                                    Text(
                                        text = "Drag to draw • Tap mask to move/resize • Double-tap label to auto-mask • Pinch to zoom",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text("Clear all masks?") },
            text = {
                Text("Remove all ${uiState.masks.size} masks from this image? You can still restore them with Undo.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllMasks()
                        showClearConfirmDialog = false
                    }
                ) {
                    Text("Clear All", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Subdeck / Project Name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Each project exports into its own subdeck under OccluDeck in AnkiDroid.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = renameInput,
                        onValueChange = { renameInput = it },
                        label = { Text("Subdeck Name") },
                        placeholder = { Text("e.g. respi, renal") },
                        supportingText = {
                            Text(
                                "AnkiDroid deck: ${
                                    AnkiExportHelper.buildProjectDeckName(
                                        renameInput.ifBlank { uiState.project?.title.orEmpty() }
                                    )
                                }"
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                onCommitTitle(renameInput)
                                showRenameDialog = false
                            }
                        ),
                        trailingIcon = {
                            if (renameInput.isNotEmpty()) {
                                IconButton(onClick = { renameInput = "" }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Clear subdeck name",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCommitTitle(renameInput)
                        showRenameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MedicalBlue,
                        contentColor = Color.White
                    )
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val currentProject = uiState.project
    if (showCardFieldsDialog && currentProject != null) {
        OptionalCardFieldsDialog(
            project = currentProject,
            masks = uiState.masks,
            initialTargetColor = cardFieldsTargetColor,
            extraImageThumbnails = uiState.extraImageThumbnails,
            onDefaultFrontQuestionChange = onFrontQuestionChange,
            onDefaultExtraContentChange = onExtraContentChange,
            onPickDefaultExtraImage = {
                pendingExtraImageTargetColor = null
                extraImagePickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onRemoveDefaultExtraImage = onRemoveExtraImage,
            onColorFrontQuestionChange = onColorFrontQuestionChange,
            onColorExtraContentChange = onColorExtraContentChange,
            onPickColorExtraImage = { targetColor ->
                pendingExtraImageTargetColor = targetColor
                extraImagePickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onRemoveColorExtraImage = onRemoveColorExtraImage,
            onClearColorMetadata = onClearColorCardMetadata,
            onDismiss = { showCardFieldsDialog = false }
        )
    }

    if (showTagsDialog && currentProject != null) {
        OptionalTagsDialog(
            tags = currentProject.tags,
            onAddTags = onAddTags,
            onRemoveTag = onRemoveTag,
            onClearTags = onClearTags,
            onDismiss = { showTagsDialog = false }
        )
    }
}

@Composable
private fun OcclusionEditorCanvas(
    uiState: EditorUiState,
    onSelectMask: (String?) -> Unit,
    onAddMask: (Rect2D) -> Unit,
    onDoubleTapMaskAt: (Point2D, Float) -> Unit,
    onBeginMaskTransform: () -> Unit,
    onPreviewMaskTransform: (OcclusionMask) -> Unit,
    onCommitMaskTransform: () -> Unit,
    onCancelMaskTransform: () -> Unit,
    onDeleteMask: (String) -> Unit,
    onUpdateCropRect: (Rect2D) -> Unit,
    onViewportTransformChange: (Float, Float, Float) -> Unit
) {
    val project = uiState.project ?: return
    val bitmap = uiState.displayBitmap ?: return
    val activeBitmap = if (uiState.isCropping) (uiState.cropPreviewBitmap ?: bitmap) else bitmap
    val activeImageWidth = if (uiState.isCropping) project.effectiveUntouchedWidth else project.originalWidth
    val activeImageHeight = if (uiState.isCropping) project.effectiveUntouchedHeight else project.originalHeight
    val imageBitmap = remember(activeBitmap) { activeBitmap.asImageBitmap() }
    val grayscaleFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var draftRectInImage by remember { mutableStateOf<Rect2D?>(null) }

    val latestState by rememberUpdatedState(uiState)
    val latestOnSelectMask by rememberUpdatedState(onSelectMask)
    val latestOnAddMask by rememberUpdatedState(onAddMask)
    val latestOnDoubleTapMaskAt by rememberUpdatedState(onDoubleTapMaskAt)
    val latestOnBeginMaskTransform by rememberUpdatedState(onBeginMaskTransform)
    val latestOnPreviewMaskTransform by rememberUpdatedState(onPreviewMaskTransform)
    val latestOnCommitMaskTransform by rememberUpdatedState(onCommitMaskTransform)
    val latestOnCancelMaskTransform by rememberUpdatedState(onCancelMaskTransform)
    val latestOnDeleteMask by rememberUpdatedState(onDeleteMask)
    val latestOnUpdateCropRect by rememberUpdatedState(onUpdateCropRect)
    val latestOnViewportChange by rememberUpdatedState(onViewportTransformChange)

    val handleRadiusPx = with(density) { 30.dp.toPx() }
    val deleteButtonDrawRadiusPx = with(density) { 10.dp.toPx() }
    val deleteButtonTouchRadiusPx = with(density) { 24.dp.toPx() }
    val deleteButtonGapPx = with(density) { 6.dp.toPx() }
    val maskTouchPaddingPx = with(density) { 12.dp.toPx() }
    val minDrawScreenPx = with(density) { 14.dp.toPx() }
    val doubleTapMaxDistPx = with(density) { 48.dp.toPx() }
    val doubleTapLabelHitTolerancePx = with(density) { 16.dp.toPx() }
    val tinyScreenThresholdPx = with(density) { 24.dp.toPx() }
    val tinyHaloPadPx = with(density) { 4.dp.toPx() }
    val handleDrawRadiusPx = with(density) { 7.dp.toPx() }
    val cropHandleDrawRadiusPx = with(density) { 9.dp.toPx() }
    val handleBorderPx = with(density) { 2.5.dp.toPx() }
    val badgePaddingHPx = with(density) { 6.dp.toPx() }
    val badgePaddingVPx = with(density) { 2.dp.toPx() }

    fun computeDeleteButtonCenterForMask(
        maskIndex: Int,
        mask: OcclusionMask,
        transform: ViewportTransform,
        isTiny: Boolean
    ): Point2D {
        val screenRect = ImageCoordinateMapper.maskToScreenRect(mask, transform)
        val labelText = if (isTiny) "${maskIndex + 1}!" else "${maskIndex + 1}"
        val measured = textMeasurer.measure(
            text = labelText,
            style = TextStyle(
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        )
        val badgeW = measured.size.width + badgePaddingHPx * 2
        val badgeH = measured.size.height + badgePaddingVPx * 2
        val badgeTop = (screenRect.top - badgeH - if (isTiny) tinyHaloPadPx + 2f else 2f).let { aboveTop ->
            if (aboveTop >= transform.originY) aboveTop else screenRect.bottom + 3f
        }
        val clampedBadgeLeft = screenRect.left.coerceIn(
            transform.originX,
            (transform.originX + transform.renderedWidth - badgeW).coerceAtLeast(transform.originX)
        )
        return ImageCoordinateMapper.maskDeleteButtonCenter(
            screenRect = screenRect,
            transform = transform,
            badgeLeft = clampedBadgeLeft,
            badgeTop = badgeTop,
            badgeWidth = badgeW,
            badgeHeight = badgeH,
            buttonRadiusPx = deleteButtonDrawRadiusPx,
            gapPx = deleteButtonGapPx
        )
    }

    val currentTransform = remember(
        viewportSize,
        activeImageWidth,
        activeImageHeight,
        uiState.zoom,
        uiState.panX,
        uiState.panY
    ) {
        ImageCoordinateMapper.computeTransform(
            viewportWidth = viewportSize.width.toFloat(),
            viewportHeight = viewportSize.height.toFloat(),
            imageWidth = activeImageWidth.toFloat(),
            imageHeight = activeImageHeight.toFloat(),
            zoom = uiState.zoom,
            panX = uiState.panX,
            panY = uiState.panY
        )
    }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewportSize = it }
            .pointerInput(project.id) {
                val touchSlop = viewConfiguration.touchSlop
                var lastUnmaskedTapTimeMs = 0L
                var lastUnmaskedTapScreen: Point2D? = null

                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    val downScreen = Point2D(firstDown.position.x, firstDown.position.y)

                    val stateAtDown = latestState
                    val proj = stateAtDown.project ?: return@awaitEachGesture
                    val imgW = if (stateAtDown.isCropping) {
                        proj.effectiveUntouchedWidth.toFloat()
                    } else {
                        proj.originalWidth.toFloat()
                    }
                    val imgH = if (stateAtDown.isCropping) {
                        proj.effectiveUntouchedHeight.toFloat()
                    } else {
                        proj.originalHeight.toFloat()
                    }

                    fun computeLiveTransform(): ViewportTransform {
                        val s = latestState
                        return ImageCoordinateMapper.computeTransform(
                            viewportWidth = size.width.toFloat(),
                            viewportHeight = size.height.toFloat(),
                            imageWidth = imgW,
                            imageHeight = imgH,
                            zoom = s.zoom,
                            panX = s.panX,
                            panY = s.panY
                        )
                    }

                    val downTransform = computeLiveTransform()
                    val downImagePt = ImageCoordinateMapper.screenToClampedImage(downScreen, downTransform)

                    var mode = ActiveGestureMode.NONE
                    var activeMaskBaseline: OcclusionMask? = null
                    var activeResizeHandle: ResizeHandle? = null
                    var cropBaselineRect: Rect2D? = null
                    var drawStartScreen = downScreen
                    var drawStartImage = downImagePt
                    var drawEndScreen = downScreen
                    var drawEndImage = downImagePt
                    var lastSinglePointerScreen = downScreen
                    var moveStartImage = downImagePt

                    if (stateAtDown.isCropping) {
                        val currentCrop = stateAtDown.cropRect
                        if (currentCrop != null) {
                            val cropHandle = ImageCoordinateMapper.hitTestRectHandle(
                                screenPoint = downScreen,
                                rectInImage = currentCrop,
                                transform = downTransform,
                                handleTouchRadiusPx = handleRadiusPx
                            )
                            if (cropHandle != null) {
                                mode = ActiveGestureMode.CROP_RESIZING
                                cropBaselineRect = currentCrop
                                activeResizeHandle = cropHandle
                            } else {
                                val screenCrop = ImageCoordinateMapper.rectImageToScreen(currentCrop, downTransform)
                                if (downScreen.x in screenCrop.left..screenCrop.right &&
                                    downScreen.y in screenCrop.top..screenCrop.bottom
                                ) {
                                    mode = ActiveGestureMode.CROP_MOVING
                                    cropBaselineRect = currentCrop
                                    moveStartImage = downImagePt
                                }
                            }
                        }
                    } else {
                        // Unified interaction: inline minus button -> corner handle -> existing mask -> draw/double-tap
                        val currentSelected = stateAtDown.selectedMask
                        val currentSelectedIdx = stateAtDown.selectedMaskIndex
                        val hitDeleteButton = if (currentSelected != null && currentSelectedIdx >= 0) {
                            val sc = ImageCoordinateMapper.maskToScreenRect(currentSelected, downTransform)
                            val isTinySel = currentSelected.id in stateAtDown.tinyMaskIds ||
                                sc.width < tinyScreenThresholdPx ||
                                sc.height < tinyScreenThresholdPx
                            val delCenter = computeDeleteButtonCenterForMask(
                                maskIndex = currentSelectedIdx,
                                mask = currentSelected,
                                transform = downTransform,
                                isTiny = isTinySel
                            )
                            ImageCoordinateMapper.isPointNearCenter(
                                point = downScreen,
                                center = delCenter,
                                radiusPx = deleteButtonTouchRadiusPx
                            )
                        } else {
                            false
                        }

                        if (hitDeleteButton && currentSelected != null) {
                            mode = ActiveGestureMode.DELETE_PENDING
                            activeMaskBaseline = currentSelected
                        } else {
                            val hitHandle = if (currentSelected != null) {
                                ImageCoordinateMapper.hitTestHandle(
                                    screenPoint = downScreen,
                                    mask = currentSelected,
                                    transform = downTransform,
                                    handleTouchRadiusPx = handleRadiusPx
                                )
                            } else {
                                null
                            }

                            if (hitHandle != null && currentSelected != null) {
                                mode = ActiveGestureMode.RESIZING
                                activeMaskBaseline = currentSelected
                                activeResizeHandle = hitHandle
                                latestOnBeginMaskTransform()
                            } else {
                                val hitMask = ImageCoordinateMapper.hitTestMask(
                                    screenPoint = downScreen,
                                    masks = stateAtDown.masks,
                                    transform = downTransform,
                                    touchPaddingPx = maskTouchPaddingPx
                                )
                                if (hitMask != null) {
                                    mode = ActiveGestureMode.MOVE_PENDING
                                    activeMaskBaseline = hitMask
                                    moveStartImage = downImagePt
                                } else {
                                    mode = ActiveGestureMode.DRAW_PENDING
                                    drawStartScreen = downScreen
                                    drawStartImage = downImagePt
                                    drawEndScreen = downScreen
                                    drawEndImage = downImagePt
                                }
                            }
                        }
                    }

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressedChanges = event.changes.filter { it.pressed }

                        if (pressedChanges.isEmpty()) {
                            when (mode) {
                                ActiveGestureMode.DELETE_PENDING -> {
                                    lastUnmaskedTapTimeMs = 0L
                                    lastUnmaskedTapScreen = null
                                    val targetMask = activeMaskBaseline
                                    if (targetMask != null &&
                                        hypot(
                                            lastSinglePointerScreen.x - downScreen.x,
                                            lastSinglePointerScreen.y - downScreen.y
                                        ) <= deleteButtonTouchRadiusPx
                                    ) {
                                        latestOnDeleteMask(targetMask.id)
                                    }
                                }
                                ActiveGestureMode.DRAWING -> {
                                    lastUnmaskedTapTimeMs = 0L
                                    lastUnmaskedTapScreen = null
                                    val screenDist = hypot(
                                        drawEndScreen.x - drawStartScreen.x,
                                        drawEndScreen.y - drawStartScreen.y
                                    )
                                    val rect = if (screenDist >= minDrawScreenPx) {
                                        ImageCoordinateMapper.createNormalizedRect(
                                            startImage = drawStartImage,
                                            endImage = drawEndImage,
                                            imageWidth = imgW,
                                            imageHeight = imgH
                                        )
                                    } else {
                                        null
                                    }
                                    draftRectInImage = null
                                    if (rect != null) {
                                        latestOnAddMask(rect)
                                    }
                                }
                                ActiveGestureMode.DRAW_PENDING -> {
                                    draftRectInImage = null
                                    val tapTransform = computeLiveTransform()
                                    if (ImageCoordinateMapper.isPointInsideImageScreenBounds(downScreen, tapTransform)) {
                                        val now = System.currentTimeMillis()
                                        val prev = lastUnmaskedTapScreen
                                        val isDoubleTap = prev != null &&
                                            (now - lastUnmaskedTapTimeMs) <= viewConfiguration.doubleTapTimeoutMillis &&
                                            hypot(downScreen.x - prev.x, downScreen.y - prev.y) <= doubleTapMaxDistPx

                                        if (isDoubleTap) {
                                            lastUnmaskedTapTimeMs = 0L
                                            lastUnmaskedTapScreen = null
                                            val tapImg = ImageCoordinateMapper.screenToClampedImage(downScreen, tapTransform)
                                            val hitTolImg = doubleTapLabelHitTolerancePx / tapTransform.effectiveScale
                                            latestOnDoubleTapMaskAt(tapImg, hitTolImg)
                                        } else {
                                            lastUnmaskedTapTimeMs = now
                                            lastUnmaskedTapScreen = downScreen
                                            latestOnSelectMask(null)
                                        }
                                    } else {
                                        lastUnmaskedTapTimeMs = 0L
                                        lastUnmaskedTapScreen = null
                                        latestOnSelectMask(null)
                                    }
                                }
                                ActiveGestureMode.MOVE_PENDING -> {
                                    lastUnmaskedTapTimeMs = 0L
                                    lastUnmaskedTapScreen = null
                                    activeMaskBaseline?.let { latestOnSelectMask(it.id) }
                                }
                                ActiveGestureMode.MOVING, ActiveGestureMode.RESIZING -> {
                                    lastUnmaskedTapTimeMs = 0L
                                    lastUnmaskedTapScreen = null
                                    latestOnCommitMaskTransform()
                                }
                                else -> {
                                    lastUnmaskedTapTimeMs = 0L
                                    lastUnmaskedTapScreen = null
                                }
                            }
                            break
                        }

                        if (pressedChanges.size >= 2) {
                            lastUnmaskedTapTimeMs = 0L
                            lastUnmaskedTapScreen = null
                            if (latestState.isCropping) {
                                continue
                            }
                            if (mode == ActiveGestureMode.DRAWING || mode == ActiveGestureMode.DRAW_PENDING) {
                                draftRectInImage = null
                            } else if (mode == ActiveGestureMode.MOVING || mode == ActiveGestureMode.RESIZING) {
                                latestOnCancelMaskTransform()
                            }
                            mode = ActiveGestureMode.MULTI_TOUCH

                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = false)
                            if (centroid != Offset.Unspecified) {
                                val liveTransform = computeLiveTransform()
                                val (newZoom, newPan) = ImageCoordinateMapper.zoomAndPanAroundCentroid(
                                    currentTransform = liveTransform,
                                    zoomChange = zoomChange,
                                    panDeltaX = panChange.x,
                                    panDeltaY = panChange.y,
                                    centroidX = centroid.x,
                                    centroidY = centroid.y
                                )
                                latestOnViewportChange(newZoom, newPan.x, newPan.y)
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                            continue
                        }

                        if (mode == ActiveGestureMode.MULTI_TOUCH) {
                            lastSinglePointerScreen = Point2D(
                                pressedChanges.first().position.x,
                                pressedChanges.first().position.y
                            )
                            continue
                        }

                        val change = pressedChanges.first()
                        val currentScreen = Point2D(change.position.x, change.position.y)
                        val liveTransform = computeLiveTransform()

                        when (mode) {
                            ActiveGestureMode.CROP_RESIZING -> {
                                val baseline = cropBaselineRect
                                val handle = activeResizeHandle
                                if (baseline != null && handle != null) {
                                    val curImg = ImageCoordinateMapper.screenToImage(currentScreen, liveTransform)
                                    val nextCrop = ImageCoordinateMapper.resizeCropRect(
                                        cropRect = baseline,
                                        handle = handle,
                                        pointerImage = curImg,
                                        imageWidth = imgW,
                                        imageHeight = imgH
                                    )
                                    latestOnUpdateCropRect(nextCrop)
                                    if (change.positionChanged()) change.consume()
                                }
                            }

                            ActiveGestureMode.CROP_MOVING -> {
                                val baseline = cropBaselineRect
                                if (baseline != null) {
                                    val curImg = ImageCoordinateMapper.screenToImage(currentScreen, liveTransform)
                                    val nextCrop = ImageCoordinateMapper.moveCropRect(
                                        cropRect = baseline,
                                        deltaImageX = curImg.x - moveStartImage.x,
                                        deltaImageY = curImg.y - moveStartImage.y,
                                        imageWidth = imgW,
                                        imageHeight = imgH
                                    )
                                    latestOnUpdateCropRect(nextCrop)
                                    if (change.positionChanged()) change.consume()
                                }
                            }

                            ActiveGestureMode.DRAW_PENDING -> {
                                val distFromDown = hypot(
                                    currentScreen.x - downScreen.x,
                                    currentScreen.y - downScreen.y
                                )
                                if (distFromDown >= touchSlop) {
                                    if (ImageCoordinateMapper.isPointInsideImageScreenBounds(downScreen, liveTransform) ||
                                        ImageCoordinateMapper.isPointInsideImageScreenBounds(currentScreen, liveTransform)
                                    ) {
                                        mode = ActiveGestureMode.DRAWING
                                        drawEndScreen = currentScreen
                                        drawEndImage = ImageCoordinateMapper.screenToClampedImage(currentScreen, liveTransform)
                                        draftRectInImage = Rect2D(
                                            left = minOf(drawStartImage.x, drawEndImage.x),
                                            top = minOf(drawStartImage.y, drawEndImage.y),
                                            right = maxOf(drawStartImage.x, drawEndImage.x),
                                            bottom = maxOf(drawStartImage.y, drawEndImage.y)
                                        )
                                    } else {
                                        mode = ActiveGestureMode.PANNING
                                    }
                                }
                            }

                            ActiveGestureMode.DRAWING -> {
                                drawEndScreen = currentScreen
                                drawEndImage = ImageCoordinateMapper.screenToClampedImage(currentScreen, liveTransform)
                                draftRectInImage = Rect2D(
                                    left = minOf(drawStartImage.x, drawEndImage.x),
                                    top = minOf(drawStartImage.y, drawEndImage.y),
                                    right = maxOf(drawStartImage.x, drawEndImage.x),
                                    bottom = maxOf(drawStartImage.y, drawEndImage.y)
                                )
                                if (change.positionChanged()) change.consume()
                            }

                            ActiveGestureMode.MOVE_PENDING -> {
                                val distFromDown = hypot(
                                    currentScreen.x - downScreen.x,
                                    currentScreen.y - downScreen.y
                                )
                                if (distFromDown >= touchSlop) {
                                    mode = ActiveGestureMode.MOVING
                                    activeMaskBaseline?.let { latestOnSelectMask(it.id) }
                                    latestOnBeginMaskTransform()
                                    val baseline = activeMaskBaseline
                                    if (baseline != null) {
                                        val curImg = ImageCoordinateMapper.screenToImage(currentScreen, liveTransform)
                                        val moved = ImageCoordinateMapper.moveMask(
                                            mask = baseline,
                                            deltaImageX = curImg.x - moveStartImage.x,
                                            deltaImageY = curImg.y - moveStartImage.y,
                                            imageWidth = imgW,
                                            imageHeight = imgH
                                        )
                                        latestOnPreviewMaskTransform(moved)
                                    }
                                }
                            }

                            ActiveGestureMode.MOVING -> {
                                val baseline = activeMaskBaseline
                                if (baseline != null) {
                                    val curImg = ImageCoordinateMapper.screenToImage(currentScreen, liveTransform)
                                    val moved = ImageCoordinateMapper.moveMask(
                                        mask = baseline,
                                        deltaImageX = curImg.x - moveStartImage.x,
                                        deltaImageY = curImg.y - moveStartImage.y,
                                        imageWidth = imgW,
                                        imageHeight = imgH
                                    )
                                    latestOnPreviewMaskTransform(moved)
                                    if (change.positionChanged()) change.consume()
                                }
                            }

                            ActiveGestureMode.RESIZING -> {
                                val baseline = activeMaskBaseline
                                val handle = activeResizeHandle
                                if (baseline != null && handle != null) {
                                    val curImg = ImageCoordinateMapper.screenToImage(currentScreen, liveTransform)
                                    val resized = ImageCoordinateMapper.resizeMask(
                                        mask = baseline,
                                        handle = handle,
                                        pointerImage = curImg,
                                        imageWidth = imgW,
                                        imageHeight = imgH
                                    )
                                    latestOnPreviewMaskTransform(resized)
                                    if (change.positionChanged()) change.consume()
                                }
                            }

                            ActiveGestureMode.PANNING -> {
                                val dx = currentScreen.x - lastSinglePointerScreen.x
                                val dy = currentScreen.y - lastSinglePointerScreen.y
                                val clamped = ImageCoordinateMapper.clampPan(
                                    viewportWidth = liveTransform.viewportWidth,
                                    viewportHeight = liveTransform.viewportHeight,
                                    renderedWidth = liveTransform.renderedWidth,
                                    renderedHeight = liveTransform.renderedHeight,
                                    panX = liveTransform.panX + dx,
                                    panY = liveTransform.panY + dy
                                )
                                latestOnViewportChange(liveTransform.zoom, clamped.x, clamped.y)
                                if (change.positionChanged()) change.consume()
                            }

                            else -> Unit
                        }

                        lastSinglePointerScreen = currentScreen
                    }
                }
            }
    ) {
        if (!currentTransform.isValid) return@Canvas

        drawRect(
            color = Color.White,
            topLeft = Offset(currentTransform.originX, currentTransform.originY),
            size = Size(currentTransform.renderedWidth, currentTransform.renderedHeight)
        )

        val dstOffset = IntOffset(
            currentTransform.originX.roundToInt(),
            currentTransform.originY.roundToInt()
        )
        val dstSize = IntSize(
            currentTransform.renderedWidth.roundToInt().coerceAtLeast(1),
            currentTransform.renderedHeight.roundToInt().coerceAtLeast(1)
        )

        if (uiState.isCropping) {
            // Base layer: entire original photo in grayscale so previously cropped-out parts
            // stay visible in grey and easy to include again.
            drawImage(
                image = imageBitmap,
                dstOffset = dstOffset,
                dstSize = dstSize,
                filterQuality = FilterQuality.Medium,
                colorFilter = grayscaleFilter
            )

            val crop = uiState.cropRect
            if (crop != null) {
                val sc = ImageCoordinateMapper.rectImageToScreen(crop, currentTransform)
                val imgLeft = currentTransform.originX
                val imgTop = currentTransform.originY
                val imgRight = imgLeft + currentTransform.renderedWidth
                val imgBottom = imgTop + currentTransform.renderedHeight
                val scrimColor = Color(0x661E293B)

                if (sc.top > imgTop) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset(imgLeft, imgTop),
                        size = Size(currentTransform.renderedWidth, sc.top - imgTop)
                    )
                }
                if (sc.bottom < imgBottom) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset(imgLeft, sc.bottom),
                        size = Size(currentTransform.renderedWidth, imgBottom - sc.bottom)
                    )
                }
                if (sc.left > imgLeft) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset(imgLeft, sc.top),
                        size = Size(sc.left - imgLeft, sc.height)
                    )
                }
                if (sc.right < imgRight) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset(sc.right, sc.top),
                        size = Size(imgRight - sc.right, sc.height)
                    )
                }

                // Active selection: original image rendered in normal full color
                clipRect(
                    left = sc.left,
                    top = sc.top,
                    right = sc.right,
                    bottom = sc.bottom
                ) {
                    drawImage(
                        image = imageBitmap,
                        dstOffset = dstOffset,
                        dstSize = dstSize,
                        filterQuality = FilterQuality.Medium
                    )
                }

                drawRect(
                    color = Color(0xFFCBD5E1),
                    topLeft = Offset(currentTransform.originX, currentTransform.originY),
                    size = Size(currentTransform.renderedWidth, currentTransform.renderedHeight),
                    style = Stroke(width = 1.dp.toPx())
                )

                // Rule-of-thirds guides inside crop area
                val guideColor = Color.White.copy(alpha = 0.45f)
                val thirdW = sc.width / 3f
                val thirdH = sc.height / 3f
                for (i in 1..2) {
                    drawLine(
                        color = guideColor,
                        start = Offset(sc.left + thirdW * i, sc.top),
                        end = Offset(sc.left + thirdW * i, sc.bottom),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = guideColor,
                        start = Offset(sc.left, sc.top + thirdH * i),
                        end = Offset(sc.right, sc.top + thirdH * i),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                // Crisp crop frame
                drawRect(
                    color = Color.White,
                    topLeft = Offset(sc.left, sc.top),
                    size = Size(sc.width.coerceAtLeast(1f), sc.height.coerceAtLeast(1f)),
                    style = Stroke(width = 2.2.dp.toPx())
                )

                val cropCorners = listOf(
                    Offset(sc.left, sc.top),
                    Offset(sc.right, sc.top),
                    Offset(sc.left, sc.bottom),
                    Offset(sc.right, sc.bottom)
                )
                for (corner in cropCorners) {
                    drawCircle(color = Color.White, radius = cropHandleDrawRadiusPx, center = corner)
                    drawCircle(
                        color = MedicalBlue,
                        radius = cropHandleDrawRadiusPx,
                        center = corner,
                        style = Stroke(width = 3.dp.toPx())
                    )
                }
            }
            return@Canvas
        }

        drawImage(
            image = imageBitmap,
            dstOffset = dstOffset,
            dstSize = dstSize,
            filterQuality = FilterQuality.Medium
        )

        drawRect(
            color = Color(0xFFCBD5E1),
            topLeft = Offset(currentTransform.originX, currentTransform.originY),
            size = Size(currentTransform.renderedWidth, currentTransform.renderedHeight),
            style = Stroke(width = 1.dp.toPx())
        )

        // Render committed masks
        uiState.masks.forEachIndexed { index, mask ->
            val screenRect = ImageCoordinateMapper.maskToScreenRect(mask, currentTransform)
            val isSelected = mask.id == uiState.selectedMaskId
            val isTiny = mask.id in uiState.tinyMaskIds ||
                screenRect.width < tinyScreenThresholdPx ||
                screenRect.height < tinyScreenThresholdPx
            val baseColor = Color(mask.color.argbHex)
            val warningAmber = Color(0xFFD97706)
            val rectTopLeft = Offset(screenRect.left, screenRect.top)
            val rectSize = Size(
                width = screenRect.width.coerceAtLeast(2f),
                height = screenRect.height.coerceAtLeast(2f)
            )

            if (isTiny && !isSelected) {
                drawRect(
                    color = warningAmber,
                    topLeft = Offset(screenRect.left - tinyHaloPadPx, screenRect.top - tinyHaloPadPx),
                    size = Size(
                        width = rectSize.width + tinyHaloPadPx * 2f,
                        height = rectSize.height + tinyHaloPadPx * 2f
                    ),
                    style = Stroke(
                        width = 1.8.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    )
                )
            }

            drawRect(
                color = baseColor.copy(alpha = if (isSelected) 0.44f else 0.34f),
                topLeft = rectTopLeft,
                size = rectSize
            )

            if (isSelected) {
                drawRect(
                    color = Color.White.copy(alpha = 0.92f),
                    topLeft = rectTopLeft,
                    size = rectSize,
                    style = Stroke(width = 4.dp.toPx())
                )
                drawRect(
                    color = baseColor,
                    topLeft = rectTopLeft,
                    size = rectSize,
                    style = Stroke(width = 2.2.dp.toPx())
                )
            } else {
                drawRect(
                    color = baseColor,
                    topLeft = rectTopLeft,
                    size = rectSize,
                    style = Stroke(width = 1.8.dp.toPx())
                )
            }

            val labelText = if (isTiny) "${index + 1}!" else "${index + 1}"
            val measured = textMeasurer.measure(
                text = labelText,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            val badgeW = measured.size.width + badgePaddingHPx * 2
            val badgeH = measured.size.height + badgePaddingVPx * 2
            val badgeLeft = screenRect.left
            val badgeTop = (screenRect.top - badgeH - if (isTiny) tinyHaloPadPx + 2f else 2f).let { aboveTop ->
                if (aboveTop >= currentTransform.originY) aboveTop else screenRect.bottom + 3f
            }
            val clampedBadgeLeft = badgeLeft.coerceIn(
                currentTransform.originX,
                (currentTransform.originX + currentTransform.renderedWidth - badgeW).coerceAtLeast(currentTransform.originX)
            )

            drawRoundRect(
                color = if (isTiny && !isSelected) warningAmber else baseColor,
                topLeft = Offset(clampedBadgeLeft, badgeTop),
                size = Size(badgeW, badgeH),
                cornerRadius = CornerRadius(6f, 6f)
            )
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(clampedBadgeLeft + badgePaddingHPx, badgeTop + badgePaddingVPx)
            )

            if (isSelected) {
                val delCenter = ImageCoordinateMapper.maskDeleteButtonCenter(
                    screenRect = screenRect,
                    transform = currentTransform,
                    badgeLeft = clampedBadgeLeft,
                    badgeTop = badgeTop,
                    badgeWidth = badgeW,
                    badgeHeight = badgeH,
                    buttonRadiusPx = deleteButtonDrawRadiusPx,
                    gapPx = deleteButtonGapPx
                )
                drawCircle(
                    color = Color(0xFFDC2626),
                    radius = deleteButtonDrawRadiusPx,
                    center = Offset(delCenter.x, delCenter.y)
                )
                drawCircle(
                    color = Color.White,
                    radius = deleteButtonDrawRadiusPx,
                    center = Offset(delCenter.x, delCenter.y),
                    style = Stroke(width = 1.6.dp.toPx())
                )
                val minusHalfW = deleteButtonDrawRadiusPx * 0.48f
                drawLine(
                    color = Color.White,
                    start = Offset(delCenter.x - minusHalfW, delCenter.y),
                    end = Offset(delCenter.x + minusHalfW, delCenter.y),
                    strokeWidth = 2.2.dp.toPx()
                )

                val corners = listOf(
                    Offset(screenRect.left, screenRect.top),
                    Offset(screenRect.right, screenRect.top),
                    Offset(screenRect.left, screenRect.bottom),
                    Offset(screenRect.right, screenRect.bottom)
                )
                for (corner in corners) {
                    drawCircle(
                        color = Color.White,
                        radius = handleDrawRadiusPx,
                        center = corner
                    )
                    drawCircle(
                        color = baseColor,
                        radius = handleDrawRadiusPx,
                        center = corner,
                        style = Stroke(width = handleBorderPx)
                    )
                }
            }
        }

        val draft = draftRectInImage
        if (draft != null) {
            val screenDraft = ImageCoordinateMapper.rectImageToScreen(draft, currentTransform)
            val draftColor = Color(uiState.activeDrawColor.argbHex)
            val topLeft = Offset(screenDraft.left, screenDraft.top)
            val draftSize = Size(
                width = screenDraft.width.coerceAtLeast(1f),
                height = screenDraft.height.coerceAtLeast(1f)
            )
            drawRect(
                color = draftColor.copy(alpha = 0.28f),
                topLeft = topLeft,
                size = draftSize
            )
            drawRect(
                color = draftColor,
                topLeft = topLeft,
                size = draftSize,
                style = Stroke(
                    width = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                )
            )
        }
    }
}

@Composable
private fun SelectedMaskActionBar(
    maskNumber: Int,
    mask: OcclusionMask,
    isTiny: Boolean,
    hasCustomColorFields: Boolean,
    onOpenColorFields: () -> Unit,
    onSelectColor: (MaskColor) -> Unit
) {
    var colorMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(Color(mask.color.argbHex))
                    )
                    Column {
                        Text(
                            text = "Mask #$maskNumber",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitleParts = buildList {
                            add("${mask.width.roundToInt()} × ${mask.height.roundToInt()} px")
                            if (isTiny) add("Tiny box")
                            if (hasCustomColorFields) add("Custom text")
                        }
                        Text(
                            text = subtitleParts.joinToString(" • "),
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                isTiny -> Color(0xFFB45309)
                                hasCustomColorFields -> MedicalBlue
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                OutlinedButton(
                    onClick = onOpenColorFields,
                    modifier = Modifier.height(40.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (hasCustomColorFields) MedicalBlue else ClinicalOutline
                    )
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        tint = if (hasCustomColorFields) MedicalBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (hasCustomColorFields) "Fields •" else "Front/Extra",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (hasCustomColorFields) MedicalBlue else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }

                Box {
                    OutlinedButton(
                        onClick = { colorMenuExpanded = true },
                        modifier = Modifier.height(40.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(start = 10.dp, end = 6.dp),
                        border = BorderStroke(1.dp, ClinicalOutline)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(Color(mask.color.argbHex))
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = mask.color.displayName,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.Outlined.ArrowDropDown,
                            contentDescription = "Choose mask color",
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    MaskColorDropdownMenu(
                        expanded = colorMenuExpanded,
                        currentColor = mask.color,
                        onDismissRequest = { colorMenuExpanded = false },
                        onSelectColor = onSelectColor
                    )
                }
            }
            HorizontalDivider(color = ClinicalOutline)
        }
    }
}

@Composable
private fun CropBottomDock(
    cropRect: Rect2D?,
    isApplyingCrop: Boolean,
    onResetToFull: () -> Unit,
    onCancel: () -> Unit,
    onApply: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            HorizontalDivider(color = ClinicalOutline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onResetToFull,
                    enabled = !isApplyingCrop,
                    modifier = Modifier
                        .weight(0.75f)
                        .height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    border = BorderStroke(1.dp, ClinicalOutline)
                ) {
                    Text("Full", style = MaterialTheme.typography.labelLarge)
                }

                OutlinedButton(
                    onClick = onCancel,
                    enabled = !isApplyingCrop,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    border = BorderStroke(1.dp, ClinicalOutline)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }

                Button(
                    onClick = onApply,
                    enabled = cropRect != null && !isApplyingCrop,
                    modifier = Modifier
                        .weight(1.35f)
                        .height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MedicalBlue,
                        contentColor = Color.White
                    )
                ) {
                    if (isApplyingCrop) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Cropping...", style = MaterialTheme.typography.labelLarge)
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Apply Crop", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorBottomDock(
    activeDrawColor: MaskColor,
    canUndo: Boolean,
    canRedo: Boolean,
    hasMasks: Boolean,
    cardCount: Int,
    canCrop: Boolean,
    hasFrontOrExtra: Boolean,
    tagsCount: Int,
    isExportingToAnki: Boolean,
    isZoomedOrPanned: Boolean,
    onSelectDrawColor: (MaskColor) -> Unit,
    onEnterCropMode: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClearAllClick: () -> Unit,
    onResetViewport: () -> Unit,
    onOpenFieldsModal: () -> Unit,
    onOpenTagsModal: () -> Unit,
    onPushToAnkiDroid: () -> Unit
) {
    var drawColorMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            HorizontalDivider(color = ClinicalOutline)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onOpenFieldsModal,
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (hasFrontOrExtra) MedicalBlue else ClinicalOutline
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.EditNote,
                            contentDescription = null,
                            tint = if (hasFrontOrExtra) MedicalBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (hasFrontOrExtra) "Front / Extra • Set" else "Front / Extra",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (hasFrontOrExtra) MedicalBlue else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenTagsModal,
                        modifier = Modifier
                            .weight(0.8f)
                            .height(36.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (tagsCount > 0) MedicalBlue else ClinicalOutline
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.LocalOffer,
                            contentDescription = null,
                            tint = if (tagsCount > 0) MedicalBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (tagsCount > 0) "Tags ($tagsCount)" else "Tags",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (tagsCount > 0) MedicalBlue else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        Surface(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { drawColorMenuExpanded = true },
                            shape = RoundedCornerShape(12.dp),
                            color = ClinicalSurfaceVariant,
                            border = BorderStroke(1.dp, ClinicalOutline)
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(activeDrawColor.argbHex))
                                )
                                Icon(
                                    imageVector = Icons.Outlined.ArrowDropDown,
                                    contentDescription = "Select mask color (${activeDrawColor.displayName})",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        MaskColorDropdownMenu(
                            expanded = drawColorMenuExpanded,
                            currentColor = activeDrawColor,
                            onDismissRequest = { drawColorMenuExpanded = false },
                            onSelectColor = onSelectDrawColor
                        )
                    }

                    EditorActionChip(
                        label = "Crop",
                        icon = Icons.Outlined.Crop,
                        enabled = canCrop,
                        onClick = onEnterCropMode,
                        modifier = Modifier.weight(1f)
                    )
                    EditorActionChip(
                        label = "Undo",
                        icon = Icons.AutoMirrored.Rounded.Undo,
                        enabled = canUndo,
                        onClick = onUndo,
                        modifier = Modifier.weight(1f)
                    )
                    EditorActionChip(
                        label = "Redo",
                        icon = Icons.AutoMirrored.Rounded.Redo,
                        enabled = canRedo,
                        onClick = onRedo,
                        modifier = Modifier.weight(1f)
                    )
                    EditorActionChip(
                        label = "Clear",
                        icon = Icons.Outlined.DeleteSweep,
                        enabled = hasMasks,
                        isDestructive = true,
                        onClick = onClearAllClick,
                        modifier = Modifier.weight(1f)
                    )
                    EditorActionChip(
                        label = "Fit",
                        icon = Icons.Outlined.FitScreen,
                        enabled = isZoomedOrPanned,
                        onClick = onResetViewport,
                        modifier = Modifier.weight(1f)
                    )
                }

                Button(
                    onClick = onPushToAnkiDroid,
                    enabled = hasMasks && !isExportingToAnki,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MedicalTeal,
                        contentColor = Color.White
                    )
                ) {
                    if (isExportingToAnki) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Pushing to OccluDeck...", style = MaterialTheme.typography.labelLarge)
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (cardCount == 0) {
                                "Push Cards to OccluDeck"
                            } else {
                                "Push $cardCount ${if (cardCount == 1) "Card" else "Cards"} to OccluDeck"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
        isDestructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = ClinicalSurfaceVariant.copy(alpha = if (enabled) 1f else 0.55f),
        border = BorderStroke(1.dp, ClinicalOutline.copy(alpha = if (enabled) 1f else 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = contentColor,
                maxLines = 1
            )
        }
    }
}
