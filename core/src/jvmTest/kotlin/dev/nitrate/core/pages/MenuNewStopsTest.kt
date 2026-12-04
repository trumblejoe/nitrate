package dev.nitrate.core.pages

import kotlin.test.Test
import kotlin.test.assertEquals

/** Stops new since the menu was arranged go where they would by default; ones hidden on purpose stay hidden. */
class MenuNewStopsTest {
    private val playlists = MenuStops.library("lib-playlists")
    private val movies = MenuStops.library("lib-movies")
    private val films2 = MenuStops.library("lib-films2")
    private val available = setOf(MenuStops.SEARCH, MenuStops.HOME, movies, playlists, films2, MenuStops.COMICS, MenuStops.SETTINGS)
    private val defaults = listOf(MenuStops.SEARCH, MenuStops.HOME, movies, playlists, films2, MenuStops.SETTINGS)
    private val moreDefaults = listOf(playlists, MenuStops.COMICS)
    private fun unplaced(menu: List<String?>?, more: List<String>?, hidden: Set<String> = emptySet()) =
        MenuLayout.unplaced(menu, more, defaults, moreDefaults, available, emptyList(), hidden) { it in moreDefaults }

    @Test fun nothingNewUntilArranged() = assertEquals(emptyList<String>() to emptyList(), unplaced(null, null))

    @Test fun aNewPlaylistsLibraryGoesToMoreANewLibraryToTheMenu() {
        val (toMore, toMenu) = unplaced(listOf(MenuStops.SEARCH, MenuStops.HOME, movies, MenuStops.SETTINGS), listOf(MenuStops.COMICS))
        assertEquals(listOf(playlists), toMore)
        assertEquals(listOf(films2), toMenu)
    }

    @Test fun hiddenOnPurposeStaysHidden() {
        val (toMore, toMenu) = unplaced(listOf(MenuStops.SEARCH, MenuStops.HOME, movies, MenuStops.SETTINGS), listOf(MenuStops.COMICS), hidden = setOf(playlists, films2))
        assertEquals(emptyList(), toMore)
        assertEquals(emptyList(), toMenu)
    }

    @Test fun hidingRemembersItAndShowingForgets() {
        val prefs = DisplayPrefs(tvMenuStops = listOf(MenuStops.SEARCH, MenuStops.HOME, movies, MenuStops.SETTINGS))
        val hid = MenuLayout.setPlace(prefs, movies, StopPlace.HIDDEN, prefs.tvMenuStops!!.filterNotNull(), emptyList())
        assertEquals(setOf(movies), hid.tvHiddenStops)
        val back = MenuLayout.setPlace(hid, movies, StopPlace.MENU, hid.tvMenuStops!!.filterNotNull(), emptyList())
        assertEquals(emptySet(), back.tvHiddenStops)
    }
}
