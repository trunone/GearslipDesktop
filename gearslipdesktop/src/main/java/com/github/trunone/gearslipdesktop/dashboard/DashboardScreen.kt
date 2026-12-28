package com.github.trunone.gearslipdesktop.dashboard

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.github.trunone.gearslipdesktop.Insets
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.car.CarData
import com.github.trunone.gearslipdesktop.car.CarEnvironment
import com.github.trunone.gearslipdesktop.car.CarSettings
import com.github.trunone.gearslipdesktop.car.PhoneGps
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val Bg = Color(0xFF030607)
private val CardBg = Color(0xFF081011)
private val CardStroke = Color(0xFF182B2C)
private val Track = Color(0xFF132828)
private val Teal = Color(0xFF42B8A2)
private val TealBright = Color(0xFF86E2D0)
private val TextMain = Color(0xFFF5FAF9)
private val TextMuted = Color(0xFF7F9997)
private val TextFaint = Color(0xFF4E6665)
private val Amber = Color(0xFFB98A3D)
private val WarningText = Color(0xFFC8A36A)
private val GridLine = Color(0xFF1B403C)
private val GridStrong = Color(0xFF214842)

/** A car's yaw rotation is shown on a ±90 full-scale gauge. */
private const val GYRO_FULL_SCALE = 90f

/** A car's everyday acceleration is shown on a ±0.5g full-scale G-meter. */
private const val STANDARD_GRAVITY = 9.80665f
private const val ACCEL_FULL_SCALE_G = 0.5f
private const val ACCEL_FULL_SCALE_MS2 = ACCEL_FULL_SCALE_G * STANDARD_GRAVITY
private const val TRAIL_SAMPLE_MS = 100L
private const val TRAIL_MAX_POINTS = 50

/** The debug preview's sample feed. Release dashboards use the car's sensors (and phone GPS fallback). */
data class DashboardDemo(
    val snapshot: CarData.Snapshot,
    val location: CarData.Location?,
    val satellites: CarData.GpsSatellites?,
    val source: String,
    val accelerationTrail: List<CarData.Accel> = emptyList(),
) {
    companion object {
        private val sampleAccel = CarData.Accel(2.45f, -1.47f, STANDARD_GRAVITY)
        private val sampleTrail: List<CarData.Accel> = buildList {
            val count = 28
            for (i in 0 until count - 1) {
                val f = i / (count - 1f)
                val ease = f * f * (3f - 2f * f)
                val x = -1.9f + (sampleAccel.x + 1.9f) * ease + 0.55f * sin(f * PI.toFloat() * 3f) * f
                val y = 0.9f + (sampleAccel.y - 0.9f) * ease + 0.3f * sin(f * PI.toFloat() * 2f) * f
                add(CarData.Accel(x, y, STANDARD_GRAVITY))
            }
            add(sampleAccel)
        }

        val sample = DashboardDemo(
            snapshot = CarData.Snapshot(
                speedMps = 18.89f,
                accel = sampleAccel,
                gyro = CarData.Gyro(0.035f, -0.017f, 0.785f),
                offeredSensors = setOf(1, 3, 19, 20, 21),
            ),
            location = CarData.Location(48.2082, 16.3738, 4f, 198.0, 18.89f, 45f),
            satellites = CarData.GpsSatellites(
                inUse = 9,
                inView = 13,
                satellites = listOf(
                    sat(5, 20f, 62f, 42f, true, "G"),
                    sat(13, 310f, 45f, 39f, true, "G"),
                    sat(15, 105f, 38f, 35f, true, "G"),
                    sat(18, 220f, 55f, 44f, true, "G"),
                    sat(24, 80f, 70f, 47f, true, "G"),
                    sat(29, 170f, 30f, 32f, true, "G"),
                    sat(2, 260f, 50f, 40f, true, "G"),
                    sat(12, 350f, 25f, 29f, true, "G"),
                    sat(25, 45f, 35f, 36f, true, "G"),
                    sat(7, 300f, 18f, 21f, false, "G"),
                    sat(9, 135f, 12f, 18f, false, "G"),
                    sat(21, 75f, 8f, 16f, false, "E"),
                    sat(31, 240f, 22f, 24f, false, "G"),
                ),
            ),
            source = "CAR GPS",
            accelerationTrail = sampleTrail,
        )

        private fun sat(prn: Int, az: Float, el: Float, snr: Float, used: Boolean, kind: String) =
            CarData.Satellite(prn, snr, used, az, el, kind)
    }
}

