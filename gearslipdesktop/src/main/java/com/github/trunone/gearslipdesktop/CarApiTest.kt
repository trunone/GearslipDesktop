package com.github.trunone.gearslipdesktop

import androidx.annotation.StringRes
import com.github.trunone.gearslipdesktop.car.SensorType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** One Android Auto service family in the Connection page's inspection, and its test page. */
enum class CarApi(@param:StringRes val titleRes: Int) {
    VIDEO(R.string.inspect_video),
    CLUSTER(R.string.inspect_cluster),
    INPUT(R.string.inspect_input),
    MEDIA_AUDIO(R.string.inspect_media_audio),
    GUIDANCE_AUDIO(R.string.inspect_guidance_audio),
    SYSTEM_AUDIO(R.string.inspect_system_audio),
    CALL_AUDIO(R.string.inspect_telephony_audio),
    MIC(R.string.inspect_mic),
    SENSORS(R.string.inspect_sensors),
    MEDIA_STATUS(R.string.inspect_media_status),
    PHONE_STATUS(R.string.inspect_phone_status),
    NAV_STATUS(R.string.inspect_nav_status),
    BLUETOOTH(R.string.inspect_bluetooth),
    WIFI(R.string.inspect_wifi),
    VENDOR(R.string.inspect_vendor),
}

/**
 * The live test pages behind Car API inspection: decoded per-API state and the bridge that runs
 * test actions on the active session. With total Test mode on, normal GearslipDesktop traffic on
 * every API is paused while the session and its channels stay open, so each page can exercise
 * its API on its own.
 */
object CarApiTest {

    /** Most channels a PCM audio test tone supports (one bit per channel in the tone mask). */
    const val MAX_TEST_CHANNELS = 16

    // --- Input -------------------------------------------------------------------------------

    data class TouchPointView(val id: Int, val rawX: Int, val rawY: Int, val frameX: Int, val frameY: Int)

    data class TouchView(
        val seq: Long,
        val atMs: Long,
        val action: Int,
        val actionIndex: Int,
        val points: List<TouchPointView>,
    )

    data class KeyView(val seq: Long, val atMs: Long, val keycode: Int, val down: Boolean, val longPress: Boolean)

    data class RelativeView(val seq: Long, val atMs: Long, val keycode: Int, val delta: Int)

    data class InputState(
        val panelWidth: Int = 0,
        val panelHeight: Int = 0,
        val touchWidth: Int = 0,
        val touchHeight: Int = 0,
        val touch: TouchView? = null,
        val touches: List<TouchView> = emptyList(),
        val keys: List<KeyView> = emptyList(),
        val relatives: List<RelativeView> = emptyList(),
        val advertisedKeys: List<Int> = emptyList(),
        val keyBindingStatus: Int? = null,
        val touchCount: Int = 0,
        val keyCount: Int = 0,
        val relativeCount: Int = 0,
        val log: List<String> = emptyList(),
    )

    // --- Audio -------------------------------------------------------------------------------

    data class AudioState(
        val api: CarApi,
        val channel: Int? = null,
        val streamName: String = "",
        val codecName: String = "",
        val codecType: Int = 0,
        val sampleRate: Int = 0,
        val bits: Int = 0,
        val channels: Int = 0,
        val open: Boolean = false,
        val ready: Boolean = false,
        val started: Boolean = false,
        val focus: String? = null,
        val tonePlaying: Boolean = false,
        val toneMask: Int = 0,
        val toneFrequency: Int = 440,
        val toneElapsedMs: Long = 0,
        val toneDurationMs: Long = 0,
        val chunks: Int = 0,
        val bytes: Long = 0,
        val acks: Int = 0,
        val underflows: Int = 0,
        val log: List<String> = emptyList(),
    ) {
        val canPlayTone: Boolean
            get() = codecType == ServiceDiscovery.CODEC_PCM && bits == 16 && sampleRate > 0 &&
                channels in 1..MAX_TEST_CHANNELS
    }

    // --- Microphone --------------------------------------------------------------------------

    data class MicState(
        val channel: Int? = null,
        val codecName: String = "",
        val codecType: Int = 0,
        val sampleRate: Int = 0,
        val bits: Int = 0,
        val channels: Int = 0,
        val open: Boolean = false,
        val ready: Boolean = false,
        val recording: Boolean = false,
        val session: Int = 0,
        val packets: Int = 0,
        val bytes: Long = 0,
        val startedAtMs: Long = 0,
        val level: Float = 0f,
        val peak: Float = 0f,
        val waveform: List<Float> = emptyList(),
        val log: List<String> = emptyList(),
    )

    // --- Sensors -----------------------------------------------------------------------------

    data class SensorValue(
        val typeId: Int,
        val name: String,
        val value: String,
        val raw: String,
        val updatedAtMs: Long,
        val count: Int,
    )

    data class SensorsState(
        val advertised: List<Int> = emptyList(),
        val readings: List<SensorValue> = emptyList(),
        val startStatuses: List<String> = emptyList(),
        val errors: List<String> = emptyList(),
        val eventCount: Int = 0,
        val lastEventAtMs: Long = 0,
        val log: List<String> = emptyList(),
    )

    // --- Video -------------------------------------------------------------------------------

