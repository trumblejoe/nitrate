package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.ui.zIndex
import dev.nitrate.core.pages.cardPicture
import dev.nitrate.core.pages.yearOf
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.aspectRatio
import dev.nitrate.core.model.ImageKind
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.lazy.LazyRow
import dev.nitrate.core.rows.RowStyle
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.core.rows.ArtworkFirst
import dev.nitrate.core.pages.facts
import dev.nitrate.core.pages.PageKeys
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.nitrate.android.viewmodel.RowsState
import dev.nitrate.android.viewmodel.RowsViewModel
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.mobile.platform.rememberArtworkColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.home_screen_details
import dev.nitrate.mobile.ui.res.home_screen_edit_home
import dev.nitrate.mobile.ui.res.home_screen_home
import dev.nitrate.mobile.ui.res.home_screen_ink
import dev.nitrate.mobile.ui.res.home_screen_ink_colour
import dev.nitrate.mobile.ui.res.home_screen_play
import dev.nitrate.mobile.ui.res.home_screen_resume
import dev.nitrate.mobile.ui.res.home_screen_search
import dev.nitrate.mobile.ui.res.home_screen_show_cards
import dev.nitrate.mobile.ui.res.home_screen_time_left
import dev.nitrate.mobile.ui.res.home_screen_titles_under
import dev.nitrate.mobile.ui.res.home_screen_watch
import dev.nitrate.mobile.ui.res.watch_groups_heading_many
import dev.nitrate.mobile.ui.res.watch_groups_heading_one
import org.jetbrains.compose.resources.stringResource

