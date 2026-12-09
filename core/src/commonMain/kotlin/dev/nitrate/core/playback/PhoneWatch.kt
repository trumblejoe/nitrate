package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.code
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What the phone watches or listens to for one TV check clip ([PhoneWatch]), and where to hold it
 * ([pointAt], the words the phone shows: at the TV, or in the room near the speakers).
 */
@Serializable
enum class WatchKind(
    /** Where to hold the phone, in the phone page's words. */
    val pointAt: Words,
    /** The microphone listens for the clip's tones ([PhoneWatch.SOUND_TONES_HZ]). */
    val listens: Boolean = false,
    /** The camera at its highest frame rate ([PhoneWatch.MIN_CADENCE_FPS] or more to tell). */
    val fastCamera: Boolean = false,
) {
    /** A sound clip: whether there was sound at all (the microphone only; the camera stays off). */
    SOUND(words("pwatch_point_speakers"), listens = true),

    /** The HDR highlights clips: two greys in turn, the camera's exposure held. */
    HDR_PEAKS(words("pwatch_point_tv")),

    /** The black steps clip: near-black levels in turn, after a white second that shows where the TV is. */
    BLACK_STEPS(words("pwatch_point_tv")),

    /** The film motion clip: how long each picture stays on screen. */
    CADENCE(words("pwatch_point_tv"), fastCamera = true),
}

/**
 * One camera picture as a coarse brightness grid, from the phone's camera meter: when it was taken
 * (ns, the phone's clock), [cols] × [rows] cells, each the mean luma (0–255) of its part of the
 * picture, row by row. 32 × 18 is plenty (16 × 9 for the fast camera's many pictures).
 */
@Serializable
data class LightFrame(val atNs: Long, val cols: Int, val rows: Int, val cells: List<Int>)

/**
 * What the phone measured for one clip (sent to the TV in [dev.nitrate.core.remote.RemoteSync.Kind.SEEN];
 * the pictures and sound never leave the phone): the numbers [PhoneWatch.answer] judges by, and
 * [note], why it couldn't tell, in words.
 */
@Serializable
data class PhoneSeen(
    val clipId: String,
    val kind: WatchKind,
    /** SOUND: the clip's tones heard (true), silence (false), or not sure (null: noise, too short). */
    val heard: Boolean? = null,
    /** HDR_PEAKS: the brighter grey's camera brightness over the other's. */
    val peakRatio: Float? = null,
    /** HDR_PEAKS: the camera ran out of brightness on the brighter grey (then the ratio says nothing). */
    val saturated: Boolean = false,
    /** BLACK_STEPS: the camera's brightness at each of [PhoneWatch.BLACK_LEVELS], in order. */
    val blackSteps: List<Float>? = null,
    /** BLACK_STEPS: below black (8) showed darker than black (16). */
    val belowBlack: Boolean? = null,
    /** BLACK_STEPS: how much the camera's brightness varied from one picture to the next on a still step. */
    val noise: Float? = null,
    /** CADENCE: the times between one TV picture and the next, ms. */
    val cadenceMs: List<Float>? = null,
    /** CADENCE: the camera's pictures a second. */
    val cameraFps: Float? = null,
    /** SOUND: per tone (Hz), its loud and quiet levels ([PhoneWatch.toneLevels]), for tuning what counts as heard. */
    val toneLevels: Map<Int, List<Float>>? = null,
    val note: Words? = null,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun encode(s: PhoneSeen) = json.encodeToString(serializer(), s)
        fun decode(text: String): PhoneSeen? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}

/** The phone's confident answer to a TV check question, and why, in words (kept as [SeenClip.phone]). */
data class PhoneAnswer(val answer: Answer, val words: Words)

/**
 * The phone watches the TV & receiver check: its camera and microphone answer the questions the
 * check otherwise asks the person, and when it isn't sure it says nothing and the TV asks as usual.
 * Everything here is pure: the phone measures ([LightFrame]s, [ToneSample]s), analyses with [see] and sends the [PhoneSeen]; the TV judges it with [answer].
 *
 * Stage by stage, for the phone (the TV side is `TvCheckScreen`):
 * 1. Send [dev.nitrate.core.remote.RemoteSync.Kind.WATCH] to the TV (again every [REPEAT_MS] while watching).
 * 2. On each LOOK ([dev.nitrate.core.remote.RemoteSync.checkClip], its [WatchKind]): say where to hold
 *    the phone ([WatchKind.pointAt]); measure for its duration: tones at [SOUND_TONES_HZ] over [TONE_BLOCK_MS]
 *    blocks ([AvSync.toneSample], [listen]) for SOUND (no camera), brightness grids with the exposure
 *    held after a settle for the pictures (the fastest camera for CADENCE).
 * 3. [see] → [PhoneSeen] → SEEN ([dev.nitrate.core.remote.RemoteSync.seen]); show [say] meanwhile.
 * 4. UNWATCH when the person stops; the TV sends UNWATCH when it's done.
 */
object PhoneWatch {
    // ---- Messages ----

    /** The phone sends WATCH again this often while it watches (the TV forgets it after [FORGET_MS]). */
    const val REPEAT_MS = 10_000L

