package dev.raven.tv.ui.rows

import dev.raven.android.words.text
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import dev.raven.tv.ui.components.LocalDisplayPrefs
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.raven.tv.ui.components.RowMarker
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.foundation.background
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import dev.raven.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.raven.core.MediaServer
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowStyle
import dev.raven.tv.ui.components.Backdrop
import dev.raven.tv.ui.components.ItemMetaLine
import dev.raven.core.model.MediaItem
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import dev.raven.tv.R

/** What rows can ask their page to do. */
class RowActions(
    val onFocus: (MediaItem) -> Unit,
    val onOpen: (MediaItem) -> Unit,
    val onPlay: (MediaItem) -> Unit,
    val onEditRow: (MediaRow) -> Unit,
)

/**
 * A vertical page of rows, shared by Home and library pages. Draws the focused item's
 * backdrop and summary above the rows, except while a showcase row has taken over the screen.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun RowsPage(
    rows: List<MediaRow>,
    overrides: Map<String, RowDisplay>,
    repository: MediaServer,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    onSaveDisplay: (MediaRow, RowDisplay) -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    footer: LazyListScope.() -> Unit = {},
    /** Opens the page editor (order, hide, rename, own rows); without it, only row looks can change. */
    onEditPage: (() -> Unit)? = null,
    /**
     * Focus coming into the page goes to the card left, else the first row (opening the page or coming
     * back to it). Home and library pages have it on.
     */
    startOnRows: Boolean = false,
) {
    // Every row style shows titles spoiler-safe (named "Episode 5", blurred, no description). With Watch groups
    // switched off on this device the Watching together row isn't shown (its cards would open nothing that works).
    val togetherOn = dev.raven.tv.ui.partners.LocalTogetherCards.current != null
    val context = LocalContext.current
    // Several watch groups, or watchlists: their names stand above the row, which has one name's cards at a time.
    val rowNames = dev.raven.tv.ui.partners.rowNames(rows)
    fun named(key: String?) = key in rowNames
    val nameFocus = remember { mutableMapOf<String, androidx.compose.ui.focus.FocusRequester>() }
    fun namesOf(key: String) = nameFocus.getOrPut(key) { androidx.compose.ui.focus.FocusRequester() }
    // The names focus is on: their row's.
    var onNamesOf by remember { mutableStateOf<String?>(null) }
    @Suppress("NAME_SHADOWING") val rows = dev.raven.tv.ui.partners.spoilerSafeRows(if (togetherOn) rows else rows.filter { it.key !in dev.raven.core.partners.TogetherRow.ROW_KEYS })
        // Steady starts its rows as wide cards; a look picked for a row is kept.
        .let { shown -> LocalDisplayPrefs.current.let { p -> remember(shown, p.tvArrangement) { dev.raven.core.pages.Steady.rows(p, shown) } } }
    var focused by remember { mutableStateOf<MediaItem?>(null) }
    var activeShowcase by remember { mutableStateOf<String?>(null) }
    // The row holding focus: a Full Showcase above it draws as its banner, not a screen-tall picture
    // cut off by the scroll (that left a strip of it over the rows below).
    var focusedRowIndex by remember { mutableStateOf(-1) }
    // The card last focused (its row and item), to come back to from the menu.
    // Saved with the page (it outlives a visit to a details page and back, which recomposes the page):
    // coming back puts focus on that card again rather than the page's start.
    var lastCard by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = LastCardSaver) { mutableStateOf<Pair<Int, String>?>(null) }
    // The card last focused in each row: moving Up/Down back into a row lands on it again, whatever
    // happened in other rows meanwhile (nearest-on-screen depended on the other row's card sizes).
    val rowLast = androidx.compose.runtime.saveable.rememberSaveable(saver = RowLastSaver) { mutableStateMapOf<String, String>() }
    // Each row's own requester (it enters the row at its remembered card): the page is entered at a row.
    val rowEntry = remember { mutableMapOf<String, androidx.compose.ui.focus.FocusRequester>() }
    val returnRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusReturn = LocalFocusReturn.current
    DisposableEffect(focusReturn) {
        focusReturn?.restore = { lastCard != null && runCatching { returnRequester.requestFocus() }.getOrDefault(false) }
        onDispose { focusReturn?.restore = null }
    }
    // One row at a time, along the bottom (the picture gets the rest), unless the user stacks them.
    val oneAtATime = !LocalDisplayPrefs.current.tvArrangement.stacked
    // In the Steady frame (core `pages/Steady`): the side the words are on; null for every other layout.
    val steadyEnd = dev.raven.core.pages.Steady.wordsEnd(LocalDisplayPrefs.current)
    // The rows run across the screen (along the top or bottom), not down a side.
    val rowsAcross = LocalDisplayPrefs.current.tvRowPlace.horizontal
    // The room above the first row (one at a time), so any row can sit at the bottom; px.
    var roomAbove by remember { mutableStateOf(0) }
    // Something on the page (not the menu or a dialog) has focus.
    var pageFocused by remember { mutableStateOf(false) }
    // Where each cards-hidden row is (by row key): kept across opening a title and coming Back.
    val showcaseIndex = androidx.compose.runtime.saveable.rememberSaveable(
        saver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateMap<String, Int>, Any>(
            save = { m -> m.flatMap { (k, v) -> listOf(k, v) } },
            restore = { l -> mutableStateMapOf<String, Int>().apply { l.chunked(2).forEach { (k, v) -> put(k as String, v as Int) } } },
        ),
    ) { mutableStateMapOf<String, Int>() }
    // The picture each cards-hidden row is showing (its title's, or the one its rotation reached).
    val cardlessArt = remember { mutableStateMapOf<String, String?>() }
    var editing by remember { mutableStateOf<MediaRow?>(null) }
    val listState = rememberLazyListState()
    val pageScope = androidx.compose.runtime.rememberCoroutineScope()
    // Style names for the note Fast-forward and Rewind show, written outside composition.
    val say = dev.raven.android.words.rememberSay(*(dev.raven.core.rows.RowStyle.entries.map { it.label.key } + "rowstyle_cards_hidden").toTypedArray())
    // Into the row at [index] by hand (from a column down the side, where the focus search between
    // rows found nothing): placed first, since it may not be composed, then asked until it has focus.
    // False when there's no such row (Up from the first goes on off the page, to the menu, as usual).
    fun toRow(index: Int): Boolean {
        val target = rows.getOrNull(index) ?: return false
        pageScope.launch {
            if (oneAtATime) listState.scrollToItem(index, roomAbove) else listState.scrollToItem(index)
            repeat(30) {
                kotlinx.coroutines.delay(32)
                if (focusedRowIndex == index) return@launch
                runCatching { rowEntry[target.key]?.requestFocus() }
            }
        }
        return true
    }
    // One at a time, rows along the top or bottom: Up and Down go to the row above or below themselves,
    // as full art does. The row arriving shows in the same frame as the page jumps to it, and focus
    // follows into it (its card left, else its first). Searching for the next row's cards, as stacked
    // rows do, found nothing in a row the page hadn't scrolled past, and went on to the row after it.
    var landedRow by remember { mutableStateOf(-1) }
    fun stepRow(by: Int): Boolean {
        val from = if (focusedRowIndex in rows.indices) focusedRowIndex else return false
        var to = from + by
        while (to in rows.indices && rows[to].items.isEmpty()) to += by
        val target = rows.getOrNull(to) ?: return false
        focusedRowIndex = to
        listState.requestScrollToItem(to, roomAbove)
        pageScope.launch {
            repeat(30) {
                if (landedRow == to) return@launch
                runCatching { rowEntry[target.key]?.requestFocus() }
                kotlinx.coroutines.delay(16)
            }
        }
        return true
    }
    // The card with focus gone as the rows changed (an episode finished drops out of Continue
    // Watching, Next Up moves on, a row empties): focus goes to what's now in its place, never
    // nowhere (FocusKeep). Only when the page had focus just then, so the menu keeps what it took.
    var shownRows by remember { mutableStateOf(rows) }
    var focusLeftAt by remember { mutableStateOf(0L) }
    LaunchedEffect(pageFocused) { if (!pageFocused) focusLeftAt = System.currentTimeMillis() }
    LaunchedEffect(rows) {
        val before = shownRows
        shownRows = rows
        // Along the groups' names: focus stays there, and the page (its picture and words) goes to the group's first card.
        if (onNamesOf != null) {
            val at = rows.indexOfFirst { it.key == onNamesOf }
            val first = rows.getOrNull(at)?.items?.firstOrNull() ?: return@LaunchedEffect
            if (rows[at].items.none { it.cardId == focused?.cardId }) {
                focused = first
                lastCard = at to first.cardId
                rowLast[rows[at].key] = first.cardId
                showcaseIndex[rows[at].key] = 0
            }
            return@LaunchedEffect
        }
        val card = lastCard ?: return@LaunchedEffect
        val (index, id) = FocusKeep.replacement(before, rows, card.first, card.second) ?: return@LaunchedEffect
        // Give the lost focus a moment to land (or not) before deciding it was the page's.
        kotlinx.coroutines.delay(50)
        if (!pageFocused && System.currentTimeMillis() - focusLeftAt > 1_000) return@LaunchedEffect
        if (pageFocused && focused?.cardId != card.second) return@LaunchedEffect
        lastCard = index to id
        val key = rows.getOrNull(index)?.key ?: return@LaunchedEffect
        rowLast[key] = id
        // The row may need scrolling into view (and composing) first; then its card is asked until it has focus.
        if (oneAtATime) listState.scrollToItem(index, roomAbove) else listState.scrollToItem(index)
        repeat(30) {
            kotlinx.coroutines.delay(32)
            if (pageFocused && focused?.cardId == id) return@LaunchedEffect
            if (!runCatching { returnRequester.requestFocus() }.getOrDefault(false)) runCatching { rowEntry[key]?.requestFocus() }
        }
    }
    // Back on the page (from a details page): focus to the card left, once its row is composed.
    val cameBackTo = remember { lastCard }
    // Not while the page's section switcher has focus or is taking it (a section stepped to with ◀▶).
    val sectionHost = dev.raven.tv.ui.home.LocalSectionHost.current
    LaunchedEffect(cameBackTo, rows.isNotEmpty()) {
        if (cameBackTo == null || rows.isEmpty()) return@LaunchedEffect
        repeat(40) {
            kotlinx.coroutines.delay(50)
            if (sectionHost?.armed == true) return@LaunchedEffect
            // Its card isn't there any more (its group's, and the row has moved on to another): into its row instead.
            val row = rows.getOrNull(cameBackTo.first)
            if (named(row?.key) && row!!.items.none { it.cardId == cameBackTo.second }) {
                runCatching { rowEntry[row.key]?.requestFocus() }
                if (pageFocused) return@LaunchedEffect
                return@repeat
            }
            runCatching { returnRequester.requestFocus() }
            kotlinx.coroutines.delay(30)
            if (focused?.cardId == cameBackTo.second) return@LaunchedEffect
        }
    }
    PrefetchRows(listState, rows, overrides, repository)
    // One at a time: the picture behind the rows above and below (their card left, else their first title,
    // or a cards-hidden row's own) decoded into memory ahead, as full art does, so the background changes
    // as the row does instead of after its picture has loaded.
    if (oneAtATime) LaunchedEffect(focusedRowIndex, rows) {
        val at = if (focusedRowIndex in rows.indices) focusedRowIndex else 0
        val loader = coil3.SingletonImageLoader.get(context)
        listOfNotNull(rows.getOrNull(at + 1), rows.getOrNull(at - 1)).forEach { r ->
            val url = if ((overrides[r.key] ?: r.defaultDisplay).normalized().cardsHidden) {
                cardlessArt[r.key] ?: r.items.getOrNull((showcaseIndex[r.key] ?: 0).coerceIn(0, (r.items.size - 1).coerceAtLeast(0)))
                    ?.let { repository.backdropUrls(it).firstOrNull() ?: repository.backdropUrl(it) }
            } else (rowLast[r.key]?.let { id -> r.items.firstOrNull { it.cardId == id } } ?: r.items.firstOrNull())?.let { repository.backdropUrl(it) }
            url?.let { loader.enqueue(coil3.request.ImageRequest.Builder(context).data(it).build()) }
        }
    }

    // Holding OK on a row opens the Customize panel (pages/CustomizePanel) when the page's rows are
    // known; else the row's own dialog.
    val customize = dev.raven.tv.ui.pages.LocalCustomizeHost.current
    val pageRows = dev.raven.tv.ui.pages.LocalPageRows.current
    // The panel closing: focus back to the row's card left. Android hands it back to the card that had
    // it, but a new style (or the row moved) swapped that card for another, and focus fell to the menu.
    val panelOpen = customize?.request != null
    var panelWasOpen by remember { mutableStateOf(false) }
    // Opened under the panel (another layout tried or chosen there): the row being changed comes into view.
    LaunchedEffect(Unit) {
        val at = customize?.request?.row?.key?.let { key -> rows.indexOfFirst { it.key == key } } ?: -1
        if (at > 0 && lastCard == null) { if (oneAtATime) listState.scrollToItem(at, roomAbove) else listState.scrollToItem(at) }
    }
    LaunchedEffect(panelOpen) {
        if (panelOpen) { panelWasOpen = true; return@LaunchedEffect }
        if (!panelWasOpen) return@LaunchedEffect
        panelWasOpen = false
        val key = lastCard?.first?.let { rows.getOrNull(it)?.key } ?: customize?.lastRow?.key
        repeat(30) { tries ->
            kotlinx.coroutines.delay(60)
            if (tries > 0 && pageFocused) return@LaunchedEffect
            val requester = key?.let { rowEntry[it] } ?: rows.firstOrNull { it.items.isNotEmpty() }?.let { rowEntry[it.key] }
            runCatching { requester?.requestFocus() }
        }
    }
    // What's watched together sits in Continue Watching: an invite's card answers OK itself, and
    // holding OK on a shared title's card offers its choices (with Customize this row among them).
    // Other cards in the row behave as anywhere else.
    val together = dev.raven.tv.ui.partners.LocalTogetherCards.current
    val currentRows by androidx.compose.runtime.rememberUpdatedState(rows)
    fun inTogetherRow() = lastCard?.first?.let { currentRows.getOrNull(it)?.key } in dev.raven.core.partners.TogetherRow.ROW_KEYS
    // A held card of the user's own watching: add it to a watchlist, move it, take it off, or Customize (its page's More has the first three too).
    val ownNames = dev.raven.showviews.LocalWatchlistNames.current
    fun customizeRow(row: MediaRow) { customize?.takeIf { pageRows != null }?.openRow(row, pageRows!!) ?: run { editing = row } }
    val actions = remember(onOpen, onPlay, customize, pageRows, together, ownNames) {
        RowActions(
            onFocus = { focused = it },
            onOpen = { item -> if (together == null || !inTogetherRow() || !together.select(item)) onOpen(item) },
            onPlay = { item ->
                if (together != null && inTogetherRow() && together.select(item)) Unit
                else if (item.isPlayable && item.playsNow) onPlay(item) else onOpen(item)
            },
            onEditRow = { row ->
                val card = focused
                if (together != null && row.key in dev.raven.core.partners.TogetherRow.ROW_KEYS && card != null && inTogetherRow() && together.shares(card)) together.hold(card) { customizeRow(row) }
                else if (ownNames != null && card != null && (row.key == dev.raven.core.rows.ContinueAndNext.KEY || row.mixesNext)) ownNames.hold(card) { customizeRow(row) }
                else customizeRow(row)
            },
        )
    }

    // The menu's Customize stop opens on the row last used.
    val usedRow = lastCard?.first?.let { rows.getOrNull(it) }
    SideEffect { if (usedRow != null) customize?.lastRow = usedRow; customize?.lastRows = pageRows }

    LaunchedEffect(activeShowcase) {
        val key = activeShowcase ?: return@LaunchedEffect
        val index = rows.indexOfFirst { it.key == key }
        if (index < 0) return@LaunchedEffect
        // One at a time the list has a screen's room above its rows: past it, so the showcase's top meets
        // the list's (once it has grown to the screen's height).
        if (oneAtATime) { kotlinx.coroutines.delay(32); listState.animateScrollToItem(index, roomAbove) }
        else listState.animateScrollToItem(index)
    }

    // Up to the tabs: the first row back exactly in its place under them (the search for something
    // above it could leave the list part-scrolled, the row's foot off the screen).
    LaunchedEffect(focusedRowIndex) {
        if (oneAtATime && focusedRowIndex == HEADER_FOCUSED && rows.isNotEmpty()) {
            kotlinx.coroutines.delay(32)
            listState.scrollToItem(0, roomAbove)
        }
    }

    // "Row: style" for a moment after Fast-forward/Rewind changes one.
    var styleNote by remember { mutableStateOf<Pair<String, Long>?>(null) }
    LaunchedEffect(styleNote) { if (styleNote != null) { kotlinx.coroutines.delay(2_500); styleNote = null } }
    // Focus coming into the page (opening it, coming back to it) goes to the card left, else the first
    // row (see startOnRows).
    Box(modifier.fillMaxSize()
        // Holding ▲ on a row: straight to the first row (on a long page that's many presses). The first
        // press has moved up one already; the repeats are taken here, so they never run on off the page.
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || focusedRowIndex !in rows.indices) return@onPreviewKeyEvent false
            if (e.key == Key.DirectionUp && e.nativeKeyEvent.repeatCount > 0) {
                if (e.nativeKeyEvent.repeatCount == 1 && focusedRowIndex > 0) toRow(0)
                return@onPreviewKeyEvent true
            }
            // The groups' names stand between their row's cards and the row above: ▲ from the cards goes to them
            // (a column's cards are moved along first), and they take their own ▼.
            val here = rows[focusedRowIndex]
            val down = !oneAtATime || rowsAcross || (overrides[here.key] ?: here.defaultDisplay).normalized().cardsHidden
            if (named(rows[focusedRowIndex].key)) {
                if (onNamesOf != null && e.key == Key.DirectionDown) return@onPreviewKeyEvent false
                if (onNamesOf == null && down && e.key == Key.DirectionUp && runCatching { namesOf(rows[focusedRowIndex].key).requestFocus() }.getOrDefault(false)) return@onPreviewKeyEvent true
                if (onNamesOf != null && oneAtATime && !rowsAcross && e.key == Key.DirectionUp) return@onPreviewKeyEvent toRow(focusedRowIndex - 1)
            }
            // One at a time with rows across the screen (rows down a side move along their column first).
            if (!oneAtATime || !rowsAcross) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionDown -> stepRow(1)
                // Up from the first row goes on to what's above the page, as before.
                Key.DirectionUp -> stepRow(-1)
                else -> false
            }
        }
        .focusProperties {
            if (startOnRows) enter = {
                when {
                    lastCard != null -> returnRequester
                    else -> rows.firstOrNull { it.items.isNotEmpty() }?.let { rowEntry[it.key] } ?: androidx.compose.ui.focus.FocusRequester.Default
                }
            }
        }
        .focusGroup()) {
        // The title's picture (or the page's chosen background) and the theme over it: drawn by the menu
        // around the page, so they carry on through section changes.
        // A row with its cards hidden, in use, puts its own title's picture there instead.
        val usedRow = if (focusedRowIndex in rows.indices) focusedRowIndex else 0
        val artKey = activeShowcase ?: rows.getOrNull(usedRow)?.takeIf { oneAtATime && (overrides[it.key] ?: it.defaultDisplay).normalized().cardsHidden }?.key
        // Until that row has said which picture it shows, its own title's (never the last row's), so the
        // background goes straight to the right picture rather than through another one.
        val artFor = { key: String ->
            cardlessArt[key] ?: rows.firstOrNull { it.key == key }?.let { r ->
                r.items.getOrNull((showcaseIndex[key] ?: 0).coerceIn(0, (r.items.size - 1).coerceAtLeast(0)))
            }?.let { repository.backdropUrls(it).firstOrNull() ?: repository.backdropUrl(it) }
        }
        // One at a time the caption sits in a corner with its own shade: the picture whole, as the
        // screensaver shows it. Stacked keeps the wash for the summary over the top left.
        // The picture whole on every arrangement (no wash over it): words get the caption's own shade or box.
        // With a title theme on, the focused title's cutout stands in the picture above the rows.
        dev.raven.tv.ui.effects.PageBackdropSlot(artKey?.let(artFor) ?: focused?.let(repository::backdropUrl), clean = true,
            cutout = focused?.let(repository::clearArtUrl),
            cutoutOwner = focused?.takeIf { artKey == null && it.kind in dev.raven.core.themes.TitleThemes.WITH_ART }?.let { dev.raven.core.themes.themeOwnerId(it) },
            cutoutAtStart = steadyEnd == true, cutoutBottom = if (oneAtATime) 1f else RowsCutoutBottom,
            // A row with its cards hidden has the whole screen for its picture, as ever.
            steadyEnd = steadyEnd.takeIf { artKey == null },
            // A holiday's scene stands where the cards begin; with none along its corner it has the page's foot.
            shelf = when {
                artKey != null || activeShowcase != null || rows.isEmpty() -> null
                !oneAtATime -> StackedShelf
                LocalDisplayPrefs.current.tvRowPlace == dev.raven.core.pages.RowPlace.BOTTOM -> OneRowShelf
                else -> null
            })
        if (!oneAtATime && activeShowcase == null) dev.raven.tv.ui.components.StackedRowsShade()
        // One at a time: the shade behind the caption of the row in use, over the whole page (drawn with the row
        // it began under the page's label, with a hard edge across the picture there). From the caption's side
        // too, as full art shades it (rows down a side: from that side). Steady and a row with its cards hidden have their own.
        if (oneAtATime && steadyEnd == null && artKey == null && rows.isNotEmpty()) {
            val p = LocalDisplayPrefs.current
            val place = p.tvRowPlace
            val (capTop, capEnd) = p.tvCaptionCorner.resolve(if (focusedRowIndex in rows.indices) focusedRowIndex else 0, place)
            dev.raven.tv.ui.components.ArtCaptionShade(top = capTop, side = if (place.horizontal) capEnd else place == dev.raven.core.pages.RowPlace.RIGHT, cards = !place.horizontal)
            if (place.horizontal && capTop != (place == dev.raven.core.pages.RowPlace.TOP)) dev.raven.tv.ui.components.ArtCaptionShade(top = !capTop)
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = styleNote != null, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = RowPadding).zIndex(2f),
        ) {
            Text(
                (styleNote?.first ?: "") + "   ◀◀ ▶▶",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }

        // Which row this is (rows one at a time), on the side away from the menu and from a column of cards.
        if (oneAtATime && LocalDisplayPrefs.current.tvRowMarker && activeShowcase == null) {
            val menuRight = dev.raven.tv.ui.home.LocalMenuSide.current(Key.DirectionRight)
            val rowRight = LocalDisplayPrefs.current.tvRowPlace == dev.raven.core.pages.RowPlace.RIGHT
            val rowLeft = LocalDisplayPrefs.current.tvRowPlace == dev.raven.core.pages.RowPlace.LEFT
            // Away from the menu, unless the cards run down that side: then beside the menu.
            val atStart = if (menuRight) !rowLeft else rowRight
            RowMarker(
                if (focusedRowIndex in rows.indices) focusedRowIndex else 0, rows.size,
                Modifier.align(if (atStart) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 18.dp).zIndex(2f),
            )
        }

        Column(Modifier.fillMaxSize().onFocusChanged { pageFocused = it.hasFocus }) {
            // The page's label (where you are), at the very top (above the focused title, as on full
            // art): there while on them or the first row, out of the rows' way further down. They
            // count as above every row, so a Full Showcase below shows as its banner meanwhile.
            val tabsShown = focusedRowIndex <= 0 || focusedRowIndex == HEADER_FOCUSED
            if (header != null && oneAtATime) {
                // One at a time the label keeps its place and only fades: collapsing it moved the
                // whole page each time the first row was left or reached.
                val tabsAlpha by androidx.compose.animation.core.animateFloatAsState(if (tabsShown) 1f else 0f, label = "tabs")
                androidx.compose.foundation.layout.Box(Modifier.graphicsLayer { alpha = tabsAlpha }.onFocusChanged { if (it.hasFocus) focusedRowIndex = HEADER_FOCUSED }) { header() }
            } else if (header != null) AnimatedVisibility(visible = tabsShown) {
                androidx.compose.foundation.layout.Box(Modifier.onFocusChanged { if (it.hasFocus) focusedRowIndex = HEADER_FOCUSED }) { header() }
            }
            // One at a time, the title's caption sits beside its row along the bottom instead.
            if (!oneAtATime) AnimatedVisibility(visible = activeShowcase == null) {
                // A clear gap below, so the first row's title never runs into the description.
                // Just tall enough for its title, facts and two lines (it took nearly half the screen).
                // Its size as a caption's: the focused row's own, else the page's.
                val summaryRow = rows.getOrNull(focusedRowIndex) ?: rows.firstOrNull()
                val summarySize = summaryRow?.let { (overrides[it.key] ?: it.defaultDisplay).normalized().captionSize } ?: LocalDisplayPrefs.current.tvCaptionSize
                FocusedSummary(
                    focused, summaryRow?.key in dev.raven.core.partners.TogetherRow.ROW_KEYS, named(summaryRow?.key), summarySize, focused?.let { dev.raven.tv.ui.components.captionLogo(repository, it, size = summarySize) },
                    Modifier.padding(start = RowPadding, top = 20.dp, end = RowPadding, bottom = 14.dp).height(148.dp),
                )
            }
            // TVs scroll focused content to a fixed "pivot", which pushes a tall row's title off the
            // top: up and down, scroll just enough to show the whole row; rows keep the TV's own way.
            val rowsScroll = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val viewport = with(density) { maxHeight.roundToPx() }
            if (oneAtATime) roomAbove = (viewport - 1).coerceAtLeast(0)
            val spec = if (oneAtATime) RowStaysPut else RowAtTop
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
            LazyColumn(
                state = listState,
                // Stacked: room below the last row for it to come up to the top too, so every row takes the
                // same place under the summary (rows near the end used to stop lower down).
                contentPadding = PaddingValues(top = if (oneAtATime) with(density) { roomAbove.toDp() } else 12.dp, bottom = if (oneAtATime) 0.dp else (maxHeight - 48.dp).coerceAtLeast(48.dp)),
                verticalArrangement = Arrangement.spacedBy(28.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(rows, key = { _, row -> row.key }) { rowIndex, loadedRow ->
                    // "Load more": the row grows as focus nears its end (the row's own look says so).
                    val (row, moreOnFocus, allLoaded) = rememberLoadMore(loadedRow, (overrides[loadedRow.key] ?: loadedRow.defaultDisplay).normalized().loadMore, repository)
                    // Rows added or removed by a reload slide and fade rather than jump.
                    // Into its place: one at a time, straight there (every row is a screen tall, so the
                    // page jumps a whole row and the new one simply replaces the old, as full art does;
                    // gliding there showed the row leaving, the one arriving and their captions over each
                    // other on a slow TV); stacked, scrolled to the top of the list.
                    val placeRow: suspend () -> Unit = {
                        if (oneAtATime) rows.indexOfFirst { it.key == row.key }.takeIf { it >= 0 }?.let { listState.requestScrollToItem(it, roomAbove) }
                        else placeAtTop(listState) { rows.indexOfFirst { it.key == row.key } }
                    }
                    val rowScope = androidx.compose.runtime.rememberCoroutineScope()
                    val rowTitle = row.title.text()
                    // Changing a row's style swaps its cards for others: focus waits on a holder in the
                    // row meanwhile (else it falls to the menu), then goes into the new style.
                    val holder = remember { androidx.compose.ui.focus.FocusRequester() }
                    val content = remember { androidx.compose.ui.focus.FocusRequester() }
                    val rowReturn = remember { androidx.compose.ui.focus.FocusRequester() }
                    DisposableEffect(row.key) { rowEntry[row.key] = content; onDispose { if (rowEntry[row.key] === content) rowEntry.remove(row.key) } }
                    var holding by remember { mutableStateOf(false) }
                    // The holder has focus (a style change waiting for its cards).
                    var holderFocused by remember { mutableStateOf(false) }
                    // A card in the row (not the holder) has focus.
                    var contentFocused by remember { mutableStateOf(false) }
                    // The look a Fast-forward/Rewind asked for and not yet saved: quick presses step on from
                    // it, not from the saved look (two presses used to pick the same style).
                    var pendingLook by remember { mutableStateOf<RowDisplay?>(null) }
                    // One at a time: only the row in use shows (the first while the tabs have focus), at once:
                    // a fade left the row before it showing through the new one.
                    val current = if (focusedRowIndex in rows.indices) focusedRowIndex else 0
                    val shown = if (!oneAtATime || rowIndex == current) 1f else 0f
                    androidx.compose.foundation.layout.Box(
                        Modifier.animateItem()
                            .graphicsLayer { alpha = shown }
                            // Opening the page (and while on the tabs): the first row up into its place
                            // along the bottom, again whenever it changes size (its art and titles arriving).
                            // The row in use back into place whenever it changes size: a showcase growing to
                            // the full screen, art and titles arriving (the first row also while on the tabs).
                            .then(if (oneAtATime) Modifier.onSizeChanged {
                                if (rowIndex == current) rowScope.launch { placeRow() }
                            } else Modifier)
                            .onFocusChanged {
                                if (!it.hasFocus) return@onFocusChanged
                                focusedRowIndex = rowIndex
                                landedRow = rowIndex
                                // Into its place, however focus came here (Up and Down have put it there already;
                                // the menu, Back from a title or a row changing under focus haven't).
                                rowScope.launch { placeRow() }
                            }
                            // Fast-forward / Rewind on a row: its next / previous artwork style, there and then.
                            .onPreviewKeyEvent { e ->
                                val by = when (e.key) { Key.MediaFastForward -> 1; Key.MediaRewind -> -1; else -> 0 }
                                if (by == 0) return@onPreviewKeyEvent false
                                if (e.type == KeyEventType.KeyDown) {
                                    val now = pendingLook ?: (overrides[row.key] ?: row.defaultDisplay).normalized()
                                    val next = now.stepped(by)
                                    pendingLook = next
                                    if (activeShowcase == row.key) activeShowcase = null
                                    holding = true
                                    runCatching { holder.requestFocus() }
                                    onSaveDisplay(row, next)
                                    styleNote = context.getString(R.string.rows_page_style_note, rowTitle, say(next.styleLabel)) to System.nanoTime()
                                }
                                true
                            },
                    ) {
                        androidx.compose.foundation.layout.Box(
                            Modifier.size(1.dp).focusRequester(holder).onFocusChanged { holderFocused = it.isFocused }
                                // Holds focus a moment while the row's look changes: said as that.
                                .semantics { contentDescription = context.getString(R.string.rows_page_changing_look, rowTitle) }
                                .focusProperties { canFocus = holding }.focusable(),
                        )
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowsScroll) {
                        // Wrap round only once there's nothing more to load (else the end would jump back as more arrived).
                        val display = (overrides[row.key] ?: row.defaultDisplay).normalized().let { if (allLoaded) it else it.copy(wrapRound = false) }
                        // The new style is on screen: into it, and the whole row back in view at its new height.
                        LaunchedEffect(display.style, display.cards) {
                            // Only the look the last press asked for takes focus: an earlier one arriving
                            // late (quick presses) leaves it on the holder for the next.
                            val waited = pendingLook
                            if (waited != null && waited != display) return@LaunchedEffect
                            if (!holding && waited == null) return@LaunchedEffect
                            // Some styles lay their cards out a beat later (the film strip): keep asking
                            // until one of them has focus.
                            var tries = 0
                            do {
                                kotlinx.coroutines.delay(80)
                                if (pendingLook != null && pendingLook != display) return@LaunchedEffect
                                runCatching { content.requestFocus() }
                            } while (!contentFocused && ++tries < 50)
                            pendingLook = null
                            holding = false
                            kotlinx.coroutines.delay(60)
                            placeRow()
                        }
                        // Never left on the holder: if the look asked for never arrives (its save failed), give
                        // focus back to the row. A slow save is waited for: the look takes focus when it comes.
                        LaunchedEffect(holding) {
                            if (!holding) return@LaunchedEffect
                            kotlinx.coroutines.delay(10_000)
                            if (holding) { runCatching { content.requestFocus() }; holding = false; pendingLook = null }
                        }
                        val prefs = LocalDisplayPrefs.current
                        val fx = dev.raven.tv.ui.effects.rememberCardFx(display, prefs.effects)
                        val above = rowNames[row.key]
                        val rowActions = remember(actions, rowIndex, moreOnFocus, above) {
                            RowActions(onFocus = { item ->
                                // The group whose card is in use stays the one shown.
                                above?.use?.invoke()
                                lastCard = rowIndex to item.cardId; rowLast[row.key] = item.cardId; moreOnFocus(item); actions.onFocus(item) }, onOpen = actions.onOpen, onPlay = actions.onPlay, onEditRow = actions.onEditRow)
                        }
                        val actions = fx?.wrap(rowActions) ?: rowActions
                        // With the groups' names above it, the row is entered at a card: the one left in it, else its first.
                        val entryCard = if (!named(row.key)) null else
                            if (display.cardsHidden) row.items.getOrNull((showcaseIndex[row.key] ?: 0).coerceIn(0, row.items.lastIndex.coerceAtLeast(0)))?.cardId
                            else (rowLast[row.key]?.takeIf { id -> row.items.any { it.cardId == id } } ?: row.items.firstOrNull()?.cardId)
                        val entryRequester = if (lastCard?.first == rowIndex) returnRequester else rowReturn
                        androidx.compose.runtime.CompositionLocalProvider(
                            dev.raven.tv.ui.effects.LocalCardFx provides fx,
                            dev.raven.tv.ui.components.LocalInProgressLabels provides dev.raven.core.rows.ContinueAndNext.marks(row, LocalDisplayPrefs.current),
                            // The card left in this row takes a requester: the page's own (for the menu) when it
                            // was the last card anywhere, else the row's (for coming back into the row).
                            LocalReturnTarget provides (entryCard?.let { ReturnTarget(it, entryRequester) } ?: lastCard?.takeIf { it.first == rowIndex }?.let { ReturnTarget(it.second, returnRequester) }
                                ?: rowLast[row.key]?.let { ReturnTarget(it, rowReturn) }),
                        ) {
                        // Left/Right stay in the row: past its end nothing happens (it used to jump to
                        // whatever was nearest that way, the tabs or a hidden row), except towards the
                        // menu, which they still reach. Up/Down go between rows as before.
                        val menuSide = dev.raven.tv.ui.home.LocalMenuSide.current
                        val reachMenu = dev.raven.tv.ui.home.LocalMenuEdge.current
                        val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
                        androidx.compose.foundation.layout.Box(Modifier.onFocusChanged { contentFocused = it.hasFocus }.focusRequester(content)
                            .focusProperties {
                                // Into the row: the card left in it, if it's still there; else the nearest as usual.
                                // (Redirected, not requested here: cancelling the move sent an Up on to the tabs.)
                                enter = {
                                    val requester = if (lastCard?.first == rowIndex) returnRequester else rowReturn
                                    val left = rowLast[row.key]
                                    if (entryCard != null) entryRequester
                                    else if (left != null && row.items.any { it.cardId == left }) requester
                                    else androidx.compose.ui.focus.FocusRequester.Default
                                }
                                exit = { d ->
                                    val key = when (d) { androidx.compose.ui.focus.FocusDirection.Left -> Key.DirectionLeft; androidx.compose.ui.focus.FocusDirection.Right -> Key.DirectionRight; else -> null }
                                    when {
                                        key == null -> androidx.compose.ui.focus.FocusRequester.Default
                                        // Towards the menu: straight to it (else the tabs, up and to the side, could
                                        // be "nearest" with the caption beside the row).
                                        menuSide(key) -> { mainHandler.post { reachMenu(key) }; androidx.compose.ui.focus.FocusRequester.Cancel }
                                        else -> androidx.compose.ui.focus.FocusRequester.Cancel
                                    }
                                }
                            }
                            .focusGroup()) {
                        val hidden = activeShowcase != null && activeShowcase != row.key
                        val shownItem = (if (display.cardsHidden) row.items.getOrNull((showcaseIndex[row.key] ?: 0).coerceIn(0, row.items.lastIndex.coerceAtLeast(0))) else null)
                            ?: focused?.takeIf { f -> row.items.any { it.cardId == f.cardId } } ?: row.items.firstOrNull()
                        // The groups' names and who is in the one shown, above whichever cards the row's look draws.
                        val onNames: (Boolean) -> Unit = { if (it) onNamesOf = row.key else if (onNamesOf == row.key) onNamesOf = null }
                        val toCards: () -> Unit = {
                            rowScope.launch {
                                repeat(20) {
                                    if (runCatching { entryRequester.requestFocus() }.getOrDefault(false)) return@launch
                                    kotlinx.coroutines.delay(16)
                                }
                            }
                        }
                        val names: (@Composable (Modifier, androidx.compose.ui.unit.Dp) -> Unit)? = above?.let { n ->
                            { m, edge -> dev.raven.tv.ui.partners.GroupNames(n, shownItem, namesOf(row.key), edge = edge, modifier = m, customize = { customizeRow(row) }, onFocused = onNames, toCards = toCards) }
                        }
                        if (display.cardsHidden) {
                            val active = activeShowcase == row.key
                            // One at a time every such row is always a screen of its own, never a banner: rows next to the
                            // one in use slide in and out as the page moves, and a banner of the row's artwork there
                            // flashed past on every move. Stacked, it's the screen while it has focus (the others
                            // step aside), else a banner.
                            val expanded = active || oneAtATime
                            CardlessRow(
                                row = row,
                                display = display,
                                repository = repository,
                                actions = actions,
                                index = showcaseIndex[row.key] ?: 0,
                                onIndexChange = { showcaseIndex[row.key] = it },
                                onActiveChange = { isActive ->
                                    // One at a time every row has the screen to itself already: nothing to step aside.
                                    if (oneAtATime) Unit
                                    else if (isActive) activeShowcase = row.key
                                    else if (activeShowcase == row.key) activeShowcase = null
                                },
                                expanded = expanded,
                                onArtwork = { cardlessArt[row.key] = it },
                                names = names,
                                onArt = above?.let { n ->
                                    NamesOnArt(n, onNamesOf == row.key) { m -> dev.raven.tv.ui.partners.GroupNamesOnArtFocusable(n, onNamesOf == row.key, namesOf(row.key), onNames, toCards, { customizeRow(row) }, m) }
                                },
                                modifier = Modifier.alpha(if (hidden) 0f else 1f)
                                    // The screen's height (not the list's: one at a time it has a screen's room above its rows).
                                    .then(if (expanded || oneAtATime) Modifier.height(with(density) { viewport.toDp() }) else Modifier),
                            )
                        } else {
                            val styled: @Composable () -> Unit = {
                                when (display.style) {
                                    // The page's own summary names the focused title: no second caption.
                                    RowStyle.FILM_STRIP -> FilmStripRow(row, repository, actions, display.size, caption = false)
                                    RowStyle.LIGHTNING -> LightningRow(row, repository, actions, display.size)
                                    RowStyle.CRESSIDA -> CressidaRow(row, repository, actions, display)
                                    else -> CardRow(row, display, repository, actions)
                                }
                            }
                            // Another group's cards start from their first, whatever the last group's row had got to.
                            val cards: @Composable () -> Unit = if (names == null) styled else ({
                                Column {
                                    if (LocalRowTitle.current) Text(rowTitle, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = RowPadding, bottom = 4.dp))
                                    names(Modifier, RowPadding)
                                    CompositionLocalProvider(LocalRowHeaded provides true) { androidx.compose.runtime.key(above?.shown?.id) { styled() } }
                                }
                            })
                            if (oneAtATime) {
                                // The screensaver's way: the title's caption (the row and place as its label) in
                                // its corner, the row along the top or bottom or down a side; the row fills the
                                // screen as one layer, so each can go exactly where it's set.
                                val p = LocalDisplayPrefs.current
                                val place = p.tvRowPlace
                                val (capTop, capEnd) = p.tvCaptionCorner.resolve(if (p.tvArrangement == dev.raven.core.pages.PageArrangement.STEADY) 0 else rowIndex, place)
                                // The row's own caption size, else the page's.
                                val capSize = display.captionSize ?: p.tvCaptionSize
                                val clockRoom = dev.raven.tv.ui.components.LocalClockRoom.current
                                val compact = capSize != dev.raven.core.pages.CaptionSize.NORMAL
                                val number = shownItem?.let { f -> row.items.indexOfFirst { it.cardId == f.cardId } + 1 } ?: 0
                                val captionPad = Modifier.padding(start = if (capEnd) 0.dp else RowPadding, end = if (capEnd) RowPadding else 0.dp, top = if (capTop) 12.dp + (if (capEnd && clockRoom > 0.dp) 56.dp else 0.dp) else 0.dp, bottom = if (capTop) 0.dp else 10.dp)
                                val caption: @Composable (Modifier) -> Unit = { m ->
                                    if (shownItem != null) dev.raven.tv.ui.components.ArtCaption(
                                        shownItem, label = dev.raven.tv.ui.components.rowCaptionLabel(row.title.text(), number, row.items.size), end = capEnd,
                                        logoUrl = dev.raven.tv.ui.components.captionLogo(repository, shownItem, size = capSize),
                                        size = capSize, compact = compact, modifier = m.then(captionPad).width(dev.raven.tv.ui.components.captionWidth(compact)),
                                        inTogetherRow = row.key in dev.raven.core.partners.TogetherRow.ROW_KEYS, peopleNamed = names != null,
                                    )
                                }
                                val partial = p.tvRowExtent == dev.raven.core.pages.RowExtent.PARTIAL
                                if (steadyEnd != null) SteadyRow(
                                    Modifier.alpha(if (hidden) 0f else 1f).height(with(density) { viewport.toDp() }), steadyEnd, partial,
                                    next = rows.getOrNull(rowIndex + 1)?.title?.text(),
                                    words = {
                                        if (shownItem != null) dev.raven.tv.ui.components.ArtCaption(
                                            shownItem, label = dev.raven.tv.ui.components.rowCaptionLabel(row.title.text(), number, row.items.size), end = steadyEnd,
                                            logoUrl = dev.raven.tv.ui.components.captionLogo(repository, shownItem, size = capSize), size = capSize, compact = compact, steady = true,
                                            inTogetherRow = row.key in dev.raven.core.partners.TogetherRow.ROW_KEYS, peopleNamed = names != null,
                                        )
                                    },
                                ) { CompositionLocalProvider(LocalRowTitle provides false) { cards() } }
                                else Box(Modifier.alpha(if (hidden) 0f else 1f).fillMaxWidth().height(with(density) { viewport.toDp() })) {
                                    CompositionLocalProvider(LocalRowTitle provides false) {
                                        if (place.horizontal) {
                                            val rowTop = place == dev.raven.core.pages.RowPlace.TOP
                                            val edge = if (rowTop) Alignment.TopStart else Alignment.BottomStart
                                            if (capTop == rowTop) {
                                                // On the same line: the row starts beside the caption (part way, always).
                                                androidx.compose.foundation.layout.Row(Modifier.align(edge).padding(top = if (rowTop) 8.dp else 0.dp, bottom = if (rowTop) 0.dp else RowFoot), verticalAlignment = if (rowTop) Alignment.Top else Alignment.Bottom) {
                                                    if (!capEnd) caption(Modifier)
                                                    Box(Modifier.weight(1f)) { cards() }
                                                    if (capEnd) caption(Modifier)
                                                }
                                            } else {
                                                caption(Modifier.align(corner(capTop, capEnd)))
                                                Box(Modifier.align(if (rowTop) (if (partial && capEnd) Alignment.TopEnd else Alignment.TopStart) else (if (partial && capEnd) Alignment.BottomEnd else Alignment.BottomStart))
                                                    .padding(top = if (rowTop) 8.dp else 0.dp, bottom = if (rowTop) 0.dp else RowFoot)
                                                    .fillMaxWidth(if (partial) PartialShare else 1f)) { cards() }
                                            }
                                        } else {
                                            val rowEnd = place == dev.raven.core.pages.RowPlace.RIGHT
                                            val sidePad = Modifier.padding(start = if (rowEnd) 0.dp else RowPadding - 16.dp, end = if (rowEnd) RowPadding - 16.dp else 0.dp)
                                            val column: @Composable (Modifier) -> Unit = { m ->
                                                if (names == null) ColumnCards(row, display, repository, actions, m.width(ColumnWidth), onPastEnd = { by -> toRow(rowIndex + by) })
                                                else Column(m.width(ColumnWidth)) {
                                                    names(Modifier.padding(top = 16.dp), 8.dp)
                                                    androidx.compose.runtime.key(above?.shown?.id) {
                                                        ColumnCards(row, display, repository, actions, Modifier.weight(1f), onPastEnd = { by -> if (by < 0) runCatching { namesOf(row.key).requestFocus() }.getOrDefault(false) else toRow(rowIndex + by) })
                                                    }
                                                }
                                            }
                                            if (capEnd == rowEnd) {
                                                // On the same side: the caption heads (or ends) the column, which takes the rest.
                                                Column(Modifier.align(if (rowEnd) Alignment.TopEnd else Alignment.TopStart).fillMaxHeight(),
                                                    horizontalAlignment = if (rowEnd) Alignment.End else Alignment.Start) {
                                                    // A gap between them, so the column's last card (and its titles) isn't cut off against the caption.
                                                    if (capTop) { caption(Modifier); androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp)) }
                                                    column(Modifier.weight(1f).then(sidePad))
                                                    if (!capTop) { androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp)); caption(Modifier) }
                                                }
                                            } else {
                                                caption(Modifier.align(corner(capTop, capEnd)))
                                                column(Modifier.align(corner(!partial || capTop, rowEnd)).then(sidePad).fillMaxHeight(if (partial) PartialShare else 1f))
                                            }
                                        }
                                    }
                                }
                            } else Box(Modifier.alpha(if (hidden) 0f else 1f)) { cards() }
                        }
                        }
                        }
                        }
                    }
                }
                footer()
            }
            }
            }
        }
    }

    editing?.let { row ->
        RowSettingsDialog(
            row = row,
            display = (overrides[row.key] ?: row.defaultDisplay).normalized(),
            onChange = { onSaveDisplay(row, it) },
            // Back returns to the row list if that is where the user came from.
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun FocusedSummary(item: MediaItem?, inTogetherRow: Boolean, peopleNamed: Boolean, size: dev.raven.core.pages.CaptionSize, logoUrl: String?, modifier: Modifier) {
    val boxed = LocalDisplayPrefs.current.tvCaptionBox && item != null
    Column(modifier.fillMaxWidth(0.55f), verticalArrangement = Arrangement.Bottom) {
      Column(if (boxed) Modifier.background(dev.raven.tv.ui.components.CaptionBoxColor, androidx.tv.material3.MaterialTheme.shapes.large).padding(horizontal = 18.dp, vertical = 10.dp) else Modifier) {
        if (item == null) return@Column
        // Minimal: the title's logo in place of its name, when it has one.
        var logoFailed by remember(logoUrl) { mutableStateOf(false) }
        if (logoUrl != null && LocalDisplayPrefs.current.logos && !logoFailed) coil3.compose.AsyncImage(
            model = logoUrl, contentDescription = item.displayTitle, onError = { logoFailed = true },
            onSuccess = { if (dev.raven.tv.ui.components.unreadableLogo(it)) logoFailed = true },
            alignment = Alignment.BottomStart, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            modifier = Modifier.height(64.dp).fillMaxWidth(0.6f),
        )
        else Text(item.displayTitle, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        item.episodeLabel?.let { Text(it, style = MaterialTheme.typography.titleMedium, maxLines = 1) }
        ItemMetaLine(item)
        dev.raven.tv.ui.components.groupStanding(item, inTogetherRow, people = !peopleNamed)?.let { st ->
            // The user's word in bold, then each partner's ("Behind · Kevin 2 ahead · Kim 1 behind").
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    append(androidx.compose.ui.text.AnnotatedString(st.word.text(), androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)))
                    // On a break, what follows and where everyone stands go on a line under it.
                    val stands = st.stands.text()
                    st.partners.text().takeIf { it.isNotEmpty() }?.let { append((if (stands.isNotEmpty()) "\n" else "  ·  ") + it) }
                    if (stands.isNotEmpty()) append("  ·  " + stands)
                },
                style = MaterialTheme.typography.labelLarge, maxLines = if (st.stands == dev.raven.core.words.Words.NONE) 1 else 2, overflow = TextOverflow.Ellipsis,
                color = if (st.bright) androidx.tv.material3.MaterialTheme.colorScheme.primary else Color(0xDDFFFFFF),
            )
        }
        // Compact and Minimal leave the description out, as a caption does.
        dev.raven.tv.ui.partners.plotOf(item)?.takeIf { size == dev.raven.core.pages.CaptionSize.NORMAL }?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }
}

/**
 * One at a time: nothing asking to be seen moves the page. The row in use is put in its place by
 * jumping the list to it (`placeRow` in [RowsPage]), and a card's own request (focus landing on it)
 * would only pull the row up the screen (art cards report their design size, larger than drawn).
 */
internal object RowStaysPut : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * Stacked: scrolls the row at [index] to the top of the list. The card taking focus asks to be
 * brought into view a moment later, which interrupts the scroll part way (the row left half under
 * the summary): it's started again until it gets there.
 */
private suspend fun placeAtTop(list: androidx.compose.foundation.lazy.LazyListState, index: () -> Int) {
    repeat(6) {
        val at = index()
        if (at < 0) return
        try {
            list.animateScrollToItem(at)
            if (list.firstVisibleItemIndex == at && list.firstVisibleItemScrollOffset == 0 || !list.canScrollForward) return
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Interrupted by another scroll, not this coroutine being cancelled: try again.
            kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.let { if (!it.isActive) throw e }
        }
        kotlinx.coroutines.delay(40)
    }
}

/**
 * Stacked: a card's own request only scrolls what's out of view. The row in use is put at the top
 * of the list, right under the focused title's summary, by scrolling to it (`placeRow` in [RowsPage]):
 * as a bring-into-view request it merged with the card's own and put the card there instead, its
 * row's title cut off under the summary, and leaving the row above part shown did the same to it.
 */
private object RowAtTop : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset < 0 -> offset
        size <= containerSize && offset + size > containerSize -> offset + size - containerSize
        else -> 0f
    }
}

