package dev.raven.core.jellyfin

import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

// Jellyfin's JSON uses PascalCase names ("SeriesId"); these DTOs use Kotlin camelCase and the
// [JellyfinJson] naming strategy maps between them. Only the fields Raven uses are declared;
// unknown fields are ignored, so newer servers keep working.

internal object PascalCase : JsonNamingStrategy {
    override fun serialNameForJson(descriptor: SerialDescriptor, elementIndex: Int, serialName: String) =
        serialName.replaceFirstChar { it.uppercaseChar() }
}

internal val JellyfinJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
    namingStrategy = PascalCase
}

/**
 * The answer read into [T], away from the thread that asked: that is the one the app draws on, and on
 * a TV stick a long show's episodes held it up long enough to see (the player's first picture waited for it).
 */
internal suspend inline fun <reified T> HttpResponse.unpacked(): T =
    withContext(Dispatchers.Default) { JellyfinJson.decodeFromString<T>(bodyAsText()) }

@Serializable
internal data class QueryResultDto<T>(val items: List<T> = emptyList(), val totalRecordCount: Int = 0)

@Serializable
internal data class UserDataDto(
    val played: Boolean = false,
    val playedPercentage: Double? = null,
    val playbackPositionTicks: Long = 0,
    val isFavorite: Boolean = false,
    val unplayedItemCount: Int? = null,
    val lastPlayedDate: String? = null,
    val playCount: Int? = null,
)

@Serializable
internal data class PersonDto(val id: String, val name: String? = null, val role: String? = null, val primaryImageTag: String? = null, val type: String? = null)

/** The Companion's word on a title's theme song: `kept`, `pending`, `original` or `none`. */
@Serializable
internal data class ThemeDto(val ownerId: String = "", val state: String = "", val playFromMs: Long = 0)

@Serializable
internal data class ThemeMediaDto(val items: List<ItemDto> = emptyList(), val ownerId: String? = null)

@Serializable
internal data class ItemDto(
    val id: String,
    val name: String? = null,
    val sortName: String? = null,
    val dateCreated: String? = null,
    val etag: String? = null,
    val playlistItemId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val artists: List<String>? = null,
    val albumArtist: String? = null,
    val albumArtists: List<NameIdDto>? = null,
    val albumPrimaryImageTag: String? = null,
    val type: String? = null,
    val mediaType: String? = null,
    val originalLanguage: String? = null,
    /** The file's kind (books: "epub", "cbz", "pdf"…). */
    val normalizationGain: Double? = null,
    val container: String? = null,
    val overview: String? = null,
    val providerIds: Map<String, String?>? = null,
    val taglines: List<String>? = null,
    val productionYear: Int? = null,
    val endDate: String? = null,
    val officialRating: String? = null,
    /** An admin's own rating for it, over the official one (asked for in lists as `CustomRating`). */
    val customRating: String? = null,
    val communityRating: Float? = null,
    val criticRating: Float? = null,
    val runTimeTicks: Long? = null,
    val genres: List<String>? = null,
    val tags: List<String>? = null,
    val collectionType: String? = null,
    val parentId: String? = null,
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonId: String? = null,
    val parentIndexNumber: Int? = null,
    val indexNumber: Int? = null,
    val indexNumberEnd: Int? = null,
    /** How many items it holds (a season's episodes), when asked for (`ChildCount`). */
    val childCount: Int? = null,
    val airsBeforeSeasonNumber: Int? = null,
    val airsBeforeEpisodeNumber: Int? = null,
    val airsAfterSeasonNumber: Int? = null,
    val userData: UserDataDto? = null,
    val imageTags: Map<String, String>? = null,
    val backdropImageTags: List<String>? = null,
    val parentBackdropItemId: String? = null,
    val parentBackdropImageTags: List<String>? = null,
    val parentLogoItemId: String? = null,
    val parentLogoImageTag: String? = null,
    /** The show's ClearArt (Jellyfin's "Art": a picture cut out on a clear ground) for its seasons and episodes. */
    val parentArtItemId: String? = null,
    val parentArtImageTag: String? = null,
    val seriesPrimaryImageTag: String? = null,
    val people: List<PersonDto>? = null,
    val locationType: String? = null,
    val premiereDate: String? = null,
    val partCount: Int? = null,
    @kotlinx.serialization.SerialName("Video3DFormat") val video3DFormat: String? = null,
    val chapters: List<ChapterInfoDto>? = null,
    val remoteTrailers: List<MediaUrlDto>? = null,
    val localTrailerCount: Int? = null,
    val specialFeatureCount: Int? = null,
    val extraType: String? = null,
    val studios: List<NameIdDto>? = null,
    /** A show's "Continuing"/"Ended", the days it airs and the time. */
    val status: String? = null,
    val airDays: List<String>? = null,
    val airTime: String? = null,
    val mediaSources: List<MediaSourceDto>? = null,
    val width: Int? = null,
    val height: Int? = null,
    val mediaStreams: List<MediaStreamDto>? = null,
    /** Media source id -> thumbnail width -> sheet layout. */
    val trickplay: Map<String, Map<String, TrickplayInfoDto>>? = null,
)

