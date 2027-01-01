package dev.raven.mobile.ui

import dev.raven.android.words.text
import androidx.compose.ui.zIndex
import dev.raven.core.pages.cardPicture
import dev.raven.core.pages.yearOf
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.aspectRatio
import dev.raven.core.model.ImageKind
import androidx.compose.foundation.lazy.LazyRow
import dev.raven.core.rows.RowStyle
import dev.raven.core.rows.RowDisplay
import dev.raven.core.pages.facts
import dev.raven.core.pages.PageKeys
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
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
import dev.raven.android.viewmodel.RowsState
import dev.raven.android.viewmodel.RowsViewModel
import dev.raven.core.MediaServer
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.formatRuntime
import dev.raven.core.rows.MediaRow
import dev.raven.mobile.platform.rememberArtworkColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.home_screen_details
import dev.raven.mobile.ui.res.home_screen_home
import dev.raven.mobile.ui.res.home_screen_play
import dev.raven.mobile.ui.res.home_screen_resume
import dev.raven.mobile.ui.res.home_screen_customize_row
import dev.raven.mobile.ui.res.home_screen_search
import dev.raven.mobile.ui.res.home_screen_see_all
import dev.raven.mobile.ui.res.home_screen_see_all_of
import dev.raven.mobile.ui.res.library_screens_customize
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import dev.raven.mobile.ui.res.home_screen_time_left
import dev.raven.mobile.ui.res.home_screen_watch
import dev.raven.mobile.ui.res.watch_groups_heading_many
import dev.raven.mobile.ui.res.watch_groups_heading_one
import org.jetbrains.compose.resources.stringResource

