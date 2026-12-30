package dev.raven.mobile.ui

import dev.raven.android.words.said
import dev.raven.android.words.text
import dev.raven.android.words.string
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import dev.raven.android.viewmodel.ChannelsViewModel
import dev.raven.core.MediaServer
import dev.raven.core.channels.ChannelBlock
import dev.raven.core.channels.ChannelGuide
import dev.raven.core.channels.ChannelMix
import dev.raven.core.channels.ChannelProgram
import dev.raven.core.channels.ChannelSource
import dev.raven.core.channels.Channels
import dev.raven.core.channels.HouseChannel
import dev.raven.core.model.MediaItem
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.channels_kind_shuffled
import dev.raven.mobile.ui.res.channels_nobody
import dev.raven.mobile.ui.res.channels_none
import dev.raven.mobile.ui.res.channels_number_higher
import dev.raven.mobile.ui.res.channels_number_lower
import dev.raven.mobile.ui.res.channels_add_slot
import dev.raven.mobile.ui.res.channels_align_back_to_back
import dev.raven.mobile.ui.res.channels_align_half
import dev.raven.mobile.ui.res.channels_align_hour
import dev.raven.mobile.ui.res.channels_align_quarter
import dev.raven.mobile.ui.res.channels_delete
import dev.raven.mobile.ui.res.channels_delete_channel
import dev.raven.mobile.ui.res.channels_delete_text
import dev.raven.mobile.ui.res.channels_delete_title
import dev.raven.mobile.ui.res.channels_done
import dev.raven.mobile.ui.res.channels_edit
import dev.raven.mobile.ui.res.channels_edit_title
import dev.raven.mobile.ui.res.channels_empty
import dev.raven.mobile.ui.res.channels_everyone
import dev.raven.mobile.ui.res.channels_find
import dev.raven.mobile.ui.res.channels_keep_it
import dev.raven.mobile.ui.res.channels_libraries_playlists
import dev.raven.mobile.ui.res.channels_lineup_empty
import dev.raven.mobile.ui.res.channels_load_failed
import dev.raven.mobile.ui.res.channels_loading
import dev.raven.mobile.ui.res.channels_move_down
import dev.raven.mobile.ui.res.channels_move_up
import dev.raven.mobile.ui.res.channels_name
import dev.raven.mobile.ui.res.channels_new
import dev.raven.mobile.ui.res.channels_new_slot_name
import dev.raven.mobile.ui.res.channels_next
import dev.raven.mobile.ui.res.channels_not_available
import dev.raven.mobile.ui.res.channels_now
import dev.raven.mobile.ui.res.channels_number
import dev.raven.mobile.ui.res.channels_off_air
import dev.raven.mobile.ui.res.channels_remove
import dev.raven.mobile.ui.res.channels_save
import dev.raven.mobile.ui.res.channels_save_failed
import dev.raven.mobile.ui.res.channels_save_start_over
import dev.raven.mobile.ui.res.channels_saving
import dev.raven.mobile.ui.res.channels_section_lineup
import dev.raven.mobile.ui.res.channels_section_slots
import dev.raven.mobile.ui.res.channels_section_start
import dev.raven.mobile.ui.res.channels_section_turns
import dev.raven.mobile.ui.res.channels_automatic
import dev.raven.mobile.ui.res.channels_automatic_changing
import dev.raven.mobile.ui.res.channels_automatic_note
import dev.raven.mobile.ui.res.channels_automatic_off_text
import dev.raven.mobile.ui.res.channels_automatic_off_title
import dev.raven.mobile.ui.res.channels_automatic_turn_off
import dev.raven.mobile.ui.res.channels_keep_them
import dev.raven.mobile.ui.res.channels_section_who
import dev.raven.mobile.ui.res.channels_keep_place
import dev.raven.mobile.ui.res.channels_later_in_playlist
import dev.raven.mobile.ui.res.channels_start_over
import dev.raven.mobile.ui.res.channels_start_over_do
import dev.raven.mobile.ui.res.channels_start_over_note
import dev.raven.mobile.ui.res.channels_start_over_note_group
import dev.raven.mobile.ui.res.channels_start_over_title
import dev.raven.mobile.ui.res.channels_start_over_which
import dev.raven.mobile.ui.res.channels_shuffle
import dev.raven.mobile.ui.res.channels_slot_ends
import dev.raven.mobile.ui.res.channels_slot_name
import dev.raven.mobile.ui.res.channels_slot_starts
import dev.raven.mobile.ui.res.channels_slot_summary
import dev.raven.mobile.ui.res.channels_slot_title
import dev.raven.mobile.ui.res.channels_title
import dev.raven.mobile.ui.res.channels_tune_in
import dev.raven.mobile.ui.res.channels_watch_from_here
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private fun clock(ms: Long) = dev.raven.mobile.platform.formatTime(ms)

