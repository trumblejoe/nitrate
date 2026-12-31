package dev.raven.tv.ui.home

import dev.raven.tv.ui.components.wordsShade
import dev.raven.android.words.text
import dev.raven.tv.ui.effects.cardFx
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.core.MediaServer
import dev.raven.core.model.MediaItem
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.tv.ui.components.Backdrop
import dev.raven.tv.ui.components.ItemMetaLine
import dev.raven.tv.ui.components.LocalDisplayPrefs
import dev.raven.tv.ui.components.TitleOrLogo
import dev.raven.tv.ui.rows.RowSettingsDialog
import androidx.compose.ui.res.stringResource
import dev.raven.tv.R

/** Space kept clear for the menu at each edge (so text never sits under it). */
data class MenuInsets(val start: Dp = 0.dp, val top: Dp = 0.dp, val end: Dp = 0.dp, val bottom: Dp = 0.dp)

/**
 * Home as one picture at a time: the focused title fills the screen with its details in the
 * corner. Left/Right step through the row, Up/Down move between rows, OK opens, Play plays, and a
 * long press changes the row (Menu opens the main menu). At the first/last item or row the D-pad moves on to the
 * menu, wherever it is.
 */
@Composable
fun FullArtPage(
    rows: List<MediaRow>,
    overrides: Map<String, RowDisplay>,
    repository: MediaServer,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    onSaveDisplay: (MediaRow, RowDisplay) -> Unit,
    onEditPage: () -> Unit,
    insets: MenuInsets = MenuInsets(),
    modifier: Modifier = Modifier,
    /** Where you are (the page's name and section), top left; not focusable: Up from the first row goes to the menu. */
    header: (@Composable () -> Unit)? = null,
) {
    // Every row style shows titles spoiler-safe (named "Episode 5", blurred, no description). With Watch groups
    // switched off on this device the Watching together row isn't shown (its cards would open nothing that works).
    val togetherOn = dev.raven.tv.ui.partners.LocalTogetherCards.current != null
    // Several watch groups: the caption says which is shown (their names come up only to choose another), and the row steps through one group's titles at a time.
    val rowNames = dev.raven.tv.ui.partners.rowNames(rows)
    @Suppress("NAME_SHADOWING") val rows = dev.raven.tv.ui.partners.spoilerSafeRows(if (togetherOn) rows else rows.filter { it.key !in dev.raven.core.partners.TogetherRow.ROW_KEYS })
    val pageFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val shown = rows.filter { it.items.isNotEmpty() }
    if (shown.isEmpty()) {
        Box(modifier.fillMaxSize(), Alignment.Center) { Text(stringResource(R.string.full_art_page_no_titles)) }
        return
    }
    // Where you are, by row key (rows can come and go on a refresh), kept when you come back
    // from a title or the player.
    // Back from another layout tried in Customize: the row being changed, not the first.
    val customize = dev.raven.tv.ui.pages.LocalCustomizeHost.current
    var rowKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(customize?.request?.row?.key) }
    // A row gone on a refresh (its last episode finished): the row now in its place, not the first.
    var rowAt by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    val rowIndex = shown.indexOfFirst { it.key == rowKey }.takeIf { it >= 0 } ?: rowAt.coerceIn(0, shown.lastIndex)
    SideEffect { rowAt = rowIndex }
    val itemIndex = androidx.compose.runtime.saveable.rememberSaveable(saver = PositionsSaver) { mutableStateMapOf<String, Int>() }
    var editing by remember { mutableStateOf<MediaRow?>(null) }
    val pageRows = dev.raven.tv.ui.pages.LocalPageRows.current
    var longPressHandled by remember { mutableStateOf(false) }
    val reachMenu = LocalMenuEdge.current
    val reportRows = LocalMenuRows.current
    LaunchedEffect(rowIndex) { reportRows(rowIndex == 0) }
    val context = androidx.compose.ui.platform.LocalContext.current

    val row = shown[rowIndex]
    val names = rowNames[row.key]
    val groupShown = names?.shown
    // ▲ from the row's titles goes to the names: ◀ ▶ change the group there, ▼ goes back to the titles, as does pressing nothing for a while.
    var onNames by remember(row.key) { mutableStateOf(false) }
    var presses by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    fun stepGroup(by: Int) {
        val tabs = names?.tabs ?: return
        val to = tabs.getOrNull(tabs.indexOfFirst { it.id == groupShown?.id } + by) ?: return
        names.choose(to)
        itemIndex[row.key] = 0
    }
    val current = (itemIndex[row.key] ?: 0).coerceIn(0, row.items.lastIndex)
    // The caption stays on its side while a name is chosen, so the names never jump across.
    val sideOf = remember(row.key, onNames) { current.takeIf { onNames } } ?: current
    val item = row.items[current]
    // The menu's Customize stop opens on this row.
    SideEffect { customize?.lastRow = row; customize?.lastRows = pageRows }
    // Fetch the pictures one press away (either side, and the rows above and below) so stepping
    // shows them at once.
    LaunchedEffect(row.key, current) {
        val loader = coil3.SingletonImageLoader.get(context)
        val near = listOfNotNull(
            row.items.getOrNull(current + 1), row.items.getOrNull(current - 1),
            shown.getOrNull(rowIndex + 1)?.let { r -> r.items.getOrNull(itemIndex[r.key] ?: 0) },
            shown.getOrNull(rowIndex - 1)?.let { r -> r.items.getOrNull(itemIndex[r.key] ?: 0) },
        )
        near.forEach { n ->
            listOfNotNull(repository.backdropUrl(n), repository.logoUrl(n)).forEach { url ->
                loader.enqueue(coil3.request.ImageRequest.Builder(context).data(url).build())
            }
        }
    }
    val showcase = (overrides[row.key] ?: row.defaultDisplay).showcase
    val captionSize = (overrides[row.key] ?: row.defaultDisplay).captionSize ?: dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvCaptionSize
    // The row's effects at the screen's scale: sparks over the whole picture, the click on the caption.
    val prefs = dev.raven.tv.ui.components.LocalDisplayPrefs.current
    // Held, a card of the user's own watching adds to a watchlist, moves or comes off one (its page's More has them too).
    val ownNames = dev.raven.showviews.LocalWatchlistNames.current.takeUnless { prefs.easyMode }
    val fx = dev.raven.tv.ui.effects.rememberCardFx(overrides[row.key] ?: row.defaultDisplay, prefs.effects, prefs.easyMode)
    val plainActions = remember(onOpen, onPlay) { dev.raven.tv.ui.rows.RowActions(onFocus = {}, onOpen = onOpen, onPlay = onPlay, onEditRow = {}) }
    val open = (fx?.wrap(plainActions) ?: plainActions).onOpen
    // Home's Watching together row: an invite or the start card answers OK itself, and holding OK on
    // a shared card offers its group's choices (with Customize this row among them), as on rows pages.
    val together = dev.raven.tv.ui.partners.LocalTogetherCards.current?.takeIf { row.key in dev.raven.core.partners.TogetherRow.ROW_KEYS }

    val along = LocalDisplayPrefs.current.tvUpDownAlong
    var selfFocused by remember { mutableStateOf(false) }
    val namesOpen = names != null && onNames && selfFocused
    // Never on a timer while a screen reader is reading them out.
    val reader = remember { (context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true }
    LaunchedEffect(namesOpen, presses) {
        if (!namesOpen || reader) return@LaunchedEffect
        kotlinx.coroutines.delay(dev.raven.tv.ui.partners.GroupNamesStayMs)
        onNames = false
    }
    // Back on the page (from a title or Settings): focus at once, as rows pages do, so no press is
    // lost. Not while the section switcher has focus or is taking it.
    val sectionHost = LocalSectionHost.current
    var shownBefore by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!shownBefore) { shownBefore = true; return@LaunchedEffect }
        repeat(40) {
            if (selfFocused || sectionHost?.armed == true) return@LaunchedEffect
            runCatching { pageFocus.requestFocus() }
            kotlinx.coroutines.delay(50)
        }
    }
    Box(
        modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                // The page's own keys only while it has focus itself, not while the section switcher drawn on it does.
                if (!selfFocused) return@onPreviewKeyEvent false
                val down = event.type == KeyEventType.KeyDown
                if (onNames) presses++
                // A title in use keeps its group the one shown.
                if (down) names?.use?.invoke()
                if (onNames && names != null && groupShown != null) when (event.key) {
                    Key.DirectionLeft -> { if (down) { if (names.tabs.first().id == groupShown.id) { if (reachMenu(event.key)) onNames = false } else stepGroup(-1) }; return@onPreviewKeyEvent true }
                    Key.DirectionRight -> { if (down) { if (names.tabs.last().id == groupShown.id) { if (reachMenu(event.key)) onNames = false } else stepGroup(1) }; return@onPreviewKeyEvent true }
                    Key.DirectionDown -> { if (down) onNames = false; return@onPreviewKeyEvent true }
                    // OK opens the group's or list's page as its press comes up; held, the group's own choices.
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (down && event.nativeKeyEvent.repeatCount == 0) longPressHandled = false
                        else if (down && !longPressHandled) { longPressHandled = true; names.hold?.invoke(groupShown) }
                        else if (!down) { if (!longPressHandled) { if (!names.open(groupShown)) onNames = false }; longPressHandled = false }
                        return@onPreviewKeyEvent true
                    }
                }
                when (event.key) {
                    // Past the first/last item: on to the menu if it's that way, else round to the other
                    // end (the row's "Infinite scroll"). Past the first/last row: the menu or stay.
                    Key.DirectionRight -> { if (down) { if (current < row.items.lastIndex) itemIndex[row.key] = current + 1 else if (!reachMenu(event.key) && showcase.infiniteScroll) itemIndex[row.key] = 0 }; true }
                    Key.DirectionLeft -> { if (down) { if (current > 0) itemIndex[row.key] = current - 1 else if (!reachMenu(event.key) && showcase.infiniteScroll) itemIndex[row.key] = row.items.lastIndex }; true }
                    // "Up/Down along the row": ▼▲ step titles first, and only past the last (first) one go on
                    // to the next row's first title (the previous row's last).
                    Key.DirectionDown -> {
                        if (down) when {
                            along && current < row.items.lastIndex -> itemIndex[row.key] = current + 1
                            rowIndex < shown.lastIndex -> { val next = shown[rowIndex + 1]; if (along) itemIndex[next.key] = 0; rowKey = next.key }
                            else -> reachMenu(event.key)
                        }
                        true
                    }
                    Key.DirectionUp -> {
                        // Held: straight to the first row (on long pages that's many presses).
                        if (down && event.nativeKeyEvent.repeatCount > 0) {
                            if (event.nativeKeyEvent.repeatCount == 1 && rowIndex > 0) rowKey = shown[0].key
                            return@onPreviewKeyEvent true
                        }
                        if (down) when {
                            !onNames && along && current > 0 -> itemIndex[row.key] = current - 1
                            !onNames && groupShown != null -> onNames = true
                            rowIndex > 0 -> { val previous = shown[rowIndex - 1]; if (along) itemIndex[previous.key] = previous.items.lastIndex.coerceAtLeast(0); rowKey = previous.key }
                            else -> if (reachMenu(event.key)) onNames = false
                        }
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        // A fresh press starts clean: a long press's release goes to the dialog it opened.
                        if (down && event.nativeKeyEvent.repeatCount == 0) longPressHandled = false
                        if (down && event.nativeKeyEvent.repeatCount > 0 && !longPressHandled) {
                            longPressHandled = true
                            // The Customize panel when the page's rows are known, else the row's dialog.
                            val customizeRow = { customize?.takeIf { pageRows != null }?.openRow(row, pageRows!!) ?: run { editing = row } }
                            if (together != null && together.shares(item)) together.hold(item) { customizeRow() }
                            else if (ownNames != null && (row.key == dev.raven.core.rows.ContinueAndNext.KEY || row.mixesNext)) ownNames.hold(item) { customizeRow() }
                            else customizeRow()
                        } else if (!down) {
                            if (!longPressHandled && together?.select(item) != true) open(item)
                            longPressHandled = false
                        }
                        true
                    }
                    Key.MediaPlay, Key.MediaPlayPause -> { if (!down && together?.select(item) != true) { if (item.playsNow && item.kind != dev.raven.core.model.ItemKind.OTHER) onPlay(item) else open(item) }; true }
                    else -> false
                }
            }
            .onFocusChanged { selfFocused = it.isFocused }
            .focusRequester(pageFocus)
            .focusable(),
    ) {
      androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.effects.LocalCardFx provides fx, dev.raven.tv.ui.components.LocalInProgressLabels provides dev.raven.core.rows.ContinueAndNext.marks(row, prefs)) {
        // Sparks over the whole picture, under the caption.
        Box(Modifier.fillMaxSize().then(Modifier.cardFx(item.cardId, click = false)))

        val pad = Modifier.padding(start = 58.dp + insets.start, end = 58.dp + insets.end)
        // Captioned as the screensaver is: the row and place as a small label, the title, a quiet line
        // or two, in a bottom corner that alternates side from one title to the next.
        val corner = dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvCaptionCorner
        val (capTop, capEnd) = corner.resolve(sideOf)
        // The picture (or the page's chosen background) and the theme over it, drawn by the menu; with a
        // title theme on, the title's cutout on the side the caption leaves free.
        dev.raven.tv.ui.effects.PageBackdropSlot(repository.backdropUrl(item), clean = true,
            cutout = repository.clearArtUrl(item), cutoutOwner = item.takeIf { it.kind in dev.raven.core.themes.TitleThemes.WITH_ART }?.let { dev.raven.core.themes.themeOwnerId(it) }, cutoutAtStart = capEnd)
        // Shaded only behind the words (the caption and the page's label, each by itself): the rest of
        // the picture is left as it is.
        // How tall the caption is while the names are over it: only ever taller, so they stay put as the titles change.
        var captionTall by remember(row.key, namesOpen) { androidx.compose.runtime.mutableIntStateOf(0) }
        val tall = with(androidx.compose.ui.platform.LocalDensity.current) { captionTall.toDp() }
        val capAt = when { corner.centred -> Alignment.BottomCenter; capTop && capEnd -> Alignment.TopEnd; capTop -> Alignment.TopStart; capEnd -> Alignment.BottomEnd; else -> Alignment.BottomStart }
        AnimatedContent(item to capAt, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "details", contentKey = { (it, at) -> it.cardId to at },
            modifier = Modifier.fillMaxSize()) { (it, at) ->
            Box(Modifier.fillMaxSize()) {
                // Which name is shown is said where the row's name is; the user's own needs the row's name too.
                val rowName = row.title.text()
                val name = when {
                    groupShown == null -> rowName
                    groupShown.id == dev.raven.core.partners.WatchlistTabs.OWN -> stringResource(R.string.full_art_row_of, rowName, groupShown.name.text())
                    else -> groupShown.name.text()
                }
                val elsewhere = names?.let { n -> dev.raven.core.partners.TogetherTabs.elsewhere(n.tabs, n.shown) }
                Column(
                    Modifier.align(at).then(pad)
                        .padding(top = if (capTop) insets.top + 84.dp + (if (namesOpen) dev.raven.tv.ui.partners.GroupNamesLine else 0.dp) else 0.dp, bottom = if (capTop) 0.dp else 56.dp + insets.bottom)
                        .then(if (namesOpen && !capTop) Modifier.heightIn(min = tall).onSizeChanged { size -> captionTall = maxOf(captionTall, size.height) } else Modifier),
                ) {
                    dev.raven.tv.ui.components.ArtCaption(
                        it, label = if (namesOpen) null else dev.raven.tv.ui.components.rowCaptionLabel(name, current + 1, row.items.size), end = capEnd,
                        logoUrl = dev.raven.tv.ui.components.captionLogo(repository, it, showcase.showLogo, captionSize), size = captionSize,
                        showDetails = showcase.showDetails, showRatings = showcase.showRatings, showOverview = showcase.showOverview,
                        inTogetherRow = row.key in dev.raven.core.partners.TogetherRow.ROW_KEYS, centred = corner.centred, labelStarted = true, alone = true,
                        // Only where Up does open the names (along a row, it steps back through the titles first).
                        more = names != null && !(along && current > 0),
                        note = elsewhere?.takeIf { !namesOpen }?.let { tab -> stringResource(R.string.full_art_elsewhere, tab.name.text(), tab.status.text()) },
                        modifier = Modifier.cardFx(it.cardId, spark = false),
                    )
                }
            }
        }
        // The names, only while one is being chosen: where the caption's label was. Not part of the caption, which fades from title to title.
        if (namesOpen && (capTop || captionTall > 0)) dev.raven.tv.ui.partners.GroupNamesOnArt(
            names!!, Modifier.align(capAt).then(pad).padding(top = if (capTop) insets.top + 84.dp else 0.dp, bottom = if (capTop) 0.dp else 56.dp + insets.bottom + tall + 8.dp),
        )

      }

        // Which row this is, on the side away from the menu.
        if (dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvRowMarker) {
            val menuRight = dev.raven.tv.ui.home.LocalMenuSide.current(Key.DirectionRight)
            dev.raven.tv.ui.components.RowMarker(
                rowIndex, shown.size,
                Modifier.align(if (menuRight) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(start = 18.dp + insets.start, end = 18.dp + insets.end),
            )
        }

        // Where you are (the page's name and section) and the way to another, small at the top left.
        header?.let { label ->
            val named = LocalSectionHost.current?.namedByBar == true
            Box(
                Modifier.align(Alignment.TopStart).padding(start = insets.start, top = insets.top)
                    .then(if (named || prefs.tvCaptionBox) Modifier else Modifier.wordsShade(dev.raven.tv.ui.theme.scrim())),
            ) { label() }
        }

    }

    editing?.let { r ->
        RowSettingsDialog(
            row = r,
            display = overrides[r.key] ?: r.defaultDisplay,
            onChange = { onSaveDisplay(r, it) },
            onDismiss = { editing = null },
            onEditPage = { editing = null; onEditPage() },
            fullArt = true,
        )
    }
}

/** Saves the position in each row ("row key" → item index) across navigation. */
private val PositionsSaver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.snapshots.SnapshotStateMap<String, Int>, ArrayList<String>>(
    save = { map -> ArrayList(map.map { (k, v) -> "$v:$k" }) },
    restore = { list -> mutableStateMapOf<String, Int>().apply { list.forEach { e -> e.substringBefore(':').toIntOrNull()?.let { put(e.substringAfter(':'), it) } } } },
)
