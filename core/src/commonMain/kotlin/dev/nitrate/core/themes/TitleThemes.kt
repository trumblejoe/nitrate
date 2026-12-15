package dev.nitrate.core.themes

import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DetailsLayout
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.pages.ShowLayout

/**
 * Title themes: a page styled from the title's own files on the user's server (its ClearArt, and
 * the cutouts the Companion makes from its backdrops and frames of what the user has watched),
 * never from anything Nitrate draws or ships of a franchise. Every title is treated the same way: no title, show or franchise is ever
 * named here.
 */
object TitleThemes {
    /** The pages title themes are on for when the user hasn't chosen: details pages, Home, playlists and collections. */
    private val onByDefault = setOf(PageKeys.DETAILS, PageKeys.HOME, PageKeys.PLAYLISTS, PageKeys.COLLECTIONS)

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

    /** Whether a details page stands a cutout beside [item]'s title (when it has one: [pool]). */
    fun detailsWanted(prefs: DisplayPrefs, showLayout: ShowLayout, item: MediaItem): Boolean =
        on(prefs, PageKeys.DETAILS) && detailsRoom(prefs, showLayout) && item.kind in WITH_ART

    /**
     * What a title's cutout is picked from: its ClearArt first (drawn for the purpose), then the
     * Companion's cutouts, best first (already only frames of what the user has watched).
     */
    fun pool(clearArt: String?, cutouts: List<String>): List<String> = (listOfNotNull(clearArt) + cutouts).distinct()

    /** Whether a title theme holds still (embers where they are): Easy mode, or Reduce motion. */
    fun still(prefs: DisplayPrefs): Boolean = prefs.easyMode || prefs.effects.reduceMotion

    /** The kinds of title that have cutouts: films, shows and episodes (by their show). */
    val WITH_ART = setOf(
        dev.nitrate.core.model.ItemKind.MOVIE, dev.nitrate.core.model.ItemKind.SERIES, dev.nitrate.core.model.ItemKind.EPISODE,
    )
}

/** The Companion's cutouts of a title ([MediaServer.titleCutouts]): picture addresses, best first, and whether more are being made. */
data class TitleCutoutsAnswer(val pictures: List<String> = emptyList(), val making: Boolean = false)
