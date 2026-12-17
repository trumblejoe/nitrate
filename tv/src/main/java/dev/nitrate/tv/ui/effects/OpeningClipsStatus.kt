package dev.nitrate.tv.ui.effects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.themes.OpeningShow
import dev.nitrate.core.themes.OpeningStatus
import dev.nitrate.core.themes.OpeningsReport
import dev.nitrate.tv.R

/**
 * Beside "Openings behind details pages": how many shows have their clip, and (opened) each show's
 * line. Asked of the server once, while this is on screen.
 */
@Composable
internal fun OpeningClipsStatus(container: AppContainer) {
    // null: asking; a report with no shows and off: none to show.
    val report by produceState<Result<OpeningsReport?>?>(null) { value = runCatching { container.server.openingClips() } }
    var open by remember { mutableStateOf(false) }
    val r = report
    val summary = when {
        r == null -> stringResource(R.string.openings_status_asking)
        r.isFailure -> stringResource(R.string.openings_status_unreachable)
        r.getOrNull() == null -> stringResource(R.string.openings_status_no_companion)
        r.getOrNull()?.on == false -> stringResource(R.string.openings_status_off)
        else -> r.getOrNull()!!.let { stringResource(R.string.openings_status_summary, it.count(OpeningStatus.READY), it.shows.size, it.startHour, it.endHour) }
    }
    val shows = r?.getOrNull()?.takeIf { it.on }?.shows.orEmpty()
    ListItem(
        selected = false, onClick = { if (shows.isNotEmpty()) open = true },
        headlineContent = { Text(stringResource(R.string.openings_status_title)) },
        supportingContent = { Text(summary) },
        trailingContent = { if (shows.isNotEmpty()) Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (open) {
        dev.nitrate.tv.ui.lists.TvPanel({ open = false }, width = 620) {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item { Text(stringResource(R.string.openings_status_title), style = MaterialTheme.typography.headlineSmall) }
                item { Text(summary, style = MaterialTheme.typography.bodyMedium) }
                items(shows, key = { it.showId }) { show ->
                    ListItem(
                        selected = false, onClick = {},
                        headlineContent = { Text(show.name) },
                        supportingContent = { Text(statusLine(show)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun statusLine(show: OpeningShow): String = when (show.status) {
    OpeningStatus.READY -> stringResource(R.string.openings_status_ready, show.megabytes)
    OpeningStatus.WAITING -> stringResource(R.string.openings_status_waiting)
    OpeningStatus.NONE -> stringResource(R.string.openings_status_none)
    OpeningStatus.FAILED -> stringResource(R.string.openings_status_failed)
    OpeningStatus.KEPT_OUT -> stringResource(R.string.openings_status_kept_out)
    OpeningStatus.REFUSED -> stringResource(R.string.openings_status_refused)
    OpeningStatus.OFF -> stringResource(R.string.openings_status_off)
}
