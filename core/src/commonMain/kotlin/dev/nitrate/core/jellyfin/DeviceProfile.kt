package dev.nitrate.core.jellyfin

import dev.nitrate.core.playback.CapabilityRules
import dev.nitrate.core.playback.DeviceCapabilities
import dev.nitrate.core.playback.PlaybackSettings
import kotlinx.serialization.Serializable

@Serializable
data class ProfileConditionDto(val condition: String, val property: String, val value: String, val isRequired: Boolean = true)

@Serializable
data class DirectPlayProfileDto(val container: String, val audioCodec: String? = null, val videoCodec: String? = null, val type: String)

@Serializable
data class TranscodingProfileDto(
    val container: String,
    val type: String,
    val videoCodec: String,
    val audioCodec: String,
    val protocol: String,
    val context: String = "Streaming",
    val minSegments: Int = 0,
    val breakOnNonKeyFrames: Boolean = false,
    val conditions: List<ProfileConditionDto> = emptyList(),
)

@Serializable
data class CodecProfileDto(
    val type: String,
    val codec: String,
    val conditions: List<ProfileConditionDto>,
    val applyConditions: List<ProfileConditionDto> = emptyList(),
    /** Containers it applies to ("-ts": every container but TS); null for all. */
    val container: String? = null,
)

@Serializable
data class SubtitleProfileDto(val format: String, val method: String)

/** Jellyfin's DeviceProfile: what this device can play, for PlaybackInfo negotiation. */
@Serializable
data class DeviceProfileDto(
    val name: String,
    val maxStreamingBitrate: Int,
    val maxStaticBitrate: Int,
    val directPlayProfiles: List<DirectPlayProfileDto>,
    val transcodingProfiles: List<TranscodingProfileDto>,
    val containerProfiles: List<String> = emptyList(),
    val codecProfiles: List<CodecProfileDto>,
    val subtitleProfiles: List<SubtitleProfileDto>,
)

/** Builds the Jellyfin device profile from [CapabilityRules]. */
object JellyfinDeviceProfile {
    /**
     * What Media3 reads itself: MP4, Matroska, MPEG-TS, and (Media3's AVI, MPEG program stream and
     * FLV extractors) AVI, .mpg/.vob and FLV, so those play as they are instead of being repackaged
     * by the server. The codecs inside still have to be ones the device decodes.
     */
    private const val DIRECT_PLAY_CONTAINERS = "mp4,m4v,mov,mkv,webm,ts,mpegts,m2ts,avi,mpg,mpeg,vob,flv"
    private const val MPV_VIDEO_CONTAINERS = "mp4,m4v,mov,mkv,webm,ts,mpegts,m2ts,avi,wmv,asf,flv,mpg,mpeg,vob,ogv,3gp"
    private const val AUDIO_CONTAINERS = "mp3,flac,m4a,mp4,aac,ogg,oga,opus,webm,wav,mka"
    private const val APPLE_VIDEO_CONTAINERS = "mp4,m4v,mov"
    private const val APPLE_AUDIO_CONTAINERS = "mp3,m4a,m4b,mp4,aac,flac,wav,aif,aiff"

    /**
     * What converted sound is asked for, in order. E-AC-3 (then AC-3) first when the device passes it
     * through untouched and nothing here needs the sound decoded (Night mode, dialogue boost, or
     * the user choosing to decode it here): the TV or receiver decodes it and the device does no sound
     * work at all. Otherwise AAC first, decoded here so those features work. Jellyfin's conversions
     * are 5.1 at most either way.
     */
    fun conversionSound(caps: DeviceCapabilities, settings: PlaybackSettings, copies: Boolean = false): List<String> {
        val passes = caps.audio["eac3"]?.passthrough == true || caps.audio["ac3"]?.passthrough == true
        val needsDecoded = settings.nightMode || settings.dialogueBoost || settings.fullerDialogue || "eac3" in settings.decodeHere || "ac3" in settings.decodeHere
        val converted = if (passes && !needsDecoded) listOf("eac3", "ac3", "aac") else listOf("aac", "ac3", "eac3")
        // Last, so never what sound is converted to: DTS (DTS-HD MA too) is copied untouched into the
        // conversion's MPEG-TS segments when only the picture is converted, rather than made AC-3.
        return if (copies) converted + COPIED_SOUND else converted
    }

