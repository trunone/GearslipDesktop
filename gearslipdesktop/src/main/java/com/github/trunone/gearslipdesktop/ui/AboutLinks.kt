package com.github.trunone.gearslipdesktop.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

/** Where GearslipDesktop lives online: the source, the car list, and the privacy policy. */
internal object GearslipLinks {
    const val SOURCE = "https://github.com/trunone/GearslipDesktop"
    const val CARS = "$SOURCE/blob/main/CARS.md"
    const val PRIVACY = "$SOURCE/blob/main/PRIVACY.md"

    /** This version's release notes on GitHub; every release is tagged v plus its version name. */
    val RELEASE_NOTES = "$SOURCE/releases/tag/v${com.github.trunone.gearslipdesktop.BuildConfig.VERSION_NAME.substringBefore('+')}"

    fun open(context: Context, url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** The About section's links: the source code, the privacy policy, and third-party credits. */
@Composable
internal fun AboutLinkRows() {
    val context = LocalContext.current
    val arrow = @Composable {
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SettingsRow(
        stringResource(com.github.trunone.gearslipdesktop.R.string.about_source),
        Modifier.clickable { GearslipLinks.open(context, GearslipLinks.SOURCE) },
        subtitle = stringResource(com.github.trunone.gearslipdesktop.R.string.about_source_sub),
        icon = Icons.Filled.Build,
        trailing = arrow,
    )
    SettingsDivider()
    SettingsRow(
        stringResource(com.github.trunone.gearslipdesktop.R.string.privacy_policy),
        Modifier.clickable { GearslipLinks.open(context, GearslipLinks.PRIVACY) },
        subtitle = stringResource(com.github.trunone.gearslipdesktop.R.string.privacy_policy_sub),
        icon = Icons.Filled.Lock,
        trailing = arrow,
    )
    SettingsDivider()
    SettingsRow(
        stringResource(com.github.trunone.gearslipdesktop.R.string.about_voice_credits),
        subtitle = stringResource(com.github.trunone.gearslipdesktop.R.string.about_voice_credits_sub),
        icon = Icons.Filled.Favorite,
    )
}
