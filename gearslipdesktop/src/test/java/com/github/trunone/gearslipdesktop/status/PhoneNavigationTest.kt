package com.github.trunone.gearslipdesktop.status

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNavigationTest {

    @Test
    fun `google maps distance title and instruction text parse`() {
        val turn = PhoneNavigation.parse(
            key = "maps",
            packageName = "com.google.android.apps.maps",
            title = "0.2 km",
            text = "Turn right onto Test Road",
            bigText = "",
        )!!
        assertEquals("Test Road", turn.road)
        assertEquals(4, turn.event)
        assertEquals(NavTurn.SIDE_RIGHT, turn.side)
        assertEquals(200, turn.distance?.meters)
        assertEquals(200L, turn.distance?.displayE3)
        assertEquals(2, turn.distance?.unit)
        assertFalse(turn.rerouting)
    }

    @Test
    fun `waze instruction title and distance in big text parse`() {
        val turn = PhoneNavigation.parse(
            key = "waze",
            packageName = "com.waze",
            title = "Keep left onto A1",
            text = "",
            bigText = "500 m",
        )!!
        assertEquals("A1", turn.road)
        assertEquals(3, turn.event)
        assertEquals(NavTurn.SIDE_LEFT, turn.side)
        assertEquals(500, turn.distance?.meters)
        assertEquals(500_000L, turn.distance?.displayE3)
        assertEquals(1, turn.distance?.unit)
    }

    @Test
    fun `roundabout keeps the exit number and drops the instruction into the road`() {
        val turn = PhoneNavigation.parse(
            key = "maps",
            packageName = "com.google.android.apps.maps",
            title = "At the roundabout, take the 2nd exit onto B",
            text = "200 m",
            bigText = "",
        )!!
        assertEquals(13, turn.event)
        assertEquals(NavTurn.SIDE_UNSPECIFIED, turn.side)
        assertEquals(2, turn.exitNumber)
        assertEquals("B", turn.road)
        assertEquals(200, turn.distance?.meters)
    }

    @Test
    fun `u turn sharp turn and destination map to their events`() {
        val uTurn = PhoneNavigation.parse("k", "maps", "Make a U-turn", "50 m", "")!!
        assertEquals(6, uTurn.event)
        assertEquals(NavTurn.SIDE_UNSPECIFIED, uTurn.side)
        assertEquals(50_000L, uTurn.distance?.displayE3)
        assertEquals(1, uTurn.distance?.unit)

        val sharp = PhoneNavigation.parse("k", "maps", "Sharp left onto C", "100 yd", "")!!
        assertEquals(5, sharp.event)
        assertEquals(NavTurn.SIDE_LEFT, sharp.side)
        assertEquals(91, sharp.distance?.meters)
        assertEquals(5, sharp.distance?.unit)

        val destination = PhoneNavigation.parse("k", "maps", "Arrive at destination", "20 m", "")!!
        assertEquals(19, destination.event)
    }

    @Test
    fun `rerouting and empty notifications are handled`() {
        val rerouting = PhoneNavigation.parse("k", "maps", "Rerouting...", "0.1 km", "")
        assertNotNull(rerouting)
        assertTrue(rerouting!!.rerouting)
        assertEquals(100, rerouting.distance?.meters)

        assertNull(PhoneNavigation.parse("k", "maps", "", "", ""))
    }

    @Test
    fun `road extraction keeps unknown instructions intact`() {
        assertEquals("Main St", PhoneNavigation.roadOf("Turn right onto Main St"))
        assertEquals("Main St", PhoneNavigation.roadOf("Turn left on Main St"))
        assertEquals("Straight ahead", PhoneNavigation.roadOf("Straight ahead"))
    }
}
