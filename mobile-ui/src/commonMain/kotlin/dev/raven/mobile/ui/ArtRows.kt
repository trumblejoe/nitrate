package dev.raven.mobile.ui

import dev.raven.android.words.text
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.raven.android.art.RowArtDrawing
import dev.raven.android.art.drawBolt
import dev.raven.android.art.drawCressidaInk
import dev.raven.android.art.drawSprockets
import dev.raven.android.art.drawWornFrame
import dev.raven.core.model.ImageKind
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.pages.facts
import dev.raven.core.rows.RowArt
import dev.raven.core.rows.MediaRow
import androidx.compose.foundation.layout.widthIn
import kotlinx.coroutines.launch
import kotlin.math.abs
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.art_rows_details
import dev.raven.mobile.ui.res.art_rows_play
import dev.raven.mobile.ui.res.art_rows_resume
import dev.raven.mobile.ui.res.art_rows_watch
import org.jetbrains.compose.resources.stringResource

/** The widest picture for an item: backdrop, then thumb, then its poster. */
private fun AppActions.artwork(item: MediaItem) = server.wideArtwork(item)

@Composable
private fun playLabel(item: MediaItem) = if (item.kind == ItemKind.SERIES) stringResource(Res.string.art_rows_watch) else if (item.user.positionMs > 0) stringResource(Res.string.art_rows_resume) else stringResource(Res.string.art_rows_play)

/** Turns content on its side, reading upwards, and takes up the turned size. */
private fun Modifier.sideways() = layout { measurable, _ ->
    val p = measurable.measure(Constraints())
    layout(p.height, p.width) { p.place((p.height - p.width) / 2, (p.width - p.height) / 2) }
}.rotate(-90f)

/** A title over busy art (a lightning bolt, ink): a soft dark shadow keeps its letters clear. */
private val TitleOverArt = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.85f), blurRadius = 14f))

// ---- Film strip ----

/**
 * The row as a tilted strip of film running off both edges. Frames scroll with the strip and
 * snap; the one in the middle (the "gate") is lit and named underneath with Play.
 */
