package dev.raven.core.playback

import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.words.listed
import dev.raven.core.words.joined
import dev.raven.core.model.MediaStream
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.model.StreamKind
import dev.raven.core.model.SubtitleDelivery
import dev.raven.core.model.subtitleMimeType

/** A change to this device's playback settings that a fix makes. */
sealed interface SettingsChange {
    fun apply(s: PlaybackSettings): PlaybackSettings

    data class Bitrate(val bps: Int) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(maxBitrate = bps)
    }

    data object ResolutionAuto : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(maxResolution = MaxResolution.AUTO)
    }

    data class LiftHeightLimit(val codec: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(codecMaxHeight = s.codecMaxHeight - codec)
    }

    /** The server converts [codec] above [level] on this device (files above it stuttered here). */
    data class LimitLevel(val codec: String, val level: Int) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(codecMaxLevel = s.codecMaxLevel + (codec to level))
    }

    /** The server converts [codec] with more than [refs] reference frames on this device (files with more stuttered here). */
    data class LimitRefs(val codec: String, val refs: Int) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(codecMaxRefs = s.codecMaxRefs + (codec to refs))
    }

    /** Lifts [codec]'s level and reference-frame limits. */
    data class LiftLevelLimits(val codec: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(codecMaxLevel = s.codecMaxLevel - codec, codecMaxRefs = s.codecMaxRefs - codec)
    }

    data class AllowTenBit(val codec: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(eightBitOnly = s.eightBitOnly - codec, tenBitAllowed = s.tenBitAllowed + codec)
    }

    /** Back to Automatic for a format the user had set to Server converts. */
    data class ClearOverride(val id: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(overrides = s.overrides - id)
    }

    /** "This device" for a format the device doesn't claim (or decodes only in software). */
    data class ForceAllow(val id: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(overrides = s.overrides + (id to Override.ALWAYS))
    }

    /** The server burns [kind]'s subtitles ([SubtitleKind.id]) into the picture here: the playback test found they aren't drawn. */
    data class BurnInSubtitles(val kind: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(burnInSubtitles = s.burnInSubtitles + kind)
    }

    /** Decode [codec] on this device instead of passing it through (it drifted from the picture). */
    data class DecodeHere(val codec: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(decodeHere = s.decodeHere + codec)
    }

    /** "Always convert [id] here": the server converts that format on this device from now on (Formats: Server converts). */
    data class ConvertHere(val id: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(overrides = s.overrides + (id to Override.NEVER), ravenDecoder = s.ravenDecoder - id)
    }

    /** The server converts [codec] above [height] on this device (a picture that kept stuttering at 4K). */
    /** [codec] decoded by Raven's decoder on this device, the device's own skipped ([RavenDecoder]). */
    data class UseRavenDecoder(val codec: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(ravenDecoder = s.ravenDecoder + codec, overrides = s.overrides - codec)
    }

    data class LimitHeight(val codec: String, val height: Int) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(codecMaxHeight = s.codecMaxHeight + (codec to height))
    }

    /** The server converts 10-bit [codec] on this device (a 10-bit picture that kept stuttering). */
    data class EightBitOnly(val codec: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(eightBitOnly = s.eightBitOnly + codec, tenBitAllowed = s.tenBitAllowed - codec)
    }

    /** Refresh-rate matching set to [match] (the TV check's film motion juddered: the display stayed at its own rate). */
    data class MatchFrameRate(val match: FrameRateMatch) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(frameRateMatch = match)
    }

    /** The server deinterlaces interlaced video for this device (the TV check's interlaced clip looked combed). */
    data object DeinterlaceOnServer : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(deinterlaceOnServer = true)
    }

    /** The HDMI device's own lip-sync report as this output's starting audio sync ([MeasuredSync.base]). */
    data class UseReportedDelay(val device: String, val label: Words, val delayMs: Int, val interlacedMs: Int? = null) : SettingsChange {
        override fun apply(s: PlaybackSettings) =
            if (device in s.measuredSync) s
            else s.copy(measuredSync = s.measuredSync + (device to MeasuredSync(
                label, base = AudioSync.clamp(delayMs),
                // 1080i's own, beyond the progressive one, where the device gives interlaced latencies too.
                picture = interlacedMs?.let { mapOf(AvSync.INTERLACED to AudioSync.clamp(it)) }.orEmpty(),
            )))
    }

    /** The speakers the HDMI device lists, for [output] ([PlaybackSettings.speakerLayouts]). */
    data class SetSpeakers(val output: String, val layout: SpeakerLayout) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(speakerLayouts = s.speakerLayouts + (output to layout))
    }

    data object AllowDirectPlay : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(allowDirectPlay = true)
    }

    data object AllowDirectStream : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(allowDirectStream = true)
    }
}

/** Something the user can do about how an item plays. */
sealed interface PlaybackFix {
    val label: Words
    /** One line on what happens, or the risk. */
    val detail: Words?

