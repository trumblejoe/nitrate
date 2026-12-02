package dev.nitrate.tv.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/** The section [by] steps from [current] among [ids] (-1 previous, +1 next), or null past either end. */
fun tabStep(ids: List<String>, current: String, by: Int): String? {
    val at = ids.indexOf(current)
    if (at < 0) return null
    return ids.getOrNull(at + by)
}

/**
 * The remote's Channel and Page keys move between a page's sections from anywhere on it, without
 * opening the menu: Channel down / Page up to the previous section, Channel up / Page down to the
 * next. Nothing happens past the first or last.
 */
fun Modifier.tabKeys(ids: List<String>, current: String, onSelect: (String) -> Unit): Modifier =
    if (ids.size < 2) this else onPreviewKeyEvent { e ->
        val by = when (e.key) {
            Key.ChannelDown, Key.PageUp -> -1
            Key.ChannelUp, Key.PageDown -> 1
            else -> return@onPreviewKeyEvent false
        }
        if (e.type == KeyEventType.KeyDown) tabStep(ids, current, by)?.let(onSelect)
        true
    }
