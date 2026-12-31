package com.github.trunone.gearslipdesktop.car

import android.content.Context
import com.github.trunone.gearslipdesktop.AppSettings
import com.github.trunone.gearslipdesktop.car.theme.DarkStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Distances and temperatures. [AUTO] goes by the phone's region. */
enum class Units { AUTO, IMPERIAL, METRIC }

/** The phone app's own light/dark choice. Dashboard and GPS are always dark. */
enum class AppTheme { PHONE, LIGHT, DARK }

/** A screen's width and height in pixels, as someone typed it: "1280x480". */
data class ScreenSize(val width: Int, val height: Int) {
    override fun toString() = "${width}x$height"

    companion object {
        fun parse(text: String?): ScreenSize? {
            val parts = text?.lowercase()?.split('x', '\u00D7', ' ')?.filter { it.isNotBlank() } ?: return null
            if (parts.size != 2) return null
            val w = parts[0].trim().toIntOrNull() ?: return null
            val h = parts[1].trim().toIntOrNull() ?: return null
            return if (w in 100..8000 && h in 100..8000) ScreenSize(w, h) else null
        }
    }
}

/** One resolution and DPI offered by a connected head unit's video configurations. */
data class CarScreenOption(val resolution: String, val width: Int, val height: Int, val dpi: Int) {
    val size: ScreenSize get() = ScreenSize(width, height)

    internal fun isValid(): Boolean =
        resolution.isNotBlank() && width in 100..8000 && height in 100..8000 && dpi in CarSettings.CUSTOM_DENSITIES

    override fun toString() = "$resolution|$width|$height|$dpi"

    companion object {
        fun parse(text: String): CarScreenOption? {
            val parts = text.split('|')
            if (parts.size != 4) return null
            val option = CarScreenOption(
                resolution = parts[0].trim(),
                width = parts[1].toIntOrNull() ?: return null,
                height = parts[2].toIntOrNull() ?: return null,
                dpi = parts[3].toIntOrNull() ?: return null,
            )
            return option.takeIf { it.isValid() }
        }
    }
}

private const val MAX_CAR_SCREEN_OPTIONS = 24

internal fun parseCarScreenOptions(raw: String): List<CarScreenOption> =
    raw.lines().mapNotNull { CarScreenOption.parse(it.trim()) }.distinctBy { it.resolution to it.dpi }

internal fun encodeCarScreenOptions(options: List<CarScreenOption>): String =
    options.joinToString("\n") { it.toString() }

internal fun mergeCarScreenOptions(
    existing: List<CarScreenOption>,
    discovered: List<CarScreenOption>,
): List<CarScreenOption> {
    val merged = LinkedHashMap<Pair<String, Int>, CarScreenOption>()
    (existing + discovered).forEach { option ->
        if (option.isValid()) merged.putIfAbsent(option.resolution to option.dpi, option)
    }
    return merged.values
        .sortedWith(compareBy<CarScreenOption>({ it.width.toLong() * it.height }, { it.dpi }, { it.resolution }))
        .take(MAX_CAR_SCREEN_OPTIONS)
}

/**
 * How a head unit puts our frame on a screen of another shape. [CROP] cuts the edges off, as
 * a car's own margins do; [SQUASH] shrinks the whole frame to fit, stretching everything.
 */
enum class ScreenFit { CROP, SQUASH }

/** What size the phone's car preview draws: the last car's, this device's whole screen, or one typed in. */
enum class PreviewSize { LAST_CAR, FILL, CUSTOM }

/**
 * How much the phone puts into the car's video. [LIGHT] caps it at 720p, 30 fps and a lower
 * bitrate, for a phone that runs hot or kills apps; [STANDARD] takes up to 1080p; [HIGH] takes
 * the biggest size the car offers and 60 fps over Wi-Fi too.
 */
enum class VideoQuality(val maxShortSide: Int) { LIGHT(720), STANDARD(1080), HIGH(2160) }

/**
 * How the car's taps map onto the screen. [AUTO] sends them as the car reports them, the way the
 * 2018 Uconnect needs, until one lands outside the picture, which shows the car is reporting in
 * its touch panel's own size; from then on they're scaled. [AS_SENT] and [SCALED] fix the choice.
 */
