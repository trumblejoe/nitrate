package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import dev.nitrate.core.remote.RemoteSync
import dev.nitrate.core.setup.Checkup
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The phone watching the TV check ([PhoneWatch]): what its camera and microphone would measure,
 * made up from the clips' own schedules and how a TV and a phone's camera turn levels into light
 * and brightness, judged as the TV judges it.
 */
class PhoneWatchTest {
    private val ms = 1_000_000L

    private fun clip(id: String, kind: String, format: String, title: String = id) = CheckClip(id, title, kind, format, "")
    private val dtsClip = clip("dts_51", "Sound", "dts", "DTS 5.1")
    private val ac3Clip = clip("dolby_digital_51", "Sound", "ac3", "Dolby Digital 5.1")
    private val peaks = clip(PhoneWatch.PEAKS_HDR10, "Look", "peaks:HDR10", "HDR highlights · HDR10")
    private val steps = clip(PhoneWatch.BLACK_STEPS_CLIP, "Look", TvCheck.BLACK_STEPS, "Black steps")
    private val motion = clip(PhoneWatch.CADENCE_CLIP, "Look", TvCheck.CADENCE, "Film motion · 23.976")

    // ---- The camera ----

    /** A 32 × 18 grid with the TV in columns [tvCols] and rows 4..13; the room dim, the TV's light reaching the wall beside it. */
    private class Scene(val tvCols: IntRange = 8..23, val tvRows: IntRange = 4..13) {
        fun isTv(c: Int, r: Int) = c in tvCols && r in tvRows
        fun isWall(c: Int, r: Int) = !isTv(c, r) && (c == tvCols.first - 1 || c == tvCols.last + 1) && r in tvRows
    }

    /**
     * Camera pictures at [fps] from clip time [fromMs] to [toMs] (the phone's clock offset by [clockNs]):
     * each TV cell's brightness the camera's response (about the light's 1/2.2 power) to the TV's
     * [light] at that moment (0..1 of its brightest), scaled by [exposure], clipped at 255, with noise.
     */
    private fun film(
        light: (Double) -> Double,
        fromMs: Double,
        toMs: Double,
        fps: Double = 30.0,
        exposure: (Double) -> Double = { 230.0 },
        scene: Scene = Scene(),
        noise: Double = 1.0,
        clockNs: Long = 7_000_000_000L,
        seed: Int = 1,
    ): List<LightFrame> {
        val r = Random(seed)
        val step = 1000.0 / fps
        return generateSequence(fromMs) { it + step }.takeWhile { it < toMs }.map { t ->
            val l = light(t)
            val k = exposure(t)
            val cells = (0 until 18).flatMap { row ->
                (0 until 32).map { col ->
                    val v = when {
                        scene.isTv(col, row) -> k * l.pow(1 / 2.2) + 4
                        scene.isWall(col, row) -> k * (0.08 * l).pow(1 / 2.2) + 4
                        else -> 10.0
                    } + r.nextDouble(-noise, noise)
                    v.roundToInt().coerceIn(0, 255)
                }
            }
            LightFrame(clockNs + (t * ms).toLong(), 32, 18, cells)
        }.toList()
    }

    // ---- HDR highlights ----

    /** The peaks clip's schedule: the peak first, then reference and peak in turn. */
    private fun peakNow(t: Double) = t < PhoneWatch.PEAKS_SETTLE_MS || ((t - PhoneWatch.PEAKS_SETTLE_MS) % (2 * PhoneWatch.PEAKS_STEP_MS)) >= PhoneWatch.PEAKS_STEP_MS

    /** The TV's light for the two greys: [peak] over [reference] times as bright (as a share of the peak). */
    private fun greys(ratio: Double): (Double) -> Double = { t -> if (peakNow(t)) 1.0 else 1.0 / ratio }

