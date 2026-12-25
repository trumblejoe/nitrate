package dev.nitrate.core.model

import dev.nitrate.core.words.Weekday
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/** Labels for episodes the library doesn't have yet. */
object AirDates {
    /** A month's short name ([month] 1 to 12). */
    fun month(month: Int): Words = when (month) {
        1 -> words("month_short_1")
        2 -> words("month_short_2")
        3 -> words("month_short_3")
        4 -> words("month_short_4")
        5 -> words("month_short_5")
        6 -> words("month_short_6")
        7 -> words("month_short_7")
        8 -> words("month_short_8")
        9 -> words("month_short_9")
        10 -> words("month_short_10")
        11 -> words("month_short_11")
        else -> words("month_short_12")
    }

    /** "Fri 21 Nov", from a date (air dates are whole days, kept in UTC). */
    fun short(epochMs: Long): Words {
        val (_, month, day, weekday) = civil(epochMs)
        return words("airdate_short", Weekday((weekday + 1) % 7, short = true), day, month(month))
    }

    /** "4 Mar 2018". */
    fun full(epochMs: Long): Words {
        val (year, month, day) = civil(epochMs)
        return words("airdate_full", day, month(month), year)
    }

    /** The year of a date. */
    fun year(epochMs: Long): Int = civil(epochMs).year

    /** Days since 1970-01-01 of a moment, [offsetMs] east of UTC. */
    fun dayNumber(epochMs: Long, offsetMs: Long = 0): Long = (epochMs + offsetMs).floorDiv(86_400_000L)

    data class Civil(val year: Int, val month: Int, val day: Int, val weekday: Int)

    /** The calendar date of [epochMs] in UTC; [Civil.weekday] 0 = Monday. */
    fun civil(epochMs: Long): Civil {
        val days = epochMs.floorDiv(86_400_000L)
        // Civil date from days since 1970-01-01 (Howard Hinnant's algorithm).
        val z = days + 719_468
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val day = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val month = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val year = (yoe + era * 400 + (if (month <= 2) 1 else 0)).toInt()
        val weekday = (days + 3).mod(7L).toInt() // 1970-01-01 was a Thursday
        return Civil(year, month, day, weekday)
    }

    /** How long after its (UTC) air date began an episode may still be airing: a day's evening in the Americas is the next day in UTC. */
    private const val AIRING_MS = 36 * 3_600_000L

    /** "Airs Fri 21 Nov" for an episode still to come, "Missing" for one that aired but isn't here, else null. */
    fun status(item: MediaItem, nowMs: Long): dev.nitrate.core.words.Words? {
        if (!item.isMissing) return null
        val at = item.premiereDateMs
        return if (at != null && at > nowMs - AIRING_MS) dev.nitrate.core.words.words("air_airs", short(at)) else dev.nitrate.core.words.words("air_missing")
    }

    /** A [month]'s name in full, 1 to 12. */
    fun monthName(month: Int): Words = when (month) {
        1 -> words("month_1")
        2 -> words("month_2")
        3 -> words("month_3")
        4 -> words("month_4")
        5 -> words("month_5")
        6 -> words("month_6")
        7 -> words("month_7")
        8 -> words("month_8")
        9 -> words("month_9")
        10 -> words("month_10")
        11 -> words("month_11")
        else -> words("month_12")
    }
}
