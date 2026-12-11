package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.android.partners.GroupPage
import dev.nitrate.android.partners.GroupPageState
import dev.nitrate.android.partners.MemberPlace
import dev.nitrate.android.words.text
import dev.nitrate.core.companion.ConversationLine
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.partners.TogetherRow
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.mobile.platform.formatDateTime
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.group_page_add_titles
import dev.nitrate.mobile.ui.res.group_page_all_watched
import dev.nitrate.mobile.ui.res.group_page_at
import dev.nitrate.mobile.ui.res.group_page_byline
import dev.nitrate.mobile.ui.res.group_page_conversation
import dev.nitrate.mobile.ui.res.group_page_further_on_detail
import dev.nitrate.mobile.ui.res.group_page_invite
import dev.nitrate.mobile.ui.res.group_page_leave
import dev.nitrate.mobile.ui.res.group_page_message
import dev.nitrate.mobile.ui.res.group_page_new
import dev.nitrate.mobile.ui.res.group_page_no_messages
import dev.nitrate.mobile.ui.res.group_page_not_found
import dev.nitrate.mobile.ui.res.group_page_not_started
import dev.nitrate.mobile.ui.res.group_page_open_conversation
import dev.nitrate.mobile.ui.res.group_page_play
import dev.nitrate.mobile.ui.res.group_page_schedule
import dev.nitrate.mobile.ui.res.group_page_send
import dev.nitrate.mobile.ui.res.group_page_titles
import dev.nitrate.mobile.ui.res.group_page_watch_together
import dev.nitrate.mobile.ui.res.group_page_watched_up_to
import dev.nitrate.mobile.ui.res.group_page_watch_group
import dev.nitrate.mobile.ui.res.group_page_where
import dev.nitrate.mobile.ui.res.group_page_you
import dev.nitrate.mobile.ui.res.watch_partners_group_session
import dev.nitrate.mobile.ui.res.watch_partners_leave
import dev.nitrate.mobile.ui.res.watch_partners_leave_last
import dev.nitrate.mobile.ui.res.watch_partners_leave_others
import dev.nitrate.mobile.ui.res.watch_partners_leave_title
import dev.nitrate.mobile.ui.res.watch_partners_loading
import dev.nitrate.mobile.ui.res.watch_partners_stay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * A watch group's page (phone, tablet, iPhone, Windows): the group's title over its art, Play for
 * the group's next part, the group's business (Watch together, Schedule, Invite, Add titles, Leave),
 * the latest of the group's conversation (opening [GroupConversationScreen]), where everyone is,
 * and the group's titles. Easy mode leaves out the conversation (no chat there).
 */
