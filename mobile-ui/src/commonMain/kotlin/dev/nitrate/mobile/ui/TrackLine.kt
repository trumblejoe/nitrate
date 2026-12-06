package dev.nitrate.mobile.ui

import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import dev.nitrate.android.playback.ChatChoices
import dev.nitrate.core.companion.ChatPick
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.playback.TrackSetup
import dev.nitrate.core.playback.audioChoices
import dev.nitrate.core.playback.subtitleChoices
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.track_line_applies_everywhere
import dev.nitrate.mobile.ui.res.track_line_audio
import dev.nitrate.mobile.ui.res.track_line_chat
import dev.nitrate.mobile.ui.res.track_line_chat_choices
import dev.nitrate.mobile.ui.res.track_line_chat_off
import dev.nitrate.mobile.ui.res.track_line_chat_on
import dev.nitrate.mobile.ui.res.track_line_delete
import dev.nitrate.mobile.ui.res.track_line_delete_thread
import dev.nitrate.mobile.ui.res.track_line_group
import dev.nitrate.mobile.ui.res.track_line_groups
import dev.nitrate.mobile.ui.res.track_line_how_you_watch
import dev.nitrate.mobile.ui.res.track_line_how_you_watch_title
import dev.nitrate.mobile.ui.res.track_line_individual
import dev.nitrate.mobile.ui.res.track_line_loading
import dev.nitrate.mobile.ui.res.track_line_new_thread
import dev.nitrate.mobile.ui.res.track_line_not_set
import dev.nitrate.mobile.ui.res.track_line_people
import dev.nitrate.mobile.ui.res.track_line_recommended
import dev.nitrate.mobile.ui.res.track_line_share
import dev.nitrate.mobile.ui.res.track_line_share_more
import dev.nitrate.mobile.ui.res.track_line_start
import dev.nitrate.mobile.ui.res.track_line_start_group_thread
import dev.nitrate.mobile.ui.res.track_line_start_individual_thread
import dev.nitrate.mobile.ui.res.track_line_stop
import dev.nitrate.mobile.ui.res.track_line_stop_all
import dev.nitrate.mobile.ui.res.track_line_stop_sharing
import dev.nitrate.mobile.ui.res.track_line_subtitles
import dev.nitrate.mobile.ui.res.track_line_user_name
import org.jetbrains.compose.resources.stringResource

/**
 * "Audio: Japanese · 5.1" and "Subtitles: English": what [item] will start with (the pick for its
 * show or itself, else the server's picks), each opening the player's track list. A pick is
 * remembered like one made while playing, so Play and the next episode follow it.
 */
