package dev.raven.core.pages

import dev.raven.core.effects.PageBackdrop
import dev.raven.core.effects.PageTheme
import dev.raven.core.themes.TitleThemes

/**
 * What's behind a page (its background) and what plays over it (its theme, title themes): one choice for every page,
 * kept under [PageKeys.EVERY], which a page can have its own instead of.
 */
object Atmosphere {
    fun theme(prefs: DisplayPrefs, pageKey: String): PageTheme = prefs.pageThemes[pageKey] ?: prefs.pageThemes[PageKeys.EVERY] ?: PageTheme.NONE

    /** The page's background; null: automatic (the title's picture, plain behind lists laid out posters first). */
    fun backdrop(prefs: DisplayPrefs, pageKey: String): PageBackdrop? = prefs.pageBackdrops[pageKey] ?: prefs.pageBackdrops[PageKeys.EVERY]

    /** [theme] on [pageKey]'s page alone, or on [everyPage] (this one follows it; pages with a theme of their own keep it). Choosing one turns effects on, else nothing would show. */
    fun withTheme(prefs: DisplayPrefs, pageKey: String, theme: PageTheme, everyPage: Boolean): DisplayPrefs {
        val lit = if (theme == PageTheme.NONE || prefs.effects.on) prefs else prefs.copy(effects = prefs.effects.copy(on = true))
        val shared = if (everyPage) theme else prefs.pageThemes[PageKeys.EVERY] ?: PageTheme.NONE
        val rest = prefs.pageThemes - pageKey - PageKeys.EVERY
        return lit.copy(pageThemes = rest + stored(PageKeys.EVERY, shared, PageTheme.NONE) + stored(pageKey, theme, shared))
    }

    /** [backdrop] (null: automatic) likewise. A page can't be automatic where every page has a background: null there means the same as every page. */
    fun withBackdrop(prefs: DisplayPrefs, pageKey: String, backdrop: PageBackdrop?, everyPage: Boolean): DisplayPrefs {
        val shared = if (everyPage) backdrop else prefs.pageBackdrops[PageKeys.EVERY]
        val rest = prefs.pageBackdrops - pageKey - PageKeys.EVERY
        return prefs.copy(pageBackdrops = rest + listOfNotNull(shared?.let { PageKeys.EVERY to it }, backdrop?.takeIf { it != shared }?.let { pageKey to it }))
    }

    /** Title themes [on] or off likewise: a page given what every page has follows it again. */
    fun withTitleThemes(prefs: DisplayPrefs, pageKey: String, on: Boolean, everyPage: Boolean): DisplayPrefs {
        val rest = prefs.copy(titleThemes = prefs.titleThemes - pageKey)
        return when {
            everyPage -> TitleThemes.set(rest, PageKeys.EVERY, on)
            TitleThemes.on(rest, pageKey) == on -> rest
            else -> TitleThemes.set(prefs, pageKey, on)
        }
    }

    /** The page gives up its own theme, background and title themes for every page's. */
    fun likeEveryPage(prefs: DisplayPrefs, pageKey: String): DisplayPrefs =
        prefs.copy(pageThemes = prefs.pageThemes - pageKey, pageBackdrops = prefs.pageBackdrops - pageKey, titleThemes = prefs.titleThemes - pageKey)

    /** Whether the page has a theme, background or title themes of its own. */
    fun hasOwn(prefs: DisplayPrefs, pageKey: String): Boolean = pageKey in prefs.pageThemes || pageKey in prefs.pageBackdrops || pageKey in prefs.titleThemes

    private fun stored(key: String, theme: PageTheme, unless: PageTheme): Map<String, PageTheme> = if (theme == unless) emptyMap() else mapOf(key to theme)
}
