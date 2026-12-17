package dev.nitrate.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.nitrate.core.themes.OpeningShow
import dev.nitrate.core.themes.OpeningStatus
import dev.nitrate.core.themes.OpeningsReport
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.openings_status_kept_out
import dev.nitrate.mobile.ui.res.openings_status_refused
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.openings_status_asking
import dev.nitrate.mobile.ui.res.openings_status_failed
import dev.nitrate.mobile.ui.res.openings_status_no_companion
import dev.nitrate.mobile.ui.res.openings_status_none
import dev.nitrate.mobile.ui.res.openings_status_off
import dev.nitrate.mobile.ui.res.openings_status_ready
import dev.nitrate.mobile.ui.res.openings_status_summary
import dev.nitrate.mobile.ui.res.openings_status_title
import dev.nitrate.mobile.ui.res.openings_status_unreachable
import dev.nitrate.mobile.ui.res.openings_status_waiting
import org.jetbrains.compose.resources.stringResource

/**
 * Beside "Openings behind details pages": how many shows have their clip, and (tapped) each show's
 * line. Asked of the server once, while this is on screen.
 */
@Composable
internal fun OpeningClipsStatus() {
    val container = LocalAppContainer.current ?: return
    val report by produceState<Result<OpeningsReport?>?>(null) { value = runCatching { container.server.openingClips() } }
    var open by remember { mutableStateOf(false) }
    val r = report
    val summary = when {
        r == null -> stringResource(Res.string.openings_status_asking)
        r.isFailure -> stringResource(Res.string.openings_status_unreachable)
        r.getOrNull() == null -> stringResource(Res.string.openings_status_no_companion)
        r.getOrNull()?.on == false -> stringResource(Res.string.openings_status_off)
        else -> r.getOrNull()!!.let { stringResource(Res.string.openings_status_summary, it.count(OpeningStatus.READY), it.shows.size, it.startHour, it.endHour) }
    }
    val shows = r?.getOrNull()?.takeIf { it.on }?.shows.orEmpty()
    ListItem(
        modifier = if (shows.isNotEmpty()) Modifier.clickable { open = true } else Modifier,
        headlineContent = { Text(stringResource(Res.string.openings_status_title)) },
        supportingContent = { Text(summary) },
    )
    if (open) {
        NitrateDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(Res.string.close)) } },
            title = { Text(stringResource(Res.string.openings_status_title)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(shows, key = { it.showId }) { show ->
                        ListItem(headlineContent = { Text(show.name) }, supportingContent = { Text(statusLine(show)) })
                    }
                }
            },
        )
    }
}

@Composable
private fun statusLine(show: OpeningShow): String = when (show.status) {
    OpeningStatus.READY -> stringResource(Res.string.openings_status_ready, show.megabytes)
    OpeningStatus.WAITING -> stringResource(Res.string.openings_status_waiting)
    OpeningStatus.NONE -> stringResource(Res.string.openings_status_none)
    OpeningStatus.FAILED -> stringResource(Res.string.openings_status_failed)
    OpeningStatus.KEPT_OUT -> stringResource(Res.string.openings_status_kept_out)
    OpeningStatus.REFUSED -> stringResource(Res.string.openings_status_refused)
    OpeningStatus.OFF -> stringResource(Res.string.openings_status_off)
}
