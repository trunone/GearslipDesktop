package com.github.trunone.gearslipdesktop.car

import android.view.KeyEvent

/**
 * The car's own buttons. The head unit sends Android keycodes as they are, so the numbers here
 * are android.view.KeyEvent's. Desktop mode hands every key to its display through [desktopSink];
 * a projected preview or test screen can receive focus keys through [focusSink].
 */
object CarKeys {

    /** Delivers an Android key event to a projected screen; set while one is showing. */
    @Volatile var focusSink: ((keyCode: Int, down: Boolean) -> Unit)? = null

    /** Desktop mode's key handler: while the phone's own launcher is on the car screen, every
     *  car button goes here as a system event. */
    @Volatile var desktopSink: ((keyCode: Int, down: Boolean, longPress: Boolean) -> Boolean)? = null

    /** Every key worth asking the head unit for. */
    val WANTED = listOf(
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_STOP,
        KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_VOICE_ASSIST,
        KeyEvent.KEYCODE_CALL, KeyEvent.KEYCODE_ENDCALL,
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
        KEYCODE_ROTARY_CONTROLLER, KEYCODE_MEDIA, KEYCODE_NAVIGATION, KEYCODE_TEL,
    )

    /** One key edge from the head unit. Returns false for a key nothing here knows. */
    fun onKey(keyCode: Int, down: Boolean, longPress: Boolean): Boolean {
        desktopSink?.let { sink -> if (sink(keyCode, down, longPress)) return true }
        if (keyCode in FOCUS_KEYS) {
            focusSink?.invoke(keyCode, down)
            return true
        }
        return keyCode in WANTED
    }

    /** A turn of the rotary knob: each click moves focus one step, like Tab or Shift+Tab. */
    fun onRotate(delta: Int) {
        desktopSink?.let { sink ->
            val code = if (delta > 0) KeyEvent.KEYCODE_TAB else KEYCODE_SHIFT_TAB
            repeat(kotlin.math.abs(delta).coerceAtMost(MAX_ROTARY_STEPS)) {
                sink(code, true, false)
                sink(code, false, false)
            }
            return
        }
        val sink = focusSink ?: return
        val code = if (delta > 0) KeyEvent.KEYCODE_TAB else KEYCODE_SHIFT_TAB
        repeat(kotlin.math.abs(delta).coerceAtMost(MAX_ROTARY_STEPS)) {
            sink(code, true)
            sink(code, false)
        }
    }

    // aap_protobuf's KeyCode.proto: car-only keys past the end of Android's own range.
    const val KEYCODE_ROTARY_CONTROLLER = 65536
    const val KEYCODE_MEDIA = 65537
    const val KEYCODE_NAVIGATION = 65538
    const val KEYCODE_TEL = 65540

    /** Stands in for Shift+Tab: the sink sends Tab with the shift meta state. */
    const val KEYCODE_SHIFT_TAB = -KeyEvent.KEYCODE_TAB

    private const val MAX_ROTARY_STEPS = 5

    private val FOCUS_KEYS = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
    )
}
