package dev.raven.core.jellyfin

import dev.raven.core.companion.ChatForbidden
import dev.raven.core.companion.ChatKind
import dev.raven.core.companion.ChatMessage
import dev.raven.core.companion.ChatPage
import dev.raven.core.companion.ChatRejected
import dev.raven.core.companion.CompanionInfo
import dev.raven.core.writing.NotScriptOwner
import dev.raven.core.writing.ScriptEdit
import dev.raven.core.writing.ScriptEditResult
import dev.raven.core.writing.ScriptEditsPage
import dev.raven.core.writing.ScriptPresence
import dev.raven.core.writing.ScriptTooFarBehind
import dev.raven.core.writing.ScriptUnavailable
import dev.raven.core.writing.SharedScriptDoc
import dev.raven.core.writing.SharedScriptInfo
import dev.raven.core.writing.TextOperation
import dev.raven.core.writing.UserRef
import dev.raven.core.writing.story.RecordChange
import dev.raven.core.writing.story.StoryRecord
import io.ktor.client.request.delete
import io.ktor.client.request.put
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
internal data class CompanionInfoDto(val version: String = "0", val features: List<String> = emptyList())

@Serializable
internal data class ChatMessageDto(
    val seq: Long,
    val userId: String,
    val userName: String = "",
    val kind: String = "Text",
    val text: String = "",
    val positionMs: Long? = null,
    val sentAt: String? = null,
    val noteId: String? = null,
    val itemId: String? = null,
)

@Serializable
internal data class ChatPageDto(val messages: List<ChatMessageDto> = emptyList(), val latest: Long = 0, val brought: Long = 0)

@Serializable
internal data class ChatPostDto(val text: String, val kind: String, val positionMs: Long?)

@Serializable
internal data class ComicPageDto(val name: String = "", val width: Int = 0, val height: Int = 0, val size: Long = 0)

@Serializable
internal data class ComicListingDto(val format: String = "", val pages: List<ComicPageDto> = emptyList(), val comicInfo: String? = null)

@Serializable
internal data class ComicInfoOutDto(val comicInfo: String = "")

@Serializable
internal data class ProblemDto(val detail: String? = null)

@Serializable
internal data class UserRefDto(val id: String, val name: String = "")

@Serializable
internal data class ScriptInfoDto(
    val id: String,
    val title: String = "",
    val owner: UserRefDto,
    val members: List<UserRefDto> = emptyList(),
    val version: Long = 0,
    val updatedAt: String? = null,
)

@Serializable
internal data class RecordOutDto(
    val id: String,
    val type: String,
    val fields: Map<String, String> = emptyMap(),
    val deleted: Boolean = false,
    val createdBy: String? = null,
    val createdByName: String? = null,
    val createdAt: String? = null,
    val updatedBy: String? = null,
    val updatedByName: String? = null,
    val updatedAt: String? = null,
)

@Serializable
internal data class RecordChangeDto(val id: String, val type: String, val set: Map<String, String?>? = null, val delete: Boolean = false)

@Serializable
internal data class ScriptDocDto(val info: ScriptInfoDto? = null, val text: String = "", val version: Long = 0, val records: List<RecordOutDto> = emptyList())

@Serializable
internal data class ScriptCreateDto(val text: String, val members: List<String>, val records: List<RecordChangeDto>)

@Serializable
internal data class RecordsPostDto(val editId: String, val baseVersion: Long, val records: List<RecordChangeDto>)

@Serializable
internal data class ScriptMembersDto(val members: List<String>)

@Serializable
internal data class EditPostDto(val editId: String, val baseVersion: Long, val ops: kotlinx.serialization.json.JsonArray, val cursor: Int?)

@Serializable
internal data class EditResultDto(val accepted: Boolean, val version: Long)

@Serializable
internal data class EditOutDto(
    val version: Long,
    val editId: String,
    val userId: String,
    val userName: String = "",
    val ops: kotlinx.serialization.json.JsonArray? = null,
    val records: List<RecordChangeDto>? = null,
    val at: String? = null,
    val sceneId: String? = null,
)

@Serializable
internal data class PresenceOutDto(val userId: String, val userName: String = "", val cursor: Int, val version: Long, val reading: String? = null)

@Serializable
internal data class EditsOutDto(val edits: List<EditOutDto> = emptyList(), val version: Long, val presence: List<PresenceOutDto> = emptyList(), val stamp: Long = 0)

@Serializable
internal data class PresencePostDto(val cursor: Int, val version: Long, val reading: String? = null)

@Serializable
internal data class SsoInfoDto(val enabled: Boolean = false, val name: String = "")

@Serializable
internal data class SsoStartDto(val deviceId: String, val deviceName: String, val app: String, val appVersion: String)

@Serializable
internal data class SsoStartedDto(val code: String, val secret: String, val url: String, val expiresInMs: Long = 600_000)

@Serializable
internal data class SsoPollPostDto(val code: String, val secret: String)

@Serializable
internal data class SsoPollDto(val state: String = "Failed", val message: String? = null, val code: String? = null, val args: List<String>? = null, val accessToken: String? = null, val userId: String? = null, val userName: String? = null)

/**
 * Calls to the Raven Companion server plugin (companion/ in this repository): not Jellyfin's
 * own API, so it isn't in the OpenAPI contract test; its README lists the calls.
 */
@kotlinx.serialization.Serializable internal data class CreditSkipDto(val creditsStartMs: Long, val sceneStartMs: Long, val afterCredits: Boolean, val spoken: Boolean = false)
@kotlinx.serialization.Serializable internal data class BarsDto(val top: Double, val bottom: Double)

/** A title's mix (`GET /Raven/Mix/{itemId}`); each point is [atMs, dialogue LUFS, others LUFS, body dB], null where too little was spoken. */
@kotlinx.serialization.Serializable internal data class MixDto(
    val titleLufs: Double,
    val dialogueLufs: Double,
    val spreadDb: Double,
    val othersLouder: Double,
    val voiceDb: Double,
    val bodyDb: Double,
    val thinShare: Double = 0.0,
    val speechFromSubtitles: Boolean = false,
    val channels: Int = 2,
    val points: List<List<Double?>> = emptyList(),
) {
    fun toReport() = dev.raven.core.playback.MixReport(
        titleLufs, dialogueLufs, spreadDb, othersLouder, voiceDb, bodyDb, thinShare, speechFromSubtitles, channels,
        points.filter { it.size >= 4 && it[0] != null }.map { dev.raven.core.playback.MixPoint(it[0]!!.toLong(), it[1], it[2], it[3]) },
    )
}
@kotlinx.serialization.Serializable internal data class CreditsDto(val skips: List<CreditSkipDto> = emptyList())
@kotlinx.serialization.Serializable internal data class VetoedStretchDto(val startMs: Long, val endMs: Long, val why: dev.raven.core.companion.SaidDto = dev.raven.core.companion.SaidDto())
@kotlinx.serialization.Serializable internal data class CreditReportDto(
    val runtimeMs: Long = 0,
    val startMs: Long = 0,
    val skips: List<CreditSkipDto> = emptyList(),
    val outroStartMs: Long? = null,
    val outroRejected: Boolean = false,
    val dialogue: List<List<Long>>? = null,
    val vetoed: List<VetoedStretchDto> = emptyList(),
    val rows: List<kotlinx.serialization.json.JsonArray> = emptyList(),
    val reading: Boolean = false,
    val note: dev.raven.core.companion.SaidDto? = null,
    val failure: dev.raven.core.companion.SaidDto? = null,
    val readMs: Long? = null,
    val frames: Int? = null,
    val readFromMs: Long? = null,
    val hardware: String? = null,
)

/** How long the apps wait for a track to be made (the Companion's own limit is 30 minutes). */
internal const val MAKE_TRACK_WAIT_MS = 20 * 60_000L

/** How long listing what could go, or deleting a show of many files, may take. */
internal const val SPACE_WAIT_MS = 5 * 60_000L

/** How long the skip marks reports may take on a large library (the Companion counts every episode as it's asked). */
internal const val REPORT_WAIT_MS = 2 * 60_000L

internal class JellyfinCompanion(private val client: JellyfinClient) {

    suspend fun updates(): dev.raven.core.companion.CompanionUpdates =
        JellyfinJson.decodeFromString<UpdateStatusDto>(client.get("Raven", "Updates").bodyAsText()).toModel()

    suspend fun checkUpdates(): dev.raven.core.companion.CompanionUpdates =
        JellyfinJson.decodeFromString<UpdateStatusDto>(
            client.http.post(client.url("Raven", "Updates", "Check")) { with(client) { auth() } }.bodyAsText(),
        ).toModel()

    suspend fun restartForUpdate() {
        try {
            client.http.post(client.url("Raven", "Updates", "Restart")) { with(client) { auth() } }
        } catch (e: io.ktor.client.plugins.ClientRequestException) {
            // 409: nothing waiting, or something playing; the plugin says which.
            if (e.response.status.value != 409) throw e
            throw dev.raven.core.companion.RestartRefused(runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull() ?: dev.raven.core.words.words("companion_not_restarted"))
        }
    }

