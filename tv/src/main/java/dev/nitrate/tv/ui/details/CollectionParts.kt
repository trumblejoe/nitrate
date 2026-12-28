package dev.nitrate.tv.ui.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButtonDefaults
import androidx.tv.material3.Text
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.collections.CollectionChoice
import dev.nitrate.core.collections.CollectionFacts
import dev.nitrate.core.collections.CollectionPick
import dev.nitrate.core.details.CollectionPageView
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.MediaCard
import dev.nitrate.tv.ui.lists.AnchoredPanel
import dev.nitrate.tv.ui.lists.OptionLine
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.delay

/**
 * A quiet choice ("Order  Release"): the words alone until focused. OK opens [options] under it, or with
 * [onSwitch] changes it at once.
 */
@Composable
internal fun <T> QuietChoice(label: String, value: String, options: List<Triple<T, String, Boolean>>, onSwitch: (() -> Unit)? = null, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var closed by remember { mutableIntStateOf(0) }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var focused by remember { mutableStateOf(false) }
    val own = remember { FocusRequester() }
    val close: () -> Unit = { open = false; closed += 1 }
    val quiet = MaterialTheme.colorScheme.onBackground
    OutlinedButton(
        onClick = { if (onSwitch != null) onSwitch() else open = true },
        modifier = modifier.focusRequester(own).onFocusChanged { focused = it.isFocused }.onGloballyPositioned { anchor = it.boundsInWindow() }.height(32.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
        colors = OutlinedButtonDefaults.colors(containerColor = Color.Transparent, contentColor = quiet, focusedContainerColor = ButtonGlass, focusedContentColor = Color.White),
        border = OutlinedButtonDefaults.border(border = Border.None, focusedBorder = Border(BorderStroke(2.dp, Color.White))),
    ) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = (if (focused) Color.White else quiet).copy(alpha = 0.7f))) { append(label) }
                append("  ")
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(value) }
            },
            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
    if (open) AnchoredPanel(anchor, close, width = 340) {
        val first = remember { FocusRequester() }
        val at = remember { options.indexOfFirst { it.third }.coerceAtLeast(0) }
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
            options.forEachIndexed { i, (id, name, chosen) -> OptionLine(name, chosen, if (i == at) Modifier.focusRequester(first) else Modifier) { onPick(id); close() } }
        }
        TakeFocus(first)
    }
    // Focus back on it, asked until it has it: its window takes focus a moment after the panel's closes.
    LaunchedEffect(closed) {
        if (closed == 0) return@LaunchedEffect
        repeat(30) { delay(40); if (focused) return@LaunchedEffect; runCatching { own.requestFocus() } }
    }
}

/** What there is to choose on a collection's page, on one line; nothing when there's nothing. */
@Composable
internal fun CollectionChoiceLine(choices: List<CollectionChoice>, modifier: Modifier, onPick: (CollectionPick) -> Unit) {
    if (choices.isEmpty()) return
    Row(modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { c ->
            QuietChoice(c.label.text(), c.chosen.words.text(), c.options.map { Triple(it.pick, it.words.text(), it.chosen) }, onSwitch = c.switch?.let { other -> { onPick(other.pick) } }, onPick = onPick)
        }
    }
}

/**
 * A collection's titles as one row of posters, opening at what's next: each with its year and what it is,
 * watched ones checked, a missing one dimmed with a dashed edge.
 */
@Composable
internal fun CollectionRow(
    view: CollectionPageView,
    repository: MediaServer,
    edge: Dp,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    onMenu: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    /** The choices above ([CollectionChoiceLine]), where ▲ goes from any card; null: whatever is above. */
    above: FocusRequester? = null,
    onFocused: (MediaItem) -> Unit = {},
) {
    val titles = dev.nitrate.tv.ui.partners.spoilerSafe(view.titles)
    val nextId = view.status.next?.id?.takeIf { view.canContinue }
    val nextAt = titles.indexOfFirst { it.id == nextId }.coerceAtLeast(0)
    val list = rememberLazyListState()
    var at by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var hasFocus by remember { mutableStateOf(false) }
    val target = titles.firstOrNull { it.id == at }?.id ?: titles.getOrNull(nextAt)?.id
    val into = remember { FocusRequester() }
    var missing by remember { mutableStateOf<MediaItem?>(null) }
    // Opens at what's next, a few before it in sight; left alone once the user has been in the row.
    LaunchedEffect(nextAt, titles.size) { if (at == null) list.scrollToItem((nextAt - 2).coerceAtLeast(0)) }
    // A choice can take away the card focus was on.
    LaunchedEffect(titles.map { it.id }) {
        if (!hasFocus) return@LaunchedEffect
        repeat(8) { delay(32); if (hasFocus || runCatching { into.requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
    }
    LazyRow(
        modifier.fillMaxWidth().onFocusChanged { hasFocus = it.hasFocus }.focusProperties { onEnter = { runCatching { into.requestFocus() } } }.focusGroup(),
        state = list, contentPadding = PaddingValues(horizontal = edge, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(titles, key = { _, t -> t.id }) { _, item ->
            Column(Modifier.width(98.dp).then(if (item.isMissing) Modifier.alpha(0.6f) else Modifier)) {
                Box {
                    MediaCard(
                        item, repository.imageUrl(item, ImageKind.PRIMARY, 360).takeIf { !item.isMissing }, width = null, aspectRatio = 2f / 3f,
                        onClick = { if (item.isMissing) missing = item else onOpen(item) },
                        onPlay = if (item.isMissing) null else ({ onPlay(item) }), onLongClick = if (item.isMissing) null else ({ onMenu(item) }),
                        onFocus = { at = item.id; onFocused(item) },
                        modifier = Modifier.then(if (item.id == target) Modifier.focusRequester(into) else Modifier).then(if (above != null) Modifier.focusProperties { up = above } else Modifier).then(if (item.isMissing) Modifier.dashedEdge() else Modifier),
                    )
                    if (item.id == nextId) Text(
                        stringResource(R.string.collection_page_next_badge), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color.Black,
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color.White).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                Text(item.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                Text(CollectionFacts.under(item).text(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (item.isMissing) 2 else 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    missing?.let { item ->
        val close = remember { FocusRequester() }
        TvDialog({ missing = null }, width = 460) {
            Text(item.name, style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.collection_page_missing_body), style = MaterialTheme.typography.bodyLarge)
            Button(onClick = { missing = null }, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.collection_page_close)) }
            TakeFocus(close)
        }
    }
}

private fun Modifier.dashedEdge() = drawWithContent {
    drawContent()
    drawRoundRect(Color.White.copy(alpha = 0.7f), cornerRadius = CornerRadius(8.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
}

/** How far through a collection: a thin line filled as far as [share]. */
@Composable
internal fun ShareLine(share: Float, modifier: Modifier) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(MaterialTheme.colorScheme.primary))
    }
}
