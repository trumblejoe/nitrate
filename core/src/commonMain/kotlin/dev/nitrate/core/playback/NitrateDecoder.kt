package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/**
 * Nitrate's own decoder (FFmpeg, `ffmpeg-decoder`) as a choice per format: the step between this
 * device's decoders and the server in the order Nitrate plays things (as it is, the device's
 * hardware, Android's software decoder, Nitrate's decoder, then the server converts). Chosen in
 * Formats ("Nitrate's decoder", [PlaybackSettings.nitrateDecoder]: the device's own decoder is
 * skipped for that format, e.g. one that plays VC-1 with blocks), and tried once by itself when a
 * device decoder fails, before anything is converted. Its pictures keep to 1080p and progressive.
 */
object NitrateDecoder {
    /** Picture formats it decodes (the build's decoders; H.264 10-bit too). */
    val VIDEO = setOf("h264", "mpeg2video", "mpeg4", "vc1", "vp9", "av1")

    /** Sound formats it decodes. */
    val AUDIO = setOf("ac3", "eac3", "dts", "truehd", "alac", "opus", "mp2", "mp3")

    val LABEL = words("ndec_label")

    /** Whether it decodes [id] at all (whether it's built into this app is the device's to say). */
    fun takes(id: String): Boolean = id in VIDEO || id in AUDIO

    /** A picture it takes after a device decoder failed: within 1080p and progressive. */
    fun takesPicture(id: String?, width: Int?, height: Int?, interlaced: Boolean?): Boolean =
        id in VIDEO && (width ?: 0) <= 1920 && (height ?: 0) <= CapabilityRules.SOFTWARE_MAX_HEIGHT && interlaced != true

    /** The format's choice in words: "Automatic", "This device", "Nitrate's decoder", "Server converts". */
    fun label(settings: PlaybackSettings, id: String): Words =
        if (id in settings.nitrateDecoder) LABEL else settings.overrides[id]?.label ?: words("ndec_automatic")

    /**
     * The next choice for [id]: Automatic → This device → Nitrate's decoder (where it takes [id]
     * and it's in this app, [available]) → Server converts → Automatic.
     */
    fun next(settings: PlaybackSettings, id: String, available: Boolean): PlaybackSettings {
        val nitrate = id in settings.nitrateDecoder
        val override = settings.overrides[id]
        fun set(o: Override?, n: Boolean) = settings.copy(
            overrides = if (o == null) settings.overrides - id else settings.overrides + (id to o),
            nitrateDecoder = if (n) settings.nitrateDecoder + id else settings.nitrateDecoder - id,
        )
        // H.264 4:2:2/4:4:4 is Nitrate's decoder or the server's, nothing else: Automatic ↔ Server converts.
        if (id == CapabilityRules.H264_422) return set(if (override == Override.NEVER) null else Override.NEVER, false)
        return when {
            nitrate -> set(Override.NEVER, false)
            override == null -> set(Override.ALWAYS, false)
            override == Override.ALWAYS && available && takes(id) -> set(null, true)
            override == Override.ALWAYS -> set(Override.NEVER, false)
            else -> set(null, false)
        }
    }
}
