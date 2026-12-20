package dev.nitrate.core.jellyfin

import dev.nitrate.core.nights.GuestRules
import dev.nitrate.core.nights.NightMember
import dev.nitrate.core.nights.NightNews
import dev.nitrate.core.nights.NightQueued
import dev.nitrate.core.nights.NightVoteCount
import dev.nitrate.core.nights.ServerNight
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlin.time.Instant

// The Companion's movie nights (feature `nights`, `/Nitrate/Nights`), and their news on the
// "Nitrate.Party" messages (kind `night`). Outside the OpenAPI contract test.

@Serializable internal data class NightPersonDto(val id: String, val name: String = "")
@Serializable internal data class NightPickDto(val itemId: String, val votes: Int = 0)
@Serializable internal data class QueuedDto(
    val itemId: String, val name: String = "", val kind: String = "Movie", val year: Int? = null, val runtimeMs: Long? = null,
    val addedBy: String? = null, val mine: Boolean = false, val ups: Int = 0, val upByMe: Boolean = false,
)
@Serializable internal data class GuestRulesDto(val libraryIds: List<String> = emptyList(), val maxAge: Int? = null, val open: Boolean = true)
@Serializable internal data class NightDto(
    val id: String, val hostName: String = "", val isHost: Boolean = false, val joined: Boolean = false,
    val here: List<NightPersonDto> = emptyList(), val guests: List<NightPersonDto> = emptyList(), val picks: List<NightPickDto> = emptyList(),
    val myVote: String? = null, val queue: List<QueuedDto> = emptyList(), val code: String? = null, val rules: GuestRulesDto? = null, val expires: String? = null,
) {
    fun toModel() = ServerNight(
        normalizeId(id), hostName, isHost, joined,
        here.map { NightMember(normalizeId(it.id), it.name) }, guests.map { NightMember(normalizeId(it.id), it.name) },
        picks.map { NightVoteCount(normalizeId(it.itemId), it.votes) }, myVote?.let(::normalizeId),
        queue.map { NightQueued(normalizeId(it.itemId), it.name, it.kind, it.year, it.runtimeMs, it.addedBy, it.mine, it.ups, it.upByMe) },
        code, rules?.let { r -> GuestRules(r.libraryIds.map(::normalizeId), r.maxAge, r.open) },
        expires?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() } ?: 0L,
    )
}
@Serializable internal data class NightPostDto(val rules: GuestRulesDto? = null)
@Serializable internal data class NightPeopleDto(val userIds: List<String>)
@Serializable internal data class NightItemsDto(val itemIds: List<String>)
@Serializable internal data class NightNarrowDto(val itemIds: List<String>, val watched: String)
@Serializable internal data class NarrowedDealDto(val keep: List<String> = emptyList(), val fresh: List<String> = emptyList())
@Serializable internal data class NightItemDto(val itemId: String, val up: Boolean = true)
@Serializable internal data class NightAnswerDto(val join: Boolean)
@Serializable internal data class NightNewsDto(val kind: String, val nightId: String, val event: String = "")

internal fun GuestRules.toDto() = GuestRulesDto(libraryIds, maxAge, open)

internal fun decodeNightNews(text: String): NightNews? = runCatching {
    val kind = JellyfinJson.parseToJsonElement(text).let { (it as? kotlinx.serialization.json.JsonObject)?.get("Kind") as? kotlinx.serialization.json.JsonPrimitive }?.content
    if (kind != NightNews.KIND) null
    else JellyfinJson.decodeFromString(NightNewsDto.serializer(), text).let { NightNews(normalizeId(it.nightId), it.event) }
}.getOrNull()

internal class JellyfinNights(private val client: JellyfinClient) {
    suspend fun mine(): List<ServerNight> = call { client.get("Nitrate", "Nights") }.decode<List<NightDto>>().map { it.toModel() }

    suspend fun start(rules: GuestRules?): ServerNight = post(NightPostDto(rules?.toDto()), "Nitrate", "Nights")

