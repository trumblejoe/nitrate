package dev.nitrate.testing

import dev.nitrate.core.LibrarySort
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem

/** A server whose playlists are mostly versions of one another: a saga in three orders, a series in two, and three on their own. */
class PlaylistsServer(val base: FakeServer = FakeServer()) : MediaServer by base {
    val library = MediaItem("lib-playlists", "Playlists", ItemKind.LIBRARY, collection = CollectionKind.PLAYLISTS)
    private val saga = (1..12).map { MediaItem("saga$it", "Booth $it", ItemKind.MOVIE, runtimeMs = 7_200_000, premiereDateMs = it * 86_400_000L) }
    private val series = (1..10).map { MediaItem("reel$it", "Night Reel $it", ItemKind.EPISODE, seriesId = "series-1", seriesName = "Night Reel", seasonNumber = 1, indexNumber = it, runtimeMs = 2_700_000, premiereDateMs = it * 86_400_000L) }
    private val films = listOf("m1", "m2", "m3", "m4").map { MediaItem(it, "Film $it", ItemKind.MOVIE, runtimeMs = 6_000_000) }
    private var lists = listOf(
        Triple("booth-chrono", "Booth Saga: Chronological Order", saga.drop(6) + saga.take(6)),
        Triple("booth-release", "Booth Saga: Release Order", saga),
        Triple("booth-timeline", "Booth Saga: Sacred Timeline", saga.drop(4).reversed()),
        Triple("reel-films", "Night Reel Essentials", series.take(6)),
        Triple("reel-all", "Night Reel Complete", series),
        Triple("halloween", "Halloween", films.take(2)),
        Triple("rainy", "Rainy day", films.drop(2)),
        Triple("road", "Road trip", films.drop(1).take(2)),
    )
    private fun art(id: String) = when {
        id.startsWith("booth") || id.startsWith("saga") -> "m1"
        id.startsWith("reel") -> "series-1"
        id == "reel-channel" -> "series-1"
        id == "halloween" -> "m2"
        id == "rainy" -> "m3"
        id == "road" -> "m4"
        else -> id
    }

    override suspend fun libraryPage(library: MediaItem, sort: LibrarySort, startIndex: Int, limit: Int, includeTags: Boolean) =
        (if (startIndex == 0) lists.map { (id, name, _) -> MediaItem(id, name, ItemKind.PLAYLIST, tags = if (id.startsWith("booth") || id.startsWith("reel")) listOf("Long watches") else emptyList()) } else emptyList()) to lists.size
    /** What the Watch Order Playlists plugin says: the timeline is Recommended, and Halloween; to an admin, what each lacks. */
    var guides = listOf(
        dev.nitrate.core.playlists.PlaylistGuide("booth-timeline", recommended = true, missing = 3),
        dev.nitrate.core.playlists.PlaylistGuide("halloween", recommended = true, missing = 1),
        dev.nitrate.core.playlists.PlaylistGuide("reel-all", missing = 12),
        dev.nitrate.core.playlists.PlaylistGuide("road", missing = 4),
    )
    override suspend fun playlistGuides() = guides

    /** The user isn't an admin: the plugin's playlists aren't theirs to change. */
    fun asViewer() = apply { base.accountInfo = base.accountInfo.copy(isAdmin = false) }

    /** A week's break after [title] in [playlist]. */
    fun breakAfter(playlist: String, title: String) {
        val had = guides.firstOrNull { it.playlistId == playlist } ?: dev.nitrate.core.playlists.PlaylistGuide(playlist)
        guides = guides.filter { it.playlistId != playlist } + had.copy(breaks = listOf(dev.nitrate.core.playlists.PlaylistBreak("break-1", title, 1, dev.nitrate.core.playlists.BreakUnit.WEEK)))
    }

