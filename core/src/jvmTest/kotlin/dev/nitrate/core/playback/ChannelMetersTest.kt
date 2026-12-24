package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals

class ChannelMetersTest {
    @Test fun aMeterRunsFromTheFloorToFullScale() {
        assertEquals(0f, ChannelMeters.fraction(-90.0))
        assertEquals(0.5f, ChannelMeters.fraction(-30.0))
        assertEquals(1f, ChannelMeters.fraction(3.0))
    }

    @Test fun everyNamedLayoutHasASpeakerPerChannel() {
        for (n in listOf(2, 3, 4, 5, 6, 8)) assertEquals(n, ChannelMeters.speakers(n).toSet().size)
        assertEquals(Speaker.FC.label, ChannelMeters.name(2, 6))
        // Android puts 7.1's rear pair before its side pair.
        assertEquals(Speaker.BL.label, ChannelMeters.name(4, 8))
        assertEquals("meters_channel", ChannelMeters.name(6, 7).key)
        assertEquals("meters_mono", ChannelMeters.name(0, 1).key)
    }

    @Test fun barsRiseAtOnceAndFallSteadily() {
        assertEquals(-10.0, ChannelMeters.fall(-50.0, -10.0, 50))
        assertEquals(-12.0, ChannelMeters.fall(-10.0, -60.0, 50))
        assertEquals(ChannelMeters.FLOOR_DB, ChannelMeters.fall(-59.0, -120.0, 1_000))
    }

    @Test fun peaksInWords() {
        assertEquals("meters_silent", ChannelMeters.peakWords(-75.0).key)
        assertEquals("meters_db", ChannelMeters.peakWords(-17.6).key)
    }
}
