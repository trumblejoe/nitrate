package dev.nitrate.core.playback

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** One camera frame's brightness: when its exposure started (ns, the phone's clock), how long it lasted, mean luma 0–255. */
data class LightSample(val atNs: Long, val exposureNs: Long, val luma: Float)

/** The microphone's level at the beep's pitch over one short block starting [atNs] (the same clock). */
data class ToneSample(val atNs: Long, val level: Float)

/** What one clip measured: the sound's lead or lag against the picture ([soundLateMs] positive: sound later). */
data class AvMeasure(val soundLateMs: Int, val pairs: Int, val spreadMs: Int) {
    /** The Audio sync that puts them together (positive moves the sound later), to the nearest 5 ms. */
    val correctionMs: Int get() = AudioSync.clamp(-((soundLateMs / 5.0).roundToInt() * 5))
}

/**
 * The phone's audio sync check: a Nitrate TV plays a clip (the Companion's `sync_<format>` clips,
 * tools/generate-sync-clips.sh) whose white flashes and 1 kHz beeps start together every
 * [PERIOD_MS]; the phone's camera and microphone time both on the phone's one clock, so the gap
 * between each flash and its beep is how far the TV and receiver put the sound off the picture
 * (the phone a few metres away hears what the viewer hears). Measured per output (decoded here,
 * or each format sent untouched to the receiver) and saved on the TV as
 * [PlaybackSettings.outputDelays].
 */
object AvSync {
    /** Time between flashes in the clips (48 frames at 23.976). */
    const val PERIOD_MS = 2_002L

    /** How long the clips run. */
    const val CLIP_MS = 33_000L

    /** The beep's pitch. */
    const val TONE_HZ = 1_000

    /** Fewest flash-and-beep pairs for an answer (15 in a clip). */
    const val MIN_PAIRS = 6

    /** The most the middle half of the pairs may disagree by before the answer isn't trusted. */
    const val MAX_SPREAD_MS = 35

    /** A beep this far from its flash isn't its own. */
    private const val PAIR_WINDOW_MS = 700L

    /** The clips to time, in order, by the format they carry. */
    val FORMATS = listOf("pcm", "dts", "truehd", "eac3", "ac3")

    /** What goes out for a play: the codec sent untouched to the receiver, else "pcm" (decoded here). */
    fun outputKey(passedThrough: String?): String = passedThrough?.lowercase() ?: "pcm"

    /** "Decoded here" or "DTS untouched". */
    fun outputLabel(key: String): String = if (key == "pcm") "Decoded here" else "${codecLabel(key)} untouched"

    /** When each flash began: the first frame clearly brighter than the dark, eased back by how much of its exposure it lit. */
    fun flashes(light: List<LightSample>): List<Long> {
        if (light.size < 10) return emptyList()
        val sorted = light.map { it.luma }.sorted()
        val dark = sorted[sorted.size / 5]
        val bright = sorted[(sorted.size * 97) / 100]
        if (bright - dark < 12f) return emptyList()
        val threshold = dark + (bright - dark) * 0.45f
        fun lit(s: LightSample) = ((s.luma - dark) / (bright - dark)).coerceIn(0f, 1f)
        val out = mutableListOf<Long>()
        var lastOn = Long.MIN_VALUE / 2
        for (i in 1 until light.size) {
            val s = light[i]
            if (s.luma <= threshold || light[i - 1].luma > threshold) continue
            if (s.atNs - lastOn < PERIOD_MS * 1_000_000 / 2) continue
            lastOn = s.atNs
            // A frame before it already a little lit: the flash began during that one's exposure.
            val before = light[i - 1]
            val f0 = lit(before)
            out += if (f0 > 0.08f) before.atNs + (before.exposureNs * (1 - f0)).toLong()
            else s.atNs + (s.exposureNs * (1 - lit(s))).toLong()
        }
        return out
    }

    /** When each beep began: the level rising well above the quiet after a stretch of quiet. */
    fun beeps(tone: List<ToneSample>): List<Long> {
        if (tone.size < 20) return emptyList()
        val sorted = tone.map { it.level }.sorted()
        val quiet = sorted[sorted.size / 2]
        val loud = sorted[(sorted.size * 99) / 100]
        if (loud < quiet * 4f || loud <= 0f) return emptyList()
        val threshold = quiet + (loud - quiet) * 0.25f
        val out = mutableListOf<Long>()
        var lastOn = Long.MIN_VALUE / 2
        for (i in 1 until tone.size) {
            val s = tone[i]
            if (s.level <= threshold || tone[i - 1].level > threshold) continue
            if (s.atNs - lastOn < PERIOD_MS * 1_000_000 / 2) continue
            lastOn = s.atNs
            out += s.atNs
        }
        return out
    }

