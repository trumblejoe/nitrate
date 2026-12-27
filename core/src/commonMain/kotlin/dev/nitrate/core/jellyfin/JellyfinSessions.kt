package dev.nitrate.core.jellyfin

import dev.nitrate.core.partners.GroupWatchSession
import dev.nitrate.core.partners.SessionJoin
import dev.nitrate.core.partners.SessionMember
import dev.nitrate.core.partners.SessionNews
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlin.time.Instant

// The Companion's Group Watch Sessions (feature `sessions`, `/Nitrate/Sessions`), and their news on
// the "Nitrate.Party" messages (kind `session`). Outside the OpenAPI contract test.

@Serializable internal data class SessionMemberDto(
    val id: String, val name: String = "", val me: Boolean = false, val positionMs: Long = 0, val paused: Boolean = false,
    val leader: Boolean = false, val together: Boolean = true,
)
@Serializable internal data class SessionDto(
    val id: String, val groupId: String, val itemId: String, val partLabel: String? = null, val title: String = "",
    val startedBy: String = "", val startedByMe: Boolean = false, val state: String = GroupWatchSession.WAITING,
    val startAt: String? = null, val startMs: Long = 0, val positionMs: Long = 0, val paused: Boolean = false,
    val gatherUntil: String? = null, val members: List<SessionMemberDto> = emptyList(), val joined: Boolean = false, val serverTime: String? = null,
    val channelId: String? = null, val program: Int = 0, val runId: String? = null,
    val continues: Boolean = false, val choosing: SessionChoosingDto? = null,
) {
    fun toModel() = GroupWatchSession(
        normalizeId(id), normalizeId(groupId), normalizeId(itemId), partLabel, title, startedBy, startedByMe, state,
        startAt?.let(::sessionMs), startMs, positionMs, paused, gatherUntil?.let(::sessionMs) ?: 0L,
        members.map { SessionMember(normalizeId(it.id), it.name, it.me, it.positionMs, it.paused, it.leader, it.together) },
        joined, serverTime?.let(::sessionMs) ?: 0L, channelId?.let(::normalizeId), program, runId = runId ?: normalizeId(groupId),
        continues = continues,
        choosing = choosing?.let { c ->
            dev.nitrate.core.partners.SessionChoosing(
                sessionMs(c.until), c.options.map { dev.nitrate.core.partners.SessionOption(it.runId, normalizeId(it.titleId), it.title, normalizeId(it.partId), it.partLabel) },
            )
        },
    )
}
@Serializable internal data class SessionOptionDto(val runId: String, val titleId: String, val title: String = "", val partId: String, val partLabel: String? = null)
@Serializable internal data class SessionChoosingDto(val until: String, val options: List<SessionOptionDto> = emptyList())
@Serializable internal data class SessionContinuePostDto(val program: Int, val runId: String)
@Serializable internal data class SessionJoinDto(val session: SessionDto, val startMs: Long = 0, val together: Boolean = true)
@Serializable internal data class SessionPostDto(val groupId: String, val itemId: String, val startMs: Long = 0, val gatherMinutes: Int = 0)
@Serializable internal data class SessionJoinPostDto(val fromStart: Boolean = false)
@Serializable internal data class SessionReportDto(val positionMs: Long, val paused: Boolean = false, val event: String? = null, val program: Int = 0)
@Serializable internal data class SessionChannelPostDto(val groupId: String, val channelId: String)
@Serializable internal data class SessionNextPostDto(val program: Int)
@Serializable internal class SessionEmptyDto
@Serializable internal data class SessionNewsDto(
    val kind: String, val groupId: String, val seriesName: String = "", val others: List<String> = emptyList(),
    val byName: String? = null, val byMe: Boolean = false, val event: String = "", val positionMs: Long = 0, val session: SessionDto? = null,
)

@Serializable internal data class WatchAskDto(
    val id: String, val groupId: String, val itemId: String = "", val partLabel: String? = null, val title: String = "",
    val fromName: String = "", val fromMe: Boolean = false, val at: String? = null, val state: String = dev.nitrate.core.partners.WatchAsk.OPEN,
    val takenBy: String? = null, val takenByMe: Boolean = false, val declined: List<String> = emptyList(), val serverTime: String? = null, val runId: String? = null,
) {
    fun toModel() = dev.nitrate.core.partners.WatchAsk(
        normalizeId(id), normalizeId(groupId), itemId.takeIf { it.isNotEmpty() }?.let(::normalizeId).orEmpty(), partLabel, title, fromName, fromMe,
        at?.let(::sessionMs) ?: 0L, state, takenBy, takenByMe, declined, serverTime?.let(::sessionMs) ?: 0L, runId ?: normalizeId(groupId),
    )
}
@Serializable internal data class WatchAskPostDto(val groupId: String, val itemId: String, val laterMinutes: Int = 0)
@Serializable internal data class WatchAskNewsDto(val kind: String, val groupId: String, val byName: String? = null, val event: String = "", val ask: WatchAskDto? = null)

/** A "Nitrate.Party" message's ask news (null when it's other news). */
internal fun decodeAskNews(text: String): dev.nitrate.core.partners.AskNews? = runCatching {
    val kind = JellyfinJson.parseToJsonElement(text).let { (it as? kotlinx.serialization.json.JsonObject)?.get("Kind") as? kotlinx.serialization.json.JsonPrimitive }?.content
    if (kind != dev.nitrate.core.partners.AskNews.KIND) null
    else JellyfinJson.decodeFromString(WatchAskNewsDto.serializer(), text).let { d ->
        dev.nitrate.core.partners.AskNews(d.event, (d.ask ?: return@let null).toModel(), d.byName)
    }
}.getOrNull()

