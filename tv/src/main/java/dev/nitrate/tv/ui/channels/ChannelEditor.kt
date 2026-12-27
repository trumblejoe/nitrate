package dev.nitrate.tv.ui.channels

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.android.words.string
import dev.nitrate.tv.ui.lists.ChoiceLine
import dev.nitrate.tv.ui.lists.ClockLine
import dev.nitrate.tv.ui.lists.OptionLine
import dev.nitrate.tv.ui.lists.PanelDone
import dev.nitrate.tv.ui.lists.PlainLine
import dev.nitrate.tv.ui.lists.QuietButton
import dev.nitrate.tv.ui.lists.SettingLine
import dev.nitrate.tv.ui.lists.SettingLineWidth
import dev.nitrate.tv.ui.lists.SettingLines
import dev.nitrate.tv.ui.lists.StepLine
import dev.nitrate.tv.ui.lists.SwitchLine
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TicksLine
import dev.nitrate.tv.ui.lists.lineEdge
import dev.nitrate.tv.ui.partners.DaysLine
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import dev.nitrate.tv.ui.components.fadingEdges

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.viewmodel.ChannelsViewModel
import dev.nitrate.core.MediaServer
import dev.nitrate.core.channels.ChannelBlock
import dev.nitrate.core.channels.ChannelMix
import dev.nitrate.core.channels.ChannelSource
import dev.nitrate.core.channels.Channels
import dev.nitrate.core.channels.HouseChannel
import dev.nitrate.core.model.MediaItem
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.rows.ignoreHeldSelect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

private val ALIGN_CHOICES = listOf(0 to R.string.channel_editor_align_back_to_back, 5 to R.string.channel_editor_align_05, 15 to R.string.channel_editor_align_quarter, 30 to R.string.channel_editor_align_half, 60 to R.string.channel_editor_align_hour)

/**
 * Makes or changes a channel (admins), D-pad first: name and number, its lineup (shows, movies,
 * collections, playlists, libraries; order, shuffle), how they take turns, where programs start,
 * time slots with their own lineups, and who can watch it.
 */
