package dev.nitrate.mobile.ui

import dev.nitrate.android.words.saidText
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import dev.nitrate.mobile.platform.PlatformBackHandler as BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nitrate.android.viewmodel.RowsState
import dev.nitrate.android.viewmodel.RowsViewModel
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.writing.WritingPlugin
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.main_screen_arrange
import dev.nitrate.mobile.ui.res.home_screen_search
import dev.nitrate.mobile.ui.res.main_screen_channels
import dev.nitrate.mobile.ui.res.main_screen_libraries_failed
import dev.nitrate.mobile.ui.res.main_screen_library
import dev.nitrate.mobile.ui.res.main_screen_tab_downloads
import dev.nitrate.mobile.ui.res.main_screen_tab_home
import dev.nitrate.mobile.ui.res.main_screen_tab_library
import dev.nitrate.mobile.ui.res.main_screen_tab_remote
import dev.nitrate.mobile.ui.res.main_screen_tab_search
import dev.nitrate.mobile.ui.res.main_screen_tab_settings
import dev.nitrate.mobile.ui.res.main_screen_tab_writing
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class Tab(val label: StringResource, val icon: ImageVector) {
    HOME(Res.string.main_screen_tab_home, Icons.Default.Home),
    /** Not in the bar: Home's search box opens it. */
    SEARCH(Res.string.main_screen_tab_search, Icons.Default.Search),
    /** Not a page: opens the TV remote (the device to control asked when there's more than one). */
    REMOTE(Res.string.main_screen_tab_remote, NitrateIcons.Remote),
    LIBRARIES(Res.string.main_screen_tab_library, Icons.AutoMirrored.Filled.List),
    DOWNLOADS(Res.string.main_screen_tab_downloads, NitrateIcons.Download),
    WRITING(Res.string.main_screen_tab_writing, Icons.Default.Edit),
    SETTINGS(Res.string.main_screen_tab_settings, Icons.Default.Settings),
}

/** Bottom space tab screens leave for the floating navigation pill, which sits above the system navigation bar. */
val NavBarClearance: Dp
    @Composable get() = (if (LocalNavRail.current) 16.dp else 96.dp) + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + LocalPlayingElsewhere.current

/** Extra room above the navigation pill while the "Playing on…" bar shows there. */
val LocalPlayingElsewhere = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** [extra] below the last item of a full-screen list, plus room for the system navigation bar. */
@Composable
fun bottomInset(extra: Dp): Dp = extra + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** [ScreenPadding] all round a full-screen list, clear of the system navigation bar at the bottom. */
@Composable
fun screenListPadding() = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = ScreenPadding, bottom = bottomInset(ScreenPadding))

/**
 * Home, or Search with words, that the phone's remote asked an app it steers for (GoHome,
 * GoToSearch, SendString: `MobileApp` comes back to the main screen first), or Downloads from the
 * You page. Kept until [MainScreen] shows and switches to it, since the main screen isn't composed
 * under another page.
 */
object RemoteTabs {
    data class Ask(val search: Boolean, val query: String = "", val settings: Boolean = false, val downloads: Boolean = false)

    val ask = kotlinx.coroutines.flow.MutableStateFlow<Ask?>(null)
}

