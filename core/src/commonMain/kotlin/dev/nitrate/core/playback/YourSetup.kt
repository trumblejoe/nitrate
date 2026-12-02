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
    enum class Area(val title: String) { PICTURE("Picture"), FILM("Film motion"), HDR("HDR"), SOUND("Sound"), SPEAKERS("Speakers"), LIP_SYNC("Lip sync") }
    enum class State { GOOD, FIX, NOT_SURE }

    /** What the person can do from a verdict. */
    enum class Action(val label: String) {
        TV_DOES_HDR("My TV does HDR"),
        TV_NO_HDR("My TV doesn't do HDR"),
        TEST_STRAIGHT_IN("Test straight into the TV"),
        GUIDE("How to set it up"),
        MATCH_RATE("Match each film's rate"),
        USE_SPEAKERS("Use the receiver's speakers"),
    }

    data class Verdict(val area: Area, val state: State, val headline: String, val evidence: String, val actions: List<Action> = emptyList()) {
        /** "✓", "⚠" or "?": the mark beside the headline. */
        val mark: String get() = when (state) { State.GOOD -> "✓"; State.FIX -> "⚠"; State.NOT_SURE -> "?" }
    }

    private const val UHD = 2160

    /**
     * Every verdict, in the page's order: picture, film motion, HDR, sound, then speakers and lip
     * sync where there's something to say (the HDMI report's speakers; an output to time).
     */
    fun verdicts(display: DisplaySeen?, output: SoundOutput?, settings: PlaybackSettings, report: EdidFacts? = null, dateOf: (Long) -> String = { "" }, computer: Boolean = false, community: CommunityTv? = null): List<Verdict> =
        if (computer) computerVerdicts(display, output, settings, report, dateOf)
        else listOfNotNull(picture(display, settings), film(display, settings), hdr(display, settings, dateOf, community), sound(output, settings), speakers(report, output, settings), lipSync(output, settings, report, dateOf))

    /**
     * On a computer: the display's HDMI report answers what a TV box asks of Android. No film-rate
     * line (it doesn't switch refresh rates) and no straight-in test (it's plugged straight in); HDR
     * also needs the system's own HDR switch, which the report can't see.
     */
    private fun computerVerdicts(display: DisplaySeen?, output: SoundOutput?, settings: PlaybackSettings, report: EdidFacts?, dateOf: (Long) -> String): List<Verdict> {
        val hdr = hdr(display, settings, dateOf).let { v ->
            when (v.state) {
                State.GOOD -> v.copy(headline = "The display takes HDR", evidence = v.evidence + " · on Windows, Settings → Display → Use HDR must be on for it")
                else -> if (display?.hdr?.isEmpty() == true) Verdict(Area.HDR, State.GOOD, "The display takes no HDR · nothing to fix", "Its HDMI report lists none") else v.copy(actions = v.actions - Action.TEST_STRAIGHT_IN - Action.GUIDE)
            }
        }
        val picture = picture(display, settings.copy(wiring = null)).let { it.copy(actions = it.actions - Action.TEST_STRAIGHT_IN - Action.GUIDE) }
        return listOfNotNull(picture, hdr, sound(output, settings).let { it.copy(actions = it.actions - Action.GUIDE) }, speakers(report, output, settings), lipSync(output, settings, report, dateOf))
    }

    /** The TV check's answers, by format (the latest of each). */
    private fun checked(settings: PlaybackSettings): Map<String, SeenClip> =
        settings.deviceCheck?.seen.orEmpty().values.groupBy { it.format }.mapValues { (_, v) -> v.maxBy { it.atMs } }

    /** Android's HDR name ("Dolby Vision") as the TV check's ("DOVI"). */
    private fun checkId(name: String) = when (name) { "Dolby Vision" -> "DOVI"; "HDR10+" -> "HDR10Plus"; else -> name }

    /** Films at their own rate: the screen's 24 Hz mode and refresh-rate matching. Null when the box can't tell. */
    fun film(display: DisplaySeen?, settings: PlaybackSettings): Verdict? {
        val takes24 = display?.filmRate ?: return null
        return when {
            takes24 && settings.frameRateMatch != FrameRateMatch.OFF -> Verdict(Area.FILM, State.GOOD, "Films play at their own 24 frames a second", "The screen takes 24 Hz · refresh-rate matching: ${settings.frameRateMatch.label}")
            takes24 -> Verdict(Area.FILM, State.FIX, "Films play at 60 Hz, with a slight judder", "The screen takes 24 Hz, but refresh-rate matching is off", listOf(Action.MATCH_RATE))
            else -> Verdict(Area.FILM, State.GOOD, "Films play at 60 Hz · the screen's limit", "The screen lists no 24 Hz mode · nothing to fix")
        }
    }

    /** The speakers the receiver's HDMI report lists, against the ones set here. Null without a report that lists them. */
    fun speakers(report: EdidFacts?, output: SoundOutput?, settings: PlaybackSettings): Verdict? {
        val listed = report?.speakerLayout ?: return null
        val out = output ?: return null
        val chosen = settings.speakerLayouts[out.key]
        return when {
            chosen == null -> Verdict(Area.SPEAKERS, State.FIX, "The receiver lists ${listed.label} · not set here", "From its HDMI report: ${report.speakers.joinToString(" ")}", listOf(Action.USE_SPEAKERS))
            chosen == listed -> Verdict(Area.SPEAKERS, State.GOOD, "${listed.label}, as the receiver lists", "From its HDMI report: ${report.speakers.joinToString(" ")}")
            else -> Verdict(Area.SPEAKERS, State.NOT_SURE, "You chose ${chosen.label}; the receiver lists ${listed.label}", "From its HDMI report: ${report.speakers.joinToString(" ")}", listOf(Action.USE_SPEAKERS))
        }
    }

    /** Sound against picture for this output: timed by the phone here, a starting point, or not yet. */
    fun lipSync(output: SoundOutput?, settings: PlaybackSettings, report: EdidFacts? = null, dateOf: (Long) -> String = { "" }): Verdict? {
        val out = output ?: return null
        val m = settings.measuredSync[AvSync.deviceKey(out.key, settings.tunneling)] ?: settings.measuredSync[out.key]
        val date = m?.atMs?.takeIf { it > 0 }?.let(dateOf)?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        val latency = report?.let { r -> listOfNotNull(r.videoLatencyMs?.let { "picture $it ms" }, r.audioLatencyMs?.let { "sound $it ms" }).joinToString(", ") }.orEmpty()
        return when {
            m?.byPhone == true -> Verdict(Area.LIP_SYNC, State.GOOD, "Timed by your phone$date", "Sound and picture kept together for ${m.label.ifBlank { "this output" }}")
            m != null && m.shared > 0 -> Verdict(Area.LIP_SYNC, State.NOT_SURE, "A starting point from ${m.shared} setups like yours", "Your phone's audio sync check times it for this one")
            m != null || latency.isNotBlank() -> Verdict(Area.LIP_SYNC, State.NOT_SURE, "A starting point from the TV's own report", latency.ifBlank { "Its HDMI report's delays" } + " · your phone's audio sync check times it for this one")
            else -> Verdict(Area.LIP_SYNC, State.NOT_SURE, "Not timed yet", "Your phone's audio sync check times sound against picture here")
        }
    }

    private fun mode(w: Int, h: Int, hz: Float) = (if (h >= UHD) "4K" else "${h}p") + " at ${kotlin.math.round(hz).toInt()} Hz"

    fun picture(display: DisplaySeen?, settings: PlaybackSettings): Verdict {
        if (display == null) return Verdict(Area.PICTURE, State.NOT_SURE, "Not known on this box", "The box didn't say what the screen takes")
        val through = settings.wiringNow?.wiring == Wiring.RECEIVER_THEN_TV
        val best = mode(display.maxWidth, display.maxHeight, display.maxHz)
        val evidence = "The screen offers up to ${display.maxWidth}×${display.maxHeight} at ${kotlin.math.round(display.maxHz).toInt()} Hz"
        return when {
            display.maxHeight >= UHD && display.maxHz >= 50f -> Verdict(Area.PICTURE, State.GOOD, best, evidence)
            display.maxHeight >= UHD -> Verdict(Area.PICTURE, State.FIX, "4K only up to ${kotlin.math.round(display.maxHz).toInt()} Hz", "$evidence · 60 Hz 4K needs a Premium High Speed cable and the TV input's enhanced mode", listOf(Action.GUIDE))
            through -> Verdict(Area.PICTURE, State.NOT_SURE, "$best · not sure that's all your TV takes", "$evidence · if your TV is 4K, the receiver or its cable holds it back", listOf(Action.TEST_STRAIGHT_IN, Action.GUIDE))
            else -> Verdict(Area.PICTURE, State.GOOD, best, "$evidence · the most this screen takes")
        }
    }

    /**
     * [community]: what setups elsewhere with this TV found plugged straight in (the shared
     * database); it answers when this device has neither the straight-in test nor the person's word.
     */
    fun hdr(display: DisplaySeen?, settings: PlaybackSettings, dateOf: (Long) -> String = { "" }, community: CommunityTv? = null): Verdict {
        val now = display?.hdr.orEmpty()
        if (display == null) return Verdict(Area.HDR, State.NOT_SURE, "Not known on this box", "The box didn't say what the screen takes")
        if (now.isNotEmpty()) {
            // The check confirms (or not) what the screen claims.
            val seen = checked(settings)
            val missed = now.filter { seen[checkId(it)]?.answer == Answer.NO }.sorted()
            val shown = now.filter { seen[checkId(it)]?.answer == Answer.YES }.sorted()
            return if (missed.isNotEmpty()) Verdict(
                Area.HDR, State.FIX, "The screen offers ${missed.joinToString(", ")} but didn't show it",
                "The screen takes ${now.sorted().joinToString(", ")} · in the TV check it didn't show ${missed.joinToString(", ")} · the TV input's HDR or enhanced mode",
                listOf(Action.GUIDE),
            ) else Verdict(Area.HDR, State.GOOD, "HDR reaches the TV", "The screen takes ${now.sorted().joinToString(", ")}" + if (shown.isNotEmpty()) " · confirmed in the TV check" else "")
        }
        val straight = settings.straightIn
        val when_ = straight?.let { dateOf(it.atMs).takeIf { d -> d.isNotBlank() }?.let { d -> " ($d)" }.orEmpty() }.orEmpty()
        return when {
            // Straight in, the TV offered HDR: something between drops it.
            straight != null && straight.hdr.isNotEmpty() -> Verdict(
                Area.HDR, State.FIX, "HDR doesn't get through to the TV",
                "Straight into the TV it takes ${straight.hdr.sorted().joinToString(", ")}$when_; through this setup, none · the receiver or its cable drops it",
                listOf(Action.GUIDE),
            )
            // Straight in, none either: the TV's own inputs.
            straight != null && settings.tvHdr != true -> Verdict(
                Area.HDR, State.GOOD, "Your TV doesn't take HDR from devices · nothing to fix",
                "Straight into the TV it offered no HDR$when_ · everything plays as ordinary picture, as it should here",
                listOf(Action.TV_DOES_HDR),
            )
            straight != null -> Verdict(
                Area.HDR, State.FIX, "Your TV's input isn't offering HDR",
                "Straight into the TV it offered none$when_, and you said it does HDR · its HDMI mode for that input (see its manual)",
                listOf(Action.GUIDE, Action.TV_NO_HDR),
            )
            settings.tvHdr == null && community != null && community.records > 0 -> {
                val agreeing = "${community.agreeing} of ${community.records} setup${if (community.records == 1) "" else "s"} with this TV found the same"
                if (community.kinds.isEmpty()) Verdict(
                    Area.HDR, State.GOOD, "Your TV doesn't take HDR from devices · nothing to fix",
                    "Straight into this TV, no HDR offered · $agreeing",
                    listOf(Action.TEST_STRAIGHT_IN),
                ) else Verdict(
                    Area.HDR, State.FIX, "Your TV takes ${community.kinds.joinToString(", ")} from devices · something between drops it",
                    "Straight into this TV, ${community.kinds.joinToString(", ")} offered · $agreeing; here, none",
                    listOf(Action.GUIDE, Action.TEST_STRAIGHT_IN),
                )
            }
            settings.tvHdr == false -> Verdict(Area.HDR, State.GOOD, "Your TV doesn't do HDR · nothing to fix", "You said so, and the screen offers none", listOf(Action.TV_DOES_HDR))
            settings.tvHdr == true -> Verdict(
                Area.HDR, State.FIX, "Your TV does HDR but isn't getting it",
                "The screen offers none through this setup · plug straight into the TV to find which part stops it",
                listOf(Action.TEST_STRAIGHT_IN, Action.GUIDE, Action.TV_NO_HDR),
            )
            else -> Verdict(
                Area.HDR, State.NOT_SURE, "HDR isn't reaching the TV · not sure why yet",
                "The screen offers none · either your TV doesn't do HDR (nothing to fix) or something's off",
                listOf(Action.TV_DOES_HDR, Action.TV_NO_HDR, Action.TEST_STRAIGHT_IN),
            )
        }
    }

    /** Sound formats the output claims that the receiver didn't show in the TV check, in words. */
    private fun missed(settings: PlaybackSettings, claims: Set<String>): List<String> =
        checked(settings).values.filter { it.answer == Answer.NO && it.format in claims && it.format in setOf("ac3", "eac3", "truehd", "dts") }
            .map { codecLabel(it.format) }.distinct()

    fun sound(output: SoundOutput?, settings: PlaybackSettings): Verdict {
        if (output == null) return Verdict(Area.SOUND, State.NOT_SURE, "Not known on this box", "The box didn't say where its sound goes")
        val claims = output.claims.map { it.lowercase() }.toSet()
        val wiring = settings.wiringNow
        val lossless = listOfNotNull("Dolby TrueHD and Atmos".takeIf { "truehd" in claims || "mat" in claims }, "DTS-HD MA / DTS:X".takeIf { "dtshd" in claims })
        val receiver = wiring?.wiring == Wiring.RECEIVER_THEN_TV || wiring?.wiring == Wiring.TV_THEN_RECEIVER || settings.receiver != null || output.key in settings.receiverModels
        val evidence = "The sound output takes " + claims.map(AvSync::outputLabel).map { it.removeSuffix(" untouched") }.distinct().joinToString(", ").ifEmpty { "no formats untouched" } +
            (output.maxChannels?.let { " · up to $it channels" } ?: "")
        return when {
            output.kind.stereoOnly -> Verdict(Area.SOUND, State.GOOD, "Stereo to ${output.kind.label}", "Sound goes to ${output.kind.label}")
            lossless.isNotEmpty() && missed(settings, claims).isNotEmpty() -> Verdict(
                Area.SOUND, State.FIX, "The receiver didn't show ${missed(settings, claims).joinToString(", ")} in the check",
                "The output says it takes it untouched · the receiver's input or its sound mode · $evidence",
                listOf(Action.GUIDE),
            )
            lossless.isNotEmpty() -> Verdict(Area.SOUND, State.GOOD, "Lossless sound reaches the receiver", "${lossless.joinToString(" and ")} sent untouched" +
                (if (checked(settings).values.any { it.answer == Answer.YES && it.format in setOf("truehd", "dts") }) " · confirmed in the TV check" else "") + " · $evidence")
            receiver && wiring?.wiring == Wiring.TV_THEN_RECEIVER && ("eac3" in claims || "ac3" in claims) -> Verdict(
                Area.SOUND, State.GOOD, "Surround reaches the receiver over ARC",
                "Dolby Digital Plus (with Atmos where it's in it) and Dolby Digital · lossless TrueHD and DTS-HD need eARC at both ends · $evidence",
            )
            receiver && claims.isEmpty() && (output.maxChannels ?: 2) <= 2 -> Verdict(
                Area.SOUND, State.FIX, "Only stereo reaches the receiver",
                "The output takes no surround formats and 2 channels · the receiver's HDMI input or ARC setting",
                listOf(Action.GUIDE),
            )
            "eac3" in claims || "ac3" in claims -> Verdict(Area.SOUND, State.GOOD, "Surround sound goes out", evidence)
            else -> Verdict(Area.SOUND, State.GOOD, "Sound goes out decoded here", evidence)
        }
    }
}