    data class UseVersion(val versionId: String, override val label: Words, override val detail: Words?) : PlaybackFix
    data class UseAudio(val index: Int, override val label: Words, override val detail: Words?) : PlaybackFix
    data class UseSubtitle(val index: Int, override val label: Words, override val detail: Words?) : PlaybackFix
    /** Changes a playback setting (saved for this device) and asks the server again. */
    data class Change(val change: SettingsChange, override val label: Words, override val detail: Words?) : PlaybackFix
    /** Asks the server again without forcing a transcode (after an earlier failure). */
    data class Retry(override val label: Words, override val detail: Words?) : PlaybackFix
    /** Plays the original again from the same spot: nothing converted this time any more. */
    data class PlayOriginal(override val label: Words, override val detail: Words?) : PlaybackFix
    /** Reloads from the same spot the same way, putting sound and picture back in step. */
    data class Resync(override val label: Words, override val detail: Words?) : PlaybackFix
    /** Has the server convert this title from the same spot (this playback only). */
    data class Convert(override val label: Words, override val detail: Words?) : PlaybackFix
    /**
     * Has the server convert only one part from the same spot (this playback only): the sound
     * ([codec] a sound format), the picture passed through untouched, or the picture ([codec] a
     * video format), the original sound copied untouched.
     */
    data class ConvertPart(val codec: String, override val label: Words, override val detail: Words?) : PlaybackFix
}

/** One reason an item doesn't play as it is, in plain words, with what can be done. */
data class PlaybackFinding(
    val title: Words,
    val text: Words,
    val fixes: List<PlaybackFix> = emptyList(),
    /** What only the server's admin can change, when that's the real fix. */
    val adminTip: Words? = null,
)

/** How much of the original reaches the screen. */
enum class PlaybackQuality(val label: Words) {
    ORIGINAL(words("doctor_plays_directly")),
    REPACKAGED(words("doctor_repackaged")),
    SOUND_CONVERTED(words("doctor_audio_converted")),
    PICTURE_CONVERTED(words("doctor_picture_converted")),
}

data class PlaybackDiagnosis(
    val quality: PlaybackQuality,
    /** One sentence on what the server is doing. */
    val summary: Words,
    val findings: List<PlaybackFinding>,
    /** What the server answered, for the media information. */
    val plan: dev.raven.core.model.PlaybackPlan? = null,
    /** How it plays on this device: decoder, HDR, sound, refresh rate, subtitles (How it plays). */
    val prediction: PlaybackPrediction? = null,
) {
    /** True when there's anything to show beyond "it plays as it is". */
    val hasAdvice get() = findings.isNotEmpty()
}

/**
 * Works out why an item doesn't play as it is on this device, from what the server decided (its
 * transcode reasons), the file's streams, what the device reports and this device's playback
 * settings, and turns it into plain sentences with fixes the user can apply in one step.
 */
object PlaybackDoctor {

    /** Whether [plan] plays as it is on a software decoder here: the fixer then offers Convert this time / Always convert. */
    fun softwarePicture(plan: PlaybackPlan, caps: DeviceCapabilities): Boolean =
        plan.method == PlayMethod.DIRECT_PLAY &&
            plan.source.streams.firstOrNull { it.kind == StreamKind.VIDEO }?.codec?.lowercase()?.let { caps.video[it] }?.hardware == false

