package com.github.trunone.gearslipdesktop.audio

import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.car.CarMode
import com.github.trunone.gearslipdesktop.car.CarSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Desktop mode's phone sound: recorded through Shizuku by [ShellAudio] and written to the car's
 * media channel via [AudioLink]. No consent dialog or playback capture is used; Dashboard and
 * Test mode do not capture phone sound.
 */
object CarAudio {

    /** What the head unit's media sink accepts, and how to hand it audio. */
    interface Link {
        val sampleRate: Int
        val channels: Int
        fun start()
        fun stop()
        fun write(pcm: ByteArray, size: Int)
    }

    enum class Capture { OFF, ASKING, ON, DENIED }

    private val _capture = MutableStateFlow(Capture.OFF)
    val capture: StateFlow<Capture> = _capture.asStateFlow()

    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    @Volatile private var wanted = false
    @Volatile private var link: Link? = null
    @Volatile private var shizukuRetries = 0

    /** Rate and channel count the capture should use: the car's, or a sensible default. */
    val sampleRate get() = link?.sampleRate ?: 48_000
    val channels get() = link?.channels ?: 2

    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    private val releaseWhenGone = Runnable {
        if (link != null || _capture.value == Capture.OFF) return@Runnable
        GearslipLog.i("audio: no car for ${CAR_GONE_MS / 1000}s - stopping Shizuku capture")
        release()
    }

    fun attach(link: Link) {
        main.removeCallbacks(releaseWhenGone)
        this.link = link
        GearslipLog.i("audio: the car offered a sink at ${link.sampleRate}Hz x${link.channels}")
        when {
            _capture.value == Capture.ON -> link.start()
            wanted -> ask()
        }
    }

    fun detach(link: Link) {
        if (this.link !== link) return
        this.link = null
        main.removeCallbacks(releaseWhenGone)
        main.postDelayed(releaseWhenGone, CAR_GONE_MS)
    }

    private const val CAR_GONE_MS = 30_000L

    /** Set by the activity: what [ShellAudio] needs to start. */
    var appContext: android.content.Context? = null

    /** Desktop mode wants phone sound in the car. */
    fun request() {
        wanted = true
        if (_capture.value == Capture.ON || _capture.value == Capture.ASKING) return
        if (link == null) {
            GearslipLog.i("audio: waiting for the car to offer an audio sink")
            return
        }
        ask()
    }

    private fun ask() {
        val context = appContext ?: return
        if (ShellAudio.available(context)) {
            _capture.value = Capture.ASKING
            ShellAudio.start(context, onFailed = ::onShizukuAudioFailed)
        } else {
            // Desktop mode is Shizuku-only: wait until Shizuku is running and allowed.
            GearslipLog.i("audio: desktop mode waits for Shizuku to record the phone's sound")
        }
    }

    /** ShellAudio couldn't start: Desktop mode stays on Shizuku only and retries while wanted. */
    private fun onShizukuAudioFailed() {
        GearslipLog.w("audio: Shizuku couldn't record the phone's sound - desktop mode stays on Shizuku audio only")
        if (_capture.value == Capture.ASKING) _capture.value = Capture.OFF
        if (wanted && link != null && appContext != null && shizukuRetries < SHIZUKU_RETRY_LIMIT) {
            shizukuRetries++
            main.postDelayed({
                if (CarSettings.carMode.value == CarMode.DESKTOP && wanted && link != null && _capture.value != Capture.ON) {
                    onShizukuReady()
                }
            }, SHIZUKU_RETRY_MS)
        }
    }

    /** Shizuku became ready while desktop mode is on: start capture without reconnecting. */
    fun onShizukuReady() {
        if (CarSettings.carMode.value != CarMode.DESKTOP) return
        wanted = true
        val context = appContext ?: return
        if (link == null) {
            GearslipLog.i("audio: desktop mode has no media sink yet - will start when the car offers one")
            return
        }
        if (_capture.value == Capture.ON) return
        if (!ShellAudio.available(context)) return
        _capture.value = Capture.ASKING
        GearslipLog.i("audio: desktop mode starts Shizuku audio after recovery")
        ShellAudio.start(context, onFailed = ::onShizukuAudioFailed)
    }

    /** Mode switches change whether Desktop mode wants Shizuku audio. */
    fun onDesktopModeChanged() {
        if (appContext == null) return
        main.post {
            release()
            if (CarSettings.carMode.value == CarMode.DESKTOP) request()
        }
    }

    /** The car went away. Everything is torn down; the next connection starts again. */
    fun release() {
        main.removeCallbacks(releaseWhenGone)
        wanted = false
        shizukuRetries = 0
        ShellAudio.stop()
        _capture.value = Capture.OFF
    }

    /** The car has gone for good: stop the capture now rather than after [CAR_GONE_MS]. */
    fun carLeft(why: String) {
        if (!wanted && _capture.value == Capture.OFF) return
        GearslipLog.i("audio: $why - stopping the capture now")
        main.post { release() }
    }

    internal fun captureStarted() {
        _capture.value = Capture.ON
        shizukuRetries = 0
        quietSince = android.os.SystemClock.elapsedRealtime()
        link?.start()
    }

    internal fun captureStopped() {
        link?.stop()
        _level.value = 0f
        if (_capture.value == Capture.ON) _capture.value = Capture.OFF
    }

    internal fun deliver(pcm: ByteArray, size: Int, peak: Float, sound: Boolean) {
        _level.value = peak
        (link as? AudioLink)?.let { stream ->
            val now = android.os.SystemClock.elapsedRealtime()
            if (sound) {
                val quietMs = now - quietSince
                quietSince = now
                stream.soundArrived(quietMs, true)
            } else if (now - quietSince >= SILENCE_STOP_MS) {
                stream.pauseForSilence()
            }
        }
        link?.write(pcm, size)
    }

    @Volatile private var quietSince = android.os.SystemClock.elapsedRealtime()

    /** Digital silence this long stops the stream. Short gaps between songs keep it running. */
    private const val SILENCE_STOP_MS = 5_000L

    private const val SHIZUKU_RETRY_LIMIT = 3
    private const val SHIZUKU_RETRY_MS = 2_000L
}
