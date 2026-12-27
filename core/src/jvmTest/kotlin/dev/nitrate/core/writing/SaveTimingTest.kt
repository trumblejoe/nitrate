package dev.nitrate.core.writing

import org.junit.Assert.assertEquals
import org.junit.Test

class SaveTimingTest {
    @Test
    fun `saves after a pause, and every few seconds without one`() {
        var now = 0L
        val timing = SaveTiming { now }
        assertEquals(SaveTiming.QUIET_MS, timing.changed())
        now = 2_000
        assertEquals(SaveTiming.QUIET_MS, timing.changed())
        now = 4_900
        assertEquals(100L, timing.changed())
        now = 6_000
        assertEquals(0L, timing.changed())
        timing.saving()
        assertEquals(SaveTiming.QUIET_MS, timing.changed())
    }
}