    suspend fun sendDeviceSummary(deviceId: String, deviceName: String, summary: dev.raven.core.playback.DeviceSummary) {
        client.http.post(client.url("Raven", "Devices", "Report")) {
            with(client) { auth() }
            contentType(ContentType.Application.Json)
            setBody(DeviceReportDto(deviceId, deviceName, JellyfinJson.encodeToJsonElement(dev.raven.core.playback.DeviceSummary.serializer(), summary)))
        }
    }

    suspend fun receiverChoices(receiver: String, deviceId: String): List<dev.raven.core.playback.SoundChoices> =
        JellyfinJson.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(dev.raven.core.playback.SoundChoices.serializer()),
            client.get("Raven", "Devices", "Receiver", query = mapOf("name" to receiver, "deviceId" to deviceId)).bodyAsText(),
        )

    /** How fast [itemId]'s file sends its data; null when it hasn't been measured. */
    suspend fun bitratePeaks(itemId: String): dev.raven.core.playback.BitratePeaks? {
        val response = client.get("Raven", "Timing", itemId, "Peaks")
        if (response.status.value != 200) return null
        return JellyfinJson.decodeFromString(dev.raven.core.playback.BitratePeaks.serializer(), response.bodyAsText())
    }

    // ---- Track fixes (feature `trackfixes`, admins) ----

    private suspend fun trackFix(block: suspend () -> io.ktor.client.statement.HttpResponse): dev.raven.core.diagnostics.TrackFix =
        JellyfinJson.decodeFromString<dev.raven.core.diagnostics.TrackFix>(refusable(block).bodyAsText()).let { it.copy(itemId = normalizeId(it.itemId)) }

    /** A track fix call: a 409 is the Companion's reason, thrown as [dev.raven.core.diagnostics.TrackFixRefused]. */
    private suspend fun refusable(block: suspend () -> io.ktor.client.statement.HttpResponse): io.ktor.client.statement.HttpResponse {
        return try {
            block()
        } catch (e: ClientRequestException) {
            if (e.response.status == HttpStatusCode.Conflict) {
                val why = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
                throw dev.raven.core.diagnostics.TrackFixRefused(why ?: dev.raven.core.words.words("trackfix_refused"))
            }
            throw e
        }
    }

    /** Sets [itemId]'s tracks' default and forced tags in its MKV file, in place. */
    suspend fun fixTags(itemId: String, changes: List<dev.raven.core.diagnostics.TagChange>): dev.raven.core.diagnostics.TrackFix = trackFix {
        client.http.post(client.url("Raven", "TrackFixes", "Tags")) {
            json(FixTagsDto(itemId.replace("-", ""), changes.map { TagChangeDto(it.index, it.default, it.forced) }))
        }
    }

    /** Makes a forced track ([kind] "forced") from [itemId]'s subtitle track [sourceIndex] for audio [audioIndex], beside the video, less the preview's lines [leaveOut]. */
    suspend fun makeTrack(itemId: String, kind: String, sourceIndex: Int, previewId: String? = null, audioIndex: Int? = null, leaveOut: List<Int> = emptyList()): dev.raven.core.diagnostics.TrackFix = trackFix {
        client.http.post(client.url("Raven", "TrackFixes", "Track")) {
            json(MakeTrackDto(itemId.replace("-", ""), kind, sourceIndex, previewId, audioIndex, leaveOut.takeIf { it.isNotEmpty() }))
            // Listening to the audio for the lines the subtitles leave unsettled takes minutes; the
            // Companion finishes the track even if this stops waiting (it shows under the changes made).
            timeout { requestTimeoutMillis = MAKE_TRACK_WAIT_MS }
        }
    }

    /** The lines a track would have (nothing written); its id then makes the track from them. */
    suspend fun previewTrack(itemId: String, kind: String, sourceIndex: Int, audioIndex: Int? = null): dev.raven.core.diagnostics.TrackPreview =
        JellyfinJson.decodeFromString<dev.raven.core.diagnostics.TrackPreview>(refusable {
            client.http.post(client.url("Raven", "TrackFixes", "Track", "Preview")) {
                json(MakeTrackDto(itemId.replace("-", ""), kind, sourceIndex, audioIndex = audioIndex))
                timeout { requestTimeoutMillis = MAKE_TRACK_WAIT_MS }
            }
        }.bodyAsText())

    /** A text subtitle track's lines for smart styling; nothing known when the Companion has none or can't say. */
    suspend fun smartLines(itemId: String, index: Int): dev.raven.core.playback.SmartLines = runCatching {
        JellyfinJson.decodeFromString<dev.raven.core.playback.SmartLines>(
            client.http.get(client.url("Raven", "Tracks", itemId.replace("-", ""), "Lines", index.toString())) { with(client) { auth() } }.bodyAsText(),
        )
    }.getOrDefault(dev.raven.core.playback.SmartLines.NONE)

    /** The household's subtitle look for a show (`GET /Raven/Looks/{id}`). */
    suspend fun householdLook(showId: String): dev.raven.core.playback.HouseholdLook =
        call { client.get("Raven", "Looks", showId.replace("-", "")) }.decode<dev.raven.core.playback.HouseholdLook>()

    /** This person's own looks and colours per show, for the household's (`PUT /Raven/Looks/Mine`). */
    suspend fun setMyLooks(looks: Map<String, Pair<dev.raven.core.playback.SubtitleLook?, Long?>>) {
        val body = MyLooksDto(looks.mapKeys { it.key.replace("-", "") }.mapValues { (_, v) ->
            MyLookDto(v.first?.name, v.second?.let { "#" + (it and 0xFFFFFF).toString(16).padStart(6, '0').uppercase() })
        })
        call { client.http.put(client.url("Raven", "Looks", "Mine")) { json(body) } }
    }

    /** Saves a smart-styled script beside the title's video as a new subtitle file. */
    suspend fun saveStyledTrack(itemId: String, sourceIndex: Int, script: String): dev.raven.core.diagnostics.TrackFix = trackFix {
        client.http.post(client.url("Raven", "TrackFixes", "Styled")) { json(SaveStyledDto(itemId.replace("-", ""), sourceIndex, script)) }
    }

    /** Every change made to files, newest first. */
    suspend fun trackFixes(): List<dev.raven.core.diagnostics.TrackFix> =
        call { client.get("Raven", "TrackFixes") }.decode<List<dev.raven.core.diagnostics.TrackFix>>().map { it.copy(itemId = normalizeId(it.itemId)) }

    /** Starts making tracks for many titles on the server. */
    suspend fun startTrackBatch(itemIds: List<String>, kind: String, language: String?): dev.raven.core.diagnostics.TrackBatch =
        JellyfinJson.decodeFromString<dev.raven.core.diagnostics.TrackBatch>(refusable {
            client.http.post(client.url("Raven", "TrackFixes", "Batch")) { json(TrackBatchDto(itemIds.map { it.replace("-", "") }, kind, language)) }
        }.bodyAsText()).let { b -> b.copy(current = b.current?.let(::normalizeId), refused = b.refused.map { it.copy(itemId = normalizeId(it.itemId)) }) }

    /** How the last batch is going; null when none was started. */
    suspend fun trackBatch(): dev.raven.core.diagnostics.TrackBatch? {
        val response = call { client.get("Raven", "TrackFixes", "Batch") }
        if (response.status.value == 204) return null
        return response.decode<dev.raven.core.diagnostics.TrackBatch>().let { b -> b.copy(current = b.current?.let(::normalizeId), refused = b.refused.map { it.copy(itemId = normalizeId(it.itemId)) }) }
    }

    /** Undoes change [id]. */
    suspend fun undoTrackFix(id: String): dev.raven.core.diagnostics.TrackFix = trackFix {
        client.http.post(client.url("Raven", "TrackFixes", id, "Undo")) { with(client) { auth() } }
    }

    /** What the Companion keeps of [itemId]'s theme song (`GET /Raven/Themes/{itemId}`). */
    suspend fun theme(itemId: String): ThemeDto = call { client.get("Raven", "Themes", itemId) }.decode()

    /** [itemId]'s subtitle readings from the nightly task (`GET /Raven/Tracks/{itemId}`); null when not read yet ([read] has the server read it now). */
    suspend fun trackFacts(itemId: String, read: Boolean = false): dev.raven.core.playback.TrackFacts? {
        val response = client.get("Raven", "Tracks", itemId, query = if (read) mapOf("read" to true) else emptyMap())
        if (response.status.value != 200) return null
        return JellyfinJson.decodeFromString(dev.raven.core.playback.TrackFacts.serializer(), response.bodyAsText()).let { it.copy(itemId = normalizeId(it.itemId)) }
    }

    /** Several titles' readings (only those read), at most 200 per ask. */
    suspend fun trackFacts(itemIds: List<String>): List<dev.raven.core.playback.TrackFacts> = itemIds.chunked(200).flatMap { ids ->
        call { client.get("Raven", "Tracks", query = mapOf("ids" to ids.joinToString(","))) }
            .decode<List<dev.raven.core.playback.TrackFacts>>().map { it.copy(itemId = normalizeId(it.itemId)) }
    }

    /** What the server's conversion of this play does with each part; null when there's none. */
    /** How the server converts (graphics chip or processor, tone-mapping); null when it can't be read. */
    suspend fun encoders(): dev.raven.core.playback.ServerEncoders? {
        val response = client.get("Raven", "Playback", "Encoders")
        if (response.status.value != 200) return null
        return JellyfinJson.decodeFromString(dev.raven.core.playback.ServerEncoders.serializer(), response.bodyAsText())
    }

    suspend fun conversion(playSessionId: String): dev.raven.core.playback.ConversionParts? {
        val response = client.get("Raven", "Playback", "Conversion", query = mapOf("playSessionId" to playSessionId))
        if (response.status.value != 200) return null
        return JellyfinJson.decodeFromString(dev.raven.core.playback.ConversionParts.serializer(), response.bodyAsText())
    }

    suspend fun householdDevices(): List<dev.raven.core.playback.HouseholdDevice> =
        JellyfinJson.decodeFromString<List<HouseholdReportDto>>(client.get("Raven", "Devices").bodyAsText()).map { r ->
            dev.raven.core.playback.HouseholdDevice(
                userId = normalizeId(r.userId), userName = r.userName, deviceId = r.deviceId, deviceName = r.deviceName, atMs = r.at,
                summary = runCatching { JellyfinJson.decodeFromJsonElement(dev.raven.core.playback.DeviceSummary.serializer(), r.summary) }.getOrNull(),
                checkupAskedMs = r.checkupAsked,
            )
        }

    /** The Library images overview (feature `imagesurvey`, admins), by the rules in core `admin/ImageGuide`. */
    suspend fun imageOverview(ask: dev.raven.core.admin.ImageOverviewAsk): dev.raven.core.admin.ImageOverview {
        val body = ImageOverviewPostDto(
            libraryId = ask.libraryId,
            expected = dev.raven.core.admin.ImageGuide.expected.entries.associate { (k, v) -> dev.raven.core.admin.ImageGuide.wire(k) to v.map { it.wire } },
            sizes = dev.raven.core.admin.ImageGuide.rules.map { SizeRuleDto(it.type.wire, it.itemKind?.let(dev.raven.core.admin.ImageGuide::wire), it.minWidth, it.ratio, it.transparent) },
            only = ask.only?.wire,
            onlyType = ask.onlyType?.wire,
            limit = ask.limit,
        )
        val text = client.http.post(client.url("Raven", "Images", "Overview")) {
            with(client) { auth() }
            contentType(ContentType.Application.Json)
            setBody(body)
        }.bodyAsText()
        return JellyfinJson.decodeFromString<ImageOverviewDto>(text).toModel()
    }

    /** The image providers looked at (feature `imageproviders`, admins); it asks each for a few titles, so it can take a while. */
    suspend fun imageProvidersCheck(): dev.raven.core.admin.ImageProvidersCheck {
        val text = imagesCall { client.http.get(client.url("Raven", "Images", "Providers")) { with(client) { auth() }; timeout { requestTimeoutMillis = SPACE_WAIT_MS } } }.bodyAsText()
        return JellyfinJson.decodeFromString<ImageProvidersDto>(text).toModel()
    }

    suspend fun fetchFullSize(kind: String) {
        imagesCall { client.http.post(client.url("Raven", "Images", "Providers", "FullSize", query = mapOf("kind" to kind))) { with(client) { auth() } } }
    }

    suspend fun shrunkLogos(libraryId: String?): List<dev.raven.core.admin.ShrunkLogo> {
        val text = imagesCall { client.http.get(client.url("Raven", "Images", "ShrunkLogos", query = mapOf("libraryId" to libraryId))) { with(client) { auth() }; timeout { requestTimeoutMillis = SPACE_WAIT_MS } } }.bodyAsText()
        return JellyfinJson.decodeFromString<List<ShrunkLogoDto>>(text).map { dev.raven.core.admin.ShrunkLogo(normalizeId(it.id), it.name, it.width, it.height) }
    }

    suspend fun restoreLogo(itemId: String): Boolean {
        val text = imagesCall { client.http.post(client.url("Raven", "Images", "ShrunkLogos", itemId)) { with(client) { auth() }; timeout { requestTimeoutMillis = SPACE_WAIT_MS } } }.bodyAsText()
        return JellyfinJson.decodeFromString<RestoredLogoDto>(text).replaced
    }

    /** An image call: a 409 is the Companion's reason, thrown as a [dev.raven.core.words.WordsException]. */
    private suspend fun imagesCall(block: suspend () -> io.ktor.client.statement.HttpResponse): io.ktor.client.statement.HttpResponse = try {
        block()
    } catch (e: ClientRequestException) {
        if (e.response.status != HttpStatusCode.Conflict) throw e
        val why = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
        throw dev.raven.core.words.WordsException(why ?: dev.raven.core.words.words("server_refused_request", e.response.status.value))
    }

    /** What the whole server watched (feature `serverstats`, admins), by this device's days. */
    suspend fun serverStats(days: Int, offsetMs: Long): dev.raven.core.stats.ServerStats {
        val text = client.http.get(client.url("Raven", "ServerStats", query = mapOf("days" to days, "offsetMinutes" to offsetMs / 60_000))) {
            with(client) { auth() }
            timeout { requestTimeoutMillis = SPACE_WAIT_MS }
        }.bodyAsText()
        return JellyfinJson.decodeFromString<ServerStatsDto>(text).toModel()
    }

    /** How much of the libraries gets watched (feature `libraryuse`, admins). */
    suspend fun libraryUse(): dev.raven.core.stats.LibraryUse {
        val text = client.http.get(client.url("Raven", "ServerStats", "Library")) {
            with(client) { auth() }
            timeout { requestTimeoutMillis = SPACE_WAIT_MS }
        }.bodyAsText()
        return JellyfinJson.decodeFromString<LibraryUseDto>(text).toModel()
    }

    /** How plays were sent and why the server converted (feature `playbackstats`, admins). */
    suspend fun playbackStats(days: Int, offsetMs: Long): dev.raven.core.stats.PlaybackStats {
        val text = client.http.get(client.url("Raven", "ServerStats", "Playback", query = mapOf("days" to days, "offsetMinutes" to offsetMs / 60_000))) {
            with(client) { auth() }
            timeout { requestTimeoutMillis = SPACE_WAIT_MS }
        }.bodyAsText()
        return JellyfinJson.decodeFromString<PlaybackStatsDto>(text).toModel()
    }

    /** Free up space (feature `space`, admins). */
    suspend fun spaceOverview(ask: dev.raven.core.admin.SpaceAsk): dev.raven.core.admin.SpaceOverview {
        val text = client.http.get(
            client.url("Raven", "Space", query = mapOf("libraryId" to ask.libraryId?.replace("-", ""), "days" to ask.age.days, "never" to ask.age.never, "watched" to ask.watched, "limit" to ask.limit)),
        ) {
            with(client) { auth() }
            timeout { requestTimeoutMillis = SPACE_WAIT_MS }
        }.bodyAsText()
        return JellyfinJson.decodeFromString<SpaceOverviewDto>(text).toModel()
    }

    /** Deletes a title and its files; a 409 is the Companion's reason. */
    suspend fun deleteForSpace(itemId: String, age: dev.raven.core.admin.SpaceAge) {
        try {
            client.http.delete(client.url("Raven", "Space", itemId.replace("-", ""), query = mapOf("days" to age.days))) {
                with(client) { auth() }
                timeout { requestTimeoutMillis = SPACE_WAIT_MS }
            }
        } catch (e: ClientRequestException) {
            if (e.response.status != HttpStatusCode.Conflict) throw e
            val why = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
            throw dev.raven.core.admin.SpaceRefused(why ?: dev.raven.core.words.words("server_refused_request", e.response.status.value))
        }
    }

    // ---- The encrypted off-site backup (feature `offsite`, admins) ----

    suspend fun offsite(): dev.raven.core.admin.OffsiteStatus = status { client.get("Raven", "Offsite") }

    /** Asks GitHub before it answers. */
    suspend fun connectOffsite(repository: String, token: String, passphrase: String): dev.raven.core.admin.OffsiteStatus = status {
        client.http.post(client.url("Raven", "Offsite", "Connect")) {
            json(OffsiteConnectDto(repository, token, passphrase))
            timeout { requestTimeoutMillis = SPACE_WAIT_MS }
        }
    }

    /** One with nothing to say with it: Disconnect, BackUp, Discard, Restart. */
    suspend fun changeOffsite(what: String): dev.raven.core.admin.OffsiteStatus = status { client.http.post(client.url("Raven", "Offsite", what)) { with(client) { auth() } } }

    suspend fun offsiteFiles(): List<dev.raven.core.admin.OffsiteFile> =
        JellyfinJson.decodeFromString<List<OffsiteFileDto>>(orSaid { client.get("Raven", "Offsite", "Files") }.bodyAsText()).map { it.toModel() }

    suspend fun openOffsite(id: Long, passphrase: String): dev.raven.core.admin.OffsiteStatus = status {
        client.http.post(client.url("Raven", "Offsite", "Files", id.toString(), "Open")) { json(OffsiteOpenDto(passphrase)) }
    }

    suspend fun restoreOffsite(settings: Boolean): dev.raven.core.admin.OffsiteStatus = status {
        client.http.post(client.url("Raven", "Offsite", "Restore")) {
            json(OffsiteRestoreDto(settings))
            timeout { requestTimeoutMillis = SPACE_WAIT_MS }
        }
    }

    private suspend fun status(block: suspend () -> io.ktor.client.statement.HttpResponse) =
        JellyfinJson.decodeFromString<OffsiteStatusDto>(orSaid(block).bodyAsText()).toModel()

    /** A 409 is the Companion's reason, in words. */
    private suspend fun orSaid(block: suspend () -> io.ktor.client.statement.HttpResponse): io.ktor.client.statement.HttpResponse = try {
        block()
    } catch (e: ClientRequestException) {
        if (e.response.status != HttpStatusCode.Conflict) throw e
        val why = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
        throw dev.raven.core.words.WordsException(why ?: dev.raven.core.words.words("server_refused_request", e.response.status.value))
    }

    // ---- Unwanted tracks (feature `unwantedtracks`, admins): the rules, what the scheduled tasks may do, and what they found and changed ----

    suspend fun trackRules(): dev.raven.core.admin.TrackRules = call { client.get("Raven", "UnwantedTracks", "Rules") }.decode()

    suspend fun saveTrackRules(rules: dev.raven.core.admin.TrackRules) {
        call { client.http.put(client.url("Raven", "UnwantedTracks", "Rules")) { json(rules) } }
    }

    suspend fun previewUnwantedTracks(itemId: String): List<dev.raven.core.admin.FilePlan> =
        JellyfinJson.decodeFromString<List<dev.raven.core.admin.FilePlan>>(refusable {
            client.http.get(client.url("Raven", "UnwantedTracks", "Preview", itemId.replace("-", ""))) {
                with(client) { auth() }
                // A season's disk may have to spin up first.
                timeout { requestTimeoutMillis = SPACE_WAIT_MS }
            }
        }.bodyAsText()).map(::known)

    suspend fun trackTasks(): dev.raven.core.admin.TrackTasks =
        call { client.get("Raven", "UnwantedTracks", "Tasks") }.decode<dev.raven.core.admin.TrackTasks>().let { t -> t.copy(libraries = t.libraries.map(::normalizeId)) }

    suspend fun saveTrackTasks(tasks: dev.raven.core.admin.TrackTasks) {
        call { client.http.put(client.url("Raven", "UnwantedTracks", "Tasks")) { json(tasks) } }
    }

    suspend fun trackDryRun(state: dev.raven.core.admin.PlanState?, start: Int, limit: Int): dev.raven.core.admin.TrackDryRun? {
        val response = call { client.get("Raven", "UnwantedTracks", "DryRun", query = mapOf("state" to state?.wire, "start" to start, "limit" to limit)) }
        return if (response.status.value == 204) null else known(response.decode<dev.raven.core.admin.TrackDryRun>())
    }

    suspend fun trackRemovals(): dev.raven.core.admin.TrackRemovals = call { client.get("Raven", "UnwantedTracks", "Remove") }.decode()

    suspend fun saveTrackSpace(space: dev.raven.core.admin.TrackSpace): dev.raven.core.admin.TrackRemovals =
        call { client.http.put(client.url("Raven", "UnwantedTracks", "Remove", "Space")) { json(space) } }.decode()

    suspend fun deleteRemovedTracks(): dev.raven.core.admin.TrackRemovals = JellyfinJson.decodeFromString(refusable {
        client.http.delete(client.url("Raven", "UnwantedTracks", "Remove", "Kept")) { with(client) { auth() } }
    }.bodyAsText())

    suspend fun undoTrackRemoval(id: String): dev.raven.core.admin.TrackRemovals = JellyfinJson.decodeFromString(refusable {
        client.http.post(client.url("Raven", "UnwantedTracks", "Remove", id, "Undo")) { with(client) { auth() } }
    }.bodyAsText())

    private fun known(run: dev.raven.core.admin.TrackDryRun) = run.copy(files = run.files.map(::known))

    private fun known(file: dev.raven.core.admin.FilePlan) = file.copy(itemId = normalizeId(file.itemId))

    suspend fun forgetHouseholdDevice(userId: String, deviceId: String) {
        client.http.delete(client.url("Raven", "Devices", userId, deviceId)) { with(client) { auth() } }
    }

    suspend fun askCheckup(userId: String, deviceId: String) {
        client.http.post(client.url("Raven", "Devices", userId, deviceId, "Checkup")) { with(client) { auth() } }
    }

    /** Files a problem report (`POST /Raven/Reports`): the number it's kept under. */
    suspend fun sendProblemReport(post: dev.raven.core.diagnostics.ProblemReportPost): String {
        val text = client.http.post(client.url("Raven", "Reports")) {
            with(client) { auth() }
            contentType(ContentType.Application.Json)
            setBody(ProblemReportPostDto(post.number, post.deviceId, post.deviceName, post.app, post.crash, post.crashAt, post.note, post.text))
        }.bodyAsText()
        return JellyfinJson.decodeFromString<ProblemReportNumberDto>(text).number.ifBlank { post.number }
    }

    suspend fun problemReports(): List<dev.raven.core.diagnostics.ProblemReportSummary> =
        JellyfinJson.decodeFromString<List<ProblemReportSummaryDto>>(client.get("Raven", "Reports").bodyAsText()).map { it.toModel() }

    suspend fun problemReport(number: String): dev.raven.core.diagnostics.FiledReport {
        val r = JellyfinJson.decodeFromString<FiledReportDto>(client.get("Raven", "Reports", number).bodyAsText())
        return dev.raven.core.diagnostics.FiledReport(r.summary.toModel(), r.text, r.serverLines)
    }

    suspend fun forgetProblemReport(number: String) {
        client.http.delete(client.url("Raven", "Reports", number)) { with(client) { auth() } }
    }

    suspend fun checkupAsked(deviceId: String): Long? {
        val response = client.get("Raven", "Devices", "Checkup", query = mapOf("deviceId" to deviceId))
        if (response.status.value != 200) return null
        return JellyfinJson.decodeFromString<CheckupAskDto>(response.bodyAsText()).askedAt
    }

    suspend fun checkClips(): List<dev.raven.core.playback.CheckClip> = try {
        JellyfinJson.decodeFromString<List<CheckClipDto>>(client.get("Raven", "TestClips").bodyAsText()).map {
            val title = it.title.words()
            val lookFor = it.lookFor.words()
            dev.raven.core.playback.CheckClip(it.id, it.title.english.orEmpty(), it.kind, it.format, it.lookFor.english.orEmpty(), it.contentType, it.size, title, lookFor)
        }
    } catch (e: ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound) emptyList() else throw e
    }

    /** What the server found in [itemId]'s credits (feature `credits`); null when not checked yet (or no plugin). */
    suspend fun creditScenes(itemId: String): List<dev.raven.core.playback.CreditSkip>? = try {
        JellyfinJson.decodeFromString<CreditsDto>(client.get("Raven", "Credits", itemId).bodyAsText())
            .skips.map { dev.raven.core.playback.CreditSkip(it.creditsStartMs, it.sceneStartMs, it.afterCredits, it.spoken) }
    } catch (e: ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound) null else throw e
    }

    /** The black bars inside [itemId]'s video (feature `bars`); null when not measured yet (or no plugin). */
    suspend fun bars(itemId: String): dev.raven.core.playback.Letterbox? = try {
        JellyfinJson.decodeFromString<BarsDto>(client.get("Raven", "Credits", itemId, "Bars").bodyAsText())
            .let { dev.raven.core.playback.Letterbox(it.top.toFloat(), it.bottom.toFloat()) }
    } catch (e: ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound) null else throw e
    }

    /** How [itemId]'s dialogue sits in its mix (feature `mix`); null when not measured yet. */
    suspend fun mix(itemId: String): dev.raven.core.playback.MixReport? = try {
        JellyfinJson.decodeFromString<MixDto>(client.get("Raven", "Mix", itemId).bodyAsText()).toReport()
    } catch (e: ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound) null else throw e
    }

    /**
     * A report the Companion works out across the whole library as it's asked (skip marks): on a
     * large library that takes longer than the usual wait for an answer, so these wait up to
     * [REPORT_WAIT_MS].
     */
    private suspend fun report(vararg segments: String, query: Map<String, Any?> = emptyMap()): String =
        client.http.get(client.url(*segments, query = query)) {
            with(client) { auth() }
            timeout {
                requestTimeoutMillis = REPORT_WAIT_MS
                socketTimeoutMillis = REPORT_WAIT_MS
            }
        }.bodyAsText()

    /** The skip marks overview (feature `skips`, admins). */
    suspend fun skipOverview(libraryId: String? = null): dev.raven.core.companion.SkipOverview =
        JellyfinJson.decodeFromString(report("Raven", "Skips", "Overview", query = mapOf("libraryId" to libraryId)))

    /** The libraries the overview counts, nothing counted (feature `skipslibraries`, admins). */
    suspend fun skipLibraries(): List<dev.raven.core.companion.SkipLibraryName> =
        JellyfinJson.decodeFromString(report("Raven", "Skips", "Libraries"))

    /** What a library's shows and films have had found (feature `skipslibraries`, admins). */
    suspend fun skipFinds(libraryId: String): List<dev.raven.core.companion.SkipFinds> =
        JellyfinJson.decodeFromString(report("Raven", "Skips", "Finds", query = mapOf("libraryId" to libraryId)))

    /** A library's shows and films by name, nothing counted (feature `skipslibraries`, admins). */
    suspend fun skipNames(libraryId: String, query: String?): List<dev.raven.core.companion.SkipTitleName> =
        JellyfinJson.decodeFromString(
            report("Raven", "Skips", "Names", query = mapOf("libraryId" to libraryId, "q" to query?.takeIf { it.isNotBlank() })),
        )

    /** Shows and films with their marks (feature `skips`, admins). */
    suspend fun skipTitles(libraryId: String?, query: String?, gaps: Boolean): List<dev.raven.core.companion.SkipTitle> =
        JellyfinJson.decodeFromString(
            report(
                "Raven", "Skips", "Titles",
                query = mapOf("libraryId" to libraryId, "q" to query?.takeIf { it.isNotBlank() }, "gaps" to gaps.takeIf { it }),
            ),
        )

    /** A show or film, episode by episode (feature `skips`, admins). */
    suspend fun skipDetail(itemId: String): dev.raven.core.companion.SkipDetail =
        JellyfinJson.decodeFromString(report("Raven", "Skips", itemId))

    /** Why a season's episodes have no intro (feature `skips`, admins). */
    suspend fun skipHints(seriesId: String, season: Int?): List<dev.raven.core.companion.SkipHint> =
        JellyfinJson.decodeFromString(report("Raven", "Skips", seriesId, "Closest", query = mapOf("season" to season)))

    /** Checks a show or film again now on the server (feature `skips`, admins): 202. */
    suspend fun checkSkipsNow(itemId: String) {
        client.http.post(client.url("Raven", "Skips", itemId, "Check")) { with(client) { auth() } }
    }

    /** The admins' Credits check (feature `creditsreport`); `reading` while the server reads the title (202). */
    suspend fun creditsReport(itemId: String): dev.raven.core.playback.CreditsReport {
        val text = client.get("Raven", "Credits", itemId, "Report").bodyAsText()
        val dto = JellyfinJson.decodeFromString<CreditReportDto>(text)
        return dev.raven.core.playback.CreditsReport(
            runtimeMs = dto.runtimeMs,
            startMs = dto.startMs,
            skips = dto.skips.map { dev.raven.core.playback.CreditSkip(it.creditsStartMs, it.sceneStartMs, it.afterCredits, it.spoken) },
            outroStartMs = dto.outroStartMs,
            outroRejected = dto.outroRejected,
            dialogueLines = dto.dialogue?.size,
            vetoed = dto.vetoed.map { dev.raven.core.playback.VetoedStretch(it.startMs, it.endMs, it.why.words()) },
            rows = dto.rows.size,
            reading = dto.reading,
            note = dto.failure?.let { dev.raven.core.words.words("creport_unreadable", it.words()) } ?: dto.note?.words(),
            json = text,
            readMs = dto.readMs,
            framesDecoded = dto.frames,
            readFromMs = dto.readFromMs,
            hardware = dto.hardware,
        )
    }

    /** Files whose timing the plugin found wrong; empty without the feature or for non-admins. */
    suspend fun fileTiming(): List<dev.raven.core.diagnostics.FileTiming> = try {
        JellyfinJson.decodeFromString<List<TimingDto>>(client.get("Raven", "Timing").bodyAsText())
            .map { dev.raven.core.diagnostics.FileTiming(normalizeId(it.itemId), it.issues.map { i -> dev.raven.core.diagnostics.TimingIssue(i.kind, i.atMs, i.amountMs, i.text) }) }
    } catch (e: ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound || e.response.status == HttpStatusCode.Forbidden) emptyList() else throw e
    }

    /** The book's pages as the plugin serves them; null when it can't (no plugin, not a file it reads). */
    suspend fun comicListing(itemId: String): dev.raven.core.comics.ComicListing? = try {
        val dto: ComicListingDto = JellyfinJson.decodeFromString(client.get("Raven", "Comics", itemId).bodyAsText())
        dev.raven.core.comics.ComicListing(dto.format, dto.pages.map { dev.raven.core.comics.ComicPageInfo(it.name, it.width, it.height, it.size) }, dto.comicInfo)
    } catch (e: ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound || e.response.status.value == 422) null else throw e
    }

    /** Changes a CBZ's ComicInfo (admins); the new ComicInfo.xml. */
    suspend fun saveComicInfo(itemId: String, changes: Map<String, String?>): String {
        val response = try {
            client.http.put(client.url("Raven", "Comics", itemId, "Info")) {
                with(client) { auth() }
                contentType(ContentType.Application.Json)
                setBody(kotlinx.serialization.json.JsonObject(changes.mapValues { (_, v) -> kotlinx.serialization.json.JsonPrimitive(v) }).toString())
            }
        } catch (e: ClientRequestException) {
            val why = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
            throw dev.raven.core.words.WordsException(why ?: dev.raven.core.words.words("server_change_refused", e.response.status.value))
        }
        return JellyfinJson.decodeFromString<ComicInfoOutDto>(response.bodyAsText()).comicInfo
    }

    fun comicPageUrl(itemId: String, index: Int) = client.url("Raven", "Comics", itemId, "Pages", index.toString())

    suspend fun info(): CompanionInfo? = try {
        val dto: CompanionInfoDto = JellyfinJson.decodeFromString(client.get("Raven", "Companion").bodyAsText())
        CompanionInfo(dto.version, dto.features.toSet())
    } catch (e: ClientRequestException) {
        // No plugin: the server doesn't know the path.
        if (e.response.status == HttpStatusCode.NotFound) null else throw e
    }

    suspend fun messages(groupId: String, after: Long, waitMs: Int): ChatPage {
        val response = try {
            client.http.get(client.url("Raven", "Chat", groupId, "Messages", query = mapOf("after" to after, "waitMs" to waitMs))) {
                with(client) { auth() }
                // Long polling: the server holds the request up to waitMs.
                timeout {
                    requestTimeoutMillis = waitMs + 15_000L
                    socketTimeoutMillis = waitMs + 15_000L
                }
            }
        } catch (e: ClientRequestException) {
            if (e.response.status == HttpStatusCode.Forbidden || e.response.status == HttpStatusCode.NotFound) throw ChatForbidden()
            throw e
        }
        val dto: ChatPageDto = JellyfinJson.decodeFromString(response.bodyAsText())
        return ChatPage(dto.messages.map { it.toModel() }, dto.latest, dto.brought)
    }

    suspend fun send(groupId: String, kind: ChatKind, text: String, positionMs: Long?): ChatMessage {
        val response = try {
            client.http.post(client.url("Raven", "Chat", groupId, "Messages")) {
                with(client) { auth() }
                contentType(ContentType.Application.Json)
                setBody(ChatPostDto(text, if (kind == ChatKind.REACTION) "Reaction" else "Text", positionMs))
            }
        } catch (e: ClientRequestException) {
            when (e.response.status) {
                HttpStatusCode.Forbidden, HttpStatusCode.NotFound -> throw ChatForbidden()
                HttpStatusCode.BadRequest, HttpStatusCode.TooManyRequests -> {
                    val why = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
                    throw ChatRejected(why ?: dev.raven.core.words.words("chat_not_accepted"), tooFast = e.response.status == HttpStatusCode.TooManyRequests)
                }
                else -> throw e
            }
        }
        return JellyfinJson.decodeFromString<ChatMessageDto>(response.bodyAsText()).toModel()
    }

    /** Pins a note on a title's timeline (feature `notes`): refused when not in a watch group on it, or the message is turned down. */
    internal suspend fun pinNote(post: NotePostDto): NoteDto {
        val response = try {
            client.http.post(client.url("Raven", "Notes")) {
                with(client) { auth() }
                contentType(ContentType.Application.Json)
                setBody(post)
            }
        } catch (e: ClientRequestException) {
            when (e.response.status) {
                HttpStatusCode.Forbidden, HttpStatusCode.NotFound -> throw ChatForbidden()
                HttpStatusCode.BadRequest, HttpStatusCode.TooManyRequests -> {
                    val why = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
                    throw ChatRejected(why ?: dev.raven.core.words.words("chat_not_accepted"), tooFast = e.response.status == HttpStatusCode.TooManyRequests)
                }
                else -> throw e
            }
        }
        return JellyfinJson.decodeFromString<NoteDto>(response.bodyAsText())
    }

    // ---- Shared scripts ----

    suspend fun sharingUsers(name: String?): List<UserRef> =
        call { client.get("Raven", "Users", query = mapOf("name" to name)) }.decode<List<UserRefDto>>().map { it.toModel() }

    suspend fun sharedScripts(): List<SharedScriptInfo> =
        call { client.get("Raven", "Scripts") }.decode<List<ScriptInfoDto>>().map { it.toModel() }

    suspend fun createSharedScript(text: String, members: List<String>, records: List<RecordChange>): SharedScriptDoc =
        call { client.http.post(client.url("Raven", "Scripts")) { json(ScriptCreateDto(text, members, records.map { it.toDto() })) } }.decode<ScriptDocDto>().toModel()

    suspend fun sendScriptRecords(id: String, editId: String, baseVersion: Long, records: List<RecordChange>): ScriptEditResult {
        val dto = call { client.http.post(client.url("Raven", "Scripts", id, "Edits")) { json(RecordsPostDto(editId, baseVersion, records.map { it.toDto() })) } }.decode<EditResultDto>()
        return ScriptEditResult(dto.accepted, dto.version)
    }

    suspend fun scriptLog(id: String, from: Long, limit: Int): List<ScriptEdit> =
        call { client.get("Raven", "Scripts", id, "Log", query = mapOf("from" to from, "limit" to limit)) }.decode<List<EditOutDto>>().map { it.toModel() }

    suspend fun scriptAt(id: String, version: Long): SharedScriptDoc {
        val dto = call { client.get("Raven", "Scripts", id, "At", query = mapOf("version" to version)) }.decode<ScriptDocDto>()
        return SharedScriptDoc(SharedScriptInfo(id, "", UserRef("", ""), emptyList(), dto.version, 0), dto.text, dto.version, dto.records.map { it.toModel() })
    }

    suspend fun sharedScript(id: String): SharedScriptDoc =
        call { client.get("Raven", "Scripts", id) }.decode<ScriptDocDto>().toModel()

    suspend fun setScriptMembers(id: String, members: List<String>): SharedScriptInfo =
        call { client.http.put(client.url("Raven", "Scripts", id, "Members")) { json(ScriptMembersDto(members)) } }.decode<ScriptInfoDto>().toModel()

    suspend fun leaveSharedScript(id: String) {
        call { client.http.post(client.url("Raven", "Scripts", id, "Leave")) { with(client) { auth() } } }
    }

    suspend fun deleteSharedScript(id: String) {
        call { client.http.delete(client.url("Raven", "Scripts", id)) { with(client) { auth() } } }
    }

    suspend fun sendScriptEdit(id: String, editId: String, baseVersion: Long, op: TextOperation, cursor: Int?): ScriptEditResult {
        val body = EditPostDto(editId, baseVersion, opsToJson(op), cursor)
        val dto = call { client.http.post(client.url("Raven", "Scripts", id, "Edits")) { json(body) } }.decode<EditResultDto>()
        return ScriptEditResult(dto.accepted, dto.version)
    }

    suspend fun scriptEdits(id: String, after: Long, seen: Long?, waitMs: Int): ScriptEditsPage {
        val dto = call {
            client.http.get(client.url("Raven", "Scripts", id, "Edits", query = mapOf("after" to after, "seen" to seen, "waitMs" to waitMs))) {
                with(client) { auth() }
                timeout {
                    requestTimeoutMillis = waitMs + 15_000L
                    socketTimeoutMillis = waitMs + 15_000L
                }
            }
        }.decode<EditsOutDto>()
        return ScriptEditsPage(
            edits = dto.edits.map { it.toModel() },
            version = dto.version,
            presence = dto.presence.map { ScriptPresence(normalizeId(it.userId), it.userName, it.cursor, it.version, it.reading) },
            stamp = dto.stamp,
        )
    }

    suspend fun sendScriptPresence(id: String, cursor: Int, version: Long, reading: String? = null) {
        call { client.http.post(client.url("Raven", "Scripts", id, "Presence")) { json(PresencePostDto(cursor, version, reading)) } }
    }

    private inline fun <reified T> io.ktor.client.request.HttpRequestBuilder.json(body: T) {
        with(client) { auth() }
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend inline fun <reified T> io.ktor.client.statement.HttpResponse.decode(): T = JellyfinJson.decodeFromString(bodyAsText())

    /** Turns the plugin's refusals into what they mean. */
    private suspend fun call(block: suspend () -> io.ktor.client.statement.HttpResponse): io.ktor.client.statement.HttpResponse = try {
        block()
    } catch (e: ClientRequestException) {
        val why = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
        throw when (e.response.status) {
            HttpStatusCode.NotFound -> ScriptUnavailable()
            HttpStatusCode.Forbidden -> NotScriptOwner(why ?: dev.raven.core.words.words("script_owner_only"))
            HttpStatusCode.Gone -> ScriptTooFarBehind()
            HttpStatusCode.BadRequest -> dev.raven.core.words.WordsException(why ?: dev.raven.core.words.words("script_change_refused"))
            else -> e
        }
    }

    private fun opsToJson(op: TextOperation) = kotlinx.serialization.json.JsonArray(
        TextOperation.toWire(op).map { if (it is String) kotlinx.serialization.json.JsonPrimitive(it) else kotlinx.serialization.json.JsonPrimitive(it as Int) },
    )

    private fun opsFromJson(ops: kotlinx.serialization.json.JsonArray) = TextOperation.fromWire(
        ops.map { e ->
            val p = e as kotlinx.serialization.json.JsonPrimitive
            if (p.isString) p.content else p.content.toInt()
        },
    )

    private fun UserRefDto.toModel() = UserRef(normalizeId(id), name)

    private fun ScriptInfoDto.toModel() = SharedScriptInfo(
        id = normalizeId(id), title = title, owner = owner.toModel(), members = members.map { it.toModel() }, version = version,
        updatedAtMs = updatedAt?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() } ?: 0L,
    )

    private fun ScriptDocDto.toModel() = SharedScriptDoc(info!!.toModel(), text, version, records.map { it.toModel() })

    private fun RecordChange.toDto() = RecordChangeDto(id, type, set.takeIf { it.isNotEmpty() }, delete)

    private fun RecordChangeDto.toModel() = RecordChange(id, type, set.orEmpty(), delete)

    private fun ms(iso: String?) = iso?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() } ?: 0L

    private fun RecordOutDto.toModel() = StoryRecord(
        id = id, type = type, fields = fields, deleted = deleted,
        updatedBy = updatedBy?.let(::normalizeId), updatedByName = updatedByName, updatedAt = ms(updatedAt),
        createdBy = createdBy?.let(::normalizeId), createdAt = ms(createdAt),
    )

    private fun EditOutDto.toModel() = ScriptEdit(
        version = version, editId = editId, userId = normalizeId(userId), userName = userName,
        op = ops?.let(::opsFromJson), records = records.orEmpty().map { it.toModel() }, atMs = ms(at), sceneId = sceneId,
    )

    private fun ChatMessageDto.toModel() = ChatMessage(
        seq = seq,
        userId = normalizeId(userId),
        userName = userName,
        kind = if (kind.equals("Reaction", ignoreCase = true)) ChatKind.REACTION else ChatKind.TEXT,
        text = text,
        positionMs = positionMs,
        sentAtMs = sentAt?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() } ?: 0L,
        noteId = noteId?.let(::normalizeId),
        itemId = itemId?.let(::normalizeId),
    )
}

