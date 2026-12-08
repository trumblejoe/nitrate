package dev.nitrate.core.family

import dev.nitrate.core.words.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A child's allowance, bedtime, "One more" and the wind-down: the rules every device follows. */
class ScreenTimeTest {
    private val limits = ChildLimits(schoolDayMinutes = 90, weekendMinutes = 180, bedtime = 19 * 60 + 30, wakeUp = 7 * 60)
    private fun at(h: Int, m: Int = 0) = h * 60 + m
    private val min = 60_000L

    @Test fun bedtimeRunsAcrossMidnightToWakeUp() {
        assertFalse(limits.asleep(at(19, 29)))
        assertTrue(limits.asleep(at(19, 30)))
        assertTrue(limits.asleep(at(2)))
        assertFalse(limits.asleep(at(7)))
        assertEquals(30, limits.untilBedtime(at(19)))
        assertEquals(0, limits.untilBedtime(at(23)))
        // An afternoon nap: bedtime before wake-up on the same day.
        assertTrue(ChildLimits(bedtime = at(13), wakeUp = at(15)).asleep(at(14)))
    }

    @Test fun theAllowanceCountsWhatWasWatchedAndWhatWasGiven() {
        val s = ScreenTime.status(limits, at(16), weekend = false, watchedMs = 55 * min, extraMs = 0)
        assertEquals(35, s.minutesLeft)
        assertFalse(s.stopped)
        assertEquals(StopReason.ALLOWANCE, s.reason)
        assertEquals(125, ScreenTime.status(limits, at(16), weekend = true, watchedMs = 55 * min, extraMs = 0).minutesLeft)
        val out = ScreenTime.status(limits, at(16), weekend = false, watchedMs = 95 * min, extraMs = 0)
        assertTrue(out.stopped)
        assertEquals(0, out.minutesLeft)
        assertEquals(StopReason.ALLOWANCE, out.reason)
        assertEquals(10, ScreenTime.status(limits, at(16), weekend = false, watchedMs = 95 * min, extraMs = 15 * min).minutesLeft)
    }

    @Test fun whicheverComesFirstStopsIt() {
        val s = ScreenTime.status(limits, at(19, 20), weekend = true, watchedMs = 0, extraMs = 0)
        assertEquals(StopReason.BEDTIME, s.reason)
        assertEquals(10, s.minutesToStop)
        assertTrue(s.warn)
        val bed = ScreenTime.status(limits, at(20), weekend = true, watchedMs = 0, extraMs = 0)
        assertTrue(bed.stopped)
        assertEquals(StopReason.BEDTIME, bed.reason)
    }

    @Test fun extraTimeAtBedtimeLetsItCarryOn() {
        val s = ScreenTime.status(limits, at(20), weekend = true, watchedMs = 0, extraMs = 15 * min)
        assertFalse(s.stopped)
        assertNull(ScreenTime.status(limits, at(20), weekend = true, watchedMs = 0, extraMs = 0, noLimitsUntilMorning = true).minutesToStop)
    }

    @Test fun noLimitsMeansNothingStops() {
        val free = ChildLimits(schoolDayMinutes = null, weekendMinutes = null, bedtime = null)
        val s = ScreenTime.status(free, at(23), weekend = false, watchedMs = 600 * min, extraMs = 0)
        assertFalse(s.stopped)
        assertNull(s.reason)
        assertFalse(s.warn)
    }

    @Test fun episodesFinishLongFilmsPauseForTomorrow() {
        assertEquals(AtStop.FINISH, ScreenTime.atStop(isEpisode = true, remainingMs = 50 * min))
        assertEquals(AtStop.FINISH, ScreenTime.atStop(isEpisode = false, remainingMs = 29 * min))
        assertEquals(AtStop.PAUSE, ScreenTime.atStop(isEpisode = false, remainingMs = 31 * min))
    }

