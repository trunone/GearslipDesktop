package com.github.trunone.gearslipdesktop.audio

import com.github.trunone.gearslipdesktop.Protobuf
import com.github.trunone.gearslipdesktop.ServiceDiscovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/**
 * Desktop audio after auto-recovery raced directions focus asks with the media focus request:
 * the car answered LOSS, the music stopped, and continuous playback kept the "sound again after
 * quiet" path from ever asking for the speakers back. These tests cover the media recovery state
 * machine and the guidance focus latch that the response routing now uses.
 */
class AudioLinkAutoRecoverTest {

    private val sink = ServiceDiscovery.AudioService(
        serviceId = 4,
        streamType = 3,
        codecType = ServiceDiscovery.CODEC_PCM,
        configs = listOf(ServiceDiscovery.AudioConfig(48_000, 16, 2)),
    )

    private class Sent {
        val control = Collections.synchronizedList(mutableListOf<Pair<Int, Int?>>())
        val channel = Collections.synchronizedList(mutableListOf<Int>())

        fun focusRequests(type: Int) = control.count { it.first == MSG_FOCUS_REQUEST && it.second == type }
        fun starts() = channel.count { it == MSG_START }
        fun stops() = channel.count { it == MSG_STOP }
    }

    private fun newLink(
        sent: Sent,
        asksFocus: Boolean = true,
        screenUp: () -> Boolean = { true },
    ): AudioLink {
        val link = AudioLink(
            sink,
            sendOnChannel = { id, _ -> sent.channel += id },
            sendControl = { id, body -> sent.control += id to Protobuf.readInt32Field(body, 1) },
            asksFocus = asksFocus,
            screenUp = screenUp,
            onReady = {},
            onClose = {},
        )
        link.onMessage(
            MSG_CONFIG,
            Protobuf.varintField(1, 2) + Protobuf.varintField(2, 4) + Protobuf.varintField(3, 0),
        )
        return link
    }

    @Test
    fun mediaStartsOverGuidanceHoldAndResumesAfterSilenceWithoutAskingAgain() {
        val sent = Sent()
        val media = newLink(sent)
        media.start()
        media.onFocus(FOCUS_GAIN)
        assertTrue(media.streaming)
        assertTrue(media.ownsSpeakers)

        media.pauseForSilence()
        assertTrue(media.silenced)
        assertFalse(media.streaming)
        assertTrue("the focus claim keeps the speakers through a silent pause", media.ownsSpeakers)

        media.soundArrived(quietMs = 6_000, sound = true)
        assertTrue(media.streaming)
        assertFalse(media.silenced)
        assertEquals("silence resume keeps the standing focus claim", 1, sent.focusRequests(FOCUS_GAIN))
        assertEquals(2, sent.starts())
        assertEquals(1, sent.stops())
    }

    @Test
    fun musicAsksAgainWhenAFocusAnswerStoppedItWithoutTakingTheSpeakersBack() {
        val sent = Sent()
        val media = newLink(sent)
        media.start()
        media.onFocus(FOCUS_GAIN)

        // LOSS_TRANSIENT_CAN_DUCK: we stopped for an answer that does not take the speakers back.
        media.onFocus(FOCUS_STATE_LOSS_TRANSIENT_CAN_DUCK)
        assertFalse(media.streaming)
        assertFalse(media.ownsSpeakers)
        val stopsBefore = sent.stops()

        media.soundArrived(quietMs = 500, sound = true)
        assertTrue("continuous music must not stay silent after a duck-loss answer", media.streaming)
        assertEquals("media asks for the speakers again", 2, sent.focusRequests(FOCUS_GAIN))
        assertEquals("resuming sends Start again without a second Stop", stopsBefore, sent.stops())
    }

