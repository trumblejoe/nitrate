package dev.nitrate.core.jellyfin

import dev.nitrate.core.companion.CompanionSaid
import dev.nitrate.core.playlists.AdminWatchOrder
import dev.nitrate.core.playlists.ListSeason
import dev.nitrate.core.playlists.ListSteps
import dev.nitrate.core.playlists.ListTitle
import dev.nitrate.core.playlists.ListedShow
import dev.nitrate.core.playlists.MissingEpisodes
import dev.nitrate.core.playlists.OwnList
import dev.nitrate.core.playlists.PlaylistGuide
import dev.nitrate.core.playlists.WatchOrder
import dev.nitrate.core.playlists.WatchOrderAdmin
import dev.nitrate.core.playlists.WatchOrderDetail
import dev.nitrate.core.playlists.WatchOrderServer
import dev.nitrate.core.words.WordsException
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.delete
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable

@Serializable internal data class OrderDto(
    val name: String, val description: String? = null, val titles: Int = 0, val here: Int = 0, val recommended: Boolean = false,
    val following: Boolean = false, val playlistId: String? = null, val watched: Int? = null, val cover: Boolean = false,
)
@Serializable internal data class FollowOrderDto(val name: String, val on: Boolean)
@Serializable internal data class OrdersStartDto(val startAtNext: Boolean = false)
@Serializable internal data class OrdersOnDto(val on: Boolean)
@Serializable internal data class OrderMarkDto(val name: String, val recommended: Boolean? = null, val showMissing: Boolean? = null)
@Serializable internal data class ListedShowDto(val listed: String, val here: String? = null)
@Serializable internal data class DeskOrderDto(
    val name: String, val description: String? = null, val titles: Int = 0, val here: Int = 0, val recommended: Boolean = false,
    val showMissing: Boolean = true, val own: Boolean = false, val cover: Boolean = false,
)
@Serializable internal data class DeskDto(
    val on: Boolean = false, val oldPlugin: Boolean = false, val names: List<ListedShowDto> = emptyList(), val notFound: List<String> = emptyList(), val orders: List<DeskOrderDto> = emptyList(),
)
@Serializable internal data class MissingShowDto(val name: String, val here: Boolean = false, val episodes: Int = 0, val codes: List<String> = emptyList())
@Serializable internal data class DeskDetailDto(val shows: List<MissingShowDto> = emptyList(), val films: Int = 0, val breaks: Int = 0)
@Serializable internal data class OwnListDto(val name: String, val description: String? = null, val lines: List<String> = emptyList(), val skipped: Int = 0) {
    fun list() = OwnList(name, description.orEmpty(), ListSteps.read(lines))
}
@Serializable internal data class ListSeasonDto(val number: Int, val first: Int, val last: Int)
@Serializable internal data class ListTitleDto(val line: String, val name: String, val year: Int? = null, val seasons: List<ListSeasonDto>? = null)

/** Watch orders over the Companion (`/Nitrate/WatchOrders`, admins' `/Admin`). */
internal class JellyfinWatchOrders(private val c: JellyfinClient) : WatchOrderServer {
    override suspend fun watchOrders(collectionId: String?): List<WatchOrder>? {
        if (!c.companionHas(PlaylistGuide.FEATURE)) return null
        return c.get("Nitrate", "WatchOrders", query = mapOf("collectionId" to collectionId)).decode<List<OrderDto>>().map { it.order() }
    }

    override suspend fun followOrder(name: String, on: Boolean): WatchOrder =
        put("Following", body = FollowOrderDto(name, on)).decode<OrderDto>().order().also { c.playlistsChanged(it.playlistId) }

    override suspend fun ordersStartAtNext() = c.companionHas(PlaylistGuide.FEATURE) && c.get("Nitrate", "WatchOrders", "Playlists").decode<OrdersStartDto>().startAtNext

    override suspend fun setOrdersStartAtNext(on: Boolean) {
        put("Playlists", body = OrdersStartDto(on))
        c.playlistsChanged(null)
    }

