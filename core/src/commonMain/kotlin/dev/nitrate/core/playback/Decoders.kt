package dev.nitrate.core.playback

import dev.nitrate.core.words.joined
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan

/**
 * Who does the decoding, in plain words with the decoder's own name in brackets, the same on the
 * player's Info, its trail, Settings and playback reports: this device's hardware, Android's software
 * decoder, Nitrate's FFmpeg, or (sound) the TV or receiver it's passed through to; and what the
 * server does with the file.
 */
object Decoders {
    /**
     * Why the picture's decoder is the one it is, when it isn't this device's hardware: set to
     * Nitrate's decoder in Formats, tried with it after the device's failed, no decoder here, 8-bit
     * hardware with a 10-bit file, a profile or level the hardware doesn't take. Null for hardware,
     * or when it can't be told.
     */
    fun pictureWhy(
        decoderName: String?, codec: String?, caps: DeviceCapabilities, settings: PlaybackSettings,
        bitDepth: Int? = null, profile: String? = null, level: Int? = null, height: Int? = null, triedAfterFailure: Boolean = false,
    ): Words? {
        val name = decoderName ?: return null
        val c = codec?.lowercase() ?: return null
        val label = codecLabel(c)
        return when (tierOf(name)) {
            DecoderTier.HARDWARE, DecoderTier.NONE -> null
            DecoderTier.DEVICE_SOFTWARE -> words("decoders_device_has_no_hardware", label)
            DecoderTier.NITRATE_SOFTWARE -> {
                val v = caps.video[c]
                when {
                    triedAfterFailure -> words("decoders_device_s_decoder_failed")
                    c in settings.nitrateDecoder -> words("decoders_set_nitrate_s_decoder", label)
                    v == null || v.decoderName == DeviceCapabilities.SOFTWARE_VIDEO_DECODER -> words("decoders_device_has_no_decoder", label)
                    (bitDepth ?: 8) > 8 && !v.tenBit -> words("decoders_hardware_decodes_bit_only", label)
                    profile != null && profile.lowercase() in v.missingProfiles -> words("decoders_hardware_does_not_support", label, profile)
                    level != null && v.maxLevel != null && level > v.maxLevel && (height ?: 0) <= CapabilityRules.SOFTWARE_MAX_HEIGHT ->
                        words("decoders_level_above_hardware_s", CodecLevels.label(c, level), CodecLevels.label(c, v.maxLevel))
                    else -> words("decoders_device_s_decoder_did")
                }
            }
        }
    }

    /** Which of them a decoder [name] is (as the player names it: "OMX.MTK…", "c2.android.opus.decoder", "ffmpeg6.0-opus", "FFmpeg (software) vc1"). */
    fun tierOf(name: String): DecoderTier = when {
        name.startsWith(DeviceCapabilities.SOFTWARE_VIDEO_DECODER) || name.startsWith("ffmpeg") || name.startsWith("nitrate.ffmpeg.") -> DecoderTier.NITRATE_SOFTWARE
        name.startsWith("c2.android.") || name.startsWith("OMX.google.") -> DecoderTier.DEVICE_SOFTWARE
        else -> DecoderTier.HARDWARE
    }

    /** "This device's hardware (OMX.MTK.VIDEO.DECODER.AV1)", "Nitrate's FFmpeg (ffmpeg6.0-opus)", "Nitrate's FFmpeg (hevc)". */
    fun describe(name: String): Words {
        val tier = tierOf(name)
        // Nitrate's own label carries no name of its own beyond the codec it decodes.
        val raw = if (name.startsWith(DeviceCapabilities.SOFTWARE_VIDEO_DECODER)) name.removePrefix(DeviceCapabilities.SOFTWARE_VIDEO_DECODER).trim() else name
        return raw.takeIf { it.isNotEmpty() }?.let { words("decoders_named", tier.plain, it) } ?: tier.plain
    }

    /** The sound's decoder: passed through untouched, else [describe] of [name] (null while not known). */
    fun describeSound(name: String?, passedThrough: Boolean): Words? = when {
        passedThrough -> PASSED_THROUGH
        name != null -> describe(name)
        else -> null
    }

    /**
     * What a device reports for a format, in the same words: "c2.android.opus.decoder for stereo;
     * FFmpeg (software) for 5.1 and 7.1" → "Android's software decoder (c2.android.opus.decoder)
     * for stereo; Nitrate's FFmpeg for 5.1 and 7.1".
     */
    fun describeReported(reported: String): Words = reported.split("; ").map { part ->
        val name = part.substringBefore(" for ")
        part.substringAfter(" for ", "").takeIf { it.isNotEmpty() }?.let { words("decoders_for", describe(name), it) } ?: describe(name)
    }.joined(words("words_semicolon"))

