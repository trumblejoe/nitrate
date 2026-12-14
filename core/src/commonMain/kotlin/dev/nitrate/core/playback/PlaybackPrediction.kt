package dev.nitrate.core.playback

import dev.nitrate.core.words.joined
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.joinedAll
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.formatOneDecimal

/** What the server will do with a file for this device. */
enum class PredictedDelivery(val label: Words, /** In a sentence ("predicted: plays as it is"). */ val lower: Words) {
    DIRECT(words("predict_plays"), words("predict_plays_lower")),
    REMUX(words("predict_repackaged_server"), words("predict_repackaged_server_lower")),
    SOUND_CONVERTED(words("predict_audio_converted_server"), words("predict_audio_converted_server_lower")),
    CONVERTED(words("predict_picture_converted_server"), words("predict_picture_converted_server_lower")),
}

/** The server's side of a prediction (from the profile Nitrate sends): see `ProfileCheck`. */
data class DeliveryVerdict(
    val delivery: PredictedDelivery,
    val reasons: List<Words>,
    /** The codec the sound is converted to, when it is. */
    val convertsSoundTo: String? = null,
)

/** Which decoder shows the picture (or decodes the sound); [plain] is how Info, Settings and reports say it ([Decoders]). */
enum class DecoderTier(val label: Words, val plain: Words, /** [label] in a sentence. */ val lower: Words, /** [plain] in a sentence. */ val plainLower: Words) {
    HARDWARE(words("predict_hardware_decoder"), words("predict_device_s_hardware"), words("predict_hardware_decoder_lower"), words("predict_device_s_hardware_lower")),
    DEVICE_SOFTWARE(words("predict_android_s_software_decoder"), words("predict_android_s_software_decoder"), words("predict_android_s_software_decoder"), words("predict_android_s_software_decoder")),
    NITRATE_SOFTWARE(words("predict_nitrate_s_software_decoder"), words("predict_nitrate_s_ffmpeg"), words("predict_nitrate_s_software_decoder"), words("predict_nitrate_s_ffmpeg")),
    NONE(words("predict_no_picture"), words("predict_nothing"), words("predict_no_picture_lower"), words("predict_nothing_lower")),
}

/** How the sound reaches the speakers. */
enum class SoundRoute(val label: Words) {
    PASSTHROUGH(words("predict_sent_untouched_tv_receiver")),
    DECODED(words("predict_decoded_device")),
    CONVERTED(words("predict_converted_server")),
    NONE(words("predict_no_audio")),
}

/** The display's mode now and the modes it offers (TV only; null on phones). */
data class DisplaySnapshot(val current: DisplayMode, val modes: List<DisplayMode>)

/**
 * How a file will play on this device, worked out before playing from its streams, what the device
 * reports (and the device check confirmed), this device's settings and the display: the server's
 * part (as is, repackaged, sound or picture converted, and why), the decoder, the HDR path, the
 * sound's route, the refresh rate and the subtitles. For How it plays and the playback overview.
 */
data class PlaybackPrediction(
    val delivery: PredictedDelivery,
    val reasons: List<Words>,
    /** "HEVC 4K 10-bit HDR10". */
    val picture: Words?,
    val decoder: DecoderTier,
    val decoderName: String?,
    val hdr: Words?,
    val sound: SoundRoute,
    /** "Dolby Digital Plus 5.1", with why when it's decoded. */
    val soundDetail: Words?,
    val refresh: Words?,
    val subtitles: Words?,
    /** What the device check confirmed (or found wrong) for this kind of file. */
    val checked: List<Words> = emptyList(),
    /** Where the server converts the picture ("Read on the processor, encoded to HEVC on the graphics chip (Intel Quick Sync)"), from its settings ([ServerEncoders]); null when it isn't converted or that isn't known. */
    val conversion: Words? = null,
    /** The audio track as the file has it ("Dolby Digital Plus 5.1"), for [summary]. */
    val soundFormat: String? = null,
) {
    /** Label → text, for How it plays and the overview's detail. */
    fun rows(): List<Pair<Words, Words>> = buildList {
        add(words("predict_server") to (if (reasons.isEmpty()) delivery.label else words("predict_delivery_because", delivery.label, reasons.joinedAll(words("words_semicolon")))))
        conversion?.let { add(words("predict_conversion") to it) }
        picture?.let { add(words("predict_picture") to it) }
        if (decoder != DecoderTier.NONE) add(words("predict_decoder") to (decoderName?.let { words("predict_decoder_named", decoder.label, it) } ?: decoder.label))
        hdr?.let { add(words("predict_hdr") to it) }
        if (sound != SoundRoute.NONE) add(words("predict_sound") to (soundDetail?.let { words("predict_sound_route", it, sound.label) } ?: sound.label))
        refresh?.let { add(words("predict_refresh_rate") to it) }
        subtitles?.let { add(words("predict_subtitles") to it) }
        checked.forEach { add(words("predict_device_check") to it) }
    }

    /** One line for a list: the route, the picture and the sound. */
    val summary: Words
        get() = listOfNotNull(
            delivery.label,
            picture?.let { p -> if (decoder == DecoderTier.HARDWARE || decoder == DecoderTier.NONE) p else words("predict_picture_on", p, decoder.label) },
            when (sound) {
                SoundRoute.PASSTHROUGH -> soundFormat?.let { words("predict_untouched", it) }
                SoundRoute.DECODED -> soundFormat?.let { words("predict_decoded", it) }
                else -> soundDetail // already says what it's converted to
            },
        ).joinedAll()
}

