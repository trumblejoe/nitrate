package dev.nitrate.tv.ui.playlist

import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.android.words.text
import dev.nitrate.core.effects.Day
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.GroupSchedule
import dev.nitrate.core.partners.GroupTitle
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.playlists.BroadcastPace
import dev.nitrate.core.playlists.BroadcastSchedule
import dev.nitrate.core.playlists.BroadcastWords
import dev.nitrate.core.playlists.PlaylistRuns
import dev.nitrate.core.words.DayDate
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.launch

/**
 * The coming weeks of a broadcast schedule, opened from the line saying where the user is: what comes round
 * each day, watching the next one ahead of its day, and, joining late, starting from what's on now.
 */
@Composable
internal fun BroadcastDialog(pace: BroadcastPace, today: Long, onWatchNow: ((MediaItem) -> Unit)?, onJoinNow: ((MediaItem) -> Unit)?, onChange: (() -> Unit)?, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    TvDialog(onDismiss, width = 640) {
        Text(BroadcastWords.coming.text(), style = MaterialTheme.typography.headlineSmall)
        Text(pace.line.text(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        pace.coming.forEach { d ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text((if (d.day == today) BroadcastWords.today else Words("", listOf(DayDate(d.day, short = true)))).text(), Modifier.width(190.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.items.joinToString(", ") { BroadcastWords.title(it) }, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        val join = pace.joinAfter
        if (join != null && onJoinNow != null) ListItem(
            selected = false, onClick = { onJoinNow(join) }, headlineContent = { Text(BroadcastWords.joinNow.text()) }, supportingContent = { Text(BroadcastWords.joinNote.text()) },
        )
        val next = pace.next
        if (next != null && onWatchNow != null && !pace.isDue) ListItem(selected = false, onClick = { onWatchNow(next) }, headlineContent = { Text(BroadcastWords.watchNow(next).text()) })
        if (onChange != null) ListItem(selected = false, onClick = onChange, headlineContent = { Text(BroadcastWords.change.text()) })
        OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(androidx.compose.ui.res.stringResource(dev.nitrate.tv.R.string.close)) }
        TakeFocus(first)
    }
}

/** A start year and what it gives: earlier or later, the first day and the last (or that it doesn't suit). [fresh]: not followed yet. */
@Composable
internal fun StartYear(container: AppContainer, titleId: String, year: Int, onYear: (Int) -> Unit, onSuits: (Boolean) -> Unit, fresh: Boolean) {
    // A new one whose first day this year has gone by is offered from next year (once: an earlier year can still be chosen).
    var offered by remember(titleId) { mutableStateOf(!fresh) }
    var preview by remember(titleId) { mutableStateOf<BroadcastSchedule?>(null) }
    LaunchedEffect(titleId, year) {
        // A few presses in a row ask once.
        kotlinx.coroutines.delay(250)
        preview = runCatching { container.server.broadcastSchedule(titleId, year) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        onSuits(preview?.suits == true)
        preview?.firstDay?.let { first -> if (!offered && first < container.playlists.today()) onYear(year + 1) }
        if (preview != null) offered = true
    }
    val years = BroadcastSchedule.years(Day.fromEpochDay(container.playlists.today()).year)
    val earlier = BroadcastWords.earlier.text()
    val later = BroadcastWords.later.text()
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { if (year > years.first) onYear(year - 1) }, modifier = Modifier.semantics { contentDescription = earlier }) { Text("−") }
        Text(BroadcastWords.startsIn(year).text(), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { if (year < years.last) onYear(year + 1) }, modifier = Modifier.semantics { contentDescription = later }) { Text("+") }
    }
    preview?.let { p ->
        if (!p.suits) Text(BroadcastWords.notSuited.text(), color = MaterialTheme.colorScheme.error)
        else BroadcastWords.dates(p)?.let { Text(it.text(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/**
 * A playlist's Schedule: only at one's own pace, or on its broadcast schedule from a year chosen here as well,
 * for the user ([group] null; [onChanged] as they start or stop it) or as a proposal to the group whose page it
 * is. The playlist itself stays as it is.
 */
@Composable
internal fun PlaylistScheduleDialog(container: AppContainer, playlist: MediaItem, group: WatchGroup?, onChanged: (following: Boolean) -> Unit = {}, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val now = container.playlists.followedFrom(playlist.id, group)
    // Something watched at the own pace: starting the schedule can take it over, or begin fresh.
    val started by produceState(false) { value = if (group != null) playlist.id in container.startedInGroup(group) else container.playlists.canCarryOver(playlist.id) }
    var carry by remember { mutableStateOf(false) }
    var follow by remember { mutableStateOf(now != null) }
    var year by remember { mutableIntStateOf(now ?: Day.fromEpochDay(container.playlists.today()).year) }
    var suits by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    fun save() {
        if (busy || follow && !suits) return
        busy = true
        scope.launch {
            val to = year.takeIf { follow }
            if (group == null) runCatching { container.playlists.follow(playlist.id, to, carry && started) }
                .onSuccess { if (to != now) onChanged(to != null); onDismiss() }.onFailure { error = it.said() ?: words("action_did_not_work").string() }
            else {
                error = container.proposeSchedule(group.id, (group.schedule ?: GroupSchedule()).broadcasting(playlist.id, to, carried = carry && started && now == null))
                // With no one else to ask it has changed already.
                if (error == null) { if (container.partners.value?.wholeGroup(group.id)?.schedule?.broadcasts?.get(playlist.id) == to) onDismiss() else asked = true }
            }
            busy = false
        }
    }
    TvDialog(onDismiss, width = 700) {
        Text(BroadcastWords.title.text(), style = MaterialTheme.typography.headlineSmall)
        if (asked) {
            val done = remember { FocusRequester() }
            Text(BroadcastWords.asked.text())
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(done)) { Text(androidx.compose.ui.res.stringResource(dev.nitrate.tv.R.string.close)) }
            TakeFocus(done)
        } else {
            FilterChip(!follow, { follow = false }, if (now == null) Modifier.focusRequester(first) else Modifier) { Text(BroadcastWords.ownPace.text()) }
            FilterChip(follow, { follow = true }, if (now == null) Modifier else Modifier.focusRequester(first)) { Text(BroadcastWords.follow.text()) }
            Text((if (follow) BroadcastWords.about else if (now != null && started) BroadcastWords.stopNote else if (group != null) BroadcastWords.groupPaceNote else BroadcastWords.ownPaceNote).text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (follow) StartYear(container, playlist.id, year, { year = it }, { suits = it }, fresh = now == null)
            if (follow && now == null && started) FreshOrCarried(carry) { carry = it }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            // Kept focusable while it can't be pressed, so focus never falls out of the dialog.
            Button(onClick = ::save) { Text((if (group != null) BroadcastWords.askGroup else BroadcastWords.save).text()) }
            TakeFocus(first)
        }
    }
}

/** In a group's schedule: which of its [titles] follow their broadcast schedule, each from its own year. Nothing on a server without them. */
@Composable
internal fun BroadcastPicker(schedule: GroupSchedule, titles: List<GroupTitle>, started: Set<String> = emptySet(), onChange: (GroupSchedule) -> Unit) {
    val container = dev.nitrate.tv.ui.pages.LocalTvContainer.current ?: return
    if (container.companion.collectAsState().value?.features?.contains(BroadcastSchedule.FEATURE) != true || titles.isEmpty()) return
    // Only what has one to follow is offered (a film has none); what follows one already stays, to be taken off.
    val suited by produceState(emptySet<String>(), titles.map { it.id }) { value = container.playlists.suited(titles.map { it.id }) }
    val offered = titles.filter { it.id in suited || it.id in schedule.broadcasts }
    if (offered.isEmpty()) return
    Text(BroadcastWords.follow.text(), style = MaterialTheme.typography.titleSmall)
    Text(BroadcastWords.about.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    offered.forEach { t ->
        val fresh = remember(t.id) { t.id !in schedule.broadcasts }
        val year = schedule.broadcasts[t.id]
        FilterChip(year != null, { onChange(schedule.broadcasting(t.id, if (year == null) Day.fromEpochDay(container.playlists.today()).year else null)) }) { Text(t.name) }
        if (year != null) StartYear(container, t.id, year, { onChange(schedule.broadcasting(t.id, it, carried = t.id in schedule.carry)) }, {}, fresh = fresh)
        if (year != null && fresh && t.id in started) FreshOrCarried(t.id in schedule.carry) { onChange(schedule.broadcasting(t.id, year, carried = it)) }
    }
}

/** Starting a broadcast schedule where something was watched at the own pace already: fresh, or with that as its progress. */
@Composable
private fun FreshOrCarried(carried: Boolean, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!carried, { onChange(false) }) { Text(BroadcastWords.beginFresh.text()) }
        FilterChip(carried, { onChange(true) }) { Text(BroadcastWords.carryOver.text()) }
    }
}

/**
 * Which way the playlist's page shows while its broadcast schedule is followed: "Your own pace ▾" or
 * "Broadcast schedule ▾", each with progress of its own. OK goes to the other.
 */
@Composable
internal fun RunPill(run: String, onRun: (String) -> Unit) {
    val broadcast = PlaylistRuns.isBroadcast(run)
    OutlinedButton(
        onClick = { onRun(if (broadcast) PlaylistRuns.playlist(run) else PlaylistRuns.broadcast(run)) },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    ) {
        androidx.tv.material3.Icon(if (broadcast) androidx.compose.material.icons.Icons.Filled.DateRange else androidx.compose.material.icons.Icons.Filled.PlayArrow, null, Modifier.padding(end = 6.dp).size(18.dp))
        Text((if (broadcast) BroadcastWords.runSchedule else BroadcastWords.runOwnPace).text() + "  ▾")
    }
}
