package com.github.trunone.gearslipdesktop.desktop

import com.github.trunone.gearslipdesktop.car.DesktopAppsLayout
import com.github.trunone.gearslipdesktop.car.DesktopStart

/** Which app choice a desktop shortcut notification opens. */
enum class DesktopAppSlot(val id: String) {
    FULL("full"),
    LEFT("left"),
    RIGHT("right");

    companion object {
        fun fromId(id: String?): DesktopAppSlot? = entries.firstOrNull { it.id == id }
    }
}

/** A notification tap asking GearslipDesktop to open one of the desktop app pickers. */
data class DesktopAppPickerRequest(val nonce: Long, val slot: DesktopAppSlot)

/** One shortcut notification: its picker slot and the currently chosen component, if any. */
data class DesktopAppShortcut(val slot: DesktopAppSlot, val component: String?)

/**
 * The shortcut notifications earned right now: none unless connected in Desktop mode with Apps
 * selected, one for Full screen, two (left and right) for Split screen.
 */
fun desktopAppShortcuts(
    connected: Boolean,
    start: DesktopStart,
    appsMode: Boolean,
    layout: DesktopAppsLayout,
    primary: String?,
    secondary: String?,
): List<DesktopAppShortcut> {
    if (!connected || start != DesktopStart.NONE || !appsMode) return emptyList()
    val main = primary?.takeIf { it.isNotBlank() }
    return if (layout == DesktopAppsLayout.SPLIT) {
        listOf(
            DesktopAppShortcut(DesktopAppSlot.LEFT, main),
            DesktopAppShortcut(DesktopAppSlot.RIGHT, secondary?.takeIf { it.isNotBlank() }),
        )
    } else {
        listOf(DesktopAppShortcut(DesktopAppSlot.FULL, main))
    }
}