object PlaybackPredictor {

    /** The audio track that would start: the one asked for, else the server's pick, else the default. */
    fun audio(source: MediaSource, audioIndex: Int? = null): MediaStream? =
        source.streams.firstOrNull { it.kind == StreamKind.AUDIO && it.index == (audioIndex ?: source.defaultAudioIndex) }
            ?: source.streams.firstOrNull { it.kind == StreamKind.AUDIO && it.isDefault }
            ?: source.streams.firstOrNull { it.kind == StreamKind.AUDIO }

    /** The subtitle that would start (null: none). */
    fun subtitle(source: MediaSource, subtitleIndex: Int? = null): MediaStream? =
        (subtitleIndex ?: source.defaultSubtitleIndex)?.takeIf { it >= 0 }?.let { i -> source.streams.firstOrNull { it.kind == StreamKind.SUBTITLE && it.index == i } }

    fun predict(
        source: MediaSource,
        verdict: DeliveryVerdict,
        caps: DeviceCapabilities,
        settings: PlaybackSettings,
        audioIndex: Int? = null,
        subtitleIndex: Int? = null,
        display: DisplaySnapshot? = null,
        /** A profile 7 file's kind, as found when it last played here (null: not played yet). */
        dvLayers: DolbyVisionLayers? = null,
        /** How the server converts (null: not known). */
        encoders: ServerEncoders? = null,
    ): PlaybackPrediction {
        val video = source.streams.firstOrNull { it.kind == StreamKind.VIDEO }
        val audio = audio(source, audioIndex)
        val subtitle = subtitle(source, subtitleIndex)
        val converted = verdict.delivery == PredictedDelivery.CONVERTED
        val check = settings.deviceCheck

        // The picture and its decoder: the file's own, or what the server converts it to.
        val outCodec = if (converted) {
            val deviceTakes = listOf("hevc", "h264").firstOrNull { c -> CapabilityRules.videoCodecs(caps, settings).any { it.id == c && it.allowed } } ?: "h264"
            // A server that may not encode HEVC sends H.264 whatever the device takes.
            encoders?.encodesTo(deviceTakes == "hevc") ?: deviceTakes
        } else video?.codec?.lowercase()
        // A converted HDR picture keeps its HDR only in 10-bit HEVC (or AV1) the device takes: H.264 carries none.
        val hdrSource = video?.rangeType?.let { it != "SDR" && it != "Unknown" } == true
        val keepsHdr = converted && hdrSource && !tonemapped(verdict) && outCodec != null && carriesHdr(outCodec, caps, settings)
        val sdrOut = converted && hdrSource && (tonemapped(verdict) || !keepsHdr)
        val picture = video?.let { v ->
            if (converted) when {
                keepsHdr -> words("predict_converted_kept", describe(v), codecLabel(outCodec), hdrName(v.rangeType))
                sdrOut -> words("predict_converted_sdr", describe(v), codecLabel(outCodec))
                else -> words("predict_converted", describe(v), codecLabel(outCodec))
            }
            else describe(v)
        }
        val (tier, decoderName) = when {
            video == null -> DecoderTier.NONE to null
            else -> tier(outCodec, if (converted) null else video, caps, settings)
        }

        val hdr = video?.let { v ->
            when {
                converted && keepsHdr -> words("predict_kept_server_converts_bit", hdrName(v.rangeType), codecLabel(outCodec))
                converted && sdrOut && !tonemapped(verdict) -> {
                    val place = encoders?.toneMapPlace
                    if (outCodec == "h264") place?.let { words("predict_sdr_server_at_h264", it, codecLabel(outCodec)) } ?: words("predict_sdr_server_h264", codecLabel(outCodec))
                    else place?.let { words("predict_sdr_server_at_8bit", it, codecLabel(outCodec)) } ?: words("predict_sdr_server_8bit", codecLabel(outCodec))
                }
                else -> hdrPath(v, verdict, caps, settings, dvLayers, encoders)
            }
        }

        // Sound.
        val processing = listOfNotNull(words("predict_dialogue_boost").takeIf { settings.dialogueBoost }, words("predict_fuller_dialogue").takeIf { settings.fullerDialogue }, words("predict_night_mode").takeIf { settings.nightMode })
        val audioCodec = audio?.codec?.lowercase()
        val audioDesc = audio?.let { a -> listOfNotNull(codecLabel(a.codec), channels(a.channels)).joinToString(" ") }
        val (sound, soundDetail) = when {
            audio == null -> SoundRoute.NONE to null as Words?
            verdict.convertsSoundTo != null -> SoundRoute.CONVERTED to words("predict_converted", audioDesc.orEmpty(), codecLabel(verdict.convertsSoundTo))
            audioCodec in AudioPath.BITSTREAM_CODECS && caps.audio[audioCodec]?.passthrough == true && processing.isEmpty() && audioCodec !in settings.decodeHere -> SoundRoute.PASSTHROUGH to audioDesc?.let { Words.plain(it) }
            audioCodec in AudioPath.BITSTREAM_CODECS -> SoundRoute.DECODED to words("predict_decoded_because", audioDesc.orEmpty(), AudioPath.decodeReason(audioCodec, processing, 1f, outputAccepts = caps.audio[audioCodec]?.passthrough == true, chosen = audioCodec in settings.decodeHere) ?: words("predict_decoded_here"))
            else -> SoundRoute.DECODED to audioDesc?.let { Words.plain(it) }
        }

        val refresh = display?.let { d -> video?.frameRate?.let { fps -> refreshPlan(fps, d, settings, check?.refresh) } }

        val subtitles = subtitle?.let { s ->
            val codec = s.codec?.lowercase()
            when {
                verdict.reasons.any { it.key == dev.nitrate.core.jellyfin.ProfileCheck.SUBTITLES_BURNED || it.key == dev.nitrate.core.jellyfin.ProfileCheck.SUBTITLES_CANT_TRAVEL } -> words("predict_drawn_into_picture_server")
                isStyledSubtitle(codec) -> when (settings.subtitleStyle.styled) {
                    StyledSubtitles.FILE -> words("predict_drawn_here_file_styles")
                    StyledSubtitles.SIMPLE -> words("predict_drawn_here_simplified")
                    StyledSubtitles.MINE -> words("predict_drawn_here_your_subtitle")
                    StyledSubtitles.EXACT -> words("predict_drawn_into_picture_server")
                }
                codec in setOf("pgssub", "dvdsub", "dvbsub", "hdmv_pgs_subtitle", "dvd_subtitle") -> words("predict_shown_they_picture_subtitles")
                else -> words("predict_drawn_here_your_subtitle")
            }
        }

        return PlaybackPrediction(
            delivery = verdict.delivery,
            reasons = verdict.reasons,
            picture = picture,
            decoder = tier,
            decoderName = decoderName,
            hdr = hdr,
            sound = sound,
            soundDetail = soundDetail,
            refresh = refresh,
            subtitles = subtitles,
            checked = check?.let { checked(it, if (converted) null else video, outCodec, audioCodec, sound, video?.rangeType, video?.frameRate?.let { r -> r in 23.5f..24.5f } == true, settings.frameRateMatch) }.orEmpty(),
            conversion = if (converted && video != null && outCodec != null) encoders?.conversion(video.codec, (video.bitDepth ?: 8) > 8, outCodec) else null,
            soundFormat = audioDesc,
        )
    }

