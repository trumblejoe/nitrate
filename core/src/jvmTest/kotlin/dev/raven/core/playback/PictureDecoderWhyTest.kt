package dev.raven.core.playback

import dev.raven.core.words.Words
import dev.raven.core.words.english
import dev.raven.core.words.contains
import dev.raven.core.words.startsWith
import dev.raven.core.words.endsWith
import dev.raven.core.words.assertEquals
import dev.raven.core.jellyfin.ProfileCheck
import dev.raven.core.model.MediaSource
import dev.raven.core.model.MediaStream
import dev.raven.core.model.StreamKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PictureDecoderWhyTest {
    private val box = caps(video = listOf(video("h264", tenBit = false).copy(maxLevel = 41, softwareFallback = true, softwareTenBit = true), video("hevc")))

    @Test fun eachReasonInWords() {
        val s = PlaybackSettings()
        assertNull(Decoders.pictureWhy("OMX.MTK.VIDEO.DECODER.AVC", "h264", box, s))
        assertEquals("The hardware decodes H.264 in 8-bit only; 10-bit goes to Raven's decoder (to 1080p)",
            Decoders.pictureWhy("ffmpeg-h264", "h264", box, s, bitDepth = 10))
        assertEquals("Level 5.1 is above the hardware's 4.1; Raven's decoder takes it at this size",
            Decoders.pictureWhy("ffmpeg-h264", "h264", box, s, level = 51, height = 1080))
        assertEquals("H.264 is set to Raven's decoder (Formats)", Decoders.pictureWhy("ffmpeg-h264", "h264", box, PlaybackSettings(ravenDecoder = setOf("h264"))))
        assertEquals("This device's decoder failed on it; Raven's decoder takes it this play, before anything is converted",
            Decoders.pictureWhy("ffmpeg-vc1", "vc1", box, s, triedAfterFailure = true))
        assertEquals("This device has no hardware decoder for VP9; Android's own software decoder takes it", Decoders.pictureWhy("c2.android.vp9.decoder", "vp9", box, s))
    }

    /** A 1080p file above the hardware's level is Raven's decoder's, as the profile sends it (limitsAbove): How it plays names it. */
    @Test fun aboveTheLevelAt1080pIsPredictedForRavensDecoder() {
        val film = MediaSource("s", "mkv", 10_000_000, listOf(
            MediaStream(0, StreamKind.VIDEO, codec = "h264", width = 1920, height = 1080, bitDepth = 8, level = 51),
            MediaStream(1, StreamKind.AUDIO, codec = "aac", channels = 2, isDefault = true),
        ))
        val p = ProfileCheck.predict(box, PlaybackSettings(), film)
        assertEquals(PredictedDelivery.DIRECT, p.delivery)
        assertEquals(DecoderTier.RAVEN_SOFTWARE, p.decoder)
        val within = ProfileCheck.predict(box, PlaybackSettings(), film.copy(streams = film.streams.map { if (it.kind == StreamKind.VIDEO) it.copy(level = 41) else it }))
        assertEquals(DecoderTier.HARDWARE, within.decoder)
    }

    @Test fun theOverviewTellsAndroidsSoftwareFromRavens() {
        assertEquals("Android's software decoder", OverviewFilter.SOFTWARE.label)
        assertEquals("Raven's decoder", OverviewFilter.RAVEN.label)
    }
}
