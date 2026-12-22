package dev.nitrate.tv.ui.partners

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.core.model.AirDates
import dev.nitrate.core.stats.GroupStats
import dev.nitrate.showviews.UseBar
import dev.nitrate.showviews.UseKey
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.settings.Stop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** A watch group's own numbers in a side panel: each part takes focus, so the D-pad scrolls through them; Back closes it. */
@Composable
internal fun GroupStatsPanel(container: AppContainer, groupId: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var stats by remember(groupId) { mutableStateOf<GroupStats?>(null) }
    var error by remember(groupId) { mutableStateOf<String?>(null) }
    LaunchedEffect(groupId) {
        runCatching { container.server.groupStats(groupId) }
            .onSuccess { stats = it }
            .onFailure { if (it is CancellationException) throw it; error = context.getString(R.string.group_stats_failed, it.said() ?: it::class.simpleName.orEmpty()) }
    }
    val first = remember { FocusRequester() }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val s = stats
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.group_stats_open), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 12.dp))
        if (s == null) Stop(Modifier.focusRequester(first)) { Text(error ?: stringResource(R.string.group_stats_reading), color = quiet) }
        else {
            Text(stringResource(R.string.group_stats_since, AirDates.full(s.sinceMs).text()), color = quiet, modifier = Modifier.padding(horizontal = 12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item("watched") {
                    Stop(Modifier.focusRequester(first)) {
                        Heading(stringResource(R.string.group_stats_watched))
                        Text(s.watchedSaid.text(), style = MaterialTheme.typography.titleMedium)
                    }
                }
                item("together") {
                    Stop {
                        Heading(stringResource(R.string.group_stats_together))
                        s.togetherSaid?.let { Text(it.text(), style = MaterialTheme.typography.titleMedium) }
                        s.weekdaySaid?.let { Text(it.text()) }
                        Text(stringResource(if (s.together == 0) R.string.group_stats_together_none else R.string.group_stats_together_detail), color = quiet)
                    }
                }
                if (s.titles.isNotEmpty()) item("titles") {
                    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Heading(stringResource(R.string.group_stats_titles))
                        UseKey(
                            listOf(R.string.group_stats_key_everyone, R.string.group_stats_key_some, R.string.group_stats_key_none).map { stringResource(it) },
                            MaterialTheme.colorScheme.primary, quiet.copy(alpha = 0.25f), MaterialTheme.typography.labelMedium.copy(color = quiet),
                        )
                    }
                }
                items(s.titles, key = { "title/${it.id}" }) { t ->
                    Stop {
                        Text(t.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        UseBar(t, MaterialTheme.colorScheme.primary, quiet.copy(alpha = 0.25f))
                        Text(t.said.text(), color = quiet)
                    }
                }
                item("people") {
                    Stop {
                        Heading(stringResource(R.string.group_stats_people))
                        s.people.forEach { p ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Text(if (p.userId == null) stringResource(R.string.group_page_you) else p.name, modifier = Modifier.weight(1f), maxLines = 1)
                                Text("${p.parts}", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
    // Again once the numbers take the reading line's place, so focus is never left nowhere.
    LaunchedEffect(s != null) { delay(80); runCatching { first.requestFocus() } }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