    /** Will's group watches [playlist] too: the user finished [mine] with it, the last of them as [finish] says. */
    fun groupOn(playlist: String, mine: List<String>, finish: dev.nitrate.core.partners.GroupFinish) {
        base.partnerInfo = dev.nitrate.core.partners.PartnersInfo(
            groups = listOf(
                dev.nitrate.core.partners.WatchGroup(
                    "g1", playlist, "Booth Saga", listOf(dev.nitrate.core.writing.UserRef("will", "Will")), 0,
                    ownRecord = mine.toSet(), finished = mapOf(mine.last() to finish),
                ),
            ),
            incoming = emptyList(), outgoing = emptyList(),
        )
    }

    /** Will's group watches the series at its own pace (three in) and on its broadcast schedule (one in), and the films it shares with another playlist apart. */
    fun groupOnBothWays() {
        val will = listOf(dev.nitrate.core.writing.UserRef("will", "Will"))
        val titles = listOf(
            dev.nitrate.core.partners.GroupTitle("reel-all", "Night Reel Complete"), dev.nitrate.core.partners.GroupTitle("reel-all", "Night Reel Complete", broadcastYear = thisYear),
            dev.nitrate.core.partners.GroupTitle("reel-films", "Night Reel Essentials"),
        )
        val schedule = dev.nitrate.core.partners.GroupSchedule().broadcasting("reel-all", thisYear)
        base.partnerInfo = dev.nitrate.core.partners.PartnersInfo(
            groups = listOf("g1~reel-all" to 3, "g1~reel-all~broadcast" to 1, "g1~reel-films" to 0).mapIndexed { i, (id, seen) ->
                dev.nitrate.core.partners.WatchGroup(
                    id, titles[i].id, titles[i].name, will, 0, schedule, ownRecord = (1..seen).map { "reel$it" }.toSet(), titleList = listOf(titles[i]), groupTitles = titles,
                )
            },
            incoming = emptyList(), outgoing = emptyList(),
        )
    }

    /** Will's group watches its own copy of the user's "Night Reel Complete" (which has only its last seven left), four in. */
    fun groupOnItsCopy() {
        val title = dev.nitrate.core.partners.GroupTitle("reel-group", "Night Reel Complete", ownId = "reel-all")
        base.partnerInfo = dev.nitrate.core.partners.PartnersInfo(
            groups = listOf(
                dev.nitrate.core.partners.WatchGroup(
                    "g1", title.id, title.name, listOf(dev.nitrate.core.writing.UserRef("will", "Will")), 0,
                    ownRecord = (1..4).map { "reel$it" }.toSet(), titleList = listOf(title),
                ),
            ),
            incoming = emptyList(), outgoing = emptyList(),
        )
        lists = lists.map { if (it.first == "reel-all") Triple(it.first, it.second, series.drop(3)) else it }
        copies = listOf(Triple("reel-group", title.name, series))
    }
    private var copies = emptyList<Triple<String, String, List<MediaItem>>>()

    /** Marks made in groups, as asked. */
    val marked get() = base.groupMarks.toList()

    /** Breaks passed for a whole group, as asked. */
    val passed = mutableListOf<String>()
    override suspend fun passGroupBreak(groupId: String, afterId: String, passed: Boolean) {
        this.passed += "$groupId $afterId $passed"
        base.partnerInfo = base.partnerInfo.copy(groups = base.partnerInfo.groups.map { if (it.id != groupId) it else it.copy(breaksPassed = if (passed) it.breaksPassed + afterId else it.breaksPassed - afterId) })
    }

