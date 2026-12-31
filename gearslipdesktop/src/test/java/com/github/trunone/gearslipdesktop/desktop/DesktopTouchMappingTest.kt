package com.github.trunone.gearslipdesktop.desktop

import com.github.trunone.gearslipdesktop.mapTouchToDisplay
import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopTouchMappingTest {

    @Test
    fun sameDisplayAndFrameSizeLeavesTouchesUnchanged() {
        assertEquals(400f to 240f, mapTouchToDisplay(400f, 240f, 800, 480, 800, 480))
        assertEquals(0f to 0f, mapTouchToDisplay(0f, 0f, 1280, 720, 1280, 720))
        assertEquals(1279f to 719f, mapTouchToDisplay(1279f, 719f, 1280, 720, 1280, 720))
    }

    @Test
    fun changedLogicalDisplaySizeScalesTouchesToMatchTheDisplay() {
        // A virtual display created at 800x480 can report another logical size after its density
        // changes; a touch in the middle of the frame must stay in the middle, not drift.
        assertEquals(600f to 360f, mapTouchToDisplay(400f, 240f, 800, 480, 1200, 720))
        assertEquals(1198.5f to 718.5f, mapTouchToDisplay(799f, 479f, 800, 480, 1200, 720))
    }

    @Test
    fun marginsUseTheLogicalDesktopSizeAsTheirSource() {
        // A 640x360 display region after margins drawn on a 1280x720 logical display.
        assertEquals(0f to 0f, mapTouchToDisplay(0f, 0f, 640, 360, 1280, 720))
        assertEquals(400f to 320f, mapTouchToDisplay(200f, 160f, 640, 360, 1280, 720))
        assertEquals(1278f to 718f, mapTouchToDisplay(639f, 359f, 640, 360, 1280, 720))
    }

    @Test
    fun splitHalvesMapIntoTheirOwnDisplaySizes() {
        val geometry = DesktopSplitGeometry(1024, 600)

        fun mapFrameTouch(x: Float, y: Float, targetWidth: Int, targetHeight: Int): Pair<Float, Float> {
            val slot = geometry.slotAt(x)
            return mapTouchToDisplay(
                geometry.localX(slot, x), y,
                geometry.slotWidth(slot), geometry.height,
                targetWidth, targetHeight,
            )
        }

        assertEquals(512f to 600f, mapFrameTouch(256f, 300f, 1024, 1200))
        assertEquals(512f to 600f, mapFrameTouch(768f, 300f, 1024, 1200))
        assertEquals(0f to 0f, mapFrameTouch(512f, 0f, 1024, 1200))
        assertEquals(1023f to 1199f, mapFrameTouch(1024f, 600f, 1024, 1200))
    }

    @Test
    fun outOfBoundsTouchesAreClampedToTheDisplay() {
        assertEquals(99f to 49f, mapTouchToDisplay(999f, 110f, 200, 100, 100, 50))
        assertEquals(199f to 0f, mapTouchToDisplay(999f, -10f, 200, 100, 200, 100))
        assertEquals(0f to 0f, mapTouchToDisplay(-50f, -50f, 200, 100, 100, 50))
    }

    @Test
    fun missingSizesFallBackToTheUnscaledPoint() {
        assertEquals(12.5f to 34.5f, mapTouchToDisplay(12.5f, 34.5f, 800, 480, 0, 720))
        assertEquals(12.5f to 34.5f, mapTouchToDisplay(12.5f, 34.5f, 0, 0, 1200, 720))
    }
}
