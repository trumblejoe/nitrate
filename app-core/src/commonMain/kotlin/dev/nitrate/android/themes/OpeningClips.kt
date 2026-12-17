package dev.nitrate.android.themes

import dev.nitrate.android.files.File
import dev.nitrate.android.nowMs
import dev.nitrate.core.MediaServer
import dev.nitrate.core.themes.OpeningClipAnswer
import dev.nitrate.core.themes.OpeningStatus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shows' opening clips on this device (core `themes/TitleOpenings`): the Companion makes each overnight
 * (feature `openings`), and a show's is downloaded once, the first time one of its pages opens, then
 * kept in [folder] (`<show id>.<clip id>.mp4`) and played from there. The server is asked about a
 * show once while the app runs (a new clip id replaces the kept one); the download belongs to the
 * page that asked, so leaving the page (to play something, say) stops it. Past [maxBytes], the clips
 * played longest ago are removed.
 */
class OpeningClips(
    private val server: MediaServer,
    private val folder: File,
    private val maxBytes: Long = MAX_BYTES,
    private val now: () -> Long = ::nowMs,
) {
    private val lock = Mutex()
    private val asked = HashMap<String, OpeningClipAnswer>()
    private val broken = HashSet<String>()

    /** [showId]'s kept clip, when there is one (no asking). */
    fun known(showId: String): ThemeVideo? =
        kept(showId)?.takeIf { it.name !in broken && asked[key(showId)]?.status?.let(::shown) != false }?.let(::video)

    /** [showId]'s clip: the kept one, or downloaded now when the server has a newer one; null when there's none. */
    suspend fun get(showId: String): ThemeVideo? = lock.withLock {
        val kept = kept(showId)
        val answer = asked[key(showId)] ?: runCatching { server.openingClip(showId) }.getOrNull()?.also { asked[key(showId)] = it }
        val file = when {
            // Couldn't ask: the kept clip, if any.
            answer == null -> kept
            answer.status == OpeningStatus.NONE -> { kept?.delete(); null }
            !shown(answer.status) -> null
            answer.status == OpeningStatus.READY && answer.id != null && answer.url != null && kept?.let(::idOf) != answer.id ->
                download(showId, answer.id!!, answer.url!!)?.also { kept?.delete() } ?: kept
            else -> kept
        }
        file?.takeIf { it.name !in broken }?.also { it.setLastModified(now()) }?.let(::video)
    }

    /** [video] wouldn't play: it's removed, and downloaded again the next time the app runs. */
    suspend fun failed(video: ThemeVideo) = lock.withLock {
        val file = folder.listFiles()?.firstOrNull { video(it) == video } ?: return@withLock
        broken += file.name
        file.delete()
    }

    private suspend fun download(showId: String, id: String, url: String): File? {
        if (!SAFE.matches(showId) || !SAFE.matches(id)) return null
        folder.mkdirs()
        val bytes = runCatching { server.openingClipBytes(url) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        val part = File(folder, "$showId.$id.part")
        val file = File(folder, "$showId.$id.mp4")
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

    private fun kept(showId: String): File? =
        folder.listFiles { it.name.startsWith("$showId.") && it.extension == "mp4" }?.maxByOrNull { it.lastModified() }

    private fun idOf(file: File) = file.nameWithoutExtension.substringAfter('.')

    private fun shown(status: OpeningStatus) = status != OpeningStatus.OFF

    private fun video(file: File) = ThemeVideo(fileUrl(file.absolutePath), emptyMap())

    private fun key(showId: String) = (server.serverUrl ?: "") + "/" + (server.userId ?: "") + "/" + showId

    companion object {
        /** The most the kept clips take on a device together. */
        const val MAX_BYTES = 300L * 1024 * 1024

        private val SAFE = Regex("[A-Za-z0-9-]+")

        /** A local file's address for the platforms' players (a Windows path too). */
        fun fileUrl(path: String): String {
            val p = path.replace('\\', '/').replace(" ", "%20")
            return if (p.startsWith("/")) "file://$p" else "file:///$p"
        }
    }
}