    @Test fun hdrShownMeasuresOneGreySeveralTimesTheOther() {
        // A 700-nit TV in HDR: the peak 7 times the 100-nit white.
        val seen = PhoneWatch.see(peaks.id, WatchKind.HDR_PEAKS, film(greys(7.0), 2_000.0, 20_000.0))
        val ratio = assertNotNull(seen.peakRatio, seen.note?.english())
        assertTrue(ratio in 2.2f..2.7f, "ratio $ratio")
        val a = assertNotNull(PhoneWatch.answer(peaks, seen))
        assertEquals(Answer.YES, a.answer)
        assertTrue(a.words.english().matches(Regex("One grey measured 2\\.\\d times the other: HDR")), a.words.english())
        // The TV far off, a fourteenth of the picture: the same.
        val far = PhoneWatch.see(peaks.id, WatchKind.HDR_PEAKS, film(greys(7.0), 2_000.0, 20_000.0, scene = Scene(tvCols = 12..19, tvRows = 6..10)))
        assertTrue(far.peakRatio!! in 2.2f..2.7f, "far ratio ${far.peakRatio}")
    }

    @Test fun toneMappedGreysMeasureNearlyAlike() {
        // Tone-mapped to SDR: 100-nit white near the top, the peak a little above it.
        val seen = PhoneWatch.see(peaks.id, WatchKind.HDR_PEAKS, film(greys(1.6), 2_000.0, 20_000.0))
        assertTrue(seen.peakRatio!! < PhoneWatch.SDR_RATIO, "ratio ${seen.peakRatio}")
        assertEquals(Answer.NO to "The two greys measured nearly alike: shown without HDR", PhoneWatch.answer(peaks, seen)?.let { it.answer to it.words.english() })
        // Exactly alike (clipped to the same white by the box): still the TV, still No.
        val flat = PhoneWatch.see(peaks.id, WatchKind.HDR_PEAKS, film({ 0.6 }, 2_000.0, 20_000.0))
        assertEquals(Answer.NO, PhoneWatch.answer(peaks, flat)?.answer, flat.toString())
    }

    @Test fun inBetweenIsNotSure() {
        val seen = PhoneWatch.see(peaks.id, WatchKind.HDR_PEAKS, film(greys(3.0), 2_000.0, 20_000.0))
        assertTrue(seen.peakRatio!! in PhoneWatch.SDR_RATIO..PhoneWatch.HDR_RATIO, "ratio ${seen.peakRatio}")
        assertNull(PhoneWatch.answer(peaks, seen)?.let { it.answer to it.words.english() })
    }

    @Test fun aSaturatedCameraIsNotSure() {
        // Exposure far too high: both greys run out of range and look alike, which mustn't read as No.
        val seen = PhoneWatch.see(peaks.id, WatchKind.HDR_PEAKS, film(greys(7.0), 2_000.0, 20_000.0, exposure = { 900.0 }))
        assertTrue(seen.saturated)
        assertNull(seen.peakRatio)
        assertNull(PhoneWatch.answer(peaks, seen)?.let { it.answer to it.words.english() })
        assertNull(PhoneWatch.answer(peaks, PhoneSeen(peaks.id, WatchKind.HDR_PEAKS, peakRatio = 3.0f, saturated = true)))
    }

    @Test fun exposureFollowingTheGreysIsNotSure() {
        // The camera's exposure not held: after each change it creeps back towards the same brightness.
        var target = 230.0
        var last = 0.0
        val adapting: (Double) -> Double = { t ->
            val l = if (peakNow(t)) 1.0 else 1.0 / 7
            val want = 120.0 / l.pow(1 / 2.2)
            target += (want - target) * (1 - kotlin.math.exp(-(t - last) / 250.0))
            last = t
            target
        }
        val seen = PhoneWatch.see(peaks.id, WatchKind.HDR_PEAKS, film(greys(7.0), 2_000.0, 20_000.0, exposure = adapting))
        assertNull(seen.peakRatio, "ratio ${seen.peakRatio}")
        assertNotNull(seen.note?.english())
        assertNull(PhoneWatch.answer(peaks, seen)?.let { it.answer to it.words.english() })
    }

