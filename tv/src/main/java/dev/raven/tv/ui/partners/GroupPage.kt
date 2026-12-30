package dev.raven.tv.ui.partners

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.raven.tv.ui.components.fadingEdges
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.raven.android.AppContainer
import dev.raven.android.partners.GroupPage
import dev.raven.android.partners.GroupPageState
import dev.raven.android.partners.MemberPlace
import dev.raven.android.words.text
import dev.raven.core.companion.ConversationLine
import dev.raven.core.companion.ShownConversation
import dev.raven.core.companion.QUICK_REACTIONS
import dev.raven.core.companion.ReactionCount
import dev.raven.core.companion.Reply
import dev.raven.core.companion.TimelineNote
import dev.raven.core.words.words
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.lists.TvDialog
import dev.raven.core.model.ImageKind
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.formatClock
import dev.raven.core.partners.TogetherRow
import dev.raven.core.partners.WatchGroup
import dev.raven.tv.R
import dev.raven.tv.ui.lists.glassPanel
import dev.raven.tv.ui.components.LocalDisplayPrefs
import dev.raven.tv.ui.components.TvTextField
import dev.raven.tv.ui.lists.TvPanel
import dev.raven.tv.ui.theme.Button
import dev.raven.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A watch group's page on TV (titles first): the group's title over its art with Play for the
 * group's next part, where everyone is, the group's titles, and the conversation beside them (the
 * latest, what's new, what's further on counted, a message box writing between parts, and the
 * whole conversation in a side panel). Easy mode leaves out the conversation.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun GroupScreen(
    container: AppContainer,
    groupId: String,
    titleId: String?,
    onPlay: (MediaItem) -> Unit,
    /** Invites and privacy, as the list of groups offers it: with one group the menu opens this page instead. */
    onManage: (() -> Unit)? = null,
    /** After leaving the group from its page (the page has nothing left to show). */
    onLeft: () -> Unit = {},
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
    val partners by container.partners.collectAsState()
    var whole by remember { mutableStateOf(false) }
    var replying by remember { mutableStateOf<TimelineNote?>(null) }
    var choosing by remember { mutableStateOf<ConversationLine.Message?>(null) }
    var problem by remember { mutableStateOf<dev.raven.core.words.Words?>(null) }
    var scheduling by remember { mutableStateOf(false) }
    var inviting by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<dev.raven.core.partners.TogetherChoice.RemoveTitle?>(null) }
    var naming by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    val companion by container.companion.collectAsState()
    val first = remember { FocusRequester() }
    Box(Modifier.fillMaxSize()) {
        state.title?.let { container.server.imageUrl(it, ImageKind.BACKDROP, 1920) }?.let {
            AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background.copy(alpha = 0.85f), MaterialTheme.colorScheme.background.copy(alpha = 0.55f)))))
        Row(Modifier.fillMaxSize().padding(start = 50.dp, end = 58.dp, top = 32.dp, bottom = 32.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            val list = androidx.compose.foundation.lazy.rememberLazyListState()
            // Only as far as it must: Android TV's usual spec holds what's focused a third of the way down, which cut the title off.
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides WhatItMust) {
            LazyColumn(Modifier.weight(1f).fillMaxHeight().fadingEdges(list, 24.dp), list, verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(8.dp)) {
                item("hero") {
                    // Back on its buttons, the page is at its top again, the title whole.
                    Box(Modifier.onFocusChanged { if (it.hasFocus) scope.launch { list.animateScrollToItem(0) } }) {
                        Hero(container, page, group, state, first, onPlay, onOpenTitle, onSchedule = { scheduling = true }, onOptions = { options = true })
                    }
                }
                if (state.places.isNotEmpty()) item("where") { WhereEveryoneIs(state.places) }
                item("titles") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.group_page_titles), style = MaterialTheme.typography.titleMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                            items(state.each, key = { it.id }) { of ->
                                val t = of.titles.first()
                                val name = groupTitleName(of)
                                val live = dev.raven.core.partners.SessionTitles.plays(of, partners, System.currentTimeMillis())
                                val liveWord = stringResource(R.string.group_page_live_session)
                                Column(Modifier.width(96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Card(
                                        onClick = { if (of.id == group.id) onOpenTitle(t.id, of.id) else shownTitle = of.id },
                                        modifier = Modifier.width(96.dp).height(144.dp).semantics { contentDescription = name; if (live) stateDescription = liveWord; if (state.each.size > 1) selected = of.id == group.id },
                                        shape = CardDefaults.shape(MaterialTheme.shapes.medium),
                                        border = themedCardFrame(),
                                    ) {
                                        Box {
                                            GroupCover(state.covers[t.id]?.let { container.server.imageUrl(it, ImageKind.PRIMARY, 360) }, t.name)
                                            if (live) Text(
                                                liveWord, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary, maxLines = 2,
                                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(MaterialTheme.colorScheme.primary).padding(horizontal = 4.dp, vertical = 3.dp).clearAndSetSemantics {},
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            )
                                        }
                                    }
                                    // One title both ways has the same poster twice: said under them (the poster itself is read out by it).
                                    if (state.each.size > 1) TitleCaption(name, shown = of.id == group.id)
                                }
                            }
                        }
                    }
                }
            }
            }
            if (!easy && state.chatOn) ConversationPanel(
                state, Modifier.width(330.dp), replying, problem,
                onStopReplying = { replying = null },
                onSend = { text -> page.send(text, replying).also { if (it == null) replying = null } },
                onSeen = { page.markRead() },
            ) { whole = true }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    // The group's own buttons: here only (the list of groups and Invites and privacy don't repeat them).
    if (options) dev.raven.tv.ui.lists.TvDialog({ options = false }, width = 420) {
        val top = remember { FocusRequester() }
        Text(stringResource(R.string.group_page_options), style = MaterialTheme.typography.headlineSmall)
        val choices = listOfNotNull(
            stringResource(R.string.watch_partners_invite_someone) to { inviting = true },
            if (!easy) stringResource(R.string.group_page_add_title) to { adding = true } else null,
            // The title shown, while the group has another to keep.
            group.titles.firstOrNull()?.takeIf { !easy && state.each.size > 1 }?.let { t ->
                dev.raven.core.partners.TogetherChoice.RemoveTitle(group, t.id, groupTitleName(group)).let { c -> c.label.text() to { removing = c } }
            },
            if (!easy && companion?.features?.contains(dev.raven.core.stats.GroupStats.FEATURE) == true) stringResource(R.string.group_stats_open) to { stats = true } else null,
            if (companion?.features?.contains(dev.raven.core.partners.WatchPartners.NAMES_FEATURE) == true)
                stringResource(if (group.name.isBlank()) R.string.group_name_add else R.string.group_name_change) to { naming = true } else null,
            onManage?.let { manage -> stringResource(R.string.watch_groups_manage) to { manage() } },
            stringResource(R.string.watch_partners_leave) to { leaving = true },
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEachIndexed { i, (name, run) ->
                OutlinedButton(onClick = { options = false; run() }, modifier = if (i == 0) Modifier.focusRequester(top) else Modifier) { Text(name) }
            }
        }
        dev.raven.tv.ui.lists.TakeFocus(top)
    }
    if (adding) AddTitlesDialog(container, state.whole ?: group) { adding = false }
    removing?.let { c ->
        RemoveTitleDialog(container, c, onDismiss = { removing = null }) {
            removing = null
            shownTitle = page.afterRemoving(c.group.id)
            // Its buttons are another title's now: Play first again.
            scope.launch { delay(80); runCatching { first.requestFocus() } }
        }
    }
    if (naming) GroupNameDialog(container, state.whole ?: group) { naming = false }
    if (scheduling) ScheduleChangeDialog(container, group) { scheduling = false }
    if (stats) TvPanel({ stats = false }, width = 640) { GroupStatsPanel(container, group.id) }
    if (inviting) WatchWithDialog(container, MediaItem(group.seriesId, group.seriesName, ItemKind.SERIES), group.id) { inviting = false }
    if (leaving) LeaveGroupDialog(container, group, onDismiss = { leaving = false }, onLeft = { leaving = false; onLeft() })
    if (whole) TvPanel({ whole = false }, width = 640) {
        WholeConversation(state.shown, onSeen = { page.markRead() }, onChoose = if (page.reactionsOn || page.repliesOn) ({ choosing = it }) else null)
    }
    choosing?.let { line ->
        MessageChoices(
            line, reactions = page.reactionsOn, reply = page.repliesOn,
            onReact = { emoji ->
                choosing = null
                scope.launch { problem = page.react(line.note, emoji, line.reactions.none { it.emoji == emoji && it.mine }) }
            },
            onReply = { choosing = null; whole = false; replying = line.note },
        ) { choosing = null }
    }
}

