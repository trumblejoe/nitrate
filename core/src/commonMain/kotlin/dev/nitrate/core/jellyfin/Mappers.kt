package dev.nitrate.core.jellyfin

import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.ItemImages
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.RemoteTrailer
import dev.nitrate.core.model.Chapter
import dev.nitrate.core.model.MediaVersion
import dev.nitrate.core.model.MediaKind
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.Person
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.SubtitleDelivery
import dev.nitrate.core.model.UserState
import dev.nitrate.core.pages.QualityBadges

/** Server times are 100 ns ticks; Nitrate's are milliseconds. */
internal fun Long.ticksToMs() = this / 10_000
internal fun Long.msToTicks() = this * 10_000

/**
 * Jellyfin's JSON writes ids without dashes; Nitrate keeps the dashed form (as the Kotlin SDK
 * did) so ids stored in settings and row keys stay the same. The server accepts both.
 */
internal fun normalizeId(id: String): String {
    val hex = id.replace("-", "").lowercase()
    if (hex.length != 32 || hex.any { it !in '0'..'9' && it !in 'a'..'f' }) return id
    return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
}

internal fun ItemDto.toMediaItem(): MediaItem {
    val kind = itemKind(type)
    return MediaItem(
        id = normalizeId(id),
        name = name.orEmpty(),
        sortName = sortName,
        dateAddedMs = dateCreated?.let(::parseDateMs),
        version = etag,
        playlistEntryId = playlistItemId,
        album = album,
        albumId = albumId?.let(::normalizeId),
        artists = artists.orEmpty(),
        albumArtist = albumArtist ?: albumArtists?.firstOrNull()?.name,
        albumArtistId = albumArtists?.firstOrNull()?.id?.let(::normalizeId),
        kind = kind,
        mediaKind = when (mediaType) {
            "Video" -> MediaKind.VIDEO
            "Audio" -> MediaKind.AUDIO
            else -> null
        },
        overview = overview,
        // A name Jellyfin has no code for ("American Sign Language") is no language here: an episode's show is asked instead.
        originalLanguage = originalLanguage?.takeIf { it.trim().substringBefore('-').length in 2..3 },
        tagline = taglines?.firstOrNull(),
        productionYear = productionYear,
        endYear = endDate?.take(4)?.toIntOrNull(),
        officialRating = officialRating,
        customRating = customRating?.takeIf { it.isNotBlank() },
        communityRating = communityRating,
        criticRating = criticRating,
        runtimeMs = runTimeTicks?.ticksToMs(),
        genres = genres.orEmpty(),
        tags = tags.orEmpty(),
        collection = collectionType?.let(::collectionKind),
        parentId = parentId?.let(::normalizeId),
        container = container?.lowercase(),
        normalizationGain = normalizationGain,
        seriesId = seriesId?.let(::normalizeId),
        seriesName = seriesName,
        seasonId = seasonId?.let(::normalizeId),
        // A season's own number is its index; an episode's is its parent's.
        seasonNumber = if (kind == ItemKind.SEASON) indexNumber else parentIndexNumber,
        indexNumber = indexNumber,
        childCount = childCount,
        indexNumberEnd = indexNumberEnd,
        airsBeforeSeason = airsBeforeSeasonNumber,
        airsBeforeEpisode = airsBeforeEpisodeNumber,
        airsAfterSeason = airsAfterSeasonNumber,
        user = userData.toUserState(),
        images = ItemImages(
            primary = imageTags?.get("Primary"),
            thumb = imageTags?.get("Thumb"),
            logo = imageTags?.get("Logo"),
            backdrops = backdropImageTags.orEmpty(),
            parentBackdropItemId = parentBackdropItemId?.let(::normalizeId),
            parentBackdrops = parentBackdropImageTags.orEmpty(),
            parentLogoItemId = parentLogoItemId?.let(::normalizeId),
            parentLogo = parentLogoImageTag,
            art = imageTags?.get("Art"),
            parentArtItemId = parentArtItemId?.let(::normalizeId),
            parentArt = parentArtImageTag,
            seriesPrimary = seriesPrimaryImageTag,
            albumPrimary = albumPrimaryImageTag,
        ),
        people = people.orEmpty().map { Person(normalizeId(it.id), it.name.orEmpty(), it.role, it.primaryImageTag, it.type) },
        badges = badges(),
        premiereDateMs = premiereDate?.let(::parseDateMs),
        versions = mediaSources.orEmpty().takeIf { it.size > 1 }?.mapIndexedNotNull { i, s -> s.id?.let { MediaVersion(it, s.name?.takeIf { n -> n.isNotBlank() }, i + 1) } }.orEmpty(),
        partCount = partCount?.takeIf { it > 1 },
        video3D = dev.nitrate.core.playback.Video3D.fromJellyfin(video3DFormat),
        chapters = chapters.orEmpty().map { Chapter(it.startPositionTicks.ticksToMs(), it.name.orEmpty(), it.imageTag) },
        remoteTrailers = remoteTrailers.orEmpty().mapNotNull { t -> t.url?.let { RemoteTrailer(it, t.name) } },
        localTrailerCount = localTrailerCount ?: 0,
        specialFeatureCount = specialFeatureCount ?: 0,
        extraType = extraType?.let(::extraLabel),
        isMissing = locationType == "Virtual",
        studios = studios.orEmpty().mapNotNull { it.name },
        airing = if (kind == ItemKind.SERIES && (status != null || !airDays.isNullOrEmpty() || airTime != null)) dev.nitrate.core.model.Airing(status, airDays.orEmpty(), airTime?.takeIf { it.isNotBlank() }) else null,
        facts = mediaFacts(),
    )
}

