package dev.nitrate.android.themes

import dev.nitrate.android.nowMs
import dev.nitrate.core.MediaServer
import dev.nitrate.core.themes.CutoutScene
import dev.nitrate.core.themes.TitleCutoutsAnswer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The Companion's title-theme cutouts (feature `cutouts`), asked once per title and kept while the
 * app runs. Kept per account (frames are listed only to those who watched them), so another
 * account never sees this one's. A title still waiting for the server's overnight work is asked again
 * after [AgainAfterMs].
 */
class TitleCutouts(
    private val server: MediaServer,
    private val offered: () -> Boolean,
    private val now: () -> Long = ::nowMs,
) {
    private val lock = Mutex()
    private val answers = HashMap<String, Pair<TitleCutoutsAnswer, Long>>()

    /** [ownerId]'s cutouts when already known (no asking), else null. */
    fun known(ownerId: String): List<String>? {
        if (!offered()) return emptyList()
        val (answer, at) = answers[key(ownerId)] ?: return null
        return answer.pictures.takeIf { !answer.making || now() - at < AgainAfterMs }
    }

    /** [ownerId]'s cutouts, asked of the server when not known (empty without the Companion, or when asking fails). */
    suspend fun get(ownerId: String): List<String> {
        if (!offered()) return emptyList()
        known(ownerId)?.let { return it }
        return lock.withLock {
            known(ownerId) ?: run {
                val answer = runCatching { server.titleCutouts(ownerId) }.getOrElse { TitleCutoutsAnswer() }
                answers[key(ownerId)] = answer to now()
                answer.pictures
            }
        }
    }

    /** The frame [picture] (one of this account's known cutouts) stands in, when it was cut from one. */
    fun sceneOf(picture: String): CutoutScene? {
        val mine = (server.userId ?: "") + "/"
        return answers.entries.firstNotNullOfOrNull { (key, answer) -> if (key.startsWith(mine)) answer.first.scenes[picture] else null }
    }

    private fun key(ownerId: String) = (server.userId ?: "") + "/" + ownerId

    companion object {
        /** A title whose cutouts are waiting for the overnight work is asked again after this long. */
        const val AgainAfterMs = 60 * 60_000L
    }
}
