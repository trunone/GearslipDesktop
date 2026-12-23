package com.github.trunone.gearslipdesktop.desktop

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import androidx.annotation.StringRes
import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.TouchPoint
import com.github.trunone.gearslipdesktop.car.CarKeys
import com.github.trunone.gearslipdesktop.car.CarSettings
import com.github.trunone.gearslipdesktop.car.DesktopStart
import com.github.trunone.gearslipdesktop.shizuku.IShellService
import com.github.trunone.gearslipdesktop.shizuku.ShellBridge
import com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup
import kotlin.math.roundToInt

/**
 * Why desktop mode can't start while Shizuku is in [state], as a warning to show on the phone
 * and in the preview, or 0 when Shizuku is running and Gearslip is allowed to use it.
 */
@StringRes
fun desktopShizukuWarning(state: ShizukuSetup.State): Int = when (state) {
    ShizukuSetup.State.READY -> 0
    ShizukuSetup.State.MISSING -> R.string.car_desktop_shizuku_missing
    ShizukuSetup.State.STOPPED -> R.string.shizuku_stopped
    ShizukuSetup.State.NEEDS_PERMISSION -> R.string.car_desktop_shizuku_permission
}

/**
 * The car screen's warning when desktop mode fell back to the car UI because Shizuku wasn't
 * ready: says which state Shizuku is in and what to do on the phone. [ShizukuSetup.State.READY]
 * maps to the generic failure, for a shell or launcher that didn't come up.
 */
@StringRes
fun desktopFallbackWarning(state: ShizukuSetup.State): Int = when (state) {
    ShizukuSetup.State.MISSING -> R.string.car_desktop_fallback_missing
    ShizukuSetup.State.STOPPED -> R.string.car_desktop_fallback_stopped
    ShizukuSetup.State.NEEDS_PERMISSION -> R.string.car_desktop_fallback_permission
    ShizukuSetup.State.READY -> R.string.car_desktop_fallback_failed
}

/**
 * The density the desktop display draws at for a frame the car reported at [carDpi]: the
 * "Car display density" option, scaled by the "Size" option, just as the car UI's own text and
 * controls follow them. Read when the display starts, like the car UI reads them on connect.
 */
fun desktopDisplayDensity(carDpi: Int): Int =
    (CarSettings.effectiveDensity(carDpi) * CarSettings.scale.value).roundToInt().coerceAtLeast(1)

/**
 * The car's screen handed to a virtual display of its own, with the phone's system default
 * launcher on it, instead of Gearslip's car UI (see [com.github.trunone.gearslipdesktop.car.CarSettings.desktopMode]).
 *
 * The Shizuku shell makes the display at the car's own size and starts the home screen on it.
 * The display draws straight into the encoder's Surface, so the video pipeline (crop, squash,
 * quality, frame rate) does not change. Touches and keys from the car are injected to the
 * display the same way the phone-app screen does it. Sound needs nothing here: whatever apps
 * on the launcher play is phone audio, which reaches the car the way it always does.
 */
class DesktopDisplay(context: Context) {

    private val log = GearslipLog.tagged("desktop")
    private val main = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext

    /** The shell's display id once made, or -1. Volatile: touches read it on the main thread. */
    @Volatile private var displayId = -1

    /** Set on the main thread when the display is no longer wanted; the shell work checks it. */
    @Volatile private var stopped = false

    /** Only touched on the main thread: one [ShellBridge.acquire] per running display. */
    private var acquired = false

    /** Tracks the synthetic gesture so injected MotionEvents have a coherent downTime. */
    private var downTime = 0L

    /** True once the shell has made the display; touches and keys use it from then on. */
    val active: Boolean get() = displayId >= 0

