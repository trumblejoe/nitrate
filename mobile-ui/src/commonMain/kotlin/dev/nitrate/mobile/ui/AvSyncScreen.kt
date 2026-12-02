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
 * Settings → Tools → Audio sync check (Android phones and iPhones; core [AvSync]): a Nitrate TV of the user's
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
    /** Results to show at once (screenshot tests), and the ways out that TV sends untouched that no clip times. */
    shown: List<AvSync.Result>? = null,
    shownUntimed: List<String> = emptyList(),
    shownDevice: String? = null,
) {
    val container = actions.container
    val server = actions.server
    val scope = rememberCoroutineScope()
    // The user's Nitrate TVs (the ones the phone can choose on), and the sync clips the Companion carries.
    // Read again with Look again (the TV may have been opened after this screen).
    var looked by remember { mutableStateOf(0) }
    var lookError by remember { mutableStateOf<String?>(null) }
    val tvs by produceState<List<ServerSession>?>(null, looked) {
        value = null
        lookError = null
        value = runCatching { AvSync.tvCandidates(server.controllableSessions(), server.deviceId, server.userId) }
            .onFailure { lookError = it.message ?: "Couldn't ask the server" }
            .getOrDefault(emptyList())
    }
    val clips by produceState<Map<String, String>?>(null) {
        value = runCatching { server.checkClips().filter { it.kind.equals("Sync", ignoreCase = true) }.associate { it.format to it.id } }.getOrDefault(emptyMap())
    }
    // Which lossless and Atmos formats the library holds (by the Companion's sound files; null: not known).
    val library by produceState<List<dev.nitrate.core.playback.SoundFile>?>(null) {
        value = runCatching { server.soundFiles(listOf("dts", "eac3")) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
    var untimedTv by remember { mutableStateOf(shownUntimed) }
    // The TV's sound output measured (and in words), from its first answer.
    var device by remember { mutableStateOf(shownDevice?.let { "test" to it }) }
    var tv by remember { mutableStateOf<ServerSession?>(null) }
    val chosen = tv ?: tvs?.firstOrNull()
    var step by remember { mutableStateOf<AvSync.Step?>(null) }
    var levels by remember { mutableStateOf(0f to 0f) }
    var results by remember { mutableStateOf(shown) }
    var saved by remember { mutableStateOf<String?>(null) }
    var decodeNote by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val running = job?.isActive == true && results == null

    fun start(target: ServerSession) {
        val byFormat = clips.orEmpty()
        // Formats no clip can be made for: a title from the library, listened for.
        val picks = AvSync.libraryFormats(library).mapNotNull { f -> AvSync.libraryPick(f, library)?.let { f to it } }.toMap()
        results = null
        saved = null
        decodeNote = null
        device = null
        job = scope.launch {
            val run = "sync-" + dev.nitrate.android.nowMs()
            // The TV's answers for this run, kept from the start so none is missed.
            val news = Channel<RemoteSync>(Channel.UNLIMITED)
            val listening = launch { container.remote.syncNews.collect { if (it.run == run) news.send(it) } }
            try {
                results = AvSync.run(
                    formats = byFormat.keys.toList() + picks.keys,
                    play = { f ->
                        val pick = picks[f]
                        container.remote.sendSync(
                            target.id,
                            if (pick != null) RemoteSync(RemoteSync.Kind.PLAY, run, itemId = pick.first.itemId, startMs = pick.second, durationMs = AvSync.LIBRARY_MS)
                            else RemoteSync(RemoteSync.Kind.PLAY, run, clipId = byFormat.getValue(f), fps = AvSync.fpsOf(f)),
                        )
                    },
                    playing = { f, timeout ->
                        withTimeoutOrNull(timeout) {
                            var out: AvSync.Playing? = null
                            while (out == null) {
                                val m = news.receive()
                                val mine = picks[f]?.let { m.itemId == it.first.itemId } ?: (m.clipId == byFormat[f])
                                if (m.kind == RemoteSync.Kind.PLAYING && mine) {
                                    untimedTv = m.untimed
                                    val d = m.device
                                    if (device == null && d != null) device = d to (m.deviceLabel ?: d)
                                    out = AvSync.Playing(m.output ?: AvSync.pcm(2), m.rate, m.device, m.deviceLabel, m.screenHdr?.toSet())
                                }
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

    // Ways out the phone heard nothing (or noise) from, decoded on the TV from now on, when the user says.
    fun decodeOnTv(target: ServerSession, codecs: List<String>) {
        decodeNote = "Saving…"
        scope.launch {
            val run = "decode-" + dev.nitrate.android.nowMs()
            val answer = async { withTimeoutOrNull(10_000) { container.remote.syncNews.first { it.run == run && it.kind == RemoteSync.Kind.SAVED } } }
            runCatching { container.remote.sendSync(target.id, RemoteSync(RemoteSync.Kind.SAVE, run, decode = codecs)) }
            decodeNote = if (answer.await() != null) "✓ Decoded on ${RemoteDevices.name(target)}" else "${RemoteDevices.name(target)} didn't answer: is Nitrate open on it?"
        }
    }

    fun save(target: ServerSession, measured: List<AvSync.Result>) {
        val corrections = AvSync.corrections(measured)
        saved = "Saving…"
        scope.launch {
            // An iPhone takes its calibration off first (learned from a TV, else the built-in table for its model).
            val own = dev.nitrate.core.playback.MeterCalibration.takeIf { it.isIphone(meter.identity) }?.let {
                container.playbackSettings.current().ownMeterCorrection ?: it.KNOWN[meter.identity]
            }
            val sound = own?.let { dev.nitrate.core.playback.MeterCalibration.corrected(corrections.sound, it) } ?: corrections.sound
            val run = "save-" + dev.nitrate.android.nowMs()
            // Listening before asking, so the TV's answer isn't missed.
            val answer = async { withTimeoutOrNull(10_000) { container.remote.syncNews.first { it.run == run && it.kind == RemoteSync.Kind.SAVED } } }
            runCatching {
                container.remote.sendSync(target.id, RemoteSync(
                    RemoteSync.Kind.SAVE, run, delays = sound, pictures = corrections.picture, device = device?.first, deviceLabel = device?.second,
                    meter = meter.identity.ifBlank { null }, corrected = own != null,
                ))
            }
            val reply = answer.await()
            // The TV worked out (or knew) this iPhone's offset against an Android phone: kept here for every TV.
            reply?.calibration?.let { c -> container.playbackSettings.update { it.copy(ownMeterCorrection = c) } }
            saved = when {
                reply == null -> "${RemoteDevices.name(target)} didn't answer: is Nitrate open on it?"
                reply.calibration != null && own == null -> "Calibrated against an Android phone's check · ${dev.nitrate.core.playback.AudioSync.label(reply.calibration ?: 0)} off, corrected from now on"
                else -> "Saved on ${RemoteDevices.name(target)}"
            }
        }
    }

    val askFirst = rememberCameraAndMicPermission { chosen?.let { start(it) } }
    // The phone locking mid-run stops the camera: the screen stays on while it runs.
    dev.nitrate.mobile.platform.KeepScreenOn(running)
    // The TV flashes white and beeps for minutes: said before every start, and asked.
    var warning by remember { mutableStateOf(false) }
    if (warning) NitrateDialog(
        onDismissRequest = { warning = false },
        title = { Text("Flashing light and loud beeps") },
        text = { Text("The TV flashes bright white and beeps about every 2 seconds for several minutes. If anyone watching has photosensitive epilepsy, or is sensitive to flashing light or loud sound, don't run it with them in the room.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { warning = false; askFirst { chosen?.let { start(it) } } }) { Text("Start") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { warning = false }) { Text("Cancel") } },
    )

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Audio sync check", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        val list = tvs
        when {
            list == null || clips == null -> Text("Looking for your TVs…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            clips!!.isEmpty() -> Text("Needs the Nitrate Companion on your server", color = MaterialTheme.colorScheme.onSurfaceVariant)
            list.isEmpty() -> {
                Text(lookError ?: "Open Nitrate on your TV, signed in as you", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { looked++ }) { Text("Look again") }
            }
            else -> {
                if (list.size > 1 && !running) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    list.forEach { s -> FilterChip(chosen?.id == s.id, { tv = s }, label = { Text(RemoteDevices.name(s)) }) }
                }
                if (!running) androidx.compose.material3.TextButton(onClick = { looked++ }) { Text("Look again") }
                Text("Point the camera at ${chosen?.let { RemoteDevices.name(it) } ?: "the TV"} from where you sit", style = MaterialTheme.typography.titleMedium)
                val s = step
                if (running) {
                    Text(
                        if (s == null) "Starting…" else formatLabel(s.format) + " · ${s.index + 1} of ${s.count}",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Level("Light", levels.first / 255f)
                    Level("Beep", levels.second)
                    OutlinedButton(onClick = { job?.cancel() }) { Text("Stop") }
                } else {
                    Text("⚠ Flashing light and loud beeps", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                    Button(onClick = { warning = true }) {
                        Text(if (results.isNullOrEmpty()) "Start (about ${clips!!.size * 40 / 60 + 1} min)" else "Check again")
                    }
                }
                results?.takeIf { it.isNotEmpty() }?.let { done ->
                    val c = AvSync.corrections(done)
                    // What these numbers are for: the sound output measured (they're kept for it alone).
                    device?.let { Text("On ${it.second}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
                    if (c.sound.isNotEmpty()) {
                        Text("Sound", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        c.sound.entries.sortedBy { AvSync.FORMATS.indexOf(it.key) }.forEach { (k, v) -> Line(AvSync.outputLabel(k), v) }
                    }
                    if (c.picture.isNotEmpty()) {
                        Text("Picture", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        c.picture.entries.sortedBy { it.key }.forEach { (k, v) -> Line(AvSync.pictureLabel(k), v) }
                    }
                    done.filter { it.measure == null && AvSync.isTimed(it.format) }.forEach { r -> Line(formatLabel(r.format), null, r.why ?: "No answer") }
                    // What was only listened for: each speaker in turn, and the formats no clip times.
                    val heard = done.filter { !AvSync.isTimed(it.format) }
                    if (heard.isNotEmpty()) {
                        Text("Heard", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        heard.forEach { r -> Line(formatLabel(r.format), null, r.why ?: "No answer") }
                    }
                    // Sent untouched and heard nothing (or noise): the receiver can't play it as it is.
                    val unheard = AvSync.unheard(done)
                    if (unheard.isNotEmpty() && chosen != null) {
                        val note = decodeNote
                        if (note == null) Button(onClick = { decodeOnTv(chosen, unheard) }) {
                            Text("Decode ${unheard.joinToString(", ") { dev.nitrate.core.playback.codecLabel(it) }} on ${RemoteDevices.name(chosen)}")
                        } else Text(note, style = MaterialTheme.typography.titleMedium)
                    }
                    // The first sound clip timed again at the end: the run is trusted only if they agree.
                    val check = AvSync.consistency(done)
                    val gap = check.gapMs
                    Text(
                        when {
                            check.reliable -> "✓ Checked: the first clip timed again within $gap ms"
                            gap != null -> "✗ Not reliable: the first clip timed again ${gap} ms apart. Hold the phone still and check again"
                            else -> "✗ Not checked: the first clip couldn't be timed again. Check again"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = if (check.reliable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    // Ways out no clip can be made for: none is corrected, said once at the end.
                    val untimed = AvSync.untimedInLibrary(untimedTv, library)
                    if (untimed.isNotEmpty()) Text(
                        "Not timed: " + untimed.joinToString(", ") { AvSync.outputLabel(it).removeSuffix(" untouched") } + ". No test clip can be made for these, so they get no correction.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    if (c.sound.isNotEmpty() && chosen != null && check.reliable) {
                        val note = saved
                        if (note == null) Button(onClick = { save(chosen, done) }) { Text("Save on ${RemoteDevices.name(chosen)}") }
                        else Text(note, style = MaterialTheme.typography.titleMedium)
                    }
                    // An iPhone not yet calibrated: the way to make its timing exact.
                    val ownCorrection by produceState<Int?>(null) { value = container.playbackSettings.current().ownMeterCorrection }
                    if (dev.nitrate.core.playback.MeterCalibration.isIphone(meter.identity) && ownCorrection == null && dev.nitrate.core.playback.MeterCalibration.KNOWN[meter.identity] == null) {
                        Text(
                            "Not calibrated · run the check with an Android phone on this TV, then with this iPhone within two hours",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** A clip's format in words: its picture, or its way out (the end's repeat as "… again"). */
private fun formatLabel(format: String): String = when {
    AvSync.isRepeat(format) -> formatLabel(format.removePrefix(AvSync.REPEAT_PREFIX)) + " again"
    AvSync.isWalk(format) -> "Speakers · " + if (format == "walk8") "7.1" else "5.1"
    AvSync.isLibrary(format) -> AvSync.outputLabel(format.removePrefix(AvSync.LIBRARY_PREFIX)).removeSuffix(" untouched") + " · from your library"
    AvSync.isPicture(format) -> AvSync.pictureLabel(format.removePrefix("picture:"))
    format == "pcm" -> AvSync.outputLabel(AvSync.pcm(2))
    else -> AvSync.outputLabel(format)
}

/** One result: what it is, and its correction ("In sync", "−80 ms") or why there's none. */
@Composable
private fun Line(what: String, correction: Int?, why: String? = null) {
    Column {
        Text(what, style = MaterialTheme.typography.titleSmall)
        Text(
            when {
                correction == null -> why ?: "No answer"
                correction == 0 -> "In sync"
                else -> "${AvSync.signed(correction)} (sound ${if (correction < 0) "earlier" else "later"})"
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
