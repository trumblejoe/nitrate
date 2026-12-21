package dev.nitrate.tv.plugins.writing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.writing.TableReader
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton

private val TV_RATES = listOf(0.75f, 1f, 1.25f, 1.5f)

/**
 * The table read on TV: the device's voices read the script (one per character, one for the
 * narrator), the line being read followed down the list. In a shared script, one writer leads a
 * reading the others join; anyone can read parts themselves and press Done after each line.
 */
@Composable
internal fun TableReadTv(
    reader: TableReader,
    together: Boolean,
    modifier: Modifier = Modifier,
    /** Keeps a note on a line (a comment on its scene); null where notes can't be kept. */
    onNote: ((dev.nitrate.core.writing.TableRead.Line, String) -> Unit)? = null,
    /** Lines that have a note. */
    noted: Set<Int> = emptySet(),
) {
    LaunchedEffect(reader) { reader.prepare() }
    val s by reader.state.collectAsState()
    val following = s.mode == TableReader.Mode.FOLLOWING
    val list = rememberLazyListState()
    LaunchedEffect(s.line) { if (s.lines.isNotEmpty()) list.animateScrollToItem(s.line.coerceIn(0, s.lines.size - 1)) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    var castOpen by remember { mutableStateOf(false) }
    // A note being written on the line that was being read when "Note this line" was pressed.
    var noting by remember { mutableStateOf<dev.nitrate.core.writing.TableRead.Line?>(null) }
    var note by remember { mutableStateOf("") }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (s.noSpeech) Text(stringResource(R.string.table_read_tv_no_voices), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (together) {
            s.offers.forEach { offer ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.table_read_tv_offer, offer.name))
                    Button(onClick = { reader.follow(offer) }) { Text(stringResource(R.string.table_read_tv_join)) }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // One bright action: Done when it's this user's line, else Read/Pause.
            if (s.yourLine) OutlinedButton(onClick = { if (s.playing) reader.pause() else reader.play() }, enabled = !following && s.lines.isNotEmpty(), modifier = Modifier.focusRequester(first)) {
                Text(if (s.playing) stringResource(R.string.table_read_tv_pause) else stringResource(R.string.table_read_tv_play))
            } else Button(onClick = { if (s.playing) reader.pause() else reader.play() }, enabled = !following && s.lines.isNotEmpty(), modifier = Modifier.focusRequester(first)) {
                Text(if (s.playing) stringResource(R.string.table_read_tv_pause) else stringResource(R.string.table_read_tv_play))
            }
            OutlinedButton(onClick = reader::previous, enabled = !following) { Text(stringResource(R.string.table_read_tv_previous)) }
            OutlinedButton(onClick = reader::next, enabled = !following) { Text(stringResource(R.string.table_read_tv_next)) }
            if (s.yourLine) Button(onClick = reader::doneMyLine) { Text(stringResource(R.string.table_read_tv_done)) }
            FilterChip(s.narrator, { reader.setNarrator(!s.narrator) }, enabled = !following) { Text(stringResource(R.string.table_read_tv_narrator)) }
            FilterChip(castOpen, { castOpen = !castOpen }) { Text(stringResource(R.string.table_read_tv_cast)) }
            if (onNote != null) OutlinedButton(onClick = { noting = s.lines.getOrNull(s.line); note = "" }, enabled = s.lines.isNotEmpty()) { Text(stringResource(R.string.table_read_tv_note)) }
            if (together) when (s.mode) {
                TableReader.Mode.ALONE -> OutlinedButton(onClick = reader::lead) { Text(stringResource(R.string.table_read_tv_lead)) }
                TableReader.Mode.LEADING -> OutlinedButton(onClick = reader::leave) { Text(stringResource(R.string.table_read_tv_stop_together)) }
                TableReader.Mode.FOLLOWING -> {
                    FilterChip(s.hearVoices, { reader.setHearVoices(!s.hearVoices) }) { Text(stringResource(R.string.table_read_tv_hear_voices)) }
                    OutlinedButton(onClick = reader::leave) { Text(stringResource(R.string.table_read_tv_leave)) }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TV_RATES.forEach { r -> FilterChip(s.rate == r, { reader.setRate(r) }, enabled = !following) { Text(stringResource(R.string.table_read_tv_speed, r.toString())) } }
            Text(
                when {
                    s.mode == TableReader.Mode.LEADING -> stringResource(R.string.table_read_tv_leading)
                    following -> stringResource(R.string.table_read_tv_following, s.leaderName.orEmpty())
                    else -> ""
                } + when {
                    s.yourLine -> "  " + stringResource(R.string.table_read_tv_your_line)
                    s.waitingFor != null -> "  " + stringResource(R.string.table_read_tv_reading_now, s.waitingFor.orEmpty())
                    else -> ""
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        noting?.let { line ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val noteFocus = remember { FocusRequester() }
                LaunchedEffect(line) { runCatching { noteFocus.requestFocus() } }
                dev.nitrate.tv.ui.components.TvTextField(
                    note, { note = it }, stringResource(R.string.table_read_tv_note_hint, line.speaker ?: stringResource(R.string.table_read_tv_narrator)),
                    modifier = Modifier.weight(1f).focusRequester(noteFocus),
                )
                Button(onClick = { onNote?.invoke(line, note.trim()); noting = null }, enabled = note.isNotBlank()) { Text(stringResource(R.string.table_read_tv_note_save)) }
                OutlinedButton(onClick = { noting = null }) { Text(stringResource(R.string.table_read_tv_cancel)) }
            }
        }
        if (castOpen) {
            // OK on a part gives it the next voice; "I read this" makes it this user's.
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                fun nextVoice(current: String?): String? = s.voices.takeIf { it.isNotEmpty() }?.let { v -> v[(v.indexOfFirst { it.id == current } + 1) % v.size].id }
                ListItem(
                    selected = false,
                    onClick = { nextVoice(s.narratorVoice)?.let { reader.setVoice(null, it) } },
                    headlineContent = { Text(stringResource(R.string.table_read_tv_narrator)) },
                    supportingContent = { Text(s.voices.firstOrNull { it.id == s.narratorVoice }?.name ?: stringResource(R.string.table_read_tv_default_voice)) },
                )
                s.castOrder.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val readBy = s.othersParts[c]
                        ListItem(
                            selected = false,
                            onClick = { nextVoice(s.cast[c])?.let { reader.setVoice(c, it) } },
                            enabled = readBy == null && c !in s.mine,
                            headlineContent = { Text(c) },
                            supportingContent = {
                                Text(
                                    when {
                                        readBy != null -> stringResource(R.string.table_read_tv_read_by, readBy)
                                        c in s.mine -> stringResource(R.string.table_read_tv_you_read)
                                        else -> s.voices.firstOrNull { it.id == s.cast[c] }?.name ?: stringResource(R.string.table_read_tv_default_voice)
                                    },
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (readBy == null) FilterChip(c in s.mine, { reader.takePart(c, c !in s.mine) }) { Text(stringResource(R.string.table_read_tv_i_read)) }
                    }
                }
            }
        }
        LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(s.lines) { i, line ->
                ListItem(
                    selected = i == s.line,
                    onClick = { reader.goTo(i) },
                    enabled = !following,
                    headlineContent = { Text(line.spoken, fontFamily = FontFamily.Monospace) },
                    overlineContent = {
                        val who = line.speaker ?: stringResource(R.string.table_read_tv_narrator)
                        Text(if (i in noted) stringResource(R.string.table_read_tv_noted, who) else who)
                    },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
    }
}