@Composable
fun DashboardScreen(demo: DashboardDemo? = null) {
    MaterialTheme(colorScheme = darkColorScheme()) {
        val context = LocalContext.current
        if (demo == null) {
            DisposableEffect(Unit) {
                PhoneGps.start(context)
                onDispose { PhoneGps.stop() }
            }
        }
        val car by CarData.state.collectAsState()
        val phoneLocation by PhoneGps.location.collectAsState()
        val phoneSatellites by PhoneGps.satellites.collectAsState()
        val insets by CarEnvironment.insets.collectAsState()

        val snapshot = demo?.snapshot ?: car
        val location = demo?.location ?: if (demo == null) car.location ?: phoneLocation else null
        val satellites = demo?.satellites ?: if (demo == null) car.satellites ?: phoneSatellites else null
        val source = demo?.source ?: when {
            car.location != null -> "CAR GPS"
            phoneLocation != null -> "PHONE GPS"
            else -> "NO GPS"
        }
        val carSpeed = demo?.snapshot?.speedMps ?: snapshot.speedMps
        val gpsSpeed = location?.speedMps
        val speedMps = carSpeed ?: gpsSpeed
        val speedFromCar = carSpeed != null
        val imperial = CarSettings.imperial()
        // Live G-meter trajectory: recent X/Y readings, sampled at 10 Hz, in memory only.
        val liveTrail = remember { mutableStateListOf<CarData.Accel>() }
        var lastTrailAt by remember { mutableLongStateOf(0L) }
        if (demo == null) {
            val accel = snapshot.accel
            LaunchedEffect(accel) {
                if (accel == null) {
                    liveTrail.clear()
                    lastTrailAt = 0L
                    return@LaunchedEffect
                }
                val now = System.currentTimeMillis()
                if (now - lastTrailAt < TRAIL_SAMPLE_MS && liveTrail.isNotEmpty()) return@LaunchedEffect
                lastTrailAt = now
                liveTrail.add(accel)
                while (liveTrail.size > TRAIL_MAX_POINTS) liveTrail.removeAt(0)
            }
        }
        val accelTrail: List<CarData.Accel> = demo?.accelerationTrail ?: liveTrail

        var gps by remember { mutableStateOf(false) }
        val interaction = remember { MutableInteractionSource() }
        val density = LocalDensity.current
        val insetModifier = Modifier.padding(
            start = with(density) { insets.left.toDp() } + 14.dp,
            top = with(density) { insets.top.toDp() } + 8.dp,
            end = with(density) { insets.right.toDp() } + 14.dp,
            bottom = with(density) { insets.bottom.toDp() } + 8.dp,
        )

        Box(
            Modifier.fillMaxSize().background(Bg).clickable(
                interactionSource = interaction,
                indication = null,
            ) { gps = !gps },
        ) {
            Box(Modifier.fillMaxSize().then(insetModifier)) {
                fun t(v: Float): TextUnit = with(density) { v.toSp() }
                fun d(v: Float): Dp = v.dp
                if (gps) {
                    GpsView(
                        location = location,
                        satellites = satellites,
                        source = source,
                        speedMps = speedMps,
                        imperial = imperial,
                        t = ::t,
                        d = ::d,
                    )
                } else {
                    DashboardView(
                        snapshot = snapshot,
                        accelTrail = accelTrail,
                        speedMps = speedMps,
                        speedFromCar = speedFromCar,
                        imperial = imperial,
                        t = ::t,
                        d = ::d,
                    )
                }
            }
        }
    }
}

@Composable
private fun DashboardView(
    snapshot: CarData.Snapshot,
    accelTrail: List<CarData.Accel>,
    speedMps: Float?,
    speedFromCar: Boolean,
    imperial: Boolean,
    t: (Float) -> TextUnit,
    d: (Float) -> Dp,
) {
    val speedOffered = CarData.SPEED in snapshot.offeredSensors
    val speedStatus = when {
        speedMps != null -> null
        speedOffered -> stringResource(R.string.dashboard_waiting_for_data)
        else -> stringResource(R.string.dashboard_not_offered)
    }
    val speedLabel = stringResource(
        if (speedMps != null && !speedFromCar) R.string.dashboard_speed_gps else R.string.dashboard_speed_car_sensor,
    )
    val clock by produceState(initialValue = clockText()) {
        while (true) {
            delay(15_000)
            value = clockText()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.dashboard_title),
                color = TextMuted,
                fontSize = t(16f),
                fontWeight = FontWeight.SemiBold,
                letterSpacing = t(2.2f),
            )
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(d(9f)).clip(RoundedCornerShape(50)).background(Teal))
            Spacer(Modifier.width(d(10f)))
            Text(
                stringResource(R.string.dashboard_car_sensors),
                color = TextMuted,
                fontSize = t(13f),
                fontWeight = FontWeight.SemiBold,
                letterSpacing = t(1.6f),
            )
            Spacer(Modifier.width(d(20f)))
            Text(clock, color = Color(0xFFC7D8D6), fontSize = t(26f), fontWeight = FontWeight.SemiBold)
        }
        Row(
            Modifier.fillMaxWidth().weight(1f).padding(top = d(16f), bottom = d(12f)),
            horizontalArrangement = Arrangement.spacedBy(d(18f)),
        ) {
            AccelCard(snapshot, accelTrail, Modifier.weight(1f).fillMaxHeight(), d, t)
            SpeedCard(speedMps, speedLabel, speedStatus, imperial, Modifier.weight(1.62f).fillMaxHeight(), d, t)
            GyroCard(snapshot, Modifier.weight(1f).fillMaxHeight(), d, t)
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF0A1918))
                    .border(1.dp, Color(0xFF1F4E47), RoundedCornerShape(50))
                    .padding(horizontal = d(26f), vertical = d(10f)),
            ) {
                Text(
                    stringResource(R.string.dashboard_tap_for_gps),
                    color = Color(0xFF7FDCC9),
                    fontSize = t(17f),
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = t(1.8f),
                )
            }
        }
    }
}

