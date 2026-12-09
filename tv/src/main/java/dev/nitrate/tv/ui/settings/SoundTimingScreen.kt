package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.playback.SoundFile
import dev.nitrate.core.playback.SoundTiming
import dev.nitrate.core.playback.SoundTimingResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * Settings → Tools → Sound Timing Check (also offered at setup, [start] then begins at once): for
 * each surround format this TV passes through and the library holds, a few minutes of a real file
 * (one the user watched, picked by the Companion; never named) played sound only to the receiver
 * while the sound's clock is watched; a format whose timing wobbles or drifts passed through and not
 * decoded is decoded here from then on (or its sound converted by the server), each with Undo
 * ([SoundTiming]). Runs unattended; the screen stays on while it does.
 */
@Composable
fun SoundTimingScreen(
    container: AppContainer,
    start: Boolean = false,
    caps: dev.nitrate.core.playback.DeviceCapabilities = container.capabilities,
    /** With [start]: just the formats not timed yet (the Checkup's Run what's due). */
    onlyNew: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val codecs = remember(caps) { SoundTiming.toCheck(caps) }
    val files by produceState<List<SoundFile>?>(null, codecs) {
        value = if (codecs.isEmpty()) emptyList() else runCatching { container.server.soundFiles(codecs) }.getOrDefault(emptyList())
    }
    val settings by container.playbackSettings.settings.collectAsState(null)
    val results = settings?.deviceCheck?.sound.orEmpty()
    var progress by remember { mutableStateOf<SoundTiming.Progress?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var finished by remember { mutableStateOf(false) }
    val running = job?.isActive == true && !finished
    val primary = remember { FocusRequester() }
    val runner = remember { dev.nitrate.android.playback.SoundTimingRunner(context.applicationContext, container.server) }
    // Picture & Sound as they are before this sitting, for the Checkup's Undo.
    LaunchedEffect(Unit) { container.beforeCheck(dev.nitrate.core.setup.CheckupPart.SOUND_TIMING.id) }

    // The TV mustn't sleep halfway through: the check plays sound only, with no picture to keep it awake.
    val view = LocalView.current
    DisposableEffect(running) {
        view.keepScreenOn = running
        onDispose { view.keepScreenOn = false }
    }

    fun begin(list: List<SoundFile>) {
        finished = false
        job = scope.launch {
            try {
                SoundTiming.check(
                    files = list,
                    caps = caps,
                    settings = container.playbackSettings,
                    nowMs = { System.currentTimeMillis() },
                    run = { f, decode, coreOnly, length, played -> runner.run(f, decode, coreOnly, length) { ms, _ -> played(ms) } },
                    progress = { progress = it },
                )
                container.shareWithAdmin()
            } finally {
                progress = null
                finished = true
            }
        }
    }

    // From setup: start as soon as the files are known.
    var autoStarted by remember { mutableStateOf(false) }
    LaunchedEffect(files) {
        val f = files
        if (start && !autoStarted && !f.isNullOrEmpty()) {
            autoStarted = true
            begin(if (onlyNew && results.isNotEmpty()) f.filter { it.codec !in results }.ifEmpty { f } else f)
        }
    }
    LaunchedEffect(files, running) {
        kotlinx.coroutines.delay(80)
        runCatching { primary.requestFocus() }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.sound_timing_title), style = MaterialTheme.typography.headlineMedium)
                val f = files
                when {
                    f == null -> Text(stringResource(R.string.sound_timing_contacting), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    codecs.isEmpty() -> Text(stringResource(R.string.sound_timing_no_passthrough), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    f.isEmpty() -> Text(stringResource(R.string.sound_timing_requires), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    running -> Running(progress, onStop = { job?.cancel() }, modifier = Modifier.focusRequester(primary))
                    else -> {
                        Text(
                            stringResource(R.string.sound_timing_intro, f.joinToString(" · ") { it.describe }),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { begin(f) }, modifier = Modifier.focusRequester(primary)) {
                                Text(if (results.isEmpty()) stringResource(R.string.sound_timing_start, SoundTiming.minutes(f.size)) else stringResource(R.string.sound_timing_check_again, SoundTiming.minutes(f.size)))
                            }
                            // Formats not timed yet (a new receiver, an update): just those, the rest kept.
                            val new = if (results.isEmpty()) emptyList() else f.filter { it.codec !in results }
                            if (new.isNotEmpty()) OutlinedButton(onClick = { begin(new) }) { Text(stringResource(R.string.sound_timing_new_only, new.size)) }
                        }
                    }
                }
            }
        }
        if (results.isNotEmpty()) item { Text(stringResource(R.string.sound_timing_results), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp)) }
        items(SoundTiming.CODECS.mapNotNull { results[it] }, key = { it.codec }) { r ->
            ResultLine(r, undo = if (r.change != null && !running) {
                {
                    // The Undo button goes away: focus back to the check's own button, never nowhere.
                    runCatching { primary.requestFocus() }
                    scope.launch { container.playbackSettings.update { SoundTiming.undo(it, r) } }
                }
            } else null)
        }
    }
}

/** Where the check is: the format, which way, how far, and Stop. */
@Composable
private fun Running(p: SoundTiming.Progress?, onStop: () -> Unit, modifier: Modifier) {
    if (p == null) {
        Text(stringResource(R.string.sound_timing_starting), style = MaterialTheme.typography.titleLarge)
    } else {
        Text(stringResource(R.string.sound_timing_progress, p.index + 1, p.count), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(if (p.decoded) stringResource(R.string.sound_timing_file_decoded, p.file) else stringResource(R.string.sound_timing_file_untouched, p.file), style = MaterialTheme.typography.titleLarge)
        val share = (p.playedMs.toFloat() / p.lengthMs).coerceIn(0f, 1f)
        Box(Modifier.width(640.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        }
        Text(stringResource(R.string.sound_timing_played_of, clock(p.playedMs), clock(p.lengthMs)), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Button(onClick = onStop, modifier = modifier) { Text(stringResource(R.string.sound_timing_stop)) }
}

/** One format's result: what it found, what changed, and Undo. */
@Composable
private fun ResultLine(r: SoundTimingResult, undo: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(SoundTiming.line(r).text(), style = MaterialTheme.typography.titleMedium)
            Text(
                listOfNotNull(
                    r.passedThrough?.let { stringResource(R.string.sound_timing_untouched, SoundTiming.runText(it).text()) },
                    r.decoded?.let { stringResource(R.string.sound_timing_decoded, SoundTiming.runText(it).text()) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (undo != null) OutlinedButton(onClick = undo) { Text(stringResource(R.string.sound_timing_undo)) }
    }
}

private fun clock(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
