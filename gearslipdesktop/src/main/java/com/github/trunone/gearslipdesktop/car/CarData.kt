package com.github.trunone.gearslipdesktop.car

import com.github.trunone.gearslipdesktop.Wire
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The car's sensors, decoded into real values for the Dashboard. The Test mode pages keep their
 * own raw readings; this keeps the few with a known meaning, decoded the way Android Auto's
 * SensorBatch scales them:
 *
 *   gps_location = 1 { latitude_e7 = 2; longitude_e7 = 3; accuracy_e3 = 4; altitude_e2 = 5;
 *                      speed_e3 = 6; bearing_e6 = 7 }
 *   compass = 2 { bearing_e6 = 1 }      speed = 3 { speed_e3 = 1 }  (metres per second)
 *   odometer = 5 { kms_e1 = 1 }         fuel = 6 { level = 1 (percent); range = 2 (km); low = 3 }
 *   accelerometer = 19 { acceleration_x_e3 = 1; acceleration_y_e3 = 2; acceleration_z_e3 = 3 }
 *   gyroscope = 20 { rotation_speed_x_e3 = 1; rotation_speed_y_e3 = 2; rotation_speed_z_e3 = 3 }
 *   gps_satellites = 21 { number_in_use = 1; number_in_view = 2;
 *                         satellites = 3 { prn = 1; snr_e3 = 2; used_in_fix = 3;
 *                                          azimuth_e3 = 4; elevation_e3 = 5 } }
 *
 * Accelerometer values are m/s² and gyroscope values are rad/s; satellites' azimuth/elevation are
 * degrees. Each value is null until the car first sends it, and the whole lot clears on disconnect.
 */
object CarData {

    class Location(
        val latitude: Double,
        val longitude: Double,
        val accuracyMeters: Float?,
        val altitudeMeters: Double?,
        val speedMps: Float?,
        val bearingDegrees: Float?,
    )

    /** Accelerometer reading in m/s². */
    data class Accel(val x: Float, val y: Float, val z: Float)

    /** Gyroscope reading in rad/s. */
    data class Gyro(val x: Float, val y: Float, val z: Float)

    data class Satellite(
        val prn: Int,
        val snr: Float?,
        val usedInFix: Boolean,
        val azimuthDeg: Float?,
        val elevationDeg: Float?,
        /** "G", "R", "B", "E", ... when the source names it; null for the car's PRN-only feed. */
        val constellation: String? = null,
    )

    data class GpsSatellites(
        val inUse: Int,
        val inView: Int,
        val satellites: List<Satellite>,
    )

    data class Snapshot(
        val speedMps: Float? = null,
        val odometerKm: Float? = null,
        val fuelPercent: Int? = null,
        val rangeKm: Int? = null,
        val fuelLow: Boolean? = null,
        val compassDegrees: Float? = null,
        val location: Location? = null,
        val accel: Accel? = null,
        val gyro: Gyro? = null,
        val satellites: GpsSatellites? = null,
        /** Sensor type ids the head unit advertised this session. */
        val offeredSensors: Set<Int> = emptySet(),
        /** When each kind last changed, by its SensorBatch field number. */
        val updatedAt: Map<Int, Long> = emptyMap(),
    )

    /** What the car says it is, from its service discovery: model and year. It names no maker. */
    class Model(val name: String, val year: Int?)

    private val flow = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = flow

    @Volatile var model: Model? = null
        private set

    fun onModel(name: String, year: String) {
        model = name.takeIf { it.isNotBlank() }?.let { Model(it, year.toIntOrNull()?.takeIf { y -> y > 0 }) }
    }

    fun onDiscovered(types: List<Int>) {
        flow.value = flow.value.copy(offeredSensors = types.toSet())
    }

