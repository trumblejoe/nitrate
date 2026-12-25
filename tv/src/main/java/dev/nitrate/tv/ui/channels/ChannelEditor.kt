package dev.nitrate.tv.ui.channels

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.android.words.string
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.components.fadingEdges

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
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
 * time slots with their own lineups, and who can watch it. A new one can follow a playlist or show at
 * broadcast pace instead: just that and its start year.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChannelEditorScreen(server: MediaServer, channelId: String?, container: dev.nitrate.android.AppContainer? = null, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var channel by remember { mutableStateOf<HouseChannel?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var editingBlock by remember { mutableStateOf<Int?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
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
            runCatching { server.saveChannel(c, startOver).also { container?.playlists?.channelsChanged(it.id) } }.onSuccess { onDone() }.onFailure { error = it.said() ?: couldNotSave }
            busy = false
        }
    }
    val c = channel
    val broadcasts = container?.companion?.collectAsState()?.value?.features?.contains(dev.nitrate.core.channels.BroadcastChannel.FEATURE) == true
    val thisYear = dev.nitrate.core.effects.Day.fromEpochDay(container?.playlists?.today() ?: 0).year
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
                if (channelId != null && !c.isBroadcast) OutlinedButton(onClick = { save(true) }, enabled = !busy) { Text(stringResource(R.string.channel_editor_save_start_over)) }
                OutlinedButton(onClick = onDone) { Text(stringResource(R.string.channel_editor_cancel)) }
                if (channelId != null) OutlinedButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.channel_editor_delete)) }
            }
        }
        error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TvTextField(c.name, { channel = c.copy(name = it) }, stringResource(R.string.channel_editor_name), modifier = Modifier.width(420.dp))
                OutlinedButton(onClick = { channel = c.copy(number = (c.number - 1).coerceAtLeast(1)) }) { Text("−") }
                Text(stringResource(R.string.channel_editor_number, c.number), style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { channel = c.copy(number = c.number + 1) }) { Text("+") }
            }
        }
        // What kind it is, chosen as it's made.
        if (channelId == null && broadcasts) item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!c.isBroadcast, { channel = c.copy(startYear = null) }) { Text(stringResource(R.string.channel_editor_kind_ordinary)) }
                FilterChip(c.isBroadcast, { if (!c.isBroadcast) channel = c.copy(startYear = thisYear, blocks = emptyList(), sources = c.sources.filter { it.kind in Channels.BROADCAST_SOURCES }.take(1)) }) { Text(stringResource(R.string.channel_editor_kind_broadcast)) }
            }
        }
        item { Text(stringResource(if (c.isBroadcast) R.string.channel_editor_follows else R.string.channel_editor_lineup), style = MaterialTheme.typography.titleLarge) }
        item { LineupEditor(server, c.sources, one = c.isBroadcast) { s -> channel = c.copy(sources = if (c.isBroadcast) s.takeLast(1) else s) } }
        c.startYear?.let { y -> item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { StartYear(container, c.sources.singleOrNull(), y, { channel = c.copy(startYear = it) }, {}, fresh = channelId == null) } } }
        if (!c.isBroadcast) item {
            Text(stringResource(R.string.channel_editor_taking_turns), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChannelMix.entries.forEach { m -> FilterChip(c.mix == m, { channel = c.copy(mix = m) }) { Text(m.label.text()) } }
            }
        }
        if (!c.isBroadcast) item {
            Text(stringResource(R.string.channel_editor_programs_start), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ALIGN_CHOICES.forEach { (m, label) -> FilterChip(c.alignMinutes == m, { channel = c.copy(alignMinutes = m) }) { Text(stringResource(label)) } }
            }
        }
        if (!c.isBroadcast) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.channel_editor_time_slots), style = MaterialTheme.typography.titleLarge)
                c.blocks.forEachIndexed { i, b ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.channel_editor_slot_line, b.name, Channels.describe(b).text(), b.sources.size), modifier = Modifier.width(620.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        OutlinedButton(onClick = { editingBlock = i }) { Text(stringResource(R.string.channel_editor_edit)) }
                        OutlinedButton(onClick = { channel = c.copy(blocks = c.blocks.filterIndexed { j, _ -> j != i }) }) { Text(stringResource(R.string.channel_editor_remove)) }
                    }
                }
                OutlinedButton(onClick = {
                    channel = c.copy(blocks = c.blocks + ChannelBlock(defaultSlotName, listOf(6), 8 * 60, 10 * 60, emptyList()))
                    editingBlock = c.blocks.size
                }) { Text(stringResource(R.string.channel_editor_add_slot)) }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.channel_editor_who_can_watch), style = MaterialTheme.typography.titleLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(c.everyone, { channel = c.copy(everyone = !c.everyone) }) { Text(stringResource(R.string.channel_editor_everyone)) }
                    if (!c.everyone) users.forEach { u ->
                        val on = u.id in c.users
                        FilterChip(on, { channel = c.copy(users = if (on) c.users - u.id else c.users + u.id) }) { Text(u.name) }
                    }
                }
                if (!c.everyone) Text(stringResource(R.string.channel_editor_admins_see_all), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    LaunchedEffect(c != null) { delay(80); runCatching { first.requestFocus() } }

    val blockIndex = editingBlock
    if (c != null && blockIndex != null && blockIndex in c.blocks.indices) {
        BlockDialog(server, c.blocks[blockIndex], onChange = { b -> channel = c.copy(blocks = c.blocks.mapIndexed { j, x -> if (j == blockIndex) b else x }) }, onDone = { editingBlock = null })
    }
    if (confirmDelete && c != null) {
        val focus = remember { FocusRequester() }
        TvDialog({ confirmDelete = false }) {
            Text(stringResource(R.string.channel_editor_delete_title, c.name), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.channel_editor_delete_note))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { confirmDelete = false }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.channel_editor_keep_it)) }
                Button(onClick = {
                    confirmDelete = false
                    scope.launch { runCatching { server.deleteChannel(c.id); container?.playlists?.channelsChanged(c.id) }.onSuccess { onDone() }.onFailure { error = it.said() } }
                }) { Text(stringResource(R.string.channel_editor_delete)) }
            }
            TakeFocus(focus)
        }
    }
}