    /** Sound formats copied as they are into converted MPEG-TS (Media3 reads them there); never converted to. */
    val COPIED_SOUND = listOf("dts")

    /**
     * [convert]: formats left out though allowed, for this play only (a decoder that failed here, or
     * the fixer's "Convert this time"): a sound format, so the server converts only the sound and
     * passes the picture through; or a picture format, so it converts only the picture and copies
     * the original sound.
     */
    /**
     * In `convert`: the server's conversion failed to decode here, so this play asks for the plainest
     * one (8-bit H.264 in a profile every hardware decoder takes). For that play only.
     */
    const val PLAIN_CONVERSION = "conversion:plain"

    fun create(caps: DeviceCapabilities, settings: PlaybackSettings, convert: Set<String> = emptySet()): DeviceProfileDto {
        val plain = PLAIN_CONVERSION in convert
        val video = CapabilityRules.videoCodecs(caps, settings).filter { it.allowed && it.id !in convert }.map { it.id }
        val audio = CapabilityRules.audioCodecs(caps, settings).filter { it.allowed && it.id !in convert }.map { it.id } + listOf("pcm_s16le", "pcm_s24le")
        val ranges = CapabilityRules.allowedRangeTypes(caps, settings)

        val apple = caps.engine == dev.nitrate.core.playback.PlayerEngine.APPLE
        val directPlay = if (apple) listOf(
            DirectPlayProfileDto(APPLE_VIDEO_CONTAINERS, audio.joinToString(","), video.joinToString(","), "Video"),
            DirectPlayProfileDto(APPLE_AUDIO_CONTAINERS, audio.joinToString(","), null, "Audio"),
        ) else buildList {
            // Codecs Media3 reads only from Matroska are direct played from MKV only (mpv reads them anywhere).
            val everywhere = if (caps.engine == dev.nitrate.core.playback.PlayerEngine.MPV) video else video.filterNot { it in DeviceCapabilities.MATROSKA_ONLY_VIDEO }
            if (everywhere.isNotEmpty()) {
                add(DirectPlayProfileDto(if (caps.engine == dev.nitrate.core.playback.PlayerEngine.MPV) MPV_VIDEO_CONTAINERS else DIRECT_PLAY_CONTAINERS, audio.joinToString(","), everywhere.joinToString(","), "Video"))
            }
            if (everywhere.size < video.size) {
                add(DirectPlayProfileDto("mkv,webm", audio.joinToString(","), video.joinToString(","), "Video"))
            }
            add(DirectPlayProfileDto(AUDIO_CONTAINERS, audio.joinToString(","), null, "Audio"))
        }

        // Prefer HEVC output when allowed: half the bitrate of H.264 for the same quality.
        val transcodeVideo = listOfNotNull("hevc".takeIf { it in video && !plain }, "h264").joinToString(",")
        // AVPlayer takes HEVC and HDR only in fragmented MP4 segments.
        val transcodeContainer = if (apple) "mp4" else "ts"
        val transcodeAudio = conversionSound(caps, settings, copies = !apple).filter { it in audio }.ifEmpty { listOf("aac") }.joinToString(",")
        // Rules that hold only for some source files (a 10-bit or unusual profile decoded in software
        // here) are kept to direct play: Jellyfin tests a profile's applyConditions against the source
        // even when converting, and caps the whole conversion by the smallest size of any that matches
        // (a 10-bit 4K HEVC film came out 1080p because 10-bit H.264 is software-only here).
        // Not on Apple, whose conversions are MP4 like the files it plays.
        val directPlayOnly = if (apple) null else "-$transcodeContainer"
        val transcoding = listOf(
            TranscodingProfileDto(transcodeContainer, "Video", transcodeVideo, transcodeAudio, "hls", minSegments = 1, breakOnNonKeyFrames = true),
            if (apple) TranscodingProfileDto("aac", "Audio", "", "aac", "hls", minSegments = 1) else TranscodingProfileDto("mp3", "Audio", "", "mp3", "http"),
        )

        // Nitrate's decoder hands on 8-bit SDR and doesn't tone-map: HDR it would decode goes to the server, which does.
        val sdrOnly = ProfileConditionDto("EqualsAny", "VideoRangeType", CapabilityRules.SDR_RANGES.joinToString("|"))
        val codecProfiles = CapabilityRules.videoLimits(caps, settings).flatMap { limit ->
            listOfNotNull(
                CodecProfileDto(type = "Video", codec = limit.codec, container = directPlayOnly, conditions = listOf(sdrOnly)).takeIf { limit.nitrateOnly },
                // At 1080p and below, levels above the hardware's are Nitrate's decoder's.
                limit.maxLevel?.takeIf { limit.limitsAbove > 0 }?.let { level ->
                    CodecProfileDto(
                        type = "Video",
                        codec = limit.codec,
                        applyConditions = listOf(ProfileConditionDto("GreaterThanEqual", "VideoLevel", (level + 1).toString())),
                        container = directPlayOnly,
                        conditions = listOf(sdrOnly),
                    )
                },
                CodecProfileDto(
                    type = "Video",
                    codec = limit.codec,
                    conditions = listOfNotNull(
                        ProfileConditionDto("LessThanEqual", "Width", limit.maxWidth.toString()),
                        ProfileConditionDto("LessThanEqual", "Height", limit.maxHeight.toString()),
                        ProfileConditionDto("LessThanEqual", "VideoBitDepth", if (limit.tenBit) "10" else "8"),
                        // Other ranges are tone-mapped by the server rather than shown with wrong colours.
                        ProfileConditionDto("EqualsAny", "VideoRangeType", ranges.joinToString("|")),
                        // Software decoding doesn't deinterlace; the server does when converting.
                        ProfileConditionDto("NotEquals", "IsInterlaced", "true").takeIf { limit.progressiveOnly },
                    ) + (if (limit.softwareProfiles) emptyList() else limit.missingProfiles.sorted().map {
                        // Profiles no decoder here takes (H.264 4:2:2 from cameras, HEVC 4:2:2/4:4:4): converted
                        // up front, rather than failing and teaching Nitrate to convert the whole codec.
                        ProfileConditionDto("NotEquals", "VideoProfile", it)
                    }),
                ),
                // Those profiles in Nitrate's software decoder instead, which keeps to 1080p progressive.
                limit.missingProfiles.takeIf { limit.softwareProfiles && it.isNotEmpty() }?.let { missing ->
                    CodecProfileDto(
                        type = "Video",
                        codec = limit.codec,
                        applyConditions = listOf(ProfileConditionDto("EqualsAny", "VideoProfile", missing.sorted().joinToString("|"))),
                        container = directPlayOnly,
                        conditions = listOf(
                            ProfileConditionDto("LessThanEqual", "Width", "1920"),
                            ProfileConditionDto("LessThanEqual", "Height", CapabilityRules.SOFTWARE_MAX_HEIGHT.toString()),
                            ProfileConditionDto("NotEquals", "IsInterlaced", "true"),
                            sdrOnly,
                        ),
                    )
                },
                // The decoder's level and (H.264) the reference frames it holds: above 1080p only when
                // Nitrate's software decoder takes what the device's can't at 1080p and below.
                CodecProfileDto(
                    type = "Video",
                    codec = limit.codec,
                    applyConditions = listOfNotNull(ProfileConditionDto("GreaterThanEqual", "Height", (limit.limitsAbove + 1).toString()).takeIf { limit.limitsAbove > 0 }),
                    conditions = listOfNotNull(limit.maxLevel?.let { ProfileConditionDto("LessThanEqual", "VideoLevel", it.toString()) }),
                ).takeIf { it.conditions.isNotEmpty() },
                // The user's own limits from the fixer (files above them stuttered here), at every size.
                CodecProfileDto(
                    type = "Video",
                    codec = limit.codec,
                    conditions = listOfNotNull(
                        limit.userLevel?.let { ProfileConditionDto("LessThanEqual", "VideoLevel", it.toString()) },
                        limit.userRefs?.let { ProfileConditionDto("LessThanEqual", "RefFrames", it.toString()) },
                    ),
                ).takeIf { it.conditions.isNotEmpty() },
                // Above 720p (to 1080p, and beyond), the reference frames the level's picture buffer holds there.
                limit.refs1080?.takeIf { limit.limitsAbove == 0 }?.let { refs ->
                    CodecProfileDto(
                        type = "Video", codec = limit.codec,
                        applyConditions = listOf(ProfileConditionDto("GreaterThanEqual", "Height", "721")),
                        conditions = listOf(ProfileConditionDto("LessThanEqual", "RefFrames", refs.toString())),
                    )
                },
                // At 720p and below an H.264 picture buffer holds more reference frames.
                limit.refs720?.takeIf { limit.limitsAbove == 0 }?.let { refs ->
                    CodecProfileDto(
                        type = "Video", codec = limit.codec,
                        applyConditions = listOf(ProfileConditionDto("LessThanEqual", "Height", "720")),
                        conditions = listOf(ProfileConditionDto("LessThanEqual", "RefFrames", refs.toString())),
                    )
                },
                // Frame rates the decoder sustains: above 1080p, and at 1080p and below.
                limit.fps4k?.let { fps ->
                    CodecProfileDto(
                        type = "Video", codec = limit.codec,
                        applyConditions = listOf(ProfileConditionDto("GreaterThanEqual", "Height", "1081")),
                        conditions = listOf(ProfileConditionDto("LessThanEqual", "VideoFramerate", rate(fps))),
                    )
                },
                limit.fps1080?.let { fps ->
                    CodecProfileDto(
                        type = "Video", codec = limit.codec,
                        applyConditions = listOf(ProfileConditionDto("LessThanEqual", "Height", "1080")),
                        conditions = listOf(ProfileConditionDto("LessThanEqual", "VideoFramerate", rate(fps))),
                    )
                },
                // What a conversion makes must suit the device's own decoder: Jellyfin copies the source's
                // bit depth and profile into the encode where the rules allow them, and a 10-bit 4:2:2 film
                // came back 10-bit 4:2:2 H.264, which only the software decoder (direct play only) takes.
                // So conversions (the HLS container) are 8-bit and in the profiles the hardware decodes.
                hardwareOutput(limit, plain)?.takeIf { !apple }?.let { conditions ->
                    CodecProfileDto(type = "Video", codec = limit.codec, container = transcodeContainer, conditions = conditions)
                },
                // 10-bit only from the software decoder, which keeps to 1080p.
                limit.tenBitMaxHeight?.let { h ->
                    CodecProfileDto(
                        type = "Video",
                        codec = limit.codec,
                        applyConditions = listOf(ProfileConditionDto("GreaterThanEqual", "VideoBitDepth", "9")),
                        container = directPlayOnly,
                        conditions = listOf(
                            ProfileConditionDto("LessThanEqual", "Width", (h * 16 / 9).toString()),
                            ProfileConditionDto("LessThanEqual", "Height", h.toString()),
                            ProfileConditionDto("NotEquals", "IsInterlaced", "true"),
                            sdrOnly,
                        ),
                    )
                },
            )
        }

        // Text formats the player renders itself; image formats (PGS, VobSub) work embedded in MKV
        // but must be burned in when transcoding.
        // Styled subtitles shown exactly: the server draws them into the picture (libass), fonts and all.
        // mpv draws styled subtitles exactly itself; the others may have the server draw them in.
        val exact = settings.subtitleStyle.styled == dev.nitrate.core.playback.StyledSubtitles.EXACT && caps.engine != dev.nitrate.core.playback.PlayerEngine.MPV
        // Kinds the playback test found aren't drawn here, and the user has the server burn in.
        val burnIn = { format: String -> dev.nitrate.core.playback.SubtitleKind.ofFormat(format)?.id in settings.burnInSubtitles }
        val subtitles = if (apple) appleSubtitles(burnIn) else buildList {
            for (format in listOf("srt", "subrip", "vtt", "webvtt", "ass", "ssa", "ttml")) {
                if (exact && dev.nitrate.core.playback.isStyledSubtitle(format) || burnIn(format)) {
                    add(SubtitleProfileDto(format, "Encode"))
                    continue
                }
                add(SubtitleProfileDto(format, "External"))
                add(SubtitleProfileDto(format, "Embed"))
            }
            for (format in listOf("pgssub", "dvdsub", "dvbsub")) {
                if (burnIn(format)) {
                    add(SubtitleProfileDto(format, "Encode"))
                    continue
                }
                add(SubtitleProfileDto(format, "Embed"))
                // While converting (the MPEG-TS stream can't carry picture subtitles), PGS as its own
                // .sup file, drawn by the player's picture-subtitle layer, rather than burned into the
                // picture; DVD and DVB subtitles have no such file, so the server still draws them in.
                if (format == "pgssub" && caps.engine == dev.nitrate.core.playback.PlayerEngine.MEDIA3) add(SubtitleProfileDto(format, "External"))
                add(SubtitleProfileDto(format, "Encode"))
            }
        }

        return DeviceProfileDto(
            name = "Nitrate (${caps.model})",
            maxStreamingBitrate = settings.maxBitrate,
            maxStaticBitrate = settings.maxBitrate,
            directPlayProfiles = directPlay,
            transcodingProfiles = transcoding,
            codecProfiles = codecProfiles,
            subtitleProfiles = subtitles,
        )
    }

