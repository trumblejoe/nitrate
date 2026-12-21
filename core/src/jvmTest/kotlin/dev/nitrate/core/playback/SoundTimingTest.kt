package dev.nitrate.core.playback

import dev.nitrate.core.words.english
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundTimingTest {
    private class Settings(start: PlaybackSettings = PlaybackSettings()) : PlaybackSettingsRepository {
        val flow = MutableStateFlow(start)
        override val settings get() = flow
        override suspend fun current() = flow.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) { flow.value = transform(flow.value) }
    }

    private fun caps(vararg audio: AudioCodecCaps) = DeviceCapabilities(emptyMap(), audio.associateBy { it.codec }, emptySet(), 3840, 2160, "AFTKRT")

    private val steady = TimingRun(playedMs = SoundTiming.PASS_MS)
    private val wobbly = TimingRun(playedMs = 9_000, jumps = 2, wobbles = 1)
    private val dts = SoundFile("dts", "f1", "DTS-HD MA", 6, 3_600_000, watched = true)

    @Test fun onlyFormatsPassedThroughAreTimed() {
        val c = caps(AudioCodecCaps("dts", "ffmpeg", true), AudioCodecCaps("aac", "c2", false), AudioCodecCaps("ac3", "c2", true), AudioCodecCaps("truehd", null, false))
        assertEquals(listOf("dts", "ac3"), SoundTiming.toCheck(c))
    }

    @Test fun verdicts() {
        assertEquals(TimingVerdict.STEADY, SoundTiming.verdict(steady, null))
        assertEquals(TimingVerdict.PASSTHROUGH_UNSTEADY, SoundTiming.verdict(wobbly, steady))
        assertEquals(TimingVerdict.BOTH_UNSTEADY, SoundTiming.verdict(wobbly, wobbly))
        assertEquals(TimingVerdict.NOT_PASSED_THROUGH, SoundTiming.verdict(steady.copy(passedThrough = false), null))
        assertEquals(TimingVerdict.FAILED, SoundTiming.verdict(TimingRun(error = "ERROR_CODE_IO"), null))
        // One jump alone is the sound held up for a moment, not unsteady timing.
        assertEquals(TimingVerdict.STEADY, SoundTiming.verdict(steady.copy(jumps = 1), null))
    }

    /** The Fire TV's DTS: wobbled passed through, steady decoded: decoded here from then on, and Undo puts it back. */
    @Test fun wobblyPassthroughIsDecodedHereWithUndo() = runBlocking {
        val store = Settings()
        val c = caps(AudioCodecCaps("dts", "ffmpeg", true))
        val runs = mutableListOf<Boolean>()
        val results = SoundTiming.check(listOf(dts), c, store, { 1_000L }, run = { _, decode, _, _, _ -> runs += decode; if (decode) steady else wobbly })
        assertEquals(listOf(false, true), runs)
        val r = results.single()
        assertEquals(TimingVerdict.PASSTHROUGH_UNSTEADY, r.verdict)
        assertEquals(TimingChange.DECODE_HERE, r.change)
        assertEquals(DtsOutput.DECODE, store.current().dtsOutput)
        assertEquals(r, store.current().deviceCheck!!.sound["dts"])
        assertEquals("Passthrough timing check: DTS passed through drifted here; decoded here since", SoundTiming.quoted(store.current().deviceCheck, "dts")?.english())

        store.update { SoundTiming.undo(it, r) }
        assertEquals(DtsOutput.PASS_THROUGH, store.current().dtsOutput)
        val kept = store.current().deviceCheck!!.sound["dts"]!!
        assertTrue(kept.undone)
        assertNull(kept.change)
    }

    @Test fun steadyPassthroughChangesNothingAndIsNotComparedDecoded() = runBlocking {
        val store = Settings()
        val runs = mutableListOf<Boolean>()
        val r = SoundTiming.check(listOf(dts), caps(AudioCodecCaps("dts", "ffmpeg", true)), store, { 1L }, run = { _, decode, _, _, _ -> runs += decode; steady }).single()
        assertEquals(listOf(false), runs)
        assertEquals(TimingVerdict.STEADY, r.verdict)
        assertNull(r.change)
        assertEquals(PlaybackSettings().decodeHere, store.current().decodeHere)
    }

    /** Nothing here decodes TrueHD: the server converts its sound instead. */
    @Test fun noDecoderHereMeansTheServerConvertsTheSound() = runBlocking {
        val store = Settings()
        val truehd = SoundFile("truehd", "f2", null, 8, 7_200_000)
        val r = SoundTiming.check(listOf(truehd), caps(AudioCodecCaps("truehd", null, true)), store, { 1L }, run = { _, _, _, _, _ -> wobbly }).single()
        assertEquals(TimingChange.SERVER_CONVERTS, r.change)
        assertEquals(Override.NEVER, store.current().overrides["truehd"])
    }

    /** Unsteady decoded too: something else is wrong, so nothing changes. And a choice already made stays. */
    @Test fun nothingChangesWhenDecodingIsUnsteadyTooOrAlreadyChosen() = runBlocking {
        val store = Settings()
        val c = caps(AudioCodecCaps("dts", "ffmpeg", true))
        val both = SoundTiming.check(listOf(dts), c, store, { 1L }, run = { _, _, _, _, _ -> wobbly }).single()
        assertEquals(TimingVerdict.BOTH_UNSTEADY, both.verdict)
        assertNull(both.change)

        val chosen = Settings(PlaybackSettings().withDtsOutput(DtsOutput.DECODE))
        val r = SoundTiming.check(listOf(dts), c, chosen, { 1L }, run = { _, d, _, _, _ -> if (d) steady else wobbly }).single()
        assertEquals(TimingVerdict.PASSTHROUGH_UNSTEADY, r.verdict)
        assertNull(r.change)
    }

    /** DTS core only, when chosen, is what's timed passed through (as real playback sends it). */
    @Test fun coreOnlyIsTimedAsChosen() = runBlocking {
        val store = Settings(PlaybackSettings().withDtsOutput(DtsOutput.CORE))
        var core: Boolean? = null
        SoundTiming.check(listOf(dts), caps(AudioCodecCaps("dts", "ffmpeg", true)), store, { 1L }, run = { _, d, c, _, _ -> if (!d) core = c; steady })
        assertEquals(true, core)
    }

    @Test fun words() {
        assertEquals("DTS-HD MA 5.1", dts.describe)
        assertEquals("150 s, clock wobbled 1×, unsteady".substringBefore(", unsteady"), SoundTiming.runText(TimingRun(playedMs = 150_000, jumps = 2, wobbles = 1)).english())
        assertEquals("240 s, steady", SoundTiming.runText(steady).english())
        val r = SoundTimingResult("dts", TimingVerdict.PASSTHROUGH_UNSTEADY, change = TimingChange.DECODE_HERE, file = "DTS-HD MA 5.1")
        assertEquals("DTS-HD MA 5.1 · Drifts passed through → Decoded here", SoundTiming.line(r).english())
        assertEquals(8, SoundTiming.minutes(2))
    }
}
