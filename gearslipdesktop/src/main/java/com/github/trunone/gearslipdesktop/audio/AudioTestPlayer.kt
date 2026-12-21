package com.github.trunone.gearslipdesktop.audio

import com.github.trunone.gearslipdesktop.CarApi
import com.github.trunone.gearslipdesktop.CarApiTest
import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.Protobuf
import com.github.trunone.gearslipdesktop.ServiceDiscovery
import com.github.trunone.gearslipdesktop.Wire
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Plays a generated test tone on one of the head unit's audio sinks while total Test mode is on.
 * It speaks the same audio-sink protocol as [AudioLink] (Setup, Config, Start, timestamped PCM
 * Data frames, Stop) so it can drive sinks GearslipDesktop normally never opens, such as System
 * audio and Call audio. For Media and Guidance audio the real [AudioLink] is paused first and the
 * player is seeded with its Config, so the channel is already set up.
 */
class AudioTestPlayer(
    private val api: CarApi,
    private val service: ServiceDiscovery.AudioService,
    private val sendOnChannel: (messageId: Int, body: ByteArray) -> Unit,
    private val sendControl: (messageId: Int, body: ByteArray) -> Unit,
) {
    private val log = GearslipLog.tagged("audio-test")

    val channelId: Int get() = service.serviceId
    private val config = service.configs.firstOrNull()
    private val codecType = service.codecType
    private val sampleRate = config?.sampleRate ?: 0
    private val bits = config?.bits ?: 0
    private val channels = config?.channels ?: 0
    private val playable = codecType == ServiceDiscovery.CODEC_PCM && bits == 16 && sampleRate > 0 && channels in 1..2

    @Volatile private var enabled = false
    @Volatile private var ready = false
    @Volatile private var configIndex = 0
    @Volatile private var maxUnacked = 4
    @Volatile private var heldByLink = false
    @Volatile private var focusPending = false
    @Volatile private var lastFocusAt = 0L

    val awaitingFocus: Boolean get() = focusPending
    val focusRequestedAt: Long get() = lastFocusAt
    val isReady: Boolean get() = ready
    val activeConfigIndex: Int get() = configIndex
    val activeMaxUnacked: Int get() = maxUnacked

    private val lock = Object()
    private val toneLock = Any()
    @Volatile private var inFlight = 0
    @Volatile private var acks = 0
    @Volatile private var acksSeen = 0
    @Volatile private var underflows = 0
    @Volatile private var windowDisabled = false
    @Volatile private var generation = 0
    private var toneThread: Thread? = null

    /** Enters test mode on this sink. [alreadyReady] when the normal link already finished Setup/Config. */
    fun enable(alreadyReady: Boolean, configIndex: Int, maxUnacked: Int, focusHeld: Boolean) {
        enabled = true
        ready = alreadyReady
        this.configIndex = configIndex
        this.maxUnacked = maxOf(1, maxUnacked)
        heldByLink = focusHeld
        CarApiTest.updateAudio(api) {
            it.copy(
                ready = alreadyReady,
                started = false,
                focus = if (focusHeld) "GAIN" else null,
                tonePlaying = false,
                chunks = 0,
                bytes = 0,
                acks = 0,
                underflows = 0,
                toneElapsedMs = 0,
                toneDurationMs = 0,
            )
        }
    }

    fun disable() {
        enabled = false
        stopTone()
        ready = false
        heldByLink = false
        CarApiTest.updateAudio(api) {
            it.copy(ready = false, started = false, focus = null, tonePlaying = false)
        }
    }

    fun onMessage(messageId: Int, body: ByteArray) {
        if (!enabled) return
        when (messageId) {
            MSG_CHANNEL_OPEN_RESPONSE -> {
                val status = Protobuf.readInt32Field(body, 1) ?: 0
                if (status == 0) {
                    sendOnChannel(MSG_SETUP, Protobuf.varintField(1, codecType.toLong()))
                }
            }
            MSG_CONFIG -> {
                val fields = Wire.fields(body)
                val max = Wire.varint(fields, 2)?.toInt()
                if (max != null) maxUnacked = maxOf(1, max)
                val offered = fields.filter { it.number == 3 && it.wireType == 0 }.map { it.varint.toInt() }
                configIndex = offered.firstOrNull() ?: 0
                ready = true
                CarApiTest.updateAudio(api) { it.copy(ready = true) }
            }
            MSG_ACK -> {
                val fields = Wire.fields(body)
                val acked = (Wire.varint(fields, 2)?.toInt() ?: 1).coerceAtLeast(1)
                synchronized(lock) {
                    inFlight = maxOf(0, inFlight - acked)
                    acks += acked
                    acksSeen += acked
                    lock.notifyAll()
                }
                CarApiTest.updateAudio(api) { it.copy(acks = acks) }
            }
            MSG_UNDERFLOW -> {
                underflows++
                CarApiTest.updateAudio(api) { it.copy(underflows = underflows) }
            }
            else -> Unit
        }
    }

    fun onFocusResponse(state: Int) {
        focusPending = false
        CarApiTest.audioFocusResponse(api, state)
        if (state == FOCUS_LOSS || state == FOCUS_LOSS_TRANSIENT || state == FOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            stopTone()
        }
    }

    /** Starts a 2 second 440 Hz tone on [mask] (1 = left, 2 = right, 3 = both; mono ignores it). */
    fun play(mask: Int): Boolean {
        if (!enabled || !ready || !playable) return false
        synchronized(toneLock) {
            stopToneLocked()
            val previous = toneThread
            if (previous != null) runCatching { previous.join(600) }
            synchronized(lock) {
                inFlight = 0
                acks = 0
                acksSeen = 0
                underflows = 0
                windowDisabled = false
            }
            val myGen = synchronized(lock) {
                generation += 1
                generation
            }
            val totalFrames = sampleRate * TONE_SECONDS
            val chunkFrames = maxOf(1, sampleRate / CHUNKS_PER_SECOND)
            val totalChunks = (totalFrames + chunkFrames - 1) / chunkFrames
            val label = when {
                channels == 1 -> "mono"
                mask == 1 -> "left"
                mask == 2 -> "right"
                else -> "both"
            }
            CarApiTest.updateAudio(api) {
                it.copy(
                    tonePlaying = true,
                    toneMask = mask,
                    toneFrequency = TONE_HZ,
                    toneElapsedMs = 0,
                    toneDurationMs = TONE_SECONDS * 1000L,
                    chunks = 0,
                    bytes = 0,
                    acks = 0,
                    underflows = 0,
                )
            }
            CarApiTest.audioLog(api, "Playing $label tone (${TONE_HZ} Hz, ${TONE_SECONDS}s)")
            val thread = Thread({ runTone(myGen, mask, totalFrames, chunkFrames, totalChunks) }, "gearslip-audio-test")
            thread.isDaemon = true
            toneThread = thread
            thread.start()
            return true
        }
    }

    fun stopTone() {
        synchronized(toneLock) { stopToneLocked() }
    }

    private fun stopToneLocked() {
        val thread = toneThread
        synchronized(lock) {
            generation += 1
            lock.notifyAll()
        }
        if (thread != null) {
            thread.interrupt()
        } else if (CarApiTest.state.value.audio[api]?.tonePlaying == true) {
            CarApiTest.updateAudio(api) { it.copy(tonePlaying = false, started = false) }
        }
    }

    private fun cancelled(myGen: Int): Boolean = myGen != generation

    private fun runTone(myGen: Int, mask: Int, totalFrames: Int, chunkFrames: Int, totalChunks: Int) {
        val startedAt = System.nanoTime()
        var startedSent = false
        var focusByMe = false
        try {
            if (!heldByLink) {
                val focusType = if (api == CarApi.GUIDANCE_AUDIO) FOCUS_GAIN_TRANSIENT_MAY_DUCK else FOCUS_GAIN
                focusPending = true
                lastFocusAt = System.currentTimeMillis()
                sendControl(MSG_FOCUS_REQUEST, Protobuf.varintField(1, focusType.toLong()))
                focusByMe = true
                CarApiTest.audioFocusRequest(api, focusType)
            }
            if (cancelled(myGen)) return
            sendOnChannel(
                MSG_START,
                Protobuf.varintField(1, TEST_SESSION_ID.toLong()) + Protobuf.varintField(2, configIndex.toLong()),
            )
            startedSent = true
            CarApiTest.updateAudio(api) { it.copy(started = true) }
            val bytesPerFrame = channels * 2
            for (i in 0 until totalChunks) {
                if (cancelled(myGen)) break
                val dueNs = startedAt + i.toLong() * chunkFrames * 1_000_000_000L / sampleRate
                sleepUntil(dueNs, myGen)
                if (cancelled(myGen)) break
                acquireWindow(myGen)
                if (cancelled(myGen)) break
                val frameStart = i * chunkFrames
                val frames = minOf(chunkFrames, totalFrames - frameStart)
                val pcm = tonePcm(frameStart, frames, sampleRate, channels, mask)
                val timestamp = ByteArray(8)
                val micros = System.nanoTime() / 1_000
                for (b in 0 until 8) timestamp[b] = ((micros shr ((7 - b) * 8)) and 0xFF).toByte()
                synchronized(lock) { inFlight++ }
                sendOnChannel(MSG_DATA, timestamp + pcm)
                val elapsed = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtMost(TONE_SECONDS * 1000L)
                CarApiTest.updateAudio(api) {
                    it.copy(
                        chunks = i + 1,
                        bytes = (i + 1).toLong() * chunkFrames * bytesPerFrame,
                        acks = acks,
                        underflows = underflows,
                        toneElapsedMs = elapsed,
                    )
                }
            }
        } catch (_: InterruptedException) {
            // Stopped by the driver or by leaving Test mode.
        } catch (e: Exception) {
            log.w("tone failed: ${e.message}")
            CarApiTest.audioLog(api, "Tone failed: ${e.message}")
        } finally {
            if (startedSent) {
                runCatching {
                    sendOnChannel(MSG_STOP, Protobuf.varintField(1, TEST_SESSION_ID.toLong()))
                    if (focusByMe) {
                        lastFocusAt = System.currentTimeMillis()
                        sendControl(MSG_FOCUS_REQUEST, Protobuf.varintField(1, FOCUS_RELEASE.toLong()))
                        CarApiTest.audioFocusRequest(api, FOCUS_RELEASE)
                    }
                }
            }
            focusPending = false
            synchronized(lock) {
                inFlight = 0
                lock.notifyAll()
            }
            val stopped = cancelled(myGen)
            val current = Thread.currentThread()
            synchronized(toneLock) {
                if (toneThread === current) toneThread = null
            }
            CarApiTest.updateAudio(api) {
                it.copy(
                    tonePlaying = false,
                    started = false,
                    toneElapsedMs = if (stopped) it.toneElapsedMs else it.toneDurationMs,
                )
            }
            CarApiTest.audioLog(api, if (stopped) "Tone stopped" else "Tone finished")
        }
    }

    private fun acquireWindow(myGen: Int) {
        synchronized(lock) {
            var waited = 0L
            while (inFlight >= maxUnacked && !windowDisabled && !cancelled(myGen)) {
                val t0 = System.currentTimeMillis()
                lock.wait(200)
                waited += System.currentTimeMillis() - t0
                if (waited >= WINDOW_STALL_MS) {
                    if (acksSeen == 0) {
                        // A car that never acks (several do) must not make a 2 s tone crawl.
                        windowDisabled = true
                    } else {
                        inFlight = 0
                        waited = 0
                    }
                }
            }
        }
    }

    private fun sleepUntil(dueNs: Long, myGen: Int) {
        while (true) {
            if (cancelled(myGen)) return
            val remaining = dueNs - System.nanoTime()
            if (remaining <= 0) return
            val ms = remaining / 1_000_000L
            val ns = (remaining % 1_000_000L).toInt()
            if (ms > 0) Thread.sleep(ms, ns) else Thread.sleep(0, ns)
        }
    }

    companion object {
        private const val TONE_HZ = 440
        private const val TONE_SECONDS = 2
        private const val CHUNKS_PER_SECOND = 50
        private const val AMPLITUDE = 0.35

        /**
         * PCM frames [startFrame] until [startFrame] + [frames] of a sine test tone. [mask] picks
         * the speaker channels of a stereo sink: 1 left, 2 right, 3 both. Mono ignores it.
         */
        internal fun tonePcm(
            startFrame: Int,
            frames: Int,
            sampleRate: Int,
            channels: Int,
            mask: Int,
            frequency: Int = TONE_HZ,
            amplitude: Double = AMPLITUDE,
        ): ByteArray {
            val pcm = ByteArray(frames * channels * 2)
            var offset = 0
            for (f in 0 until frames) {
                val t = (startFrame + f).toDouble() / sampleRate
                val sample = (sin(2.0 * PI * frequency * t) * amplitude * Short.MAX_VALUE).roundToInt().toShort()
                val lo = (sample.toInt() and 0xFF).toByte()
                val hi = ((sample.toInt() shr 8) and 0xFF).toByte()
                if (channels == 1) {
                    pcm[offset++] = lo
                    pcm[offset++] = hi
                } else {
                    val left = mask == 1 || mask == 3
                    val right = mask == 2 || mask == 3
                    pcm[offset++] = if (left) lo else 0
                    pcm[offset++] = if (left) hi else 0
                    pcm[offset++] = if (right) lo else 0
                    pcm[offset++] = if (right) hi else 0
                }
            }
            return pcm
        }
        private const val TEST_SESSION_ID = 7
        private const val WINDOW_STALL_MS = 600L
        private const val MSG_CHANNEL_OPEN_RESPONSE = 8
        private const val MSG_DATA = 0
        private const val MSG_FOCUS_REQUEST = 18
        private const val MSG_SETUP = 32768
        private const val MSG_START = 32769
        private const val MSG_STOP = 32770
        private const val MSG_CONFIG = 32771
        private const val MSG_ACK = 32772
        private const val MSG_UNDERFLOW = 32779
        private const val FOCUS_GAIN = 1
        private const val FOCUS_GAIN_TRANSIENT_MAY_DUCK = 3
        private const val FOCUS_RELEASE = 4
        private const val FOCUS_LOSS = 3
        private const val FOCUS_LOSS_TRANSIENT = 4
        private const val FOCUS_LOSS_TRANSIENT_CAN_DUCK = 5
    }
}
