package dev.nitrate.tv.ui.library

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.admin.BulkEdit
import dev.nitrate.core.admin.LockableField
import dev.nitrate.core.model.MediaItem
import dev.nitrate.tv.ui.components.TvTextField
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import dev.nitrate.tv.R

private fun words(text: String): Set<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

/**
 * Edits many titles at once (admins), D-pad first: genres, tags and studios to add or remove,
 * the age rating, field and item locks. Shows exactly what will change before saving, then each
 * title's result.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BulkEditDialog(server: MediaServer, items: List<MediaItem>, libraryGenres: List<String>, onDone: (changed: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf("edit") }
    var addGenres by remember { mutableStateOf("") }
    var removeGenres by remember { mutableStateOf(setOf<String>()) }
    var addTags by remember { mutableStateOf("") }
    var removeTags by remember { mutableStateOf("") }
    var addStudios by remember { mutableStateOf("") }
    var removeStudios by remember { mutableStateOf("") }
    var rating by remember { mutableStateOf<String?>(null) }
    var ratingText by remember { mutableStateOf("") }
    var locks by remember { mutableStateOf(mapOf<LockableField, Boolean>()) }
    var lockItem by remember { mutableStateOf<Boolean?>(null) }
    var progress by remember { mutableStateOf(0 to items.size) }
    var result by remember { mutableStateOf<BulkEdit.Result?>(null) }
    val first = remember { FocusRequester() }
    val edit = BulkEdit(
        addGenres = words(addGenres), removeGenres = removeGenres,
        addTags = words(addTags), removeTags = words(removeTags),
        addStudios = words(addStudios), removeStudios = words(removeStudios),
        officialRating = rating,
        lock = locks.filterValues { it }.keys, unlock = locks.filterValues { !it }.keys,
        lockItem = lockItem,
    )
    val presentGenres = (items.flatMap { it.genres } + libraryGenres).distinct().sorted()

    dev.nitrate.tv.ui.lists.TvDialog({ if (step != "running") onDone(result?.changed?.let { it > 0 } == true) }, width = 980) {
        Text(pluralStringResource(R.plurals.bulk_edit_title, items.size, items.size), style = MaterialTheme.typography.headlineSmall)
        when (step) {
            "edit" -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { onDone(false) }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.cancel)) }
                    Button(onClick = { step = "review" }, enabled = !edit.isEmpty) { Text(stringResource(R.string.bulk_edit_review)) }
                }
                Text(stringResource(R.string.bulk_edit_blank_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.bulk_edit_genres), style = MaterialTheme.typography.titleSmall)
                TvTextField(addGenres, { addGenres = it }, stringResource(R.string.bulk_edit_add_genres))
                if (presentGenres.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    presentGenres.forEach { g -> FilterChip(g in removeGenres, { removeGenres = if (g in removeGenres) removeGenres - g else removeGenres + g }) { Text(stringResource(R.string.bulk_edit_remove_genre, g)) } }
                }
                Text(stringResource(R.string.bulk_edit_tags_studios), style = MaterialTheme.typography.titleSmall)
                TvTextField(addTags, { addTags = it }, stringResource(R.string.bulk_edit_add_tags))
                TvTextField(removeTags, { removeTags = it }, stringResource(R.string.bulk_edit_remove_tags))
                TvTextField(addStudios, { addStudios = it }, stringResource(R.string.bulk_edit_add_studios))
                TvTextField(removeStudios, { removeStudios = it }, stringResource(R.string.bulk_edit_remove_studios))
                Text(stringResource(R.string.bulk_edit_age_rating), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(rating == null, { rating = null }) { Text(stringResource(R.string.bulk_edit_unchanged)) }
                    FilterChip(rating == "", { rating = "" }) { Text(stringResource(R.string.bulk_edit_clear)) }
                    FilterChip(!rating.isNullOrEmpty(), { if (ratingText.isNotBlank()) rating = ratingText.trim() }) { Text(if (ratingText.isBlank()) stringResource(R.string.bulk_edit_set_type_below) else stringResource(R.string.bulk_edit_set_to, ratingText.trim())) }
                }
                TvTextField(ratingText, { ratingText = it; if (!rating.isNullOrEmpty()) rating = it.trim().ifEmpty { null } }, stringResource(R.string.bulk_edit_rating_placeholder))
                Text(stringResource(R.string.bulk_edit_locked), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LockableField.entries.forEach { f ->
                        val state = locks[f]
                        FilterChip(state != null, { locks = when (state) { null -> locks + (f to true); true -> locks + (f to false); false -> locks - f } }) {
                            Text(when (state) { true -> stringResource(R.string.bulk_edit_lock_field, f.label.text()); false -> stringResource(R.string.bulk_edit_unlock_field, f.label.text()); null -> f.label.text() })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(lockItem == null, { lockItem = null }) { Text(stringResource(R.string.bulk_edit_whole_unchanged)) }
                    FilterChip(lockItem == true, { lockItem = true }) { Text(stringResource(R.string.bulk_edit_lock_whole)) }
                    FilterChip(lockItem == false, { lockItem = false }) { Text(stringResource(R.string.bulk_edit_unlock_whole)) }
                }
            }
            "review" -> {
                Text(pluralStringResource(R.plurals.bulk_edit_review_intro, items.size, items.size))
                edit.describe().forEach { Text("• " + it.text()) }
                Text(if (items.size > 10) stringResource(R.string.bulk_edit_names_and_more, items.take(10).joinToString { it.name }, items.size - 10) else items.take(10).joinToString { it.name }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { step = "edit" }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.bulk_edit_back)) }
                    Button(onClick = {
                        step = "running"
                        scope.launch {
                            result = edit.run(server, items) { done, total -> progress = done to total }
                            step = "done"
                        }
                    }) { Text(stringResource(R.string.bulk_edit_apply_to, items.size)) }
                }
            }
            "running" -> Text(stringResource(R.string.bulk_edit_saving, progress.first, progress.second))
            else -> result?.let { r ->
                Text(
                    when {
                        r.unchanged > 0 && r.failed.isNotEmpty() -> stringResource(R.string.bulk_edit_result_unchanged_failed, r.changed, r.unchanged, r.failed.size)
                        r.unchanged > 0 -> stringResource(R.string.bulk_edit_result_unchanged, r.changed, r.unchanged)
                        r.failed.isNotEmpty() -> stringResource(R.string.bulk_edit_result_failed, r.changed, r.failed.size)
                        else -> stringResource(R.string.bulk_edit_result, r.changed)
                    },
                )
                r.failed.forEach { Text("${it.item.name}: ${it.reason}", color = MaterialTheme.colorScheme.error) }
                Button(onClick = { onDone(r.changed > 0) }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.bulk_edit_done)) }
            }
        }
    }
    LaunchedEffect(step) { kotlinx.coroutines.delay(50); runCatching { first.requestFocus() } }
}
