package dev.raven.tv.ui.partners

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import dev.raven.core.partners.withId
import dev.raven.android.words.text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import dev.raven.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.core.model.MediaItem
import dev.raven.core.partners.GroupMarks
import dev.raven.core.partners.WatchGroup
import dev.raven.tv.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** People (Material "Group", Apache 2.0; the core icon set has none): a watch group's own mark. */
val GroupIcon: ImageVector by lazy {
    ImageVector.Builder("Group", 24.dp, 24.dp, 24f, 24f).addPath(
        androidx.compose.ui.graphics.vector.PathParser().parsePathString(
            "M16,11c1.66,0 2.99,-1.34 2.99,-3S17.66,5 16,5c-1.66,0 -3,1.34 -3,3s1.34,3 3,3zM8,11c1.66,0 2.99,-1.34 2.99,-3S9.66,5 8,5C6.34,5 5,6.34 5,8s1.34,3 3,3zM8,13c-2.33,0 -7,1.17 -7,3.5V19h14v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5zM16,13c-0.29,0 -0.62,0.02 -0.97,0.05 1.16,0.84 1.97,1.97 1.97,3.45V19h6v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5z",
        ).toNodes(),
        fill = androidx.compose.ui.graphics.SolidColor(Color.White),
    ).build()
}

/**
 * A page entered from watch group [groupId] (its Watching together card, or Watch groups): the
 * group's own marks on the title's parts ([GroupMarks]), apart from the user's own Watched.
 */
class TvGroupMarks internal constructor(val container: AppContainer, val groupId: String, private val scope: CoroutineScope, private val tell: (String) -> Unit) {
    internal var asking by mutableStateOf<Triple<WatchGroup, MediaItem, List<WatchGroup>>?>(null)

    /** Toggles [item] in [group]'s record, asking "Just this group / All groups where it's next" only when it's next in other groups too. */
    fun toggle(group: WatchGroup, item: MediaItem) {
        val now = !GroupMarks.watched(group, item)
        val others = GroupMarks.alsoNext(item, group, now, container.partners.value, container.groupStandings.value)
        if (others.isNotEmpty()) asking = Triple(group, item, others) else mark(listOf(group.id), item, now)
    }

    internal fun mark(groupIds: List<String>, item: MediaItem, watched: Boolean) {
        scope.launch { container.markForGroupsSaid(groupIds, listOf(item.id), watched)?.let(tell) }
    }
}

/** The page's group marks (null: not entered from a group). */
val LocalGroupMarks = staticCompositionLocalOf<TvGroupMarks?> { null }

/** A page's viewing: Group ([groupId]) or Individual (null), as the show's rewatch or on a watchlist ([rewatch]: that one's record) or not, how its pill switches it (to a group's id, a rewatch's or a watchlist's run (`PlaylistRuns`), or null: Individual), and how its "Group page" opens a group's page (group id, title id). */
class TvViewing(val container: AppContainer, val groupId: String?, val switch: ((String?) -> Unit)?, val openGroup: ((String, String?) -> Unit)? = null, val rewatch: dev.raven.core.playlists.PlaylistRecord? = null)

/** The group this page is watched in, when [titleId] (a playlist) is one of its titles; null on Individual. */
@Composable
fun groupWatching(titleId: String): dev.raven.core.partners.WatchGroup? {
    val viewing = LocalViewing.current ?: return null
    val info by viewing.container.partners.collectAsState()
    return info?.on(titleId)?.withId(viewing.groupId)
}

/** The page's viewing (null: a page with no pill, e.g. one shown alone in a test). */
val LocalViewing = staticCompositionLocalOf<TvViewing?> { null }

/**
 * Gives [content] (a details or playlist page) its viewing: Group (the group it was entered from,
 * or picked in its pill) or Individual ([groupId] null), and shows the marks' one question.
 * [onSwitch] is the pill's: the page redraws in the other viewing. [onOpenGroup] opens a group's
 * page on a title (the "Group page" button beside the pill while the page is a group's). [rewatch]: the
 * show's rewatch, or the title's place on a watchlist, the page is viewed as.
 */
@Composable
fun ProvideGroupMarks(container: AppContainer, groupId: String?, onSwitch: ((String?) -> Unit)? = null, onOpenGroup: ((String, String?) -> Unit)? = null, rewatch: dev.raven.core.playlists.PlaylistRecord? = null, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val marks = remember(groupId) { groupId?.let { TvGroupMarks(container, it, scope) { said -> android.widget.Toast.makeText(context, said, android.widget.Toast.LENGTH_LONG).show() } } }
    val viewing = remember(groupId, onSwitch, onOpenGroup, rewatch) { TvViewing(container, groupId, onSwitch, onOpenGroup, rewatch) }
    CompositionLocalProvider(LocalGroupMarks provides marks, LocalViewing provides viewing) { content() }
    marks?.let { GroupMarkQuestion(it) }
}

