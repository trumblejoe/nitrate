package dev.nitrate.core.playlists

import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

enum class BreakUnit(val ms: Long) { DAY(86_400_000L), WEEK(7 * 86_400_000L), MONTH(30 * 86_400_000L) }

/**
 * A break an admin put in a playlist, after the entry [afterId] (a title, or a show or season put in whole):
 * [amount] [unit]s to wait before what follows, counted from finishing that entry in the playlist; 0: a place
 * to stop, with no countdown. Recommended only: anything can be played meanwhile, and a break marked watched
 * (its [id] in the playlist's record) is passed.
 */
data class PlaylistBreak(val id: String, val afterId: String, val amount: Int = 0, val unit: BreakUnit = BreakUnit.DAY) {
    val timed: Boolean get() = amount > 0
    val lengthMs: Long get() = amount * unit.ms

    /** "1-week break", or "Break" with no countdown. */
    val name: Words get() = when {
        !timed -> words("plbreak_name")
        unit == BreakUnit.DAY -> plural("plbreak_days", amount, amount)
        unit == BreakUnit.WEEK -> plural("plbreak_weeks", amount, amount)
        else -> plural("plbreak_months", amount, amount)
    }

    companion object {
        const val MAX_AMOUNT = 30
    }
}

/** What an admin said about a playlist, for everyone who can see it: that it's the one to watch, and its breaks (Companion `playlistguides`). */
data class PlaylistGuide(val playlistId: String, val recommended: Boolean = false, val breaks: List<PlaylistBreak> = emptyList()) {
    /** With [to] in place of any break after the same entry. */
    fun with(to: PlaylistBreak) = copy(breaks = breaks.filter { it.id != to.id && it.afterId != to.afterId } + to)
    fun without(breakId: String) = copy(breaks = breaks.filter { it.id != breakId })
    fun after(entryId: String): PlaylistBreak? = breaks.firstOrNull { it.afterId == entryId }

    companion object {
        /** The Companion keeps guides, and tells everyone who can see the playlist. */
        const val FEATURE = "playlistguides"
    }
}

/** Where someone is with a break: not there yet, waiting (until [Waiting.endsAtMs]; null: a place to stop, nothing to wait for), or past it. */
sealed interface BreakPlace {
    data object Ahead : BreakPlace
    data class Waiting(val endsAtMs: Long?) : BreakPlace
    data object Past : BreakPlace
}

/** A break being waited out, and what follows it. */
data class BreakNow(val pause: PlaylistBreak, val endsAtMs: Long, val next: MediaItem)

/** The rules for a playlist's breaks, by its own record ([PlaylistRecords.apply]d entries and the record's watched ids). */
object PlaylistBreaks {
    /** The entry [pause] comes after: a show or season put in whole ends with its last episode. -1: no longer in the playlist. */
    fun anchor(entries: List<MediaItem>, pause: PlaylistBreak): Int =
        entries.indexOfLast { it.id == pause.afterId || it.seriesId == pause.afterId || it.seasonId == pause.afterId }

    fun place(pause: PlaylistBreak, entries: List<MediaItem>, watched: Set<String>, nowMs: Long): BreakPlace {
        val at = anchor(entries, pause)
        if (at < 0) return BreakPlace.Ahead
        if (pause.id in watched) return BreakPlace.Past
        val last = PlaylistPlaces.lastPlayed(entries)
        // Just finished what's before it: the break counts from then.
        if (last == at && entries[at].user.played) {
            if (!pause.timed) return BreakPlace.Waiting(null)
            val ends = (entries[at].user.lastPlayedMs ?: 0L) + pause.lengthMs
            return if (nowMs < ends) BreakPlace.Waiting(ends) else BreakPlace.Past
        }
        val furthest = maxOf(last ?: -1, entries.indexOfLast { it.user.played })
        return if (furthest > at) BreakPlace.Past else BreakPlace.Ahead
    }

    /** The break counting down now, if any: what carrying on in the playlist comes to first. */
    fun now(guide: PlaylistGuide?, entries: List<MediaItem>, watched: Set<String>, nowMs: Long): BreakNow? {
        val next = PlaylistPlaces.nextUp(entries) ?: return null
        return guide?.breaks.orEmpty().firstNotNullOfOrNull { b ->
            val ends = (place(b, entries, watched, nowMs) as? BreakPlace.Waiting)?.endsAtMs ?: return@firstNotNullOfOrNull null
            BreakNow(b, ends, next)
        }
    }

