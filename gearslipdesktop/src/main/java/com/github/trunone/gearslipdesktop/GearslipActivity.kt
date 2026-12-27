package com.github.trunone.gearslipdesktop

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.lifecycle.lifecycleScope
import android.content.res.Configuration
import com.github.trunone.gearslipdesktop.audio.AudioCaptureService
import com.github.trunone.gearslipdesktop.audio.CarAudio
import com.github.trunone.gearslipdesktop.mirror.MirrorService
import com.github.trunone.gearslipdesktop.mirror.PhoneMirror
import com.github.trunone.gearslipdesktop.mirror.TouchRelayService
import com.github.trunone.gearslipdesktop.car.CarEnvironment
import com.github.trunone.gearslipdesktop.car.CarKeys
import com.github.trunone.gearslipdesktop.car.CarMode
import com.github.trunone.gearslipdesktop.car.CarSettings
import com.github.trunone.gearslipdesktop.car.CarUi
import com.github.trunone.gearslipdesktop.car.Prefetch
import com.github.trunone.gearslipdesktop.desktop.DesktopDisplay
import com.github.trunone.gearslipdesktop.desktop.DesktopLaunchPlan
import com.github.trunone.gearslipdesktop.desktop.DesktopModeFallbackScreen
import com.github.trunone.gearslipdesktop.desktop.desktopDisplayDensity
import com.github.trunone.gearslipdesktop.desktop.desktopFallbackWarning
import com.github.trunone.gearslipdesktop.desktop.planDesktopLaunch
import com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup
import com.github.trunone.gearslipdesktop.stats.UsageStats
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import com.github.trunone.gearslipdesktop.ui.ApiTestModeScreen
import com.github.trunone.gearslipdesktop.ui.GearslipApp
import com.github.trunone.gearslipdesktop.ui.GearslipTheme
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Hosts the phone UI and, for now, the car session itself.
 *
 * Launched by the system when the head unit switches the phone into accessory mode. The
 * session lives in this activity, so [android:configChanges] in the manifest keeps a
 * rotation or theme change from recreating it and dropping the connection.
 */
