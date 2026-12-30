package dev.raven.core.partners

import dev.raven.core.model.MediaItem
import dev.raven.core.model.formatRuntime
import dev.raven.core.playlists.PlaylistRuns
import dev.raven.core.playlists.Watchlist
import dev.raven.core.rows.ContinueAndNext
import dev.raven.core.rows.MediaRow
import dev.raven.core.words.Words
import dev.raven.core.words.words

/**
 * Home's Continue Watching and Next Up in two levels, as Watching together is ([TogetherTabs]): the user's own
 * and each of their watchlists by name, and the chosen one's cards alone under it. With nothing to
 * watch on any list there are no names: the row is as it always was.
 */
object WatchlistTabs {
    /** The user's own, not on a list. */
    const val OWN = "own"

    private fun listOf(item: MediaItem) = PlaylistRuns.listOf(item.playlistId.takeIf { item.playlistCard })

    /** Individual first, then the [lists] in their own order, those with something to watch. */
    fun of(row: MediaRow, lists: List<Watchlist>): List<TogetherTab> {
        if (row.key != ContinueAndNext.KEY) return emptyList()
        val byList = own(row, lists).items.groupBy(::listOf)
        val named = lists.mapNotNull { l -> byList[l.id]?.let { tab(l.id, Words.plain(l.name), it, opens = l.id) } }
        if (named.isEmpty()) return emptyList()
        return listOfNotNull(byList[null]?.let { tab(OWN, Viewing.INDIVIDUAL, it, opens = null) }) + named
    }

    /** [row] of the user's own watching (Continue Watching and Next Up, wherever it is) without the titles they moved to a list. */
    fun own(row: MediaRow, lists: List<Watchlist>): MediaRow =
        if (row.key != ContinueAndNext.KEY && !row.mixesNext) row
        else dev.raven.core.playlists.Watchlists.withoutAway(row.items, dev.raven.core.playlists.Watchlists.away(lists).keys).let { if (it.size == row.items.size) row else row.copy(items = it) }

    private fun tab(id: String, name: Words, cards: List<MediaItem>, opens: String?): TogetherTab {
        val first = cards.first()
        val left = first.takeIf(ContinueAndNext::started)?.let { c -> c.runtimeMs?.let { it - c.user.positionMs }?.takeIf { it >= 60_000 }?.let { words("partners_tab_left", formatRuntime(it)) } ?: ContinueAndNext.IN_PROGRESS }
        return TogetherTab(id, name, left ?: words("partners_tab_next"), bright = false, people = emptyList(), cards = cards.map { it.cardId }, opens = opens)
    }

    /** [row] with only the shown name's cards; without names, only the user's own (a list just deleted is still in the row until it's made again). */
    fun only(all: MediaRow, tabs: List<TogetherTab>, chosen: String?, lists: List<Watchlist> = emptyList()): MediaRow {
        val row = own(all, lists)
        if (row.key != ContinueAndNext.KEY) return row
        val cards = TogetherTabs.shown(tabs, chosen)?.cards?.toSet()
        if (cards == null && row.items.none { listOf(it) != null }) return row
        return row.copy(items = row.items.filter { if (cards == null) listOf(it) == null else it.cardId in cards })
    }
}
