package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.android.words.string
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nitrate.android.viewmodel.ChannelsViewModel
import dev.nitrate.core.MediaServer
import dev.nitrate.core.channels.ChannelBlock
import dev.nitrate.core.channels.ChannelGuide
import dev.nitrate.core.channels.ChannelMix
import dev.nitrate.core.channels.ChannelProgram
import dev.nitrate.core.channels.ChannelSource
import dev.nitrate.core.channels.Channels
import dev.nitrate.core.channels.HouseChannel
import dev.nitrate.core.model.MediaItem
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.channels_add_slot
import dev.nitrate.mobile.ui.res.channels_align_back_to_back
import dev.nitrate.mobile.ui.res.channels_align_half
import dev.nitrate.mobile.ui.res.channels_align_hour
import dev.nitrate.mobile.ui.res.channels_align_quarter
import dev.nitrate.mobile.ui.res.channels_delete
import dev.nitrate.mobile.ui.res.channels_delete_channel
import dev.nitrate.mobile.ui.res.channels_delete_text
import dev.nitrate.mobile.ui.res.channels_delete_title
import dev.nitrate.mobile.ui.res.channels_done
import dev.nitrate.mobile.ui.res.channels_edit
import dev.nitrate.mobile.ui.res.channels_edit_title
import dev.nitrate.mobile.ui.res.channels_empty
import dev.nitrate.mobile.ui.res.channels_everyone
import dev.nitrate.mobile.ui.res.channels_find
import dev.nitrate.mobile.ui.res.channels_keep_it
import dev.nitrate.mobile.ui.res.channels_kind_broadcast
import dev.nitrate.mobile.ui.res.channels_kind_ordinary
import dev.nitrate.mobile.ui.res.channels_libraries_playlists
import dev.nitrate.mobile.ui.res.channels_lineup_empty
import dev.nitrate.mobile.ui.res.channels_load_failed
import dev.nitrate.mobile.ui.res.channels_loading
import dev.nitrate.mobile.ui.res.channels_move_down
import dev.nitrate.mobile.ui.res.channels_move_up
import dev.nitrate.mobile.ui.res.channels_name
import dev.nitrate.mobile.ui.res.channels_new
import dev.nitrate.mobile.ui.res.channels_new_slot_name
import dev.nitrate.mobile.ui.res.channels_next
import dev.nitrate.mobile.ui.res.channels_not_available
import dev.nitrate.mobile.ui.res.channels_now
import dev.nitrate.mobile.ui.res.channels_number
import dev.nitrate.mobile.ui.res.channels_off_air
import dev.nitrate.mobile.ui.res.channels_remove
import dev.nitrate.mobile.ui.res.channels_remove_source
import dev.nitrate.mobile.ui.res.channels_save
import dev.nitrate.mobile.ui.res.channels_save_failed
import dev.nitrate.mobile.ui.res.channels_save_start_over
import dev.nitrate.mobile.ui.res.channels_saving
import dev.nitrate.mobile.ui.res.channels_section_follows
import dev.nitrate.mobile.ui.res.channels_section_lineup
import dev.nitrate.mobile.ui.res.channels_section_slots
import dev.nitrate.mobile.ui.res.channels_section_start
import dev.nitrate.mobile.ui.res.channels_section_turns
import dev.nitrate.mobile.ui.res.channels_section_who
import dev.nitrate.mobile.ui.res.channels_shuffle
import dev.nitrate.mobile.ui.res.channels_slot_ends
import dev.nitrate.mobile.ui.res.channels_slot_name
import dev.nitrate.mobile.ui.res.channels_slot_starts
import dev.nitrate.mobile.ui.res.channels_slot_summary
import dev.nitrate.mobile.ui.res.channels_slot_title
import dev.nitrate.mobile.ui.res.channels_title
import dev.nitrate.mobile.ui.res.channels_tune_in
import dev.nitrate.mobile.ui.res.channels_watch_from_here
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private fun clock(ms: Long) = dev.nitrate.mobile.platform.formatTime(ms)

private val ALIGN_CHOICES = listOf(0 to Res.string.channels_align_back_to_back, 15 to Res.string.channels_align_quarter, 30 to Res.string.channels_align_half, 60 to Res.string.channels_align_hour)

