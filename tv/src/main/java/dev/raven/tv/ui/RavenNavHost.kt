package dev.raven.tv.ui

import dev.raven.android.words.string
import androidx.compose.foundation.layout.fillMaxWidth
import dev.raven.android.playbackReport
import dev.raven.tv.R
import kotlinx.coroutines.flow.map
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.rememberCoroutineScope
import dev.raven.tv.ui.admin.ServerAdminScreen
import dev.raven.tv.ui.admin.ManageItemScreen
import dev.raven.tv.ui.pages.rememberCustomPages
import dev.raven.tv.ui.pages.PagesScreen
import dev.raven.tv.ui.pages.DisplaySettingsScreen
import dev.raven.tv.ui.pages.CustomPageScreen
import dev.raven.tv.ui.theme.RavenTheme
import dev.raven.tv.ui.components.ProvideDisplayPrefs
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.core.model.SessionState
import dev.raven.tv.ui.home.OfflineScreen
import dev.raven.tv.ui.connect.ConnectScreen
import dev.raven.tv.ui.details.DetailsScreen
import androidx.navigation.NavController
import dev.raven.core.model.MediaItem
import dev.raven.core.model.ItemKind
import dev.raven.tv.ui.home.HomeScreen
import dev.raven.tv.ui.settings.AudioChannelTestScreen
import dev.raven.tv.ui.settings.PluginsScreen
import dev.raven.tv.plugins.core.PlaybackGateDialog
import dev.raven.tv.plugins.core.PluginContext
import dev.raven.tv.plugins.writing.TV_PLUGIN_UI
import dev.raven.tv.plugins.core.PlayerPanel
import dev.raven.tv.plugins.core.ScreenPlugin
import dev.raven.core.plugins.timing
import dev.raven.tv.plugins.core.rememberPlaybackGate
import androidx.compose.runtime.collectAsState
import dev.raven.tv.ui.settings.PlaybackSettingsScreen
import dev.raven.tv.ui.settings.PlaybackTestScreen
import dev.raven.tv.ui.library.LibraryScreen
import dev.raven.tv.ui.playlist.PlaylistScreen
import dev.raven.tv.ui.login.LoginScreen
import dev.raven.tv.ui.player.PlayerScreen
import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.distinctUntilChangedBy

/**
 * A page with the menu over it when called ([CalledMenu][dev.raven.tv.ui.home.CalledMenu]): every page but those with the
 * menu always around them, and those left only their own way: the player and what leads into it, the comic reader, the
 * running checks and tests, signing in, and a watch order's settings (which ask about changes not saved).
 */
private inline fun <reified T : Any> androidx.navigation.NavGraphBuilder.menuPage(
    nav: NavController, stop: String = "", noinline content: @Composable (androidx.navigation.NavBackStackEntry) -> Unit,
) = composable<T> { entry ->
    // Its stops start from Home: none before it is there (Settings and plugins opened from the offline page).
    val signedIn = remember { nav.currentBackStack.value.any { it.destination.hasRoute(HomeRoute::class) } }
    if (signedIn) dev.raven.tv.ui.home.CalledMenu(stop) { content(entry) } else content(entry)
}

private val catalogJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