@Serializable
internal data class MediaStreamDto(
    val index: Int = 0,
    val type: String? = null,
    val codec: String? = null,
    val profile: String? = null,
    val language: String? = null,
    val displayTitle: String? = null,
    /** The track's own title in the file (the server's DisplayTitle is built from it and the flags). */
    val title: String? = null,
    /** An external track's file on the server. */
    val path: String? = null,
    val isDefault: Boolean = false,
    val isForced: Boolean = false,
    val isExternal: Boolean = false,
    val deliveryMethod: String? = null,
    val deliveryUrl: String? = null,
    val channels: Int? = null,
    val sampleRate: Int? = null,
    val channelLayout: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val bitDepth: Int? = null,
    val videoRangeType: String? = null,
    /** Dolby Vision profile (5, 7, 8...), when the stream carries Dolby Vision. */
    val dvProfile: Int? = null,
    val isInterlaced: Boolean = false,
    val realFrameRate: Float? = null,
    val averageFrameRate: Float? = null,
    val level: Double? = null,
    val refFrames: Int? = null,
    /** The track's own bits per second; absent when the server doesn't know it. */
    val bitRate: Int? = null,
)

@Serializable
internal data class MediaAttachmentDto(val index: Int = 0, val fileName: String? = null, val mimeType: String? = null)

@Serializable
internal data class MediaSourceDto(
    val id: String? = null,
    val name: String? = null,
    val container: String? = null,
    val bitrate: Int? = null,
    val size: Long? = null,
    val eTag: String? = null,
    val mediaStreams: List<MediaStreamDto>? = null,
    val mediaAttachments: List<MediaAttachmentDto>? = null,
    val supportsDirectPlay: Boolean = false,
    val supportsDirectStream: Boolean = false,
    val transcodingUrl: String? = null,
    val transcodingSubProtocol: String? = null,
    val defaultAudioStreamIndex: Int? = null,
    val defaultSubtitleStreamIndex: Int? = null,
)

@Serializable
internal data class PlaybackInfoResponseDto(
    val mediaSources: List<MediaSourceDto> = emptyList(),
    val playSessionId: String? = null,
    val errorCode: String? = null,
)

@Serializable
internal data class PlaybackInfoRequestDto(
    val deviceProfile: DeviceProfileDto,
    val maxStreamingBitrate: Int,
    val startTimeTicks: Long,
    val audioStreamIndex: Int? = null,
    val subtitleStreamIndex: Int? = null,
    val mediaSourceId: String? = null,
    val enableDirectPlay: Boolean,
    val enableDirectStream: Boolean,
    val enableTranscoding: Boolean,
    val allowVideoStreamCopy: Boolean,
    val allowAudioStreamCopy: Boolean,
    val autoOpenLiveStream: Boolean,
)

@Serializable
internal data class UserDto(val id: String, val name: String? = null, val hasPassword: Boolean = true, val primaryImageTag: String? = null)

@Serializable
internal data class AuthenticationResultDto(val user: UserDto? = null, val accessToken: String? = null)

@Serializable
internal data class AuthenticateByNameDto(val username: String, val pw: String)

@Serializable
internal data class QuickConnectResultDto(val secret: String = "", val code: String = "", val authenticated: Boolean = false)

@Serializable
internal data class QuickConnectDto(val secret: String)

@Serializable
internal data class PublicSystemInfoDto(val serverName: String? = null, val version: String? = null, val id: String? = null)

@Serializable
internal data class ServerDiscoveryDto(val address: String? = null, val id: String? = null, val name: String? = null)

