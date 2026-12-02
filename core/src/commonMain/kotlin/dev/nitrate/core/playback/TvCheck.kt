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
)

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

    /** Settings to change after the check, and advice for what no setting fixes. */
    fun advice(seen: Map<String, SeenClip>, caps: DeviceCapabilities, settings: PlaybackSettings, rgbRangeSelectable: Boolean? = null): List<TestAdvice> = buildList {
        val pictures = seen.values.filter { it.format in PICTURES }
        for (s in pictures.distinctBy { it.format }.sortedBy { it.format }) {
            val id = PlaybackSettings.hdrId(s.format)
            val name = pictureName(s.format)
            when {
                s.answer == Answer.YES && s.format !in caps.hdr && settings.overrides[id] != Override.ALWAYS ->
                    add(TestAdvice("The TV showed $name, but Android doesn't report it on this display: let the server send $name as it is.", SettingsChange.ForceAllow(id), "Set $name to Always"))
                s.answer == Answer.YES && settings.overrides[id] == Override.NEVER ->
                    add(TestAdvice("The TV showed $name, but it's set to Server converts here.", SettingsChange.ClearOverride(id), "Set $name back to Automatic"))
                s.answer == Answer.NO && settings.overrides[id] == Override.ALWAYS ->
                    add(TestAdvice("The TV didn't show $name, but it's set to Always here: the device has to convert it to SDR itself.", SettingsChange.ClearOverride(id), "Set $name back to Automatic"))
            }
        }
        // HDR10 shown but not HDR10+: those films play as HDR10 (nothing to change here; the TV or its HDR10+ mode).
        val shown = pictures.filter { it.answer == Answer.YES }.map { it.format }.toSet()
        if ("HDR10" in shown && pictures.any { it.format == "HDR10Plus" && it.answer == Answer.NO }) add(TestAdvice(
            "The TV showed HDR10 but not HDR10+: HDR10+ films play as HDR10 here. If the TV has HDR10+, check that its HDR10+ (or dynamic tone mapping) setting is on for this input.",
        ))
        if (pictures.isNotEmpty() && pictures.none { it.answer == Answer.YES } && pictures.any { it.answer == Answer.NO }) add(TestAdvice(
            "The TV showed no HDR at all. Check the receiver's 4K signal setting (Enhanced on Denon), the TV's enhanced/deep-colour mode for that input, an 18 Gbps cable, and the device's display settings (Dynamic range: Adaptive).",
        ))
        val sounds = seen.values.filter { it.format !in PICTURES && it.format !in NOT_SOUND && !it.format.startsWith(PEAKS_PREFIX) }
        sounds.filter { it.answer == Answer.NO && it.passthrough == true }.forEach {
            add(TestAdvice("${it.title} went out untouched, but the receiver didn't show it: check the receiver's input decode mode (Auto) and that it's the receiver, not the TV, playing the sound."))
        }
        sounds.filter { it.passthrough == false && it.format in AudioPath.BITSTREAM_CODECS }.forEach {
            add(TestAdvice("${it.title} was decoded here rather than sent untouched: the output doesn't take it (on a Fire TV: Display & Sounds → Audio → Surround Sound: Best available)."))
        }
        decodeAdvice(seen.values.filter { it.format in DECODE_FORMATS }, settings)
        grainAdvice(seen.values.filter { it.format == FILM_GRAIN }.maxByOrNull { it.atMs }, settings)
        // The black level: the box and the TV disagree about the colour range.
        seen.values.firstOrNull { it.format == BLACK_LEVEL && it.answer == Answer.NO }?.let {
            add(TestAdvice(
                "The black level looked wrong: the box and the TV disagree about the colour range. Set the box's colour range to Auto or Limited, and the TV's HDMI black level to Auto (Low on some TVs)." +
                    if (rgbRangeSelectable == false) " The TV doesn't follow the box's choice by itself: set both by hand." else "",
            ))
        }
        // Film motion (only a phone answers it): 3:2 judder, the display left at its own rate.
        seen.values.filter { it.format == CADENCE }.maxByOrNull { it.atMs }?.takeIf { it.answer == Answer.NO }?.let {
            if (settings.frameRateMatch != FrameRateMatch.ALWAYS) add(TestAdvice(
                "Films judder here: the display stays at its own rate. Match frame rate switches it to each film's.",
                SettingsChange.MatchFrameRate(FrameRateMatch.ALWAYS), "Set Match frame rate to Always",
            )) else add(TestAdvice(
                "Films judder though Match frame rate is Always: the TV may not take 24 Hz from this input, or its motion setting adds judder.",
            ))
        }
    }

    private fun MutableList<TestAdvice>.grainAdvice(s: SeenClip?, settings: PlaybackSettings) {
        if (s == null || s.answer != Answer.NO || settings.overrides[AV1] == Override.NEVER) return
        val who = s.decoder?.let { " (${decoderKind(it)} decoder)" }.orEmpty()
        add(TestAdvice(
            "AV1's film grain isn't drawn here$who: AV1 films look smoother than they were made. The server can convert AV1 instead (with the grain in the picture), at the cost of converting.",
            SettingsChange.ConvertHere(AV1), "Server converts AV1",
        ))
    }

    private fun MutableList<TestAdvice>.decodeAdvice(decodes: List<SeenClip>, settings: PlaybackSettings) {
        for (s in decodes.sortedBy { it.format }) {
            val how = if (s.error != null) "didn't play" else "stuttered"
            when (s.format) {
                AV1, VP9, MP2 -> when {
                    s.answer == Answer.NO && settings.overrides[s.format] != Override.NEVER ->
                        add(TestAdvice("${s.title} $how here.", SettingsChange.ConvertHere(s.format), "Server converts ${s.title.substringBefore(" (")}"))
                    s.answer == Answer.YES && settings.overrides[s.format] == Override.NEVER ->
                        add(TestAdvice("${s.title} played here, but it's set to Server converts.", SettingsChange.ClearOverride(s.format), "Set ${s.title.substringBefore(" (")} back to Automatic"))
                }
                H264_10BIT -> if (s.answer == Answer.NO && "h264" !in settings.eightBitOnly)
                    add(TestAdvice("${s.title} $how here.", SettingsChange.EightBitOnly("h264"), "Convert 10-bit H.264"))
                H264_422 -> if (s.answer == Answer.NO)
                    add(TestAdvice("${s.title} $how here: for files like it (some cameras'), the playback fixer's Convert this time."))
                INTERLACED -> if (s.answer == Answer.NO && !settings.deinterlaceOnServer)
                    add(TestAdvice("${s.title} looked combed here.", SettingsChange.DeinterlaceOnServer, "Server deinterlaces"))
            }
        }
    }

    /** The user said the TV showed one of the HDR or Dolby Vision clips. */
    fun showedHdr(seen: Map<String, SeenClip>): Boolean =
        seen.values.any { it.format in PICTURES && it.answer == Answer.YES }

    /** What the check says about a file of [hdr] ("HDR10", "DOVI", "HLG") and [audioCodec], for How it plays. */
    fun quoted(seen: Map<String, SeenClip>, hdr: String?, audioCodec: String?): List<String> = buildList {
        hdr?.let { f -> seen.values.filter { it.format == f }.maxByOrNull { it.atMs }?.let { s ->
            add(when (s.answer) {
                Answer.YES -> "You saw the TV show ${s.title.substringBefore(" ·")} in the TV check"
                Answer.NO -> "The TV didn't show ${s.title.substringBefore(" ·")} in the TV check"
                Answer.UNSURE -> "${s.title.substringBefore(" ·")}: not sure in the TV check"
            })
        } }
        audioCodec?.let { c -> seen.values.filter { it.format == c && c !in NOT_SOUND }.maxByOrNull { it.atMs }?.let { s ->
            add(when (s.answer) {
                Answer.YES -> "The receiver showed ${s.title} in the check"
                Answer.NO -> "The receiver didn't show ${s.title} in the check"
                Answer.UNSURE -> "${s.title}: not sure what the receiver showed"
            })
        } }
    }
}