@Serializable
internal data class DeviceReportDto(val deviceId: String, val deviceName: String, val summary: kotlinx.serialization.json.JsonElement)

@Serializable
internal data class HouseholdReportDto(
    val userId: String,
    val userName: String = "",
    val deviceId: String,
    val deviceName: String = "",
    val at: Long = 0,
    val summary: kotlinx.serialization.json.JsonElement = kotlinx.serialization.json.JsonObject(emptyMap()),
    val checkupAsked: Long? = null,
)

@Serializable
internal data class CheckupAskDto(val askedAt: Long = 0)

@Serializable
internal data class ProblemReportPostDto(
    val number: String,
    val deviceId: String,
    val deviceName: String,
    val app: String,
    val crash: Boolean,
    val crashAt: Long? = null,
    val note: String = "",
    val text: String,
)

@Serializable
internal data class ProblemReportNumberDto(val number: String = "")

@Serializable
internal data class ProblemReportSummaryDto(
    val number: String = "",
    val userName: String = "",
    val deviceName: String = "",
    val app: String = "",
    val at: Long = 0,
    val crash: Boolean = false,
    val note: String = "",
    val read: Boolean = false,
) {
    fun toModel() = dev.raven.core.diagnostics.ProblemReportSummary(number, userName, deviceName, app, at, crash, note, read)
}

