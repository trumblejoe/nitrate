package dev.nitrate.core.themes

import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DetailsLayout
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.pages.ShowLayout

/**
 * Title themes: a page styled from the title's own ClearArt on the user's server, never from
 * anything Nitrate draws or ships of a franchise. Every title is treated the same way: no title,
 * show or franchise is ever named here.
 */
object TitleThemes {
    /** Whether title themes are on for [pageKey] (a `PageKeys` key): off on every page until the user turns them on. */
    fun on(prefs: DisplayPrefs, pageKey: String): Boolean = prefs.titleThemes[pageKey] ?: false

    /** [prefs] with title themes turned [on] or off for [pageKey]; each show's own choices are untouched. */
    fun set(prefs: DisplayPrefs, pageKey: String, on: Boolean): DisplayPrefs = prefs.copy(titleThemes = prefs.titleThemes + (pageKey to on))

    /**
     * Whether a details page in this arrangement has room for the ClearArt beside its title: not when the
     * title is centred over the picture, and not in the arrangements with art of their own beside it
     * (Poster and tabs, Magazine).
     */
    fun detailsRoom(prefs: DisplayPrefs, showLayout: ShowLayout): Boolean =
        prefs.detailsLayout != DetailsLayout.CENTRED && (showLayout == ShowLayout.CLASSIC || showLayout == ShowLayout.CINEMATIC)

    /** Whether a details page stands [item]'s ClearArt beside its title (when it has one). */
    fun detailsWanted(prefs: DisplayPrefs, showLayout: ShowLayout, item: MediaItem): Boolean =
        on(prefs, PageKeys.DETAILS) && detailsRoom(prefs, showLayout) && item.kind in WITH_ART

    /** Whether a title theme holds still (embers where they are): Easy mode, or Reduce motion. */
    fun still(prefs: DisplayPrefs): Boolean = prefs.easyMode || prefs.effects.reduceMotion

    /** The kinds of title with a title theme: films, shows and episodes (by their show). */
    val WITH_ART = setOf(
        dev.nitrate.core.model.ItemKind.MOVIE, dev.nitrate.core.model.ItemKind.SERIES, dev.nitrate.core.model.ItemKind.EPISODE,
    )
}
