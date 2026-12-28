package com.github.trunone.gearslipdesktop.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarModeTest {
    private val context = InMemoryContext()

    @Test
    fun oldDesktopFlagMigratesToDashboardOrDesktop() {
        CarSettings.init(context)
        assertEquals(CarMode.DESKTOP, CarSettings.carMode.value)
        assertTrue(CarSettings.desktopMode.value)
        assertFalse(CarSettings.testMode.value)

        context.stored["car_desktop_mode"] = "false"
        context.stored.remove("car_mode")
        CarSettings.init(context)
        assertEquals(CarMode.DASHBOARD, CarSettings.carMode.value)
        assertFalse(CarSettings.desktopMode.value)
        assertFalse(CarSettings.testMode.value)
    }

    @Test
    fun savedCarUiModeMigratesToDashboard() {
        context.stored["car_mode"] = "CAR_UI"
        context.stored["car_desktop_mode"] = "false"
        CarSettings.init(context)
        assertEquals(CarMode.DASHBOARD, CarSettings.carMode.value)
        assertFalse(CarSettings.desktopMode.value)
        assertFalse(CarSettings.testMode.value)
        assertEquals(CarMode.DASHBOARD.name, context.stored["car_mode"])
    }

    @Test
    fun savedCarModeWinsOverOldFlag() {
        context.stored["car_desktop_mode"] = "true"
        context.stored["car_mode"] = CarMode.TEST.name
        CarSettings.init(context)
        assertEquals(CarMode.TEST, CarSettings.carMode.value)
        assertFalse(CarSettings.desktopMode.value)
        assertTrue(CarSettings.testMode.value)
    }

    @Test
    fun testModePersistsAndTurnsOffDesktopAndShizukuAudio() {
        CarSettings.init(context)
        CarSettings.setCarMode(CarMode.TEST)
        assertEquals(CarMode.TEST, CarSettings.carMode.value)
        assertFalse(CarSettings.desktopMode.value)
        assertTrue(CarSettings.testMode.value)
        assertFalse(CarSettings.audioThroughShizuku())
        assertEquals(CarMode.TEST.name, context.stored["car_mode"])
        assertEquals("false", context.stored["car_desktop_mode"])

        CarSettings.init(context)
        assertEquals(CarMode.TEST, CarSettings.carMode.value)
        assertFalse(CarSettings.audioThroughShizuku())
    }

    @Test
    fun turningTestModeOffRestoresThePreviousNormalMode() {
        CarSettings.init(context)
        CarSettings.setCarMode(CarMode.DASHBOARD)
        CarSettings.setTestMode(true)
        assertEquals(CarMode.TEST, CarSettings.carMode.value)
        assertTrue(CarSettings.testMode.value)

        CarSettings.setTestMode(false)
        assertEquals(CarMode.DASHBOARD, CarSettings.carMode.value)
        assertFalse(CarSettings.desktopMode.value)
        assertFalse(CarSettings.testMode.value)

        CarSettings.setCarMode(CarMode.DESKTOP)
        CarSettings.setTestMode(true)
        CarSettings.init(context)
        assertEquals(CarMode.TEST, CarSettings.carMode.value)
        CarSettings.setTestMode(false)
        assertEquals(CarMode.DESKTOP, CarSettings.carMode.value)
        assertTrue(CarSettings.desktopMode.value)
    }

    @Test
    fun choosingANormalModeExplicitlyLeavesTestMode() {
        CarSettings.init(context)
        CarSettings.setTestMode(true)
        CarSettings.setCarMode(CarMode.DASHBOARD)
        assertFalse(CarSettings.testMode.value)
        assertEquals(CarMode.DASHBOARD, CarSettings.carMode.value)
    }

    @Test
    fun onlyDesktopModeUsesShizukuAudio() {
        CarSettings.init(context)
        CarSettings.setCarMode(CarMode.DASHBOARD)
        assertFalse(CarSettings.audioThroughShizuku())
        CarSettings.setCarMode(CarMode.DESKTOP)
        assertTrue(CarSettings.audioThroughShizuku())
        CarSettings.setCarMode(CarMode.TEST)
        assertFalse(CarSettings.audioThroughShizuku())
    }

    @Test
    fun desktopModeSwitchStillWorksForExistingCallers() {
        CarSettings.init(context)
        CarSettings.setDesktopMode(false)
        assertEquals(CarMode.DASHBOARD, CarSettings.carMode.value)
        assertFalse(CarSettings.desktopMode.value)
        CarSettings.setDesktopMode(true)
        assertEquals(CarMode.DESKTOP, CarSettings.carMode.value)
        assertTrue(CarSettings.desktopMode.value)
        assertFalse(CarSettings.testMode.value)
    }

    @Test
    fun dashboardUnitsPersistAndChooseSpeedUnits() {
        CarSettings.init(context)
        CarSettings.setUnits(Units.IMPERIAL)
        assertTrue(CarSettings.imperial())
        CarSettings.init(context)
        assertEquals(Units.IMPERIAL, CarSettings.units.value)
        CarSettings.setUnits(Units.METRIC)
        assertFalse(CarSettings.imperial())
    }
}