    data class VideoState(
        val cluster: Boolean = false,
        val channel: Int? = null,
        val codecName: String = "",
        val configText: String = "",
        val focusMode: Int? = null,
        val framesSent: Int = 0,
        val acks: Int = 0,
        val inFlight: Int = 0,
        val maxUnacked: Int = 0,
        val fps: Float = 0f,
        val keyframes: Int = 0,
        val underflows: Int = 0,
        val enabled: Boolean = true,
        val routeActive: Boolean? = null,
        val log: List<String> = emptyList(),
    )

    // --- Status channels ---------------------------------------------------------------------

    data class StatusState(
        val current: String = "",
        val sample: String? = null,
        val log: List<String> = emptyList(),
    )

    // --- Bluetooth / raw channels ------------------------------------------------------------

    data class BluetoothState(
        val channel: Int? = null,
        val address: String = "",
        val methods: List<Int> = emptyList(),
        val open: Boolean = false,
        val log: List<String> = emptyList(),
    )

    data class RawMessage(
        val seq: Long,
        val atMs: Long,
        val sent: Boolean,
        val messageId: Int,
        val size: Int,
        val preview: String,
    )

    data class RawChannelState(
        val channel: Int,
        val name: String = "",
        val open: Boolean = false,
        val messages: List<RawMessage> = emptyList(),
        val count: Int = 0,
    )

    data class UiState(
        val sessionActive: Boolean = false,
        val testMode: Boolean = false,
        val channels: Map<CarApi, List<Int>> = emptyMap(),
        val openChannels: Set<Int> = emptySet(),
        val input: InputState = InputState(),
        val audio: Map<CarApi, AudioState> = emptyMap(),
        val mic: MicState = MicState(),
        val sensors: SensorsState = SensorsState(),
        val video: VideoState = VideoState(cluster = false),
        val cluster: VideoState = VideoState(cluster = true),
        val mediaStatus: StatusState = StatusState(),
        val phoneStatus: StatusState = StatusState(),
        val navStatus: StatusState = StatusState(),
        val bluetooth: BluetoothState = BluetoothState(),
        val wifi: RawChannelState? = null,
        val vendors: List<RawChannelState> = emptyList(),
    )

    /** Implemented by [GearslipRunner] while a session is active. */
    interface Sender {
        fun setTestMode(enabled: Boolean): Boolean
        fun openTestChannel(channel: Int): Boolean
        fun playTone(api: CarApi, mask: Int): Boolean
        fun stopTone(api: CarApi)
        fun requestSensors(): Boolean
        fun startMicTest(): Boolean
        fun stopMicTest()
        fun sendMediaSample(kind: Int): Boolean
        fun sendPhoneSample(kind: Int): Boolean
        fun sendNavSample(kind: Int): Boolean
        fun requestVideoFocus(cluster: Boolean, projected: Boolean): Boolean
    }

    private const val MAX_LOG = 80
    private const val MAX_ITEMS = 40
    private const val MAX_RAW = 60
    private const val PREVIEW_BYTES = 32
    private const val MSG_CHANNEL_OPEN_REQUEST = 7
    private const val MSG_CHANNEL_OPEN_RESPONSE = 8
    private const val MSG_DATA = 0
    private val HEX = "0123456789ABCDEF".toCharArray()
    private val seq = AtomicLong(0)

    private val lock = Any()
    private var sender: Sender? = null
    private val channelToApi = HashMap<Int, CarApi>()
    private val apiChannels = HashMap<CarApi, MutableList<Int>>()
    private val channelNames = HashMap<Int, String>()

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    // --- Session and registration ------------------------------------------------------------

    fun beginSession(sender: Sender) {
        synchronized(lock) {
            this.sender = sender
            channelToApi.clear()
            apiChannels.clear()
            channelNames.clear()
        }
        _state.value = UiState(sessionActive = true)
    }

    fun endSession(sender: Sender) {
        val same = synchronized(lock) {
            if (this.sender !== sender) return@synchronized false
            this.sender = null
            true
        }
        if (!same) return
        _state.update { s ->
            s.copy(
                sessionActive = false,
                testMode = false,
                openChannels = emptySet(),
                audio = s.audio.mapValues { (_, a) ->
                    a.copy(open = false, ready = false, started = false, tonePlaying = false, focus = null)
                },
                mic = s.mic.copy(open = false, ready = false, recording = false, level = 0f),
                bluetooth = s.bluetooth.copy(open = false),
                wifi = s.wifi?.copy(open = false),
                vendors = s.vendors.map { it.copy(open = false) },
            )
        }
    }

    fun register(api: CarApi, channel: Int, name: String? = null) {
        if (channel <= 0) return
        synchronized(lock) {
            channelToApi[channel] = api
            val list = apiChannels.getOrPut(api) { ArrayList() }
            if (channel !in list) list.add(channel)
            if (name != null) channelNames[channel] = name
        }
        _state.update { s ->
            val channels = s.channels.toMutableMap()
            val list = channels[api].orEmpty().toMutableList()
            if (channel !in list) list.add(channel)
            channels[api] = list
            var out = s.copy(channels = channels)
            when (api) {
                CarApi.MEDIA_AUDIO, CarApi.GUIDANCE_AUDIO, CarApi.SYSTEM_AUDIO, CarApi.CALL_AUDIO -> {
                    val cur = out.audio[api] ?: AudioState(api)
                    if (cur.channel == null) out = out.copy(audio = out.audio + (api to cur.copy(channel = channel)))
                }
                CarApi.MIC -> if (out.mic.channel == null) out = out.copy(mic = out.mic.copy(channel = channel))
                CarApi.VIDEO -> if (out.video.channel == null) out = out.copy(video = out.video.copy(channel = channel))
                CarApi.CLUSTER -> if (out.cluster.channel == null) out = out.copy(cluster = out.cluster.copy(channel = channel))
                CarApi.BLUETOOTH -> if (out.bluetooth.channel == null) out = out.copy(bluetooth = out.bluetooth.copy(channel = channel))
                CarApi.WIFI -> if (out.wifi == null) out = out.copy(wifi = RawChannelState(channel, name.orEmpty()))
                CarApi.VENDOR -> {
                    val others = out.vendors.filter { it.channel != channel }
                    out = out.copy(vendors = (others + RawChannelState(channel, name.orEmpty())).sortedBy { it.channel })
                }
                else -> Unit
            }
            out
        }
    }