/** Home: the title to carry on with, then the user's rows (or the rows alone, in large artwork: `MobileHome`), arranged from the bar's Customize. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomeTab(actions: AppActions, modifier: Modifier = Modifier, onSearch: () -> Unit = {}) {
    val container = actions.container
    // Home's sections (core `PageSections`): Home, the pages pinned to it (shown here in place), then
    // the playlists pinned to it (their own page). Reached from "Home ⌄" at the top.
    val pinnedPlaylists = LocalDisplayPrefs.current.homePlaylists
    val sections = dev.raven.core.pages.PageSections.forHome(rememberCustomPages(actions), pinnedPlaylists)
    var sectionId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val section = dev.raven.core.pages.PageSections.showing(sections, sectionId) ?: sections.first()
    var choosing by remember { mutableStateOf(false) }
    val homeName = stringResource(Res.string.home_screen_home)
    val chooseSection: (String) -> Unit = { id ->
        val playlist = sections.firstOrNull { it.id == id }?.playlistId
        if (playlist != null) actions.nav.navigate(PlaylistRoute(playlist)) else sectionId = id.takeIf { it != dev.raven.core.pages.PageSection.HOME }
    }
    if (choosing) SectionSheet(homeName, sections, section.id, onChoose = chooseSection, onEdit = null, onDismiss = { choosing = false })
    // The wide rail shows them under Home instead of the sheet.
    ReportSections(sections, section.id, chooseSection)
    val railShown = LocalNavRail.current
    // The bar's left: the wordmark, or with pages pinned to Home its name as the way to them.
    val homeTitle: (@Composable () -> Unit)? = if (sections.size > 1) ({
        SectionTitle(homeName, section.label.text().takeIf { !section.isHome }, onClick = if (railShown) null else ({ choosing = true }))
    }) else null
    // Customize asked for from Settings is Home's own: a pinned page showing makes way.
    val asked by CustomizeAsk.place.collectAsState()
    LaunchedEffect(asked) { if (asked != null) sectionId = null }
    // A pinned page: its rows in Home's place, Back to Home itself.
    section.customPageId?.let { pageId ->
        dev.raven.mobile.platform.PlatformBackHandler(enabled = true) { sectionId = null }
        androidx.compose.runtime.key(pageId) { PageFacts(PageKeys.custom(pageId)) { HomePinnedPage(actions, pageId, section.label.text(), modifier, onSearch, homeTitle) } }
        return
    }
    PageFacts(PageKeys.HOME) { HomePage(actions, modifier, onSearch, homeName, homeTitle, asked) }
}

/** Home itself: its rows, under the title to carry on with where it opens on that. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HomePage(actions: AppActions, modifier: Modifier, onSearch: () -> Unit, homeName: String, homeTitle: (@Composable () -> Unit)?, asked: CustomizePlace?) {
    val container = actions.container
    // How Home opens decides its rows' looks until the user picks one for a row.
    val user = container.server.userId
    val vm = viewModel(key = "home") {
        RowsViewModel(
            PageKeys.HOME, container.server::homeRows, container.displaySettings, container.server, container.serverChanges,
            defaults = (user?.let { container.displaySettings.prefs(it) } ?: kotlinx.coroutines.flow.flowOf(dev.raven.core.pages.DisplayPrefs())).map { it.mobileHome }.distinctUntilChanged().map { home -> home::display },
            cache = container.dataCache, loadProgressSkipping = dev.raven.android.viewmodel.homeRowsLoader(container.server, container.displaySettings, container.playlists, container.watchlists::cards, container.watchlists::lookForReturns),
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val overrides by vm.overrides.collectAsStateWithLifecycle()
    // The spinner shows for a pull, until that reload has finished (not for quiet background reloads).
    val reloading by vm.refreshing.collectAsStateWithLifecycle()
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(reloading) { if (!reloading) pulled = false }
    val refreshing = pulled && reloading
    // Opened from the bar, or asked for from Settings at one of its places.
    var customizing by remember { mutableStateOf<CustomizePlace?>(null) }
    LaunchedEffect(asked) { asked?.let { customizing = it; CustomizeAsk.place.value = null } }
    customizing?.let { CustomizeSheet(null, PagePanel(homeName, vm, null), onDismiss = { customizing = null }, start = it) }

    // Refresh "Continue Watching" when coming back from the player or details.
    // Saved with the screen, so coming back (from the player) counts as coming back.
    var first by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        if (!first) vm.refresh()
        first = false
        onPauseOrDispose { }
    }

    ProvideWatchlistNames(actions) {
    TogetherHost(actions, togetherRowOn(actions)) {
    when (val s = state) {
        RowsState.Loading -> RowsPlaceholder(modifier.padding(top = 56.dp))
        is RowsState.Error -> ErrorMessage(s.message, vm::refresh, modifier)
        is RowsState.Loaded -> {
            // The page takes its colour from the first piece of artwork on it.
            val lead = s.rows.firstOrNull { it.items.isNotEmpty() && !it.key.endsWith("my_media") }?.items?.firstOrNull()
            val tint by rememberArtworkColor(lead?.let { actions.server.backdropUrl(it, 320) ?: actions.server.imageUrl(it) })
            val list = rememberLazyListState()

            // A wide window (tablet, desktop): the title to carry on with stands large on the left, the rows beside it.
            // Narrower, it fills the top of the page (unless Home opens on its rows, or its first row fills the screen itself).
            val window = dev.raven.mobile.platform.windowSizeDp()
            val beside = window.width >= HERO_WIDTH && window.width > window.height
            val shownRows = dev.raven.showviews.shownWatchlist(s.rows)
            val heroItems = remember(shownRows) { heroTitles(shownRows) }
            val firstFills = s.rows.firstOrNull()?.let { (overrides[it.key] ?: it.defaultDisplay).normalized().cardsHidden } == true
            val above = !beside && !firstFills && LocalDisplayPrefs.current.mobileHome == dev.raven.core.pages.MobileHome.LARGE_TITLE
            val largeItems = if (above) heroItems.ifEmpty { newestTitles(s.rows) } else emptyList()
            // The large title, above the rows or beside them, isn't shown again at the start of the row it came from.
            val large = heroItems.firstOrNull()?.takeIf { beside || above }
            val rows = remember(s.rows, large) { if (large == null) s.rows else without(s.rows, large) }
            PrefetchRows(list, rows, overrides, actions.server)
            val largeHeight = largeTitleHeight(window.width, window.height)
            PlainBackdrop(tint, modifier) {
              Row(Modifier.fillMaxSize()) {
                if (beside && heroItems.isNotEmpty()) HomeHero(heroItems, actions, Modifier.width((window.width * 0.3f).coerceIn(320.dp, 440.dp)).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight()) {
                // With no large title above them the rows start below the bar, so moving up to one never leaves it under the bar.
                val below = if (largeItems.isEmpty()) Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = 56.dp) else Modifier
                PullToRefreshBox(isRefreshing = refreshing, onRefresh = { pulled = true; vm.refresh() }, modifier = below) {
                    // The rows run on behind the navigation pill, to the foot of the screen; the last one scrolls clear of it.
                    FollowCustomizedRow(list, rows)
                    val inView = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides remember(list) { RowInView(list) }) {
                    LazyColumn(state = list, contentPadding = PaddingValues(top = if (largeItems.isEmpty()) 14.dp else 0.dp, bottom = NavBarClearance + 24.dp), verticalArrangement = Arrangement.spacedBy(26.dp), modifier = Modifier.fillMaxSize()) {
                        if (largeItems.isNotEmpty()) item(key = "large") { LargeTitle(largeItems, actions, largeHeight) }
                        items(rows, key = { it.key }) { row ->
                            // Rows added or removed by a reload slide and fade rather than jump.
                            Box(Modifier.animateItem()) {
                                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides inView, LocalPagePanel provides remember(vm) { PagePanel(homeName, vm, null) }, LocalTitleThemePage provides PageKeys.HOME) {
                                    CinematicRow(row, overrides[row.key] ?: row.defaultDisplay, actions, onDisplay = { vm.save(row, it) })
                                }
                            }
                        }
                    }
                    }
                }
                val away = with(androidx.compose.ui.platform.LocalDensity.current) { (if (largeItems.isEmpty()) 24.dp else largeHeight - 130.dp).toPx() }
                val scrolled by remember(away) { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > away } }
                // Over the large title's artwork the bar is light on dark, whatever the page.
                val onArt = largeItems.isNotEmpty() && !scrolled
                val bar: @Composable () -> Unit = { HomeBar(actions, scrolled, homeTitle, onCustomize = { customizing = CustomizePlace.MAIN }, onSearch) }
                if (onArt) AlwaysDark(bar) else bar()
                }
              }
            }
        }
    }
    }
    }
}

/** Home's bar: the wordmark (or Home's name, with pages pinned to it), Customize, search, what's coming up and You; the page's colour comes in behind it once [scrolled]. */
@Composable
private fun HomeBar(actions: AppActions, scrolled: Boolean, title: (@Composable () -> Unit)?, onCustomize: () -> Unit, onSearch: () -> Unit) {
    val shade by androidx.compose.animation.core.animateFloatAsState(if (scrolled) 1f else 0f, label = "bar")
    Row(
        Modifier.fillMaxWidth().background(pageGround().copy(alpha = shade)).windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = ScreenPadding, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The rail has the wordmark on a wide window.
        Box(Modifier.weight(1f)) { if (title != null) title() else if (!LocalNavRail.current) Wordmark() }
        IconButton(onClick = onCustomize) { Icon(RavenIcons.Tune, stringResource(Res.string.library_screens_customize), tint = onPage()) }
        IconButton(onClick = onSearch) { Icon(Icons.Default.Search, stringResource(Res.string.home_screen_search), tint = onPage()) }
        ComingUpButton(actions)
        YouButton(actions)
    }
}

