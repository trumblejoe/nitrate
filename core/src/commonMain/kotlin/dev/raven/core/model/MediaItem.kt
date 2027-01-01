package dev.raven.core.model

import kotlinx.serialization.Serializable

/**
 * Raven's own view of a library item. Screens use this, never a server SDK's types, so the
 * same UI works whichever client library talks to the server (Android SDK today, a
 * multiplatform client for iOS later).
 */
@Serializable
data class MediaItem(
    val id: String,
    val name: String,
    val kind: ItemKind,
    /** The server's sort name (lowercase, articles dropped), when the query asked for it. */
    val sortName: String? = null,
    val mediaKind: MediaKind? = null,
    val overview: String? = null,
    val tagline: String? = null,
    val productionYear: Int? = null,
    /** Last year of a series that has ended. */
    val endYear: Int? = null,
    val officialRating: String? = null,
    /** An admin's own rating (Jellyfin's Custom rating), which the lock on grown-up titles goes by first, as Jellyfin's own parental controls do. */
    val customRating: String? = null,
    val communityRating: Float? = null,
    val criticRating: Float? = null,
    val runtimeMs: Long? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val collection: CollectionKind? = null,
    /** The file's kind, where the server says (books: "epub", "cbz", "pdf"…). */
    val container: String? = null,
    /** The folder (or season, album…) the server lists it under. */
    val parentId: String? = null,
    // Episodes and seasons
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonId: String? = null,
    /** Season number of an episode (0 for specials), or the number of a season. */
    val seasonNumber: Int? = null,
    val indexNumber: Int? = null,
    /** Last episode in a multi-episode file (S01E01-E02). */
    val indexNumberEnd: Int? = null,
    /** How many items it holds (a season's episodes), when the server said. Never a library's titles: Jellyfin counts its top folders there (core `LibraryCount`). */
    val childCount: Int? = null,
    val airsBeforeSeason: Int? = null,
    val airsBeforeEpisode: Int? = null,
    val airsAfterSeason: Int? = null,
    val user: UserState = UserState(),
    val images: ItemImages = ItemImages(),
    val people: List<Person> = emptyList(),
    /** Picture and sound quality labels, e.g. 4K, Dolby Vision, Atmos (see QualityBadges). */
    val badges: List<String> = emptyList(),
    /** Music: the album a track is on, and who made it. */
    val album: String? = null,
    /** Jellyfin's loudness measurement: the gain in dB that brings this track (or album) to its target. */
    val normalizationGain: Double? = null,
    val albumId: String? = null,
    val artists: List<String> = emptyList(),
    val albumArtist: String? = null,
    val albumArtistId: String? = null,
    /** This item's entry in the playlist it was listed from, for removing or moving it. */
    val playlistEntryId: String? = null,
    /** When the server added it (epoch ms), where known. */
    val dateAddedMs: Long? = null,
    /** The server's etag for it, where asked for: it changes whenever the item is saved (a playlist: its entries). */
    val version: String? = null,
    /**
     * Shown spoiler-safe (core `partners/Spoilers.safe`): named "Episode 5", its description left out,
     * its picture blurred. Never stored.
     */
    @kotlinx.serialization.Transient
    val spoiler: Boolean = false,
    /** First air or release date (epoch ms), where known. */
    val premiereDateMs: Long? = null,
    /** The title's original language as Jellyfin's details hold it ("ja"), for ways of watching; shows and films only. */
    val originalLanguage: String? = null,
    /** Copies of this title the server has (4K, 1080p...), when there's more than one. */
    val versions: List<MediaVersion> = emptyList(),
    /** Files the title is split across (part 1, part 2...), when more than one. */
    val partCount: Int? = null,
    /** How a 3D film packs its two views (null: 2D). */
    val video3D: dev.raven.core.playback.Video3D? = null,
    val chapters: List<Chapter> = emptyList(),
    /** Trailers on the web (YouTube...), as the server lists them. */
    val remoteTrailers: List<RemoteTrailer> = emptyList(),
    /** How many trailer files and extras (behind the scenes, deleted scenes...) the server has. */
    val localTrailerCount: Int = 0,
    val specialFeatureCount: Int = 0,
    /** What kind of extra this is ("Trailer", "Behind the scenes"...), for extras. */
    val extraType: String? = null,
    /** An episode the library doesn't have: missing, or not aired yet (see [premiereDateMs]). */
    val isMissing: Boolean = false,
    /** Studios or networks that made it. */
    val studios: List<String> = emptyList(),
    /** A show's airing: still running or ended, and when it airs (only from a single-item lookup). */
    val airing: Airing? = null,
    /** What the file holds: picture, sound, subtitles, size (only from a single-item lookup). */
    val facts: MediaFacts? = null,
    /**
     * Not from the server: on Home's Watching together row, the watch group this card is for (one
     * card per group and title, so the same part can stand for two groups); playing it starts from
     * that group's card (`PlayOrigin.of`). Null everywhere else.
     */
    val watchGroupId: String? = null,
    /**
     * Not from the server: the playlist this card stands for (in Home's Continue Watching and Next Up, a
     * title opened from a playlist, the next one in a playlist being watched): playing it is a sitting
     * of that playlist, counted in the playlist's own record, not the user's. Null everywhere else.
     */
    val playlistId: String? = null,
    /** Not from the server: the collection's page this title was opened or played from, for what's safe to watch there. Null everywhere else. */
    val collectionId: String? = null,
    /**
     * Not from the server: a playlist's card in Home's Continue Watching and Next Up ([playlistId] its playlist):
     * opening it opens that playlist's page at this entry. False everywhere else.
     */
    val playlistCard: Boolean = false,
    /** Not from the server: on the card of a playlist followed on its broadcast schedule, where the user is with it. Null everywhere else. */
    val onSchedule: ScheduleNote? = null,
    /** Not from the server: [playlistId]'s name, on its card ([playlistCard]), to tell it from the title's own. */
    val playlistName: String? = null,
    /** Not from the server: on the card of a playlist or collection on a watchlist, which of its titles this is, and of how many. */
    val playlistPlace: PlaylistPlaceNote? = null,
    /** Not from the server: on a watch group's card of a playlist it is on a break in ([watchGroupId]), that break. Null everywhere else. */
    val onBreak: BreakNote? = null,
) {
    /** Played (or its card opened) as part of a rewatch ([playlistId]: core `Rewatches`), not from a playlist. */
    val isRewatch: Boolean get() = dev.raven.core.playlists.PlaylistRuns.isRewatch(playlistId)

    /** Whether opening it opens a playlist's page ([playlistCard]), rather than its own title's. */
    val opensPlaylist: Boolean get() = playlistCard && dev.raven.core.playlists.PlaylistRuns.isPlaylist(playlistId)

    /** Played (or its card opened) from one of the user's watchlists (core `Watchlists`). */
    val isListed: Boolean get() = dev.raven.core.playlists.PlaylistRuns.isListed(playlistId)

    /** What tells this card from others in its row: a title can be there for the user, for a playlist and for a group. */
    val cardId: String get() = listOfNotNull(id, playlistId?.let { "playlist:$it" }, watchGroupId?.let { "group:$it" }).joinToString("@")

    /** Whether Play has something to start here now: not an episode the library is missing, nor a title whose day on its schedule hasn't come (its card opens instead). */
    val playsNow: Boolean get() = !isMissing && onSchedule?.waiting != true

    val isEpisode get() = kind == ItemKind.EPISODE
    /** How many episodes its file holds: 2 for a double (S01E01-E02), else 1. Every count of episodes goes by this. */
    val episodeCount: Int get() {
        val first = indexNumber ?: return 1
        return ((indexNumberEnd ?: first) - first + 1).coerceAtLeast(1)
    }
    /** Something to play: not an episode the library is missing or that hasn't aired. */
    val isPlayable get() = kind in PLAYABLE && !isMissing

    /** Series name for episodes, otherwise the item's name. */
    val displayTitle get() = if (isEpisode) seriesName ?: name else name

    /** "S2:E5 · Episode name" for episodes, null otherwise. */
    /**
     * What a screen reader says for a card that shows only a picture: the title, and for an episode
     * the show with its season and episode in words (never the episode's name, which may spoil).
     */
    val spokenTitle: String get() = when {
        isEpisode -> listOfNotNull(seriesName ?: name, seasonNumber?.let { "season $it" }, indexNumber?.let { "episode $it" }).joinToString(", ")
        productionYear != null -> "$name, $productionYear"
        else -> name
    }

    val episodeLabel get() = if (!isEpisode) null else "S${seasonNumber ?: "?"}:E${indexNumber ?: "?"}" + (if (spoiler) "" else " · $name")

    companion object {
        val PLAYABLE = setOf(ItemKind.MOVIE, ItemKind.EPISODE, ItemKind.VIDEO, ItemKind.MUSIC_VIDEO, ItemKind.AUDIO, ItemKind.TV_CHANNEL, ItemKind.AUDIOBOOK)
    }
}

