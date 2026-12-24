package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals

class ChannelMetersTest {
    @Test fun mpvsLayoutsAreNamedInTheirOwnOrder() {
        assertEquals(listOf(Speaker.FL, Speaker.FR, Speaker.FC, Speaker.LFE).map { it.label }, (0 until 4).map { ChannelMeters.name(it, 4, "3.1") })
        assertEquals(Speaker.SL.label, ChannelMeters.name(2, 4, "quad"))
        // One centred behind has no name of its own; the sides after it keep theirs.
        assertEquals("meters_channel", ChannelMeters.name(4, 7, "6.1").key)
        assertEquals(Speaker.SR.label, ChannelMeters.name(6, 7, "6.1"))
        assertEquals(Speaker.LFE.label, ChannelMeters.name(3, 6, "5.1(side)"))
    }

    @Test fun mpvsMeasureIsReadPerChannel() {
        val json = """{"lavfi.astats.1.Peak_level":"-3.5","lavfi.astats.1.RMS_level":"-18.25","lavfi.astats.2.Peak_level":"-inf","lavfi.astats.2.RMS_level":"-inf"}"""
        assertEquals(listOf(ChannelLevel(-18.25, -3.5), ChannelLevel(-120.0, -120.0)), DesktopPlayback.meterLevels(json))
        assertEquals(null, DesktopPlayback.meterLevels("{}"))
        assertEquals(null, DesktopPlayback.meterLevels(null))
        assertEquals("", DesktopPlayback.filterChain("", measure = false))
        assertEquals("lavfi=[x]," + DesktopPlayback.METERS_FILTER, DesktopPlayback.filterChain("lavfi=[x]", measure = true))
    }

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