    /** The TV forgets a phone not heard from for this long, and asks the person again. */
    const val FORGET_MS = 30_000L

    /** Why the TV ends a phone's watching when it hasn't heard from it for [FORGET_MS] (told in UNWATCH, in case it's still there). */
    const val WENT_QUIET = "went_quiet"

    /** UNWATCH's reasons beside [WENT_QUIET] and [dev.nitrate.core.setup.PhoneCheck]'s: codes, so each device words them in its own language ([reason]). */
    const val STOPPED_ON_TV = "stopped_on_tv"
    const val STOPPED_ON_PHONE = "stopped_on_phone"
    const val NEEDS_COMPANION = "needs_companion"

    /** An UNWATCH reason ([dev.nitrate.core.remote.RemoteSync.error]) in words; a code this build doesn't know reads as it is. */
    fun reason(code: String): Words = when (code) {
        WENT_QUIET -> words("pwatch_went_quiet")
        STOPPED_ON_TV -> words("pwatch_stopped_on_tv")
        STOPPED_ON_PHONE -> words("pwatch_stopped_on_phone")
        NEEDS_COMPANION -> words("pwatch_needs_companion")
        dev.nitrate.core.setup.PhoneCheck.NOTHING_NEW -> words("pwatch_nothing_new")
        dev.nitrate.core.setup.PhoneCheck.NOTHING_HERE -> words("pwatch_nothing_here")
        else -> Words.plain(code)
    }

    /** How long the TV waits for the phone's SEEN after a clip ends before asking the person. */
    const val SEEN_WAIT_MS = 8_000L

    // ---- Clips ----

    const val PEAKS_HDR10 = "look_peaks_hdr10"
    const val PEAKS_HLG = "look_peaks_hlg"
    const val BLACK_STEPS_CLIP = "look_black_steps"
    const val CADENCE_CLIP = "look_cadence"

    /** Clips only a phone can answer: the TV check plays them only while a phone watches, and never asks a person about them. */
    val PHONE_ONLY = setOf(PEAKS_HDR10, PEAKS_HLG, BLACK_STEPS_CLIP, CADENCE_CLIP)

    /** The TV check question each phone-only clip answers (by clip id): film motion is its own. */
    private val ANSWERS = mapOf(PEAKS_HDR10 to "hdr10", PEAKS_HLG to "hlg", BLACK_STEPS_CLIP to "look_blacklevel", CADENCE_CLIP to CADENCE_CLIP)

    /** The question (clip id) the phone-only clip [clipId] answers, or null for any other clip. */
    fun answers(clipId: String): String? = ANSWERS[clipId]

    fun isPhoneOnly(clip: CheckClip): Boolean = clip.id in PHONE_ONLY

    /** A phone-only clip that is its own question (film motion), not standing in for another's. */
    fun isOwnQuestion(clip: CheckClip): Boolean = answers(clip.id) == clip.id

    /** The phone-only clip that answers [question] in its place ("hdr10" → [PEAKS_HDR10]), if the server has it. */
    fun standIn(question: CheckClip, catalog: List<CheckClip>): CheckClip? =
        catalog.firstOrNull { it.id != question.id && answers(it.id) == question.id }

    /** The question [clip] answers: its own for every clip but a stand-in. */
    fun questionOf(clip: CheckClip, catalog: List<CheckClip>): CheckClip =
        answers(clip.id)?.let { q -> catalog.firstOrNull { it.id == q } } ?: clip

    /** What the phone measures while [clip] plays; null: nothing it can answer (decoding, other looks, the badge pictures themselves). */
    fun watchKind(clip: CheckClip): WatchKind? = when {
        clip.format.startsWith(TvCheck.PEAKS_PREFIX) -> WatchKind.HDR_PEAKS
        clip.format == TvCheck.BLACK_STEPS -> WatchKind.BLACK_STEPS
        clip.format == TvCheck.CADENCE -> WatchKind.CADENCE
        clip.kind.equals("Sound", ignoreCase = true) -> WatchKind.SOUND
        else -> null
    }

    /**
     * The check's run while a phone watches: each question played by the clip that answers it best
     * (its phone-only stand-in where the server has one), film motion last. [questions]: what the
     * check would run without the phone (no phone-only clips); [catalog]: every clip, phone-only too;
     * [answered]: for "New ones only", the questions answered already (by id), whose phone-only
     * questions (film motion) are then left out too.
     */
    fun withPhone(questions: List<CheckClip>, catalog: List<CheckClip>, answered: Set<String>? = null): List<CheckClip> {
        val run = questions.filterNot(::isPhoneOnly).map { standIn(it, catalog) ?: it }
        return (run + catalog.filter { isPhoneOnly(it) && isOwnQuestion(it) && (answered == null || it.id !in answered) }).distinctBy { it.id }
    }

    /** [run] once the phone has gone: stand-ins back to their own questions, film motion left out. */
    fun withoutPhone(run: List<CheckClip>, catalog: List<CheckClip>): List<CheckClip> =
        run.mapNotNull { c -> if (!isPhoneOnly(c)) c else if (isOwnQuestion(c)) null else questionOf(c, catalog).takeIf { it.id != c.id } }
            .distinctBy { it.id }

