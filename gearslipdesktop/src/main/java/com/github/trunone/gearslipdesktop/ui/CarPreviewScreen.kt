package com.github.trunone.gearslipdesktop.ui

import com.github.trunone.gearslipdesktop.R
import androidx.compose.ui.res.stringResource
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.trunone.gearslipdesktop.BuildConfig
import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.ScreenProjector
import com.github.trunone.gearslipdesktop.TouchPoint
import com.github.trunone.gearslipdesktop.car.CarEnvironment
import com.github.trunone.gearslipdesktop.car.CarMode
import com.github.trunone.gearslipdesktop.car.CarSettings
import com.github.trunone.gearslipdesktop.dashboard.DashboardDemo
import com.github.trunone.gearslipdesktop.dashboard.DashboardScreen
import com.github.trunone.gearslipdesktop.desktop.DesktopDisplay
import com.github.trunone.gearslipdesktop.desktop.desktopDisplayDensity
import com.github.trunone.gearslipdesktop.desktop.desktopShizukuWarning
import com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup

/**
 * Shows the selected car screen on the phone using the same virtual-display pipeline the car gets.
 * Desktop mode previews the real streamed display; Dashboard previews respond to touches (tap
 * toggles Dashboard and GPS) and use simulated sensor/GPS data in debug builds and real data in
 * release builds; Test mode previews its static screen.
 */
@Composable
fun CarPreviewScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val frame by remember { CarEnvironment.frame.also { CarEnvironment.applyDensity() } }.collectAsStateWithLifecycle()
    val fullscreen = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val previewSize by CarSettings.previewSize.collectAsStateWithLifecycle()
    val custom by CarSettings.previewCustom.collectAsStateWithLifecycle()
    val (width, height, density) = previewFrame(context, frame, previewSize, custom)
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val desktopMode by CarSettings.desktopMode.collectAsStateWithLifecycle()
    val carMode by CarSettings.carMode.collectAsStateWithLifecycle()
    val testMode = carMode == CarMode.TEST

    val projector = if (desktopMode) null else rememberCarProjector(width, height, density, "gearslip-preview-${carMode.name}") {
        when {
            testMode -> ApiTestModeScreen()
            // Debug previews use a simulated sensor/GPS feed; release previews show the real
            // car/phone data (or its waiting states), never made-up readings.
            BuildConfig.DEBUG -> DashboardScreen(DashboardDemo.sample)
            else -> DashboardScreen()
        }
    }

    val frameContent: @Composable (Modifier) -> Unit = { modifier ->
        when {
            desktopMode -> DesktopPreviewFrame(width, height, density, modifier.aspectRatio(width.toFloat() / height))
            testMode -> Box(
                modifier.background(Color.Black).aspectRatio(width.toFloat() / height),
                contentAlignment = Alignment.Center,
            ) { ApiTestModeScreen() }
            projector != null -> CarFrame(projector, width, height, modifier.aspectRatio(width.toFloat() / height))
            else -> Box(modifier)
        }
    }

    if (fullscreen) {
        Fullscreen(width.toFloat() / height, onBack) { frameContent(Modifier) }
        return
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp)) {
            Text(
                "Car preview",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            val shownDensity = if (desktopMode) desktopDisplayDensity(density) else density
            val note = when {
                desktopMode -> "touches go to the desktop"
                testMode -> "Test mode screen"
                else -> "tap the preview to switch between Dashboard and GPS"
            }
            Text(
                "${width}x$height @ ${shownDensity}dpi - $note",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            frameContent(Modifier.padding(vertical = 12.dp).fillMaxWidth())
            Row { TextButton(onClick = onBack) { Text(stringResource(R.string.back)) } }
        }
    }
}
/**
 * Runs [content] on a virtual display [width] x [height] pixels big, the way the car gets it,
 * until it leaves the composition. [CarFrame] shows it.
 */
@Composable
internal fun rememberCarProjector(width: Int, height: Int, density: Int, name: String, content: @Composable () -> Unit): ScreenProjector {
    val context = LocalContext.current
    val projector = remember { ScreenProjector(context) }
    val latestContent by androidx.compose.runtime.rememberUpdatedState(content)
    DisposableEffect(width, height, density) {
        CarEnvironment.start(context)
        // No surface yet: the SurfaceView in CarFrame hands its own over once it exists, and the
        // display draws straight into it. Copying each frame into a Bitmap instead cost two
        // full-size allocations per frame on the main thread, and taps lagged with the size.
        // Drawn like a 30 fps car, the rate most cars ask for, so the preview costs what a drive does.
        projector.start(null, width, height, density, frameRate = PREVIEW_FPS, name = name) { latestContent() }
        onDispose {
            projector.stop()
        }
    }
    return projector
}