/** The default version's file as a details page describes it; null for a listing (no media sources asked for). */
internal fun ItemDto.mediaFacts(): dev.nitrate.core.model.MediaFacts? {
    val source = mediaSources?.firstOrNull() ?: return null
    val streams = source.mediaStreams.orEmpty()
    val v = streams.firstOrNull { it.type == "Video" }
    return dev.nitrate.core.model.MediaFacts(
        container = source.container?.substringBefore(',')?.lowercase(),
        sizeBytes = source.size,
        bitrate = source.bitrate,
        video = v?.let {
            dev.nitrate.core.model.VideoFacts(it.codec, it.width, it.height, it.videoRangeType, it.dvProfile, it.bitDepth, it.realFrameRate ?: it.averageFrameRate, it.isInterlaced)
        },
        audio = streams.filter { it.type == "Audio" }.map { dev.nitrate.core.model.AudioFacts(it.codec, it.profile, it.displayTitle, it.channels, it.language, it.isDefault) },
        subtitles = streams.filter { it.type == "Subtitle" }.map { s -> s.language?.takeIf { it.isNotBlank() } ?: s.displayTitle.orEmpty() }.filter { it.isNotBlank() },
    )
}

internal fun itemKind(type: String?): ItemKind = when (type) {
    "Movie" -> ItemKind.MOVIE
    "Series" -> ItemKind.SERIES
    "Season" -> ItemKind.SEASON
    "Episode" -> ItemKind.EPISODE
    "Video" -> ItemKind.VIDEO
    "MusicVideo" -> ItemKind.MUSIC_VIDEO
    "Audio" -> ItemKind.AUDIO
    "MusicAlbum" -> ItemKind.MUSIC_ALBUM
    "MusicArtist" -> ItemKind.MUSIC_ARTIST
    "TvChannel" -> ItemKind.TV_CHANNEL
    "Recording" -> ItemKind.VIDEO
    "Playlist" -> ItemKind.PLAYLIST
    "BoxSet" -> ItemKind.BOX_SET
    "Book" -> ItemKind.BOOK
    "AudioBook" -> ItemKind.AUDIOBOOK
    "CollectionFolder", "UserView", "PlaylistsFolder", "ManualPlaylistsFolder" -> ItemKind.LIBRARY
    "Folder" -> ItemKind.FOLDER
    "Person" -> ItemKind.PERSON
    else -> ItemKind.OTHER
}

internal fun collectionKind(type: String): CollectionKind = when (type.lowercase()) {
    "movies" -> CollectionKind.MOVIES
    "tvshows" -> CollectionKind.TV_SHOWS
    "music" -> CollectionKind.MUSIC
    "musicvideos" -> CollectionKind.MUSIC_VIDEOS
    "homevideos" -> CollectionKind.HOME_VIDEOS
    "boxsets" -> CollectionKind.BOX_SETS
    "playlists" -> CollectionKind.PLAYLISTS
    "books" -> CollectionKind.BOOKS
    "photos" -> CollectionKind.PHOTOS
    "livetv" -> CollectionKind.LIVE_TV
    else -> CollectionKind.MIXED
}