    // ---- Sound: whether anything came out ----

    /** The badge sound clips' tone for each speaker in turn (tools/generate-badge-clips.sh), and the subwoofer's. */
    const val TONE_HZ = 440
    const val SUB_TONE_HZ = 60
    val SOUND_TONES_HZ = listOf(TONE_HZ, SUB_TONE_HZ)

    /** Tone blocks for the sound clips: long enough for a few of the subwoofer's 60 Hz periods. */
    const val TONE_BLOCK_MS = 50

    /** The least listening that says anything (the clips name a speaker every 1.5 s). */
    const val MIN_LISTEN_MS = 6_000L

    /** A tone's level (Goertzel, [AvSync.toneSample]) below this is the room, however it varies. */
    const val TONE_FLOOR = 0.0002f

    /** Whether the microphone heard sound, and if not sure, why ([Hearing.note]). */
    data class Hearing(val heard: Boolean?, val note: Words? = null)

    /**
     * Whether the clip's tones were heard ([tones]: the tone levels by frequency, [SOUND_TONES_HZ]):
     * any of its tones coming and going well above the room is sound (true); a microphone that heard
     * only the room, nothing rising above it, is silence (false: the receiver played nothing); sound
     * without the tones (noise, people talking) or too little listening is not sure (null).
     */
    fun heard(tones: Map<Int, List<ToneSample>>): Hearing {
        val lists = tones.values.filter { it.isNotEmpty() }
        val longest = lists.maxByOrNull { it.size } ?: return Hearing(null, words("pwatch_heard_nothing_at_all"))
        val spanMs = (longest.last().atNs - longest.first().atNs) / 1_000_000
        if (longest.size < 20 || spanMs < MIN_LISTEN_MS) return Hearing(null, words("pwatch_too_brief"))
        if (lists.any(::hearsTone)) return Hearing(true)
        // Digital silence (zeros) is a microphone not working, not a quiet room.
        if (longest.count { it.loudness > 1e-6f } < longest.size * 0.8) return Hearing(null, words("pwatch_no_sound"))
        return if (!AvSync.heardSound(longest)) Hearing(false) else Hearing(null, words("pwatch_not_tones"))
    }

    /** Each tone's loud and quiet levels (90th and 20th of every hundred samples), as [hearsTone] compares them. */
    fun toneLevels(tones: Map<Int, List<ToneSample>>): Map<Int, List<Float>>? =
        tones.filterValues { it.size >= 20 }.mapValues { (_, t) ->
            val sorted = t.map { it.level }.sorted()
            listOf(sorted[(sorted.size * 9) / 10], sorted[sorted.size / 5])
        }.ifEmpty { null }

    /**
     * Every clip's measurements in plain text (numbers only: no pictures or sound), to copy from the
     * phone's summary so the thresholds can be tuned against real TVs, receivers and phones.
     */
    fun measurementsText(phone: String, tv: String?, seen: List<Pair<String, PhoneSeen>>, syncLines: List<String> = emptyList()): String = buildString {
        appendLine("Nitrate phone check measurements")
        appendLine("Phone: $phone" + (tv?.let { " · TV: $it" } ?: ""))
        appendLine("Thresholds: HDR ${HDR_RATIO}x / SDR ${SDR_RATIO}x · tone ${TONE_FLOOR} and 4x the room")
        for ((title, s) in seen) {
            val parts = listOfNotNull(
                s.heard?.let { "heard=$it" },
                s.toneLevels?.entries?.joinToString(" ") { (hz, l) -> "${hz}Hz loud=${fmt(l[0])} quiet=${fmt(l[1])}" },
                s.peakRatio?.let { "peakRatio=${fmt(it)}" },
                "saturated".takeIf { s.saturated },
                s.blackSteps?.let { steps -> "blackSteps=" + steps.joinToString(",") { fmt(it) } },
                s.belowBlack?.let { "belowBlack=$it" },
                s.noise?.let { "noise=${fmt(it)}" },
                s.cameraFps?.let { "cameraFps=${fmt(it)}" },
                s.cadenceMs?.let { ms -> "cadenceMs=" + ms.take(40).joinToString(",") { fmt(it) } },
                s.note?.let { "note=${it.code()}" },
            )
            appendLine("${s.clipId} ($title, ${s.kind.name.lowercase()}): " + parts.joinToString(" · ").ifEmpty { "nothing measured" })
        }
        if (syncLines.isNotEmpty()) {
            appendLine("Audio sync:")
            syncLines.forEach { appendLine(it) }
        }
    }.trimEnd()

    /** Three significant figures, so a quiet room's tiny levels don't read as 0. */
    private fun fmt(f: Float): String {
        if (f == 0f || !f.isFinite()) return f.toString()
        val scale = 10.0.pow(2 - kotlin.math.floor(kotlin.math.log10(abs(f.toDouble()))))
        return ((f * scale).roundToLong() / scale).toString()
    }