@Serializable
internal data class PlaybackStartDto(
    val itemId: String,
    val playSessionId: String?,
    val mediaSourceId: String?,
    val positionTicks: Long,
    val canSeek: Boolean = true,
    val isPaused: Boolean = false,
    val isMuted: Boolean = false,
    val playMethod: String,
    val repeatMode: String = "RepeatNone",
    val playbackOrder: String = "Default",
    /** What's playing, so the dashboard shows it and (with Remember selections on) the server keeps it for the title. -1: no subtitles. */
    val audioStreamIndex: Int? = null,
    val subtitleStreamIndex: Int? = null,
)

@Serializable
internal data class PlaybackStopDto(
    val itemId: String,
    val playSessionId: String?,
    val mediaSourceId: String?,
    val positionTicks: Long,
    val failed: Boolean = false,
)

@Serializable
internal data class UpdateUserDataDto(val playbackPositionTicks: Long, val played: Boolean, val lastPlayedDate: String? = null)

@Serializable
internal data class TrickplayInfoDto(
    val width: Int = 0,
    val height: Int = 0,
    val tileWidth: Int = 0,
    val tileHeight: Int = 0,
    val thumbnailCount: Int = 0,
    val interval: Int = 0,
)

@Serializable
internal data class MediaSegmentDto(val type: String = "Unknown", val startTicks: Long = 0, val endTicks: Long = 0)

@Serializable
internal data class RemoteSubtitleDto(
    val id: String,
    val name: String? = null,
    val threeLetterISOLanguageName: String? = null,
    val providerName: String? = null,
    val format: String? = null,
    val downloadCount: Int? = null,
    val communityRating: Float? = null,
    val isHashMatch: Boolean? = null,
    val forced: Boolean? = null,
    val hearingImpaired: Boolean? = null,
    val machineTranslated: Boolean? = null,
    val aiTranslated: Boolean? = null,
)

@Serializable
internal data class LyricsDto(val metadata: LyricMetadataDto? = null, val lyrics: List<LyricLineDto> = emptyList())

@Serializable
internal data class LyricMetadataDto(val isSynced: Boolean? = null)

@Serializable
internal data class LyricLineDto(val text: String? = null, val start: Long? = null)

/** A command with arguments for another device (Sessions/{id}/Command). */
@Serializable
internal data class GeneralCommandDto(val name: String, val arguments: Map<String, String> = emptyMap())

@Serializable
internal data class CapabilitiesDto(
    val playableMediaTypes: List<String>,
    val supportedCommands: List<String>,
    val supportsMediaControl: Boolean,
    val supportsPersistentIdentifier: Boolean = true,
)

// ---- SyncPlay ----

@Serializable
internal data class NewGroupRequestDto(val groupName: String)

@Serializable
internal data class JoinGroupRequestDto(val groupId: String)

@Serializable
internal data class PlayRequestDto(val playingQueue: List<String>, val playingItemPosition: Int, val startPositionTicks: Long)

@Serializable
internal data class SeekRequestDto(val positionTicks: Long)

/** Body of both /SyncPlay/Ready and /SyncPlay/Buffering. */
@Serializable
internal data class ReadyRequestDto(
    @kotlinx.serialization.SerialName("When") val whenTime: String,
    val positionTicks: Long,
    val isPlaying: Boolean,
    val playlistItemId: String,
)

@Serializable
internal data class NextItemRequestDto(val playlistItemId: String)

@Serializable
internal data class PingRequestDto(val ping: Long)

@Serializable
internal data class UtcTimeResponseDto(val requestReceptionTime: String, val responseTransmissionTime: String)

@Serializable
internal data class CreatePlaylistDto(val name: String, val ids: List<String>, val userId: String?, val mediaType: String?)

@Serializable
internal data class UpdatePlaylistDto(val name: String)

@Serializable
internal data class CreationResultDto(val id: String)

@Serializable
internal data class NameIdDto(val name: String? = null, val id: String)

@Serializable
internal data class ClientLogDocumentResponseDto(val fileName: String? = null)

/** One match from `Search/Hints`: the cheap as-you-type lookup. */
@Serializable
internal data class SearchHintDto(
    val id: String? = null,
    val itemId: String? = null,
    val name: String? = null,
    val type: String? = null,
    val productionYear: Int? = null,
    val indexNumber: Int? = null,
    val parentIndexNumber: Int? = null,
    val series: String? = null,
    val primaryImageTag: String? = null,
    val thumbImageTag: String? = null,
    val backdropImageTag: String? = null,
    val backdropImageItemId: String? = null,
)

