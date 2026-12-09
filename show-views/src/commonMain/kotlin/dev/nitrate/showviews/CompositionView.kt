package dev.nitrate.showviews

import dev.nitrate.android.words.text
import dev.nitrate.core.words.words
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.draw.clip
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
            val carousel = remember(source.composition, aspect) { CompositionLayout.carousel(source.composition, aspect) }
            if (carousel != null) CarouselStage(carousel, wPx, hPx, index, source, style, host) else {
            val slots = remember(source.composition, aspect) { CompositionLayout.slots(source.composition, aspect) }
            val liveSource = androidx.compose.runtime.rememberUpdatedState(source)
            val size = slots.size
            val page = index.intValue / size
            val pages = ceil(items.size / size.toFloat()).toInt().coerceAtLeast(1)
            val pos by animateFloatAsState(page.toFloat(), spring(dampingRatio = 0.9f, stiffness = 160f), label = "composition")
            val current = items.getOrNull(index.intValue)

            fun onPage(p: Int) = (items.size - p * size).coerceIn(0, size)
            // A page jumps a whole page of titles: ask for more while the next page isn't all loaded, so
            // turning never stops at the end of what has loaded so far.
            androidx.compose.runtime.LaunchedEffect(page, items.size) { if (!source.complete && (page + 2) * size > items.size) source.onNeedMore() }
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
                // Up from the top places always leaves for the bar (its buttons, then the jump bar), on any
                // page: the page before is ◀ away.
                return when (heading) {
                    Heading.RIGHT -> turn(page + 1, 0)
                    Heading.DOWN -> turn(page + 1, 0) || true
                    Heading.LEFT -> turn(page - 1, size - 1)
                    Heading.UP -> false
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
                            // The page showing now (a swipe can outlive several), never the one it began on.
                            val now = index.intValue / size
                            if (drag <= -turnPx) { turn(now + 1, 0); drag = 0f }
                            if (drag >= turnPx) { turn(now - 1, 0); drag = 0f }
                        }
                    }
                    .pointerInput(items.size, size, page, wPx, hPx, slots) {
                        detectTapGestures { at ->
                            val hit = slots.take(onPage(page)).indexOfFirst { s -> at.x in s.x * wPx..(s.x + s.w) * wPx && at.y in s.y * hPx..(s.y + s.h) * hPx }
                            if (hit >= 0) { index.intValue = page * size + hit; items.getOrNull(page * size + hit)?.let(liveSource.value.onOpen) }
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
                if (source.complete) words("sv_page_of", page + 1, pages).text() else words("sv_page", page + 1).text(),
                style = style.label.copy(color = Color.White.copy(alpha = 0.5f)),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 2.dp),
            )
            }
        }
        host.letters?.invoke(Modifier.padding(start = 10.dp)) { i -> index.intValue = i; runCatching { host.focus?.requestFocus() } }
    }
}

