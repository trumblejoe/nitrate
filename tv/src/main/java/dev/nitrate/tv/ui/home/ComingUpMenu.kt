package dev.nitrate.tv.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.nowMs
import dev.nitrate.android.words.text
import dev.nitrate.core.comingup.ComingUp
import dev.nitrate.core.comingup.ComingUpWeek
import dev.nitrate.core.comingup.detail
import dev.nitrate.core.comingup.title
import dev.nitrate.core.pages.MenuStops
import dev.nitrate.tv.ui.pages.LocalTvContainer
import dev.nitrate.showviews.look.surfaceEdge

/** Whether [entry] is the Coming up stop, a group's copy of it on the bar (`group:x/coming-up`) included. */
internal fun isComingUp(entry: NavEntry): Boolean = entry.id.substringAfterLast('/') == MenuStops.COMING_UP

private fun AppContainer.dayNow(): Long = ComingUp.today(nowMs(), platform.utcOffsetMs())

/** A stop's words on its line: Coming up says when something is on today ("Coming up · 2 today"). */
@Composable
internal fun stopLabel(entry: NavEntry): String {
    val container = LocalTvContainer.current
    if (container == null || !isComingUp(entry)) return entry.label
    val week by container.comingWeek.collectAsState()
    val today = week?.todayWords(container.dayNow())?.text() ?: return entry.label
    return "${entry.label} · $today"
}

/**
 * The next seven days, day by day, for the Coming up stop in focus: read only, nothing here takes focus (OK
 * on the stop opens the calendar). [lines]: how many entries there's room for; the rest are counted.
 */
@Composable
internal fun ComingUpDays(container: AppContainer, lines: Int, dayWidth: Dp, modifier: Modifier = Modifier) {
    // Looked at: read again when it's more than a minute old.
    LaunchedEffect(Unit) { container.refreshComingWeek(olderThanMs = 60_000L) }
    val week by container.comingWeek.collectAsState()
    val today = container.dayNow()
    val (days, more) = week?.from(today, lines) ?: (emptyList<dev.nitrate.core.comingup.ComingUpDay>() to 0)
    val quiet = Color.White.copy(alpha = 0.7f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (days.isEmpty()) Text((week?.emptyWords ?: ComingUpWeek.READING).text(), style = MaterialTheme.typography.bodyLarge, color = quiet)
        days.forEach { day ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    ComingUp.dayLabel(day.day, today).text(), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(dayWidth),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    day.entries.forEach { e ->
                        Column {
                            // Never an episode's name: only its show and number.
                            Text(e.title.text(), style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(e.detail().text(), style = MaterialTheme.typography.bodySmall, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (more > 0) Text(ComingUpWeek.more(more).text(), style = MaterialTheme.typography.bodySmall, color = quiet)
    }
}

/** [ComingUpDays] in a small panel of its own, beside the stop on the rail and the dial and under it on the bar. */
@Composable
internal fun ComingUpCard(modifier: Modifier = Modifier, width: Dp = 380.dp, lines: Int = 6) {
    val container = LocalTvContainer.current ?: return
    val tokens = dev.nitrate.tv.ui.theme.LocalThemeTokens.current
    val shape = RoundedCornerShape(tokens.cornerLarge.dp)
    val ground = if (dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.tvMenuBlack) Color.Black else MaterialTheme.colorScheme.background
    ComingUpDays(
        container, lines, dayWidth = 92.dp,
        modifier = modifier.width(width).background(ground, shape).surfaceEdge(tokens, shape, dev.nitrate.core.look.DarkGlass.EDGE.map { Color(it) }).padding(18.dp),
    )
}
