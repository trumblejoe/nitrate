package dev.raven.core.jellyfin

import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.words.joined
import dev.raven.core.words.listed
import dev.raven.core.playback.Override

import dev.raven.core.model.MediaSource
import dev.raven.core.model.MediaStream
import dev.raven.core.model.StreamKind
import dev.raven.core.playback.DeliveryVerdict
import dev.raven.core.playback.DeviceCapabilities
import dev.raven.core.playback.PlaybackSettings
import dev.raven.core.playback.PredictedDelivery
import dev.raven.core.playback.codecLabel

/**
 * What the server will do with a file for this device, worked out on the device from the file's
 * streams against the very profile Raven sends ([JellyfinDeviceProfile.create]), the way Jellyfin
 * weighs it: play it as it is, repackage it, convert only its sound, or convert the picture. Used
 * before playing (How it plays) and for a whole library at once (the playback overview), so it needs
 * no call to the server; the server's own answer, when asked, is the final word.
 */
object ProfileCheck {

    fun verdict(
        caps: DeviceCapabilities,
        settings: PlaybackSettings,
        source: MediaSource,
        audioIndex: Int? = null,
        subtitleIndex: Int? = null,
        itemId: String? = null,
        picturesFromCompanion: Boolean = false,
    ): DeliveryVerdict {
        val profile = JellyfinDeviceProfile.create(caps, settings)
        val video = source.streams.firstOrNull { it.kind == StreamKind.VIDEO }
        val audio = dev.raven.core.playback.PlaybackPredictor.audio(source, audioIndex)
        val subtitle = dev.raven.core.playback.PlaybackPredictor.subtitle(source, subtitleIndex)
        val containers = list(source.container)
        val videoCodec = video?.codec?.lowercase()
        val audioCodec = audio?.codec?.lowercase()
        val direct = profile.directPlayProfiles.filter { it.type == "Video" }

        val videoListed = videoCodec == null || direct.any { videoCodec in list(it.videoCodec) }
        val containerOk = containers.isEmpty() || direct.any { p -> containers.any { it in list(p.container) } && (videoCodec == null || videoCodec in list(p.videoCodec)) }
        val audioOk = audioCodec == null || direct.any { audioCodec in list(it.audioCodec) }
        val pictureLimits = video?.let { pictureFailures(profile, it, containers, caps, settings) }.orEmpty()
        val bitrateOk = (source.bitrate ?: 0) <= profile.maxStreamingBitrate
        // DVD/DVB pictures the Companion hands out (Media3 draws them itself): never burned in.
        val drawnHere = picturesFromCompanion && caps.engine == dev.raven.core.playback.PlayerEngine.MEDIA3 &&
            dev.raven.core.model.isDrawnPictureSubtitle(subtitle?.codec)
        val burns = subtitle != null && !drawnHere && burnsIn(profile, subtitle)
        // Picture subtitles (PGS, DVD) the device draws embedded can't travel in the converted stream
        // (MPEG-TS, or MP4 on Apple): when anything is converted, the server draws them into the picture.
        val burnsWhenConverted = subtitle != null && !burns && !drawnHere && imageSubtitleCantTravel(profile, subtitle)
        val videoOk = videoListed && pictureLimits.isEmpty()
        val transcodeVideo = list(profile.transcodingProfiles.firstOrNull { it.type == "Video" }?.videoCodec)
        val convertsSoundTo = list(profile.transcodingProfiles.firstOrNull { it.type == "Video" }?.audioCodec).firstOrNull()

        val reasons = buildList {
            if (!videoListed) add(words("verdict_cannot_decode_video", codecLabel(videoCodec)))
            addAll(pictureLimits)
            if (!bitrateOk) add(words("verdict_bitrate_above", mbps(source.bitrate), mbps(profile.maxStreamingBitrate)))
            if (burns) add(words("verdict_subtitles_burned"))
            if (!settings.allowDirectPlay) add(words("verdict_direct_play_off"))
        }
        val copyable = videoOk && bitrateOk && !burns && !burnsWhenConverted && (videoCodec == null || videoCodec in transcodeVideo)
        val converting = !(videoOk && audioOk && containerOk && bitrateOk && settings.allowDirectPlay)
        return when {
            videoOk && audioOk && containerOk && bitrateOk && !burns && settings.allowDirectPlay ->
                DeliveryVerdict(PredictedDelivery.DIRECT, emptyList())
            copyable && settings.allowDirectStream && !audioOk ->
                DeliveryVerdict(PredictedDelivery.SOUND_CONVERTED, reasons + words("verdict_sound_converted", codecLabel(audioCodec), codecLabel(convertsSoundTo)), convertsSoundTo)
            copyable && settings.allowDirectStream ->
                DeliveryVerdict(PredictedDelivery.REMUX, reasons + (containers.firstOrNull()?.let { words("verdict_remux", it.uppercase()) } ?: words("verdict_remux_unknown")))
            else -> DeliveryVerdict(
                PredictedDelivery.CONVERTED,
                (reasons + listOfNotNull(
                    words("verdict_subtitles_cant_travel", subtitleName(subtitle)).takeIf { burnsWhenConverted && converting },
                )).ifEmpty { listOf(if (videoCodec != null && videoCodec !in transcodeVideo && !containerOk) words("verdict_cannot_repackage", codecLabel(videoCodec)) else words("verdict_server_converts")) },
                convertsSoundTo.takeIf { !audioOk },
            )
        }
    }

