package com.github.trunone.gearslipdesktop.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.trunone.gearslipdesktop.AppSettings
import com.github.trunone.gearslipdesktop.BuildConfig
import com.github.trunone.gearslipdesktop.CertProvider
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.car.CarMode
import com.github.trunone.gearslipdesktop.car.CarSettings
import com.github.trunone.gearslipdesktop.update.UpdateChecker

private val LOCATION = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

/** What Gearslip itself needs to find and talk to the car. */
private fun nearbyPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_CONNECT)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.NEARBY_WIFI_DEVICES)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) add(Manifest.permission.ACCESS_FINE_LOCATION)
}.toTypedArray()

private fun allowed(context: Context, vararg permissions: String) =
    permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

private fun hasNotificationAccess(context: Context) =
    NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

/** Android Auto's package, when it's installed and still switched on. */
private fun activeAndroidAuto(context: Context): String? = runCatching {
    val pkg = "com.google.android.projection.gearhead"
    val info = context.packageManager.getApplicationInfo(pkg, 0)
    if (info.enabled) pkg else null
}.getOrNull()

/** The steps a first drive needs, in the order the footer counts them. */
private enum class Needed { CERT, ANDROID_AUTO, LOCATION }

/** Setup's pages, in order. */
private enum class Page(val title: Int) {
    MODE(R.string.setup_page_mode),
    CERT(R.string.setup_page_cert),
    PERMISSIONS(R.string.setup_page_permissions),
    SETTINGS(R.string.setup_page_settings),
}

/**
 * The page setup was on. Kept here rather than in saved state: getting a certificate swaps setup
 * out for its own screen, and coming back should land on the same page.
 */
private var lastPage = Page.MODE

/**
 * First-run setup over four pages: the certificate, permissions, audio, and app settings.
 * Next always works, so no page blocks the way, and the footer counts the steps a first drive still
 * needs. Each step checks itself again whenever the app comes back to the front, so a permission
 * granted in Android's own settings ticks off here too.
 */
@Composable
fun SetupChecklistScreen(onOpenCertSetup: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val c = introColors()

    // Bumped on every return to the front and after each permission answer, to re-read the steps.
    var tick by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val permissionAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        tick++
    }
    val ask = { permissions: Array<String> -> permissionAsk.launch(permissions) }

    var page by remember { mutableStateOf(lastPage) }
    fun go(to: Page) {
        page = to
        lastPage = to
    }

    val carMode by CarSettings.carMode.collectAsState()
    // Re-read on each tick; the reads are cheap system lookups.
    val hasCert = remember(tick) { CertProvider.hasAnyCert(context) }
    val androidAuto = remember(tick) { activeAndroidAuto(context) }
    val location = remember(tick) { allowed(context, *LOCATION) }
    val phoneStatus = remember(tick) { allowed(context, Manifest.permission.READ_PHONE_STATE) }
    val statusAccess = remember(tick) { hasNotificationAccess(context) }
    val needed = buildList {
        if (!hasCert) add(Needed.CERT)
        if (androidAuto != null) add(Needed.ANDROID_AUTO)
        if (carMode == CarMode.DASHBOARD && !location) add(Needed.LOCATION)
    }
    val next = needed.firstOrNull()

    val openAndroidAuto = {
        androidAuto?.let {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", it, null)))
        }
        Unit
    }

    fun finish() {
        lastPage = Page.MODE
        AppSettings.setSeenPermissionsSetup(context)
        if (!CertProvider.hasAnyCert(context)) AppSettings.setSkippedCertSetup(context)
        onDone()
    }

    val previous = Page.entries.getOrNull(page.ordinal - 1)
    val following = Page.entries.getOrNull(page.ordinal + 1)
    BackHandler(enabled = previous != null) { previous?.let(::go) }

    // A fresh scroll for each page, so the next one opens at its top.
    val scroll = key(page) { rememberScrollState() }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding()) {
        // The header stays put: the page's name, and how far through setup this is, top right.
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(page.title), color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            PageBar(c, page.ordinal, Page.entries.size)
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(page) {
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (page) {
                    Page.MODE -> ModePage()
                    Page.CERT -> CertPage(c, hasCert, androidAuto == null, next, onOpenCertSetup, openAndroidAuto)
                    Page.PERMISSIONS -> PermissionsPage(c, tick, location, phoneStatus, statusAccess, next, ask, carMode)
                    Page.SETTINGS -> SettingsPage(c, tick) { tick++ }
                }
                Spacer(Modifier.height(8.dp))
            }
            }
            // Shadows where the page runs under the header or the footer, so there's plainly more
            // to scroll to.
            if (scroll.canScrollBackward) ScrollShadow(Modifier.align(Alignment.TopCenter), fromTop = true)
            if (scroll.canScrollForward) ScrollShadow(Modifier.align(Alignment.BottomCenter), fromTop = false)
        }

        // The footer, always in view: Next, and Back or Skip. Skip passes over this one page; on the
        // last page there is nothing left to skip to, so Done ends setup.
        PagerFooter(
            if (following != null) stringResource(R.string.guide_next) else stringResource(R.string.guide_done),
            onNext = { if (following != null) go(following) else finish() },
            onBack = previous?.let { { go(it) } },
            onSkip = following?.let { { go(it) } },
        )
    }
}

