package com.github.trunone.gearslipdesktop.car

import com.github.trunone.gearslipdesktop.Protobuf
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class CarDataTest {
    @After fun reset() = CarData.clear()

    private fun batch(field: Int, body: ByteArray) = Protobuf.bytesField(field, body)

    @Test fun `speed odometer and fuel come out in real units`() {
        CarData.onEvent(
            batch(CarData.SPEED, Protobuf.varintField(1, 12_500)) +
                batch(CarData.ODOMETER, Protobuf.varintField(1, 123_456)) +
                batch(CarData.FUEL, Protobuf.varintField(1, 42) + Protobuf.varintField(2, 380) + Protobuf.varintField(3, 0)),
        )
        val s = CarData.state.value
        assertEquals(12.5f, s.speedMps!!, 0.001f)
        assertEquals(12_345.6f, s.odometerKm!!, 0.01f)
        assertEquals(42, s.fuelPercent)
        assertEquals(380, s.rangeKm)
        assertEquals(false, s.fuelLow)
        assertTrue(s.updatedAt.keys.containsAll(listOf(CarData.SPEED, CarData.ODOMETER, CarData.FUEL)))
    }

    @Test fun `a location west and south of zero keeps its sign`() {
        CarData.onEvent(
            batch(
                CarData.LOCATION,
                Protobuf.varintField(2, -337_000_000) + Protobuf.varintField(3, -706_000_000) +
                    Protobuf.varintField(7, 90_000_000),
            ),
        )
        val l = CarData.state.value.location!!
        assertEquals(-33.7, l.latitude, 1e-6)
        assertEquals(-70.6, l.longitude, 1e-6)
        assertEquals(90f, l.bearingDegrees!!, 0.001f)
        assertNull(l.accuracyMeters)
    }

    @Test fun `the newest reading in a batch wins, and fuel keeps what a later batch leaves out`() {
        CarData.onEvent(batch(CarData.FUEL, Protobuf.varintField(1, 50) + Protobuf.varintField(2, 400)))
        CarData.onEvent(
            batch(CarData.COMPASS, Protobuf.varintField(1, 10_000_000)) +
                batch(CarData.COMPASS, Protobuf.varintField(1, 20_000_000)) +
                batch(CarData.FUEL, Protobuf.varintField(1, 49)),
        )
        val s = CarData.state.value
        assertEquals(20f, s.compassDegrees!!, 0.001f)
        assertEquals(49, s.fuelPercent)
        assertEquals(400, s.rangeKm)
    }

    @Test fun `a car that names no model or year leaves them unknown`() {
        CarData.onModel("", "0")
        assertNull(CarData.model)
        CarData.onModel("Clio", "0")
        assertEquals("Clio", CarData.model?.name)
        assertNull(CarData.model?.year)
    }

    @Test fun `accelerometer and gyroscope decode milli units with signs`() {
        CarData.onEvent(
            batch(
                CarData.ACCEL,
                Protobuf.varintField(1, 1_180) + Protobuf.varintField(2, -390) + Protobuf.varintField(3, 9_810),
            ) + batch(
                CarData.GYRO,
                Protobuf.varintField(1, 35) + Protobuf.varintField(2, -17) + Protobuf.varintField(3, 209),
            ),
        )
        val s = CarData.state.value
        val accel = s.accel!!
        assertEquals(1.18f, accel.x, 0.0001f)
        assertEquals(-0.39f, accel.y, 0.0001f)
        assertEquals(9.81f, accel.z, 0.0001f)
        val gyro = s.gyro!!
        assertEquals(0.035f, gyro.x, 0.0001f)
        assertEquals(-0.017f, gyro.y, 0.0001f)
        assertEquals(0.209f, gyro.z, 0.0001f)
        assertTrue(s.updatedAt.keys.containsAll(listOf(CarData.ACCEL, CarData.GYRO)))
    }

    @Test fun `gps satellites decode counts, fix use and sky positions`() {
        val sat5 = Protobuf.varintField(1, 5) + Protobuf.varintField(2, 42_000) + Protobuf.varintField(3, 1) +
            Protobuf.varintField(4, 62_000) + Protobuf.varintField(5, 45_000)
        val sat7 = Protobuf.varintField(1, 7) + Protobuf.varintField(2, 30_000) + Protobuf.varintField(3, 0)
        CarData.onEvent(
            batch(
                CarData.SATELLITES,
                Protobuf.varintField(1, 9) + Protobuf.varintField(2, 13) +
                    Protobuf.bytesField(3, sat5) + Protobuf.bytesField(3, sat7),
            ),
        )
        val sats = CarData.state.value.satellites!!
        assertEquals(9, sats.inUse)
        assertEquals(13, sats.inView)
        assertEquals(2, sats.satellites.size)
        val first = sats.satellites[0]
        assertEquals(5, first.prn)
        assertEquals(42f, first.snr!!, 0.001f)
        assertTrue(first.usedInFix)
        assertEquals(62f, first.azimuthDeg!!, 0.001f)
        assertEquals(45f, first.elevationDeg!!, 0.001f)
        assertNull(first.constellation)
        val second = sats.satellites[1]
        assertEquals(7, second.prn)
        assertFalse(second.usedInFix)
        assertNull(second.azimuthDeg)
        assertNull(second.elevationDeg)
    }

    @Test fun `satellite counts fall back to the list when the header omits them`() {
        val used = Protobuf.varintField(1, 3) + Protobuf.varintField(3, 1) + Protobuf.varintField(4, 10_000) + Protobuf.varintField(5, 50_000)
        val unused = Protobuf.varintField(1, 4) + Protobuf.varintField(3, 0) + Protobuf.varintField(4, 20_000) + Protobuf.varintField(5, 20_000)
        CarData.onEvent(batch(CarData.SATELLITES, Protobuf.bytesField(3, used) + Protobuf.bytesField(3, unused)))
        val sats = CarData.state.value.satellites!!
        assertEquals(1, sats.inUse)
        assertEquals(2, sats.inView)
    }

    @Test fun `offered sensors are remembered while values update and cleared on disconnect`() {
        CarData.onDiscovered(listOf(3, 19, 20, 21))
        assertEquals(setOf(3, 19, 20, 21), CarData.state.value.offeredSensors)
        CarData.onEvent(batch(CarData.SPEED, Protobuf.varintField(1, 10_000)))
        assertEquals(setOf(3, 19, 20, 21), CarData.state.value.offeredSensors)
        assertEquals(10f, CarData.state.value.speedMps!!, 0.001f)
        CarData.clear()
        val empty = CarData.state.value
        assertNull(empty.speedMps)
        assertNull(empty.accel)
        assertNull(empty.gyro)
        assertNull(empty.satellites)
        assertTrue(empty.offeredSensors.isEmpty())
    }
}
