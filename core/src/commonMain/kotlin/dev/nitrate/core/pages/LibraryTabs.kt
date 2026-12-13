package dev.nitrate.core.pages

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.core.rows.RowDisplay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.serialization.Serializable

/** The kinds of tab a library page can have. [OWN] is a page of rows the user builds. */
@Serializable
enum class LibraryTabKind(val label: Words, val detail: Words) {
    RECOMMENDED(words("ltab_recommended"), words("ltab_library_s_suggested_rows")),
    ALL(words("ltab_all"), words("ltab_every_title_sort_filters")),
    GENRES(words("ltab_genres"), words("ltab_row_each_genre")),
    COLLECTIONS(words("ltab_collections"), words("ltab_box_sets_grid")),
    UNWATCHED(words("ltab_unwatched"), words("ltab_every_title_you_have")),
    STUDIOS(words("ltab_studios"), words("ltab_row_each_studio")),
    DECADES(words("ltab_decades"), words("ltab_row_each_decade")),
    OWN(words("ltab_your_tab"), words("ltab_page_rows_you_build")),
    /** Music libraries only: the user's music playlists, as a grid. */
    PLAYLISTS(words("ltab_playlists"), words("ltab_your_music_playlists_grid")),
}

/** One tab on a library page: a built-in kind, or the user's own (with its own rows). */
@Serializable
data class LibraryTab(val id: String, val kind: LibraryTabKind, val title: String? = null, val hidden: Boolean = false) {
    val label: Words get() = title?.takeIf { it.isNotBlank() }?.let { Words.plain(it) } ?: kind.label
}

object LibraryTabs {
    /** Built-in kinds a library offers: Recommended only for films and shows, Playlists only for music. */
    fun builtIn(hasRecommended: Boolean, music: Boolean = false): List<LibraryTabKind> =
        LibraryTabKind.entries.filter {
            it != LibraryTabKind.OWN && (hasRecommended || it != LibraryTabKind.RECOMMENDED) && (music || it != LibraryTabKind.PLAYLISTS)
        }

    /** Shown at first: Recommended (where there is one) and All; the rest are there to switch on. */
    private val shownByDefault = setOf(LibraryTabKind.RECOMMENDED, LibraryTabKind.ALL)

    /**
     * The tabs in the user's order, hidden ones included: what was saved, then any built-in kind it
     * doesn't mention yet (new in an update, or never arranged), hidden unless it's shown by default.
     */
    fun resolve(saved: List<LibraryTab>, hasRecommended: Boolean, music: Boolean = false): List<LibraryTab> {
        val offered = builtIn(hasRecommended, music)
        val kept = saved.filter { it.kind == LibraryTabKind.OWN || it.kind in offered }
        // A music library's Playlists tab shows from the start (also added to orders saved before it).
        val missing = offered.filter { kind -> kept.none { it.kind == kind } }
            .map { LibraryTab(it.name.lowercase(), it, hidden = it !in shownByDefault && it != LibraryTabKind.PLAYLISTS) }
        return kept + missing
    }

    /** The tabs the page shows, in order; at least one (All) whatever was hidden. */
    fun shown(tabs: List<LibraryTab>): List<LibraryTab> =
        tabs.filterNot { it.hidden }.ifEmpty { tabs.filter { it.kind == LibraryTabKind.ALL }.ifEmpty { listOf(LibraryTab("all", LibraryTabKind.ALL)) } }

    /** What a tab's rows (and their looks) are saved against. Recommended keeps the library's own key. */
    fun pageKey(libraryId: String, tab: LibraryTab): String =
        if (tab.kind == LibraryTabKind.RECOMMENDED) PageKeys.library(libraryId) else "${PageKeys.library(libraryId)}/tab/${tab.id}"

    /** A new tab of the user's own, with an id not used yet. */
    fun newOwn(existing: List<LibraryTab>, title: String): LibraryTab {
        var n = existing.count { it.kind == LibraryTabKind.OWN } + 1
        while (existing.any { it.id == "own$n" }) n++
        return LibraryTab("own$n", LibraryTabKind.OWN, title)
    }

