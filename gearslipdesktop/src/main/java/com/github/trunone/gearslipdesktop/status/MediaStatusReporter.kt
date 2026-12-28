package com.github.trunone.gearslipdesktop.status

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.Protobuf
import java.io.ByteArrayOutputStream

/**
 * Reports what the phone is playing to the car's own screens (cluster, media source page,
 * steering wheel display) over its MediaPlaybackStatusService.
 *
 * Reads the phone's active media sessions once a second through [StatusNotificationListener]'s
 * notification access: the playing session wins, otherwise a paused session with a track loaded.
 * The track metadata goes only when it changes; the status goes on state changes and every
 * second while playing so the car's position counts along.
 */
class MediaStatusReporter(
    val channelId: Int,
    context: Context,
    private val sendOnChannel: (messageId: Int, body: ByteArray) -> Unit,
) {
    private val app = context.applicationContext
    private val log = GearslipLog.tagged("media")
    @Volatile private var running = false
    private var worker: Thread? = null
    private var sentTrack: String? = null
    private var sentState = -1
    private var loggedAccess = false
    private var loggedError = false
    private var inputsLogged = 0
    private val labels = HashMap<String, String>()

    fun onMessage(messageId: Int, body: ByteArray) {
        when (messageId) {
            StatusMessages.CHANNEL_OPEN_RESPONSE -> {
                val status = Protobuf.readInt32Field(body, 1)
                log.i("media status: <- ChannelOpenResponse: status=$status")
                if (status == 0) start()
            }
            // The car's own media buttons (play, next...). Logged for now; playback keys from
            // the wheel or the car's controls already work on the phone itself.
            StatusMessages.MEDIA_INPUT -> if (inputsLogged++ < 10) {
                log.i("media status: <- input from the car:\n" + Protobuf.describe(body))
            }
            else -> log.i("media status: <- unhandled message id=$messageId (${body.size} bytes)")
        }
    }

    @Synchronized
    fun start() {
        if (running) return
        running = true
        worker = Thread({
            while (running) {
                runCatching { tick() }.onFailure {
                    if (!loggedError) {
                        loggedError = true
                        log.w("media status: ${it.message}")
                    }
                }
                try {
                    Thread.sleep(TICK_MS)
                } catch (_: InterruptedException) {
                    return@Thread
                }
            }
        }, "gearslip-media-status").also {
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

    private fun tick() {
        if (!running) return
        val manager = app.getSystemService(MediaSessionManager::class.java) ?: return
        val listener = ComponentName(app, StatusNotificationListener::class.java)
        val sessions = try {
            manager.getActiveSessions(listener)
        } catch (_: SecurityException) {
            if (!loggedAccess) {
                loggedAccess = true
                log.i("media status: notification access is off - what's playing won't be reported")
            }
            reportStopped()
            return
        }
        loggedAccess = false
        val controller = choose(sessions)
        if (controller == null) {
            reportStopped()
            return
        }
        val pb = controller.playbackState
        val mediaState = when (pb?.state) {
            PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING ->
                StatusMessages.MEDIA_PLAYING
            PlaybackState.STATE_PAUSED -> StatusMessages.MEDIA_PAUSED
            else -> {
                reportStopped()
                return
            }
        }
        val source = sourceLabel(controller.packageName)
        val md = controller.metadata
        val title = md.firstText(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val artist = md.firstText(
            MediaMetadata.METADATA_KEY_ARTIST,
            MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
            MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
        )
        val album = md?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        val durationMs = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        // Whether there's a cover, not which bitmap: some apps hand over a fresh copy of the
        // same cover on every update, and resending it each second wastes the shared link.
        val trackKey = "$title\u0000$artist\u0000$album\u0000$durationMs\u0000${art != null}"
        if (trackKey != sentTrack) {
            sentTrack = trackKey
            sendOnChannel(
                StatusMessages.MEDIA_METADATA,
                StatusMessages.mediaMetadata(title, artist, album, art?.let(::artBytes), durationMs / 1000),
            )
            log.i("media status: -> track \"${title.ifBlank { "?" }}\" by ${artist.ifBlank { "?" }}")
        }
        val seconds = playbackPositionMs(pb).coerceAtLeast(0L) / 1000
        // Paused and stopped are said once; playing is refreshed once a second for the timer.
        if (mediaState != StatusMessages.MEDIA_PLAYING && mediaState == sentState) return
        sendOnChannel(StatusMessages.MEDIA_STATUS, StatusMessages.mediaStatus(mediaState, source, seconds))
        if (mediaState != sentState) {
            log.i("media status: -> ${stateName(mediaState)} ($source)")
            sentState = mediaState
        }
    }

    private fun choose(sessions: List<MediaController>): MediaController? {
        val active = sessions.filter {
            when (it.playbackState?.state) {
                PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING,
                PlaybackState.STATE_PAUSED -> true
                else -> false
            }
        }
        val playing = active.firstOrNull {
            when (it.playbackState?.state) {
                PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING -> true
                else -> false
            }
        }
        if (playing != null) return playing
        return active.firstOrNull { hasTrack(it.metadata) && it.playbackState?.state == PlaybackState.STATE_PAUSED }
            ?: active.firstOrNull { it.metadata != null && it.playbackState?.state == PlaybackState.STATE_PAUSED }
    }

    private fun hasTrack(md: MediaMetadata?): Boolean =
        md.firstText(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE).isNotBlank()

    private fun MediaMetadata?.firstText(vararg keys: String): String =
        keys.firstNotNullOfOrNull { key -> this?.getString(key)?.takeIf { it.isNotBlank() } }.orEmpty()

    private fun playbackPositionMs(pb: PlaybackState?): Long {
        if (pb == null) return 0L
        val base = pb.position
        if (pb.state == PlaybackState.STATE_PLAYING && pb.lastPositionUpdateTime > 0L) {
            val elapsed = (SystemClock.elapsedRealtime() - pb.lastPositionUpdateTime).coerceAtLeast(0L)
            return base + (elapsed * pb.playbackSpeed).toLong()
        }
        return base
    }

    private fun reportStopped() {
        if (sentState == StatusMessages.MEDIA_STOPPED) return
        sentState = StatusMessages.MEDIA_STOPPED
        sentTrack = null
        sendOnChannel(
            StatusMessages.MEDIA_STATUS,
            StatusMessages.mediaStatus(StatusMessages.MEDIA_STOPPED, "GearslipDesktop", 0),
        )
        log.i("media status: -> stopped")
    }

    private fun sourceLabel(pkg: String): String = synchronized(labels) {
        labels.getOrPut(pkg) {
            runCatching {
                app.packageManager.getApplicationLabel(app.packageManager.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
        }
    }

    private fun stateName(state: Int) = when (state) {
        StatusMessages.MEDIA_PLAYING -> "playing"
        StatusMessages.MEDIA_PAUSED -> "paused"
        else -> "stopped"
    }

    /** Album art as a small PNG: car screens show it at thumbnail size, on the video link's budget. */
    private fun artBytes(art: Bitmap): ByteArray? = runCatching {
        val scale = minOf(1f, ART_PX.toFloat() / maxOf(art.width, art.height))
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(art, (art.width * scale).toInt().coerceAtLeast(1), (art.height * scale).toInt().coerceAtLeast(1), true)
        } else {
            art
        }
        ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }.getOrNull()

    private companion object {
        const val TICK_MS = 1_000L
        const val ART_PX = 256
    }
}
