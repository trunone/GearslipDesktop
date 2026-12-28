package com.github.trunone.gearslipdesktop.status

import com.github.trunone.gearslipdesktop.Protobuf

/**
 * Wire encoders for the car's own status channels, matching Android Auto's services:
 *
 *   MediaPlaybackStatusService (Service field 9):
 *     -> MediaPlaybackStatus   { state = 1; media_source = 2; playback_seconds = 3;
 *                                shuffle = 4; repeat = 5; repeat_one = 6 }
 *     -> MediaPlaybackMetadata { song = 1; artist = 2; album = 3; album_art = 4; duration_seconds = 6 }
 *
 *   PhoneStatusService (Service field 10):
 *     -> PhoneStatusUpdate { repeated PhoneCall calls = 1 }
 *        PhoneCall { state = 1; duration_seconds = 2; number = 3; name = 4 }
 *
 *   NavigationStatusService (Service field 8):
 *     -> NavigationStatus { status = 1 (1 active, 2 inactive, 3 rerouting) }
 *     -> NavigationNextTurnEvent { road = 1; turn_side = 2; event = 3; turn_number = 5; turn_angle = 6 }
 *     -> NavigationNextTurnDistanceEvent { distance_meters = 1; time_to_turn_seconds = 2;
 *                                          display_distance_e3 = 3; display_distance_unit = 4 }
 */
object StatusMessages {
    const val CHANNEL_OPEN_RESPONSE = 8

    const val MEDIA_STATUS = 32769
    const val MEDIA_INPUT = 32770
    const val MEDIA_METADATA = 32771

    const val PHONE_STATUS = 32769
    const val PHONE_INPUT = 32770

    const val NAV_START = 32769
    const val NAV_STOP = 32770
    const val NAV_STATUS = 32771
    const val NAV_TURN = 32772
    const val NAV_DISTANCE = 32773

    const val MEDIA_STOPPED = 1
    const val MEDIA_PLAYING = 2
    const val MEDIA_PAUSED = 3

    const val PHONE_IN_CALL = 1
    const val PHONE_INCOMING = 4
    const val PHONE_MUTED = 6

    const val NAV_ACTIVE = 1
    const val NAV_INACTIVE = 2
    const val NAV_REROUTING = 3

    data class Call(
        val state: Int,
        val seconds: Long,
        val number: String = "",
        val name: String = "",
    ) {
        fun encode(): ByteArray {
            var body = Protobuf.varintField(1, state.toLong()) + Protobuf.varintField(2, seconds.coerceAtLeast(0))
            if (number.isNotBlank()) body += Protobuf.stringField(3, number)
            if (name.isNotBlank()) body += Protobuf.stringField(4, name)
            return body
        }
    }

    fun mediaStatus(state: Int, source: String, positionSeconds: Long): ByteArray =
        Protobuf.varintField(1, state.toLong()) +
            Protobuf.stringField(2, source) +
            Protobuf.varintField(3, positionSeconds.coerceAtLeast(0)) +
            Protobuf.varintField(4, 0L) +
            Protobuf.varintField(5, 0L) +
            Protobuf.varintField(6, 0L)

    fun mediaMetadata(
        title: String,
        artist: String,
        album: String,
        art: ByteArray?,
        durationSeconds: Long,
    ): ByteArray {
        var body = Protobuf.stringField(1, title) +
            Protobuf.stringField(2, artist) +
            Protobuf.stringField(3, album)
        if (art != null) body += Protobuf.bytesField(4, art)
        if (durationSeconds > 0) body += Protobuf.varintField(6, durationSeconds)
        return body
    }

    fun phoneStatus(call: Call?): ByteArray =
        if (call == null) ByteArray(0) else Protobuf.bytesField(1, call.encode())

    fun navStatus(status: Int): ByteArray = Protobuf.varintField(1, status.toLong())

    fun navTurn(
        road: String,
        side: Int,
        event: Int,
        exitNumber: Int? = null,
        exitAngle: Int? = null,
    ): ByteArray {
        var body = Protobuf.stringField(1, road) +
            Protobuf.varintField(2, side.toLong()) +
            Protobuf.varintField(3, event.toLong())
        exitNumber?.takeIf { it > 0 }?.let { body += Protobuf.varintField(5, it.toLong()) }
        exitAngle?.takeIf { it > 0 }?.let { body += Protobuf.varintField(6, it.toLong()) }
        return body
    }

    fun navDistance(meters: Int, seconds: Long, displayE3: Long, unit: Int): ByteArray =
        Protobuf.varintField(1, meters.coerceAtLeast(0).toLong()) +
            Protobuf.varintField(2, seconds.coerceAtLeast(0)) +
            Protobuf.varintField(3, displayE3.coerceAtLeast(0)) +
            Protobuf.varintField(4, unit.toLong())
}
