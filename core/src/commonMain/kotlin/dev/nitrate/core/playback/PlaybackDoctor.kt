package dev.nitrate.core.playback

import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.SubtitleDelivery
import dev.nitrate.core.model.subtitleMimeType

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

    /** Decode [codec] on this device instead of passing it through (it drifted from the picture). */
    data class DecodeHere(val codec: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(decodeHere = s.decodeHere + codec)
    }

    /** "Always convert [id] here": the server converts that format on this device from now on (Formats: Server converts). */
    data class ConvertHere(val id: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(overrides = s.overrides + (id to Override.NEVER))
    }

    /** The server converts [codec] above [height] on this device (a picture that kept stuttering at 4K). */
    data class LimitHeight(val codec: String, val height: Int) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(codecMaxHeight = s.codecMaxHeight + (codec to height))
    }

    /** The server converts 10-bit [codec] on this device (a 10-bit picture that kept stuttering). */
    data class EightBitOnly(val codec: String) : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(eightBitOnly = s.eightBitOnly + codec, tenBitAllowed = s.tenBitAllowed - codec)
    }

    /** The server deinterlaces interlaced video for this device (the TV check's interlaced clip looked combed). */
    data object DeinterlaceOnServer : SettingsChange {
        override fun apply(s: PlaybackSettings) = s.copy(deinterlaceOnServer = true)
    }

    /** Audio sync others measured with the same receiver and TV, as this output's starting point ([MeasuredSync.shared]). */
    data class UseSharedDelays(val device: String, val label: String, val sound: Map<String, Int>, val picture: Map<String, Int>, val setups: Int) : SettingsChange {
        override fun apply(s: PlaybackSettings) =
            if (device in s.measuredSync) s
            else s.copy(measuredSync = s.measuredSync + (device to MeasuredSync(label, sound.mapValues { AudioSync.clamp(it.value) }, picture.mapValues { AudioSync.clamp(it.value) }, shared = setups)))
    }

    /** The HDMI device's own lip-sync report as this output's starting audio sync ([MeasuredSync.base]). */
    data class UseReportedDelay(val device: String, val label: String, val delayMs: Int, val interlacedMs: Int? = null) : SettingsChange {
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
    val label: String
    /** One line on what happens, or the risk. */
    val detail: String?

    data class UseVersion(val versionId: String, override val label: String, override val detail: String?) : PlaybackFix
    data class UseAudio(val index: Int, override val label: String, override val detail: String?) : PlaybackFix
    data class UseSubtitle(val index: Int, override val label: String, override val detail: String?) : PlaybackFix
    /** Changes a playback setting (saved for this device) and asks the server again. */
    data class Change(val change: SettingsChange, override val label: String, override val detail: String?) : PlaybackFix
    /** Asks the server again without forcing a transcode (after an earlier failure). */
    data class Retry(override val label: String, override val detail: String?) : PlaybackFix
    /** Plays the original again from the same spot: nothing converted this time any more. */
    data class PlayOriginal(override val label: String, override val detail: String?) : PlaybackFix
    /** Reloads from the same spot the same way, putting sound and picture back in step. */
    data class Resync(override val label: String, override val detail: String?) : PlaybackFix
    /** Has the server convert this title from the same spot (this playback only). */
    data class Convert(override val label: String, override val detail: String?) : PlaybackFix
    /**
     * Has the server convert only one part from the same spot (this playback only): the sound
     * ([codec] a sound format), the picture passed through untouched, or the picture ([codec] a
     * video format), the original sound copied untouched.
     */
    data class ConvertPart(val codec: String, override val label: String, override val detail: String?) : PlaybackFix
}

/** One reason an item doesn't play as it is, in plain words, with what can be done. */
data class PlaybackFinding(
    val title: String,
    val text: String,
    val fixes: List<PlaybackFix> = emptyList(),
    /** What only the server's admin can change, when that's the real fix. */
    val adminTip: String? = null,
)

