package dev.nitrate.tv

import dev.nitrate.tv.ui.player.ControlsTimer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlsTimerTest {
    private var now = 0L
    private val timer = ControlsTimer { now }

    /** Time passing as the player's clock ticks. */
    private fun pass(ms: Long, listOpen: Boolean = false) = repeat((ms / 250).toInt()) { now += 250; timer.over(listOpen) }

    @Test fun hiddenFiveSecondsAfterTheLastKey() {
        pass(5_000)
        assertFalse(timer.over(listOpen = false))
        pass(250)
        assertTrue(timer.over(listOpen = false))
        timer.touched()
        assertFalse(timer.over(listOpen = false))
    }

    /** Choosing a subtitle took 20 seconds: the controls stay up as the list closes, for their whole 5 seconds. */
    @Test fun aListOpenCountsAsUsingThem() {
        pass(20_000, listOpen = true)
        assertFalse(timer.over(listOpen = false))
        pass(5_000)
        assertFalse(timer.over(listOpen = false))
        pass(250)
        assertTrue(timer.over(listOpen = false))
    }
}