    /** Pairs each flash with its nearest beep and answers the middle of their gaps; null when there's no trustworthy answer. */
    fun measure(light: List<LightSample>, tone: List<ToneSample>): AvMeasure? {
        val flashes = flashes(light)
        val beeps = beeps(tone)
        val gaps = flashes.mapNotNull { f ->
            beeps.minByOrNull { kotlin.math.abs(it - f) }?.let { b -> (b - f) / 1_000_000 }?.takeIf { kotlin.math.abs(it) <= PAIR_WINDOW_MS }
        }.sorted()
        if (gaps.size < MIN_PAIRS) return null
        val median = gaps[gaps.size / 2]
        val spread = gaps[(gaps.size * 3) / 4] - gaps[gaps.size / 4]
        if (spread > MAX_SPREAD_MS) return null
        return AvMeasure(median.toInt(), gaps.size, spread.toInt())
    }

    /** Why there's no answer, in words, from what was seen and heard. */
    fun whyNot(light: List<LightSample>, tone: List<ToneSample>): String = when {
        flashes(light).size < MIN_PAIRS -> "Didn't see the flashes: point the camera at the screen"
        beeps(tone).size < MIN_PAIRS -> "Didn't hear the beeps: turn the sound up"
        else -> "The timings disagreed: hold the phone still and try again"
    }

    /**
     * [settings] with the measured corrections saved by output ([PlaybackSettings.outputDelays]);
     * a correction of 0 removes the output's entry.
     */
    fun saved(settings: PlaybackSettings, corrections: Map<String, Int>): PlaybackSettings {
        var delays = settings.outputDelays
        corrections.forEach { (k, v) -> delays = if (v == 0) delays - k else delays + (k to AudioSync.clamp(v)) }
        return settings.copy(outputDelays = delays)
    }

    /** The Audio sync for a play: the user's own plus what was measured for what goes out. */
    fun delayFor(settings: PlaybackSettings, outputKey: String?): Int =
        AudioSync.clamp(settings.audioDelayMs + (outputKey?.let { settings.outputDelays[it] } ?: 0))

    /** "DTS untouched −60 ms · Decoded here 0 ms" for Picture & sound. */
    fun summary(delays: Map<String, Int>): String = FORMATS.mapNotNull { k -> delays[k]?.let { "${outputLabel(k)} ${signed(it)}" } }
        .plus(delays.keys.filter { it !in FORMATS }.map { "${outputLabel(it)} ${signed(delays.getValue(it))}" })
        .joinToString(" · ")

    /** Where a run is: the clip's format, which of how many, and the latest light and sound levels. */
    data class Step(val format: String, val index: Int, val count: Int, val output: String? = null)

    /** One way out's result: the measure, or why there's none. */
    data class Result(val format: String, val output: String?, val measure: AvMeasure?, val why: String? = null) {
        /** The correction to save: none for a few milliseconds either way (nothing to put right). */
        val correction: Int? get() = measure?.correctionMs?.let { if (kotlin.math.abs(it) < IN_SYNC_MS) 0 else it }
    }

    /** Closer than this is in sync: no correction. */
    const val IN_SYNC_MS = 15

    /** Time for the phone's camera to open and settle before the TV starts the clip. */
    const val SETTLE_MS = 2_500L

    /** How long to wait for the TV to say it's playing. */
    const val ANSWER_MS = 20_000L

    /**
     * Times each clip in [formats] (by [FORMATS] order: decoded first): starts [record]ing, has the
     * TV [play] the clip, and waits for it to say how its sound goes out ([playing]: the output key,
     * or null when it didn't answer). An output already timed (the TV decoding a second format too)
     * is [stop]ped and skipped. A TV that doesn't answer ends the run.
     */
    suspend fun run(
        formats: List<String>,
        play: suspend (format: String) -> Unit,
        playing: suspend (format: String, timeoutMs: Long) -> String?,
        stop: suspend () -> Unit,
        record: suspend (durationMs: Long) -> Pair<List<LightSample>, List<ToneSample>>?,
        step: (Step) -> Unit = {},
    ): List<Result> = coroutineScope {
        val ordered = formats.sortedBy { FORMATS.indexOf(it).let { i -> if (i < 0) FORMATS.size else i } }
        val results = mutableListOf<Result>()
        for ((i, format) in ordered.withIndex()) {
            step(Step(format, i, ordered.size))
            val recording = async { record(CLIP_MS + SETTLE_MS + 3_000) }
            delay(SETTLE_MS)
            play(format)
            val output = playing(format, ANSWER_MS)
            if (output == null) {
                recording.cancel()
                stop()
                results += Result(format, null, null, "The TV didn't answer: is Nitrate open on it?")
                break
            }
            step(Step(format, i, ordered.size, output))
            if (results.any { it.output == output && it.measure != null }) {
                recording.cancel()
                stop()
                continue
            }
            val heard = recording.await()
            results += if (heard == null) Result(format, output, null, "The camera or microphone couldn't be used")
            else measure(heard.first, heard.second)?.let { Result(format, output, it) } ?: Result(format, output, null, whyNot(heard.first, heard.second))
        }
        results
    }

    fun signed(ms: Int): String = if (ms == 0) "0 ms" else "${if (ms > 0) "+" else "−"}${kotlin.math.abs(ms)} ms"
}
