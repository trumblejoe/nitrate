package dev.nitrate.core.playlists

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.partners.Viewing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Watching a show again beside the user's own Watched marks: where it carries on, and what marks do to it. */
class RewatchesTest {
    private fun ep(season: Int, n: Int, played: Boolean = true) =
        MediaItem("s${season}e$n", "Episode $n", ItemKind.EPISODE, seriesId = "show", seasonId = "season-$season", seasonNumber = season, indexNumber = n, user = UserState(played = played))

    private val episodes = listOf(ep(1, 1), ep(1, 2), ep(2, 1), ep(2, 2))
    private val started = Rewatches.start("show", episodes, null, atMs = 5)!!

    @Test
    fun itStartsAtTheBeginningOrFromHere() {
        assertEquals("show~rewatch", started.playlistId)
        assertEquals("s1e1", Rewatches.next(started, episodes)?.id)
        // From a season, or an episode: what comes before it is behind the rewatch.
        assertEquals("s2e1", Rewatches.next(Rewatches.start("show", episodes, "season-2", 5)!!, episodes)?.id)
        assertEquals(setOf("s1e1"), Rewatches.start("show", episodes, "s1e2", 5)!!.watched)
        assertNull(Rewatches.start("show", episodes, "elsewhere", 5))
        assertNull(Rewatches.start("show", emptyList(), null, 5))
    }

    @Test
    fun marksSkipAheadAndBringBack() {
        // A season marked watched: on to the next one.
        val ahead = Rewatches.mark(started, episodes, setOf("s1e1", "s1e2"), watched = true, atMs = 6)
        assertEquals("s2e1", Rewatches.next(ahead, episodes)?.id)
        // One further on marked alone: it carries on after it.
        assertEquals("s2e2", Rewatches.next(Rewatches.mark(started, episodes, setOf("s2e1"), true, 6), episodes)?.id)
        // Unwatched again: back to it, then on to what's still unwatched.
        val back = Rewatches.mark(ahead, episodes, setOf("s1e2"), watched = false, atMs = 7)
        assertEquals("s1e2", Rewatches.next(back, episodes)?.id)
        assertEquals("s2e1", Rewatches.next(Rewatches.mark(back, episodes, setOf("s1e2"), true, 8), episodes)?.id)
        // A special with no place in the order moves nothing.
        assertEquals("s2e1", Rewatches.next(Rewatches.mark(ahead, episodes, setOf("s0e1"), true, 8), episodes)?.id)
    }

    @Test
    fun itIsOverAfterTheLastEpisode() {
        val done = Rewatches.mark(started, episodes, episodes.map { it.id }.toSet(), watched = true, atMs = 9)
        assertTrue(Rewatches.over(done, episodes))
        // Skipped to the last one and watched it: over too.
        assertTrue(Rewatches.over(Rewatches.mark(started, episodes, setOf("s2e2"), true, 9), episodes))
        // Couldn't be read, or a new episode came: not over.
        assertFalse(Rewatches.over(done, emptyList()))
        assertFalse(Rewatches.over(done, episodes + ep(2, 3, played = false)))
    }

    @Test
    fun theUsersOwnMarksStillSayWhatWasSeen() {
        val shown = PlaylistRecords.apply(listOf(ep(1, 1), ep(1, 2, played = false)), started)
        assertEquals(listOf(false, false), shown.map { it.user.played })
        // So nothing seen before is hidden as a spoiler.
        assertEquals(listOf(true, false), shown.map { it.user.seen })
    }

    @Test
    fun whatIsOffered() {
        val show = MediaItem("show", "Show", ItemKind.SERIES)
        val season = MediaItem("season-1", "Season 1", ItemKind.SEASON, seriesId = "show")
        fun offered(item: MediaItem, season: MediaItem? = null, list: List<MediaItem> = episodes, underWay: Boolean = false, easy: Boolean = false) = Rewatches.choices(item, season, list, underWay, easy)
        assertEquals(listOf(RewatchChoice.START), offered(show))
        assertEquals(listOf(RewatchChoice.START), offered(show, easy = true))
        assertEquals(listOf(RewatchChoice.AGAIN), offered(show, underWay = true))
        assertEquals(listOf(RewatchChoice.FROM_HERE), offered(show, season))
        assertEquals(listOf(RewatchChoice.FROM_HERE), offered(ep(1, 2)))
        assertEquals(emptyList(), offered(ep(1, 2, played = false)))
        assertEquals(emptyList(), offered(show, list = episodes.map { it.copy(user = UserState()) }))
        assertTrue(Rewatches.finished(show, episodes))
        assertFalse(Rewatches.finished(show, episodes + ep(2, 3, played = false)))
        // Moving one under way asks first, starting one doesn't.
        assertNull(RewatchChoice.FROM_HERE.asks(underWay = false))
        assertTrue(RewatchChoice.FROM_HERE.asks(underWay = true) != null)
    }

    @Test
    fun thePillOffersBothRecords() {
        val ways = Viewing.choices(emptyList(), rewatch = true)
        assertEquals(listOf(false, true), ways.map { it.rewatch })
        assertTrue(Viewing.current(ways, null, rewatch = true)!!.rewatch)
        assertFalse(Viewing.current(ways, null)!!.rewatch)
        assertTrue(PlaylistRuns.isRewatch(started.playlistId))
        assertEquals("show", PlaylistRuns.playlist(started.playlistId))
        // Only the show's own parts are of it.
        assertTrue(Rewatches.holds(started.playlistId, ep(1, 1)))
        assertFalse(Rewatches.holds(started.playlistId, MediaItem("m1", "Film", ItemKind.MOVIE)))
    }
}
