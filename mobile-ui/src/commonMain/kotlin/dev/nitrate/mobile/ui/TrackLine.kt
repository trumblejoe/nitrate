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
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (s != null) {
            TrackPill("Audio", s.audioName) { picking = StreamKind.AUDIO }
            TrackPill("Subtitles", s.subtitleName) { picking = StreamKind.SUBTITLE }
        }
        if (chatFor != null) TrackPill("Chat", ChatPick.label(chatPick, threads?.groups.orEmpty(), threads?.solo.orEmpty(), offsetAt)) { choosingChat = true }
    }
    if (s != null) picking?.let { kind ->
        val audio = kind == StreamKind.AUDIO
        TrackPicker(
            if (audio) "Audio" else "Subtitles",
            if (audio) s.source.audioChoices() else s.source.subtitleChoices(),
            if (audio) s.audioIndex else s.subtitleIndex,
            onSelect = { index ->
                picking = null
                scope.launch { setup = actions.container.pickTrack(item, s, kind, index) }
            },
        ) { picking = null }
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
    if (sharing == null) androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chat") },
        text = {
            androidx.compose.foundation.lazy.LazyColumn {
                item { Text("For this playback only. Your setting: Settings, Group chat.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                item { ChatChoice("Off", "Nothing pops up; turn it on in the player any time", chosen == ChatPick.Off) { onPick(ChatPick.Off) } }
                item { ChatChoice("On", "The conversation pops up as you reach it", chosen == ChatPick.On) { onPick(ChatPick.On) } }
                if (groups == null) item { Text("Looking for earlier threads…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                groups.orEmpty().forEach { g ->
                    if (g.older.isNotEmpty()) item(key = "h-${g.groupId}") {
                        ChatHeading(group = true, "Replay an older thread with ${g.title}: its messages pop up too")
                    }
                    items(g.older.size, key = { g.older[it].id }) { i ->
                        val t = g.older[i]
                        val p = ChatPick.Replay(t.id)
                        ThreadLine(t, onFavourite) {
                            ChatChoice("Replay " + dev.nitrate.core.companion.Threads.date(t.startedMs, offsetAt(t.startedMs)), dev.nitrate.core.companion.Threads.detail(t), chosen == p) { onPick(p) }
                        }
                    }
                    if (g.canStart && g.current != null) item(key = "new-${g.groupId}") {
                        androidx.compose.material3.TextButton(onClick = { asking = g }) { Text("Start a new thread with ${g.title}") }
                    }
                }
                val mine = lists?.mine.orEmpty()
                if (mine.isNotEmpty()) item(key = "h-mine") { ChatHeading(group = false, "Your Individual chats: only you read them until you share one") }
                items(mine.size, key = { "m-" + mine[it].id }) { i ->
                    val t = mine[i]
                    val p = ChatPick.Replay(t.id)
                    val detail = dev.nitrate.core.companion.Threads.detail(t) + " · " + dev.nitrate.core.companion.Threads.sharing(t)
                    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                            if (t.current) {
                                // What's written while watching Individual goes here: nothing to replay.
                                androidx.compose.material3.ListItem(
                                    headlineContent = { Text("Now: " + dev.nitrate.core.companion.Threads.name(t, offsetAt)) },
                                    supportingContent = { Text(detail) },
                                )
                            } else {
                                ChatChoice("Replay " + dev.nitrate.core.companion.Threads.date(t.startedMs, offsetAt(t.startedMs)), detail, chosen == p) { onPick(p) }
                            }
                        }
                        androidx.compose.material3.IconButton(onClick = { choicesFor = t }) {
                            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.MoreVert, "Chat choices")
                        }
                    }
                }
                if (mine.any { it.current }) item(key = "new-solo") {
                    androidx.compose.material3.TextButton(onClick = { askingSolo = true }) { Text("Start a new Individual chat") }
                }
                val shared = lists?.sharedWithMe.orEmpty()
                if (shared.isNotEmpty()) item(key = "h-shared") { ChatHeading(group = false, "Shared with you: replay one, its messages pop up too") }
                items(shared.size, key = { "s-" + shared[it].id }) { i ->
                    val t = shared[i]
                    val p = ChatPick.Replay(t.id)
                    ThreadLine(t, onFavourite) {
                        ChatChoice("Replay " + dev.nitrate.core.companion.Threads.sharedName(t, offsetAt), dev.nitrate.core.companion.Threads.announced(t) + " · " + dev.nitrate.core.companion.Threads.detail(t), chosen == p) { onPick(p) }
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Close") } },
    )
    asking?.let { g ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Start a new thread with ${g.title}?") },
            text = { Text("Everyone's messages from now go into a new conversation. This one is kept, to replay.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { asking = null; onStart(g) }) { Text("Start it") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { asking = null }) { Text("Cancel") } },
        )
    }
    if (askingSolo) androidx.compose.material3.AlertDialog(
        onDismissRequest = { askingSolo = false },
        title = { Text("Start a new Individual chat?") },
        text = { Text("What you write from now goes into a new chat. This one is kept, to replay or share.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { askingSolo = false; onStartSolo() }) { Text("Start it") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { askingSolo = false }) { Text("Cancel") } },
    )
    // The user's own Individual chat's choices: Share… (not in easy mode), Stop sharing (when shared), Delete.
    choicesFor?.let { t ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { choicesFor = null },
            title = { Text(dev.nitrate.core.companion.Threads.name(t, offsetAt)) },
            text = {
                Column {
                    Text(dev.nitrate.core.companion.Threads.sharing(t), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!easy) androidx.compose.material3.TextButton(onClick = { choicesFor = null; sharing = t }) { Text("Share…") }
                    if (t.sharedWith.isNotEmpty()) androidx.compose.material3.TextButton(onClick = { choicesFor = null; unsharing = t }) { Text("Stop sharing") }
                    androidx.compose.material3.TextButton(onClick = { choicesFor = null; deleting = t }) { Text("Delete") }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { choicesFor = null }) { Text("Close") } },
        )
    }
    sharing?.let { t -> ShareChatDialog(t, chat, onDone = { sharing = null; scope.launch { runCatching { reload() } } }) }
    unsharing?.let { t ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { unsharing = null },
            title = { Text("Stop sharing") },
            text = {
                Column {
                    Text("They stop seeing it at once.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    t.sharedWith.forEach { share ->
                        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(share.name, Modifier.weight(1f))
                            androidx.compose.material3.TextButton(onClick = {
                                unsharing = null
                                scope.launch { runCatching { chat.unshare(t.id, listOfNotNull(share.groupId), listOfNotNull(share.userId)) }; runCatching { reload() } }
                            }) { Text("Stop") }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    unsharing = null
                    scope.launch { runCatching { chat.unshare(t.id, null, null) }; runCatching { reload() } }
                }) { Text("Stop sharing with everyone") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { unsharing = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { t ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this chat?") },
            text = { Text(if (t.sharedWith.isEmpty()) "Its messages are gone for good." else "It's gone for good, for everyone it's shared with too.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    deleting = null
                    scope.launch { runCatching { chat.delete(t.id) }; runCatching { reload() } }
                }) { Text("Delete") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

/** A list heading with its mark: the people mark for a group's threads, the check for Individual ones. */
@Composable
private fun ChatHeading(group: Boolean, text: String) {
    androidx.compose.foundation.layout.Row(Modifier.padding(top = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.material3.Icon(
            if (group) NitrateIcons.Group else androidx.compose.material.icons.Icons.Default.Check, if (group) "Group" else "Individual",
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
    var done by remember { mutableStateOf(false) }
    val already = t.sharedWith.mapNotNull { it.groupId ?: it.userId }.toSet()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (done) "Shared" else "Share this chat") },
        text = {
            if (done) {
                Text("They can replay it from this title's Chat. Stop sharing any time.")
            } else ShareChatForm(
                choices, already, groups, people, typed,
                onGroup = { id -> groups = if (id in groups) groups - id else groups + id },
                onPerson = { id -> people = if (id in people) people - id else people + id },
                onTyped = { typed = it },
            )
        },
        confirmButton = {
            if (done) androidx.compose.material3.TextButton(onClick = onDone) { Text("OK") }
            else androidx.compose.material3.TextButton(
                enabled = groups.isNotEmpty() || people.isNotEmpty() || typed.isNotBlank(),
                onClick = {
                    scope.launch {
                        // Whatever the answer, it reads "Shared": nothing says whether a typed name is an account.
                        runCatching { chat.share(t.id, groups.toList(), people.toList(), listOfNotNull(typed.trim().ifEmpty { null })) }
                        done = true
                    }
                },
            ) { Text("Share") }
        },
        dismissButton = { if (!done) androidx.compose.material3.TextButton(onClick = onDone) { Text("Cancel") } },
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
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("A live link: what you write in it later shows too.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (choices == null) Text("Looking…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!choices?.groups.isNullOrEmpty()) {
            Text("Your groups on this title", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                choices!!.groups.forEach { g -> ShareChip(g.title, group = true, on = g.id in groups, shared = g.id in already) { onGroup(g.id) } }
            }
        }
        if (!choices?.people.isNullOrEmpty()) {
            Text("People", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                choices!!.people.forEach { p -> ShareChip(p.name, group = false, on = p.id in people, shared = p.id in already) { onPerson(p.id) } }
            }
        }
        androidx.compose.material3.OutlinedTextField(
            typed, onTyped, label = { Text("Or their exact user name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text("For people not listed. Nothing here tells you whether an account exists.") },
        )
    }
}

/** A group (with the people mark) or a person to share with; one it's shared with already says so and can't be picked again. */
@Composable
private fun ShareChip(name: String, group: Boolean, on: Boolean, shared: Boolean, onToggle: () -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = on || shared, onClick = onToggle, enabled = !shared,
        label = { Text(if (shared) "$name · shared already" else name) },
        leadingIcon = if (group) ({ androidx.compose.material3.Icon(NitrateIcons.Group, "Group", Modifier.size(18.dp)) }) else null,
    )
}

@Composable
private fun ChatChoice(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.ListItem(
        modifier = Modifier.selectable(selected = selected, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick),
        leadingContent = { androidx.compose.material3.RadioButton(selected = selected, onClick = null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
    )
}

@Composable
fun TrackPill(label: String, value: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.10f)).pressable(onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = accentColor())
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Color.White)
    }
}
