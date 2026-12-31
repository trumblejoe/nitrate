package dev.raven.tv.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.raven.tv.ui.theme.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import dev.raven.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.raven.android.storage.DisplaySettingsStore
import dev.raven.android.viewmodel.BrowseViewModel
import dev.raven.core.MediaServer
import dev.raven.core.model.ImageKind
import dev.raven.core.model.MediaItem
import dev.raven.core.pages.Browse
import dev.raven.core.pages.BrowseOptions
import dev.raven.core.pages.BrowseView
import dev.raven.core.pages.QuerySort
import dev.raven.core.pages.ResolutionFilter
import dev.raven.core.pages.WatchFilter
import dev.raven.core.pages.facts
import dev.raven.tv.R
import dev.raven.tv.ui.components.LocalDisplayPrefs
import dev.raven.tv.ui.components.MediaCard
import kotlinx.coroutines.launch

/**
 * A fixed list of titles in one of the grid views (posters, artwork or list) the way the All tab
 * shows them, so every library tab looks alike: the page theme with the focused title's picture
 * behind, Home's cards, and laid out with details and artwork (the page's [dev.raven.core.pages.DisplayPrefs.tvGridDetails])
 * the focused title's details held under [bar], else posters first: one line about the focused title and the posters. [columns] is the user's count, null for Automatic (WholeRows).
 * [bar] is the bar above the grid (the page's label and any buttons at its end); [upTo] is where ▲
 * from the first row goes (the bar's first button), else ▲ leaves the page for the menu.
 */