    fun diagnose(
        plan: PlaybackPlan,
        caps: DeviceCapabilities,
        settings: PlaybackSettings,
        /** True when Raven itself asked for a transcode after direct play failed. */
        forcedTranscode: Boolean = false,
        /** The quality limit this playback has (away, mobile data, lowered); null: the home limit from [settings]. */
        quality: QualityDecision? = null,
        /** Formats this play has the server convert alone (one that failed here, or "Convert this time"). */
        converted: Set<String> = emptySet(),
        /** This play's frames dropped and its smooth playing time (ms) so far: a picture that keeps stuttering. */
        stutter: Pair<Int, Long>? = null,
    ): PlaybackDiagnosis {
        val reasons = plan.transcodeReasons.toSet()
        val streams = plan.source.streams
        val video = streams.firstOrNull { it.kind == StreamKind.VIDEO }
        val audio = streams.firstOrNull { it.index == plan.audioIndex && it.kind == StreamKind.AUDIO }
        val subtitle = streams.firstOrNull { it.index == plan.subtitleIndex && it.kind == StreamKind.SUBTITLE }
        val burnIn = plan.method == PlayMethod.TRANSCODE && subtitle != null &&
            (subtitle.delivery == SubtitleDelivery.ENCODE || "SubtitleCodecNotSupported" in reasons)

        val findings = mutableListOf<PlaybackFinding>()
        val handled = mutableSetOf<String>()
        fun handles(vararg r: String) = r.any { it in reasons }.also { if (it) handled += r }

        if (plan.method != PlayMethod.DIRECT_PLAY) {
            if (!settings.allowDirectPlay) findings += PlaybackFinding(
                words("doctor_direct_play_off"),
                words("doctor_direct_play_turned_off"),
                listOf(PlaybackFix.Change(SettingsChange.AllowDirectPlay, words("doctor_turn_direct_play"), null)),
            )
            if (!settings.allowDirectStream && plan.method == PlayMethod.TRANSCODE) findings += PlaybackFinding(
                words("doctor_repackaging_off"),
                words("doctor_direct_stream_turned_off"),
                listOf(PlaybackFix.Change(SettingsChange.AllowDirectStream, words("doctor_turn_direct_stream"), null)),
            )
        }

        if (forcedTranscode) findings += PlaybackFinding(
            words("doctor_converted_time"),
            words("doctor_playing_file_failed_server"),
            listOf(PlaybackFix.PlayOriginal(words("doctor_play_original"), words("doctor_tries_file_again_from"))),
        )
        // Parts this play has converted alone: the next play tries them here again unless the user says always.
        for (id in converted.sorted()) {
            val name = codecName(id)
            val sound = id in DeviceCapabilities.AUDIO_CODECS
            handled += if (sound) listOf("AudioCodecNotSupported") else listOf("VideoCodecNotSupported", "VideoProfileNotSupported", "VideoLevelNotSupported", "VideoCodecTagNotSupported")
            findings += PlaybackFinding(
                words("doctor_converted_time_2", name),
                if (sound) words("doctor_converted_audio_this_play", name) else words("doctor_converted_picture_this_play", name),
                listOfNotNull(
                    PlaybackFix.PlayOriginal(words("doctor_play_original"), words("doctor_tries_device_again_from", name)),
                    alwaysConvert(id, name, settings),
                ),
            )
        }
        // Played as it is on a software decoder (no hardware one here): the three plain choices.
        if (plan.method == PlayMethod.DIRECT_PLAY && video != null) {
            val codec = video.codec?.lowercase()
            val decoder = codec?.let { caps.video[it] }
            if (codec != null && decoder != null && !decoder.hardware && codec !in converted && settings.overrides[codec] == null) {
                val name = codecName(codec)
                val measured = settings.deviceCheck?.clips?.get(PlaybackTest.libraryKey(codec))
                val check = when {
                    measured == null -> words("doctor_device_check_settings_tools", name)
                    measured.outcome == Outcome.PASSED -> if (measured.dropped > 0) words("doctor_device_check_played_dropped", name, measured.dropped, measured.shown + measured.dropped) else words("doctor_device_check_played_your", name)
                    else -> words("doctor_device_check_found_your", name, measured.dropped, measured.shown + measured.dropped)
                }
                findings += PlaybackFinding(
                    words("doctor_decoded_software_here", name),
                    words("doctor_device_has_no_decoder", name, check),
                    listOfNotNull(
                        PlaybackFix.ConvertPart(codec, words("doctor_convert_time"), words("doctor_from_moment_play_server")),
                        alwaysConvert(codec, name, settings),
                    ),
                )
            }
        }

        if (video != null && stutter != null && plan.method != PlayMethod.TRANSCODE && video.codec?.lowercase() !in converted) {
            stutterFinding(video, caps, settings, stutter.first, stutter.second)?.let { findings += it }
        }

        if (video != null) {
            val codec = video.codec?.lowercase()
            if (codec !in converted && handles("VideoCodecNotSupported", "VideoProfileNotSupported", "VideoLevelNotSupported", "VideoCodecTagNotSupported")) {
                findings += videoCodecFinding(video, codec, caps, settings, plan)
            }
            if (handles("VideoResolutionNotSupported")) findings += resolutionFinding(video, codec, caps, settings, plan)
            if (handles("VideoBitDepthNotSupported")) findings += bitDepthFinding(video, codec, caps, settings, plan)
            if (handles("VideoRangeTypeNotSupported")) findings += rangeFinding(video, caps, settings, plan)
            if (handles("VideoFramerateNotSupported", "RefFramesNotSupported", "AnamorphicVideoNotSupported", "InterlacedVideoNotSupported", "VideoRotationNotSupported")) {
                val what = when {
                    "InterlacedVideoNotSupported" in reasons -> words("doctor_video_interlaced_made_old")
                    "AnamorphicVideoNotSupported" in reasons -> words("doctor_video_uses_stretched_anamorphic")
                    "VideoFramerateNotSupported" in reasons -> words("doctor_video_s_frame_rate")
                    "VideoRotationNotSupported" in reasons -> words("doctor_video_stored_rotated_which")
                    else -> words("doctor_video_uses_more_reference")
                }
                findings += PlaybackFinding(words("doctor_picture_needs_converting"), words("doctor_server_converts_picture", what), liftLevelLimits(video, settings) + versionFixes(plan),
                    adminTip = words("doctor_version_encoded_playback_devices"))
            }
        }

        if (handles("ContainerBitrateExceedsLimit", "VideoBitrateNotSupported", "AudioBitrateNotSupported")) {
            findings += bitrateFinding(plan, settings, quality)
        }

        if (audio != null && audio.codec?.lowercase() !in converted && handles(
                "AudioCodecNotSupported", "AudioChannelsNotSupported", "AudioProfileNotSupported", "AudioSampleRateNotSupported",
                "AudioBitDepthNotSupported", "SecondaryAudioNotSupported", "UnknownAudioStreamInfo",
            )
        ) {
            findings += audioFinding(audio, reasons, streams, caps, settings, pictureTouched = videoTouched(reasons, burnIn, forcedTranscode))
        }
        if (handles("AudioIsExternal")) findings += PlaybackFinding(
            words("doctor_audio_separate_file"),
            words("doctor_audio_track_stored_next"),
            otherAudio(streams, audio, caps, settings, external = false),
        )

        if (burnIn) {
            handled += "SubtitleCodecNotSupported"
            findings += subtitleFinding(subtitle!!, streams, drawsImages = caps.engine != PlayerEngine.APPLE, convertedAnyway = reasons.any { it != "SubtitleCodecNotSupported" })
        }

        if (handles("ContainerNotSupported")) findings += PlaybackFinding(
            words("doctor_repackaged_device"),
            words("doctor_device_does_not_open", plan.source.container?.uppercase()?.let { words("doctor_files", it) } ?: words("doctor_kind_file")),
        )
        if (handles("StreamCountExceedsLimit")) findings += PlaybackFinding(
            words("doctor_too_many_tracks"),
            words("doctor_file_holds_more_tracks"),
        )
        if (handles("UnknownVideoStreamInfo")) findings += PlaybackFinding(
            words("doctor_server_does_not_know"),
            words("doctor_jellyfin_has_not_fully"),
            adminTip = words("doctor_refreshing_item_s_metadata"),
        )
        if (handles("DirectPlayError") && !forcedTranscode) findings += PlaybackFinding(
            words("doctor_direct_play_failed"),
            words("doctor_server_noted_playing_file"),
            listOf(PlaybackFix.Retry(words("doctor_try_direct_play_again"), null)),
        )

        // A format this play depends on whose sources disagree (What this device plays): its fix, first.
        if (plan.method == PlayMethod.TRANSCODE) {
            val ids = listOfNotNull(
                video?.codec?.lowercase()?.takeIf { videoTouched(reasons, false, false) },
                video?.rangeType?.let { rt -> DeviceCapabilities.HDR_FORMATS.firstOrNull { rt == it || (rt.startsWith("DOVI") && it == "DOVI") } }
                    ?.takeIf { "VideoRangeTypeNotSupported" in reasons }?.let(PlaybackSettings::hdrId),
                audio?.codec?.lowercase()?.takeIf { reasons.any { r -> r.startsWith("Audio") } },
            )
            val rows = DevicePlays.rows(caps, settings).filter { it.id in ids && it.disagreement != null }
            rows.forEach { r ->
                findings.add(0, PlaybackFinding(
                    words("doctor_checks_disagree", r.name),
                    words("doctor_disagreement", r.disagreement ?: Words.NONE),
                    listOfNotNull(r.fix?.let { PlaybackFix.Change(it, r.fixLabel ?: words("doctor_change"), words("doctor_saved_device_picture_sound")) }),
                ))
            }
        }

        // Anything the server named that isn't covered above, said as plainly as we can.
        (reasons - handled).forEach { r ->
            findings += PlaybackFinding(Words.plain(r.toReadableReason()), words("doctor_server_gave_reason_convert"), versionFixes(plan))
        }

        val quality = when {
            plan.method == PlayMethod.DIRECT_PLAY -> PlaybackQuality.ORIGINAL
            plan.method == PlayMethod.DIRECT_STREAM -> PlaybackQuality.REPACKAGED
            videoTouched(reasons, burnIn, forcedTranscode) || video == null && audio == null -> PlaybackQuality.PICTURE_CONVERTED
            else -> PlaybackQuality.SOUND_CONVERTED
        }
        val summary = when (quality) {
            PlaybackQuality.ORIGINAL -> words("doctor_file_goes_device_untouched")
            PlaybackQuality.REPACKAGED -> words("doctor_same_picture_audio_server")
            PlaybackQuality.SOUND_CONVERTED -> if (video == null) words("doctor_server_converts_audio_device") else words("doctor_picture_sent_only_audio")
            PlaybackQuality.PICTURE_CONVERTED -> words("doctor_server_re_encodes_picture")
        }
        return PlaybackDiagnosis(quality, summary, findings.filter { plan.method != PlayMethod.DIRECT_PLAY || it.fixes.isNotEmpty() })
    }