/** What the group is called, for everyone in it: any member changes it, with no vote; emptied, it goes by its people again. */
@Composable
internal fun GroupNameDialog(container: AppContainer, group: WatchGroup, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(group.name) }
    var error by remember { mutableStateOf<String?>(null) }
    val field = remember { FocusRequester() }
    fun save() { scope.launch { error = container.renameGroup(group.id, name); if (error == null) onDismiss() } }
    TvDialog(onDismiss) {
        Text(stringResource(if (group.name.isBlank()) R.string.group_name_add else R.string.group_name_change), style = MaterialTheme.typography.headlineSmall)
        TvTextField(
            name, { name = it.take(dev.raven.core.partners.WatchPartners.NAME_LENGTH) }, stringResource(R.string.group_name_field), Modifier.fillMaxWidth().focusRequester(field),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words), keyboardActions = KeyboardActions(onDone = { save() }),
        )
        Text(stringResource(R.string.group_name_about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { save() }) { Text(stringResource(R.string.group_name_save)) }
            OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.group_name_cancel)) }
        }
        TakeFocus(field)
    }
}

@Composable
private fun Hero(
    container: AppContainer,
    page: GroupPage,
    group: WatchGroup,
    state: GroupPageState,
    first: FocusRequester,
    onPlay: (MediaItem) -> Unit,
    onOpenTitle: (String, String) -> Unit,
    onSchedule: () -> Unit,
    onOptions: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatars(group.others.map { it.name } + stringResource(R.string.group_page_you))
            val whole = state.whole ?: group
            Text(if (whole.name.isBlank()) stringResource(R.string.group_page_watch_group, whole.label.text()) else stringResource(R.string.group_page_named, whole.name, whole.label.text()), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(state.title?.name ?: group.titles.firstOrNull()?.name.orEmpty(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(groupLine(group, withNames = false), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val info = container.partners.collectAsState().value
        val scope = rememberCoroutineScope()
        var said by remember(group.id) { mutableStateOf<String?>(null) }
        val standings = container.groupStandings.collectAsState().value
        TogetherRow.sessionLine(group, info, System.currentTimeMillis())?.let { Text(it.text(), color = MaterialTheme.colorScheme.primary) }
        state.next?.let { TogetherRow.releaseLine(it.copy(watchGroupId = group.id), info, standings) }?.let { Text(it.text(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        group.pending?.let { p -> Text(stringResource(R.string.watch_partners_asks, p.fromName, p.proposed.label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        // Someone in the group can't open one of its titles here (library access, parental rating).
        (state.whole ?: group).titles.distinctBy { it.id }.mapNotNull { it.reachNote }.forEach { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
        state.problem?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }
        // Everything to do, together, wrapping where a long name needs the room.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val next = state.next
            val titleId = state.titleId
            if (next != null) {
                Button(onClick = { onPlay(next.copy(watchGroupId = group.id)) }, modifier = Modifier.focusRequester(first)) {
                    Text(stringResource(R.string.group_page_play, TogetherRow.shortLabel(next)))
                }
                if (info != null && page.canPlayInSession(state, System.currentTimeMillis())) OutlinedButton(onClick = {
                    // The button goes once it's done: focus goes to Play first.
                    runCatching { first.requestFocus() }
                    scope.launch { said = page.playInSession() }
                }) { Text(stringResource(R.string.group_page_play_in_session)) }
            } else if (!state.loading && state.problem == null) {
                Text(stringResource(R.string.group_page_all_watched), modifier = Modifier.align(Alignment.CenterVertically), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (group.party != null) OutlinedButton(onClick = { container.parties.open(group) }) { Text(stringResource(R.string.watch_partners_group_watch_session)) }
            val opens = titleId != null && state.problem == null
            if (titleId != null && opens) OutlinedButton(onClick = { onOpenTitle(titleId, group.id) }, modifier = if (next == null) Modifier.focusRequester(first) else Modifier) {
                Text(stringResource(R.string.group_page_open_title))
            }
            OutlinedButton(onClick = onSchedule, modifier = if (next == null && !opens) Modifier.focusRequester(first) else Modifier) { Text(stringResource(R.string.watch_partners_schedule)) }
            OutlinedButton(onClick = onOptions) { Text(stringResource(R.string.group_page_options)) }
        }
        said?.let { Text(it, Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }) }
    }
}

@Composable
private fun Avatars(names: List<String>) {
    Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) { names.forEach { Avatar(it, 34.dp) } }
}

@Composable
private fun Avatar(name: String, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).border(2.dp, MaterialTheme.colorScheme.background, CircleShape).background(dev.raven.showviews.personColour(name), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = dev.raven.showviews.PersonInk, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun WhereEveryoneIs(places: List<MemberPlace>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.group_page_where), style = MaterialTheme.typography.titleMedium)
        // Side by side: a group of two takes one line, and the titles stay on the first screen.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            places.forEach { p ->
                Row(Modifier.width(180.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val name = if (p.userId == null) stringResource(R.string.group_page_you) else p.name
                    Avatar(name, 32.dp)
                    Column {
                        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            p.last?.let { stringResource(R.string.group_page_watched_up_to, TogetherRow.shortLabel(it)) } ?: stringResource(R.string.group_page_not_started),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Scrolls only as far as shows what's focused. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val WhatItMust = object : androidx.compose.foundation.gestures.BringIntoViewSpec {}

/** A title's cover filling its card, whole whatever its shape; its name where there's no picture. */
@Composable
internal fun GroupCover(url: String?, name: String) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (url != null) AsyncImage(url, null, contentScale = dev.raven.showviews.look.CoverScale, modifier = Modifier.fillMaxSize())
        else Text(name, Modifier.padding(8.dp), style = MaterialTheme.typography.labelMedium, maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** The latest of the conversation beside the title, with a message box and the way into the whole of it. */
@Composable
private fun ConversationPanel(
    state: GroupPageState,
    modifier: Modifier,
    replying: TimelineNote?,
    problem: dev.raven.core.words.Words?,
    onStopReplying: () -> Unit,
    onSend: suspend (String) -> dev.raven.core.words.Words?,
    onSeen: () -> Unit,
    onOpen: () -> Unit,
) {
    val shown = state.shown
    val empty = shown?.latest.isNullOrEmpty() && shown?.furtherOn == null
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<dev.raven.core.words.Words?>(null) }
    fun send() {
        val words = text
        if (words.isBlank()) return
        text = ""
        scope.launch { error = onSend(words); if (error != null) text = words }
    }
    Column(
        // Nothing written yet: only as tall as its words, not an empty column down the page.
        modifier.then(if (empty) Modifier else Modifier.fillMaxHeight()).glassPanel().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.group_page_conversation), style = MaterialTheme.typography.titleMedium)
                // Each of the group's titles has a conversation of its own: which one this is.
                if (state.each.size > 1) state.group?.let { Text(stringResource(R.string.group_page_conversation_about, groupTitleName(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            val new = shown?.newCount ?: 0
            if (new > 0) Text(
                stringResource(R.string.group_page_new, new), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.background(MaterialTheme.colorScheme.primary, dev.raven.tv.ui.theme.pillShape()).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        if (empty) Text(stringResource(if (state.conversation == null) R.string.watch_partners_loading else R.string.group_page_no_messages), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            // The newest always whole: what there's no room for goes from the top.
            val lines = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.weight(1f).fadingEdges(lines, 24.dp, reversed = true), lines, reverseLayout = true, userScrollEnabled = false, verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Top)) {
                val latest = shown?.latest.orEmpty().asReversed()
                items(latest) { MessageLine(it) }
            }
            shown?.furtherOn?.let { FurtherOn(it) }
        }
        (error ?: problem)?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }
        replying?.let { note ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.group_page_replying_to, note.userName), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(note.text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClick = onStopReplying) { Text(stringResource(R.string.group_page_stop_replying)) }
            }
        }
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

/** A message as the chat draws it (show-views `ChatBubble`), in a run with those [before] and [after] it; [focused]: the theme's focus mark round it. */
@Composable
internal fun MessageLine(line: ConversationLine.Message, before: ConversationLine.Message? = null, after: ConversationLine.Message? = null, focused: Boolean = false) {
    val note = line.note
    val tokens = dev.raven.tv.ui.theme.LocalThemeTokens.current
    val who = if (line.mine) stringResource(R.string.group_page_you) else note.userName
    val whenSaid = if (line.between) java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(note.atMs))
    else stringResource(R.string.group_page_at, formatClock(note.positionMs))
    dev.raven.showviews.ChatBubble(
        dev.raven.core.partners.SessionPerson(note.userId, note.userName),
        byline = stringResource(R.string.group_page_byline, who, whenSaid),
        text = dev.raven.core.companion.Notes.text(note).text(),
        reaction = note.kind == dev.raven.core.companion.ChatKind.REACTION, mine = line.mine, new = line.new,
        first = !dev.raven.core.companion.ChatRuns.joins(before, line), last = !dev.raven.core.companion.ChatRuns.joins(line, after),
        style = dev.raven.showviews.ChatBubbleStyle(
            name = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            text = MaterialTheme.typography.bodyMedium, emojiSp = 34f, face = 28.dp, corner = tokens.cornerLarge.dp,
            accent = MaterialTheme.colorScheme.primary, maxWidth = 300.dp, maxLines = 6,
        ),
        frame = if (focused) androidx.compose.foundation.BorderStroke(tokens.focusWidth.dp.coerceIn(2.dp, 3.dp), Color(tokens.focus)) else null,
        reply = line.reply?.let { { ReplyQuote(it) } },
        reactions = line.reactions.takeIf { it.isNotEmpty() }?.let { { Reactions(it) } },
    )
}

/** A card's focus frame in the theme's focus colour and width, in its medium corner. */
@Composable
internal fun themedCardFrame(): androidx.tv.material3.CardBorder {
    val tokens = dev.raven.tv.ui.theme.LocalThemeTokens.current
    return CardDefaults.border(
        focusedBorder = androidx.tv.material3.Border(
            androidx.compose.foundation.BorderStroke(tokens.focusWidth.dp.coerceAtLeast(2.dp), Color(tokens.focus)), shape = MaterialTheme.shapes.medium,
        ),
    )
}

/**
 * A message that takes focus (the D-pad moves through the conversation; OK offers reactions and
 * Reply): the whole line, so ▲ and ▼ find it at either side, with the theme's focus mark drawn round its bubble.
 */
@Composable
internal fun FocusableMessage(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable (focused: Boolean) -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val words = MaterialTheme.colorScheme.onSurface
    androidx.tv.material3.Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        interactionSource = interaction,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.compose.ui.graphics.RectangleShape),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent, contentColor = words, focusedContainerColor = Color.Transparent, focusedContentColor = words,
            pressedContainerColor = Color.Transparent, pressedContentColor = words,
        ),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) { Box(Modifier.padding(2.dp)) { content(focused) } }
}

/** The message a reply answers: quoted when the user has reached it, else only who wrote it. */
@Composable
internal fun ReplyQuote(reply: Reply) {
    Row(Modifier.padding(vertical = 4.dp).height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
        Column(Modifier.padding(start = 8.dp)) {
            when (reply) {
                is Reply.Quoted -> {
                    Text(reply.note.userName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(reply.note.text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is Reply.FurtherOn -> Text(words("conversation_reply_further_on", reply.userName).text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Reply.Gone -> Text(words("conversation_reply_gone").text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A message's reactions ("emoji 2"), the user's own lit. */
@Composable
private fun Reactions(reactions: List<ReactionCount>) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        reactions.forEach { r ->
            Row(
                Modifier.background(if (r.mine) androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.primary, 0.45f) else MaterialTheme.colorScheme.surfaceVariant, dev.raven.tv.ui.theme.pillShape())
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(r.emoji, style = MaterialTheme.typography.labelMedium)
                Text(r.count.toString(), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** OK on a message in the whole conversation: the quick reactions (the user's own lit) and Reply. Focus starts on the first reaction. */
@Composable
internal fun MessageChoices(
    line: ConversationLine.Message,
    reactions: Boolean,
    reply: Boolean,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    val yours = stringResource(R.string.group_page_reaction_yours)
    TvDialog(onDismiss) {
        Text(stringResource(R.string.group_page_message_choices), style = MaterialTheme.typography.headlineSmall)
        Text(line.note.text, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (reactions) {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QUICK_REACTIONS.forEachIndexed { i, emoji ->
                    val mine = line.reactions.any { it.emoji == emoji && it.mine }
                    val look = Modifier.semantics { if (mine) stateDescription = yours }
                    if (mine) Button(onClick = { onReact(emoji) }, modifier = look.then(if (i == 0) Modifier.focusRequester(first) else Modifier)) { Text(emoji) }
                    else OutlinedButton(onClick = { onReact(emoji) }, modifier = look.then(if (i == 0) Modifier.focusRequester(first) else Modifier)) { Text(emoji) }
                }
            }
        }
        if (reply) OutlinedButton(onClick = onReply, modifier = if (!reactions) Modifier.focusRequester(first) else Modifier) { Text(stringResource(R.string.group_page_reply)) }
    }
    TakeFocus(first)
}

@Composable
private fun FurtherOn(further: dev.raven.core.words.Words) {
    Column(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.border, MaterialTheme.shapes.medium).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(further.text(), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.group_page_further_on_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The whole conversation in a side panel: headings where it was said, the latest at the bottom (focused, so the D-pad scrolls up). */
@Composable
private fun WholeConversation(shown: ShownConversation?, onSeen: () -> Unit, onChoose: ((ConversationLine.Message) -> Unit)?) {
    val lines = shown?.lines.orEmpty()
    val list = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.scrollToItem(lines.size); onSeen() }
    val colours = remember(lines) { dev.raven.showviews.coloursFor(lines.filterIsInstance<ConversationLine.Message>().map { it.note.userName }) }
    androidx.compose.runtime.CompositionLocalProvider(dev.raven.showviews.LocalPeopleColours provides colours) { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.group_page_conversation), style = MaterialTheme.typography.headlineSmall)
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (lines.isEmpty() && shown?.furtherOn == null) item("empty") { Text(stringResource(R.string.group_page_no_messages), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(lines.size) { i ->
                when (val line = lines[i]) {
                    is ConversationLine.Heading -> Text(
                        line.words.text().uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp, top = 6.dp),
                    )
                    // Each message takes focus so the D-pad moves through the conversation; OK reacts or replies.
                    is ConversationLine.Message -> FocusableMessage(onClick = { onChoose?.invoke(line) }) { focused ->
                        MessageLine(line, lines.getOrNull(i - 1) as? ConversationLine.Message, lines.getOrNull(i + 1) as? ConversationLine.Message, focused)
                    }
                }
            }
            shown?.furtherOn?.let { item("further") { FurtherOn(it) } }
        }
    } }
}

/**
 * The menu's Watch groups stop (with more than one group; one group opens its page straight away):
 * each group as its first title's poster with who's in it, OK opening the group's page (where its
 * own buttons are), Watch something with someone, and Invites and privacy (with how many invitations wait).
 */
@Composable
fun WatchGroupsScreen(container: AppContainer, onOpenGroup: (groupId: String) -> Unit, onManage: () -> Unit) {
    val info by container.partners.collectAsState()
    LaunchedEffect(Unit) { container.refreshPartners() }
    val groups = info?.whole.orEmpty()
    val ids = groups.map { it.titles.firstOrNull()?.id ?: it.seriesId }
    val covers by androidx.compose.runtime.produceState(emptyMap<String, MediaItem>(), ids) { value = dev.raven.android.partners.groupCovers(container.server, ids) }
    var starting by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    // The cards' row runs to the screen's edges (its padding inside it), so a focused card grows without being clipped.
    Column(Modifier.fillMaxSize().padding(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.watch_groups_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 58.dp))
        if (groups.isEmpty()) Text(
            if (info == null) stringResource(R.string.watch_partners_loading) else stringResource(R.string.watch_partners_none_yet),
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 58.dp),
        )
        // The buttons below take their room first: long names never squash them.
        LazyRow(Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(28.dp), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 20.dp)) {
            items(groups, key = { it.id }) { g ->
                val names = g.titleNames.text()
                val people = g.label.text()
                val spoken = if (g.name.isBlank()) stringResource(R.string.watch_groups_card, names, people) else stringResource(R.string.watch_groups_card_named, g.name, names, people)
                Column(Modifier.width(150.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Card(
                        onClick = { onOpenGroup(g.id) },
                        modifier = Modifier.width(120.dp).height(180.dp).semantics { contentDescription = spoken }
                            .then(if (g.id == groups.first().id) Modifier.focusRequester(first) else Modifier),
                        shape = CardDefaults.shape(MaterialTheme.shapes.medium),
                        border = themedCardFrame(),
                    ) {
                        val id = g.titles.firstOrNull()?.id ?: g.seriesId
                        GroupCover(covers[id]?.let { container.server.imageUrl(it, ImageKind.PRIMARY, 400) }, g.titles.firstOrNull()?.name ?: g.seriesName)
                    }
                    if (g.name.isNotBlank()) Text(g.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
                    Text(names, style = if (g.name.isBlank()) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = if (g.name.isBlank()) 10.dp else 0.dp))
                    Avatars(g.others.map { it.name })
                    Text(stringResource(R.string.watch_partners_with_label, people), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.padding(horizontal = 58.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { starting = true }, modifier = if (groups.isEmpty()) Modifier.focusRequester(first) else Modifier) {
                Text(stringResource(R.string.watch_partners_watch_something))
            }
            OutlinedButton(onClick = onManage) { Text(stringResource(R.string.watch_groups_manage)) }
            val waiting = info?.incoming.orEmpty().size
            if (waiting > 0) Text(pluralStringResource(R.plurals.watch_groups_invitations_waiting, waiting, waiting), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    LaunchedEffect(groups.isEmpty()) { delay(80); runCatching { first.requestFocus() } }
    if (starting) StartTogetherDialog(container) { starting = false }
}

@Composable
private fun TitleCaption(name: String, shown: Boolean) = Text(
    name, style = MaterialTheme.typography.bodySmall, color = if (shown) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    fontWeight = if (shown) FontWeight.Bold else null, maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    modifier = Modifier.clearAndSetSemantics {},
)

/** One of a group's titles as its page lists them: its name, with "(broadcast schedule)" beside one at the group's own pace. */
@Composable
internal fun groupTitleName(of: WatchGroup): String =
    of.titles.first().name.let { if (of.besideOwnPace) dev.raven.core.words.words("partners_on_broadcast", it).text() else it }
