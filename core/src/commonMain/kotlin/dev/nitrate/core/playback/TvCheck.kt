package dev.nitrate.core.playback

import kotlinx.serialization.Serializable

/** A TV and receiver check clip from the Companion plugin (`/Nitrate/TestClips`). */
@Serializable
data class CheckClip(
    val id: String,
    val title: String,
    /** "Picture" (does the TV switch to HDR?), "Sound" (does the receiver show the format?) or "Decode" (does it play here?). */
    val kind: String,
    /** [TvCheck.PICTURES] for pictures; "ac3", "eac3", "truehd", "dts", "pcm" for sound; [TvCheck.DECODE_FORMATS] for decoding; black level and film grain for looks. */
    val format: String,
    val lookFor: String,
    val contentType: String = "video/mp4",
    val size: Long = 0,
) {
    val isPicture: Boolean get() = kind.equals("Picture", ignoreCase = true)
    val isDecode: Boolean get() = kind.equals("Decode", ignoreCase = true)
    /** How the picture looks (the black level): asked, like a picture, but about what's seen rather than a switch. */
    val isLook: Boolean get() = kind.equals("Look", ignoreCase = true)
}

/** What the user saw for one check clip, and what the device measured while it played. */
@Serializable
data class SeenClip(
    val answer: Answer,
    val format: String,
    val title: String,
    val atMs: Long,
    /** Sound: whether it went out untouched (bitstream) rather than decoded here. */
    val passthrough: Boolean? = null,
    /** Picture: the HDR the display reported at the time (Android), to tell "TV shows it though Android says no". */
    val displayHdr: Set<String>? = null,
    /** Sound: what a receiver on the network said it was playing, when it answered for the user ([dev.nitrate.core.receiver.ReceiverSignals]). */
    val receiver: String? = null,
    /** What the user's phone measured, in words, when it answered for the user ([PhoneWatch.answer]): "One grey measured 3.1 times the other: HDR". */
    val phone: String? = null,
    /** Decode: the decoder that played it ("c2.android.av1.decoder", "nitrate.ffmpeg.h264"). */
    val decoder: String? = null,
    /** Decode: frames dropped while it played. */
    val dropped: Int? = null,
    /** Decode: the player's error when it couldn't play ("ERROR_CODE_DECODING_FAILED"). */
    val error: String? = null,
    /** Film motion: refresh-rate matching when it was measured; a measurement under another setting says nothing about this one. */
    val frameRateMatch: FrameRateMatch? = null,
) {
    /** Who answered: the phone (its words in [phone]), a receiver on the network ([receiver]), else the person. */
    val source: CheckSource get() = when {
        phone != null -> CheckSource.PHONE
        receiver != null -> CheckSource.RECEIVER
        else -> CheckSource.YOU
    }
}

/**
 * Where a TV check answer, or a Your setup line ([YourSetup.Verdict.source]), came from: its short
 * tag ([tag]) on every page that shows it, so a line measured by the phone reads differently from
 * one the person answered or one read from the TV.
 */
enum class CheckSource(val tag: String) {
    /** The phone's camera or microphone, watching the TV check ([PhoneWatch]). */
    PHONE("measured by your phone"),
    /** The person's own answer in the TV check, or their answer on Your setup ("My TV supports HDR"). */
    YOU("you answered"),
    /** A receiver on the network said what it was playing ([dev.nitrate.core.receiver.ReceiverSignals]). */
    RECEIVER("reported by the receiver"),
    /** What the box reads: Android's display and sound output, the HDMI report, the straight-in reading. */
    TV("read from the TV"),
    /** The phone's audio sync check ([AvSync]). */
    PHONE_TIMED("timed by your phone"),
    /** This device's own settings (refresh-rate matching, Formats). */
    SETTINGS("from your settings"),
}

/**
 * The TV and receiver check (Settings → Tools): the plugin's clips played one by one, the user
 * saying what the TV or receiver showed. Kept in [DeviceCheck.seen]; quoted by How it plays and
 * turned into settings to change ([advice]).
 */
