package dev.raven.android.playback

import dev.raven.android.nowMs
import dev.raven.core.MediaServer
import dev.raven.core.model.MediaItem
import dev.raven.core.model.MediaSource
import dev.raven.core.playback.TrackSetup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * What the player asks the server first (the title with its file, what its tracks are chosen by, and
 * the quality for where the device is), asked from the moment Play is pressed, while the checks before
 * playing still run. The player takes each answer once; one it can't use (another title or account,
 * too old, failed) is asked for afresh, so this only ever saves time.
 */
class PlayAhead(
    private val server: MediaServer,
    private val scope: () -> CoroutineScope,
    private val decide: suspend (MediaItem, MediaSource) -> TrackSetup,
    private val quality: suspend () -> Unit,
    private val clock: () -> Long = ::nowMs,
) {
    private class Asked(val itemId: String, val account: String?, val pressedMs: Long, val atMs: Long) {
        var title: Deferred<Pair<MediaItem, MediaSource?>?>? = null
        var tracks: Deferred<TrackSetup?>? = null
    }

    private var asked: Asked? = null

    /** [itemId] is about to play, once the checks agree; Play was pressed at [pressedMs]. */
    fun begin(itemId: String, pressedMs: Long = clock()) {
        val now = Asked(itemId, server.currentAccountKey, pressedMs, clock())
        val scope = scope()
        val title = scope.async { runCatching { server.itemToPlay(itemId) }.getOrNull() }
        now.title = title
        now.tracks = scope.async {
            title.await()?.let { (item, source) -> source?.let { runCatching { decide(item, it) }.getOrNull() } }
        }
        // Kept by whoever works it out, so the player's own asking finds it known (or on its way).
        scope.launch { runCatching { quality() } }
        asked = now
    }

    private fun askedFor(itemId: String): Asked? =
        asked?.takeIf { it.itemId == itemId && it.account == server.currentAccountKey && clock() - it.atMs in 0..KEPT_MS }

    /** [MediaServer.itemToPlay], from what was asked ahead when there is any. */
    suspend fun title(itemId: String): Pair<MediaItem, MediaSource?> {
        val ahead = askedFor(itemId)
        val title = ahead?.title
        ahead?.title = null
        return title?.await() ?: server.itemToPlay(itemId)
    }

    /** The tracks worked out ahead for [item] from this very [source], or null: work them out. */
    suspend fun tracks(item: MediaItem, source: MediaSource): TrackSetup? {
        val ahead = askedFor(item.id)
        val tracks = ahead?.tracks
        ahead?.tracks = null
        return tracks?.await()?.takeIf { it.source == source }
    }

    /** How long ago Play was pressed for [itemId], for the playback log; null when it wasn't (a queue, another device). */
    fun sincePressed(itemId: String): Long? = askedFor(itemId)?.let { clock() - it.pressedMs }

    private companion object {
        /** Longer than this (a question left open): the resume point or the file may have changed since. */
        const val KEPT_MS = 30_000L
    }
}