@Composable
fun RavenNavHost(container: AppContainer, requests: kotlinx.coroutines.flow.MutableStateFlow<TvRequest?> = kotlinx.coroutines.flow.MutableStateFlow(null)) {
    var start by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(Unit) {
        val state = container.server.restoreSession()
        start = when {
            container.shouldPickProfile(state) -> ProfilesRoute
            state == SessionState.VALID -> { container.onSignedIn(); HomeRoute }
            state == SessionState.UNREACHABLE -> OfflineRoute
            // Refused: the server and account are known, so they're brought back, never asked for.
            else -> container.refusedAccount()?.let { ComeBackRoute(it, picked = false) } ?: ConnectRoute
        }
    }

    val startRoute = start
    if (startRoute == null) {
        Splash()
        return
    }

    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val account by container.account.collectAsState()
    // Every "play this item" goes through plugin guards first; queues (playlists) don't.
    // Before a title starts from the top: the user's pre-rolls (verse, scene, intros), when switched on.
    val displayPrefs by androidx.compose.runtime.rememberUpdatedState(dev.raven.tv.ui.components.LocalDisplayPrefs.current)
    val context = androidx.compose.ui.platform.LocalContext.current
    // Songs go to the listening player (which carries on while browsing), anything else to the player.
    fun listen(items: List<dev.raven.core.model.MediaItem>, start: Int = 0, shuffle: Boolean = false) {
        val listening = container.listening
        if (listening != null && items.isNotEmpty() && items.all { it.kind == dev.raven.core.model.ItemKind.AUDIO }) {
            listening.play(items, start, shuffle)
            nav.navigate(NowPlayingRoute) { launchSingleTop = true; RollingOn.inPlace(this) }
        } else nav.playQueue((if (shuffle) items.drop(start).shuffled() else items.drop(start)).map { it.id })
    }
    // To the player, by way of the user's pre-rolls when it starts from the top.
    suspend fun toPlayer(item: dev.raven.core.model.MediaItem, fromStart: Boolean) {
        val steps = timing("pre-rolls", { what, ms -> container.playAhead.waited(item.id, what, ms) }) {
            dev.raven.tv.ui.preroll.planPrerolls(container, context, item, displayPrefs.prerolls, fromStart)
        }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (steps.isEmpty()) nav.navigate(PlayerRoute(item.id, fromStart), RollingOn.inPlace)
        else { dev.raven.tv.ui.preroll.PrerollPlan.steps = steps; nav.navigate(PrerollRoute(item.id, fromStart), RollingOn.inPlace) }
    }
    // To the player at once as Play is pressed, and on from one to the next, never by way of the page underneath.
    val rolling = remember(nav) { RollingOn(nav, onGivenUp = { container.groupSessions.leave() }) }
    val gate = rememberPlaybackGate(container.plugins, container::playStartMs, container::playTurnedDown, unlock = { container.mayPlay(it) }, episodeOf = { container.episodeToPlay(it) },
        cover = rolling::open, covered = rolling::shown, ahead = { item, pressed, from -> container.playAhead.begin(item.id, pressed, from) },
        waited = { item, what, ms -> container.playAhead.waited(item.id, what, ms) }) { item, fromStart, startMs ->
        // A book opens in the reader, from wherever Play was pressed.
        if (item.kind == dev.raven.core.model.ItemKind.BOOK) nav.navigate(ComicRoute(item.id), RollingOn.inPlace)
        // A book carries on where it was left in the listening player.
        else if (item.kind == dev.raven.core.model.ItemKind.AUDIOBOOK && container.listening != null) {
            container.listening!!.play(listOf(item), startMs = if (fromStart || item.user.played) 0L else item.user.positionMs)
            nav.navigate(NowPlayingRoute) { launchSingleTop = true; RollingOn.inPlace(this) }
        }
        // A song plays in the listening player, its album queued around it.
        else if (item.kind == dev.raven.core.model.ItemKind.AUDIO && container.listening != null) {
            val album = item.albumId?.let { runCatching { container.server.albumTracks(it) }.getOrNull() }.orEmpty()
            listen(album.ifEmpty { listOf(item) }, album.indexOfFirst { it.id == item.id }.coerceAtLeast(0))
        }
        else if (startMs != null) nav.navigate(PlayerRoute(item.id, fromStart = false, startMs = startMs), RollingOn.inPlace)
        // After a break, the Catch up page first.
        else if (!fromStart && timing("catch up", { what, ms -> container.playAhead.waited(item.id, what, ms) }) { container.catchUpDue(item) }) nav.navigate(CatchUpRoute, RollingOn.inPlace)
        else toPlayer(item, fromStart)
    }
    // The TV screens of plugins that are switched on.
    val enabledIds by container.plugins.enabledIds.collectAsState(emptySet())
    val enabledPlugins = remember(enabledIds) { TV_PLUGIN_UI.filter { it.pluginId in enabledIds } }
    val playerPanels = remember(enabledPlugins) { enabledPlugins.filterIsInstance<PlayerPanel>() }
    val pluginContext = remember(container, gate) { PluginContext(container) { item, ms -> gate.play(item, startMs = ms) } }
    // Display choices belong to the signed-in user, known only after sign-in.
    val backEntry by nav.currentBackStackEntryAsState()
    val userId = remember(backEntry) { container.server.userId }
    // How smoothly each screen draws (Send device report, "Screen drawing across the app"): every
    // frame of the window, put down to the screen showing. The player keeps its own, by what's open.
    val screenNow = remember { arrayOf("Home") }
    screenNow[0] = screenName(backEntry?.destination?.route)
    val drawingView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(drawingView) {
        val activity = drawingView.context.findActivityOrNull()
        val window = activity?.window
        // The playback report says what rate the screens were drawn at, and whether a film's rate was kept.
        activity?.let { a -> container.displayNow = { dev.raven.tv.ui.player.displayNow(a) } }
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            if (!metrics.isFirst() && screenNow[0] != PLAYER_SCREEN) {
                val hz = drawingView.display?.refreshRate?.takeIf { it > 1f } ?: 60f
                container.screenDrawing.record(screenNow[0], metrics, hz)
            }
        }
        runCatching { window?.addOnFrameMetricsAvailableListener(listener, android.os.Handler(android.os.Looper.getMainLooper())) }
        onDispose {
            runCatching { window?.removeOnFrameMetricsAvailableListener(listener) }
            container.displayNow = { null }
        }
    }
    // The main menu: the same stops on every top-level page (Home, libraries, custom pages).
    // Going somewhere from it starts from Home, so Back always leads home.
    val libraries = dev.raven.tv.ui.home.rememberLibraries(container)
    val customPages = rememberCustomPages(container)
    val fromHome: androidx.navigation.NavOptionsBuilder.() -> Unit = { popUpTo(HomeRoute); launchSingleTop = true }
    // A long press on "Switch user" in the menu: switch from right there.
    var quickSwitch by remember { mutableStateOf(false) }
    // A user chosen in the account panel: switched to in one press (their PIN first if they have one).
    var switchTo by remember { mutableStateOf<dev.raven.core.model.SavedAccount?>(null) }
    // The household's channels: the server's Companion plugin has them and the Channels plugin is on.
    val companion by container.companion.collectAsState()
    val channelsOn = companion?.features?.contains(dev.raven.core.channels.ChannelsPlugin.FEATURE) == true &&
        dev.raven.core.channels.ChannelsPlugin.id in enabledIds
    // Watch partners: the server's Companion plugin has them and the plugin is on.
    val partnersOn = companion?.features?.contains(dev.raven.core.partners.WatchPartners.FEATURE) == true &&
        dev.raven.core.partners.WatchPartnersPlugin.ID in enabledIds
    // The menu's Watch groups stop: with the Companion's watch groups and at least one group.
    val partnersInfo by container.partners.collectAsState()
    val watchGroupsOn = partnersOn && partnersInfo?.groups.orEmpty().isNotEmpty()
    // The Watching together row's cards: handled (and the row shown) unless Watch groups is off here or the
    // server is known to lack it; before its answer this run the row shows at once, as it loaded.
    val togetherRowOn = dev.raven.core.partners.WatchPartnersPlugin.ID in enabledIds &&
        (companion == null || companion?.features?.contains(dev.raven.core.partners.WatchPartners.FEATURE) == true)
    // Playlists added to the menu (stored with the display settings).
    val storedPrefs by remember(userId) { userId?.let { container.displaySettings.prefs(it) } ?: kotlinx.coroutines.flow.flowOf(dev.raven.core.pages.DisplayPrefs()) }
        .collectAsState(dev.raven.core.pages.DisplayPrefs())
    val menuPlaylists = storedPrefs.menuPlaylists
    // Each page's sections (Home's pinned pages, each library's tabs) for the menu, from what's stored.
    val menuSections = dev.raven.tv.ui.home.rememberMenuSections(container, libraries, customPages, storedPrefs.homePlaylists)
    // A library the menu shows with nothing kept fetches its newest titles once, when landed on there.
    val menuPreviewFetch = dev.raven.tv.ui.home.rememberMenuPreviewFetch(container, libraries)
    // A section chosen in the menu for a page that isn't open: that page opens on it.
    val startSection = remember { dev.raven.tv.ui.home.StartSection() }
    // Customize asked for from Settings (or Home's own panel, for title pages): it opens on the page itself.
    val customizeDoor = remember { dev.raven.tv.ui.pages.CustomizeDoor() }
    val openPlace: (dev.raven.core.settings.SettingsPlace) -> Unit = { place ->
        val asked = dev.raven.tv.ui.pages.CustomizeDoor.leadsTo(place)
        if (asked == null) nav.openSettingsPlace(place, container) else scope.launch {
            // Title pages: on the newest film (else show) this profile may see; Home when the library has none.
            val title = if (asked.first == dev.raven.core.pages.PageKeys.DETAILS) dev.raven.android.titleToCustomize(container) else null
            if (title != null) { customizeDoor.ask(asked.first, asked.second); nav.openItem(title) }
            else {
                customizeDoor.ask(dev.raven.core.pages.PageKeys.HOME, if (asked.first == dev.raven.core.pages.PageKeys.HOME) asked.second else dev.raven.tv.ui.pages.CustomizePlace())
                val atHome = nav.currentBackStackEntry?.destination?.hasRoute(HomeRoute::class) == true
                if (!atHome && !nav.popBackStack(HomeRoute, inclusive = false)) nav.navigate(HomeRoute) { launchSingleTop = true }
            }
        }
    }
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    val saySection = dev.raven.android.words.rememberSay(*dev.raven.core.pages.PageSections.labelKeys)
    val menuCatalog = remember(libraries, customPages, nav, channelsOn, watchGroupsOn, menuPlaylists, menuSections, saySection, menuPreviewFetch) {
        dev.raven.tv.ui.home.menuCatalog(
            resources, libraries, customPages, playlists = menuPlaylists, sections = menuSections, say = saySection, actions =
            dev.raven.tv.ui.home.MenuActions(
                onSearch = { nav.navigate(SearchRoute(), fromHome) },
                onHome = {
                    // Already home: nothing to do (popping to Home from Home pops nothing, and
                    // navigating would stack a second Home).
                    val atHome = nav.currentBackStackEntry?.destination?.hasRoute(HomeRoute::class) == true
                    if (!atHome && !nav.popBackStack(HomeRoute, inclusive = false)) nav.navigate(HomeRoute) { launchSingleTop = true }
                },
                onLibrary = { lib -> nav.navigate(LibraryRoute(lib.id), fromHome) },
                onPage = { id -> nav.navigate(CustomPageRoute(id), fromHome) },
                onPages = { nav.navigate(PagesRoute, fromHome) },
                onChannels = if (channelsOn) ({ nav.navigate(ChannelsRoute, fromHome) }) else null,
                onTonight = { nav.navigate(MovieNightRoute, fromHome) },
                // One group: straight to its page; more: the list of them.
                onWatchGroups = if (watchGroupsOn) ({
                    val groups = container.partners.value?.whole.orEmpty()
                    if (groups.size == 1) nav.navigate(GroupRoute(groups.single().id), fromHome) else nav.navigate(WatchGroupsRoute, fromHome)
                }) else null,
                onComingUp = { nav.navigate(ComingUpRoute, fromHome) },
                onComics = { nav.navigate(CatalogsRoute, fromHome) },
                onSettings = { nav.navigate(SettingsHubRoute, fromHome) },
                onProfiles = { nav.navigate(ProfilesRoute) },
                onYou = { nav.navigate(YouRoute, fromHome) },
                onQuickSwitch = { quickSwitch = true },
                onNowPlaying = { nav.navigate(NowPlayingRoute) { launchSingleTop = true } },
                onMore = { nav.navigate(MoreRoute, fromHome) },
                onPlaylist = { id -> nav.navigate(PlaylistRoute(id), fromHome) },
                onTitle = { item -> nav.openItem(item) },
                onPlayTitle = { item -> if (item.isPlayable || dev.raven.core.playback.PlayTargets.needsEpisode(item)) gate.play(item) else nav.openItem(item) },
                onPreviewWanted = menuPreviewFetch,
                onSection = { stop, section ->
                    startSection.set(stop, section)
                    if (stop == dev.raven.core.pages.MenuStops.HOME) {
                        val atHome = nav.currentBackStackEntry?.destination?.hasRoute(HomeRoute::class) == true
                        if (!atHome && !nav.popBackStack(HomeRoute, inclusive = false)) nav.navigate(HomeRoute) { launchSingleTop = true }
                    } else libraries.firstOrNull { dev.raven.core.pages.MenuStops.library(it.id) == stop }?.let { nav.navigate(LibraryRoute(it.id), fromHome) }
                },
                onSignOut = {
                    // On a child's profile, the parent PIN first.
                    container.childTime.leave {
                        scope.launch {
                            container.signOut()
                            val next: Any = if (container.server.savedAccounts().isNotEmpty()) ProfilesRoute else ConnectRoute
                            nav.navigate(next) { popUpTo(0) { inclusive = true } }
                        }
                    }
                },
            ),
        )
    }
    // A playlist's page: on its own (PlaylistRoute) or as a section of Home (pinned), with pinning in its More.
    fun savePrefs(change: (dev.raven.core.pages.DisplayPrefs) -> dev.raven.core.pages.DisplayPrefs) = container.changePrefs(change)
    val playlistPage: @Composable (playlistId: String, header: (@Composable () -> Unit)?, at: String?, from: String?, onTop: (Boolean) -> Unit, onDeleted: () -> Unit) -> Unit = { playlistId, header, at, from, onTop, onDeleted ->
            // Entered from a watch group (PlaylistRoute.group): its parts open in the group.
            val openGroup = LocalOpenGroup.current
            val pinning = dev.raven.tv.ui.playlist.PlaylistPinning(
                onHome = dev.raven.core.playlists.PlaylistRuns.playlist(playlistId) in storedPrefs.homePlaylists,
                inMenu = dev.raven.core.playlists.PlaylistRuns.playlist(playlistId) in storedPrefs.menuPlaylists,
                setHome = { id, name, on -> savePrefs { p -> p.copy(homePlaylists = if (on) p.homePlaylists + (id to name) else p.homePlaylists - id) } },
                setMenu = { id, name, on -> savePrefs { p -> p.copy(menuPlaylists = if (on) p.menuPlaylists + (id to name) else p.menuPlaylists - id) } },
            )
            dev.raven.tv.ui.playlist.PlaylistScreen(
                repository = container.server,
                settings = container.displaySettings,
                playlists = container.playlists,
                playlistId = playlistId,
                onPlayQueue = { items ->
                    // Shuffled from a playlist's or collection's page: what's ahead of the user in it asked about first.
                    if (items.firstOrNull()?.let { it.playlistId ?: it.collectionId } != null) gate.shuffle(items) { listen(it) } else listen(items)
                },
                // Opened from the playlist: plays from its page stay sittings of the playlist.
                onOpen = { item -> nav.openItem(item.copy(playlistId = item.playlistId ?: playlistId), openGroup ?: item.watchGroupId) },
                onDeleted = onDeleted,
                header = header,
                pinning = pinning,
                focusOn = at,
                from = from,
                onTop = onTop,
                onContinue = { pl, next, rest ->
                    scope.launch {
                        // Played through as a queue: each one a sitting of the playlist.
                        rest.forEach { container.playlists.startedFrom(pl.id, it.id) }
                        nav.playQueue(rest.map { it.id })
                    }
                },
                onCatchUp = { pl, next -> container.openingCatchUp(next, pl.id); nav.navigate(CatchUpRoute) },
                onStoryOrder = { id, on -> scope.launch { container.setRecapPlaylist(id, on) } },
                onPlayFrom = { pl, item ->
                    scope.launch {
                        // Watched in a group: the play is the group's; else a sitting of the playlist (both said as it starts, `playStartMs`).
                        if (openGroup == null) container.playlists.startedFrom(pl.id, item.id)
                        gate.play(item.copy(playlistId = pl.id, watchGroupId = openGroup))
                    }
                },
            )
    }
    ProvideDisplayPrefs(container, userId) {
    RavenTheme {
    androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.playlist.LocalOpenWatchOrders provides { nav.navigate(WatchOrdersRoute) },
        dev.raven.tv.ui.pages.LocalOpenSettings provides { place -> openPlace(place) }, dev.raven.tv.ui.home.LocalMenuCatalog provides menuCatalog, dev.raven.tv.ui.home.LocalStartSection provides startSection, dev.raven.tv.ui.pages.LocalCustomizeDoor provides customizeDoor, dev.raven.tv.ui.home.LocalSwitchTo provides { a -> switchTo = a }) {
    NavHost(
        navController = nav,
        startDestination = startRoute,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) {
        composable<ProfilesRoute> {
            // Opened from inside the app on a child's profile: the parent PIN first (not at startup's "Who's watching?").
            val inside = remember { nav.previousBackStackEntry != null }
            val screen: @Composable () -> Unit = {
                dev.raven.tv.ui.profiles.ProfilesScreen(
                    container,
                    onOpened = { nav.navigate(HomeRoute) { popUpTo(0) { inclusive = true } } },
                    onSignInAgain = { a -> nav.navigate(ComeBackRoute(a, picked = true)) },
                    onAdd = { nav.navigate(ConnectRoute) },
                )
            }
            if (inside) dev.raven.tv.ui.family.ParentOnlyOnChild(container, onRefused = { nav.popBackStack() }, content = screen) else screen()
        }
        composable<ConnectRoute> {
            ConnectScreen(
                repository = container.server,
                onConnected = { url, name -> nav.navigate(LoginRoute(url, name)) },
            )
        }
        composable<ComeBackRoute> { entry ->
            val route = entry.toRoute<ComeBackRoute>()
            dev.raven.tv.ui.login.ComeBackScreen(
                container, route,
                onBack = {
                    scope.launch {
                        // A locked account still asks for its PIN when it came back at start.
                        val next: Any = if (!route.picked && container.shouldPickProfile(SessionState.VALID)) ProfilesRoute else HomeRoute
                        nav.navigate(next) { popUpTo(0) { inclusive = true } }
                    }
                },
                onSignIn = { nav.navigate(LoginRoute(route.serverUrl, route.serverName, route.userName)) },
            )
        }
        composable<LoginRoute> { entry ->
            val route = entry.toRoute<LoginRoute>()
            LoginScreen(
                repository = container.server,
                serverUrl = route.serverUrl,
                serverName = route.serverName,
                userName = route.userName,
                onLoggedIn = {
                    scope.launch { container.onSignedIn() }
                    nav.navigate(HomeRoute) { popUpTo(0) { inclusive = true } }
                },
            )
        }
        composable<HomeRoute> {
            dev.raven.tv.ui.watchlists.ProvideWatchlistNames(container, onOpen = { nav.navigate(WatchlistRoute(it)) }, onOpenTitle = { nav.openItem(it) }, onManage = { nav.navigate(ManageItemRoute(it)) }) {
            dev.raven.tv.ui.partners.TogetherHost(container, togetherRowOn, onPlay = { item -> gate.play(item) }, onOpenShow = { id, group -> nav.openDetails(DetailsRoute(id, group = group)) }, onOpenGroup = { group, title -> nav.navigate(GroupRoute(group, title)) }) {
            HomeScreen(
                repository = container.server,
                displaySettings = container.displaySettings,
                onOpen = nav::openItem,
                onPlay = { item -> gate.play(item) },
                onOffline = { nav.navigate(OfflineRoute) { popUpTo(0) { inclusive = true } } },
                changes = container.serverChanges,
                dataCache = container.dataCache,
                customPages = customPages,
                playlistPage = { id, header -> playlistPage(id, header, null, null, {}) { savePrefs { p -> p.copy(homePlaylists = p.homePlaylists - id, menuPlaylists = p.menuPlaylists - id) } } },
                onSignOut = {
                    // On a child's profile, the parent PIN first.
                    container.childTime.leave {
                        scope.launch {
                            container.signOut()
                            val next: Any = if (container.server.savedAccounts().isNotEmpty()) ProfilesRoute else ConnectRoute
                            nav.navigate(next) { popUpTo(0) { inclusive = true } }
                        }
                    }
                },
            )
            }
            }
        }
        menuPage<DetailsRoute>(nav) { entry ->
            // A locked title's page asks for the parent PIN first (it can be opened from a link or notification).
            dev.raven.tv.ui.family.UnlockedOnly(container.family, entry.toRoute<DetailsRoute>().itemId, load = { container.server.getItem(it) }, onRefused = { nav.popBackStack() }, quick = true) {
            // Theme music while on details pages (on by default on TV).
            val themeOn = dev.raven.tv.ui.components.LocalDisplayPrefs.current.themeMusic ?: true
            val themeId = entry.toRoute<DetailsRoute>().itemId
            androidx.compose.runtime.DisposableEffect(themeId, themeOn) {
                if (themeOn) container.themeMusic.show(themeId) else container.themeMusic.stop()
                onDispose { container.themeMusic.hide(themeId) }
            }
            val route = entry.toRoute<DetailsRoute>()
            // Manage: admins, and metadata editors for titles in their libraries (the Companion says).
            val canManage by androidx.compose.runtime.produceState(account?.isAdmin == true, route.itemId, account) {
                value = container.canManageMetadata(route.itemId)
            }
            // Group (entered from a watch group, or picked in the page's pill) or Individual: the page's marks and plays follow it.
            var viewing by androidx.compose.runtime.saveable.rememberSaveable(route.itemId) { androidx.compose.runtime.mutableStateOf(container.playlists.viewingOf(route.itemId, route.group, route.playlist)) }
            // A show being watched again: its rewatch; from a watchlist: its place there; else the user's own marks.
            val records by container.playlists.recordsNow.collectAsState()
            val rewatch = container.playlists.shownApart(records, viewing)
            val inGroup = viewing?.takeUnless(dev.raven.core.playlists.PlaylistRuns::isApart)
            val from = rewatch?.playlistId ?: route.playlist?.takeUnless(dev.raven.core.playlists.PlaylistRuns::isApart)
            dev.raven.tv.ui.partners.ProvideGroupMarks(container, inGroup, onSwitch = { viewing = it }, onOpenGroup = { g, t -> nav.navigate(GroupRoute(g, t)) }, rewatch = rewatch) {
            // The cast's faces and cards open each person's page, as Search's people do.
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.details.LocalOpenPerson provides { p -> nav.navigate(PersonRoute(p.id, p.name)) },
                // Its Play counts as this page's does (the group, the playlist it was opened from).
                dev.raven.tv.ui.player.LocalOpenCatchUp provides { next ->
                    val group = (container.detailsOrigin(inGroup, next) as? dev.raven.core.partners.PlayOrigin.GroupCard)?.groupId
                    container.openingCatchUp(next.openedFrom(from, route.collection).copy(watchGroupId = group), from)
                    nav.navigate(CatchUpRoute)
                }) {
            dev.raven.tv.ui.pages.TitlePageFrame {
            DetailsScreen(
                repository = container.server,
                itemId = route.itemId,
                seasonId = route.seasonId,
                // Opened from a watch group's card: its title's parts play (and open) from that card.
                // Opened from a playlist: what plays from here is a sitting of that playlist.
                onPlay = { item, fromStart -> gate.play(item.openedFrom(from, route.collection), fromStart, origin = container.detailsOrigin(inGroup, item)) },
                onPlayFrom = { item, at -> gate.play(item.openedFrom(from, route.collection), startMs = at, origin = container.detailsOrigin(inGroup, item)) },
                onOpen = { item -> nav.openItem(item.openedFrom(from, route.collection), (container.detailsOrigin(inGroup, item) as? dev.raven.core.partners.PlayOrigin.GroupCard)?.groupId) },
                onManage = if (canManage) { id -> nav.navigate(ManageItemRoute(id)) } else null,
                canCollect = account?.canManageCollections == true,
                onPlayQueue = { items ->
                    // Shuffled from a playlist's or collection's page: what's ahead of the user in it asked about first.
                    if (items.firstOrNull()?.let { it.playlistId ?: it.collectionId } != null) gate.shuffle(items) { listen(it) } else listen(items)
                },
                onBrowse = { title, studio, year -> nav.navigate(PersonRoute("", title, studio, year)) },
                checkPlayback = { item -> container.checkPlayback(item.id, item.mediaKind == dev.raven.core.model.MediaKind.AUDIO, item) },
                trackSetup = { item -> container.trackSetup(item) },
                pickTrack = { item, setup, kind, index -> container.pickTrack(item, setup, kind, index) },
                removeMadeTrack = if (account?.isAdmin == true && companion?.features?.contains(dev.raven.core.diagnostics.TrackFixes.FEATURE) == true) ({ item, setup, choice -> container.removeMadeTrack(item, setup, choice) }) else null,
                onArtColor = container::noteShowAccent,
                applyPlaybackFix = { item, fix -> container.applyPlaybackFix(item.id, fix) },
                watchPartners = partnersOn,
                chat = container.detailsChat(inGroup),
                lastSeason = entry.lastSeason().collectAsState().value,
                onShown = { show, season -> nav.noteShown(entry, show, season) },
            )
            }
            }
            }
            }
        }
        composable<ComicRoute> { entry ->
            dev.raven.tv.ui.comics.ComicReaderScreen(
                container, entry.toRoute<ComicRoute>().itemId, onExit = { nav.popBackStack() },
                onNext = { id -> nav.navigate(ComicRoute(id)) { popUpTo<ComicRoute> { inclusive = true } } },
            )
        }
        composable<CatchUpRoute> {
            dev.raven.tv.ui.player.CatchUpScreen(container, onPlay = { ask ->
                nav.popBackStack()
                // It came up as this was being played: straight on. From a page's More: played as from there.
                if (ask.checked) scope.launch { toPlayer(ask.next, false) } else {
                    ask.playlistId?.let { container.playlists.startedFrom(it, ask.next.id) }
                    gate.play(ask.next.copy(playlistId = ask.playlistId ?: ask.next.playlistId))
                }
            }, onWatchFrom = { id, from, to -> nav.navigate(PlayerRoute(id, startMs = from, clipEndMs = to)) }, onBack = { nav.popBackStack() })
        }
        composable<PrerollRoute> { entry ->
            val route = entry.toRoute<PrerollRoute>()
            // Part of the watching: an update waits, and a quality chosen for this sitting stays through it.
            androidx.compose.runtime.DisposableEffect(Unit) {
                container.playersOpen.value++
                onDispose { container.playersOpen.value-- }
            }
            dev.raven.tv.ui.preroll.PrerollScreen(dev.raven.tv.ui.preroll.PrerollPlan.steps, dev.raven.tv.ui.components.LocalDisplayPrefs.current.prerolls) { videos ->
                nav.popBackStack()
                // The intros and own videos play in the player, then the title.
                if (videos.isEmpty()) nav.navigate(PlayerRoute(route.itemId, route.fromStart)) else nav.playQueue(videos.map { it.id } + route.itemId)
            }
        }
        menuPage<PrerollSettingsRoute>(nav) { dev.raven.tv.ui.preroll.PrerollSettingsScreen(container) }
        menuPage<WatchPartnersRoute>(nav) { dev.raven.tv.ui.partners.WatchPartnersScreen(container) }
        composable<WatchGroupsRoute> {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.WATCH_GROUPS, overlay = false) {
                dev.raven.tv.ui.partners.WatchGroupsScreen(container, onOpenGroup = { id -> nav.navigate(GroupRoute(id)) }, onManage = { nav.navigate(WatchPartnersRoute) })
            }
        }
        menuPage<GroupRoute>(nav) { entry ->
            val route = entry.toRoute<GroupRoute>()
            // Plays from the group's page count for the group, as from its card.
            dev.raven.tv.ui.partners.GroupScreen(container, route.groupId, route.titleId, onPlay = { item -> gate.play(item) }, onManage = { nav.navigate(WatchPartnersRoute) }, onLeft = { nav.popBackStack() }, onOpenTitle = { id, group ->
                scope.launch {
                    val title = runCatching { container.server.getItem(id) }.getOrNull()
                    if (title == null) nav.openDetails(DetailsRoute(id, group = group)) else nav.openItem(title, group)
                }
            })
        }
        menuPage<SettingsHubRoute>(nav, dev.raven.core.pages.MenuStops.SETTINGS) { TvSettingsHub(container, nav, scope) }
        menuPage<SettingsRoute>(nav) {
            PlaybackSettingsScreen(container.playbackSettings, container.capabilities, onAdvanced = { nav.navigate(AdvancedPlaybackRoute) }, onEquipment = { nav.navigate(EquipmentRoute) },
                receiverOffers = container::receiverOffers, detectWiring = { container.detectWiring() })
        }
        menuPage<EquipmentRoute>(nav) {
            PlaybackSettingsScreen(container.playbackSettings, container.capabilities, dev.raven.tv.ui.settings.PlaybackPage.EQUIPMENT, receivers = container.receivers, detectWiring = { container.detectWiring() },
                hdmiReport = { container.platform.hdmiReport() }, sendLog = { container.server.sendClientLog(it) })
        }
        menuPage<AdvancedPlaybackRoute>(nav) { PlaybackSettingsScreen(container.playbackSettings, container.capabilities, dev.raven.tv.ui.settings.PlaybackPage.ADVANCED) }
        menuPage<SubtitleSettingsRoute>(nav) { PlaybackSettingsScreen(container.playbackSettings, container.capabilities, dev.raven.tv.ui.settings.PlaybackPage.SUBTITLES) }
        menuPage<UpdatesRoute>(nav) { dev.raven.tv.ui.settings.UpdatesScreen(container.updater, container) }
        composable<OfflineRoute> {
            OfflineScreen(
                repository = container.server,
                screens = enabledPlugins.filterIsInstance<ScreenPlugin>().map { p -> androidx.compose.ui.res.stringResource(p.screenLabel) to { nav.navigate(PluginScreenRoute(p.pluginId)) } },
                onPlugins = { nav.navigate(PluginsRoute) },
                onServers = { nav.navigate(ServerAddressesRoute) },
                onOnline = {
                    scope.launch { container.onSignedIn(offerSetup = false) }
                    nav.navigate(HomeRoute) { popUpTo(0) { inclusive = true } }
                },
                onSignedOut = {
                    scope.launch {
                        val next: Any = container.refusedAccount()?.let { ComeBackRoute(it, picked = false) } ?: ConnectRoute
                        nav.navigate(next) { popUpTo(0) { inclusive = true } }
                    }
                },
            )
        }
        composable<PagesRoute> {
            // A top-level stop like any other: in the menu, themed like the rest.
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.PAGES, overlay = false) {
                PagesScreen(container) { id, editNow -> nav.navigate(CustomPageRoute(id, editNow)) }
            }
        }
        composable<CustomPageRoute> { entry ->
            val route = entry.toRoute<CustomPageRoute>()
            // Laid out like Home: its own layout (full art lays the menu over it).
            val pagePrefs = dev.raven.core.pages.PageLooks.forPage(dev.raven.tv.ui.components.LocalDisplayPrefs.current, dev.raven.core.pages.PageKeys.custom(route.pageId))
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.page(route.pageId), overlay = pagePrefs.tvArrangement.fullArt) { insets ->
                // The Watching together row works here too (its invites, start card and choices), as on Home.
        dev.raven.tv.ui.watchlists.ProvideWatchlistNames(container, onOpen = { nav.navigate(WatchlistRoute(it)) }, onOpenTitle = { nav.openItem(it) }, onManage = { nav.navigate(ManageItemRoute(it)) }) {
                dev.raven.tv.ui.partners.TogetherHost(container, togetherRowOn, onPlay = { item -> gate.play(item) }, onOpenShow = { id, group -> nav.openDetails(DetailsRoute(id, group = group)) }, onOpenGroup = { group, title -> nav.navigate(GroupRoute(group, title)) }) {
                    val stop = dev.raven.core.pages.MenuStops.page(route.pageId)
                    CustomPageScreen(container, route.pageId, route.editNow, onOpen = nav::openItem, onPlay = { item -> gate.play(item) }, onDeleted = { nav.popBackStack() }, insets = insets,
                        // In the menu itself (not More, not hidden); taking it out hides it there (Your pages still lists it).
                        inMenu = stop in menuCatalog.stopIds(storedPrefs),
                        setMenu = { on ->
                            savePrefs { p ->
                                val place = if (on) dev.raven.core.pages.StopPlace.MENU else dev.raven.core.pages.StopPlace.HIDDEN
                                dev.raven.core.pages.MenuLayout.setPlace(p, stop, place, menuCatalog.arranged(p), menuCatalog.moreArranged(p))
                            }
                        },
                    )
                }
        }
            }
        }
        menuPage<DisplaySettingsRoute>(nav) { DisplaySettingsScreen(container, onMenuStops = { nav.navigate(MenuStopsRoute) }, onCustomize = { openPlace(dev.raven.core.settings.SettingsPlace.CUSTOMIZE) }, onProfile = { nav.navigate(DisplayProfilesRoute) }) }
        menuPage<EffectsSettingsRoute>(nav) { dev.raven.tv.ui.effects.EffectsSettingsScreen(container) }
        menuPage<WhileWatchingRoute>(nav) { DisplaySettingsScreen(container, dev.raven.tv.ui.pages.DisplayPage.WATCHING, onPrerolls = { nav.navigate(PrerollSettingsRoute) }) }
        menuPage<LicensesRoute>(nav) { dev.raven.tv.ui.settings.LicensesScreen() }
        menuPage<PrivacyRoute>(nav) { dev.raven.tv.ui.settings.PrivacyScreen() }
        menuPage<SpeedCheckRoute>(nav) { dev.raven.tv.ui.settings.SpeedCheckScreen(container) }
        menuPage<RestoreMarksRoute>(nav) { dev.raven.tv.ui.settings.RestoreMarksScreen(container) }
        menuPage<QueryAnalyzerRoute>(nav) { dev.raven.tv.ui.settings.QueryAnalyzerScreen(container) }
        menuPage<StatsRoute>(nav) {
            val groups by container.partners.collectAsState()
            dev.raven.tv.ui.settings.StatsScreen(container.server, groups)
        }
        menuPage<YouRoute>(nav) {
            dev.raven.tv.ui.home.YouScreen(container, dev.raven.tv.ui.home.YouActions(
                    onYear = { nav.navigate(StatsRoute) },
                    onComingUp = { nav.navigate(ComingUpRoute) },
                    onTrips = { nav.navigate(TripsRoute) },
                    onWatchlists = { nav.navigate(WatchlistsRoute) },
                    onDiary = if (companion?.features?.contains(dev.raven.core.diary.Diary.FEATURE) == true) ({ nav.navigate(DiaryRoute) }) else null,
                    // As the menu's stop: one group opens its page, more (or none yet) the list.
                    onWatchGroups = if (partnersOn) ({
                        val groups = container.partners.value?.whole.orEmpty()
                        if (groups.size == 1) nav.navigate(GroupRoute(groups.single().id)) else nav.navigate(WatchGroupsRoute)
                    }) else null,
            ))
        }
        menuPage<WatchlistsRoute>(nav) { dev.raven.tv.ui.watchlists.WatchlistsScreen(container) { id -> nav.navigate(WatchlistRoute(id)) } }
        menuPage<WatchlistRoute>(nav) { entry ->
            dev.raven.tv.ui.watchlists.WatchlistScreen(container, entry.toRoute<WatchlistRoute>().listId, onPlay = { gate.play(it) }, onOpen = { nav.openItem(it) }, onGone = { nav.popBackStack() })
        }
        menuPage<TripsRoute>(nav) { dev.raven.tv.ui.settings.TripsScreen(container) { id -> nav.navigate(TripRoute(id)) } }
        menuPage<TripRoute>(nav) { entry -> dev.raven.tv.ui.settings.TripScreen(container, entry.toRoute<TripRoute>().tripId) { nav.popBackStack() } }
        menuPage<DiaryRoute>(nav) {
            val groups by container.partners.collectAsState()
            dev.raven.tv.ui.settings.DiaryScreen(container.server, groups)
        }
        composable<ComingUpRoute> {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.COMING_UP, overlay = false) {
                dev.raven.tv.ui.home.ComingUpScreen(container, onOpenShow = { nav.openDetails(DetailsRoute(it)) }, onOpenGroup = { group, title -> nav.navigate(GroupRoute(group, title)) }, onOpenPlaylist = { id, at -> nav.navigate(PlaylistRoute(id, at = at)) })
            }
        }
        menuPage<ServerSettingsRoute>(nav) { dev.raven.tv.ui.settings.ServerSettingsScreen(container) }
        menuPage<DisplayProfilesRoute>(nav) {
            dev.raven.tv.ui.family.ParentOnlyOnChild(container, onRefused = { nav.popBackStack() }) { dev.raven.tv.ui.settings.DisplayProfilesScreen(container) }
        }
        menuPage<FamilyRoute>(nav) { dev.raven.tv.ui.family.FamilyScreen(container, onBack = { nav.popBackStack() }) }
        menuPage<DeviceBackupRoute>(nav) { dev.raven.tv.ui.settings.DeviceBackupScreen(container.backups) }
        menuPage<ServerAddressesRoute>(nav) {
            dev.raven.tv.ui.settings.ServersScreen(
                container,
                onSwitch = { server ->
                    scope.launch {
                        // A single unlocked account opens straight away; otherwise pick on the profiles screen.
                        val only = server.accounts.singleOrNull()
                        if (only != null && !container.profiles.hasPin(only.key) && container.switchAccount(only.key) == dev.raven.core.model.SessionState.VALID) {
                            nav.navigate(HomeRoute) { popUpTo(0) { inclusive = true } }
                        } else {
                            nav.navigate(ProfilesRoute)
                        }
                    }
                },
                onAdd = { nav.navigate(ConnectRoute) },
            )
        }
        menuPage<MenuStopsRoute>(nav) { dev.raven.tv.ui.settings.MenuStopsScreen(container) }
        menuPage<ManageItemRoute>(nav) { entry ->
            val route = entry.toRoute<ManageItemRoute>()
            ManageItemScreen(
                container.server, route.itemId, images = route.images, fixRun = if (route.run) container.imageFixRun else emptyList(),
                themePreview = { id, on -> if (on) container.themeMusic.show(id) else container.themeMusic.stop() },
                asEditor = account?.isAdmin != true,
                creditsCheck = account?.isAdmin == true && companion?.features?.contains(dev.raven.core.playback.CreditsReport.FEATURE) == true,
            )
        }
        menuPage<ServerAdminRoute>(nav) {
            ServerAdminScreen(container.server, metadataEditors = account?.isAdmin == true && companion?.features?.contains(dev.raven.core.admin.MetadataEditors.FEATURE) == true, onOpenTask = { nav.navigate(ScheduledTaskRoute(it)) })
        }
        menuPage<WatchOrdersRoute>(nav) { dev.raven.tv.ui.playlist.WatchOrdersScreen(container, onOpen = nav::openItem) }
        composable<WatchOrderSettingsRoute> { dev.raven.tv.ui.settings.WatchOrderSettingsScreen(container) }
        menuPage<HouseholdDevicesRoute>(nav) { dev.raven.tv.ui.settings.HouseholdDevicesScreen(container, onOpen = { nav.openDetails(DetailsRoute(it)) }) }
        menuPage<GuideRoute>(nav) { dev.raven.tv.ui.settings.GuideScreen(admin = account?.isAdmin == true, onOpen = { openPlace(it) }) }
        composable<TvCheckRoute> { e ->
            val r = e.toRoute<TvCheckRoute>()
            dev.raven.tv.ui.settings.TvCheckScreen(container, start = r.run != null, onlyNew = r.onlyNew, phone = r.run?.let { dev.raven.tv.ui.settings.WatchingPhone(r.phone, it, r.phoneName) })
        }
        menuPage<CheckupRoute>(nav) {
            dev.raven.tv.ui.settings.CheckupScreen(
                container,
                onYourSetup = { nav.navigate(YourSetupRoute) },
                onOpen = { part ->
                    when (part) {
                        dev.raven.core.setup.CheckupPart.SPEAKERS -> nav.navigate(EquipmentRoute)
                        dev.raven.core.setup.CheckupPart.PLAYBACK_TEST -> nav.navigate(PlaybackTestRoute)
                        dev.raven.core.setup.CheckupPart.TV_CHECK -> nav.navigate(TvCheckRoute())
                        dev.raven.core.setup.CheckupPart.SOUND_TIMING -> nav.navigate(SoundTimingRoute())
                        dev.raven.core.setup.CheckupPart.AUDIO_SYNC -> Unit
                    }
                },
                onFromPlays = { nav.navigate(SettingsRoute) },
                onRunDue = { nav.navigate(CheckupRunRoute) },
                onFormats = { nav.navigate(DevicePlaysRoute) },
                onPlace = { openPlace(it) },
            )
        }
        menuPage<YourSetupRoute>(nav) { dev.raven.tv.ui.settings.YourSetupScreen(container, onTvCheck = { nav.navigate(TvCheckRoute()) }, onDevicePlays = { nav.navigate(DevicePlaysRoute) }) }
        menuPage<DevicePlaysRoute>(nav) { dev.raven.tv.ui.settings.DevicePlaysScreen(container, onFormats = { nav.navigate(AdvancedPlaybackRoute) }, onSubtitles = { nav.navigate(SubtitleSettingsRoute) }) }
        composable<CheckupRunRoute> { dev.raven.tv.ui.settings.CheckupRunScreen(container, onDone = { nav.popBackStack() }) }
        composable<SyncClipRoute> { e ->
            val r = e.toRoute<SyncClipRoute>()
            dev.raven.tv.ui.settings.SyncClipScreen(container, r.clipId, r.run, r.phone, r.fps, r.itemId?.let { dev.raven.tv.ui.settings.LibrarySound(it, r.startMs, r.durationMs) }) { nav.popBackStack() }
        }
        composable<SoundTimingRoute> { e -> dev.raven.tv.ui.settings.SoundTimingScreen(container, start = e.toRoute<SoundTimingRoute>().start) }
        menuPage<ImagesOverviewRoute>(nav) {
            dev.raven.tv.ui.settings.ImagesOverviewScreen(container, onManage = { nav.navigate(ManageItemRoute(it, images = true)) }, onFixRun = { nav.navigate(ManageItemRoute(it, images = true, run = true)) })
        }
        menuPage<ServerStatsRoute>(nav) { dev.raven.tv.ui.settings.ServerStatsScreen(container, onOpen = { nav.openDetails(DetailsRoute(it)) }, onFreeSpace = { nav.navigate(FreeSpaceRoute) }) }
        menuPage<FreeSpaceRoute>(nav) { dev.raven.tv.ui.settings.FreeSpaceScreen(container, onOpen = { nav.openDetails(DetailsRoute(it)) }) }
        menuPage<ScheduledTasksRoute>(nav) { dev.raven.tv.ui.settings.ScheduledTasksScreen(container, onOpen = { nav.navigate(ScheduledTaskRoute(it)) }) }
        menuPage<ScheduledTaskRoute>(nav) { e -> dev.raven.tv.ui.settings.ScheduledTaskScreen(container, e.toRoute<ScheduledTaskRoute>().id, onOpenTitle = { nav.openDetails(DetailsRoute(it)) }) }
        menuPage<SkipMarksRoute>(nav) { dev.raven.tv.ui.settings.SkipMarksScreen(container, onOpen = { nav.navigate(SkipDetailRoute(it)) }) }
        menuPage<SkipDetailRoute>(nav) { e -> dev.raven.tv.ui.settings.SkipDetailScreen(container, e.toRoute<SkipDetailRoute>().itemId) }
        menuPage<PlaybackOverviewRoute>(nav) {
            dev.raven.tv.ui.settings.PlaybackOverviewScreen(
                container,
                onOpen = { nav.openDetails(DetailsRoute(it)) },
                // Test plays go straight to the player: no guards, Catch up or pre-rolls.
                onTest = { ids -> ids.firstOrNull()?.let { nav.navigate(PlayerRoute(it, queue = ids.drop(1).joinToString(","), test = true)) } },
            )
        }
        menuPage<LibraryHealthRoute>(nav) {
            dev.raven.tv.ui.settings.LibraryHealthScreen(container, onOpen = { nav.openDetails(DetailsRoute(it)) }, onManage = { nav.navigate(ManageItemRoute(it)) })
        }
        menuPage<SearchRoute>(nav, dev.raven.core.pages.MenuStops.SEARCH) { entry ->
            val route = entry.toRoute<SearchRoute>()
            dev.raven.tv.ui.search.SearchScreen(
                repository = container.server,
                history = container.searchHistory,
                initialQuery = route.query,
                startWithVoice = route.voice,
                onOpen = nav::openItem,
                onPerson = { p -> nav.navigate(PersonRoute(p.id, p.name)) },
                areas = container::searchAreas,
                onPlay = { item -> scope.launch { gate.play(item) } },
                linesOn = companion?.features?.contains(dev.raven.core.lines.SpokenLines.FEATURE) == true,
                onPlayLine = { line ->
                    scope.launch {
                        runCatching { container.server.getItem(line.itemId) }.getOrNull()?.let { gate.play(it, startMs = dev.raven.core.lines.SpokenLines.startAt(line)) }
                    }
                },
            )
        }
        menuPage<PersonRoute>(nav) { entry ->
            val route = entry.toRoute<PersonRoute>()
            dev.raven.tv.ui.search.PersonScreen(container.server, dev.raven.core.model.Person(route.personId, route.name), onOpen = nav::openItem, studio = route.studio, year = route.year, displaySettings = container.displaySettings)
        }
        composable<CatalogsRoute> {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.COMICS, overlay = false) {
                dev.raven.tv.ui.comics.CatalogsScreen(container, onOpen = { id -> nav.navigate(CatalogFeedRoute(id)) })
            }
        }
        menuPage<CatalogFeedRoute>(nav) { entry ->
            val route = entry.toRoute<CatalogFeedRoute>()
            dev.raven.tv.ui.comics.CatalogFeedScreen(
                container, route.catalogId, route.target,
                onOpen = { target -> nav.navigate(CatalogFeedRoute(route.catalogId, target)) },
                onRead = { book -> nav.navigate(CatalogBookRoute(route.catalogId, catalogJson.encodeToString(dev.raven.core.catalogs.CatalogBook.serializer(), book))) },
            )
        }
        menuPage<CatalogBookRoute>(nav) { entry ->
            val route = entry.toRoute<CatalogBookRoute>()
            dev.raven.tv.ui.comics.CatalogReaderScreen(container, route.catalogId, catalogJson.decodeFromString(dev.raven.core.catalogs.CatalogBook.serializer(), route.book), onExit = { nav.popBackStack() })
        }
        composable<MoreRoute> { dev.raven.tv.ui.home.MoreScreen() }
        composable<ChannelsRoute> {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.CHANNELS, overlay = false) {
                dev.raven.tv.ui.channels.ChannelsScreen(
                    container.server,
                    admin = account?.isAdmin == true,
                    onPlay = { p -> container.playlists.startedOnChannel(p); nav.playChannel(p) },
                    onEdit = { id -> nav.navigate(ChannelEditorRoute(id.orEmpty())) },
                    groups = container.partners.collectAsState().value?.whole.orEmpty(),
                    onTuneTogether = container.groupSessions::tuneIn,
                    onJoin = container.groupSessions::offer,
                )
            }
        }
        composable<MovieNightRoute> {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.TONIGHT, overlay = false) {
                dev.raven.tv.ui.nights.MovieNightScreen(container, onPlay = { item -> gate.play(item) }, onDetails = { item -> nav.openItem(item) })
            }
        }
        menuPage<ChannelEditorRoute>(nav) { entry ->
            val id = entry.toRoute<ChannelEditorRoute>().channelId.ifEmpty { null }
            dev.raven.tv.ui.channels.ChannelEditorScreen(container.server, id) { nav.popBackStack() }
        }
        menuPage<PluginsRoute>(nav) { PluginsScreen(container.plugins, TV_PLUGIN_UI, pluginContext) }
        menuPage<PluginScreenRoute>(nav) { entry ->
            val id = entry.toRoute<PluginScreenRoute>().pluginId
            TV_PLUGIN_UI.filterIsInstance<ScreenPlugin>().firstOrNull { it.pluginId == id }?.Screen(pluginContext)
        }
        composable<AudioChannelTestRoute> { AudioChannelTestScreen(container.server) }
        composable<PlaybackTestRoute> {
            PlaybackTestScreen(store = container.playbackSettings, capabilities = container.capabilities, server = container.server)
        }
        composable<LibraryRoute> { entry ->
            val libraryId = entry.toRoute<LibraryRoute>().libraryId
            val prefs = dev.raven.tv.ui.components.LocalDisplayPrefs.current
            // Library pages are laid out like Home unless set otherwise; full art has the menu over it.
            val libraryFullArt = dev.raven.core.pages.PageLooks.forPage(prefs, dev.raven.core.pages.PageKeys.library(libraryId)).tvArrangement.fullArt
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library(libraryId), overlay = libraryFullArt) { insets ->
        dev.raven.tv.ui.watchlists.ProvideWatchlistNames(container, onOpen = { nav.navigate(WatchlistRoute(it)) }, onOpenTitle = { nav.openItem(it) }, onManage = { nav.navigate(ManageItemRoute(it)) }) {
                dev.raven.tv.ui.partners.TogetherHost(container, togetherRowOn, onPlay = { item -> gate.play(item) }, onOpenShow = { id, group -> nav.openDetails(DetailsRoute(id, group = group)) }, onOpenGroup = { group, title -> nav.navigate(GroupRoute(group, title)) }) {
                LibraryScreen(
                    // Asked inside the frame: a layout being tried in Customize is only known there.
                    fullArt = dev.raven.core.pages.PageLooks.forPage(dev.raven.tv.ui.components.LocalDisplayPrefs.current, dev.raven.core.pages.PageKeys.library(libraryId)).tvArrangement.fullArt,
                    insets = insets,
                    repository = container.server,
                    displaySettings = container.displaySettings,
                    libraryId = libraryId,
                    changes = container.serverChanges,
                    dataCache = container.dataCache,
                    playlists = container.playlists,
                    onPlayFrom = { pl, item ->
                        scope.launch {
                            val run = container.playlists.currentRun(pl.id)
                            container.playlists.startedFrom(run, item.id)
                            gate.play(item.copy(playlistId = run))
                        }
                    },
                    onOpen = nav::openItem,
                    onPlay = { item -> gate.play(item) },
                    // Bulk editing: admins, and metadata editors whose libraries include this one.
                    admin = account?.canEditMetadataIn(libraryId) == true,
                )
                }
        }
            }
        }
        composable<PlaylistRoute> { entry ->
            val route = entry.toRoute<PlaylistRoute>()
            val id = route.playlistId
            // Group (entered from a watch group, or picked in the page's pill) or Individual: its parts' marks and plays follow it.
            var viewing by androidx.compose.runtime.saveable.rememberSaveable(id) { androidx.compose.runtime.mutableStateOf(route.group ?: id.takeIf(dev.raven.core.playlists.PlaylistRuns::isListed)) }
            val records by container.playlists.recordsNow.collectAsState()
            val onList = container.playlists.shownApart(records, viewing)
            val inGroup = viewing?.takeUnless(dev.raven.core.playlists.PlaylistRuns::isApart)
            val switch = { to: String? ->
                // A group watches its own copy of a playlist everyone has their own of: the page gives way to that one's.
                val own = dev.raven.core.playlists.PlaylistRuns.playlist(id)
                val page = dev.raven.core.partners.Viewing.playlistFor(own, to?.takeUnless(dev.raven.core.playlists.PlaylistRuns::isApart), container.partners.value)
                if (page == own) viewing = to
                else nav.navigate(PlaylistRoute(page, group = to, collection = route.collection)) { popUpTo<PlaylistRoute> { inclusive = true } }
            }
            dev.raven.tv.ui.partners.ProvideGroupMarks(container, inGroup, onSwitch = switch, onOpenGroup = { g, t -> nav.navigate(GroupRoute(g, t)) }, rewatch = onList) {
                androidx.compose.runtime.CompositionLocalProvider(LocalOpenGroup provides inGroup) {
                    // In the menu like the pages that lead to it.
                    dev.raven.tv.ui.playlist.PlaylistInMenu(id) { header, onTop ->
                        playlistPage(id, header, route.at, route.collection, onTop) {
                            val own = dev.raven.core.playlists.PlaylistRuns.playlist(id)
                            savePrefs { p -> p.copy(homePlaylists = p.homePlaylists - own, menuPlaylists = p.menuPlaylists - own) }
                            nav.popBackStack()
                        }
                    }
                }
            }
        }
        menuPage<NowPlayingRoute>(nav) {
            val listening = container.listening
            if (listening == null) LaunchedEffect(Unit) { nav.popBackStack() }
            else dev.raven.tv.ui.music.NowPlayingScreen(listening, container.server, onBack = { nav.popBackStack() }, bookmarkStore = container.bookmarks)
        }
        rollingOnPage(rolling, container.playersOpen)
        composable<PlayerRoute>(enterTransition = playerEnters) { entry ->
            PlayerPage(container, nav, entry, gate, rolling, playerPanels, pluginContext, scope)
        }
    }
    }
    if (quickSwitch || switchTo != null) dev.raven.tv.ui.family.ParentOnlyOnChild(container, onRefused = { quickSwitch = false; switchTo = null }) {
        dev.raven.tv.ui.profiles.QuickSwitchDialog(
            container,
            onOpened = { nav.navigate(HomeRoute) { popUpTo(0) { inclusive = true } } },
            onSignInAgain = { a -> nav.navigate(ComeBackRoute(a, picked = true)) },
            onDismiss = { quickSwitch = false; switchTo = null },
            chosen = switchTo,
        )
    }
    PlaybackGateDialog(gate)
    // A locked title asking for the parent PIN, from wherever it was started.
    dev.raven.tv.ui.family.ParentUnlockHost(container.family, container.remote, container.server.deviceId)
    // A child's profile: the note before bedtime, the wind-down, goodnight and "Ask a grown-up".
    LaunchedEffect(Unit) { container.childTime.zoneOffset = { java.util.TimeZone.getDefault().getOffset(it).toLong() } }
    dev.raven.tv.ui.family.ChildTimeHost(
        container.childTime, container.family,
        onHome = backEntry?.destination?.hasRoute(HomeRoute::class) == true,
    )
    // The first-run setup, once signed in; while it shows, the prompts it replaces wait.
    val setupActive by container.setup.active.collectAsState()
    val onHome = nav.currentBackStack.collectAsState().value.any { it.destination.hasRoute(HomeRoute::class) }
    if (onHome) dev.raven.tv.ui.setup.FirstRunSetupHost(
        container, menuCatalog,
        onSoundTiming = { nav.navigate(SoundTimingRoute(start = true)) },
        onRunChecks = { nav.navigate(CheckupRunRoute) },
    ) { a -> container.saveScope.launch { container.setup.finish() }; nav.navigate(ComeBackRoute(a, picked = true)) }
    // Outside the pages: a style with another menu builds those anew.
    dev.raven.tv.ui.setup.NewProfileHost(container)
    if (!setupActive) {
        dev.raven.tv.ui.components.UpdatePrompt(container.updater)
        dev.raven.tv.ui.settings.BackupPrompt(container.backups)
        dev.raven.tv.ui.settings.SettingsRepairPrompt(container.repairs)
        dev.raven.tv.ui.player.SpeakersSetupPrompt(container)
    }
    if (companion?.features?.contains("together") == true) dev.raven.tv.ui.together.WatchInvitePrompt(container)
    // Watch parties: what the Companion sends as it happens; in the player only a quiet note, never taking focus.
    if (companion?.features?.contains("party") == true) {
        val inPlayer = nav.currentBackStackEntryAsState().value?.destination?.isPlayer() == true
        // Starting the party from inside a player: it closes (its place kept) for the party's part.
        dev.raven.tv.ui.partners.WatchPartyPrompt(container, inPlayer) { item -> rolling.play { gate.play(item) } }
    }
    // Live Group Sessions someone in a group started ("Tommy started a Live Group Session · Join"); in the player only a quiet note.
    if (companion?.features?.contains(dev.raven.core.partners.GroupWatchSession.FEATURE) == true) {
        val inPlayer = nav.currentBackStackEntryAsState().value?.destination?.isPlayer() == true
        dev.raven.tv.ui.partners.SessionJoinPrompt(container, inPlayer)
        dev.raven.tv.ui.partners.ContinuePrompt(container)
        // Asks to watch together: over the player too, taking focus; "Start it" hosts it here (in place of a player open).
        dev.raven.tv.ui.partners.WatchAskPrompt(container) { item -> rolling.play { gate.play(item) } }
    }
    // Schedule changes someone in a group asked for (Yes/No), and how they went; never over the player.
    if (companion?.features?.contains("partners") == true) {
        val inPlayer = nav.currentBackStackEntryAsState().value?.destination?.isPlayer() == true
        dev.raven.tv.ui.partners.ScheduleChangePrompt(container, inPlayer)
        // Someone's invite into a watch group: a TV shows no notification, so it asks itself.
        dev.raven.tv.ui.partners.PartnerInvitePrompt(container, inPlayer)
    }
    // "Also count it for Suzy, where it's next too?": once the player has closed (it never interrupts one).
    run {
        val inPlayer = nav.currentBackStackEntryAsState().value?.destination?.isPlayer() == true
        if (!inPlayer) dev.raven.tv.ui.partners.CountingPrompt(container)
    }
    LaunchedEffect(Unit) { container.updater.checkIfDue() }
    // Back in the app: look again if it's been a while. Gone to the background with nothing playing
    // (music included): an update downloaded quietly installs then.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) { container.updater.checkIfDue(); container.settingsSync.returned() }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { if (!container.busyPlaying()) container.updater.backgrounded() }
    // The Checkup's mark on Settings, worked out again whenever this device's playback settings change
    // (a check finished, a new TV or receiver noted).
    LaunchedEffect(Unit) {
        container.playbackSettings.settings.distinctUntilChangedBy { it.deviceCheck to it.hdmi to (it.measuredSync to it.speakerLayouts) to (it.versions to it.overrides) }.collect { container.refreshCheckupNudge() }
    }
    // This device's system build and the networked receiver's firmware, noted once a start.
    LaunchedEffect(Unit) {
        container.noteVersions()
        // An admin's ask for a checkup, once the Companion is known (after Home, never before it).
        container.companion.first { it != null }
        container.noteCheckupAsk()
    }
    // A new TV or receiver noted as it happens, so the Checkup can say which checks ran before it.
    val hdmiContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        dev.raven.android.playback.EdidReader.changes(hdmiContext).collect {
            container.noteHdmi(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dev.raven.android.playback.EdidReader.read() })
        }
    }
    // What other apps ask of this TV: play something, show a message, change volume.
    var message by remember { mutableStateOf<Pair<String, String>?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    // The home screen and voice search: carried out once signed in (not over sign-in or the profile picker).
    val pendingRequest by requests.collectAsState()
    val currentEntry by nav.currentBackStackEntryAsState()
    // Apart from the effect below: clearing the request restarts it, which would cancel a title still being asked for.
    val requestScope = rememberCoroutineScope()
    LaunchedEffect(pendingRequest, currentEntry) {
        val request = pendingRequest ?: return@LaunchedEffect
        val signedIn = nav.currentBackStack.value.any { it.destination.hasRoute(HomeRoute::class) }
        // Not over the profile picker or a sign-in either: wait until one is chosen.
        val picking = currentEntry?.destination?.let { d -> d.hasRoute(ProfilesRoute::class) || d.hasRoute(ConnectRoute::class) || d.hasRoute(LoginRoute::class) || d.hasRoute(ComeBackRoute::class) } == true
        if (!signedIn || picking) return@LaunchedEffect
        requests.value = null
        requestScope.launch {
            when (request) {
                is TvRequest.Search -> nav.navigate(SearchRoute(request.query, request.voice))
                // As choosing its card would: a season has no page of its own, it opens in its show's.
                is TvRequest.Open -> runCatching { container.server.getItem(request.itemId) }.getOrNull()?.let { nav.openItem(it) } ?: nav.openDetails(DetailsRoute(request.itemId))
                is TvRequest.TestPlay -> nav.navigate(PlayerRoute(request.itemId, test = true))
                is TvRequest.Play -> runCatching { container.server.getItem(request.itemId) }.getOrNull()?.let { gate.play(it) }
            }
        }
    }
    // The ambient screensaver: after a while with nothing pressed, outside the player.
    val ambientMinutes by remember(userId) {
        userId?.let { id -> container.displaySettings.prefs(id).map { it.tvAmbientMinutes } } ?: kotlinx.coroutines.flow.flowOf(0)
    }.collectAsState(0)
    var ambient by remember { mutableStateOf<List<dev.raven.core.ambient.AmbientSlide>?>(null) }
    val watching = currentEntry?.destination?.let { it.isPlayer() || it.hasRoute(CatchUpRoute::class) } == true
    val signedInNow = currentEntry != null && nav.currentBackStack.value.any { it.destination.hasRoute(HomeRoute::class) }
    // Leaving the app closes the screensaver, so coming back never finds it on (it used to come on
    // while the app was in the background and still be showing on return).
    val appVisible by dev.raven.tv.ui.ambient.TvIdle.visible.collectAsState()
    // The device asleep or the app left: whatever was unlocked locks again.
    LaunchedEffect(appVisible) { if (!appVisible) { ambient = null; container.family.relock() } }
    LaunchedEffect(ambientMinutes, watching, signedInNow, appVisible) {
        if (!signedInNow || ambientMinutes == 0 || watching || !appVisible) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(10_000)
            if (ambient != null || !dev.raven.core.ambient.Ambient.due(dev.raven.tv.ui.ambient.TvIdle.idleMs(), ambientMinutes, watching)) continue
            val rows = runCatching { dev.raven.core.diagnostics.withQueryOrigin("Screensaver") { container.watchlists.ownOnly(container.server.watchingRows(latest = true)) } }.getOrNull() ?: continue
            val slides = dev.raven.core.ambient.Ambient.slides(rows) { container.server.backdropUrl(it) != null }
            // Still nothing pressed while Home's rows were fetched.
            if (slides.isNotEmpty() && dev.raven.tv.ui.ambient.TvIdle.visible.value && dev.raven.core.ambient.Ambient.due(dev.raven.tv.ui.ambient.TvIdle.idleMs(), ambientMinutes, watching)) {
                container.themeMusic.onAppHidden()
                container.family.relock()
                ambient = slides
            }
        }
    }
    // Holding Back: Home, from any page but those with their own way out (choosing who's watching, a list's unsaved changes, the screensaver).
    androidx.compose.runtime.DisposableEffect(nav) {
        val home = {
            val at = nav.currentBackStackEntry?.destination
            if (at == null || ambient != null || at.hasRoute(HomeRoute::class) || at.hasRoute(ProfilesRoute::class) || at.hasRoute(WatchOrderSettingsRoute::class) ||
                nav.currentBackStack.value.none { it.destination.hasRoute(HomeRoute::class) }) false
            else {
                if (at.hasRoute(RollingOnRoute::class)) rolling.giveUp()
                nav.popBackStack(HomeRoute, inclusive = false)
                true
            }
        }
        HoldBack.home = home
        onDispose { if (HoldBack.home === home) HoldBack.home = null }
    }
    ambient?.let { slides ->
        dev.raven.tv.ui.ambient.AmbientScreen(
            slides, container.server,
            onOpen = { item -> dev.raven.tv.ui.ambient.TvIdle.press(); ambient = null; nav.openDetails(DetailsRoute(item.id)) },
            onDismiss = { dev.raven.tv.ui.ambient.TvIdle.press(); ambient = null },
        )
    }
    // The home screen channel and Play Next row follow what's watched.
    val homeChannels = remember { dev.raven.tv.channels.HomeChannels(context, container) }
    LaunchedEffect(account?.id) {
        homeChannels.schedule()
        homeChannels.refreshSoon()
    }
    val leftPlayer = currentEntry?.destination?.isPlayer() == false
    LaunchedEffect(leftPlayer) { if (leftPlayer) homeChannels.refreshSoon() }
    // The sign-in stopped working while the app was open: it's brought back, once out of the player.
    val refused by container.refused.collectAsState()
    LaunchedEffect(refused, leftPlayer, signedInNow) {
        refused?.let { if (leftPlayer && signedInNow) nav.navigate(ComeBackRoute(it, picked = true)) { popUpTo(0) { inclusive = true } } }
    }
    // On the way out to the home screen: what was marked, locked or set to hide spoilers in the meantime.
    LaunchedEffect(appVisible) { if (!appVisible) homeChannels.refreshSoon() }
    // A Live Group Session joined: its part plays (through the guards) from where this player starts, waiting for the countdown.
    LaunchedEffect(Unit) {
        container.groupSessions.openRequests.collect { open ->
            val session = container.groupSessions.current.value
            val item = runCatching { container.server.getItem(open.itemId) }.getOrNull()
            if (item == null) {
                // Nothing to play: out of the session, and the ended player it came from closes.
                container.groupSessions.leave()
                if (session?.channelId != null || session?.continues == true) rolling.play { null }
                return@collect
            }
            // A channel's program counts for nobody's record: neither the group's nor the user's own.
            if (session?.channelId != null) {
                rolling.play { gate.play(item, startMs = open.startMs, origin = dev.raven.core.partners.PlayOrigin.ForMyself) }
                return@collect
            }
            // Joined from inside a player: it closes (its place kept) for the session's part.
            val groupId = session?.runId
            rolling.play { gate.play(item.copy(watchGroupId = groupId ?: item.watchGroupId), startMs = open.startMs, origin = groupId?.let { dev.raven.core.partners.PlayOrigin.GroupCard(it) }) }
        }
    }
    // SyncPlay, kept for compatibility (an older app's group this TV joined): it started something while no player was open.
    LaunchedEffect(Unit) {
        container.syncPlay.openRequests.collect { q ->
            // In place of a player already open, so Back doesn't return to the old one.
            q.currentItemId?.let { nav.navigate(PlayerRoute(it, fromStart = false, startMs = q.startMs)) { popUpTo<PlayerRoute> { inclusive = true } } }
        }
    }
    LaunchedEffect(Unit) {
        container.remote.events.collect { e ->
            when (e) {
                is dev.raven.core.events.ServerEvent.Play -> e.itemIds.firstOrNull()?.let { first ->
                    nav.navigate(
                        PlayerRoute(
                            first, fromStart = e.startMs == null, queue = e.itemIds.drop(1).joinToString(","), startMs = e.startMs ?: -1,
                            audioIndex = e.audioIndex ?: NO_TRACK, subtitleIndex = e.subtitleIndex ?: NO_TRACK,
                        ),
                    ) {
                        popUpTo<PlayerRoute> { inclusive = true }
                    }
                }
                is dev.raven.core.events.ServerEvent.General -> when (e.name) {
                    "DisplayMessage" -> message = (e.arguments["Header"] ?: context.getString(R.string.raven_nav_host_message)) to e.arguments["Text"].orEmpty()
                    "VolumeUp", "VolumeDown", "ToggleMute", "Mute", "Unmute" -> {
                        val audio = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                        val dir = when (e.name) {
                            "VolumeUp" -> android.media.AudioManager.ADJUST_RAISE
                            "VolumeDown" -> android.media.AudioManager.ADJUST_LOWER
                            "Mute" -> android.media.AudioManager.ADJUST_MUTE
                            "Unmute" -> android.media.AudioManager.ADJUST_UNMUTE
                            else -> android.media.AudioManager.ADJUST_TOGGLE_MUTE
                        }
                        audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, dir, android.media.AudioManager.FLAG_SHOW_UI)
                    }
                    // The phone's arrow pad: pressed as if on this TV's own remote.
                    "MoveUp", "MoveDown", "MoveLeft", "MoveRight", "Select", "Back" -> {
                        val key = when (e.name) {
                            "MoveUp" -> android.view.KeyEvent.KEYCODE_DPAD_UP
                            "MoveDown" -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
                            "MoveLeft" -> android.view.KeyEvent.KEYCODE_DPAD_LEFT
                            "MoveRight" -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                            "Select" -> android.view.KeyEvent.KEYCODE_DPAD_CENTER
                            else -> android.view.KeyEvent.KEYCODE_BACK
                        }
                        (context.findActivityOrNull())?.let { a ->
                            a.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, key))
                            a.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, key))
                        }
                    }
                    "GoHome" -> nav.navigate(HomeRoute) { popUpTo(HomeRoute) { inclusive = true }; launchSingleTop = true }
                    // The phone remote's Go to, Show on TV and Type.
                    "GoToSearch" -> nav.navigate(SearchRoute()) { launchSingleTop = true }
                    "DisplayContent" -> e.arguments["ItemId"]?.let { id ->
                        when (e.arguments["ItemType"]) {
                            "CollectionFolder", "UserView" -> nav.navigate(LibraryRoute(id))
                            "Playlist" -> nav.navigate(PlaylistRoute(id))
                            // In its show's page.
                            "Season" -> runCatching { container.server.getItem(id) }.getOrNull()?.let { nav.openItem(it) }
                            else -> nav.openDetails(DetailsRoute(id))
                        }
                    }
                    "SendString" -> e.arguments["String"]?.let { text ->
                        // No field in use: a search for it (in place of a search already open, so its words change).
                        if (!dev.raven.tv.ui.components.RemoteTyping.type(text)) nav.navigate(SearchRoute(text)) { popUpTo<SearchRoute> { inclusive = true } }
                    }
                    else -> Unit
                }
                else -> Unit
            }
        }
    }
    // A phone's remote: "Start a Live Group Session" hosted here. It gathers longer than the usual minute
    // (the phone's Start now says when) and plays here, counting for the group, through the guards.
    // The phone's audio sync check: play its clip here (in place of one already playing), or save
    // what it measured for this TV (per way the sound goes out) and say so. A phone watching the TV
    // check opens it (from anywhere, once per run: its repeats while it watches are left to the check).
    val watchedRuns = remember { mutableSetOf<String>() }
    LaunchedEffect(Unit) {
        container.remote.syncAsks.collect { ask ->
            when (ask.kind) {
                dev.raven.core.remote.RemoteSync.Kind.WATCH -> if (watchedRuns.add(ask.run)) {
                    if (nav.currentBackStackEntry?.destination?.hasRoute(TvCheckRoute::class) == true) nav.popBackStack()
                    nav.navigate(TvCheckRoute(ask.deviceId, ask.run, ask.deviceLabel?.string(), ask.onlyNew))
                }
                dev.raven.core.remote.RemoteSync.Kind.PLAY -> if (ask.clipId != null || ask.itemId != null) {
                    if (nav.currentBackStackEntry?.destination?.hasRoute(SyncClipRoute::class) == true) nav.popBackStack()
                    nav.navigate(SyncClipRoute(ask.clipId.orEmpty(), ask.run, ask.deviceId, ask.fps ?: 23.976f, ask.itemId, ask.startMs ?: 0, ask.durationMs ?: 0))
                }
                dev.raven.core.remote.RemoteSync.Kind.SAVE -> {
                    // Picture & Sound as they were, for the Checkup's Undo.
                    container.beforeCheck(dev.raven.core.setup.CheckupPart.AUDIO_SYNC.id)
                    var calibration: Int? = null
                    container.playbackSettings.updateBy(dev.raven.core.playback.SetBySource.SOUND_SYNC) { s ->
                        // Corrections only when some were sent (a SAVE of fixes alone keeps those measured before);
                        // an iPhone's calibrated against an Android phone's on the same setup (MeterCalibration).
                        val timed = if (ask.delays.isEmpty() && ask.pictures.isEmpty()) s
                        else dev.raven.core.playback.MeterCalibration.onSave(
                            s, ask.device ?: "unknown", ask.deviceLabel ?: dev.raven.core.words.Words.NONE, ask.delays, ask.pictures, ask.meter, ask.corrected, System.currentTimeMillis(),
                        ).also { calibration = it.calibration }.settings
                        // Ways out the phone heard nothing (or noise) from, decoded here from now on, as the user chose there.
                        ask.decode.fold(timed) { acc, codec ->
                            if (codec == "dts") acc.withDtsOutput(dev.raven.core.playback.DtsOutput.DECODE) else acc.copy(decodeHere = acc.decodeHere + codec)
                        }
                    }
                    container.remote.answerSync(ask.deviceId, dev.raven.core.remote.RemoteSync(dev.raven.core.remote.RemoteSync.Kind.SAVED, ask.run, calibration = calibration))
                }
                else -> Unit
            }
        }
    }
    LaunchedEffect(Unit) {
        container.remote.sessionStarts.collect { ask ->
            val group = container.partners.value?.wholeGroup(ask.groupId)
            val item = runCatching { container.server.getItem(ask.itemId) }.getOrNull()
            val error = if (item == null) context.getString(R.string.raven_nav_host_title_missing) else
                container.startWatchingNow(item, group, gatherMinutes = dev.raven.core.partners.GroupWatchSession.REMOTE_GATHER_MINUTES)
            if (error != null || item == null) {
                message = context.getString(R.string.raven_nav_host_session_failed) to (error ?: "")
            } else {
                // In place of a player already open (Back doesn't return to it).
                rolling.play { gate.play(item.copy(watchGroupId = container.groupSessions.current.value?.runId ?: ask.groupId)) }
            }
        }
    }
    message?.let { (header, text) ->
        dev.raven.tv.ui.lists.TvDialog({ message = null }, width = 560) {
            Column(
                Modifier.fillMaxWidth().padding(28.dp)) {
                Text(header, style = MaterialTheme.typography.headlineSmall)
                Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 10.dp))
            }
        }
        LaunchedEffect(header, text) { kotlinx.coroutines.delay(10_000); message = null }
    }
    }
    }
}

