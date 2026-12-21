package com.github.trunone.gearslipdesktop.ui

import android.view.KeyEvent
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.github.trunone.gearslipdesktop.CarApi
import com.github.trunone.gearslipdesktop.CarApiTest
import com.github.trunone.gearslipdesktop.CarInspection
import com.github.trunone.gearslipdesktop.Insets
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.ServiceDiscovery
import com.github.trunone.gearslipdesktop.car.SensorType
import java.text.DateFormat
import java.util.Date

/**
 * The Connection page's inspection card: which Android Auto services and channels the last
 * connected car's head unit advertised, so a driver can see at a glance what it supports.
 * Supported rows open a test page for that API, and the single Test mode switch at the top
 * pauses normal communication on every API while keeping the session and channels open.
 */
@Composable
internal fun CarInspectionSection(onOpenApiTest: (CarApi) -> Unit = {}) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { CarInspection.init(context) }
    val snapshot by CarInspection.snapshot.collectAsState()
    val apiState by CarApiTest.state.collectAsState()
    SettingsSection(stringResource(R.string.inspect_title), footer = stringResource(R.string.inspect_footer)) {
        SettingsRow(
            stringResource(R.string.api_test_test_mode),
            modifier = if (apiState.sessionActive) {
                Modifier.clickable { CarApiTest.setTestMode(!apiState.testMode) }
            } else Modifier,
            subtitle = when {
                !apiState.sessionActive -> stringResource(R.string.api_test_test_mode_no_session)
                apiState.testMode -> stringResource(R.string.api_test_test_mode_on_note)
                else -> stringResource(R.string.api_test_test_mode_off_note)
            },
            icon = Icons.Filled.Build,
            tint = if (apiState.testMode) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            trailing = { Switch(checked = apiState.testMode, onCheckedChange = null, enabled = apiState.sessionActive) },
        )
        val s = snapshot
        if (s == null) {
            SettingsDivider()
            SettingsRow(stringResource(R.string.inspect_empty), icon = Icons.Filled.Info)
            return@SettingsSection
        }
        val unknown = stringResource(R.string.inspect_unknown)
        val stamp = remember(s.seenAtMs) {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.seenAtMs))
        }
        val seen = stringResource(if (s.wireless) R.string.inspect_seen_wifi else R.string.inspect_seen_usb, stamp)
        SettingsDivider()
        SettingsRow(
            stringResource(R.string.inspect_head_unit),
            subtitle = headUnitLine(s.info, unknown) + "\n" + seen,
            icon = Icons.Filled.Info,
        )
        val rows = listOf(
            CarApi.VIDEO to formatVideo(s.mainVideo),
            CarApi.CLUSTER to formatVideo(s.clusterVideo),
            CarApi.INPUT to formatInput(s.input),
            CarApi.MEDIA_AUDIO to formatAudio(s.audioFor(ServiceDiscovery.STREAM_MEDIA)),
            CarApi.GUIDANCE_AUDIO to formatAudio(s.audioFor(ServiceDiscovery.STREAM_GUIDANCE)),
            CarApi.SYSTEM_AUDIO to formatAudio(s.audioFor(STREAM_SYSTEM_AUDIO)),
            CarApi.CALL_AUDIO to formatAudio(s.audioFor(STREAM_TELEPHONY)),
            CarApi.MIC to formatAudio(listOfNotNull(s.mic)),
            CarApi.SENSORS to formatSensors(s.sensorTypes),
            CarApi.MEDIA_STATUS to s.mediaStatusChannel?.let { stringResource(R.string.inspect_channel, it) },
            CarApi.PHONE_STATUS to s.phoneStatusChannel?.let { stringResource(R.string.inspect_channel, it) },
            CarApi.NAV_STATUS to s.navStatus?.let {
                stringResource(R.string.inspect_nav_channel, it.serviceId, it.minimumIntervalMs)
            },
            CarApi.BLUETOOTH to formatBluetooth(s.bluetooth),
            CarApi.WIFI to s.wifiProjectionChannel?.let { stringResource(R.string.inspect_channel, it) },
            CarApi.VENDOR to s.vendors.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.name },
        )
        rows.forEach { (api, detail) ->
            SettingsDivider()
            CapabilityRow(
                api,
                detail,
                onClick = if (detail != null) ({ onOpenApiTest(api) }) else null,
            )
        }
    }
}