    private val today get() = Math.floorDiv(System.currentTimeMillis() + java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()), 86_400_000L)
    val thisYear get() = dev.nitrate.core.effects.Day.fromEpochDay(today).year
    /** How long ago the first title came round, for a schedule from this year; null: on 8 March of its year. */
    var starts: Int? = null

    init { base.companionFeatures += dev.nitrate.core.playlists.BroadcastSchedule.FEATURE }

    override suspend fun broadcastSchedule(titleId: String, startYear: Int): dev.nitrate.core.playlists.BroadcastSchedule {
        // Only the release orders and the series suit, as on a real server.
        if (titleId == "booth-chrono" || titleId == "booth-timeline") return dev.nitrate.core.playlists.BroadcastSchedule(titleId, startYear, emptyList(), suits = false)
        val first = starts?.takeIf { startYear == thisYear }?.let { today - it } ?: dev.nitrate.core.effects.Day(startYear, 3, 8).epochDay
        val items = lists.firstOrNull { it.first == titleId }?.third ?: series
        return dev.nitrate.core.playlists.BroadcastSchedule(titleId, startYear, items.mapIndexed { i, e -> dev.nitrate.core.playlists.BroadcastPart(e.id, first + i * 7L) })
    }

    override suspend fun titleItems(titleId: String) = playlistItems(titleId)
    override suspend fun playlistItems(playlistId: String) = (lists + copies).first { it.first == playlistId }.third
    override suspend fun getItem(itemId: String) = if (itemId == library.id) library else (lists + copies).firstOrNull { it.first == itemId }?.let { MediaItem(it.first, it.second, ItemKind.PLAYLIST) } ?: base.getItem(itemId)
    override fun imageUrl(item: MediaItem, kind: ImageKind, maxHeight: Int) = base.imageUrl(item.copy(id = art(item.id)), kind, maxHeight)
    override fun backdropUrl(item: MediaItem) = base.backdropUrl(item.copy(id = art(item.id)))
    override fun backdropUrl(item: MediaItem, maxWidth: Int) = backdropUrl(item)

}

/** The title picker's Playlists: long names that differ only at their end, each with a square picture that carries its name edge to edge. */
class SquarePlaylistsServer(private val base: FakeServer = FakeServer()) : MediaServer by base {
    private val lists = listOf("Booth Saga", "Midnight Carnival", "Projectionist Files")
        .flatMap { listOf("$it Chronological Order", "$it Release Order") }
        .mapIndexed { i, name -> MediaItem("square$i", name, ItemKind.PLAYLIST) }

    override suspend fun queryPage(query: dev.nitrate.core.pages.ItemQuery, startIndex: Int, limit: Int) =
        if (ItemKind.PLAYLIST in query.types) lists.drop(startIndex).take(limit) to lists.size else base.queryPage(query, startIndex, limit)
    override fun imageUrl(item: MediaItem, kind: ImageKind, maxHeight: Int) =
        // As a real server: no address for a title made up from its id and name (its image tag isn't known).
        if (item.id.startsWith("square")) (if (item.kind == ItemKind.PLAYLIST) base.imageUrl(item.copy(id = "square"), kind, maxHeight) else null) else base.imageUrl(item, kind, maxHeight)
    override suspend fun getItem(itemId: String) = lists.firstOrNull { it.id == itemId } ?: base.getItem(itemId)
    override suspend fun cardsFor(ids: List<String>) = ids.mapNotNull { runCatching { getItem(it) }.getOrNull() }
    override suspend fun titleItems(titleId: String) = playlistItems(titleId)
    override suspend fun playlistItems(playlistId: String) =
        if (playlistId.startsWith("square")) listOf("m1", "m2").map { MediaItem(it, "Film $it", ItemKind.MOVIE, runtimeMs = 6_000_000) } else base.playlistItems(playlistId)

    init {
        // A group on two of them, beside the ones on a show.
        base.companionFeatures += listOf("grouprecord", "groupwatch")
        val will = listOf(dev.nitrate.core.writing.UserRef("will", "Will"))
        val titles = lists.take(2).map { dev.nitrate.core.partners.GroupTitle(it.id, it.name) }
        base.partnerInfo = base.partnerInfo.copy(
            groups = listOf(dev.nitrate.core.partners.WatchGroup("g0", titles[0].id, titles[0].name, will, 0, ownRecord = emptySet(), titleList = titles)) + base.partnerInfo.groups,
        )
    }
}
