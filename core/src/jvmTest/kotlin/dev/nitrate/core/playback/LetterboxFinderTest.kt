package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LetterboxFinderTest {
    private val rows = 180

    /** A frame with black rows [top] and [bottom] deep, the picture between at [level] (and [darkFrom] down dark). */
    private fun frame(top: Int, bottom: Int, level: Int = 200, darkFrom: Int = rows) =
        IntArray(rows) { if (it < top || it >= rows - bottom || it >= darkFrom) 12 else level }

    @Test fun aScopeFilmInA16by9Frame() {
        val f = LetterboxFinder(rows)
        repeat(4) { f.add(frame(23, 23)) }
        val box = assertNotNull(f.letterbox)
        assertEquals(23f / rows, box.top)
        assertEquals(23f / rows, box.bottom)
    }

    @Test fun notSureUntilSeveralFramesAgree() {
        val f = LetterboxFinder(rows)
        repeat(3) { f.add(frame(23, 23)) }
        assertNull(f.letterbox)
    }

    @Test fun darkFramesCountForNothing() {
        val f = LetterboxFinder(rows)
        repeat(4) { f.add(frame(23, 23)) }
        // A night scene: nearly all dark, so it can't make the bars bigger.
        repeat(5) { f.add(frame(23, 23, level = 20)) }
        assertEquals(23f / rows, f.letterbox?.bottom)
    }

    @Test fun aBarOnlyShrinks() {
        val f = LetterboxFinder(rows)
        repeat(4) { f.add(frame(23, 23, darkFrom = 140)) }
        // The bottom of the picture was dark at first: uneven, so not trusted yet.
        assertNull(f.letterbox)
        f.add(frame(23, 23))
        assertEquals(23f / rows, f.letterbox?.bottom)
    }

    @Test fun aFullFrameOrThinBarsAreNoLetterbox() {
        val full = LetterboxFinder(rows)
        repeat(5) { full.add(frame(0, 0)) }
        assertNull(full.letterbox)
        val thin = LetterboxFinder(rows)
        repeat(5) { thin.add(frame(3, 3)) }
        assertNull(thin.letterbox)
    }
}