@Serializable
internal data class FiledReportDto(val summary: ProblemReportSummaryDto = ProblemReportSummaryDto(), val text: String = "", val serverLines: String = "")

@Serializable
internal data class CatalogInfoDto(val id: String = "", val name: String = "", val url: String = "", val kind: String = "OPDS")

@Serializable
internal data class CatalogPositionDto(val page: Int? = null)

/** The comic catalogs the admin set up in the Companion plugin, reached through it (`/Raven/Catalogs`). */
internal class JellyfinCatalogs(private val client: JellyfinClient) {
    suspend fun list(): List<dev.raven.core.catalogs.ComicCatalog> =
        JellyfinJson.decodeFromString<List<CatalogInfoDto>>(client.get("Raven", "Catalogs").bodyAsText()).mapNotNull { d ->
            if (d.id.isBlank() || d.url.isBlank()) return@mapNotNull null
            dev.raven.core.catalogs.ComicCatalog(
                d.id, d.name, d.url,
                if (d.kind.equals("CLU", ignoreCase = true)) dev.raven.core.catalogs.CatalogKind.CLU else dev.raven.core.catalogs.CatalogKind.OPDS,
            )
        }

    fun link(catalog: dev.raven.core.catalogs.ComicCatalog): dev.raven.core.catalogs.CatalogLink = object : dev.raven.core.catalogs.CatalogLink {
        override val catalog = catalog
        override val authorization get() = client.authorizationHeader()
        private val id = catalog.id

        override suspend fun text(url: String): String = try {
            client.get("Raven", "Catalogs", id, "Fetch", query = mapOf("url" to url)).bodyAsText()
        } catch (e: ClientRequestException) {
            throw dev.raven.core.catalogs.CatalogException(problem(e) ?: dev.raven.core.words.words("catalog_returned_error", e.response.status.value))
        } catch (e: io.ktor.client.plugins.ServerResponseException) {
            throw dev.raven.core.catalogs.CatalogException(runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull() ?: dev.raven.core.words.words("catalog_unreachable"))
        }

        override fun fetchUrl(url: String) = client.url("Raven", "Catalogs", id, "Fetch", query = mapOf("url" to url))

        override suspend fun book(url: String): dev.raven.core.comics.ComicListing? = try {
            val dto: ComicListingDto = JellyfinJson.decodeFromString(client.get("Raven", "Catalogs", id, "Book", query = mapOf("url" to url)).bodyAsText())
            dev.raven.core.comics.ComicListing(dto.format, dto.pages.map { dev.raven.core.comics.ComicPageInfo(it.name, it.width, it.height, it.size) }, dto.comicInfo)
        } catch (e: ClientRequestException) {
            if (e.response.status.value == 422) null else throw dev.raven.core.catalogs.CatalogException(problem(e) ?: dev.raven.core.words.words("catalog_book_failed", e.response.status.value))
        } catch (e: io.ktor.client.plugins.ServerResponseException) {
            throw dev.raven.core.catalogs.CatalogException(runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull() ?: dev.raven.core.words.words("catalog_unreachable"))
        }

        override fun pageUrl(url: String, index: Int) = client.url("Raven", "Catalogs", id, "Book", "Pages", index.toString(), query = mapOf("url" to url))

        override fun fileUrl(url: String) = client.url("Raven", "Catalogs", id, "Book", "File", query = mapOf("url" to url))

        override suspend fun position(bookId: String): Int? =
            JellyfinJson.decodeFromString<CatalogPositionDto>(client.get("Raven", "Catalogs", id, "Position", query = mapOf("book" to bookId)).bodyAsText()).page

        override suspend fun savePosition(bookId: String, page: Int) {
            client.http.put(client.url("Raven", "Catalogs", id, "Position", query = mapOf("book" to bookId))) {
                with(client) { auth() }
                contentType(ContentType.Application.Json)
                setBody("""{"Page":$page}""")
            }
        }

        private suspend fun problem(e: ClientRequestException) = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
    }
}