    /** The picture's limits from the profile's codec rules that this video breaks, in plain words. */
    private fun pictureFailures(profile: DeviceProfileDto, video: MediaStream, containers: List<String>, caps: DeviceCapabilities, settings: PlaybackSettings): List<Words> {
        val codec = video.codec?.lowercase() ?: return emptyList()
        val name = codecLabel(codec)
        return profile.codecProfiles.filter { it.type == "Video" && codec in list(it.codec) && forContainer(it.container, containers) && it.applyConditions.all { c -> holds(c, video) } }
            .flatMap { it.conditions }
            .filterNot { holds(it, video) }
            .map { c ->
                when (c.property) {
                    "Width", "Height" -> words("verdict_size", video.height?.toString() ?: "?", name, if (c.property == "Height") c.value else (c.value.toIntOrNull()?.let { (it * 9 / 16).toString() } ?: c.value))
                    "VideoBitDepth" -> words("verdict_bit_depth", video.bitDepth.toString(), name)
                    "VideoRangeType" -> if (ravenWouldDecode(video, caps, settings) && rangeCauses(video.rangeType, caps, settings) == null) words("verdict_tone_mapped_raven", rangeName(video.rangeType))
                        else rangeReason(video.rangeType, caps, settings)
                    "IsInterlaced" -> words("verdict_interlaced")
                    "VideoProfile" -> words("verdict_profile", name, video.profile.toString())
                    "VideoLevel" -> words("verdict_level", name, video.level?.let { dev.raven.core.playback.CodecLevels.label(codec, it) }.toString(), c.value.toIntOrNull()?.let { dev.raven.core.playback.CodecLevels.label(codec, it) } ?: c.value)
                    "VideoFramerate" -> words("verdict_framerate", video.height?.toString() ?: "?", video.frameRate?.let { dev.raven.core.playback.formatFps(it) }.toString(), c.value)
                    "RefFrames" -> words("verdict_ref_frames", name, video.refFrames.toString(), video.height?.toString() ?: "?", video.refFrames?.let { r -> dev.raven.core.playback.CodecLevels.label("h264", dev.raven.core.playback.CodecLevels.h264LevelForRefs(r, video.width ?: 1920, video.height ?: 1080)) }.toString(), c.value)
                    else -> words("verdict_limit", name, c.property)
                }
            }.distinct()
    }

    /** Picture subtitles embedded in the file, which the converted stream (MPEG-TS, MP4) can't carry. */
    private fun imageSubtitleCantTravel(profile: DeviceProfileDto, subtitle: MediaStream): Boolean {
        if (subtitle.isExternal) return false
        val format = subtitle.codec?.lowercase()?.let { SUBTITLE_NAMES[it] ?: it } ?: return false
        if (format !in IMAGE_SUBTITLES) return false
        // Handed out as its own file instead (PGS on Media3), it travels beside the converted stream.
        if (profile.subtitleProfiles.any { it.format == format && it.method == "External" }) return false
        val container = profile.transcodingProfiles.firstOrNull { it.type == "Video" }?.container?.lowercase() ?: return false
        return container in setOf("ts", "mpegts", "mp4")
    }

