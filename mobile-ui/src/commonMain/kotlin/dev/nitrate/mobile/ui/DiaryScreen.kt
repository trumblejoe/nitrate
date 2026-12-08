package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.core.diary.Diary
import dev.nitrate.core.diary.DiaryEntry
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.diary_back
import dev.nitrate.mobile.ui.res.diary_empty
import dev.nitrate.mobile.ui.res.diary_export
import dev.nitrate.mobile.ui.res.diary_not_rated
import dev.nitrate.mobile.ui.res.diary_note
import dev.nitrate.mobile.ui.res.diary_open_failed
import dev.nitrate.mobile.ui.res.diary_opening
import dev.nitrate.mobile.ui.res.diary_remove
import dev.nitrate.mobile.ui.res.diary_remove_ask
import dev.nitrate.mobile.ui.res.diary_remove_confirm
import dev.nitrate.mobile.ui.res.diary_remove_failed
import dev.nitrate.mobile.ui.res.diary_rewatch
import dev.nitrate.mobile.ui.res.diary_save
import dev.nitrate.mobile.ui.res.diary_title
import dev.nitrate.mobile.ui.res.save_failed
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * The watch diary (Companion plugin): every film and episode finished, newest first by month,
 * with the user's rating and note. Tap one to rate it, add a note or remove it; films export
 * for Letterboxd.
 */
@Composable
fun DiaryScreen(actions: AppActions) {
    var reload by remember { mutableIntStateOf(0) }
    val entries by produceState<Result<List<DiaryEntry>>?>(null, reload) { value = runCatching { actions.server.diary() } }
    var editing by remember { mutableStateOf<DiaryEntry?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val files = dev.nitrate.mobile.platform.rememberFilePickers(onOpened = {}, onResult = { message = it })
    val list = entries?.getOrNull()
    val rewatches = remember(list) { list?.let(Diary::rewatches).orEmpty() }
    val groupsInfo by actions.container.partners.collectAsState()
    val groupNames = groupsInfo?.groups.orEmpty().associate { it.id to dev.nitrate.core.partners.WithChip.nameOf(it).text() }
    fun groupName(id: String) = groupNames[id]
    // Playlist sittings say which playlist (asked only when the diary has some).
    val playlistNames by produceState(emptyMap<String, String>(), list) {
        if (list?.any { it.playlistId != null } == true) value = runCatching { actions.server.playlists().associate { it.id to it.name } }.getOrDefault(emptyMap())
    }

    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { actions.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.diary_back)) }
                Text(stringResource(Res.string.diary_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                if (!list.isNullOrEmpty()) TextButton(onClick = {
                    val offset = dev.nitrate.mobile.platform.timeZoneOffsetMs()
                    files.save("nitrate-diary-letterboxd.csv", "text/csv", Diary.letterboxdCsv(list, offset).encodeToByteArray())
                }) { Text(stringResource(Res.string.diary_export)) }
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        when {
            entries == null -> item { Text(stringResource(Res.string.diary_opening), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            entries?.isFailure == true -> item { Text(stringResource(Res.string.diary_open_failed, entries?.exceptionOrNull()?.message.toString()), color = MaterialTheme.colorScheme.error) }
            list.isNullOrEmpty() -> item { Text(stringResource(Res.string.diary_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else -> list.groupBy { dev.nitrate.mobile.platform.formatPattern(it.watchedAtMs, "MMMM yyyy") }.forEach { (name, inMonth) ->
                item(key = name) { Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)) }
                items(inMonth, key = { it.id }) { e ->
                    Row(Modifier.fillMaxWidth().pressable({ editing = e }).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(dev.nitrate.mobile.platform.formatPattern(e.watchedAtMs, "EEE d"), style = MaterialTheme.typography.labelMedium, color = accentColor(), modifier = Modifier.width(56.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.title + (e.year?.takeIf { e.episodeLabel == null }?.let { " ($it)" } ?: ""), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // A group watch says who with: it's kept apart from the user's own watching.
                            val sub = listOfNotNull(e.episodeLabel, Diary.withLabel(e, ::groupName)?.text(), Diary.inLabel(e, playlistNames::get)?.text(), stringResource(Res.string.diary_rewatch).takeIf { e.id in rewatches })
                            if (sub.isNotEmpty()) Text(sub.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            e.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                        Text(Diary.stars(e.rating), color = accentColor(), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }

    editing?.let { e ->
        DiaryEditDialog(
            e,
            onSave = { rating, note ->
                editing = null
                scope.launch {
                    runCatching { actions.server.editDiary(e.id, rating = rating ?: 0, note = note) }.onFailure { message = getString(Res.string.save_failed, it.said().toString()) }
                    reload++
                }
            },
            onDelete = {
                editing = null
                scope.launch {
                    runCatching { actions.server.deleteDiary(e.id) }.onFailure { message = getString(Res.string.diary_remove_failed, it.said().toString()) }
                    reload++
                }
            },
            onDismiss = { editing = null },
        )
    }
}

/** Rate (half stars), add a note, or remove an entry. */
@Composable
private fun DiaryEditDialog(e: DiaryEntry, onSave: (rating: Int?, note: String) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var rating by remember { mutableFloatStateOf((e.rating ?: 0).toFloat()) }
    var note by remember { mutableStateOf(e.note.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(e.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                e.episodeLabel?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(
                    if (rating.toInt() == 0) stringResource(Res.string.diary_not_rated) else Diary.stars(rating.toInt()),
                    style = MaterialTheme.typography.headlineSmall, color = accentColor(),
                )
                Slider(value = rating, onValueChange = { rating = it }, valueRange = 0f..10f, steps = 9)
                OutlinedTextField(note, { note = it }, label = { Text(stringResource(Res.string.diary_note)) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                if (confirmDelete) Text(stringResource(Res.string.diary_remove_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(rating.toInt().takeIf { it > 0 }, note) }) { Text(stringResource(Res.string.diary_save)) } },
        dismissButton = {
            Row {
                TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) { Text(if (confirmDelete) stringResource(Res.string.diary_remove) else stringResource(Res.string.diary_remove_ask), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            }
        },
    )
}
