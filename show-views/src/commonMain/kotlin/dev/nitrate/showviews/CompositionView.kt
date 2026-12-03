package dev.nitrate.showviews

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.CompositionLayout
import dev.nitrate.core.pages.Heading
import dev.nitrate.core.pages.Slot
import dev.nitrate.core.pages.SlotKind
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Composition: a page of titles laid out on a composition ([ShowSource.composition], core
 * `CompositionLayout`): one title per place in the list's order, so sizes follow the sort. The
 * chosen title is framed; arrows go to the nearest place that way, and past the page's edge to the
 * next page (▶ ▼) or the one before (◀ ▲; ▲ on the first page leaves for the bar). OK opens, Play
 * plays. Touch: tap a title to open it, swipe sideways to turn the page.
 */
@Composable
internal fun CompositionView(source: ShowSource, style: ShowStyle, host: ShowHost, modifier: Modifier) {
    val items = source.items
    val index = rememberChoice(source)
    var focused by remember { mutableStateOf(false) }
    Row(modifier) {
        // A little room round the page, so a chosen title can grow without being cut.
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().clipToBounds().padding(8.dp)) {
            val density = LocalDensity.current
            val footer = 30.dp
            val wPx = with(density) { maxWidth.toPx() }
            val hPx = with(density) { (maxHeight - footer).toPx() }.coerceAtLeast(1f)
            // Laid out for the area's own shape (posters keep theirs), to two decimals so a pixel's change doesn't redo it.
            val aspect = ((wPx / hPx) * 100).roundToInt() / 100f
            val slots = remember(source.composition, aspect) { CompositionLayout.slots(source.composition, aspect) }
            val size = slots.size
            val page = index.intValue / size
            val pages = ceil(items.size / size.toFloat()).toInt().coerceAtLeast(1)
            val pos by animateFloatAsState(page.toFloat(), spring(dampingRatio = 0.9f, stiffness = 160f), label = "composition")
            val current = items.getOrNull(index.intValue)

            fun onPage(p: Int) = (items.size - p * size).coerceIn(0, size)
            fun turn(to: Int, slot: Int): Boolean {
                if (to < 0 || to * size >= items.size) return false
                index.intValue = to * size + slot.coerceIn(0, onPage(to) - 1)
                return true
            }
            fun key(k: ShowKey): Boolean {
                val slot = index.intValue % size
                val here = slots.take(onPage(page))
                val heading = when (k) {
                    ShowKey.LEFT -> Heading.LEFT
                    ShowKey.RIGHT -> Heading.RIGHT
                    ShowKey.UP -> Heading.UP
                    ShowKey.DOWN -> Heading.DOWN
                    ShowKey.OK -> { current?.let(source.onOpen); return true }
                    ShowKey.PLAY -> { current?.let(source.onPlay); return true }
                    ShowKey.BACK -> return false
                }
                CompositionLayout.move(here, slot, heading)?.let { index.intValue = page * size + it; return true }
                // Past the page's edge: the next page from its first place, or the one before at its last.
                return when (heading) {
                    Heading.RIGHT -> turn(page + 1, 0)
                    Heading.DOWN -> turn(page + 1, 0) || true
                    Heading.LEFT -> turn(page - 1, size - 1)
                    Heading.UP -> page > 0 && turn(page - 1, size - 1)
                }
            }

            Box(
                Modifier.fillMaxSize()
                    .onFocusChanged { focused = it.hasFocus }
                    .showInput(current?.let { source.titleOf(it) }, false, host.focus, host.repeats, ::key)
                    .pointerInput(items.size, size) {
                        var drag = 0f
                        detectHorizontalDragGestures(onDragEnd = { drag = 0f }) { change, amount ->
                            change.consume()
                            drag += amount
                            val turnPx = 80.dp.toPx()
                            if (drag <= -turnPx) { turn(page + 1, 0); drag = 0f }
                            if (drag >= turnPx) { turn(page - 1, 0); drag = 0f }
                        }
                    }
                    .pointerInput(items.size, size, page, wPx, hPx) {
                        detectTapGestures { at ->
                            val hit = slots.take(onPage(page)).indexOfFirst { s -> at.x in s.x * wPx..(s.x + s.w) * wPx && at.y in s.y * hPx..(s.y + s.h) * hPx }
                            if (hit >= 0) { index.intValue = page * size + hit; items.getOrNull(page * size + hit)?.let(source.onOpen) }
                        }
                    },
            ) {
                // The page showing, and the next or last one while it slides in.
                for (p in floor(pos).toInt()..ceil(pos).toInt()) {
                    if (p < 0 || p >= pages) continue
                    val shift = (p - pos) * wPx * 1.04f
                    if (abs(shift) > wPx * 1.1f) continue
                    slots.forEachIndexed { j, slot ->
                        val i = p * size + j
                        val item = items.getOrNull(i) ?: return@forEachIndexed
                        androidx.compose.runtime.key(item.id) {
                            val lit = i == index.intValue && (focused || !source.tv)
                            Place(item, slot, wPx, hPx, shift, lit, i == index.intValue, source, style)
                        }
                    }
                }
            }
            // Which page, quietly, at the foot.
            BasicText(
                if (source.complete) "Page ${page + 1} of $pages" else "Page ${page + 1}",
                style = style.label.copy(color = Color.White.copy(alpha = 0.5f)),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 2.dp),
            )
        }
        host.letters?.invoke(Modifier.padding(start = 10.dp)) { i -> index.intValue = i; runCatching { host.focus?.requestFocus() } }
    }
}

