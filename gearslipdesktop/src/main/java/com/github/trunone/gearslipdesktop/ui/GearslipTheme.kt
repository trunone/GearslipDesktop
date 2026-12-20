package com.github.trunone.gearslipdesktop.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.github.trunone.gearslipdesktop.car.theme.withTintedSurfaces

/**
 * Material You: the palette comes from the wallpaper (minSdk 35, so dynamic color always exists),
 * with the same surfaces as the car screen, so the two look like one app.
 */
@Composable
fun GearslipTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = gearslipDark()
    // The car's Dark mode setting, so the phone and the car screen stay one look.
    val darkStyle by com.github.trunone.gearslipdesktop.car.CarSettings.darkStyle.collectAsState()
    val scheme = (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).withTintedSurfaces(dark, darkStyle)
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Whether the phone app is dark: the car's App theme setting, so Light means light everywhere. */
@Composable
fun gearslipDark(): Boolean {
    val theme by com.github.trunone.gearslipdesktop.car.CarSettings.appTheme.collectAsState()
    return when (theme) {
        com.github.trunone.gearslipdesktop.car.AppTheme.PHONE -> isSystemInDarkTheme()
        com.github.trunone.gearslipdesktop.car.AppTheme.LIGHT -> false
        com.github.trunone.gearslipdesktop.car.AppTheme.DARK -> true
    }
}

/*
 * Material has no warning colour, and a warning (music missing, say) isn't an error, so these
 * amber tones are the one place the app defines it. Warning cards read them from here.
 */
internal fun warningContainer(dark: Boolean) = if (dark) Color(0xFF4A3B00) else Color(0xFFFFE08A)

internal fun onWarningContainer(dark: Boolean) = if (dark) Color(0xFFFFE08A) else Color(0xFF3A2E00)
