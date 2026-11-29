package com.occludeck.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val OccluDeckLightColorScheme = lightColorScheme(
    primary = MedicalBlue,
    onPrimary = Color.White,
    primaryContainer = MedicalBlueContainer,
    onPrimaryContainer = OnMedicalBlueContainer,
    secondary = MedicalTeal,
    onSecondary = Color.White,
    secondaryContainer = MedicalTealContainer,
    onSecondaryContainer = OnMedicalTealContainer,
    background = ClinicalBackground,
    onBackground = SlateInk,
    surface = ClinicalSurface,
    onSurface = SlateInk,
    surfaceVariant = ClinicalSurfaceVariant,
    onSurfaceVariant = SlateMuted,
    outline = ClinicalOutline,
    outlineVariant = ClinicalOutline,
    error = ClinicalError,
    onError = Color.White,
    errorContainer = ClinicalErrorContainer,
    onErrorContainer = OnClinicalErrorContainer
)

@Composable
fun OccluDeckTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = OccluDeckLightColorScheme,
        typography = OccluDeckTypography,
        content = content
    )
}