/**
 * The [projector]'s display through a SurfaceView, with touches scaled back to the frame's own
 * [width] x [height]. The car preview letterboxes it, or fills the screen with it.
 */
@Composable
internal fun CarFrame(projector: ScreenProjector, width: Int, height: Int, modifier: Modifier) {
    var viewSize by remember { mutableStateOf(0 to 0) }
    Box(
        modifier
            .background(Color.Black)
            .onSizeChanged { viewSize = it.width to it.height }
            .pointerInteropFilter { event ->
                val (viewWidth, viewHeight) = viewSize
                if (viewWidth > 0 && viewHeight > 0) {
                    projector.dispatchTouch(
                        event.actionMasked.toCarAction(),
                        event.actionIndex,
                        List(event.pointerCount) { i ->
                            TouchPoint(
                                event.getPointerId(i),
                                event.getX(i) * width / viewWidth,
                                event.getY(i) * height / viewHeight,
                            )
                        },
                    )
                }
                true
            },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.key(width, height) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { viewContext ->
                    android.view.SurfaceView(viewContext).apply {
                        // The car's own size; the compositor scales it to the view.
                        holder.setFixedSize(width, height)
                        holder.addCallback(object : android.view.SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: android.view.SurfaceHolder) =
                                projector.setSurface(holder.surface)

                            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, w: Int, h: Int) =
                                projector.setSurface(holder.surface)

                            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) =
                                projector.setSurface(null)
                        })
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * The desktop display (see [DesktopDisplay]) in the preview frame: a SurfaceView stands in for
 * the encoder's Surface, the Shizuku shell makes it a display with the phone's default launcher
 * on it, and touches are scaled to the frame and sent the way the car's are. Shows a note if the
 * display can't start, such as when Shizuku isn't running or allowed.
 */
