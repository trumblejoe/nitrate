package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Text
import dev.nitrate.core.pages.Browse
import dev.nitrate.tv.R

/** The letter choice that reads every title, beside "#" and A–Z. */
const val ALL_LETTERS = "all"

/**
 * Which titles a library-wide page reads: All titles, "#" (numbers and symbols) or one letter
 * (`Browse.letterRange`: by sort name, a show's episodes by the show's), so a big library can be
 * read a part at a time. [chosen] is [ALL_LETTERS], a letter, or null when nothing is chosen yet.
 */
@Composable
fun LetterFilter(chosen: String?, onChoose: (String) -> Unit, modifier: Modifier = Modifier) {
    val numbers = stringResource(R.string.letter_filter_numbers)
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = ALL_LETTERS) { FilterChip(chosen == ALL_LETTERS, { onChoose(ALL_LETTERS) }) { Text(stringResource(R.string.letter_filter_all)) } }
        items(Browse.LETTERS, key = { it }) { l ->
            FilterChip(chosen == l, { onChoose(l) }, modifier = if (l == "#") Modifier.semantics { contentDescription = numbers } else Modifier) { Text(l) }
        }
    }
}

/** The letter to ask the server for: null for every title. */
fun serverLetter(chosen: String?): String? = chosen?.takeIf { it != ALL_LETTERS }
