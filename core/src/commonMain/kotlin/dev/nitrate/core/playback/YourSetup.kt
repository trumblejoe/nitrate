package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.isBlank
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.listed
import kotlinx.serialization.Serializable

/**
 * What the screen offered when the box was plugged straight into the TV, taken in the guided test
 * ([YourSetup], "Test straight into the TV") once the box had read the TV afresh: the one reading
 * that tells "this TV takes no HDR from devices" from "something between drops it". Device-only.
 */
@Serializable
data class StraightInReading(val hdr: List<String>, val atMs: Long, val sound: List<String> = emptyList())

/**
 * "Your setup": three plain verdicts, picture, HDR and sound, each with the evidence it rests on and
 * what to do next, worked out from what the box reads live (the screen's modes and HDR kinds, the
 * sound formats the output takes), how it's wired, and what the person said or tested (does the TV
 * do HDR, the straight-in reading). It says "Not sure" where it can't tell, with the test that
 * would settle it, and never guesses. The detail pages stay behind it ("Look closer").
 */
object YourSetup {
    enum class Area(val title: Words) { PICTURE(words("setup_area_picture")), FILM(words("setup_area_film")), HDR(words("setup_area_hdr")), BLACK_LEVEL(words("setup_area_black")), SOUND(words("setup_area_sound")), SPEAKERS(words("setup_area_speakers")), LIP_SYNC(words("setup_area_lip_sync")) }
    enum class State { GOOD, FIX, NOT_SURE }

    /** What the person can do from a verdict. */
    enum class Action(val label: Words) {
        TV_DOES_HDR(words("setup_tv_does_hdr")),
        TV_NO_HDR(words("setup_tv_no_hdr")),
        TEST_STRAIGHT_IN(words("setup_test_straight_in")),
        GUIDE(words("setup_guide")),
        MATCH_RATE(words("setup_match_rate")),
        USE_SPEAKERS(words("setup_use_speakers")),
    }

    /** A settings change a verdict offers (the same change the TV check's advice offers), made only when pressed. */
    data class Offer(val change: SettingsChange, val label: Words)

    data class Verdict(
        val area: Area,
        val state: State,
        val headline: Words,
        val evidence: Words,
        val actions: List<Action> = emptyList(),
        /** Where it came from: its tag ends the evidence line ([evidenceLine]); null where nothing was read ("Not known on this box"). */
        val source: CheckSource? = null,
        /** Settings changes it offers ([Offer]): pressed, `update { offer.change.apply(it) }`. */
        val offers: List<Offer> = emptyList(),
        /** The headline already says where it came from ("… (measured by your phone)"). */
        val sourceInHeadline: Boolean = false,
    ) {
        /** "✓", "⚠" or "?": the mark beside the headline. */
        val mark: String get() = when (state) { State.GOOD -> "✓"; State.FIX -> "⚠"; State.NOT_SURE -> "?" }

        /** The evidence with where it came from: "… · measured by your phone" (not again where the headline says it). */
        val evidenceLine: Words get() = source?.takeIf { !sourceInHeadline }?.let { listOf(evidence, it.tag).joined() } ?: evidence

        /** The headline with where it came from, for lists that show no evidence (the Checkup's card, the setup's Done step). */
        val brief: Words get() = source?.takeIf { !sourceInHeadline }?.let { words("setup_brief", headline, it.tag) } ?: headline
    }

    private const val UHD = 2160

    /**
     * Every verdict, in the page's order: picture, film motion, HDR, black level (once the TV check
     * answered it), sound, then speakers and lip sync where there's something to say (the HDMI
     * report's speakers; an output to time). Each says where it came from ([Verdict.source]).
     */
    fun verdicts(
        display: DisplaySeen?, output: SoundOutput?, settings: PlaybackSettings, report: EdidFacts? = null, dateOf: (Long) -> String = { "" }, computer: Boolean = false,
        /** This device's decoders, for what a sound that didn't reach the receiver offers (decode it here, else the server converts it); null: no such offers. */
        caps: DeviceCapabilities? = null,
    ): List<Verdict> =
        if (computer) computerVerdicts(display, output, settings, report, dateOf, caps)
        else listOfNotNull(picture(display, settings), film(display, settings), hdr(display, settings, dateOf), blackLevel(settings), sound(output, settings, caps), speakers(report, output, settings), lipSync(output, settings, report, dateOf))

