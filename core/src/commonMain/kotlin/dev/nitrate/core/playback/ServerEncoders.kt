package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * How the server converts, as set in Jellyfin (Dashboard → Playback → Transcoding): on the
 * graphics chip or the processor, what it may encode to, and how it turns HDR into SDR. From the
 * Companion for everyone (`/Nitrate/Playback/Encoders`), else from the server's own settings for
 * an admin; so How it plays can say where a conversion runs before playing, and which codec it
 * comes out as.
 */
@Serializable
data class ServerEncoders(
    /** "none", "vaapi", "qsv", "nvenc", "amf", "videotoolbox", "v4l2m2m", "rkmpp". */
    val acceleration: String = "none",
    val hardwareEncoding: Boolean = false,
    /** Codecs the graphics chip decodes (lowercase). */
    val hardwareDecodes: List<String> = emptyList(),
    val hevc10Decode: Boolean = false,
    /** HEVC may be encoded. */
    val hevc: Boolean = true,
    val av1: Boolean = false,
    /** "hardware", "processor", "off"; empty when not known. */
    val toneMapping: String = "",
    val toneMapWith: String = "",
    val preset: String = "",
) {
    private val chip: Boolean get() = acceleration.lowercase() != "none"

    /** "the graphics chip (Intel Quick Sync)" or "the processor". */
    private fun place(onChip: Boolean): Words = if (onChip) words("encoders_place_chip", ServerConversion.accelerationLabel(acceleration)) else words("encoders_place_processor")

    /** Whether the server reads [codec] (10-bit when [tenBit]) on its graphics chip. */
    fun decodesOnChip(codec: String?, tenBit: Boolean): Boolean {
        val c = codec?.lowercase()?.let { if (it == "h265") "hevc" else it } ?: return false
        if (!chip || c !in hardwareDecodes) return false
        return !(c == "hevc" && tenBit) || hevc10Decode
    }

    /** The codec a re-encoded picture comes out as, for a device that takes [deviceHevc]. */
    fun encodesTo(deviceHevc: Boolean): String = if (deviceHevc && hevc) "hevc" else "h264"

    /** "Read on the processor, encoded to HEVC on the graphics chip (Intel Quick Sync)". */
    fun conversion(sourceCodec: String?, tenBit: Boolean, outCodec: String): Words {
        val decode = place(decodesOnChip(sourceCodec, tenBit))
        val encode = place(chip && hardwareEncoding)
        return if (decode == encode) words("encoders_read_encoded_on", codecLabel(outCodec), decode)
        else words("encoders_read_on_encoded_on", decode, codecLabel(outCodec), encode)
    }

    /** Where HDR is turned into SDR, in words; null when not known. */
    val toneMapPlace: Words?
        get() = when (toneMapping) {
            "hardware" -> words("encoders_tonemap_on", place(true))
            "processor" -> words("encoders_tonemap_processor")
            "off" -> words("encoders_tonemap_off")
            else -> null
        }

    companion object {
        /** From `System/Configuration/encoding` (admins), with the Companion's own rules. */
        fun of(enc: JsonObject): ServerEncoders {
            fun text(key: String) = (enc[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            fun flag(key: String) = (enc[key] as? JsonPrimitive)?.booleanOrNull == true
            val accel = (text("HardwareAccelerationType") ?: "none").lowercase()
            val hardware = accel != "none"
            val onChip = (flag("EnableVppTonemapping") && accel in setOf("qsv", "vaapi")) || (flag("EnableVideoToolboxTonemapping") && accel == "videotoolbox")
            val toneMapping = when {
                onChip -> "hardware"
                // On the processor Jellyfin tone-maps whatever the setting says (12.4; the live check sees it).
                !hardware -> "processor"
                flag("EnableTonemapping") -> "hardware"
                else -> "off"
            }
            return ServerEncoders(
                acceleration = accel,
                hardwareEncoding = hardware && flag("EnableHardwareEncoding"),
                hardwareDecodes = if (hardware) (enc["HardwareDecodingCodecs"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }.orEmpty().distinct() else emptyList(),
                hevc10Decode = hardware && flag("EnableDecodingColorDepth10Hevc"),
                hevc = (enc["AllowHevcEncoding"] as? JsonPrimitive)?.booleanOrNull ?: true,
                av1 = flag("AllowAv1Encoding"),
                toneMapping = toneMapping,
                toneMapWith = if (toneMapping == "off") "" else text("TonemappingAlgorithm").orEmpty().lowercase(),
                preset = text("EncoderPreset").orEmpty().lowercase(),
            )
        }
    }
}
