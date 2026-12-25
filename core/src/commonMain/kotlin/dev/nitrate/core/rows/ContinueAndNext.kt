package dev.nitrate.core.rows

import dev.nitrate.core.words.words
import dev.nitrate.core.model.MediaItem

/**
 * Continue Watching and Next Up as one row (`DisplayPrefs.combineContinueNextUp`): what's part way
 * first, newest first as the server gives it, then the next episodes of shows not already in it,
 * so a show appears once. Jellyfin has no such row; Nitrate puts it together.
 */
object ContinueAndNext {
    const val KEY = "home/continue_and_next"
    val TITLE = words("row_continue_and_next")

    /** The label on a started title's card in this row ([marks]). */
    val IN_PROGRESS = words("row_in_progress_label")

    /** Whether [row]'s started titles are labelled: this row (Home's, or one added to a page), with the setting on. */
    fun marks(row: MediaRow, prefs: dev.nitrate.core.pages.DisplayPrefs): Boolean =
        prefs.inProgressLabels && (row.key == KEY || row.mixesNext)

    /** Whether [item] is part way through (watched before or not), rather than next to start. */
    fun started(item: MediaItem): Boolean =
        item.user.positionMs > 0 || (item.user.playedPercentage ?: 0.0).let { it > 0 && it < 100 }

    /** Whether [rows] were loaded under this choice of one row ([combine]) or two: none of the other choice's among them. */
    fun fits(rows: List<MediaRow>, combine: Boolean): Boolean =
        rows.none { if (combine) it.key == "home/continue_watching" || it.key == "home/next_up" else it.key == KEY }

    fun merge(resume: List<MediaItem>, nextUp: List<MediaItem>): List<MediaItem> {
        val shows = resume.mapNotNull { it.seriesId }.toSet()
        val ids = resume.map { it.id }.toSet()
        return resume + nextUp.filter { it.id !in ids && (it.seriesId == null || it.seriesId !in shows) }
    }
}
