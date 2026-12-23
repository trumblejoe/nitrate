package dev.nitrate.core.downloads

import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSource
import kotlinx.serialization.Serializable

@Serializable
enum class DownloadState { QUEUED, DOWNLOADING, PAUSED, FAILED, COMPLETED }

/** A subtitle saved next to the video. */
@Serializable
data class LocalSubtitle(
    val streamIndex: Int,
    val file: String,
    val codec: String,
    val language: String? = null,
    val title: String? = null,
    val isDefault: Boolean = false,
    val isForced: Boolean = false,
)

/**
 * One downloaded (or downloading) item for one user on one server. [item] is a snapshot for
 * showing it offline; its [MediaItem.user] holds the watch state, updated by offline playback.
 */
@Serializable
data class DownloadRecord(
    val itemId: String,
    val serverUrl: String,
    val userId: String,
    val item: MediaItem,
    val quality: DownloadQuality,
    val hevc: Boolean = false,
    val state: DownloadState = DownloadState.QUEUED,
    val bytesDownloaded: Long = 0,
    /** From the server's Content-Length when it sends one (originals), else the estimate. */
    val totalBytes: Long? = null,
    val videoFile: String? = null,
    /** The Companion's readings of the file's subtitles when downloaded, so tracks are chosen by kind offline. */
    val trackFacts: dev.nitrate.core.playback.TrackFacts? = null,
    /** The show's (or film's) original language when downloaded, for its way of watching offline. */
    val originalLanguage: String? = null,
    /** The downloaded file's streams, for track selection offline. */
    val source: MediaSource? = null,
    val subtitles: List<LocalSubtitle> = emptyList(),
    val posterFile: String? = null,
    val backdropFile: String? = null,
    val error: dev.nitrate.core.words.Words? = null,
    val createdAtMs: Long = 0,
    val completedAtMs: Long? = null,
    /** Watch state changed on this device and not yet sent to the server. */
    val pendingSync: Boolean = false,
    /** When it was last played to its end here on the user's own, until that's in their watch diary (the Watched mark can't say: it stays from before). */
    val finishedAtMs: Long? = null,
    /** When the local watch state last changed. */
    val watchedAtMs: Long? = null,
    /** Added by a [SmartRule]; removed by it once watched. Manual downloads are never removed. */
    val auto: Boolean = false,
    /** Tracks picked when it was asked for (null: the show's remembered choice, else the server's picks). */
    val audioIndex: Int? = null,
    val subtitleIndex: Int? = null,
    /** Have the server draw the subtitle into the picture (converted downloads only). */
    val burnInSubtitles: Boolean = false,
    /** The subtitle drawn into the picture, once downloaded. */
    val burnedSubtitle: Int? = null,
    /**
     * Styled (ASS/SSA) subtitles saved whole for libass (stream index → file), including ones
     * embedded in an original, and the file's fonts (paths under the download's folder).
     */
    val assFiles: Map<Int, String> = emptyMap(),
    val fontFiles: List<String> = emptyList(),
    /** Packed for this [Trip] (and which of its picks): cleared with the trip, never by smart downloads. */
    val tripId: String? = null,
    val tripPickId: String? = null,
    /**
     * Downloaded from a watch group's card or a page entered from a group: its plays count for that
     * group, as plays from the card do, and never touch the user's own Watched or resume point. One
     * downloaded from the user's own library (null) plays as theirs, whatever card it's played from.
     */
    val watchGroupId: String? = null,
    /** Watched with a group on this device (sent by `syncWatchState` to [groupPendingId]'s record). */
    val groupPlayed: Boolean = false,
    /** Where it was left with a group on this device. */
    val groupPositionMs: Long = 0,
    /**
     * The group the play on this device counted for ([groupPlayed], [groupPositionMs]), not sent
     * yet: the download's own group ([watchGroupId]) unless it was started from another group's card.
     */
    val groupPendingId: String? = null,
    /**
     * Kept by "Shows you're watching" or a show's own setting ([Keeping]): the source's key
     * ("show:…", "playlist:…", "group:…:…"). Null for downloads the user made themselves.
     */
    val keptFor: String? = null,
    /**
     * A sitting of this playlist played on this device (started from the playlist's place), not sent
     * yet: counted in the playlist's own record, as [listPlayed] and [listPositionMs].
     */
    val listPendingId: String? = null,
    val listPlayed: Boolean = false,
    val listPositionMs: Long = 0,
) {
    val key get() = Key(serverUrl, userId, itemId)

    /** Watch state played on this device not sent yet: the user's own, a group's or a playlist's. */
    val unsent get() = pendingSync || groupPendingId != null || listPendingId != null

    /** 0..1, or null when the size is unknown. */
    val progress: Float? get() = totalBytes?.takeIf { it > 0 }?.let { (bytesDownloaded.toFloat() / it).coerceIn(0f, if (state == DownloadState.COMPLETED) 1f else 0.99f) }

    data class Key(val serverUrl: String, val userId: String, val itemId: String)
}

/** Per-device download preferences. */
@Serializable
data class DownloadSettings(
    val quality: DownloadQuality = DownloadQuality.MEDIUM,
    /** Ask the server for HEVC: smaller files, if this device decodes HEVC. */
    val hevc: Boolean = false,
    val wifiOnly: Boolean = true,
    /**
     * "Shows you're watching": keep the next [followCount] parts of the shows played lately, the
     * playlists part-way through ([followPlaylists]) and the watch groups' titles ([followGroups]).
     */
    val follow: Boolean = false,
    val followCount: Int = Keeping.DEFAULT_EPISODES,
    val followPlaylists: Boolean = true,
    val followGroups: Boolean = true,
    /** Shows (series ids) "Shows you're watching" leaves alone. */
    val followSkip: Set<String> = emptySet(),
    /** Room for everything kept automatically (followed and set per show). */
    val keepLimitBytes: Long = Keeping.DEFAULT_LIMIT_BYTES,
    /** The offer of "Shows you're watching" was answered (turned on, or Not now): not shown again. */
    val followOffered: Boolean = false,
)

/**
 * Smart downloads for one show: keep the next [keep] unwatched episodes on the device and delete
 * the ones this rule downloaded once they're watched.
 */
@Serializable
data class SmartRule(
    val serverUrl: String,
    val userId: String,
    val seriesId: String,
    val seriesName: String,
    val keep: Int = 3,
    val quality: DownloadQuality = DownloadQuality.MEDIUM,
    val hevc: Boolean = false,
    val deleteWatched: Boolean = true,
)

@Serializable
data class DownloadsData(
    val records: List<DownloadRecord> = emptyList(),
    val settings: DownloadSettings = DownloadSettings(),
    val rules: List<SmartRule> = emptyList(),
)

/** Tracks picked in the download dialog. Indices only for a single title; [burnIn] for a converted download. */
data class TrackRequest(val audioIndex: Int? = null, val subtitleIndex: Int? = null, val burnIn: Boolean = false)