/**
 * The footer of a paged screen, always in view: the main button, and Back and Skip under it.
 * Setup and the release intro share it, so both move the same way.
 */
@Composable
internal fun PagerFooter(nextLabel: String, onNext: () -> Unit, onBack: (() -> Unit)?, onSkip: (() -> Unit)?) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(onClick = onNext, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(nextLabel, style = MaterialTheme.typography.titleMedium)
        }
        if (onBack != null || onSkip != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onBack != null) OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.guide_back))
                }
                if (onSkip != null) OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.setup_skip))
                }
            }
        }
    }
}

/** A dark fade at one edge of the page, darkest at the edge, over whatever has scrolled under it. */
@Composable
internal fun ScrollShadow(modifier: Modifier, fromTop: Boolean) {
    val edge = Color.Black.copy(alpha = 0.45f)
    Box(
        modifier.fillMaxWidth().height(28.dp).background(
            Brush.verticalGradient(if (fromTop) listOf(edge, Color.Transparent) else listOf(Color.Transparent, edge)),
        ),
    )
}

/** A short row of bars, one per page, lit up to the page shown, with "2 of 4" beside it. */
@Composable
internal fun PageBar(c: IntroColors, current: Int, count: Int) {
    // Narrower bars when there are many pages, so the row leaves room for the page's name.
    val bar = if (count > 5) 10.dp else 18.dp
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(count) {
                Box(
                    Modifier.size(width = bar, height = 6.dp).clip(RoundedCornerShape(50))
                        .background(if (it <= current) c.primary else c.outline.copy(alpha = 0.4f)),
                )
            }
        }
        Text(stringResource(R.string.setup_page_of, current + 1, count), color = c.onVariant, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * Which screen the car gets: the sensor Dashboard or desktop mode streaming the phone's own
 * screen and apps. Choosing one saves it at once and the rest of setup only asks for that
 * mode's needs. Test mode is turned on from Car > More.
 */
@Composable
private fun ModePage() {
    val carMode by CarSettings.carMode.collectAsState()
    Text(
        stringResource(R.string.setup_mode_body),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
    if (carMode == CarMode.TEST) {
        Text(
            stringResource(R.string.car_screen_mode_test_on),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
    AudioCard(
        stringResource(R.string.car_screen_mode_dashboard), null,
        stringResource(R.string.setup_mode_dashboard_body),
        selected = carMode == CarMode.DASHBOARD,
        enabled = carMode != CarMode.TEST,
    ) { CarSettings.setCarMode(CarMode.DASHBOARD) }
    AudioCard(
        stringResource(R.string.car_desktop_mode), null,
        stringResource(R.string.setup_mode_desktop_body),
        selected = carMode == CarMode.DESKTOP,
        enabled = carMode != CarMode.TEST,
    ) { CarSettings.setCarMode(CarMode.DESKTOP) }
    if (carMode == CarMode.DESKTOP) DesktopModeShizukuWarning()
}

/** The certificate, and Android Auto out of the way: what a car needs to talk to Gearslip at all. */
@Composable
private fun CertPage(
    c: IntroColors, hasCert: Boolean, androidAutoOff: Boolean, next: Needed?,
    onOpenCertSetup: () -> Unit, openAndroidAuto: () -> Unit,
) {
    GroupLabel(c, stringResource(R.string.setup_for_drive), first = true)
    Step(
        c, done = hasCert, current = next == Needed.CERT,
        title = stringResource(R.string.setup_cert_title),
        doneLine = stringResource(R.string.setup_cert_done),
        body = stringResource(R.string.setup_cert_body),
        action = stringResource(R.string.setup_cert_action) to onOpenCertSetup,
    )
    Step(
        c, done = androidAutoOff, current = next == Needed.ANDROID_AUTO,
        title = stringResource(R.string.guide_android_auto_title).removeSuffix("."),
        doneLine = stringResource(R.string.setup_aa_done),
        body = stringResource(R.string.guide_android_auto_body),
        action = stringResource(R.string.guide_open_android_auto) to openAndroidAuto,
    )
    Spacer(Modifier.height(12.dp))
    Notice(c)
}

/** What connecting and the Dashboard's phone-GPS fallback need from the phone. */
@Composable
private fun PermissionsPage(
    c: IntroColors, tick: Int, location: Boolean, phoneStatus: Boolean, statusAccess: Boolean,
    next: Needed?, ask: (Array<String>) -> Unit, carMode: CarMode,
) {
    val context = LocalContext.current
    val notifications = remember(tick) { allowed(context, Manifest.permission.POST_NOTIFICATIONS) }
    val nearby = remember(tick) { allowed(context, *nearbyPermissions()) }
    val allowedLine = stringResource(R.string.setup_allowed)
    val done = stringResource(R.string.setup_done)
    val allow = stringResource(R.string.guide_allow)

    GroupLabel(c, stringResource(R.string.setup_for_drive), first = true)
    Step(
        c, done = nearby, current = false,
        title = stringResource(R.string.perm_nearby), doneLine = allowedLine,
        body = stringResource(R.string.perm_nearby_why), action = allow to { ask(nearbyPermissions()) },
    )
    if (carMode == CarMode.DASHBOARD) {
        Step(
            c, done = location, current = next == Needed.LOCATION,
            title = stringResource(R.string.guide_location_title).removeSuffix("."), doneLine = allowedLine,
            body = stringResource(R.string.guide_location_body), action = allow to { ask(LOCATION) },
        )
    }

    GroupLabel(c, stringResource(R.string.setup_extras))
    Text(stringResource(R.string.setup_more_note), color = c.onVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 4.dp))
    Step(
        c, notifications, false, stringResource(R.string.guide_notifications_title).removeSuffix("."), done,
        stringResource(R.string.guide_notifications_body),
        allow to { ask(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) },
    )
    Step(
        c, phoneStatus, false, stringResource(R.string.perm_phone_status), done,
        stringResource(R.string.perm_phone_status_why),
        allow to { ask(arrayOf(Manifest.permission.READ_PHONE_STATE)) },
    )
    Step(
        c, statusAccess, false, stringResource(R.string.perm_status_access), done,
        stringResource(R.string.perm_status_access_why),
        stringResource(R.string.perm_allow) to {
            runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        },
    )
    if (carMode == CarMode.DESKTOP) {
        val shizukuState by com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup.state.collectAsState()
        Step(
            c, shizukuState == com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup.State.READY, false,
            stringResource(R.string.guide_audio_desktop_title).removeSuffix("."), null,
            stringResource(R.string.guide_audio_desktop_body),
        ) {
            ShizukuGrantButton()
        }
    }
}

/** What Gearslip fetches: how it looks for updates. */
@Composable
private fun SettingsPage(c: IntroColors, tick: Int, onChange: () -> Unit) {
    val context = LocalContext.current
    val updates = remember(tick) { UpdateChecker.modeChosen(context) }
    Step(
        c, updates, false, stringResource(R.string.settings_updates), doneLine = null,
        stringResource(R.string.setup_updates_body),
        wide = { UpdateModeChoices(offSub = R.string.setup_update_off_sub, cards = true, onChange = onChange) },
    )
}

/** A group's heading, in the same style as the "Car" heading on the home screen. */
@Composable
private fun GroupLabel(c: IntroColors, text: String, first: Boolean = false) {
    Text(
        text, color = MaterialTheme.colorScheme.onBackground,
        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp, top = if (first) 0.dp else 16.dp, bottom = 4.dp),
    )
}

/** The small print, in one quiet card: Gearslip is unofficial, and comes with no warranty. */
@Composable
private fun Notice(c: IntroColors) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), MaterialTheme.shapes.extraLarge)
            .padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = c.onVariant, modifier = Modifier.size(24.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.guide_safety_body), color = c.onVariant, style = MaterialTheme.typography.bodyMedium)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(stringResource(R.string.setup_disclaimer), color = c.onVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * One step: a round tick, its title, and either a short "done" line or what it's for with its
 * button. The step to do now is outlined. A done step can still be opened to change it. [wide]
 * goes under the rest at the card's full width, for choices that would sit lopsided indented.
 */
@Composable
private fun Step(
    c: IntroColors,
    done: Boolean,
    current: Boolean,
    title: String,
    doneLine: String?,
    body: CharSequence,
    action: Pair<String, () -> Unit>? = null,
    wide: (@Composable () -> Unit)? = null,
    content: (@Composable () -> Unit)? = null,
) {
    var opened by rememberSaveable(title) { mutableStateOf(false) }
    val expanded = !done || opened || doneLine == null
    val shape = MaterialTheme.shapes.extraLarge
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (current) Modifier.border(BorderStroke(2.dp, c.primary), shape) else Modifier)
            .clickable(enabled = done && doneLine != null) { opened = !opened }
            .animateContentSize()
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier.size(30.dp).clip(CircleShape)
                    .then(if (done) Modifier.background(c.primary) else Modifier.border(BorderStroke(2.dp, c.outline), CircleShape)),
                contentAlignment = Alignment.Center,
            ) { if (done) Icon(Icons.Filled.Check, null, tint = c.onPrimary, modifier = Modifier.size(20.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, color = c.onSurface, style = MaterialTheme.typography.bodyLarge)
                if (done && doneLine != null && !opened) {
                    Text(doneLine, color = c.onVariant, style = MaterialTheme.typography.bodyMedium)
                    return@Column
                }
                if (!expanded) return@Column
                Text(
                    body as? androidx.compose.ui.text.AnnotatedString ?: androidx.compose.ui.text.AnnotatedString(body.toString()),
                    color = c.onVariant, style = MaterialTheme.typography.bodyMedium,
                )
                content?.invoke()
                if (action != null && !done) {
                    FilledTonalButton(onClick = action.second, modifier = Modifier.padding(top = 4.dp).heightIn(min = 44.dp)) {
                        Text(action.first)
                    }
                }
            }
        }
        if (expanded) wide?.invoke()
    }
}

