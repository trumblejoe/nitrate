package dev.raven.tv.ui.player

import androidx.compose.foundation.background
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.android.words.said
import dev.raven.android.words.text
import dev.raven.core.companion.ChatKind
import dev.raven.core.companion.ConversationLine
import dev.raven.core.companion.EmojiGroup
import dev.raven.core.companion.Emojis
import dev.raven.core.companion.QuickPicks
import dev.raven.core.companion.QuickReplies
import dev.raven.core.companion.TimelineChat
import dev.raven.core.companion.TimelineNote
import dev.raven.core.model.MediaItem
import dev.raven.core.partners.WithChip
import dev.raven.core.words.code
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.R
import dev.raven.tv.ui.components.TvTextField
import dev.raven.tv.ui.lists.TvDialog
import dev.raven.tv.ui.partners.MessageChoices
import dev.raven.tv.ui.partners.MessageLine
import dev.raven.tv.ui.partners.FocusableMessage
import dev.raven.tv.ui.lists.glassPanel
import dev.raven.tv.ui.theme.Button
import dev.raven.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The chat column's width, beside the smaller picture. */
internal val CHAT_COLUMN_WIDTH: Dp = 300.dp

/** Three dots: the column's options (Turn off, Show what I missed). */
internal val MoreDotsIcon: androidx.compose.ui.graphics.vector.ImageVector =
    androidx.compose.ui.graphics.vector.ImageVector.Builder("MoreDots", 24.dp, 24.dp, 24f, 24f).addPath(
        androidx.compose.ui.graphics.vector.addPathNodes(
            "M6,10.2a1.8,1.8 0,1 0,0 3.6a1.8,1.8 0,1 0,0 -3.6zM12,10.2a1.8,1.8 0,1 0,0 3.6a1.8,1.8 0,1 0,0 -3.6zM18,10.2a1.8,1.8 0,1 0,0 3.6a1.8,1.8 0,1 0,0 -3.6z",
        ),
        fill = androidx.compose.ui.graphics.SolidColor(Color.White),
    ).build()

/** The chat column wired to the app (see [ChatColumn]). */
@Composable
internal fun PlayerChatColumn(
    container: AppContainer?,
    chip: WithChip?,
    item: MediaItem?,
    chat: TimelineChat,
    chatTitle: String?,
    onTurn: (Boolean) -> Unit,
    /** Where this player is now: what's sent is pinned here. */
    positionMs: () -> Long,
    modifier: Modifier = Modifier,
) {
    // The title's quick replies (the usual ones until its own are worked out: an episode's show is asked for once).
    val picks by produceState(QuickReplies.forTitle(item), item?.id) {
        if (item != null && container != null) container.quickPicksFlow(item).collect { value = it }
    }
    // The title's artwork behind it and its colour through the glass; people's own pictures.
    val art = remember(item?.id) { container?.let { dev.raven.showviews.chatArtUrl(it.server, item) } }
    val tint = dev.raven.tv.ui.effects.rememberArtColor(art)
    val today = remember { "${System.currentTimeMillis() / 86_400_000}" }
    androidx.compose.runtime.CompositionLocalProvider(
        dev.raven.tv.ui.lists.LocalDialogTint provides (tint ?: dev.raven.tv.ui.lists.LocalDialogTint.current),
        dev.raven.showviews.LocalFaceUrl provides { id -> container?.server?.userImageUrl(id, today) },
    ) { ChatColumn(
        chat = chat,
        art = art,
        people = chip?.group?.others.orEmpty().map { dev.raven.core.partners.SessionPerson(it.id, it.name) },
        who = WithChip.chatWho(chip, chatTitle).text(),
        positionMs = positionMs,
        picks = picks,
        onTurn = onTurn,
        onSaid = { container?.replySent(it, picks) },
        reactions = container?.companionOffers("notereactions") == true,
        replies = container?.companionOffers("notereplies") == true,
        modifier = modifier,
    ) }
}

