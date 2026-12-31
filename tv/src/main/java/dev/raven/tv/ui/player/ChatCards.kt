package dev.raven.tv.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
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
import dev.raven.showviews.LocalFaceUrl
import dev.raven.showviews.LocalPeopleColours
import dev.raven.showviews.PersonFace
import dev.raven.showviews.coloursFor
import dev.raven.showviews.colourOf
import dev.raven.tv.R
import dev.raven.tv.ui.components.TvTextField
import dev.raven.tv.ui.theme.Button
import dev.raven.tv.ui.theme.scrim
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long a message stays over the picture by itself. */
private const val PASSING_MS = 6_000L

/** How long the corner stays after something was sent, with nothing pressed since. */
private const val SENT_MS = 4_000L

private const val FADE_MS = 300

/** The most cards at once: passing by, or brought back to answer. */
private const val MOST_CARDS = 3

private val CARD_WIDTH = 262.dp
private val CORNER_WIDTH = 340.dp

/**
 * The player's chat, all of it over a picture that never changes size. Three steps, each only as
 * much as was asked for: messages pass by as small cards at the top left ([PassingCards]); [open]
 * (the Chat button), the last few come back with one row to answer from ([ChatCorner]), going again
 * once something was sent; [whole] (its "Show all"), the conversation at the right ([ChatColumn]).
 */
@Composable
internal fun BoxScope.PlayerChat(
    container: AppContainer?,
    chip: WithChip?,
    item: MediaItem?,
    chat: TimelineChat,
    chatTitle: String?,
    open: Boolean,
    whole: Boolean,
    onShowAll: () -> Unit,
    /** Something was sent and nothing pressed since: the corner goes, back to just the picture. */
    onDone: () -> Unit,
    onTurn: (Boolean) -> Unit,
    /** Where this player is now: what's sent is pinned here. */
    positionMs: () -> Long,
    /** What else is at the top left just now: the cards start under it. */
    below: Boolean = false,
) {
    val history by chat.history.collectAsState()
    val people = chip?.group?.others.orEmpty()
    val colours = remember(people, history) { coloursFor(people.map { it.name } + history.map { it.userName }) }
    val today = remember { "${System.currentTimeMillis() / 86_400_000}" }
    // The title's quick replies (the usual ones until its own are worked out: an episode's show is asked for once).
    // Keyed whole, so a new title never shows the one before's.
    val picks by key(item?.id) {
        produceState(remember { container?.quickPicksReady(item) ?: QuickPicks.PLAIN }, open) {
            if (open && item != null && container != null) container.quickPicksFlow(item).collect { value = it }
        }
    }
    var fromWhole by remember { mutableStateOf(false) }
    LaunchedEffect(open, whole) { fromWhole = open && whole }
    CompositionLocalProvider(
        LocalPeopleColours provides colours,
        LocalFaceUrl provides { id -> container?.server?.userImageUrl(id, today) },
    ) {
        val corner = Modifier.align(Alignment.TopStart).padding(start = 24.dp, top = if (below) 96.dp else 16.dp)
        if (!open) PassingCards(chat, corner)
        AnimatedVisibility(open && !whole, corner, enter = fadeIn(tween(FADE_MS)), exit = fadeOut(tween(FADE_MS))) {
            ChatCorner(
                chat, positionMs, picks, open = open && !whole, onShowAll = onShowAll, onDone = onDone, onTurn = onTurn,
                onSaid = { container?.replySent(it, picks) }, startOnShowAll = fromWhole,
            )
        }
        AnimatedVisibility(
            open && whole, Modifier.align(Alignment.TopEnd).padding(top = CHAT_COLUMN_EDGE, end = CHAT_COLUMN_EDGE, bottom = CHAT_COLUMN_EDGE),
            enter = fadeIn(tween(FADE_MS)), exit = fadeOut(tween(FADE_MS)),
        ) {
            ChatColumn(
                chat = chat,
                open = open && whole,
                people = people.map { SessionPerson(it.id, it.name) },
                who = WithChip.chatWho(chip, chatTitle).text(),
                positionMs = positionMs,
                picks = picks,
                onTurn = onTurn,
                onSaid = { container?.replySent(it, picks) },
                reactions = container?.companionOffers("notereactions") == true,
                replies = container?.companionOffers("notereplies") == true,
            )
        }
    }
}