/** `GET /Raven/Search/Close` (the Companion). */
@Serializable
internal data class CloseMatchesDto(val titles: List<String> = emptyList(), val people: List<ClosePersonDto> = emptyList())

@Serializable
internal data class ClosePersonDto(val id: String, val name: String, val imageTag: String? = null)

@Serializable
internal data class SearchHintResultDto(val searchHints: List<SearchHintDto> = emptyList(), val totalRecordCount: Int = 0)

@Serializable
internal data class ChapterInfoDto(val startPositionTicks: Long = 0, val name: String? = null, val imageTag: String? = null)

@Serializable
internal data class MediaUrlDto(val url: String? = null, val name: String? = null)

/** Choices a library offers for filtering (`Items/Filters`). */
@Serializable
internal data class QueryFiltersLegacyDto(
    val genres: List<String>? = null,
    val tags: List<String>? = null,
    val officialRatings: List<String>? = null,
    val years: List<Int>? = null,
)

/** The Companion plugin's time for one tagged request. */
@Serializable
internal data class QueryTimeDto(val tag: String, val ms: Long)

/** A playback watched for groups (POST /Raven/Partners/GroupPlay). */
@Serializable
internal data class GoesOnDto(val itemId: String)

@Serializable
internal data class GroupPlayDto(val itemId: String, val groupIds: List<String>, val before: OwnStateDto, val record: Boolean = false, val present: List<String> = emptyList())

@Serializable
internal data class OwnStateDto(val played: Boolean, val positionMs: Long, val playCount: Int, val lastPlayedMs: Long? = null) {
    fun toState() = dev.raven.core.model.UserState(played = played, positionMs = positionMs, playCount = playCount, lastPlayedMs = lastPlayedMs)
}

/** A playback that's a sitting of a playlist (POST /Raven/Playlists/Sitting). */
@Serializable
internal data class PlaylistSittingDto(val itemId: String, val playlistId: String?, val before: OwnStateDto?, val broadcast: Boolean = false, val rewatch: Boolean = false, val list: String? = null)

/** A playback on a channel (POST /Raven/Channels/Sitting). */
@Serializable
internal data class ChannelSittingDto(val itemId: String, val channelId: String, val before: OwnStateDto)

/** A playlist kept in a watch order (GET /Raven/WatchOrders/Guides, or the Watch Order Playlists plugin's /WatchOrder/Guides). */
@Serializable
internal data class PlaylistGuideDto(val playlistId: String, val recommended: Boolean = false, val breaks: List<PlaylistBreakDto> = emptyList(), val missing: Int = 0) {
    fun toGuide() = dev.raven.core.playlists.PlaylistGuide(normalizeId(playlistId), recommended, breaks.map { it.toBreak() }, missing)
}

@Serializable
internal data class PlaylistBreakDto(val afterId: String, val amount: Int = 0, val unit: String = "Day") {
    /** Its id, for a person's own record: always the same for the same place, and never the title's own (its id backwards). */
    fun toBreak() = dev.raven.core.playlists.PlaylistBreak(
        normalizeId(afterId.replace("-", "").reversed()), normalizeId(afterId), amount,
        dev.raven.core.playlists.BreakUnit.entries.firstOrNull { it.name.equals(unit, ignoreCase = true) } ?: dev.raven.core.playlists.BreakUnit.DAY,
    )
}

/** What a user may do with a playlist (GET /Playlists/{id}/Users/{userId}). */
@Serializable
internal data class PlaylistUserDto(val canEdit: Boolean = false)

/** A playlist's own record as the Companion keeps it (GET/PUT /Raven/Playlists/Records). */
@Serializable
internal data class PlaylistRecordDto(
    val playlistId: String = "",
    val watched: List<String> = emptyList(),
    val resume: Map<String, Long> = emptyMap(),
    val lastId: String? = null,
    val lastAtMs: Long = 0,
    val startYear: Int? = null,
    val broadcast: Boolean = false,
    val rewatch: Boolean = false,
    val list: String? = null,
) {
    fun toRecord(id: String = normalizeId(playlistId).let { if (list != null) dev.raven.core.playlists.PlaylistRuns.fromListKey(it, list) else if (rewatch) dev.raven.core.playlists.PlaylistRuns.rewatch(it) else if (broadcast) dev.raven.core.playlists.PlaylistRuns.broadcast(it) else it }) = dev.raven.core.playlists.PlaylistRecord(
        playlistId = normalizeId(id),
        watched = watched.map(::normalizeId).toSet(),
        resume = resume.mapKeys { normalizeId(it.key) },
        lastId = lastId?.let(::normalizeId),
        lastAtMs = lastAtMs,
        startYear = startYear,
    )
}