    @Test fun noTvInViewIsNotSure() {
        val seen = PhoneWatch.see(peaks.id, WatchKind.HDR_PEAKS, film(greys(7.0), 2_000.0, 20_000.0, scene = Scene(tvCols = 40..41)))
        assertNull(seen.peakRatio)
        assertEquals("Could not see the TV: point the phone at it", seen.note?.english())
    }

    // ---- Black steps ----

    /** The black steps clip's level at clip time [t] ms. */
    private fun stepLevel(t: Double): Int = when {
        t < PhoneWatch.BLACK_SETTLE_MS -> 30
        t < PhoneWatch.BLACK_SETTLE_MS + PhoneWatch.BLACK_WHITE_MS -> 235
        else -> PhoneWatch.BLACK_LEVELS[((t - PhoneWatch.BLACK_SETTLE_MS - PhoneWatch.BLACK_WHITE_MS) / PhoneWatch.BLACK_STEP_MS).toInt().coerceAtMost(PhoneWatch.BLACK_LEVELS.size - 1)]
    }

    /** A TV showing limited-range video right (16 black, 235 white), with [floor] its black's own glow. */
    private fun rightRange(floor: Double = 0.0005) = { level: Int -> floor + (1 - floor) * ((level - 16).coerceAtLeast(0) / 219.0).pow(2.4) }

    /** Crushed: the darkest steps (20, 22) lost in black. */
    private val crushed = { level: Int -> 0.0005 + ((level - 23).coerceAtLeast(0) / 212.0).pow(2.4) }

    /** Washed out: limited range taken as full range, so black is grey and below black shows. */
    private val washedOut = { level: Int -> 0.0005 + (level / 255.0).pow(2.4) }

    /** The camera holding its exposure where level 30 looks mid-grey. */
    private fun stepsFilm(tv: (Int) -> Double, fps: Double = 30.0, seed: Int = 2): List<LightFrame> {
        val k = 110 / tv(30).pow(1 / 2.2)
        return film({ t -> tv(stepLevel(t)) }, 600.0, PhoneWatch.BLACK_CLIP_MS.toDouble(), fps = fps, exposure = { k }, seed = seed)
    }

    @Test fun everyStepShowingAndNothingBelowBlackIsRight() {
        for (floor in listOf(0.0, 0.0005, 0.002)) { // OLED, a good LCD, a glowing one
            val seen = PhoneWatch.see(steps.id, WatchKind.BLACK_STEPS, stepsFilm(rightRange(floor)))
            assertNotNull(seen.blackSteps, seen.note?.english())
            assertEquals(false, seen.belowBlack)
            assertEquals(Answer.YES to "Every step above black showed, and nothing below it", PhoneWatch.answer(steps, seen)?.let { it.answer to it.words.english() }, "floor $floor: $seen")
        }
    }

    @Test fun crushedBlacksLoseTheDarkestSteps() {
        val seen = PhoneWatch.see(steps.id, WatchKind.BLACK_STEPS, stepsFilm(crushed))
        assertEquals(listOf(false, false, true, true, true), PhoneWatch.stepsShown(seen.blackSteps!!, seen.noise!!))
        assertEquals(Answer.NO to "The 2 darkest steps did not show: blacks crushed", PhoneWatch.answer(steps, seen)?.let { it.answer to it.words.english() })
    }

    @Test fun belowBlackShowingIsWashedOut() {
        val seen = PhoneWatch.see(steps.id, WatchKind.BLACK_STEPS, stepsFilm(washedOut))
        assertEquals(true, seen.belowBlack)
        assertEquals(Answer.NO to "Blacker than black showed: blacks washed out", PhoneWatch.answer(steps, seen)?.let { it.answer to it.words.english() })
    }

    @Test fun noWhiteSecondOrTooDarkIsNotSure() {
        // Pointed at the wall: no white second.
        val wall = PhoneWatch.see(steps.id, WatchKind.BLACK_STEPS, film({ 0.0 }, 600.0, 18_000.0))
        assertNull(wall.blackSteps)
        assertNull(PhoneWatch.answer(steps, wall)?.let { it.answer to it.words.english() })
        // A camera so dark even the brightest step doesn't show: nothing said about the darker ones.
        val dark = PhoneWatch.see(steps.id, WatchKind.BLACK_STEPS, film({ t -> rightRange()(stepLevel(t)) }, 600.0, 18_000.0, exposure = { 230.0 }))
        assertEquals("Too dark for the phone's camera to see the darkest steps", dark.note)
        assertNull(PhoneWatch.answer(steps, dark), dark.toString())
    }

