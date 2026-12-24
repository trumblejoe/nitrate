package dev.nitrate.showviews

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.text
import dev.nitrate.core.playback.ChannelLevel
import dev.nitrate.core.playback.ChannelMeters
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.coroutines.delay

/** The channel levels in the app's own type and colours; [labelWidth] lines them up with the rows above. */
class MeterStyle(
    val title: TextStyle, val label: TextStyle, val value: TextStyle,
    val bar: Color, val track: Color, val peak: Color, val labelWidth: Dp,
)

/**
 * The player's Info → Channel levels, live: [read] gives what's being heard (null: nothing to
 * measure), [listen] turns the measuring on while this is shown. Sound sent [untouched] says so
 * instead. Until the first reading, [channels] empty meters hold the place.
 */
@Composable
fun LiveChannelMeters(
    read: () -> List<ChannelLevel>?,
    listen: (Boolean) -> Unit,
    style: MeterStyle,
    channels: Int?,
    untouched: Boolean,
    /** How the channels are laid out, where the player names it (mpv: "3.1", "quad"). */
    layout: String? = null,
    /** Said under the meters (what they're measured before, on Windows). */
    note: Words? = null,
) {
    var levels by remember { mutableStateOf<List<ChannelLevel>?>(null) }
    DisposableEffect(Unit) {
        listen(true)
        onDispose { listen(false) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            val before = levels
            val now = read()
            levels = now?.mapIndexed { c, level ->
                val shown = before?.getOrNull(c)?.rmsDb ?: ChannelMeters.FLOOR_DB
                level.copy(rmsDb = ChannelMeters.fall(shown, level.rmsDb, ChannelMeters.EVERY_MS))
            }
            delay(ChannelMeters.EVERY_MS)
        }
    }
    // Only the number of channels is read here: the levels themselves are read as each meter is drawn.
    val measured by remember { derivedStateOf { levels?.size } }
    val count = measured ?: channels.takeIf { !untouched }
    when {
        count != null && count > 0 -> {
            ChannelMeterBars(count, { levels?.getOrNull(it) }, style, layout)
            note?.let { BasicText(it.text(), style = style.label, modifier = Modifier.padding(top = 4.dp)) }
        }
        untouched -> Column(Modifier.padding(top = 12.dp)) {
            BasicText(words("meters_title").text(), style = style.title, modifier = Modifier.padding(bottom = 4.dp))
            BasicText(words("meters_untouched").text(), style = style.value)
        }
    }
}

/** One meter per channel: its name, the level as a bar with the latest peak marked, and that peak in dB. */
@Composable
fun ChannelMeterBars(channels: Int, level: (Int) -> ChannelLevel?, style: MeterStyle, layout: String? = null) {
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(words("meters_title").text(), style = style.title)
        repeat(channels) { c ->
            Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                BasicText(ChannelMeters.name(c, channels, layout).text(), style = style.label, maxLines = 1, modifier = Modifier.width(style.labelWidth))
                Canvas(Modifier.weight(1f).height(8.dp)) {
                    val round = CornerRadius(size.height / 2)
                    drawRoundRect(style.track, cornerRadius = round)
                    val now = level(c) ?: return@Canvas
                    val bar = ChannelMeters.fraction(now.rmsDb) * size.width
                    if (bar > 0f) drawRoundRect(style.bar, size = Size(bar.coerceAtLeast(size.height).coerceAtMost(size.width), size.height), cornerRadius = round)
                    val peak = ChannelMeters.fraction(now.peakDb) * size.width
                    val mark = 2.dp.toPx()
                    if (peak > 0f) drawRect(style.peak, Offset((peak - mark).coerceAtLeast(0f), 0f), Size(mark, size.height))
                }
                PeakText({ level(c)?.peakDb }, style)
            }
        }
    }
}

/** Rewritten only when its words change, not at every reading. */
@Composable
private fun PeakText(peak: () -> Double?, style: MeterStyle) {
    val words by remember(peak) { derivedStateOf { ChannelMeters.peakWords(peak() ?: ChannelMeters.FLOOR_DB) } }
    BasicText(words.text(), style = style.value.copy(textAlign = TextAlign.End), maxLines = 1, modifier = Modifier.padding(start = 10.dp).width(56.dp))
}
