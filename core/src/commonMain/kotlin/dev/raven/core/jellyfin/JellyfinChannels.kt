package dev.raven.core.jellyfin

import dev.raven.core.channels.ChannelBlock
import dev.raven.core.channels.ChannelGuide
import dev.raven.core.channels.ChannelPlace
import dev.raven.core.channels.ChannelPlaying
import dev.raven.core.partners.GroupIds
import dev.raven.core.channels.ChannelMix
import dev.raven.core.channels.ChannelProgram
import dev.raven.core.channels.ChannelSource
import dev.raven.core.channels.HouseChannel
import dev.raven.core.channels.SourceKind
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.delete
import io.ktor.client.plugins.timeout
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
internal data class ChannelSourceDto(val kind: String, val id: String, val name: String = "", val shuffle: Boolean = false)

@Serializable
internal data class ChannelBlockDto(
    val name: String = "",
    val days: List<Int> = emptyList(),
    val startMinute: Int = 0,
    val endMinute: Int = 0,
    val sources: List<ChannelSourceDto> = emptyList(),
    val mix: String = "Rotate",
)

@Serializable
internal data class ChannelDto(
    val id: String = "",
    val name: String = "",
    val number: Int = 0,
    val sources: List<ChannelSourceDto> = emptyList(),
    val mix: String = "Rotate",
    val alignMinutes: Int = 0,
    val blocks: List<ChannelBlockDto> = emptyList(),
    val everyone: Boolean = true,
    val users: List<String> = emptyList(),
    val automatic: Boolean = false,
    val word: String? = null,
    val personal: Boolean = false,
)

@Serializable
internal data class AutomaticChannelsDto(val on: Boolean = false)

@Serializable
internal data class ChannelEditDto(
    val name: String,
    val number: Int,
    val sources: List<ChannelSourceDto>,
    val mix: String,
    val alignMinutes: Int,
    val blocks: List<ChannelBlockDto>,
    val everyone: Boolean,
    val users: List<String>,
)

@Serializable
internal data class GuideProgramDto(
    val itemId: String,
    val start: String,
    val end: String,
    val title: String = "",
    val subtitle: String? = null,
    val kind: String = "",
    val block: String? = null,
    val available: Boolean = true,
    val later: Boolean = false,
)

@Serializable
internal data class ChannelPlaceDto(val channelId: String, val itemId: String, val title: String = "", val watched: Int = 0, val total: Int = 0)

@Serializable
internal data class ChannelStartOverDto(val itemId: String, val groupId: String? = null)

@Serializable
internal data class GuideChannelDto(val channel: ChannelDto, val programs: List<GuideProgramDto> = emptyList())

/** The Companion plugin's channels (`/Raven/Channels`); outside the OpenAPI contract test like its other calls. */
internal class JellyfinChannels(private val client: JellyfinClient) {

    suspend fun list(): List<HouseChannel> = call { client.get("Raven", "Channels") }.decode<List<ChannelDto>>().map { it.toModel() }

    suspend fun guide(fromMs: Long, toMs: Long, groupId: String?): List<ChannelGuide> =
        call { client.get("Raven", "Channels", "Guide", query = mapOf("fromMs" to fromMs, "toMs" to toMs, "groupId" to groupId?.let(GroupIds::whole))) }
            .decode<List<GuideChannelDto>>().map { g -> ChannelGuide(g.channel.toModel(), g.programs.map { it.toModel() }) }

    suspend fun tune(id: String, fromMs: Long?, after: ChannelPlaying?): ChannelProgram? =
        call { client.get("Raven", "Channels", id, "Tune", query = mapOf("fromMs" to fromMs, "afterMs" to after?.startMs, "finished" to after?.itemId)) }
            .decode<List<GuideProgramDto>>().firstOrNull()?.toModel()

    suspend fun places(groupId: String?): List<ChannelPlace> =
        call { client.get("Raven", "Channels", "Places", query = mapOf("groupId" to groupId?.let(GroupIds::whole))) }
            .decode<List<ChannelPlaceDto>>().map { ChannelPlace(normalizeId(it.channelId), normalizeId(it.itemId), it.title, it.watched, it.total) }

    suspend fun startOver(id: String, itemId: String, groupId: String?) {
        call {
            client.http.post(client.url("Raven", "Channels", id, "StartOver")) {
                with(client) { auth() }
                contentType(ContentType.Application.Json)
                setBody(ChannelStartOverDto(itemId, groupId?.let(GroupIds::whole)))
            }
        }
    }

    suspend fun save(channel: HouseChannel, startOver: Boolean): HouseChannel {
        val segments = if (channel.id.isEmpty()) arrayOf("Raven", "Channels") else arrayOf("Raven", "Channels", channel.id)
        return call {
            client.http.post(client.url(*segments, query = mapOf("startOver" to startOver.takeIf { it }))) {
                with(client) { auth() }
                contentType(ContentType.Application.Json)
                setBody(channel.toEdit())
            }
        }.decode<ChannelDto>().toModel()
    }

    suspend fun delete(id: String) {
        call { client.http.delete(client.url("Raven", "Channels", id)) { with(client) { auth() } } }
    }

    suspend fun automatic(): Boolean = call { client.get("Raven", "Channels", "Automatic") }.decode<AutomaticChannelsDto>().on

    suspend fun setAutomatic(on: Boolean) {
        call {
            client.http.put(client.url("Raven", "Channels", "Automatic")) {
                with(client) { auth() }
                // Turning them on reads the library before it answers.
                timeout { requestTimeoutMillis = MAKING_MS }
                contentType(ContentType.Application.Json)
                setBody(AutomaticChannelsDto(on))
            }
        }
    }

    private suspend fun call(block: suspend () -> HttpResponse): HttpResponse = try {
        block()
    } catch (e: ClientRequestException) {
        // The plugin says why (a 400/403/404 body: its Refusal).
        val why = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
        throw dev.raven.core.words.WordsException(why ?: dev.raven.core.words.words("server_refused_request", e.response.status.value))
    }

    private suspend inline fun <reified T> HttpResponse.decode(): T = JellyfinJson.decodeFromString(bodyAsText())

    private fun ms(iso: String) = runCatching { Instant.parse(iso).toEpochMilliseconds() }.getOrDefault(0L)

    private fun ChannelSourceDto.toModel() = ChannelSource(SourceKind.of(kind), normalizeId(id), name, shuffle)
    private fun ChannelSource.toDto() = ChannelSourceDto(kind.wire, id, name, shuffle)
    private fun ChannelBlockDto.toModel() = ChannelBlock(name, days, startMinute, endMinute, sources.map { it.toModel() }, ChannelMix.of(mix))
    private fun ChannelBlock.toDto() = ChannelBlockDto(name, days, startMinute, endMinute, sources.map { it.toDto() }, mix.wire)

    private fun ChannelDto.toModel() = HouseChannel(
        normalizeId(id), name, number, sources.map { it.toModel() }, ChannelMix.of(mix), alignMinutes,
        blocks.map { it.toModel() }, everyone, users.map(::normalizeId), automatic, word, personal,
    )

    private fun HouseChannel.toEdit() = ChannelEditDto(name.trim(), number, sources.map { it.toDto() }, mix.wire, alignMinutes, blocks.map { it.toDto() }, everyone, users)

    private fun GuideProgramDto.toModel() = ChannelProgram(normalizeId(itemId), ms(start), ms(end), title, subtitle, kind, block, available, later)

    private companion object {
        const val MAKING_MS = 180_000L
    }
}
