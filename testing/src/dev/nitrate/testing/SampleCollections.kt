package dev.nitrate.testing

import dev.nitrate.core.MediaServer
import dev.nitrate.core.collections.CollectionDetail
import dev.nitrate.core.collections.CollectionSection
import dev.nitrate.core.collections.CollectionShelf
import dev.nitrate.core.collections.NamedTitles
import dev.nitrate.core.collections.ShelfCollection
import dev.nitrate.core.details.CollectionPages
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState

/** A server with the Companion's collections: a franchise of films and shows part way through, film series, a list, a smart one and one made by hand. */
class CollectionsServer(val base: FakeServer = FakeServer(), private val watched: Boolean = true) : MediaServer by base {
    val library = MediaItem("lib-boxsets", "Collections", ItemKind.LIBRARY, collection = CollectionKind.BOX_SETS)

    private fun film(id: String, name: String, year: Int, played: Boolean = false, at: Long? = null) =
        MediaItem(id, name, ItemKind.MOVIE, productionYear = year, runtimeMs = 7_200_000, user = UserState(played = played && watched, lastPlayedMs = at.takeIf { watched }))

    private val show = MediaItem("series-1", "The Night Reel", ItemKind.SERIES, productionYear = 2021,
        user = if (watched) UserState(playedPercentage = 40.0, unplayedCount = 9, lastPlayedMs = 900) else UserState())
    private val booth = listOf(
        film("booth1", "The Booth", 1977, true, 100), film("booth2", "The Booth Strikes Back", 1980, true, 200), film("booth3", "Return to the Booth", 1983, true, 300),
        film("booth4", "First Projection", 1999, true, 400), film("booth5", "The Last Reel", 2017, true, 500), show,
        film("booth6", "Rise of the Lamp House", 2022), MediaItem("series-2", "Cue Dots", ItemKind.SERIES, productionYear = 2023),
    )
    private val missing = MediaItem("Q9", "Changeover: A Booth Story", ItemKind.MOVIE, productionYear = 2018, isMissing = true)
    private val names = listOf("Silver Screen", "Gate Weave", "Persistence", "Safety Film", "Dye Transfer", "Reel Trouble", "Lamp House", "Flicker")

    private fun set(id: String, name: String, section: CollectionSection, titles: List<MediaItem>, missing: Int = 0) =
        ShelfCollection(MediaItem(id, name, ItemKind.BOX_SET), CollectionPages.inOrder(titles), section, missing)

    /** Changed by a test: what the server says from then on. */
    var sets = listOf(
        set("c-booth", "The Booth", CollectionSection.FRANCHISE, booth, 1),
        set("c-wide", "Widescreen World", CollectionSection.FRANCHISE, (1..11).map { film("wide$it", "Widescreen $it", 2000 + it, it <= 5, 50L + it) }),
        set("c-cinema", "Cinema of Tomorrow", CollectionSection.FRANCHISE, (1..9).map { film("cin$it", "Tomorrow $it", 1968 + it) }),
    ) + names.mapIndexed { i, n -> set("c-s$i", n, CollectionSection.SERIES, (1..(i % 4 + 2)).map { film("s$i-$it", "$n $it", 1990 + i + it * 2, i == 1 && it == 1, 20) }) } + listOf(
        set("c-lumen", "Lumen Pictures", CollectionSection.LIST, (1..6).map { film("lu$it", "Lumen $it", 2010 + it) }),
        set("c-fresh", "Recently restored", CollectionSection.SMART, (1..4).map { film("fr$it", "Restored $it", 1950 + it) }),
        set("c-rain", "Rainy days", CollectionSection.OWN, (1..3).map { film("ra$it", "Rain $it", 2005 + it, true, 10L) }),
    )

    private fun art(id: String) = listOf("m1", "series-1", "m2", "m3", "m4")[when (id) { "c-booth", "booth1" -> 0; "series-1" -> 1; else -> 1 + (id.sumOf { it.code }) % 4 }]
    private fun base(item: MediaItem) = if (item.kind == ItemKind.LIBRARY || item.kind == ItemKind.EPISODE) item else item.copy(id = art(item.id))
    override fun imageUrl(item: MediaItem, kind: ImageKind, maxHeight: Int): String? = base.imageUrl(base(item), kind, maxHeight)
    override fun backdropUrl(item: MediaItem): String? = base.backdropUrl(base(item))
    override fun backdropUrls(item: MediaItem) = listOfNotNull(backdropUrl(item))
    override suspend fun views() = base.views() + library
    override suspend fun getItem(id: String): MediaItem = if (id == library.id) library else sets.firstOrNull { it.id == id }?.item ?: sets.flatMap { it.titles }.firstOrNull { it.id == id } ?: base.getItem(id)
    override suspend fun collections() = sets.map { it.item }
    override suspend fun collectionItems(collectionId: String) = sets.firstOrNull { it.id == collectionId }?.titles ?: base.collectionItems(collectionId)
    override suspend fun collectionShelf() = CollectionShelf(sets, detailed = true)
    override suspend fun collectionDetail(collectionId: String) = sets.firstOrNull { it.id == collectionId }?.let { s ->
        if (s.id != "c-booth") CollectionDetail(s.section)
        else CollectionDetail(
            s.section, listOf(missing), listOf(NamedTitles("The Reel Saga", booth.take(5).map { it.id })),
            listOf(NamedTitles("Story", listOf("booth4", "booth5", "Q9", "series-1") + booth.take(3).map { it.id })),
        )
    }
}
