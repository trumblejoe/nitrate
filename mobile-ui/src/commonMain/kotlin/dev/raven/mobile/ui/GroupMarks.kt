package dev.raven.mobile.ui

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import dev.raven.core.partners.withId
import dev.raven.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.raven.core.model.MediaItem
import dev.raven.core.partners.GroupMarks
import dev.raven.core.partners.WatchGroup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.group_marks_marked_with
import dev.raven.mobile.ui.res.group_marks_viewing
import dev.raven.mobile.ui.res.viewing_group_page
import org.jetbrains.compose.resources.stringResource

/** The group whose own mark [item] shows on this page (entered from that group), or null: only the user's own Watched then. */
@Composable
fun groupMarkFor(actions: AppActions, item: MediaItem): WatchGroup? {
    val info by actions.container.partners.collectAsState()
    val standings by actions.container.groupStandings.collectAsState()
    return GroupMarks.groupFor(actions.groupOf(item), item, info, standings)
}

/** A page's group marks: toggles one, asking "Just this group / All groups where it's next" only when it's next in other groups too. */
class GroupMarker internal constructor(private val actions: AppActions, private val scope: CoroutineScope, private val tell: (String) -> Unit) {
    internal var asking by mutableStateOf<Triple<WatchGroup, MediaItem, List<WatchGroup>>?>(null)

    fun toggle(group: WatchGroup, item: MediaItem) {
        val now = !GroupMarks.watched(group, item)
        val others = GroupMarks.alsoNext(item, group, now, actions.container.partners.value, actions.container.groupStandings.value)
        if (others.isNotEmpty()) asking = Triple(group, item, others) else mark(listOf(group.id), item, now)
    }

    internal fun mark(groupIds: List<String>, item: MediaItem, watched: Boolean) {
        scope.launch { actions.container.markForGroupsSaid(groupIds, listOf(item.id), watched)?.let(tell) }
    }
}

/** One per page; [GroupMarkQuestion] shows its question. */
@Composable
fun rememberGroupMarker(actions: AppActions): GroupMarker {
    val scope = rememberCoroutineScope()
    val tell = dev.raven.mobile.platform.rememberPlatformActions().toast
    return remember(actions) { GroupMarker(actions, scope, tell) }
}

/** "Also mark it watched in Group · Kim, where it's next too?": Just this group / All groups where it's next. */
@Composable
fun GroupMarkQuestion(marker: GroupMarker) {
    val (group, item, others) = marker.asking ?: return
    fun answer(all: Boolean) {
        marker.asking = null
        marker.mark(listOf(group.id) + if (all) others.map { it.id } else emptyList(), item, true)
    }
    RavenDialog(
        onDismissRequest = { answer(false) },
        title = { Text(GroupMarks.question(others).text()) },
        text = { Text(stringResource(Res.string.group_marks_marked_with, GroupMarks.caption(group).text())) },
        confirmButton = { TextButton(onClick = { answer(true) }) { Text(dev.raven.core.partners.CountAsk.ALL.text()) } },
        dismissButton = { TextButton(onClick = { answer(false) }) { Text(dev.raven.core.partners.CountAsk.JUST_THIS.text()) } },
    )
}

/** The page's group mark beside the user's own Watched: people icon, "Tommy & Suzy" under it, lit when the group's record has it. */
@Composable
fun GroupMarkAction(actions: AppActions, item: MediaItem, marker: GroupMarker) {
    val group = groupMarkFor(actions, item) ?: return
    RoundAction(RavenIcons.Group, GroupMarks.caption(group).text(), onClick = { marker.toggle(group, item) }, active = GroupMarks.watched(group, item)) {
        Icon(RavenIcons.Group, GroupMarks.label(group, item).text(), tint = if (GroupMarks.watched(group, item)) accentColor() else Color.White)
    }
}

