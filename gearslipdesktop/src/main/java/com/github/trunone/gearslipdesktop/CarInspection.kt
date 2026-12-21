package com.github.trunone.gearslipdesktop

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * What the last connected head unit advertised in its ServiceDiscoveryResponse: the Android
 * Auto APIs and channels it offers. Shown under Connection on the phone so a driver can see
 * what a car supports (and what it leaves out) without digging through a session log.
 *
 * The raw response is kept in the app's files directory, so the inspection is still there
 * after the phone restarts; only the parsed pieces are shown, never the serial number.
 */
object CarInspection {

    data class Snapshot(
        val seenAtMs: Long,
        val wireless: Boolean,
        val info: ServiceDiscovery.HeadUnitInfo,
        val mainVideo: ServiceDiscovery.VideoService?,
        val clusterVideo: ServiceDiscovery.VideoService?,
        val input: ServiceDiscovery.InputService?,
        val audio: List<ServiceDiscovery.AudioService>,
        val mic: ServiceDiscovery.AudioService?,
        val sensorTypes: List<Int>,
        val mediaStatusChannel: Int?,
        val phoneStatusChannel: Int?,
        val navStatus: ServiceDiscovery.NavStatusService?,
        val bluetooth: ServiceDiscovery.BluetoothService?,
        val wifiProjectionChannel: Int?,
        val vendors: List<ServiceDiscovery.VendorService>,
    ) {
        fun audioFor(streamType: Int): List<ServiceDiscovery.AudioService> =
            audio.filter { it.streamType == streamType }
    }

    private const val PREFS = "car_inspection"
    private const val KEY_AT = "at_ms"
    private const val KEY_WIRELESS = "wireless"
    private const val FILE = "last-service-discovery.bin"

    private val _snapshot = MutableStateFlow<Snapshot?>(null)
    val snapshot: StateFlow<Snapshot?> = _snapshot.asStateFlow()
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val app = context.applicationContext
            val file = File(app.filesDir, FILE)
            if (!file.isFile) return@runCatching
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _snapshot.value = parse(
                file.readBytes(),
                prefs.getLong(KEY_AT, file.lastModified()),
                prefs.getBoolean(KEY_WIRELESS, false),
            )
        }
    }

    fun record(context: Context, response: ByteArray, wireless: Boolean) {
        val seenAt = System.currentTimeMillis()
        val snapshot = runCatching { parse(response, seenAt, wireless) }.getOrNull() ?: return
        _snapshot.value = snapshot
        runCatching {
            val app = context.applicationContext
            File(app.filesDir, FILE).writeBytes(response)
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong(KEY_AT, seenAt)
                .putBoolean(KEY_WIRELESS, wireless)
                .apply()
        }
    }

    private fun parse(response: ByteArray, seenAtMs: Long, wireless: Boolean): Snapshot {
        val main = ServiceDiscovery.findVideoService(response)
        return Snapshot(
            seenAtMs = seenAtMs,
            wireless = wireless,
            info = ServiceDiscovery.findHeadUnitInfo(response),
            mainVideo = main,
            clusterVideo = ServiceDiscovery.findClusterVideoService(response),
            input = ServiceDiscovery.findInputService(response, main?.displayId ?: 0),
            audio = ServiceDiscovery.findAudioServices(response),
            mic = ServiceDiscovery.findMicService(response),
            sensorTypes = ServiceDiscovery.findSensorService(response)?.types.orEmpty(),
            mediaStatusChannel = ServiceDiscovery.findMediaStatusChannel(response),
            phoneStatusChannel = ServiceDiscovery.findPhoneStatusChannel(response),
            navStatus = ServiceDiscovery.findNavStatusService(response),
            bluetooth = ServiceDiscovery.findBluetoothService(response),
            wifiProjectionChannel = ServiceDiscovery.findWifiProjectionService(response),
            vendors = ServiceDiscovery.findVendorServices(response),
        )
    }
}
