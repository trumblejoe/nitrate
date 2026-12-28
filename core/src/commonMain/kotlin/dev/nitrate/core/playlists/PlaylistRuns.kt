package dev.nitrate.core.playlists

/**
 * The ways one person can watch the same thing at once, each with a record of its own ([PlaylistRecord]):
 * a playlist at their own pace (its id alone) and on its broadcast schedule ([BroadcastSchedule],
 * "playlist~broadcast"), and a show watched again beside their own Watched marks ([Rewatches],
 * "show~rewatch"). Used wherever a play, a card or a page says which it's for; the server knows the
 * playlist or show itself by [playlist] only.
 */
object PlaylistRuns {
    private const val BROADCAST = "~broadcast"
    private const val REWATCH = "~rewatch"

    /** [id]'s broadcast schedule. */
    fun broadcast(id: String): String = playlist(id) + BROADCAST

    /** The rewatch of show [id]. */
    fun rewatch(id: String): String = playlist(id) + REWATCH

    /** The playlist (or the show watched again) itself. */
    fun playlist(id: String): String = id.substringBefore('~')

    fun isBroadcast(id: String): Boolean = id.endsWith(BROADCAST)

    fun isRewatch(id: String?): Boolean = id?.endsWith(REWATCH) == true
}