    /**
     * On a computer: the display's HDMI report answers what a TV box asks of Android. No film-rate
     * line (it doesn't switch refresh rates) and no straight-in test (it's plugged straight in); HDR
     * also needs the system's own HDR switch, which the report can't see.
     */
    private fun computerVerdicts(display: DisplaySeen?, output: SoundOutput?, settings: PlaybackSettings, report: EdidFacts?, dateOf: (Long) -> String, caps: DeviceCapabilities?): List<Verdict> {
        val hdr = hdr(display, settings, dateOf).let { v ->
            when (v.state) {
                State.GOOD -> v.copy(headline = words("setup_display_takes_hdr"), evidence = listOf(v.evidence, words("setup_windows_use_hdr")).joined())
                else -> if (display?.hdr?.isEmpty() == true) Verdict(Area.HDR, State.GOOD, words("setup_display_no_hdr"), words("setup_hdmi_lists_none"), source = CheckSource.TV) else v.copy(actions = v.actions - Action.TEST_STRAIGHT_IN - Action.GUIDE)
            }
        }
        val picture = picture(display, settings.copy(wiring = null)).let { it.copy(actions = it.actions - Action.TEST_STRAIGHT_IN - Action.GUIDE) }
        return listOfNotNull(picture, hdr, blackLevel(settings), sound(output, settings, caps).let { it.copy(actions = it.actions - Action.GUIDE) }, speakers(report, output, settings), lipSync(output, settings, report, dateOf))
    }

    /** The TV check's answers, by format: the latest of each, the person's or the phone's ([TvCheck.byFormat]). */
    private fun checked(settings: PlaybackSettings): Map<String, SeenClip> = TvCheck.byFormat(settings.deviceCheck?.seen.orEmpty())

    /** Where several answers came from: the latest one's source (a later answer wins, whoever gave it). */
    private fun sourceOf(answers: List<SeenClip>): CheckSource? = answers.maxByOrNull { it.atMs }?.source

    /** An answer's words where something answered for the person: "HDR10: The two greys measured nearly alike…". */
    private fun quote(s: SeenClip, name: String): Words? = TvCheck.said(s)?.let { words("setup_quote", name, it) }

    /** Android's HDR name ("Dolby Vision") as the TV check's ("DOVI"). */
    private fun checkId(name: String) = when (name) { "Dolby Vision" -> "DOVI"; "HDR10+" -> "HDR10Plus"; else -> name }

    /**
     * Films at their own rate. What the phone measured of the film motion clip ([TvCheck.filmMotion])
     * outranks what the screen's modes and the setting suggest: judder measured is a fix (Match frame
     * rate Always offered, never set by itself), even motion is good. A measurement under another
     * refresh-rate matching than now says nothing about this one: then the screen's modes, and a
     * word that it wasn't measured since. Without a measurement, the screen's 24 Hz mode and the
     * setting; null when the box can't tell either.
     */
    fun film(display: DisplaySeen?, settings: PlaybackSettings): Verdict? {
        val match = settings.frameRateMatch
        val measured = TvCheck.filmMotion(settings.deviceCheck?.seen.orEmpty(), match)
        val words: Any = measured?.seen?.phone ?: words("setup_film_measured")
        if (measured != null && !measured.stale) return when {
            !measured.judders -> Verdict(Area.FILM, State.GOOD, words("setup_films_own_rate_phone"), words("setup_measured_matching", words, match.label), source = CheckSource.PHONE, sourceInHeadline = true)
            match != FrameRateMatch.ALWAYS -> Verdict(
                Area.FILM, State.FIX, words("setup_films_judder_phone"), words("setup_measured_matching", words, match.label),
                source = CheckSource.PHONE, offers = listOf(Offer(SettingsChange.MatchFrameRate(FrameRateMatch.ALWAYS), words("setup_set_match_always"))), sourceInHeadline = true,
            )
            else -> Verdict(
                Area.FILM, State.FIX, words("setup_films_judder_phone"),
                words("setup_judder_even_always", words),
                source = CheckSource.PHONE, sourceInHeadline = true,
            )
        }
        val base = screenFilm(display, settings)
        if (measured == null) return base
        // Measured under another setting: the screen's verdict, said to be unmeasured since.
        val then = if (measured.judders) words("setup_phone_measured_judder", (measured.seen.frameRateMatch?.label ?: Words.NONE), match.label) else words("setup_phone_measured_even", (measured.seen.frameRateMatch?.label ?: Words.NONE), match.label)
        return when {
            measured.judders && match == FrameRateMatch.ALWAYS || base == null -> Verdict(
                Area.FILM, State.NOT_SURE, words("setup_not_measured_since"), listOf(then, words("setup_check_film_again")).joined(), source = CheckSource.PHONE,
                offers = if (measured.judders && match != FrameRateMatch.ALWAYS) listOf(Offer(SettingsChange.MatchFrameRate(FrameRateMatch.ALWAYS), words("setup_set_match_always"))) else emptyList(),
            )
            else -> base.copy(evidence = listOf(base.evidence, then).joined())
        }
    }

