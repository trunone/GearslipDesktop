package com.github.trunone.gearslipdesktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * The setup guide's tones, taken from the phone's own Material You colours like the rest of the app.
 */
internal class IntroColors(
    val surface: Color, val onSurface: Color, val onVariant: Color, val outline: Color,
    val primary: Color, val onPrimary: Color, val primaryC: Color, val onPrimaryC: Color,
    val tertiaryC: Color, val onTertiaryC: Color, val secondaryC: Color, val onSecondaryC: Color,
)

@Composable
internal fun introColors(): IntroColors {
    val m = MaterialTheme.colorScheme
    return IntroColors(
        surface = m.surface, onSurface = m.onSurface, onVariant = m.onSurfaceVariant, outline = m.outline,
        primary = m.primary, onPrimary = m.onPrimary, primaryC = m.primaryContainer, onPrimaryC = m.onPrimaryContainer,
        tertiaryC = m.tertiaryContainer, onTertiaryC = m.onTertiaryContainer,
        secondaryC = m.secondaryContainer, onSecondaryC = m.onSecondaryContainer,
    )
}
