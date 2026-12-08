package dev.nitrate.core.playback

import dev.nitrate.core.jellyfin.ProfileCheck
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.words.assertEquals
import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NitrateDecoderTest {
    /** Automatic → This device → Nitrate's decoder (where it's in the app) → Server converts → Automatic. */
    @Test fun theChoiceCycles() {
        var s = PlaybackSettings()
        val seen = mutableListOf(NitrateDecoder.label(s, "vc1").english())
        repeat(4) { s = NitrateDecoder.next(s, "vc1", available = true); seen += NitrateDecoder.label(s, "vc1").english() }
        assertEquals(listOf("Automatic", "This device", "Nitrate's decoder", "Server converts", "Automatic"), seen)
        assertTrue(s.nitrateDecoder.isEmpty() && s.overrides.isEmpty())
        // Not in this app (or a format it doesn't take): skipped.
        val hevc = NitrateDecoder.next(NitrateDecoder.next(PlaybackSettings(), "hevc", available = true), "hevc", available = true)
        assertEquals("Server converts", NitrateDecoder.label(hevc, "hevc"))
    }

    /** Set to Nitrate's decoder: played as its software decoder plays, and How it plays says so. */
    @Test fun aFormatSetToNitratesDecoderKeepsTo1080pProgressive() {
        val caps = caps(video = listOf(video("h264"), video("hevc"), video("vc1"))).copy(nitrateDecodes = setOf("vc1", "h264"))
        val s = PlaybackSettings(nitrateDecoder = setOf("vc1"))
        val limit = CapabilityRules.videoLimits(caps, s).first { it.codec == "vc1" }
        assertEquals(1080, limit.maxHeight)
        assertTrue(limit.progressiveOnly)
        assertFalse(limit.tenBit)
        val film = MediaSource("s", "mkv", 20_000_000, listOf(MediaStream(0, StreamKind.VIDEO, codec = "vc1", width = 1920, height = 1080, bitDepth = 8), MediaStream(1, StreamKind.AUDIO, codec = "ac3", channels = 6, isDefault = true)))
        assertEquals(DecoderTier.NITRATE_SOFTWARE, ProfileCheck.predict(caps, s, film).decoder)
        assertEquals(DecoderTier.HARDWARE, ProfileCheck.predict(caps, PlaybackSettings(), film).decoder)
    }

    @Test fun afterAFailureItTakesOnlyWhatFits() {
        assertTrue(NitrateDecoder.takesPicture("vc1", 1920, 1080, false))
        assertFalse(NitrateDecoder.takesPicture("vc1", 3840, 2160, false))
        assertFalse(NitrateDecoder.takesPicture("mpeg2video", 720, 480, true))
        assertFalse(NitrateDecoder.takesPicture("hevc", 1920, 1080, false))
    }
}
