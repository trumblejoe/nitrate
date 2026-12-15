package dev.nitrate.core.details

import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playlists.PlaylistPlaces
import dev.nitrate.core.playlists.PlaylistStatus

/**
 * A collection's own page (both apps), shaped like a playlist's: its titles in release order, how
 * many are watched, and what Continue carries on with. A show in a collection counts as watched
 * once all of it is; playing it plays its next episode (`PlayTargets`).
 */
object CollectionPages {
    /** The collection's titles in release order (premiere date, then year, then name), as the player's Next in collection goes. */
    fun inOrder(contents: List<MediaItem>): List<MediaItem> =
        contents.sortedWith(compareBy<MediaItem>({ it.premiereDateMs ?: Long.MAX_VALUE }, { it.productionYear ?: Int.MAX_VALUE }, { it.sortName ?: it.name }))

    /** How many are watched and what's next: the one under way, else the first unwatched after the furthest watched. */
    fun status(ordered: List<MediaItem>): PlaylistStatus = PlaylistPlaces.progress(ordered.filterNot { it.isMissing })

    /** Whether Continue is worth offering: something is next, and it isn't simply the first title not yet started. */
    fun canContinue(ordered: List<MediaItem>, status: PlaylistStatus): Boolean {
        val next = status.next ?: return false
        return status.resuming || next.id != ordered.firstOrNull { !it.isMissing }?.id
    }

    /** What Shuffle plays: the titles that play on their own (a show stays out of a shuffled queue). */
    fun shuffleable(ordered: List<MediaItem>): List<MediaItem> = ordered.filter { it.isPlayable }
}