    private fun tonemapped(verdict: DeliveryVerdict) = verdict.reasons.any { it.key.startsWith(dev.nitrate.core.jellyfin.ProfileCheck.TONE_MAPPED) }

    /** Whether a conversion to [codec] can keep HDR here: HEVC or AV1, decoded in 10-bit on this device. */
    private fun carriesHdr(codec: String, caps: DeviceCapabilities, settings: PlaybackSettings): Boolean =
        codec in setOf("hevc", "av1") && CapabilityRules.videoLimits(caps, settings).firstOrNull { it.codec == codec }?.tenBit == true

    /** "HDR10", "HLG"; Dolby Vision converted keeps its HDR10 or HLG base. */
    private fun hdrName(range: String?): String = when {
        range == null -> "HDR"
        range.contains("HLG") -> "HLG"
        range.startsWith("DOVI") || range.startsWith("HDR10") -> "HDR10"
        else -> range
    }

    /** Which decoder takes the picture: hardware first, then Android's software one, then Nitrate's. */
    private fun tier(codec: String?, video: MediaStream?, caps: DeviceCapabilities, settings: PlaybackSettings = PlaybackSettings()): Pair<DecoderTier, String?> {
        // Set to Nitrate's decoder in Formats: the device's own is skipped.
        if (codec != null && codec in settings.nitrateDecoder && codec in caps.nitrateDecodes) return DecoderTier.NITRATE_SOFTWARE to null
        val c = codec?.let { caps.video[it] } ?: return DecoderTier.NONE to null
        val tenBit = (video?.bitDepth ?: 8) > 8
        val profile = video?.profile?.lowercase()
        // Above the hardware's level at 1080p or below, where Nitrate's decoder takes what it can't (the profile's limitsAbove).
        val aboveLevel = c.hardware && c.softwareFallback && c.maxLevel != null && codec in CodecLevels.LEVELLED &&
            (video?.level ?: 0) > c.maxLevel && (video?.height ?: 0) in 1..CapabilityRules.SOFTWARE_MAX_HEIGHT && settings.overrides[codec] != Override.ALWAYS
        return when {
            c.decoderName == DeviceCapabilities.SOFTWARE_VIDEO_DECODER -> DecoderTier.NITRATE_SOFTWARE to null
            profile != null && profile in c.missingProfiles && c.softwareProfiles && !(codec == "h264" && settings.overrides[CapabilityRules.H264_422] == Override.NEVER) -> DecoderTier.NITRATE_SOFTWARE to null
            tenBit && !c.tenBit && c.softwareTenBit -> DecoderTier.NITRATE_SOFTWARE to null
            aboveLevel -> DecoderTier.NITRATE_SOFTWARE to null
            !c.hardware -> DecoderTier.DEVICE_SOFTWARE to c.decoderName
            else -> DecoderTier.HARDWARE to c.decoderName
        }
    }

