package dev.raven.mobile.ui

import dev.raven.android.words.said
import dev.raven.core.words.code
import dev.raven.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.text.style.TextOverflow
import dev.raven.core.companion.ConversationLine
import dev.raven.core.companion.TimelineNote
import dev.raven.core.companion.Emojis
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.raven.core.companion.ChatKind
import dev.raven.core.companion.Notes
import dev.raven.core.companion.QuickPicks
import dev.raven.core.companion.TimelineChat
import dev.raven.core.model.MediaItem
import dev.raven.core.model.formatClock
import dev.raven.core.partners.WatchCompany
import dev.raven.core.partners.WithChip
import dev.raven.mobile.platform.timeZoneOffsetMsAt
import kotlinx.coroutines.launch
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.group_sheet_back
import dev.raven.mobile.ui.res.group_sheet_chat_off
import dev.raven.mobile.ui.res.group_sheet_done
import dev.raven.mobile.ui.res.group_sheet_end_session
import dev.raven.mobile.ui.res.group_sheet_here
import dev.raven.mobile.ui.res.group_sheet_leave_session
import dev.raven.mobile.ui.res.group_sheet_message
import dev.raven.mobile.ui.res.group_sheet_no_messages
import dev.raven.mobile.ui.res.group_sheet_nobody_here
import dev.raven.mobile.ui.res.group_sheet_same_room
import dev.raven.mobile.ui.res.group_sheet_send
import dev.raven.mobile.ui.res.group_sheet_chat_options
import dev.raven.mobile.ui.res.group_sheet_close_chat
import dev.raven.mobile.ui.res.group_page_replying_to
import dev.raven.mobile.ui.res.group_page_stop_replying
import dev.raven.mobile.ui.res.group_sheet_send_failed
import dev.raven.mobile.ui.res.group_sheet_show_missed
import dev.raven.mobile.ui.res.group_sheet_start_session
import dev.raven.mobile.ui.res.group_sheet_turn_off
import dev.raven.mobile.ui.res.group_sheet_turn_on
import dev.raven.mobile.ui.res.group_sheet_who_is_here
import dev.raven.mobile.ui.res.group_sheet_with
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.getString

/** The group panel wired to the app (see [GroupSheet]). */
@Composable
fun PlayerGroupSheet(
    actions: AppActions,
    company: WatchCompany?,
    chip: WithChip,
    item: MediaItem?,
    positionMs: () -> Long,
    onDismiss: () -> Unit,
) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    GroupSheet(
        chip = chip,
        problem = problem,
        // A Live Group Session of the group it counts for, from where this player is now.
        onStartSession = if (container.sessionsAvailable() && chip.group != null) ({
            scope.launch { problem = item?.let { container.startWatchingNow(it, chip.group, positionMs()) } }
        }) else null,
        onLeaveSession = { container.groupSessions.leave(); onDismiss() },
        onEndSession = { container.groupSessions.end(); onDismiss() },
        onSameRoom = { group, ids -> company?.sameRoom(group, ids) },
        onDismiss = onDismiss,
    )
}

private enum class GroupPage { MAIN, ROOM }