/** The same mark, small, in a list row (an episode, a part of a playlist). */
@Composable
fun GroupMarkToggle(actions: AppActions, item: MediaItem, marker: GroupMarker, modifier: Modifier = Modifier) {
    val group = groupMarkFor(actions, item) ?: return
    val on = GroupMarks.watched(group, item)
    val label = GroupMarks.label(group, item).text()
    Icon(
        RavenIcons.Group, null,
        tint = if (on) accentColor() else Color.White.copy(alpha = 0.55f),
        modifier = modifier.background(if (on) accentColor().copy(alpha = 0.22f) else Color(0x66000000), CircleShape)
            .pressable({ marker.toggle(group, item) }).semantics { contentDescription = label }
            .padding(6.dp).size(18.dp),
    )
}

/** A page's viewing: Group ([groupId]) or Individual (null), as the show's rewatch or on a watchlist ([rewatch]: that one's record) or not, and how its pill switches it (to a group's id, a rewatch's or a watchlist's (`PlaylistRuns.rewatch`), or null: Individual). */
class Viewing(val groupId: String?, val switch: (String?) -> Unit, val rewatch: dev.raven.core.playlists.PlaylistRecord? = null)

/** The group this page is watched in, when [titleId] (a playlist) is one of its titles; null on Individual. */
@Composable
fun groupWatching(actions: AppActions, titleId: String): dev.raven.core.partners.WatchGroup? {
    val info by actions.container.partners.collectAsState()
    val viewing = LocalViewing.current?.groupId ?: return null
    return info?.on(titleId)?.withId(viewing)
}

/** The page's viewing (null: a page with no pill). */
val LocalViewing = androidx.compose.runtime.staticCompositionLocalOf<Viewing?> { null }

/**
 * The page's viewing pill, for a title in at least one of the user's groups: "✓ Individual ▾" or
 * the people mark and the group's name ("Will ▾"). A tap flips between Individual and the group when
 * there's one; with several it lists Individual and each group. Beside it on Individual, Schedule
 * sets the user's own pace where the title has one to follow ([onSetSchedule], a playlist's page). A
 * group's schedule is changed on its group page only. A show being watched again has its rewatch among the
 * choices, with Stop rewatch beside it there; one watched to its end ([finished]) offers to start one.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ViewingPill(
    actions: AppActions,
    item: MediaItem,
    /** A playlist followed on its broadcast schedule: whether the page shows that, among the pill's choices ([onScheduled]); null: not followed. */
    onSchedule: Boolean? = null,
    onScheduled: (Boolean) -> Unit = {},
    onSetSchedule: (() -> Unit)? = null,
    finished: Boolean = false,
) {
    val viewing = LocalViewing.current
    val info by actions.container.partners.collectAsState()
    val standings by actions.container.groupStandings.collectAsState()
    val groups = if (viewing == null) emptyList() else dev.raven.core.partners.Viewing.groupsOn(item, info, standings)
    val current = groups.withId(viewing?.groupId)
    val show = if (item.kind == dev.raven.core.model.ItemKind.SERIES) item.id else item.seriesId
    val records by actions.container.playlists.recordsNow.collectAsState()
    val again = if (viewing == null) null else actions.container.playlists.rewatchIn(records, show)
    val rewatch = rememberRewatchControl(actions, show, null, again != null)
    // The user's watchlists it's on, each its own way to watch it.
    val lists by actions.container.watchlists.lists.collectAsState()
    val held = if (viewing == null) emptyList() else dev.raven.core.playlists.Watchlists.holding(lists, item)
    val listed = viewing?.rewatch?.playlistId?.takeIf(dev.raven.core.playlists.PlaylistRuns::isListed)
    // Offered where the user has seen it all, on their own page (Easy mode: under More).
    val starts = finished && again == null && current == null && listed == null && viewing != null && !LocalDisplayPrefs.current.easyMode
    val ways = dev.raven.core.partners.Viewing.choices(groups, scheduled = onSchedule != null, rewatch = again != null, lists = held.map { (l, run) -> run to l.name })
    val now = dev.raven.core.partners.Viewing.current(ways, current, onSchedule == true, rewatch = dev.raven.core.playlists.PlaylistRuns.isRewatch(viewing?.rewatch?.playlistId), list = listed)
    val schedules = onSetSchedule != null && current == null && listed == null
    if (now == null && !schedules && !starts) return
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        if (now != null) ViewingWays(ways, now) { way ->
            if (way.group == null && way.list == null) onScheduled(way.broadcast)
            if (again != null && show != null && way.group == null && way.list == null) actions.container.playlists.showAs(show, way.rewatch)
            if (way != now) viewing?.switch?.invoke(way.group?.id ?: way.list ?: again?.playlistId?.takeIf { way.rewatch })
        }
        if (now?.rewatch == true) androidx.compose.material3.AssistChip(
            onClick = { rewatch.choose(dev.raven.core.playlists.RewatchChoice.STOP) },
            label = { Text(dev.raven.core.playlists.RewatchChoice.STOP.label.text()) },
            leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Close, null, Modifier.size(18.dp)) },
        )
        if (starts) androidx.compose.material3.AssistChip(
            onClick = { rewatch.choose(dev.raven.core.playlists.RewatchChoice.START) },
            label = { Text(dev.raven.core.playlists.RewatchChoice.START.label.text()) },
            leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Refresh, null, Modifier.size(18.dp)) },
        )
        if (schedules) androidx.compose.material3.AssistChip(
            onClick = { onSetSchedule?.invoke() },
            label = { Text(dev.raven.core.playlists.BroadcastWords.title.text()) },
            leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.DateRange, null, Modifier.size(18.dp)) },
        )
        // The page is the group's: its group page (titles, where everyone is, the conversation), on this title.
        if (current != null) androidx.compose.material3.AssistChip(
            onClick = { actions.nav.navigate(GroupRoute(current.id, dev.raven.core.partners.TogetherRow.titleOf(item, standings))) },
            label = { Text(stringResource(Res.string.viewing_group_page)) },
        )
    }
}