object TvCheck {
    /** The decode clips' formats: does this device play them, and smoothly? */
    val DECODE_FORMATS = setOf(AV1, VP9, H264_10BIT, H264_422, INTERLACED, MP2)
    const val AV1 = "av1"
    const val VP9 = "vp9"
    const val H264_10BIT = "h264-10bit"
    const val H264_422 = "h264-422"
    const val INTERLACED = "interlaced"
    const val MP2 = "mp2"

    /** The black-level clip's format ([CheckClip.isLook]). */
    const val BLACK_LEVEL = "blacklevel"

    /** The film-grain clip's format ([CheckClip.isLook]): AV1 that carries its grain as instructions for the decoder to draw. */
    const val FILM_GRAIN = "grain"

    /**
     * The phone-watched clips' formats ([PhoneWatch]): "peaks:HDR10"/"peaks:HLG" (HDR highlights,
     * answering the HDR10 and HLG questions), the black steps (answering the black level's), and
     * film motion (its own question: did the display match the film's rate?).
     */
    const val PEAKS_PREFIX = "peaks:"
    const val BLACK_STEPS = "blacksteps"
    const val CADENCE = "cadence"

    /** The picture clips' formats: does the TV switch to them? */
    val PICTURES = setOf("HDR10", "HDR10Plus", "HLG", "DOVI")

    /** A picture format's name in sentences. */
    fun pictureName(format: String): String = when (format) {
        "DOVI" -> "Dolby Vision"
        "HDR10Plus" -> "HDR10+"
        else -> format
    }

    /** Formats that are neither HDR nor sound: what's decoded here, and how the picture looks. */
    private val NOT_SOUND = DECODE_FORMATS + BLACK_LEVEL + FILM_GRAIN + BLACK_STEPS + CADENCE

    /** A decode clip that played to its end: it played (Yes) unless more than 1 frame in 20 was dropped (it stuttered). */
    fun decoded(rendered: Int, dropped: Int): Answer = if (dropped > 0 && dropped * 20 > rendered + dropped) Answer.NO else Answer.YES

    /** Who decoded it, in words: the device's hardware, its software, or Nitrate's own decoder. */
    fun decoderKind(name: String): String = when {
        name.startsWith("nitrate.ffmpeg") || name.startsWith("ffmpeg") -> "Nitrate's decoder"
        name.startsWith("c2.android") || name.startsWith("OMX.google") -> "software"
        else -> "hardware"
    }

    /** The question a clip's [format] answers: a phone stand-in's ("peaks:HDR10" → "HDR10", the black steps → the black level), else its own. */
    fun question(format: String): String = when {
        format.startsWith(PEAKS_PREFIX) -> format.removePrefix(PEAKS_PREFIX)
        format == BLACK_STEPS -> BLACK_LEVEL
        else -> format
    }

    /**
     * Each question's latest answer, by question (clip id; a phone stand-in kept under its own id
     * counts for the question it answers, [PhoneWatch.answers], its format read as the question's):
     * a person's answer and the phone's for the same question never both count, the later one does,
     * whoever gave it ([SeenClip.source] says which). Every reader of [DeviceCheck.seen] goes through this.
     */
    fun answers(seen: Map<String, SeenClip>): Map<String, SeenClip> =
        seen.entries.groupBy { PhoneWatch.answers(it.key) ?: it.key }
            .mapValues { (_, e) -> e.maxBy { it.value.atMs }.value.let { a -> question(a.format).let { q -> if (q == a.format) a else a.copy(format = q) } } }

    /** The latest answer for each format (two Dolby Vision clips: the later), from [answers]. */
    fun byFormat(seen: Map<String, SeenClip>): Map<String, SeenClip> =
        answers(seen).values.groupBy { it.format }.mapValues { (_, v) -> v.maxBy { it.atMs } }

    /** The answer's own words where something answered for the person: the phone's, else the receiver's. */
    fun said(s: SeenClip): String? = s.phone ?: s.receiver