    /**
     * AVPlayer shows subtitles only as WebVTT inside an HLS stream; anything else (styled ASS,
     * PGS, VobSub) is drawn into the picture by the server, as are the kinds the user has burned in.
     */
    private fun appleSubtitles(burnIn: (String) -> Boolean): List<SubtitleProfileDto> = buildList {
        for (format in listOf("srt", "subrip", "vtt", "webvtt", "ttml")) {
            if (!burnIn(format)) add(SubtitleProfileDto(format, "Hls"))
            add(SubtitleProfileDto(format, "Encode"))
        }
        for (format in listOf("ass", "ssa", "pgssub", "dvdsub", "dvbsub")) add(SubtitleProfileDto(format, "Encode"))
    }

    /** A frame rate for a condition: whole when it is ("30"), else to three places ("29.97"). */
    /**
     * The conditions that keep a conversion to what the device's hardware decodes, where it lacks
     * something Nitrate's software decoder adds (10-bit, or profiles such as H.264 4:2:2); null: nothing to add.
     */
    internal fun hardwareOutput(limit: CapabilityRules.VideoLimit, plain: Boolean = false): List<ProfileConditionDto>? {
        val plainH264 = plain && limit.codec == "h264"
        val eightBit = limit.convertEightBit || plainH264
        val profiles = hardwareProfiles(limit.codec, tenBit = limit.tenBit && !eightBit)?.takeIf { limit.missingProfiles.isNotEmpty() || plainH264 }
        if (profiles == null && !eightBit) return null
        return listOfNotNull(
            ProfileConditionDto("LessThanEqual", "VideoBitDepth", "8").takeIf { eightBit },
            profiles?.let { ProfileConditionDto("EqualsAny", "VideoProfile", it.joinToString("|")) },
        )
    }

