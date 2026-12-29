package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.android.nowMs
import dev.nitrate.android.words.text
import dev.nitrate.core.comingup.ComingUp
import dev.nitrate.core.comingup.ComingUpEntry
import dev.nitrate.core.comingup.ComingUpWeek
import dev.nitrate.core.comingup.EpisodesAiring
import dev.nitrate.core.comingup.PartOpens
import dev.nitrate.core.comingup.SessionPlanned
import dev.nitrate.core.comingup.TitlesComeRound
import dev.nitrate.core.comingup.detail
import dev.nitrate.core.comingup.title
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.coming_up_title
import org.jetbrains.compose.resources.stringResource

/**
 * Home's calendar button, beside the avatar: a dot when something is on today, and the next seven days
 * (core [ComingUpWeek]) dropping down from it, each line opening what it names, the whole calendar last.
 */
@Composable
fun ComingUpButton(actions: AppActions) {
    val container = actions.container
    val partners by container.partners.collectAsState()
    // Home is showing by now: read in the background, and only when what's kept is no longer right.
    LaunchedEffect(partners) { container.refreshComingWeek() }
    val week by container.comingWeek.collectAsState()
    val today = ComingUp.today(nowMs(), container.platform.utcOffsetMs())
    val name = stringResource(Res.string.coming_up_title)
    val onToday = week?.todayWords(today)?.text()
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { container.refreshComingWeek(olderThanMs = 60_000L); open = true }, modifier = Modifier.semantics { if (onToday != null) stateDescription = onToday }) {
            Box {
                Icon(Icons.Default.DateRange, name, tint = onPage())
                if (onToday != null) Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(9.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ComingUpWeekList(week, today, onOpen = { open = false; actions.openComingUp(it) }, onCalendar = { open = false; actions.nav.navigate(ComingUpRoute) })
        }
    }
}

/** What drops down: the days with their lines, then the way to the whole calendar. */
@Composable
private fun ComingUpWeekList(week: ComingUpWeek?, today: Long, onOpen: (ComingUpEntry) -> Unit, onCalendar: () -> Unit) {
    val (days, more) = week?.from(today, WEEK_LINES) ?: (emptyList<dev.nitrate.core.comingup.ComingUpDay>() to 0)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.width(300.dp)) {
        if (days.isEmpty()) Text((week?.emptyWords ?: ComingUpWeek.READING).text(), color = quiet, modifier = Modifier.padding(16.dp))
        days.forEach { day ->
            Text(
                ComingUp.dayLabel(day.day, today).text(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = accentTextColor(),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp).semantics { heading() },
            )
            day.entries.forEach { e ->
                Column(Modifier.fillMaxWidth().pressable({ onOpen(e) }).padding(horizontal = 16.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    // Never an episode's name: only its show and number.
                    Text(e.title.text(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(e.detail().text(), style = MaterialTheme.typography.bodySmall, color = quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (more > 0) Text(ComingUpWeek.more(more).text(), style = MaterialTheme.typography.bodySmall, color = quiet, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        HorizontalDivider(Modifier.padding(top = 6.dp))
        Text(
            ComingUp.CALENDAR_NAME.text(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = accentTextColor(),
            modifier = Modifier.fillMaxWidth().pressable(onCalendar).padding(horizontal = 16.dp, vertical = 15.dp),
        )
    }
}

/** Opens what a line of the calendar names: an episode its show, a group's line the group's page, a playlist's the playlist at that title. */
internal fun AppActions.openComingUp(e: ComingUpEntry) = when (e) {
    is EpisodesAiring -> nav.openDetails(DetailsRoute(e.seriesId ?: e.episodes.first().id))
    // Going on now: joining it is asked here.
    is SessionPlanned -> if (e.live && container.groupSessions.offerLive(e.groupId)) Unit else nav.navigate(GroupRoute(e.groupId))
    is PartOpens -> nav.navigate(GroupRoute(e.groupId, e.titleId))
    is TitlesComeRound -> nav.navigate(e.groupId?.let { GroupRoute(it, e.titleId) } ?: PlaylistRoute(e.titleId, at = e.items.first().id))
}

/** How many lines drop down before the rest are only counted. */
private const val WEEK_LINES = 8
