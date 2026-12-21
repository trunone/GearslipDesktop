package com.github.trunone.gearslipdesktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.trunone.gearslipdesktop.CarApi
import com.github.trunone.gearslipdesktop.CarApiTest
import com.github.trunone.gearslipdesktop.CarInspection
import com.github.trunone.gearslipdesktop.Insets
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.ServiceDiscovery
import com.github.trunone.gearslipdesktop.car.SensorType
import java.text.SimpleDateFormat
import java.util.Locale

// --- Vehicle sensors -------------------------------------------------------------------------

@Composable
internal fun SensorsTestPage(state: CarApiTest.UiState, snapshot: CarInspection.Snapshot?) {
    val sensors = state.sensors
    val advertised = sensors.advertised.ifEmpty { snapshot?.sensorTypes.orEmpty() }
    val readings = sensors.readings.ifEmpty {
        advertised.map { CarApiTest.SensorValue(it, SensorType.name(it), "(waiting for data)", "", 0, 0) }
    }
    val testMode = state.testMode && state.sessionActive
    val channel = state.channels[CarApi.SENSORS]?.firstOrNull()
    val canRequest = testMode && channel != null && channel in state.openChannels
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { CarApiTest.requestSensors() }, enabled = canRequest) {
                    Text(stringResource(R.string.api_test_sensors_request))
                }
                InfoLine(
                    stringResource(R.string.api_test_sensors_events, sensors.eventCount) +
                        if (sensors.lastEventAtMs > 0) " · ${formatTime(sensors.lastEventAtMs)}" else "",
                )
            }
        }
        if (readings.isEmpty()) {
            item { InfoLine(stringResource(R.string.api_test_sensors_none)) }
        }
        items(readings, key = { it.typeId }) { r ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(r.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        r.value,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (r.count > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (r.raw.isNotBlank()) InfoLine(stringResource(R.string.api_test_sensors_raw, r.raw))
                    if (r.updatedAtMs > 0) {
                        InfoLine(stringResource(R.string.api_test_sensors_updated, formatTime(r.updatedAtMs), r.count))
                    }
                }
            }
        }
        if (sensors.startStatuses.isNotEmpty() || sensors.errors.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.api_test_sensor_responses)) }
            itemsIndexed(sensors.startStatuses) { _, line -> LogLine(line) }
            itemsIndexed(sensors.errors) { _, line -> LogLine(line) }
        }
        if (sensors.log.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.api_test_log)) }
            itemsIndexed(sensors.log) { _, line -> LogLine(line) }
        }
    }
}

// --- Video and cluster -----------------------------------------------------------------------

private fun formatVideoConfigShort(config: ServiceDiscovery.VideoConfig): String = buildString {
    val size = config.pixelSize()?.let { "${it.first}×${it.second}" } ?: config.resolutionName
    append("$size @ ${config.frameRateName}")
    if (config.density > 0) append(" · ${config.density} dpi")
    val margins = config.marginInsets()
    if (margins != Insets.NONE) {
        append(" · margins ${margins.left},${margins.top},${margins.right},${margins.bottom}")
    }
}

@Composable
internal fun VideoTestPage(cluster: Boolean, state: CarApiTest.UiState, snapshot: CarInspection.Snapshot?) {
    val v = if (cluster) state.cluster else state.video
    val static = if (cluster) snapshot?.clusterVideo else snapshot?.mainVideo
    val configText = static?.configs?.joinToString("\n") { formatVideoConfigShort(it) }.orEmpty()
    val testMode = state.testMode && state.sessionActive
    val channel = v.channel ?: state.channels[if (cluster) CarApi.CLUSTER else CarApi.VIDEO]?.firstOrNull()
    val canRequest = testMode && channel != null && channel in state.openChannels
    val yes = stringResource(R.string.api_test_yes)
    val no = stringResource(R.string.api_test_no)
    val focus = v.focusMode?.let { CarApiTest.focusModeName(it) } ?: stringResource(R.string.api_test_video_focus_none)
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOf(
                        static?.codecName ?: v.codecName.ifBlank { "Video" },
                        if (cluster) stringResource(R.string.inspect_cluster) else stringResource(R.string.inspect_video),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (configText.isNotBlank()) InfoLine(configText)
                InfoLine(
                    stringResource(
                        R.string.api_test_video_state,
                        focus, v.framesSent, v.acks, v.inFlight, v.maxUnacked,
                    ),
                )
                InfoLine(stringResource(R.string.api_test_video_rate, String.format(Locale.US, "%.1f", v.fps), v.keyframes))
                if (cluster) {
                    if (!v.enabled) InfoLine(stringResource(R.string.api_test_video_cluster_off))
                    v.routeActive?.let { InfoLine(stringResource(R.string.api_test_video_route, if (it) yes else no)) }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { CarApiTest.requestVideoFocus(cluster, true) }, enabled = canRequest) {
                    Text(stringResource(R.string.api_test_video_request_focus))
                }
                OutlinedButton(onClick = { CarApiTest.requestVideoFocus(cluster, false) }, enabled = canRequest) {
                    Text(stringResource(R.string.api_test_video_hand_back))
                }
            }
        }
        if (v.log.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.api_test_log)) }
            itemsIndexed(v.log) { _, line -> LogLine(line) }
        }
    }
}

// --- Media, phone and navigation status ------------------------------------------------------