@Composable
fun TrackLine(actions: AppActions, item: MediaItem, modifier: Modifier = Modifier, chat: dev.nitrate.android.playback.DetailsChat? = null) {
    val scope = rememberCoroutineScope()
    var setup by remember(item.id) { mutableStateOf<TrackSetup?>(null) }
    LaunchedEffect(item.id) { setup = runCatching { actions.container.trackSetup(item) }.getOrNull() }
    val s = setup?.takeIf { it.hasChoices }
    // Chat (a title in one of the user's watch groups): Off, On or an older thread replayed too, for the playback Play starts here only.
    val chatFor = item.takeIf { it.isPlayable && chat?.choosable?.invoke(it) == true }
    val picks by dev.nitrate.android.playback.ChatChoices.picks.collectAsState()
    // Until picked here, the user's own setting (Settings, Group chat).
    val chatDefault = ChatPick.default(chat?.chatOn?.invoke(LocalDisplayPrefs.current) ?: true)
    val chatPick = chatFor?.let { picks[it.id] } ?: chatDefault
    var threads by remember(chatFor?.id) { mutableStateOf<dev.nitrate.core.companion.ChatLists?>(null) }
    val offsetAt = { ms: Long -> (dev.nitrate.mobile.platform.timeZoneOffsetMsAt(ms) / 60_000).toInt() }
    if (s == null && chatFor == null) return
    var picking by remember { mutableStateOf<StreamKind?>(null) }
    var choosingChat by remember { mutableStateOf(false) }
    var choosingWay by remember { mutableStateOf(false) }
    val easy = LocalDisplayPrefs.current.easyMode
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // How you watch this show, where it offers a real choice of sound (one way for every episode).
        if (s != null && s.ways.isNotEmpty()) {
            TrackPill(stringResource(Res.string.track_line_how_you_watch), s.way?.let { s.describe(it) } ?: stringResource(Res.string.track_line_not_set)) { choosingWay = true }
        }
        // Easy mode keeps the way of watching and drops the per-episode track pills.
        if (s != null && !(easy && s.ways.isNotEmpty())) {
            TrackPill(stringResource(Res.string.track_line_audio), s.audioName) { picking = StreamKind.AUDIO }
            TrackPill(stringResource(Res.string.track_line_subtitles), s.subtitleName) { picking = StreamKind.SUBTITLE }
        }
        if (chatFor != null) TrackPill(stringResource(Res.string.track_line_chat), ChatPick.label(chatPick, threads?.groups.orEmpty(), threads?.solo.orEmpty(), offsetAt)) { choosingChat = true }
    }
    val canRemove = actions.container.account.collectAsState().value?.isAdmin == true &&
        actions.container.companionOffers(dev.nitrate.core.diagnostics.TrackFixes.FEATURE) && !LocalDisplayPrefs.current.easyMode
    if (s != null) picking?.let { kind ->
        val audio = kind == StreamKind.AUDIO
        TrackPicker(
            if (audio) stringResource(Res.string.track_line_audio) else stringResource(Res.string.track_line_subtitles),
            if (audio) s.audioChoices() else s.subtitleChoices(),
            if (audio) s.audioIndex else s.subtitleIndex,
            onSelect = { index ->
                picking = null
                scope.launch { setup = actions.container.pickTrack(item, s, kind, index) }
            },
            // Admins (not in easy mode) can remove a track Nitrate made from here.
            onRemove = if (audio || !canRemove) null else ({ choice ->
                picking = null
                scope.launch { setup = runCatching { actions.container.removeMadeTrack(item, s, choice) }.getOrNull() ?: s }
            }),
        ) { picking = null }
    }
    if (choosingWay && s != null) {
        WayOfWatchingSheet(item, s, onChoose = { way ->
            choosingWay = false
            scope.launch { setup = runCatching { actions.container.chooseWay(item, s, way) }.getOrNull() ?: s }
        }) { choosingWay = false }
    }
    if (choosingChat && chatFor != null && chat != null) {
        LaunchedEffect(chatFor.id) { if (threads == null) threads = chat.threads(chatFor) }
        ChatPicker(
            chatPick, threads, offsetAt, chat, easy = LocalDisplayPrefs.current.easyMode,
            reload = { threads = chat.threads(chatFor) },
            onPick = { p -> ChatChoices.choose(chatFor.id, p); choosingChat = false },
            onFavourite = { t -> scope.launch { runCatching { chat.favourite(chatFor, t.id, !t.favourite) }.onSuccess { threads = chat.threads(chatFor) } } },
            onStart = { g -> scope.launch { runCatching { chat.startThread(chatFor, g.groupId) }.onSuccess { threads = chat.threads(chatFor) } } },
            onStartSolo = { scope.launch { runCatching { chat.startSolo(chatFor) }.onSuccess { threads = chat.threads(chatFor) } } },
        ) { choosingChat = false }
    }
}

/**
 * The details page's Chat choice: Off, On, or an older thread replayed too (each with a heart; null:
 * still looking for them), the group's creator's Start a new thread (asked first), and with
 * Individual chat the user's own threads (the check; Share…, Stop sharing, Delete; no Share in easy
 * mode) and those shared with them ("Will's chat · 2026/11/28", to replay).
 */