/** A little room under a row along the bottom, so a focused (enlarged) card stays on screen. */
private val RowFoot = 14.dp

/**
 * One row in the Steady frame: the words in their own room, the cards under them and the next row's name along
 * the bottom. Measured up from the bottom, so rows of the same cards keep the words exactly where they were;
 * a row of taller cards (posters, when picked) raises them.
 */
@Composable
private fun SteadyRow(modifier: Modifier, wordsEnd: Boolean, partial: Boolean, next: String?, words: @Composable () -> Unit, cards: @Composable () -> Unit) {
    val frame = dev.raven.tv.ui.components.SteadyFrame
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = if (wordsEnd) Alignment.End else Alignment.Start) {
        Box(Modifier.padding(horizontal = RowPadding).heightIn(min = frame.WordsHeight)) { words() }
        Box(Modifier.padding(top = frame.Gap).fillMaxWidth(if (partial) PartialShare else 1f)) { cards() }
        dev.raven.tv.ui.components.SteadyNext(next, Modifier.fillMaxWidth().padding(start = RowPadding, end = RowPadding, bottom = frame.NextFoot))
    }
}

/** How much of the page a row part way takes (one at a time). */
private const val PartialShare = 0.62f

private fun corner(top: Boolean, end: Boolean) = when {
    top && end -> Alignment.TopEnd
    top -> Alignment.TopStart
    end -> Alignment.BottomEnd
    else -> Alignment.BottomStart
}

