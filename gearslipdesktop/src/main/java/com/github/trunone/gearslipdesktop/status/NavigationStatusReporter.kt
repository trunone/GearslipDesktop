package com.github.trunone.gearslipdesktop.status

import android.os.SystemClock
import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.Protobuf

/**
 * Reports the phone's navigation state to the car's NavigationStatusService (typically its
 * instrument cluster): whether a route is active, the next turn and its distance. The next
 * turn comes from a map app's navigation notification through [PhoneNavigation].
 *
 * With the experimental "Notifications on navigation status" option on, a new phone
 * notification from [PhoneNotifications] briefly replaces that guidance with its text as an
 * informational turn, then the real route or "not navigating" is restored.
 *
 * Respects the car's start/stop messages and its minimum update interval, and only sends a
 * turn or distance when it changes.
 */
class NavigationStatusReporter(
    val channelId: Int,
    minimumIntervalMs: Long = 0L,
    private val notificationsEnabled: () -> Boolean = { false },
    private val turnProvider: () -> NavTurn? = { PhoneNavigation.turn.value },
    private val alertProvider: () -> NavAlert? = { PhoneNotifications.alert.value },
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val alertDurationMs: Long = ALERT_DURATION_MS,
    private val sendOnChannel: (messageId: Int, body: ByteArray) -> Unit,
) {
    private val log = GearslipLog.tagged("nav")
    private val updateIntervalMs = maxOf(TICK_MS, minimumIntervalMs.coerceAtLeast(0L))
    @Volatile private var running = false
    private var worker: Thread? = null
    @Volatile private var updatesRequested = true
    private var sentStatus = -1
    private var sentTurn: String? = null
    private var sentDistance: String? = null
    private var startedAtMs = 0L
    private var seenAlert: NavAlert? = null
    private var activeAlert: NavAlert? = null
    private var activeAlertUntilMs = 0L

    @Synchronized
    fun onMessage(messageId: Int, body: ByteArray) {
        when (messageId) {
            StatusMessages.CHANNEL_OPEN_RESPONSE -> {
                val status = Protobuf.readInt32Field(body, 1)
                log.i("nav status: <- ChannelOpenResponse: status=$status")
                if (status == 0) start()
            }
            StatusMessages.NAV_START -> {
                updatesRequested = true
                resetSent()
                activeAlert = null
                seenAlert = alertProvider()
                log.i("nav status: <- start")
            }
            StatusMessages.NAV_STOP -> {
                updatesRequested = false
                activeAlert = null
                log.i("nav status: <- stop")
            }
            else -> log.i("nav status: <- unhandled message id=$messageId (${body.size} bytes)")
        }
    }

    @Synchronized
    fun start() {
        if (running) return
        running = true
        beginSession(clock())
        worker = Thread({
            while (running) {
                runCatching { tick() }.onFailure { log.w("nav status: ${it.message}") }
                try {
                    Thread.sleep(updateIntervalMs)
                } catch (_: InterruptedException) {
                    return@Thread
                }
            }
        }, "gearslip-nav-status").also {
            it.isDaemon = true
            it.start()
        }
    }

    /** Resets the session so alerts from before the channel opened are never shown. */
    @Synchronized
    internal fun beginSession(nowMs: Long) {
        startedAtMs = nowMs
        seenAlert = alertProvider()
        activeAlert = null
        activeAlertUntilMs = 0L
        resetSent()
    }

    @Synchronized
    fun stop() {
        running = false
        activeAlert = null
        worker?.interrupt()
        worker = null
    }

    private fun resetSent() {
        sentStatus = -1
        sentTurn = null
        sentDistance = null
    }

    @Synchronized
    private fun tick() {
        if (!running) return
        stepLocked(clock())
    }

    /** One report step at an explicit time; lets unit tests drive the worker loop's logic. */
    @Synchronized
    internal fun stepAt(nowMs: Long) {
        stepLocked(nowMs)
    }

    private fun stepLocked(nowMs: Long) {
        if (!updatesRequested) return
        val enabled = notificationsEnabled()
        val currentAlert = alertProvider()
        if (currentAlert != null && currentAlert != seenAlert) {
            seenAlert = currentAlert
            if (enabled && currentAlert.atMs >= startedAtMs) {
                activeAlert = currentAlert
                activeAlertUntilMs = nowMs + alertDurationMs
            }
        }
        if (currentAlert == null) activeAlert = null
        val alert = activeAlert?.takeIf { enabled && nowMs < activeAlertUntilMs }
        if (alert != null) {
            sendAlert(alert)
            return
        }
        if (activeAlert != null) activeAlert = null

        val turn = turnProvider()
        val status = when {
            turn == null -> StatusMessages.NAV_INACTIVE
            turn.rerouting -> StatusMessages.NAV_REROUTING
            else -> StatusMessages.NAV_ACTIVE
        }
        if (status != sentStatus) {
            sendOnChannel(StatusMessages.NAV_STATUS, StatusMessages.navStatus(status))
            log.i("nav status: -> ${statusName(status)}")
            sentStatus = status
            if (status == StatusMessages.NAV_INACTIVE || status == StatusMessages.NAV_REROUTING) {
                sentTurn = null
                sentDistance = null
            }
        }
        if (turn == null || status == StatusMessages.NAV_REROUTING) return
        sendTurn(turn)
        turn.distance?.let(::sendDistance)
    }

    /** Shows the alert as an informational straight-ahead turn with no distance. */
    private fun sendAlert(alert: NavAlert) {
        if (sentStatus != StatusMessages.NAV_ACTIVE) {
            sendOnChannel(StatusMessages.NAV_STATUS, StatusMessages.navStatus(StatusMessages.NAV_ACTIVE))
            log.i("nav status: -> navigating (notification)")
            sentStatus = StatusMessages.NAV_ACTIVE
        }
        val key = "alert:${alert.key}|${alert.text}|${alert.atMs}"
        if (key != sentTurn) {
            sentTurn = key
            sendOnChannel(
                StatusMessages.NAV_TURN,
                StatusMessages.navTurn(alert.text, NavTurn.SIDE_UNSPECIFIED, ALERT_EVENT),
            )
            log.i("nav status: -> notification \"${alert.text}\"")
        }
        if (sentDistance != ALERT_DISTANCE_KEY) {
            sentDistance = ALERT_DISTANCE_KEY
            // Zero the distance so the cluster does not keep showing the previous turn's value.
            sendOnChannel(StatusMessages.NAV_DISTANCE, StatusMessages.navDistance(0, 0L, 0L, 1))
        }
    }

    private fun sendTurn(turn: NavTurn) {
        val key = "${turn.road}|${turn.event}|${turn.side}|${turn.exitNumber}|${turn.exitAngle}"
        if (key == sentTurn) return
        sentTurn = key
        sendOnChannel(
            StatusMessages.NAV_TURN,
            StatusMessages.navTurn(turn.road, turn.side, turn.event, turn.exitNumber, turn.exitAngle),
        )
        log.i("nav status: -> turn event=${turn.event} side=${turn.side} road=\"${turn.road}\"")
    }

    private fun sendDistance(distance: NavDistance) {
        val key = "${distance.meters}|${distance.displayE3}|${distance.unit}"
        if (key == sentDistance) return
        sentDistance = key
        // Map notifications carry no ETA for the turn, so time_to_turn_seconds stays 0.
        sendOnChannel(
            StatusMessages.NAV_DISTANCE,
            StatusMessages.navDistance(distance.meters, 0L, distance.displayE3, distance.unit),
        )
        log.i("nav status: -> distance ${distance.meters} m (${distance.text})")
    }

    private fun statusName(status: Int) = when (status) {
        StatusMessages.NAV_ACTIVE -> "navigating"
        StatusMessages.NAV_REROUTING -> "rerouting"
        else -> "not navigating"
    }

    private companion object {
        const val TICK_MS = 500L
        const val ALERT_DURATION_MS = 5_000L
        const val ALERT_EVENT = 14 // continue / straight ahead
        const val ALERT_DISTANCE_KEY = "alert"
    }
}
