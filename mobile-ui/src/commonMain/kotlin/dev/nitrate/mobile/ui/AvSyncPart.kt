package dev.nitrate.mobile.ui

import dev.nitrate.android.words.string
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.words
import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nitrate.android.AppContainer
import dev.nitrate.core.admin.ServerSession
import dev.nitrate.core.playback.AvSync
import dev.nitrate.core.remote.RemoteDevices
import dev.nitrate.core.remote.RemoteSync
import dev.nitrate.mobile.platform.SyncMeter
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.av_sync_part_again
import dev.nitrate.mobile.ui.res.av_sync_part_audio_earlier
import dev.nitrate.mobile.ui.res.av_sync_part_audio_later
import dev.nitrate.mobile.ui.res.av_sync_part_beep
import dev.nitrate.mobile.ui.res.av_sync_part_calibrated
import dev.nitrate.mobile.ui.res.av_sync_part_checked
import dev.nitrate.mobile.ui.res.av_sync_part_decode_on
import dev.nitrate.mobile.ui.res.av_sync_part_decoded_on
import dev.nitrate.mobile.ui.res.av_sync_part_from_library
import dev.nitrate.mobile.ui.res.av_sync_part_heard
import dev.nitrate.mobile.ui.res.av_sync_part_in_sync
import dev.nitrate.mobile.ui.res.av_sync_part_light
import dev.nitrate.mobile.ui.res.av_sync_part_no_answer
import dev.nitrate.mobile.ui.res.av_sync_part_no_response
import dev.nitrate.mobile.ui.res.av_sync_part_not_calibrated
import dev.nitrate.mobile.ui.res.av_sync_part_not_checked
import dev.nitrate.mobile.ui.res.av_sync_part_not_reliable
import dev.nitrate.mobile.ui.res.av_sync_part_not_timed
import dev.nitrate.mobile.ui.res.av_sync_part_on
import dev.nitrate.mobile.ui.res.av_sync_part_picture
import dev.nitrate.mobile.ui.res.av_sync_part_save_on
import dev.nitrate.mobile.ui.res.av_sync_part_saved_on
import dev.nitrate.mobile.ui.res.av_sync_part_saving
import dev.nitrate.mobile.ui.res.av_sync_part_sound
import dev.nitrate.mobile.ui.res.av_sync_part_speakers
import dev.nitrate.mobile.ui.res.av_sync_part_speakers_opus
import dev.nitrate.mobile.ui.res.av_sync_part_starting
import dev.nitrate.mobile.ui.res.av_sync_part_step
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * Check with your phone, part 2 (core [AvSync]): the audio sync check. A Nitrate TV of the user's
 * plays the Companion's sync clips (white flashes and beeps exactly together) in each sound format;
 * the phone, pointed at the screen, times every flash with its camera and every beep with its
 * microphone on one clock, so the gap is the TV's and receiver's own. Each way the TV's sound goes out
 * (decoded there, or each format untouched) is timed once, and Save puts the corrections on that TV
 * (Picture & Sound there shows and clears them). Stopping (or leaving) sends STOP, which closes the
 * clip on the TV. Nothing seen or heard is kept or sent.
 */
