package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.admin.ServerSession
import dev.nitrate.core.playback.AvSync
import dev.nitrate.core.remote.RemoteDevices
import dev.nitrate.core.remote.RemoteSync
import dev.nitrate.mobile.platform.SyncMeter
import dev.nitrate.mobile.platform.rememberCameraAndMicPermission
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Settings → Tools → Audio sync check (Android phones; core [AvSync]): a Nitrate TV of the user's
 * plays the Companion's sync clips (white flashes and beeps exactly together) in each sound format;
 * the phone, pointed at the screen, times every flash with its camera and every beep with its
 * microphone on one clock, so the gap is the TV's and receiver's own. Each way the TV's sound goes out
 * (decoded there, or each format untouched) is timed once, and Save puts the corrections on that TV
 * (Picture & sound there shows and clears them). Nothing seen or heard is kept or sent.
 */
@Composable
fun AvSyncScreen(
    actions: AppActions,
    meter: SyncMeter,
    /** Results to show at once (screenshot tests). */
    shown: List<AvSync.Result>? = null,
) {
    val container = actions.container
    val server = actions.server
    val scope = rememberCoroutineScope()
    // The user's Nitrate TVs (the ones the phone can choose on), and the sync clips the Companion carries.
    val tvs by produceState<List<ServerSession>?>(null) {
        value = runCatching { RemoteDevices.controllable(server.controllableSessions(), server.deviceId, server.userId).filter { it.choosable } }.getOrDefault(emptyList())
    }
    val clips by produceState<Map<String, String>?>(null) {
        value = runCatching { server.checkClips().filter { it.kind.equals("Sync", ignoreCase = true) }.associate { it.format to it.id } }.getOrDefault(emptyMap())
    }
    var tv by remember { mutableStateOf<ServerSession?>(null) }
    val chosen = tv ?: tvs?.firstOrNull()
    var step by remember { mutableStateOf<AvSync.Step?>(null) }
    var levels by remember { mutableStateOf(0f to 0f) }
    var results by remember { mutableStateOf(shown) }
    var saved by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val running = job?.isActive == true && results == null

    fun start(target: ServerSession) {
        val byFormat = clips.orEmpty()
        results = null
        saved = null
        job = scope.launch {
            val run = "sync-" + dev.nitrate.android.nowMs()
            // The TV's answers for this run, kept from the start so none is missed.
            val news = Channel<RemoteSync>(Channel.UNLIMITED)
            val listening = launch { container.remote.syncNews.collect { if (it.run == run) news.send(it) } }
            try {
                results = AvSync.run(
                    formats = byFormat.keys.toList(),
                    play = { f -> container.remote.sendSync(target.id, RemoteSync(RemoteSync.Kind.PLAY, run, clipId = byFormat.getValue(f))) },
                    playing = { f, timeout ->
                        withTimeoutOrNull(timeout) {
                            var out: String? = null
                            while (out == null) {
                                val m = news.receive()
                                if (m.kind == RemoteSync.Kind.PLAYING && m.clipId == byFormat[f]) out = m.output ?: "pcm"
                            }
                            out
                        }
                    },
                    stop = { runCatching { container.remote.sendSync(target.id, RemoteSync(RemoteSync.Kind.STOP, run)) } },
                    record = { ms ->
                        val r = meter.record(ms) { light, sound -> levels = light to sound }
                        if (r.error != null) null else r.light to r.tone
                    },
                    step = { step = it },
                )
            } finally {
                listening.cancel()
                step = null
                if (results == null) results = emptyList()
            }
        }
    }

    fun save(target: ServerSession, measured: List<AvSync.Result>) {
        val corrections = measured.mapNotNull { r -> r.output?.let { o -> r.correction?.let { o to it } } }.toMap()
        saved = "Saving…"
        scope.launch {
            val run = "save-" + dev.nitrate.android.nowMs()
            // Listening before asking, so the TV's answer isn't missed.
            val answer = async { withTimeoutOrNull(10_000) { container.remote.syncNews.first { it.run == run && it.kind == RemoteSync.Kind.SAVED } } }
            runCatching { container.remote.sendSync(target.id, RemoteSync(RemoteSync.Kind.SAVE, run, delays = corrections)) }
            saved = if (answer.await() != null) "Saved on ${RemoteDevices.name(target)}" else "${RemoteDevices.name(target)} didn't answer: is Nitrate open on it?"
        }
    }

    val askFirst = rememberCameraAndMicPermission { chosen?.let { start(it) } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Audio sync check", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        val list = tvs
        when {
            list == null || clips == null -> Text("Looking for your TVs…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            clips!!.isEmpty() -> Text("Needs the Nitrate Companion on your server", color = MaterialTheme.colorScheme.onSurfaceVariant)
            list.isEmpty() -> Text("Open Nitrate on your TV", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                if (list.size > 1 && !running) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    list.forEach { s -> FilterChip(chosen?.id == s.id, { tv = s }, label = { Text(RemoteDevices.name(s)) }) }
                }
                Text("Point the camera at ${chosen?.let { RemoteDevices.name(it) } ?: "the TV"} from where you sit", style = MaterialTheme.typography.titleMedium)
                val s = step
                if (running) {
                    Text(
                        if (s == null) "Starting…" else (s.output?.let { AvSync.outputLabel(it) } ?: dev.nitrate.core.playback.codecLabel(s.format)) + " · ${s.index + 1} of ${s.count}",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Level("Light", levels.first / 255f)
                    Level("Beep", levels.second)
                    OutlinedButton(onClick = { job?.cancel() }) { Text("Stop") }
                } else {
                    Button(onClick = { askFirst { chosen?.let { start(it) } } }) {
                        Text(if (results.isNullOrEmpty()) "Start (about ${clips!!.size * 40 / 60 + 1} min)" else "Check again")
                    }
                }
                results?.takeIf { it.isNotEmpty() }?.let { done ->
                    Text("Results", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    done.forEach { r -> ResultRow(r) }
                    if (done.any { it.correction != null } && chosen != null) {
                        val note = saved
                        if (note == null) Button(onClick = { save(chosen, done) }) { Text("Save on ${RemoteDevices.name(chosen)}") }
                        else Text(note, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

/** One way out: what it measured and the correction, or why there's none. */
@Composable
private fun ResultRow(r: AvSync.Result) {
    val what = r.output?.let { AvSync.outputLabel(it) } ?: dev.nitrate.core.playback.codecLabel(r.format)
    val m = r.measure
    Column {
        Text(what, style = MaterialTheme.typography.titleSmall)
        Text(
            when {
                m == null -> r.why ?: "No answer"
                r.correction == 0 -> "In sync"
                else -> "Sound ${kotlin.math.abs(m.soundLateMs)} ms ${if (m.soundLateMs > 0) "late" else "early"} → ${AvSync.signed(r.correction ?: 0)}"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A live level bar (light seen, beep heard), so the flashes and beeps can be seen arriving. */
@Composable
private fun Level(label: String, share: Float) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, modifier = Modifier.width(56.dp), style = MaterialTheme.typography.labelLarge)
        Box(
            Modifier.width(220.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                .semantics { contentDescription = "$label ${(share * 100).toInt()}%" },
        ) {
            Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        }
    }
}
