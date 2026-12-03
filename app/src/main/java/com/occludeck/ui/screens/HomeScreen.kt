package com.occludeck.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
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
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.occludeck.data.export.AnkiDroidExporter
import com.occludeck.data.export.AnkiExportHelper
import com.occludeck.domain.model.OccluDeckProject
import com.occludeck.domain.model.SelectedImageInfo
import com.occludeck.overlay.FloatingOccluderService
import com.occludeck.ui.components.AboutAppDialog
import com.occludeck.ui.components.SUPPORT_EMAIL
import com.occludeck.ui.components.launchSupportEmail
import com.occludeck.ui.theme.ClinicalOutline
import com.occludeck.ui.theme.ClinicalSurfaceVariant
import com.occludeck.ui.theme.MedicalBlue
import com.occludeck.ui.theme.MedicalTeal
import com.occludeck.ui.viewmodel.HomeUiState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onImagePicked: (Uri) -> Unit,
    onClearSelectedImage: () -> Unit,
    onNewProjectNameChange: (String) -> Unit,
    onCreateProject: () -> Unit,
    onOpenProject: (String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onRefreshProjects: () -> Unit,
    onPushAllPendingToAnki: () -> Unit,
    onAnkiPermissionResult: (Boolean) -> Unit,
    onUnlockAssistantBall: () -> Unit,
    onShowStatus: (String) -> Unit,
    onDismissError: () -> Unit,
    onDismissStatus: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    var projectPendingDelete by remember { mutableStateOf<OccluDeckProject?>(null) }
    var showAboutDialog by remember { mutableStateOf(false) }

    val isFloatingActive by FloatingOccluderService.isRunning.collectAsStateWithLifecycle()
    val lastOverlaySaveEpoch by FloatingOccluderService.lastSavedEventEpochMs.collectAsStateWithLifecycle()

    LaunchedEffect(lastOverlaySaveEpoch) {
        if (lastOverlaySaveEpoch > 0L) {
            onRefreshProjects()
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onImagePicked(uri)
        }
    }

    val ankiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onAnkiPermissionResult(granted)
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            FloatingOccluderService.startWithProjection(context, result.resultCode, data)
            coroutineScope.launch {
                snackbarHostState.showSnackbar(
                    "Floating PDF assistant active. Open any PDF app and tap the ball!",
                    duration = SnackbarDuration.Long
                )
            }
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Screen capture permission is required for the floating assistant.")
            }
        }
    }

    val launchScreenCaptureConsent = {
        val projectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        launchScreenCaptureConsent()
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(context)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                launchScreenCaptureConsent()
            }
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Display over other apps permission is needed for the floating ball.")
            }
        }
    }

    val startFloatingAssistantFlow = {
        if (!Settings.canDrawOverlays(context)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            overlayPermissionLauncher.launch(intent)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchScreenCaptureConsent()
        }
    }

    val launchGalleryPicker = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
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

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ProjectsSidebarSheet(
                uiState = uiState,
                isFloatingActive = isFloatingActive,
                onOpenProject = { projectId ->
                    coroutineScope.launch { drawerState.close() }
                    onOpenProject(projectId)
                },
                onDeleteProject = { project ->
                    projectPendingDelete = project
                },
                onPushAllPendingToAnki = onPushAllPendingToAnki,
                onToggleFloatingBall = {
                    coroutineScope.launch { drawerState.close() }
                    if (isFloatingActive) {
                        FloatingOccluderService.stop(context)
                    } else {
                        startFloatingAssistantFlow()
                    }
                },
                onOpenAbout = {
                    coroutineScope.launch { drawerState.close() }
                    showAboutDialog = true
                },
                onContactSupport = {
                    coroutineScope.launch { drawerState.close() }
                    launchSupportEmail(context, onShowStatus)
                },
                onCloseDrawer = {
                    coroutineScope.launch { drawerState.close() }
                }
            )
        }
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    navigationIcon = {
                        val badgeCount = if (uiState.pendingPushProjects.isNotEmpty()) {
                            uiState.pendingPushProjects.size
                        } else {
                            uiState.savedProjects.size
                        }
                        IconButton(
                            onClick = { coroutineScope.launch { drawerState.open() } }
                        ) {
                            BadgedBox(
                                badge = {
                                    if (badgeCount > 0) {
                                        Badge(
                                            containerColor = if (uiState.pendingPushProjects.isNotEmpty()) {
                                                MedicalTeal
                                            } else {
                                                MedicalBlue
                                            },
                                            contentColor = Color.White
                                        ) {
                                            Text(if (badgeCount > 99) "99+" else badgeCount.toString())
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Menu,
                                    contentDescription = "Open Projects Sidebar"
                                )
                            }
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OccluDeckEmblem(modifier = Modifier.size(34.dp))
                            Column {
                                Text(
                                    text = "OccluDeck",
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1
                                )
                                Text(
                                    text = "Occlusion-first flashcards",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showAboutDialog = true }) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = "About App"
                            )
                        }
                    }
                )
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    NewProjectStagingCard(
                        selectedImage = uiState.selectedImage,
                        previewBitmap = uiState.selectedPreviewBitmap,
                        projectName = uiState.newProjectName,
                        nextAutoTitle = uiState.nextAutoProjectTitle,
                        isInspecting = uiState.isInspectingImage,
                        isCreating = uiState.isCreatingProject,
                        onProjectNameChange = onNewProjectNameChange,
                        onSelectImageClick = launchGalleryPicker,
                        onClearSelectionClick = onClearSelectedImage,
                        onCreateProjectClick = {
                            if (uiState.selectedImage == null) {
                                launchGalleryPicker()
                            } else {
                                onCreateProject()
                            }
                        }
                    )
                }

                item {
                    WorkspaceShortcutsRow(
                        savedCount = uiState.savedProjects.size,
                        pendingCount = uiState.pendingPushProjects.size,
                        onOpenProjectsSidebar = {
                            coroutineScope.launch { drawerState.open() }
                        },
                        onOpenAboutApp = {
                            showAboutDialog = true
                        }
                    )
                }

                item {
                    SupportBannerCard(
                        onEmailSupport = {
                            launchSupportEmail(context, onShowStatus)
                        }
                    )
                }
            }
        }
    }

    val pendingDelete = projectPendingDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { projectPendingDelete = null },
            title = { Text("Delete project?") },
            text = {
                Text(
                    "Remove \"${pendingDelete.title}\" and its ${pendingDelete.masks.size} occlusion masks from local storage?"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteProject(pendingDelete.id)
                        projectPendingDelete = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { projectPendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAboutDialog) {
        AboutAppDialog(
            isAssistantBallUnlocked = uiState.isAssistantBallUnlocked,
            onUnlockAssistantBall = onUnlockAssistantBall,
            onFeedbackMessage = onShowStatus,
            onDismiss = { showAboutDialog = false }
        )
    }
}

@Composable
private fun ProjectsSidebarSheet(
    uiState: HomeUiState,
    isFloatingActive: Boolean,
    onOpenProject: (String) -> Unit,
    onDeleteProject: (OccluDeckProject) -> Unit,
    onPushAllPendingToAnki: () -> Unit,
    onToggleFloatingBall: () -> Unit,
    onOpenAbout: () -> Unit,
    onContactSupport: () -> Unit,
    onCloseDrawer: () -> Unit
) {
    val pendingCount = uiState.pendingPushProjects.size
    ModalDrawerSheet(
        modifier = Modifier.widthIn(min = 296.dp, max = 360.dp),
        drawerContainerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.fillMaxHeight()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OccluDeckEmblem(modifier = Modifier.size(36.dp))
                    Column {
                        Text(
                            text = "Saved Projects",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${uiState.savedProjects.size} local ${if (uiState.savedProjects.size == 1) "project" else "projects"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onCloseDrawer) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close sidebar"
                    )
                }
            }

            if (pendingCount > 0) {
                Button(
                    onClick = onPushAllPendingToAnki,
                    enabled = !uiState.isPushingBatchToAnki,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MedicalTeal,
                        contentColor = Color.White
                    )
                ) {
                    if (uiState.isPushingBatchToAnki) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Pushing...", style = MaterialTheme.typography.labelLarge)
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Push $pendingCount Pending to Anki",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(top = 8.dp),
                color = ClinicalOutline
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (uiState.isLoadingProjects) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                } else if (uiState.savedProjects.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyProjectsCard()
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(
                            items = uiState.savedProjects,
                            key = { it.id }
                        ) { project ->
                            SavedProjectCard(
                                project = project,
                                thumbnail = uiState.projectThumbnails[project.id],
                                onClick = { onOpenProject(project.id) },
                                onDeleteClick = { onDeleteProject(project) }
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = ClinicalOutline)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (uiState.isAssistantBallUnlocked) {
                    NavigationDrawerItem(
                        label = {
                            Column {
                                Text(
                                    text = if (isFloatingActive) {
                                        "Stop Floating Ball"
                                    } else {
                                        "Floating PDF Assistant"
                                    }
                                )
                                Text(
                                    text = if (isFloatingActive) {
                                        "Active over other apps"
                                    } else {
                                        "Launch quick-capture floating ball"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isFloatingActive) MaterialTheme.colorScheme.error else MedicalTeal
                                )
                            }
                        },
                        selected = isFloatingActive,
                        onClick = onToggleFloatingBall,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.PictureAsPdf,
                                contentDescription = null,
                                tint = if (isFloatingActive) MaterialTheme.colorScheme.error else MedicalTeal
                            )
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = Color(0xFFECFDF5),
                            unselectedContainerColor = Color.Transparent
                        )
                    )
                }

                NavigationDrawerItem(
                    label = { Text("About App") },
                    selected = false,
                    onClick = onOpenAbout,
                    icon = {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null
                        )
                    },
                    colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = Color.Transparent)
                )

                NavigationDrawerItem(
                    label = {
                        Column {
                            Text("Support")
                            Text(
                                text = SUPPORT_EMAIL,
                                style = MaterialTheme.typography.labelMedium,
                                color = MedicalBlue
                            )
                        }
                    },
                    selected = false,
                    onClick = onContactSupport,
                    icon = {
                        Icon(
                            imageVector = Icons.Outlined.Email,
                            contentDescription = null
                        )
                    },
                    colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun WorkspaceShortcutsRow(
    savedCount: Int,
    pendingCount: Int,
    onOpenProjectsSidebar: () -> Unit,
    onOpenAboutApp: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenProjectsSidebar),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, ClinicalOutline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = MedicalBlue,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Projects ($savedCount)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (pendingCount > 0) {
                        "$pendingCount queued for Anki"
                    } else {
                        "Open projects sidebar"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (pendingCount > 0) MedicalTeal else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenAboutApp),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, ClinicalOutline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MedicalBlue,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "About App",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Version, support & info",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SupportBannerCard(
    onEmailSupport: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onEmailSupport),
        shape = RoundedCornerShape(16.dp),
        color = ClinicalSurfaceVariant,
        border = BorderStroke(1.dp, ClinicalOutline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = RoundedCornerShape(10.dp),
                color = MedicalBlue.copy(alpha = 0.12f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Email,
                        contentDescription = null,
                        tint = MedicalBlue,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Need help or support?",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Reach out on $SUPPORT_EMAIL",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MedicalBlue
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "Email support",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun OccluDeckEmblem(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MedicalBlue
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(7.dp)) {
            drawRoundRect(
                color = Color.White.copy(alpha = 0.25f),
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = CornerRadius(5f, 5f)
            )
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(size.width * 0.12f, size.height * 0.16f),
                size = Size(size.width * 0.52f, size.height * 0.28f),
                cornerRadius = CornerRadius(3f, 3f)
            )
            drawRoundRect(
                color = MedicalTeal,
                topLeft = Offset(size.width * 0.38f, size.height * 0.56f),
                size = Size(size.width * 0.50f, size.height * 0.28f),
                cornerRadius = CornerRadius(3f, 3f)
            )
        }
    }
}