@Serializable
enum class ItemKind { MOVIE, SERIES, SEASON, EPISODE, VIDEO, MUSIC_VIDEO, AUDIO, MUSIC_ALBUM, MUSIC_ARTIST, TV_CHANNEL, PLAYLIST, BOX_SET, LIBRARY, FOLDER, PERSON, OTHER, BOOK, AUDIOBOOK }

/** The [at]th title of [of]. */
@Serializable
data class PlaylistPlaceNote(val at: Int, val of: Int)

@Serializable
enum class MediaKind { VIDEO, AUDIO }

/** What a library holds, which decides its pages and rows. */
@Serializable
enum class CollectionKind { MOVIES, TV_SHOWS, MUSIC, MUSIC_VIDEOS, HOME_VIDEOS, BOX_SETS, PLAYLISTS, BOOKS, PHOTOS, LIVE_TV, MIXED }

@Serializable
data class UserState(
    val played: Boolean = false,
    val playedPercentage: Double? = null,
    val positionMs: Long = 0,
    val isFavorite: Boolean = false,
    /** For series, seasons and playlists. */
    val unplayedCount: Int? = null,
    /** When it was last played (watched to the end or not), if ever. */
    val lastPlayedMs: Long? = null,
    /** How many times it's been played (the server counts each finish). */
    val playCount: Int = 0,
    /**
     * Not from the server: watched by the user, whatever [played] says here (a playlist's or a rewatch's own
     * record laid over the title replaces it). For spoilers: seen anywhere is seen.
     */
    val seen: Boolean = false,
) {
    /**
     * As the server leaves it once marked watched ([played]) or unwatched at [nowMs] (Jellyfin's own
     * rules for the button), for showing at once while the server does it. A show's or season's
     * unwatched count isn't known when unmarking: the server's answer gives it.
     */
    fun marked(played: Boolean, nowMs: Long): UserState =
        if (played) copy(played = true, positionMs = 0, playedPercentage = null, unplayedCount = unplayedCount?.let { 0 }, playCount = maxOf(playCount, 1), lastPlayedMs = lastPlayedMs ?: nowMs)
        else copy(played = false, positionMs = 0, playedPercentage = null, playCount = 0, lastPlayedMs = null)
}

