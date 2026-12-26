package dev.nitrate.tv.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.AppContainer
import dev.nitrate.android.nowMs
import dev.nitrate.android.words.saidText
import dev.nitrate.android.words.text
import dev.nitrate.core.comingup.ComingUp
import dev.nitrate.core.comingup.ComingUpDay
import dev.nitrate.core.comingup.ComingUpEntry
import dev.nitrate.core.comingup.ComingUpMonth
import dev.nitrate.core.comingup.ComingUpPage
import dev.nitrate.core.comingup.EpisodesAiring
import dev.nitrate.core.comingup.PartOpens
import dev.nitrate.core.comingup.SessionPlanned
import dev.nitrate.core.comingup.TitlesComeRound
import dev.nitrate.core.comingup.detail
import dev.nitrate.core.comingup.title
import dev.nitrate.core.pages.cardPicture
import dev.nitrate.core.words.Weekday
import dev.nitrate.core.words.Words
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.partners.spoilerBlur
import dev.nitrate.tv.ui.partners.spoilerSafe
import dev.nitrate.tv.ui.rows.wideImage
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.launch

/**
 * Coming up (You → Coming up): day by day for four weeks or month by month,
 * the episodes airing, what comes round on the broadcast schedules the user follows, and what their
 * watch groups have planned (core `comingup/ComingUp`). OK on an episode opens its show, on a
 * group's line the group's page, on a playlist's the playlist at that title; on a day of the month, that day's lines.
 */