/**
 * The player's chat, a column at the right beside the smaller picture (the Chat button opens it,
 * and it stays until Back): which conversation this is ("Chat · Will", "Replaying 2026/10/02 ·
 * Will") with the options button (Turn off for this playback, Show what I missed); what was said
 * up to here, newest at the bottom, each message taking focus (OK: the quick reactions and Reply,
 * [MessageChoices]); then one row: the emoji button (focus starts there; OK shows the full emoji
 * list in place of the messages, [Emojis.groupsFor], and picking one sends it and closes the list),
 * the replies button (the same, for [QuickPicks.replies]) and the message box. Which conversation is chosen before playing (the
 * details page); here it's talked in. Back closes the list, then (left to the player) the column.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ChatColumn(
    chat: TimelineChat,
    /** Who it's with ("Will", "Tommy & Suzy"), for the line. */
    who: String?,
    positionMs: () -> Long = { 0L },
    picks: QuickPicks = QuickPicks.PLAIN,
    onTurn: (Boolean) -> Unit = {},
    /** A message went out (the most used replies are counted). */
    onSaid: suspend (String) -> Unit = {},
    /** The server takes reactions to messages (Companion `notereactions`). */
    reactions: Boolean = false,
    /** The server takes replies to messages (Companion `notereplies`). */
    replies: Boolean = false,
    modifier: Modifier = Modifier,
    /** The title's artwork, behind the top of it. */
    art: String? = null,
    /** Who it's with, for the faces beside its name (none given: whoever has written). */
    people: List<dev.raven.core.partners.SessionPerson> = emptyList(),
    /** The device's offset from UTC (minutes) at a moment, for a replay's date. */
    offsetAt: (Long) -> Int = { java.util.TimeZone.getDefault().getOffset(it) / 60_000 },
) {
    val on by chat.on.collectAsState()
    val unread by chat.unread.collectAsState()
    val replaying by chat.replaying.collectAsState()
    val threads by chat.threads.collectAsState()
    val solo by chat.solo.collectAsState()
    val history by chat.history.collectAsState()
    val missed by chat.missed.collectAsState()
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf<Picking?>(null) }
    var options by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf<ConversationLine.Message?>(null) }
    var replying by remember { mutableStateOf<TimelineNote?>(null) }
    var returnTo by remember { mutableStateOf<FocusRequester?>(null) }
    var draft by remember { mutableStateOf("") }
    var sendProblem by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val box = remember { FocusRequester() }
    val repliesButton = remember { FocusRequester() }
    val pickerFirst = remember { FocusRequester() }
    val couldNotSend = stringResource(R.string.chat_strip_could_not_send)
    val emojiLabel = stringResource(R.string.chat_strip_emoji)
    val repliesLabel = stringResource(R.string.chat_column_replies)
    val optionsLabel = stringResource(R.string.chat_column_options)
    val answerable = chat.answerable
    val canChoose = answerable && (reactions || replies)
    val list = rememberLazyListState()
    LaunchedEffect(Unit) { chat.opened() }
    // Open: what pops up meanwhile is seen here.
    LaunchedEffect(unread) { if (unread > 0) chat.read() }
    LaunchedEffect(history.size, picking) { if (history.isNotEmpty() && picking == null) list.scrollToItem(history.size - 1) }
    fun send(text: String, kind: ChatKind) {
        val answering = replying.takeIf { kind == ChatKind.TEXT }
        scope.launch {
            chat.send(text, kind, positionMs(), answering)
                .onSuccess { if (kind == ChatKind.TEXT) { draft = ""; replying = null; onSaid(text) }; sendProblem = null }
                .onFailure { sendProblem = it.said() ?: couldNotSend }
        }
    }
    fun react(note: TimelineNote, emoji: String, add: Boolean) {
        scope.launch { chat.react(note, emoji, add).onFailure { sendProblem = it.said() ?: couldNotSend } }
    }
    val faces = people.ifEmpty { history.filter { !chat.line(it).mine }.map { dev.raven.core.partners.SessionPerson(it.userId, it.userName) }.distinctBy { it.id } }
    val colours = remember(faces, history) { dev.raven.showviews.coloursFor(faces.map { it.name } + history.map { it.userName }) }
    // The side panels' dark glass, in the theme's colours, corners and edge.
    androidx.compose.runtime.CompositionLocalProvider(dev.raven.showviews.LocalPeopleColours provides colours) { Box(modifier.width(CHAT_COLUMN_WIDTH).fillMaxHeight().glassPanel()) {
    dev.raven.showviews.ChatArt(art, Modifier.fillMaxWidth().height(190.dp))
    Column(
        Modifier.fillMaxSize()
            .onKeyEvent { e ->
                if (e.key != Key.Back && e.key != Key.Escape || picking == null) return@onKeyEvent false
                if (e.type == KeyEventType.KeyUp) picking = null
                true
            }
            // Focus stays in the column.
            .focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Which conversation this is (chosen before playing), and its options.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val pictures = dev.raven.showviews.LocalFaceUrl.current
            if (on) dev.raven.showviews.Faces(faces, { pictures(it.id) }, 30.dp, most = 3)
            Text(
                if (on) dev.raven.core.companion.Threads.line(replaying, threads, who, solo, offsetAt).text() else stringResource(R.string.chat_strip_off),
                style = MaterialTheme.typography.titleSmall,
                color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (on) androidx.tv.material3.OutlinedIconButton(
                onClick = { options = true },
                shape = dev.raven.tv.ui.theme.themedIconShape(),
                border = dev.raven.tv.ui.theme.themedIconOutline(),
                modifier = Modifier.semantics { contentDescription = optionsLabel },
            ) {
                Icon(MoreDotsIcon, contentDescription = null, tint = LocalContentColor.current)
            }
        }
        if (!on) {
            Button(onClick = { returnTo = null; onTurn(true) }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.chat_strip_turn_on)) }
            return@Column
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (picking == Picking.EMOJIS) EmojiList(Emojis.groupsFor(picks, chat.inSession), pickerFirst) { emoji -> send(emoji, ChatKind.REACTION); picking = null }
            else if (picking == Picking.REPLIES) ReplyList(picks.replies, pickerFirst) { line -> send(line, ChatKind.TEXT); picking = null }
            else LazyColumn(
                Modifier.fillMaxWidth().fillMaxHeight().fadeTop(), state = list,
                verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.Bottom),
            ) {
                if (missed.isNotEmpty()) item("missed") {
                    OutlinedButton(onClick = { chat.showMissed() }) { Text(stringResource(R.string.chat_strip_show_missed, missed.size)) }
                }
                if (history.isEmpty()) item("empty") {
                    Text(stringResource(R.string.chat_strip_no_messages), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                }
                items(history.size, key = { history[it].id }) { i ->
                    val line = chat.line(history[i])
                    // Each message takes focus (the theme's mark) so the D-pad moves through the conversation; OK reacts or replies.
                    FocusableMessage(onClick = { if (canChoose) choosing = line }) { focused ->
                        MessageLine(line, history.getOrNull(i - 1)?.let(chat::line), history.getOrNull(i + 1)?.let(chat::line), focused)
                    }
                }
            }
        }
        replying?.let { note ->
            val colour = dev.raven.showviews.colourOf(note.userName)
            Row(
                Modifier.clip(MaterialTheme.shapes.medium).background(colour.copy(alpha = 0.16f)).padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.group_page_replying_to, note.userName), style = MaterialTheme.typography.labelSmall, color = colour)
                    Text(note.text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(onClick = { replying = null }, colors = quietFill(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text(stringResource(R.string.group_page_stop_replying), style = MaterialTheme.typography.labelSmall) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // The emojis and the replies, each a whole list over the messages; a message being written has the row to itself.
            if (draft.isBlank()) {
                ListButton("🙂", emojiLabel, open = picking == Picking.EMOJIS, Modifier.focusRequester(first)) { returnTo = first; picking = if (picking == Picking.EMOJIS) null else Picking.EMOJIS }
                ListButton("💬", repliesLabel, open = picking == Picking.REPLIES, Modifier.focusRequester(repliesButton)) { returnTo = repliesButton; picking = if (picking == Picking.REPLIES) null else Picking.REPLIES }
            }
            TvTextField(
                draft, { draft = it.take(500) }, stringResource(R.string.chat_column_message),
                modifier = Modifier.weight(1f).focusRequester(box),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (draft.isNotBlank()) send(draft, ChatKind.TEXT) }),
            )
            // Only once there's something to send.
            if (draft.isNotBlank()) Button(onClick = { runCatching { box.requestFocus() }; send(draft, ChatKind.TEXT) }) { Text(stringResource(R.string.chat_strip_send)) }
        }
        sendProblem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    } }
    if (options) TvDialog({ options = false }, width = 420) {
        val top = remember { FocusRequester() }
        Text(optionsLabel, style = MaterialTheme.typography.headlineSmall)
        OutlinedButton(onClick = { options = false; returnTo = null; onTurn(false) }, modifier = Modifier.focusRequester(top)) { Text(stringResource(R.string.chat_strip_turn_off)) }
        if (missed.isNotEmpty()) OutlinedButton(onClick = { options = false; chat.showMissed() }) { Text(stringResource(R.string.chat_strip_show_missed, missed.size)) }
        TakeFocus(top)
    }
    choosing?.let { line ->
        MessageChoices(
            line, reactions = reactions, reply = replies,
            onReact = { emoji -> choosing = null; react(line.note, emoji, line.reactions.none { it.emoji == emoji && it.mine }) },
            onReply = { choosing = null; replying = line.note; returnTo = box },
        ) { choosing = null }
    }
    // Opens on the emoji button (once more a moment later: focus may still be on its way from the
    // button); the emoji list opens on its first emoji, and closing it returns focus to its button;
    // Reply puts focus on the message box. Turned on or off, focus goes to what's there now.
    LaunchedEffect(picking, on, replying) {
        delay(50)
        runCatching { (if (picking != null) pickerFirst else returnTo?.takeIf { on } ?: first).requestFocus() }
        if (picking != null || returnTo != null) return@LaunchedEffect
        delay(300)
        runCatching { first.requestFocus() }
    }
}