/** Home: the user's rows, artwork first, each styled from its own header. */
@Composable
fun HomeTab(actions: AppActions, modifier: Modifier = Modifier, onSearch: () -> Unit = {}) {
    val container = actions.container
    // Home's sections (core `PageSections`): Home, the pages pinned to it (shown here in place), then
    // the playlists pinned to it (their own page). Reached from "Home ⌄" at the top.
    val pinnedPlaylists = LocalDisplayPrefs.current.homePlaylists
    val sections = dev.nitrate.core.pages.PageSections.forHome(rememberCustomPages(actions), pinnedPlaylists)
    var sectionId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val section = dev.nitrate.core.pages.PageSections.showing(sections, sectionId) ?: sections.first()
    var choosing by remember { mutableStateOf(false) }
    val homeName = stringResource(Res.string.home_screen_home)
    val chooseSection: (String) -> Unit = { id ->
        val playlist = sections.firstOrNull { it.id == id }?.playlistId
        if (playlist != null) actions.nav.navigate(PlaylistRoute(playlist)) else sectionId = id.takeIf { it != dev.nitrate.core.pages.PageSection.HOME }
    }
    if (choosing) SectionSheet(homeName, sections, section.id, onChoose = chooseSection, onEdit = null, onDismiss = { choosing = false })
    // The wide rail shows them under Home instead of the sheet.
    ReportSections(sections, section.id, chooseSection)
    val railShown = LocalNavRail.current
    val homeTitle: @Composable () -> Unit = {
        SectionTitle(homeName, section.label.text().takeIf { !section.isHome }, onClick = if (railShown) null else ({ choosing = true }), modifier = Modifier.padding(horizontal = ScreenPadding - 4.dp), large = true)
    }
    // A pinned page: its rows in Home's place, Back to Home itself.
    section.customPageId?.let { pageId ->
        dev.nitrate.mobile.platform.PlatformBackHandler(enabled = true) { sectionId = null }
        androidx.compose.runtime.key(pageId) { HomePinnedPage(actions, pageId, section.label.text(), modifier, onSearch, homeTitle) }
        return
    }
    // Artwork first: rows the user hasn't styled show as showcases or artwork, not posters.
    val vm = viewModel(key = "home") { RowsViewModel(PageKeys.HOME, container.server::homeRows, container.displaySettings, container.server, container.serverChanges, ArtworkFirst::display, cache = container.dataCache, loadProgressSkipping = dev.nitrate.android.viewmodel.homeRowsLoader(container.server, container.displaySettings, container.playlists)) }
    val state by vm.state.collectAsStateWithLifecycle()
    // Continue Watching and Next Up as one row or two: the page is loaded again when that changes.
    val combineRows = dev.nitrate.mobile.ui.LocalDisplayPrefs.current.combineContinueNextUp
    var combineSeen by remember { mutableStateOf(combineRows) }
    LaunchedEffect(combineRows) { if (combineRows != combineSeen) { combineSeen = combineRows; vm.refresh() } }
    val overrides by vm.overrides.collectAsStateWithLifecycle()
    // The spinner shows for a pull, until that reload has finished (not for quiet background reloads).
    val reloading by vm.refreshing.collectAsStateWithLifecycle()
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(reloading) { if (!reloading) pulled = false }
    val refreshing = pulled && reloading
    var editing by remember { mutableStateOf(false) }
    if (editing) PageEditor(homeName, vm, actions, libraryId = null, onDone = { editing = false })

    // Refresh "Continue Watching" when coming back from the player or details.
    // Saved with the screen, so coming back (from the player) counts as coming back.
    var first by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        if (!first) vm.refresh()
        first = false
        onPauseOrDispose { }
    }

    TogetherHost(actions, togetherRowOn(actions)) {
    when (val s = state) {
        RowsState.Loading -> RowsPlaceholder(modifier.padding(top = 56.dp))
        is RowsState.Error -> ErrorMessage(s.message, vm::refresh, modifier)
        is RowsState.Loaded -> {
            // The page takes its colour from the first piece of artwork on it.
            val lead = s.rows.firstOrNull { it.items.isNotEmpty() && !it.key.endsWith("my_media") }?.items?.firstOrNull()
            val tint by rememberArtworkColor(lead?.let { actions.server.backdropUrl(it, 320) ?: actions.server.imageUrl(it) })
            val list = rememberLazyListState()
            PrefetchRows(list, s.rows, overrides, actions.server)

            // A wide window (tablet, desktop): the title to carry on with stands large on the left, the rows beside it.
            val window = dev.nitrate.mobile.platform.windowSizeDp()
            val heroItems = if (window.width >= HERO_WIDTH && window.width > window.height) heroTitles(s.rows) else emptyList()
            TintedBackdrop(tint, modifier) {
              Row(Modifier.fillMaxSize()) {
                if (heroItems.isNotEmpty()) HomeHero(heroItems, actions, Modifier.width((window.width * 0.3f).coerceIn(320.dp, 440.dp)).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight()) {
                PullToRefreshBox(isRefreshing = refreshing, onRefresh = { pulled = true; vm.refresh() }) {
                    // The list stops above the navigation and the bars over it (what's playing), so they never sit over
                    // a card; the backdrop still runs to the foot of the screen.
                    LazyColumn(state = list, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(28.dp), modifier = Modifier.fillMaxSize().padding(bottom = NavBarClearance).fadeFoot()) {
                        // Room for the wordmark bar.
                        item(key = "top") { Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars).height(56.dp)) }
                        if (sections.size > 1) item(key = "sections") { homeTitle() }
                        items(s.rows, key = { it.key }) { row ->
                            // Rows added or removed by a reload slide and fade rather than jump.
                            Box(Modifier.animateItem()) {
                                androidx.compose.runtime.CompositionLocalProvider(LocalPagePanel provides remember(vm) { PagePanel(homeName, vm, null) }, LocalTitleThemePage provides PageKeys.HOME) {
                                    CinematicRow(row, overrides[row.key] ?: row.defaultDisplay, actions, onDisplay = { vm.save(row, it) })
                                }
                            }
                        }
                        item(key = "edit") {
                            Box(Modifier.fillMaxWidth(), Alignment.Center) { PillButton(stringResource(Res.string.home_screen_edit_home), Icons.Default.Edit, primary = false, onClick = { editing = true }) }
                        }
                    }
                }
                // Wordmark and search; a scrim fades in once the page scrolls under them.
                val scrolled = list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 40
                val scrim by androidx.compose.animation.core.animateFloatAsState(if (scrolled) 0.92f else 0f, label = "scrim")
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background.copy(alpha = scrim)).windowInsetsPadding(WindowInsets.statusBars)
                        .padding(start = ScreenPadding, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The rail has the wordmark on a wide window.
                    if (LocalNavRail.current) Spacer(Modifier.weight(1f)) else Wordmark(Modifier.weight(1f))
                    IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, stringResource(Res.string.home_screen_edit_home), tint = onPage()) }
                    IconButton(onClick = onSearch) { Icon(Icons.Default.Search, stringResource(Res.string.home_screen_search), tint = onPage()) }
                    YouButton(actions)
                }
                }
              }
            }
        }
    }
    }
}

