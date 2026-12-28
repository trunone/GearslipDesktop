package com.github.trunone.gearslipdesktop.status

import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.Protobuf

/**
 * Reports the phone's navigation state to the car's NavigationStatusService (typically its
 * instrument cluster): whether a route is active, the next turn and its distance. The next
 * turn comes from a map app's navigation notification through [PhoneNavigation].
 *
 * Respects the car's start/stop messages and its minimum update interval, and only sends a
 * turn or distance when it changes.
 */
class NavigationStatusReporter(
    val channelId: Int,
    minimumIntervalMs: Long = 0L,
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
                sentStatus = -1
                sentTurn = null
                sentDistance = null
                log.i("nav status: <- start")
            }
            StatusMessages.NAV_STOP -> {
                updatesRequested = false
                log.i("nav status: <- stop")
            }
            else -> log.i("nav status: <- unhandled message id=$messageId (${body.size} bytes)")
        }
    }

    @Synchronized
    fun start() {
        if (running) return
        running = true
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

    @Synchronized
    fun stop() {
        running = false
        worker?.interrupt()
        worker = null
    }

    @Synchronized
    private fun tick() {
        if (!running || !updatesRequested) return
        val turn = PhoneNavigation.turn.value
        val status = when {
            turn == null -> StatusMessages.NAV_INACTIVE
            turn.rerouting -> StatusMessages.NAV_REROUTING
            else -> StatusMessages.NAV_ACTIVE
        }
        if (status != sentStatus) {
            sendOnChannel(StatusMessages.NAV_STATUS, StatusMessages.navStatus(status))
            log.i("nav status: -> ${statusName(status)}")
            sentStatus = status
            if (status == StatusMessages.NAV_INACTIVE) {
                sentTurn = null
                sentDistance = null
            }
        }
        if (turn == null || status == StatusMessages.NAV_REROUTING) return
        sendTurn(turn)
        turn.distance?.let(::sendDistance)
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
    }
}
