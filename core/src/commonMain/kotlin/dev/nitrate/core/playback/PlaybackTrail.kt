package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joinedAll
import dev.nitrate.core.words.joined
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.SubtitleDelivery
import kotlinx.serialization.Serializable

/** Who made a step of the trail happen. */
@Serializable
enum class TrailActor(val label: Words) {
    FILE(words("trail_file")),
    NITRATE(words("trail_nitrate")),
    SERVER(words("trail_jellyfin_server")),
    MEASURED(words("trail_measured_here")),
    DEVICE(words("trail_device")),
    YOU(words("trail_you")),
}

/**
 * One step from the file to what comes out: [what] happened, decided by [who], [why]; [differs]
 * says what was predicted when it turned out otherwise.
 */
@Serializable
data class TrailStep(val step: Words, val who: TrailActor, val what: Words, val why: Words? = null, val differs: Words? = null)

/** The steps for one part of playback: picture, sound, subtitles or refresh rate. */
@Serializable
data class Trail(val title: Words, val steps: List<TrailStep>)

/** What a trail is built from: the file, Nitrate's ask, the server's answer and what was measured while it played. */
data class TrailInput(
    val title: String,
    val source: MediaSource,
    val plan: PlaybackPlan?,
    val caps: DeviceCapabilities,
    val settings: PlaybackSettings,
    /** What was expected before playing (How it plays), to mark what turned out otherwise. */
    val prediction: PlaybackPrediction? = null,
    val video: VideoPath? = null,
    val audio: AudioPath? = null,
    /** The codecs that actually arrived at the decoders ("hevc", "dolby-vision", "eac3"), measured. */
    val arrivedVideoCodec: String? = null,
    val arrivedAudioCodec: String? = null,
    val videoDecoder: String? = null,
    val audioDecoder: String? = null,
    /** Who decodes, already in words, where the player says it itself (mpv: [Decoders.mpvPicture], [Decoders.mpvSound]); in place of the decoders' names. */
    val videoDecodedBy: Words? = null,
    val audioDecodedBy: Words? = null,
    /** The display's refresh rate before playback started (TV), to show a switch. */
    val displayHzBefore: Float? = null,
    /** The refresh-rate choice for this playback. */
    val frameRateMatch: FrameRateMatch? = null,
    /** What the server itself reported doing while this played (its session's conversion), when it converted. */
    val serverReport: ServerConversion? = null,
    /** Smoothness measured while it played. */
    val smoothness: Smoothness? = null,
)

/** How smoothly it went: start-up, stalls, the network against what the stream needs, and a seek. */
@Serializable
data class Smoothness(
    /** From asking to play to the first picture. */
    val startMs: Long? = null,
    /** Times it stopped to wait for data after starting, and for how long in all. */
    val stalls: Int = 0,
    val stalledMs: Long = 0,
    val droppedFrames: Int = 0,
    /** The network as measured, and what the stream needs. */
    val networkBps: Long? = null,
    val streamBps: Long? = null,
    /** A test play's seek: how long until it played again, and whether surround still went out untouched after. */
    val seekResumeMs: Long? = null,
    val seekFailed: Boolean = false,
    val passthroughAfterSeek: Boolean? = null,
    /** What knocked sound and picture out of step, if anything ([SyncWatch]). */
    val syncTrouble: Words? = null,
    /** Whether anything watched for that; the trail says nothing about it otherwise. */
    val syncWatched: Boolean = true,
)

/**
 * Every decision between a file and what leaves the device, in order, with who made it and why:
 * the file, what Nitrate asked the server for (from this device and its settings), what the server
 * did, what arrived, the decoder, Nitrate's own processing, what went out and what only the TV or
 * receiver can show. Built while playing (the player's Info) or after a test play (the overview).
 */
@Serializable
data class PlaybackTrail(val title: String, val trails: List<Trail>) {
    /** Steps that turned out other than predicted. */
    val differences: List<Words>
        get() = trails.flatMap { t -> t.steps.mapNotNull { s -> s.differs?.let { words("trail_difference", t.title, s.step, s.what, it) } } }

