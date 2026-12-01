package dev.nitrate.core.playback

import kotlin.math.pow
import kotlinx.serialization.Serializable

/**
 * What the HDMI device in front of this box says about itself in its EDID, where the box lets an
 * app read it (some Android TV boxes leave it in a readable system file; most don't, and then
 * there's nothing): its name, its lip-sync latencies (HDMI 1.3+: how long its picture and its
 * sound take, which a receiver passing the picture on should add the TV's to), and the sound
 * formats it lists, Dolby Atmos in Dolby Digital Plus included.
 */
@Serializable
data class EdidFacts(
    /** The name it gives ("LG TV SSCR2", "DENON-AVR"), empty when none. */
    val name: String = "",
    /** The maker's three-letter id ("GSM" for LG, "DON" for Denon). */
    val maker: String = "",
    /** How long its picture takes to show, ms (null: it doesn't say). */
    val videoLatencyMs: Int? = null,
    /** How long its sound takes to play, ms (null: it doesn't say). */
    val audioLatencyMs: Int? = null,
    /** The sound formats it lists ([AvSync.outputLabel] keys: "ac3", "eac3", "eac3joc", "dts", "dtshd", "truehd"). */
    val formats: List<String> = emptyList(),
    /** The most PCM channels it takes. */
    val pcmChannels: Int? = null,
    /** Where it sits on the HDMI chain ("1.0.0.0": straight into the TV's first input; "1.1.0.0": behind another device). */
    val address: String = "",
    /** Its DTS-HD entry says DTS:X. */
    val dtsX: Boolean = false,
    /** Its MAT entry says Dolby TrueHD with object audio (Atmos). */
    val truehdAtmos: Boolean = false,
    /** Its speakers, as the speaker allocation block names them ("FL/FR", "FC", "LFE1", "BL/BR", "TpFL/TpFR"…). */
    val speakers: List<String> = emptyList(),
    /** How long its picture and sound take for interlaced video (1080i), ms (null: it doesn't say). */
    val interlacedVideoLatencyMs: Int? = null,
    val interlacedAudioLatencyMs: Int? = null,
    /** The HDR it lists, as Jellyfin names ranges: "HDR10" (PQ), "HLG", "DOVI", "HDR10Plus". */
    val hdr: List<String> = emptyList(),
    /** The brightest it wants content mastered for, cd/m² (its HDR block's desired maximum). */
    val hdrMaxNits: Int? = null,
    /** It takes full or limited range RGB as the source says (Video Capability block's QS bit). */
    val rgbRangeSelectable: Boolean = false,
) {
    /** Its speakers as Nitrate's layouts know them (heights aside), or null when it lists none. */
    val speakerLayout: SpeakerLayout?
        get() {
            if (speakers.isEmpty()) return null
            val pairs = listOf("FL/FR", "BL/BR", "RLC/RRC", "LS/RS", "FLw/FRw", "FLc/FRc", "SiL/SiR")
            val mains = speakers.sumOf { if (it in pairs) 2 else if (it == "FC" || it == "BC") 1 else 0 }
            val sub = "LFE1" in speakers || "LFE2" in speakers
            return when {
                mains >= 7 -> SpeakerLayout.SEVEN_ONE
                mains >= 5 -> SpeakerLayout.FIVE_ONE
                mains >= 3 -> SpeakerLayout.THREE_ONE
                sub -> SpeakerLayout.STEREO_SUB
                else -> SpeakerLayout.STEREO
            }
        }

    /** Its height speakers (the "Tp" ones: top front, top centre, top back…), counted one each. */
    val heightSpeakers: Int get() = speakers.filter { it.startsWith("Tp") }.sumOf { if ('/' in it) 2 else 1 }

    /** The audio sync for interlaced video beyond the progressive one, when it gives both (ms; the sound later when positive). */
    val interlacedExtraMs: Int?
        get() {
            val iv = interlacedVideoLatencyMs ?: return null
            val ia = interlacedAudioLatencyMs ?: return null
            val v = videoLatencyMs ?: return null
            val a = audioLatencyMs ?: return null
            return ((iv - ia) - (v - a)).takeIf { kotlin.math.abs(it) >= AvSync.IN_SYNC_MS }?.let { AudioSync.clamp(kotlin.math.round(it / 5.0).toInt() * 5) }
        }

    /**
     * Where the HDR it lists and what Android reports for this display ([androidHdr], Jellyfin's
     * names) disagree, as notes: a kind it lists that Android doesn't report points at the box's
     * display settings; one Android reports that it doesn't list, at the device in between.
     */
    fun hdrNotes(androidHdr: Set<String>): List<String> {
        if (hdr.isEmpty()) return emptyList()
        val who = name.ifBlank { "The HDMI device" }
        fun named(k: String) = when (k) { "DOVI" -> "Dolby Vision"; "HDR10Plus" -> "HDR10+"; else -> k }
        return buildList {
            val unreported = hdr.filter { it !in androidHdr }
            if (unreported.isNotEmpty()) add("$who lists ${unreported.joinToString(", ") { named(it) }}, but Android doesn't report ${if (unreported.size == 1) "it" else "them"} on this display: the box's display settings (Dolby Vision on; Fire TV: Dynamic range Adaptive)")
            val unlisted = androidHdr.filter { it in setOf("HDR10", "HLG", "DOVI", "HDR10Plus") && it !in hdr }
            if (unlisted.isNotEmpty()) add("Android reports ${unlisted.joinToString(", ") { named(it) }}, but $who doesn't list ${if (unlisted.size == 1) "it" else "them"}: another device in between, or its input's HDR setting off")
        }
    }
    /**
     * The audio sync its latencies call for (positive: the sound later), or null when it doesn't
     * give both or they agree within [AvSync.IN_SYNC_MS].
     */
    val suggestedDelayMs: Int?
        get() {
            val v = videoLatencyMs ?: return null
            val a = audioLatencyMs ?: return null
            // To the nearest 5 ms, as Audio sync is set.
            return (v - a).takeIf { kotlin.math.abs(it) >= AvSync.IN_SYNC_MS }?.let { AudioSync.clamp(kotlin.math.round(it / 5.0).toInt() * 5) }
        }

    /** "LG TV SSCR2 · picture 40 ms, sound 0 ms · Dolby Digital Plus with Atmos, Dolby TrueHD, DTS-HD MA / DTS:X, PCM 8 ch". */
    fun describe(): String = listOfNotNull(
        name.ifBlank { maker }.takeIf { it.isNotBlank() },
        listOfNotNull(videoLatencyMs?.let { "picture $it ms" }, audioLatencyMs?.let { "sound $it ms" }).takeIf { it.isNotEmpty() }?.joinToString(", "),
        (formats.map { formatName(it) } + listOfNotNull(pcmChannels?.let { "PCM $it ch" })).takeIf { it.isNotEmpty() }?.joinToString(", "),
        speakerLayout?.let { l -> "speakers ${l.label}" + (heightSpeakers.takeIf { it > 0 }?.let { ".$it" } ?: "") },
        hdr.takeIf { it.isNotEmpty() }?.joinToString(", ") { when (it) { "DOVI" -> "Dolby Vision"; "HDR10Plus" -> "HDR10+"; else -> it } }
            ?.let { h -> h + (hdrMaxNits?.let { " (up to $it nits)" } ?: "") },
    ).joinToString(" · ")

    /**
     * This device as a sound output, for a computer that knows no output of its own: a receiver,
     * soundbar or TV over HDMI, one that lists a surround format or more than two channels; null
     * for a plain monitor (it would make every PC screen a "receiver" in the shared records).
     */
    fun asOutput(): SoundOutput? =
        if (name.isBlank() || (formats.isEmpty() && (pcmChannels ?: 0) <= 2)) null
        else SoundOutput(OutputKind.HDMI, name.trim(), pcmChannels)

    /**
     * Where what the HDMI device lists and what Android says this box sends it untouched
     * ([SoundOutput.claims]) disagree, as notes. Only for a device the box is plugged straight
     * into ([OutputKind.HDMI]): over ARC/eARC the EDID read is the TV's, not the receiver's.
     * A format it lists that the box doesn't send points at the box or its sound settings; one the
     * box says it sends that the device doesn't list points at the device's input settings.
     */
    fun disagreements(output: SoundOutput?): List<String> {
        if (output?.kind != OutputKind.HDMI) return emptyList()
        val who = name.ifBlank { output.name.ifBlank { "The HDMI device" } }
        val claims = output.claims.toSet()
        val compared = listOf("ac3", "eac3", "eac3joc", "dts", "dtshd", "truehd")
        return buildList {
            val unsent = compared.filter { it in formats && it !in claims }
            if (unsent.isNotEmpty()) add("$who lists ${unsent.joinToString(", ") { formatName(it) }}, but this box doesn't send ${if (unsent.size == 1) "it" else "them"} untouched: the box's sound settings (Surround: Auto or Best available, not Stereo or PCM), or the box can't")
            val unlisted = compared.filter { it in claims && it !in formats }
            if (unlisted.isNotEmpty()) add("This box says it can send ${unlisted.joinToString(", ") { formatName(it) }} untouched, but $who doesn't list ${if (unlisted.size == 1) "it" else "them"}: the device's input settings, or another device in between")
        }
    }

    private fun formatName(key: String): String = when (key) {
        "eac3joc" -> "Dolby Digital Plus with Atmos"
        "dtshd" -> if (dtsX) "DTS-HD and DTS:X" else "DTS-HD"
        "truehd" -> if (truehdAtmos) "Dolby TrueHD with Atmos" else "Dolby TrueHD"
        else -> codecLabel(key)
    }
}

