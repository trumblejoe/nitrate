package dev.nitrate.testing

import dev.nitrate.core.MediaServer
import dev.nitrate.core.playlists.AdminWatchOrder
import dev.nitrate.core.playlists.BreakUnit
import dev.nitrate.core.playlists.ListSeason
import dev.nitrate.core.playlists.ListStep
import dev.nitrate.core.playlists.ListTitle
import dev.nitrate.core.playlists.ListedShow
import dev.nitrate.core.playlists.MissingEpisodes
import dev.nitrate.core.playlists.OwnList
import dev.nitrate.core.playlists.PlaylistGuide
import dev.nitrate.core.playlists.WatchOrder
import dev.nitrate.core.playlists.WatchOrderAdmin
import dev.nitrate.core.playlists.WatchOrderDetail
import dev.nitrate.core.words.WordsException
import dev.nitrate.core.words.words

/** [base] with watch orders kept by the Companion: one followed, one followed before, others to choose; settings and a list of the admins' own. */
class WatchOrdersServer(private val base: MediaServer, var onServer: Boolean = true) : MediaServer by base {
    var orders = listOf(
        WatchOrder("booth-release", "The Booth Release", "The films and series in the order they came out. Best for a first watch.", 414, 412, recommended = true),
        WatchOrder("booth-chronological", "The Booth Chronological", "In the order the story happens. It gives away a surprise in the first films, so it suits a second watch.", 414, 412),
        WatchOrder("booth-machete", "The Booth Machete", "Five films, with the earlier story told partway through.", 5, 5),
    )
    var all = listOf(
        WatchOrder("night-reel-release", "The Night Reel Release", "Every season as it aired.", 25, 19, following = true, playlistId = "reel-all", watched = 3),
        WatchOrder("cue-dots-release", "Cue Dots Release", "The series and its films as they came out.", 984, 955, watched = 61),
    )
    var startsAtNext = false
    val followed = mutableListOf<Pair<String, Boolean>>()
    var admin = WatchOrderAdmin(
        on = true, names = listOf(ListedShow("Cue Dots", "Cue Dots Projected")), notFound = listOf("Harbor Lights", "Reel Change"),
        orders = (orders + all).map { AdminWatchOrder(it.id, it.name, it.description, it.titles, it.here, it.recommended) } + AdminWatchOrder("own.quiet", "Quiet Nights", "A short order for newcomers.", 3, 3, own = true),
    )
    var ownLists = mapOf(
        "own.quiet" to OwnList(
            "Quiet Nights", "A short order for newcomers.",
            listOf(ListStep.Episodes("The Night Reel (2021)", 1, 1, 12), ListStep.Pause(3, BreakUnit.DAY), ListStep.Episodes("The Night Reel (2021)", 2, 1, 12), ListStep.Film("movie: The Last Reel (2017) | tmdb:12")), id = "own.quiet",
        ),
    )

    override suspend fun companion() = base.companion()?.let {
        it.copy(features = it.features + WatchOrderAdmin.FEATURE + if (onServer && admin.on) setOf(PlaylistGuide.FEATURE) else emptySet())
    }

    override suspend fun watchOrders(collectionId: String?) = if (!onServer || !admin.on) null else if (collectionId != null) orders else orders + all

    override suspend fun followOrder(id: String, on: Boolean): WatchOrder {
        followed += id to on
        fun change(list: List<WatchOrder>) = list.map { if (it.id == id) it.copy(following = on, playlistId = if (on) "booth-timeline" else null, watched = it.watched ?: 0) else it }
        orders = change(orders)
        all = change(all)
        return (orders + all).first { it.id == id }
    }

    override suspend fun ordersStartAtNext() = startsAtNext
    override suspend fun setOrdersStartAtNext(on: Boolean) { startsAtNext = on }

    override suspend fun watchOrderAdmin() = admin.takeIf { onServer }?.let { if (it.on) it else it.copy(orders = emptyList(), notFound = emptyList()) }
    override suspend fun setWatchOrdersOn(on: Boolean): WatchOrderAdmin { admin = admin.copy(on = on); return watchOrderAdmin()!! }
    override suspend fun markOrder(id: String, recommended: Boolean?, showMissing: Boolean?) {
        admin = admin.copy(orders = admin.orders.map { if (it.id == id) it.copy(recommended = recommended ?: it.recommended, showMissing = showMissing ?: it.showMissing) else it })
    }
    override suspend fun watchOrderDetail(id: String) = when (id) {
        "booth-release", "booth-chronological" -> WatchOrderDetail(listOf(MissingEpisodes("The Night Reel", true, 2, listOf("S07E11-E12"))), 0, 8)
        "cue-dots-release" -> WatchOrderDetail(listOf(MissingEpisodes("Harbor Lights", false, 26, listOf("S01E01-E26")), MissingEpisodes("Cue Dots", true, 2, listOf("S02E04", "S03E01"))), 1, 0)
        else -> WatchOrderDetail()
    }
    override suspend fun nameListedShow(listed: String, here: String?): WatchOrderAdmin {
        admin = admin.copy(names = admin.names.filter { it.listed != listed } + listOfNotNull(here?.let { ListedShow(listed, it) }), notFound = if (here != null) admin.notFound - listed else admin.notFound)
        return admin
    }
    override suspend fun ownList(id: String) = ownLists.getValue(id)
    override suspend fun saveOwnList(list: OwnList) {
        if (admin.orders.any { it.name == list.name && it.id != list.id }) throw WordsException(words("srv_order_name_taken", list.name))
        val id = list.id ?: "own.new"
        ownLists = ownLists + (id to list.copy(id = id))
        admin = admin.copy(
            orders = if (list.id == null) admin.orders + AdminWatchOrder(id, list.name, list.description, list.steps.size, list.steps.size, own = true)
            else admin.orders.map { if (it.id == id) it.copy(name = list.name, description = list.description) else it },
        )
    }
    override suspend fun deleteOwnList(id: String) { admin = admin.copy(orders = admin.orders.filter { it.id != id }) }
    override suspend fun listTitles(term: String) = listOf(
        ListTitle("@ The Night Reel (2021)", "The Night Reel", 2021, listOf(ListSeason(1, 1, 12), ListSeason(2, 1, 12))),
        ListTitle("movie: The Last Reel (2017) | tmdb:12", "The Last Reel", 2017, null),
    ).filter { it.name.contains(term, ignoreCase = true) }
    override suspend fun listFromPlaylist(playlistId: String) = OwnList("Rainy Sunday", "", listOf(ListStep.Film("movie: The Last Reel (2017)"))) to 2
}