    fun move(tabs: List<LibraryTab>, id: String, by: Int): List<LibraryTab> {
        val from = tabs.indexOfFirst { it.id == id }
        if (from < 0) return tabs
        val to = (from + by).coerceIn(0, tabs.lastIndex)
        return tabs.toMutableList().apply { add(to, removeAt(from)) }
    }

    // ---- The rows of the built-in row tabs (Genres, Studios, Decades) ----

    /** What a library holds, for its tabs' queries. */
    fun typesFor(collection: dev.nitrate.core.model.CollectionKind?): List<ItemKind> = Browse.typesFor(collection)

    /** One row's query in a genre/studio/decade tab: newest first, as many as a row shows. */
    fun genreQuery(libraryId: String, types: List<ItemKind>, genre: String, limit: Int = dev.nitrate.core.rows.RowTitles.DEFAULT) =
        ItemQuery(libraryId = libraryId, types = types, genres = listOf(genre), sort = QuerySort.DATE_ADDED, descending = true, limit = limit)

    fun studioQuery(libraryId: String, types: List<ItemKind>, studio: String, limit: Int = dev.nitrate.core.rows.RowTitles.DEFAULT) =
        ItemQuery(libraryId = libraryId, types = types, studios = listOf(studio), sort = QuerySort.RELEASE_DATE, descending = true, limit = limit)

    fun decadeQuery(libraryId: String, types: List<ItemKind>, decade: Int, limit: Int = dev.nitrate.core.rows.RowTitles.DEFAULT) =
        ItemQuery(libraryId = libraryId, types = types, yearFrom = decade, yearTo = decade + 9, sort = QuerySort.RATING, descending = true, limit = limit)

    /** Row keys stay stable (row looks are saved against them): the library, the tab kind and the value. */
    fun rowKey(libraryId: String, kind: LibraryTabKind, value: String) = "${PageKeys.library(libraryId)}/${kind.name.lowercase()}/$value"

    /** The rows of a [kind] tab from what the library has, each loaded by [load]; empty rows left out. */
    suspend fun rows(
        libraryId: String,
        kind: LibraryTabKind,
        types: List<ItemKind>,
        genres: suspend () -> List<String>,
        studios: suspend () -> List<String>,
        years: suspend () -> List<Int>,
        load: suspend (ItemQuery) -> List<dev.nitrate.core.model.MediaItem>,
        /** Row keys the page hides: never queried. */
        skip: Set<String> = emptySet(),
        /** How each row could be continued (`MediaServer.moreOfQuery`). */
        more: (ItemQuery) -> dev.nitrate.core.rows.RowMore? = { null },
        /** Titles per row (`rows/RowTitles`). */
        limit: Int = dev.nitrate.core.rows.RowTitles.DEFAULT,
    ): List<MediaRow> = kotlinx.coroutines.coroutineScope {
        val specs: List<Triple<String, Words, ItemQuery>> = when (kind) {
            LibraryTabKind.GENRES -> genres().take(MAX_ROWS).map { Triple(it, Words.plain(it), genreQuery(libraryId, types, it, limit)) }
            LibraryTabKind.STUDIOS -> studios().take(MAX_ROWS).map { Triple(it, Words.plain(it), studioQuery(libraryId, types, it, limit)) }
            LibraryTabKind.DECADES -> Browse.decadesFor(years()).take(MAX_ROWS).map { Triple("${it}s", words("row_decade", it), decadeQuery(libraryId, types, it, limit)) }
            else -> emptyList()
        }
        specs.filterNot { (value, _, _) -> rowKey(libraryId, kind, value) in skip }.map { (value, title, query) ->
            async {
                val items = runCatching { load(query) }.getOrDefault(emptyList())
                MediaRow(rowKey(libraryId, kind, value), title, items, RowDisplay(), more(query))
            }
        }.awaitAll().filter { it.items.isNotEmpty() }
    }

    private const val MAX_ROWS = 30
}