@Composable
private fun GaugeCard(modifier: Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(24.dp)).background(CardBg.copy(alpha = 0.92f))
            .border(1.dp, CardStroke, RoundedCornerShape(24.dp)),
    ) { content() }
}

@Composable
private fun AccelCard(
    snapshot: CarData.Snapshot,
    trail: List<CarData.Accel>,
    modifier: Modifier,
    d: (Float) -> Dp,
    t: (Float) -> TextUnit,
) {
    val accel = snapshot.accel
    val offered = CarData.ACCEL in snapshot.offeredSensors
    val status = when {
        offered && accel != null -> null
        offered -> stringResource(R.string.dashboard_waiting_for_data)
        else -> stringResource(R.string.dashboard_not_offered)
    }
    GaugeCard(modifier) {
        Column(Modifier.fillMaxSize().padding(d(14f)), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(R.string.dashboard_acceleration),
                color = TextMuted, fontSize = t(16f), fontWeight = FontWeight.SemiBold, letterSpacing = t(2f),
            )
            Text(stringResource(R.string.dashboard_g_meter), color = TextFaint, fontSize = t(13f), letterSpacing = t(1.6f))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxHeight().aspectRatio(1f)) {
                    val c = center
                    val r = min(size.width, size.height) * 0.43f
                    val fullR = r * 0.68f
                    drawCircle(Brush.radialGradient(listOf(Color(0xFF0E1D1D), Color(0xFF070E0F)), center = c, radius = r * 1.3f), r, c)
                    drawCircle(Color(0xFF1D3536), r, c, style = Stroke(2.dp.toPx()))
                    drawCircle(Color(0xFF173031), r * 0.5f, c, style = Stroke(1.5.dp.toPx(), pathEffect = dashed()))
                    drawCircle(Color(0xFF214446), fullR, c, style = Stroke(1.2.dp.toPx()))
                    drawCircle(Color(0xFF173031), fullR * 0.5f, c, style = Stroke(1.2.dp.toPx(), pathEffect = dashed()))
                    drawLine(Color(0xFF193334), Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1.dp.toPx())
                    drawLine(Color(0xFF193334), Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1.dp.toPx())
                    drawLabel("+0.5g", Offset(c.x, c.y - fullR - 12.dp.toPx()), TextMuted, 11.dp.toPx())
                    drawLabel("-0.5g", Offset(c.x, c.y + fullR + 12.dp.toPx()), TextMuted, 11.dp.toPx())
                    if (accel != null && trail.size >= 2) {
                        val points = trail.map { p ->
                            val nx = (p.x / ACCEL_FULL_SCALE_MS2).coerceIn(-1f, 1f)
                            val ny = (p.y / ACCEL_FULL_SCALE_MS2).coerceIn(-1f, 1f)
                            Offset(c.x + nx * fullR, c.y - ny * fullR)
                        }
                        for (i in 1 until points.size) {
                            val age = i / (points.size - 1f)
                            drawLine(
                                color = TealBright.copy(alpha = 0.22f + 0.55f * age),
                                start = points[i - 1],
                                end = points[i],
                                strokeWidth = (1.6f + 1.6f * age).dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                    val x = accel?.x ?: 0f
                    val y = accel?.y ?: 0f
                    val px = c.x + (x / ACCEL_FULL_SCALE_MS2).coerceIn(-1f, 1f) * fullR
                    val py = c.y - (y / ACCEL_FULL_SCALE_MS2).coerceIn(-1f, 1f) * fullR
                    if (accel != null) {
                        drawCircle(Teal.copy(alpha = 0.18f), r * 0.24f, Offset(px, py))
                        drawCircle(TealBright, r * 0.095f, Offset(px, py))
                        drawCircle(Color(0xFFF1FFFC), r * 0.04f, Offset(px, py))
                    } else {
                        drawCircle(TextFaint.copy(alpha = 0.55f), r * 0.06f, c)
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth < 250.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("X ", color = TextMuted, fontSize = t(15f), fontWeight = FontWeight.SemiBold)
                            Text(gAxis(accel?.x), color = TextMain, fontSize = t(18f), fontWeight = FontWeight.Bold)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Y ", color = TextMuted, fontSize = t(15f), fontWeight = FontWeight.SemiBold)
                            Text(gAxis(accel?.y), color = TextMain, fontSize = t(18f), fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        Text("X ", color = TextMuted, fontSize = t(15f), fontWeight = FontWeight.SemiBold)
                        Text(gAxis(accel?.x), color = TextMain, fontSize = t(20f), fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(d(14f)))
                        Text("Y ", color = TextMuted, fontSize = t(15f), fontWeight = FontWeight.SemiBold)
                        Text(gAxis(accel?.y), color = TextMain, fontSize = t(20f), fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(d(4f)))
            Text(
                "Z ${g(accel?.z)}",
                color = TextMuted, fontSize = t(15f),
            )
            if (status != null) {
                Spacer(Modifier.height(d(4f)))
                Text(status, color = WarningText, fontSize = t(13f), letterSpacing = t(1f))
            }
        }
    }
}

@Composable
private fun SpeedCard(
    speedMps: Float?,
    label: String,
    status: String?,
    imperial: Boolean,
    modifier: Modifier,
    d: (Float) -> Dp,
    t: (Float) -> TextUnit,
) {
    val maxSpeed = if (imperial) 120f else 200f
    val speed = speedMps?.let { if (imperial) it * 2.23694f else it * 3.6f }
    val fraction = ((speed ?: 0f) / maxSpeed).coerceIn(0f, 1f)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height * 0.47f
            val r = min(size.width * 0.43f, size.height * 0.40f)
            val stroke = 16.dp.toPx()
            drawCircle(Color(0xFF061011).copy(alpha = 0.55f), r * 1.12f, Offset(cx, cy))
            drawArc(
                color = Track, startAngle = 135f, sweepAngle = 270f, useCenter = false,
                topLeft = Offset(cx - r, cy - r), size = Size(r * 2, r * 2),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (speed != null) {
                drawArc(
                    color = Teal, startAngle = 135f, sweepAngle = 270f * fraction, useCenter = false,
                    topLeft = Offset(cx - r, cy - r), size = Size(r * 2, r * 2),
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            val labelEvery = if (imperial) 5 else 4
            for (k in 0..20) {
                val theta = 225f + 270f * k / 20f
                val rad = Math.toRadians((theta - 90f).toDouble())
                val major = k % 2 == 0
                val inner = if (major) r - 26.dp.toPx() else r - 16.dp.toPx()
                val outer = r - 8.dp.toPx()
                drawLine(
                    Color(0xFF315352),
                    Offset(cx + cos(rad).toFloat() * inner, cy + sin(rad).toFloat() * inner),
                    Offset(cx + cos(rad).toFloat() * outer, cy + sin(rad).toFloat() * outer),
                    strokeWidth = (if (major) 2.5f else 1.5f).dp.toPx(),
                )
                if (k % labelEvery == 0) {
                    val value = (maxSpeed * k / 20f).roundToInt()
                    val lr = r - 46.dp.toPx()
                    drawLabel(
                        value.toString(),
                        Offset(cx + cos(rad).toFloat() * lr, cy + sin(rad).toFloat() * lr),
                        TextMuted, 17.dp.toPx(),
                    )
                }
            }
            if (speed != null) {
                val needleRad = Math.toRadians((135f + 270f * fraction).toDouble())
                val tip = Offset(cx + cos(needleRad).toFloat() * r * 0.79f, cy + sin(needleRad).toFloat() * r * 0.79f)
                drawLine(TealBright.copy(alpha = 0.35f), Offset(cx, cy), tip, strokeWidth = 9.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color(0xFFA6EEE0), Offset(cx, cy), tip, strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
            }
            drawCircle(Color(0xFF071010), r * 0.085f, Offset(cx, cy))
            drawCircle(Color(0xFF48B49F), r * 0.085f, Offset(cx, cy), style = Stroke(3.dp.toPx()))
            drawCircle(Color(0xFFA6EEE0), r * 0.03f, Offset(cx, cy))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = d(36f))) {
            Text(
                speed?.roundToInt()?.toString() ?: "-",
                color = TextMain, fontSize = t(96f), fontWeight = FontWeight.Bold, lineHeight = t(96f),
            )
            Text(
                if (imperial) "mph" else "km/h",
                color = TealBright, fontSize = t(28f), fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(d(6f)))
            Text(
                label,
                color = TextFaint, fontSize = t(13f), fontWeight = FontWeight.SemiBold, letterSpacing = t(1.5f),
            )
            if (status != null) {
                Spacer(Modifier.height(d(4f)))
                Text(status, color = WarningText, fontSize = t(13f), letterSpacing = t(1f))
            }
        }
    }
}

@Composable
private fun GyroCard(
    snapshot: CarData.Snapshot,
    modifier: Modifier,
    d: (Float) -> Dp,
    t: (Float) -> TextUnit,
) {
    val gyro = snapshot.gyro
    val offered = CarData.GYRO in snapshot.offeredSensors
    val status = when {
        offered && gyro != null -> null
        offered -> stringResource(R.string.dashboard_waiting_for_data)
        else -> stringResource(R.string.dashboard_not_offered)
    }
    val deg = gyro?.let { it.z * 180f / PI.toFloat() }
    GaugeCard(modifier) {
        Column(Modifier.fillMaxSize().padding(d(14f)), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(R.string.dashboard_gyroscope),
                color = TextMuted, fontSize = t(16f), fontWeight = FontWeight.SemiBold, letterSpacing = t(2f),
            )
            Text(stringResource(R.string.dashboard_yaw_rate), color = TextFaint, fontSize = t(13f), letterSpacing = t(1.6f))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxHeight().aspectRatio(1f)) {
                    val c = center
                    val r = min(size.width, size.height) * 0.43f
                    drawCircle(Brush.radialGradient(listOf(Color(0xFF0E1D1D), Color(0xFF070E0F)), center = c, radius = r * 1.3f), r, c)
                    drawCircle(Color(0xFF1D3536), r, c, style = Stroke(2.dp.toPx()))
                    for (i in 0 until 12) {
                        val a = Math.toRadians((i * 30.0 - 90.0))
                        val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
                        drawLine(Color(0xFF294A4A), c + dir * (r - 12.dp.toPx()), c + dir * (r - 4.dp.toPx()), 2.dp.toPx())
                    }
                    for (mark in listOf(-90, -45, 0, 45, 90)) {
                        val a = Math.toRadians(-90.0 + mark / GYRO_FULL_SCALE * 150.0)
                        val at = Offset(c.x + cos(a).toFloat() * r * 0.78f, c.y + sin(a).toFloat() * r * 0.78f)
                        drawLabel(if (mark > 0) "+$mark" else mark.toString(), at, TextMuted, 12.dp.toPx())
                    }
                    drawCircle(Color(0xFF163031), r * 0.55f, c, style = Stroke(1.5.dp.toPx(), pathEffect = dashed()))
                    if (gyro != null) {
                        val angle = Math.toRadians(
                            -90.0 + (deg ?: 0f).coerceIn(-GYRO_FULL_SCALE, GYRO_FULL_SCALE) / GYRO_FULL_SCALE * 150.0,
                        )
                        val tip = Offset(c.x + cos(angle).toFloat() * r * 0.72f, c.y + sin(angle).toFloat() * r * 0.72f)
                        drawLine(TealBright.copy(alpha = 0.35f), c, tip, strokeWidth = 8.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(TealBright, c, tip, strokeWidth = 4.5.dp.toPx(), cap = StrokeCap.Round)
                    }
                    drawCircle(Color(0xFF071010), r * 0.095f, c)
                    drawCircle(Color(0xFF48B49F), r * 0.095f, c, style = Stroke(2.5.dp.toPx()))
                    drawCircle(TealBright, r * 0.034f, c)
                }
            }
            Text(
                gyro?.let {
                    val shown = (it.z * 180f / PI)
                        .coerceIn(-GYRO_FULL_SCALE.toDouble(), GYRO_FULL_SCALE.toDouble())
                        .roundToInt()
                    "${if (shown >= 0) "+" else ""}$shown °/s"
                } ?: "-",
                color = TextMain, fontSize = t(38f), fontWeight = FontWeight.Bold,
            )
            Text(stringResource(R.string.dashboard_rotation), color = TextFaint, fontSize = t(13f), letterSpacing = t(1.6f))
            Spacer(Modifier.height(d(4f)))
            Text(
                "X ${axis(gyro?.x)}   Y ${axis(gyro?.y)}   Z ${axis(gyro?.z)}",
                color = TextMuted, fontSize = t(15f),
            )
            if (status != null) {
                Spacer(Modifier.height(d(4f)))
                Text(status, color = WarningText, fontSize = t(13f), letterSpacing = t(1f))
            }
        }
    }
}

@Composable
private fun GpsView(
    location: CarData.Location?,
    satellites: CarData.GpsSatellites?,
    source: String,
    speedMps: Float?,
    imperial: Boolean,
    t: (Float) -> TextUnit,
    d: (Float) -> Dp,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.dashboard_gps_title),
                color = TextMuted, fontSize = t(16f), fontWeight = FontWeight.SemiBold, letterSpacing = t(2.6f),
            )
            Spacer(Modifier.width(d(24f)))
            Text(
                "$source · ${stringResource(if (location != null) R.string.dashboard_gps_fix else R.string.dashboard_gps_no_fix)}",
                color = TextFaint, fontSize = t(13f), fontWeight = FontWeight.SemiBold, letterSpacing = t(1.4f),
            )
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.dashboard_tap_to_return),
                color = Color(0xFF58BCA8), fontSize = t(17f), fontWeight = FontWeight.SemiBold, letterSpacing = t(1.2f),
            )
        }
        Row(
            Modifier.fillMaxWidth().weight(1f).padding(top = d(16f), bottom = d(12f)),
            horizontalArrangement = Arrangement.spacedBy(d(18f)),
        ) {
            GlobeCard(location, source, speedMps, imperial, Modifier.weight(1f).fillMaxHeight(), d, t)
            SkyCard(satellites, Modifier.weight(1.08f).fillMaxHeight(), d, t)
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.dashboard_tap_anywhere_return),
                color = Color(0xFF7FDCC9), fontSize = t(17f), fontWeight = FontWeight.SemiBold, letterSpacing = t(1.8f),
            )
        }
    }
}

