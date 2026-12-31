package com.github.trunone.gearslipdesktop.desktop

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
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
import com.github.trunone.gearslipdesktop.mapTouchToDisplay
import com.github.trunone.gearslipdesktop.shizuku.IShellService
import com.github.trunone.gearslipdesktop.shizuku.ShellBridge
import com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup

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
 * The car's screen handed to one or two virtual displays of its own, with the phone's chosen
 * launcher or apps on them, instead of Gearslip's car UI (see [com.github.trunone.gearslipdesktop.car.CarSettings.desktopMode]).
 *
 * The Shizuku shell makes the display at the car's own size and starts the chosen home screen or
 * app on it. In Apps mode's split layout, two half-width displays are made and their pictures are
 * composited side by side into the encoder's Surface, so the video pipeline (crop, squash,
 * quality, frame rate) does not change. Touches and keys from the car are injected to the display
 * that owns them. Sound needs nothing here.
 */
class DesktopDisplay(context: Context) {

    private val log = GearslipLog.tagged("desktop")
    private val main = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext
    private val lock = Any()

    /** Display id of the only display, or the left one in split mode. */
    @Volatile private var primaryId = -1

    /** Right display in split mode. */
    @Volatile private var secondaryId = -1

    /** Composites the two split displays into the projection Surface; null outside split mode. */
    @Volatile private var compositor: SplitDisplayCompositor? = null

    /** Set on the main thread when the display(s) are no longer wanted; shell work checks it. */
    @Volatile private var stopped = false

    /** Only touched on the main thread: one [ShellBridge.acquire] per running display. */
    private var acquired = false

    @Volatile private var split = false
    @Volatile private var frameWidth = 0
    @Volatile private var frameHeight = 0
    @Volatile private var leftWidth = 0
    /** Logical pixel sizes Android reports for each virtual display, which may differ from the requested frame at non-default density. */
    @Volatile private var primaryTouchWidth = 0
    @Volatile private var primaryTouchHeight = 0
    @Volatile private var secondaryTouchWidth = 0
    @Volatile private var secondaryTouchHeight = 0
    @Volatile private var activeSlot = 0
    @Volatile private var touchSlot = -1
    @Volatile private var homeReturnsToApp = false
    @Volatile private var startComponents: List<String?> = emptyList()

    /** Tracks the synthetic gesture so injected MotionEvents have a coherent downTime. */
    private var downTime = 0L

    /** True once the shell has made the display(s); touches and keys use it from then on. */
    val active: Boolean get() = primaryId >= 0

    /** Whether Home should reopen the chosen app on the active display instead of sending HOME. */
    val returnsHomeToApp: Boolean get() = homeReturnsToApp

    private fun idForSlot(slot: Int): Int = if (slot == 0) primaryId else secondaryId

    /**
     * Makes the display(s) on [surface] at the car's frame size and starts what the Start launcher
     * and Apps mode settings chose on it. [onReady] or [onFailed] runs on the main thread, never
     * after [stop].
     */
    fun start(
        surface: Surface,
        width: Int,
        height: Int,
        densityDpi: Int,
        onReady: () -> Unit,
        onFailed: () -> Unit,
        frameRate: Int = 30,
        launchPlan: DesktopLaunchPlan? = null,
    ) {
        val plan = launchPlan ?: planDesktopLaunch(
            start = CarSettings.desktopStart.value,
            startApp = CarSettings.desktopStartApp.value,
            appsMode = CarSettings.desktopAppsMode.value,
            layout = CarSettings.desktopAppsLayout.value,
            appPrimary = CarSettings.desktopAppsPrimary.value,
            appSecondary = CarSettings.desktopAppsSecondary.value,
        )
        stopped = false
        acquired = true
        split = plan.split
        frameWidth = width
        frameHeight = height
        leftWidth = width / 2
        activeSlot = 0
        touchSlot = -1
        if (plan.mode == DesktopLaunchMode.APP || plan.mode == DesktopLaunchMode.APPS_SPLIT) {
            // These are the apps the driver just put on the car screen: newest first in the picker.
            plan.secondary?.let { RecentApps.record(appContext, it) }
            plan.primary?.let { RecentApps.record(appContext, it) }
        }
        startComponents = when {
            plan.split -> listOf(plan.primary, plan.secondary)
            plan.mode == DesktopLaunchMode.APP || plan.mode == DesktopLaunchMode.LAUNCHER ->
                listOf(plan.primary)
            else -> emptyList()
        }
        homeReturnsToApp = plan.returnsHomeToApp
        ShellBridge.acquire(appContext)
        ShellBridge.call { shell ->
            if (plan.split) {
                startSplit(shell, surface, width, height, densityDpi, plan, onReady, onFailed, frameRate)
            } else {
                startSingle(shell, surface, width, height, densityDpi, plan, onReady, onFailed)
            }
        }
    }