    /** Why profile 7 plays the way it does here, when the playback test chose it. */
    private fun profile7Because(caps: DeviceCapabilities, settings: PlaybackSettings, layers: DolbyVisionLayers?): Words? {
        return CapabilityRules.profile7Choice(caps, settings, layers).because
    }

    private fun hdrPath(v: MediaStream, verdict: DeliveryVerdict, caps: DeviceCapabilities, settings: PlaybackSettings, dvLayers: DolbyVisionLayers? = null, encoders: ServerEncoders? = null): Words? {
        val range = v.rangeType ?: return null
        if (range == "SDR" || range == "Unknown") return null
        if (tonemapped(verdict)) return encoders?.toneMapPlace?.let { words("predict_sdr_server_at_see_above", it) } ?: words("predict_sdr_server_see_above")
        val allowed = CapabilityRules.allowedRangeTypes(caps, settings).toSet()
        val dv = CapabilityRules.hdrFormats(caps, settings).any { it.id == PlaybackSettings.hdrId("DOVI") && it.allowed }
        // A screen without this HDR, whose decoder turns it into SDR here (ToneMapping).
        ToneMapping.transferOf(range)?.takeIf { range in ToneMapping.ranges(caps, settings) && !(range.startsWith("DOVI") && dv) }?.let {
            return words("predict_tone_mapped_sdr_device")
        }
        return when {
            range.startsWith("DOVIWithEL") || v.dvProfile == 7 ->
                (dvLayers?.short ?: words("predict_mel_fel_known_once")).let { kind ->
                    val how = CapabilityRules.profile7(caps, settings, dvLayers).label
                    profile7Because(caps, settings, dvLayers)?.let { words("predict_dv7_because", kind, how, it) } ?: words("predict_dv7", kind, how)
                }
            range.startsWith("DOVI") && dv -> {
                val name = v.dvProfile?.let { words("predict_dv_profile", it) } ?: words("predict_dv")
                if ("DOVI" !in caps.hdr) words("predict_from_server", name, VideoPath.hdrUnreported(
                    caps.hdr, settings.deviceCheck?.seen?.let(TvCheck::showedHdr) == true, caps.model.startsWith("Amazon", ignoreCase = true)))
                else name
            }
            range == "DOVIWithHDR10" || range == "DOVIWithHDR10Plus" -> words("predict_hdr_dolby_vision_s")
            range == "DOVIWithHLG" -> words("predict_hlg_dolby_vision_s")
            range == "DOVIWithSDR" -> words("predict_sdr_dolby_vision_s")
            range == "HDR10Plus" && "HDR10Plus" in allowed -> Words.plain("HDR10+")
            range == "HDR10Plus" -> words("predict_hdr_without_hdr_extras")
            range in allowed && range !in caps.hdr -> words("predict_from_server", range, VideoPath.hdrUnreported(
                caps.hdr, settings.deviceCheck?.seen?.let(TvCheck::showedHdr) == true, caps.model.startsWith("Amazon", ignoreCase = true)))
            range in allowed -> words("predict_text", range)
            else -> Words.plain(range)
        }
    }

