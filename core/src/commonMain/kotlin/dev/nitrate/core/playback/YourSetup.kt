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
    enum class Area(val title: String) { PICTURE("Picture"), HDR("HDR"), SOUND("Sound") }
    enum class State { GOOD, FIX, NOT_SURE }

    /** What the person can do from a verdict. */
    enum class Action(val label: String) {
        TV_DOES_HDR("My TV does HDR"),
        TV_NO_HDR("My TV doesn't do HDR"),
        TEST_STRAIGHT_IN("Test straight into the TV"),
        GUIDE("How to set it up"),
    }

    data class Verdict(val area: Area, val state: State, val headline: String, val evidence: String, val actions: List<Action> = emptyList()) {
        /** "✓", "⚠" or "?": the mark beside the headline. */
        val mark: String get() = when (state) { State.GOOD -> "✓"; State.FIX -> "⚠"; State.NOT_SURE -> "?" }
    }

    private const val UHD = 2160

    fun verdicts(display: DisplaySeen?, output: SoundOutput?, settings: PlaybackSettings, dateOf: (Long) -> String = { "" }): List<Verdict> =
        listOf(picture(display, settings), hdr(display, settings, dateOf), sound(output, settings))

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

    fun hdr(display: DisplaySeen?, settings: PlaybackSettings, dateOf: (Long) -> String = { "" }): Verdict {
        val now = display?.hdr.orEmpty()
        if (display == null) return Verdict(Area.HDR, State.NOT_SURE, "Not known on this box", "The box didn't say what the screen takes")
        if (now.isNotEmpty()) return Verdict(Area.HDR, State.GOOD, "HDR reaches the TV", "The screen takes ${now.sorted().joinToString(", ")}")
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
            lossless.isNotEmpty() -> Verdict(Area.SOUND, State.GOOD, "Lossless sound reaches the receiver", "${lossless.joinToString(" and ")} sent untouched · $evidence")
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