private val ALIGN_CHOICES = listOf(0 to Res.string.channels_align_back_to_back, 15 to Res.string.channels_align_quarter, 30 to Res.string.channels_align_half, 60 to Res.string.channels_align_hour)

/**
 * The household's channels on the phone: each channel with what's on and what's next. Tune in
 * plays what's on from its beginning, then each next program as the last one ends; a later program can be
 * watched from there on. Every channel keeps the user's own place in its shows, film series and lists, alone and
 * with each group; "Start over" begins one again there. With a watch group chosen in the page's pill (Individual / Will), Tune in joins
 * the channel live with them, where it has got to, in a Live Group Session. Programs are shows, films and
 * franchises, never named episodes: tuning in gives each person theirs. Admins can make and change channels.
 */
@Composable
fun ChannelsScreen(actions: AppActions) {
    val vm = viewModel(key = "house-channels") { ChannelsViewModel(actions.server) }
    val state by vm.state.collectAsStateWithLifecycle()
    val account by actions.container.account.collectAsStateWithLifecycle()
    val admin = account?.isAdmin == true
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf<Pair<ChannelGuide, ChannelProgram>?>(null) }
    var turningOff by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        vm.shown()
        onPauseOrDispose {}
    }
    val groups = actions.container.partners.collectAsStateWithLifecycle().value?.groups.orEmpty()
    var viewing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val company = Channels.groupsToTuneInWith(groups).takeIf { state.withGroups }.orEmpty()
    val with = company.firstOrNull { it.id == viewing }
    LaunchedEffect(with?.id) { vm.view(with?.id) }
    var startingOver by remember { mutableStateOf(false) }
    var overAgain by remember { mutableStateOf<dev.raven.core.channels.ChannelPlace?>(null) }
    fun tuneIn(g: ChannelGuide) {
        when {
            with != null -> scope.launch { vm.say(actions.container.groupSessions.tuneIn(with.id, g.channel.id)) }
            else -> scope.launch { vm.tune(g.channel)?.let(actions::playChannel) }
        }
    }
    val guides = state.guides
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.channels_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                if (admin) OutlinedButton(onClick = { actions.nav.navigate(ChannelEditorRoute()) }) { Text(stringResource(Res.string.channels_new)) }
                if (company.isNotEmpty()) ViewingChoice(company, with) { viewing = it }
                if (state.startable.isNotEmpty()) OutlinedButton(onClick = { startingOver = true }) { Text(stringResource(Res.string.channels_start_over)) }
                // A group already watching one: straight in with them.
                state.live.forEach { s ->
                    groups.firstOrNull { it.id == s.groupId }?.let { g ->
                        Button(onClick = { actions.container.groupSessions.offer(s) }) { Text(dev.raven.core.words.words("channels_join_group", dev.raven.core.partners.Viewing.name(g), s.title).text()) }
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
                ChannelCard(g, state.nowMs, admin, onTune = { tuneIn(g) }, onEdit = { actions.nav.navigate(ChannelEditorRoute(g.channel.id)) }, onProgram = { chosen = g to it })
            }
        }
        // At the foot: for admins, and seldom.
        val automatic = state.automatic
        if (admin && automatic != null && guides != null) item {
            Column(Modifier.padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingLines { SwitchLine(stringResource(Res.string.channels_automatic), automatic) { on -> if (!state.changing) { if (on) vm.setAutomatic(true) else turningOff = true } } }
                Text(
                    stringResource(if (state.changing) Res.string.channels_automatic_changing else Res.string.channels_automatic_note),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { Spacer(Modifier.padding(bottom = NavBarClearance)) }
    }
    if (turningOff) RavenDialog(
        onDismissRequest = { turningOff = false },
        title = { Text(stringResource(Res.string.channels_automatic_off_title)) },
        text = { Text(stringResource(Res.string.channels_automatic_off_text)) },
        confirmButton = { TextButton(onClick = { turningOff = false; vm.setAutomatic(false) }) { Text(stringResource(Res.string.channels_automatic_turn_off)) } },
        dismissButton = { TextButton(onClick = { turningOff = false }) { Text(stringResource(Res.string.channels_keep_them)) } },
    )
    if (startingOver) RavenDialog(
        onDismissRequest = { startingOver = false },
        title = { Text(stringResource(Res.string.channels_start_over_which)) },
        text = {
            LazyColumn {
                items(state.startable, key = { it.channelId + it.itemId }) { p ->
                    Column(Modifier.fillMaxWidth().clickable { startingOver = false; overAgain = p }.padding(vertical = 10.dp)) {
                        Text(p.shownTitle.text(), style = MaterialTheme.typography.bodyLarge)
                        Text(p.line(vm.channelName(p)).text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { startingOver = false }) { Text(stringResource(Res.string.channels_keep_place)) } },
    )
    overAgain?.let { p ->
        RavenDialog(
            onDismissRequest = { overAgain = null },
            title = { Text(stringResource(Res.string.channels_start_over_title, p.shownTitle.text())) },
            text = {
                Text(
                    if (with == null) stringResource(Res.string.channels_start_over_note, vm.channelName(p).text())
                    else stringResource(Res.string.channels_start_over_note_group, vm.channelName(p).text(), dev.raven.core.partners.Viewing.name(with).text()),
                )
            },
            confirmButton = { TextButton(onClick = { overAgain = null; vm.startOver(p) }) { Text(stringResource(Res.string.channels_start_over_do)) } },
            dismissButton = { TextButton(onClick = { overAgain = null }) { Text(stringResource(Res.string.channels_keep_place)) } },
        )
    }
    chosen?.let { (g, p) ->
        RavenDialog(
            onDismissRequest = { chosen = null },
            title = { Text(p.shownTitle.text()) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    p.subtitle?.let { Text(it) }
                    Text("${g.channel.shownName.text()} · ${clock(p.startMs)} – ${clock(p.endMs)}" + (p.block?.let { " · $it" } ?: ""), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (p.later) Text(stringResource(Res.string.channels_later_in_playlist))
                    else if (!p.available) Text(stringResource(Res.string.channels_not_available), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                if (p.available && with == null) TextButton(onClick = {
                    chosen = null
                    scope.launch { vm.tune(g.channel, p.startMs)?.let(actions::playChannel) }
                }) { Text(stringResource(Res.string.channels_watch_from_here)) }
            },
            dismissButton = { TextButton(onClick = { chosen = null; tuneIn(g) }) { Text(stringResource(Res.string.channels_tune_in)) } },
        )
    }
}

@Composable
private fun ChannelCard(g: ChannelGuide, nowMs: Long, admin: Boolean, onTune: () -> Unit, onEdit: () -> Unit, onProgram: (ChannelProgram) -> Unit) {
    val now = Channels.onNow(g.programs, nowMs)
    val later = g.programs.filter { it.startMs > (now?.startMs ?: nowMs) }.take(4)
    Card(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).clip(RoundedCornerShape(18.dp)).pressable(onTune),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${g.channel.number}", style = MaterialTheme.typography.labelLarge, color = accentColor(), modifier = Modifier.width(36.dp))
                Text(g.channel.shownName.text(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (admin && !g.channel.personal) TextButton(onClick = onEdit) { Text(stringResource(Res.string.channels_edit)) }
            }
            if (now == null) Text(stringResource(Res.string.channels_off_air), color = MaterialTheme.colorScheme.onSurfaceVariant)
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

/** Makes or changes a channel (admins). */
@Composable
fun ChannelEditorScreen(actions: AppActions, channelId: String?) {
    val server = actions.server
    val scope = rememberCoroutineScope()
    var channel by remember { mutableStateOf<HouseChannel?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var editingBlock by remember { mutableStateOf<Int?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val users by produceState(emptyList<dev.raven.core.admin.UserAccount>()) { value = runCatching { server.users() }.getOrDefault(emptyList()) }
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
            runCatching { server.saveChannel(c, startOver) }.onSuccess { actions.nav.popBackStack() }.onFailure { error = it.said() ?: getString(Res.string.channels_save_failed) }
            busy = false
        }
    }
    val c = channel
    val newSlotName = stringResource(Res.string.channels_new_slot_name)
    Column(Modifier.fillMaxSize().fadingScroll().padding(horizontal = ScreenPadding, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (channelId == null) stringResource(Res.string.channels_new) else stringResource(Res.string.channels_edit_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (c == null) {
            if (error == null) Text(stringResource(Res.string.channels_loading))
            return@Column
        }
        OutlinedTextField(c.name, { channel = c.copy(name = it) }, label = { Text(stringResource(Res.string.channels_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        SettingLines {
            StepLine(stringResource(Res.string.channels_number), "${c.number}", stringResource(Res.string.channels_number_lower), stringResource(Res.string.channels_number_higher), canGoBack = c.number > 1) { channel = c.copy(number = (c.number + it).coerceAtLeast(1)) }
            MixLine(c.mix) { channel = c.copy(mix = it) }
            ChoiceLine(stringResource(Res.string.channels_section_start), ALIGN_CHOICES.map { (m, l) -> m to stringResource(l) }, c.alignMinutes) { channel = c.copy(alignMinutes = it) }
            SwitchLine(stringResource(Res.string.channels_everyone), c.everyone) { channel = c.copy(everyone = it) }
            // Not until the users are known: "Nobody" would be untrue.
            if (!c.everyone && users.isNotEmpty()) TicksLine(stringResource(Res.string.channels_section_who), users.map { it.id to it.name }, c.users, stringResource(Res.string.channels_nobody)) { id -> channel = c.copy(users = if (id in c.users) c.users - id else c.users + id) }
        }
        SectionTitle(stringResource(Res.string.channels_section_lineup))
        Lineup(server, c.sources) { channel = c.copy(sources = it) }
        SectionTitle(stringResource(Res.string.channels_section_slots))
        SettingLines {
            c.blocks.forEachIndexed { i, b -> PlainLine(b.name, stringResource(Res.string.channels_slot_summary, Channels.describe(b).text(), b.sources.size)) { editingBlock = i } }
            PlainLine(stringResource(Res.string.channels_add_slot), null) {
                channel = c.copy(blocks = c.blocks + ChannelBlock(newSlotName, listOf(6), 8 * 60, 10 * 60, emptyList()))
                editingBlock = c.blocks.size
            }
        }
        Button(onClick = { save(false) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) stringResource(Res.string.channels_saving) else stringResource(Res.string.channels_save)) }
        if (channelId != null) {
            OutlinedButton(onClick = { save(true) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.channels_save_start_over)) }
            TextButton(onClick = { confirmDelete = true }) { Text(stringResource(Res.string.channels_delete_channel), color = MaterialTheme.colorScheme.error) }
        }
        Spacer(Modifier.padding(bottom = 24.dp))
    }
    val i = editingBlock
    if (c != null && i != null && i in c.blocks.indices) {
        BlockSheet(server, c.blocks[i], { b -> channel = c.copy(blocks = c.blocks.mapIndexed { j, x -> if (j == i) b else x }) }, onRemove = {
            editingBlock = null
            channel = c.copy(blocks = c.blocks.filterIndexed { j, _ -> j != i })
        }) { editingBlock = null }
    }
    if (confirmDelete && c != null) RavenDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(Res.string.channels_delete_title, c.name)) },
        text = { Text(stringResource(Res.string.channels_delete_text)) },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                scope.launch { runCatching { server.deleteChannel(c.id) }.onSuccess { actions.nav.popBackStack() }.onFailure { error = it.said() } }
            }) { Text(stringResource(Res.string.channels_delete)) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(Res.string.channels_keep_it)) } },
    )
}

@Composable
private fun SectionTitle(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))

@Composable
private fun BlockSheet(server: MediaServer, block: ChannelBlock, onChange: (ChannelBlock) -> Unit, onRemove: () -> Unit, onDone: () -> Unit) {
    RavenDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(Res.string.channels_slot_title)) },
        text = {
            Column(Modifier.fadingScroll(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(block.name, { onChange(block.copy(name = it)) }, label = { Text(stringResource(Res.string.channels_slot_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                SettingLines {
                    DaysLine(block.days) { d -> onChange(block.copy(days = if (d in block.days) block.days - d else (block.days + d).sorted())) }
                    SlotTime(stringResource(Res.string.channels_slot_starts), block.startMinute) { onChange(block.copy(startMinute = it)) }
                    SlotTime(stringResource(Res.string.channels_slot_ends), block.endMinute) { onChange(block.copy(endMinute = it)) }
                    MixLine(block.mix) { onChange(block.copy(mix = it)) }
                }
                Text(stringResource(Res.string.channels_section_lineup), style = MaterialTheme.typography.titleSmall)
                Lineup(server, block.sources) { onChange(block.copy(sources = it)) }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(stringResource(Res.string.channels_done)) } },
        dismissButton = { TextButton(onClick = onRemove) { Text(stringResource(Res.string.channels_remove)) } },
    )
}

/** How the lineup's entries take turns. */
@Composable
private fun MixLine(mix: ChannelMix, onPick: (ChannelMix) -> Unit) =
    ChoiceLine(stringResource(Res.string.channels_section_turns), ChannelMix.entries.map { it to it.label.text() }, mix, onPick = onPick)

/** When a slot starts or ends, in the guide's own clock. */
@Composable
private fun SlotTime(label: String, at: Int, onChange: (Int) -> Unit) {
    val hour = at / 60
    val minute = at % 60
    ClockLine(
        label, Channels.time(at), (0..23).map { it to Channels.time(it * 60) }, hour,
        (listOf(0, 15, 30, 45) + minute).distinct().sorted().map { it to ":" + it.toString().padStart(2, '0') }, minute,
        onHour = { onChange(it * 60 + minute) }, onMinute = { onChange(hour * 60 + it) },
    )
}

/** A lineup: each entry a line whose sheet moves, shuffles or removes it; then find things to add, or tick whole libraries and playlists. */
@Composable
private fun Lineup(server: MediaServer, sources: List<ChannelSource>, onChange: (List<ChannelSource>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<MediaItem>()) }
    val more by produceState(emptyList<MediaItem>()) {
        value = runCatching { server.views() }.getOrDefault(emptyList()) + runCatching { server.playlists() }.getOrDefault(emptyList())
    }
    LaunchedEffect(query) {
        delay(400)
        found = runCatching { ChannelsViewModel.findSources(server, query) }.getOrDefault(emptyList()).take(12)
    }
    fun toggle(item: MediaItem) = onChange(if (sources.any { it.id == item.id }) sources.filter { it.id != item.id } else Channels.add(sources, item))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (sources.isEmpty()) Text(stringResource(Res.string.channels_lineup_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SettingLines {
            sources.forEachIndexed { i, s ->
                // By its id, so its open sheet stays with it as it moves.
                key(s.id) {
                    val kind = s.kind.label.text()
                    SettingLine("${i + 1}. ${s.name}", if (s.shuffle) stringResource(Res.string.channels_kind_shuffled, kind) else kind) { close ->
                        SwitchLine(stringResource(Res.string.channels_shuffle), s.shuffle) { on -> onChange(sources.map { if (it.id == s.id) it.copy(shuffle = on) else it }) }
                        ActionLine(stringResource(Res.string.channels_move_up), enabled = i > 0) { onChange(Channels.move(sources, i, -1)) }
                        ActionLine(stringResource(Res.string.channels_move_down), enabled = i < sources.lastIndex) { onChange(Channels.move(sources, i, 1)) }
                        ActionLine(stringResource(Res.string.channels_remove)) { close(); onChange(sources.filter { it.id != s.id }) }
                        PanelDone(close)
                    }
                }
            }
        }
        OutlinedTextField(query, { query = it }, label = { Text(stringResource(Res.string.channels_find)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        SettingLines {
            found.forEach { item -> TickLine(item.name + (item.productionYear?.let { " ($it)" } ?: ""), sources.any { it.id == item.id }) { toggle(item) } }
            if (more.isNotEmpty()) TicksLine(stringResource(Res.string.channels_libraries_playlists), more.map { it to it.name }, more.filter { m -> sources.any { it.id == m.id } }, stringResource(Res.string.channels_none), onToggle = ::toggle)
        }
    }
}