/** Reads [EdidFacts] from an EDID's bytes (the base block and its CTA-861 extensions). */
object Edid {
    private val HEADER = byteArrayOf(0, -1, -1, -1, -1, -1, -1, 0)

    /** The HDMI Licensing IEEE id that marks the HDMI vendor block (little-endian in the EDID). */
    private const val HDMI_OUI = 0x000C03

    /** Whether the 128-byte block at [base] adds up (every byte, its checksum included, to 0 mod 256). */
    fun blockValid(bytes: ByteArray, base: Int): Boolean =
        base + 128 <= bytes.size && (base until base + 128).sumOf { bytes[it].toInt() and 0xFF } % 256 == 0

    /** Null when [bytes] isn't an EDID, or its base block doesn't add up (a half-read or damaged file). */
    fun parse(bytes: ByteArray): EdidFacts? {
        if (bytes.size < 128 || !bytes.copyOfRange(0, 8).contentEquals(HEADER) || !blockValid(bytes, 0)) return null
        fun u(i: Int) = bytes[i].toInt() and 0xFF
        val makerBits = (u(8) shl 8) or u(9)
        val maker = listOf((makerBits shr 10) and 31, (makerBits shr 5) and 31, makerBits and 31)
            .joinToString("") { if (it in 1..26) ('A' + it - 1).toString() else "" }
        // The display name: a descriptor tagged 0xFC among the base block's four.
        val name = (54 until 126 step 18).firstNotNullOfOrNull { d ->
            if (u(d) == 0 && u(d + 1) == 0 && u(d + 3) == 0xFC) {
                (d + 5 until d + 18).map { u(it) }.takeWhile { it != 0x0A && it != 0 }.map { it.toChar() }.joinToString("").trim()
            } else null
        }.orEmpty()
        var video: Int? = null
        var audio: Int? = null
        var address = ""
        val formats = linkedSetOf<String>()
        var pcm: Int? = null
        var dtsX = false
        var truehdAtmos = false
        val speakers = linkedSetOf<String>()
        var iVideo: Int? = null
        var iAudio: Int? = null
        val hdr = linkedSetOf<String>()
        var maxNits: Int? = null
        var rgbSelectable = false
        // HDMI 2.1 TVs may give older devices a count of 1 here and the real one in an override
        // block (HF-EEODB) at the start of the first CTA extension.
        val blocks = minOf(eeodbCount(bytes) ?: u(126), bytes.size / 128 - 1)
        for (b in 1..blocks) {
            val base = b * 128
            // A block that doesn't add up is skipped: better nothing than a made-up latency.
            if (u(base) != 0x02 || !blockValid(bytes, base)) continue
            val dtd = u(base + 2).takeIf { it in 4..127 } ?: continue
            var i = base + 4
            while (i < base + dtd) {
                val tag = u(i) shr 5
                val len = u(i) and 31
                // A block running past the data blocks (or the checksum) is a broken EDID: stop there.
                if (i + len >= base + dtd.coerceAtMost(127)) break
                when (tag) {
                    // Audio: three bytes per format.
                    1 -> for (s in 0 until len / 3) {
                        val o = i + 1 + s * 3
                        val code = (u(o) shr 3) and 15
                        val channels = (u(o) and 7) + 1
                        when (code) {
                            1 -> pcm = maxOf(pcm ?: 0, channels)
                            2 -> formats += "ac3"
                            7 -> formats += "dts"
                            10 -> { formats += "eac3"; if (u(o + 2) and 1 == 1) formats += "eac3joc" }
                            // Byte 3: DTS-HD's bit 1 is DTS:X, MAT's bit 0 is TrueHD with object audio (Atmos).
                            11 -> { formats += "dtshd"; if (u(o + 2) and 2 != 0) dtsX = true }
                            12 -> { formats += "truehd"; if (u(o + 2) and 1 != 0) truehdAtmos = true }
                        }
                    }
                    // Vendor block: HDMI's carries the address and the lip-sync latencies.
                    3 -> if (len >= 5 && (u(i + 1) or (u(i + 2) shl 8) or (u(i + 3) shl 16)) == HDMI_OUI) {
                        address = "${u(i + 4) shr 4}.${u(i + 4) and 15}.${u(i + 5) shr 4}.${u(i + 5) and 15}"
                        if (len >= 10 && u(i + 8) and 0x80 != 0) {
                            video = latency(u(i + 9))
                            audio = latency(u(i + 10))
                            // Interlaced latencies follow, when it gives them too.
                            if (len >= 12 && u(i + 8) and 0x40 != 0) {
                                iVideo = latency(u(i + 11))
                                iAudio = latency(u(i + 12))
                            }
                        }
                    }
                    // Speaker allocation: three bytes of speaker bits (CTA-861).
                    4 -> for (byte in 0 until minOf(3, len)) {
                        val bits = u(i + 1 + byte)
                        SPEAKER_BITS[byte].forEachIndexed { bit, nameOf -> if (nameOf != null && bits and (1 shl bit) != 0) speakers += nameOf }
                    }
                    // Extended blocks: the next byte says which.
                    7 -> if (len >= 2) when (u(i + 1)) {
                        // Video capability: bit 6 says the RGB range follows the source's choice.
                        0 -> rgbSelectable = u(i + 2) and 0x40 != 0
                        // Vendor video blocks: Dolby Vision, HDR10+.
                        1 -> if (len >= 4) when (u(i + 2) or (u(i + 3) shl 8) or (u(i + 4) shl 16)) {
                            0x00D046 -> hdr += "DOVI"
                            0x90848B -> hdr += "HDR10Plus"
                        }
                        // HDR static metadata: transfer functions, then (optionally) the desired maximum.
                        6 -> {
                            val eotf = u(i + 2)
                            if (eotf and 4 != 0) hdr += "HDR10"
                            if (eotf and 8 != 0) hdr += "HLG"
                            if (len >= 4 && u(i + 4) != 0) maxNits = kotlin.math.round(50.0 * 2.0.pow(u(i + 4) / 32.0)).toInt()
                        }
                    }
                }
                i += len + 1
            }
        }
        // HDR10 first, as Jellyfin lists ranges.
        val hdrOrder = listOf("HDR10", "HLG", "DOVI", "HDR10Plus")
        return EdidFacts(name, maker, video, audio, formats.toList(), pcm, address, dtsX, truehdAtmos, speakers.toList(), iVideo, iAudio, hdr.sortedBy(hdrOrder::indexOf), maxNits, rgbSelectable)
    }

