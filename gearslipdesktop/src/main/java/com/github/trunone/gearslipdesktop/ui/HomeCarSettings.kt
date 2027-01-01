package com.github.trunone.gearslipdesktop.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.car.CarMode
import com.github.trunone.gearslipdesktop.car.CarSettings
import com.github.trunone.gearslipdesktop.car.Units
import com.github.trunone.gearslipdesktop.car.VideoQuality
import com.github.trunone.gearslipdesktop.desktop.DesktopAppPickerRequest
import com.github.trunone.gearslipdesktop.desktop.desktopShizukuWarning
import com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup

/** The phone-side settings groups for the remaining car screen modes. */
enum class CarGroup(@param:StringRes val title: Int) {
    SCREEN(R.string.car_group_screen),
    CONNECTION(R.string.settings_connection),
    MORE(R.string.car_group_more),

    // Gearslip's own settings, listed in Home's App card.
    PERMISSIONS(R.string.perm_section),
    ABOUT(R.string.settings_about),
    ;

    val isApp: Boolean get() = this == PERMISSIONS || this == ABOUT
}

private val CarGroup.icon: androidx.compose.ui.graphics.vector.ImageVector
    get() = when (this) {
        CarGroup.SCREEN -> HomeIcons.Screen
        CarGroup.CONNECTION -> HomeIcons.Car
        CarGroup.MORE -> HomeIcons.Tune
        CarGroup.PERMISSIONS -> Icons.Filled.Lock
        CarGroup.ABOUT -> Icons.Filled.Info
    }

@Composable
private fun videoQualityChoices() = listOf(
    VideoQuality.LIGHT to stringResource(R.string.choice_video_light),
    VideoQuality.STANDARD to stringResource(R.string.choice_video_standard),
    VideoQuality.HIGH to stringResource(R.string.choice_video_high),
)

@Composable
private fun unitChoices() = listOf(
    Units.AUTO to stringResource(R.string.choice_auto),
    Units.IMPERIAL to stringResource(R.string.choice_units_imperial),
    Units.METRIC to stringResource(R.string.choice_units_metric),
)

/**
 * The Car section of the phone's Home screen: what the car screen shows, the settings that still
 * reach Dashboard, Desktop and Test modes, and the links to Connection and About.
 */
