package dev.raven.core.playlists

import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.partners.Viewing
import dev.raven.core.partners.WatchlistTabs
import dev.raven.core.rows.ContinueAndNext
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.words.Words
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Watchlists: each title's own place on each list, their names above Continue Watching, and the page's pill. */
class WatchlistsTest {
    private val show = WatchlistTitle("show", ItemKind.SERIES, "Cartoons")
    private val order = WatchlistTitle("order", ItemKind.PLAYLIST, "Star Atlas in story order")
    private val set = WatchlistTitle("set", ItemKind.BOX_SET, "Films")
    private val mornings = Watchlist("mornings1", "Saturday mornings", listOf(show, order))
    private val evenings = Watchlist("evenings1", "Evenings", listOf(show, set))
    private val episodes = (1..4).map { MediaItem("e$it", "Episode $it", ItemKind.EPISODE, seriesId = "show", seasonId = "s1", seasonNumber = 1, indexNumber = it) }
    private fun key(w: Words) = w.key

    @Test fun aRunSaysItsTitleItsListAndWhatItIs() {
        val a = mornings.run(show)
        assertEquals("show" to "mornings1", PlaylistRuns.playlist(a) to PlaylistRuns.listOf(a))
        assertTrue(a != evenings.run(show), "a place of its own on each list")
        assertTrue(PlaylistRuns.isTitle(a) && PlaylistRuns.isApart(a) && !PlaylistRuns.isPlaylist(a))
        assertTrue(PlaylistRuns.isPlaylist(mornings.run(order)) && !PlaylistRuns.isTitle(mornings.run(order)))
        assertTrue(PlaylistRuns.isCollection(evenings.run(set)) && !PlaylistRuns.isPlaylist(evenings.run(set)))
        assertEquals("order", PlaylistRuns.playlist(mornings.run(order)))
        listOf(a, mornings.run(order), evenings.run(set)).forEach { assertEquals(it, PlaylistRuns.fromListKey(PlaylistRuns.playlist(it), PlaylistRuns.listKey(it)!!)) }
        assertNull(PlaylistRuns.listOf(PlaylistRuns.rewatch("show")))
        // Something similar opened from the show's page isn't part of it; anything in a playlist is.
        assertFalse(PlaylistRuns.carries(a, MediaItem("m", "Other", ItemKind.MOVIE)))
        assertTrue(PlaylistRuns.carries(a, episodes[0]) && PlaylistRuns.carries(mornings.run(order), MediaItem("m", "Other", ItemKind.MOVIE)))
    }

    @Test fun startsWhereAskedAndCarriesOnPastWhatWasSkipped() {
        val run = mornings.run(show)
        val third = Watchlists.start(run, episodes, "e3", 5, resumeMs = 60_000)
        assertEquals(setOf("e1", "e2") to mapOf("e3" to 60_000L), third.watched to third.resume)
        assertEquals("e3", Watchlists.next(third, episodes)?.id)
        val first = Watchlists.start(run, episodes, null, 5)
        assertEquals("e1", Watchlists.next(first, episodes)?.id)
        // The last one watched out of turn: it goes back for the ones before it.
        assertEquals("e1", Watchlists.next(first.copy(watched = setOf("e4"), lastId = "e4"), episodes)?.id)
        val all = first.copy(watched = episodes.map { it.id }.toSet(), lastId = "e4")
        assertNull(Watchlists.next(all, episodes))
        assertEquals("watchlist_finished", key(Watchlists.place(all, episodes)))
        assertEquals("watchlist_place_episode", key(Watchlists.place(third, episodes)))
        assertEquals(listOf<Any?>(3, 4), Watchlists.place(third.copy(playlistId = mornings.run(order)), episodes).args)
    }

    @Test fun asksWhereToStartOnlyPartWay() {
        fun seen(n: Int) = episodes.mapIndexed { i, e -> if (i < n) e.copy(user = e.user.copy(played = true)) else e }
        assertFalse(Watchlists.asksWhere(seen(0)) || Watchlists.asksWhere(seen(4)))
        assertTrue(Watchlists.asksWhere(seen(1)))
        assertTrue(Watchlists.asksWhere(listOf(MediaItem("m", "Film", ItemKind.MOVIE).let { it.copy(user = it.user.copy(positionMs = 9_000)) })))
    }

    @Test fun choosesBySeasonOnlyWithSeveral() {
        assertEquals(1, Watchlists.parts(episodes).size)
        val two = Watchlists.parts(episodes + episodes[0].copy(id = "s2", seasonNumber = 2) + episodes[0].copy(id = "sp", seasonNumber = 0))
        assertEquals(listOf(1, 4, 1), two.map { it.second.size }, "specials, one, two")
        assertEquals(1, Watchlists.parts(episodes + MediaItem("m", "Film", ItemKind.MOVIE)).size)
    }

    @Test fun anEpisodesPagePutsItsShowOnAList() {
        assertEquals("show", Watchlists.titleOf(episodes[0].copy(seriesName = "Cartoons"))?.id)
        assertNull(Watchlists.titleOf(MediaItem("a", "Song", ItemKind.AUDIO)))
        assertEquals(listOf(mornings.id, evenings.id), Watchlists.holding(listOf(mornings, evenings), episodes[0]).map { it.first.id })
        assertEquals(mornings, Watchlists.added(mornings, show))
        assertFalse(Watchlists.removed(mornings, "show").holds("show"))
        assertNull(Watchlists.named("   "))
        assertTrue(Regex("[a-z0-9]{1,60}").matches(Watchlists.newId()), "as the Companion takes")
    }

    private fun card(id: String, run: String?) = MediaItem(id, id, ItemKind.EPISODE, playlistId = run, playlistCard = run != null)

    @Test fun homeShowsOneNamesCardsAtATime() {
        val row = MediaRow(ContinueAndNext.KEY, Words.plain("Continue"), listOf(card("own", null), card("p", "aplaylist"), card("e2", mornings.run(show)), card("e9", evenings.run(show))), RowDisplay())
        val tabs = WatchlistTabs.of(row, listOf(mornings, evenings))
        assertEquals(listOf(WatchlistTabs.OWN, mornings.id, evenings.id), tabs.map { it.id })
        fun shown(chosen: String?) = WatchlistTabs.only(row, tabs, chosen).items.map { it.id }
        assertEquals(listOf("own", "p"), shown(null))
        assertEquals(listOf("own", "p"), shown(WatchlistTabs.OWN))
        assertEquals(listOf("e9"), shown(evenings.id))
        // No lists: no names, and the row as it was.
        val plain = row.copy(items = row.items.take(2))
        assertTrue(WatchlistTabs.of(plain, listOf(mornings)).isEmpty())
        assertEquals(plain, WatchlistTabs.only(plain, emptyList(), mornings.id))
        // A list just deleted: its cards aren't left among the user's own.
        assertEquals(listOf("own", "p"), WatchlistTabs.only(row, emptyList(), null).items.map { it.id })
    }

    @Test fun thePillListsIndividualThenEachList() {
        val ways = Viewing.choices(emptyList(), lists = listOf(mornings.run(show) to mornings.name, evenings.run(show) to evenings.name))
        assertEquals(listOf(null, mornings.run(show), evenings.run(show)), ways.map { it.list })
        assertEquals(ways[0], Viewing.current(ways, null))
        assertEquals(ways[2], Viewing.current(ways, null, list = evenings.run(show)))
        assertTrue(Viewing.choices(emptyList()).isEmpty())
    }
}
