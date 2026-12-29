package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** One camera frame's brightness: when its exposure started (ns, the phone's clock), how long it lasted, mean luma 0–255. */
data class LightSample(val atNs: Long, val exposureNs: Long, val luma: Float)

/**
 * The microphone over one short block starting [atNs] (the same clock): its level at the beep's
 * pitch, and its overall [loudness] (RMS, 0–1; 0 where not measured).
 */
data class ToneSample(val atNs: Long, val level: Float, val loudness: Float = 0f)

/** One speaker in the speaker walk: its name and how loud the phone heard it against the loudest (dB, 0 the loudest; null: not heard). */
data class HeardSpeaker(val name: Words, val db: Int?) {
    val missing: Boolean get() = db == null || db <= AvSync.SPEAKER_MISSING_DB
    val quiet: Boolean get() = !missing && db!! <= AvSync.SPEAKER_QUIET_DB
}

/**
 * What the phone measured on one sound output: a correction per way the sound goes out ([sound], by
 * [AvSync.outputLabel] keys) and per picture ([picture]: display rate "60"/"50", size "2160" (4K)
 * and range "hdr10"/"hdr10plus"/"hlg"/"dovi"/"dovi7", against the check's 1080p reference picture), in ms.
 */
@kotlinx.serialization.Serializable
data class MeasuredSync(
    /** The output in words, e.g. "DENON-AVR (HDMI)", "· tunneled" added for tunneled playback. */
    val label: Words = Words.NONE,
    val sound: Map<String, Int> = emptyMap(),
    val picture: Map<String, Int> = emptyMap(),
    val atMs: Long = 0,
    /** A correction for every way out and picture, from the HDMI device's own latency report ([EdidFacts.suggestedDelayMs]); 0 when none. */
    val base: Int = 0,
    /** Which phone measured it ([MeterCalibration]); empty for older results. */
    val meter: String = "",
    /** An iPhone's result with no calibration taken off it: kept until an Android phone's timing replaces it. */
    val uncalibrated: Boolean = false,
) {
    /** Measured by the phone here, not a starting point from the HDMI report. */
    val byPhone: Boolean get() = base == 0
}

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
    val FORMATS = listOf("pcm", "pcm6", "pcm8", "walk6", "walk8", OPUS_WALK, "dts", "truehd", "eac3", "ac3", "library:dtshd", "library:eac3joc", "picture:60", "picture:50", "picture:2160", "picture:hdr10", "picture:hdr10plus", "picture:hlg", "picture:dovi", "picture:dovi7")

    /** The frame rate a clip plays at, for the TV to switch to as it does for a film. */
    fun fpsOf(format: String): Float = when (format) {
        "picture:60" -> 59.94f
        "picture:50" -> 50f
        else -> 23.976f
    }

    /** A picture clip's range ("hdr10", "hdr10plus", "dovi", "dovi7": dual-layer profile 7, however this TV plays it), or null for SDR. */
    fun rangeOf(format: String): String? = format.removePrefix("picture:").takeIf { format.startsWith("picture:") && it in RANGES }

    private val RANGES = setOf("hdr10", "hdr10plus", "hlg", "dovi", "dovi7")

    /** A picture clip's size key ("2160" for the 4K clip), or null for the 1080p ones. */
    fun sizeOf(format: String): String? = format.removePrefix("picture:").takeIf { format.startsWith("picture:") && it == UHD }

    /** A play's size key from its picture's height: "2160" for 4K, null below (the clips' 1080p). */
    fun sizeKey(height: Int?): String? = UHD.takeIf { (height ?: 0) >= 1600 }

    /** The 4K size key. */
    const val UHD = "2160"

    /** Interlaced video's own picture key (from the HDMI device's interlaced latencies; no clip times it). */
    const val INTERLACED = "interlaced"

    /** Clips whose picture is 4K besides the 4K clip itself (profile 7's base layer): the 4K part comes off their own. */
    private val UHD_CLIPS = setOf("picture:dovi7")

    /** Whether a clip times the picture (its sound is the stereo reference's). */
    fun isPicture(format: String) = format.startsWith("picture:")

    /** The speaker walk ("walk6", "walk8", [OPUS_WALK]): one beep per speaker in turn, for each to be heard, not timed. */
    fun isWalk(format: String) = format.startsWith("walk")

    /**
     * The 5.1 walk in Opus: Nitrate decodes Opus with more than two channels itself on Android
     * (some devices' own decoder puts the centre in the front left), and the phone hears whether
     * every speaker played. Which speaker a beep came from one microphone can't tell: the TV's
     * playback test checks the decoded channels' places, and the Audio channel test lets you hear them.
     */
    const val OPUS_WALK = "walk6:opus"

    /** A walk's channels ("walk8" → 8, [OPUS_WALK] → 6). */
    fun walkChannels(format: String): Int = format.removePrefix("walk").takeWhile(Char::isDigit).toIntOrNull() ?: 6

    /**
     * A way out no clip can be made for, heard from a title in the library instead ("library:dtshd",
     * "library:eac3joc"): played sound only, the phone listening for any sound at all, not timing it.
     */
    fun isLibrary(format: String) = format.startsWith(LIBRARY_PREFIX)

    const val LIBRARY_PREFIX = "library:"

    /** How long a library title plays for the phone to listen. */
    const val LIBRARY_MS = 20_000L

    /** Only the timed clips: the walk and the library titles say what was heard, not when. */
    fun isTimed(format: String) = !isWalk(format) && !isLibrary(format)

    /** The speakers the walk names, in order (the subwoofer's channel never walked: its beep would be filtered out). */
    fun walkNames(channels: Int): List<Words> = when (channels) {
        8 -> listOf(words("avsync_spk_front_left"), words("avsync_spk_front_right"), words("avsync_spk_centre"), words("avsync_spk_side_left"), words("avsync_spk_side_right"), words("avsync_spk_back_left"), words("avsync_spk_back_right"))
        else -> listOf(words("avsync_spk_front_left"), words("avsync_spk_front_right"), words("avsync_spk_centre"), words("avsync_spk_surround_left"), words("avsync_spk_surround_right"))
    }

    /** A speaker heard this far below the loudest is missing; this far, quiet. */
    const val SPEAKER_MISSING_DB = -25
    const val SPEAKER_QUIET_DB = -12

    /**
     * One block of microphone samples as a [ToneSample] starting [atNs]: its level at [hz]
     * (Goertzel: the magnitude over the block divided by its length, so a sine of amplitude A gives
     * about A/2) and its [ToneSample.loudness] (RMS). [sample] gives sample i of [count] (−1..1) at
     * [rate] a second. The sync meters measure the beep ([TONE_HZ], the default) every 2.5 ms; the
     * phone watching the TV check measures the badge clips' tones ([PhoneWatch.SOUND_TONES_HZ]) over
     * [PhoneWatch.TONE_BLOCK_MS] blocks.
     */
    inline fun toneSample(atNs: Long, count: Int, rate: Double, hz: Double = TONE_HZ.toDouble(), sample: (Int) -> Double): ToneSample {
        val coeff = 2 * kotlin.math.cos(2 * kotlin.math.PI * hz / rate)
        var s1 = 0.0
        var s2 = 0.0
        var power = 0.0
        for (i in 0 until count) {
            val x = sample(i)
            power += x * x
            val s0 = x + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        val n = count.coerceAtLeast(1)
        val level = (kotlin.math.sqrt((s1 * s1 + s2 * s2 - coeff * s1 * s2).coerceAtLeast(0.0)) / n).toFloat()
        return ToneSample(atNs, level, kotlin.math.sqrt(power / n).toFloat())
    }

    /**
     * Whether the microphone heard sound at all: its loudest stretches well above its quietest (the
     * room before the TV started). A receiver that can't play a format plays silence; one playing it
     * wrongly plays noise, which is sound without the beeps.
     */
    fun heardSound(tone: List<ToneSample>): Boolean {
        val l = tone.map { it.loudness }.filter { it > 0f }.sorted()
        if (l.size < 20) return false
        val quiet = l[l.size / 10]
        val loud = l[(l.size * 9) / 10]
        return loud > 0.002f && loud > quiet * 2.5f
    }

    /**
     * The speaker walk's levels: each flash's beep, the loudest of the first three (every speaker at
     * once) taken as the start, then one speaker at a time in [walkNames] order. Null without enough
     * flashes to tell which beep is which.
     */
    fun speakers(light: List<LightSample>, tone: List<ToneSample>, channels: Int): List<HeardSpeaker>? {
        val names = walkNames(channels)
        val flashes = flashes(light)
        if (flashes.size < names.size + 1) return null
        fun beepAt(f: Long): Float = tone.filter { it.atNs in (f - 300_000_000L)..(f + 700_000_000L) }.maxOfOrNull { it.level } ?: 0f
        val levels = flashes.map { it to beepAt(it) }
        val start = levels.take(3).maxByOrNull { it.second }?.first ?: return null
        val period = PERIOD_MS * 1_000_000L
        val heard = names.indices.associateWith { mutableListOf<Float>() }
        levels.forEach { (f, level) ->
            val k = ((f - start).toDouble() / period).roundToInt()
            if (k >= 1) heard.getValue((k - 1) % names.size) += level
        }
        if (heard.values.any { it.isEmpty() }) return null
        val medians = heard.mapValues { (_, l) -> l.sorted()[l.size / 2] }
        val loudest = medians.values.maxOrNull()?.takeIf { it > 0f } ?: return null
        return names.mapIndexed { i, name ->
            val m = medians.getValue(i)
            HeardSpeaker(name, if (m <= 0f) null else (20 * kotlin.math.log10(m / loudest)).roundToInt())
        }
    }

    /** The speaker walk in a line: "✓ All 5 speakers heard", or the missing and quiet ones. */
    fun speakerSummary(speakers: List<HeardSpeaker>): Words {
        val off = speakers.filter { it.missing || it.quiet }
        return if (off.isEmpty()) plural("avsync_all_speakers_heard", speakers.size, speakers.size)
        else off.map { s -> if (s.missing) words("avsync_speaker_not_heard", s.name) else words("avsync_speaker_db", s.name, s.db ?: 0) }.joined()
    }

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
    fun outputLabel(key: String): Words = if (key.startsWith("pcm")) formatName(key) else words("avsync_untouched", formatName(key))

    /** The format of a way out ([outputLabel] keys) without "untouched": "Dolby TrueHD and Atmos", "DTS", "Decoded here · 5.1". */
    fun formatName(key: String): Words = when {
        key.startsWith("pcm") -> words(
            "avsync_decoded",
            when (val n = key.removePrefix("pcm").toIntOrNull()) {
                1 -> words("avsync_mono"); 2 -> words("avsync_stereo"); 6 -> Words.plain("5.1"); 8 -> Words.plain("7.1")
                else -> plural("avsync_channels", n ?: 0, key.removePrefix("pcm"))
            },
        )
        key == "eac3joc" -> words("avsync_eac3_atmos")
        key == "dtshd" -> Words.plain("DTS-HD MA / DTS:X")
        key == "dtsuhd" -> Words.plain("DTS:X Profile 2")
        key == "truehd" -> words("avsync_truehd_atmos")
        else -> Words.plain(codecLabel(key))
    }

    /** A picture key in words: "60 Hz", "HDR10", "Dolby Vision". */
    fun pictureLabel(key: String): Words = when (key) {
        "hdr10" -> Words.plain("HDR10")
        "hdr10plus" -> Words.plain("HDR10+")
        "hlg" -> Words.plain("HLG")
        "dovi" -> Words.plain("Dolby Vision")
        "dovi7" -> Words.plain("Dolby Vision 7")
        UHD -> Words.plain("4K")
        INTERLACED -> Words.plain("1080i")
        else -> words("avsync_hz", key)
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
            .filter { dev.nitrate.core.remote.ClientNames.isOurs(it.client) && it.client != dev.nitrate.core.remote.RemotePrompt.PHONE_CLIENT }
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
        val held = library.mapNotNull(::untimedKind).toSet()
        return tv.filter { it in held || it == "dtsuhd" && "dtshd" in held }
    }

    /** The untimed way out a library file's sound would be sent untouched as ("dtshd", "eac3joc"), if any. */
    fun untimedKind(f: SoundFile): String? {
        val p = f.profile.orEmpty()
        return when {
            f.codec == "dts" && ("MA" in p || "X" in p || "HRA" in p) -> "dtshd"
            f.codec == "eac3" && "Atmos" in p -> "eac3joc"
            else -> null
        }
    }

    /** The library steps for the formats the library holds that no clip can be made for ([isLibrary]). */
    fun libraryFormats(library: List<SoundFile>?): List<String> =
        library.orEmpty().mapNotNull(::untimedKind).distinct().map { LIBRARY_PREFIX + it }

    /**
     * The title a library step plays and from where: one the user has watched first (its picture
     * isn't shown, but its sound could still spoil), from a third of the way in (or 10 minutes,
     * whichever is sooner), well into the sound.
     */
    fun libraryPick(format: String, library: List<SoundFile>?): Pair<SoundFile, Long>? {
        val kind = format.removePrefix(LIBRARY_PREFIX)
        val file = library.orEmpty().filter { untimedKind(it) == kind && it.runTimeMs > LIBRARY_MS * 3 }
            .sortedByDescending { it.watched }.firstOrNull() ?: return null
        return file to minOf(10 * 60_000L, file.runTimeMs / 3)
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
    fun whyNot(light: List<LightSample>, tone: List<ToneSample>): Words = when {
        beeps(tone).size < MIN_PAIRS && tone.any { it.loudness > 0f } && !heardSound(tone) -> HEARD_NOTHING
        beeps(tone).size < MIN_PAIRS && tone.any { it.loudness > 0f } -> HEARD_NOISE
        flashes(light).size < MIN_PAIRS -> words("avsync_no_flashes")
        beeps(tone).size < MIN_PAIRS -> words("avsync_no_beeps")
        else -> words("avsync_timings_disagreed")
    }

    val HEARD_NOTHING = words("avsync_heard_nothing")
    val HEARD_NOISE = words("avsync_heard_noise")
    val HEARD_IT = words("avsync_heard_it")

    /**
     * Ways out sent untouched that played nothing, or not the beeps (the receiver couldn't play
     * them): each one's codec, to decode on the TV instead ([PlayTrouble.codecOf]). Offered, never
     * applied by itself.
     */
    fun unheard(results: List<Result>): List<String> = results
        .filter { !isPicture(it.format) && !isRepeat(it.format) && (it.why == HEARD_NOTHING || it.why == HEARD_NOISE) }
        .mapNotNull { r -> r.output?.let(PlayTrouble::codecOf) }
        .distinct()

    /** A sound output's key for [PlaybackSettings.measuredSync]: its [SoundOutput.key], "#tunneled" for tunneled playback. */
    fun deviceKey(output: String?, tunneled: Boolean): String = (output ?: "unknown") + if (tunneled) "#tunneled" else ""

    /**
     * The key for a display's own starting point where no sound output is known (a computer: the
     * display whose EDID was read), [PlaybackSettings.measuredSync]'s key like [deviceKey].
     */
    fun displayKey(name: String): String = "DISPLAY:" + name.trim()

    /** The output in words for [MeasuredSync.label]. */
    fun deviceLabel(output: Words, tunneled: Boolean): Words = if (tunneled) words("avsync_tunnelled", output) else output

    /**
     * [settings] with a check's corrections for the output [device] in place of any earlier ones for
     * it (zeros left out; none at all removes the output's entry). Other outputs keep theirs.
     */
    fun saved(settings: PlaybackSettings, device: String, label: Words, sound: Map<String, Int>, picture: Map<String, Int>, atMs: Long = 0, meter: String = "", uncalibrated: Boolean = false): PlaybackSettings {
        val m = MeasuredSync(
            label = label,
            sound = sound.filterValues { it != 0 }.mapValues { AudioSync.clamp(it.value) },
            picture = picture.filterValues { it != 0 }.mapValues { AudioSync.clamp(it.value) },
            atMs = atMs,
            meter = meter,
            uncalibrated = uncalibrated,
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
    fun delayFor(settings: PlaybackSettings, device: String?, output: String?, rate: String? = null, range: String? = null, size: String? = null, interlaced: Boolean = false): Int {
        val m = device?.let { settings.measuredSync[it] }
        return AudioSync.clamp(
            settings.audioDelayMs + (m?.base ?: 0) +
                (output?.let { m?.sound?.get(it) } ?: 0) +
                (rate?.let { m?.picture?.get(it) } ?: 0) +
                (range?.let { m?.picture?.get(it) } ?: 0) +
                (size?.let { m?.picture?.get(it) } ?: 0) +
                (if (interlaced) m?.picture?.get(INTERLACED) ?: 0 else 0),
        )
    }

    /** "DTS untouched −60 ms · 60 Hz +20 ms" for Picture & Sound. */
    fun summary(sound: Map<String, Int>, picture: Map<String, Int> = emptyMap()): Words? =
        (sound.entries.sortedBy { it.key }.map { words("avsync_with_delay", outputLabel(it.key), signed(it.value)) } +
            picture.entries.sortedBy { it.key }.map { words("avsync_with_delay", pictureLabel(it.key), signed(it.value)) }).takeIf { it.isNotEmpty() }?.joined()

    /** Where a run is: the clip's format, which of how many, and (once the TV says) how it goes out and at what rate. */
    data class Step(val format: String, val index: Int, val count: Int, val output: String? = null, val rate: String? = null)

    /** One clip's result: how it went out (sound way, display rate, picture range), the measure, or why there's none. */
    data class Result(
        val format: String,
        val output: String?,
        val measure: AvMeasure?,
        val why: Words? = null,
        val rate: String? = null,
        val range: String? = rangeOf(format),
        /** The 4K clip's size key ([sizeOf]). */
        val size: String? = sizeOf(format),
        /** The speaker walk's levels ([speakers]). */
        val speakers: List<HeardSpeaker>? = null,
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
        val timed = results.filter { it.measure != null && it.output != null && !isRepeat(it.format) && isTimed(it.format) }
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
        // 4K, less its sound way and its rate.
        timed.filter { it.size != null }.forEach { r ->
            sound[r.output!!]?.let { s -> picture[r.size!!] = r.correction!! - s - (r.rate?.takeIf { it != refRate }?.let { picture[it] } ?: 0) }
        }
        // HDR and Dolby Vision, less their sound way, their rate, and 4K for a 4K clip (a 4K HDR play adds both).
        timed.filter { it.range != null }.forEach { r ->
            sound[r.output!!]?.let { s ->
                picture[r.range!!] = r.correction!! - s - (r.rate?.takeIf { it != refRate }?.let { picture[it] } ?: 0) -
                    (if (r.format in UHD_CLIPS) picture[UHD] ?: 0 else 0)
            }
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
    data class Playing(val output: String, val rate: String?, val device: String? = null, val deviceLabel: Words? = null, val screenHdr: Set<String>? = null)

    /** Whether a screen taking [screenHdr] ("hdr10", "hlg", "dovi", "hdr10plus") shows [range] as it is: profile 7 needs Dolby Vision or HDR10 (its base layer). */
    fun screenShows(range: String, screenHdr: Set<String>): Boolean = when (range) {
        "dovi7" -> "dovi" in screenHdr || "hdr10" in screenHdr
        else -> range in screenHdr
    }

    /** Android's HDR names ("HDR10", "Dolby Vision", "HDR10+", "HLG") as ranges. */
    fun rangesOf(displayHdr: Set<String>): Set<String> = displayHdr.mapNotNull {
        when (it) { "HDR10" -> "hdr10"; "HLG" -> "hlg"; "Dolby Vision" -> "dovi"; "HDR10+" -> "hdr10plus"; else -> null }
    }.toSet()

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
        val ordered = sorted + listOfNotNull(sorted.firstOrNull { !isPicture(it) && isTimed(it) }?.let { REPEAT_PREFIX + it })
        val results = mutableListOf<Result>()
        for ((i, entry) in ordered.withIndex()) {
            val format = entry.removePrefix(REPEAT_PREFIX)
            val repeat = entry != format
            // The repeat only once the first time was measured.
            if (repeat && results.none { it.format == format && it.measure != null }) continue
            step(Step(entry, i, ordered.size))
            val recording = async { record((if (isLibrary(format)) LIBRARY_MS else CLIP_MS) + SETTLE_MS + 3_000) }
            delay(SETTLE_MS)
            play(format)
            val answer = playing(format, ANSWER_MS)
            if (answer == null) {
                recording.cancel()
                stop()
                results += Result(format, null, null, words("avsync_tv_no_response"))
                break
            }
            step(Step(entry, i, ordered.size, answer.output, answer.rate))
            val timed = results.filter { it.measure != null && !isRepeat(it.format) }
            val nothingNew = if (repeat || isLibrary(format)) false else if (isWalk(format)) {
                // The walk needs its channels to reach the receiver as they are.
                answer.output != pcm(walkChannels(format))
            } else if (isPicture(format)) {
                // An HDR clip the screen can't show (it plays as ordinary picture: nothing new to time), a rate
                // clip the TV played at a rate already timed (it didn't switch), or HDR or 4K already timed.
                rangeOf(format)?.let { r -> answer.screenHdr?.let { !screenShows(r, it) } } == true ||
                sizeOf(format)?.let { size -> timed.any { it.size == size } }
                    ?: rangeOf(format)?.let { range -> timed.any { it.range == range } } ?: timed.any { it.rate == answer.rate }
            } else {
                timed.any { !isPicture(it.format) && it.output == answer.output }
            }
            if (nothingNew) {
                recording.cancel()
                stop()
                continue
            }
            val heard = recording.await()
            results += if (heard == null) Result(entry, answer.output, null, words("avsync_recorder_failed"), answer.rate)
            else if (isLibrary(format)) Result(entry, answer.output, null, if (heardSound(heard.second)) HEARD_IT else HEARD_NOTHING, answer.rate)
            else if (isWalk(format)) speakers(heard.first, heard.second, walkChannels(format))
                ?.let { Result(entry, answer.output, null, speakerSummary(it), answer.rate, speakers = it) }
                ?: Result(entry, answer.output, null, if (!heardSound(heard.second) && heard.second.any { it.loudness > 0f }) HEARD_NOTHING else words("avsync_not_every_flash"), answer.rate)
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
            ?: results.firstOrNull { !isPicture(it.format) && !isRepeat(it.format) && isTimed(it.format) }
        return Consistency(first?.measure?.soundLateMs, again?.measure?.soundLateMs)
    }

    fun signed(ms: Int): String = if (ms == 0) "0 ms" else "${if (ms > 0) "+" else "−"}${kotlin.math.abs(ms)} ms"
}