    fun setAudioInfo(api: CarApi, service: ServiceDiscovery.AudioService) {
        val config = service.configs.firstOrNull()
        updateAudio(api) {
            it.copy(
                channel = service.serviceId,
                streamName = service.streamName,
                codecName = service.codecName,
                codecType = service.codecType,
                sampleRate = config?.sampleRate ?: 0,
                bits = config?.bits ?: 0,
                channels = config?.channels ?: 0,
            )
        }
    }

    fun setMicInfo(service: ServiceDiscovery.AudioService) {
        val config = service.configs.firstOrNull()
        updateMic {
            it.copy(
                channel = service.serviceId,
                codecName = service.codecName,
                codecType = service.codecType,
                sampleRate = config?.sampleRate ?: 0,
                bits = config?.bits ?: 0,
                channels = config?.channels ?: 0,
            )
        }
    }

    fun setInputInfo(keycodes: List<Int>, touchWidth: Int, touchHeight: Int, panel: Pair<Int, Int>?) {
        _state.update { s ->
            s.copy(
                input = s.input.copy(
                    advertisedKeys = keycodes,
                    touchWidth = touchWidth,
                    touchHeight = touchHeight,
                    panelWidth = panel?.first ?: s.input.panelWidth,
                    panelHeight = panel?.second ?: s.input.panelHeight,
                ),
            )
        }
    }

    fun setBluetoothInfo(channel: Int, address: String, methods: List<Int>) {
        _state.update { s ->
            s.copy(bluetooth = s.bluetooth.copy(channel = channel, address = address, methods = methods))
        }
    }

    fun setSensorTypes(types: List<Int>) {
        _state.update { s ->
            s.copy(
                sensors = s.sensors.copy(
                    advertised = types,
                    readings = types.map { SensorValue(it, SensorType.name(it), "(waiting for data)", "", 0, 0) },
                ),
            )
        }
    }

    fun setClusterEnabled(enabled: Boolean) {
        updateVideo(cluster = true) { it.copy(enabled = enabled) }
    }

    // --- Test mode ---------------------------------------------------------------------------

    fun setTestMode(enabled: Boolean): Boolean {
        val s = synchronized(lock) { sender } ?: return false
        val ok = runCatching { s.setTestMode(enabled) }.getOrDefault(false)
        if (ok) {
            _state.update { st ->
                st.copy(
                    testMode = enabled,
                    mediaStatus = if (!enabled) st.mediaStatus.copy(sample = null) else st.mediaStatus,
                    phoneStatus = if (!enabled) st.phoneStatus.copy(sample = null) else st.phoneStatus,
                    navStatus = if (!enabled) st.navStatus.copy(sample = null) else st.navStatus,
                )
            }
        }
        return ok
    }

    fun onTestModeApplied(enabled: Boolean) {
        _state.update { st ->
            st.copy(
                testMode = enabled,
                mediaStatus = if (!enabled) st.mediaStatus.copy(sample = null) else st.mediaStatus,
                phoneStatus = if (!enabled) st.phoneStatus.copy(sample = null) else st.phoneStatus,
                navStatus = if (!enabled) st.navStatus.copy(sample = null) else st.navStatus,
            )
        }
    }

    // --- Actions -----------------------------------------------------------------------------

    fun openChannel(channel: Int): Boolean = synchronized(lock) { sender }?.openTestChannel(channel) ?: false

    fun playTone(api: CarApi, mask: Int): Boolean = synchronized(lock) { sender }?.playTone(api, mask) ?: false

    fun stopTone(api: CarApi) {
        synchronized(lock) { sender }?.stopTone(api)
    }

    fun requestSensors(): Boolean = synchronized(lock) { sender }?.requestSensors() ?: false

    fun startMicTest(): Boolean = synchronized(lock) { sender }?.startMicTest() ?: false

    fun stopMicTest() {
        synchronized(lock) { sender }?.stopMicTest()
    }

    fun sendMediaSample(kind: Int): Boolean = synchronized(lock) { sender }?.sendMediaSample(kind) ?: false

    fun sendPhoneSample(kind: Int): Boolean = synchronized(lock) { sender }?.sendPhoneSample(kind) ?: false

    fun sendNavSample(kind: Int): Boolean = synchronized(lock) { sender }?.sendNavSample(kind) ?: false

    fun requestVideoFocus(cluster: Boolean, projected: Boolean): Boolean =
        synchronized(lock) { sender }?.requestVideoFocus(cluster, projected) ?: false

    // --- Input hooks -------------------------------------------------------------------------

