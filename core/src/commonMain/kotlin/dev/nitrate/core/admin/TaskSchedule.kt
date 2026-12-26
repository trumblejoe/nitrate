package dev.nitrate.core.admin

import dev.nitrate.core.words.Clock
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/** When a scheduled task runs by itself; [wire] is Jellyfin's name for it. */
enum class TriggerKind(val wire: String, val label: Words) {
    DAILY("DailyTrigger", words("task_kind_daily")),
    WEEKLY("WeeklyTrigger", words("task_kind_weekly")),
    INTERVAL("IntervalTrigger", words("task_kind_interval")),
    STARTUP("StartupTrigger", words("task_kind_startup")),
}

/** One line of a task's schedule. Times are the server's own clock. */
data class TaskTrigger(
    val kind: TriggerKind,
    /** Minutes after midnight ([TriggerKind.DAILY] and [TriggerKind.WEEKLY]). */
    val minuteOfDay: Int = 3 * 60,
    /** 0 = Sunday ([TriggerKind.WEEKLY]). */
    val day: Int = 0,
    /** How often ([TriggerKind.INTERVAL]). */
    val everyMinutes: Int = 24 * 60,
    /** Stopped when it has run this long; null: never. Kept as it is. */
    val longestMs: Long? = null,
) {
    /** "Every day at 3:00 AM", "Sundays at 3:00 AM", "Every 6 hours", "When the server starts". */
    val said: Words get() = when (kind) {
        TriggerKind.DAILY -> words("task_every_day_at", clock(minuteOfDay))
        TriggerKind.WEEKLY -> words("task_every_week_at", dayName(day), clock(minuteOfDay))
        TriggerKind.INTERVAL -> if (everyMinutes % 60 == 0) plural("task_every_hours", everyMinutes / 60, everyMinutes / 60) else plural("task_every_minutes", everyMinutes, everyMinutes)
        TriggerKind.STARTUP -> TriggerKind.STARTUP.label
    }

    val hour: Int get() = minuteOfDay / 60
    val minute: Int get() = minuteOfDay % 60

    fun atHour(hour: Int) = copy(minuteOfDay = hour * 60 + minute)
    fun atMinute(minute: Int) = copy(minuteOfDay = hour * 60 + minute)

    companion object {
        val HOURS = (0..23).toList()
        val DAYS = (0..6).toList()

        /** Quarters of an hour, and [now] when it's another minute. */
        fun minutes(now: Int): List<Int> = (listOf(0, 15, 30, 45) + now).distinct().sorted()

        /** How often to choose from (minutes), and [now] when it's another. */
        fun intervals(now: Int): List<Int> = (listOf(1, 2, 3, 6, 12, 24).map { it * 60 } + now).distinct().sorted()

        fun clock(minuteOfDay: Int): Words = Words.of(Clock(minuteOfDay / 60 % 24, minuteOfDay % 60))

        /** "Sundays". */
        fun dayName(day: Int): Words = when (day) {
            1 -> words("partners_every_monday")
            2 -> words("partners_every_tuesday")
            3 -> words("partners_every_wednesday")
            4 -> words("partners_every_thursday")
            5 -> words("partners_every_friday")
            6 -> words("partners_every_saturday")
            else -> words("partners_every_sunday")
        }
    }
}

/** "Every day at 3:00 AM; When the server starts", or that it has no schedule. */
val ServerTask.schedule: Words get() = if (triggers.isEmpty()) words("task_no_schedule") else triggers.map { it.said }.joined(Words.plain("; "))

/** Nitrate Companion's own tasks first, then the rest by category. */
fun List<ServerTask>.companionFirst(): List<ServerTask> = sortedBy { it.category != TrackTasks.CATEGORY }