    /** A tone coming and going well above the room (at least twice: the clips name a speaker at a time). */
    fun hearsTone(tone: List<ToneSample>): Boolean {
        if (tone.size < 20) return false
        val sorted = tone.map { it.level }.sorted()
        val quiet = sorted[sorted.size / 5]
        val loud = sorted[(sorted.size * 9) / 10]
        if (loud < TONE_FLOOR || loud < quiet * 4f) return false
        val threshold = quiet + (loud - quiet) / 2
        var runs = 0
        var on = false
        for (t in tone) {
            val now = t.level > threshold
            if (now && !on) runs++
            on = now
        }
        return runs >= 2
    }

    /** Tone levels at [hz] over [blockMs] blocks of [pcm] (−1..1, mono, [rate] a second, the first sample at [startNs]). */
    fun listen(pcm: FloatArray, rate: Int, startNs: Long, hz: Int, blockMs: Int = TONE_BLOCK_MS): List<ToneSample> {
        val block = (rate.toLong() * blockMs / 1000).toInt().coerceAtLeast(1)
        return (0..pcm.size - block step block).map { i ->
            AvSync.toneSample(startNs + i * 1_000_000_000L / rate, block, rate.toDouble(), hz.toDouble()) { k -> pcm[i + k].toDouble() }
        }
    }

    // ---- HDR highlights: two greys in turn ----

    /** The peaks clips: the peak grey for the first [PEAKS_SETTLE_MS] (the camera settles), then reference and peak in turn, [PEAKS_STEP_MS] each. */
    const val PEAKS_SETTLE_MS = 3_000L
    const val PEAKS_STEP_MS = 1_500L
    const val PEAKS_CLIP_MS = 20_000L

    /**
     * The brighter grey over the other, in the camera's brightness (not light: about the square root
     * of it), from which the TV shows HDR (about 4.6 times the light: a 1000-nit peak over 100-nit
     * white, the TV reaching 500 nits or more) or doesn't (about twice the light or less: tone-mapped
     * or shown as SDR). Between the two, not sure.
     */
    const val HDR_RATIO = 2.0f
    const val SDR_RATIO = 1.4f

    /** The camera's brightness this high is out of range: the ratio says nothing. */
    const val SATURATED = 250

    /** Below this the camera saw too little light to compare. */
    private const val MIN_LUMA = 8f

    /** Cells swinging this much over the clip are the TV changing grey. */
    private const val MIN_SWING = 6

    /** The ratio between the two greys, whether the camera ran out of range, and why it couldn't tell. */
    data class Peaks(val ratio: Float?, val saturated: Boolean = false, val note: Words? = null)

    /**
     * The peaks clip's two greys: the TV is the cells whose brightness swings most over the clip
     * (the top fifth, those swinging at least half the most; where nothing swings, the brightest
     * fifth, which must be a lit screen); each
     * picture's brightness there (a trimmed mean, so a label or a reflection doesn't count); the
     * pictures split in two (two-means); the brighter half's middle over the other's.
     */
    fun peakRatio(frames: List<LightFrame>): Peaks {
        val f = sameGrid(frames)
        if (f.size < 20) return Peaks(null, note = TOO_FEW)
        val n = f.first().cells.size
        // A block of cells the camera ran out of range on (the TV at its peak) says nothing, whatever swings beside it.
        val clippedCells = (0 until n).count { c -> f.map { it.cells[c] }.sorted().let { v -> v[(v.size * 9) / 10] } >= SATURATED }
        if (clippedCells >= maxOf(4, n / 20)) return Peaks(null, saturated = true, note = TOO_BRIGHT)
        val swing = IntArray(n) { c -> f.map { it.cells[c] }.sorted().let { v -> v[(v.size * 9) / 10] - v[v.size / 10] } }
        val mean = FloatArray(n) { c -> f.sumOf { it.cells[c] }.toFloat() / f.size }
        val most = swing.maxOrNull() ?: 0
        // The strongest swingers of the top fifth: a TV filling little of the picture isn't watered down by the room.
        val region = if (most >= MIN_SWING) top(n) { swing[it].toFloat() }.filter { swing[it] * 2 >= most } else {
            val bright = top(n) { mean[it] }
            val tv = median(bright.map { mean[it] })
            val rest = median((0 until n).filter { it !in bright }.map { mean[it] }.ifEmpty { listOf(0f) })
            if (tv < 40f || tv < rest * 2f) return Peaks(null, note = NO_TV)
            bright
        }
        val series = f.map { p -> trimmedMean(region.map { p.cells[it].toFloat() }) }
        val high = twoMeans(series)
        val hi = median(series.filterIndexed { i, _ -> high[i] }.ifEmpty { series })
        val lo = median(series.filterIndexed { i, _ -> !high[i] }.ifEmpty { series })
        val clipped = f.filterIndexed { i, _ -> high[i] }.map { p -> region.count { p.cells[it] >= SATURATED }.toFloat() / region.size }
        val saturated = hi >= SATURATED || (clipped.isNotEmpty() && median(clipped) > 1f / 3)
        if (saturated) return Peaks(null, saturated = true, note = TOO_BRIGHT)
        if (lo < MIN_LUMA) return Peaks(null, note = words("pwatch_too_dark_greys"))
        val ratio = hi / lo
        // Two greys well apart must each hold for their 1.5 s, steady: else the exposure or the phone moved.
        if (ratio >= 1.15f) moved(f, series, high)?.let { return Peaks(null, note = it) }
        return Peaks(ratio)
    }