    fun onTouch(action: Int, actionIndex: Int, points: List<TouchPointView>, panel: Pair<Int, Int>?) {
        val now = System.currentTimeMillis()
        val e = TouchView(seq.incrementAndGet(), now, action, actionIndex, points)
        _state.update { s ->
            val inp = s.input
            s.copy(
                input = inp.copy(
                    panelWidth = panel?.first?.takeIf { it > 0 } ?: inp.panelWidth,
                    panelHeight = panel?.second?.takeIf { it > 0 } ?: inp.panelHeight,
                    touch = e,
                    touches = (listOf(e) + inp.touches).take(MAX_ITEMS),
                    touchCount = inp.touchCount + 1,
                ),
            )
        }
    }

    fun onKey(keycode: Int, down: Boolean, longPress: Boolean) {
        val now = System.currentTimeMillis()
        val e = KeyView(seq.incrementAndGet(), now, keycode, down, longPress)
        _state.update { s ->
            val inp = s.input
            s.copy(input = inp.copy(keys = (listOf(e) + inp.keys).take(MAX_ITEMS), keyCount = inp.keyCount + 1))
        }
    }

    fun onRelative(keycode: Int, delta: Int) {
        val now = System.currentTimeMillis()
        val e = RelativeView(seq.incrementAndGet(), now, keycode, delta)
        _state.update { s ->
            val inp = s.input
            s.copy(input = inp.copy(relatives = (listOf(e) + inp.relatives).take(MAX_ITEMS), relativeCount = inp.relativeCount + 1))
        }
    }

    fun onKeyBinding(status: Int) {
        _state.update { s ->
            s.copy(
                input = s.input.copy(
                    keyBindingStatus = status,
                    log = addLog(s.input.log, "KeyBindingResponse: status=$status"),
                ),
            )
        }
    }

    fun inputLog(line: String) {
        _state.update { s -> s.copy(input = s.input.copy(log = addLog(s.input.log, line))) }
    }

    // --- Audio hooks -------------------------------------------------------------------------

    fun updateAudio(api: CarApi, transform: (AudioState) -> AudioState) {
        _state.update { s ->
            val cur = s.audio[api] ?: AudioState(api)
            s.copy(audio = s.audio + (api to transform(cur)))
        }
    }

    fun audioLog(api: CarApi, line: String) {
        updateAudio(api) { it.copy(log = addLog(it.log, line)) }
    }

    fun audioFocusRequest(api: CarApi, type: Int) {
        updateAudio(api) { it.copy(log = addLog(it.log, "-> AudioFocusRequest(${focusTypeName(type)})")) }
    }

    fun audioFocusResponse(api: CarApi, state: Int) {
        updateAudio(api) {
            it.copy(
                focus = focusStateName(state),
                log = addLog(it.log, "<- AudioFocusResponse(${focusStateName(state)})"),
            )
        }
    }

    // --- Microphone hooks --------------------------------------------------------------------

    fun updateMic(transform: (MicState) -> MicState) {
        _state.update { s -> s.copy(mic = transform(s.mic)) }
    }

    fun micLog(line: String) {
        updateMic { it.copy(log = addLog(it.log, line)) }
    }

    // --- Sensor hooks ------------------------------------------------------------------------

    fun sensorLog(line: String) {
        _state.update { s -> s.copy(sensors = s.sensors.copy(log = addLog(s.sensors.log, line))) }
    }

    fun sensorStartResponse(status: Int) {
        val line = "SensorStartResponse: status=$status"
        _state.update { s ->
            s.copy(
                sensors = s.sensors.copy(
                    startStatuses = (listOf(line) + s.sensors.startStatuses).take(20),
                    log = addLog(s.sensors.log, line),
                ),
            )
        }
    }

    fun sensorError(type: Int, error: Int) {
        val line = "SensorError: ${SensorType.name(type)} error=$error"
        _state.update { s ->
            s.copy(
                sensors = s.sensors.copy(
                    errors = (listOf(line) + s.sensors.errors).take(20),
                    log = addLog(s.sensors.log, line),
                ),
            )
        }
    }

    fun sensorEvent(body: ByteArray) {
        val now = System.currentTimeMillis()
        val fields = Wire.fields(body).filter { it.wireType == 2 }
        val lines = ArrayList<String>()
        _state.update { s ->
            val existing = s.sensors.readings.associateBy { it.typeId }.toMutableMap()
            fields.groupBy { it.number }.forEach { (number, group) ->
                val bytes = group.lastOrNull()?.bytes ?: return@forEach
                val raw = Protobuf.describe(bytes, indent = "").trim().replace("\n", ", ")
                val value = decodeSensorValue(number, bytes, raw)
                val prev = existing[number]
                existing[number] = SensorValue(number, SensorType.name(number), value, raw, now, (prev?.count ?: 0) + 1)
                lines += "${SensorType.name(number)}: $value"
            }
            s.sensors.advertised.forEach { type ->
                if (existing[type] == null) existing[type] = SensorValue(type, SensorType.name(type), "(waiting for data)", "", 0, 0)
            }
            val updated = existing.values.sortedBy { it.typeId }
            s.copy(
                sensors = s.sensors.copy(
                    readings = updated,
                    eventCount = s.sensors.eventCount + 1,
                    lastEventAtMs = now,
                    log = (lines + s.sensors.log).take(MAX_LOG),
                ),
            )
        }
    }

    // --- Video hooks -------------------------------------------------------------------------

