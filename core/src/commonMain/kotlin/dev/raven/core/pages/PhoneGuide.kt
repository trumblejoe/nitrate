package dev.raven.core.pages

import dev.raven.core.rows.RowDisplay

/** What "Help me choose" asks on a phone, tablet and computer, in order. */
enum class PhoneQuestion {
    STYLE, HOME, ROWS, INFORMATION, BACKGROUND;

    companion object {
        /** The questions there are with [prefs] as the answers have them: nothing about a dark background where pages are light. */
        fun asked(prefs: DisplayPrefs, lightMode: Boolean): List<PhoneQuestion> = entries.filter { it != BACKGROUND || !(lightMode || prefs.appTheme.tokens.light) }
    }
}

/**
 * The answers given to "Help me choose" on a phone, tablet and computer (the TV's: [GuidedLook]), one question at a time;
 * nothing is saved until the end. What isn't answered (null) stays as it is, or comes with the style when that was answered.
 */
data class PhoneGuide(
    val style: AppStyle? = null,
    val home: MobileHome? = null,
    val rows: RowsAnswer? = null,
    val information: InformationLevel? = null,
    val trueBlack: Boolean? = null,
) {
    fun on(prefs: DisplayPrefs): DisplayPrefs {
        var p = if (style != null && style != prefs.style) Styles.pick(prefs, style) else prefs
        home?.let { p = p.copy(mobileHome = it) }
        rows?.let { p = p.copy(rowLook = it.pick?.apply(p.rowLook ?: RowDisplay())?.normalized()) }
        information?.let { p = it.apply(p) }
        trueBlack?.let { p = p.copy(trueBlack = it) }
        return p
    }

    fun without(question: PhoneQuestion): PhoneGuide = when (question) {
        PhoneQuestion.STYLE -> copy(style = null)
        PhoneQuestion.HOME -> copy(home = null)
        PhoneQuestion.ROWS -> copy(rows = null)
        PhoneQuestion.INFORMATION -> copy(information = null)
        PhoneQuestion.BACKGROUND -> copy(trueBlack = null)
    }

    companion object {
        /**
         * What was set up on its own and so won't follow going from [before] to [after]: libraries ([libraryViews], by id)
         * where their view did, and [rows] (keys) where the rows' look did.
         */
        fun keptApart(before: DisplayPrefs, after: DisplayPrefs, libraryViews: Map<String, Set<BrowseView>>, rows: Collection<String>): List<StyleChange> =
            GuidedLook.keptApart(before, after, libraryViews, rows).filterNot { it is StyleChange.Page }
    }
}
