package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.joined
import kotlinx.serialization.Serializable

/**
 * What the server says it's doing with this device's stream right now (its session's
 * TranscodingInfo): what it copies and converts, on what hardware, how fast, and why.
 */
@Serializable
data class ServerConversion(
    val videoDirect: Boolean? = null,
    val audioDirect: Boolean? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val container: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val audioChannels: Int? = null,
    val bitrate: Int? = null,
    /** "qsv", "nvenc", "vaapi"... or "none" (the processor). */
    val hardware: String? = null,
    /** Frames per second it converts at. */
    val fps: Float? = null,
    val completion: Double? = null,
    val reasons: List<String> = emptyList(),
    /**
     * What the conversion really does with each part, read by the Companion from the server's
     * FFmpeg command (`/Nitrate/Playback/Conversion`); null without the Companion, when [hardware]
     * is only the server's setting.
     */
    val parts: ConversionParts? = null,
) {
    /** The hardware in words. */
    val hardwareLabel: Words?
        get() = hardware?.let(::accelerationLabel)

    companion object {
        /** Jellyfin's acceleration in words ("qsv" → "Intel Quick Sync", "none" → "the processor"). */
        fun accelerationLabel(id: String): Words = when (id.lowercase()) {
            "none" -> words("conv_processor")
            "qsv" -> Words.plain("Intel Quick Sync")
            "nvenc" -> Words.plain("NVIDIA")
            "vaapi" -> Words.plain("VA-API")
            "amf" -> Words.plain("AMD")
            "videotoolbox" -> Words.plain("Apple VideoToolbox")
            "v4l2m2m" -> Words.plain("V4L2")
            "rkmpp" -> Words.plain("Rockchip")
            else -> Words.plain(id)
        }
    }

    /** "Intel Quick Sync" for a part done on the server's graphics hardware, "the processor" for one done in software. */
    private fun where(kind: String?, with: String?): Words? = when (kind) {
        "hardware" -> hardwareLabel?.takeIf { hardware?.lowercase() != "none" } ?: with?.let { words("conv_graphics_with", it) } ?: words("conv_graphics")
        "software" -> words("conv_processor")
        else -> null
    }

    /** Where HDR is turned into SDR ("Intel Quick Sync", "the processor"), read by the Companion; null when it isn't, or not known. */
    val toneMapPlace: Words?
        get() = parts?.let { where(it.toneMap, it.toneMapWith) }

    /**
     * Whether it keeps up with a film of [filmFps]: converting faster than the film plays. Null
     * when there's nothing to judge (copied, or no speed yet).
     */
    fun keepsUp(filmFps: Float?): Boolean? {
        if (videoDirect != false) return null
        val speed = fps?.takeIf { it > 0 } ?: return null
        val film = filmFps?.takeIf { it > 0 } ?: return null
        return speed >= film * 1.05f
    }

    /** "Picture converted to HEVC 3840×2160 on Intel Quick Sync at 41 fps (the film is 23.976 fps: keeps up); audio copied untouched". */
    fun describe(filmFps: Float?): Words {
        val picture: Words = if (videoDirect == true) words("conv_picture_copied") else {
            var head = videoCodec?.let { words("conv_picture_to", codecLabel(it)) } ?: words("conv_picture")
            if (width != null && height != null && width > 0) head = words("conv_size", head, width, height)
            val p = parts
            val speed = fps?.takeIf { it > 0 }?.toInt()
            // Without the Companion only the server's setting is known: no hardware means the processor does it all.
            var line = if (p == null) {
                val on = hardwareLabel?.let { if (hardware?.lowercase() == "none") words("conv_on", head, it) else words("conv_on_setting", head, it) } ?: head
                speed?.let { words("conv_at_fps", on, it) } ?: on
            } else {
                val decode = where(p.decode, p.decodeWith)
                val encode = where(p.encode, p.encoder)
                listOfNotNull(
                    head,
                    if (decode != null && decode == encode) words("conv_decoded_encoded_on", decode) else decode?.let { words("conv_decoded_on", it) },
                    if (decode != null && decode == encode) null else encode?.let { words("conv_encoded_on", it) },
                    toneMapPlace?.let { words("conv_tone_mapped_on", it) },
                    if (p.subtitlesBurnedIn) words("conv_subtitles_burned") else null,
                    speed?.let { words("conv_running_at", it) },
                ).joined(words("words_comma"))
            }
            filmFps?.takeIf { it > 0 && fps != null }?.let { f ->
                line = if (keepsUp(f) == true) words("conv_film_keeps_up", line, PlaybackPredictor.hz(f)) else words("conv_film_behind", line, PlaybackPredictor.hz(f))
            }
            line
        }
        val audio = if (audioDirect == true) words("conv_audio_copied") else {
            val to = listOfNotNull(audioCodec?.let { codecLabel(it) }, PlaybackPredictor.channels(audioChannels)).joinToString(" ")
            if (to.isEmpty()) words("conv_audio_converted") else words("conv_audio_converted_to", to)
        }
        return words("conv_line", picture, audio)
    }
}

/**
 * What a server conversion does with each part, as the Companion reads it from the FFmpeg command
 * the server started ([ServerConversion.parts]).
 */
@Serializable
data class ConversionParts(
    val pictureCopied: Boolean = false,
    /** "hardware" or "software"; null when the picture is copied. */
    val decode: String? = null,
    /** The hardware's FFmpeg name ("qsv", "vaapi", "cuda") or the software decoder. */
    val decodeWith: String? = null,
    /** "hardware", "software" or "copy". */
    val encode: String? = null,
    /** FFmpeg's encoder ("h264_qsv", "libx264"). */
    val encoder: String? = null,
    /** "hardware" or "software" when HDR is turned into SDR; null when it isn't. */
    val toneMap: String? = null,
    val toneMapWith: String? = null,
    val subtitlesBurnedIn: Boolean = false,
    /** FFmpeg's sound encoder ("ac3"), or "copy". */
    val soundEncoder: String? = null,
)
