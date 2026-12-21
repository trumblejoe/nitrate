package dev.nitrate.core.stats

import dev.nitrate.core.playback.codecLabel
import dev.nitrate.core.playback.toReadableReason
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/** What a [PlayLine] is of: an app, or what the files' video or audio is in. */
enum class PlayLineKind { APP, VIDEO, AUDIO }

/** An app's or a format's plays by what the server had to do: sent as they are ([most]), repackaged or with only the audio converted, or with the video converted (for an audio format: the audio converted). */
data class PlayLine(val kind: PlayLineKind, val name: String?, val range: String?, val uhd: Boolean, override val titles: Int, val asIs: Int, val light: Int, val heavy: Int) : UseSplit {
    override val most get() = asIs
    override val some get() = light
    override val none get() = heavy

    /** "Jellyfin Web", "4K HEVC, Dolby Vision", "DTS". */
    val label: Words get() = when {
        kind == PlayLineKind.APP -> name?.let { Words.plain(it) } ?: words("playback_stats_unknown_app")
        kind == PlayLineKind.AUDIO -> Words.plain(codecLabel(name))
        else -> {
            val codec = Words.plain(if (uhd) "4K ${codecLabel(name)}" else codecLabel(name))
            when (range) { null -> null; "DOVI" -> "Dolby Vision"; "HDR10Plus" -> "HDR10+"; else -> range }
                ?.let { listOf(codec, Words.plain(it)).joined(words("words_comma")) } ?: codec
        }
    }

    /** "24 plays". */
    val count: Words get() = plural("playback_stats_plays", titles, titles)

    /** "72% as they are, 18% repackaged or audio converted, 10% video converted". */
    val said: Words get() = percents().let { (a, b, c) -> if (kind == PlayLineKind.AUDIO) words("playback_stats_audio_line", a, c) else words("playback_stats_line", a, b, c) }
}

/** Why the server didn't send a file as it is ([code]: Jellyfin's name for it), and for how many plays. */
data class PlayReason(val code: String, val plays: Int) {
    val label: Words get() = when (code) {
        "ContainerNotSupported" -> words("playback_reason_container")
        "VideoCodecNotSupported", "VideoCodecTagNotSupported" -> words("playback_reason_video_format")
        "AudioCodecNotSupported" -> words("playback_reason_audio_format")
        "SubtitleCodecNotSupported" -> words("playback_reason_subtitles")
        "VideoRangeTypeNotSupported" -> words("playback_reason_range")
        "VideoProfileNotSupported", "VideoLevelNotSupported", "VideoBitDepthNotSupported", "RefFramesNotSupported" -> words("playback_reason_video_profile")
        "VideoResolutionNotSupported" -> words("playback_reason_resolution")
        "VideoFramerateNotSupported" -> words("playback_reason_frame_rate")
        "InterlacedVideoNotSupported" -> words("playback_reason_interlaced")
        "AudioChannelsNotSupported" -> words("playback_reason_channels")
        "AudioProfileNotSupported", "AudioSampleRateNotSupported", "AudioBitDepthNotSupported" -> words("playback_reason_audio_profile")
        "ContainerBitrateExceedsLimit", "VideoBitrateNotSupported", "AudioBitrateNotSupported" -> words("playback_reason_bitrate")
        "SecondaryAudioNotSupported" -> words("playback_reason_second_audio")
        "DirectPlayError" -> words("playback_reason_failed")
        else -> Words.plain(code.toReadableReason())
    }
}

/**
 * How everything was played and what the server had to do for it (Companion feature
 * `playbackstats`, admins): totals only, never who watched or what. Kept from when the Companion
 * first had it, so there is nothing before that.
 */
data class PlaybackStats(
    /** When the record began; null: nothing recorded yet. */
    val recordedSinceMs: Long?,
    val plays: Int,
    val asIs: Int,
    val repackaged: Int,
    val sound: Int,
    val picture: Int,
    /** Of [picture], by graphics hardware. */
    val hardware: Int,
    /** The most plays with the video converted at one moment, and the day. */
    val mostAtOnce: Int,
    val mostAtOnceDay: Long?,
    /** The reasons, most plays first; a play may have several. */
    val reasons: List<PlayReason>,
    val apps: List<PlayLine>,
    val video: List<PlayLine>,
    val audio: List<PlayLine>,
) {
    /** Everything as one bar, as each app's is. */
    val all: PlayLine get() = PlayLine(PlayLineKind.APP, null, null, false, plays, asIs, repackaged + sound, picture)

    /** "72% as they are, 8% repackaged, 10% with the audio converted, 10% with the video converted". */
    val said: Words get() = percentsOf(plays, listOf(asIs, repackaged, sound, picture)).let { (a, b, c, d) -> words("playback_stats_all_line", a, b, c, d) }

    /** Share of plays sent as they are, in whole percents. */
    val asIsPercent: Int get() = percentsOf(plays, listOf(asIs, plays - asIs)).first()

    /** "Graphics hardware converted 6 of 8 videos."; null with none converted. */
    val hardwareSaid: Words? get() = if (picture > 0) plural("playback_stats_hardware", picture, hardware, picture) else null

    companion object {
        const val FEATURE = "playbackstats"
    }
}
