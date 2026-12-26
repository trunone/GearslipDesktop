package com.github.trunone.gearslipdesktop.desktop

import com.github.trunone.gearslipdesktop.car.DesktopAppsLayout
import com.github.trunone.gearslipdesktop.car.DesktopStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLayoutTest {
    @Test
    fun launcherChoiceWinsOverAppsMode() {
        val plan = planDesktopLaunch(
            start = DesktopStart.SYSTEM_DEFAULT,
            startApp = null,
            appsMode = true,
            layout = DesktopAppsLayout.SPLIT,
            appPrimary = "com.example/.Main",
            appSecondary = "com.example.two/.Main",
        )
        assertEquals(DesktopLaunchMode.SYSTEM_DEFAULT, plan.mode)
        assertFalse(plan.returnsHomeToApp)
    }

    @Test
    fun appsModeNeedsStartLauncherNone() {
        val off = planDesktopLaunch(
            DesktopStart.NONE, null, false, DesktopAppsLayout.SINGLE, "com.example/.Main", null,
        )
        assertEquals(DesktopLaunchMode.NONE, off.mode)

        val on = planDesktopLaunch(
            DesktopStart.NONE, null, true, DesktopAppsLayout.SINGLE, "com.example/.Main", null,
        )
        assertEquals(DesktopLaunchMode.APP, on.mode)
        assertEquals("com.example/.Main", on.primary)
        assertTrue(on.returnsHomeToApp)
    }

    @Test
    fun twoAppsUseTheirOwnDisplaySlots() {
        val plan = planDesktopLaunch(
            DesktopStart.NONE, null, true, DesktopAppsLayout.SPLIT,
            "com.example.map/.Main", "com.example.music/.Main",
        )
        assertEquals(DesktopLaunchMode.APPS_SPLIT, plan.mode)
        assertEquals("com.example.map/.Main", plan.primary)
        assertEquals("com.example.music/.Main", plan.secondary)
        assertTrue(plan.split)
        assertTrue(plan.returnsHomeToApp)
    }

    @Test
    fun splitWithoutSecondAppFallsBackToOneApp() {
        val plan = planDesktopLaunch(
            DesktopStart.NONE, null, true, DesktopAppsLayout.SPLIT, "com.example.map/.Main", null,
        )
        assertEquals(DesktopLaunchMode.APP, plan.mode)
        assertEquals("com.example.map/.Main", plan.primary)
        assertFalse(plan.split)
    }

    @Test
    fun appsModeWithoutFirstAppFallsBackToPhoneLauncher() {
        val plan = planDesktopLaunch(
            DesktopStart.NONE, null, true, DesktopAppsLayout.SPLIT, null, "com.example.music/.Main",
        )
        assertEquals(DesktopLaunchMode.SYSTEM_DEFAULT, plan.mode)
        assertFalse(plan.split)
        assertFalse(plan.returnsHomeToApp)
    }

    @Test
    fun resolvedPlansAreEqualWhenSwitchingDoesNotChangeTheCarScreen() {
        val launcher = planDesktopLaunch(
            DesktopStart.SYSTEM_DEFAULT, null, true, DesktopAppsLayout.SPLIT,
            "com.example/.Main", "com.example.two/.Main",
        )
        val same = planDesktopLaunch(
            DesktopStart.SYSTEM_DEFAULT, null, false, DesktopAppsLayout.SINGLE, null, null,
        )
        assertEquals(launcher, same)

        // Apps before an app is chosen falls back to the same default launcher: no switch needed.
        val appsNoApp = planDesktopLaunch(
            DesktopStart.NONE, null, true, DesktopAppsLayout.SPLIT, null, null,
        )
        assertEquals(launcher, appsNoApp)

        // Choosing an app changes the resolved plan, which triggers the live switch.
        val apps = planDesktopLaunch(
            DesktopStart.NONE, null, true, DesktopAppsLayout.SPLIT,
            "com.example/.Main", "com.example.two/.Main",
        )
        assertTrue(launcher != apps)
    }

    @Test
    fun chosenLauncherReturnsHomeToIt() {
        val plan = planDesktopLaunch(
            DesktopStart.APP, "com.example.launcher/.Home", false, DesktopAppsLayout.SINGLE, null, null,
        )
        assertEquals(DesktopLaunchMode.LAUNCHER, plan.mode)
        assertEquals("com.example.launcher/.Home", plan.primary)
        assertTrue(plan.returnsHomeToApp)

        val blank = planDesktopLaunch(
            DesktopStart.APP, null, false, DesktopAppsLayout.SINGLE, null, null,
        )
        assertEquals(DesktopLaunchMode.LAUNCHER, blank.mode)
        assertFalse(blank.returnsHomeToApp)
    }

    @Test
    fun splitGeometryHalvesTheFrameAndTranslatesTouch() {
        val geometry = DesktopSplitGeometry(1024, 600)
        assertEquals(512, geometry.leftWidth)
        assertEquals(512, geometry.rightWidth)
        assertEquals(0, geometry.slotAt(0f))
        assertEquals(0, geometry.slotAt(511.9f))
        assertEquals(1, geometry.slotAt(512f))
        assertEquals(1, geometry.slotAt(1023f))
        assertEquals(0f, geometry.localX(0, 0f))
        assertEquals(0f, geometry.localX(1, 512f))
        assertEquals(256f, geometry.localX(1, 768f))
        assertEquals(512f, geometry.localX(1, 1024f))
        assertEquals(512f, geometry.localX(0, 900f))
    }

    @Test
    fun oddWidthGivesTheExtraPixelToTheRightDisplay() {
        val geometry = DesktopSplitGeometry(1023, 600)
        assertEquals(511, geometry.leftWidth)
        assertEquals(512, geometry.rightWidth)
        assertEquals(1, geometry.slotAt(511f))
        assertEquals(0f, geometry.localX(1, 511f))
        assertEquals(512f, geometry.localX(1, 1023f))
    }
}
