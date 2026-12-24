package dev.nitrate.core.playlists

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.words.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistBreaksTest {
    private val day = 86_400_000L
    private val films = (1..4).map { MediaItem("f$it", "Film $it", ItemKind.MOVIE) }
    private val week = PlaylistBreak("b", "f2", 1, BreakUnit.WEEK)
    private val guide = PlaylistGuide("p", breaks = listOf(week))
    private fun sat(last: String, at: Long, vararg watched: String) = PlaylistRecord("p", watched.toSet(), lastId = last, lastAtMs = at).let { PlaylistRecords.apply(films, it) to it.watched }

    @Test fun aBreakCountsFromFinishingWhatIsBeforeIt() {
        val (before, w0) = sat("f1", 0, "f1")
        assertEquals(BreakPlace.Ahead, PlaylistBreaks.place(week, before, w0, 1))
        val (there, w1) = sat("f2", 10 * day, "f1", "f2")
        assertEquals(BreakPlace.Waiting(17 * day), PlaylistBreaks.place(week, there, w1, 11 * day))
        val now = PlaylistBreaks.now(guide, there, w1, 11 * day)
        assertEquals("f3", now?.next?.id)
        assertEquals("6 days left", PlaylistBreaks.left(now!!.endsAtMs, 11 * day).english())
        // Run out: what follows is next, with nothing to press.
        assertNull(PlaylistBreaks.now(guide, there, w1, 17 * day))
        assertEquals(BreakPlace.Past, PlaylistBreaks.place(week, there, w1, 17 * day))
        // Marked watched, or something after it played: past it.
        assertNull(PlaylistBreaks.now(guide, there, w1 + "b", 11 * day))
        val (after, w2) = sat("f3", 11 * day, "f1", "f2")
        assertEquals(BreakPlace.Past, PlaylistBreaks.place(week, after, w2, 11 * day))
        // Left partway: not finished, so not there yet.
        val (partway, w3) = sat("f2", 10 * day, "f1")
        assertEquals(BreakPlace.Ahead, PlaylistBreaks.place(week, partway, w3, 11 * day))
    }

    @Test fun aBreakWithoutACountdownHoldsNothingUpButStopsPlayback() {
        val stop = PlaylistBreak("s", "f2")
        val g = PlaylistGuide("p", breaks = listOf(stop))
        val (there, w) = sat("f2", 5, "f1", "f2")
        assertEquals(BreakPlace.Waiting(null), PlaylistBreaks.place(stop, there, w, 6))
        assertNull(PlaylistBreaks.now(g, there, w, 6))
        assertTrue(PlaylistBreaks.stopsAfter(g, there, 1, w))
        assertFalse(PlaylistBreaks.stopsAfter(g, there, 0, w))
        assertFalse(PlaylistBreaks.stopsAfter(g, there, 1, w + "s"))
    }

    @Test fun afterAShowPutInWholeIsAfterItsLastEpisode() {
        val run = (1..3).map { MediaItem("e$it", "E$it", ItemKind.EPISODE, seriesId = "show") } + films
        assertEquals(2, PlaylistBreaks.anchor(run, PlaylistBreak("x", "show", 1)))
        assertEquals(-1, PlaylistBreaks.anchor(run, PlaylistBreak("x", "gone", 1)))
        assertEquals(setOf("b"), PlaylistBreaks.from(guide, films, "f2"))
        assertEquals(emptySet<String>(), PlaylistBreaks.from(guide, films, "f3"))
    }

    @Test fun nothingFollowsABreakAtTheEnd() {
        val end = PlaylistGuide("p", breaks = listOf(PlaylistBreak("z", "f4", 3)))
        val (done, w) = sat("f4", 5, "f1", "f2", "f3", "f4")
        assertNull(PlaylistBreaks.now(end, done, w, 6))
    }

    @Test fun oneBreakAfterEachEntryAndItsWords() {
        val other = PlaylistBreak("c", "f2", 1, BreakUnit.MONTH)
        assertEquals(listOf(other), guide.with(other).breaks)
        assertEquals("1-week break", week.name.english())
        assertEquals("3-day break", PlaylistBreak("d", "f1", 3).name.english())
        assertEquals("Break", PlaylistBreak("d", "f1").name.english())
        assertEquals("30 hours left", PlaylistBreaks.left(30 * 3_600_000L, 0).english())
        assertEquals("1 minute left", PlaylistBreaks.left(5, 0).english())
    }
}
