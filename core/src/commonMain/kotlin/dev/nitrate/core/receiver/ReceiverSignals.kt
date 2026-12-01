package dev.nitrate.core.receiver

import kotlinx.serialization.Serializable

/** Receiver makers whose network control says what's playing, by the protocol they share. */
@Serializable
enum class ReceiverBrand(val label: String) {
    /** Denon and Marantz: the telnet control port (23), "MS?" for the surround mode it's decoding. */
    DENON("Denon / Marantz"),

    /** Yamaha: MusicCast's HTTP API, `getSignalInfo`. */
    YAMAHA("Yamaha"),

    /** Onkyo, Pioneer (2016 on) and Integra: eISCP on port 60128, "IFAQSTN" for the audio in. */
    ONKYO("Onkyo / Pioneer / Integra"),
}

/** A receiver on the home network to ask what it's playing (kept per device in `PlaybackSettings.receiver`). */
@Serializable
data class ReceiverLink(val brand: ReceiverBrand, val host: String, val name: String = "", val model: String = "") {
    /** "Denon AVR-X3800H (192.168.1.40)". */
    val label: String get() = (name.ifBlank { brand.label }) + " ($host)"
}

/**
 * What the receiver says it's playing: its own words ([raw]), and the sound format they name in
 * Nitrate's terms ([format]: "pcm", "ac3", "eac3", "truehd", "atmos", "dts", "dtshd", "dtsx"; null
 * when the words name a listening mode, not what came in) and its channels where said.
 */
data class ReceiverSignal(val raw: String, val format: String?, val channels: Int? = null) {
    /** "DTS-HD MSTR · 7.1". */
    val label: String get() = raw.trim() + (channels?.let { " · ${ReceiverSignals.channelLabel(it)}" } ?: "")
}

/**
 * Reading receivers' answers (pure, so every maker's words are tested): the format named in a
 * receiver's words, whether that's what a check clip should show, and each protocol's framing.
 * The receiver's own report is the truth the TV and receiver check otherwise asks the user to
 * read off its display.
 */
object ReceiverSignals {
    /**
     * The sound format named in a receiver's words. Listening modes that make surround from
     * anything (Neural:X, Dolby Surround, Pro Logic, Neo:6, stereo, direct) name no format.
     */
    fun formatOf(text: String): String? {
        val t = text.uppercase().replace('_', ' ')
        return when {
            listOf("NEURAL", "NEO:6", "NEO6", "DOLBY SURROUND", "DSUR", "PLII", "PRO LOGIC").any { it in t } -> null
            "DTS:X" in t || "DTS-X" in t || "DTSX" in t || "DTS X" in t -> "dtsx"
            "DTS-HD" in t || "DTS HD" in t || "MASTER AUDIO" in t || "MSTR" in t || "HI RES" in t -> "dtshd"
            "DTS" in t -> "dts"
            "ATMOS" in t -> "atmos"
            "TRUEHD" in t || "TRUE HD" in t || "DOLBY HD" in t -> "truehd"
            "DIGITAL PLUS" in t || "DD+" in t || "DOLBY D+" in t || "E-AC-3" in t || "EAC3" in t -> "eac3"
            "DOLBY DIGITAL" in t || "DOLBY D " in t || t.endsWith("DOLBY D") || "AC-3" in t || "AC3" in t || "DD 5" in t -> "ac3"
            "MULTI CH IN" in t || "MULTI IN" in t || "MCH IN" in t || "PCM" in t || "MULTI CH" in t -> "pcm"
            else -> null
        }
    }

    /** Channels named in a receiver's words ("7.1" → 8, "5.1ch" → 6, "2.0" → 2), if any. */
    fun channelsOf(text: String): Int? =
        Regex("(\\d{1,2})\\.(\\d)(?:\\.(\\d))?").find(text)?.let { m ->
            val main = m.groupValues[1].toInt()
            val sub = m.groupValues[2].toInt()
            val height = m.groupValues[3].toIntOrNull() ?: 0
            (main + sub + height).takeIf { it in 1..24 }
        }

    fun channelLabel(channels: Int): String = when (channels) {
        8 -> "7.1"
        6 -> "5.1"
        2 -> "stereo"
        1 -> "mono"
        else -> "$channels channels"
    }

    /** A signal from a receiver's words. */
    fun signal(text: String): ReceiverSignal? = text.trim().takeIf { it.isNotEmpty() }?.let { ReceiverSignal(it, formatOf(it), channelsOf(it)) }

