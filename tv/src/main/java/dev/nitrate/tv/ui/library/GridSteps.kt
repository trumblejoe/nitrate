package dev.nitrate.tv.ui.library

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * ▲ and ▼ in a TV title grid: one row up or down in the same column. Compose's own focus search can
 * land on the next row's first title when that row isn't built yet (it's below the screen), which
 * in a grid reads as focus jumping back to the left. A shorter last row takes its last title.
 */
internal class GridSteps(private val grid: LazyGridState, private val scope: CoroutineScope, private val keyOf: (Int) -> Any?) {
    private val requesters = mutableMapOf<Int, FocusRequester>()

    /** The requester for the title at [index] (in the titles, not the grid's own items). */
    fun at(index: Int): FocusRequester = requesters.getOrPut(index) { FocusRequester() }

    /**
     * From the title at [from], [rows] rows on (−1 up, +1 down) in a grid of [columns] showing [count] titles;
     * false when there's no row that way among them (the caller leaves the key to Compose).
     */
    fun move(from: Int, rows: Int, columns: Int, count: Int): Boolean {
        if (from < 0 || columns <= 0 || count <= 0) return false
        val row = from / columns + rows
        if (row < 0 || row > (count - 1) / columns) return false
        val target = minOf(row * columns + from % columns, count - 1)
        scope.launch {
            repeat(12) { attempt ->
                if (runCatching { at(target).requestFocus() }.getOrDefault(false)) return@launch
                // Not built yet: bring its row into sight first, by one row's height.
                if (attempt == 0) {
                    val info = grid.layoutInfo
                    val height = info.visibleItemsInfo.firstOrNull { it.key == keyOf(from) }?.size?.height
                        ?: info.visibleItemsInfo.maxOfOrNull { it.size.height } ?: 0
                    runCatching { grid.animateScrollBy(((height + info.mainAxisItemSpacing) * rows).toFloat()) }
                } else delay(16)
            }
        }
        return true
    }
}

@Composable
internal fun rememberGridSteps(grid: LazyGridState, scope: CoroutineScope, keyOf: (Int) -> Any?): GridSteps {
    val latest = androidx.compose.runtime.rememberUpdatedState(keyOf)
    return remember(grid, scope) { GridSteps(grid, scope) { latest.value(it) } }
}
