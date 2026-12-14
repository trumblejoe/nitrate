package dev.nitrate.mobile.ui

import kotlinx.coroutines.launch
import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.YourSetup
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.your_setup_title
import org.jetbrains.compose.resources.stringResource

/**
 * Your setup on a computer (Picture & Sound, first): where it can read the display's HDMI report,
 * the verdicts it gives (picture, HDR, sound, speakers, lip sync; [YourSetup.verdicts] with
 * `computer`), each with its evidence and what to do. Shown only where the report is read, so not
 * on phones, which play on their own screen.
 */
@Composable
internal fun YourSetupSection(c: dev.nitrate.android.AppContainer, playback: PlaybackSettings, update: ((PlaybackSettings) -> PlaybackSettings) -> Unit) {
    val setupScope = androidx.compose.runtime.rememberCoroutineScope()
    val platform = c.platform
    val facts by produceState<Pair<dev.nitrate.core.playback.EdidFacts, dev.nitrate.core.playback.SoundOutput?>?>(null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { platform.hdmiReport()?.let { it to platform.soundOutput() } }.getOrNull()
        }
    }
    val (report, output) = facts ?: return
    val display = dev.nitrate.mobile.platform.readDisplaySeen(report.hdr.map(dev.nitrate.core.playback.Baseline::pictureName).toSet())
    val verdicts = YourSetup.verdicts(display, output, playback, report, { dev.nitrate.mobile.platform.formatDate(it) }, computer = true, caps = c.capabilities)
    Column {
        Text(stringResource(Res.string.your_setup_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
        verdicts.forEach { v ->
            ListItem(
                leadingContent = {
                    Text(
                        v.mark, style = MaterialTheme.typography.titleLarge,
                        color = when (v.state) {
                            YourSetup.State.GOOD -> okColor()
                            YourSetup.State.FIX -> warnColor()
                            YourSetup.State.NOT_SURE -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                },
                overlineContent = { Text(v.area.title.text()) },
                headlineContent = { Text(v.headline.text()) },
                supportingContent = {
                    Column {
                        // Where it came from ends the line ("read from the TV", "timed by your phone"…).
                        Text(v.evidenceLine.text())
                        if (v.actions.isNotEmpty() || v.offers.isNotEmpty()) Row {
                            v.actions.forEach { a ->
                                TextButton(onClick = {
                                    when (a) {
                                        YourSetup.Action.TV_DOES_HDR -> update { it.copy(tvHdr = true) }
                                        YourSetup.Action.TV_NO_HDR -> update { it.copy(tvHdr = false) }
                                        YourSetup.Action.MATCH_RATE -> update { it.copy(frameRateMatch = dev.nitrate.core.playback.FrameRateMatch.SEAMLESS) }
                                        YourSetup.Action.USE_SPEAKERS -> {
                                            val key = output?.key
                                            val listed = report.speakerLayout
                                            if (key != null && listed != null) update { it.copy(speakerLayouts = it.speakerLayouts + (key to listed)) }
                                        }
                                        // Not offered on a computer (plugged straight in; no guide for its menus).
                                        YourSetup.Action.TEST_STRAIGHT_IN, YourSetup.Action.GUIDE -> Unit
                                    }
                                }) { Text(a.label.text()) }
                            }
                            // Settings changes it offers: made only when pressed.
                            v.offers.forEach { o -> TextButton(onClick = { setupScope.launch { c.playbackSettings.updateBy(dev.nitrate.core.playback.SetBySource.YOUR_SETUP, o.change::apply) } }) { Text(o.label.text()) } }
                        }
                    }
                },
            )
        }
    }
}