    /**
     * Whether what the receiver shows is what a check clip of [clipFormat] should make it show
     * ("ac3", "eac3", "truehd", "dts", "pcm"); null when its words don't say (a listening mode).
     * A DTS clip counts on a receiver that names DTS-HD (it carries the core); Dolby Digital Plus
     * and TrueHD count as Atmos (their Atmos versions).
     */
    fun matches(signal: ReceiverSignal, clipFormat: String): Boolean? {
        val shown = signal.format ?: return null
        return when (clipFormat.lowercase()) {
            "dts" -> shown in setOf("dts", "dtshd", "dtsx")
            "dtshd" -> shown in setOf("dtshd", "dtsx")
            "ac3" -> shown == "ac3"
            "eac3", "eac3joc" -> shown == "eac3" || shown == "atmos"
            "truehd" -> shown == "truehd" || shown == "atmos"
            "pcm" -> shown == "pcm"
            else -> null
        }
    }

    // Denon and Marantz: a line per answer, "MS" and the surround mode.

    const val DENON_PORT = 23
    const val DENON_ASK = "MS?\r"

    /** The surround mode from a Denon/Marantz answer's lines ("MSDTS HD MSTR" → "DTS HD MSTR"). */
    fun denon(lines: List<String>): ReceiverSignal? =
        lines.map { it.trim() }.firstOrNull { it.startsWith("MS") && it.length > 2 && !it.startsWith("MSSMART") }
            ?.removePrefix("MS")?.let(::signal)

    /** Newer Denon/Marantz models answer their firmware version ("SSINFFRM 1234-5678-…"); older ones say nothing. */
    const val DENON_FIRMWARE = "SSINFFRM ?\r"

    /** The firmware version from a Denon/Marantz answer's lines, if it gave one. */
    fun denonFirmware(lines: List<String>): String? =
        lines.map { it.trim() }.firstOrNull { it.startsWith("SSINFFRM") }?.removePrefix("SSINFFRM")?.trim()?.takeIf { it.isNotEmpty() && it != "?" }

    /** "SI?": the input playing ("SITV": its TV input, sound back from the TV; "SIMPLAY", "SIBD"…). */
    const val DENON_INPUT = "SI?\r"

    /** The input from a Denon/Marantz answer's lines. */
    fun denonInput(lines: List<String>): dev.nitrate.core.playback.ReceiverInput? =
        lines.map { it.trim() }.firstOrNull { it.startsWith("SI") && it.length > 2 }?.removePrefix("SI")?.trim()?.let {
            dev.nitrate.core.playback.ReceiverInput(it, tv = it.equals("TV", ignoreCase = true))
        }

    // Yamaha MusicCast: `/YamahaExtendedControl/v1/main/getSignalInfo`, JSON.

    /** Yamaha's main zone status, with its `input` ("tv": sound back from the TV; "hdmi1"…). */
    const val YAMAHA_STATUS_PATH = "/YamahaExtendedControl/v1/main/getStatus"

