package dev.raven.core.pages

import dev.raven.core.rows.RowDisplay
import dev.raven.core.words.Words

/** A row whose look was chosen for it alone: its [key], what it's called ([title], null when it was never kept), the look, and the [page] it's on. */
data class OwnRowLook(val key: String, val title: Words?, val display: RowDisplay, val page: String = RowLooks.pageOf(key))

/** What's changed on one [page] (null: the settings every page shares): its layout or view first, then its rows. */
data class PageChanges(val page: String?, val changes: List<StyleChange>)

/**
 * Rows' looks reaching past one row: "Use on every row" ([DisplayPrefs.rowLook]). A look never changes a page's
 * layout; one with no cards to show it ([noCards]) says so where looks are chosen.
 */
object RowLooks {
    /** The page a built-in row's [key] belongs to ("library/<id>/recently_added" to that library). A custom row's says only which row it is. */
    fun pageOf(key: String): String = if (key.startsWith("library/")) PageLooks.ownerOf(key) else key.substringBefore('/')

    /** [changes] by the page they're on: the settings every page shares, then Home, the libraries, the user's own pages and the rest. */
    fun byPage(changes: List<StyleChange>, rows: List<OwnRowLook>): List<PageChanges> {
        val pages = rows.associate { it.key to it.page }
        return changes.groupBy { c ->
            when (c) {
                is StyleChange.Setting -> null
                is StyleChange.Page -> PageLooks.ownerOf(c.pageKey)
                is StyleChange.Library -> PageKeys.library(c.libraryId)
                is StyleChange.Row -> pages[c.key] ?: pageOf(c.key)
            }
        }.map { (page, on) -> PageChanges(page, on.sortedBy { it is StyleChange.Row }) }
            .sortedWith(compareBy({ rank(it.page) }, { it.page }))
    }

    private fun rank(page: String?): Int = when {
        page == null -> 0
        page == PageKeys.HOME -> 1
        page.startsWith("library/") -> 2
        page.startsWith("custom/") -> 3
        else -> 4
    }

    /** Whether [pageKey]'s page shows no cards, so no row's look: one title fills it. */
    fun noCards(prefs: DisplayPrefs, pageKey: String): Boolean = PageLooks.resolved(prefs, pageKey).arrangement == PageArrangement.FULL_ART

    /** Whether no page shows any: every page's layout has none, and no page has one of its own that does. */
    fun noCardsAnywhere(prefs: DisplayPrefs): Boolean =
        prefs.tvArrangement == PageArrangement.FULL_ART && PageLooks.ownLayouts(prefs).all { noCards(prefs, it) }

    /** Every row takes [display]; pages keep their layouts. */
    fun useOnEveryRow(prefs: DisplayPrefs, display: RowDisplay): DisplayPrefs = prefs.copy(rowLook = display.normalized())

    /** Whether a custom row's look was chosen, not just what a new row of its kind starts with. */
    fun isOwn(entry: RowEntry): Boolean = entry.isCustom && entry.display != null && entry.display.normalized() != PageComposer.defaultDisplay(entry.source)
}
