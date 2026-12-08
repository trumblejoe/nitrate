package dev.nitrate.core.family

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.Clock
import kotlinx.serialization.Serializable

/**
 * A child's limits (Settings → Family → a child's profile): a daily allowance of video, a bedtime
 * and a wake-up time, whether "One more" is offered at bedtime, and the wind-down. Times are minutes
 * after midnight, local time. Music and audiobooks never count.
 */
@Serializable
data class ChildLimits(
    /** Minutes a school day (Monday to Friday); null: no limit. */
    val schoolDayMinutes: Int? = 90,
    /** Minutes a day at the weekend; null: no limit. */
    val weekendMinutes: Int? = 180,
    /** null: no bedtime. */
    val bedtime: Int? = 19 * 60 + 30,
    val wakeUp: Int = 7 * 60,
    /** "One more" at bedtime: an episode this short at most (minutes); null: never offered. */
    val oneMoreMinutes: Int? = 15,
    /** The last few minutes dimmer and quieter. */
    val windDown: Boolean = true,
) {
    /** Today's allowance in minutes ([weekend]: Saturday or Sunday), or null for no limit. */
    fun allowance(weekend: Boolean): Int? = if (weekend) weekendMinutes else schoolDayMinutes

    /** Whether [minuteOfDay] is between bedtime and wake-up (across midnight when bedtime is later). */
    fun asleep(minuteOfDay: Int): Boolean {
        val bed = bedtime ?: return false
        return if (bed > wakeUp) minuteOfDay >= bed || minuteOfDay < wakeUp else minuteOfDay in bed until wakeUp
    }

    /** Minutes until bedtime from [minuteOfDay] (0 once it's bedtime), or null with no bedtime. */
    fun untilBedtime(minuteOfDay: Int): Int? {
        val bed = bedtime ?: return null
        if (asleep(minuteOfDay)) return 0
        return ((bed - minuteOfDay) + 24 * 60) % (24 * 60)
    }
}

/** Where a child stands right now, which every screen and play path goes by. */
data class TimeStatus(
    /** Minutes of video left today (allowance + extra − watched), or null for no limit. */
    val minutesLeft: Int?,
    /** Minutes until bedtime, or null with no bedtime. */
    val untilBedtime: Int?,
    /** Out of time or past bedtime: nothing new starts without a grown-up. */
    val stopped: Boolean,
    /** Why it stopped (or soon will): bedtime or the day's allowance. */
    val reason: StopReason?,
) {
    /** Minutes until it stops, whichever comes first; null when nothing is coming. */
    val minutesToStop: Int? get() = listOfNotNull(minutesLeft, untilBedtime).minOrNull()

    /** Ten minutes or less to go: the quiet note ("Bedtime in 10 minutes"). */
    val warn: Boolean get() = !stopped && (minutesToStop ?: Int.MAX_VALUE) <= ScreenTime.WARN_MINUTES
}

enum class StopReason { BEDTIME, ALLOWANCE }

/** What to do with the title playing when time runs out. */
enum class AtStop {
    /** Let it finish (an episode, or a film nearly over), then stop. */
    FINISH,
    /** Wind down, pause here, and carry on from here next time (a long film). */
    PAUSE,
}

object ScreenTime {
    const val WARN_MINUTES = 10
    /** The wind-down: the last five minutes, dimming to 60% and down by a third in sound. */
    const val WIND_DOWN_MS = 5 * 60_000L
    const val DIM_TO = 0.6f
    const val QUIETER_TO = 0.67f
    /** A film this close to its end at bedtime finishes. */
    const val FILM_FINISH_MS = 30 * 60_000L

    /**
     * Where a child stands at [minuteOfDay] on a [weekend] day, having watched [watchedMs] today
     * with [extraMs] given by a grown-up today. [noLimitsUntilMorning]: "No limits until morning".
     */
    fun status(limits: ChildLimits, minuteOfDay: Int, weekend: Boolean, watchedMs: Long, extraMs: Long, noLimitsUntilMorning: Boolean = false): TimeStatus {
        if (noLimitsUntilMorning) return TimeStatus(null, null, stopped = false, reason = null)
        val allowance = limits.allowance(weekend)
        val left = allowance?.let { ((it * 60_000L + extraMs - watchedMs) / 60_000L).toInt().coerceAtLeast(0) }
        val bed = limits.untilBedtime(minuteOfDay)
        // Extra time given at bedtime pushes bedtime back by as much.
        val bedLeft = bed?.let { if (it == 0 && extraMs > 0) null else it }
        val reason = when {
            bedLeft == 0 -> StopReason.BEDTIME
            left == 0 -> StopReason.ALLOWANCE
            bedLeft != null && (left == null || bedLeft <= left) -> StopReason.BEDTIME
            left != null -> StopReason.ALLOWANCE
            else -> null
        }
        return TimeStatus(left, bedLeft, stopped = bedLeft == 0 || left == 0, reason = reason)
    }

    /**
     * What happens to the title playing when time runs out: an episode (or anything with less than
     * half an hour to go) finishes; a long film winds down and pauses, to carry on next time.
     */
    fun atStop(isEpisode: Boolean, remainingMs: Long): AtStop =
        if (isEpisode || remainingMs <= FILM_FINISH_MS) AtStop.FINISH else AtStop.PAUSE

    /** Whether "One more" is offered for [next] lasting [nextMs]: only at bedtime, when allowed and short enough. */
    fun offersOneMore(limits: ChildLimits, reason: StopReason?, nextMs: Long?, usedOneMore: Boolean): Boolean {
        val most = limits.oneMoreMinutes ?: return false
        return reason == StopReason.BEDTIME && !usedOneMore && nextMs != null && nextMs <= most * 60_000L
    }