@Composable
private fun DesktopPreviewFrame(width: Int, height: Int, density: Int, modifier: Modifier) {
    val context = LocalContext.current
    var viewSize by remember { mutableStateOf(0 to 0) }
    var surface by remember { mutableStateOf<android.view.Surface?>(null) }
    var display by remember { mutableStateOf<DesktopDisplay?>(null) }
    var failed by remember { mutableStateOf(false) }
    val shizuku by com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup.state.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup.refresh() }
    val warning = desktopShizukuWarning(shizuku)
    // The desktop display follows the density options the same way the car's own display does.
    val displayDensity = desktopDisplayDensity(density)

    // The display exists only while there is a surface to draw on and Shizuku can make one; when
    // Shizuku isn't ready, the warning below says what's missing instead of a blank frame.
    DisposableEffect(surface, warning, width, height, displayDensity) {
        val target = surface
        failed = false
        val next = if (target != null && warning == 0) DesktopDisplay(context).also { display = it } else null
        if (next != null && target != null) {
            next.start(target, width, height, displayDensity, onReady = {}, onFailed = { failed = true })
        }
        onDispose {
            next?.stop()
            if (display === next) display = null
        }
    }
    Box(
        modifier
            .background(Color.Black)
            .onSizeChanged { viewSize = it.width to it.height }
            .pointerInteropFilter { event ->
                val d = display ?: return@pointerInteropFilter true
                val (viewWidth, viewHeight) = viewSize
                if (viewWidth > 0 && viewHeight > 0) {
                    d.touch(
                        event.actionMasked.toCarAction(),
                        event.actionIndex,
                        List(event.pointerCount) { i ->
                            TouchPoint(
                                event.getPointerId(i),
                                event.getX(i) * width / viewWidth,
                                event.getY(i) * height / viewHeight,
                            )
                        },
                    )
                }
                true
            },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.key(width, height, density) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { viewContext ->
                    android.view.SurfaceView(viewContext).apply {
                        holder.setFixedSize(width, height)
                        holder.addCallback(object : android.view.SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                                surface = holder.surface
                            }

                            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, w: Int, h: Int) {
                                surface = holder.surface
                            }

                            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                                surface = null
                            }
                        })
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        when {
            warning != 0 -> Column(
                Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(warning),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                when (shizuku) {
                    ShizukuSetup.State.MISSING -> Button(
                        onClick = { GearslipLinks.open(context, "https://shizuku.rikka.app") },
                    ) { Text(stringResource(R.string.shizuku_get)) }
                    ShizukuSetup.State.STOPPED -> Button(
                        onClick = {
                            if (!ShizukuSetup.openApp(context)) GearslipLinks.open(context, "https://shizuku.rikka.app")
                        },
                    ) { Text(stringResource(R.string.shizuku_open)) }
                    ShizukuSetup.State.NEEDS_PERMISSION -> {
                        Button(onClick = { ShizukuSetup.setUp() }) { Text(stringResource(R.string.shizuku_set_up)) }
                        OpenShizukuButton()
                    }
                    ShizukuSetup.State.READY -> Unit
                }
            }
            failed -> Text(
                stringResource(R.string.native_app_failed),
                Modifier.padding(16.dp),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/**
 * Fills the phone screen with [content], centred and letterboxed.
 *
 * A car screen is wider than it is tall, so a portrait phone would waste most of its height on
 * one. This only shows once the phone is already turned sideways (the caller drives it off the
 * phone's own orientation), so there is no rotation left to force here - just the system bars to
 * hide while it's up and restore on the way out.
 */
@Composable
private fun Fullscreen(
    aspect: Float,
    onBack: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val activity = LocalContext.current.activity()

    DisposableEffect(activity) {
        if (activity == null) return@DisposableEffect onDispose { }

        val insets = WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        onDispose { insets.show(WindowInsetsCompat.Type.systemBars()) }
    }

    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        content()

        // The frame swallows every touch inside it, so leaving needs either the back gesture or
        // a button of its own. The button goes in the black beside the frame, never on it: over
        // the frame it covered the car's own buttons. A frame the screen's own shape leaves no
        // room, and then the back gesture is the way out.
        val frameWidth = minOf(maxWidth, maxHeight * aspect)
        val frameHeight = minOf(maxHeight, maxWidth / aspect)
        val room = 56.dp
        val corner = when {
            maxWidth - frameWidth >= room * 2 -> Alignment.BottomStart
            maxHeight - frameHeight >= room * 2 -> Alignment.TopStart
            else -> null
        }
        // Back leaves the preview, as the button beside the frame does.
        BackHandler { onBack() }
        if (corner != null) {
            FilledTonalIconButton(
                onClick = onBack,
                modifier = Modifier.align(corner).padding(8.dp),
            ) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.preview_leave))
            }
        }
    }
}

/** Compose hands out a themed wrapper, so the activity is a few unwraps down. */
private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** The actions [ScreenProjector.dispatchTouch] understands reach the car screen, second fingers included. */
private fun Int.toCarAction(): Int = when (this) {
    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE,
    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL,
    MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP,
    -> this
    else -> MotionEvent.ACTION_CANCEL
}

/**
 * Copies one frame out of the reader. The reader's rows are padded to a hardware-friendly
 * stride, so the copy is made at the padded width and then cropped back.
 */
/**
 * The size the preview draws at. The last car's frame by default; this device's whole screen,
 * for a head unit running Gearslip on its own (issue #12); or a size typed into Settings. The
 * two new ones get a car-like density: 160dpi for every 480 pixels of height.
 */
private fun previewFrame(
    context: android.content.Context,
    lastCar: CarEnvironment.Frame,
    size: com.github.trunone.gearslipdesktop.car.PreviewSize,
    custom: com.github.trunone.gearslipdesktop.car.ScreenSize?,
): Triple<Int, Int, Int> {
    fun carLike(w: Int, h: Int) = Triple(w, h, com.github.trunone.gearslipdesktop.car.CarSettings.effectiveDensity((160 * h / 480).coerceIn(120, 640)))
    return when (size) {
        com.github.trunone.gearslipdesktop.car.PreviewSize.LAST_CAR -> Triple(lastCar.width, lastCar.height, lastCar.densityDpi)
        com.github.trunone.gearslipdesktop.car.PreviewSize.CUSTOM ->
            custom?.let { carLike(it.width, it.height) } ?: Triple(lastCar.width, lastCar.height, lastCar.densityDpi)
        com.github.trunone.gearslipdesktop.car.PreviewSize.FILL -> {
            val bounds = context.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
            // Landscape, whichever way the device is held right now.
            carLike(maxOf(bounds.width(), bounds.height()) / 2 * 2, minOf(bounds.width(), bounds.height()) / 2 * 2)
        }
    }
}

private const val PREVIEW_FPS = 30