@kotlinx.serialization.Serializable
internal data class TimingIssueDto(val kind: String, val atMs: Long? = null, val amountMs: Long? = null, val text: String = "")

@kotlinx.serialization.Serializable
internal data class TimingDto(val itemId: String, val issues: List<TimingIssueDto> = emptyList())

@kotlinx.serialization.Serializable
internal data class UpdateStatusDto(
    val running: String = "?",
    val waiting: String? = null,
    val restartNeeded: Boolean = false,
    val playing: Int = 0,
    val lastCheckedAt: String? = null,
    val lastCheck: String? = null,
    val autoUpdate: Boolean = true,
) {
    fun toModel() = dev.raven.core.companion.CompanionUpdates(
        running, waiting, restartNeeded, playing,
        lastCheckedAt?.let { runCatching { kotlin.time.Instant.parse(it).toEpochMilliseconds() }.getOrNull() },
        lastCheck, autoUpdate,
    )
}

@Serializable
internal data class SizeRuleDto(val type: String, val itemKind: String?, val minWidth: Int, val ratio: Double?, val transparent: Boolean = false)

@Serializable
internal data class ImageProvidersDto(val shrunk: List<ShrunkKindDto> = emptyList(), val providers: List<ProviderCheckDto> = emptyList(), val tried: Int = 0) {
    fun toModel() = dev.raven.core.admin.ImageProvidersCheck(
        shrunk.map { dev.raven.core.admin.ShrunkKind(it.type, it.size) },
        providers.mapNotNull { p -> dev.raven.core.admin.ProviderAnswer.entries.firstOrNull { it.wire == p.answer }?.let { dev.raven.core.admin.ProviderCheck(p.name, it) } },
        tried,
    )
}

