package dev.nitrate.core.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class DtsOutputTest {
    @Test fun passesThroughByDefault() = assertEquals(DtsOutput.PASS_THROUGH, PlaybackSettings().dtsOutput)

    @Test fun eachChoiceReadsBack() {
        DtsOutput.entries.forEach { o -> assertEquals(o, PlaybackSettings().withDtsOutput(o).dtsOutput) }
    }

    /** Decode here is the drift fix's own choice ("dts" in decodeHere); the other formats there stay. */
    @Test fun decodeHereSharesTheDriftFix() {
        val s = PlaybackSettings(decodeHere = setOf("eac3"))
        assertEquals(setOf("eac3", "dts"), s.withDtsOutput(DtsOutput.DECODE).decodeHere)
        assertEquals(DtsOutput.DECODE, SettingsChange.DecodeHere("dts").apply(PlaybackSettings(dtsCoreOnly = true)).dtsOutput)
        val core = s.withDtsOutput(DtsOutput.DECODE).withDtsOutput(DtsOutput.CORE)
        assertEquals(setOf("eac3"), core.decodeHere)
        assertEquals(true, core.dtsCoreOnly)
    }
}
