package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.admin.BulkEdit
import dev.nitrate.core.admin.LockableField
import dev.nitrate.core.model.MediaItem
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.bulk_edit_already_set
import dev.nitrate.mobile.ui.res.bulk_edit_apply_to
import dev.nitrate.mobile.ui.res.bulk_edit_changed
import dev.nitrate.mobile.ui.res.bulk_edit_failed
import dev.nitrate.mobile.ui.res.bulk_edit_for_each
import dev.nitrate.mobile.ui.res.bulk_edit_names_and_more
import dev.nitrate.mobile.ui.res.bulk_edit_saving_progress
import dev.nitrate.mobile.ui.res.bulk_edit_title
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import dev.nitrate.mobile.ui.res.bulk_edit_add_commas
import dev.nitrate.mobile.ui.res.bulk_edit_age_rating
import dev.nitrate.mobile.ui.res.bulk_edit_back
import dev.nitrate.mobile.ui.res.bulk_edit_clear
import dev.nitrate.mobile.ui.res.bulk_edit_done
import dev.nitrate.mobile.ui.res.bulk_edit_genres
import dev.nitrate.mobile.ui.res.bulk_edit_lock
import dev.nitrate.mobile.ui.res.bulk_edit_locked
import dev.nitrate.mobile.ui.res.bulk_edit_remove
import dev.nitrate.mobile.ui.res.bulk_edit_review
import dev.nitrate.mobile.ui.res.bulk_edit_set_to
import dev.nitrate.mobile.ui.res.bulk_edit_studios
import dev.nitrate.mobile.ui.res.bulk_edit_tags
import dev.nitrate.mobile.ui.res.bulk_edit_unchanged
import dev.nitrate.mobile.ui.res.bulk_edit_unlock
import dev.nitrate.mobile.ui.res.bulk_edit_whole_item_unchanged
import dev.nitrate.mobile.ui.res.cancel

/** "a, b , c" → {a, b, c}. */
fun words(text: String): Set<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