enum class TouchScale { AUTO, AS_SENT, SCALED }

/** What desktop mode starts on the car display when it connects. */
enum class DesktopStart { NONE, SYSTEM_DEFAULT, APP }

/** How Apps mode lays out chosen apps: one full screen, or two side by side. */
enum class DesktopAppsLayout { SINGLE, SPLIT }

/** What a car connection is for: the sensor dashboard, the phone desktop, or API testing only. */
enum class CarMode { DASHBOARD, DESKTOP, TEST }

/**
 * Settings shared by the three car screen modes (Dashboard, Desktop and Test) and the phone
 * preview. Held as flows so screens react the moment a choice changes, and persisted through
 * [AppSettings] so they survive the next connection.
 */
object CarSettings {

    private const val KEY_SCALE = "car_scale"
    private const val KEY_DENSITY = "car_density"
    private const val KEY_DESKTOP_MODE = "car_desktop_mode"
    private const val KEY_CAR_MODE = "car_mode"
    private const val KEY_NORMAL_MODE = "car_normal_mode"
    private const val KEY_DESKTOP_START = "car_desktop_start"
    private const val KEY_DESKTOP_START_APP = "car_desktop_start_app"
    private const val KEY_DESKTOP_APPS_MODE = "car_desktop_apps_mode"
    private const val KEY_DESKTOP_APPS_LAYOUT = "car_desktop_apps_layout"
    private const val KEY_DESKTOP_APPS_PRIMARY = "car_desktop_apps_primary"
    private const val KEY_DESKTOP_APPS_SECONDARY = "car_desktop_apps_secondary"
    private const val KEY_THEME = "car_app_theme"
    private const val KEY_DARK_STYLE = "car_dark_style"
    private const val KEY_EXPERIMENTAL_FEATURES = "car_experimental_features"
    private const val KEY_ADAPTIVE_VIDEO = "adaptive_video_enabled"
    private const val KEY_UNITS = "car_units"
    private const val KEY_SCREEN_SIZE = "car_screen_size"
    private const val KEY_SCREEN_RESOLUTION = "car_screen_resolution"
    private const val KEY_SCREEN_OPTIONS = "car_screen_options"
    private const val KEY_SCREEN_FIT = "car_screen_fit"
    private const val KEY_PREVIEW_SIZE = "preview_size"
    private const val KEY_PREVIEW_CUSTOM = "preview_custom_size"
    private const val KEY_VIDEO_QUALITY = "car_video_quality"
    private const val KEY_TOUCH_SCALE = "car_touch_scale"

    private lateinit var app: Context

    private val scaleFlow = MutableStateFlow(1f)
    private val carDensityFlow = MutableStateFlow(DENSITY_FROM_CAR)
    private val carModeFlow = MutableStateFlow(CarMode.DESKTOP)
    private val desktopModeFlow = MutableStateFlow(true)
    private val testModeFlow = MutableStateFlow(false)

    /** The Dashboard or Desktop mode Test mode was turned on over, restored when it turns off. */
    private var lastNormalMode = CarMode.DESKTOP
    private val desktopStartFlow = MutableStateFlow(DesktopStart.SYSTEM_DEFAULT)
    private val desktopStartAppFlow = MutableStateFlow<String?>(null)
    private val desktopAppsModeFlow = MutableStateFlow(false)
    private val desktopAppsLayoutFlow = MutableStateFlow(DesktopAppsLayout.SINGLE)
    private val desktopAppsPrimaryFlow = MutableStateFlow<String?>(null)
    private val desktopAppsSecondaryFlow = MutableStateFlow<String?>(null)
    private val themeFlow = MutableStateFlow(AppTheme.PHONE)
    val appTheme: StateFlow<AppTheme> = themeFlow
    private val darkStyleFlow = MutableStateFlow(DarkStyle.BLACK)