    val PASSED_THROUGH = words("decoders_sent_untouched_tv_receiver")

    /** Apple's own player: iOS picks the decoder (VideoToolbox, hardware or software) and names none. */
    val APPLE_PLAYER = words("decoders_apple_s_player_ios")

    /** The picture's decoder in mpv ([d]); [hardware] names the hardware ("This computer's graphics card", "This device's hardware"). */
    fun mpvPicture(d: MpvDecoding, hardware: Any): Words? {
        val codec = d.videoCodec ?: return null
        val hw = d.hwdec?.takeIf { it.isNotBlank() && it != "no" }
        return if (hw != null) words("decoders_mpv_hardware", hardware, hw, codec) else words("decoders_mpv_s_software_decoder", codec)
    }

    /** The sound's decoder in mpv: passed through ("spdif-…" out) to the TV or receiver, else mpv's FFmpeg. */
    fun mpvSound(d: MpvDecoding): Words? = when {
        d.audioOut?.startsWith("spdif") == true -> words("decoders_named", PASSED_THROUGH, d.audioOut)
        d.audioCodec != null -> words("decoders_mpv_s_ffmpeg", d.audioCodec)
        else -> null
    }

    /**
     * Who decodes format [id] here, for Settings: "This device's hardware (OMX…)", "Nitrate's FFmpeg",
     * and for sound the TV or receiver too when it's passed through; null when nothing here does (or an HDR format).
     */
    fun decodedBy(caps: DeviceCapabilities, id: String): Words? {
        caps.video[id]?.let { return describe(it.decoderName) }
        val a = caps.audio[id] ?: return null
        val here = a.decoder?.let(::describeReported)
        return when {
            here != null && a.passthrough -> words("decoders_here_or_passed", here)
            a.passthrough -> words("decoders_sent_untouched_tv_receiver_2")
            else -> here
        }
    }

    /** What the server does with format [id] when it isn't played as it is: converts the sound, or the picture. */
    fun serverConverts(id: String): Words = when {
        id == ToneMapping.ID -> words("decoders_server_tone_maps")
        id in DeviceCapabilities.AUDIO_CODECS -> words("decoders_server_converts_audio")
        else -> words("decoders_server_converts_picture")
    }

    /** What a format allowed here does: plays as it is, or (HDR to SDR) is tone-mapped by this device. */
    fun playsHere(id: String): Words = if (id == ToneMapping.ID) words("decoders_tone_mapped_here") else words("decoders_direct_play")

    /** What the server does with the file: plays as it is, repackages it, or converts the sound only or picture and sound. */
    fun serverWords(plan: PlaybackPlan): Words = when (plan.method) {
        PlayMethod.DIRECT_PLAY -> words("decoders_plays")
        PlayMethod.DIRECT_STREAM -> words("decoders_repackaged_nothing_converted")
        PlayMethod.TRANSCODE -> if (soundOnly(plan)) words("decoders_converting_audio_only_picture") else words("decoders_converting_picture_audio")
    }

    /** The codec a player's video MIME type names ("video/avc" → "h264"), as the server names it; null when unknown. */
    fun videoCodecOf(mime: String?): String? = when (mime?.lowercase()) {
        null -> null
        "video/avc" -> "h264"
        "video/hevc", "video/dolby-vision" -> "hevc"
        "video/av01" -> "av1"
        "video/x-vnd.on2.vp9" -> "vp9"
        "video/x-vnd.on2.vp8" -> "vp8"
        "video/mpeg2" -> "mpeg2video"
        "video/mp4v-es" -> "mpeg4"
        "video/wvc1", "video/x-ms-wmv" -> "vc1"
        else -> null
    }

    /**
     * What the server sends this device, for Info's Server part: the file as it is, repackaged, or
     * converted; while converting, which parts by the server's own [report] once it's in.
     */
    fun sends(plan: PlaybackPlan, report: ServerConversion? = null): Words = when {
        plan.method == PlayMethod.DIRECT_PLAY -> words("decoders_file")
        plan.method == PlayMethod.DIRECT_STREAM -> words("decoders_file_repackaged_nothing_converted")
        report?.videoDirect == false && report.audioDirect == true -> words("decoders_picture_converted_audio")
        report?.videoDirect == true && report.audioDirect == false -> words("decoders_picture_audio_converted")
        report?.videoDirect == false && report.audioDirect == false -> words("decoders_picture_audio_converted_2")
        soundOnly(plan) -> words("decoders_picture_audio_converted")
        else -> words("decoders_converted")
    }

    /** A conversion for sound reasons alone: the server passes the picture through (Jellyfin copies it). */
    fun soundOnly(plan: PlaybackPlan): Boolean =
        plan.method == PlayMethod.TRANSCODE && plan.transcodeReasons.isNotEmpty() && plan.transcodeReasons.all { it.startsWith("Audio") }
}