    /** Why runs of the same grey weren't steady (shorter than the clip's steps, or drifting within), if they weren't. */
    private fun moved(f: List<LightFrame>, series: List<Float>, high: BooleanArray): Words? {
        val runs = mutableListOf<IntRange>()
        var start = 0
        for (i in 1..series.size) if (i == series.size || high[i] != high[start]) { runs += start until i; start = i }
        val long = runs.filter { it.last > it.first }
        val ms = long.map { (f[it.last].atNs - f[it.first].atNs) / 1_000_000f }
        if (ms.isEmpty() || median(ms) < PEAKS_STEP_MS * 0.6f) return MOVED
        val drift = long.filter { it.count() >= 6 }.map { r ->
            val q = r.count() / 4
            val a = series.subList(r.first, r.first + q).average()
            val b = series.subList(r.last + 1 - q, r.last + 1).average()
            (abs(a - b) / series.subList(r.first, r.last + 1).average()).toFloat()
        }
        return if (drift.isNotEmpty() && median(drift) > 0.10f) MOVED else null
    }

    // ---- Black steps ----

    /** The black steps clip: level 30 for [BLACK_SETTLE_MS] (the camera settles on the dark), white for [BLACK_WHITE_MS] (where the TV is), then [BLACK_LEVELS], [BLACK_STEP_MS] each. */
    const val BLACK_SETTLE_MS = 3_000L
    const val BLACK_WHITE_MS = 1_000L
    const val BLACK_STEP_MS = 1_500L
    const val BLACK_CLIP_MS = 18_000L

    /** The steps, in limited-range video levels: black, four steps up, black, below black, black. */
    val BLACK_LEVELS = listOf(16, 20, 22, 25, 30, 40, 16, 8, 16)

    /** A step this much brighter than the one under it (and at least twice the noise) shows. */
    const val MIN_RISE = 1.0f

    /** Level 30 at least this bright in the camera: its exposure settled on the dark, as the clip's first seconds ask. */
    const val MIN_STEPS_LUMA = 40f

    /** The camera's brightness at each step, its picture-to-picture noise, and whether below black showed. */
    data class BlackSteps(val levels: List<Float>?, val noise: Float? = null, val belowBlack: Boolean? = null, val note: Words? = null)

    /**
     * The black steps clip: the white second finds the TV (the cells it lights) and when the steps
     * start; each step's brightness is the mean of its pictures (away from the changes) over the TV
     * (a trimmed mean); the noise, the typical spread of a still step's pictures.
     */
    fun blackSteps(frames: List<LightFrame>): BlackSteps {
        val f = sameGrid(frames)
        if (f.size < 20) return BlackSteps(null, note = TOO_FEW)
        val n = f.first().cells.size
        // The white second: the brightest part of each picture jumping up for about a second.
        val top = f.map { p -> p.cells.sortedDescending().take((n / 10).coerceAtLeast(1)).average().toFloat() }
        val lo = top.min()
        val hi = top.max()
        if (hi - lo < 60f) return BlackSteps(null, note = words("pwatch_no_white"))
        // Near the brightest (the steps' 40 is well below white), for about a second: the first such run.
        val white = top.map { it > hi - (hi - lo) * 0.2f }
        val period = framePeriodNs(f)
        val runs = mutableListOf<IntRange>()
        var s = -1
        for (i in 0..white.size) {
            val w = i < white.size && white[i]
            if (w && s < 0) s = i
            if (!w && s >= 0) { runs += s until i; s = -1 }
        }
        fun startOf(r: IntRange) = f[r.first].atNs - period / 2
        fun endOf(r: IntRange) = if (r.last + 1 < f.size) f[r.last + 1].atNs - period / 2 else f[r.last].atNs + period / 2
        val run = runs.firstOrNull { r -> ((endOf(r) - startOf(r)) / 1_000_000).let { it >= BLACK_WHITE_MS * 0.6 && it <= BLACK_WHITE_MS * 1.3 } }
            ?: return BlackSteps(null, note = words("pwatch_no_white"))
        val startNs = startOf(run)
        val endNs = endOf(run)
        // The TV: cells the white lit well above how they are otherwise.
        val lit = FloatArray(n) { c ->
            val on = run.map { f[it].cells[c] }.average().toFloat()
            val off = median(f.indices.filter { it !in run }.map { f[it].cells[c].toFloat() })
            on - off
        }
        val most = lit.max()
        val region = (0 until n).filter { lit[it] >= maxOf(40f, most / 2) }
        if (region.size < 2) return BlackSteps(null, note = NO_TV)
        // The steps start where the white ends (by both its edges, against the camera's own timing).
        val stepsNs = (startNs + BLACK_WHITE_MS * 1_000_000 + endNs) / 2
        val levels = mutableListOf<Float>()
        val spreads = mutableListOf<Float>()
        for (k in BLACK_LEVELS.indices) {
            val from = stepsNs + k * BLACK_STEP_MS * 1_000_000 + 300_000_000L
            val to = stepsNs + (k + 1) * BLACK_STEP_MS * 1_000_000 - 200_000_000L
            val values = f.filter { it.atNs in from..to }.map { p -> trimmedMean(region.map { p.cells[it].toFloat() }) }
            if (values.size < 3) return BlackSteps(null, note = words("pwatch_stopped_early"))
            val m = values.average().toFloat()
            levels += m
            spreads += sqrt(values.sumOf { ((it - m) * (it - m)).toDouble() }.toFloat() / values.size)
        }
        val noise = maxOf(median(spreads), 0.3f)
        if (levels.max() >= SATURATED) return BlackSteps(levels, noise, note = words("pwatch_too_bright_dark"))
        // The camera settles on level 30 filling the screen, which it then sees well up from black: far darker,
        // its exposure is too low to see the darkest steps, and a right TV would look crushed.
        if (levels[4] < MIN_STEPS_LUMA) return BlackSteps(levels, noise, note = words("pwatch_too_dark_steps"))
        // Black three times over: alike, or the phone or its exposure moved.
        val blacks = listOf(levels[0], levels[6], levels[8])
        if (blacks.max() - blacks.min() > maxOf(3 * noise, 2f)) return BlackSteps(levels, noise, note = MOVED)
        return BlackSteps(levels, noise, belowBlackShown(levels, noise))
    }