@Composable
internal fun HomeCarSettings(
    onOpen: (CarGroup) -> Unit,
    desktopAppRequest: DesktopAppPickerRequest? = null,
    onDesktopAppRequestHandled: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val carMode by CarSettings.carMode.collectAsState()
    val units by CarSettings.units.collectAsState()
    val videoQuality by CarSettings.videoQuality.collectAsState()
    val experimental by CarSettings.experimentalFeaturesEnabled.collectAsState()
    val adaptiveVideo by CarSettings.adaptiveVideoEnabled.collectAsState()
    fun str(id: Int) = context.getString(id)
    val unitsList = unitChoices()
    val videoList = videoQualityChoices()
    fun summary(group: CarGroup) = when (group) {
        CarGroup.SCREEN -> listOf(
            unitsList.firstOrNull { it.first == units }?.second.orEmpty(),
            videoList.firstOrNull { it.first == videoQuality }?.second.orEmpty(),
        )
        CarGroup.CONNECTION -> connectionSummary(context)
        CarGroup.MORE -> buildList {
            if (carMode == CarMode.TEST) add(str(R.string.summary_test_mode_on))
            add(str(if (experimental) R.string.summary_experimental_shown else R.string.summary_experimental_hidden))
        }
        CarGroup.PERMISSIONS, CarGroup.ABOUT -> emptyList()
    }.filter { it.isNotEmpty() }.joinToString(" · ")

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.home_car),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 4.dp),
        )
        SettingsCard {
            if (carMode == CarMode.TEST) {
                // Test mode lives under More; while it is on, the normal car screen modes stay locked.
                SettingsRow(
                    stringResource(R.string.car_screen_mode),
                    subtitle = stringResource(R.string.car_screen_mode_test_on),
                    trailing = {
                        Text(
                            stringResource(R.string.car_screen_mode_test),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            } else {
                Choice(
                    stringResource(R.string.car_screen_mode),
                    listOf(
                        CarMode.DASHBOARD to stringResource(R.string.car_screen_mode_dashboard),
                        CarMode.DESKTOP to stringResource(R.string.car_desktop_mode),
                    ),
                    carMode,
                    CarSettings::setCarMode,
                    note = stringResource(R.string.car_screen_mode_note),
                )
                when (carMode) {
                    CarMode.DESKTOP -> {
                        SettingsDivider()
                        DesktopStartRow(
                            desktopAppRequest = desktopAppRequest,
                            onDesktopAppRequestHandled = onDesktopAppRequestHandled,
                        )
                        SettingsDivider()
                        DesktopModeShizukuWarning()
                    }
                    CarMode.DASHBOARD -> {
                        SettingsDivider()
                        SettingsRow(
                            stringResource(R.string.dashboard_mode_hint_title),
                            subtitle = stringResource(R.string.dashboard_mode_hint),
                            icon = Icons.Filled.Info,
                        )
                        SettingsDivider()
                        Choice(
                            stringResource(R.string.car_units),
                            unitsList,
                            units,
                            CarSettings::setUnits,
                            note = stringResource(R.string.dashboard_units_note),
                        )
                    }
                    CarMode.TEST -> Unit
                }
            }
            CarGroup.entries
                .filter { !it.isApp }
                .filter { group ->
                    when (carMode) {
                        CarMode.TEST -> group in setOf(CarGroup.CONNECTION, CarGroup.MORE)
                        CarMode.DASHBOARD, CarMode.DESKTOP -> group != CarGroup.PERMISSIONS && group != CarGroup.ABOUT
                    }
                }
                .forEach { group ->
                    SettingsDivider()
                    SettingsRow(
                        stringResource(group.title),
                        Modifier.clickable { onOpen(group) },
                        subtitle = summary(group),
                        icon = group.icon,
                        trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    )
                }
        }
    }
}

/** Which link Gearslip tries first, and any that are switched off. */
private fun connectionSummary(context: android.content.Context): List<String> {
    val enabled = com.github.trunone.gearslipdesktop.AppSettings.gearslipEnabled(context)
    if (!enabled) return listOf(context.getString(R.string.summary_gearslip_off))
    val wireless = com.github.trunone.gearslipdesktop.AppSettings.wirelessAutoConnect(context)
    val cable = com.github.trunone.gearslipdesktop.AppSettings.cableEnabled(context)
    val cableFirst = com.github.trunone.gearslipdesktop.AppSettings.connectionOrder(context) ==
        com.github.trunone.gearslipdesktop.AppSettings.ConnectionOrder.CABLE_FIRST
    return when {
        cable && wireless -> listOf(context.getString(if (cableFirst) R.string.summary_cable_first else R.string.summary_wireless_first))
        cable -> listOf(context.getString(R.string.summary_cable_only))
        wireless -> listOf(context.getString(R.string.summary_wireless_only))
        else -> listOf(context.getString(R.string.summary_no_link))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CarGroupScreen(
    group: CarGroup,
    onBack: () -> Unit,
    onReplayTutorial: () -> Unit = {},
    onOpenApiTest: (com.github.trunone.gearslipdesktop.CarApi) -> Unit = {},
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(group.title)) },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (group) {
                CarGroup.SCREEN -> {
                    SettingsSection(stringResource(R.string.car_screen_video_title)) { VideoAndUnitsRows() }
                    CarScreenSection()
                }
                CarGroup.CONNECTION -> {
                    SettingsCard { ConnectionRows() }
                    CertificateSection()
                }
                CarGroup.MORE -> {
                    SettingsCard { TestModeRows() }
                    CarInspectionSection(onOpenApiTest)
                    SettingsCard { MoreRows() }
                }
                CarGroup.PERMISSIONS -> PermissionsSection(titled = false)
                CarGroup.ABOUT -> AboutSection(onReplayTutorial)
            }
        }
    }
}

@Composable
private fun VideoAndUnitsRows() {
    val videoQuality by CarSettings.videoQuality.collectAsState()
    val units by CarSettings.units.collectAsState()
    Choice(
        stringResource(R.string.car_video_quality),
        videoQualityChoices(),
        videoQuality,
        CarSettings::setVideoQuality,
        note = stringResource(R.string.car_video_quality_note),
    )
    SettingsDivider()
    Choice(
        stringResource(R.string.car_units),
        unitChoices(),
        units,
        CarSettings::setUnits,
        note = stringResource(R.string.dashboard_units_note),
    )
}

