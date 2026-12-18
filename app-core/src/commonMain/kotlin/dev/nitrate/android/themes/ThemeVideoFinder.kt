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
 * [startMs] to [endMs] (null: to its end). A title's clip ([clip]: an opening or a moment) is framed
 * on its people ([focus], when the Companion found them) and drifts slowly while the page moves (core
 * `themes/ClipDrift`); a theme video stays as it is.
 */
data class ThemeVideo(
    val url: String,
    val headers: Map<String, String>,
    val startMs: Long = 0,
    val endMs: Long? = null,
    val clip: Boolean = false,
    val focus: dev.nitrate.core.themes.ClipFocus? = null,
)

/**
 * What plays behind a title: its theme video (core `themes/ThemeVideos`) when those are on and it has
 * one, else, when clips are on, the clip the Companion names for this user ([TitleClipFiles], core
 * `themes/TitleOpenings`): a film's, or its show's for a show, season or episode. Theme videos are asked
 * once per title and kept while the app runs, per account; only ever asked while the switch for them is
 * on. On a child's profile ([calmOnly]) only clips the Companion marked calm play.
 */
class ThemeVideoFinder(
    private val server: MediaServer,
    private val clips: TitleClipFiles? = null,
    private val calmOnly: suspend () -> Boolean = { false },
) {
    @kotlin.concurrent.Volatile private var calm = false
    private val changesNow = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Counts changes made here (Remove, Hide for me, Make now, Restore): what plays behind a title is looked for again when it changes. */
    val changes: kotlinx.coroutines.flow.StateFlow<Int> = changesNow
    private val lock = Mutex()
    private val found = HashMap<String, String?>()

    /** What plays behind [item]'s page when already known (no asking); null when nothing does or it isn't known yet. */
    fun known(item: MediaItem, videos: Boolean, openingsOn: Boolean): ThemeVideo? {
        if (videos) found[key(item.id)]?.let { return video(it) }
        if (openingsOn) TitleOpenings.ownerOf(item)?.let { title -> clips?.known(title, calm)?.let { return it } }
        return null
    }

    /** What plays behind [item]'s page, asked of the server (and its clip downloaded) when not known; null when nothing does. */
    suspend fun find(item: MediaItem, videos: Boolean, openingsOn: Boolean): ThemeVideo? {
        if (videos) get(item.id)?.let { return it }
        if (!openingsOn) return null
        calm = runCatching { calmOnly() }.getOrDefault(true)
        return TitleOpenings.ownerOf(item)?.let { title -> clips?.get(title, calm) }
    }

    /** The clip playing behind [item]'s page, for Remove and Hide for me; null when none is. */
    fun clipOf(item: MediaItem): ShownClip? = TitleOpenings.ownerOf(item)?.let { clips?.shownFor(it) }

    /**
     * Something changed [itemId]'s clips on the server (Make now, Remove, Restore, Show hidden clips;
     * a film's or a show's id): what it said about them before is forgotten, so pages ask again.
     */
    suspend fun forget(itemId: String) {
        clips?.forget(itemId)
        changesNow.value++
    }

    /** Remove (admins): [clip] goes for everyone. False when the server couldn't be told. */
    suspend fun remove(clip: ShownClip): Boolean = (clips?.remove(clip) == true).also { if (it) changesNow.value++ }

    /** Hide for me: [clip] never plays for this user again. False when the server couldn't be told. */
    suspend fun hide(clip: ShownClip): Boolean = (clips?.hide(clip) == true).also { if (it) changesNow.value++ }

    /** [itemId]'s theme video (its series' when it has none), asked of the server when not known; null when there is none. */
    suspend fun get(itemId: String): ThemeVideo? = lock.withLock {
        val k = key(itemId)
        val id = if (found.containsKey(k)) found[k] else runCatching { ThemeVideos.pick(server.themeVideos(itemId))?.id }.getOrNull().also { found[k] = it }
        id?.let(::video)
    }

    /**
     * [video] didn't play here (the player failed): a theme video isn't offered again for [item]
     * while the app runs; a clip is removed and downloaded again next time.
     */
    suspend fun failed(item: MediaItem, video: ThemeVideo) {
        lock.withLock { if (found[key(item.id)]?.let(::video) == video) found[key(item.id)] = null }
        if (video.headers.isEmpty()) clips?.failed(video)
    }

    private fun video(id: String): ThemeVideo? = server.themeVideoUrl(id)?.let { ThemeVideo(it, mapOf("Authorization" to server.authorizationHeader())) }

    private fun key(itemId: String) = (server.userId ?: "") + "/" + itemId
}
