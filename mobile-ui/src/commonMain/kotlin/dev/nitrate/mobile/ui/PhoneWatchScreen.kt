package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.admin.ServerSession
import dev.nitrate.core.playback.Answer
import dev.nitrate.core.playback.AvSync
import dev.nitrate.core.playback.CheckClip
import dev.nitrate.core.playback.PhoneSeen
import dev.nitrate.core.playback.PhoneWatch
import dev.nitrate.core.playback.WatchKind
import dev.nitrate.core.remote.RemoteDevices
import dev.nitrate.core.remote.RemoteSync
import dev.nitrate.mobile.platform.CheckWatcher
import dev.nitrate.mobile.platform.KeepScreenOn
import dev.nitrate.mobile.platform.rememberCameraAndMicPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One clip the phone watched: the clip as the TV named it, and what the phone saw. */
data class WatchedClip(val clip: CheckClip, val seen: PhoneSeen)

/** The clip the phone is watching now, and what it measures. */
data class LookingAt(val clip: CheckClip, val kind: WatchKind)

/** The capture runs this much past the clip's length (the TV's message takes a moment to arrive). */
private const val EXTRA_MS = 300L

/** After this long with nothing to watch, the page asks whether Nitrate is open on the TV. */
private const val QUIET_MS = 45_000L

/**
 * Settings → Tools → Phone watches the TV check (Android phones and iPhones; core [PhoneWatch]):
 * the phone tells a Nitrate TV of the user's that it's watching (WATCH, again every
 * [PhoneWatch.REPEAT_MS]), and the TV runs its TV & receiver check; for each clip the phone can
 * answer the TV says LOOK, the page says what to point the phone at, the phone's [watcher] measures
 * for the clip's length, [PhoneWatch.see] makes it numbers, SEEN sends them, and the page lists what
 * the phone found ([PhoneWatch.say], marked ✓ yes, ⚠ no, ? not sure). Stop or leaving sends UNWATCH;
 * the TV's UNWATCH ends it with its reason. Nothing seen or heard leaves the phone. Without a camera
 * and microphone (Windows) the page says it isn't here.
 */
@Composable
fun PhoneWatchScreen(
    actions: AppActions,
    watcher: CheckWatcher?,
    /** Screenshot tests: what was seen, and a clip being watched with the watcher's words. */
    shown: List<WatchedClip>? = null,
    shownNow: LookingAt? = null,
    shownLive: String? = null,
) {
    val container = actions.container
    val server = actions.server
    val scope = rememberCoroutineScope()
    // The user's Nitrate TVs (read again with Look again: the TV may have been opened after this page).
    var looked by remember { mutableStateOf(0) }
    var lookError by remember { mutableStateOf<String?>(null) }
    val tvs by produceState<List<ServerSession>?>(null, looked) {
        value = null
        lookError = null
        value = runCatching { AvSync.tvCandidates(server.controllableSessions(), server.deviceId, server.userId) }
            .onFailure { lookError = it.message ?: "Couldn't ask the server" }
            .getOrDefault(emptyList())
    }
    var tv by remember { mutableStateOf<ServerSession?>(null) }
    val chosen = tv ?: tvs?.firstOrNull()
    var results by remember { mutableStateOf(shown.orEmpty()) }
    var now by remember { mutableStateOf(shownNow) }
    var live by remember { mutableStateOf(shownLive) }
    var watching by remember { mutableStateOf(shownNow != null) }
    var quiet by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    /** One clip: watched for its length, measured, sent, listed. */
    suspend fun look(w: CheckWatcher, target: ServerSession, run: String, clip: CheckClip, kind: WatchKind, durationMs: Long) {
        now = LookingAt(clip, kind)
        live = null
        val got = w.watch(kind, durationMs + EXTRA_MS) { live = it }
        val seen = got.error?.let { PhoneSeen(clip.id, kind, note = it) }
            ?: withContext(Dispatchers.Default) { PhoneWatch.see(clip.id, kind, got.frames, got.tones, got.receiverText, got.cameraFps) }
        runCatching { container.remote.sendSync(target.id, RemoteSync.seen(run, seen)) }
        results = results + WatchedClip(clip, seen)
        if (now?.clip?.id == clip.id) {
            now = null
            live = null
        }
    }

    fun start(w: CheckWatcher, target: ServerSession) {
        job?.cancel()
        results = emptyList()
        ended = null
        now = null
        live = null
        quiet = false
        watching = true
        job = scope.launch {
            val run = "watch-" + dev.nitrate.android.nowMs()
            var byTv = false
            var capture: Job? = null
            // Still watching: said again and again, or the TV forgets the phone.
            val repeating = launch {
                while (true) {
                    runCatching { container.remote.sendSync(target.id, RemoteSync(RemoteSync.Kind.WATCH, run, deviceLabel = container.platform.identity.deviceName)) }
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
                            ended = m.error ?: "Done"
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
                watching = false
                if (!byTv) {
                    ended = "Stopped"
                    withContext(NonCancellable) {
                        runCatching { container.remote.sendSync(target.id, RemoteSync(RemoteSync.Kind.UNWATCH, run, error = "Stopped on the phone")) }
                    }
                }
            }
        }
    }

    val askFirst = rememberCameraAndMicPermission { if (watcher != null) chosen?.let { start(watcher, it) } }
    // The phone locking mid-clip stops the camera: the screen stays on while it watches.
    KeepScreenOn(watching)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Phone watches the TV check", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        val list = tvs
        when {
            watcher == null -> {
                Text("Not on this device: it needs a phone's camera and microphone", style = MaterialTheme.typography.titleMedium)
                Text("Open it in Nitrate on your phone · Settings › Tools", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            list == null -> Text("Looking for your TVs…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            list.isEmpty() -> {
                Text(lookError ?: "Open Nitrate on your TV, signed in as you", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { looked++ }) { Text("Look again") }
            }
            else -> {
                val name = chosen?.let { RemoteDevices.name(it) } ?: "the TV"
                if (list.size > 1 && !watching) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    list.forEach { s -> FilterChip(chosen?.id == s.id, { tv = s }, label = { Text(RemoteDevices.name(s)) }) }
                }
                if (!watching) TextButton(onClick = { looked++ }) { Text("Look again") }
                if (watching) {
                    val n = now
                    if (n == null) {
                        Text("Watching the TV & receiver check on $name", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (quiet) "Nothing for the phone yet · is Nitrate open on $name?" else "Waiting for a clip the phone can answer · answer the rest on the TV",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(n.clip.title, style = MaterialTheme.typography.titleLarge)
                        Text("Point the phone at ${n.kind.pointAt}", style = MaterialTheme.typography.titleMedium)
                        live?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    OutlinedButton(onClick = { job?.cancel() }) { Text("Stop") }
                } else {
                    Text("The TV & receiver check on $name, answered by this phone's camera and microphone", style = MaterialTheme.typography.titleMedium)
                    Text("Nothing seen or heard leaves the phone", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ended?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                    Button(onClick = { askFirst { chosen?.let { start(watcher, it) } } }) { Text((if (results.isEmpty()) "Start on " else "Again on ") + name) }
                }
                if (results.isNotEmpty()) {
                    Text("Seen", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    results.forEach { SeenLine(it) }
                }
            }
        }
    }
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
        Text(w.clip.title, style = MaterialTheme.typography.titleSmall)
        Text(
            "$mark ${PhoneWatch.say(w.clip, w.seen)}",
            style = MaterialTheme.typography.bodyMedium,
            color = if (a == Answer.NO) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
