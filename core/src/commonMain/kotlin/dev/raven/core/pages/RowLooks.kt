package dev.raven.core.pages

import dev.raven.core.rows.RowDisplay
import dev.raven.core.words.Words

/** A row whose look was chosen for it alone: its [key], what it's called ([title], null when it was never kept) and the look. */
data class OwnRowLook(val key: String, val title: Words?, val display: RowDisplay)

/**
 * Rows' looks reaching past one row: "Use on every row" ([DisplayPrefs.rowLook]), and the layout that goes
 * with choosing one where the page has no cards. A page laid out as full art shows one title at a time, so
 * choosing a row's cards there lays the page out as [LAYOUT] too; the choice says so before it's made.
 */
object RowLooks {
    val LAYOUT = LayoutPreset.CLASSIC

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

    /** Whether a custom row's look was chosen, not just what a new row of its kind starts with. */
    fun isOwn(entry: RowEntry): Boolean = entry.isCustom && entry.display != null && entry.display.normalized() != PageComposer.defaultDisplay(entry.source)
}
