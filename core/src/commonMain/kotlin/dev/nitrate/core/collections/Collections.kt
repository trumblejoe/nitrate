package dev.nitrate.core.collections

import dev.nitrate.core.details.CollectionPages
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.playlists.PlaylistStatus
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words
import kotlinx.serialization.Serializable

/** The sorts of collection the Collections page tells apart (the Companion says which each is). */
@Serializable
enum class CollectionSection(val label: Words, /** Over one collection's own name. */ val one: Words) {
    /** Films and shows of one story world. */
    FRANCHISE(words("coll_franchises"), words("coll_franchise")),
    /** Films only, one after another (TMDB's collections among them). */
    SERIES(words("coll_series"), words("coll_series_one")),
    LIST(words("coll_lists"), words("coll_list_one")),
    /** Kept by the Companion's rules. */
    SMART(words("coll_smart"), words("coll_smart_one")),
    OWN(words("coll_own"), words("coll_own_one"));

    companion object {
        /** From the Companion's word; one this app doesn't know counts as made by hand. */
        fun of(kind: String): CollectionSection = when (kind) {
            "franchise" -> FRANCHISE
            "series" -> SERIES
            "list" -> LIST
            "smart" -> SMART
            else -> OWN
        }
    }
}

@Serializable
enum class CollectionSort(val label: Words) {
    /** Those being watched first (the last played in front), then the rest by name. */
    UNDER_WAY(words("coll_sort_under_way")),
    NAME(words("coll_sort_name")),
    /** The one with the newest title first. */
    NEWEST(words("coll_sort_newest")),
    SIZE(words("coll_sort_size")),
}

/** How the user has the Collections page and the collections' own pages (display settings, [KEY]). */
@Serializable
data class CollectionsView(
    /** Null: everything. */
    val section: CollectionSection? = null,
    val sort: CollectionSort = CollectionSort.UNDER_WAY,
    /** Whether a franchise's titles the library doesn't have show on its page. */
    val showMissing: Boolean = false,
    /** Collections watched in an order other than release, by id: the order's name. */
    val orders: Map<String, String> = emptyMap(),
) {
    fun ordered(collectionId: String, order: String?): CollectionsView = copy(orders = if (order == null) orders - collectionId else orders + (collectionId to order))

    companion object {
        const val KEY = "collections"
    }
}

/** Titles under a name, by id: a film series inside a franchise, or an order to watch it in. */
@Serializable
data class NamedTitles(val name: String, val titles: List<String>)

/** What a collection's page shows besides what Jellyfin says is in it (from the Companion). */
@Serializable
data class CollectionDetail(
    val section: CollectionSection,
    /** Titles of the franchise the library doesn't have ([MediaItem.isMissing]). */
    val missing: List<MediaItem> = emptyList(),
    val parts: List<NamedTitles> = emptyList(),
    val orders: List<NamedTitles> = emptyList(),
    /** Where the user is in each title, a show's as its episodes add up. */
    val states: Map<String, UserState> = emptyMap(),
) {
    /** [contents] with where the user is in each, a show's episodes counted (Jellyfin's own list doesn't say when one was last played). */
    fun onto(contents: List<MediaItem>): List<MediaItem> = contents.map { t -> states[t.id]?.let { t.copy(user = it.copy(isFavorite = t.user.isFavorite)) } ?: t }

    /** The largest film series inside that [filmId] is in, for "Next in collection"; null when it's in none. */
    fun seriesOf(filmId: String): NamedTitles? = parts.filter { filmId in it.titles }.maxByOrNull { it.titles.size }
}

/** One collection on the page. */
@Serializable
data class ShelfCollection(
    val item: MediaItem,
    /** Its titles in release order; empty where nothing says what it holds (no Companion). */
    val titles: List<MediaItem> = emptyList(),
    val section: CollectionSection = CollectionSection.OWN,
    val missing: Int = 0,
) {
    val id: String get() = item.id
    val status: PlaylistStatus get() = CollectionPages.status(titles)

    /** Being watched: something in it is, or is next after something watched. */
    val underWay: Boolean get() = status.let { it.next != null && (it.resuming || it.watched > 0) }
    val lastPlayedMs: Long? get() = titles.mapNotNull { it.user.lastPlayedMs }.maxOrNull()

    /** "10 films · 4 shows · 1977–2023". */
    val facts: Words? get() = CollectionFacts.line(titles)

    /** "10 of 14" once something in it is watched, else "14 titles"; null when not known. */
    val short: Words? get() = when {
        titles.isEmpty() -> null
        status.watched > 0 || status.resuming -> words("coll_seen_of", status.watched, status.total)
        else -> plural("coll_titles", titles.size, titles.size)
    }
}