internal fun MediaStreamDto.toMediaStream() = MediaStream(
    index = index,
    kind = when (type) {
        "Video" -> StreamKind.VIDEO
        "Audio" -> StreamKind.AUDIO
        "Subtitle" -> StreamKind.SUBTITLE
        else -> StreamKind.OTHER
    },
    codec = codec,
    profile = profile,
    language = language,
    title = displayTitle,
    fileTitle = title?.takeIf { it.isNotBlank() },
    // Only the file's own name, and only for a file beside the video: it can tell apart two tracks that look the same.
    fileName = path?.takeIf { isExternal }?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() },
    isDefault = isDefault,
    isForced = isForced,
    isExternal = isExternal,
    delivery = when (deliveryMethod) {
        "Embed" -> SubtitleDelivery.EMBED
        "External" -> SubtitleDelivery.EXTERNAL
        "Hls" -> SubtitleDelivery.HLS
        "Encode" -> SubtitleDelivery.ENCODE
        else -> null
    },
    deliveryUrl = deliveryUrl,
    channels = channels,
    sampleRate = sampleRate,
    channelLayout = channelLayout,
    width = width,
    height = height,
    bitDepth = bitDepth,
    rangeType = videoRangeType,
    frameRate = (realFrameRate ?: averageFrameRate)?.takeIf { it > 0 },
    // Unknown levels come as 0 or less (VP9's -99).
    level = level?.toInt()?.takeIf { it > 0 },
    refFrames = refFrames?.takeIf { it > 0 },
    isInterlaced = isInterlaced,
    dvProfile = dvProfile,
    bitrate = bitRate,
)

internal fun MediaSourceDto.toMediaSource() = MediaSource(
    id = id, name = name, container = container, bitrate = bitrate, streams = mediaStreams.orEmpty().map { it.toMediaStream() }, size = size,
    // The server's picks from the user's language settings (no subtitle: off).
    defaultAudioIndex = defaultAudioStreamIndex, defaultSubtitleIndex = defaultSubtitleStreamIndex ?: -1, defaultsKnown = true,
    attachments = mediaAttachments.orEmpty().map { dev.nitrate.core.model.MediaAttachment(it.index, it.fileName, it.mimeType) },
)

internal fun PlayMethod.wire() = when (this) {
    PlayMethod.DIRECT_PLAY -> "DirectPlay"
    PlayMethod.DIRECT_STREAM -> "DirectStream"
    PlayMethod.TRANSCODE -> "Transcode"
}

/** Quality labels from the item's size and, when the response includes them, its streams. */
internal fun ItemDto.badges(): List<String> {
    val streams = mediaStreams ?: mediaSources?.firstOrNull()?.mediaStreams.orEmpty()
    val video = streams.firstOrNull { it.type == "Video" }
    val audio = streams.filter { it.type == "Audio" }.map { QualityBadges.AudioInfo(it.codec, it.profile, it.displayTitle, it.channels) }
    return QualityBadges.of(video?.width ?: width, video?.height ?: height, video?.videoRangeType, audio)
}

@OptIn(kotlin.time.ExperimentalTime::class)
internal fun parseDateMs(iso: String): Long? = runCatching { kotlin.time.Instant.parse(iso).toEpochMilliseconds() }.getOrNull()

/** "BehindTheScenes" → "Behind the scenes". */
internal fun extraLabel(type: String): String = when (type) {
    "ThemeSong", "ThemeVideo" -> "Theme"
    else -> type.replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase().replaceFirstChar { it.uppercase() }
}

/** The user's marks for a title, as Jellyfin gives them (on an item, or as the answer to marking it). */
internal fun UserDataDto?.toUserState() = UserState(
    played = this?.played == true,
    playedPercentage = this?.playedPercentage,
    positionMs = (this?.playbackPositionTicks ?: 0L).ticksToMs(),
    isFavorite = this?.isFavorite == true,
    unplayedCount = this?.unplayedItemCount,
    lastPlayedMs = this?.lastPlayedDate?.let { runCatching { kotlin.time.Instant.parse(it).toEpochMilliseconds() }.getOrNull() },
    playCount = this?.playCount ?: 0,
)

/**
 * The server's ratings and their ages. Jellyfin 10.10 and later give a `RatingScore` (its `score` is
 * the age; written in camelCase even in PascalCase answers), older ones only `Value`.
 */
internal fun parentalRatingsOf(body: String): List<dev.nitrate.core.family.ParentalRatingInfo> {
    val array = kotlinx.serialization.json.Json.parseToJsonElement(body) as? kotlinx.serialization.json.JsonArray ?: return emptyList()
    fun kotlinx.serialization.json.JsonObject.any(vararg keys: String) = keys.firstNotNullOfOrNull { this[it] }
    fun kotlinx.serialization.json.JsonElement?.int() = (this as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
    return array.mapNotNull { e ->
        val o = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
        val name = (o.any("Name", "name") as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val score = (o.any("RatingScore", "ratingScore") as? kotlinx.serialization.json.JsonObject)?.any("score", "Score").int()
        dev.nitrate.core.family.ParentalRatingInfo(name, score ?: o.any("Value", "value").int())
    }
}