    fun onEvent(body: ByteArray) {
        val now = System.currentTimeMillis()
        val batch = Wire.fields(body)
        var s = flow.value
        val touched = HashSet<Int>()
        // Each kind may come several times in one batch: the last is the newest.
        Wire.allBytes(batch, LOCATION).lastOrNull()?.let { bytes ->
            val f = Wire.fields(bytes)
            val lat = Wire.varint(f, 2)?.toInt()
            val lon = Wire.varint(f, 3)?.toInt()
            if (lat != null && lon != null) {
                s = s.copy(
                    location = Location(
                        lat / 1e7, lon / 1e7,
                        Wire.varint(f, 4)?.let { it / 1e3f },
                        Wire.varint(f, 5)?.let { it.toInt() / 1e2 },
                        Wire.varint(f, 6)?.let { it.toInt() / 1e3f },
                        Wire.varint(f, 7)?.let { it.toInt() / 1e6f },
                    ),
                )
                touched += LOCATION
            }
        }
        Wire.allBytes(batch, COMPASS).lastOrNull()?.let { bytes ->
            Wire.varint(Wire.fields(bytes), 1)?.let { s = s.copy(compassDegrees = it.toInt() / 1e6f); touched += COMPASS }
        }
        Wire.allBytes(batch, SPEED).lastOrNull()?.let { bytes ->
            Wire.varint(Wire.fields(bytes), 1)?.let { s = s.copy(speedMps = it.toInt() / 1e3f); touched += SPEED }
        }
        Wire.allBytes(batch, ODOMETER).lastOrNull()?.let { bytes ->
            Wire.varint(Wire.fields(bytes), 1)?.let { s = s.copy(odometerKm = it.toInt() / 10f); touched += ODOMETER }
        }
        Wire.allBytes(batch, FUEL).lastOrNull()?.let { bytes ->
            val f = Wire.fields(bytes)
            s = s.copy(
                fuelPercent = Wire.varint(f, 1)?.toInt() ?: s.fuelPercent,
                rangeKm = Wire.varint(f, 2)?.toInt() ?: s.rangeKm,
                fuelLow = Wire.varint(f, 3)?.let { it != 0L } ?: s.fuelLow,
            )
            touched += FUEL
        }
        Wire.allBytes(batch, ACCEL).lastOrNull()?.let { bytes ->
            val f = Wire.fields(bytes)
            s = s.copy(
                accel = Accel(
                    (Wire.varint(f, 1)?.toInt() ?: 0) / 1000f,
                    (Wire.varint(f, 2)?.toInt() ?: 0) / 1000f,
                    (Wire.varint(f, 3)?.toInt() ?: 0) / 1000f,
                ),
            )
            touched += ACCEL
        }
        Wire.allBytes(batch, GYRO).lastOrNull()?.let { bytes ->
            val f = Wire.fields(bytes)
            s = s.copy(
                gyro = Gyro(
                    (Wire.varint(f, 1)?.toInt() ?: 0) / 1000f,
                    (Wire.varint(f, 2)?.toInt() ?: 0) / 1000f,
                    (Wire.varint(f, 3)?.toInt() ?: 0) / 1000f,
                ),
            )
            touched += GYRO
        }
        Wire.allBytes(batch, SATELLITES).lastOrNull()?.let { bytes ->
            val f = Wire.fields(bytes)
            val sats = Wire.allBytes(f, 3).mapNotNull { satBytes ->
                val sf = Wire.fields(satBytes)
                val prn = Wire.varint(sf, 1)?.toInt() ?: return@mapNotNull null
                Satellite(
                    prn = prn,
                    snr = Wire.varint(sf, 2)?.let { it.toInt() / 1000f },
                    usedInFix = (Wire.varint(sf, 3) ?: 0L) != 0L,
                    azimuthDeg = Wire.varint(sf, 4)?.let { it.toInt() / 1000f },
                    elevationDeg = Wire.varint(sf, 5)?.let { it.toInt() / 1000f },
                )
            }
            s = s.copy(
                satellites = GpsSatellites(
                    inUse = Wire.varint(f, 1)?.toInt() ?: sats.count { it.usedInFix },
                    inView = Wire.varint(f, 2)?.toInt() ?: sats.size,
                    satellites = sats,
                ),
            )
            touched += SATELLITES
        }
        if (touched.isEmpty()) return
        flow.value = s.copy(updatedAt = s.updatedAt + touched.associateWith { now })
    }

    fun clear() {
        flow.value = Snapshot()
        model = null
    }

    const val LOCATION = 1
    const val COMPASS = 2
    const val SPEED = 3
    const val ODOMETER = 5
    const val FUEL = 6
    const val ACCEL = 19
    const val GYRO = 20
    const val SATELLITES = 21
}