    @Test
    fun aCallPauseWaitsForTheCarToGiveTheSpeakersBackInsteadOfAskingOverIt() {
        val sent = Sent()
        val media = newLink(sent)
        media.start()
        media.onFocus(FOCUS_GAIN)

        // LOSS_TRANSIENT: the car took the speakers for a call and will hand them back itself.
        media.onFocus(FOCUS_STATE_LOSS_TRANSIENT)
        assertFalse(media.streaming)
        assertFalse(media.ownsSpeakers)
        val requestsBefore = sent.control.size
        val startsBefore = sent.starts()

        media.soundArrived(quietMs = 6_000, sound = true)
        assertFalse(media.streaming)
        assertEquals("no second ask while the car holds the speakers for a call", requestsBefore, sent.control.size)
        assertEquals(startsBefore, sent.starts())

        media.onFocus(FOCUS_GAIN)
        assertTrue(media.streaming)
        assertEquals(startsBefore + 1, sent.starts())
        assertTrue(media.ownsSpeakers)
    }

    @Test
    fun guidanceHandBackDoesNotClaimTheNextFocusAnswer() {
        val sent = Sent()
        val guidance = newLink(sent, asksFocus = false)
        assertFalse(guidance.awaitingFocusAnswer())

        val ask = Thread { guidance.askForSpeakers() }.apply { start() }
        val deadline = System.currentTimeMillis() + 1_000
        while (!guidance.awaitingFocusAnswer() && System.currentTimeMillis() < deadline) Thread.sleep(5)
        assertTrue("guidance waits for its GAIN_TRANSIENT answer", guidance.awaitingFocusAnswer())
        assertEquals(1, sent.focusRequests(FOCUS_GAIN_TRANSIENT_MAY_DUCK))

        guidance.onFocus(FOCUS_STATE_GAIN_TRANSIENT)
        ask.join(1_000)
        assertFalse(ask.isAlive)
        assertFalse(guidance.awaitingFocusAnswer())

        guidance.start()
        guidance.handBackSpeakers()
        assertEquals(1, sent.focusRequests(FOCUS_RELEASE))
        assertFalse(
            "the RELEASE answer must not be taken for guidance and hide a media answer",
            guidance.awaitingFocusAnswer(),
        )
    }

    @Test
    fun mediaOwnershipLastsOnlyWhileTheClaimOrStreamStands() {
        val sent = Sent()
        val media = newLink(sent)
        assertFalse(media.ownsSpeakers)

        media.start()
        assertTrue("Start goes out at once and claims the speakers", media.ownsSpeakers)
        media.onFocus(FOCUS_GAIN)
        assertTrue(media.ownsSpeakers)

        // LOSS takes the speakers back for another source: no ownership until it asks again.
        media.onFocus(FOCUS_STATE_LOSS)
        assertFalse(media.ownsSpeakers)
        assertFalse(media.streaming)

        // Continuous sound right after LOSS does not fight the car's other source.
        val requestsBefore = sent.control.size
        media.soundArrived(quietMs = 100, sound = true)
        assertFalse(media.streaming)
        assertEquals(requestsBefore, sent.control.size)

        // After a quiet spell, sound asks for the speakers back.
        media.soundArrived(quietMs = 3_500, sound = true)
        assertTrue(media.streaming)
        assertTrue(media.ownsSpeakers)
        assertEquals(2, sent.focusRequests(FOCUS_GAIN))
    }

    private companion object {
        const val MSG_START = 32769
        const val MSG_STOP = 32770
        const val MSG_CONFIG = 32771
        const val MSG_FOCUS_REQUEST = 18
        const val FOCUS_GAIN = 1
        const val FOCUS_GAIN_TRANSIENT_MAY_DUCK = 3
        const val FOCUS_RELEASE = 4
        const val FOCUS_STATE_GAIN = 1
        const val FOCUS_STATE_LOSS = 3
        const val FOCUS_STATE_LOSS_TRANSIENT_CAN_DUCK = 4
        const val FOCUS_STATE_LOSS_TRANSIENT = 5
        const val FOCUS_STATE_GAIN_TRANSIENT = 2
    }
}