    /** Films by the screen's 24 Hz mode and refresh-rate matching alone. */
    private fun screenFilm(display: DisplaySeen?, settings: PlaybackSettings): Verdict? {
        val takes24 = display?.filmRate ?: return null
        return when {
            takes24 && settings.frameRateMatch != FrameRateMatch.OFF -> Verdict(Area.FILM, State.GOOD, words("setup_films_own_24"), words("setup_screen_24_matching", settings.frameRateMatch.label), source = CheckSource.TV)
            takes24 -> Verdict(Area.FILM, State.FIX, words("setup_films_60_judder"), words("setup_screen_24_off"), listOf(Action.MATCH_RATE), source = CheckSource.SETTINGS)
            else -> Verdict(Area.FILM, State.GOOD, words("setup_films_60_limit"), words("setup_screen_no_24"), source = CheckSource.TV)
        }
    }

    /**
     * The black level, from the TV check (the person's answer, or the phone's black steps, whichever
     * came later): right, or the box and the TV disagreeing about the colour range. Null before it's checked.
     */
    fun blackLevel(settings: PlaybackSettings): Verdict? {
        val s = checked(settings)[TvCheck.BLACK_LEVEL]?.takeIf { it.answer != Answer.UNSURE } ?: return null
        val words = TvCheck.said(s)?.let { Words.of(it) }
        return if (s.answer == Answer.YES) Verdict(
            Area.BLACK_LEVEL, State.GOOD, words("setup_blacks_right"),
            words ?: words("setup_every_bar_showed"), source = s.source,
        ) else Verdict(
            Area.BLACK_LEVEL, State.FIX, words("setup_blacks_wrong"),
            listOfNotNull(words, words("setup_set_colour_range")).joined(),
            source = s.source,
        )
    }

    /** The speakers the receiver's HDMI report lists, against the ones set here. Null without a report that lists them. */
    fun speakers(report: EdidFacts?, output: SoundOutput?, settings: PlaybackSettings): Verdict? {
        val listed = report?.speakerLayout ?: return null
        val out = output ?: return null
        val chosen = settings.speakerLayouts[out.key]
        return when {
            chosen == null -> Verdict(Area.SPEAKERS, State.FIX, words("setup_receiver_lists_not_set", listed.label), words("setup_from_hdmi_report", report.speakers.joinToString(" ")), listOf(Action.USE_SPEAKERS), source = CheckSource.TV)
            chosen == listed -> Verdict(Area.SPEAKERS, State.GOOD, words("setup_as_receiver_lists", listed.label), words("setup_from_hdmi_report", report.speakers.joinToString(" ")), source = CheckSource.TV)
            else -> Verdict(Area.SPEAKERS, State.NOT_SURE, words("setup_you_chose_receiver_lists", chosen.label, listed.label), words("setup_from_hdmi_report", report.speakers.joinToString(" ")), listOf(Action.USE_SPEAKERS), source = CheckSource.TV)
        }
    }