@Composable
fun FilmStripRow(row: MediaRow, actions: AppActions) {
    val state = rememberLazyListState()
    PrefetchAlongRow(state, row.items) { listOf(actions.artwork(it)) }
    val scope = rememberCoroutineScope()
    val gate by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val centre = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - centre) }?.index ?: 0
        }
    }
    val prefs = LocalDisplayPrefs.current
    val accent = accentColor()
    Column {
        BoxWithConstraints(Modifier.fillMaxWidth().height(236.dp)) {
            val frameWidth = 224.dp
            // Wide enough that the tilted strip still runs off both edges.
            val stripWidth = maxWidth + 160.dp
            Box(Modifier.align(Alignment.Center).requiredWidth(stripWidth).height(196.dp).rotate(-4f).background(RowArtDrawing.FilmBase)) {
                LazyRow(
                    state = state,
                    contentPadding = PaddingValues(horizontal = (stripWidth - frameWidth) / 2),
                    flingBehavior = rememberSnapFlingBehavior(state),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(row.items, key = { i, it -> "$i:${it.id}" }) { i, item ->
                        val inGate = i == gate
                        Box(
                            Modifier.width(frameWidth).fillMaxHeight()
                                .cardPress(actions, item) { if (inGate) actions.open(item, "${row.key}-${item.id}") else scope.launch { state.animateScrollToItem(i) } },
                        ) {
                            Canvas(Modifier.fillMaxSize()) { drawSprockets(14.dp.toPx(), 10.dp.toPx(), 24.dp.toPx(), 8.dp.toPx()) }
                            Column(Modifier.padding(top = 30.dp)) {
                                Box(Modifier.padding(horizontal = 7.dp).fillMaxWidth().height(118.dp).clip(RoundedCornerShape(3.dp)).alpha(if (inGate) 1f else 0.55f)) {
                                    AsyncImage(actions.artwork(item), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().sharedArtwork("${row.key}-${item.id}").spoilerBlur(item))
                                    Canvas(Modifier.fillMaxSize()) { drawWornFrame() }
                                    InProgressLabel(item, Modifier.align(Alignment.TopStart).padding(6.dp))
                                }
                                Text(
                                    "${24 + i * 2}  ▸  ${item.displayTitle.uppercase()}",
                                    color = accent.copy(alpha = if (inGate) 0.95f else 0.5f), fontFamily = FontFamily.Monospace, fontSize = 9.sp, letterSpacing = 2.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 9.dp, top = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        // What's in the gate.
        row.items.getOrNull(gate)?.let { item ->
            Column(Modifier.padding(horizontal = ScreenPadding).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.displayTitle, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = listOfNotNull(item.episodeLabel) + factsOf(item).take(4)
                if (line.isNotEmpty()) Text(line.joinToString("  ·  "), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                LocalCardLine.current(item)?.let { Text(it.text(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = cardLineRoom(item, 1), overflow = TextOverflow.Ellipsis) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                    if (item.playsNow) PillButton(playLabel(item), Icons.Default.PlayArrow, primary = true, onClick = { actions.playOrOpen(item) })
                    PillButton(stringResource(Res.string.art_rows_details), Icons.Default.Info, primary = false, onClick = { actions.open(item, "${row.key}-${item.id}", details = true) })
                }
            }
        }
    }
}

// ---- Lightning split ----

/** Two titles to a card, split by a glowing bolt: tap the side you want. */
@Composable
fun LightningRow(row: MediaRow, actions: AppActions) {
    val state = rememberLazyListState()
    PrefetchAlongRow(state, row.items) { listOf(actions.artwork(it)) }
    val pairs = remember(row.items) { row.items.chunked(2) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth = (maxWidth - ScreenPadding * 2).coerceAtMost(520.dp)
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp), flingBehavior = rememberSnapFlingBehavior(state)) {
            items(pairs, key = { p -> p.joinToString { it.cardId } }) { pair ->
                if (pair.size == 2) DoubleBill(pair[0], pair[1], actions, Modifier.width(cardWidth))
                else SingleBill(pair[0], actions, Modifier.width(cardWidth))
            }
        }
    }
}

@Composable
private fun DoubleBill(left: MediaItem, right: MediaItem, actions: AppActions, modifier: Modifier) {
    val accent = accentColor()
    Box(
        modifier.aspectRatio(0.92f).clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.06f))
            .pointerInput(left.id, right.id) {
                detectTapGestures { pos ->
                    val onRight = pos.x / size.width > RowArt.boltX(pos.y / size.height)
                    if (onRight) actions.open(right) else actions.open(left)
                }
            },
    ) {
        AsyncImage(actions.artwork(left), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(left).clip(GenericShape { s, _ -> addPath(RowArtDrawing.boltSide(s.width, s.height, false)) }))
        AsyncImage(actions.artwork(right), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(right).clip(GenericShape { s, _ -> addPath(RowArtDrawing.boltSide(s.width, s.height, true)) }))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(scrim(0.60f), Color.Transparent, scrim(0.67f)))))
        Canvas(Modifier.fillMaxSize()) { drawBolt(accent) }
        Column(Modifier.align(Alignment.TopStart).padding(20.dp).fillMaxWidth(0.48f)) {
            Text(left.displayTitle.uppercase(), color = Color.White, fontSize = 24.sp, lineHeight = 26.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TitleOverArt)
            Text(listOfNotNull(left.episodeLabel ?: left.productionYear?.toString()).joinToString(), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
            InProgressLabel(left, Modifier.padding(top = 6.dp))
            LocalCardLine.current(left)?.let { Text(it.text(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = cardLineRoom(left, 2)) }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(20.dp).fillMaxWidth(0.48f), horizontalAlignment = Alignment.End) {
            InProgressLabel(right, Modifier.padding(bottom = 6.dp))
            Text(right.displayTitle.uppercase(), color = Color.White, fontSize = 24.sp, lineHeight = 26.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TitleOverArt)
            Text(listOfNotNull(right.episodeLabel ?: right.productionYear?.toString()).joinToString(), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
            LocalCardLine.current(right)?.let { Text(it.text(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = cardLineRoom(right, 2)) }
        }
    }
}

/** The odd one out at the end of a lightning row: a whole card to itself. */
@Composable
private fun SingleBill(item: MediaItem, actions: AppActions, modifier: Modifier) {
    Box(modifier.aspectRatio(0.92f).clip(RoundedCornerShape(24.dp)).cardPress(actions, item) { actions.open(item) }) {
        AsyncImage(actions.artwork(item), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to scrim(0.80f))))
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
            InProgressLabel(item, Modifier.padding(bottom = 6.dp))
            Text(item.displayTitle.uppercase(), color = Color.White, fontSize = 24.sp, lineHeight = 26.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
            LocalCardLine.current(item)?.let { Text(it.text(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = cardLineRoom(item, 2)) }
            if (item.playsNow) PillButton(playLabel(item), Icons.Default.PlayArrow, primary = true, onClick = { actions.playOrOpen(item) }, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

// ---- Cressida ----

/** Tall marked cards: half colour, half monochrome under ink, the title up the edge. */
@Composable
fun CressidaRow(row: MediaRow, actions: AppActions, display: dev.raven.core.rows.RowDisplay = dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.CRESSIDA)) {
    val state = rememberLazyListState()
    PrefetchAlongRow(state, row.items) { listOf(actions.artwork(it)) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth = (maxWidth - ScreenPadding * 2).coerceAtMost(520.dp)
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp), flingBehavior = rememberSnapFlingBehavior(state)) {
            itemsIndexed(row.items, key = { i, it -> "$i:${it.id}" }) { _, item -> CressidaCard(item, actions, "${row.key}-${item.id}", display, Modifier.width(cardWidth)) }
        }
    }
}

@Composable
fun CressidaCard(item: MediaItem, actions: AppActions, sharedKey: String, display: dev.raven.core.rows.RowDisplay, modifier: Modifier) {
    val prefs = LocalDisplayPrefs.current
    val accent = accentColor()
    val art = actions.artwork(item)
    val inkColor = dev.raven.mobile.platform.rememberInkColor(art, display, accent)
    BoxWithConstraints(modifier.height(440.dp).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = 0.06f)).cardPress(actions, item) { actions.open(item, sharedKey) }) {
        // Narrow cards (small phones, galleries) get a round play button instead of a pill.
        val compact = maxWidth < 300.dp
        AsyncImage(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().sharedArtwork(sharedKey).spoilerBlur(item))
        AsyncImage(
            art, null, contentScale = ContentScale.Crop,
            colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }),
            modifier = Modifier.fillMaxSize().spoilerBlur(item).clip(GenericShape { s, _ -> addPath(RowArtDrawing.cressidaMarked(s.width, s.height)) }),
        )
        Box(Modifier.fillMaxHeight().fillMaxWidth(RowArt.CRESSIDA_SPLIT).background(Brush.horizontalGradient(listOf(scrim(0.80f), scrim(0.13f)))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to scrim(0.67f))))
        Canvas(Modifier.fillMaxSize()) { drawCressidaInk(inkColor, display.ink) }
        // Up the edge, made smaller to fit the card's height (never cut at the top: "SILVER SCREE");
        // a very long title still too long at the smallest size ends in "…".
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val title = item.displayTitle.uppercase()
            val room = maxHeight - 36.dp
            val measurer = androidx.compose.ui.text.rememberTextMeasurer()
            val density = androidx.compose.ui.platform.LocalDensity.current
            val full = remember(title) { measurer.measure(title, androidx.compose.ui.text.TextStyle(fontSize = 38.sp, fontWeight = FontWeight.Black, letterSpacing = 5.sp), maxLines = 1, softWrap = false).size.width }
            val fit = with(density) { room.toPx() } / full.coerceAtLeast(1)
            val scale = fit.coerceIn(0.55f, 1f)
            Text(
                title,
                color = Color.White, fontSize = 38.sp * scale, fontWeight = FontWeight.Black, letterSpacing = 5.sp * scale,
                maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 18.dp).sideways().widthIn(max = room),
            )
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(18.dp).fillMaxWidth(0.5f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InProgressLabel(item)
            item.episodeLabel?.let { Text(it, color = Color.White, style = MaterialTheme.typography.labelLarge) }
            LocalCardLine.current(item)?.let { Text(it.text(), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.End) }
            val facts = factsOf(item).take(3)
            if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            if (compact) {
                if (item.playsNow) Box(Modifier.size(52.dp).clip(androidx.compose.foundation.shape.CircleShape).background(accent).pressable({ actions.playOrOpen(item) }), Alignment.Center) {
                    androidx.compose.material3.Icon(Icons.Default.PlayArrow, playLabel(item), tint = contentOn(accent))
                }
            } else {
                if (item.playsNow) PillButton(playLabel(item), Icons.Default.PlayArrow, primary = true, onClick = { actions.playOrOpen(item) })
            }
        }
    }
}