/** What the collections' pages say. */
object CollectionFacts {
    /** What Continue starts: a film's name, or "The Mandalorian S2:E3" (an episode's own name can give things away). */
    fun next(item: MediaItem): Words = if (item.kind == ItemKind.EPISODE && item.seriesName != null)
        words("coll_episode", item.seriesName, item.seasonNumber ?: 0, item.indexNumber ?: 0) else Words.plain(item.name)

    /** "Up next: The Mandalorian, season 2, episode 3. 4 titles left to watch." */
    fun upNext(item: MediaItem, left: Int): Words = plural(
        "coll_up_next", left,
        if (item.kind == ItemKind.EPISODE && item.seriesName != null) words("coll_episode_long", item.seriesName, item.seasonNumber ?: 0, item.indexNumber ?: 0) else Words.plain(item.name),
        left,
    )

    /** Under a title: "2016 · Film", "2018 · Not in your library". */
    fun under(item: MediaItem): Words = listOfNotNull(
        item.productionYear?.let { Words.plain("$it") },
        when {
            item.isMissing -> words("coll_missing")
            item.kind == ItemKind.MOVIE -> words("coll_film")
            item.kind == ItemKind.SERIES -> words("coll_show")
            else -> null
        },
    ).joined()

    fun line(titles: List<MediaItem>): Words? {
        val here = titles.filterNot { it.isMissing }
        if (here.isEmpty()) return null
        val films = here.count { it.kind == ItemKind.MOVIE }
        val shows = here.count { it.kind == ItemKind.SERIES }
        val others = here.size - films - shows
        val years = here.mapNotNull { it.productionYear }
        return listOfNotNull(
            films.takeIf { it > 0 }?.let { plural("coll_films", it, it) },
            shows.takeIf { it > 0 }?.let { plural("coll_shows", it, it) },
            // Episodes, music and the like.
            others.takeIf { it > 0 }?.let { if (films + shows == 0) plural("coll_titles", it, it) else plural("coll_others", it, it) },
            years.minOrNull()?.let { from -> years.max().let { to -> if (from == to) Words.plain("$from") else words("coll_years", from, to) } },
        ).joined()
    }
}

/** Every collection, as the page shows them. */
@Serializable
data class CollectionShelf(
    val collections: List<ShelfCollection> = emptyList(),
    /** Whether what each holds is known (the Companion is there): sections, counts and Continue. */
    val detailed: Boolean = false,
) {
    /** With [order] (titles by id) as the order collection [id] is watched in. */
    fun ordered(id: String, order: NamedTitles): CollectionShelf {
        val places = order.titles.withIndex().associate { it.value to it.index }
        return copy(collections = collections.map { c -> if (c.id == id) c.copy(titles = c.titles.sortedBy { places[it.id] ?: Int.MAX_VALUE }) else c })
    }

    /** The Continue row: those being watched, the last played first. */
    val underWay: List<ShelfCollection> get() = collections.filter { it.underWay }.sortedByDescending { it.lastPlayedMs ?: 0 }

    /** The sections there's something in, each with how many; none when they'd all be one. */
    val sections: List<Pair<CollectionSection, Int>> get() =
        if (!detailed) emptyList() else CollectionSection.entries.mapNotNull { s -> collections.count { it.section == s }.takeIf { it > 0 }?.let { s to it } }.takeIf { it.size > 1 }.orEmpty()

    fun shown(section: CollectionSection?, sort: CollectionSort): List<ShelfCollection> {
        // A section that has since emptied shows everything rather than nothing.
        val among = collections.filter { it.section == section }.ifEmpty { collections }
        val byName = among.sortedBy { (it.item.sortName ?: it.item.name).lowercase() }
        return when (sort) {
            CollectionSort.NAME -> byName
            CollectionSort.UNDER_WAY -> underWay.filter { it in among }.let { first -> first + (byName - first.toSet()) }
            CollectionSort.NEWEST -> byName.sortedByDescending { c -> c.titles.maxOfOrNull { it.premiereDateMs ?: Long.MIN_VALUE } ?: Long.MIN_VALUE }
            CollectionSort.SIZE -> byName.sortedByDescending { it.titles.size }
        }
    }
}
