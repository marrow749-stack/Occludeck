package com.occludeck.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.occludeck.domain.model.MaskColor
import com.occludeck.domain.model.OccluDeckProject
import com.occludeck.domain.model.OcclusionMask
import com.occludeck.domain.model.groupIntoColorCards
import com.occludeck.ui.theme.ClinicalOutline
import com.occludeck.ui.theme.ClinicalSurfaceVariant
import com.occludeck.ui.theme.MedicalBlue

@Composable
fun OptionalCardFieldsDialog(
    project: OccluDeckProject,
    masks: List<OcclusionMask>,
    initialTargetColor: MaskColor? = null,
    extraImageThumbnails: Map<String, Bitmap>,
    onDefaultFrontQuestionChange: (String) -> Unit,
    onDefaultExtraContentChange: (String) -> Unit,
    onPickDefaultExtraImage: () -> Unit,
    onRemoveDefaultExtraImage: (String) -> Unit,
    onColorFrontQuestionChange: (MaskColor, String) -> Unit,
    onColorExtraContentChange: (MaskColor, String) -> Unit,
    onPickColorExtraImage: (MaskColor) -> Unit,
    onRemoveColorExtraImage: (MaskColor, String) -> Unit,
    onClearColorMetadata: (MaskColor) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTargetColor by remember(initialTargetColor) {
        mutableStateOf(initialTargetColor)
    }

    val colorGroups = remember(masks) { masks.groupIntoColorCards() }
    val colorMaskCounts = remember(colorGroups) {
        colorGroups.associate { it.color to it.masks.size }
    }
    val availableColors = remember(colorGroups, project.colorCardMetadata, selectedTargetColor) {
        buildList {
            colorGroups.forEach { add(it.color) }
            project.colorCardMetadata.keys.forEach { if (it !in this) add(it) }
            selectedTargetColor?.let { if (it !in this) add(it) }
        }
    }

    val targetColor = selectedTargetColor
    val colorMeta = targetColor?.let { project.colorCardMetadata[it] }
    val activeFrontQuestion = if (targetColor == null) {
        project.frontQuestion
    } else {
        colorMeta?.frontQuestion.orEmpty()
    }
    val activeExtraContent = if (targetColor == null) {
        project.extraContent
    } else {
        colorMeta?.extraContent.orEmpty()
    }
    val activeExtraImagePaths = if (targetColor == null) {
        project.extraImagePaths
    } else {
        colorMeta?.extraImagePaths.orEmpty()
    }

    val onFrontChange: (String) -> Unit = { value ->
        if (targetColor == null) {
            onDefaultFrontQuestionChange(value)
        } else {
            onColorFrontQuestionChange(targetColor, value)
        }
    }
    val onExtraChange: (String) -> Unit = { value ->
        if (targetColor == null) {
            onDefaultExtraContentChange(value)
        } else {
            onColorExtraContentChange(targetColor, value)
        }
    }
    val onPickImage: () -> Unit = {
        if (targetColor == null) {
            onPickDefaultExtraImage()
        } else {
            onPickColorExtraImage(targetColor)
        }
    }
    val onRemoveImage: (String) -> Unit = { path ->
        if (targetColor == null) {
            onRemoveDefaultExtraImage(path)
        } else {
            onRemoveColorExtraImage(targetColor, path)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (targetColor == null) {
                    "Front & Extra (Optional)"
                } else {
                    "${targetColor.displayName} Card • Front & Extra"
                },
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (availableColors.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item(key = "default_shared") {
                            val isSelected = selectedTargetColor == null
                            val hasValue = project.hasDefaultFrontOrExtra
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) {
                                    MedicalBlue.copy(alpha = 0.12f)
                                } else {
                                    ClinicalSurfaceVariant
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MedicalBlue else ClinicalOutline
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { selectedTargetColor = null }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (hasValue) "Default •" else "Default",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                        ),
                                        color = if (isSelected) MedicalBlue else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        items(availableColors, key = { it.name }) { color ->
                            val isSelected = selectedTargetColor == color
                            val count = colorMaskCounts[color] ?: 0
                            val hasCustom = project.hasCustomMetadataForColor(color)
                            val maskHexColor = Color(color.argbHex)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) {
                                    maskHexColor.copy(alpha = 0.14f)
                                } else {
                                    ClinicalSurfaceVariant
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) maskHexColor else ClinicalOutline
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { selectedTargetColor = color }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(maskHexColor)
                                    )
                                    Text(
                                        text = buildString {
                                            append(color.displayName)
                                            if (count > 0) append(" ($count)")
                                            if (hasCustom) append(" •")
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                        ),
                                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                val helperText = when {
                    targetColor != null -> {
                        val count = colorMaskCounts[targetColor] ?: 0
                        if (count > 0) {
                            "Applies to all $count ${targetColor.displayName} ${if (count == 1) "mask" else "masks"} (1 card). Leave blank to use Default or pure image occlusion."
                        } else {
                            "Unique Front & Extra for ${targetColor.displayName} masks. Leave blank to use Default or pure image occlusion."
                        }
                    }
                    availableColors.isNotEmpty() -> {
                        "Shared default for cards without unique text. Tap a color above to set a unique Front/Extra per mask color."
                    }
                    else -> {
                        "Leave blank for pure image occlusion. Anything added here remains editable in AnkiDroid."
                    }
                }

                Text(
                    text = helperText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = activeFrontQuestion,
                    onValueChange = onFrontChange,
                    label = {
                        Text(
                            if (targetColor == null) {
                                "Front Question (Optional)"
                            } else {
                                "${targetColor.displayName} Front Question (Optional)"
                            }
                        )
                    },
                    placeholder = { Text("Shown above masked image if entered") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    trailingIcon = {
                        if (activeFrontQuestion.isNotEmpty()) {
                            IconButton(onClick = { onFrontChange("") }) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Clear Front question",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                )

                HorizontalDivider(color = ClinicalOutline)

                OutlinedTextField(
                    value = activeExtraContent,
                    onValueChange = onExtraChange,
                    label = {
                        Text(
                            if (targetColor == null) {
                                "Extra Notes / HTML (Optional)"
                            } else {
                                "${targetColor.displayName} Extra Notes / HTML (Optional)"
                            }
                        )
                    },
                    placeholder = { Text("Comments or HTML shown after answer") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    trailingIcon = {
                        if (activeExtraContent.isNotEmpty()) {
                            IconButton(onClick = { onExtraChange("") }) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Clear Extra text",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (activeExtraImagePaths.isEmpty()) {
                            "Extra Images (Optional)"
                        } else {
                            "Extra Images (${activeExtraImagePaths.size})"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    OutlinedButton(
                        onClick = onPickImage,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        border = BorderStroke(1.dp, ClinicalOutline),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AddPhotoAlternate,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Image", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (activeExtraImagePaths.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(activeExtraImagePaths, key = { it }) { path ->
                            val thumb = extraImageThumbnails[path]
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ClinicalSurfaceVariant)
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb.asImageBitmap(),
                                        contentDescription = "Extra image",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.Image,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.align(Alignment.Center)
                                    )
                                }
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .clickable { onRemoveImage(path) },
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.68f)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = "Remove extra image",
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (targetColor != null && project.hasCustomMetadataForColor(targetColor)) {
                TextButton(onClick = { onClearColorMetadata(targetColor) }) {
                    Text(
                        text = "Clear ${targetColor.displayName}",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MedicalBlue,
                    contentColor = Color.White
                )
            ) {
                Text("Done")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OptionalTagsDialog(
    tags: List<String>,
    onAddTags: (String) -> Unit,
    onRemoveTag: (String) -> Unit,
    onClearTags: () -> Unit,
    onDismiss: () -> Unit
) {
    var tagInput by remember { mutableStateOf("") }

    val commitInput = {
        val trimmed = tagInput.trim()
        if (trimmed.isNotEmpty()) {
            onAddTags(trimmed)
            tagInput = ""
        }
    }

    AlertDialog(
        onDismissRequest = {
            commitInput()
            onDismiss()
        },
        title = {
            Text(
                text = "Tags (Optional)",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = tagInput,
                        onValueChange = { tagInput = it },
                        label = { Text("Add tag(s)") },
                        placeholder = { Text("anatomy, neuro") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { commitInput() }),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Button(
                        onClick = commitInput,
                        enabled = tagInput.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.height(52.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MedicalBlue,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add tags",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (tags.isEmpty()) {
                    Text(
                        text = "No tags added. Cards will export with no tags.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        tags.forEach { tag ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MedicalBlue.copy(alpha = 0.1f),
                                border = BorderStroke(1.dp, MedicalBlue.copy(alpha = 0.35f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clickable { onRemoveTag(tag) }
                                        .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = tag,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MedicalBlue
                                    )
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Remove $tag",
                                        tint = MedicalBlue,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (tags.isNotEmpty()) {
                TextButton(onClick = onClearTags) {
                    Text("Clear All", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    commitInput()
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MedicalBlue,
                    contentColor = Color.White
                )
            ) {
                Text("Done")
            }
        }
    )
}