    /**
     * Makes the display on [surface] at the car's frame size and starts what the "Start launcher"
     * setting chose on it: the system's default launcher, a specific launcher or app, or nothing
     * (the system may still put its default launcher there). [onReady] or [onFailed] runs on the
     * main thread, never after [stop].
     */
    fun start(
        surface: Surface,
        width: Int,
        height: Int,
        densityDpi: Int,
        onReady: () -> Unit,
        onFailed: () -> Unit,
    ) {
        stopped = false
        acquired = true
        ShellBridge.acquire(appContext)
        ShellBridge.call { shell ->
            val id = runCatching { shell.createDesktopDisplay(surface, width, height, densityDpi) }.getOrDefault(-1)
            if (id < 0) {
                log.e("the shell could not make a display for the desktop")
                main.post { if (!stopped) finish(onFailed) }
                return@call
            }
            if (stopped) {
                runCatching { shell.releaseDisplay(id) }
                return@call
            }
            displayId = id
            val startMode = CarSettings.desktopStart.value
            val startComponent = CarSettings.desktopStartApp.value
            if (startMode == DesktopStart.NONE) {
                // Nothing is started; the system may put its default launcher here by itself.
                val top = awaitTop(shell, id, TOP_CHECKS_FIRST)
                if (stopped) return@call
                if (top != null) log.i("no start app chosen; the system shows $top on display $id")
                else log.i("no start app chosen; display $id is empty")
                main.post { if (!stopped) onReady() }
                return@call
            }
            if (startMode == DesktopStart.APP && startComponent != null) {
                log.i("desktop start: launching $startComponent on display $id")
                val code = runCatching { shell.launch(startComponent, id) }.getOrDefault(-1)
                if (code != 0) log.w("am start of $startComponent exited $code on display $id")
                if (awaitPackage(shell, id, startComponent.substringBefore('/'), TOP_CHECKS_APP)) {
                    if (stopped) return@call
                    log.i("the chosen app ($startComponent) is on display $id, ${width}x$height @ ${densityDpi}dpi")
                    main.post { if (!stopped) onReady() }
                    return@call
                }
                if (stopped) return@call
                log.w("the chosen app $startComponent didn't come up on display $id - using the system default launcher")
            } else if (startMode == DesktopStart.APP) {
                log.w("no start app chosen for desktop mode - using the system default launcher")
            }
            // The display counts as a decorated screen, so the system usually starts its launcher
            // by itself. Give it a moment, then start the default launcher explicitly if the
            // display is still empty.
            var top = awaitTop(shell, id, TOP_CHECKS_FIRST)
            if (top == null && !stopped) {
                val code = runCatching { shell.launchHome(id) }.getOrDefault(-1)
                if (code != 0) log.w("am start of the home screen exited $code on display $id")
                top = awaitTop(shell, id, TOP_CHECKS_AFTER_LAUNCH)
            }
            if (stopped) return@call
            if (top == null) {
                log.e("no launcher came up on display $id")
                main.post { if (!stopped) finish(onFailed) }
                return@call
            }
            log.i("the launcher ($top) is on display $id, ${width}x$height @ ${densityDpi}dpi")
            main.post { if (!stopped) onReady() }
        }
    }

    /** Polls the shell for what's on top of [id]; null when nothing arrives within [checks] tries. */
    private fun awaitTop(shell: IShellService, id: Int, checks: Int): String? {
        for (i in 0 until checks) {
            if (stopped) return null
            val top = runCatching { shell.topPackage(id) }.getOrNull()
            if (top != null) return top
            Thread.sleep(TOP_CHECK_MS)
        }
        return null
    }

    /** Waits until [pkg] is the resumed package on [id]; false if it doesn't come up in time. */
    private fun awaitPackage(shell: IShellService, id: Int, pkg: String, checks: Int): Boolean {
        for (i in 0 until checks) {
            if (stopped) return false
            val top = runCatching { shell.topPackage(id) }.getOrNull()
            if (top == pkg) return true
            Thread.sleep(TOP_CHECK_MS)
        }
        return false
    }

    /** Tears the display down; safe to call at any point, including while [start] is still working. */
    fun stop() = finish(null)

    private fun finish(onFailed: (() -> Unit)?) {
        stopped = true
        val id = displayId
        displayId = -1
        if (id >= 0) ShellBridge.now { it.releaseDisplay(id) }
        if (acquired) {
            acquired = false
            ShellBridge.release()
        }
        onFailed?.invoke()
    }