@Composable
fun ChannelEditorScreen(server: MediaServer, channelId: String?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var channel by remember { mutableStateOf<HouseChannel?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var editingBlock by remember { mutableStateOf<Int?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val addSlot = remember { FocusRequester() }
    var slotRemoved by remember { mutableIntStateOf(0) }
    val couldNotLoad = stringResource(R.string.channel_editor_could_not_load)
    val couldNotSave = stringResource(R.string.channel_editor_could_not_save)
    val defaultSlotName = stringResource(R.string.channel_editor_default_slot_name)
    val users by produceState(emptyList<dev.nitrate.core.admin.UserAccount>()) { value = runCatching { server.users() }.getOrDefault(emptyList()) }
    LaunchedEffect(channelId) {
        runCatching { server.houseChannels() }
            .onSuccess { all -> channel = all.firstOrNull { it.id == channelId } ?: HouseChannel(name = "", number = Channels.nextNumber(all)) }
            .onFailure { error = it.said() ?: couldNotLoad }
    }
    fun save(startOver: Boolean) {
        val c = channel ?: return
        Channels.problem(c)?.let { p -> scope.launch { error = p.string() }; return }
        busy = true
        error = null
        scope.launch {
            runCatching { server.saveChannel(c, startOver) }.onSuccess { onDone() }.onFailure { error = it.said() ?: couldNotSave }
            busy = false
        }
    }
    val c = channel
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().ignoreHeldSelect().fadingEdges(listState), state = listState, contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(if (channelId == null) stringResource(R.string.channel_editor_new_channel) else stringResource(R.string.channel_editor_edit_channel), style = MaterialTheme.typography.headlineMedium)
        }
        if (c == null) {
            item { Text(error ?: stringResource(R.string.channel_editor_loading)) }
            return@LazyColumn
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { save(false) }, enabled = !busy, modifier = Modifier.focusRequester(first)) { Text(if (busy) stringResource(R.string.channel_editor_saving) else stringResource(R.string.channel_editor_save)) }
                if (channelId != null) QuietButton(onClick = { save(true) }, enabled = !busy) { Text(stringResource(R.string.channel_editor_save_start_over)) }
                QuietButton(onClick = onDone) { Text(stringResource(R.string.channel_editor_cancel)) }
                if (channelId != null) QuietButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.channel_editor_delete)) }
            }
        }
        error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        item { TvTextField(c.name, { channel = c.copy(name = it) }, stringResource(R.string.channel_editor_name), modifier = Modifier.width(SettingLineWidth)) }
        item {
            SettingLines {
                StepLine(stringResource(R.string.channel_editor_number), "${c.number}", stringResource(R.string.channel_editor_number_lower), stringResource(R.string.channel_editor_number_higher), Modifier.lineEdge().width(SettingLineWidth)) {
                    channel = c.copy(number = (c.number + it).coerceAtLeast(1))
                }
                MixLine(c.mix) { channel = c.copy(mix = it) }
                ChoiceLine(stringResource(R.string.channel_editor_programs_start), ALIGN_CHOICES.map { (m, label) -> m to stringResource(label) }, c.alignMinutes) { channel = c.copy(alignMinutes = it) }
                SwitchLine(stringResource(R.string.channel_editor_everyone), c.everyone) { channel = c.copy(everyone = it) }
                if (!c.everyone) TicksLine(
                    stringResource(R.string.channel_editor_who_can_watch), users.map { it.id to it.name }, c.users, stringResource(R.string.channel_editor_nobody), note = stringResource(R.string.channel_editor_admins_see_all),
                ) { id -> channel = c.copy(users = if (id in c.users) c.users - id else c.users + id) }
            }
        }
        item { Text(stringResource(R.string.channel_editor_lineup), style = MaterialTheme.typography.titleLarge) }
        item { LineupEditor(server, c.sources) { channel = c.copy(sources = it) } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.channel_editor_time_slots), style = MaterialTheme.typography.titleLarge)
                SettingLines {
                    c.blocks.forEachIndexed { i, b ->
                        PlainLine(b.name, stringResource(R.string.channel_editor_slot_value, Channels.describe(b).text(), b.sources.size), { editingBlock = i })
                    }
                    PlainLine(stringResource(R.string.channel_editor_add_slot), null, {
                        channel = c.copy(blocks = c.blocks + ChannelBlock(defaultSlotName, listOf(6), 8 * 60, 10 * 60, emptyList()))
                        editingBlock = c.blocks.size
                    }, Modifier.focusRequester(addSlot))
                }
            }
        }
    }
    LaunchedEffect(c != null) { delay(80); runCatching { first.requestFocus() } }

    val blockIndex = editingBlock
    if (c != null && blockIndex != null && blockIndex in c.blocks.indices) {
        BlockDialog(server, c.blocks[blockIndex], onChange = { b -> channel = c.copy(blocks = c.blocks.mapIndexed { j, x -> if (j == blockIndex) b else x }) }, onDone = { editingBlock = null }, onRemove = {
            editingBlock = null
            channel = c.copy(blocks = c.blocks.filterIndexed { j, _ -> j != blockIndex })
            slotRemoved += 1
        })
    }
    // A slot removed takes its line with it: focus goes to the one that adds another.
    if (slotRemoved > 0) TakeFocus(addSlot, slotRemoved)
    if (confirmDelete && c != null) {
        val focus = remember { FocusRequester() }
        TvDialog({ confirmDelete = false }) {
            Text(stringResource(R.string.channel_editor_delete_title, c.name), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.channel_editor_delete_note))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QuietButton(onClick = { confirmDelete = false }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.channel_editor_keep_it)) }
                Button(onClick = {
                    confirmDelete = false
                    scope.launch { runCatching { server.deleteChannel(c.id) }.onSuccess { onDone() }.onFailure { error = it.said() } }
                }) { Text(stringResource(R.string.channel_editor_delete)) }
            }
            TakeFocus(focus)
        }
    }
}

/** How the lineup's entries take turns. */
@Composable
private fun MixLine(mix: ChannelMix, onPick: (ChannelMix) -> Unit) =
    ChoiceLine(stringResource(R.string.channel_editor_taking_turns), ChannelMix.entries.map { it to it.label.text() }, mix, onPick = onPick)

