package com.github.trunone.gearslipdesktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.car.CarScreenOption
import com.github.trunone.gearslipdesktop.car.CarSettings
import com.github.trunone.gearslipdesktop.car.PreviewSize
import com.github.trunone.gearslipdesktop.car.ScreenFit
import com.github.trunone.gearslipdesktop.car.ScreenSize
import com.github.trunone.gearslipdesktop.car.TouchScale

/**
 * The car screen's real size and DPI, for a head unit that reports the wrong one and stretches
 * the picture, and the size the phone's car preview draws at. The car's own resolution/DPI
 * options are listed once a car has connected; manual resolution also takes a manual DPI.
 */
@Composable
internal fun CarScreenSection() {
    val size by CarSettings.screenSize.collectAsState()
    val density by CarSettings.carDensity.collectAsState()
    val preferred by CarSettings.preferredResolution.collectAsState()
    val options by CarSettings.carScreenOptions.collectAsState()
    val fit by CarSettings.screenFit.collectAsState()
    val touchScale by CarSettings.touchScale.collectAsState()
    val preview by CarSettings.previewSize.collectAsState()
    val previewCustom by CarSettings.previewCustom.collectAsState()
    var editingCar by remember { mutableStateOf(false) }
    var editingPreview by remember { mutableStateOf(false) }

    if (editingCar) {
        CarSizeDialog(
            size = size,
            density = density,
            preferredResolution = preferred,
            options = options,
            onDismiss = { editingCar = false },
        )
    }
    if (editingPreview) {
        SizeDialog(
            title = stringResource(R.string.screen_preview_size),
            note = stringResource(R.string.screen_preview_note),
            initial = previewCustom,
            clearLabel = null,
            onDismiss = { editingPreview = false },
            onSave = { custom ->
                CarSettings.setPreviewSize(if (custom == null) PreviewSize.LAST_CAR else PreviewSize.CUSTOM, custom)
                editingPreview = false
            },
        )
    }

    SettingsSection(
        stringResource(R.string.screen_car_screen),
        footer = stringResource(R.string.screen_footer),
    ) {
        SettingsRow(
            stringResource(R.string.screen_size),
            Modifier.clickable { editingCar = true },
            subtitle = screenSelectionSummary(size, density, preferred, options),
        )
        if (size != null) {
            SettingsDivider()
            SettingsRow(
                stringResource(R.string.screen_crop),
                Modifier.selectable(fit == ScreenFit.CROP, role = Role.RadioButton) { CarSettings.setScreenFit(ScreenFit.CROP) },
                subtitle = stringResource(R.string.screen_crop_sub),
                trailing = { RadioButton(selected = fit == ScreenFit.CROP, onClick = null) },
            )
            SettingsDivider()
            SettingsRow(
                stringResource(R.string.screen_squash),
                Modifier.selectable(fit == ScreenFit.SQUASH, role = Role.RadioButton) { CarSettings.setScreenFit(ScreenFit.SQUASH) },
                subtitle = stringResource(R.string.screen_squash_sub),
                trailing = { RadioButton(selected = fit == ScreenFit.SQUASH, onClick = null) },
            )
        }
        SettingsDivider()
        Choice(
            stringResource(R.string.car_touch_scale),
            touchScaleChoices(),
            touchScale,
            CarSettings::setTouchScale,
            note = stringResource(R.string.car_touch_scale_note),
        )
    }

    SettingsSection(stringResource(R.string.screen_preview_title)) {
        SettingsRow(
            stringResource(R.string.screen_last_car),
            Modifier.selectable(preview == PreviewSize.LAST_CAR, role = Role.RadioButton) {
                CarSettings.setPreviewSize(PreviewSize.LAST_CAR)
            },
            subtitle = stringResource(R.string.screen_last_car_sub),
            trailing = { RadioButton(selected = preview == PreviewSize.LAST_CAR, onClick = null) },
        )
        SettingsDivider()
        SettingsRow(
            stringResource(R.string.screen_this_screen),
            Modifier.selectable(preview == PreviewSize.FILL, role = Role.RadioButton) {
                CarSettings.setPreviewSize(PreviewSize.FILL)
            },
            subtitle = stringResource(R.string.screen_this_screen_sub),
            trailing = { RadioButton(selected = preview == PreviewSize.FILL, onClick = null) },
        )
        SettingsDivider()
        SettingsRow(
            stringResource(R.string.screen_custom),
            Modifier.selectable(preview == PreviewSize.CUSTOM, role = Role.RadioButton) {
                if (previewCustom == null) editingPreview = true else CarSettings.setPreviewSize(PreviewSize.CUSTOM)
            },
            subtitle = previewCustom?.toString() ?: stringResource(R.string.screen_enter_size),
            trailing = { RadioButton(selected = preview == PreviewSize.CUSTOM, onClick = null) },
        )
        if (preview == PreviewSize.CUSTOM) {
            SettingsDivider()
            SettingsRow(stringResource(R.string.screen_change_custom), Modifier.clickable { editingPreview = true })
        }
    }
}