/**
 * What mpv says decodes the playback (desktop, and iOS when it plays in mpv): `hwdec-current` ("no"
 * or empty: software), `video-format` ("hevc"), `audio-codec-name` ("eac3"), `audio-out-params/format`
 * ("spdif-eac3" when passed through). All null until mpv knows.
 */
data class MpvDecoding(
    val hwdec: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val audioOut: String? = null,
    /** How many channels the sound goes out with (mpv's audio-out-params/channel-count). */
    val audioChannels: Int? = null,
    /** The picture's transfer as decoded and as drawn ("pq", "hlg", "bt.1886"; `video-params/gamma`, `video-target-params/gamma`). */
    val gamma: String? = null,
    val outGamma: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val droppedFrames: Int? = null,
    /** The film's frame rate as the file says it (`container-fps`). */
    val fps: Float? = null,
    /** How fast the network is filling mpv's buffer now, bits a second (`cache-speed`; 0 once it's full). */
    val networkBps: Long? = null,
) {
    /** What the report's summary reads of the picture; null until mpv has one. */
    fun videoPath(serverReport: ServerConversion? = null, convertingTo: Words? = null): VideoPath? = videoCodec?.let {
        VideoPath(
            inCodec = it, inWidth = width, inHeight = height, inRange = rangeOf(gamma), outRange = rangeOf(outGamma),
            droppedFrames = droppedFrames ?: 0, serverReport = serverReport, convertingTo = convertingTo,
        )
    }

    /** Whether the sound goes to the TV or receiver as the file has it (mpv's "spdif-…" output). */
    val untouched: Boolean get() = audioOut?.startsWith("spdif", ignoreCase = true) == true

    /**
     * The picture's path for the trail (Info's Path, a test play): as [videoPath], with the display's
     * [hz] and size, and HDR that mpv drew as SDR said to be tone-mapped here.
     */
    fun trailVideo(display: DisplaySeen?, hz: Float?, subtitles: Words?): VideoPath? = videoPath()?.let { v ->
        v.copy(
            inFps = fps, displayWidth = display?.width, displayHeight = display?.height, displayHz = hz, subtitles = subtitles,
            toneMapped = true.takeIf { v.inRange != null && v.inRange != "SDR" && v.outRange == "SDR" },
        )
    }

    /** The sound's path for the trail: the file's [codec] and [inChannels], sent untouched or decoded here ([processing]: what's done to it). */
    fun trailAudio(codec: String?, inChannels: Int?, processing: Words?): AudioPath? = audioOut?.lowercase()?.let { out ->
        AudioPath(
            inCodec = audioCodec ?: codec, inChannels = inChannels,
            delivery = if (untouched) AudioDelivery.BITSTREAM else AudioDelivery.DECODED,
            outFormat = if (untouched) codecLabel(codec) else when (out.removeSuffix("p")) { "float", "double" -> "PCM float"; "s16" -> "PCM 16-bit"; "s32" -> "PCM 32-bit"; else -> "PCM" },
            outChannels = if (untouched) inChannels else audioChannels,
            processing = listOfNotNull(processing),
        )
    }

    private fun rangeOf(gamma: String?): String? = when (gamma) { null -> null; "pq" -> "HDR10"; "hlg" -> "HLG"; else -> "SDR" }

    /**
     * How the sound goes out, as the audio sync check names it ([AvSync.outputLabel] keys): a format
     * sent untouched (mpv's "spdif-…" output) or decoded here by channels.
     */
    val syncOutput: String
        get() = when (audioOut?.lowercase()) {
            "spdif-ac3" -> "ac3"
            "spdif-eac3" -> "eac3"
            "spdif-dts" -> "dts"
            "spdif-dtshd" -> "dtshd"
            "spdif-truehd" -> "truehd"
            else -> AvSync.pcm(audioChannels ?: 2)
        }

    companion object {
        /** Read through [property] (mpv's property as a string, or null). */
        fun read(property: (String) -> String?): MpvDecoding {
            fun p(name: String) = property(name)?.takeIf { it.isNotBlank() }
            return MpvDecoding(p("hwdec-current"), p("video-format"), p("audio-codec-name"), p("audio-out-params/format"), p("audio-out-params/channel-count")?.toIntOrNull(),
                p("video-params/gamma"), p("video-target-params/gamma"), p("video-params/w")?.toIntOrNull(), p("video-params/h")?.toIntOrNull(), p("frame-drop-count")?.toIntOrNull(),
                p("container-fps")?.toFloatOrNull(), p("cache-speed")?.toDoubleOrNull()?.let { (it * 8).toLong() })
        }
    }
}