    /** Each step up from black (20 over 16, 22 over 20, 25, 30, 40) showing above the one under it. */
    fun stepsShown(levels: List<Float>, noise: Float): List<Boolean> = (1..5).map { levels[it] - levels[it - 1] > rise(noise) }

    /** Below black (8) darker than the black around it. */
    fun belowBlackShown(levels: List<Float>, noise: Float): Boolean = (levels[6] + levels[8]) / 2 - levels[7] > rise(noise)

    private fun rise(noise: Float) = maxOf(2 * noise, MIN_RISE)

    // ---- Film motion ----

    /** How long a 23.976 film picture lasts. */
    const val FILM_FRAME_MS = 1000f / 23.976f

    /** The fewest camera pictures a second that can time the TV's (the 3:2 steps are 17 ms apart). */
    const val MIN_CADENCE_FPS = 100f

    /** The fewest picture-to-picture times that say anything. */
    const val MIN_INTERVALS = 12

    enum class Cadence {
        /** Every picture held as long as the last: the display matched the film's rate. */
        EVEN,

        /** Pictures held three and two refreshes in turn (50 and 33 ms at 60 Hz): judder. */
        UNEVEN,
    }

    /** How the film motion clip moved: [cadence] when it could tell, the times between pictures, the camera's rate. */
    data class Motion(val cadence: Cadence?, val intervalsMs: List<Float>, val cameraFps: Float?, val note: Words? = null)

    /**
     * The film motion clip: the cells the moving bar changes; each camera picture's change there from
     * the last; a change well above the stillness between them is the TV showing its next picture
     * (one split over two camera pictures counts once, at their weighted middle); the times between.
     * [cameraFps]: the camera's rate as the phone knows it, else from the pictures' times.
     */
    fun cadence(frames: List<LightFrame>, cameraFps: Float? = null): Motion {
        val f = sameGrid(frames)
        val fps = cameraFps ?: f.takeIf { it.size >= 2 }?.let { 1e9f / framePeriodNs(it) }
        if (fps == null || f.size < 20) return Motion(null, emptyList(), fps, TOO_FEW)
        if (fps < MIN_CADENCE_FPS) return Motion(
            null, emptyList(), fps,
            words("pwatch_camera_slow", fps.roundToInt(), MIN_CADENCE_FPS.roundToInt()),
        )
        val n = f.first().cells.size
        val total = FloatArray(n)
        for (i in 1 until f.size) for (c in 0 until n) total[c] += abs(f[i].cells[c] - f[i - 1].cells[c]).toFloat()
        val most = total.max()
        if (most <= 0f) return Motion(null, emptyList(), fps, words("pwatch_no_bar"))
        val moving = (0 until n).filter { total[it] >= most * 0.3f }
        val change = (1 until f.size).map { i -> moving.sumOf { abs(f[i].cells[it] - f[i - 1].cells[it]) }.toFloat() }
        val still = median(change)
        val spread = median(change.map { abs(it - still) }) * 1.4826f
        val big = change.sorted()[(change.size * 95) / 100]
        if (big - still < maxOf(6f * spread, moving.size * 0.5f)) return Motion(null, emptyList(), fps, words("pwatch_no_bar"))
        val threshold = still + maxOf(4f * spread, (big - still) * 0.3f)
        // Changes between pictures i-1 and i, grouped where they follow one another.
        val events = mutableListOf<Float>()
        var weight = 0f
        var at = 0.0
        for (k in change.indices) {
            val i = k + 1
            if (change[k] > threshold) {
                val mid = (f[i - 1].atNs + f[i].atNs) / 2.0
                at += mid * change[k]; weight += change[k]
            }
            val endsHere = change[k] > threshold && (k + 1 == change.size || change[k + 1] <= threshold)
            if (endsHere) { events += (at / weight / 1_000_000.0).toFloat(); at = 0.0; weight = 0f }
        }
        val intervals = events.zipWithNext { a, b -> b - a }
        return Motion(cadenceOf(intervals, fps), intervals, fps, null)
    }