@Composable
private fun CapabilityRow(api: CarApi, detail: String?, onClick: (() -> Unit)?) {
    val supported = detail != null
    SettingsRow(
        stringResource(api.titleRes),
        if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        subtitle = if (detail != null) stringResource(R.string.inspect_supported, detail)
        else stringResource(R.string.inspect_not_offered),
        icon = if (supported) Icons.Filled.CheckCircle else Icons.Filled.Close,
        tint = if (supported) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        trailing = if (onClick != null) {
            { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) }
        } else null,
    )
}

private const val STREAM_SYSTEM_AUDIO = 2
private const val STREAM_TELEPHONY = 4

private fun headUnitLine(info: ServiceDiscovery.HeadUnitInfo, unknown: String): String {
    val makeModel = listOf(info.headUnitMake, info.headUnitModel).filter { it.isNotBlank() }.joinToString(" ")
    val car = listOf(info.carModel, info.carYear).filter { it.isNotBlank() }.joinToString(" ")
    return listOf(info.headUnitName, makeModel, car).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { unknown }
}

private fun formatVideo(video: ServiceDiscovery.VideoService?): String? {
    if (video == null) return null
    return buildString {
        append(video.codecName)
        if (video.displayId != 0) append(" · display ${video.displayId}")
        video.displayType?.let { append(" · type $it") }
        video.configs.forEach { config -> append("\n").append(formatVideoConfig(config)) }
    }
}

private fun formatVideoConfig(config: ServiceDiscovery.VideoConfig): String = buildString {
    val size = config.pixelSize()?.let { "${it.first}×${it.second}" } ?: config.resolutionName
    append("$size @ ${config.frameRateName}")
    if (config.density > 0) append(" · ${config.density} dpi")
    val margins = config.marginInsets()
    if (margins != Insets.NONE) {
        append(" · margins ${margins.left},${margins.top},${margins.right},${margins.bottom}")
    }
    if (config.pixelAspectE4 != 0) append(" · pixel aspect ${config.pixelAspectE4 / 10_000.0}")
}

private fun formatInput(input: ServiceDiscovery.InputService?): String? {
    if (input == null) return null
    if (input.touchWidth <= 0 && input.touchHeight <= 0 && input.keycodesSupported.isEmpty()) return null
    return buildString {
        if (input.touchWidth > 0 && input.touchHeight > 0) {
            append("Touch ${input.touchWidth}×${input.touchHeight}")
        } else {
            append("No touchscreen")
        }
        if (input.keycodesSupported.isNotEmpty()) {
            append("\n${input.keycodesSupported.size} keys: ")
            append(input.keycodesSupported.joinToString(", ") {
                KeyEvent.keyCodeToString(it).removePrefix("KEYCODE_")
            })
        }
        if (input.displayId != 0) append("\ndisplay ${input.displayId}")
    }
}

private fun formatAudio(services: List<ServiceDiscovery.AudioService>): String? {
    if (services.isEmpty()) return null
    return services.joinToString("\n") { service ->
        buildString {
            append(service.codecName)
            if (service.configs.isNotEmpty()) {
                append(" ")
                append(service.configs.joinToString(", ") {
                    "${it.sampleRate}Hz/${it.bits}bit/x${it.channels}"
                })
            }
            append(" · ch ${service.serviceId}")
        }
    }
}

private fun formatSensors(types: List<Int>): String? =
    types.takeIf { it.isNotEmpty() }?.joinToString(", ") { SensorType.name(it) }

private fun formatBluetooth(bluetooth: ServiceDiscovery.BluetoothService?): String? {
    if (bluetooth == null) return null
    return buildString {
        if (bluetooth.carAddress.isNotBlank()) append("Address ${bluetooth.carAddress}")
        if (bluetooth.pairingMethods.isNotEmpty()) {
            if (isNotEmpty()) append(" · ")
            append("pairing methods ${bluetooth.pairingMethods.joinToString(", ")}")
        }
        if (isEmpty()) append("channel ${bluetooth.serviceId}")
    }
}
