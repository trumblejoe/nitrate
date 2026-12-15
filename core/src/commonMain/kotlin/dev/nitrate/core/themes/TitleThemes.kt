package dev.nitrate.core.themes

import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DetailsLayout
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.pages.ShowLayout

/**
 * Title themes: a page styled from the title's own files on the user's server (its ClearArt for
 * now; cutouts from backdrops and watched episodes later), never from anything Nitrate draws or
 * ships of a franchise. Every title is treated the same way: no title, show or franchise is ever
 * named here.
 */
object TitleThemes {
    /** The pages title themes are on for when the user hasn't chosen: details pages and Home. */
    private val onByDefault = setOf(PageKeys.DETAILS, PageKeys.HOME)

    /** Whether title themes are on for [pageKey] (a `PageKeys` key). */
    fun on(prefs: DisplayPrefs, pageKey: String): Boolean = prefs.titleThemes[pageKey] ?: (pageKey in onByDefault)

    /** [prefs] with title themes turned [on] or off for [pageKey]; each show's own choices are untouched. */
    fun set(prefs: DisplayPrefs, pageKey: String, on: Boolean): DisplayPrefs = prefs.copy(titleThemes = prefs.titleThemes + (pageKey to on))

    /**
     * Whether a details page in this arrangement has room for a cutout beside its title: not when the
     * title is centred over the picture, and not in the arrangements with art of their own beside it
     * (Poster and tabs, Magazine).
     */
    fun detailsRoom(prefs: DisplayPrefs, showLayout: ShowLayout): Boolean =
        prefs.detailsLayout != DetailsLayout.CENTRED && (showLayout == ShowLayout.CLASSIC || showLayout == ShowLayout.CINEMATIC)

    /** The cutout a details page stands beside its title, or null for none. [clearArt] is the server's ClearArt address for [item]. */
    fun detailsCutout(prefs: DisplayPrefs, showLayout: ShowLayout, item: MediaItem, clearArt: String?): String? =
        clearArt?.takeIf { on(prefs, PageKeys.DETAILS) && detailsRoom(prefs, showLayout) && item.kind in WITH_ART }

    /** Whether a title theme holds still (embers where they are): Easy mode, or Reduce motion. */
    fun still(prefs: DisplayPrefs): Boolean = prefs.easyMode || prefs.effects.reduceMotion

    private val WITH_ART = setOf(
        dev.nitrate.core.model.ItemKind.MOVIE, dev.nitrate.core.model.ItemKind.SERIES, dev.nitrate.core.model.ItemKind.EPISODE,
    )
}
