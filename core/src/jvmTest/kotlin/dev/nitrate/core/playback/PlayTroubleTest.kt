package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayTroubleTest {
    private fun play(output: String = "dtshd", minutes: Long = 30, drifted: Boolean = false, dropouts: Boolean = false, jerky: Boolean = false) =
        PlayOutcome("HDMI:DENON-AVR", Words.plain("DENON-AVR (HDMI)"), output, minutes * 60_000, drifted, dropouts, jerky)

    @Test
    fun shortPlaysCountForNothing() {
        val s = PlayTrouble.record(PlaybackSettings(), play(minutes = 2, drifted = true), 1)
        assertTrue(s.troubles.isEmpty())
    }

    @Test
    fun mostPlaysTroubledOffersDecodeHere() {
        var s = PlaybackSettings()
        s = PlayTrouble.record(s, play(drifted = true), 1)
        s = PlayTrouble.record(s, play(drifted = true), 2)
        assertTrue(PlayTrouble.suggestions(s).isEmpty(), "two plays say too little")
        s = PlayTrouble.record(s, play(), 3)
        s = PlayTrouble.record(s, play(drifted = true), 4)
        val t = PlayTrouble.suggestions(s).single()
        assertEquals("DTS-HD MA / DTS:X untouched drifted in 3 of 4 plays", t.headline)
        assertEquals("dts", t.decode)
        assertEquals("DENON-AVR (HDMI) · DTS-HD MA / DTS:X untouched", t.tally.label)
        // Taking it: no longer offered once DTS is decoded here.
        assertTrue(PlayTrouble.suggestions(s.withDtsOutput(DtsOutput.DECODE)).isEmpty())
        // Not now: the count starts again.
        assertTrue(PlayTrouble.dismissed(s, t.key).troubles.isEmpty())
    }

    @Test
    fun fewTroubledPlaysOfferNothing() {
        var s = PlaybackSettings()
        repeat(5) { s = PlayTrouble.record(s, play(drifted = it == 0), it.toLong()) }
        assertTrue(PlayTrouble.suggestions(s).isEmpty())
        assertEquals("5 plays: 1 drifted", PlayTrouble.summaryLines(s).single().value)
    }

    @Test
    fun soundAndPictureAreCountedApart() {
        val hevc4k = PlayTrouble.pictureKey("hevc", 10, "hdr10", 2160, software = false)
        var s = PlaybackSettings()
        repeat(3) { s = PlayTrouble.record(s, play(output = "pcm6", jerky = true).copy(picture = hevc4k), it.toLong()) }
        // Decoded sound that played fine offers nothing; the stuttering 4K picture is offered its narrowest fix.
        val t = PlayTrouble.suggestions(s).single()
        assertEquals("HEVC 10-bit HDR10 4K stuttered in 3 of 3 plays", t.headline)
        assertEquals("Convert above 1080p", t.fixLabel)
        val fixed = t.fix!!.apply(s)
        assertEquals(1080, fixed.codecMaxHeight["hevc"])
        // Taken, it isn't offered again.
        assertTrue(PlayTrouble.suggestions(fixed).isEmpty())
        assertEquals("Picture · HEVC 10-bit HDR10 4K", s.troubles.getValue(hevc4k).label)
    }

    @Test
    fun theNarrowestPictureFix() {
        fun fix(key: String) = PlayTrouble.pictureFix(key, PlaybackSettings())!!
        assertEquals("Convert 10-bit", fix(PlayTrouble.pictureKey("hevc", 10, null, 1080, false)).second)
        assertEquals(SettingsChange.EightBitOnly("hevc"), fix(PlayTrouble.pictureKey("hevc", 10, null, 1080, false)).first)
        // 10-bit H.264 in Nitrate's decoder (8-bit hardware): 10-bit only, not all of H.264.
        assertEquals(SettingsChange.EightBitOnly("h264"), fix(PlayTrouble.pictureKey("h264", 10, null, 1080, software = true)).first)
        // H.264 4:2:2 in Nitrate's decoder: those profiles only.
        val h422 = PlayTrouble.pictureKey("h264", 10, null, 1080, DecoderTier.NITRATE_SOFTWARE, "High 4:2:2")
        assertEquals("picture|h264|10|sdr|1080|nitrate|422", h422)
        assertEquals(SettingsChange.ConvertHere(CapabilityRules.H264_422) to "Server converts", fix(h422).let { it.first to it.second.english() })
        assertEquals("H.264 10-bit 4:2:2/4:4:4 HD · Nitrate's decoder", PlayTrouble.pictureLabel(h422))
        assertNull(PlayTrouble.pictureFix(h422, PlaybackSettings(overrides = mapOf(CapabilityRules.H264_422 to Override.NEVER))))
        assertEquals("picture|h264|8|sdr|1080|hw", PlayTrouble.pictureKey("h264", 8, null, 1080, DecoderTier.HARDWARE, "High"))
        // Nitrate's decoder chosen for all of H.264: Server converts, as before.
        assertEquals(SettingsChange.ConvertHere("h264"), PlayTrouble.pictureFix(PlayTrouble.pictureKey("h264", 10, null, 1080, software = true), PlaybackSettings(nitrateDecoder = setOf("h264")))!!.first)
        assertEquals(SettingsChange.ConvertHere("vc1"), fix(PlayTrouble.pictureKey("vc1", 8, null, 1080, false)).first)
        assertEquals("H.264 10-bit HD · Nitrate's decoder", PlayTrouble.pictureLabel(PlayTrouble.pictureKey("h264", 10, null, 1080, true)))
        // Already converting that codec: nothing more to offer.
        assertNull(PlayTrouble.pictureFix(PlayTrouble.pictureKey("hevc", 10, null, 1080, false), PlaybackSettings(overrides = mapOf("hevc" to Override.NEVER))))
    }

    @Test
    fun jerkyByDroppedFramesAMinute() {
        assertTrue(PlayTrouble.jerky(dropped = 400, playedMs = 30 * 60_000))
        assertTrue(!PlayTrouble.jerky(dropped = 100, playedMs = 30 * 60_000))
    }

    /** A hardware decoder that stutters at 1080p is offered Nitrate's decoder first; if that stutters too, the server. */
    @Test
    fun aStutteringHardwareDecoderIsOfferedNitratesDecoderFirst() {
        val vc1 = PlayTrouble.pictureKey("vc1", 8, null, 1080, DecoderTier.HARDWARE)
        var s = PlaybackSettings()
        repeat(3) { s = PlayTrouble.record(s, play(output = "pcm6", jerky = true).copy(picture = vc1), it.toLong()) }
        val t = PlayTrouble.suggestions(s, nitrateDecodes = setOf("vc1")).single()
        assertEquals("Nitrate's decoder", t.fixLabel)
        val nitrate = t.fix!!.apply(s)
        assertEquals(setOf("vc1"), nitrate.nitrateDecoder)
        // Without Nitrate's decoder in the app, straight to the server.
        assertEquals("Server converts", PlayTrouble.suggestions(s).single().fixLabel)
        // Nitrate's decoder stuttering too: the server converts it, and the choice moves there.
        val viaNitrate = PlayTrouble.pictureKey("vc1", 8, null, 1080, DecoderTier.NITRATE_SOFTWARE)
        var n = nitrate
        repeat(3) { n = PlayTrouble.record(n, play(output = "pcm6", jerky = true).copy(picture = viaNitrate), it.toLong()) }
        val next = PlayTrouble.suggestions(n, nitrateDecodes = setOf("vc1")).single { it.key == viaNitrate }
        assertEquals("VC-1 HD · Nitrate's decoder stuttered in 3 of 3 plays", next.headline)
        val converted = next.fix!!.apply(n)
        assertEquals(Override.NEVER, converted.overrides["vc1"])
        assertTrue("vc1" !in converted.nitrateDecoder)
    }
}