    suspend fun get(id: String): ServerNight = call { client.get("Nitrate", "Nights", id) }.decode<NightDto>().toModel()

    suspend fun here(id: String, userIds: List<String>): ServerNight = post(NightPeopleDto(userIds), "Nitrate", "Nights", id, "Here")

    suspend fun ask(id: String, userIds: List<String>): ServerNight = post(NightPeopleDto(userIds), "Nitrate", "Nights", id, "Ask")

    suspend fun answer(id: String, join: Boolean): ServerNight? {
        val r = call { client.http.post(client.url("Nitrate", "Nights", id, "Answer")) { json(NightAnswerDto(join)) } }
        val text = r.bodyAsText()
        return if (r.status.value == 204 || text.isBlank()) null else JellyfinJson.decodeFromString(NightDto.serializer(), text).toModel()
    }

    suspend fun leave(id: String) {
        call { client.http.post(client.url("Nitrate", "Nights", id, "Leave")) { json(SessionEmptyDto()) } }
    }

    suspend fun narrow(id: String, itemIds: List<String>, watched: dev.nitrate.core.nights.WatchedBefore): dev.nitrate.core.nights.NarrowedDeal =
        call { client.http.post(client.url("Nitrate", "Nights", id, "Narrow")) { json(NightNarrowDto(itemIds, watched.wire)) } }.decode<NarrowedDealDto>()
            .let { dev.nitrate.core.nights.NarrowedDeal(it.keep.map(::normalizeId), it.fresh.map(::normalizeId).toSet()) }

    suspend fun picks(id: String, itemIds: List<String>): ServerNight = post(NightItemsDto(itemIds), "Nitrate", "Nights", id, "Picks")

    suspend fun vote(id: String, itemId: String): ServerNight = post(NightItemDto(itemId), "Nitrate", "Nights", id, "Vote")

    suspend fun add(id: String, itemId: String): ServerNight = post(NightItemDto(itemId), "Nitrate", "Nights", id, "Queue")

    suspend fun up(id: String, itemId: String, up: Boolean): ServerNight = post(NightItemDto(itemId, up), "Nitrate", "Nights", id, "Queue", "Up")

    suspend fun removeQueued(id: String, itemId: String): ServerNight =
        call { client.http.delete(client.url("Nitrate", "Nights", id, "Queue", itemId)) { with(client) { auth() } } }.decode<NightDto>().toModel()

    suspend fun removeGuest(id: String, guestId: String): ServerNight =
        call { client.http.delete(client.url("Nitrate", "Nights", id, "Guests", guestId)) { with(client) { auth() } } }.decode<NightDto>().toModel()

    suspend fun rules(id: String, rules: GuestRules): ServerNight =
        call { client.http.put(client.url("Nitrate", "Nights", id, "Rules")) { json(rules.toDto()) } }.decode<NightDto>().toModel()

    suspend fun end(id: String) {
        call { client.http.delete(client.url("Nitrate", "Nights", id)) { with(client) { auth() } } }
    }

    fun guestUrl(code: String): String = client.url("Nitrate", "Night", code)

    private suspend inline fun <reified T> post(body: T, vararg segments: String): ServerNight =
        call { client.http.post(client.url(*segments)) { json(body) } }.decode<NightDto>().toModel()

    private suspend fun call(block: suspend () -> HttpResponse): HttpResponse = try {
        block()
    } catch (e: ClientRequestException) {
        val why = runCatching { dev.nitrate.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
        throw dev.nitrate.core.words.WordsException(why ?: dev.nitrate.core.words.words("server_refused_request", e.response.status.value))
    }

    private suspend inline fun <reified T> HttpResponse.decode(): T = JellyfinJson.decodeFromString(bodyAsText())

    private inline fun <reified T> io.ktor.client.request.HttpRequestBuilder.json(body: T) {
        with(client) { auth() }
        contentType(ContentType.Application.Json)
        setBody(body)
    }
}