@Composable
private fun ChatPicker(
    chosen: ChatPick,
    lists: dev.nitrate.core.companion.ChatLists?,
    offsetAt: (Long) -> Int,
    chat: dev.nitrate.android.playback.DetailsChat,
    easy: Boolean,
    reload: suspend () -> Unit,
    onPick: (ChatPick) -> Unit,
    onFavourite: (dev.nitrate.core.companion.ChatThread) -> Unit,
    onStart: (dev.nitrate.core.companion.ThreadGroup) -> Unit,
    onStartSolo: () -> Unit,
    onDismiss: () -> Unit,
) {
    var asking by remember { mutableStateOf<dev.nitrate.core.companion.ThreadGroup?>(null) }
    var askingSolo by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf<dev.nitrate.core.companion.ChatThread?>(null) }
    var unsharing by remember { mutableStateOf<dev.nitrate.core.companion.ChatThread?>(null) }
    var deleting by remember { mutableStateOf<dev.nitrate.core.companion.ChatThread?>(null) }
    var choicesFor by remember { mutableStateOf<dev.nitrate.core.companion.ChatThread?>(null) }
    val scope = rememberCoroutineScope()
    val groups = lists?.groups
    // Share… takes the list's place (one dialog at a time: its name field needs the keyboard).
    if (sharing == null) NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.track_line_chat)) },
        text = {
            androidx.compose.foundation.lazy.LazyColumn {
                item { ChatChoice(stringResource(Res.string.track_line_chat_off), null, chosen == ChatPick.Off) { onPick(ChatPick.Off) } }
                item { ChatChoice(stringResource(Res.string.track_line_chat_on), null, chosen == ChatPick.On) { onPick(ChatPick.On) } }
                if (groups == null) item { Text(stringResource(Res.string.track_line_loading), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                groups.orEmpty().forEach { g ->
                    if (g.older.isNotEmpty() || g.canStart) item(key = "h-${g.groupId}") {
                        ChatHeading(group = true, if (groups.orEmpty().size > 1) dev.nitrate.core.partners.Viewing.GROUP + " · " + g.title else dev.nitrate.core.partners.Viewing.GROUP)
                    }
                    items(g.older.size, key = { g.older[it].id }) { i ->
                        val t = g.older[i]
                        val p = ChatPick.Replay(t.id)
                        ThreadLine(t, onFavourite) {
                            ChatChoice(dev.nitrate.core.companion.Threads.listed(t, offsetAt), dev.nitrate.core.companion.Threads.detail(t), chosen == p) { onPick(p) }
                        }
                    }
                    if (g.canStart && g.current != null) item(key = "new-${g.groupId}") {
                        androidx.compose.material3.TextButton(onClick = { asking = g }) { Text(stringResource(Res.string.track_line_new_thread)) }
                    }
                }
                val mine = lists?.mine.orEmpty()
                if (mine.isNotEmpty()) item(key = "h-mine") { ChatHeading(group = false, dev.nitrate.core.partners.Viewing.INDIVIDUAL) }
                items(mine.size, key = { "m-" + mine[it].id }) { i ->
                    val t = mine[i]
                    val p = ChatPick.Replay(t.id)
                    val detail = dev.nitrate.core.companion.Threads.detail(t) + (if (t.sharedWith.isEmpty()) "" else " · " + dev.nitrate.core.companion.Threads.sharing(t))
                    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                            if (t.current) {
                                // What's written while watching Individual goes here: nothing to replay.
                                androidx.compose.material3.ListItem(
                                    // An empty slot the radio's size keeps its words in line with the others.
                                    leadingContent = { androidx.compose.foundation.layout.Spacer(Modifier.size(24.dp)) },
                                    headlineContent = { Text(dev.nitrate.core.companion.Threads.listed(t, offsetAt)) },
                                    supportingContent = { Text(detail) },
                                )
                            } else {
                                ChatChoice(dev.nitrate.core.companion.Threads.listed(t, offsetAt), detail, chosen == p) { onPick(p) }
                            }
                        }
                        androidx.compose.material3.IconButton(onClick = { choicesFor = t }) {
                            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.MoreVert, stringResource(Res.string.track_line_chat_choices))
                        }
                    }
                }
                if (mine.any { it.current }) item(key = "new-solo") {
                    androidx.compose.material3.TextButton(onClick = { askingSolo = true }) { Text(stringResource(Res.string.track_line_new_thread)) }
                }
                val shared = lists?.sharedWithMe.orEmpty()
                if (shared.isNotEmpty()) item(key = "h-shared") { ChatHeading(group = false, dev.nitrate.core.companion.Threads.SHARED) }
                items(shared.size, key = { "s-" + shared[it].id }) { i ->
                    val t = shared[i]
                    val p = ChatPick.Replay(t.id)
                    ThreadLine(t, onFavourite) {
                        ChatChoice(dev.nitrate.core.companion.Threads.listed(t, offsetAt), dev.nitrate.core.companion.Threads.detail(t), chosen == p) { onPick(p) }
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
    asking?.let { g ->
        NitrateDialog(
            onDismissRequest = { asking = null },
            title = { Text(stringResource(Res.string.track_line_start_group_thread)) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { asking = null; onStart(g) }) { Text(stringResource(Res.string.track_line_start)) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { asking = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    if (askingSolo) NitrateDialog(
        onDismissRequest = { askingSolo = false },
        title = { Text(stringResource(Res.string.track_line_start_individual_thread)) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { askingSolo = false; onStartSolo() }) { Text(stringResource(Res.string.track_line_start)) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { askingSolo = false }) { Text(stringResource(Res.string.cancel)) } },
    )
    // The user's own Individual chat's choices: Share… (not in easy mode), Stop sharing (when shared), Delete.
    choicesFor?.let { t ->
        NitrateDialog(
            onDismissRequest = { choicesFor = null },
            title = { Text(dev.nitrate.core.companion.Threads.listed(t, offsetAt)) },
            text = {
                Column {
                    if (!easy) androidx.compose.material3.TextButton(onClick = { choicesFor = null; sharing = t }) { Text(stringResource(Res.string.track_line_share_more)) }
                    if (t.sharedWith.isNotEmpty()) androidx.compose.material3.TextButton(onClick = { choicesFor = null; unsharing = t }) { Text(stringResource(Res.string.track_line_stop_sharing)) }
                    androidx.compose.material3.TextButton(onClick = { choicesFor = null; deleting = t }) { Text(stringResource(Res.string.track_line_delete)) }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { choicesFor = null }) { Text(stringResource(Res.string.close)) } },
        )
    }
    sharing?.let { t -> ShareChatDialog(t, chat, onDone = { sharing = null; scope.launch { runCatching { reload() } } }) }
    unsharing?.let { t ->
        NitrateDialog(
            onDismissRequest = { unsharing = null },
            title = { Text(stringResource(Res.string.track_line_stop_sharing)) },
            text = {
                Column {
                    t.sharedWith.forEach { share ->
                        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(share.name, Modifier.weight(1f))
                            androidx.compose.material3.TextButton(onClick = {
                                unsharing = null
                                scope.launch { runCatching { chat.unshare(t.id, listOfNotNull(share.groupId), listOfNotNull(share.userId)) }; runCatching { reload() } }
                            }) { Text(stringResource(Res.string.track_line_stop)) }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    unsharing = null
                    scope.launch { runCatching { chat.unshare(t.id, null, null) }; runCatching { reload() } }
                }) { Text(stringResource(Res.string.track_line_stop_all)) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { unsharing = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    deleting?.let { t ->
        NitrateDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(Res.string.track_line_delete_thread)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    deleting = null
                    scope.launch { runCatching { chat.delete(t.id) }; runCatching { reload() } }
                }) { Text(stringResource(Res.string.track_line_delete)) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { deleting = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

/**
 * "How you watch <show>": each way it offers in plain words ("Japanese sound, English subtitles"),
 * the current one marked, the household's recommended one labelled "Recommended" for everyone.
 * Never shows an episode's name: the show's (or film's) own name only.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun WayOfWatchingSheet(item: MediaItem, setup: TrackSetup, onChoose: (dev.nitrate.core.playback.WayOfWatching) -> Unit, onDismiss: () -> Unit) {
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.track_line_how_you_watch_title, item.seriesName ?: item.name), style = MaterialTheme.typography.titleLarge)
            setup.ways.forEach { way ->
                val chosen = way == setup.way
                val recommended = way == setup.recommended.way
                androidx.compose.material3.ListItem(
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .selectable(selected = chosen, role = androidx.compose.ui.semantics.Role.RadioButton) { onChoose(way) },
                    colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = if (chosen) accentColor().copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f)),
                    leadingContent = { androidx.compose.material3.RadioButton(selected = chosen, onClick = null) },
                    headlineContent = { Text(way.label) },
                    supportingContent = { Text(setup.describe(way) + if (recommended) " · " + stringResource(Res.string.track_line_recommended) else "") },
                )
            }
            Text(stringResource(Res.string.track_line_applies_everywhere), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A list heading with its mark: the people mark for a group's threads, the check for Individual ones. */
@Composable
private fun ChatHeading(group: Boolean, text: String) {
    androidx.compose.foundation.layout.Row(Modifier.padding(top = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.material3.Icon(
            if (group) NitrateIcons.Group else androidx.compose.material.icons.Icons.Default.Check, if (group) stringResource(Res.string.track_line_group) else stringResource(Res.string.track_line_individual),
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp),
        )
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A thread's line with its heart (a favourite is never deleted by the server's time rules). */
@Composable
private fun ThreadLine(t: dev.nitrate.core.companion.ChatThread, onFavourite: (dev.nitrate.core.companion.ChatThread) -> Unit, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { content() }
        androidx.compose.material3.IconButton(onClick = { onFavourite(t) }) {
            androidx.compose.material3.Icon(
                if (t.favourite) androidx.compose.material.icons.Icons.Filled.Favorite else androidx.compose.material.icons.Icons.Filled.FavoriteBorder,
                dev.nitrate.core.companion.Threads.heart(t),
                tint = if (t.favourite) accentColor() else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Share… an Individual thread: the user's groups on its title and the people they can see (never
 * private accounts), or a typed name. A live link: what they write in it later shows too. The answer
 * is always "Shared", whether a typed name is an account or not.
 */
@Composable
private fun ShareChatDialog(t: dev.nitrate.core.companion.ChatThread, chat: dev.nitrate.android.playback.DetailsChat, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var choices by remember(t.id) { mutableStateOf<dev.nitrate.core.companion.ShareChoices?>(null) }
    LaunchedEffect(t.id) { choices = runCatching { chat.shareChoices(t.id) }.getOrNull() ?: dev.nitrate.core.companion.ShareChoices(emptyList(), emptyList()) }
    var groups by remember { mutableStateOf(emptySet<String>()) }
    var people by remember { mutableStateOf(emptySet<String>()) }
    var typed by remember { mutableStateOf("") }
    val already = t.sharedWith.mapNotNull { it.groupId ?: it.userId }.toSet()
    NitrateDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(Res.string.track_line_share)) },
        text = {
            ShareChatForm(
                choices, already, groups, people, typed,
                onGroup = { id -> groups = if (id in groups) groups - id else groups + id },
                onPerson = { id -> people = if (id in people) people - id else people + id },
                onTyped = { typed = it },
            )
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                enabled = groups.isNotEmpty() || people.isNotEmpty() || typed.isNotBlank(),
                onClick = {
                    scope.launch {
                        // Whatever the answer, it closes the same way: nothing says whether a typed name is an account.
                        runCatching { chat.share(t.id, groups.toList(), people.toList(), listOfNotNull(typed.trim().ifEmpty { null })) }
                        onDone()
                    }
                },
            ) { Text(stringResource(Res.string.track_line_share)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDone) { Text(stringResource(Res.string.cancel)) } },
    )
}

/**
 * Share…'s choices: the user's groups on the title (the people mark) and the people they can see,
 * as chips ("· shared already" where it is), and a typed name ([choices] null: still looking).
 */
@Composable
fun ShareChatForm(
    choices: dev.nitrate.core.companion.ShareChoices?,
    already: Set<String>,
    groups: Set<String>,
    people: Set<String>,
    typed: String,
    onGroup: (String) -> Unit,
    onPerson: (String) -> Unit,
    onTyped: (String) -> Unit,
) {
    Column(Modifier.fadingScroll(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (choices == null) Text(stringResource(Res.string.track_line_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!choices?.groups.isNullOrEmpty()) {
            Text(stringResource(Res.string.track_line_groups), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                choices!!.groups.forEach { g -> ShareChip(g.title, group = true, on = g.id in groups, shared = g.id in already) { onGroup(g.id) } }
            }
        }
        if (!choices?.people.isNullOrEmpty()) {
            Text(stringResource(Res.string.track_line_people), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                choices!!.people.forEach { p -> ShareChip(p.name, group = false, on = p.id in people, shared = p.id in already) { onPerson(p.id) } }
            }
        }
        androidx.compose.material3.OutlinedTextField(
            typed, onTyped, label = { Text(stringResource(Res.string.track_line_user_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A group (with the people mark) or a person to share with; one it's shared with already says so and can't be picked again. */
@Composable
private fun ShareChip(name: String, group: Boolean, on: Boolean, shared: Boolean, onToggle: () -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = on || shared, onClick = onToggle, enabled = !shared,
        label = { Text(name) },
        leadingIcon = if (group) ({ androidx.compose.material3.Icon(NitrateIcons.Group, stringResource(Res.string.track_line_group), Modifier.size(18.dp)) }) else null,
    )
}

@Composable
private fun ChatChoice(title: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.ListItem(
        modifier = Modifier.selectable(selected = selected, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick),
        leadingContent = { androidx.compose.material3.RadioButton(selected = selected, onClick = null) },
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
    )
}

@Composable
fun TrackPill(label: String, value: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.10f)).pressable(onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = accentTextColor())
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Color.White)
    }
}
