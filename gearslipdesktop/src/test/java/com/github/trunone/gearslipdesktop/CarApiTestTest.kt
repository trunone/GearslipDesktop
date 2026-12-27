package com.github.trunone.gearslipdesktop

import com.github.trunone.gearslipdesktop.audio.AudioTestPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarApiTestTest {

    private object FakeSender : CarApiTest.Sender {
        override fun setTestMode(enabled: Boolean) = true
        override fun openTestChannel(channel: Int) = true
        override fun playTone(api: CarApi, mask: Int) = true
        override fun stopTone(api: CarApi) {}
        override fun requestSensors() = true
        override fun startMicTest() = true
        override fun stopMicTest() {}
        override fun sendMediaSample(kind: Int) = true
        override fun sendPhoneSample(kind: Int) = true
        override fun sendNavSample(kind: Int) = true
        override fun requestVideoFocus(cluster: Boolean, projected: Boolean) = true
    }

    @Test
    fun sensorEventDecodesNightDrivingAndSpeed() {
        CarApiTest.beginSession(FakeSender)
        CarApiTest.setSensorTypes(listOf(10, 13, 3))
        val night = Protobuf.bytesField(10, Protobuf.varintField(1, 1))
        val driving = Protobuf.bytesField(13, Protobuf.varintField(1, 3))
        val speed = Protobuf.bytesField(3, Protobuf.varintField(1, 10_000))
        CarApiTest.sensorEvent(night + driving + speed)
        val readings = CarApiTest.state.value.sensors.readings.associateBy { it.typeId }
        assertEquals("Night", readings[10]?.value)
        assertEquals("driving", readings[13]?.value)
        assertEquals("10.0 m/s (36 km/h)", readings[3]?.value)
        assertEquals(1, readings[10]?.count)
        CarApiTest.endSession(FakeSender)
    }

    @Test
    fun phoneStatusDecodesRingingAndCallInput() {
        CarApiTest.beginSession(FakeSender)
        CarApiTest.register(CarApi.PHONE_STATUS, 9)
        val call = Protobuf.varintField(1, 4) + Protobuf.varintField(2, 0) +
            Protobuf.stringField(3, "+15550100") + Protobuf.stringField(4, "Test Caller")
        CarApiTest.observe(sent = true, channel = 9, messageId = 32769, body = Protobuf.bytesField(1, call))
        val st = CarApiTest.state.value.phoneStatus
        assertTrue(st.current.contains("ringing"))
        assertTrue(st.current.contains("Test Caller"))
        assertTrue(st.log.first().contains("Status(ringing"))
        val input = Protobuf.bytesField(1, Protobuf.varintField(1, 7))
        CarApiTest.observe(sent = false, channel = 9, messageId = 32770, body = input)
        assertTrue(CarApiTest.state.value.phoneStatus.log.first().contains("action=7 (call)"))
        CarApiTest.endSession(FakeSender)
    }

    @Test
    fun navStatusDecodesTurnAndDistance() {
        CarApiTest.beginSession(FakeSender)
        CarApiTest.register(CarApi.NAV_STATUS, 11)
        CarApiTest.observe(sent = true, channel = 11, messageId = 32771, body = Protobuf.varintField(1, 1))
        assertEquals("navigating", CarApiTest.state.value.navStatus.current)
        CarApiTest.observe(
            sent = true, channel = 11, messageId = 32772,
            body = Protobuf.stringField(1, "Test Road") + Protobuf.varintField(2, 2) + Protobuf.varintField(3, 4),
        )
        assertTrue(CarApiTest.state.value.navStatus.log.first().contains("Turn(road=\"Test Road\""))
        CarApiTest.observe(
            sent = true, channel = 11, messageId = 32773,
            body = Protobuf.varintField(1, 200) + Protobuf.varintField(2, 8),
        )
        assertTrue(CarApiTest.state.value.navStatus.log.first().contains("Distance(200 m, 8 s"))
        CarApiTest.endSession(FakeSender)
    }

    @Test
    fun channelOpenTracksConnectedState() {
        CarApiTest.beginSession(FakeSender)
        CarApiTest.register(CarApi.INPUT, 2)
        CarApiTest.observe(sent = false, channel = 2, messageId = 8, body = Protobuf.varintField(1, 0))
        assertTrue(2 in CarApiTest.state.value.openChannels)
        CarApiTest.observe(sent = false, channel = 2, messageId = 8, body = Protobuf.varintField(1, 5))
        assertFalse(2 in CarApiTest.state.value.openChannels)
        CarApiTest.endSession(FakeSender)
    }

    @Test
    fun rawChannelsKeepReceivedMessages() {
        CarApiTest.beginSession(FakeSender)
        CarApiTest.register(CarApi.WIFI, 12, "Wi-Fi projection")
        CarApiTest.observe(sent = false, channel = 12, messageId = 32769, body = byteArrayOf(1, 2, 3))
        val wifi = CarApiTest.state.value.wifi
        assertEquals(12, wifi?.channel)
        assertEquals(1, wifi?.messages?.size)
        assertEquals("01 02 03", wifi?.messages?.first()?.preview)
        CarApiTest.endSession(FakeSender)
    }

    @Test
    fun tonePcmTargetsOnlySelectedStereoChannel() {
        val left = AudioTestPlayer.tonePcm(0, 100, 48_000, 2, 1)
        assertEquals(400, left.size)
        var leftNonZero = false
        for (i in 0 until 100) {
            val l = (left[i * 4].toInt() and 0xFF) or (left[i * 4 + 1].toInt() shl 8)
            val r = (left[i * 4 + 2].toInt() and 0xFF) or (left[i * 4 + 3].toInt() shl 8)
            assertEquals(0, r)
            if (l != 0) leftNonZero = true
        }
        assertTrue(leftNonZero)

        val right = AudioTestPlayer.tonePcm(0, 100, 48_000, 2, 2)
        var rightNonZero = false
        for (i in 0 until 100) {
            val l = (right[i * 4].toInt() and 0xFF) or (right[i * 4 + 1].toInt() shl 8)
            val r = (right[i * 4 + 2].toInt() and 0xFF) or (right[i * 4 + 3].toInt() shl 8)
            assertEquals(0, l)
            if (r != 0) rightNonZero = true
        }
        assertTrue(rightNonZero)

        val both = AudioTestPlayer.tonePcm(0, 100, 48_000, 2, 3)
        assertEquals(400, both.size)
        val mono = AudioTestPlayer.tonePcm(0, 100, 16_000, 1, 1)
        assertEquals(200, mono.size)
        assertTrue(mono.any { it.toInt() != 0 })
    }

    @Test
    fun tonePcmSupportsMoreThanTwoChannels() {
        fun sampleAt(pcm: ByteArray, frame: Int, channel: Int, channels: Int): Int {
            val at = (frame * channels + channel) * 2
            return (pcm[at].toInt() and 0xFF) or (pcm[at + 1].toInt() shl 8)
        }

        // 4 channels, only channel 3 (bit 2 = 4): channels 1, 2 and 4 are silent.
        val four = AudioTestPlayer.tonePcm(0, 200, 48_000, 4, 1 shl 2)
        assertEquals(200 * 4 * 2, four.size)
        var channel3Heard = false
        for (f in 0 until 200) {
            assertEquals(0, sampleAt(four, f, 0, 4))
            assertEquals(0, sampleAt(four, f, 1, 4))
            if (sampleAt(four, f, 2, 4) != 0) channel3Heard = true
            assertEquals(0, sampleAt(four, f, 3, 4))
        }
        assertTrue(channel3Heard)

        // 6 channels, every channel selected: each channel carries the same sample.
        val six = AudioTestPlayer.tonePcm(0, 100, 48_000, 6, (1 shl 6) - 1)
        assertEquals(100 * 6 * 2, six.size)
        var sixHeard = false
        for (f in 0 until 100) {
            val first = sampleAt(six, f, 0, 6)
            if (first != 0) sixHeard = true
            for (c in 1 until 6) assertEquals(first, sampleAt(six, f, c, 6))
        }
        assertTrue(sixHeard)

        // 8 channels, only the last channel (bit 7 = 128).
        val eight = AudioTestPlayer.tonePcm(0, 100, 48_000, 8, 1 shl 7)
        assertEquals(100 * 8 * 2, eight.size)
        var lastHeard = false
        for (f in 0 until 100) {
            for (c in 0 until 7) assertEquals(0, sampleAt(eight, f, c, 8))
            if (sampleAt(eight, f, 7, 8) != 0) lastHeard = true
        }
        assertTrue(lastHeard)
    }

    @Test
    fun audioToneAcceptsMoreThanTwoChannelsUpToTheCap() {
        fun state(channels: Int) = CarApiTest.AudioState(
            CarApi.MEDIA_AUDIO,
            codecType = ServiceDiscovery.CODEC_PCM,
            sampleRate = 48_000,
            bits = 16,
            channels = channels,
        )
        for (channels in listOf(1, 2, 4, 6, 8, 16)) {
            assertTrue("$channels channels should be playable", state(channels).canPlayTone)
        }
        assertFalse(state(0).canPlayTone)
        assertFalse(state(CarApiTest.MAX_TEST_CHANNELS + 1).canPlayTone)
    }
}
