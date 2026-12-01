package dev.nitrate.core.playback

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
) {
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
    ).joinToString(" · ")

    private fun formatName(key: String): String = when (key) {
        "eac3joc" -> "Dolby Digital Plus with Atmos"
        "dtshd" -> "DTS-HD"
        "truehd" -> "Dolby TrueHD"
        else -> codecLabel(key)
    }
}

/** Reads [EdidFacts] from an EDID's bytes (the base block and its CTA-861 extensions). */
object Edid {
    private val HEADER = byteArrayOf(0, -1, -1, -1, -1, -1, -1, 0)

    /** The HDMI Licensing IEEE id that marks the HDMI vendor block (little-endian in the EDID). */
    private const val HDMI_OUI = 0x000C03

    /** Null when [bytes] isn't an EDID. */
    fun parse(bytes: ByteArray): EdidFacts? {
        if (bytes.size < 128 || !bytes.copyOfRange(0, 8).contentEquals(HEADER)) return null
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
        val blocks = minOf(u(126), bytes.size / 128 - 1)
        for (b in 1..blocks) {
            val base = b * 128
            if (u(base) != 0x02) continue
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
                            11 -> formats += "dtshd"
                            12 -> formats += "truehd"
                        }
                    }
                    // Vendor block: HDMI's carries the address and the lip-sync latencies.
                    3 -> if (len >= 5 && (u(i + 1) or (u(i + 2) shl 8) or (u(i + 3) shl 16)) == HDMI_OUI) {
                        address = "${u(i + 4) shr 4}.${u(i + 4) and 15}.${u(i + 5) shr 4}.${u(i + 5) and 15}"
                        if (len >= 10 && u(i + 8) and 0x80 != 0) {
                            video = latency(u(i + 9))
                            audio = latency(u(i + 10))
                        }
                    }
                }
                i += len + 1
            }
        }
        return EdidFacts(name, maker, video, audio, formats.toList(), pcm, address)
    }

    /** A latency byte: 0 not given, 255 no such output, else (value − 1) × 2 ms. */
    private fun latency(v: Int): Int? = if (v == 0 || v == 255) null else (v - 1) * 2

    /** An EDID written as hex text (some boxes' files: "00ffffffffffff00…", spaces and lines allowed); null when it isn't. */
    fun fromHex(text: String): ByteArray? {
        val hex = text.filter { !it.isWhitespace() }
        if (hex.length < 256 || hex.length % 2 != 0 || hex.any { it !in "0123456789abcdefABCDEF" }) return null
        return ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
