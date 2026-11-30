package dev.nitrate.core.playback

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** One camera frame's brightness: when its exposure started (ns, the phone's clock), how long it lasted, mean luma 0–255. */
data class LightSample(val atNs: Long, val exposureNs: Long, val luma: Float)

/** The microphone's level at the beep's pitch over one short block starting [atNs] (the same clock). */
data class ToneSample(val atNs: Long, val level: Float)

/**
 * What the phone measured on one sound output: a correction per way the sound goes out ([sound], by
 * [AvSync.outputLabel] keys) and per picture ([picture]: display rate "60"/"50" and range
 * "hdr10"/"hdr10plus"/"hlg"/"dovi"/"dovi7", against the check's reference picture), in ms.
 */
@kotlinx.serialization.Serializable
data class MeasuredSync(
    /** The output in words, e.g. "DENON-AVR (HDMI)", "· tunneled" added for tunneled playback. */
    val label: String = "",
    val sound: Map<String, Int> = emptyMap(),
    val picture: Map<String, Int> = emptyMap(),
    val atMs: Long = 0,
)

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
 * (the phone a few metres away hears what the viewer hears). Measured per way the sound leaves
 * the TV (decoded here by channels, or each format untouched) and per picture (display rate, HDR,
 * Dolby Vision), and saved on the TV per sound output ([PlaybackSettings.measuredSync]), tunneled
 * playback apart.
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

    /**
     * The clips to time, in order, by the format the Companion's catalog gives them: the sound clips
     * first (stereo PCM is the reference), each way the sound can leave the TV, all SDR at 23.976;
     * then the picture clips (stereo PCM sound) at other rates and in HDR.
     */
    val FORMATS = listOf("pcm", "pcm6", "pcm8", "dts", "truehd", "eac3", "ac3", "picture:60", "picture:50", "picture:hdr10", "picture:hdr10plus", "picture:hlg", "picture:dovi", "picture:dovi7")

    /** The frame rate a clip plays at, for the TV to switch to as it does for a film. */
    fun fpsOf(format: String): Float = when (format) {
        "picture:60" -> 59.94f
        "picture:50" -> 50f
        else -> 23.976f
    }

    /** A picture clip's range ("hdr10", "hdr10plus", "dovi", "dovi7": dual-layer profile 7, however this TV plays it), or null for SDR. */
    fun rangeOf(format: String): String? = format.removePrefix("picture:").takeIf { format.startsWith("picture:") && it in RANGES }

    private val RANGES = setOf("hdr10", "hdr10plus", "hlg", "dovi", "dovi7")

    /** Whether a clip times the picture (its sound is the stereo reference's). */
    fun isPicture(format: String) = format.startsWith("picture:")

    /** Decoded sound's way out, by its channels: "pcm2", "pcm6", "pcm8". */
    fun pcm(channels: Int): String = "pcm${channels.coerceAtLeast(1)}"

    /** The display's rate as a key: "24" (23.976, 24, 48), "50" (25, 50), "60" (29.97, 30, 59.94, 60, 120). */
    fun rateKey(hz: Float): String = when {
        hz in 23f..24.5f || hz in 47f..48.5f -> "24"
        hz in 24.5f..25.5f || hz in 49f..51f -> "50"
        else -> "60"
    }

    /**
     * What goes out for a play, in words. Keys: "pcmN" (decoded here, N channels) and, sent untouched,
     * "ac3", "eac3", "eac3joc" (with Atmos), "truehd" (Atmos too: the same stream), "dts" (the core),
     * "dtshd" (DTS-HD MA, DTS:X), "dtsuhd" (DTS:X Profile 2).
     */
    fun outputLabel(key: String): String = when {
        key.startsWith("pcm") -> "Decoded here · " + when (key.removePrefix("pcm").toIntOrNull()) { 1 -> "mono"; 2 -> "stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "${key.removePrefix("pcm")} channels" }
        key == "eac3joc" -> "Dolby Digital Plus with Atmos untouched"
        key == "dtshd" -> "DTS-HD MA / DTS:X untouched"
        key == "dtsuhd" -> "DTS:X Profile 2 untouched"
        key == "truehd" -> "Dolby TrueHD and Atmos untouched"
        else -> "${codecLabel(key)} untouched"
    }

    /** A picture key in words: "60 Hz", "HDR10", "Dolby Vision". */
    fun pictureLabel(key: String): String = when (key) {
        "hdr10" -> "HDR10"
        "hdr10plus" -> "HDR10+"
        "hlg" -> "HLG"
        "dovi" -> "Dolby Vision"
        "dovi7" -> "Dolby Vision 7"
        "24" -> "24 Hz"
        else -> "$key Hz"
    }

    /** Ways out no clip can be made for (no free encoder): timed only if a file of the user's could be, so never yet. */
    val UNTIMED = listOf("dtshd", "eac3joc", "dtsuhd")

    /**
     * The devices the phone can time: the signed-in account's other Nitrate devices, not phones
     * ([dev.nitrate.core.remote.RemotePrompt.PHONE_CLIENT]); the ones that report a TV's remote
     * commands ([dev.nitrate.core.admin.ServerSession.choosable]) first. Only a Nitrate TV answers;
     * a device that doesn't ends the check with "The TV didn't answer".
     */
    fun tvCandidates(sessions: List<dev.nitrate.core.admin.ServerSession>, thisDevice: String?, userId: String?): List<dev.nitrate.core.admin.ServerSession> =
        dev.nitrate.core.remote.RemoteDevices.controllable(sessions, thisDevice, userId)
            .filter { it.client?.startsWith("Nitrate") == true && it.client != dev.nitrate.core.remote.RemotePrompt.PHONE_CLIENT }
            .sortedByDescending { it.choosable }

    /** The device's [DeviceCapabilities.passthroughExtras] as [UNTIMED] keys. */
    fun untimedOf(extras: Set<String>): List<String> = buildList {
        if (DeviceCapabilities.DTS_HD in extras) add("dtshd")
        if (DeviceCapabilities.ATMOS_EAC3 in extras) add("eac3joc")
        if (DeviceCapabilities.DTS_X_P2 in extras) add("dtsuhd")
    }

    /**
     * Of the ways out the TV sends untouched that no clip times ([tv]), those the library holds
     * (by the sound files' profiles; all of [tv] when the library isn't known).
     */
    fun untimedInLibrary(tv: List<String>, library: List<SoundFile>?): List<String> {
        if (library == null) return tv
        val held = buildSet {
            library.forEach { f ->
                val p = f.profile.orEmpty()
                if (f.codec == "dts" && ("MA" in p || "X" in p || "HRA" in p)) add("dtshd")
                if (f.codec == "eac3" && "Atmos" in p) add("eac3joc")
            }
        }
        return tv.filter { it in held || it == "dtsuhd" && "dtshd" in held }
    }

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

    /** A sound output's key for [PlaybackSettings.measuredSync]: its [SoundOutput.key], "#tunneled" for tunneled playback. */
    fun deviceKey(output: String?, tunneled: Boolean): String = (output ?: "unknown") + if (tunneled) "#tunneled" else ""

    /** The output in words for [MeasuredSync.label]. */
    fun deviceLabel(output: String, tunneled: Boolean): String = output + if (tunneled) " · tunneled" else ""

    /**
     * [settings] with a check's corrections for the output [device] in place of any earlier ones for
     * it (zeros left out; none at all removes the output's entry). Other outputs keep theirs.
     */
    fun saved(settings: PlaybackSettings, device: String, label: String, sound: Map<String, Int>, picture: Map<String, Int>, atMs: Long = 0): PlaybackSettings {
        val m = MeasuredSync(
            label = label,
            sound = sound.filterValues { it != 0 }.mapValues { AudioSync.clamp(it.value) },
            picture = picture.filterValues { it != 0 }.mapValues { AudioSync.clamp(it.value) },
            atMs = atMs,
        )
        val all = if (m.sound.isEmpty() && m.picture.isEmpty()) settings.measuredSync - device else settings.measuredSync + (device to m)
        return settings.copy(measuredSync = all)
    }

    /**
     * Which picture correction a play uses: the range it shows as here ([seen]: "dovi", "hdr10",
     * "hlg"), or a finer one measured for it (a dual-layer profile 7 file: "dovi7"; an HDR10+ file
     * shown as HDR10: "hdr10plus"); HLG not measured uses HDR10's.
     */
    fun rangeFor(seen: String?, profile7: Boolean, hdr10Plus: Boolean, measured: MeasuredSync?): String? {
        val m = measured?.picture.orEmpty()
        return when {
            profile7 && "dovi7" in m -> "dovi7"
            hdr10Plus && seen == "hdr10" && "hdr10plus" in m -> "hdr10plus"
            seen == "hlg" && "hlg" !in m -> "hdr10"
            else -> seen
        }
    }

    /**
     * The Audio sync for a play: the user's own, plus what was measured on this sound output
     * ([device], [deviceKey]) for how its sound goes out ([output]), the display's rate ([rate],
     * [rateKey]) and its picture's range ([range]). An output or way out never timed adds nothing.
     */
    fun delayFor(settings: PlaybackSettings, device: String?, output: String?, rate: String? = null, range: String? = null): Int {
        val m = device?.let { settings.measuredSync[it] }
        return AudioSync.clamp(
            settings.audioDelayMs +
                (output?.let { m?.sound?.get(it) } ?: 0) +
                (rate?.let { m?.picture?.get(it) } ?: 0) +
                (range?.let { m?.picture?.get(it) } ?: 0),
        )
    }

    /** "DTS untouched −60 ms · 60 Hz +20 ms" for Picture & sound. */
    fun summary(sound: Map<String, Int>, picture: Map<String, Int> = emptyMap()): String =
        (sound.entries.sortedBy { it.key }.map { "${outputLabel(it.key)} ${signed(it.value)}" } +
            picture.entries.sortedBy { it.key }.map { "${pictureLabel(it.key)} ${signed(it.value)}" }).joinToString(" · ")

    /** Where a run is: the clip's format, which of how many, and (once the TV says) how it goes out and at what rate. */
    data class Step(val format: String, val index: Int, val count: Int, val output: String? = null, val rate: String? = null)

    /** One clip's result: how it went out (sound way, display rate, picture range), the measure, or why there's none. */
    data class Result(
        val format: String,
        val output: String?,
        val measure: AvMeasure?,
        val why: String? = null,
        val rate: String? = null,
        val range: String? = rangeOf(format),
    ) {
        /** This clip's whole correction, before it's split into sound and picture. */
        val correction: Int? get() = measure?.correctionMs
    }

    /** What the TV saves for the output measured: by way out and by picture ([MeasuredSync]). */
    data class Corrections(val sound: Map<String, Int>, val picture: Map<String, Int>)

    /** Closer than this is in sync: no correction. */
    const val IN_SYNC_MS = 15

    private fun tidy(ms: Int): Int = ((ms / 5.0).roundToInt() * 5).let { if (kotlin.math.abs(it) < IN_SYNC_MS) 0 else AudioSync.clamp(it) }

    /**
     * Splits the results into sound and picture corrections. The first sound clip timed (stereo PCM)
     * is the reference: its display rate's picture is 0, and each sound way's correction is its
     * clip's (the picture as at the reference). A rate's picture correction is its clip's less its
     * sound way's; HDR's and Dolby Vision's, less the sound way's and their rate's. A play adds the
     * one for its sound way, its display's rate and its range ([delayFor]).
     */
    fun corrections(results: List<Result>): Corrections {
        val timed = results.filter { it.measure != null && it.output != null && !isRepeat(it.format) }
        val reference = timed.firstOrNull { !isPicture(it.format) } ?: return Corrections(emptyMap(), emptyMap())
        val refRate = reference.rate
        val sound = mutableMapOf<String, Int>()
        val picture = mutableMapOf<String, Int>()
        sound[reference.output!!] = reference.correction!!
        // Rates first (their sound is the reference's way out).
        timed.filter { isPicture(it.format) && it.range == null && it.rate != null && it.rate != refRate }.forEach { r ->
            sound[r.output!!]?.let { s -> picture[r.rate!!] = r.correction!! - s }
        }
        // The other sound ways, at whatever rate they played.
        timed.filter { !isPicture(it.format) && it !== reference }.forEach { r ->
            if (r.output!! !in sound) sound[r.output] = r.correction!! - (r.rate?.takeIf { it != refRate }?.let { picture[it] } ?: 0)
        }
        // HDR and Dolby Vision, less their sound way and their rate.
        timed.filter { it.range != null }.forEach { r ->
            sound[r.output!!]?.let { s -> picture[r.range!!] = r.correction!! - s - (r.rate?.takeIf { it != refRate }?.let { picture[it] } ?: 0) }
        }
        return Corrections(sound.mapValues { tidy(it.value) }, picture.mapValues { tidy(it.value) })
    }

    /** Time for the phone's camera to open and settle before the TV starts the clip. */
    const val SETTLE_MS = 2_500L

    /** How long to wait for the TV to say it's playing (a refresh-rate switch first takes a few seconds). */
    const val ANSWER_MS = 25_000L

    /**
     * What the TV says as a clip starts: how its sound goes out ([outputLabel] key), the display's
     * rate ([rateKey]), and the sound output it's measuring ([deviceKey], in words [deviceLabel]).
     */
    data class Playing(val output: String, val rate: String?, val device: String? = null, val deviceLabel: String? = null)

    /**
     * Times each clip in [formats] (in [FORMATS] order): starts [record]ing, has the TV [play] the
     * clip (at its [fpsOf]), and waits for it to say how it plays ([playing]; null when it didn't
     * answer). A clip that would time nothing new is [stop]ped and skipped: a sound way already timed,
     * or a rate the TV didn't switch to. A TV that doesn't answer ends the run.
     */
    suspend fun run(
        formats: List<String>,
        play: suspend (format: String) -> Unit,
        playing: suspend (format: String, timeoutMs: Long) -> Playing?,
        stop: suspend () -> Unit,
        record: suspend (durationMs: Long) -> Pair<List<LightSample>, List<ToneSample>>?,
        step: (Step) -> Unit = {},
    ): List<Result> = coroutineScope {
        val sorted = formats.sortedBy { FORMATS.indexOf(it).let { i -> if (i < 0) FORMATS.size else i } }
        // The first sound clip again at the end, to see the phone timed the same thing the same way.
        val ordered = sorted + listOfNotNull(sorted.firstOrNull { !isPicture(it) }?.let { REPEAT_PREFIX + it })
        val results = mutableListOf<Result>()
        for ((i, entry) in ordered.withIndex()) {
            val format = entry.removePrefix(REPEAT_PREFIX)
            val repeat = entry != format
            // The repeat only once the first time was measured.
            if (repeat && results.none { it.format == format && it.measure != null }) continue
            step(Step(entry, i, ordered.size))
            val recording = async { record(CLIP_MS + SETTLE_MS + 3_000) }
            delay(SETTLE_MS)
            play(format)
            val answer = playing(format, ANSWER_MS)
            if (answer == null) {
                recording.cancel()
                stop()
                results += Result(format, null, null, "The TV didn't answer: is Nitrate open on it?")
                break
            }
            step(Step(entry, i, ordered.size, answer.output, answer.rate))
            val timed = results.filter { it.measure != null && !isRepeat(it.format) }
            val nothingNew = if (repeat) false else if (isPicture(format)) {
                // A rate clip the TV played at a rate already timed (it didn't switch), or HDR already timed.
                rangeOf(format)?.let { range -> timed.any { it.range == range } } ?: timed.any { it.rate == answer.rate }
            } else {
                timed.any { !isPicture(it.format) && it.output == answer.output }
            }
            if (nothingNew) {
                recording.cancel()
                stop()
                continue
            }
            val heard = recording.await()
            results += if (heard == null) Result(entry, answer.output, null, "The camera or microphone couldn't be used", answer.rate)
            else measure(heard.first, heard.second)?.let { Result(entry, answer.output, it, rate = answer.rate) }
                ?: Result(entry, answer.output, null, whyNot(heard.first, heard.second), answer.rate)
        }
        results
    }

    /** A result's format for the repeat of the first sound clip at the end ([consistency]). */
    const val REPEAT_PREFIX = "again:"

    fun isRepeat(format: String) = format.startsWith(REPEAT_PREFIX)

    /** The most the first sound clip may differ from its repeat at the end before the results aren't trusted. */
    const val MAX_REPEAT_GAP_MS = 30

    /** How the first sound clip and its repeat at the end compared: both measures, the gap, and whether to trust the run. */
    data class Consistency(val first: Int?, val again: Int?) {
        val gapMs: Int? get() = if (first != null && again != null) kotlin.math.abs(first - again) else null
        val reliable: Boolean get() = gapMs?.let { it <= MAX_REPEAT_GAP_MS } == true
    }

    /** The run's consistency check ([REPEAT_PREFIX]): the first sound clip's measure against its repeat's. */
    fun consistency(results: List<Result>): Consistency {
        val again = results.firstOrNull { isRepeat(it.format) }
        val first = again?.let { a -> results.firstOrNull { it.format == a.format.removePrefix(REPEAT_PREFIX) } }
            ?: results.firstOrNull { !isPicture(it.format) && !isRepeat(it.format) }
        return Consistency(first?.measure?.soundLateMs, again?.measure?.soundLateMs)
    }

    fun signed(ms: Int): String = if (ms == 0) "0 ms" else "${if (ms > 0) "+" else "−"}${kotlin.math.abs(ms)} ms"
}