/** A time slot: its name, days, hours, turns and lineup. */
@Composable
private fun BlockDialog(server: MediaServer, block: ChannelBlock, onChange: (ChannelBlock) -> Unit, onDone: () -> Unit, onRemove: () -> Unit) {
    val focus = remember { FocusRequester() }
    TvDialog(onDone, width = 900) {
        // A set height: TvDialog scrolls its contents, and a lazy list given endless height crashes.
        LazyColumn(Modifier.heightIn(max = 540.dp), contentPadding = PaddingValues(start = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.channel_editor_slot_title), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    Button(onClick = onDone, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.channel_editor_done)) }
                    QuietButton(onClick = onRemove) { Text(stringResource(R.string.channel_editor_remove)) }
                }
            }
            item { TvTextField(block.name, { onChange(block.copy(name = it)) }, stringResource(R.string.channel_editor_guide_name), modifier = Modifier.width(SettingLineWidth)) }
            item {
                SettingLines {
                    DaysLine(block.days, none = null) { d -> onChange(block.copy(days = if (d in block.days) block.days - d else (block.days + d).sorted())) }
                    ClockLine(stringResource(R.string.channel_editor_starts), block.startMinute, { Channels.time(it) }) { onChange(block.copy(startMinute = it)) }
                    ClockLine(stringResource(R.string.channel_editor_ends), block.endMinute, { Channels.time(it) }) { onChange(block.copy(endMinute = it)) }
                    MixLine(block.mix) { onChange(block.copy(mix = it)) }
                }
            }
            item { Text(stringResource(R.string.channel_editor_lineup), style = MaterialTheme.typography.titleMedium) }
            item { LineupEditor(server, block.sources) { onChange(block.copy(sources = it)) } }
        }
    }
    TakeFocus(focus)
}

/** A lineup: each entry a line whose panel moves, shuffles or removes it; then find shows, movies and collections, or tick whole libraries and playlists. */
@Composable
private fun LineupEditor(server: MediaServer, sources: List<ChannelSource>, onChange: (List<ChannelSource>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<MediaItem>()) }
    val add = remember { FocusRequester() }
    var removed by remember { mutableIntStateOf(0) }
    val more by produceState(emptyList<MediaItem>()) {
        value = runCatching { server.views() }.getOrDefault(emptyList()) + runCatching { server.playlists() }.getOrDefault(emptyList())
    }
    LaunchedEffect(query) {
        delay(400)
        found = runCatching { ChannelsViewModel.findSources(server, query) }.getOrDefault(emptyList()).take(12)
    }
    fun toggle(item: MediaItem) = onChange(if (sources.any { it.id == item.id }) sources.filter { it.id != item.id } else Channels.add(sources, item))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (sources.isEmpty()) Text(stringResource(R.string.channel_editor_nothing_added), color = MaterialTheme.colorScheme.onSurfaceVariant)
        SettingLines {
            sources.forEachIndexed { i, s ->
                // By its id, so its open panel moves with it.
                key(s.id) {
                    val kind = s.kind.label.text()
                    SettingLine("${i + 1}. ${s.name}", if (s.shuffle) stringResource(R.string.channel_editor_kind_shuffled, kind) else kind) { close ->
                        val first = remember { FocusRequester() }
                        SwitchLine(stringResource(R.string.channel_editor_shuffle), s.shuffle, Modifier.focusRequester(first).padding(start = 12.dp), width = 300.dp) { on -> onChange(sources.map { if (it.id == s.id) it.copy(shuffle = on) else it }) }
                        // At an end they still take focus, and do nothing, so it's never lost as the entry gets there.
                        OptionLine(stringResource(R.string.channel_editor_move_up), false) { if (i > 0) onChange(Channels.move(sources, i, -1)) }
                        OptionLine(stringResource(R.string.channel_editor_move_down), false) { if (i < sources.lastIndex) onChange(Channels.move(sources, i, 1)) }
                        OptionLine(stringResource(R.string.channel_editor_remove), false) { onChange(sources.filter { it.id != s.id }); removed += 1 }
                        PanelDone(onClose = close)
                        TakeFocus(first)
                    }
                }
            }
        }
        TvTextField(query, { query = it }, stringResource(R.string.channel_editor_find), modifier = Modifier.width(SettingLineWidth).focusRequester(add))
        SettingLines {
            found.forEach { item -> OptionLine(item.name + (item.productionYear?.let { " ($it)" } ?: ""), sources.any { it.id == item.id }, Modifier.lineEdge().width(SettingLineWidth)) { toggle(item) } }
            if (more.isNotEmpty()) TicksLine(stringResource(R.string.channel_editor_libraries_playlists), more.map { it to it.name }, more.filter { m -> sources.any { it.id == m.id } }, stringResource(R.string.channel_editor_none), onToggle = ::toggle)
        }
    }
    // An entry removed takes its line with it: focus goes to where another is found.
    if (removed > 0) TakeFocus(add, removed)
}
