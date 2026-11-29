package com.occludeck.ui.viewmodel

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.occludeck.data.image.ImageProcessor
import com.occludeck.data.storage.LocalProjectRepository
import com.occludeck.domain.model.OccluDeckProject
import com.occludeck.domain.model.SelectedImageInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val selectedImage: SelectedImageInfo? = null,
    val selectedPreviewBitmap: Bitmap? = null,
    val isInspectingImage: Boolean = false,
    val isCreatingProject: Boolean = false,
    val isLoadingProjects: Boolean = true,
    val savedProjects: List<OccluDeckProject> = emptyList(),
    val projectThumbnails: Map<String, Bitmap> = emptyMap(),
    val errorMessage: String? = null
)

class HomeViewModel(
    private val imageProcessor: ImageProcessor,
    private val projectRepository: LocalProjectRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        refreshProjects()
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

            _uiState.update {
                it.copy(
                    isLoadingProjects = false,
                    savedProjects = projects,
                    projectThumbnails = thumbnails
                )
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

    fun clearSelectedImage() {
        _uiState.update {
            it.copy(
                selectedImage = null,
                selectedPreviewBitmap = null
            )
        }
    }

    fun createNewProject(onProjectCreated: (String) -> Unit) {
        val staged = _uiState.value.selectedImage ?: return
        if (_uiState.value.isCreatingProject) return

        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingProject = true, errorMessage = null) }
            val result = runCatching {
                projectRepository.createProjectFromSelection(staged)
            }
            result.fold(
                onSuccess = { project ->
                    _uiState.update {
                        it.copy(
                            selectedImage = null,
                            selectedPreviewBitmap = null,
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

    class Factory(
        private val imageProcessor: ImageProcessor,
        private val projectRepository: LocalProjectRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HomeViewModel(imageProcessor, projectRepository) as T
        }
    }
}