    // ---- Film motion ----

    /**
     * The film motion clip on a TV refreshing [hz] times a second, each film picture held for the
     * refreshes [hold] gives it (3:2 at 60 Hz), filmed at [fps] with a [exposureMs] exposure.
     */
    private fun motionFilm(hz: Double, hold: (Int) -> Int, fps: Double, exposureMs: Double = 2.0, seconds: Double = 12.0, seed: Int = 3): List<LightFrame> {
        val refresh = 1000.0 / hz
        // When each film picture comes on screen.
        val starts = mutableListOf(0.0)
        while (starts.last() < seconds * 1000) starts += starts.last() + hold(starts.size - 1) * refresh
        fun shown(t: Double) = starts.indexOfLast { it <= t }.coerceAtLeast(0)
        val r = Random(seed)
        val step = 1000.0 / fps
        // The TV in columns 4..27: 1920 px over 24 cells; the bar 320 px, 40 px further each picture.
        fun cells(picture: Int): DoubleArray {
            val x0 = (picture * 40 % 2240) - 320.0
            return DoubleArray(24) { c ->
                val a = c * 80.0
                val covered = (minOf(a + 80, x0 + 320) - maxOf(a, x0)).coerceIn(0.0, 80.0) / 80
                128 + 107 * covered
            }
        }
        return generateSequence(500.0) { it + step }.takeWhile { it < seconds * 1000 }.map { t ->
            // Light gathered over the exposure: a change inside it is split between two pictures.
            val parts = 8
            val mix = DoubleArray(24)
            for (p in 0 until parts) cells(shown(t + exposureMs * p / parts)).forEachIndexed { i, v -> mix[i] += v / parts }
            val grid = (0 until 18).flatMap { row ->
                (0 until 32).map { col -> (if (col in 4..27 && row in 3..14) mix[col - 4] else 12.0) + r.nextDouble(-1.0, 1.0) }.map { it.roundToInt() }
            }
            LightFrame(3_000_000_000L + (t * ms).toLong(), 32, 18, grid)
        }.toList()
    }

    @Test fun aMatchedDisplayHoldsEveryPictureAlike() {
        for (fps in listOf(120.0, 240.0)) {
            val m = PhoneWatch.cadence(motionFilm(23.976, { 1 }, fps), fps.toFloat())
            assertEquals(PhoneWatch.Cadence.EVEN, m.cadence, "at $fps: ${m.intervalsMs.take(20)}")
            val seen = PhoneWatch.see(motion.id, WatchKind.CADENCE, motionFilm(23.976, { 1 }, fps), cameraFps = fps.toFloat())
            assertEquals(Answer.YES to "Each picture held as long as the last: the display matched 23.976", PhoneWatch.answer(motion, seen)?.let { it.answer to it.words.english() })
        }
        // A 100 fps camera: each time off by up to 10 ms, still even.
        assertEquals(PhoneWatch.Cadence.EVEN, PhoneWatch.cadence(motionFilm(23.976, { 1 }, 100.0), 100f).cadence)
        // A display at 47.952 Hz showing each picture twice: still even.
        assertEquals(PhoneWatch.Cadence.EVEN, PhoneWatch.cadence(motionFilm(47.952, { 2 }, 120.0), 120f).cadence)
    }

    @Test fun threeTwoAtSixtyHzJudders() {
        for ((fps, exposure) in listOf(120.0 to 2.0, 240.0 to 2.0, 120.0 to 8.0)) {
            val frames = motionFilm(59.94, { if (it % 2 == 0) 3 else 2 }, fps, exposureMs = exposure)
            val m = PhoneWatch.cadence(frames, fps.toFloat())
            assertEquals(PhoneWatch.Cadence.UNEVEN, m.cadence, "at $fps, $exposure ms: ${m.intervalsMs.take(20)}")
            val seen = PhoneWatch.see(motion.id, WatchKind.CADENCE, frames, cameraFps = fps.toFloat())
            assertEquals(Answer.NO to "Pictures held 33 and 50 ms in turn: 3:2 judder", PhoneWatch.answer(motion, seen)?.let { it.answer to it.words.english() })
        }
    }