/** How wide a window must be before Home sets a title beside its rows. */
private val HERO_WIDTH = 1000.dp

/** The rows the hero draws from, in this order: what's under way, then what's next. */
private val HERO_ROWS = listOf(dev.nitrate.core.rows.ContinueAndNext.KEY, "home/continue_watching", "home/next_up")

/** The titles to carry on with (each once, up to eight) and the row each came from. */
private fun heroTitles(rows: List<MediaRow>): List<Pair<MediaItem, MediaRow>> =
    HERO_ROWS.mapNotNull { key -> rows.firstOrNull { it.key == key } }
        .flatMap { row -> row.items.filter { it.isPlayable }.map { it to row } }
        .distinctBy { it.first.id }
        .take(8)

/**
 * Home's hero on a wide window: the title to carry on with, its artwork filling a third of the screen, with its name
 * and Resume or Play. Swiped for the next one; its row's name sits at the top, in capitals as on the TV.
 */
@Composable
private fun HomeHero(titles: List<Pair<MediaItem, MediaRow>>, actions: AppActions, modifier: Modifier) {
    val server = actions.server
    val prefs = LocalDisplayPrefs.current
    val items = spoilerSafe(titles.map { it.first })
    val pager = androidx.compose.foundation.pager.rememberPagerState { items.size }
    // Words read here, not inside a page: a page is built while the pager measures, where waiting for a string's
    // first load on the desktop could hold the window's thread for good.
    val resume = stringResource(Res.string.home_screen_resume)
    val play = stringResource(Res.string.home_screen_play)
    // Its right edge melts into the page's colour rather than ending on a line beside the rows.
    Box(modifier.fadeEnd()) { AlwaysDark { Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize(), key = { items[it].id }) { page ->
            val item = items[page]
            val sharedKey = "hero-${item.id}"
            // Touch and the mouse only: arrows (keyboard, the phone remote) pass it by for the rows, which hold the same
            // titles first; a focused page pulled the pager along without end.
            Box(Modifier.fillMaxSize().focusProperties { canFocus = false }.cardPress(actions, item) { actions.open(item, sharedKey) }) {
                AsyncImage(
                    server.fullShowcaseImage(item, portrait = true), contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().sharedArtwork(sharedKey).spoilerBlur(item),
                )
                // Shaded only where words sit: the row's name at the top, the title and buttons at the foot.
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to scrim(0.55f), 0.16f to Color.Transparent, 0.5f to Color.Transparent, 1f to scrim(0.95f))))
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, bottom = NavBarClearance + 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    var logoFailed by remember(item.id) { mutableStateOf(false) }
                    val logo = server.logoUrl(item)?.takeIf { prefs.logos && !logoFailed }
                    if (logo != null) {
                        AsyncImage(logo, item.displayTitle, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                            onSuccess = { if (unreadableLogo(it)) logoFailed = true }, onError = { logoFailed = true },
                            modifier = Modifier.widthIn(max = 260.dp).heightIn(max = 88.dp))
                    } else {
                        Text(item.displayTitle, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    item.episodeLabel?.let { Text(it, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    PillButton(
                        if (item.user.positionMs > 0) resume else play,
                        Icons.Default.PlayArrow, primary = true, onClick = { actions.playOrOpen(item) },
                        modifier = Modifier.padding(top = 4.dp).focusProperties { canFocus = false },
                    )
                }
            }
        }
        Text(
            titles[pager.currentPage.coerceIn(0, titles.lastIndex)].second.title.text().uppercase(),
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.statusBars).padding(start = ScreenPadding, top = 18.dp),
        )
        // Which one this is, as dots, when there's more than one.
        if (items.size > 1) Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = NavBarClearance - 8.dp).clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(items.size) { i ->
                Box(Modifier.size(if (i == pager.currentPage) 8.dp else 6.dp).background(Color.White.copy(alpha = if (i == pager.currentPage) 0.95f else 0.4f), androidx.compose.foundation.shape.CircleShape))
            }
        }
    } } }
}