class SyncPart(
    private val container: AppContainer,
    val meter: SyncMeter,
    /** Results to show at once (screenshot tests), the ways out that TV sends untouched that no clip times, and the output measured. */
    shown: List<AvSync.Result>? = null,
    shownUntimed: List<String> = emptyList(),
    shownDevice: String? = null,
) {
    /** The ways out the TV sends untouched that no clip can time (from its answers). */
    var untimedTv by mutableStateOf(shownUntimed)
        private set

    /** The TV's sound output measured (key, and in words), from its first answer. */
    var device by mutableStateOf(shownDevice?.let { "test" to dev.nitrate.core.words.Words.plain(it) })
        private set
    var step by mutableStateOf<AvSync.Step?>(null)
        private set
    var levels by mutableStateOf(0f to 0f)
        private set

    /** What was measured: null before it has run (and while it runs). */
    var results by mutableStateOf(shown)
        private set
    var saved by mutableStateOf<String?>(null)
        private set
    var decodeNote by mutableStateOf<String?>(null)
        private set

    /** Stopped part way (Stop, leaving): nothing timed is kept. Shown empty results (screenshot tests) read as stopped. */
    var stopped by mutableStateOf(shown?.isEmpty() == true)
        private set

    /**
     * Times [target]'s sound against its picture: a clip per format the Companion carries ([clips],
     * format → clip id) and a library title's sound per format no clip can be made for ([library]).
     * Returns when every one is timed, the TV stops answering, or this is cancelled (Stop, leaving).
     */
    suspend fun run(target: ServerSession, clips: Map<String, String>, library: List<dev.nitrate.core.playback.SoundFile>?) = coroutineScope {
        // Formats no clip can be made for: a title from the library, listened for.
        val picks = AvSync.libraryFormats(library).mapNotNull { f -> AvSync.libraryPick(f, library)?.let { f to it } }.toMap()
        results = null
        saved = null
        decodeNote = null
        device = null
        step = null
        stopped = false
        val run = "sync-" + dev.nitrate.android.nowMs()
        // The TV's answers for this run, kept from the start so none is missed.
        val news = Channel<RemoteSync>(Channel.UNLIMITED)
        val listening = launch { container.remote.syncNews.collect { if (it.run == run) news.send(it) } }
        var finished = false
        try {
            results = AvSync.run(
                formats = clips.keys.toList() + picks.keys,
                play = { f ->
                    val pick = picks[f]
                    container.remote.sendSync(
                        target.id,
                        if (pick != null) RemoteSync(RemoteSync.Kind.PLAY, run, itemId = pick.first.itemId, startMs = pick.second, durationMs = AvSync.LIBRARY_MS)
                        else RemoteSync(RemoteSync.Kind.PLAY, run, clipId = clips.getValue(f), fps = AvSync.fpsOf(f)),
                    )
                },
                playing = { f, timeout ->
                    withTimeoutOrNull(timeout) {
                        var out: AvSync.Playing? = null
                        while (out == null) {
                            val m = news.receive()
                            val mine = picks[f]?.let { m.itemId == it.first.itemId } ?: (m.clipId == clips[f])
                            if (m.kind == RemoteSync.Kind.PLAYING && mine) {
                                untimedTv = m.untimed
                                val d = m.device
                                if (device == null && d != null) device = d to (m.deviceLabel ?: dev.nitrate.core.words.Words.plain(d))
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
            finished = true
        } finally {
            listening.cancel()
            step = null
            if (results == null) results = emptyList()
            // Stopped part way: the clip playing on the TV closes too.
            if (!finished) stopped = true
            if (!finished) withContext(NonCancellable) { runCatching { container.remote.sendSync(target.id, RemoteSync(RemoteSync.Kind.STOP, run)) } }
        }
    }

    /** Ways out the phone heard nothing (or noise) from, decoded on the TV from now on, when the user says. */
    fun decodeOnTv(scope: CoroutineScope, target: ServerSession, codecs: List<String>, saving: String) {
        decodeNote = saving
        scope.launch {
            val run = "decode-" + dev.nitrate.android.nowMs()
            val answer = async { withTimeoutOrNull(10_000) { container.remote.syncNews.first { it.run == run && it.kind == RemoteSync.Kind.SAVED } } }
            runCatching { container.remote.sendSync(target.id, RemoteSync(RemoteSync.Kind.SAVE, run, decode = codecs)) }
            decodeNote = if (answer.await() != null) getString(Res.string.av_sync_part_decoded_on, RemoteDevices.name(target)) else getString(Res.string.av_sync_part_no_response, RemoteDevices.name(target))
        }
    }

    /** Puts the corrections [measured] on [target] (the TV keeps them for the output measured) and says how it went. */
    fun save(scope: CoroutineScope, target: ServerSession, measured: List<AvSync.Result>, saving: String) {
        val corrections = AvSync.corrections(measured)
        saved = saving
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
                reply == null -> getString(Res.string.av_sync_part_no_response, RemoteDevices.name(target))
                reply.calibration != null && own == null -> getString(Res.string.av_sync_part_calibrated, dev.nitrate.core.playback.AudioSync.label(reply.calibration ?: 0).string())
                else -> getString(Res.string.av_sync_part_saved_on, RemoteDevices.name(target))
            }
        }
    }
}

/** Part 2 while it runs: which clip (format, how far through) and the light and beeps arriving. */
@Composable
fun SyncRunning(part: SyncPart) {
    val s = part.step
    Text(
        if (s == null) stringResource(Res.string.av_sync_part_starting) else stringResource(Res.string.av_sync_part_step, formatLabel(s.format), s.index + 1, s.count),
        style = MaterialTheme.typography.titleLarge,
    )
    Level(stringResource(Res.string.av_sync_part_light), part.levels.first / 255f)
    Level(stringResource(Res.string.av_sync_part_beep), part.levels.second)
}

/**
 * Part 2's results, for the sound output measured: sound by way out, picture, what was only listened
 * for, decoding offered for formats heard as nothing, whether the run is reliable, what no clip
 * times, and Save on the TV ([target]).
 */
@Composable
fun SyncResults(part: SyncPart, target: ServerSession?, library: List<dev.nitrate.core.playback.SoundFile>?, container: AppContainer, scope: CoroutineScope) {
    val done = part.results?.takeIf { it.isNotEmpty() } ?: return
    val c = AvSync.corrections(done)
    // What these numbers are for: the sound output measured (they're kept for it alone).
    part.device?.let { Text(stringResource(Res.string.av_sync_part_on, it.second.text()), style = MaterialTheme.typography.titleMedium) }
    if (c.sound.isNotEmpty()) {
        Text(stringResource(Res.string.av_sync_part_sound), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        c.sound.entries.sortedBy { AvSync.FORMATS.indexOf(it.key) }.forEach { (k, v) -> Line(AvSync.outputLabel(k).text(), v) }
    }
    if (c.picture.isNotEmpty()) {
        Text(stringResource(Res.string.av_sync_part_picture), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        c.picture.entries.sortedBy { it.key }.forEach { (k, v) -> Line(AvSync.pictureLabel(k).text(), v) }
    }
    done.filter { it.measure == null && AvSync.isTimed(it.format) }.forEach { r -> Line(formatLabel(r.format), null, r.why?.text() ?: stringResource(Res.string.av_sync_part_no_answer)) }
    // What was only listened for: each speaker in turn, and the formats no clip times.
    val heard = done.filter { !AvSync.isTimed(it.format) }
    if (heard.isNotEmpty()) {
        Text(stringResource(Res.string.av_sync_part_heard), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        heard.forEach { r -> Line(formatLabel(r.format), null, r.why?.text() ?: stringResource(Res.string.av_sync_part_no_answer)) }
    }
    // Sent untouched and heard nothing (or noise): the receiver can't play it as it is.
    val unheard = AvSync.unheard(done)
    if (unheard.isNotEmpty() && target != null) {
        val note = part.decodeNote
        val saving = stringResource(Res.string.av_sync_part_saving)
        if (note == null) Button(onClick = { part.decodeOnTv(scope, target, unheard, saving) }) {
            Text(stringResource(Res.string.av_sync_part_decode_on, unheard.joinToString(", ") { dev.nitrate.core.playback.codecLabel(it) }, RemoteDevices.name(target)))
        } else Text(note, style = MaterialTheme.typography.titleMedium)
    }
    // The first sound clip timed again at the end: the run is trusted only if they agree.
    val check = AvSync.consistency(done)
    val gap = check.gapMs
    Text(
        when {
            check.reliable -> stringResource(Res.string.av_sync_part_checked, gap.toString())
            gap != null -> stringResource(Res.string.av_sync_part_not_reliable, gap)
            else -> stringResource(Res.string.av_sync_part_not_checked)
        },
        style = MaterialTheme.typography.titleSmall,
        color = if (check.reliable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(top = 8.dp),
    )
    // Ways out no clip can be made for: none is corrected, said once at the end.
    val untimed = AvSync.untimedInLibrary(part.untimedTv, library)
    if (untimed.isNotEmpty()) Text(
        stringResource(Res.string.av_sync_part_not_timed, untimed.map { AvSync.formatName(it) }.joined(words("words_comma")).text()),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
    if (c.sound.isNotEmpty() && target != null && check.reliable) {
        val note = part.saved
        val saving = stringResource(Res.string.av_sync_part_saving)
        if (note == null) Button(onClick = { part.save(scope, target, done, saving) }) { Text(stringResource(Res.string.av_sync_part_save_on, RemoteDevices.name(target))) }
        else Text(note, style = MaterialTheme.typography.titleMedium)
    }
    // An iPhone not yet calibrated: the way to make its timing exact.
    val ownCorrection by produceState<Int?>(null) { value = container.playbackSettings.current().ownMeterCorrection }
    if (dev.nitrate.core.playback.MeterCalibration.isIphone(part.meter.identity) && ownCorrection == null && dev.nitrate.core.playback.MeterCalibration.KNOWN[part.meter.identity] == null) {
        Text(
            stringResource(Res.string.av_sync_part_not_calibrated),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A clip's format in words: its picture, or its way out (the end's repeat as "… again"). */
@Composable
private fun formatLabel(format: String): String = when {
    AvSync.isRepeat(format) -> stringResource(Res.string.av_sync_part_again, formatLabel(format.removePrefix(AvSync.REPEAT_PREFIX)))
    AvSync.isWalk(format) -> if (format == AvSync.OPUS_WALK) stringResource(Res.string.av_sync_part_speakers_opus, if (AvSync.walkChannels(format) == 8) "7.1" else "5.1") else stringResource(Res.string.av_sync_part_speakers, if (AvSync.walkChannels(format) == 8) "7.1" else "5.1")
    AvSync.isLibrary(format) -> stringResource(Res.string.av_sync_part_from_library, AvSync.formatName(format.removePrefix(AvSync.LIBRARY_PREFIX)).text())
    AvSync.isPicture(format) -> AvSync.pictureLabel(format.removePrefix("picture:")).text()
    format == "pcm" -> AvSync.outputLabel(AvSync.pcm(2)).text()
    else -> AvSync.outputLabel(format).text()
}

/** One result: what it is, and its correction ("In sync", "−80 ms") or why there's none. */
@Composable
private fun Line(what: String, correction: Int?, why: String? = null) {
    Column {
        Text(what, style = MaterialTheme.typography.titleSmall)
        Text(
            when {
                correction == null -> why ?: stringResource(Res.string.av_sync_part_no_answer)
                correction == 0 -> stringResource(Res.string.av_sync_part_in_sync)
                else -> if (correction < 0) stringResource(Res.string.av_sync_part_audio_earlier, AvSync.signed(correction)) else stringResource(Res.string.av_sync_part_audio_later, AvSync.signed(correction))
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