/**
 * The group panel as a sheet (the player's group button opens it): the top line says what this play
 * is for ("Group · Tommy & Suzy", "Individual": chosen before playing, locked while it plays) or "In a
 * Live Group Session with Tommy"; "Watching in the same room" (Group); then "Start a Live Group Session" (in one: leave
 * it, or end it for everyone when the user started it). The chat is the Chat button's ([PlayerChatPane]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupSheet(
    chip: WithChip,
    problem: String? = null,
    /** Starts a Live Group Session (null: the server has none, or no group to start it for). */
    onStartSession: (() -> Unit)? = {},
    onLeaveSession: () -> Unit = {},
    onEndSession: () -> Unit = {},
    onSameRoom: (groupId: String, present: List<String>) -> Unit = { _, _ -> },
    onDismiss: () -> Unit,
    initialPage: String? = null,
) {
    var page by remember { mutableStateOf(initialPage?.let { GroupPage.valueOf(it) } ?: GroupPage.MAIN) }
    val back = { page = GroupPage.MAIN }
    RavenSheet(onDismissRequest = onDismiss) {
        // A page's system Back goes back one step; on the first page it closes the sheet.
        dev.raven.mobile.platform.PlatformBackHandler(enabled = page != GroupPage.MAIN) { back() }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (page) {
                GroupPage.MAIN -> GroupMain(chip, problem, onStartSession, onLeaveSession, onEndSession) { page = it }
                GroupPage.ROOM -> chip.group?.let { g -> RoomPicker(chip, g, onDone = { ids -> onSameRoom(g.id, ids); page = GroupPage.MAIN }, onBack = back) }
            }
        }
    }
}