/** A time slot: its name, days, hours, lineup and turns. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BlockDialog(server: MediaServer, block: ChannelBlock, onChange: (ChannelBlock) -> Unit, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    TvDialog(onDone, width = 1000) {
        // A set height: TvDialog scrolls its contents, and a lazy list given endless height crashes.
        LazyColumn(Modifier.heightIn(max = 540.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.channel_editor_slot_title), style = MaterialTheme.typography.headlineSmall)
                    Button(onClick = onDone, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.channel_editor_done)) }
                }
            }
            item { TvTextField(block.name, { onChange(block.copy(name = it)) }, stringResource(R.string.channel_editor_guide_name)) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0..6).forEach { d ->
                        val on = d in block.days
                        FilterChip(on, { onChange(block.copy(days = if (on) block.days - d else (block.days + d).sorted())) }) { Text(Channels.dayName(d).text()) }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.channel_editor_starts), modifier = Modifier.width(80.dp))
                    OutlinedButton(onClick = { onChange(block.copy(startMinute = (block.startMinute + 1410) % 1440)) }) { Text("−30m") }
                    Text(Channels.time(block.startMinute), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(80.dp))
                    OutlinedButton(onClick = { onChange(block.copy(startMinute = (block.startMinute + 30) % 1440)) }) { Text("+30m") }
                    Text(stringResource(R.string.channel_editor_ends), modifier = Modifier.padding(start = 24.dp).width(60.dp))
                    OutlinedButton(onClick = { onChange(block.copy(endMinute = (block.endMinute + 1410) % 1440)) }) { Text("−30m") }
                    Text(Channels.time(block.endMinute), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(80.dp))
                    OutlinedButton(onClick = { onChange(block.copy(endMinute = (block.endMinute + 30) % 1440)) }) { Text("+30m") }
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChannelMix.entries.forEach { m -> FilterChip(block.mix == m, { onChange(block.copy(mix = m)) }) { Text(m.label.text()) } }
                }
            }
            item { LineupEditor(server, block.sources) { onChange(block.copy(sources = it)) } }
        }
    }
    TakeFocus(focus)
}

/** A lineup: each entry with move, shuffle and remove; then find shows, movies and collections, or pick a library or playlist. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineupEditor(server: MediaServer, sources: List<ChannelSource>, one: Boolean = false, onChange: (List<ChannelSource>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<MediaItem>()) }
    val more by produceState(emptyList<MediaItem>()) {
        value = runCatching { server.views() }.getOrDefault(emptyList()) + runCatching { server.playlists() }.getOrDefault(emptyList())
    }
    LaunchedEffect(query) {
        delay(400)
        found = runCatching { ChannelsViewModel.findSources(server, query) }.getOrDefault(emptyList()).take(12)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (sources.isEmpty()) Text(stringResource(R.string.channel_editor_nothing_added), color = MaterialTheme.colorScheme.onSurfaceVariant)
        sources.forEachIndexed { i, s ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}. ${s.name}", modifier = Modifier.width(340.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.kind.label.text(), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(100.dp))
                if (!one) OutlinedButton(onClick = { onChange(Channels.move(sources, i, -1)) }, enabled = i > 0) { Text("▲") }
                if (!one) OutlinedButton(onClick = { onChange(Channels.move(sources, i, 1)) }, enabled = i < sources.lastIndex) { Text("▼") }
                if (!one) FilterChip(s.shuffle, { onChange(sources.mapIndexed { j, x -> if (j == i) x.copy(shuffle = !x.shuffle) else x }) }) { Text(stringResource(R.string.channel_editor_shuffle)) }
                OutlinedButton(onClick = { onChange(sources.filterIndexed { j, _ -> j != i }) }) { Text(stringResource(R.string.channel_editor_remove)) }
            }
        }
        TvTextField(query, { query = it }, stringResource(R.string.channel_editor_find), modifier = Modifier.width(620.dp))
        if (found.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            found.filter { !one || dev.nitrate.core.channels.SourceKind.forItem(it) in Channels.BROADCAST_SOURCES }.forEach { item -> FilterChip(sources.any { it.id == item.id }, { onChange(Channels.add(sources, item)) }) { Text("+ ${item.name}" + (item.productionYear?.let { " ($it)" } ?: "")) } }
        }
        if (more.isNotEmpty()) {
            Text(stringResource(R.string.channel_editor_libraries_playlists), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                more.filter { !one || dev.nitrate.core.channels.SourceKind.forItem(it) in Channels.BROADCAST_SOURCES }.forEach { item -> FilterChip(sources.any { it.id == item.id }, { onChange(Channels.add(sources, item)) }) { Text("+ ${item.name}") } }
            }
        }
    }
}