    fun updateVideo(cluster: Boolean, transform: (VideoState) -> VideoState) {
        _state.update { s ->
            if (cluster) s.copy(cluster = transform(s.cluster)) else s.copy(video = transform(s.video))
        }
    }

    fun videoLog(cluster: Boolean, line: String) {
        updateVideo(cluster) { it.copy(log = addLog(it.log, line)) }
    }

    // --- Status hooks ------------------------------------------------------------------------

    fun updateMediaStatus(transform: (StatusState) -> StatusState) {
        _state.update { it.copy(mediaStatus = transform(it.mediaStatus)) }
    }

    fun updatePhoneStatus(transform: (StatusState) -> StatusState) {
        _state.update { it.copy(phoneStatus = transform(it.phoneStatus)) }
    }

    fun updateNavStatus(transform: (StatusState) -> StatusState) {
        _state.update { it.copy(navStatus = transform(it.navStatus)) }
    }

    fun statusLog(api: CarApi, line: String) {
        when (api) {
            CarApi.MEDIA_STATUS -> updateMediaStatus { it.copy(log = addLog(it.log, line)) }
            CarApi.PHONE_STATUS -> updatePhoneStatus { it.copy(log = addLog(it.log, line)) }
            CarApi.NAV_STATUS -> updateNavStatus { it.copy(log = addLog(it.log, line)) }
            else -> Unit
        }
    }

    fun setSample(api: CarApi, label: String?) {
        when (api) {
            CarApi.MEDIA_STATUS -> updateMediaStatus { it.copy(sample = label) }
            CarApi.PHONE_STATUS -> updatePhoneStatus { it.copy(sample = label) }
            CarApi.NAV_STATUS -> updateNavStatus { it.copy(sample = label) }
            else -> Unit
        }
    }

    // --- Bluetooth hooks ---------------------------------------------------------------------

    fun bluetoothLog(line: String) {
        _state.update { it.copy(bluetooth = it.bluetooth.copy(log = addLog(it.bluetooth.log, line))) }
    }

    // --- Channel open state ------------------------------------------------------------------

    fun setChannelOpen(channel: Int, open: Boolean) {
        _state.update { s ->
            val openSet = if (open) s.openChannels + channel else s.openChannels - channel
            s.copy(
                openChannels = openSet,
                audio = s.audio.mapValues { (_, a) -> if (a.channel == channel) a.copy(open = open) else a },
                mic = if (s.mic.channel == channel) s.mic.copy(open = open) else s.mic,
                bluetooth = if (s.bluetooth.channel == channel) s.bluetooth.copy(open = open) else s.bluetooth,
                wifi = s.wifi?.let { if (it.channel == channel) it.copy(open = open) else it },
                vendors = s.vendors.map { if (it.channel == channel) it.copy(open = open) else it },
            )
        }
    }

    // --- Traffic observation -----------------------------------------------------------------

    /** Called for every message sent or received on a service channel. */
    fun observe(sent: Boolean, channel: Int, messageId: Int, body: ByteArray) {
        if (channel <= 0) return
        val api = synchronized(lock) { channelToApi[channel] } ?: return
        if (sent && messageId == MSG_CHANNEL_OPEN_REQUEST) {
            apiLog(api, "-> ChannelOpenRequest")
            return
        }
        if (!sent && messageId == MSG_CHANNEL_OPEN_RESPONSE) {
            val status = Protobuf.readInt32Field(body, 1) ?: 0
            setChannelOpen(channel, status == 0)
            val line = "<- ChannelOpenResponse: status=$status"
            if (api == CarApi.WIFI || api == CarApi.VENDOR) rawLog(channel, sent, messageId, body) else apiLog(api, line)
            return
        }
        when (api) {
            CarApi.MEDIA_AUDIO, CarApi.GUIDANCE_AUDIO, CarApi.SYSTEM_AUDIO, CarApi.CALL_AUDIO ->
                audioMessage(api, sent, messageId, body)
            CarApi.MEDIA_STATUS -> mediaStatusMessage(sent, messageId, body)
            CarApi.PHONE_STATUS -> phoneStatusMessage(sent, messageId, body)
            CarApi.NAV_STATUS -> navStatusMessage(sent, messageId, body)
            CarApi.BLUETOOTH -> bluetoothMessage(sent, messageId, body)
            CarApi.WIFI, CarApi.VENDOR -> rawLog(channel, sent, messageId, body)
            CarApi.VIDEO -> videoMessage(cluster = false, sent = sent, messageId = messageId, body = body)
            CarApi.CLUSTER -> videoMessage(cluster = true, sent = sent, messageId = messageId, body = body)
            CarApi.SENSORS -> if (sent && messageId == 32769) {
                val f = Wire.fields(body)
                sensorLog("-> SensorStartRequest(sensor_type=${Wire.varint(f, 1)}, period=${Wire.varint(f, 2)})")
            }
            CarApi.INPUT -> if (sent && messageId == 32770) inputLog("-> KeyBindingRequest")
            CarApi.MIC -> Unit
        }
    }

    private fun apiLog(api: CarApi, line: String) {
        when (api) {
            CarApi.VIDEO -> videoLog(false, line)
            CarApi.CLUSTER -> videoLog(true, line)
            CarApi.INPUT -> inputLog(line)
            CarApi.MEDIA_AUDIO, CarApi.GUIDANCE_AUDIO, CarApi.SYSTEM_AUDIO, CarApi.CALL_AUDIO -> audioLog(api, line)
            CarApi.MIC -> micLog(line)
            CarApi.SENSORS -> sensorLog(line)
            CarApi.MEDIA_STATUS, CarApi.PHONE_STATUS, CarApi.NAV_STATUS -> statusLog(api, line)
            CarApi.BLUETOOTH -> bluetoothLog(line)
            CarApi.WIFI, CarApi.VENDOR -> Unit
        }
    }

