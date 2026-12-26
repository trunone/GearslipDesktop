package com.github.trunone.gearslipdesktop.desktop

import android.content.Context
import com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup
import com.github.trunone.gearslipdesktop.shizuku.ShellBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The apps the driver used recently, for the top of the Choose app picker. Gearslip remembers the
 * apps it launched itself, so the section works without Shizuku; when Shizuku is running, the
 * shell's usage access adds the apps most recently opened anywhere on the phone.
 */
object RecentApps {

    private const val PREFS = "recent_apps"
    private const val KEY = "components"
    private const val MAX_LOCAL = 20
    private const val SHOWN = 8
    private const val SHIZUKU_TIMEOUT_MS = 5_000L

    /** Records [component] as the newest app Gearslip opened or chose. */
    fun record(context: Context, component: String?) {
        val chosen = component?.takeIf { it.isNotBlank() } ?: return
        val list = localComponents(context).toMutableList()
        list.remove(chosen)
        list.add(0, chosen)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, list.take(MAX_LOCAL).joinToString("\n"))
            .apply()
    }

    /** Apps Gearslip itself launched or picked, newest first. */
    fun localComponents(context: Context): List<String> =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "")
            .orEmpty()
            .split('\n')
            .filter { it.isNotBlank() }

    /**
     * Packages the phone used most recently, newest first, read by the Shizuku shell through its
     * usage access. Empty when Shizuku isn't running or doesn't answer in time.
     */
    suspend fun systemRecentPackages(context: Context): List<String> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        ShizukuSetup.refresh()
        if (ShizukuSetup.state.value != ShizukuSetup.State.READY) return@withContext emptyList()
        val latch = CountDownLatch(1)
        var packages: List<String> = emptyList()
        ShellBridge.acquire(app)
        try {
            ShellBridge.call { shell ->
                packages = runCatching { shell.recentPackages() }.getOrNull() ?: emptyList()
                latch.countDown()
            }
            if (!latch.await(SHIZUKU_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                com.github.trunone.gearslipdesktop.GearslipLog.w("recent apps: shell didn't answer in ${SHIZUKU_TIMEOUT_MS}ms")
                emptyList()
            } else {
                packages
            }
        } catch (_: InterruptedException) {
            emptyList()
        } finally {
            ShellBridge.release()
        }
    }

    /**
     * Merges Gearslip's own recent components with system recent packages (mapped to their
     * launchable components), keeping only apps in [knownComponents] and no duplicates.
     */
    fun merge(
        local: List<String>,
        recentPackages: List<String>,
        knownComponents: Set<String>,
        componentForPackage: Map<String, String>,
        limit: Int = SHOWN,
    ): List<String> {
        val out = LinkedHashSet<String>()
        for (component in local) if (component in knownComponents) out.add(component)
        for (pkg in recentPackages) {
            val component = componentForPackage[pkg] ?: continue
            if (component in knownComponents) out.add(component)
        }
        return out.take(limit)
    }
}
