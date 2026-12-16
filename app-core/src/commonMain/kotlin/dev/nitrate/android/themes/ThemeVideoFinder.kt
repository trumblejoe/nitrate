package dev.nitrate.android.themes

import dev.nitrate.android.nowMs
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.DeviceCapabilities
import dev.nitrate.core.themes.ThemeVideos
import dev.nitrate.core.themes.TitleOpenings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A video to play behind a details page: its file's address and the headers to ask for it with
 * (Jellyfin 12.4 takes no `api_key`), and the stretch of it to loop: [startMs] to [endMs] (null: to
 * its end), for an opening taken from an episode.
 */
data class ThemeVideo(val url: String, val headers: Map<String, String>, val startMs: Long = 0, val endMs: Long? = null)

/**
 * What plays behind a details page: the title's theme video (core `themes/ThemeVideos`) when those
 * are on and it has one, else its show's opening (core `themes/TitleOpenings`) when those are on.
 * Each asked once per title (openings once per show) and kept while the app runs, per account; only
 * ever asked while the switch for it is on.
 */
class ThemeVideoFinder(private val server: MediaServer, private val capabilities: () -> DeviceCapabilities) {
    private val lock = Mutex()
    private val found = HashMap<String, String?>()
    private val openings = HashMap<String, ThemeVideo?>()
    private var inNetwork: Boolean? = null
    private var inNetworkAt = 0L

    /** What plays behind [item]'s page when already known (no asking); null when nothing does or it isn't known yet. */
    fun known(item: MediaItem, videos: Boolean, openingsOn: Boolean): ThemeVideo? {
        if (videos) found[key(item.id)]?.let { return video(it) }
        if (openingsOn) TitleOpenings.showOf(item)?.let { return openings[key(it)] }
        return null
    }

    /** What plays behind [item]'s page, asked of the server when not known; null when nothing does. */
    suspend fun find(item: MediaItem, videos: Boolean, openingsOn: Boolean): ThemeVideo? {
        if (videos) get(item.id)?.let { return it }
        if (openingsOn) return opening(item)
        return null
    }

    /** [itemId]'s theme video (its series' when it has none), asked of the server when not known; null when there is none. */
    suspend fun get(itemId: String): ThemeVideo? = lock.withLock {
        val k = key(itemId)
        val id = if (found.containsKey(k)) found[k] else runCatching { ThemeVideos.pick(server.themeVideos(itemId))?.id }.getOrNull().also { found[k] = it }
        id?.let(::video)
    }

    /**
     * [item]'s show's opening: the intro marked in one of its first season's first episodes, looped
     * from that episode's own file; null when none is marked, or away from the server's network.
     */
    suspend fun opening(item: MediaItem): ThemeVideo? = lock.withLock {
        val show = TitleOpenings.showOf(item) ?: return@withLock null
        if (!atHome()) return@withLock null
        val k = key(show)
        if (openings.containsKey(k)) return@withLock openings[k]
        val made = runCatching { findOpening(show) }
        // A failure to ask isn't remembered: the next visit asks again.
        made.getOrNull().also { if (made.isSuccess) openings[k] = it }
    }

    /**
     * [video] didn't play here (the player failed): it isn't offered again while the app runs, for
     * [item]'s show (an opening) or [item] (a theme video).
     */
    suspend fun failed(item: MediaItem, video: ThemeVideo) = lock.withLock {
        TitleOpenings.showOf(item)?.let { show -> if (openings[key(show)] == video) openings[key(show)] = null }
        if (found[key(item.id)]?.let(::video) == video) found[key(item.id)] = null
    }

    private suspend fun findOpening(show: String): ThemeVideo? {
        val season = TitleOpenings.firstSeason(server.seasons(show)) ?: return null
        for (episode in TitleOpenings.episodesToTry(server.episodes(show, season.id))) {
            val stretch = TitleOpenings.opening(server.mediaSegments(episode.id)) ?: continue
            // Only a file this device decodes in hardware: never a struggling decoder behind the page.
            if (!TitleOpenings.playsHere(server.mediaSource(episode.id), capabilities())) continue
            val url = server.themeVideoUrl(episode.id) ?: return null
            return ThemeVideo(url, headers(), stretch.startMs, stretch.endMs)
        }
        return null
    }

    /** Whether this device is on the server's own network (asked again every 10 minutes); unknown counts as yes. */
    private suspend fun atHome(): Boolean {
        val now = nowMs()
        if (inNetwork == null || now - inNetworkAt > NETWORK_CHECK_MS) {
            inNetwork = runCatching { server.inServerNetwork() }.getOrNull() ?: true
            inNetworkAt = now
        }
        return inNetwork != false
    }

    private fun video(id: String): ThemeVideo? = server.themeVideoUrl(id)?.let { ThemeVideo(it, headers()) }

    private fun headers() = mapOf("Authorization" to server.authorizationHeader())

    private fun key(itemId: String) = (server.userId ?: "") + "/" + itemId

    private companion object {
        const val NETWORK_CHECK_MS = 10 * 60_000L
    }
}