    private fun audioMessage(api: CarApi, sent: Boolean, messageId: Int, body: ByteArray) {
        // Data frames and per-chunk Acks are counted in the page's stats, not logged line by line.
        if (messageId == MSG_DATA || messageId == 32772) return
        val arrow = if (sent) "->" else "<-"
        val f = Wire.fields(body)
        val line = when (messageId) {
            32768 -> "$arrow Setup(codec=${codecName(Wire.varint(f, 1)?.toInt() ?: 0)})"
            32771 -> {
                val status = Wire.varint(f, 1)?.toInt()
                val max = Wire.varint(f, 2)?.toInt()
                val indices = f.filter { it.number == 3 && it.wireType == 0 }.map { it.varint.toInt() }
                "$arrow Config(status=${if (status == 1) "WAIT" else if (status == 2) "READY" else status.toString()}, " +
                    "max_unacked=$max, configs=$indices)"
            }
            32769 -> "$arrow Start(session=${Wire.varint(f, 1)}, config=${Wire.varint(f, 2)})"
            32770 -> "$arrow Stop(session=${Wire.varint(f, 1)})"
            32772 -> "$arrow Ack(session=${Wire.varint(f, 1)}, ack=${Wire.varint(f, 2)})"
            255 -> "$arrow SetupAnswer(status=${Wire.varint(f, 1)})"
            32779 -> "$arrow Underflow"
            else -> "$arrow Msg 0x${messageId.toString(16).uppercase(Locale.US).padStart(4, '0')} (${body.size} B)"
        }
        audioLog(api, line)
    }

    private fun mediaStatusMessage(sent: Boolean, messageId: Int, body: ByteArray) {
        val arrow = if (sent) "->" else "<-"
        val f = Wire.fields(body)
        when (messageId) {
            32769 -> {
                val state = Wire.varint(f, 1)?.toInt() ?: 0
                val source = Wire.string(f, 2)
                val pos = Wire.varint(f, 3)?.toInt() ?: 0
                val summary = "${mediaStateName(state)} · ${source.ifBlank { "?" }} · ${pos}s"
                updateMediaStatus { it.copy(current = summary, log = addLog(it.log, "$arrow Status($summary)")) }
            }
            32771 -> {
                val title = Wire.string(f, 1)
                val artist = Wire.string(f, 2)
                val album = Wire.string(f, 3)
                val artSize = Wire.bytes(f, 4)?.size ?: 0
                val duration = Wire.varint(f, 6)?.toInt() ?: 0
                val summary = buildString {
                    append("\"${title.ifBlank { "?" }}\"")
                    if (artist.isNotBlank()) append(" — $artist")
                    if (album.isNotBlank()) append(" ($album)")
                    if (duration > 0) append(" · ${duration}s")
                    if (artSize > 0) append(" · art ${artSize / 1024} KB")
                }
                updateMediaStatus { it.copy(current = summary, log = addLog(it.log, "$arrow Metadata($summary)")) }
            }
            32770 -> {
                val line = "$arrow Input(${compact(body)})"
                updateMediaStatus { it.copy(log = addLog(it.log, line)) }
            }
            else -> updateMediaStatus { it.copy(log = addLog(it.log, "$arrow Msg 0x${messageId.toString(16).uppercase(Locale.US).padStart(4, '0')} (${body.size} B)")) }
        }
    }

    private fun phoneStatusMessage(sent: Boolean, messageId: Int, body: ByteArray) {
        val arrow = if (sent) "->" else "<-"
        val f = Wire.fields(body)
        when (messageId) {
            32769 -> {
                val calls = Wire.allBytes(f, 1)
                val summary = if (calls.isEmpty()) "No calls" else calls.joinToString("; ") { call ->
                    val cf = Wire.fields(call)
                    val state = Wire.varint(cf, 1)?.toInt() ?: 0
                    val seconds = Wire.varint(cf, 2)?.toInt() ?: 0
                    val number = Wire.string(cf, 3)
                    val name = Wire.string(cf, 4)
                    buildString {
                        append(phoneStateName(state))
                        if (name.isNotBlank() || number.isNotBlank()) {
                            append(" — ").append(listOf(name, number).filter { it.isNotBlank() }.joinToString(" "))
                        }
                        if (seconds > 0) append(" (${seconds}s)")
                    }
                }
                updatePhoneStatus { it.copy(current = summary, log = addLog(it.log, "$arrow Status($summary)")) }
            }
            32770 -> {
                val input = Wire.bytes(f, 1)
                val action = input?.let { Wire.varint(Wire.fields(it), 1)?.toInt() }
                val caller = Wire.string(f, 2)
                val name = Wire.string(f, 3)
                val detail = buildString {
                    append("action=${action ?: "?"}")
                    if (action == 7) append(" (call)")
                    if (caller.isNotBlank() || name.isNotBlank()) {
                        append(", ").append(listOf(name, caller).filter { it.isNotBlank() }.joinToString(" "))
                    }
                }
                updatePhoneStatus { it.copy(log = addLog(it.log, "$arrow Input($detail)")) }
            }
            else -> updatePhoneStatus { it.copy(log = addLog(it.log, "$arrow Msg 0x${messageId.toString(16).uppercase(Locale.US).padStart(4, '0')} (${body.size} B)")) }
        }
    }