/** A page pinned to Home, shown as one of Home's sections: its rows under the wordmark and "Home ⌄". */
@Composable
private fun HomePinnedPage(actions: AppActions, pageId: String, title: String, modifier: Modifier, onSearch: () -> Unit, homeTitle: @Composable () -> Unit) {
    TintedBackdrop(null, modifier) {
        SectionRows(
            actions, "custom-$pageId", PageKeys.custom(pageId), title, null, loadBuiltIn = { emptyList() }, loadProgress = null,
            contentPadding = PaddingValues(bottom = 24.dp),
            listModifier = Modifier.padding(bottom = NavBarClearance).fadeFoot(),
            top = {
                Column {
                    Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars).height(56.dp))
                    homeTitle()
                }
            },
        )
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = ScreenPadding, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (LocalNavRail.current) Spacer(Modifier.weight(1f)) else Wordmark(Modifier.weight(1f))
            IconButton(onClick = onSearch) { Icon(Icons.Default.Search, stringResource(Res.string.home_screen_search), tint = onPage()) }
        }
    }
}

/** NITRATE, letter-spaced, with an accent dot. */
@Composable
fun Wordmark(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("NITRATE", color = onPage(), fontWeight = FontWeight.Black, letterSpacing = 4.sp, style = MaterialTheme.typography.titleMedium)
        Box(Modifier.padding(start = 4.dp).size(6.dp).clip(CircleShape).background(accentColor()))
    }
}

