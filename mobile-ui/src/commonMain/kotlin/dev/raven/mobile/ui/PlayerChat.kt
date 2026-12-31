package dev.raven.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.raven.android.words.said
import dev.raven.android.words.text
import dev.raven.core.companion.ChatKind
import dev.raven.core.companion.ConversationLine
import dev.raven.core.companion.Emojis
import dev.raven.core.companion.Notes
import dev.raven.core.companion.QuickPicks
import dev.raven.core.companion.TimelineChat
import dev.raven.core.model.MediaItem
import dev.raven.core.partners.SessionPerson
import dev.raven.core.partners.WithChip
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.chat_corner_show_all
import dev.raven.mobile.ui.res.group_page_you
import dev.raven.mobile.ui.res.group_sheet_chat_off
import dev.raven.mobile.ui.res.group_sheet_close_chat
import dev.raven.mobile.ui.res.group_sheet_message
import dev.raven.mobile.ui.res.group_sheet_no_messages
import dev.raven.mobile.ui.res.group_sheet_send
import dev.raven.mobile.ui.res.group_sheet_send_failed
import dev.raven.mobile.ui.res.group_sheet_turn_on
import dev.raven.showviews.LocalFaceUrl
import dev.raven.showviews.LocalPeopleColours
import dev.raven.showviews.PersonFace
import dev.raven.showviews.colourOf
import dev.raven.showviews.coloursFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** How long a message stays over the picture by itself. */
private const val PASSING_MS = 6_000L

/** How long the corner stays after something was sent, with no touch since. */
private const val SENT_MS = 4_000L

private const val FADE_MS = 300

/** The most cards at once: passing by, or brought back to answer. */
private const val MOST_CARDS = 3

/** Under the corner's cards and row: a touch on the picture closes the corner. (Back and its close button do too.) */
@Composable
fun BoxScope.ChatTapAway(onClose: () -> Unit) {
    val close by rememberUpdatedState(onClose)
    Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { close() } })
}

/**
 * The phone and tablet player's chat over a picture that never changes size, as on the TV: messages
 * pass by as small cards at the top left ([PassingCards]); [open] (the Chat button), the last few
 * come back with one row to answer from ([ChatCorner]), going again once something was sent. Its
 * "Show all" is the whole conversation, [PlayerChatPane].
 */
@Composable
fun BoxScope.PlayerChatOver(
    actions: AppActions,
    chip: WithChip?,
    item: MediaItem?,
    chat: TimelineChat,
    open: Boolean,
    /** Whether messages pass by just now (not beside the whole chat). */
    passing: Boolean,
    onShowAll: () -> Unit,
    onClose: () -> Unit,
    /** Where this player is now: what's sent is pinned here. */
    positionMs: () -> Long,
    /** How far down the player's top row reaches while it's up: the cards start under it. */
    below: Dp = 0.dp,
) = AlwaysDark {
    val container = actions.container
    val history by chat.history.collectAsState()
    val people = chip?.group?.others.orEmpty()
    val colours = remember(people, history) { coloursFor(people.map { it.name } + history.map { it.userName }) }
    val today = remember { "${dev.raven.android.nowMs() / 86_400_000}" }
    CompositionLocalProvider(
        LocalPeopleColours provides colours,
        LocalFaceUrl provides { id -> container.server.userImageUrl(id, today) },
    ) {
        val place = Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        if (passing && !open) PassingCards(chat, place.padding(start = 16.dp, top = 12.dp + below))
        AnimatedVisibility(open, place.padding(start = 16.dp, top = 12.dp, end = 16.dp), enter = fadeIn(tween(FADE_MS)), exit = fadeOut(tween(FADE_MS))) {
            val picks = rememberPicks(actions, chat)
            ChatCorner(
                chat, positionMs, picks, onShowAll = onShowAll, onClose = onClose,
                onTurn = { on -> turnGroupChat(actions, chat, on, positionMs()) }, onSaid = { container.replySent(it, picks) },
            )
        }
    }
}

