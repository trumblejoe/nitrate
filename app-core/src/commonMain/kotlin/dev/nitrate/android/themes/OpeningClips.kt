package dev.nitrate.android.themes

import dev.nitrate.android.files.File
import dev.nitrate.android.nowMs
import dev.nitrate.core.MediaServer
import dev.nitrate.core.themes.ClipKind
import dev.nitrate.core.themes.OpeningClipAnswer
import dev.nitrate.core.themes.OpeningStatus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shows' opening clips on this device (core `themes/TitleOpenings`): the Companion makes each overnight
 * (feature `openings`), and a show's is downloaded once, the first time one of its pages opens, then
 * kept in [folder] (`<show id>.<clip id>.mp4`) and played from there. A ready clip's answer is kept
 * while the app runs (a new clip id replaces the kept one); any other ("not made yet", "none") is asked
 * again after [RECHECK_MS], so a clip made since (overnight, or by Make now: [forget]) shows; the download belongs to the
 * page that asked, so leaving the page (to play something, say) stops it. Past [maxBytes], the clips
 * played longest ago are removed. Titles' moment clips are kept the same way by an instance of their
 * own ([kind] [ClipKind.MOMENT], its own folder). A child's profile gets only clips the Companion
 * marked calm. "Not this clip" ([refuse]) drops the kept clip here and on the server.
 */
class OpeningClips(
    private val server: MediaServer,
    private val folder: File,
    private val maxBytes: Long = MAX_BYTES,
    private val now: () -> Long = ::nowMs,
    private val kind: ClipKind = ClipKind.OPENING,
) {
    private suspend fun ask(id: String): OpeningClipAnswer =
        if (kind == ClipKind.OPENING) server.openingClip(id) else server.momentClip(id)

    private val lock = Mutex()
    private val asked = HashMap<String, Pair<OpeningClipAnswer, Long>>()

    /** The answer kept for [key]: a ready clip's for good, any other for [RECHECK_MS]. */
    private fun answerFor(key: String): OpeningClipAnswer? = asked[key]?.let { (answer, at) ->
        answer.takeIf { it.status == OpeningStatus.READY || now() - at < RECHECK_MS }
    }

    /** Forgets what the server said about [showId], so it's asked again (after Make now). */
    suspend fun forget(showId: String) = lock.withLock { asked.remove(key(showId)); Unit }
    private val broken = HashSet<String>()

    /** [showId]'s kept clip, when there is one (no asking); with [calmOnly] (a child's profile), only one known to be calm. */
    fun known(showId: String, calmOnly: Boolean = false): ThemeVideo? {
        val answer = asked[key(showId)]?.first
        if (calmOnly && answer?.calm != true) return null
        return kept(showId)?.takeIf { it.name !in broken && answer?.status?.let(::shown) != false }?.let(::video)
    }

    /**
     * [showId]'s clip: the kept one, or downloaded now when the server has a newer one; null when
     * there's none. With [calmOnly] (a child's profile), only one the Companion marked calm.
     */
    suspend fun get(showId: String, calmOnly: Boolean = false): ThemeVideo? = lock.withLock {
        val kept = kept(showId)
        val answer = answerFor(key(showId)) ?: runCatching { ask(showId) }.getOrNull()?.also { asked[key(showId)] = it to now() }
        if (calmOnly && answer?.calm != true) return@withLock null
        val file = when {
            // Couldn't ask: the kept clip, if any.
            answer == null -> kept
            answer.status in GONE -> { kept?.delete(); null }
            !shown(answer.status) -> null
            answer.status == OpeningStatus.READY && answer.id != null && answer.url != null && kept?.let(::idOf) != answer.id ->
                download(showId, answer.id!!, answer.url!!)?.also { kept?.delete() } ?: kept
            else -> kept
        }
        file?.takeIf { it.name !in broken }?.also { it.setLastModified(now()) }?.let(::video)
    }

    /** The id of [showId]'s kept clip, for "Not this clip"; null when none is kept. */
    fun keptId(showId: String): String? = kept(showId)?.let(::idOf)

    /**
     * "Not this clip": [showId]'s kept clip is removed here and dropped on the server for everyone
     * (an opening isn't made again from the same episode; a moment is made from another part).
     * False when there was none or the server couldn't be told.
     */
    suspend fun refuse(showId: String): Boolean = lock.withLock {
        val file = kept(showId) ?: return@withLock false
        if (runCatching { server.refuseClip(kind, showId, idOf(file)) }.isFailure) return@withLock false
        file.delete()
        asked[key(showId)] = OpeningClipAnswer(OpeningStatus.REFUSED) to now()
        true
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

        /** How long an answer other than a ready clip is kept before the server is asked again. */
        const val RECHECK_MS = 60_000L

        private val SAFE = Regex("[A-Za-z0-9-]+")

        /** Statuses that mean the kept clip is gone for good: removed here too. */
        private val GONE = setOf(OpeningStatus.NONE, OpeningStatus.KEPT_OUT, OpeningStatus.REFUSED)

        /** A local file's address for the platforms' players (a Windows path too). */
        fun fileUrl(path: String): String {
            val p = path.replace('\\', '/').replace(" ", "%20")
            return if (p.startsWith("/")) "file://$p" else "file:///$p"
        }
    }
}