    /**
     * The extension count an HDMI Forum EDID Extension Override Data Block gives (extended tag 0x78,
     * the first data block of the first CTA extension), or null without one.
     */
    fun eeodbCount(bytes: ByteArray): Int? {
        if (bytes.size < 256) return null
        fun u(i: Int) = bytes[i].toInt() and 0xFF
        if (u(128) != 0x02 || u(130) < 7) return null
        val header = u(132)
        return if (header shr 5 == 7 && (header and 31) >= 2 && u(133) == 0x78) u(134).takeIf { it >= 1 } else null
    }

    /** The speaker allocation block's bits, byte by byte, bit 0 first (CTA-861, as edid-decode names them). */
    private val SPEAKER_BITS = listOf(
        listOf("FL/FR", "LFE1", "FC", "BL/BR", "BC", "FLc/FRc", "RLC/RRC", "FLw/FRw"),
        listOf("TpFL/TpFR", "TpC", "TpFC", "LS/RS", "LFE2", "TpBC", "SiL/SiR", "TpSiL/TpSiR"),
        listOf("TpBL/TpBR", "BtFC", "BtFL/BtFR", "TpLS/TpRS", null, null, null, null),
    )

    /** A latency byte: 0 not given, 255 no such output, else (value − 1) × 2 ms. */
    private fun latency(v: Int): Int? = if (v == 0 || v == 255) null else (v - 1) * 2

    /** An EDID written as hex text (some boxes' files: "00ffffffffffff00…", spaces and lines allowed); null when it isn't. */
    fun fromHex(text: String): ByteArray? {
        val hex = text.filter { !it.isWhitespace() }
        if (hex.length < 256 || hex.length % 2 != 0 || hex.any { it !in "0123456789abcdefABCDEF" }) return null
        return ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