    override suspend fun watchOrderAdmin(): WatchOrderAdmin? =
        if (c.companionHas(WatchOrderAdmin.FEATURE)) c.get("Nitrate", "WatchOrders", "Admin").decode<DeskDto>().desk() else null

    override suspend fun setWatchOrdersOn(on: Boolean): WatchOrderAdmin =
        put("Admin", body = OrdersOnDto(on)).decode<DeskDto>().desk().also { c.companionChanged(); c.playlistsChanged(null) }

    override suspend fun markOrder(name: String, recommended: Boolean?, showMissing: Boolean?) {
        put("Admin", "Order", body = OrderMarkDto(name, recommended, showMissing))
    }

    override suspend fun watchOrderDetail(name: String): WatchOrderDetail =
        c.get("Nitrate", "WatchOrders", "Admin", "Order", query = mapOf("name" to name)).decode<DeskDetailDto>()
            .let { d -> WatchOrderDetail(d.shows.map { MissingEpisodes(it.name, it.here, it.episodes, it.codes) }, d.films, d.breaks) }

    override suspend fun nameListedShow(listed: String, here: String?): WatchOrderAdmin =
        put("Admin", "Name", body = ListedShowDto(listed, here)).decode<DeskDto>().desk().also { c.playlistsChanged(null) }

    override suspend fun ownList(name: String): OwnList = c.get("Nitrate", "WatchOrders", "Admin", "Own", query = mapOf("name" to name)).decode<OwnListDto>().list()

    override suspend fun saveOwnList(list: OwnList, made: Boolean) {
        put("Admin", "Own", query = mapOf("made" to made), body = OwnListDto(list.name.trim(), list.description.trim().ifEmpty { null }, ListSteps.write(list.steps)))
        c.playlistsChanged(null)
    }

    override suspend fun deleteOwnList(name: String) {
        c.http.delete(c.url("Nitrate", "WatchOrders", "Admin", "Own", query = mapOf("name" to name))) { with(c) { auth() } }
        c.playlistsChanged(null)
    }

    override suspend fun listTitles(term: String): List<ListTitle> =
        c.get("Nitrate", "WatchOrders", "Admin", "Titles", query = mapOf("term" to term)).decode<List<ListTitleDto>>()
            .map { t -> ListTitle(t.line, t.name, t.year, t.seasons?.map { ListSeason(it.number, it.first, it.last) }) }

    override suspend fun listFromPlaylist(playlistId: String): Pair<OwnList, Int> =
        c.get("Nitrate", "WatchOrders", "Admin", "FromPlaylist", query = mapOf("id" to playlistId)).decode<OwnListDto>().let { it.list() to it.skipped }

    private suspend inline fun <reified T : Any> put(vararg path: String, query: Map<String, Any?> = emptyMap(), body: T): HttpResponse = try {
        c.http.put(c.url("Nitrate", "WatchOrders", *path, query = query)) {
            with(c) { auth() }
            contentType(ContentType.Application.Json)
            setBody(body)
        }
    } catch (e: ClientRequestException) {
        throw runCatching { CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()?.let { WordsException(it) } ?: e
    }

    private suspend inline fun <reified T> HttpResponse.decode(): T = JellyfinJson.decodeFromString(bodyAsText())

    private fun cover(name: String, has: Boolean) = if (has) c.url("Nitrate", "WatchOrders", "Cover", query = mapOf("name" to name)) else null

    private fun OrderDto.order() = WatchOrder(name, description, titles, here, recommended, following, playlistId?.let(::normalizeId), watched, cover(name, cover))

    private fun DeskDto.desk() = WatchOrderAdmin(
        on, oldPlugin, names.map { ListedShow(it.listed, it.here.orEmpty()) }, notFound,
        orders.map { AdminWatchOrder(it.name, it.description, it.titles, it.here, it.recommended, it.showMissing, it.own, cover(it.name, it.cover)) },
    )
}