    private fun navStatusMessage(sent: Boolean, messageId: Int, body: ByteArray) {
        val arrow = if (sent) "->" else "<-"
        val f = Wire.fields(body)
        val line = when (messageId) {
            32769 -> "$arrow Start"
            32770 -> "$arrow Stop"
            32771 -> {
                val status = Wire.varint(f, 1)?.toInt() ?: 0
                "$arrow Status(${navStateName(status)})"
            }
            32772 -> {
                val road = Wire.string(f, 1)
                val side = Wire.varint(f, 2)?.toInt() ?: 0
                val event = Wire.varint(f, 3)?.toInt() ?: 0
                val number = Wire.varint(f, 5)?.toInt() ?: 0
                val angle = Wire.varint(f, 6)?.toInt() ?: 0
                "$arrow Turn(road=\"$road\", event=$event, side=$side" +
                    (if (number > 0) ", exit=$number" else "") +
                    (if (angle > 0) ", angle=$angle" else "") + ")"
            }
            32773 -> {
                val meters = Wire.varint(f, 1)?.toInt() ?: 0
                val seconds = Wire.varint(f, 2)?.toInt() ?: 0
                val unit = Wire.varint(f, 4)?.toInt() ?: 0
                "$arrow Distance(${meters} m, ${seconds} s, display unit=$unit)"
            }
            else -> "$arrow Msg 0x${messageId.toString(16).uppercase(Locale.US).padStart(4, '0')} (${body.size} B)"
        }
        updateNavStatus {
            val current = if (messageId == 32771 && sent) line.removePrefix("-> Status(").removeSuffix(")") else it.current
            it.copy(current = current, log = addLog(it.log, line))
        }
    }

    private fun bluetoothMessage(sent: Boolean, messageId: Int, body: ByteArray) {
        val arrow = if (sent) "->" else "<-"
        val f = Wire.fields(body)
        val line = when (messageId) {
            32769 -> "$arrow PairingRequest(address=${Wire.string(f, 1)}, method=${Wire.varint(f, 2)})"
            32770 -> "$arrow PairingResponse(status=${Wire.varint(f, 1)}, already_paired=${Wire.varint(f, 2) == 1L})"
            32771 -> "$arrow AuthData (${body.size} B)"
            else -> "$arrow Msg 0x${messageId.toString(16).uppercase(Locale.US).padStart(4, '0')} (${body.size} B)"
        }
        bluetoothLog(line)
    }

    private fun videoMessage(cluster: Boolean, sent: Boolean, messageId: Int, body: ByteArray) {
        if (messageId == MSG_DATA || messageId == 32772) return
        val arrow = if (sent) "->" else "<-"
        val f = Wire.fields(body)
        val line = when (messageId) {
            1 -> "$arrow CodecConfig (${body.size} B)"
            32768 -> "$arrow Setup(codec=${codecName(Wire.varint(f, 1)?.toInt() ?: 0)})"
            32769 -> "$arrow Start(session=${Wire.varint(f, 1)}, config=${Wire.varint(f, 2)})"
            32770 -> "$arrow Stop(session=${Wire.varint(f, 1)})"
            32771 -> {
                val status = Wire.varint(f, 1)?.toInt()
                val max = Wire.varint(f, 2)?.toInt()
                val indices = f.filter { it.number == 3 && it.wireType == 0 }.map { it.varint.toInt() }
                "$arrow Config(status=${if (status == 1) "WAIT" else if (status == 2) "READY" else status.toString()}, " +
                    "max_unacked=$max, configs=$indices)"
            }
            32772 -> "$arrow Ack(ack=${Wire.varint(f, 2)})"
            32775 -> "$arrow VideoFocusRequest(mode=${focusModeName(Wire.varint(f, 2)?.toInt() ?: 0)})"
            32776 -> {
                val mode = Wire.varint(f, 1)?.toInt() ?: 0
                "$arrow VideoFocusNotification(mode=${focusModeName(mode)}, unsolicited=${Wire.varint(f, 2)})"
            }
            32777 -> "$arrow UiConfig (${body.size} B)"
            32779 -> "$arrow Underflow"
            else -> "$arrow Msg 0x${messageId.toString(16).uppercase(Locale.US).padStart(4, '0')} (${body.size} B)"
        }
        updateVideo(cluster) { v ->
            val focus = if (!sent && messageId == 32776) Wire.varint(f, 1)?.toInt() ?: v.focusMode else v.focusMode
            v.copy(focusMode = focus, log = addLog(v.log, line))
        }
    }

    private fun rawLog(channel: Int, sent: Boolean, messageId: Int, body: ByteArray) {
        val now = System.currentTimeMillis()
        val msg = RawMessage(
            seq = seq.incrementAndGet(),
            atMs = now,
            sent = sent,
            messageId = messageId,
            size = body.size,
            preview = hexPreview(body),
        )
        _state.update { s ->
            if (s.wifi?.channel == channel) {
                val w = s.wifi
                s.copy(wifi = w.copy(messages = (listOf(msg) + w.messages).take(MAX_RAW), count = w.count + 1))
            } else {
                s.copy(vendors = s.vendors.map { v ->
                    if (v.channel == channel) v.copy(messages = (listOf(msg) + v.messages).take(MAX_RAW), count = v.count + 1) else v
                })
            }
        }
    }