    private fun startSingle(
        shell: IShellService,
        surface: Surface,
        width: Int,
        height: Int,
        densityDpi: Int,
        plan: DesktopLaunchPlan,
        onReady: () -> Unit,
        onFailed: () -> Unit,
    ) {
        // Apps mode wants a plain trusted display so the app fills it, not a desktop-eligible
        // display where Android's desktop windowing would put it in a floating window. Launcher
        // modes still use the decorated desktop display.
        val id = runCatching {
            if (plan.mode == DesktopLaunchMode.APP) {
                shell.createDisplay(surface, width, height, densityDpi)
            } else {
                shell.createDesktopDisplay(surface, width, height, densityDpi)
            }
        }.getOrDefault(-1)
        if (id < 0) {
            log.e("the shell could not make a display for the desktop")
            main.post { if (!stopped) finish(onFailed) }
            return
        }
        if (!publishPrimary(id, width, height)) {
            runCatching { shell.releaseDisplay(id) }
            return
        }
        if (stopped) return

        if (plan.mode == DesktopLaunchMode.NONE) {
            // Nothing is started; the system may put its default launcher here by itself.
            val top = awaitTop(shell, id, TOP_CHECKS_FIRST)
            if (stopped) return
            if (top != null) log.i("no start app chosen; the system shows $top on display $id")
            else log.i("no start app chosen; display $id is empty")
            main.post { if (!stopped) onReady() }
            return
        }

        val component = plan.primary
        if (component != null) {
            log.i("desktop start: launching $component on display $id")
            val code = runCatching { shell.launch(component, id) }.getOrDefault(-1)
            if (code != 0) log.w("am start of $component exited $code on display $id")
            if (awaitPackage(shell, id, component.substringBefore('/'), TOP_CHECKS_APP)) {
                if (stopped) return
                log.i("the chosen app ($component) is on display $id, ${width}x$height @ ${densityDpi}dpi")
                main.post { if (!stopped) onReady() }
                return
            }
            if (stopped) return
            log.w("the chosen app $component didn't come up on display $id - using the system default launcher")
        } else if (plan.mode == DesktopLaunchMode.LAUNCHER) {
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
        if (stopped) return
        if (top == null) {
            log.e("no launcher came up on display $id")
            main.post { if (!stopped) finish(onFailed) }
            return
        }
        log.i("the launcher ($top) is on display $id, ${width}x$height @ ${densityDpi}dpi")
        main.post { if (!stopped) onReady() }
    }

    private fun startSplit(
        shell: IShellService,
        surface: Surface,
        width: Int,
        height: Int,
        densityDpi: Int,
        plan: DesktopLaunchPlan,
        onReady: () -> Unit,
        onFailed: () -> Unit,
        frameRate: Int,
    ) {
        val primary = plan.primary
        val secondary = plan.secondary
        if (primary == null || secondary == null) {
            main.post { if (!stopped) finish(onFailed) }
            return
        }
        val splitCompositor = SplitDisplayCompositor()
        if (!splitCompositor.start(surface, width, height, frameRate)) {
            log.e("the split-screen compositor could not start")
            splitCompositor.release()
            main.post { if (!stopped) finish(onFailed) }
            return
        }
        if (!publishCompositor(splitCompositor)) {
            splitCompositor.release()
            return
        }
        if (stopped) return

        val leftSurface = splitCompositor.leftSurface
        val leftId = if (leftSurface != null) {
            runCatching {
                // Trusted displays, not desktop-eligible ones: each app fills its half instead of
                // Android opening a floating desktop window over a wallpaper/taskbar.
                shell.createDisplay(leftSurface, splitCompositor.leftDisplayWidth, height, densityDpi)
            }.getOrDefault(-1)
        } else -1
        if (leftId < 0) {
            log.e("the shell could not make the left display for the desktop apps")
            main.post { if (!stopped) finish(onFailed) }
            return
        }
        if (!publishPrimary(leftId, splitCompositor.leftDisplayWidth, height)) {
            runCatching { shell.releaseDisplay(leftId) }
            return
        }
        if (stopped) return

        val rightSurface = splitCompositor.rightSurface
        val rightId = if (rightSurface != null) {
            runCatching {
                shell.createDisplay(rightSurface, splitCompositor.rightDisplayWidth, height, densityDpi)
            }.getOrDefault(-1)
        } else -1
        if (rightId < 0) {
            log.e("the shell could not make the right display for the desktop apps")
            main.post { if (!stopped) finish(onFailed) }
            return
        }
        if (!publishSecondary(rightId, splitCompositor.rightDisplayWidth, height)) {
            runCatching { shell.releaseDisplay(rightId) }
            return
        }
        if (stopped) return

        log.i("desktop apps: launching $primary on display $leftId and $secondary on display $rightId")
        val primaryCode = runCatching { shell.launch(primary, leftId) }.getOrDefault(-1)
        if (primaryCode != 0) log.w("am start of $primary exited $primaryCode on display $leftId")
        val secondaryCode = runCatching { shell.launch(secondary, rightId) }.getOrDefault(-1)
        if (secondaryCode != 0) log.w("am start of $secondary exited $secondaryCode on display $rightId")
        if (stopped) return

        val primaryPackage = primary.substringBefore('/')
        val secondaryPackage = secondary.substringBefore('/')
        var leftUp = false
        var rightUp = false
        for (i in 0 until TOP_CHECKS_APP) {
            if (stopped) return
            if (!leftUp) leftUp = runCatching { shell.topPackage(leftId) }.getOrNull() == primaryPackage
            if (!rightUp) rightUp = runCatching { shell.topPackage(rightId) }.getOrNull() == secondaryPackage
            if (leftUp && rightUp) break
            Thread.sleep(TOP_CHECK_MS)
        }
        if (stopped) return

        if (!leftUp) {
            log.w("the chosen app $primary didn't come up on display $leftId - using the system default launcher")
            val code = runCatching { shell.launchHome(leftId) }.getOrDefault(-1)
            if (code != 0) log.w("am start of the home screen exited $code on display $leftId")
        }
        if (!rightUp) {
            log.w("the chosen app $secondary didn't come up on display $rightId - using the system default launcher")
            val code = runCatching { shell.launchHome(rightId) }.getOrDefault(-1)
            if (code != 0) log.w("am start of the home screen exited $code on display $rightId")
        }

        var leftOk = leftUp
        var rightOk = rightUp
        if (!leftOk || !rightOk) {
            for (i in 0 until TOP_CHECKS_AFTER_LAUNCH) {
                if (stopped) return
                if (!leftOk) leftOk = runCatching { shell.topPackage(leftId) }.getOrNull() != null
                if (!rightOk) rightOk = runCatching { shell.topPackage(rightId) }.getOrNull() != null
                if (leftOk && rightOk) break
                Thread.sleep(TOP_CHECK_MS)
            }
        }
        if (stopped) return
        if (!leftOk || !rightOk) {
            log.e("the split desktop didn't bring up both sides on displays $leftId and $rightId")
            main.post { if (!stopped) finish(onFailed) }
            return
        }
        log.i(
            "split desktop: $primary on display $leftId (${splitCompositor.leftDisplayWidth}x$height) and " +
                "$secondary on display $rightId (${splitCompositor.rightDisplayWidth}x$height) @ ${densityDpi}dpi",
        )
        main.post { if (!stopped) onReady() }
    }

    private fun publishPrimary(id: Int, width: Int, height: Int): Boolean {
        val (touchW, touchH) = displayTouchSize(id, width, height)
        return synchronized(lock) {
            if (stopped) return false
            primaryId = id
            primaryTouchWidth = touchW
            primaryTouchHeight = touchH
            true
        }
    }

    private fun publishSecondary(id: Int, width: Int, height: Int): Boolean {
        val (touchW, touchH) = displayTouchSize(id, width, height)
        return synchronized(lock) {
            if (stopped) return false
            secondaryId = id
            secondaryTouchWidth = touchW
            secondaryTouchHeight = touchH
            true
        }
    }

    /**
     * The logical pixel space the display's input system uses. The display is normally exactly
     * the size requested, but after a density or display-configuration change Android can report
     * a different logical size; touch injection has to target that space or taps drift.
     */
    @Suppress("DEPRECATION")
    private fun displayTouchSize(id: Int, requestedWidth: Int, requestedHeight: Int): Pair<Int, Int> {
        val display = runCatching {
            appContext.getSystemService(DisplayManager::class.java)?.getDisplay(id)
        }.getOrNull()
        if (display != null) {
            val size = Point()
            if (runCatching { display.getRealSize(size) }.isSuccess && size.x > 0 && size.y > 0) {
                if (size.x != requestedWidth || size.y != requestedHeight) {
                    log.i(
                        "display $id reports logical size ${size.x}x${size.y} for a " +
                            "${requestedWidth}x$requestedHeight frame - scaling touches to match",
                    )
                }
                return size.x to size.y
            }
        }
        return requestedWidth to requestedHeight
    }

    private fun publishCompositor(value: SplitDisplayCompositor): Boolean = synchronized(lock) {
        if (stopped) return false
        compositor = value
        true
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

    /** Tears the display(s) down; safe to call at any point, including while [start] is still working. */
    fun stop() = finish(null)

    private fun finish(onFailed: (() -> Unit)?) {
        val ids: List<Int>
        val splitCompositor: SplitDisplayCompositor?
        synchronized(lock) {
            stopped = true
            ids = listOf(primaryId, secondaryId).filter { it >= 0 }
            primaryId = -1
            secondaryId = -1
            primaryTouchWidth = 0
            primaryTouchHeight = 0
            secondaryTouchWidth = 0
            secondaryTouchHeight = 0
            splitCompositor = compositor
            compositor = null
        }
        ids.forEach { id -> ShellBridge.now { it.releaseDisplay(id) } }
        splitCompositor?.release()
        if (acquired) {
            acquired = false
            ShellBridge.release()
        }
        split = false
        touchSlot = -1
        activeSlot = 0
        onFailed?.invoke()
    }

    /**
     * A touch from the car, already in projected-video coordinates, sent to the display owning
     * the half where the gesture started. In split mode the right half's x is shifted into that
     * display's own coordinates.
     */
    fun touch(action: Int, actionIndex: Int, points: List<TouchPoint>) {
        if (points.isEmpty()) return
        val first = points.first()
        val slot = if (split) {
            if (action == MotionEvent.ACTION_DOWN || touchSlot < 0) {
                if (first.x < leftWidth) 0 else 1
            } else {
                touchSlot
            }
        } else 0
        val id = idForSlot(slot)
        if (id < 0) return
        if (action == MotionEvent.ACTION_DOWN || touchSlot < 0) {
            touchSlot = if (split) slot else -1
            activeSlot = slot
        }
        val localPoints = if (split) {
            val offset = if (slot == 0) 0f else leftWidth.toFloat()
            val sourceWidth = if (slot == 0) leftWidth else (frameWidth - leftWidth)
            val targetWidth = if (slot == 0) primaryTouchWidth else secondaryTouchWidth
            val targetHeight = if (slot == 0) primaryTouchHeight else secondaryTouchHeight
            points.map { p ->
                val localX = (p.x - offset).coerceIn(0f, sourceWidth.coerceAtLeast(0).toFloat())
                val (x, y) = mapTouchToDisplay(
                    localX, p.y, sourceWidth, frameHeight, targetWidth, targetHeight,
                )
                TouchPoint(p.id, x, y)
            }
        } else {
            points.map { p ->
                val (x, y) = mapTouchToDisplay(
                    p.x, p.y, frameWidth, frameHeight, primaryTouchWidth, primaryTouchHeight,
                )
                TouchPoint(p.id, x, y)
            }
        }
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN || downTime == 0L) downTime = now
        val properties = Array(localPoints.size) { i ->
            MotionEvent.PointerProperties().apply {
                this.id = localPoints[i].id
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(localPoints.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = localPoints[i].x
                y = localPoints[i].y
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
            downTime, now, encoded, localPoints.size, properties, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) downTime = 0L
        try {
            ShellBridge.now { it.injectMotion(event, id) }
        } finally {
            event.recycle()
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touchSlot = -1
        }
    }

    /** A key from the car for the active display: the left one unless a touch chose the right. */
    fun key(keyCode: Int, down: Boolean) {
        val slot = if (split) activeSlot else 0
        val id = idForSlot(slot)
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

    /** The car's Map button: open the phone's default map app on the active display. */
    fun openNavigation() = launchOnDisplay("android.intent.action.VIEW", "", "geo:0,0")

    /** The car's Media button: open the phone's default music app on the active display. */
    fun openMusic() = launchOnDisplay("android.intent.action.MAIN", "android.intent.category.APP_MUSIC", "")

    /** The car's Phone button: open the phone's dialer on the active display. */
    fun openDialer() = launchOnDisplay("android.intent.action.DIAL", "", "")

    /** The car's Home button with a start app: opens that app on the active display again. */
    fun openStartApp() {
        val slot = if (split) activeSlot else 0
        val component = startComponents.getOrNull(slot) ?: return
        val id = idForSlot(slot)
        if (id < 0) return
        ShellBridge.call { shell ->
            if (stopped || idForSlot(slot) != id) return@call
            val code = runCatching { shell.launchClearTop(component, id) }.getOrDefault(-1)
            if (code != 0) {
                log.w("am start $component exited $code on display $id - opening the home screen instead")
                runCatching { shell.launchHome(id) }
            }
        }
    }

    private fun launchOnDisplay(action: String, category: String, data: String) {
        val slot = if (split) activeSlot else 0
        val id = idForSlot(slot)
        if (id < 0) return
        // am start waits for its process, so it goes on the shell's thread rather than the main one.
        ShellBridge.call { shell ->
            if (stopped || idForSlot(slot) != id) return@call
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
