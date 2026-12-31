package dev.raven.tv.ui.rows

import dev.raven.android.words.text
import dev.raven.tv.ui.partners.spoilerBlur
import dev.raven.tv.ui.components.LocalDisplayPrefs
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.raven.core.MediaServer
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.tv.ui.components.Backdrop
import dev.raven.tv.ui.effects.cardFx
import dev.raven.tv.ui.components.ItemMetaLine
import dev.raven.tv.ui.components.TitleOrLogo
import kotlinx.coroutines.delay
import dev.raven.core.model.MediaItem

private const val ROTATE_INTERVAL_MS = 8_000L

/** A row's [names] over its full-screen picture: [open] while one is being chosen, drawn by [line] where the caption's label was. */
class NamesOnArt(val names: dev.raven.showviews.RowNames, val open: Boolean, val line: @Composable (Modifier) -> Unit)

/**
 * Artwork with its cards hidden: one title at a time, its picture as the page's own background
 * (reported through [onArtwork], so the page's backdrop choice and theme layer over it as for any
 * focused title) with its caption; Left/Right step through the row without moving focus.
 * [expanded] false (rows stacked, this one not in use) shows it as a banner instead.
 */
@Composable
fun CardlessRow(
    row: MediaRow,
    display: RowDisplay,
    repository: MediaServer,
    actions: RowActions,
    index: Int,
    onIndexChange: (Int) -> Unit,
    onActiveChange: (Boolean) -> Unit,
    expanded: Boolean,
    /** The picture to show behind the page while this row is in use. */
    onArtwork: (String?) -> Unit,
    modifier: Modifier = Modifier,
    /** The watch groups' names and people, above the title; null: none ([dev.raven.tv.ui.partners.GroupNames]). */
    names: (@Composable (Modifier, androidx.compose.ui.unit.Dp) -> Unit)? = null,
    /** The same names over the row's full-screen picture. */
    onArt: NamesOnArt? = null,
) {
    val items = row.items
    if (items.isEmpty()) return
    val current = index.coerceIn(0, items.lastIndex)
    val item = items[current]
    val options = display.showcase
    var longPressHandled by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(false) }

    // Rotate through backdrops; restart whenever the item changes.
    val backdrops = remember(item.id) { repository.backdropUrls(item).ifEmpty { listOfNotNull(repository.backdropUrl(item)) } }
    var backdropIndex by remember(item.id) { mutableIntStateOf(0) }
    LaunchedEffect(item.id, active, options.rotateArtwork, backdrops.size) {
        if (!active || !options.rotateArtwork || backdrops.size < 2) return@LaunchedEffect
        while (true) {
            delay(ROTATE_INTERVAL_MS)
            backdropIndex = (backdropIndex + 1) % backdrops.size
        }
    }
    val artwork = backdrops.getOrNull(backdropIndex)

    // The titles either side of this one, so stepping shows their artwork and logo at once.
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(current, items) {
        val near = (listOf(current - 1) + (current + 1..current + 3)).mapNotNull { items.getOrNull(it) }
        ImagePrefetch.enqueue(context, near.flatMap { n ->
            listOf(repository.backdropUrls(n).firstOrNull() ?: repository.backdropUrl(n), wideImage(repository, n), repository.logoUrl(n))
        })
    }

    LaunchedEffect(active, item.id) { if (active) actions.onFocus(item) }
    val menuSide = dev.raven.tv.ui.home.LocalMenuSide.current
    val reachMenu = dev.raven.tv.ui.home.LocalMenuEdge.current

    Box(
        modifier
            .onFocusChanged { active = it.isFocused; onActiveChange(it.hasFocus) }
            .onPreviewKeyEvent { event ->
                // Not while the groups' names above the title have focus: they take their own keys.
                if (!active) return@onPreviewKeyEvent false
                val down = event.type == KeyEventType.KeyDown
                when (event.key) {
                    // Off either end: to the menu if it's that way, else round to the other end (unless
                    // wrapping is off, when focus leaves the row).
                    Key.DirectionRight -> when {
                        current < items.lastIndex -> { if (down) onIndexChange(current + 1); true }
                        options.infiniteScroll && items.size > 1 && !menuSide(Key.DirectionRight) -> { if (down) onIndexChange(0); true }
                        // Straight to the menu: a screen-wide picture has nothing "nearest" that way to search for.
                        menuSide(Key.DirectionRight) -> { if (down) reachMenu(Key.DirectionRight); true }
                        else -> false
                    }
                    Key.DirectionLeft -> when {
                        current > 0 -> { if (down) onIndexChange(current - 1); true }
                        options.infiniteScroll && items.size > 1 && !menuSide(Key.DirectionLeft) -> { if (down) onIndexChange(items.lastIndex); true }
                        menuSide(Key.DirectionLeft) -> { if (down) reachMenu(Key.DirectionLeft); true }
                        else -> false
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        // A fresh press starts clean: a long press's release goes to the dialog it opened.
                        if (down && event.nativeKeyEvent.repeatCount == 0) longPressHandled = false
                        if (down && event.nativeKeyEvent.repeatCount > 0 && !longPressHandled) {
                            longPressHandled = true
                            actions.onEditRow(row)
                        } else if (!down) {
                            if (!longPressHandled) actions.onOpen(item)
                            longPressHandled = false
                        }
                        true
                    }
                    Key.MediaPlay, Key.MediaPlayPause -> { if (!down) actions.onPlay(item); true }
                    else -> false
                }
            }
            .returnFocus(item.cardId)
            .focusable(),
    ) {
        if (expanded) {
            androidx.compose.runtime.SideEffect { onArtwork(artwork) }
            Expanded(row, item, current, repository, display.captionSize ?: dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvCaptionSize, options, onArt)
        } else {
            Collapsed(row, item, artwork, display, names)
        }
    }
}

