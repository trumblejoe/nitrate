package dev.raven.core.pages

import dev.raven.core.effects.PageBackdrop
import dev.raven.core.effects.PageTheme
import dev.raven.core.themes.TitleThemes
import dev.raven.core.words.Words
import dev.raven.core.words.joinedAll
import dev.raven.core.words.words

/**
 * What's behind a page (its background) and what plays over it (its animated scene, character art): each chosen for
 * every page, kept under [PageKeys.EVERY], and each something a page can have its own of instead.
 */
object Atmosphere {
    fun theme(prefs: DisplayPrefs, pageKey: String): PageTheme = prefs.pageThemes[pageKey] ?: prefs.pageThemes[PageKeys.EVERY] ?: PageTheme.NONE

    /** The page's background; null: automatic (the title's picture, plain behind lists laid out posters first). */
    fun backdrop(prefs: DisplayPrefs, pageKey: String): PageBackdrop? =
        (prefs.pageBackdrops[pageKey] ?: prefs.pageBackdrops[PageKeys.EVERY])?.takeIf { it != PageBackdrop.AUTOMATIC }

    /**
     * [theme] on [pageKey]'s page alone (null: the same as every page), or on [everyPage] (this one follows it; other
     * pages with one of their own keep it). Choosing one turns effects on, else nothing would show.
     */
    fun withTheme(prefs: DisplayPrefs, pageKey: String, theme: PageTheme?, everyPage: Boolean): DisplayPrefs {
        val lit = if (theme == null || theme == PageTheme.NONE || prefs.effects.on) prefs else prefs.copy(effects = prefs.effects.copy(on = true))
        return lit.copy(pageThemes = chosen(prefs.pageThemes, pageKey, theme, everyPage, usual = PageTheme.NONE))
    }

    /** [backdrop] likewise. */
    fun withBackdrop(prefs: DisplayPrefs, pageKey: String, backdrop: PageBackdrop?, everyPage: Boolean): DisplayPrefs =
        prefs.copy(pageBackdrops = chosen(prefs.pageBackdrops, pageKey, backdrop, everyPage, usual = PageBackdrop.AUTOMATIC))

    /** Character art [on] or off likewise. */
    fun withTitleThemes(prefs: DisplayPrefs, pageKey: String, on: Boolean?, everyPage: Boolean): DisplayPrefs =
        prefs.copy(titleThemes = chosen(prefs.titleThemes, pageKey, on, everyPage, usual = false))

    /** Character art on [pageKey]'s page from a plain switch: given what it would have anyway, the page follows every page again. */
    fun switchTitleThemes(prefs: DisplayPrefs, pageKey: String, on: Boolean): DisplayPrefs {
        val following = withTitleThemes(prefs, pageKey, null, everyPage = false)
        return if (TitleThemes.on(following, pageKey) == on) following else withTitleThemes(prefs, pageKey, on, everyPage = false)
    }

    /** Whether the page has a scene, background or character art of its own. */
    fun hasOwn(prefs: DisplayPrefs, pageKey: String): Boolean = pageKey in prefs.pageThemes || pageKey in prefs.pageBackdrops || pageKey in prefs.titleThemes

    /** What's on for the page, by name ("Midnight, Deep space"); "Automatic" when it's only that. */
    fun called(prefs: DisplayPrefs, pageKey: String): Words {
        val on = listOfNotNull(
            backdrop(prefs, pageKey)?.label,
            theme(prefs, pageKey).takeIf { it != PageTheme.NONE && prefs.effects.on }?.label,
            words("atmosphere_character_art").takeIf { TitleThemes.on(prefs, pageKey) },
        )
        return if (on.isEmpty()) PageBackdrop.AUTOMATIC.label else on.joinedAll(words("words_comma"))
    }

    /** Whether holiday effects play on their days. */
    fun holidays(prefs: DisplayPrefs): Boolean = prefs.effects.on && prefs.effects.seasonal

    /** Holiday effects [on] (which needs effects themselves on) or off, on every page. */
    fun withHolidays(prefs: DisplayPrefs, on: Boolean): DisplayPrefs = prefs.copy(effects = prefs.effects.copy(on = prefs.effects.on || on, seasonal = on))

    /** [choice] for every page isn't kept when it's the [usual] one; a page's own always is, whatever every page has. */
    private fun <T : Any> chosen(all: Map<String, T>, pageKey: String, choice: T?, everyPage: Boolean, usual: T): Map<String, T> = when {
        everyPage -> all - pageKey - PageKeys.EVERY + listOfNotNull(choice?.takeIf { it != usual }?.let { PageKeys.EVERY to it })
        choice == null -> all - pageKey
        else -> all + (pageKey to choice)
    }
}
