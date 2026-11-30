package dev.nitrate.core.playback

import dev.nitrate.core.remote.RemoteSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class AvSyncTest {
    private val ms = 1_000_000L

    /** The TV showing the clip: a flash lasting two frames every period from [firstMs]; [soundLateMs] later, the beep. */
    private fun recording(
        soundLateMs: Long,
        firstMs: Long = 1_700,
        fps: Double = 30.0,
        exposureMs: Double = 12.0,
        flashMs: Long = 83,
        beepMs: Long = 60,
        lengthMs: Long = 32_000,
        seed: Int = 1,
    ): Pair<List<LightSample>, List<ToneSample>> {
        val r = Random(seed)
        val flashes = generateSequence(firstMs) { it + AvSync.PERIOD_MS }.takeWhile { it < lengthMs - 500 }.toList()
        val frame = 1000.0 / fps
        val light = generateSequence(0.0) { it + frame }.takeWhile { it < lengthMs }.map { start ->
            val end = start + exposureMs
            // How much of the exposure the flash lit.
            val lit = flashes.sumOf { f -> (minOf(end, (f + flashMs).toDouble()) - maxOf(start, f.toDouble())).coerceAtLeast(0.0) } / exposureMs
            LightSample((start * ms).toLong(), (exposureMs * ms).toLong(), (18 + 200 * lit + r.nextDouble(-3.0, 3.0)).toFloat())
        }.toList()
        val tone = generateSequence(0L) { it + 2_500_000 }.takeWhile { it < lengthMs * ms }.map { t ->
            val on = flashes.any { f -> val b = (f + soundLateMs) * ms; t >= b && t < b + beepMs * ms }
            ToneSample(t, (if (on) 50f else 1f) * (1 + r.nextFloat() * 0.6f))
        }.toList()
        return light to tone
    }

    @Test fun measuresTheSoundLateOrEarly() {
        for (late in listOf(0L, 45L, 120L, -60L)) {
            val (light, tone) = recording(late, seed = late.toInt() + 7)
            val m = AvSync.measure(light, tone)
            assertNotNull("late $late", m)
            assertTrue("late $late measured ${m!!.soundLateMs}", abs(m.soundLateMs - late) <= 12)
            assertTrue(m.pairs >= 14)
        }
    }

    /** A sound 120 ms late is put right with −120 ms (Audio sync's positive is later). */
    @Test fun correctionIsTheOppositeToTheNearestFiveMs() {
        assertEquals(-120, AvMeasure(118, 15, 4).correctionMs)
        assertEquals(60, AvMeasure(-62, 15, 4).correctionMs)
        assertEquals(0, AvMeasure(2, 15, 4).correctionMs)
    }

    @Test fun noFlashesOrNoBeepsIsNoAnswer() {
        val (light, tone) = recording(40)
        val dark = light.map { it.copy(luma = 20f) }
        assertNull(AvSync.measure(dark, tone))
        assertEquals("Didn't see the flashes: point the camera at the screen", AvSync.whyNot(dark, tone))
        val silent = tone.map { it.copy(level = 1f) }
        assertNull(AvSync.measure(light, silent))
        assertEquals("Didn't hear the beeps: turn the sound up", AvSync.whyNot(light, silent))
    }

    @Test fun disagreeingTimingsAreNoAnswer() {
        val (light, _) = recording(0)
        val flashes = AvSync.flashes(light)
        // Beeps scattered round their flashes by up to ±200 ms.
        val r = Random(3)
        val tone = generateSequence(0L) { it + 2_500_000 }.takeWhile { it < 32_000 * ms }.map { t ->
            val on = flashes.withIndex().any { (i, f) -> val b = f + (if (i % 2 == 0) 200 else -150) * ms + r.nextLong(0, 30) * ms; t >= b && t < b + 60 * ms }
            ToneSample(t, if (on) 40f else 1f)
        }.toList()
        assertNull(AvSync.measure(light, tone))
    }

    @Test fun savedByOutputAndAddedToTheUsersOwn() {
        var s = PlaybackSettings(audioDelayMs = 25)
        s = AvSync.saved(s, mapOf("dts" to -60, "pcm" to 0))
        assertEquals(mapOf("dts" to -60), s.outputDelays)
        assertEquals(-35, AvSync.delayFor(s, "dts"))
        assertEquals(25, AvSync.delayFor(s, "pcm"))
        assertEquals(25, AvSync.delayFor(s, null))
        assertEquals("DTS untouched −60 ms", AvSync.summary(s.outputDelays))
        assertEquals("Decoded here", AvSync.outputLabel(AvSync.outputKey(null)))
    }

    /** Decoded first; a second format the TV decodes too is stopped and skipped; each output timed once. */
    @Test fun runTimesEachOutputOnce() = kotlinx.coroutines.test.runTest {
        val played = mutableListOf<String>()
        var stops = 0
        val outputs = mapOf("pcm" to "pcm", "dts" to "dts", "truehd" to "pcm")
        val results = AvSync.run(
            formats = listOf("truehd", "dts", "pcm"),
            play = { played += it },
            playing = { f, _ -> outputs[f] },
            stop = { stops++ },
            record = { kotlinx.coroutines.delay(AvSync.SETTLE_MS + 1); recording(if (played.last() == "dts") 80 else 0, seed = played.size) },
        )
        assertEquals(listOf("pcm", "dts", "truehd"), played)
        assertEquals(1, stops)
        assertEquals(listOf("pcm", "dts"), results.map { it.output })
        assertEquals(0, results[0].correction)
        assertTrue(results[1].correction!! in -90..-70)
    }

    @Test fun aTvThatDoesntAnswerEndsTheRun() = kotlinx.coroutines.test.runTest {
        val results = AvSync.run(listOf("pcm", "dts"), play = {}, playing = { _, _ -> null }, stop = {}, record = { null })
        assertEquals(1, results.size)
        assertEquals("The TV didn't answer: is Nitrate open on it?", results.single().why)
    }

    @Test fun messagesRoundTrip() {
        val m = RemoteSync(RemoteSync.Kind.SAVE, "run-1", delays = mapOf("dts" to -60))
        assertEquals(m, RemoteSync.decode(RemoteSync.encode(m)))
        assertNull(RemoteSync.decode("not json"))
    }
}
