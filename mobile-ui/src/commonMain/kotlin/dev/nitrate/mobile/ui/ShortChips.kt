package dev.nitrate.mobile.ui

import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.nitrate.core.pages.shortList
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.short_chips_more
import org.jetbrains.compose.resources.stringResource

/** A long list of choices as chips for the caller's row: core [shortList], then More, which puts the rest in its place. */
@Composable
internal fun <T> ShortChips(all: List<T>, recommended: List<T>, current: T, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    var everything by rememberSaveable { mutableStateOf(false) }
    shortList(all, recommended, current, everything).forEach { v -> FilterChip(selected = v == current, onClick = { onPick(v) }, label = { Text(label(v)) }) }
    if (!everything) FilterChip(selected = false, onClick = { everything = true }, label = { Text(stringResource(Res.string.short_chips_more)) })
}
