package dev.nitrate.core.partners

import dev.nitrate.core.words.english
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.QuerySort
import org.junit.Assert.assertEquals
import dev.nitrate.core.words.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The watch-together title picker's Browse: which places, in what order, and the queries and pages behind them. */
class TitleBrowseTest {
    private fun lib(id: String, kind: CollectionKind?) = MediaItem(id, id.replaceFirstChar(Char::uppercase), ItemKind.LIBRARY, collection = kind)
    private val films = lib("films", CollectionKind.MOVIES)
    private val shows = lib("shows", CollectionKind.TV_SHOWS)
    private val music = lib("music", CollectionKind.MUSIC)
    private val mixed = lib("mixed", null)
    private val sets = lib("sets", CollectionKind.BOX_SETS)
    private val lists = lib("lists", CollectionKind.PLAYLISTS)

    @Test fun onlyShowsAndFilmsLibrariesThenPlaylistsAndCollections() {
        val places = TitleBrowse.places(listOf(films, music, shows, mixed), null, emptySet())
        assertEquals(listOf("films", "shows", "mixed", TitleBrowse.PLAYLISTS, TitleBrowse.COLLECTIONS), places.map { it.id })
        assertEquals(listOf(ItemKind.MOVIE), places[0].kinds)
        assertEquals(listOf(ItemKind.SERIES), places[1].kinds)
        assertEquals(listOf(ItemKind.SERIES, ItemKind.MOVIE), places[2].kinds)
        assertNull("every playlist, not one library's", places[3].libraryId)
        assertEquals(listOf(ItemKind.BOX_SET), places[4].kinds)
    }

    @Test fun theUsersOrderAndHidingAreKeptPlaylistsAndCollectionsIncluded() {
        val all = listOf(films, shows, sets, lists)
        val places = TitleBrowse.places(all, listOf("lists", "shows"), hidden = setOf("films", "sets"))
        // Arranged ones first, the rest in the server's order; hidden ones (Collections too) left out and not added back.
        assertEquals(listOf(TitleBrowse.PLAYLISTS, "shows"), places.map { it.id })
        assertEquals("Playlists", places[0].name?.english())
    }

    @Test fun theTvUsesTheMenusLibraryStopsAndThePhoneItsLibraryPage() {
        val prefs = DisplayPrefs(
            tvMenuStops = listOf("home", "library:shows", "search"), tvMoreStops = listOf("library:films"),
            tvHiddenStops = setOf("library:sets", "tonight"),
            mobileLibraryOrder = listOf("films", "shows"), mobileHiddenLibraries = setOf("lists"),
        )
        assertEquals(listOf("shows", "films") to setOf("sets"), TitleBrowse.libraryOrder(prefs, tv = true))
        assertEquals(listOf("films", "shows") to setOf("lists"), TitleBrowse.libraryOrder(prefs, tv = false))
        assertEquals(null to emptySet<String>(), TitleBrowse.libraryOrder(DisplayPrefs(), tv = true))
    }

    @Test fun queriesGoByNameFromALetterOrNewestFirst() {
        val place = TitleBrowse.places(listOf(shows), null, emptySet()).first()
        val az = TitleBrowse.query(place, TitleBrowse.Order.NAME)
        assertEquals("shows", az.libraryId)
        assertEquals(QuerySort.NAME, az.sort)
        assertFalse(az.descending)
        assertNull(az.nameFrom)
        assertEquals("D", TitleBrowse.query(place, TitleBrowse.Order.NAME, "D").nameFrom)
        assertNull("# is the start of the list", TitleBrowse.query(place, TitleBrowse.Order.NAME, "#").nameFrom)
        val added = TitleBrowse.query(place, TitleBrowse.Order.ADDED, "D")
        assertEquals(QuerySort.DATE_ADDED, added.sort)
        assertTrue(added.descending)
        assertNull("no letters when newest first", added.nameFrom)
        assertEquals(listOf(ItemKind.SERIES), added.types)
    }

    @Test fun pagesAreCountedAsAskedSoLockedTitlesLeftOutDontShiftTheNext() {
        fun items(from: Int, n: Int) = (from until from + n).map { MediaItem("t$it", "T$it", ItemKind.MOVIE) }
        var p = TitleBrowse.Pages()
        assertTrue("nothing asked yet", p.more)
        // A page with two of it locked here: the next page still starts after all 28 asked.
        p = p.plus(items(0, 26), asked = TitleBrowse.PAGE, total = 60)
        assertEquals(26, p.items.size)
        assertEquals(28, p.next)
        assertTrue("a short page isn't the end while the count says more", p.more)
        p = p.plus(items(28, 28), asked = TitleBrowse.PAGE, total = null)
        assertEquals(60, p.total)
        assertTrue(p.more)
        p = p.plus(items(56, 4), asked = TitleBrowse.PAGE, total = null)
        assertFalse("past the count", p.more)
    }

    @Test fun withoutACountAShortPageIsTheEnd() {
        val p = TitleBrowse.Pages().plus(listOf(MediaItem("a", "A", ItemKind.MOVIE)), asked = TitleBrowse.PAGE, total = null)
        assertFalse(p.more)
        assertTrue(TitleBrowse.Pages().plus(List(TitleBrowse.PAGE) { MediaItem("t$it", "T", ItemKind.MOVIE) }, TitleBrowse.PAGE, null).more)
    }
}