    private val IMAGE_SUBTITLES = setOf("pgssub", "dvdsub", "dvbsub")

    private fun subtitleName(s: MediaStream?): String = when (s?.codec?.lowercase()) {
        "pgssub", "hdmv_pgs_subtitle" -> "PGS"
        "dvdsub", "dvd_subtitle" -> "DVD"
        "dvbsub", "dvb_subtitle" -> "DVB"
        else -> "These"
    }

    /** Whether the subtitle has to be drawn into the picture by the server. */
    private fun burnsIn(profile: DeviceProfileDto, subtitle: MediaStream): Boolean {
        val format = subtitle.codec?.lowercase()?.let { SUBTITLE_NAMES[it] ?: it } ?: return false
        val methods = profile.subtitleProfiles.filter { it.format == format }.map { it.method }.toSet()
        if (methods.isEmpty()) return false // text the server can hand over as SRT
        return if (subtitle.isExternal) "External" !in methods && "Hls" !in methods else "Embed" !in methods && "Hls" !in methods
    }

    /**
     * Whether a codec rule for [container] (Jellyfin's form: none for every container, "ts" for those
     * listed, "-ts" for all but those) applies to a file in [containers] played as it is. Unknown: applies.
     */
    internal fun forContainer(container: String?, containers: List<String>): Boolean {
        if (container.isNullOrBlank() || containers.isEmpty()) return true
        val negated = container.startsWith("-")
        val listed = list(container.removePrefix("-"))
        val any = containers.any { it in listed }
        return if (negated) !any else any
    }

    /** Whether a profile condition holds for this video (unknown values count as holding). */
    private fun holds(c: ProfileConditionDto, v: MediaStream): Boolean {
        val value: String = when (c.property) {
            "Width" -> v.width?.toString()
            "Height" -> v.height?.toString()
            "VideoBitDepth" -> (v.bitDepth ?: 8).toString()
            "VideoRangeType" -> v.rangeType ?: "SDR"
            "IsInterlaced" -> v.isInterlaced.toString()
            "VideoProfile" -> v.profile
            "VideoLevel" -> v.level?.toString()
            "VideoFramerate" -> v.frameRate?.toString()
            "RefFrames" -> v.refFrames?.toString()
            else -> null
        } ?: return true
        return when (c.condition) {
            "LessThanEqual" -> (value.toDoubleOrNull() ?: return true) <= (c.value.toDoubleOrNull() ?: return true)
            "GreaterThanEqual" -> (value.toDoubleOrNull() ?: return true) >= (c.value.toDoubleOrNull() ?: return true)
            "Equals" -> value.equals(c.value, ignoreCase = true)
            "NotEquals" -> !value.equals(c.value, ignoreCase = true)
            "EqualsAny" -> c.value.split('|').any { it.equals(value, ignoreCase = true) }
            else -> true
        }
    }

    private fun list(s: String?) = s.orEmpty().split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    private fun mbps(bps: Int?) = bps?.let { "${dev.raven.core.playback.mbpsNumber(it)} Mbps" } ?: "?"
    /**
     * Why an HDR picture is tone-mapped, naming the real cause for each format that could have
     * shown it (the file's own, then the base layer it falls back to): set to Never, turned off
     * after failures here, or not reported by the display.
     */
    internal fun rangeReason(range: String?, caps: DeviceCapabilities, settings: PlaybackSettings): Words =
        rangeCauses(range, caps, settings)?.let { words("verdict_tone_mapped", rangeName(range), it) } ?: words("verdict_tone_mapped_plain", rangeName(range))

    /** Whether this picture would be Raven's decoder's here, which gives SDR only: why its HDR goes to the server. */
    internal fun ravenWouldDecode(video: MediaStream, caps: DeviceCapabilities, settings: PlaybackSettings): Boolean =
        dev.raven.core.playback.CapabilityRules.videoLimits(caps, settings).firstOrNull { it.codec == video.codec?.lowercase() }?.ravenDecodes(video) == true

