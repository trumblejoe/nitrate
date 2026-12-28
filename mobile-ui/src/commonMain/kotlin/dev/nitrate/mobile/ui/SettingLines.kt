package dev.nitrate.mobile.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.text
import dev.nitrate.core.words.listed
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.setting_line_done
import org.jetbrains.compose.resources.stringResource

/*
 * A form's settings as quiet lines, as on TV (docs/design.md, "One button style"): each its name and what's
 * chosen ("Time   7:00 PM ›"); a tap opens its choices in a sheet from the bottom. In place of a row of chips
 * showing every answer to every question at once.
 */

/** Lines of one form, close together. */
@Composable
fun SettingLines(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth(), content = content)

/** One setting: [label], and [value] at its far end. A tap opens [panel] in a sheet headed with its name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingLine(label: String, value: String?, panel: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    PlainLine(label, value) { open = true }
    if (open) NitrateSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            Text(label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
            panel { open = false }
        }
    }
}

/** The line itself: [label], [value] at the far end, and the mark that it opens something. */
@Composable
fun PlainLine(label: String, value: String?, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    // Up to 60% of the line; the name has all that's left.
    if (!value.isNullOrEmpty()) Text(
        value, Modifier.layout { words, limits ->
            val placed = words.measure(limits.copy(maxWidth = limits.maxWidth * 3 / 5))
            layout(placed.width, placed.height) { placed.place(0, 0) }
        }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    Text("›", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A setting with one answer of several: its [options] with the chosen one ticked; choosing closes them. [note]: what they mean. */
@Composable
fun <T> ChoiceLine(label: String, options: List<Pair<T, String>>, chosen: T?, note: String? = null, none: String = "", onPick: (T) -> Unit) =
    SettingLine(label, options.firstOrNull { it.first == chosen }?.second ?: none) { close ->
        note?.let { PanelNote(it) }
        Column(Modifier.selectableGroup()) { options.forEach { (id, name) -> OptionLine(name, id == chosen) { onPick(id); close() } } }
    }

/**
 * A setting with any number of answers: its [options] ticked in a sheet that stays open, the line naming those
 * [chosen]; [none] says what none of them means, and with [onClear] is a choice of its own.
 */
@Composable
fun <T> TicksLine(label: String, options: List<Pair<T, String>>, chosen: Collection<T>, none: String, onClear: (() -> Unit)? = null, onToggle: (T) -> Unit) {
    val names = options.filter { it.first in chosen }.map { it.second }
    SettingLine(label, if (names.isEmpty()) none else listed(names).text()) { close ->
        if (onClear != null) OptionLine(none, names.isEmpty()) { onClear(); close() }
        options.forEach { (id, name) -> TickLine(name, id in chosen) { onToggle(id) } }
        PanelDone(close)
    }
}

/** The time of day, as a line: its [hours] and [minutes] side by side, each a short list at what's chosen. */
@Composable
fun ClockLine(label: String, value: String, hours: List<Pair<Int, String>>, hour: Int, minutes: List<Pair<Int, String>>, minute: Int, onHour: (Int) -> Unit, onMinute: (Int) -> Unit) =
    SettingLine(label, value) { close ->
        Text(value, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp))
        Row(Modifier.fillMaxWidth().height(264.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TimeList(hours, hour, Modifier.weight(1f), onHour)
            TimeList(minutes, minute, Modifier.weight(1f), onMinute)
        }
        PanelDone(close)
    }

@Composable
private fun TimeList(options: List<Pair<Int, String>>, chosen: Int, modifier: Modifier, onPick: (Int) -> Unit) {
    // Opens with what's chosen in the middle.
    val state = rememberLazyListState((options.indexOfFirst { it.first == chosen } - 2).coerceAtLeast(0))
    LazyColumn(modifier.fadingEdges(state).selectableGroup(), state = state) { items(options, key = { it.first }) { (id, name) -> OptionLine(name, id == chosen) { onPick(id) } } }
}

/** One of several answers: ticked when [on]; [font]: its name in the typeface it chooses. */
@Composable
fun OptionLine(name: String, on: Boolean, font: FontFamily? = null, onClick: () -> Unit) = Ticked(name, on, font, Modifier.selectable(on, role = Role.RadioButton, onClick = onClick))

/** One of any number of answers: ticked when [on]. */
@Composable
fun TickLine(name: String, on: Boolean, onToggle: () -> Unit) = Ticked(name, on, null, Modifier.toggleable(on, role = Role.Checkbox) { onToggle() })

@Composable
private fun Ticked(name: String, on: Boolean, font: FontFamily?, press: Modifier) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).then(press).heightIn(min = 48.dp).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (on) FontWeight.SemiBold else null, fontFamily = font)
    if (on) Icon(Icons.Default.Check, contentDescription = null, tint = accentColor(), modifier = Modifier.size(20.dp))
}

/** Something a sheet does, among its choices. */
@Composable
fun ActionLine(name: String, enabled: Boolean = true, onClick: () -> Unit) = Text(
    name, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(vertical = 12.dp),
    style = MaterialTheme.typography.bodyLarge, color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
)

/** A setting that is on or off: the whole line switches it. */
@Composable
fun SwitchLine(label: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp).padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    Switch(on, onCheckedChange = null)
}

/** A number stepped down or up in place ([back] and [on] name the steps for a screen reader). */
@Composable
fun StepLine(label: String, value: String, back: String, on: String, canGoBack: Boolean = true, canGoOn: Boolean = true, onStep: (Int) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    TextButton(onClick = { onStep(-1) }, enabled = canGoBack, modifier = Modifier.semantics { contentDescription = back }) { Text("−") }
    Text(value, style = MaterialTheme.typography.titleMedium)
    TextButton(onClick = { onStep(1) }, enabled = canGoOn, modifier = Modifier.semantics { contentDescription = on }) { Text("+") }
}

/** What a line's choices mean, above them. */
@Composable
fun PanelNote(text: String) = Text(text, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Closes a sheet that stays open for several choices (swiping it down does too). */
@Composable
fun ColumnScope.PanelDone(onClose: () -> Unit) = TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End).padding(top = 8.dp)) { Text(stringResource(Res.string.setting_line_done)) }
