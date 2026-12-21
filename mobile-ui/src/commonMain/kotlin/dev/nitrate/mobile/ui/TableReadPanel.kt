package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.writing.TableReader
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.*
import org.jetbrains.compose.resources.stringResource

private val RATES = listOf(0.75f, 1f, 1.25f, 1.5f)

/**
 * A table read: the device's voices read the script, one for each character and one for the
 * narrator, with the line being read shown and followed. In a shared script, one writer can
 * lead a reading the others join, and anyone can read parts themselves.
 */
@Composable
fun TableReadPanel(
    reader: TableReader,
    together: Boolean,
    modifier: Modifier = Modifier,
    /** Notes the line being read (a comment on its scene); null where notes can't be kept. */
    onNote: ((dev.nitrate.core.writing.TableRead.Line) -> Unit)? = null,
    /** Lines that have a note. */
    noted: Set<Int> = emptySet(),
) {
    LaunchedEffect(reader) { reader.prepare() }
    val s by reader.state.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(s.line) { if (s.lines.isNotEmpty()) list.animateScrollToItem(s.line.coerceIn(0, s.lines.size - 1)) }
    val following = s.mode == TableReader.Mode.FOLLOWING
    var castOpen by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (s.noSpeech) {
            Text(stringResource(Res.string.table_read_no_voices), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Reading together: offers to join, or who's leading.
        if (together) {
            s.offers.forEach { offer ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.table_read_offer, offer.name), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Button(onClick = { reader.follow(offer) }) { Text(stringResource(Res.string.table_read_join)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (s.mode) {
                    TableReader.Mode.ALONE -> OutlinedButton(onClick = reader::lead) { Text(stringResource(Res.string.table_read_lead)) }
                    TableReader.Mode.LEADING -> {
                        Text(stringResource(Res.string.table_read_leading), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = reader::leave) { Text(stringResource(Res.string.table_read_stop_together)) }
                    }
                    TableReader.Mode.FOLLOWING -> {
                        Text(stringResource(Res.string.table_read_following, s.leaderName.orEmpty()), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        FilterChip(s.hearVoices, { reader.setHearVoices(!s.hearVoices) }, label = { Text(stringResource(Res.string.table_read_hear_voices)) })
                        OutlinedButton(onClick = reader::leave) { Text(stringResource(Res.string.table_read_leave)) }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = reader::previous, enabled = !following) { Icon(Icons.Default.KeyboardArrowUp, stringResource(Res.string.table_read_previous)) }
            // One bright action: Done when it's this user's line, else Read/Pause.
            val playLabel: @Composable () -> Unit = {
                if (!s.playing) Icon(Icons.Default.PlayArrow, null)
                Text(if (s.playing) stringResource(Res.string.table_read_pause) else stringResource(Res.string.table_read_play))
            }
            if (s.yourLine) OutlinedButton(onClick = { if (s.playing) reader.pause() else reader.play() }, enabled = !following && s.lines.isNotEmpty()) { playLabel() }
            else Button(onClick = { if (s.playing) reader.pause() else reader.play() }, enabled = !following && s.lines.isNotEmpty()) { playLabel() }
            IconButton(onClick = reader::next, enabled = !following) { Icon(Icons.Default.KeyboardArrowDown, stringResource(Res.string.table_read_next)) }
            if (s.yourLine) Button(onClick = reader::doneMyLine) { Text(stringResource(Res.string.table_read_done)) }
            Text(
                when {
                    s.yourLine -> stringResource(Res.string.table_read_your_line)
                    s.waitingFor != null -> stringResource(Res.string.table_read_reading_now, s.waitingFor.orEmpty())
                    else -> ""
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RATES.forEach { r ->
                FilterChip(s.rate == r, { reader.setRate(r) }, enabled = !following, label = { Text(stringResource(Res.string.table_read_speed, dev.nitrate.mobile.platform.formatDecimal(r.toDouble(), 2))) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(s.narrator, { reader.setNarrator(!s.narrator) }, enabled = !following, label = { Text(stringResource(Res.string.table_read_narrator)) })
            FilterChip(castOpen, { castOpen = !castOpen }, label = { Text(stringResource(Res.string.table_read_cast)) })
            if (onNote != null) OutlinedButton(onClick = { s.lines.getOrNull(s.line)?.let(onNote) }, enabled = s.lines.isNotEmpty()) { Text(stringResource(Res.string.table_note_button)) }
        }
        if (castOpen) {
            CastRow(stringResource(Res.string.table_read_narrator), s.voices.firstOrNull { it.id == s.narratorVoice }?.name, s.voices.map { it.id to it.name }, onVoice = { reader.setVoice(null, it) })
            s.castOrder.forEach { c ->
                CastRow(
                    c, s.voices.firstOrNull { it.id == s.cast[c] }?.name, s.voices.map { it.id to it.name },
                    onVoice = { reader.setVoice(c, it) },
                    mine = c in s.mine, onMine = { reader.takePart(c, it) },
                    readBy = s.othersParts[c],
                )
            }
        }
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(vertical = 6.dp)) {
            itemsIndexed(s.lines) { i, line ->
                val now = i == s.line
                Column(
                    Modifier.fillMaxWidth()
                        .background(if (now) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small)
                        .semantics { selected = now }
                        .clickable(enabled = !following) { reader.goTo(i) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    val who = line.speaker ?: stringResource(Res.string.table_read_narrator)
                    Text(if (i in noted) stringResource(Res.string.table_note_marked, who) else who, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text(line.spoken, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun CastRow(name: String, voice: String?, voices: List<Pair<String, String>>, onVoice: (String) -> Unit, mine: Boolean = false, onMine: ((Boolean) -> Unit)? = null, readBy: String? = null) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        when {
            readBy != null -> Text(stringResource(Res.string.table_read_read_by, readBy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            !mine -> Box {
                TextButton(onClick = { open = true }, enabled = voices.isNotEmpty()) { Text(voice ?: stringResource(Res.string.table_read_default_voice)) }
                DropdownMenu(open, { open = false }) {
                    voices.forEach { (id, n) -> DropdownMenuItem(text = { Text(n) }, onClick = { open = false; onVoice(id) }) }
                }
            }
        }
        if (onMine != null && readBy == null) FilterChip(mine, { onMine(!mine) }, label = { Text(stringResource(Res.string.table_read_i_read)) })
    }
}