/**
 * A carousel pattern ([Carousel]): the chosen title stays in its place and the list slides through
 * the others, each title gliding between places as the choice moves; the chosen title's picture
 * fills the pattern's outline, its words sit in the pattern's box. ◀ ▲ the one before (▲ at the
 * first leaves for the bar), ▶ ▼ the next; OK opens, Play plays. Touch: swipe to slide, tap opens.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.CarouselStage(
    carousel: dev.nitrate.core.pages.Carousel, wPx: Float, hPx: Float,
    index: androidx.compose.runtime.MutableIntState, source: ShowSource, style: ShowStyle, host: ShowHost,
) {
    val items = source.items
    val density = LocalDensity.current
    var focused by remember { mutableStateOf(false) }
    val pos by animateFloatAsState(index.intValue.toFloat(), spring(dampingRatio = 0.86f, stiffness = 170f), label = "carousel")
    val current = items.getOrNull(index.intValue)
    // Gestures outlive a composition: they read the title chosen now (and the app's callbacks as they are now).
    val live = androidx.compose.runtime.rememberUpdatedState(source)
    fun step(by: Int): Boolean {
        val next = index.intValue + by
        if (next !in items.indices) return false
        index.intValue = next
        return true
    }
    val slots = carousel.slots
    // A title [d] places from the chosen one (fractional while sliding): its place between the two it's passing.
    fun placeAt(d: Float): Slot? {
        val k = d + carousel.chosen
        if (k < -0.6f || k > slots.lastIndex + 0.6f) return null
        val lo = floor(k).toInt().coerceIn(0, slots.lastIndex)
        val hi = ceil(k).toInt().coerceIn(0, slots.lastIndex)
        val t = (k - floor(k)).coerceIn(0f, 1f)
        val a = slots[lo]; val b = slots[hi]
        return Slot(lerp(a.x, b.x, t), lerp(a.y, b.y, t), lerp(a.w, b.w, t), lerp(a.h, b.h, t), a.kind)
    }
    Box(
        Modifier.fillMaxSize()
            .onFocusChanged { focused = it.hasFocus }
            .showInput(current?.let { source.titleOf(it) }, false, host.focus, host.repeats) { k ->
                when (k) {
                    ShowKey.RIGHT, ShowKey.DOWN -> step(1) || k == ShowKey.DOWN
                    ShowKey.LEFT, ShowKey.UP -> step(-1)
                    ShowKey.OK -> { current?.let(source.onOpen); true }
                    ShowKey.PLAY -> { current?.let(source.onPlay); true }
                    ShowKey.BACK -> false
                }
            }
            .pointerInput(items.size) {
                var drag = 0f
                detectDragGestures(onDragEnd = { drag = 0f }) { change, amount ->
                    change.consume()
                    drag += amount.x + amount.y
                    val stepPx = 70.dp.toPx()
                    while (drag <= -stepPx) { step(1); drag += stepPx }
                    while (drag >= stepPx) { step(-1); drag -= stepPx }
                }
            }
            .pointerInput(items.size, wPx, hPx, carousel) {
                detectTapGestures { at ->
                    // A title tapped: the chosen one opens, another is chosen.
                    val hit = (-carousel.chosen..(slots.lastIndex - carousel.chosen)).firstOrNull { d ->
                        val s = slots[d + carousel.chosen]
                        at.x in s.x * wPx..(s.x + s.w) * wPx && at.y in s.y * hPx..(s.y + s.h) * hPx
                    }
                    when {
                        hit == null -> {}
                        hit == 0 -> items.getOrNull(index.intValue)?.let(live.value.onOpen)
                        else -> step(hit)
                    }
                }
            },
    ) {
        // The chosen title's picture in the pattern's outline, fading from one title to the next.
        if (carousel.picture.size >= 3) androidx.compose.animation.Crossfade(current, label = "picture") { item ->
            if (item != null) {
                val outline = androidx.compose.foundation.shape.GenericShape { size, _ ->
                    carousel.picture.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * size.width, y * size.height) else lineTo(x * size.width, y * size.height) }
                    close()
                }
                Box(
                    Modifier.size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
                        .graphicsLayer { alpha = carousel.pictureAlpha }
                        .clip(outline),
                ) { Picture(item, source.server, style, Modifier.fillMaxSize(), kind = ImageKind.BACKDROP, heightPx = hPx.roundToInt().coerceIn(360, 1080), corner = 0, named = false) }
            }
        }
        // The list, further ones first so the chosen title sits on top.
        val first = (floor(pos).toInt() - carousel.chosen - 1).coerceAtLeast(0)
        val last = (ceil(pos).toInt() + (slots.lastIndex - carousel.chosen) + 1).coerceAtMost(items.lastIndex)
        // Each title's picture asked for once, at the largest place's size, and only scaled as it glides
        // between places: a size changing every frame asked anew every frame, so pictures never arrived.
        val askPx = remember(slots, hPx) { ((slots.maxOf { it.h } * hPx) / 120f).roundToInt().coerceAtLeast(1) * 120 }
        (first..last).sortedByDescending { abs(it - pos) }.forEach { i ->
            val d = i - pos
            val slot = placeAt(d) ?: return@forEach
            val edge = abs(d) - (if (d < 0) carousel.chosen else slots.lastIndex - carousel.chosen)
            val fade = (1f - edge.coerceAtLeast(0f) / 0.6f).coerceIn(0f, 1f)
            androidx.compose.runtime.key(items[i].id) {
                val lit = i == index.intValue && (focused || !source.tv)
                Box(Modifier.graphicsLayer { alpha = fade }) { Place(items[i], slot, wPx, hPx, 0f, lit, i == index.intValue, source, style, askPx) }
            }
        }
        // The chosen title's words in the pattern's box.
        val box = carousel.details
        if (current != null && box != null) {
            Column(
                Modifier.align(Alignment.BottomStart)
                    .offset { IntOffset((box.x * wPx).roundToInt(), -((1f - box.bottom) * hPx).roundToInt()) }
                    .size(width = with(density) { (box.w * wPx).toDp() }, height = androidx.compose.ui.unit.Dp.Unspecified)
                    .padding(bottom = 30.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = if (box.centred) Alignment.CenterHorizontally else Alignment.Start,
            ) {
                val align = if (box.centred) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start
                BasicText(source.titleOf(current), style = style.display.copy(color = Color.White, textAlign = align), maxLines = 2, overflow = TextOverflow.Ellipsis)
                BasicText(source.factsOf(current), style = style.label.copy(color = Color.White.copy(alpha = 0.8f), textAlign = align))
                source.overviewOf(current)?.let { BasicText(it, style = style.body.copy(color = Color.White.copy(alpha = 0.85f), textAlign = align), maxLines = if (box.centred) 2 else 3, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
    // Where you are in the list, quietly, at the foot.
    BasicText(
        if (source.complete) "${index.intValue + 1} of ${items.size}" else "${index.intValue + 1}",
        style = style.label.copy(color = Color.White.copy(alpha = 0.5f)),
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 2.dp),
    )
}

/** One title in its place on the page: the feature with its words on its artwork, or a poster with its name under it. */
@Composable
private fun Place(item: MediaItem, slot: Slot, wPx: Float, hPx: Float, shift: Float, lit: Boolean, chosen: Boolean, source: ShowSource, style: ShowStyle, askPx: Int? = null) {
    val density = LocalDensity.current
    val grow by animateFloatAsState(if (lit) 1.03f else 1f, label = "place")
    val x = slot.x * wPx + shift
    val y = slot.y * hPx
    val w = slot.w * wPx
    val h = slot.h * hPx
    val corner = dev.nitrate.showviews.look.LocalThemeTokens.current.cornerMedium.dp
    val shape = RoundedCornerShape(corner)
    // The picture's size asked of the server: fixed for a title as it moves ([askPx]), else its place's,
    // in steps, so a place's size changing by a little never asks again.
    val ask = askPx ?: ((h / 120f).roundToInt().coerceAtLeast(1) * 120)
    Box(
        Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(with(density) { w.toDp() }, with(density) { h.toDp() })
            .graphicsLayer { scaleX = grow; scaleY = grow },
    ) {
        when (slot.kind) {
            SlotKind.FEATURE -> Box(Modifier.fillMaxSize().then(if (lit) Modifier.border(3.dp, style.accent, shape) else Modifier)) {
                // Its name is written on it, so no stand-in name while the picture loads.
                Picture(item, source.server, style, Modifier.fillMaxSize(), kind = ImageKind.BACKDROP, heightPx = ask.coerceIn(240, 1080), corner = dev.nitrate.showviews.look.LocalThemeTokens.current.cornerMedium, named = false)
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, dev.nitrate.showviews.look.OnArt.scrim(dev.nitrate.showviews.look.LocalThemeTokens.current, 0.87f))), RoundedCornerShape(bottomStart = corner, bottomEnd = corner))
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BasicText(source.titleOf(item), style = style.display.copy(color = Color.White), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    BasicText(source.factsOf(item), style = style.label.copy(color = Color.White.copy(alpha = 0.8f)))
                    source.overviewOf(item)?.let { BasicText(it, style = style.body.copy(color = Color.White.copy(alpha = 0.88f)), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
            SlotKind.BARE -> Picture(
                item, source.server, style,
                Modifier.fillMaxSize().then(if (lit) Modifier.border(3.dp, style.accent, shape) else Modifier),
                heightPx = ask.coerceIn(200, 900), corner = dev.nitrate.showviews.look.LocalThemeTokens.current.cornerMedium,
            )
            SlotKind.PANEL -> Box(Modifier.fillMaxSize().then(if (lit) Modifier.border(3.dp, style.accent, shape) else Modifier)) {
                Picture(item, source.server, style, Modifier.fillMaxSize(), kind = ImageKind.BACKDROP, heightPx = ask.coerceIn(240, 1080), corner = dev.nitrate.showviews.look.LocalThemeTokens.current.cornerMedium, named = false)
                BasicText(
                    source.titleOf(item), style = style.title.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, dev.nitrate.showviews.look.OnArt.scrim(dev.nitrate.showviews.look.LocalThemeTokens.current, 0.8f))), RoundedCornerShape(bottomStart = corner, bottomEnd = corner))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            SlotKind.ARTWORK -> Box(Modifier.fillMaxSize().then(if (lit) Modifier.border(3.dp, style.accent, shape) else Modifier)) {
                // A stand-in name only where there's room for it to read (not on the spiral's small squares).
                Picture(item, source.server, style, Modifier.fillMaxSize(), kind = ImageKind.BACKDROP, heightPx = ask.coerceIn(240, 1080), corner = dev.nitrate.showviews.look.LocalThemeTokens.current.cornerMedium, named = w > 240f * density.density && !chosen)
                // The chosen one darkens at its foot for its name and facts.
                if (chosen) Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, dev.nitrate.showviews.look.OnArt.scrim(dev.nitrate.showviews.look.LocalThemeTokens.current, 0.85f))), RoundedCornerShape(bottomStart = corner, bottomEnd = corner))
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BasicText(source.titleOf(item), style = style.title.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicText(source.factsOf(item), style = style.label.copy(color = Color.White.copy(alpha = 0.8f)), maxLines = 1)
                }
            }
            SlotKind.MEDIUM, SlotKind.SMALL -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val medium = slot.kind == SlotKind.MEDIUM
                Picture(
                    item, source.server, style,
                    Modifier.fillMaxWidth().weight(1f).then(if (lit) Modifier.border(3.dp, style.accent, shape) else Modifier),
                    heightPx = ask.coerceIn(200, 900), corner = dev.nitrate.showviews.look.LocalThemeTokens.current.cornerMedium,
                )
                // A medium poster is always named; a small one while chosen (its room kept, so nothing moves).
                val words = if (medium) 1f else if (chosen) 1f else 0f
                Column(Modifier.graphicsLayer { alpha = words }) {
                    BasicText(source.titleOf(item), style = (if (medium) style.title else style.label).copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (medium) source.yearOf(item)?.let { BasicText(it, style = style.label.copy(color = Color.White.copy(alpha = 0.6f))) }
                }
            }
        }
    }
}
