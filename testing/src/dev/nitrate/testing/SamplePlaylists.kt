package dev.nitrate.testing

import dev.nitrate.core.LibrarySort
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem

/** A server whose playlists are mostly versions of one another: a saga in three orders, a series in two, and three on their own. */
class PlaylistsServer(private val base: FakeServer = FakeServer()) : MediaServer by base {
    val library = MediaItem("lib-playlists", "Playlists", ItemKind.LIBRARY, collection = CollectionKind.PLAYLISTS)
    private val saga = (1..12).map { MediaItem("saga$it", "Booth $it", ItemKind.MOVIE, runtimeMs = 7_200_000, premiereDateMs = it * 86_400_000L) }
    private val series = (1..10).map { MediaItem("reel$it", "Night Reel $it", ItemKind.EPISODE, seriesId = "series-1", seriesName = "Night Reel", seasonNumber = 1, indexNumber = it, runtimeMs = 2_700_000, premiereDateMs = it * 86_400_000L) }
    private val films = listOf("m1", "m2", "m3", "m4").map { MediaItem(it, "Film $it", ItemKind.MOVIE, runtimeMs = 6_000_000) }
    private val lists = listOf(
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

    /** Marks made in groups, as asked. */
    val marked get() = base.groupMarks.toList()

    /** Breaks passed for a whole group, as asked. */
    val passed = mutableListOf<String>()
    override suspend fun passGroupBreak(groupId: String, afterId: String, passed: Boolean) {
        this.passed += "$groupId $afterId $passed"
        base.partnerInfo = base.partnerInfo.copy(groups = base.partnerInfo.groups.map { if (it.id != groupId) it else it.copy(breaksPassed = if (passed) it.breaksPassed + afterId else it.breaksPassed - afterId) })
    }

    override suspend fun playlistItems(playlistId: String) = lists.first { it.first == playlistId }.third
    override suspend fun getItem(itemId: String) = if (itemId == library.id) library else lists.firstOrNull { it.first == itemId }?.let { MediaItem(it.first, it.second, ItemKind.PLAYLIST) } ?: base.getItem(itemId)
    override fun imageUrl(item: MediaItem, kind: ImageKind, maxHeight: Int) = base.imageUrl(item.copy(id = art(item.id)), kind, maxHeight)
    override fun backdropUrl(item: MediaItem) = base.backdropUrl(item.copy(id = art(item.id)))
    override fun backdropUrl(item: MediaItem, maxWidth: Int) = backdropUrl(item)
}