@Composable
fun GroupScreen(actions: AppActions, groupId: String, titleId: String? = null) {
    val container = actions.container
    val page = remember(groupId) { GroupPage(container, groupId, actions.scope) }
    var shownTitle by remember(groupId) { mutableStateOf(titleId) }
    DisposableEffect(page, shownTitle) {
        page.follow(shownTitle)
        onDispose { page.stop() }
    }
    val state by page.state.collectAsState()
    val group = state.group
    if (group == null) {
        Text(
            if (state.loading) stringResource(Res.string.watch_partners_loading) else stringResource(Res.string.group_page_not_found),
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(ScreenPadding),
        )
        return
    }
    val easy = LocalDisplayPrefs.current.easyMode
    var together by remember { mutableStateOf(false) }
    var schedule by remember { mutableStateOf(false) }
    var inviting by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val inGroup = actions.fromGroup(group.id)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item("hero") { GroupHero(actions, group, state) }
        if (group.titles.size > 1) item("titles-tabs") {
            val ids = group.titles.map { it.id }
            PillTabs(group.titles.map { it.name }, ids.indexOf(state.titleId).coerceAtLeast(0), { shownTitle = ids[it] }, Modifier.padding(top = 12.dp))
        }
        item("play") {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val next = state.next
                if (next != null) {
                    PillButton(
                        stringResource(Res.string.group_page_play, TogetherRow.shortLabel(next)), Icons.Filled.PlayArrow, primary = true,
                        onClick = { inGroup.play(next.copy(watchGroupId = group.id), false) }, modifier = Modifier.fillMaxWidth(),
                    )
                } else if (!state.loading) {
                    Text(stringResource(Res.string.group_page_all_watched), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (next != null) PillButton(stringResource(Res.string.group_page_watch_together), null, primary = false, onClick = { together = true }, modifier = Modifier.weight(1f))
                    if (group.party != null) PillButton(stringResource(Res.string.watch_partners_group_session), null, primary = false, onClick = { container.parties.open(group) }, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    PillButton(stringResource(Res.string.group_page_schedule), null, primary = false, onClick = { schedule = true }, modifier = Modifier.weight(1f))
                    PillButton(stringResource(Res.string.group_page_invite), null, primary = false, onClick = { inviting = true }, modifier = Modifier.weight(1f))
                    if (!easy) PillButton(stringResource(Res.string.group_page_add_titles), null, primary = false, onClick = { adding = true }, modifier = Modifier.weight(1f))
                }
            }
        }
        if (!easy && state.chatOn) item("conversation") {
            ConversationCard(state, Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)) {
                state.titleId?.let { actions.nav.navigate(GroupChatRoute(group.id, it)) }
            }
        }
        if (state.places.isNotEmpty()) item("where") { WhereEveryoneIs(state.places, Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp)) }
        item("titles") {
            Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.group_page_titles), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = ScreenPadding))
                LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(group.titles, key = { it.id }) { t ->
                        Box(
                            Modifier.width(104.dp).height(156.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable(onClickLabel = t.name) { openInGroup(actions, group.id, t.id) }.semantics { contentDescription = t.name },
                        ) {
                            actions.server.imageUrl(dev.nitrate.core.model.MediaItem(t.id, t.name, dev.nitrate.core.model.ItemKind.SERIES), ImageKind.PRIMARY, 320)?.let {
                                AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
                if (!easy) TextButton(onClick = { leaving = true }, modifier = Modifier.padding(horizontal = 4.dp)) {
                    Text(stringResource(Res.string.group_page_leave), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (together) state.next?.let { next -> TogetherChoicesSheet(actions, next.copy(watchGroupId = group.id), onStart = {}, onDismiss = { together = false }) }
    if (schedule) ScheduleChangeDialog(actions, group) { schedule = false }
    if (inviting) WatchWithDialog(actions, dev.nitrate.core.model.MediaItem(group.seriesId, group.seriesName, dev.nitrate.core.model.ItemKind.SERIES), group.id) { inviting = false }
    if (adding) AddTitlesDialog(actions, group) { adding = false }
    if (leaving) NitrateDialog(
        onDismissRequest = { leaving = false },
        title = { Text(stringResource(Res.string.watch_partners_leave_title, group.titleNames.text(), group.label.text())) },
        text = { Text(if (group.others.size == 1) stringResource(Res.string.watch_partners_leave_last) else stringResource(Res.string.watch_partners_leave_others)) },
        confirmButton = {
            TextButton(onClick = {
                leaving = false
                scope.launch {
                    runCatching { container.server.leaveGroup(group.id) }
                    container.refreshPartners()
                    actions.nav.popBackStack()
                }
            }) { Text(stringResource(Res.string.watch_partners_leave)) }
        },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text(stringResource(Res.string.watch_partners_stay)) } },
    )
}

@Composable
private fun GroupHero(actions: AppActions, group: WatchGroup, state: GroupPageState) {
    val title = state.title
    Box(Modifier.fillMaxWidth().height(300.dp)) {
        title?.let { actions.server.imageUrl(it, ImageKind.BACKDROP, 1280) ?: actions.server.imageUrl(it, ImageKind.PRIMARY, 720) }?.let {
            AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(scrim(0.15f), scrim(0.6f), MaterialTheme.colorScheme.background))))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = ScreenPadding, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Avatars(group.others.map { it.name } + stringResource(Res.string.group_page_you))
                Text(stringResource(Res.string.group_page_watch_group, group.label.text()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(state.title?.name ?: group.titles.firstOrNull()?.name.orEmpty(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(groupLine(group, withNames = false), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            group.party?.let { p -> Text(p.line(dev.nitrate.android.nowMs()).text(), style = MaterialTheme.typography.bodyMedium, color = accentColor()) }
        }
    }
}

/** The group's people as overlapping initials (decoration: the names are said beside them). */
@Composable
internal fun Avatars(names: List<String>, size: androidx.compose.ui.unit.Dp = 36.dp) {
    Row {
        names.forEachIndexed { i, name ->
            Avatar(name, size, Modifier.offset(x = (-8 * i).dp))
        }
    }
}

@Composable
internal fun Avatar(name: String, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val colours = listOf(Color(0xFFE0A25B), Color(0xFF6FC3B2), Color(0xFF7C9CFF), Color(0xFFC98BE0), Color(0xFFE07A7A), Color(0xFF9AD07A))
    Box(
        modifier.size(size).border(2.dp, MaterialTheme.colorScheme.background, CircleShape).background(colours[(name.hashCode() and 0x7fffffff) % colours.size], CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = Color(0xFF10131C), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
    }
}

/** The latest of the conversation, opening the whole of it. */
@Composable
private fun ConversationCard(state: GroupPageState, modifier: Modifier, onOpen: () -> Unit) {
    val shown = state.shown
    val open = stringResource(Res.string.group_page_open_conversation)
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClickLabel = open, onClick = onOpen).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.group_page_conversation), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            val new = shown?.newCount ?: 0
            if (new > 0) Text(
                stringResource(Res.string.group_page_new, new), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.background(accentColor(), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        val latest = shown?.latest.orEmpty()
        if (latest.isEmpty() && shown?.furtherOn == null) Text(stringResource(Res.string.group_page_no_messages), color = MaterialTheme.colorScheme.onSurfaceVariant)
        latest.forEach { m ->
            Text(
                (if (m.mine) stringResource(Res.string.group_page_you) else m.note.userName) + ": " + m.note.text,
                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        shown?.furtherOn?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(open, style = MaterialTheme.typography.labelLarge, color = accentColor())
    }
}

/** Each person's place in the title: the last part they watched with the group. */
@Composable
private fun WhereEveryoneIs(places: List<MemberPlace>, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.group_page_where), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        places.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val name = if (p.userId == null) stringResource(Res.string.group_page_you) else p.name
                Avatar(name, 28.dp)
                Text(name, modifier = Modifier.weight(1f))
                Text(
                    p.last?.let { stringResource(Res.string.group_page_watched_up_to, TogetherRow.shortLabel(it)) } ?: stringResource(Res.string.group_page_not_started),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * A watch group's whole conversation on one of its titles: what was said up to where the user has
 * watched, under where it was said ("S2:E4", "Between episodes"), what's further on only counted,
 * and a message box writing between episodes (never popping up while watching). Opening it marks
 * what's shown read.
 */
@Composable
fun GroupConversationScreen(actions: AppActions, groupId: String, titleId: String) {
    val page = remember(groupId, titleId) { GroupPage(actions.container, groupId, actions.scope) }
    DisposableEffect(page) {
        page.follow(titleId)
        onDispose { page.stop() }
    }
    val state by page.state.collectAsState()
    val shown = state.shown
    LaunchedEffect(shown?.newestMs) { page.markRead() }
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<dev.nitrate.core.words.Words?>(null) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val lines = shown?.lines.orEmpty()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.scrollToItem(lines.size) }
    fun send() {
        val words = text
        text = ""
        scope.launch { error = page.send(words); if (error != null) text = words }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp)) {
            Text(state.group?.label?.text() ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(state.title?.name ?: "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (shown != null && lines.isEmpty() && shown.furtherOn == null) item("empty") {
                Text(stringResource(Res.string.group_page_no_messages), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(lines.size) { i ->
                when (val line = lines[i]) {
                    is ConversationLine.Heading -> Text(
                        line.words.text().uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    is ConversationLine.Message -> MessageBubble(line)
                }
            }
            shown?.furtherOn?.let { further ->
                item("further") {
                    Row(
                        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)).padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Column {
                            Text(further.text(), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(Res.string.group_page_further_on_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        error?.let { Text(it.text(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = ScreenPadding)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val label = stringResource(Res.string.group_page_message)
            OutlinedTextField(
                text, { text = it }, Modifier.weight(1f), placeholder = { Text(label) }, singleLine = true, shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
            )
            IconButton(onClick = { send() }, enabled = text.isNotBlank()) {
                Icon(Icons.AutoMirrored.Filled.Send, stringResource(Res.string.group_page_send))
            }
        }
    }
}

@Composable
private fun MessageBubble(line: ConversationLine.Message) {
    val note = line.note
    val who = if (line.mine) stringResource(Res.string.group_page_you) else note.userName
    val whenSaid = if (line.between) formatDateTime(note.atMs) else stringResource(Res.string.group_page_at, formatClock(note.positionMs))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Top) {
        if (!line.mine) {
            Avatar(note.userName, 30.dp)
            Spacer(Modifier.width(8.dp))
        }
        Column(
            Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(14.dp))
                .background(if (line.mine) accentColor().copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                stringResource(Res.string.group_page_byline, who, whenSaid), style = MaterialTheme.typography.labelSmall,
                color = if (line.new) accentColor() else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(note.text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