@Composable
internal fun StatusTestPage(api: CarApi, state: CarApiTest.UiState, snapshot: CarInspection.Snapshot?) {
    val st = when (api) {
        CarApi.MEDIA_STATUS -> state.mediaStatus
        CarApi.PHONE_STATUS -> state.phoneStatus
        CarApi.NAV_STATUS -> state.navStatus
        else -> CarApiTest.StatusState()
    }
    val channel = state.channels[api]?.firstOrNull()
    val testMode = state.testMode && state.sessionActive
    val canSend = testMode && channel != null && channel in state.openChannels
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.api_test_status_now, st.current.ifBlank { "—" }),
                    style = MaterialTheme.typography.bodyLarge,
                )
                st.sample?.let {
                    Text(
                        stringResource(R.string.api_test_sample_active, it),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        item {
            when (api) {
                CarApi.MEDIA_STATUS -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { CarApiTest.sendMediaSample(1) }, enabled = canSend) {
                        Text(stringResource(R.string.api_test_media_sample))
                    }
                    OutlinedButton(onClick = { CarApiTest.sendMediaSample(0) }, enabled = canSend) {
                        Text(stringResource(R.string.api_test_media_stop))
                    }
                }
                CarApi.PHONE_STATUS -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { CarApiTest.sendPhoneSample(1) }, enabled = canSend) {
                            Text(stringResource(R.string.api_test_phone_ringing))
                        }
                        Button(onClick = { CarApiTest.sendPhoneSample(2) }, enabled = canSend) {
                            Text(stringResource(R.string.api_test_phone_active))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { CarApiTest.sendPhoneSample(3) }, enabled = canSend) {
                            Text(stringResource(R.string.api_test_phone_muted))
                        }
                        OutlinedButton(onClick = { CarApiTest.sendPhoneSample(0) }, enabled = canSend) {
                            Text(stringResource(R.string.api_test_phone_none))
                        }
                    }
                }
                CarApi.NAV_STATUS -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { CarApiTest.sendNavSample(1) }, enabled = canSend) {
                        Text(stringResource(R.string.api_test_nav_turn))
                    }
                    OutlinedButton(onClick = { CarApiTest.sendNavSample(0) }, enabled = canSend) {
                        Text(stringResource(R.string.api_test_nav_none))
                    }
                }
                else -> Unit
            }
        }
        item { SectionTitle(stringResource(R.string.api_test_log)) }
        if (st.log.isEmpty()) {
            item { InfoLine(stringResource(R.string.api_test_status_empty)) }
        } else {
            itemsIndexed(st.log) { _, line -> LogLine(line) }
        }
    }
}

// --- Bluetooth pairing -----------------------------------------------------------------------

@Composable
internal fun BluetoothTestPage(state: CarApiTest.UiState, snapshot: CarInspection.Snapshot?) {
    val bt = state.bluetooth
    val static = snapshot?.bluetooth
    val address = bt.address.ifBlank { static?.carAddress.orEmpty() }
    val methods = bt.methods.ifEmpty { static?.pairingMethods.orEmpty() }
    val channel = bt.channel ?: static?.serviceId
    val open = channel != null && channel in state.openChannels
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (address.isBlank()) stringResource(R.string.api_test_bt_no_address)
                    else stringResource(R.string.api_test_bt_address, address),
                    style = MaterialTheme.typography.bodyLarge,
                )
                InfoLine(stringResource(R.string.api_test_bt_methods, methods.joinToString(", ").ifBlank { "—" }))
                if (channel != null) {
                    InfoLine(
                        stringResource(
                            R.string.api_test_bt_state,
                            if (open) stringResource(R.string.api_test_bt_open) else stringResource(R.string.api_test_bt_closed),
                        ),
                    )
                }
            }
        }
        if (bt.log.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.api_test_log)) }
            itemsIndexed(bt.log) { _, line -> LogLine(line) }
        }
    }
}

// --- Wi-Fi projection and vendor channels ----------------------------------------------------

@Composable
internal fun RawTestPage(api: CarApi, state: CarApiTest.UiState, snapshot: CarInspection.Snapshot?) {
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (api == CarApi.WIFI) {
            val raw = state.wifi
            val ch = raw?.channel ?: snapshot?.wifiProjectionChannel
            if (ch == null) {
                item { InfoLine(stringResource(R.string.api_test_no_channel)) }
            } else {
                item { InfoLine(stringResource(R.string.api_test_raw_count, raw?.count ?: 0)) }
                val msgs = raw?.messages.orEmpty()
                if (msgs.isEmpty()) {
                    item { InfoLine(stringResource(R.string.api_test_raw_empty)) }
                } else {
                    items(msgs, key = { it.seq }) { msg -> RawMessageRow(msg, timeFormat) }
                }
            }
        } else {
            val vendors = state.vendors.ifEmpty {
                snapshot?.vendors?.map { CarApiTest.RawChannelState(it.serviceId, it.name) }.orEmpty()
            }
            if (vendors.isEmpty()) {
                item { InfoLine(stringResource(R.string.api_test_vendor_none)) }
            } else {
                vendors.forEach { v ->
                    item(key = "h${v.channel}") {
                        Column {
                            SectionTitle(
                                (if (v.name.isBlank()) "Vendor" else v.name) + " · " +
                                    stringResource(R.string.api_test_channel_label, v.channel),
                            )
                            InfoLine(stringResource(R.string.api_test_raw_count, v.count))
                        }
                    }
                    if (v.messages.isEmpty()) {
                        item(key = "e${v.channel}") { InfoLine(stringResource(R.string.api_test_raw_empty)) }
                    } else {
                        items(v.messages, key = { "m${v.channel}-${it.seq}" }) { msg -> RawMessageRow(msg, timeFormat) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RawMessageRow(msg: CarApiTest.RawMessage, timeFormat: SimpleDateFormat) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            "${timeFormat.format(msg.atMs)}  ${if (msg.sent) "-> TX" else "<- RX"}  " +
                "0x${msg.messageId.toString(16).uppercase(Locale.US).padStart(4, '0')} · ${msg.size} B",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = if (msg.sent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        if (msg.preview.isNotEmpty()) {
            Text(
                msg.preview,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