    @Test fun aSixtyFpsCameraCantTell() {
        val seen = PhoneWatch.see(motion.id, WatchKind.CADENCE, motionFilm(59.94, { if (it % 2 == 0) 3 else 2 }, 60.0), cameraFps = 60f)
        assertNull(seen.cadenceMs)
        assertEquals("The phone's camera ran at 60 pictures a second: too slow to time the TV's (it needs 100)", seen.note?.english())
        assertNull(PhoneWatch.answer(motion, seen)?.let { it.answer to it.words.english() })
        // Its rate from the pictures' own times when the phone doesn't say.
        assertEquals(60, PhoneWatch.cadence(motionFilm(23.976, { 1 }, 60.0)).cameraFps?.roundToInt())
    }

    @Test fun filmMotionThePhoneCouldntTellIsKeptAsNotSureOnce() {
        // A phone camera too slow for it: kept as Not sure in its words, so it isn't offered as new again and again.
        val slow = PhoneWatch.see(motion.id, WatchKind.CADENCE, motionFilm(59.94, { if (it % 2 == 0) 3 else 2 }, 60.0), cameraFps = 60f)
        assertEquals(slow.note, PhoneWatch.unsureKept(motion, slow, answeredBefore = false))
        // Never over an earlier answer, never without a sighting (the phone left, or didn't answer in time).
        assertNull(PhoneWatch.unsureKept(motion, slow, answeredBefore = true))
        assertNull(PhoneWatch.unsureKept(motion, null, answeredBefore = false))
        // A stand-in the phone couldn't tell asks the person its question instead; a measured answer is an answer.
        val dark = PhoneSeen(steps.id, WatchKind.BLACK_STEPS, note = Words.plain("Too dark for the phone's camera to see the darkest steps"))
        assertNull(PhoneWatch.unsureKept(steps, dark, answeredBefore = false))
        val even = PhoneWatch.see(motion.id, WatchKind.CADENCE, motionFilm(23.976, { 1 }, 120.0), cameraFps = 120f)
        assertNull(PhoneWatch.unsureKept(motion, even, answeredBefore = false))
        // Kept, it's answered: no longer new for a phone, and it says nothing about film motion.
        val kept = mapOf(motion.id to SeenClip(Answer.UNSURE, TvCheck.CADENCE, motion.title, 10, phone = slow.note))
        assertTrue(Checkup.newTvClips(kept.keys, listOf(motion), phone = true).isEmpty())
        assertNull(TvCheck.filmMotion(kept, FrameRateMatch.OFF))
    }

    @Test fun otherJudderIsNotSure() {
        // 24 pictures a second on 50 Hz: two refreshes each, a third every twelfth. Not even, not 3:2.
        val m = PhoneWatch.cadence(motionFilm(50.0, { if (it % 12 == 11) 3 else 2 }, 120.0), 120f)
        assertNull(m.cadence, m.intervalsMs.take(30).toString())
        assertTrue(m.intervalsMs.isNotEmpty())
    }

    @Test fun cadenceFromIntervalsAlone() {
        assertEquals(PhoneWatch.Cadence.EVEN, PhoneWatch.cadenceOf(List(30) { 41.7f }, 120f))
        assertEquals(PhoneWatch.Cadence.UNEVEN, PhoneWatch.cadenceOf(List(30) { if (it % 2 == 0) 50f else 33.4f }, 120f))
        // Too few, or a camera too slow.
        assertNull(PhoneWatch.cadenceOf(List(5) { 41.7f }, 120f))
        assertNull(PhoneWatch.cadenceOf(List(30) { 41.7f }, 60f))
        // Many missed pictures: not sure.
        assertNull(PhoneWatch.cadenceOf(List(30) { if (it % 3 == 0) 83.4f else 41.7f }, 120f))
    }