@Composable
private fun GlobeCard(
    location: CarData.Location?,
    source: String,
    speedMps: Float?,
    imperial: Boolean,
    modifier: Modifier,
    d: (Float) -> Dp,
    t: (Float) -> TextUnit,
) {
    GaugeCard(modifier) {
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize().padding(bottom = d(92f))) {
                val c = Offset(size.width / 2f, size.height * 0.48f)
                val r = min(size.width, size.height) * 0.40f
                drawCircle(Teal.copy(alpha = 0.07f), r * 1.08f, c, style = Stroke(8.dp.toPx()))
                val globe = Brush.radialGradient(
                    listOf(Color(0xFF174541), Color(0xFF0B2524), Color(0xFF040A0B)),
                    center = Offset(c.x - r * 0.22f, c.y - r * 0.25f), radius = r * 1.7f,
                )
                drawCircle(globe, r, c)
                drawCircle(Color(0xFF2D756B), r, c, style = Stroke(1.6.dp.toPx()))
                val centerLat = location?.let { (it.latitude * 0.5).coerceIn(-35.0, 35.0) } ?: 18.0
                val centerLon = location?.longitude ?: 10.0
                val clip = Path().apply { addOval(Rect(c.x - r, c.y - r, c.x + r, c.y + r)) }
                clipPath(clip) {
                    // meridians
                    for (lon in -150..150 step 30) {
                        drawProjectedLine(
                            (latStep(lat = -90..90 step 10)).map { lat ->
                                project(lat.toDouble(), centerLon + lon, centerLat, centerLon, c, r)
                            },
                            GridLine, 1.dp.toPx(),
                        )
                    }
                    // parallels
                    for (lat in -60..60 step 30) {
                        drawProjectedLine(
                            (lonStep(lon = -180..180 step 10)).map { lon ->
                                project(lat.toDouble(), centerLon + lon, centerLat, centerLon, c, r)
                            },
                            if (lat == 0) GridStrong else GridLine, 1.dp.toPx(),
                        )
                    }
                    // coarse land masses
                    for (poly in LAND) {
                        val pts = poly.map { (lat, lon) ->
                            project(lat, lon, centerLat, centerLon, c, r)
                        }
                        val path = Path()
                        var started = false
                        for (p in pts) {
                            if (p == null) { started = false; continue }
                            if (!started) { path.moveTo(p.x, p.y); started = true } else path.lineTo(p.x, p.y)
                        }
                        if (pts.count { it != null } >= 3) {
                            drawPath(path, Color(0xFF1B4943))
                            drawPath(path, Color(0xFF2D7469), style = Stroke(1.dp.toPx()))
                        }
                    }
                    if (location != null) {
                        val marker = project(location.latitude, location.longitude, centerLat, centerLon, c, r)
                        if (marker != null) {
                            drawCircle(TealBright.copy(alpha = 0.14f), r * 0.15f, marker)
                            drawCircle(TealBright.copy(alpha = 0.55f), r * 0.085f, marker, style = Stroke(1.6.dp.toPx()))
                            drawCircle(Color(0xFFF2FFFC), r * 0.034f, marker)
                        }
                    }
                }
            }

            // source badge
            Row(
                Modifier.align(Alignment.TopStart).padding(d(16f)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF0B1D1A))
                        .border(1.dp, Color(0xFF1F4E47), RoundedCornerShape(50))
                        .padding(horizontal = d(12f), vertical = d(6f)),
                ) {
                    Text(
                        "$source · ${stringResource(if (location != null) R.string.dashboard_gps_fix else R.string.dashboard_gps_no_fix)}",
                        color = if (location != null) TealBright else WarningText,
                        fontSize = t(13f), fontWeight = FontWeight.SemiBold, letterSpacing = t(1.2f),
                    )
                }
            }

            // coordinate card
            Column(
                Modifier.align(Alignment.BottomCenter).padding(d(12f)).fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp)).background(Color(0xFF0B1314))
                    .border(1.dp, Color(0xFF1C2F2F), RoundedCornerShape(16.dp))
                    .padding(horizontal = d(16f), vertical = d(10f)),
            ) {
                if (location != null) {
                    Text(
                        coordinate(location),
                        color = TextMain, fontSize = t(23f), fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(d(2f)))
                    Text(
                        detailLine(location, speedMps, imperial),
                        color = TextMuted, fontSize = t(16f),
                    )
                } else {
                    Text(stringResource(R.string.dashboard_gps_waiting), color = TextMain, fontSize = t(23f), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(d(2f)))
                    Text(stringResource(R.string.dashboard_gps_waiting_sub), color = TextMuted, fontSize = t(15f))
                }
            }
        }
    }
}