/** With nothing to carry on with: the newest titles, from the first Latest row there is. */
internal fun newestTitles(rows: List<MediaRow>): List<Pair<MediaItem, MediaRow>> =
    rows.firstOrNull { it.key.startsWith(LATEST) && it.items.isNotEmpty() }?.let { row -> row.items.filter { it.isPlayable || it.kind == ItemKind.SERIES }.take(5).map { it to row } }.orEmpty()

/** [rows] with the large title left out of its own row (the row too, when it held nothing else). */
internal fun without(rows: List<MediaRow>, large: Pair<MediaItem, MediaRow>): List<MediaRow> =
    rows.map { if (it.key == large.second.key) it.copy(items = it.items - large.first) else it }.filter { it.key != large.second.key || it.items.isNotEmpty() }

/** A library's newest titles on Home, by library. */
private const val LATEST = "home/latest/"

/**
 * Moving focus up the page (arrows) stops with the row's heading and the focused card's ring in view, not at the
 * card's very edge. Never asks for more than is left above: the rest would count as pulling the page to refresh it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private class RowInView(private val list: androidx.compose.foundation.lazy.LazyListState) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val margin = (containerSize * 0.1f).coerceAtMost(((containerSize - size) / 2).coerceAtLeast(0f))
        if (size > containerSize || offset >= margin) return super.calculateScrollDistance(offset, size, containerSize)
        val wanted = offset - margin
        return if (list.firstVisibleItemIndex > 0) wanted else wanted.coerceAtLeast(-list.firstVisibleItemScrollOffset.toFloat())
    }
}

/** How wide a window must be before Home sets a title beside its rows. */
internal val HERO_WIDTH = 1000.dp

