package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.YourSetup
import dev.nitrate.tv.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Good = Color(0xFF81C784)
private val Fix = Color(0xFFFFB74D)

/** What the screen says it takes, read again every few seconds and whenever Android says the display changed. */
@Composable
internal fun rememberDisplaySeen(): dev.nitrate.core.playback.DisplaySeen? {
    val context = LocalContext.current
    val seen by produceState(readDisplaySeen(context)) {
        val manager = context.getSystemService(android.hardware.display.DisplayManager::class.java)
        val listener = object : android.hardware.display.DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            override fun onDisplayChanged(displayId: Int) { value = readDisplaySeen(context) }
        }
        manager?.registerDisplayListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        try {
            while (true) { delay(3_000); value = readDisplaySeen(context) }
        } finally {
            manager?.unregisterDisplayListener(listener)
        }
    }
    return seen
}

private fun dateOf(ms: Long): String = java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault()).format(java.util.Date(ms))

/**
 * Your setup: three verdicts (picture, HDR, sound), each with its evidence and what to do, read
 * live ([YourSetup]); then the wiring, and "Look closer": the screen's sheet, the guide, the TV
 * check and What this device plays. Answers and the straight-in test are kept on this device.
 */
@Composable
fun YourSetupScreen(
    container: dev.nitrate.android.AppContainer,
    onTvCheck: () -> Unit = {},
    onDevicePlays: () -> Unit = {},
) {
    val settings by container.playbackSettings.settings.collectAsState(null)
    val s = settings ?: return
    val scope = rememberCoroutineScope()
    val update: ((PlaybackSettings) -> PlaybackSettings) -> Unit = { f -> scope.launch { container.playbackSettings.updateBy(dev.nitrate.core.playback.SetBySource.YOUR_SETUP, f) } }
    val context = LocalContext.current
    val output by dev.nitrate.android.playback.SoundOutputs.current(context).collectAsState()
    val display = rememberDisplaySeen()
    // The HDMI report where the box lets apps read it (speakers, delays), read off the main thread.
    val report by produceState<dev.nitrate.core.playback.EdidFacts?>(null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { container.platform.hdmiReport() }.getOrNull() }
    }
    val verdicts = YourSetup.verdicts(display, output, s, report, ::dateOf, caps = container.capabilities)
    var guide by remember { mutableStateOf(false) }
    var straightIn by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 28.dp).verticalScroll(rememberScrollState()),
    ) {
        Text(stringResource(R.string.your_setup_title), style = MaterialTheme.typography.headlineMedium)
        Text(
            listOfNotNull(s.wiringNow?.label?.text(), output?.maxChannels?.let { stringResource(R.string.your_setup_audio_channels, it) }).joinToString(" · ").ifEmpty { stringResource(R.string.your_setup_read_live) },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        verdicts.forEachIndexed { i, v ->
            val tint = when (v.state) { YourSetup.State.GOOD -> Good; YourSetup.State.FIX -> Fix; YourSetup.State.NOT_SURE -> MaterialTheme.colorScheme.onSurfaceVariant }
            // The verdict, its evidence one line under it.
            ListItem(
                selected = false,
                onClick = {},
                leadingContent = { Text(v.mark, style = MaterialTheme.typography.headlineSmall, color = tint) },
                overlineContent = { Text(v.area.title.text()) },
                headlineContent = { Text(v.headline.text()) },
                // Where it came from ends the line: "measured by your phone", "you answered", "read from the TV"…
                supportingContent = { Text(v.evidenceLine.text()) },
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
            )
            if (v.actions.isNotEmpty() || v.offers.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(start = 56.dp, bottom = 6.dp)) {
                v.actions.forEach { a ->
                    OutlinedButton(onClick = {
                        when (a) {
                            YourSetup.Action.TV_DOES_HDR -> update { it.copy(tvHdr = true) }
                            YourSetup.Action.TV_NO_HDR -> update { it.copy(tvHdr = false) }
                            YourSetup.Action.TEST_STRAIGHT_IN -> straightIn = true
                            YourSetup.Action.GUIDE -> guide = true
                            YourSetup.Action.MATCH_RATE -> update { it.copy(frameRateMatch = dev.nitrate.core.playback.FrameRateMatch.SEAMLESS) }
                            YourSetup.Action.USE_SPEAKERS -> {
                                val key = output?.key
                                val listed = report?.speakerLayout
                                if (key != null && listed != null) update { it.copy(speakerLayouts = it.speakerLayouts + (key to listed)) }
                            }
                        }
                    }) { Text(a.label.text()) }
                }
                // Settings changes it offers (the TV check's own offers): made only when pressed.
                v.offers.forEach { o -> OutlinedButton(onClick = { update { o.change.apply(it) } }) { Text(o.label.text()) } }
            }
        }
        Text(stringResource(R.string.your_setup_how_connected), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        WiringRow(s, update)
        Text(stringResource(R.string.your_setup_closer_look), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        ScreenSheetRow({ container.platform.hdmiReport() }, s, update, sendLog = { container.server.sendClientLog(it) })
        WiringGuideRow(s, output?.name)
        ListItem(selected = false, onClick = { straightIn = true }, headlineContent = { Text(stringResource(R.string.your_setup_straight_in)) },
            supportingContent = { Text(s.straightIn?.let { r -> stringResource(R.string.your_setup_straight_in_done, dateOf(r.atMs), r.hdr.sorted().joinToString(", ").ifEmpty { stringResource(R.string.your_setup_no_hdr) }) } ?: stringResource(R.string.your_setup_straight_in_detail)) })
        ListItem(selected = false, onClick = onTvCheck, headlineContent = { Text(stringResource(R.string.your_setup_tv_check)) }, supportingContent = { Text(stringResource(R.string.your_setup_tv_check_detail)) })
        ListItem(selected = false, onClick = onDevicePlays, headlineContent = { Text(stringResource(R.string.your_setup_device_plays)) }, supportingContent = { Text(stringResource(R.string.your_setup_device_plays_detail)) })
        if (s.tvHdr != null) ListItem(selected = false, onClick = { update { it.copy(tvHdr = null) } }, headlineContent = { Text(stringResource(R.string.your_setup_forget_hdr)) },
            supportingContent = { Text(if (s.tvHdr == true) stringResource(R.string.your_setup_said_hdr) else stringResource(R.string.your_setup_said_no_hdr)) })
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    if (guide) WiringGuideDialog(s, output?.name) { guide = false }
    if (straightIn) StraightInTest(s, output, display, update) { straightIn = false }
}

/**
 * The straight-in test, step by step: move the box to the TV, wait until the box has read the TV
 * afresh (its sound formats change from the receiver's), then save what the screen offered. A
 * reading that hasn't changed is never saved by accident: "Save anyway" says what it is.
 */
@Composable
private fun StraightInTest(
    settings: PlaybackSettings,
    output: dev.nitrate.core.playback.SoundOutput?,
    display: dev.nitrate.core.playback.DisplaySeen?,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val before = remember { output?.claims?.sorted() to display?.hdr?.sorted() }
    val claims = output?.claims?.sorted()
    val hdr = display?.hdr?.sorted().orEmpty()
    val fresh = claims != before.first || display?.hdr?.sorted() != before.second
    var saved by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss = onDismiss, width = 900) {
        Text(stringResource(R.string.your_setup_straight_in), style = MaterialTheme.typography.headlineSmall)
        listOf(
            stringResource(R.string.your_setup_step_move),
            stringResource(R.string.your_setup_step_wait),
            stringResource(R.string.your_setup_step_save),
        ).forEachIndexed { n, step -> Text("${n + 1} · $step", style = MaterialTheme.typography.bodyLarge) }
        Text(
            if (saved) stringResource(R.string.your_setup_saved)
            else if (fresh) stringResource(R.string.your_setup_read_tv, hdr.joinToString(", ").ifEmpty { stringResource(R.string.your_setup_no_hdr) }, claims.orEmpty().joinToString(", ").ifEmpty { stringResource(R.string.your_setup_decoded_here) })
            else stringResource(R.string.your_setup_waiting),
            style = MaterialTheme.typography.titleMedium,
            color = if (saved || fresh) Good else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val save = {
                update { it.copy(straightIn = dev.nitrate.core.playback.StraightInReading(hdr, System.currentTimeMillis(), claims.orEmpty())) }
                saved = true
            }
            if (saved) Button(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.your_setup_done)) }
            else {
                Button(onClick = save, enabled = fresh, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.your_setup_save_reading)) }
                OutlinedButton(onClick = save) { Text(stringResource(R.string.your_setup_save_anyway)) }
            }
        }
        TakeFocus(first, saved)
    }
}