    // --- Helpers -----------------------------------------------------------------------------

    private fun addLog(log: List<String>, line: String): List<String> = (listOf(line) + log).take(MAX_LOG)

    private fun compact(body: ByteArray): String =
        Protobuf.describe(body, indent = "").trim().replace("\n", ", ").ifBlank { "${body.size} B" }

    private fun hexPreview(body: ByteArray): String {
        if (body.isEmpty()) return ""
        val n = minOf(body.size, PREVIEW_BYTES)
        val sb = StringBuilder(n * 3 + 16)
        for (i in 0 until n) {
            if (i > 0) sb.append(' ')
            val v = body[i].toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0xF])
        }
        if (body.size > n) sb.append(" ... +").append(body.size - n).append("B")
        return sb.toString()
    }

    private fun codecName(codec: Int): String = when (codec) {
        1 -> "AUDIO_PCM"
        2 -> "AUDIO_AAC_LC"
        3 -> "VIDEO_H264_BP"
        4 -> "AUDIO_AAC_LC_ADTS"
        5 -> "VIDEO_VP9"
        6 -> "VIDEO_AV1"
        7 -> "VIDEO_H265"
        else -> "unknown($codec)"
    }

    fun focusTypeName(type: Int): String = when (type) {
        1 -> "GAIN"
        2 -> "GAIN_TRANSIENT"
        3 -> "GAIN_TRANSIENT_MAY_DUCK"
        4 -> "RELEASE"
        else -> "type $type"
    }

    fun focusStateName(state: Int): String = when (state) {
        1 -> "GAIN"
        2 -> "GAIN_TRANSIENT"
        3 -> "LOSS"
        4 -> "LOSS_TRANSIENT_CAN_DUCK"
        5 -> "LOSS_TRANSIENT"
        6 -> "GAIN_MEDIA_ONLY"
        7 -> "GAIN_TRANSIENT_GUIDANCE_ONLY"
        else -> "state $state"
    }

    fun focusModeName(mode: Int): String = when (mode) {
        1 -> "PROJECTED"
        2 -> "NATIVE"
        3 -> "NATIVE_TRANSIENT"
        4 -> "PROJECTED_NO_INPUT"
        else -> "mode $mode"
    }

    private fun mediaStateName(state: Int): String = when (state) {
        1 -> "stopped"
        2 -> "playing"
        3 -> "paused"
        else -> "state $state"
    }

    private fun phoneStateName(state: Int): String = when (state) {
        1 -> "in call"
        4 -> "ringing"
        6 -> "in call, muted"
        else -> "state $state"
    }

    private fun navStateName(state: Int): String = when (state) {
        1 -> "navigating"
        2 -> "not navigating"
        3 -> "rerouting"
        else -> "state $state"
    }

    private fun gearName(gear: Int): String = when (gear) {
        0 -> "unknown"
        1 -> "drive"
        2 -> "reverse"
        3 -> "park"
        4 -> "neutral"
        else -> "gear $gear"
    }

    private fun drivingStatusName(status: Int): String = when (status) {
        0 -> "unknown"
        1 -> "parked"
        2 -> "idle"
        3 -> "driving"
        else -> "status $status"
    }

    private fun decodeSensorValue(typeId: Int, bytes: ByteArray, raw: String): String {
        val f = Wire.fields(bytes)
        return when (typeId) {
            1 -> {
                val lat = Wire.varint(f, 2)?.toInt()
                val lon = Wire.varint(f, 3)?.toInt()
                if (lat != null && lon != null) {
                    String.format(Locale.US, "%.5f, %.5f", lat / 1e7, lon / 1e7)
                } else raw
            }
            2 -> Wire.varint(f, 1)?.let { String.format(Locale.US, "%.1f°", it.toInt() / 1e6f) } ?: raw
            3 -> Wire.varint(f, 1)?.let {
                val mps = it.toInt() / 1e3f
                String.format(Locale.US, "%.1f m/s (%.0f km/h)", mps, mps * 3.6f)
            } ?: raw
            5 -> Wire.varint(f, 1)?.let { String.format(Locale.US, "%.1f km", it.toInt() / 10f) } ?: raw
            6 -> {
                val level = Wire.varint(f, 1)?.toInt()
                val range = Wire.varint(f, 2)?.toInt()
                val low = Wire.varint(f, 3)?.let { it != 0L }
                if (level == null && range == null && low == null) raw
                else buildString {
                    if (level != null) append("$level%")
                    if (range != null) {
                        if (isNotEmpty()) append(" · ")
                        append("$range km")
                    }
                    if (low == true) {
                        if (isNotEmpty()) append(" · ")
                        append("low fuel")
                    }
                }
            }
            7 -> Wire.varint(f, 1)?.let { if (it != 0L) "engaged" else "released" } ?: raw
            8 -> Wire.varint(f, 1)?.let { gearName(it.toInt()) } ?: raw
            10 -> Wire.varint(f, 1)?.let { if (it != 0L) "Night" else "Day" } ?: raw
            13 -> Wire.varint(f, 1)?.let { drivingStatusName(it.toInt()) } ?: raw
            else -> raw
        }
    }
}

/** Reads a UTF-8 string field from parsed protobuf fields. */
internal fun Wire.string(fields: List<Wire.Field>, number: Int): String =
    bytes(fields, number)?.toString(Charsets.UTF_8).orEmpty()
