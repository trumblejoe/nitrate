package dev.nitrate.tv

import dev.nitrate.tv.ui.library.Hurry
import dev.nitrate.tv.ui.library.RowSize
import dev.nitrate.tv.ui.library.RowsInSight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HurryTest {
    @Test fun slowPressesAreNoHurry() {
        val h = Hurry()
        repeat(6) { h.pressed(held = false, at = 10_000L + it * 700) }
        assertFalse(h.moving)
    }

    @Test fun threeQuickPressesOrAHeldKeyAre() {
        val quick = Hurry()
        repeat(2) { quick.pressed(held = false, at = 10_000L + it * 200) }
        assertFalse(quick.moving)
        quick.pressed(held = false, at = 10_400L)
        assertTrue(quick.moving)
        assertTrue(Hurry().apply { pressed(held = true, at = 10_000L) }.moving)
    }

    /** Posters first shows some of the next row, so a row fits before the rows line up: the scroll, asked again each frame, still ends lined up. */
    @Test fun rowsLineUpWithTheNextOneShowing() {
        val rows = RowsInSight(room = 20f, peek = 20f) { RowSize(height = 180f, pitch = 200f) }
        val page = 440f
        var offset = 420f
        repeat(400) { offset -= rows.calculateScrollDistance(offset, 180f, page).coerceIn(-7f, 7f) }
        assertEquals(220f, offset, 1.01f)
        assertEquals(0f, rows.calculateScrollDistance(20f, 180f, page), 0f)
    }
}