    private fun videoTouched(reasons: Set<String>, burnIn: Boolean, forced: Boolean) = burnIn || forced || ConversionSize.pictureReason(reasons)

    private fun codecName(codec: String?): Any = when (codec?.lowercase()) {
        null -> words("doctor_format")
        "hevc", "h265" -> "HEVC"
        "h264", "avc" -> "H.264"
        "av1" -> "AV1"
        "vp9" -> "VP9"
        "vp8" -> "VP8"
        "mpeg2video" -> "MPEG-2"
        "mpeg4" -> "MPEG-4"
        "vc1" -> "VC-1"
        "eac3" -> "Dolby Digital Plus"
        "ac3" -> "Dolby Digital"
        "truehd" -> "Dolby TrueHD"
        "dts" -> "DTS"
        "aac" -> "AAC"
        "flac" -> "FLAC"
        "opus" -> "Opus"
        "pgssub" -> "PGS"
        "dvdsub", "dvd_subtitle" -> "DVD"
        "dvbsub" -> "DVB"
        else -> codec.uppercase()
    }

    private fun rangeName(range: String) = when {
        range.startsWith("DOVI") -> "Dolby Vision"
        range.startsWith("HDR10Plus") -> "HDR10+"
        else -> range
    }

    /** Other versions that would play better here, best first. */
    private fun versionFixes(plan: PlaybackPlan): List<PlaybackFix> =
        plan.versions.filter { it.id != plan.mediaSourceId && (it.directPlay || it.directStream && plan.method == PlayMethod.TRANSCODE) }
            .sortedByDescending { it.directPlay }
            .map { v ->
                PlaybackFix.UseVersion(
                    v.id, words("doctor_play_instead", v.name?.let { "\"$it\"" } ?: words("doctor_another_version")),
                    if (v.directPlay) words("doctor_version_plays_directly_device") else words("doctor_version_only_needs_repackaging"),
                )
            }