    /**
     * What the phone measured of film motion ([CADENCE]), and whether it still holds: measured under
     * another refresh-rate matching than [now], it says nothing about this one ([stale]).
     */
    data class FilmMotion(val seen: SeenClip, val judders: Boolean, val stale: Boolean)

    fun filmMotion(seen: Map<String, SeenClip>, now: FrameRateMatch): FilmMotion? {
        val s = byFormat(seen)[CADENCE]?.takeIf { it.answer != Answer.UNSURE } ?: return null
        return FilmMotion(s, s.answer == Answer.NO, s.frameRateMatch != null && s.frameRateMatch != now)
    }

    /** "The TV showed HDR10", or with the phone's camera, "Your phone measured HDR10 on the TV". */
    private fun showed(s: SeenClip, name: String): String = when {
        s.phone != null && s.answer == Answer.YES -> "Your phone measured $name on the TV"
        s.phone != null -> "Your phone measured no $name on the TV"
        s.answer == Answer.YES -> "The TV showed $name"
        else -> "The TV did not show $name"
    }

    /** What the receiver showed of a sound clip, or with the phone listening, what it heard. */
    private fun receiverShowed(s: SeenClip): String = when {
        s.phone != null && s.answer == Answer.NO -> "your phone heard nothing from the receiver"
        s.answer == Answer.NO -> "the receiver did not show it"
        else -> "the receiver showed it"
    }