/** Holding one of [heroTitles], which all come from Continue Watching and Next Up: what holding its card there offers. */
@Composable
internal fun holdOwnTitles(): ((MediaItem) -> Unit)? = dev.raven.showviews.LocalWatchlistNames.current?.let { names -> { item -> names.hold(item, null) } }

/** The titles to carry on with (what's under way, then what's next; each once, up to eight) and the row they came from. */
internal fun heroTitles(rows: List<MediaRow>): List<Pair<MediaItem, MediaRow>> =
    rows.filter { it.key == dev.raven.core.rows.ContinueAndNext.KEY }
        .flatMap { row -> row.items.filter { it.isPlayable }.map { it to row } }
        .distinctBy { it.first.cardId }
        .take(8)

/**
 * Home's hero on a wide window: the title to carry on with, its artwork filling a third of the screen, with its name
 * and Resume or Play. Swiped for the next one; its row's name sits at the top, in capitals as on the TV.
 */
@Composable
internal fun HomeHero(titles: List<Pair<MediaItem, MediaRow>>, rowActions: AppActions, modifier: Modifier) {
    val server = rowActions.server
    val prefs = LocalDisplayPrefs.current
    val items = spoilerSafe(titles.map { it.first })
    val pager = androidx.compose.foundation.pager.rememberPagerState { items.size }
    val words = titleWords(items, rowActions)
    val together = LocalTogetherCards.current
    fun actionsFor(row: MediaRow) = if (together != null && row.key in dev.raven.core.partners.TogetherRow.ROW_KEYS) rowActions.withCards(together) else rowActions
    // Its right edge melts into the page's colour rather than ending on a line beside the rows.
    val pointer = remember { MutableInteractionSource() }
    Box(modifier.fadeEnd().hoverable(pointer)) { AlwaysDark { Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize(), key = { "$it:${items[it].id}" }) { page ->
            val item = items[page]
            val actions = actionsFor(titles[page].second)
            val sharedKey = "hero-${item.id}"
            // The picture answers touch and the mouse; arrows (keyboard, the phone remote) go to its buttons.
            Box(Modifier.fillMaxSize().focusProperties { canFocus = false }.cardPress(actions, item, holdOwnTitles()) { actions.open(item, sharedKey) }) {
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
                    if (words[page].line.isNotEmpty()) Text(words[page].line, color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    // Only the title in front takes focus: a focused page beside it would pull the pager along.
                    TitleButtons(words[page], page == pager.currentPage, onPlay = { actions.playOrOpen(item) }, onDetails = { actions.open(item, sharedKey, details = true) })
                }
            }
        }
        Text(
            titles[pager.currentPage.coerceIn(0, titles.lastIndex)].second.title.text().uppercase(),
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.statusBars).padding(start = ScreenPadding, top = 18.dp),
        )
        TitleTurns(pager, pointer, dotsUp = NavBarClearance - 8.dp, endFade = 44.dp) { on ->
            Box(Modifier.size(if (on) 8.dp else 6.dp).background(Color.White.copy(alpha = if (on) 0.95f else 0.4f), androidx.compose.foundation.shape.CircleShape))
        }
    } } }
}