    /** The user's own settings that stop [id], with the fixes for each. */
    private fun settingsBlocks(id: String, name: Any, settings: PlaybackSettings): Pair<Words, List<PlaybackFix>>? = when {
        settings.overrides[id] == Override.NEVER ->
            words("doctor_set_server_converts_device", name) to
                listOf(PlaybackFix.Change(SettingsChange.ClearOverride(id), words("doctor_play_original"), words("doctor_sets_back_automatic_device", name)))
        else -> null
    }

    /** "Always convert [name] here", unless it already is. */
    private fun alwaysConvert(id: String, name: Any, settings: PlaybackSettings): PlaybackFix? =
        PlaybackFix.Change(SettingsChange.ConvertHere(id), words("doctor_always_convert_here", name), words("doctor_saved_device_picture_sound_2"))
            .takeIf { settings.overrides[id] != Override.NEVER }

    /** Frames dropped a minute past which this play's picture counts as stuttering (as [PlayTrouble.JERKY_PER_MINUTE]). */
    private const val STUTTER_MIN_MS = 60_000L

    /**
     * The picture keeps dropping frames in this play, played here: tied to the file's level and
     * (H.264) reference frames when they're more than the decoder is rated for, with "Convert this
     * time" and "Always convert above that here"; else said plainly with "Convert this time" alone.
     * Nothing when it isn't stuttering, or a software decoder's own finding says it already.
     */
    fun stutterFinding(video: MediaStream, caps: DeviceCapabilities, settings: PlaybackSettings, dropped: Int, playedMs: Long): PlaybackFinding? {
        if (playedMs < STUTTER_MIN_MS || !PlayTrouble.jerky(dropped, playedMs)) return null
        val codec = video.codec?.lowercase() ?: return null
        val decoder = caps.video[codec] ?: return null
        if (!decoder.hardware) return null
        val name = codecName(codec)
        val perMinute = dropped * 60_000L / playedMs
        val rated = decoder.maxLevel?.takeIf { codec in CodecLevels.LEVELLED }
        val fileLevel = video.level?.takeIf { codec in CodecLevels.LEVELLED }
        val w = video.width
        val h = video.height
        val refs = video.refFrames?.takeIf { codec == "h264" && it > 1 }
        val refsNeed = if (refs != null && w != null && h != null) CodecLevels.h264LevelForRefs(refs, w, h) else null
        val convertNow = PlaybackFix.ConvertPart(codec, words("doctor_convert_time"), words("doctor_from_moment_play_server"))
        val dropping = words("doctor_has_dropped_about_frames", perMinute)
        return when {
            rated != null && fileLevel != null && fileLevel > rated -> PlaybackFinding(
                words("doctor_picture_stutters_file_demands"),
                words("doctor_file_level_device_s", dropping, name, CodecLevels.label(codec, fileLevel), name, CodecLevels.label(codec, rated)),
                listOfNotNull(
                    convertNow,
                    PlaybackFix.Change(
                        SettingsChange.LimitLevel(codec, rated),
                        words("doctor_always_convert_above_level", name, CodecLevels.label(codec, rated)),
                        words("doctor_saved_device_formats_lists"),
                    ).takeIf { (settings.codecMaxLevel[codec] ?: Int.MAX_VALUE) > rated },
                ),
            )
            rated != null && refs != null && w != null && h != null && refsNeed != null && refsNeed > rated -> {
                val holds = CodecLevels.h264MaxRefFrames(rated, w, h)
                PlaybackFinding(
                    words("doctor_picture_stutters_too_many"),
                    listOf(
                        dropping,
                        fileLevel?.let { words("doctor_refs_beyond_labelled", refs, h, CodecLevels.label(codec, refsNeed), CodecLevels.label(codec, it), name, CodecLevels.label(codec, rated), holds) }
                            ?: words("doctor_refs_beyond", refs, h, CodecLevels.label(codec, refsNeed), name, CodecLevels.label(codec, rated), holds),
                    ).joined(words("words_space")),
                    listOfNotNull(
                        convertNow,
                        PlaybackFix.Change(
                            SettingsChange.LimitRefs(codec, holds),
                            words("doctor_always_convert_more_than", name, holds),
                            words("doctor_saved_device_formats_lists"),
                        ).takeIf { (settings.codecMaxRefs[codec] ?: Int.MAX_VALUE) > holds },
                    ),
                )
            }
            else -> PlaybackFinding(
                words("doctor_picture_stutters"),
                listOfNotNull(
                    dropping,
                    if (fileLevel != null && rated != null) {
                        refs?.let { words("doctor_file_level_refs_within", name, CodecLevels.label(codec, fileLevel), it, CodecLevels.label(codec, rated)) }
                            ?: words("doctor_file_level_within_what", name, CodecLevels.label(codec, fileLevel), CodecLevels.label(codec, rated))
                    } else null,
                    words("doctor_having_server_convert_may"),
                ).joined(words("words_space")),
                listOf(convertNow),
            )
        }
    }

