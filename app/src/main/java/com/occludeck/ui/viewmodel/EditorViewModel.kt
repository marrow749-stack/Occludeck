package com.occludeck.ui.viewmodel

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class EditorUiState(
    val isLoading: Boolean = true,
    val project: OccluDeckProject? = null,
    val displayBitmap: Bitmap? = null,
    val cropPreviewBitmap: Bitmap? = null,
    val extraImageThumbnails: Map<String, Bitmap> = emptyMap(),
    val detectedLabelBounds: List<Rect2D> = emptyList(),
    val history: MaskHistoryState = MaskHistoryState(),
    val selectedMaskId: String? = null,
    val activeDrawColor: MaskColor = MaskColor.COBALT,
    val zoom: Float = ImageCoordinateMapper.MIN_ZOOM,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val isCropping: Boolean = false,
    val cropRect: Rect2D? = null,
    val isApplyingCrop: Boolean = false,
    val isExportingToAnki: Boolean = false,
    val needsAnkiPermission: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val masks: List<OcclusionMask> get() = history.current
    val cardCount: Int get() = masks.groupIntoColorCards().size
    val canUndo: Boolean get() = history.canUndo
    val canRedo: Boolean get() = history.canRedo
    val selectedMask: OcclusionMask?
        get() = selectedMaskId?.let { id -> masks.firstOrNull { it.id == id } }
    val selectedMaskIndex: Int
        get() = selectedMaskId?.let { id -> masks.indexOfFirst { it.id == id } } ?: -1
    val tinyMaskIds: Set<String>
        get() {
            val proj = project ?: return emptySet()
            val w = proj.originalWidth.toFloat()
            val h = proj.originalHeight.toFloat()
            return masks.filter { ImageCoordinateMapper.isTinyMask(it, w, h) }
                .mapTo(mutableSetOf()) { it.id }
        }
}

/**
 * Shared state holder for Screen 2 (Image Editor) and Screen 3 (Mask Management).
 */
