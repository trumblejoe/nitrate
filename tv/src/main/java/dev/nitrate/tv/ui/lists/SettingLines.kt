package dev.nitrate.tv.ui.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButtonDefaults
import androidx.tv.material3.Text
import dev.nitrate.android.words.text
import dev.nitrate.core.words.listed
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.home.onGloballyPositionedBounds
import dev.nitrate.tv.ui.theme.OutlinedButton
import dev.nitrate.tv.ui.theme.ThemedSwitch
import kotlinx.coroutines.delay

/*
 * A form's settings as quiet lines: each its name and what's chosen ("Time   7:00 PM ›"), only the focused
 * one lit; OK opens its choices beside it. In place of a row of chips showing every answer to every
 * question at once (docs/design.md, "One button style").
 */

/** How wide a line is: its name and its choice close enough to read as one, with room beside it for its choices. */
val SettingLineWidth = 460.dp

private const val PANEL_WIDTH = 320

/** A line's glass reaches past its words, so they start on the page's own left edge. */
fun Modifier.lineEdge(): Modifier = layout { measurable, limits ->
    val out = 12.dp.roundToPx()
    val placed = measurable.measure(limits)
    layout((placed.width - out).coerceAtLeast(0), placed.height) { placed.place(-out, 0) }
}

/** Lines of one form, close together. */
@Composable
fun SettingLines(content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }

/**
 * One setting: [label], and [value] at its far end. OK opens [panel] beside it (under it with [below]: lines
 * side by side); Back, or the panel's own choice, closes it with focus back on the line.
 */
@Composable
fun SettingLine(label: String, value: String?, modifier: Modifier = Modifier, width: Dp = SettingLineWidth, below: Boolean = false, panel: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var closed by remember { mutableIntStateOf(0) }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var focused by remember { mutableStateOf(false) }
    val own = remember { FocusRequester() }
    val close: () -> Unit = { open = false; closed += 1 }
    PlainLine(label, value, { open = true }, modifier.focusRequester(own).onFocusChanged { focused = it.isFocused }.onGloballyPositionedBounds { anchor = it }, width)
    if (open) CompositionLocalProvider(LocalChoicesToTheRight provides !below) {
        AnchoredPanel(anchor, close, width = PANEL_WIDTH) {
            Column(
                // Back as a key too, both halves of the press: the page under it steps back on its own.
                Modifier.onKeyEvent { e ->
                    if (e.key != Key.Back && e.key != Key.Escape) return@onKeyEvent false
                    if (e.type == KeyEventType.KeyUp) close()
                    true
                }.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
                panel(close)
            }
        }
    }
    // Focus back on the line, asked until it has it: its window takes focus a moment after the panel's closes.
    LaunchedEffect(closed) {
        if (closed == 0) return@LaunchedEffect
        repeat(30) {
            delay(40)
            if (focused) return@LaunchedEffect
            runCatching { own.requestFocus() }
        }
    }
}

/** The line itself: [label], [value] at the far end, and the mark that it opens something. */
@Composable
fun PlainLine(label: String, value: String?, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = SettingLineWidth) {
    DenseListItem(
        selected = false, onClick = onClick, modifier = modifier.lineEdge().width(width),
        headlineContent = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (value != null) Text(value, Modifier.widthIn(max = width * 0.55f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("›", style = MaterialTheme.typography.bodyMedium)
            }
        },
    )
}

/** A setting with one answer of several: its [options] with the chosen one ticked and focused; choosing closes them. [note]: what they mean. */
@Composable
fun <T> ChoiceLine(label: String, options: List<Pair<T, String>>, chosen: T?, modifier: Modifier = Modifier, note: String? = null, width: Dp = SettingLineWidth, below: Boolean = false, none: String = "", onPick: (T) -> Unit) =
    SettingLine(label, options.firstOrNull { it.first == chosen }?.second ?: none, modifier, width, below) { close ->
        val first = remember { FocusRequester() }
        val at = remember { options.indexOfFirst { it.first == chosen }.coerceAtLeast(0) }
        note?.let { PanelNote(it) }
        options.forEachIndexed { i, (id, name) ->
            OptionLine(name, id == chosen, if (i == at) Modifier.focusRequester(first) else Modifier) { onPick(id); close() }
        }
        TakeFocus(first)
    }

/**
 * A setting with any number of answers: its [options] ticked in a panel that stays open, the line naming those
 * [chosen]; [none] says what none of them means, and with [onClear] is a choice of its own.
 */
