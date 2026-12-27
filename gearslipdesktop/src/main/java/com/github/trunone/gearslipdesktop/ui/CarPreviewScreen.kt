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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.ScreenProjector
import com.github.trunone.gearslipdesktop.TouchPoint
import com.github.trunone.gearslipdesktop.car.CarEnvironment
import com.github.trunone.gearslipdesktop.car.CarUi
import com.github.trunone.gearslipdesktop.desktop.DesktopDisplay
import com.github.trunone.gearslipdesktop.desktop.desktopDisplayDensity
import com.github.trunone.gearslipdesktop.desktop.desktopShizukuWarning
import com.github.trunone.gearslipdesktop.shizuku.ShizukuSetup

/**
 * Runs the real car UI on the bench and shows it on the phone.
 *
 * This is the same pipeline the car gets - a VirtualDisplay hosting a Presentation, driven by
 * the same [ScreenProjector] and fed the same touches - with a SurfaceView standing in for the
 * H.264 encoder. That matters for anything composited rather than drawn by Compose, such as the
 * SurfaceView a templated app draws its map into: if it appears here, it will reach the car.
 *
 * Debug affordance only. Nothing in the car session path goes through this screen.
 */
@Composable
fun CarPreviewScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val frame by remember { CarEnvironment.frame.also { CarEnvironment.applyDensity() } }.collectAsStateWithLifecycle()
    // Tied to how the phone itself is held, not a button: turn it sideways and the preview goes
    // fullscreen, turn it back and the phone's own chrome (the Back/title above the frame) returns.
    val fullscreen = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val previewSize by com.github.trunone.gearslipdesktop.car.CarSettings.previewSize.collectAsStateWithLifecycle()
    val custom by com.github.trunone.gearslipdesktop.car.CarSettings.previewCustom.collectAsStateWithLifecycle()
    val (width, height, density) = previewFrame(context, frame, previewSize, custom)

    // The preview is something to watch, like a map on a dash mount, so the phone stays awake on
    // it. Only here: the flag goes with this screen, and every other screen sleeps as usual.
    val view = androidx.compose.ui.platform.LocalView.current
    // Set during composition, before the car UI below warms the forecast.
    remember { com.github.trunone.gearslipdesktop.car.Weather.previewOpen = true }
    DisposableEffect(Unit) {
        onDispose { com.github.trunone.gearslipdesktop.car.Weather.previewOpen = false }
    }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // A launcher already shows the car UI on this screen, and two of it can't run at once.
    val launcher by com.github.trunone.gearslipdesktop.car.LauncherMode.active.collectAsStateWithLifecycle()
    // With desktop mode on, the car gets the streamed launcher display instead of the car UI, so
    // the preview shows that (see [DesktopPreviewFrame]) rather than a car UI the car won't get.
    val desktopMode by com.github.trunone.gearslipdesktop.car.CarSettings.desktopMode.collectAsStateWithLifecycle()
    val testMode by com.github.trunone.gearslipdesktop.car.CarSettings.testMode.collectAsStateWithLifecycle()

    // Held here, not in the frame, so turning the phone between the two layouts keeps the car UI running.
    val projector = if (launcher || desktopMode || testMode) null else rememberCarProjector(width, height, density, "gearslip-preview") {
        CompositionLocalProvider(com.github.trunone.gearslipdesktop.car.LocalCarPreview provides true) { CarUi() }
    }

    // The frame is drawn the same way in both layouts; only what surrounds it differs.
    val frameContent: @Composable (Modifier) -> Unit = { modifier ->
        when {
            testMode -> Box(
                modifier.background(Color.Black).aspectRatio(width.toFloat() / height),
                contentAlignment = Alignment.Center,
            ) { ApiTestModeScreen() }
            launcher -> Text(stringResource(R.string.preview_is_home), modifier)
            desktopMode -> DesktopPreviewFrame(width, height, density, modifier.aspectRatio(width.toFloat() / height))
            projector == null -> Text(stringResource(R.string.preview_is_home), modifier)
            else -> CarFrame(projector, width, height, modifier.aspectRatio(width.toFloat() / height))
        }
    }

    if (fullscreen) {
        Fullscreen(width.toFloat() / height, onBack) {
            // No fillMax here: left to the bounds alone, aspectRatio takes the whole width or the
            // whole height, whichever the car's shape allows, and the rest stays black.
            frameContent(Modifier)
        }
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
            val touchesGoTo = when {
                desktopMode -> "the desktop"
                testMode -> "the test screen"
                else -> "the car UI"
            }
            Text(
                "${width}x$height @ ${shownDensity}dpi - touches go to $touchesGoTo",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            frameContent(Modifier.padding(vertical = 12.dp).fillMaxWidth())

            Row {
                TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            }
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
        CarEnvironment.frameRate = PREVIEW_FPS
        projector.start(null, width, height, density, frameRate = PREVIEW_FPS, name = name) { latestContent() }
        onDispose {
            projector.stop()
            CarEnvironment.frameRate = 0
        }
    }
    return projector
}

/**
 * The [projector]'s display through a SurfaceView, with touches scaled back to the frame's own
 * [width] x [height]. The car preview letterboxes it; launcher mode fills the screen with it.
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
        // Back steps back inside the car UI, as it does in a car, so one press no longer ends
        // the preview and the drive's route with it. Leaving is the button beside the frame or
        // turning the phone upright. A frame with no room for that button keeps back as the
        // way out, in case the phone's rotation lock is on.
        BackHandler {
            if (corner == null) onBack()
            else com.github.trunone.gearslipdesktop.car.CarKeys.onKey(android.view.KeyEvent.KEYCODE_BACK, down = true, longPress = false)
        }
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

/** The actions [ScreenProjector.dispatchTouch] understands reach the car UI, second fingers included. */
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
