package com.occludeck.ui.viewmodel

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.occludeck.data.export.AnkiDroidExporter
import com.occludeck.data.export.AnkiExportResult
import com.occludeck.data.image.ImageProcessor
import com.occludeck.data.storage.AssistantUnlockPreferences
import com.occludeck.data.storage.LocalProjectRepository
import com.occludeck.domain.model.OccluDeckProject
import com.occludeck.domain.model.SelectedImageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeUiState(
    val selectedImage: SelectedImageInfo? = null,
    val selectedPreviewBitmap: Bitmap? = null,
    val newProjectName: String = "",
    val nextAutoProjectTitle: String = "occlusion 1",
    val isInspectingImage: Boolean = false,
    val isCreatingProject: Boolean = false,
    val isLoadingProjects: Boolean = true,
    val isPushingBatchToAnki: Boolean = false,
    val needsAnkiPermission: Boolean = false,
    val isAssistantBallUnlocked: Boolean = false,
    val savedProjects: List<OccluDeckProject> = emptyList(),
    val projectThumbnails: Map<String, Bitmap> = emptyMap(),
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val pendingPushProjects: List<OccluDeckProject>
        get() = savedProjects.filter { it.isPendingAnkiPush }
}

class HomeViewModel(
    private val imageProcessor: ImageProcessor,
    private val projectRepository: LocalProjectRepository,
    private val ankiDroidExporter: AnkiDroidExporter,
    private val assistantUnlockPreferences: AssistantUnlockPreferences
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HomeUiState(isAssistantBallUnlocked = assistantUnlockPreferences.isAssistantUnlocked())
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            assistantUnlockPreferences.isUnlocked.collect { unlocked ->
                _uiState.update { it.copy(isAssistantBallUnlocked = unlocked) }
            }
        }
        refreshProjects()
    }

    fun unlockAssistantBallPermanently() {
        assistantUnlockPreferences.unlockPermanently()
        _uiState.update {
            it.copy(
                isAssistantBallUnlocked = true,
                statusMessage = "Floating PDF Assistant permanently unlocked in the sidebar!"
            )
        }
    }

    fun showStatusMessage(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun refreshProjects() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingProjects = true) }
            val projects = runCatching { projectRepository.loadAllProjects() }
                .getOrElse {
                    _uiState.update { state ->
                        state.copy(
                            isLoadingProjects = false,
                            errorMessage = "Could not load saved projects."
                        )
                    }
                    return@launch
                }

            val thumbnails = mutableMapOf<String, Bitmap>()
            for (project in projects) {
                imageProcessor.loadThumbnailBitmap(project.localImagePath)?.let { bmp ->
                    thumbnails[project.id] = bmp
                }
            }

            val nextAuto = runCatching {
                withContext(Dispatchers.IO) { projectRepository.peekNextAutoOcclusionTitle() }
            }.getOrDefault("occlusion 1")

            _uiState.update {
                it.copy(
                    isLoadingProjects = false,
                    savedProjects = projects,
                    projectThumbnails = thumbnails,
                    nextAutoProjectTitle = nextAuto
                )
            }
        }
    }

    fun pushAllPendingToAnkiDroid() {
        val pending = _uiState.value.pendingPushProjects
        if (pending.isEmpty() || _uiState.value.isPushingBatchToAnki) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isPushingBatchToAnki = true,
                    needsAnkiPermission = false,
                    errorMessage = null,
                    statusMessage = null
                )
            }

            var totalPushedCards = 0
            var totalPushedProjects = 0
            var lastFolderPath: String? = null

            for (project in pending) {
                when (val result = ankiDroidExporter.exportProjectToAnkiDroid(project)) {
                    is AnkiExportResult.Success -> {
                        totalPushedCards += result.pushedCards
                        totalPushedProjects += 1
                        lastFolderPath = result.folderDisplayPath
                        runCatching {
                            projectRepository.saveProject(
                                project.copy(lastPushedAtEpochMs = System.currentTimeMillis())
                            )
                        }
                    }

                    is AnkiExportResult.PermissionRequired -> {
                        _uiState.update {
                            it.copy(
                                isPushingBatchToAnki = false,
                                needsAnkiPermission = true
                            )
                        }
                        refreshProjects()
                        return@launch
                    }

                    is AnkiExportResult.AnkiDroidNotInstalled -> {
                        _uiState.update {
                            it.copy(
                                isPushingBatchToAnki = false,
                                errorMessage = "AnkiDroid was not found. Cards were exported to ${result.folderDisplayPath}."
                            )
                        }
                        refreshProjects()
                        return@launch
                    }

                    is AnkiExportResult.Failure -> {
                        _uiState.update {
                            it.copy(
                                isPushingBatchToAnki = false,
                                errorMessage = result.message
                            )
                        }
                        refreshProjects()
                        return@launch
                    }
                }
            }

            _uiState.update {
                it.copy(
                    isPushingBatchToAnki = false,
                    statusMessage = "Pushed $totalPushedCards ${if (totalPushedCards == 1) "card" else "cards"} from $totalPushedProjects ${if (totalPushedProjects == 1) "subdeck" else "subdecks"} under OccluDeck${lastFolderPath?.let { " ($it)" }.orEmpty()}."
                )
            }
            refreshProjects()
        }
    }

    fun onAnkiPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(needsAnkiPermission = false) }
        if (granted) {
            pushAllPendingToAnkiDroid()
        } else {
            _uiState.update {
                it.copy(errorMessage = "AnkiDroid database permission is needed to push pending cards.")
            }
        }
    }

    fun onImagePicked(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingImage = true, errorMessage = null) }
            val result = runCatching { imageProcessor.inspectGalleryUriWithPreview(uri) }
            result.fold(
                onSuccess = { inspected ->
                    _uiState.update {
                        it.copy(
                            selectedImage = inspected.info,
                            selectedPreviewBitmap = inspected.previewBitmap,
                            isInspectingImage = false
                        )
                    }
                },
                onFailure = { throwable ->
                    _uiState.update {
                        it.copy(
                            isInspectingImage = false,
                            errorMessage = throwable.message
                                ?: "Selected file could not be decoded as an image."
                        )
                    }
                }
            )
        }
    }

    fun onNewProjectNameChange(name: String) {
        _uiState.update { it.copy(newProjectName = name) }
    }

    fun clearSelectedImage() {
        _uiState.update {
            it.copy(
                selectedImage = null,
                selectedPreviewBitmap = null,
                newProjectName = ""
            )
        }
    }

    fun createNewProject(onProjectCreated: (String) -> Unit) {
        val staged = _uiState.value.selectedImage ?: return
        if (_uiState.value.isCreatingProject) return
        val requestedName = _uiState.value.newProjectName

        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingProject = true, errorMessage = null) }
            val result = runCatching {
                projectRepository.createProjectFromSelection(
                    selectedImage = staged,
                    titleOverride = requestedName
                )
            }
            result.fold(
                onSuccess = { project ->
                    _uiState.update {
                        it.copy(
                            selectedImage = null,
                            selectedPreviewBitmap = null,
                            newProjectName = "",
                            isCreatingProject = false
                        )
                    }
                    refreshProjects()
                    onProjectCreated(project.id)
                },
                onFailure = { throwable ->
                    _uiState.update {
                        it.copy(
                            isCreatingProject = false,
                            errorMessage = throwable.message ?: "Failed to create project."
                        )
                    }
                }
            )
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            runCatching { projectRepository.deleteProject(projectId) }
            refreshProjects()
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun dismissStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    class Factory(
        private val imageProcessor: ImageProcessor,
        private val projectRepository: LocalProjectRepository,
        private val ankiDroidExporter: AnkiDroidExporter,
        private val assistantUnlockPreferences: AssistantUnlockPreferences
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HomeViewModel(
                imageProcessor = imageProcessor,
                projectRepository = projectRepository,
                ankiDroidExporter = ankiDroidExporter,
                assistantUnlockPreferences = assistantUnlockPreferences
            ) as T
        }
    }
}
