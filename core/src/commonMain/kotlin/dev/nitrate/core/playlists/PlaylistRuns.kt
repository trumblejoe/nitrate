package dev.nitrate.core.playlists

/**
 * The two ways one person can watch a playlist at once: at their own pace, and on its broadcast
 * schedule ([BroadcastSchedule]), each with a record of its own ([PlaylistRecord]). The playlist's id
 * alone means their own pace; "playlist~broadcast" its broadcast schedule, wherever a play, a card or
 * a page says which it's for. The server knows the playlist itself by [playlist] only.
 */
object PlaylistRuns {
    private const val BROADCAST = "~broadcast"

    /** [id]'s broadcast schedule. */
    fun broadcast(id: String): String = playlist(id) + BROADCAST

    /** The playlist itself. */
    fun playlist(id: String): String = id.substringBefore('~')

    fun isBroadcast(id: String): Boolean = id.endsWith(BROADCAST)
}