    /**
     * Even or 3:2 from the times between pictures ([intervalsMs]) seen by a camera at [cameraFps]
     * (each time is off by up to a camera picture either way):
     * EVEN when nearly all are within a camera picture of the film's 41.7 ms (or a whole fraction of
     * it: motion smoothing) and most within 15%; UNEVEN when long (50) and short (33) alternate, in
     * pairs that add up to two film pictures; null otherwise (other rates' judder, too few, missed ones).
     */
    fun cadenceOf(intervalsMs: List<Float>, cameraFps: Float): Cadence? {
        if (intervalsMs.size < MIN_INTERVALS || cameraFps < MIN_CADENCE_FPS) return null
        val p = 1000f / cameraFps
        val slack = p + 3f
        val e = FILM_FRAME_MS
        // An interval of two film pictures or more is a missed change: a few are fine.
        val usable = intervalsMs.filter { it < 1.8f * e }
        if (usable.size < MIN_INTERVALS || usable.size < intervalsMs.size * 0.85) return null
        val m = median(usable)
        for (k in 1..5) {
            val t = e / k
            if (t < 2.5f * p || abs(m - t) > 0.12f * t) continue
            val inSlack = usable.count { abs(it - t) <= slack }.toFloat() / usable.size
            val in15 = usable.count { abs(it - t) <= 0.15f * t }.toFloat() / usable.size
            if (inSlack >= 0.97f && in15 >= 0.7f) return Cadence.EVEN
        }
        val turns = usable.zipWithNext().count { (a, b) -> (a > e) != (b > e) }.toFloat() / (usable.size - 1)
        val longs = usable.filter { it > e }
        val shorts = usable.filter { it <= e }
        if (longs.isEmpty() || shorts.isEmpty()) return null
        val long = median(longs)
        val short = median(shorts)
        val pairs = usable.zipWithNext().count { (a, b) -> abs(a + b - 2 * e) <= slack }.toFloat() / (usable.size - 1)
        return if (turns >= 0.75f && long / short in 1.3f..1.8f && abs(long - 1.2f * e) <= slack && abs(short - 0.8f * e) <= slack && pairs >= 0.75f) Cadence.UNEVEN else null
    }

    // ---- Seeing a clip ----

    /**
     * What the phone saw of one clip, from what it measured while it played: the [frames] (pictures),
     * the [tones] (sound clips: tone levels by [SOUND_TONES_HZ] frequency). Ready to send in SEEN.
     */
    fun see(
        clipId: String,
        kind: WatchKind,
        frames: List<LightFrame> = emptyList(),
        tones: Map<Int, List<ToneSample>> = emptyMap(),
        cameraFps: Float? = null,
    ): PhoneSeen = when (kind) {
        WatchKind.SOUND -> heard(tones).let { h -> PhoneSeen(clipId, kind, heard = h.heard, toneLevels = toneLevels(tones), note = h.note) }
        WatchKind.HDR_PEAKS -> peakRatio(frames).let { PhoneSeen(clipId, kind, peakRatio = it.ratio, saturated = it.saturated, note = it.note) }
        WatchKind.BLACK_STEPS -> blackSteps(frames).let { PhoneSeen(clipId, kind, blackSteps = it.levels, belowBlack = it.belowBlack, noise = it.noise, note = it.note) }
        WatchKind.CADENCE -> cadence(frames, cameraFps).let { PhoneSeen(clipId, kind, cadenceMs = it.intervalsMs.takeIf { l -> l.isNotEmpty() }, cameraFps = it.cameraFps, note = it.note) }
    }