    /** As text, for the server's logs, in the words [say] gives (the app's `Words.string`). */
    suspend fun render(say: suspend (Words) -> String): String = buildString {
        appendLine(say(words("trail_playback_trail", title)))
        trails.forEach { t ->
            appendLine("== ${say(t.title)} ==")
            t.steps.forEachIndexed { i, s ->
                appendLine("${i + 1}. ${say(s.step)} [${say(s.who.label)}]: ${say(s.what)}")
                s.why?.let { appendLine(say(words("trail_why", it))) }
                s.differs?.let { appendLine(say(words("trail_differs", it))) }
            }
        }
        val d = differences
        if (d.isEmpty()) appendLine(say(words("trail_everything_went_predicted")))
        else {
            appendLine(say(words("trail_not_predicted")))
            d.forEach { appendLine("- " + say(it)) }
        }
    }

    companion object {
        fun build(input: TrailInput): PlaybackTrail = with(input) {
            val video = source.streams.firstOrNull { it.kind == StreamKind.VIDEO }
            val audio = PlaybackPredictor.audio(source, plan?.audioIndex)
            val subtitle = plan?.subtitleIndex?.takeIf { it >= 0 }?.let { i -> source.streams.firstOrNull { it.kind == StreamKind.SUBTITLE && it.index == i } }
            PlaybackTrail(title, listOfNotNull(
                video?.let { picture(it) },
                audio?.let { sound(it) },
                subtitles(subtitle),
                video?.frameRate?.takeIf { it > 0 && displayHzBefore != null }?.let { refresh(it) },
                smoothness?.let { smooth(it) },
            ))
        }

        private fun TrailInput.picture(v: MediaStream): Trail {
            val codec = v.codec?.lowercase()
            val limit = CapabilityRules.videoLimits(caps, settings).firstOrNull { it.codec == codec }
            val hdr = CapabilityRules.hdrFormats(caps, settings)
            val ranges = hdr.map { f ->
                val name = rangeName(f.id.removePrefix("range:"))
                val how = when (settings.overrides[f.id]) {
                    Override.ALWAYS -> words("trail_allowed_set_device")
                    Override.NEVER -> words("trail_refused_set_server_converts")
                    null -> when {
                        f.claimed && caps.engine == PlayerEngine.MPV -> words("trail_allowed_player_shows")
                        f.claimed -> words("trail_allowed_display_reports")
                        else -> words("trail_refused_display_does_not")
                    }
                }
                words("trail_range_how", name, how)
            }.joined(words("words_semicolon"))
            val asked = if (limit == null) words("trail_not_codec_device_plays")
            else limit.tenBitMaxHeight?.let { words("trail_up_ten_bit", codecLabel(codec), limit.maxWidth, limit.maxHeight, if (limit.tenBit) "10-bit" else "8-bit", it) }
                ?: words("trail_up", codecLabel(codec), limit.maxWidth, limit.maxHeight, if (limit.tenBit) "10-bit" else "8-bit")
            val converted = videoConverted()
            val expected = prediction?.delivery
            val actual = actualDelivery(converted)
            val serverWhat = when (plan?.method) {
                null -> words("trail_not_answered")
                PlayMethod.DIRECT_PLAY -> words("trail_sent_file_direct_play")
                PlayMethod.DIRECT_STREAM -> words("trail_repackaged_direct_stream_picture")
                PlayMethod.TRANSCODE -> if (converted) {
                    val to = video?.convertingTo
                    val tone = toneMapped(v)
                    when {
                        to != null && tone -> words("trail_converted_picture_to_tone", to)
                        to != null -> words("trail_converted_picture_to", to)
                        tone -> words("trail_converted_picture_tone")
                        else -> words("trail_converted_picture")
                    }
                } else words("trail_copied_picture_untouched_only")
            }
            val arrived = listOfNotNull(
                arrivedVideoCodec?.let(::mimeCodecLabel) ?: video?.inCodec?.let(::codecLabel),
                size(video?.inWidth, video?.inHeight),
                video?.inFps?.takeIf { it > 0 }?.let { words("trail_fps", PlaybackPredictor.hz(it)) },
                video?.inRange,
            ).takeIf { it.isNotEmpty() }?.joinedAll()
            val keptHdr = v.rangeType?.let { it != "SDR" && it != "Unknown" } == true
            val decoderTier = videoDecoder?.let(Decoders::tierOf)
            val processing = listOfNotNull(
                video?.profile7?.let { p -> when (p) {
                    Profile7Playback.AS_PROFILE_8 -> words("trail_dolby_vision_profile_rewritten")
                    Profile7Playback.BASE_LAYER -> words("trail_dolby_vision_profile_played")
                    Profile7Playback.DOLBY_VISION -> null
                } },
                video?.subtitles?.takeIf { it.key.startsWith("subdraw_libass") }?.let { words("trail_styled_subtitles_drawn_layer") },
            )
            val out = listOfNotNull(
                size(video?.displayWidth, video?.displayHeight)?.let { s -> video?.displayHz?.let { words("trail_size_hz", s, PlaybackPredictor.hz(it)) } ?: Words.plain(s) },
                video?.hdrShown() ?: video?.outRange,
            ).takeIf { it.isNotEmpty() }?.joinedAll()
            val shownAs = when {
                video?.inRange == null || video.inRange == "SDR" || video.software || video.toneMapped == true -> "SDR"
                video.displayHdr?.contains(video.inRange) == true -> video.inRange
                video.inRange == "Dolby Vision" && video.displayHdr?.contains("HDR10") == true -> "HDR10"
                else -> words("trail_if_device_sends_hdr", video.inRange)
            }
            return Trail(words("trail_picture"), listOfNotNull(
                TrailStep(words("trail_file_2"), TrailActor.FILE, source.container?.let { words("trail_file_in", PlaybackPredictor.describe(v), it.uppercase()) } ?: Words.of(PlaybackPredictor.describe(v))),
                TrailStep(words("trail_asked"), TrailActor.NITRATE, asked, words("trail_hdr_ranges", ranges)),
                TrailStep(words("trail_server"), TrailActor.SERVER, serverWhat, plan?.transcodeReasons?.takeIf { it.isNotEmpty() }?.map { reasonText(it) }?.joined(words("words_semicolon")),
                    differs = if (expected != null && actual != null && expected != actual) words("trail_predicted", expected.lower) else null),
                serverReport?.let { r ->
                    val keeps = r.keepsUp(v.frameRate)
                    TrailStep(words("trail_server_reported"), TrailActor.SERVER, Words.of(r.describe(v.frameRate)),
                        r.reasons.takeIf { it.isNotEmpty() }?.map { reasonText(it) }?.joined(words("words_semicolon")),
                        differs = if (keeps == false) words("trail_too_slow_real_time") else null)
                },
                TrailStep(words("trail_arrived"), TrailActor.MEASURED, arrived ?: words("trail_not_yet"),
                    differs = if (keptHdr && !converted && video?.inRange == "SDR") words("trail_file_hdr_but_sdr") else null),
                TrailStep(words("trail_decoded"), TrailActor.MEASURED, videoDecodedBy ?: videoDecoder?.let { Words.of(Decoders.describe(it)) } ?: words("trail_not_yet"),
                    differs = prediction?.decoder?.takeIf { decoderTier != null && it != decoderTier && it != DecoderTier.NONE }?.let { words("trail_predicted", it.lower) }),
                TrailStep(words("trail_nitrate_s_processing"), TrailActor.NITRATE, processing.ifEmpty { listOf(words("trail_none_picture_goes_decoded")) }.joined(words("words_semicolon"))),
                TrailStep(words("trail_went_out"), TrailActor.DEVICE, out ?: words("trail_not_known"), video?.displayHdr?.let { words("trail_android_reports_display", it.sorted().takeIf { l -> l.isNotEmpty() }?.joinToString() ?: words("trail_no_hdr")) }),
                // A player that says what it draws in (mpv) has said it above; elsewhere only the TV can show it.
                if (video?.outRange != null) null
                else TrailStep(words("trail_tv"), TrailActor.YOU, words("trail_expect", shownAs), words("trail_app_cannot_see_hdmi")),
            ))
        }

        private fun TrailInput.sound(a: MediaStream): Trail {
            val codec = a.codec?.lowercase()
            val allowed = CapabilityRules.audioCodecs(caps, settings).any { it.id == codec && it.allowed }
            val passthrough = caps.audio[codec]?.passthrough == true
            val asked = when {
                !allowed -> words("trail_not_supported_here_server", codecLabel(codec))
                passthrough -> words("trail_output_takes_untouched", codecLabel(codec))
                else -> words("trail_decoded_here", codecLabel(codec))
            }
            val soundConverted = plan?.method == PlayMethod.TRANSCODE && plan.transcodeReasons.any { it.startsWith("Audio") } ||
                (arrivedAudioCodec != null && codec != null && !sameAudio(codec, arrivedAudioCodec))
            val serverWhat = when {
                plan == null -> words("trail_not_answered")
                soundConverted -> arrivedAudioCodec?.let { words("trail_converted_audio_to", mimeCodecLabel(it)) } ?: words("trail_converted_audio")
                else -> words("trail_sent_audio_untouched")
            }
            val path = audio
            val arrived = listOfNotNull(arrivedAudioCodec?.let(::mimeCodecLabel), PlaybackPredictor.channels(path?.inChannels), path?.inRateHz?.let { val k = it / 1000.0; words("trail_khz", if (k % 1.0 == 0.0) k.toInt() else k) }).takeIf { it.isNotEmpty() }?.joinedAll()
            val decodedHere = path?.delivery == AudioDelivery.DECODED
            val processing = listOfNotNull(path?.upmixedTo?.let { words("trail_upmixed_stereo", it) }) + path?.processing.orEmpty()
            val out = listOfNotNull(path?.outFormat, PlaybackPredictor.channels(path?.outChannels), path?.output).takeIf { it.isNotEmpty() }?.joinedAll()
            val expectedRoute = prediction?.sound
            val routeDiffers = when {
                path?.delivery == null || expectedRoute == null -> null
                expectedRoute == SoundRoute.PASSTHROUGH && decodedHere -> words("trail_predicted_sent_untouched")
                expectedRoute == SoundRoute.DECODED && path.delivery == AudioDelivery.BITSTREAM -> words("trail_predicted_decoded_here")
                else -> null
            }
            return Trail(words("trail_sound"), listOf(
                TrailStep(words("trail_file_2"), TrailActor.FILE, listOfNotNull(codecLabel(codec), PlaybackPredictor.channels(a.channels), a.language?.let { "($it)" }).joinedAll(words("words_space"))),
                TrailStep(words("trail_asked"), TrailActor.NITRATE, asked),
                TrailStep(words("trail_server"), TrailActor.SERVER, serverWhat),
                TrailStep(words("trail_arrived"), TrailActor.MEASURED, arrived ?: words("trail_not_yet")),
                TrailStep(words("trail_decoded"), TrailActor.MEASURED, when {
                    path?.delivery == AudioDelivery.BITSTREAM -> words("trail_not_decoded_passed")
                    audioDecodedBy != null -> audioDecodedBy
                    audioDecoder != null -> Words.of(Decoders.describe(audioDecoder))
                    else -> words("trail_not_yet")
                }, path?.decodedWhy?.takeIf { decodedHere }?.let { Words.of(it) }),
                TrailStep(words("trail_nitrate_s_processing"), TrailActor.NITRATE, processing.ifEmpty { listOf(words("trail_none")) }.joinedAll(words("words_semicolon"))),
                TrailStep(words("trail_went_out"), TrailActor.DEVICE, out ?: words("trail_not_yet"), differs = routeDiffers),
                TrailStep(words("trail_receiver"), TrailActor.YOU,
                    words("trail_expect", if (path?.delivery == AudioDelivery.BITSTREAM) (path.outFormat ?: codecLabel(codec)) else listOfNotNull("PCM", PlaybackPredictor.channels(path?.outChannels)).joinedAll(words("words_space"))),
                    words("trail_check_receiver_s_display")),
            ))
        }

        private fun TrailInput.subtitles(s: MediaStream?): Trail? {
            if (s == null) return null
            val server = when (s.delivery) {
                SubtitleDelivery.ENCODE -> words("trail_burned_them_into_picture")
                SubtitleDelivery.EXTERNAL -> words("trail_sent_them_their_own")
                SubtitleDelivery.HLS -> words("trail_sent_them_stream")
                else -> words("trail_left_them_file")
            }
            return Trail(words("trail_subtitles"), listOf(
                TrailStep(words("trail_file_2"), TrailActor.FILE, listOfNotNull(s.codec?.uppercase(), s.language, s.title).joinedAll()),
                TrailStep(words("trail_server"), TrailActor.SERVER, server),
                TrailStep(words("trail_drawn"), TrailActor.NITRATE, video?.subtitles ?: words("trail_not_yet")),
            ))
        }

        private fun TrailInput.refresh(fps: Float): Trail {
            val before = displayHzBefore!!
            val now = video?.displayHz
            val what = when {
                now == null -> words("trail_not_known")
                kotlin.math.abs(now - before) > 0.01f -> words("trail_switched_tv_from_hz", PlaybackPredictor.hz(before), PlaybackPredictor.hz(now))
                else -> words("trail_stayed_hz", PlaybackPredictor.hz(now))
            }
            return Trail(words("trail_refresh_rate"), listOfNotNull(
                TrailStep(words("trail_file_2"), TrailActor.FILE, words("trail_fps", PlaybackPredictor.hz(fps))),
                TrailStep(words("trail_setting"), TrailActor.NITRATE, Words.of((frameRateMatch ?: settings.frameRateMatch).label)),
                TrailStep(words("trail_display"), TrailActor.NITRATE, what, now?.let { n -> when (DisplayModes.cadence(fps, n)) {
                    DisplayModes.Cadence.EXACT -> words("trail_every_frame_shown_same")
                    DisplayModes.Cadence.NEAR -> words("trail_close_tiny_repeat_now")
                    DisplayModes.Cadence.JUDDER -> words("trail_uneven_frames_shown_different")
                    else -> null
                } }),
            ))
        }

        private fun TrailInput.smooth(m: Smoothness): Trail {
            fun mbps(b: Long) = words("trail_mbps", dev.nitrate.core.model.formatOneDecimal(b / 1_000_000.0))
            val slowNet = m.networkBps != null && m.streamBps != null && m.networkBps < m.streamBps
            return Trail(words("trail_smoothness"), listOfNotNull(
                m.startMs?.let { TrailStep(words("trail_start"), TrailActor.MEASURED, words("trail_first_picture_after_s", dev.nitrate.core.model.formatOneDecimal(it / 1000.0)), words("trail_includes_any_refresh_rate"),
                    differs = if (it > 15_000) words("trail_slow_start") else null) },
                TrailStep(words("trail_stalls"), TrailActor.MEASURED,
                    if (m.stalls == 0) words("trail_none_never_stopped_wait") else plural("trail_stalls_all", m.stalls, m.stalls, dev.nitrate.core.model.formatOneDecimal(m.stalledMs / 1000.0)),
                    if (m.stalls > 0 && slowNet) words("trail_network_slower_than_stream") else null,
                    differs = if (m.stalls > 0) words("trail_stopped_buffer") else null),
                if (!m.syncWatched) null else TrailStep(words("trail_sound_picture"), TrailActor.MEASURED, m.syncTrouble ?: words("trail_step_nothing_knocked_them"),
                    differs = if (m.syncTrouble != null) words("trail_out_step") else null),
                TrailStep(words("trail_dropped_frames"), TrailActor.MEASURED, Words.plain("${m.droppedFrames}"),
                    differs = if (m.droppedFrames > TestPlay.DROPPED_OK) words("trail_more_than_few_picture") else null),
                m.networkBps?.let { n -> TrailStep(words("trail_network"), TrailActor.MEASURED, m.streamBps?.let { words("trail_network_stream_needs", mbps(n), mbps(it)) } ?: mbps(n),
                    if (slowNet) words("trail_slower_than_stream_plays") else null) },
                if (m.seekResumeMs != null || m.seekFailed) TrailStep(words("trail_seek"), TrailActor.MEASURED,
                    if (m.seekFailed) words("trail_jumped_ahead_but_did") else words("trail_jumped_ahead_played_again", dev.nitrate.core.model.formatOneDecimal(m.seekResumeMs!! / 1000.0)),
                    m.passthroughAfterSeek?.let { if (it) words("trail_surround_still_went_out") else words("trail_surround_was_decoded_after") },
                    differs = when {
                        m.seekFailed -> words("trail_seeking_failed")
                        m.passthroughAfterSeek == false -> words("trail_lost_untouched_surround_after")
                        (m.seekResumeMs ?: 0) > 10_000 -> words("trail_slow_play_again")
                        else -> null
                    }) else null,
            ))
        }

        private fun TrailInput.videoConverted(): Boolean = pictureConverted(plan, serverReport)

        private fun TrailInput.actualDelivery(converted: Boolean): PredictedDelivery? = when (plan?.method) {
            null -> null
            PlayMethod.DIRECT_PLAY -> PredictedDelivery.DIRECT
            PlayMethod.DIRECT_STREAM -> PredictedDelivery.REMUX
            PlayMethod.TRANSCODE -> if (converted) PredictedDelivery.CONVERTED else PredictedDelivery.SOUND_CONVERTED
        }

        private fun TrailInput.toneMapped(v: MediaStream): Boolean =
            v.rangeType?.let { it != "SDR" && it != "Unknown" } == true && video?.inRange == "SDR"

        private fun sameAudio(fileCodec: String, arrived: String): Boolean {
            val a = arrived.lowercase().substringAfter('/')
            // mpv names codecs as the server does.
            if (a == fileCodec) return true
            return when (fileCodec) {
                "ac3" -> a == "ac3"
                "eac3" -> a == "eac3" || a == "eac3-joc"
                "dts" -> a.startsWith("vnd.dts")
                "truehd" -> a == "true-hd" || a == "truehd"
                "aac" -> a == "mp4a-latm" || a == "aac"
                "mp3" -> a == "mpeg"
                "flac" -> a == "flac"
                "opus" -> a == "opus"
                "vorbis" -> a == "vorbis"
                "alac" -> a == "alac"
                else -> a.contains(fileCodec) || a.startsWith("raw")
            }
        }

        /** A Media3 MIME type as a codec name: "video/hevc" → HEVC, "audio/eac3-joc" → Dolby Digital Plus (Atmos). */
        fun mimeCodecLabel(mime: String): String = when (mime.lowercase().substringAfter('/')) {
            "hevc" -> "HEVC"
            "dolby-vision" -> "HEVC (Dolby Vision)"
            "avc" -> "H.264"
            "av01" -> "AV1"
            "x-vnd.on2.vp9" -> "VP9"
            "mpeg2" -> "MPEG-2"
            "mp4v-es" -> "MPEG-4"
            "wvc1" -> "VC-1"
            "ac3" -> "Dolby Digital"
            "eac3" -> "Dolby Digital Plus"
            "eac3-joc" -> "Dolby Digital Plus (Atmos)"
            "true-hd" -> "Dolby TrueHD"
            "vnd.dts" -> "DTS"
            "vnd.dts.hd" -> "DTS-HD"
            "vnd.dts.uhd;profile=p2" -> "DTS:X"
            "mp4a-latm" -> "AAC"
            "mpeg" -> "MP3"
            "raw" -> "PCM"
            else -> codecLabel(mime.substringAfter('/'))
        }

        /** Jellyfin's transcode reasons in plain words. */
        fun reasonText(reason: String): Words = when (reason) {
            "ContainerNotSupported" -> words("trail_container_not_one_device")
            "VideoCodecNotSupported" -> words("trail_video_codec_not_one")
            "AudioCodecNotSupported" -> words("trail_audio_codec_not_one")
            "SubtitleCodecNotSupported" -> words("trail_subtitles_had_drawn_into")
            "AudioIsExternal" -> words("trail_audio_separate_file")
            "SecondaryAudioNotSupported" -> words("trail_second_audio_track_not")
            "VideoProfileNotSupported" -> words("trail_video_profile_not_one")
            "VideoLevelNotSupported" -> words("trail_video_level_above_device")
            "VideoResolutionNotSupported" -> words("trail_resolution_above_device_s")
            "VideoBitDepthNotSupported" -> words("trail_bit_depth_not_one")
            "VideoFramerateNotSupported" -> words("trail_frame_rate_not_one")
            "RefFramesNotSupported" -> words("trail_too_many_reference_frames")
            "AnamorphicVideoNotSupported" -> words("trail_anamorphic_video_not_supported")
            "InterlacedVideoNotSupported" -> words("trail_interlaced_video_not_supported")
            "AudioChannelsNotSupported" -> words("trail_too_many_audio_channels")
            "AudioProfileNotSupported" -> words("trail_audio_profile_not_one")
            "AudioSampleRateNotSupported" -> words("trail_audio_sample_rate_not")
            "AudioBitDepthNotSupported" -> words("trail_audio_bit_depth_not")
            "ContainerBitrateExceedsLimit" -> words("trail_bitrate_above_limit")
            "VideoBitrateNotSupported" -> words("trail_video_bitrate_above_limit")
            "AudioBitrateNotSupported" -> words("trail_audio_bitrate_above_limit")
            "UnknownVideoStreamInfo", "UnknownAudioStreamInfo" -> words("trail_server_does_not_know")
            "DirectPlayError" -> words("trail_playing_failed_before")
            "VideoRangeTypeNotSupported" -> words("trail_hdr_format_not_allowed")
            "VideoCodecTagNotSupported" -> words("trail_video_s_codec_tag")
            "StreamCountExceedsLimit" -> words("trail_too_many_streams_file")
            else -> Words.plain(reason)
        }

        private fun rangeName(r: String) = when (r) { "DOVI" -> "Dolby Vision"; "HDR10Plus" -> "HDR10+"; else -> r }

        private fun size(w: Int?, h: Int?) = if (w != null && h != null && w > 0 && h > 0) "${w}×$h" else null
    }
}
