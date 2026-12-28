package com.github.trunone.gearslipdesktop.shizuku

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import com.github.trunone.gearslipdesktop.GearslipLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import rikka.shizuku.Shizuku

/**
 * Desktop mode's one requirement on the phone: Shizuku running and GearslipDesktop allowed to
 * use it. Shizuku's shell user creates the desktop display and records the phone's sound for
 * the car. Everything else works without it.
 */
object ShizukuSetup {

    enum class State {
        /** Shizuku isn't installed. */
        MISSING,
        /** Installed, but its service isn't running. */
        STOPPED,
        /** Running, and GearslipDesktop hasn't been allowed to use it yet. */
        NEEDS_PERMISSION,
        /** Running and allowed. */
        READY,
    }

    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 125

    private val main = Handler(Looper.getMainLooper())
    private val log = GearslipLog.tagged("shizuku")

    private val _state = MutableStateFlow(State.MISSING)
    val state: StateFlow<State> = _state

    private var appContext: Context? = null
    /** Waiting on the driver's answer to Shizuku's permission dialog. */
    private var afterPermission: (() -> Unit)? = null

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener { refresh() }
        Shizuku.addRequestPermissionResultListener { code, result ->
            if (code != REQUEST_CODE) return@addRequestPermissionResultListener
            refresh()
            val next = afterPermission
            afterPermission = null
            if (result == PackageManager.PERMISSION_GRANTED) next?.invoke()
            else log.i("the driver didn't allow GearslipDesktop to use Shizuku")
        }
        refresh()
    }

    fun refresh() {
        val context = appContext ?: return
        val now = when {
            !installed(context) -> State.MISSING
            !runCatching { Shizuku.pingBinder() }.getOrDefault(false) -> State.STOPPED
            runCatching { Shizuku.checkSelfPermission() }.getOrDefault(PackageManager.PERMISSION_DENIED) !=
                PackageManager.PERMISSION_GRANTED -> State.NEEDS_PERMISSION
            else -> State.READY
        }
        if (now != _state.value) log.i("Shizuku is now ${now.name.lowercase().replace('_', ' ')}")
        _state.value = now
    }

    /** Asks Shizuku for permission if needed. */
    fun setUp() {
        refresh()
        if (_state.value == State.NEEDS_PERMISSION) {
            afterPermission = ::refresh
            runCatching { Shizuku.requestPermission(REQUEST_CODE) }
                .onFailure { log.e("could not ask Shizuku for permission", it) }
        }
    }

    /**
     * Opens the installed Shizuku app on the phone, so its service can be started or Gearslip
     * allowed. False when there is no app to open or Android refused the launch.
     */
    fun openApp(context: Context): Boolean {
        val launch = runCatching { context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE) }.getOrNull()
            ?: Intent(Intent.ACTION_MAIN).setClassName(SHIZUKU_PACKAGE, "moe.shizuku.manager.MainActivity")
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(launch) }
            .onFailure { log.w("couldn't open the Shizuku app: ${it.message}") }
            .isSuccess
    }

    private fun installed(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0) }.isSuccess
}
