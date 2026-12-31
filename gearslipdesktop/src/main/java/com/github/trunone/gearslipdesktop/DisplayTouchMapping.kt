package com.github.trunone.gearslipdesktop

/**
 * Maps a touch point from the pixel space an image was laid out in ([fromWidth] x [fromHeight])
 * onto the pixel space Android reports for the display receiving the touch ([toWidth] x
 * [toHeight]). They are normally the same; a virtual display can report a different logical size
 * when its density or display configuration changes, and touches must follow what is actually
 * shown rather than the size that was requested when the display was made.
 */
internal fun mapTouchToDisplay(
    x: Float,
    y: Float,
    fromWidth: Int,
    fromHeight: Int,
    toWidth: Int,
    toHeight: Int,
): Pair<Float, Float> {
    if (fromWidth <= 0 || fromHeight <= 0 || toWidth <= 0 || toHeight <= 0) return x to y
    val mappedX = (x * toWidth / fromWidth).coerceIn(0f, (toWidth - 1).coerceAtLeast(0).toFloat())
    val mappedY = (y * toHeight / fromHeight).coerceIn(0f, (toHeight - 1).coerceAtLeast(0).toFloat())
    return mappedX to mappedY
}