/**
 * Where selecting an item goes. Seasons open their series with that season selected. A details
 * page remembers the watch group whose card opened it ([group]; a Watching together card's own
 * [MediaItem.watchGroupId]), so what plays from it counts as from that card.
 */
fun NavController.openItem(item: MediaItem, group: String? = item.watchGroupId) {
    val seriesId = item.seriesId
    val playlistId = item.playlistId
    when {
        // A "Continue your playlists" card: its playlist, at this entry.
        // (A rewatch's, or a show's or film's on a watchlist, opens the title's own page, in it.)
        item.opensPlaylist && playlistId != null -> navigate(PlaylistRoute(playlistId, group = group, at = item.id))
        item.kind == ItemKind.SEASON && seriesId != null ->
            openDetails(DetailsRoute(seriesId, seasonId = item.id, group = group, playlist = item.playlistId, collection = item.collectionId))
        item.kind == ItemKind.LIBRARY ->
            navigate(LibraryRoute(item.id))
        item.kind == ItemKind.PLAYLIST -> navigate(PlaylistRoute(item.playlistId?.takeIf { item.isListed && dev.raven.core.playlists.PlaylistRuns.playlist(it) == item.id } ?: item.id, group = group, collection = item.collectionId))
        // A title opened from a playlist (or its card) keeps it: plays from its page are sittings of it.
        else -> openDetails(DetailsRoute(item.id, group = group, playlist = item.playlistId, collection = item.collectionId, show = seriesId))
    }
}

