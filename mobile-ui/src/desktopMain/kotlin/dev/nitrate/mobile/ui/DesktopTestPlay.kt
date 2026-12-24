package dev.nitrate.mobile.ui

import dev.nitrate.android.nowMs
import dev.nitrate.core.playback.DeviceCapabilities
import dev.nitrate.core.playback.TestPlay
import dev.nitrate.core.playback.TestPlayResult
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.coroutines.delay

/**
 * A test play for the playback overview, in mpv, as Android's (`PlaybackSession.runTestPlay`):
 * [itemId] from a few minutes in, never reported, [TestPlay.SEEK_AT_MS] played, a jump ahead to
 * check seeking (and that surround still goes out untouched after), then the trail of what
 * happened. [onLeft] gets the time still to go.
 */
suspend fun DesktopPlayerSession.runTestPlay(itemId: String, caps: DeviceCapabilities, now: () -> Long = ::nowMs, onLeft: (Long) -> Unit): TestPlayResult {
    val runtime = runCatching { container.server.getItem(itemId).runtimeMs }.getOrNull()
    val from = TestPlay.startAt(runtime)
    val jump = from + TestPlay.SEEK_TO_MS
    val seeks = TestPlay.seeks(runtime)
    // A title shorter than the test plays to its end.
    val to = (from + if (seeks) TestPlay.END_MS else TestPlay.PLAY_MS).let { t -> runtime?.takeIf { it > 0 }?.let { minOf(t, it) } ?: t }
    val began = now()
    load(itemId, fromStart = false, startMs = from)
    var failed: Words? = null
    var startMs: Long? = null
    var seekStarted: Long? = null
    var seekResumeMs: Long? = null
    var seekFailed = false
    var untouchedBefore = false
    var untouchedAfter: Boolean? = null
    var stalls = 0
    var stalledMs = 0L
    var stalledSince: Long? = null
    var networkBps = 0L
    fun playedSoFar(at: Long) = (if (seekStarted == null) at - from else TestPlay.SEEK_AT_MS + (at - jump).coerceAtLeast(0)).coerceIn(0, TestPlay.PLAY_MS)
    while (true) {
        delay(LOOK_EVERY_MS)
        val state = player.state.value
        val at = currentMs()
        val time = now()
        if (plan.value != null) onLeft(TestPlay.PLAY_MS - playedSoFar(at))
        failed = error.value?.let(Words::plain)
        if (failed != null) break
        val running = plan.value != null && state.loaded && state.error == null && !state.paused && !state.buffering
        if (startMs == null && running && at > from + 50) startMs = time - began
        if (startMs != null && !state.ended) {
            networkBps = maxOf(networkBps, player.decoding().networkBps ?: 0)
            // Waiting for data, besides the wait a jump always makes.
            val jumping = seekStarted != null && seekResumeMs == null
            if (state.buffering && !jumping) {
                if (stalledSince == null) { stalledSince = time; stalls++ }
            } else stalledSince?.let { stalledMs += time - it; stalledSince = null }
        }
        if (seeks && startMs != null && seekStarted == null && at >= from + TestPlay.SEEK_AT_MS) {
            untouchedBefore = player.decoding().untouched
            seekStarted = time
            seekTo(jump)
            // A file mpv finds no index in: jumping needs the server to repackage it.
            if (skipOffer.value) { dismissSkipOffer(); seekFailed = true }
        } else if (seekStarted != null && seekResumeMs == null && !seekFailed) {
            if (running && at > jump + 300) seekResumeMs = time - seekStarted
            else if (time - seekStarted > SEEK_LIMIT_MS) seekFailed = true
        }
        if (untouchedBefore && untouchedAfter == null && seekResumeMs != null && at > jump + 2_500) untouchedAfter = player.decoding().untouched
        if (seekFailed || startMs != null && (at >= to - 600 || state.ended)) break
        if (time - began > TestPlay.END_MS + 120_000) { failed = words("testplay_did_not_start"); break }
    }
    stalledSince?.let { stalledMs += now() - it }
    val dropped = player.decoding().droppedFrames ?: 0
    val streaming = plan.value?.url?.startsWith("http") == true
    val trail = runCatching {
        trail(
            caps,
            dev.nitrate.core.playback.Smoothness(
                startMs = startMs, stalls = stalls, stalledMs = stalledMs, droppedFrames = dropped,
                networkBps = networkBps.takeIf { it > 0 && streaming },
                streamBps = plan.value?.let(dev.nitrate.core.playback.TravelQuality::streamBps)?.toLong()?.takeIf { it > 0 && streaming },
                seekResumeMs = seekResumeMs, seekFailed = seekFailed, passthroughAfterSeek = untouchedAfter,
                // mpv keeps sound and picture together itself; nothing here watches it.
                syncWatched = false,
            ),
        )
    }.getOrNull()
    return TestPlayResult(
        itemId = itemId, name = trail?.title ?: item.value?.name ?: itemId, atMs = now(), trail = trail,
        droppedFrames = dropped, playedMs = if (startMs == null) 0 else playedSoFar(currentMs()), error = failed,
    )
}

private const val LOOK_EVERY_MS = 100L
private const val SEEK_LIMIT_MS = 20_000L
