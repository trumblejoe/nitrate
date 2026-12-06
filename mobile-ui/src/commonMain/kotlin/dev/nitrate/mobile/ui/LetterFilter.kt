package dev.nitrate.mobile.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nitrate.core.pages.Browse
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.letter_filter_all
import dev.nitrate.mobile.ui.res.letter_filter_numbers
import org.jetbrains.compose.resources.stringResource

/** The letter choice that reads every title, beside "#" and A–Z. */
const val ALL_LETTERS = "all"

/**
 * Which titles a library-wide page reads: All titles, "#" (numbers and symbols) or one letter
 * (`Browse.letterRange`: by sort name, a show's episodes by the show's), so a big library can be
 * read a part at a time. [chosen] is [ALL_LETTERS], a letter, or null when nothing is chosen yet.
 */
@Composable
fun LetterFilter(chosen: String?, onChoose: (String) -> Unit, modifier: Modifier = Modifier) {
    val numbers = stringResource(Res.string.letter_filter_numbers)
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(chosen == ALL_LETTERS, { onChoose(ALL_LETTERS) }, label = { Text(stringResource(Res.string.letter_filter_all)) })
        Browse.LETTERS.forEach { l ->
            FilterChip(chosen == l, { onChoose(l) }, label = { Text(l) },
                modifier = if (l == "#") Modifier.semantics { contentDescription = numbers } else Modifier)
        }
    }
}

/** The letter to ask the server for: null for every title. */
fun serverLetter(chosen: String?): String? = chosen?.takeIf { it != ALL_LETTERS }