/** A playlist's or show's broadcast schedule (GET /Raven/Playlists/{id}/Broadcast); days since 1 January 1970. */
@Serializable
internal data class BroadcastDto(val suits: Boolean = false, val parts: List<BroadcastPartDto> = emptyList())

@Serializable
internal data class BroadcastPartDto(val id: String, val day: Long, val aired: Long? = null)

/** The Companion plugin's change counters (GET /Raven/Changes). */
@Serializable
internal data class ChangesDto(
    val epoch: String = "",
    val library: Long = 0,
    val views: Long = 0,
    val playlists: Long = 0,
    val watch: Long = 0,
    val because: Long = 0,
)

/** The Companion plugin's Home in one answer. */
@Serializable
internal data class HomeBundleDto(
    val resume: List<ItemDto>? = null,
    val nextUp: List<ItemDto>? = null,
    val latest: List<LatestBundleDto> = emptyList(),
    val reading: List<ItemDto>? = null,
    val readingDone: List<ItemDto>? = null,
    val listening: List<ItemDto>? = null,
)

@Serializable
internal data class LatestBundleDto(val libraryId: String, val items: List<ItemDto> = emptyList())

/** The Companion plugin's facts for "Because you watched" (GET /Raven/Because/Facts). */
@Serializable
internal data class BecauseFactsDto(val recent: List<BecauseRecentDto> = emptyList(), val similar: List<BecauseSimilarDto> = emptyList())

@Serializable
internal data class BecauseRecentDto(val id: String, val kind: String? = null, val name: String? = null, val seriesId: String? = null, val seriesName: String? = null)

@Serializable
internal data class BecauseSimilarDto(val titleId: String, val itemIds: List<String> = emptyList())

/** A title's formats from the Companion plugin's index. */
@Serializable
internal data class TitleFormatsDto(val id: String, val video: List<VideoFormatDto> = emptyList(), val audio: List<String> = emptyList())

@Serializable
internal data class VideoFormatDto(val codec: String? = null, val bitDepth: Int? = null, val rangeType: String? = null, val dvProfile: Int? = null)

/** A file with one sound format (Companion `/Raven/Formats/Sound`). */
@Serializable
internal data class SoundFileDto(
    val codec: String = "",
    val itemId: String = "",
    val profile: String? = null,
    val channels: Int? = null,
    val runTimeMs: Long = 0,
    val watched: Boolean = false,
)

/** The hardest file of one format (Companion `/Raven/Formats/Heaviest`). */
@Serializable
internal data class HeaviestFileDto(
    val codec: String = "",
    val itemId: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val frameRate: Double? = null,
    val bitRate: Int? = null,
    val bitDepth: Int? = null,
    val interlaced: Boolean = false,
    val runTimeMs: Long = 0,
    val files: Int = 1,
)

/** One kind of request across the household (Companion, admins). */
@Serializable
internal data class HouseholdQueryDto(val shape: String, val count: Int, val people: Int, val totalMs: Long, val medianMs: Long, val slowMs: Long, val maxMs: Long)

@Serializable
internal data class QueryTrendDto(val shape: String, val days: List<QueryTrendDayDto> = emptyList())

@Serializable
internal data class QueryTrendDayDto(val day: String, val count: Long = 0, val medianMs: Long = 0, val slowMs: Long = 0)

@Serializable
internal data class SegmentFeedbackDto(val itemId: String, val part: String)

@Serializable
internal data class SittingDto(val itemId: String, val kind: String = "", val name: String = "", val seriesName: String? = null, val startedAt: Long = 0, val endedAt: Long = 0, val watchedMs: Long = 0)

@Serializable
internal data class ProblemPostDto(val itemId: String, val deviceId: String, val deviceName: String, val kind: String, val reason: String? = null)

@Serializable
internal data class ProblemTitleDto(val itemId: String, val name: String = "", val devices: Int = 0, val failed: Int = 0, val converted: Int = 0, val reasons: List<String> = emptyList(), val deviceNames: List<String> = emptyList(), val lastAt: Long = 0)