/** A page pinned to Home, shown as one of Home's sections: its rows under Home's bar. */
@Composable
private fun HomePinnedPage(actions: AppActions, pageId: String, title: String, modifier: Modifier, onSearch: () -> Unit, homeTitle: (@Composable () -> Unit)?) {
    var customizing by remember { mutableStateOf(false) }
    PlainBackdrop(null, modifier) {
        val list = rememberLazyListState()
        SectionRows(
            actions, "custom-$pageId", PageKeys.custom(pageId), title, null, loadBuiltIn = { emptyList() }, loadProgress = null,
            customizing = customizing, onCustomized = { customizing = false }, list = list,
            contentPadding = PaddingValues(bottom = NavBarClearance + 24.dp),
            top = { Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars).height(56.dp)) },
        )
        val scrolled by remember { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 40 } }
        HomeBar(actions, scrolled, homeTitle, onCustomize = { customizing = true }, onSearch)
    }
}

/** RAVEN, letter-spaced, with an accent dot. */
@Composable
fun Wordmark(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("RAVEN", color = onPage(), fontWeight = FontWeight.Black, letterSpacing = 4.sp, style = MaterialTheme.typography.titleMedium)
        Box(Modifier.padding(start = 4.dp).size(6.dp).clip(CircleShape).background(accentColor()))
    }
}

/** A big rounded button: accent-filled when [primary], glass otherwise. */
@Composable
fun PillButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, primary: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = accentColor()
    // The rest in dark glass, never see-through (docs/design.md).
    val bg = if (primary) accent else dev.raven.showviews.look.LookColours.ButtonGlass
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
 * screen) or one of the art styles, per the row's [display]. With [onDisplay], a keyboard's [ ] steps through them.
 */
/** The line saying where the user stands on a shared title, for whichever card style a row draws (null: none). */
val LocalCardLine = androidx.compose.runtime.staticCompositionLocalOf<(MediaItem) -> dev.raven.core.words.Words?> { { null } }

/** How many lines [item]'s card line may take: [usual], or enough for a break's time left, what follows and where everyone stands. */
internal fun cardLineRoom(item: MediaItem, usual: Int): Int = if (item.onBreak != null) 4 else usual

