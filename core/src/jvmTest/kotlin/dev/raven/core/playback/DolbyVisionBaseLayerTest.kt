package dev.raven.core.playback

import dev.raven.core.jellyfin.ProfileCheck
import dev.raven.core.model.MediaSource
import dev.raven.core.model.MediaStream
import dev.raven.core.model.StreamKind
import dev.raven.core.words.Words
import dev.raven.core.words.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dolby Vision over a picture of its own (HDR10, HLG, SDR): said in plain words, and when that picture is what plays. */
class DolbyVisionBaseLayerTest {
    private fun caps(vararg hdr: String) = DeviceCapabilities(
        video = mapOf("hevc" to VideoCodecCaps("hevc", "video/hevc", "OMX.hevc", hardware = true, maxWidth = 3840, maxHeight = 2176, tenBit = true)),
        audio = emptyMap(), hdr = hdr.toSet(), displayWidth = 3840, displayHeight = 2160, model = "Amazon AFTKRT",
    )
    private fun chosen(o: Override) = PlaybackSettings(overrides = mapOf(PlaybackSettings.hdrId("DOVI") to o))
    private fun said(w: Words?) = w?.let { listOf(it).english().single() }

    @Test fun theFilesRangeInPlainWords() {
        assertEquals("Dolby Vision (profile 8), also plays as HDR10+ or HDR10", said(FileRange.describe("DOVIWithHDR10Plus", 8)))
        assertEquals("Dolby Vision (profile 8), also plays as HDR10", said(FileRange.describe("DOVIWithHDR10", 8)))
        assertEquals("Dolby Vision (profile 7), also plays as HDR10", said(FileRange.describe("DOVIWithEL", 7)))
        assertEquals("Dolby Vision, also plays as HLG", said(FileRange.describe("DOVIWithHLG", null)))
        assertEquals("Dolby Vision (profile 5), with no HDR10 version", said(FileRange.describe("DOVI", 5)))
        assertEquals("HDR10+, also plays as HDR10", said(FileRange.describe("HDR10Plus", null)))
        assertEquals("SDR", said(FileRange.describe("SDR", null)))
        assertNull(FileRange.describe("Unknown", null))
    }

    @Test fun whenThePictureUnderneathPlays() {
        val both = caps("DOVI", "HDR10")
        assertFalse(CapabilityRules.playsBaseLayer("DOVIWithHDR10", both, PlaybackSettings()))
        assertTrue(CapabilityRules.playsBaseLayer("DOVIWithHDR10", both, chosen(Override.NEVER)))
        // Not reported: Media3 plays the picture underneath even where Formats says This device.
        assertTrue(CapabilityRules.playsBaseLayer("DOVIWithHDR10Plus", caps("HDR10"), PlaybackSettings()))
        assertTrue(CapabilityRules.playsBaseLayer("DOVIWithHDR10Plus", caps(), chosen(Override.ALWAYS)))
        assertFalse(CapabilityRules.playsBaseLayer("DOVI", caps(), chosen(Override.NEVER)))
    }

    @Test fun infoSaysItPlaysAsHdr10AndWhy() {
        val v = VideoPath(inRange = "HDR10", fileRange = "Dolby Vision", baseLayer = true, displayHdr = setOf("HDR10"),
            baseLayerWhy = ProfileCheck.whyNotDolbyVision(caps("HDR10"), chosen(Override.ALWAYS)))
        val rows = v.deviceRows().associate { (a, b) -> said(a) to said(b) }
        assertEquals("Dolby Vision → HDR10 (its base layer), shown as HDR10", rows["HDR"])
        assertEquals("the display does not report Dolby Vision (Android says it shows HDR10)", rows["Why not Dolby Vision"])
        assertTrue("set to Server converts" in said(ProfileCheck.whyNotDolbyVision(caps("DOVI"), chosen(Override.NEVER))).orEmpty())
    }

    @Test fun thePredictionAgrees() {
        val film = MediaSource(id = "s", container = "mkv", bitrate = null, streams = listOf(
            MediaStream(0, StreamKind.VIDEO, codec = "hevc", width = 3840, height = 2160, bitDepth = 10, rangeType = "DOVIWithHDR10Plus", dvProfile = 8)))
        val p = ProfileCheck.predict(caps(), PlaybackSettings(overrides = mapOf(
            PlaybackSettings.hdrId("DOVI") to Override.ALWAYS, PlaybackSettings.hdrId("HDR10") to Override.ALWAYS)), film)
        assertTrue(said(p.hdr).orEmpty(), said(p.hdr).orEmpty().startsWith("HDR10 (Dolby Vision's base layer"))
    }
}