@Serializable
internal data class MomentDto(val id: String, val userId: String, val userName: String = "", val itemId: String, val positionMs: Long = 0, val note: String? = null, val groupId: String? = null, val at: Long = 0)

@Serializable
internal data class NoteDto(
    val id: String, val userId: String, val userName: String = "", val itemId: String, val positionMs: Long = 0,
    val kind: String = "Text", val text: String = "", val groupIds: List<String> = emptyList(), val at: Long = 0, val moment: Boolean = false,
    val brought: Boolean = false, val chatId: String? = null,
    val reactions: List<NoteReactionDto> = emptyList(), val replyTo: String? = null,
)

@Serializable
internal data class NoteReactionDto(val userId: String, val userName: String = "", val emoji: String = "", val at: Long = 0)

@Serializable
internal data class ReactionPostDto(val itemId: String, val emoji: String, val on: Boolean)

@Serializable
internal data class NoteGroupDto(val id: String, val title: String = "")

@Serializable
internal data class NotesPageDto(val groups: List<NoteGroupDto> = emptyList(), val notes: List<NoteDto> = emptyList())

@Serializable
internal data class NotePostDto(
    val itemId: String, val positionMs: Long, val text: String, val kind: String = "Text", val sessionId: String? = null, val groupIds: List<String>? = null,
    /** Into the caller's own Individual thread (`solothreads`); null leaves it out for older servers. */
    val solo: Boolean? = null,
    /** Written between parts on a watch group's page (`groupconversation`): [itemId] is the group's title. */
    val between: Boolean? = null,
    /** The message it answers (`notereplies`), and where that one is kept. */
    val replyTo: String? = null,
    val replyItemId: String? = null,
)

@Serializable
internal data class ConversationPageDto(
    val threadId: String? = null, val started: Long = 0, val canStart: Boolean = false,
    val threads: List<ThreadViewDto> = emptyList(), val notes: List<NoteDto> = emptyList(), val readUpTo: Long = 0,
)

@Serializable
internal data class ConversationReadPostDto(val titleId: String, val upTo: Long)

@Serializable
internal data class ThreadViewDto(
    val id: String, val started: Long = 0, val count: Int = 0, val current: Boolean = false, val favourite: Boolean = false,
    val owner: String? = null, val sharedBy: String? = null, val sharedAt: Long? = null, val sharedWith: List<ThreadShareDto>? = null,
)

@Serializable
internal data class ThreadShareDto(val groupId: String? = null, val userId: String? = null, val name: String = "", val at: Long = 0, val typed: Boolean = false)

@Serializable
internal data class SharePersonDto(val id: String, val name: String = "")

@Serializable
internal data class ShareChoicesDto(val groups: List<NoteGroupDto> = emptyList(), val people: List<SharePersonDto> = emptyList())

@Serializable
internal data class SharePostDto(val groupIds: List<String>? = null, val userIds: List<String>? = null, val userNames: List<String>? = null, val all: Boolean = false)

@Serializable
internal data class ThreadGroupDto(val groupId: String, val title: String = "", val titleId: String, val canStart: Boolean = false, val threads: List<ThreadViewDto> = emptyList())

@Serializable
internal data class ThreadsPageDto(
    val groups: List<NoteGroupDto> = emptyList(), val threads: List<ThreadGroupDto> = emptyList(), val notes: List<NoteDto> = emptyList(),
    /** The caller's own Individual threads (newest first, the first current), then those shared with them (`solothreads`). */
    val individual: List<ThreadViewDto> = emptyList(),
    val quick: TitleRepliesDto? = null,
)

/** A title's own quick replies (the Companion's `TitleRepliesView`). */
@Serializable
internal data class TitleRepliesDto(val names: List<String> = emptyList(), val emojis: List<String> = emptyList(), val kinds: List<String> = emptyList())

@Serializable
internal data class ThreadPostDto(val itemId: String, val groupId: String)

@Serializable
internal data class FavouritePostDto(val itemId: String, val favourite: Boolean)


@Serializable
internal data class AlongPostDto(val itemId: String, val chatId: String?)

@Serializable
internal data class SessionChatDto(val chatId: String? = null, val along: String? = null, val by: String? = null, val notes: List<NoteDto> = emptyList())