/**
 * [this] as played from a details page: a sitting of the [playlist], or from the [collection], the page was opened
 * from (neither: as it is). A page viewed as its show's rewatch or on a watchlist: only that title's parts are of it.
 */
private fun MediaItem.openedFrom(playlist: String?, collection: String?): MediaItem = copy(
    playlistId = playlist?.takeIf { dev.raven.core.playlists.PlaylistRuns.carries(it, this) } ?: playlistId,
    collectionId = collection ?: collectionId,
)

/** Plays the first id, queueing the rest. Queue items always start from the beginning. */
fun NavController.playQueue(ids: List<String>) {
    val first = ids.firstOrNull() ?: return
    navigate(PlayerRoute(first, fromStart = true, queue = ids.drop(1).joinToString(",")))
}

/** Plays what a channel gave; the next program follows as it ends. */
fun NavController.playChannel(playing: dev.raven.core.channels.ChannelPlaying) =
    navigate(PlayerRoute(playing.itemId, fromStart = true, channel = playing.channelId, channelStartMs = playing.startMs))


/** The activity behind [this] context, if any. */
private tailrec fun android.content.Context.findActivityOrNull(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

/** The watch group a playlist page was entered from (its parts open in it), or null. */
internal val LocalOpenGroup = androidx.compose.runtime.staticCompositionLocalOf<String?> { null }

private const val PLAYER_SCREEN = "Player"

/** A screen's name for the drawing report, from its route ("dev.raven.tv.ui.DetailsRoute/…" → "Details"). */
internal fun screenName(route: String?): String =
    route?.substringBefore('/')?.substringBefore('?')?.substringAfterLast('.')?.removeSuffix("Route")?.ifEmpty { null } ?: "Starting"

/**
 * The player's page. Apart from [RavenNavHost], and given only what stays the same while it's open: anything the
 * app's frame hears (a watch group's news, a display setting synced, the page changing) draws the frame again, and
 * with the player written there it was rebuilt whole each time, a pause of its controls on a slow TV.
 */
@Composable
private fun PlayerPage(
    container: AppContainer,
    nav: androidx.navigation.NavHostController,
    entry: androidx.navigation.NavBackStackEntry,
    gate: dev.raven.tv.plugins.core.PlaybackGate,
    rolling: RollingOn,
    panels: List<PlayerPanel>,
    pluginContext: PluginContext,
    /** The app's own, which outlasts the page: what's kept as it closes. */
    scope: kotlinx.coroutines.CoroutineScope,
) {
    LaunchedEffect(Unit) {
        container.themeMusic.stop()
        // A video takes over from the music.
        container.listening?.pause()
    }
    // Leaving the player: what was watched with partners counts for them too.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { container.afterWatching() } }
    // Counted while it's open, so an update never installs under it (AppContainer.busyPlaying).
    androidx.compose.runtime.DisposableEffect(Unit) {
        container.playersOpen.value++
        onDispose { container.playersOpen.value-- }
    }
    val route = entry.toRoute<PlayerRoute>()
    // The player's own check (test plays aside): queues, Up Next, Play on and SyncPlay all arrive here.
    dev.raven.tv.ui.family.UnlockedOnly(
        container.family, route.itemId,
        load = { id -> container.server.getItem(id) },
        onRefused = { nav.popBackStack() },
        check = !route.test,
        allow = { id -> container.mayPlayId(id) { container.server.getItem(it) } },
    ) {
    PlayerScreen(
        repository = container.server,
        playbackSettings = container.playbackSettings,
        itemId = route.itemId,
        fromStart = route.fromStart,
        onExit = { nav.popBackStack() },
        panels = panels,
        pluginContext = pluginContext,
        trackMemory = container.trackMemory,
        remote = container.remote,
        // Back from an extra: on from where it was left.
        startMs = entry.savedStateHandle.get<Long>(RESUME_AT) ?: route.startMs.takeIf { it >= 0 },
        clipEndMs = route.clipEndMs.takeIf { it >= 0 },
        // An extra plays on top; Back or its end comes back here, at the same spot.
        onPlayExtra = if (route.clipEndMs < 0 && !route.test) { extra, at ->
            entry.savedStateHandle[RESUME_AT] = at
            nav.navigate(PlayerRoute(extra.id, fromStart = true))
        } else null,
        audioIndex = route.audioIndex.takeIf { it != NO_TRACK },
        subtitleIndex = route.subtitleIndex.takeIf { it != NO_TRACK },
        describedAudio = container::prefersDescribedAudio,
        // Up Next (episodes, a film's collection) only outside queues and "Watch from here".
        onPlayNext = if (route.queue.isBlank() && route.channel.isBlank() && route.clipEndMs < 0 && !route.test) { next -> rolling.play { gate.play(next, origin = container.upNextOrigin(next)) } } else null,
        syncPlay = container.syncPlay.takeIf { !route.test },
        stillWatching = container.stillWatching,
        skipWatch = container.skipWatch,
        // Every playback (queues too) says whether it's a playlist sitting; only outside queues does the playlist give Up Next.
        playlistNext = if (route.clipEndMs < 0 && !route.test) { item -> container.playlists.contextOf(item) } else null,
        stillWatchingRewind = container::stillWatchingRewind,
        reports = container,
        capabilities = container.capabilities,
        chat = container.chat,
        groupChat = if (route.clipEndMs < 0 && !route.test) {
            val chatScope = rememberCoroutineScope()
            remember(route.itemId) { container.timelineChat(chatScope, live = true) }
        } else null,
        watchGroups = container.takeIf { route.clipEndMs < 0 && !route.test },
        // The cast pop-up's way to the full person page: the player closes first (its place is kept as on any exit).
        onOpenPerson = if (route.clipEndMs < 0 && !route.test) { p -> nav.popBackStack(); nav.navigate(PersonRoute(p.id, p.name)) } else null,
        testPlay = if (route.test) { result -> scope.launch { container.saveTestPlay(result) } } else null,
        onEnded = onEnded@{
            // Watched live with a group: on to the channel's next program, or whichever of its titles they choose (ContinuePrompt).
            if (container.groupSessions.rollsOn(route.itemId)) {
                scope.launch { if (!container.groupSessions.next() && nav.currentBackStackEntry == entry) nav.popBackStack() }
                return@onEnded
            }
            // Tuned in to a channel alone: its next program, chosen now that this one is watched.
            if (route.channel.isNotBlank()) {
                scope.launch {
                    val next = container.playlists.nextOnChannel(dev.raven.core.channels.ChannelPlaying(route.channel, route.channelStartMs, route.itemId))
                    // Left meanwhile: nothing opens.
                    if (nav.currentBackStackEntry != entry) return@launch
                    nav.popBackStack()
                    next?.let(nav::playChannel)
                }
                return@onEnded
            }
            val next = route.queue.split(',').filter(String::isNotBlank)
            if (route.test && next.isNotEmpty()) {
                // A sample test: on to the next kind of file.
                nav.popBackStack()
                nav.navigate(PlayerRoute(next.first(), queue = next.drop(1).joinToString(","), test = true))
            } else if (next.isEmpty()) {
                nav.popBackStack()
            } else {
                nav.popBackStack()
                nav.playQueue(next)
            }
        },
    )
    }
}