    // ---- Sound ----

    /** 20 s of the badge sound clip at 48 kHz: 440 Hz per speaker for 1.1 s of each 1.5 s slot, the subwoofer's 60 Hz, over the room's hiss. */
    private fun soundClip(tone: Double, hiss: Double = 0.002, seed: Int = 4, extra: (Double) -> Double = { 0.0 }): FloatArray {
        val r = Random(seed)
        val rate = 48_000
        return FloatArray(rate * 20) { i ->
            val t = i.toDouble() / rate
            val slot = (t / 1.5).toInt() % 6
            val on = t % 1.5 < 1.1
            val hz = if (slot == 5) 60.0 else 440.0
            ((if (on) tone * sin(2 * PI * hz * t) else 0.0) + r.nextDouble(-hiss, hiss) * 1.7 + extra(t)).toFloat()
        }
    }

    private fun listen(pcm: FloatArray) = PhoneWatch.SOUND_TONES_HZ.associateWith { PhoneWatch.listen(pcm, 48_000, 1_000_000_000L, it) }

    @Test fun theClipsTonesAreHeard() {
        for (tone in listOf(0.2, 0.01, 0.003)) {
            assertEquals(PhoneWatch.Hearing(true), PhoneWatch.heard(listen(soundClip(tone))), "tone $tone")
        }
    }

    @Test fun silenceIsNo() {
        val seen = PhoneWatch.see(dtsClip.id, WatchKind.SOUND, tones = listen(soundClip(0.0)))
        assertEquals(false, seen.heard)
        // Heard nothing: the receiver got the clip and played it silently, or got nothing.
        assertEquals(Answer.NO to "The phone heard nothing", PhoneWatch.answer(dtsClip, seen)?.let { it.answer to it.words.english() })
    }

    @Test fun soundWithoutTheTonesOrNoMicrophoneIsNotSure() {
        // Someone talking (a 1 kHz voice coming and going), the receiver silent.
        val talk = PhoneWatch.heard(listen(soundClip(0.0) { t -> if ((t * 2).toInt() % 3 == 0) 0.05 * sin(2 * PI * 1000 * t) else 0.0 }))
        assertNull(talk.heard)
        assertEquals("Heard sound, but not the clip's tones", talk.note)
        // A microphone not allowed gives zeros: never "heard nothing".
        val zeros = PhoneWatch.heard(listen(FloatArray(48_000 * 20)))
        assertNull(zeros.heard)
        // Too short.
        assertNull(PhoneWatch.heard(listen(soundClip(0.0).copyOf(48_000 * 3))).heard)
        assertNull(PhoneWatch.heard(emptyMap()).heard)
    }

    @Test fun soundHeardIsLeftToThePerson() {
        // The phone only listens: which format the receiver shows is the person's to say.
        val heard = PhoneSeen(dtsClip.id, WatchKind.SOUND, heard = true)
        assertNull(PhoneWatch.answer(dtsClip, heard)?.let { it.answer to it.words.english() })
        assertNull(PhoneWatch.answer(dtsClip, PhoneSeen(dtsClip.id, WatchKind.SOUND)))
        // Another clip's sighting answers nothing.
        assertNull(PhoneWatch.answer(ac3Clip, heard.copy(heard = false)))
    }

    /** The tone measure the sync meters use, now at any pitch: a sine of amplitude A gives about A/2 at its own pitch. */
    @Test fun toneLevelAtAnyPitch() {
        val rate = 48_000.0
        for (hz in listOf(60.0, 440.0, 1_000.0)) {
            val n = 2_400
            val s = AvSync.toneSample(5, n, rate, hz) { i -> 0.4 * sin(2 * PI * hz * i / rate) }
            assertTrue(abs(s.level - 0.2f) < 0.02f, "$hz Hz: ${s.level}")
            assertTrue(abs(s.loudness - 0.4f / kotlin.math.sqrt(2f)) < 0.01f)
            // Another pitch barely shows.
            val other = AvSync.toneSample(5, n, rate, hz) { i -> 0.4 * sin(2 * PI * (hz * 3 + 100) * i / rate) }
            assertTrue(other.level < 0.02f, "$hz Hz off-pitch: ${other.level}")
        }
        // The sync check's own pitch stays 1 kHz.
        val beep = AvSync.toneSample(0, 120, rate) { i -> 0.4 * sin(2 * PI * 1000 * i / rate) }
        assertTrue(abs(beep.level - 0.2f) < 0.03f, "${beep.level}")
    }