    /** How dark the phone app's dark mode goes; black until the driver picks another. */
    val darkStyle: StateFlow<DarkStyle> = darkStyleFlow
    private val experimentalFeaturesFlow = MutableStateFlow(false)
    private val adaptiveVideoFlow = MutableStateFlow(false)
    private val navNotificationsFlow = MutableStateFlow(false)
    private val unitsFlow = MutableStateFlow(Units.AUTO)

    val units: StateFlow<Units> = unitsFlow

    private val screenSizeFlow = MutableStateFlow<ScreenSize?>(null)
    private val preferredResolutionFlow = MutableStateFlow<String?>(null)
    private val carScreenOptionsFlow = MutableStateFlow<List<CarScreenOption>>(emptyList())
    private val screenFitFlow = MutableStateFlow(ScreenFit.CROP)
    private val previewSizeFlow = MutableStateFlow(PreviewSize.LAST_CAR)
    private val previewCustomFlow = MutableStateFlow<ScreenSize?>(null)

    /** The car screen's real size, when the head unit gets it wrong; null trusts the head unit. */
    val screenSize: StateFlow<ScreenSize?> = screenSizeFlow

    /** A video resolution chosen from a connected car's offered options; null uses the car's default. */
    val preferredResolution: StateFlow<String?> = preferredResolutionFlow

    /** Resolution and DPI options remembered from connected head units. */
    val carScreenOptions: StateFlow<List<CarScreenOption>> = carScreenOptionsFlow

    val screenFit: StateFlow<ScreenFit> = screenFitFlow
    val previewSize: StateFlow<PreviewSize> = previewSizeFlow
    val previewCustom: StateFlow<ScreenSize?> = previewCustomFlow

    /** Takes effect the next time the car connects: the video size is agreed at the start. */
    fun setScreenSize(size: ScreenSize?) {
        screenSizeFlow.value = size
        AppSettings.putString(app, KEY_SCREEN_SIZE, size?.toString().orEmpty())
    }

    /** Uses the car's own default resolution and reported DPI, clearing every screen override. */
    fun useCarScreenDefault() {
        screenSizeFlow.value = null
        preferredResolutionFlow.value = null
        carDensityFlow.value = DENSITY_FROM_CAR
        persistScreenChoice()
    }

    /** Uses one of the resolution/DPI options offered by a connected car. */
    fun setCarScreenOption(option: CarScreenOption) {
        if (!option.isValid()) return
        screenSizeFlow.value = null
        preferredResolutionFlow.value = option.resolution
        carDensityFlow.value = option.dpi
        persistScreenChoice()
    }

    /** Uses a manually entered screen size and DPI. */
    fun setManualScreen(size: ScreenSize, dpi: Int) {
        if (dpi !in CUSTOM_DENSITIES) return
        screenSizeFlow.value = size
        preferredResolutionFlow.value = null
        carDensityFlow.value = dpi
        persistScreenChoice()
    }

    private fun persistScreenChoice() {
        AppSettings.putString(app, KEY_SCREEN_SIZE, screenSizeFlow.value?.toString().orEmpty())
        AppSettings.putString(app, KEY_SCREEN_RESOLUTION, preferredResolutionFlow.value.orEmpty())
        AppSettings.putString(app, KEY_DENSITY, carDensityFlow.value.takeIf { it != DENSITY_FROM_CAR }?.toString().orEmpty())
    }

    /** Adds resolution/DPI options a connected head unit offered, ignoring duplicates. */
    fun rememberCarScreenOptions(discovered: List<CarScreenOption>) {
        val valid = discovered.filter { it.isValid() }
        if (valid.isEmpty()) return
        val merged = mergeCarScreenOptions(carScreenOptionsFlow.value, valid)
        if (merged == carScreenOptionsFlow.value) return
        carScreenOptionsFlow.value = merged
        AppSettings.putString(app, KEY_SCREEN_OPTIONS, encodeCarScreenOptions(merged))
    }

    fun setScreenFit(fit: ScreenFit) {
        screenFitFlow.value = fit
        AppSettings.putString(app, KEY_SCREEN_FIT, fit.name)
    }

