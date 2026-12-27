package dev.nitrate.tv.ui.library

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.lists.ChoiceLine
import dev.nitrate.tv.ui.lists.QuietButton
import dev.nitrate.tv.ui.lists.SettingLines
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TicksLine
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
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

/** What happens to the titles' age rating. */
private enum class RatingChange { UNCHANGED, CLEAR, SET }

private fun words(text: String): Set<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

/**
 * Edits many titles at once (admins), D-pad first: genres, tags and studios to add or remove,
 * the age rating, field and item locks. Shows exactly what will change before saving, then each
 * title's result.
 */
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
    var ratingChange by remember { mutableStateOf(RatingChange.UNCHANGED) }
    var ratingText by remember { mutableStateOf("") }
    // Set with nothing typed changes nothing.
    val rating = when (ratingChange) { RatingChange.UNCHANGED -> null; RatingChange.CLEAR -> ""; RatingChange.SET -> ratingText.trim().ifEmpty { null } }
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
                    QuietButton(onClick = { onDone(false) }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.cancel)) }
                    Button(onClick = { step = "review" }, enabled = !edit.isEmpty) { Text(stringResource(R.string.bulk_edit_review)) }
                }
                Text(stringResource(R.string.bulk_edit_blank_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.bulk_edit_genres), style = MaterialTheme.typography.titleSmall)
                TvTextField(addGenres, { addGenres = it }, stringResource(R.string.bulk_edit_add_genres))
                if (presentGenres.isNotEmpty()) TicksLine(stringResource(R.string.bulk_edit_remove_genres), presentGenres.map { it to it }, removeGenres, stringResource(R.string.bulk_edit_none)) { g ->
                    removeGenres = if (g in removeGenres) removeGenres - g else removeGenres + g
                }
                Text(stringResource(R.string.bulk_edit_tags_studios), style = MaterialTheme.typography.titleSmall)
                TvTextField(addTags, { addTags = it }, stringResource(R.string.bulk_edit_add_tags))
                TvTextField(removeTags, { removeTags = it }, stringResource(R.string.bulk_edit_remove_tags))
                TvTextField(addStudios, { addStudios = it }, stringResource(R.string.bulk_edit_add_studios))
                TvTextField(removeStudios, { removeStudios = it }, stringResource(R.string.bulk_edit_remove_studios))
                ChoiceLine(
                    stringResource(R.string.bulk_edit_age_rating),
                    listOf(RatingChange.UNCHANGED to stringResource(R.string.bulk_edit_unchanged), RatingChange.CLEAR to stringResource(R.string.bulk_edit_clear), RatingChange.SET to stringResource(R.string.bulk_edit_set_rating)),
                    ratingChange,
                ) { ratingChange = it }
                if (ratingChange == RatingChange.SET) TvTextField(ratingText, { ratingText = it }, stringResource(R.string.bulk_edit_rating_placeholder))
                Text(stringResource(R.string.bulk_edit_locked), style = MaterialTheme.typography.titleSmall)
                SettingLines {
                    val fields = LockableField.entries.map { it to it.label.text() }
                    val none = stringResource(R.string.bulk_edit_none)
                    // A field is locked or unlocked, never both: ticked in one, it leaves the other.
                    TicksLine(stringResource(R.string.bulk_edit_fields_lock), fields, locks.filterValues { it }.keys, none) { f -> locks = if (locks[f] == true) locks - f else locks + (f to true) }
                    TicksLine(stringResource(R.string.bulk_edit_fields_unlock), fields, locks.filterValues { !it }.keys, none) { f -> locks = if (locks[f] == false) locks - f else locks + (f to false) }
                    ChoiceLine(
                        stringResource(R.string.bulk_edit_whole_item),
                        listOf(null to stringResource(R.string.bulk_edit_unchanged), true to stringResource(R.string.bulk_edit_lock), false to stringResource(R.string.bulk_edit_unlock)),
                        lockItem,
                    ) { lockItem = it }
                }
            }
            "review" -> {
                Text(pluralStringResource(R.plurals.bulk_edit_review_intro, items.size, items.size))
                edit.describe().forEach { Text("• " + it.text()) }
                Text(if (items.size > 10) stringResource(R.string.bulk_edit_names_and_more, items.take(10).joinToString { it.name }, items.size - 10) else items.take(10).joinToString { it.name }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuietButton(onClick = { step = "edit" }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.bulk_edit_back)) }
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
    TakeFocus(first, step)
}