    /** Whether playback stops after [entries]' [at] rather than rolling on: a break comes there, not marked watched. */
    fun stopsAfter(guide: PlaylistGuide?, entries: List<MediaItem>, at: Int, watched: Set<String>): Boolean =
        guide?.breaks.orEmpty().any { it.id !in watched && anchor(entries, it) == at }

    /** How long after [entries]' [at] was finished it's still being rested from (0: no break there). */
    fun restMs(guide: PlaylistGuide?, entries: List<MediaItem>, at: Int): Long =
        guide?.breaks.orEmpty().filter { anchor(entries, it) == at }.maxOfOrNull { it.lengthMs } ?: 0L

    /** The breaks after [itemId]'s place, which "unwatched from here" brings back with the entries. */
    fun from(guide: PlaylistGuide?, entries: List<MediaItem>, itemId: String): Set<String> {
        val first = entries.indexOfFirst { it.id == itemId || it.seriesId == itemId || it.seasonId == itemId }
        return if (first < 0) emptySet() else guide?.breaks.orEmpty().filter { anchor(entries, it) >= first }.map { it.id }.toSet()
    }

    /** "3 days left", "5 hours left", "20 minutes left": rounded up, so it never says less than there is. */
    fun left(endsAtMs: Long, nowMs: Long): Words {
        val ms = (endsAtMs - nowMs).coerceAtLeast(1)
        fun of(unit: Long) = ((ms + unit - 1) / unit).toInt()
        return when {
            ms > 2 * DAY -> plural("plbreak_left_days", of(DAY), of(DAY))
            ms > HOUR -> plural("plbreak_left_hours", of(HOUR), of(HOUR))
            else -> plural("plbreak_left_minutes", of(MINUTE), of(MINUTE))
        }
    }

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR
}

/** One playlist's breaks as they stand at [atMs], for its page and wherever it's carried on from: its guide, its entries and what's marked watched by its own record. */
class PlaylistPauses(val guide: PlaylistGuide?, private val entries: List<MediaItem>, private val watched: Set<String>, private val atMs: Long) {
    /** The break counting down, which carrying on comes to first. */
    val now: BreakNow? = PlaylistBreaks.now(guide, entries, watched, atMs)

    fun place(pause: PlaylistBreak): BreakPlace = PlaylistBreaks.place(pause, entries, watched, atMs)

    fun markedWatched(pause: PlaylistBreak) = pause.id in watched

    /** Where the user is with it: "6 days left", "Starts when you finish the title before it", "A good place to stop", "Over". */
    fun line(pause: PlaylistBreak): Words = when (val p = place(pause)) {
        is BreakPlace.Waiting -> p.endsAtMs?.let { PlaylistBreaks.left(it, atMs) } ?: words("plbreak_stop")
        BreakPlace.Past -> words("plbreak_over")
        BreakPlace.Ahead -> if (pause.timed) words("plbreak_ahead") else words("plbreak_stop")
    }

    /** "Break: 6 days left", in Continue's place while one counts down. */
    val nowLine: Words? get() = now?.let { words("plbreak_now", PlaylistBreaks.left(it.endsAtMs, atMs)) }

    companion object {
        val NONE = PlaylistPauses(null, emptyList(), emptySet(), 0)
    }
}

/** What both apps call Recommended, a break and what's done with them. */
object PlaylistGuideWords {
    val recommended = words("plguide_recommended")
    val recommendedNote = words("plguide_recommended_note")
    val markWatched = words("plbreak_mark_watched")
    val markUnwatched = words("plbreak_mark_unwatched")
    val addAfter = words("plbreak_add_after")
    val change = words("plbreak_change")
    val remove = words("plbreak_remove")
    val noCountdown = words("plbreak_no_countdown")
    val days = words("plbreak_unit_days")
    val weeks = words("plbreak_unit_weeks")
    val months = words("plbreak_unit_months")
    val shorter = words("plbreak_shorter")
    val longer = words("plbreak_longer")
    val save = words("plbreak_save")
    val notSaved = words("plbreak_not_saved")
    fun next(title: Words) = words("plbreak_next", title)
    fun unit(unit: BreakUnit) = when (unit) {
        BreakUnit.DAY -> days
        BreakUnit.WEEK -> weeks
        BreakUnit.MONTH -> months
    }
}