@Composable
private fun NewProjectStagingCard(
    selectedImage: SelectedImageInfo?,
    previewBitmap: Bitmap?,
    projectName: String,
    nextAutoTitle: String,
    isInspecting: Boolean,
    isCreating: Boolean,
    onProjectNameChange: (String) -> Unit,
    onSelectImageClick: () -> Unit,
    onClearSelectionClick: () -> Unit,
    onCreateProjectClick: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ClinicalOutline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "New Occlusion Project",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (isInspecting) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ClinicalSurfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        Text(
                            text = "Reading image dimensions...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (selectedImage == null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onSelectImageClick),
                    shape = RoundedCornerShape(14.dp),
                    color = ClinicalSurfaceVariant,
                    border = BorderStroke(1.dp, ClinicalOutline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AddPhotoAlternate,
                            contentDescription = "Select image",
                            tint = MedicalBlue,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = "Select an image from your gallery",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Original resolution and aspect ratio are preserved locally.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = ClinicalSurfaceVariant,
                    border = BorderStroke(1.dp, ClinicalOutline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surface),
                            contentAlignment = Alignment.Center
                        ) {
                            if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap.asImageBitmap(),
                                    contentDescription = selectedImage.fileName,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.Image,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Selected Image",
                                style = MaterialTheme.typography.labelMedium,
                                color = MedicalBlue
                            )
                            Text(
                                text = selectedImage.fileName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${selectedImage.width} × ${selectedImage.height} px",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = onClearSelectionClick,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Clear selected image",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                val previewDeckName = AnkiExportHelper.buildProjectDeckName(
                    projectTitle = projectName.ifBlank { nextAutoTitle }
                )
                OutlinedTextField(
                    value = projectName,
                    onValueChange = onProjectNameChange,
                    label = { Text("Subdeck / Project Name (Optional)") },
                    placeholder = { Text("e.g. respi, renal (auto: $nextAutoTitle)") },
                    supportingText = { Text("AnkiDroid subdeck: $previewDeckName") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    trailingIcon = {
                        if (projectName.isNotEmpty()) {
                            IconButton(onClick = { onProjectNameChange("") }) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Clear project name",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSelectImageClick,
                    enabled = !isInspecting && !isCreating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ClinicalOutline)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (selectedImage == null) "Select Image" else "Change Image",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Button(
                    onClick = onCreateProjectClick,
                    enabled = !isInspecting && !isCreating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MedicalBlue,
                        contentColor = Color.White
                    )
                ) {
                    if (isCreating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Creating Project...", style = MaterialTheme.typography.labelLarge)
                    } else {
                        Icon(
                            imageVector = if (selectedImage == null) Icons.Rounded.Add else Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Create New Project",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyProjectsCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = ClinicalSurfaceVariant,
        border = BorderStroke(1.dp, ClinicalOutline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Layers,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(30.dp)
            )
            Text(
                text = "No saved projects yet",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Select an image on Home to create your first occlusion card.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SavedProjectCard(
    project: OccluDeckProject,
    thumbnail: Bitmap?,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ClinicalSurfaceVariant),
        border = BorderStroke(1.dp, ClinicalOutline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                if (thumbnail != null) {
                    Image(
                        bitmap = thumbnail.asImageBitmap(),
                        contentDescription = project.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = project.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val countsLabel = if (project.masks.isEmpty()) {
                    "0 masks"
                } else {
                    "${project.masks.size} ${if (project.masks.size == 1) "mask" else "masks"} • ${project.cardCount} ${if (project.cardCount == 1) "card" else "cards"}"
                }
                Text(
                    text = countsLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MedicalBlue
                )

                val ankiTag = when {
                    project.lastPushedAtEpochMs != null -> "In OccluDeck"
                    project.isPendingAnkiPush -> "Queued"
                    else -> null
                }
                val sourceTag = if (project.sourceType == OccluDeckProject.SOURCE_OVERLAY) "PDF" else null
                if (ankiTag != null || sourceTag != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (sourceTag != null) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MedicalBlue.copy(alpha = 0.12f)
                            ) {
                                Text(
                                    text = sourceTag,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MedicalBlue,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (ankiTag != null) {
                            val isPushed = project.lastPushedAtEpochMs != null
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (isPushed) Color(0xFFDCFCE7) else Color(0xFFFEF3C7)
                            ) {
                                Text(
                                    text = ankiTag,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isPushed) Color(0xFF166534) else Color(0xFFB45309),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete project",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