class GearslipActivity : ComponentActivity(), Projection {
    private companion object {
        const val ACTION_CABLE_PERMISSION = "com.github.trunone.gearslipdesktop.CABLE_PERMISSION"
        const val ACTION_DEBUG_INPUT = "com.github.trunone.gearslipdesktop.DEBUG_INPUT"
        const val ACTION_DEBUG_KEY = "com.github.trunone.gearslipdesktop.DEBUG_KEY"
        /** Cable first: how long a car seen over Bluetooth waits for a cable before going wireless. */
        const val CABLE_GRACE_MS = 6_000L
        /** How long the desktop display has to answer before the car UI is shown instead. */
        const val DESKTOP_START_TIMEOUT_MS = 20_000L
        /** Pause after releasing the old display(s) before claiming the car Surface for a new one. */
        const val DESKTOP_SWITCH_SETTLE_MS = 350L
    }

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())


    private var descriptor: ParcelFileDescriptor? = null
    /** The wireless session's socket, when the car came over Wi-Fi instead of USB. */
    private var wirelessSocket: java.net.Socket? = null
    private var runner: GearslipRunner? = null
    private var screenProjector: ScreenProjector? = null
    /** The streamed launcher display, when desktop mode has taken the car's screen. */
    private var desktop: DesktopDisplay? = null
    /** The resolved launcher/apps plan currently on the car screen, for live switching. */
    private var activeDesktopPlan: DesktopLaunchPlan? = null
    /** Main-thread poll while desktop mode's fallback screen waits for Shizuku to become ready. */
    private var desktopRetry: Runnable? = null
    /** Delayed start of the new desktop after the old display(s) were released for a live switch. */
    private var pendingDesktopStart: Runnable? = null
    private var worker: Thread? = null

    /** The encoder's input Surface, kept so the car's picture can be switched to the mirror. */
    private var surface: Surface? = null
    private var frameWidth = 0
    private var frameHeight = 0
    private var frameDensity = 0
    private var frameRate = 0

    /**
     * Screen capture always begins with a consent dialog, which only an activity can show -
     * so the car UI asks, and the request surfaces here on the phone.
     */
    private val captureConsent = registerForActivityResult(StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            MirrorService.start(this, result.resultCode, data)
        } else {
            GearslipLog.w("screen capture consent declined")
        }
    }

    /** Media audio needs the microphone permission (a platform rule for playback capture) first. */
    private val audioPermission = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) askAudioCapture()
        else if (!shouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO)) {
            // Refused twice: Android now says no without showing anything, so the phone must.
            GearslipLog.w("audio: record permission blocked - Android no longer asks")
            CarAudio.micBlocked()
            micBlockedNotice.value = true
        } else {
            GearslipLog.w("audio: record permission declined")
            CarAudio.denied()
        }
    }

    private val audioConsent = registerForActivityResult(StartActivityForResult()) { result ->
        val data = result.data
        if (CarSettings.desktopMode.value) {
            // Desktop mode is Shizuku-only; a stale playback-capture consent must not start capture.
            CarAudio.onDesktopModeChanged()
        } else if (result.resultCode == RESULT_OK && data != null) {
            AudioCaptureService.start(this, result.resultCode, data)
        } else {
            GearslipLog.w("audio: capture consent declined")
            CarAudio.denied()
            if (!CarSettings.audioChoiceAsked) offerBluetooth.value = true
        }
    }

    /** Raised when the microphone permission is blocked; see [MicBlockedDialog]. */
    private val micBlockedNotice = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Raised once, after the first "no" to the capture dialog; see [AudioChoiceDialog]. */
    private val offerBluetooth = kotlinx.coroutines.flow.MutableStateFlow(false)

    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == UsbManager.ACTION_USB_ACCESSORY_DETACHED) {
                GearslipLog.w("accessory detached")
                deferredAccessory = null
                // A wireless session has no accessory to lose; leave it running.
                if (wirelessSocket == null) closeAccessory("the cable was unplugged", goodbye = false)
            }
        }
    }

    /** A cable the car offered while wireless came first; opened if wireless gives up. */
    private var deferredAccessory: UsbAccessory? = null

    /** The last known car seen over Bluetooth, for falling back to wireless when the cable fails. */
    private var nearbyCar: String? = null

    /** Cable first: the wait for a cable before a car seen over Bluetooth goes wireless. */
    private var cableWait: Runnable? = null

    /** Android's answer to [requestCable]: open the cable if the driver allowed it. */
    private val cablePermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_CABLE_PERMISSION) return
            val accessory = intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
            if (accessory != null && intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                GearslipLog.i("cable: allowed")
                if (!cableBlocked("permission allowed")) start(accessory)
            } else {
                GearslipLog.w("cable: Android's dialog was declined")
            }
        }
    }

    /**
     * The cable isn't usable right now: desktop mode is wireless-only, or the driver switched the
     * cable off in Connection. Logs why and returns true so the caller leaves the USB accessory
     * alone (it can charge or go to another app).
     */
    private fun cableBlocked(where: String): Boolean {
        if (CarSettings.desktopMode.value) {
            GearslipLog.i("cable: $where - desktop mode connects wirelessly only")
            return true
        }
        if (!AppSettings.cableEnabled(this)) {
            GearslipLog.i("cable: $where - the cable is switched off")
            return true
        }
        return false
    }

    /**
     * Debug builds only: lets adb press the car's buttons without the head unit, through the same
     * path a real key event takes, e.g.
     * `adb shell am broadcast -a com.github.trunone.gearslipdesktop.DEBUG_KEY --ei keycode 85`.
     */
    private val debugKeyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!BuildConfig.DEBUG || intent?.action != ACTION_DEBUG_KEY) return
            if (intent.hasExtra("rotate")) {
                CarKeys.onRotate(intent.getIntExtra("rotate", 0))
                return
            }
            val keyCode = intent.getIntExtra("keycode", 0)
            if (keyCode == 0) return
            val longPress = intent.getBooleanExtra("longpress", false)
            if (intent.hasExtra("down")) {
                CarKeys.onKey(keyCode, intent.getBooleanExtra("down", true), longPress)
            } else {
                CarKeys.onKey(keyCode, true, longPress)
                CarKeys.onKey(keyCode, false, longPress)
            }
        }
    }

    /** Debug builds only: simulates car InputReports for the Touchscreen and buttons test page. */
    private val debugInputReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!BuildConfig.DEBUG || intent?.action != ACTION_DEBUG_INPUT) return
            val r = runner ?: return
            if (intent.hasExtra("touch_x")) {
                r.debugInputTouch(
                    intent.getIntExtra("touch_x", 0),
                    intent.getIntExtra("touch_y", 0),
                    intent.getIntExtra("touch_action", 0),
                    intent.getIntExtra("touch_id", 0),
                )
            } else if (intent.hasExtra("keycode")) {
                r.debugInputKey(
                    intent.getIntExtra("keycode", 0),
                    intent.getBooleanExtra("down", true),
                    intent.getBooleanExtra("long", false),
                )
            }
        }
    }

    /** Android's one-time "Allow" for a car to connect by itself; see [WirelessAuto]. */
    private var approvingCar: String? = null

    /** A Works with Gearslip badge link the phone opened; its app's page shows over Home. */
    private val badgeLink = kotlinx.coroutines.flow.MutableStateFlow<Uri?>(null)

    /** Whether the phone showed Gearslip when the car's intent arrived; see [stepAside]. */
    private var shownOnPhone = false
    private var stepAsideOnVideo = false
    private val carApproval = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val address = approvingCar ?: return@registerForActivityResult
        approvingCar = null
        if (result.resultCode == RESULT_OK) com.github.trunone.gearslipdesktop.wireless.WirelessAuto.approved(this, address)
        else com.github.trunone.gearslipdesktop.wireless.WirelessAuto.declined(this, address)
    }

    /** Setting Gearslip as the phone's caller ID and spam app - what lets it decline a ringing call. */
    private val callScreeningRole = registerForActivityResult(StartActivityForResult()) { result ->
        if (result.resultCode != RESULT_OK) GearslipLog.w("calls: call screening role declined")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Location, calendar, the phone/contacts group, and the microphone are asked for one at
        // a time by PermissionsSetupScreen instead of here, each only after the driver taps
        // Allow on a screen explaining what it is for. Firing them all from onCreate, unprompted,
        // is both a bad first impression and unreliable: Android does not consistently show more
        // than one system permission dialog fired back-to-back, which was silently dropping some.
        enableEdgeToEdge()

        GearslipLog.init(this)
        GearslipLog.installCrashHandler()
        GearslipLog.i("GearslipDesktop ready")
        com.github.trunone.gearslipdesktop.audio.AudioCaptureService.restoreSpeakerIfLeftMuted(this)
        com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup.init(this)
        com.github.trunone.gearslipdesktop.wireless.WirelessLink.onConnected = { socket ->
            runOnUiThread { startWireless(socket) }
        }
        com.github.trunone.gearslipdesktop.wireless.WirelessLink.sessionWaiting = { runner?.waitingForVersion == true }
        com.github.trunone.gearslipdesktop.wireless.WirelessLink.onGaveUp = { runOnUiThread { fallBackToCable() } }
        CableLink.connect = { runOnUiThread { connectCableByHand() } }
        com.github.trunone.gearslipdesktop.wireless.WirelessAuto.showApproval = { chooser, address ->
            runOnUiThread {
                approvingCar = address
                carApproval.launch(androidx.activity.result.IntentSenderRequest.Builder(chooser).build())
            }
        }
        CarSettings.init(this)
        watchDesktopStartChanges()
        CarInspection.init(this)
        // Before any car connects: CarServices only starts once the car shows Gearslip's screen,
        // and a car that waits to know the phone before it shows it would never hear (issue #43).
        com.github.trunone.gearslipdesktop.car.CarBluetooth.init(this)
        com.github.trunone.gearslipdesktop.browser.BrowserSettings.init(this)
        AppSettings.applyGearslipEnabled(this)
        // A capture that died without tidying up would leave notifications exposed to every
        // later screen share. Nothing is capturing if the service is not running, so undo it.
        if (!com.github.trunone.gearslipdesktop.audio.AudioCaptureService.running) {
            com.github.trunone.gearslipdesktop.audio.ScreenShareGuard.restore(this)
        }
        Prefetch.warm(this)
        CarEnvironment.setPhoneTheme(resources.configuration)

        setContent {
            GearslipTheme {
                GearslipApp(onDisconnect = { closeAccessory("Disconnect was pressed on the phone") }, onRequestCallScreening = ::requestCallScreeningRole)
                val offer by offerBluetooth.collectAsState()
                if (offer) {
                    fun close() {
                        CarSettings.markAudioChoiceAsked()
                        offerBluetooth.value = false
                    }
                    com.github.trunone.gearslipdesktop.ui.AudioChoiceDialog(
                        onUseBluetooth = {
                            CarSettings.setPipeAudio(false)
                            close()
                        },
                        onKeepAsking = ::close,
                    )
                }
                val link by badgeLink.collectAsState()
                com.github.trunone.gearslipdesktop.ui.rememberLinkedApp(link)?.let { page ->
                    com.github.trunone.gearslipdesktop.ui.AppPage(page, onDismiss = { badgeLink.value = null })
                }
                val micNotice by micBlockedNotice.collectAsState()
                if (micNotice) {
                    com.github.trunone.gearslipdesktop.ui.MicBlockedDialog(
                        onOpenSettings = {
                            micBlockedNotice.value = false
                            startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
                            )
                        },
                        onDismiss = { micBlockedNotice.value = false },
                    )
                }
            }
        }

        PhoneMirror.onStartRequested = { runOnUiThread { requestCapture() } }
        PhoneMirror.onTokenReady = { token -> runOnUiThread { showMirror(token) } }
        PhoneMirror.onEnded = { runOnUiThread { showCarUi() } }
        CarAudio.appContext = applicationContext
        CarAudio.onConsentRequested = { runOnUiThread { requestAudioCapture() } }

        registerReceiver(detachReceiver, IntentFilter(UsbManager.ACTION_USB_ACCESSORY_DETACHED), RECEIVER_NOT_EXPORTED)
        registerReceiver(cablePermissionReceiver, IntentFilter(ACTION_CABLE_PERMISSION), RECEIVER_NOT_EXPORTED)
        if (BuildConfig.DEBUG) registerReceiver(debugInputReceiver, IntentFilter(ACTION_DEBUG_INPUT), RECEIVER_EXPORTED)
        if (BuildConfig.DEBUG) registerReceiver(debugKeyReceiver, IntentFilter(ACTION_DEBUG_KEY), RECEIVER_EXPORTED)
        handleIntent(intent)
    }

    // The manifest opts out of recreation on uiMode changes, so a light/dark switch on the phone
    // arrives here, and the car UI follows it.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        CarEnvironment.setPhoneTheme(newConfig)
    }

    // Throttled inside Prefetch, so this only does work if the last run was a while ago.
    override fun onStart() {
        super.onStart()
        Prefetch.warm(this)
        UsageStats.onAppOpened(this)
        com.github.trunone.gearslipdesktop.update.UpdateChecker.onAppOpened(this)
        // Back from the app's settings with the microphone turned on: try car audio again.
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            CarAudio.micAllowed()
        }
    }

    override fun onResume() {
        super.onResume()
        shownOnPhone = true
    }

    override fun onStop() {
        super.onStop()
        shownOnPhone = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        com.github.trunone.gearslipdesktop.wireless.WirelessLink.onConnected = null
        com.github.trunone.gearslipdesktop.wireless.WirelessLink.sessionWaiting = null
        com.github.trunone.gearslipdesktop.wireless.WirelessLink.onGaveUp = null
        CableLink.connect = null
        cableWait?.let(mainHandler::removeCallbacks)
        cableWait = null
        com.github.trunone.gearslipdesktop.wireless.WirelessAuto.showApproval = null
        runCatching { unregisterReceiver(detachReceiver) }
        runCatching { unregisterReceiver(cablePermissionReceiver) }
        if (BuildConfig.DEBUG) runCatching { unregisterReceiver(debugInputReceiver) }
        if (BuildConfig.DEBUG) runCatching { unregisterReceiver(debugKeyReceiver) }
        PhoneMirror.onStartRequested = null
        PhoneMirror.onTokenReady = null
        PhoneMirror.onEnded = null
        CarAudio.onConsentRequested = null
        CarAudio.release()
        PhoneMirror.requestStop()
        stopDesktop()
        closeAccessory("GearslipDesktop's screen on the phone closed")
        GearslipLog.flush()
    }

    /** Launches the system dialog that offers Gearslip the call-screening role, if it isn't held already. */
    private fun requestCallScreeningRole() {
        val roleManager = getSystemService(android.app.role.RoleManager::class.java)
        if (roleManager == null || !roleManager.isRoleAvailable(android.app.role.RoleManager.ROLE_CALL_SCREENING)) {
            GearslipLog.w("calls: call screening role unavailable on this phone")
            return
        }
        if (roleManager.isRoleHeld(android.app.role.RoleManager.ROLE_CALL_SCREENING)) return
        runCatching {
            callScreeningRole.launch(roleManager.createRequestRoleIntent(android.app.role.RoleManager.ROLE_CALL_SCREENING))
        }.onFailure { GearslipLog.e("could not ask for the call screening role", it) }
    }

    // --- Media audio --------------------------------------------------------------------

    private fun requestAudioCapture() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            askAudioCapture()
        } else {
            audioPermission.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun askAudioCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        // The whole screen, so the dialog offers no app to pick: sharing one app brings that app
        // in front, and the capture service then starts from the background, where Android won't
        // let it claim the microphone for voice replies.
        val intent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        runCatching { audioConsent.launch(intent) }
            .onFailure {
                GearslipLog.e("could not ask for audio capture", it)
                CarAudio.denied()
            }
    }

    // --- Phone mirroring ----------------------------------------------------------------

    private fun requestCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        runCatching { captureConsent.launch(manager.createScreenCaptureIntent()) }
            .onFailure { GearslipLog.e("could not ask for screen capture", it) }
    }

    /** A Surface has a single producer, so our own display must go before the mirror arrives. */
    private fun showMirror(token: MediaProjection) {
        val target = surface ?: return
        stopDesktopRetry()
        screenProjector?.stop()
        screenProjector = null
        stopDesktop()
        PhoneMirror.begin(token, target, frameWidth, frameHeight, frameDensity)
        if (PhoneMirror.active.value) PhoneMirror.launchPending(this) else showCarUi()
    }

    /**
     * Draws the car's screen: the streamed desktop display when desktop mode is on, otherwise
     * Gearslip's car UI. Desktop mode never falls back to the car UI: when it can't start, the
     * car screen shows a warning on a plain dark screen instead.
     */
    private fun showCarUi() {
        val target = surface ?: return
        if (screenProjector != null || desktop != null) return
        stopDesktopRetry()
        when (CarSettings.carMode.value) {
            CarMode.DESKTOP -> startDesktop(target)
            CarMode.TEST -> startTestModeUi(target)
            CarMode.CAR_UI -> startCarUi(target)
        }
    }

    private fun startCarUi(target: Surface) {
        val projector = ScreenProjector(this).also { screenProjector = it }
        // The frame's density, not frameDensity: that stays the car's own, for the phone mirror.
        projector.start(target, frameWidth, frameHeight, CarEnvironment.frame.value.densityDpi, frameRate) { CarUi() }
    }

    /** Test mode's dummy car screen: keeps video focus and the session alive while the phone tests APIs. */
    private fun startTestModeUi(target: Surface) {
        val projector = ScreenProjector(this).also { screenProjector = it }
        projector.start(target, frameWidth, frameHeight, CarEnvironment.frame.value.densityDpi, frameRate) { ApiTestModeScreen() }
    }

    private fun resolveDesktopPlan(): DesktopLaunchPlan = planDesktopLaunch(
        start = CarSettings.desktopStart.value,
        startApp = CarSettings.desktopStartApp.value,
        appsMode = CarSettings.desktopAppsMode.value,
        layout = CarSettings.desktopAppsLayout.value,
        appPrimary = CarSettings.desktopAppsPrimary.value,
        appSecondary = CarSettings.desktopAppsSecondary.value,
    )

    /**
     * Launcher and Apps choices apply live while the car is connected: when the resolved plan
     * changes and a desktop is on screen, rebuild the desktop display on the same encoder Surface.
     * The car connection, media audio and guidance keep running.
     */
    private fun watchDesktopStartChanges() {
        lifecycleScope.launch {
            combine(
                CarSettings.desktopStart,
                CarSettings.desktopStartApp,
                CarSettings.desktopAppsMode,
                CarSettings.desktopAppsLayout,
                CarSettings.desktopAppsPrimary,
            ) { _, _, _, _, _ -> Unit }
                .combine(CarSettings.desktopAppsSecondary) { _, _ -> Unit }
                .collect {
                    if (!CarSettings.desktopMode.value) return@collect
                    val current = desktop ?: return@collect
                    val active = activeDesktopPlan ?: return@collect
                    val plan = resolveDesktopPlan()
                    if (plan == active) return@collect
                    val target = surface ?: return@collect
                    if (desktop !== current) return@collect
                    GearslipLog.i("desktop: start settings changed - switching desktop without reconnecting")
                    stopDesktop()
                    screenProjector?.stop()
                    screenProjector = null
                    // SurfaceFlinger drops the old virtual display's output connection a moment
                    // after release; starting the new display or EGL compositor before then can
                    // leave an EGL_BAD_SURFACE on the car's encoder Surface.
                    val targetSurface = target
                    val restart = Runnable {
                        pendingDesktopStart = null
                        if (surface === targetSurface && CarSettings.desktopMode.value &&
                            desktop == null && screenProjector == null && !PhoneMirror.active.value
                        ) {
                            startDesktop(targetSurface)
                        }
                    }
                    pendingDesktopStart = restart
                    mainHandler.postDelayed(restart, DESKTOP_SWITCH_SETTLE_MS)
                }
        }
    }

    private fun cancelPendingDesktopStart() {
        pendingDesktopStart?.let(mainHandler::removeCallbacks)
        pendingDesktopStart = null
    }

    /**
     * Tries the desktop display on the encoder's surface. When Shizuku isn't running and
     * allowed, a shell doesn't answer, or the launcher doesn't come up, the car screen gets the
     * fallback warning instead - never the car UI. Without Shizuku the fallback keeps checking
     * and starts desktop mode by itself as soon as Shizuku is ready.
     */
    private fun startDesktop(target: Surface, plan: DesktopLaunchPlan? = null) {
        cancelPendingDesktopStart()
        ShizukuSetup.refresh()
        val shizuku = ShizukuSetup.state.value
        if (shizuku != ShizukuSetup.State.READY) {
            GearslipLog.w("desktop: Shizuku is ${shizuku.name.lowercase()} - waiting for it without reconnecting")
            showDesktopFallback(target, waitingForShizuku = true)
            return
        }
        val launchPlan = plan ?: resolveDesktopPlan()
        val display = DesktopDisplay(this)
        desktop = display
        activeDesktopPlan = launchPlan
        val timer = Runnable {
            if (desktop === display) {
                GearslipLog.w("desktop: the shell didn't answer in time")
                desktop = null
                activeDesktopPlan = null
                CarKeys.desktopSink = null
                display.stop()
                desktopLaunchFailed(target)
            }
        }
        mainHandler.postDelayed(timer, DESKTOP_START_TIMEOUT_MS)
        display.start(
            target, frameWidth, frameHeight, desktopDisplayDensity(frameDensity),
            onReady = {
                mainHandler.removeCallbacks(timer)
                if (desktop === display) {
                    CarKeys.desktopSink = desktopKeySink
                    CarAudio.onShizukuReady()
                }
            },
            onFailed = {
                mainHandler.removeCallbacks(timer)
                if (desktop === display) {
                    desktop = null
                    activeDesktopPlan = null
                    CarKeys.desktopSink = null
                }
                GearslipLog.w("desktop: the launcher didn't come up")
                desktopLaunchFailed(target)
            },
            frameRate = frameRate,
            launchPlan = launchPlan,
        )
    }

    /** Desktop mode's display didn't come up: wait for Shizuku again if it went away, else say reconnect. */
    private fun desktopLaunchFailed(target: Surface) {
        ShizukuSetup.refresh()
        val shizuku = ShizukuSetup.state.value
        if (shizuku != ShizukuSetup.State.READY) {
            GearslipLog.w("desktop: Shizuku is ${shizuku.name.lowercase()} - waiting for it without reconnecting")
            showDesktopFallback(target, waitingForShizuku = true)
        } else {
            val message = getString(R.string.car_desktop_fallback_failed)
            GearslipLog.w("desktop: warning on the car screen: $message")
            showDesktopFallback(target, waitingForShizuku = false, message = message)
        }
    }

    /**
     * Desktop mode's car buttons become Android system events instead of acting on Gearslip's
     * car UI: media keys drive the phone's media session, voice opens the system assistant,
     * call keys go to Telecom, and Back, Home, D-pad, knob and the launcher keys stay on the
     * streamed display. Runs on the main thread, in the order the keys arrived.
     */
    private val desktopKeySink: (Int, Boolean, Boolean) -> Boolean = { keyCode, down, longPress ->
        mainHandler.post { handleDesktopKey(keyCode, down, longPress) }
        true
    }

    private fun handleDesktopKey(keyCode: Int, down: Boolean, longPress: Boolean) {
        val display = desktop?.takeIf { it.active } ?: return
        GearslipLog.i("desktop keys: keycode=$keyCode ${if (down) "down" else "up"}${if (longPress) " long" else ""}")
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_TAB, CarKeys.KEYCODE_SHIFT_TAB -> display.key(keyCode, down)
            KeyEvent.KEYCODE_HOME -> {
                // With a chosen start app (or Apps mode), Home returns to it on the active display.
                if (display.returnsHomeToApp) {
                    if (down) {
                        GearslipLog.i("desktop keys: returning to the start app")
                        display.openStartApp()
                    }
                } else {
                    display.key(KeyEvent.KEYCODE_HOME, down)
                }
            }
            KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_VOICE_ASSIST ->
                display.systemKey(KeyEvent.KEYCODE_VOICE_ASSIST, down)
            CarKeys.KEYCODE_MEDIA -> if (down) {
                GearslipLog.i("desktop keys: opening the music app")
                display.openMusic()
            }
            CarKeys.KEYCODE_TEL -> if (down) {
                GearslipLog.i("desktop keys: opening the dialer")
                display.openDialer()
            }
            CarKeys.KEYCODE_NAVIGATION -> if (down) {
                GearslipLog.i("desktop keys: opening navigation")
                display.openNavigation()
            }
            // Knob turns arrive as relative events and go through onRotate.
            CarKeys.KEYCODE_ROTARY_CONTROLLER -> Unit
            else -> display.systemKey(keyCode, down)
        }
    }

    /**
     * Desktop mode's fallback screen: the warning takes the whole car screen on a plain dark
     * background, with no Gearslip car UI behind it. Waiting for Shizuku reads Shizuku's live
     * state so the message changes as the driver installs, starts or allows it; once ready the
     * poll in [watchShizukuForDesktop] starts desktop mode without reconnecting.
     */
    private fun showDesktopFallback(target: Surface, waitingForShizuku: Boolean, message: String = "") {
        if (!waitingForShizuku) GearslipLog.w("desktop: warning on the car screen: $message")
        val projector = ScreenProjector(this).also { screenProjector = it }
        projector.start(target, frameWidth, frameHeight, CarEnvironment.frame.value.densityDpi, frameRate) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val shizuku by ShizukuSetup.state.collectAsState()
            val title = if (waitingForShizuku) {
                stringResource(R.string.desktop_fallback_waiting_title)
            } else {
                stringResource(R.string.desktop_fallback_title)
            }
            val body = if (waitingForShizuku) {
                if (shizuku == ShizukuSetup.State.READY) stringResource(R.string.desktop_fallback_starting)
                else stringResource(desktopFallbackWarning(shizuku))
            } else {
                message
            }
            var actionLabel: String? = null
            var action: (() -> Unit)? = null
            when (shizuku) {
                ShizukuSetup.State.MISSING -> {
                    actionLabel = stringResource(R.string.shizuku_get)
                    action = { com.github.trunone.gearslipdesktop.ui.GearslipLinks.open(context, "https://shizuku.rikka.app") }
                }
                ShizukuSetup.State.STOPPED, ShizukuSetup.State.NEEDS_PERMISSION -> {
                    actionLabel = stringResource(R.string.shizuku_open)
                    action = {
                        if (!ShizukuSetup.openApp(context)) {
                            com.github.trunone.gearslipdesktop.ui.GearslipLinks.open(context, "https://shizuku.rikka.app")
                        }
                    }
                }
                ShizukuSetup.State.READY -> Unit
            }
            DesktopModeFallbackScreen(
                title = title,
                message = body,
                actionLabel = actionLabel,
                onAction = action,
            )
        }
        if (waitingForShizuku) watchShizukuForDesktop()
    }

    /** Checks Shizuku once a second while the fallback screen waits; starts desktop once ready. */
    private fun watchShizukuForDesktop() {
        if (desktopRetry != null) return
        val check = object : Runnable {
            override fun run() {
                if (desktopRetry !== this) return
                val target = surface
                if (target == null || desktop != null || screenProjector == null || !CarSettings.desktopMode.value) {
                    desktopRetry = null
                    return
                }
                ShizukuSetup.refresh()
                if (ShizukuSetup.state.value == ShizukuSetup.State.READY) {
                    desktopRetry = null
                    // The fallback screen was drawing into the encoder surface; desktop takes it over.
                    screenProjector?.stop()
                    screenProjector = null
                    GearslipLog.i("desktop: Shizuku is ready - starting desktop mode without reconnecting")
                    startDesktop(target)
                    return
                }
                mainHandler.postDelayed(this, 1000)
            }
        }
        desktopRetry = check
        mainHandler.postDelayed(check, 1000)
    }

    private fun stopDesktopRetry() {
        desktopRetry?.let(mainHandler::removeCallbacks)
        desktopRetry = null
    }

    /** Ends the desktop display, if any, freeing the shell's display and its encoder surface. */
    private fun stopDesktop() {
        stopDesktopRetry()
        cancelPendingDesktopStart()
        CarKeys.desktopSink = null
        activeDesktopPlan = null
        val display = desktop ?: return
        desktop = null
        display.stop()
    }

    /**
     * Sends a head-unit touch to the phone. Anything landing on the mirror's letterbox padding
     * maps to nothing on the phone and is dropped rather than clamped onto a screen edge.
     */
    private fun relayTouch(action: Int, x: Float, y: Float) {
        val point = PhoneMirror.mapToPhone(this, x, y)
        if (point == null) {
            // The letterbox bars belong to no window, which makes them a safe way back: a tap
            // on the padding leaves the mirror and returns the car to Gearslip's own UI.
            if (action == MotionEvent.ACTION_UP) PhoneMirror.requestStop()
            return
        }
        val relay = TouchRelayService.instance ?: return
        when (action) {
            MotionEvent.ACTION_DOWN -> relay.down(point.x, point.y)
            MotionEvent.ACTION_MOVE -> relay.move(point.x, point.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> relay.up(point.x, point.y)
        }
    }

    private fun handleIntent(intent: Intent?) {
        intent?.data?.takeIf { intent.action == Intent.ACTION_VIEW && com.github.trunone.gearslipdesktop.ui.WorksWith.isBadgeLink(it) }?.let {
            badgeLink.value = it
            return
        }
        // Debug builds only: opens the audio choice for a look, without turning down a real prompt.
        if (BuildConfig.DEBUG && intent?.getBooleanExtra("show_audio_choice", false) == true) offerBluetooth.value = true
        if (intent?.action == com.github.trunone.gearslipdesktop.wireless.WirelessAuto.ACTION_CAR_NEARBY) {
            stepAsideOnVideo = !shownOnPhone
            connectToNearbyCar(intent.getStringExtra(com.github.trunone.gearslipdesktop.wireless.WirelessAuto.EXTRA_ADDRESS))
            return
        }
        if (intent?.action != UsbManager.ACTION_USB_ACCESSORY_ATTACHED) return
        // Switched off in Settings: the system shouldn't route the car here at all, but if it
        // does, leave the accessory alone.
        if (!AppSettings.gearslipEnabled(this)) {
            GearslipLog.i("accessory attached, but GearslipDesktop is switched off - not connecting")
            return
        }
        val accessory = intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
        if (accessory == null) {
            GearslipLog.e("attach intent carried no accessory")
            SessionStatus.failed("Accessory missing", "The system reported a USB attach but did not include the accessory.")
            return
        }
        // Any app can send this activity an attach intent naming an accessory it made up, which
        // would end the session that's running: only the accessory that's plugged in counts.
        if (!pluggedIn(accessory)) {
            GearslipLog.w("attach intent named an accessory that isn't plugged in - ignored")
            return
        }
        if (cableBlocked("accessory attached")) return
        GearslipLog.i("accessory attached by the system")
        if (AppSettings.connectionOrder(this) == AppSettings.ConnectionOrder.WIRELESS_FIRST && wirelessActive()) {
            GearslipLog.i("wireless comes first and is on it - holding the cable back")
            deferredAccessory = accessory
            return
        }
        stepAsideOnVideo = !shownOnPhone
        // The attach intent usually carries the permission with it, but not always: on some
        // phones (a Samsung on Android 17, #169) a re-attach delivered to the running activity
        // comes without it, so ask Android then instead of assuming.
        openCable(accessory)
    }

    /** A wireless session, or its start-up, is under way. */
    private fun wirelessActive(): Boolean =
        wirelessSocket != null || com.github.trunone.gearslipdesktop.wireless.WirelessLink.busy

    /**
     * [accessory] is the one plugged in, compared by what it says it is: [UsbAccessory.equals]
     * also reads the serial number, which Android only gives an app it has given the accessory.
     */
    private fun pluggedIn(accessory: UsbAccessory): Boolean {
        val attached = CableLink.attached(this) ?: return false
        return attached.manufacturer == accessory.manufacturer && attached.model == accessory.model &&
            attached.version == accessory.version && attached.description == accessory.description &&
            attached.uri == accessory.uri
    }

    /** Wireless gave up before reaching the car: use the cable if there is one. */
    private fun fallBackToCable() {
        if (!AppSettings.gearslipEnabled(this)) return
        if (cableBlocked("wireless gave up - not falling back to the cable")) return
        if (descriptor != null || wirelessSocket != null) return
        val accessory = deferredAccessory ?: CableLink.attached(this) ?: return
        deferredAccessory = null
        GearslipLog.i("wireless gave up - trying the cable")
        openCable(accessory)
    }

    /** Home's Connect with cable. */
    private fun connectCableByHand() {
        if (!AppSettings.gearslipEnabled(this)) return
        if (cableBlocked("connecting by hand")) return
        val accessory = deferredAccessory ?: CableLink.attached(this)
        if (accessory == null) {
            GearslipLog.w("cable: nothing is plugged in")
            return
        }
        deferredAccessory = null
        GearslipLog.i("cable: connecting by hand")
        openCable(accessory)
    }

    /** Opens [accessory], first asking Android when the car didn't hand it over itself. */
    private fun openCable(accessory: UsbAccessory) {
        if (cableBlocked("opening the accessory")) return
        val manager = getSystemService(UsbManager::class.java)
        if (manager.hasPermission(accessory)) {
            start(accessory)
            return
        }
        GearslipLog.i("cable: asking Android for the car's USB connection")
        val reply = android.app.PendingIntent.getBroadcast(
            this,
            0,
            Intent(ACTION_CABLE_PERMISSION).setPackage(packageName),
            android.app.PendingIntent.FLAG_MUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.requestPermission(accessory, reply)
    }

    /** A known car came up over Bluetooth: connect wirelessly, unless USB or another try is already on it. */
    private fun connectToNearbyCar(address: String?) {
        if (address == null) return
        if (!AppSettings.gearslipEnabled(this)) {
            GearslipLog.i("auto-connect: GearslipDesktop is switched off - not connecting")
            return
        }
        nearbyCar = address
        if (!AppSettings.wirelessAutoConnect(this)) {
            GearslipLog.i("auto-connect: wireless auto-connect is off - leaving the car's Bluetooth alone")
            return
        }
        if (descriptor != null) {
            GearslipLog.i("auto-connect: the car is on USB already - staying on USB")
            return
        }
        // Cable first: give a cable the car may be bringing up a moment to show, and take it if it
        // does. Desktop mode is wireless-only, so it skips the cable and its wait entirely.
        if (CarSettings.desktopMode.value) {
            GearslipLog.i("auto-connect: desktop mode connects wirelessly only - skipping the cable")
            connectWireless(address)
            return
        }
        if (AppSettings.connectionOrder(this) == AppSettings.ConnectionOrder.CABLE_FIRST && AppSettings.cableEnabled(this)) {
            CableLink.attached(this)?.let { cable ->
                GearslipLog.i("auto-connect: cable first, and one is plugged in - using it")
                openCable(cable)
                return
            }
            cableWait?.let(mainHandler::removeCallbacks)
            val wait = Runnable {
                cableWait = null
                connectWireless(address)
            }
            cableWait = wait
            GearslipLog.i("auto-connect: cable first - waiting ${CABLE_GRACE_MS / 1000} s for one")
            mainHandler.postDelayed(wait, CABLE_GRACE_MS)
            return
        }
        connectWireless(address)
    }

    /** The wireless half of [connectToNearbyCar], also reached after the cable-first wait. */
    private fun connectWireless(address: String) {
        if (descriptor != null) {
            GearslipLog.i("auto-connect: the car is on USB already - staying on USB")
            return
        }
        // Only a session that's still running counts. One the car ended (a ByeBye, a dropped
        // network) leaves its runner behind, since only Gearslip ending a session clears it, and
        // that used to make every later auto-connect quietly do nothing.
        if (worker?.isAlive == true || com.github.trunone.gearslipdesktop.wireless.WirelessLink.busy) {
            GearslipLog.i("auto-connect: a session is already running")
            return
        }
        if (runner != null) closeAccessory("a wireless connection takes over", stopWireless = false)
        if (checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            GearslipLog.w("auto-connect: needs the Nearby devices permission")
            return
        }
        val adapter = getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
        val device = adapter?.let { runCatching { it.getRemoteDevice(address) }.getOrNull() }
        if (device == null) {
            GearslipLog.w("auto-connect: Bluetooth couldn't hand over the car")
            return
        }
        GearslipLog.i("auto-connect: connecting")
        com.github.trunone.gearslipdesktop.wireless.WirelessLink.start(this, device)
    }

    private fun start(accessory: UsbAccessory) {
        if (!AppSettings.gearslipEnabled(this)) {
            GearslipLog.i("cable: GearslipDesktop is switched off - not starting a cable session")
            return
        }
        if (cableBlocked("starting the cable session")) return
        // A fresh ATTACHED intent means the system wants a new session, whatever state the old
        // one is in - closing first guarantees openAccessory() below never fights a descriptor
        // this same process forgot to release. The old worker thread often isn't alive by this
        // point anyway (its read loop already died when the head unit dropped the transport),
        // but the accessory it opened was never explicitly closed, which is what actually blocks
        // a re-open - a dead thread does not release the file descriptor on its own.
        // The cable is here, so a cable-first wait for it is over.
        cableWait?.let(mainHandler::removeCallbacks)
        cableWait = null
        closeAccessory("a new cable connection replaces it")
        describe(accessory)

        val manager = getSystemService(UsbManager::class.java)
        val pfd = try {
            manager.openAccessory(accessory)
        } catch (e: SecurityException) {
            GearslipLog.e("openAccessory refused - Android hasn't given GearslipDesktop the car's USB connection", e)
            SessionStatus.failed("USB permission missing", "Android didn't let GearslipDesktop open the car's USB connection. Unplug the cable and plug it in again, then allow GearslipDesktop when asked.")
            return
        } catch (e: IllegalArgumentException) {
            // AOSP's answer for an accessory that isn't the one plugged in, or one already gone.
            GearslipLog.e("openAccessory refused - that accessory isn't plugged in", e)
            SessionStatus.failed("Accessory unavailable", "GearslipDesktop couldn't open the car's USB connection. Unplug the cable and plug it in again.")
            return
        }
        if (pfd == null) {
            GearslipLog.e("openAccessory returned null - the session was claimed by someone else")
            SessionStatus.failed("Accessory unavailable", "Another app claimed the USB accessory before GearslipDesktop could open it.")
            // The cable didn't work out; a known car nearby can still go wireless.
            nearbyCar?.takeIf { AppSettings.wirelessAutoConnect(this) }?.let {
                GearslipLog.i("cable failed - trying wireless")
                connectWireless(it)
            }
            return
        }
        descriptor = pfd

        val runner = GearslipRunner(
            input = FileInputStream(pfd.fileDescriptor),
            output = FileOutputStream(pfd.fileDescriptor),
            identityProvider = { CertProvider.load(this) },
            projection = this,
            vehicleProfileFor = { info -> VehicleProfiles.find(VehicleProfiles.load(this), info) },
            phoneIcons = { PhoneIcons.pngs(this) },
            onServiceDiscovery = { CarInspection.record(applicationContext, it, wireless = false) },
            standaloneTestMode = CarSettings.testMode.value,
        )
        this.runner = runner
        worker = Thread { runner.run() }.apply { name = "gearslip"; start() }
        holdLocation()
    }

    /** A wireless session: the same runner, on the socket [WirelessLink] opened to the car. */
    private fun startWireless(socket: java.net.Socket) {
        closeAccessory("a wireless connection replaces it", stopWireless = false)
        if (!AppSettings.gearslipEnabled(this)) {
            GearslipLog.i("wireless: GearslipDesktop is switched off - not connecting")
            runCatching { socket.close() }
            return
        }
        GearslipLog.i("wireless: starting a session over Wi-Fi to ${socket.inetAddress?.hostAddress}:${socket.port}")
        wirelessSocket = socket
        val runner = GearslipRunner(
            input = socket.getInputStream(),
            output = socket.getOutputStream(),
            identityProvider = { CertProvider.load(this) },
            projection = this,
            vehicleProfileFor = { info -> VehicleProfiles.find(VehicleProfiles.load(this), info) },
            wireless = true,
            phoneIcons = { PhoneIcons.pngs(this) },
            onServiceDiscovery = { CarInspection.record(applicationContext, it, wireless = true) },
            standaloneTestMode = CarSettings.testMode.value,
        )
        this.runner = runner
        worker = Thread { runner.run() }.apply { name = "gearslip"; start() }
        holdLocation()
    }

    /** Whether this session holds [com.github.trunone.gearslipdesktop.host.LocationKeepAlive]. */
    private var holdingLocation = false

    /**
     * Android lets a foreground service started from the background use location only in the few
     * seconds after one of the app's screens opens. The car just opened this one, so take the
     * location service now: a map bound later, with the phone already locked, got no position.
     */
    private fun holdLocation() {
        if (holdingLocation) return
        holdingLocation = true
        com.github.trunone.gearslipdesktop.host.LocationKeepAlive.acquire(this) {}
    }

    private fun describe(accessory: UsbAccessory) {
        GearslipLog.i("accessory: manufacturer=${accessory.manufacturer} model=${accessory.model}")
        GearslipLog.i("           version=${accessory.version} description=${accessory.description}")
    }

    /**
     * Ends the session, wired or wireless, for [why], which goes to the log. [goodbye] tells a car
     * still in the session first (see [GearslipRunner.stop]); [stopWireless] also drops the car's
     * Bluetooth and Wi-Fi.
     */
    private fun closeAccessory(why: String, goodbye: Boolean = true, stopWireless: Boolean = true) {
        runner?.stop(why, goodbye)
        SessionReport.print()
        runCatching { descriptor?.close() }
        descriptor = null
        runCatching { wirelessSocket?.close() }
        wirelessSocket = null
        if (stopWireless) com.github.trunone.gearslipdesktop.wireless.WirelessLink.stop(this)
        runner = null
        if (holdingLocation) {
            holdingLocation = false
            com.github.trunone.gearslipdesktop.host.LocationKeepAlive.release(this)
        }
    }

    // --- Projection ---------------------------------------------------------------------

    /**
     * The car opens Gearslip on the phone, since Android hands a USB car only to an activity and
     * auto-connect has to start one too. Once the car's screen is up, go back to whatever the
     * phone showed, as Home would; the session carries on as it does with the phone locked. A
     * question for the driver keeps Gearslip in front, and so does the phone already showing it.
     */
    private fun stepAside() {
        stepAsideOnVideo = false
        if (offerBluetooth.value || micBlockedNotice.value || approvingCar != null) return
        // Test mode is driven from the phone's API test pages, so Gearslip stays in front there.
        if (CarSettings.carMode.value == CarMode.TEST) {
            GearslipLog.i("test mode - keeping GearslipDesktop on the phone for the API test pages")
            return
        }
        GearslipLog.i("the car's screen is up - moving GearslipDesktop off the phone's screen")
        moveTaskToBack(true)
    }

    override fun onSurfaceReady(surface: Surface, width: Int, height: Int, densityDpi: Int, frameRate: Int) {
        runOnUiThread {
            this.surface = surface
            frameWidth = width
            frameHeight = height
            frameDensity = densityDpi
            this.frameRate = frameRate
            CarEnvironment.frameRate = frameRate
            CarEnvironment.setDisplay(width, height, densityDpi)
            CarEnvironment.start(this)
            showCarUi()
            if (stepAsideOnVideo) stepAside()
            CarKeys.focusSink = { code, down ->
                runOnUiThread {
                    val display = desktop
                    if (display != null && display.active) display.key(code, down) else screenProjector?.dispatchKey(code, down)
                }
            }
        }
    }

    override fun onTouch(action: Int, actionIndex: Int, points: List<TouchPoint>) {
        // To the front of the main thread's queue: a touch waiting behind other work is lag the
        // driver feels, while the work it jumps ahead of can wait a frame.
        mainHandler.postAtFrontOfQueue {
            val display = desktop
            // Mirroring drives one phone touch at a time, so it follows the first finger only.
            if (PhoneMirror.active.value) points.firstOrNull()?.let { relayTouch(action, it.x, it.y) }
            else if (display != null && display.active) display.touch(action, actionIndex, points)
            else screenProjector?.dispatchTouch(action, actionIndex, points)
        }
    }

    override fun onStill() {
        screenProjector?.redraw()
    }

    override fun onProjectionStopped() {
        // Before the car UI goes, while the media connection is still up.
        com.github.trunone.gearslipdesktop.car.CarServices.pausePhoneMedia()
        runOnUiThread {
            PhoneMirror.requestStop()
            CarKeys.focusSink = null
            stopDesktop()
            screenProjector?.stop()
            screenProjector = null
            surface = null
            CarEnvironment.stop()
        }
    }
}
