package com.github.trunone.gearslipdesktop.car

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The car display's geometry and matched vehicle profile, shared between the session runner
 * and the screens that draw on the car display (Dashboard, Desktop, Test and the phone preview).
 */
object CarEnvironment {

    /** The projected frame's real geometry, for anything that has to lay out against it. */
    data class Frame(val width: Int, val height: Int, val densityDpi: Int)

    private val frameFlow = MutableStateFlow(Frame(800, 480, 160))
    val frame: StateFlow<Frame> = frameFlow

    /** The density the car reported; [frame] carries the one the car screen and its apps draw at. */
    private var carDensityDpi = 160

    private val vehicleFlow = MutableStateFlow("")
    private val insetsFlow = MutableStateFlow(com.github.trunone.gearslipdesktop.Insets.NONE)

    /** Name of the matched vehicle profile, for the connection info. */
    val vehicle: StateFlow<String> = vehicleFlow

    /** How much of the video frame the screen keeps clear, from the matched vehicle profile. */
    val insets: StateFlow<com.github.trunone.gearslipdesktop.Insets> = insetsFlow

    /** Live adjustment from the vehicle profile; not persisted until saved to the profile. */
    fun setInsets(insets: com.github.trunone.gearslipdesktop.Insets) {
        insetsFlow.value = insets
    }

    fun setVehicle(name: String, insets: com.github.trunone.gearslipdesktop.Insets) {
        vehicleFlow.value = name
        insetsFlow.value = insets
    }

    var appContext: Context? = null
        private set
    private var running = false

    fun setDisplay(width: Int, height: Int, densityDpi: Int) {
        carDensityDpi = densityDpi
        val dpi = CarSettings.effectiveDensity(densityDpi)
        frameFlow.value = Frame(width, height, dpi)
    }

    /**
     * Takes up the density setting. It's read only as a session starts, so the display and the
     * screens on it can't disagree mid-drive; a session with no car behind it, the preview, asks here.
     */
    fun applyDensity() {
        frameFlow.value = frameFlow.value.copy(densityDpi = CarSettings.effectiveDensity(carDensityDpi))
    }

    fun start(context: Context) {
        if (running) return
        running = true
        appContext = context.applicationContext
    }

    fun stop() {
        running = false
    }
}
