package com.github.trunone.gearslipdesktop.shizuku

import android.annotation.SuppressLint
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.os.ParcelFileDescriptor
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import androidx.annotation.Keep
import kotlin.system.exitProcess

/**
 * Runs in a process Shizuku starts as the shell user, so a command here has the same powers it
 * would have typed over adb. Nothing in this class may touch the rest of Gearslip: it lives in a
 * different process, with a different user, and only sees what it's handed.
 *
 * Besides commands, it puts phone apps on the car screen (issue #124). An ordinary app may only
 * show its own activities on a display it creates; the shell may create a trusted display that
 * any app can be started on, the way scrcpy's new-display mode works. The app then draws at the
 * car's own size instead of being a copy of the phone's screen.
 */
@Keep
class ShellService() : IShellService.Stub() {

    private var context: Context? = null

    /** Shizuku 13 passes a context when the class has this constructor. */
    @Keep
    constructor(context: Context) : this() {
        this.context = context
    }

    private val displays = mutableMapOf<Int, VirtualDisplay>()

    @Volatile private var record: AudioRecord? = null

    override fun destroy() {
        stopAudio()
        displays.values.forEach { runCatching { it.release() } }
        exitProcess(0)
    }

    override fun run(command: String): Int = exec(command).first

    /**
     * Recent app packages, newest first, from the shell's usage access (PACKAGE_USAGE_STATS is
     * granted to the shell), for the Choose app picker's Recent section.
     */
    override fun recentPackages(): List<String> {
        val base = context ?: return emptyList()
        return runCatching {
            // The binder call carries Gearslip's uid, which has no usage access; read as the shell.
            ownIdentity {
                val usage = base.getSystemService(UsageStatsManager::class.java) ?: return@ownIdentity emptyList()
                val now = System.currentTimeMillis()
                val events = usage.queryEvents(now - RECENT_WINDOW_MS, now) ?: return@ownIdentity emptyList()
                val event = UsageEvents.Event()
                val seen = ArrayList<String>()
                while (events.hasNextEvent()) {
                    events.getNextEvent(event)
                    if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                        val pkg = event.packageName
                        if (!pkg.isNullOrBlank()) seen.add(pkg)
                    }
                }
                seen.asReversed().distinct().take(RECENT_PACKAGE_LIMIT)
            }
        }.getOrElse {
            android.util.Log.e("GearslipShell", "recent apps failed", it)
            emptyList()
        }
    }

    @SuppressLint("WrongConstant")
    override fun createDisplay(surface: Surface, width: Int, height: Int, densityDpi: Int): Int {
        val base = context ?: return -1
        return runCatching {
            // The display service checks the caller's package against its uid, which is the shell's.
            val manager = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
                .apply { isAccessible = true }
                .newInstance(ShellContext(base))
            val display = manager.createVirtualDisplay("gearslip-phone-app", width, height, densityDpi, surface, DISPLAY_FLAGS)
            synchronized(displays) { displays[display.display.displayId] = display }
            display.display.displayId
        }.getOrElse {
            System.err.println("gearslip shell: createDisplay failed: $it")
            -1
        }
    }

    override fun launch(component: String, displayId: Int): Int =
        exec("am start --display $displayId -f 0x10000000 -n ${quote(component)}").first

    /** Home on a chosen start app: clear anything opened above it in the app's task. */
    override fun launchClearTop(component: String, displayId: Int): Int =
        exec("am start --display $displayId -f 0x14000000 -n ${quote(component)}").first

    /**
     * A display the system treats like a real second screen, decorations and all, so the phone's
     * default launcher can run on it. Flags follow scrcpy's virtual display with system
     * decorations: on Android 17 and newer the display allows content mode switches instead of
     * being own-content-only, which is what makes it desktop-eligible; older versions ask for
     * the system decorations directly.
     */
    @SuppressLint("WrongConstant")
    override fun createDesktopDisplay(surface: Surface, width: Int, height: Int, densityDpi: Int): Int {
        val base = context ?: return -1
        return runCatching {
            val manager = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
                .apply { isAccessible = true }
                .newInstance(ShellContext(base))
            // PUBLIC | PRESENTATION | SUPPORTS_TOUCH, and no ROTATES_WITH_CONTENT: the display
            // keeps the car frame's orientation, and no app can turn it on its side.
            var flags = (1 shl 0) or (1 shl 1) or (1 shl 6)
            if (android.os.Build.VERSION.SDK_INT >= 37) {
                flags = flags or (1 shl 17) // ALLOWS_CONTENT_MODE_SWITCH
            } else {
                flags = flags or (1 shl 3) or (1 shl 9) // OWN_CONTENT_ONLY | SHOULD_SHOW_SYSTEM_DECORATIONS
            }
            flags = flags or (1 shl 8) // DESTROY_CONTENT_ON_REMOVAL
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                flags = flags or (1 shl 10) or (1 shl 11) or (1 shl 12) or (1 shl 13) // TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED | TOUCH_FEEDBACK_DISABLED
            }
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                flags = flags or (1 shl 14) or (1 shl 15) // OWN_FOCUS | DEVICE_DISPLAY_GROUP
            }
            val display = manager.createVirtualDisplay("gearslip-desktop", width, height, densityDpi, surface, flags)
            synchronized(displays) { displays[display.display.displayId] = display }
            display.display.displayId
        }.getOrElse {
            System.err.println("gearslip shell: createDesktopDisplay failed: $it")
            -1
        }
    }

    /**
     * The system's chosen home screen on the display. Resolved to its component first: starting
     * the HOME intent itself brought the phone's own home task to the front, taking the phone
     * off Gearslip, while an explicit component starts on the display like any other app.
     */
    override fun launchHome(displayId: Int): Int {
        val resolved = exec("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME").second
        val component = resolved.lineSequence().map { it.trim() }
            .lastOrNull { it.contains('/') && !it.contains(' ') } ?: return -1
        return launch(component, displayId)
    }

    override fun topPackage(displayId: Int): String? {
        // Each display's block starts "Display #N"; its resumed activity names the package.
        var inDisplay = false
        for (line in exec("dumpsys activity activities").second.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("Display #")) {
                inDisplay = trimmed.startsWith("Display #$displayId ") || trimmed == "Display #$displayId"
                continue
            }
            if (!inDisplay) continue
            if (trimmed.startsWith("mResumedActivity") || trimmed.startsWith("topResumedActivity") || trimmed.startsWith("ResumedActivity")) {
                return Regex("""\s([\w.]+)/""").find(trimmed)?.groupValues?.get(1)
            }
        }
        return null
    }

    override fun injectMotion(event: MotionEvent, displayId: Int) {
        inject(event, displayId)
        event.recycle()
    }

    override fun injectKey(event: KeyEvent, displayId: Int) {
        inject(event, displayId)
    }

    override fun injectSystemKey(event: KeyEvent) {
        runCatching {
            val input = inputManager
            input.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                .invoke(input, event, INJECT_ASYNC)
        }.onFailure { System.err.println("gearslip shell: injectSystemKey failed: $it") }
    }

    override fun launchIntent(action: String, category: String, data: String, displayId: Int): Int {
        val categoryArg = if (category.isNotEmpty()) " -c ${quote(category)}" else ""
        val dataArg = if (data.isNotEmpty()) " -d ${quote(data)}" else ""
        return exec(
            "am start --display $displayId -f 0x10000000 -a ${quote(action)}$categoryArg$dataArg",
        ).first
    }

    override fun releaseDisplay(displayId: Int) {
        synchronized(displays) { displays.remove(displayId) }?.let { runCatching { it.release() } }
    }

    /**
     * The phone's whole output, through the "remote submix" source that only the shell and the
     * system may record, the way scrcpy captures sound. Android stops playing it on the phone
     * while it's recorded, as it does for Android Auto. Unlike playback capture, no app can opt
     * out of it, so music from Spotify reaches the car too.
     */
    @SuppressLint("MissingPermission", "WrongConstant")
    override fun startAudio(sampleRate: Int, channels: Int): ParcelFileDescriptor? {
        stopAudio()
        audioError = null
        val base = context ?: return null.also { audioError = "the shell service has no context" }
        return runCatching {
            val mask = if (channels == 1) AudioFormat.CHANNEL_IN_MONO else AudioFormat.CHANNEL_IN_STEREO
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(mask)
                .build()
            val chunk = sampleRate / 50 * channels * 2
            val minimum = AudioRecord.getMinBufferSize(sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
            val r = ownIdentity { createSubmixRecorder(base, format, maxOf(minimum, chunk * 8)) }
            check(r.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord didn't initialize" }
            ownIdentity { r.startRecording() }
            record = r
            val (read, write) = ParcelFileDescriptor.createPipe()
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
                val buffer = ByteArray(chunk)
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { out ->
                    runCatching {
                        while (record === r) {
                            val n = r.read(buffer, 0, buffer.size)
                            if (n < 0) break
                            if (n > 0) out.write(buffer, 0, n)
                        }
                    }
                }
                if (record === r) stopAudio()
            }, "gearslip-shell-audio").apply { isDaemon = true; start() }
            read
        }.getOrElse {
            System.err.println("gearslip shell: startAudio failed: $it")
            // The app's log can't see the shell's stderr: keep the reason for it to ask.
            audioError = it.toString()
            stopAudio()
            null
        }
    }

    @Volatile private var audioError: String? = null

    /**
     * Builds the REMOTE_SUBMIX recorder. The tagged paths make AudioRecord call AudioService's
     * forceRemoteSubmixFullVolume for this recording, so the car gets full-level sound without
     * changing any phone stream volume (media, alarm, ring, ...). If the hidden APIs are
     * unavailable, fall back to a plain submix recorder that still changes no phone volume.
     */
    @SuppressLint("MissingPermission", "WrongConstant", "PrivateApi")
    private fun createSubmixRecorder(base: Context, format: AudioFormat, bufferSize: Int): AudioRecord {
        val shell = ShellContext(base)
        var firstError: Throwable? = null

        val fixedByAttributes = runCatching {
            val attributes = AudioAttributes.Builder()
            AudioAttributes.Builder::class.java
                .getMethod("setInternalCapturePreset", Int::class.javaPrimitiveType)
                .invoke(attributes, REMOTE_SUBMIX)
            AudioAttributes.Builder::class.java
                .getMethod("addTag", String::class.java)
                .invoke(attributes, FIXED_VOLUME_TAG)
            val builder = AudioRecord.Builder()
                .setContext(shell)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
            AudioRecord.Builder::class.java
                .getMethod("setAudioAttributes", AudioAttributes::class.java)
                .invoke(builder, attributes.build())
            builder.build()
        }.onFailure { firstError = it }.getOrNull()
        if (fixedByAttributes != null) {
            if (fixedByAttributes.state == AudioRecord.STATE_INITIALIZED) {
                android.util.Log.i(LOG_TAG, "gearslip shell: audio capture is fixed-volume (attributes)")
                return fixedByAttributes
            }
            runCatching { fixedByAttributes.release() }
            if (firstError == null) firstError = IllegalStateException("fixed-volume attributes recorder did not initialize")
        }

        val fixedByTag = runCatching {
            val builder = AudioRecord.Builder()
                .setContext(shell)
                .setAudioSource(REMOTE_SUBMIX)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
            val attributesField = AudioRecord.Builder::class.java.getDeclaredField("mAttributes")
            attributesField.isAccessible = true
            val attributes = attributesField.get(builder) as AudioAttributes
            val tagsField = AudioAttributes::class.java.getDeclaredField("mTags")
            tagsField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val tags = tagsField.get(attributes) as MutableSet<String>
            tags.add(FIXED_VOLUME_TAG)
            builder.build()
        }.onFailure { if (firstError == null) firstError = it }.getOrNull()
        if (fixedByTag != null) {
            if (fixedByTag.state == AudioRecord.STATE_INITIALIZED) {
                android.util.Log.i(LOG_TAG, "gearslip shell: audio capture is fixed-volume (tag)")
                return fixedByTag
            }
            runCatching { fixedByTag.release() }
            if (firstError == null) firstError = IllegalStateException("fixed-volume tag recorder did not initialize")
        }

        android.util.Log.i(
            LOG_TAG,
            "gearslip shell: fixed-volume audio unavailable (${firstError?.message}); using plain REMOTE_SUBMIX",
        )
        return AudioRecord.Builder()
            .setContext(shell)
            .setAudioSource(REMOTE_SUBMIX)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferSize)
            .build()
    }

    override fun audioError(): String? = audioError

    override fun stopAudio() {
        val r = record ?: return
        record = null
        runCatching { r.stop() }
        r.release()
    }

    private fun inject(event: InputEvent, displayId: Int) {
        runCatching {
            InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType).invoke(event, displayId)
            val input = inputManager
            input.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                .invoke(input, event, INJECT_ASYNC)
        }.onFailure { System.err.println("gearslip shell: inject failed: $it") }
    }

    /** InputManagerGlobal from Android 14, InputManager before it. */
    private val inputManager: Any by lazy {
        runCatching { Class.forName("android.hardware.input.InputManagerGlobal").getMethod("getInstance").invoke(null)!! }
            .getOrElse { Class.forName("android.hardware.input.InputManager").getMethod("getInstance").invoke(null)!! }
    }

    private fun exec(command: String): Pair<Int, String> {
        val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        return process.waitFor() to out
    }

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /**
     * Runs [block] as this process rather than as the app that called into it. Gearslip's request
     * reaches here over Binder, and a recorder made inside it was attributed to the app's uid with
     * the shell's package, which AudioFlinger refuses. A shell service never noticed, since the
     * shell is the uid it claims. A service Shizuku started as root did (Pixel 8 Pro, Android 17).
     */
    private inline fun <T> ownIdentity(block: () -> T): T {
        val token = android.os.Binder.clearCallingIdentity()
        try {
            return block()
        } finally {
            android.os.Binder.restoreCallingIdentity(token)
        }
    }

    /** Answers to the shell's package, which is what the shell user's uid belongs to. */
    private class ShellContext(base: Context) : ContextWrapper(base) {
        override fun getPackageName() = SHELL
        override fun getOpPackageName() = SHELL
        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(SHELL_UID).setPackageName(SHELL).build()
        override fun getApplicationContext(): Context = this
    }

    private companion object {
        const val SHELL = "com.android.shell"
        const val SHELL_UID = 2000
        const val INJECT_ASYNC = 0

        /** MediaRecorder.AudioSource.REMOTE_SUBMIX, a system-only source. */
        const val REMOTE_SUBMIX = 8

        /** AudioRecord's hidden tag that keeps the remote submix at full volume without touching phone volumes. */
        const val FIXED_VOLUME_TAG = "fixedVolume"
        const val LOG_TAG = "GearslipShell"

        /** How far back recent apps look, and how many packages come back for the picker. */
        const val RECENT_WINDOW_MS = 7L * 24 * 60 * 60 * 1000
        const val RECENT_PACKAGE_LIMIT = 40

        // DisplayManager's flags, several of them hidden: public, own content only, supports
        // touch, rotates with content, destroys its apps when released, trusted, its own display
        // group, always unlocked, and no touch feedback.
        const val DISPLAY_FLAGS = (1 shl 0) or (1 shl 3) or (1 shl 6) or (1 shl 7) or (1 shl 8) or
            (1 shl 10) or (1 shl 11) or (1 shl 12) or (1 shl 13)
    }
}