/** One title in its place on the page: the feature with its words on its artwork, or a poster with its name under it. */
@Composable
private fun Place(item: MediaItem, slot: Slot, wPx: Float, hPx: Float, shift: Float, lit: Boolean, chosen: Boolean, source: ShowSource, style: ShowStyle) {
    val density = LocalDensity.current
    val grow by animateFloatAsState(if (lit) 1.03f else 1f, label = "place")
    val x = slot.x * wPx + shift
    val y = slot.y * hPx
    val w = slot.w * wPx
    val h = slot.h * hPx
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(with(density) { w.toDp() }, with(density) { h.toDp() })
            .graphicsLayer { scaleX = grow; scaleY = grow },
    ) {
        when (slot.kind) {
            SlotKind.FEATURE -> Box(Modifier.fillMaxSize().then(if (lit) Modifier.border(3.dp, style.accent, shape) else Modifier)) {
                Picture(item, source.server, style, Modifier.fillMaxSize(), kind = ImageKind.BACKDROP, heightPx = h.roundToInt().coerceIn(240, 1080), corner = 10)
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))), RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp))
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BasicText(source.titleOf(item), style = style.display.copy(color = Color.White), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    BasicText(facts(item), style = style.label.copy(color = Color.White.copy(alpha = 0.8f)))
                    source.overviewOf(item)?.let { BasicText(it, style = style.body.copy(color = Color.White.copy(alpha = 0.88f)), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
            SlotKind.ARTWORK -> Box(Modifier.fillMaxSize().then(if (lit) Modifier.border(3.dp, style.accent, shape) else Modifier)) {
                Picture(item, source.server, style, Modifier.fillMaxSize(), kind = ImageKind.BACKDROP, heightPx = h.roundToInt().coerceIn(240, 1080), corner = 10)
                // The chosen one darkens at its foot for its name and facts.
                if (chosen) Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))), RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp))
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BasicText(source.titleOf(item), style = style.title.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicText(facts(item), style = style.label.copy(color = Color.White.copy(alpha = 0.8f)), maxLines = 1)
                }
            }
            SlotKind.MEDIUM, SlotKind.SMALL -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val medium = slot.kind == SlotKind.MEDIUM
                Picture(
                    item, source.server, style,
                    Modifier.fillMaxWidth().weight(1f).then(if (lit) Modifier.border(3.dp, style.accent, shape) else Modifier),
                    heightPx = h.roundToInt().coerceIn(200, 900), corner = 10,
                )
                // A medium poster is always named; a small one while chosen (its room kept, so nothing moves).
                val words = if (medium) 1f else if (chosen) 1f else 0f
                Column(Modifier.graphicsLayer { alpha = words }) {
                    BasicText(source.titleOf(item), style = (if (medium) style.title else style.label).copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (medium) item.productionYear?.let { BasicText(it.toString(), style = style.label.copy(color = Color.White.copy(alpha = 0.6f))) }
                }
            }
        }
    }
}
