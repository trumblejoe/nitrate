package dev.raven.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.raven.android.viewmodel.RowsViewModel
import dev.raven.android.words.text
import dev.raven.core.pages.PageComposer
import dev.raven.core.pages.RowEntry
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.customize_hide_named
import dev.raven.mobile.ui.res.customize_move_named
import dev.raven.mobile.ui.res.page_editor_move_down
import dev.raven.mobile.ui.res.page_editor_move_up
import dev.raven.mobile.ui.res.page_editor_show_row
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.compose.resources.stringResource

/**
 * A page's rows as a list to arrange (Customize's Rows on this page, and Edit rows for a library's section): each
 * dragged by the handle at its left ([onOrder] gets the new order and the row that moved, once it's let go), shown or
 * hidden by the eye at its right, opened by a tap. A screen reader moves them with the handle's own actions.
 */
@Composable
internal fun RowsList(
    vm: RowsViewModel,
    modifier: Modifier = Modifier,
    bottom: Dp = 16.dp,
    detailOf: @Composable (RowEntry) -> String,
    onOrder: (List<String>, RowEntry) -> Unit,
    onHidden: (RowEntry, Boolean) -> Unit,
    onOpen: (RowEntry) -> Unit,
    foot: LazyListScope.() -> Unit = {},
) {
    val saved by vm.entries.collectAsStateWithLifecycle()
    // The order while a row is dragged, and until what was dropped is stored.
    var order by remember { mutableStateOf<List<String>?>(null) }
    var dragging by remember { mutableStateOf<String?>(null) }
    // Where the dragged row's top is, in the list's own window.
    var top by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(saved) { if (dragging == null) order = null }
    val entries = order?.let { PageComposer.arrange(saved, it) } ?: saved
    val now = rememberUpdatedState(entries)
    val moved = rememberUpdatedState(onOrder)
    val list = rememberLazyListState()

    fun info(id: String): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    /** The dragged row takes the place of the one its middle is over. */
    fun settle() {
        val id = dragging ?: return
        val middle = top + (info(id) ?: return).size / 2f
        val over = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != id && middle >= it.offset && middle < it.offset + it.size } ?: return
        val ids = now.value.map { it.id }
        val from = ids.indexOf(id)
        val to = ids.indexOf(over.key)
        if (from < 0 || to < 0) return
        // The list holds on to its first row by key: without this it would scroll along with it.
        if (minOf(from, to) <= list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        order = ids.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun drop() {
        val id = dragging ?: return
        dragging = null
        val ids = now.value.map { it.id }
        val row = saved.firstOrNull { it.id == id }
        if (row == null || ids == saved.map { it.id }) order = null else moved.value(ids, row)
    }

    // Held near the top or bottom, the list moves along under the row.
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    LaunchedEffect(dragging) {
        val id = dragging ?: return@LaunchedEffect
        fun past(): Float {
            val size = info(id)?.size ?: return 0f
            val window = list.layoutInfo
            return when {
                top < window.viewportStartOffset + edge -> top - window.viewportStartOffset - edge
                top + size > window.viewportEndOffset - edge -> top + size - window.viewportEndOffset + edge
                else -> 0f
            }
        }
        // Until it's moved back or the list has come to its end.
        snapshotFlow { past() }.collectLatest {
            while (past() != 0f) {
                withFrameNanos { }
                if (list.scrollBy((past() / 6f).coerceIn(-edge / 4, edge / 4)) == 0f) break
                settle()
            }
        }
    }

    LazyColumn(modifier.fillMaxWidth().fadingEdges(list), state = list, contentPadding = PaddingValues(bottom = bottom)) {
        items(entries, key = { it.id }) { e ->
            val title = vm.titleOf(e).text()
            val held = dragging == e.id
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            Column(
                if (held) Modifier.zIndex(1f).graphicsLayer { translationY = info(e.id)?.let { top - it.offset } ?: 0f; scaleX = 1.02f; scaleY = 1.02f }.darkGlass(MaterialTheme.shapes.medium, solid = true)
                else Modifier.animateItem(),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val move = stringResource(Res.string.customize_move_named, title)
                    val up = stringResource(Res.string.page_editor_move_up)
                    val down = stringResource(Res.string.page_editor_move_down)
                    fun step(by: Int): Boolean {
                        val before = now.value
                        val after = PageComposer.move(before, e.id, by)
                        if (after == before) return false
                        moved.value(after.map { it.id }, e)
                        return true
                    }
                    Box(
                        Modifier.size(48.dp)
                            .semantics { contentDescription = move; customActions = listOf(CustomAccessibilityAction(up) { step(-1) }, CustomAccessibilityAction(down) { step(1) }) }
                            .pointerInput(e.id) {
                                detectVerticalDragGestures(
                                    onDragStart = { info(e.id)?.let { top = it.offset.toFloat(); dragging = e.id } },
                                    onDragEnd = { drop() }, onDragCancel = { drop() },
                                ) { change, by ->
                                    change.consume()
                                    top += by
                                    settle()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { Icon(RavenIcons.Handle, null, tint = quiet) }
                    Column(Modifier.weight(1f).clickable(role = Role.Button) { onOpen(e) }.heightIn(min = 56.dp).padding(vertical = 10.dp, horizontal = 4.dp)) {
                        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (e.hidden) quiet else MaterialTheme.colorScheme.onSurface)
                        Text(detailOf(e), style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { onHidden(e, !e.hidden) }) {
                        Icon(if (e.hidden) RavenIcons.Hidden else RavenIcons.Shown, stringResource(if (e.hidden) Res.string.page_editor_show_row else Res.string.customize_hide_named, title), tint = if (e.hidden) quiet else MaterialTheme.colorScheme.onSurface)
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            }
        }
        foot()
    }
}
