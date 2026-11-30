package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayTroubleTest {
    private fun play(output: String = "dtshd", minutes: Long = 30, drifted: Boolean = false, dropouts: Boolean = false, jerky: Boolean = false) =
        PlayOutcome("HDMI:DENON-AVR", "DENON-AVR (HDMI)", output, minutes * 60_000, drifted, dropouts, jerky)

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
        assertEquals("Server converts", fix(PlayTrouble.pictureKey("h264", 10, null, 1080, software = true)).second)
        assertEquals(SettingsChange.ConvertHere("vc1"), fix(PlayTrouble.pictureKey("vc1", 8, null, 1080, false)).first)
        assertEquals("H.264 10-bit HD · software", PlayTrouble.pictureLabel(PlayTrouble.pictureKey("h264", 10, null, 1080, true)))
        // Already converting that codec: nothing more to offer.
        assertNull(PlayTrouble.pictureFix(PlayTrouble.pictureKey("hevc", 10, null, 1080, false), PlaybackSettings(overrides = mapOf("hevc" to Override.NEVER))))
    }

    @Test
    fun jerkyByDroppedFramesAMinute() {
        assertTrue(PlayTrouble.jerky(dropped = 400, playedMs = 30 * 60_000))
        assertTrue(!PlayTrouble.jerky(dropped = 100, playedMs = 30 * 60_000))
    }
}
