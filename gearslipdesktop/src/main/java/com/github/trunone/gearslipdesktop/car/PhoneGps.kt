package com.github.trunone.gearslipdesktop.car

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Phone GPS fallback for the dashboard's GPS page: used only when the car does not offer its own
 * location or satellite sensors. It stays on the phone, needs the granted location permission,
 * and runs only while the dashboard is on screen.
 */
object PhoneGps {
    private val locationFlow = MutableStateFlow<CarData.Location?>(null)
    val location: StateFlow<CarData.Location?> = locationFlow.asStateFlow()

    private val satellitesFlow = MutableStateFlow<CarData.GpsSatellites?>(null)
    val satellites: StateFlow<CarData.GpsSatellites?> = satellitesFlow.asStateFlow()

    private var manager: LocationManager? = null
    private var listener: LocationListener? = null
    private var gnss: GnssStatus.Callback? = null
    private var running = false
    private var lastFixAtMs = 0L

    @SuppressLint("MissingPermission")
    fun start(context: Context) {
        if (running) return
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val lm = app.getSystemService(LocationManager::class.java) ?: return
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                accept(location)
            }

            @Deprecated("Deprecated in Java")
            override fun onProviderEnabled(provider: String) = Unit
            @Deprecated("Deprecated in Java")
            override fun onProviderDisabled(provider: String) = Unit
        }
        val cb = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                val list = buildList {
                    for (i in 0 until status.satelliteCount) {
                        val used = runCatching { status.usedInFix(i) }.getOrDefault(false)
                        val az = runCatching { status.getAzimuthDegrees(i) }.getOrNull()
                        val el = runCatching { status.getElevationDegrees(i) }.getOrNull()
                        val snr = runCatching { status.getCn0DbHz(i) }.getOrNull()
                        val prn = runCatching { status.getSvid(i) }.getOrNull() ?: continue
                        val kind = runCatching { constellationName(status.getConstellationType(i)) }.getOrNull()
                        add(
                            CarData.Satellite(
                                prn = prn,
                                snr = snr,
                                usedInFix = used,
                                azimuthDeg = az,
                                elevationDeg = el,
                                constellation = kind,
                            ),
                        )
                    }
                }
                if (list.isNotEmpty() || satellitesFlow.value != null) {
                    satellitesFlow.value = CarData.GpsSatellites(
                        inUse = list.count { it.usedInFix },
                        inView = list.size,
                        satellites = list,
                    )
                }
            }
        }
        runCatching {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { lm.isProviderEnabled(it) }
            if (providers.isEmpty()) return
            providers.forEach { lm.requestLocationUpdates(it, 1_000L, 0f, l, Looper.getMainLooper()) }
            lm.registerGnssStatusCallback(app.mainExecutor, cb)
            manager = lm
            listener = l
            gnss = cb
            running = true
            val last = providers.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
                .maxByOrNull { it.time }
            if (last != null) accept(last)
        }.onFailure {
            stopInternal()
        }
    }

    fun stop() {
        if (!running && manager == null) {
            locationFlow.value = null
            satellitesFlow.value = null
            return
        }
        stopInternal()
        locationFlow.value = null
        satellitesFlow.value = null
        lastFixAtMs = 0L
    }

    private fun stopInternal() {
        val lm = manager
        listener?.let { l -> runCatching { lm?.removeUpdates(l) } }
        gnss?.let { cb -> runCatching { lm?.unregisterGnssStatusCallback(cb) } }
        manager = null
        listener = null
        gnss = null
        running = false
    }

    private fun accept(location: Location) {
        val now = System.currentTimeMillis()
        if (now - lastFixAtMs < 2_000L && locationFlow.value != null && !location.hasAccuracy()) return
        lastFixAtMs = now
        locationFlow.value = CarData.Location(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
            altitudeMeters = if (location.hasAltitude()) location.altitude else null,
            speedMps = if (location.hasSpeed()) location.speed else null,
            bearingDegrees = if (location.hasBearing()) location.bearing else null,
        )
    }

    private fun constellationName(type: Int): String? = when (type) {
        GnssStatus.CONSTELLATION_GPS -> "G"
        GnssStatus.CONSTELLATION_GLONASS -> "R"
        GnssStatus.CONSTELLATION_BEIDOU -> "B"
        GnssStatus.CONSTELLATION_GALILEO -> "E"
        GnssStatus.CONSTELLATION_QZSS -> "Q"
        GnssStatus.CONSTELLATION_SBAS -> "S"
        GnssStatus.CONSTELLATION_IRNSS -> "I"
        else -> null
    }
}
