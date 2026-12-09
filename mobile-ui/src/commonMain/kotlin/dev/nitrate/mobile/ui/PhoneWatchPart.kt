package dev.nitrate.mobile.ui

import dev.nitrate.android.words.string
import dev.nitrate.core.words.Words
import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.nitrate.android.AppContainer
import dev.nitrate.core.admin.ServerSession
import dev.nitrate.core.playback.Answer
import dev.nitrate.core.playback.CheckClip
import dev.nitrate.core.playback.PhoneSeen
import dev.nitrate.core.playback.PhoneWatch
import dev.nitrate.core.playback.WatchKind
import dev.nitrate.core.remote.RemoteSync
import dev.nitrate.core.setup.PhoneCheck
import dev.nitrate.mobile.platform.CheckWatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.check_watcher_live_settling
import dev.nitrate.mobile.ui.res.check_watcher_live_held
import dev.nitrate.mobile.ui.res.check_watcher_live_held_rate
import dev.nitrate.mobile.ui.res.check_watcher_live_hearing
import dev.nitrate.mobile.ui.res.check_watcher_live_quiet
import dev.nitrate.mobile.ui.res.phone_watch_part_done
import dev.nitrate.mobile.ui.res.phone_watch_part_quiet
import dev.nitrate.mobile.ui.res.phone_watch_part_stopped
import dev.nitrate.mobile.ui.res.phone_watch_part_waiting
import dev.nitrate.mobile.ui.res.phone_watch_part_watching
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** One clip the phone watched: the clip as the TV named it, and what the phone saw. */
data class WatchedClip(val clip: CheckClip, val seen: PhoneSeen)

/** The clip the phone is watching now, and what it measures. */
data class LookingAt(val clip: CheckClip, val kind: WatchKind)

/** The capture runs this much past the clip's length (the TV's message takes a moment to arrive). */
private const val EXTRA_MS = 300L

/** After this long with nothing to watch, the page asks whether Nitrate is open on the TV. */
private const val QUIET_MS = 45_000L

/**
 * Check with your phone, part 1 (core [PhoneWatch]): the TV & receiver check, watched by the phone.
 * The phone tells a Nitrate TV of the user's that it's watching (WATCH, again every
 * [PhoneWatch.REPEAT_MS]; New ones only with [run]'s `onlyNew`), and the TV runs its TV & receiver
 * check; for each clip the phone can answer the TV says LOOK, the page says where to hold the phone
 * (at the TV, or near the speakers), the phone's watcher measures for the clip's length,
 * [PhoneWatch.see] makes it numbers, SEEN sends them, and the page lists what the phone found
 * ([PhoneWatch.say], marked ✓ yes, ⚠ no, ? not sure). Stopping (or leaving) sends UNWATCH; the TV's
 * UNWATCH ends it with its reason. Nothing seen or heard leaves the phone.
 */