/** Individual, or [current] of [groups] ([onPick]: a group's id, null for Individual). */
@Composable
fun ViewingChoice(groups: List<dev.raven.core.partners.WatchGroup>, current: dev.raven.core.partners.WatchGroup?, onPick: (String?) -> Unit) {
    val ways = dev.raven.core.partners.Viewing.choices(groups)
    ViewingWays(ways, dev.raven.core.partners.Viewing.current(ways, current) ?: return) { onPick(it.group?.id) }
}

/** The pill itself: which of [ways] the page shows ([now]). A tap flips between two, lists more. */
@Composable
private fun ViewingWays(ways: List<dev.raven.core.partners.ViewingWay>, now: dev.raven.core.partners.ViewingWay, onPick: (dev.raven.core.partners.ViewingWay) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun icon(way: dev.raven.core.partners.ViewingWay) = when {
        way.group != null -> RavenIcons.Group
        way.list != null -> androidx.compose.material.icons.Icons.AutoMirrored.Default.List
        way.broadcast -> androidx.compose.material.icons.Icons.Default.DateRange
        way.rewatch -> androidx.compose.material.icons.Icons.Default.Refresh
        else -> androidx.compose.material.icons.Icons.Default.Check
    }
    val name = now.name.text()
    val viewingLabel = stringResource(Res.string.group_marks_viewing, if (now.group != null) dev.raven.core.words.words("partners_viewing_group_named", name).text() else name)
    androidx.compose.foundation.layout.Box {
        androidx.compose.material3.AssistChip(
            onClick = { if (ways.size == 2) onPick(ways.first { it != now }) else open = true },
            label = { Text(name + "  ▾") },
            leadingIcon = { Icon(icon(now), null, Modifier.size(18.dp)) },
            modifier = Modifier.semantics { contentDescription = viewingLabel },
        )
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ways.forEach { way ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(way.name.text()) },
                    leadingIcon = { Icon(icon(way), null) },
                    onClick = { open = false; if (way != now) onPick(way) },
                )
            }
        }
    }
}
