package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.diary.Diary
import dev.nitrate.core.diary.DiaryEntry
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.TvTextField
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The watch diary on TV (Companion plugin): every film and episode finished, newest first, with
 * the user's rating and note. OK on one rates it, adds a note or removes it.
 */
@Composable
fun DiaryScreen(server: MediaServer, groups: dev.nitrate.core.partners.PartnersInfo? = null) {
    val groupNames = groups?.groups.orEmpty().associate { it.id to dev.nitrate.core.partners.WithChip.nameOf(it).text() }
    fun groupName(id: String) = groupNames[id]
    var reload by remember { mutableIntStateOf(0) }
    val entries by produceState<Result<List<DiaryEntry>>?>(null, reload) { value = runCatching { server.diary() } }
    var editing by remember { mutableStateOf<DiaryEntry?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val list = entries?.getOrNull()
    val rewatches = remember(list) { list?.let(Diary::rewatches).orEmpty() }
    // Playlist sittings say which playlist (asked only when the diary has some).
    val playlistNames by produceState(emptyMap<String, String>(), list) {
        if (list?.any { it.playlistId != null } == true) value = runCatching { server.playlists().associate { it.id to it.name } }.getOrDefault(emptyMap())
    }
    val date = remember { SimpleDateFormat("EEE d MMM yyyy", Locale.getDefault()) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val first = remember { FocusRequester() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(48.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Text(stringResource(R.string.diary_screen_title), style = MaterialTheme.typography.displaySmall)
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        when {
            entries == null -> item { Text(stringResource(R.string.diary_screen_opening), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            entries?.isFailure == true -> item { Text(stringResource(R.string.diary_screen_open_failed, entries?.exceptionOrNull()?.message.toString()), color = MaterialTheme.colorScheme.error) }
            list.isNullOrEmpty() -> item { Text(stringResource(R.string.diary_screen_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else -> items(list, key = { it.id }) { e ->
                ListItem(
                    selected = false,
                    onClick = { editing = e },
                    modifier = if (e.id == list.first().id) Modifier.focusRequester(first) else Modifier,
                    overlineContent = { Text(date.format(Date(e.watchedAtMs))) },
                    headlineContent = { Text(e.title + (e.year?.takeIf { e.episodeLabel == null }?.let { " ($it)" } ?: "")) },
                    supportingContent = {
                        // A group watch says who with: it's kept apart from the user's own watching.
                        val sub = listOfNotNull(e.episodeLabel, Diary.withLabel(e, ::groupName)?.text(), Diary.inLabel(e, playlistNames::get)?.text(), stringResource(R.string.diary_screen_rewatch).takeIf { e.id in rewatches }, e.note)
                        if (sub.isNotEmpty()) Text(sub.joinToString(" · "), maxLines = 1)
                    },
                    trailingContent = { Text(Diary.stars(e.rating), style = MaterialTheme.typography.titleLarge, color = dev.nitrate.tv.ui.theme.accentText()) },
                )
            }
        }
    }
    LaunchedEffect(list?.firstOrNull()?.id) { if (list?.isNotEmpty() == true) runCatching { first.requestFocus() } }

    editing?.let { e ->
        DiaryEditDialog(
            e,
            onSave = { rating, note ->
                editing = null
                scope.launch {
                    runCatching { server.editDiary(e.id, rating = rating ?: 0, note = note) }.onFailure { message = context.getString(R.string.diary_screen_save_failed, it.said().toString()) }
                    reload++
                }
            },
            onDelete = {
                editing = null
                scope.launch {
                    runCatching { server.deleteDiary(e.id) }.onFailure { message = context.getString(R.string.diary_screen_remove_failed, it.said().toString()) }
                    reload++
                }
            },
            onDismiss = { editing = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiaryEditDialog(e: DiaryEntry, onSave: (rating: Int?, note: String) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var rating by remember { mutableStateOf(e.rating) }
    var note by remember { mutableStateOf(e.note.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss, width = 820) {
        Column(
            Modifier.fillMaxWidth().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(e.title, style = MaterialTheme.typography.headlineSmall)
            e.episodeLabel?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(stringResource(R.string.diary_screen_your_rating), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = rating == null, onClick = { rating = null }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.diary_screen_no_rating)) }
                (1..10).forEach { r -> FilterChip(selected = rating == r, onClick = { rating = r }) { Text(Diary.stars(r)) } }
            }
            TvTextField(note, { note = it }, placeholder = stringResource(R.string.diary_screen_note_placeholder))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { onSave(rating, note) }) { Text(stringResource(R.string.diary_screen_save)) }
                OutlinedButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) { Text(if (confirmDelete) stringResource(R.string.diary_screen_remove_confirm) else stringResource(R.string.diary_screen_remove)) }
                OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.diary_screen_cancel)) }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
