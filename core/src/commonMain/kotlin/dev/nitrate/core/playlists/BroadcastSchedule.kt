package dev.nitrate.core.playlists

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.words.DayDate
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/** A title on a broadcast schedule: the day it comes round, and the day it first aired (days since 1 January 1970). */
data class BroadcastPart(val itemId: String, val day: Long, val airedDay: Long? = null)

/**
 * The broadcast schedule of a playlist (or, in a watch group, a show) from [startYear] on: each title
 * on its original weekday and time of year (the Companion's `BroadcastDates`). Followed by a person
 * ([PlaylistRecord.startYear]) or by a watch group (`GroupSchedule.broadcasts`), each from their own
 * year and with their own place in it; the playlist and its order stay as they are. [parts]: what this
 * user can watch, in the order it comes round. [suits]: whether it has one to follow at all.
 */
data class BroadcastSchedule(val titleId: String, val startYear: Int, val parts: List<BroadcastPart>, val suits: Boolean = true) {
    private val days = parts.associate { it.itemId to it.day }

    /** The day [itemId] comes round, if it's on the schedule. */
    fun dayOf(itemId: String): Long? = days[itemId]

    val firstDay: Long? get() = parts.firstOrNull()?.day
    val lastDay: Long? get() = parts.lastOrNull()?.day

    /** [entries] in the order they come round (a season released at once is spread out, with what came out meanwhile between); any with no day last. */
    fun arrange(entries: List<MediaItem>): List<MediaItem> {
        val place = parts.withIndex().associate { it.value.itemId to it.index }
        return entries.sortedBy { place[it.id] ?: Int.MAX_VALUE }
    }

    companion object {
        /** The Companion feature it needs. */
        const val FEATURE = "broadcastschedules"

        /** The start years offered, from "what's on now" of one begun long ago to one years off. */
        fun years(thisYear: Int): IntRange = thisYear - 20..thisYear + 10
    }
}

/** What the apps call following a broadcast schedule, and what's done with it. */
object BroadcastWords {
    val title = words("broadcast_title")
    val about = words("broadcast_about")

    /** The choice of a playlist's pace: the user's (or group's) own, or its broadcast schedule. */
    val ownPace = words("broadcast_own_pace")
    val ownPaceNote = words("broadcast_own_pace_note")
    val groupPaceNote = words("broadcast_group_pace_note")
    val follow = words("broadcast_follow")
    val change = words("broadcast_change")

    /** The two ways of watching a playlist at once, as its page's switch names them. */
    val runOwnPace = words("broadcast_run_own_pace")
    val runSchedule = words("broadcast_run_schedule")

    /** Starting one where something was watched already. */
    val beginFresh = words("broadcast_begin_fresh")
    val carryOver = words("broadcast_carry_over")

    /** Stopping one while the own pace has progress of its own. */
    val stopNote = words("broadcast_stop_note")

    /** A group's schedule is changed by vote, like the rest of it. */
    val askGroup = words("broadcast_ask_group")
    val asked = words("broadcast_asked")
    val save = words("broadcast_save")
    val notSuited = words("broadcast_not_suited")
    val coming = words("broadcast_coming")
    val today = words("broadcast_today")
    val joinNow = words("broadcast_join_now")
    val joinNote = words("broadcast_join_note")

    /** "Start in 2027". */
    fun startsIn(year: Int) = words("broadcast_start_in", year)
    val earlier = words("broadcast_year_earlier")
    val later = words("broadcast_year_later")

    /** "Monday 8 March 2027 to Wednesday 17 May 2034". */
    fun dates(schedule: BroadcastSchedule): Words? {
        val first = schedule.firstDay ?: return null
        return words("broadcast_dates", DayDate(first), DayDate(schedule.lastDay ?: first))
    }

    /** "Watch S1:E3 now", ahead of its day. */
    fun watchNow(item: MediaItem) = words("broadcast_watch_now", dev.nitrate.core.partners.TogetherRow.shortLabel(item))

    /** A title in the coming weeks: "The Night Reel S1:E3" (never an episode's name), or a film's. */
    fun title(item: MediaItem): String = if (item.kind == ItemKind.EPISODE) listOfNotNull(item.seriesName, dev.nitrate.core.partners.TogetherRow.shortLabel(item)).joinToString(" ") else item.name
}

/** One day of a schedule's coming weeks: what comes round on it. */
data class BroadcastDay(val day: Long, val items: List<MediaItem>)

/**
 * Where someone is with a broadcast [schedule] on day [today]: [listed] are the playlist's titles as
 * watched in it (by its own record, or a watch group's). Nothing is ever skipped or moved: what's overdue waits,
 * and anything can be watched ahead of its day.
 */
