package dev.raven.core.playlists

import dev.raven.core.model.BreakNote
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.partners.GroupMarks
import dev.raven.core.partners.SessionWords
import dev.raven.core.partners.TogetherRow
import dev.raven.core.partners.WatchGroup
import dev.raven.core.partners.WatchPartners
import dev.raven.core.words.Words
import dev.raven.core.words.plural
import dev.raven.core.words.words

enum class BreakUnit(val ms: Long) { DAY(86_400_000L), WEEK(7 * 86_400_000L), MONTH(30 * 86_400_000L) }

/**
 * A break the Watch Order Playlists plugin puts in a playlist, after the entry [afterId] (a title, or a show or season put in whole):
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
}

/**
 * What the Companion, which keeps playlists in watch orders, says about one (the Watch Order Playlists plugin, on a server that still has it): that it's the one to watch, its breaks, and how many
 * of its titles aren't in the library ([missing]: told to admins only, 0 where they turned the label off) (`GET /Raven/WatchOrders/Guides`, or the plugin's `/WatchOrder/Guides`).
 */
data class PlaylistGuide(val playlistId: String, val recommended: Boolean = false, val breaks: List<PlaylistBreak> = emptyList(), val missing: Int = 0) {
    companion object {
        /** The Companion keeps the watch orders. */
        const val FEATURE = "watchorders"
    }
}

/**
 * Who may change a playlist (its titles, their order, its name, deleting it): whoever the server lets, but
 * one kept in a watch order only an admin. Everyone has a copy of their own there, which
 * the server would let them change, and it only puts back what was changed at its next run.
 */
object PlaylistEditing {
    fun allowed(fromPlugin: Boolean, isAdmin: Boolean, serverAllows: Boolean): Boolean = serverAllows && (isAdmin || !fromPlugin)
}

/**
 * Where someone is with a break: not there yet, waiting (until [Waiting.endsAtMs]; null: a place to stop,
 * nothing to wait for), there before others in the watch group ([WaitingFor]: it starts once they've
 * finished too), or past it.
 */
sealed interface BreakPlace {
    data object Ahead : BreakPlace
    data class Waiting(val endsAtMs: Long?) : BreakPlace
    data class WaitingFor(val names: List<String>) : BreakPlace
    data object Past : BreakPlace
}

/** A break being waited out ([endsAtMs]; null: it hasn't started, others in the group ([waitingFor]) aren't there yet), and what follows it. */
data class BreakNow(val pause: PlaylistBreak, val endsAtMs: Long?, val next: MediaItem, val waitingFor: List<String> = emptyList()) {
    /** What the playlist's card says of it. An episode after it goes by its number, never its name. */
    val note: BreakNote get() = BreakNote(
        endsAtMs, waitingFor,
        if (next.kind == ItemKind.EPISODE) SessionWords.what(TogetherRow.shortLabel(next), next.seriesName.orEmpty()) else Words.plain(next.name),
    )

    /** [playlist] with the artwork of what follows behind it, where it has none of its own: an episode's show's, as its own picture could give it away. */
    fun pictured(playlist: MediaItem): MediaItem {
        val own = playlist.images
        if (own.backdrops.isNotEmpty() || own.parentBackdrops.isNotEmpty()) return playlist
        val after = next.images
        val images = when {
            next.kind != ItemKind.EPISODE && after.backdrops.isNotEmpty() -> own.copy(parentBackdropItemId = next.id, parentBackdrops = after.backdrops)
            after.parentBackdropItemId != null -> own.copy(parentBackdropItemId = after.parentBackdropItemId, parentBackdrops = after.parentBackdrops)
            else -> return playlist
        }
        return playlist.copy(images = images)
    }
}

/**
 * The rules for a playlist's breaks, by its own record ([PlaylistRecords.apply]d entries and the record's
 * watched ids), or, watched in a [WatchGroup], by the group's ([GroupMarks.asGroupSees] entries): counted
 * from when everyone in it finished what's before the break, and passed for all of them by any one.
 */
object PlaylistBreaks {
    /** The entry [pause] comes after: a show or season put in whole ends with its last episode. -1: no longer in the playlist. */
    fun anchor(entries: List<MediaItem>, pause: PlaylistBreak): Int =
        entries.indexOfLast { it.id == pause.afterId || it.seriesId == pause.afterId || it.seasonId == pause.afterId }