@Composable
private fun SkyCard(
    satellites: CarData.GpsSatellites?,
    modifier: Modifier,
    d: (Float) -> Dp,
    t: (Float) -> TextUnit,
) {
    val noSatelliteData = stringResource(R.string.dashboard_no_satellite_data)
    val noSatellitePositions = stringResource(R.string.dashboard_no_satellite_positions)
    GaugeCard(modifier) {
        Column(Modifier.fillMaxSize().padding(horizontal = d(16f), vertical = d(14f))) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.dashboard_satellite_sky),
                    color = TextMuted, fontSize = t(16f), fontWeight = FontWeight.SemiBold, letterSpacing = t(2f),
                )
                Spacer(Modifier.weight(1f))
                if (satellites != null) {
                    Text(
                        stringResource(R.string.dashboard_sat_counts, satellites.inUse, satellites.inView),
                        color = Color(0xFF9CE5D8), fontSize = t(15f), fontWeight = FontWeight.SemiBold, letterSpacing = t(1f),
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxHeight().aspectRatio(1f)) {
                    val c = center
                    val r = min(size.width, size.height) * 0.42f
                    drawCircle(Color(0xFF061011).copy(alpha = 0.65f), r, c)
                    drawCircle(Color(0xFF2A4B4B), r, c, style = Stroke(1.6.dp.toPx()))
                    drawCircle(Color(0xFF1D3A3A), r * 2f / 3f, c, style = Stroke(1.2.dp.toPx()))
                    drawCircle(Color(0xFF1D3A3A), r / 3f, c, style = Stroke(1.2.dp.toPx()))
                    drawLine(Color(0xFF152E2F), Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1.dp.toPx())
                    drawLine(Color(0xFF152E2F), Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1.dp.toPx())
                    val fs = 17.dp.toPx()
                    drawLabel("N", Offset(c.x, c.y - r - 18.dp.toPx()), Color(0xFFB8CFCC), fs)
                    drawLabel("E", Offset(c.x + r + 18.dp.toPx(), c.y), TextMuted, fs)
                    drawLabel("S", Offset(c.x, c.y + r + 18.dp.toPx()), TextMuted, fs)
                    drawLabel("W", Offset(c.x - r - 18.dp.toPx(), c.y), TextMuted, fs)
                    drawLabel("30°", Offset(c.x + 22.dp.toPx(), c.y - r * 2f / 3f - 8.dp.toPx()), TextFaint, 12.5.dp.toPx(), centerX = false)
                    drawLabel("60°", Offset(c.x + 22.dp.toPx(), c.y - r / 3f - 8.dp.toPx()), TextFaint, 12.5.dp.toPx(), centerX = false)

                    val sats = satellites?.satellites.orEmpty()
                    val plotted = sats.filter { it.azimuthDeg != null && it.elevationDeg != null }
                    if (satellites == null) {
                        drawLabel(
                            noSatelliteData,
                            c, WarningText, 16.dp.toPx(),
                        )
                    } else if (plotted.isEmpty()) {
                        drawLabel(
                            noSatellitePositions,
                            c, WarningText, 14.dp.toPx(),
                        )
                    } else {
                        for (sat in plotted) {
                            val az = Math.toRadians(sat.azimuthDeg!!.toDouble())
                            val rr = r * ((90f - sat.elevationDeg!!.coerceIn(0f, 90f)) / 90f)
                            val p = Offset(c.x + sin(az).toFloat() * rr, c.y - cos(az).toFloat() * rr)
                            val dot = (if (sat.usedInFix) 7.5f else 6.5f) * density
                            val label = "${sat.constellation.orEmpty()}${sat.prn.toString().padStart(2, '0')}"
                            if (sat.usedInFix) {
                                drawCircle(Teal.copy(alpha = 0.16f), dot * 2.1f, p)
                                drawCircle(TealBright, dot, p)
                                drawCircle(Color(0xFFEFFFFB), dot, p, style = Stroke(1.1.dp.toPx()))
                                drawLabel(label, Offset(p.x + dot * 1.8f, p.y - dot * 0.8f), Color(0xFFB9E6DE), 14.dp.toPx(), centerX = false)
                            } else {
                                drawCircle(Color(0xFF101819), dot, p)
                                drawCircle(Amber, dot, p, style = Stroke(1.8.dp.toPx()))
                                drawLabel(label, Offset(p.x + dot * 1.9f, p.y - dot * 0.8f), Color(0xFF9C8B68), 14.dp.toPx(), centerX = false)
                            }
                        }
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = d(8f))) {
                val compact = maxWidth < 420.dp
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(d(10f)).clip(RoundedCornerShape(50)).background(TealBright))
                    Spacer(Modifier.width(d(8f)))
                    Text(stringResource(R.string.dashboard_used_in_fix), color = TextMuted, fontSize = t(14f))
                    Spacer(Modifier.width(d(20f)))
                    Box(Modifier.size(d(10f)).clip(RoundedCornerShape(50)).background(Color(0xFF101819)).border(1.6.dp, Amber, RoundedCornerShape(50)))
                    Spacer(Modifier.width(d(8f)))
                    Text(stringResource(R.string.dashboard_not_used), color = TextMuted, fontSize = t(14f))
                    if (!compact) {
                        Spacer(Modifier.weight(1f))
                        Text(stringResource(R.string.dashboard_prn_legend), color = TextFaint, fontSize = t(12f), letterSpacing = t(0.8f), maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun dashed(): androidx.compose.ui.graphics.PathEffect =
    androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 14f))

private fun axis(v: Float?): String =
    v?.let { val d = it * 180f / PI.toFloat(); String.format(Locale.US, "%+.0f", d) } ?: "—"

private fun g(v: Float?): String =
    v?.let { String.format(Locale.US, "%+.2f g", it / STANDARD_GRAVITY) } ?: "-"

/** X/Y G-meter reading clamped to the dial's ±0.5g full scale. */
private fun gAxis(v: Float?): String =
    v?.let {
        String.format(Locale.US, "%+.2f g", it.coerceIn(-ACCEL_FULL_SCALE_MS2, ACCEL_FULL_SCALE_MS2) / STANDARD_GRAVITY)
    } ?: "-"

private fun clockText(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

private fun coordinate(loc: CarData.Location): String {
    val lat = String.format(Locale.US, "%.4f° %s", abs(loc.latitude), if (loc.latitude >= 0) "N" else "S")
    val lon = String.format(Locale.US, "%.4f° %s", abs(loc.longitude), if (loc.longitude >= 0) "E" else "W")
    return "$lat   $lon"
}

private fun detailLine(loc: CarData.Location, speedMps: Float?, imperial: Boolean): String {
    val parts = mutableListOf<String>()
    loc.altitudeMeters?.let { alt ->
        parts += if (imperial) String.format(Locale.US, "ALT %.0f ft", alt * 3.28084) else String.format(Locale.US, "ALT %.0f m", alt)
    }
    loc.accuracyMeters?.let { a ->
        parts += if (imperial) String.format(Locale.US, "±%.0f ft", a * 3.28084) else String.format(Locale.US, "±%.0f m", a)
    }
    val sm = speedMps ?: loc.speedMps
    if (sm != null) {
        parts += if (imperial) String.format(Locale.US, "%.0f mph", sm * 2.23694) else String.format(Locale.US, "%.0f km/h", sm * 3.6)
    }
    loc.bearingDegrees?.let { parts += String.format(Locale.US, "%03.0f°", it) }
    return parts.joinToString(" · ")
}

private fun latStep(lat: IntProgression): List<Int> = lat.toList()
private fun lonStep(lon: IntProgression): List<Int> = lon.toList()

/** Orthographic projection onto the visible hemisphere, or null on the far side. */
private fun project(
    latDeg: Double,
    lonDeg: Double,
    centerLatDeg: Double,
    centerLonDeg: Double,
    c: Offset,
    r: Float,
): Offset? {
    val lat = Math.toRadians(latDeg)
    val lon = Math.toRadians(lonDeg - centerLonDeg)
    val lat0 = Math.toRadians(centerLatDeg)
    val cosC = sin(lat0) * sin(lat) + cos(lat0) * cos(lat) * cos(lon)
    if (cosC < -0.02) return null
    val x = cos(lat) * sin(lon)
    val y = cos(lat0) * sin(lat) - sin(lat0) * cos(lat) * cos(lon)
    return Offset(c.x + (r * x).toFloat(), c.y - (r * y).toFloat())
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawProjectedLine(
    pts: List<Offset?>,
    color: Color,
    width: Float,
) {
    val path = Path()
    var pen = false
    for (p in pts) {
        if (p == null) { pen = false; continue }
        if (!pen) { path.moveTo(p.x, p.y); pen = true } else path.lineTo(p.x, p.y)
    }
    drawPath(path, color, style = Stroke(width))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLabel(
    text: String,
    at: Offset,
    color: Color,
    textSize: Float,
    centerX: Boolean = true,
) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = android.graphics.Color.argb(
            (color.alpha * 255).roundToInt(), (color.red * 255).roundToInt(),
            (color.green * 255).roundToInt(), (color.blue * 255).roundToInt(),
        )
        this.textSize = textSize
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textAlign = if (centerX) Paint.Align.CENTER else Paint.Align.LEFT
    }
    val y = at.y - (paint.ascent() + paint.descent()) / 2f
    drawContext.canvas.nativeCanvas.drawText(text, at.x, y, paint)
}

/** Very coarse outlines (latitude, longitude) for an offline globe; enough to read at a glance. */
private val LAND: List<List<Pair<Double, Double>>> = listOf(
    listOf(70.0 to -160.0, 72.0 to -120.0, 60.0 to -90.0, 50.0 to -65.0, 45.0 to -60.0, 30.0 to -80.0, 25.0 to -98.0, 15.0 to -95.0, 20.0 to -105.0, 30.0 to -115.0, 40.0 to -125.0, 55.0 to -135.0, 60.0 to -150.0, 65.0 to -165.0),
    listOf(12.0 to -72.0, 8.0 to -60.0, 0.0 to -50.0, -10.0 to -45.0, -25.0 to -48.0, -40.0 to -60.0, -52.0 to -70.0, -45.0 to -75.0, -20.0 to -70.0, -5.0 to -80.0),
    listOf(36.0 to -10.0, 36.0 to 0.0, 45.0 to 5.0, 55.0 to 10.0, 60.0 to 25.0, 70.0 to 30.0, 70.0 to 10.0, 60.0 to 5.0, 50.0 to 0.0, 42.0 to -5.0),
    listOf(36.0 to -6.0, 30.0 to 10.0, 12.0 to 20.0, 0.0 to 10.0, -15.0 to 15.0, -34.0 to 20.0, -30.0 to 30.0, -10.0 to 40.0, 5.0 to 40.0, 20.0 to 30.0, 32.0 to 25.0, 35.0 to 10.0),
    listOf(70.0 to 30.0, 75.0 to 80.0, 70.0 to 140.0, 60.0 to 160.0, 55.0 to 140.0, 45.0 to 130.0, 35.0 to 120.0, 20.0 to 100.0, 10.0 to 80.0, 25.0 to 60.0, 35.0 to 45.0, 45.0 to 40.0, 55.0 to 30.0),
    listOf(-12.0 to 130.0, -15.0 to 145.0, -25.0 to 153.0, -38.0 to 145.0, -35.0 to 120.0, -25.0 to 114.0, -18.0 to 122.0),
    listOf(60.0 to -50.0, 80.0 to -40.0, 82.0 to -20.0, 70.0 to -20.0, 60.0 to -42.0),
)
