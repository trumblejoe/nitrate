package dev.nitrate.core.model

/** Labels for episodes the library doesn't have yet. */
object AirDates {
    private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** "Fri 21 Nov", from a date (air dates are whole days, kept in UTC). */
    fun short(epochMs: Long): String {
        val (_, month, day, weekday) = civil(epochMs)
        return "${DAYS[weekday]} $day ${MONTHS[month - 1]}"
    }

    /** "4 Mar 2018". */
    fun full(epochMs: Long): String {
        val (year, month, day) = civil(epochMs)
        return "$day ${MONTHS[month - 1]} $year"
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

    /** "Airs Fri 21 Nov" for an episode still to come, "Missing" for one that aired but isn't here, else null. */
    fun status(item: MediaItem, nowMs: Long): dev.nitrate.core.words.Words? {
        if (!item.isMissing) return null
        val at = item.premiereDateMs
        return if (at != null && at > nowMs - 86_400_000L) dev.nitrate.core.words.words("air_airs", short(at)) else dev.nitrate.core.words.words("air_missing")
    }
}