@Serializable
internal data class ShrunkKindDto(val type: String, val size: String)

@Serializable
internal data class ProviderCheckDto(val name: String, val answer: String)

@Serializable
internal data class ShrunkLogoDto(val id: String, val name: String = "", val width: Int = 0, val height: Int = 0)

@Serializable
internal data class RestoredLogoDto(val replaced: Boolean = false)

@Serializable
internal data class ImageOverviewPostDto(
    val libraryId: String?,
    val expected: Map<String, List<String>>,
    val sizes: List<SizeRuleDto>,
    val only: String?,
    val onlyType: String?,
    val limit: Int,
)

@Serializable
internal data class ImageTypeTotalsDto(val type: String, val count: Int = 0, val bytes: Long = 0, val small: Int = 0, val misshapen: Int = 0, val unknownSize: Int = 0, val notSaved: Int = 0, val gone: Int = 0, val opaque: Int = 0)

@Serializable
internal data class ImageKindTotalsDto(val kind: String, val items: Int = 0, val complete: Int = 0, val bytes: Long = 0, val missing: Map<String, Int> = emptyMap())

@Serializable
internal data class ImageFlawDto(val type: String, val index: Int = 0, val width: Int? = null, val height: Int? = null, val flaw: String)

@Serializable
internal data class ImageProblemDto(
    val id: String,
    val name: String = "",
    val kind: String,
    val seriesName: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val missing: List<String> = emptyList(),
    val flaws: List<ImageFlawDto> = emptyList(),
)

