package com.github.trunone.gearslipdesktop.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarModeTest {
    private val context = InMemoryContext()

    @Test
    fun oldDesktopFlagMigratesToCarMode() {
        CarSettings.init(context)
        assertEquals(CarMode.DESKTOP, CarSettings.carMode.value)
        assertTrue(CarSettings.desktopMode.value)
        assertFalse(CarSettings.testMode.value)

        context.stored["car_desktop_mode"] = "false"
        context.stored.remove("car_mode")
        CarSettings.init(context)
        assertEquals(CarMode.CAR_UI, CarSettings.carMode.value)
        assertFalse(CarSettings.desktopMode.value)
        assertFalse(CarSettings.testMode.value)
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
    fun testModePersistsAndTurnsOffNormalAudioPipes() {
        CarSettings.init(context)
        CarSettings.setCarMode(CarMode.TEST)
        assertEquals(CarMode.TEST, CarSettings.carMode.value)
        assertFalse(CarSettings.desktopMode.value)
        assertTrue(CarSettings.testMode.value)
        assertFalse(CarSettings.pipesNow)
        assertFalse(CarSettings.audioThroughShizuku())
        assertEquals(CarMode.TEST.name, context.stored["car_mode"])
        assertEquals("false", context.stored["car_desktop_mode"])

        CarSettings.init(context)
        assertEquals(CarMode.TEST, CarSettings.carMode.value)
        assertFalse(CarSettings.pipesNow)
    }

    @Test
    fun desktopModeSwitchStillWorksForExistingCallers() {
        CarSettings.init(context)
        CarSettings.setDesktopMode(false)
        assertEquals(CarMode.CAR_UI, CarSettings.carMode.value)
        CarSettings.setDesktopMode(true)
        assertEquals(CarMode.DESKTOP, CarSettings.carMode.value)
        assertTrue(CarSettings.desktopMode.value)
        assertFalse(CarSettings.testMode.value)
    }
}