    fun setPreviewSize(size: PreviewSize, custom: ScreenSize? = previewCustomFlow.value) {
        previewSizeFlow.value = size
        previewCustomFlow.value = custom
        AppSettings.putString(app, KEY_PREVIEW_SIZE, size.name)
        AppSettings.putString(app, KEY_PREVIEW_CUSTOM, custom?.toString().orEmpty())
    }

    private val videoQualityFlow = MutableStateFlow(VideoQuality.STANDARD)
    private val touchScaleFlow = MutableStateFlow(TouchScale.AUTO)

    /** Takes effect the next time the car connects: the video size is agreed at the start. */
    val videoQuality: StateFlow<VideoQuality> = videoQualityFlow
    val touchScale: StateFlow<TouchScale> = touchScaleFlow

    fun setVideoQuality(quality: VideoQuality) {
        videoQualityFlow.value = quality
        AppSettings.putString(app, KEY_VIDEO_QUALITY, quality.name)
    }

    fun setTouchScale(scale: TouchScale) {
        touchScaleFlow.value = scale
        AppSettings.putString(app, KEY_TOUCH_SCALE, scale.name)
    }

    /** Whether to show miles, feet and degrees Fahrenheit; [Units.AUTO] follows the country. */
    fun imperial(): Boolean = when (unitsFlow.value) {
        Units.IMPERIAL -> true
        Units.METRIC -> false
        Units.AUTO -> java.util.Locale.getDefault().country in setOf("US", "LR", "MM")
    }

    fun setUnits(units: Units) {
        unitsFlow.value = units
        AppSettings.putString(app, KEY_UNITS, units.name)
    }

    /** What the car connection is for: [CarMode.DASHBOARD], [CarMode.DESKTOP] or [CarMode.TEST]. */
    val carMode: StateFlow<CarMode> = carModeFlow

    /** True in [CarMode.DESKTOP]: the car screen streams the phone's own desktop and apps. */
    val desktopMode: StateFlow<Boolean> = desktopModeFlow

    /** True in [CarMode.TEST]: the connection is only for the Car API inspection/test pages. */
    val testMode: StateFlow<Boolean> = testModeFlow

    /** What desktop mode starts on the car display: nothing, the system home, or a chosen component. */
    val desktopStart: StateFlow<DesktopStart> = desktopStartFlow

    /** Flattened ComponentName chosen when [desktopStart] is [DesktopStart.APP]. */
    val desktopStartApp: StateFlow<String?> = desktopStartAppFlow

    /** When [desktopStart] is [DesktopStart.NONE], launch chosen apps on the desktop display. */
    val desktopAppsMode: StateFlow<Boolean> = desktopAppsModeFlow

    /** One app full screen or two side by side, in Apps mode. */
    val desktopAppsLayout: StateFlow<DesktopAppsLayout> = desktopAppsLayoutFlow

    /** Flattened ComponentName of the app shown full screen, or the left app in split view. */
    val desktopAppsPrimary: StateFlow<String?> = desktopAppsPrimaryFlow

    /** Flattened ComponentName of the right app in split view. */
    val desktopAppsSecondary: StateFlow<String?> = desktopAppsSecondaryFlow

    /** Scale of the desktop display inside the car frame. */
    val scale: StateFlow<Float> = scaleFlow

    /** [carDensity] when it leaves the choice to the car. */
    const val DENSITY_FROM_CAR = 0
    val DENSITIES = listOf(160, 180, 200, 220, 240)

    /** The range a typed-in density may take (issue #82): small enough for more on screen, big enough to read. */
    val CUSTOM_DENSITIES = 60..480

    /** An absolute DPI for the car screen; the video's resolution doesn't change with it. */
    val carDensity: StateFlow<Int> = carDensityFlow

    /** The density to draw at, for a car or preview that would otherwise use [carDpi]. */
    fun effectiveDensity(carDpi: Int) = carDensityFlow.value.takeIf { it != DENSITY_FROM_CAR } ?: carDpi

    /**
     * The single density every projected car screen uses (Dashboard, Desktop and Test): the
     * effective car density times the shared [scale] setting. Read when a display starts; the
     * preview asks again when it opens.
     */
    fun displayDensity(carDpi: Int): Int =
        (effectiveDensity(carDpi) * scaleFlow.value).roundToInt().coerceAtLeast(1)

