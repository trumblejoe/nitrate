package dev.nitrate.core.playback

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
    val hardwareLabel: String?
        get() = hardware?.let(::accelerationLabel)

    companion object {
        /** Jellyfin's acceleration in words ("qsv" → "Intel Quick Sync", "none" → "the processor"). */
        fun accelerationLabel(id: String): String = when (id.lowercase()) {
            "none" -> "the processor"
            "qsv" -> "Intel Quick Sync"
            "nvenc" -> "NVIDIA"
            "vaapi" -> "VA-API"
            "amf" -> "AMD"
            "videotoolbox" -> "Apple VideoToolbox"
            "v4l2m2m" -> "V4L2"
            "rkmpp" -> "Rockchip"
            else -> id
        }
    }

    /** "Intel Quick Sync" for a part done on the server's graphics hardware, "the processor" for one done in software. */
    private fun where(kind: String?, with: String?): String? = when (kind) {
        "hardware" -> hardwareLabel?.takeIf { hardware?.lowercase() != "none" } ?: with?.let { "graphics hardware ($it)" } ?: "graphics hardware"
        "software" -> "the processor"
        else -> null
    }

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

    /** "Converted to HEVC 3840×2160 on Intel Quick Sync at 41 fps (the film is 23.976 fps: keeps up)". */
    fun describe(filmFps: Float?): String = buildString {
        if (videoDirect == true) append("Picture copied untouched")
        else {
            append("Picture converted")
            videoCodec?.let { append(" to ${codecLabel(it)}") }
            if (width != null && height != null && width > 0) append(" ${width}×$height")
            val p = parts
            // Without the Companion only the server's setting is known: no hardware means the processor does it all.
            if (p == null) hardwareLabel?.let { append(if (hardware?.lowercase() == "none") " on $it" else " on $it (the server's setting)") }
            else {
                val decode = where(p.decode, p.decodeWith)
                val encode = where(p.encode, p.encoder)
                when {
                    decode != null && decode == encode -> append(", decoded and encoded on $decode")
                    else -> {
                        decode?.let { append(", decoded on $it") }
                        encode?.let { append(", encoded on $it") }
                    }
                }
                where(p.toneMap, p.toneMapWith)?.let { append(", HDR turned into SDR on $it") }
                if (p.subtitlesBurnedIn) append(", subtitles burned in")
            }
            fps?.takeIf { it > 0 }?.let { append(if (parts != null) ", running at ${it.toInt()} fps" else " at ${it.toInt()} fps") }
            filmFps?.takeIf { it > 0 && fps != null }?.let { f ->
                append(" (the film is ${PlaybackPredictor.hz(f)} fps: ")
                append(if (keepsUp(f) == true) "keeps up)" else "cannot keep up; expect pauses)")
            }
        }
        append("; audio ")
        append(if (audioDirect == true) "copied untouched" else "converted" + (audioCodec?.let { " to ${codecLabel(it)}" } ?: "") + (PlaybackPredictor.channels(audioChannels)?.let { " $it" } ?: ""))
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