/** A message over the picture: who (their face and colour) and what they said, on a dark backing of its own that reads on any scene. */
@Composable
internal fun ChatCard(line: ConversationLine.Message, modifier: Modifier = Modifier) {
    val note = line.note
    Row(
        modifier.widthIn(max = 280.dp).background(overPicture(), MaterialTheme.shapes.medium).heightIn(min = 46.dp).padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PersonFace(SessionPerson(note.userId, note.userName), LocalFaceUrl.current(note.userId), 32.dp)
        Column {
            Text(if (line.mine) stringResource(Res.string.group_page_you) else note.userName, style = MaterialTheme.typography.labelMedium, color = colourOf(note.userName), maxLines = 1, overflow = TextOverflow.Ellipsis)
            line.reply?.let { ReplyQuote(it) }
            if (note.kind == ChatKind.REACTION) Text(note.text, fontSize = 22.sp)
            else Text(Notes.text(note).text(), style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

private class Passing(val line: ConversationLine.Message) {
    val shown = MutableTransitionState(false).apply { targetState = true }
}

/**
 * The others' messages as playback reaches them (or as they come, live): a card each for a few
 * seconds, the newest few at most. Touches go through to the player.
 */
@Composable
fun PassingCards(chat: TimelineChat, modifier: Modifier = Modifier) {
    val cards = remember { mutableStateListOf<Passing>() }
    LaunchedEffect(chat) {
        chat.popups.collect { n ->
            val card = Passing(chat.line(n))
            cards.add(card)
            while (cards.size > MOST_CARDS) cards.removeAt(0)
            launch {
                delay(PASSING_MS)
                card.shown.targetState = false
                delay(FADE_MS + 50L)
                cards.remove(card)
            }
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (c in cards) key(c.line.note.id) {
            AnimatedVisibility(c.shown, enter = fadeIn(tween(FADE_MS)), exit = fadeOut(tween(FADE_MS))) { ChatCard(c.line) }
        }
    }
}

/**
 * Answering, at the top left where the messages pass by: the last few said up to here, then the
 * message box with its emojis and quick replies, Show all and close. While a list is open or a
 * message is being written only the newest message stays above it (a phone's keyboard takes half the
 * screen). It goes by itself a few seconds after something was sent; a touch meanwhile keeps it longer.
 */
@Composable
fun ChatCorner(
    chat: TimelineChat,
    positionMs: () -> Long,
    picks: QuickPicks,
    onShowAll: () -> Unit,
    onClose: () -> Unit,
    onTurn: (Boolean) -> Unit,
    /** A message went out (the most used replies are counted). */
    onSaid: suspend (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val on by chat.on.collectAsState()
    val unread by chat.unread.collectAsState()
    val history by chat.history.collectAsState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var picking by remember { mutableStateOf<ChatList?>(null) }
    var writing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableIntStateOf(0) }
    var touches by remember { mutableIntStateOf(0) }
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(Unit) { chat.opened() }
    LaunchedEffect(unread) { if (unread > 0) chat.read() }
    fun send(text: String, kind: ChatKind) {
        scope.launch {
            chat.send(text, kind, positionMs())
                .onSuccess { problem = null; if (kind == ChatKind.TEXT) { draft = ""; onSaid(text) }; focus.clearFocus(); sent++ }
                .onFailure { problem = it.said() ?: getString(Res.string.group_sheet_send_failed) }
        }
    }
    LaunchedEffect(sent, touches, picking, draft.isBlank(), problem) {
        if (sent == 0 || picking != null || draft.isNotBlank() || problem != null) return@LaunchedEffect
        delay(SENT_MS)
        close()
    }
    Column(
        modifier.widthIn(max = 420.dp).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    touches++
                }
            }
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!on) {
            Said(stringResource(Res.string.group_sheet_chat_off))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OverPicturePill(stringResource(Res.string.group_sheet_turn_on)) { onTurn(true) }
                CloseMark(onClose)
            }
        } else {
            val cards = history.takeLast(if (picking == null && !writing) MOST_CARDS else 1)
            if (cards.isEmpty()) Said(stringResource(Res.string.group_sheet_no_messages))
            for (n in cards) key(n.id) { ChatCard(chat.line(n)) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChatMessageBox(
                    draft, { draft = it.take(500) }, stringResource(Res.string.group_sheet_message), stringResource(Res.string.group_sheet_send), onSend = { send(draft, ChatKind.TEXT) },
                    modifier = Modifier.weight(1f).background(overPicture(), pillShape()).onFocusChanged { writing = it.hasFocus; if (it.hasFocus) picking = null },
                    // A list is under the row, where the keyboard would cover it.
                    leading = { ChatListButtons(picking) { if (it != null) focus.clearFocus(); picking = it } },
                )
                if (draft.isBlank()) OverPicturePill(stringResource(Res.string.chat_corner_show_all), onShowAll)
                CloseMark(onClose)
            }
            when (picking) {
                ChatList.EMOJIS -> Listed { EmojiList(Emojis.groupsFor(picks, chat.inSession), Modifier.heightIn(max = 210.dp)) { emoji -> send(emoji, ChatKind.REACTION); picking = null } }
                ChatList.REPLIES -> Listed { ReplyList(picks.replies.map { g -> g.name.text() to g.lines.map { it.text() } }, Modifier.heightIn(max = 210.dp)) { line -> send(line, ChatKind.TEXT); picking = null } }
                null -> Unit
            }
        }
        problem?.let { Said(it, MaterialTheme.colorScheme.error) }
    }
}

/** The dark backing under everything of the chat's over the picture. */
@Composable
private fun overPicture() = scrim(0.82f)

@Composable
private fun Listed(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxWidth().background(overPicture(), MaterialTheme.shapes.large).padding(horizontal = 12.dp, vertical = 8.dp)) { content() }

/** A line of the chat's own over the picture. */
@Composable
private fun Said(text: String, colour: Color = Color.White) =
    Text(text, color = colour, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.background(overPicture(), MaterialTheme.shapes.medium).padding(horizontal = 14.dp, vertical = 10.dp))

@Composable
private fun OverPicturePill(text: String, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 48.dp).clip(pillShape()).background(overPicture()).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
    contentAlignment = Alignment.Center,
) { Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1) }

@Composable
private fun CloseMark(onClose: () -> Unit) = IconButton(onClick = onClose, modifier = Modifier.size(48.dp).background(overPicture(), CircleShape)) {
    Icon(Icons.Default.Close, stringResource(Res.string.group_sheet_close_chat), tint = Color.White)
}