    /** Settings to change after the check, and advice for what no setting fixes; the same for a phone's answer as a person's. */
    fun advice(seen: Map<String, SeenClip>, caps: DeviceCapabilities, settings: PlaybackSettings, rgbRangeSelectable: Boolean? = null): List<TestAdvice> = buildList {
        val answers = answers(seen).values
        val latest = byFormat(seen)
        val pictures = latest.values.filter { it.format in PICTURES }
        for (s in pictures.sortedBy { it.format }) {
            val id = PlaybackSettings.hdrId(s.format)
            val name = pictureName(s.format)
            when {
                s.answer == Answer.YES && s.format !in caps.hdr && settings.overrides[id] != Override.ALWAYS ->
                    add(TestAdvice("${showed(s, name)}, but Android does not report it on this display: let the server send $name as it is.", SettingsChange.ForceAllow(id), "Set $name to Always"))
                s.answer == Answer.YES && settings.overrides[id] == Override.NEVER ->
                    add(TestAdvice("${showed(s, name)}, but it is set to Server converts here.", SettingsChange.ClearOverride(id), "Set $name back to Automatic"))
                s.answer == Answer.NO && settings.overrides[id] == Override.ALWAYS ->
                    add(TestAdvice("${showed(s, name)}, but it is set to Always here: the device has to convert it to SDR itself.", SettingsChange.ClearOverride(id), "Set $name back to Automatic"))
            }
        }
        // HDR10 shown but not HDR10+: those films play as HDR10 (nothing to change here; the TV or its HDR10+ mode).
        val shown = pictures.filter { it.answer == Answer.YES }.map { it.format }.toSet()
        if ("HDR10" in shown && pictures.any { it.format == "HDR10Plus" && it.answer == Answer.NO }) add(TestAdvice(
            "The TV showed HDR10 but not HDR10+: HDR10+ films play as HDR10 here. If the TV has HDR10+, check that its HDR10+ (or dynamic tone mapping) setting is on for this input.",
        ))
        if (pictures.isNotEmpty() && pictures.none { it.answer == Answer.YES } && pictures.any { it.answer == Answer.NO }) add(TestAdvice(
            "The TV showed no HDR at all" + (if (pictures.filter { it.answer == Answer.NO }.all { it.phone != null }) " (measured by your phone)" else "") +
                ". Check the receiver's 4K signal setting (Enhanced on Denon), the TV's enhanced/deep-colour mode for that input, an 18 Gbps cable, and the device's display settings (Dynamic range: Adaptive).",
        ))
        val sounds = latest.values.filter { it.format !in PICTURES && it.format !in NOT_SOUND }
        // Not shown (or, with the phone listening, nothing heard) though it went out untouched: decode it here (or the server converts it), offered, never made.
        sounds.filter { it.answer == Answer.NO && it.passthrough == true }.forEach {
            val chosen = it.format in settings.decodeHere || settings.overrides[it.format] == Override.NEVER
            if (chosen) return@forEach
            val name = codecLabel(it.format)
            val (change, label) = if (caps.audio[it.format]?.decoder != null) SettingsChange.DecodeHere(it.format) to "Decode $name here"
                else SettingsChange.ConvertHere(it.format) to "Server converts $name"
            add(TestAdvice(
                "${it.title} went out untouched, but ${receiverShowed(it)}: check the receiver's input decode mode (Auto) and that it is the receiver, not the TV, playing the audio. " +
                    if (change is SettingsChange.DecodeHere) "Or decode it here and send it on as PCM." else "Or have the server convert it.",
                change, label,
            ))
        }
        sounds.filter { it.passthrough == false && it.format in AudioPath.BITSTREAM_CODECS && it.format !in settings.decodeHere }.forEach {
            add(TestAdvice("${it.title} was decoded here rather than sent untouched: the output does not accept it (on a Fire TV: Display & Sounds → Audio → Surround Sound: Best available)."))
        }
        // Decoded sound not shown (PCM), or nothing heard at all: nothing to change here, the way to the receiver.
        sounds.filter { it.answer == Answer.NO && it.passthrough != true && (it.format !in AudioPath.BITSTREAM_CODECS || it.phone != null) }.forEach {
            add(TestAdvice("${it.title}: ${receiverShowed(it)}. Check that the sound goes to the receiver (its input, and the TV's sound output if it is connected through the TV)."))
        }
        decodeAdvice(answers.filter { it.format in DECODE_FORMATS }, settings)
        grainAdvice(latest[FILM_GRAIN], settings)
        // The black level: the box and the TV disagree about the colour range.
        latest[BLACK_LEVEL]?.takeIf { it.answer == Answer.NO }?.let {
            add(TestAdvice(
                (it.phone?.let { p -> "The black level looked wrong (your phone: ${p.replaceFirstChar { c -> c.lowercase() }})" } ?: "The black level looked wrong") +
                    ": the box and the TV disagree about the colour range. Set the box's colour range to Auto or Limited, and the TV's HDMI black level to Auto (Low on some TVs)." +
                    if (rgbRangeSelectable == false) " The TV does not follow the box's choice by itself: set both by hand." else "",
            ))
        }
        // Film motion (only a phone answers it): 3:2 judder, the display left at its own rate.
        filmMotion(seen, settings.frameRateMatch)?.takeIf { it.judders }?.let { m ->
            when {
                settings.frameRateMatch != FrameRateMatch.ALWAYS -> add(TestAdvice(
                    "Films judder here (measured by your phone): the display stays at its own rate. Match frame rate switches it to each film's.",
                    SettingsChange.MatchFrameRate(FrameRateMatch.ALWAYS), "Set Match frame rate to Always",
                ))
                // Set to Always since the phone measured it: only measuring again says whether it helped.
                m.stale -> add(TestAdvice("Match frame rate has been set to Always since your phone measured judder: check film motion with your phone again."))
                else -> add(TestAdvice(
                    "Films judder though Match frame rate is Always (measured by your phone): the TV may not take 24 Hz from this input, or its motion setting adds judder.",
                ))
            }
        }
    }

    private fun MutableList<TestAdvice>.grainAdvice(s: SeenClip?, settings: PlaybackSettings) {
        if (s == null || s.answer != Answer.NO || settings.overrides[AV1] == Override.NEVER) return
        val who = s.decoder?.let { " (${decoderKind(it)} decoder)" }.orEmpty()
        add(TestAdvice(
            "AV1's film grain is not drawn here$who: AV1 films look smoother than they were made. The server can convert AV1 instead (with the grain in the picture), at the cost of converting.",
            SettingsChange.ConvertHere(AV1), "Server converts AV1",
        ))
    }