@Composable
private fun TestModeRows() {
    val testMode by CarSettings.testMode.collectAsState()
    Toggle(
        stringResource(R.string.car_screen_mode_test),
        testMode,
        CarSettings::setTestMode,
        note = stringResource(if (testMode) R.string.car_test_mode_hint else R.string.car_test_mode_toggle_note),
    )
}

@Composable
private fun MoreRows() {
    val experimental by CarSettings.experimentalFeaturesEnabled.collectAsState()
    val adaptiveVideo by CarSettings.adaptiveVideoEnabled.collectAsState()
    val navNotifications by CarSettings.navNotificationsEnabled.collectAsState()
    Toggle(
        stringResource(R.string.car_experimental),
        experimental,
        CarSettings::setExperimentalFeaturesEnabled,
        note = stringResource(R.string.car_experimental_note),
    )
    if (experimental) {
        SettingsDivider()
        Toggle(
            stringResource(R.string.car_adaptive_video),
            adaptiveVideo,
            CarSettings::setAdaptiveVideoEnabled,
            note = stringResource(R.string.car_adaptive_video_note),
        )
        SettingsDivider()
        Toggle(
            stringResource(R.string.car_nav_notifications),
            navNotifications,
            CarSettings::setNavNotificationsEnabled,
            note = stringResource(R.string.car_nav_notifications_note),
        )
    } else {
        if (adaptiveVideo) {
            SettingsDivider()
            Toggle(
                stringResource(R.string.car_adaptive_video),
                adaptiveVideo,
                CarSettings::setAdaptiveVideoEnabled,
                note = stringResource(R.string.car_adaptive_video_note),
            )
        }
        if (navNotifications) {
            SettingsDivider()
            Toggle(
                stringResource(R.string.car_nav_notifications),
                navNotifications,
                CarSettings::setNavNotificationsEnabled,
                note = stringResource(R.string.car_nav_notifications_note),
            )
        }
    }
}

private fun <T> List<Pair<T, String>>.label(value: T): String = firstOrNull { it.first == value }?.second.orEmpty()

/** A setting with a few named choices: its current one shown, the rest a tap away. */
@Composable
internal fun <T> Choice(title: String, choices: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, note: String? = null) {
    var menu by remember { mutableStateOf(false) }
    SettingsRow(
        title,
        Modifier.clickable { menu = true },
        subtitle = note,
        trailing = {
            Box {
                Text(choices.label(selected), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    choices.forEach { (value, label) ->
                        DropdownMenuItem(
                            text = { Text(label, fontWeight = if (value == selected) FontWeight.Bold else FontWeight.Normal) },
                            onClick = {
                                onSelect(value)
                                menu = false
                            },
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun Toggle(title: String, on: Boolean, onChange: (Boolean) -> Unit, note: String? = null) {
    SettingsRow(
        title,
        Modifier.clickable { onChange(!on) },
        subtitle = note,
        trailing = { Switch(checked = on, onCheckedChange = null) },
    )
}

/** Shown under Desktop mode while Shizuku isn't ready to make the display: what's missing and the fix. */
@Composable
internal fun DesktopModeShizukuWarning(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by ShizukuSetup.state.collectAsState()
    LaunchedEffect(Unit) { ShizukuSetup.refresh() }
    LifecycleResumeEffect(Unit) {
        ShizukuSetup.refresh()
        onPauseOrDispose { }
    }
    val warning = desktopShizukuWarning(state)
    if (warning == 0) return
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(warning),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        when (state) {
            ShizukuSetup.State.MISSING -> OutlinedButton(
                onClick = { GearslipLinks.open(context, "https://shizuku.rikka.app") },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.shizuku_get)) }
            ShizukuSetup.State.NEEDS_PERMISSION -> {
                OutlinedButton(
                    onClick = { ShizukuSetup.setUp() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.shizuku_set_up)) }
                OpenShizukuButton(Modifier.fillMaxWidth())
            }
            ShizukuSetup.State.STOPPED -> OpenShizukuButton(Modifier.fillMaxWidth())
            ShizukuSetup.State.READY -> Unit
        }
    }
}
