package dev.nitrate.desktop

import dev.nitrate.core.playback.DisplayMode
import dev.nitrate.core.playback.FrameRateMatch
import dev.nitrate.mobile.ui.DesktopRefresh
import dev.nitrate.mobile.ui.DisplayModeSwitcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopRefreshTest {
    /** A display with Windows' whole-hertz modes: 23 (23.976), 24, 50, 59 (59.94), 60. */
    private class FakeDisplay : DisplayModeSwitcher {
        val modes = listOf(23f, 24f, 50f, 59f, 60f).mapIndexed { i, hz -> DisplayMode(i, 3840, 2160, hz) }
        var now = modes.last()
        val sets = mutableListOf<Float>()
        override fun modes() = modes
        override fun current() = now
        override fun set(mode: DisplayMode): Boolean {
            now = mode
            sets += mode.refreshRate
            return true
        }
    }

    @Test fun aFilmSwitchesTheDisplayAndLeavingPutsItBack() {
        val display = FakeDisplay()
        val refresh = DesktopRefresh { display }
        // 23.976 fps: Windows' "23" is 23.976 Hz, an exact fit.
        assertEquals("Display at 23.976 Hz for this film", refresh.match(23.976f, FrameRateMatch.ALWAYS))
        assertEquals(23f, display.now.refreshRate)
        // The next film at 25 fps goes to 50 Hz; leaving puts back the 60 Hz it had before the first.
        assertEquals("Display at 50 Hz for this film", refresh.match(25f, FrameRateMatch.ALWAYS))
        refresh.restore()
        assertEquals(60f, display.now.refreshRate)
        assertEquals(listOf(23f, 50f, 60f), display.sets)
    }

    @Test fun onlyWithAlwaysAndOnlyWhenItFitsBetter() {
        val display = FakeDisplay()
        val refresh = DesktopRefresh { display }
        // Windows can't switch without a moment of black: "Only when seamless" leaves it.
        assertNull(refresh.match(23.976f, FrameRateMatch.SEAMLESS))
        // 29.97 fps already fits 59.94 Hz… but the display is at 60, so 59 (59.94) is better.
        assertEquals("Display at 59.94 Hz for this film", refresh.match(29.97f, FrameRateMatch.ALWAYS))
        // Already fitting: nothing more.
        assertNull(refresh.match(29.97f, FrameRateMatch.ALWAYS))
        assertNull(DesktopRefresh { DisplayModeSwitcher.None }.match(24f, FrameRateMatch.ALWAYS))
        // Never switched: nothing to put back.
        DesktopRefresh { display }.restore()
        assertEquals(59f, display.now.refreshRate)
    }
}
