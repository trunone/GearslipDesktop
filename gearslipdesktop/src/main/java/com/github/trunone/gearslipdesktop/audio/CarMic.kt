package com.github.trunone.gearslipdesktop.audio

import com.github.trunone.gearslipdesktop.CarApiTest
import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.Protobuf
import com.github.trunone.gearslipdesktop.ServiceDiscovery
import com.github.trunone.gearslipdesktop.Wire
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The car's own microphone, which most head units offer over the same link as the screen:
 *
 *   -> CHANNEL_OPEN_REQUEST          <- CHANNEL_OPEN_RESPONSE
 *   -> Setup { config_index }        <- Config
 *   -> VoiceSessionNotification { START }   (control channel)
 *   -> MicrophoneRequest { open }    <- MicrophoneResponse { status, session_id }
 *   <- Data { 8-byte timestamp, PCM }...   -> Ack { session_id, ack }
 *   -> MicrophoneRequest { open = false }
 *   -> VoiceSessionNotification { END }
 *
 * The channel opens with the session, but the car only records between [start] and [stop], and
 * only inside a voice session: the 2024 VW answered a bare MicrophoneRequest with status -7.
 * Speech wants 16 kHz mono; a car that records at a multiple of that is averaged down to it, and
 * one that doesn't isn't used, so voice falls back to the phone's microphone.
 *
 * In total Test mode the normal voice path is blocked and [startTestRecording]/[stopTestRecording]
 * let the car microphone page drive the channel and show its level and waveform.
 */