    /** "Lift the level limit for H.264" when the user's own level or reference-frame limit is what converts [video]. */
    private fun liftLevelLimits(video: MediaStream, settings: PlaybackSettings): List<PlaybackFix> {
        val codec = video.codec?.lowercase() ?: return emptyList()
        val level = settings.codecMaxLevel[codec]?.takeIf { l -> video.level?.let { it > l } == true }
        val refs = settings.codecMaxRefs[codec]?.takeIf { r -> video.refFrames?.let { it > r } == true }
        if (level == null && refs == null) return emptyList()
        val what = listOfNotNull(level?.let { words("doctor_level", CodecLevels.label(codec, it)) }, refs?.let { words("doctor_reference_frames_2", it) }).let { listed(it) }
        return listOf(PlaybackFix.Change(SettingsChange.LiftLevelLimits(codec), words("doctor_lift_limit", what, codecName(codec)), words("doctor_was_set_because_files")))
    }

    private fun videoCodecFinding(video: MediaStream, codec: String?, caps: DeviceCapabilities, settings: PlaybackSettings, plan: PlaybackPlan): PlaybackFinding {
        val name = codecName(codec)
        codec?.let { settingsBlocks(it, name, settings) }?.let { (text, fixes) ->
            return PlaybackFinding(words("doctor_converted_here", name), text, fixes + versionFixes(plan))
        }
        liftLevelLimits(video, settings).takeIf { it.isNotEmpty() }?.let { lift ->
            return PlaybackFinding(words("doctor_above_your_limit_converted", name), words("doctor_you_chose_have_server", name), lift + versionFixes(plan))
        }
        val decoder = codec?.let { caps.video[it] }
        val detail = listOfNotNull(video.profile, video.bitDepth?.let { "$it-bit" }).joinToString(", ")
        return if (decoder == null) PlaybackFinding(
            words("doctor_device_cannot_decode", name),
            words("doctor_there_no_decoder_device", name),
            versionFixes(plan) + listOfNotNull(
                codec?.takeIf { it in DeviceCapabilities.VIDEO_CODECS }?.let {
                    PlaybackFix.Change(SettingsChange.ForceAllow(it), words("doctor_try_anyway", name), words("doctor_some_devices_play_more"))
                },
            ),
            adminTip = words("doctor_version_h_hevc_would"),
        ) else PlaybackFinding(
            words("doctor_file_beyond_decoder", name),
            if (detail.isNotEmpty()) words("doctor_device_decodes_not_kind_detail", name, detail) else words("doctor_device_decodes_but_not", name),
            versionFixes(plan),
            adminTip = words("doctor_version_encoded_more_common", name),
        )
    }

