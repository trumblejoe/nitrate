package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.sp
import dev.nitrate.core.companion.QUICK_REACTIONS
import dev.nitrate.core.companion.ReactionCount
import dev.nitrate.core.companion.Reply
import dev.nitrate.core.companion.TimelineNote
import dev.nitrate.mobile.ui.res.group_page_message_choices
import dev.nitrate.mobile.ui.res.group_page_reaction_yours
import dev.nitrate.mobile.ui.res.group_page_reply
import dev.nitrate.mobile.ui.res.group_page_replying_to
import dev.nitrate.mobile.ui.res.group_page_stop_replying
import dev.nitrate.android.partners.GroupPage
import dev.nitrate.android.partners.GroupPageState
import dev.nitrate.android.partners.MemberPlace
import dev.nitrate.android.words.text
import dev.nitrate.core.companion.ConversationLine
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.partners.TogetherRow
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.stats.GroupStats
import dev.nitrate.mobile.platform.formatDateTime
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.group_page_add_titles
import dev.nitrate.mobile.ui.res.group_page_all_watched
import dev.nitrate.mobile.ui.res.group_page_at
import dev.nitrate.mobile.ui.res.group_page_byline
import dev.nitrate.mobile.ui.res.group_page_conversation
import dev.nitrate.mobile.ui.res.group_page_conversation_about
import dev.nitrate.mobile.ui.res.group_page_further_on_detail
import dev.nitrate.mobile.ui.res.group_page_invite
import dev.nitrate.mobile.ui.res.group_page_leave
import dev.nitrate.mobile.ui.res.group_page_message
import dev.nitrate.mobile.ui.res.group_page_new
import dev.nitrate.mobile.ui.res.group_page_no_messages
import dev.nitrate.mobile.ui.res.group_page_not_found
import dev.nitrate.mobile.ui.res.group_page_not_started
import dev.nitrate.mobile.ui.res.group_page_open_conversation
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.group_page_play
import dev.nitrate.mobile.ui.res.group_page_remove
import dev.nitrate.mobile.ui.res.group_page_schedule
import dev.nitrate.mobile.ui.res.group_page_send
import dev.nitrate.mobile.ui.res.group_page_titles
import dev.nitrate.mobile.ui.res.group_page_watch_together
import dev.nitrate.mobile.ui.res.group_page_watched_up_to
import dev.nitrate.mobile.ui.res.group_page_watch_group
import dev.nitrate.mobile.ui.res.group_name_add
import dev.nitrate.mobile.ui.res.group_name_change
import dev.nitrate.mobile.ui.res.group_name_field
import dev.nitrate.mobile.ui.res.group_name_about
import dev.nitrate.mobile.ui.res.group_name_save
import dev.nitrate.mobile.ui.res.group_name_cancel
import dev.nitrate.mobile.ui.res.group_page_named
import dev.nitrate.mobile.ui.res.watch_groups_card_named
import dev.nitrate.mobile.ui.res.group_page_where
import dev.nitrate.mobile.ui.res.group_page_you
import dev.nitrate.mobile.ui.res.group_stats_open
import dev.nitrate.mobile.ui.res.watch_partners_group_session
import dev.nitrate.mobile.ui.res.group_page_live_session
import dev.nitrate.mobile.ui.res.group_page_play_in_session
import dev.nitrate.mobile.ui.res.watch_partners_leave
import dev.nitrate.mobile.ui.res.watch_partners_leave_last
import dev.nitrate.mobile.ui.res.watch_partners_leave_others
import dev.nitrate.mobile.ui.res.watch_partners_leave_title
import dev.nitrate.mobile.ui.res.watch_partners_loading
import dev.nitrate.mobile.ui.res.watch_partners_no_groups
import dev.nitrate.mobile.ui.res.watch_groups_card
import dev.nitrate.mobile.ui.res.watch_groups_manage
import dev.nitrate.mobile.ui.res.watch_groups_title
import dev.nitrate.mobile.ui.res.watch_groups_invitations_waiting
import dev.nitrate.mobile.ui.res.watch_partners_start
import dev.nitrate.mobile.ui.res.watch_partners_asks
import org.jetbrains.compose.resources.pluralStringResource
import dev.nitrate.mobile.ui.res.watch_partners_stay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * A watch group's page (phone, tablet, iPhone, Windows): the group's title over its art, Play for
 * the group's next part, the group's business (Watch together, Schedule, Invite, Add titles, Leave),
 * the latest of the group's conversation (opening [GroupConversationScreen]), where everyone is,
 * and the group's titles. Easy mode leaves out the conversation (no chat there).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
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
    var removing by remember { mutableStateOf<dev.nitrate.core.partners.TogetherChoice.RemoveTitle?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf(false) }
    val companion by container.companion.collectAsState()
    val scope = rememberCoroutineScope()
    val inGroup = actions.fromGroup(group.id)
    val partners by container.partners.collectAsState()
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item("hero") { GroupHero(actions, group, state) }
        if (state.each.size > 1) item("titles-tabs") {
            val ids = state.each.map { it.id }
            PillTabs(state.each.map { groupTitleName(it) }, ids.indexOf(group.id).coerceAtLeast(0), { shownTitle = ids[it] }, Modifier.padding(top = 12.dp))
        }
        item("play") {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val next = state.next
                if (next != null) {
                    PillButton(
                        stringResource(Res.string.group_page_play, TogetherRow.shortLabel(next)), Icons.Filled.PlayArrow, primary = true,
                        onClick = { inGroup.play(next.copy(watchGroupId = group.id), false) }, modifier = Modifier.fillMaxWidth(),
                    )
                    if (partners != null && page.canPlayInSession(state, dev.nitrate.android.nowMs())) PillButton(
                        stringResource(Res.string.group_page_play_in_session), null, primary = false,
                        onClick = { scope.launch { page.playInSession()?.let(platform.toast) } }, modifier = Modifier.fillMaxWidth(),
                    )
                } else if (state.problem != null) {
                    Text(state.problem?.text().orEmpty(), color = MaterialTheme.colorScheme.error)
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
                    items(state.each, key = { it.id }) { of ->
                        val t = of.titles.first()
                        val name = groupTitleName(of)
                        val live = dev.nitrate.core.partners.SessionTitles.plays(of, partners, dev.nitrate.android.nowMs())
                        val liveWord = stringResource(Res.string.group_page_live_session)
                        Column(Modifier.width(104.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            Modifier.width(104.dp).height(156.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable(onClickLabel = name) { openInGroup(actions, of.id, t.id) }.semantics { contentDescription = name; if (live) stateDescription = liveWord },
                        ) {
                            GroupCover(state.covers[t.id]?.let { actions.server.imageUrl(it, ImageKind.PRIMARY, 320) }, t.name)
                            if (live) Text(
                                liveWord, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(MaterialTheme.colorScheme.primary).padding(horizontal = 4.dp, vertical = 3.dp).clearAndSetSemantics {},
                            )
                        }
                        // One title both ways has the same poster twice: said under them (the poster itself is read out by it).
                        if (state.each.size > 1) Text(
                            name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                        }
                    }
                }
                FlowRow(Modifier.padding(horizontal = 4.dp)) {
                    if (!easy && companion?.features?.contains(GroupStats.FEATURE) == true) TextButton(onClick = { stats = true }) { Text(stringResource(Res.string.group_stats_open)) }
                    if (companion?.features?.contains(dev.nitrate.core.partners.WatchPartners.NAMES_FEATURE) == true) TextButton(onClick = { naming = true }) {
                        Text(stringResource(if (group.name.isBlank()) Res.string.group_name_add else Res.string.group_name_change))
                    }
                    // The title shown, while the group has another to keep.
                    group.titles.firstOrNull()?.takeIf { !easy && state.each.size > 1 }?.let { t ->
                        val remove = dev.nitrate.core.partners.TogetherChoice.RemoveTitle(group, t.id, groupTitleName(group))
                        TextButton(onClick = { removing = remove }) { Text(remove.label.text(), color = MaterialTheme.colorScheme.error) }
                    }
                    if (!easy) TextButton(onClick = { leaving = true }) {
                        Text(stringResource(Res.string.group_page_leave), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { actions.nav.navigate(WatchPartnersRoute) }) { Text(stringResource(Res.string.watch_groups_manage)) }
                }
            }
        }
    }

    if (together) state.next?.let { next -> TogetherChoicesSheet(actions, next.copy(watchGroupId = group.id), onStart = {}, onDismiss = { together = false }) }
    if (naming) GroupNameDialog(actions, state.whole ?: group) { naming = false }
    if (schedule) ScheduleChangeDialog(actions, group) { schedule = false }
    if (stats) NitrateSheet(onDismissRequest = { stats = false }, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) { GroupStatsContent(actions, group.id) }
    if (inviting) WatchWithDialog(actions, dev.nitrate.core.model.MediaItem(group.seriesId, group.seriesName, dev.nitrate.core.model.ItemKind.SERIES), group.id) { inviting = false }
    if (adding) AddTitlesDialog(actions, state.whole ?: group) { adding = false }
    removing?.let { c ->
        var error by remember(c) { mutableStateOf<String?>(null) }
        NitrateDialog(
            onDismissRequest = { removing = null },
            title = { Text(c.question.text()) },
            text = { Column { Text(c.about.text()); error?.let { Text(it, color = MaterialTheme.colorScheme.error) } } },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val e = container.runTogether(c)
                        if (e != null) error = e else { removing = null; shownTitle = page.afterRemoving(c.group.id) }
                    }
                }) { Text(stringResource(Res.string.group_page_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    if (leaving) NitrateDialog(
        onDismissRequest = { leaving = false },
        title = { Text(stringResource(Res.string.watch_partners_leave_title, (state.whole ?: group).titleNames.text(), (state.whole ?: group).label.text())) },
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

/** What the group is called, for everyone in it: any member changes it, with no vote; emptied, it goes by its people again. */
@Composable
fun GroupNameDialog(actions: AppActions, group: WatchGroup, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(group.name) }
    var error by remember { mutableStateOf<String?>(null) }
    fun save() { scope.launch { error = actions.container.renameGroup(group.id, name); if (error == null) onDismiss() } }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (group.name.isBlank()) Res.string.group_name_add else Res.string.group_name_change)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    name, { name = it.take(dev.nitrate.core.partners.WatchPartners.NAME_LENGTH) }, label = { Text(stringResource(Res.string.group_name_field)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { save() }),
                )
                Text(stringResource(Res.string.group_name_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { save() }) { Text(stringResource(Res.string.group_name_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.group_name_cancel)) } },
    )
}

@Composable
private fun GroupHero(actions: AppActions, group: WatchGroup, state: GroupPageState) {
    val title = state.title
    Box(Modifier.fillMaxWidth().height(300.dp)) {
        // A playlist's own picture often has its name on it, which would run into the words here: its next title's backdrop instead.
        title?.let {
            actions.server.imageUrl(it, ImageKind.BACKDROP, 1280)
                ?: if (it.kind == dev.nitrate.core.model.ItemKind.PLAYLIST) (state.next ?: state.parts.firstOrNull())?.let { part -> actions.server.imageUrl(part, ImageKind.BACKDROP, 1280) }
                else actions.server.imageUrl(it, ImageKind.PRIMARY, 720)
        }?.let {
            AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(scrim(0.15f), scrim(0.6f), MaterialTheme.colorScheme.background))))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = ScreenPadding, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Avatars(group.others.map { it.name } + stringResource(Res.string.group_page_you))
                val whole = state.whole ?: group
                Text(if (whole.name.isBlank()) stringResource(Res.string.group_page_watch_group, whole.label.text()) else stringResource(Res.string.group_page_named, whole.name, whole.label.text()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(state.title?.name ?: group.titles.firstOrNull()?.name.orEmpty(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(groupLine(group, withNames = false), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val info = actions.container.partners.collectAsState().value
            val standings = actions.container.groupStandings.collectAsState().value
            TogetherRow.sessionLine(group, info, dev.nitrate.android.nowMs())?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = accentColor()) }
            state.next?.let { TogetherRow.releaseLine(it.copy(watchGroupId = group.id), info, standings) }?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            group.pending?.let { p -> Text(stringResource(Res.string.watch_partners_asks, p.fromName, p.proposed.label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // Someone in the group can't open one of its titles here (library access, parental rating).
            (state.whole ?: group).titles.distinctBy { it.id }.mapNotNull { it.reachNote }.forEach { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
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
    Box(
        modifier.size(size).border(2.dp, MaterialTheme.colorScheme.background, CircleShape).background(dev.nitrate.showviews.personColour(name), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = dev.nitrate.showviews.PersonInk, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
    }
}

/** The latest of the conversation, opening the whole of it. */
@Composable
private fun ConversationCard(state: GroupPageState, modifier: Modifier, onOpen: () -> Unit) {
    val shown = state.shown
    val open = stringResource(Res.string.group_page_open_conversation)
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClickLabel = open, onClick = onOpen).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.group_page_conversation), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                // Each of the group's titles has a conversation of its own: which one this is.
                if (state.each.size > 1) state.group?.let { Text(stringResource(Res.string.group_page_conversation_about, groupTitleName(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            val new = shown?.newCount ?: 0
            if (new > 0) Text(
                stringResource(Res.string.group_page_new, new), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.background(accentColor(), pillShape()).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        val latest = shown?.latest.orEmpty()
        if (latest.isEmpty() && shown?.furtherOn == null) Text(stringResource(if (state.conversation == null) Res.string.watch_partners_loading else Res.string.group_page_no_messages), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
 * and a message box writing between episodes (never popping up while watching). Tapping a message
 * offers the quick reactions and Reply (Companion `notereactions`, `notereplies`); a message's
 * reactions show under it, and tapping one leaves or takes back the user's own. Opening it marks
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
    var replying by remember { mutableStateOf<TimelineNote?>(null) }
    var choosing by remember { mutableStateOf<ConversationLine.Message?>(null) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val lines = shown?.lines.orEmpty()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.scrollToItem(lines.size) }
    val canChoose = page.reactionsOn || page.repliesOn
    fun send() {
        val words = text
        val answering = replying
        text = ""
        replying = null
        scope.launch {
            error = page.send(words, answering)
            if (error != null) {
                text = words
                replying = answering
            }
        }
    }
    fun react(note: TimelineNote, emoji: String, on: Boolean) {
        scope.launch { error = page.react(note, emoji, on) }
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
                    is ConversationLine.Message -> MessageBubble(
                        line,
                        onChoose = if (canChoose) ({ choosing = line }) else null,
                        onReaction = if (page.reactionsOn) ({ r -> react(line.note, r.emoji, !r.mine) }) else null,
                    )
                }
            }
            shown?.furtherOn?.let { further ->
                item("further") {
                    Row(
                        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium).padding(12.dp),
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
        replying?.let { note ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(stringResource(Res.string.group_page_replying_to, if (note.userId == actions.container.server.userId) stringResource(Res.string.group_page_you) else note.userName), style = MaterialTheme.typography.labelMedium, color = accentColor())
                    Text(note.text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { replying = null }) { Icon(Icons.Filled.Close, stringResource(Res.string.group_page_stop_replying)) }
            }
        }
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
    choosing?.let { line ->
        MessageChoices(
            line, reactions = page.reactionsOn, reply = page.repliesOn,
            onReact = { emoji -> choosing = null; react(line.note, emoji, line.reactions.none { it.emoji == emoji && it.mine }) },
            onReply = { choosing = null; replying = line.note },
            onDismiss = { choosing = null },
        )
    }
}

/** What tapping a message offers: the quick reactions (the user's own marked) and Reply. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun MessageChoices(
    line: ConversationLine.Message,
    reactions: Boolean,
    reply: Boolean,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onDismiss: () -> Unit,
) {
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(line.note.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (reactions) {
                val yours = stringResource(Res.string.group_page_reaction_yours)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(QUICK_REACTIONS) { emoji ->
                        val mine = line.reactions.any { it.emoji == emoji && it.mine }
                        TextButton(
                            onClick = { onReact(emoji) },
                            modifier = Modifier.background(if (mine) accentColor().copy(alpha = 0.25f) else Color.Transparent, pillShape())
                                .semantics { if (mine) stateDescription = yours },
                        ) { Text(emoji, fontSize = 24.sp) }
                    }
                }
            }
            if (reply) TextButton(onClick = onReply) { Text(stringResource(Res.string.group_page_reply)) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
internal fun MessageBubble(line: ConversationLine.Message, onChoose: (() -> Unit)?, onReaction: ((ReactionCount) -> Unit)?) {
    val note = line.note
    val who = if (line.mine) stringResource(Res.string.group_page_you) else note.userName
    val whenSaid = if (line.between) formatDateTime(note.atMs) else stringResource(Res.string.group_page_at, formatClock(note.positionMs))
    val choices = stringResource(Res.string.group_page_message_choices)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Top) {
        if (!line.mine) {
            Avatar(note.userName, 30.dp)
            Spacer(Modifier.width(8.dp))
        }
        Column(horizontalAlignment = if (line.mine) Alignment.End else Alignment.Start) {
            Column(
                Modifier.widthIn(max = 300.dp).clip(MaterialTheme.shapes.large)
                    .background(if (line.mine) accentColor().copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceVariant)
                    .then(if (onChoose != null) Modifier.clickable(onClickLabel = choices, onClick = onChoose) else Modifier)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    stringResource(Res.string.group_page_byline, who, whenSaid), style = MaterialTheme.typography.labelSmall,
                    color = if (line.new) accentColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                line.reply?.let { ReplyQuote(it) }
                if (note.kind == dev.nitrate.core.companion.ChatKind.REACTION) Text(note.text, fontSize = 28.sp)
                else Text(dev.nitrate.core.companion.Notes.text(note).text(), style = MaterialTheme.typography.bodyLarge)
            }
            if (line.reactions.isNotEmpty()) Reactions(line.reactions, onReaction, Modifier.padding(top = 4.dp))
        }
    }
}

/** The message a reply answers: quoted when the user has reached it, else only who wrote it. */
@Composable
internal fun ReplyQuote(reply: Reply) {
    Row(Modifier.padding(vertical = 4.dp).height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accentColor(), RoundedCornerShape(2.dp)))
        Column(Modifier.padding(start = 8.dp)) {
            when (reply) {
                is Reply.Quoted -> {
                    Text(reply.note.userName, style = MaterialTheme.typography.labelSmall, color = accentColor())
                    Text(reply.note.text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is Reply.FurtherOn -> Text(dev.nitrate.core.words.words("conversation_reply_further_on", reply.userName).text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Reply.Gone -> Text(dev.nitrate.core.words.words("conversation_reply_gone").text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A message's reactions as chips ("emoji 2"); tapping one leaves or takes back the user's own (null: shown only). */
@Composable
internal fun Reactions(reactions: List<ReactionCount>, onReaction: ((ReactionCount) -> Unit)?, modifier: Modifier = Modifier) {
    val yours = stringResource(Res.string.group_page_reaction_yours)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        reactions.forEach { r ->
            val shape = pillShape()
            Row(
                Modifier.clip(shape)
                    .background(if (r.mine) accentColor().copy(alpha = 0.3f) else MaterialTheme.colorScheme.surfaceVariant, shape)
                    .then(if (onReaction != null) Modifier.clickable { onReaction(r) } else Modifier)
                    .semantics(mergeDescendants = true) { if (r.mine) stateDescription = yours }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(r.emoji, fontSize = 14.sp)
                Text(r.count.toString(), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Home's Watching together heading: one group opens its page; more open [WatchGroupsScreen]. */
fun openWatchGroups(actions: AppActions) {
    val groups = actions.container.partners.value?.whole.orEmpty()
    if (groups.size == 1) actions.nav.navigate(GroupRoute(groups.single().id)) else actions.nav.navigate(WatchGroupsRoute)
}

/**
 * The user's watch groups, from Home's Watching together heading: each group's first title's poster,
 * its titles and its line, a tap opening the group's page (where its own buttons are); Watch something
 * with someone and Invites and privacy below, with how many invitations wait.
 */
@Composable
fun WatchGroupsScreen(actions: AppActions) {
    val info by actions.container.partners.collectAsState()
    LaunchedEffect(Unit) { actions.container.refreshPartners() }
    val groups = info?.whole.orEmpty()
    val ids = groups.map { it.titles.firstOrNull()?.id ?: it.seriesId }
    val covers by androidx.compose.runtime.produceState(emptyMap<String, dev.nitrate.core.model.MediaItem>(), ids) { value = dev.nitrate.android.partners.groupCovers(actions.server, ids) }
    var starting by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item("title") { Text(stringResource(Res.string.watch_groups_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        if (groups.isEmpty()) item("none") {
            Text(if (info == null) stringResource(Res.string.watch_partners_loading) else stringResource(Res.string.watch_partners_no_groups), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(groups, key = { it.id }) { g ->
            val names = g.titleNames.text()
            val spoken = if (g.name.isBlank()) stringResource(Res.string.watch_groups_card, names, g.label.text()) else stringResource(Res.string.watch_groups_card_named, g.name, names, g.label.text())
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClickLabel = spoken) { actions.nav.navigate(GroupRoute(g.id)) }
                    .semantics(mergeDescendants = true) { contentDescription = spoken }.padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(72.dp).height(108.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    GroupCover(covers[g.titles.firstOrNull()?.id ?: g.seriesId]?.let { actions.server.imageUrl(it, ImageKind.PRIMARY, 240) }, g.titles.firstOrNull()?.name ?: g.seriesName)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (g.name.isNotBlank()) Text(g.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (g.name.isBlank()) Text(names, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    else Text(names, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Avatars(g.others.map { it.name }, size = 26.dp)
                    Text(groupLine(g), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item("start") { TextButton(onClick = { starting = true }) { Text(stringResource(Res.string.watch_partners_start)) } }
        item("manage") {
            Column {
                TextButton(onClick = { actions.nav.navigate(WatchPartnersRoute) }) { Text(stringResource(Res.string.watch_groups_manage)) }
                val waiting = info?.incoming.orEmpty().size
                if (waiting > 0) Text(
                    pluralStringResource(Res.plurals.watch_groups_invitations_waiting, waiting, waiting),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
    }
    if (starting) StartTogetherDialog(actions) { starting = false }
}

/** One of a group's titles as its page lists them: its name, with "(broadcast schedule)" beside one at the group's own pace. */
@Composable
internal fun groupTitleName(of: WatchGroup): String =
    of.titles.first().name.let { if (of.besideOwnPace) dev.nitrate.core.words.words("partners_on_broadcast", it).text() else it }

/** A title's cover filling its card, whole whatever its shape; its name where there's no picture. */
@Composable
internal fun GroupCover(url: String?, name: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (url != null) AsyncImage(url, null, contentScale = dev.nitrate.showviews.look.CoverScale, modifier = Modifier.fillMaxSize())
        else Text(name, Modifier.padding(6.dp), style = MaterialTheme.typography.labelSmall, maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
