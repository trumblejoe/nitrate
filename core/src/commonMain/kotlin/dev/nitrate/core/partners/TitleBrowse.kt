package dev.nitrate.core.partners

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.Browse
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.ItemQuery
import dev.nitrate.core.pages.LibraryOrder
import dev.nitrate.core.pages.MenuStops
import dev.nitrate.core.pages.QuerySort

/**
 * The watch-together title picker's Browse (both apps): the user's own libraries that hold shows or
 * films, in their order and without the hidden ones, then Playlists and Collections; one opened
 * lists its titles A–Z (with a jump by letter) or Recently added, a page at a time through the
 * server's item queries. Nothing is asked for until a place is opened.
 */
object TitleBrowse {
    /** A place to browse: a library ([libraryId]), or every playlist or collection (no library). */
    data class Place(val id: String, val name: Words, val libraryId: String?, val kinds: List<ItemKind>)

    enum class Order(val label: Words) { NAME(words("browse_order_name")), ADDED(words("browse_order_added")) }

    const val PLAYLISTS = "playlists"
    const val COLLECTIONS = "collections"

    /** Titles asked for at a time: four rows of the TV's seven posters. */
    const val PAGE = 28

    /** The letters to jump to ("#": numbers and symbols, the start of the list). */
    val LETTERS: List<String> = Browse.LETTERS

    /**
     * The places offered, from the device's kept library list: shows, films and mixed libraries,
     * the server's Playlists and Collections where it lists them (so the user's order and hiding
     * cover them too), in [order] (null: the server's) without [hidden]; Playlists and Collections
     * the server doesn't list come last.
     */
    fun places(libraries: List<MediaItem>, order: List<String>?, hidden: Set<String>): List<Place> {
        val shown = LibraryOrder.shown(libraries, order, hidden) { it.id }.mapNotNull(::placeOf)
        val listed = libraries.mapNotNull { placeOf(it)?.id }.toSet()
        return shown +
            listOfNotNull(
                Place(PLAYLISTS, words("browse_place_playlists"), null, listOf(ItemKind.PLAYLIST)).takeIf { PLAYLISTS !in listed },
                Place(COLLECTIONS, words("browse_place_collections"), null, listOf(ItemKind.BOX_SET)).takeIf { COLLECTIONS !in listed },
            )
    }

    private fun placeOf(library: MediaItem): Place? = when (library.collection) {
        CollectionKind.MOVIES -> Place(library.id, Words.plain(library.name), library.id, listOf(ItemKind.MOVIE))
        CollectionKind.TV_SHOWS -> Place(library.id, Words.plain(library.name), library.id, listOf(ItemKind.SERIES))
        CollectionKind.MIXED, null -> Place(library.id, Words.plain(library.name), library.id, listOf(ItemKind.SERIES, ItemKind.MOVIE))
        CollectionKind.PLAYLISTS -> Place(PLAYLISTS, words("browse_place_playlists"), null, listOf(ItemKind.PLAYLIST))
        CollectionKind.BOX_SETS -> Place(COLLECTIONS, words("browse_place_collections"), null, listOf(ItemKind.BOX_SET))
        else -> null
    }

    /**
     * The library order and hidden libraries this device shows: the phone's Library page's own
     * ([DisplayPrefs.mobileLibraryOrder]), or on the TV the menu's (its library stops in order, the
     * More page's after them; hidden stops left out).
     */
    fun libraryOrder(prefs: DisplayPrefs, tv: Boolean): Pair<List<String>?, Set<String>> {
        if (!tv) return prefs.mobileLibraryOrder to prefs.mobileHiddenLibraries
        fun ids(stops: List<String>?) = stops.orEmpty().filter { it.startsWith(LIBRARY) }.map { it.removePrefix(LIBRARY) }
        val order = if (prefs.tvMenuStops == null && prefs.tvMoreStops == null) null else (ids(prefs.tvMenuStops) + ids(prefs.tvMoreStops)).distinct()
        return order to ids(prefs.tvHiddenStops.toList()).toSet()
    }

    private val LIBRARY = MenuStops.library("")

    /** The query for [place]'s titles in [order], from [letter] on (A–Z only; "#" or null: from the start). */
    fun query(place: Place, order: Order, letter: String? = null): ItemQuery = when (order) {
        Order.NAME -> ItemQuery(
            libraryId = place.libraryId, types = place.kinds, sort = QuerySort.NAME, descending = false, limit = PAGE,
            nameFrom = letter?.takeIf { it != "#" },
        )
        Order.ADDED -> ItemQuery(libraryId = place.libraryId, types = place.kinds, sort = QuerySort.DATE_ADDED, descending = true, limit = PAGE)
    }

    /**
     * What's loaded of a place's list: the titles shown (the server leaves out titles locked on this
     * device, so a page can come back shorter than asked), where the next page starts on the server
     * ([next]: pages are counted as asked), and the server's [total] (from the first page). [more]
     * while the server has titles not yet asked for.
     */
    data class Pages(val items: List<MediaItem> = emptyList(), val next: Int = 0, val total: Int? = null) {
        val more: Boolean get() = total == null || next < total

        /**
         * With the next page added: [page] is what came back for [asked] titles, [total] the server's
         * count where it gave one; without a count, a short page is the end.
         */
        fun plus(page: List<MediaItem>, asked: Int, total: Int?): Pages {
            val count = total ?: this.total
            val next = next + asked
            return Pages(
                items = (items + page).distinctBy { it.id },
                next = next,
                total = count ?: if (page.size < asked) next else null,
            )
        }
    }
}