    // ---- The run, the stored answers and the messages ----

    private val catalog = listOf(
        clip("hdr10", "Picture", "HDR10"), clip("hlg", "Picture", "HLG"), clip("dolby_vision_81", "Picture", "DOVI"),
        clip("look_blacklevel", "Look", TvCheck.BLACK_LEVEL), dtsClip, clip("decode_av1", "Decode", TvCheck.AV1),
        peaks, clip(PhoneWatch.PEAKS_HLG, "Look", "peaks:HLG"), steps, motion,
    )

    @Test fun aWatchingPhoneRunsItsOwnClipsInPlaceOfTheQuestions() {
        val questions = catalog.filterNot(PhoneWatch::isPhoneOnly)
        assertEquals(
            listOf(PhoneWatch.PEAKS_HDR10, PhoneWatch.PEAKS_HLG, "dolby_vision_81", PhoneWatch.BLACK_STEPS_CLIP, "dts_51", "decode_av1", PhoneWatch.CADENCE_CLIP),
            PhoneWatch.withPhone(questions, catalog).map { it.id },
        )
        // The phone gone: each question back as itself, film motion left out.
        assertEquals(questions.map { it.id }, PhoneWatch.withoutPhone(PhoneWatch.withPhone(questions, catalog), catalog).map { it.id })
        assertEquals("hdr10", PhoneWatch.answers(PhoneWatch.PEAKS_HDR10))
        assertEquals("look_blacklevel", PhoneWatch.answers(PhoneWatch.BLACK_STEPS_CLIP))
        assertEquals(PhoneWatch.CADENCE_CLIP, PhoneWatch.answers(PhoneWatch.CADENCE_CLIP))
        assertNull(PhoneWatch.answers("hdr10"))
        assertEquals("look_blacklevel", PhoneWatch.questionOf(steps, catalog).id)
        assertEquals(motion, PhoneWatch.questionOf(motion, catalog))
        // What the phone does for each.
        assertEquals(WatchKind.SOUND, PhoneWatch.watchKind(dtsClip))
        assertEquals(WatchKind.HDR_PEAKS, PhoneWatch.watchKind(peaks))
        assertNull(PhoneWatch.watchKind(catalog.first()))
        assertTrue(WatchKind.SOUND.listens && WatchKind.CADENCE.fastCamera)
    }

    @Test fun phoneOnlyClipsAreNeverNewWorkForAPerson() {
        assertEquals(listOf("dts_51", "decode_av1"), Checkup.newTvClips(setOf("hdr10", "hlg", "dolby_vision_81", "look_blacklevel"), catalog).map { it.id })
    }

    @Test fun highlightsAreKnownWhereTheScreenTakesNoSuchHdr() {
        val noHlg = Baseline(setOf("HDR10"), null, null)
        assertNull(noHlg.known(peaks))
        assertEquals("The screen does not take HLG", noHlg.known(clip(PhoneWatch.PEAKS_HLG, "Look", "peaks:HLG")))
        assertEquals("The screen takes no HDR", Baseline(emptySet(), null, null).known(peaks))
        assertNull(Baseline(null, null, null).known(peaks))
        assertNull(noHlg.known(steps))
    }