    /** Sound against picture for this output: timed by the phone here, a starting point, or not yet. */
    fun lipSync(output: SoundOutput?, settings: PlaybackSettings, report: EdidFacts? = null, dateOf: (Long) -> String = { "" }): Verdict? {
        val out = output ?: return null
        val m = settings.measuredSync[AvSync.deviceKey(out.key, settings.tunneling)] ?: settings.measuredSync[out.key]
        val date = m?.atMs?.takeIf { it > 0 }?.let(dateOf)?.takeIf { it.isNotBlank() }
        val latency = report?.let { r -> listOfNotNull(r.videoLatencyMs?.let { words("setup_latency_picture", it) }, r.audioLatencyMs?.let { words("setup_latency_audio", it) }).takeIf { it.isNotEmpty() }?.joined(words("words_comma")) }
        return when {
            m?.byPhone == true -> Verdict(Area.LIP_SYNC, State.GOOD, date?.let { words("setup_timed_by_phone_on", it) } ?: words("setup_timed_by_phone"),
                m.label.takeUnless { it.isBlank }?.let { words("setup_kept_together_for", it) } ?: words("setup_kept_together"), source = CheckSource.PHONE_TIMED)
            m != null || latency != null -> Verdict(Area.LIP_SYNC, State.NOT_SURE, words("setup_starting_point"), listOf(latency ?: words("setup_hdmi_delays"), words("setup_sync_check_times_this")).joined(), source = CheckSource.TV)
            else -> Verdict(Area.LIP_SYNC, State.NOT_SURE, words("setup_not_timed"), words("setup_sync_check_times"))
        }
    }

    private fun mode(w: Int, h: Int, hz: Float) = if (h >= UHD) words("setup_mode_4k", kotlin.math.round(hz).toInt()) else words("setup_mode_p", h, kotlin.math.round(hz).toInt())

    fun picture(display: DisplaySeen?, settings: PlaybackSettings): Verdict {
        if (display == null) return Verdict(Area.PICTURE, State.NOT_SURE, words("setup_not_known"), words("setup_screen_not_reported"))
        val through = settings.wiringNow?.wiring == Wiring.RECEIVER_THEN_TV
        val best = mode(display.maxWidth, display.maxHeight, display.maxHz)
        val evidence = words("setup_screen_offers_up_to", "${display.maxWidth}×${display.maxHeight}", kotlin.math.round(display.maxHz).toInt())
        return when {
            display.maxHeight >= UHD && display.maxHz >= 50f -> Verdict(Area.PICTURE, State.GOOD, best, evidence)
            display.maxHeight >= UHD -> Verdict(Area.PICTURE, State.FIX, words("setup_4k_only_up_to", kotlin.math.round(display.maxHz).toInt()), listOf(evidence, words("setup_needs_cable")).joined(), listOf(Action.GUIDE))
            through -> Verdict(Area.PICTURE, State.NOT_SURE, listOf(best, words("setup_not_sure_all")).joined(), listOf(evidence, words("setup_receiver_holds_back")).joined(), listOf(Action.TEST_STRAIGHT_IN, Action.GUIDE))
            else -> Verdict(Area.PICTURE, State.GOOD, best, listOf(evidence, words("setup_most_screen_takes")).joined())
        }.copy(source = CheckSource.TV)
    }

