package dev.nitrate.tv

import dev.nitrate.tv.ui.library.RowSize
import dev.nitrate.tv.ui.library.RowsInSight
import org.junit.Assert.assertEquals
import org.junit.Test

/** The library grid shows whole rows only: it moves a row at a time and is as tall as the whole rows that fit. */
class RowsInSightTest {
    private val rows = RowSize(height = 300f, pitch = 320f)
    private val spec = RowsInSight(room = 20f) { rows }

    @Test fun gridIsAsTallAsTheWholeRowsThatFit() {
        // 20 + 300 + 20 + 300 + 20 = 660: two rows fit in 900, not three.
        assertEquals(660f, RowsInSight.height(900f, rows, 20f))
    }

    @Test fun goingDownLinesTheNextRowUpUnderTheTop() {
        // The third row's top at 660 in a grid 660 tall: one whole row's move.
        assertEquals(320f, spec.calculateScrollDistance(660f, 300f, 660f))
    }

    @Test fun goingUpPutsTheRowAtTheTopWithRoom() {
        assertEquals(-320f, spec.calculateScrollDistance(-300f, 300f, 660f))
    }

    @Test fun aRowInSightDoesntMove() {
        assertEquals(0f, spec.calculateScrollDistance(340f, 300f, 660f))
    }

    @Test fun cardsShrinkALittleWhenMostOfAnotherRowWouldFit() {
        // Natural cards 200 wide (300 tall) fit 1.9 rows in 640: made smaller so two do.
        val inset = RowsInSight.fit(width = 4 * 200f + 3 * 20f, available = 640f, columns = 4, across = 20f, room = 20f, aspect = 2f / 3f, words = 0f)
        assert(inset > 0f) { "cards should shrink: $inset" }
        // Only a sliver more: left as it is.
        assertEquals(0f, RowsInSight.fit(width = 4 * 200f + 3 * 20f, available = 400f, columns = 4, across = 20f, room = 20f, aspect = 2f / 3f, words = 0f))
    }
}