@Composable
fun CinematicRow(row: MediaRow, shownAs: RowDisplay, rowActions: AppActions, onDisplay: ((RowDisplay) -> Unit)? = null) {
    // Every row style shows titles spoiler-safe (named "Episode 5", blurred, no description).
    // Several watch groups: their names stand above the row, which has one group's cards at a time.
    val groupTabs = togetherTabs(listOf(row))
    val groupCards = LocalTogetherCards.current
    val groupChoice = groupCards?.choice
    val groupShown = dev.raven.core.partners.TogetherTabs.shown(groupTabs, groupChoice?.id)
    // The user's watchlists stand the same way above Continue Watching and Next Up.
    val listNames = dev.raven.showviews.rememberWatchlistNames(listOf(row))?.second
    val shownName = groupShown?.id ?: listNames?.shown?.id
    val groupNames: (@Composable () -> Unit)? = groupShown?.takeIf { groupCards != null }?.let { g -> { GroupNames(groupTabs, g, onChoose = { groupChoice?.choose(it.id) }, onOpen = { groupCards?.openGroup?.invoke(it) }, onHold = { groupCards?.holdGroup?.invoke(it) }) } }
        ?: listNames?.let { n -> { GroupNames(n.tabs, n.shown, onChoose = n.choose, onOpen = { n.open(it) }, onHold = n.hold?.let { hold -> { hold(it, null) } }) } }
    @Suppress("NAME_SHADOWING") val row = spoilerSafeRows(listOf(row)).first()
    // What's watched together sits in Continue Watching: invites answer a tap themselves, a long press
    // on a shared title offers its choices, and those cards say whose turn it is. Others are as anywhere.
    val cards = if (row.key in dev.raven.core.partners.TogetherRow.ROW_KEYS) LocalTogetherCards.current else null
    // Watch groups switched off on this device: its row isn't shown (its cards would open nothing that works).
    if (row.key in dev.raven.core.partners.TogetherRow.ROW_KEYS && cards == null) return
    // A card used keeps its group the one shown.
    val actions = if (cards != null) rowActions.withCards(if (groupShown == null) cards else cards.selecting { cards.choice.choose(groupShown.id); cards.select(it) }) else rowActions
    val partnersInfo = LocalPartnersInfo.current
    val standings = LocalGroupStandings.current
    // A group's card in another row (half-watched with the group, Watching together hidden) says so too.
    fun line(item: dev.raven.core.model.MediaItem) = if ((cards == null || !cards.shares(item)) && item.watchGroupId == null && !dev.raven.core.partners.TogetherRow.ofPlaylist(item)) null else dev.raven.core.partners.TogetherRow.line(item, partnersInfo, standings)?.short
    // Retired styles show as what replaced them (Showcase as Artwork, Full Showcase with the cards hidden).
    val display = shownAs.normalized()
    // A held card of the user's own watching: add it to a watchlist, move it, take it off (its page's More has them too).
    val ownNames = dev.raven.showviews.LocalWatchlistNames.current
    val holdOwn: ((MediaItem) -> Unit)? = if (ownNames == null || row.key != dev.raven.core.rows.ContinueAndNext.KEY && !row.mixesNext) null else { item -> ownNames.hold(item, null) }
    // Poster and Artwork rows: the next cards' pictures load before they scroll in (the other styles do their own).
    // Another group's cards start from their first.
    val cardState = androidx.compose.runtime.key(shownName) { rememberLazyListState() }
    if (display.style == RowStyle.POSTER || display.style == RowStyle.WIDE) {
        val cardPrefs = LocalDisplayPrefs.current
        PrefetchAlongRow(cardState, row.items) { listOf(actions.server.rowCardImage(cardPrefs.cardPicture(it), display)) }
    }
    // Every style says where the user stands on a shared title (the Watching together row's cards), not just Poster and Artwork.
    // A keyboard's [ ] over this row: its previous or next look (as the TV's ⏪ ⏩ on a row).
    val outlined = LocalCustomize.current?.row?.key == row.key
    val outline = if (outlined) Modifier.padding(horizontal = 4.dp).border(3.dp, accentColor(), MaterialTheme.shapes.medium) else Modifier
    val keys = with(RowStyleKeys) { Modifier.hovered(display, onDisplay) }.then(outline)
    androidx.compose.runtime.CompositionLocalProvider(LocalCardLine provides ::line, LocalHoldOwn provides holdOwn, LocalInProgressLabels provides dev.raven.core.rows.ContinueAndNext.marks(row, LocalDisplayPrefs.current)) {
        // Cards hidden: the whole screen, with its own header over the artwork.
        if (display.cardsHidden) {
            Box(keys) { androidx.compose.runtime.key(shownName) { FullShowcaseRow(row, display, actions, groupNames) } }
            return@CompositionLocalProvider
        }
        Column(keys) {
            // Above the row it heads: the film strip is tilted and runs past its own bounds, over the
            // header's right end, where it hid (and took the clicks of) the row's style and Customize.
            Box(Modifier.zIndex(1f)) {
                RowHeader(row.title.text(), Modifier.rowCustomize(row, actions)) {
                    // Watching together: the way to the groups' pages (a card's long press is only a shortcut).
                    if (cards != null) WatchGroupsLink(rowActions)
                    // A library's newest titles: the whole library.
                    if (row.key.startsWith(LATEST)) {
                        val all = stringResource(Res.string.home_screen_see_all)
                        val spoken = stringResource(Res.string.home_screen_see_all_of, row.title.text())
                        Text(
                            all, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clip(pillShape()).pressable({ rowActions.nav.navigate(LibraryRoute(row.key.removePrefix(LATEST), section = "all")) })
                                .semantics { contentDescription = spoken }.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            groupNames?.invoke()
            androidx.compose.runtime.key(shownName) { when (display.style) {
                RowStyle.FILM_STRIP -> FilmStripRow(row, actions)
                RowStyle.LIGHTNING -> LightningRow(row, actions)
                RowStyle.CRESSIDA -> CressidaRow(row, actions, display)
                RowStyle.WIDE -> LazyRow(state = cardState, contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(row.items, key = { i, it -> "$i:${it.id}" }) { _, item ->
                        val key = "${row.key}-${item.id}"
                        MediaCard(
                            item = item,
                            imageUrl = actions.server.cardImage(LocalDisplayPrefs.current.cardPicture(item), CardShape.WIDE),
                            shape = CardShape.WIDE,
                            width = cardWidth(CardShape.WIDE, display),
                            title = item.displayTitle.takeIf { display.showTitles && !display.logoCards },
                            logoUrl = if (display.logoCards) actions.server.logoUrl(item).orEmpty() else null,
                            subtitle = line(item)?.text() ?: listOfNotNull(dev.raven.core.model.AirDates.status(item, dev.raven.android.nowMs())?.text() ?: item.episodeLabel ?: LocalDisplayPrefs.current.yearOf(item), timeLeft(item)).joinToString(" · ").takeIf { display.showTitles && !display.logoCards },
                            subtitleLines = if (line(item) != null) cardLineRoom(item, 2) else 1,
                            sharedKey = key,
                            onClick = { actions.open(item, key) },
                            onLongClick = cards?.takeIf { it.shares(item) }?.let { c -> { c.hold(item) } } ?: holdOwn?.let { h -> { h(item) } },
                            onPlay = actions.cardPlay(item),
                        )
                    }
                }
                else -> LazyRow(state = cardState, contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(row.items, key = { i, it -> "$i:${it.id}" }) { _, item ->
                        val key = "${row.key}-${item.id}"
                        MediaCard(
                            item = item,
                            imageUrl = actions.server.cardImage(LocalDisplayPrefs.current.cardPicture(item), CardShape.POSTER),
                            shape = CardShape.POSTER,
                            width = cardWidth(CardShape.POSTER, display),
                            title = item.name.takeIf { display.showTitles },
                            subtitle = line(item)?.text() ?: LocalDisplayPrefs.current.yearOf(item).takeIf { display.showTitles },
                            subtitleLines = if (line(item) != null) cardLineRoom(item, 2) else 1,
                            sharedKey = key,
                            onClick = { actions.open(item, key) },
                            onLongClick = cards?.takeIf { it.shares(item) }?.let { c -> { c.hold(item) } } ?: holdOwn?.let { h -> { h(item) } },
                            onPlay = actions.cardPlay(item),
                        )
                    }
                }
            } }
        }
    }
}

/**
 * How wide a row's cards are: small where Home opens on its large title, large artwork where it opens on its rows, a
 * little larger on a tablet, and by the row's own size.
 */
@Composable
private fun cardWidth(shape: CardShape, display: RowDisplay): androidx.compose.ui.unit.Dp {
    val roomy = dev.raven.mobile.platform.windowSizeDp().let { minOf(it.width, it.height) } >= 600.dp
    val artwork = LocalDisplayPrefs.current.mobileHome == dev.raven.core.pages.MobileHome.ARTWORK_ROWS
    val base = when {
        shape == CardShape.WIDE -> if (artwork) 272.dp else if (roomy) 220.dp else 160.dp
        else -> if (artwork || roomy) 128.dp else 108.dp
    }
    return base * when (display.size) { dev.raven.core.rows.RowSize.SMALL -> 0.8f; dev.raven.core.rows.RowSize.MEDIUM -> 1f; dev.raven.core.rows.RowSize.LARGE -> 1.35f }
}

/** Holding a row's title opens Customize on that row: a shortcut to what the page's Customize lists (and an action for screen readers). */
@Composable
private fun Modifier.rowCustomize(row: MediaRow, actions: AppActions): Modifier {
    val panel = LocalPagePanel.current ?: return this
    var open by remember { mutableStateOf(false) }
    if (open) CustomizeSheet(row, panel, onDismiss = { open = false })
    val name = stringResource(Res.string.home_screen_customize_row)
    return pointerInput(row.key) { detectTapGestures(onLongPress = { open = true }) }
        .semantics { customActions = listOf(androidx.compose.ui.semantics.CustomAccessibilityAction(name) { open = true; true }) }
}

/**
 * Artwork with its cards hidden: the row fills the screen, one title at a time with its artwork as the whole
 * background (the poster upright, the backdrop sideways); swipe sideways through the titles and
 * scroll on to the next row. The row's name sits over the artwork.
 */
/** Beside the Watching together heading, with any groups: "Group page" (one) or "Group pages" ([openWatchGroups]). */
@Composable
private fun WatchGroupsLink(actions: AppActions) {
    val info by actions.container.partners.collectAsState()
    val count = info?.whole.orEmpty().size
    if (count == 0) return
    androidx.compose.material3.TextButton(onClick = { openWatchGroups(actions) }) {
        Text(if (count == 1) stringResource(Res.string.watch_groups_heading_one) else stringResource(Res.string.watch_groups_heading_many))
    }
}

@Composable
private fun FullShowcaseRow(row: MediaRow, display: RowDisplay, actions: AppActions, names: (@Composable () -> Unit)? = null) {
    if (row.items.isEmpty()) return
    val server = actions.server
    val window = dev.raven.mobile.platform.windowSizeDp()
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
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth().windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(row.title.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
            if (row.key in dev.raven.core.partners.TogetherRow.ROW_KEYS) WatchGroupsLink(actions)
        }
        // The groups' names on the picture, over a shade of their own.
        names?.let { Box(Modifier.background(Brush.verticalGradient(listOf(Color.Transparent, scrim(0.4f), scrim(0.4f), Color.Transparent)))) { it() } }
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
        val cutout = if (page != null && dev.raven.core.themes.TitleThemes.on(prefs, page) && item.kind in dev.raven.core.themes.TitleThemes.WITH_ART) {
            server.clearArtUrl(item)
        } else null
        if (cutout != null) {
            val tint by rememberArtworkColor(server.fullShowcaseImage(item, portrait))
            val treatment = dev.raven.showviews.look.rememberTitleTreatment(actions.container.titleThemes, dev.raven.core.themes.themeOwnerId(item), item.id)
            dev.raven.showviews.look.TitleCutout(
                cutout, tint,
                Modifier.align(Alignment.TopEnd).fillMaxWidth(if (portrait) 0.9f else 0.5f).fillMaxHeight(if (portrait) 0.58f else 0.8f).padding(top = 72.dp, end = 8.dp),
                treatment = treatment, rim = 4.dp, still = dev.raven.core.themes.TitleThemes.still(prefs),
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
            InProgressLabel(item)
            LocalCardLine.current(item)?.let { Text(it.text(), color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
            if (options.showDetails) {
                val facts = factsOf(item, ratings = options.showRatings)
                if (facts.isNotEmpty()) Text(facts.take(5).joinToString("  ·  "), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (options.showOverview) {
                plotOf(item)?.let { Text(it, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                if (item.playsNow) PillButton(if (item.kind == ItemKind.SERIES) stringResource(Res.string.home_screen_watch) else if (item.user.positionMs > 0) stringResource(Res.string.home_screen_resume) else stringResource(Res.string.home_screen_play), Icons.Default.PlayArrow, primary = true, onClick = { actions.playOrOpen(item) })
                PillButton(stringResource(Res.string.home_screen_details), null, primary = false, onClick = { actions.open(item, sharedKey, details = true) })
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