@Composable
private fun GroupMain(
    chip: WithChip,
    problem: String?,
    onStartSession: (() -> Unit)?,
    onLeaveSession: () -> Unit,
    onEndSession: () -> Unit,
    go: (GroupPage) -> Unit,
) {
    // What this play is for: chosen before it started (the page's pill, the card), so only said here.
    Text(chip.label.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    // In a session the title already says who's in it ("In a Live Group Session with Will").
    if (!chip.inSession || chip.session.isEmpty()) Text(chip.who.text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (chip.inSession) {
        Action(stringResource(Res.string.group_sheet_leave_session), null, onClick = onLeaveSession)
        if (chip.startedByMe) Action(stringResource(Res.string.group_sheet_end_session), null, onClick = onEndSession)
    } else if (onStartSession != null && chip.group != null) {
        Action(
            stringResource(Res.string.group_sheet_start_session),
            stringResource(Res.string.group_sheet_with, WithChip.nameOf(chip.group!!).text()),
            onClick = onStartSession,
        )
    }
    // Who's here with you (Group only): it counts in the group for them too.
    if (!chip.inSession && chip.group != null) Action(
        stringResource(Res.string.group_sheet_same_room),
        if (chip.roomNames.isEmpty()) null else stringResource(Res.string.group_sheet_here, WithChip.and(chip.roomNames)),
    ) { go(GroupPage.ROOM) }
    problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}

/**
 * The player's chat left open as it moved on to the next episode (Up Next, Still watching, the
 * queue): the next player opens with it too, once, within a few minutes. In memory only.
 */
internal object ChatKeptOpen {
    private var open = false
    private var atMs = 0L

    fun left(open: Boolean) {
        this.open = open
        atMs = dev.raven.android.nowMs()
    }

    fun take(): Boolean {
        val kept = open && dev.raven.android.nowMs() - atMs < 5 * 60_000L
        open = false
        return kept
    }
}

/** The title's quick replies (the usual ones until its own are worked out: an episode's show is asked for once). */
@Composable
internal fun rememberPicks(actions: AppActions, item: MediaItem?): QuickPicks {
    val container = actions.container
    // Keyed whole, so a new title never shows the one before's.
    val picks by key(item?.id) {
        produceState(remember { container.quickPicksReady(item) }) {
            if (item != null) container.quickPicksFlow(item).collect { value = it }
        }
    }
    return picks
}

/**
 * The player's whole chat, in [PlayerLayout]'s pane: on phones and tablets as [glass] over the
 * picture's right side (held upright, under the picture), opened with [ChatCorner]'s Show all; in
 * Windows beside or under the picture. Its close button (or Back) closes it. See [Conversation].
 */
@Composable
fun PlayerChatPane(
    actions: AppActions,
    chip: WithChip?,
    item: MediaItem?,
    chat: TimelineChat,
    chatTitle: String?,
    positionMs: () -> Long,
    glass: Boolean = false,
    onClose: () -> Unit,
) {
    val container = actions.container
    val picks = rememberPicks(actions, item)
    // The title's artwork behind it and its colour through it; people's own pictures.
    val art = remember(item?.id) { dev.raven.showviews.chatArtUrl(container.server, item) }
    val today = remember { "${dev.raven.android.nowMs() / 86_400_000}" }
    androidx.compose.runtime.CompositionLocalProvider(dev.raven.showviews.LocalFaceUrl provides { id -> container.server.userImageUrl(id, today) }) { ChatPane(
        chat = chat,
        art = art,
        people = chip?.group?.others.orEmpty().map { dev.raven.core.partners.SessionPerson(it.id, it.name) },
        who = WithChip.chatWho(chip, chatTitle).text(),
        positionMs = positionMs,
        picks = picks,
        onSaid = { container.replySent(it, picks) },
        onTurn = { on -> turnGroupChat(actions, chat, on, positionMs()) },
        reactions = container.companionOffers("notereactions"),
        replies = container.companionOffers("notereplies"),
        onClose = onClose,
        glass = glass,
    ) }
}

/** The chat as a pane (see [PlayerChatPane]). */
@Composable
fun ChatPane(
    chat: TimelineChat,
    who: String?,
    positionMs: () -> Long = { 0L },
    picks: QuickPicks = QuickPicks.PLAIN,
    onTurn: (Boolean) -> Unit = {},
    reactions: Boolean = false,
    replies: Boolean = false,
    onClose: () -> Unit,
    /** Opens with a list showing (screenshots). */
    showList: ChatList? = null,
    /** The device's offset from UTC (minutes) at a moment, for a replay's date. */
    offsetAt: (Long) -> Int = { (timeZoneOffsetMsAt(it) / 60_000).toInt() },
    /** The title's artwork, behind the top of it. */
    art: String? = null,
    /** Who it's with, for the faces beside its name (none given: whoever has written). */
    people: List<dev.raven.core.partners.SessionPerson> = emptyList(),
    /** A message went out (the most used replies are counted). */
    onSaid: suspend (String) -> Unit = {},
    /** Over the picture, which shows through: no artwork or backdrop of its own. */
    glass: Boolean = false,
) = AlwaysDark {
    val tint by dev.raven.mobile.platform.rememberArtworkColor(art)
    val said by chat.history.collectAsState()
    val colours = remember(people, said) { dev.raven.showviews.coloursFor(people.map { it.name } + said.map { it.userName }) }
    // Dark like the player it's part of, on a light theme too.
    val backdrop: @Composable (@Composable () -> Unit) -> Unit = { inside ->
        if (glass) Box { inside() }
        else TintedBackdrop(tint, Modifier) {
            dev.raven.showviews.ChatArt(art, Modifier.fillMaxWidth().height(200.dp))
            inside()
        }
    }
    backdrop {
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground, dev.raven.showviews.LocalPeopleColours provides colours) { Column(
        Modifier.fillMaxSize().padding(horizontal = 14.dp).padding(top = 6.dp, bottom = 10.dp).imePadding(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Conversation(chat, who, positionMs, picks, offsetAt, onTurn, showList, reactions, replies, onClose, people, onSaid)
    } }
    }
}

/**
 * Which conversation (with the options, Turn off and Show what I missed, and in a pane its close
 * button); what was said up to here as bubbles (a tap offers the quick reactions and Reply,
 * [MessageChoices]; a reaction's chip leaves or takes back the user's own); "Replying to" while
 * answering; the message box with its emojis and replies.
 */
@Composable
private fun ColumnScope.Conversation(
    chat: TimelineChat,
    who: String?,
    positionMs: () -> Long,
    picks: QuickPicks,
    offsetAt: (Long) -> Int,
    onTurn: (Boolean) -> Unit,
    showList: ChatList?,
    reactions: Boolean,
    replies: Boolean,
    onClose: () -> Unit,
    people: List<dev.raven.core.partners.SessionPerson>,
    onSaid: suspend (String) -> Unit,
) {
    val on by chat.on.collectAsState()
    val unread by chat.unread.collectAsState()
    val history by chat.history.collectAsState()
    val missed by chat.missed.collectAsState()
    val replaying by chat.replaying.collectAsState()
    val threads by chat.threads.collectAsState()
    val solo by chat.solo.collectAsState()
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    var sendProblem by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(showList) }
    var options by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf<ConversationLine.Message?>(null) }
    var replying by remember { mutableStateOf<TimelineNote?>(null) }
    val answerable = chat.answerable
    val canChoose = answerable && (reactions || replies)
    val list = rememberLazyListState()
    LaunchedEffect(Unit) { chat.opened() }
    // Open: what pops up meanwhile is seen.
    LaunchedEffect(unread) { if (unread > 0) chat.read() }
    LaunchedEffect(history.size) { if (history.isNotEmpty()) list.animateScrollToItem(history.size - 1) }
    fun send(text: String, kind: ChatKind) {
        val answering = replying.takeIf { kind == ChatKind.TEXT }
        scope.launch {
            chat.send(text, kind, positionMs(), answering)
                .onSuccess { if (kind == ChatKind.TEXT) { draft = ""; replying = null; onSaid(text) }; sendProblem = null }
                .onFailure { sendProblem = it.said() ?: getString(Res.string.group_sheet_send_failed) }
        }
    }
    fun react(note: TimelineNote, emoji: String, add: Boolean) {
        scope.launch { chat.react(note, emoji, add).onFailure { sendProblem = it.said() ?: getString(Res.string.group_sheet_send_failed) } }
    }
    // Which conversation this is (chosen before playing), its options, and close.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val faces = people.ifEmpty { history.filter { !chat.line(it).mine }.map { dev.raven.core.partners.SessionPerson(it.userId, it.userName) }.distinctBy { it.id } }
        val pictures = dev.raven.showviews.LocalFaceUrl.current
        if (on && faces.isNotEmpty()) dev.raven.showviews.Faces(faces, { pictures(it.id) }, 34.dp, Modifier.padding(end = 10.dp), most = 3)
        Text(
            if (on) dev.raven.core.companion.Threads.line(replaying, threads, who, solo, offsetAt).text() else stringResource(Res.string.group_sheet_chat_off),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (on) Box {
            IconButton(onClick = { options = true }) { Icon(Icons.Default.MoreVert, stringResource(Res.string.group_sheet_chat_options)) }
            DropdownMenu(expanded = options, onDismissRequest = { options = false }) {
                if (missed.isNotEmpty()) DropdownMenuItem(
                    text = { Text(stringResource(Res.string.group_sheet_show_missed, missed.size)) },
                    onClick = { options = false; chat.showMissed() },
                )
                DropdownMenuItem(text = { Text(stringResource(Res.string.group_sheet_turn_off)) }, onClick = { options = false; onTurn(false) })
            }
        }
        IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(Res.string.group_sheet_close_chat)) }
    }
    if (!on) {
        androidx.compose.material3.Button(onClick = { onTurn(true) }) { Text(stringResource(Res.string.group_sheet_turn_on)) }
        return
    }
    // The emojis or the replies take the messages' place.
    if (picking == ChatList.EMOJIS) EmojiList(Emojis.groupsFor(picks, chat.inSession), Modifier.weight(1f)) { emoji -> send(emoji, ChatKind.REACTION); picking = null }
    else if (picking == ChatList.REPLIES) ReplyList(picks.replies.map { g -> g.name.text() to g.lines.map { it.text() } }, Modifier.weight(1f)) { line -> send(line, ChatKind.TEXT); picking = null }
    else LazyColumn(
        Modifier.weight(1f).fillMaxWidth(),
        state = list, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.Bottom),
    ) {
        if (history.isEmpty()) item("empty") {
            Text(stringResource(Res.string.group_sheet_no_messages), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(history.size, key = { history[it].id }) { i ->
            val n = history[i]
            val line = chat.line(n)
            MessageBubble(
                line, before = history.getOrNull(i - 1)?.let(chat::line), after = history.getOrNull(i + 1)?.let(chat::line),
                onChoose = if (canChoose) ({ choosing = line }) else null,
                onReaction = if (reactions && answerable) ({ r -> react(n, r.emoji, !r.mine) }) else null,
            )
        }
    }
    replying?.let { note ->
        val colour = dev.raven.showviews.colourOf(note.userName)
        Row(Modifier.clip(MaterialTheme.shapes.medium).background(colour.copy(alpha = 0.16f)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.group_page_replying_to, note.userName), style = MaterialTheme.typography.labelMedium, color = colour)
                Text(note.text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { replying = null }) { Icon(Icons.Default.Close, stringResource(Res.string.group_page_stop_replying)) }
        }
    }
    // Each opens its whole list in the messages' place, as chat apps do.
    ChatMessageBox(
        draft, { draft = it.take(500) }, stringResource(Res.string.group_sheet_message), stringResource(Res.string.group_sheet_send), onSend = { send(draft, ChatKind.TEXT) },
        leading = { ChatListButtons(picking) { picking = it } },
    )
    sendProblem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    choosing?.let { line ->
        MessageChoices(
            line, reactions = reactions, reply = replies,
            onReact = { emoji -> choosing = null; react(line.note, emoji, line.reactions.none { it.emoji == emoji && it.mine }) },
            onReply = { choosing = null; replying = line.note },
            onDismiss = { choosing = null },
        )
    }
}