    /**
     * What conversions are asked for, for the playback report: "hevc, h264 (h264: 8-bit; high/main/…)".
     * English on purpose (a copied-out report).
     */
    fun conversionSummary(caps: DeviceCapabilities, settings: PlaybackSettings): String {
        val profile = create(caps, settings)
        val codecs = profile.transcodingProfiles.firstOrNull { it.type == "Video" }?.videoCodec.orEmpty()
        val rules = profile.codecProfiles.filter { it.container == profile.transcodingProfiles.firstOrNull { t -> t.type == "Video" }?.container }
            .joinToString("; ") { p ->
                p.codec + ": " + p.conditions.joinToString(", ") { c ->
                    when (c.property) {
                        "VideoBitDepth" -> "${c.value}-bit"
                        "VideoProfile" -> c.value.replace("|", "/")
                        else -> "${c.property} ${c.value}"
                    }
                }
            }
        return codecs.replace(",", ", ") + (if (rules.isNotEmpty()) " ($rules)" else " (bit depth and profile as the device's rules allow)")
    }

    /**
     * The profiles (Jellyfin's names) the hardware decoder of the codec takes, for conversions. Order
     * matters: Jellyfin's encoder makes the first one, so the 10-bit profile leads where the hardware
     * decodes 10-bit ([tenBit]) and a 10-bit film stays 10-bit (`main,main10` made a 10-bit film 8-bit
     * HEVC). Null: no list for this codec.
     */
    private fun hardwareProfiles(codec: String, tenBit: Boolean): List<String>? = when (codec) {
        "h264" -> listOfNotNull("high 10".takeIf { tenBit }, "high", "main", "constrained baseline", "baseline")
        "hevc" -> listOfNotNull("main 10".takeIf { tenBit }, "main")
        else -> null
    }

    private fun rate(fps: Float): String = if (fps % 1f == 0f) fps.toInt().toString() else ((kotlin.math.round(fps * 1000.0)) / 1000.0).toString()
}