/**
 * Image tags for building URLs (tags make URLs cache-safe). Episodes fall back to their
 * series' artwork via the parent fields.
 */
/** What a library can be filtered by, as the server lists it. */
@Serializable
data class LibraryFilters(
    val genres: List<String> = emptyList(),
    val years: List<Int> = emptyList(),
    val officialRatings: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
)

/** One copy of a title, as a choice of version. */
@Serializable
data class MediaVersion(val id: String, val name: String?, val number: Int = 1) {
    /** Its name, or "Version 2" when the server gives none. */
    val label: dev.raven.core.words.Words get() = name?.let { dev.raven.core.words.Words.plain(it) } ?: dev.raven.core.words.words("version_n", number)
}

/** A chapter mark: where it starts, its name and picture. */
@Serializable
data class Chapter(val startMs: Long, val name: String, val imageTag: String? = null)

@Serializable
data class RemoteTrailer(val url: String, val name: String? = null)

@Serializable
data class ItemImages(
    val primary: String? = null,
    val thumb: String? = null,
    val logo: String? = null,
    val backdrops: List<String> = emptyList(),
    val parentBackdropItemId: String? = null,
    val parentBackdrops: List<String> = emptyList(),
    val parentLogoItemId: String? = null,
    val parentLogo: String? = null,
    val seriesPrimary: String? = null,
    /** ClearArt (Jellyfin's "Art"): the title's characters or subject cut out on a clear ground; a season's or episode's comes from its show. */
    val art: String? = null,
    val parentArtItemId: String? = null,
    val parentArt: String? = null,
    /** A track's album cover, when the track has no art of its own. */
    val albumPrimary: String? = null,
)

@Serializable
data class Person(
    val id: String,
    val name: String,
    val role: String? = null,
    val imageTag: String? = null,
    /** Jellyfin's kind of credit: "Actor", "GuestStar", "Director", "Writer"… (null where the server didn't say). */
    val type: String? = null,
)

enum class ImageKind { PRIMARY, THUMB, BACKDROP, LOGO }

/**
 * An episode pictured by its show: the show's poster (and on wide cards the show's artwork) when the
 * show has a poster; else the episode as it is, with its own picture. Anything else unchanged.
 */
