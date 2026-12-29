package dev.raven.core.pages

import dev.raven.core.rows.RowDisplay
import dev.raven.core.words.Words

/** A row whose look was chosen for it alone: its [key], what it's called ([title], null when it was never kept), the look, and the [page] it's on. */
data class OwnRowLook(val key: String, val title: Words?, val display: RowDisplay, val page: String = RowLooks.pageOf(key))

/** What's changed on one [page] (null: the settings every page shares): its layout or view first, then its rows. */
data class PageChanges(val page: String?, val changes: List<StyleChange>)

/**
 * Rows' looks reaching past one row: "Use on every row" ([DisplayPrefs.rowLook]), and the layout that goes
 * with choosing one where the page has no cards. A page laid out as full art shows one title at a time, so
 * choosing a row's cards there lays the page out as [LAYOUT] too; the choice says so before it's made.
 */
object RowLooks {
    val LAYOUT = LayoutPreset.CLASSIC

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

    /** Whether showing [display] on [pageKey]'s page takes another layout (full art has no cards to show it on). */
    fun changesLayout(prefs: DisplayPrefs, pageKey: String, display: RowDisplay): Boolean =
        PageLooks.resolved(prefs, pageKey).arrangement == PageArrangement.FULL_ART && !display.normalized().cardsHidden

    /** [prefs] with [pageKey]'s page laid out so a row there can show [display] (the row's look itself is kept with the row). */
    fun showOnPage(prefs: DisplayPrefs, pageKey: String, display: RowDisplay): DisplayPrefs =
        if (changesLayout(prefs, pageKey, display)) PageLooks.applyToPage(prefs, pageKey, LAYOUT) else prefs

    /** Whether using [display] on every row changes the default layout too (it's full art). */
    fun changesDefaultLayout(prefs: DisplayPrefs, display: RowDisplay): Boolean =
        prefs.tvArrangement == PageArrangement.FULL_ART && !display.normalized().cardsHidden

    /**
     * Every row takes [display], the default layout becoming [LAYOUT] where it has no cards. Pages with a layout
     * of their own keep it, except that one now the same as the default is no longer its own.
     */
    fun useOnEveryRow(prefs: DisplayPrefs, display: RowDisplay): DisplayPrefs {
        val looked = prefs.copy(rowLook = display.normalized())
        if (!changesDefaultLayout(prefs, display)) return looked
        val before = PageLooks.ownLayouts(prefs).associateWith { PageLooks.resolved(prefs, it) }
        return before.entries.fold(PageLooks.applyEverywhere(looked, LAYOUT).copy(pageLooks = emptyMap())) { p, (page, look) -> PageLooks.applyToPage(p, page, look) }
    }

    /** [useOnEveryRow] chosen on [pageKey]'s page, which shows it too where its own layout has no cards. */
    fun useOnEveryRow(prefs: DisplayPrefs, pageKey: String, display: RowDisplay): DisplayPrefs = showOnPage(useOnEveryRow(prefs, display), pageKey, display)

    /** Whether a custom row's look was chosen, not just what a new row of its kind starts with. */
    fun isOwn(entry: RowEntry): Boolean = entry.isCustom && entry.display != null && entry.display.normalized() != PageComposer.defaultDisplay(entry.source)
}