/**
 * Edits many titles at once (admins): add or remove genres, tags and studios, set or clear the
 * age rating, lock or unlock fields or whole items. Always shows what will change, and to how
 * many titles, before anything is saved; then each title's result.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BulkEditSheet(actions: AppActions, items: List<MediaItem>, libraryGenres: List<String>, onDone: (changed: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf("edit") }
    var addGenres by remember { mutableStateOf("") }
    var removeGenres by remember { mutableStateOf(setOf<String>()) }
    var addTags by remember { mutableStateOf("") }
    var removeTags by remember { mutableStateOf("") }
    var addStudios by remember { mutableStateOf("") }
    var removeStudios by remember { mutableStateOf("") }
    var rating by remember { mutableStateOf<String?>(null) }
    var locks by remember { mutableStateOf(mapOf<LockableField, Boolean>()) }
    var lockItem by remember { mutableStateOf<Boolean?>(null) }
    var progress by remember { mutableStateOf(0 to items.size) }
    var result by remember { mutableStateOf<BulkEdit.Result?>(null) }
    val edit = BulkEdit(
        addGenres = words(addGenres), removeGenres = removeGenres,
        addTags = words(addTags), removeTags = words(removeTags),
        addStudios = words(addStudios), removeStudios = words(removeStudios),
        officialRating = rating,
        lock = locks.filterValues { it }.keys, unlock = locks.filterValues { !it }.keys,
        lockItem = lockItem,
    )
    // The genres the selected titles have (to remove), with the library's as a fallback.
    val presentGenres = (items.flatMap { it.genres } + libraryGenres).distinct().sorted()

    NitrateSheet(onDismissRequest = { if (step != "running") onDone(result?.changed?.let { it > 0 } == true) }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).fadingScroll(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(pluralStringResource(Res.plurals.bulk_edit_title, items.size, items.size), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            when (step) {
                "edit" -> {
                    Text(stringResource(Res.string.bulk_edit_genres), style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(addGenres, { addGenres = it }, label = { Text(stringResource(Res.string.bulk_edit_add_commas)) }, modifier = Modifier.fillMaxWidth())
                    if (presentGenres.isNotEmpty()) {
                        Text(stringResource(Res.string.bulk_edit_remove), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            presentGenres.forEach { g -> FilterChip(g in removeGenres, { removeGenres = if (g in removeGenres) removeGenres - g else removeGenres + g }, label = { Text(g) }) }
                        }
                    }
                    Text(stringResource(Res.string.bulk_edit_tags), style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(addTags, { addTags = it }, label = { Text(stringResource(Res.string.bulk_edit_add_commas)) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(removeTags, { removeTags = it }, label = { Text(stringResource(Res.string.bulk_edit_remove)) }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(Res.string.bulk_edit_studios), style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(addStudios, { addStudios = it }, label = { Text(stringResource(Res.string.bulk_edit_add_commas)) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(removeStudios, { removeStudios = it }, label = { Text(stringResource(Res.string.bulk_edit_remove)) }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(Res.string.bulk_edit_age_rating), style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(rating == null, { rating = null }, label = { Text(stringResource(Res.string.bulk_edit_unchanged)) })
                        FilterChip(rating == "", { rating = "" }, label = { Text(stringResource(Res.string.bulk_edit_clear)) })
                        OutlinedTextField(rating?.takeIf { it.isNotEmpty() }.orEmpty(), { rating = it.ifBlank { null } }, label = { Text(stringResource(Res.string.bulk_edit_set_to)) }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Text(stringResource(Res.string.bulk_edit_locked), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LockableField.entries.forEach { f ->
                            val state = locks[f]
                            FilterChip(state != null, {
                                locks = when (state) { null -> locks + (f to true); true -> locks + (f to false); false -> locks - f }
                            }, label = { Text(when (state) { true -> "🔒 "; false -> "🔓 "; null -> "" } + f.label) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(lockItem == null, { lockItem = null }, label = { Text(stringResource(Res.string.bulk_edit_whole_item_unchanged)) })
                        FilterChip(lockItem == true, { lockItem = true }, label = { Text(stringResource(Res.string.bulk_edit_lock)) })
                        FilterChip(lockItem == false, { lockItem = false }, label = { Text(stringResource(Res.string.bulk_edit_unlock)) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onDone(false) }) { Text(stringResource(Res.string.cancel)) }
                        TextButton(onClick = { step = "review" }, enabled = !edit.isEmpty) { Text(stringResource(Res.string.bulk_edit_review)) }
                    }
                }
                "review" -> {
                    Text(pluralStringResource(Res.plurals.bulk_edit_for_each, items.size, items.size), style = MaterialTheme.typography.bodyMedium)
                    edit.describe().forEach { Text("• " + it.text(), style = MaterialTheme.typography.bodyMedium) }
                    Text(if (items.size > 8) stringResource(Res.string.bulk_edit_names_and_more, items.take(8).joinToString { it.name }, items.size - 8) else items.take(8).joinToString { it.name }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { step = "edit" }) { Text(stringResource(Res.string.bulk_edit_back)) }
                        TextButton(onClick = {
                            step = "running"
                            scope.launch {
                                result = edit.run(actions.server, items) { done, total -> progress = done to total }
                                step = "done"
                            }
                        }) { Text(stringResource(Res.string.bulk_edit_apply_to, items.size)) }
                    }
                }
                "running" -> {
                    Text(stringResource(Res.string.bulk_edit_saving_progress, progress.first, progress.second))
                    LinearProgressIndicator(progress = { if (progress.second == 0) 0f else progress.first.toFloat() / progress.second }, modifier = Modifier.fillMaxWidth())
                }
                else -> result?.let { r ->
                    Text(stringResource(Res.string.bulk_edit_changed, r.changed) + (if (r.unchanged > 0) " · " + stringResource(Res.string.bulk_edit_already_set, r.unchanged) else "") + if (r.failed.isNotEmpty()) " · " + stringResource(Res.string.bulk_edit_failed, r.failed.size) else "", style = MaterialTheme.typography.bodyLarge)
                    r.failed.forEach { Text("${it.item.name}: ${it.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { onDone(r.changed > 0) }) { Text(stringResource(Res.string.bulk_edit_done)) }
                }
            }
        }
    }
}
