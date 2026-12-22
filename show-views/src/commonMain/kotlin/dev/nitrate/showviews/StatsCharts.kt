package dev.nitrate.showviews

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.text
import dev.nitrate.core.stats.StatBar
import dev.nitrate.core.stats.UseSplit
import dev.nitrate.core.words.Clock
import dev.nitrate.core.words.Weekday
import dev.nitrate.core.words.Words

/**
 * Time watched, a bar for each day, week, month or year, the same in every app: one colour (one
 * measure), the [chosen] bar whole and the others quieter; the page says the chosen one's own time
 * beside the chart. Tapped with [onChoose]; without it (TV) the page moves the choice with the
 * arrows and speaks for the chart itself.
 */
@Composable
fun TimeBars(bars: List<StatBar>, chosen: Int?, color: Color, empty: Color, tick: TextStyle, modifier: Modifier = Modifier, height: Dp = 120.dp, maxTicks: Int = 7, onChoose: ((Int) -> Unit)? = null) {
    val most = bars.maxOfOrNull { it.watchedMs }?.coerceAtLeast(1) ?: return
    // Under every bar while they fit, else every few, counted from the last (today).
    val every = (bars.size + maxTicks - 1) / maxTicks
    Row(modifier.fillMaxWidth().then(if (onChoose == null) Modifier.clearAndSetSemantics {} else Modifier), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        bars.forEachIndexed { i, b ->
            val said = b.said.text()
            Column(
                Modifier.weight(1f).then(
                    if (onChoose == null) Modifier
                    else Modifier.selectable(i == chosen, remember { MutableInteractionSource() }, null) { onChoose(i) }.semantics { contentDescription = said },
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.BottomCenter) {
                    val share = b.watchedMs.toFloat() / most
                    Box(
                        Modifier.widthIn(max = 24.dp).fillMaxWidth()
                            .then(if (b.watchedMs > 0) Modifier.fillMaxHeight(share.coerceAtLeast(0.03f)) else Modifier.height(2.dp))
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(if (b.watchedMs == 0L) empty else if (chosen == null || i == chosen) color else color.copy(alpha = color.alpha * 0.5f)),
                    )
                }
                val shown = (bars.size - 1 - i) % every == 0
                Box(Modifier.padding(top = 6.dp).clearAndSetSemantics {}) {
                    BasicText(if (shown) b.tick.text() else "", Modifier.wrapContentWidth(unbounded = true), style = tick, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** An average week by the hour ([values]: Monday 00:00 first, 168), each cell stronger the more is watched then. The page says the busiest hour in words beside it, so screen readers pass over the cells. */
@Composable
fun WeekGrid(values: List<Long>, color: Color, empty: Color, label: TextStyle, modifier: Modifier = Modifier, cell: Dp = 14.dp, names: Dp = 44.dp) {
    val most = values.maxOrNull()?.coerceAtLeast(1) ?: return
    Column(modifier.fillMaxWidth().clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (day in 0..6) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(Words.of(Weekday((day + 1) % 7, short = true)).text(), Modifier.width(names), style = label, maxLines = 1)
            for (hour in 0..23) {
                val v = values[day * 24 + hour]
                Box(Modifier.weight(1f).height(cell).clip(RoundedCornerShape(2.dp)).background(if (v <= 0) empty else color.copy(alpha = 0.2f + 0.8f * v / most)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(Modifier.width(names))
            for (hour in 0..18 step 6) Box(Modifier.weight(1f)) { BasicText(Words.of(Clock(hour, 0)).text(), style = label, maxLines = 1, softWrap = false) }
        }
    }
}

/** The three strengths of one colour [UseBar] and [UseKey] draw with: the most used whole, some half, none the empty track. */
private fun useColors(color: Color, empty: Color) = listOf(color, color.copy(alpha = color.alpha * 0.45f), empty)

/** A library, a genre or the new titles split in three ([UseSplit]) along one bar. The page says the shares in words beside it, so screen readers pass over it. */
@Composable
fun UseBar(split: UseSplit, color: Color, empty: Color, modifier: Modifier = Modifier, height: Dp = 12.dp) {
    val parts = listOf(split.most, split.some, split.none).zip(useColors(color, empty)).filter { it.first > 0 }
    Row(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(4.dp)).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        parts.forEach { (n, c) -> Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(c)) }
    }
}

/** What [UseBar]'s strengths stand for ([names], strongest first; two: the strongest and the empty track). */
@Composable
fun UseKey(names: List<String>, color: Color, empty: Color, label: TextStyle, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        names.zip(useColors(color, empty).let { if (names.size == 2) listOf(it.first(), it.last()) else it }).forEach { (name, c) ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(c))
                BasicText(name, style = label, maxLines = 1)
            }
        }
    }
}
