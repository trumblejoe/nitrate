package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SubtitleBarsTest {
    private val style = SubtitleStyle()

    @Test fun aScopeFilmOnA16by9ScreenUsesTheWholeBar() {
        // 2.39:1 on 1920×1080: an 803-line picture with 138-line bars, smaller than the room allowed.
        val (above, below) = style.barsAround(viewHeight = 1080, pictureTop = 138, pictureHeight = 803)
        assertEquals(138, above)
        assertEquals(139, below)
    }

    @Test fun aTallScreenKeepsSubtitlesJustBelowThePicture() {
        // A phone held upright: a 1.78:1 picture in the middle of a 2400-line screen.
        val (above, below) = style.barsAround(viewHeight = 2400, pictureTop = 896, pictureHeight = 608)
        val room = (608 * style.barRoom).toInt()
        assertTrue(below in room - 1..room + 1, "below $below, room $room")
        assertTrue(below < 896)
        assertEquals(above, below)
    }

    @Test fun noBarsOffOrZoomed() {
        assertEquals(0 to 0, style.barsAround(viewHeight = 1080, pictureTop = 0, pictureHeight = 1080))
        assertEquals(0 to 0, style.copy(inBars = false).barsAround(viewHeight = 1080, pictureTop = 138, pictureHeight = 803))
        // Zoomed to fill: the picture is taller than the view.
        assertEquals(0 to 0, style.barsAround(viewHeight = 1080, pictureTop = -100, pictureHeight = 1280))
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
