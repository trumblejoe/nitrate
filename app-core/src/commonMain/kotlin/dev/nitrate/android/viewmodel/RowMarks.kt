package dev.nitrate.android.viewmodel

import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.partners.TogetherRow
import dev.nitrate.core.rows.ContinueAndNext
import dev.nitrate.core.rows.MediaRow

/**
 * Watch states just heard, put on a page's rows where they are while it loads again: each card's own
 * marks, and what's now watched gone from Continue Watching and Next Up. Cards with a progress of
 * their own (a watch group's, a playlist's) are left alone.
 */
object RowMarks {
    private val WATCHING = ContinueAndNext.keys(combine = true) + ContinueAndNext.keys(combine = false)

    private fun own(item: MediaItem) = item.watchGroupId == null && !item.playlistCard

    /** [rows] showing [states]; a row nothing in it changed for is the same object. */
    fun on(rows: List<MediaRow>, states: Map<String, UserState>): List<MediaRow> {
        if (states.isEmpty()) return rows
        return rows.mapNotNull { row ->
            if (row.key in TogetherRow.ROW_KEYS) return@mapNotNull row
            val watching = row.key in WATCHING || row.mixesNext
            // An episode goes with its show or season marked watched, too.
            fun done(item: MediaItem) = watching && own(item) && listOfNotNull(item.id, item.seasonId, item.seriesId).any { states[it]?.played == true }
            if (row.items.none { own(it) && it.id in states || done(it) }) return@mapNotNull row
            val items = row.items.filterNot(::done).map { item -> states[item.id]?.takeIf { own(item) }?.let { item.copy(user = it) } ?: item }
            if (items.isEmpty()) null else row.copy(items = items)
        }
    }
}
