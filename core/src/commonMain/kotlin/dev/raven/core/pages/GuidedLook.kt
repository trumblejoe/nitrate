package dev.raven.core.pages

import dev.raven.core.effects.PageBackdrop
import dev.raven.core.effects.PageTheme
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowPick
import dev.raven.core.words.Words

/** What's behind every page, as one choice: a background ([backdrop] null: automatic, the title's picture) and perhaps an animated [theme]. */
data class Ambience(val backdrop: PageBackdrop?, val theme: PageTheme = PageTheme.NONE) {
    val label: Words get() = if (theme != PageTheme.NONE) theme.label else (backdrop ?: PageBackdrop.ARTWORK).label
    val detail: Words get() = if (theme != PageTheme.NONE) theme.detail else (backdrop ?: PageBackdrop.ARTWORK).detail
}

/** The rows' look answered: [pick], or null for each row as it comes. */
data class RowsAnswer(val pick: RowPick?)

/**
 * The answers given to "Help me choose" (TV Customize), one question at a time; nothing is saved until the end.
 * What isn't answered (null) stays as it is, or comes with the style when that was answered. Always for every page.
 */
data class GuidedLook(
    val style: AppStyle? = null,
    val layout: PageLook? = null,
    val rows: RowsAnswer? = null,
    val information: InformationLevel? = null,
    val ambience: Ambience? = null,
) {
    /** [prefs] with the answers, chosen on [pageKey]'s page (which follows every page's layout and background where they were answered). */
    fun on(prefs: DisplayPrefs, pageKey: String): DisplayPrefs {
        var p = if (style != null && style != prefs.style) Styles.pick(prefs, style) else prefs
        layout?.let { p = PageLooks.choose(p, pageKey, it, everyPage = true) }
        // A layout of one title at a time has no cards: an answer about them given before it was chosen waits.
        if (rows != null && asksRows(p)) p = p.copy(rowLook = rows.pick?.apply(p.rowLook ?: RowDisplay())?.normalized())
        information?.let { p = PageInformation.likeEveryPage(PageInformation.changeEvery(p, it::apply), pageKey) }
        ambience?.let {
            p = Atmosphere.withBackdrop(p, pageKey, it.backdrop, everyPage = true)
            p = Atmosphere.withTheme(p, pageKey, it.theme, everyPage = true)
        }
        return p
    }

    companion object {
        /** The choices shown first; the rest come under More. */
        val STYLES = listOf(AppStyle.GLASS, AppStyle.STEADY, AppStyle.MARQUEE)
        val LAYOUTS = listOf(LayoutPreset.CINEMATIC, LayoutPreset.CLASSIC, LayoutPreset.SHOWCASE)
        /** One title at a time isn't here: it's a layout, asked about before. */
        val ROWS = listOf(RowPick.POSTERS, RowPick.ARTWORK_LOGOS, RowPick.LARGE_POSTERS, RowPick.ARTWORK_TITLES, null).map(::RowsAnswer)
        val AMBIENCES = listOf(Ambience(null), Ambience(PageBackdrop.SMART_GRADIENT), Ambience(null, PageTheme.DEEP_SPACE)) +
            listOf(PageBackdrop.SMART_COLOUR, PageBackdrop.MIDNIGHT, PageBackdrop.BLACK).map { Ambience(it) } +
            (PageTheme.RECOMMENDED - PageTheme.NONE - PageTheme.DEEP_SPACE).map { Ambience(null, it) }

        /** How many of each are shown before More. */
        const val FEW = 3

        /** Whether the rows' look is worth asking about: every page's layout has cards. */
        fun asksRows(prefs: DisplayPrefs): Boolean = prefs.tvArrangement != PageArrangement.FULL_ART

        fun ambience(prefs: DisplayPrefs, pageKey: String) = Ambience(Atmosphere.backdrop(prefs, pageKey), Atmosphere.theme(prefs, pageKey))

        /**
         * What was set up on its own and so won't follow going from [before] to [after]: pages where the layout changed,
         * libraries ([libraryViews], by id) where their view did, and [rows] (keys) where the rows' look did.
         */
        fun keptApart(before: DisplayPrefs, after: DisplayPrefs, libraryViews: Map<String, Set<BrowseView>>, rows: Collection<String>): List<StyleChange> = buildList {
            val restyled = before.style != after.style
            if (restyled || PageLooks.defaults(before, PageKeys.HOME) != PageLooks.defaults(after, PageKeys.HOME)) after.pageLooks.filterValues { !it.isEmpty }.keys.sorted().forEach { add(StyleChange.Page(it)) }
            if (before.libraryView != after.libraryView) libraryViews.filterValues { v -> v.any { it != after.libraryView } }.keys.sorted().forEach { add(StyleChange.Library(it)) }
            if (restyled || before.rowLook != after.rowLook) rows.forEach { add(StyleChange.Row(it)) }
        }
    }
}