/**
 * The household's channels on the phone: each channel with what's on and what's next. Tune in
 * plays what's on from its beginning, then the channel in order; a later program can be watched
 * from there on. With a watch group chosen in the page's pill (Individual / Will), Tune in joins
 * the channel live with them, where it has got to, in a Group Watch Session. A channel at broadcast pace opens its page instead: everyone has their own place in it.
 * Admins can make and change channels.
 */
@Composable
fun ChannelsScreen(actions: AppActions) {
    val vm = viewModel(key = "house-channels") { ChannelsViewModel(actions.server) }
    val state by vm.state.collectAsStateWithLifecycle()
    val account by actions.container.account.collectAsStateWithLifecycle()
    val admin = account?.isAdmin == true
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf<Pair<ChannelGuide, ChannelProgram>?>(null) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        vm.shown()
        onPauseOrDispose {}
    }
    val reader = dev.nitrate.android.playlists.followPauses(actions.container.playlists)
    val groups = actions.container.partners.collectAsStateWithLifecycle().value?.groups.orEmpty()
    var viewing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val company = Channels.groupsToTuneInWith(groups).takeIf { state.withGroups }.orEmpty()
    val with = company.firstOrNull { it.id == viewing }
    fun tuneIn(g: ChannelGuide) {
        when {
            g.channel.isBroadcast -> actions.nav.navigate(PlaylistRoute(g.channel.id))
            with != null -> scope.launch { vm.say(actions.container.groupSessions.tuneIn(with.id, g.channel.id)) }
            else -> scope.launch { vm.tune(g.channel)?.let(actions::playQueue) }
        }
    }
    val guides = state.guides
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.channels_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                if (admin) OutlinedButton(onClick = { actions.nav.navigate(ChannelEditorRoute()) }) { Text(stringResource(Res.string.channels_new)) }
                if (company.isNotEmpty()) ViewingChoice(company, with) { viewing = it }
                // A group already watching one: straight in with them.
                state.live.forEach { s ->
                    groups.firstOrNull { it.id == s.groupId }?.let { g ->
                        Button(onClick = { actions.container.groupSessions.offer(s) }) { Text(dev.nitrate.core.words.words("channels_join_group", dev.nitrate.core.partners.Viewing.name(g), s.title).text()) }
                    }
                }
                state.message?.let { Text(it, color = accentColor()) }
            }
        }
        when {
            guides == null -> item { Text(stringResource(Res.string.channels_loading), Modifier.padding(horizontal = ScreenPadding)) }
            guides.isEmpty() -> item {
                Text(
                    state.error ?: stringResource(Res.string.channels_empty),
                    Modifier.padding(horizontal = ScreenPadding), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> items(guides, key = { it.channel.id }) { g ->
                ChannelCard(g, state.nowMs, admin, onTune = { tuneIn(g) }, onEdit = { actions.nav.navigate(ChannelEditorRoute(g.channel.id)) }, offAir = reader.channelLine(g.channel.id)?.text(), onProgram = { if (g.channel.isBroadcast) tuneIn(g) else chosen = g to it })
            }
        }
        item { Spacer(Modifier.padding(bottom = NavBarClearance)) }
    }
    chosen?.let { (g, p) ->
        NitrateDialog(
            onDismissRequest = { chosen = null },
            title = { Text(p.shownTitle.text()) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    p.subtitle?.let { Text(it) }
                    Text("${g.channel.name} · ${clock(p.startMs)} – ${clock(p.endMs)}" + (p.block?.let { " · $it" } ?: ""), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!p.available) Text(stringResource(Res.string.channels_not_available), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                if (p.available && with == null) TextButton(onClick = {
                    chosen = null
                    actions.playQueue(g.programs.filter { it.startMs >= p.startMs && it.available }.map { it.itemId })
                }) { Text(stringResource(Res.string.channels_watch_from_here)) }
            },
            dismissButton = { TextButton(onClick = { chosen = null; tuneIn(g) }) { Text(stringResource(Res.string.channels_tune_in)) } },
        )
    }
}

@Composable
private fun ChannelCard(g: ChannelGuide, nowMs: Long, admin: Boolean, onTune: () -> Unit, onEdit: () -> Unit, offAir: String?, onProgram: (ChannelProgram) -> Unit) {
    val now = Channels.onNow(g.programs, nowMs)
    val later = g.programs.filter { it.startMs > (now?.startMs ?: nowMs) }.take(4)
    Card(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).clip(RoundedCornerShape(18.dp)).pressable(onTune),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${g.channel.number}", style = MaterialTheme.typography.labelLarge, color = accentColor(), modifier = Modifier.width(36.dp))
                Text(g.channel.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (admin) TextButton(onClick = onEdit) { Text(stringResource(Res.string.channels_edit)) }
            }
            // Nothing in the next hours: a channel at broadcast pace says when its next title comes round.
            if (now == null) Text(offAir ?: stringResource(Res.string.channels_off_air), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else {
                val on = now.isOn(nowMs)
                Text(if (on) stringResource(Res.string.channels_now, now.shownTitle.text()) else stringResource(Res.string.channels_next, clock(now.startMs), now.shownTitle.text()), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                now.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (on) LinearProgressIndicator(
                    progress = { ((nowMs - now.startMs).toFloat() / (now.endMs - now.startMs).coerceAtLeast(1)).coerceIn(0f, 1f) },
                    color = accentColor(), modifier = Modifier.fillMaxWidth(),
                )
            }
            later.forEach { p ->
                Row(Modifier.fillMaxWidth().clickable { onProgram(p) }.padding(vertical = 4.dp)) {
                    Text(clock(p.startMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp))
                    Text(p.shownTitle.text() + (p.subtitle?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (p.available) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Makes or changes a channel (admins). A new one can follow a playlist or show at broadcast pace instead: just that and its start year. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChannelEditorScreen(actions: AppActions, channelId: String?) {
    val server = actions.server
    val scope = rememberCoroutineScope()
    var channel by remember { mutableStateOf<HouseChannel?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var editingBlock by remember { mutableStateOf<Int?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val users by produceState(emptyList<dev.nitrate.core.admin.UserAccount>()) { value = runCatching { server.users() }.getOrDefault(emptyList()) }
    LaunchedEffect(channelId) {
        runCatching { server.houseChannels() }
            .onSuccess { all -> channel = all.firstOrNull { it.id == channelId } ?: HouseChannel(number = Channels.nextNumber(all)) }
            .onFailure { error = it.said() ?: getString(Res.string.channels_load_failed) }
    }
    fun save(startOver: Boolean) {
        val c = channel ?: return
        Channels.problem(c)?.let { p -> scope.launch { error = p.string() }; return }
        busy = true
        error = null
        scope.launch {
            runCatching { server.saveChannel(c, startOver).also { actions.container.playlists.channelsChanged(it.id) } }.onSuccess { actions.nav.popBackStack() }.onFailure { error = it.said() ?: getString(Res.string.channels_save_failed) }
            busy = false
        }
    }
    val c = channel
    val companion by actions.container.companion.collectAsStateWithLifecycle()
    val broadcasts = companion?.features?.contains(dev.nitrate.core.channels.BroadcastChannel.FEATURE) == true
    val newSlotName = stringResource(Res.string.channels_new_slot_name)
    Column(Modifier.fillMaxSize().fadingScroll().padding(horizontal = ScreenPadding, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (channelId == null) stringResource(Res.string.channels_new) else stringResource(Res.string.channels_edit_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (c == null) {
            if (error == null) Text(stringResource(Res.string.channels_loading))
            return@Column
        }
        OutlinedTextField(c.name, { channel = c.copy(name = it) }, label = { Text(stringResource(Res.string.channels_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { channel = c.copy(number = (c.number - 1).coerceAtLeast(1)) }) { Text("−") }
            Text(stringResource(Res.string.channels_number, c.number), style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = { channel = c.copy(number = c.number + 1) }) { Text("+") }
        }
        // What kind it is, chosen as it's made.
        if (channelId == null && broadcasts) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(!c.isBroadcast, { channel = c.copy(startYear = null) }, label = { Text(stringResource(Res.string.channels_kind_ordinary)) })
            FilterChip(c.isBroadcast, {
                val year = dev.nitrate.core.effects.Day.fromEpochDay(actions.container.playlists.today()).year
                if (!c.isBroadcast) channel = c.copy(startYear = year, blocks = emptyList(), sources = c.sources.filter { it.kind in Channels.BROADCAST_SOURCES }.take(1))
            }, label = { Text(stringResource(Res.string.channels_kind_broadcast)) })
        }
        SectionTitle(stringResource(if (c.isBroadcast) Res.string.channels_section_follows else Res.string.channels_section_lineup))
        Lineup(server, c.sources, one = c.isBroadcast) { s -> channel = c.copy(sources = if (c.isBroadcast) s.takeLast(1) else s) }
        c.startYear?.let { y -> StartYear(actions.container, c.sources.singleOrNull(), y, { channel = c.copy(startYear = it) }, {}, fresh = channelId == null) }
        if (!c.isBroadcast) {
        SectionTitle(stringResource(Res.string.channels_section_turns))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ChannelMix.entries.forEach { m -> FilterChip(c.mix == m, { channel = c.copy(mix = m) }, label = { Text(m.label.text()) }) } }
        SectionTitle(stringResource(Res.string.channels_section_start))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ALIGN_CHOICES.forEach { (m, l) -> FilterChip(c.alignMinutes == m, { channel = c.copy(alignMinutes = m) }, label = { Text(stringResource(l)) }) } }
        SectionTitle(stringResource(Res.string.channels_section_slots))
        c.blocks.forEachIndexed { i, b ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(b.name, style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(Res.string.channels_slot_summary, Channels.describe(b).text(), b.sources.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { editingBlock = i }) { Text(stringResource(Res.string.channels_edit)) }
                TextButton(onClick = { channel = c.copy(blocks = c.blocks.filterIndexed { j, _ -> j != i }) }) { Text(stringResource(Res.string.channels_remove)) }
            }
        }
        OutlinedButton(onClick = {
            channel = c.copy(blocks = c.blocks + ChannelBlock(newSlotName, listOf(6), 8 * 60, 10 * 60, emptyList()))
            editingBlock = c.blocks.size
        }) { Text(stringResource(Res.string.channels_add_slot)) }
        }
        SectionTitle(stringResource(Res.string.channels_section_who))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(c.everyone, { channel = c.copy(everyone = !c.everyone) }, label = { Text(stringResource(Res.string.channels_everyone)) })
            if (!c.everyone) users.forEach { u ->
                val on = u.id in c.users
                FilterChip(on, { channel = c.copy(users = if (on) c.users - u.id else c.users + u.id) }, label = { Text(u.name) })
            }
        }
        Button(onClick = { save(false) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) stringResource(Res.string.channels_saving) else stringResource(Res.string.channels_save)) }
        if (channelId != null) {
            if (!c.isBroadcast) OutlinedButton(onClick = { save(true) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.channels_save_start_over)) }
            TextButton(onClick = { confirmDelete = true }) { Text(stringResource(Res.string.channels_delete_channel), color = MaterialTheme.colorScheme.error) }
        }
        Spacer(Modifier.padding(bottom = 24.dp))
    }
    val i = editingBlock
    if (c != null && i != null && i in c.blocks.indices) {
        BlockSheet(server, c.blocks[i], { b -> channel = c.copy(blocks = c.blocks.mapIndexed { j, x -> if (j == i) b else x }) }) { editingBlock = null }
    }
    if (confirmDelete && c != null) NitrateDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(Res.string.channels_delete_title, c.name)) },
        text = { Text(stringResource(Res.string.channels_delete_text)) },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                scope.launch { runCatching { server.deleteChannel(c.id); actions.container.playlists.channelsChanged(c.id) }.onSuccess { actions.nav.popBackStack() }.onFailure { error = it.said() } }
            }) { Text(stringResource(Res.string.channels_delete)) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(Res.string.channels_keep_it)) } },
    )
}

@Composable
private fun SectionTitle(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BlockSheet(server: MediaServer, block: ChannelBlock, onChange: (ChannelBlock) -> Unit, onDone: () -> Unit) {
    NitrateDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(Res.string.channels_slot_title)) },
        text = {
            Column(Modifier.fadingScroll(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(block.name, { onChange(block.copy(name = it)) }, label = { Text(stringResource(Res.string.channels_slot_name)) }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (0..6).forEach { d ->
                        val on = d in block.days
                        FilterChip(on, { onChange(block.copy(days = if (on) block.days - d else (block.days + d).sorted())) }, label = { Text(Channels.dayName(d).text()) })
                    }
                }
                TimeStepper(stringResource(Res.string.channels_slot_starts), block.startMinute) { onChange(block.copy(startMinute = it)) }
                TimeStepper(stringResource(Res.string.channels_slot_ends), block.endMinute) { onChange(block.copy(endMinute = it)) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { ChannelMix.entries.forEach { m -> FilterChip(block.mix == m, { onChange(block.copy(mix = m)) }, label = { Text(m.label.text()) }) } }
                Lineup(server, block.sources) { onChange(block.copy(sources = it)) }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(stringResource(Res.string.channels_done)) } },
    )
}

@Composable
private fun TimeStepper(label: String, minute: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, modifier = Modifier.width(56.dp))
        OutlinedButton(onClick = { onChange((minute + 1410) % 1440) }) { Text("−30m") }
        Text(Channels.time(minute), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(56.dp))
        OutlinedButton(onClick = { onChange((minute + 30) % 1440) }) { Text("+30m") }
    }
}

