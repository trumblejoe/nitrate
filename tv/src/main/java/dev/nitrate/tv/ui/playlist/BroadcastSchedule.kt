package dev.nitrate.tv.ui.playlist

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.DenseListItem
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
import dev.nitrate.tv.ui.partners.ScheduleChangeDialog
import dev.nitrate.core.playlists.BroadcastPace
import dev.nitrate.core.playlists.BroadcastSchedule
import dev.nitrate.core.playlists.BroadcastWords
import dev.nitrate.core.words.DayDate
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.lists.OptionLine
import dev.nitrate.tv.ui.lists.PanelDone
import dev.nitrate.tv.ui.lists.PanelNote
import dev.nitrate.tv.ui.lists.SettingLine
import dev.nitrate.tv.ui.lists.SettingLines
import dev.nitrate.tv.ui.lists.StepLine
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.partners.LinesHeading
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

/**
 * What a start [year] gives, asked for as it changes (null until answered). [fresh]: not followed yet, so one whose
 * first day this year has gone by is offered from next year (once: an earlier year can still be chosen).
 */
@Composable
private fun rememberBroadcast(container: AppContainer, titleId: String, year: Int, onYear: (Int) -> Unit, onSuits: (Boolean) -> Unit, fresh: Boolean): BroadcastSchedule? {
    var offered by remember(titleId) { mutableStateOf(!fresh) }
    var preview by remember(titleId) { mutableStateOf<BroadcastSchedule?>(null) }
    // The answer comes later: by then the rest of the schedule may have changed.
    val currentYear by androidx.compose.runtime.rememberUpdatedState(onYear)
    LaunchedEffect(titleId, year) {
        // A few presses in a row ask once.
        kotlinx.coroutines.delay(250)
        preview = runCatching { container.server.broadcastSchedule(titleId, year) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        onSuits(preview?.suits == true)
        preview?.firstDay?.let { first -> if (!offered && first < container.playlists.today()) currentYear(year + 1) }
        if (preview != null) offered = true
    }
    return preview
}

/** The start year, stepped with ◀ ▶, and what it gives: the first day and the last (or that it doesn't suit). */
@Composable
private fun YearLine(container: AppContainer, year: Int, preview: BroadcastSchedule?, onYear: (Int) -> Unit) {
    val years = BroadcastSchedule.years(Day.fromEpochDay(container.playlists.today()).year)
    StepLine(stringResource(R.string.broadcast_starts_in), year.toString(), BroadcastWords.earlier.text(), BroadcastWords.later.text()) { step ->
        if (year + step in years) onYear(year + step)
    }
    preview?.let { p ->
        if (!p.suits) Text(BroadcastWords.notSuited.text(), Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.error)
        else BroadcastWords.dates(p)?.let { PanelNote(it.text()) }
    }
}

/**
 * A playlist's Schedule: only at one's own pace, or on its broadcast schedule from a year chosen here as well,
 * for the user ([onChanged] as they start or stop it); a group's is its own ([ScheduleChangeDialog]). The
 * playlist itself stays as it is.
 */
@Composable
internal fun PlaylistScheduleDialog(container: AppContainer, playlist: MediaItem, onChanged: (following: Boolean) -> Unit = {}, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val now = container.playlists.followedFrom(playlist.id)
    // Something watched at the own pace: starting the schedule can take it over, or begin fresh.
    val started by produceState(false) { value = container.playlists.canCarryOver(playlist.id) }
    var carry by remember { mutableStateOf(false) }
    var follow by remember { mutableStateOf(now != null) }
    var year by remember { mutableIntStateOf(now ?: Day.fromEpochDay(container.playlists.today()).year) }
    var suits by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    fun save() {
        if (busy || follow && !suits) return
        busy = true
        scope.launch {
            val to = year.takeIf { follow }
            runCatching { container.playlists.follow(playlist.id, to, carry && started) }
                .onSuccess { if (to != now) onChanged(to != null); onDismiss() }.onFailure { error = it.said() ?: words("action_did_not_work").string() }
            busy = false
        }
    }
    TvDialog(onDismiss, width = 700) {
        Text(BroadcastWords.title.text(), style = MaterialTheme.typography.headlineSmall)
        FilterChip(!follow, { follow = false }, if (now == null) Modifier.focusRequester(first) else Modifier) { Text(BroadcastWords.ownPace.text()) }
        FilterChip(follow, { follow = true }, if (now == null) Modifier else Modifier.focusRequester(first)) { Text(BroadcastWords.follow.text()) }
        Text((if (follow) BroadcastWords.about else if (now != null && started) BroadcastWords.stopNote else BroadcastWords.ownPaceNote).text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (follow) YearLine(container, year, rememberBroadcast(container, playlist.id, year, { year = it }, { suits = it }, fresh = now == null)) { year = it }
        if (follow && now == null && started) FreshOrCarried(carry) { carry = it }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        // Kept focusable while it can't be pressed, so focus never falls out of the dialog.
        Button(onClick = ::save) { Text(BroadcastWords.save.text()) }
        TakeFocus(first)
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
    LinesHeading(BroadcastWords.follow.text())
    val off = stringResource(R.string.broadcast_off)
    SettingLines {
        offered.forEach { t ->
            androidx.compose.runtime.key(t.id) {
                val fresh = remember { t.id !in schedule.broadcasts }
                val year = schedule.broadcasts[t.id]
                fun from(y: Int?) = onChange(schedule.broadcasting(t.id, y, carried = t.id in schedule.carry))
                // Asked for here, not in the panel: closing it early still settles the year.
                val preview = year?.let { rememberBroadcast(container, t.id, it, ::from, {}, fresh) }
                SettingLine(t.name, if (year == null) off else stringResource(R.string.broadcast_from_year, year)) { close ->
                    val first = remember { FocusRequester() }
                    PanelNote(BroadcastWords.about.text())
                    DenseListItem(
                        selected = false, onClick = { from(if (year == null) Day.fromEpochDay(container.playlists.today()).year else null) }, modifier = Modifier.fillMaxWidth().focusRequester(first),
                        headlineContent = { Text(BroadcastWords.follow.text()) },
                        trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = year != null, onCheckedChange = null) },
                    )
                    if (year != null) YearLine(container, year, preview, ::from)
                    if (year != null && fresh && t.id in started) {
                        val carried = t.id in schedule.carry
                        OptionLine(BroadcastWords.beginFresh.text(), !carried) { onChange(schedule.broadcasting(t.id, year, carried = false)) }
                        OptionLine(BroadcastWords.carryOver.text(), carried) { onChange(schedule.broadcasting(t.id, year, carried = true)) }
                    }
                    PanelDone(onClose = close)
                    TakeFocus(first)
                }
            }
        }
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
