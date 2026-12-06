package dev.nitrate.core.playback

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
    enum class Area(val title: String) { PICTURE("Picture"), FILM("Film motion"), HDR("HDR"), BLACK_LEVEL("Black level"), SOUND("Sound"), SPEAKERS("Speakers"), LIP_SYNC("Lip sync") }
    enum class State { GOOD, FIX, NOT_SURE }

    /** What the person can do from a verdict. */
    enum class Action(val label: String) {
        TV_DOES_HDR("My TV supports HDR"),
        TV_NO_HDR("My TV does not support HDR"),
        TEST_STRAIGHT_IN("Test straight into the TV"),
        GUIDE("How to set it up"),
        MATCH_RATE("Match each film's frame rate"),
        USE_SPEAKERS("Use the receiver's speakers"),
    }

    /** A settings change a verdict offers (the same change the TV check's advice offers), made only when pressed. */
    data class Offer(val change: SettingsChange, val label: String)

    data class Verdict(
        val area: Area,
        val state: State,
        val headline: String,
        val evidence: String,
        val actions: List<Action> = emptyList(),
        /** Where it came from: its tag ends the evidence line ([evidenceLine]); null where nothing was read ("Not known on this box"). */
        val source: CheckSource? = null,
        /** Settings changes it offers ([Offer]): pressed, `update { offer.change.apply(it) }`. */
        val offers: List<Offer> = emptyList(),
    ) {
        /** "✓", "⚠" or "?": the mark beside the headline. */
        val mark: String get() = when (state) { State.GOOD -> "✓"; State.FIX -> "⚠"; State.NOT_SURE -> "?" }

        /** The evidence with where it came from: "… · measured by your phone" (not again where the headline says it). */
        val evidenceLine: String get() = source?.takeIf { it.tag !in headline }?.let { "$evidence · ${it.tag}" } ?: evidence

        /** The headline with where it came from, for lists that show no evidence (the Checkup's card, the setup's Done step). */
        val brief: String get() = source?.takeIf { it.tag !in headline }?.let { "$headline (${it.tag})" } ?: headline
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
                State.GOOD -> v.copy(headline = "The display takes HDR", evidence = v.evidence + " · on Windows, Settings → Display → Use HDR must be on for it")
                else -> if (display?.hdr?.isEmpty() == true) Verdict(Area.HDR, State.GOOD, "The display takes no HDR · nothing to fix", "Its HDMI report lists none", source = CheckSource.TV) else v.copy(actions = v.actions - Action.TEST_STRAIGHT_IN - Action.GUIDE)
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
    private fun quote(s: SeenClip, name: String): String? = TvCheck.said(s)?.let { "$name: $it" }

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
        val words = measured?.seen?.phone ?: "Film motion measured"
        if (measured != null && !measured.stale) return when {
            !measured.judders -> Verdict(Area.FILM, State.GOOD, "Films play at their own rate (measured by your phone)", "$words · refresh-rate matching: ${match.label}", source = CheckSource.PHONE)
            match != FrameRateMatch.ALWAYS -> Verdict(
                Area.FILM, State.FIX, "Films judder (measured by your phone)", "$words · refresh-rate matching: ${match.label}",
                source = CheckSource.PHONE, offers = listOf(Offer(SettingsChange.MatchFrameRate(FrameRateMatch.ALWAYS), "Set Match frame rate to Always")),
            )
            else -> Verdict(
                Area.FILM, State.FIX, "Films judder (measured by your phone)",
                "$words · even with refresh-rate matching Always: the TV may not take 24 Hz from this input, or its motion setting adds judder",
                source = CheckSource.PHONE,
            )
        }
        val base = screenFilm(display, settings)
        if (measured == null) return base
        // Measured under another setting: the screen's verdict, said to be unmeasured since.
        val then = "Your phone measured ${if (measured.judders) "judder" else "even motion"} with refresh-rate matching ${measured.seen.frameRateMatch?.label}; it is ${match.label} now"
        return when {
            measured.judders && match == FrameRateMatch.ALWAYS || base == null -> Verdict(
                Area.FILM, State.NOT_SURE, "Not measured since refresh-rate matching changed", "$then · check film motion with your phone again", source = CheckSource.PHONE,
                offers = if (measured.judders && match != FrameRateMatch.ALWAYS) listOf(Offer(SettingsChange.MatchFrameRate(FrameRateMatch.ALWAYS), "Set Match frame rate to Always")) else emptyList(),
            )
            else -> base.copy(evidence = "${base.evidence} · $then")
        }
    }

    /** Films by the screen's 24 Hz mode and refresh-rate matching alone. */
    private fun screenFilm(display: DisplaySeen?, settings: PlaybackSettings): Verdict? {
        val takes24 = display?.filmRate ?: return null
        return when {
            takes24 && settings.frameRateMatch != FrameRateMatch.OFF -> Verdict(Area.FILM, State.GOOD, "Films play at their own 24 frames a second", "The screen takes 24 Hz · refresh-rate matching: ${settings.frameRateMatch.label}", source = CheckSource.TV)
            takes24 -> Verdict(Area.FILM, State.FIX, "Films play at 60 Hz, with a slight judder", "The screen takes 24 Hz, but refresh-rate matching is off", listOf(Action.MATCH_RATE), source = CheckSource.SETTINGS)
            else -> Verdict(Area.FILM, State.GOOD, "Films play at 60 Hz · the screen's limit", "The screen lists no 24 Hz mode · nothing to fix", source = CheckSource.TV)
        }
    }

    /**
     * The black level, from the TV check (the person's answer, or the phone's black steps, whichever
     * came later): right, or the box and the TV disagreeing about the colour range. Null before it's checked.
     */
    fun blackLevel(settings: PlaybackSettings): Verdict? {
        val s = checked(settings)[TvCheck.BLACK_LEVEL]?.takeIf { it.answer != Answer.UNSURE } ?: return null
        val words = TvCheck.said(s)
        return if (s.answer == Answer.YES) Verdict(
            Area.BLACK_LEVEL, State.GOOD, "Blacks look right",
            words ?: "Every bar above black showed, and nothing below it", source = s.source,
        ) else Verdict(
            Area.BLACK_LEVEL, State.FIX, "Blacks look wrong · the colour range",
            (words?.let { "$it · " } ?: "") + "set the box's colour range to Auto or Limited, and the TV's HDMI black level to Auto (Low on some TVs)",
            source = s.source,
        )
    }

    /** The speakers the receiver's HDMI report lists, against the ones set here. Null without a report that lists them. */
    fun speakers(report: EdidFacts?, output: SoundOutput?, settings: PlaybackSettings): Verdict? {
        val listed = report?.speakerLayout ?: return null
        val out = output ?: return null
        val chosen = settings.speakerLayouts[out.key]
        return when {
            chosen == null -> Verdict(Area.SPEAKERS, State.FIX, "The receiver lists ${listed.label} · not set here", "From its HDMI report: ${report.speakers.joinToString(" ")}", listOf(Action.USE_SPEAKERS), source = CheckSource.TV)
            chosen == listed -> Verdict(Area.SPEAKERS, State.GOOD, "${listed.label}, as the receiver lists", "From its HDMI report: ${report.speakers.joinToString(" ")}", source = CheckSource.TV)
            else -> Verdict(Area.SPEAKERS, State.NOT_SURE, "You chose ${chosen.label}; the receiver lists ${listed.label}", "From its HDMI report: ${report.speakers.joinToString(" ")}", listOf(Action.USE_SPEAKERS), source = CheckSource.TV)
        }
    }

    /** Sound against picture for this output: timed by the phone here, a starting point, or not yet. */
    fun lipSync(output: SoundOutput?, settings: PlaybackSettings, report: EdidFacts? = null, dateOf: (Long) -> String = { "" }): Verdict? {
        val out = output ?: return null
        val m = settings.measuredSync[AvSync.deviceKey(out.key, settings.tunneling)] ?: settings.measuredSync[out.key]
        val date = m?.atMs?.takeIf { it > 0 }?.let(dateOf)?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        val latency = report?.let { r -> listOfNotNull(r.videoLatencyMs?.let { "picture $it ms" }, r.audioLatencyMs?.let { "audio $it ms" }).joinToString(", ") }.orEmpty()
        return when {
            m?.byPhone == true -> Verdict(Area.LIP_SYNC, State.GOOD, "Timed by your phone$date", "Sound and picture kept together for ${m.label.ifBlank { "this output" }}", source = CheckSource.PHONE_TIMED)
            m != null || latency.isNotBlank() -> Verdict(Area.LIP_SYNC, State.NOT_SURE, "A starting point from the TV's own report", latency.ifBlank { "Its HDMI report's delays" } + " · your phone's audio sync check times it for this one", source = CheckSource.TV)
            else -> Verdict(Area.LIP_SYNC, State.NOT_SURE, "Not timed yet", "Your phone's audio sync check times sound against picture here")
        }
    }

    private fun mode(w: Int, h: Int, hz: Float) = (if (h >= UHD) "4K" else "${h}p") + " at ${kotlin.math.round(hz).toInt()} Hz"

    fun picture(display: DisplaySeen?, settings: PlaybackSettings): Verdict {
        if (display == null) return Verdict(Area.PICTURE, State.NOT_SURE, "Not known on this box", "The box did not report what the screen takes")
        val through = settings.wiringNow?.wiring == Wiring.RECEIVER_THEN_TV
        val best = mode(display.maxWidth, display.maxHeight, display.maxHz)
        val evidence = "The screen offers up to ${display.maxWidth}×${display.maxHeight} at ${kotlin.math.round(display.maxHz).toInt()} Hz"
        return when {
            display.maxHeight >= UHD && display.maxHz >= 50f -> Verdict(Area.PICTURE, State.GOOD, best, evidence)
            display.maxHeight >= UHD -> Verdict(Area.PICTURE, State.FIX, "4K only up to ${kotlin.math.round(display.maxHz).toInt()} Hz", "$evidence · 60 Hz 4K needs a Premium High Speed cable and the TV input's enhanced mode", listOf(Action.GUIDE))
            through -> Verdict(Area.PICTURE, State.NOT_SURE, "$best · not sure that is all your TV takes", "$evidence · if your TV is 4K, the receiver or its cable holds it back", listOf(Action.TEST_STRAIGHT_IN, Action.GUIDE))
            else -> Verdict(Area.PICTURE, State.GOOD, best, "$evidence · the most this screen takes")
        }.copy(source = CheckSource.TV)
    }

    fun hdr(display: DisplaySeen?, settings: PlaybackSettings, dateOf: (Long) -> String = { "" }): Verdict {
        val now = display?.hdr.orEmpty()
        if (display == null) return Verdict(Area.HDR, State.NOT_SURE, "Not known on this box", "The box did not report what the screen takes")
        // The TV check's answers (the person's or the phone's, the later of the two) confirm or contradict what the screen claims.
        val seen = checked(settings)
        if (now.isNotEmpty()) {
            val missed = now.filter { seen[checkId(it)]?.answer == Answer.NO }.sorted()
            val shown = now.filter { seen[checkId(it)]?.answer == Answer.YES }.sorted()
            val quotes = missed.mapNotNull { n -> quote(seen.getValue(checkId(n)), n) }
            return if (missed.isNotEmpty()) Verdict(
                Area.HDR, State.FIX, "The screen offers ${missed.joinToString(", ")} but did not show it",
                "The screen takes ${now.sorted().joinToString(", ")} · in the TV check it did not show ${missed.joinToString(", ")}" + quotes.joinToString("") { " · $it" } + " · the TV input's HDR or enhanced mode",
                listOf(Action.GUIDE), source = sourceOf(missed.map { seen.getValue(checkId(it)) }),
            ) else Verdict(
                Area.HDR, State.GOOD, "HDR reaches the TV", "The screen takes ${now.sorted().joinToString(", ")}" + if (shown.isNotEmpty()) " · confirmed in the TV check" else "",
                source = sourceOf(shown.map { seen.getValue(checkId(it)) }) ?: CheckSource.TV,
            )
        }
        // The screen lists none, yet the TV showed HDR in the check (some boxes send it anyway): let it through, offered.
        val shownAnyway = TvCheck.PICTURES.filter { seen[it]?.answer == Answer.YES }.sorted()
        if (shownAnyway.isNotEmpty()) {
            val names = shownAnyway.joinToString(", ", transform = TvCheck::pictureName)
            val src = sourceOf(shownAnyway.map { seen.getValue(it) })
            val shownWords = "The screen offers none, but the TV showed $names in the TV check" + shownAnyway.mapNotNull { quote(seen.getValue(it), TvCheck.pictureName(it)) }.joinToString("") { " · $it" }
            val notLet = shownAnyway.filter { settings.overrides[PlaybackSettings.hdrId(it)] != Override.ALWAYS }
            return if (notLet.isEmpty()) Verdict(Area.HDR, State.GOOD, "HDR reaches the TV", "$shownWords · set to Always in Formats", source = src)
            else Verdict(
                Area.HDR, State.FIX, "Your TV shows $names · the box does not report it", "$shownWords · let the server send it as it is",
                source = src, offers = notLet.map { Offer(SettingsChange.ForceAllow(PlaybackSettings.hdrId(it)), "Set ${TvCheck.pictureName(it)} to Always") },
            )
        }
        val straight = settings.straightIn
        val when_ = straight?.let { dateOf(it.atMs).takeIf { d -> d.isNotBlank() }?.let { d -> " ($d)" }.orEmpty() }.orEmpty()
        return when {
            // Straight in, the TV offered HDR: something between drops it.
            straight != null && straight.hdr.isNotEmpty() -> Verdict(
                Area.HDR, State.FIX, "HDR does not reach the TV",
                "Straight into the TV it takes ${straight.hdr.sorted().joinToString(", ")}$when_; through this setup, none · the receiver or its cable drops it",
                listOf(Action.GUIDE), source = CheckSource.TV,
            )
            // Straight in, none either: the TV's own inputs.
            straight != null && settings.tvHdr != true -> Verdict(
                Area.HDR, State.GOOD, "Your TV does not take HDR from devices · nothing to fix",
                "Straight into the TV it offered no HDR$when_ · everything plays as ordinary picture, as it should here",
                listOf(Action.TV_DOES_HDR), source = CheckSource.TV,
            )
            straight != null -> Verdict(
                Area.HDR, State.FIX, "Your TV's input is not offering HDR",
                "Straight into the TV it offered none$when_, and you said it supports HDR · its HDMI mode for that input (see its manual)",
                listOf(Action.GUIDE, Action.TV_NO_HDR), source = CheckSource.YOU,
            )
            settings.tvHdr == false -> Verdict(Area.HDR, State.GOOD, "Your TV does not support HDR · nothing to fix", "You said so, and the screen offers none", listOf(Action.TV_DOES_HDR), source = CheckSource.YOU)
            settings.tvHdr == true -> Verdict(
                Area.HDR, State.FIX, "Your TV supports HDR but is not receiving it",
                "The screen offers none through this setup · plug straight into the TV to find which part stops it",
                listOf(Action.TEST_STRAIGHT_IN, Action.GUIDE, Action.TV_NO_HDR), source = CheckSource.YOU,
            )
            else -> Verdict(
                Area.HDR, State.NOT_SURE, "HDR is not reaching the TV · not sure why yet",
                "The screen offers none · either your TV does not support HDR (nothing to fix) or something is wrong",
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
            if (caps.audio[it.format]?.decoder != null) Offer(SettingsChange.DecodeHere(it.format), "Decode $name here")
            else Offer(SettingsChange.ConvertHere(it.format), "Server converts $name")
        }

    fun sound(output: SoundOutput?, settings: PlaybackSettings, caps: DeviceCapabilities? = null): Verdict {
        if (output == null) return Verdict(Area.SOUND, State.NOT_SURE, "Not known on this box", "The box did not report where its sound goes")
        val claims = output.claims.map { it.lowercase() }.toSet()
        val wiring = settings.wiringNow
        val lossless = listOfNotNull("Dolby TrueHD and Atmos".takeIf { "truehd" in claims || "mat" in claims }, "DTS-HD MA / DTS:X".takeIf { "dtshd" in claims })
        val receiver = wiring?.wiring == Wiring.RECEIVER_THEN_TV || wiring?.wiring == Wiring.TV_THEN_RECEIVER || settings.receiver != null || output.key in settings.receiverModels
        val evidence = "The sound output takes " + claims.map(AvSync::outputLabel).map { it.removeSuffix(" untouched") }.distinct().joinToString(", ").ifEmpty { "no formats untouched" } +
            (output.maxChannels?.let { " · up to $it channels" } ?: "")
        val missed = missed(settings, claims)
        val confirmed = checked(settings).values.filter { it.answer == Answer.YES && it.format in setOf("truehd", "dts") }
        return when {
            output.kind.stereoOnly -> Verdict(Area.SOUND, State.GOOD, "Stereo to ${output.kind.label}", "Sound goes to ${output.kind.label}", source = CheckSource.TV)
            // The check outranks what the output claims: a format not shown, or (the phone listening) not heard, is a fix, whoever answered.
            missed.isNotEmpty() -> {
                val names = missed.joinToString(", ") { codecLabel(it.format) }
                val heard = missed.all { it.phone != null }
                Verdict(
                    Area.SOUND, State.FIX, if (heard) "No sound from the receiver for $names in the check" else "The receiver did not show $names in the check",
                    "The output says it takes it untouched" + missed.mapNotNull { m -> quote(m, codecLabel(m.format)) }.joinToString("") { " · $it" } +
                        " · the receiver's input or its sound mode · $evidence",
                    listOf(Action.GUIDE), source = sourceOf(missed), offers = soundOffers(missed, caps),
                )
            }
            lossless.isNotEmpty() -> Verdict(Area.SOUND, State.GOOD, "Lossless audio reaches the receiver", "${lossless.joinToString(" and ")} sent untouched" +
                (if (confirmed.isNotEmpty()) " · confirmed in the TV check" else "") + " · $evidence", source = sourceOf(confirmed) ?: CheckSource.TV)
            receiver && wiring?.wiring == Wiring.TV_THEN_RECEIVER && ("eac3" in claims || "ac3" in claims) -> Verdict(
                Area.SOUND, State.GOOD, "Surround reaches the receiver over ARC",
                "Dolby Digital Plus (with Atmos where present) and Dolby Digital · lossless TrueHD and DTS-HD need eARC at both ends · $evidence",
                source = CheckSource.TV,
            )
            receiver && claims.isEmpty() && (output.maxChannels ?: 2) <= 2 -> Verdict(
                Area.SOUND, State.FIX, "Only stereo reaches the receiver",
                "The output takes no surround formats and 2 channels · the receiver's HDMI input or ARC setting",
                listOf(Action.GUIDE), source = CheckSource.TV,
            )
            "eac3" in claims || "ac3" in claims -> Verdict(Area.SOUND, State.GOOD, "Surround sound goes out", evidence, source = CheckSource.TV)
            else -> Verdict(Area.SOUND, State.GOOD, "Audio is decoded here before it goes out", evidence, source = CheckSource.TV)
        }
    }
}