    /** Whether Shizuku records the phone's sound for the car right now (Desktop mode only). */
    fun audioThroughShizuku(): Boolean = carModeFlow.value == CarMode.DESKTOP

    /** Off by default: a driver opts into experimental features before they show up. */
    val experimentalFeaturesEnabled: StateFlow<Boolean> = experimentalFeaturesFlow

    /** Video bitrate that backs off when the car, or the Wi-Fi to it, falls behind. */
    val adaptiveVideoEnabled: StateFlow<Boolean> = adaptiveVideoFlow

    /** Experimental: briefly show new phone notifications through the navigation status channel. */
    val navNotificationsEnabled: StateFlow<Boolean> = navNotificationsFlow

    fun init(context: Context) {
        app = context.applicationContext
        scaleFlow.value = AppSettings.getString(app, KEY_SCALE, "1.0").toFloatOrNull() ?: 1f
        carDensityFlow.value = AppSettings.getString(app, KEY_DENSITY, "").toIntOrNull()
            ?.takeIf { it in DENSITIES || it in CUSTOM_DENSITIES } ?: DENSITY_FROM_CAR
        themeFlow.value = runCatching {
            AppTheme.valueOf(AppSettings.getString(app, KEY_THEME, AppTheme.PHONE.name))
        }.getOrDefault(AppTheme.PHONE)
        darkStyleFlow.value = runCatching {
            DarkStyle.valueOf(AppSettings.getString(app, KEY_DARK_STYLE, DarkStyle.BLACK.name))
        }.getOrDefault(DarkStyle.BLACK)
        val savedCarModeName = AppSettings.getString(app, KEY_CAR_MODE, "")
        val savedCarMode = when (savedCarModeName) {
            "CAR_UI" -> CarMode.DASHBOARD
            else -> runCatching { CarMode.valueOf(savedCarModeName) }.getOrNull()
        }
        // Older installs only stored the Desktop on/off switch. Desktop stays the default there;
        // installs that had turned it off (the old Car UI) now get the Dashboard.
        val migratedMode = savedCarMode ?: if (AppSettings.getString(app, KEY_DESKTOP_MODE, "true") == "true") {
            CarMode.DESKTOP
        } else {
            CarMode.DASHBOARD
        }
        val savedNormal = runCatching { CarMode.valueOf(AppSettings.getString(app, KEY_NORMAL_MODE, "")) }.getOrNull()
            ?.takeIf { it != CarMode.TEST }
        lastNormalMode = savedNormal ?: migratedMode.takeIf { it != CarMode.TEST } ?: CarMode.DESKTOP
        carModeFlow.value = migratedMode
        desktopModeFlow.value = migratedMode == CarMode.DESKTOP
        testModeFlow.value = migratedMode == CarMode.TEST
        if (savedCarMode == null || savedCarModeName != migratedMode.name) {
            AppSettings.putString(app, KEY_CAR_MODE, migratedMode.name)
        }
        desktopStartFlow.value = runCatching {
            DesktopStart.valueOf(AppSettings.getString(app, KEY_DESKTOP_START, DesktopStart.SYSTEM_DEFAULT.name))
        }.getOrDefault(DesktopStart.SYSTEM_DEFAULT)
        desktopStartAppFlow.value = AppSettings.getString(app, KEY_DESKTOP_START_APP, "").ifEmpty { null }
        desktopAppsModeFlow.value = AppSettings.getString(app, KEY_DESKTOP_APPS_MODE, "false") == "true"
        desktopAppsLayoutFlow.value = runCatching {
            DesktopAppsLayout.valueOf(AppSettings.getString(app, KEY_DESKTOP_APPS_LAYOUT, DesktopAppsLayout.SINGLE.name))
        }.getOrDefault(DesktopAppsLayout.SINGLE)
        desktopAppsPrimaryFlow.value = AppSettings.getString(app, KEY_DESKTOP_APPS_PRIMARY, "").ifEmpty { null }
        desktopAppsSecondaryFlow.value = AppSettings.getString(app, KEY_DESKTOP_APPS_SECONDARY, "").ifEmpty { null }
        // "None" without Apps mode was the old blank start; the menu only has Phone launcher
        // and Apps, so that saved state now means the phone's default launcher.
        if (desktopStartFlow.value == DesktopStart.NONE && !desktopAppsModeFlow.value) {
            desktopStartFlow.value = DesktopStart.SYSTEM_DEFAULT
            AppSettings.putString(app, KEY_DESKTOP_START, DesktopStart.SYSTEM_DEFAULT.name)
        }
        experimentalFeaturesFlow.value = AppSettings.getString(app, KEY_EXPERIMENTAL_FEATURES, "false") == "true"
        adaptiveVideoFlow.value = AppSettings.getString(app, KEY_ADAPTIVE_VIDEO, "false") == "true"
        navNotificationsFlow.value = AppSettings.navNotificationsEnabled(app)
        unitsFlow.value = runCatching {
            Units.valueOf(AppSettings.getString(app, KEY_UNITS, Units.AUTO.name))
        }.getOrDefault(Units.AUTO)
        screenSizeFlow.value = ScreenSize.parse(AppSettings.getString(app, KEY_SCREEN_SIZE, ""))
        preferredResolutionFlow.value = AppSettings.getString(app, KEY_SCREEN_RESOLUTION, "").ifEmpty { null }
        carScreenOptionsFlow.value = parseCarScreenOptions(AppSettings.getString(app, KEY_SCREEN_OPTIONS, ""))
        screenFitFlow.value = runCatching {
            ScreenFit.valueOf(AppSettings.getString(app, KEY_SCREEN_FIT, ScreenFit.CROP.name))
        }.getOrDefault(ScreenFit.CROP)
        previewSizeFlow.value = runCatching {
            PreviewSize.valueOf(AppSettings.getString(app, KEY_PREVIEW_SIZE, PreviewSize.LAST_CAR.name))
        }.getOrDefault(PreviewSize.LAST_CAR)
        previewCustomFlow.value = ScreenSize.parse(AppSettings.getString(app, KEY_PREVIEW_CUSTOM, ""))
        videoQualityFlow.value = runCatching {
            VideoQuality.valueOf(AppSettings.getString(app, KEY_VIDEO_QUALITY, VideoQuality.STANDARD.name))
        }.getOrDefault(VideoQuality.STANDARD)
        touchScaleFlow.value = runCatching {
            TouchScale.valueOf(AppSettings.getString(app, KEY_TOUCH_SCALE, TouchScale.AUTO.name))
        }.getOrDefault(TouchScale.AUTO)
    }