class BroadcastPace(val schedule: BroadcastSchedule, listed: List<MediaItem>, private val today: Long) {
    /** Its titles in the order they come round. */
    val entries: List<MediaItem> = schedule.arrange(listed)

    /** What to watch next, due or not (null: all of it watched). */
    val next: MediaItem? = PlaylistPlaces.nextUp(entries)
    private val nextAt = next?.let { n -> entries.indexOfFirst { it.id == n.id } } ?: -1
    val nextDay: Long? = next?.let { schedule.dayOf(it.id) }

    /** Whether something waits to be watched now (a title without a day is never held back). */
    val isDue: Boolean get() = next?.let { isOut(it.id) } == true

    /** How many are due and not watched, from [next] on. */
    val waiting: Int = if (nextAt < 0) 0 else entries.drop(nextAt).count { !it.user.played && isOut(it.id) }

    /** What isn't watched after [next]: held back elsewhere (a movie night's deal). */
    val ahead: Set<String> get() = entries.drop(nextAt + 1).filterNot { it.user.played }.map { it.id }.toSet()

    /** Whether anything on it was watched or part-watched. */
    val started: Boolean = PlaylistPlaces.started(entries)

    fun isOut(itemId: String): Boolean = schedule.dayOf(itemId)?.let { it <= today } != false

    /**
     * The last title that came round before today, for someone joining late: watched up to it, they
     * start from what's on now. Null once anything is watched, or with nothing to miss.
     */
    val joinAfter: MediaItem? = if (started) null else entries.lastOrNull { e -> schedule.dayOf(e.id)?.let { it < today } == true }

    /**
     * "Due tonight", "2 to catch up on"; with nothing due, when the next one is: "Next: Tuesday 12
     * October", "Season 3 premieres Tuesday 26 September 2028", "Premieres Monday 8 March".
     */
    val line: Words get() {
        val n = next ?: return words("broadcast_finished")
        val day = nextDay
        if (day == null || day <= today) return if (waiting == 1 && day == today) words("broadcast_due_tonight") else plural("broadcast_catch_up", waiting, waiting)
        val date = DayDate(day)
        if (nextAt == 0) return words("broadcast_premieres", date)
        val season = n.seasonNumber
        val opens = n.kind == ItemKind.EPISODE && season != null && season > 0 && entries.take(nextAt).none { it.seriesId == n.seriesId && it.seasonNumber == season }
        if (!opens) return words("broadcast_next", date)
        val several = entries.distinctBy { it.seriesId }.size > 1
        return when {
            several && season == 1 -> words("broadcast_show_premieres", n.seriesName.orEmpty(), date)
            several -> words("broadcast_show_season_premieres", n.seriesName.orEmpty(), season!!, date)
            else -> words("broadcast_season_premieres", season!!, date)
        }
    }

    /** [line] as short as a card needs it (the show and season are on the card): "Due tonight", "2 to catch up on", "Next: Tue 12 Oct". */
    val cardNote: dev.nitrate.core.model.ScheduleNote get() {
        val day = nextDay?.takeIf { it > today } ?: return dev.nitrate.core.model.ScheduleNote(line)
        val date = DayDate(day, short = true)
        return dev.nitrate.core.model.ScheduleNote(if (nextAt == 0) words("broadcast_premieres", date) else words("broadcast_next", date), waiting = true)
    }

    /** What comes round in the next [WEEKS] weeks, today's included; with nothing in them, the next day something does. */
    val coming: List<BroadcastDay> get() {
        val byDay = entries.mapNotNull { e -> schedule.dayOf(e.id)?.takeIf { it >= today }?.let { it to e } }
            .groupBy({ it.first }, { it.second }).map { (day, items) -> BroadcastDay(day, items) }.sortedBy { it.day }
        return byDay.filter { it.day < today + WEEKS * 7 }.ifEmpty { byDay.take(1) }.take(MOST_DAYS)
    }

    /**
     * Whether it belongs on Home now, for someone who last sat in it at [lastSatDay] (null: never):
     * something is due, or everything out so far is watched and more is to come; one begun and then left alone for [FORGOTTEN_DAYS] since then, and since what's
     * next came round, is let go.
     */
    fun onHome(lastSatDay: Long?): Boolean {
        if (next == null) return false
        if (!isDue) return true
        return !started || today - maxOf(nextDay ?: 0, lastSatDay ?: nextDay ?: today) <= FORGOTTEN_DAYS
    }

    companion object {
        const val WEEKS = 6
        const val MOST_DAYS = 12
        const val FORGOTTEN_DAYS = 60
    }
}