    private fun MutableList<TestAdvice>.decodeAdvice(decodes: List<SeenClip>, settings: PlaybackSettings) {
        for (s in decodes.sortedBy { it.format }) {
            val how = if (s.error != null) "did not play" else "stuttered"
            when (s.format) {
                AV1, VP9, MP2 -> when {
                    s.answer == Answer.NO && settings.overrides[s.format] != Override.NEVER ->
                        add(TestAdvice("${s.title} $how here.", SettingsChange.ConvertHere(s.format), "Server converts ${s.title.substringBefore(" (")}"))
                    s.answer == Answer.YES && settings.overrides[s.format] == Override.NEVER ->
                        add(TestAdvice("${s.title} played here, but it is set to Server converts.", SettingsChange.ClearOverride(s.format), "Set ${s.title.substringBefore(" (")} back to Automatic"))
                }
                H264_10BIT -> if (s.answer == Answer.NO && "h264" !in settings.eightBitOnly)
                    add(TestAdvice("${s.title} $how here.", SettingsChange.EightBitOnly("h264"), "Convert 10-bit H.264"))
                H264_422 -> if (s.answer == Answer.NO)
                    add(TestAdvice("${s.title} $how here: for files like it (from some cameras), use Convert this time in the playback fixer."))
                INTERLACED -> if (s.answer == Answer.NO && !settings.deinterlaceOnServer)
                    add(TestAdvice("${s.title} looked combed here.", SettingsChange.DeinterlaceOnServer, "Server deinterlaces"))
            }
        }
    }

    /** The TV showed one of the HDR or Dolby Vision clips, as the person answered or the phone measured (the latest answer for each). */
    fun showedHdr(seen: Map<String, SeenClip>): Boolean =
        answers(seen).values.any { it.format in PICTURES && it.answer == Answer.YES }

    /**
     * What the check says about a file of [hdr] ("HDR10", "DOVI", "HLG") and [audioCodec], for How
     * it plays, quoting the phone where it measured; [film]: a film at 23.976 or 24 fps, for what the
     * phone measured of film motion under [frameRateMatch].
     */
    fun quoted(seen: Map<String, SeenClip>, hdr: String?, audioCodec: String?, film: Boolean = false, frameRateMatch: FrameRateMatch? = null): List<String> = buildList {
        val latest = byFormat(seen)
        hdr?.let { f -> latest[f]?.let { s ->
            val name = s.title.substringBefore(" ·")
            add(when {
                s.phone != null -> "$name: ${if (s.answer == Answer.YES) "shown" else "not shown"}, measured by your phone in the TV check (${s.phone})"
                s.answer == Answer.YES -> "You saw the TV show $name in the TV check"
                s.answer == Answer.NO -> "The TV did not show $name in the TV check"
                else -> "$name: not sure in the TV check"
            })
        } }
        audioCodec?.let { c -> latest[c]?.takeIf { c !in NOT_SOUND }?.let { s ->
            add(when {
                s.phone != null && s.answer == Answer.NO -> "${s.title}: your phone heard nothing from the receiver in the check"
                s.answer == Answer.YES -> "The receiver showed ${s.title} in the check" + (s.receiver?.let { r -> " (it reported $r)" } ?: "")
                s.answer == Answer.NO -> "The receiver did not show ${s.title} in the check"
                else -> "${s.title}: not sure what the receiver showed"
            })
        } }
        if (film) frameRateMatch?.let { now -> filmMotion(seen, now) }?.let { m ->
            add(
                (if (m.judders) "Film motion juddered" else "Film motion was even") + ", measured by your phone in the TV check (${m.seen.phone ?: m.seen.title})" +
                    (if (m.stale) " with Match frame rate ${m.seen.frameRateMatch?.label}; it is ${frameRateMatch?.label} now" else ""),
            )
        }
    }
}
