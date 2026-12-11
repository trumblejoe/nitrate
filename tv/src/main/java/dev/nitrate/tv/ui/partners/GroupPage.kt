package dev.nitrate.tv.ui.partners

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.AppContainer
import dev.nitrate.android.partners.GroupPage
import dev.nitrate.android.partners.GroupPageState
import dev.nitrate.android.partners.MemberPlace
import dev.nitrate.android.words.text
import dev.nitrate.core.companion.ConversationLine
import dev.nitrate.core.companion.ShownConversation
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.partners.TogetherRow
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.lists.TvPanel
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A watch group's page on TV (titles first): the group's title over its art with Play for the
 * group's next part, where everyone is, the group's titles, and the conversation beside them (the
 * latest, what's new, what's further on counted, a message box writing between parts, and the
 * whole conversation in a side panel). Easy mode leaves out the conversation.
 */
@Composable
fun GroupScreen(
    container: AppContainer,
    groupId: String,
    titleId: String?,
    onPlay: (MediaItem) -> Unit,
    onOpenTitle: (id: String, groupId: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val page = remember(groupId) { GroupPage(container, groupId, scope) }
    var shownTitle by remember(groupId) { mutableStateOf(titleId) }
    DisposableEffect(page, shownTitle) {
        page.follow(shownTitle)
        onDispose { page.stop() }
    }
    val state by page.state.collectAsState()
    val group = state.group
    if (group == null) {
        Text(
            if (state.loading) stringResource(R.string.watch_partners_loading) else stringResource(R.string.group_page_not_found),
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(58.dp),
        )
        return
    }
    val easy = LocalDisplayPrefs.current.easyMode
    var whole by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    Box(Modifier.fillMaxSize()) {
        state.title?.let { container.server.imageUrl(it, ImageKind.BACKDROP, 1920) }?.let {
            AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background.copy(alpha = 0.85f), MaterialTheme.colorScheme.background.copy(alpha = 0.55f)))))
        Row(Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 32.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                item("hero") { Hero(container, group, state, first, onPlay, onOpenTitle) }
                if (state.places.isNotEmpty()) item("where") { WhereEveryoneIs(state.places) }
                item("titles") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.group_page_titles), style = MaterialTheme.typography.titleMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                            items(group.titles, key = { it.id }) { t ->
                                Card(
                                    onClick = { if (t.id == state.titleId) onOpenTitle(t.id, group.id) else shownTitle = t.id },
                                    modifier = Modifier.width(120.dp).height(180.dp).semantics { contentDescription = t.name },
                                    shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
                                ) {
                                    container.server.imageUrl(MediaItem(t.id, t.name, ItemKind.SERIES), ImageKind.PRIMARY, 360)?.let {
                                        AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!easy && state.chatOn) ConversationPanel(state, Modifier.width(400.dp).fillMaxHeight(), onSend = { text -> page.send(text) }, onSeen = { page.markRead() }) { whole = true }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    if (whole) TvPanel({ whole = false }, width = 640) {
        WholeConversation(state.shown, onSeen = { page.markRead() })
    }
}

@Composable
private fun Hero(
    container: AppContainer,
    group: WatchGroup,
    state: GroupPageState,
    first: FocusRequester,
    onPlay: (MediaItem) -> Unit,
    onOpenTitle: (String, String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatars(group.others.map { it.name } + stringResource(R.string.group_page_you))
            Text(stringResource(R.string.group_page_watch_group, group.label.text()), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(state.title?.name ?: group.titles.firstOrNull()?.name.orEmpty(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(groupLine(group, withNames = false), color = MaterialTheme.colorScheme.onSurfaceVariant)
        group.party?.let { p -> Text(p.line(System.currentTimeMillis()).text(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val next = state.next
            val titleId = state.titleId
            if (next != null) {
                Button(onClick = { onPlay(next.copy(watchGroupId = group.id)) }, modifier = Modifier.focusRequester(first)) {
                    Text(stringResource(R.string.group_page_play, TogetherRow.shortLabel(next)))
                }
            } else if (!state.loading) {
                Text(stringResource(R.string.group_page_all_watched), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (group.party != null) OutlinedButton(onClick = { container.parties.open(group) }) { Text(stringResource(R.string.watch_partners_group_watch_session)) }
            if (titleId != null) OutlinedButton(onClick = { onOpenTitle(titleId, group.id) }, modifier = if (next == null) Modifier.focusRequester(first) else Modifier) {
                Text(stringResource(R.string.group_page_open_title))
            }
        }
    }
}

@Composable
private fun Avatars(names: List<String>) {
    Row { names.forEachIndexed { i, name -> Avatar(name, 34.dp, Modifier.offset(x = (-8 * i).dp)) } }
}

@Composable
private fun Avatar(name: String, size: Dp, modifier: Modifier = Modifier) {
    val colours = listOf(Color(0xFFE0A25B), Color(0xFF6FC3B2), Color(0xFF7C9CFF), Color(0xFFC98BE0), Color(0xFFE07A7A), Color(0xFF9AD07A))
    Box(
        modifier.size(size).border(2.dp, MaterialTheme.colorScheme.background, CircleShape).background(colours[(name.hashCode() and 0x7fffffff) % colours.size], CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = Color(0xFF10131C), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun WhereEveryoneIs(places: List<MemberPlace>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.group_page_where), style = MaterialTheme.typography.titleMedium)
        places.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val name = if (p.userId == null) stringResource(R.string.group_page_you) else p.name
                Avatar(name, 28.dp)
                Text(name, modifier = Modifier.width(110.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    p.last?.let { stringResource(R.string.group_page_watched_up_to, TogetherRow.shortLabel(it)) } ?: stringResource(R.string.group_page_not_started),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
        }
    }
}

/** The latest of the conversation beside the title, with a message box and the way into the whole of it. */
@Composable
private fun ConversationPanel(state: GroupPageState, modifier: Modifier, onSend: suspend (String) -> dev.nitrate.core.words.Words?, onSeen: () -> Unit, onOpen: () -> Unit) {
    val shown = state.shown
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<dev.nitrate.core.words.Words?>(null) }
    fun send() {
        val words = text
        if (words.isBlank()) return
        text = ""
        scope.launch { error = onSend(words); if (error != null) text = words }
    }
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.group_page_conversation), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            val new = shown?.newCount ?: 0
            if (new > 0) Text(
                stringResource(R.string.group_page_new, new), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val latest = shown?.latest.orEmpty()
            if (latest.isEmpty() && shown?.furtherOn == null) Text(stringResource(R.string.group_page_no_messages), color = MaterialTheme.colorScheme.onSurfaceVariant)
            latest.forEach { MessageLine(it) }
            shown?.furtherOn?.let { FurtherOn(it) }
        }
        error?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }
        TvTextField(
            text, { text = it }, stringResource(R.string.group_page_write), Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (text.isNotBlank()) Button(onClick = { send() }) { Text(stringResource(R.string.group_page_send)) }
            OutlinedButton(onClick = { onSeen(); onOpen() }) { Text(stringResource(R.string.group_page_open_conversation)) }
        }
    }
}

@Composable
private fun MessageLine(line: ConversationLine.Message) {
    val note = line.note
    val who = if (line.mine) stringResource(R.string.group_page_you) else note.userName
    val whenSaid = if (line.between) java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(note.atMs))
    else stringResource(R.string.group_page_at, formatClock(note.positionMs))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Avatar(who, 28.dp)
        Column {
            Text(
                stringResource(R.string.group_page_byline, who, whenSaid), style = MaterialTheme.typography.labelMedium,
                color = if (line.new) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(note.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun FurtherOn(further: dev.nitrate.core.words.Words) {
    Column(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.border, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(further.text(), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.group_page_further_on_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The whole conversation in a side panel: headings where it was said, the latest at the bottom (focused, so the D-pad scrolls up). */
@Composable
private fun WholeConversation(shown: ShownConversation?, onSeen: () -> Unit) {
    val lines = shown?.lines.orEmpty()
    val list = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.scrollToItem(lines.size); onSeen() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.group_page_conversation), style = MaterialTheme.typography.headlineSmall)
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (lines.isEmpty() && shown?.furtherOn == null) item("empty") { Text(stringResource(R.string.group_page_no_messages), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(lines.size) { i ->
                // Each line takes focus so the D-pad moves through the conversation.
                Card(onClick = {}, colors = CardDefaults.colors(containerColor = Color.Transparent), modifier = Modifier.fillMaxWidth()) {
                    Box(Modifier.padding(8.dp)) {
                        when (val line = lines[i]) {
                            is ConversationLine.Heading -> Text(line.words.text().uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            is ConversationLine.Message -> MessageLine(line)
                        }
                    }
                }
            }
            shown?.furtherOn?.let { item("further") { FurtherOn(it) } }
        }
    }
}