    fun setScale(value: Float) {
        scaleFlow.value = value
        AppSettings.putString(app, KEY_SCALE, value.toString())
    }

    fun setCarDensity(dpi: Int) {
        val value = dpi.takeIf { it in DENSITIES || it in CUSTOM_DENSITIES } ?: DENSITY_FROM_CAR
        carDensityFlow.value = value
        AppSettings.putString(app, KEY_DENSITY, if (value == DENSITY_FROM_CAR) "" else value.toString())
    }

    fun setCarMode(mode: CarMode) {
        if (carModeFlow.value == mode) return
        if (mode == CarMode.TEST) {
            if (carModeFlow.value != CarMode.TEST) lastNormalMode = carModeFlow.value
        } else {
            lastNormalMode = mode
        }
        AppSettings.putString(app, KEY_NORMAL_MODE, lastNormalMode.name)
        carModeFlow.value = mode
        desktopModeFlow.value = mode == CarMode.DESKTOP
        testModeFlow.value = mode == CarMode.TEST
        AppSettings.putString(app, KEY_CAR_MODE, mode.name)
        AppSettings.putString(app, KEY_DESKTOP_MODE, (mode == CarMode.DESKTOP).toString())
        com.github.trunone.gearslipdesktop.audio.CarAudio.onDesktopModeChanged()
    }

