package com.github.trunone.gearslipdesktop.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CarScreenOptionsTest {
    private val context = InMemoryContext()
    private val opt480 = CarScreenOption("800x480", 800, 480, 160)
    private val opt720 = CarScreenOption("1280x720", 1280, 720, 160)
    private val opt1080 = CarScreenOption("1920x1080", 1920, 1080, 240)

    @Before
    fun setUp() {
        CarSettings.init(context)
    }

    @Test
    fun freshInstallUsesTheCarsDefaultResolutionAndDpi() {
        assertNull(CarSettings.screenSize.value)
        assertNull(CarSettings.preferredResolution.value)
        assertEquals(CarSettings.DENSITY_FROM_CAR, CarSettings.carDensity.value)
        assertTrue(CarSettings.carScreenOptions.value.isEmpty())
    }

    @Test
    fun carOptionsAreAddedDeduplicatedAndPersisted() {
        CarSettings.rememberCarScreenOptions(
            listOf(opt720, opt480, opt720, CarScreenOption("bad", 1920, 1080, 999)),
        )
        assertEquals(listOf(opt480, opt720), CarSettings.carScreenOptions.value)

        CarSettings.rememberCarScreenOptions(listOf(opt1080, opt480))
        assertEquals(listOf(opt480, opt720, opt1080), CarSettings.carScreenOptions.value)

        CarSettings.init(context)
        assertEquals(listOf(opt480, opt720, opt1080), CarSettings.carScreenOptions.value)
    }

    @Test
    fun choosingACarOptionSetsItsResolutionAndDpi() {
        CarSettings.setManualScreen(ScreenSize(1280, 480), 220)
        CarSettings.setCarScreenOption(opt720)

        assertNull(CarSettings.screenSize.value)
        assertEquals("1280x720", CarSettings.preferredResolution.value)
        assertEquals(160, CarSettings.carDensity.value)

        CarSettings.init(context)
        assertNull(CarSettings.screenSize.value)
        assertEquals("1280x720", CarSettings.preferredResolution.value)
        assertEquals(160, CarSettings.carDensity.value)
    }

    @Test
    fun manualResolutionIncludesManualDpi() {
        CarSettings.setManualScreen(ScreenSize(1280, 480), 220)
        assertEquals(ScreenSize(1280, 480), CarSettings.screenSize.value)
        assertNull(CarSettings.preferredResolution.value)
        assertEquals(220, CarSettings.carDensity.value)

        CarSettings.setManualScreen(ScreenSize(1280, 480), 500)
        assertEquals(ScreenSize(1280, 480), CarSettings.screenSize.value)
        assertEquals(220, CarSettings.carDensity.value)

        CarSettings.init(context)
        assertEquals(ScreenSize(1280, 480), CarSettings.screenSize.value)
        assertEquals(220, CarSettings.carDensity.value)
    }

    @Test
    fun defaultChoiceClearsAllScreenOverrides() {
        CarSettings.setCarScreenOption(opt1080)
        CarSettings.useCarScreenDefault()

        assertNull(CarSettings.screenSize.value)
        assertNull(CarSettings.preferredResolution.value)
        assertEquals(CarSettings.DENSITY_FROM_CAR, CarSettings.carDensity.value)

        CarSettings.init(context)
        assertNull(CarSettings.screenSize.value)
        assertNull(CarSettings.preferredResolution.value)
        assertEquals(CarSettings.DENSITY_FROM_CAR, CarSettings.carDensity.value)
    }

    @Test
    fun touchScalingChoicePersists() {
        assertEquals(TouchScale.AUTO, CarSettings.touchScale.value)

        CarSettings.setTouchScale(TouchScale.SCALED)
        assertEquals(TouchScale.SCALED, CarSettings.touchScale.value)
        CarSettings.init(context)
        assertEquals(TouchScale.SCALED, CarSettings.touchScale.value)

        CarSettings.setTouchScale(TouchScale.AS_SENT)
        CarSettings.init(context)
        assertEquals(TouchScale.AS_SENT, CarSettings.touchScale.value)
    }
}