    @Test fun juddersOfferMatchFrameRateNeverApplied() {
        val judder = mapOf(PhoneWatch.CADENCE_CLIP to SeenClip(Answer.NO, TvCheck.CADENCE, "Film motion · 23.976", 1, phone = Words.plain("Pictures held 33 and 50 ms in turn: 3:2 judder")))
        val advice = TvCheck.advice(judder, caps(), PlaybackSettings()).single()
        assertEquals(SettingsChange.MatchFrameRate(FrameRateMatch.ALWAYS), advice.change)
        assertEquals("Set Match frame rate to Always", advice.changeLabel)
        assertEquals(FrameRateMatch.ALWAYS, advice.change!!.apply(PlaybackSettings()).frameRateMatch)
        // Already Always: said, nothing to change. Smooth: nothing. Never a sound format.
        assertNull(TvCheck.advice(judder, caps(), PlaybackSettings(frameRateMatch = FrameRateMatch.ALWAYS)).single().change)
        assertTrue(TvCheck.advice(mapOf("c" to judder.values.first().copy(answer = Answer.YES)), caps(), PlaybackSettings()).isEmpty())
    }

    @Test fun theSummarySaysWhatThePhoneSaw() {
        val settings = PlaybackSettings(deviceCheck = DeviceCheck(1, "Box", seen = mapOf(
            "hdr10" to SeenClip(Answer.YES, "HDR10", "HDR10 · 4K", 1, phone = Words.plain("One grey measured 3.1 times the other: HDR")),
            PhoneWatch.CADENCE_CLIP to SeenClip(Answer.NO, TvCheck.CADENCE, "Film motion · 23.976", 1, phone = Words.plain("Pictures held 33 and 50 ms in turn: 3:2 judder")),
        )))
        val summary = DeviceSummary.build("TV", "Box", "1.0", 1, caps(), settings, null, emptyList())
        assertEquals("Yes · phone: One grey measured 3.1 times the other: HDR", summary.seen.first { it.label.english() == "HDR10 · 4K" }.value)
        val problems = HouseholdDevice("u", "joe", "d", "TV", 1, summary).problems
        assertTrue(problems.contains("Film motion · 23.976: judders (the display did not match the film's frame rate)"), problems.toString())
    }

    @Test fun watchMessagesRoundTrip() {
        val look = RemoteSync.look("run-9", dtsClip, WatchKind.SOUND, 20_000)
        val back = RemoteSync.decode(RemoteSync.encode(look))
        assertEquals(look, back)
        assertEquals(dtsClip.copy(lookFor = ""), back!!.checkClip())
        val seen = PhoneSeen(steps.id, WatchKind.BLACK_STEPS, blackSteps = listOf(10f, 20f), belowBlack = false, noise = 0.4f)
        val message = RemoteSync.decode(RemoteSync.encode(RemoteSync.seen("run-9", seen)))!!
        assertEquals(RemoteSync.Kind.SEEN, message.kind)
        assertEquals(seen, message.phoneSeen)
        for (kind in listOf(RemoteSync.Kind.WATCH, RemoteSync.Kind.UNWATCH)) {
            val m = RemoteSync(kind, "run-9", deviceId = "phone-1", deviceLabel = Words.plain("Pixel 8"), error = "Stopped on the phone".takeIf { kind == RemoteSync.Kind.UNWATCH })
            assertEquals(m, RemoteSync.decode(RemoteSync.encode(m)))
        }
        // Where each goes: asks to the TV, answers to the phone, leaving either way.
        assertEquals(true, RemoteSync.forTv(RemoteSync.Kind.WATCH))
        assertEquals(true, RemoteSync.forTv(RemoteSync.Kind.SEEN))
        assertEquals(false, RemoteSync.forTv(RemoteSync.Kind.LOOK))
        assertNull(RemoteSync.forTv(RemoteSync.Kind.UNWATCH))
        assertEquals(true, RemoteSync.forTv(RemoteSync.Kind.PLAY))
        // A sighting that can't be read is none at all.
        assertNull(RemoteSync(RemoteSync.Kind.SEEN, "r", seen = "{").phoneSeen)
        assertFalse(dev.nitrate.core.remote.RemotePrompt.isOurs("Nitrate.Other"))
        assertTrue(dev.nitrate.core.remote.RemotePrompt.isOurs(RemoteSync.HEADER))
    }
}
