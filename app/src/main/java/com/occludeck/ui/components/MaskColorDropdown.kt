package com.occludeck.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.occludeck.domain.model.MaskColor
import com.occludeck.ui.theme.MedicalBlue

@Composable
fun MaskColorDropdownMenu(
    expanded: Boolean,
    currentColor: MaskColor,
    onDismissRequest: () -> Unit,
    onSelectColor: (MaskColor) -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        containerColor = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, Color(0xFFE2E8F0))
    ) {
        MaskColor.entries.forEach { color ->
            val isSelected = color == currentColor
            DropdownMenuItem(
                leadingIcon = {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(Color(color.argbHex))
                            .border(1.dp, Color.Black.copy(alpha = 0.16f), CircleShape)
                    )
                },
                text = {
                    Text(
                        text = color.displayName,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (isSelected) MedicalBlue else MaterialTheme.colorScheme.onSurface
                    )
                },
                trailingIcon = if (isSelected) {
                    {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = "Selected",
                            tint = MedicalBlue,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    null
                },
                onClick = {
                    onSelectColor(color)
                    onDismissRequest()
                }
            )
        }
    }
}
