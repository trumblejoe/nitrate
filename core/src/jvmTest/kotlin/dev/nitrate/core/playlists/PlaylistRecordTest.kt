package dev.nitrate.core.playlists

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaylistRecordTest {
    private fun ep(id: String, played: Boolean = false, position: Long = 0, lastPlayed: Long? = null, series: String = "s") =
        MediaItem(id, id, ItemKind.EPISODE, seriesId = series, runtimeMs = 1_000_000, user = UserState(played = played, positionMs = position, lastPlayedMs = lastPlayed))

    @Test
    fun theRecordReplacesTheUsersOwnMarks() {
        // Watched on their own (e1, e3); in the playlist only e1 and e2.
        val entries = listOf(ep("e1", played = true), ep("e2"), ep("e3", played = true, lastPlayed = 50), ep("e4", position = 300_000))
        val record = PlaylistRecord("pl", watched = setOf("e1", "e2"), resume = mapOf("e3" to 120_000), lastId = "e3", lastAtMs = 99)
        val seen = PlaylistRecords.apply(entries, record)
        assertEquals(listOf(true, true, false, false), seen.map { it.user.played })
        assertEquals(listOf(0L, 0L, 120_000L, 0L), seen.map { it.user.positionMs })
        // The playlist carries on from where it was left, by its own record.
        assertEquals(2, PlaylistPlaces.lastPlayed(seen))
        assertEquals("e3", PlaylistPlaces.continueFrom(seen, 2)?.id)
    }

    @Test
    fun aSittingStopsWatchedOrWithAResumePoint() {
        val r = PlaylistRecord("pl")
        val partway = PlaylistRecords.stopped(r, "e1", 400_000, runtimeMs = 1_000_000, ended = false, atMs = 5)
        assertFalse(partway.watched("e1"))
        assertEquals(400_000, partway.resume["e1"])
        assertEquals("e1", partway.lastId)
        val done = PlaylistRecords.stopped(partway, "e1", 950_000, runtimeMs = 1_000_000, ended = false, atMs = 6)
        assertTrue(done.watched("e1"))
        assertTrue("e1" !in done.resume)
        // A few seconds in isn't a resume point.
        assertTrue("e2" !in PlaylistRecords.stopped(r, "e2", 5_000, 1_000_000, ended = false, atMs = 7).resume)
    }

    @Test
    fun markingUpToAShowPutInWhole() {
        val entries = listOf(ep("a1", series = "a"), ep("b1", series = "b"), ep("b2", series = "b"), ep("c1", series = "c"))
        val r = PlaylistRecords.markUpTo(PlaylistRecord("pl"), entries, "b", watched = true)
        assertEquals(setOf("a1", "b1", "b2"), r.watched)
        assertEquals(setOf("a1"), PlaylistRecords.markUpTo(r, entries, "b1", watched = false).watched)
    }

    @Test
    fun watchedEntriesFoldAndTheRestKeepTheirPlaces() {
        val listed = PlaylistPlaces.asListed(listOf(ep("e1"), ep("e2"), ep("e3")), PlaylistRecords.apply(listOf(ep("e1"), ep("e2"), ep("e3")), PlaylistRecord("pl", watched = setOf("e1", "e3"))))
        val fold = PlaylistPlaces.fold(listed, next = 1)
        assertEquals(listOf(1 to "e2"), fold.left.map { it.index to it.value.id })
        assertEquals(listOf(0, 2), fold.watched.map { it.index })
        // Opened at the last one watched before what's next; the break between them stays, one further back only while it counts down.
        assertEquals(0, fold.openAt(1))
        assertEquals(listOf(true, false, true), listOf(fold.showsBreak(0, 1, now = false), fold.showsBreak(0, 2, now = false), fold.showsBreak(0, 2, now = true)))
        // What's next shows even when it was watched before; all watched, or nothing yet: nothing folds.
        assertEquals(listOf(1, 2), PlaylistPlaces.fold(listed, next = 2).left.map { it.index })
        assertEquals(0, PlaylistPlaces.fold(listed.filter { it.user.played }, next = null).watched.size)
        assertEquals(0, PlaylistPlaces.fold(listOf(ep("e1"), ep("e2")), next = 0).watched.size)
    }

    @Test
    fun aCardFindsItsEntryOnThePlaylistPage() {
        val show = MediaItem("show", "A show", ItemKind.SERIES)
        val film = MediaItem("film", "A film", ItemKind.MOVIE)
        val list = listOf(film, show)
        val entries = listOf(film, ep("e1").copy(seriesId = "show"), ep("e2").copy(seriesId = "show"))
        // A title listed itself, an episode of a show put in whole, and one not in it.
        assertEquals(0, PlaylistPlaces.pageIndexOf(list, entries, "film"))
        assertEquals(1, PlaylistPlaces.pageIndexOf(list, entries, "e2"))
        assertEquals(-1, PlaylistPlaces.pageIndexOf(list, entries, "elsewhere"))
    }

    @Test
    fun aPageShowsThePlaylistsOwnMarks() {
        // Watched by the user on their own, not in the playlist: unticked on its page.
        val film = MediaItem("film", "A film", ItemKind.MOVIE, user = UserState(played = true))
        val show = MediaItem("show", "A show", ItemKind.SERIES)
        val entries = listOf(film.copy(user = UserState()), ep("e1", played = true, series = "show"), ep("e2", series = "show"))
        val shown = PlaylistPlaces.asListed(listOf(film, show), entries)
        assertFalse(shown[0].user.played)
        assertFalse(shown[1].user.played)
        // The show's every episode watched in it: the show's entry ticked.
        val done = PlaylistPlaces.asListed(listOf(film, show), entries.map { if (it.id == "e2") it.copy(user = UserState(played = true)) else it })
        assertTrue(done[1].user.played)
    }
}
