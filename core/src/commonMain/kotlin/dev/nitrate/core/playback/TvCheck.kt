package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.joined
import kotlinx.serialization.Serializable

/** A TV and receiver check clip from the Companion plugin (`/Nitrate/TestClips`). */
@Serializable
data class CheckClip(
    val id: String,
    /** Its title in English (for reports and matching); shown as [titleWords]. */
    val title: String,
    /** "Picture" (does the TV switch to HDR?), "Sound" (does the receiver show the format?) or "Decode" (does it play here?). */
    val kind: String,
    /** [TvCheck.PICTURES] for pictures; "ac3", "eac3", "truehd", "dts", "pcm" for sound; [TvCheck.DECODE_FORMATS] for decoding; black level and film grain for looks. */
    val format: String,
    /** What to look for, in English; shown as [lookForWords]. */
    val lookFor: String,
    val contentType: String = "video/mp4",
    val size: Long = 0,
    /** Its title as the screen shows it (the Companion's code for it). */
    val titleWords: Words = Words.plain(title),
    /** What to look for, as the screen shows it. */
    val lookForWords: Words = Words.plain(lookFor),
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
    /** The clip's title in English (sorting, reports); on screen [shownTitle]. */
    val title: String,
    val atMs: Long,
    /** Sound: whether it went out untouched (bitstream) rather than decoded here. */
    val passthrough: Boolean? = null,
    /** Picture: the HDR the display reported at the time (Android), to tell "TV shows it though Android says no". */
    val displayHdr: Set<String>? = null,
    /** Sound: what a receiver on the network said it was playing, when it answered for the user ([dev.nitrate.core.receiver.ReceiverSignals]). */
    val receiver: String? = null,
    /** What the user's phone measured, in words, when it answered for the user ([PhoneWatch.answer]): "One grey measured 3.1 times the other: HDR". */
    val phone: Words? = null,
    /** Decode: the decoder that played it ("c2.android.av1.decoder", "nitrate.ffmpeg.h264"). */
    val decoder: String? = null,
    /** Decode: frames dropped while it played. */
    val dropped: Int? = null,
    /** Decode: the player's error when it couldn't play ("ERROR_CODE_DECODING_FAILED"). */
    val error: String? = null,
    /** Film motion: refresh-rate matching when it was measured; a measurement under another setting says nothing about this one. */
    val frameRateMatch: FrameRateMatch? = null,
    /** The clip's title as the screen shows it (the Companion's code for it); older results have none. */
    val titleWords: Words? = null,
) {
    /** The clip's title for the screen. */
    val shownTitle: Words get() = titleWords ?: Words.plain(title)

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
enum class CheckSource(val tag: Words) {
    /** The phone's camera or microphone, watching the TV check ([PhoneWatch]). */
    PHONE(words("tvcheck_measured_your_phone")),
    /** The person's own answer in the TV check, or their answer on Your setup ("My TV supports HDR"). */
    YOU(words("tvcheck_you_answered")),
    /** A receiver on the network said what it was playing ([dev.nitrate.core.receiver.ReceiverSignals]). */
    RECEIVER(words("tvcheck_reported_receiver")),
    /** What the box reads: Android's display and sound output, the HDMI report, the straight-in reading. */
    TV(words("tvcheck_read_from_tv")),
    /** The phone's audio sync check ([AvSync]). */
    PHONE_TIMED(words("tvcheck_timed_your_phone")),
    /** This device's own settings (refresh-rate matching, Formats). */
    SETTINGS(words("tvcheck_from_your_settings")),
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
    /** Which decoder, in a word ("hardware", "software", "Nitrate's decoder"), for summaries. */
    fun decoderShort(name: String): Words = when {
        name.startsWith("nitrate.ffmpeg") || name.startsWith("ffmpeg") -> words("tvcheck_kind_nitrate")
        name.startsWith("c2.android") || name.startsWith("OMX.google") -> words("tvcheck_short_software")
        else -> words("tvcheck_short_hardware")
    }

    fun decoderKind(name: String): Words = when {
        name.startsWith("nitrate.ffmpeg") || name.startsWith("ffmpeg") -> words("tvcheck_kind_nitrate")
        name.startsWith("c2.android") || name.startsWith("OMX.google") -> words("tvcheck_kind_software")
        else -> words("tvcheck_kind_hardware")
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
    fun said(s: SeenClip): Words? = s.phone ?: s.receiver?.let { Words.plain(it) }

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
    private fun showed(s: SeenClip, name: String): Words = when {
        s.phone != null && s.answer == Answer.YES -> words("tvcheck_your_phone_measured_tv", name)
        s.phone != null -> words("tvcheck_your_phone_measured_no", name)
        s.answer == Answer.YES -> words("tvcheck_tv_showed", name)
        else -> words("tvcheck_tv_did_not_show", name)
    }

    /** What the receiver showed of a sound clip, or with the phone listening, what it heard. */
    private fun receiverShowed(s: SeenClip): Words = when {
        s.phone != null && s.answer == Answer.NO -> words("tvcheck_your_phone_heard_nothing")
        s.answer == Answer.NO -> words("tvcheck_receiver_did_not_show")
        else -> words("tvcheck_receiver_showed")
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
                    add(TestAdvice(words("tvcheck_but_android_does_not", showed(s, name), name), SettingsChange.ForceAllow(id), words("tvcheck_set_always", name)))
                s.answer == Answer.YES && settings.overrides[id] == Override.NEVER ->
                    add(TestAdvice(words("tvcheck_but_set_server_converts", showed(s, name)), SettingsChange.ClearOverride(id), words("tvcheck_set_back_automatic", name)))
                s.answer == Answer.NO && settings.overrides[id] == Override.ALWAYS ->
                    add(TestAdvice(words("tvcheck_but_set_always_here", showed(s, name)), SettingsChange.ClearOverride(id), words("tvcheck_set_back_automatic", name)))
            }
        }
        // HDR10 shown but not HDR10+: those films play as HDR10 (nothing to change here; the TV or its HDR10+ mode).
        val shown = pictures.filter { it.answer == Answer.YES }.map { it.format }.toSet()
        if ("HDR10" in shown && pictures.any { it.format == "HDR10Plus" && it.answer == Answer.NO }) add(TestAdvice(
            words("tvcheck_tv_showed_hdr_but"),
        ))
        if (pictures.isNotEmpty() && pictures.none { it.answer == Answer.YES } && pictures.any { it.answer == Answer.NO }) add(TestAdvice(
            if (pictures.filter { it.answer == Answer.NO }.all { it.phone != null }) words("tvcheck_no_hdr_at_all_phone") else words("tvcheck_no_hdr_at_all"),
        ))
        val sounds = latest.values.filter { it.format !in PICTURES && it.format !in NOT_SOUND }
        // Not shown (or, with the phone listening, nothing heard) though it went out untouched: decode it here (or the server converts it), offered, never made.
        sounds.filter { it.answer == Answer.NO && it.passthrough == true }.forEach {
            val chosen = it.format in settings.decodeHere || settings.overrides[it.format] == Override.NEVER
            if (chosen) return@forEach
            val name = codecLabel(it.format)
            val (change, label) = if (caps.audio[it.format]?.decoder != null) SettingsChange.DecodeHere(it.format) to words("tvcheck_decode_here", name)
                else SettingsChange.ConvertHere(it.format) to words("tvcheck_server_converts", name)
            add(TestAdvice(
                listOf(
                    words("tvcheck_went_out_untouched_but", it.shownTitle, receiverShowed(it)),
                    if (change is SettingsChange.DecodeHere) words("tvcheck_or_decode_here") else words("tvcheck_or_server_converts"),
                ).joined(words("words_space")),
                change, label,
            ))
        }
        sounds.filter { it.passthrough == false && it.format in AudioPath.BITSTREAM_CODECS && it.format !in settings.decodeHere }.forEach {
            add(TestAdvice(words("tvcheck_was_decoded_here_rather", it.shownTitle)))
        }
        // Decoded sound not shown (PCM), or nothing heard at all: nothing to change here, the way to the receiver.
        sounds.filter { it.answer == Answer.NO && it.passthrough != true && (it.format !in AudioPath.BITSTREAM_CODECS || it.phone != null) }.forEach {
            add(TestAdvice(words("tvcheck_check_sound_goes_receiver", it.shownTitle, receiverShowed(it))))
        }
        decodeAdvice(answers.filter { it.format in DECODE_FORMATS }, settings)
        grainAdvice(latest[FILM_GRAIN], settings)
        // The black level: the box and the TV disagree about the colour range.
        latest[BLACK_LEVEL]?.takeIf { it.answer == Answer.NO }?.let {
            add(TestAdvice(
                listOfNotNull(
                    it.phone?.let { p -> words("tvcheck_black_level_wrong_phone", p) } ?: words("tvcheck_black_level_wrong"),
                    words("tvcheck_set_both_by_hand").takeIf { rgbRangeSelectable == false },
                ).joined(words("words_space")),
            ))
        }
        // Film motion (only a phone answers it): 3:2 judder, the display left at its own rate.
        filmMotion(seen, settings.frameRateMatch)?.takeIf { it.judders }?.let { m ->
            when {
                settings.frameRateMatch != FrameRateMatch.ALWAYS -> add(TestAdvice(
                    words("tvcheck_films_judder_here_measured"),
                    SettingsChange.MatchFrameRate(FrameRateMatch.ALWAYS), words("tvcheck_set_match_frame_rate"),
                ))
                // Set to Always since the phone measured it: only measuring again says whether it helped.
                m.stale -> add(TestAdvice(words("tvcheck_match_frame_rate_has")))
                else -> add(TestAdvice(
                    words("tvcheck_films_judder_though_match"),
                ))
            }
        }
    }

    private fun MutableList<TestAdvice>.grainAdvice(s: SeenClip?, settings: PlaybackSettings) {
        if (s == null || s.answer != Answer.NO || settings.overrides[AV1] == Override.NEVER) return
        add(TestAdvice(
            s.decoder?.let { words("tvcheck_grain_not_drawn_by", decoderKind(it)) } ?: words("tvcheck_grain_not_drawn"),
            SettingsChange.ConvertHere(AV1), words("tvcheck_server_converts_av"),
        ))
    }

    private fun MutableList<TestAdvice>.decodeAdvice(decodes: List<SeenClip>, settings: PlaybackSettings) {
        for (s in decodes.sortedBy { it.format }) {
            val failed = if (s.error != null) words("tvcheck_did_not_play_here", s.shownTitle) else words("tvcheck_stuttered_here", s.shownTitle)
            when (s.format) {
                AV1, VP9, MP2 -> when {
                    s.answer == Answer.NO && settings.overrides[s.format] != Override.NEVER ->
                        add(TestAdvice(failed, SettingsChange.ConvertHere(s.format), words("tvcheck_server_converts", s.shownTitle)))
                    s.answer == Answer.YES && settings.overrides[s.format] == Override.NEVER ->
                        add(TestAdvice(words("tvcheck_played_here_but_set", s.shownTitle), SettingsChange.ClearOverride(s.format), words("tvcheck_set_back_automatic", s.shownTitle)))
                }
                H264_10BIT -> if (s.answer == Answer.NO && "h264" !in settings.eightBitOnly)
                    add(TestAdvice(failed, SettingsChange.EightBitOnly("h264"), words("tvcheck_convert_bit_h")))
                H264_422 -> when {
                    s.answer == Answer.NO && settings.overrides[CapabilityRules.H264_422] != Override.NEVER ->
                        add(TestAdvice(failed, SettingsChange.ConvertHere(CapabilityRules.H264_422), words("tvcheck_convert_422")))
                    s.answer == Answer.YES && settings.overrides[CapabilityRules.H264_422] == Override.NEVER ->
                        add(TestAdvice(words("tvcheck_played_here_but_set", s.shownTitle), SettingsChange.ClearOverride(CapabilityRules.H264_422), words("tvcheck_set_back_automatic", s.shownTitle)))
                }
                INTERLACED -> if (s.answer == Answer.NO && !settings.deinterlaceOnServer)
                    add(TestAdvice(words("tvcheck_looked_combed_here", s.shownTitle), SettingsChange.DeinterlaceOnServer, words("tvcheck_server_deinterlaces")))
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
    fun quoted(seen: Map<String, SeenClip>, hdr: String?, audioCodec: String?, film: Boolean = false, frameRateMatch: FrameRateMatch? = null): List<Words> = buildList {
        val latest = byFormat(seen)
        hdr?.let { f -> latest[f]?.let { s ->
            val name = s.title.substringBefore(" ·")
            add(when {
                s.phone != null -> if (s.answer == Answer.YES) words("tvcheck_shown_phone", name, s.phone) else words("tvcheck_not_shown_phone", name, s.phone)
                s.answer == Answer.YES -> words("tvcheck_you_saw_tv_show", name)
                s.answer == Answer.NO -> words("tvcheck_tv_did_not_show_2", name)
                else -> words("tvcheck_not_sure_tv_check", name)
            })
        } }
        audioCodec?.let { c -> latest[c]?.takeIf { c !in NOT_SOUND }?.let { s ->
            add(when {
                s.phone != null && s.answer == Answer.NO -> words("tvcheck_your_phone_heard_nothing_2", s.shownTitle)
                s.answer == Answer.YES -> s.receiver?.let { r -> words("tvcheck_receiver_showed_reported", s.shownTitle, r) } ?: words("tvcheck_receiver_showed_check", s.shownTitle)
                s.answer == Answer.NO -> words("tvcheck_receiver_did_not_show_2", s.shownTitle)
                else -> words("tvcheck_not_sure_what_receiver", s.shownTitle)
            })
        } }
        if (film) frameRateMatch?.let { now -> filmMotion(seen, now) }?.let { m ->
            val how = m.seen.phone ?: m.seen.shownTitle
            add(when {
                m.stale && m.judders -> words("tvcheck_film_juddered_then", how, m.seen.frameRateMatch?.label ?: "", frameRateMatch.label)
                m.stale -> words("tvcheck_film_even_then", how, m.seen.frameRateMatch?.label ?: "", frameRateMatch.label)
                m.judders -> words("tvcheck_film_juddered", how)
                else -> words("tvcheck_film_even", how)
            })
        }
    }
}