/** A big rounded button: accent-filled when [primary], glass otherwise. */
@Composable
fun PillButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, primary: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = accentColor()
    // The rest in dark glass, never see-through (docs/design.md).
    val bg = if (primary) accent else dev.nitrate.showviews.look.LookColours.ButtonGlass
    val fg = if (primary) contentOn(accent) else Color.White
    Row(
        modifier.clip(pillShape()).background(bg).pressable(onClick).padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, color = fg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * A row as posters, artwork (wide pictures; with its cards hidden, one title at a time filling the
 * screen) or one of the art styles, per the row's [display]. With [onDisplay], the header offers the choice.
 */
/** The line saying where the user stands on a shared title, for whichever card style a row draws (null: none). */
val LocalCardLine = androidx.compose.runtime.staticCompositionLocalOf<(MediaItem) -> dev.nitrate.core.words.Words?> { { null } }

@Composable
fun CinematicRow(row: MediaRow, shownAs: RowDisplay, rowActions: AppActions, onDisplay: ((RowDisplay) -> Unit)? = null) {
    // Every row style shows titles spoiler-safe (named "Episode 5", blurred, no description).
    @Suppress("NAME_SHADOWING") val row = spoilerSafeRows(listOf(row)).first()
    // What's watched together sits in Continue Watching: invites answer a tap themselves, a long press
    // on a shared title offers its choices, and those cards say whose turn it is. Others are as anywhere.
    val cards = if (row.key in dev.nitrate.core.partners.TogetherRow.ROW_KEYS) LocalTogetherCards.current else null
    // Watch groups switched off on this device: its row isn't shown (its cards would open nothing that works).
    if (row.key in dev.nitrate.core.partners.TogetherRow.ROW_KEYS && cards == null) return
    val actions = if (cards != null) rowActions.withCards(cards) else rowActions
    val partnersInfo by rowActions.container.partners.collectAsState()
    val standings by rowActions.container.groupStandings.collectAsState()
    // A group's card in another row (half-watched with the group, Watching together hidden) says so too.
    fun line(item: dev.nitrate.core.model.MediaItem) = if ((cards == null || !cards.shares(item)) && item.watchGroupId == null) null else dev.nitrate.core.partners.TogetherRow.line(item, partnersInfo, standings)?.short
    // Retired styles show as what replaced them (Showcase as Artwork, Full Showcase with the cards hidden).
    val display = shownAs.normalized()
    // Poster and Artwork rows: the next cards' pictures load before they scroll in (the other styles do their own).
    val cardState = rememberLazyListState()
    if (display.style == RowStyle.POSTER || display.style == RowStyle.WIDE) {
        val cardPrefs = LocalDisplayPrefs.current
        PrefetchAlongRow(cardState, row.items) { listOf(actions.server.rowCardImage(cardPrefs.cardPicture(it), display)) }
    }
    // Every style says where the user stands on a shared title (the Watching together row's cards), not just Poster and Artwork.
    // A keyboard's [ ] over this row: its previous or next look (as the TV's ⏪ ⏩ on a row).
    val keys = with(RowStyleKeys) { Modifier.hovered(display, onDisplay) }
    androidx.compose.runtime.CompositionLocalProvider(LocalCardLine provides ::line) {
        // Cards hidden: the whole screen, with its own header over the artwork.
        if (display.cardsHidden) {
            Box(keys) { FullShowcaseRow(row, display, actions, onDisplay) }
            return@CompositionLocalProvider
        }
        Column(keys) {
            // Above the row it heads: the film strip is tilted and runs past its own bounds, over the
            // header's right end, where it hid (and took the clicks of) the row's style and Customize.
            Box(Modifier.zIndex(1f)) {
                SectionHeader(row.title.text()) {
                    // Watching together: the way to the groups' pages (a card's long press is only a shortcut).
                    if (cards != null) WatchGroupsLink(rowActions)
                    if (onDisplay != null) RowStylePicker(row, display, onDisplay, actions)
                }
            }
            when (display.style) {
                RowStyle.FILM_STRIP -> FilmStripRow(row, actions)
                RowStyle.LIGHTNING -> LightningRow(row, actions)
                RowStyle.CRESSIDA -> CressidaRow(row, actions, display)
                RowStyle.WIDE -> LazyRow(state = cardState, contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(row.items, key = { i, it -> "$i:${it.id}" }) { _, item ->
                        val key = "${row.key}-${item.id}"
                        MediaCard(
                            item = item,
                            imageUrl = actions.server.cardImage(LocalDisplayPrefs.current.cardPicture(item), CardShape.WIDE),
                            shape = CardShape.WIDE,
                            width = 272.dp,
                            title = item.displayTitle.takeIf { display.showTitles },
                            subtitle = line(item)?.text() ?: listOfNotNull(dev.nitrate.core.model.AirDates.status(item, dev.nitrate.android.nowMs())?.text() ?: item.episodeLabel ?: LocalDisplayPrefs.current.yearOf(item), timeLeft(item)).joinToString(" · ").takeIf { display.showTitles },
                            sharedKey = key,
                            onClick = { actions.open(item, key) },
                            onLongClick = cards?.takeIf { it.shares(item) }?.let { c -> { c.hold(item) } },
                            onPlay = actions.cardPlay(item),
                        )
                    }
                }
                else -> LazyRow(state = cardState, contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(row.items, key = { i, it -> "$i:${it.id}" }) { _, item ->
                        val key = "${row.key}-${item.id}"
                        MediaCard(
                            item = item,
                            imageUrl = actions.server.cardImage(LocalDisplayPrefs.current.cardPicture(item), CardShape.POSTER),
                            shape = CardShape.POSTER,
                            width = 128.dp,
                            title = item.name.takeIf { display.showTitles },
                            subtitle = line(item)?.text() ?: LocalDisplayPrefs.current.yearOf(item).takeIf { display.showTitles },
                            sharedKey = key,
                            onClick = { actions.open(item, key) },
                            onLongClick = cards?.takeIf { it.shares(item) }?.let { c -> { c.hold(item) } },
                            onPlay = actions.cardPlay(item),
                        )
                    }
                }
            }
        }
    }
}

/** The row's look, changed in place: its style, cards shown or hidden (Artwork), and titles. */
@Composable
private fun RowStylePicker(row: MediaRow, display: RowDisplay, onDisplay: (RowDisplay) -> Unit, actions: AppActions) {
    // On a page of rows: Customize (this row and this page) in a sheet; elsewhere the quick menu.
    val panel = LocalPagePanel.current
    if (panel != null) {
        var customizing by remember { mutableStateOf(false) }
        Text(
            display.styleLabel.text(),
            style = MaterialTheme.typography.labelLarge,
            color = accentColor(),
            modifier = Modifier.clip(pillShape()).pressable({ customizing = true }).padding(horizontal = 10.dp, vertical = 6.dp),
        )
        if (customizing) CustomizeSheet(row, panel, actions, onDismiss = { customizing = false })
        return
    }
    var open by remember { mutableStateOf(false) }
    var colouring by remember { mutableStateOf(false) }
    if (colouring) InkColourDialog(display, onSave = { onDisplay(it); colouring = false }, onDismiss = { colouring = false })
    Box {
        Text(
            display.styleLabel.text(),
            style = MaterialTheme.typography.labelLarge,
            color = accentColor(),
            modifier = Modifier.clip(pillShape()).pressable({ open = true }).padding(horizontal = 10.dp, vertical = 6.dp),
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            RowStyle.choices.forEach { style ->
                DropdownMenuItem(
                    text = { Text(style.label.text()) },
                    trailingIcon = { if (style == display.style) Icon(Icons.Default.Check, null) },
                    onClick = { onDisplay(display.copy(style = style, cards = true)); open = false },
                )
            }
            if (display.style == RowStyle.WIDE) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.home_screen_show_cards)) },
                    trailingIcon = { if (display.cards) Icon(Icons.Default.Check, null) },
                    onClick = { onDisplay(display.copy(cards = !display.cards)); open = false },
                )
            }
            if (display.style == RowStyle.CRESSIDA) {
                HorizontalDivider()
                Text(stringResource(Res.string.home_screen_ink), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                dev.nitrate.core.rows.CressidaInk.entries.forEach { ink ->
                    DropdownMenuItem(
                        text = { Text(ink.label.text()) },
                        trailingIcon = { if (ink == display.ink) Icon(Icons.Default.Check, null) },
                        onClick = { onDisplay(display.copy(ink = ink)); open = false },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.home_screen_ink_colour, display.inkColourLabel())) },
                    onClick = { colouring = true; open = false },
                )
            }
            if (display.style == RowStyle.POSTER || (display.style == RowStyle.WIDE && display.cards)) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.home_screen_titles_under)) },
                    trailingIcon = { if (display.showTitles) Icon(Icons.Default.Check, null) },
                    onClick = { onDisplay(display.copy(showTitles = !display.showTitles)); open = false },
                )
            }
        }
    }
}