private fun sessionMs(iso: String): Long = runCatching { Instant.parse(iso).toEpochMilliseconds() }.getOrDefault(0L)

/** A "Nitrate.Party" message's session news (null when it's party or schedule news, or not a message at all). */
internal fun decodeSessionNews(text: String): SessionNews? = runCatching {
    val kind = JellyfinJson.parseToJsonElement(text).let { (it as? kotlinx.serialization.json.JsonObject)?.get("Kind") as? kotlinx.serialization.json.JsonPrimitive }?.content
    if (kind != SessionNews.KIND) null
    else JellyfinJson.decodeFromString(SessionNewsDto.serializer(), text).let { d ->
        val s = d.session ?: return@let null
        SessionNews(d.event, normalizeId(d.groupId), d.seriesName, d.others, d.byName, d.byMe, d.positionMs, s.toModel())
    }
}.getOrNull()

/** The Companion's Group Watch Sessions (`/Nitrate/Sessions`); every answer carries the server's clock. */
internal class JellyfinSessions(private val client: JellyfinClient) {
    suspend fun mine(): List<GroupWatchSession> = call { client.get("Nitrate", "Sessions") }.decode<List<SessionDto>>().map { it.toModel() }

    suspend fun start(groupId: String, itemId: String, startMs: Long, gatherMinutes: Int = 0): SessionJoin =
        call { client.http.post(client.url("Nitrate", "Sessions")) { json(SessionPostDto(groupId, itemId, startMs, gatherMinutes)) } }.decode<SessionJoinDto>().toModel()

    suspend fun startChannel(groupId: String, channelId: String): SessionJoin =
        call { client.http.post(client.url("Nitrate", "Sessions", "Channel")) { json(SessionChannelPostDto(dev.nitrate.core.partners.GroupIds.whole(groupId), channelId)) } }.decode<SessionJoinDto>().toModel()

    suspend fun next(id: String, program: Int): SessionJoin =
        call { client.http.post(client.url("Nitrate", "Sessions", id, "Next")) { json(SessionNextPostDto(program)) } }.decode<SessionJoinDto>().toModel()

    suspend fun continueWith(id: String, program: Int, runId: String): SessionJoin =
        call { client.http.post(client.url("Nitrate", "Sessions", id, "Continue")) { json(SessionContinuePostDto(program, runId)) } }.decode<SessionJoinDto>().toModel()

    suspend fun get(id: String): GroupWatchSession = call { client.get("Nitrate", "Sessions", id) }.decode<SessionDto>().toModel()

    suspend fun join(id: String, fromStart: Boolean): SessionJoin =
        call { client.http.post(client.url("Nitrate", "Sessions", id, "Join")) { json(SessionJoinPostDto(fromStart)) } }.decode<SessionJoinDto>().toModel()

    suspend fun startNow(id: String): GroupWatchSession =
        call { client.http.post(client.url("Nitrate", "Sessions", id, "Start")) { json(SessionEmptyDto()) } }.decode<SessionDto>().toModel()

    suspend fun report(id: String, positionMs: Long, paused: Boolean, event: String?, program: Int = 0): GroupWatchSession =
        call { client.http.post(client.url("Nitrate", "Sessions", id, "Report")) { json(SessionReportDto(positionMs, paused, event, program)) } }.decode<SessionDto>().toModel()

    suspend fun leave(id: String) {
        call { client.http.post(client.url("Nitrate", "Sessions", id, "Leave")) { json(SessionEmptyDto()) } }
    }

    suspend fun end(id: String) {
        call { client.http.post(client.url("Nitrate", "Sessions", id, "End")) { json(SessionEmptyDto()) } }
    }

    suspend fun asks(): List<dev.nitrate.core.partners.WatchAsk> = call { client.get("Nitrate", "Sessions", "Asks") }.decode<List<WatchAskDto>>().map { it.toModel() }

    suspend fun ask(groupId: String, itemId: String, laterMinutes: Int): dev.nitrate.core.partners.WatchAsk =
        call { client.http.post(client.url("Nitrate", "Sessions", "Asks")) { json(WatchAskPostDto(groupId, itemId, laterMinutes)) } }.decode<WatchAskDto>().toModel()

    suspend fun answerAsk(id: String, take: Boolean): dev.nitrate.core.partners.WatchAsk =
        call { client.http.post(client.url("Nitrate", "Sessions", "Asks", id, if (take) "Take" else "Decline")) { json(SessionEmptyDto()) } }.decode<WatchAskDto>().toModel()

    suspend fun cancelAsk(id: String) {
        call { client.http.post(client.url("Nitrate", "Sessions", "Asks", id, "Cancel")) { json(SessionEmptyDto()) } }
    }

    private fun SessionJoinDto.toModel() = SessionJoin(session.toModel(), startMs, together)

    private inline fun <reified T> io.ktor.client.request.HttpRequestBuilder.json(body: T) {
        with(client) { auth() }
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend fun call(block: suspend () -> HttpResponse): HttpResponse = try {
        block()
    } catch (e: ClientRequestException) {
        val why = runCatching { dev.nitrate.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
        throw dev.nitrate.core.words.WordsException(why ?: dev.nitrate.core.words.words("server_refused_request", e.response.status.value))
    }

    private suspend inline fun <reified T> HttpResponse.decode(): T = JellyfinJson.decodeFromString(bodyAsText())
}
