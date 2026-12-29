package dev.raven.core.rows

import dev.raven.core.model.MediaItem
import dev.raven.core.words.words

/**
 * The user's favourite films and shows with something left to watch, newest in the library first:
 * what they've put aside for later. On Home, what's already under way stays in Continue Watching
 * and Next Up ([notUnderWay]), so no title is there twice.
 */
object UnwatchedFavourites {
    /** The row's key: display settings are saved against it. */
    const val KEY = "home/unwatched_favorites"
    val TITLE = words("row_unwatched_favorites")

    /** [favourites] without the titles in [underWay] (what's part way and what's next), a show going by its episodes there. */
    fun notUnderWay(favourites: List<MediaItem>, underWay: List<MediaItem>): List<MediaItem> {
        val taken = underWay.flatMap { listOfNotNull(it.id, it.seriesId) }.toSet()
        return favourites.filter { it.id !in taken }
    }
}
