package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.admin.BulkEdit
import dev.nitrate.core.admin.LockableField
import dev.nitrate.core.model.MediaItem
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.bulk_edit_fields_lock
import dev.nitrate.mobile.ui.res.bulk_edit_fields_unlock
import dev.nitrate.mobile.ui.res.bulk_edit_none
import dev.nitrate.mobile.ui.res.bulk_edit_remove_genres
import dev.nitrate.mobile.ui.res.bulk_edit_set_rating
import dev.nitrate.mobile.ui.res.bulk_edit_whole_item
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
import dev.nitrate.mobile.ui.res.cancel

/** What happens to the titles' age rating. */
private enum class RatingChange { UNCHANGED, CLEAR, SET }

/** "a, b , c" → {a, b, c}. */
fun words(text: String): Set<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

/**
 * Edits many titles at once (admins): add or remove genres, tags and studios, set or clear the
 * age rating, lock or unlock fields or whole items. Always shows what will change, and to how
 * many titles, before anything is saved; then each title's result.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    var ratingChange by remember { mutableStateOf(RatingChange.UNCHANGED) }
    var ratingText by remember { mutableStateOf("") }
    // Set with nothing typed changes nothing.
    val rating = when (ratingChange) { RatingChange.UNCHANGED -> null; RatingChange.CLEAR -> ""; RatingChange.SET -> ratingText.trim().ifEmpty { null } }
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
                    if (presentGenres.isNotEmpty()) TicksLine(stringResource(Res.string.bulk_edit_remove_genres), presentGenres.map { it to it }, removeGenres, stringResource(Res.string.bulk_edit_none)) { g ->
                        removeGenres = if (g in removeGenres) removeGenres - g else removeGenres + g
                    }
                    Text(stringResource(Res.string.bulk_edit_tags), style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(addTags, { addTags = it }, label = { Text(stringResource(Res.string.bulk_edit_add_commas)) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(removeTags, { removeTags = it }, label = { Text(stringResource(Res.string.bulk_edit_remove)) }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(Res.string.bulk_edit_studios), style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(addStudios, { addStudios = it }, label = { Text(stringResource(Res.string.bulk_edit_add_commas)) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(removeStudios, { removeStudios = it }, label = { Text(stringResource(Res.string.bulk_edit_remove)) }, modifier = Modifier.fillMaxWidth())
                    ChoiceLine(
                        stringResource(Res.string.bulk_edit_age_rating),
                        listOf(RatingChange.UNCHANGED to stringResource(Res.string.bulk_edit_unchanged), RatingChange.CLEAR to stringResource(Res.string.bulk_edit_clear), RatingChange.SET to stringResource(Res.string.bulk_edit_set_rating)),
                        ratingChange,
                    ) { ratingChange = it }
                    if (ratingChange == RatingChange.SET) OutlinedTextField(ratingText, { ratingText = it }, label = { Text(stringResource(Res.string.bulk_edit_set_to)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(Res.string.bulk_edit_locked), style = MaterialTheme.typography.titleSmall)
                    SettingLines {
                        val fields = LockableField.entries.map { it to it.label.text() }
                        val none = stringResource(Res.string.bulk_edit_none)
                        // A field is locked or unlocked, never both: ticked in one, it leaves the other.
                        TicksLine(stringResource(Res.string.bulk_edit_fields_lock), fields, locks.filterValues { it }.keys, none) { f -> locks = if (locks[f] == true) locks - f else locks + (f to true) }
                        TicksLine(stringResource(Res.string.bulk_edit_fields_unlock), fields, locks.filterValues { !it }.keys, none) { f -> locks = if (locks[f] == false) locks - f else locks + (f to false) }
                        ChoiceLine(
                            stringResource(Res.string.bulk_edit_whole_item),
                            listOf(null to stringResource(Res.string.bulk_edit_unchanged), true to stringResource(Res.string.bulk_edit_lock), false to stringResource(Res.string.bulk_edit_unlock)),
                            lockItem,
                        ) { lockItem = it }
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
