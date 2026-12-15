package dev.nitrate.core.themes

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DisplayPrefs

/**
 * Theme videos (the title's own, from its folder, or its series'): played silently and looping
 * behind its details page, in place of the still artwork, faded in once the first frame is drawn.
 * Off unless chosen (Settings: "Theme videos"), never in Easy mode or with Reduce motion; nothing is
 * asked of the server while it's off. Stops as the page goes (so while anything plays).
 */
object ThemeVideos {
    /** The pages that have one: films, shows, and a show's seasons and episodes (by the show's). */
    val KINDS = setOf(ItemKind.MOVIE, ItemKind.SERIES, ItemKind.SEASON, ItemKind.EPISODE)

    /** Whether [item]'s details page plays its theme video behind it. */
    fun wanted(prefs: DisplayPrefs, item: MediaItem): Boolean =
        prefs.themeVideos && !prefs.easyMode && !prefs.effects.reduceMotion && item.kind in KINDS

    /** Which of the title's [videos] plays: the first the server lists (Jellyfin lists them by name). */
    fun pick(videos: List<MediaItem>): MediaItem? = videos.firstOrNull { !it.isMissing }

    /** How long the video takes to fade in over the artwork once it shows its first frame. */
    const val FADE_IN_MS = 1_200
}