/**
 * Artwork with its cards hidden: the row fills the screen, one title at a time with its artwork as the whole
 * background (the poster upright, the backdrop sideways); swipe sideways through the titles and
 * scroll on to the next row. The row's name and style choice sit over the artwork.
 */
/** Beside the Watching together heading, with any groups: "Group page" (one) or "Group pages" ([openWatchGroups]). */
@Composable
private fun WatchGroupsLink(actions: AppActions) {
    val info by actions.container.partners.collectAsState()
    val count = info?.groups.orEmpty().size
    if (count == 0) return
    androidx.compose.material3.TextButton(onClick = { openWatchGroups(actions) }) {
        Text(if (count == 1) stringResource(Res.string.watch_groups_heading_one) else stringResource(Res.string.watch_groups_heading_many))
    }
}

@Composable
private fun FullShowcaseRow(row: MediaRow, display: RowDisplay, actions: AppActions, onDisplay: ((RowDisplay) -> Unit)?) {
    if (row.items.isEmpty()) return
    val server = actions.server
    val window = dev.nitrate.mobile.platform.windowSizeDp()
    val portrait = window.height >= window.width
    val pager = androidx.compose.foundation.pager.rememberPagerState { row.items.size }
    // The next titles' backgrounds (and logos) load before they're swiped in.
    val context = coil3.compose.LocalPlatformContext.current
    LaunchedEffect(pager.currentPage, row.items, portrait) {
        ImagePrefetch.enqueue(context, row.items.drop(pager.currentPage + 1).take(2).flatMap { listOf(server.fullShowcaseImage(it, portrait), server.logoUrl(it)) })
    }
    // Over the pictures: the dark look whatever the app's (its words and buttons sit on the artwork's fade).
    AlwaysDark { Box(Modifier.fillMaxWidth().height(window.height)) {
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize(), key = { "$it:${row.items[it].id}" }) { page ->
            FullShowcasePage(row.items[page], "${row.key}-${row.items[page].id}", display, actions, portrait)
        }
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars).padding(horizontal = ScreenPadding, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(row.title.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
            if (row.key in dev.nitrate.core.partners.TogetherRow.ROW_KEYS) WatchGroupsLink(actions)
            if (onDisplay != null) RowStylePicker(row, display, onDisplay, actions)
        }
        Text(
            "${pager.currentPage + 1} / ${row.items.size}",
            style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.75f),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = ScreenPadding, bottom = 104.dp),
        )
    } }
}

