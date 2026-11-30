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
    fun decodedSoundIsToldNotFixed() {
        var s = PlaybackSettings()
        repeat(3) { s = PlayTrouble.record(s, play(output = "pcm6", jerky = true), it.toLong()) }
        val t = PlayTrouble.suggestions(s).single()
        assertNull(t.decode)
        assertEquals("Decoded here · 5.1 stuttered in 3 of 3 plays", t.headline)
    }

    @Test
    fun jerkyByDroppedFramesAMinute() {
        assertTrue(PlayTrouble.jerky(dropped = 400, playedMs = 30 * 60_000))
        assertTrue(!PlayTrouble.jerky(dropped = 100, playedMs = 30 * 60_000))
    }
}