/** A lineup: entries with move, shuffle and remove; find things to add, or pick a library or playlist. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Lineup(server: MediaServer, sources: List<ChannelSource>, one: Boolean = false, onChange: (List<ChannelSource>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<MediaItem>()) }
    val more by produceState(emptyList<MediaItem>()) {
        value = runCatching { server.views() }.getOrDefault(emptyList()) + runCatching { server.playlists() }.getOrDefault(emptyList())
    }
    LaunchedEffect(query) {
        delay(400)
        found = runCatching { ChannelsViewModel.findSources(server, query) }.getOrDefault(emptyList()).take(12)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (sources.isEmpty()) Text(stringResource(Res.string.channels_lineup_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        sources.forEachIndexed { i, s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${i + 1}. ${s.name}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(s.kind.label.text(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // Compact: the title keeps the room. Shuffle is a state (chosen or not), the rest one-tap icons.
                if (!one) androidx.compose.material3.FilterChip(s.shuffle, { onChange(sources.mapIndexed { j, x -> if (j == i) x.copy(shuffle = !x.shuffle) else x }) }, label = { Text(stringResource(Res.string.channels_shuffle)) })
                if (!one) androidx.compose.material3.IconButton(onClick = { onChange(Channels.move(sources, i, -1)) }, enabled = i > 0, modifier = Modifier.size(40.dp)) {
                    androidx.compose.material3.Icon(Icons.Default.KeyboardArrowUp, stringResource(Res.string.channels_move_up, s.name))
                }
                if (!one) androidx.compose.material3.IconButton(onClick = { onChange(Channels.move(sources, i, 1)) }, enabled = i < sources.lastIndex, modifier = Modifier.size(40.dp)) {
                    androidx.compose.material3.Icon(Icons.Default.KeyboardArrowDown, stringResource(Res.string.channels_move_down, s.name))
                }
                androidx.compose.material3.IconButton(onClick = { onChange(sources.filterIndexed { j, _ -> j != i }) }, modifier = Modifier.size(40.dp)) {
                    androidx.compose.material3.Icon(Icons.Default.Close, stringResource(Res.string.channels_remove_source, s.name))
                }
            }
        }
        OutlinedTextField(query, { query = it }, label = { Text(stringResource(Res.string.channels_find)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (found.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            found.filter { !one || dev.nitrate.core.channels.SourceKind.forItem(it) in Channels.BROADCAST_SOURCES }.forEach { item -> FilterChip(sources.any { it.id == item.id }, { onChange(Channels.add(sources, item)) }, label = { Text(item.name + (item.productionYear?.let { " ($it)" } ?: "")) }) }
        }
        if (more.isNotEmpty()) {
            Text(stringResource(Res.string.channels_libraries_playlists), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                more.filter { !one || dev.nitrate.core.channels.SourceKind.forItem(it) in Channels.BROADCAST_SOURCES }.forEach { item -> FilterChip(sources.any { it.id == item.id }, { onChange(Channels.add(sources, item)) }, label = { Text(item.name) }) }
            }
        }
    }
}