    /** Turns Test mode on over the current mode, or restores the Dashboard/Desktop mode it replaced. */
    fun setTestMode(on: Boolean) {
        if (on) {
            setCarMode(CarMode.TEST)
        } else if (carModeFlow.value == CarMode.TEST) {
            setCarMode(lastNormalMode)
        }
    }

    /** Convenience switch for callers that only know Dashboard vs Desktop mode. */
    fun setDesktopMode(on: Boolean) {
        setCarMode(if (on) CarMode.DESKTOP else CarMode.DASHBOARD)
    }

    /**
     * What desktop mode starts on the car display. [component] is a flattened ComponentName and is
     * required for [DesktopStart.APP], ignored otherwise. Switching to [DesktopStart.NONE] (Apps
     * mode) keeps the last chosen launcher, so returning to Phone launcher restores it; choosing
     * [DesktopStart.SYSTEM_DEFAULT] clears that saved launcher.
     */
    fun setDesktopStart(mode: DesktopStart, component: String? = null) {
        when (mode) {
            DesktopStart.APP -> {
                val chosen = component?.takeIf { it.isNotBlank() } ?: return
                desktopStartFlow.value = mode
                desktopStartAppFlow.value = chosen
                AppSettings.putString(app, KEY_DESKTOP_START, mode.name)
                AppSettings.putString(app, KEY_DESKTOP_START_APP, chosen)
            }
            DesktopStart.SYSTEM_DEFAULT -> {
                desktopStartFlow.value = mode
                desktopStartAppFlow.value = null
                AppSettings.putString(app, KEY_DESKTOP_START, mode.name)
                AppSettings.putString(app, KEY_DESKTOP_START_APP, "")
            }
            DesktopStart.NONE -> {
                desktopStartFlow.value = mode
                AppSettings.putString(app, KEY_DESKTOP_START, mode.name)
            }
        }
    }

    /** The launcher menu: switch the car display back to a launcher, keeping the last choice. */
    fun useDesktopLauncher() {
        val chosen = desktopStartAppFlow.value
        if (chosen != null) setDesktopStart(DesktopStart.APP, chosen) else setDesktopStart(DesktopStart.SYSTEM_DEFAULT)
    }

    /** The launcher menu: switch the car display to Apps, keeping the launcher choice. */
    fun useDesktopApps() {
        if (!desktopAppsModeFlow.value) setDesktopAppsMode(true)
        setDesktopStart(DesktopStart.NONE)
    }

    fun setDesktopAppsMode(on: Boolean) {
        desktopAppsModeFlow.value = on
        AppSettings.putString(app, KEY_DESKTOP_APPS_MODE, on.toString())
    }

    fun setDesktopAppsLayout(layout: DesktopAppsLayout) {
        desktopAppsLayoutFlow.value = layout
        AppSettings.putString(app, KEY_DESKTOP_APPS_LAYOUT, layout.name)
    }

    fun setDesktopAppsPrimary(component: String?) {
        val chosen = component?.takeIf { it.isNotBlank() }
        desktopAppsPrimaryFlow.value = chosen
        AppSettings.putString(app, KEY_DESKTOP_APPS_PRIMARY, chosen.orEmpty())
    }

    fun setDesktopAppsSecondary(component: String?) {
        val chosen = component?.takeIf { it.isNotBlank() }
        desktopAppsSecondaryFlow.value = chosen
        AppSettings.putString(app, KEY_DESKTOP_APPS_SECONDARY, chosen.orEmpty())
    }

    fun setExperimentalFeaturesEnabled(on: Boolean) {
        experimentalFeaturesFlow.value = on
        AppSettings.putString(app, KEY_EXPERIMENTAL_FEATURES, on.toString())
    }

    fun setAdaptiveVideoEnabled(on: Boolean) {
        adaptiveVideoFlow.value = on
        AppSettings.putString(app, KEY_ADAPTIVE_VIDEO, on.toString())
    }

    fun setNavNotificationsEnabled(on: Boolean) {
        navNotificationsFlow.value = on
        AppSettings.putString(app, AppSettings.KEY_NAV_NOTIFICATIONS, on.toString())
        if (!on) com.github.trunone.gearslipdesktop.status.PhoneNotifications.clear()
    }
}
