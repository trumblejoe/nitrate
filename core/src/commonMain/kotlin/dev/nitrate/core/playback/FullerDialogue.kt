package dev.nitrate.core.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/**
 * Fuller dialogue: gives quiet, thin conversations their level and body back, and leaves everything
 * else as the mix has it. Measured on The Dark Knight Rises, a film whose conversations people find
 * lacking: the dialogue sat 8 dB under the film and swung 13 dB between conversations, and some
 * voices carried 5 dB less low body than the film's own usual, while the score held the scene's low
 * end. Turning the score down (Clearer dialogue) only thins such a scene further, so this works on
 * the voice alone:
 *
 * - Level: while someone is speaking, the voice is raised toward the title's own dialogue level
 *   ([MixNorms.dialogueDb]), never lowered, at most [MAX_LIFT_DB], held between words and let go
 *   slowly after the conversation ends, with a peak guard so the lift never clips.
 * - Body: the voice's 100–250 Hz against its 500 Hz–2 kHz is measured while it speaks, and only what
 *   is missing against the title's usual ([MixNorms.bodyDb]), or against [FULL_BODY_DB] where the
 *   title's voices run thin throughout, is added by a peaking filter at [BODY_HZ] (at most
 *   [MAX_BODY_DB]); a voice that already has weight is left alone.
 *
 * The voice is the centre channel of surround (5.1, 7.1), the part both sides share in stereo (the
 * sides' difference is left untouched) and the whole of mono. The title's norms come from the
 * Companion's mix measurement ([MixReport.norms]); without one they're learned while playing
 * ([learned]), starting from [MixNorms.DEFAULT]. Works on one frame of samples at a time (-1..1,
 * interleaved channel order, Android's: the centre third), in place.
 */
class FullerDialogue(sampleRate: Int, private val channels: Int, norms: MixNorms? = null) {
    private val rate = sampleRate.coerceAtLeast(8_000).toDouble()
    private var given = norms
    private var dialogueTarget = norms?.dialogueDb ?: MixNorms.DEFAULT.dialogueDb
    private var bodyTarget = norms?.bodyDb ?: MixNorms.DEFAULT.bodyDb

    // Measuring the voice (on the input, before anything here changes it).
    private val speechBand = Biquad.bandPass(rate, SPEECH_HZ, 0.7)
    private val lowBand = Biquad.bandPass(rate, 160.0, 1.1)
    private val midBand = Biquad.bandPass(rate, 1_000.0, 0.7)
    private val bodyFilter = Biquad()

    private val blockFrames = (rate * BLOCK_S).toInt()
    private var frames = 0
    private var sumAll = 0.0
    private var sumSpeech = 0.0
    private var sumLow = 0.0
    private var sumMid = 0.0
    private var peak = 0f

    /** The voice's level over the last few seconds of speech, dB full scale (RMS). */
    private var voiceDb = Double.NaN
    private var bodyDb = Double.NaN
    private var holdBlocks = 0

    // What's applied, eased toward what's wanted every block.
    private var liftWanted = 1.0
    private var lift = 1.0
    private var liftStep = 0.0
    private var bodyGainDb = 0.0
    private var peakEnvelope = 0f

    /** Whether the last block was speech, for tests and Info. */
    var speaking = false
        private set

    /** The lift on the voice now, in dB (0: none). */
    val liftDb: Double get() = 20 * log10(lift)

    /** The body added to the voice now, in dB. */
    val bodyAddedDb: Double get() = bodyGainDb

    /** The norms in use: the title's measured ones, else what's been learned so far. */
    val learned: MixNorms get() = MixNorms(dialogueTarget, bodyTarget)

    /** The title's measured norms arrived (the Companion's [MixReport]): aim for them from now on. */
    fun useNorms(norms: MixNorms) {
        given = norms
        dialogueTarget = norms.dialogueDb
        bodyTarget = norms.bodyDb
    }

    init {
        bodyFilter.setPeaking(rate, BODY_HZ, BODY_Q, 0.0)
    }

    fun process(frame: FloatArray) {
        val voice = when {
            channels >= 6 -> frame[CENTER]
            channels == 2 -> (frame[0] + frame[1]) / 2
            channels == 1 -> frame[0]
            else -> return
        }
        measure(voice)

        val shaped = bodyFilter.run(voice.toDouble()).toFloat()
        lift += liftStep
        val out = (shaped * lift).toFloat()
        when {
            channels >= 6 -> frame[CENTER] = out.coerceIn(-LIMIT, LIMIT)
            channels == 2 -> {
                val side = (frame[0] - frame[1]) / 2
                frame[0] = (out + side).coerceIn(-LIMIT, LIMIT)
                frame[1] = (out - side).coerceIn(-LIMIT, LIMIT)
            }
            else -> frame[0] = out.coerceIn(-LIMIT, LIMIT)
        }
    }

    private fun measure(voice: Float) {
        val v = voice.toDouble()
        val s = speechBand.run(v)
        val lo = lowBand.run(v)
        val mid = midBand.run(v)
        sumAll += v * v
        sumSpeech += s * s
        sumLow += lo * lo
        sumMid += mid * mid
        val a = kotlin.math.abs(voice)
        if (a > peak) peak = a
        if (++frames >= blockFrames) endBlock()
    }