private val PagePadding = 58.dp

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TitleGrid(
    items: List<MediaItem>?,
    view: BrowseView,
    chosenColumns: Int?,
    repository: MediaServer,
    label: String,
    bar: @Composable () -> Unit,
    upTo: FocusRequester?,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    music: Boolean = false,
    empty: String = stringResource(R.string.title_grid_empty),
    /** This section's layout, details and artwork or posters first; null: the Default Layout's. */
    gridDetails: Boolean? = null,
) {
    val prefs = LocalDisplayPrefs.current
    val steady = view == BrowseView.STEADY
    val wordsEnd = dev.raven.core.pages.Steady.listWordsEnd(prefs)
    val details = !steady && (gridDetails ?: prefs.tvGridDetails)
    var columns by remember { androidx.compose.runtime.mutableIntStateOf(chosenColumns ?: view.defaultColumns(music)) }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val steps = rememberGridSteps(grid, scope) { i -> items?.getOrNull(i)?.id }
    var focusedIndex by remember { mutableStateOf(-1) }
    // Kept with the page: Back from a title's details page comes back to it (GridReturn).
    var lastFocused by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(-1) }
    // Spoiler-safe as every screen shows titles (an unseen episode "Episode 5", blurred).
    val list = dev.raven.tv.ui.partners.spoilerSafe(items.orEmpty())
    val leading = 0
    // ▼ from the bar: into the grid at the title last used, else the first in sight.
    val gridEntry = remember { FocusRequester() }
    val count by androidx.compose.runtime.rememberUpdatedState(list.size)
    val entryIndex by remember(leading) {
        androidx.compose.runtime.derivedStateOf {
            val inSight = grid.layoutInfo.visibleItemsInfo.map { it.index - leading }.filter { it >= 0 && it < count }
            if (lastFocused in inSight) lastFocused else inSight.firstOrNull() ?: 0
        }
    }
    GridReturn(grid, leading, lastFocused, { focusedIndex }, { count }, {}, gridEntry)
    val wrappedBar: @Composable () -> Unit = {
        // ▼ anywhere on the bar (a tab or a button): into the grid (taken as a key: the tabs keep their own ▼).
        Box(Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (e.key == Key.DirectionDown && list.isNotEmpty()) {
                if (e.type == KeyEventType.KeyDown) runCatching { gridEntry.requestFocus() }.getOrDefault(false) else true
            } else false
        }) { bar() }
    }
    val shownIndex = when { focusedIndex >= 0 -> focusedIndex; lastFocused >= 0 -> lastFocused; else -> 0 }
    val shown = list.getOrNull(shownIndex)
    val backdropUrl = shown?.let { repository.backdropUrl(it) }
    Box(Modifier.fillMaxSize()) {
        dev.raven.tv.ui.effects.PageBackdropSlot(backdropUrl, clean = true,
            cutout = shown?.takeIf { details }?.let(repository::clearArtUrl), cutoutOwner = shown?.takeIf { it.kind in dev.raven.core.themes.TitleThemes.WITH_ART }?.let { dev.raven.core.themes.themeOwnerId(it) },
            cutoutBottom = dev.raven.tv.ui.effects.GridCutoutBottom, plain = !details, shelf = if (steady) null else dev.raven.tv.ui.effects.gridShelf(details))
        val backdropChoice = dev.raven.tv.ui.pages.LocalLayoutPage.current?.let { dev.raven.core.pages.Atmosphere.backdrop(prefs, it) } ?: dev.raven.core.effects.PageBackdrop.ARTWORK.takeIf { details }
        val wholeArtwork = backdropChoice?.kind == dev.raven.core.effects.PageBackdrop.Kind.ARTWORK && backdropUrl != null
        if (wholeArtwork) GridShade(details)
        if (steady && !wholeArtwork) SteadyCorner(backdropUrl, wordsEnd)
        // Steady: the words and artwork down one side, the page's name over them, the posters beside.
        val side: @Composable () -> Unit = {
            SteadySide(repository, shown, if (shown != null) dev.raven.tv.ui.components.rowCaptionLabel(label, shownIndex + 1, list.size) else label, wordsEnd, header = wrappedBar, buttons = {})
        }
        val clockRoom = dev.raven.tv.ui.components.LocalClockRoom.current
        androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
        if (steady && !wordsEnd) side()
        Column(Modifier.weight(1f).fillMaxHeight().then(
            if (steady) Modifier.padding(
                top = if (clockRoom > 0.dp && !wordsEnd) SteadyClockRoom else SteadyPostersFoot, bottom = SteadyPostersFoot,
                start = if (wordsEnd) PagePadding - SteadyPostersSide else 0.dp, end = if (wordsEnd) 0.dp else PagePadding - SteadyPostersSide,
            ) else Modifier,
        ).onPreviewKeyEvent { e ->
            when {
                // ▲ from the first row: to the bar's buttons (scrolled back into sight first), not whichever tab is above.
                upTo != null && e.key == Key.DirectionUp && e.type == KeyEventType.KeyDown && focusedIndex in 0 until columns -> {
                    if (e.nativeKeyEvent.repeatCount == 0) scope.launch {
                        repeat(10) { if (runCatching { upTo.requestFocus() }.getOrDefault(false)) return@launch; kotlinx.coroutines.delay(32) }
                    }
                    true
                }
                // ▼ on the last line: stay put.
                e.key == Key.DirectionDown && e.type == KeyEventType.KeyDown && focusedIndex >= 0 && focusedIndex / columns == (list.size - 1) / columns -> true
                // ▲ ▼ among the titles: one row in the same column (GridSteps), never the next row's first.
                (e.key == Key.DirectionDown || e.key == Key.DirectionUp) && e.type == KeyEventType.KeyDown && focusedIndex >= 0 ->
                    steps.move(focusedIndex, if (e.key == Key.DirectionDown) 1 else -1, columns, list.size)
                else -> false
            }
        }) {
            if (!steady) wrappedBar()
            if (details) {
                val tall = prefs.tvCaptionSize == dev.raven.core.pages.CaptionSize.NORMAL
                Box(Modifier.fillMaxWidth().height(if (tall) 156.dp else 112.dp).padding(start = PagePadding, end = PagePadding, bottom = 10.dp), contentAlignment = Alignment.BottomStart) {
                    if (shown != null) dev.raven.tv.ui.components.ArtCaption(
                        shown, label = null, end = false,
                        logoUrl = dev.raven.tv.ui.components.captionLogo(repository, shown),
                    )
                }
            } else if (view == BrowseView.GRID && !music) FocusedTitleLine(shown, PagePadding)
            val aspect = if (view == BrowseView.LIST) null else if (music) 1f else if (view == BrowseView.ARTWORK) 16f / 9f else 2f / 3f
            WholeRows(
                grid, prefs.tvCardSpacing.dp, chosenColumns, view.defaultColumns(music), aspect, if (steady) SteadyPostersSide else PagePadding,
                peek = if (details || steady) 0.dp else NextRowPeek,
                autoRows = if (view == BrowseView.GRID && !details) 2 else null, choices = view.columnChoices,
                onColumns = { columns = it },
            ) { spacing, gridSize, side, gridColumns, foot, across ->
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    state = grid,
                    contentPadding = PaddingValues(start = side, end = side, top = spacing, bottom = foot),
                    horizontalArrangement = Arrangement.spacedBy(across),
                    verticalArrangement = Arrangement.spacedBy(spacing),
                    modifier = gridSize,
                ) {
                    when {
                        items == null -> item(span = { GridItemSpan(maxLineSpan) }) { dev.raven.tv.ui.components.GridPlaceholder() }
                        list.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) { Text(empty, style = MaterialTheme.typography.titleMedium) }
                        else -> items(list.size, key = { list[it].id }) { i ->
                            val item = list[i]
                            val focus = (if (i == entryIndex) Modifier.focusRequester(gridEntry) else Modifier)
                                .focusRequester(steps.at(i))
                                .onFocusChanged { if (it.hasFocus) { focusedIndex = i; lastFocused = i } else if (focusedIndex == i) focusedIndex = -1 }
                            if (view == BrowseView.LIST) ListCard(repository, item, focus) { onOpen(item) }
                            else {
                                val artwork = view == BrowseView.ARTWORK && !music
                                // As the All tab: posters bare under the line or details; artwork and album covers with their words.
                                val words = artwork || (music && !steady)
                                MediaCard(
                                    item = item,
                                    title = item.displayTitle.takeIf { words },
                                    imageUrl = if (artwork) repository.imageUrl(item, ImageKind.THUMB, 360) ?: repository.backdropUrl(item, 640) else repository.imageUrl(item, ImageKind.PRIMARY, 360),
                                    width = null,
                                    aspectRatio = if (music) 1f else if (artwork) 16f / 9f else 2f / 3f,
                                    subtitle = (if (music) item.albumArtist else item.productionYear?.takeIf { prefs.year }?.toString()).takeIf { words },
                                    titleOnFocus = !words,
                                    onClick = { onOpen(item) },
                                    onPlay = { if (item.isPlayable) onPlay(item) else onOpen(item) },
                                    modifier = focus,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (steady && wordsEnd) side()
        }
    }
}
