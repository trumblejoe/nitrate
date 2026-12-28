package dev.nitrate.core.playlists

import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals

/** An order's facts, and a list's lines read, changed and written again. Made-up titles only. */
class WatchOrdersTest {
    private val lines = listOf("@ Island (2010)", "S01E01-E22", "break: 1 week", "@ Island (2010)", "S02E01", "movie: Island Film (2012) | tmdb:12", "@ Harbor", "S01E01-E03 | tvdb: S01E01-E02", "break:")

    @Test fun linesAreReadAndWrittenAgain() {
        val steps = ListSteps.read(lines)
        assertEquals(
            listOf(
                ListStep.Episodes("Island (2010)", 1, 1, 22), ListStep.Pause(1, BreakUnit.WEEK), ListStep.Episodes("Island (2010)", 2, 1, 1),
                ListStep.Film("movie: Island Film (2012) | tmdb:12"), ListStep.Other("Harbor", "S01E01-E03 | tvdb: S01E01-E02"), ListStep.Pause(0, BreakUnit.DAY),
            ),
            steps,
        )
        assertEquals(lines, ListSteps.write(steps))
        assertEquals(listOf("Island (2010)", "1-week break", "Island (2010)", "Island Film (2012)", "Harbor", "Break"), steps.map { it.title.english() })
        assertEquals("Season 1, episodes 1 to 22", steps[0].detail!!.english())
        assertEquals("break: 3 days", ListSteps.write(listOf(ListStep.Pause(3, BreakUnit.DAY))).single())
    }

    @Test fun aShowIsAddedWholeOrBySeason() {
        val show = ListTitle("@ Island (2010)", "Island", 2010, listOf(ListSeason(0, 1, 2), ListSeason(1, 1, 22), ListSeason(2, 1, 10)))
        assertEquals(listOf(1, 2), ListSteps.of(show).map { (it as ListStep.Episodes).season })
        assertEquals(listOf<ListStep>(ListStep.Episodes("Island (2010)", 0, 1, 2)), ListSteps.of(show, show.seasons!![0]))
        assertEquals(listOf<ListStep>(ListStep.Film("movie: Island Film (2012)")), ListSteps.of(ListTitle("movie: Island Film (2012)", "Island Film", 2012, null)))
    }

    @Test fun saysHowFarSomeoneIs() {
        fun order(following: Boolean, watched: Int?) = WatchOrder("island", "Island", titles = 414, here = 412, following = following, watched = watched)
        assertEquals(listOf("414 titles", "412 in your library"), order(false, null).facts.map { it.english() })
        assertEquals("38 of 412 watched", order(true, 38).progress!!.english())
        assertEquals("Your place is kept: 61 watched", order(false, 61).progress!!.english())
        assertEquals("Followed before", order(false, 0).progress!!.english())
        assertEquals(null, order(false, null).progress)
        val shelf = WatchOrderShelf.of(listOf(order(false, null), order(true, 1), order(false, 3), order(false, null).copy(recommended = true)))
        assertEquals(listOf(1, 1, 2), listOf(shelf.following.size, shelf.before.size, shelf.others.size))
        assertEquals(true, shelf.others.first().recommended)
    }
}
