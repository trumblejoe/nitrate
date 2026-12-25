package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.contentDescription
import coil3.compose.AsyncImage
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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.coming_up_back
import dev.nitrate.mobile.ui.res.coming_up_by_month
import dev.nitrate.mobile.ui.res.coming_up_day_entries
import dev.nitrate.mobile.ui.res.coming_up_month_after
import dev.nitrate.mobile.ui.res.coming_up_month_before
import dev.nitrate.mobile.ui.res.coming_up_month_empty
import dev.nitrate.mobile.ui.res.coming_up_weeks
import dev.nitrate.mobile.ui.res.coming_up_empty_every
import dev.nitrate.mobile.ui.res.coming_up_empty_yours
import dev.nitrate.mobile.ui.res.coming_up_every
import dev.nitrate.mobile.ui.res.coming_up_failed
import dev.nitrate.mobile.ui.res.coming_up_note
import dev.nitrate.mobile.ui.res.coming_up_reading
import dev.nitrate.mobile.ui.res.coming_up_title
import dev.nitrate.mobile.ui.res.coming_up_try_again
import dev.nitrate.mobile.ui.res.coming_up_yours
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Coming up (You → Coming up): day by day for four weeks or month by month,
 * the episodes airing, what comes round on the broadcast schedules the user follows, and what their
 * watch groups have planned (core `comingup/ComingUp`). An episode opens its show, a group's line
 * the group's page.
 */
@Composable
fun ComingUpScreen(actions: AppActions) {
    val container = actions.container
    val partners by container.partners.collectAsState()
    var everyShow by rememberSaveable { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    // Months from this one: 0 this month's; none: the next four weeks.
    var ahead by rememberSaveable { mutableStateOf<Int?>(null) }
    val thisDay = ComingUp.today(nowMs(), container.platform.utcOffsetMs())
    val month = ahead?.let { ComingUpMonth.of(thisDay).plus(it) }
    val answer by produceState<Result<ComingUpPage>?>(null, partners, tries, month) {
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
    val days = remember(page, everyShow, from) { page?.let { ComingUp.days(it.upcoming, it.groups, now, from, everyShow, span, it.schedules) }.orEmpty() }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        state = listState, contentPadding = PaddingValues(vertical = ScreenPadding),
    ) {
        item("head") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { actions.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.coming_up_back)) }
                    Text(stringResource(Res.string.coming_up_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                }
                Column(Modifier.padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!everyShow, { everyShow = false }, label = { Text(stringResource(Res.string.coming_up_yours)) })
                        FilterChip(everyShow, { everyShow = true }, label = { Text(stringResource(Res.string.coming_up_every)) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(month == null, { ahead = null }, label = { Text(stringResource(Res.string.coming_up_weeks)) })
                        FilterChip(month != null, { if (month == null) ahead = 0 }, label = { Text(stringResource(Res.string.coming_up_by_month)) })
                    }
                    if (month != null) {
                        val before = stringResource(Res.string.coming_up_month_before)
                        val after = stringResource(Res.string.coming_up_month_after)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { ahead = (ahead ?: 0) - 1 }, enabled = (ahead ?: 0) > 0, modifier = Modifier.semantics { contentDescription = before }) { Text("−") }
                            Text(month.label.text(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f))
                            TextButton(onClick = { ahead = (ahead ?: 0) + 1 }, enabled = (ahead ?: 0) < ComingUp.MONTHS, modifier = Modifier.semantics { contentDescription = after }) { Text("+") }
                        }
                        MonthGrid(month, today, days) { day -> scope.launch { listState.animateScrollToItem(1 + days.takeWhile { it.day < day }.sumOf { 1 + it.entries.size }) } }
                    }
                    val failed = answer?.exceptionOrNull()
                    when {
                        answer == null -> Text(stringResource(Res.string.coming_up_reading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        failed != null -> {
                            Text(stringResource(Res.string.coming_up_failed, failed.saidText() ?: failed::class.simpleName.orEmpty()), color = MaterialTheme.colorScheme.error)
                            OutlinedButton(onClick = { tries++ }) { Text(stringResource(Res.string.coming_up_try_again)) }
                        }
                        days.isEmpty() && month != null -> Text(stringResource(Res.string.coming_up_month_empty, month.label.text()))
                        days.isEmpty() -> Text(stringResource(if (everyShow) Res.string.coming_up_empty_every else Res.string.coming_up_empty_yours))
                    }
                }
            }
        }
        days.forEach { day ->
            item("day/${day.day}") {
                Text(
                    ComingUp.dayLabel(day.day, today).text(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 18.dp, bottom = 4.dp).semantics { heading() },
                )
            }
            items(day.entries, key = { it.key }) { e ->
                EntryLine(actions, page!!, e) {
                    when (e) {
                        is EpisodesAiring -> actions.nav.navigate(DetailsRoute(e.seriesId ?: e.episodes.first().id))
                        is SessionPlanned -> actions.nav.navigate(GroupRoute(e.groupId))
                        is PartOpens -> actions.nav.navigate(GroupRoute(e.groupId, e.titleId))
                        is TitlesComeRound -> actions.nav.navigate(e.groupId?.let { GroupRoute(it, e.titleId) } ?: PlaylistRoute(e.titleId, at = e.items.first().id))
                    }
                }
            }
        }
        if (page != null) item("note") {
            Text(
                stringResource(Res.string.coming_up_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 20.dp),
            )
        }
    }
}

/** The month's days in weeks, Sunday first: a day with something is marked, and opens its lines. */
@Composable
private fun MonthGrid(month: ComingUpMonth, today: Long, days: List<ComingUpDay>, onDay: (Long) -> Unit) {
    val byDay = days.associateBy { it.day }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            (0..6).forEach { d -> Text(Words("", listOf(Weekday(d, short = true))).text(), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        month.weeks.forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { day ->
                    val of = day?.let { byDay[it] }
                    val said = if (of == null) null else pluralStringResource(Res.plurals.coming_up_day_entries, of.entries.size, ComingUp.dayLabel(of.day, today).text(), of.entries.size)
                    Column(
                        Modifier.weight(1f).height(48.dp).then(if (of == null) Modifier else Modifier.pressable({ onDay(of.day) }).semantics { contentDescription = said.orEmpty() }),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        if (day != null) Text(
                            (day - month.firstDay + 1).toString(), style = MaterialTheme.typography.bodyMedium, fontWeight = if (of != null) FontWeight.Bold else null,
                            color = if (day == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = if (day < today) 0.45f else 1f),
                        )
                        Box(Modifier.padding(top = 3.dp).width(6.dp).height(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (of != null) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent))
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryLine(actions: AppActions, page: ComingUpPage, entry: ComingUpEntry, onClick: () -> Unit) {
    // An episode as the spoiler settings let it be shown: its name and its picture.
    val picture = page.pictureOf(entry)?.let { spoilerSafe(it) }
    val name = picture?.takeIf { entry is EpisodesAiring }?.name
    Row(
        Modifier.fillMaxWidth().pressable(onClick).padding(horizontal = ScreenPadding, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(96.dp).height(54.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
            picture?.let { p ->
                val shown = LocalDisplayPrefs.current.cardPicture(p)
                AsyncImage(actions.server.cardImage(shown, CardShape.WIDE), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(shown))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(entry.title.text(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.detail(name).text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
