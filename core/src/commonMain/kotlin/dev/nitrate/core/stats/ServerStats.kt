package dev.nitrate.core.stats

import dev.nitrate.core.model.AirDates
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.words.Clock
import dev.nitrate.core.words.Weekday
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words
import kotlin.math.abs
import kotlin.math.roundToInt

private const val DAY_MS = 86_400_000L

/** How far back Server stats look ([days] with today; 0: since the record began). */
enum class StatsPeriod(val days: Int, val label: Words) {
    WEEK(7, words("server_stats_week")),
    MONTH(30, words("server_stats_month")),
    QUARTER(91, words("server_stats_quarter")),
    YEAR(365, words("server_stats_year")),
    ALL(0, words("server_stats_all")),
}

/** What the most watched titles are put in order by. */
enum class StatsOrder(val label: Words) { TIME(words("server_stats_by_time")), PEOPLE(words("server_stats_by_people")) }

/** A film or show at least two people watched: how long in all, and how many people (never who). [id] null: no longer in the library. */
data class StatsTitle(val id: String?, val name: String, val kind: ItemKind, val watchedMs: Long, val people: Int) {
    /** "Show · 42 hours · 3 people". */
    val detail: Words get() = listOf(
        if (kind == ItemKind.SERIES) words("space_show") else words("space_film"), ServerStats.time(watchedMs), plural("server_stats_people", people, people),
    ).joined()
}

/** The same length of time just before. */
data class StatsBefore(val watchedMs: Long, val viewings: Int, val people: Int)

/** One bar of the time watched: a day, a week, a month or a year. [name] says it whole, [tick] is what fits under it. */
data class StatBar(val name: Words, val tick: Words, val watchedMs: Long) {
    /** "Sat 12 Dec: 9 hours". */
    val said: Words get() = words("server_stats_bar", name, ServerStats.time(watchedMs))
}

/**
 * What the whole server watched (Companion feature `serverstats`, admins): totals only, never who,
 * nor a title only one person watched. Days are the device's own, days since 1970-01-01.
 */
data class ServerStats(
    val fromDay: Long,
    val toDay: Long,
    /** When the record began; null: nothing recorded yet. */
    val recordedSinceMs: Long?,
    /** Everyone's watching together, pauses left out. */
    val watchedMs: Long,
    val viewings: Int,
    val people: Int,
    val mostAtOnce: Int,
    val mostAtOnceDay: Long?,
    /** Time watched by day, days with none left out. */
    val days: Map<Long, Long>,
    /** Time watched by weekday and hour: Monday 00:00 first, 168 of them. */
    val hours: List<Long>,
    val titles: List<StatsTitle>,
    val before: StatsBefore?,
) {
    /** The time watched as bars: days up to a month, weeks up to a quarter, then months, and years once there are over three of them. */
    fun bars(period: StatsPeriod): List<StatBar> {
        val all = (fromDay..toDay).toList()
        fun sum(of: List<Long>) = of.sumOf { days[it] ?: 0L }
        fun month(day: Long) = AirDates.civil(day * DAY_MS).let { it.year to it.month }
        return when (period) {
            StatsPeriod.WEEK -> all.map { StatBar(AirDates.short(it * DAY_MS), Weekday(((it + 4) % 7).toInt(), short = true).let(Words::of), sum(listOf(it))) }
            StatsPeriod.MONTH -> all.map { StatBar(AirDates.short(it * DAY_MS), Words.plain("${AirDates.civil(it * DAY_MS).day}"), sum(listOf(it))) }
            StatsPeriod.QUARTER -> all.chunked(7).map { w ->
                val c = AirDates.civil(w.first() * DAY_MS)
                StatBar(words("server_stats_week_from", AirDates.short(w.first() * DAY_MS)), words("server_stats_day_month", c.day, AirDates.month(c.month)), sum(w))
            }
            StatsPeriod.YEAR, StatsPeriod.ALL -> {
                val months = all.groupBy(::month)
                if (months.size > 36) all.groupBy { month(it).first }.map { (y, d) -> StatBar(Words.plain("$y"), Words.plain("$y"), sum(d)) }
                else months.map { (m, d) -> StatBar(words("server_stats_month_year", AirDates.month(m.second), "${m.first}"), AirDates.month(m.second), sum(d)) }
            }
        }
    }

    /** [hours] in an average week: a weekday that came round five times isn't busier for it. */
    val averageWeek: List<Long> by lazy {
        val times = LongArray(7)
        // 1970-01-01 was a Thursday, 3 days after a Monday.
        for (d in fromDay..toDay) times[(d + 3).mod(7L).toInt()]++
        hours.mapIndexed { i, ms -> ms / times[i / 24].coerceAtLeast(1) }
    }

    /** "Busiest hour: Saturday, 9:00 PM"; null with nothing watched. */
    val busiest: Words? get() = averageWeek.withIndex().maxByOrNull { it.value }?.takeIf { it.value > 0 }
        ?.let { (i, _) -> words("server_stats_busiest", Weekday((i / 24 + 1) % 7), Clock(i % 24, 0)) }

    /** "12% more than in the 30 days before"; null with nothing to compare with. */
    fun change(period: StatsPeriod): Words? {
        val was = before?.watchedMs?.takeIf { it > 0 } ?: return null
        val percent = ((watchedMs - was) * 100.0 / was).roundToInt()
        return when {
            percent > 0 -> words("server_stats_more", percent, period.days)
            percent < 0 -> words("server_stats_less", abs(percent), period.days)
            else -> words("server_stats_same", period.days)
        }
    }

    /** The most watched, at most ten. */
    fun top(order: StatsOrder): List<StatsTitle> = when (order) {
        StatsOrder.TIME -> titles.sortedByDescending { it.watchedMs }
        StatsOrder.PEOPLE -> titles.sortedWith(compareByDescending<StatsTitle> { it.people }.thenByDescending { it.watchedMs })
    }.take(10)

    companion object {
        const val FEATURE = "serverstats"

        /** "42 hours", "35 minutes": hours however many, so they compare. */
        fun time(ms: Long): Words {
            val hours = (ms / 3_600_000.0).roundToInt()
            return if (ms >= 3_600_000) plural("stats_hours", hours, hours) else WatchStatsBuilder.duration(ms / 60_000)
        }
    }
}
