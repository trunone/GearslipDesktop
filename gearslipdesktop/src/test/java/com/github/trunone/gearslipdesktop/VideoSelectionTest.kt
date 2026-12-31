package com.github.trunone.gearslipdesktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoSelectionTest {
    private val names = mapOf(1 to "800x480", 2 to "1280x720", 3 to "1920x1080")

    private fun pick(
        offered: List<Int>,
        preferred: String?,
        profile: String?,
    ) = chooseVideoConfigIndex(offered, { names[it] }, preferred, profile)

    @Test
    fun chosenCarOptionWinsOverTheVehicleProfile() {
        assertEquals(2, pick(listOf(1, 2), preferred = "1280x720", profile = "800x480"))
    }

    @Test
    fun profileIsUsedWhenTheChosenResolutionIsNotOffered() {
        assertEquals(1, pick(listOf(1, 2), preferred = "1920x1080", profile = "800x480"))
    }

    @Test
    fun noMatchFallsBackToAutomaticSelection() {
        assertNull(pick(listOf(1, 2), preferred = "1920x1080", profile = "2560x1440"))
        assertNull(pick(emptyList(), preferred = "1280x720", profile = "1280x720"))
    }
}