/**
 * The page's viewing pill, for a title in at least one of the user's groups: "Individual ▾" or the
 * group's people mark and name ("Will ▾"). OK flips between Individual and the group when there's
 * one; with several it lists Individual and each group. Shown only where the page can switch.
 * A playlist followed on its broadcast schedule ([onSchedule]: whether the page shows that; null: not
 * followed) has that among its choices ([onScheduled]), in a group or not.
 *
 * Beside it on Individual, Schedule sets the user's own pace where the title has one to follow
 * ([onSetSchedule], a playlist's page). A group's schedule is changed on its group page only. A show being
 * watched again has its rewatch among the choices, with Stop rewatch beside it there; one watched to its end
 * ([finished]) offers to start one.
 */
@Composable
fun ViewingPill(item: MediaItem, modifier: Modifier = Modifier, onSchedule: Boolean? = null, onScheduled: (Boolean) -> Unit = {}, onSetSchedule: (() -> Unit)? = null, finished: Boolean = false) {
    val viewing = LocalViewing.current?.takeIf { it.switch != null }
    val info = viewing?.container?.partners?.collectAsState()?.value
    val standings = viewing?.container?.groupStandings?.collectAsState()?.value.orEmpty()
    val groups = if (viewing == null) emptyList() else dev.raven.core.partners.Viewing.groupsOn(item, info, standings)
    val current = groups.withId(viewing?.groupId)
    val show = if (item.kind == dev.raven.core.model.ItemKind.SERIES) item.id else item.seriesId
    val records = viewing?.container?.playlists?.recordsNow?.collectAsState()?.value.orEmpty()
    val again = viewing?.container?.playlists?.rewatchIn(records, show)
    val rewatch = rememberRewatchControl(viewing, show, null, again != null)
    // The user's watchlists it's on, each its own way to watch it.
    val held = viewing?.container?.watchlists?.lists?.collectAsState()?.value.orEmpty().let { dev.raven.core.playlists.Watchlists.holding(it, item) }
    val listed = viewing?.rewatch?.playlistId?.takeIf(dev.raven.core.playlists.PlaylistRuns::isListed)
    // Offered where the user has seen it all, on their own page (Easy mode: under More).
    val starts = finished && again == null && current == null && listed == null && viewing != null && !dev.raven.tv.ui.components.LocalDisplayPrefs.current.easyMode
    val ways = dev.raven.core.partners.Viewing.choices(groups, scheduled = onSchedule != null, rewatch = again != null, lists = held.map { (l, run) -> run to l.name })
    val now = dev.raven.core.partners.Viewing.current(ways, current, onSchedule == true, rewatch = dev.raven.core.playlists.PlaylistRuns.isRewatch(viewing?.rewatch?.playlistId), list = listed)
    val schedules = onSetSchedule != null && current == null && listed == null
    if (now == null && !schedules && !starts) return
    // Wraps where it's narrow (the details looks' side panel).
    androidx.compose.foundation.layout.FlowRow(modifier, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        if (now != null) ViewingWays(ways, now) { way ->
            if (way.group == null && way.list == null) onScheduled(way.broadcast)
            if (again != null && show != null && way.group == null && way.list == null) viewing?.container?.playlists?.showAs(show, way.rewatch)
            if (way != now) viewing?.switch?.invoke(way.group?.id ?: way.list ?: again?.playlistId?.takeIf { way.rewatch })
        }
        val padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp)
        // One button in the pill's row at a time: starting and stopping keep focus where it was.
        val rewatches = if (now?.rewatch == true) dev.raven.core.playlists.RewatchChoice.STOP else dev.raven.core.playlists.RewatchChoice.START.takeIf { starts }
        if (rewatches != null) dev.raven.tv.ui.theme.OutlinedButton(onClick = { rewatch.choose(rewatches) }, contentPadding = padding) {
            androidx.tv.material3.Icon(if (rewatches == dev.raven.core.playlists.RewatchChoice.STOP) androidx.compose.material.icons.Icons.Filled.Close else androidx.compose.material.icons.Icons.Filled.Refresh, null, Modifier.padding(end = 6.dp).size(18.dp))
            Text(rewatches.label.text())
        }
        if (schedules) dev.raven.tv.ui.theme.OutlinedButton(onClick = { onSetSchedule?.invoke() }, contentPadding = padding) {
            androidx.tv.material3.Icon(androidx.compose.material.icons.Icons.Filled.DateRange, null, Modifier.padding(end = 6.dp).size(18.dp))
            Text(dev.raven.core.playlists.BroadcastWords.title.text())
        }
        // The page is the group's: its group page (titles, where everyone is, the conversation), on this title.
        val open = viewing?.openGroup
        if (current != null && open != null) dev.raven.tv.ui.theme.OutlinedButton(
            onClick = { open(current.id, dev.raven.core.partners.TogetherRow.titleOf(item, standings)) }, contentPadding = padding,
        ) { Text(stringResource(R.string.group_page_open_group)) }
    }
}