    /** The input from Yamaha's `getStatus` answer. */
    fun yamahaInput(json: String): dev.nitrate.core.playback.ReceiverInput? = runCatching {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
        val input = (root["input"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()
        input.takeIf { it.isNotEmpty() }?.let { dev.nitrate.core.playback.ReceiverInput(it, tv = it.equals("tv", ignoreCase = true) || it.equals("audio_return", ignoreCase = true)) }
    }.getOrNull()

    /** Yamaha's device facts, with its firmware (`system_version`). */
    const val YAMAHA_DEVICE_PATH = "/YamahaExtendedControl/v1/system/getDeviceInfo"

    /** The firmware version from Yamaha's `getDeviceInfo` answer. */
    fun yamahaFirmware(json: String): String? = runCatching {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
        (root["system_version"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    const val YAMAHA_PATH = "/YamahaExtendedControl/v1/main/getSignalInfo"

    /** The audio in from Yamaha's answer: `audio.format` (with `audio.fs`). */
    fun yamaha(json: String): ReceiverSignal? = runCatching {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
        val audio = root["audio"] as? kotlinx.serialization.json.JsonObject ?: return null
        val format = (audio["format"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        signal(format)
    }.getOrNull()

    // Onkyo, Pioneer and Integra: eISCP, ISCP messages wrapped in a 16-byte header.

    const val ONKYO_PORT = 60128
    const val ONKYO_ASK = "IFAQSTN"

    /** "SLIQSTN": the input playing ("SLI12": TV, sound back from the TV). */
    const val ONKYO_INPUT = "SLIQSTN"

    private val ONKYO_INPUTS = mapOf("01" to "CBL/SAT", "02" to "GAME", "05" to "PC", "10" to "BD/DVD", "11" to "STRM BOX", "12" to "TV")

    /** The input from Onkyo's "SLI" answer. */
    fun onkyoInput(messages: List<String>): dev.nitrate.core.playback.ReceiverInput? =
        messages.firstOrNull { it.startsWith("SLI") && it.length >= 5 && it != "SLIN/A" }?.substring(3, 5)?.uppercase()?.let { code ->
            dev.nitrate.core.playback.ReceiverInput(ONKYO_INPUTS[code] ?: "input $code", tv = code == "12")
        }

    /** "FWVQSTN": the firmware version ("FWV1234-5678-…"). */
    const val ONKYO_FIRMWARE = "FWVQSTN"

    /** The firmware version from Onkyo's "FWV" answer. */
    fun onkyoFirmware(messages: List<String>): String? =
        messages.firstOrNull { it.startsWith("FWV") && it.length > 3 && it != "FWVN/A" }?.removePrefix("FWV")?.trim()?.takeIf { it.isNotEmpty() }

    /** An eISCP packet carrying one ISCP command ("IFAQSTN": what audio is coming in). */
    fun eiscp(command: String): ByteArray {
        val data = "!1$command\r".encodeToByteArray()
        val header = byteArrayOf('I'.code.toByte(), 'S'.code.toByte(), 'C'.code.toByte(), 'P'.code.toByte()) +
            int32(16) + int32(data.size) + byteArrayOf(1, 0, 0, 0)
        return header + data
    }

    private fun int32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    /** The ISCP messages in received eISCP bytes ("!1IFA…" → "IFA…"). */
    fun eiscpMessages(bytes: ByteArray): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i + 16 <= bytes.size) {
            if (bytes[i] != 'I'.code.toByte() || bytes[i + 1] != 'S'.code.toByte()) { i++; continue }
            val headerSize = readInt(bytes, i + 4)
            val dataSize = readInt(bytes, i + 8)
            val start = i + headerSize
            val end = (start + dataSize).coerceAtMost(bytes.size)
            if (headerSize < 16 || start > bytes.size) break
            out += bytes.copyOfRange(start, end).decodeToString().trim { it <= ' ' || it == '\u001a' }.removePrefix("!1")
            i = end
        }
        return out
    }

    private fun readInt(b: ByteArray, at: Int) =
        ((b[at].toInt() and 0xff) shl 24) or ((b[at + 1].toInt() and 0xff) shl 16) or ((b[at + 2].toInt() and 0xff) shl 8) or (b[at + 3].toInt() and 0xff)

    /**
     * The audio in from Onkyo's "IFA" answer: comma-separated, the input, its format, its sample
     * rate, its channels, then what it's doing with them ("HDMI 1,Dolby TrueHD,48 kHz,7.1 ch,…").
     */
    fun onkyo(messages: List<String>): ReceiverSignal? {
        val fields = messages.firstOrNull { it.startsWith("IFA") && it.length > 3 }?.removePrefix("IFA")?.split(',') ?: return null
        val format = fields.getOrNull(1)?.trim().orEmpty()
        if (format.isEmpty()) return null
        return ReceiverSignal(format, formatOf(format), fields.getOrNull(3)?.let(::channelsOf))
    }

    // Finding them: SSDP, then the device description's maker and name.

    const val SSDP_SEARCH = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"

    /** The description's address from an SSDP answer's LOCATION header. */
    fun ssdpLocation(answer: String): String? =
        answer.lineSequence().firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }?.substringAfter(':')?.trim()?.takeIf { it.startsWith("http") }

    /** The host in a URL ("http://192.168.1.40:60006/desc.xml" → "192.168.1.40"). */
    fun hostOf(url: String): String = url.substringAfter("://").substringBefore('/').substringBefore(':')

    /** A receiver from its UPnP description (maker, name, model), when it's one Nitrate can ask. */
    fun described(xml: String, host: String): ReceiverLink? {
        fun tag(name: String) = Regex("<$name>([^<]*)</$name>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)?.trim()
        val maker = tag("manufacturer").orEmpty()
        val brand = brandOf(maker) ?: return null
        val model = tag("modelName").orEmpty()
        val name = tag("friendlyName") ?: listOf(maker, model).filter { it.isNotBlank() }.joinToString(" ")
        return ReceiverLink(brand, host, name, model)
    }

    fun brandOf(maker: String): ReceiverBrand? {
        val m = maker.lowercase()
        return when {
            "denon" in m || "marantz" in m || "d&m" in m || "sound united" in m -> ReceiverBrand.DENON
            "yamaha" in m -> ReceiverBrand.YAMAHA
            "onkyo" in m || "pioneer" in m || "integra" in m -> ReceiverBrand.ONKYO
            else -> null
        }
    }
}
