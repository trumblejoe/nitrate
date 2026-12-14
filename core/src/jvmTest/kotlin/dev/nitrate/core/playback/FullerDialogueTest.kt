package dev.nitrate.core.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FullerDialogueTest {
    private val rate = 48_000

    /** A voice: a 120 Hz fundamental with harmonics shaped like speech, in syllables 4 times a second. */
    private fun voice(t: Double, thin: Boolean = false): Double {
        var s = 0.0
        for (h in 1..25) {
            val f = 120.0 * h
            if (thin && f < 450) continue
            val formant = 1.0 / (1 + ((f - 900) / 700).let { it * it })
            // A full voice has its chest: its lowest harmonics as strong as its middle.
            val chest = if (!thin && f < 300) 6.0 else 1.0
            s += formant * chest * sin(2 * PI * f * t + h)
        }
        val syllable = 0.55 + 0.45 * sin(2 * PI * 4 * t)
        return s * syllable / 4
    }

    private fun score(t: Double) = 0.3 * sin(2 * PI * 55 * t) + 0.2 * sin(2 * PI * 82 * t)

    private class Run(val outCentre: DoubleArray, val inCentre: DoubleArray, val outFront: DoubleArray, val inFront: DoubleArray, val maxAbs: Float)

    private fun run51(seconds: Double, voiceGain: Double, thin: Boolean = false, norms: MixNorms? = MixNorms(-24.0, 0.0), centre: ((Double) -> Double)? = null): Pair<FullerDialogue, Run> {
        val f = FullerDialogue(rate, 6, norms)
        val n = (seconds * rate).toInt()
        val tail = rate * 3
        val outC = DoubleArray(tail); val inC = DoubleArray(tail); val outL = DoubleArray(tail); val inL = DoubleArray(tail)
        var maxAbs = 0f
        val frame = FloatArray(6)
        for (i in 0 until n) {
            val t = i.toDouble() / rate
            val c = centre?.invoke(t) ?: (voice(t, thin) * voiceGain)
            val l = score(t) * 0.1
            frame[0] = l.toFloat(); frame[1] = l.toFloat(); frame[2] = c.toFloat(); frame[3] = 0f; frame[4] = 0f; frame[5] = 0f
            val before = frame.copyOf()
            f.process(frame)
            maxAbs = maxOf(maxAbs, frame.maxOf { abs(it) })
            val k = i - (n - tail)
            if (k >= 0) { outC[k] = frame[2].toDouble(); inC[k] = before[2].toDouble(); outL[k] = frame[0].toDouble(); inL[k] = before[0].toDouble() }
        }
        return f to Run(outC, inC, outL, inL, maxAbs)
    }

    private fun db(x: DoubleArray): Double = 10 * log10(x.sumOf { it * it } / x.size)

    @Test
    fun aQuietVoiceIsRaisedTowardTheTitlesDialogueLevel() {
        val (f, r) = run51(30.0, voiceGain = 0.03)
        val lift = db(r.outCentre) - db(r.inCentre)
        assertTrue(f.speaking)
        assertTrue(f.liftDb in 5.0..FullerDialogue.MAX_LIFT_DB + 0.01, "lift ${f.liftDb}")
        // With the body it adds, the voice comes out louder still, but by no more than both together.
        assertTrue(lift in 5.0..FullerDialogue.MAX_LIFT_DB + FullerDialogue.MAX_BODY_DB, "louder by $lift")
    }

    @Test
    fun theOtherChannelsAreLeftAsMixed() {
        val (_, r) = run51(20.0, voiceGain = 0.03)
        for (i in r.outFront.indices) assertEquals(r.inFront[i], r.outFront[i], 1e-7)
    }

    @Test
    fun aVoiceAlreadyAtTheTitlesLevelIsNeverLowered() {
        val (_, r) = run51(30.0, voiceGain = 0.4)
        val change = db(r.outCentre) - db(r.inCentre)
        assertTrue(change > -0.5 && change < 1.0, "change $change")
    }

    @Test
    fun aThinVoiceGetsBodyAndAFullOneDoesNot() {
        val (thin, _) = run51(30.0, voiceGain = 0.3, thin = true, norms = MixNorms(-60.0, 0.0))
        val (full, _) = run51(30.0, voiceGain = 0.3, thin = false, norms = MixNorms(-60.0, -12.0))
        assertTrue(thin.bodyAddedDb > 3.0, "thin ${thin.bodyAddedDb}")
        assertTrue(full.bodyAddedDb < 0.5, "full ${full.bodyAddedDb}")
    }

    @Test
    fun aTitleThinThroughoutIsStillFilled() {
        // The title's usual is as thin as this voice: aiming only for it would add nothing.
        val (f, _) = run51(30.0, voiceGain = 0.3, thin = true, norms = MixNorms(-60.0, -12.0))
        assertTrue(f.bodyAddedDb > 3.0, "added ${f.bodyAddedDb}")
    }

    @Test
    fun noiseInTheCentreIsNotSpeech() {
        val random = Random(4)
        val (f, r) = run51(20.0, voiceGain = 0.0, centre = { (random.nextDouble() - 0.5) * 0.02 })
        assertTrue(!f.speaking)
        assertTrue(abs(db(r.outCentre) - db(r.inCentre)) < 0.5)
    }

    @Test
    fun neverClips() {
        val (_, r) = run51(30.0, voiceGain = 0.95, thin = true, norms = MixNorms(0.0, 6.0))
        assertTrue(r.maxAbs <= FullerDialogue.LIMIT)
    }

    @Test
    fun stereoKeepsTheSidesDifference() {
        val f = FullerDialogue(rate, 2, MixNorms(-24.0, 0.0))
        val frame = FloatArray(2)
        var worst = 0.0
        for (i in 0 until rate * 15) {
            val t = i.toDouble() / rate
            val v = voice(t) * 0.03
            val wide = 0.05 * sin(2 * PI * 300 * t)
            frame[0] = (v + wide).toFloat(); frame[1] = (v - wide).toFloat()
            val side = (frame[0] - frame[1]) / 2
            f.process(frame)
            worst = maxOf(worst, abs((frame[0] - frame[1]) / 2 - side).toDouble())
        }
        assertTrue(worst < 1e-6, "side changed by $worst")
        assertTrue(f.liftDb > 3.0, "lift ${f.liftDb}")
    }

    @Test
    fun withoutTheCompanionTheTitlesNormsAreLearned() {
        val (f, _) = run51(60.0, voiceGain = 0.3, norms = null)
        assertTrue(f.learned.dialogueDb > MixNorms.DEFAULT.dialogueDb, "learned ${f.learned}")
    }
}
