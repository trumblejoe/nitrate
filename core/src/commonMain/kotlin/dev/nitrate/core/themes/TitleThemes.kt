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
    /**
     * Whether title themes are on for [pageKey] (a `PageKeys` key): off on every page until the user
     * turns them on, since asking for a title's cutouts has the Companion make and store them.
     */
    fun on(prefs: DisplayPrefs, pageKey: String): Boolean = prefs.titleThemes[pageKey] ?: false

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

    /**
     * Whether the player's menus (More, Audio, Subtitles) show [item]'s cutout beside them: on unless
     * turned off ("Cutouts beside the player's menus"), never in Easy mode. Always still; asked of the
     * Companion once per title, and made by its overnight work, so nothing is read while playing.
     */
    fun playerWanted(prefs: DisplayPrefs, item: MediaItem?): Boolean =
        prefs.playerCutouts && !prefs.easyMode && item != null && item.kind in WITH_ART

    /** The kinds of title that have cutouts: films, shows and episodes (by their show). */
    val WITH_ART = setOf(
        dev.nitrate.core.model.ItemKind.MOVIE, dev.nitrate.core.model.ItemKind.SERIES, dev.nitrate.core.model.ItemKind.EPISODE,
    )
}

/**
 * The Companion's cutouts of a title ([MediaServer.titleCutouts]): picture addresses, best first,
 * whether more are being made, and for those cut from a frame, the frame they stand in ([scenes], by
 * picture address).
 */
data class TitleCutoutsAnswer(
    val pictures: List<String> = emptyList(),
    val making: Boolean = false,
    val scenes: Map<String, CutoutScene> = emptyMap(),
)

/**
 * The frame a cutout was cut from, blurred and darkened by the Companion ([url]), and where the
 * cutout stands in it, as fractions of its width and height: drawn behind the sharp figure in the
 * players (a depth still).
 */
data class CutoutScene(val url: String, val left: Float, val top: Float, val width: Float, val height: Float)