    /**
     * A touch from the car, already in projected-video coordinates, sent to the display with
     * every finger down — the same MotionEvent [com.github.trunone.gearslipdesktop.ScreenProjector] hands
     * the car UI, so taps, scrolling, pinch and two-finger drags work as they do there.
     */
    fun touch(action: Int, actionIndex: Int, points: List<TouchPoint>) {
        val id = displayId
        if (id < 0 || points.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN || downTime == 0L) downTime = now
        val properties = Array(points.size) { i ->
            MotionEvent.PointerProperties().apply {
                this.id = points[i].id
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(points.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = points[i].x
                y = points[i].y
                pressure = 1f
                size = 1f
            }
        }
        // A second finger going down or up carries which finger it was in the action itself.
        val encoded = when (action) {
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP ->
                action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            else -> action
        }
        val event = MotionEvent.obtain(
            downTime, now, encoded, points.size, properties, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) downTime = 0L
        try {
            ShellBridge.now { it.injectMotion(event, id) }
        } finally {
            event.recycle()
        }
    }

    /** A key from the car for the launcher's apps, as a D-pad key event on the display. */
    fun key(keyCode: Int, down: Boolean) {
        val id = displayId
        if (id < 0) return
        val shift = keyCode == CarKeys.KEYCODE_SHIFT_TAB
        val code = if (shift) KeyEvent.KEYCODE_TAB else keyCode
        val now = SystemClock.uptimeMillis()
        val event = KeyEvent(
            now, now,
            if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
            code, 0,
            if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD,
        )
        ShellBridge.now { it.injectKey(event, id) }
    }

    /**
     * A key for Android itself rather than one window on the display: media transport, voice
     * assistant and call buttons. Injected globally the way adb's `input keyevent` does, so
     * MediaSession, Telecom and the assistant pick it up wherever the launcher is.
     */
    fun systemKey(keyCode: Int, down: Boolean) {
        val now = SystemClock.uptimeMillis()
        val event = KeyEvent(
            now, now,
            if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
            keyCode, 0,
        )
        ShellBridge.now { it.injectSystemKey(event) }
    }

    /** The car's Map button: open the phone's default map app on the display. */
    fun openNavigation() = launchOnDisplay("android.intent.action.VIEW", "", "geo:0,0")

    /** The car's Media button: open the phone's default music app on the display. */
    fun openMusic() = launchOnDisplay("android.intent.action.MAIN", "android.intent.category.APP_MUSIC", "")

    /** The car's Phone button: open the phone's dialer on the display. */
    fun openDialer() = launchOnDisplay("android.intent.action.DIAL", "", "")

    /** The car's Home button with a chosen start app: opens that app on the display again. */
    fun openStartApp() {
        val component = CarSettings.desktopStartApp.value ?: return
        val id = displayId
        if (id < 0) return
        ShellBridge.call { shell ->
            if (displayId != id) return@call
            val code = runCatching { shell.launch(component, id) }.getOrDefault(-1)
            if (code != 0) {
                log.w("am start $component exited $code on display $id - opening the home screen instead")
                runCatching { shell.launchHome(id) }
            }
        }
    }

    private fun launchOnDisplay(action: String, category: String, data: String) {
        val id = displayId
        if (id < 0) return
        // am start waits for its process, so it goes on the shell's thread rather than the main one.
        ShellBridge.call { shell ->
            if (displayId != id) return@call
            val code = shell.launchIntent(action, category, data, id)
            if (code != 0) log.w("am start $action exited $code on display $id")
        }
    }

    private companion object {
        /** A quarter second between checks of what's on top of the display. */
        const val TOP_CHECK_MS = 250L
        /** First, for the launcher the system starts by itself: a second and a half. */
        const val TOP_CHECKS_FIRST = 6
        /** Then, after starting the default launcher explicitly: three seconds. */
        const val TOP_CHECKS_AFTER_LAUNCH = 12
        /** How long a chosen start app gets to come to the front. */
        const val TOP_CHECKS_APP = 16
    }
}