@Composable
private fun Collapsed(row: MediaRow, item: MediaItem, artwork: String?, display: RowDisplay, names: (@Composable (Modifier, androidx.compose.ui.unit.Dp) -> Unit)?) {
    Column {
        Text(row.title.text(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = RowPadding, bottom = if (names == null) 12.dp else 4.dp))
        names?.invoke(Modifier, RowPadding)
        Box(
            Modifier
                .padding(horizontal = RowPadding)
                .fillMaxWidth()
                .height(display.size.tvBannerDp().dp)
                .cardFx(item.cardId)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            val shade = dev.raven.tv.ui.theme.scrim(0.8f)
            if (artwork != null) {
                AsyncImage(
                    artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize().spoilerBlur(item).drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(0.4f to Color.Transparent, 1f to shade))
                    },
                )
            }
            dev.raven.tv.ui.components.InProgressLabel(item, Modifier.align(Alignment.TopStart).padding(12.dp))
            Text(
                item.displayTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(20.dp),
            )
        }
    }
}

@Composable
private fun Expanded(row: MediaRow, item: MediaItem, index: Int, repository: MediaServer, captionSize: dev.raven.core.pages.CaptionSize, options: dev.raven.core.rows.ShowcaseOptions, onArt: NamesOnArt?) {
    Box(Modifier.fillMaxSize()) {
        // The picture is the page's background here: sparks go over the whole of it, the click on the title.
        Box(Modifier.fillMaxSize().cardFx(item.cardId, click = false))

        // Captioned as the screensaver is: the row and place as a small label, the title, a quiet line
        // or two, in the corner the user chose (alternating side from one title to the next).
        val corner = dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvCaptionCorner
        // On its side while a name is chosen, and never shorter meanwhile, so the names stay put as the titles change.
        val namesOpen = onArt?.open == true
        val sideOf = remember(row.key, namesOpen) { index.takeIf { namesOpen } } ?: index
        val (capTop, end) = corner.resolve(sideOf)
        var captionTall by remember(row.key, namesOpen) { mutableIntStateOf(0) }
        val tall = with(androidx.compose.ui.platform.LocalDensity.current) { captionTall.toDp() }
        val at = when { corner.centred -> Alignment.BottomCenter; capTop && end -> Alignment.TopEnd; capTop -> Alignment.TopStart; end -> Alignment.BottomEnd; else -> Alignment.BottomStart }
        // Shaded only behind the caption: the rest of the picture is left as it is.
        Column(
            Modifier.align(at)
                .padding(start = RowPadding, end = RowPadding, top = if (capTop) 72.dp + (if (namesOpen) dev.raven.tv.ui.partners.GroupNamesLine else 0.dp) else 0.dp, bottom = if (capTop) 0.dp else 56.dp)
                .then(if (namesOpen && !capTop) Modifier.heightIn(min = tall).onSizeChanged { captionTall = maxOf(captionTall, it.height) } else Modifier),
        ) {
            dev.raven.tv.ui.components.ArtCaption(
                item, label = if (namesOpen) null else dev.raven.tv.ui.components.rowCaptionLabel(dev.raven.tv.ui.partners.shownNameOf(row, onArt?.names), index + 1, row.items.size), end = end,
                logoUrl = dev.raven.tv.ui.components.captionLogo(repository, item, size = captionSize).takeIf { options.showLogo }, size = captionSize,
                showDetails = options.showDetails, showRatings = options.showRatings, showOverview = options.showOverview,
                inTogetherRow = row.key in dev.raven.core.partners.TogetherRow.ROW_KEYS, centred = corner.centred, labelStarted = true, alone = true,
                more = onArt != null, note = dev.raven.tv.ui.partners.waitingElsewhere(onArt?.names).takeIf { !namesOpen },
                modifier = Modifier.cardFx(item.cardId, spark = false),
            )
        }
        onArt?.line?.invoke(Modifier.align(at).padding(start = RowPadding, end = RowPadding, top = if (capTop) 72.dp else 0.dp, bottom = if (capTop) 0.dp else 56.dp + tall + 8.dp))
    }
}
