package dev.raven.core.rows

import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.model.MediaItem

/**
 * Continue Watching and Next Up, one row on Home: what's part way
 * first, newest first as the server gives it, then the next episodes of shows not already in it,
 * so a show appears once. Jellyfin has no such row; Raven puts it together. The user's own
 * progress is all here, their playlists' too ([withPlaylists]); a watch group's has the row below it.
 */
object ContinueAndNext {
    const val KEY = "home/continue_and_next"
    val TITLE = words("row_continue_and_next")

    /** The label on a started title's card in this row ([marks]). */
    val IN_PROGRESS = words("row_in_progress_label")

    /** Whether [row]'s started titles are labelled: this row (Home's, or one added to a page) or the watch groups', with the setting on. */
    fun marks(row: MediaRow, prefs: dev.raven.core.pages.DisplayPrefs): Boolean =
        prefs.inProgressLabels && (row.key == KEY || row.key in dev.raven.core.partners.TogetherRow.ROW_KEYS || row.mixesNext)

    /** Whether [item] is part way through (watched before or not), rather than next to start. */
    fun started(item: MediaItem): Boolean =
        // A group's card goes by the group's own resume point: the percentage is the user's own.
        if (item.watchGroupId != null) item.isPlayable && item.user.positionMs > 0
        else item.user.positionMs > 0 || (item.user.playedPercentage ?: 0.0).let { it > 0 && it < 100 }

    fun merge(resume: List<MediaItem>, nextUp: List<MediaItem>): List<MediaItem> {
        val shows = resume.mapNotNull { it.seriesId }.toSet()
        val ids = resume.map { it.id }.toSet()
        return resume + nextUp.filter { it.id !in ids && (it.seriesId == null || it.seriesId !in shows) }
    }

    /**
     * Home's [rows] with the user's playlists among them: what's part way first (titles and playlists
     * together, watched last first), then what a broadcast schedule has due, then what's next (likewise).
     * A playlist's card stands beside the title's own where both are there: each has its own progress. [showsPlayed]: when
     * each show was last watched, by id (Next Up says only their order). With only playlists in it the
     * row is made once the page is [whole], and never when it's in [hidden].
     */
    fun withPlaylists(rows: List<MediaRow>, playlists: PlaylistsUnderWay, showsPlayed: Map<String, Long>, hidden: Set<String> = emptySet(), whole: Boolean = true): List<MediaRow> {
        val (begun, rest) = playlists.places.partition { started(it.card) }
        val (due, next) = rest.partition { it.due }
        fun partWay(own: List<MediaItem>) = byLastWatched(own, begun) { it.user.lastPlayedMs }
        fun upNext(own: List<MediaItem>) = due.map { it.card } + byLastWatched(own, next) { it.seriesId?.let(showsPlayed::get) }
        if (KEY in hidden) return rows
        fun placed(own: List<MediaItem>) = own.partition(::started).let { (a, b) -> partWay(a) + upNext(b) }
        if (rows.any { it.key == KEY }) return rows.map { if (it.key == KEY) it.copy(items = placed(it.items), keepUntilMs = playlists.keepUntilMs) else it }
        val made = if (whole) placed(emptyList()) else emptyList()
        if (made.isEmpty()) return rows
        return listOf(MediaRow(KEY, TITLE, made, RowDisplay(RowStyle.WIDE, showTitles = true), mixesNext = true, keepUntilMs = playlists.keepUntilMs)) + rows
    }

    /**
     * Home's [rows] with what the user's watchlists carry on with ([cards], each list's together) after everything of
     * their own: the page shows one list's at a time ([dev.raven.core.partners.WatchlistTabs]). With only lists in
     * it the row is made once the page is [whole], and never when it's in [hidden].
     */
    fun withLists(rows: List<MediaRow>, cards: List<MediaItem>, hidden: Set<String> = emptySet(), whole: Boolean = true): List<MediaRow> = when {
        cards.isEmpty() || KEY in hidden -> rows
        rows.any { it.key == KEY } -> rows.map { if (it.key == KEY) it.copy(items = it.items + cards) else it }
        whole -> listOf(MediaRow(KEY, TITLE, cards, RowDisplay(RowStyle.WIDE, showTitles = true), mixesNext = true)) + rows
        else -> rows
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
