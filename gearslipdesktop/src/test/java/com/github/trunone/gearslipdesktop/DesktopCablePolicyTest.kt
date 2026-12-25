package com.github.trunone.gearslipdesktop

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopCablePolicyTest {
    @Test
    fun desktopModeDisablesTheCableWhateverItsSavedSwitch() {
        assertFalse(AppSettings.cableConnectionAllowed(desktopMode = true, cableEnabled = true))
        assertFalse(AppSettings.cableConnectionAllowed(desktopMode = true, cableEnabled = false))
    }

    @Test
    fun carUiModeKeepsTheSavedCableSwitch() {
        assertTrue(AppSettings.cableConnectionAllowed(desktopMode = false, cableEnabled = true))
        assertFalse(AppSettings.cableConnectionAllowed(desktopMode = false, cableEnabled = false))
    }
}