    fun place(pause: PlaylistBreak, entries: List<MediaItem>, watched: Set<String>, nowMs: Long, group: WatchGroup? = null): BreakPlace {
        val at = anchor(entries, pause)
        if (at < 0) return BreakPlace.Ahead
        if (group != null) return placeIn(group, pause, entries, at, nowMs)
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

    private fun placeIn(group: WatchGroup, pause: PlaylistBreak, entries: List<MediaItem>, at: Int, nowMs: Long): BreakPlace {
        if (pause.afterId in group.breaksPassed) return BreakPlace.Past
        val furthest = entries.indexOfLast { it.user.played }
        if (furthest > at) return BreakPlace.Past
        if (furthest < at) return BreakPlace.Ahead
        if (!pause.timed) return BreakPlace.Waiting(null)
        // Not among what was finished lately: long over.
        val finished = group.finished[entries[at].id] ?: return BreakPlace.Past
        if (finished.waitingFor.isNotEmpty()) return BreakPlace.WaitingFor(finished.waitingFor)
        val ends = (finished.atMs ?: 0L) + pause.lengthMs
        return if (nowMs < ends) BreakPlace.Waiting(ends) else BreakPlace.Past
    }

    /** The break counting down now (or, in a [group], waiting for the others to get there), if any: what carrying on in the playlist comes to first. */
    fun now(guide: PlaylistGuide?, entries: List<MediaItem>, watched: Set<String>, nowMs: Long, group: WatchGroup? = null): BreakNow? {
        val next = PlaylistPlaces.nextUp(entries) ?: return null
        return guide?.breaks.orEmpty().firstNotNullOfOrNull { b ->
            when (val p = place(b, entries, watched, nowMs, group)) {
                is BreakPlace.Waiting -> p.endsAtMs?.let { BreakNow(b, it, next) }
                is BreakPlace.WaitingFor -> BreakNow(b, null, next, p.names)
                else -> null
            }
        }
    }

    /** Whether playback stops after [entries]' [at] rather than rolling on: a break comes there, not marked watched (in a [group], not passed for it). */
    fun stopsAfter(guide: PlaylistGuide?, entries: List<MediaItem>, at: Int, watched: Set<String>, group: WatchGroup? = null): Boolean =
        guide?.breaks.orEmpty().any { (if (group != null) it.afterId !in group.breaksPassed else it.id !in watched) && anchor(entries, it) == at }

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

    /** "Break: 6 days left", or "Break: waiting for Sam" before it has started. */
    fun line(note: BreakNote, nowMs: Long): Words =
        note.endsAtMs?.let { words("plbreak_now", left(it, nowMs)) } ?: words("plbreak_now_waiting_for", WatchPartners.names(note.waitingFor))

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR
}

/**
 * One playlist's breaks as they stand at [atMs], for its page and wherever it's carried on from: its guide,
 * its entries and what's marked watched by its own record; or, on a page watched in [group], by the group's.
 */
class PlaylistPauses(
    val guide: PlaylistGuide?,
    private val entries: List<MediaItem>,
    private val watched: Set<String>,
    private val atMs: Long,
    val group: WatchGroup? = null,
) {
    /** The break counting down, which carrying on comes to first. */
    val now: BreakNow? = PlaylistBreaks.now(guide, entries, watched, atMs, group)

    fun place(pause: PlaylistBreak): BreakPlace = PlaylistBreaks.place(pause, entries, watched, atMs, group)

    fun markedWatched(pause: PlaylistBreak) = if (group != null) pause.afterId in group.breaksPassed else pause.id in watched

    /** What marking it watched does, in a group: for everyone in it. Null on the user's own. */
    val markNote: Words? get() = group?.let { words("plbreak_group_note", GroupMarks.caption(it)) }

    /** Where the user is with it: "6 days left", "Starts when you finish the title before it", "A good place to stop", "Over". */
    fun line(pause: PlaylistBreak): Words = when (val p = place(pause)) {
        is BreakPlace.Waiting -> p.endsAtMs?.let { PlaylistBreaks.left(it, atMs) } ?: words("plbreak_stop")
        is BreakPlace.WaitingFor -> words("plbreak_waiting_for", WatchPartners.names(p.names))
        BreakPlace.Past -> words("plbreak_over")
        BreakPlace.Ahead -> when {
            !pause.timed -> words("plbreak_stop")
            group != null -> words("plbreak_ahead_group")
            else -> words("plbreak_ahead")
        }
    }

    /** "Break: 6 days left" (or "Break: waiting for Sam"), in Continue's place while one counts down. */
    val nowLine: Words? get() = now?.let { PlaylistBreaks.line(it.note, atMs) }

    companion object {
        val NONE = PlaylistPauses(null, emptyList(), emptySet(), 0)
    }
}

/** What both apps call Recommended, a break and what's done with them. */
object PlaylistGuideWords {
    val recommended = words("plguide_recommended")

    /** "12 missing" on the pill; [missingSaid] is what a tile read out as one says. */
    fun missing(count: Int) = plural("plguide_missing", count, count)
    fun missingSaid(count: Int) = plural("plguide_missing_said", count, count)
    val markWatched = words("plbreak_mark_watched")
    val markUnwatched = words("plbreak_mark_unwatched")
    fun next(title: Words) = words("plbreak_next", title)
}
