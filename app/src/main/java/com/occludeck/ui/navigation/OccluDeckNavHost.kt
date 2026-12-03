package com.occludeck.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.occludeck.AppContainer
import com.occludeck.ui.screens.EditorScreen
import com.occludeck.ui.screens.HomeScreen
import com.occludeck.ui.screens.MaskManagementScreen
import com.occludeck.ui.viewmodel.EditorViewModel
import com.occludeck.ui.viewmodel.HomeViewModel

private object Routes {
    const val HOME = "home"
    const val PROJECT_GRAPH = "project/{projectId}"
    const val EDITOR = "project/{projectId}/editor"
    const val MASK_MANAGEMENT = "project/{projectId}/masks"

    fun projectGraph(projectId: String) = "project/$projectId"
    fun editor(projectId: String) = "project/$projectId/editor"
    fun maskManagement(projectId: String) = "project/$projectId/masks"
}

@Composable
fun OccluDeckNavHost(appContainer: AppContainer) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = Routes.HOME
    ) {
        composable(Routes.HOME) { backStackEntry ->
            val homeViewModel: HomeViewModel = viewModel(
                viewModelStoreOwner = backStackEntry,
                factory = HomeViewModel.Factory(
                    imageProcessor = appContainer.imageProcessor,
                    projectRepository = appContainer.projectRepository,
                    ankiDroidExporter = appContainer.ankiDroidExporter,
                    assistantUnlockPreferences = appContainer.assistantUnlockPreferences
                )
            )
            val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()

            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                homeViewModel.refreshProjects()
            }

            HomeScreen(
                uiState = uiState,
                onImagePicked = homeViewModel::onImagePicked,
                onClearSelectedImage = homeViewModel::clearSelectedImage,
                onNewProjectNameChange = homeViewModel::onNewProjectNameChange,
                onCreateProject = {
                    homeViewModel.createNewProject { projectId ->
                        navController.navigate(Routes.projectGraph(projectId))
                    }
                },
                onOpenProject = { projectId ->
                    navController.navigate(Routes.projectGraph(projectId))
                },
                onDeleteProject = homeViewModel::deleteProject,
                onRefreshProjects = homeViewModel::refreshProjects,
                onPushAllPendingToAnki = homeViewModel::pushAllPendingToAnkiDroid,
                onAnkiPermissionResult = homeViewModel::onAnkiPermissionResult,
                onUnlockAssistantBall = homeViewModel::unlockAssistantBallPermanently,
                onShowStatus = homeViewModel::showStatusMessage,
                onDismissError = homeViewModel::dismissError,
                onDismissStatus = homeViewModel::dismissStatusMessage
            )
        }

        navigation(
            route = Routes.PROJECT_GRAPH,
            startDestination = Routes.EDITOR,
            arguments = listOf(navArgument("projectId") { type = NavType.StringType })
        ) {
            composable(Routes.EDITOR) { backStackEntry ->
                val projectGraphEntry = remember(backStackEntry) {
                    navController.getBackStackEntry(Routes.PROJECT_GRAPH)
                }
                val projectId = projectGraphEntry.arguments?.getString("projectId").orEmpty()
                val editorViewModel: EditorViewModel = viewModel(
                    viewModelStoreOwner = projectGraphEntry,
                    factory = EditorViewModel.Factory(
                        projectId = projectId,
                        imageProcessor = appContainer.imageProcessor,
                        projectRepository = appContainer.projectRepository,
                        ankiDroidExporter = appContainer.ankiDroidExporter
                    )
                )
                val uiState by editorViewModel.uiState.collectAsStateWithLifecycle()

                EditorScreen(
                    uiState = uiState,
                    onBackClick = { navController.popBackStack(Routes.HOME, inclusive = false) },
                    onOpenMaskManagement = {
                        navController.navigate(Routes.maskManagement(projectId))
                    },
                    onSelectDrawColor = editorViewModel::setDrawColor,
                    onSelectMask = editorViewModel::selectMask,
                    onAddMask = editorViewModel::addMask,
                    onDoubleTapMaskAt = editorViewModel::smartMaskAtDoubleTap,
                    onBeginMaskTransform = editorViewModel::beginMaskTransform,
                    onPreviewMaskTransform = editorViewModel::previewMaskTransform,
                    onCommitMaskTransform = editorViewModel::commitMaskTransform,
                    onCancelMaskTransform = editorViewModel::cancelMaskTransform,
                    onDeleteMask = editorViewModel::deleteMask,
                    onSelectSelectedMaskColor = editorViewModel::setSelectedMaskColor,
                    onUndo = editorViewModel::undo,
                    onRedo = editorViewModel::redo,
                    onClearAllMasks = editorViewModel::clearAllMasks,
                    onEnterCropMode = editorViewModel::enterCropMode,
                    onUpdateCropRect = editorViewModel::updateCropRect,
                    onResetCropToFull = editorViewModel::resetCropToFullImage,
                    onCancelCropMode = editorViewModel::cancelCropMode,
                    onApplyCrop = editorViewModel::applyCrop,
                    onPushToAnkiDroid = editorViewModel::pushToAnkiDroid,
                    onAnkiPermissionResult = editorViewModel::onAnkiPermissionResult,
                    onCommitTitle = editorViewModel::commitProjectTitle,
                    onFrontQuestionChange = editorViewModel::updateFrontQuestion,
                    onExtraContentChange = editorViewModel::updateExtraContent,
                    onAddExtraImage = editorViewModel::addExtraImage,
                    onRemoveExtraImage = editorViewModel::removeExtraImage,
                    onColorFrontQuestionChange = editorViewModel::updateColorFrontQuestion,
                    onColorExtraContentChange = editorViewModel::updateColorExtraContent,
                    onAddColorExtraImage = editorViewModel::addColorExtraImage,
                    onRemoveColorExtraImage = editorViewModel::removeColorExtraImage,
                    onClearColorCardMetadata = editorViewModel::clearColorCardMetadata,
                    onAddTags = editorViewModel::addTags,
                    onRemoveTag = editorViewModel::removeTag,
                    onClearTags = editorViewModel::clearTags,
                    onViewportTransformChange = editorViewModel::updateViewportTransform,
                    onResetViewport = editorViewModel::resetViewport,
                    onDismissError = editorViewModel::dismissError,
                    onDismissStatus = editorViewModel::dismissStatusMessage
                )
            }

            composable(Routes.MASK_MANAGEMENT) { backStackEntry ->
                val projectGraphEntry = remember(backStackEntry) {
                    navController.getBackStackEntry(Routes.PROJECT_GRAPH)
                }
                val projectId = projectGraphEntry.arguments?.getString("projectId").orEmpty()
                val editorViewModel: EditorViewModel = viewModel(
                    viewModelStoreOwner = projectGraphEntry,
                    factory = EditorViewModel.Factory(
                        projectId = projectId,
                        imageProcessor = appContainer.imageProcessor,
                        projectRepository = appContainer.projectRepository,
                        ankiDroidExporter = appContainer.ankiDroidExporter
                    )
                )
                val uiState by editorViewModel.uiState.collectAsStateWithLifecycle()

                MaskManagementScreen(
                    uiState = uiState,
                    onBackToEditor = { navController.popBackStack() },
                    onTitleChange = editorViewModel::updateTitle,
                    onFrontQuestionChange = editorViewModel::updateFrontQuestion,
                    onExtraContentChange = editorViewModel::updateExtraContent,
                    onAddExtraImage = editorViewModel::addExtraImage,
                    onRemoveExtraImage = editorViewModel::removeExtraImage,
                    onColorFrontQuestionChange = editorViewModel::updateColorFrontQuestion,
                    onColorExtraContentChange = editorViewModel::updateColorExtraContent,
                    onAddColorExtraImage = editorViewModel::addColorExtraImage,
                    onRemoveColorExtraImage = editorViewModel::removeColorExtraImage,
                    onClearColorCardMetadata = editorViewModel::clearColorCardMetadata,
                    onAddTags = editorViewModel::addTags,
                    onRemoveTag = editorViewModel::removeTag,
                    onClearTags = editorViewModel::clearTags,
                    onSelectMask = { maskId -> editorViewModel.selectMask(maskId) },
                    onChangeMaskColor = editorViewModel::setMaskColor,
                    onFocusMaskInEditor = { maskId ->
                        editorViewModel.selectMask(maskId)
                        editorViewModel.resetViewport()
                        navController.popBackStack()
                    },
                    onDeleteMask = editorViewModel::deleteMask,
                    onRemoveTinyMasks = editorViewModel::removeTinyMasks,
                    onClearAllMasks = editorViewModel::clearAllMasks
                )
            }
        }
    }
}
