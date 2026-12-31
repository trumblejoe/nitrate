package dev.raven.showviews

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import dev.raven.core.partners.TogetherTab
import dev.raven.core.partners.WatchlistTabs
import dev.raven.core.playlists.Watchlist
import dev.raven.core.rows.MediaRow

/**
 * The names above a row whose cards are shown one name's at a time: Watching together's groups, or the user's own
 * and their watchlists in Continue Watching and Next Up. [choose]: that name's cards. [use]: a card of the
 * one shown was used. [open]: its page; false where it has none. [hold]: its own choices, where it has any, with the
 * row's own Customize to offer too (the TV's).
 */
class RowNames(
    val tabs: List<TogetherTab>,
    val shown: TogetherTab,
    val choose: (TogetherTab) -> Unit,
    val use: () -> Unit = {},
    val open: (TogetherTab) -> Boolean = { false },
    val hold: ((tab: TogetherTab, customize: (() -> Unit)?) -> Unit)? = null,
) {
    /** Whether anyone is named under the names (a group's people). */
    val hasPeople: Boolean get() = tabs.any { it.people.isNotEmpty() }
}

/** The user's watchlists for Home's names ([WatchlistTabs]): the one shown on this device ([chosen], as last used), [choose] another, [open] a list's page. */
class WatchlistNames(val lists: List<Watchlist>, val chosen: String?, val choose: (String) -> Unit,
    /** What a card of the row can do, held: move, add, remove; [customize]: the row's own Customize, offered with them (the TV's). */
    val hold: (item: dev.raven.core.model.MediaItem, customize: (() -> Unit)?) -> Unit = { _, _ -> },
    /** What a name can do, held: list [listId]'s, or (null) Individual's; [customize] as in [hold]. */
    val holdName: (listId: String?, customize: (() -> Unit)?) -> Unit = { _, _ -> }, val open: (String) -> Unit)

/** Null: a page without them. */
val LocalWatchlistNames = staticCompositionLocalOf<WatchlistNames?> { null }

/** The names of Continue Watching and Next Up among [rows], with its key; null where there are none. */
@Composable
fun rememberWatchlistNames(rows: List<MediaRow>): Pair<String, RowNames>? {
    val row = rows.firstOrNull { it.key == dev.raven.core.rows.ContinueAndNext.KEY }
    val names = LocalWatchlistNames.current
    return remember(row, names) {
        if (row == null || names == null) return@remember null
        val tabs = WatchlistTabs.of(row, names.lists)
        val shown = dev.raven.core.partners.TogetherTabs.shown(tabs, names.chosen) ?: return@remember null
        row.key to RowNames(tabs, shown, choose = { names.choose(it.id) }, open = { tab -> tab.opens?.let { names.open(it); true } ?: false }, hold = { tab, customize -> names.holdName(tab.opens, customize) })
    }
}

/** [rows] with only the cards of the name shown. */
@Composable
fun shownWatchlist(rows: List<MediaRow>): List<MediaRow> {
    val names = LocalWatchlistNames.current
    return remember(rows, names) { rows.map { WatchlistTabs.only(it, if (names == null) emptyList() else WatchlistTabs.of(it, names.lists), names?.chosen, names?.lists.orEmpty()) } }
}