    private fun endBlock() {
        val n = frames.toDouble()
        val allDb = db(sumAll / n)
        val speechShare = if (sumAll > 0) sumSpeech / sumAll else 0.0
        // Speech: a voice above the floor with most of its energy in the speech band (music in the
        // centre is wider, effects lower); held between words.
        val voiced = allDb > FLOOR_DB && speechShare > SPEECH_SHARE
        if (voiced) holdBlocks = HOLD_BLOCKS else if (holdBlocks > 0) holdBlocks--
        speaking = holdBlocks > 0

        if (voiced) {
            voiceDb = if (voiceDb.isNaN()) allDb else voiceDb + (allDb - voiceDb) * VOICE_EASE
            val bodyNow = db(sumLow / n) - db(sumMid / n)
            bodyDb = if (bodyDb.isNaN()) bodyNow else bodyDb + (bodyNow - bodyDb) * BODY_EASE
            if (given == null) {
                dialogueTarget += (allDb - dialogueTarget) * LEARN_EASE
                bodyTarget += (bodyNow - bodyTarget) * LEARN_EASE
            }
        }

        // The lift wanted: up to the title's dialogue level while speaking, none otherwise; never
        // so much that the voice's peaks would clip.
        peakEnvelope = if (peak > peakEnvelope) peak else peakEnvelope * PEAK_RELEASE
        val wantDb = if (speaking && !voiceDb.isNaN()) (dialogueTarget - voiceDb).coerceIn(0.0, MAX_LIFT_DB) else 0.0
        val roomDb = if (peakEnvelope > 0f) 20 * log10((PEAK_CEILING / peakEnvelope).toDouble()) else MAX_LIFT_DB
        liftWanted = 10.0.pow(wantDb.coerceAtMost(roomDb.coerceAtLeast(0.0)) / 20)
        // Rising slowly (no pumping on a word), falling faster when the peaks need it, and slowly
        // after the conversation ends.
        val next = when {
            liftWanted > lift -> lift + (liftWanted - lift) * RISE
            roomDb < 20 * log10(lift) -> liftWanted
            else -> lift + (liftWanted - lift) * FALL
        }
        liftStep = (next - lift) / blockFrames

        val bodyWant = if (speaking && !bodyDb.isNaN()) (bodyTarget.coerceAtLeast(FULL_BODY_DB) - bodyDb).coerceIn(0.0, MAX_BODY_DB) else bodyGainDb * BODY_LET_GO
        bodyGainDb += (bodyWant - bodyGainDb) * BODY_RISE
        bodyFilter.setPeaking(rate, BODY_HZ, BODY_Q, bodyGainDb)

        frames = 0
        sumAll = 0.0; sumSpeech = 0.0; sumLow = 0.0; sumMid = 0.0
        peak = 0f
    }

    fun reset() {
        speechBand.clear(); lowBand.clear(); midBand.clear(); bodyFilter.clear()
        frames = 0
        sumAll = 0.0; sumSpeech = 0.0; sumLow = 0.0; sumMid = 0.0
        peak = 0f
        holdBlocks = 0
        liftStep = 0.0
    }

    private fun db(meanSquare: Double) = if (meanSquare <= 1e-12) -120.0 else 10 * log10(meanSquare)

    companion object {
        const val CENTER = 2
        const val SPEECH_HZ = 1_000.0
        const val BODY_HZ = 160.0
        const val BODY_Q = 0.8
        const val BLOCK_S = 0.1
        const val MAX_LIFT_DB = 8.0
        const val MAX_BODY_DB = 6.0
        const val FLOOR_DB = -55.0
        const val SPEECH_SHARE = 0.25
        const val HOLD_BLOCKS = 15
        const val VOICE_EASE = 0.05
        const val BODY_EASE = 0.03
        const val LEARN_EASE = 0.002
        const val RISE = 0.08
        const val FALL = 0.03
        const val BODY_RISE = 0.05
        const val BODY_LET_GO = 0.98
        const val PEAK_RELEASE = 0.97f
        const val PEAK_CEILING = 0.9f
        const val LIMIT = 0.98f

        /**
         * A voice with weight (dB, as the body is measured): a title whose usual is thinner is still
         * filled to here. Measured on a mix known for thin conversations, its usual was -3.2 dB, its
         * thinnest conversation -5 and its fullest +3.7.
         */
        const val FULL_BODY_DB = 0.0
    }
}

/** A title's own dialogue level (dB full scale, RMS of the voice while speaking) and voice body (dB). */
data class MixNorms(val dialogueDb: Double, val bodyDb: Double) {
    companion object {
        /** Before anything is known: dialogue mixed for a film's usual level, a voice with its usual body. */
        val DEFAULT = MixNorms(dialogueDb = -24.0, bodyDb = 0.0)
    }
}

/** A second-order filter (RBJ cookbook), run one sample at a time. */
internal class Biquad {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    fun run(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x
        y2 = y1; y1 = y
        return y
    }

    fun clear() {
        x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
    }

    fun setPeaking(rate: Double, hz: Double, q: Double, gainDb: Double) {
        val a = 10.0.pow(gainDb / 40)
        val w0 = 2 * PI * hz / rate
        val alpha = sin(w0) / (2 * q)
        val a0 = 1 + alpha / a
        b0 = (1 + alpha * a) / a0
        b1 = -2 * cos(w0) / a0
        b2 = (1 - alpha * a) / a0
        a1 = -2 * cos(w0) / a0
        a2 = (1 - alpha / a) / a0
    }

    companion object {
        fun bandPass(rate: Double, hz: Double, q: Double) = Biquad().apply {
            val w0 = 2 * PI * hz / rate
            val alpha = sin(w0) / (2 * q)
            val a0 = 1 + alpha
            b0 = alpha / a0
            b1 = 0.0
            b2 = -alpha / a0
            a1 = -2 * cos(w0) / a0
            a2 = (1 - alpha) / a0
        }
    }
}
