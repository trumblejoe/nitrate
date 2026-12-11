package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.math.roundToInt

class SubtitleBarsTest {
    private val style = SubtitleStyle()

    @Test fun aScopeFilmOnA16by9ScreenUsesTheWholeBar() {
        // 2.39:1 on 1920×1080: an 803-line picture with 138-line bars, smaller than the room allowed.
        val (above, below, margin) = style.barsAround(viewHeight = 1080, pictureTop = 138, pictureHeight = 803)
        assertEquals(138, above)
        assertEquals(139, below)
        // The bar is too short for the usual margin and two lines: the margin shrinks to the least.
        assertEquals((1080 * MIN_BAR_MARGIN).roundToInt(), margin)
        assertTrue(margin < (803 * style.bottomMargin).toInt())
    }

    @Test fun aLineOnItsOwnSitsJustAboveTheMiddleOfAShortBar() {
        val bars = style.barsAround(viewHeight = 1080, pictureTop = 138, pictureHeight = 803)
        val line = (803 * style.lineShare).roundToInt()
        assertEquals(((139 - line) * ONE_LINE_BENEATH).roundToInt(), bars.oneLine)
        // More room beneath it than above it, and higher than two lines' lowest.
        assertTrue(bars.oneLine > 139 - line - bars.oneLine)
        assertTrue(bars.oneLine > bars.margin)
        // Room enough for the user's margin: one line and two sit the same.
        val tall = style.barsAround(viewHeight = 2400, pictureTop = 896, pictureHeight = 608)
        assertEquals(tall.margin, tall.oneLine)
    }

    @Test fun aRoomierBarKeepsAsMuchOfTheMarginAsTwoLinesAllow() {
        // A wider bar than a scope film's, still short of the full margin and two lines.
        val bars = style.barsAround(viewHeight = 1200, pictureTop = 170, pictureHeight = 860)
        val twoLines = (860 * style.twoLinesShare).roundToInt()
        assertEquals(170, bars.below)
        assertEquals(170 - twoLines, bars.margin)
        assertTrue(bars.margin > (1200 * MIN_BAR_MARGIN).roundToInt() && bars.margin < (860 * style.bottomMargin).roundToInt())
    }

    @Test fun aTallScreenKeepsSubtitlesJustBelowThePicture() {
        // A phone held upright: a 1.78:1 picture in the middle of a 2400-line screen.
        val (above, below, margin) = style.barsAround(viewHeight = 2400, pictureTop = 896, pictureHeight = 608)
        val room = (608 * style.barRoom).toInt()
        assertTrue(below in room - 1..room + 1, "below $below, room $room")
        assertTrue(below < 896)
        assertEquals(above, below)
        // Room enough: the user's own margin.
        assertEquals((608 * style.bottomMargin).roundToInt(), margin)
    }

    @Test fun noBarsOffOrZoomed() {
        fun reach(b: SubtitleBars) = b.above to b.below
        assertEquals(0 to 0, reach(style.barsAround(viewHeight = 1080, pictureTop = 0, pictureHeight = 1080)))
        val off = style.copy(inBars = false).barsAround(viewHeight = 1080, pictureTop = 138, pictureHeight = 803)
        assertEquals(0 to 0, reach(off))
        assertEquals((803 * style.bottomMargin).roundToInt(), off.margin)
        // Zoomed to fill: the picture is taller than the view.
        assertEquals(0 to 0, reach(style.barsAround(viewHeight = 1080, pictureTop = -100, pictureHeight = 1280)))
    }

    @Test fun mpvFollowsTheSetting() {
        val on = MpvSubtitleOptions.of(style, SubtitleLook.SMART, null).toMap()
        assertEquals("yes", on["sub-use-margins"])
        assertEquals("yes", on["sub-ass-use-margins"])
        val off = MpvSubtitleOptions.of(style.copy(inBars = false), SubtitleLook.SMART, null).toMap()
        assertEquals("no", off["sub-use-margins"])
        assertEquals("no", off["sub-ass-use-margins"])
    }
}