    fun hdr(display: DisplaySeen?, settings: PlaybackSettings, dateOf: (Long) -> String = { "" }): Verdict {
        val now = display?.hdr.orEmpty()
        if (display == null) return Verdict(Area.HDR, State.NOT_SURE, words("setup_not_known"), words("setup_screen_not_reported"))
        // The TV check's answers (the person's or the phone's, the later of the two) confirm or contradict what the screen claims.
        val seen = checked(settings)
        if (now.isNotEmpty()) {
            val missed = now.filter { seen[checkId(it)]?.answer == Answer.NO }.sorted()
            val shown = now.filter { seen[checkId(it)]?.answer == Answer.YES }.sorted()
            val quotes = missed.mapNotNull { n -> quote(seen.getValue(checkId(n)), n) }
            return if (missed.isNotEmpty()) Verdict(
                Area.HDR, State.FIX, words("setup_offers_but_not_shown", missed.joinToString(", ")),
                (listOf(words("setup_takes_not_shown", now.sorted().joinToString(", "), missed.joinToString(", "))) + quotes + words("setup_hdr_enhanced_mode")).joined(),
                listOf(Action.GUIDE), source = sourceOf(missed.map { seen.getValue(checkId(it)) }),
            ) else Verdict(
                Area.HDR, State.GOOD, words("setup_hdr_reaches"), listOfNotNull(words("setup_screen_takes", now.sorted().joinToString(", ")), words("setup_confirmed_tv_check").takeIf { shown.isNotEmpty() }).joined(),
                source = sourceOf(shown.map { seen.getValue(checkId(it)) }) ?: CheckSource.TV,
            )
        }
        // The screen lists none, yet the TV showed HDR in the check (some boxes send it anyway): let it through, offered.
        val shownAnyway = TvCheck.PICTURES.filter { seen[it]?.answer == Answer.YES }.sorted()
        if (shownAnyway.isNotEmpty()) {
            val names = shownAnyway.joinToString(", ", transform = TvCheck::pictureName)
            val src = sourceOf(shownAnyway.map { seen.getValue(it) })
            val shownWords = (listOf(words("setup_offers_none_tv_showed", names)) + shownAnyway.mapNotNull { quote(seen.getValue(it), TvCheck.pictureName(it)) }).joined()
            val notLet = shownAnyway.filter { settings.overrides[PlaybackSettings.hdrId(it)] != Override.ALWAYS }
            return if (notLet.isEmpty()) Verdict(Area.HDR, State.GOOD, words("setup_hdr_reaches"), listOf(shownWords, words("setup_set_always_formats")).joined(), source = src)
            else Verdict(
                Area.HDR, State.FIX, words("setup_tv_shows_not_reported", names), listOf(shownWords, words("setup_let_server_send")).joined(),
                source = src, offers = notLet.map { Offer(SettingsChange.ForceAllow(PlaybackSettings.hdrId(it)), words("setup_set_to_always", TvCheck.pictureName(it))) },
            )
        }
        val straight = settings.straightIn
        val on = straight?.let { dateOf(it.atMs).takeIf { d -> d.isNotBlank() } }
        return when {
            // Straight in, the TV offered HDR: something between drops it.
            straight != null && straight.hdr.isNotEmpty() -> Verdict(
                Area.HDR, State.FIX, words("setup_hdr_not_reaching"),
                on?.let { words("setup_straight_takes_on", straight.hdr.sorted().joinToString(", "), it) } ?: words("setup_straight_takes", straight.hdr.sorted().joinToString(", ")),
                listOf(Action.GUIDE), source = CheckSource.TV,
            )
            // Straight in, none either: the TV's own inputs.
            straight != null && settings.tvHdr != true -> Verdict(
                Area.HDR, State.GOOD, words("setup_tv_no_hdr_from_devices"),
                on?.let { words("setup_straight_no_hdr_on", it) } ?: words("setup_straight_no_hdr"),
                listOf(Action.TV_DOES_HDR), source = CheckSource.TV,
            )
            straight != null -> Verdict(
                Area.HDR, State.FIX, words("setup_input_not_offering"),
                on?.let { words("setup_straight_none_said_on", it) } ?: words("setup_straight_none_said"),
                listOf(Action.GUIDE, Action.TV_NO_HDR), source = CheckSource.YOU,
            )
            settings.tvHdr == false -> Verdict(Area.HDR, State.GOOD, words("setup_tv_no_hdr_nothing"), words("setup_you_said_so"), listOf(Action.TV_DOES_HDR), source = CheckSource.YOU)
            settings.tvHdr == true -> Verdict(
                Area.HDR, State.FIX, words("setup_supports_not_receiving"),
                words("setup_offers_none_plug_straight"),
                listOf(Action.TEST_STRAIGHT_IN, Action.GUIDE, Action.TV_NO_HDR), source = CheckSource.YOU,
            )
            else -> Verdict(
                Area.HDR, State.NOT_SURE, words("setup_hdr_not_reaching_unsure"),
                words("setup_offers_none_either"),
                listOf(Action.TV_DOES_HDR, Action.TV_NO_HDR, Action.TEST_STRAIGHT_IN), source = CheckSource.TV,
            )
        }
    }

    /**
     * Surround formats the output claims that the receiver didn't show in the TV check (or, with the
     * phone listening, that nothing was heard from), the latest answer for each; not those decoded
     * here or converted by the server by the person's choice since (settled).
     */
    private fun missed(settings: PlaybackSettings, claims: Set<String>): List<SeenClip> =
        checked(settings).values.filter {
            it.answer == Answer.NO && it.format in claims && it.format in AudioPath.BITSTREAM_CODECS &&
                it.format !in settings.decodeHere && settings.overrides[it.format] != Override.NEVER
        }.sortedBy { it.format }