@Composable
fun <T> TicksLine(label: String, options: List<Pair<T, String>>, chosen: Collection<T>, none: String, modifier: Modifier = Modifier, note: String? = null, width: Dp = SettingLineWidth, onClear: (() -> Unit)? = null, onToggle: (T) -> Unit) {
    val names = options.filter { it.first in chosen }.map { it.second }
    SettingLine(label, if (names.isEmpty()) none else listed(names).text(), modifier, width) { close ->
        val first = remember { FocusRequester() }
        // Where it opened: ticking more never moves the focus.
        val at = remember { options.indexOfFirst { it.first in chosen }.let { if (it >= 0) it else if (onClear != null) -1 else 0 } }
        note?.let { PanelNote(it) }
        if (onClear != null) OptionLine(none, names.isEmpty(), if (at == -1) Modifier.focusRequester(first) else Modifier) { onClear(); close() }
        options.forEachIndexed { i, (id, name) ->
            OptionLine(name, id in chosen, if (i == at) Modifier.focusRequester(first) else Modifier) { onToggle(id) }
        }
        PanelDone(onClose = close)
        TakeFocus(first)
    }
}

/** A setting that is on or off: the whole line switches it. */
@Composable
fun SwitchLine(label: String, on: Boolean, modifier: Modifier = Modifier, width: Dp = SettingLineWidth, onChange: (Boolean) -> Unit) = DenseListItem(
    selected = false, onClick = { onChange(!on) }, modifier = modifier.lineEdge().width(width),
    headlineContent = { Text(label) },
    trailingContent = { ThemedSwitch(checked = on, onCheckedChange = null) },
)

/** A time of day ([minuteOfDay], said by [clock]): its hour, then its minutes from [minutes], each stepped with ◀ ▶. */
@Composable
fun ClockLine(label: String, minuteOfDay: Int, clock: @Composable (Int) -> String, modifier: Modifier = Modifier, minutes: List<Int> = listOf(0, 15, 30, 45), onChange: (Int) -> Unit) {
    val hour = minuteOfDay / 60
    val minute = minuteOfDay % 60
    val said = clock(minuteOfDay)
    SettingLine(label, said, modifier) { close ->
        val first = remember { FocusRequester() }
        // One set to another minute keeps it as a step of its own.
        val steps = remember { (minutes + minute).distinct().sorted() }
        StepLine(
            stringResource(R.string.setting_line_hour), said,
            stringResource(R.string.setting_line_hour_earlier, said), stringResource(R.string.setting_line_hour_later, said), Modifier.focusRequester(first),
        ) { onChange((hour + it).mod(24) * 60 + minute) }
        StepLine(
            stringResource(R.string.setting_line_minutes), ":" + minute.toString().padStart(2, '0'),
            stringResource(R.string.setting_line_minutes_earlier), stringResource(R.string.setting_line_minutes_later),
        ) { onChange(hour * 60 + steps[(steps.indexOf(minute).coerceAtLeast(0) + it).mod(steps.size)]) }
        PanelDone(onClose = close)
        TakeFocus(first)
    }
}

/** One of a line's choices: ticked when [on]. */
@Composable
fun OptionLine(name: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = DenseListItem(
    selected = on, onClick = onClick, modifier = modifier.fillMaxWidth(),
    headlineContent = { Text(name) },
    trailingContent = if (on) ({ Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(20.dp)) }) else null,
)

/** What a line's choices mean, above them. */
@Composable
fun PanelNote(text: String) =
    Text(text, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Closes a panel that stays open for several choices (Back does too). */
@Composable
fun PanelDone(modifier: Modifier = Modifier, onClose: () -> Unit) =
    OutlinedButton(onClick = onClose, modifier = modifier.padding(start = 8.dp, top = 8.dp, bottom = 4.dp)) { Text(stringResource(R.string.setting_line_done)) }

/** A value stepped through with ◀ and ▶, both drawn beside it (OK steps on): a time's hour, a year. [back] and [on] name the steps for a screen reader. */
@Composable
fun StepLine(label: String, value: String, back: String, on: String, modifier: Modifier = Modifier, onStep: (Int) -> Unit) = DenseListItem(
    selected = false, onClick = { onStep(1) },
    modifier = modifier.fillMaxWidth()
        .onPreviewKeyEvent { e ->
            val step = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> return@onPreviewKeyEvent false }
            if (e.type == KeyEventType.KeyDown) onStep(step)
            true
        }
        .semantics { customActions = listOf(CustomAccessibilityAction(back) { onStep(-1); true }, CustomAccessibilityAction(on) { onStep(1); true }) },
    headlineContent = { Text(label) },
    trailingContent = { Text("‹  $value  ›", style = MaterialTheme.typography.bodyMedium) },
)

/** A button that isn't the page's main one: words only until focused, beside the bright one. */
@Composable
fun QuietButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) = OutlinedButton(
    onClick = onClick, modifier = modifier, enabled = enabled,
    colors = OutlinedButtonDefaults.colors(
        containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
    ),
    border = OutlinedButtonDefaults.border(border = Border.None),
    content = content,
)