@Composable
fun ComingUpScreen(container: AppContainer, onOpenShow: (String) -> Unit, onOpenGroup: (group: String, title: String?) -> Unit, onOpenPlaylist: (playlist: String, at: String) -> Unit = { _, _ -> }) {
    val partners by container.partners.collectAsState()
    var everyShow by rememberSaveable { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    // Months from this one: 0 this month's; none: the next four weeks.
    var ahead by rememberSaveable { mutableStateOf<Int?>(null) }
    val thisDay = ComingUp.today(nowMs(), container.platform.utcOffsetMs())
    val month = ahead?.let { ComingUpMonth.of(thisDay).plus(it) }
    // Read again when a group changes, not as its sessions come and go (those are added below).
    val answer by produceState<Result<ComingUpPage>?>(null, partners?.copy(live = emptyList()), tries, month) {
        // Another month: never the last one's days under it.
        if (value?.isFailure == true || month != null) value = null
        // Asked again meanwhile (a group changed): that one answers, and this one's end is no error.
        value = runCatching { (if (month == null) container.comingUp() else maxOf(month.firstDay, thisDay).let { container.comingUp(it, (month.firstDay + month.length - it).toInt()) }) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }
    val page = answer?.getOrNull()
    val now = remember(answer) { nowMs() }
    val today = ComingUp.today(now, container.platform.utcOffsetMs())
    // The four weeks from today, or a month (what's left of it, when it's this one).
    val from = month?.let { maxOf(it.firstDay, today) } ?: today
    val span = month?.let { (it.firstDay + it.length - from).toInt() } ?: ComingUp.DAYS
    val live = partners?.live.orEmpty()
    val days = remember(page, everyShow, from, live) {
        page?.let { p -> ComingUp.days(p.upcoming, p.groups, now, from, everyShow, span, p.schedules, p.titles).let { if (from == today) ComingUp.withLive(it, live, p.groups, today) else it } }.orEmpty()
    }
    val first = remember { FocusRequester() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // The first line of the day chosen in the month: scrolled to, then given focus.
    var jumped by remember { mutableStateOf<Long?>(null) }
    val dayFocus = remember { FocusRequester() }
    fun jump(day: Long) {
        jumped = day
        scope.launch {
            listState.scrollToItem(2 + days.takeWhile { it.day < day }.sumOf { 1 + it.entries.size })
            for (frame in 0 until 20) {
                androidx.compose.runtime.withFrameNanos { }
                if (runCatching { dayFocus.requestFocus() }.getOrDefault(false)) break
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.coming_up_title), style = MaterialTheme.typography.headlineMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!everyShow, { everyShow = false }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.coming_up_yours)) }
                    FilterChip(everyShow, { everyShow = true }) { Text(stringResource(R.string.coming_up_every)) }
                    androidx.compose.foundation.layout.Spacer(Modifier.width(24.dp))
                    FilterChip(month == null, { ahead = null }) { Text(stringResource(R.string.coming_up_weeks)) }
                    FilterChip(month != null, { if (month == null) ahead = 0 }) { Text(stringResource(R.string.coming_up_by_month)) }
                }
                if (month != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    val earlier = stringResource(R.string.coming_up_month_before)
                    val later = stringResource(R.string.coming_up_month_after)
                    OutlinedButton(onClick = { ahead = ((ahead ?: 0) - 1).coerceAtLeast(0) }, modifier = Modifier.semantics { contentDescription = earlier }) { Text("−") }
                    Text(month.label.text(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(220.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    OutlinedButton(onClick = { ahead = ((ahead ?: 0) + 1).coerceAtMost(ComingUp.MONTHS) }, modifier = Modifier.semantics { contentDescription = later }) { Text("+") }
                }
                val failed = answer?.exceptionOrNull()
                when {
                    answer == null -> Text(stringResource(R.string.coming_up_reading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    failed != null -> {
                        Text(stringResource(R.string.coming_up_failed, failed.saidText() ?: failed::class.simpleName.orEmpty()), color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = { tries++ }) { Text(stringResource(R.string.coming_up_try_again)) }
                    }
                    days.isEmpty() && month != null -> Text(stringResource(R.string.coming_up_month_empty, month.label.text()))
                    days.isEmpty() -> Text(stringResource(if (everyShow) R.string.coming_up_empty_every else R.string.coming_up_empty_yours), modifier = Modifier.widthIn(max = 760.dp))
                }
            }
        }
        if (month != null) item(key = "month") { MonthGrid(month, today, days, ::jump) }
        days.forEach { day ->
            item(key = "day/${day.day}") {
                Text(
                    ComingUp.dayLabel(day.day, today).text(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 18.dp, bottom = 4.dp).semantics { heading() },
                )
            }
            items(day.entries, key = { it.key }) { e ->
                EntryLine(container, page!!, e, if (jumped == day.day && e === day.entries.first()) Modifier.focusRequester(dayFocus) else Modifier) {
                    when (e) {
                        is EpisodesAiring -> onOpenShow(e.seriesId ?: e.episodes.first().id)
                        is SessionPlanned -> if (!e.live || !container.groupSessions.offerLive(e.groupId)) onOpenGroup(e.groupId, null)
                        is PartOpens -> onOpenGroup(e.groupId, e.titleId)
                        is TitlesComeRound -> e.groupId?.let { onOpenGroup(it, e.titleId) } ?: onOpenPlaylist(e.titleId, e.items.first().id)
                    }
                }
            }
        }
        if (page != null) item(key = "note") {
            Text(
                stringResource(R.string.coming_up_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 20.dp).widthIn(max = 760.dp),
            )
        }
    }
    LaunchedEffect(Unit) {
        repeat(20) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(50) }
    }
}

/** The month's days in weeks, Sunday first: a day with something names the first of it and how many more, and opens its lines. */
@Composable
private fun MonthGrid(month: ComingUpMonth, today: Long, days: List<ComingUpDay>, onDay: (Long) -> Unit) {
    val byDay = days.associateBy { it.day }
    val cell = Modifier.width(118.dp).height(58.dp)
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (0..6).forEach { d -> Text(Words("", listOf(Weekday(d, short = true))).text(), Modifier.width(118.dp).padding(start = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        month.weeks.forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { day ->
                    val of = day?.let { byDay[it] }
                    when {
                        day == null -> Box(cell)
                        of == null -> Box(cell.padding(8.dp)) { DayNumber(month, day, today) }
                        else -> {
                            val said = androidx.compose.ui.res.pluralStringResource(R.plurals.coming_up_day_entries, of.entries.size, ComingUp.dayLabel(day, today).text(), of.entries.size)
                            androidx.tv.material3.Surface(onClick = { onDay(day) }, modifier = cell.semantics { contentDescription = said }, shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(MaterialTheme.shapes.small)) {
                                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                    Row(Modifier.width(102.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                        DayNumber(month, day, today)
                                        if (of.entries.size > 1) Text("+${of.entries.size - 1}", style = MaterialTheme.typography.labelSmall)
                                    }
                                    Text(of.entries.first().title.text(), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayNumber(month: ComingUpMonth, day: Long, today: Long) = Text(
    (day - month.firstDay + 1).toString(), style = MaterialTheme.typography.labelLarge,
    color = if (day == today) MaterialTheme.colorScheme.primary else androidx.tv.material3.LocalContentColor.current.copy(alpha = if (day < today) 0.45f else 1f),
)

@Composable
private fun EntryLine(container: AppContainer, page: ComingUpPage, entry: ComingUpEntry, modifier: Modifier, onClick: () -> Unit) {
    // An episode as the spoiler settings let it be shown: its name and its picture.
    val picture = page.pictureOf(entry)?.let { spoilerSafe(it) }
    val name = picture?.takeIf { entry is EpisodesAiring }?.name
    ListItem(
        selected = false,
        onClick = onClick,
        headlineContent = { Text(entry.title.text(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(entry.detail(name).text(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = {
            Box(Modifier.width(96.dp).height(54.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
                picture?.let { p ->
                    val shown = LocalDisplayPrefs.current.cardPicture(p)
                    AsyncImage(wideImage(container.server, shown), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(shown))
                }
            }
        },
        modifier = modifier.widthIn(max = 860.dp),
    )
}
