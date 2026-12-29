package dev.raven.core.playback

import dev.raven.core.jellyfin.ProfileCheck
import dev.raven.core.model.MediaSource
import dev.raven.core.model.MediaStream
import dev.raven.core.model.StreamKind
import dev.raven.core.words.assertEquals
import dev.raven.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RavenDecoderTest {
    /** Automatic → This device → Raven's decoder (where it's in the app) → Server converts → Automatic. */
    @Test fun theChoiceCycles() {
        var s = PlaybackSettings()
        val seen = mutableListOf(RavenDecoder.label(s, "vc1").english())
        repeat(4) { s = RavenDecoder.next(s, "vc1", available = true); seen += RavenDecoder.label(s, "vc1").english() }
        assertEquals(listOf("Automatic", "This device", "Raven's decoder", "Server converts", "Automatic"), seen)
        assertTrue(s.ravenDecoder.isEmpty() && s.overrides.isEmpty())
        // Not in this app (or a format it doesn't take): skipped.
        val hevc = RavenDecoder.next(RavenDecoder.next(PlaybackSettings(), "hevc", available = true), "hevc", available = true)
        assertEquals("Server converts", RavenDecoder.label(hevc, "hevc"))
    }

    /** Set to Raven's decoder: played as its software decoder plays, and How it plays says so. */
    @Test fun aFormatSetToRavensDecoderKeepsTo1080pProgressive() {
        val caps = caps(video = listOf(video("h264"), video("hevc"), video("vc1"))).copy(ravenDecodes = setOf("vc1", "h264"))
        val s = PlaybackSettings(ravenDecoder = setOf("vc1"))
        val limit = CapabilityRules.videoLimits(caps, s).first { it.codec == "vc1" }
        assertEquals(1080, limit.maxHeight)
        assertTrue(limit.progressiveOnly)
        assertFalse(limit.tenBit)
        val film = MediaSource("s", "mkv", 20_000_000, listOf(MediaStream(0, StreamKind.VIDEO, codec = "vc1", width = 1920, height = 1080, bitDepth = 8), MediaStream(1, StreamKind.AUDIO, codec = "ac3", channels = 6, isDefault = true)))
        assertEquals(DecoderTier.RAVEN_SOFTWARE, ProfileCheck.predict(caps, s, film).decoder)
        assertEquals(DecoderTier.HARDWARE, ProfileCheck.predict(caps, PlaybackSettings(), film).decoder)
    }

    @Test fun afterAFailureItTakesOnlyWhatFits() {
        assertTrue(RavenDecoder.takesPicture("vc1", 1920, 1080, false))
        assertFalse(RavenDecoder.takesPicture("vc1", 3840, 2160, false))
        assertFalse(RavenDecoder.takesPicture("mpeg2video", 720, 480, true))
        assertFalse(RavenDecoder.takesPicture("hevc", 1920, 1080, false))
    }
}
