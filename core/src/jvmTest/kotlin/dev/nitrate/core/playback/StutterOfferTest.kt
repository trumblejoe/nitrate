package dev.nitrate.core.playback

import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StutterOfferTest {
    @Test fun `struggling is a quarter of the frames gone over ten seconds of steady play`() {
        val w = StutterWatch()
        w.played(8_000); w.dropped(100)
        // Too soon to judge, however many.
        assertFalse(w.struggling(23.976f))
        w.played(4_000)
        // 12 s at 23.976 fps is 288 frames due: 100 is over a quarter.
        assertTrue(w.struggling(23.976f))
        assertFalse(w.struggling(null))
        w.reset()
        w.played(60_000); w.dropped(20)
        assertFalse(w.struggling(23.976f))
    }

    @Test fun `H264 4-2-2 in Nitrate's decoder is offered converting those profiles only`() {
        // The Big O case: 1440x1080 10-bit High 4:2:2 on a Fire TV, in Nitrate's FFmpeg decoder.
        val key = PlayTrouble.pictureKey("h264", 10, null, 1080, DecoderTier.NITRATE_SOFTWARE, "High 4:2:2")
        val offer = StutterOffer.of(key, "h264", PlaybackSettings())!!
        assertEquals("The picture is stuttering: this device decodes H.264 10-bit 4:2:2/4:4:4 HD in software and cannot keep up.", offer.headline.english())
        assertEquals("Convert this time", offer.now.label.english())
        assertEquals("h264", (offer.now as PlaybackFix.ConvertPart).codec)
        val always = offer.always as PlaybackFix.Change
        assertEquals(SettingsChange.ConvertHere(CapabilityRules.H264_422), always.change)
        assertEquals("Always convert H.264 4:2:2 and 4:4:4", always.label.english())
        // Already converted that way: only this time.
        val set = PlaybackSettings(overrides = mapOf(CapabilityRules.H264_422 to Override.NEVER))
        assertNull(StutterOffer.of(key, "h264", set)!!.always)
    }

    @Test fun `a picture the server converted has nothing to offer`() {
        assertNull(StutterOffer.of(null, "h264", PlaybackSettings()))
    }

    @Test fun `hardware 4K stutter offers converting above 1080p`() {
        val key = PlayTrouble.pictureKey("hevc", 10, "hdr10", 2160, DecoderTier.HARDWARE)
        val offer = StutterOffer.of(key, "hevc", PlaybackSettings())!!
        assertEquals("Always convert HEVC above 1080p", offer.always!!.label.english())
    }
}
