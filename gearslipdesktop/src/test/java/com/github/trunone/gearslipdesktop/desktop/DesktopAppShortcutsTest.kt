package com.github.trunone.gearslipdesktop.desktop

import com.github.trunone.gearslipdesktop.car.DesktopAppsLayout
import com.github.trunone.gearslipdesktop.car.DesktopStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopAppShortcutsTest {

    @Test
    fun `no shortcut notifications outside connected desktop apps mode`() {
        assertTrue(
            desktopAppShortcuts(
                connected = false,
                start = DesktopStart.NONE,
                appsMode = true,
                layout = DesktopAppsLayout.SPLIT,
                primary = "com.example/.Main",
                secondary = "com.example.two/.Main",
            ).isEmpty(),
        )
        assertTrue(
            desktopAppShortcuts(
                connected = true,
                start = DesktopStart.SYSTEM_DEFAULT,
                appsMode = true,
                layout = DesktopAppsLayout.SPLIT,
                primary = "com.example/.Main",
                secondary = "com.example.two/.Main",
            ).isEmpty(),
        )
        assertTrue(
            desktopAppShortcuts(
                connected = true,
                start = DesktopStart.APP,
                appsMode = true,
                layout = DesktopAppsLayout.SINGLE,
                primary = "com.example/.Main",
                secondary = null,
            ).isEmpty(),
        )
        assertTrue(
            desktopAppShortcuts(
                connected = true,
                start = DesktopStart.NONE,
                appsMode = false,
                layout = DesktopAppsLayout.SPLIT,
                primary = "com.example/.Main",
                secondary = "com.example.two/.Main",
            ).isEmpty(),
        )
    }

    @Test
    fun `full screen gets one shortcut even before an app is chosen`() {
        val chosen = desktopAppShortcuts(
            connected = true,
            start = DesktopStart.NONE,
            appsMode = true,
            layout = DesktopAppsLayout.SINGLE,
            primary = "com.example/.Main",
            secondary = "com.example.two/.Main",
        )
        assertEquals(listOf(DesktopAppShortcut(DesktopAppSlot.FULL, "com.example/.Main")), chosen)

        val empty = desktopAppShortcuts(
            connected = true,
            start = DesktopStart.NONE,
            appsMode = true,
            layout = DesktopAppsLayout.SINGLE,
            primary = "  ",
            secondary = null,
        )
        assertEquals(listOf(DesktopAppShortcut(DesktopAppSlot.FULL, null)), empty)
    }

    @Test
    fun `split screen gets separate left and right shortcuts`() {
        val both = desktopAppShortcuts(
            connected = true,
            start = DesktopStart.NONE,
            appsMode = true,
            layout = DesktopAppsLayout.SPLIT,
            primary = "com.example.map/.Main",
            secondary = "com.example.music/.Main",
        )
        assertEquals(
            listOf(
                DesktopAppShortcut(DesktopAppSlot.LEFT, "com.example.map/.Main"),
                DesktopAppShortcut(DesktopAppSlot.RIGHT, "com.example.music/.Main"),
            ),
            both,
        )

        val missingRight = desktopAppShortcuts(
            connected = true,
            start = DesktopStart.NONE,
            appsMode = true,
            layout = DesktopAppsLayout.SPLIT,
            primary = "com.example.map/.Main",
            secondary = "",
        )
        assertEquals(
            listOf(
                DesktopAppShortcut(DesktopAppSlot.LEFT, "com.example.map/.Main"),
                DesktopAppShortcut(DesktopAppSlot.RIGHT, null),
            ),
            missingRight,
        )
    }
}
