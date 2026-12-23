package com.github.trunone.gearslipdesktop.desktop

import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup
import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopFallbackWarningTest {
    @Test
    fun eachShizukuStateHasItsOwnCarWarning() {
        assertEquals(R.string.car_desktop_fallback_missing, desktopFallbackWarning(ShizukuSetup.State.MISSING))
        assertEquals(R.string.car_desktop_fallback_stopped, desktopFallbackWarning(ShizukuSetup.State.STOPPED))
        assertEquals(R.string.car_desktop_fallback_permission, desktopFallbackWarning(ShizukuSetup.State.NEEDS_PERMISSION))
        assertEquals(R.string.car_desktop_fallback_failed, desktopFallbackWarning(ShizukuSetup.State.READY))
    }
}
