package com.github.trunone.gearslipdesktop.stats

import android.content.Context

/** Small device checks used by the phone UI; no tracking or network access. */
object DeviceInfo {
    /** GrapheneOS, told apart from stock Pixel firmware by its own setup app. */
    fun isGrapheneOs(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo("app.grapheneos.setupwizard", 0) }.isSuccess
}