@Composable
private fun touchScaleChoices() = listOf(
    TouchScale.AUTO to stringResource(R.string.choice_touch_auto),
    TouchScale.AS_SENT to stringResource(R.string.choice_touch_as_sent),
    TouchScale.SCALED to stringResource(R.string.choice_touch_scaled),
)

@Composable
private fun screenSelectionSummary(
    size: ScreenSize?,
    density: Int,
    preferred: String?,
    options: List<CarScreenOption>,
): String {
    if (size != null) {
        return if (density != CarSettings.DENSITY_FROM_CAR) {
            stringResource(R.string.screen_set_by_you_dpi, size.toString(), density)
        } else {
            stringResource(R.string.screen_set_by_you, size.toString())
        }
    }
    val option = options.firstOrNull { it.resolution == preferred && it.dpi == density }
    if (option != null) {
        return stringResource(R.string.screen_option_value, option.width, option.height, option.dpi)
    }
    if (preferred != null) {
        return if (density != CarSettings.DENSITY_FROM_CAR) "$preferred · $density DPI" else preferred
    }
    if (density != CarSettings.DENSITY_FROM_CAR) {
        return stringResource(R.string.screen_set_by_you_dpi_only, density)
    }
    return stringResource(R.string.screen_from_car)
}

/** Chooses the car's default, one of its saved resolution/DPI options, or a manual size and DPI. */
@Composable
private fun CarSizeDialog(
    size: ScreenSize?,
    density: Int,
    preferredResolution: String?,
    options: List<CarScreenOption>,
    onDismiss: () -> Unit,
) {
    var width by remember { mutableStateOf(size?.width?.toString().orEmpty()) }
    var height by remember { mutableStateOf(size?.height?.toString().orEmpty()) }
    var dpi by remember {
        mutableStateOf(density.takeIf { it != CarSettings.DENSITY_FROM_CAR }?.toString().orEmpty())
    }
    val parsedSize = ScreenSize.parse("${width}x$height")
    val parsedDpi = dpi.toIntOrNull()?.takeIf { it in CarSettings.CUSTOM_DENSITIES }
    val manualReady = parsedSize != null && parsedDpi != null
    val number = KeyboardOptions(keyboardType = KeyboardType.Number)
    val defaultSelected = size == null && preferredResolution == null && density == CarSettings.DENSITY_FROM_CAR
    val range = CarSettings.CUSTOM_DENSITIES

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.screen_car_size)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    stringResource(R.string.screen_car_size_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ScreenChoiceRow(
                    selected = defaultSelected,
                    title = stringResource(R.string.screen_default_option),
                    subtitle = stringResource(R.string.screen_default_option_sub),
                ) {
                    CarSettings.useCarScreenDefault()
                    onDismiss()
                }
                if (options.isNotEmpty()) {
                    Text(
                        stringResource(R.string.screen_car_options),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                    )
                    options.forEach { option ->
                        ScreenChoiceRow(
                            selected = size == null && preferredResolution == option.resolution &&
                                density == option.dpi,
                            title = stringResource(
                                R.string.screen_option_value,
                                option.width,
                                option.height,
                                option.dpi,
                            ),
                        ) {
                            CarSettings.setCarScreenOption(option)
                            onDismiss()
                        }
                    }
                }
                Text(
                    stringResource(R.string.screen_manual_resolution),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                )
                OutlinedTextField(
                    width,
                    { width = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.screen_width)) },
                    singleLine = true,
                    keyboardOptions = number,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    height,
                    { height = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.screen_height)) },
                    singleLine = true,
                    keyboardOptions = number,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    dpi,
                    { dpi = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.screen_dpi)) },
                    singleLine = true,
                    keyboardOptions = number,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(R.string.screen_dpi_note, range.first, range.last),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (parsedSize != null && parsedDpi != null) {
                        CarSettings.setManualScreen(parsedSize, parsedDpi)
                        onDismiss()
                    }
                },
                enabled = manualReady,
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun ScreenChoiceRow(
    selected: Boolean,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Asks for a width and height; [clearLabel], when given, offers going back to no size at all. */
@Composable
private fun SizeDialog(
    title: String,
    note: String,
    initial: ScreenSize?,
    clearLabel: String?,
    onDismiss: () -> Unit,
    onSave: (ScreenSize?) -> Unit,
) {
    var width by remember { mutableStateOf(initial?.width?.toString().orEmpty()) }
    var height by remember { mutableStateOf(initial?.height?.toString().orEmpty()) }
    val parsed = ScreenSize.parse("${width}x$height")
    val number = KeyboardOptions(keyboardType = KeyboardType.Number)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(note)
                OutlinedTextField(width, { width = it.filter(Char::isDigit) }, label = { Text(stringResource(R.string.screen_width)) }, singleLine = true, keyboardOptions = number)
                OutlinedTextField(height, { height = it.filter(Char::isDigit) }, label = { Text(stringResource(R.string.screen_height)) }, singleLine = true, keyboardOptions = number)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(parsed) }, enabled = parsed != null) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            if (clearLabel != null) TextButton(onClick = { onSave(null) }) { Text(clearLabel) }
            else TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
