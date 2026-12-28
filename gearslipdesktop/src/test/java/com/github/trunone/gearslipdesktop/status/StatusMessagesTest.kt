package com.github.trunone.gearslipdesktop.status

import com.github.trunone.gearslipdesktop.Wire
import com.github.trunone.gearslipdesktop.string
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusMessagesTest {

    @Test
    fun `media status carries state source and position`() {
        val body = StatusMessages.mediaStatus(StatusMessages.MEDIA_PLAYING, "Spotify", 42)
        val fields = Wire.fields(body)
        assertEquals(2, Wire.varint(fields, 1)?.toInt())
        assertEquals("Spotify", Wire.string(fields, 2))
        assertEquals(42, Wire.varint(fields, 3)?.toInt())
        assertEquals(0L, Wire.varint(fields, 4))
        assertEquals(0L, Wire.varint(fields, 5))
        assertEquals(0L, Wire.varint(fields, 6))
    }

    @Test
    fun `media metadata carries track album art and duration`() {
        val art = byteArrayOf(1, 2, 3, 4)
        val body = StatusMessages.mediaMetadata("Song", "Artist", "Album", art, 185)
        val fields = Wire.fields(body)
        assertEquals("Song", Wire.string(fields, 1))
        assertEquals("Artist", Wire.string(fields, 2))
        assertEquals("Album", Wire.string(fields, 3))
        assertArrayEquals(art, Wire.bytes(fields, 4))
        assertEquals(185L, Wire.varint(fields, 6))

        val noArt = Wire.fields(StatusMessages.mediaMetadata("Song", "", "", null, 0))
        assertNull(Wire.bytes(noArt, 4))
        assertNull(Wire.varint(noArt, 6))
    }

    @Test
    fun `phone status encodes no calls as empty and a call inside field one`() {
        assertTrue(StatusMessages.phoneStatus(null).isEmpty())

        val body = StatusMessages.phoneStatus(
            StatusMessages.Call(StatusMessages.PHONE_INCOMING, 0, "+15550100", "Test Caller"),
        )
        val call = Wire.bytes(Wire.fields(body), 1)!!
        val fields = Wire.fields(call)
        assertEquals(StatusMessages.PHONE_INCOMING, Wire.varint(fields, 1)?.toInt())
        assertEquals(0L, Wire.varint(fields, 2))
        assertEquals("+15550100", Wire.string(fields, 3))
        assertEquals("Test Caller", Wire.string(fields, 4))

        val active = Wire.bytes(
            Wire.fields(StatusMessages.phoneStatus(StatusMessages.Call(StatusMessages.PHONE_IN_CALL, 17))),
            1,
        )!!
        val activeFields = Wire.fields(active)
        assertEquals(StatusMessages.PHONE_IN_CALL, Wire.varint(activeFields, 1)?.toInt())
        assertEquals(17L, Wire.varint(activeFields, 2))
        assertEquals("", Wire.string(activeFields, 3))
        assertEquals("", Wire.string(activeFields, 4))

        val muted = Wire.bytes(
            Wire.fields(StatusMessages.phoneStatus(StatusMessages.Call(StatusMessages.PHONE_MUTED, 5))),
            1,
        )!!
        assertEquals(StatusMessages.PHONE_MUTED, Wire.varint(Wire.fields(muted), 1)?.toInt())
    }

    @Test
    fun `navigation status turn and distance encode the protocol fields`() {
        assertEquals(StatusMessages.NAV_ACTIVE, Wire.varint(Wire.fields(StatusMessages.navStatus(1)), 1)?.toInt())
        assertEquals(StatusMessages.NAV_INACTIVE, Wire.varint(Wire.fields(StatusMessages.navStatus(2)), 1)?.toInt())
        assertEquals(StatusMessages.NAV_REROUTING, Wire.varint(Wire.fields(StatusMessages.navStatus(3)), 1)?.toInt())

        val turn = Wire.fields(StatusMessages.navTurn("Test Road", 2, 4, exitNumber = 3, exitAngle = 90))
        assertEquals("Test Road", Wire.string(turn, 1))
        assertEquals(2, Wire.varint(turn, 2)?.toInt())
        assertEquals(4, Wire.varint(turn, 3)?.toInt())
        assertNull(Wire.varint(turn, 4))
        assertEquals(3, Wire.varint(turn, 5)?.toInt())
        assertEquals(90, Wire.varint(turn, 6)?.toInt())

        val plainTurn = Wire.fields(StatusMessages.navTurn("", 3, 0))
        assertNull(Wire.varint(plainTurn, 5))
        assertNull(Wire.varint(plainTurn, 6))

        val distance = Wire.fields(StatusMessages.navDistance(200, 8, 200_000, 1))
        assertEquals(200, Wire.varint(distance, 1)?.toInt())
        assertEquals(8L, Wire.varint(distance, 2))
        assertEquals(200_000L, Wire.varint(distance, 3))
        assertEquals(1, Wire.varint(distance, 4)?.toInt())
    }
}
