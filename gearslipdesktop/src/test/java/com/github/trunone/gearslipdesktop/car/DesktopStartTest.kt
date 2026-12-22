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
    fun noneClearsAnyChosenApp() {
        CarSettings.init(context)
        CarSettings.setDesktopStart(DesktopStart.APP, "com.example/.MainActivity")
        CarSettings.setDesktopStart(DesktopStart.NONE)
        assertEquals(DesktopStart.NONE, CarSettings.desktopStart.value)
        assertNull(CarSettings.desktopStartApp.value)
        assertEquals("", context.stored["car_desktop_start_app"])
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
}
