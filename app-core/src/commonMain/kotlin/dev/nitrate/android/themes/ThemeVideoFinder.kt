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
 * What plays behind a title: its theme video (core `themes/ThemeVideos`) when those are on and it has
 * one, else, when clips are on, its show's opening clip ([OpeningClips], core `themes/TitleOpenings`),
 * else its moment clip (a film's own, or its show's: [moments]). Theme videos are asked once per title
 * and kept while the app runs, per account; only ever asked while the switch for them is on. On a
 * child's profile ([calmOnly]) only clips the Companion marked calm play.
 */
class ThemeVideoFinder(
    private val server: MediaServer,
    private val openings: OpeningClips,
    private val moments: OpeningClips? = null,
    private val calmOnly: suspend () -> Boolean = { false },
) {
    @kotlin.concurrent.Volatile private var calm = false
    private val changesNow = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Counts clips refused here ("Not this clip"): what plays behind a title is looked for again when it changes. */
    val changes: kotlinx.coroutines.flow.StateFlow<Int> = changesNow
    private val lock = Mutex()
    private val found = HashMap<String, String?>()

    /** What plays behind [item]'s page when already known (no asking); null when nothing does or it isn't known yet. */
    fun known(item: MediaItem, videos: Boolean, openingsOn: Boolean): ThemeVideo? {
        if (videos) found[key(item.id)]?.let { return video(it) }
        if (openingsOn) {
            TitleOpenings.showOf(item)?.let { show -> openings.known(show, calm)?.let { return it } }
            TitleOpenings.ownerOf(item)?.let { owner -> moments?.known(owner, calm)?.let { return it } }
        }
        return null
    }

    /** What plays behind [item]'s page, asked of the server (and an opening clip downloaded) when not known; null when nothing does. */
    suspend fun find(item: MediaItem, videos: Boolean, openingsOn: Boolean): ThemeVideo? {
        if (videos) get(item.id)?.let { return it }
        if (!openingsOn) return null
        calm = runCatching { calmOnly() }.getOrDefault(true)
        TitleOpenings.showOf(item)?.let { show -> openings.get(show, calm)?.let { return it } }
        return TitleOpenings.ownerOf(item)?.let { owner -> moments?.get(owner, calm) }
    }

    /** Which clip plays behind [item] when one is kept, for "Not this clip": its kind and the title it's [item]'s through. */
    fun clipOf(item: MediaItem): Pair<dev.nitrate.core.themes.ClipKind, String>? {
        TitleOpenings.showOf(item)?.let { show -> if (openings.keptId(show) != null) return dev.nitrate.core.themes.ClipKind.OPENING to show }
        TitleOpenings.ownerOf(item)?.let { owner -> if (moments?.keptId(owner) != null) return dev.nitrate.core.themes.ClipKind.MOMENT to owner }
        return null
    }

    /**
     * The server was asked to make [itemId]'s clips now (Make now; a film's or a show's id): what it
     * said about them before is forgotten, so pages open after it ask again and play the new ones.
     */
    suspend fun forget(itemId: String) {
        openings.forget(itemId)
        moments?.forget(itemId)
        changesNow.value++
    }

    /** "Not this clip" for what plays behind [item]: dropped here and on the server. False when there was none, or the server couldn't be told. */
    suspend fun refuse(item: MediaItem): Boolean {
        val (kind, id) = clipOf(item) ?: return false
        val done = if (kind == dev.nitrate.core.themes.ClipKind.OPENING) openings.refuse(id) else moments?.refuse(id) == true
        if (done) changesNow.value++
        return done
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
        if (video.headers.isEmpty()) {
            openings.failed(video)
            moments?.failed(video)
        }
    }

    private fun video(id: String): ThemeVideo? = server.themeVideoUrl(id)?.let { ThemeVideo(it, mapOf("Authorization" to server.authorizationHeader())) }

    private fun key(itemId: String) = (server.userId ?: "") + "/" + itemId
}
