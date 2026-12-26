package dev.nitrate.core.rows

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.model.MediaItem

/**
 * Continue Watching and Next Up as one row (`DisplayPrefs.combineContinueNextUp`): what's part way
 * first, newest first as the server gives it, then the next episodes of shows not already in it,
 * so a show appears once. Jellyfin has no such row; Nitrate puts it together. The user's own
 * progress is all here, their playlists' too ([withPlaylists]); a watch group's has the row below it.
 */
object ContinueAndNext {
    const val KEY = "home/continue_and_next"
    val TITLE = words("row_continue_and_next")

    /** The label on a started title's card in this row ([marks]). */
    val IN_PROGRESS = words("row_in_progress_label")

    /** Whether [row]'s started titles are labelled: this row (Home's, or one added to a page) or the watch groups', with the setting on. */
    fun marks(row: MediaRow, prefs: dev.nitrate.core.pages.DisplayPrefs): Boolean =
        prefs.inProgressLabels && (row.key == KEY || row.key in dev.nitrate.core.partners.TogetherRow.ROW_KEYS || row.mixesNext)

    /** Whether [item] is part way through (watched before or not), rather than next to start. */
    fun started(item: MediaItem): Boolean =
        // A group's card goes by the group's own resume point: the percentage is the user's own.
        if (item.watchGroupId != null) item.isPlayable && item.user.positionMs > 0
        else item.user.positionMs > 0 || (item.user.playedPercentage ?: 0.0).let { it > 0 && it < 100 }

    /** Whether [rows] were loaded under this choice of one row ([combine]) or two: none of the other choice's among them. */
    fun fits(rows: List<MediaRow>, combine: Boolean): Boolean =
        rows.none { if (combine) it.key == "home/continue_watching" || it.key == "home/next_up" else it.key == KEY }

    fun merge(resume: List<MediaItem>, nextUp: List<MediaItem>): List<MediaItem> {
        val shows = resume.mapNotNull { it.seriesId }.toSet()
        val ids = resume.map { it.id }.toSet()
        return resume + nextUp.filter { it.id !in ids && (it.seriesId == null || it.seriesId !in shows) }
    }

    private const val WATCHING = "home/continue_watching"
    private const val NEXT = "home/next_up"

    /** The rows the user's playlists are in: the one row, or the two. */
    fun keys(combine: Boolean): Set<String> = if (combine) setOf(KEY) else setOf(WATCHING, NEXT)

    /**
     * Home's [rows] with the user's playlists among them: what's part way first (titles and playlists
     * together, watched last first), then what a broadcast schedule has due, then what's next (likewise).
     * With two rows, what's part way is in Continue Watching and the rest in Next Up. A playlist's card
     * stands beside the title's own where both are there: each has its own progress. [showsPlayed]: when
     * each show was last watched, by id (Next Up says only their order). A row with only playlists in it is
     * made once the page is [whole]; one in [hidden] never is.
     */
    fun withPlaylists(rows: List<MediaRow>, combine: Boolean, playlists: PlaylistsUnderWay, showsPlayed: Map<String, Long>, hidden: Set<String> = emptySet(), whole: Boolean = true): List<MediaRow> {
        val (begun, rest) = playlists.places.partition { started(it.card) }
        val (due, next) = rest.partition { it.due }
        fun partWay(own: List<MediaItem>) = byLastWatched(own, begun) { it.user.lastPlayedMs }
        fun upNext(own: List<MediaItem>) = due.map { it.card } + byLastWatched(own, next) { it.seriesId?.let(showsPlayed::get) }
        var out = rows
        fun put(key: String, title: Words, items: (List<MediaItem>) -> List<MediaItem>) {
            if (key in hidden) return
            val row = out.firstOrNull { it.key == key }
            if (row != null) out = out.map { if (it.key == key) it.copy(items = items(it.items), keepUntilMs = playlists.keepUntilMs) else it }
            else if (whole) items(emptyList()).takeIf { it.isNotEmpty() }?.let { made ->
                val at = if (key == NEXT) out.indexOfFirst { it.key == WATCHING } + 1 else 0
                val new = MediaRow(key, title, made, RowDisplay(RowStyle.WIDE, showTitles = true), mixesNext = key == KEY, keepUntilMs = playlists.keepUntilMs)
                out = out.take(at) + new + out.drop(at)
            }
        }
        if (combine) put(KEY, TITLE) { own -> own.partition(::started).let { (a, b) -> partWay(a) + upNext(b) } }
        else {
            put(WATCHING, words("row_continue_watching"), ::partWay)
            put(NEXT, words("row_next_up"), ::upNext)
        }
        return out
    }

    /**
     * [own] as the server ordered it (watched last first), each of [places] before the first title watched
     * longer ago. A title whose time isn't known was watched no longer ago than the ones after it.
     */
    private fun byLastWatched(own: List<MediaItem>, places: List<PlaylistPlace>, at: (MediaItem) -> Long?): List<MediaItem> {
        val times = own.map { at(it) ?: Long.MIN_VALUE }.toMutableList()
        for (i in times.lastIndex - 1 downTo 0) times[i] = maxOf(times[i], times[i + 1])
        val waiting = ArrayDeque(places.sortedByDescending { it.atMs })
        val out = mutableListOf<MediaItem>()
        own.forEachIndexed { i, item ->
            while (waiting.isNotEmpty() && waiting.first().atMs > times[i]) out += waiting.removeFirst().card
            out += item
        }
        return out + waiting.map { it.card }
    }
}

/** Where the user is in one of their playlists: the [card] it carries on with, when it was last watched from ([atMs]), and whether its broadcast schedule has it [due]. */
data class PlaylistPlace(val card: MediaItem, val atMs: Long, val due: Boolean = false)

/** The playlists the user is watching, for their row; it's true until [keepUntilMs] (a day turning, a break ending), null with no playlists. */
data class PlaylistsUnderWay(val places: List<PlaylistPlace> = emptyList(), val keepUntilMs: Long? = null)