fun MediaItem.showPictured(): MediaItem =
    if (kind == ItemKind.EPISODE && seriesId != null && images.seriesPrimary != null) copy(images = images.copy(primary = null, thumb = null)) else this

/**
 * A spoiler where pictures can't be blurred (Android before 12): the show's picture, else none at all,
 * never the episode's own.
 */
fun MediaItem.unblurredSpoiler(): MediaItem =
    if (kind == ItemKind.EPISODE && seriesId != null && images.seriesPrimary != null) showPictured()
    else copy(images = images.copy(primary = null, thumb = null, backdrops = emptyList()))

/** The theme song a details page plays: the same [key] is the same song (a show's, on its seasons and episodes), at [url] (with the Authorization header), from [playFromMs] each time round (after a service's logo it starts with). */
data class ThemeSong(val key: String, val url: String, val playFromMs: Long = 0)

/** A title's theme songs; [ownerId] is the item they belong to when that's not the title itself (its series). */
data class ThemeMusicInfo(val songs: List<MediaItem>, val ownerId: String?) {
    fun inheritedFrom(itemId: String) = ownerId?.takeIf { it != itemId }
}

/** A show's airing as the server has it: "Continuing"/"Ended", the days ("Sunday") and the time ("21:00"). */
@Serializable
data class Airing(val status: String? = null, val days: List<String> = emptyList(), val time: String? = null) {
    val continuing get() = status.equals("Continuing", ignoreCase = true)
    val ended get() = status.equals("Ended", ignoreCase = true)

    /** [time] as a time of day, however the server's metadata wrote it ("21:00", "9:00 PM", "9pm"); null when it isn't one. */
    val clock: dev.raven.core.words.Clock? get() {
        val (h, m, half) = TIME.matchEntire(time?.trim().orEmpty())?.destructured ?: return null
        val hour = h.toInt()
        val minute = m.ifEmpty { "0" }.toInt()
        if (minute > 59 || (m.isEmpty() && half.isEmpty())) return null
        return when {
            half.isEmpty() -> hour.takeIf { it < 24 }
            hour !in 1..12 -> null
            else -> hour % 12 + if (half.startsWith("p", ignoreCase = true)) 12 else 0
        }?.let { dev.raven.core.words.Clock(it, minute) }
    }

    private companion object {
        val TIME = Regex("""(\d{1,2})(?::(\d{2})(?::\d{2})?)?\s*([ap]\.?m\.?)?""", RegexOption.IGNORE_CASE)
    }
}

/** What a video file holds, for a details page's technical line (the version that plays by default). */
@Serializable
data class MediaFacts(
    val container: String? = null,
    val sizeBytes: Long? = null,
    val bitrate: Int? = null,
    val video: VideoFacts? = null,
    val audio: List<AudioFacts> = emptyList(),
    /** Each subtitle track's language or name, in the file's order. */
    val subtitles: List<String> = emptyList(),
)

@Serializable
data class VideoFacts(
    val codec: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    /** Jellyfin's VideoRangeType: SDR, HDR10, HDR10Plus, HLG, DOVI, DOVIWithHDR10… */
    val range: String? = null,
    val dvProfile: Int? = null,
    val bitDepth: Int? = null,
    val fps: Float? = null,
    val interlaced: Boolean = false,
)

@Serializable
data class AudioFacts(
    val codec: String? = null,
    val profile: String? = null,
    val title: String? = null,
    val channels: Int? = null,
    val language: String? = null,
    val isDefault: Boolean = false,
)

/** A broadcast schedule's word on a playlist's card: [line] ("Due tonight", "Next: Tue 12 Oct"); [waiting]: nothing is due until then. */
@kotlinx.serialization.Serializable
data class ScheduleNote(val line: dev.raven.core.words.Words, val waiting: Boolean = false)

/**
 * A playlist's break, on its card: when it ends ([endsAtMs]; null: it starts once [waitingFor] finish what's before it)
 * and what comes after it ([next]). What it says is worked out as it's shown (core `PlaylistBreaks.line`), so a kept card counts down too.
 */
@kotlinx.serialization.Serializable
data class BreakNote(val endsAtMs: Long?, val waitingFor: List<String> = emptyList(), val next: dev.raven.core.words.Words) {
    /** Whether it's still on at [nowMs]. */
    fun lasts(nowMs: Long): Boolean = endsAtMs == null || nowMs < endsAtMs
}