class EditorViewModel(
    private val projectId: String,
    private val imageProcessor: ImageProcessor,
    private val projectRepository: LocalProjectRepository,
    private val ankiDroidExporter: AnkiDroidExporter
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private var preTransformMasks: List<OcclusionMask>? = null
    private var titleSaveJob: Job? = null
    private var metadataSaveJob: Job? = null
    private var lastNonBlankTitle: String = ""

    init {
        loadProject()
    }

    private fun loadProject() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val loaded = runCatching { projectRepository.loadProject(projectId) }.getOrNull()
            if (loaded == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Project could not be found."
                    )
                }
                return@launch
            }
            val bitmap = runCatching {
                imageProcessor.loadDisplayBitmap(loaded.localImagePath)
            }.getOrNull()

            if (bitmap == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        project = loaded,
                        errorMessage = "Original image file could not be decoded."
                    )
                }
                return@launch
            }

            val extraThumbs = mutableMapOf<String, Bitmap>()
            val allExtraPaths = (loaded.extraImagePaths +
                loaded.colorCardMetadata.values.flatMap { it.extraImagePaths }).distinct()
            for (extraPath in allExtraPaths) {
                runCatching { imageProcessor.loadThumbnailBitmap(extraPath) }.getOrNull()?.let { thumb ->
                    extraThumbs[extraPath] = thumb
                }
            }

            if (loaded.title.isNotBlank()) {
                lastNonBlankTitle = loaded.title.trim()
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    project = loaded,
                    displayBitmap = bitmap,
                    extraImageThumbnails = extraThumbs,
                    history = MaskHistoryState(current = loaded.masks),
                    selectedMaskId = null
                )
            }

            runTextOcrInBackground(bitmap, loaded.originalWidth, loaded.originalHeight)
        }
    }

    private fun runTextOcrInBackground(bitmap: Bitmap, originalWidth: Int, originalHeight: Int) {
        viewModelScope.launch {
            val labels = imageProcessor.detectTextLabelBounds(
                displayBitmap = bitmap,
                originalWidth = originalWidth,
                originalHeight = originalHeight
            )
            _uiState.update { it.copy(detectedLabelBounds = labels) }
        }
    }

    fun selectMask(maskId: String?) {
        _uiState.update { state ->
            val exists = maskId != null && state.masks.any { it.id == maskId }
            state.copy(selectedMaskId = if (exists) maskId else null)
        }
    }

    fun addMask(rectInImageCoords: Rect2D) {
        val state = _uiState.value
        val color = state.activeDrawColor
        val newMask = OcclusionMask(
            id = UUID.randomUUID().toString(),
            left = rectInImageCoords.left,
            top = rectInImageCoords.top,
            right = rectInImageCoords.right,
            bottom = rectInImageCoords.bottom,
            color = color
        )
        val nextMasks = state.masks + newMask
        commitMaskList(nextMasks, selectedId = newMask.id)
    }

    fun smartMaskAtDoubleTap(tapImage: Point2D, hitToleranceImage: Float) {
        val state = _uiState.value
        val proj = state.project ?: return
        val imgW = proj.originalWidth.toFloat()
        val imgH = proj.originalHeight.toFloat()

        val matchedLabel = ImageCoordinateMapper.findBestLabelMatch(
            tapImage = tapImage,
            labelRects = state.detectedLabelBounds,
            hitToleranceImage = hitToleranceImage
        )
        val rect = matchedLabel ?: ImageCoordinateMapper.createDefaultBoxAt(
            centerImage = tapImage,
            imageWidth = imgW,
            imageHeight = imgH
        ) ?: return

        addMask(rect)
    }

    fun removeTinyMasks() {
        val state = _uiState.value
        val tinyIds = state.tinyMaskIds
        if (tinyIds.isEmpty()) return
        val nextMasks = state.masks.filterNot { it.id in tinyIds }
        val nextSelected = state.selectedMaskId?.takeUnless { it in tinyIds }
        commitMaskList(nextMasks, selectedId = nextSelected)
    }

    fun beginMaskTransform() {
        preTransformMasks = _uiState.value.masks
    }

    fun previewMaskTransform(updatedMask: OcclusionMask) {
        _uiState.update { state ->
            val next = state.masks.map { if (it.id == updatedMask.id) updatedMask else it }
            state.copy(history = state.history.copy(current = next))
        }
    }

    fun commitMaskTransform() {
        val baseline = preTransformMasks ?: return
        preTransformMasks = null
        val current = _uiState.value.masks
        if (current == baseline) return

        _uiState.update { state ->
            val restoredThenCommitted = state.history
                .copy(current = baseline)
                .commit(current)
            state.copy(history = restoredThenCommitted)
        }
        persistCurrentProject()
    }

    fun cancelMaskTransform() {
        val baseline = preTransformMasks ?: return
        preTransformMasks = null
        _uiState.update { state ->
            state.copy(history = state.history.copy(current = baseline))
        }
    }

    fun deleteMask(maskId: String) {
        val state = _uiState.value
        if (state.masks.none { it.id == maskId }) return
        val nextMasks = state.masks.filterNot { it.id == maskId }
        val nextSelected = if (state.selectedMaskId == maskId) null else state.selectedMaskId
        commitMaskList(nextMasks, selectedId = nextSelected)
    }

    fun cycleSelectedMaskColor() {
        val state = _uiState.value
        val selected = state.selectedMask ?: return
        setMaskColor(selected.id, selected.color.next())
    }

    fun setSelectedMaskColor(color: MaskColor) {
        val selectedId = _uiState.value.selectedMaskId ?: return
        setMaskColor(selectedId, color)
    }

    fun setMaskColor(maskId: String, color: MaskColor) {
        val state = _uiState.value
        val target = state.masks.firstOrNull { it.id == maskId } ?: return
        if (target.color == color) return
        val nextMasks = state.masks.map {
            if (it.id == maskId) it.copy(color = color) else it
        }
        commitMaskList(nextMasks, selectedId = maskId)
    }

    fun setDrawColor(color: MaskColor) {
        _uiState.update { it.copy(activeDrawColor = color) }
    }

    fun clearAllMasks() {
        if (_uiState.value.masks.isEmpty()) return
        commitMaskList(emptyList(), selectedId = null)
    }

    fun undo() {
        val state = _uiState.value
        if (!state.canUndo) return
        val nextHistory = state.history.undo()
        val validSelection = state.selectedMaskId?.takeIf { id ->
            nextHistory.current.any { it.id == id }
        }
        _uiState.update {
            it.copy(
                history = nextHistory,
                selectedMaskId = validSelection
            )
        }
        persistCurrentProject()
    }

    fun redo() {
        val state = _uiState.value
        if (!state.canRedo) return
        val nextHistory = state.history.redo()
        val validSelection = state.selectedMaskId?.takeIf { id ->
            nextHistory.current.any { it.id == id }
        }
        _uiState.update {
            it.copy(
                history = nextHistory,
                selectedMaskId = validSelection
            )
        }
        persistCurrentProject()
    }

    fun updateViewportTransform(zoom: Float, panX: Float, panY: Float) {
        _uiState.update {
            it.copy(
                zoom = zoom.coerceIn(ImageCoordinateMapper.MIN_ZOOM, ImageCoordinateMapper.MAX_ZOOM),
                panX = panX,
                panY = panY
            )
        }
    }

    fun resetViewport() {
        _uiState.update {
            it.copy(
                zoom = ImageCoordinateMapper.MIN_ZOOM,
                panX = 0f,
                panY = 0f
            )
        }
    }

    fun enterCropMode() {
        val state = _uiState.value
        val project = state.project ?: return
        val w = project.effectiveUntouchedWidth.toFloat()
        val h = project.effectiveUntouchedHeight.toFloat()
        if (w <= 0f || h <= 0f) return

        val initialCrop = project.appliedCropRect?.let { existing ->
            val minSize = ImageCoordinateMapper.minCropSizeInImagePixels(w, h)
            val l = existing.left.coerceIn(0f, (w - minSize).coerceAtLeast(0f))
            val t = existing.top.coerceIn(0f, (h - minSize).coerceAtLeast(0f))
            val r = existing.right.coerceIn((l + minSize).coerceAtMost(w), w)
            val b = existing.bottom.coerceIn((t + minSize).coerceAtMost(h), h)
            Rect2D(l, t, r, b)
        } ?: run {
            val insetX = w * 0.04f
            val insetY = h * 0.04f
            Rect2D(
                left = insetX,
                top = insetY,
                right = (w - insetX).coerceAtLeast(insetX + 32f),
                bottom = (h - insetY).coerceAtLeast(insetY + 32f)
            )
        }

        val untouchedPath = project.effectiveUntouchedImagePath
        if (untouchedPath == project.localImagePath && state.displayBitmap != null) {
            _uiState.update {
                it.copy(
                    isCropping = true,
                    selectedMaskId = null,
                    cropPreviewBitmap = state.displayBitmap,
                    zoom = ImageCoordinateMapper.MIN_ZOOM,
                    panX = 0f,
                    panY = 0f,
                    cropRect = initialCrop
                )
            }
            return
        }

        val cachedCropBmp = state.cropPreviewBitmap
        if (cachedCropBmp != null && !cachedCropBmp.isRecycled) {
            _uiState.update {
                it.copy(
                    isCropping = true,
                    selectedMaskId = null,
                    zoom = ImageCoordinateMapper.MIN_ZOOM,
                    panX = 0f,
                    panY = 0f,
                    cropRect = initialCrop
                )
            }
            return
        }

        viewModelScope.launch {
            val loadedFull = runCatching {
                imageProcessor.loadDisplayBitmap(untouchedPath)
            }.getOrNull() ?: state.displayBitmap

            _uiState.update {
                it.copy(
                    isCropping = true,
                    selectedMaskId = null,
                    cropPreviewBitmap = loadedFull,
                    zoom = ImageCoordinateMapper.MIN_ZOOM,
                    panX = 0f,
                    panY = 0f,
                    cropRect = initialCrop
                )
            }
        }
    }

    fun updateCropRect(rect: Rect2D) {
        _uiState.update { it.copy(cropRect = rect) }
    }

    fun resetCropToFullImage() {
        val project = _uiState.value.project ?: return
        val w = project.effectiveUntouchedWidth.toFloat()
        val h = project.effectiveUntouchedHeight.toFloat()
        if (w <= 0f || h <= 0f) return
        _uiState.update {
            it.copy(cropRect = Rect2D(0f, 0f, w, h))
        }
    }

    fun cancelCropMode() {
        _uiState.update {
            it.copy(
                isCropping = false,
                cropRect = null
            )
        }
    }

    fun applyCrop() {
        val state = _uiState.value
        val project = state.project ?: return
        val cropRect = state.cropRect ?: return
        if (state.isApplyingCrop) return

        viewModelScope.launch {
            _uiState.update { it.copy(isApplyingCrop = true, errorMessage = null) }
            val result = runCatching {
                val oldFile = File(project.localImagePath)
                val untouchedPath = project.effectiveUntouchedImagePath
                val untouchedW = project.effectiveUntouchedWidth
                val untouchedH = project.effectiveUntouchedHeight
                val projectDir = File(untouchedPath).parentFile
                    ?: oldFile.parentFile
                    ?: error("Project folder missing.")

                val masksInOriginalSpace = ImageCoordinateMapper.remapMasksToOriginalSpace(
                    masks = state.masks,
                    previousCropRect = project.appliedCropRect
                )

                val isFullOriginal = cropRect.left <= 2f &&
                    cropRect.top <= 2f &&
                    cropRect.right >= untouchedW - 2f &&
                    cropRect.bottom >= untouchedH - 2f

                val (targetPath, targetW, targetH, nextCropRect, adjustedMasks) = if (isFullOriginal) {
                    val fullRect = Rect2D(0f, 0f, untouchedW.toFloat(), untouchedH.toFloat())
                    val remapped = ImageCoordinateMapper.adjustMasksAfterCrop(masksInOriginalSpace, fullRect)
                    CropApplyOutput(
                        localPath = untouchedPath,
                        width = untouchedW,
                        height = untouchedH,
                        appliedCrop = null,
                        masks = remapped
                    )
                } else {
                    val cropped = imageProcessor.cropLocalImage(
                        sourceImagePath = untouchedPath,
                        cropRect = cropRect,
                        projectDir = projectDir
                    )
                    val remapped = ImageCoordinateMapper.adjustMasksAfterCrop(
                        masks = masksInOriginalSpace,
                        cropRect = cropRect
                    )
                    CropApplyOutput(
                        localPath = cropped.localImagePath,
                        width = cropped.width,
                        height = cropped.height,
                        appliedCrop = cropRect,
                        masks = remapped
                    )
                }

                val newBitmap = imageProcessor.loadDisplayBitmap(targetPath)
                    ?: error("Failed to decode cropped image.")

                val updatedProject = project.copy(
                    localImagePath = targetPath,
                    originalWidth = targetW,
                    originalHeight = targetH,
                    masks = adjustedMasks,
                    untouchedImagePath = untouchedPath,
                    untouchedWidth = untouchedW,
                    untouchedHeight = untouchedH,
                    appliedCropRect = nextCropRect
                )
                val savedProject = projectRepository.saveProject(updatedProject)
                if (oldFile.exists() &&
                    oldFile.absolutePath != untouchedPath &&
                    oldFile.absolutePath != targetPath
                ) {
                    runCatching { oldFile.delete() }
                }
                Triple(savedProject, newBitmap, adjustedMasks)
            }

            result.fold(
                onSuccess = { (savedProject, newBitmap, adjustedMasks) ->
                    _uiState.update {
                        it.copy(
                            isCropping = false,
                            cropRect = null,
                            isApplyingCrop = false,
                            project = savedProject,
                            displayBitmap = newBitmap,
                            detectedLabelBounds = emptyList(),
                            history = MaskHistoryState(current = adjustedMasks),
                            selectedMaskId = null,
                            zoom = ImageCoordinateMapper.MIN_ZOOM,
                            panX = 0f,
                            panY = 0f,
                            statusMessage = if (savedProject.appliedCropRect == null) {
                                "Restored full image (${savedProject.originalWidth} × ${savedProject.originalHeight} px)"
                            } else {
                                "Cropped to ${savedProject.originalWidth} × ${savedProject.originalHeight} px"
                            }
                        )
                    }
                    runTextOcrInBackground(
                        bitmap = newBitmap,
                        originalWidth = savedProject.originalWidth,
                        originalHeight = savedProject.originalHeight
                    )
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isApplyingCrop = false,
                            errorMessage = err.message ?: "Failed to crop image."
                        )
                    }
                }
            )
        }
    }

    private data class CropApplyOutput(
        val localPath: String,
        val width: Int,
        val height: Int,
        val appliedCrop: Rect2D?,
        val masks: List<OcclusionMask>
    )

    fun pushToAnkiDroid() {
        val state = _uiState.value
        val project = state.project ?: return
        if (state.isExportingToAnki) return

        if (state.masks.isEmpty()) {
            _uiState.update {
                it.copy(errorMessage = "Add at least one mask before pushing to AnkiDroid.")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExportingToAnki = true,
                    needsAnkiPermission = false,
                    errorMessage = null,
                    statusMessage = null
                )
            }
            val resolvedTitle = project.title.trim().ifEmpty {
                projectRepository.nextAutoOcclusionTitle().also { allocated ->
                    lastNonBlankTitle = allocated
                }
            }
            val currentProject = project.copy(
                title = resolvedTitle,
                masks = state.masks
            )
            if (currentProject.title != project.title) {
                _uiState.update { it.copy(project = it.project?.copy(title = resolvedTitle)) }
            }
            val result = ankiDroidExporter.exportProjectToAnkiDroid(currentProject)
            when (result) {
                is AnkiExportResult.Success -> {
                    val pushedProject = currentProject.copy(lastPushedAtEpochMs = System.currentTimeMillis())
                    runCatching { projectRepository.saveProject(pushedProject) }
                    _uiState.update {
                        it.copy(
                            isExportingToAnki = false,
                            project = pushedProject,
                            statusMessage = "Pushed ${result.pushedCards} ${if (result.pushedCards == 1) "card" else "cards"} to AnkiDroid deck \"${result.deckName}\" & saved in ${result.folderDisplayPath}"
                        )
                    }
                }
                is AnkiExportResult.PermissionRequired -> {
                    _uiState.update {
                        it.copy(
                            isExportingToAnki = false,
                            needsAnkiPermission = true
                        )
                    }
                }
                is AnkiExportResult.AnkiDroidNotInstalled -> {
                    _uiState.update {
                        it.copy(
                            isExportingToAnki = false,
                            errorMessage = "AnkiDroid was not found. ${result.savedCards} cards were saved to ${result.folderDisplayPath}."
                        )
                    }
                }
                is AnkiExportResult.Failure -> {
                    val folderSuffix = result.folderDisplayPath?.let { " Cards saved in $it." }.orEmpty()
                    _uiState.update {
                        it.copy(
                            isExportingToAnki = false,
                            errorMessage = "${result.message}$folderSuffix"
                        )
                    }
                }
            }
        }
    }

    fun onAnkiPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(needsAnkiPermission = false) }
        if (granted) {
            pushToAnkiDroid()
        } else {
            _uiState.update {
                it.copy(
                    errorMessage = "AnkiDroid database permission is needed to push cards into OccluDeck."
                )
            }
        }
    }

    fun updateTitle(newTitle: String) {
        val currentProject = _uiState.value.project ?: return
        if (currentProject.title == newTitle) return
        if (newTitle.isNotBlank()) {
            lastNonBlankTitle = newTitle.trim()
        }
        val updatedProject = currentProject.copy(title = newTitle)
        _uiState.update { it.copy(project = updatedProject) }

        titleSaveJob?.cancel()
        titleSaveJob = viewModelScope.launch {
            delay(300L)
            persistCurrentProject()
        }
    }

    fun commitProjectTitle(rawTitle: String) {
        val currentProject = _uiState.value.project ?: return
        titleSaveJob?.cancel()
        viewModelScope.launch {
            val trimmed = rawTitle.trim()
            val finalTitle = if (trimmed.isNotEmpty()) {
                trimmed
            } else if (AnkiExportHelper.extractOcclusionIndex(lastNonBlankTitle) != null) {
                lastNonBlankTitle
            } else {
                projectRepository.nextAutoOcclusionTitle()
            }
            lastNonBlankTitle = finalTitle
            val updatedProject = currentProject.copy(
                title = finalTitle,
                masks = _uiState.value.masks
            )
            _uiState.update { it.copy(project = updatedProject) }
            runCatching { projectRepository.saveProject(updatedProject) }
        }
    }

    fun updateFrontQuestion(question: String) {
        val currentProject = _uiState.value.project ?: return
        if (currentProject.frontQuestion == question) return
        _uiState.update { it.copy(project = currentProject.copy(frontQuestion = question)) }
        scheduleMetadataPersist()
    }

    fun updateExtraContent(extra: String) {
        val currentProject = _uiState.value.project ?: return
        if (currentProject.extraContent == extra) return
        _uiState.update { it.copy(project = currentProject.copy(extraContent = extra)) }
        scheduleMetadataPersist()
    }

    fun addExtraImage(uri: Uri) {
        val currentProject = _uiState.value.project ?: return
        viewModelScope.launch {
            val result = runCatching {
                val copiedPath = projectRepository.copyExtraImageToProject(currentProject.id, uri)
                val thumb = imageProcessor.loadThumbnailBitmap(copiedPath)
                copiedPath to thumb
            }
            result.fold(
                onSuccess = { (copiedPath, thumb) ->
                    _uiState.update { latest ->
                        val latestProj = latest.project ?: return@update latest
                        val updatedPaths = latestProj.extraImagePaths + copiedPath
                        val updatedThumbs = if (thumb != null) {
                            latest.extraImageThumbnails + (copiedPath to thumb)
                        } else {
                            latest.extraImageThumbnails
                        }
                        latest.copy(
                            project = latestProj.copy(extraImagePaths = updatedPaths),
                            extraImageThumbnails = updatedThumbs
                        )
                    }
                    persistCurrentProject()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.message ?: "Could not attach extra image.")
                    }
                }
            )
        }
    }

    fun removeExtraImage(path: String) {
        val currentProject = _uiState.value.project ?: return
        if (path !in currentProject.extraImagePaths) return
        val nextPaths = currentProject.extraImagePaths.filterNot { it == path }
        val updatedProject = currentProject.copy(extraImagePaths = nextPaths)
        val stillReferenced = isExtraImageStillReferenced(updatedProject, path)
        _uiState.update {
            it.copy(
                project = updatedProject,
                extraImageThumbnails = if (stillReferenced) it.extraImageThumbnails else it.extraImageThumbnails - path
            )
        }
        if (!stillReferenced) {
            viewModelScope.launch {
                projectRepository.deleteExtraImageFile(path)
            }
        }
        persistCurrentProject()
    }

    fun updateColorFrontQuestion(color: MaskColor, question: String) {
        val currentProject = _uiState.value.project ?: return
        val currentColorMeta = currentProject.colorCardMetadata[color] ?: ColorCardMetadata()
        if (currentColorMeta.frontQuestion == question) return
        val updatedColorMeta = currentColorMeta.copy(frontQuestion = question)
        val nextMap = if (updatedColorMeta.isEmpty) {
            currentProject.colorCardMetadata - color
        } else {
            currentProject.colorCardMetadata + (color to updatedColorMeta)
        }
        _uiState.update { it.copy(project = currentProject.copy(colorCardMetadata = nextMap)) }
        scheduleMetadataPersist()
    }

    fun updateColorExtraContent(color: MaskColor, extra: String) {
        val currentProject = _uiState.value.project ?: return
        val currentColorMeta = currentProject.colorCardMetadata[color] ?: ColorCardMetadata()
        if (currentColorMeta.extraContent == extra) return
        val updatedColorMeta = currentColorMeta.copy(extraContent = extra)
        val nextMap = if (updatedColorMeta.isEmpty) {
            currentProject.colorCardMetadata - color
        } else {
            currentProject.colorCardMetadata + (color to updatedColorMeta)
        }
        _uiState.update { it.copy(project = currentProject.copy(colorCardMetadata = nextMap)) }
        scheduleMetadataPersist()
    }

    fun addColorExtraImage(color: MaskColor, uri: Uri) {
        val currentProject = _uiState.value.project ?: return
        viewModelScope.launch {
            val result = runCatching {
                val copiedPath = projectRepository.copyExtraImageToProject(currentProject.id, uri)
                val thumb = imageProcessor.loadThumbnailBitmap(copiedPath)
                copiedPath to thumb
            }
            result.fold(
                onSuccess = { (copiedPath, thumb) ->
                    _uiState.update { latest ->
                        val latestProj = latest.project ?: return@update latest
                        val existingMeta = latestProj.colorCardMetadata[color] ?: ColorCardMetadata()
                        val updatedMeta = existingMeta.copy(
                            extraImagePaths = existingMeta.extraImagePaths + copiedPath
                        )
                        val updatedThumbs = if (thumb != null) {
                            latest.extraImageThumbnails + (copiedPath to thumb)
                        } else {
                            latest.extraImageThumbnails
                        }
                        latest.copy(
                            project = latestProj.copy(
                                colorCardMetadata = latestProj.colorCardMetadata + (color to updatedMeta)
                            ),
                            extraImageThumbnails = updatedThumbs
                        )
                    }
                    persistCurrentProject()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.message ?: "Could not attach extra image.")
                    }
                }
            )
        }
    }

    fun removeColorExtraImage(color: MaskColor, path: String) {
        val currentProject = _uiState.value.project ?: return
        val currentColorMeta = currentProject.colorCardMetadata[color] ?: return
        if (path !in currentColorMeta.extraImagePaths) return
        val nextPaths = currentColorMeta.extraImagePaths.filterNot { it == path }
        val updatedColorMeta = currentColorMeta.copy(extraImagePaths = nextPaths)
        val nextMap = if (updatedColorMeta.isEmpty) {
            currentProject.colorCardMetadata - color
        } else {
            currentProject.colorCardMetadata + (color to updatedColorMeta)
        }
        val updatedProject = currentProject.copy(colorCardMetadata = nextMap)
        val stillReferenced = isExtraImageStillReferenced(updatedProject, path)
        _uiState.update {
            it.copy(
                project = updatedProject,
                extraImageThumbnails = if (stillReferenced) it.extraImageThumbnails else it.extraImageThumbnails - path
            )
        }
        if (!stillReferenced) {
            viewModelScope.launch {
                projectRepository.deleteExtraImageFile(path)
            }
        }
        persistCurrentProject()
    }

    fun clearColorCardMetadata(color: MaskColor) {
        val currentProject = _uiState.value.project ?: return
        val removedMeta = currentProject.colorCardMetadata[color] ?: return
        val updatedProject = currentProject.copy(
            colorCardMetadata = currentProject.colorCardMetadata - color
        )
        val unreferencedPaths = removedMeta.extraImagePaths.filterNot { path ->
            isExtraImageStillReferenced(updatedProject, path)
        }
        _uiState.update {
            it.copy(
                project = updatedProject,
                extraImageThumbnails = it.extraImageThumbnails - unreferencedPaths.toSet()
            )
        }
        if (unreferencedPaths.isNotEmpty()) {
            viewModelScope.launch {
                unreferencedPaths.forEach { path ->
                    projectRepository.deleteExtraImageFile(path)
                }
            }
        }
        persistCurrentProject()
    }

    private fun isExtraImageStillReferenced(project: OccluDeckProject, path: String): Boolean {
        return path in project.extraImagePaths ||
            project.colorCardMetadata.values.any { path in it.extraImagePaths }
    }

    fun addTags(rawInput: String) {
        val currentProject = _uiState.value.project ?: return
        val parsed = AnkiExportHelper.parseTagsInput(rawInput)
        if (parsed.isEmpty()) return
        val merged = (currentProject.tags + parsed).distinct()
        if (merged == currentProject.tags) return
        _uiState.update { it.copy(project = currentProject.copy(tags = merged)) }
        persistCurrentProject()
    }

    fun removeTag(tag: String) {
        val currentProject = _uiState.value.project ?: return
        val updated = currentProject.tags.filterNot { it == tag }
        if (updated.size == currentProject.tags.size) return
        _uiState.update { it.copy(project = currentProject.copy(tags = updated)) }
        persistCurrentProject()
    }

    fun clearTags() {
        val currentProject = _uiState.value.project ?: return
        if (currentProject.tags.isEmpty()) return
        _uiState.update { it.copy(project = currentProject.copy(tags = emptyList())) }
        persistCurrentProject()
    }

    private fun scheduleMetadataPersist() {
        metadataSaveJob?.cancel()
        metadataSaveJob = viewModelScope.launch {
            delay(300L)
            persistCurrentProject()
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun dismissStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun commitMaskList(nextMasks: List<OcclusionMask>, selectedId: String?) {
        _uiState.update { state ->
            state.copy(
                history = state.history.commit(nextMasks),
                selectedMaskId = selectedId
            )
        }
        persistCurrentProject()
    }

    private fun persistCurrentProject() {
        val state = _uiState.value
        val project = state.project ?: return
        val resolvedTitle = project.title.trim()
            .ifEmpty { lastNonBlankTitle.ifBlank { projectRepository.peekNextAutoOcclusionTitle() } }
        val toSave = project.copy(
            title = resolvedTitle,
            masks = state.masks
        )
        viewModelScope.launch {
            withContext(NonCancellable) {
                runCatching { projectRepository.saveProject(toSave) }
                    .onSuccess { saved ->
                        _uiState.update { latest ->
                            latest.copy(
                                project = latest.project?.copy(updatedAtEpochMs = saved.updatedAtEpochMs)
                            )
                        }
                    }
            }
        }
    }

    override fun onCleared() {
        titleSaveJob?.cancel()
        metadataSaveJob?.cancel()
        val state = _uiState.value
        val project = state.project
        if (project != null) {
            val resolvedTitle = project.title.trim()
                .ifEmpty { lastNonBlankTitle.ifBlank { projectRepository.peekNextAutoOcclusionTitle() } }
            val toSave = project.copy(
                title = resolvedTitle,
                masks = state.masks
            )
            kotlinx.coroutines.CoroutineScope(NonCancellable).launch {
                runCatching { projectRepository.saveProject(toSave) }
            }
        }
        super.onCleared()
    }

    class Factory(
        private val projectId: String,
        private val imageProcessor: ImageProcessor,
        private val projectRepository: LocalProjectRepository,
        private val ankiDroidExporter: AnkiDroidExporter
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return EditorViewModel(
                projectId = projectId,
                imageProcessor = imageProcessor,
                projectRepository = projectRepository,
                ankiDroidExporter = ankiDroidExporter
            ) as T
        }
    }
}