    /** What happens to the refresh rate for [fps] on this display with this device's setting. */
    fun refreshPlan(fps: Float, display: DisplaySnapshot, settings: PlaybackSettings, checked: RefreshCheck? = null): Words {
        val now = display.current
        val cadence = DisplayModes.cadence(fps, now.refreshRate)
        val stays = when (cadence) {
            DisplayModes.Cadence.JUDDER -> words("predict_stays_hz_slight_judder", hz(now.refreshRate), hz(fps))
            else -> words("predict_stays_hz_which_suits", hz(now.refreshRate), hz(fps))
        }
        return when (settings.frameRateMatch) {
            FrameRateMatch.OFF -> if (cadence == DisplayModes.Cadence.JUDDER) words("predict_refresh_rate_matching_off", stays) else stays
            FrameRateMatch.SEAMLESS -> if (cadence == DisplayModes.Cadence.JUDDER) words("predict_switches_suit_fps_only", hz(fps), hz(now.refreshRate), hz(fps)) else stays
            FrameRateMatch.ALWAYS -> DisplayModes.best(display.modes, now, fps)?.let { t ->
                // Measured by the device check: surround that the receiver stopped taking after a switch.
                val lost = checked != null && checked.switched && checked.surroundBefore.isNotEmpty() && checked.surroundBackMs == null
                checked?.blackMs?.let { ms ->
                    val s = formatOneDecimal(ms / 1000.0)
                    if (lost) words("predict_switches_black_lost", hz(t.refreshRate), s) else words("predict_switches_black", hz(t.refreshRate), s)
                } ?: if (lost) words("predict_switches_moment_lost", hz(t.refreshRate)) else words("predict_switches_moment", hz(t.refreshRate))
            } ?: if (cadence == DisplayModes.Cadence.JUDDER) words("predict_tv_offers_no_better", stays) else stays
        }
    }

