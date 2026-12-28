package com.github.trunone.gearslipdesktop.audio

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.car.CarSettings
import com.github.trunone.gearslipdesktop.shizuku.ShellBridge
import com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup
import kotlin.math.abs

/**
 * Desktop mode's phone sound, recorded through Shizuku as adb records it. The shell captures the
 * phone's whole output: there's no consent dialog, apps that refuse playback capture (Spotify)
 * are heard anyway, and the phone goes quiet by itself while it runs. Only with Shizuku running
 * and allowed; anything that goes wrong is logged and retried while Desktop mode is connected.
 */
internal object ShellAudio {

    private val log = GearslipLog.tagged("audio")
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var reading = false
    @Volatile private var acquired = false

    /** The driver wants it (or desktop mode requires it) and Shizuku can do it now. */
    fun available(context: Context): Boolean {
        if (!CarSettings.audioThroughShizuku()) return false
        ShizukuSetup.init(context)
        ShizukuSetup.refresh()
        return ShizukuSetup.state.value == ShizukuSetup.State.READY
    }

    /** Starts recording; [onFailed] runs on the main thread if the shell can't. */
    @Synchronized
    fun start(context: Context, onFailed: () -> Unit) {
        if (reading) return
        reading = true
        acquired = true
        ShellBridge.acquire(context)
        val rate = CarAudio.sampleRate
        val channels = CarAudio.channels
        ShellBridge.call { shell ->
            val started = runCatching { shell.startAudio(rate, channels) }
            val pipe = started.getOrNull()
            if (pipe == null || !reading) {
                pipe?.close()
                if (reading) {
                    // A Pixel 8 Pro on Android 17 failed here every drive, and the log never said why.
                    val why = started.exceptionOrNull()?.toString()
                        ?: runCatching { shell.audioError() }.getOrElse { "can't ask the shell: $it" }
                        ?: "no reason given"
                    log.w("Shizuku couldn't record the phone's sound ($why)")
                    stop()
                    main.post(onFailed)
                }
                return@call
            }
            pump(pipe, rate, channels, context)
        }
    }

    private fun pump(pipe: ParcelFileDescriptor, rate: Int, channels: Int, context: Context) {
        // Start the car's media stream before guidance capture starts, so a map prompt arriving
        // right after auto-recovery cannot race the media focus request.
        CarAudio.captureStarted()
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val buffer = ByteArray(CHUNK_BYTES)
            var peak = 0
            var loggedAt = System.currentTimeMillis()
            try {
                ParcelFileDescriptor.AutoCloseInputStream(pipe).use { input ->
                    log.i("recording the phone's sound through Shizuku at ${rate}Hz x$channels")
                    // REMOTE_SUBMIX is recorded after the phone's volume, so a quiet phone made
                    // the car's sound nearly inaudible. Hold the media stream at max for the drive.
                    raiseMediaVolume(context)
                    while (reading) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (n == 0) continue
                        var i = 0
                        var chunkPeak = 0
                        while (i + 1 < n) {
                            val sample = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
                            chunkPeak = maxOf(chunkPeak, abs(sample.toShort().toInt()))
                            i += 2
                        }
                        peak = maxOf(peak, chunkPeak)
                        CarAudio.deliver(buffer, n, peak / 32768f, sound = chunkPeak > 0)
                        val now = System.currentTimeMillis()
                        if (now - loggedAt >= LEVEL_LOG_MS) {
                            log.i("peak %.3f".format(peak / 32768f))
                            loggedAt = now
                            peak = 0
                        }
                    }
                }
            } catch (t: Throwable) {
                log.e("the Shizuku recording ended", t)
            } finally {
                CarAudio.captureStopped()
                restoreMediaVolume(context)
                if (reading) {
                    log.w("the Shizuku recording stopped by itself")
                    stop()
                }
            }
        }, "gearslip-shell-audio").apply { isDaemon = true; start() }
    }

    /** The phone's media volume before capture raised it, or -1 when it didn't. Guarded by [volumeLock]. */
    private val volumeLock = Any()
    private var savedMediaVolume = -1

    private fun raiseMediaVolume(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (max > 0 && now in 0 until max) {
                synchronized(volumeLock) { if (savedMediaVolume < 0) savedMediaVolume = now }
                var guard = 0
                while (audio.getStreamVolume(AudioManager.STREAM_MUSIC) < max && guard++ <= max) {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                }
                log.i("raised the phone's media volume from $now to ${audio.getStreamVolume(AudioManager.STREAM_MUSIC)} of $max for the drive")
            }
        }.onFailure { log.w("couldn't raise the phone's media volume for the drive: ${it.message}") }
    }

    private fun restoreMediaVolume(context: Context) {
        val old = synchronized(volumeLock) { savedMediaVolume.also { savedMediaVolume = -1 } }
        if (old < 0) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            var guard = 0
            while (guard++ <= 60) {
                val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (now == old) break
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    if (now > old) AudioManager.ADJUST_LOWER else AudioManager.ADJUST_RAISE,
                    0,
                )
            }
            log.i("gave the phone's media volume back: ${audio.getStreamVolume(AudioManager.STREAM_MUSIC)}")
        }.onFailure { log.w("couldn't give the phone's media volume back: ${it.message}") }
    }

    @Synchronized
    fun stop() {
        reading = false
        if (!acquired) return
        acquired = false
        ShellBridge.call { runCatching { it.stopAudio() } }
        ShellBridge.release()
    }

    private const val CHUNK_BYTES = 4096
    private const val LEVEL_LOG_MS = 3_000L
}
