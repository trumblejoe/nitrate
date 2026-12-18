package dev.nitrate.android.themes

import dev.nitrate.core.MediaServer
import dev.nitrate.core.themes.ThemeVideos
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A theme video to play: its file's address and the headers to ask for it with (Jellyfin 12.4 takes no
 * `api_key`). A [trailer] (Previews) plays once with sound and the whole picture shown; a theme video
 * silently on a loop, cropped to fill.
 */
data class ThemeVideo(val url: String, val headers: Map<String, String>, val trailer: Boolean = false)

/**
 * Which theme video a details page plays (core `themes/ThemeVideos`), asked once per title and kept
 * while the app runs, per account; only ever asked while theme videos are on.
 */
class ThemeVideoFinder(private val server: MediaServer) {
    private val lock = Mutex()
    private val found = HashMap<String, String?>()

    /** [itemId]'s theme video when already known (no asking); null when it has none or isn't known yet. */
    fun known(itemId: String): ThemeVideo? = found[key(itemId)]?.let(::video)

    /** [itemId]'s theme video (its series' when it has none), asked of the server when not known; null when there is none. */
    suspend fun get(itemId: String): ThemeVideo? = lock.withLock {
        val k = key(itemId)
        val id = if (found.containsKey(k)) found[k] else runCatching { ThemeVideos.pick(server.themeVideos(itemId))?.id }.getOrNull().also { found[k] = it }
        id?.let(::video)
    }

    private fun video(id: String): ThemeVideo? = server.themeVideoUrl(id)?.let { ThemeVideo(it, mapOf("Authorization" to server.authorizationHeader())) }

    private fun key(itemId: String) = (server.userId ?: "") + "/" + itemId
}