/** Individual, or [current] of [groups] ([onPick]: a group's id, null for Individual). */
@Composable
fun ViewingChoice(groups: List<WatchGroup>, current: WatchGroup?, onPick: (String?) -> Unit) {
    val ways = dev.raven.core.partners.Viewing.choices(groups)
    ViewingWays(ways, dev.raven.core.partners.Viewing.current(ways, current) ?: return) { onPick(it.group?.id) }
}

/** The pill itself: which of [ways] the page shows ([now]). OK flips between two, lists more. */
@Composable
private fun ViewingWays(ways: List<dev.raven.core.partners.ViewingWay>, now: dev.raven.core.partners.ViewingWay, onPick: (dev.raven.core.partners.ViewingWay) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    fun icon(way: dev.raven.core.partners.ViewingWay) = when {
        way.group != null -> GroupIcon
        way.list != null -> androidx.compose.material.icons.Icons.AutoMirrored.Filled.List
        way.broadcast -> androidx.compose.material.icons.Icons.Filled.DateRange
        way.rewatch -> androidx.compose.material.icons.Icons.Filled.Refresh
        else -> androidx.compose.material.icons.Icons.Filled.Check
    }
    dev.raven.tv.ui.theme.OutlinedButton(
        onClick = { if (ways.size == 2) onPick(ways.first { it != now }) else choosing = true },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    ) {
        androidx.tv.material3.Icon(icon(now), null, Modifier.padding(end = 6.dp).size(18.dp))
        Text(now.name.text() + "  ▾")
    }
    if (choosing) dev.raven.tv.ui.lists.TvDialog({ choosing = false }, width = 520) {
        val first = remember { FocusRequester() }
        Text(stringResource(R.string.group_marks_viewing_title), style = MaterialTheme.typography.headlineSmall)
        androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            ways.forEachIndexed { i, way ->
                OutlinedButton(onClick = { choosing = false; if (way != now) onPick(way) }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) {
                    androidx.tv.material3.Icon(icon(way), null, Modifier.padding(end = 8.dp).size(18.dp))
                    Text(way.name.text().let { if (way == now) stringResource(R.string.group_marks_viewing_now, it) else it })
                }
            }
        }
        TakeFocus(first)
    }
}

/** The group whose own mark [item] shows here, or null (not entered from a group, or not one of its titles' parts). */
@Composable
fun groupMarkFor(item: MediaItem): WatchGroup? {
    val marks = LocalGroupMarks.current ?: return null
    val info by marks.container.partners.collectAsState()
    val standings by marks.container.groupStandings.collectAsState()
    return GroupMarks.groupFor(marks.groupId, item, info, standings)
}

/**
 * [item] as drawn on this page: entered from a group, a part of its titles shows the group's tick
 * and progress (`GroupMarks.asGroupSees`), never the user's own; elsewhere, as it is.
 */
@Composable
fun asShownHere(item: MediaItem): MediaItem = groupMarkFor(item)?.let { GroupMarks.asGroupSees(it, item) } ?: item

/** "Also mark it watched in Group · Kim, where it's next too?": Just this group (focused; Back is the same) / All groups where it's next. */
@Composable
private fun GroupMarkQuestion(marks: TvGroupMarks) {
    val (group, item, others) = marks.asking ?: return
    val focus = remember(item.id) { FocusRequester() }
    fun answer(all: Boolean) {
        marks.asking = null
        marks.mark(listOf(group.id) + if (all) others.map { it.id } else emptyList(), item, true)
    }
    dev.raven.tv.ui.lists.TvDialog({ answer(false) }, width = 640) {
        Text(GroupMarks.question(others).text(), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.group_marks_marked_with, GroupMarks.caption(group).text()), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { answer(false) }, modifier = Modifier.focusRequester(focus)) { Text(dev.raven.core.partners.CountAsk.JUST_THIS.text()) }
        OutlinedButton(onClick = { answer(true) }) { Text(dev.raven.core.partners.CountAsk.ALL.text()) }
    }
    TakeFocus(focus, item.id)
}