class CarMic(
    private val service: ServiceDiscovery.AudioService,
    private val sendOnChannel: (messageId: Int, body: ByteArray) -> Unit,
    private val voiceSession: (start: Boolean) -> Unit,
) {
    val channelId get() = service.serviceId

    private val config = service.configs.first()
    private val step = config.sampleRate / RATE
    private val usable = service.codecType == ServiceDiscovery.CODEC_PCM && config.bits == 16 &&
        config.sampleRate % RATE == 0 && step >= 1 && config.channels in 1..2

    @Volatile private var ready = false
    @Volatile private var listening = false
    @Volatile private var session = 0
    private var packets = 0
    private val chunks = LinkedBlockingQueue<ShortArray>()

    // Test mode state.
    @Volatile private var testMode = false
    @Volatile private var testRecording = false
    private var testPackets = 0
    private var testBytes = 0L
    private var testStartedAt = 0L
    private var lastUiAt = 0L
    private val waveform = ArrayDeque<Float>()

    fun setTestMode(on: Boolean) {
        testMode = on
        if (on) {
            if (listening) stop()
            CarApiTest.updateMic { it.copy(ready = ready, recording = false, level = 0f, waveform = emptyList()) }
        } else {
            if (testRecording) stopTestRecording()
            CarApiTest.updateMic { it.copy(recording = false, level = 0f, peak = 0f, waveform = emptyList()) }
        }
    }

    fun onMessage(messageId: Int, body: ByteArray) {
        when (messageId) {
            MSG_CHANNEL_OPEN_RESPONSE -> {
                val status = Protobuf.readInt32Field(body, 1) ?: 0
                GearslipLog.i("mic: <- ChannelOpenResponse: status=$status")
                CarApiTest.updateMic { it.copy(open = status == 0, ready = status == 0) }
                if (status != 0) return
                // Setup { type = the codec }, as for audio: 0 got UNEXPECTED_MESSAGE from the VW.
                sendOnChannel(MSG_SETUP, Protobuf.varintField(1, service.codecType.toLong()))
                ready = status == 0
                if (!usable) {
                    GearslipLog.w(
                        "mic: the car records ${service.codecName} ${config.sampleRate}Hz/${config.bits}bit/x${config.channels}, " +
                            "which speech can't use - voice stays on the phone's microphone",
                    )
                }
            }

            MSG_CONFIG -> {
                val status = Wire.varint(Wire.fields(body), 1)
                GearslipLog.i("mic: <- Config status=$status")
                CarApiTest.micLog("<- Config status=$status")
            }

            MSG_MIC_RESPONSE -> {
                val fields = Wire.fields(body)
                session = Wire.varint(fields, 2)?.toInt() ?: 0
                val status = Wire.varint(fields, 1)?.toInt()
                GearslipLog.i("mic: <- MicrophoneResponse status=$status session=$session")
                CarApiTest.micLog("<- MicrophoneResponse status=$status session=$session")
                CarApiTest.updateMic { it.copy(session = session) }
            }

            MSG_DATA -> {
                sendOnChannel(MSG_ACK, Protobuf.varintField(1, session.toLong()) + Protobuf.varintField(2, 1L))
                if (testMode && testRecording) {
                    onTestData(body)
                    return
                }
                if (!listening || body.size <= TIMESTAMP_BYTES) return
                if (packets++ == 0) {
                    GearslipLog.i("mic: first audio from the car (${body.size - TIMESTAMP_BYTES} bytes)")
                    CarApiTest.micLog("<- first audio packet (${body.size - TIMESTAMP_BYTES} B)")
                }
                chunks.offer(toSpeechRate(body))
            }

            else -> GearslipLog.i("mic: <- unhandled message id=$messageId (${body.size} bytes)")
        }
    }

    private fun onTestData(body: ByteArray) {
        if (body.size <= TIMESTAMP_BYTES) return
        val channels = config.channels.coerceAtLeast(1)
        val frames = (body.size - TIMESTAMP_BYTES) / (2 * channels)
        if (frames <= 0) return
        var sum = 0.0
        var peak = 0f
        val count = frames * channels
        for (i in 0 until count) {
            val o = TIMESTAMP_BYTES + i * 2
            if (o + 1 >= body.size) break
            val s = ((body[o].toInt() and 0xFF) or (body[o + 1].toInt() shl 8)).toShort().toInt()
            val v = s / 32768f
            sum += v.toDouble() * v
            if (abs(v) > peak) peak = abs(v)
        }
        val rms = sqrt(sum / count).toFloat()
        testPackets++
        testBytes += (body.size - TIMESTAMP_BYTES).toLong()
        waveform.addLast(peak.coerceIn(0f, 1f))
        while (waveform.size > WAVEFORM_BARS) waveform.removeFirst()
        if (testPackets == 1) CarApiTest.micLog("<- first audio packet (${body.size - TIMESTAMP_BYTES} B)")
        val now = System.currentTimeMillis()
        if (testPackets == 1 || now - lastUiAt >= UI_INTERVAL_MS) {
            lastUiAt = now
            val pkts = testPackets
            val bytes = testBytes
            val level = rms
            val bars = waveform.toList()
            val started = testStartedAt
            CarApiTest.updateMic {
                it.copy(packets = pkts, bytes = bytes, level = level, peak = peak, waveform = bars, startedAtMs = started, session = session)
            }
        }
    }

    /** Little-endian PCM after the timestamp, mixed to mono and averaged down to [RATE]. */
    private fun toSpeechRate(body: ByteArray): ShortArray {
        val frameBytes = 2 * config.channels
        val frames = (body.size - TIMESTAMP_BYTES) / frameBytes
        val out = ShortArray(frames / step)
        for (i in out.indices) {
            var sum = 0
            for (s in 0 until step) {
                val at = TIMESTAMP_BYTES + (i * step + s) * frameBytes
                for (c in 0 until config.channels) {
                    val o = at + 2 * c
                    sum += (body[o].toInt() and 0xFF) or (body[o + 1].toInt() shl 8)
                }
            }
            out[i] = (sum / (step * config.channels)).toShort()
        }
        return out
    }

    /** Asks the car to start recording. False when it can't, so the phone's microphone is used. */
    fun start(): Boolean {
        if (!ready || !usable || testMode) return false
        chunks.clear()
        packets = 0
        listening = true
        voiceSession(true)
        sendOnChannel(MSG_MIC_REQUEST, Protobuf.varintField(1, 1L) + Protobuf.varintField(4, 1L))
        GearslipLog.i("mic: -> MicrophoneRequest(open)")
        CarApiTest.micLog("-> MicrophoneRequest(open)")
        return true
    }

    /** The next piece of audio, or null if the car sent nothing for [timeoutMs]. */
    fun read(timeoutMs: Long): ShortArray? = chunks.poll(timeoutMs, TimeUnit.MILLISECONDS)

    fun stop() {
        if (!listening) return
        listening = false
        sendOnChannel(MSG_MIC_REQUEST, Protobuf.varintField(1, 0L))
        voiceSession(false)
        GearslipLog.i("mic: -> MicrophoneRequest(close) after $packets packets, voice session ended")
        CarApiTest.micLog("-> MicrophoneRequest(close) after $packets packets, voice session ended")
    }

    // --- Test mode -------------------------------------------------------------------------

    fun startTestRecording(): Boolean {
        if (!ready || !testMode) return false
        testRecording = true
        testPackets = 0
        testBytes = 0L
        testStartedAt = System.currentTimeMillis()
        lastUiAt = 0L
        waveform.clear()
        CarApiTest.updateMic {
            it.copy(
                recording = true,
                packets = 0,
                bytes = 0,
                startedAtMs = testStartedAt,
                level = 0f,
                peak = 0f,
                waveform = emptyList(),
                session = 0,
            )
        }
        voiceSession(true)
        sendOnChannel(MSG_MIC_REQUEST, Protobuf.varintField(1, 1L) + Protobuf.varintField(4, 1L))
        GearslipLog.i("mic: -> MicrophoneRequest(open) (test)")
        CarApiTest.micLog("-> MicrophoneRequest(open)")
        return true
    }

    fun stopTestRecording() {
        if (!testRecording) return
        testRecording = false
        sendOnChannel(MSG_MIC_REQUEST, Protobuf.varintField(1, 0L))
        voiceSession(false)
        val pkts = testPackets
        val bytes = testBytes
        GearslipLog.i("mic: -> MicrophoneRequest(close) after $pkts packets, voice session ended (test)")
        CarApiTest.micLog("-> MicrophoneRequest(close) after $pkts packets, voice session ended")
        CarApiTest.updateMic {
            it.copy(
                recording = false,
                packets = pkts,
                bytes = bytes,
                level = 0f,
                peak = 0f,
                startedAtMs = testStartedAt,
            )
        }
    }

    companion object {
        /** The connected car's microphone, or null with no car or one that has none. */
        @Volatile var current: CarMic? = null

        const val RATE = 16_000
        private const val TIMESTAMP_BYTES = 8
        private const val WAVEFORM_BARS = 48
        private const val UI_INTERVAL_MS = 60L
        private const val MSG_CHANNEL_OPEN_RESPONSE = 8
        private const val MSG_DATA = 0
        private const val MSG_SETUP = 32768
        private const val MSG_CONFIG = 32771
        private const val MSG_ACK = 32772
        private const val MSG_MIC_REQUEST = 32773
        private const val MSG_MIC_RESPONSE = 32774
    }
}