/** The full emoji list under the message box, by heading ("For this" first); a tap sends one. */
@Composable
internal fun EmojiList(groups: List<dev.raven.core.companion.EmojiGroup>, modifier: Modifier = Modifier.heightIn(max = 280.dp), onPick: (String) -> Unit) {
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        androidx.compose.foundation.lazy.grid.GridCells.Adaptive(44.dp),
        modifier.fillMaxWidth(),
    ) {
        groups.forEach { group ->
            item(key = "h-${group.name.code()}", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Text(group.name.text(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
            }
            items(group.emojis.size, key = { "e-${group.emojis[it]}" }) { i ->
                val emoji = group.emojis[i]
                Box(
                    Modifier.size(44.dp).clickable(role = Role.Button, onClickLabel = stringResource(Res.string.group_sheet_send)) { onPick(emoji) },
                    contentAlignment = Alignment.Center,
                ) { Text(emoji, fontSize = 24.sp) }
            }
        }
    }
}

@Composable
private fun RoomPicker(chip: WithChip, group: dev.raven.core.partners.WatchGroup, onDone: (List<String>) -> Unit, onBack: () -> Unit) {
    var here by remember { mutableStateOf(chip.room?.takeIf { it.groupId == group.id }?.present?.toSet() ?: group.others.map { it.id }.toSet()) }
    Text(stringResource(Res.string.group_sheet_same_room), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Text(stringResource(Res.string.group_sheet_who_is_here), color = MaterialTheme.colorScheme.onSurfaceVariant)
    group.others.forEach { p ->
        Row(
            Modifier.fillMaxWidth().toggleable(value = p.id in here, role = Role.Checkbox) { on -> here = if (on) here + p.id else here - p.id }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = p.id in here, onCheckedChange = null)
            Text(p.name, Modifier.padding(start = 8.dp))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { onDone(group.others.map { it.id }.filter { it in here }) }) { Text(if (here.isEmpty()) stringResource(Res.string.group_sheet_nobody_here) else stringResource(Res.string.group_sheet_done)) }
        TextButton(onClick = onBack) { Text(stringResource(Res.string.group_sheet_back)) }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
}

@Composable
private fun Choice(text: String, selected: Boolean, detail: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text(text)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun Action(title: String, detail: String?, bold: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp)) {
        Text(title, style = if (bold) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall, fontWeight = if (bold) FontWeight.Bold else null)
        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