    /** Why [range] isn't shown as it is here, whoever turns it into SDR: set to Server converts, or not reported by the display; null when neither. */
    internal fun rangeCauses(range: String?, caps: DeviceCapabilities, settings: PlaybackSettings): Words? {
        val formats = when (range) {
            "HDR10" -> listOf("HDR10")
            "HDR10Plus" -> listOf("HDR10Plus", "HDR10")
            "HLG" -> listOf("HLG")
            "DOVI", "DOVIInvalid" -> listOf("DOVI")
            "DOVIWithHDR10", "DOVIWithEL" -> listOf("DOVI", "HDR10")
            "DOVIWithHDR10Plus", "DOVIWithELHDR10Plus" -> listOf("DOVI", "HDR10Plus", "HDR10")
            "DOVIWithHLG" -> listOf("DOVI", "HLG")
            else -> emptyList()
        }
        fun name(f: String) = when (f) { "DOVI" -> "Dolby Vision"; "HDR10Plus" -> "HDR10+"; else -> f }
        fun names(fs: List<String>) = listed(fs.map(::name))
        val never = formats.filter { settings.overrides[PlaybackSettings.hdrId(it)] == Override.NEVER }
        val unreported = formats.filter { it !in never && it !in caps.hdr && settings.overrides[PlaybackSettings.hdrId(it)] == null }
        val causes = buildList {
            if (never.isNotEmpty()) add(if (never.size == 1) words("verdict_hdr_never_one", names(never)) else words("verdict_hdr_never_more", names(never)))
            if (unreported.isNotEmpty()) add(words("verdict_hdr_unreported", names(unreported), caps.hdr.sorted().takeIf { it.isNotEmpty() }?.let { listed(it.map(::name)) } ?: words("verdict_no_hdr")))
        }
        return causes.takeIf { it.isNotEmpty() }?.joined(words("words_semicolon"))
    }

    /** Why a Dolby Vision file plays as the picture underneath it here: [rangeCauses], and the display not reporting it even where Formats says This device. */
    fun whyNotDolbyVision(caps: DeviceCapabilities, settings: PlaybackSettings): Words? =
        rangeCauses("DOVI", caps, settings)
            ?: rangeCauses("DOVI", caps, settings.copy(overrides = settings.overrides - PlaybackSettings.hdrId("DOVI")))

    /** Reasons that say the server draws the subtitles into the picture, or tone-maps HDR (for the prediction's own lines). */
    const val SUBTITLES_BURNED = "verdict_subtitles_burned"
    const val SUBTITLES_CANT_TRAVEL = "verdict_subtitles_cant_travel"
    const val TONE_MAPPED = "verdict_tone_mapped"
    const val TONE_MAPPED_PLAIN = "verdict_tone_mapped_plain"

    private fun rangeName(range: String?) = when {
        range == null -> "HDR"
        range.startsWith("DOVI") -> "Dolby Vision"
        range.startsWith("HDR10Plus") -> "HDR10+"
        else -> range
    }

    /** Jellyfin's subtitle codec names as the profile lists them. */
    private val SUBTITLE_NAMES = mapOf("srt" to "srt", "subrip" to "subrip", "dvd_subtitle" to "dvdsub", "hdmv_pgs_subtitle" to "pgssub", "dvb_subtitle" to "dvbsub")

    /** The whole prediction: the server's part from the profile, then the device's. */
    fun predict(
        caps: DeviceCapabilities,
        settings: PlaybackSettings,
        source: MediaSource,
        audioIndex: Int? = null,
        subtitleIndex: Int? = null,
        itemId: String? = null,
        display: dev.raven.core.playback.DisplaySnapshot? = null,
        dvLayers: dev.raven.core.playback.DolbyVisionLayers? = null,
        picturesFromCompanion: Boolean = false,
        encoders: dev.raven.core.playback.ServerEncoders? = null,
    ): dev.raven.core.playback.PlaybackPrediction = dev.raven.core.playback.PlaybackPredictor.predict(
        source, verdict(caps, settings, source, audioIndex, subtitleIndex, itemId, picturesFromCompanion), caps, settings, audioIndex, subtitleIndex, display, dvLayers, encoders,
    )
}