    /** What the device check says about this kind of file. */
    private fun checked(check: DeviceCheck, video: MediaStream?, outCodec: String?, audioCodec: String?, sound: SoundRoute, fileRange: String?, film: Boolean = false, frameRateMatch: FrameRateMatch? = null): List<Words> = buildList {
        val clips = PlaybackTest.CLIPS.associateBy { it.key }
        val codec = video?.codec?.lowercase() ?: outCodec
        if (codec != null) {
            val height = video?.height ?: 1080
            val tenBit = (video?.bitDepth ?: 8) > 8
            val hdr = video?.rangeType?.let { r -> when { r.startsWith("DOVI") -> "DOVI"; r.startsWith("HDR10") -> "HDR10"; r == "HLG" -> "HLG"; else -> null } }
            // The closest clip: same codec, as big or bigger, same bit depth and HDR where there is one.
            val match = check.clips.entries.mapNotNull { (asset, r) -> clips[asset]?.let { it to r } }
                .filter { (c, _) -> c.kind == ClipKind.VIDEO && c.codec == codec }
                .sortedWith(compareBy({ (c, _) -> if (c.height >= height) 0 else 1 }, { (c, _) -> if (c.tenBit == tenBit) 0 else 1 }, { (c, _) -> if (c.hdr == hdr) 0 else 1 }, { (c, _) -> kotlin.math.abs(c.height - height) }))
                .firstOrNull()
            match?.let { (c, r) -> add(r.decoder?.let { words("predict_clip_outcome_by", c.shown, r.outcome.lower, it) } ?: words("predict_clip_outcome", c.shown, r.outcome.lower)) }
        }
        // What the user saw at the TV and receiver for this kind of file (the TV & receiver check).
        val hdrKind = fileRange?.let { r -> when { r.startsWith("DOVI") -> "DOVI"; r.startsWith("HDR10") -> "HDR10"; r == "HLG" -> "HLG"; else -> null } }
        // The person's answers and the phone's alike (the later of the two), the phone's own words quoted; film motion for a film at 24.
        addAll(TvCheck.quoted(check.seen, hdrKind, audioCodec.takeIf { sound == SoundRoute.PASSTHROUGH }, film, frameRateMatch))
        // How its sound kept time passed through (the sound timing check).
        audioCodec?.let { SoundTiming.quoted(check, it) }?.let { add(it) }
        if (audioCodec != null) {
            // The format's plain clip before its 5.1 walk.
            check.clips.entries.filter { (asset, _) -> clips[asset]?.let { it.kind == ClipKind.AUDIO && it.codec == audioCodec && !it.decodedHere } == true }.minByOrNull { (asset, _) -> clips.getValue(asset).channels }?.let { (asset, r) ->
                val label = clips.getValue(asset).shown
                add(when {
                    r.outcome != Outcome.PASSED -> words("predict_clip_outcome", label, r.outcome.lower)
                    r.passthrough == true -> words("predict_went_out_untouched", label)
                    r.passthrough == false && audioCodec in AudioPath.BITSTREAM_CODECS && sound == SoundRoute.PASSTHROUGH -> words("predict_was_decoded_check_though", label)
                    r.passthrough == false -> words("predict_was_decoded_here", label)
                    else -> words("predict_plays_2", label)
                })
            }
        }
    }

    internal fun describe(v: MediaStream): Words = listOfNotNull(
        Words.plain(codecLabel(v.codec)),
        v.height?.let { h -> Words.plain(when { h >= 2000 -> "4K"; h >= 1000 -> "1080" + if (v.isInterlaced) "i" else "p"; h >= 700 -> "720p"; else -> "${h}" + if (v.isInterlaced) "i" else "p" }) },
        v.bitDepth?.takeIf { it > 8 }?.let { Words.plain("$it-bit") },
        v.rangeType?.takeIf { it != "SDR" && it != "Unknown" }?.let { r -> Words.plain(when { r.startsWith("DOVI") -> "Dolby Vision"; r == "HDR10Plus" -> "HDR10+"; else -> r }) },
        v.frameRate?.let { words("lvl_fps", hz(it)) },
        CodecLevels.describeStream(v)?.let { words("lvl_in_brackets", it) },
    ).joined(words("words_space"))

    internal fun channels(n: Int?) = when (n) { null, 0 -> null; 1 -> "1.0"; 2 -> "2.0"; 6 -> "5.1"; 8 -> "7.1"; else -> "$n ch" }

    /** 23.976, 24, 59.94. */
    internal fun hz(v: Float): String {
        val millis = kotlin.math.round(v * 1000).toLong()
        val whole = millis / 1000
        val frac = (millis % 1000).toString().padStart(3, '0').trimEnd('0')
        return if (frac.isEmpty()) "$whole" else "$whole.$frac"
    }
}
