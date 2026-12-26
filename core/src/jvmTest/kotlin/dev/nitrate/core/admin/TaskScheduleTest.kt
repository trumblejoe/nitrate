package dev.nitrate.core.admin

import dev.nitrate.core.words.english
import org.junit.Assert.assertEquals
import org.junit.Test

class TaskScheduleTest {
    private fun task(vararg t: TaskTrigger) = ServerTask("1", "Check", "Library", null, TaskState.IDLE, null, null, null, null, triggers = t.toList())

    @Test fun `a schedule reads as sentences`() {
        assertEquals("No schedule", task().schedule.english())
        assertEquals("Every day at 2:40 AM; Fridays at 8:45 PM", task(TaskTrigger(TriggerKind.DAILY, 160), TaskTrigger(TriggerKind.WEEKLY, 1_245, day = 5)).schedule.english())
        assertEquals("Every 6 hours; Every hour; Every 90 minutes; When the server starts", task(
            TaskTrigger(TriggerKind.INTERVAL, everyMinutes = 360), TaskTrigger(TriggerKind.INTERVAL, everyMinutes = 60), TaskTrigger(TriggerKind.INTERVAL, everyMinutes = 90), TaskTrigger(TriggerKind.STARTUP),
        ).schedule.english())
    }

    @Test fun `another app's odd time is kept until changed`() {
        val t = TaskTrigger(TriggerKind.DAILY, 3 * 60 + 37, longestMs = 5)
        assertEquals(listOf(0, 15, 30, 37, 45), TaskTrigger.minutes(t.minute))
        assertEquals(t.copy(minuteOfDay = 4 * 60 + 37), t.atHour(4))
        assertEquals(listOf(60, 90, 120, 180, 360, 720, 1440), TaskTrigger.intervals(90))
    }

    @Test fun `the companion's tasks come first`() {
        val own = task().copy(category = TrackTasks.CATEGORY)
        assertEquals(listOf(own, task()), listOf(task(), own).companionFirst())
    }
}