/** How much of the original reaches the screen. */
enum class PlaybackQuality(val label: String) {
    ORIGINAL("Plays directly"),
    REPACKAGED("Repackaged"),
    SOUND_CONVERTED("Sound converted"),
    PICTURE_CONVERTED("Picture converted"),
}

data class PlaybackDiagnosis(
    val quality: PlaybackQuality,
    /** One sentence on what the server is doing. */
    val summary: String,
    val findings: List<PlaybackFinding>,
    /** What the server answered, for the media information. */
    val plan: dev.nitrate.core.model.PlaybackPlan? = null,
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
        /** True when Nitrate itself asked for a transcode after direct play failed. */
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
                "Direct play is off",
                "Direct play is turned off in this device's Picture & sound settings (Advanced), so everything goes through the server.",
                listOf(PlaybackFix.Change(SettingsChange.AllowDirectPlay, "Turn direct play on", null)),
            )
            if (!settings.allowDirectStream && plan.method == PlayMethod.TRANSCODE) findings += PlaybackFinding(
                "Repackaging is off",
                "Direct stream is turned off in Picture & sound settings (Advanced), so files the server could simply repackage are converted instead.",
                listOf(PlaybackFix.Change(SettingsChange.AllowDirectStream, "Turn direct stream on", null)),
            )
        }

        if (forcedTranscode) findings += PlaybackFinding(
            "Converted this time",
            "Playing the file as it is failed, so the server converts it for this play. Nothing is remembered: the next play tries it as it is again.",
            listOf(PlaybackFix.PlayOriginal("Play original", "Tries the file as it is again from this moment.")),
        )
        // Parts this play has converted alone: the next play tries them here again unless the user says always.
        for (id in converted.sorted()) {
            val name = codecName(id)
            val sound = id in DeviceCapabilities.AUDIO_CODECS
            handled += if (sound) listOf("AudioCodecNotSupported") else listOf("VideoCodecNotSupported", "VideoProfileNotSupported", "VideoLevelNotSupported", "VideoCodecTagNotSupported")
            findings += PlaybackFinding(
                "$name converted this time",
                "For this play the server converts the ${if (sound) "sound" else "picture"} ($name); the ${if (sound) "picture" else "sound"} goes as it is. " +
                    "Nothing is remembered: the next play tries $name on this device again, unless you choose to always convert it here.",
                listOfNotNull(
                    PlaybackFix.PlayOriginal("Play original", "Tries $name on this device again from this moment."),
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
                    measured == null -> "The device check (Settings → Tools) can time it on your library's hardest $name file."
                    measured.outcome == Outcome.PASSED -> "The device check played your library's hardest $name file smoothly here" + (if (measured.dropped > 0) " (${measured.dropped} of ${measured.shown + measured.dropped} frames dropped)." else ".")
                    else -> "The device check found your library's hardest $name file too much for it here (${measured.dropped} of ${measured.shown + measured.dropped} frames dropped)."
                }
                findings += PlaybackFinding(
                    "$name is decoded in software here",
                    "This device has no $name decoder of its own, so Nitrate decodes it in software. $check If the picture stutters or breaks up, have the server convert it.",
                    listOfNotNull(
                        PlaybackFix.ConvertPart(codec, "Convert this time", "From this moment, for this play: the server converts the picture; the sound goes as it is."),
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
                    "InterlacedVideoNotSupported" in reasons -> "The video is interlaced (made for old TVs), and this device can't show it as it is"
                    "AnamorphicVideoNotSupported" in reasons -> "The video uses stretched (anamorphic) pixels, which this device can't show as they are"
                    "VideoFramerateNotSupported" in reasons -> "The video's frame rate is more than this device's decoder takes"
                    "VideoRotationNotSupported" in reasons -> "The video is stored rotated, which this device can't undo itself"
                    else -> "The video uses more reference frames than this device's decoder takes"
                }
                findings += PlaybackFinding("The picture needs converting", "$what, so the server converts the picture.", liftLevelLimits(video, settings) + versionFixes(plan),
                    adminTip = "A version encoded for playback devices (for example H.264 or HEVC, progressive) would play directly.")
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
            "The sound is a separate file",
            "This audio track is stored next to the video as its own file, so the server joins the two as it streams.",
            otherAudio(streams, audio, caps, settings, external = false),
        )

        if (burnIn) {
            handled += "SubtitleCodecNotSupported"
            findings += subtitleFinding(subtitle!!, streams, drawsImages = caps.engine != PlayerEngine.APPLE, convertedAnyway = reasons.any { it != "SubtitleCodecNotSupported" })
        }

        if (handles("ContainerNotSupported")) findings += PlaybackFinding(
            "Repackaged for this device",
            "This device doesn't open ${plan.source.container?.uppercase()?.let { "$it files" } ?: "this kind of file"}, so the server " +
                "repackages it as it streams. Nothing is re-encoded and nothing is lost.",
        )
        if (handles("StreamCountExceedsLimit")) findings += PlaybackFinding(
            "Too many tracks",
            "The file holds more tracks than this device opens at once, so the server sends only the ones you're using.",
        )
        if (handles("UnknownVideoStreamInfo")) findings += PlaybackFinding(
            "The server doesn't know this file well",
            "Jellyfin hasn't fully analysed this file's video, so it plays it safe and converts it.",
            adminTip = "Refreshing the item's metadata (or a library scan) usually lets the server read the file properly.",
        )
        if (handles("DirectPlayError") && !forcedTranscode) findings += PlaybackFinding(
            "Direct play failed",
            "The server noted that playing this file directly failed, so it converts it.",
            listOf(PlaybackFix.Retry("Try direct play again", null)),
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
                    "${r.name}: the checks disagree",
                    "${r.disagreement}.",
                    listOfNotNull(r.fix?.let { PlaybackFix.Change(it, r.fixLabel ?: "Change", "Saved for this device (Picture & sound → Advanced → Formats).") }),
                ))
            }
        }

        // Anything the server named that isn't covered above, said as plainly as we can.
        (reasons - handled).forEach { r ->
            findings += PlaybackFinding(r.toReadableReason(), "The server gave this as a reason to convert the file.", versionFixes(plan))
        }

        val quality = when {
            plan.method == PlayMethod.DIRECT_PLAY -> PlaybackQuality.ORIGINAL
            plan.method == PlayMethod.DIRECT_STREAM -> PlaybackQuality.REPACKAGED
            videoTouched(reasons, burnIn, forcedTranscode) || video == null && audio == null -> PlaybackQuality.PICTURE_CONVERTED
            else -> PlaybackQuality.SOUND_CONVERTED
        }
        val summary = when (quality) {
            PlaybackQuality.ORIGINAL -> "The file goes to this device untouched: best quality, no work for the server."
            PlaybackQuality.REPACKAGED -> "Same picture and sound; the server only rewraps the file as it streams."
            PlaybackQuality.SOUND_CONVERTED -> if (video == null) "The server converts the sound for this device." else "The picture is sent as it is; only the sound is converted."
            PlaybackQuality.PICTURE_CONVERTED -> "The server re-encodes the picture: this costs some quality and a lot of server power."
        }
        return PlaybackDiagnosis(quality, summary, findings.filter { plan.method != PlayMethod.DIRECT_PLAY || it.fixes.isNotEmpty() })
    }

    private val VIDEO_REASONS = setOf(
        "VideoCodecNotSupported", "VideoProfileNotSupported", "VideoLevelNotSupported", "VideoCodecTagNotSupported",
        "VideoResolutionNotSupported", "VideoBitDepthNotSupported", "VideoRangeTypeNotSupported", "VideoFramerateNotSupported",
        "RefFramesNotSupported", "AnamorphicVideoNotSupported", "InterlacedVideoNotSupported", "VideoRotationNotSupported",
        "VideoBitrateNotSupported", "ContainerBitrateExceedsLimit", "UnknownVideoStreamInfo", "DirectPlayError",
    )

    private fun videoTouched(reasons: Set<String>, burnIn: Boolean, forced: Boolean) = burnIn || forced || reasons.any { it in VIDEO_REASONS }

    private fun codecName(codec: String?) = when (codec?.lowercase()) {
        null -> "this format"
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
                    v.id, "Play ${v.name?.let { "\"$it\"" } ?: "another version"} instead",
                    if (v.directPlay) "That version plays directly on this device." else "That version only needs repackaging.",
                )
            }

    /** The user's own settings that stop [id], with the fixes for each. */
    private fun settingsBlocks(id: String, name: String, settings: PlaybackSettings): Pair<String, List<PlaybackFix>>? = when {
        settings.overrides[id] == Override.NEVER ->
            "$name is set to Server converts on this device (Picture & sound → Advanced → Formats)." to
                listOf(PlaybackFix.Change(SettingsChange.ClearOverride(id), "Play original", "Sets $name back to Automatic on this device."))
        else -> null
    }

    /** "Always convert [name] here", unless it already is. */
    private fun alwaysConvert(id: String, name: String, settings: PlaybackSettings): PlaybackFix? =
        PlaybackFix.Change(SettingsChange.ConvertHere(id), "Always convert $name here", "Saved for this device (Picture & sound → Advanced → Formats: Server converts).")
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
        val convertNow = PlaybackFix.ConvertPart(codec, "Convert this time", "From this moment, for this play: the server converts the picture; the sound goes as it is.")
        val dropping = "It has dropped about $perMinute frames a minute here."
        return when {
            rated != null && fileLevel != null && fileLevel > rated -> PlaybackFinding(
                "The picture stutters: the file asks more than the decoder is rated for",
                "$dropping This file is $name level ${CodecLevels.label(codec, fileLevel)}; this device's $name decoder is rated ${CodecLevels.label(codec, rated)}. Have the server convert it.",
                listOfNotNull(
                    convertNow,
                    PlaybackFix.Change(
                        SettingsChange.LimitLevel(codec, rated),
                        "Always convert $name above level ${CodecLevels.label(codec, rated)} here",
                        "Saved for this device; Formats lists it, and holding OK there (a long press) clears it.",
                    ).takeIf { (settings.codecMaxLevel[codec] ?: Int.MAX_VALUE) > rated },
                ),
            )
            rated != null && refs != null && w != null && h != null && refsNeed != null && refsNeed > rated -> {
                val holds = CodecLevels.h264MaxRefFrames(rated, w, h)
                PlaybackFinding(
                    "The picture stutters: too many reference frames for the decoder",
                    "$dropping This file uses $refs reference frames at ${h}p, which takes level ${CodecLevels.label(codec, refsNeed)}" +
                        (fileLevel?.let { " (it's labelled ${CodecLevels.label(codec, it)})" } ?: "") +
                        "; this device's $name decoder is rated ${CodecLevels.label(codec, rated)}, which holds $holds at that size. Have the server convert it.",
                    listOfNotNull(
                        convertNow,
                        PlaybackFix.Change(
                            SettingsChange.LimitRefs(codec, holds),
                            "Always convert $name with more than $holds reference frames here",
                            "Saved for this device; Formats lists it, and holding OK there (a long press) clears it.",
                        ).takeIf { (settings.codecMaxRefs[codec] ?: Int.MAX_VALUE) > holds },
                    ),
                )
            }
            else -> PlaybackFinding(
                "The picture stutters",
                "$dropping " + (
                    if (fileLevel != null && rated != null) "The file ($name level ${CodecLevels.label(codec, fileLevel)}${refs?.let { ", $it reference frames" } ?: ""}) is within what the decoder is rated for (${CodecLevels.label(codec, rated)}), so it may be the network or the TV. "
                    else ""
                    ) + "Having the server convert it may help.",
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
        val what = listOfNotNull(level?.let { "level ${CodecLevels.label(codec, it)}" }, refs?.let { "$it reference frames" }).joinToString(" and ")
        return listOf(PlaybackFix.Change(SettingsChange.LiftLevelLimits(codec), "Lift the $what limit for ${codecName(codec)}", "It was set because files above it stuttered here."))
    }

    private fun videoCodecFinding(video: MediaStream, codec: String?, caps: DeviceCapabilities, settings: PlaybackSettings, plan: PlaybackPlan): PlaybackFinding {
        val name = codecName(codec)
        codec?.let { settingsBlocks(it, name, settings) }?.let { (text, fixes) ->
            return PlaybackFinding("$name is converted here", text, fixes + versionFixes(plan))
        }
        liftLevelLimits(video, settings).takeIf { it.isNotEmpty() }?.let { lift ->
            return PlaybackFinding("$name above your limit is converted here", "You chose to have the server convert $name files like this one here, after files like it stuttered.", lift + versionFixes(plan))
        }
        val decoder = codec?.let { caps.video[it] }
        val detail = listOfNotNull(video.profile, video.bitDepth?.let { "$it-bit" }).joinToString(", ")
        return if (decoder == null) PlaybackFinding(
            "This device can't decode $name",
            "There's no $name decoder on this device, so the server converts the picture.",
            versionFixes(plan) + listOfNotNull(
                codec?.takeIf { it in DeviceCapabilities.VIDEO_CODECS }?.let {
                    PlaybackFix.Change(SettingsChange.ForceAllow(it), "Try $name anyway", "Some devices play more than they report. If it fails, Nitrate goes back to converting.")
                },
            ),
            adminTip = "A version in H.264 or HEVC would play directly on this device.",
        ) else PlaybackFinding(
            "This $name file is beyond the decoder",
            "This device decodes $name, but not this file's kind" + (if (detail.isNotEmpty()) " ($detail)" else "") + ", so the server converts the picture.",
            versionFixes(plan),
            adminTip = "A version encoded with a more common $name profile would play directly.",
        )
    }

    private fun resolutionFinding(video: MediaStream, codec: String?, caps: DeviceCapabilities, settings: PlaybackSettings, plan: PlaybackPlan): PlaybackFinding {
        val height = video.height ?: 0
        val name = codecName(codec)
        val size = if (height >= 2000) "4K" else "${height}p"
        val fixes = mutableListOf<PlaybackFix>()
        val reasons = mutableListOf<String>()
        settings.maxResolution.height?.takeIf { height > it }?.let {
            reasons += "this device's Picture & sound settings (Advanced) limit videos to ${settings.maxResolution.label}"
            fixes += PlaybackFix.Change(SettingsChange.ResolutionAuto, "Set the resolution limit to Auto", null)
        }
        codec?.let { settings.codecMaxHeight[it] }?.takeIf { height > it }?.let {
            reasons += "$name is limited to ${it}p here (set after the playback test)"
            fixes += PlaybackFix.Change(SettingsChange.LiftHeightLimit(codec), "Lift the ${it}p limit for $name", "It was set because larger $name videos stuttered here.")
        }
        val decoder = codec?.let { caps.video[it] }
        if (decoder != null && !decoder.hardware && height > CapabilityRules.SOFTWARE_MAX_HEIGHT && settings.overrides[codec] != Override.ALWAYS) {
            reasons += "this device decodes $name in software only, which Nitrate keeps to 1080p"
            fixes += PlaybackFix.Change(SettingsChange.ForceAllow(codec), "Allow $size $name anyway", "Software decoding may stutter. If it fails, Nitrate goes back to converting.")
        }
        if (decoder != null && height > decoder.maxHeight) reasons += "this device's $name decoder only goes up to ${decoder.maxHeight}p"
        val text = if (reasons.isEmpty()) "The video is $size, more than this device takes, so the server scales it down." else
            "The video is $size, but ${reasons.joinToString("; ")}. The server scales it down."
        return PlaybackFinding("The video is too large for this device", text, fixes + versionFixes(plan))
    }

    private fun bitDepthFinding(video: MediaStream, codec: String?, caps: DeviceCapabilities, settings: PlaybackSettings, plan: PlaybackPlan): PlaybackFinding {
        val name = codecName(codec)
        val fixes = mutableListOf<PlaybackFix>()
        val text = when {
            codec != null && codec in settings.eightBitOnly -> {
                fixes += PlaybackFix.Change(SettingsChange.AllowTenBit(codec), "Allow 10-bit $name", "It was turned off here because 10-bit $name failed.")
                "10-bit $name is turned off in this device's Picture & sound settings (Advanced)."
            }
            codec != null && caps.video[codec]?.softwareTenBit == true && (video.height ?: 0) > CapabilityRules.SOFTWARE_MAX_HEIGHT ->
                "This device decodes 10-bit $name only in software, which keeps to ${CapabilityRules.SOFTWARE_MAX_HEIGHT}p; this one is ${video.height}p, so the server converts it."
            codec != null && caps.video[codec]?.tenBit == false -> {
                fixes += PlaybackFix.Change(SettingsChange.AllowTenBit(codec), "Try 10-bit $name", "Many devices play 10-bit without saying so. The playback test can check for sure.")
                "This device doesn't report 10-bit $name, so the server converts the picture to 8-bit."
            }
            else -> "The video is ${video.bitDepth ?: 10}-bit, more than this device's decoder takes, so the server converts it."
        }
        return PlaybackFinding("10-bit video", text, fixes + versionFixes(plan))
    }

    private fun rangeFinding(video: MediaStream, caps: DeviceCapabilities, settings: PlaybackSettings, plan: PlaybackPlan): PlaybackFinding {
        val range = video.rangeType ?: "HDR"
        val name = rangeName(range)
        val id = CapabilityRules.failureCapabilityId(plan, videoFailed = true)
        id?.let { settingsBlocks(it, name, settings) }?.let { (text, fixes) ->
            return PlaybackFinding("$name is converted here", text, fixes + versionFixes(plan))
        }
        val profile5 = range == "DOVI"
        val text = if (profile5) "This video is Dolby Vision with no HDR10 layer to fall back on, and this display doesn't do Dolby Vision, so the server converts its colours to SDR."
        else "This display doesn't show $name, so the server converts the colours to SDR (tone mapping). Colours may look flatter than intended."
        return PlaybackFinding("$name isn't shown on this display", text, versionFixes(plan),
            adminTip = "Hardware tone mapping on the server keeps this smooth; an SDR or HDR10 version would play directly.")
    }

    private fun bitrateFinding(plan: PlaybackPlan, settings: PlaybackSettings, quality: QualityDecision?): PlaybackFinding {
        val bitrate = plan.source.bitrate
        // Away, on mobile data or lowered: that limit, not the home one, made the server send less.
        quality?.takeIf { it.place != NetworkPlace.HOME || it.lowered }?.let { q ->
            val why = if (q.lowered) "it kept buffering, so the quality was lowered to ${formatBitrate(q.limitBps)} for this title"
            else "${q.place.label.lowercase()}, this device's limit is ${if (q.auto) "Auto: " else ""}${formatBitrate(q.limitBps)}"
            val setting = if (q.place == NetworkPlace.MOBILE_DATA) "Quality on mobile data" else "Quality away from home"
            return PlaybackFinding(
                "The file is bigger than the limit",
                (bitrate?.let { "The file needs ${formatBitrate(it)}; " } ?: "") + "$why, so the server sends a smaller stream. Change it in Settings → Picture & sound → $setting.",
                versionFixes(plan),
            )
        }
        val needed = bitrate?.let { b -> PlaybackSettings.BITRATES.filter { it >= b }.minOrNull() }
        val mbps = { b: Int -> if (b >= PlaybackSettings.NO_LIMIT) "no limit" else "${(b + 999_999) / 1_000_000} Mbps" }
        val fixes = buildList<PlaybackFix> {
            if (needed != null && needed > settings.maxBitrate) add(PlaybackFix.Change(SettingsChange.Bitrate(needed), "Raise the limit to ${mbps(needed)}", "Only if your connection to the server keeps up."))
            addAll(versionFixes(plan))
        }
        val text = when {
            bitrate == null -> "The file is more than the bitrate limit allows, so the server sends a smaller stream."
            bitrate > settings.maxBitrate -> "The file needs ${mbps(bitrate)}, but this device's limit is ${mbps(settings.maxBitrate)}, so the server sends a smaller stream."
            else -> "The file needs ${mbps(bitrate)}. That's within this device's limit, so the limit is likely the server's own for your account."
        }
        return PlaybackFinding("The file is bigger than the limit", text, fixes,
            adminTip = "If you're away from home, the server's remote streaming limit for your account may apply (Dashboard → Users → your user).")
    }

    private fun audioFinding(audio: MediaStream, reasons: Set<String>, streams: List<MediaStream>, caps: DeviceCapabilities, settings: PlaybackSettings, pictureTouched: Boolean): PlaybackFinding {
        val codec = audio.codec?.lowercase()
        val name = codecName(codec)
        val others = otherAudio(streams, audio, caps, settings, external = true)
        val reassure = if (pictureTouched) "" else " The picture isn't touched."
        codec?.let { settingsBlocks(it, name, settings) }?.let { (text, fixes) ->
            return PlaybackFinding("$name sound is turned off here", text + reassure, fixes + others)
        }
        val supported = codec?.let { caps.audio[it]?.supported } == true
        val text = when {
            "AudioChannelsNotSupported" in reasons -> "This track has ${audio.channelLayout ?: "${audio.channels ?: "more"} channels"}, more than this device plays, so the server mixes it down."
            "SecondaryAudioNotSupported" in reasons -> "This device only plays a file's first audio track, so the server sends the one you picked on its own."
            !supported -> "This device can't decode $name sound or pass it to a receiver, so the server converts it."
            else -> "This $name track is a kind this device's decoder doesn't take, so the server converts it."
        }
        return PlaybackFinding("The sound needs converting", text + reassure, others)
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
                PlaybackFix.UseAudio(s.index, "Switch to ${s.title ?: listOfNotNull(s.language, codecName(s.codec)).joinToString(" ")}", "This track plays as it is here.")
            }

    private fun subtitleFinding(subtitle: MediaStream, streams: List<MediaStream>, drawsImages: Boolean, convertedAnyway: Boolean): PlaybackFinding {
        val name = codecName(subtitle.codec)
        val text = streams.filter { it.kind == StreamKind.SUBTITLE && it.index != subtitle.index && subtitleMimeType(it.codec) != null }
            .sortedByDescending { it.language != null && it.language == subtitle.language }
        val sameLanguage = text.firstOrNull { it.language == subtitle.language && it.isForced == subtitle.isForced }
        val fixes = buildList<PlaybackFix> {
            sameLanguage?.let { add(PlaybackFix.UseSubtitle(it.index, "Use ${it.title ?: it.language ?: "the text"} subtitles", "Text subtitles are drawn by this device: no converting.")) }
            add(PlaybackFix.UseSubtitle(-1, "Turn subtitles off", null))
        }
        val image = subtitleMimeType(subtitle.codec) == null
        val why = when {
            // Media3 draws PGS and DVD subtitles itself; the converted stream (MPEG-TS) just can't carry them.
            image && drawsImages && convertedAnyway -> "The server converts this video for another reason, and $name subtitles can't travel in the converted stream"
            image -> "$name subtitles are pictures, and this device can't draw them"
            else -> "This device can't show these $name subtitles itself"
        }
        return PlaybackFinding(
            "Subtitles are being burned in",
            "$why, so the server paints them into the video. That means converting the whole picture.",
            fixes,
            adminTip = if (sameLanguage == null) "Downloading text subtitles for this title (Subtitles → Search) avoids it." else null,
        )
    }
}