/** The chat's small buttons: a soft light fill rather than an outline, taking the theme's focus as every button does. */
@Composable
private fun quietFill() = androidx.tv.material3.ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.12f), contentColor = Color.White)

/** Fades the top of the messages, where older ones scroll away. */
private fun Modifier.fadeTop(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.12f to Color.Black), blendMode = BlendMode.DstIn)
}

/** Which list is open over the messages. */
private enum class Picking { EMOJIS, REPLIES }

/** Opens one of the chat's lists ([open]: lit while its list is up). */
@Composable
private fun ListButton(mark: String, label: String, open: Boolean, modifier: Modifier, onClick: () -> Unit) = Button(
    onClick = onClick,
    colors = if (open) androidx.tv.material3.ButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), contentColor = Color.White) else quietFill(),
    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    modifier = modifier.semantics(mergeDescendants = true) { contentDescription = label },
) { Text(mark, fontSize = 20.sp) }

/**
 * The replies in place of the messages, a page for each kind under a row of tabs (the user's most used
 * first, once there are any). OK sends one. ◀ and ▶ past a page's edge turn to the next; ▲ from its top reaches
 * the tabs, where ◀ and ▶ turn pages too.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ReplyList(groups: List<dev.raven.core.companion.ReplyGroup>, first: FocusRequester, onPick: (String) -> Unit) {
    var page by remember { mutableStateOf(0) }
    // A page turned from inside it: focus goes to the new one's first line.
    var turned by remember { mutableStateOf(0) }
    val tab = remember { FocusRequester() }
    val tabs = rememberLazyListState()
    val shown = page.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
    LaunchedEffect(shown) { tabs.animateScrollToItem((shown - 1).coerceAtLeast(0)) }
    LaunchedEffect(turned) { if (turned > 0) runCatching { first.requestFocus() } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        androidx.compose.foundation.lazy.LazyRow(
            Modifier.fillMaxWidth().focusProperties { enter = { tab } }.focusGroup(), state = tabs,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(groups.size, key = { groups[it].name.code() }) { g ->
                Button(
                    onClick = { page = g; turned++ },
                    colors = if (g == shown) androidx.tv.material3.ButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), contentColor = Color.White)
                    else androidx.tv.material3.ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Color.White.copy(alpha = 0.75f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = (if (g == shown) Modifier.focusRequester(tab) else Modifier)
                        // The last tab keeps ▶, which would otherwise reach the options button above.
                        .focusProperties { if (g == groups.lastIndex) right = FocusRequester.Cancel }
                        .onFocusChanged { if (it.isFocused) page = g }.semantics { selected = g == shown },
                ) { Text(groups[g].name.text(), maxLines = 1, style = MaterialTheme.typography.labelMedium) }
            }
        }
        androidx.compose.runtime.key(shown) {
            // Where each line sits, to know a row's ends: left to itself, ▶ there goes to any longer row below.
            val tops = remember { mutableMapOf<Int, Float>() }
            Column(
                Modifier.fillMaxWidth().weight(1f)
                    .focusGroup()
                    // Room for a focused line, which grows a little, at every edge.
                    .verticalScroll(rememberScrollState()).padding(vertical = 6.dp, horizontal = 4.dp),
            ) {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    groups.getOrNull(shown)?.lines.orEmpty().forEachIndexed { i, words ->
                        val line = words.text()
                        Button(
                            onClick = { onPick(line) }, colors = quietFill(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier)
                                .onPlaced { tops[i] = it.positionInParent().y }
                                .onPreviewKeyEvent { e ->
                                    val step = when (e.key) {
                                        Key.DirectionRight -> 1
                                        Key.DirectionLeft -> -1
                                        else -> return@onPreviewKeyEvent false
                                    }
                                    if (e.type != KeyEventType.KeyDown || tops[i + step] == tops[i]) return@onPreviewKeyEvent false
                                    // Held, it stops at the edge rather than running through the pages.
                                    if (e.nativeKeyEvent.repeatCount == 0 && shown + step in groups.indices) { page = shown + step; turned++ }
                                    true
                                },
                        ) { Text(line, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium) }
                    }
                }
            }
        }
    }
}

/** The full emoji list in place of the messages, by heading ("For this" first); OK sends one. */
@Composable
private fun EmojiList(groups: List<EmojiGroup>, first: FocusRequester, onPick: (String) -> Unit) {
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        androidx.compose.foundation.lazy.grid.GridCells.Fixed(5),
        Modifier.fillMaxWidth().fillMaxHeight(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        groups.forEachIndexed { g, group ->
            item(key = "h-${group.name.code()}", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Text(group.name.text(), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.75f), modifier = Modifier.padding(top = 4.dp, start = 4.dp))
            }
            group.emojis.forEachIndexed { i, emoji ->
                item(key = "e-$emoji") {
                    Button(
                        onClick = { onPick(emoji) },
                        colors = quietFill(),
                        contentPadding = PaddingValues(4.dp),
                        modifier = (if (g == 0 && i == 0) Modifier.focusRequester(first) else Modifier).height(44.dp),
                    ) { Text(emoji, fontSize = 20.sp) }
                }
            }
        }
    }
}

/**
 * Under the smaller picture while the chat is open: the title, its episode and where it's got to.
 * The clock is read only here.
 */
@Composable
internal fun ChatPictureLine(item: MediaItem?, position: () -> Long, duration: () -> Long, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(item?.seriesName ?: item?.displayTitle.orEmpty(), style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            item?.takeIf { it.seriesName != null }?.let { Text(it.episodeLabel.orEmpty(), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f), maxLines = 1) }
        }
        val at = position()
        val total = duration().coerceAtLeast(1L)
        Box(Modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f), dev.raven.tv.ui.theme.pillShape())) {
            Box(Modifier.fillMaxWidth((at.toFloat() / total).coerceIn(0f, 1f)).height(3.dp).background(MaterialTheme.colorScheme.primary, dev.raven.tv.ui.theme.pillShape()))
        }
        Row {
            Text(formatTime(at), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.weight(1f))
            Text("-" + formatTime((total - at).coerceAtLeast(0L)), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f)) // English on purpose: a minus sign before a time
        }
    }
}