/** A message over the picture: who (their face and colour) and what they said, on a dark backing of its own that reads on any scene. */
@Composable
internal fun ChatCard(line: ConversationLine.Message, modifier: Modifier = Modifier) {
    val note = line.note
    Row(
        modifier.width(CARD_WIDTH).background(scrim(0.78f), MaterialTheme.shapes.medium).heightIn(min = 50.dp).padding(start = 9.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PersonFace(SessionPerson(note.userId, note.userName), LocalFaceUrl.current(note.userId), 34.dp)
        Column {
            Text(if (line.mine) stringResource(R.string.group_page_you) else note.userName, style = MaterialTheme.typography.labelMedium, color = colourOf(note.userName), maxLines = 1, overflow = TextOverflow.Ellipsis)
            line.reply?.let { dev.raven.tv.ui.partners.ReplyQuote(it) }
            if (note.kind == ChatKind.REACTION) Text(note.text, fontSize = 24.sp)
            else Text(Notes.text(note).text(), style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

private class Passing(val line: ConversationLine.Message) {
    val shown = MutableTransitionState(false).apply { targetState = true }
}

/**
 * The others' messages as playback reaches them (or as they come, live): a card each at the top
 * left for a few seconds, the newest few at most. Never takes focus.
 */
@Composable
internal fun PassingCards(chat: TimelineChat, modifier: Modifier = Modifier) {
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
 * Answering, at the top left where the messages pass by: the last few said up to here, then one row
 * (the emojis, the quick replies, the message box, Show all). A list opens under the row, with only
 * the newest message kept above it. It stays until Back ([open] false), or goes by itself a few
 * seconds after something was sent ([onDone]); a press meanwhile keeps it a while longer.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ChatCorner(
    chat: TimelineChat,
    positionMs: () -> Long,
    picks: QuickPicks,
    open: Boolean = true,
    onShowAll: () -> Unit = {},
    onDone: () -> Unit = {},
    onTurn: (Boolean) -> Unit = {},
    /** A message went out (the most used replies are counted). */
    onSaid: suspend (String) -> Unit = {},
    /** Back from the whole chat: focus on the button that opened it. */
    startOnShowAll: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val on by chat.on.collectAsState()
    val unread by chat.unread.collectAsState()
    val history by chat.history.collectAsState()
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf<Picking?>(null) }
    var draft by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableIntStateOf(0) }
    var presses by remember { mutableIntStateOf(0) }
    val first = remember { FocusRequester() }
    val replies = remember { FocusRequester() }
    val box = remember { FocusRequester() }
    val all = remember { FocusRequester() }
    val pickerFirst = remember { FocusRequester() }
    var returnTo by remember { mutableStateOf(if (startOnShowAll) all else first) }
    val isOpen by rememberUpdatedState(open)
    val done by rememberUpdatedState(onDone)
    val couldNotSend = stringResource(R.string.chat_strip_could_not_send)
    LaunchedEffect(Unit) { chat.opened() }
    LaunchedEffect(unread) { if (unread > 0) chat.read() }
    fun send(text: String, kind: ChatKind) {
        scope.launch {
            chat.send(text, kind, positionMs())
                .onSuccess { problem = null; if (kind == ChatKind.TEXT) { draft = ""; onSaid(text) }; sent++ }
                .onFailure { problem = it.said() ?: couldNotSend }
        }
    }
    LaunchedEffect(sent, presses, picking, draft.isBlank(), problem) {
        if (sent == 0 || picking != null || draft.isNotBlank() || problem != null) return@LaunchedEffect
        delay(SENT_MS)
        done()
    }
    val fill = overPicture()
    Column(
        modifier.width(CORNER_WIDTH)
            .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) presses++; false }
            .onKeyEvent { e ->
                if (e.key != Key.Back && e.key != Key.Escape || picking == null) return@onKeyEvent false
                if (e.type == KeyEventType.KeyUp) picking = null
                true
            }
            // Focus stays here until it closes.
            .focusProperties { exit = { if (isOpen) FocusRequester.Cancel else FocusRequester.Default } }.focusGroup(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!on) {
            Said(stringResource(R.string.chat_strip_off))
            Button(onClick = { returnTo = first; onTurn(true) }, colors = fill, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.chat_strip_turn_on)) }
        } else {
            val cards = history.takeLast(if (picking == null) MOST_CARDS else 1)
            if (cards.isEmpty()) Said(stringResource(R.string.chat_strip_no_messages))
            for (n in cards) key(n.id) { ChatCard(chat.line(n)) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // A message being written has the row to itself.
                if (draft.isBlank()) {
                    ListButton("🙂", stringResource(R.string.chat_strip_emoji), picking == Picking.EMOJIS, Modifier.focusRequester(first), fill) { returnTo = first; picking = if (picking == Picking.EMOJIS) null else Picking.EMOJIS }
                    ListButton("💬", stringResource(R.string.chat_column_replies), picking == Picking.REPLIES, Modifier.focusRequester(replies), fill) { returnTo = replies; picking = if (picking == Picking.REPLIES) null else Picking.REPLIES }
                }
                TvTextField(
                    draft, { draft = it.take(500) }, stringResource(R.string.chat_column_message),
                    modifier = Modifier.width(if (draft.isBlank()) 116.dp else 250.dp).background(scrim(0.8f), MaterialTheme.shapes.small).focusRequester(box),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (draft.isNotBlank()) send(draft, ChatKind.TEXT) }),
                )
                if (draft.isNotBlank()) Button(onClick = { runCatching { box.requestFocus() }; send(draft, ChatKind.TEXT) }, colors = fill) { Text(stringResource(R.string.chat_strip_send)) }
                else Button(onClick = onShowAll, colors = fill, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), modifier = Modifier.focusRequester(all)) {
                    Text(stringResource(R.string.chat_corner_show_all), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
            when (picking) {
                Picking.EMOJIS -> Box(Modifier.width(290.dp).height(196.dp).background(scrim(0.78f), MaterialTheme.shapes.medium).padding(horizontal = 10.dp, vertical = 6.dp)) {
                    EmojiList(Emojis.groupsFor(picks, chat.inSession), pickerFirst) { emoji -> send(emoji, ChatKind.REACTION); picking = null }
                }
                Picking.REPLIES -> Box(Modifier.height(204.dp)) { ReplyList(picks.replies, pickerFirst, fill) { line -> send(line, ChatKind.TEXT); picking = null } }
                null -> Unit
            }
        }
        problem?.let { Said(it, MaterialTheme.colorScheme.error) }
    }
    // Opens on the emoji button (once more a moment later: focus may still be on its way from the Chat
    // button); a list opens on its first choice, and closing it returns focus to its button.
    LaunchedEffect(picking, on) {
        delay(50)
        if (!isOpen) return@LaunchedEffect
        runCatching { (if (picking != null) pickerFirst else returnTo).requestFocus() }
        if (picking != null || sent > 0) return@LaunchedEffect
        delay(300)
        if (isOpen && presses == 0) runCatching { returnTo.requestFocus() }
    }
}

/** A line of the chat's own over the picture. */
@Composable
private fun Said(text: String, colour: Color = Color.White) =
    Text(text, color = colour, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.background(scrim(0.78f), MaterialTheme.shapes.medium).padding(horizontal = 14.dp, vertical = 10.dp))

/** The buttons over the picture: a dark fill of their own, taking the theme's focus as every button does. */
@Composable
private fun overPicture() = ButtonDefaults.colors(containerColor = scrim(0.8f), contentColor = Color.White)