    /** How bright and loud the picture is with [remainingMs] of the last title left (1 = as it was). */
    fun windDown(limits: ChildLimits, remainingMs: Long): Pair<Float, Float> {
        if (!limits.windDown || remainingMs >= WIND_DOWN_MS) return 1f to 1f
        val t = 1f - (remainingMs.coerceAtLeast(0).toFloat() / WIND_DOWN_MS)
        return (1f - (1f - DIM_TO) * t) to (1f - (1f - QUIETER_TO) * t)
    }

    /** Home's corner on a child's profile: "35 min left today · Bedtime 7:30 PM" (either alone), or null when there's nothing to say. */
    fun homeLabel(limits: ChildLimits, status: TimeStatus): Words? {
        if (status.stopped) return null
        return listOfNotNull(
            status.minutesLeft?.let { words("st_left_today", minutesLabel(it)) },
            limits.bedtime?.takeIf { status.untilBedtime != null }?.let { words("st_bedtime", clockLabel(it)) },
        ).takeIf { it.isNotEmpty() }?.joined()
    }

    /** "1 h 30", "35 min". */
    fun minutesLabel(minutes: Int): Words = when {
        minutes >= 60 && minutes % 60 == 0 -> words("st_hours", minutes / 60)
        minutes >= 60 -> words("st_hours_minutes", minutes / 60, minutes % 60)
        else -> words("st_minutes", minutes)
    }

    /** "7:30 PM" from minutes after midnight. */
    fun clockLabel(minuteOfDay: Int): Words = Words.of(Clock(minuteOfDay / 60 % 24, minuteOfDay % 60))
}

/**
 * A child's day so far: what was watched, the extra time a grown-up gave, "No limits until morning",
 * and whether tonight's "One more" was used. A day runs from wake-up to wake-up, so time given at
 * bedtime lasts past midnight.
 */
@Serializable
data class ChildDay(
    val day: String = "",
    val watchedMs: Long = 0,
    val extraMs: Long = 0,
    val freeUntilMorning: Boolean = false,
    val usedOneMore: Boolean = false,
) {
    /** This day's record, or a fresh one once [today] has begun. */
    fun on(today: String): ChildDay = if (day == today) this else ChildDay(today)

    companion object {
        /** The day a moment belongs to ([localMs]: local time in ms since the epoch): "2026-12-04", from wake-up on. */
        fun dayOf(localMs: Long, wakeUp: Int): String {
            val days = (localMs - wakeUp * 60_000L).floorDiv(86_400_000L)
            return civil(days)
        }

        /** Minutes after local midnight. */
        fun minuteOfDay(localMs: Long): Int = (localMs.mod(86_400_000L) / 60_000L).toInt()

        /** Whether [localMs] falls on a Saturday or Sunday (1970-01-01 was a Thursday). */
        fun weekend(localMs: Long): Boolean = (localMs.floorDiv(86_400_000L) + 4).mod(7L).let { it == 6L || it == 0L }

        // Days since 1970-01-01 to a date (Howard Hinnant's civil_from_days).
        private fun civil(days: Long): String {
            val z = days + 719468
            val era = z.floorDiv(146097L)
            val doe = z - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val d = doy - (153 * mp + 2) / 5 + 1
            val m = if (mp < 10) mp + 3 else mp - 9
            val y = yoe + era * 400 + if (m <= 2) 1 else 0
            return "$y-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
        }
    }
}

/** The choices Settings → Family offers for a child's limits, each pressed through in turn. */
object ChildChoices {
    val allowance: List<Int?> = listOf(30, 45, 60, 90, 120, 180, 240, null)
    val bedtime: List<Int?> = (18 * 60..21 * 60 + 30 step 30).toList() + listOf(null)
    val wakeUp: List<Int> = (6 * 60..9 * 60 step 30).toList()
    val oneMore: List<Int?> = listOf(10, 15, 20, 30, null)

    /** The choice after [current] (round to the start); one not on the list goes to the first. */
    fun <T> next(choices: List<T>, current: T): T = choices[(choices.indexOf(current) + 1) % choices.size]

    fun allowanceLabel(minutes: Int?): Words = minutes?.let { ScreenTime.minutesLabel(it) } ?: words("st_no_limit")
    fun bedtimeLabel(minute: Int?): Words = minute?.let { ScreenTime.clockLabel(it) } ?: words("st_no_bedtime")
    fun oneMoreLabel(minutes: Int?): Words = minutes?.let { words("st_up_to", it) } ?: words("st_never")

    /** "1 h 30 · bedtime 7:30 PM", for a child's line in the list. */
    fun summary(limits: ChildLimits): Words = listOfNotNull(
        limits.schoolDayMinutes?.let { words("st_school_days", ScreenTime.minutesLabel(it)) },
        limits.bedtime?.let { words("st_bedtime_lower", ScreenTime.clockLabel(it)) },
    ).takeIf { it.isNotEmpty() }?.joined() ?: words("st_no_limits")
}

/** A child's profile kept on the Companion: whose account, which display profile, its name and limits. */
data class FamilyChild(val userId: String, val userName: String, val profileId: String, val name: String, val limits: ChildLimits)

/** A child's day on the Companion, every device's minutes added up. */
data class FamilyDay(val watchedMs: Long, val extraMs: Long, val freeUntilMorning: Boolean, val usedOneMore: Boolean, val devices: Map<String, Long> = emptyMap())