@Serializable
internal data class BigImageDto(val id: String, val name: String = "", val kind: String, val seriesName: String? = null, val season: Int? = null, val episode: Int? = null, val type: String, val index: Int = 0, val bytes: Long = 0, val width: Int? = null, val height: Int? = null)

@Serializable
internal data class ImageOverviewDto(
    val items: Int = 0,
    val images: Int = 0,
    val bytes: Long = 0,
    val types: List<ImageTypeTotalsDto> = emptyList(),
    val kinds: List<ImageKindTotalsDto> = emptyList(),
    val problems: List<ImageProblemDto> = emptyList(),
    val problemsTotal: Int = 0,
    val largest: List<BigImageDto> = emptyList(),
) {
    fun toModel(): dev.raven.core.admin.ImageOverview {
        fun type(name: String) = dev.raven.core.admin.ImageType.entries.firstOrNull { it.wire.equals(name, ignoreCase = true) }
        return dev.raven.core.admin.ImageOverview(
            items = items, images = images, bytes = bytes,
            types = types.map { dev.raven.core.admin.ImageTypeTotals(type(it.type), it.type, it.count, it.bytes, it.small, it.misshapen, it.unknownSize, it.notSaved, it.gone, it.opaque) },
            kinds = kinds.map { k -> dev.raven.core.admin.ImageKindTotals(itemKind(k.kind), k.kind, k.items, k.complete, k.bytes, k.missing.mapNotNull { (t, n) -> type(t)?.let { it to n } }.toMap()) },
            problems = problems.map { p ->
                dev.raven.core.admin.ImageProblem(
                    normalizeId(p.id), p.name, itemKind(p.kind), p.seriesName, p.season, p.episode,
                    p.missing.mapNotNull(::type),
                    p.flaws.mapNotNull { f -> dev.raven.core.admin.ImageFlawKind.of(f.flaw)?.let { dev.raven.core.admin.ImageFlaw(type(f.type), f.type, f.index, f.width, f.height, it) } },
                )
            },
            problemsTotal = problemsTotal,
            largest = largest.map { b -> dev.raven.core.admin.BigImageFile(normalizeId(b.id), dev.raven.core.admin.ImageGuide.title(b.name, itemKind(b.kind), b.seriesName, b.season, b.episode), itemKind(b.kind), type(b.type), b.type, b.index, b.bytes, b.width, b.height) },
        )
    }
}

