package com.github.trunone.gearslipdesktop.status

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.SystemClock
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.Protobuf
import com.github.trunone.gearslipdesktop.Wire

/**
 * Reports the phone's call state to the car's own screens (cluster, steering wheel display,
 * the car's phone page) over its PhoneStatusService:
 *
 *   -> PhoneStatusUpdate { repeated PhoneCall calls = 1 }
 *        PhoneCall { state = 1 (1 in call, 4 incoming, 6 muted); duration_seconds = 2;
 *                    number = 3; name = 4 }
 *   <- PhoneStatusInput { input = 1 { action = 1 (7 call) }; caller = 2; name = 3 }
 *
 * Watches the phone's telephony call state once the channel opens; needs READ_PHONE_STATE.
 * An update goes when the call changes and every second while one is going so the car's timer
 * counts along; no calls goes once as an empty list. The caller number and name are left out
 * unless Android offers them (this reporter does not ask for call-log or contacts access).
 */
class PhoneStatusReporter(
    val channelId: Int,
    context: Context,
    private val sendOnChannel: (messageId: Int, body: ByteArray) -> Unit,
) {
    private val app = context.applicationContext
    private val log = GearslipLog.tagged("phone")
    @Volatile private var running = false
    private var worker: Thread? = null
    private var telephony: TelephonyManager? = null
    private var callback: TelephonyCallback? = null
    @Volatile private var callState = TelephonyManager.CALL_STATE_IDLE
    @Volatile private var activeSince = 0L
    private var sentKey: String? = null
    private var lastState: Int? = null
    private var loggedPermission = false
    private var inputsLogged = 0
    private val audio by lazy { app.getSystemService(AudioManager::class.java) }

    fun onMessage(messageId: Int, body: ByteArray) {
        when (messageId) {
            StatusMessages.CHANNEL_OPEN_RESPONSE -> {
                val status = Protobuf.readInt32Field(body, 1)
                log.i("phone status: <- ChannelOpenResponse: status=$status")
                if (status == 0) start()
            }
            StatusMessages.PHONE_INPUT -> {
                val action = Wire.bytes(Wire.fields(body), 1)?.let { Wire.varint(Wire.fields(it), 1)?.toInt() }
                if (inputsLogged++ < 10) log.i("phone status: <- input action=${action ?: "?"}")
            }
            else -> log.i("phone status: <- unhandled message id=$messageId (${body.size} bytes)")
        }
    }

    @Synchronized
    fun start() {
        if (running) return
        running = true
        watchCalls()
        worker = Thread({
            while (running) {
                runCatching { tick() }.onFailure { log.w("phone status: ${it.message}") }
                try {
                    Thread.sleep(TICK_MS)
                } catch (_: InterruptedException) {
                    return@Thread
                }
            }
        }, "gearslip-phone-status").also {
            it.isDaemon = true
            it.start()
        }
    }

    @Synchronized
    fun stop() {
        running = false
        worker?.interrupt()
        worker = null
        callback?.let { cb -> runCatching { telephony?.unregisterTelephonyCallback(cb) } }
        callback = null
        telephony = null
        callState = TelephonyManager.CALL_STATE_IDLE
        activeSince = 0L
        sentKey = null
        lastState = null
    }

    private fun watchCalls() {
        if (app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            if (!loggedPermission) {
                loggedPermission = true
                log.i("phone status: phone permission not granted - calls won't be reported")
            }
            return
        }
        val manager = app.getSystemService(TelephonyManager::class.java) ?: return
        callState = runCatching { manager.callState }.getOrDefault(TelephonyManager.CALL_STATE_IDLE)
        if (callState == TelephonyManager.CALL_STATE_OFFHOOK) activeSince = SystemClock.uptimeMillis()
        val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) = onState(state)
        }
        runCatching { manager.registerTelephonyCallback(app.mainExecutor, cb) }
            .onSuccess {
                telephony = manager
                callback = cb
            }
            .onFailure { log.w("phone status: could not watch call state: ${it.message}") }
    }

    private fun onState(state: Int) {
        if (!running) return
        val previous = callState
        callState = state
        if (state == TelephonyManager.CALL_STATE_OFFHOOK && previous != TelephonyManager.CALL_STATE_OFFHOOK) {
            activeSince = SystemClock.uptimeMillis()
        }
        if (state == TelephonyManager.CALL_STATE_IDLE) activeSince = 0L
    }

    private fun tick() {
        if (!running) return
        val call = when (callState) {
            TelephonyManager.CALL_STATE_RINGING -> StatusMessages.Call(StatusMessages.PHONE_INCOMING, 0)
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                val muted = runCatching { audio?.isMicrophoneMute == true }.getOrDefault(false)
                val seconds = ((SystemClock.uptimeMillis() - activeSince) / 1000).coerceAtLeast(0)
                StatusMessages.Call(if (muted) StatusMessages.PHONE_MUTED else StatusMessages.PHONE_IN_CALL, seconds)
            }
            else -> null
        }
        val key = call?.let { "${it.state}|${it.seconds}|${it.number}|${it.name}" } ?: ""
        if (key == sentKey) return
        sentKey = key
        sendOnChannel(StatusMessages.PHONE_STATUS, StatusMessages.phoneStatus(call))
        val state = call?.state
        if (state != lastState) {
            log.i("phone status: -> ${call?.let { stateName(it.state) } ?: "no calls"}")
            lastState = state
        }
    }

    private fun stateName(state: Int) = when (state) {
        StatusMessages.PHONE_INCOMING -> "ringing"
        StatusMessages.PHONE_MUTED -> "in a call, muted"
        StatusMessages.PHONE_IN_CALL -> "in a call"
        else -> "unknown"
    }

    private companion object {
        const val TICK_MS = 1_000L
    }
}
