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

    @Test fun aListIsInIndividualsOrderWithNewTitlesLast() {
        fun on(id: String, added: Long, at: Long, partWay: Boolean = false) =
            WatchlistTitle(id, ItemKind.SERIES, id, added) to PlaylistRecord(id, resume = if (partWay) mapOf("e" to 300_000L) else emptyMap(), lastAtMs = at)
        val cards = listOf(
            on("movedLast", added = 95, at = 6), on("added", added = 40, at = 40), on("watchedBefore", added = 1, at = 60), on("watchedLast", added = 2, at = 80),
            on("movedPartWay", added = 90, at = 5, partWay = true), on("partWay", added = 3, at = 50, partWay = true),
        )
        assertEquals(
            listOf("partWay", "movedPartWay", "watchedLast", "watchedBefore", "added", "movedLast"),
            Watchlists.inOrder(cards, { it.second.resume.isNotEmpty() }, { it.first }, { it.second }).map { it.first.id },
        )
        // Started again: not watched since, and its place in the list's own page stays.
        val again = Watchlists.added(Watchlist("l", "L", listOf(cards[3].first.copy(awayMs = 7), cards[1].first)), cards[3].first.copy(addedAtMs = 100))
        assertEquals(listOf("watchedLast" to 100L, "added" to 40L), again.titles.map { it.id to it.addedAtMs })
        assertEquals(7L, again.titles.first().awayMs, "still out of Individual")
    }

    @Test fun listsStandInTheUsersOrderNewOnesLast() {
        fun list(id: String, made: Long, position: Int? = null) = Watchlist(id, id, createdAtMs = made, position = position)
        fun ids(lists: List<Watchlist>) = Watchlists.ordered(lists).map { it.id }
        val lists = listOf(list("c", 3), list("a", 1), list("b", 2))
        assertEquals(listOf("a", "b", "c"), ids(lists), "the oldest first until they're put in an order")
        val moved = Watchlists.moved(lists, "c", -1)
        assertEquals(listOf("a", "c", "b"), ids(moved))
        assertEquals(listOf("a", "c", "b", "new"), ids(moved + list("new", 0)), "a new list goes last")
        assertEquals(listOf("a", "c", "b"), ids(Watchlists.moved(moved, "a", -1)), "never past an end")
        assertEquals(listOf("a", "c", "b"), ids(Watchlists.moved(moved, "gone", 1)))
    }

    @Test fun aHeldNameOffersWhatItCanDo() {
        fun of(list: Boolean, lists: Int, customize: Boolean) = Watchlists.nameActions(list, lists, customize)
        assertEquals(WatchlistNameAction.entries.toList(), of(true, 2, true))
        assertEquals(false, WatchlistNameAction.REORDER in of(true, 1, true), "one list has no order")
        assertEquals(listOf(WatchlistNameAction.NEW, WatchlistNameAction.CUSTOMIZE), of(false, 2, true))
        assertEquals(listOf(WatchlistNameAction.NEW), of(false, 2, false))
    }

    @Test fun aNameSaysInProgressOrUpNextNeverTheTimeLeft() {
        val begun = card("own", null).copy(runtimeMs = 2_400_000, user = dev.raven.core.model.UserState(positionMs = 1_560_000))
        val row = MediaRow(ContinueAndNext.KEY, Words.plain("Continue"), listOf(begun, card("e2", mornings.run(show))), RowDisplay())
        assertEquals(listOf(ContinueAndNext.IN_PROGRESS, dev.raven.core.words.words("partners_tab_next")), WatchlistTabs.of(row, listOf(mornings)).map { it.status })
    }

    @Test fun thePillListsIndividualThenEachList() {
        val ways = Viewing.choices(emptyList(), lists = listOf(mornings.run(show) to mornings.name, evenings.run(show) to evenings.name))
        assertEquals(listOf(null, mornings.run(show), evenings.run(show)), ways.map { it.list })
        assertEquals(ways[0], Viewing.current(ways, null))
        assertEquals(ways[2], Viewing.current(ways, null, list = evenings.run(show)))
        assertTrue(Viewing.choices(emptyList()).isEmpty())
    }

    private fun moved(list: Watchlist, at: Long = 1_000) = Watchlists.away(list, "show", at)

    @Test fun aMovedTitleIsOutOfTheUsersOwnRowUntilTheyWatchItOnTheirOwn() {
        val lists = listOf(moved(mornings), evenings)
        val own = MediaRow(ContinueAndNext.KEY, Words.plain("Continue"), listOf(episodes[2], MediaItem("other", "Film", ItemKind.MOVIE), card("e1", mornings.run(show)), card("p1", "order")), RowDisplay())
        assertEquals(listOf("other", "e1", "p1"), WatchlistTabs.own(own, lists).items.map { it.id }, "the list's own card and the playlist's stay")
        assertEquals(listOf("other", "p1"), WatchlistTabs.only(own, WatchlistTabs.of(own, lists), null, lists).items.map { it.id })
        assertEquals(listOf("e3", "other", "e1"), WatchlistTabs.own(own, listOf(Watchlists.away(mornings, "order", 5))).items.map { it.id }, "a playlist moved")
        assertEquals(own, WatchlistTabs.own(own, listOf(mornings, evenings)), "only added: nothing leaves")
        assertFalse(Watchlists.returned(1_000, null) || Watchlists.returned(1_000, 1_000))
        assertTrue(Watchlists.returned(0, 90_000))
    }

    @Test fun offItsLastListItIsBackInIndividual() {
        val both = listOf(moved(mornings), evenings)
        val still = Watchlists.takenOff(both, mornings.id, "show")
        assertEquals(mapOf("show" to 1_000L), Watchlists.away(still), "still on another: it stays out")
        val evening = still.single { it.id == evenings.id }
        assertTrue(Watchlists.away(Watchlists.takenOff(listOf(evening), evenings.id, "show")).isEmpty())
        assertTrue(Watchlists.away(Watchlists.takenOff(listOf(mornings, evenings), mornings.id, "show")).isEmpty(), "only added: nothing to hand on")
    }

    private fun own(watched: Int, resume: Long = 0) = Watchlists.ownPlace(mornings.run(show), episodes.mapIndexed { i, e -> e.copy(user = e.user.copy(played = i < watched, positionMs = if (i == watched) resume else 0)) }, 7)

    @Test fun saysWhatTakingOneProgressOverAnotherChanges() {
        assertEquals("e2" to setOf("e1"), own(1).lastId to own(1).watched)
        assertEquals(PlaceChanges(2, 0, false), Watchlists.changes(episodes, own(1), own(3)))
        assertEquals(PlaceChanges(0, 2, false), Watchlists.changes(episodes, own(3), own(1)))
        assertEquals(PlaceChanges(0, 0, true), Watchlists.changes(episodes, own(1), own(1, 90_000)))
        assertTrue(Watchlists.changes(episodes, own(2, 60_000), own(2, 60_900)).none)
        assertEquals("watchlist_marks_episodes" to 2, WatchlistWords.changes(PlaceChanges(2, 0, true), ItemKind.SERIES).let { it.key to it.count })
        assertEquals("watchlist_unmarks_titles", WatchlistWords.changes(PlaceChanges(0, 1, false), ItemKind.MOVIE).key)
        assertEquals("watchlist_marks_both", WatchlistWords.changes(PlaceChanges(1, 1, false), ItemKind.SERIES).key)
        assertEquals("watchlist_place_into", Watchlists.placeIn(own(1, 600_000), episodes).key)
        assertEquals("watchlist_place_episode", Watchlists.placeIn(own(1), episodes).key)
    }

    @Test fun offersWhatATitleCanDoWhereItIsShown() {
        fun actions(s: ShownTitle?) = s?.actions
        val all = listOf(WatchlistAction.ADD, WatchlistAction.MOVE, WatchlistAction.REMOVE)
        assertEquals(all.take(2), actions(Watchlists.shownOn(episodes[0], null, false)))
        assertEquals(all, actions(Watchlists.shownOn(episodes[0], mornings.run(show), false)))
        assertEquals(all.take(1), actions(Watchlists.shownOn(episodes[0], null, true)), "a group's page")
        assertEquals(all.take(1), actions(Watchlists.shownOn(episodes[0], PlaylistRuns.rewatch("show"), false)))
        assertEquals(all.take(1), actions(Watchlists.shownOn(MediaItem("set", "Films", ItemKind.BOX_SET), null, false)))
        // Cards: a list's stands for its title there, a playlist's for the playlist.
        assertEquals(order to mornings.id, Watchlists.shownOn(card("e1", mornings.run(order)), listOf(mornings))!!.let { it.title to it.listId })
        assertEquals(ItemKind.PLAYLIST to null, Watchlists.shownOn(card("e1", "order"), emptyList())!!.let { it.title.kind to it.listId })
        assertNull(Watchlists.shownOn(card("e1", PlaylistRuns.rewatch("show")), emptyList()))
        assertNull(Watchlists.shownOn(episodes[0].copy(watchGroupId = "g"), emptyList()))
    }

    @Test fun aHeldCardGoesToItsTitleAsTheCardIsViewed() {
        fun held(c: MediaItem) = Watchlists.heldOn(c, listOf(mornings))!!
        val own = held(episodes[0])
        assertEquals(listOf("show", null, "show"), listOf(own.page.id, own.page.playlistId, own.managed), "an episode's show")
        assertEquals(ItemKind.SERIES, own.page.kind)
        // On a list, in a rewatch or in a group: that title's page, in it; only the list has choices of its own.
        assertEquals(mornings.run(show), held(card("e1", mornings.run(show)).copy(seriesId = "show")).page.playlistId)
        val again = held(card("e1", PlaylistRuns.rewatch("show")).copy(seriesId = "show"))
        assertEquals(listOf("show", PlaylistRuns.rewatch("show"), null), listOf(again.page.id, again.page.playlistId, again.shown))
        val group = held(episodes[0].copy(watchGroupId = "g"))
        assertEquals(listOf("show", "g", null), listOf(group.page.id, group.page.watchGroupId, group.shown))
        // A playlist's card opens the playlist at its entry, and has no Manage.
        val playlist = card("e1", "order")
        assertEquals(playlist to null, held(playlist).let { it.page to it.managed })
        val film = MediaItem("m1", "Film", ItemKind.MOVIE)
        assertEquals(film to "m1", held(film).let { it.page to it.managed })
        assertNull(Watchlists.heldOn(MediaItem("song", "Song", ItemKind.AUDIO), emptyList()))
    }
}
