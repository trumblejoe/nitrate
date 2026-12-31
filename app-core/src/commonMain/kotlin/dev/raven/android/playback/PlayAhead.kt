package dev.raven.android.playback

import dev.raven.android.nowMs
import dev.raven.core.MediaServer
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.MediaKind
import dev.raven.core.model.MediaSource
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.playback.QualityDecision
import dev.raven.core.playback.TrackSetup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * What the player asks the server first (the title with its file, what its tracks are chosen by,
 * the quality for where the device is, and from those how to play it), asked from the moment Play is pressed, while the checks before
 * playing still run. The player takes each answer once; one it can't use (another title or account,
 * too old, failed) is asked for afresh, so this only ever saves time.
 */
class PlayAhead(
    private val server: MediaServer,
    private val scope: () -> CoroutineScope,
    private val decide: suspend (MediaItem, MediaSource) -> TrackSetup,
    private val quality: suspend () -> QualityDecision?,
    private val clock: () -> Long = ::nowMs,
) {
    private class Asked(val itemId: String, val account: String?, val pressedMs: Long, val atMs: Long) {
        var title: Deferred<Pair<MediaItem, MediaSource?>?>? = null
        var tracks: Deferred<TrackSetup?>? = null
        var how: Deferred<Pair<HowAsked, PlaybackPlan>?>? = null
        /** What the play waited for before the player, with how long each took. */
        val steps = mutableListOf<Pair<String, Long>>()
    }

    /** Everything the server's answer to how a title plays depends on, beside the device itself. */
    data class HowAsked(val itemId: String, val startMs: Long, val audioIndex: Int?, val subtitleIndex: Int?, val maxBitrate: Int?, val versionId: String?, val isAudio: Boolean = false, val maxHeight: Int? = null)

    private var asked: Asked? = null

    /** [itemId] is about to play, once the checks agree; Play was pressed at [pressedMs]. [startMs]: where from, when that's been said (null: its resume point). */
    fun begin(itemId: String, pressedMs: Long = clock(), startMs: Long? = null) {
        val now = Asked(itemId, server.currentAccountKey, pressedMs, clock())
        val scope = scope()
        val title = scope.async { runCatching { server.itemToPlay(itemId) }.getOrNull() }
        now.title = title
        val tracks = scope.async {
            title.await()?.let { (item, source) -> source?.let { runCatching { decide(item, it) }.getOrNull() } }
        }
        now.tracks = tracks
        // Kept by whoever works it out, so the player's own asking finds it known (or on its way).
        val limit = scope.async { runCatching { quality() }.getOrNull() }
        now.how = scope.async {
            // A channel is left to the player: asking how to play one starts it on the server.
            val (item, source) = title.await()?.takeIf { it.first.kind != ItemKind.TV_CHANNEL } ?: return@async null
            if (source == null) return@async null
            val chosen = tracks.await()
            val ask = HowAsked(itemId, startMs ?: item.user.positionMs, chosen?.audioIndex, chosen?.subtitleIndex, limit.await()?.askBps, VersionChoices[itemId], item.mediaKind == MediaKind.AUDIO, limit.await()?.askHeight)
            runCatching {
                ask to server.resolvePlayback(
                    itemId = itemId, isAudio = ask.isAudio, startMs = ask.startMs, forceTranscode = false,
                    audioIndex = ask.audioIndex, subtitleIndex = ask.subtitleIndex, mediaSourceId = ask.versionId, maxBitrate = ask.maxBitrate, maxHeight = ask.maxHeight,
                )
            }.getOrNull()
        }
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

    /** How [ask] plays, worked out ahead for exactly that, or null: ask. A file played as it is is the same from anywhere in it. */
    suspend fun how(ask: HowAsked): PlaybackPlan? {
        val ahead = askedFor(ask.itemId)
        val how = ahead?.how
        ahead?.how = null
        val (asked, plan) = how?.await() ?: return null
        return plan.takeIf { asked == ask || (it.method == PlayMethod.DIRECT_PLAY && asked.copy(startMs = ask.startMs) == ask) }
    }

    /** The play of [itemId] waited [ms] for [what] (a check, the look for something to catch up on), for the playback log. */
    fun waited(itemId: String, what: String, ms: Long) { askedFor(itemId)?.steps?.add(what to ms) }

    /**
     * How long ago Play was pressed for [itemId] and what it waited for since, for the playback log; null
     * when it wasn't (a queue, another device). The checks run side by side, so their times overlap.
     */
    fun sincePressed(itemId: String): String? = askedFor(itemId)?.let { a ->
        "Play was pressed ${clock() - a.pressedMs} ms before this: " + // English on purpose: the playback log
            (listOf("page and title" to a.atMs - a.pressedMs) + a.steps).joinToString(", ") { (what, ms) -> "$what $ms" }
    }

    private companion object {
        /** Longer than this (a question left open): the resume point or the file may have changed since. */
        const val KEPT_MS = 30_000L
    }
}