    @Test fun oneMoreOnlyAtBedtimeOnceAndShort() {
        assertTrue(ScreenTime.offersOneMore(limits, StopReason.BEDTIME, 11 * min, usedOneMore = false))
        assertFalse(ScreenTime.offersOneMore(limits, StopReason.BEDTIME, 22 * min, usedOneMore = false))
        assertFalse(ScreenTime.offersOneMore(limits, StopReason.BEDTIME, 11 * min, usedOneMore = true))
        assertFalse(ScreenTime.offersOneMore(limits, StopReason.ALLOWANCE, 11 * min, usedOneMore = false))
        assertFalse(ScreenTime.offersOneMore(limits.copy(oneMoreMinutes = null), StopReason.BEDTIME, 5 * min, usedOneMore = false))
    }

    @Test fun windsDownOverTheLastFiveMinutes() {
        assertEquals(1f to 1f, ScreenTime.windDown(limits, 6 * min))
        val (dim, sound) = ScreenTime.windDown(limits, 0)
        assertEquals(ScreenTime.DIM_TO, dim, 0.001f)
        assertEquals(ScreenTime.QUIETER_TO, sound, 0.001f)
        assertEquals(1f to 1f, ScreenTime.windDown(limits.copy(windDown = false), 0))
    }

    @Test fun saysTimesPlainly() {
        assertEquals("1 h 30", ScreenTime.minutesLabel(90).english())
        assertEquals("3 h", ScreenTime.minutesLabel(180).english())
        assertEquals("35 min", ScreenTime.minutesLabel(35).english())
        assertEquals("7:30 PM", ScreenTime.clockLabel(at(19, 30)).english())
        assertEquals("12:05 AM", ScreenTime.clockLabel(5).english())
    }

    @Test fun aChildsDayRunsFromWakeUpToWakeUp() {
        // 2026-12-04 (a Friday) 20:00 and 01:00 the next night are the same day; 07:00 starts the next.
        val friday8pm = java.time.LocalDateTime.of(2026, 12, 4, 20, 0).toEpochSecond(java.time.ZoneOffset.UTC) * 1000
        assertEquals("2026-12-04", ChildDay.dayOf(friday8pm, at(7)))
        assertEquals("2026-12-04", ChildDay.dayOf(friday8pm + 5 * 60 * min, at(7)))
        assertEquals("2026-12-05", ChildDay.dayOf(friday8pm + 11 * 60 * min, at(7)))
        assertEquals(at(20), ChildDay.minuteOfDay(friday8pm))
        assertFalse(ChildDay.weekend(friday8pm))
        assertTrue(ChildDay.weekend(friday8pm + 24 * 60 * min))
        assertEquals(ChildDay("2026-12-05"), ChildDay("2026-12-04", watchedMs = 5).on("2026-12-05"))
    }

    @Test fun choicesGoRoundInTurn() {
        assertEquals(120, ChildChoices.next(ChildChoices.allowance, 90))
        assertEquals(null, ChildChoices.next(ChildChoices.allowance, 240))
        assertEquals(30, ChildChoices.next(ChildChoices.allowance, null))
        assertEquals(30, ChildChoices.next(ChildChoices.allowance, 77))
        assertEquals("1 h 30 school days · bedtime 7:30 PM", ChildChoices.summary(limits).english())
        assertEquals("No limits", ChildChoices.summary(ChildLimits(schoolDayMinutes = null, bedtime = null)).english())
    }

    @Test fun homesCornerSaysTimeLeftAndBedtime() {
        val s = ScreenTime.status(limits, at(16), weekend = false, watchedMs = 55 * min, extraMs = 0)
        assertEquals("35 min left today · Bedtime 7:30 PM", ScreenTime.homeLabel(limits, s)?.english())
        val noAllowance = limits.copy(schoolDayMinutes = null)
        assertEquals("Bedtime 7:30 PM", ScreenTime.homeLabel(noAllowance, ScreenTime.status(noAllowance, at(16), false, 0, 0))?.english())
        val free = ChildLimits(schoolDayMinutes = null, weekendMinutes = null, bedtime = null)
        assertNull(ScreenTime.homeLabel(free, ScreenTime.status(free, at(16), false, 0, 0)))
        // Given no limits until morning: nothing to count down.
        assertNull(ScreenTime.homeLabel(limits, ScreenTime.status(limits, at(16), false, 0, 0, noLimitsUntilMorning = true)))
        assertNull(ScreenTime.homeLabel(limits, ScreenTime.status(limits, at(20), false, 0, 0)))
    }
}