@Composable
private fun FullShowcasePage(item: MediaItem, sharedKey: String, display: RowDisplay, actions: AppActions, portrait: Boolean) {
    val server = actions.server
    val prefs = LocalDisplayPrefs.current
    val options = display.showcase
    Box(Modifier.fillMaxSize().background(scrim()).cardPress(actions, item) { actions.open(item, sharedKey) }) {
        AsyncImage(
            server.fullShowcaseImage(item, portrait),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().sharedArtwork(sharedKey).spoilerBlur(item),
        )
        // Dark at the top for the row's name, and deep at the bottom for the title and buttons.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to scrim(0.60f), 0.18f to Color.Transparent, 0.45f to Color.Transparent, 1f to scrim(0.95f))))
        // Title theme (on for this page): the title's own cutout standing in the picture, above its name and buttons.
        val page = LocalTitleThemePage.current
        val cutout = if (page != null && dev.nitrate.core.themes.TitleThemes.on(prefs, page) && item.kind in dev.nitrate.core.themes.TitleThemes.WITH_ART) {
            server.clearArtUrl(item)
        } else null
        if (cutout != null) {
            val tint by rememberArtworkColor(server.fullShowcaseImage(item, portrait))
            val treatment = dev.nitrate.showviews.look.rememberTitleTreatment(actions.container.titleThemes, dev.nitrate.core.themes.themeOwnerId(item), item.id)
            dev.nitrate.showviews.look.TitleCutout(
                cutout, tint,
                Modifier.align(Alignment.TopEnd).fillMaxWidth(if (portrait) 0.9f else 0.5f).fillMaxHeight(if (portrait) 0.58f else 0.8f).padding(top = 72.dp, end = 8.dp),
                treatment = treatment, rim = 4.dp, still = dev.nitrate.core.themes.TitleThemes.still(prefs),
            )
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            var logoFailed by remember(item.id) { mutableStateOf(false) }
            val logo = server.logoUrl(item)?.takeIf { prefs.logos && options.showLogo && !logoFailed }
            if (logo != null) {
                AsyncImage(logo, item.displayTitle, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                    onSuccess = { if (unreadableLogo(it)) logoFailed = true }, onError = { logoFailed = true },
                    modifier = Modifier.widthIn(max = 280.dp).heightIn(max = 96.dp))
            } else {
                Text(item.displayTitle, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            item.episodeLabel?.let { Text(it, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.titleSmall) }
            LocalCardLine.current(item)?.let { Text(it.text(), color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
            if (options.showDetails) {
                val facts = factsOf(item, ratings = options.showRatings)
                if (facts.isNotEmpty()) Text(facts.take(5).joinToString("  ·  "), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (options.showOverview) {
                plotOf(item)?.let { Text(it, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                PillButton(if (item.kind == ItemKind.SERIES) stringResource(Res.string.home_screen_watch) else if (item.user.positionMs > 0) stringResource(Res.string.home_screen_resume) else stringResource(Res.string.home_screen_play), Icons.Default.PlayArrow, primary = true, onClick = { actions.playOrOpen(item) })
                PillButton(stringResource(Res.string.home_screen_details), null, primary = false, onClick = { actions.open(item, sharedKey) })
            }
        }
    }
}

/** "18m left" for something part-watched. */
@Composable
fun timeLeft(item: MediaItem): String? {
    val runtime = item.runtimeMs ?: return null
    val pct = item.user.playedPercentage ?: return null
    if (pct <= 0 || item.user.played) return null
    val left = (runtime * (1 - pct / 100)).toLong()
    return if (left > 60_000) stringResource(Res.string.home_screen_time_left, formatRuntime(left).text()) else null
}

/** The page a row is on, for title themes (on or off per page): Home, libraries and your own pages provide it. */
val LocalTitleThemePage = androidx.compose.runtime.compositionLocalOf<String?> { null }

/** A list's last few dp fading out, so it ends softly above the bars under it rather than on a hard line. */
internal fun Modifier.fadeFoot(height: androidx.compose.ui.unit.Dp = 28.dp): Modifier =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val foot = height.toPx()
            drawRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - foot, endY = size.height),
                topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - foot),
                size = androidx.compose.ui.geometry.Size(size.width, foot),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }

/** The last few dp on the right fading out, so a picture meets what's beside it softly. */
private fun Modifier.fadeEnd(width: androidx.compose.ui.unit.Dp = 56.dp): Modifier =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val edge = width.toPx()
            drawRect(
                androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = size.width - edge, endX = size.width),
                topLeft = androidx.compose.ui.geometry.Offset(size.width - edge, 0f),
                size = androidx.compose.ui.geometry.Size(edge, size.height),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }
