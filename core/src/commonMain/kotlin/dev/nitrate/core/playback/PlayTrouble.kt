package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.joinedAll
import kotlinx.serialization.Serializable

/**
 * How one way of playing has gone on this device, counted from real viewing (never test clips):
 * plays long enough to judge ([PlayTrouble.MIN_PLAY_MS]), and how many of them had each trouble.
 * Kept per device in [PlaybackSettings.troubles], sent in the device's summary to its admin.
 */
@Serializable
data class TroubleTally(
    /** The way in words ("DENON-AVR (HDMI) · DTS-HD MA / DTS:X untouched", "Picture · HEVC 10-bit HDR10 4K"). */
    val label: Words = Words.NONE,
    val plays: Int = 0,
    /** Sound: sound and picture drifted apart, or the sound's clock kept jumping back and forth. */
    val drifted: Int = 0,
    /** Sound: the sound kept running dry, or its output restarted. */
    val dropouts: Int = 0,
    /** Picture: frames dropped again and again. */
    val jerky: Int = 0,
    val lastMs: Long = 0,
) {
    val troubled: Int get() = maxOf(drifted, dropouts, jerky)
}

/** What one play showed, as it closed. */
data class PlayOutcome(
    /** [AvSync.deviceKey] of the sound output it played on. */
    val device: String,
    val deviceLabel: Words,
    /** How the sound went out ([AvSync.outputLabel]'s keys: "pcm6", "dtshd", "truehd"…); null: not known. */
    val output: String?,
    /** How long it played smoothly enough to judge (at normal speed, not buffering). */
    val playedMs: Long,
    val drifted: Boolean,
    val dropouts: Boolean,
    val jerky: Boolean,
    /** How the picture played here ([PlayTrouble.pictureKey]); null when the server converted it (nothing here to fix). */
    val picture: String? = null,
)

/** A fix worth offering, from what real plays showed. */
data class TroubleSuggestion(
    val key: String,
    val tally: TroubleTally,
    /** "DTS-HD MA / DTS:X drifted in 3 of 4 plays", "HEVC 10-bit HDR10 4K stuttered in 3 of 4 plays". */
    val headline: Words,
    /** The codec to decode here instead of sending untouched ("dts", "truehd"…), when that's the fix. */
    val decode: String?,
    /** The fix ([SettingsChange]): decode here for sound, convert above 1080p / 10-bit / always for pictures. */
    val fix: SettingsChange? = null,
    /** The fix's button: "Decode here", "Convert above 1080p", "Convert 10-bit", "Server converts". */
    val fixLabel: Words? = null,
)

/**
 * Trouble counted from real viewing: the sound per sound output and way it goes out, the picture
 * per way it plays here (codec, bit depth, range, size, hardware or software decoder). Nothing
 * changes by itself (the project's rule: a format is only converted or decoded by the user's
 * choice): a way that most plays had trouble with is offered a fix ([suggestions]), which the user
 * takes or dismisses ([dismissed] starts the count again).
 */
object PlayTrouble {
    /** A play shorter than this (smooth, normal-speed time) says too little to count. */
    const val MIN_PLAY_MS = 5 * 60_000L

    /** Plays needed before anything is offered. */
    const val MIN_PLAYS = 3

    /** A play's dropped frames count as trouble past this many a minute. */
    const val JERKY_PER_MINUTE = 10

    /** Most tallies kept (oldest go first). */
    const val MAX_TALLIES = 40

    /** Picture tallies' keys start with this. */
    const val PICTURE = "picture"

    fun key(device: String, output: String) = "$device|$output"

    /**
     * How a picture plays here: "picture|hevc|10|hdr10|2160|hw" (codec, bit depth, range or "sdr",
     * size class "2160"/"1080"/"sd", hardware or software decoder), and "|422" after it for H.264 with
     * a 4:2:2 or 4:4:4 profile ([CapabilityRules.H264_422]), which has a fix of its own.
     */
    fun pictureKey(codec: String, bits: Int?, range: String?, height: Int, software: Boolean): String =
        pictureKey(codec, bits, range, height, if (software) DecoderTier.NITRATE_SOFTWARE else DecoderTier.HARDWARE)

    /** As above, by who decoded it: "hw", "sw" (Android's software decoder) or "nitrate" (Nitrate's decoder); [profile] as Jellyfin names it ("High 4:2:2"). */
    fun pictureKey(codec: String, bits: Int?, range: String?, height: Int, decoder: DecoderTier, profile: String? = null): String {
        val size = when {
            height > 1440 -> "2160"
            height > 720 -> "1080"
            else -> "sd"
        }
        val who = when (decoder) {
            DecoderTier.DEVICE_SOFTWARE -> "sw"
            DecoderTier.NITRATE_SOFTWARE -> "nitrate"
            else -> "hw"
        }
        val chroma = CHROMA.takeIf { codec.equals("h264", ignoreCase = true) && profile != null && ("4:2:2" in profile || "4:4:4" in profile) }
        return listOfNotNull(PICTURE, codec.lowercase(), if ((bits ?: 8) >= 10) "10" else "8", range ?: "sdr", size, who, chroma).joinToString("|")
    }

    /** The key's last part for H.264 4:2:2 and 4:4:4. */
    private const val CHROMA = "422"

    private data class Picture(val codec: String, val tenBit: Boolean, val range: String, val size: String, val software: Boolean, val nitrate: Boolean, val chroma: Boolean)

    private fun picture(key: String): Picture? {
        val p = key.split('|')
        if (p.size !in 6..7 || p[0] != PICTURE) return null
        return Picture(p[1], p[2] == "10", p[3], p[4], p[5] == "sw" || p[5] == "nitrate", p[5] == "nitrate", p.getOrNull(6) == CHROMA)
    }

    /** "HEVC 10-bit HDR10 4K", without who decodes it; null for a key that isn't a picture's. */
    fun pictureWhat(key: String): String? {
        val p = picture(key) ?: return null
        val range = when (p.range) {
            "hdr10" -> "HDR10"
            "hdr10plus" -> "HDR10+"
            "hlg" -> "HLG"
            "dovi" -> "Dolby Vision"
            else -> null
        }
        val size = when (p.size) {
            "2160" -> "4K"
            "1080" -> "HD"
            else -> "SD"
        }
        return listOfNotNull(codecLabel(p.codec), "10-bit".takeIf { p.tenBit }, "4:2:2/4:4:4".takeIf { p.chroma }, range, size).joinToString(" ")
    }

    /** Whether [key]'s picture was decoded in software (Android's or Nitrate's decoder). */
    fun pictureInSoftware(key: String): Boolean = picture(key)?.software == true

    /** "HEVC 10-bit HDR10 4K", "· software" when decoded in software. */
    fun pictureLabel(key: String): Words {
        val p = picture(key) ?: return Words.plain(key)
        val what = pictureWhat(key) ?: return Words.plain(key)
        return when {
            p.nitrate -> words("trouble_picture_nitrate", what)
            p.software -> words("trouble_picture_software", what)
            else -> Words.plain(what)
        }
    }

    /** Whether [dropped] frames over [playedMs] of smooth play is trouble. */
    fun jerky(dropped: Int, playedMs: Long): Boolean =
        playedMs > 0 && dropped * 60_000L / playedMs > JERKY_PER_MINUTE

    /** [settings] with [outcome] counted (unchanged when it was too short to judge): its sound way and its picture way. */
    fun record(settings: PlaybackSettings, outcome: PlayOutcome, atMs: Long): PlaybackSettings {
        if (outcome.playedMs < MIN_PLAY_MS) return settings
        fun bump(map: Map<String, TroubleTally>, key: String, label: Words, f: (TroubleTally) -> TroubleTally): Map<String, TroubleTally> {
            val old = map[key] ?: TroubleTally()
            return map + (key to f(old.copy(label = label, plays = old.plays + 1, lastMs = atMs)))
        }
        var all = settings.troubles
        outcome.output?.let { out ->
            all = bump(all, key(outcome.device, out), listOf(outcome.deviceLabel, AvSync.outputLabel(out)).joinedAll()) {
                it.copy(drifted = it.drifted + if (outcome.drifted) 1 else 0, dropouts = it.dropouts + if (outcome.dropouts) 1 else 0)
            }
        }
        outcome.picture?.let { p ->
            all = bump(all, p, words("trouble_picture_way", pictureLabel(p))) { it.copy(jerky = it.jerky + if (outcome.jerky) 1 else 0) }
        }
        val kept = all.entries.sortedByDescending { it.value.lastMs }.take(MAX_TALLIES).associate { it.key to it.value }
        return settings.copy(troubles = kept)
    }

    /** [settings] with [key]'s count started again (the user said Not now, or took the fix). */
    fun dismissed(settings: PlaybackSettings, key: String): PlaybackSettings = settings.copy(troubles = settings.troubles - key)

    /** The codec "Decode here" would take for a way out sent untouched ("dtshd" → "dts"); null for decoded sound. */
    fun codecOf(output: String): String? = when (output) {
        "dts", "dtshd", "dtsuhd" -> "dts"
        "truehd" -> "truehd"
        "eac3", "eac3joc" -> "eac3"
        "ac3" -> "ac3"
        else -> null
    }

    /**
     * The fix for a picture that kept stuttering, the narrowest that helps: decoded in software,
     * the server converts that codec; 4K, the server converts it above 1080p; 10-bit, it converts
     * 10-bit; else it converts that codec. Null when that's already the setting.
     */
    fun pictureFix(key: String, settings: PlaybackSettings, nitrateDecodes: Set<String> = emptySet()): Pair<SettingsChange, Words>? {
        val p = picture(key) ?: return null
        val always = SettingsChange.ConvertHere(p.codec) to words("trouble_server_converts")
        // The step before the server: Nitrate's decoder, where it takes this picture (1080p or less; 10-bit only for H.264).
        val nitrate = (SettingsChange.UseNitrateDecoder(p.codec) to NitrateDecoder.LABEL).takeIf {
            !p.nitrate && p.codec in nitrateDecodes && p.codec !in settings.nitrateDecoder && p.size != "2160" && (!p.tenBit || p.codec == "h264")
        }
        val fix = when {
            // H.264 4:2:2/4:4:4 left to Nitrate's decoder: the server converts those profiles only, not all of H.264.
            p.chroma && p.codec == "h264" -> SettingsChange.ConvertHere(CapabilityRules.H264_422) to words("trouble_server_converts")
            nitrate != null -> nitrate
            // 10-bit H.264 left to Nitrate's decoder by 8-bit hardware: the server converts 10-bit only.
            p.nitrate && p.tenBit && p.codec == "h264" && "h264" !in settings.nitrateDecoder ->
                SettingsChange.EightBitOnly(p.codec) to words("trouble_convert_ten_bit")
            p.software -> always
            p.size == "2160" -> SettingsChange.LimitHeight(p.codec, 1080) to words("trouble_convert_above_1080")
            p.tenBit -> SettingsChange.EightBitOnly(p.codec) to words("trouble_convert_ten_bit")
            else -> always
        }
        val done = when (val c = fix.first) {
            is SettingsChange.ConvertHere -> settings.overrides[c.id] == Override.NEVER && c.id !in settings.nitrateDecoder
            is SettingsChange.UseNitrateDecoder -> c.codec in settings.nitrateDecoder
            is SettingsChange.LimitHeight -> (settings.codecMaxHeight[c.codec] ?: Int.MAX_VALUE) <= c.height || settings.overrides[c.codec] == Override.NEVER
            is SettingsChange.EightBitOnly -> c.codec in settings.eightBitOnly || settings.overrides[c.codec] == Override.NEVER
            else -> false
        }
        return fix.takeUnless { done }
    }

    /**
     * Ways where most plays (at least [MIN_PLAYS]) had trouble, worst first. Sound sent untouched
     * that drifted or dropped out is offered "Decode here"; a picture that kept stuttering, the
     * narrowest conversion ([pictureFix]); anything else is told, with the playback fixer and the
     * checks as the way on.
     */
    fun suggestions(settings: PlaybackSettings, nitrateDecodes: Set<String> = emptySet()): List<TroubleSuggestion> =
        settings.troubles.mapNotNull { (key, t) ->
            if (t.plays < MIN_PLAYS || t.troubled * 2 < t.plays || t.troubled < 2) return@mapNotNull null
            if (key.startsWith("$PICTURE|")) {
                val (fix, label) = pictureFix(key, settings, nitrateDecodes) ?: return@mapNotNull null
                return@mapNotNull TroubleSuggestion(key, t, words("trouble_picture_stuttered", pictureLabel(key), t.jerky, t.plays), null, fix, label)
            }
            val output = key.substringAfterLast('|')
            // Decoded here now: this way out isn't used any more.
            if (codecOf(output)?.let { it in settings.decodeHere } == true) return@mapNotNull null
            val soundTrouble = maxOf(t.drifted, t.dropouts)
            val decode = codecOf(output)?.takeIf { soundTrouble * 2 >= t.plays }
            val headline = when (t.troubled) {
                t.drifted -> words("trouble_sound_drifted", AvSync.outputLabel(output), t.troubled, t.plays)
                t.dropouts -> words("trouble_sound_dropped_out", AvSync.outputLabel(output), t.troubled, t.plays)
                else -> words("trouble_sound_stuttered", AvSync.outputLabel(output), t.troubled, t.plays)
            }
            TroubleSuggestion(key, t, headline, decode, decode?.let { SettingsChange.DecodeHere(it) }, decode?.let { words("trouble_decode_here") })
        }.sortedByDescending { it.tally.troubled.toDouble() / it.tally.plays }

    /** One line per tally for the device's summary ("… · 4 plays: 3 drifted"). */
    fun summaryLines(settings: PlaybackSettings): List<SummaryLine> =
        settings.troubles.values.sortedByDescending { it.lastMs }.map { t ->
            val parts = listOfNotNull(
                words("trouble_drifted", t.drifted).takeIf { t.drifted > 0 },
                words("trouble_dropped_out", t.dropouts).takeIf { t.dropouts > 0 },
                words("trouble_stuttered", t.jerky).takeIf { t.jerky > 0 },
            )
            SummaryLine(
                t.label,
                if (parts.isEmpty()) plural("trouble_plays_fine", t.plays, t.plays) else plural("trouble_plays_with", t.plays, t.plays, parts.joined(words("words_comma"))),
                problem = parts.isNotEmpty(),
            )
        }
}