class WatchPart(
    private val container: AppContainer,
    /** Screenshot tests: what was seen, a clip being watched with the watcher's words, how it ended. */
    shown: List<WatchedClip> = emptyList(),
    shownNow: LookingAt? = null,
    shownLive: dev.nitrate.mobile.platform.WatchReading? = null,
    shownEnded: String? = null,
) {
    var results by mutableStateOf(shown)
        private set
    var now by mutableStateOf(shownNow)
        private set
    var live by mutableStateOf(shownLive)
        private set
    var quiet by mutableStateOf(false)
        private set

    /** How it ended, in words ("Done", the TV's reason, "Stopped"); null before it has run, and while it runs. */
    var ended by mutableStateOf(shownEnded)
        private set

    /** It ended because the TV finished it (or had nothing new for the phone): the sitting goes on to audio sync. */
    var finished by mutableStateOf(false)
        private set

    /** One clip: watched for its length, measured, sent, listed. */
    private suspend fun look(w: CheckWatcher, target: ServerSession, run: String, clip: CheckClip, kind: WatchKind, durationMs: Long) {
        now = LookingAt(clip, kind)
        live = null
        val got = w.watch(kind, durationMs + EXTRA_MS) { live = it }
        val seen = got.error?.let { PhoneSeen(clip.id, kind, note = Words.plain(it)) }
            ?: withContext(Dispatchers.Default) { PhoneWatch.see(clip.id, kind, got.frames, got.tones, got.cameraFps) }
        runCatching { container.remote.sendSync(target.id, RemoteSync.seen(run, seen)) }
        results = results + WatchedClip(clip, seen)
        if (now?.clip?.id == clip.id) {
            now = null
            live = null
        }
    }

    /** Watches the TV & receiver check on [target] until the TV ends it, or this is cancelled (Stop, leaving). */
    suspend fun run(w: CheckWatcher, target: ServerSession, onlyNew: Boolean) = coroutineScope {
        results = emptyList()
        ended = null
        finished = false
        now = null
        live = null
        quiet = false
        val run = "watch-" + dev.nitrate.android.nowMs()
        var byTv = false
        var capture: Job? = null
        // Still watching: said again and again, or the TV forgets the phone.
        val repeating = launch {
            while (true) {
                runCatching { container.remote.sendSync(target.id, RemoteSync(RemoteSync.Kind.WATCH, run, deviceLabel = Words.plain(container.platform.identity.deviceName), onlyNew = onlyNew)) }
                delay(PhoneWatch.REPEAT_MS)
            }
        }
        val waiting = launch {
            delay(QUIET_MS)
            if (results.isEmpty() && now == null) quiet = true
        }
        try {
            // LOOK starts a clip (one at a time: a new one ends the last); the TV's UNWATCH ends it all.
            container.remote.syncNews.filter { it.run == run }.first { m ->
                when (m.kind) {
                    RemoteSync.Kind.LOOK -> {
                        val clip = m.checkClip()
                        val kind = m.watch
                        if (clip != null && kind != null) {
                            waiting.cancel()
                            quiet = false
                            // The camera let go of before the next clip takes it.
                            capture?.cancelAndJoin()
                            capture = launch { look(w, target, run, clip, kind, m.durationMs ?: PhoneWatch.PEAKS_CLIP_MS) }
                        }
                        false
                    }
                    RemoteSync.Kind.UNWATCH -> {
                        byTv = true
                        ended = m.error?.let { PhoneWatch.reason(it).string() } ?: getString(Res.string.phone_watch_part_done)
                        finished = PhoneCheck.goesOn(m.error)
                        true
                    }
                    else -> false
                }
            }
        } finally {
            capture?.cancel()
            repeating.cancel()
            waiting.cancel()
            now = null
            live = null
            if (!byTv) {
                ended = withContext(NonCancellable) { getString(Res.string.phone_watch_part_stopped) }
                withContext(NonCancellable) {
                    runCatching { container.remote.sendSync(target.id, RemoteSync(RemoteSync.Kind.UNWATCH, run, error = PhoneWatch.STOPPED_ON_PHONE)) }
                }
            }
        }
    }
}

/** Part 1 while it runs: the clip on the TV now and where to hold the phone, else what it's waiting for. */
@Composable
fun WatchRunning(part: WatchPart, tvName: String) {
    val n = part.now
    if (n == null) {
        Text(stringResource(Res.string.phone_watch_part_watching, tvName), style = MaterialTheme.typography.titleMedium)
        Text(
            if (part.quiet) stringResource(Res.string.phone_watch_part_quiet, tvName) else stringResource(Res.string.phone_watch_part_waiting),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Text(n.clip.titleWords.text(), style = MaterialTheme.typography.titleLarge)
        Text(n.kind.pointAt.text(), style = MaterialTheme.typography.titleMedium)
        part.live?.let { Text(watchReadingText(it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Part 1's results: how it ended, and each clip the phone answered. */
@Composable
fun WatchResults(part: WatchPart) {
    part.ended?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
    part.results.forEach { SeenLine(it) }
}

/** What the phone found for one clip: ✓ yes, ⚠ no, ? not sure (then the TV asks), in the phone's words. */
@Composable
private fun SeenLine(w: WatchedClip) {
    val a = PhoneWatch.answer(w.clip, w.seen)?.answer
    val mark = when (a) {
        Answer.YES -> "✓"
        Answer.NO -> "⚠"
        else -> "?"
    }
    Column {
        Text(w.clip.titleWords.text(), style = MaterialTheme.typography.titleSmall)
        Text(
            "$mark ${PhoneWatch.say(w.clip, w.seen).text()}",
            style = MaterialTheme.typography.bodyMedium,
            color = if (a == Answer.NO) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The watcher's reading in words. */
@Composable
private fun watchReadingText(r: dev.nitrate.mobile.platform.WatchReading): String = when (r) {
    dev.nitrate.mobile.platform.WatchReading.Settling -> stringResource(Res.string.check_watcher_live_settling)
    is dev.nitrate.mobile.platform.WatchReading.Held -> r.fps?.let { stringResource(Res.string.check_watcher_live_held_rate, it) } ?: stringResource(Res.string.check_watcher_live_held)
    dev.nitrate.mobile.platform.WatchReading.Hearing -> stringResource(Res.string.check_watcher_live_hearing)
    dev.nitrate.mobile.platform.WatchReading.Quiet -> stringResource(Res.string.check_watcher_live_quiet)
}
