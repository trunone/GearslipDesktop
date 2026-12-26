package com.github.trunone.gearslipdesktop.desktop

import com.github.trunone.gearslipdesktop.car.DesktopAppsLayout
import com.github.trunone.gearslipdesktop.car.DesktopStart

/** What desktop mode should put on the car screen when it starts. */
enum class DesktopLaunchMode {
    /** Launch nothing; the system may still show its default launcher. */
    NONE,
    /** Start the phone's default home screen on a desktop-eligible display. */
    SYSTEM_DEFAULT,
    /** Launch one chosen launcher on a desktop-eligible display. */
    LAUNCHER,
    /** Launch one chosen app full screen on its own trusted display (Apps mode). */
    APP,
    /** Launch two chosen apps side by side, each on its own trusted display. */
    APPS_SPLIT,
}

/**
 * Resolved desktop start: [primary] is the launcher or app on the only/left display, [secondary]
 * the right side's app for [DesktopLaunchMode.APPS_SPLIT].
 */
data class DesktopLaunchPlan(
    val mode: DesktopLaunchMode,
    val primary: String? = null,
    val secondary: String? = null,
) {
    val split: Boolean get() = mode == DesktopLaunchMode.APPS_SPLIT
    val returnsHomeToApp: Boolean get() =
        mode == DesktopLaunchMode.APPS_SPLIT ||
            ((mode == DesktopLaunchMode.APP || mode == DesktopLaunchMode.LAUNCHER) && !primary.isNullOrBlank())
}

/**
 * Resolves the saved desktop settings. Launcher modes win over Apps mode; Apps mode is only
 * considered with Start launcher set to None. Split with no second app falls back to one app;
 * Apps mode needs a main app and otherwise falls back to the phone's default launcher, never an
 * empty car screen.
 */
fun planDesktopLaunch(
    start: DesktopStart,
    startApp: String?,
    appsMode: Boolean,
    layout: DesktopAppsLayout,
    appPrimary: String?,
    appSecondary: String?,
): DesktopLaunchPlan = when (start) {
    DesktopStart.SYSTEM_DEFAULT -> DesktopLaunchPlan(DesktopLaunchMode.SYSTEM_DEFAULT)
    DesktopStart.APP -> DesktopLaunchPlan(
        DesktopLaunchMode.LAUNCHER,
        primary = startApp?.takeIf { it.isNotBlank() },
    )
    DesktopStart.NONE -> {
        if (!appsMode) {
            DesktopLaunchPlan(DesktopLaunchMode.NONE)
        } else {
            val primary = appPrimary?.takeIf { it.isNotBlank() }
            if (primary == null) {
                DesktopLaunchPlan(DesktopLaunchMode.SYSTEM_DEFAULT)
            } else if (layout == DesktopAppsLayout.SPLIT) {
                val secondary = appSecondary?.takeIf { it.isNotBlank() }
                if (secondary != null) {
                    DesktopLaunchPlan(DesktopLaunchMode.APPS_SPLIT, primary, secondary)
                } else {
                    DesktopLaunchPlan(DesktopLaunchMode.APP, primary)
                }
            } else {
                DesktopLaunchPlan(DesktopLaunchMode.APP, primary)
            }
        }
    }
}

/**
 * Split-screen geometry in the frame's pixels: the left virtual display gets the first half,
 * the right display the rest. Touch coordinates from the frame are translated into the half.
 */
class DesktopSplitGeometry(val width: Int, val height: Int) {
    val leftWidth: Int = width / 2
    val rightWidth: Int = width - leftWidth

    fun slotAt(x: Float): Int = if (x < leftWidth) 0 else 1

    fun slotWidth(slot: Int): Int = if (slot == 0) leftWidth else rightWidth

    fun offset(slot: Int): Float = if (slot == 0) 0f else leftWidth.toFloat()

    fun localX(slot: Int, x: Float): Float =
        (x - offset(slot)).coerceIn(0f, slotWidth(slot).coerceAtLeast(0).toFloat())
}