    private fun resolutionFinding(video: MediaStream, codec: String?, caps: DeviceCapabilities, settings: PlaybackSettings, plan: PlaybackPlan): PlaybackFinding {
        val height = video.height ?: 0
        val name = codecName(codec)
        val size = if (height >= 2000) "4K" else "${height}p"
        val fixes = mutableListOf<PlaybackFix>()
        val reasons = mutableListOf<Words>()
        settings.maxResolution.height?.takeIf { height > it }?.let {
            reasons += words("doctor_device_s_picture_sound", settings.maxResolution.label)
            fixes += PlaybackFix.Change(SettingsChange.ResolutionAuto, words("doctor_set_resolution_limit_auto"), null)
        }
        codec?.let { settings.codecMaxHeight[it] }?.takeIf { height > it }?.let {
            reasons += words("doctor_limited_p_here_set", name, it)
            fixes += PlaybackFix.Change(SettingsChange.LiftHeightLimit(codec), words("doctor_lift_p_limit", it, name), words("doctor_was_set_because_larger", name))
        }
        val decoder = codec?.let { caps.video[it] }
        if (decoder != null && !decoder.hardware && height > CapabilityRules.SOFTWARE_MAX_HEIGHT && settings.overrides[codec] != Override.ALWAYS) {
            reasons += words("doctor_device_decodes_software_only", name)
            fixes += PlaybackFix.Change(SettingsChange.ForceAllow(codec), words("doctor_allow_anyway", size, name), words("doctor_software_decoding_may_stutter"))
        }
        if (decoder != null && height > decoder.maxHeight) reasons += words("doctor_device_s_decoder_only", name, decoder.maxHeight)
        val text = if (reasons.isEmpty()) words("doctor_video_more_than_device", size) else
            words("doctor_video_but_server_scales", size, reasons.joined(words("words_semicolon")))
        return PlaybackFinding(words("doctor_video_too_large_device"), text, fixes + versionFixes(plan))
    }

    private fun bitDepthFinding(video: MediaStream, codec: String?, caps: DeviceCapabilities, settings: PlaybackSettings, plan: PlaybackPlan): PlaybackFinding {
        val name = codecName(codec)
        val fixes = mutableListOf<PlaybackFix>()
        val text = when {
            codec != null && codec in settings.eightBitOnly -> {
                fixes += PlaybackFix.Change(SettingsChange.AllowTenBit(codec), words("doctor_allow_bit", name), words("doctor_was_turned_off_here", name))
                words("doctor_bit_turned_off_device", name)
            }
            codec != null && caps.video[codec]?.softwareTenBit == true && (video.height ?: 0) > CapabilityRules.SOFTWARE_MAX_HEIGHT ->
                words("doctor_device_decodes_bit_only", name, CapabilityRules.SOFTWARE_MAX_HEIGHT, video.height ?: 0)
            codec != null && caps.video[codec]?.tenBit == false -> {
                fixes += PlaybackFix.Change(SettingsChange.AllowTenBit(codec), words("doctor_try_bit", name), words("doctor_many_devices_play_bit"))
                words("doctor_device_does_not_report", name)
            }
            else -> words("doctor_video_bit_more_than", video.bitDepth ?: 10)
        }
        return PlaybackFinding(words("doctor_bit_video"), text, fixes + versionFixes(plan))
    }

    private fun rangeFinding(video: MediaStream, caps: DeviceCapabilities, settings: PlaybackSettings, plan: PlaybackPlan): PlaybackFinding {
        val range = video.rangeType ?: "HDR"
        val name = rangeName(range)
        val id = CapabilityRules.failureCapabilityId(plan, videoFailed = true)
        id?.let { settingsBlocks(it, name, settings) }?.let { (text, fixes) ->
            return PlaybackFinding(words("doctor_converted_here", name), text, fixes + versionFixes(plan))
        }
        val profile5 = range == "DOVI"
        val text = if (profile5) words("doctor_video_dolby_vision_no")
        else words("doctor_display_does_not_show", name)
        return PlaybackFinding(words("doctor_not_shown_display", name), text, versionFixes(plan),
            adminTip = words("doctor_hardware_tone_mapping_server"))
    }

    private fun bitrateFinding(plan: PlaybackPlan, settings: PlaybackSettings, quality: QualityDecision?): PlaybackFinding {
        val bitrate = plan.source.bitrate
        // Away, on mobile data or lowered: that limit, not the home one, made the server send less.
        quality?.takeIf { it.place != NetworkPlace.HOME || it.lowered || it.chosen != null }?.let { q ->
            // Asked for in the player: nothing is wrong, and More is where it's changed.
            q.chosen?.takeIf { !q.lowered }?.let { return PlaybackFinding(words("doctor_quality_chosen"), words("doctor_quality_chosen_detail", PlayerQuality.label(it)), versionFixes(plan)) }
            val why = if (q.lowered) words("doctor_kept_buffering_quality_was", formatBitrate(q.limitBps))
            else if (q.auto) words("doctor_device_s_limit_auto", q.place.lower, formatBitrate(q.limitBps)) else words("doctor_device_s_limit", q.place.lower, formatBitrate(q.limitBps))
            val setting = if (q.place == NetworkPlace.MOBILE_DATA) words("doctor_quality_mobile_data") else words("doctor_quality_away_from_home")
            return PlaybackFinding(
                words("doctor_file_bigger_than_limit"),
                bitrate?.let { words("doctor_file_needs_smaller_stream", formatBitrate(it), why, setting) } ?: words("doctor_server_sends_smaller_stream", why, setting),
                versionFixes(plan),
            )
        }
        val needed = bitrate?.let { b -> PlaybackSettings.BITRATES.filter { it >= b }.minOrNull() }
        val mbps = { b: Int -> if (b >= PlaybackSettings.NO_LIMIT) words("doctor_no_limit") else words("doctor_mbps", (b + 999_999) / 1_000_000) }
        val fixes = buildList<PlaybackFix> {
            if (needed != null && needed > settings.maxBitrate) add(PlaybackFix.Change(SettingsChange.Bitrate(needed), words("doctor_raise_limit", mbps(needed)), words("doctor_only_if_your_connection")))
            addAll(versionFixes(plan))
        }
        val text = when {
            bitrate == null -> words("doctor_file_more_than_bitrate")
            bitrate > settings.maxBitrate -> words("doctor_file_needs_but_device", mbps(bitrate), mbps(settings.maxBitrate))
            else -> words("doctor_file_needs_within_device", mbps(bitrate))
        }
        return PlaybackFinding(words("doctor_file_bigger_than_limit"), text, fixes,
            adminTip = words("doctor_if_you_away_from"))
    }

