package dev.nitrate.tv.ui.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.diagnostics.TrackBatch
import dev.nitrate.core.diagnostics.TrackFixes
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.languageName
import dev.nitrate.tv.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Make subtitle tracks for a whole season or show (admins, the Companion's `trackbatch`): signs and
 * songs or foreign-language lines for every episode, from its full text subtitles in one language,
 * made one at a time on the server (it goes on if this is closed); how far it has got, and each
 * episode refused with why.
 */
@Composable
internal fun MakeTracksPanel(container: AppContainer, item: MediaItem, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var episodes by remember { mutableStateOf<List<MediaItem>?>(null) }
    var languages by remember { mutableStateOf<List<String>>(emptyList()) }
    var language by remember { mutableStateOf<String?>(null) }
    var kind by remember { mutableStateOf(TrackFixes.SIGNS) }
    var batch by remember { mutableStateOf<TrackBatch?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(item.id) {
        val list = runCatching { container.episodesOf(item) }.getOrDefault(emptyList())
        languages = container.batchLanguages(list)
        language = languages.firstOrNull()
        episodes = list
        // A batch still running (started here or elsewhere) is shown rather than a new one offered.
        batch = container.trackBatch()?.takeIf { it.running }
    }
    // While the server works: how far it has got, every few seconds.
    LaunchedEffect(batch?.running) {
        while (batch?.running == true) {
            delay(3_000)
            container.trackBatch()?.let { batch = it }
        }
    }
    val numbers = remember(episodes) { episodes.orEmpty().associate { it.id to dev.nitrate.core.diagnostics.HealthLabels.of(it) } }
    dev.nitrate.tv.ui.lists.TvPanel(onDismiss, width = 600) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.make_tracks_title), style = MaterialTheme.typography.headlineSmall)
            val list = episodes
            val b = batch
            when {
                b != null -> {
                    Text(stringResource(R.string.make_tracks_progress, b.done, b.total, b.made))
                    if (b.running) Text(stringResource(R.string.make_tracks_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    b.current?.let { id -> numbers[id]?.let { Text(stringResource(R.string.make_tracks_now, it), style = MaterialTheme.typography.bodySmall) } }
                    b.refused.forEach { r -> Text(stringResource(R.string.make_tracks_refused, numbers[r.itemId] ?: r.itemId, r.message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.close)) }
                }
                list == null -> Text(stringResource(R.string.working), color = MaterialTheme.colorScheme.onSurfaceVariant)
                list.isEmpty() || languages.isEmpty() -> {
                    Text(stringResource(if (list.isEmpty()) R.string.make_tracks_no_episodes else R.string.make_tracks_no_language))
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.close)) }
                }
                else -> {
                    listOf(
                        Triple(TrackFixes.SIGNS, R.string.make_track_signs, R.string.make_track_signs_detail),
                        Triple(TrackFixes.FOREIGN, R.string.make_track_foreign, R.string.make_track_foreign_detail),
                    ).forEach { (k, title, detail) ->
                        ListItem(
                            selected = kind == k,
                            onClick = { kind = k },
                            headlineContent = { Text(stringResource(title)) },
                            supportingContent = { Text(stringResource(detail)) },
                            trailingContent = if (kind == k) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                            modifier = if (k == TrackFixes.SIGNS) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                    languages.forEach { l ->
                        ListItem(
                            selected = language == l,
                            onClick = { language = l },
                            headlineContent = { Text(stringResource(R.string.make_tracks_language, languageName(l))) },
                            trailingContent = if (language == l) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                        )
                    }
                    Text(pluralStringResource(R.plurals.make_tracks_count, list.size, list.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = {
                            scope.launch {
                                runCatching { container.startTrackBatch(list, kind, language) }
                                    .onSuccess { batch = it }
                                    .onFailure { error = it.message }
                            }
                        }) { Text(stringResource(R.string.make_tracks_start)) }
                        OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    }
                }
            }
        }
    }
    LaunchedEffect(episodes == null, batch == null) { runCatching { first.requestFocus() } }
}

/** Whether More offers making tracks for a whole [item] (a show or a season). */
internal fun makesTracksFor(item: MediaItem): Boolean = item.kind == ItemKind.SERIES || item.kind == ItemKind.SEASON