/** Every tab full-bleed, with a floating glass navigation pill over it. */
@Composable
fun MainScreen(actions: AppActions, startOnLibrary: Boolean = false, onSignedOut: () -> Unit) {
    // Null until read: until then the tab you were on stays (Writing would otherwise flick to Home).
    val enabled by actions.container.plugins.enabledIds.collectAsState<Set<String>, Set<String>?>(null)
    var tab by rememberSaveable { mutableStateOf(if (startOnLibrary) Tab.LIBRARIES else Tab.HOME) }
    val easy = LocalDisplayPrefs.current.easyMode
    val hasDownloads by actions.container.downloads.downloads.collectAsState(emptyList())
    val tabs = Tab.entries.filter { it != Tab.WRITING || enabled?.contains(WritingPlugin.id) ?: (tab == Tab.WRITING) }
        // Easy mode: Home, Search, Remote, Library and Settings (Downloads only once there are some).
        .filter { !easy || it in setOf(Tab.HOME, Tab.SEARCH, Tab.REMOTE, Tab.LIBRARIES, Tab.SETTINGS) || (it == Tab.DOWNLOADS && hasDownloads.isNotEmpty()) }
    if (tab !in tabs || tab == Tab.REMOTE) tab = Tab.HOME
    // A settings page asked for from elsewhere in a wide window: the Settings tab shows it beside the list.
    val settingsAsked by SettingsPaneRequest.page.collectAsState()
    LaunchedEffect(settingsAsked) { if (settingsAsked != null) tab = Tab.SETTINGS }
    // Wide windows (tablets, iPad, desktop): a rail down the left instead of the floating pill.
    val rail = wideDetails()
    // The pill: search lives on Home (its search box) and the Library's magnifier; the rail has room for it, as the TV's menu does.
    // Remote opens the remote rather than a page.
    val barTabs = tabs.filter { it != Tab.SEARCH || rail }
    var pickingRemote by remember { mutableStateOf(false) }
    fun select(i: Int) {
        val t = barTabs[i]
        if (t == Tab.REMOTE) pickingRemote = true else tab = t
    }
    if (pickingRemote) RemotePicker(actions) { pickingRemote = false }
    // Back from another tab returns Home rather than leaving the app.
    BackHandler(enabled = tab != Tab.HOME) { tab = Tab.HOME }
    // The phone's remote: Home, or Search with its words (in place of a search already open, so they change).
    val remoteAsk by RemoteTabs.ask.collectAsState()
    var remoteSearch by remember { mutableStateOf(RemoteTabs.Ask(search = true)) }
    LaunchedEffect(remoteAsk) {
        val ask = remoteAsk ?: return@LaunchedEffect
        if (ask.search) remoteSearch = ask
        tab = when { ask.settings -> Tab.SETTINGS; ask.downloads -> Tab.DOWNLOADS; ask.search -> Tab.SEARCH; else -> Tab.HOME }
        RemoteTabs.ask.value = null
    }

    var playingElsewhere by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var casting by remember { mutableStateOf(false) }
    val cast = dev.nitrate.mobile.platform.rememberCast()
    val sectionHost = remember { SectionHost() }
    androidx.compose.runtime.CompositionLocalProvider(LocalNavRail provides rail, LocalSectionHost provides sectionHost) {
    val base = NavBarClearance
    // A card opened from the keyboard takes focus again as this screen comes back (`PageKeys.returnTo`);
    // one that isn't here any more (the rows changed) leaves nothing behind for later;
    // a card opened meanwhile keeps its own.
    LaunchedEffect(Unit) {
        val coming = PageKeys.returnTo ?: return@LaunchedEffect
        kotlinx.coroutines.delay(1_500)
        if (PageKeys.returnTo == coming) PageKeys.returnTo = null
    }
    // M on a keyboard (`PageKeys`): the menu's chosen tab takes focus.
    val menuFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val menuAsked by PageKeys.menuAsked.collectAsState()
    LaunchedEffect(menuAsked) {
        if (!menuAsked) return@LaunchedEffect
        kotlinx.coroutines.delay(50)
        runCatching { menuFocus.requestFocus() }
        PageKeys.menuAsked.value = false
    }
    // Room above the nav pill for the bars over it: what's playing here, and on another device.
    val bars = (if (playingElsewhere) 72.dp else 0.dp) + (if (listening) 70.dp else 0.dp) + (if (casting) 70.dp else 0.dp)
    // Beside a rail the page ends above those bars (a player's bar along the foot, as desktop apps have), so none covers a card.
    val footBars = if (rail && bars > 0.dp) bars + base else 0.dp
    androidx.compose.runtime.CompositionLocalProvider(LocalPlayingElsewhere provides if (rail) 0.dp else bars) {
    Row(Modifier.fillMaxSize()) {
    if (rail) SideRail(barTabs.map { NavTab(stringResource(it.label), it.icon) }, barTabs.indexOf(tab), onSelect = ::select, host = sectionHost, focus = menuFocus)
    Box(Modifier.weight(1f).fillMaxSize().background(if (rail) pageGround() else androidx.compose.ui.graphics.Color.Transparent)) {
        val padded = Modifier.fillMaxSize().padding(bottom = NavBarClearance)
        Box(Modifier.fillMaxSize().padding(bottom = footBars)) { when (tab) {
            Tab.HOME -> HomeTab(actions, Modifier.fillMaxSize(), onSearch = { tab = Tab.SEARCH })
            Tab.SEARCH -> androidx.compose.runtime.key(remoteSearch) { SearchScreen(actions, Modifier.fillMaxSize(), initialQuery = remoteSearch.query) }
            Tab.LIBRARIES -> LibrariesTab(actions, Modifier.fillMaxSize(), onSearch = { tab = Tab.SEARCH })
            Tab.DOWNLOADS -> DownloadsScreen(actions, padded)
            Tab.WRITING -> WritingScreen(actions, onBack = null, modifier = padded)
            Tab.REMOTE -> Unit
            Tab.SETTINGS -> SettingsTab(actions, onSignedOut, padded)
        } }
        // Home and the Library run on behind the bars over them: a little shade at the foot, so the pill always reads.
        if (!rail && (tab == Tab.HOME || tab == Tab.LIBRARIES)) Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(base + 20.dp)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(pageGround().copy(alpha = 0f), pageGround().copy(alpha = 0.8f)))),
        )
        // Something playing on your TV (or another device): what, with a tap to its remote.
        // The song playing here, just above the nav pill.
        MiniPlayer(actions, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = base - 8.dp), onShown = { listening = it })
        // Casting to a Chromecast: above the song playing here.
        CastBar(actions, cast, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = base - 8.dp + (if (listening) 70.dp else 0.dp)), onShown = { casting = it })
        PlayingElsewhereBar(actions, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = base - 8.dp + (if (listening) 70.dp else 0.dp) + (if (casting) 70.dp else 0.dp)), onShown = { playingElsewhere = it })
        if (!rail) GlassNavBar(
            tabs = barTabs.map { NavTab(stringResource(it.label), it.icon) },
            selected = barTabs.indexOf(tab),
            onSelect = ::select,
            modifier = Modifier.align(Alignment.BottomCenter),
            focus = menuFocus,
        )
    }
    }
    }
    }
}

