package dev.nitrate.android.themes

import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.themes.ThemeVideos
import dev.nitrate.core.themes.TitleOpenings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A video to play behind a details page: its address and the headers to ask for it with (Jellyfin
 * 12.4 takes no `api_key`; none for a clip kept on the device), and the stretch of it to loop:
 * [startMs] to [endMs] (null: to its end).
 */
data class ThemeVideo(val url: String, val headers: Map<String, String>, val startMs: Long = 0, val endMs: Long? = null)

/**
 * What plays behind a details page: the title's theme video (core `themes/ThemeVideos`) when those
 * are on and it has one, else its show's opening clip ([OpeningClips], core `themes/TitleOpenings`)
 * when those are on. Theme videos are asked once per title and kept while the app runs, per account;
 * only ever asked while the switch for them is on.
 */
class ThemeVideoFinder(private val server: MediaServer, private val openings: OpeningClips) {
    private val lock = Mutex()
    private val found = HashMap<String, String?>()

    /** What plays behind [item]'s page when already known (no asking); null when nothing does or it isn't known yet. */
    fun known(item: MediaItem, videos: Boolean, openingsOn: Boolean): ThemeVideo? {
        if (videos) found[key(item.id)]?.let { return video(it) }
        if (openingsOn) TitleOpenings.showOf(item)?.let { return openings.known(it) }
        return null
    }

    /** What plays behind [item]'s page, asked of the server (and an opening clip downloaded) when not known; null when nothing does. */
    suspend fun find(item: MediaItem, videos: Boolean, openingsOn: Boolean): ThemeVideo? {
        if (videos) get(item.id)?.let { return it }
        if (openingsOn) return TitleOpenings.showOf(item)?.let { openings.get(it) }
        return null
    }

    /** [itemId]'s theme video (its series' when it has none), asked of the server when not known; null when there is none. */
    suspend fun get(itemId: String): ThemeVideo? = lock.withLock {
        val k = key(itemId)
        val id = if (found.containsKey(k)) found[k] else runCatching { ThemeVideos.pick(server.themeVideos(itemId))?.id }.getOrNull().also { found[k] = it }
        id?.let(::video)
    }

    /**
     * [video] didn't play here (the player failed): a theme video isn't offered again for [item]
     * while the app runs; an opening clip is removed and downloaded again next time.
     */
    suspend fun failed(item: MediaItem, video: ThemeVideo) {
        lock.withLock { if (found[key(item.id)]?.let(::video) == video) found[key(item.id)] = null }
        if (video.headers.isEmpty()) openings.failed(video)
    }

    private fun video(id: String): ThemeVideo? = server.themeVideoUrl(id)?.let { ThemeVideo(it, mapOf("Authorization" to server.authorizationHeader())) }

    private fun key(itemId: String) = (server.userId ?: "") + "/" + itemId
}
