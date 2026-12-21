package dev.nitrate.core.discover

/**
 * Browse more on Tonight's picks (docs/features/partners.md "Movie night"): the rest of what fits
 * tonight's choices as a slideshow of artwork, one title after another. Only pictures Jellyfin keeps
 * with its metadata are shown, so no media file is read and no drive holding the library is woken;
 * nothing is made or kept for it.
 */
object Discover {
    /** How long each picture stays. */
    const val PICTURE_MS = 7_000L

    /** At most this many of a title's backdrops are shown before the next title. */
    const val PICTURES_PER_TITLE = 2

    /** How many pictures [title] shows, from the [backdrops] it has (always one, its artwork or the stand-in). */
    fun pictures(backdrops: Int): Int = backdrops.coerceIn(1, PICTURES_PER_TITLE)

    /** Whether the pictures drift slowly closer while they show: not in Easy mode, with effects off or with Reduce motion. */
    fun moves(prefs: dev.nitrate.core.pages.DisplayPrefs): Boolean = !prefs.easyMode && prefs.effects.on && !prefs.effects.reduceMotion

    /** How far a picture has drifted closer by the time the next one comes. */
    const val DRIFT = 0.06f

    /** The title after [index] in a list of [count], round again from the start. */
    fun next(index: Int, count: Int): Int = if (count == 0) 0 else (index + 1) % count

    /** The title before [index], round from the end. */
    fun previous(index: Int, count: Int): Int = if (count == 0) 0 else (index - 1 + count) % count
}