@Composable
private fun ChannelsEntry(actions: AppActions) {
    val companion by actions.container.companion.collectAsState()
    val enabled by actions.container.plugins.enabledIds.collectAsState(emptySet())
    if (companion?.features?.contains(dev.nitrate.core.channels.ChannelsPlugin.FEATURE) != true || dev.nitrate.core.channels.ChannelsPlugin.id !in enabled) return
    Row(
        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .pressable({ actions.nav.navigate(ChannelsRoute) }).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(Res.string.main_screen_channels), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text("›", style = MaterialTheme.typography.headlineSmall, color = accentColor())
    }
}

@Composable
private fun LibrariesTab(actions: AppActions, modifier: Modifier, onSearch: () -> Unit) {
    // Last seen libraries at once (if any), then the server's current list.
    val cache = actions.container.libraryCache
    val views by produceState<Result<List<MediaItem>>?>(cache.cached(actions.server).takeIf { it.isNotEmpty() }?.let { Result.success(it) }) {
        val fresh = runCatching { cache.refresh(actions.server) }
        if (fresh.isSuccess || value == null) value = fresh
    }
    val result = views
    val prefs = LocalDisplayPrefs.current
    val easy = prefs.easyMode
    var arranging by remember { mutableStateOf(false) }
    if (arranging) result?.getOrNull()?.let { ArrangeLibrariesSheet(actions, it, prefs) { arranging = false } }
    when {
        result == null -> Loading(modifier)
        result.isFailure -> ErrorMessage(result.exceptionOrNull()?.saidText() ?: stringResource(Res.string.main_screen_libraries_failed), modifier = modifier)
        else -> PlainBackdrop(null, modifier) { LazyVerticalGrid(
            // Two to a row on a phone; larger where there's room.
            columns = GridCells.Adaptive(minSize = if (dev.nitrate.mobile.platform.windowSizeDp().width >= 600.dp) 220.dp else 150.dp),
            contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 0.dp, bottom = NavBarClearance + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Column {
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.main_screen_library), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                        androidx.compose.material3.IconButton(onClick = onSearch) { androidx.compose.material3.Icon(Icons.Default.Search, stringResource(Res.string.home_screen_search)) }
                        // The page's own order and hidden libraries (the TV menu keeps its own).
                        androidx.compose.material3.IconButton(onClick = { arranging = true }) { androidx.compose.material3.Icon(NitrateIcons.Tune, stringResource(Res.string.main_screen_arrange)) }
                    }
                }
            }
            items(dev.nitrate.core.pages.LibraryOrder.shown(result.getOrThrow(), prefs.mobileLibraryOrder, prefs.mobileHiddenLibraries) { it.id }, key = { it.id }) { view ->
                MediaCard(view, actions.server.cardImage(view, CardShape.WIDE), CardShape.WIDE, onClick = { actions.open(view) }, title = view.name, sharedKey = "lib-${view.id}")
            }
            // Tonight (a movie night, with Discover inside), then the household's channels, when the server has them and the plugin is on.
            // One item for all three, so the ones a server hasn't got leave no gap. Catalogs: comics from other servers (OPDS, CLU).
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MovieNightEntry(actions)
                    ChannelsEntry(actions)
                    if (!easy) CatalogsEntry(actions)
                }
            }
            // Your own pages come after the libraries, out of the way.
            if (!easy) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Box(Modifier.padding(top = 12.dp).layout { measurable, constraints ->
                    // Run edge to edge like rows elsewhere (the grid adds its own side padding).
                    val extra = (ScreenPadding * 2).roundToPx()
                    val placeable = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + extra, minWidth = constraints.maxWidth + extra))
                    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
                }) { CustomPagesSection(actions) }
            }
        } }
    }
}
