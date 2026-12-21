package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.core.model.AirDates
import dev.nitrate.core.stats.GroupStats
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.group_page_you
import dev.nitrate.mobile.ui.res.group_stats_failed
import dev.nitrate.mobile.ui.res.group_stats_key_everyone
import dev.nitrate.mobile.ui.res.group_stats_key_none
import dev.nitrate.mobile.ui.res.group_stats_key_some
import dev.nitrate.mobile.ui.res.group_stats_open
import dev.nitrate.mobile.ui.res.group_stats_people
import dev.nitrate.mobile.ui.res.group_stats_reading
import dev.nitrate.mobile.ui.res.group_stats_since
import dev.nitrate.mobile.ui.res.group_stats_titles
import dev.nitrate.mobile.ui.res.group_stats_together
import dev.nitrate.mobile.ui.res.group_stats_together_detail
import dev.nitrate.mobile.ui.res.group_stats_together_none
import dev.nitrate.mobile.ui.res.group_stats_watched
import dev.nitrate.showviews.UseBar
import dev.nitrate.showviews.UseKey
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** A watch group's own numbers, in a sheet from its page (also shot on its own in the screenshot tests). */
@Composable
fun GroupStatsContent(actions: AppActions, groupId: String) {
    var stats by remember(groupId) { mutableStateOf<GroupStats?>(null) }
    var error by remember(groupId) { mutableStateOf<String?>(null) }
    LaunchedEffect(groupId) {
        runCatching { actions.server.groupStats(groupId) }
            .onSuccess { stats = it }
            .onFailure { if (it is CancellationException) throw it; error = getString(Res.string.group_stats_failed, it.said() ?: it::class.simpleName.orEmpty()) }
    }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        val s = stats
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.group_stats_open), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            Text(s?.let { stringResource(Res.string.group_stats_since, AirDates.full(it.sinceMs).text()) } ?: error ?: stringResource(Res.string.group_stats_reading), style = MaterialTheme.typography.bodyMedium, color = quiet)
        }
        if (s == null) return@Column
        Part(stringResource(Res.string.group_stats_watched)) { Text(s.watchedSaid.text(), style = MaterialTheme.typography.bodyLarge) }
        Part(stringResource(Res.string.group_stats_together)) {
            s.togetherSaid?.let { Text(it.text(), style = MaterialTheme.typography.bodyLarge) }
            s.weekdaySaid?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium) }
            Text(stringResource(if (s.together == 0) Res.string.group_stats_together_none else Res.string.group_stats_together_detail), style = MaterialTheme.typography.bodySmall, color = quiet)
        }
        if (s.titles.isNotEmpty()) Part(stringResource(Res.string.group_stats_titles)) {
            UseKey(
                listOf(Res.string.group_stats_key_everyone, Res.string.group_stats_key_some, Res.string.group_stats_key_none).map { stringResource(it) },
                MaterialTheme.colorScheme.primary, quiet.copy(alpha = 0.25f), MaterialTheme.typography.labelMedium.copy(color = quiet),
            )
            s.titles.forEach { t ->
                Column(Modifier.padding(top = 6.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(t.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    UseBar(t, MaterialTheme.colorScheme.primary, quiet.copy(alpha = 0.25f))
                    Text(t.said.text(), style = MaterialTheme.typography.bodySmall, color = quiet)
                }
            }
        }
        Part(stringResource(Res.string.group_stats_people)) {
            s.people.forEach { p ->
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(if (p.userId == null) stringResource(Res.string.group_page_you) else p.name, modifier = Modifier.weight(1f), maxLines = 1)
                    Text("${p.parts}", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun Part(title: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
    content()
}
