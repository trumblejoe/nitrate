package dev.raven.core.playlists

import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem

/**
 * The ways one person can watch the same thing at once, each with a record of its own ([PlaylistRecord]):
 * a playlist at their own pace (its id alone) and on its broadcast schedule ([BroadcastSchedule],
 * "playlist~broadcast"), a show watched again beside their own Watched marks ([Rewatches],
 * "show~rewatch"), and a title on each of their watchlists ([Watchlists], "title~list.<list>"; a playlist or
 * collection on one says so at the end). Used wherever a play, a card or a page says which it's for; the
 * server knows the title itself by [playlist] only.
 */
object PlaylistRuns {
    private const val BROADCAST = "~broadcast"
    private const val REWATCH = "~rewatch"
    private const val LIST = "~list."
    private const val OF_PLAYLIST = ".playlist"
    private const val OF_COLLECTION = ".collection"

    /** [id]'s broadcast schedule. */
    fun broadcast(id: String): String = playlist(id) + BROADCAST

    /** The rewatch of show [id]. */
    fun rewatch(id: String): String = playlist(id) + REWATCH

    /** The title [id] (a [kind]) on watchlist [listId]. */
    fun listed(id: String, kind: ItemKind, listId: String): String = playlist(id) + LIST + listId + when (kind) {
        ItemKind.PLAYLIST -> OF_PLAYLIST
        ItemKind.BOX_SET -> OF_COLLECTION
        else -> ""
    }

    /** The playlist (or the show watched again, or the title on a watchlist) itself. */
    fun playlist(id: String): String = id.substringBefore('~')

    fun isBroadcast(id: String): Boolean = id.endsWith(BROADCAST)

    fun isRewatch(id: String?): Boolean = id?.endsWith(REWATCH) == true

    fun isListed(id: String?): Boolean = id?.contains(LIST) == true

    /** The watchlist [run] is on; null: it's on none. */
    fun listOf(run: String?): String? = run?.takeIf(::isListed)?.substringAfter(LIST)?.substringBefore('.')

    /** What the Companion keeps [run]'s record under besides its title: the watchlist, and what kind of title it is there. */
    internal fun listKey(run: String): String? = run.takeIf(::isListed)?.substringAfter(LIST)

    /** [listKey] back to a run of [id]. */
    internal fun fromListKey(id: String, key: String): String = playlist(id) + LIST + key

    /**
     * There only while it's kept ([PlaylistRecord]): a rewatch until it's over or stopped, a watchlist's title until it's
     * taken off. A title's page shows its marks as this one has them, not the user's own.
     */
    fun isApart(id: String?): Boolean = isRewatch(id) || isListed(id)

    /** A collection on a watchlist. */
    fun isCollection(id: String?): Boolean = isListed(id) && id!!.endsWith(OF_COLLECTION)

    /** A playlist, however it's being watched: it has a page of its own, and a name to go by. */
    fun isPlaylist(id: String?): Boolean = id != null && !isRewatch(id) && (!isListed(id) || id.endsWith(OF_PLAYLIST))

    /** Whether [run] is a show or film of its own, rather than many titles in an order: it goes by the title's own name and page. */
    fun isTitle(id: String?): Boolean = id != null && !isPlaylist(id) && !isCollection(id)

    /** Whether opening or playing [item] from [run]'s page stays in it: of a show or film only itself and its parts, anything from a playlist's or collection's. */
    fun carries(run: String, item: MediaItem): Boolean = !isTitle(run) || Rewatches.holds(run, item)
}
