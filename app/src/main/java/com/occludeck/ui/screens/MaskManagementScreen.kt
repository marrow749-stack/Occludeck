package com.occludeck.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.occludeck.domain.model.MaskColor
import com.occludeck.domain.model.OcclusionMask
import com.occludeck.ui.components.MaskColorDropdownMenu
import com.occludeck.ui.components.OptionalCardFieldsDialog
import com.occludeck.ui.components.OptionalTagsDialog
import com.occludeck.ui.theme.ClinicalOutline
import com.occludeck.ui.theme.ClinicalSurfaceVariant
import com.occludeck.ui.theme.MedicalBlue
import com.occludeck.ui.viewmodel.EditorUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaskManagementScreen(
    uiState: EditorUiState,
    onBackToEditor: () -> Unit,
    onTitleChange: (String) -> Unit,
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
    onSelectMask: (String) -> Unit,
    onChangeMaskColor: (String, MaskColor) -> Unit,
    onFocusMaskInEditor: (String) -> Unit,
    onDeleteMask: (String) -> Unit,
    onRemoveTinyMasks: () -> Unit,
    onClearAllMasks: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    var showClearAllDialog by remember { mutableStateOf(false) }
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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = onBackToEditor,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to Image Editor"
                            )
                        }
                    },
                    title = {
                        Text(
                            text = "Mask Management",
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    actions = {
                        if (uiState.masks.isNotEmpty()) {
                            TextButton(
                                onClick = { showClearAllDialog = true },
                                modifier = Modifier.padding(end = 4.dp)
                            ) {
                                Text(
                                    text = "Clear All",
                                    color = MaterialTheme.colorScheme.error,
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
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 6.dp
            ) {
                Column(modifier = Modifier.navigationBarsPadding()) {
                    HorizontalDivider(color = ClinicalOutline)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                    ) {
                        Button(
                            onClick = onBackToEditor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MedicalBlue,
                                contentColor = Color.White
                            )
                        ) {
                            Text(
                                text = "Return to Image Editor",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val project = uiState.project
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, ClinicalOutline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = project?.title ?: "",
                            onValueChange = onTitleChange,
                            label = { Text("Project Name (Library / Folder)") },
                            placeholder = { Text("Optional local project name") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = { focusManager.clearFocus() }
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )

                        if (project != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        cardFieldsTargetColor = null
                                        showCardFieldsDialog = true
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (project.hasFrontOrExtraMetadata) MedicalBlue else ClinicalOutline
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.EditNote,
                                        contentDescription = null,
                                        tint = if (project.hasFrontOrExtraMetadata) MedicalBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (project.hasFrontOrExtraMetadata) "Front / Extra • Set" else "Front / Extra",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (project.hasFrontOrExtraMetadata) MedicalBlue else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                OutlinedButton(
                                    onClick = { showTagsDialog = true },
                                    modifier = Modifier
                                        .weight(0.8f)
                                        .height(42.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (project.tags.isNotEmpty()) MedicalBlue else ClinicalOutline
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.LocalOffer,
                                        contentDescription = null,
                                        tint = if (project.tags.isNotEmpty()) MedicalBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (project.tags.isNotEmpty()) "Tags (${project.tags.size})" else "Tags",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (project.tags.isNotEmpty()) MedicalBlue else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }

                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = ClinicalSurfaceVariant
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = project.imageFileName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "${project.originalWidth} × ${project.originalHeight} px",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Occlusion Masks",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${uiState.masks.size} ${if (uiState.masks.size == 1) "mask" else "masks"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MedicalBlue
                    )
                }
            }

            val tinyIds = uiState.tinyMaskIds
            if (tinyIds.isNotEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFFEF3C7),
                        border = BorderStroke(1.dp, Color(0xFFF59E0B))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${tinyIds.size} tiny ${if (tinyIds.size == 1) "box" else "boxes"} detected",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color(0xFF92400E)
                                )
                                Text(
                                    text = "Check below or remove accidental micro-masks.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFB45309)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = onRemoveTinyMasks,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                border = BorderStroke(1.dp, Color(0xFFD97706)),
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text(
                                    text = "Remove Tiny",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color(0xFF92400E)
                                )
                            }
                        }
                    }
                }
            }

            if (uiState.masks.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, ClinicalOutline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Layers,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = "No occlusion masks created",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Return to the Image Editor and drag or double-tap to add masks.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = uiState.masks,
                    key = { _, mask -> mask.id }
                ) { index, mask ->
                    MaskListItemCard(
                        maskNumber = index + 1,
                        mask = mask,
                        isSelected = mask.id == uiState.selectedMaskId,
                        isTiny = mask.id in tinyIds,
                        hasCustomColorFields = uiState.project?.hasCustomMetadataForColor(mask.color) == true,
                        onSelectClick = { onSelectMask(mask.id) },
                        onOpenColorFieldsClick = {
                            cardFieldsTargetColor = mask.color
                            showCardFieldsDialog = true
                        },
                        onChangeColor = { color -> onChangeMaskColor(mask.id, color) },
                        onFocusInEditorClick = { onFocusMaskInEditor(mask.id) },
                        onDeleteClick = { onDeleteMask(mask.id) }
                    )
                }
            }
        }
    }

    if (showClearAllDialog) {
        AlertDialog(
            onDismissRequest = { showClearAllDialog = false },
            title = { Text("Clear all masks?") },
            text = {
                Text("Remove all ${uiState.masks.size} masks from this image? You can restore them with Undo in the editor.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllMasks()
                        showClearAllDialog = false
                    }
                ) {
                    Text("Clear All", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllDialog = false }) {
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
private fun MaskListItemCard(
    maskNumber: Int,
    mask: OcclusionMask,
    isSelected: Boolean,
    isTiny: Boolean,
    hasCustomColorFields: Boolean,
    onSelectClick: () -> Unit,
    onOpenColorFieldsClick: () -> Unit,
    onChangeColor: (MaskColor) -> Unit,
    onFocusInEditorClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val maskColor = Color(mask.color.argbHex)
    var colorMenuExpanded by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onSelectClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = when {
                isSelected -> MedicalBlue
                isTiny -> Color(0xFFF59E0B)
                else -> ClinicalOutline
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(maskColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "#$maskNumber",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Mask #$maskNumber • ${mask.color.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (isTiny) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFFFEF3C7)
                            ) {
                                Text(
                                    text = "Tiny",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color(0xFFB45309),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = "Selected",
                                tint = MedicalBlue,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Text(
                        text = "Position (${mask.left.roundToInt()}, ${mask.top.roundToInt()})  •  ${mask.width.roundToInt()} × ${mask.height.roundToInt()} px",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete mask #$maskNumber",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onOpenColorFieldsClick,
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
                        color = if (hasCustomColorFields) MedicalBlue else MaterialTheme.colorScheme.onSurface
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
                                .background(maskColor)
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
                        onSelectColor = onChangeColor
                    )
                }

                OutlinedButton(
                    onClick = onFocusInEditorClick,
                    modifier = Modifier.height(40.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    border = BorderStroke(1.dp, ClinicalOutline)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Canvas",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}