    private fun audioFinding(audio: MediaStream, reasons: Set<String>, streams: List<MediaStream>, caps: DeviceCapabilities, settings: PlaybackSettings, pictureTouched: Boolean): PlaybackFinding {
        val codec = audio.codec?.lowercase()
        val name = codecName(codec)
        val others = otherAudio(streams, audio, caps, settings, external = true)
        fun reassured(text: Words) = if (pictureTouched) text else listOf(text, words("doctor_picture_not_touched")).joined(words("words_space"))
        codec?.let { settingsBlocks(it, name, settings) }?.let { (text, fixes) ->
            return PlaybackFinding(words("doctor_audio_turned_off_here", name), reassured(text), fixes + others)
        }
        val supported = codec?.let { caps.audio[it]?.supported } == true
        val text = when {
            "AudioChannelsNotSupported" in reasons -> words("doctor_track_has_more_than", audio.channelLayout ?: audio.channels?.let { words("doctor_channels", it) } ?: words("doctor_more_channels"))
            "SecondaryAudioNotSupported" in reasons -> words("doctor_device_only_plays_file")
            !supported -> words("doctor_device_cannot_decode_audio", name)
            else -> words("doctor_track_type_device_s", name)
        }
        return PlaybackFinding(words("doctor_audio_needs_converting"), reassured(text), others)
    }

    /** Audio tracks this device plays as they are, the same language first. */
    private fun otherAudio(streams: List<MediaStream>, current: MediaStream?, caps: DeviceCapabilities, settings: PlaybackSettings, external: Boolean): List<PlaybackFix> =
        streams.filter { s ->
            s.kind == StreamKind.AUDIO && s.index != current?.index && (external || !s.isExternal) &&
                s.codec?.lowercase()?.let { c -> settings.allows(c, caps.audio[c]?.supported == true) } == true
        }
            .sortedByDescending { it.language != null && it.language == current?.language }
            .take(2)
            .map { s ->
                PlaybackFix.UseAudio(s.index, words("doctor_switch", s.title ?: listOfNotNull(s.language, codecName(s.codec)).joinToString(" ")), words("doctor_track_plays_here"))
            }

    private fun subtitleFinding(subtitle: MediaStream, streams: List<MediaStream>, drawsImages: Boolean, convertedAnyway: Boolean): PlaybackFinding {
        val name = codecName(subtitle.codec)
        val text = streams.filter { it.kind == StreamKind.SUBTITLE && it.index != subtitle.index && subtitleMimeType(it.codec) != null }
            .sortedByDescending { it.language != null && it.language == subtitle.language }
        val sameLanguage = text.firstOrNull { it.language == subtitle.language && it.isForced == subtitle.isForced }
        val fixes = buildList<PlaybackFix> {
            sameLanguage?.let { add(PlaybackFix.UseSubtitle(it.index, words("doctor_use_subtitles", it.title ?: it.language ?: words("doctor_text")), words("doctor_text_subtitles_drawn_device"))) }
            add(PlaybackFix.UseSubtitle(-1, words("doctor_turn_subtitles_off"), null))
        }
        val image = subtitleMimeType(subtitle.codec) == null
        val why = when {
            // Media3 draws PGS and DVD subtitles itself; the converted stream (MPEG-TS) just can't carry them.
            image && drawsImages && convertedAnyway -> words("doctor_server_converts_video_another", name)
            image -> words("doctor_subtitles_pictures_device_cannot", name)
            else -> words("doctor_device_cannot_show_these", name)
        }
        return PlaybackFinding(
            words("doctor_subtitles_being_burned"),
            words("doctor_server_paints_them_into", why),
            fixes,
            adminTip = if (sameLanguage == null) words("doctor_downloading_text_subtitles_title") else null,
        )
    }
}
