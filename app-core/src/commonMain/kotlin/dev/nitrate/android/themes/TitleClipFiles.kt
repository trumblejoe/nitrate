package dev.nitrate.android.themes

import dev.nitrate.android.files.File
import dev.nitrate.android.nowMs
import dev.nitrate.core.MediaServer
import dev.nitrate.core.themes.ClipKind
import dev.nitrate.core.themes.OpeningStatus
import dev.nitrate.core.themes.PlayingClip
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The clip playing behind a title here: the title (a show or a film), the clip's id and its kind. */
data class ShownClip(val titleId: String, val clipId: String, val kind: ClipKind)

/**
 * Titles' clips on this device (core `themes/TitleOpenings`): the Companion makes them overnight
 * (feature `titleclips`) and names, for each user, the one that plays behind a title
 * ([MediaServer.playingClip]: a show's latest later moment they've reached, else its opening, else its
 * first moment; a film's moment). Each is downloaded once, the first time a page asks for it, then
 * kept in [folder] (`<title id>.<clip id>.mp4`) and played from there; the download belongs to the page
 * that asked, so leaving the page stops it. Only the clip the server named for this user is ever
 * shown (never a file another profile on this device reached). A ready answer is asked again after
 * [READY_RECHECK_MS] (the user may have reached a later moment since), any other after [RECHECK_MS],
 * and [forget] (after Make now, Remove, Hide or Restore) asks at once. A child's profile gets only
 * clips the Companion marked calm. Past [maxBytes], the clips played longest ago are removed.
 */
class TitleClipFiles(
    private val server: MediaServer,
    private val folder: File,
    private val maxBytes: Long = MAX_BYTES,
    private val now: () -> Long = ::nowMs,
) {
    private val lock = Mutex()
    private val asked = HashMap<String, Pair<PlayingClip, Long>>()
    private val shown = HashMap<String, ShownClip>()
    private val broken = HashSet<String>()

    /** The answer kept for [key]: a ready clip's for [READY_RECHECK_MS], any other for [RECHECK_MS]. */
    private fun answerFor(key: String): PlayingClip? = asked[key]?.let { (answer, at) ->
        answer.takeIf { now() - at < if (it.status == OpeningStatus.READY) READY_RECHECK_MS else RECHECK_MS }
    }

    /** Forgets what the server said about [titleId], so it's asked again. */
    suspend fun forget(titleId: String) = lock.withLock { forgetting(titleId) }

    private fun forgetting(titleId: String) {
        asked.remove(key(titleId, false))
        asked.remove(key(titleId, true))
        shown.remove(key(titleId, false))
    }

    /** [titleId]'s clip when already known (no asking); with [calmOnly] (a child's profile), only one known to be calm. */
    fun known(titleId: String, calmOnly: Boolean = false): ThemeVideo? {
        val answer = asked[key(titleId, calmOnly)]?.first ?: return null
        if (calmOnly && !answer.calm) return null
        return answer.takeIf { it.status == OpeningStatus.READY }?.id?.let { fileOf(titleId, it) }?.takeIf { it.name !in broken }?.let(::video)
    }

    /**
     * [titleId]'s clip for this user: the kept file, or downloaded now when the server names one not
     * kept yet; null when there's none. With [calmOnly] (a child's profile), only one marked calm.
     */
    suspend fun get(titleId: String, calmOnly: Boolean = false): ThemeVideo? = lock.withLock {
        val key = key(titleId, calmOnly)
        val answer = answerFor(key) ?: runCatching { server.playingClip(titleId, calmOnly) }.getOrNull()?.also { asked[key] = it to now() }
            // Couldn't ask: what the server said last.
            ?: asked[key]?.first
            ?: return@withLock null
        if (calmOnly && !answer.calm) return@withLock null
        val id = answer.id?.takeIf { answer.status == OpeningStatus.READY } ?: return@withLock null
        val file = fileOf(titleId, id) ?: answer.url?.let { download(titleId, id, it) }
        file?.takeIf { it.name !in broken }?.also {
            it.setLastModified(now())
            shown[key(titleId, false)] = ShownClip(titleId, id, answer.kind ?: ClipKind.MOMENT)
        }?.let(::video)
    }

    /** The clip shown last behind [titleId], for Remove and Hide for me; null when none was. */
    fun shownFor(titleId: String): ShownClip? = shown[key(titleId, false)]

    /**
     * Remove (admins): [clip] goes for everyone on the server, and from this device. False when the
     * server couldn't be told.
     */
    suspend fun remove(clip: ShownClip): Boolean = lock.withLock {
        if (runCatching { server.removeTitleClip(clip.titleId, clip.clipId) }.isFailure) return@withLock false
        fileOf(clip.titleId, clip.clipId)?.delete()
        forgetting(clip.titleId)
        true
    }

    /**
     * Hide for me: [clip] never plays for this user again; the file stays for anyone else on this
     * device who still has it. False when the server couldn't be told.
     */
    suspend fun hide(clip: ShownClip): Boolean = lock.withLock {
        if (runCatching { server.hideTitleClip(clip.titleId, clip.clipId) }.isFailure) return@withLock false
        forgetting(clip.titleId)
        true
    }

    /** [video] wouldn't play: it's removed, and downloaded again the next time the app runs. */
    suspend fun failed(video: ThemeVideo) = lock.withLock {
        val file = folder.listFiles()?.firstOrNull { video(it) == video } ?: return@withLock
        broken += file.name
        file.delete()
    }

    private suspend fun download(titleId: String, id: String, url: String): File? {
        if (!SAFE.matches(titleId) || !SAFE.matches(id)) return null
        folder.mkdirs()
        val bytes = runCatching { server.titleClipBytes(url) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        val part = File(folder, "$titleId.$id.part")
        val file = File(folder, "$titleId.$id.mp4")
        if (runCatching { part.writeBytes(bytes) }.isFailure || !part.renameTo(file)) {
            part.delete()
            return null
        }
        trim(keep = file)
        return file
    }

    // Past the cap, the clips played longest ago go first (never the one just downloaded).
    private fun trim(keep: File) {
        val files = folder.listFiles { it.extension == "mp4" }.orEmpty().sortedBy { it.lastModified() }.toMutableList()
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= maxBytes) break
            if (f.name == keep.name) continue
            total -= f.length()
            f.delete()
        }
    }

    private fun fileOf(titleId: String, id: String): File? =
        if (SAFE.matches(titleId) && SAFE.matches(id)) File(folder, "$titleId.$id.mp4").takeIf { it.exists() } else null

    private fun video(file: File) = ThemeVideo(fileUrl(file.absolutePath), emptyMap())

    private fun key(titleId: String, calmOnly: Boolean) = (server.serverUrl ?: "") + "/" + (server.userId ?: "") + "/" + titleId + if (calmOnly) "/calm" else ""

    companion object {
        /** The most the kept clips take on a device together. */
        const val MAX_BYTES = 300L * 1024 * 1024

        /** How long an answer other than a ready clip is kept before the server is asked again. */
        const val RECHECK_MS = 60_000L

        /** How long a ready answer is kept: the user may have watched far enough for a later moment since. */
        const val READY_RECHECK_MS = 10 * 60_000L

        private val SAFE = Regex("[A-Za-z0-9-]+")

        /** A local file's address for the platforms' players (a Windows path too). */
        fun fileUrl(path: String): String {
            val p = path.replace('\\', '/').replace(" ", "%20")
            return if (p.startsWith("/")) "file://$p" else "file:///$p"
        }
    }
}
