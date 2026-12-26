package com.github.trunone.gearslipdesktop.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopStartTest {
    private val context = InMemoryContext()

    @Test
    fun defaultsToTheSystemHome() {
        CarSettings.init(context)
        assertEquals(DesktopStart.SYSTEM_DEFAULT, CarSettings.desktopStart.value)
        assertNull(CarSettings.desktopStartApp.value)
    }

    @Test
    fun legacyNoneWithoutAppsBecomesPhoneLauncher() {
        context.stored["car_desktop_start"] = DesktopStart.NONE.name
        context.stored["car_desktop_apps_mode"] = "false"
        CarSettings.init(context)
        assertEquals(DesktopStart.SYSTEM_DEFAULT, CarSettings.desktopStart.value)
        assertEquals(DesktopStart.SYSTEM_DEFAULT.name, context.stored["car_desktop_start"])
    }

    @Test
    fun appsModeKeepsChosenLauncherAndReturningRestoresIt() {
        CarSettings.init(context)
        CarSettings.setDesktopStart(DesktopStart.APP, "com.example.launcher/com.example.launcher.Home")
        CarSettings.useDesktopApps()
        assertEquals(DesktopStart.NONE, CarSettings.desktopStart.value)
        assertEquals(true, CarSettings.desktopAppsMode.value)
        assertEquals("com.example.launcher/com.example.launcher.Home", CarSettings.desktopStartApp.value)

        CarSettings.useDesktopLauncher()
        assertEquals(DesktopStart.APP, CarSettings.desktopStart.value)
        assertEquals("com.example.launcher/com.example.launcher.Home", CarSettings.desktopStartApp.value)
    }

    @Test
    fun choosingTheDefaultLauncherForgetsTheSavedLauncher() {
        CarSettings.init(context)
        CarSettings.setDesktopStart(DesktopStart.APP, "com.example.launcher/com.example.launcher.Home")
        CarSettings.useDesktopApps()
        CarSettings.setDesktopStart(DesktopStart.SYSTEM_DEFAULT)
        assertNull(CarSettings.desktopStartApp.value)
        CarSettings.useDesktopLauncher()
        assertEquals(DesktopStart.SYSTEM_DEFAULT, CarSettings.desktopStart.value)
        assertNull(CarSettings.desktopStartApp.value)
    }

    @Test
    fun chosenAppNeedsAComponentAndSurvivesReinit() {
        CarSettings.init(context)
        CarSettings.setDesktopStart(DesktopStart.NONE)
        CarSettings.setDesktopStart(DesktopStart.APP, null)
        assertEquals(DesktopStart.NONE, CarSettings.desktopStart.value)
        assertNull(CarSettings.desktopStartApp.value)

        CarSettings.setDesktopStart(DesktopStart.APP, "com.example.launcher/com.example.launcher.Home")
        assertEquals(DesktopStart.APP, CarSettings.desktopStart.value)
        assertEquals("com.example.launcher/com.example.launcher.Home", CarSettings.desktopStartApp.value)

        CarSettings.init(context)
        assertEquals(DesktopStart.APP, CarSettings.desktopStart.value)
        assertEquals("com.example.launcher/com.example.launcher.Home", CarSettings.desktopStartApp.value)
    }

    @Test
    fun systemDefaultIgnoresAComponent() {
        CarSettings.init(context)
        CarSettings.setDesktopStart(DesktopStart.SYSTEM_DEFAULT, "com.example/.MainActivity")
        assertEquals(DesktopStart.SYSTEM_DEFAULT, CarSettings.desktopStart.value)
        assertNull(CarSettings.desktopStartApp.value)
    }

    @Test
    fun appsModeSettingsSurviveReinit() {
        CarSettings.init(context)
        assertEquals(false, CarSettings.desktopAppsMode.value)
        assertEquals(DesktopAppsLayout.SINGLE, CarSettings.desktopAppsLayout.value)
        assertNull(CarSettings.desktopAppsPrimary.value)
        assertNull(CarSettings.desktopAppsSecondary.value)

        CarSettings.setDesktopStart(DesktopStart.NONE)
        CarSettings.setDesktopAppsMode(true)
        CarSettings.setDesktopAppsLayout(DesktopAppsLayout.SPLIT)
        CarSettings.setDesktopAppsPrimary("com.example.map/.Main")
        CarSettings.setDesktopAppsSecondary("com.example.music/.Main")

        CarSettings.init(context)
        assertEquals(DesktopStart.NONE, CarSettings.desktopStart.value)
        assertEquals(true, CarSettings.desktopAppsMode.value)
        assertEquals(DesktopAppsLayout.SPLIT, CarSettings.desktopAppsLayout.value)
        assertEquals("com.example.map/.Main", CarSettings.desktopAppsPrimary.value)
        assertEquals("com.example.music/.Main", CarSettings.desktopAppsSecondary.value)
    }
}