    /** What each missed format offers: decoding it here where this device can ([caps]), else the server converting it; only for what went out untouched. */
    private fun soundOffers(missed: List<SeenClip>, caps: DeviceCapabilities?): List<Offer> = if (caps == null) emptyList() else
        missed.filter { it.passthrough == true }.map {
            val name = codecLabel(it.format)
            if (caps.audio[it.format]?.decoder != null) Offer(SettingsChange.DecodeHere(it.format), words("devplays_decode_here", name))
            else Offer(SettingsChange.ConvertHere(it.format), words("devplays_server_converts", name))
        }

    fun sound(output: SoundOutput?, settings: PlaybackSettings, caps: DeviceCapabilities? = null): Verdict {
        if (output == null) return Verdict(Area.SOUND, State.NOT_SURE, words("setup_not_known"), words("setup_sound_not_reported"))
        val claims = output.claims.map { it.lowercase() }.toSet()
        val wiring = settings.wiringNow
        val lossless = listOfNotNull(AvSync.formatName("truehd").takeIf { "truehd" in claims || "mat" in claims }, AvSync.formatName("dtshd").takeIf { "dtshd" in claims })
        val receiver = wiring?.wiring == Wiring.RECEIVER_THEN_TV || wiring?.wiring == Wiring.TV_THEN_RECEIVER || settings.receiver != null || output.key in settings.receiverModels || output.key in settings.receiverBrands
        val takes = claims.map(AvSync::formatName).distinct()
        val evidence = listOfNotNull(
            if (takes.isEmpty()) words("setup_output_takes_none") else words("setup_output_takes", takes.joined(words("words_comma"))),
            output.maxChannels?.let { plural("setup_up_to_channels", it, it) },
        ).joined()
        val missed = missed(settings, claims)
        val confirmed = checked(settings).values.filter { it.answer == Answer.YES && it.format in setOf("truehd", "dts") }
        return when {
            output.kind.stereoOnly -> Verdict(Area.SOUND, State.GOOD, words("setup_stereo_to", output.kind.label), words("setup_sound_goes_to", output.kind.label), source = CheckSource.TV)
            // The check outranks what the output claims: a format not shown, or (the phone listening) not heard, is a fix, whoever answered.
            missed.isNotEmpty() -> {
                val names = missed.joinToString(", ") { codecLabel(it.format) }
                val heard = missed.all { it.phone != null }
                Verdict(
                    Area.SOUND, State.FIX, if (heard) words("setup_no_sound_from_receiver", names) else words("setup_receiver_not_shown", names),
                    (listOf(words("setup_output_says_untouched")) + missed.mapNotNull { m -> quote(m, codecLabel(m.format)) } + words("setup_receiver_input_mode") + evidence).joined(),
                    listOf(Action.GUIDE), source = sourceOf(missed), offers = soundOffers(missed, caps),
                )
            }
            lossless.isNotEmpty() -> Verdict(Area.SOUND, State.GOOD, words("setup_lossless_reaches"), listOfNotNull(words("setup_sent_untouched", listed(lossless)), words("setup_confirmed_tv_check").takeIf { confirmed.isNotEmpty() }, evidence).joined(), source = sourceOf(confirmed) ?: CheckSource.TV)
            receiver && wiring?.wiring == Wiring.TV_THEN_RECEIVER && ("eac3" in claims || "ac3" in claims) -> Verdict(
                Area.SOUND, State.GOOD, words("setup_surround_over_arc"),
                listOf(words("setup_arc_formats"), evidence).joined(),
                source = CheckSource.TV,
            )
            receiver && claims.isEmpty() && (output.maxChannels ?: 2) <= 2 -> Verdict(
                Area.SOUND, State.FIX, words("setup_only_stereo"),
                words("setup_no_surround_formats"),
                listOf(Action.GUIDE), source = CheckSource.TV,
            )
            "eac3" in claims || "ac3" in claims -> Verdict(Area.SOUND, State.GOOD, words("setup_surround_goes_out"), evidence, source = CheckSource.TV)
            else -> Verdict(Area.SOUND, State.GOOD, words("setup_decoded_before_out"), evidence, source = CheckSource.TV)
        }
    }
}
