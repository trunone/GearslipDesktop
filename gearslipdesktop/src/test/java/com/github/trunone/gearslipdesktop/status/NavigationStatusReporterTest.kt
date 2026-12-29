package com.github.trunone.gearslipdesktop.status

import com.github.trunone.gearslipdesktop.Wire
import com.github.trunone.gearslipdesktop.string
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationStatusReporterTest {

    private data class Sent(val id: Int, val body: ByteArray)

    private class Rig(
        var notifications: Boolean = false,
        var turn: NavTurn? = null,
        var alert: NavAlert? = null,
    ) {
        var now = 0L
        val sent = mutableListOf<Sent>()
        val reporter = NavigationStatusReporter(
            channelId = 5,
            minimumIntervalMs = 0L,
            notificationsEnabled = { notifications },
            turnProvider = { turn },
            alertProvider = { alert },
            clock = { now },
            alertDurationMs = 5_000L,
        ) { id, body -> sent += Sent(id, body) }

        fun start(atMs: Long = 0L) {
            now = atMs
            reporter.beginSession(atMs)
            reporter.onMessage(StatusMessages.NAV_START, ByteArray(0))
        }

        fun step(atMs: Long) {
            now = atMs
            reporter.stepAt(atMs)
        }
    }

    private val turn = NavTurn(
        key = "maps",
        packageName = "com.google.android.apps.maps",
        road = "Main St",
        event = 4,
        side = NavTurn.SIDE_RIGHT,
        distance = NavDistance(200, 200_000L, 2, "200 m"),
    )

    private fun navStatus(sent: Sent): Int =
        Wire.varint(Wire.fields(sent.body), 1)!!.toInt()

    private fun road(sent: Sent): String = Wire.string(Wire.fields(sent.body), 1)

    @Test
    fun `notification is shown as navigation guidance then clears`() {
        val rig = Rig(notifications = true)
        rig.start(0)
        rig.alert = NavAlert("msg", "Alice: Hello", 1_000)
        rig.step(1_000)

        assertEquals(3, rig.sent.size)
        assertEquals(StatusMessages.NAV_STATUS, rig.sent[0].id)
        assertEquals(StatusMessages.NAV_ACTIVE, navStatus(rig.sent[0]))
        assertEquals(StatusMessages.NAV_TURN, rig.sent[1].id)
        val turnFields = Wire.fields(rig.sent[1].body)
        assertEquals("Alice: Hello", Wire.string(turnFields, 1))
        assertEquals(NavTurn.SIDE_UNSPECIFIED, Wire.varint(turnFields, 2)?.toInt())
        assertEquals(14, Wire.varint(turnFields, 3)?.toInt())
        assertEquals(StatusMessages.NAV_DISTANCE, rig.sent[2].id)
        assertEquals(0, Wire.varint(Wire.fields(rig.sent[2].body), 1)?.toInt())

        rig.step(2_000)
        rig.step(5_999)
        assertEquals(3, rig.sent.size)

        rig.step(6_000)
        assertEquals(4, rig.sent.size)
        assertEquals(StatusMessages.NAV_STATUS, rig.sent[3].id)
        assertEquals(StatusMessages.NAV_INACTIVE, navStatus(rig.sent[3]))
    }

    @Test
    fun `real turn guidance returns after a notification`() {
        val rig = Rig(notifications = true, turn = turn)
        rig.start(0)
        rig.step(0)
        assertEquals(3, rig.sent.size)
        assertEquals("Main St", road(rig.sent[1]))

        rig.alert = NavAlert("msg", "Bob: On my way", 1_000)
        rig.step(1_000)
        assertEquals(5, rig.sent.size)
        assertEquals(StatusMessages.NAV_TURN, rig.sent[3].id)
        assertEquals("Bob: On my way", road(rig.sent[3]))
        assertEquals(StatusMessages.NAV_DISTANCE, rig.sent[4].id)
        assertEquals(0, Wire.varint(Wire.fields(rig.sent[4].body), 1)?.toInt())

        rig.step(6_000)
        assertEquals(7, rig.sent.size)
        assertEquals(StatusMessages.NAV_TURN, rig.sent[5].id)
        assertEquals("Main St", road(rig.sent[5]))
        assertEquals(StatusMessages.NAV_DISTANCE, rig.sent[6].id)
        assertEquals(200, Wire.varint(Wire.fields(rig.sent[6].body), 1)?.toInt())
    }

    @Test
    fun `notifications are ignored while disabled and old ones do not replay`() {
        val rig = Rig(notifications = false, turn = turn)
        rig.start(0)
        rig.step(0)
        val baseline = rig.sent.size
        rig.alert = NavAlert("msg", "Hidden", 1_000)
        rig.step(1_000)
        assertEquals(baseline, rig.sent.size)
        assertTrue(rig.sent.none { it.id == StatusMessages.NAV_TURN && road(it) == "Hidden" })

        rig.notifications = true
        rig.step(2_000)
        assertEquals(baseline, rig.sent.size)
        assertTrue(rig.sent.none { road(it) == "Hidden" })

        rig.alert = NavAlert("msg2", "Shown", 3_000)
        rig.step(3_000)
        assertTrue(rig.sent.any { it.id == StatusMessages.NAV_TURN && road(it) == "Shown" })
    }

    @Test
    fun `turn and distance are resent after rerouting ends`() {
        val rig = Rig(notifications = true, turn = turn)
        rig.start(0)
        rig.step(0)
        assertEquals(3, rig.sent.size)
        assertEquals("Main St", road(rig.sent[1]))

        rig.turn = turn.copy(rerouting = true)
        rig.step(1_000)
        assertEquals(4, rig.sent.size)
        assertEquals(StatusMessages.NAV_STATUS, rig.sent[3].id)
        assertEquals(StatusMessages.NAV_REROUTING, navStatus(rig.sent[3]))

        rig.turn = turn
        rig.step(2_000)
        assertEquals(7, rig.sent.size)
        assertEquals(StatusMessages.NAV_STATUS, rig.sent[4].id)
        assertEquals(StatusMessages.NAV_ACTIVE, navStatus(rig.sent[4]))
        assertEquals(StatusMessages.NAV_TURN, rig.sent[5].id)
        assertEquals("Main St", road(rig.sent[5]))
        assertEquals(StatusMessages.NAV_DISTANCE, rig.sent[6].id)
        assertEquals(200, Wire.varint(Wire.fields(rig.sent[6].body), 1)?.toInt())
    }

    @Test
    fun `car stop suppresses notifications`() {
        val rig = Rig(notifications = true)
        rig.start(0)
        rig.reporter.onMessage(StatusMessages.NAV_STOP, ByteArray(0))
        rig.alert = NavAlert("msg", "Quiet", 1_000)
        rig.step(1_000)
        assertTrue(rig.sent.isEmpty())
    }
}