/** [RowsPage]'s focused row while the page's header has focus (it no longer takes focus: the label isn't focusable). */
private const val HEADER_FOCUSED = Int.MAX_VALUE

/** The card last focused (row index, item id), kept with the page's saved state. */
private val LastCardSaver = androidx.compose.runtime.saveable.Saver<Pair<Int, String>?, String>(
    save = { c -> c?.let { "${it.first}|${it.second}" } ?: "" },
    restore = { v -> v.takeIf { it.isNotEmpty() }?.let { it.substringBefore('|').toInt() to it.substringAfter('|') } },
)

/** Each row's last card (row key to item id), kept with the page's saved state. */
private val RowLastSaver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.snapshots.SnapshotStateMap<String, String>, ArrayList<String>>(
    save = { m -> ArrayList(m.flatMap { listOf(it.key, it.value) }) },
    restore = { l -> mutableStateMapOf<String, String>().apply { l.chunked(2).forEach { (k, v) -> put(k, v) } } },
)

/** Stacked rows: the cutout's feet stand where the rows begin, so it never sits behind them. */
private const val RowsCutoutBottom = 0.6f

/** Where the cards begin, a share of the page's height: stacked rows under the summary, and one row along the bottom. */
private const val StackedShelf = 0.34f
private const val OneRowShelf = 0.68f