    /**
     * The phone's answer to [clip] (the clip it watched) from what it [seen], or null when it isn't
     * sure (the TV then asks the person, as without a phone):
     * - Sound: heard nothing → No; heard → not sure (which format the receiver shows is the person's
     *   to say, or a networked receiver's: the phone only listens).
     * - HDR highlights: [HDR_RATIO] or more (not out of range) → Yes; [SDR_RATIO] or less → No.
     * - Black steps: every step up showing and nothing below black → Yes; the lowest steps lost
     *   (crushed) or below black showing (washed out) → No.
     * - Film motion: even → Yes; 3:2 → No.
     */
    fun answer(clip: CheckClip, seen: PhoneSeen): PhoneAnswer? {
        if (seen.clipId != clip.id || watchKind(clip) != seen.kind) return null
        return when (seen.kind) {
            WatchKind.SOUND -> {
                if (seen.heard == false) PhoneAnswer(Answer.NO, words("pwatch_heard_nothing")) else null
            }
            WatchKind.HDR_PEAKS -> {
                val r = seen.peakRatio?.takeIf { !seen.saturated } ?: return null
                when {
                    r >= HDR_RATIO -> PhoneAnswer(Answer.YES, words("pwatch_hdr", oneDecimal(r)))
                    r <= SDR_RATIO -> PhoneAnswer(Answer.NO, words("pwatch_greys_alike"))
                    else -> null
                }
            }
            WatchKind.BLACK_STEPS -> {
                val levels = seen.blackSteps?.takeIf { it.size == BLACK_LEVELS.size } ?: return null
                val noise = seen.noise ?: return null
                if (seen.note != null) return null
                val shown = stepsShown(levels, noise)
                // The brightest step must show for the camera to say anything about the darker ones.
                if (!shown.last()) return null
                val below = seen.belowBlack ?: belowBlackShown(levels, noise)
                val lost = shown.takeWhile { !it }.size
                when {
                    below -> PhoneAnswer(Answer.NO, words("pwatch_washed_out"))
                    lost > 0 -> PhoneAnswer(Answer.NO, plural("pwatch_darkest_steps", lost, lost))
                    shown.all { it } -> PhoneAnswer(Answer.YES, words("pwatch_all_steps"))
                    else -> null
                }
            }
            WatchKind.CADENCE -> {
                val fps = seen.cameraFps ?: return null
                val intervals = seen.cadenceMs ?: return null
                when (cadenceOf(intervals, fps)) {
                    Cadence.EVEN -> PhoneAnswer(Answer.YES, words("pwatch_even"))
                    Cadence.UNEVEN -> {
                        val short = median(intervals.filter { it <= FILM_FRAME_MS }).roundToInt()
                        val long = median(intervals.filter { it > FILM_FRAME_MS && it < 1.8f * FILM_FRAME_MS }).roundToInt()
                        PhoneAnswer(Answer.NO, words("pwatch_judder", short, long))
                    }
                    null -> null
                }
            }
        }
    }

    /**
     * What the TV keeps when the phone watched [clip] but gave no answer ([seen], its sighting): for
     * a question only a phone answers (film motion, never asked of a person), Not sure in the phone's
     * words, so the Checkup and New ones only don't offer it again and again (a camera too slow for
     * it stays too slow; Check them all measures it again); never over an earlier answer
     * ([answeredBefore]). Null: nothing kept (the person is asked, or the clip had an answer).
     */
    fun unsureKept(clip: CheckClip, seen: PhoneSeen?, answeredBefore: Boolean): Words? {
        if (seen == null || answeredBefore || !isPhoneOnly(clip) || !isOwnQuestion(clip) || answer(clip, seen) != null) return null
        return say(clip, seen)
    }

    /** What the phone found, in words, for its own page: its answer's words, else why it couldn't tell. */
    fun say(clip: CheckClip, seen: PhoneSeen): Words =
        answer(clip, seen)?.let { words("pwatch_say", it.answer.label, it.words) } ?: seen.note
            ?: if (seen.kind == WatchKind.SOUND && seen.heard == true) words("pwatch_heard_it") else words("pwatch_not_sure")

    // ---- Shared helpers ----

    private val TOO_FEW = words("pwatch_too_few")
    private val TOO_BRIGHT = words("pwatch_too_bright_greys")
    private val NO_TV = words("pwatch_no_tv")
    private val MOVED = words("pwatch_moved")

    /** The pictures of the grid most of them have (a camera switching grids mid-clip). */
    private fun sameGrid(frames: List<LightFrame>): List<LightFrame> {
        val size = frames.groupingBy { it.cols to it.rows }.eachCount().maxByOrNull { it.value }?.key ?: return emptyList()
        return frames.filter { (it.cols to it.rows) == size && it.cells.size == it.cols * it.rows && it.cells.isNotEmpty() }.sortedBy { it.atNs }
    }

    private fun framePeriodNs(f: List<LightFrame>): Long =
        f.zipWithNext { a, b -> b.atNs - a.atNs }.filter { it > 0 }.sorted().let { if (it.isEmpty()) 33_333_333L else it[it.size / 2] }

    /** The top fifth of [n] cells by [score] (at least one). */
    private fun top(n: Int, score: (Int) -> Float): List<Int> = (0 until n).sortedByDescending(score).take((n / 5).coerceAtLeast(1))

    private fun median(v: List<Float>): Float = v.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }

    /** The mean without the brightest and darkest fifth. */
    private fun trimmedMean(v: List<Float>): Float {
        val s = v.sorted()
        val cut = s.size / 5
        val mid = s.subList(cut, s.size - cut).ifEmpty { s }
        return mid.sum() / mid.size
    }

    /** Two groups by brightness (1-D two-means): true for the brighter. */
    private fun twoMeans(v: List<Float>): BooleanArray {
        var a = v.min()
        var b = v.max()
        var high = BooleanArray(v.size) { v[it] > (a + b) / 2 }
        repeat(20) {
            val split = (a + b) / 2
            high = BooleanArray(v.size) { v[it] > split }
            val hi = v.filterIndexed { i, _ -> high[i] }
            val lo = v.filterIndexed { i, _ -> !high[i] }
            if (hi.isEmpty() || lo.isEmpty()) return high
            a = lo.average().toFloat()
            b = hi.average().toFloat()
        }
        return high
    }

    private fun oneDecimal(x: Float): String = ((x * 10).roundToInt() / 10f).let { r -> if (r == r.roundToInt().toFloat()) "${r.roundToInt()}.0" else r.toString() }
}
