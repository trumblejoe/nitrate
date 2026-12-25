package dev.nitrate.core.channels

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playlists.PlaylistPlaces
import dev.nitrate.core.words.DayDate
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/** A title of a broadcast channel: the day it comes round on it, and the day it first aired (days since 1 January 1970). */
data class BroadcastPart(val itemId: String, val day: Long, val airedDay: Long? = null)

/**
 * A channel at broadcast pace ([HouseChannel.startYear]): one playlist or show, each title on its own
 * weekday and time of year from the start year on (the Companion's `BroadcastDates`). To the apps it's
 * a list like a playlist (its page, its record, groups on it), read by the channel's id; the playlist
 * it's made from keeps its own. [parts]: what this user can watch, in the order it comes round.
 */
data class BroadcastChannel(val channel: HouseChannel, val parts: List<BroadcastPart>) {
    val id get() = channel.id
    private val days = parts.associate { it.itemId to it.day }

    /** The day [itemId] comes round, if it's on the channel. */
    fun dayOf(itemId: String): Long? = days[itemId]

    /** What the channel shows next from [today] on, for a list of channels (nobody's own place in it); null once it's over. */
    fun nextLine(today: Long): Words? {
        val next = parts.firstOrNull { it.day >= today } ?: return null
        return when {
            next.day == today -> words("broadcast_tonight")
            next == parts.first() -> words("broadcast_premieres", DayDate(next.day))
            else -> words("broadcast_next", DayDate(next.day))
        }
    }

    companion object {
        /** The Companion feature it needs. */
        const val FEATURE = "broadcastchannels"

        /** The start years offered, from "what's on now" of one begun long ago to one years off. */
        fun years(thisYear: Int): IntRange = thisYear - 20..thisYear + 10
    }
}

/** What following a playlist or show at broadcast pace would be: whether it suits, how many titles, its first day and last. */
data class BroadcastPreview(val suits: Boolean, val count: Int, val firstDay: Long?, val lastDay: Long?)

/** What the apps call following something at broadcast pace, and what's done with it. */
object BroadcastWords {
    val follow = words("broadcast_follow")
    val about = words("broadcast_about")
    val newChannel = words("broadcast_new_channel")
    val create = words("broadcast_create")
    val notSuited = words("broadcast_not_suited")
    val coming = words("broadcast_coming")
    val today = words("broadcast_today")
    val joinNow = words("broadcast_join_now")
    val joinNote = words("broadcast_join_note")
    val watchWith = words("broadcast_watch_with")
    val edit = words("broadcast_edit")

    /** Adding a channel to a group with other titles. */
    val ownGroup = words("broadcast_own_group")

    /** "Start in 2027". */
    fun startsIn(year: Int) = words("broadcast_start_in", year)
    val earlier = words("broadcast_year_earlier")
    val later = words("broadcast_year_later")

    /** "Monday 8 March 2027 to Wednesday 17 May 2034". */
    fun dates(preview: BroadcastPreview): Words? {
        val first = preview.firstDay ?: return null
        return words("broadcast_dates", DayDate(first), DayDate(preview.lastDay ?: first))
    }

    /** "Watch S1:E3 now", ahead of its day. */
    fun watchNow(item: MediaItem) = words("broadcast_watch_now", dev.nitrate.core.partners.TogetherRow.shortLabel(item))

    /** A title in the coming weeks: "The Night Reel S1:E3" (never an episode's name), or a film's. */
    fun title(item: MediaItem): String = if (item.kind == ItemKind.EPISODE) listOfNotNull(item.seriesName, dev.nitrate.core.partners.TogetherRow.shortLabel(item)).joinToString(" ") else item.name
}

/** One day of a channel's coming weeks: what comes round on it. */
data class BroadcastDay(val day: Long, val items: List<MediaItem>)

/**
 * Where someone is with a broadcast [channel] on day [today]: [entries] are its titles as watched on
 * it (by its own record, or a watch group's). Nothing is ever skipped or moved: what's overdue waits,
 * and anything can be watched ahead of its day.
 */
class BroadcastPace(val channel: BroadcastChannel, private val entries: List<MediaItem>, private val today: Long) {
    /** What to watch next, due or not (null: all of it watched). */
    val next: MediaItem? = PlaylistPlaces.nextUp(entries)
    private val nextAt = next?.let { n -> entries.indexOfFirst { it.id == n.id } } ?: -1
    val nextDay: Long? = next?.let { channel.dayOf(it.id) }

    /** Whether something waits to be watched now. */
    val isDue: Boolean get() = nextDay?.let { it <= today } == true

    /** How many are due and not watched, from [next] on. */
    val waiting: Int = if (nextAt < 0) 0 else entries.drop(nextAt).count { !it.user.played && isOut(it.id) }

    /** What isn't watched after [next]: held back elsewhere (a movie night's deal). */
    val ahead: Set<String> get() = entries.drop(nextAt + 1).filterNot { it.user.played }.map { it.id }.toSet()

    /** Whether anything on it was watched or part-watched. */
    val started: Boolean = PlaylistPlaces.started(entries)

    fun isOut(itemId: String): Boolean = channel.dayOf(itemId)?.let { it <= today } != false

    /**
     * The last title that came round before today, for someone joining late: watched up to it, they
     * start from what's on now. Null once anything is watched, or with nothing to miss.
     */
    val joinAfter: MediaItem? = if (started) null else entries.lastOrNull { e -> channel.dayOf(e.id)?.let { it < today } == true }

    /**
     * "Due tonight", "2 to catch up on"; with nothing due, when the next one is: "Next: Tuesday 12
     * October", "Season 3 premieres Tuesday 26 September 2028", "Premieres Monday 8 March".
     */
    val line: Words get() {
        val n = next ?: return words("broadcast_finished")
        val day = nextDay ?: return words("broadcast_finished")
        if (day <= today) return if (waiting == 1 && day == today) words("broadcast_due_tonight") else plural("broadcast_catch_up", waiting, waiting)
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

    /** What comes round in the next [WEEKS] weeks, today's included; with nothing in them, the next day something does. */
    val coming: List<BroadcastDay> get() {
        val byDay = entries.mapNotNull { e -> channel.dayOf(e.id)?.takeIf { it >= today }?.let { it to e } }
            .groupBy({ it.first }, { it.second }).map { (day, items) -> BroadcastDay(day, items) }.sortedBy { it.day }
        return byDay.filter { it.day < today + WEEKS * 7 }.ifEmpty { byDay.take(1) }.take(MOST_DAYS)
    }

    /**
     * Whether it belongs on Home now, for someone who last sat in it at [lastSatDay] (null: never):
     * something is due, and it's being followed (or has just premiered); one left alone for
     * [FORGOTTEN_DAYS] since then, and since what's next came round, is let go.
     */
    fun onHome(lastSatDay: Long?): Boolean {
        val day = nextDay ?: return false
        if (day > today) return false
        if (!started) return today - day < PREMIERE_DAYS
        return today - maxOf(day, lastSatDay ?: day) <= FORGOTTEN_DAYS
    }

    companion object {
        const val WEEKS = 6
        const val MOST_DAYS = 12
        const val PREMIERE_DAYS = 7
        const val FORGOTTEN_DAYS = 60
    }
}
