package com.github.trunone.gearslipdesktop.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopAudioPolicyTest {
    @Test
    fun desktopModeAlwaysUsesShizuku() {
        assertEquals(CarSettings.AudioRoute.SHIZUKU, CarSettings.audioRouteFor(true, pipe = true, shizuku = false))
        assertEquals(CarSettings.AudioRoute.SHIZUKU, CarSettings.audioRouteFor(true, pipe = false, shizuku = false))
        assertEquals(CarSettings.AudioRoute.SHIZUKU, CarSettings.audioRouteFor(true, pipe = true, shizuku = true))
    }

    @Test
    fun carUiModeKeepsItsSavedRoute() {
        assertEquals(CarSettings.AudioRoute.BLUETOOTH, CarSettings.audioRouteFor(false, pipe = false, shizuku = false))
        assertEquals(CarSettings.AudioRoute.GEARSLIP, CarSettings.audioRouteFor(false, pipe = true, shizuku = false))
        assertEquals(CarSettings.AudioRoute.SHIZUKU, CarSettings.audioRouteFor(false, pipe = true, shizuku = true))
    }

    @Test
    fun desktopModeForcesShizukuWithoutChangingTheSavedCarUiRoute() {
        val context = InMemoryContext()
        context.stored["car_desktop_mode"] = "true"
        context.stored["car_pipe_audio"] = "false"
        context.stored["car_shizuku_audio"] = "false"
        CarSettings.init(context)
        assertTrue(CarSettings.pipesNow)
        assertTrue(CarSettings.audioThroughShizuku())
        assertEquals(CarSettings.AudioRoute.SHIZUKU, CarSettings.currentAudioRoute())
        assertFalse(CarSettings.pipeAudio.value)
        assertFalse(CarSettings.shizukuAudio.value)

        context.stored["car_desktop_mode"] = "false"
        context.stored.remove("car_mode")
        CarSettings.init(context)
        assertFalse(CarSettings.pipesNow)
        assertFalse(CarSettings.audioThroughShizuku())
        assertEquals(CarSettings.AudioRoute.BLUETOOTH, CarSettings.currentAudioRoute())
    }
}