@Serializable internal data class TimedPressDto(val at: Long = 0, val watched: Boolean = true, val ms: Double = 0.0)
@Serializable internal data class ListenerTimeDto(val name: String = "", val ms: Double = 0.0)
@Serializable internal data class TimedSaveDto(val at: Long = 0, val title: String = "", val reason: String = "", val listenersMs: Double = 0.0, val listeners: List<ListenerTimeDto> = emptyList())
@Serializable internal data class ListenerSummaryDto(val name: String = "", val saves: Int = 0, val medianMs: Double = 0.0, val maxMs: Double = 0.0)

/** The Companion's copies of the user's own marks (/Raven/Marks). */
@Serializable internal data class MarksDto(val copies: List<MarksCopyDto> = emptyList(), val job: MarksJobDto? = null, val left: List<MarksLeftDto> = emptyList()) {
    fun toModel() = dev.raven.core.diagnostics.MarksCopies(
        copies.map { dev.raven.core.diagnostics.MarksCopy(it.id, it.at, it.beforeRestore, it.watched, it.resuming, it.favorites) },
        job?.toModel(),
        left.map { dev.raven.core.diagnostics.MarksLeft(normalizeId(it.account), it.name, it.newestAt) },
    )
}
@Serializable internal data class MarksCopyDto(val id: String, val at: Long = 0, val beforeRestore: Boolean = false, val watched: Int = 0, val resuming: Int = 0, val favorites: Int = 0)
@Serializable internal data class MarksLeftDto(val account: String, val name: String = "", val newestAt: Long = 0)
@Serializable internal data class MarksChangesDto(
    val watched: Int = 0, val unwatched: Int = 0, val resume: Int = 0, val favorites: Int = 0, val other: Int = 0, val played: Int = 0, val missing: Int = 0,
)
@Serializable internal data class MarksJobDto(val id: String, val stage: String = "", val total: Int = 0, val done: Int = 0, val changes: MarksChangesDto? = null, val failed: Int = 0) {
    fun toModel() = dev.raven.core.diagnostics.MarksJob(
        id, dev.raven.core.diagnostics.MarksJob.Stage.entries.firstOrNull { it.name.equals(stage, ignoreCase = true) } ?: dev.raven.core.diagnostics.MarksJob.Stage.FAILED, total, done,
        changes?.let { dev.raven.core.diagnostics.MarksChanges(it.watched, it.unwatched, it.resume, it.favorites, it.other, it.played, it.missing) }, failed,
    )
}

/** The Companion's watch-change timing (GET/POST /Raven/WatchTiming). */
@Serializable internal data class WatchLogLineDto(val entry: WatchLogEntryDto, val title: String? = null, val groups: List<String?>? = null, val playlist: String? = null) {
    fun toEntry() = dev.raven.core.diagnostics.WatchLogEntry(
        entry.at, entry.kind, normalizeId(entry.itemId), title, entry.device, entry.app, groups.orEmpty(), playlist,
        entry.positionMs, entry.completed, entry.reason, entry.before?.toState(), entry.after?.toState(), entry.flag,
    )
}

@Serializable internal data class WatchLogEntryDto(
    val at: Long, val kind: String, val itemId: String, val device: String? = null, val app: String? = null,
    val positionMs: Long? = null, val completed: Boolean? = null, val reason: String? = null,
    val before: OwnStateDto? = null, val after: OwnStateDto? = null, val flag: String? = null,
)

@Serializable internal data class WatchTimingDto(
    val supported: Boolean = false,
    val running: Boolean = false,
    val endsAt: Long = 0,
    val presses: List<TimedPressDto> = emptyList(),
    val saves: List<TimedSaveDto> = emptyList(),
    val listeners: List<ListenerSummaryDto> = emptyList(),
) {
    fun toReport() = dev.raven.core.diagnostics.WatchTimingReport(
        supported, running, endsAt,
        presses.map { dev.raven.core.diagnostics.TimedPress(it.at, it.watched, it.ms) },
        saves.map { s -> dev.raven.core.diagnostics.TimedSave(s.at, s.title, s.reason, s.listenersMs, s.listeners.map { dev.raven.core.diagnostics.ListenerTime(it.name, it.ms) }) },
        listeners.map { dev.raven.core.diagnostics.ListenerSummary(it.name, it.saves, it.medianMs, it.maxMs) },
    )
}

/** Watched or Unwatched pressed (POST /Raven/Watched). */
@Serializable internal data class WatchedPostDto(val itemIds: List<String>, val played: Boolean)

/** Titles not marked (the rest are kept, to be saved a moment later). */
@Serializable internal data class WatchedAnswerDto(val notFound: List<String> = emptyList())