@Serializable
internal data class StatsDayDto(val day: Long, val watchedMs: Long = 0)

@Serializable
internal data class StatsTitleDto(val id: String? = null, val name: String = "", val kind: String = "", val watchedMs: Long = 0, val people: Int = 0)

@Serializable
internal data class StatsBeforeDto(val watchedMs: Long = 0, val viewings: Int = 0, val people: Int = 0)

@Serializable
internal data class ServerStatsDto(
    val fromDay: Long = 0, val toDay: Long = 0, val recordedSince: Long? = null, val watchedMs: Long = 0, val viewings: Int = 0, val people: Int = 0,
    val mostAtOnce: Int = 0, val mostAtOnceDay: Long? = null, val days: List<StatsDayDto> = emptyList(), val hours: List<Long> = emptyList(),
    val titles: List<StatsTitleDto> = emptyList(), val before: StatsBeforeDto? = null,
) {
    fun toModel() = dev.raven.core.stats.ServerStats(
        fromDay, toDay, recordedSince, watchedMs, viewings, people, mostAtOnce, mostAtOnceDay,
        days.associate { it.day to it.watchedMs },
        List(7 * 24) { hours.getOrElse(it) { 0 } },
        titles.map { dev.raven.core.stats.StatsTitle(it.id?.let(::normalizeId), it.name, itemKind(it.kind), it.watchedMs, it.people) },
        before?.let { dev.raven.core.stats.StatsBefore(it.watchedMs, it.viewings, it.people) },
    )
}

@Serializable
internal data class UseLineDto(val id: String? = null, val name: String = "", val titles: Int = 0, val recent: Int = 0, val earlier: Int = 0, val never: Int = 0, val bytes: Long = 0, val neverBytes: Long = 0) {
    fun toModel() = dev.raven.core.stats.UseLine(id?.let(::normalizeId), name, titles, recent, earlier, never, bytes, neverBytes)
}

@Serializable
internal data class AdditionsLineDto(val kind: String = "", val titles: Int = 0, val soon: Int = 0, val later: Int = 0, val notYet: Int = 0)

@Serializable
internal data class StoppedShowDto(val id: String, val name: String = "", val started: Int = 0, val stopped: Int = 0, val after: Int = 0, val episodes: Int = 0)

@Serializable
internal data class LibraryUseDto(
    val libraries: List<UseLineDto> = emptyList(), val genres: List<UseLineDto> = emptyList(), val additions: List<AdditionsLineDto> = emptyList(),
    val addedSince: Long? = null, val stopped: List<StoppedShowDto> = emptyList(),
) {
    fun toModel() = dev.raven.core.stats.LibraryUse(
        libraries.map { it.toModel() }, genres.filter { it.titles > 0 }.map { it.toModel() },
        additions.map { dev.raven.core.stats.AdditionsLine(itemKind(it.kind), it.titles, it.soon, it.later, it.notYet) },
        addedSince,
        stopped.map { dev.raven.core.stats.StoppedShow(normalizeId(it.id), it.name, it.started, it.stopped, it.after, it.episodes) },
    )
}

@Serializable
internal data class PlayLineDto(val name: String? = null, val range: String? = null, val uhd: Boolean = false, val plays: Int = 0, val asIs: Int = 0, val light: Int = 0, val heavy: Int = 0) {
    fun toModel(kind: dev.raven.core.stats.PlayLineKind) = dev.raven.core.stats.PlayLine(kind, name, range, uhd, plays, asIs, light, heavy)
}

@Serializable
internal data class PlayReasonDto(val name: String = "", val plays: Int = 0)

@Serializable
internal data class PlaybackStatsDto(
    val recordedSince: Long? = null, val plays: Int = 0, val asIs: Int = 0, val repackaged: Int = 0, val sound: Int = 0, val picture: Int = 0, val hardware: Int = 0,
    val mostAtOnce: Int = 0, val mostAtOnceDay: Long? = null, val reasons: List<PlayReasonDto> = emptyList(),
    val apps: List<PlayLineDto> = emptyList(), val video: List<PlayLineDto> = emptyList(), val audio: List<PlayLineDto> = emptyList(),
) {
    fun toModel() = dev.raven.core.stats.PlaybackStats(
        recordedSince, plays, asIs, repackaged, sound, picture, hardware, mostAtOnce, mostAtOnceDay,
        reasons.map { dev.raven.core.stats.PlayReason(it.name, it.plays) },
        apps.map { it.toModel(dev.raven.core.stats.PlayLineKind.APP) },
        video.map { it.toModel(dev.raven.core.stats.PlayLineKind.VIDEO) },
        audio.map { it.toModel(dev.raven.core.stats.PlayLineKind.AUDIO) },
    )
}

@Serializable
internal data class SpaceTitleDto(val id: String, val name: String = "", val kind: String = "", val year: Int? = null, val bytes: Long = 0, val files: Int = 0, val addedAt: Long? = null, val watched: Boolean = false, val watchedAt: Long? = null, val deletable: Boolean = false)

@kotlinx.serialization.Serializable internal data class OffsiteConnectDto(val repository: String, val token: String, val passphrase: String)
@kotlinx.serialization.Serializable internal data class OffsiteOpenDto(val passphrase: String)
@kotlinx.serialization.Serializable internal data class OffsiteRestoreDto(val settings: Boolean)
@kotlinx.serialization.Serializable internal data class OffsiteFileDto(val id: Long, val at: Long = 0, val bytes: Long = 0) {
    fun toModel() = dev.raven.core.admin.OffsiteFile(id, at, bytes)
}
@kotlinx.serialization.Serializable internal data class BackedUpPersonDto(val name: String, val here: String = "")
@kotlinx.serialization.Serializable internal data class OpenedBackupDto(val at: Long = 0, val people: List<BackedUpPersonDto> = emptyList())

/** Where the off-site backup stands (/Raven/Offsite). */
@kotlinx.serialization.Serializable internal data class OffsiteStatusDto(
    val repository: String? = null, val last: OffsiteFileDto? = null, val nextAt: Long? = null, val failedAt: Long? = null,
    val problem: dev.raven.core.companion.SaidDto? = null, val working: String? = null, val opened: OpenedBackupDto? = null,
    val openProblem: dev.raven.core.companion.SaidDto? = null, val restartNeeded: Boolean = false,
) {
    fun toModel() = dev.raven.core.admin.OffsiteStatus(
        repository, last?.toModel(), nextAt, failedAt, problem?.words(),
        when (working) { "backup" -> dev.raven.core.admin.OffsiteStatus.Work.BACKUP; "open" -> dev.raven.core.admin.OffsiteStatus.Work.OPEN; else -> null },
        opened?.let { o ->
            dev.raven.core.admin.OpenedBackup(o.at, o.people.map { p ->
                dev.raven.core.admin.BackedUpPerson(p.name, dev.raven.core.admin.BackedUpPerson.Here.entries.firstOrNull { it.name.equals(p.here, ignoreCase = true) } ?: dev.raven.core.admin.BackedUpPerson.Here.MISSING)
            })
        },
        openProblem?.words(), restartNeeded,
    )
}

@kotlinx.serialization.Serializable
internal data class SpaceOverviewDto(val bytes: Long = 0, val items: Int = 0, val freeBytes: Long = 0, val freeItems: Int = 0, val kept: Int = 0, val titles: List<SpaceTitleDto> = emptyList()) {
    fun toModel() = dev.raven.core.admin.SpaceOverview(
        bytes, items, freeBytes, freeItems, kept,
        titles.map { dev.raven.core.admin.SpaceTitle(normalizeId(it.id), it.name, itemKind(it.kind), it.year, it.bytes, it.files, it.addedAt?.takeIf { a -> a > 0 }, it.watched, it.watchedAt, it.deletable) },
    )
}

@Serializable
internal data class MyLooksDto(val looks: Map<String, MyLookDto>)

@Serializable
internal data class MyLookDto(val look: String? = null, val accent: String? = null)

@kotlinx.serialization.Serializable
internal data class TagChangeDto(val index: Int, val default: Boolean?, val forced: Boolean?)

@kotlinx.serialization.Serializable
internal data class FixTagsDto(val itemId: String, val changes: List<TagChangeDto>)

@kotlinx.serialization.Serializable
internal data class SaveStyledDto(val itemId: String, val sourceIndex: Int, val script: String)

@kotlinx.serialization.Serializable
internal data class MakeTrackDto(val itemId: String, val kind: String, val sourceIndex: Int, val previewId: String? = null, val audioIndex: Int? = null, val leaveOut: List<Int>? = null)

@kotlinx.serialization.Serializable
internal data class TrackBatchDto(val itemIds: List<String>, val kind: String, val language: String? = null)

@kotlinx.serialization.Serializable
internal data class CheckClipDto(
    val id: String,
    val title: dev.raven.core.companion.SaidDto,
    val kind: String,
    val format: String,
    val lookFor: dev.raven.core.companion.SaidDto,
    val contentType: String = "video/mp4",
    val size: Long = 0,
)
