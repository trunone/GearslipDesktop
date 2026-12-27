package com.github.trunone.gearslipdesktop.ui

import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.trunone.gearslipdesktop.CarApi
import com.github.trunone.gearslipdesktop.CarApiTest
import com.github.trunone.gearslipdesktop.CarInspection
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.ServiceDiscovery
import com.github.trunone.gearslipdesktop.car.CarKeys
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Live test page for one Android Auto API, opened by tapping a supported row in the Connection
 * page's Car API inspection. Every page shows that API's own kind of data and test controls;
 * sending test data needs the car connected with Car screen set to Test mode.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarApiTestScreen(api: CarApi, onBack: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { CarInspection.init(context) }
    val state by CarApiTest.state.collectAsStateWithLifecycle()
    val snapshot by CarInspection.snapshot.collectAsState()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(api.titleRes)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            ChannelHeader(api, state)
            if (!state.sessionActive) {
                Text(
                    stringResource(R.string.api_test_inactive),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else if (!state.testMode) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                ) {
                    Text(
                        stringResource(R.string.api_test_hint_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            when (api) {
                CarApi.INPUT -> InputTestPage(state, snapshot)
                CarApi.MEDIA_AUDIO, CarApi.GUIDANCE_AUDIO, CarApi.SYSTEM_AUDIO, CarApi.CALL_AUDIO ->
                    AudioTestPage(api, state, snapshot)
                CarApi.MIC -> MicTestPage(state, snapshot)
                CarApi.SENSORS -> SensorsTestPage(state, snapshot)
                CarApi.VIDEO -> VideoTestPage(cluster = false, state, snapshot)
                CarApi.CLUSTER -> VideoTestPage(cluster = true, state, snapshot)
                CarApi.MEDIA_STATUS, CarApi.PHONE_STATUS, CarApi.NAV_STATUS -> StatusTestPage(api, state, snapshot)
                CarApi.BLUETOOTH -> BluetoothTestPage(state, snapshot)
                CarApi.WIFI, CarApi.VENDOR -> RawTestPage(api, state, snapshot)
            }
        }
    }
}

@Composable
private fun ChannelHeader(api: CarApi, state: CarApiTest.UiState) {
    val channels = state.channels[api].orEmpty()
    var notice by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (channels.isEmpty()) {
            if (state.sessionActive) {
                Text(
                    stringResource(R.string.api_test_no_channel),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            channels.forEach { ch ->
                val open = ch in state.openChannels
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        if (open) stringResource(R.string.api_test_connected, ch)
                        else stringResource(R.string.api_test_closed, ch),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (!open && state.sessionActive) {
                        OutlinedButton(onClick = {
                            if (!CarApiTest.openChannel(ch)) notice = "open failed"
                        }) { Text(stringResource(R.string.api_test_open)) }
                    }
                }
            }
        }
        notice?.let {
            Text(
                stringResource(R.string.api_test_open_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
internal fun LogLine(line: String) {
    Text(
        line,
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

@Composable
internal fun InfoLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun ActionButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled) { Text(label) }
}

private fun yesNo(value: Boolean, yes: String, no: String): String = if (value) yes else no

// --- Touchscreen and buttons -----------------------------------------------------------------

@Composable
private fun InputTestPage(state: CarApiTest.UiState, snapshot: CarInspection.Snapshot?) {
    val input = state.input
    val video = snapshot?.mainVideo
    val panel = video?.configs?.firstOrNull()?.pixelSize()
    val panelW = input.panelWidth.takeIf { it > 0 } ?: panel?.first ?: input.touchWidth.takeIf { it > 0 } ?: 1280
    val panelH = input.panelHeight.takeIf { it > 0 } ?: panel?.second ?: input.touchHeight.takeIf { it > 0 } ?: 720
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    val grid = MaterialTheme.colorScheme.outlineVariant
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val touch = input.touch

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item { SectionTitle(stringResource(R.string.api_test_touch)) }
        item {
            Box(
                Modifier.fillMaxWidth()
                    .aspectRatio(panelW.toFloat() / panelH.toFloat())
                    .clip(RoundedCornerShape(12.dp))
                    .background(surface)
                    .border(1.dp, grid, RoundedCornerShape(12.dp)),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    for (i in 1..3) {
                        val x = size.width * i / 4f
                        val y = size.height * i / 4f
                        drawLine(grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    }
                    touch?.points?.forEach { p ->
                        val cx = p.frameX.coerceIn(0, panelW - 1).toFloat() / panelW * size.width
                        val cy = p.frameY.coerceIn(0, panelH - 1).toFloat() / panelH * size.height
                        drawCircle(primary.copy(alpha = 0.25f), radius = 22.dp.toPx(), center = Offset(cx, cy))
                        drawCircle(primary, radius = 12.dp.toPx(), center = Offset(cx, cy))
                        drawCircle(onPrimary, radius = 3.dp.toPx(), center = Offset(cx, cy))
                    }
                }
                if (touch == null) {
                    Text(
                        stringResource(R.string.api_test_touch_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(16.dp),
                    )
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (touch != null) {
                    Text(stringResource(R.string.api_test_touch_current), style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${touchActionName(touch.action)} · ${touch.points.size} pointer(s) · #${touch.actionIndex}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                    )
                    touch.points.forEach { p ->
                        Text(
                            "#${p.id}  raw (${p.rawX}, ${p.rawY}) → frame (${p.frameX}, ${p.frameY})",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                        )
                    }
                }
                InfoLine(stringResource(R.string.api_test_touch_counts, input.touchCount, input.keyCount, input.relativeCount))
            }
        }
        item { SectionTitle(stringResource(R.string.api_test_buttons)) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val binding = input.keyBindingStatus
                InfoLine(
                    if (binding != null) stringResource(R.string.api_test_key_binding, binding)
                    else stringResource(R.string.api_test_key_binding_none),
                )
                InfoLine(stringResource(R.string.api_test_keys_advertised, input.advertisedKeys.size))
            }
        }
        if (input.keys.isEmpty()) {
            item { InfoLine(stringResource(R.string.api_test_buttons_empty)) }
        } else {
            items(input.keys.take(14), key = { it.seq }) { k ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        "${keyName(k.keycode)} (${k.keycode})",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = if (k.down) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        when {
                            !k.down -> "UP"
                            k.longPress -> "DOWN · long"
                            else -> "DOWN"
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item { SectionTitle(stringResource(R.string.api_test_knob)) }
        if (input.relatives.isEmpty()) {
            item { InfoLine(stringResource(R.string.api_test_no_knob)) }
        } else {
            items(input.relatives.take(8), key = { it.seq }) { r ->
                Text(
                    "${keyName(r.keycode)} (${r.keycode})  delta ${r.delta}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
            }
        }
        if (input.log.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.api_test_log)) }
            itemsIndexed(input.log) { _, line -> LogLine(line) }
        }
    }
}

private fun touchActionName(action: Int): String = when (action) {
    0 -> "DOWN"
    1 -> "UP"
    2 -> "MOVE"
    5 -> "POINTER_DOWN"
    6 -> "POINTER_UP"
    else -> "action $action"
}

private fun keyName(keycode: Int): String = when (keycode) {
    CarKeys.KEYCODE_MEDIA -> "MEDIA"
    CarKeys.KEYCODE_NAVIGATION -> "NAVIGATION"
    CarKeys.KEYCODE_TEL -> "TEL"
    CarKeys.KEYCODE_ROTARY_CONTROLLER -> "ROTARY_CONTROLLER"
    else -> {
        val raw = runCatching { KeyEvent.keyCodeToString(keycode) }.getOrDefault("")
        val name = raw.removePrefix("KEYCODE_")
        if (name.isBlank() || name == "UNKNOWN") "KEY_$keycode" else name
    }
}

// --- Audio -----------------------------------------------------------------------------------

private fun audioServicesFor(snapshot: CarInspection.Snapshot?, api: CarApi): List<ServiceDiscovery.AudioService> {
    if (snapshot == null) return emptyList()
    return when (api) {
        CarApi.MEDIA_AUDIO -> snapshot.audioFor(ServiceDiscovery.STREAM_MEDIA)
        CarApi.GUIDANCE_AUDIO -> snapshot.audioFor(ServiceDiscovery.STREAM_GUIDANCE)
        CarApi.SYSTEM_AUDIO -> snapshot.audioFor(2)
        CarApi.CALL_AUDIO -> snapshot.audioFor(4)
        else -> emptyList()
    }
}

private fun channelsLabel(channels: Int): String = when (channels) {
    1 -> "mono"
    2 -> "stereo (2 ch)"
    else -> "$channels ch"
}

@Composable
private fun AudioTestPage(api: CarApi, state: CarApiTest.UiState, snapshot: CarInspection.Snapshot?) {
    val audio = state.audio[api] ?: CarApiTest.AudioState(api)
    val static = audioServicesFor(snapshot, api)
    val staticCfg = static.firstOrNull()?.configs?.firstOrNull()
    val codecName = audio.codecName.ifBlank { static.firstOrNull()?.codecName.orEmpty() }
    val sampleRate = audio.sampleRate.takeIf { it > 0 } ?: staticCfg?.sampleRate ?: 0
    val bits = audio.bits.takeIf { it > 0 } ?: staticCfg?.bits ?: 0
    val channels = audio.channels.takeIf { it > 0 } ?: staticCfg?.channels ?: 0
    val testMode = state.testMode && state.sessionActive
    val open = audio.channel != null && audio.channel in state.openChannels
    val canPlay = testMode && open && audio.canPlayTone && audio.ready && !audio.tonePlaying
    val yes = stringResource(R.string.api_test_yes)
    val no = stringResource(R.string.api_test_no)
    val left = stringResource(R.string.api_test_audio_left)
    val right = stringResource(R.string.api_test_audio_right)
    val both = stringResource(R.string.api_test_audio_both)
    val mono = stringResource(R.string.api_test_audio_mono)
    val allMask = if (channels in 1..CarApiTest.MAX_TEST_CHANNELS) (1 shl channels) - 1 else 0
    val toneMask = audio.toneMask
    val label = when {
        channels <= 1 -> mono
        channels == 2 && toneMask == 1 -> left
        channels == 2 && toneMask == 2 -> right
        channels == 2 && toneMask == 3 -> both
        channels > 2 && toneMask == allMask && allMask != 0 ->
            stringResource(R.string.api_test_audio_all_channels_label)
        channels > 2 && Integer.bitCount(toneMask) == 1 && (toneMask and allMask) != 0 ->
            stringResource(R.string.api_test_audio_channel_label, Integer.numberOfTrailingZeros(toneMask) + 1)
        else -> both
    }
    val toneName = if (channels <= 1) channelsLabel(channels) else label
    val progress = if (audio.toneDurationMs > 0) (audio.toneElapsedMs.toFloat() / audio.toneDurationMs).coerceIn(0f, 1f) else 0f

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOf(codecName.ifBlank { "Audio" }, "${sampleRate} Hz", "$bits-bit", channelsLabel(channels))
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                )
                InfoLine(
                    stringResource(
                        R.string.api_test_audio_state,
                        yesNo(audio.ready, yes, no),
                        yesNo(audio.started, yes, no),
                        audio.focus ?: "—",
                    ),
                )
                InfoLine(
                    stringResource(
                        R.string.api_test_audio_counts,
                        audio.chunks, audio.bytes / 1024, audio.acks, audio.underflows,
                    ),
                )
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!audio.canPlayTone && (codecName.isNotBlank() || state.sessionActive)) {
                    val formatOk = audio.codecType == ServiceDiscovery.CODEC_PCM && bits == 16 && sampleRate > 0
                    if (formatOk && channels > CarApiTest.MAX_TEST_CHANNELS) {
                        InfoLine(stringResource(R.string.api_test_audio_too_many_channels, CarApiTest.MAX_TEST_CHANNELS))
                    } else {
                        InfoLine(stringResource(R.string.api_test_audio_not_pcm))
                    }
                } else if (testMode && open && !audio.ready) {
                    InfoLine(stringResource(R.string.api_test_audio_not_ready))
                }
                if (audio.tonePlaying) {
                    Button(onClick = { CarApiTest.stopTone(api) }, enabled = testMode) {
                        Text(stringResource(R.string.api_test_audio_stop))
                    }
                    Text(
                        stringResource(
                            R.string.api_test_audio_playing,
                            stringResource(R.string.api_test_audio_playing_label, toneName),
                            (progress * 100).toInt(),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        when {
                            channels == 2 -> {
                                Button(onClick = { CarApiTest.playTone(api, 1) }, enabled = canPlay) { Text(left) }
                                Button(onClick = { CarApiTest.playTone(api, 2) }, enabled = canPlay) { Text(right) }
                                Button(onClick = { CarApiTest.playTone(api, 3) }, enabled = canPlay) { Text(both) }
                            }
                            channels in 3..CarApiTest.MAX_TEST_CHANNELS -> {
                                for (channel in 0 until channels) {
                                    Button(
                                        onClick = { CarApiTest.playTone(api, 1 shl channel) },
                                        enabled = canPlay,
                                    ) { Text(stringResource(R.string.api_test_audio_channel, channel + 1)) }
                                }
                                Button(onClick = { CarApiTest.playTone(api, allMask) }, enabled = canPlay) {
                                    Text(stringResource(R.string.api_test_audio_all_channels))
                                }
                            }
                            channels <= 1 -> Button(
                                onClick = { CarApiTest.playTone(api, 1) },
                                enabled = canPlay,
                            ) { Text(mono) }
                        }
                    }
                }
                InfoLine(stringResource(R.string.api_test_audio_tone_desc))
            }
        }
        if (audio.log.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.api_test_log)) }
            itemsIndexed(audio.log) { _, line -> LogLine(line) }
        }
    }
}

// --- Car microphone --------------------------------------------------------------------------

@Composable
private fun MicTestPage(state: CarApiTest.UiState, snapshot: CarInspection.Snapshot?) {
    val mic = state.mic
    val static = snapshot?.mic
    val staticCfg = static?.configs?.firstOrNull()
    val codecName = mic.codecName.ifBlank { static?.codecName.orEmpty() }
    val sampleRate = mic.sampleRate.takeIf { it > 0 } ?: staticCfg?.sampleRate ?: 0
    val bits = mic.bits.takeIf { it > 0 } ?: staticCfg?.bits ?: 0
    val channels = mic.channels.takeIf { it > 0 } ?: staticCfg?.channels ?: 0
    val testMode = state.testMode && state.sessionActive
    val open = mic.channel != null && mic.channel in state.openChannels
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(mic.recording) {
        while (mic.recording) {
            nowMs = System.currentTimeMillis()
            delay(200)
        }
    }
    val elapsed = if (mic.recording && mic.startedAtMs > 0) (nowMs - mic.startedAtMs).coerceAtLeast(0) else 0L
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outlineVariant
    val wave = mic.waveform

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOf(codecName.ifBlank { "Microphone" }, "${sampleRate} Hz", "$bits-bit", channelsLabel(channels))
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                )
                InfoLine(
                    if (mic.recording) {
                        stringResource(R.string.api_test_mic_recording, mic.packets, mic.bytes, formatDuration(elapsed))
                    } else {
                        stringResource(R.string.api_test_mic_idle)
                    },
                )
                if (testMode && open && !mic.ready) InfoLine(stringResource(R.string.api_test_mic_not_ready))
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (mic.recording) {
                    Button(onClick = { CarApiTest.stopMicTest() }, enabled = testMode) {
                        Text(stringResource(R.string.api_test_mic_stop))
                    }
                } else {
                    Button(
                        onClick = { CarApiTest.startMicTest() },
                        enabled = testMode && open && mic.ready,
                    ) { Text(stringResource(R.string.api_test_mic_start)) }
                }
                Canvas(
                    Modifier.fillMaxWidth().height(72.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    if (wave.isEmpty()) {
                        drawLine(
                            outline,
                            Offset(0f, size.height / 2f),
                            Offset(size.width, size.height / 2f),
                            strokeWidth = 2f,
                        )
                    } else {
                        val barW = size.width / wave.size
                        wave.forEachIndexed { i, v ->
                            val h = v.coerceIn(0f, 1f) * size.height / 2f
                            drawRect(
                                color = primary,
                                topLeft = Offset(i * barW + 1f, size.height / 2f - h),
                                size = Size((barW - 2f).coerceAtLeast(1f), h * 2f),
                            )
                        }
                    }
                }
                LinearProgressIndicator(
                    progress = { mic.level.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                InfoLine(
                    stringResource(
                        R.string.api_test_mic_level,
                        (mic.level * 100).toInt().coerceIn(0, 100),
                        (mic.peak * 100).toInt().coerceIn(0, 100),
                    ),
                )
            }
        }
        if (mic.log.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.api_test_log)) }
            itemsIndexed(mic.log) { _, line -> LogLine(line) }
        }
    }
}

internal fun formatDuration(ms: Long): String {
    val seconds = ms / 1000.0
    return if (seconds < 60) String.format(Locale.US, "%.1f s", seconds)
    else String.format(Locale.US, "%d:%04.1f", (seconds / 60).toInt(), seconds % 60)
}

internal fun formatTime(ms: Long): String =
    if (ms <= 0) "—" else SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(ms))
