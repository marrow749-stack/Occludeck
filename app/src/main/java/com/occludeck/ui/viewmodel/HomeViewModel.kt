package com.occludeck.ui.viewmodel

import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.occludeck.data.export.AnkiDroidExporter
import com.occludeck.data.export.AnkiExportResult
import com.occludeck.data.image.ImageProcessor
import com.occludeck.data.storage.LocalProjectRepository
import com.occludeck.data.subscription.EntitlementRepository
import com.occludeck.data.subscription.PlayBillingManager
import com.occludeck.domain.model.OccluDeckProject
import com.occludeck.domain.model.SelectedImageInfo
import com.occludeck.domain.subscription.AssistantEntitlementEvaluator
import com.occludeck.domain.subscription.AssistantEntitlementState
import com.occludeck.domain.subscription.SubscriptionPlan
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
    val isPushingBatchToAnki: Boolean = false,
    val needsAnkiPermission: Boolean = false,
    val savedProjects: List<OccluDeckProject> = emptyList(),
    val projectThumbnails: Map<String, Bitmap> = emptyMap(),
    val entitlement: AssistantEntitlementState = AssistantEntitlementState(),
    val planPrices: Map<SubscriptionPlan, String> = mapOf(
        SubscriptionPlan.MONTHLY to SubscriptionPlan.MONTHLY.defaultFormattedPrice,
        SubscriptionPlan.YEARLY to SubscriptionPlan.YEARLY.defaultFormattedPrice
    ),
    val isProcessingBilling: Boolean = false,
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
    private val entitlementRepository: EntitlementRepository,
    private val playBillingManager: PlayBillingManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HomeUiState(
            entitlement = entitlementRepository.refreshState(),
            planPrices = playBillingManager.formattedPrices.value
        )
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        observeEntitlementAndBilling()
        refreshProjects()
        playBillingManager.connectAndSyncPurchases()
    }

    private fun observeEntitlementAndBilling() {
        viewModelScope.launch {
            entitlementRepository.state.collect { entitlement ->
                _uiState.update { it.copy(entitlement = entitlement) }
            }
        }
        viewModelScope.launch {
            playBillingManager.formattedPrices.collect { prices ->
                _uiState.update { it.copy(planPrices = prices) }
            }
        }
        viewModelScope.launch {
            playBillingManager.isProcessingPurchase.collect { busy ->
                _uiState.update { it.copy(isProcessingBilling = busy) }
            }
        }
        viewModelScope.launch {
            playBillingManager.billingMessage.collect { msg ->
                if (msg != null) {
                    _uiState.update { it.copy(statusMessage = msg) }
                    playBillingManager.clearBillingMessage()
                }
            }
        }
    }

    fun refreshEntitlement() {
        entitlementRepository.refreshState()
        playBillingManager.connectAndSyncPurchases()
    }

    /**
     * Checks whether the user is entitled to launch the Floating Assistant Ball.
     * Starts the 3-day free trial automatically on first use if not yet started.
     */
    fun prepareAssistantLaunch(): Boolean {
        val current = entitlementRepository.refreshState()
        if (!current.hasAssistantAccess) {
            return false
        }
        if (current.isTrialNotStarted) {
            val started = entitlementRepository.ensureTrialStartedIfNeeded()
            if (started.isTrialActive) {
                _uiState.update {
                    it.copy(statusMessage = "3-day free trial started for the Floating Assistant Ball.")
                }
            }
            return started.hasAssistantAccess
        }
        return true
    }

    fun subscribePlan(activity: Activity, plan: SubscriptionPlan) {
        playBillingManager.launchSubscriptionPurchase(activity, plan)
    }

    fun restorePurchases() {
        playBillingManager.restorePurchases()
    }

    fun verifyAdminAccount(accountName: String?, accountType: String?): Boolean {
        val granted = entitlementRepository.grantVerifiedAdmin(accountName, accountType)
        if (granted) {
            _uiState.update {
                it.copy(
                    statusMessage = "Lifetime Pro access unlocked for verified admin ${AssistantEntitlementEvaluator.ADMIN_EMAIL}."
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    errorMessage = "Admin verification failed. Please choose the verified Google account ${AssistantEntitlementEvaluator.ADMIN_EMAIL}."
                )
            }
        }
        return granted
    }

    fun revokeAdminAccess() {
        entitlementRepository.revokeAdminAccess()
        _uiState.update {
            it.copy(statusMessage = "Admin session signed out.")
        }
    }

    fun showErrorMessage(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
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

            _uiState.update {
                it.copy(
                    isLoadingProjects = false,
                    savedProjects = projects,
                    projectThumbnails = thumbnails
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
                    statusMessage = "Pushed $totalPushedCards ${if (totalPushedCards == 1) "card" else "cards"} from $totalPushedProjects ${if (totalPushedProjects == 1) "deck item" else "deck items"} to Occluder Droid${lastFolderPath?.let { " ($it)" }.orEmpty()}."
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

    fun dismissStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    class Factory(
        private val imageProcessor: ImageProcessor,
        private val projectRepository: LocalProjectRepository,
        private val ankiDroidExporter: AnkiDroidExporter,
        private val entitlementRepository: EntitlementRepository,
        private val playBillingManager: PlayBillingManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HomeViewModel(
                imageProcessor = imageProcessor,
                projectRepository = projectRepository,
                ankiDroidExporter = ankiDroidExporter,
                entitlementRepository = entitlementRepository,
                playBillingManager = playBillingManager
            ) as T
        }
    }
}
