package dev.nitrate.core.stats

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServerStatsTest {
    private val hour = 3_600_000L

    // Monday 10 March 2025.
    private val monday = 20_157L

    private fun stats(from: Long, to: Long, days: Map<Long, Long> = emptyMap(), hours: List<Long> = List(168) { 0 }, titles: List<StatsTitle> = emptyList(), before: Long? = null, watched: Long = 0) =
        ServerStats(from, to, 0, watched, 1, 1, 1, null, days, hours, titles, before?.let { StatsBefore(it, 1, 1) })

    @Test fun daysWeeksMonthsAndYears() {
        val week = stats(monday - 6, monday, mapOf(monday to 2 * hour)).bars(StatsPeriod.WEEK)
        assertEquals(listOf("Tue", "Wed", "Thu", "Fri", "Sat", "Sun", "Mon"), week.map { it.tick.english() })
        assertEquals("Mon 10 Mar: 2 hours", week.last().said.english())
        assertEquals("Sun 9 Mar: 0 minutes", week[5].said.english())
        assertEquals("10", stats(monday - 29, monday).bars(StatsPeriod.MONTH).last().tick.english())

        val quarter = stats(monday - 90, monday, mapOf(monday to hour, monday - 6 to hour, monday - 7 to 5 * hour)).bars(StatsPeriod.QUARTER)
        assertEquals(13, quarter.size)
        assertEquals(listOf(5 * hour, 2 * hour), quarter.takeLast(2).map { it.watchedMs })
        assertEquals("Week from Tue 4 Mar: 2 hours", quarter.last().said.english())
        assertEquals("4 Mar", quarter.last().tick.english())

        val year = stats(monday - 364, monday, mapOf(monday to hour, monday - 9 to hour)).bars(StatsPeriod.YEAR)
        assertEquals("Mar 2025: 2 hours", year.last().said.english())
        assertEquals(13, year.size)
        assertEquals(listOf("2021", "2022", "2023", "2024", "2025"), stats(monday - 1_500, monday).bars(StatsPeriod.ALL).map { it.name.english() })
    }

    @Test fun theBusiestHourIsOfAnAverageWeek() {
        // Eight days: Monday came round twice, so its three hours are less than Tuesday's two.
        val hours = MutableList(168) { 0L }.also { it[20] = 3 * hour; it[24 + 21] = 2 * hour }
        assertEquals("Busiest hour: Tuesday, 21:00", stats(monday - 7, monday, hours = hours).busiest?.english()?.replace("9:00 PM", "21:00"))
        assertNull(stats(monday - 7, monday).busiest)
    }

    @Test fun comparedWithTheTimeBefore() {
        fun change(now: Long, was: Long?) = stats(0, 1, before = was, watched = now).change(StatsPeriod.MONTH)?.english()
        assertEquals("12% more than in the 30 days before", change(112, 100))
        assertEquals("50% less than in the 30 days before", change(50, 100))
        assertEquals("The same as in the 30 days before", change(100, 100))
        assertNull(change(100, 0))
        assertNull(change(100, null))
    }

    @Test fun mostWatchedByTimeOrByPeople() {
        val long = StatsTitle("a", "Long", ItemKind.SERIES, 42 * hour, 2)
        val popular = StatsTitle("b", "Popular", ItemKind.MOVIE, 9 * hour, 5)
        val s = stats(0, 1, titles = listOf(popular, long))
        assertEquals(listOf(long, popular), s.top(StatsOrder.TIME))
        assertEquals(listOf(popular, long), s.top(StatsOrder.PEOPLE))
        assertEquals("Show · 42 hours · 2 people", long.detail.english())
        assertEquals("Film · 9 hours · 5 people", popular.detail.english())
    }

    @Test fun hoursHoweverMany() {
        assertEquals("130 hours", ServerStats.time(130 * hour).english())
        assertEquals("2 hours", ServerStats.time(hour + 40 * 60_000).english())
        assertEquals("1 hour", ServerStats.time(hour).english())
        assertEquals("59 minutes", ServerStats.time(hour - 1).english())
    }
}
