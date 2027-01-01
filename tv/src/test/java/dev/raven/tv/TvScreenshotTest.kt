package dev.raven.tv

import androidx.compose.foundation.layout.size
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import dev.raven.android.startProfile
import dev.raven.android.words.string
import dev.raven.android.words.text
import dev.raven.core.words.Words
import dev.raven.core.playback.TrackPill as P
import dev.raven.core.playback.TrackMark as M
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.raven.tv.ui.player.PlayerChat
import kotlinx.coroutines.launch
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.navigation.compose.composable
import androidx.tv.material3.MaterialTheme
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.imageDecoderEnabled
import com.github.takahirom.roborazzi.captureRoboImage
import dev.raven.android.AppContainer
import dev.raven.android.viewmodel.RowsViewModel
import dev.raven.core.pages.CustomPage
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.ItemQuery
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.PageLayout
import dev.raven.core.pages.QuerySort
import dev.raven.core.pages.RowEntry
import dev.raven.core.pages.RowSource
import dev.raven.core.pages.WatchFilter
import dev.raven.testing.FakeServer
import dev.raven.testing.en
import dev.raven.tv.ui.components.ProvideDisplayPrefs
import dev.raven.tv.ui.details.DetailsScreen
import dev.raven.tv.ui.home.HomeScreen
import dev.raven.tv.ui.pages.DisplaySettingsScreen
import dev.raven.tv.ui.rows.PageEditor
import dev.raven.tv.ui.rows.RowBuilder
import dev.raven.tv.ui.theme.RavenTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.width
import dev.raven.tv.ui.rows.rowLookItems
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import org.junit.Rule
import org.junit.Test
import dev.raven.core.pages.applyEverywhere
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** TV screens against [FakeServer]; PNGs land in tv/build/outputs/roborazzi. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi", application = android.app.Application::class)
class TvScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** Where a test that runs over a minute waits, printed into its results (railSettingsCheckupDot takes about 190 s on GitHub only). */
    @get:Rule
    val slow = dev.raven.testing.SlowTestDump()

    private val made = mutableListOf<AppContainer>()

    /** Its settings sync would otherwise still write this test's into the file the next one uses (one process, one file, another server). */
    @org.junit.After fun stopSyncing() = made.forEach { it.settingsSync.stop() }

    private fun shoot(name: String, setup: suspend (AppContainer) -> Unit = {}, act: () -> Unit = {}, settleMs: Long = 1_000, server: dev.raven.core.MediaServer = FakeServer(), platform: (dev.raven.android.AppPlatform) -> dev.raven.android.AppPlatform = { it }, content: @Composable (AppContainer) -> Unit) {
        val container = AppContainer(platform(dev.raven.android.AndroidPlatform(compose.activity, "test", "0")), "test", "0", serverOverride = server)
        made += container
        runBlocking {
            // Stored settings outlive a test in the same process: start each one clean.
            container.displaySettings.import("user-1", emptyMap())
            setup(container)
        }
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(compose.activity)
                .coroutineContext(Dispatchers.Unconfined)
                .fetcherCoroutineContext(Dispatchers.Unconfined)
                .decoderCoroutineContext(Dispatchers.Unconfined)
                .imageDecoderEnabled(false)
                .build(),
        )
        // The shared code's words (Compose resources) are read through an Android context; Robolectric doesn't run the provider that sets it.
        @OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
        org.jetbrains.compose.resources.setResourceReaderAndroidContext(compose.activity)
        compose.setContent {
            ProvideDisplayPrefs(container, "user-1") {
                RavenTheme {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content(container) }
                }
            }
        }
        compose.waitForIdle()
        settle(1_500)
        Thread.sleep(300)
        settle(1_500)
        compose.waitForIdle()
        act()
        settle(settleMs)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        // Everything that can be focused or pressed says what it is.
        val silent = dev.raven.testing.A11y.silent(compose)
        check(silent.isEmpty()) { "$name: a screen reader would say nothing for:\n" + silent.joinToString("\n") }
        // A dialog left open has something focused, so the remote's OK answers it.
        val unfocused = dev.raven.testing.A11y.unfocusedDialog(compose)
        check(unfocused.isEmpty()) { "$name: the dialog in front has nothing focused, of:\n" + unfocused.joinToString("\n") }
        // Every word on screen was read from the strings file.
        val unread = dev.raven.testing.A11y.unread(compose)
        check(unread.isEmpty()) { "$name: words shown before they were read:\n" + unread.joinToString("\n") }
    }

    private suspend fun customize(c: AppContainer) {
        c.displaySettings.saveLayout(
            "user-1", PageKeys.HOME,
            PageLayout(
                listOf(
                    RowEntry.builtIn(dev.raven.core.rows.ContinueAndNext.KEY),
                    RowEntry("h1", RowSource.Query(ItemQuery(genres = listOf("Horror"), watched = WatchFilter.UNWATCHED, sort = QuerySort.RANDOM)), title = "Unwatched horror"),
                    RowEntry.builtIn("home/latest/lib-movies").copy(hidden = true),
                ),
            ),
        )
        c.displaySettings.saveCustomPages("user-1", listOf(CustomPage("pg1", "Friday night")))
    }

    /** Rows one at a time. */
    private val rowsHome = dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.ROWS)

    private fun fullArt(menu: dev.raven.core.pages.TvMenuStyle) =
        shoot("tv-home-full-art-${menu.name.lowercase()}", { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenu = menu)) }) { c ->
            WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
        }

    /** Set by the menu's Sign out (the account panel's), as the nav host's would sign out. */
    private var signedOut = false

    /** The app's menu, as the nav host provides it. */
    @Composable
    private fun WithMenu(c: AppContainer, content: @Composable () -> Unit) {
        val libraries by androidx.compose.runtime.produceState(emptyList<dev.raven.core.model.MediaItem>()) { value = c.server.views() }
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, libraries, emptyList(), dev.raven.tv.ui.home.MenuActions(onSignOut = { signedOut = true }, onYou = {}))
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c, content = content)
    }

    private fun prefsShot(name: String, prefs: dev.raven.core.pages.DisplayPrefs, check: () -> Unit = {}, content: @Composable (AppContainer) -> Unit) =
        shoot(name, { c -> c.displaySettings.savePrefs("user-1", prefs) }, act = check, content = content)

    /** Two watchlists: the show from its third episode on one, a film and the show from its start on the other; Home on the first. */
    private suspend fun twoWatchlists(c: AppContainer) {
        val show = dev.raven.core.playlists.WatchlistTitle("series-1", dev.raven.core.model.ItemKind.SERIES, "The Night Reel")
        val mornings = c.watchlists.create("Saturday mornings")!!
        c.watchlists.add(mornings.id, show, "s1e3")
        val evenings = c.watchlists.create("Evenings")!!
        c.watchlists.add(evenings.id, dev.raven.core.playlists.WatchlistTitle("m1", dev.raven.core.model.ItemKind.MOVIE, c.server.getItem("m1").name))
        c.watchlists.add(evenings.id, show)
        c.watchlists.choose(mornings.id)
    }

    @Composable private fun HomeWithLists(c: AppContainer, opened: MutableList<String> = mutableListOf(), managed: MutableList<String> = mutableListOf()) = WithMenu(c) {
        dev.raven.tv.ui.watchlists.ProvideWatchlistNames(c, onOpen = { opened += it }, onOpenTitle = { opened += it.id }, onManage = { managed += it }) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** Continue Watching and Next Up with watchlists: their names above it, on the one last used; along them each shows its own, and OK opens its page. */
    @Test fun homeWatchlists() {
        val opened = mutableListOf<String>()
        shoot("tv-home-watchlists", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome); twoWatchlists(c) }, act = {
            settleUntil("the names are there") { shows("Saturday mornings") && shows("Evenings") && shows("Individual") }
            press("up")
            settleUntil("up from the cards goes to the names, on the list last used") { focusedHasText("Saturday mornings") }
            press("ok"); check(opened.size == 1) { "OK opens the list's page: $opened" }
            press("right")
            settleUntil("the next name keeps focus as its cards come") { focusedHasText("Evenings") }
        }) { c -> HomeWithLists(c, opened) }
    }

    /** Over full-screen artwork the caption says which list is shown; Up brings all the names, and they go by themselves. */
    @Test fun homeWatchlistsFullArt() = shoot("tv-home-watchlists-full-art", setup = { c -> twoWatchlists(c) }, act = {
        settleUntil("the list shown is named in the caption, alone") { shows("SATURDAY MORNINGS") && !shows("Evenings") }
        press("up")
        settleUntil("up brings the names") { shows("Saturday mornings") && shows("Evenings") && shows("Individual") && !shows("SATURDAY MORNINGS") }
        val at = topOf("Evenings")
        press("left"); settle(1_000)
        check(kotlin.math.abs(topOf("Evenings") - at) < 40f) { "the names stay near where they were: $at, ${topOf("Evenings")}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-home-watchlists-full-art-names.png")
        settle(7_000)
        check(!shows("Evenings") && shows("· INDIVIDUAL")) { "gone with nothing pressed, on the one chosen" }
    }) { c -> HomeWithLists(c) }

    /** A show the user is part way through, put on a new list: named, then where it starts. */
    @Test fun addToWatchlist() {
        lateinit var used: AppContainer
        shoot("tv-watchlist-where", setup = { c -> used = c }, act = {
            press("ok")
            settleUntil("naming the first list") { shows("Create") }
            press("ok"); settle(400)
            typed("With Kim")
            settle(300)
            compose.onNode(androidx.compose.ui.test.hasText("Create") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settleUntil("asked where it starts") { shows("From where I am") && shows("Choose an episode") }
        }) { c ->
            val show by androidx.compose.runtime.produceState<dev.raven.core.model.MediaItem?>(null) { value = c.server.getItem("series-1") }
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.pages.LocalTvContainer provides c) { show?.let { dev.raven.tv.ui.watchlists.WatchlistActionDialog(dev.raven.core.playlists.Watchlists.shownOn(it, null, false)!!, dev.raven.core.playlists.WatchlistAction.ADD) {} } }
        }
        compose.onNode(androidx.compose.ui.test.hasText("From where I am") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settleUntil("done, and said") { shows("Done") }
        val list = used.watchlists.lists.value.single()
        check(list.name == "With Kim" && list.holds("series-1")) { "$list" }
        val record = used.playlists.recordsNow.value.values.single { it.playlistId == list.run(list.titles.single()) }
        check(record.lastId == "s2e4" && "s2e3" in record.watched) { "from the user's own place: $record" }
    }

    /** A list's own page: each title with its place on it. */
    @Test fun watchlistPage() = shoot("tv-watchlist", setup = { c -> twoWatchlists(c) }, act = {
        settleUntil("where each is") { shows("Season 1, episode 1") && shows("Not started") }
        check(focusedHasText("Raven")) { "opens on its first title: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.watchlists.WatchlistScreen(c, c.watchlists.lists.collectAsState().value.lastOrNull()?.id.orEmpty(), {}, {}, {}) }

    /** Keeps the user's own marks as they're set, and which were. */
    private class MarksServer(private val inner: dev.raven.testing.FakeServer = dev.raven.testing.FakeServer()) : dev.raven.core.MediaServer by inner {
        val marks = java.util.concurrent.ConcurrentHashMap<String, dev.raven.core.model.UserState>()
        override suspend fun allEpisodes(seriesId: String) = inner.allEpisodes(seriesId).map { e -> e.copy(user = marks[e.id] ?: e.user) }
        override suspend fun userData(itemId: String) = dev.raven.core.model.RemoteUserData(false, 0, null)
        override suspend fun setPlayed(itemId: String, played: Boolean) { marks[itemId] = dev.raven.core.model.UserState(played = played) }
        override suspend fun saveUserData(itemId: String, positionMs: Long, played: Boolean, playedAtMs: Long) { marks[itemId] = dev.raven.core.model.UserState(played = played, positionMs = positionMs, lastPlayedMs = playedAtMs) }
    }

    private fun ok(name: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(name) and androidx.compose.ui.test.hasClickAction()).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)

    /** From a list back to Individual: both progresses with what each does; the new one marks only what differs. */
    @Test fun moveWatchlistBack() {
        val server = MarksServer()
        val show = dev.raven.core.playlists.WatchlistTitle("series-1", dev.raven.core.model.ItemKind.SERIES, "The Night Reel")
        shoot("tv-watchlist-move-back", server = server, setup = { c -> c.watchlists.create("With Kim")!!.let { c.watchlists.add(it.id, show, "s2e6") } }, act = {
            settleUntil("where it can go") { shows("Individual") && shows("New watchlist") }
            check(focusedHasText("Individual")) { focusedNodes().toString() }
            press("ok")
            settleUntil("both progresses") { shows("Previous progress: Season 2, episode 4") && shows("New progress: Season 2, episode 6") && shows("Marks 2 episodes as watched.") }
        }) { c ->
            val lists by c.watchlists.lists.collectAsState()
            val from = lists.firstOrNull()?.id
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.pages.LocalTvContainer provides c) {
                val shown = androidx.compose.runtime.remember(from != null) { from?.let { dev.raven.core.playlists.ShownTitle(show, it) } }
                shown?.let { dev.raven.tv.ui.watchlists.WatchlistActionDialog(it, dev.raven.core.playlists.WatchlistAction.MOVE) {} }
            }
        }
        check(server.marks.isEmpty()) { "nothing changes before a choice" }
        ok("New progress: Season 2, episode 6")
        settleUntil("back") { compose.onAllNodesWithText("was moved to Individual", substring = true).fetchSemanticsNodes().isNotEmpty() }
        check(server.marks.keys == setOf("s2e4", "s2e5")) { "only what differed: ${server.marks}" }
    }

    /** OK held on a card of Continue Watching and Next Up: its title's page, the watchlists' choices, an admin's Manage and the row's Customize. */
    @Test fun watchlistCardHeld() {
        val opened = mutableListOf<String>()
        val managed = mutableListOf<String>()
        fun hold() = compose.onRoot().performKeyInput { keyDown(androidx.compose.ui.input.key.Key.DirectionCenter); advanceEventTime(1_200); keyUp(androidx.compose.ui.input.key.Key.DirectionCenter) }
        shoot("tv-watchlist-card-held", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome); twoWatchlists(c); c.refreshAccount() }, act = {
            settleUntil("Home") { shows("Saturday mornings") }
            hold()
            settleUntil("on a list: all three, and the rest") { listOf("Go to title", "Add to watchlist", "Move to another list", "Remove from watchlist", "Manage", "Customize this row").all { shows(it) } }
            settleUntil("on the first") { focusedHasText("Go to title") }
        }) { c -> HomeWithLists(c, opened, managed) }
        ok("Go to title")
        settleUntil("the show's page, not the episode's") { opened == listOf("series-1") && !shows("Go to title") }
        hold()
        settleUntil("again") { shows("Manage") }
        ok("Manage")
        settleUntil("the show's Manage") { managed == listOf("series-1") }
    }

    /** Someone who may edit films only isn't offered Manage on a show. */
    @Test fun heldCardWithoutManage() = shoot("tv-watchlist-card-held-editor", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).signInAsEditor()
        c.displaySettings.savePrefs("user-1", rowsHome); twoWatchlists(c); c.refreshAccount()
    }, act = {
        settleUntil("Home") { shows("Saturday mornings") }
        compose.onRoot().performKeyInput { keyDown(androidx.compose.ui.input.key.Key.DirectionCenter); advanceEventTime(1_200); keyUp(androidx.compose.ui.input.key.Key.DirectionCenter) }
        settleUntil("its choices") { shows("Go to title") && shows("Customize this row") }
        settle(500); check(!shows("Manage")) { "not theirs to edit" }
    }) { c -> HomeWithLists(c) }

    /** Every list in its order, first at the top. */
    @Test fun reorderWatchlists() = shoot("tv-watchlists-reorder", setup = { c -> twoWatchlists(c); c.watchlists.create("With Kim") }, act = {
        settleUntil("each list") { shows("1. Saturday mornings") && shows("2. Evenings") && shows("3. With Kim") }
    }) { c -> if (c.watchlists.lists.collectAsState().value.size == 3) dev.raven.tv.ui.watchlists.ReorderWatchlistsDialog(c) {} }

    /** OK held on a list's name: all it offers; reordered from there, the moved list keeping focus. */
    @Test fun watchlistNameHeld() {
        lateinit var used: AppContainer
        shoot("tv-watchlist-name-held", setup = { c -> used = c; c.displaySettings.savePrefs("user-1", rowsHome); twoWatchlists(c); c.watchlists.create("With Kim") }, act = {
            settleUntil("Home") { shows("Saturday mornings") }
            press("up")
            settleUntil("on the name") { focusedHasText("Saturday mornings") }
            holdOk()
            settleUntil("the list's choices") { listOf("Open watchlist", "Add titles", "Reorder watchlists", "Rename", "New watchlist", "Customize this row", "Delete watchlist").all { shows(it) } }
        }) { c -> HomeWithLists(c) }
        fun names() = used.watchlists.lists.value.map { it.name }
        fun focused(words: String) = compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription(words)).fetchSemanticsNodes().isNotEmpty()
        ok("Reorder watchlists")
        settleUntil("opens on the list held") { focused("Move Saturday mornings down") }
        press("ok")
        settleUntil("one down, keeping focus") { names() == listOf("Evenings", "Saturday mornings", "With Kim") && focused("Move Saturday mornings down") }
        press("ok")
        settleUntil("the last") { names() == listOf("Evenings", "With Kim", "Saturday mornings") && focused("Move Saturday mornings down") }
        press("ok"); settle(300)
        check(names().last() == "Saturday mornings") { "never past the end: ${names()}" }
        ok("Done")
        settleUntil("back on Home, in the new order, focus kept") { !shows("Reorder watchlists") && focusedHasText("Saturday mornings") }
    }

    /** Deleted from its name on Home, a list leaves with its name, and focus stays on the page; Individual offers only a new list and Customize. */
    @Test fun watchlistDeletedFromItsName() {
        lateinit var used: AppContainer
        shoot("tv-watchlist-delete-from-home", setup = { c -> used = c; c.displaySettings.savePrefs("user-1", rowsHome); twoWatchlists(c) }, act = {
            settleUntil("Home") { shows("Saturday mornings") }
            press("up")
            settleUntil("on the name") { focusedHasText("Saturday mornings") }
            holdOk()
            settleUntil("the list's choices") { shows("Delete watchlist") }
            ok("Delete watchlist")
            settleUntil("asked first") { shows("Delete Saturday mornings?") && focusedHasText("Cancel") }
        }) { c -> HomeWithLists(c) }
        ok("Delete watchlist")
        settleUntil("gone") { used.watchlists.lists.value.map { it.name } == listOf("Evenings") && !shows("Saturday mornings") }
        settleUntil("focus is somewhere on the page") { focusedNodes().isNotEmpty() }
        used.watchlists.choose("own")
        settleUntil("Individual") { compose.onAllNodes(androidx.compose.ui.test.hasText("Individual") and androidx.compose.ui.test.isSelected()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(androidx.compose.ui.test.hasText("Individual") and androidx.compose.ui.test.isSelected()).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick)
        settleUntil("Individual's own") { shows("New watchlist") && shows("Customize this row") && !shows("Rename") && !shows("Delete watchlist") }
    }

    /** Held over full-screen artwork, the same choices. */
    @Test fun watchlistNameHeldFullArt() = shoot("tv-watchlist-name-held-full-art", setup = { c -> twoWatchlists(c) }, act = {
        settleUntil("the list shown is named") { shows("SATURDAY MORNINGS") }
        press("up")
        settleUntil("the names are there") { shows("Saturday mornings") }
        holdOk()
        settleUntil("the list's choices") { shows("Open watchlist") && shows("Customize this row") }
    }) { c -> HomeWithLists(c) }

    /** Titles picked for a list: those with nothing to ask are added together, one the user is part way through is asked about. */
    @Test fun addTitlesToWatchlist() {
        lateinit var used: AppContainer
        shoot("tv-watchlist-add-titles", setup = { c -> used = c; c.watchlists.create("With Kim") }, act = {
            settleUntil("the picker") { shows("Add titles to With Kim") }
            check(focusedNodes().isNotEmpty())
        }) { c ->
            val lists by c.watchlists.lists.collectAsState()
            lists.firstOrNull()?.let { dev.raven.tv.ui.watchlists.AddTitlesToWatchlistDialog(c, it) {} }
        }
        val list = used.watchlists.lists.value.single()
        val left = kotlinx.coroutines.runBlocking {
            used.watchlists.addAll(list.id, listOf(
                dev.raven.core.playlists.WatchlistTitle("series-1", dev.raven.core.model.ItemKind.SERIES, "The Night Reel"),
                dev.raven.core.playlists.WatchlistTitle("m3", dev.raven.core.model.ItemKind.MOVIE, "Film"),
            ))
        }
        check(left.map { it.id } == listOf("series-1")) { "part way through: asked about: $left" }
        settleUntil("the other is on the list") { used.watchlists.lists.value.single().titles.map { it.id } == listOf("m3") }
    }

    @Test fun watchlistsPage() = shoot("tv-watchlists", setup = { c -> twoWatchlists(c) }) { c -> dev.raven.tv.ui.watchlists.WatchlistsScreen(c) {} }

    /** A show's page from a list: the list's own place, and the pill to go to the others. */
    @Test fun showOnAWatchlist() = shoot("tv-show-on-watchlist", setup = { c -> twoWatchlists(c) }, act = {
        settleUntil("its place on the list") { shows("Saturday mornings  ▾") && shows("S1:E3") }
        check(!shows("Stop rewatch"))
    }) { c ->
        val lists by c.watchlists.lists.collectAsState()
        val records by c.playlists.recordsNow.collectAsState()
        val run = lists.firstOrNull { it.name == "Saturday mornings" }?.let { it.run(it.titles.first()) }
        dev.raven.tv.ui.partners.ProvideGroupMarks(c, null, onSwitch = {}, rewatch = c.playlists.shownApart(records, run)) {
            dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", null, onPlay = { _, _ -> }, onOpen = {})
        }
    }

    /** Left from the page opens the overlay (the default menu) on Home; Right goes back to the page. */
    /**
     * Pinned pages are Home's sections, in the menu: Menu opens the pop-up with focus on Home's
     * line, ▶ goes to the section showing (Home), ▶ again reaches Kids, and choosing it shows Kids with focus on the page.
     */
    @Test fun homeSections() = shoot("tv-home-sections", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
        settle(500)
        press("menu")
        settle(400)
        check(focusedHasText("Home")) { "the pop-up should open on Home's line; focused: ${focusedNodes()}" }
        check(shows("Kids") && shows("4K films")) { "Home's sections should be on the right" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-menu-popup-home-sections.png")
        press("right", "right")
        check(focusedHasText("Kids")) { "▶ should reach Kids; focused: ${focusedNodes()}" }
        press("ok")
        settle(1_200)
        check(labelSays("Home, Kids")) { "the page should say it's showing Kids" }
        check(somethingFocused() && !focusedHasText("Kids")) { "focus should go to the page, not stay in the menu; focused: ${focusedNodes()}" }
    }) { c ->
        val pages = listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true), dev.raven.core.pages.CustomPage("uhd", "4K films", pinned = true))
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}, customPages = pages) }
    }

    /** Home's switcher: ▲ from the first row reaches it (before the menu), ▶ steps to Kids with focus staying on it. */
    @Test fun homeSectionSwitcher() = shoot("tv-home-section-switcher", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
        settle(500)
        repeat(4) { if (!focusedHasDescription("Home")) press("up") }
        check(focusedHasDescription("Home")) { "Up from the first row should reach Home's switcher; focused: ${focusedNodes()}" }
        press("right")
        settle(1_000)
        check(focusedHasDescription("Home, Kids")) { "Right should step to Kids, focus staying on the switcher; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-home-section-switcher-kids.png")
        press("down")
        settle(500)
        check(somethingFocused() && !focusedHasDescription("Home, Kids")) { "Down goes into the page; focused: ${focusedNodes()}" }
    }) { c ->
        val pages = listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true), dev.raven.core.pages.CustomPage("uhd", "4K films", pinned = true))
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}, customPages = pages) }
    }

    /** Home under the Top bar: its stop is "Home ⌄" on Home itself, "Home · Kids ⌄" on a pinned page. */
    @Test fun homeBarSections() = shoot("tv-home-bar-sections", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome.copy(tvMenu = dev.raven.core.pages.TvMenuStyle.TOP)) }, act = {
        settle(500)
        press("up", "ok")
        settle(500)
        check(shows("Kids")) { "OK on Home lists its pages; focused: ${focusedNodes()}" }
        press("down", "ok")
        settle(1_500)
        check(somethingFocused() && !focusedHasText("Home")) { "focus goes into the page; focused: ${focusedNodes()}" }
        press("up")
        settle(300)
        check(focusedHasText("Home") && focusedHasText("Kids")) { "the stop says the page showing; focused: ${focusedNodes()}" }
    }) { c ->
        val pages = listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true), dev.raven.core.pages.CustomPage("uhd", "4K films", pinned = true))
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}, customPages = pages) }
    }

    /** Home in each app theme (Display → Theme): the same rows and cards, drawn in the theme's colours, fonts, corners and focus. */
    private fun themedHome(theme: dev.raven.core.look.AppTheme, arrangement: dev.raven.core.pages.PageArrangement) =
        shoot("tv-home-${theme.name.lowercase()}-${arrangement.name.lowercase()}", { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(appTheme = theme, tvArrangement = arrangement))
        }) { c ->
            WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
        }

    @Test fun homeGlassRows() = themedHome(dev.raven.core.look.AppTheme.GLASS, dev.raven.core.pages.PageArrangement.STACKED)
    @Test fun homeMarqueeRows() = themedHome(dev.raven.core.look.AppTheme.MARQUEE, dev.raven.core.pages.PageArrangement.STACKED)
    @Test fun homeArchiveRows() = themedHome(dev.raven.core.look.AppTheme.ARCHIVE, dev.raven.core.pages.PageArrangement.STACKED)
    @Test fun homeSoftRows() = themedHome(dev.raven.core.look.AppTheme.SOFT, dev.raven.core.pages.PageArrangement.STACKED)
    // The newer themes' focus marks on the first card: Editorial's ink bar, Paper's red bar and ink frame (its dark twin),
    // Signal's mint frame, Velvet's traced gold frame, Poster board's jump and yellow shadow.
    @Test fun homeEditorialRows() = themedHome(dev.raven.core.look.AppTheme.EDITORIAL, dev.raven.core.pages.PageArrangement.STACKED)
    @Test fun homePaperRows() = themedHome(dev.raven.core.look.AppTheme.PAPER, dev.raven.core.pages.PageArrangement.STACKED)
    @Test fun homeSignalRows() = themedHome(dev.raven.core.look.AppTheme.SIGNAL, dev.raven.core.pages.PageArrangement.STACKED)
    @Test fun homeVelvetRows() = themedHome(dev.raven.core.look.AppTheme.VELVET, dev.raven.core.pages.PageArrangement.STACKED)
    /** Drench: the page's surfaces take the focused title's colour once focus rests (core `look/Drench`). */
    @Test fun homeDrenchRows() = themedHome(dev.raven.core.look.AppTheme.DRENCH, dev.raven.core.pages.PageArrangement.STACKED)
    @Test fun homePosterBoardRows() = themedHome(dev.raven.core.look.AppTheme.POSTER_BOARD, dev.raven.core.pages.PageArrangement.STACKED)
    @Test fun homeMarqueeFullArt() = themedHome(dev.raven.core.look.AppTheme.MARQUEE, dev.raven.core.pages.PageArrangement.FULL_ART)

    /** Full art in Marquee with the caption box and the menu open: the box, the menu and its glass in the theme's colours. */
    @Test fun homeMarqueeMenu() = shoot("tv-home-marquee-menu", { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.MARQUEE, tvCaptionBox = true))
    }, act = {
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-home-marquee-caption-box.png")
        press("menu")
        settle(600)
        check(somethingFocused()) { "the menu should take focus" }
    }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** The theme, in Customize → Colors: the page beside is drawn in the one in focus, and OK keeps it. */
    @Test fun themeSetting() {
        lateinit var container: AppContainer
        fun theme() = runBlocking { container.displaySettings.prefs("user-1").first() }.appTheme
        shoot("tv-customize-theme-poster-board", { c -> container = c; c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.SOFT)) }, act = {
            openCustomize()
            question("Colors")
            check(focusedHasText("Soft") && shows("Accent color") && shows("Applies to every page")) { "it opens on the colors in use; focused: ${focusedNodes()}" }
            line("Poster board", "up"); settle(500)
            check(theme() == dev.raven.core.look.AppTheme.SOFT) { "trying saves nothing" }
            press("ok")
            settleUntil("the theme is kept") { theme() == dev.raven.core.look.AppTheme.POSTER_BOARD }
            settle(600)
            check(focusedHasText("Poster board")) { "focused: ${focusedNodes()}" }
        }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }
    }

    /** A drawn page theme shows over Home itself, not only in the picker's preview. */
    @Test fun homeDrawnTheme() = shoot("tv-home-theme-roses", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(pageThemes = mapOf(PageKeys.HOME to dev.raven.core.effects.PageTheme.ROSES)))
    }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** Black menu: the overlay's pop-up card on solid black, the page's theme kept off it. */
    @Test fun blackMenuOverTheme() = shoot("tv-home-black-menu", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenuBlack = true, pageThemes = mapOf(PageKeys.HOME to dev.raven.core.effects.PageTheme.ROSES)))
    }, act = {
        press("menu")
        check(menuOpen()) { "Menu opens the pop-up" }
    }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    @Test fun blackBarOverTheme() = shoot("tv-home-black-bar", { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvMenu = dev.raven.core.pages.TvMenuStyle.TOP, tvMenuBlack = true, pageThemes = mapOf(PageKeys.HOME to dev.raven.core.effects.PageTheme.FLOWERS)))
    }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** One row at a time: Down moves the next row up to the bottom; the others stay hidden. */
    @Test fun rowsOneAtATimeDown() = shoot("tv-home-rows-one-at-a-time-down", { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
    }, act = { press("down") }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** Rows one at a time in each place, with the caption in another corner or beside them. */
    private fun rowLayout(name: String, prefs: dev.raven.core.pages.DisplayPrefs, down: Boolean = false) = shoot(name, { c ->
        c.displaySettings.savePrefs("user-1", prefs)
    }, act = { if (down) press("down") }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    @Test fun rowsAtTopCaptionBottom() = rowLayout("tv-rows-top-caption-bottom-right", rowsHome.copy(
        tvRowPlace = dev.raven.core.pages.RowPlace.TOP, tvCaptionCorner = dev.raven.core.pages.CaptionCorner.BOTTOM_RIGHT, tvRowExtent = dev.raven.core.pages.RowExtent.PARTIAL))

    @Test fun rowsBottomCompactTopLeft() = rowLayout("tv-rows-bottom-compact-top-left", rowsHome.copy(
        tvCaptionCorner = dev.raven.core.pages.CaptionCorner.TOP_LEFT, tvCaptionSize = dev.raven.core.pages.CaptionSize.COMPACT))

    /** The Minimal caption: the title's logo and facts, no description. */
    @Test fun rowsMinimalCaption() = rowLayout("tv-rows-minimal-caption", rowsHome.copy(tvCaptionSize = dev.raven.core.pages.CaptionSize.MINIMAL))

    @Test fun rowsDownTheRight() = rowLayout("tv-rows-right-caption-bottom-left", rowsHome.copy(
        tvRowPlace = dev.raven.core.pages.RowPlace.RIGHT, tvCaptionCorner = dev.raven.core.pages.CaptionCorner.BOTTOM_LEFT), down = true)

    @Test fun rowsDownTheLeftSameSide() = rowLayout("tv-rows-left-caption-top-left", rowsHome.copy(
        tvRowPlace = dev.raven.core.pages.RowPlace.LEFT, tvCaptionCorner = dev.raven.core.pages.CaptionCorner.TOP_LEFT, tvCaptionSize = dev.raven.core.pages.CaptionSize.COMPACT))

    /** Artwork with its cards hidden, reached with a theme on: the title's picture is the page's backdrop, the theme over it. */
    @Test fun cardsHiddenOverTheme() = shoot("tv-cards-hidden-over-theme", { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(pageThemes = mapOf(PageKeys.HOME to dev.raven.core.effects.PageTheme.ROSES)))
        val rows = c.server.homeRows()
        c.displaySettings.save("user-1", rows[1], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, cards = false))
    }, act = { press("down") }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** Full art: the caption alternates corners title by title, as the screensaver's does. */
    @Test fun fullArtCaptionRight() = shoot("tv-full-art-caption-right", act = { press("right") }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /**
     * A title watched with a group: on a library card (or any row but Watching together) just the
     * people mark, beside the user's own check and never on it, no "Behind"/"Level"; the Watching
     * together row's card for it keeps where everyone stands.
     */
    @Test fun groupStandingsOnCards() = shoot("tv-group-standings", act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Behind")).fetchSemanticsNodes().size == 1) { "the standing only on the group's card" }
        check(shows("✓")) { "the library card keeps the user's own check" }
        check(!shows("Invited")) { "an invite says so only on the Watching together row's card" }
    }) { c ->
        val fake = c.server as dev.raven.testing.FakeServer
        fun ep(n: Int, played: Boolean = false) = dev.raven.core.model.MediaItem("s1e$n", "Episode $n", dev.raven.core.model.ItemKind.EPISODE,
            seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = n, user = dev.raven.core.model.UserState(played = played))
        val eps = (1..6).map { ep(it, played = it <= 2) }
        val keep = mapOf(
            "series-1" to dev.raven.core.partners.KeepUp.of("series-1", eps, listOf(dev.raven.core.partners.PartnerProgress("g1", "user-2", "Will", (1..5).map { "s1e$it" }.toSet(), "S1 E5", "s1e6"))),
        )
        val show = dev.raven.core.model.MediaItem("series-1", "The Night Reel", dev.raven.core.model.ItemKind.SERIES, user = dev.raven.core.model.UserState(played = true))
        androidx.compose.runtime.CompositionLocalProvider(
            dev.raven.tv.ui.components.LocalGroupStandings provides keep, dev.raven.tv.ui.components.LocalPartnersInfo provides fake.partnerInfo,
        ) {
            androidx.compose.foundation.layout.Row(Modifier.padding(48.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(32.dp)) {
                // A library card: the check, then the people mark beside it.
                dev.raven.tv.ui.components.MediaCard(show, c.server.imageUrl(show, dev.raven.core.model.ImageKind.PRIMARY, 300), 200.dp, 2f / 3f, onClick = {}, title = "The Night Reel")
                // The Watching together row's card: the people mark and where everyone stands.
                dev.raven.tv.ui.components.MediaCard(eps[2].copy(watchGroupId = "g1"), c.server.imageUrl(eps[2], dev.raven.core.model.ImageKind.PRIMARY, 400), 360.dp, 16f / 9f, onClick = {}, title = "S1:E3")
            }
        }
    }

    /** The focused title's caption: where everyone stands only for the Watching together row's card, never on a library page. */
    @Test fun captionStandingOnlyInTheTogetherRow() = shoot("tv-caption-standing", act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Behind", substring = true)).fetchSemanticsNodes().size == 1) { "only the Watching together caption says it" }
    }) { c ->
        val fake = c.server as dev.raven.testing.FakeServer
        fun ep(n: Int, played: Boolean = false) = dev.raven.core.model.MediaItem("s1e$n", "Episode $n", dev.raven.core.model.ItemKind.EPISODE,
            seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = n, user = dev.raven.core.model.UserState(played = played))
        val eps = (1..6).map { ep(it, played = it <= 2) }
        val keep = mapOf("series-1" to dev.raven.core.partners.KeepUp.of("series-1", eps, listOf(dev.raven.core.partners.PartnerProgress("g1", "user-2", "Will", (1..5).map { "s1e$it" }.toSet(), "S1 E5", "s1e6"))))
        val show = dev.raven.core.model.MediaItem("series-1", "The Night Reel", dev.raven.core.model.ItemKind.SERIES)
        androidx.compose.runtime.CompositionLocalProvider(
            dev.raven.tv.ui.components.LocalGroupStandings provides keep, dev.raven.tv.ui.components.LocalPartnersInfo provides fake.partnerInfo,
        ) {
            androidx.compose.foundation.layout.Column(Modifier.padding(48.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(48.dp)) {
                // A library page's caption: the title and its facts, no standing, no invite.
                dev.raven.tv.ui.components.ArtCaption(show, "Shows", end = false, logoUrl = null)
                // The Watching together row's card: "Behind · Will 3 ahead".
                dev.raven.tv.ui.components.ArtCaption(eps[2].copy(watchGroupId = "g1"), "Watching together", end = false, logoUrl = null, inTogetherRow = true)
            }
        }
    }

    // ---- Effects: each scene held at a moment, over a stand-in page ----
    private fun effectShot(name: String, theme: dev.raven.core.effects.PageTheme? = null, occasion: dev.raven.core.effects.Occasion? = null, at: Float = 3.1f) =
        shoot(name) { dev.raven.tv.ui.effects.EffectStage(theme, occasion, dev.raven.core.effects.EffectsPrefs(), onDismiss = {}, at = at) }

    @Test fun fxThunderstorm() = effectShot("tv-fx-thunderstorm", theme = dev.raven.core.effects.PageTheme.THUNDERSTORM, at = 7.53f)
    @Test fun fxSafari() = effectShot("tv-fx-safari", theme = dev.raven.core.effects.PageTheme.SAFARI, at = 12f)
    @Test fun fxDeepSpace() = effectShot("tv-fx-deep-space", theme = dev.raven.core.effects.PageTheme.DEEP_SPACE, at = 4f)
    @Test fun fxUnderwater() = effectShot("tv-fx-underwater", theme = dev.raven.core.effects.PageTheme.UNDERWATER, at = 6f)
    @Test fun fxHaunted() = effectShot("tv-fx-haunted", theme = dev.raven.core.effects.PageTheme.HAUNTED)
    @Test fun fxDesert() = effectShot("tv-fx-desert", theme = dev.raven.core.effects.PageTheme.DESERT, at = 4f)
    @Test fun fxSnowyForest() = effectShot("tv-fx-snowy-forest", theme = dev.raven.core.effects.PageTheme.SNOWY_FOREST)
    @Test fun fxSuperhero() = effectShot("tv-fx-superhero", theme = dev.raven.core.effects.PageTheme.SUPERHERO_CITY, at = 5.3f)
    @Test fun fxAlienAgents() = effectShot("tv-fx-alien-agents", theme = dev.raven.core.effects.PageTheme.ALIEN_AGENTS, at = 5f)
    @Test fun fxNeonArcade() = effectShot("tv-fx-neon-arcade", theme = dev.raven.core.effects.PageTheme.NEON_ARCADE)
    @Test fun fxOccasions() {
        // One stage per occasion, small, in a grid.
        shoot("tv-fx-occasions") {
            androidx.compose.foundation.layout.Column {
                dev.raven.core.effects.Occasion.entries.chunked(4).forEach { line ->
                    androidx.compose.foundation.layout.Row(Modifier.weight(1f)) {
                        line.forEach { o ->
                            Box(Modifier.weight(1f).fillMaxSize().padding(2.dp).clipToBounds()) {
                                dev.raven.tv.ui.effects.EffectsLayer(null, o, dev.raven.core.effects.EffectsPrefs(), at = 4.2f)
                                androidx.tv.material3.Text(dev.raven.testing.sayEnglish(o.label), Modifier.align(androidx.compose.ui.Alignment.Center))
                            }
                        }
                    }
                }
            }
        }
    }
    /** Only [o], every day of the year. */
    private fun always(o: dev.raven.core.effects.Occasion) = dev.raven.core.effects.EffectsPrefs(
        groupsOff = dev.raven.core.effects.OccasionGroup.entries.toSet() - o.group,
        occasionsOff = o.group.occasions.toSet() - o,
    ).withDates(o, dev.raven.core.effects.OccasionDates(dev.raven.core.effects.MonthDay(1, 1), dev.raven.core.effects.MonthDay(12, 31)))

    /** A holiday's scene on real pages: above stacked rows and a row along the bottom, over a grid and full art. */
    @Test fun fxOverStacked() = steadyRows("tv-fx-over-stacked", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.STACKED, effects = always(dev.raven.core.effects.Occasion.PAL_O_MINE)))
    @Test fun fxOverStackedSun() = steadyRows("tv-fx-over-stacked-sun", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.STACKED, effects = always(dev.raven.core.effects.Occasion.SUMMER_SLOWSTICE)))
    @Test fun fxOverRows() = steadyRows("tv-fx-over-rows", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.ROWS, effects = always(dev.raven.core.effects.Occasion.ST_MARTYS)))
    @Test fun fxOverSteady() = steadyRows("tv-fx-over-steady", steadyHome.copy(effects = always(dev.raven.core.effects.Occasion.CUSH_HOSANNA)))
    @Test fun fxOverFullArt() = steadyRows("tv-fx-over-full-art", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.FULL_ART, effects = always(dev.raven.core.effects.Occasion.MELLOWEEN)))
    @Test fun fxOverStackedBright() = brightHome("stacked-scene", dev.raven.core.pages.PageArrangement.STACKED, dev.raven.core.pages.CaptionCorner.TOP_LEFT) { it.copy(effects = always(dev.raven.core.effects.Occasion.EASYSTER)) }
    @Test fun fxOverLibrary() = libraryShot("tv-fx-over-library", rowsLibrary.copy(effects = always(dev.raven.core.effects.Occasion.THANKIESGIVING))) {}
    @Test fun fxOverStackedStage() = steadyRows("tv-fx-over-stacked-stage", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.STACKED, effects = always(dev.raven.core.effects.Occasion.ST_MARTYS)))
    @Test fun fxOverFullArtStage() = steadyRows("tv-fx-over-full-art-stage", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.FULL_ART, effects = always(dev.raven.core.effects.Occasion.ST_MARTYS)))
    @Test fun fxOverGridStage() = postersFirstShot("fx-stage", rowsLibrary.copy(effects = always(dev.raven.core.effects.Occasion.ST_MARTYS)))
    /** St. Marty's dance through its poses, and the applause. */
    @Test fun fxStMartys() = shoot("tv-fx-st-martys") {
        androidx.compose.foundation.layout.Column {
            listOf(listOf(2f, 6.4f), listOf(10.8f, 15.7f)).forEach { line ->
                androidx.compose.foundation.layout.Row(Modifier.weight(1f)) {
                    line.forEach { at -> Box(Modifier.weight(1f).fillMaxSize().padding(2.dp).clipToBounds().background(androidx.compose.ui.graphics.Color(0xFF2C3E4A))) {
                        dev.raven.tv.ui.effects.EffectsLayer(null, dev.raven.core.effects.Occasion.ST_MARTYS, dev.raven.core.effects.EffectsPrefs(), at = at)
                    } }
                }
            }
        }
    }
    @Test fun fxOverGrid() = postersFirstShot("fx-dudeist", rowsLibrary.copy(effects = always(dev.raven.core.effects.Occasion.THANKIESGIVING)))

    /** The Dudeist holidays, over one title and over rows of cards. */
    private fun dudeist(name: String, shelf: Float?, which: List<dev.raven.core.effects.Occasion>) = shoot(name) {
        androidx.compose.foundation.layout.Column {
            which.chunked(2).forEach { line ->
                androidx.compose.foundation.layout.Row(Modifier.weight(1f)) {
                    line.forEach { o ->
                        Box(Modifier.weight(1f).fillMaxSize().padding(2.dp).clipToBounds().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color(0xFF1C2A3A), androidx.compose.ui.graphics.Color(0xFF46555C), androidx.compose.ui.graphics.Color(0xFF101A20))))) {
                            dev.raven.tv.ui.effects.EffectsLayer(null, o, dev.raven.core.effects.EffectsPrefs(), at = 9.2f, shelf = shelf)
                        }
                    }
                }
            }
        }
    }
    private val dudeist = dev.raven.core.effects.OccasionGroup.DUDEISM.occasions
    @Test fun fxDudeist1() = dudeist("tv-fx-dudeist-1", null, dudeist.take(6))
    @Test fun fxDudeist2() = dudeist("tv-fx-dudeist-2", null, dudeist.subList(6, 12))
    @Test fun fxDudeist3() = dudeist("tv-fx-dudeist-3", null, dudeist.subList(12, 18))
    @Test fun fxDudeist4() = dudeist("tv-fx-dudeist-4", null, dudeist.drop(18))
    @Test fun fxDudeistRows1() = dudeist("tv-fx-dudeist-rows-1", 0.33f, dudeist.take(6))
    @Test fun fxDudeistRows2() = dudeist("tv-fx-dudeist-rows-2", 0.33f, dudeist.subList(6, 12))
    @Test fun fxDudeistRows3() = dudeist("tv-fx-dudeist-rows-3", 0.33f, dudeist.subList(12, 18))
    @Test fun fxDudeistRows4() = dudeist("tv-fx-dudeist-rows-4", 0.33f, dudeist.drop(18))
    @Test fun fxLaborDay() = effectShot("tv-fx-labor-day", occasion = dev.raven.core.effects.Occasion.LABOR_DAY)
    @Test fun fxMarines() = effectShot("tv-fx-marine-corps", occasion = dev.raven.core.effects.Occasion.MARINE_CORPS_BIRTHDAY)
    @Test fun fxAirForce() = effectShot("tv-fx-air-force", occasion = dev.raven.core.effects.Occasion.AIR_FORCE_BIRTHDAY, at = 3.6f)
    @Test fun fxJuly4() = effectShot("tv-fx-independence-day", occasion = dev.raven.core.effects.Occasion.INDEPENDENCE_DAY, at = 9.2f)
    @Test fun fxJuly4b() = effectShot("tv-fx-independence-day-b", occasion = dev.raven.core.effects.Occasion.INDEPENDENCE_DAY, at = 13.7f)
    @Test fun fxChristmas() = effectShot("tv-fx-christmas", occasion = dev.raven.core.effects.Occasion.CHRISTMAS, at = 5f)
    @Test fun fxFestivus() = effectShot("tv-fx-festivus", occasion = dev.raven.core.effects.Occasion.FESTIVUS, at = 2.5f)
    @Test fun fxHalloween() = effectShot("tv-fx-halloween", occasion = dev.raven.core.effects.Occasion.HALLOWEEN, at = 6f)
    @Test fun fxNewYear() = effectShot("tv-fx-new-year", occasion = dev.raven.core.effects.Occasion.NEW_YEAR, at = 9.2f)
    @Test fun fxValentines() = effectShot("tv-fx-valentines", occasion = dev.raven.core.effects.Occasion.VALENTINES, at = 12f)
    @Test fun fxThanksgiving() = effectShot("tv-fx-thanksgiving", occasion = dev.raven.core.effects.Occasion.THANKSGIVING, at = 12f)
    @Test fun fxStPatricks() = effectShot("tv-fx-st-patricks", occasion = dev.raven.core.effects.Occasion.ST_PATRICKS, at = 12f)
    @Test fun fxRoses() = effectShot("tv-fx-roses", theme = dev.raven.core.effects.PageTheme.ROSES, at = 8f)
    @Test fun fxFlowers() = effectShot("tv-fx-flowers", theme = dev.raven.core.effects.PageTheme.FLOWERS, at = 8f)
    @Test fun fxPoetry() = effectShot("tv-fx-poetry", theme = dev.raven.core.effects.PageTheme.POETRY, at = 12f)
    @Test fun prerollVerse() = shoot("tv-preroll-verse") {
        dev.raven.tv.ui.preroll.PrerollScreen(listOf(dev.raven.core.preroll.PrerollStep.Verse(dev.raven.core.poetry.Poems.all[33])), dev.raven.core.preroll.PrerollPrefs(verseSeconds = 20)) {}
    }
    @Test fun prerollOcean() = shoot("tv-preroll-ocean-floor") { dev.raven.tv.ui.preroll.SceneView(dev.raven.core.preroll.PrerollScene.OCEAN_FLOOR, at = 6f) }
    @Test fun prerollAurora() = shoot("tv-preroll-northern-lights") { dev.raven.tv.ui.preroll.SceneView(dev.raven.core.preroll.PrerollScene.NORTHERN_LIGHTS, at = 6f) }
    @Test fun prerollStars() = shoot("tv-preroll-starfield") { dev.raven.tv.ui.preroll.SceneView(dev.raven.core.preroll.PrerollScene.STARFIELD, at = 6f) }
    @Test fun prerollJellyfish() = shoot("tv-preroll-jellyfish") { dev.raven.tv.ui.preroll.SceneView(dev.raven.core.preroll.PrerollScene.JELLYFISH, at = 3f) }
    @Test fun prerollAnimals() = shoot("tv-preroll-animals") { dev.raven.tv.ui.preroll.SceneView(dev.raven.core.preroll.PrerollScene.WILD_ANIMALS, at = 8.5f) }
    @Test fun prerollSettings() = shoot("tv-preroll-settings") { c -> dev.raven.tv.ui.preroll.PrerollSettingsScreen(c) }
    /** The first-run setup, one step at a time (big text, Skip and Back on each, "Step n of N"). */
    private fun setupShot(name: String, step: dev.raven.core.setup.SetupStep, setup: suspend (AppContainer) -> Unit = {}, check: () -> Unit = {}) = shoot(name, setup = { setup(it) }, act = { settle(500); check() }) { c ->
        val libraries by androidx.compose.runtime.produceState(emptyList<dev.raven.core.model.MediaItem>()) { value = c.server.views() }
        val catalog = dev.raven.tv.ui.home.menuCatalog(
            org.robolectric.RuntimeEnvironment.getApplication().resources,
            libraries + listOf(
                dev.raven.core.model.MediaItem("anime-movies", "Anime Movies", dev.raven.core.model.ItemKind.LIBRARY),
                dev.raven.core.model.MediaItem("anime-shows", "Anime TV Shows", dev.raven.core.model.ItemKind.LIBRARY),
            ),
            emptyList(), dev.raven.tv.ui.home.MenuActions(),
        )
        val data = dev.raven.tv.ui.setup.SetupData(
            steps = dev.raven.core.setup.FirstRunSetup.steps(dev.raven.core.setup.SetupFacts(tv = true, profilesToAsk = true, backupsOffered = true, askSound = true, menuSuggestions = true, soundTiming = true, wiring = true, askLook = true, askSubtitles = true, askSpoilers = true)),
            accounts = listOf(
                dev.raven.core.model.SavedAccount(c.server.currentAccountKey ?: "me", "http://demo", "Home server", "user-1", "Alex", null),
                dev.raven.core.model.SavedAccount("other", "http://demo", "Home server", "user-2", "Sam", null),
            ),
            backups = listOf(
                dev.raven.core.backup.BackupSummary("living-room", "Living room TV", "SHIELD Android TV", "tv", System.currentTimeMillis() - 3 * 86_400_000L),
                dev.raven.core.backup.BackupSummary("phone", "Pixel 9", "Pixel 9", "mobile", System.currentTimeMillis() - 86_400_000L),
            ),
            output = dev.raven.core.playback.SoundOutput(dev.raven.core.playback.OutputKind.HDMI, "Living room soundbar", 6),
            suggestions = listOf(dev.raven.core.pages.GroupSuggestion("Anime", listOf("library:anime-movies", "library:anime-shows"))),
            timing = listOf("dts", "truehd", "eac3"),
        )
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.tv.material3.MaterialTheme.colorScheme.background)) {
            // How it's wired, as found from the HDMI device's name (the wiring step shows it).
            if (step == dev.raven.core.setup.SetupStep.WIRING) androidx.compose.runtime.remember {
                kotlinx.coroutines.runBlocking {
                    c.playbackSettings.update {
                        it.copy(wiringFound = dev.raven.core.playback.WiringFound(dev.raven.core.playback.Wiring.TV_THEN_RECEIVER, dev.raven.core.playback.WiringSource.HDMI, dev.raven.core.words.words("wiring_why_in_front", "LG TV SSCR2"), earc = false, name = "LG TV SSCR2"))
                    }
                }
            }
            dev.raven.tv.ui.setup.SetupSteps(c, data, catalog, onSignInAgain = {}, startAt = step)
        }
    }

    @Test fun setupProfile() = setupShot("tv-setup-profile", dev.raven.core.setup.SetupStep.PROFILE) { check(focusedHasText("Continue as")) { "Continue should take focus" } }
    @Test fun setupCopy() = setupShot("tv-setup-copy", dev.raven.core.setup.SetupStep.COPY_SETTINGS) {
        compose.onAllNodesWithText("Start fresh").onFirst().assertExists(); compose.onAllNodesWithText("Step 2 of 9").onFirst().assertExists()
    }
    /** The look: the style in use focused, OK using another at once, then the rest of it question by question, and leaving with only the style. */
    @Test fun setupLook() {
        lateinit var c0: AppContainer
        fun saved() = kotlinx.coroutines.runBlocking { c0.displaySettings.prefs("user-1").first() }
        fun step(name: String) { settle(900); compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png") }
        setupShot("tv-setup-look", dev.raven.core.setup.SetupStep.LOOK, setup = { c0 = it; it.displaySettings.savePrefs("user-1", DisplayPrefs()) }) {
            check(focusedSays("Glass.")) { "the style in use takes focus; focused: ${focusedNodes()}" }
            check(shows("Keep this look") && shows("Easy mode: Off") && shows("Skip the rest")) { "ways on without choosing, and Easy mode" }
            press("right")
            settle(300)
            check(focusedSays("Steady.")) { "focused: ${focusedNodes()}" }
        }
        press("ok")
        step("tv-setup-look-chosen")
        check(focusedHasText("Looks good") && shows("Step 3 of 9")) { "one OK goes on; focused: ${focusedNodes()}" }
        check(saved().style == dev.raven.core.pages.AppStyle.STEADY) { "in use at once" }
        press("down"); press("ok")
        step("tv-setup-look-rest")
        check(shows("How should pages be laid out?") && shows("Question 1 of 4")) { "the style isn't asked again" }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle(600)
        check(focusedHasText("Looks good")) { "Back from the first question: the style; focused: ${focusedNodes()}" }
        press("down"); press("ok")
        settle(600)
        // The first layout that isn't Steady's own.
        press("ok")
        settle(600)
        press("down")
        repeat(3) { if (!focusedHasText("Finish now")) press("right") }
        press("ok")
        step("tv-setup-look-result")
        check(shows("Just Steady") && focusedHasText("Use this look")) { "focused: ${focusedNodes()}" }
        val before = saved()
        press("right"); press("ok")
        settle(600)
        check(shows("Step 4 of 9")) { "Just Steady goes on" }
        check(saved() == before) { "and leaves the answers out" }
    }
    /** Looks good goes on to the next step; Choose another style goes back to the pictures. */
    @Test fun setupLookGood() {
        setupShot("tv-setup-look-good", dev.raven.core.setup.SetupStep.LOOK, setup = { it.displaySettings.savePrefs("user-1", DisplayPrefs()) }) {
            press("ok")
            settle(900)
            check(focusedHasText("Looks good")) { "focused: ${focusedNodes()}" }
            press("down", "down", "ok")
            settle(600)
            check(focusedSays("Glass.")) { "back at the styles, on the one in use; focused: ${focusedNodes()}" }
            press("right", "right", "ok")
            settle(900)
        }
        press("ok")
        settle(600)
        check(shows("Step 4 of 9")) { "goes on" }
    }
    /** A new display profile: Same as takes focus and changes nothing; a style and every question lead on, and Back returns. */
    @Test fun newProfileLook() {
        lateinit var c0: AppContainer
        shoot("tv-new-profile", setup = { c ->
            c0 = c
            c.displaySettings.useProfile("user-1", "tv")
            c.displaySettings.createProfile("user-1", "Bedroom TV", from = "tv")
            c.displaySettings.savePrefs("user-1", DisplayPrefs(tagline = false))
            c.startProfile("Weekend", c.displaySettings.activeProfile("user-1").first())
        }) { c -> dev.raven.tv.ui.setup.NewProfileHost(c) }
        fun step(name: String) { settle(900); compose.onAllNodes(androidx.compose.ui.test.isRoot()).onLast().captureRoboImage("build/outputs/roborazzi/$name.png") }
        check(focusedHasText("Same as Bedroom TV") && shows("Copies everything from the profile you used until now")) { "focused: ${focusedNodes()}" }
        press("down", "ok")
        step("tv-new-profile-style")
        check(shows("Choose your look") && shows("New profile: Weekend") && !shows("Skip the rest"))
        compose.runOnUiThread { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        settle(600)
        check(focusedHasText("Same as Bedroom TV")) { "focused: ${focusedNodes()}" }
        press("down", "down", "ok")
        settle(900)
        check(shows("Which look do you like?") && focusedSays("Glass.") && !shows("Keep your own choices")) { "every question, the style first, and nothing changed yet is Glass; focused: ${focusedNodes()}" }
        press("right", "right", "ok")
        settle(700)
        press("down")
        repeat(3) { if (!focusedHasText("Finish now")) press("right") }
        press("ok")
        step("tv-new-profile-result")
        check(focusedHasText("Use this look") && shows("Leave things as they were")) { "focused: ${focusedNodes()}" }
        press("ok")
        settle(600)
        check(c0.newProfile.value == null) { "answered" }
        val now = kotlinx.coroutines.runBlocking { c0.displaySettings.prefs("user-1").first() }
        check(now.style == dev.raven.core.pages.AppStyle.MARQUEE) { "the new profile has the look: ${now.style}" }
        kotlinx.coroutines.runBlocking {
            c0.displaySettings.useProfile("user-1", c0.displaySettings.profiles("user-1").first().first { it.name == "Bedroom TV" }.id)
            check(c0.displaySettings.prefs("user-1").first().let { it.style == null && !it.tagline }) { "the one it was copied from is as it was" }
        }
    }
    /** Subtitles: Next takes focus; ▲ to the choices, a change showing on the sample and kept. */
    @Test fun setupSubtitles() {
        lateinit var c0: AppContainer
        setupShot("tv-setup-subtitles", dev.raven.core.setup.SetupStep.SUBTITLES, setup = { c0 = it; it.playbackSettings.update { dev.raven.core.playback.PlaybackSettings() } }) {
            check(focusedHasText("Next")) { "focused: ${focusedNodes()}" }
            press("up", "up")
            check(focusedHasText("Size")) { "focused: ${focusedNodes()}" }
            press("ok")
            settle(400)
        }
        val scale = kotlinx.coroutines.runBlocking { c0.playbackSettings.settings.first() }.subtitleStyle.scale
        check(scale > 1f) { "bigger at once; it is $scale" }
        kotlinx.coroutines.runBlocking { c0.playbackSettings.update { dev.raven.core.playback.PlaybackSettings() } }
    }
    /** Spoilers: what's in use takes focus, choosing keeps the answer (so no other device asks) and goes on. */
    @Test fun setupSpoilers() {
        lateinit var c0: AppContainer
        setupShot("tv-setup-spoilers", dev.raven.core.setup.SetupStep.SPOILERS, setup = { c0 = it }) {
            check(focusedHasText("Show everything")) { "focused: ${focusedNodes()}" }
            press("up")
        }
        press("ok")
        settle(600)
        check(shows("How is it connected?")) { "goes on" }
        // The page goes on while the answer is still being saved.
        settleUntil("the answer is kept") { kotlinx.coroutines.runBlocking { c0.displaySettings.prefs("user-1").first() }.let { it.hideSpoilers && it.spoilersAsked } }
        check(dev.raven.core.setup.SetupStep.SPOILERS !in kotlinx.coroutines.runBlocking { c0.setupQuestions(tv = true) })
    }
    @Test fun setupLookMore() = setupShot("tv-setup-look-more", dev.raven.core.setup.SetupStep.LOOK, setup = { it.displaySettings.savePrefs("user-1", DisplayPrefs()) }) {
        press("down")
        check(focusedHasText("More styles")) { "focused: ${focusedNodes()}" }
        press("ok")
        settle(700)
        check(!shows("More styles") && focusedSays("Editorial.")) { "the next one takes focus; focused: ${focusedNodes()}" }
    }
    /** A look built by hand, the setup run again: Keep this look takes focus, so one OK changes nothing. */
    @Test fun setupLookOwn() = setupShot("tv-setup-look-own", dev.raven.core.setup.SetupStep.LOOK, setup = { it.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.PAPER)) }) {
        check(focusedHasText("Keep this look")) { "focused: ${focusedNodes()}" }
    }
    /** How it's wired: the one found from HDMI marked and focused, each with what it means. */
    @Test fun setupWiring() = setupShot("tv-setup-wiring", dev.raven.core.setup.SetupStep.WIRING) {
        compose.onAllNodesWithText("Found from HDMI · LG TV SSCR2 in front", substring = true).onFirst().assertExists()
        check(shows("no HDR reaches the TV")) { "whether HDR reaches the TV, live, on top" }
        check(focusedHasText("Box → TV → receiver")) { "the wiring found takes focus; focused: ${focusedNodes()}" }
    }
    @Test fun setupSound() = setupShot("tv-setup-sound", dev.raven.core.setup.SetupStep.SOUND)

    /** The sound timing check offered at setup: the formats, how long, Check now taking focus. */
    @Test fun setupSoundTiming() = setupShot("tv-setup-sound-timing", dev.raven.core.setup.SetupStep.SOUND_TIMING) {
        check(focusedHasText("Check now")) { "Check now takes focus; focused: ${focusedNodes()}" }
        check(shows("DTS · Dolby TrueHD · Dolby Digital Plus · about 12 min · plays audio from your library")) { "formats and time shown" }
    }
    @Test fun setupMenu() = setupShot("tv-setup-menu", dev.raven.core.setup.SetupStep.MENU) { compose.onAllNodesWithText("Your menu:", substring = true).onFirst().assertExists() }
    @Test fun setupDone() = setupShot("tv-setup-done", dev.raven.core.setup.SetupStep.DONE) { 
        // What's due is worked out from what's kept here (slower on CI): wait for it, then focus is on its button.
        val waited = System.nanoTime()
        repeat(120) { if (!focusedHasText("Run the checks now (")) { Thread.sleep(25); settle(100) } }
        println("setupDone: due checks shown after ${(System.nanoTime() - waited) / 1_000_000} ms")
        // A new box has every check to do: the setup ends by offering them, Later beside it.
        check(focusedHasText("Run the checks now (")) { "the due checks are offered and take focus; focused: ${focusedNodes()}" }
        check(shows("Later")) { "Later is beside it" }
        check(shows("Your setup") && shows("Picture")) { "the setup ends with what you get, as Your setup sees it" }
    }

    /** Settings search: a setting found by the words around it, with where it lives. */
    @Test fun settingsSearch() = shoot("tv-settings-search") {
        dev.raven.tv.ui.settings.SettingsHubScreen(emptyList(), initialQuery = "subtitle")
    }

    @Test fun fxEffectsSettings() = shoot("tv-fx-settings") { c -> dev.raven.tv.ui.effects.EffectsSettingsScreen(c) }

    /** Holidays by group, each with a switch for all of it. */
    @Test fun fxEffectsGroups() = shoot("tv-fx-settings-groups", act = {
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText("Indudependence Day"))
        settle(500)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-fx-settings-dudeist-later.png")
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText("Dudeism: all holidays"))
        settle(500)
    }) { c -> dev.raven.tv.ui.effects.EffectsSettingsScreen(c) }

    /** An occasion's dates: the usual ones stretched, shown as the days it'll cover. */
    @Test fun occasionDates() = shoot("tv-occasion-dates") {
        dev.raven.tv.ui.effects.OccasionDatesDialog(
            dev.raven.core.effects.Occasion.EASTER,
            dev.raven.core.effects.OccasionDates(earlier = 5, later = 1),
            dev.raven.core.effects.Day(2026, 3, 1),
            onSave = {}, onDismiss = {},
        )
    }

    /** Own dates running on past New Year. */
    @Test fun occasionOwnDates() = shoot("tv-occasion-own-dates") {
        dev.raven.tv.ui.effects.OccasionDatesDialog(
            dev.raven.core.effects.Occasion.CHRISTMAS,
            dev.raven.core.effects.OccasionDates(dev.raven.core.effects.MonthDay(12, 20), dev.raven.core.effects.MonthDay(1, 6)),
            dev.raven.core.effects.Day(2026, 11, 22),
            onSave = {}, onDismiss = {},
        )
    }

    @Test fun railRightExits() = prefsShot("tv-rail-exit", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT), {
        press("left")
        org.junit.Assert.assertTrue("Left reaches the rail", focusedHasText("Home"))
        press("right")
        org.junit.Assert.assertFalse("Right leaves the rail", focusedHasText("Home"))
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** The rail kept in view (Signal's layout, any theme): its icons beside the page, Home marked; Left still opens it whole. */
    @Test fun railStays() = prefsShot("tv-rail-stays", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT, tvRailStays = true, appTheme = dev.raven.core.look.AppTheme.SIGNAL), {
        press("left")
        org.junit.Assert.assertTrue("Left still reaches the rail", focusedHasText("Home"))
        press("right")
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Fade in on the Top/Bottom bar: nothing over the art until you move up. */
    @Test fun fadeInBar() = prefsShot("tv-home-fade-hidden", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.TOP, tvMenuAutoHide = true), {
        press("up")
        org.junit.Assert.assertTrue(focusedHasText("Home"))
        press("down")
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Library pages carry the menu too, with their library underlined. */
    /** A library page with a title focused: summary, tabs and more than one row on screen. */
    @Test fun libraryRows() = prefsShot("tv-library-rows", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT), { press("down", "down") }) { c ->
        WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) }
    }
    private fun libraryShot(name: String, prefs: dev.raven.core.pages.DisplayPrefs, check: () -> Unit) = prefsShot(name, prefs, check) { c ->
        WithMenu(c) {
            val p = dev.raven.tv.ui.components.LocalDisplayPrefs.current
            val fullArt = dev.raven.core.pages.PageLooks.forPage(p, PageKeys.library("lib-movies")).tvArrangement.fullArt
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("lib-movies"), overlay = fullArt) { insets ->
                dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}, fullArt = fullArt, insets = insets)
            }
        }
    }
    private val rowsLibrary = dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.ROWS)

    /** The Movies library in its menu frame (so the menu's Customize stop and the panel are there). */
    @Composable
    private fun MoviesWithMenu(c: AppContainer) = WithMenu(c) {
        dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("lib-movies"), overlay = false) { insets ->
            dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}, insets = insets)
        }
    }

    /** The menu's "Customize this page" stop: the Customize panel on the page (on the tab showing). */
    /** The Customize panel open on [page], with nothing behind it. */
    @Composable
    private fun OpenCustomize(c: AppContainer, page: String) = WithMenu(c) {
        dev.raven.tv.ui.pages.CustomizePanel(c, page, androidx.compose.runtime.remember { dev.raven.tv.ui.pages.CustomizeRequest(null, null) }) {}
    }

    /** A title's page as the app shows it: in the frame that holds its Customize panel. */
    @Composable
    private fun TitlePage(c: AppContainer, id: String, seasonId: String? = null) = androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.pages.LocalTvContainer provides c) {
        dev.raven.tv.ui.pages.TitlePageFrame { dev.raven.tv.ui.details.DetailsScreen(c.server, id, seasonId, onPlay = { _, _ -> }, onOpen = {}, trackSetup = { c.trackSetup(it) }) }
    }

    /** More → Customize this page, on a title's page. */
    private fun customizeTitle() {
        settle(800)
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("More")), useUnmergedTree = true)
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(500)
        line("Customize this page")
        press("ok"); settle(1200)
        check(focusedHasText("Layout") && shows("Every film, show, season and episode page")) { "focused: ${focusedNodes()}" }
        check(compose.onAllNodesWithText("Rows").fetchSemanticsNodes().isEmpty() && !shows("Applies to")) { "its questions, on Layout, and no rows; focused: ${focusedNodes()}" }
    }

    private fun openCustomize() {
        press("menu")
        compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and (androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("Customize this page")) or androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("Customize this page"))), useUnmergedTree = true)
            .onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        // The panel asks for its first choice over a few frames: step through them.
        repeat(10) { settle(200) }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Customize")).fetchSemanticsNodes().isNotEmpty()) { "the Customize panel should be open" }
    }

    /** From Customize's first page into one of its lines, by its name: every page's, or ([page]) this page's own, under it. */
    private fun question(name: String, page: Boolean = false) {
        if (page) {
            // Up to Style, then past every page's lines: Colors is only there.
            repeat(16) { if (!focusedHasText("Colors")) { press("up"); settle(150) } }
            repeat(3) { if (!focusedHasText("Colors")) { press("down"); settle(150) } }
            repeat(5) { press("down"); settle(150) }
        }
        repeat(9) { if (!focusedHasText(name)) { press("down"); settle(150) } }
        check(focusedHasText(name)) { "$name should be one of the five; focused: ${focusedNodes()}" }
        press("ok"); settle(900)
    }

    /** Down (or [key]) to a line of the panel with [text]. */
    private fun line(text: String, key: String = "down") {
        repeat(40) { if (!focusedHasText(text)) { press(key); settle(150) } }
        check(focusedHasText(text)) { "$key should reach $text; focused: ${focusedNodes()}" }
    }

    /** Steps the clock (and real time, for the settings store) until [done], 5 s at most. */
    private fun waitFor(done: () -> Boolean) {
        repeat(50) { if (done()) return; Thread.sleep(50); settle(200) }
    }

    /** Up from the first row opens the menu (after the page's own switcher), on the library's line. */
    @Test fun libraryUpToMenu() = libraryShot("tv-library-up-to-menu", rowsLibrary) {
        settle(500)
        repeat(3) { if (!menuOpen()) press("up") }
        check(focusedHasText("Movies")) { "Up past the page's top should open the menu on the library's line; focused: ${focusedNodes()}" }
        check(shows("All")) { "the library's other sections should be beside it" }
    }

    /**
     * The pop-up's two columns on a library: Menu opens on the library's line in the list, its
     * sections beside it, so ▼ reaches the next library at once; ▶ goes to the section showing
     * (Recommended), the line it belongs to keeping its mark, ◀ comes back; OK on the page you're on
     * leaves it as it is; choosing All shows All with focus on the page.
     */
    @Test fun menuPopupSections() = libraryShot("tv-menu-popup-sections", rowsLibrary) {
        settle(500)
        press("menu")
        settle(400)
        check(focusedHasText("Movies")) { "the pop-up should open on the library's line; focused: ${focusedNodes()}" }
        check(shows("All")) { "the library's sections should be on the right" }
        press("down")
        check(focusedHasText("Shows")) { "▼ goes straight to the next library; focused: ${focusedNodes()}" }
        press("up", "right")
        press("left")
        check(focusedHasText("Movies")) { "◀ from the first section should reach the library's line; focused: ${focusedNodes()}" }
        press("right")
        check(focusedHasText("Recommended")) { "▶ should go back into its sections; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-menu-popup-sections-open.png")
        press("left", "ok")
        settle(500)
        check(!menuOpen() && labelSays("Movies, Recommended") && somethingFocused()) { "OK on the page you're on closes the menu; focused: ${focusedNodes()}" }
        press("menu", "right", "right", "ok")
        settle(1_000)
        check(labelSays("Movies, All")) { "choosing All should show it" }
        check(somethingFocused() && !shows("Recommended")) { "the pop-up should close with focus on the page; focused: ${focusedNodes()}" }
    }

    /**
     * The pop-up as it is in use: the name and readout over the buttons, the library's picture in a
     * band of its own, and a row of titles from the section in focus (from what was last loaded),
     * which ▼ reaches: the picture follows the title in focus, and OK opens it.
     */
    @Test fun menuPopupPictureAndPreview() {
        var opened: dev.raven.core.model.MediaItem? = null
        shoot("tv-menu-popup-picture", setup = { c -> c.displaySettings.savePrefs("user-1", rowsLibrary) }, act = {
        settle(500)
        press("menu")
        settle(800)
        check(shows("In Recommended".uppercase())) { "the preview row should be headed by the section in focus" }
        press("right", "right")
        settle(600)
        check(shows("In All".uppercase())) { "the preview row should follow focus to All" }
        press("down")
        settle(600)
        check(!focusedHasText("All") && !focusedHasText("Recommended") && somethingFocused()) { "▼ from the sections reaches the titles; focused: ${focusedNodes()}" }
        check(!shows("In All".uppercase())) { "the line over the row names the title in focus" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-menu-popup-picture-title.png")
        press("up")
        check(focusedHasText("All") || focusedHasText("Recommended")) { "▲ goes back to the sections; focused: ${focusedNodes()}" }
        press("down", "ok")
        settle(600)
        check(opened != null) { "OK on a title opens it" }
    }) { c ->
        val libraries by androidx.compose.runtime.produceState(emptyList<dev.raven.core.model.MediaItem>()) { value = c.server.views() }
        val items by androidx.compose.runtime.produceState(emptyList<dev.raven.core.model.MediaItem>()) {
            value = c.server.views().firstOrNull { it.id == "lib-movies" }?.let { c.server.libraryRows(it).flatMap { r -> r.items } }.orEmpty()
        }
        val lib = libraries.firstOrNull { it.id == "lib-movies" }
        val info = dev.raven.tv.ui.home.MenuStopInfo(
            sections = dev.raven.core.pages.PageSections.forLibrary(emptyList(), hasRecommended = true),
            art = lib?.let { c.server.backdropUrl(it) ?: c.server.imageUrl(it) },
            readout = "16 titles · 2 in progress",
            details = mapOf("recommended" to "4 rows"),
            previews = mapOf("recommended" to dev.raven.core.pages.MenuPreview.of(items.take(7)), "all" to dev.raven.core.pages.MenuPreview.of(items.reversed().take(7))),
        )
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, libraries, emptyList(), dev.raven.tv.ui.home.MenuActions(onTitle = { opened = it }), say = dev.raven.testing.sayEnglish, sections = mapOf(dev.raven.core.pages.MenuStops.library("lib-movies") to info))
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("lib-movies"), overlay = false) { insets ->
                dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}, insets = insets)
            }
        }
    }
    }

    /**
     * A film library kept in subfolders (Jellyfin's own count of it, 2, is its top folders): the pop-up
     * says how many films it holds, asked for once as the menu settles on it, and never the 2.
     */
    @Test fun menuPopupCountsTitlesNotFolders() {
        val lib = dev.raven.core.model.MediaItem("lib-folders", "Films", dev.raven.core.model.ItemKind.LIBRARY, collection = dev.raven.core.model.CollectionKind.MOVIES, childCount = 2)
        var asked = 0
        val fake = FakeServer()
        val server = object : dev.raven.core.MediaServer by fake {
            override suspend fun views() = listOf(lib)
            override suspend fun queryPage(query: dev.raven.core.pages.ItemQuery, startIndex: Int, limit: Int): Pair<List<dev.raven.core.model.MediaItem>, Int> {
                if (query.libraryId == lib.id) asked++
                return fake.queryPage(query, startIndex, limit).first to 11
            }
        }
        shoot("tv-menu-popup-count", server = server, setup = { c -> c.displaySettings.savePrefs("user-1", rowsLibrary) }, act = {
            press("menu")
            check(!shows("2 titles")) { "the library's top folders are not its titles" }
            settle(1_500)
            check(compose.onAllNodes(androidx.compose.ui.test.hasText("11 titles", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "the pop-up should say how many films the library holds" }
            press("menu")
            settle(500)
            press("menu")
            settle(1_500)
            check(asked == 1) { "asked once, not each time the menu opens; asked $asked times" }
        }) { c ->
            val libraries = listOf(lib)
            val stop = dev.raven.core.pages.MenuStops.library(lib.id)
            val sections = dev.raven.tv.ui.home.rememberMenuSections(c, libraries, emptyList(), emptyMap())
            val fetch = dev.raven.tv.ui.home.rememberMenuPreviewFetch(c, libraries)
            val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, libraries, emptyList(), dev.raven.tv.ui.home.MenuActions(onPreviewWanted = fetch), current = stop, say = dev.raven.testing.sayEnglish, sections = sections)
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
                dev.raven.tv.ui.home.MainMenu(stop, overlay = false) {
                    val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                    androidx.tv.material3.Button(onClick = {}, modifier = Modifier.padding(200.dp).focusRequester(focus)) { androidx.tv.material3.Text("Films page") }
                    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                }
            }
        }
    }

    /** A Collections library (one list, no rows): the pop-up shows a random handful of its collections, kept as its list loaded. */
    @Test fun collectionsLibraryPopupPreview() {
        val boxSets = dev.raven.core.model.MediaItem("lib-boxsets", "Collections", dev.raven.core.model.ItemKind.LIBRARY, collection = dev.raven.core.model.CollectionKind.BOX_SETS)
        shoot("tv-collections-library-popup", setup = { c -> c.displaySettings.savePrefs("user-1", rowsLibrary) }, act = {
            settle(1_200)
            // Into the list (this page alone has no tabs to start on), then the menu.
            press("down")
            press("menu")
            settle(800)
            check(shows("In Collections".uppercase())) { "the pop-up shows a preview row of the library's collections" }
        }) { c ->
            val libraries by androidx.compose.runtime.produceState(emptyList<dev.raven.core.model.MediaItem>()) { value = c.server.views() + boxSets }
            val sections = dev.raven.tv.ui.home.rememberMenuSections(c, libraries, emptyList(), emptyMap())
            val stop = dev.raven.core.pages.MenuStops.library("lib-boxsets")
            val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, libraries, emptyList(), dev.raven.tv.ui.home.MenuActions(), current = stop, say = dev.raven.testing.sayEnglish, sections = sections)
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
                dev.raven.tv.ui.home.MainMenu(stop, overlay = false) { _ ->
                    dev.raven.tv.ui.library.BrowseLibrary(c.server, c.displaySettings, boxSets, header = {}, onOpen = {}, onPlay = {})
                }
            }
        }
    }

    /** A server's Playlists library: in the pop-up menu (under More), and its page takes focus when opened, so the remote can move on it. */
    @Test fun playlistsLibraryInPopupAndFocused() {
        val playlistsLib = dev.raven.core.model.MediaItem("lib-playlists", "Playlists", dev.raven.core.model.ItemKind.LIBRARY, collection = dev.raven.core.model.CollectionKind.PLAYLISTS)
        // The menu and More arranged before the server had a Playlists library (Jellyfin shows it once there's a playlist).
        shoot("tv-playlists-library", setup = { c ->
            c.displaySettings.savePrefs("user-1", rowsLibrary.copy(
                tvMenuStops = listOf(dev.raven.core.pages.MenuStops.SEARCH, dev.raven.core.pages.MenuStops.HOME, dev.raven.core.pages.MenuStops.library("lib-movies"), dev.raven.core.pages.MenuStops.library("lib-shows"), dev.raven.core.pages.MenuStops.SETTINGS),
                tvMoreStops = listOf(dev.raven.core.pages.MenuStops.COMICS),
            ))
        }, act = {
            settle(1_000)
            check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "the Playlists page should take focus when it opens" }
            press("menu")
            settle(800)
            // The page's own heading says Playlists too: the menu's line makes a second.
            check(compose.onAllNodes(androidx.compose.ui.test.hasText("Playlists")).fetchSemanticsNodes().size >= 2) { "the Playlists library should be in the pop-up menu (under More)" }
            // Its preview row: a few of the playlists its page showed, kept on the device as it loaded.
            check(shows("In Playlists".uppercase())) { "the pop-up shows a preview row of playlists" }
        }) { c ->
            val libraries by androidx.compose.runtime.produceState(emptyList<dev.raven.core.model.MediaItem>()) { value = c.server.views() + playlistsLib }
            val sections = dev.raven.tv.ui.home.rememberMenuSections(c, libraries, emptyList(), emptyMap())
            val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, libraries, emptyList(), dev.raven.tv.ui.home.MenuActions(), current = dev.raven.core.pages.MenuStops.library("lib-playlists"), say = dev.raven.testing.sayEnglish, sections = sections)
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
                dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("lib-playlists"), overlay = false) { insets ->
                    dev.raven.tv.ui.library.PlaylistsLibrary(c.server, c.displaySettings, playlistsLib, onOpen = {}, onPlay = {})
                }
            }
        }
    }

    /**
     * A group in the pop-up: its pages in one row and, under it, the sections of the page in focus
     * there (the same two rows however many pages the group holds); ▼ from a page to its sections.
     */
    @Test fun menuPopupGroupSections() = shoot("tv-menu-popup-group-sections", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenuGroups = listOf(animeGroup)))
    }, act = {
        press("menu")
        press("down", "down")
        check(focusedHasText("Anime")) { "Down twice from Movies reaches the Anime group; focused: ${focusedNodes()}" }
        press("right")
        check(focusedHasText("Movies")) { "▶ goes to the group's first page; focused: ${focusedNodes()}" }
        check(shows("TV Shows") && shows("Recommended") && shows("All")) { "the group's pages, and the sections of the one in focus under them" }
        press("right")
        check(focusedHasText("TV Shows")) { "▶ moves along the group's pages; focused: ${focusedNodes()}" }
        check(shows("Recommended")) { "the second row shows that page's sections" }
        press("down")
        check(focusedHasText("All") || focusedHasText("Recommended")) { "▼ goes to the page's sections; focused: ${focusedNodes()}" }
        press("up")
        check(focusedHasText("TV Shows") || focusedHasText("Movies")) { "▲ goes back to the pages; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-menu-popup-group-sections-open.png")
    }) { c ->
        val sections = dev.raven.core.pages.PageSections.forLibrary(emptyList(), hasRecommended = true)
        val info = listOf("a1", "a2").associate { dev.raven.core.pages.MenuStops.library(it) to dev.raven.tv.ui.home.MenuStopInfo(sections) }
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, groupLibraries, emptyList(), dev.raven.tv.ui.home.MenuActions(), current = "", say = dev.raven.testing.sayEnglish, sections = info)
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("m"), overlay = false) {
                val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                androidx.tv.material3.Button(onClick = {}, modifier = Modifier.padding(200.dp).focusRequester(focus)) { androidx.tv.material3.Text("Movies page") }
                androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            }
        }
    }

    /** The side rail: the library's sections indented under it, focus on the one showing; ▼ and OK change it. */
    @Test fun menuRailSections() = libraryShot("tv-menu-rail-sections", rowsLibrary.copy(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT)) {
        settle(500)
        press("menu")
        settle(300)
        check(focusedHasText("Recommended")) { "the rail should open on the section showing; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-menu-rail-sections-open.png")
        press("down")
        check(focusedHasText("All")) { "▼ should reach All; focused: ${focusedNodes()}" }
        press("ok")
        settle(1_000)
        check(labelSays("Movies, All")) { "choosing All should show it" }
        check(somethingFocused()) { "focus should be on the page" }
    }

    /**
     * The top bar on a library: the open page's stop is its section switcher ("Movies · Recommended ⌄")
     * and the page draws none of its own. Up from the page reaches it, OK lists the sections under it,
     * and choosing one sends focus into the page; Down goes back to the page.
     */
    @Test fun menuBarSections() = barSections("tv-menu-bar-sections", rowsLibrary)
    @Test fun menuBarSectionsFullArt() = barSections("tv-menu-bar-sections-art", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.FULL_ART))
    /** Faded away, the page's name is said quietly where the switcher was; the bar takes its place. */
    @Test fun menuBarSectionsFadeIn() = barSections("tv-menu-bar-sections-fade", rowsLibrary.copy(tvMenuAutoHide = true))
    private fun barSections(name: String, prefs: dev.raven.core.pages.DisplayPrefs) = libraryShot(name, prefs.copy(tvMenu = dev.raven.core.pages.TvMenuStyle.TOP)) {
        val out = "build/outputs/roborazzi/$name"
        settle(500)
        compose.onRoot().captureRoboImage("$out-rest.png")
        press("up")
        settle(300)
        check(focusedHasText("Movies") && focusedHasText("Recommended")) { "one Up reaches the library's stop, which says its section; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("$out-focused.png")
        press("up")
        check(focusedHasText("Movies")) { "there's nothing above the bar; focused: ${focusedNodes()}" }
        press("down")
        check(somethingFocused() && !focusedHasText("Movies")) { "Down goes back to the page; focused: ${focusedNodes()}" }
        press("up", "ok")
        settle(500)
        check(shows("All")) { "OK lists the sections; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("$out-list.png")
        press("down", "ok")
        settle(1_500)
        check(somethingFocused() && !focusedHasText("Movies")) { "focus goes into the section chosen; focused: ${focusedNodes()}" }
    }

    /** A page kept in More gets a stop of its own on the bar while it's open, to say its section and change it. */
    @Test fun menuBarPageKeptInMore() = libraryShot("tv-menu-bar-from-more", rowsLibrary.copy(
        tvMenu = dev.raven.core.pages.TvMenuStyle.TOP, tvMoreStops = listOf(dev.raven.core.pages.MenuStops.library("lib-movies")),
        tvMenuStops = listOf(dev.raven.core.pages.MenuStops.HOME, dev.raven.core.pages.MenuStops.library("lib-shows"), dev.raven.core.pages.MenuStops.MORE),
    )) {
        settle(500)
        press("up")
        settle(300)
        check(focusedHasText("Movies") && focusedHasText("Recommended")) { "Up reaches the open page's own stop; focused: ${focusedNodes()}" }
        press("right")
        check(focusedHasText("More")) { "just before More; focused: ${focusedNodes()}" }
    }

    /** The dial: the library's spoke says how many sections it has, and OK lists them at the one showing. */
    @Test fun menuDialSections() = libraryShot("tv-menu-dial-sections", rowsLibrary.copy(tvMenu = dev.raven.core.pages.TvMenuStyle.RADIAL)) {
        settle(500)
        press("menu")
        settle(300)
        // Find the library's spoke: each direction from the centre, then back.
        for (dir in listOf("up", "right", "down", "left")) {
            press(dir)
            if (shows("2 sections")) break
            press(when (dir) { "up" -> "down"; "down" -> "up"; "left" -> "right"; else -> "left" })
        }
        check(shows("2 sections")) { "a spoke should say the library's sections" }
        press("ok")
        settle(300)
        check(shows("Recommended") && shows("All")) { "OK should list the sections" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-menu-dial-sections-open.png")
    }

    /** Genres shown as its titles in a view (Artwork, 5 across) instead of rows; Customize → View says so. */
    @Test fun libraryGenresAsView() = shoot("tv-library-genres-as-view", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary)
        c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(
            dev.raven.core.pages.LibraryTab("genres", dev.raven.core.pages.LibraryTabKind.GENRES),
            dev.raven.core.pages.LibraryTab("recommended", dev.raven.core.pages.LibraryTabKind.RECOMMENDED),
            dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL),
        ))
        c.displaySettings.saveView("user-1", "rows/" + dev.raven.core.pages.LibraryTabs.pageKey("lib-movies", dev.raven.core.pages.LibraryTab("genres", dev.raven.core.pages.LibraryTabKind.GENRES)),
            dev.raven.core.pages.TabView(rows = false, view = dev.raven.core.pages.BrowseView.ARTWORK, columns = mapOf(dev.raven.core.pages.BrowseView.ARTWORK to 5)))
    }, act = {
        check(!shows("View:")) { "the tabs bar has no View button any more" }
        // Nothing has focus when the test starts: the first ▼ gives it to the page.
        press("down")
        openCustomize()
        question("Layout", page = true)
        check(focusedHasText("Artwork")) { "Customize → View should open on the view in use; focused: ${focusedNodes()}" }
        check(compose.onAllNodes(androidx.compose.ui.test.isSelected() and androidx.compose.ui.test.hasText("5")).fetchSemanticsNodes().isNotEmpty()) { "the columns in use should be chosen" }
        check(shows("Rows")) { "a tab of rows offers Rows" }
        // The panel itself (a window of its own), with the page beside it.
        compose.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/tv-customize-view-genres.png")
        press("back")
    }) { c -> MoviesWithMenu(c) }

    /** The Collections tab looks like All (Fixed grid): the focused collection's details at the top, ▲ from the first row to its tab. */
    @Test fun libraryCollectionsTab() = shoot("tv-library-collections", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary)
        c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(
            dev.raven.core.pages.LibraryTab("collections", dev.raven.core.pages.LibraryTabKind.COLLECTIONS),
            dev.raven.core.pages.LibraryTab("recommended", dev.raven.core.pages.LibraryTabKind.RECOMMENDED),
        ))
    }, act = {
        press("down")
        settle(500)
        press("up")
        settle(300)
        check(focusedHasDescription("Movies, Collections")) { "Up from the first row should reach the section switcher on Collections; focused: ${focusedNodes()}" }
        check(!shows("View:")) { "no View button on the bar" }
        press("down")
        settle(500)
    }) { c -> MoviesWithMenu(c) }

    /** A library's main page (Recommended) is always its rows: no View button, and no View in its Customize. */
    @Test fun libraryRecommendedNoViewButton() = shoot("tv-library-recommended-no-view", setup = { c -> c.displaySettings.savePrefs("user-1", rowsLibrary) }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("View", substring = true)).fetchSemanticsNodes().isEmpty()) { "Recommended shouldn't have a View button" }
        openCustomize()
        question("Layout", page = true)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("View")).fetchSemanticsNodes().isEmpty()) { "Recommended's Customize shouldn't offer a view" }
        press("back")
    }) { c -> MoviesWithMenu(c) }

    /**
     * Genres as a view: ▲ from the first title goes to the Genres tab; Customize → View → Rows puts it
     * back to rows (saved where it was), and closing the panel leaves focus on the tab.
     */
    @Test fun libraryViewBackToRows() {
        lateinit var container: AppContainer
        val genres = "rows/" + dev.raven.core.pages.LibraryTabs.pageKey("lib-movies", dev.raven.core.pages.LibraryTab("genres", dev.raven.core.pages.LibraryTabKind.GENRES))
        shoot("tv-library-view-back-to-rows", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", rowsLibrary)
            c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(
                dev.raven.core.pages.LibraryTab("genres", dev.raven.core.pages.LibraryTabKind.GENRES),
                dev.raven.core.pages.LibraryTab("recommended", dev.raven.core.pages.LibraryTabKind.RECOMMENDED),
                dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL),
            ))
            c.displaySettings.saveView("user-1", genres, dev.raven.core.pages.TabView(rows = false))
        }, act = {
            // The library opens on its first section, Genres, shown as titles.
            settle(500)
            check(labelSays("Movies, Genres")) { "the library should open on Genres" }
            waitFor { somethingFocused() }
            openCustomize()
            question("Layout", page = true)
            check(focusedHasText("Posters")) { "Customize → View should open on the current view; focused: ${focusedNodes()}" }
            press("left")
            check(focusedHasText("Rows")) { "Rows should be first in View" }
            press("ok")
            fun stored() = runBlocking { container.displaySettings.view("user-1", genres, dev.raven.core.pages.TabView()).first() }
            waitFor { stored().rows }
            check(stored().rows) { "Rows should be saved for the tab: ${stored()}" }
            press("back"); settle(600); press("back")
            waitFor { compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size == 1 && compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty() }
            // Back on the page as rows, focus on it (the rows put it on their first card), never lost or in the menu.
            check(compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size == 1) { "Back should close the panel" }
            check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "something on the page should have focus" }
            check(!menuOpen()) { "the menu should be closed" }
        }) { c -> MoviesWithMenu(c) }
    }

    /** Changing section (Channel up) shows All, says so, and focus goes into it (never to the menu or nowhere). */
    @Test fun librarySectionSwitch() = libraryShot("tv-library-section-switch", rowsLibrary) {
        settle(500)
        channel()
        check(labelSays("Movies, All")) { "the label should say All" }
        check(somethingFocused()) { "focus should be on the page" }
    }

    /**
     * The section switcher at the page's top left: never focused as the page opens; ▲ from the first
     * row reaches it; ◀▶ step through the sections with focus staying on it; OK lists them beside it,
     * and choosing one sends focus into the page.
     */
    @Test fun librarySectionSwitcher() = libraryShot("tv-library-section-switcher", rowsLibrary) {
        settle(500)
        check(!focusedHasDescription("Movies, Recommended")) { "the switcher never takes focus as the page opens; focused: ${focusedNodes()}" }
        repeat(4) { if (!focusedHasDescription("Movies, Recommended")) press("up") }
        check(focusedHasDescription("Movies, Recommended")) { "Up from the first row should reach the switcher; focused: ${focusedNodes()}" }
        check(!menuOpen()) { "the switcher comes before the menu" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-library-section-switcher-focused.png")
        press("right")
        settle(800)
        check(focusedHasDescription("Movies, All")) { "Right should step to All, focus staying on the switcher; focused: ${focusedNodes()}" }
        press("left")
        settle(800)
        check(focusedHasDescription("Movies, Recommended")) { "Left should step back; focused: ${focusedNodes()}" }
        press("ok")
        settle(500)
        check(focusedHasText("Recommended")) { "OK should list the sections at the one showing; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-library-section-switcher-list.png")
        press("down", "ok")
        settle(1_000)
        check(labelSays("Movies, All")) { "choosing All should show it" }
        check(somethingFocused() && !focusedHasDescription("Movies, All")) { "focus should go into the page; focused: ${focusedNodes()}" }
    }

    /** The switcher focused takes the theme's pill and focus colours: square in Editorial, the focus fill in Signal, outlined in Poster board. */
    @Test fun sectionSwitcherEditorial() = switcherInTheme(dev.raven.core.look.AppTheme.EDITORIAL)
    @Test fun sectionSwitcherSignal() = switcherInTheme(dev.raven.core.look.AppTheme.SIGNAL)
    @Test fun sectionSwitcherPosterBoard() = switcherInTheme(dev.raven.core.look.AppTheme.POSTER_BOARD)
    private fun switcherInTheme(theme: dev.raven.core.look.AppTheme) = libraryShot("tv-section-switcher-${theme.name.lowercase()}", rowsLibrary.copy(appTheme = theme)) {
        settle(500)
        repeat(4) { if (!focusedHasDescription("Movies, Recommended")) press("up") }
        check(focusedHasDescription("Movies, Recommended")) { "Up from the first row should reach the switcher; focused: ${focusedNodes()}" }
    }

    /** Full art pages handle their own keys: ▲ from the first row reaches the switcher there too. */
    @Test fun librarySectionSwitcherFullArt() = libraryShot("tv-library-section-switcher-full-art", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.FULL_ART)) {
        settle(500)
        repeat(4) { if (!focusedHasDescription("Movies, Recommended")) press("up") }
        check(focusedHasDescription("Movies, Recommended")) { "Up from the first row should reach the switcher; focused: ${focusedNodes()}" }
        press("right")
        settle(800)
        check(focusedHasDescription("Movies, All")) { "Right should step to All, focus staying on the switcher; focused: ${focusedNodes()}" }
        press("left")
        settle(800)
        check(focusedHasDescription("Movies, Recommended")) { "Left should step back to the full art page, focus staying; focused: ${focusedNodes()}" }
        press("down")
        settle(300)
        check(somethingFocused() && !focusedHasDescription("Movies, Recommended")) { "Down goes back into the page; focused: ${focusedNodes()}" }
    }

    /** The All view: the A–Z bar down the right (away from the menu rail on the left). */
    @Test fun libraryLettersRight() = libraryShot("tv-library-letters-right", rowsLibrary) {
        settle(500)
        channel()
    }

    /** Posters first: the letters appear, with the one you're at beside them, while the titles go by quickly; the last row lines up with no sliver above. */
    @Test fun libraryLettersWhileMoving() = libraryShot("tv-library-letters-moving", rowsLibrary) {
        settle(500)
        channel()
        settle(1500)
        repeat(6) { if (!focusedHasText("Arclight")) press("left") }
        press("down", "down")
        settle(1_600)
        val rows = compose.onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot }.filter { it.width in 150f..400f && it.top > 200f }
        check(rows.isNotEmpty() && rows.all { it.height > it.width }) { "only whole posters at the end of the list: $rows" }
        // White in the strip down the right margin, where the letters are.
        fun lit(): Int {
            val picture = compose.onRoot().captureToImage().asAndroidBitmap()
            var n = 0
            for (x in 1804 until 1850) for (y in 200 until 1000) picture.getPixel(x, y).let { if (android.graphics.Color.luminance(it) > 0.7f) n++ }
            return n
        }
        val atRest = lit()
        compose.onRoot().performKeyInput { repeat(3) { pressKey(androidx.compose.ui.input.key.Key.DirectionRight); advanceEventTime(150) } }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        val moving = lit()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-library-letters-moving-now.png")
        settle(2_500)
        val after = lit()
        check(moving > atRest + 500 && after < atRest + 100) { "the letters show only while moving: at rest $atRest, moving $moving, after $after" }
    }

    /** Posters first in the setups that change its sizes and colours: two whole rows, the title's line whole above them, and the letters (or decades, rating bands) clear at the side. */
    private fun postersFirstShot(name: String, prefs: dev.raven.core.pages.DisplayPrefs, options: dev.raven.core.pages.BrowseOptions = dev.raven.core.pages.BrowseOptions()) =
        shoot("tv-posters-first-$name", setup = { c ->
            c.displaySettings.savePrefs("user-1", prefs)
            c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL)))
            c.displaySettings.saveView("user-1", "browse/lib-movies", options)
        }, act = {
            settle(1_500)
            check(focusedHasText("Arclight")) { "the page opens on its first title; focused: ${focusedNodes()}" }
            // Whole posters only: the next row's top is cut off by the page's foot.
            val tops = compose.onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes()
                .map { it.boundsInRoot }.filter { it.width in 150f..600f && it.height > it.width && it.bottom <= 1080f }.map { it.top.toInt() / 20 }.distinct()
            check(tops.size == 2) { "two whole rows of posters, at ${tops.map { it * 20 }}" }
            press("back")
            settle(600)
            check(!focusedHasText("Arclight") && somethingFocused()) { "Back goes to the letters; focused: ${focusedNodes()}" }
        }) { c ->
            WithMenu(c) {
                dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("lib-movies"), overlay = false) { insets ->
                    dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}, insets = insets)
                }
            }
        }
    /** The All list in the Steady frame: opens on its first title, three whole rows beside the words, and everything reachable: the buttons, the page's name, the letters. */
    private fun steadyList(name: String, prefs: dev.raven.core.pages.DisplayPrefs = rowsLibrary, options: dev.raven.core.pages.BrowseOptions = dev.raven.core.pages.BrowseOptions(), rows: Int = 3, art: String? = null, act: () -> Unit = {}) =
        shoot("tv-steady-list$name", setup = { c ->
            c.displaySettings.savePrefs("user-1", prefs)
            c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(
                dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL), dev.raven.core.pages.LibraryTab("recommended", dev.raven.core.pages.LibraryTabKind.RECOMMENDED),
            ))
            c.displaySettings.saveView("user-1", "browse/lib-movies", options.copy(view = dev.raven.core.pages.BrowseView.STEADY))
        }, act = {
            settle(1_500)
            check(focusedHasText("Arclight")) { "the page opens on its first title; focused: ${focusedNodes()}" }
            val posters = compose.onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes()
                .map { it.boundsInRoot }.filter { it.width in 110f..400f && it.height > it.width * 1.3f && it.bottom <= 1080f }
            check(posters.map { it.top.toInt() / 20 }.distinct().size == rows) { "$rows whole rows of posters: $posters" }
            act()
        }) { c ->
            val server = androidx.compose.runtime.remember {
                if (art == null) c.server else object : dev.raven.core.MediaServer by c.server { override fun backdropUrl(item: MediaItem): String? = art }
            }
            WithMenu(c) {
                dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("lib-movies"), overlay = false) { insets ->
                    dev.raven.tv.ui.library.LibraryScreen(server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}, insets = insets)
                }
            }
        }
    @Test fun librarySteady() = steadyList("") {
        press("right", "right", "down"); settle(600)
        check(shows("Matte Box")) { "the words follow focus" }
    }
    @Test fun librarySteadyKeys() = steadyList("-keys") {
        press("left"); settle(500)
        check(focusedHasText("Sort & filter")) { "Left off the posters reaches the buttons; focused: ${focusedNodes()}" }
        press("right"); settle(300)
        check(focusedHasText("Steady")) { "then the view; focused: ${focusedNodes()}" }
        press("up"); settle(600)
        check(focusedNodes().toString().contains("Movies, All")) { "Up from the buttons is the page's name; focused: ${focusedNodes()}" }
        press("down"); settle(600)
        check(focusedHasText("Sort & filter")) { "Down from it, the buttons; focused: ${focusedNodes()}" }
        press("right", "right"); settle(500)
        check(focusedHasText("Arclight")) { "Right again, back on the poster left; focused: ${focusedNodes()}" }
        press("up"); settle(500)
        check(focusedHasText("Sort & filter")) { "Up from the top row reaches the buttons too; focused: ${focusedNodes()}" }
        press("right", "right", "back"); settle(500)
        check(focusedHasText("A") && !focusedHasText("Arclight")) { "Back goes to the letters; focused: ${focusedNodes()}" }
    }
    @Test fun librarySteadyRight() = steadyList("-right", rowsLibrary.copy(tvCaptionCorner = dev.raven.core.pages.CaptionCorner.BOTTOM_RIGHT))
    /** Bright, busy artwork in the corner: the page's name and the words still read. */
    @Test fun librarySteadyBright() = steadyList("-bright", art = busyArt())
    @Test fun librarySteadyEasy() = steadyList("-easy", rowsLibrary.copy(easyMode = true))
    @Test fun librarySteadyPaper() = steadyList("-paper", rowsLibrary.copy(appTheme = dev.raven.core.look.AppTheme.PAPER, tvLetterBar = dev.raven.core.pages.LetterBarPlace.LEFT))
    @Test fun librarySteadyClock() = steadyList("-clock", rowsLibrary.copy(tvClock = true, tvLetterBar = dev.raven.core.pages.LetterBarPlace.TOP))
    @Test fun librarySteadyDateAdded() = steadyList("-added", options = dev.raven.core.pages.BrowseOptions(sort = dev.raven.core.pages.QuerySort.DATE_ADDED, descending = true))

    /** With filters on, and ▼ off the buttons. */
    @Test fun librarySteadyFilters() = steadyList("-filters", options = dev.raven.core.pages.BrowseOptions(
        watched = dev.raven.core.pages.WatchFilter.UNWATCHED, genres = listOf("Drama"), tags = listOf("noir"),
    )) {
        press("left"); settle(400)
        check(focusedHasText("Sort & filter")) { "focused: ${focusedNodes()}" }
        press("down"); settle(400)
        check(focusedHasText("Arclight")) { "Down past the buttons goes back to the poster left, not across to the letters; focused: ${focusedNodes()}" }
    }
    /** ⏩ in and out of Steady: the titles stay, and focus is never lost. */
    @Test fun librarySteadyChangesView() = steadyList("-changes") {
        press("ff"); settle(1_500)
        check(somethingFocused()) { "the next view has focus" }
        press("rw"); settle(1_500)
        check(shows("Steady") && somethingFocused()) { "and back; focused: ${focusedNodes()}" }
    }
    /** Another tab (Collections) in the same frame. */
    @Test fun librarySteadyCollections() {
        val tab = dev.raven.core.pages.LibraryTab("collections", dev.raven.core.pages.LibraryTabKind.COLLECTIONS)
        shoot("tv-steady-list-collections", setup = { c ->
            c.displaySettings.savePrefs("user-1", rowsLibrary)
            c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(tab, dev.raven.core.pages.LibraryTab("recommended", dev.raven.core.pages.LibraryTabKind.RECOMMENDED)))
            c.displaySettings.saveView("user-1", "browse/lib-movies/collections", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.STEADY))
        }, act = {
            press("down"); settle(500)
            press("left"); settle(300); press("up"); settle(400)
            check(focusedHasDescription("Movies, Collections")) { "the page's name is reachable; focused: ${focusedNodes()}" }
            press("down"); settle(500)
            check(shows("Collections  ·  1 / 2")) { "the quiet line names the tab" }
            check(!focusedHasDescription("Movies, Collections") && somethingFocused()) { "and Down goes back; focused: ${focusedNodes()}" }
        }) { c -> MoviesWithMenu(c) }
    }

    @Test fun postersFirstEasy() = postersFirstShot("easy", rowsLibrary.copy(easyMode = true))
    @Test fun postersFirstPaper() = postersFirstShot("paper", rowsLibrary.copy(appTheme = dev.raven.core.look.AppTheme.PAPER))
    @Test fun postersFirstLettersLeft() = postersFirstShot("letters-left", rowsLibrary.copy(tvLetterBar = dev.raven.core.pages.LetterBarPlace.LEFT))
    @Test fun postersFirstLettersTop() = postersFirstShot("letters-top", rowsLibrary.copy(tvLetterBar = dev.raven.core.pages.LetterBarPlace.TOP))
    @Test fun postersFirstDecades() = postersFirstShot("decades", rowsLibrary, dev.raven.core.pages.BrowseOptions(sort = dev.raven.core.pages.QuerySort.RELEASE_DATE, descending = true))
    @Test fun postersFirstRatings() = postersFirstShot("ratings", rowsLibrary, dev.raven.core.pages.BrowseOptions(sort = dev.raven.core.pages.QuerySort.RATING, descending = true))
    @Test fun postersFirstDateAdded() = postersFirstShot("added", rowsLibrary, dev.raven.core.pages.BrowseOptions(sort = dev.raven.core.pages.QuerySort.DATE_ADDED, descending = true))

    /** Left from the first title in the All view stays on it (focus never lost; the overlay opens with Menu or Up past the top). */
    @Test fun libraryLeftToMenu() = libraryShot("tv-library-left-to-menu", rowsLibrary) {
        settle(500)
        channel()
        // The new section takes focus on its first title.
        val afterDown = focusedNodes()
        // Left along the first row to its first title.
        repeat(6) { if (!focusedHasText("Arclight")) press("left") }
        check(focusedHasText("Arclight")) { "Left within the grid should move to the first title; after down: $afterDown; now: ${focusedNodes()}" }
        press("left")
        check(focusedHasText("Arclight")) { "Left from the first title stays on it; focused: ${focusedNodes()}" }
    }

    /**
     * The All tab: Back deep in the grid goes to the jump bar (down the right) at the stop for where
     * you are, so the A–Z is one press away; Back again leaves (the library controls).
     */
    @Test fun allTabMovesAroundEasily() = libraryShot("tv-library-all-moving", rowsLibrary) {
        settle(500)
        channel()
        check(labelSays("Movies, All")) { "should be on the All section" }
        settle(1500)
        press("down", "down", "down", "down")
        settle(500)
        check(!focusedHasText("Arclight")) { "should be deep in the grid" }
        press("back")
        settle(800)
        val focused = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().single()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        check(focused.boundsInRoot.left > root.width * 0.9f) { "Back deep in the grid should go to the jump bar on the right; focused: ${focusedNodes()} ${focused.boundsInRoot}" }
        val spoken = if (androidx.compose.ui.semantics.SemanticsProperties.ContentDescription in focused.config) focused.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].joinToString() else ""
        check(spoken.length == 1 && spoken[0].isLetter()) { "…on a letter (where you are in the A–Z): '$spoken'" }
    }

    /**
     * The All section laid out as [details] says (details and artwork, or posters
     * first): it opens on the first title, Up reaches Sort in the bar; from there Up opens the
     * menu on the library's line, and Left goes to the section switcher, whose Up opens the menu too; then a title with a picture is focused for the shot.
     */
    private fun browseLayoutShot(name: String, details: Boolean) = shoot(name, setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary.copy(tvGridDetails = details))
    }, act = {
        settle(500)
        channel()
        check(labelSays("Movies, All")) { "should be on the All section" }
        settle(1500)
        check(shows("Sort & filter") && !shows("16 items")) { "the bar has Sort & filter, the count is inside it" }
        repeat(8) { if (!focusedHasText("Arclight")) press("left") }
        check(focusedHasText("Arclight")) { "the section should open on its first title; now: ${focusedNodes()}" }
        press("up")
        settle(500)
        check(focusedHasText("Sort")) { "Up from the first row should reach Sort; focused: ${focusedNodes()}" }
        press("up")
        settle(500)
        check(focusedHasText("Movies") && menuOpen()) { "Up from the bar should open the menu on the library's line; focused: ${focusedNodes()}" }
        press("back")
        settle(500)
        repeat(8) { if (!focusedHasText("Arclight")) press("left") }
        press("up")
        settle(500)
        check(focusedHasText("Sort")) { "Up from the first row should reach Sort again; focused: ${focusedNodes()}" }
        press("left")
        settle(500)
        check(focusedHasDescription("Movies, All") && !menuOpen()) { "Left from Sort should reach the section switcher; focused: ${focusedNodes()}" }
        press("up")
        settle(500)
        check(focusedHasText("Movies") && menuOpen()) { "Up from the switcher should open the menu on the library's line; focused: ${focusedNodes()}" }
        press("back")
        settle(500)
        repeat(8) { if (!focusedHasText("Arclight")) press("left") }
        press("down", "right", "right", "right")
        settle(1_000)
        val card = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
        check(card.bottom <= 1080f && card.top >= 0f) { "the focused title should be scrolled into sight, at $card" }
        // Posters first: two big rows of posters (Automatic columns), the focused one's name and year on the line above.
        if (!details) {
            val tops = compose.onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes()
                .map { it.boundsInRoot }.filter { it.width in 100f..600f && it.height > it.width && it.top >= 0f && it.bottom <= 1080f }.map { it.top.toInt() / 20 }.distinct()
            check(tops.size == 2) { "two whole rows of posters should show, rows at ${tops.map { it * 20 }}" }
            check(shows("Matte Box") && compose.onAllNodes(androidx.compose.ui.test.hasText("★", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "the focused title's name and year show above the posters" }
        }
    }) { c ->
        WithMenu(c) {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("lib-movies"), overlay = false) { insets ->
                dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}, insets = insets)
            }
        }
    }
    /** ▼ and ▲ in a library's grid keep to the column: one row down or up, never the next row's first title. */
    @Test fun browseGridDownKeepsTheColumn() = shoot("tv-browse-grid-column", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary.copy(tvGridDetails = true))
    }, act = {
        settle(500)
        channel()
        settle(1500)
        repeat(8) { if (!focusedHasText("Arclight")) press("left") }
        fun focusedBox() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
        val firstColumn = focusedBox().left
        press("right", "right")
        settle(500)
        val start = focusedBox()
        val startNames = focusedNodes()
        press("down")
        settle(800)
        val below = focusedBox()
        val belowNames = focusedNodes()
        // The grid scrolls as focus goes down, so the column is the check: the same left edge, another title.
        check(kotlin.math.abs(below.left - start.left) < 4f && belowNames != startNames) { "Down should go straight down the column: from $start to $below" }
        press("down")
        settle(800)
        val further = focusedBox()
        // The last row is shorter here (two titles): its last title, never the row's first.
        check(further.left <= start.left + 4f && further.left > firstColumn + 4f && focusedNodes() != belowNames) {
            "Down again: the next row's title in the same column (a shorter last row: its last), not its first: from $start to $further"
        }
        // Up keeps to that title's column, a row at a time.
        repeat(2) {
            val from = focusedBox()
            val fromNames = focusedNodes()
            press("up")
            settle(800)
            check(kotlin.math.abs(focusedBox().left - from.left) < 4f && focusedNodes() != fromNames) { "Up should go straight up the column: from $from to ${focusedBox()}" }
        }
    }) { c ->
        WithMenu(c) {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("lib-movies"), overlay = false) { insets ->
                dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}, insets = insets)
            }
        }
    }

    @Test fun browseWithDetails() = browseLayoutShot("tv-browse-details", details = true)
    @Test fun browseWithoutDetails() = browseLayoutShot("tv-browse-no-details", details = false)

    /** Library pages can be full art like Home, with their tabs top right. */
    @Test fun libraryFullArt() = libraryShot("tv-library-full-art", dev.raven.core.pages.DisplayPrefs()) { press("up") }

    /** Fast-forward on a row: its next artwork style there and then, named for a moment. */
    @Test fun rowStyleFastForward() = libraryShot("tv-row-style-ff", rowsLibrary) {
        press("down", "ff")
        settle(300)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("◀◀ ▶▶", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "the new style should be named" }
        settle(600)
        // Focus stays in the row, on a card: never handed to the menu.
        val focused = compose.onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        check(focused.isNotEmpty()) { "something should keep focus" }
        check(!focusedHasText("Home") && !focusedHasText("Settings") && !focusedHasText("Search")) { "focus went to the menu" }
        // And again, through a style of a different height.
        press("ff", "ff")
        // Focus waits on a holder while the cards are swapped: give it time on a slow machine.
        var waited = 0
        do {
            settle(100)
            waited += 100
        } while (waited < 4000 && compose.onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        // Part of the swap runs on real time: under a busy machine, keep stepping until it settles.
        compose.waitUntil(timeoutMillis = 15_000) {
            settle(100)
            compose.onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        check(!focusedHasText("Home") && !focusedHasText("Settings") && !focusedHasText("Search")) { "focus went to the menu after more steps" }
        // Never left with nothing focused (on a TV that hands focus to the menu), never on the rail at the left edge.
        val after = compose.onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        check(after.isNotEmpty()) { "focus was lost while the style changed" }
        // (The overlay menu takes no room, so the row's holders start at the screen's edge: what
        // matters is that the menu stays closed and its edge isn't where focus went.)
        check(!shows("Customize this page")) { "focus went to the menu" }
        check(!focusedSays("Menu") && !focusedSays("account")) { "focus went to the menu's edge or the corner" }
    }

    /** Customize → a library's sections: its tabs, shown or not, and adding your own. */
    /**
     * Settings → Device backup → Saved backups: Save a backup files it under this TV and its display
     * profile as "1_<date>", locked; opening it offers Restore… and Unlock; unlocked, Delete… asks
     * first (Cancel focused) and removes it from the server.
     */
    @Test fun savedBackups() {
        lateinit var container: AppContainer
        shoot("tv-saved-backups", setup = { c -> container = c }, act = {
            settle(800)
            repeat(6) { if (!focusedHasText("Save a backup")) { press("down"); settle(150) } }
            check(focusedHasText("Save a backup")) { "Save a backup is on the page; focused: ${focusedNodes()}" }
            press("ok")
            var saved = runBlocking { container.backups.savedBackups() }
            repeat(30) { if (saved.isEmpty()) { settle(200); saved = runBlocking { container.backups.savedBackups() } } }
            check(saved.size == 1 && saved[0].slot == 1 && saved[0].locked) { "one backup saved, slot 1, locked: $saved" }
            settle(600)
            check(shows(saved[0].name) && shows("This TV") && shows("Locked")) { "listed under This TV, by its name, locked" }
            repeat(6) { if (!focusedHasText(saved[0].name)) { press("down"); settle(150) } }
            press("ok")
            settle(600)
            check(shows("Restore…") && shows("Unlock") && !shows("Delete…")) { "Restore and Unlock; no Delete while locked" }
            check(focusedHasText("Restore")) { "Restore takes focus; focused: ${focusedNodes()}" }
            press("down")
            check(focusedHasText("Unlock")) { "Unlock below it; focused: ${focusedNodes()}" }
            press("ok")
            settle(400)
            check(shows("Delete…")) { "unlocked, Delete shows" }
            press("ok")
            settle(600)
            check(focusedHasText("Cancel") && shows("It cannot be recovered")) { "deleting asks first, Cancel focused" }
            press("right")
            press("ok")
            repeat(30) { if (saved.isNotEmpty()) { settle(200); saved = runBlocking { container.backups.savedBackups() } } }
            check(saved.isEmpty()) { "deleted from the server: $saved" }
        }) { c -> dev.raven.tv.ui.settings.DeviceBackupScreen(c.backups) }
    }

    /** Restoring a saved backup lists "Display settings" among the differences and puts its display settings back into this device's profile. */
    @Test fun savedBackupRestoresDisplay() {
        lateinit var container: AppContainer
        shoot("tv-saved-backup-restore", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", rowsHome.copy(tvClock = true))
        }, act = {
            val backups = container.backups
            val saved = runBlocking { backups.saveBackup().getOrThrow() }
            runBlocking { container.displaySettings.savePrefs("user-1", rowsHome.copy(tvClock = false)) }
            val preview = runBlocking { backups.preview(saved) }
            check(preview.differences.any { it.setting.key == "backup_display_settings" }) { "the display settings show as a difference: ${preview.differences}" }
            runBlocking { backups.apply(preview) }
            val now = runBlocking { container.displaySettings.prefs("user-1").first() }
            check(now.tvClock) { "the clock is back on, as saved" }
        }) { c -> dev.raven.tv.ui.settings.DeviceBackupScreen(c.backups) }
    }

    /** A settings file that was damaged, with nothing to replace it: what became of it is said once. */
    @Test fun settingsRepaired() {
        val folder = java.io.File(compose.activity.cacheDir, "repair").apply { deleteRecursively(); mkdirs() }
        val stores = listOf("display", "playback", "session", "search", "plugins", "profiles", "backup").map { name ->
            val file = java.io.File(folder, "$name.preferences_pb")
            if (name == "profiles" || name == "session") file.writeBytes(ByteArray(64) { 0xFF.toByte() })
            dev.raven.android.storage.settingsFile(file.absolutePath)
        }
        val repairs = dev.raven.android.backup.SettingsRepairs(dev.raven.android.AppStores(stores[0], stores[1], stores[2], stores[3], stores[4], stores[5], stores[6]))
        shoot("tv-settings-repaired", act = {
            check(shows("Settings repaired") && shows("Profile PINs")) { "what happened is said" }
            check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("OK")).fetchSemanticsNodes().isNotEmpty()) { "OK takes focus" }
        }) { _ -> dev.raven.tv.ui.settings.SettingsRepairPrompt(repairs) }
    }

    /** A library's sections (opened from This page's Sections): only the sections, the first taking focus. */
    @Test fun libraryTabsSetup() = shoot("tv-library-tabs-setup", act = {
        settle(800)
        check(!shows("Theme") && !shows("Layout")) { "theme and layout are beside it in This page, not repeated here" }
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "the first section takes focus" }
    }) { c -> dev.raven.tv.ui.pages.LibraryTabsScreen(c, "lib-movies") }

    @Test fun homeSetup() = shoot("tv-home-setup", { c -> c.displaySettings.saveCustomPages("user-1", listOf(dev.raven.core.pages.CustomPage("kids", "Kids"), dev.raven.core.pages.CustomPage("uhd", "4K films", pinned = false))) }) { c -> dev.raven.tv.ui.pages.HomeSetupScreen(c) }

    /** Up from a cards-hidden row opens the menu on the library's line. */
    @Test fun libraryCardsHiddenUpToMenu() = shoot("tv-library-cards-hidden-up-to-menu", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary)
        val lib = c.server.views().first { it.id == "lib-movies" }
        val rows = c.server.libraryRows(lib)
        c.displaySettings.save("user-1", rows[0], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, cards = false))
    }, act = {
        settle(500)
        repeat(3) { if (!menuOpen()) press("up") }
        check(focusedHasText("Movies")) { "Up from the row should open the menu on the library's line; focused: ${focusedNodes()}" }
    }) { c -> MoviesWithMenu(c) }

    /** The All view as a bouncing box: posters flying round it; Down from the bar catches one. */
    @Test fun libraryBounceView() = shoot("tv-library-bounce", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary)
        c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(
            dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL),
            dev.raven.core.pages.LibraryTab("recommended", dev.raven.core.pages.LibraryTabKind.RECOMMENDED),
        ))
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.BOUNCE))
    }, act = {
        settle(2_000)
        press("down", "down", "down")
        val focused = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
        check(focused.isNotEmpty() && kotlin.math.abs(focused.first().boundsInRoot.width - 80f) < 2f) { "Down past the set buttons should catch a poster in the box, got ${focused.map { it.boundsInRoot }}" }
    }) { c -> WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) } }

    /** A library's All tab in [view]: Down from the bar into it, then Right twice; something in it keeps focus. */
    private fun showViewShot(view: dev.raven.core.pages.BrowseView, downs: Int = 2, rights: Int = 2, then: List<String> = emptyList(), name: String = view.name.lowercase(), lines: dev.raven.core.pages.CollageLines? = null, composition: dev.raven.core.pages.Composition? = null, theme: dev.raven.core.look.AppTheme? = null, check: (() -> Unit)? = null) = shoot("tv-library-view-$name", setup = { c ->
        c.displaySettings.savePrefs("user-1", if (theme == null) rowsLibrary else rowsLibrary.copy(appTheme = theme))
        c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(
            dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL),
            dev.raven.core.pages.LibraryTab("recommended", dev.raven.core.pages.LibraryTabKind.RECOMMENDED),
        ))
        // The pattern and lines are this list's own, saved with its view.
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(
            view = view, collageLines = lines ?: dev.raven.core.pages.CollageLines.GENRE, composition = composition ?: dev.raven.core.pages.Composition.HIERARCHICAL,
        ))
    }, act = {
        repeat(downs) { press("down") }
        repeat(rights) { press("right") }
        then.forEach { press(it) }
        settle(1_600)
        if (check != null) check() else {
            val focused = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
            // The view starts just under the tabs bar (Sort and Filters sit at its end).
            check(focused.isNotEmpty() && focused.first().boundsInRoot.top > 110f) { "focus should be in the ${view.label} view, got ${focused.map { it.boundsInRoot }}" }
        }
    }) { c -> WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) } }

    @Test fun libraryCoverFlow() = showViewShot(dev.raven.core.pages.BrowseView.COVERFLOW)
    @Test fun libraryBookshelf() = showViewShot(dev.raven.core.pages.BrowseView.SHELF)
    @Test fun libraryTimeline() = showViewShot(dev.raven.core.pages.BrowseView.TIMELINE)
    @Test fun libraryWall() = showViewShot(dev.raven.core.pages.BrowseView.WALL)
    @Test fun libraryRolodex() = showViewShot(dev.raven.core.pages.BrowseView.ROLODEX)
    @Test fun libraryStarfield() = showViewShot(dev.raven.core.pages.BrowseView.STARFIELD, downs = 3)
    /** The deck after five deals: the dealt cards lie scattered on the table behind. */
    @Test fun libraryDeck() = showViewShot(dev.raven.core.pages.BrowseView.DECK, downs = 3, rights = 5)
    /** Vortex: down the tunnel two titles; then OK peels the chosen card out with Details and Play. */
    @Test fun libraryVortex() = showViewShot(dev.raven.core.pages.BrowseView.VORTEX)
    @Test fun libraryVortexPeeled() = showViewShot(dev.raven.core.pages.BrowseView.VORTEX, then = listOf("ok"), name = "vortex-peeled")
    /** Volumes: the third book open; then ▼ turns to its facts and cast. */
    @Test fun libraryVolumes() = showViewShot(dev.raven.core.pages.BrowseView.VOLUMES)
    @Test fun libraryVolumesTurned() = showViewShot(dev.raven.core.pages.BrowseView.VOLUMES, then = listOf("down"), name = "volumes-turned")
    /** Collage with genre lines; with director lines; and the lightbox. */
    @Test fun libraryCollage() = showViewShot(dev.raven.core.pages.BrowseView.COLLAGE)
    @Test fun libraryCollageDirectors() = showViewShot(dev.raven.core.pages.BrowseView.COLLAGE, name = "collage-directors", lines = dev.raven.core.pages.CollageLines.DIRECTOR)
    @Test fun libraryCollageLightbox() = showViewShot(dev.raven.core.pages.BrowseView.COLLAGE, then = listOf("ok"), name = "collage-lightbox")
    /** Back from inside Vortex: onto the jump bar, at the chosen title's letter. */
    @Test fun libraryBackToJumpBar() = showViewShot(dev.raven.core.pages.BrowseView.VORTEX, then = listOf("back"), name = "vortex-jump-bar")

    /** ⏩ in the grid: the next view (Artwork), at the same title; the bar's view button names it, no note over the page. */
    @Test fun libraryFastForwardChangesView() = shoot("tv-library-ff-view", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary)
        c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL)))
    }, act = {
        repeat(2) { press("down") }
        press("right")
        press("ff")
        settle(500)
        check(compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("View: Artwork")).fetchSemanticsNodes().isNotEmpty()) { "the view button should name the new view" }
        check(!shows(" of ${dev.raven.core.pages.BrowseView.entries.size}")) { "no note over the page saying the view" }
    }) { c -> WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) } }

    /** With filters on and many tabs, the tabs bar stays on one line: tabs and buttons never wrap. */
    @Test fun libraryBarWithFilters() = shoot("tv-library-bar-filters", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary)
        c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(
            dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL),
            dev.raven.core.pages.LibraryTab("rec", dev.raven.core.pages.LibraryTabKind.RECOMMENDED),
            dev.raven.core.pages.LibraryTab("col", dev.raven.core.pages.LibraryTabKind.COLLECTIONS),
            dev.raven.core.pages.LibraryTab("gen", dev.raven.core.pages.LibraryTabKind.GENRES),
            dev.raven.core.pages.LibraryTab("unw", dev.raven.core.pages.LibraryTabKind.UNWATCHED),
            dev.raven.core.pages.LibraryTab("dec", dev.raven.core.pages.LibraryTabKind.DECADES),
        ))
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(
            sort = dev.raven.core.pages.QuerySort.DATE_ADDED, descending = true, watched = dev.raven.core.pages.WatchFilter.UNWATCHED,
            genres = listOf("Drama"), tags = listOf("noir"),
        ))
    }, act = {
        // The bar has the page's label and its buttons; the sections are in the menu, not on the page.
        settle(500)
        check(labelSays("Movies, All")) { "the label says where you are" }
        check(!shows("Decades")) { "no tabs on the page" }
        // Filters on: Sort & filter accented (no count, no Clear filters in the bar).
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Sort & filter") and androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Filters on")).fetchSemanticsNodes().isNotEmpty()) { "Sort & filter should be accented with filters on" }
        check(!shows("Clear filters") && !shows("Filters ·")) { "no count or Clear filters in the bar" }
    }) { c -> MoviesWithMenu(c) }

    /**
     * Sort & filter in two columns: the count and Clear filters at the top beside Done, the filters
     * that are on as chips under them, the parts on the left (the sort first, the codecs just above
     * the tags at the bottom), each with what it's set to; the focused part's choices on the right.
     */
    @Test fun libraryFilterPanel() = shoot("tv-library-filter-panel", act = {
        fun top(text: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes().first().boundsInRoot.top
        // Where a part sits in the scrolling column, scrolled out of sight or not (bounds are clipped).
        fun at(text: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(text), useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
        check(kotlin.math.abs(top("Clear filters") - top("Done")) < 4f) { "Clear filters sits beside Done, at the top" }
        check(shows("780 titles")) { "the count is in the panel" }
        check(focusedHasText("Done")) { "focused: ${focusedNodes()}" }
        check(shows("Unwatched  ✕") && shows("noir  ✕")) { "the filters that are on, as chips" }
        check(at("Sort by") < at("Watched")) { "the sort comes first" }
        check(at("Genres") < at("Video codec") && at("Audio codec") < at("Tags")) { "the codecs sit just above the tags" }
        // Into the parts: the sort's choices on the right, then Watched's as the focus moves down.
        press("down")
        check(focusedHasText("Sort by")) { "▼ from Done goes into the parts; focused: ${focusedNodes()}" }
        check(shows("Date added")) { "Sort by's choices on the right" }
        press("down", "down")
        check(focusedHasText("Watched")) { "focused: ${focusedNodes()}" }
        check(shows("In progress")) { "Watched's choices on the right" }
        press("right")
        check(focusedHasText("Unwatched")) { "▶ lands on the chosen choice; focused: ${focusedNodes()}" }
    }) { c ->
        dev.raven.tv.ui.library.FilterDialog(
            dev.raven.core.pages.BrowseOptions(watched = dev.raven.core.pages.WatchFilter.UNWATCHED, tags = listOf("noir")),
            genres = listOf("Drama", "Comedy"),
            available = dev.raven.core.model.LibraryFilters(genres = listOf("Drama", "Comedy"), years = listOf(1999, 2010), tags = (1..80).map { "tag $it" } + "noir"),
            codecs = true, onChange = {}, onDismiss = {}, total = 780,
        )
    }

    /** Tags in a panel of their own: most used first a page at a time, and typing finds them. */
    @Test fun libraryTagPanel() {
        val tags = (1..60).map { "tag %02d".format(it) } + listOf("film noir", "noir", "Neo-noir", "heist")
        val counts = mapOf("heist" to 30, "noir" to 12, "film noir" to 9) + (1..60).associate { "tag %02d".format(it) to 1 }
        var toggled: String? = null
        shoot("tv-library-tag-panel", act = {
            check(shows("Most used first · page 1 of 3")) { "paged, most used first" }
            press("down"); press("down")
            check(focusedHasText("heist")) { "▼ from the box goes to the most used tag; focused: ${focusedNodes()}" }
            press("ok")
            settle(300)
            check(toggled == "heist") { "OK chooses it" }
        }) {
            dev.raven.tv.ui.library.TagPanel(tags, chosen = emptyList(), counts = { counts }, onToggle = { toggled = it }, onClear = {}, onDismiss = {})
        }
    }

    /** Sorted by release date: the jump bar is decades. */
    @Test fun libraryJumpBarDecades() = shoot("tv-library-jump-decades", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary)
        c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL)))
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COVERFLOW, sort = dev.raven.core.pages.QuerySort.RELEASE_DATE, descending = true))
    }, act = {
        repeat(2) { press("down") }
        press("back")
        settle(500)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("2010s")).fetchSemanticsNodes().isNotEmpty()) { "the jump bar should be decades" }
    }) { c -> WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) } }

    /** Corridor: two posters along, the grid round the chosen one lit; then OK peels it off the wall. */
    @Test fun libraryCorridor() = showViewShot(dev.raven.core.pages.BrowseView.CORRIDOR)
    @Test fun libraryCorridorPeeled() = showViewShot(dev.raven.core.pages.BrowseView.CORRIDOR, then = listOf("ok"), name = "corridor-peeled")
    /** Composition, Hierarchical: one large title, two medium, eight small; the chosen one on the small row, named under it. */
    @Test fun libraryComposition() = showViewShot(dev.raven.core.pages.BrowseView.COMPOSITION, downs = 1)
    /** Composition, Rule of thirds: nine artwork pictures three by three, the chosen one named at its foot. */
    @Test fun libraryCompositionThirds() = showViewShot(dev.raven.core.pages.BrowseView.COMPOSITION, downs = 1, rights = 1, name = "composition-thirds", composition = dev.raven.core.pages.Composition.THIRDS)
    /** Composition, Dynamic symmetry: posters where the diagonals cross, the largest in the middle; ▼ from it reaches the crossing below. */
    @Test fun libraryCompositionSymmetry() = showViewShot(dev.raven.core.pages.BrowseView.COMPOSITION, downs = 1, rights = 0, name = "composition-symmetry", composition = dev.raven.core.pages.Composition.DYNAMIC_SYMMETRY)
    /** Composition, Diagonal phi: the list down the diagonal, the third title chosen and largest where the diagonals cross, its picture above and details below. */
    @Test fun libraryCompositionDiagonal() = showViewShot(dev.raven.core.pages.BrowseView.COMPOSITION, downs = 1, rights = 2, name = "composition-diagonal", composition = dev.raven.core.pages.Composition.DIAGONAL_PHI)
    /** Composition, Golden triangle: the chosen title low on the left, the next ones climbing the diagonal, its picture above it and details lower right. */
    @Test fun libraryCompositionTriangle() = showViewShot(dev.raven.core.pages.BrowseView.COMPOSITION, downs = 1, rights = 1, name = "composition-triangle", composition = dev.raven.core.pages.Composition.GOLDEN_TRIANGLE)
    /** Composition, Phi grid: the third title chosen in the centre column, named under it; the two before on the left, the two after on the right. */
    @Test fun libraryCompositionPhi() = showViewShot(dev.raven.core.pages.BrowseView.COMPOSITION, downs = 1, rights = 2, name = "composition-phi", composition = dev.raven.core.pages.Composition.PHI_GRID)
    /** Composition, Fibonacci spiral: the second title chosen, filling the largest square with its words; the next ones winding inward. */
    /** Shared views in contrasting themes: Poster board's square places and yellow focus, Velvet's gold over Vortex. */
    @Test fun libraryCompositionPosterBoard() = showViewShot(dev.raven.core.pages.BrowseView.COMPOSITION, downs = 1, rights = 1, name = "composition-poster-board", theme = dev.raven.core.look.AppTheme.POSTER_BOARD)
    @Test fun libraryVortexVelvet() = showViewShot(dev.raven.core.pages.BrowseView.VORTEX, name = "vortex-velvet", theme = dev.raven.core.look.AppTheme.VELVET)

    @Test fun libraryCompositionSpiral() = showViewShot(dev.raven.core.pages.BrowseView.COMPOSITION, downs = 1, rights = 1, name = "composition-spiral", composition = dev.raven.core.pages.Composition.SPIRAL)
    /**
     * The spiral turning: each title's picture is asked for at one size only (its square's size
     * changing every frame as it glides used to ask anew every frame, so pictures never arrived).
     */
    @Test fun compositionSpiralAsksForEachPictureOnce() {
        val asked = java.util.concurrent.ConcurrentHashMap<String, MutableSet<Int>>()
        shoot("tv-library-view-composition-spiral-turned", setup = { c ->
            c.displaySettings.savePrefs("user-1", rowsLibrary)
            c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL)))
            c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COMPOSITION, composition = dev.raven.core.pages.Composition.SPIRAL))
        }, act = {
            press("down")
            settle(800)
            repeat(4) { press("right"); settle(60); settle(60); settle(60); settle(400) }
            val many = asked.filterValues { it.size > 1 }
            check(many.isEmpty()) { "each title's picture should be asked for at one size, but: $many" }
        }) { c ->
            val counting = androidx.compose.runtime.remember {
                object : dev.raven.core.MediaServer by c.server {
                    override fun backdropUrl(item: MediaItem, maxWidth: Int): String? {
                        asked.getOrPut(item.id) { java.util.concurrent.ConcurrentHashMap.newKeySet() }.add(maxWidth)
                        return c.server.backdropUrl(item, maxWidth)
                    }
                }
            }
            WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(counting, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) }
        }
    }

    /** The Composition view writes about titles as What's shown has it: Year and Community rating off, neither shows. */
    @Test fun compositionFollowsWhatsShown() = shoot("tv-library-view-composition-whats-shown", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary.copy(year = false, communityRating = false))
        c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL)))
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COMPOSITION))
    }, act = {
        press("down")
        settle(1_200)
        check(shows("PG-13")) { "the facts line should still show what's on" }
        check(!shows("★") && !shows("1980")) { "no rating or year with them off in What's shown" }
    }) { c -> WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) } }

    /** Past the small row's end, ▶ turns to the next page (the last five titles), the first place chosen. */
    @Test fun libraryCompositionNextPage() = showViewShot(dev.raven.core.pages.BrowseView.COMPOSITION, downs = 1, rights = 3, name = "composition-page-2")
    /** Composition's pattern has its own button beside the view's: it opens the patterns, and the one picked is saved for this list. */
    @Test fun compositionPatternButton() {
        lateinit var container: AppContainer
        shoot("tv-library-composition-pattern-button", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", rowsLibrary)
            c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL)))
            c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COMPOSITION))
        }, act = {
            settle(800)
            compose.onNode(androidx.compose.ui.test.hasContentDescription("Pattern: Hierarchical").and(androidx.compose.ui.test.hasClickAction())).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settle(600)
            check(shows("Fibonacci spiral") && shows("Rule of thirds")) { "the button opens the patterns" }
            compose.onNode(androidx.compose.ui.test.hasText("Rule of thirds").and(androidx.compose.ui.test.hasClickAction())).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settle(800)
            val saved = kotlinx.coroutines.runBlocking { container.displaySettings.view("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions()).first() }
            check(saved.composition == dev.raven.core.pages.Composition.THIRDS) { "the pattern picked is saved for this list, was ${saved.composition}" }
            check(shows("Rule of thirds")) { "the button names the pattern now in use" }
        }) { c -> WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) } }
    }

    /** Sorted by rating: the jump bar's few stops ("9+" to "<5") in bigger type, still inside the slim strip. */
    @Test fun libraryRatingJumpBar() = shoot("tv-library-rating-jump-bar", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary)
        c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL)))
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(sort = dev.raven.core.pages.QuerySort.RATING, descending = true))
    }, act = {
        settle(800)
        val label = compose.onAllNodes(androidx.compose.ui.test.hasText("9+"), useUnmergedTree = true).fetchSemanticsNodes().first()
        val stop = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Rated 9 and up")).fetchSemanticsNodes().first()
        check(label.size.height >= 18 && label.boundsInRoot.width <= stop.boundsInRoot.width + 0.5f) { "bigger type, inside the strip: label ${label.boundsInRoot}, stop ${stop.boundsInRoot}" }
    }) { c -> WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) } }

    /** A paged Composition, on its second page: ▲ from the top places goes up to the bar's buttons, not back a page. */
    @Test fun compositionUpFromTopGoesToBar() = showViewShot(dev.raven.core.pages.BrowseView.COMPOSITION, downs = 1, rights = 3, then = listOf("up"), name = "composition-up-to-bar", check = {
        check(focusedHasText("Sort & filter") || focusedHasText("Composition") || focusedHasText("Hierarchical")) { "▲ from the top of a later page reaches the bar; focused: ${focusedNodes()}" }
    })

    /** Holding ▲ in a drawn view (Vortex, deep in it) goes straight up to the bar's buttons and stops there. */
    @Test fun showViewHoldUpGoesToBar() = showViewShot(dev.raven.core.pages.BrowseView.VORTEX, rights = 5, name = "vortex-hold-up", check = {
        holdKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
        check(focusedHasText("Sort & filter")) { "holding ▲ reaches the bar's first button and stays there; focused: ${focusedNodes()}" }
    })

    /** Panes: two flown through, the third on the glass in front. */
    @Test fun libraryPanes() = showViewShot(dev.raven.core.pages.BrowseView.PANES)
    /** Pavement: two passed (blown off), the third stood up with its words. */
    @Test fun libraryPavement() = showViewShot(dev.raven.core.pages.BrowseView.PAVEMENT)

    /**
     * Choosing a show view in Customize (the box, which isn't a grid) rebuilds the All tab behind the
     * panel; closing it leaves focus on Sort (switching to the box used to drop it to the menu).
     */
    @Test fun libraryViewSwitchKeepsFocus() {
        lateinit var container: AppContainer
        shoot("tv-library-view-switch", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", rowsLibrary)
            c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL)))
        }, act = {
            // The View button is back: the on-screen way to what ⏪ ⏩ do.
            check(compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("View: Posters")).fetchSemanticsNodes().isNotEmpty()) { "the bar has the view's button, named for it (⏪ ⏩ on screen)" }
            openCustomize()
            question("Layout", page = true)
            check(focusedHasText("Posters")) { "Customize → View should open on Posters; focused: ${focusedNodes()}" }
            press("down")
            repeat(4) { if (!focusedHasText("More views")) press("right") }
            check(focusedHasText("More views")) { "a few views, then More views; focused: ${focusedNodes()}" }
            check(!shows("Bouncing box")) { "the rest wait under More views" }
            press("ok")
            settle(600)
            check(focusedHasText("Bouncing box")) { "should reach Bouncing box; focused: ${focusedNodes()}" }
            press("ok")
            fun stored() = runBlocking { container.displaySettings.view("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions()).first() }
            waitFor { stored().view == dev.raven.core.pages.BrowseView.BOUNCE }
            check(stored().view == dev.raven.core.pages.BrowseView.BOUNCE) { "the view should be saved for All: ${stored()}" }
            check(focusedHasText("Bouncing box")) { "focus stays on the choice in the panel" }
            press("back"); settle(600)
            check(focusedHasText("Layout") && focusedHasText("Bouncing box")) { "Back goes to the five questions, Layout saying the view; focused: ${focusedNodes()}" }
            press("back")
            waitFor { focusedHasText("Sort") }
            check(focusedHasText("Sort")) { "closing the panel should leave focus on Sort; focused: ${focusedNodes()}" }
        }) { c -> MoviesWithMenu(c) }
    }

    /** Customize on the All tab → View → Artwork: the grid shows artwork (wide cards with their names), columns offered for it. */
    @Test fun customizeAllTabArtwork() {
        lateinit var container: AppContainer
        shoot("tv-customize-all-artwork", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", rowsLibrary)
            c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL)))
        }, act = {
            openCustomize()
            question("Layout", page = true)
            check(shows("Columns")) { "Posters offers its columns" }
            press("right", "right")
            check(focusedHasText("Artwork")) { "Artwork is two along from Posters; focused: ${focusedNodes()}" }
            press("ok")
            fun stored() = runBlocking { container.displaySettings.view("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions()).first() }
            waitFor { stored().view == dev.raven.core.pages.BrowseView.ARTWORK }
            check(stored().view == dev.raven.core.pages.BrowseView.ARTWORK) { "Artwork should be saved for All: ${stored()}" }
            // Artwork's own column choices (2 to 6), 4 across by default.
            check(compose.onAllNodes(androidx.compose.ui.test.isSelected() and androidx.compose.ui.test.hasText("4")).fetchSemanticsNodes().isNotEmpty()) { "Artwork's 4 across should be chosen" }
            check(shows("Columns") && compose.onAllNodes(androidx.compose.ui.test.hasText("2")).fetchSemanticsNodes().isNotEmpty()) { "Artwork's columns should be offered" }
            press("back"); settle(400)
            press("back")
            waitFor { focusedHasText("Sort") }
            check(focusedHasText("Sort")) { "closing the panel should leave focus on Sort; focused: ${focusedNodes()}" }
            // Into the grid: its cards are artwork now (wide).
            press("down")
            settle(500)
            val card = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
            check(card.width > card.height) { "the grid should show artwork (wide cards), focused card at $card" }
            press("up")
            settle(500)
            check(focusedHasText("Sort")) { "Up from the first row should reach Sort; focused: ${focusedNodes()}" }
            press("down")
            settle(800)
        }) { c -> MoviesWithMenu(c) }
    }

    /** Home rows over a smart gradient: the page's colour taken from the focused title. */
    @Test fun homeSmartGradient() = shoot("tv-home-smart-gradient", { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(pageBackdrops = mapOf(PageKeys.HOME to dev.raven.core.effects.PageBackdrop.SMART_GRADIENT)))
    }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** A More from page: one row as Home's are, over the background chosen for these pages. */
    @Test fun moreFromPage() = shoot("tv-more-from", { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(pageBackdrops = mapOf(PageKeys.MORE_FROM to dev.raven.core.effects.PageBackdrop.SUNSET)))
    }, act = { press("down") }) { c ->
        WithMenu(c) { dev.raven.tv.ui.search.PersonScreen(c.server, dev.raven.core.model.Person("", "More from 2023"), onOpen = {}, year = 2023, displaySettings = c.displaySettings) }
    }

    /**
     * Home with tabs (pinned pages), rows one at a time: Right past a row's last card stays in the row (it
     * used to jump to the tabs); Left off its first card opens the menu; Back from the menu comes back
     * to that card, not the tabs.
     */
    @Test fun homeMenuAndBack() = shoot("tv-home-menu-and-back", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
    }, act = {
        fun at() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
        press("down")
        repeat(6) { press("right") }
        check(at().top > 300f) { "Right past the end of a row should stay in it, got ${at()}" }
        fun name() = compose.onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = false).fetchSemanticsNodes().first().config.toString().substringAfter("{").replace(Regex("@[0-9a-f]+"), "")
        // Left card by card to the menu, remembering the last card on the way.
        var card = name()
        var place = at()
        // (The overlay is a pop-up in the middle: Left at the row's start leaves it shut; Menu opens it, Back comes back.)
        repeat(10) { press("left") }
        check(!menuOpen()) { "Left at the row's start doesn't open the menu" }
        card = name(); place = at()
        press("menu")
        check(menuOpen()) { "Menu should open the menu, got ${at()}" }
        press("back")
        check(!menuOpen()) { "Back closes the menu" }
        check(name() == card) { "Back from the menu should return to the card left, got ${at()} / was $place\n${name()}\n$card" }
        check(at() == place) { "and the row should stay put (no bounce): was $place, now ${at()}" }
    }) { c ->
        val pages = listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true))
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}, customPages = pages) }
    }

    /** On a cards-hidden row, Left at its start keeps focus (the overlay opens with Menu or Up past the top); Menu opens it there and Back comes back. */
    private fun cardsHiddenToMenu(name: String, display: dev.raven.core.rows.RowDisplay) = shoot(name, setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
        c.displaySettings.save("user-1", c.server.homeRows()[1], display)
    }, act = {
        fun at() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
        press("down")
        repeat(4) { press("left") }
        check(!menuOpen()) { "Left at a ${display.styleLabel} row's start doesn't open the menu" }
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "focus isn't lost at the row's start" }
        press("menu")
        check(menuOpen()) { "Menu on a ${display.styleLabel} row should open the menu, got ${at()}" }
        press("back")
        check(!menuOpen()) { "Back closes it" }
        // The row's layer is the whole screen (the overlay menu takes no room of its own).
        check(at().left > 100f || at().width > 1000f) { "Back from the menu should return to the row, got ${at()}" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    @Test fun cardsHiddenLeftToMenu() = cardsHiddenToMenu("tv-cards-hidden-left-to-menu", dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, cards = false))
    /** A row saved as Full Showcase before it was retired shows (and behaves) as Artwork with its cards hidden. */
    @Test fun savedFullShowcaseLeftToMenu() = cardsHiddenToMenu("tv-saved-full-showcase-left-to-menu", dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.FULL_SHOWCASE))

    /** Up/Down from the tilted film strip go to the rows above and below; only Left/Right move along it. */
    @Test fun filmStripUpDownLeaveRow() = shoot("tv-film-strip-up-down", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvArrangement = dev.raven.core.pages.PageArrangement.STACKED))
        val rows = c.server.homeRows()
        c.displaySettings.save("user-1", rows[1], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.FILM_STRIP))
    }, act = {
        fun at() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
        press("down")
        val strip = at()
        press("right")
        val next = at()
        check(next.left > strip.right - 20f && kotlin.math.abs(next.top - strip.top) < 60f) { "Right should move along the strip, got $next from $strip" }
        // The frames either side sit only a little higher or lower on the tilted strip: Up/Down must not pick them.
        press("up")
        // Stacked rows each come to the top in turn, so the row above lands where the strip was: it's
        // told apart by its card at the row's start (the strip was on its second frame).
        check(at().left < next.left - 200f && at().width > 0f) { "Up from the strip should go to the row above, got ${at()} from $next" }
        press("down")
        check(at().width > at().height) { "Down should come back to the strip, got ${at()}" }
        press("down")
        check(at().height > at().width) { "Down from the strip should reach the poster row below, got ${at()}" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Stacked rows: moving down the page never leaves a row's title or cards under the focused title's summary. */
    @Test fun stackedRowsClearOfSummary() = shoot("tv-stacked-rows-clear", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvArrangement = dev.raven.core.pages.PageArrangement.STACKED))
    }, act = {
        fun at() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
        val tops = mutableListOf<Float>()
        repeat(3) {
            press("down")
            settle(1000)
            val card = at()
            check(card.bottom <= 1080f) { "The row in use should be whole on screen, its card at $card" }
            tops += card.top
        }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Three seasons inside a cinema", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "Normal shows the description" }
        // Each row in turn takes the same place under the summary (none left part shown above it).
        check(tops.max() - tops.min() < 40f) { "Rows should take one place under the summary, cards at $tops" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Fast-forward through every style of a row keeps focus in the row each time, never the menu. */
    private fun everyStyleKeepsFocus(name: String, arrangement: dev.raven.core.pages.PageArrangement) = shoot(name, setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvArrangement = arrangement))
    }, act = {
        // Along the row first: the card left must still get focus back in each style.
        press("down", "right", "right", "right", "right", "right", "right")
        val looks = mutableListOf<String>()
        repeat(dev.raven.core.rows.RowStyle.choices.size + 1) { step ->
            press("ff")
            compose.waitUntil(timeoutMillis = 15_000) {
                settle(100)
                compose.onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            settle(1500)
            val node = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first()
            val at = node.boundsInRoot
            looks += "$step:$at"
            // The menu is hidden until called (overlay): focus must not have opened it.
            check(!menuOpen()) { "Step $step: focus went to the menu, at $at (so far $looks)" }
        }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    @Test fun everyStyleKeepsFocusStacked() = everyStyleKeepsFocus("tv-every-style-stacked", dev.raven.core.pages.PageArrangement.STACKED)
    @Test fun everyStyleKeepsFocusOneAtATime() = everyStyleKeepsFocus("tv-every-style-rows", dev.raven.core.pages.PageArrangement.ROWS)

    /** Stacked rows: the summary at the top follows the caption size (Compact/Minimal: no description). */
    @Test fun stackedSummaryFollowsCaptionSize() = shoot("tv-stacked-summary-compact", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvArrangement = dev.raven.core.pages.PageArrangement.STACKED, tvCaptionSize = dev.raven.core.pages.CaptionSize.COMPACT))
    }, act = {
        // Down to the show (it has a description; the Normal size shows it, see tv-stacked-rows-clear).
        press("down", "down", "down")
        settle(800)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("The Night Reel")).fetchSemanticsNodes().isNotEmpty()) { "the show should be in the summary" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Three seasons inside a cinema", substring = true)).fetchSemanticsNodes().isEmpty()) { "Compact should leave the description out" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Rows down the left or right: ▲▼ along each column and on to the next row; the menu only past the page's very top (as the overlay opens). */
    private fun sideRowsKeepFocus(name: String, place: dev.raven.core.pages.RowPlace) = shoot(name, setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvRowPlace = place))
    }, act = {
        val trail = mutableListOf<String>()
        fun step(key: String) {
            press(key)
            settle(600)
            val node = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().firstOrNull()
            val at = node?.boundsInRoot
            val label = node?.config?.firstOrNull { it.key == androidx.compose.ui.semantics.SemanticsProperties.ContentDescription }?.value?.toString()
            trail += "$key→$label@${at?.left?.toInt()},${at?.top?.toInt()}"
            check(at != null && (!menuOpen() || key == "up") && at.left >= 0f && at.top >= -5f && at.bottom <= 1085f) { "Focus lost or off screen: $trail" }
        }
        repeat(12) { step("down") }
        // Up past the page's top opens the overlay: that's the end of the way up.
        run { repeat(12) { step("up"); if (menuOpen()) return@run } }
        if (menuOpen()) {
            press("back")
            check(!menuOpen()) { "Back closes the menu again" }
        }
        println("TRAIL $name: $trail")
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    @Test fun leftRowsKeepFocus() = sideRowsKeepFocus("tv-left-rows-focus", dev.raven.core.pages.RowPlace.LEFT)
    @Test fun rightRowsKeepFocus() = sideRowsKeepFocus("tv-right-rows-focus", dev.raven.core.pages.RowPlace.RIGHT)

    /** Full art with "Up/Down along the row": ▼▲ step titles, changing rows only past a row's ends. */
    @Test fun fullArtUpDownAlong() = shoot("tv-full-art-up-down-along", setup = { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvUpDownAlong = true))
    }, act = {
        fun label(n: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(n, substring = true)).fetchSemanticsNodes().isNotEmpty()
        settle(500)
        check(label("1 / 2")) { "should start on the first row's first title" }
        press("down"); settle(500)
        check(label("2 / 2")) { "▼ should step to the row's second title" }
        press("down"); settle(500)
        check(label("LATEST IN MOVIES  ·  1 / 4")) { "▼ past the row's last title should go to the next row" }
        press("up"); settle(500)
        check(label("2 / 2")) { "▲ past the first title should go back to the row above, at its last title" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Holds a key: a press, two repeats, then its release (cards and pages read a held key from its repeats). */
    private fun holdKey(code: Int) {
        listOf(
            android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_DOWN, code, 0),
            android.view.KeyEvent(0, 500, android.view.KeyEvent.ACTION_DOWN, code, 1),
            android.view.KeyEvent(0, 550, android.view.KeyEvent.ACTION_DOWN, code, 2),
            android.view.KeyEvent(0, 600, android.view.KeyEvent.ACTION_UP, code, 0),
        ).forEach {
            val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot())
            roots[roots.fetchSemanticsNodes().size - 1].performKeyPress(androidx.compose.ui.input.key.KeyEvent(it))
            settle(100)
        }
        settle(1200)
    }

    private fun hasWords(words: String, exact: Boolean = false) =
        compose.onAllNodes(androidx.compose.ui.test.hasText(words, substring = !exact) or androidx.compose.ui.test.hasContentDescription(words, substring = !exact)).fetchSemanticsNodes().isNotEmpty()

    /** Rows one at a time say which row this is, and holding ▲ goes straight back to the first. */
    @Test fun rowMarkerAndHoldUp() = shoot("tv-row-marker", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
        press("down", "down")
        settle(800)
        check(hasWords("Row 3 of")) { "the marker should say the third row" }
        holdKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
        check(hasWords("Row 1 of")) { "holding ▲ should go to the first row" }
        check(!focusedHasText("Home") && !menuOpen() && compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "focus should be on the first row's cards" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Full art: the marker too, and holding ▲ to the first row. */
    @Test fun fullArtMarkerAndHoldUp() = shoot("tv-full-art-marker", act = {
        press("down", "down")
        settle(500)
        check(hasWords("Row 3 of")) { "the marker should say the third row" }
        holdKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
        check(hasWords("Row 1 of")) { "holding ▲ should go to the first row" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** The focus styles other than Grow keep the card its size. */
    private fun focusStyle(name: String, style: dev.raven.core.pages.FocusStyle) = shoot(name, setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvFocusStyle = style))
    }, act = { press("right"); settle(800) }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }
    @Test fun focusStyleOutline() = focusStyle("tv-focus-outline", dev.raven.core.pages.FocusStyle.OUTLINE)
    @Test fun focusStyleGlow() = focusStyle("tv-focus-glow", dev.raven.core.pages.FocusStyle.GLOW)
    @Test fun focusStyleLift() = focusStyle("tv-focus-lift", dev.raven.core.pages.FocusStyle.LIFT)

    /** The clock, top end, with full art's tabs moved aside for it. */
    @Test fun pageClock() = shoot("tv-page-clock", setup = { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvClock = true))
    }, act = {
        settle(500)
        val times = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("a time") { n ->
            n.config.firstOrNull { it.key.name == "Text" }?.value.toString().contains(Regex("\\d{1,2}:\\d{2}"))
        }).fetchSemanticsNodes()
        check(times.isNotEmpty()) { "the clock should show a time" }
    }) { c ->
        val pages = listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true))
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}, customPages = pages) }
    }

    /** Square, tightly spaced cards. */
    @Test fun squareTightCards() = shoot("tv-cards-square-tight", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvCardCorners = dev.raven.core.pages.CardCorners.SQUARE, tvCardSpacing = dev.raven.core.pages.CardSpacing.TIGHT))
    }, act = { press("down", "down", "right"); settle(800) }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** Channel/Page keys step through Home's sections from the rows, without opening the menu. */
    @Test fun channelKeysChangeSections() = shoot("tv-channel-keys-sections", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
        settle(500)
        val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot())
        fun key(code: Int) {
            listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP).forEach { a ->
                roots[roots.fetchSemanticsNodes().size - 1].performKeyPress(androidx.compose.ui.input.key.KeyEvent(android.view.KeyEvent(0, 0, a, code, 0)))
            }
            settle(800)
        }
        key(android.view.KeyEvent.KEYCODE_CHANNEL_UP)
        check(labelSays("Home, Kids")) { "Channel up should show the next section (Kids)" }
        check(somethingFocused()) { "focus should be on the page" }
        key(android.view.KeyEvent.KEYCODE_CHANNEL_UP)
        check(labelSays("Home, Kids")) { "past the last section nothing should happen" }
        key(android.view.KeyEvent.KEYCODE_PAGE_UP)
        // Home's own page comes back, focus on its rows.
        check(labelSays("Home") && !labelSays("Home, Kids")) { "Page up should go back to Home" }
        check(somethingFocused()) { "focus should be on the page" }
    }) { c ->
        val pages = listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true))
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}, customPages = pages) }
    }

    /** Continue Watching and Next Up as one row on Home. */
    @Test fun continueAndNextUpCombined() = shoot("tv-continue-and-next", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvArrangement = dev.raven.core.pages.PageArrangement.STACKED))
    }, act = {
        settle(800)
        check(hasWords(dev.raven.testing.sayEnglish(dev.raven.core.rows.ContinueAndNext.TITLE))) { "the combined row should show" }
        check(!hasWords("Next Up", exact = true)) { "Next Up shouldn't show on its own" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** The combined row's started titles say "In progress" on their cards; no other row's do. */
    @Test fun inProgressLabelsOnCards() = shoot("tv-in-progress-cards", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvArrangement = dev.raven.core.pages.PageArrangement.STACKED, inProgressLabels = true))
    }, act = {
        settle(800)
        val labels = compose.onAllNodes(androidx.compose.ui.test.hasText("In progress"), useUnmergedTree = true).fetchSemanticsNodes().size
        check(labels == 2) { "the row's two started titles should be labeled, and nothing else: $labels" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Full art: the combined row's long name and place read whole, whichever side the caption is on, with the label under it. */
    @Test fun fullArtCaptionNamesTheCombinedRowWhole() = shoot("tv-full-art-combined-caption", setup = { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(inProgressLabels = true, tvCaptionSize = dev.raven.core.pages.CaptionSize.MINIMAL))
    }, act = {
        settle(800)
        press("right")
        settle(800)
        val label = compose.onAllNodes(androidx.compose.ui.test.hasText("CONTINUE WATCHING AND NEXT UP", substring = true), useUnmergedTree = true)
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        label[0].fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(layouts)
        check(layouts.single().let { !it.hasVisualOverflow && it.lineCount == 1 }) { "the row's name should be on one line, whole" }
        check(hasWords("In progress")) { "the started episode should say so" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** A row set to load more grows as focus nears its end; wrap round goes from the last card back to the first. */
    @Test fun rowLoadsMoreAndWrapsRound() = shoot("tv-row-load-more", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
        val movies = c.server.homeRows().first { it.key == "home/latest/lib-movies" }
        c.displaySettings.save("user-1", movies, dev.raven.core.rows.RowDisplay(loadMore = true, wrapRound = true))
    }, act = {
        fun at() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
        fun label(n: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(n, substring = true)).fetchSemanticsNodes().isNotEmpty()
        press("down")
        val first = at()
        // Along the row: with load more it runs past the four it started with.
        repeat(6) { press("right") }
        settle(800)
        check(label("/ 2") || label("/ 3")) { "the row should have grown past its first four titles" }
        // To the very end (all 20 loaded) and once more: back round to the first card.
        repeat(13) { press("right"); settle(200) }
        check(label("20 / 20")) { "the row should end at 20 titles (4, then 16 more)" }
        press("right")
        settle(800)
        check(label("1 / 20")) { "past the last card should wrap to the first" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Titles only on the focused card, and logo cards on a wide row. */
    @Test fun titlesOnFocusAndLogoCards() = shoot("tv-titles-on-focus-logos", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvArrangement = dev.raven.core.pages.PageArrangement.STACKED))
        val rows = c.server.homeRows()
        c.displaySettings.save("user-1", rows[0], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, showTitles = true, titlesOnFocus = true))
        c.displaySettings.save("user-1", rows[1], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, logoCards = true))
    }, act = { press("right"); settle(800) }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** Progress as a small circle in the card's corner. */
    @Test fun progressCircle() = shoot("tv-progress-circle", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.withProgress(dev.raven.core.pages.ProgressStyle.CIRCLE))
    }, act = { settle(800) }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** The caption box: the words on a dark box, no shade along the screen's edge. */
    @Test fun captionBox() = shoot("tv-caption-box", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvCaptionBox = true))
    }, act = { settle(800) }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** Leaving a row and coming back lands on the card left in it, whatever was done in other rows meanwhile. */
    @Test fun rowsRememberTheirCard() = shoot("tv-rows-remember-card", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
        val rows = c.server.homeRows()
        c.displaySettings.save("user-1", rows[1], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.LIGHTNING))
    }, act = {
        fun at() = steadyFocus()
        press("right")
        val first = at()
        press("down", "right", "right")
        val bill = at()
        press("up")
        check(at() != bill) { "Up should leave the lightning row" }
        press("down")
        check(at() == bill) { "Back down should land on the same side of the same card: ${at()} vs $bill" }
        press("down", "up")
        check(at() == bill) { "Back up should land on it too: ${at()} vs $bill" }
        press("up")
        check(at() == first) { "Continue Watching should still be on its second card: ${at()} vs $first" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Home with sections opens (or is come back to, e.g. Back from a library) on the first row's card. */
    @Test fun homeWithSectionsOpensOnRows() = shoot("tv-home-sections-opens-on-rows", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
    }, act = {
        settle(500)
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "something should have focus" }
        check(!focusedHasText("Kids")) { "Home opened with focus in the menu" }
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot.top > 400f) { "focus should be on the row along the bottom" }
    }) { c ->
        val pages = listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true))
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}, customPages = pages) }
    }

    /** A row's own caption size wins over the page's: Compact on this row, so no description. */
    @Test fun rowCaptionSize() = shoot("tv-row-caption-compact", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
        val rows = c.server.homeRows()
        c.displaySettings.save("user-1", rows[0], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, showTitles = true, captionSize = dev.raven.core.pages.CaptionSize.COMPACT))
    }, act = {
        settle(800)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("projectionist discovers", substring = true)).fetchSemanticsNodes().isEmpty()) { "the row's compact caption shouldn't show a description" }
        press("down")
        settle(800)
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Customize → Layout, applied to Home only: a change is this page's own, every other page keeps its layout. */
    @Test fun customizeLayoutPerPage() {
        lateinit var container: AppContainer
        shoot("tv-customize-layout", setup = { c -> container = c; c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
            settle(800)
            question("Layout", page = true)
            check(focusedHasText("Same as every page") && shows("Home only")) { "Home has no layout of its own yet; focused: ${focusedNodes()}" }
            line("Fine-tune"); press("ok"); settle(900)
            check(focusedHasText("Caption corner") && !shows("Card corners")) { "Fine-tune opens on its first line, cards being Rows'; focused: ${focusedNodes()}" }
            press("back"); settle(700)
            line("Stacked rows", "up"); press("ok")
            fun stored() = runBlocking { container.displaySettings.prefs("user-1").first() }
            settleUntil("Home has stacked rows of its own") { stored().pageLooks["home"]?.arrangement == dev.raven.core.pages.PageArrangement.STACKED }
            check(stored().tvArrangement == dev.raven.core.pages.PageArrangement.ROWS) { "every page's layout should be unchanged" }
            check(compose.onAllNodes(androidx.compose.ui.test.hasText("Stacked rows", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "the choice should show" }
        }) { c ->
            WithMenu(c) {
                HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {})
                dev.raven.tv.ui.pages.CustomizePanel(c, PageKeys.HOME, dev.raven.tv.ui.pages.CustomizeRequest(null, null)) {}
            }
        }
    }

    /**
     * Named layouts: Home's own is saved under a name, shows it in Look, is in the list beside the built-in
     * ones to go back to, and can be renamed and deleted (asking first) without changing the page.
     */
    @Test fun customizeNamedLayouts() {
        lateinit var container: AppContainer
        fun look() = runBlocking { dev.raven.core.pages.PageLooks.resolved(container.displaySettings.prefs("user-1").first(), PageKeys.HOME) }
        fun saved() = runBlocking { dev.raven.core.pages.SavedLayouts.read(container.displaySettings.entriesStartingWith("user-1", dev.raven.core.pages.SavedLayouts.PREFIX).first()) }
        fun picture(name: String) = compose.onAllNodes(androidx.compose.ui.test.isRoot()).let { roots -> roots[roots.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/$name.png")
        // Exact words: the panel behind a dialog keeps its own focused "Save this layout as…".
        fun on(text: String) = compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()
        fun go(text: String, key: String = "down") {
            repeat(30) { if (!on(text)) { press(key); settle(150) } }
            check(on(text)) { "$key reaches $text; focused: ${focusedNodes()}" }
        }
        // OK opens the box for typing, as on the TV.
        fun type(text: String) {
            if (compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).fetchSemanticsNodes().isEmpty()) { press("ok"); settle(300) }
            typed(text)
        }
        shoot("tv-customize-named-layouts", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", rowsHome.copy(pageLooks = mapOf(
                PageKeys.HOME to dev.raven.core.pages.PageLook(arrangement = dev.raven.core.pages.PageArrangement.STACKED, cardSpacing = dev.raven.core.pages.CardSpacing.ROOMY),
            )))
        }, act = {
            settle(800)
            val mine = look()
            question("Layout", page = true)
            check(on("Your own")) { "a layout of its own has no name yet; focused: ${focusedNodes()}" }
            go("Save this layout as…"); press("ok"); settle(600)
            type("Stacked rows"); settle(300)
            check(shows("A built-in look has this name")) { "a built-in look's name is refused" }
            type("Movie wall"); settle(300)
            picture("tv-layout-save")
            go("Save"); press("ok")
            settleUntil("it is saved whole: ${saved()}") { saved().singleOrNull()?.let { it.name == "Movie wall" && it.look == mine } == true }
            settleUntil("the panel says so") { shows("Saved as “Movie wall”") }
            check(somethingFocused()) { "focus stays on the panel" }
            // Another layout from the list, then back to the saved one.
            go("Movie wall", "up")
            check(shows("Your layouts") && !shows("Your own")) { "it is listed by its name" }
            picture("tv-layout-picker")
            go("Steady", "up"); press("ok")
            settleUntil("Home takes Steady") { look().shape == dev.raven.core.pages.LayoutPreset.STEADY.look }
            settle(400)
            check(on("Steady")) { "chosen, focus stays on it; focused: ${focusedNodes()}" }
            go("Movie wall"); press("ok")
            settleUntil("and the saved layout back") { look() == mine }
            settle(400)
            // Renamed, then deleted: the page keeps its layout.
            go("Rename or delete…")
            press("ok"); settle(600); press("ok"); settle(600)
            type("Calm"); settle(300); go("Save"); press("ok")
            settleUntil("renamed: ${saved()}") { saved().singleOrNull()?.name == "Calm" }
            settle(600)
            check(on("Rename or delete…")) { "focus is back in the list, where it was; focused: ${focusedNodes()}" }
            press("ok"); settle(600); press("ok"); settle(600)
            go("Save"); press("right"); check(focusedHasText("Delete…")) { "Delete is beside Save; focused: ${focusedNodes()}" }
            press("ok"); settle(600)
            check(focusedHasText("Cancel")) { "it asks first; focused: ${focusedNodes()}" }
            press("right"); press("ok")
            settleUntil("deleted") { saved().isEmpty() }
            settle(600)
            check(look() == mine) { "the page stays as it was" }
            // The line went with the last saved layout: focus is on the layout in use.
            check(on("Your own")) { "focused: ${focusedNodes()}" }
            check(!shows("Your layouts") && shows("One title fills the screen")) { "only the built-in looks are left" }
        }) { c ->
            WithMenu(c) {
                HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {})
                dev.raven.tv.ui.pages.CustomizePanel(c, PageKeys.HOME, dev.raven.tv.ui.pages.CustomizeRequest(null, null)) {}
            }
        }
    }

    /**
     * A page with its own layout: Layout applies to it alone, and "Use this layout on every page…" asks first,
     * naming the pages that change too and those keeping their own: Cancel (focused) changes nothing; saying yes
     * makes it every page's, Home follows it, Movies keeps its own.
     */
    @Test fun customizeLayoutAsksBeforeEveryPage() {
        lateinit var container: AppContainer
        fun stored() = runBlocking { container.displaySettings.prefs("user-1").first() }
        shoot("tv-customize-layout-confirm", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", rowsHome.copy(pageLooks = mapOf(
                PageKeys.HOME to dev.raven.core.pages.PageLook(arrangement = dev.raven.core.pages.PageArrangement.STACKED),
                PageKeys.library("lib-movies") to dev.raven.core.pages.PageLook(arrangement = dev.raven.core.pages.PageArrangement.FULL_ART),
            )))
        }, act = {
            settle(800)
            question("Layout", page = true)
            check(shows("Home only")) { "Home has its own layout, so a change is for Home" }
            line("Use this layout on every page")
            press("ok")
            settle(600)
            check(shows("Use this layout on every page?") && shows("These pages change too: Shows") && shows("These pages keep their own layout: Movies")) { "it asks first, naming the pages that change and those that keep theirs" }
            check(focusedHasText("Cancel")) { "Cancel takes focus; focused: ${focusedNodes()}" }
            compose.onAllNodes(androidx.compose.ui.test.isRoot()).let { roots -> roots[roots.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/tv-customize-layout-confirm-dialog.png")
            press("ok")
            settle(600)
            check(stored().pageLooks.size == 2) { "Cancel changes nothing: ${stored().pageLooks}" }
            line("Use this layout on every page")
            press("ok")
            settle(600)
            press("right")
            check(focusedHasText("Use on every page")) { "the action is beside Cancel; focused: ${focusedNodes()}" }
            press("ok")
            var s = stored()
            repeat(30) { if (s.pageLooks.size != 1) { settle(200); s = stored() } }
            check(s.tvArrangement == dev.raven.core.pages.PageArrangement.STACKED && PageKeys.HOME !in s.pageLooks && PageKeys.library("lib-movies") in s.pageLooks) { "Home's layout is the Default Layout, Home uses it, Movies keeps its own: ${s.pageLooks}, ${s.tvArrangement}" }
        }) { c ->
            WithMenu(c) {
                HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {})
                dev.raven.tv.ui.pages.CustomizePanel(c, PageKeys.HOME, dev.raven.tv.ui.pages.CustomizeRequest(null, null)) {}
            }
        }
    }

    /**
     * Customize on a library's list: Composition's pattern is this list's own, under the view in Layout; what Customize
     * doesn't ask is in Settings → Display, a press away at the end of the five questions.
     */
    @Test fun customizeLinksToEveryPage() {
        var picked: dev.raven.core.pages.Composition? = null
        var opened: dev.raven.core.settings.SettingsPlace? = null
        var closed = false
        shoot("tv-customize-everywhere", setup = { c -> c.displaySettings.savePrefs("user-1", rowsLibrary) }, act = {
        settle(800)
        question("Layout", page = true)
        check(shows("Pattern") && shows(dev.raven.testing.sayEnglish(dev.raven.core.pages.Composition.SPIRAL.label))) { "Composition's pattern sits under the view, for this list" }
        compose.onNode(androidx.compose.ui.test.hasText(dev.raven.testing.sayEnglish(dev.raven.core.pages.Composition.SPIRAL.label)).and(androidx.compose.ui.test.hasClickAction())).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.runOnIdle { check(picked == dev.raven.core.pages.Composition.SPIRAL) { "choosing a pattern saves it for this list" } }
        press("back"); settle(600)
        line("Film, show and episode pages")
        press("ok"); settle(600)
        check(opened == dev.raven.core.settings.SettingsPlace.CUSTOMIZE_TITLES && closed) { "title pages are customized on one of them: $opened" }
        line("More display settings")
        press("ok"); settle(600)
        check(opened == dev.raven.core.settings.SettingsPlace.DISPLAY && closed) { "it closes the panel and opens Settings → Display: $opened" }
    }) { c ->
        val view = dev.raven.tv.ui.pages.TabViewChoice("All", rows = null, view = dev.raven.core.pages.BrowseView.COMPOSITION, columns = null, onRows = {}, onView = {}, onColumns = {}, onComposition = { picked = it })
        WithMenu(c) {
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.pages.LocalOpenSettings provides { opened = it }) {
                dev.raven.tv.ui.pages.CustomizePanel(c, PageKeys.library("lib-movies"), dev.raven.tv.ui.pages.CustomizeRequest(null, null), view = view) { closed = true }
            }
        }
    }
    }

    /**
     * Customize → Layout on a library's list is the list's view, where List layout is the list's own (every page's
     * until changed).
     */
    @Test fun customizeLibraryList() {
        var saved: Boolean? = null
        var details by androidx.compose.runtime.mutableStateOf<Boolean?>(null)
        shoot("tv-customize-library-list", setup = { c -> c.displaySettings.savePrefs("user-1", rowsLibrary) }, act = {
            settle(800)
            question("Layout", page = true)
            repeat(16) { if (!focusedHasText("List layout")) { press("down"); settle(200) } }
            check(focusedHasText("List layout")) { "the section's choices include List layout; focused: ${focusedNodes()}" }
            check(focusedHasText("Posters first") && focusedHasText("as on every page")) { "it says posters first, as the Default Layout has it" }
            press("ok")
            settle(400)
            check(saved == true) { "the section's own layout is saved: $saved" }
            check(focusedHasText("Details and artwork") && !focusedHasText("as on every page")) { "it says details and artwork, the section's own" }
        }) { c ->
            val view = dev.raven.tv.ui.pages.TabViewChoice("All", rows = null, view = dev.raven.core.pages.BrowseView.GRID, columns = null, onRows = {}, onView = {}, onColumns = {},
                gridDetails = details, onGridDetails = { saved = it; details = it })
            WithMenu(c) {
                dev.raven.tv.ui.pages.CustomizePanel(c, PageKeys.library("lib-movies"), dev.raven.tv.ui.pages.CustomizeRequest(null, null), view = view) {}
            }
        }
    }

    /** Customize → Atmosphere: an animated scene chosen is saved for every page; the rest come under More scenes, focus going to the first of them. */
    @Test fun customizeThemeSticks() {
        lateinit var container: AppContainer
        shoot("tv-customize-theme", setup = { c -> container = c; c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
            settle(800)
            question("Atmosphere")
            check(focusedHasText("Background") && focusedHasText("Automatic")) { "it opens on the background; focused: ${focusedNodes()}" }
            press("ok"); settle(600)
            check(listOf("From the title", "Gradients", "Flat colors").all { shows(it) }) { "the backgrounds are in groups" }
            wholeScreen("tv-customize-backgrounds")
            press("back"); settle(400)
            line("Animated scene"); press("ok"); settle(600)
            check(focusedHasText("None") && !shows("Haunted")) { "focused: ${focusedNodes()}" }
            line("More scenes"); press("ok"); settle(600)
            check(focusedHasText("Wild safari")) { "the first of the rest; focused: ${focusedNodes()}" }
            line("Haunted")
            press("ok")
            var stored = runBlocking { container.displaySettings.prefs("user-1").first() }
            repeat(50) {
                if (stored.pageThemes[PageKeys.EVERY] != null) return@repeat
                settle(200); Thread.sleep(50)
                stored = runBlocking { container.displaySettings.prefs("user-1").first() }
            }
            check(stored.pageThemes == mapOf(PageKeys.EVERY to dev.raven.core.effects.PageTheme.HAUNTED)) { "the picked scene should be saved: ${stored.pageThemes}" }
        }) { c ->
            WithMenu(c) {
                HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {})
                dev.raven.tv.ui.pages.CustomizePanel(c, PageKeys.HOME, dev.raven.tv.ui.pages.CustomizeRequest(null, null)) {}
            }
        }
    }

    /** Customize → Rows → Sections opens Home's sections (it crashed: a lazy list inside a scrolling dialog). */
    @Test fun customizePageSections() = shoot("tv-customize-sections", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
        settle(800)
        question("Rows", page = true)
        line("Sections")
        press("ok")
        settle(800)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Always")).fetchSemanticsNodes().isNotEmpty()) { "Home's sections should open" }
    }) { c ->
        WithMenu(c) {
            HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {})
            dev.raven.tv.ui.pages.CustomizePanel(c, PageKeys.HOME, dev.raven.tv.ui.pages.CustomizeRequest(null, null)) {}
        }
    }

    /**
     * Customize from the menu, all five questions on Home: each tried on the page beside before it's chosen, each
     * chosen for every page, and Back a step at a time. In Glass (full art), as the app comes.
     */
    @Test fun customizeFiveQuestions() {
        lateinit var container: AppContainer
        fun prefs() = runBlocking { container.displaySettings.prefs("user-1").first() }
        shoot("tv-customize-five", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(DisplayPrefs(), dev.raven.core.pages.AppStyle.GLASS))
        }, act = {
            settle(800)
            openCustomize()
            check(focusedHasText("Style") && focusedHasText("Glass") && listOf("Every page", "Home only", "Same as every page", "Colors", "Layout", "Rows", "Information", "Atmosphere").all { shows(it) } && !shows("changes from Glass") && !shows("(Custom)")) { "the style, then its parts, each saying what it is; focused: ${focusedNodes()}" }
            wholeScreen("tv-customize-main")

            // Style: moving tries it, whole; leaving puts it back; OK keeps it, focus staying.
            val start = prefs()
            question("Style")
            check(focusedHasText("Glass") && shows("More styles")) { "it opens on the style in use; focused: ${focusedNodes()}" }
            wholeScreen("tv-customize-style")
            press("down"); settle(800)
            check(focusedHasText("Marquee") && prefs() == start) { "trying saves nothing; focused: ${focusedNodes()}" }
            wholeScreen("tv-customize-style-try")
            // OK asks, saying what it would replace; Cancel leaves everything as it was.
            press("ok"); settle(800)
            check(shows("Use the Marquee style?") && shows("Glass → Marquee") && focusedHasText("Cancel")) { "it asks first; focused: ${focusedNodes()}" }
            wholeScreen("tv-customize-style-ask")
            press("ok"); settle(800)
            check(focusedHasText("Marquee") && prefs() == start) { "Cancel saves nothing; focused: ${focusedNodes()}" }
            line("More styles"); press("ok"); settle(600)
            check(focusedHasText("Archive") || focusedHasText("Poster board") || focusedHasText("Soft")) { "the first added has focus; focused: ${focusedNodes()}" }
            press("back"); settle(600)
            check(focusedHasText("Style") && focusedHasText("Glass") && prefs() == start) { "Back to the five, on Style; focused: ${focusedNodes()}" }

            // Layout: for every page.
            question("Layout")
            check(focusedHasText("Glass's own")) { "it opens on the layout in use; focused: ${focusedNodes()}" }
            line("Stacked rows"); settle(600)
            wholeScreen("tv-customize-layout-try")
            press("ok")
            settleUntil("every page has rows") { prefs().tvArrangement == dev.raven.core.pages.PageArrangement.STACKED && prefs().pageLooks.isEmpty() }
            settle(600)
            check(focusedHasText("Stacked rows")) { "focus stays; focused: ${focusedNodes()}" }
            line("Fine-tune"); press("ok"); settle(900)
            wholeScreen("tv-customize-layout-fine")
            press("back"); settle(600)
            check(focusedHasText("Fine-tune")) { "Back from Fine-tune is on Fine-tune; focused: ${focusedNodes()}" }
            press("back"); settle(600)
            check(focusedHasText("Layout") && focusedHasText("Stacked rows") && compose.onAllNodes(androidx.compose.ui.test.hasText("from Glass", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "and Back again on Layout; focused: ${focusedNodes()}" }

            // Rows: every row, with no question asked where no row has a look of its own.
            question("Rows")
            line("Artwork with logos"); settle(600)
            check(prefs().rowLook == null) { "trying saves nothing" }
            press("ok")
            settleUntil("every row has it") { prefs().rowLook?.logoCards == true }
            settle(800)
            wholeScreen("tv-customize-rows")
            check(!shows("Edit rows")) { "a page's own rows are arranged under that page" }
            press("back"); settle(600)

            question("Information")
            line("Minimal", "up"); settle(600)
            press("ok")
            settleUntil("no ratings anywhere") { !prefs().communityRating && !prefs().overview }
            settle(600)
            wholeScreen("tv-customize-information")
            line("Fine-tune"); press("ok"); settle(900)
            wholeScreen("tv-customize-information-fine")
            press("back"); settle(400); press("back"); settle(600)

            question("Atmosphere")
            line("Animated scene"); press("ok"); settle(400); press("down"); settle(1500)
            wholeScreen("tv-customize-atmosphere-trying")
            press("back"); settle(400); settle(600)
            wholeScreen("tv-customize-atmosphere")
            press("back"); settle(600)
            check(prefs().pageThemes.isEmpty()) { "tried only" }

            // Everything changed since the style, each with Undo; then closed, step by step.
            check(shows("Glass (Custom)")) { "the style says it's been changed" }
            line("from Glass", "up")
            wholeScreen("tv-customize-main-changed")
            press("ok"); settle(800)
            check(shows("Changed since you picked Glass")) { "every change is listed" }
            wholeScreen("tv-customize-changes")
            // All undone from there: its line has nothing left to say, and focus is on the question last answered.
            line("Back to Glass", "up"); press("ok"); settle(600)
            press("right"); press("ok")
            settleUntil("everything is as Glass has it") { prefs().rowLook == null && prefs().tvArrangement == dev.raven.core.pages.PageArrangement.FULL_ART }
            settle(1500)
            check(!shows("from Glass") && focusedHasText("Atmosphere")) { "focused: ${focusedNodes()}" }
            press("back"); settle(1500)
            wholeScreen("tv-customize-closed")
            check(!shows("Atmosphere")) { "Back closes it" }
            check(somethingFocused() && !menuOpen()) { "the page has focus; focused: ${focusedNodes()}" }
        }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }
    }

    /**
     * A page's own section: Layout starts as "Same as every page"; one of its own is kept when every page's changes,
     * which says so, and "Same as every page" takes it away again. Atmosphere likewise.
     */
    @Test fun customizePageOnly() {
        lateinit var container: AppContainer
        fun prefs() = runBlocking { container.displaySettings.prefs("user-1").first() }
        fun home() = dev.raven.core.pages.PageLooks.resolved(prefs(), PageKeys.HOME)
        shoot("tv-customize-page-only", setup = { c -> container = c; c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
            settle(800)
            openCustomize()
            question("Layout", page = true)
            check(focusedHasText("Same as every page")) { "nothing of its own yet; focused: ${focusedNodes()}" }
            wholeScreen("tv-customize-page-layout")
            line("One title fills the screen"); press("ok")
            settleUntil("Home has its own") { home().shape == dev.raven.core.pages.LayoutPreset.ONE_TITLE.look && prefs().tvArrangement == rowsHome.tvArrangement }
            settle(600); press("back"); settle(700)
            check(focusedHasText("Layout") && focusedHasText("One title fills the screen")) { "Back is on this page's Layout; focused: ${focusedNodes()}" }
            wholeScreen("tv-customize-page-own")

            line("Information", "up"); line("Layout", "up"); press("ok"); settle(900)
            check(shows("Home has its own layout, so it won't change.")) { "it says why nothing moves" }
            line("Steady"); settle(400); wholeScreen("tv-customize-every-stays"); press("ok")
            settleUntil("every page has Steady, Home keeps its own") {
                dev.raven.core.pages.PageLooks.defaults(prefs(), PageKeys.HOME).shape == dev.raven.core.pages.LayoutPreset.STEADY.look && home().shape == dev.raven.core.pages.LayoutPreset.ONE_TITLE.look
            }
            settle(600); press("back"); settle(700)

            question("Layout", page = true)
            check(focusedHasText("One title fills the screen")) { "focused: ${focusedNodes()}" }
            line("Same as every page", "up"); press("ok")
            settleUntil("Home follows again") { prefs().pageLooks.isEmpty() }
            settle(600)
            check(focusedHasText("Same as every page")) { "focus stays; focused: ${focusedNodes()}" }
            press("back"); settle(700)

            question("Rows", page = true)
            check(focusedHasText("Same as every page")) { "focused: ${focusedNodes()}" }
            wholeScreen("tv-customize-page-rows")
            line("Edit rows")
            press("back"); settle(700)

            // Information: Home alone says less; every page stays as it was, and Fine-tune adds one fact back.
            question("Information", page = true)
            check(focusedHasText("Same as every page")) { "focused: ${focusedNodes()}" }
            line("Minimal"); press("ok")
            fun home2() = dev.raven.core.pages.PageInformation.forPage(prefs(), PageKeys.HOME)
            settleUntil("no description on Home alone") { !home2().overview && prefs().overview }
            settle(1200); wholeScreen("tv-customize-page-information")
            line("Fine-tune"); press("ok"); settle(900)
            check(!shows("Taglines")) { "what only title pages show isn't here" }
            line("Genres"); press("ok")
            settleUntil("genres back on Home alone") { home2().genres && !home2().overview }
            press("back"); settle(600); press("back"); settle(700)
            check(focusedHasText("Information") && focusedHasText("Your own")) { "focused: ${focusedNodes()}" }
            line("Atmosphere", "up"); line("Information", "up"); press("ok"); settle(900)
            check(shows("Home has its own information, so it won't change.")) { "it says why nothing moves" }
            press("back"); settle(700)
            question("Information", page = true)
            line("Same as every page", "up"); press("ok")
            settleUntil("Home follows again") { prefs().pageInformation.isEmpty() }
            settle(600); press("back"); settle(700)

            question("Atmosphere", page = true)
            check(focusedHasText("Background") && focusedHasText("Same as every page") && !shows("Holiday effects")) { "focused: ${focusedNodes()}" }
            line("Character art"); press("ok"); settle(400); line("On"); press("ok")
            settleUntil("title themes on Home alone") { prefs().titleThemes == mapOf(PageKeys.HOME to true) }
            settle(600); wholeScreen("tv-customize-page-atmosphere")
            press("ok"); settle(400); line("Same as every page", "up"); press("ok")
            settleUntil("Home follows again") { prefs().titleThemes.isEmpty() }
            settle(600); press("back"); settle(700)
            check(focusedHasText("Atmosphere") && focusedHasText("Same as every page")) { "focused: ${focusedNodes()}" }
        }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }
    }

    /** Customize on a row: the row's look, where it sits, its name and hiding it, with the page beside. */
    @Test fun customizeRow() = shoot("tv-customize-row", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
        settle(800)
        check(focusedHasText("Same as every page") && shows("Move up") && shows("Hide this row")) { "Rows should open on the row, on its look; focused: ${focusedNodes()}" }
    }) { c ->
        val vm = androidx.lifecycle.viewmodel.compose.viewModel(key = "test-home") {
            dev.raven.android.viewmodel.RowsViewModel(PageKeys.HOME, c.server::homeRows, c.displaySettings, c.server)
        }
        val state by vm.state.collectAsState()
        val row = (state as? dev.raven.android.viewmodel.RowsState.Loaded)?.rows?.getOrNull(1)
        WithMenu(c) {
            HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {})
            if (row != null) dev.raven.tv.ui.pages.CustomizePanel(c, PageKeys.HOME, dev.raven.tv.ui.pages.CustomizeRequest(row, vm, dev.raven.tv.ui.pages.CustomizeQuestion.ROWS)) {}
        }
    }

    /** The menu's "Customize this page" stop (before Settings) opens the Customize panel on the page. */
    @Test fun customizeMenuStop() = shoot("tv-customize-stop", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
        // The overlay shows nothing until called.
        press("menu")
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Customize this page") or androidx.compose.ui.test.hasText("Customize this page"), useUnmergedTree = true)
            .assertExists()
        compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and (androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("Customize this page")) or androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("Customize this page"))), useUnmergedTree = true)
            .onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(1000)
        check(focusedHasText("Style") && shows("Atmosphere")) { "the five questions, on the first; focused: ${focusedNodes()}" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** Holds OK on the page: Customize on the row in focus. */
    private fun holdOk() {
        val ok = android.view.KeyEvent.KEYCODE_DPAD_CENTER
        listOf(
            android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_DOWN, ok, 0),
            android.view.KeyEvent(0, 500, android.view.KeyEvent.ACTION_DOWN, ok, 1),
            android.view.KeyEvent(0, 550, android.view.KeyEvent.ACTION_DOWN, ok, 2),
            android.view.KeyEvent(0, 600, android.view.KeyEvent.ACTION_UP, ok, 0),
        ).forEach {
            val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot())
            roots[roots.fetchSemanticsNodes().size - 1].performKeyPress(androidx.compose.ui.input.key.KeyEvent(it))
            settle(100)
        }
        settle(1000)
    }

    /** The page and the panel over it, as the TV shows them. */
    private fun wholeScreen(name: String) = com.github.takahirom.roborazzi.captureScreenRoboImage("build/outputs/roborazzi/$name.png")

    /**
     * Rows where one title fills the screen: it says there are no cards, keeps the row's place on the page, and leads to
     * Layout, for this page. A look chosen afterwards leaves the layout alone, for the page and for every row; the cards'
     * corners are Rows' too, and "Same as every page" takes them all away.
     */
    @Test fun customizeCardsOnFullArt() {
        lateinit var container: AppContainer
        fun prefs() = runBlocking { container.displaySettings.prefs("user-1").first() }
        fun looks() = runBlocking { container.displaySettings.rowLooks("user-1").first() }
        fun home() = dev.raven.core.pages.PageLooks.resolved(prefs(), PageKeys.HOME)
        shoot("tv-customize-full-art-cards", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(dev.raven.core.pages.DisplayPrefs(), dev.raven.core.pages.AppStyle.GLASS))
        }, act = {
            settle(800)
            holdOk()
            check(focusedHasText("Choose a layout with cards") && shows("Move up") && !shows("Posters")) { "no looks to choose, the row's place is; focused: ${focusedNodes()}" }
            wholeScreen("tv-customize-full-art-open")
            press("ok"); settle(900)
            check(shows("Home only") && focusedHasText("Same as every page")) { "this page's Layout; focused: ${focusedNodes()}" }
            line("Stacked rows"); press("ok")
            settleUntil("Home alone has rows") { home().arrangement == dev.raven.core.pages.PageArrangement.STACKED && prefs().tvArrangement == dev.raven.core.pages.PageArrangement.FULL_ART }
            settle(900); press("back"); settle(700)

            question("Rows", page = true)
            line("Artwork with logos"); press("ok")
            settleUntil("Home's rows have it") { looks().isNotEmpty() && looks().all { it.display.logoCards } }
            line("Fine-tune"); press("ok"); settle(900)
            line("Card corners"); press("ok"); settle(500); press("down"); settle(300); press("ok")
            settleUntil("square on Home alone") { home().cardCorners == dev.raven.core.pages.CardCorners.SQUARE && prefs().tvCardCorners == dev.raven.core.pages.CardCorners.ROUNDED }
            settle(900); wholeScreen("tv-customize-rows-fine-cards")
            press("back"); settle(700)
            line("Same as every page", "up"); press("ok")
            settleUntil("all of it gone, the layout kept") { looks().isEmpty() && home().cardCorners == dev.raven.core.pages.CardCorners.ROUNDED && home().arrangement == dev.raven.core.pages.PageArrangement.STACKED }
            settle(700); press("back"); settle(700)

            // Every page's layout still has no cards, though Home's does: a look can be chosen, and changes no layout.
            line("Colors", "up"); question("Rows")
            line("Large posters"); press("ok")
            settleUntil("every row has it") { prefs().rowLook?.size == dev.raven.core.rows.RowSize.LARGE }
            check(prefs().tvArrangement == dev.raven.core.pages.PageArrangement.FULL_ART) { "every page's layout stays" }
            press("back"); settle(700)
            question("Layout", page = true); line("Same as every page", "up"); press("ok")
            settleUntil("Home follows again") { prefs().pageLooks.isEmpty() }
            settle(700); press("back"); settle(700)
            line("Colors", "up"); question("Rows")
            check(focusedHasText("Choose a layout with cards")) { "no page has cards now; focused: ${focusedNodes()}" }
            wholeScreen("tv-customize-every-no-cards")
            press("back"); settle(700); press("back"); settle(1200)
            check(somethingFocused() && !shows("Every page")) { "closed, the page has focus" }
        }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }
    }

    /** Thirty rows with their own look are one line in Customize; its panel has them folded by page and undoes one alone, a page's, or everything (Back to the style), asking before the last two. */
    @Test fun styleChangesRows() {
        lateinit var container: AppContainer
        fun looks() = runBlocking { container.displaySettings.rowLooks("user-1").first() }
        val film = dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.FILM_STRIP)
        fun prefs() = runBlocking { container.displaySettings.prefs("user-1").first() }
        fun row(key: String, name: String) = dev.raven.core.rows.MediaRow(key, dev.raven.core.words.Words.plain(name), emptyList(), dev.raven.core.rows.RowDisplay())
        shoot("tv-style-changes-rows", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(dev.raven.core.pages.DisplayPrefs(), dev.raven.core.pages.AppStyle.GLASS).copy(rowLook = dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE), pageLooks = mapOf(PageKeys.HOME to dev.raven.core.pages.PageLook(arrangement = dev.raven.core.pages.PageArrangement.STACKED))))
            c.displaySettings.save("user-1", row("home/next_up", "Next up"), film)
            c.displaySettings.save("user-1", row("library/lib-movies/recently_added", "Recently added"), film)
            c.displaySettings.save("user-1", row("library/lib-movies/unwatched", "Unwatched"), film)
            repeat(27) { c.displaySettings.save("user-1", row("home/latest/$it", "Latest ${it + 1}"), film) }
        }, act = {
            settle(800)
            openCustomize()
            line("32 changes from Glass")
            wholeScreen("tv-style-changes-line")
            press("ok"); settle(800)
            check(shows("Every page") && shows("Home") && shows("Its own layout · 28 rows") && shows("Movies") && shows("2 rows") && !shows("Film strip")) { "a line for each page, folded" }
            wholeScreen("tv-style-changes-folded")
            repeat(3) { if (!focusedHasText("Movies")) { press("down"); settle(150) } }
            press("ok"); settle(400)
            check(focusedHasText("Movies") && shows("Undo all 2…") && shows("Recently added")) { "Movies unfolds, focus staying on it; focused: ${focusedNodes()}" }
            wholeScreen("tv-style-changes-rows-list")
            press("down", "down"); press("ok")
            settleUntil("that row alone is put back") { looks().size == 29 }
            settle(600)
            check(focusedHasText("Film strip")) { "focus is on the other row; focused: ${focusedNodes()}" }
            press("ok")
            settleUntil("and that one") { looks().size == 28 }
            settle(600)
            check(!shows("Recently added") && focusedHasText("Home")) { "Movies has none left: focus goes to the group before; focused: ${focusedNodes()}" }
            press("ok"); settle(400); press("down"); press("ok"); settle(600)
            check(shows("Undo all changes for “Home”?") && focusedHasText("Cancel")) { "it asks first; focused: ${focusedNodes()}" }
            press("right"); press("ok")
            settleUntil("Home is put back, the setting kept") { looks().isEmpty() && prefs().pageLooks.isEmpty() && prefs().rowLook != null }
            settle(1000)
            check(focusedHasText("Every page")) { "focus is on what's left; focused: ${focusedNodes()}" }
            press("up"); settle(200)
            check(focusedHasText("Back to Glass…")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(600)
            check(shows("Go back to Glass?") && focusedHasText("Cancel")) { "it asks first; focused: ${focusedNodes()}" }
            wholeScreen("tv-style-back-question")
            press("right"); press("ok")
            settleUntil("everything is back") { prefs().rowLook == null }
            settle(1200)
            check(!shows("changes from Glass") && focusedHasText("Style")) { "the panel closes and Style has focus; focused: ${focusedNodes()}" }
        }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }
    }

    /** Customize a row's style and close the panel: focus comes back to the row, never the menu. */
    @Test fun customizeStyleKeepsFocus() = shoot("tv-customize-style-focus", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
    }, act = {
        press("down", "right", "right")
        // Hold OK: the panel on this row.
        val ok = android.view.KeyEvent.KEYCODE_DPAD_CENTER
        listOf(
            android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_DOWN, ok, 0),
            android.view.KeyEvent(0, 500, android.view.KeyEvent.ACTION_DOWN, ok, 1),
            android.view.KeyEvent(0, 550, android.view.KeyEvent.ACTION_DOWN, ok, 2),
            android.view.KeyEvent(0, 600, android.view.KeyEvent.ACTION_UP, ok, 0),
        ).forEach {
            val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot())
            roots[roots.fetchSemanticsNodes().size - 1].performKeyPress(androidx.compose.ui.input.key.KeyEvent(it))
            settle(100)
        }
        settle(1000)
        check(focusedHasText("Same as every page")) { "the panel should open on the row's look; focused: ${focusedNodes()}" }
        // Another look (a different card for every title), then close.
        press("down"); settle(600)
        press("ok"); settle(600)
        check(focusedHasText("Posters")) { "focus stays on the look chosen; focused: ${focusedNodes()}" }
        press("back"); settle(600)
        press("back")
        compose.waitUntil(timeoutMillis = 15_000) {
            settle(100)
            compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        settle(2000)
        // The menu is hidden until called, so the row's first card can sit near the edge: check the menu isn't open.
        check(!menuOpen()) { "Closing the panel should leave focus in the row, not the menu; focused: ${focusedNodes()}" }
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "focus stays on the page" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** To a details page and Back: Home comes back with focus on the card left, not its start. */
    @Test fun backFromDetailsKeepsPlace() {
        var onDetails by androidx.compose.runtime.mutableStateOf(false)
        shoot("tv-back-from-details", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
            fun at() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
            press("down", "down", "right")
            val left = at()
            compose.runOnIdle { onDetails = true }
            settle(500)
            compose.runOnIdle { onDetails = false }
            runCatching { compose.waitUntil(timeoutMillis = 10_000) {
                settle(100)
                compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().firstOrNull()?.boundsInRoot == left
            } }
            check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().firstOrNull()?.boundsInRoot == left) {
                "should come back to $left, focused: " + compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().map { it.boundsInRoot }
            }
            check(!focusedHasText("Home") && !focusedHasText("Kids")) { "came back onto the tabs" }
        }) { c ->
            val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            val pages = listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true))
            if (onDetails) androidx.tv.material3.Text("Details") else holder.SaveableStateProvider("home") {
                WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}, customPages = pages) }
            }
        }
    }

    /**
     * The focused card going away as the rows reload (an episode finished drops out of Continue
     * Watching; then the row empties and goes): focus moves to what's in its place, never nowhere.
     */
    @Test fun focusKeptWhenCardGoes() {
        fun ep(n: Int) = MediaItem("e$n", "Ep $n", ItemKind.EPISODE, seriesId = "s", seriesName = "Show", seasonNumber = 1, indexNumber = n)
        fun row(key: String, title: String, vararg n: Int) = dev.raven.core.rows.MediaRow(key, dev.raven.core.words.Words.plain(title), n.map(::ep), dev.raven.core.rows.RowDisplay())
        var rows by androidx.compose.runtime.mutableStateOf(listOf(
            row("library/x/continue_watching", "Continue Watching", 1, 3),
            row("library/x/next_up", "Next Up", 5),
        ))
        fun focusedOn(n: Int) = compose.onAllNodes(androidx.compose.ui.test.isFocused() and
            androidx.compose.ui.test.hasContentDescription("Show, season 1, episode $n")).fetchSemanticsNodes().isNotEmpty()
        // Named apart from the class's settle(ms): an Int argument would pick this one.
        fun waitForFocusOn(on: Int) {
            runCatching { compose.waitUntil(timeoutMillis = 10_000) { settle(100L); focusedOn(on) } }
        }
        shoot("tv-focus-kept-when-card-goes", act = {
            compose.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionDown) }
            settle(500L)
            check(focusedOn(1)) { "should start on episode 1; focused: ${focusedNodes()}" }
            // Episode 1 finished: the card now first in the row takes focus.
            compose.runOnIdle { rows = listOf(row("library/x/continue_watching", "Continue Watching", 3), row("library/x/next_up", "Next Up", 2)) }
            waitForFocusOn(3)
            check(focusedOn(3)) { "focus should move to episode 3; focused: ${focusedNodes()}" }
            // Continue Watching empties and goes: the row now in its place.
            compose.runOnIdle { rows = listOf(row("library/x/next_up", "Next Up", 4)) }
            waitForFocusOn(4)
            check(focusedOn(4)) { "focus should move to Next Up's episode 4; focused: ${focusedNodes()}" }
        }) { c ->
            dev.raven.tv.ui.rows.RowsPage(rows, emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> })
        }
    }

    /** A library's title, its details page and Back: focus back on that title, not the tabs. */
    @Test fun libraryBackFromDetailsKeepsPlace() {
        var onDetails by androidx.compose.runtime.mutableStateOf(false)
        shoot("tv-library-back-from-details", setup = { c -> c.displaySettings.savePrefs("user-1", rowsLibrary) }, act = {
            fun at() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
            settle(800)
            // Far along a row of 20: its card is out of the row's first screenful, so the row has to
            // come back scrolled to it.
            repeat(9) { press("right"); settle(100) }
            settle(300)
            val left = at()
            check(!focusedHasText("Recommended")) { "should be on a title" }
            compose.runOnIdle { onDetails = true }
            settle(500)
            compose.runOnIdle { onDetails = false }
            runCatching { compose.waitUntil(timeoutMillis = 10_000) {
                settle(100)
                compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().firstOrNull()?.boundsInRoot == left
            } }
            check(at() == left) { "should come back to $left, got ${at()}" }
        }) { c ->
            // A library whose first row holds 20 titles.
            val long = androidx.compose.runtime.remember {
                object : dev.raven.core.MediaServer by c.server {
                    override suspend fun libraryRows(library: MediaItem) = c.server.libraryRows(library).mapIndexed { i, r ->
                        if (i == 0) r.copy(items = (0 until 20).map { n -> r.items[n % r.items.size].copy(id = "${r.items[n % r.items.size].id}-$n") }, more = null) else r
                    }
                    // Coming back, the rows take a while (a real server): the page waits for them.
                    var loads = 0
                    override fun libraryRowsProgress(library: MediaItem, skip: Set<String>) = kotlinx.coroutines.flow.flow {
                        if (loads++ > 0) kotlinx.coroutines.delay(2_500)
                        emit(dev.raven.core.rows.RowsProgress(libraryRows(library).filterNot { it.key in skip }, complete = true))
                    }
                }
            }
            val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            if (onDetails) androidx.tv.material3.Text("Details") else holder.SaveableStateProvider("library") {
                WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(long, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) }
            }
        }
    }

    /** The library's All grid, to a title's details page and Back: focus comes back to that title, not the first in sight. */
    @Test fun libraryGridBackFromDetailsKeepsPlace() {
        var onDetails by androidx.compose.runtime.mutableStateOf(false)
        shoot("tv-library-grid-back-from-details", setup = { c -> c.displaySettings.savePrefs("user-1", rowsLibrary) }, act = {
            fun at() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
            settle(800)
            channel()
            settle(1_000)
            check(labelSays("Movies, All")) { "should be on the All section" }
            press("down", "right", "right")
            settle(300)
            val left = at()
            compose.runOnIdle { onDetails = true }
            settle(500)
            compose.runOnIdle { onDetails = false }
            runCatching { compose.waitUntil(timeoutMillis = 10_000) {
                settle(100)
                compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().firstOrNull()?.boundsInRoot == left
            } }
            check(at() == left) { "should come back to $left, got ${at()}" }
        }) { c ->
            val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            if (onDetails) androidx.tv.material3.Text("Details") else holder.SaveableStateProvider("library") {
                WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) }
            }
        }
    }

    /** In a library on a section other than the first, Back goes to the first section (not out of the library). */
    @Test fun libraryBackToFirstSection() = libraryShot("tv-library-back-to-first-section", rowsLibrary) {
        settle(500)
        channel()
        check(labelSays("Movies, All")) { "should be on the All section" }
        // The remote's Back reaches the app as the activity's back press.
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle(800)
        check(labelSays("Movies, Recommended")) { "Back should go to the first section" }
        check(somethingFocused()) { "focus should be on the page" }
    }

    /** Home with sections: Up from the second row lands on the first row's card. */
    @Test fun upToFirstRowNotTabs() = shoot("tv-up-to-first-row", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
    }, act = {
        fun at() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
        press("down")
        val first = at()
        press("down")
        val second = at()
        check(second != first) { "Down should reach Next Up" }
        press("up")
        check(!focusedHasText("Kids") && !focusedHasText("View")) { "Up from Next Up left the rows" }
        check(at() == first) { "Up should come back to Continue Watching's card: ${at()} vs $first" }
    }) { c ->
        val pages = listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true))
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}, customPages = pages) }
    }

    /** Art rows (design-size cards) stay along the bottom when moved along, not pulled up the page. */
    @Test fun cressidaStaysAtBottom() = shoot("tv-cressida-stays-at-bottom", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
        c.displaySettings.save("user-1", c.server.homeRows()[1], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.CRESSIDA))
    }, act = {
        fun at() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
        press("down")
        val first = at()
        press("right"); press("up"); press("down")
        check(at().top == first.top) { "The row moved: was $first, now ${at()}" }
        check(at().bottom > 700f) { "The row should sit along the bottom, got ${at()}" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** A library with more tabs switched on (Genres, and your own) and Genres open. */
    @Test fun libraryGenresTab() = shoot("tv-library-genres-tab", setup = { c ->
        c.displaySettings.savePrefs("user-1", rowsLibrary)
        c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(
            dev.raven.core.pages.LibraryTab("genres", dev.raven.core.pages.LibraryTabKind.GENRES),
            dev.raven.core.pages.LibraryTab("recommended", dev.raven.core.pages.LibraryTabKind.RECOMMENDED),
            dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL),
            dev.raven.core.pages.LibraryTab("own1", dev.raven.core.pages.LibraryTabKind.OWN, "Friday night"),
        ))
    }) { c -> WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {}) } }

    @Test fun libraryMenu() = prefsShot("tv-library-menu", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.TOP)) { c ->
        WithMenu(c) {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("lib-movies"), overlay = false) {
                dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-movies", onOpen = {}, onPlay = {})
            }
        }
    }

    /** [text] in the box open for typing on Raven's keyboard, which Back then closes, focus on the box again. */
    private fun typed(text: String) {
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetText) { it(androidx.compose.ui.text.AnnotatedString(text)) }
        settle(200)
        androidx.test.espresso.Espresso.pressBack(); settle(600)
    }
    private fun keyboardKey(says: String) = compose.onNode(androidx.compose.ui.test.hasClickAction() and (androidx.compose.ui.test.hasText(says) or androidx.compose.ui.test.hasContentDescription(says)) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog()))
    private fun pressKey(vararg says: String) = says.forEach { keyboardKey(it).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(100) }
    private fun onKey(says: String) = compose.onAllNodes(androidx.compose.ui.test.isFocused() and (androidx.compose.ui.test.hasText(says) or androidx.compose.ui.test.hasContentDescription(says))).fetchSemanticsNodes().isNotEmpty()

    @Composable
    private fun OneField(system: Boolean = false, start: String = "", options: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default, password: Boolean = false, onSend: (String) -> Unit = {}, onText: (String) -> Unit = {}) {
        var text by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(start) }
        val first = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.keyboard.LocalSystemKeyboard provides system) {
            androidx.compose.foundation.layout.Column(Modifier.padding(40.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                dev.raven.tv.ui.components.TvTextField(
                    text, { text = it.take(20); onText(text) }, "Write here", Modifier.width(500.dp).focusRequester(first), isPassword = password, keyboardOptions = options,
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { onSend(text) }),
                )
                androidx.tv.material3.Button(onClick = {}) { androidx.tv.material3.Text("Below") }
            }
        }
        androidx.compose.runtime.LaunchedEffect(Unit) { first.requestFocus() }
    }

    /** Raven's keyboard: OK on the box opens it on the middle of the letters; the remote's own keys delete and space; Back keeps what's typed and is back on the box. */
    @Test fun keyboardTypes() {
        var text = ""
        shoot("tv-keyboard", act = {
            press("ok"); settle(600)
            check(onKey("g")) { "it opens in the middle of the letters; focused: ${focusedNodes()}" }
            press("ok", "right", "ok")
            check(text == "gh") { "OK types: $text" }
            press("rw", "ff", "up", "ok")
            check(text.startsWith("g ") && text.length == 3) { "⏪ deletes, ⏩ is a space, ▲ is the row above: $text" }
            androidx.test.espresso.Espresso.pressBack(); settle(600)
            check(dialogs() == 0 && focusedHasText(text)) { "Back closes it, on the box; focused: ${focusedNodes()}" }
            press("ok"); settle(600)
            pressKey("Delete", "Capitals", "R", "a")
            check(text == "g Ra") { "capitals: $text" }
        }) { _ -> OneField { text = it } }
    }

    /** Capitals for one letter, the caret moved, symbols and accents on the same keys, and a box's own length kept. */
    @Test fun keyboardEdits() {
        var text = ""
        shoot("tv-keyboard-symbols", act = {
            press("ok"); settle(600)
            pressKey("Capitals", "R", "v", "n", "Move left", "Move left", "a", "Move right", "e")
            check(text == "Raven") { text }
            pressKey("Accented letters", "é", "Letters", "Symbols", "&")
            check(text == "Ravené&n" || text == "Raveé&n") { text }
            repeat(20) { pressKey("Space") }
            check(text.length == 20) { "cut to the box's length: ${text.length}" }
            pressKey("Delete")
            check(text.length == 19) { "and still edited: ${text.length}" }
        }) { _ -> OneField { text = it } }
    }

    /** A real keyboard types into it, and its Enter finishes. */
    @Test fun keyboardByHand() {
        var text = ""
        shoot("tv-keyboard-by-hand", act = {
            press("ok"); settle(600)
            val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot())
            roots[roots.fetchSemanticsNodes().size - 1].performKeyInput {
                pressKey(androidx.compose.ui.input.key.Key.T); pressKey(androidx.compose.ui.input.key.Key.O); pressKey(androidx.compose.ui.input.key.Key.One)
            }
            settle(300)
            check(text == "to1") { text }
            roots[roots.fetchSemanticsNodes().size - 1].performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
            settle(600)
            check(dialogs() == 0 && focusedHasText("to1")) { "Enter finishes; focused: ${focusedNodes()}" }
        }) { _ -> OneField { text = it } }
    }

    /** A password shows as dots until Show. */
    @Test fun keyboardPassword() = shoot("tv-keyboard-password", act = {
        press("ok"); settle(600)
        fun line() = compose.onNode(androidx.compose.ui.test.hasSetTextAction()).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
        check(line() == "••••") { line() }
        pressKey("Show")
        check(line() == "salt") { line() }
        pressKey("Hide")
    }) { _ -> OneField(start = "salt", password = true) }

    @Test fun keyboardAddress() = shoot("tv-keyboard-address", act = { press("ok"); settle(600); pressKey("http://", "1", "9", "2", ".") }) { _ ->
        OneField(options = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, imeAction = androidx.compose.ui.text.input.ImeAction.Go))
    }

    /** Send sends, on either keyboard (a watch group's message box once did nothing). */
    @Test fun keyboardSends() {
        val sent = mutableListOf<String>()
        val send = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send)
        shoot("tv-keyboard-send", act = {
            press("ok"); settle(600); pressKey("h", "i", "Send"); settle(600)
            check(sent == listOf("hi") && dialogs() == 0 && focusedHasText("hi")) { "$sent; focused: ${focusedNodes()}" }
        }) { _ -> OneField(options = send, onSend = { sent += it }) }
    }

    @Test fun systemKeyboardSends() {
        val sent = mutableListOf<String>()
        val send = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send)
        shoot("tv-keyboard-system-send", act = {
            press("ok"); settle(600)
            val box = compose.onNode(androidx.compose.ui.test.hasSetTextAction())
            box.performTextReplacement("hi"); settle(200)
            box.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnImeAction); settle(600)
            check(sent == listOf("hi") && focusedHasText("hi")) { "$sent; focused: ${focusedNodes()}" }
        }) { _ -> OneField(system = true, options = send, onSend = { sent += it }) }
    }

    /** Search opens on its line of letters: OK types and the results come below, ◀ goes round, ▼ is the results and ▲ the key left. */
    @Test fun searchLetters() = shoot("tv-search-letters", act = {
        check(onKey("A")) { "it opens on the letters; focused: ${focusedNodes()}" }
        press("left"); check(onKey("Numbers and accented letters")) { "◀ goes round; focused: ${focusedNodes()}" }
        press("right", "right", "right"); check(onKey("C")) { "and ▶ back; focused: ${focusedNodes()}" }
        press("ok", "rw")
        repeat(15) { press("right") }
        check(onKey("R")) { "focused: ${focusedNodes()}" }
        press("ok"); press("left", "left", "left", "left"); repeat(9) { press("left") }
        check(onKey("E")) { "focused: ${focusedNodes()}" }
        press("ok")
        settleUntil("results") { shows("Movies") }
        press("down")
        check(!onKey("E")) { "▼ leaves the letters; focused: ${focusedNodes()}" }
        press("up")
        check(onKey("E")) { "▲ is back on the key left; focused: ${focusedNodes()}" }
        press("up")
        check(focusedHasText("re")) { "then the box; focused: ${focusedNodes()}" }
        press("ok")
        check(onKey("E") || onKey("A")) { "whose OK is the letters; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.search.SearchScreen(c.server, c.searchHistory, onOpen = {}, onPerson = {}) }

    @Test fun searchLettersEasy() = prefsShot("tv-search-letters-easy", DisplayPrefs(easyMode = true)) { c ->
        dev.raven.tv.ui.search.SearchScreen(c.server, c.searchHistory, initialQuery = "re", onOpen = {}, onPerson = {})
    }

    @Test fun keyboardEasy() = prefsShot("tv-keyboard-easy", DisplayPrefs(easyMode = true), check = { press("ok"); settle(600) }) { _ ->
        OneField(options = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri))
    }

    /** Display, This TV: the keyboard goes to the TV's own and back, for this device. */
    @Test fun keyboardSetting() {
        lateinit var used: AppContainer
        shoot("tv-keyboard-setting", setup = { c -> used = c }, act = {
            repeat(20) { if (!focusedHasText("Keyboard")) press("down") }
            press("ok")
            settleUntil("the TV's own") { shows("This TV's own  ›") && runBlocking { used.playbackSettings.current().systemKeyboard } }
            press("ok")
            settleUntil("Raven's again") { shows("Raven  ›") && !runBlocking { used.playbackSettings.current().systemKeyboard } }
        }) { c -> DisplaySettingsScreen(c) }
    }

    /** The TV's own keyboard, where chosen: the field waits as a button; once typing, Down puts the keyboard away and moves on. */
    @Test fun textFieldLetsGo() = shoot("tv-text-field", act = {
        compose.onNodeWithText("Write here").assertExists()
        press("down")
        org.junit.Assert.assertTrue("Down from the field reaches the button", focusedHasText("Below"))
        press("up")
        org.junit.Assert.assertTrue("Up returns to the field: " + compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() }, focusedHasText("Write here"))
        compose.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionCenter) }
        settle(400)
        org.junit.Assert.assertTrue("OK starts typing", compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasSetTextAction()).fetchSemanticsNodes().isNotEmpty())
        press("down")
        org.junit.Assert.assertTrue("Down while typing moves on", focusedHasText("Below"))
    }) { _ -> OneField(system = true) }

    @Test fun singleSignOn() = shoot("tv-sign-in-sso") { c ->
        dev.raven.tv.ui.login.SsoPanel(c.server, "http://192.168.1.20:8096", dev.raven.core.model.SsoProvider("Home ID"), {}, {})
    }

    /** Admins reach a channel's editor from a visible button too, not only by holding OK. */
    @Test fun channelsPickToEdit() {
        shoot("tv-channels-edit-which", act = { compose.onNodeWithText("Edit a channel").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) }) { c ->
            dev.raven.tv.ui.channels.ChannelsScreen(c.server, admin = true, onPlay = {}, onEdit = {})
        }
        compose.onNodeWithText("Edit which channel?").assertExists()
    }

    @Test fun channels() = shoot("tv-channels") { c ->
        dev.raven.tv.ui.channels.ChannelsScreen(c.server, admin = true, onPlay = {}, onEdit = {})
    }

    /** A show starts over on one channel, asked first; the place with a group is another. */
    @Test fun channelsStartOver() {
        val fake = FakeServer()
        shoot("tv-channels-start-over", server = fake, act = {
            choose("Start over…"); settle(600)
            check(shows("Comfort TV · 3 of 24 watched")) { "where they've got to" }
            choose("3 of 24 watched"); settle(600)
            check(shows("Start The Long Night over?") && fake.startedOver.isEmpty()) { "asked first" }
            compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Start over")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(600)
            check(fake.startedOver == listOf(Triple("c1", "ep-0", null))) { "${fake.startedOver}" }
            check(shows("The Long Night starts from the beginning on Comfort TV.")) { "said so" }
            choose("Individual  ▾"); settle(600)
            choose("Frank, Tommy"); settle(600)
            choose("Start over…"); settle(600)
            check(shows("Comfort TV · 1 of 24 watched")) { "the group's place" }
            choose("1 of 24 watched"); settle(600)
        }) { c -> dev.raven.tv.ui.channels.ChannelsScreen(c.server, admin = false, onPlay = {}, onEdit = {}, groups = (c.server as FakeServer).partnerInfo.groups) }
    }

    /** A title further on in the user's own playlist says why it can't be watched from the guide. */
    @Test fun channelsLaterInAPlaylist() = shoot("tv-channels-later", act = {
        compose.onAllNodesWithText("Northern Lights")[1].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(600)
        check(shows("This comes later in one of your playlists") && !shows("Watch from here")) { "why" }
    }) { c -> dev.raven.tv.ui.channels.ChannelsScreen(c.server, admin = false, onPlay = {}, onEdit = {}) }

    /** Admins turn the channels made by themselves off (asked first) and on at the page's foot. */
    @Test fun channelsAutomatic() {
        val fake = FakeServer()
        shoot("tv-channels-automatic", server = fake, act = {
            choose("Automatic channels: On"); settle(600)
            check(shows("Turn off") && fake.automaticChannels == true) { "asked first" }
            choose("Turn off"); settle(600)
            check(fake.automaticChannels == false && shows("Automatic channels: Off")) { "off" }
            choose("Automatic channels: Off"); settle(600)
        }) { c -> dev.raven.tv.ui.channels.ChannelsScreen(c.server, admin = true, onPlay = {}, onEdit = {}) }
    }

    /** With a group chosen in the pill, a channel is tuned in to with them; without, on your own. A group already watching one is a press away. */
    @Test fun channelsWithAGroup() {
        val tuned = mutableListOf<String>()
        val joined = mutableListOf<String>()
        val alone = mutableListOf<dev.raven.core.channels.ChannelPlaying>()
        shoot("tv-channels-group", server = FakeServer().apply { watchSessionState = sampleChannelSession("c2") }, act = {
            choose("Comfort TV"); settle(600)
            check(alone.size == 1 && tuned.isEmpty()) { "Individual: as before" }
            choose("Individual  ▾"); settle(600)
            choose("Frank, Tommy"); settle(600)
            choose("Comfort TV"); settle(600)
            check(tuned == listOf("g2 c1") && alone.size == 1) { "with the group: $tuned" }
            check(shows("The group is watching something else.")) { "what went wrong is said" }
            choose("Join Will on Movie Night"); settle(300)
            check(joined == listOf("c2")) { "$joined" }
        }) { c ->
            dev.raven.tv.ui.channels.ChannelsScreen(
                c.server, admin = true, onPlay = { alone += it }, onEdit = {}, groups = (c.server as FakeServer).partnerInfo.groups,
                onTuneTogether = { g, ch -> tuned += "$g $ch"; "The group is watching something else." }, onJoin = { joined += it.channelId!! },
            )
        }
    }

    @Test fun channelEditor() = shoot("tv-channel-editor") { c ->
        dev.raven.tv.ui.channels.ChannelEditorScreen(c.server, "c1") {}
    }

    /** A lineup entry's panel shuffles, moves and removes it; removing leaves focus on the search that adds another. */
    @Test fun channelLineup() = shoot("tv-channel-lineup", act = {
        val names = compose.onAllNodes(androidx.compose.ui.test.hasText("1. ", substring = true) and androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().size
        check(names == 1) { "the first entry's line: $names" }
        choose("1. "); settle(500)
        check(focusedHasText("Shuffle")) { "its panel: ${focusedNodes()}" }
        press("ok"); settle(300)
        check(shows("· shuffled")) { "the line says so" }
        choose("Move down"); settle(300)
        check(shows("Move up")) { "the panel moved with it, still open" }
        choose("Remove"); settle(1_000)
        check(!shows("Move up") && somethingFocused()) { "gone, and focus kept: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.channels.ChannelEditorScreen(c.server, "c1") {} }

    /** The time slots are at the page's foot. */
    private fun scrollToSlots() {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Add a time slot"))
        settle(300)
    }

    /** A time slot: its days, hours and turns as lines. Remove (below) takes it out of the channel, focus on adding another. */
    @Test fun channelSlot() = shoot("tv-channel-slot", act = {
        scrollToSlots(); choose("Add a time slot"); settle(800)
        check(shows("Starts") && shows("8:00") && shows("Ends") && shows("10:00")) { "a new slot" }
    }) { c -> dev.raven.tv.ui.channels.ChannelEditorScreen(c.server, "c1") {} }

    @Test fun channelSlotRemoved() = shoot("tv-channel-slot-removed", act = {
        scrollToSlots(); choose("Add a time slot"); settle(800)
        choose("Remove"); settle(1_000)
        check(!shows("Name in the guide") && somethingFocused()) { "removed, and focus kept: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.channels.ChannelEditorScreen(c.server, "c1") {} }

    /** Bulk edit: genres to remove ticked in a panel; a field locked leaves the ones to unlock; the rating asks only when set. */
    @Test fun bulkEdit() = shoot("tv-bulk-edit", act = {
        check(!shows("Age rating to set")) { "asked only when it is set" }
        choose("Age rating"); settle(300); chooseExactly("Set a rating"); settle(600)
        check(shows("Age rating to set")) { "asked now" }
        choose("Fields to lock"); settle(300); chooseExactly("Genres"); settle(200); chooseExactly("Done"); settle(600)
        choose("Fields to unlock"); settle(300); chooseExactly("Genres"); settle(200); chooseExactly("Done"); settle(600)
        chooseExactly("Review"); settle(500)
        check(shows("• Unlock")) { "unlocked, not both" }
        check(!shows("• Lock")) { "unlocked, not both" }
    }) { c -> dev.raven.tv.ui.library.BulkEditDialog(c.server, listOf(MediaItem("m1", "Arrival", ItemKind.MOVIE, genres = listOf("Drama", "Science Fiction"))), listOf("Drama", "Comedy")) {} }

    @Test fun chat() = shoot("tv-chat") { c ->
        val chat = androidx.compose.runtime.remember {
            dev.raven.core.companion.GroupChat(c.server, kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined)) { "user-1" }.also { it.follow("g1") }
        }
        androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxSize().background(androidx.compose.ui.graphics.Color.Black))
            dev.raven.tv.ui.together.ChatPanel(chat, "Movie night", positionMs = { 0L })
        }
    }

    @Test fun shareScript() = shoot("tv-share-script", setup = { c -> c.writing.account = c.server.currentAccountKey; c.refreshCompanionForTests() }) { c ->
        val id = androidx.compose.runtime.produceState<String?>(null) { value = c.writing.create("Title: Night Shift\n\nINT. DINER - NIGHT") }.value
        if (id != null) dev.raven.tv.plugins.writing.SharePanel(c.sharedWriting, id, onMessage = {}, onDone = {}, modifier = Modifier.fillMaxSize().padding(40.dp))
    }

    private val playingControls = object : dev.raven.core.plugins.PlaybackControls {
        override val isPlaying = true
        override fun togglePlay() {}
        override fun seekBy(deltaMs: Long) {}
        override val item get() = dev.raven.core.model.MediaItem(id = "m1", name = "Night Shift", kind = dev.raven.core.model.ItemKind.MOVIE)
        override val positionMs = 61_000L
    }

    private val harbour = "Title: Low Water\n\nEXT. HARBOUR WALL - DAY\n\nNothing moves.\n\nINT. NET LOFT - NIGHT\n\nRain on the tin roof. MARA works a knot loose with her teeth.\n\nOWEN\nYou said you were done with boats.\n\nMARA\n(not looking up)\nI said I was done with yours, and I meant every word of it.\n\nEXT. PIER - DAWN\n\nThe boat is gone.\n\nOwen picks up the oar and"

    /** Write in the player's controls: the script has focus and most of the screen, the picture plays on small at the top right. */
    private fun writingInPlayer(name: String, act: () -> Unit = {}) = shoot(name, setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        c.writing.create(harbour)
    }, act = {
        settle(1_000)
        // By its shortcut: Write is in More, which opens once something plays (never in these tests).
        compose.onRoot().performKeyInput { keyDown(androidx.compose.ui.input.key.Key.CtrlLeft); pressKey(androidx.compose.ui.input.key.Key.E); keyUp(androidx.compose.ui.input.key.Key.CtrlLeft) }
        settle(2_000)
        check(shows("Save this moment")) { "writing is open, with the picture's column beside it" }
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).assertIsFocused()
        act()
    }) { c ->
        dev.raven.tv.ui.player.PlayerScreen(
            c.server, c.playbackSettings, "s1e2", fromStart = true, onExit = {},
            panels = listOf(dev.raven.tv.plugins.writing.WritingUi), pluginContext = dev.raven.tv.plugins.core.PluginContext(c),
        )
    }

    @Test fun playerOpensWriting() = writingInPlayer("tv-player-writing")

    /** Tools opens beside its button, with everything the row of buttons used to hold. */
    @Test fun writingTools() = writingInPlayer("tv-writing-tools") {
        compose.onNodeWithText("Tools").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(1_000)
        for (t in listOf("Find", "Jump to", "Bookmark", "Table read", "Focus view", "Keys", "Lists", "Map", "Reports", "Drafts", "Export", "Update from file")) check(shows(t)) { "Tools offers $t" }
    }

    /** The remote gets to the small picture (landing on pause) and back out of it, from beside it and from below. */
    @Test fun writingToPicture() = writingInPlayer("tv-writing-picture") {
        fun press(k: androidx.compose.ui.input.key.Key) { compose.onNode(androidx.compose.ui.test.isFocused()).performKeyInput { pressKey(k) }; settle(400) }
        fun onPicture() = compose.onNode(androidx.compose.ui.test.isFocused() and (androidx.compose.ui.test.hasContentDescription("Pause") or androidx.compose.ui.test.hasContentDescription("Play"))).assertExists()
        compose.onNodeWithText("Tools").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        settle(400)
        press(androidx.compose.ui.input.key.Key.DirectionRight)
        onPicture()
        press(androidx.compose.ui.input.key.Key.DirectionDown)
        compose.onNode(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("Save this moment")).assertExists()
        press(androidx.compose.ui.input.key.Key.DirectionUp)
        onPicture()
    }

    /** Back steps from a tool to the script, then closes writing with focus back on the player's controls. */
    @Test fun writingBack() = writingInPlayer("tv-writing-back") {
        fun back() { compose.onNode(androidx.compose.ui.test.isFocused()).performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Back) }; settle(800) }
        compose.onNodeWithText("Tools").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(1_000)
        compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Drafts")).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(1_000)
        compose.onNodeWithText("Back to script").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        settle(300)
        back()
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).assertIsFocused()
        back()
        check(!shows("Save this moment")) { "writing is closed" }
        compose.onNode(androidx.compose.ui.test.isFocused()).assertExists()
    }

    /** Fade In Access beside the video: the remote's arrows are its pointer's, past the right edge is the picture, Back is the script. */
    @Test fun writingAccess() = writingInPlayer("tv-writing-access") {
        fun press(k: androidx.compose.ui.input.key.Key) { compose.onNode(androidx.compose.ui.test.isFocused()).performKeyInput { pressKey(k) }; settle(400) }
        fun open() {
            compose.onNodeWithText("Fade In").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settle(1_500)
        }
        fun chord(modifier: androidx.compose.ui.input.key.Key, k: androidx.compose.ui.input.key.Key) {
            compose.onNode(androidx.compose.ui.test.isFocused()).performKeyInput { keyDown(modifier); pressKey(k); keyUp(modifier) }
            settle(600)
        }
        open()
        check(shows("Back goes to the buttons at the top")) { "the page is open" }
        // Ctrl+E is Fade In's (centre), so it leaves writing open; Ctrl+/ shows the keyboard's keys; Alt+E closes it.
        chord(androidx.compose.ui.input.key.Key.CtrlLeft, androidx.compose.ui.input.key.Key.E)
        chord(androidx.compose.ui.input.key.Key.CtrlLeft, androidx.compose.ui.input.key.Key.Slash)
        check(shows("Alt+K plays or pauses the video")) { "the keys are shown, writing still open" }
        settle(13_000)
        check(!shows("Alt+K plays or pauses the video")) { "the keys leave the page its room" }
        press(androidx.compose.ui.input.key.Key.DirectionRight)
        compose.onNode(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription("Pause")).assertDoesNotExist()
        // Back is the switch over the page (Down is the page again); Raven on it is the script.
        press(androidx.compose.ui.input.key.Key.Back)
        compose.onNode(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("Fade In")).assertExists()
        check(shows("Save this moment")) { "writing is still open" }
        press(androidx.compose.ui.input.key.Key.DirectionRight)
        press(androidx.compose.ui.input.key.Key.DirectionCenter)
        settle(500)
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).assertIsFocused()
        open()
        chord(androidx.compose.ui.input.key.Key.CtrlLeft, androidx.compose.ui.input.key.Key.Slash)
    }

    /** Alt+E on the Fade In page closes writing, as Ctrl+E does from a script. */
    @Test fun writingAccessLeaves() = writingInPlayer("tv-writing-access-leaves") {
        compose.onNodeWithText("Fade In").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(1_500)
        compose.onNode(androidx.compose.ui.test.isFocused()).performKeyInput { keyDown(androidx.compose.ui.input.key.Key.AltLeft); pressKey(androidx.compose.ui.input.key.Key.E); keyUp(androidx.compose.ui.input.key.Key.AltLeft) }
        settle(600)
        check(!shows("Save this moment")) { "Alt+E closes writing" }
    }

    @Test fun writingAccessPage() = shoot("tv-writing-access-page", settleMs = 1_500, act = {
        compose.onNodeWithText("Fade In").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    }) { c -> dev.raven.tv.plugins.writing.WritingUi.Screen(dev.raven.tv.plugins.core.PluginContext(c)) }

    /** Signed in to Fade In here and online: Writing opens in it, and makes no empty script for someone who writes there. */
    @Test fun writingOpensInFadeIn() = shoot("tv-writing-opens-fade-in", settleMs = 1_500, setup = { c ->
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        app.getSharedPreferences("fadein_access", 0).edit().putString("account", c.server.currentAccountKey.orEmpty()).commit()
        android.webkit.CookieManager.getInstance().setCookie(dev.raven.core.writing.FadeInAccess.URL, "fi-sid=abc")
        val networks = app.getSystemService(android.net.ConnectivityManager::class.java)
        val network = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        org.robolectric.Shadows.shadowOf(network).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        org.robolectric.Shadows.shadowOf(networks).setNetworkCapabilities(networks.activeNetwork, network)
        check(dev.raven.android.writing.AccessPage.signedIn(app, c.server.currentAccountKey.orEmpty())) { "signed in" }
        check(dev.raven.android.writing.AccessPage.online(app)) { "online" }
    }, act = {
        check(shows("Back goes to the buttons at the top")) { "Fade In's page is open" }
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).assertDoesNotExist()
        android.webkit.CookieManager.getInstance().removeAllCookies(null)
    }) { c ->
        dev.raven.tv.plugins.writing.WritingUi.Screen(dev.raven.tv.plugins.core.PluginContext(c))
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { check(c.writing.docs.value.isEmpty()) { "no empty script was made" } } }
    }

    /** Copies of Fade In's scripts: the choice when both changed the same passage, then how each stands on the Scripts page. */
    @Test fun writingFadeInCopies() = shoot("tv-writing-fadein-copies", settleMs = 1_500, setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        c.writing.deleted.value.forEach { c.writing.deleteForGood(it.id) }
        val was = "INT. DINER - NIGHT\n\nSam waits.\n\nEXT. PIER - DAWN\n\nThe boat is gone.\n"
        fun pair(n: Int) = dev.raven.android.writing.FadeInPair("f=$n", "x", 1_766_900_000_000, "$n")
        suspend fun copy(n: Int, title: String) = c.writing.create("Title: $title\n\n$was").also { c.writing.receive(it, was, pair(n), "Before", backup = false) }
        copy(1, "Harbour Lights")
        val changed = copy(2, "Night Shift")
        c.writing.save(changed, c.writing.read(changed).replace("Sam waits.", "Sam sleeps."))
        val both = copy(3, "Low Water")
        c.writing.save(both, c.writing.read(both).replace("Sam waits.", "Sam sleeps."))
        c.writing.receive(both, was.replace("Sam waits.", "Sam runs."), pair(3), "Before", backup = false)
    }, act = {
        settle(1_500)
        compose.onNodeWithText("Changes from Fade In").assertExists()
        compose.onNodeWithText("Cancel").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(1_000)
        compose.onNodeWithText("Changes from Fade In").assertDoesNotExist()
        compose.onNodeWithText("Scripts").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    }) { c -> dev.raven.tv.plugins.writing.WritingUi.Screen(dev.raven.tv.plugins.core.PluginContext(c)) }

    private val fadeIn = dev.raven.testing.FakeFadeIn()

    /** Sending to Fade In when both changed the same passage: the writer chooses, then it goes by itself, and the remote is never left nowhere. */
    @Test fun writingFadeInSends() = shoot("tv-writing-fadein-send", settleMs = 1_500, setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        val was = "INT. DINER - NIGHT\n\nSam waits.\n\nEXT. PIER - DAWN\n\nThe boat is gone.\n"
        val id = c.writing.create("Title: Low Water\n\n$was")
        c.writing.receive(id, was, dev.raven.android.writing.FadeInPair("f=1", "Low Water", 1, "1"), "Before", backup = false)
        c.writing.save(id, c.writing.read(id).replace("Sam waits.", "Sam sleeps."))
        fadeIn.write("f=1", was.replace("Sam waits.", "Sam runs."))
    }, act = {
        fun press(words: String) = compose.onNodeWithText(words).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settleUntil("sending is offered") { shows("Send to Fade In") }
        compose.onNodeWithText("Send to Fade In").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        settle(300)
        press("Send to Fade In")
        settleUntil("the choice is shown") { shows("Changes from Fade In") }
        check(fadeIn.uploads == 0) { "nothing is sent before the writer has chosen" }
        press("Keep Raven's")
        settle(300)
        press("Update")
        settleUntil("it is sent once chosen") { fadeIn.uploads == 1 && shows("Sent to Fade In") }
        settle(500)
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "something has focus" }
    }, platform = { object : dev.raven.android.AppPlatform by it { override fun fadeInPages() = fadeIn } }) { c -> dev.raven.tv.plugins.writing.WritingUi.Screen(dev.raven.tv.plugins.core.PluginContext(c)) }

    @Test fun writingFadeInAsNew() = shoot("tv-writing-fadein-new") {
        dev.raven.tv.plugins.writing.SendAsNewTv("The script this one is connected to is no longer among your Fade In files.", {}) {}
    }

    /** Bringing a script in from Fade In's page, with none open there: it says so beside the button. */
    @Test fun writingFadeInBring() = shoot("tv-writing-fadein-bring", settleMs = 1_500, act = {
        compose.onNodeWithText("Fade In").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(1_000)
        compose.onNodeWithText("Bring into Raven").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(1_000)
        check(shows("Open a script in Fade In first.")) { "it says what to do" }
    }) { c -> dev.raven.tv.plugins.writing.WritingUi.Screen(dev.raven.tv.plugins.core.PluginContext(c)) }

    /** Signing in to Fade In: with the sign-in kept here, and the code for the phone. */
    @Test fun writingAccessSignIn() = shoot("tv-writing-access-sign-in") {
        dev.raven.tv.plugins.writing.AccessSignInDialog(dev.raven.tv.plugins.writing.AccessSignIn.Ways("joe@example.com", refused = true), {}, {}, {}, {})
    }

    @Test fun writingAccessCode() = shoot("tv-writing-access-code") {
        dev.raven.tv.plugins.writing.AccessSignInDialog(dev.raven.tv.plugins.writing.AccessSignIn.Code("7KQ2MX4TWD"), {}, {}, {}, {})
    }

    @Test fun writingAccessFile() = shoot("tv-writing-access-file") {
        dev.raven.tv.plugins.writing.FromAccessTv("Night Shift", {}, {}) {}
    }

    /** The next episode counting down over the small picture while writing: Play now and Hide fit on it. */
    @Test fun writingUpNext() = shoot("tv-writing-up-next") {
        Box(Modifier.padding(40.dp)) {
            dev.raven.tv.ui.player.SmallUpNext(
                MediaItem("s1e3", "Slack water", ItemKind.EPISODE, seriesName = "Salt Harbour", seasonNumber = 2, indexNumber = 5), 12, {}, {}, {}, null,
                Modifier.size(dev.raven.tv.plugins.core.PanelPicture.WIDTH, dev.raven.tv.plugins.core.PanelPicture.HEIGHT).background(androidx.compose.ui.graphics.Color(0xFF1B2433)),
            )
        }
    }

    /** Tools' pages have the others of their part above them, Export opens its own list, and Back is the script; the remote is never left nowhere. */
    @Test fun writingParts() = shoot("tv-writing-plan", settleMs = 1_500, setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        c.writing.create("Title: Low Water\n\nINT. DINER - NIGHT\n\nSam waits.\n\nEXT. PIER - DAWN\n\nThe boat is gone.\n")
    }, act = {
        fun press(words: String) {
            compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText(words)).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settle(1_000)
            check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "something has focus after $words" }
        }
        fun back() { compose.activity.onBackPressedDispatcher.onBackPressed(); settle(1_000) }
        press("Tools"); press("Export")
        for (kind in listOf("PDF", "Final Draft (.fdx)", "Fade In (.fadein)", "Fountain (.fountain)")) check(shows(kind)) { "Export has $kind" }
        androidx.test.espresso.Espresso.pressBack()
        settle(600)
        press("Tools"); press("Table read"); press("Drafts"); press("Reports")
        back()
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).assertIsFocused()
        press("Scripts")
        check(!shows("Update from file") && !shows("Tools")) { "the list of scripts is only that" }
        back()
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).assertIsFocused()
        press("Tools"); press("Lists"); press("Map"); press("Scenes")
    }) { c -> dev.raven.tv.plugins.writing.WritingUi.Screen(dev.raven.tv.plugins.core.PluginContext(c)) }

    @Test fun writingPage() = shoot("tv-writing-page", settleMs = 2_000) { c ->
        dev.raven.tv.plugins.writing.WritingUi.Screen(dev.raven.tv.plugins.core.PluginContext(c))
    }

    /** Update from file: a passage changed in both to choose, and one the file added. */
    @Test fun writingUpdate() = shoot("tv-writing-update") {
        val base = "INT. DINER - NIGHT\n\nSam waits.\n\nSAM\nIt's late.\n\nJo laughs.\n\nEXT. PIER - DAWN\n\nGulls.\n"
        val here = base.replace("It's late.", "It's nearly dawn.")
        val file = base.replace("It's late.", "You're late.").replace("Gulls.", "Rain on the boards.\n\nGulls.")
        val merge = dev.raven.core.writing.FileUpdate.compare(here, file, listOf(base))
        Box(Modifier.padding(40.dp)) {
            dev.raven.tv.plugins.writing.UpdateTv(dev.raven.tv.plugins.writing.ScriptUpdateTv(file, merge), emptyList(), {}, {}, { _, _ -> }, {})
        }
    }

    /** Writing's documents, with a script deleted not long ago to bring back. */
    @Test fun writingDocuments() = shoot("tv-writing-documents", setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        c.writing.deleted.value.forEach { c.writing.deleteForGood(it.id) }
        c.writing.create("Title: Night Shift\n\nINT. DINER - NIGHT")
        c.writing.delete(c.writing.create("Title: Harbour Lights\n\nEXT. PIER - DAWN"), backup = false)
    }, act = {
        compose.onNodeWithText("Scripts").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(1_000)
        compose.onNode(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("New")).assertExists()
        check(shows("Fade In Access")) { "signing in to Fade In is on the page" }
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText("Recently deleted"))
        check(shows("Recently deleted")) { "the deleted script is listed" }
    }) { c ->
        dev.raven.tv.plugins.writing.WritingUi.Screen(dev.raven.tv.plugins.core.PluginContext(c))
    }

    private fun storyContext() = dev.raven.android.writing.StoryContext(
        text = dev.raven.testing.SampleStory.text, scenes = dev.raven.testing.SampleStory.scenes, story = dev.raven.testing.SampleStory.story,
        selfId = "user-1", selfName = "joe", people = listOf(dev.raven.core.writing.UserRef("user-1", "joe"), dev.raven.core.writing.UserRef("user-2", "sam")),
        changeStory = {}, applyText = {}, openInScript = {}, history = null,
    )

    /** A scene's comments each have a visible Resolve (holding OK on one does the same). */
    @Test fun storySceneComments() {
        shoot("tv-story-scene-comments", act = {
            compose.onAllNodesWithText("1. INT. DINER - NIGHT", substring = true).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        }) {
            dev.raven.tv.plugins.writing.StoryTvPanel(storyContext(), dev.raven.tv.plugins.writing.StoryTvTab.SCENES, onBack = {}, modifier = Modifier.fillMaxSize().padding(40.dp))
        }
        compose.onNodeWithText("Can Jo's line land harder?").assertExists()
        compose.onNodeWithText("Resolve").assertExists()
    }

    /** A scene's progress and who writes it, each a line. */
    @Test fun storyScene() = shoot("tv-story-scene", act = {
        compose.onAllNodesWithText("1. INT. DINER - NIGHT", substring = true).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(500); pressLine("Who is writing it")
        check(shows("sam")) { "the people; focused: ${focusedNodes()}" }
    }) {
        dev.raven.tv.plugins.writing.StoryTvPanel(storyContext(), dev.raven.tv.plugins.writing.StoryTvTab.SCENES, onBack = {}, modifier = Modifier.fillMaxSize().padding(40.dp))
    }

    @Test fun storyScenes() = shoot("tv-story-scenes") {
        dev.raven.tv.plugins.writing.StoryTvPanel(storyContext(), dev.raven.tv.plugins.writing.StoryTvTab.SCENES, onBack = {}, modifier = Modifier.fillMaxSize().padding(40.dp))
    }

    private fun toolsContext() = storyContext().let {
        dev.raven.android.writing.StoryContext(
            text = dev.raven.testing.SampleStory.revisedText, scenes = dev.raven.core.writing.story.Outline.scenes(dev.raven.testing.SampleStory.revisedText),
            story = dev.raven.testing.SampleStory.toolsStory, selfId = it.selfId, selfName = it.selfName, people = it.people,
            changeStory = {}, applyText = {}, openInScript = {}, history = null,
        )
    }

    /** Scenes as index cards, with Move cards and an idea card. */
    @Test fun storyCards() = shoot("tv-story-cards", act = {
        compose.onNodeWithText("Cards").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    }) {
        dev.raven.tv.plugins.writing.StoryTvPanel(toolsContext(), dev.raven.tv.plugins.writing.StoryTvTab.SCENES, onBack = {}, modifier = Modifier.fillMaxSize().padding(40.dp))
    }

    @Test fun storyDrafts() = shoot("tv-story-drafts") {
        dev.raven.tv.plugins.writing.StoryTvPanel(toolsContext(), dev.raven.tv.plugins.writing.StoryTvTab.DRAFTS, onBack = {}, modifier = Modifier.fillMaxSize().padding(40.dp), today = "2026-12-21")
    }

    @Test fun storyReports() = shoot("tv-story-reports") {
        val days = listOf(dev.raven.core.writing.WritingDay("2026-12-20", words = 610), dev.raven.core.writing.WritingDay("2026-12-21", words = 240))
        dev.raven.tv.plugins.writing.StoryTvPanel(
            toolsContext(), dev.raven.tv.plugins.writing.StoryTvTab.REPORTS, onBack = {}, modifier = Modifier.fillMaxSize().padding(40.dp), today = "2026-12-21",
            goal = dev.raven.tv.plugins.writing.TvGoal(500, dev.raven.core.writing.GoalUnit.WORDS, days, "2026-12-21") { _, _ -> },
        )
    }

    /** Find and replace above the script, on the second match. */
    @Test fun storyFind() = shoot("tv-story-find") {
        val text = dev.raven.testing.SampleStory.revisedText
        val state = androidx.compose.runtime.remember { dev.raven.tv.plugins.writing.TvFindState().apply { query = "the"; replacement = "a" } }
        val second = dev.raven.core.writing.FindReplace.find(text, state.q)[1]
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().padding(40.dp)) {
            dev.raven.tv.plugins.writing.FindTv(state, text, androidx.compose.ui.text.TextRange(second.first, second.last + 1), onSelect = {}, onReplace = { _, _ -> }, onClose = {})
        }
    }

    /** A table read: someone leading one to join, and this user's own line waiting for them. */
    @Test fun storyTableRead() = shoot("tv-story-table-read") {
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val reader = androidx.compose.runtime.remember { dev.raven.android.writing.TableReader(TvScreenshotSpeech, scope, TvScreenshotReadingLink) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            val text = dev.raven.testing.SampleStory.revisedText
            reader.setScript(text)
            val lines = dev.raven.core.writing.TableRead.lines(text)
            val mine = lines.indexOfFirst { it.speaker != null }
            reader.takePart(lines[mine].speaker!!, true)
            reader.goTo(mine)
        }
        dev.raven.tv.plugins.writing.TableReadTv(reader, together = true, modifier = Modifier.fillMaxSize().padding(40.dp))
    }

    private object TvScreenshotSpeech : dev.raven.android.writing.Speech {
        override suspend fun voices() = listOf(dev.raven.android.writing.Voice("n", "Narrator voice", "en-US"), dev.raven.android.writing.Voice("a", "Voice A", "en-US"))
        override suspend fun say(text: String, voice: String?, rate: Float) = true
        override fun stop() = Unit
    }

    private object TvScreenshotReadingLink : dev.raven.android.writing.ReadingLink {
        override val selfId = "me"
        override val readers = kotlinx.coroutines.flow.MutableStateFlow(listOf(dev.raven.android.writing.Reader("u2", "Sam", dev.raven.core.writing.ReadingPresence(leads = true, line = 3))))
        override fun share(reading: dev.raven.core.writing.ReadingPresence?) = Unit
    }

    private fun marksContext() = toolsContext().let { c ->
        val ids = c.scenes.mapNotNull { it.id }
        val story = c.story
            .apply(dev.raven.core.writing.story.Marks.bookmark("bm1", "Jo's confession", ids[1], ""), "user-1", "joe", 1)
            .apply(dev.raven.core.writing.story.Marks.bookmark("bm2", "Rewrite this ending", ids.last(), ""), "user-1", "joe", 2)
            .apply(dev.raven.core.writing.story.Marks.reference("r1", "item-1", "Night Diner", 3_723_000, "The neon under the sign, for the opening", ids[0], "Sam"), "u2", "Sam", 3)
        dev.raven.android.writing.StoryContext(c.text, c.scenes, story, c.selfId, c.selfName, c.people, changeStory = {}, applyText = {}, openInScript = {}, history = null, playReference = {})
    }

    /** Jump to on TV: the bookmarks, with nothing typed yet. */
    @Test fun storyJump() = shoot("tv-story-jump") {
        dev.raven.tv.plugins.writing.JumpTv(marksContext(), onGo = {}, onCancel = {}, modifier = Modifier.fillMaxSize().padding(40.dp))
    }

    /** Saving the moment playing beside the script as a reference, and the script's references. */
    @Test fun storyReferences() = shoot("tv-story-references") {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().padding(40.dp)) {
            dev.raven.tv.plugins.writing.MomentTv(marksContext(), "item-1", "Night Diner", 3_723_000, marksContext().scenes[1].start, onDone = {})
            dev.raven.tv.plugins.writing.ReferencesTv(marksContext(), modifier = Modifier.weight(1f))
        }
    }

    @Test fun storyMap() = shoot("tv-story-map") {
        dev.raven.tv.plugins.writing.StoryTvPanel(storyContext(), dev.raven.tv.plugins.writing.StoryTvTab.MAP, onBack = {}, modifier = Modifier.fillMaxSize().padding(40.dp))
    }

    @Test fun storyEntry() = shoot("tv-story-entry", act = {
        compose.onNodeWithText("SAM").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    }) {
        dev.raven.tv.plugins.writing.StoryTvPanel(storyContext(), dev.raven.tv.plugins.writing.StoryTvTab.LISTS, onBack = {}, modifier = Modifier.fillMaxSize().padding(40.dp))
    }

    /** Opens on its library line; one chosen is said there, with focus back on it. */
    @Test fun libraryHealthLibrary() = shoot("tv-library-health-library", act = {
        check(focusedHasText("All libraries")) { "focused: ${focusedNodes()}" }
        press("ok"); settle(500); press("down", "ok"); settle(1_000)
        check(focusedHasText("Library") && !focusedHasText("All libraries")) { "chosen; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.settings.LibraryHealthScreen(c, onOpen = {}, onManage = {}) }

    @Test fun libraryHealth() = shoot("tv-library-health", setup = { c -> c.checkLibraryHealth(null) }) { c ->
        dev.raven.tv.ui.settings.LibraryHealthScreen(c, onOpen = {}, onManage = {})
    }

    @Test fun guide() = shoot("tv-guide") { _ -> dev.raven.tv.ui.settings.GuideScreen(admin = true) }

    /** The trail as a test result shows it: in a dialog 900 wide, with room for two columns. */
    @Test fun playbackTrailInDialog() = shoot("tv-playback-trail-dialog") { _ ->
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            androidx.compose.foundation.layout.Box(Modifier.width(852.dp)) { dev.raven.tv.ui.player.TrailView(dev.raven.testing.sampleTrail()) }
        }
    }

    @Test fun householdDevices() = shoot("tv-household-devices", server = FakeServer().apply { companionFeatures += dev.raven.core.account.TrustedDevice.FEATURE }) { c -> dev.raven.tv.ui.settings.HouseholdDevicesScreen(c, onOpen = {}) }

    /** A device that lost its sign-in: what to do with it, approving first. */
    @Test fun trustedDevice() {
        val server = FakeServer().apply { companionFeatures += dev.raven.core.account.TrustedDevice.FEATURE }
        fun ok(words: String) = compose.onNode(androidx.compose.ui.test.hasText(words).and(androidx.compose.ui.test.hasClickAction())).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        shoot("tv-trusted-device", server = server, act = {
            ok("Family room TV (mom)")
            settle(1_000)
            ok("Remove and sign out")
            settle(500)
            ok("Keep")
            settle(500)
            ok("Sign back in without asking")
            settle(500)
            check(server.trusted.first().auto)
        }) { c -> dev.raven.tv.ui.settings.HouseholdDevicesScreen(c, onOpen = {}) }
    }

    private val lost = dev.raven.tv.ui.ComeBackRoute("http://192.168.1.20:8096|u3", "http://192.168.1.20:8096", "Home", "mom")

    @Test fun comeBackWaiting() = shoot("tv-come-back-waiting") { c -> dev.raven.tv.ui.login.ComeBackScreen(c, lost, onBack = { error("not yet") }, onSignIn = {}) }

    @Test fun comeBackSignedOut() = shoot("tv-come-back-signed-out") { _ ->
        dev.raven.tv.ui.login.ComeBackPage(dev.raven.core.account.ComeBack.NOT_TRUSTED, "Home", "mom", onSignIn = {})
    }

    /** Approved while the page waits: it opens by itself, with nothing pressed. */
    @Test fun comeBackOpensByItself() {
        var back = 0
        val server = FakeServer().apply { comeBacks.addAll(listOf(dev.raven.core.account.ComeBack.AWAY, dev.raven.core.account.ComeBack.BACK)) }
        shoot("tv-come-back-returned", server = server, settleMs = 12_000) { c -> dev.raven.tv.ui.login.ComeBackScreen(c, lost, onBack = { back++ }, onSignIn = { error("not asked") }) }
        check(back == 1) { "came back $back times" }
    }

    /** Library images overview: total space, per kind of picture and of title, what to look at (episodes by number only), biggest files. */
    @Test fun imagesOverview() = shoot("tv-images-overview", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.admin.ImageGuide.FEATURE
        c.refreshCompanionForTests()
    }) { c -> dev.raven.tv.ui.settings.ImagesOverviewScreen(c, onManage = {}) }

    /** TMDb set to shrink logos: put right with OK (its line stays, focus with it), then the logos saved that way replaced; one has no original. */
    @Test fun imagesOverviewSources() = shoot("tv-images-overview-sources", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf(dev.raven.core.admin.ImageGuide.FEATURE, dev.raven.core.admin.ImageProvidersCheck.FEATURE)
        c.refreshCompanionForTests()
    }, act = {
        press("down"); settle(500)
        check(focusedHasText("45 pixels wide")) { "focused: ${focusedNodes()}" }
        press("ok"); settle(1_000)
        check(focusedHasText("now fetched at full size")) { "after; focused: ${focusedNodes()}" }
        press("down"); settle(500); press("ok"); settle(1_500)
        check(focusedHasText("Replace with the originals · 1")) { "replaced; focused: ${focusedNodes()}" }
        compose.onAllNodes(androidx.compose.ui.test.hasText("Replaced 2 logos of 3", substring = true)).onFirst().assertExists()
    }) { c -> dev.raven.tv.ui.settings.ImagesOverviewScreen(c, onManage = {}) }

    /** Found logos: a very wide one whole in its card, two to a page, and the provider that gave nothing named. */
    @Test fun foundLogos() = shoot("tv-found-logos", setup = { c ->
        val fake = c.server as dev.raven.testing.FakeServer
        val art = fake.imageUrl(kotlinx.coroutines.runBlocking { fake.getItem("m1") }, dev.raven.core.model.ImageKind.BACKDROP)!!
        fake.foundLogos = listOf(4301 to 941, 995 to 561, 1277 to 238).mapIndexed { n, (w, h) -> dev.raven.core.admin.RemoteImage("$art#$n", art, "TheMovieDb", w, h, "en", null, transparent = true) }
    }, act = {
        settle(1_000)
        compose.onAllNodes(androidx.compose.ui.test.hasText("Nothing in the server's metadata language from Fanart")).onFirst().assertExists()
    }) { c ->
        val run = listOf(dev.raven.core.admin.FixStep("m1", dev.raven.core.admin.ImageType.LOGO, dev.raven.core.words.Words.plain("Raven")))
        dev.raven.tv.ui.admin.ManageItemScreen(c.server, "m1", images = true, fixRun = run)
    }

    /** The library chosen from its line with the remote: the line says it, and focus is back on it. */
    @Test fun imagesOverviewLibrary() = shoot("tv-images-overview-library", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.admin.ImageGuide.FEATURE
        c.refreshCompanionForTests()
    }, act = {
        check(focusedHasText("Library") && focusedHasText("All libraries")) { "focused: ${focusedNodes()}" }
        press("ok"); settle(500); press("down", "ok"); settle(1_000)
        check(focusedHasText("Library") && !focusedHasText("All libraries")) { "chosen; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.settings.ImagesOverviewScreen(c, onManage = {}) }

    /** What to look at, narrowed from its line. */
    @Test fun imagesOverviewProblem() = shoot("tv-images-overview-problem", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.admin.ImageGuide.FEATURE
        c.refreshCompanionForTests()
    }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Kind of picture"))
        pressLine("Problem"); press("down", "ok"); settle(1_000)
        check(focusedHasText("Problem") && !focusedHasText("Any")) { "chosen; focused: ${focusedNodes()}" }
        pressLine("Kind of picture")
    }) { c -> dev.raven.tv.ui.settings.ImagesOverviewScreen(c, onManage = {}) }

    /** The overview's results, each with its count, opened from the Showing line. */
    @Test fun playbackOverviewShowing() = shoot("tv-playback-overview-showing", setup = { c -> c.playbackOverview(null, "All libraries") }, act = {
        check(focusedHasText("Library")) { "opens on its first line; focused: ${focusedNodes()}" }
        pressLine("Showing")
        check(focusedHasText("Everything")) { "what's chosen has focus; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.settings.PlaybackOverviewScreen(c, onOpen = {}) }

    /** The picture search's provider, its choices under the line. */
    @Test fun manageProvider() = shoot("tv-manage-provider", act = { settle(1_000); pressLine("Provider") }) { c ->
        val run = listOf(dev.raven.core.admin.FixStep("m1", dev.raven.core.admin.ImageType.LOGO, dev.raven.core.words.Words.plain("Raven")))
        dev.raven.tv.ui.admin.ManageItemScreen(c.server, "m1", images = true, fixRun = run)
    }

    /** Focuses the line named [name] and opens it with OK. */
    private fun pressLine(name: String) {
        compose.onAllNodes(androidx.compose.ui.test.hasText(name) and androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.RequestFocus))
            .onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        settle(200)
        press("ok"); settle(500)
    }

    /** Will's group meets every evening: its next Live Group Session is in two days. */
    private fun comingUpGroup(c: AppContainer) {
        val fake = c.server as dev.raven.testing.FakeServer
        fake.partnerInfo = fake.partnerInfo.copy(groups = listOf(
            dev.raven.core.partners.WatchGroup(
                "g1", "series-1", "The Night Reel", listOf(dev.raven.core.writing.UserRef("user-2", "Will")), 0,
                schedule = dev.raven.core.partners.GroupSchedule(party = dev.raven.core.partners.PartyTime((0..6).toList(), 20)),
                party = System.currentTimeMillis().let { now -> (now - now % 86_400_000L + 2 * 86_400_000L + 20 * 3_600_000L).let { dev.raven.core.partners.WatchParty("g1", it, it, partLabel = "S2:E4") } },
            ),
        ))
    }

    /** Coming up: today's episode, the groups' sessions, two episodes of one day in one line; All shows adds the rest; OK opens the show. */
    @Test fun comingUp() {
        var opened: String? = null
        shoot("tv-coming-up", setup = { c -> comingUpGroup(c); c.refreshPartners() }, act = {
            check(focusedHasText("Shows you follow")) { "the first chip takes focus; focused: ${focusedNodes()}" }
            check(shows("Today") && shows("9:00\u202fPM · New season")) { "today's episode" }
            check(!shows("S4:E") && !shows("Episode title")) { "never which episode, nor its name" }
            check(!shows("Harbour Lights")) { "only followed shows at first" }
            press("right", "ok")
            check(shows("Harbour Lights") && shows("Tomorrow")) { "every show" }
            press("down", "ok")
            check(opened == "series-1") { "OK opens the show, not $opened" }
        }) { c -> dev.raven.tv.ui.home.ComingUpScreen(c, onOpenShow = { opened = it }, onOpenGroup = { _, _ -> }) }
    }

    /** The user's own row, with a title of their own beside its playlist's card: the playlist's name, what's due and when the next is on the cards. */
    @Test fun scheduledPlaylistsOnHome() {
        var opened: String? = null
        var played: String? = null
        fun card(id: String, n: Int, line: dev.raven.core.words.Words, waiting: Boolean) = dev.raven.core.model.MediaItem(id, "Episode $n", dev.raven.core.model.ItemKind.EPISODE,
            seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = n, playlistId = "reel-all~broadcast", playlistCard = true, playlistName = "Every reel",
            onSchedule = dev.raven.core.model.ScheduleNote(line, waiting))
        val next = dev.raven.core.words.words("broadcast_next", dev.raven.core.words.DayDate(System.currentTimeMillis() / 86_400_000L + 3, short = true))
        val soon = card("e4", 4, next, waiting = true)
        val rows = listOf(
            dev.raven.core.rows.MediaRow(dev.raven.core.rows.ContinueAndNext.KEY, dev.raven.core.rows.ContinueAndNext.TITLE,
                card("e2", 2, dev.raven.core.words.words("broadcast_due_tonight"), false).let { due -> listOf(due, due.copy(playlistId = null, playlistCard = false, playlistName = null, onSchedule = null), soon) },
                dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, showTitles = true)),
        )
        shoot("tv-scheduled-playlists-home", act = {
            check(shows("Every reel") && shows("Due tonight") && shows("Next: ")) { "the cards say which playlist, and when" }
            press("down"); settle(500); press("right", "right"); settle(300); compose.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.MediaPlay) }; settle(300)
            check(opened == "e4" && played == null) { "not out yet: Play opens it; opened $opened, played $played" }
        }) { c -> dev.raven.tv.ui.rows.RowsPage(rows, emptyMap(), c.server, onOpen = { opened = it.id }, onPlay = { played = it.id }, onSaveDisplay = { _, _ -> }) }
    }

    private fun comingUpMenu(name: String, style: dev.raven.core.pages.TvMenuStyle, act: () -> Unit) =
        shoot(name, setup = { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenu = style)) }, act = {
            act()
            waitFor { shows("The Night Reel") && shows("New season") }
            check(shows("The Night Reel") && shows("9:00\u202fPM · New season") && shows("9:00\u202fPM · 2 new episodes")) { "the week's lines; focused: ${focusedNodes()}" }
            check(!shows("S4:E") && !shows("Episode title")) { "never which episode, nor its name" }
            check(!shows("Harbour Lights")) { "only the shows followed" }
        }) { c -> WithMenu(c) {
            HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {})
        } }

    /** The menu's Coming up stop: how many things are on today in its line, and the week shown as focus reaches it, in every menu style. */
    @Test fun comingUpStop() = comingUpMenu("tv-coming-up-stop", dev.raven.core.pages.TvMenuStyle.OVERLAY) {
        press("menu"); settle(500); press("down"); settle(500)
        waitFor { focusedHasText("Coming up") && shows("1 today") }
        check(focusedHasText("Coming up")) { "on the stop: ${focusedNodes()}" }
        check(shows("1 today")) { "its line counts what's on today" }
    }

    @Test fun comingUpStopRail() = comingUpMenu("tv-coming-up-rail", dev.raven.core.pages.TvMenuStyle.LEFT) { press("menu"); settle(500); press("down"); settle(500) }

    /** On the dial it's Home's neighbour, wherever that is: found by trying each way. */
    @Test fun comingUpStopDial() = comingUpMenu("tv-coming-up-dial", dev.raven.core.pages.TvMenuStyle.RADIAL) {
        press("menu"); settle(500)
        for (way in listOf("down", "right", "left")) { if (!shows("1 today")) { press(way); settle(400) } }
    }

    @Test fun comingUpStopBar() = comingUpMenu("tv-coming-up-bar", dev.raven.core.pages.TvMenuStyle.TOP) { press("menu"); settle(500); press("right"); settle(500) }

    /** Coming up, month by month: the user's and a group's broadcast schedules on their days; OK on a day goes to its lines, and one opens the playlist there. */
    @Test fun comingUpByMonth() {
        var opened: String? = null
        val server = dev.raven.testing.PlaylistsServer().apply { starts = 0 }
        shoot("tv-coming-up-month", server = server, settleMs = 1_500, setup = { c -> c.refreshCompanionForTests(); c.playlists.follow("reel-all", server.thisYear) }, act = {
            check(shows("Night Reel S1:E1") && shows("Night Reel Complete")) { "in the four weeks" }
            press("right", "right", "right", "ok"); settle(1_000)
            press("down", "ok"); settle(1_000)
            // Next month: a title each week.
            check(shows("Night Reel S1:E")) { "what comes round next month" }
            press("down"); settle(300)
            press("ok"); settle(800)
            // Late in a month the show airing in a few days is in the next one too, before the playlist's first line.
            repeat(3) { if (!focusedHasText("Night Reel Complete")) { press("down"); settle(300) } }
            press("ok"); settle(300)
            check(opened?.startsWith("reel-all~broadcast reel") == true) { "a day's line opens the playlist there: $opened; focused: ${focusedNodes()}" }
        }) { c -> dev.raven.tv.ui.home.ComingUpScreen(c, onOpenShow = {}, onOpenGroup = { _, _ -> }, onOpenPlaylist = { id, at -> opened = "$id $at" }) }
    }

    /** Scheduled tasks: the Companion's first, each with its schedule; one opens its page. */
    @Test fun scheduledTasks() {
        var opened: String? = null
        shoot("tv-tasks", act = {
            check(focusedHasText("Check for unwanted tracks") && focusedHasText("Every day at 2:40\u202FAM")) { "the first task; focused: ${focusedNodes()}" }
            press("ok")
            check(opened == "t4") { "opens its page: $opened" }
        }) { c -> dev.raven.tv.ui.settings.ScheduledTasksScreen(c, onOpen = { opened = it }) }
    }

    /** Any task: run now, and a time added, changed and deleted with the remote; focus is never lost. */
    @Test fun scheduledTask() {
        lateinit var fake: dev.raven.testing.FakeServer
        fun times() = fake.serverTasks.first { it.id == "t3" }.triggers
        shoot("tv-task", setup = { c -> fake = c.server as dev.raven.testing.FakeServer }, act = {
            check(focusedHasText("Run now")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(fake.tasksStarted == listOf("t3") && focusedHasText("Run now")) { "started: ${fake.tasksStarted}; focused: ${focusedNodes()}" }
            press("down", "ok"); settle(500)
            check(focusedHasText("Every day")) { "the first kind; focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(shows("At an interval")) { "how often, beside its line: ${focusedNodes()}" }
            press("down", "ok"); settle(600)
            check(panelClosed() && focusedHasText("How often")) { "chosen, back on its line: ${focusedNodes()}" }
            press("down", "ok"); settle(500); press("down", "ok"); settle(600)
            check(shows("Mondays at 3:00\u202FAM")) { "says what it will be" }
            // The hour steps with ▶ and back with ◀.
            press("down", "ok"); settle(500); press("right"); settle(200)
            check(shows("Mondays at 4:00\u202FAM")) { "an hour later" }
            press("left"); settle(200)
            compose.onNode(androidx.compose.ui.test.hasText("Done") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(600)
            check(focusedHasText("Time (server time)")) { "back on its line: ${focusedNodes()}" }
            press("down"); settle(300)
            check(focusedHasText("Save")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(times() == listOf(dev.raven.core.admin.TaskTrigger(dev.raven.core.admin.TriggerKind.WEEKLY, 180, 1))) { "added: ${times()}" }
            check(shows("Mondays at 3:00\u202FAM") && focusedNodes().isNotEmpty()) { "focused: ${focusedNodes()}" }
        }) { c -> dev.raven.tv.ui.settings.ScheduledTaskScreen(c, "t3", onOpenTitle = {}) }
    }

    /** The check's page: a library and a language chosen with the remote, then run; each file opens its tracks. */
    @Test fun unwantedTracks() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("tv-unwanted-tracks", setup = { c -> fake = c.server as dev.raven.testing.FakeServer }, act = {
            check(focusedHasText("Run now") && shows("It does not change any files.")) { "focused: ${focusedNodes()}" }
            press("down", "down", "down")
            check(focusedHasText("Libraries")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(500); press("ok"); settle(300); press("back"); settle(800)
            check(focusedHasText("Libraries")) { "back on the line; focused: ${focusedNodes()}" }
            check(fake.unwantedTasks.libraries.size == 1 && !fake.unwantedTasks.allowed) { "a library: ${fake.unwantedTasks}; focused: ${focusedNodes()}" }
            press("down", "down")
            check(focusedHasText("Audio languages")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(focusedHasText("All languages")) { "the first that can change has focus; focused: ${focusedNodes()}" }
            press("down", "ok", "up", "up", "ok")
            check(focusedHasText("Original language") && !fake.unwantedRules.allAudio) { "a fixed one can be read, not changed; focused: ${focusedNodes()}" }
            press("up", "up", "ok"); settle(500)
            check(fake.unwantedRules.audio == listOf("jpn")) { "saved: ${fake.unwantedRules}" }
            press("up", "up", "up", "up", "up")
            check(focusedHasText("Run now")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(3_000)
            check(fake.tasksStarted == listOf("t4") && focusedHasText("Run now")) { "started: ${fake.tasksStarted}; focused: ${focusedNodes()}" }
            press("down", "down", "down", "down", "down", "down", "down", "down", "down", "down")
            check(focusedHasText("Silver Screen (2019)")) { "the file found; focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(shows("Not a language you keep")) { "each track says why" }
            press("ok")
        }) { c -> dev.raven.tv.ui.settings.ScheduledTaskScreen(c, "t4", onOpenTitle = {}) }
    }

    /** The removal's page: it says it changes files, can't run until allowed, and allowing asks first with Cancel focused. */
    @Test fun unwantedTracksRemoval() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("tv-unwanted-removal", setup = { c -> fake = c.server as dev.raven.testing.FakeServer }, act = {
            check(focusedHasText("Allow Raven to modify media files") && !shows("Run now")) { "off, and can't run; focused: ${focusedNodes()}" }
            check(shows("Permanently changes your video files") && shows("Modifies your media files")) { "says so" }
            press("ok"); settle(500)
            check(shows("Allow Raven to modify media files?") && focusedHasText("Cancel")) { "asks first; focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(!fake.unwantedTasks.allowed) { "Cancel leaves it off" }
        }) { c -> dev.raven.tv.ui.settings.ScheduledTaskScreen(c, "t5", onOpenTitle = {}) }
    }

    /** Offered only once files may be changed, and asked about first, with Cancel focused. */
    @Test fun unwantedTracksNewTitles() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("tv-unwanted-new-titles", setup = { c ->
            fake = c.server as dev.raven.testing.FakeServer
            fake.unwantedTasks = fake.unwantedTasks.copy(allowed = true, libraries = listOf("lib"))
        }, act = {
            press("down"); settle(300)
            check(focusedHasText("Remove unwanted tracks from new titles")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(shows("Remove unwanted tracks from new titles?") && focusedHasText("Cancel")) { "asks first; focused: ${focusedNodes()}" }
            press("right", "ok"); settle(500)
            check(fake.unwantedTasks.newTitles && focusedHasText("Remove unwanted tracks from new titles")) { "on; focused: ${focusedNodes()}" }
        }) { c -> dev.raven.tv.ui.settings.ScheduledTaskScreen(c, "t5", onOpenTitle = {}) }
    }

    @Test fun unwantedTracksAsk() = shoot("tv-unwanted-ask", act = { press("ok"); settle(500) }) { c -> dev.raven.tv.ui.settings.ScheduledTaskScreen(c, "t5", onOpenTitle = {}) }

    /** Allowed: running it now asks, with Cancel focused; then what changed, with Undo, and focus is never lost. */
    @Test fun unwantedTracksRemoved() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("tv-unwanted-removed", setup = { c ->
            fake = c.server as dev.raven.testing.FakeServer
            fake.unwantedTasks = fake.unwantedTasks.copy(allowed = true, libraries = listOf("lib"))
            fake.checkUnwanted()
        }, act = {
            press("up"); settle(300)
            check(focusedHasText("Run now")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(shows("Remove tracks from 1 file?") && focusedHasText("Cancel")) { "asks first; focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(fake.tasksStarted.isEmpty() && focusedHasText("Run now")) { "Cancel removes nothing; focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            press("right", "ok"); settle(3_000)
            check(fake.tasksStarted == listOf("t5") && focusedHasText("Run now")) { "started: ${fake.tasksStarted}; focused: ${focusedNodes()}" }
            press("down", "down", "down", "down")
            check(focusedHasText("Files changed: 1")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(shows("Self-test passed") && shows("Files left as they were") && shows("It is being played.")) { "why one was left" }
            press("right", "ok"); settle(500)
            check(shows("Delete the removed tracks?") && focusedHasText("Cancel")) { "asks first; focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(fake.unwantedRemovals.keptBytes > 0 && focusedHasText("Close")) { "Cancel deletes nothing; focused: ${focusedNodes()}" }
            press("down", "down")
            check(focusedHasText("Silver Screen (2019)") && shows("Undo")) { "the file changed; focused: ${focusedNodes()}" }
            press("ok"); settle(500)
            check(fake.unwantedRemovals.changed.single().state == "undone") { "put back" }
            press("up", "up", "ok"); settle(500)
            check(focusedHasText("Files changed: 1")) { "back on the line that opens it; focused: ${focusedNodes()}" }
        }) { c -> dev.raven.tv.ui.settings.ScheduledTaskScreen(c, "t5", onOpenTitle = {}) }
    }

    @Test fun unwantedTracksSeason() = shoot("tv-unwanted-season", act = { press("down", "ok") }) { c ->
        dev.raven.tv.ui.settings.UnwantedTracksPreview(c, dev.raven.core.model.MediaItem("season-1", "Season 2", dev.raven.core.model.ItemKind.SEASON)) {}
    }

    /** A track that goes stays readable while it's focused; its own name isn't repeated beside its mark, and its language is named. */
    @Test fun unwantedTracksPreview() = shoot("tv-unwanted-preview", act = {
        press("down", "down", "down", "down", "down")
        check(focusedHasText("Czech · PGS")) { "the last track: ${focusedNodes()}" }
        compose.onNodeWithText("English · PGS · SDH").assertExists()
    }) { c ->
        dev.raven.tv.ui.settings.UnwantedTracksPreview(c, dev.raven.core.model.MediaItem("m2", "Silver Screen", dev.raven.core.model.ItemKind.MOVIE)) {}
    }

    /** Free up space: what could go, biggest first; Delete asks with Cancel focused, then the title leaves the list and focus is kept. */
    @Test fun freeSpace() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("tv-free-space", setup = { c ->
            fake = c.server as dev.raven.testing.FakeServer
            fake.companionFeatures += dev.raven.core.admin.SpaceOverview.FEATURE
            c.refreshCompanionForTests()
        }, act = {
            check(shows("The Night Reel (2015)") && shows("412.0 GB")) { "the biggest title" }
            check(focusedHasText("All libraries")) { "the first filter takes focus; focused: ${focusedNodes()}" }
            press("down", "down", "right", "ok")
            check(shows("Delete The Night Reel (2015)?")) { "asks first; focused: ${focusedNodes()}" }
            check(focusedHasText("Cancel")) { "Cancel has focus; focused: ${focusedNodes()}" }
            press("ok")
            check(fake.deletedForSpace.isEmpty() && !shows("cannot be undone")) { "a second OK only closes it" }
            press("ok", "right", "ok")
            check(fake.deletedForSpace == listOf("series-1")) { "deleted: ${fake.deletedForSpace}; focused: ${focusedNodes()}" }
            check(!shows("Show · 62 files")) { "gone from the list" }
            check(focusedHasText("Silver Screen (2019)")) { "the next title has focus; focused: ${focusedNodes()}" }
        }) { c -> dev.raven.tv.ui.settings.FreeSpaceScreen(c, onOpen = {}) }
    }

    /** Server stats: ◀ ▶ on the bars reads each one's time; the most watched by people; OK opens a title. */
    @Test fun serverStats() {
        var opened: String? = null
        shoot("tv-server-stats", setup = { c ->
            (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.stats.ServerStats.FEATURE
            c.refreshCompanionForTests()
        }, act = {
            check(focusedHasText("7 days")) { "the first period takes focus; focused: ${focusedNodes()}" }
        }) { c -> dev.raven.tv.ui.settings.ServerStatsScreen(c, onOpen = { opened = it }, onFreeSpace = {}) }
        fun said() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().single().config[androidx.compose.ui.semantics.SemanticsProperties.Text].map { it.text }
        press("down")
        check(focusedHasText("Time watched")) { "the bars; focused: ${focusedNodes()}" }
        val before = said()
        press("left")
        check(focusedHasText("Time watched") && said() != before) { "another bar's time: $before, ${said()}" }
        press("down")
        check(focusedHasText("Busiest hour")) { "the week; focused: ${focusedNodes()}" }
        press("down", "right", "ok")
        check(focusedHasText("By people")) { "the order; focused: ${focusedNodes()}" }
        press("down", "ok")
        check(opened == "m2") { "the most people's title is first and opens: $opened" }
    }

    private suspend fun libraryUse(c: dev.raven.android.AppContainer) {
        (c.server as dev.raven.testing.FakeServer).companionFeatures += setOf(dev.raven.core.stats.ServerStats.FEATURE, dev.raven.core.stats.LibraryUse.FEATURE, dev.raven.core.admin.SpaceOverview.FEATURE)
        c.refreshCompanionForTests()
    }

    /** Library use: its chip keeps focus as the page changes; every line can be read; Free up space and a show open. */
    @Test fun libraryUse() {
        var opened: String? = null
        var space = 0
        shoot("tv-library-use", setup = ::libraryUse, act = {
            check(focusedHasText("Viewing")) { "the first part takes focus; focused: ${focusedNodes()}" }
            press("right", "ok")
            check(focusedHasText("Library use")) { "the part chosen keeps focus; focused: ${focusedNodes()}" }
        }) { c -> dev.raven.tv.ui.settings.ServerStatsScreen(c, onOpen = { opened = it }, onFreeSpace = { space++ }) }
        press("down")
        check(focusedHasText("Films")) { "the first library; focused: ${focusedNodes()}" }
        press("down", "down", "ok")
        check(space == 1) { "Free up space opens; focused: ${focusedNodes()}" }
        press("down", "down", "down")
        check(focusedHasText("Least watched")) { "the genres' order; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("Western")) { "the least watched genre; focused: ${focusedNodes()}" }
        press("down", "down", "down", "down", "ok")
        check(opened == "series-1") { "a show opens: $opened; focused: ${focusedNodes()}" }
    }

    private suspend fun playbackStats(c: dev.raven.android.AppContainer) {
        (c.server as dev.raven.testing.FakeServer).companionFeatures += setOf(dev.raven.core.stats.ServerStats.FEATURE, dev.raven.core.stats.PlaybackStats.FEATURE)
        c.refreshCompanionForTests()
    }

    /** Server stats' playback: the periods are its too, and every line can be reached. */
    @Test fun playbackStats() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("tv-playback-stats", setup = { c -> playbackStats(c); fake = c.server as dev.raven.testing.FakeServer }, act = {
            press("right", "ok")
            check(focusedHasText("Playback")) { "Library use isn't offered without its feature; focused: ${focusedNodes()}" }
        }) { c -> dev.raven.tv.ui.settings.ServerStatsScreen(c, onOpen = {}, onFreeSpace = {}) }
        press("down", "ok")
        check(fake.playbackStatsAsked != 0) { "another period asks again" }
        press("down")
        check(focusedHasText("How everything played")) { "the whole; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("The audio format is not supported")) { "the reasons; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("Raven")) { "the apps; focused: ${focusedNodes()}" }
        press(*Array(8) { "down" })
        check(focusedHasText("Recorded by Raven Companion")) { "the note; focused: ${focusedNodes()}" }
    }

    /** Server stats' playback further down: the reasons, apps and formats. */
    @Test fun playbackStatsBelow() = shoot("tv-playback-stats-below", setup = { playbackStats(it) }, act = {
        press("right", "ok", *Array(6) { "down" })
    }) { c -> dev.raven.tv.ui.settings.ServerStatsScreen(c, onOpen = {}, onFreeSpace = {}) }

    /** Library use further down: new additions, genres and the shows people stopped watching. */
    @Test fun libraryUseBelow() = shoot("tv-library-use-below", setup = ::libraryUse, act = {
        press("right", "ok", *Array(11) { "down" })
    }) { c -> dev.raven.tv.ui.settings.ServerStatsScreen(c, onOpen = {}, onFreeSpace = {}) }

    /** Server stats further down: the week by the hour and the most watched. */
    @Test fun serverStatsBelow() = shoot("tv-server-stats-below", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.stats.ServerStats.FEATURE
        c.refreshCompanionForTests()
    }, act = { press("down", "down", "down", "down") }) { c -> dev.raven.tv.ui.settings.ServerStatsScreen(c, onOpen = {}, onFreeSpace = {}) }

    /** Watched at least once: what nobody ever watched goes; pressed again it comes back. */
    @Test fun freeSpaceWatchedOnce() = shoot("tv-free-space-watched", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.admin.SpaceOverview.FEATURE
        c.refreshCompanionForTests()
    }, act = {
        press("down")
        repeat(5) { if (!focusedHasText("Watched at least once")) press("right") }
        check(focusedHasText("Watched at least once")) { "the filter is reached; focused: ${focusedNodes()}" }
        press("ok")
        check(shows("The Night Reel (2015)") && !shows("Silver Screen")) { "only what was watched" }
        press("ok")
        check(shows("Silver Screen")) { "everything again" }
        press("ok")
    }) { c -> dev.raven.tv.ui.settings.FreeSpaceScreen(c, onOpen = {}) }

    /** Skip marks: each library's intros, recaps and credits, then the shows missing most first. */
    @Test fun skipMarks() = shoot("tv-skip-marks", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf(dev.raven.core.companion.SkipMarks.FEATURE, dev.raven.core.companion.SkipMarks.LIBRARIES_FEATURE)
        c.refreshCompanionForTests()
    }) { c -> dev.raven.tv.ui.settings.SkipMarksScreen(c, onOpen = {}) }

    // ---- Ways of watching ----

    private val anime = dev.raven.core.model.MediaItem("m1", "Harbour Lights", dev.raven.core.model.ItemKind.MOVIE, originalLanguage = "ja")

    private fun ways(c: AppContainer) {
        val fake = c.server as dev.raven.testing.FakeServer
        fake.companionFeatures += dev.raven.core.playback.TrackKinds.FEATURE
        fake.originalLanguages = mapOf("m1" to "ja")
    }

    /** A details page in [style] (core `details/DetailsLooks`), focus on Resume as the page opens. */
    private fun lookShot(name: String, style: dev.raven.core.details.DetailsStyle, id: String = "m1", act: () -> Unit = {}) =
        shoot(name, setup = { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(detailsStyle = style)) }, act = act) { c ->
            dev.raven.tv.ui.details.DetailsScreen(c.server, id, null, onPlay = { _, _ -> }, onOpen = {}, trackSetup = { c.trackSetup(it) })
        }

    @Test fun detailsLookPoster() = lookShot("tv-details-look-poster", dev.raven.core.details.DetailsLook.POSTER.style)
    @Test fun detailsLookMoments() = lookShot("tv-details-look-moments", dev.raven.core.details.DetailsLook.MOMENTS.style)
    @Test fun detailsLookCredits() = lookShot("tv-details-look-credits", dev.raven.core.details.DetailsLook.CREDITS.style)
    @Test fun detailsLookClassic() = lookShot("tv-details-look-classic", dev.raven.core.details.DetailsLook.CLASSIC.style)

    /** Mixed: the letterbox and billing block with Moments' frame and filmstrip and the poster's rings. */
    @Test fun detailsLookMixed() = lookShot(
        "tv-details-look-mixed",
        dev.raven.core.details.DetailsLook.CREDITS.style.copy(resume = dev.raven.core.details.ResumeStyle.FRAME)
            .toggled(dev.raven.core.details.DetailsTouch.RINGS).toggled(dev.raven.core.details.DetailsTouch.FILMSTRIP),
    )

    /** Moments, down in its filmstrip: the chapter Resume starts in marked, those before it dimmed. */
    @Test fun detailsLookFilmstrip() = lookShot("tv-details-look-filmstrip", dev.raven.core.details.DetailsLook.MOMENTS.style, act = { press("down", "down") })

    /**
     * A details look's Audio button: its tracks open beside it (an `AnchoredPanel` under the button, the page
     * still in view around it), not in the side panel; OK on one picks it and the button says so.
     */
    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    @Test fun detailsLookAudioBesideItsButton() = lookShot("tv-details-look-audio", dev.raven.core.details.DetailsLook.POSTER.style, act = {
        settle(600)
        chooseExact("Audio")
        check(compose.onAllNodes(androidx.compose.ui.test.isDialog()).fetchSemanticsNodes().isNotEmpty()) { "Audio's tracks open" }
        com.github.takahirom.roborazzi.captureScreenRoboImage("build/outputs/roborazzi/tv-details-look-audio-open.png")
    })

    /** A details look's More: its list opens beside the button, the page in view around it. */
    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    @Test fun detailsLookMoreBesideItsButton() = lookShot("tv-details-look-more", dev.raven.core.details.DetailsLook.POSTER.style, act = {
        settle(600)
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasContentDescription("More")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(600)
        compose.onAllNodesWithText("How it plays").onFirst().assertExists()
        com.github.takahirom.roborazzi.captureScreenRoboImage("build/outputs/roborazzi/tv-details-look-more-open.png")
    })

    /**
     * The worst artwork for the buttons: bright, high-contrast stripes behind Moments (whose buttons sit on the
     * artwork itself). The round buttons and Audio and Subtitles are filled with dark glass, so they still read.
     */
    @Test fun detailsLookOnBusyArt() = busyLook("tv-details-look-busy-art", dev.raven.core.details.DetailsLook.MOMENTS.style)
    @Test fun detailsLookSteadyOnBusyArt() = busyLook("tv-details-look-steady-busy-art", dev.raven.core.details.DetailsLook.STEADY.style)

    private fun busyArt(): String {
        val busy = java.io.File.createTempFile("busy-backdrop", ".png").apply { deleteOnExit() }
        val img = java.awt.image.BufferedImage(1920, 1080, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 1080) for (x in 0 until 1920) {
            val stripe = ((x + y) / 40) % 3
            img.setRGB(x, y, when (stripe) { 0 -> 0xFFFFFF; 1 -> 0xFFD54F; else -> 0x4FC3F7 })
        }
        javax.imageio.ImageIO.write(img, "png", busy)
        return busy.path
    }

    private fun busyLook(name: String, style: dev.raven.core.details.DetailsStyle, act: () -> Unit = {}) {
        val busy = busyArt()
        shoot(name, setup = { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(detailsStyle = style)) }, act = act) { c ->
            val server = androidx.compose.runtime.remember {
                object : dev.raven.core.MediaServer by c.server {
                    override fun backdropUrl(item: MediaItem): String? = busy
                    override fun backdropUrls(item: MediaItem) = listOf(busy)
                }
            }
            dev.raven.tv.ui.details.DetailsScreen(server, "m2", null, onPlay = { _, _ -> }, onOpen = {}, trackSetup = { c.trackSetup(it) })
        }
    }

    /** A film not started: Play alone (no time left, no progress), in each look. */
    @Test fun detailsLookPosterNotStarted() = lookShot("tv-details-look-poster-new", dev.raven.core.details.DetailsLook.POSTER.style, id = "m2")
    @Test fun detailsLookMomentsNotStarted() = lookShot("tv-details-look-moments-new", dev.raven.core.details.DetailsLook.MOMENTS.style, id = "m2")
    @Test fun detailsLookCreditsNotStarted() = lookShot("tv-details-look-credits-new", dev.raven.core.details.DetailsLook.CREDITS.style, id = "m2")

    /** Full frame, once a button is pressed: the artwork across the screen, the words and buttons along its bottom. */
    @Test fun detailsLookFullFrame() {
        lookShot("tv-details-look-full-frame", dev.raven.core.details.DetailsLook.FULL_FRAME.style, act = { press("up") })
        // The ratings and genres in the facts line; every button with its name inside it.
        compose.onAllNodesWithText("Critics").assertCountEquals(0)
        compose.onAllNodesWithText("Drama, Mystery", substring = true).onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("From start")).onFirst().assertExists()
        compose.onAllNodesWithText("Audio").onFirst().assertExists()
        compose.onAllNodesWithText("Press any button for details").assertCountEquals(0)
    }
    @Test fun detailsLookFullFrameShow() = lookShot("tv-details-look-full-frame-show", dev.raven.core.details.DetailsLook.FULL_FRAME.style, id = "series-1", act = { press("up") })

    // ---- Steady: the words in one place on Home and the film page ----

    private val steadyHome = dev.raven.core.pages.DisplayPrefs(
        tvArrangement = dev.raven.core.pages.PageArrangement.STEADY, tvFocusStyle = dev.raven.core.pages.FocusStyle.OUTLINE,
        detailsStyle = dev.raven.core.details.DetailsLook.STEADY.style,
    )

    private fun steadyRows(name: String, prefs: dev.raven.core.pages.DisplayPrefs = steadyHome, act: () -> Unit = {}, art: String? = null) =
        shoot(name, { c -> c.displaySettings.savePrefs("user-1", prefs) }, act = act) { c ->
            val server = androidx.compose.runtime.remember {
                object : dev.raven.core.MediaServer by c.server {
                    override fun backdropUrl(item: MediaItem): String? = art ?: c.server.backdropUrl(item)
                    override fun backdropUrls(item: MediaItem) = listOfNotNull(backdropUrl(item))
                }
            }
            WithMenu(c) { HomeScreen(server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
        }

    /** Every other layout over the brightest, busiest artwork: the words must read. */
    private fun brightHome(name: String, arrangement: dev.raven.core.pages.PageArrangement, corner: dev.raven.core.pages.CaptionCorner, change: (dev.raven.core.pages.DisplayPrefs) -> dev.raven.core.pages.DisplayPrefs = { it }) =
        steadyRows("tv-bright-$name", change(dev.raven.core.pages.DisplayPrefs(tvArrangement = arrangement, tvCaptionCorner = corner)), art = busyArt())
    @Test fun brightFullArt() = brightHome("full-art", dev.raven.core.pages.PageArrangement.FULL_ART, dev.raven.core.pages.CaptionCorner.BOTTOM_LEFT)
    @Test fun brightFullArtTop() = brightHome("full-art-top", dev.raven.core.pages.PageArrangement.FULL_ART, dev.raven.core.pages.CaptionCorner.TOP_RIGHT)
    /** Full art over the brightest picture with the watchlists' names, chosen and focused: only the words are shaded, never the sky across from them. */
    @Test fun brightFullArtNames() = shoot("tv-bright-full-art-names", setup = { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvCaptionCorner = dev.raven.core.pages.CaptionCorner.TOP_LEFT)); twoWatchlists(c)
    }, act = {
        settleUntil("the list shown is named") { shows("SATURDAY MORNINGS") }
        press("up")
        settleUntil("the names are there") { shows("Saturday mornings") && shows("Evenings") }
    }) { c ->
        val art = androidx.compose.runtime.remember { busyArt() }
        val server = androidx.compose.runtime.remember { object : dev.raven.core.MediaServer by c.server { override fun backdropUrl(item: MediaItem): String? = art } }
        WithMenu(c) { dev.raven.tv.ui.watchlists.ProvideWatchlistNames(c, onOpen = {}, onOpenTitle = {}, onManage = {}) { HomeScreen(server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }
    }
    @Test fun brightFullArtCentre() = brightHome("full-art-centre", dev.raven.core.pages.PageArrangement.FULL_ART, dev.raven.core.pages.CaptionCorner.BOTTOM_CENTRE)
    @Test fun brightRows() = brightHome("rows", dev.raven.core.pages.PageArrangement.ROWS, dev.raven.core.pages.CaptionCorner.BOTTOM_LEFT)
    @Test fun brightRowsTop() = brightHome("rows-top", dev.raven.core.pages.PageArrangement.ROWS, dev.raven.core.pages.CaptionCorner.TOP_LEFT)
    @Test fun brightRowsSide() = brightHome("rows-side", dev.raven.core.pages.PageArrangement.ROWS, dev.raven.core.pages.CaptionCorner.BOTTOM_LEFT) { it.copy(tvRowPlace = dev.raven.core.pages.RowPlace.RIGHT) }
    @Test fun brightStacked() = brightHome("stacked", dev.raven.core.pages.PageArrangement.STACKED, dev.raven.core.pages.CaptionCorner.TOP_LEFT)
    @Test fun brightDetailsClassic() = busyLook("tv-bright-details-classic", dev.raven.core.details.DetailsLook.CLASSIC.style)
    @Test fun brightDetailsPoster() = busyLook("tv-bright-details-poster", dev.raven.core.details.DetailsLook.POSTER.style)
    @Test fun brightDetailsCredits() = busyLook("tv-bright-details-credits", dev.raven.core.details.DetailsLook.CREDITS.style)
    @Test fun brightDetailsFullFrame() = busyLook("tv-bright-details-full-frame", dev.raven.core.details.DetailsLook.FULL_FRAME.style, act = { press("down"); settle(1_200) })

    private fun topOf(words: String) = with(compose.density) { compose.onAllNodesWithText(words).onFirst().fetchSemanticsNode().boundsInRoot.top.toDp().value }

    /** Steady Home, and a row down: the title exactly where it was, whichever row is in use. */
    @Test fun homeSteady() {
        var first = 0f
        steadyRows("tv-home-steady", act = { first = topOf(steadyTitle()) })
        press("down")
        settle(1_000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-home-steady-next.png")
        val second = topOf(steadyTitle())
        check(first in 238f..243f) { "the title is at $first" }
        check(kotlin.math.abs(first - second) < 1f) { "the title moved from $first to $second" }
    }

    /** The focused title's words: the biggest text on the page. */
    private fun steadyTitle(): String = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("text") { androidx.compose.ui.semantics.SemanticsProperties.Text in it.config })
        .fetchSemanticsNodes().filter { it.boundsInRoot.height > 0 && it.boundsInRoot.top > 0 }.maxBy { n ->
            val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { null }?.action?.invoke(out)
            out.firstOrNull()?.layoutInput?.style?.fontSize?.value ?: 0f
        }.config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text

    /** The words on the right: everything the other way round. */
    @Test fun homeSteadyRight() = steadyRows("tv-home-steady-right", steadyHome.copy(tvCaptionCorner = dev.raven.core.pages.CaptionCorner.BOTTOM_RIGHT))

    /** Bright, busy artwork: the words are on the page's own ground. */
    @Test fun homeSteadyBright() = steadyRows("tv-home-steady-bright", art = busyArt())

    /** A corner the frame has no room for: rows one at a time, the caption keeping to it. */
    @Test fun homeSteadyTopCorner() = steadyRows("tv-home-steady-top-corner", steadyHome.copy(tvCaptionCorner = dev.raven.core.pages.CaptionCorner.TOP_RIGHT))

    /** Easy mode's bigger text still fits the frame. */
    @Test fun homeSteadyEasy() = steadyRows("tv-home-steady-easy", steadyHome.withEasyMode(true))

    @Test fun detailsLookSteady() {
        lookShot("tv-details-look-steady", dev.raven.core.details.DetailsLook.STEADY.style)
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("From start")).onFirst().assertExists()
        // The title where a Steady Home has it.
        // (the words' start, its line over the title, and a gap).
        val top = topOf(steadyTitle())
        check(top in 238f..243f) { "the title is at $top" }
        val next = topOf("Cast & crew")
        check(next < 510f) { "the next section's heading is cut off at $next" }
    }
    @Test fun detailsLookSteadyShow() = lookShot("tv-details-look-steady-show", dev.raven.core.details.DetailsLook.STEADY.style, id = "series-1")
    @Test fun detailsLookSteadyDrenched() = lookShot("tv-details-look-steady-drenched", dev.raven.core.details.DetailsLook.STEADY.style.toggled(dev.raven.core.details.DetailsTouch.DRENCH), id = "m2")

    /** An unwatched episode with Hide spoilers on: its show's artwork, "Episode 4", and the description held back until asked for. */
    @Test fun detailsLookFullFrameSpoilerEpisode() {
        shoot("tv-details-look-full-frame-spoiler", setup = { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.FULL_FRAME.style, hideSpoilers = true, overview = true))
        }, act = { press("up") }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "s2e4", null, onPlay = { _, _ -> }, onOpen = {}, trackSetup = { c.trackSetup(it) }) }
        compose.onAllNodesWithText("Episode title 4", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Something flickers", substring = true).assertCountEquals(0)
        chooseExact("Description hidden")
        compose.onAllNodesWithText("Something flickers", substring = true).onFirst().assertExists()
    }

    /** Artwork first: the page opens on its artwork alone; a press only fades the rest in, and left alone it rests again. */
    @Test fun detailsLookFullFrameResting() {
        var played = 0
        shoot(
            "tv-details-look-full-frame-resting",
            setup = { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.FULL_FRAME.style)) },
        ) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "m1", null, onPlay = { _, _ -> played++ }, onOpen = {}, trackSetup = { c.trackSetup(it) }) }
        compose.onAllNodesWithText("Press any button for details").onFirst().assertExists()
        press("ok")
        settle(600)
        check(played == 0) { "the press that brought the page in also played" }
        compose.onAllNodesWithText("Press any button for details").assertCountEquals(0)
        settle(dev.raven.tv.ui.details.IdleFadeMs + 2_000)
        compose.onAllNodesWithText("Press any button for details").onFirst().assertExists()
        press("ok")
        settle(600)
        press("ok")
        settle(400)
        check(played == 1) { "Resume didn't play once the page was in" }
    }

    /** A show's page and an episode's in a look. */
    @Test fun detailsLookShow() = lookShot("tv-details-look-show", dev.raven.core.details.DetailsLook.MOMENTS.style, id = "series-1")
    @Test fun detailsLookEpisode() = lookShot("tv-details-look-episode", dev.raven.core.details.DetailsLook.POSTER.style, id = "s1e2")

    /** Artwork with the serif title and the title's colour: an episode's page and a film part-way through, with everything Play starts with. */
    private fun artworkSerif(name: String, id: String, act: () -> Unit = {}) = shoot(name, setup = { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsStyle(
            top = dev.raven.core.details.DetailsTop.ARTWORK, touches = setOf(dev.raven.core.details.DetailsTouch.DRENCH),
        )))
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads")
        c.refreshCompanionForTests()
    }, act = act) { c ->
        dev.raven.tv.ui.details.DetailsScreen(c.server, id, null, onPlay = { _, _ -> }, onOpen = {}, trackSetup = { c.trackSetup(it) }, chat = c.detailsChat("g1"))
    }
    @Test fun detailsArtworkEpisode() {
        artworkSerif("tv-details-artwork-episode", "s1e2")
        startsWithUnderTheButtons("Play")
        // The name starts where the words under it do, both arrows after it.
        fun box(m: androidx.compose.ui.test.SemanticsMatcher) = compose.onAllNodes(m).onFirst().fetchSemanticsNode().boundsInRoot
        val title = box(androidx.compose.ui.test.hasText("Episode title 2"))
        val previous = box(androidx.compose.ui.test.hasContentDescription("Previous episode: S1:E1"))
        val next = box(androidx.compose.ui.test.hasContentDescription("Next episode: S1:E3"))
        check(kotlin.math.abs(title.left - box(androidx.compose.ui.test.hasText("Directed by", substring = true)).left) < 3f) { "the title starts at ${title.left}" }
        check(title.right < previous.left && previous.right < next.left) { "title to ${title.right}, previous from ${previous.left}, next from ${next.left}" }
    }
    @Test fun detailsArtworkFilm() {
        artworkSerif("tv-details-artwork-film", "m1")
        startsWithUnderTheButtons("Resume")
        compose.onAllNodesWithText("★ 7.8", substring = true).onFirst().assertExists()
    }

    // ---- Side panel: the words and buttons in a panel, the whole artwork beside it ----

    /** With everything Play starts with. */
    private fun sidePanel(name: String, id: String, season: String? = null, prefs: (dev.raven.core.pages.DisplayPrefs) -> dev.raven.core.pages.DisplayPrefs = { it }, opened: (String) -> Unit = {}, act: () -> Unit = {}) = shoot(name, setup = { c ->
        c.displaySettings.savePrefs("user-1", prefs(dev.raven.core.pages.DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.SIDE_PANEL.style)))
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads")
        c.refreshCompanionForTests()
    }, act = act) { c ->
        dev.raven.tv.ui.details.DetailsScreen(c.server, id, season, onPlay = { _, _ -> }, onOpen = { opened(it.id) }, trackSetup = { c.trackSetup(it) }, chat = c.detailsChat("g1"))
    }
    private fun boxOf(m: androidx.compose.ui.test.SemanticsMatcher) = compose.onAllNodes(m).onFirst().fetchSemanticsNode().boundsInRoot
    private fun focusedBox() = boxOf(androidx.compose.ui.test.isFocused())
    private val panelEdge get() = with(compose.density) { 340.dp.toPx() }

    /** Play focused; Right goes to this episode, Left comes back to Play, and OK on another episode opens it. */
    @Test fun detailsLookSidePanelEpisode() {
        var opened = ""
        sidePanel("tv-details-look-side-panel-episode", "s1e2", opened = { opened = it })
        val play = focusedBox()
        val chat = boxOf(androidx.compose.ui.test.hasText("Chat"))
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        check(play.right < panelEdge && chat.bottom < screen.bottom) { "Play at $play, Chat at $chat" }
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Next episode", substring = true)).assertCountEquals(0)
        press("right")
        settle(600)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-details-look-side-panel-episode-row.png")
        val card = focusedBox()
        check(card.left > panelEdge && card.bottom < screen.bottom) { "Right went to $card" }
        press("left")
        settle(400)
        if (focusedBox().left > panelEdge) { press("left"); settle(400) }
        check(focusedBox() == play) { "Left went to ${focusedBox()}, not Play at $play" }
        // Back in the row where it was left (the first episode), then along to the third.
        repeat(3) { press("right"); settle(400) }
        press("ok"); settle(400)
        check(opened == "s1e3") { "opened $opened" }
    }

    /** A row's choices open to the panel's right, level with it, its buttons still in view. */
    @Test fun detailsLookSidePanelSubtitles() = sidePanel("tv-details-look-side-panel-subtitles", "s1e2", act = { repeat(3) { press("down") }; press("ok"); settle(600) })
    @Test fun detailsLookSidePanelMore() = sidePanel("tv-details-look-side-panel-more", "m1", act = {
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("More")).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(600)
    })

    /** A long name, a long description and everything Play starts with: the words give way, every button stays on the screen. */
    @Test fun detailsLookSidePanelLong() {
        shoot("tv-details-look-side-panel-long", setup = { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.SIDE_PANEL.style))
            (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads")
            c.refreshCompanionForTests()
        }) { c ->
            val server = androidx.compose.runtime.remember {
                object : dev.raven.core.MediaServer by c.server {
                    override suspend fun getItem(itemId: String) = c.server.getItem(itemId).copy(name = "The Projectionist's Unfinished Apprentice", overview = "A projectionist discovers a reel that shouldn't exist, and the more of it is shown the less the town around the cinema agrees on what happened there. ".repeat(3))
                }
            }
            dev.raven.tv.ui.details.DetailsScreen(server, "s1e2", null, onPlay = { _, _ -> }, onOpen = {}, trackSetup = { c.trackSetup(it) }, chat = c.detailsChat("g1"))
        }
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val chat = boxOf(androidx.compose.ui.test.hasText("Chat"))
        val title = boxOf(androidx.compose.ui.test.hasText("The Projectionist", substring = true))
        check(chat.bottom < screen.bottom && title.top > 0f) { "the title at $title, Chat at $chat" }
    }

    @Test fun detailsLookSidePanelFilm() {
        sidePanel("tv-details-look-side-panel-film", "m1")
        // Down past the cast to the rest of the page, the panel staying where it is.
        val title = boxOf(androidx.compose.ui.test.hasText("Resume"))
        press("right"); settle(400)
        check(focusedBox().left > panelEdge) { "Right stayed in the panel" }
        press("down"); settle(800)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-details-look-side-panel-film-down.png")
        check(focusedBox().left > panelEdge) { "Down left the rows" }
        check(boxOf(androidx.compose.ui.test.hasText("Resume")).top == title.top) { "the panel moved" }
    }
    @Test fun detailsLookSidePanelShow() = sidePanel("tv-details-look-side-panel-show", "series-1")
    @Test fun detailsLookSidePanelSeason() = sidePanel("tv-details-look-side-panel-season", "series-1", season = "season-2")
    @Test fun detailsLookSidePanelPlain() = sidePanel("tv-details-look-side-panel-plain", "m2", prefs = { it.copy(detailsStyle = it.detailsStyle.copy(title = dev.raven.core.details.DetailsTitleStyle.BILLING, resume = dev.raven.core.details.ResumeStyle.FRAME, touches = emptySet())) })
    /** Entered from a watch group: the pill and Open group fit the panel, the group's mark is one of the marks, and everything stays on the screen. */
    @Test fun detailsLookSidePanelGroup() {
        shoot("tv-details-look-side-panel-group", setup = { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.SIDE_PANEL.style))
            (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads")
            c.refreshCompanionForTests()
        }, act = { settle(600) }) { c ->
            dev.raven.tv.ui.partners.ProvideGroupMarks(c, "g1", onSwitch = {}, onOpenGroup = { _, _ -> }) {
                dev.raven.tv.ui.details.DetailsScreen(c.server, "s1e2", null, onPlay = { _, _ -> }, onOpen = {}, trackSetup = { c.trackSetup(it) }, chat = c.detailsChat("g1"))
            }
        }
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        check(boxOf(androidx.compose.ui.test.hasText("Chat")).bottom < screen.bottom) { "Chat is off the screen" }
        compose.onAllNodesWithText("▾", substring = true).onFirst().assertExists()
    }
    @Test fun detailsLookSidePanelEasy() = sidePanel("tv-details-look-side-panel-easy", "s1e2", prefs = { it.withEasyMode(true) })
    @Test fun detailsLookSidePanelSpoiler() {
        sidePanel("tv-details-look-side-panel-spoiler", "s2e4", prefs = { it.copy(hideSpoilers = true) })
        compose.onAllNodesWithText("Episode title 4", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Something flickers", substring = true).assertCountEquals(0)
    }

    /** Every button the same height and clear of its neighbour, Play focused; Audio on a line of its own under them, its words starting where Play does. */
    private fun startsWithUnderTheButtons(main: String) {
        fun of(m: androidx.compose.ui.test.SemanticsMatcher) = compose.onAllNodes(m and androidx.compose.ui.test.hasClickAction()).onFirst().fetchSemanticsNode()
        val play = of(androidx.compose.ui.test.hasText(main))
        val more = of(androidx.compose.ui.test.hasContentDescription("More"))
        check(play.size.height == more.size.height) { "Play is ${play.size.height} high, More ${more.size.height}" }
        val next = compose.onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes()
            .filter { it.id != play.id && it.boundsInRoot.center.y in play.boundsInRoot.top..play.boundsInRoot.bottom && it.boundsInRoot.left > play.boundsInRoot.center.x }.minOf { it.boundsInRoot.left }
        check(next - play.boundsInRoot.right >= 8f) { "Play, focused, is ${next - play.boundsInRoot.right}px from the next button" }
        val audio = compose.onAllNodesWithText("Audio", useUnmergedTree = true).onFirst().fetchSemanticsNode()
        check(audio.boundsInRoot.top >= more.boundsInRoot.bottom) { "Audio is beside the buttons, over the artwork" }
        val facts = compose.onAllNodesWithText("Directed by", substring = true).onFirst().fetchSemanticsNode()
        check(kotlin.math.abs(audio.boundsInRoot.left - facts.boundsInRoot.left) < 3f) { "Audio starts at ${audio.boundsInRoot.left}, the words at ${facts.boundsInRoot.left}" }
    }

    /** A Japanese original's page: the line under the title says the audio and subtitles Play starts with. */
    @Test fun detailsTrackLine() = shoot("tv-details-track-line", setup = { c -> ways(c); c.refreshCompanionForTests() }) { c ->
        dev.raven.tv.ui.details.DetailsScreen(
            c.server, "m1", null, onPlay = { _, _ -> }, onOpen = {},
            trackSetup = { c.trackSetup(it) }, pickTrack = { item, setup, kind, index -> c.pickTrack(item, setup, kind, index) },
        )
    }

    /** A film's Mix panel, focused: four figures, what they mean, and the loudness chart (OK shows the body). */
    @Test fun detailsMix() = shoot("tv-details-mix", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).mixReports = mapOf("m1" to dev.raven.testing.SampleMix.film)
    }) { _ ->
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(40.dp)) { dev.raven.tv.ui.details.MixPanel(dev.raven.testing.SampleMix.film) }
    }

    /** A film's page with its Mix measured, in the Poster look (the page from the owner's photos). */
    private fun mixPage(name: String, act: () -> Unit) = shoot(name, setup = { c ->
        (c.server as dev.raven.testing.FakeServer).mixReports = mapOf("m1" to dev.raven.testing.SampleMix.film)
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.POSTER.style))
    }, act = act) { c ->
        dev.raven.tv.ui.details.DetailsScreen(c.server, "m1", null, onPlay = { _, _ -> }, onOpen = {}, trackSetup = { c.trackSetup(it) })
    }

    /** Moving along the buttons keeps the page at its top: the title and facts whole, never scrolled part away. */
    @Test fun detailsAlongTheButtons() = mixPage("tv-details-along-buttons") { press("right", "right") }

    /** Down to the Mix panel: the page moves by the whole section, the panel whole below the screen's top, no buttons cut in half above it. */
    @Test fun detailsDownToMix() = mixPage("tv-details-down-to-mix") { press("down", "down", "down") }
    /** A film's cast comes straight under its buttons: one press down from Play lands on Cast & crew, before chapters, Mix and the collection. */
    @Test fun detailsFilmCastFirst() = shoot("tv-details-film-cast-first", setup = { c -> (c.server as dev.raven.testing.FakeServer).mixReports = mapOf("m1" to dev.raven.testing.SampleMix.film) }, act = {
        press("down")
        compose.onNode(androidx.compose.ui.test.hasText("Cast & crew")).assertExists()
    }) { c ->
        dev.raven.tv.ui.details.DetailsScreen(c.server, "m1", null, onPlay = { _, _ -> }, onOpen = {}, trackSetup = { c.trackSetup(it) })
    }

    private var waySetup: dev.raven.core.playback.TrackSetup? = null

    /** The player's subtitle list: each track's labels as pills (kind from what it holds), its own title underneath. */
    @Test fun subtitleList() = shoot("tv-subtitle-list", setup = { c ->
        ways(c); c.refreshCompanionForTests()
        waySetup = c.trackSetup(anime)
    }) { _ -> waySetup?.let { dev.raven.tv.ui.player.TrackDialog("Subtitles", it.subtitleChoices(), it.subtitleIndex, onSelect = {}, onDismiss = {}) } }

    /** Library health with the tracks checks. */
    @Test fun libraryHealthTracks() = shoot("tv-library-health-tracks", setup = { c -> ways(c); c.refreshCompanionForTests(); c.checkLibraryHealth(null) }) { c ->
        dev.raven.tv.ui.settings.LibraryHealthScreen(c, onOpen = {}, onManage = {})
    }

    // ---- Track fixes (admins) ----

    private fun trackFixes(c: AppContainer) {
        ways(c)
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.diagnostics.TrackFixes.FEATURE
    }

    /** Library health with Changes made to files and the fixes on the tracks findings. */
    @Test fun libraryHealthFixes() = shoot("tv-library-health-fixes", setup = { c -> trackFixes(c); c.refreshCompanionForTests(); c.checkLibraryHealth(null) }) { c ->
        dev.raven.tv.ui.settings.LibraryHealthScreen(c, onOpen = {}, onManage = {})
    }

    /** Send a report from the TV: a report with a very long log can be read line by line, and sent. */
    @Test fun sendReport() {
        lateinit var server: dev.raven.testing.FakeServer
        shoot("tv-send-report", setup = { c ->
            server = c.server as dev.raven.testing.FakeServer
            server.companionFeatures += dev.raven.core.diagnostics.ProblemReport.FEATURE
            c.refreshCompanionForTests()
            java.io.File(compose.activity.filesDir, "last-crash.txt").writeText((1..20_000).joinToString("\n") { "line $it of a long log" })
        }, act = {
            compose.onNodeWithText("See what is sent").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settle(1_000)
            compose.onNodeWithText("Raven problem report", substring = true).assertExists()
        }) { c -> dev.raven.tv.ui.settings.SendReportPanel(c, onDismiss = {}) }
        compose.onNodeWithText("Send").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(1_000)
        check(server.problemReportsKept.size == 1) { "the report reached the server" }
    }

    /** Changes made to files: a made track that copies its full track is flagged first, with Remove 1 flagged track. */
    @Test fun trackFixChangesFlagged() = shoot("tv-track-fix-changes-flagged", setup = { c -> trackFixes(c); c.refreshAccount(); c.refreshCompanionForTests() }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasText("Changes made to files") and androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.RequestFocus))
            .onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        settle(200)
        check(focusedHasText("Changes made to files")) { "Changes made to files is focused; focused: ${focusedNodes()}" }
        press("ok")
        settle(400)
        check(shows("1 made track needs attention.")) { "the flagged count" }
        check(shows("It holds most of the full track's lines, so it is a copy of it rather than part of it.")) { "why it is flagged" }
        check(shows("Foreign-language lines track made · 410 lines")) { "what the change did, from the strings file" }
    }) { c -> dev.raven.tv.ui.settings.LibraryHealthScreen(c, onOpen = {}, onManage = {}) }

    /** A subtitle list's labels as pills in the strings file's words (a kind, Forced, Not scanned, Raven, External, the format), each track's own title underneath, and an admin's Remove under a made track, asking again before it removes. */
    @Test fun subtitleMarks() = shoot("tv-subtitle-marks", act = {
        check(shows("Raven") && shows("External") && shows("Not scanned") && shows("Forced")) { "the pills" }
        check(shows("English [Forced]") && shows("Latin America")) { "each track's own title underneath" }
        repeat(8) { if (!focusedHasText("Remove this track")) press("down") }
        check(focusedHasText("Remove this track")) { "Remove is reachable; focused: ${focusedNodes()}" }
        press("ok")
        settle(200)
        check(focusedHasText("Press again to remove it")) { "asks again; focused: ${focusedNodes()}" }
    }) { _ ->
        dev.raven.tv.ui.player.TrackDialog("Subtitles", markedChoices, 3, onSelect = {}, onDismiss = {}, onRemove = {})
    }

    private val markedChoices = run {
        listOf(
        dev.raven.core.playback.TrackChoice(-1, Words.plain("Off")),
        dev.raven.core.playback.TrackChoice(3, Words.plain("English · Full"), listOf(P.Language("eng"), P.Kind(dev.raven.core.playback.SubtitleContent.FULL), P.Mark(M.FORCED), P.Format(dev.raven.core.words.Words.plain("SRT"))), name = "English [Forced]"),
        dev.raven.core.playback.TrackChoice(4, Words.plain("Spanish · Full"), listOf(P.Language("spa"), P.Kind(dev.raven.core.playback.SubtitleContent.FULL), P.Mark(M.NOT_SCANNED), P.Format(dev.raven.core.words.Words.plain("SRT"))), name = "Latin America"),
        dev.raven.core.playback.TrackChoice(8, Words.plain("English · Forced"), listOf(P.Language("eng"), P.Mark(M.FORCED), P.Mark(M.RAVEN), P.Mark(M.EXTERNAL), P.Format(dev.raven.core.words.Words.plain("SRT"))),
            name = "Raven foreign lines", madeFix = "fx0"),
    )
    }

    /** Make a subtitle track: forced subtitles, focus on the full track it is made from, then the audio it goes with. */
    @Test fun makeTrack() = shoot("tv-make-track", setup = { c -> trackFixes(c); c.refreshCompanionForTests() }, act = {
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); focusedHasText("Made from:") } }
        check(focusedHasText("Made from:")) { "the first subtitle track is focused; focused: ${focusedNodes()}" }
        check(shows("Forced subtitles")) { "the one kind of track" }
        check(shows("For the audio:")) { "the audio it goes with" }
    }) { c -> dev.raven.tv.ui.details.MakeTrackPanel(c, anime) {} }

    /** Make a subtitle track, Find lines: the groups, the words hidden, one line left out, nothing written yet. */
    @Test fun makeTrackPreview() = shoot("tv-make-track-preview", setup = { c -> trackFixes(c); c.refreshCompanionForTests() }, act = {
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); focusedHasText("Made from:") } }
        // Down reaches the buttons' row (whichever button is nearest); Find lines is its first.
        repeat(8) { if (!focusedHasText("Find lines")) press(if (focusedHasText("Cancel")) "left" else "down") }
        check(focusedHasText("Find lines")) { "Find lines is reachable; focused: ${focusedNodes()}" }
        press("ok")
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); focusedHasText("Make track") } }
        check(shows("5 lines found")) { "how many lines were found" }
        check(shows("1 of 1 kept")) { "each group with how many are kept" }
        check(shows("3 of 3 kept")) { "the foreign lines' group" }
        check(!shows("We ride at dawn. Tell no one.")) { "the words stay hidden until asked for" }
        check(focusedHasText("Make track")) { "Make track takes focus; focused: ${focusedNodes()}" }
        // A single line left out.
        repeat(6) { if (!focusedHasText("5:12 · Lines in another language")) press("down") }
        check(focusedHasText("5:12 · Lines in another language")) { "the lines can be reached; focused: ${focusedNodes()}" }
        press("ok")
        check(shows("4 lines will be written.")) { "the line is left out" }
        check(focusedHasText("Left out")) { "the line says it is left out; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.details.MakeTrackPanel(c, anime) {} }

    /** One show's skip marks: Check now, each season's counts, episodes by number with why one has no intro. */
    @Test fun skipDetail() = shoot("tv-skip-detail") { c -> dev.raven.tv.ui.settings.SkipDetailScreen(c, "show-west") }

    /** The overview's "Fix these": Manage on the first title with its bar, the found pictures of the kind it needs already open. */
    @Test fun manageFixRun() = shoot("tv-manage-fix-run") { c ->
        val run = listOf(dev.raven.core.admin.FixStep("m1", dev.raven.core.admin.ImageType.LOGO, dev.raven.core.words.Words.plain("Raven")), dev.raven.core.admin.FixStep("m2", dev.raven.core.admin.ImageType.PRIMARY, dev.raven.core.words.Words.plain("Silver Screen")))
        dev.raven.tv.ui.admin.ManageItemScreen(c.server, "m1", images = true, fixRun = run)
    }

    /** A logo seen before it's picked: over the title's backdrop, and on dark and light. */
    @Test fun logoPreview() = shoot("tv-logo-preview") { c ->
        val item = kotlinx.coroutines.runBlocking { c.server.getItem("m1") }
        val logo = dev.raven.core.admin.RemoteImage(c.server.imageUrl(item, dev.raven.core.model.ImageKind.PRIMARY)!!, null, "Fanart", 800, 310, null, null, transparent = false)
        dev.raven.tv.ui.admin.LogoPreview(c.server, item, dev.raven.core.admin.ImageType.LOGO, logo, false, onUse = {}, onBack = {})
    }

    /** Further down: the list of titles to look at with Find missing beside those missing a picture. */
    @Test fun imagesOverviewProblems() = shoot("tv-images-overview-problems", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.admin.ImageGuide.FEATURE
        c.refreshCompanionForTests()
    }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Biggest files"))
    }) { c -> dev.raven.tv.ui.settings.ImagesOverviewScreen(c, onManage = {}) }

    /**
     * Sound Timing Check: the library's files by their sound only (never named), Start with the time
     * it takes, and an earlier result: DTS wobbled passed through, decoded here since, with Undo
     * putting it back.
     */
    @Test fun soundTiming() = shoot("tv-sound-timing", setup = { c ->
        c.playbackSettings.update {
            val r = dev.raven.core.playback.SoundTimingResult(
                "dts", dev.raven.core.playback.TimingVerdict.PASSTHROUGH_UNSTEADY,
                passedThrough = dev.raven.core.playback.TimingRun(playedMs = 9_000, jumps = 2, wobbles = 1),
                decoded = dev.raven.core.playback.TimingRun(playedMs = 120_000),
                change = dev.raven.core.playback.TimingChange.DECODE_HERE, file = "DTS-HD MA 5.1",
            )
            it.copy(decodeHere = setOf("dts"), deviceCheck = dev.raven.core.playback.DeviceCheck(0, "test", sound = mapOf("dts" to r)))
        }
    }, act = {
        settle(300)
        check(focusedHasText("Check again")) { "Check again takes focus; focused: ${focusedNodes()}" }
        check(shows("DTS-HD MA 5.1 · Dolby TrueHD 7.1 · plays audio from your library through your receiver")) { "files described by their sound only" }
        check(shows("DTS-HD MA 5.1 · Drifts passed through → Decoded here")) { "the result and what changed" }
        press("down")
        check(focusedHasText("Undo")) { "Undo is reached; focused: ${focusedNodes()}" }
        press("ok")
        repeat(20) { if (shows("Undo")) { Thread.sleep(25); settle(100) } }
        check(shows("DTS-HD MA 5.1 · Drifts passed through · Undone")) { "Undo puts DTS back to the receiver" }
        check(focusedHasText("Check again")) { "focus back on the check, not lost; focused: ${focusedNodes()}" }
    }) { c ->
        val caps = c.capabilities.copy(audio = c.capabilities.audio + mapOf(
            "dts" to dev.raven.core.playback.AudioCodecCaps("dts", "ffmpeg", passthrough = true),
            "truehd" to dev.raven.core.playback.AudioCodecCaps("truehd", "ffmpeg", passthrough = true),
        ))
        dev.raven.tv.ui.settings.SoundTimingScreen(c, caps = caps)
    }

    @Test fun tvCheck() = shoot("tv-tv-check", setup = { c ->
        c.playbackSettings.update { it.copy(deviceCheck = dev.raven.core.playback.DeviceCheck(0, "TV", seen = mapOf(
            "hdr10" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.YES, "HDR10", "HDR10 · 4K", 1),
            "dolby_truehd_51" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.NO, "truehd", "Dolby TrueHD 5.1", 1, passthrough = true),
            "decode_av1" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.NO, "av1", "AV1", 1, decoder = "c2.android.av1.decoder", dropped = 90),
            "decode_interlaced" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.YES, "interlaced", "Interlaced 1080i", 1, decoder = "OMX.amlogic.mpeg2.decoder"),
        ))) }
    }) { c -> dev.raven.tv.ui.settings.TvCheckScreen(c) }

    /**
     * The user's phone watching the TV check: which phone, a way to stop it, and the question only it
     * answers (film motion); the clips it stands in with never shown as questions of their own.
     */
    @Test fun tvCheckPhoneWatching() = shoot("tv-tv-check-phone-watching", setup = { c -> c.playbackSettings.update { it.copy(deviceCheck = null) } }, act = {
        repeat(40) { if (!shows("Your phone is watching · Pixel 8") || !focusedHasText("Check them all")) { Thread.sleep(25); settle(100) } }
        check(shows("Your phone is watching · Pixel 8")) { "says which phone watches" }
        check(focusedHasText("Check them all")) { "the run takes focus; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("Stop watching")) { "Down reaches Stop watching; focused: ${focusedNodes()}" }
        // At the end of the list: the question only the phone answers; the clips it stands in with never questions of their own.
        val list = compose.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst()
        list.performScrollToNode(androidx.compose.ui.test.hasText("Film motion · 23.976"))
        settle(200)
        check(shows("Measured by your phone") && shows("Film motion · 23.976")) { "the question only the phone answers" }
        check(!shows("HDR highlights · HDR10")) { "a stand-in isn't a question of its own" }
        list.performScrollToNode(androidx.compose.ui.test.hasText("TV & receiver check"))
    }) { c -> dev.raven.tv.ui.settings.TvCheckScreen(c, phone = dev.raven.tv.ui.settings.WatchingPhone("phone-1", "run-1", "Pixel 8")) }

    /** Answers the phone gave, kept with its words; film motion juddering offers Match frame rate, never set by itself. */
    @Test fun tvCheckPhoneAnswered() = shoot("tv-tv-check-phone-answered", setup = { c ->
        c.playbackSettings.update { it.copy(deviceCheck = dev.raven.core.playback.DeviceCheck(0, "TV", seen = mapOf(
            "hdr10" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.YES, "HDR10", "HDR10 · 4K", 1, phone = dev.raven.core.words.Words.plain("One gray measured 3.1 times the other: HDR")),
            "dolby_truehd_51" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.NO, "truehd", "Dolby TrueHD 5.1", 1, passthrough = true, phone = dev.raven.core.words.Words.plain("The phone heard nothing")),
            "look_cadence" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.NO, "cadence", "Film motion · 23.976", 1, phone = dev.raven.core.words.Words.plain("Pictures held 33 and 50 ms in turn: 3:2 judder")),
        ))) }
    }, act = {
        repeat(40) { if (!shows("Phone: One gray measured 3.1 times the other: HDR")) { Thread.sleep(25); settle(100) } }
        check(shows("Seen · Phone: One gray measured 3.1 times the other: HDR")) { "the phone's answer, in its words" }
        check(shows("Not seen · sent untouched · Phone: The phone heard nothing")) { "silence from the receiver" }
        // Further down: film motion, answered (shown without a phone watching now), and what to do about it.
        compose.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Judders", substring = true))
        check(shows("Judders · Phone: Pictures held 33 and 50 ms in turn: 3:2 judder")) { "film motion's answer" }
        compose.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Set Match frame rate to Always"))
        check(shows("Set Match frame rate to Always")) { "offered, not applied" }
        // Silence from the receiver though sent untouched: decoding it here (or the server converting it) offered, as for a person's No.
        compose.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("your phone heard nothing from the receiver", substring = true))
        check(shows("Decode Dolby TrueHD here") || shows("Server converts Dolby TrueHD")) { "the sound the phone heard nothing from offers decoding it here" }
    }) { c -> dev.raven.tv.ui.settings.TvCheckScreen(c) }

    /**
     * Film motion answered before, with no phone watching now: its line says it needs the phone, and
     * OK asks the household's phones (the Checkup's waiting panel, Cancel focused; no going on
     * without one); Back closes it with focus back on the line.
     */
    @Test fun tvCheckPhoneNeeded() = shoot("tv-tv-check-phone-needed", setup = { c ->
        c.playbackSettings.update { it.copy(deviceCheck = dev.raven.core.playback.DeviceCheck(0, "TV", seen = mapOf(
            "look_cadence" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.NO, "cadence", "Film motion · 23.976", 1, phone = dev.raven.core.words.Words.plain("Pictures held 33 and 50 ms in turn: 3:2 judder")),
        ))) }
    }, act = {
        repeat(40) { if (!focusedHasText("Check them all")) { Thread.sleep(25); settle(100) } }
        repeat(60) { if (!focusedHasText("Film motion · 23.976")) press("down") }
        check(focusedHasText("Film motion · 23.976")) { "the film motion line is reachable; focused: ${focusedNodes()}" }
        check(focusedHasText("requires your phone")) { "it says it needs the phone; focused: ${focusedNodes()}" }
        press("ok")
        settle(300)
        check(shows("Requires your phone · Film motion · 23.976")) { "OK says why" }
        check(shows("Waiting for your phone · open Raven on your phone")) { "and asks the phones" }
        check(!shows("Continue without it")) { "only a phone measures it" }
        check(focusedHasText("Cancel")) { "Cancel takes focus; focused: ${focusedNodes()}" }
        press("back")
        settle(300)
        check(!shows("Waiting for your phone · open Raven on your phone")) { "Back closes the waiting" }
        check(focusedHasText("Film motion · 23.976")) { "focus back on the line; focused: ${focusedNodes()}" }
        press("ok")
        settle(300)
    }) { c -> dev.raven.tv.ui.settings.TvCheckScreen(c) }

    /** Settings → Checkup: what's due and why, what's up to date, and Undo for the last sitting of checks. */
    @Test fun checkup() = shoot("tv-checkup", setup = { c ->
        val clips = dev.raven.core.playback.PlaybackTest.CLIPS.drop(1).associate { it.key to dev.raven.core.playback.CheckedClip(dev.raven.core.playback.Outcome.PASSED) }
        c.playbackSettings.update { it.copy(deviceCheck = dev.raven.core.playback.DeviceCheck(1_700_000_000_000, c.capabilities.model, clips = clips, seen = mapOf(
            "hdr10" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.YES, "HDR10", "HDR10 · 4K", 1_700_000_000_000),
        ))) }
        c.playbackSettings.beforeCheck("tvcheck", 1_700_000_000_000)
        // The checks' changes (as they save them): Undo puts them back.
        c.playbackSettings.updateBy(dev.raven.core.playback.SetBySource.TV_CHECK) { it.copy(audioDelayMs = 60, speakerLayouts = mapOf("HDMI:DENON-AVR" to dev.raven.core.playback.SpeakerLayout.FIVE_ONE)) }
        // How long what the page reads takes on its own (CI compares runs with these).
        val t0 = System.nanoTime()
        val facts = c.checkupFacts(tv = true, note = false)
        val t1 = System.nanoTime()
        dev.raven.core.setup.Checkup.items(facts)
        println("checkup: facts ${(t1 - t0) / 1_000_000} ms, items ${(System.nanoTime() - t1) / 1_000_000} ms")
    }, act = {
        // The page reads what's kept here (and how the box is wired) first: slower on CI.
        val waited = System.nanoTime()
        repeat(120) { if (!shows("Your setup") || !shows("Run due checks")) { Thread.sleep(25); settle(100) } }
        println("checkup: due checks shown after ${(System.nanoTime() - waited) / 1_000_000} ms")
        check(shows("Checkup")) { "the page's heading" }
        check(shows("Run due checks")) { "one button runs everything due" }
        check(shows("Your setup")) { "Your setup's verdicts lead the page" }
        check(shows("New parts")) { "an update's new formats show as new parts" }
        // Further down the list: scrolled to, as the D-pad would.
        compose.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("DENON-AVR (HDMI)", substring = true))
        check(shows("DENON-AVR (HDMI)")) { "every sound output known, connected or not" }
        compose.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Software", substring = true))
        repeat(40) { if (!shows("Software")) { Thread.sleep(25); settle(100) } }
        check(shows("Software")) { "the software the Checkup watches, and TV or receiver was updated" }
        compose.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Settings from before", substring = true))
        check(shows("Undo")) { "Undo for the last sitting of checks" }
        compose.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst().performScrollToIndex(0)
        check(focusedNodes().isNotBlank()) { "focus lands on the first check" }
    }) { c -> dev.raven.tv.ui.settings.CheckupScreen(c, onOpen = {}, onFromPlays = {}, onYourSetup = {}) }

    @Test fun playbackTrail() = shoot("tv-playback-trail") { _ ->
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().padding(40.dp)) { dev.raven.tv.ui.player.TrailView(dev.raven.testing.sampleTrail()) }
    }

    /** The overview of every title, as read earlier (All titles chosen). */
    @Test fun playbackOverview() = shoot("tv-playback-overview", setup = { c -> c.playbackOverview(null, "All libraries") }) { c ->
        dev.raven.tv.ui.settings.PlaybackOverviewScreen(c, onOpen = {})
    }

    /** Opened fresh, nothing is read until a letter is chosen; N reads only the titles filed under N. */
    @Test fun playbackOverviewByLetter() = shoot("tv-playback-overview-letter", act = {
        check(shows("Choose a letter to read the titles filed under it")) { "waits for a letter" }
        check(!shows("Northern Lights")) { "nothing read yet" }
        // Into the letter row at All titles, then right along it to N.
        compose.onAllNodes(androidx.compose.ui.test.hasText("All titles") and androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.RequestFocus))
            .onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        settle(200)
        check(focusedHasText("All titles")) { "the letter row starts at All titles; focused: ${focusedNodes()}" }
        repeat(20) { if (!focusedHasText("N")) press("right") }
        check(focusedHasText("N")) { "the N chip is reachable; focused: ${focusedNodes()}" }
        press("ok")
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); shows("Northern Lights") } }
        check(shows("Northern Lights")) { "the film filed under N" }
        check(!shows("Silver Screen")) { "titles under other letters are not read" }
    }) { c -> dev.raven.tv.ui.settings.PlaybackOverviewScreen(c, onOpen = {}) }

    /** The Appstore's copy: its updates are the store's, so there's nothing to check or switch on. */
    @Test fun updatesFromTheStore() = shoot("tv-updates-store", act = {
        check(focusedHasText("Open Raven in the Appstore")) { "It should open on the way to the Appstore" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Check for updates", substring = true)).fetchSemanticsNodes().isEmpty()) { "Raven's own updates should not be offered" }
    }) { _ -> dev.raven.tv.ui.settings.UpdatesScreen(dev.raven.android.update.NoUpdates("0.1.400", byStore = true)) }

    @Test fun privacyPolicy() = shoot("tv-privacy", act = {
        check(focusedHasText("Your own server")) { "The policy should open on its first part" }
        repeat(dev.raven.tv.ui.settings.PRIVACY_PARTS.size - 1) { press("down") }
        check(focusedHasText("Questions")) { "Down should reach the last part" }
    }) { _ -> dev.raven.tv.ui.settings.PrivacyScreen() }

    @Test fun licenses() = shoot("tv-licenses") { _ -> dev.raven.tv.ui.settings.LicensesScreen() }

    @Test fun servers() = shoot("tv-servers", act = {
        // Test the current server's local address: the result shows under it.
        press("down", "right")
        compose.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionCenter) }
        settle(500)
        compose.onNodeWithText("Connected to Home in 18 ms", substring = true).assertExists()
        press("up", "left", "up")
    }) { c -> dev.raven.tv.ui.settings.ServersScreen(c, onSwitch = {}, onAdd = {}) }

    /** The player's controls: every button alike until focused; the focused one is plain to see. */
    private fun playerControls(name: String, vararg keys: String, check: () -> Unit = {}) = shoot(name, act = { press(*keys); check() }) { c ->
        val item by androidx.compose.runtime.produceState<dev.raven.core.model.MediaItem?>(null) { value = c.server.getItem("s1e2") }
        val focus = androidx.compose.runtime.remember { dev.raven.tv.ui.player.ControlFocus() }
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF2A3440))) {
            Box(Modifier.align(androidx.compose.ui.Alignment.BottomStart)) {
                dev.raven.tv.ui.player.PlayerControls(
                    item, null, position = { 1_260_000L }, duration = { 2_700_000L }, playing = true, focus = focus,
                    onPlayPause = {}, onSeek = {},
                    buttons = listOf("Audio", "Subtitles", "More").map { dev.raven.tv.ui.player.PlayerAction(it) {} },
                )
            }
        }
        androidx.compose.runtime.LaunchedEffect(Unit) { focus.playPause() }
    }

    /** More buttons than fit: the focused one is brought in whole, clear of the screen's edge, and Play whole again at the start. */
    @Test fun playerControlsScrolled() = shoot("tv-player-controls-scrolled", act = {
        repeat(8) { press("right") }
        check(focusedHasText("Send a report")) { "focus should be on the last button; focused: ${focusedNodes()}" }
        val last = compose.onNode(androidx.compose.ui.test.isFocused()).fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        check(root.right - last.right >= 30f * compose.density.density) { "it stands clear of the edge: ${root.right - last.right}" }
    }) { _ -> PickingControls(listOf("Audio", "Subtitles", "Sunday Movie Night", "Chat", "More", "Lyrics", "Stuttering?", "Send a report…"), null) {} }

    /** With the server's pictures: Right on the seek bar picks a spot (its picture and time above the bar) without moving the film; Back lets go, OK plays from there. */
    @Test fun playerPicksASpot() {
        val went = mutableListOf<Long>()
        shoot("tv-player-picks-a-spot", act = {
            press("up", "right")
            check(went.isEmpty()) { "picking doesn't move the film" }
            check(shows("OK to play from here")) { "says what OK does" }
            press("back")
            check(!shows("OK to play from here") && went.isEmpty()) { "Back lets go of the spot" }
            press("right", "right", "ok")
            check(went == listOf(1_320_000L)) { "OK plays from the spot picked, two steps on: $went" }
            press("right", "right", "right")
            settle(1_000)
        }) { c ->
            val info = dev.raven.core.model.TrickplayInfo(320, 180, 2, 2, 4, 700_000)
            PickingControls(listOf("Audio", "Subtitles", "More"), dev.raven.tv.ui.player.SeekPreview(info, c.server.authorizationHeader()) { c.server.trickplaySheetUrl("s1e2", info, it) }) { went += it }
        }
    }

    @androidx.compose.runtime.Composable
    private fun PickingControls(buttons: List<String>, preview: dev.raven.tv.ui.player.SeekPreview?, onSeekTo: (Long) -> Unit) {
        val focus = androidx.compose.runtime.remember { dev.raven.tv.ui.player.ControlFocus() }
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFFD08040))) {
            Box(Modifier.align(androidx.compose.ui.Alignment.BottomStart)) {
                dev.raven.tv.ui.player.PlayerControls(
                    null, null, position = { 1_260_000L }, duration = { 2_700_000L }, playing = true, focus = focus,
                    onPlayPause = {}, onSeek = {}, buttons = buttons.map { dev.raven.tv.ui.player.PlayerAction(it) {} }, preview = preview, onSeekTo = onSeekTo,
                )
            }
        }
        androidx.compose.runtime.LaunchedEffect(Unit) { focus.playPause() }
    }

    /** The player's Subtitles, opened from its button: the tracks open above it (an anchored panel), the video still in view, not in the side panel. */
    @Test fun playerSubtitlesBesideItsButton() = shoot("tv-player-subtitles-beside", act = {
        press("right", "right", "ok")
        settle(400)
        check(shows("English [Forced]")) { "the tracks open" }
    }) { c ->
        val focus = androidx.compose.runtime.remember { dev.raven.tv.ui.player.ControlFocus() }
        var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF2A3440))) {
            Box(Modifier.align(androidx.compose.ui.Alignment.BottomStart)) {
                dev.raven.tv.ui.player.PlayerControls(
                    null, null, position = { 1_260_000L }, duration = { 2_700_000L }, playing = true, focus = focus,
                    onPlayPause = {}, onSeek = {},
                    buttons = listOf("Audio", "Subtitles", "Info", "More").map { l -> dev.raven.tv.ui.player.PlayerAction(l) { if (l == "Subtitles") open = true } },
                )
            }
        }
        if (open) dev.raven.tv.ui.player.TrackDialog("Subtitles", markedChoices, 3, onSelect = { open = false }, onDismiss = { open = false }, anchor = androidx.compose.runtime.remember { focus.bounds["Subtitles"] }, inPage = true)
        androidx.compose.runtime.LaunchedEffect(Unit) { focus.playPause() }
    }

    /**
     * The player's lists stand in its own window, never one of their own (which blinked over Raven's decoder on a Fire TV):
     * they open beside their button on the track in use, focus stays inside, and one Back closes them, focus back on the button.
     */
    @Test fun playerListsInItsOwnWindow() = shoot("tv-player-lists-own-window", server = startingServer(), act = {
        fun windows() = compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size
        fun open() = compose.onAllNodes(androidx.compose.ui.test.isDialog()).fetchSemanticsNodes().isNotEmpty()
        press("menu")
        compose.waitUntil(10_000) { settle(200); compose.onAllNodes(androidx.compose.ui.test.hasText("Audio") and androidx.compose.ui.test.isEnabled() and androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        for (name in listOf("Subtitles", "Audio")) {
            repeat(6) { if (!focusedIs(name)) press(if (name == "Audio") "left" else "right") }
            check(focusedIs(name)) { "should reach $name; focused: ${focusedNodes()}" }
            press("ok")
            settle(500)
            check(open()) { "$name opens its list" }
            check(windows() == 1) { "$name's list has a window of its own" }
            check(!focusedIs(name)) { "the list has focus, not the button; focused: ${focusedNodes()}" }
            repeat(8) { press("down") }
            press("left", "right", "up", "up", "up", "up", "up", "up", "up", "up", "up", "up")
            val inside = compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).fetchSemanticsNodes()
            check(inside.isNotEmpty()) { "focus stays in the list; focused: ${focusedNodes()}" }
            press("back")
            settle(500)
            check(!open()) { "one Back closes $name's list" }
            check(focusedIs(name)) { "and focus is back on its button; focused: ${focusedNodes()}" }
        }
        press("ok")
        settle(500)
    }) { c ->
        dev.raven.tv.ui.player.PlayerScreen(c.server, c.playbackSettings, "s1e2", fromStart = true, onExit = {})
    }

    /** The fixer in the player's window while the server is still being asked: it holds focus with nothing in it to press, then hands it to the first fix. */
    @Test fun playerFixerInItsOwnWindow() {
        var diagnosis by androidx.compose.runtime.mutableStateOf<dev.raven.core.playback.PlaybackDiagnosis?>(null)
        shoot("tv-player-fixer-own-window", act = {
            check(!focusedIs("Behind")) { "the page behind has let go of focus; focused: ${focusedNodes()}" }
            press("down", "left")
            check(!focusedIs("Behind")) { "and can't take it; focused: ${focusedNodes()}" }
            diagnosis = dev.raven.core.playback.PlaybackDiagnosis(dev.raven.core.playback.PlaybackQuality.ORIGINAL, dev.raven.core.words.Words.plain("Plays as it is"), emptyList())
            settle(500)
            check(focusedIs("Close")) { "then its first choice has it; focused: ${focusedNodes()}" }
        }) { _ ->
            val behind = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
            Box(Modifier.fillMaxSize()) {
                dev.raven.tv.ui.theme.Button(onClick = {}, modifier = Modifier.focusRequester(behind)) { androidx.tv.material3.Text("Behind") }
                var asked by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                androidx.compose.runtime.LaunchedEffect(Unit) { behind.requestFocus(); asked = true }
                if (asked) dev.raven.tv.ui.player.PlaybackFixDialog(diagnosis, null, onFix = {}, onDismiss = {}, inPage = true)
            }
        }
    }

    /** One that says how the episode plays (the fake's own says it can't, which brings the controls up by itself), from an address nothing answers at. */
    private fun startingServer() = FakeServer().apply {
        val file = runBlocking { mediaSource("s1e2") }
        playbackPlanFor = { id, _, _ -> dev.raven.core.model.PlaybackPlan(id, "http://127.0.0.1:1/x.mkv", dev.raven.core.model.PlayMethod.DIRECT_PLAY, "p", file, false, 1, 3, emptyList(), emptyList()) }
    }

    /** The player opens on black alone: no controls, no title; the first key brings them up, with focus on play/pause. */
    @Test fun playerOpensWithoutControls() = shoot("tv-player-opens-without-controls", server = startingServer(), act = {
        settle(1_500)
        check(!shows("Subtitles") && !shows("More")) { "no controls until a key asks for them" }
        press("ok")
        check(shows("Subtitles")) { "OK brings them up; focused: ${focusedNodes()}" }
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription("Play")).fetchSemanticsNodes().isNotEmpty()) { "focus on play/pause; focused: ${focusedNodes()}" }
        press("menu")
        check(!shows("Subtitles")) { "Menu hides them again" }
    }) { c ->
        dev.raven.tv.ui.player.PlayerScreen(c.server, c.playbackSettings, "s1e2", fromStart = true, onExit = {})
    }

    /** The real player before it's ready (buttons not yet usable): where focus is still shows plainly. */
    @Test fun playerNotReadyFocus() = shoot("tv-player-not-ready-focus", act = {
        press("right", "right", "right")
        check(focusedHasText("More")) { "focus should be on More" }
    }) { c ->
        dev.raven.tv.ui.player.PlayerScreen(c.server, c.playbackSettings, "s1e2", fromStart = true, onExit = {})
    }

    /**
     * A pop-up over the video (here Skip intro) keeps the focus it took: the first key brings the
     * controls back but leaves focus on the pop-up, so one OK skips (it used to move to play/pause).
     */
    @Test fun playerPopUpKeepsFocusAsControlsReturn() = shoot("tv-player-skip-keeps-focus", act = {
        press("menu")
        settle(600)
        check(focusedHasText("Skip intro")) { "Skip intro takes focus with the controls hidden; focused: ${focusedNodes()}" }
        press("ok")
        settle(1_000)
        check(!shows("Skip intro")) { "one OK skips the intro; focused: ${focusedNodes()}" }
    }) { c ->
        val withIntro = object : dev.raven.core.MediaServer by c.server {
            override suspend fun mediaSegments(itemId: String) = listOf(dev.raven.core.model.MediaSegment(dev.raven.core.model.SegmentKind.INTRO, 0, 90_000))
        }
        dev.raven.tv.ui.player.PlayerScreen(withIntro, c.playbackSettings, "s1e2", fromStart = true, onExit = {})
    }

    /** Skip intro goes back to watching: the controls fade (never focus on play/pause), whether they were up or not. */
    private fun skipIntroWatchesOn(name: String, controlsUp: Boolean) = shoot(name, act = {
        fun controls() = shows("More")
        // Nothing starts by itself here (no plan), and paused, the controls stay.
        compose.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.MediaPlay) }
        settle(300)
        press("menu")
        settle(600)
        check(focusedHasText("Skip intro")) { "Skip intro has focus; focused: ${focusedNodes()}" }
        if (controlsUp) {
            press("up")
            check(controls()) { "a key brings the controls up" }
            if (!focusedHasText("Skip intro")) compose.onNodeWithText("Skip intro").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            settle(300)
        }
        press("ok")
        settle(1_000)
        check(!shows("Skip intro")) { "the intro is skipped" }
        check(!controls()) { "the controls are gone; focused: ${focusedNodes()}" }
        press("ok")
        settle(600)
        check(controls()) { "the player has focus, so the next key brings the controls back; focused: ${focusedNodes()}" }
    }) { c ->
        val withIntro = object : dev.raven.core.MediaServer by c.server {
            override suspend fun mediaSegments(itemId: String) = listOf(dev.raven.core.model.MediaSegment(dev.raven.core.model.SegmentKind.INTRO, 0, 90_000))
        }
        dev.raven.tv.ui.player.PlayerScreen(withIntro, c.playbackSettings, "s1e2", fromStart = true, onExit = {})
    }
    @Test fun playerSkipIntroWatchesOn() = skipIntroWatchesOn("tv-player-skip-watches-on", controlsUp = false)
    @Test fun playerSkipIntroFadesControls() = skipIntroWatchesOn("tv-player-skip-fades-controls", controlsUp = true)

    /**
     * The action corner: with the controls up, Skip intro docks at the right end of their buttons'
     * row (level with play/pause, after the last button); with them hidden it sits 48 dp up in the corner.
     */
    @Test fun playerActionCornerDocksInTheControls() = shoot("tv-player-action-corner-docked", act = {
        fun bounds(m: androidx.compose.ui.test.SemanticsMatcher) = compose.onAllNodes(m).fetchSemanticsNodes().first().boundsInRoot
        val skip = bounds(androidx.compose.ui.test.hasText("Skip intro"))
        val play = bounds(androidx.compose.ui.test.hasContentDescription("Play") or androidx.compose.ui.test.hasContentDescription("Pause"))
        val more = bounds(androidx.compose.ui.test.hasText("More"))
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        check(kotlin.math.abs(skip.center.y - play.center.y) < 4f) { "level with play/pause: skip ${skip.center.y}, play ${play.center.y}" }
        check(skip.left > more.right) { "after the last button" }
        check(kotlin.math.abs(root.right - skip.right - 48f * compose.density.density) < 4f) { "48 dp from the right edge" }
        press("menu")
        settle(1_000)
        val hidden = bounds(androidx.compose.ui.test.hasText("Skip intro"))
        check(kotlin.math.abs(root.bottom - hidden.bottom - 48f * compose.density.density) < 4f) { "48 dp up with the controls hidden: ${root.bottom - hidden.bottom}" }
    }) { c ->
        val withIntro = object : dev.raven.core.MediaServer by c.server {
            override suspend fun mediaSegments(itemId: String) = listOf(dev.raven.core.model.MediaSegment(dev.raven.core.model.SegmentKind.INTRO, 0, 90_000))
        }
        dev.raven.tv.ui.player.PlayerScreen(withIntro, c.playbackSettings, "s1e2", fromStart = true, onExit = {})
    }

    /** The player's controls in Signal and Poster board: focused buttons fill with the theme's focus colour, square in Poster board. */
    @Test fun playerSignal() = themedPlayer(dev.raven.core.look.AppTheme.SIGNAL)
    @Test fun playerPosterBoard() = themedPlayer(dev.raven.core.look.AppTheme.POSTER_BOARD)

    private fun themedPlayer(theme: dev.raven.core.look.AppTheme) = shoot("tv-player-${theme.name.lowercase()}", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = theme))
    }) { c ->
        val withIntro = object : dev.raven.core.MediaServer by c.server {
            override suspend fun mediaSegments(itemId: String) = listOf(dev.raven.core.model.MediaSegment(dev.raven.core.model.SegmentKind.INTRO, 0, 90_000))
        }
        dev.raven.tv.ui.player.PlayerScreen(withIntro, c.playbackSettings, "s1e2", fromStart = true, onExit = {})
    }

    /** The remote's menu key hides the controls, and shows them again with focus on play/pause. */
    @Test fun playerMenuKey() = shoot("tv-player-menu-key", act = {
        press("right")
        press("menu")
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Subtitles")).fetchSemanticsNodes().isEmpty()) { "Menu should hide the controls" }
        press("menu")
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Subtitles")).fetchSemanticsNodes().isNotEmpty()) { "Menu should show the controls" }
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription("Play")).fetchSemanticsNodes().isNotEmpty()) { "focus on play/pause" }
    }) { c ->
        dev.raven.tv.ui.player.PlayerScreen(c.server, c.playbackSettings, "s1e2", fromStart = true, onExit = {})
    }

    /**
     * The controls coming and going rebuild only the controls, never the whole player (on a Fire TV
     * each rebuild of it took about 0.4 s, a pause every time they appeared or went).
     */
    @Test fun playerControlsRebuildAlone() = shoot("tv-player-controls-rebuild-alone", act = {
        settle(1_000)
        val before = dev.raven.tv.ui.player.PlayerBuilds.count
        press("menu")
        settle(800)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Subtitles")).fetchSemanticsNodes().isEmpty()) { "Menu should hide the controls" }
        press("menu")
        settle(800)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Subtitles")).fetchSemanticsNodes().isNotEmpty()) { "Menu should show the controls" }
        val builds = dev.raven.tv.ui.player.PlayerBuilds.count - before
        check(builds == 0) { "hiding and showing the controls rebuilt the whole player $builds times" }
    }) { c ->
        dev.raven.tv.ui.player.PlayerScreen(c.server, c.playbackSettings, "s1e2", fromStart = true, onExit = {})
    }

    /**
     * More's Settings tab, set apart as the player sets it: changing the speed rebuilds only More,
     * never the screen around it (in the tests the player never gets far enough to open More itself).
     */
    @Test fun playerMoreRebuildsAlone() {
        var session: dev.raven.android.playback.PlaybackSession? = null
        var builds = 0
        shoot("tv-player-more-rebuilds-alone", act = {
            val before = builds
            compose.runOnIdle { session!!.setSpeed(1.25f) }
            settle(800)
            check(shows("1.25×")) { "More should show the new speed" }
            check(builds == before) { "changing the speed rebuilt the screen around More ${builds - before} times" }
        }) { c ->
            builds++
            val context = androidx.compose.ui.platform.LocalContext.current
            val s = androidx.compose.runtime.remember {
                dev.raven.android.playback.PlaybackSession(context, c.server, c.playbackSettings, deviceNoun = "This TV", onEnded = {}, trackMemory = c.trackMemory).also { session = it }
            }
            Box(Modifier.fillMaxSize()) {
                dev.raven.tv.ui.player.Apart {
                    val choices = dev.raven.tv.ui.player.rememberPlayerChoices(s, c.playbackSettings, c.server, null, false, onSleep = { _, _ -> }, onDone = {})
                    dev.raven.tv.ui.player.MoreSheet(listOf(dev.raven.tv.ui.player.MoreTab("settings", "Settings") { dev.raven.tv.ui.player.PlayerChoicesTab(choices) }), null, {},
                        Modifier.align(androidx.compose.ui.Alignment.BottomStart))
                }
            }
        }
    }

    /** The real player on an episode with group notes (Companion `notes`), its group chat a [chatAt] into the episode. */
    private fun groupChatPlayer(name: String, easy: Boolean = false, act: () -> Unit) = shoot(name, setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += "notes"
        c.refreshCompanionForTests()
        if (easy) c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(easyMode = true))
    }, act = act) { c ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val chat = androidx.compose.runtime.remember { c.timelineChat(scope, live = false) }
        dev.raven.tv.ui.player.PlayerScreen(c.server, c.playbackSettings, "s1e2", fromStart = true, onExit = {}, groupChat = chat)
    }

    private fun focusedNodes() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() }

    private fun reachChatButton() {
        repeat(10) { if (!focusedHasText("Chat")) press("right") }
        check(focusedHasText("Chat")) { "should reach the Chat button; focused: ${focusedNodes()}" }
    }

    /**
     * The Chat button brings the last messages back over the picture with a row to answer from (the
     * controls out of the way), on its emoji button; ▶ goes along the row to Show all, which opens the
     * whole chat at the right. Focus stays inside each; Back goes back a step, then closes it with focus
     * back on the button.
     */
    @Test fun playerChatColumn() = groupChatPlayer("tv-player-chat-column") {
        reachChatButton()
        press("ok")
        settle(600)
        check(focusedHasDescription("Emoji")) { "it opens on the emoji button; focused: ${focusedNodes()}" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Audio")).fetchSemanticsNodes().isEmpty()) { "the controls make way for it" }
        press("right")
        check(focusedHasDescription("Quick replies")) { "▶ from the emoji button reaches the replies; focused: ${focusedNodes()}" }
        press("right")
        check(focusedExact("Message")) { "▶ again reaches the text field; focused: ${focusedNodes()}" }
        press("right")
        check(focusedHasText("Show all")) { "then Show all; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-player-chat-corner.png")
        press("right", "down")
        check(focusedHasText("Show all")) { "focus stays in the corner; focused: ${focusedNodes()}" }
        press("ok")
        settle(800)
        check(focusedHasDescription("Emoji") && compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Chat options")).fetchSemanticsNodes().isNotEmpty()) { "the whole chat, on its emoji button; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-player-chat-whole.png")
        // Further down and sideways: still inside the column.
        press("down", "down", "right", "left")
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "focus must stay in the column" }
        check(!focusedHasText("Audio") && !focusedHasText("Subtitles")) { "focus must not fall out to the controls; focused: ${focusedNodes()}" }
        press("back")
        settle(800)
        check(focusedHasText("Show all")) { "Back returns to the corner; focused: ${focusedNodes()}" }
        press("back")
        settle(800)
        check(compose.onAllNodes(androidx.compose.ui.test.hasTextExactly("Message")).fetchSemanticsNodes().isEmpty()) { "Back again closes it" }
        check(focusedHasText("Chat")) { "focus returns to the Chat button; focused: ${focusedNodes()}" }
    }

    /** The column on its own, ten seconds into the episode: Will's and Frank's messages so far, Will's with reactions. */
    private fun chatColumn(name: String, theme: dev.raven.core.look.AppTheme? = null, act: () -> Unit) = shoot(name, setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "notereactions", "notereplies")
        if (theme != null) c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = theme))
        c.refreshCompanionForTests()
    }, act = act) { c ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val chat = androidx.compose.runtime.remember {
            c.timelineChat(scope, live = false).also { it.start("s1e2", 10_000, null) { true } }
        }
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
            dev.raven.tv.ui.player.ChatColumn(
                chat, who = "Will", reactions = true, replies = true,
                people = dozen,
                modifier = Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(16.dp),
            )
        }
    }

    /** ▲ from the emoji button reaches the newest message; OK on it offers the quick reactions (the user's own lit) and Reply. */
    @Test fun playerChatMessageChoices() = chatColumn("tv-player-chat-message-choices") {
        settle(800)
        repeat(4) { if (!focusedHasText("The opening shot!")) press("up") }
        check(focusedHasText("The opening shot!")) { "▲ reaches Will's message; focused: ${focusedNodes()}" }
        press("ok")
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("React or reply")).fetchSemanticsNodes().isNotEmpty()) { "OK offers React or reply" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Reply")).fetchSemanticsNodes().isNotEmpty()) { "Reply is offered" }
    }

    /** The column in Editorial (square, a single line, focus inverted) and Poster board (thick outline, square), a message focused: the theme's own panel, corners and focus. */
    @Test fun playerChatEditorial() = chatColumn("tv-player-chat-editorial", dev.raven.core.look.AppTheme.EDITORIAL) {
        settle(800)
        repeat(4) { if (!focusedHasText("The opening shot!")) press("up") }
    }

    @Test fun playerChatPosterBoard() = chatColumn("tv-player-chat-poster-board", dev.raven.core.look.AppTheme.POSTER_BOARD) {
        settle(800)
        repeat(4) { if (!focusedHasText("The opening shot!")) press("up") }
    }

    /** Reply: "Replying to Will" above the message box, focus on the box; Stop replying takes it away. */
    @Test fun playerChatReplying() = chatColumn("tv-player-chat-replying") {
        settle(800)
        repeat(4) { if (!focusedHasText("The opening shot!")) press("up") }
        press("ok")
        settle(600)
        choose("Reply")
        settle(400)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Replying to Will")).fetchSemanticsNodes().isNotEmpty()) { "the reply line shows" }
        check(focusedExact("Message")) { "focus on the message box; focused: ${focusedNodes()}" }
    }

    /**
     * The real player on an episode of a show shared with two watch groups (Will; Frank, Tommy and
     * Jane), played from Will's card, with its group button; with [chats] the server keeps each group's conversation (threads).
     */
    private fun withPlayer(name: String, easy: Boolean = false, chats: Boolean = false, act: () -> Unit) = shoot(name, setup = { c ->
        if (chats) (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads", "sessions")
        c.refreshCompanionForTests()
        // Played from Will's card on Home's Watching together row: the guards hand that on to the player.
        c.plugins.checkBeforePlay(c.server.getItem("s1e2"), dev.raven.core.partners.PlayOrigin.GroupCard("g1")) { dev.raven.core.plugins.GuardAction.PlayAnyway }
        if (easy) c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(easyMode = true))
    }, act = act) { c ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val chat = androidx.compose.runtime.remember { c.timelineChat(scope, live = false) }
        dev.raven.tv.ui.player.PlayerScreen(c.server, c.playbackSettings, "s1e2", fromStart = true, onExit = {}, watchGroups = c, groupChat = chat)
    }

    /** A key to the open dialog's window, whichever root it is. */
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    private fun pressInDialog(name: String) {
        val k = when (name) { "ok" -> androidx.compose.ui.input.key.Key.DirectionCenter; "back" -> androidx.compose.ui.input.key.Key.Back; "up" -> androidx.compose.ui.input.key.Key.DirectionUp; else -> androidx.compose.ui.input.key.Key.DirectionDown }
        compose.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().performKeyInput { pressKey(k) }
        settle(400)
        compose.waitForIdle()
    }

    private fun reachGroupButton(name: String = "Will") {
        repeat(8) { if (!focusedIs(name)) press("right") }
        check(focusedIs(name)) { "the group button says the group it counts for; focused: ${focusedNodes()}" }
    }

    private fun focusedIs(text: String) =
        compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText(text, substring = false)).fetchSemanticsNodes().isNotEmpty()

    private fun chooseExact(text: String) {
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText(text, substring = false)).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(600)
    }

    private fun choose(text: String) {
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText(text, substring = true)).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(600)
    }

    /** The group button in the controls: the group's name, a button like the others; the chat has its own button beside it. */
    @Test fun playerGroupButton() = withPlayer("tv-player-group-button", chats = true) {
        reachGroupButton()
        press("right")
        check(focusedHasText("Chat")) { "the Chat button comes next; focused: ${focusedNodes()}" }
    }

    /** OK on it opens the group panel beside the video: who it counts for, Start a Live Group Session (the chat is the Chat button's). */
    @Test fun playerGroupPanel() = withPlayer("tv-player-group-panel", chats = true) {
        reachGroupButton()
        press("ok")
        settle(600)
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Group · Will")).fetchSemanticsNodes().isNotEmpty()) { "the top line says what the play is for" }
        check(focusedHasText("Start a Live Group Session")) { "focus on the first thing to do; focused: ${focusedNodes()}" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Change", substring = true)).fetchSemanticsNodes().isEmpty()) { "locked: nothing to change it here" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Watching on your own")).fetchSemanticsNodes().isNotEmpty()) { "it says you watch on your own" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Chat · ", substring = true)).fetchSemanticsNodes().isEmpty()) { "the chat isn't in the group panel" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Start a Live Group Session")).fetchSemanticsNodes().isNotEmpty()) { "Start a Live Group Session is offered" }
    }

    /**
     * The strip says which conversation it is (the group's, chosen before playing); Turn off (for
     * this playback) leaves Turn on in its place.
     */
    @Test fun playerChatThreadLine() = withPlayer("tv-player-chat-thread", chats = true) {
        reachChatButton()
        press("ok")
        settle(600)
        press("right", "right", "right")
        check(focusedHasText("Show all")) { "Show all at the end of the row; focused: ${focusedNodes()}" }
        press("ok")
        settle(800)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Chat · Will")).fetchSemanticsNodes().isNotEmpty()) { "the line says whose conversation" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("New chat", substring = true)).fetchSemanticsNodes().isEmpty()) { "no Chats list any more" }
        repeat(8) { if (!focusedHasDescription("Chat options")) press("up", "right") }
        check(focusedHasDescription("Chat options")) { "the options button is reachable; focused: ${focusedNodes()}" }
        press("ok")
        settle(600)
        check(focusedHasText("Turn off")) { "Turn off is in the options; focused: ${focusedNodes()}" }
        press("ok")
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Chat is off", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "turned off for this playback" }
        check(focusedHasText("Turn on")) { "focus on Turn on; focused: ${focusedNodes()}" }
        press("ok")
        settle(600)
        check(focusedHasDescription("Emoji")) { "back on, focus on the emoji button; focused: ${focusedNodes()}" }
    }

    /**
     * The strip's one emoji button opens the full list, the title's own emojis first (its tags), then
     * the usual ones and the rest by kind; OK on one sends it and closes the list, focus back on the
     * button. Beside it the replies button does the same: the title's characters' names first, one press sending a line.
     */
    @Test fun playerGroupQuickReplies() = withPlayer("tv-player-group-quick-replies", chats = true) {
        reachChatButton()
        press("ok")
        settle(600)
        press("ok")
        settle(600)
        check(focusedExact("👻")) { "the list opens on the title's own emoji (haunted); focused: ${focusedNodes()}" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("For this")).fetchSemanticsNodes().isNotEmpty()) { "under its heading" }
        press("ok")
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("For this")).fetchSemanticsNodes().isEmpty()) { "sending closes the list" }
        check(focusedHasDescription("Emoji")) { "focus back on the emoji button; focused: ${focusedNodes()}" }
        press("right")
        check(focusedHasDescription("Quick replies")) { "the replies beside it; focused: ${focusedNodes()}" }
        press("ok")
        settle(600)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-player-chat-replies.png")
        check(focusedHasText("Iris!")) { "the lead character's name comes first among the lines; focused: ${focusedNodes()}" }
        press("right")
        check(focusedHasText("The Projectionist!")) { "◀▶ along the lines; focused: ${focusedNodes()}" }
        // ▶ past the edge turns the page; ▲ reaches its tab, and ◀▶ along the tabs turn pages too.
        press("right")
        settle(400)
        check(focusedHasText("No way!")) { "▶ past the edge turns to Reactions; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-player-chat-replies-reactions.png")
        press("left")
        settle(400)
        check(focusedHasText("Iris!")) { "◀ turns back; focused: ${focusedNodes()}" }
        press("down")
        press("left")
        check(focusedHasText("Don't go in there!")) { "◀ on the first page's edge stays; focused: ${focusedNodes()}" }
        press("right")
        check(focusedHasText("Behind you!")) { "▶ inside a row goes along it; focused: ${focusedNodes()}" }
        press("right")
        settle(400)
        press("up")
        check(focusedExact("Reactions")) { "▲ reaches the page's tab; focused: ${focusedNodes()}" }
        repeat(12) { press("right"); settle(200) }
        check(focusedExact("Ending")) { "▶ along the tabs to the last; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("What an ending!")) { "▼ into its page; focused: ${focusedNodes()}" }
        settle(400)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-player-chat-replies-end.png")
        press("back")
        settle(600)
        check(focusedHasDescription("Quick replies")) { "Back closes the list, focus back on its button; focused: ${focusedNodes()}" }
        press("ok")
        settle(600)
        press("ok")
        settle(600)
        check(focusedHasDescription("Quick replies")) { "sending closes the list; focused: ${focusedNodes()}" }
        press("ok")
        settle(600)
        check(focusedHasText("Iris!") && compose.onAllNodes(androidx.compose.ui.test.hasText("Most used")).fetchSemanticsNodes().isNotEmpty()) { "what was sent is on the first page now, Most used; focused: ${focusedNodes()}" }
        press("back")
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("For this")).fetchSemanticsNodes().isEmpty()) { "the list is closed" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Iris!")).fetchSemanticsNodes().isNotEmpty()) { "one press sent it: it's in the column" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("👻")).fetchSemanticsNodes().isNotEmpty()) { "and the reaction" }
    }

    /** Sent, and nothing pressed since: the chat goes by itself, leaving just the picture (no controls); a press brings the controls. */
    @Test fun playerChatGoesOnceSent() = withPlayer("tv-player-chat-gone", chats = true) {
        reachChatButton()
        press("ok")
        settle(600)
        press("ok")
        settle(600)
        press("ok")
        settle(600)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-player-chat-sent.png")
        check(focusedHasDescription("Emoji")) { "still there just after; focused: ${focusedNodes()}" }
        settle(4_500)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Show all")).fetchSemanticsNodes().isEmpty()) { "gone by itself" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Audio")).fetchSemanticsNodes().isEmpty()) { "and the controls stay away" }
        press("ok")
        settle(400)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Audio")).fetchSemanticsNodes().isNotEmpty()) { "a press brings them" }
    }

    /** The full emoji list, open under the row. */
    @Test fun playerChatEmojiList() = withPlayer("tv-player-chat-emoji-list", chats = true) {
        reachChatButton()
        press("ok")
        settle(600)
        press("ok")
        settle(600)
        press("down", "right")
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Faces")).fetchSemanticsNodes().isNotEmpty()) { "the rest by kind" }
        press("back")
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("For this")).fetchSemanticsNodes().isEmpty()) { "Back closes the list" }
        check(focusedHasDescription("Emoji")) { "focus back on the emoji button; focused: ${focusedNodes()}" }
    }

    /** Locked: no Viewing page; "Watching in the same room" is on the panel, its page's Back returns to it, the next Back closes the panel. */
    @Test fun playerGroupRoom() = withPlayer("tv-player-group-room") {
        reachGroupButton()
        press("ok")
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Individual")).fetchSemanticsNodes().isEmpty()) { "no Group/Individual choices in the player" }
        choose("Watching in the same room")
        check(focusedHasText("Will")) { "the room page opens on the first member; focused: ${focusedNodes()}" }
        press("back")
        check(focusedHasText("Watching in the same room")) { "Back returns to the panel, on the line that opened the page; focused: ${focusedNodes()}" }
        press("back")
        settle(600)
        check(focusedIs("Will")) { "the next Back closes it, focus back on the button; focused: ${focusedNodes()}" }
    }

    /** Easy mode: who it's watched with is said beside the buttons, never a button. */
    @Test fun playerWithEasy() = withPlayer("tv-player-with-easy", easy = true) {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Group · Will")).fetchSemanticsNodes().isNotEmpty()) { "the chip's words show in easy mode, without Change" }
        repeat(6) { press("right") }
        check(!focusedHasText("Group · Will") && !focusedIs("Will")) { "but it never takes focus" }
    }

    /** The group's notes pop up over the video as playback reaches them: the first two, a few seconds in, not the later one. */
    @Test fun groupChatPopups() = shoot("tv-group-chat-popups", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += "notes"
    }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("The opening shot!")).fetchSemanticsNodes().isNotEmpty()) { "Will's note at 0:04 pops up" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Called it.")).fetchSemanticsNodes().isEmpty()) { "never one further on" }
    }) { c ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val chat = androidx.compose.runtime.remember { c.timelineChat(scope, live = false) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            chat.start("s1e2", 0) { true }
            kotlinx.coroutines.delay(100)
            for (s in 0..8L) chat.at(s * 1_000)
        }
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.DarkGray)) {
            dev.raven.tv.ui.player.PassingCards(chat, Modifier.align(androidx.compose.ui.Alignment.TopStart).padding(24.dp))
        }
    }

    /** The chat over a bright scene, ten seconds in: the corner with its cards, then the whole chat, the picture showing through. */
    @Test fun playerChatOverPicture() = shoot("tv-player-chat-over-picture", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "notereactions", "notereplies")
        c.refreshCompanionForTests()
    }, act = {
        settle(800)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("The opening shot!")).fetchSemanticsNodes().isNotEmpty()) { "what was said comes back" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-player-chat-over-picture-corner.png")
        press("right", "right", "right", "ok")
        settle(800)
        check(focusedHasDescription("Emoji")) { "the whole chat; focused: ${focusedNodes()}" }
    }) { c ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val chat = androidx.compose.runtime.remember { c.timelineChat(scope, live = false).also { it.start("s1e2", 10_000, null) { true } } }
        var whole by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(0xFFFDF3D8), androidx.compose.ui.graphics.Color(0xFF7FB3D9), androidx.compose.ui.graphics.Color(0xFFF2B880))))) {
            PlayerChat(c, null, null, chat, "Will", open = true, whole = whole, onShowAll = { whole = true }, onDone = {}, onTurn = {}, positionMs = { 10_000L })
        }
    }

    /** Group chat off in easy mode: no Chat button. */
    @Test fun playerGroupChatEasyOff() = groupChatPlayer("tv-player-group-chat-easy", easy = true) {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Chat")).fetchSemanticsNodes().isEmpty()) { "no chat in easy mode" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Chat", substring = true)).fetchSemanticsNodes().isEmpty()) { "no Chat button in easy mode" }
    }

    @Test fun playerControlsPlay() = playerControls("tv-player-controls-play")
    @Test fun playerControlsButton() = playerControls("tv-player-controls-audio", "right") { check(focusedHasText("Audio")) }
    @Test fun playerControlsSeek() = playerControls("tv-player-controls-seek", "up")
    private val sampleCast = listOf("Ada Marsh" to "Iris Vale", "Tom Okafor" to "The Projectionist", "Lena Brook" to "Night Clerk", "Sam Ito" to "Conductor", "Rui Costa" to "Ferryman", "June Hale" to "Archivist")
        .mapIndexed { i, (n, r) -> dev.raven.core.model.Person("p$i", n, r, imageTag = "t".takeIf { i % 3 != 1 }) }

    @Test fun personDialog() = shoot("tv-person-dialog") { c ->
        dev.raven.tv.ui.player.PersonDialog(c.server, sampleCast[1], null, onDismiss = {}, onOpenPage = {})
    }
    private fun sampleStrips(c: AppContainer, current: dev.raven.core.model.MediaItem): List<dev.raven.tv.ui.player.TitleStrip> {
        val art = { i: dev.raven.core.model.MediaItem -> c.server.imageUrl(current, dev.raven.core.model.ImageKind.BACKDROP, 320).takeIf { i.id.last() != '3' } }
        val extras = listOf("Trailer", "Making the reel", "Deleted scenes").mapIndexed { i, n -> dev.raven.core.model.MediaItem("x$i", n, dev.raven.core.model.ItemKind.MOVIE, extraType = if (i == 0) "Trailer" else "Behind the scenes", runtimeMs = 120_000L * (i + 1)) }
        val episodes = (1..6).map { n ->
            dev.raven.core.model.MediaItem("e$n", "Episode title $n", dev.raven.core.model.ItemKind.EPISODE, indexNumber = n, runtimeMs = 2_700_000,
                user = dev.raven.core.model.UserState(played = n < 2, positionMs = if (n == 4) 900_000 else 0))
        }
        return listOf(
            dev.raven.tv.ui.player.TitleStrip(dev.raven.tv.ui.player.EXTRAS, extras.map { dev.raven.tv.ui.player.TitleCard(it, it.name, it.extraType, art(it)) }) {},
            dev.raven.tv.ui.player.TitleStrip("Season 1", episodes.map { dev.raven.tv.ui.player.TitleCard(it, it.name, "Episode ${it.indexNumber}", art(it), now = it.id == "e2") }, start = 1) {},
        )
    }

    private val sampleChapters = listOf("Opening", "The letter", "Night train", "Crossing", "The reel", "Morning", "Credits")
        .mapIndexed { i, n -> dev.raven.core.model.Chapter(i * 400_000L, n) }

    @androidx.compose.runtime.Composable
    private fun sampleChoices(sound: dev.raven.core.playback.SoundMode = dev.raven.core.playback.SoundMode.NIGHT, audioDelay: Int = 100) = dev.raven.tv.ui.player.PlayerChoices(
        speed = 1f, onSpeed = {},
        sound = sound, defaultSound = dev.raven.core.playback.SoundMode.CLEARER_DIALOGUE, onSound = {}, onSoundAsDefault = {},
        sleepAt = null, sleepAtEnd = false, onSleep = { _, _ -> },
        subtitleOffsetMs = 0, onSubtitleOffset = {},
        audioDelayMs = audioDelay, defaultAudioDelayMs = 0, onAudioDelay = {}, onAudioDelayAsDefault = {},
        frameRate = dev.raven.core.playback.FrameRateMatch.ALWAYS, defaultFrameRate = dev.raven.core.playback.FrameRateMatch.SEAMLESS,
        refreshNote = dev.raven.tv.ui.player.refreshNote(23.976f, 59.94f),
        pages = listOf("Speakers", "Second subtitles", "Find subtitles", "Start a Live Group Session").map { it to { _: () -> Unit -> androidx.tv.material3.OutlinedButton(onClick = {}) { androidx.tv.material3.Text("$it page") } } },
    )

    /** The More panel over the video, opened on [tab]. */
    private fun moreSheet(name: String, tab: String, vararg keys: String, check: () -> Unit = {}) = shoot(name, act = { press(*keys); check() }) { c ->
        val item by androidx.compose.runtime.produceState<dev.raven.core.model.MediaItem?>(null) { value = c.server.getItem("s1e2") }
        item?.let { current ->
            val playing = current.copy(kind = dev.raven.core.model.ItemKind.EPISODE, chapters = sampleChapters, people = sampleCast)
            Box(Modifier.fillMaxSize()) {
                coil3.compose.AsyncImage(c.server.imageUrl(current, dev.raven.core.model.ImageKind.BACKDROP, 1920), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                dev.raven.tv.ui.player.MoreSheet(
                    dev.raven.tv.ui.player.moreTabs(
                        current = playing,
                        titleStrips = sampleStrips(c, current),
                        cast = sampleCast,
                        chapterImage = { i -> c.server.imageUrl(current, dev.raven.core.model.ImageKind.BACKDROP, 320).takeIf { i % 3 != 2 } },
                        personImage = { p -> c.server.imageUrl(current, dev.raven.core.model.ImageKind.PRIMARY, 300).takeIf { p.imageTag != null } },
                        position = { 1_260_000L },
                        onChapter = {}, onPerson = {},
                        choices = sampleChoices(),
                    ),
                    initial = tab, onTab = {},
                    modifier = Modifier.align(androidx.compose.ui.Alignment.BottomStart),
                )
            }
        }
    }

    /** A page's cutout in the default look: in the scene (no outline, graded toward the title's colour, light wrapping its edges, its feet fading). */
    @Test fun titleCutoutInTheScene() = shoot("tv-title-cutout-scene") { c ->
        val figure = javaClass.getResource("/art/cutout-1.png")?.let { java.io.File(it.toURI()).path }
        Box(Modifier.fillMaxSize()) {
            coil3.compose.AsyncImage(javaClass.getResource("/art/series-1-backdrop.jpg")?.let { java.io.File(it.toURI()).path }, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f)))
            if (figure != null) dev.raven.showviews.look.TitleCutout(
                figure, androidx.compose.ui.graphics.Color(0xFFE0703A),
                Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(end = 64.dp).fillMaxSize(0.8f), still = true,
            )
        }
    }

    /** Settings → More → a page: focus goes into the page, and Back (one press) returns to its chip. */
    @Test fun moreSettingsPageFocus() = moreSheet("tv-more-settings-page", "settings", "down") {
        // ▼ lands on whichever More chip sits under the focused one (it moves with the theme's type), then ◀ along the row.
        val inMore = { listOf("Speakers", "Second subtitles", "Find subtitles", "Live Group").any { focusedHasText(it) } }
        repeat(12) { if (!inMore()) press("down") }
        repeat(4) { if (!focusedHasText("Speakers")) press("left") }
        check(focusedHasText("Speakers")) { "should reach the Speakers chip" }
        press("ok")
        settle(600)
        check(focusedHasText("Speakers page")) { "focus should be inside the page" }
        press("back")
        settle(600)
        check(focusedHasText("Speakers")) { "one Back should return to the Speakers chip; focused: " + compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() } + " / page shown: " + compose.onAllNodes(androidx.compose.ui.test.hasText("Speakers page")).fetchSemanticsNodes().size }
    }

    /** One Back press from inside More reaches the player's handler (it used to take two). */
    @Test fun moreOneBack() {
        var closed = 0
        shoot("tv-more-one-back", act = {
            press("down")
            press("back")
            check(closed == 1) { "one Back should close More, closed=$closed" }
        }) { c ->
            val item by androidx.compose.runtime.produceState<dev.raven.core.model.MediaItem?>(null) { value = c.server.getItem("s1e2") }
            item?.let { current ->
                Box(Modifier.fillMaxSize().onKeyEvent { e ->
                    if (e.key != androidx.compose.ui.input.key.Key.Back) return@onKeyEvent false
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) closed++
                    true
                }) {
                    dev.raven.tv.ui.player.MoreSheet(
                        dev.raven.tv.ui.player.moreTabs(
                            current = current.copy(kind = dev.raven.core.model.ItemKind.EPISODE, chapters = sampleChapters), titleStrips = sampleStrips(c, current), cast = emptyList(),
                            chapterImage = { null }, personImage = { null }, position = { 0L }, onChapter = {}, onPerson = {}, choices = sampleChoices(),
                        ),
                        initial = "siblings", onTab = {}, modifier = Modifier.align(androidx.compose.ui.Alignment.BottomStart),
                    )
                }
            }
        }
    }

    @Test fun moreEpisodes() = moreSheet("tv-more-episodes", "siblings", "down") { check(focusedHasText("Now")) }
    /** The season goes round: ◀ on the first episode lands on the last. */
    @Test fun moreEpisodesWrap() = moreSheet("tv-more-episodes-wrap", "siblings", "down", "left", "left") { check(focusedHasText("Episode title 6")) }
    @Test fun moreChapters() = moreSheet("tv-more-chapters", "chapters", "down") { check(focusedHasText("Now")) }
    @Test fun moreCast() = moreSheet("tv-more-cast", "cast", "down")
    @Test fun moreExtras() = moreSheet("tv-more-extras", "extras", "down")
    /** Lower down the Settings tab: the refresh rate for this playback, with what it looks like now. */
    @Test fun moreSettingsRefresh() = moreSheet("tv-more-settings-refresh", "settings", "down", "down", "down", "down", "down", "down", "down") {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("23.976 fps at 59.94 Hz: slight judder")).fetchSemanticsNodes().isNotEmpty())
    }
    @Test fun refreshRateInfo() = shoot("tv-refresh-rate-info") { _ -> dev.raven.tv.ui.settings.RefreshRateInfo {} }
    @Test fun moreSettings() = moreSheet("tv-more-settings", "settings", "down") { check(focusedHasText("Normal")) }
    /** ◀▶ on the tabs shows each one as it's reached. */
    @Test fun moreTabsMove() = moreSheet("tv-more-tabs-move", "settings", "right") { check(compose.onAllNodes(androidx.compose.ui.test.hasText("Crossing")).fetchSemanticsNodes().isNotEmpty()) }


    /**
     * Steps the clock until [cond] holds (lists that load on other threads, slow on a cold test
     * process), giving real time too: about 20 s at most; fails saying [what].
     */
    private fun settleUntil(what: String, cond: () -> Boolean) {
        repeat(100) { if (cond()) return; Thread.sleep(150); settle(100) }
        check(cond()) { what }
    }
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    /**
     * Moves the test clock on [ms] in steps of 100 ms, giving work on real threads (settings being
     * saved, the fake server answering) a moment between steps, so a check after it never races that
     * work. Use it for every wait; a bare `advanceTimeBy` made checks flaky on slower machines.
     */
    private fun settle(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(100L, left)
            compose.mainClock.advanceTimeBy(step)
            Thread.sleep(5)
            compose.waitForIdle()
            left -= step
        }
    }

    private fun press(vararg keys: String) {
        keys.forEach { name ->
            val k = when (name) { "ok" -> androidx.compose.ui.input.key.Key.DirectionCenter; "ff" -> androidx.compose.ui.input.key.Key.MediaFastForward; "rw" -> androidx.compose.ui.input.key.Key.MediaRewind; "menu" -> androidx.compose.ui.input.key.Key.Menu; "back" -> androidx.compose.ui.input.key.Key.Back; "up" -> androidx.compose.ui.input.key.Key.DirectionUp; "down" -> androidx.compose.ui.input.key.Key.DirectionDown; "left" -> androidx.compose.ui.input.key.Key.DirectionLeft; else -> androidx.compose.ui.input.key.Key.DirectionRight }
            // With a dialog open, keys go to it (the topmost window).
            val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot())
            (if (roots.fetchSemanticsNodes().size > 1) roots[roots.fetchSemanticsNodes().size - 1] else compose.onRoot()).performKeyInput { pressKey(k) }
            compose.mainClock.advanceTimeBy(400)
            compose.waitForIdle()
        }
    }

    /**
     * Where focus sits once it has come to rest: rows are placed (and focus asked for) over several
     * frames, some of it after work off the test's clock, so one read can catch a row mid-move.
     * Steps the clock until the focused node's bounds hold for three steps running (5 s at most).
     */
    private fun steadyFocus(): androidx.compose.ui.geometry.Rect {
        fun read() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
        var last = read()
        var same = 0
        repeat(50) {
            if (same >= 3 && last != null) return last!!
            Thread.sleep(20) // lets work on other threads (settings, loads) land between steps
            settle(100)
            compose.waitForIdle()
            val now = read()
            if (now != null && now == last) same++ else { same = 0; last = now }
        }
        return checkNotNull(last) { "nothing has focus" }
    }

    /** Whether the menu is open: its "Customize this page" stop ("Customize" on the Top bar) is on screen. */
    private fun menuOpen() = compose.onAllNodes(androidx.compose.ui.test.hasText("Customize this page") or androidx.compose.ui.test.hasText("Customize")).fetchSemanticsNodes().isNotEmpty()

    private fun focusedHasDescription(text: String) =
        compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription(text, substring = false)).fetchSemanticsNodes().isNotEmpty()

    private fun textMatches(r: Regex) =
        compose.onAllNodes(androidx.compose.ui.test.hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
            .any { n -> n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.any { r.matches(it.text) } == true }

    /** The focused thing has a line that reads exactly [text]. */
    private fun focusedExact(text: String) =
        compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText(text, substring = false), useUnmergedTree = false)
            .fetchSemanticsNodes().isNotEmpty()

    private fun focusedHasText(text: String) =
        compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText(text, substring = true, ignoreCase = false), useUnmergedTree = false)
            .fetchSemanticsNodes().isNotEmpty()

    private fun menuShot(name: String, menu: dev.raven.core.pages.TvMenuStyle, check: () -> Unit) =
        shoot(name, { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenu = menu)) }, act = check) { c ->
            WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
        }

    /** Over full-screen artwork the bar shows on the first row only: never on the last one, and Down there stays on the page. */
    @Test fun topBarFirstRowOnly() = menuShot("tv-home-bar-last-row", dev.raven.core.pages.TvMenuStyle.TOP) {
        press("up")
        check(focusedHasText("Home")) { "Up from the first row reaches the bar; focused: ${focusedNodes()}" }
        press("down")
        check(!focusedHasText("Home")) { "Down goes back to the page" }
        press("down")
        check(!menuOpen()) { "the other rows have no bar" }
        press("down", "down", "down", "down")
        check(!menuOpen() && somethingFocused()) { "Down on the last row stays on the page; focused: ${focusedNodes()}" }
    }

    /** Menu on a middle row brings the bar in at the top. */
    @Test fun menuKeyMidRow() = menuShot("tv-home-menu-key", dev.raven.core.pages.TvMenuStyle.TOP) {
        press("down", "menu")
        org.junit.Assert.assertTrue("Menu on a middle row focuses the bar", focusedHasText("Home"))
        press("menu")
        org.junit.Assert.assertFalse("Menu again goes back", focusedHasText("Home"))
    }

    /** A dial arranged by the user: empty spots are skipped when stepping out along a spoke. */
    @Test fun dialArranged() = shoot("tv-home-dial-arranged", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(
            tvMenu = dev.raven.core.pages.TvMenuStyle.RADIAL,
            tvDialStops = listOf("home", null, null, "settings", null, null, null, null, "search"),
        ))
    }, act = {
        press("up", "up")
        compose.onNodeWithText("Home").assertExists()
        press("up")
        compose.onNodeWithText("Search").assertExists()
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    private fun stopsEditor(name: String, prefs: dev.raven.core.pages.DisplayPrefs) = shoot(name) { c ->
        val libraries by androidx.compose.runtime.produceState(emptyList<dev.raven.core.model.MediaItem>()) { value = c.server.views() }
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, libraries, listOf(dev.raven.core.pages.CustomPage("pg1", "Friday night")), dev.raven.tv.ui.home.MenuActions(), current = "")
        dev.raven.tv.ui.settings.MenuStopsEditor(prefs, catalog) {}
    }

    @Test fun menuStopsDial() = stopsEditor("tv-menu-stops-dial", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.RADIAL))
    @Test fun menuStopsList() = stopsEditor("tv-menu-stops-list", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT))

    // Menu groups, More and pinned playlists.
    private fun library(id: String, name: String, kind: dev.raven.core.model.CollectionKind) =
        dev.raven.core.model.MediaItem(id, name, dev.raven.core.model.ItemKind.LIBRARY, collection = kind)
    private val groupLibraries = listOf(
        library("m", "Movies", dev.raven.core.model.CollectionKind.MOVIES),
        library("t", "TV Shows", dev.raven.core.model.CollectionKind.TV_SHOWS),
        library("a1", "Anime Movies", dev.raven.core.model.CollectionKind.MOVIES),
        library("a2", "Anime TV Shows", dev.raven.core.model.CollectionKind.TV_SHOWS),
        library("k1", "Kids Movies", dev.raven.core.model.CollectionKind.MOVIES),
        library("k2", "Kids TV Shows", dev.raven.core.model.CollectionKind.TV_SHOWS),
        library("c", "Collections", dev.raven.core.model.CollectionKind.BOX_SETS),
    )
    private val animeGroup = dev.raven.core.pages.MenuGroup("anime", "Anime", listOf("library:a1", "library:a2"))

    /** On a page in a group (Anime TV Shows), the rail shows the group open with that page's stop marked; focus lands on it. */
    @Test fun railGroupOpen() = shoot("tv-menu-group-open", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT, tvMenuGroups = listOf(animeGroup)))
    }, act = {
        press("left")
        check(focusedHasText("TV Shows")) { "the rail should open on the page's own stop inside its group" }
    }) { c ->
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, groupLibraries, emptyList(), dev.raven.tv.ui.home.MenuActions(), current = "")
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("a2"), overlay = false) {
                val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                androidx.tv.material3.Button(onClick = {}, modifier = Modifier.padding(200.dp).focusRequester(focus)) { androidx.tv.material3.Text("Anime TV Shows page") }
                androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            }
        }
    }

    /** OK on a group in the rail opens it in place and focus goes to its first stop, with the rail still open. */
    @Test fun railGroupOpensOnOk() = shoot("tv-menu-group-ok", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT, tvMenuGroups = listOf(animeGroup)))
    }, act = {
        press("left", "down", "down")
        check(focusedHasText("Anime")) { "Down twice from Movies should reach the Anime group" }
        press("ok")
        settle(600)
        val anime = compose.onAllNodes(androidx.compose.ui.test.hasText("Anime", substring = true)).fetchSemanticsNodes().first().boundsInRoot
        val focused = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
        check(focused.isNotEmpty()) { "focus was lost" }
        check(focusedHasText("Movies") && focused.first().boundsInRoot.top > anime.top) { "focus should be on the group's first stop, under it: ${focused.first().boundsInRoot} vs $anime" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("TV Shows", substring = true)).fetchSemanticsNodes().size >= 2) { "the group should still be open in the rail" }
    }) { c ->
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, groupLibraries, emptyList(), dev.raven.tv.ui.home.MenuActions(), current = "")
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("m"), overlay = false) {
                val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                androidx.tv.material3.Button(onClick = {}, modifier = Modifier.padding(200.dp).focusRequester(focus)) { androidx.tv.material3.Text("Movies page") }
                androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            }
        }
    }

    /** Admins: the server's Raven Companion with a newer version waiting; Restart asks first. */
    @Test fun companionUpdateWaiting() = shoot("tv-companion-update", { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += "updates"
        c.refreshCompanionForTests()
        c.refreshAccount()
    }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("0.1.0.72 waiting for a restart", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "The waiting update should show" }
        // Down past the app's own rows and "Check for updates now" to the restart, then OK.
        repeat(10) { if (!focusedHasText("Restart the server now")) press("down") }
        check(focusedHasText("Restart the server now")) { "The restart line should be reachable with the D-pad" }
        press("ok")
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Restart the server now?")).fetchSemanticsNodes().isNotEmpty()) { "Restart should ask first" }
        check(focusedHasText("Not now")) { "The question should open on Not now" }
    }) { c -> dev.raven.tv.ui.settings.UpdatesScreen(c.updater, c) }

    /** Your pages sits in the menu like any top-level page: it opens on its first tile and Left reaches the menu. */
    @Test fun yourPagesInMenu() = shoot("tv-your-pages", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT))
    }, act = {
        check(focusedHasText("New page")) { "Your pages should open on its first tile" }
        press("left")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); compose.waitForIdle()
        // Your pages is kept in More by default: the menu opens on More, marked as where you are.
        check(focusedHasText("More")) { "Left from Your pages should reach the menu at More" }
    }) { c ->
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, groupLibraries, emptyList(), dev.raven.tv.ui.home.MenuActions(onPages = {}), current = "")
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.PAGES, overlay = false) {
                dev.raven.tv.ui.pages.PagesScreen(c) { _, _ -> }
            }
        }
    }

    /** The More page: what's kept out of the menu (Collections, Your pages, Watch together, Switch user…) as large tiles. */
    @Test fun morePage() = shoot("tv-more-page", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT, tvMenuGroups = listOf(animeGroup)))
    }) { c ->
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, groupLibraries, emptyList(), dev.raven.tv.ui.home.MenuActions(onChannels = {}), current = "")
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
            dev.raven.tv.ui.home.MoreScreen()
        }
    }

    /** Menu stops: suggested groups at the top, then the stops in the menu, in More and hidden. */
    @Test fun menuStopsSuggestion() = shoot("tv-menu-stops-suggestion", act = {
        check(focusedHasText("Create group")) { "the first suggestion's button should have focus; focused: " + compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() } }
    }) { _ ->
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, groupLibraries, emptyList(), dev.raven.tv.ui.home.MenuActions(), current = "")
        dev.raven.tv.ui.settings.MenuStopsEditor(dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT), catalog) {}
    }

    /** A playlist pinned to Home is one of its sections: changing to it shows the playlist's page, the label saying so. */
    @Test fun homePinnedPlaylist() = shoot("tv-home-pinned-playlist", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(homePlaylists = mapOf("p1" to "Rainy day")))
    }, act = {
        settle(500)
        channel()
        settle(1_000)
        check(labelSays("Home, Rainy day")) { "the label should say Rainy day" }
        check(somethingFocused()) { "focus should be on the playlist's page" }
    }) { c ->
        HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {},
            playlistPage = { id, header ->
                dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, id, onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists, header = header)
            })
    }

    /** The fade-in bar appears when you move up past the top (Back is left alone). */
    @Test fun fadeOnEdge() = menuShot("tv-home-full-art-fade", dev.raven.core.pages.TvMenuStyle.FADE) {
        press("up")
        org.junit.Assert.assertTrue(focusedHasText("Home"))
    }

    /** Up opens the dial; Up, Up walks out the top spoke to the second ring; Right swings to its right stop. */
    @Test fun dialRings() = menuShot("tv-home-full-art-radial", dev.raven.core.pages.TvMenuStyle.RADIAL) {
        press("up")
        compose.onNodeWithText("▲ ▶ ▼ ◀").assertExists()
        press("up")
        compose.onNodeWithText("Search").assertExists()
        press("up")
        // Ring two by default: Shows up, More to its right (Your pages, Watch together and the rest live there now).
        compose.onNodeWithText("Shows").assertExists()
        press("right")
        compose.onNodeWithText("More").assertExists()
    }

    @Test fun homeFullArtLeft() = fullArt(dev.raven.core.pages.TvMenuStyle.LEFT)
    @Test fun homeFullArtRight() = fullArt(dev.raven.core.pages.TvMenuStyle.RIGHT)
    @Test fun homeFullArtTop() = fullArt(dev.raven.core.pages.TvMenuStyle.TOP)

    @Test fun home() = shoot("tv-home", { c -> customize(c); c.displaySettings.savePrefs("user-1", rowsHome) }) { c ->
        HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}, customPages = listOf(dev.raven.core.pages.CustomPage("pg1", "Friday night")))
    }

    @Test fun homeArtRows() = shoot("tv-home-art-rows", { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
        val rows = c.server.homeRows()
        c.displaySettings.save("user-1", rows[0], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.CRESSIDA))
        c.displaySettings.save("user-1", rows[1], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.LIGHTNING))
    }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** Rows of different styles one under another, on a tall canvas so the whole page shows. */
    @Test
    @Config(qualifiers = "w960dp-h1500dp-land-television-night-xhdpi")
    fun homeMixedRows() = shoot("tv-home-mixed-rows", { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
        val rows = c.server.homeRows()
        c.displaySettings.save("user-1", rows[1], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.FILM_STRIP))
        c.displaySettings.save("user-1", rows[2], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.CRESSIDA))
    }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    @Test
    @Config(qualifiers = "w960dp-h1500dp-land-television-night-xhdpi")
    fun homeMixedRows2() = shoot("tv-home-mixed-rows-2", { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
        val rows = c.server.homeRows()
        c.displaySettings.save("user-1", rows[0], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.POSTER, size = dev.raven.core.rows.RowSize.SMALL))
        c.displaySettings.save("user-1", rows[1], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.LIGHTNING))
        c.displaySettings.save("user-1", rows[2], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, size = dev.raven.core.rows.RowSize.LARGE))
    }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** The first row with its cards hidden: its title's picture behind the page, the caption over it. */
    @Test fun homeCardsHidden() = shoot("tv-home-cards-hidden", { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
        val rows = c.server.homeRows()
        c.displaySettings.save("user-1", rows[0], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, cards = false))
    }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** A cards-hidden row takes the row's effects: the browsing effect lands on the title showing, and only on it. */
    @Test fun cardsHiddenSpark() {
        val fx = dev.raven.tv.ui.effects.CardFx(dev.raven.core.effects.ClickEffect.POP, dev.raven.core.effects.CardSpark.FIREWORKS, 1f).apply { holdAt = 0.35f }
        lateinit var row: dev.raven.core.rows.MediaRow
        shoot("tv-cards-hidden-spark", { c -> row = c.server.homeRows().first { it.items.size > 1 } }, act = {
            compose.runOnIdle {
                check(fx.shown.toList() == listOf(row.items[0].id)) { "sparks should pick only the title showing, got ${fx.shown.toList()}" }
                fx.sparking[row.items[0].id] = 7L
            }
        }) { c ->
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.effects.LocalCardFx provides fx) {
                dev.raven.tv.ui.rows.CardlessRow(
                    row, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, cards = false), c.server,
                    dev.raven.tv.ui.rows.RowActions({}, {}, {}, {}), index = 0, onIndexChange = {}, onActiveChange = {},
                    expanded = true, onArtwork = {},
                )
            }
        }
    }

    /** A cards-hidden row's caption follows the row's own choices: details and overview off leave the title alone. */
    @Test fun cardsHiddenFollowsRowOptions() {
        lateinit var row: dev.raven.core.rows.MediaRow
        shoot("tv-cards-hidden-row-options", { c -> row = c.server.homeRows().first { r -> r.items.any { it.overview != null && it.productionYear != null } } }, act = {
            val item = row.items[0]
            compose.onNodeWithText(item.displayTitle).assertExists()
            item.overview?.let { check(compose.onAllNodesWithText(it.take(20), substring = true).fetchSemanticsNodes().isEmpty()) { "overview should be off" } }
            item.productionYear?.let { check(compose.onAllNodesWithText(it.toString(), substring = true).fetchSemanticsNodes().isEmpty()) { "details should be off" } }
        }) { c ->
            dev.raven.tv.ui.rows.CardlessRow(
                row, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, cards = false,
                    showcase = dev.raven.core.rows.ShowcaseOptions(showLogo = false, showDetails = false, showOverview = false)), c.server,
                dev.raven.tv.ui.rows.RowActions({}, {}, {}, {}), index = 0, onIndexChange = {}, onActiveChange = {},
                expanded = true, onArtwork = {},
            )
        }
    }

    /** A cards-hidden row's options offer its caption's choices, each saying when What's shown keeps it off. */
    @Test fun rowOptionsSayWhatsShown() {
        lateinit var row: dev.raven.core.rows.MediaRow
        shoot("tv-row-options-whats-shown", { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(overview = false, logos = false))
            row = c.server.homeRows().first()
        }, act = {
            compose.onNodeWithText("Show overview").assertExists()
            check(compose.onAllNodesWithText("Off in What's shown").fetchSemanticsNodes().size >= 2) { "logo and overview should say What's shown keeps them off" }
        }) { _ ->
            dev.raven.tv.ui.rows.RowSettingsDialog(row, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, cards = false), onChange = {}, onDismiss = {})
        }
    }

    /**
     * A cards-hidden row keeps its place across opening a title and coming Back (the page leaves and
     * returns as the navigation's back stack does): it used to start again at its first title.
     */
    @Test fun cardsHiddenKeepsPlaceAfterBack() {
        var shown by androidx.compose.runtime.mutableStateOf(true)
        shoot("tv-cards-hidden-back", { c ->
            c.displaySettings.savePrefs("user-1", rowsHome)
            val rows = c.server.homeRows()
            c.displaySettings.save("user-1", rows[0], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, cards = false))
        }, act = {
            press("right")
            settle(600)
            check(shows("2 / ")) { "a step along the row" }
            compose.runOnIdle { shown = false }
            settle(400)
            compose.runOnIdle { shown = true }
            settle(1_500)
            check(shows("2 / ")) { "back on the page, the row is where it was" }
        }) { c ->
            val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            if (shown) holder.SaveableStateProvider("home") {
                WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
            }
        }
    }

    /** Down from a cards-hidden row to the next: nothing of it may be left over the row below. */
    @Test fun cardsHiddenThenDown() = shoot("tv-cards-hidden-then-down", { c ->
        c.displaySettings.savePrefs("user-1", rowsHome)
        val rows = c.server.homeRows()
        c.displaySettings.save("user-1", rows[0], dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, cards = false))
    }, act = { press("down") }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /**
     * Rows one at a time, two cards-hidden rows: moving between them never draws either as a banner
     * (its title over a strip of its artwork), not even for a frame while the page slides.
     */
    @Test fun cardsHiddenRowsNeverBanner() {
        lateinit var titles: List<String>
        shoot("tv-cards-hidden-no-banner", { c ->
            c.displaySettings.savePrefs("user-1", rowsHome)
            val rows = c.server.homeRows().filter { it.items.isNotEmpty() }
            titles = rows.take(2).map { dev.raven.testing.sayEnglish(it.title) }
            rows.take(2).forEach { c.displaySettings.save("user-1", it, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, cards = false)) }
        }, act = {
            settle(800)
            fun noBanner(at: String) {
                // A banner shows the row's name on its own; the screen's caption says "<row>  ·  n / N".
                titles.forEach { t ->
                    check(compose.onAllNodes(androidx.compose.ui.test.hasText(t, substring = false), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) { "\"$t\" drawn as a banner $at" }
                }
            }
            noBanner("at the start")
            compose.mainClock.autoAdvance = false
            for ((name, key) in listOf("down" to androidx.compose.ui.input.key.Key.DirectionDown, "up" to androidx.compose.ui.input.key.Key.DirectionUp)) {
                compose.onRoot().performKeyInput { pressKey(key) }
                repeat(40) { i -> compose.mainClock.advanceTimeByFrame(); noBanner("$i frames after $name") }
            }
            compose.mainClock.autoAdvance = true
        }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }
    }

    /** Now Playing on TV: the cover beside the song, the controls (Play/Pause focused), then what's up next. */
    @Test fun nowPlaying() {
        lateinit var player: dev.raven.testing.FakeListening
        shoot("tv-now-playing", setup = { c ->
            player = dev.raven.testing.FakeListening(
                dev.raven.core.music.ListenState(c.server.albumTracks("al1"), index = 1, playing = true, durationMs = 197_000, repeat = dev.raven.core.music.Repeat.ALL),
                position = 72_000,
            )
        }, act = {
            settle(500)
            check(focusedHasText("Pause")) { "Play/Pause should take focus" }
            // Right to Next and OK; Right again stays among the controls (to Repeat), never into the list.
            press("right", "ok")
            check("next" in player.asked) { player.asked.toString() }
        }) { c -> dev.raven.tv.ui.music.NowPlayingScreen(player, c.server, onBack = {}) }
    }

    /** Now Playing for an audiobook on TV: skips, speed and sleep, and its chapters. */
    @Test fun nowPlayingBook() {
        val book = dev.raven.core.model.MediaItem(
            "ab1", "The Long Reel", dev.raven.core.model.ItemKind.AUDIOBOOK, runtimeMs = 9_000_000, artists = listOf("Ada Lumen"),
            chapters = listOf("Prologue", "The Booth", "Changeover", "House Lights").mapIndexed { i, n -> dev.raven.core.model.Chapter(i * 1_800_000L, n) },
        )
        val player = dev.raven.testing.FakeListening(dev.raven.core.music.ListenState(listOf(book), 0, playing = true, durationMs = 9_000_000, speed = 1.25f), position = 2_400_000)
        val marks = dev.raven.testing.FakeBookmarks(mapOf("ab1" to listOf(dev.raven.core.music.Bookmark("m1", 4_300_000, "The projectionist's confession"))))
        shoot("tv-now-playing-book", act = {
            settle(500)
            press("right", "right", "ok")
            check("skip by 30000" in player.asked) { player.asked.toString() }
            compose.onNodeWithText("Bookmark").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            compose.waitForIdle()
            check(marks.all.value["ab1"]!!.size == 2) { marks.all.value.toString() }
        }) { c -> dev.raven.tv.ui.music.NowPlayingScreen(player, c.server, onBack = {}, bookmarkStore = marks) }
    }

    @Test fun settingsHub() = shoot("tv-settings-hub") { _ ->
        fun links(vararg l: Pair<String, String>) = l.map { (label, detail) -> dev.raven.tv.ui.settings.SettingsLink(label, detail) {} }
        dev.raven.tv.ui.settings.SettingsHubScreen(
            listOf(
                dev.raven.tv.ui.settings.SettingsSection(null, links("Picture & Sound" to "Sound · speakers · frame rate · formats", "Subtitles" to "Size · color · background", "Display" to "Home · menu · colors · screensaver", "While watching" to "Recaps · credits · spoilers · theme music")),
                dev.raven.tv.ui.settings.SettingsSection("Account & servers", links("Switch user" to "Other users, servers and PINs", "Sign out" to "http://jellyfin.local:8096")),
                dev.raven.tv.ui.settings.SettingsSection("About", links("Updates" to "Raven 0.0.0-dev.18")),
            ),
        )
    }

    @Test fun pageEditor() = shoot("tv-page-editor", ::customize) { c ->
        val vm = viewModel { RowsViewModel(PageKeys.HOME, c.server::homeRows, c.displaySettings, c.server) }
        PageEditor("Home", vm, c.server, null) {}
    }

    @Test fun rowBuilder() = shoot("tv-row-builder") { c -> RowBuilder(c.server, null, null, onSave = { _, _ -> }, onDismiss = {}) }

    /** A row's filter with the remote: several genres ticked in one panel, then what it's filled from changed to a collection. */
    @Test fun rowBuilderLines() {
        var saved: dev.raven.core.pages.RowSource? = null
        shoot("tv-row-builder-genres", act = {
            check(focusedHasText("Contents")) { "starts on what it's filled from: ${focusedNodes()}" }
            press("down", "ok"); settle(500)
            check(panelOpen()) { "the kinds, beside their line: ${focusedNodes()}" }
            press("down", "ok", "down", "ok", "back"); settle(700)
            check(panelClosed() && focusedHasText("Movies and Shows")) { "both, on the line: ${focusedNodes()}" }
            chooseExactly("Save"); settle(300)
            check((saved as? dev.raven.core.pages.RowSource.Query)?.query?.types == listOf(ItemKind.MOVIE, ItemKind.SERIES)) { "saved: $saved" }
            press("up", "ok"); settle(500); press("down", "ok"); settle(800)
            check(focusedHasText("Collection") && !shows("Genres")) { "a collection instead: ${focusedNodes()}" }
        }) { c -> RowBuilder(c.server, null, null, onSave = { s, _ -> saved = s }, onDismiss = {}) }
    }

    /** Display: Customize first, then Easy mode, the menu and this TV; how it all looks now at the side. Nothing of a page's look is here. */
    @Test fun displaySettings() {
        var customize = false
        var profile = false
        shoot("tv-display-settings", { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(DisplayPrefs(), dev.raven.core.pages.AppStyle.PAPER).copy(tvMenu = dev.raven.core.pages.TvMenuStyle.RADIAL, tvAmbientMinutes = 10))
        }, act = {
            check(focusedHasText("Customize")) { "it opens on Customize; focused: ${focusedNodes()}" }
            check(shows("Paper (Custom)") && shows("Easy mode") && shows("Text size") && shows("Main menu")) { "the style in use at the side, the menu here" }
            check(listOf("Theme", "Default layout", "What's shown", "Details pages", "Accent color").none { shows(it) }) { "what a page looks like is in Customize" }
            press("ok"); settle(200)
            check(customize) { "Customize opens" }
            line("Menu stops")
            line("Screensaver")
            check(focusedHasText("10 min")) { "focused: ${focusedNodes()}" }
            press("down"); check(focusedHasText("Keyboard")) { "focused: ${focusedNodes()}" }
            press("down"); press("ok"); settle(200)
            check(profile) { "Display profile opens; focused: ${focusedNodes()}" }
            wholeScreen("tv-display-settings-end")
            repeat(20) { press("up") }
        }) { c -> DisplaySettingsScreen(c, onCustomize = { customize = true }, onProfile = { profile = true }) }
    }

    /** Text size, under Easy mode: OK steps Standard, Large, Larger; Easy mode alone shows Large. */
    @Test fun textSizeSetting() = shoot("tv-text-size", act = {
        fun size() = kotlinx.coroutines.runBlocking { made.last().displaySettings.prefs("user-1").first() }.textSize
        press("down", "down")
        check(focusedHasText("Text size") && focusedHasText("Standard")) { "focused: ${focusedNodes()}" }
        press("ok"); settle(400)
        check(focusedHasText("Large") && size() == dev.raven.core.pages.TextSize.LARGE) { "focused: ${focusedNodes()}" }
        press("ok"); settle(400)
        check(focusedHasText("Larger") && size() == dev.raven.core.pages.TextSize.LARGER) { "focused: ${focusedNodes()}" }
    }) { c -> DisplaySettingsScreen(c) }

    /** The largest text on the pages most used. */
    @Test fun textLargerHome() = steadyRows("tv-text-larger-home", steadyHome.copy(textSize = dev.raven.core.pages.TextSize.LARGER))
    @Test fun textLargerLibrary() = steadyList("-text-larger", rowsLibrary.copy(textSize = dev.raven.core.pages.TextSize.LARGER))
    @Test fun textLargerDetails() = sidePanel("tv-text-larger-details", "s1e2", prefs = { it.copy(textSize = dev.raven.core.pages.TextSize.LARGER) })

    // ---- Styles (docs/features/styles.md) ----

    /** Paper with two changes since (the menu, a page of its own): one line in Customize, opening the panel with an Undo for each. */
    @Test fun styleChanges() = shoot("tv-style-changes", { c ->
        val paper = dev.raven.core.pages.Styles.pick(DisplayPrefs(), dev.raven.core.pages.AppStyle.PAPER)
        c.displaySettings.savePrefs("user-1", paper.copy(
            tvMenu = dev.raven.core.pages.TvMenuStyle.RADIAL,
            pageLooks = mapOf(PageKeys.HOME to dev.raven.core.pages.PageLook(arrangement = dev.raven.core.pages.PageArrangement.STACKED)),
        ))
    }, act = {
        line("2 changes from Paper")
        press("ok"); settle(600)
        check(shows("Back to Paper…") && shows("Its own layout")) { "the panel lists them, with the way back to the style" }
        check(focusedHasText("Every page") && focusedHasText("1 setting") && !shows("Dial")) { "it opens on the first group, folded; focused: ${focusedNodes()}" }
        press("ok"); settle(400); press("down")
        check(focusedHasText("Menu") && focusedHasText("Dial")) { "unfolded, the setting with what it is now; focused: ${focusedNodes()}" }
        press("ok"); settle(600)
        check(!shows("Dial")) { "Undo puts the menu back as Paper has it" }
        check(focusedHasText("Home") && focusedHasText("Its own layout")) { "that group is gone: focus goes to the next; focused: ${focusedNodes()}" }
        press("ok"); settle(400); press("down"); press("ok"); settle(1200)
        check(!shows("from Paper") && focusedHasText("Paper")) { "nothing left: the panel closes and Style has focus; focused: ${focusedNodes()}" }
    }) { c -> OpenCustomize(c, PageKeys.HOME) }

    /** On Archive, a library with no view of its own opens as Archive has it: a list. */
    @Test fun styleLibraryView() = shoot("tv-style-library-list", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(DisplayPrefs(), dev.raven.core.pages.AppStyle.ARCHIVE))
    }) { c ->
        val movies by androidx.compose.runtime.produceState<dev.raven.core.model.MediaItem?>(null) { value = c.server.views().first { it.id == "lib-movies" } }
        movies?.let { dev.raven.tv.ui.library.BrowseLibrary(c.server, c.displaySettings, it, header = {}, onOpen = {}, onPlay = {}) }
    }

    /** Steady from Customize → Style: it asks first, naming Home and a library set up on their own, which take it too; the colors, the menu and the library's sort stay. */
    @Test fun stylePickSteadyEverywhere() {
        lateinit var c0: AppContainer
        shoot("tv-style-steady-ask", { c ->
            c0 = c
            c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.PAPER, tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT,
                pageLooks = mapOf(PageKeys.HOME to dev.raven.core.pages.PageLook(arrangement = dev.raven.core.pages.PageArrangement.STACKED))))
            c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(sort = dev.raven.core.pages.QuerySort.DATE_ADDED, view = dev.raven.core.pages.BrowseView.LIST))
        }, act = {
            openCustomize()
            question("Style")
            line("Steady"); settle(400)
            check(shows("Your colors and menu stay as they are")) { "and says what it keeps" }
            compose.onAllNodes(androidx.compose.ui.test.isRoot()).onFirst().captureRoboImage("build/outputs/roborazzi/tv-style-picker-steady.png")
            press("ok"); settle(800)
            check(shows("Use the Steady style?") && shows("Home · Movies") && !shows("Paper →")) { "Home and Movies are named, the colors not" }
            compose.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/tv-style-steady-question.png")
            check(focusedHasText("Cancel")) { "focused: ${focusedNodes()}" }
            press("right"); press("ok")
            fun now() = runBlocking { c0.displaySettings.prefs("user-1").first() to c0.displaySettings.view("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions()).first() }
            waitFor { now().let { (p, v) -> p.pageLooks.isEmpty() && v.view == dev.raven.core.pages.BrowseView.STEADY } }
            val (p, v) = now()
            check(p.style == dev.raven.core.pages.AppStyle.STEADY && p.appTheme == dev.raven.core.look.AppTheme.PAPER && p.tvMenu == dev.raven.core.pages.TvMenuStyle.LEFT) { "theme and menu kept: $p" }
            check(v.sort == dev.raven.core.pages.QuerySort.DATE_ADDED) { "the library keeps its sort" }
            settle(400)
            check(focusedHasText("Steady") && !shows("(Custom)")) { "Steady keeps focus and nothing is listed as changed; focused: ${focusedNodes()}" }
            // Changed since, it says so, and OK on it offers it back as it comes.
            runBlocking { c0.displaySettings.savePrefs("user-1", now().first.copy(cardTitles = dev.raven.core.pages.CardTitles.NEVER)) }
            settleUntil("it says it's changed") { shows("Steady (Custom)") }
            press("ok"); settle(800)
            check(shows("Go back to Steady?") && focusedHasText("Cancel")) { "focused: ${focusedNodes()}" }
            press("right"); press("ok")
            settleUntil("as it comes") { now().first.cardTitles == dev.raven.core.pages.AppStyle.STEADY.settings.cardTitles }
        }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }
    }

    /** Turning Easy mode on suggests Soft, once, with its preview; it never switches by itself. */
    @Test fun easyModeSuggestsSoft() = shoot("tv-style-easy-suggestion", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(DisplayPrefs(), dev.raven.core.pages.AppStyle.GLASS))
    }, act = {
        press("down")
        press("ok")
        settle(400)
        check(shows("Use the Soft style?")) { "Easy mode turned on suggests Soft" }
        check(focusedHasText("Use Soft")) { "Use Soft takes focus; focused: ${focusedNodes()}" }
    }) { c -> DisplaySettingsScreen(c) }

    /** Display → Menu with the overlay: no "Opens with" line (the overlay opens as the dial does: Menu, or Up past the top). */
    @Test fun menuOpensWithSetting() = shoot("tv-display-opens-with", act = {
        repeat(40) {
            check(!shows("Opens with")) { "there's no Opens with line any more" }
            press("down")
        }
    }) { c -> DisplaySettingsScreen(c) }

    @Test fun railHasNoOpensWith() = shoot("tv-display-rail-no-opens-with", { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT)) }, act = {
        repeat(40) { if (!focusedHasText("Rail side")) press("down") }
        check(focusedHasText("Rail side")) { "the rail's own line shows" }
        check(!shows("Opens with")) { "Opens with is only for the overlay" }
    }) { c -> DisplaySettingsScreen(c) }

    @Test fun whileWatchingSettings() = shoot("tv-while-watching-settings", { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(hideSpoilers = true)) }) { c ->
        DisplaySettingsScreen(c, dev.raven.tv.ui.pages.DisplayPage.WATCHING)
    }

    @Test fun pictureAndSound() = shoot("tv-picture-and-sound") { c ->
        dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities)
    }

    /** Your equipment: how it's connected first, then the TV, the speakers and the receiver; reached from Picture & Sound's end. */
    @Test fun yourEquipment() = shoot("tv-your-equipment", act = {
        check(focusedHasText("Connected")) { "the connection comes first; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities, dev.raven.tv.ui.settings.PlaybackPage.EQUIPMENT) }

    /** Picture & Sound's own end: the picture's lines, then the ways to Your equipment and Advanced. */
    @Test fun pictureAndSoundMore() {
        var opened = false
        shoot("tv-picture-and-sound-more", act = {
            repeat(30) { if (!focusedHasText("Your equipment")) press("down") }
            check(focusedHasText("Your equipment")) { "focused: ${focusedNodes()}" }
            press("ok")
            check(opened) { "OK opens it" }
        }) { c -> dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities, onEquipment = { opened = true }) }
    }

    /**
     * Drift: DTS's own line in Your equipment (here Decode here, as the drift
     * fix sets it) cycles to Pass through DTS-HD, then Core only; another format chosen to decode
     * here can go back to the receiver.
     */
    @Test fun driftSettings() = shoot("tv-drift-settings", setup = { c ->
        c.playbackSettings.update { it.copy(decodeHere = setOf("dts", "eac3")) }
    }, act = {
        repeat(30) { if (!focusedHasText("Decode here")) press("down") }
        check(focusedHasText("Decode here")) { "DTS has its own line; focused: ${focusedNodes()}" }
        press("ok")
        // The choice is saved to the device's settings and read back: give it a few frames.
        repeat(20) { if (!focusedHasText("Pass through DTS-HD")) { Thread.sleep(25); settle(100) } }
        check(focusedHasText("Pass through DTS-HD")) { "OK moves to the next choice; focused: ${focusedNodes()}" }
        press("ok")
        repeat(20) { if (!focusedHasText("Core only")) { Thread.sleep(25); settle(100) } }
        check(focusedHasText("Core only")) { "then the core alone; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities, dev.raven.tv.ui.settings.PlaybackPage.EQUIPMENT) }

    /**
     * Formats: the summary, and each sound format's choice with what will happen on Normal and with
     * a Sound choice, and who set it (core `FormatChoices`); Decoded to PCM lives here, not under Sync.
     */
    @Test fun formatsAudio() = shoot("tv-formats-audio", setup = { c ->
        // Stored settings outlive a test: start from none set, then the user's DTS and the test's Dolby Digital Plus.
        c.playbackSettings.update { dev.raven.core.playback.PlaybackSettings(decodeHere = setOf("dts")) }
        c.playbackSettings.updateBy(dev.raven.core.playback.SetBySource.PLAYBACK_TEST) { it.copy(ravenDecoder = setOf("eac3")) }
    }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToKey("eac3")
        settle(300)
        check(shows("Set by the playback test")) { "who set Dolby Digital Plus" }
        check(shows("Decoded to PCM")) { "DTS's choice" }
        check(shows("Set by you")) { "who set DTS" }
    }) { c ->
        // The Fire TV: its own Dolby decoders and passthrough, no DTS decoder, Raven's decoder built in.
        val a = { id: String, d: String?, pass: Boolean -> id to dev.raven.core.playback.AudioCodecCaps(id, d, pass) }
        val caps = c.capabilities.copy(
            audio = c.capabilities.audio + mapOf(a("ac3", "c2.dolby.ac3.decoder", true), a("eac3", "c2.dolby.eac3.decoder", true), a("dts", null, true), a("truehd", null, true), a("aac", "c2.android.aac.decoder", false)),
            ravenDecodes = setOf("ac3", "eac3", "dts", "truehd", "opus", "alac", "mp2", "mp3"),
        )
        dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, caps, dev.raven.tv.ui.settings.PlaybackPage.ADVANCED)
    }

    /** Formats, the picture's: each says in words which decoder this device has for it (its hardware, or Raven's own). */
    @Test fun formatsVideo() = shoot("tv-formats-video", setup = { c ->
        c.playbackSettings.update { dev.raven.core.playback.PlaybackSettings() }
    }, act = {
        val list = compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst()
        list.performScrollToKey("mpeg2video")
        settle(300)
        check(shows("8-bit · This device's hardware (OMX.MTK.VIDEO.DECODER.MPEG2)")) { "MPEG-2's decoder" }
        list.performScrollToKey("vc1")
        settle(300)
        check(shows("8-bit · Raven's decoder")) { "VC-1's decoder" }
    }) { c ->
        val v = { id: String, d: String, hardware: Boolean -> id to dev.raven.core.playback.VideoCodecCaps(id, "video/$id", d, hardware, 1920, 1088, false) }
        val caps = c.capabilities.copy(
            video = mapOf(v("mpeg2video", "OMX.MTK.VIDEO.DECODER.MPEG2", true), v("vc1", dev.raven.core.playback.DeviceCapabilities.SOFTWARE_VIDEO_DECODER, false)),
            ravenDecodes = setOf("vc1"),
        )
        dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, caps, dev.raven.tv.ui.settings.PlaybackPage.ADVANCED)
    }

    /**
     * Fixes offered from what real plays showed and from another device on the same receiver, and
     * a receiver on the network: each a line reached with the D-pad, nothing changed until chosen.
     */
    @Test fun troubleSettings() = shoot("tv-trouble-settings", setup = { c ->
        // From clean settings: an earlier test's choices (driftSettings decodes DTS here) would hide the suggestion.
        c.playbackSettings.update {
            dev.raven.core.playback.PlaybackSettings().copy(
                troubles = mapOf("HDMI:DENON-AVR|dtshd" to dev.raven.core.playback.TroubleTally(dev.raven.core.words.Words.plain("DENON-AVR (HDMI) · DTS-HD MA / DTS:X untouched"), plays = 4, drifted = 3, lastMs = 1)),
                receiver = dev.raven.core.receiver.ReceiverLink(dev.raven.core.receiver.ReceiverBrand.DENON, "192.168.1.40", "Living Room"),
            )
        }
    }, act = {
        // The suggestions come first, under their own heading, and take focus as the page opens.
        repeat(20) { if (!focusedHasText("drifted in 3 of 4 plays")) settle(100) }
        check(focusedHasText("DTS-HD MA / DTS:X untouched drifted in 3 of 4 plays")) { "the drift seen in real plays is offered a fix first; focused: ${focusedNodes()}" }
        check(focusedHasText("Decode here")) { "the fix is on the line; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("Not now")) { "or left as it is; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("Another device on DENON-AVR decodes Dolby TrueHD here")) { "the receiver's other device's choice, under the same heading; focused: ${focusedNodes()}" }
        press("up")
        press("up")
        press("ok")
        repeat(20) { if (focusedHasText("drifted in 3 of 4")) { Thread.sleep(25); settle(100) } }
        check(!focusedHasText("drifted in 3 of 4")) { "taken, the offer goes; focused: ${focusedNodes()}" }
    }) { c ->
        dev.raven.tv.ui.settings.PlaybackSettingsScreen(
            c.playbackSettings, c.capabilities,
            receiverOffers = { listOf(dev.raven.core.playback.ReceiverOffer("truehd", 1, dev.raven.core.words.plural("rfix_others_decode", 1, 1, "DENON-AVR", "Dolby TrueHD"))) },
        )
    }

    /** Your equipment with a receiver on the network: what it plays is on its line. */
    @Test fun yourEquipmentReceiver() = shoot("tv-your-equipment-receiver", setup = { c ->
        c.playbackSettings.update { dev.raven.core.playback.PlaybackSettings(receiver = dev.raven.core.receiver.ReceiverLink(dev.raven.core.receiver.ReceiverBrand.DENON, "192.168.1.40", "Living Room")) }
    }, act = {
        repeat(40) { if (!focusedHasText("Receiver on the network")) press("down") }
        check(focusedHasText("Now: DTS HD MSTR")) { "the receiver says what it plays; focused: ${focusedNodes()}" }
    }) { c ->
        val reader = object : dev.raven.core.receiver.ReceiverReader {
            override suspend fun signal(link: dev.raven.core.receiver.ReceiverLink) = dev.raven.core.receiver.ReceiverSignals.signal("DTS HD MSTR")
            override suspend fun find() = emptyList<dev.raven.core.receiver.ReceiverLink>()
        }
        dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities, dev.raven.tv.ui.settings.PlaybackPage.EQUIPMENT, receivers = reader)
    }

    /** Receiver brand: found from the HDMI name, or chosen from a short list; the model typed or left out. */
    @Test fun receiverModelPicker() = shoot("tv-receiver-model", act = {
        check(focusedHasText("Receiver brand")) { "the brand takes focus first; focused: ${focusedNodes()}" }
        check(focusedHasText("Denon")) { "found from DENON-AVR; focused: ${focusedNodes()}" }
        press("ok")
        settle(300)
        check(focusedHasText("Automatic · Denon")) { "opens on what's in use; focused: ${focusedNodes()}" }
        press("down")
        press("down")
        check(focusedHasText("Marantz")) { "the brands follow; focused: ${focusedNodes()}" }
        press("ok")
        settle(300)
        // The choice is saved on the store's own thread: wait for the line to show it.
        repeat(40) { if (!focusedHasText("Marantz")) { Thread.sleep(25); settle(100) } }
        check(focusedHasText("Marantz")) { "chosen, the line shows it; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("Receiver model")) { "the model is below; focused: ${focusedNodes()}" }
        press("ok")
        settle(300)
        check(focusedHasText("Enter the model")) { "opens on its field; focused: ${focusedNodes()}" }
        // Android closes the dialog on Back: sent to its window, not to the page in it.
        compose.runOnUiThread { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        settle(300)
        check(!shows("Enter the model")) { "Back closes the dialog" }
        check(focusedHasText("Receiver model")) { "focus is back on its line; focused: ${focusedNodes()}" }
        press("up")
        press("ok")
        settle(300)
        check(focusedHasText("Marantz")) { "opens on the brand chosen; focused: ${focusedNodes()}" }
    }) { c ->
        val settings by c.playbackSettings.settings.collectAsState(dev.raven.core.playback.PlaybackSettings())
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val output = dev.raven.core.playback.SoundOutput(dev.raven.core.playback.OutputKind.HDMI, "DENON-AVR", 8)
        val first = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.foundation.layout.Column(Modifier.padding(48.dp).focusRequester(first).focusGroup()) {
            dev.raven.tv.ui.settings.ReceiverModelRow(settings, output, { f -> scope.launch { c.playbackSettings.update(f) } })
        }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            // Two lines to choose between: laid out first.
            androidx.compose.runtime.withFrameNanos {}
            runCatching { first.requestFocus() }
        }
    }

    /** How to set it up: through a Denon receiver, its own 4K setting named, each step reached with the D-pad. */
    @Test fun wiringGuide() = shoot("tv-wiring-guide", setup = { c ->
        c.playbackSettings.update {
            it.copy(
                wiringFound = dev.raven.core.playback.WiringFound(dev.raven.core.playback.Wiring.RECEIVER_THEN_TV, dev.raven.core.playback.WiringSource.HDMI, dev.raven.core.words.words("wiring_why_in_front", "DENON-AVR"), name = "DENON-AVR"),
                receiverModels = mapOf("HDMI:DENON-AVR" to "AVR-S540BT"),
            )
        }
    }, act = {
        repeat(40) { if (!focusedHasText("How to set it up")) { Thread.sleep(25); settle(100) } }
        check(focusedHasText("How to set it up")) { "the line takes focus; focused: ${focusedNodes()}" }
        press("ok")
        settle(300)
        check(focusedHasText("The receiver passes 4K HDR")) { "the first step takes focus; focused: ${focusedNodes()}" }
        check(shows("Setup → Video → 4K Signal Format → Enhanced")) { "Denon's own setting named" }
        press("down")
        check(focusedHasText("The TV's input takes 4K HDR")) { "Down reads on; focused: ${focusedNodes()}" }
    }) { c ->
        val settings by c.playbackSettings.settings.collectAsState(dev.raven.core.playback.PlaybackSettings())
        val first = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.foundation.layout.Column(Modifier.padding(48.dp).focusRequester(first).focusGroup()) {
            dev.raven.tv.ui.settings.WiringGuideRow(settings, "DENON-AVR")
        }
        androidx.compose.runtime.LaunchedEffect(settings.wiringNow != null) { runCatching { first.requestFocus() } }
    }

    /** What the TV tells the box: the sheet read live beside a kept reading, changed lines marked. */
    @Test fun screenSheet() = shoot("tv-screen-sheet", setup = { c ->
        c.playbackSettings.update {
            it.copy(
                wiringFound = dev.raven.core.playback.WiringFound(dev.raven.core.playback.Wiring.RECEIVER_THEN_TV, dev.raven.core.playback.WiringSource.HDMI, dev.raven.core.words.words("wiring_why_in_front", "DENON-AVR"), name = "DENON-AVR"),
                sheetKept = dev.raven.core.playback.ScreenSheet.of(
                    "Box → TV", 1,
                    dev.raven.core.playback.DisplaySeen(3840, 2160, 60f, hdr = setOf("HDR10", "HLG")),
                    dev.raven.core.playback.EdidFacts(name = "TOSHIBA-TV", maker = "TSB", address = "2.0.0.0", hdr = listOf("HDR10", "HLG")),
                    null,
                ),
            )
        }
    }, act = {
        repeat(40) { if (!focusedHasText("What the TV tells the box")) { Thread.sleep(25); settle(100) } }
        press("ok")
        repeat(40) { if (!shows("Changed")) { Thread.sleep(25); settle(100) } }
        check(focusedHasText("Keep this one instead")) { "Keep takes focus; focused: ${focusedNodes()}" }
        check(shows("Box → TV: TOSHIBA-TV")) { "the kept reading beside now" }
        check(shows("Changed")) { "what differs is marked" }
        press("right"); press("right")
        check(focusedHasText("Send to the server")) { "the comparison goes to the server; focused: ${focusedNodes()}" }
        press("ok")
        repeat(40) { if (!shows("Sent: upload_raven_sheet.log")) { Thread.sleep(25); settle(100) } }
        check(shows("Sent: upload_raven_sheet.log · Dashboard → Logs")) { "says where it went" }
    }) { c ->
        val settings by c.playbackSettings.settings.collectAsState(dev.raven.core.playback.PlaybackSettings())
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val first = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.foundation.layout.Column(Modifier.padding(48.dp).focusRequester(first).focusGroup()) {
            dev.raven.tv.ui.settings.ScreenSheetRow(
                { dev.raven.core.playback.EdidFacts(name = "DENON-AVR", maker = "DON", address = "2.1.0.0") },
                settings, { f -> scope.launch { c.playbackSettings.update(f) } },
                sendLog = { "upload_raven_sheet.log" },
            )
        }
        androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }

    /** Your setup after the straight-in test: three verdicts, each with its evidence, the details below. */
    @Test fun yourSetup() = shoot("tv-your-setup", setup = { c ->
        c.playbackSettings.update {
            it.copy(
                wiring = dev.raven.core.playback.Wiring.RECEIVER_THEN_TV,
                straightIn = dev.raven.core.playback.StraightInReading(emptyList(), 1_796_170_350_738, listOf("ac3", "eac3")),
            )
        }
    }, act = {
        repeat(40) { if (!shows("Your TV does not take HDR from devices")) { Thread.sleep(25); settle(100) } }
        check(shows("Your TV does not take HDR from devices · nothing to fix")) { "the HDR verdict from the straight-in test" }
        check(shows("Straight into the TV it offered no HDR")) { "its evidence beside it" }
        check(shows("Take a closer look")) { "the details stay one press away" }
        check(focusedNodes().isNotBlank()) { "focus lands on the first verdict" }
    }) { c -> dev.raven.tv.ui.settings.YourSetupScreen(c) }

    /**
     * Your setup after a phone watched the TV check: film motion measured as judder outranks the
     * screen's modes (Match frame rate Always offered, not set), the black level and the sound the
     * phone heard nothing from, each line ending in where it came from.
     */
    @Test fun yourSetupMeasuredByPhone() = shoot("tv-your-setup-phone", setup = { c ->
        c.playbackSettings.update {
            it.copy(
                frameRateMatch = dev.raven.core.playback.FrameRateMatch.SEAMLESS,
                deviceCheck = dev.raven.core.playback.DeviceCheck(1, "TV", seen = mapOf(
                    "look_cadence" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.NO, "cadence", "Film motion · 23.976", 1,
                        phone = dev.raven.core.words.Words.plain("Pictures held 33 and 50 ms in turn: 3:2 judder"), frameRateMatch = dev.raven.core.playback.FrameRateMatch.SEAMLESS),
                    "look_blacklevel" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.NO, "blacklevel", "Black level", 1,
                        phone = dev.raven.core.words.Words.plain("The darkest step did not show: blacks crushed")),
                )),
            )
        }
    }, act = {
        repeat(40) { if (!shows("Films judder (measured by your phone)")) { Thread.sleep(25); settle(100) } }
        check(shows("Films judder (measured by your phone)")) { "the measurement outranks the screen's modes" }
        check(shows("Pictures held 33 and 50 ms in turn: 3:2 judder")) { "the phone's words as the evidence" }
        check(shows("Set Match frame rate to Always")) { "offered, not set" }
        check(shows("Blacks look wrong · the color range")) { "the black level from the phone's black steps" }
        check(shows("measured by your phone")) { "the black level's line ends in where it came from" }
        check(shows("read from the TV")) { "the picture's line ends in where it came from" }
        check(focusedNodes().isNotBlank()) { "focus lands on the first verdict" }
    }) { c -> dev.raven.tv.ui.settings.YourSetupScreen(c) }

    /** TV brand: the TV announced on the home network offered, filling in its brand and full model number. */
    @Test fun tvModelFromNetwork() = shoot("tv-tv-model-network", act = {
        check(focusedHasText("TV brand")) { "the line takes focus first; focused: ${focusedNodes()}" }
        press("ok")
        settle(300)
        check(focusedHasText("Automatic · LG")) { "found from the HDMI name; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("LG OLED65C3PUA")) { "the TV on the network next, never the receiver; focused: ${focusedNodes()}" }
        press("ok")
        settle(300)
        press("down")
        repeat(40) { if (!focusedHasText("OLED65C3PUA")) { Thread.sleep(25); settle(100) } }
        check(focusedHasText("TV model") && focusedHasText("OLED65C3PUA")) { "its model is filled in too; focused: ${focusedNodes()}" }
        press("up")
        press("ok")
        settle(300)
    }) { c ->
        val settings by c.playbackSettings.settings.collectAsState(dev.raven.core.playback.PlaybackSettings())
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val first = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.foundation.layout.Column(Modifier.padding(48.dp).focusRequester(first).focusGroup()) {
            dev.raven.tv.ui.settings.TvModelRow(
                settings, "LG TV SSCR2", { f -> scope.launch { c.playbackSettings.update(f) } },
                found = {
                    listOf(
                        dev.raven.core.receiver.NetworkDevice(dev.raven.core.receiver.DeviceKind.TV, "LG", "OLED65C3PUA", "[LG] webOS TV OLED65C3PUA", "192.168.1.20"),
                        dev.raven.core.receiver.NetworkDevice(dev.raven.core.receiver.DeviceKind.RECEIVER, "Denon", "AVR-X3800H", "Living Room", "192.168.1.40"),
                    )
                },
            )
        }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            // Two lines to choose between: laid out first.
            androidx.compose.runtime.withFrameNanos {}
            runCatching { first.requestFocus() }
        }
    }

    /** Travelling: the quality away from home (Auto by default) and lowering it by itself, reached with the D-pad. */
    @Test fun travelQualitySettings() = shoot("tv-travel-quality-settings", act = {
        repeat(40) { if (!focusedHasText("Quality away from home")) press("down") }
        check(focusedHasText("Auto")) { "Auto by default; focused: ${focusedNodes()}" }
        press("ok")
        // The choice is saved to the device's settings and read back: give it a few frames.
        repeat(20) { if (!focusedHasText("No limit")) { Thread.sleep(25); settle(100) } }
        check(focusedHasText("No limit")) { "OK moves to the next choice; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("Lower the quality automatically")) { "focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities) }

    @Test fun advancedPlayback() = shoot("tv-picture-and-sound-advanced") { c ->
        dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities, dev.raven.tv.ui.settings.PlaybackPage.ADVANCED)
    }

    /** A screen without HDR on Android 12+: Formats has HDR to SDR, from what the playback test found (HDR10 tone-mapped here), and why HLG is left as HDR (the TV showed it). */
    @Test fun formatsToneMapping() = shoot("tv-formats-tone-mapping", setup = { c ->
        val clip = { label: String -> dev.raven.core.playback.PlaybackTest.CLIPS.first { it.label == label }.key }
        // No HDMI report (stored settings carry over between tests): only the TV check speaks for the TV.
        c.playbackSettings.update { it.copy(hdmi = null, deviceCheck = dev.raven.core.playback.DeviceCheck(1_700_000_000_000, c.capabilities.model, clips = mapOf(
            clip("HEVC 4K HDR10") to dev.raven.core.playback.CheckedClip(dev.raven.core.playback.Outcome.PASSED, toneMapped = true),
            clip("HEVC 1080p HLG") to dev.raven.core.playback.CheckedClip(dev.raven.core.playback.Outcome.PASSED, toneMapped = false),
        ), seen = mapOf(
            // The TV showed HLG in the TV check, though Android does not report it: HLG is left as HDR.
            "hlg" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.YES, "HLG", "HLG · 4K", 1_700_000_000_000),
        ))) }
    }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("HDR to SDR"))
        settle(300)
        check(shows("Playback test: HDR10: done here · HLG: not done here")) { "what the playback test found" }
        check(shows("tone-mapped here")) { "HDR10 plays as it is and is tone-mapped here" }
        check(shows("Off for HLG: your TV showed it in the TV check")) { "why HLG is left as HDR" }
    }) { c ->
        dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities.copy(hdr = emptySet(), sdrRequest = true), dev.raven.tv.ui.settings.PlaybackPage.ADVANCED)
    }

    /** Settings → Tools → What this device plays: the TV showed HDR10 though Android doesn't report it, so it's marked and This device offered; OK makes the change. */
    @Test fun devicePlays() = shoot("tv-device-plays", setup = { c ->
        c.playbackSettings.update { it.copy(
            hdmi = dev.raven.core.setup.HdmiStamp("edid|x", "LG OLED", hdr = setOf("HDR10", "HLG"), formats = setOf("ac3", "eac3", "truehd")),
            deviceCheck = dev.raven.core.playback.DeviceCheck(1_700_000_000_000, c.capabilities.model, seen = mapOf(
                "hdr10" to dev.raven.core.playback.SeenClip(dev.raven.core.playback.Answer.YES, "HDR10", "HDR10 · 4K", 1_700_000_000_000),
            )),
        ) }
    }, act = {
        check(shows("What this device plays")) { "the page's heading" }
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Warning: HDR10"))
        settle(300)
        check(shows("Your TV showed it, though Android does not report it")) { "the disagreement, in words" }
        check(shows("OK: Set HDR10 to This device")) { "the change that settles it" }
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToIndex(0)
        settle(300)
    }) { c -> dev.raven.tv.ui.settings.DevicePlaysScreen(c, onFormats = {}, caps = c.capabilities.copy(hdr = emptySet())) }

    /**
     * What this device plays after the playback test's new formats: subtitles drawn or not (VobSub
     * not drawn offers "Server burns it in"), Opus and AAC 5.1 with their speakers checked (AAC's
     * centre misplaced offers Server converts), HDR10 per codec, and the library's own profile 7 file.
     */
    @Test fun devicePlaysNewFormats() = shoot("tv-device-plays-new-formats", setup = { c ->
        val clips = dev.raven.core.playback.PlaybackTest.CLIPS
        fun key(kind: dev.raven.core.playback.SubtitleKind) = clips.first { it.subtitle == kind }.key
        val O = dev.raven.core.playback.Outcome.PASSED
        c.playbackSettings.update { it.copy(deviceCheck = dev.raven.core.playback.DeviceCheck(1_700_000_000_000, c.capabilities.model, clips = mapOf(
            key(dev.raven.core.playback.SubtitleKind.SRT) to dev.raven.core.playback.CheckedClip(O, drawer = dev.raven.core.playback.SubtitleDrawer.TEXT, detail = dev.raven.core.words.Words.plain("Drawn on time by Media3's text drawing")),
            key(dev.raven.core.playback.SubtitleKind.ASS) to dev.raven.core.playback.CheckedClip(O, drawer = dev.raven.core.playback.SubtitleDrawer.LIBASS, detail = dev.raven.core.words.Words.plain("Drawn on time by libass, styled")),
            key(dev.raven.core.playback.SubtitleKind.PGS) to dev.raven.core.playback.CheckedClip(O, drawer = dev.raven.core.playback.SubtitleDrawer.PICTURES, detail = dev.raven.core.words.Words.plain("Drawn on time by Media3's picture drawing")),
            key(dev.raven.core.playback.SubtitleKind.VOBSUB) to dev.raven.core.playback.CheckedClip(dev.raven.core.playback.Outcome.FAILED, detail = dev.raven.core.words.Words.plain("Never drawn")),
            "opus_stereo.webm" to dev.raven.core.playback.CheckedClip(O, "c2.android.opus.decoder"),
            "opus_51.mka" to dev.raven.core.playback.CheckedClip(O, "ffmpeg6.1-opus", channels = 6, placement = dev.raven.core.playback.Placement(true)),
            "aac_51.m4a" to dev.raven.core.playback.CheckedClip(O, "c2.android.aac.decoder", channels = 6, placement = dev.raven.core.playback.Placement(false, listOf(dev.raven.core.words.words("placement_from", dev.raven.core.words.words("speaker_centre"), dev.raven.core.words.words("speaker_front_left"))))),
            "hevc_2160p_hdr10.mp4" to dev.raven.core.playback.CheckedClip(O, "c2.vendor.hevc.decoder"),
            "av1_2160p_hdr10.mp4" to dev.raven.core.playback.CheckedClip(O, "c2.vendor.av1.decoder"),
            "library:hevc:dv7" to dev.raven.core.playback.CheckedClip(O, profile7 = dev.raven.core.playback.Profile7Playback.AS_PROFILE_8),
        ))) }
    }, act = {
        check(shows("What this device plays")) { "the page's heading" }
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Warning: VobSub (DVD pictures) subtitles"))
        settle(300)
        check(shows("Not drawn in the playback test")) { "the subtitle kind that wasn't drawn" }
        check(shows("OK: Server burns it in")) { "burning it in offered" }
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Warning: AAC"))
        settle(300)
        check(shows("In the playback test, speakers in the wrong place: Center from Front left")) { "AAC 5.1's center in the front left" }
    }) { c -> dev.raven.tv.ui.settings.DevicePlaysScreen(c, onFormats = {}, caps = c.capabilities) }

    /** The playback test lists the new kinds: subtitles, and the library's own HE-AAC and profile 7 files (with the Companion). */
    @Test fun playbackTestSubtitlesAndOwnFiles() = shoot("tv-playback-test-own-files", act = {
        runCatching { compose.waitUntil(timeoutMillis = 5_000) { settle(100); focusedHasText("Start test") } }
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("subtitles.mkv#pgs")
        settle(300)
        check(shows("PGS (Blu-ray pictures) subtitles")) { "the subtitle kinds are listed" }
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("own-files")
        settle(300)
        check(shows("Your own HE-AAC and profile 7 files")) { "the library's own files have their section" }
    }) { c -> dev.raven.tv.ui.settings.PlaybackTestScreen(c.playbackSettings, c.capabilities, c.server) }

    /** Picture & Sound → Advanced: "Server burns it in" for each kind but styled files, VobSub on (the playback test found it isn't drawn). */
    @Test fun subtitleSettingsBurnIn() = shoot("tv-subtitle-settings-burn-in", setup = { c ->
        c.playbackSettings.update { it.copy(burnInSubtitles = setOf("vobsub")) }
    }, act = {
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("burn-vobsub")
        settle(300)
        check(!shows("ASS/SSA (styled)")) { "styled files have their one choice in Subtitles" }
        check(shows("VobSub (DVD pictures)")) { "each kind has its switch" }
    }) { c -> dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities, dev.raven.tv.ui.settings.PlaybackPage.ADVANCED) }

    /** Settings → Subtitles: the look first, the sample beside it; styled files say My style only covers them. */
    @Test fun subtitleSettings() = shoot("tv-subtitle-settings", setup = { c -> c.playbackSettings.update { dev.raven.core.playback.PlaybackSettings() } }, act = {
        check(focusedHasText("Subtitle look")) { "the look comes first" }
        check(shows("Smart styling")) { "with its name" }
    }) { c -> dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities, dev.raven.tv.ui.settings.PlaybackPage.SUBTITLES) }

    /** A typeface is chosen from a list, each name in its own letters; picking closes it and keeps the page's place. */
    @Test fun subtitleSettingsTypeface() = shoot("tv-subtitle-settings-typeface", setup = { c ->
        c.playbackSettings.update { dev.raven.core.playback.PlaybackSettings(subtitleStyle = dev.raven.core.playback.SubtitleStyle(font = dev.raven.core.playback.SubtitleFont.PERIOD, sounds = dev.raven.core.playback.SoundDescriptions.DIM)) }
    }, act = {
        repeat(12) { if (!focusedHasText("Typeface")) press("down") }
        check(focusedHasText("Typeface")) { "the typeface is reached; focused: ${focusedNodes()}" }
        press("ok"); settle(500)
        check(focusedHasText("Book serif (EB Garamond)")) { "the list opens on the one in use" }
    }) { c -> dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities, dev.raven.tv.ui.settings.PlaybackPage.SUBTITLES) }

    /** My style only, in yellow on a box: the sample draws every line alike, and one choice covers the server's burn-in of styled files. */
    @Test fun subtitleSettingsMine() = shoot("tv-subtitle-settings-mine", setup = { c ->
        c.playbackSettings.update { it.copy(burnInSubtitles = setOf("ass"), subtitleStyle = it.subtitleStyle.copy(look = dev.raven.core.playback.SubtitleLook.MINE, textColor = 0xFFFFE680, scale = 1.5f, background = dev.raven.core.playback.SubtitleBackground.SHADED)) }
    }, act = {
        check(shows("Drawn into the picture by the server")) { "the playback test's burn-in reads as this choice" }
    }) { c -> dev.raven.tv.ui.settings.PlaybackSettingsScreen(c.playbackSettings, c.capabilities, dev.raven.tv.ui.settings.PlaybackPage.SUBTITLES) }

    /** Up Next on TV, one small strip: the next episode with its countdown (the show's picture: not seen yet), the next film in a collection without. */
    @Test fun upNext() = shoot("tv-up-next") { c ->
        androidx.compose.foundation.layout.Column(
            Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).padding(48.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(24.dp),
        ) {
            dev.raven.tv.ui.player.UpNextCard(
                MediaItem("s2e5", "Episode title 5", ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 2, indexNumber = 5),
                c.server, seconds = 12, onPlay = {}, onHide = {},
            )
            dev.raven.tv.ui.player.UpNextCard(MediaItem("m3", "Gate Weave", ItemKind.MOVIE, productionYear = 2024), c.server, seconds = null, onPlay = {}, onHide = {})
        }
    }

    /** Up Next sliding into the corner takes focus on Play now (asked until it lands), with something else on screen that could have it; ▶ reaches Hide. */
    @Test fun upNextTakesFocusAsItSlidesIn() = shoot("tv-up-next-focus", act = {
        settle(800)
        check(focusedHasText("Play now")) { "Play now has focus as it slides in; focused: ${focusedNodes()}" }
        press("right")
        check(focusedHasText("Hide")) { "▶ reaches Hide; focused: ${focusedNodes()}" }
        settle(800)
        check(focusedHasText("Hide")) { "and it isn't pulled back to Play now; focused: ${focusedNodes()}" }
    }) { c ->
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            // Something else on screen that could take focus, as the player's controls would.
            androidx.tv.material3.Button(onClick = {}, modifier = Modifier.align(androidx.compose.ui.Alignment.TopStart)) { androidx.tv.material3.Text("Elsewhere") }
            val shown = androidx.compose.runtime.remember { androidx.compose.animation.core.MutableTransitionState(false) }.apply { targetState = true }
            androidx.compose.animation.AnimatedVisibility(
                visibleState = shown, enter = androidx.compose.animation.slideInHorizontally { it / 2 },
                modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(48.dp),
            ) {
                dev.raven.tv.ui.player.UpNextCard(
                    MediaItem("s2e5", "Episode title 5", ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 2, indexNumber = 5),
                    c.server, seconds = null, onPlay = {}, onHide = {},
                )
            }
        }
    }

    /** A scene in the credits, skipped to (with the way back), in the action corner as the player shows it: one at a time. */
    @Test fun creditScene() = creditSceneShot("tv-credit-scene", dev.raven.core.playback.CreditSkipper.Action.Skip(450_000, 360_000, afterCredits = true))

    /** A heads-up when only the tags know there's a scene in the credits. */
    @Test fun creditSceneHeadsUp() = creditSceneShot("tv-credit-scene-heads-up", dev.raven.core.playback.CreditSkipper.Action.HeadsUp(during = false, after = true))

    private fun creditSceneShot(name: String, action: dev.raven.core.playback.CreditSkipper.Action) = shoot(name) { c ->
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            coil3.compose.AsyncImage(c.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(48.dp)) {
                dev.raven.tv.ui.player.CreditSceneBanner(action, onAct = {}, onDone = {})
            }
        }
    }

    /** Planning a trip on the TV: Save first, then dates, the devices (a phone registered itself) and what to pack, all reachable with the D-pad. */
    @Test fun tripPlan() = shoot("tv-trip-plan", setup = { c ->
        val day = dev.raven.core.downloads.TripPlanner.DAY_MS
        val leave = 1_900_000_000_000L - 1_900_000_000_000L % day
        // A phone that opened Raven: it can pack. The TV can't.
        c.displaySettings.saveEntry("user-1", "packer:phone-1", """{"deviceId":"phone-1","name":"Joe's phone","kind":"phone","freeBytes":40000000000,"seenMs":1}""")
        c.trips.save(dev.raven.core.downloads.Trip(
            "lake", "Lake house", leave, leave + 7 * day,
            devices = listOf(dev.raven.core.downloads.TripDevice("phone-1", "Joe's phone")),
            picks = listOf(
                dev.raven.core.downloads.TripPick("series-1", dev.raven.core.downloads.PickKind.SHOW, "The Night Reel", episodes = 6, runtimeMs = 45 * 60_000, seriesId = "series-1", suggested = true),
                dev.raven.core.downloads.TripPick("m1", dev.raven.core.downloads.PickKind.TITLE, "Silver Screen", runtimeMs = 128 * 60_000),
            ),
            hoursPerDay = 1.5,
        ))
    }, act = {
        check(focusedHasText("Save")) { "Save takes focus first; focused: ${focusedNodes()}" }
        repeat(12) { if (!focusedHasText("The Night Reel")) press("down") }
        check(focusedHasText("The Night Reel")) { "the picks are reachable; focused: ${focusedNodes()}" }
        press("ok")
        settle(500)
        check(focusedHasText("One more episode")) { "OK on a show opens its choices; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.settings.TripScreen(c, "lake") {} }

    /** It kept buffering: "Lower the quality" in the action corner, focused so one OK lowers it. */
    @Test fun lowerQuality() = shoot("tv-player-lower-quality", act = { check(focusedHasText("Lower the quality (6 Mbps)")) }) { c ->
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            coil3.compose.AsyncImage(c.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            dev.raven.tv.ui.player.LowerQualityBanner(6_000_000, takeFocus = true, onLower = {}, modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(end = 48.dp, bottom = 48.dp))
        }
    }

    /** Before any stall: the file's peaks outrun this box's network, so "Lower the quality" is offered with why. */
    @Test fun lowerQualityNetwork() = shoot("tv-player-lower-quality-network", act = { check(focusedHasText("Lower the quality (54 Mbps)")) }) { c ->
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            coil3.compose.AsyncImage(c.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            val why = dev.raven.core.playback.NetworkShortfall(130_000_000, 10, 94_000_000)
            dev.raven.tv.ui.player.LowerQualityBanner(54_000_000, takeFocus = true, onLower = {}, modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(end = 48.dp, bottom = 48.dp), headline = why.headline.text())
        }
    }

    /** A file players can't skip through: "Repackage on the server" in the action corner, focused so one OK takes it. */
    @Test fun repackage() = shoot("tv-player-repackage", act = { check(focusedHasText("Repackage on the server")) }) { c ->
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            coil3.compose.AsyncImage(c.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            dev.raven.tv.ui.player.RepackageBanner(takeFocus = true, onRepackage = {}, modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(end = 48.dp, bottom = 48.dp))
        }
    }

    /** Skip intro / Skip recap over the video, focused so one OK skips. */
    /** Skip intro in the action corner, as the player shows it: one prompt at a time (`PlaybackMoments.skippable`). */
    @Test fun skipIntro() = shoot("tv-skip-intro") { c ->
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            coil3.compose.AsyncImage(c.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(48.dp)) {
                dev.raven.tv.ui.player.SkipSegmentButton(dev.raven.core.model.MediaSegment(dev.raven.core.model.SegmentKind.INTRO, 60_000, 150_000), takeFocus = true, onSkip = {}, onFocus = {})
            }
        }
    }

    /** The update offer with a long "What's new": the notes sit in their own box, the choices below. */
    @Test fun updateOffer() = shoot("tv-update-offer", act = { focusOn("Update now") }) { _ ->
        val release = dev.raven.core.update.AppRelease(
            "dev-120", "Raven dev-120", 1120, true, "raven-tv-dev-120.apk", "https://example.invalid/a.apk", null,
            (1..24).map { "Change number $it: something better about watching, browsing or settings" },
        )
        dev.raven.tv.ui.components.UpdateDialog(dev.raven.android.update.UpdateState.Available(release), onUpdate = {}, onLater = {}, onDismiss = {})
    }

    /** An update that skips versions: each one's changes under its own name. */
    @Test fun updateOfferSkippingVersions() {
        shoot("tv-update-offer-versions", act = { focusOn("Update now") }) { _ ->
            val all = (117..120).map { n ->
                dev.raven.core.update.AppRelease(
                    "v0.1.$n", "Raven 0.1.$n", 1000 + n, false, "raven-tv-0.1.$n.apk", "https://example.invalid/a.apk", null,
                    listOf("Something better about watching in $n", "Something better about browsing in $n"),
                )
            }
            val release = dev.raven.core.update.Releases.newest(all, 1100, dev.raven.core.update.UpdateChannel.STABLE)!!
            dev.raven.tv.ui.components.UpdateDialog(dev.raven.android.update.UpdateState.Available(release), onUpdate = {}, onLater = {}, onDismiss = {})
        }
        compose.onAllNodesWithText("Raven 0.1.118").assertCountEquals(1)
        compose.onAllNodesWithText("Raven 0.1.117").assertCountEquals(0)
    }

    /** A video playlist's page: how much is watched, Continue from where it was left, the entry you're up to marked NEXT. */
    @Test fun videoPlaylist() {
        shoot("tv-playlist", settleMs = 2_000) { c ->
            dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "p1", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists)
        }
        compose.onAllNodesWithText("Rainy day", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("of 6 watched", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("NEXT").onFirst().assertExists()
        compose.onAllNodesWithText("Compact view").assertCountEquals(0)
    }

    /** A collection's page: its titles in release order, how many are watched, Continue with the one under way (marked NEXT). */
    @Test fun collectionPage() {
        shoot("tv-collection", settleMs = 2_000) { c ->
            dev.raven.tv.ui.details.DetailsScreen(c.server, "c1", null, onPlay = { _, _ -> }, onOpen = {})
        }
        compose.onAllNodesWithText("Reel Classics", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("3 films", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("Continue Raven").onFirst().assertExists()
        compose.onAllNodesWithText("NEXT").onFirst().assertExists()
    }

    private val boxSets = dev.raven.core.pages.Styles.pick(rowsHome, dev.raven.core.pages.AppStyle.STEADY)

    /** Focus is on a card or button saying [text] (or whose picture is described so). */
    private fun focusedOn(text: String): Boolean {
        val says = androidx.compose.ui.test.hasText(text, substring = true) or androidx.compose.ui.test.hasContentDescription(text, substring = true)
        return compose.onAllNodes(androidx.compose.ui.test.isFocused() and (says or androidx.compose.ui.test.hasAnyDescendant(says))).fetchSemanticsNodes().isNotEmpty()
    }

    private fun collections(name: String, server: dev.raven.testing.CollectionsServer = dev.raven.testing.CollectionsServer(), played: MutableList<String> = mutableListOf(), opened: MutableList<String> = mutableListOf(), act: () -> Unit) =
        shoot("tv-collections-$name", server = server, settleMs = 1_500, setup = { c -> c.displaySettings.savePrefs("user-1", boxSets) }, act = act) { c ->
            WithMenu(c) { dev.raven.tv.ui.library.LibraryScreen(c.server, c.displaySettings, "lib-boxsets", onOpen = { opened += it.id }, onPlay = { played += it.id }) }
        }

    /** The Collections library opens on what's being watched, the last played in front, over its artwork; OK opens it. */
    @Test fun collectionsUnderWay() {
        val opened = mutableListOf<String>()
        collections("under-way", opened = opened) {
            settle(1_500)
            check(focusedOn("The Booth") && shows("Up next: The Night Reel, season") && shows("All collections")) { "opens on the last played, saying what's next" }
            press("ok")
            check(opened == listOf("c-booth")) { "OK opens it: $opened" }
        }
    }

    /** ▼: all of them, in sections, the one in front told down the left; ▲ from the sections and Back both come back. */
    @Test fun collectionsAll() = collections("all") {
        settle(1_000); press("down"); settle(1_000)
        check(shows("Franchises 3") && shows("Film series 8") && shows("Under way first") && shows("5 of 8 watched")) { "the sections and the one in front" }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle(1_000)
        check(shows("Up next:")) { "Back: what's being watched" }
        press("down"); settle(1_000); press("up"); settle(400)
        check(focusedOn("Everything")) { "▲ from the first row: the sections" }
        press("up"); settle(1_000)
        check(shows("Up next:") && somethingFocused()) { "▲ again: what's being watched" }
        press("down"); settle(1_000); press("up", "right", "ok"); settle(1_000)
        check(!shows("Silver Screen") && shows("Cinema of Tomorrow")) { "only franchises" }
        press("down"); settle(400); press("right"); settle(400)
        check(shows("Play continues with Widescreen 6")) { "the words follow the one in front" }
    }

    /** With nothing being watched it opens on all of them. */
    @Test fun collectionsNothingUnderWay() = collections("nothing-under-way", dev.raven.testing.CollectionsServer(watched = false)) {
        settle(1_000)
        check(somethingFocused() && shows("Everything 14") && !shows("Up next:")) { "straight to all of them" }
    }

    private fun franchise(name: String, prefs: DisplayPrefs = boxSets, act: () -> Unit) =
        shoot("tv-franchise-$name", server = dev.raven.testing.CollectionsServer(), settleMs = 1_500, setup = { c -> c.displaySettings.savePrefs("user-1", prefs) }, act = act) { c ->
            WithMenu(c) { dev.raven.tv.ui.details.DetailsScreen(c.server, "c-booth", null, onPlay = { _, _ -> }, onOpen = {}) }
        }

    private fun orderSettings(name: String, server: dev.raven.testing.WatchOrdersServer = dev.raven.testing.WatchOrdersServer(FakeServer()), act: () -> Unit) =
        shoot("tv-watch-order-$name", server = server, act = { settle(1_000); act() }) { c -> dev.raven.tv.ui.settings.WatchOrderSettingsScreen(c) }

    /** A franchise's watch orders, beside their button: the focused one says what it is; OK follows it and opens its playlist. */
    @Test fun watchOrdersPanel() {
        val server = dev.raven.testing.WatchOrdersServer(dev.raven.testing.CollectionsServer())
        val opened = mutableListOf<String>()
        shoot("tv-watch-orders-panel", server = server, settleMs = 1_000, setup = { c -> c.displaySettings.savePrefs("user-1", boxSets) }, act = {
            settle(1_000)
            repeat(8) { if (!focusedOn("Watch orders")) press("right") }
            check(focusedOn("Watch orders")) { "the button is reached; focused: ${focusedNodes()}" }
            press("ok"); settle(600)
            check(focusedOn("The Booth Release") && shows("Best for a first watch.") && shows("Press OK to follow")) { "the recommended one first" }
        }) { c -> WithMenu(c) { dev.raven.tv.ui.details.DetailsScreen(c.server, "c-booth", null, onPlay = { _, _ -> }, onOpen = { opened += it.id }) } }
        press("ok"); settle(800)
        check(server.followed == listOf("booth-release" to true) && opened == listOf("booth-timeline")) { "followed ${server.followed}, opened $opened" }
    }

    @Test fun watchOrdersPanelClassic() = shoot("tv-watch-orders-classic", server = dev.raven.testing.WatchOrdersServer(dev.raven.testing.CollectionsServer()), act = {
        settle(1_000); check(shows("Watch orders")) { "the button" }
    }) { c -> WithMenu(c) { dev.raven.tv.ui.details.DetailsScreen(c.server, "c-booth", null, onPlay = { _, _ -> }, onOpen = {}) } }

    /** Your watch orders: followed first and focused, the one followed before with its place kept; OK follows it again. */
    @Test fun watchOrdersYours() {
        val server = dev.raven.testing.WatchOrdersServer(FakeServer())
        val opened = mutableListOf<String>()
        shoot("tv-watch-orders-yours", server = server, act = {
            settle(1_000)
            check(focusedOn("The Night Reel Release") && shows("Your place is kept: 61 watched")) { "focused: ${focusedNodes()}" }
        }) { c -> dev.raven.tv.ui.playlist.WatchOrdersScreen(c, onOpen = { opened += it.id }) }
        press("down"); settle(300)
        check(focusedOn("Cue Dots Release") && shows("Press OK to follow it again")) { "focused: ${focusedNodes()}" }
        press("ok"); settle(800)
        check(server.followed == listOf("cue-dots-release" to true) && opened == listOf("booth-timeline")) { "followed ${server.followed}, opened $opened" }
    }

    /** Opened from a franchise's Watch orders: the playlist's page in the same frame, over the franchise's artwork, everything to do in one row and its entries on the first screen. */
    private fun playlistFromFranchise(top: dev.raven.core.details.DetailsTop) {
        val lists = dev.raven.testing.PlaylistsServer().apply { starts = 0 }
        val asked = mutableListOf<String>()
        val server = object : dev.raven.core.MediaServer by lists {
            override suspend fun getItem(id: String) = if (id == "c-booth") dev.raven.core.model.MediaItem(id, "The Booth", dev.raven.core.model.ItemKind.BOX_SET) else lists.getItem(id)
            override fun backdropUrl(item: dev.raven.core.model.MediaItem): String? { asked += item.id; return lists.backdropUrl(if (item.id == "c-booth") item.copy(id = "m1") else item) }
        }
        shoot("tv-playlist-from-franchise-${top.name.lowercase()}", server = server, settleMs = 1_500, setup = { c ->
            c.displaySettings.savePrefs("user-1", DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.POSTER.style.copy(top = top))); c.refreshCompanionForTests()
        }, act = {
            settle(1_500)
            check("c-booth" in asked) { "the franchise's artwork: $asked" }
            check(focusedOn("Play from the start") && shows("Schedule")) { "opens on Play; focused: ${focusedNodes()}" }
            fun box(text: String) = compose.onAllNodesWithText(text, substring = true).onFirst().fetchSemanticsNode().boundsInRoot
            check(kotlin.math.abs(box("Schedule").center.y - box("Play from the start").center.y) < 4f) { "Schedule stands in Play's row" }
            check(box("Night Reel Complete").top >= 0f) { "the title is on the screen whole" }
        }) { c -> WithMenu(c) { dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "reel-all", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists, from = "c-booth") } }
    }
    @Test fun playlistFromFranchisePoster() = playlistFromFranchise(dev.raven.core.details.DetailsTop.POSTER)
    @Test fun playlistFromFranchiseArtwork() = playlistFromFranchise(dev.raven.core.details.DetailsTop.ARTWORK)

    /** A playlist of a watch order: More has the others, and stopping, which leaves the page. */
    @Test fun watchOrderPlaylist() {
        val server = dev.raven.testing.WatchOrdersServer(dev.raven.testing.PlaylistsServer().apply { breakAfter("booth-timeline", "saga10") })
        runBlocking { server.followOrder("booth-release", true) }
        var left = false
        shoot("tv-watch-order-playlist", server = server, setup = { c -> c.refreshCompanionForTests() }, act = {
            settle(1_500)
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("More")).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(800)
            check(shows("Stop following") && shows("for you only") && somethingFocused()) { "stopping, and what it does" }
        }) { c -> WithMenu(c) {
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.playlist.LocalOpenWatchOrders provides {}) {
                dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "booth-timeline", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists, onDeleted = { left = true })
            }
        } }
        check(shows("Watch orders")) { "the others" }
        choose("Stop following"); settle(800)
        check(server.followed.last() == ("booth-release" to false) && left) { "stopped: ${server.followed}" }
    }

    /** Watch orders in Settings: the lists, about the focused one beside them, numbers only for what's missing. */
    @Test fun watchOrderSettings() = orderSettings("settings") {
        check(focusedOn("Keep watch orders") && shows("Your own lists")) { "opens on the switch; focused: ${focusedNodes()}" }
        press("down", "down", "down"); settle(1_200)
        check(focusedOn("The Booth Release") && shows("S07E11-E12") && shows("2 titles missing")) { "about the list; focused: ${focusedNodes()}" }
    }

    @Test fun watchOrderSettingsList() {
        val server = dev.raven.testing.WatchOrdersServer(FakeServer())
        orderSettings("list", server) {
            press("down", "down", "down", "ok"); settle(600)
            check(focusedOn("Recommended")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(400)
            check(!server.admin.orders.first { it.name == "The Booth Release" }.recommended) { "no longer recommended" }
        }
    }

    /** Names: OK on a show not found searches the library for it; Back returns to the line it came from. */
    @Test fun watchOrderSettingsNames() {
        val server = dev.raven.testing.WatchOrdersServer(FakeServer())
        orderSettings("names", server) {
            press("down", "ok"); settle(800)
            check(shows("Cue Dots Projected") && focusedOn("Cue Dots")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(1_200)
            check(shows("Remove this name") && somethingFocused()) { "what can be done with it" }
            choose("Remove this name")
            check(server.admin.names.isEmpty() && somethingFocused()) { "removed" }
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle(800)
            check(focusedOn("Names that do not match")) { "back on its line; focused: ${focusedNodes()}" }
        }
    }

    /** A list of one's own: its steps, one moved and saved. */
    @Test fun watchOrderSettingsOwn() {
        val server = dev.raven.testing.WatchOrdersServer(FakeServer())
        orderSettings("own", server) {
            press("down", "down", "ok"); settle(800)
            check(focusedOn("New list")) { "focused: ${focusedNodes()}" }
            press("down", "ok"); settle(600)
            choose("Edit this list"); settle(800)
            check(shows("Season 1, episodes 1 to 12") && shows("In this order")) { "its steps" }
            choose("Season 1, episodes 1 to 12"); choose("Move down")
            check(shows("Number 2 of 4") && somethingFocused()) { "moved" }
            compose.runOnIdle { }
        }
        choose("Remove"); settle(400)
        choose("Save"); settle(800)
        check(server.ownLists.getValue("own.quiet").steps.size == 3 && focusedOn("New list")) { "saved: ${server.ownLists}" }
    }

    /** A franchise's page: Continue with the show's next episode, what to choose, its titles in a row with what's next marked. */
    @Test fun franchisePage() = franchise("page") {
        settle(1_000)
        check(shows("Continue The Night Reel S") && shows("6 films") && !shows("Changeover")) { "what's next, and nothing missing until asked" }
        press("down"); settle(300)
        choose("Not in your library"); settle(800)
        check(shows("Changeover: A Booth Story") && shows("Shown")) { "the missing one, marked" }
        press("down"); settle(500)
        check(focusedOn("The Night Reel")) { "into the row at what's next" }
        press("left"); settle(300)
        check(somethingFocused()) { "the missing one can be stood on" }
    }

    /** Order opens its choices beside it, and what's chosen stays. */
    @Test fun franchiseOrder() = franchise("order") {
        settle(800); choose("Order"); settle(600); choose("Story"); settle(1_000)
        check(focusedOn("Order")) { "focus back on it" }
        choose("Film series"); settle(600)
    }
    @Test fun franchiseClassic() = franchise("classic", boxSets.copy(detailsStyle = dev.raven.core.details.DetailsStyle(top = dev.raven.core.details.DetailsTop.CLASSIC))) { settle(500) }

    /** In a look that leaves the row below the fold, ▼ still goes from the buttons through the choices into it, at what's next. */
    private fun franchiseReached(top: dev.raven.core.details.DetailsTop) = franchise("reached-${top.name.lowercase()}", boxSets.copy(detailsStyle = dev.raven.core.details.DetailsStyle(top = top))) {
        settle(800)
        check(focusedOn("Continue")) { "$top: opens on Continue" }
        val onAChoice = { listOf("Order", "Show", "Film series", "Not in your library").any(::focusedOn) }
        press("down"); settle(600)
        check(onAChoice()) { "$top: ▼ from the buttons to the choices" }
        repeat(3) { if (!focusedOn("The Night Reel") || focusedOn("Continue")) { press("down"); settle(600) } }
        check(focusedOn("The Night Reel") && !focusedOn("Continue")) { "$top: ▼ reaches the row, at what's next" }
        press("up"); settle(600)
        check(onAChoice()) { "$top: ▲ back to the choices" }
    }
    @Test fun franchiseReachedLetterbox() = franchiseReached(dev.raven.core.details.DetailsTop.LETTERBOX)
    @Test fun franchiseReachedPoster() = franchiseReached(dev.raven.core.details.DetailsTop.POSTER)
    @Test fun franchiseReachedArtwork() = franchiseReached(dev.raven.core.details.DetailsTop.ARTWORK)
    @Test fun franchiseReachedSidePanel() = franchiseReached(dev.raven.core.details.DetailsTop.SIDE_PANEL)
    @Test fun franchiseReachedFullFrame() = franchiseReached(dev.raven.core.details.DetailsTop.FULL_FRAME)
    @Test fun franchiseReachedSteady() = franchiseReached(dev.raven.core.details.DetailsTop.STEADY)

    /** Opened from a "Continue your playlists" card: at that title's entry, scrolled to and focused (OK plays from there). */
    @Test fun videoPlaylistOpenedAtAnEntry() {
        shoot("tv-playlist-at-entry", settleMs = 2_000) { c ->
            dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "p1", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists, focusOn = "s2e1")
        }
        // The sixth entry (S2:E1) holds focus, not the page's first button.
        compose.onNode(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("S2:E1", substring = true)).assertExists()
    }

    /** Holding OK on an entry: play from here, open it, mark watched up to here or unwatched from here on. */
    @Test fun videoPlaylistEntryMenu() = shoot("tv-playlist-entry-menu", settleMs = 2_000, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasText("The Night Reel") and androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.OnLongClick)).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick)
        compose.waitForIdle()
        compose.onNodeWithText("Mark watched up to here").assertExists()
    }) { c ->
        dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "p1", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists)
    }

    /** The watch diary on TV. */
    @Test fun diary() = shoot("tv-diary") { c -> dev.raven.tv.ui.settings.DiaryScreen(c.server) }

    /** Search finds what people say too. */
    /** A misspelled title: nothing by that name, and what was probably meant, a press below the letters. */
    @Test fun searchCloseMatches() = shoot("tv-search-close", act = {
        check(shows("Close matches") && shows("People with similar names")) { "both rows are there" }
        check(!shows("Nothing found")) { "nothing is said to be missing" }
        press("down"); check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription("Silver Screen", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "focused: ${focusedNodes()}" }
    }) { c ->
        dev.raven.tv.ui.search.SearchScreen(c.server, c.searchHistory, initialQuery = dev.raven.testing.MISSPELLED, onOpen = {}, onPerson = {})
    }

    @Test fun saidIn() = shoot("tv-search-said-in") { c ->
        dev.raven.tv.ui.search.SearchScreen(c.server, c.searchHistory, initialQuery = "need a bigger boat", onOpen = {}, onPerson = {}, linesOn = true)
    }

    /** Playback info with the sound's path (hi-res stereo FLAC going to a receiver). */
    @Test fun playbackInfoAudio() = playbackInfo("tv-playback-info-audio", notes = false)

    /** With every note on the picture's side (judder, dropped frames, a slow network): still fits the screen. */
    @Test fun playbackInfoNotes() = playbackInfo("tv-playback-info-notes", notes = true)

    /** The server converting: what it says it's doing with each part (the Companion's reading), in one row. */
    @Test fun playbackInfoConverting() = playbackInfo("tv-playback-info-converting", notes = false, converting = true)

    /** The channel levels under the audio's rows: 5.1, its center loudest and its surrounds nearly still. */
    @Test fun playbackInfoMeters() = playbackInfo("tv-playback-info-meters", notes = false) {
        val levels = listOf(-24.0 to -15.0, -26.0 to -16.0, -18.0 to -9.0, -40.0 to -31.0, -52.0 to -44.0, -90.0 to -90.0)
            .map { (rms, peak) -> dev.raven.core.playback.ChannelLevel(rms, peak) }
        dev.raven.showviews.ChannelMeterBars(levels.size, { levels[it] }, dev.raven.tv.ui.player.channelMeterStyle())
    }

    /** The path below the rest is built only once scrolled to, and is all there then. */
    @Test fun playbackInfoPath() {
        val step = dev.raven.testing.sampleTrail().trails.last().steps.last().step
        playbackInfo("tv-playback-info-path", notes = true, trail = dev.raven.testing.sampleTrail(), act = {
            compose.onNodeWithText("Path").assertDoesNotExist()
            repeat(30) { compose.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionDown) }; settle(400) }
        })
        compose.onNodeWithText(kotlinx.coroutines.runBlocking { step.string() }, substring = true).assertExists()
    }

    private fun playbackInfo(name: String, notes: Boolean, converting: Boolean = false, trail: dev.raven.core.playback.PlaybackTrail? = null, act: () -> Unit = {}, meters: (@androidx.compose.runtime.Composable () -> Unit)? = null) = shoot(name, act = act) { c ->
        val plan = dev.raven.core.model.PlaybackPlan(
            itemId = "m1", url = "", method = if (converting) dev.raven.core.model.PlayMethod.TRANSCODE else dev.raven.core.model.PlayMethod.DIRECT_PLAY, playSessionId = null,
            source = dev.raven.core.model.MediaSource(
                "s1", "mkv", null,
                listOf(
                    dev.raven.core.model.MediaStream(0, dev.raven.core.model.StreamKind.VIDEO, codec = "hevc", width = 1920, height = 1080, bitDepth = 10),
                    dev.raven.core.model.MediaStream(1, dev.raven.core.model.StreamKind.AUDIO, codec = "flac", language = "jpn", channels = 2, channelLayout = "stereo", sampleRate = 96_000, bitDepth = 24),
                ),
            ),
            isHls = false, audioIndex = 1, subtitleIndex = -1, externalSubtitles = emptyList(),
            transcodeReasons = if (converting) listOf("VideoCodecNotSupported") else emptyList(),
        )
        val report = dev.raven.core.playback.ServerConversion(
            videoDirect = false, audioDirect = true, videoCodec = "h264", width = 1920, height = 1080, hardware = "qsv", fps = 31f,
            parts = dev.raven.core.playback.ConversionParts(decode = "software", encode = "hardware", encoder = "h264_qsv", subtitlesBurnedIn = true, soundEncoder = "copy"),
        ).takeIf { converting }
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            dev.raven.tv.ui.player.PlaybackInfoPanel(
                plan, if (converting) "OMX.amlogic.avc.decoder.awesome" else "c2.android.hevc.decoder", "c2.android.flac.decoder",
                Modifier.align(androidx.compose.ui.Alignment.Center).padding(horizontal = 32.dp, vertical = 24.dp),
                audio = dev.raven.core.playback.AudioPath("flac", 2, 96_000, 24, dev.raven.core.playback.AudioDelivery.DECODED, "PCM float", 2, 96_000, 96_000),
                video = dev.raven.core.playback.VideoPath(
                    inCodec = if (converting) "h264" else "hevc", inWidth = 1920, inHeight = 1080, inFps = 23.976f, inRange = "SDR",
                    displayWidth = 3840, displayHeight = 2160, displayHz = 60f, displayHdr = setOf("HDR10", "HLG"),
                    droppedFrames = if (notes) 240 else 0, bufferedMs = if (notes) 1_200 else 31_000, networkBps = if (notes) 4_000_000 else 220_000_000, fileBps = 9_400_000,
                    subtitles = dev.raven.core.words.words("subdraw_libass_file"), secondSubtitle = Words.plain("English"),
                    convertingTo = dev.raven.core.words.Words.plain("H.264 · up to 1080p · 8.0 Mbps").takeIf { converting }, serverReport = report,
                ),
                trail = trail,
                meters = meters,
            )
        }
    }

    /** Asked once per new output with more than two speakers, while upmixing is on. */
    @Test fun speakersQuestion() = shoot("tv-speakers-question") { _ ->
        dev.raven.tv.ui.player.SpeakersQuestionDialog(dev.raven.core.playback.SoundOutput(dev.raven.core.playback.OutputKind.HDMI, "DENON-AVR", 8), onAnswer = {}, onLater = {}, title = "Your sound", laterLabel = "Skip")
    }

    /** A new output while stereo plays: a quiet note in a corner. */
    @Test fun speakersBanner() = shoot("tv-speakers-banner") { c ->
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            coil3.compose.AsyncImage(c.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            with(dev.raven.tv.ui.player.SpeakersUiPreview) { banner() }
        }
    }

    /** The ambient screensaver. */
    @Test fun ambient() = shoot("tv-ambient") { c ->
        dev.raven.tv.ui.ambient.AmbientScreen(
            listOf(dev.raven.core.ambient.AmbientSlide(MediaItem("series-1", "The Night Reel", ItemKind.SERIES), dev.raven.core.words.words("ambient_up_next"), "The Night Reel", "S2 · E5")),
            c.server, onOpen = {}, onDismiss = {},
        )
    }

    /** "Your year" on TV. */
    @Test fun stats() = shoot("tv-stats") { c -> dev.raven.tv.ui.settings.StatsScreen(c.server) }

    /** The year chosen from its line. */
    @Test fun statsYear() = shoot("tv-stats-year", act = {
        check(focusedHasText("Year")) { "opens on it; focused: ${focusedNodes()}" }
        press("ok"); settle(500)
    }) { c -> dev.raven.tv.ui.settings.StatsScreen(c.server) }

    /** ▼ walks down "Your year" part by part, so the page scrolls to its end. */
    @Test fun statsScrolls() = shoot("tv-stats-scrolled", act = {
        settle(800)
        repeat(6) { press("down") }
        settle(800)
        check(focusedHasText("server's record") || focusedHasText("watch diary")) { "▼ should reach the note at the bottom" }
        // The note says where the figures come from: the watch diary, else the server's record.
        compose.onNode(androidx.compose.ui.test.hasText("server's record", substring = true) or androidx.compose.ui.test.hasText("watch diary", substring = true)).assertIsDisplayed()
    }) { c -> dev.raven.tv.ui.settings.StatsScreen(c.server) }

    /** Timed lyrics beside a song's cover. */
    @Test fun lyrics() = shoot("tv-lyrics") { c ->
        val lyrics = dev.raven.core.music.Lyrics(
            listOf("Lights go down", "The reel begins to turn", "Silver on the screen", "We hold our breath", "And the city fades to grain").mapIndexed { i, t ->
                dev.raven.core.music.LyricLine(t, i * 4_000L)
            },
            synced = true,
        )
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            coil3.compose.AsyncImage(c.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            dev.raven.tv.ui.player.LyricsView(lyrics, positionMs = 9_000, modifier = Modifier.align(androidx.compose.ui.Alignment.CenterEnd))
        }
    }

    /** More's Quality: what plays now, and the downloads' sizes that are smaller than the file, 720p chosen. */
    @Test fun playerMoreQuality() = shoot("tv-player-more-quality", act = {
        settleUntil("the quality line") { shows("720p · 4 Mbps") }
        check(shows("Automatic") && shows("Original") && shows("360p")) { "every size is offered" }
    }, server = FakeServer().apply {
        playbackPlanFor = { id, _, _ ->
            dev.raven.core.model.PlaybackPlan(
                itemId = id, url = "http://127.0.0.1:9/master.m3u8?VideoBitrate=4000000", method = dev.raven.core.model.PlayMethod.TRANSCODE, playSessionId = "p1",
                source = runBlocking { mediaSource(id) }, isHls = true, audioIndex = 1, subtitleIndex = -1, externalSubtitles = emptyList(),
                transcodeReasons = listOf("ContainerBitrateExceedsLimit"),
            )
        }
    }) { c ->
        val context = androidx.compose.ui.platform.LocalContext.current
        val session = androidx.compose.runtime.remember {
            c.playersOpen.value = 1
            c.choosePlayerQuality(dev.raven.core.downloads.DownloadQuality.MEDIUM)
            dev.raven.android.playback.PlaybackSession(context, c.server, c.playbackSettings, deviceNoun = "This TV", onEnded = {}, trackMemory = c.trackMemory).also { it.load("m1", fromStart = true) }
        }
        val choices = dev.raven.tv.ui.player.rememberPlayerChoices(session, c.playbackSettings, c.server, null, false, onSleep = { _, _ -> }, onDone = {}, app = c)
        Box(Modifier.fillMaxSize()) {
            dev.raven.tv.ui.player.MoreSheet(listOf(dev.raven.tv.ui.player.MoreTab("settings", "Settings") { dev.raven.tv.ui.player.PlayerChoicesTab(choices) }), null, {},
                Modifier.align(androidx.compose.ui.Alignment.BottomStart))
        }
    }

    @Test fun playerMore() = shoot("tv-player-more", act = {
        press("down")
        check(focusedHasText("Info")) { "Down from the tabs lands on the first of the tools; focused: ${focusedNodes()}" }
    }) { c ->
        val tools = listOf("Info", "Write", "Send a report…").map { dev.raven.tv.ui.player.PlayerAction(it) {} }
        val context = androidx.compose.ui.platform.LocalContext.current
        val session = androidx.compose.runtime.remember {
            dev.raven.android.playback.PlaybackSession(context, c.server, c.playbackSettings, deviceNoun = "This TV", onEnded = {}, trackMemory = c.trackMemory)
        }
        // The Settings tab over a real session: its defaults come from this device's settings.
        val choices = dev.raven.tv.ui.player.rememberPlayerChoices(session, c.playbackSettings, c.server, null, false, onSleep = { _, _ -> }, onDone = {})
        Box(Modifier.fillMaxSize()) {
            dev.raven.tv.ui.player.MoreSheet(listOf(dev.raven.tv.ui.player.MoreTab("settings", "Settings") { dev.raven.tv.ui.player.PlayerChoicesTab(choices, tools) }), null, {},
                Modifier.align(androidx.compose.ui.Alignment.BottomStart))
        }
    }

    /** The player's subtitle look for this show: four looks, smart styling picked (the household's), its colour, and Save as a track for admins. */
    @Test fun playerSubtitleLook() = shoot("tv-player-subtitle-look", act = {
        // In the player, More focuses its page's first stop; here the page stands alone, so the test does.
        compose.onAllNodes(androidx.compose.ui.test.hasText("Smart styling") and androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.RequestFocus))
            .onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        settle(300)
        check(focusedHasText("Smart styling")) { "Smart styling is focused; focused: ${focusedNodes()}" }
    }) { _ ->
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF101418))) {
            androidx.compose.foundation.layout.Column(
                Modifier.align(androidx.compose.ui.Alignment.BottomStart).padding(32.dp).width(560.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                dev.raven.tv.ui.player.SubtitleLookPage(
                    dev.raven.core.playback.SubtitleLook.SMART, onLook = {}, onSave = {},
                    accent = dev.raven.core.playback.SubtitleAccent.AMBER.argb, onAccent = {}, fromHousehold = true,
                )
            }
        }
    }

    /** "Will started a Live Group Session": the join prompt off the player, Join focused (late: Join at …, Start from the beginning). */
    /** A part watched live is over: the group's titles by their covers, the first focused, and how long there is to choose. */
    @Test fun sessionContinue() = shoot("tv-session-continue", act = {
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription("The Night Reel, S1:E3")).fetchSemanticsNodes().isNotEmpty()) { "focused: ${focusedNodes()}" }
    }) { c ->
        dev.raven.tv.ui.partners.ContinueDialog(c, dev.raven.core.partners.SessionChoosing(System.currentTimeMillis() + 45_000, (c.server as FakeServer).sampleOptions()), onEnd = {}, onChoose = {})
    }

    /** The page of a title the next live session doesn't play can have it play this one; the card of the one it plays says so. */
    @Test fun groupPagePlayInSession() {
        val server = dev.raven.testing.PlaylistsServer().apply {
        starts = 14
        groupOnBothWays()
        val at = System.currentTimeMillis() + 3 * 3_600_000L
        val party = dev.raven.core.partners.WatchParty("g1", at, at, partId = "reel4", partLabel = "Reel 4", runId = "g1~reel-all", playsTitle = "Night Reel Complete")
        base.partnerInfo = base.partnerInfo.copy(groups = base.partnerInfo.groups.map { it.copy(party = party, schedule = it.schedule!!.copy(party = dev.raven.core.partners.PartyTime(listOf(4)))) })
        base.companionFeatures += dev.raven.core.partners.SessionTitles.FEATURE
    }
        shoot("tv-group-page-session", settleMs = 1_500, server = server, setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }, act = {
            check(compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Live session")).fetchSemanticsNodes().size == 1) { "one title marked" }
            press("right"); settle(300)
            check(focusedHasText("Play this in the live session")) { "beside Play; focused: ${focusedNodes()}" }
            press("ok"); settle(800)
            check(server.base.sessionTitlesChosen == listOf("g1~reel-films")) { server.base.sessionTitlesChosen.toString() }
            check(!shows("Play this in the live session") && shows("The next live session now plays Night Reel Essentials.")) { "done, and said" }
            check(focusedHasText("Play ")) { "focus is on Play; focused: ${focusedNodes()}" }
        }) { c -> dev.raven.tv.ui.partners.GroupScreen(c, "g1~reel-films", null, onPlay = {}) { _, _ -> } }
    }

    /** With several titles, the sessions are shared out; choosing one each gives each its own days and time, and focus stays on the choice. */
    @Test fun sessionForEachTitle() = shoot("tv-party-each", act = {
        settle(400)
        choose("Titles"); settle(600)
        choose("A session for each title"); settle(600)
        check(focusedHasText("Titles")) { "still on the choice; focused: ${focusedNodes()}" }
        check(shows("The Night Reel") && shows("Thu") && shows("Fri")) { "each on a day of its own" }
    }) { _ ->
        val titles = listOf(dev.raven.core.partners.GroupTitle("s1", "The Night Reel"), dev.raven.core.partners.GroupTitle("m1", "Raven"))
        var schedule by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(dev.raven.core.partners.GroupSchedule(party = dev.raven.core.partners.PartyTime(listOf(4)))) }
        val first = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.foundation.layout.Column(Modifier.padding(48.dp)) { dev.raven.tv.ui.partners.PartyTimePicker(schedule, { schedule = it }, Modifier.focusRequester(first), titles) }
        androidx.compose.runtime.LaunchedEffect(Unit) { first.requestFocus() }
    }

    /** A live session's time is set by the hour and the minutes, as the release time is. */
    @Test fun sessionTime() = shoot("tv-party-time", act = {
        settle(400)
        press("down"); settle(200); press("ok"); settle(600)
        press("right"); settle(200)
        press("down"); settle(200); press("right"); settle(200)
        check(shows("9:15")) { "an hour and a quarter on; focused: ${focusedNodes()}" }
    }) { _ ->
        var schedule by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(dev.raven.core.partners.GroupSchedule(party = dev.raven.core.partners.PartyTime(listOf(4)))) }
        val first = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.foundation.layout.Column(Modifier.padding(48.dp)) { dev.raven.tv.ui.partners.PartyTimePicker(schedule, { schedule = it }, Modifier.focusRequester(first)) }
        androidx.compose.runtime.LaunchedEffect(Unit) { first.requestFocus() }
    }

    @Test fun sessionJoinPrompt() = shoot("tv-session-join", act = {
        settle(400)
        check(focusedHasText("Join at 2:00")) { "Join is focused; focused: ${focusedNodes()}" }
    }) { c ->
        val s = (c.server as FakeServer).sampleSession(positionMs = 120_000)
        val prompt = dev.raven.core.partners.SessionPrompt.of(s, s.serverTimeMs)!!
        check(prompt.choices.map { it.label.en() } == listOf("Join at 2:00", "Start from the beginning", "Not now")) { prompt.choices.toString() }
        dev.raven.tv.ui.partners.SessionJoinDialog(prompt, onDismiss = {}, onChoose = {})
    }

    /** Whether to be there: a live session planned is bright, an episode coming out (or out, to watch any time) plain. */
    @Test fun togetherRowScheduled() {
        // Will's group watches live tonight; Frank's only lets an episode out (and has the one before it out).
        val now = System.currentTimeMillis()
        fun ep(n: Int, group: String?) = dev.raven.core.model.MediaItem("s1e$n", "Episode $n", dev.raven.core.model.ItemKind.EPISODE,
            seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = n, watchGroupId = group)
        val weekly = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY, day = 4, hour = 19)
        fun group(id: String, name: String, locked: String, party: dev.raven.core.partners.WatchParty? = null) = dev.raven.core.partners.WatchGroup(
            id, "series-1", "The Night Reel", listOf(dev.raven.core.writing.UserRef("u-$id", name)), 0, weekly, lockedFromId = locked, opensAtMs = now + 1, opensDay = 4, party = party)
        val info = dev.raven.core.partners.PartnersInfo(listOf(
            group("g1", "Will", "s1e4", dev.raven.core.partners.WatchParty("g1", now + 3 * 86_400_000L, now + 3 * 86_400_000L)), group("g2", "Frank", "s1e3"), group("g3", "Jane", "s1e4"),
        ), emptyList(), emptyList())
        val eps = (1..6).map { ep(it, null) }
        val seen = mapOf("g1" to 3, "g2" to 2, "g3" to 2)
        val keep = dev.raven.core.partners.KeepUp.of("series-1", eps, info.groups.map { g -> dev.raven.core.partners.PartnerProgress(g.id, "u-${g.id}", g.others.first().name, (1..seen.getValue(g.id)).map { "s1e$it" }.toSet(), null, null) })
            .copy(own = seen.mapValues { (_, n) -> (1..n).map { "s1e$it" }.toSet() })
        val row = dev.raven.core.rows.MediaRow(dev.raven.core.partners.TogetherRow.KEY, dev.raven.core.partners.TogetherRow.TITLE, listOf(ep(4, "g1"), ep(3, "g2"), ep(3, "g3")), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE))
        shoot("tv-together-scheduled", act = {
            waitFor { shows("New episode") }; press("down"); settle(1_000)
            // What's out now comes before a session days away; that group's own card says it's live, and the caption the rest.
            check(shows("New episode") && shows("Frank") && shows("Will") && shows("Jane")) { "each group by name" }
            press("up"); settle(600)
            repeat(2) { if (!focusedHasText("Will")) { press("right"); settle(800) } }
            press("down"); settle(1_000)
            check(shows("Watch live")) { "the group with the session; focused: ${focusedNodes()}" }
            check(shows("Episode out Thursday")) { "the release under the live session" }
        }) { c ->
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.components.LocalPartnersInfo provides info, dev.raven.tv.ui.components.LocalGroupStandings provides mapOf("series-1" to keep)) {
                dev.raven.tv.ui.partners.TogetherHost(c, true, onPlay = {}, onOpenShow = { _, _ -> }) {
                    dev.raven.tv.ui.rows.RowsPage(listOf(row), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, startOnRows = true)
                }
            }
        }
    }

    /** The Steady home's Watching together row: a playlist's picture whole on its invite, the card's words short (the caption has the rest), the start card's words clear of one another. */
    @Test fun togetherRowSteady() {
        val server = dev.raven.testing.SquarePlaylistsServer()
        val invite = dev.raven.core.partners.IncomingRequest("rq1", "user-3", "Jessica", "square0", "Booth Saga Chronological Order", "g9", listOf("Jessica"), 0)
        val now = System.currentTimeMillis()
        val group = dev.raven.core.partners.WatchGroup("g1", "series-1", "The Night Reel", listOf(dev.raven.core.writing.UserRef("u-1", "Will")), 0,
            dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY, day = 4, hour = 19), lockedFromId = "s1e1", opensAtMs = now + 300 * 86_400_000L, opensDay = 4)
        val eps = (1..3).map { dev.raven.core.model.MediaItem("s1e$it", "Episode $it", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = it) }
        val keep = dev.raven.core.partners.KeepUp.of("series-1", eps, listOf(dev.raven.core.partners.PartnerProgress("g1", "u-1", "Will", emptySet(), null, null))).copy(own = mapOf("g1" to emptySet()))
        val row = dev.raven.core.rows.MediaRow(dev.raven.core.partners.TogetherRow.KEY, dev.raven.core.partners.TogetherRow.TITLE,
            listOf(dev.raven.core.model.MediaItem("square0", "Booth Saga Chronological Order", dev.raven.core.model.ItemKind.PLAYLIST), eps[0].copy(watchGroupId = "g1"), dev.raven.core.partners.TogetherRow.start),
            dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE))
        shoot("tv-together-steady", { c -> c.displaySettings.savePrefs("user-1", steadyHome.copy(tvRowMarker = true)) }, server = server, act = {
            waitFor { shows("Invited") }; press("down"); settle(1_000)
            check(shows("1 / 2")) { "the row's name and place among the invite's cards, whole" }
            check(shows("Jessica") && shows("Invited you") && shows("Will")) { "the invite first, then the group" }
        }) { c ->
            androidx.compose.runtime.CompositionLocalProvider(
                dev.raven.tv.ui.components.LocalPartnersInfo provides dev.raven.core.partners.PartnersInfo(listOf(group), listOf(invite), emptyList()),
                dev.raven.tv.ui.components.LocalGroupStandings provides mapOf("series-1" to keep),
            ) {
                dev.raven.tv.ui.partners.TogetherHost(c, true, onPlay = {}, onOpenShow = { _, _ -> }) {
                    dev.raven.tv.ui.rows.RowsPage(listOf(row), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, startOnRows = true)
                }
            }
        }
    }

    /** A long line of who's where wraps in the Steady caption, everyone in it, and the title stays where a short one has it. */
    @Test fun togetherRowSteadyEveryone() {
        val people = listOf("Alexandra", "Bartholomew", "Christopher")
        val group = dev.raven.core.partners.WatchGroup("g1", "series-1", "The Night Reel", people.map { dev.raven.core.writing.UserRef("u-$it", it) }, 0,
            dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY, day = 4, hour = 19), lockedFromId = "s1e1", opensAtMs = System.currentTimeMillis() + 300 * 86_400_000L, opensDay = 4)
        val overview = "The booth has been dark for a year. ".repeat(8)
        val eps = (1..3).map { dev.raven.core.model.MediaItem("s1e$it", "Episode $it", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = it, overview = overview) }
        val keep = dev.raven.core.partners.KeepUp.of("series-1", eps, people.map { dev.raven.core.partners.PartnerProgress("g1", "u-$it", it, emptySet(), null, null) }).copy(own = mapOf("g1" to emptySet()))
        val row = dev.raven.core.rows.MediaRow(dev.raven.core.partners.TogetherRow.KEY, dev.raven.core.partners.TogetherRow.TITLE,
            listOf(eps[0].copy(watchGroupId = "g1"), dev.raven.core.partners.TogetherRow.start), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE))
        shoot("tv-together-steady-everyone", { c -> c.displaySettings.savePrefs("user-1", steadyHome) }, act = {
            waitFor { shows("Bartholomew") }; press("down"); settle(1_000)
            val line = compose.onAllNodesWithText("Bartholomew", substring = true).onFirst().fetchSemanticsNode()
            val laid = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            line.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(laid)
            check(laid.single().lineCount == 2 && !laid.single().hasVisualOverflow) { "everyone on two lines: ${laid.single().lineCount}" }
            val top = topOf("The Night Reel")
            press("right"); settle(1_000)
            val other = topOf("Watch with someone")
            press("left"); settle(1_000)
            check(kotlin.math.abs(top - other) < 1f) { "the title stays put: $top, $other" }
        }) { c ->
            androidx.compose.runtime.CompositionLocalProvider(
                dev.raven.tv.ui.components.LocalPartnersInfo provides dev.raven.core.partners.PartnersInfo(listOf(group), emptyList(), emptyList()),
                dev.raven.tv.ui.components.LocalGroupStandings provides mapOf("series-1" to keep),
            ) {
                dev.raven.tv.ui.partners.TogetherHost(c, true, onPlay = {}, onOpenShow = { _, _ -> }) {
                    dev.raven.tv.ui.rows.RowsPage(listOf(row), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, startOnRows = true)
                }
            }
        }
    }

    /** A part out on a date next year, in each caption width: the date never breaks; who's where goes under it whole. */
    @Test fun togetherCaptionDate() {
        val day = java.time.LocalDate.of(java.time.LocalDate.now().year + 1, 11, 14).toEpochDay()
        val group = dev.raven.core.partners.WatchGroup("g1", "series-1", "The Night Reel", listOf(dev.raven.core.writing.UserRef("u-1", "joey")), 0,
            dev.raven.core.partners.GroupSchedule(broadcasts = mapOf("series-1" to 2027)),
            titleList = listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel", lockedFromId = "s1e1", opensOn = day, broadcastYear = 2027)))
        val eps = (1..3).map { dev.raven.core.model.MediaItem("s1e$it", "Episode $it", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = it) }
        val keep = dev.raven.core.partners.KeepUp.of("series-1", eps, listOf(dev.raven.core.partners.PartnerProgress("g1", "u-1", "joey", emptySet(), null, null))).copy(own = mapOf("g1" to emptySet()))
        shoot("tv-together-caption-date", act = {
            val lines = compose.onAllNodesWithText("New episode", substring = true).fetchSemanticsNodes()
            check(lines.size == 3) { "three captions: ${lines.size}" }
            lines.forEach { n ->
                val laid = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                n.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(laid)
                val t = laid.single()
                val said = (0 until t.lineCount).map { t.layoutInput.text.text.substring(t.getLineStart(it), t.getLineEnd(it, true)) }
                check(!t.hasVisualOverflow && "joey level" in said.last() && Regex("20\\d\\d").containsMatchIn(said.first())) { "the date whole, then who: $said" }
            }
        }) { _ ->
            androidx.compose.runtime.CompositionLocalProvider(
                dev.raven.tv.ui.components.LocalPartnersInfo provides dev.raven.core.partners.PartnersInfo(listOf(group), emptyList(), emptyList()),
                dev.raven.tv.ui.components.LocalGroupStandings provides mapOf("series-1" to keep),
            ) {
                Box(Modifier.fillMaxSize().padding(48.dp)) {
                    val item = eps[0].copy(watchGroupId = "g1")
                    @Composable fun Caption(at: androidx.compose.ui.Alignment, end: Boolean, size: dev.raven.core.pages.CaptionSize, steady: Boolean = false) =
                        dev.raven.tv.ui.components.ArtCaption(item, "Continue Watching and Next Up with your groups", end, null, Modifier.align(at), size = size, inTogetherRow = true, steady = steady)
                    Caption(androidx.compose.ui.Alignment.BottomEnd, true, dev.raven.core.pages.CaptionSize.MINIMAL)
                    Caption(androidx.compose.ui.Alignment.BottomStart, false, dev.raven.core.pages.CaptionSize.NORMAL)
                    Caption(androidx.compose.ui.Alignment.TopStart, false, dev.raven.core.pages.CaptionSize.NORMAL, steady = true)
                }
            }
        }
    }

    /** The Watching together row of [groups] on a page drawn as [content]. */
    @androidx.compose.runtime.Composable
    private fun GroupsRow(c: AppContainer, groups: dev.raven.testing.SampleGroups, onPlay: (dev.raven.core.model.MediaItem) -> Unit = {}, onOpenGroup: ((String, String?) -> Unit)? = null, content: @androidx.compose.runtime.Composable (dev.raven.core.rows.MediaRow) -> Unit) {
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.components.LocalPartnersInfo provides groups.info, dev.raven.tv.ui.components.LocalGroupStandings provides groups.standings) {
            dev.raven.tv.ui.partners.TogetherHost(c, true, onPlay = onPlay, onOpenShow = { _, _ -> }, onOpenGroup = onOpenGroup) { content(groups.row()) }
        }
    }

    private fun otherRow(key: String) = dev.raven.core.rows.MediaRow(key, dev.raven.core.words.Words.plain(key), (1..4).map { dev.raven.core.model.MediaItem("$key-$it", "$key film $it", dev.raven.core.model.ItemKind.MOVIE) }, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE))

    /** Down lands on the cards, ▲ goes to the groups' names and then the row above; along the names the cards change, and ▼ goes back to them. */
    private fun groupNamesByRemote(shotOnNames: String) {
        // The page alone has no focus until the first press.
        if (!focusedHasText("Above film")) { press("down"); settle(600) }
        press("down"); settle(1_000)
        check(focusedSays("The Night Reel")) { "down lands on a card; focused: ${focusedNodes()}" }
        check(shows("Sunday Night Movies") && shows("Suzy and Kim") && shows("24m left") && shows("Waiting")) { "each group with how it stands" }
        check(shows("1 ahead") && shows("1 behind")) { "the people say where they are" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$shotOnNames-card.png")
        press("up"); settle(600)
        check(focusedHasText("Sunday Night Movies")) { "up to the names, on the one shown; focused: ${focusedNodes()}" }
        press("right"); settle(1_000)
        check(focusedHasText("Suzy and Kim")) { "along the names; focused: ${focusedNodes()}" }
        check(shows("Harbour Lights") && !shows("Second Feature")) { "the cards are that group's" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$shotOnNames.png")
        press("down"); settle(1_000)
        check(focusedSays("Harbour Lights")) { "down past the people to the card; focused: ${focusedNodes()}" }
        press("up", "up"); settle(1_000)
        check(focusedHasText("Above film")) { "and up to the row above; focused: ${focusedNodes()}" }
        press("down"); settle(1_000)
        check(focusedSays("Harbour Lights")) { "back into the group left; focused: ${focusedNodes()}" }
        press("down"); settle(1_000)
        check(focusedHasText("Below film")) { "down goes on to the row below; focused: ${focusedNodes()}" }
        press("up"); settle(1_000)
        check(focusedSays("Harbour Lights")) { "up from below lands on a card too; focused: ${focusedNodes()}" }
    }

    @Test fun togetherGroupsSteady() = shoot("tv-together-groups-steady", { c -> c.displaySettings.savePrefs("user-1", steadyHome.copy(tvRowMarker = true)) }, act = { groupNamesByRemote("tv-together-groups-steady-names") }) { c ->
        GroupsRow(c, dev.raven.testing.SampleGroups()) { row -> dev.raven.tv.ui.rows.RowsPage(listOf(otherRow("Above"), row, otherRow("Below")), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, startOnRows = true) }
    }

    @Test fun togetherGroupsRows() = shoot("tv-together-groups-rows", { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.ROWS)) }, act = { groupNamesByRemote("tv-together-groups-rows-names") }) { c ->
        GroupsRow(c, dev.raven.testing.SampleGroups()) { row -> dev.raven.tv.ui.rows.RowsPage(listOf(otherRow("Above"), row, otherRow("Below")), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, startOnRows = true) }
    }

    /** OK on a group's name opens its page on its most pressing title; holding it offers the whole group's own choices, on rows and over full-screen artwork. */
    private fun groupNamePress(opened: List<String>) {
        if (!somethingFocused()) { press("down"); settle(1_000) }
        press("up"); settle(600)
        press("ok"); settle(600)
        check(opened == listOf("movies~series-1")) { "its page: $opened" }
        holdKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        check(focusedHasText("Watch live") && shows("Open the group page")) { "the menu, on tonight's session; focused: ${focusedNodes()}" }
        check(shows("Schedule") && shows("Add a title to the group") && shows("Leave the group with")) { "the whole group's choices" }
        check(opened.size == 1) { "letting go opened nothing: $opened" }
        compose.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/tv-together-group-menu-open.png")
        chooseExactly("Open the group page"); settle(600)
        check(opened == listOf("movies~series-1", "movies")) { "from the menu: $opened" }
    }

    @Test fun togetherGroupMenu() {
        val opened = mutableListOf<String>()
        shoot("tv-together-group-menu", { c -> withSampleGroups(c) }, act = { groupNamePress(opened) }) { c ->
            GroupsRow(c, dev.raven.testing.SampleGroups(), onOpenGroup = { g, _ -> opened += g }) { row -> dev.raven.tv.ui.rows.RowsPage(listOf(row, otherRow("Below")), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, startOnRows = true) }
        }
    }

    @Test fun togetherGroupMenuFullArt() {
        val opened = mutableListOf<String>()
        shoot("tv-together-group-menu-full-art", { c -> withSampleGroups(c) }, act = { groupNamePress(opened) }) { c ->
            GroupsRow(c, dev.raven.testing.SampleGroups(), onOpenGroup = { g, _ -> opened += g }) { row -> dev.raven.tv.ui.home.FullArtPage(listOf(row, otherRow("Below")), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, onEditPage = {}) }
        }
    }

    private suspend fun withSampleGroups(c: AppContainer) {
        (c.server as dev.raven.testing.FakeServer).partnerInfo = dev.raven.testing.SampleGroups().info
        c.refreshPartners()
    }

    /** Rows down a side: ▲ ▼ move along the column, and past its first card to the names. */
    @Test fun togetherGroupsSide() = shoot("tv-together-groups-side", { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.ROWS, tvRowPlace = dev.raven.core.pages.RowPlace.RIGHT)) }, act = {
        if (!somethingFocused()) { press("down"); settle(600) }
        if (focusedHasText("Above film")) { press("down"); settle(1_000) }
        check(focusedSays("The Night Reel")) { "on a card; focused: ${focusedNodes()}" }
        press("down"); settle(600)
        check(focusedSays("Second Feature")) { "along the column; focused: ${focusedNodes()}" }
        press("up", "up"); settle(600)
        check(focusedHasText("Sunday Night Movies")) { "past the first card to the names; focused: ${focusedNodes()}" }
        press("right"); settle(1_000)
        check(focusedHasText("Suzy and Kim")) { "along the names; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-together-groups-side-names.png")
        press("down"); settle(1_000)
        check(focusedSays("Harbour Lights")) { "down to its card; focused: ${focusedNodes()}" }
        press("up", "up"); settle(1_000)
        check(focusedHasText("Above film")) { "and up to the row before; focused: ${focusedNodes()}" }
    }) { c ->
        GroupsRow(c, dev.raven.testing.SampleGroups()) { row -> dev.raven.tv.ui.rows.RowsPage(listOf(otherRow("Above").let { it.copy(items = it.items.take(1)) }, row), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, startOnRows = true) }
    }

    /** One title at a time, no cards: ▲ from the title goes to the names, and ▼ back to it. */
    @Test fun togetherGroupsOneTitle() = shoot("tv-together-groups-one-title", { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.ROWS)) }, act = {
        press("down"); settle(1_000)
        check(shows("The Night Reel") && somethingFocused() && !focusedHasText("Sunday Night Movies")) { "on the title; focused: ${focusedNodes()}" }
        check(shows("SUNDAY NIGHT MOVIES") && !shows("Suzy and Kim")) { "the group shown is named in the caption, alone" }
        press("up"); settle(600)
        check(focusedHasText("Sunday Night Movies")) { "up to the names; focused: ${focusedNodes()}" }
        press("right"); settle(1_000)
        check(focusedHasText("Suzy and Kim") && shows("Harbour Lights")) { "the next group and its title; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-together-groups-one-title-names.png")
        press("down"); settle(1_000)
        check(somethingFocused() && !shows("Suzy and Kim") && shows("SUZY AND KIM")) { "back to the title, the names gone; focused: ${focusedNodes()}" }
        press("up"); settle(600)
        check(focusedHasText("Suzy and Kim")) { "the names again; focused: ${focusedNodes()}" }
        settle(7_000)
        check(somethingFocused() && !shows("Suzy and Kim")) { "gone with nothing pressed, focus on the title; focused: ${focusedNodes()}" }
        press("right"); settle(1_000)
        check(shows("Watch with someone")) { "right steps through that group's titles" }
        press("down"); settle(1_000)
        check(focusedHasText("Below film")) { "down goes on; focused: ${focusedNodes()}" }
    }) { c ->
        GroupsRow(c, dev.raven.testing.SampleGroups()) { row -> dev.raven.tv.ui.rows.RowsPage(listOf(row, otherRow("Below")), mapOf(row.key to dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.SHOWCASE, cards = false)), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, startOnRows = true) }
    }

    /** The same with rows down a side, and the names of the user's lists: Up brings them there too, and OK opens the list. */
    @Test fun watchlistsOneTitle() {
        val opened = mutableListOf<String>()
        shoot("tv-watchlists-one-title", setup = { c ->
            c.displaySettings.savePrefs("user-1", rowsHome.copy(tvRowPlace = dev.raven.core.pages.RowPlace.RIGHT)); twoWatchlists(c)
            c.displaySettings.save("user-1", dev.raven.core.rows.MediaRow(dev.raven.core.rows.ContinueAndNext.KEY, dev.raven.core.words.Words.plain(""), emptyList(), dev.raven.core.rows.RowDisplay()), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.SHOWCASE, cards = false))
        }, act = {
            settleUntil("the list shown is named, alone") { shows("SATURDAY MORNINGS") && !shows("Evenings") }
            if (!somethingFocused()) { press("down"); settle(600) }
            press("up")
            settleUntil("up brings the names") { focusedHasText("Saturday mornings") && shows("Evenings") }
            press("right")
            settleUntil("the next list") { focusedHasText("Evenings") }
            press("ok"); check(opened.size == 1) { "OK opens it: $opened" }
        }) { c -> HomeWithLists(c, opened) }
    }

    @Test fun togetherGroupsStacked() = shoot("tv-together-groups-stacked", { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.STACKED)) }, act = { groupNamesByRemote("tv-together-groups-stacked-names") }) { c ->
        GroupsRow(c, dev.raven.testing.SampleGroups()) { row -> dev.raven.tv.ui.rows.RowsPage(listOf(otherRow("Above"), row, otherRow("Below")), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, startOnRows = true) }
    }

    /** Over full-screen artwork the names come only when asked for, a group that's waiting mentioned meanwhile: ▲ brings them, ◀ ▶ change the group and its picture. */
    @Test fun togetherGroupsFullArt() {
        var played: String? = null
        shoot("tv-together-groups-full-art", act = {
            waitFor { shows("HORROR CLUB") }
            check(shows("Paper Moons") && !shows("Sunday Night Movies")) { "the invite first, no other names" }
            if (!somethingFocused()) { press("down"); settle(1_000) }
            if (shows("Below film 1")) { press("up"); settle(1_000) }
            press("up"); settle(600)
            press("right"); settle(1_000)
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-together-groups-full-art-names.png")
            check(shows("The Night Reel") && !shows("Paper Moons")) { "the next group's title" }
            press("down"); settle(1_000)
            check(shows("Horror Club · Jane invited you") && !shows("Suzy and Kim")) { "the names gone, the invite still mentioned" }
        }) { c -> GroupsRow(c, dev.raven.testing.SampleGroups(invited = true), onPlay = { played = it.id }) { row -> dev.raven.tv.ui.home.FullArtPage(listOf(row, otherRow("Below")), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, onEditPage = {}) } }
        press("down"); settle(600)
        check(shows("Below film 1")) { "down from the titles goes to the next row" }
        check(played == null) { "nothing played on the way: $played" }
    }

    /** A group on a break in a playlist: its card says so, how long is left, what follows and where everyone stands. */
    @Test fun togetherBreakFullArt() = shoot("tv-together-break-full-art", act = {
        waitFor { shows("The Night Reel") }
        if (!somethingFocused()) { press("down"); settle(1_000) }
        press("up"); settle(600)
        repeat(3) { if (!shows("Far Signal in Release Order")) { press("right"); settle(1_000) } }
        check(shows("Break: 28 days left") && shows("Next: Far Signal: The Return") && shows("Ahead")) { "the break, what follows and the standing" }
    }) { c -> GroupsRow(c, dev.raven.testing.SampleGroups()) { _ -> dev.raven.tv.ui.home.FullArtPage(listOf(dev.raven.testing.SampleGroups().resting()), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, onEditPage = {}) } }

    /** The names under the page's own label with the caption at the top, and the caption under them. */
    @Test fun togetherGroupsFullArtLabelled() = shoot("tv-together-groups-full-art-labelled", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvArrangement = dev.raven.core.pages.PageArrangement.FULL_ART, tvCaptionCorner = dev.raven.core.pages.CaptionCorner.TOP_LEFT, tvClock = true))
    }, act = {
        waitFor { shows("SUNDAY NIGHT MOVIES") }
        if (!somethingFocused()) { press("down"); settle(1_000) }
        press("up"); settle(600)
        check(shows("Suzy and Kim")) { "the names" }
    }) { c ->
        GroupsRow(c, dev.raven.testing.SampleGroups()) { row ->
            dev.raven.tv.ui.home.FullArtPage(listOf(row, otherRow("Below")), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, onEditPage = {},
                header = { dev.raven.tv.ui.home.SectionLabel("Home", "Films", androidx.compose.ui.Modifier.padding(start = 58.dp, end = 58.dp, top = 24.dp, bottom = 8.dp)) })
        }
    }

    /** Naming a group: everyone sees it, and an older Companion isn't asked. */
    @Test fun groupNameDialog() = shoot("tv-group-name", setup = { c -> c.refreshPartners() }, act = { settle(400) }) { c ->
        dev.raven.tv.ui.partners.GroupNameDialog(c, c.partners.collectAsState().value!!.groups.first().copy(name = "Sunday Night Movies")) {}
    }

    /** Will's group is watching now: its card comes first in Watching together, says so, and OK asks before anything plays. */
    @Test fun togetherRowLive() {
        fun ep(n: Int, group: String?) = dev.raven.core.model.MediaItem("s1e$n", "Episode $n", dev.raven.core.model.ItemKind.EPISODE,
            seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = n, watchGroupId = group)
        val row = dev.raven.core.rows.MediaRow(dev.raven.core.partners.TogetherRow.KEY, dev.raven.core.partners.TogetherRow.TITLE, listOf(ep(4, "g2"), ep(2, "g1")), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE))
        var played: String? = null
        shoot("tv-together-live", setup = { c ->
            (c.server as FakeServer).let { it.watchSessionState = it.sampleSession(positionMs = 120_000) }
            c.groupSessions.refreshLive(); c.refreshPartners()
        }, act = {
            waitFor { shows("Live now") }
            check(shows("Will is watching · S1:E2")) { "who is in it" }
            press("down"); settle(1_000)
            check(somethingFocused()) { "a card has focus" }
        }) { c -> LiveRow(c, row) { played = it } }
        press("ok")
        waitFor { shows("Watch on my own") }
        settle(500)
        compose.onAllNodes(androidx.compose.ui.test.isRoot()).let { r -> r[r.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/tv-together-live-ask.png")
        check(played == null && focusedHasText("Join at")) { "asked first, Join focused; played $played, focused ${focusedNodes()}" }
        press("right", "right", "ok"); settle(500)
        check(played == "s1e2") { "on their own: $played" }
    }

    @androidx.compose.runtime.Composable
    private fun LiveRow(c: AppContainer, row: dev.raven.core.rows.MediaRow, onPlay: (String) -> Unit) {
        val info = c.partners.collectAsState().value
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.components.LocalPartnersInfo provides info) {
            dev.raven.tv.ui.partners.TogetherHost(c, true, onPlay = { onPlay(it.id) }, onOpenShow = { _, _ -> }) {
                dev.raven.tv.ui.rows.RowsPage(listOf(row), emptyMap(), c.server, onOpen = {}, onPlay = {}, onSaveDisplay = { _, _ -> }, startOnRows = true)
            }
            dev.raven.tv.ui.partners.SessionJoinPrompt(c, inPlayer = false)
        }
    }

    /** The menu's Coming up stop while a watch group is watching: Live now, and its line first today. */
    @Test fun comingUpStopLive() = shoot("tv-coming-up-live", setup = { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenu = dev.raven.core.pages.TvMenuStyle.OVERLAY))
        comingUpGroup(c)
        (c.server as FakeServer).let { it.watchSessionState = it.sampleSession() }
        c.groupSessions.refreshLive(); c.refreshPartners()
    }, act = {
        press("menu"); settle(500); press("down"); settle(500)
        waitFor { focusedHasText("Coming up") && shows("Live now") }
        check(shows("Live now")) { "its line says so; focused: ${focusedNodes()}" }
    }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }

    /** In the player too: someone starts a Live Group Session and the question takes focus over the video (Join first), not just a note. */
    @Test fun sessionJoinPromptInPlayer() = shoot("tv-session-join-in-player", setup = { c -> c.refreshCompanionForTests() }, act = {
        settle(600)
        check(focusedHasText("Join")) { "Join is focused over the player; focused: ${focusedNodes()}" }
    }) { c ->
        androidx.compose.runtime.LaunchedEffect(Unit) { c.groupSessions.offer((c.server as FakeServer).sampleSession()) }
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            dev.raven.tv.ui.partners.SessionJoinPrompt(c, inPlayer = true)
        }
    }

    /** The countdown over the video, and (for whoever started it) the wait before it while the group gathers. */
    @Test fun sessionCountdown() = shoot("tv-session-countdown") {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF203040))) {
            dev.raven.tv.ui.player.SessionCountdown(3, null, starter = false, modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter).padding(32.dp))
            dev.raven.tv.ui.player.SessionCountdown(null, "Waiting for Frank, Tommy and Jane to join", starter = true, modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(32.dp))
        }
    }

    /** A dozen people in a session, by the names the player gives them. */
    private val dozen = listOf("Will", "Suzy", "Frank", "Tommy", "Jane", "Alexandria", "Kim", "Marcus", "Priya", "Oliver", "Beatriz", "Sam")
        .mapIndexed { i, n -> dev.raven.core.partners.SessionPerson("person-$i", n) }

    @Composable
    private fun SessionOnVideo(scene: dev.raven.showviews.SessionScene) = Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF203040))) {
        dev.raven.showviews.SessionBursts(scene, moves = true, modifier = Modifier.fillMaxSize())
        dev.raven.showviews.SessionPeople(
            scene, { true }, { null },
            dev.raven.showviews.SessionPeopleStyle(androidx.tv.material3.MaterialTheme.typography.labelMedium.copy(color = androidx.compose.ui.graphics.Color.White), 44.dp, 30f),
            Modifier.align(androidx.compose.ui.Alignment.BottomStart).padding(48.dp),
        )
    }

    private fun isShown(name: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(name)).fetchSemanticsNodes().isNotEmpty()

    /** Everyone in a session of a dozen fits on one line, each with their name. */
    @Test fun sessionPeopleDozen() = shoot("tv-session-people-dozen", act = {
        val tops = dozen.map { p -> compose.onNode(androidx.compose.ui.test.hasText(p.name)).fetchSemanticsNode().boundsInRoot }
        check(tops.map { it.top }.distinct().size == 1) { "one line: $tops" }
    }) { SessionOnVideo(dev.raven.showviews.SessionScene().apply { people = dozen }) }

    /** Reactions over the video: whoever left one, and nobody else; many leaving the same are counted. */
    @Test fun sessionReactions() {
        val scene = dev.raven.showviews.SessionScene().apply { people = dozen }
        shoot("tv-session-reactions", act = {
            compose.runOnUiThread { dozen.take(8).forEach { scene.react(it, "❤️", 1_000) }; scene.react(dozen[8], "😮", 1_500); scene.react(dozen[9], "👏", 1_500) }
            settle(1_200)
            check(isShown("Will, Suzy and 6 others") && isShown("Priya")) { "who reacted" }
            check(!isShown("Beatriz") && !isShown("Sam")) { "nobody who hasn't" }
        }) { SessionOnVideo(scene) }
    }

    /** Each reaction that fills the screen, caught midway: the clock moves only as told, or waiting would run them to their end. */
    @Test fun sessionBursts() {
        val scene = dev.raven.showviews.SessionScene().apply { people = dozen }
        shoot("tv-session-bursts", act = {
            compose.mainClock.autoAdvance = false
            dev.raven.core.partners.SessionReactions.BIG.forEachIndexed { i, emoji ->
                compose.runOnUiThread { scene.bursts.clear(); scene.reactions = emptyList(); scene.react(dozen[i], emoji + emoji, 1_000L) }
                settle(1_400)
                check(scene.bursts.size == 1) { "still going" }
                compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-session-burst-$i.png")
            }
            check(compose.onAllNodes(androidx.compose.ui.test.isFocusable()).fetchSemanticsNodes().isEmpty()) { "they never take focus" }
        }) { SessionOnVideo(scene) }
    }

    /** In the player, who else is there shows with the controls and goes with them. */
    @Test fun playerSessionPeople() = shoot("tv-player-session-people", setup = { c ->
        val fake = c.server as FakeServer
        fake.watchSessionState = fake.sampleSession(positionMs = 1_000)
        c.groupSessions.choose(fake.watchSessionState!!, dev.raven.core.partners.SessionChoice.FromStart)
    }, act = {
        settle(1_500)
        check(compose.onAllNodes(androidx.compose.ui.test.hasTextExactly("Will")).fetchSemanticsNodes().isNotEmpty()) { "Will is shown" }
        check(!focusedHasText("Will")) { "never focused: ${focusedNodes()}" }
    }) { c ->
        dev.raven.tv.ui.player.PlayerScreen(c.server, c.playbackSettings, "s1e2", fromStart = true, onExit = {}, watchGroups = c)
    }

    /** The others' news over the video: words only, never focusable; the action is in the controls. */
    @Test fun sessionNotices() = shoot("tv-session-notices", act = {
        check(compose.onAllNodes(androidx.compose.ui.test.isFocusable()).fetchSemanticsNodes().isEmpty()) { "the notices never take focus" }
    }) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF203040))) {
            androidx.compose.foundation.layout.Column(Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(32.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                dev.raven.tv.ui.player.SessionNoticeBanner(dev.raven.core.partners.SessionNotice.Paused("Will", 61_000), controlsUp = false)
                dev.raven.tv.ui.player.SessionNoticeBanner(dev.raven.core.partners.SessionNotice.Jumped("Will", 1_450_000), controlsUp = true)
                dev.raven.tv.ui.player.SessionNoticeBanner(dev.raven.core.partners.SessionNotice.Drift("Will", 12_000, 130_000), controlsUp = true)
            }
        }
    }

    /**
     * In a Live Group Session, 2 minutes behind Will: the notice shows over the video without taking
     * focus, and Catch up is a button in the controls, reached with the D-pad.
     */
    @Test fun playerSessionCatchUp() = shoot("tv-player-session-catch-up", setup = { c ->
        val fake = c.server as FakeServer
        fake.watchSessionState = fake.sampleSession(positionMs = 120_000)
        c.groupSessions.choose(fake.watchSessionState!!, dev.raven.core.partners.SessionChoice.FromStart)
    }, act = {
        settle(dev.raven.core.partners.SessionSync.REPORT_MS + 1_000)
        settle(500)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("behind Will", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "the drift notice shows: " + compose.onAllNodes(androidx.compose.ui.test.hasText("", substring = true)).fetchSemanticsNodes().joinToString { it.config.toString() }.take(3000) }
        check(!focusedHasText("behind Will")) { "the notice never takes focus; focused: ${focusedNodes()}" }
        repeat(10) { if (!focusedHasText("Catch up")) press("right") }
        if (!focusedHasText("Catch up")) repeat(12) { if (!focusedHasText("Catch up")) press("left") }
        check(focusedHasText("Catch up")) { "Catch up is reachable in the controls; focused: ${focusedNodes()}" }
    }) { c ->
        dev.raven.tv.ui.player.PlayerScreen(c.server, c.playbackSettings, "s1e2", fromStart = true, onExit = {}, watchGroups = c)
    }

    @Test fun profiles() = shoot("tv-profiles", { c -> c.profiles.setPin("home|sam", "1234") }) { c ->
        dev.raven.tv.ui.profiles.ProfilesScreen(c, onOpened = {}, onSignInAgain = {}, onAdd = {})
    }

    @Test fun pinPad() = shoot("tv-pin-pad") { dev.raven.tv.ui.profiles.PinPad("Enter Sam's PIN", check = { false }, onDone = {}, onDismiss = {}) }

    // Family: the parent PIN, locked titles and a child's limits.
    private fun childState(goodnight: Boolean) = dev.raven.android.family.ChildTime.State(
        "user-1:kids", "Mia", dev.raven.core.family.ChildLimits(), dev.raven.core.family.ChildDay("2026-12-04", watchedMs = 55 * 60_000L),
        if (goodnight) dev.raven.core.family.TimeStatus(35, 0, stopped = true, reason = dev.raven.core.family.StopReason.BEDTIME)
        else dev.raven.core.family.TimeStatus(35, 8, stopped = false, reason = dev.raven.core.family.StopReason.BEDTIME),
        goodnight = goodnight, brightness = 1f,
    )

    @Test fun familyNoPin() = shoot("tv-family-no-pin", { c -> c.family.setParentPin(null) }) { c -> dev.raven.tv.ui.family.FamilyScreen(c, onBack = {}) }

    @Test fun family() = shoot("tv-family", { c ->
        c.family.setParentPin("2468")
        c.family.setSettings(dev.raven.core.family.TitleLockSettings(aboveAge = 12))
        c.displaySettings.createProfile("user-1", "Mia", "tv")
        c.displaySettings.profiles("user-1").first().first().let { c.childTime.setLimits("user-1:" + it.id, dev.raven.core.family.ChildLimits()) }
    }) { c -> dev.raven.tv.ui.family.FamilyScreen(c, onBack = {}, startOpen = true) }

    @Test fun familyChildLimits() = shoot("tv-family-child-limits") {
        dev.raven.tv.ui.family.ChildLimitsDialog("Mia", dev.raven.core.family.ChildLimits(), onChange = {}, onDismiss = {})
    }

    @Test fun familyParentUnlock() = shoot("tv-family-unlock-choice") { dev.raven.tv.ui.family.UnlockChoice(onChoose = {}) }

    @Test fun familyWarn() = shoot("tv-family-warn") { dev.raven.tv.ui.family.WarnNote(childState(goodnight = false)) }

    @Test fun familyHomeCorner() = shoot("tv-family-home-corner") { dev.raven.tv.ui.family.HomeCorner(childState(goodnight = false).copy(status = dev.raven.core.family.TimeStatus(35, 200, stopped = false, reason = dev.raven.core.family.StopReason.ALLOWANCE))) }

    @Test fun familyGoodnight() = shoot("tv-family-goodnight") { dev.raven.tv.ui.family.Goodnight(childState(goodnight = true), onAsk = {}) }

    @Test fun familyOneMore() = shoot("tv-family-one-more") { c ->
        val episode = dev.raven.core.model.MediaItem("e6", "Rock pools", dev.raven.core.model.ItemKind.EPISODE, seriesName = "Pebble Bay", seasonNumber = 1, indexNumber = 6, runtimeMs = 11 * 60_000L)
        dev.raven.tv.ui.family.AskGrownUp(c.childTime, c.family, dev.raven.android.family.ChildTime.Ask(childState(goodnight = true), episode))
    }

    private val moviesLibrary = dev.raven.core.model.MediaItem("lib-movies", "Movies", dev.raven.core.model.ItemKind.LIBRARY, collection = dev.raven.core.model.CollectionKind.MOVIES)

    @Test fun browse() = shoot("tv-browse") { c ->
        dev.raven.tv.ui.library.BrowseLibrary(c.server, c.displaySettings, moviesLibrary, header = { androidx.tv.material3.Text("Movies", style = androidx.tv.material3.MaterialTheme.typography.headlineMedium, modifier = androidx.compose.ui.Modifier.padding(start = 58.dp, top = 24.dp, bottom = 8.dp)) }, onOpen = {}, onPlay = {})
    }

    @Test fun browseList() = shoot("tv-browse-list", { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.LIST, sort = dev.raven.core.pages.QuerySort.DATE_ADDED, descending = true, decade = 1990))
    }) { c ->
        dev.raven.tv.ui.library.BrowseLibrary(c.server, c.displaySettings, moviesLibrary, header = { androidx.tv.material3.Text("Movies", style = androidx.tv.material3.MaterialTheme.typography.headlineMedium, modifier = androidx.compose.ui.Modifier.padding(start = 58.dp, top = 24.dp, bottom = 8.dp)) }, onOpen = {}, onPlay = {})
    }

    /** The list view in Paper's dark twin: the theme's corners, its red focus frame. */
    @Test fun browseListPaper() = shoot("tv-browse-list-paper", { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.PAPER))
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.LIST, sort = dev.raven.core.pages.QuerySort.DATE_ADDED, descending = true, decade = 1990))
    }) { c ->
        dev.raven.tv.ui.library.BrowseLibrary(c.server, c.displaySettings, moviesLibrary, header = { androidx.tv.material3.Text("Movies", style = androidx.tv.material3.MaterialTheme.typography.headlineMedium, modifier = androidx.compose.ui.Modifier.padding(start = 58.dp, top = 24.dp, bottom = 8.dp)) }, onOpen = {}, onPlay = {})
    }

    @Test fun addToList() = shoot("tv-add-to-list") { c ->
        dev.raven.tv.ui.lists.AddToListDialog(c.server, dev.raven.core.model.MediaItem("m1", "Raven", dev.raven.core.model.ItemKind.MOVIE), canCollect = true) {}
    }

    @Test fun search() = shoot("tv-search") { c ->
        dev.raven.tv.ui.search.SearchScreen(c.server, c.searchHistory, initialQuery = "re", onOpen = {}, onPerson = {})
    }

    /** Beyond films: playlists, artists, albums and songs (a row per artist and album) and channels, for the areas the user has; OK on a song plays it. */
    @Test fun searchMusicAndMore() {
        var played: dev.raven.core.model.MediaItem? = null
        var asked: Set<dev.raven.core.search.SearchArea>? = null
        shoot("tv-search-music", act = {
            check(asked == setOf(dev.raven.core.search.SearchArea.MUSIC, dev.raven.core.search.SearchArea.LIVE_TV)) { "searched the user's areas: $asked" }
            repeat(12) { if (!focusedHasText("Moonlit Road")) press("down") }
            check(focusedHasText("Moonlit Road")) { "a song is reachable; focused: ${focusedNodes()}" }
            check(shows("Songs · Night Owls · Late Shift")) { "songs grouped by artist and album" }
            press("ok")
            settle(500)
            check(played?.id == "song-1") { "OK plays the song" }
        }) { c ->
            fun item(id: String, name: String, kind: dev.raven.core.model.ItemKind) = dev.raven.core.model.MediaItem(id, name, kind)
            val withMusic = object : dev.raven.core.MediaServer by c.server {
                override suspend fun searchHints(query: String) = dev.raven.core.model.SearchResults()
                override suspend fun search(query: String, areas: Set<dev.raven.core.search.SearchArea>) = dev.raven.core.model.SearchResults(
                    playlists = listOf(item("pl1", "Road trip", dev.raven.core.model.ItemKind.PLAYLIST)),
                    artists = listOf(item("ar1", "Night Owls", dev.raven.core.model.ItemKind.MUSIC_ARTIST)),
                    albums = listOf(item("al1", "Late Shift", dev.raven.core.model.ItemKind.MUSIC_ALBUM).copy(albumArtist = "Night Owls")),
                    songs = listOf(
                        item("song-1", "Moonlit Road", dev.raven.core.model.ItemKind.AUDIO).copy(album = "Late Shift", albumId = "al1", albumArtist = "Night Owls", indexNumber = 4, runtimeMs = 241_000),
                        item("song-2", "Road Home", dev.raven.core.model.ItemKind.AUDIO).copy(album = "Morning", albumId = "al2", albumArtist = "Day Trippers", indexNumber = 2, runtimeMs = 198_000),
                    ),
                    channels = listOf(item("ch1", "Road Movies HD", dev.raven.core.model.ItemKind.TV_CHANNEL)),
                )
            }
            dev.raven.tv.ui.search.SearchScreen(
                withMusic, c.searchHistory, initialQuery = "road", onOpen = {}, onPerson = {},
                areas = { setOf(dev.raven.core.search.SearchArea.MUSIC, dev.raven.core.search.SearchArea.LIVE_TV).also { asked = it } },
                onPlay = { played = it },
            )
        }
    }

    /**
     * Every row style shows an episode not seen yet spoiler-safe: its name never shows ("Episode 7"
     * instead), whatever the style draws (posters, artwork, showcases, film strip, lightning, Cressida).
     */
    private fun spoilerRow(style: dev.raven.core.rows.RowStyle) {
        // Home's own rows, every one in [style], "Hide spoilers" on: no unwatched episode's name shows.
        val hidden = mutableListOf<String>()
        shoot("tv-spoiler-row-${style.name.lowercase()}", setup = { c ->
            c.displaySettings.savePrefs("user-1", rowsHome.copy(hideSpoilers = true))
            c.server.homeRows().forEach { row ->
                c.displaySettings.save("user-1", row, dev.raven.core.rows.RowDisplay(style))
                hidden += row.items.filter { it.kind == dev.raven.core.model.ItemKind.EPISODE && !it.user.played }.map { it.name }
            }
        }) { c ->
            WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
        }
        check(hidden.isNotEmpty()) { "the sample Home has no unwatched episode to hide" }
        hidden.distinct().forEach { name ->
            compose.onAllNodes(androidx.compose.ui.test.hasText(name, substring = true), useUnmergedTree = true).assertCountEquals(0)
        }
    }

    @Test fun spoilerRowPosters() = spoilerRow(dev.raven.core.rows.RowStyle.POSTER)
    @Test fun spoilerRowArtwork() = spoilerRow(dev.raven.core.rows.RowStyle.WIDE)
    @Test fun spoilerRowShowcase() = spoilerRow(dev.raven.core.rows.RowStyle.SHOWCASE)
    @Test fun spoilerRowFullShowcase() = spoilerRow(dev.raven.core.rows.RowStyle.FULL_SHOWCASE)
    @Test fun spoilerRowFilmStrip() = spoilerRow(dev.raven.core.rows.RowStyle.FILM_STRIP)
    @Test fun spoilerRowLightning() = spoilerRow(dev.raven.core.rows.RowStyle.LIGHTNING)
    @Test fun spoilerRowCressida() = spoilerRow(dev.raven.core.rows.RowStyle.CRESSIDA)

    @Test fun movieSpoilerFree() = shoot("tv-movie-spoilers", setup = { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(hideSpoilers = true))
    }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "m1", null, onPlay = { _, _ -> }, onOpen = {}, onManage = {}) }

    // Hide spoilers and Plot overviews both on: nothing unseen gives its plot away, on any page.
    private val spoilerOverviews: suspend (dev.raven.android.AppContainer) -> Unit = { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(hideSpoilers = true, overview = true))
    }
    @Test fun spoilerOverviewShow() {
        shoot("tv-spoiler-overview-show", setup = spoilerOverviews) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", null, onPlay = { _, _ -> }, onOpen = {}) }
        compose.onAllNodesWithText("Three seasons inside", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Description hidden").onFirst().assertExists()
    }
    @Test fun spoilerOverviewSeason() {
        shoot("tv-spoiler-overview-season", setup = spoilerOverviews) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", "season-2", onPlay = { _, _ -> }, onOpen = {}) }
        compose.onAllNodesWithText("Three seasons inside", substring = true).assertCountEquals(0)
    }
    @Test fun spoilerOverviewEpisode() = shoot("tv-spoiler-overview-episode", setup = spoilerOverviews) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "s1e3", null, onPlay = { _, _ -> }, onOpen = {}, onManage = {}) }
    @Test fun spoilerOverviewLibrary() = shoot("tv-spoiler-overview-library", setup = spoilerOverviews) { c ->
        dev.raven.tv.ui.library.BrowseLibrary(c.server, c.displaySettings, moviesLibrary, header = {}, onOpen = {}, onPlay = {})
    }

    // Plot overviews on, with descriptions as long as a real library's: every page still lays out.
    private val longOverviews: suspend (dev.raven.android.AppContainer) -> Unit = { c ->
        (c.server as FakeServer).longOverviews = true
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(overview = true))
    }
    /** Two lines, the rows in view; cut short, OK on it opens the whole description. */
    @Test fun longOverviewShow() {
        shoot("tv-long-overview-show", setup = longOverviews) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", null, onPlay = { _, _ -> }, onOpen = {}) }
        compose.onAllNodes(androidx.compose.ui.test.hasText("The Paragon has shown films", substring = true) and androidx.compose.ui.test.hasClickAction()).onFirst()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Close").assertExists()
        compose.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().captureRoboImage("build/outputs/roborazzi/tv-long-overview-dialog.png")
    }
    @Test fun longOverviewSeason() = shoot("tv-long-overview-season", setup = longOverviews) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", "season-2", onPlay = { _, _ -> }, onOpen = {}) }
    @Test fun longOverviewEpisode() = shoot("tv-long-overview-episode", setup = longOverviews) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "s1e3", null, onPlay = { _, _ -> }, onOpen = {}, onManage = {}) }
    @Test fun longOverviewMovie() = shoot("tv-long-overview-movie", setup = longOverviews) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "m2", null, onPlay = { _, _ -> }, onOpen = {}, onManage = {}) }
    @Test fun longOverviewHome() = shoot("tv-long-overview-home", { c -> longOverviews(c); customize(c); c.displaySettings.savePrefs("user-1", rowsHome.copy(overview = true)) }) { c ->
        HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}, customPages = listOf(dev.raven.core.pages.CustomPage("pg1", "Friday night")))
    }
    @Test fun longOverviewLibrary() = shoot("tv-long-overview-library", setup = longOverviews) { c ->
        dev.raven.tv.ui.library.BrowseLibrary(c.server, c.displaySettings, moviesLibrary, header = {}, onOpen = {}, onPlay = {})
    }

    /** A movie's page in Velvet and Poster board: the theme's buttons, corners and focus over the title's art. */
    @Test fun movieVelvet() = themedMovie(dev.raven.core.look.AppTheme.VELVET)
    @Test fun moviePosterBoard() = themedMovie(dev.raven.core.look.AppTheme.POSTER_BOARD)
    @Test fun movieDrench() = themedMovie(dev.raven.core.look.AppTheme.DRENCH)

    /** Home's full art with the caption centred along the bottom (Velvet's hero, any theme). */
    @Test fun homeCaptionCentred() = prefsShot("tv-home-caption-centred", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.VELVET, tvCaptionCorner = dev.raven.core.pages.CaptionCorner.BOTTOM_CENTRE), {}) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** Details layouts from the design boards, as Customize choices any theme can use. */
    @Test fun movieCentredVelvet() = layoutMovie("tv-movie-centred", dev.raven.core.look.AppTheme.VELVET, dev.raven.core.pages.DetailsLayout.CENTRED)
    @Test fun episodeCatalogueArchive() = layoutMovie("tv-episode-catalogue", dev.raven.core.look.AppTheme.ARCHIVE, dev.raven.core.pages.DetailsLayout.CATALOGUE, "s1e3")
    private fun layoutMovie(name: String, theme: dev.raven.core.look.AppTheme, layout: dev.raven.core.pages.DetailsLayout, id: String = "m1") = shoot(name, setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = theme, detailsLayout = layout, detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style))
    }) { c ->
        dev.raven.tv.ui.details.DetailsScreen(
            c.server, id, null, onPlay = { _, _ -> }, onOpen = {},
            trackSetup = { c.trackSetup(it) }, pickTrack = { item, setup, kind, index -> c.pickTrack(item, setup, kind, index) },
        )
    }

    private fun themedMovie(theme: dev.raven.core.look.AppTheme) = shoot("tv-movie-${theme.name.lowercase()}", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = theme))
    }) { c ->
        dev.raven.tv.ui.details.DetailsScreen(
            c.server, "m1", null, onPlay = { _, _ -> }, onOpen = {},
            trackSetup = { c.trackSetup(it) }, pickTrack = { item, setup, kind, index -> c.pickTrack(item, setup, kind, index) },
        )
    }

    @Test fun movieTracks() = shoot("tv-movie-tracks") { c ->
        dev.raven.tv.ui.details.DetailsScreen(
            c.server, "m1", null, onPlay = { _, _ -> }, onOpen = {},
            trackSetup = { c.trackSetup(it) }, pickTrack = { item, setup, kind, index -> c.pickTrack(item, setup, kind, index) },
        )
    }

    /** The playback test before running: the clips, then Dolby Vision profile 7 with each kind both ways (MEL and FEL). */
    @Test fun playbackTest() = shoot("tv-playback-test", act = {
        runCatching { compose.waitUntil(timeoutMillis = 5_000) { settle(100); focusedHasText("Start test") } }
        check(focusedHasText("Start test")) { "Start test is focused; focused: ${focusedNodes()}" }
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("profile7")
        settle(300)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Dolby Vision 7 FEL 4K (base layer)")).fetchSemanticsNodes().isNotEmpty() ||
            compose.onAllNodes(androidx.compose.ui.test.hasText("Dolby Vision 7 MEL 4K (converted)")).fetchSemanticsNodes().isNotEmpty()) { "the profile 7 clips are listed" }
    }) { c -> dev.raven.tv.ui.settings.PlaybackTestScreen(c.playbackSettings, c.capabilities, c.server) }

    /** After a profile 7 clip that showed frames: is there really a picture? (Frames can be black.) Yes takes focus. */
    @Test fun playbackTestPictureQuestion() = shoot("tv-playback-test-picture", act = {
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); focusedHasText("Yes, a picture") } }
        check(focusedHasText("Yes, a picture")) { "Yes is focused; focused: ${focusedNodes()}" }
    }) { _ ->
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(48.dp).width(420.dp)) {
            dev.raven.tv.ui.settings.PictureQuestion(dev.raven.core.playback.PlaybackTest.profile7Clips(heavy = false).first { it.label.contains("FEL") }) {}
        }
    }

    /** Someone's ask to watch together, over whatever is on: "Start it" focused (this TV hosts it), Not now. */
    @Test fun watchAskQuestion() = shoot("tv-watch-ask", act = {
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); focusedHasText("Start it") } }
        check(focusedHasText("Start it")) { "Start it is focused; focused: ${focusedNodes()}" }
    }) { _ ->
        dev.raven.tv.ui.partners.AskDialog("a1", "Will would like to watch together", "S1:E2 of The Night Reel · now. You would host it: your device starts it and they join.", null, "Start it", onYes = {}, onNo = {})
    }

    /** "Ask Will to watch together": when, Now focused. */
    @Test fun watchAskWhen() = shoot("tv-watch-ask-when", act = {
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); focusedHasText("Now") } }
        check(focusedHasText("Now")) { "Now is focused; focused: ${focusedNodes()}" }
    }) { _ ->
        val episode = dev.raven.core.model.MediaItem("s1e2", "Episode 2", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = 2)
        dev.raven.tv.ui.partners.AskWhenDialog(dev.raven.core.partners.TogetherChoice.AskToWatch(episode, "g1", dev.raven.core.words.Words.plain("Will")), null, onBack = {}, onWhen = {})
    }

    private fun nightState(): dev.raven.android.nights.NightState {
        return dev.raven.android.nights.NightState(
            people = listOf(dev.raven.core.nights.NightPerson("user-1", "Joe", dev.raven.core.nights.NightPerson.Kind.HERE), dev.raven.core.nights.NightPerson("user-2", "Will", dev.raven.core.nights.NightPerson.Kind.HERE), dev.raven.core.nights.NightPerson("user-5", "Tommy", dev.raven.core.nights.NightPerson.Kind.HERE)),
            here = setOf("user-1", "user-2"),
        )
    }

    /** Tonight: who's here (the user first, fixed), how long, the mood; focus on the first person. */
    @Test fun movieNight() = shoot("tv-movie-night", setup = { c -> c.movieNights.showForTests(nightState()) }, act = {
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); focusedHasText("Joe (you)") } }
        check(focusedHasText("Joe (you)")) { "the first person is focused; focused: ${focusedNodes()}" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Deal three picks")).fetchSemanticsNodes().isNotEmpty()) { "Deal" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Age")).fetchSemanticsNodes().isNotEmpty()) { "the age limit, guests or not" }
        // Each question a line: its choices open beside it, and choosing goes back to it.
        press("down"); settle(200)
        check(focusedHasText("How long")) { "the lines under the people: ${focusedNodes()}" }
        press("ok"); settle(500)
        check(shows("All night")) { "its choices" }
        press("back"); settle(600)
        check(!shows("All night") && focusedHasText("How long")) { "closed, back on the line: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.nights.MovieNightScreen(c, onPlay = {}) }

    /**
     * Browse more on Tonight's picks, on a film: why it's here, its backdrop, the facts line and two
     * lines of its description, Play focused, then Details and Next.
     */
    @Test fun browseMore() = shoot("tv-browse-more", setup = { c ->
        val film = c.server.getItem("m1")
        val pick = dev.raven.core.nights.Pick(listOf(film), dev.raven.core.words.words("nights_why_because", "Interstellar"))
        c.discover.showForTests(dev.raven.android.discover.DiscoverModel.State(picks = listOf(pick), shown = mapOf(pick.id to film)))
    }, act = {
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); focusedHasText("Play") } }
        check(focusedHasText("Play")) { "Play is focused; focused: ${focusedNodes()}" }
        listOf("Details", "Next", "Because you watched Interstellar").forEach { words ->
            check(compose.onAllNodes(androidx.compose.ui.test.hasText(words, substring = true)).fetchSemanticsNodes().isNotEmpty()) { words }
        }
    }) { c -> dev.raven.tv.ui.discover.DiscoverScreen(c, onPlay = {}, onDetails = {}) }

    /**
     * Tonight's three: a film, a group's next part (Group · Will, spoiler-safe: never the unwatched
     * episode's name) and a film from the queue; focus on the first; the votes so far.
     */
    @Test fun movieNightPicks() = shoot("tv-movie-night-picks", setup = { c -> picksNight(c) }, act = {
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty() } }
        // Focus lands on the first pick by itself, so the remote's first press moves from there.
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription("Arrival", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "focus starts on the first pick: ${focusedNodes()}" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Group · Will")).fetchSemanticsNodes().isNotEmpty()) { "the group's part says Group" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("The Secret Door", substring = true)).fetchSemanticsNodes().isEmpty()) { "no unwatched episode's name" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Play the winner")).fetchSemanticsNodes().isNotEmpty()) { "votes in: Play the winner" }
        // The buttons under the picks are whole and on the screen, never squeezed to a line by the posters.
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        listOf("Play the winner", "Show plots", "Deal again", "Browse more", "Change the guests, time or mood").forEach { name ->
            val b = compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and (androidx.compose.ui.test.hasText(name) or androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText(name)))).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
                ?: error("no $name button: ${compose.onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().map { it.config }}")
            check(b.height > 60f && b.bottom <= root.bottom && b.right <= root.right) { "$name is whole and on screen: $b in $root" }
        }
    }) { c -> dev.raven.tv.ui.nights.MovieNightScreen(c, onPlay = {}) }

    /** Down from the picks reaches the buttons under them (Play the winner first), not something above. */
    @Test fun movieNightPicksDownToButtons() = shoot("tv-movie-night-picks-buttons", setup = { c -> picksNight(c) }, act = {
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty() } }
        press("down")
        check(focusedIs("Play the winner")) { "down from the first pick: ${focusedNodes()}" }
        press("right")
        check(focusedIs("Show plots")) { "right along the buttons: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.nights.MovieNightScreen(c, onPlay = {}) }

    /** Show plots: the picks' plot overviews in a panel, focus on the pick last focused, OK playing it. */
    @Test fun movieNightPlots() = shoot("tv-movie-night-plots", setup = { c -> picksNight(c) }, act = {
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty() } }
        press("right")
        // The pick focused on the page (its card says its title first), which the panel should start on.
        val on = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first()
            .config.let { c -> if (androidx.compose.ui.semantics.SemanticsProperties.ContentDescription in c) c[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription] else null }?.firstOrNull().orEmpty().substringBefore(",")
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription("The Night Reel", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "right from the first pick: ${focusedNodes()}" }
        press("down")
        chooseExact("Show plots")
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Plot overviews")).fetchSemanticsNodes().isNotEmpty()) { "the panel opened" }
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("The Night Reel", substring = true) and androidx.compose.ui.test.hasText("The projectionist", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "starts on the pick last focused: ${focusedNodes()}" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("A linguist", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "every pick's plot is there" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("The Secret Door", substring = true)).fetchSemanticsNodes().isEmpty()) { "no unwatched episode's name" }
    }) { c -> dev.raven.tv.ui.nights.MovieNightScreen(c, onPlay = {}) }

    private suspend fun picksNight(c: AppContainer) {
        c.refreshCompanionForTests()
        val film = dev.raven.core.model.MediaItem("m1", "Arrival", dev.raven.core.model.ItemKind.MOVIE, productionYear = 2016, runtimeMs = 116 * 60_000L, officialRating = "PG-13", overview = "A linguist is recruited by the military to talk with the visitors whose ships have landed across the world.")
        val ep = dev.raven.core.model.MediaItem("s1e4", "The Secret Door", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = 4, runtimeMs = 34 * 60_000L, overview = "The projectionist finds a reel nobody remembers loading.")
        val ep5 = ep.copy(id = "s1e5", name = "Everything Changes", indexNumber = 5)
        val queued = dev.raven.core.model.MediaItem("m2", "Paddington 2", dev.raven.core.model.ItemKind.MOVIE, productionYear = 2017, runtimeMs = 103 * 60_000L, officialRating = "PG", overview = "Paddington takes on odd jobs to buy the perfect present for his aunt's birthday, until it is stolen.")
        c.movieNights.showForTests(nightState().copy(
            picks = listOf(
                dev.raven.core.nights.Pick(listOf(film), dev.raven.core.words.words("nights_why_because", "Interstellar")),
                dev.raven.core.nights.Pick(listOf(ep, ep5), dev.raven.core.words.words("nights_why_group", "Will"), groupId = "g1", groupTitleId = "series-1"),
                dev.raven.core.nights.Pick(listOf(queued), dev.raven.core.words.words("nights_why_queue", "Priya"), fromQueue = true),
            ),
            more = listOf(dev.raven.core.nights.Pick(listOf(film.copy(id = "m3", name = "Gate Weave")), dev.raven.core.words.words("nights_why_unseen"))),
            votes = mapOf("user-1" to "m1", "user-2" to "s1e4"),
        ))
    }

    private fun hostedNight() = dev.raven.core.nights.ServerNight(
        "n1", "Joe", isHost = true, joined = true,
        here = listOf(dev.raven.core.nights.NightMember("user-1", "Joe"), dev.raven.core.nights.NightMember("user-2", "Will")),
        guests = listOf(dev.raven.core.nights.NightMember("g1", "Priya"), dev.raven.core.nights.NightMember("g2", "Marco")),
        queue = listOf(
            dev.raven.core.nights.NightQueued("m2", "Paddington 2", "Movie", 2017, 103 * 60_000L, "Priya", ups = 4),
            dev.raven.core.nights.NightQueued("m3", "The Grand Budapest Hotel", "Movie", 2014, 100 * 60_000L, "Will", ups = 3),
        ),
        code = "k7QmXr2pLs9dWv4nTb8yHc1e",
        rules = dev.raven.core.nights.GuestRules(listOf("lib-movies", "lib-shows"), 13),
    )

    /** With the Companion: the guests' QR code beside the choices (not focusable), the rules in words, Guest rules and the queue as buttons. */
    @Test fun movieNightGuests() = shoot("tv-movie-night-guests", setup = { c ->
        c.movieNights.showForTests(nightState().copy(night = hostedNight(), guestUrl = "http://192.168.1.20:8096/Raven/Night/k7QmXr2pLs9dWv4nTb8yHc1e",
            libraries = mapOf("lib-movies" to "Movies", "lib-shows" to "Shows"), from = setOf("lib-movies", "lib-shows")))
    }, act = {
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); focusedHasText("Joe (you)") } }
        check(focusedHasText("Joe (you)")) { "the first person is focused; focused: ${focusedNodes()}" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Adding from Movies, Shows · 13+ · 2 guests of 12")).fetchSemanticsNodes().isNotEmpty()) { "the rules in words" }
        check(shows("Movies and Shows") && shows("Guests can join")) { "where from, and whether guests may join" }
    }) { c -> dev.raven.tv.ui.nights.MovieNightScreen(c, onPlay = {}) }

    /** Tonight's queue: most-voted first, Play focused on the first, Remove each, the guests each removable. */
    @Test fun movieNightQueue() = shoot("tv-movie-night-queue", setup = { c ->
        c.movieNights.showForTests(nightState().copy(night = hostedNight(), guestUrl = "http://192.168.1.20:8096/Raven/Night/k7Qm", libraries = mapOf("lib-movies" to "Movies")))
    }, act = {
        // TV buttons act on the D-pad, not on a touch: pressed through their click action, as the other TV tests do.
        compose.onNode(androidx.compose.ui.test.hasText("Tonight's queue (2)") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(300)
        runCatching { compose.waitUntil(timeoutMillis = 3_000) { settle(100); focusedHasText("Play") } }
        check(focusedHasText("Play")) { "the first title's Play is focused; focused: ${focusedNodes()}" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Remove Priya")).fetchSemanticsNodes().isNotEmpty()) { "guests can be removed" }
    }) { c -> dev.raven.tv.ui.nights.MovieNightScreen(c, onPlay = {}) }

    @Test fun serverSettings() = shoot("tv-server-settings") { c -> dev.raven.tv.ui.settings.ServerSettingsScreen(c) }

    /** Invites and privacy: Keep private, the invitations waiting with Answer, the user's own waiting with Cancel; no group's buttons. */
    @Test fun watchPartners() = shoot("tv-watch-partners", setup = { c -> c.refreshCompanionForTests() }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Answer")).fetchSemanticsNodes().isNotEmpty()) { "an invitation to answer" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Leave the group")).fetchSemanticsNodes().isEmpty()) { "a group's buttons are on its own page" }
    }) { c -> dev.raven.tv.ui.partners.WatchPartnersScreen(c) }

    /** A watch group's page: the title, Play for the group's next episode (focused), where everyone is, the titles, the group's own buttons, and the conversation beside them. */
    @Test fun groupPage() = shoot("tv-group-page", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads", "groupconversation", "notereactions", "notereplies")
        c.refreshCompanionForTests()
    }, act = {
        check(shows("Schedule")) { "the schedule is here" }
        chooseExactly("Group options"); settle(600)
        check(focusedHasText("Invite someone") && shows("Leave the group")) { "the group's own choices: ${focusedNodes()}" }
        compose.runOnUiThread { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed() }; settle(600)
        check(!shows("Leave the group")) { "Back closes them" }
        check(somethingFocused()) { "focus is back on the page" }
    }) { c ->
        dev.raven.tv.ui.partners.GroupScreen(c, "g2", null, onPlay = {}) { _, _ -> }
    }

    /** Group stats from the group's page: what it watched, what was together, each title's bar and each person's count, the D-pad going down through them. */
    @Test fun groupStats() = shoot("tv-group-stats", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += "groupstats"
        c.refreshCompanionForTests()
    }, act = {
        chooseExactly("Group options"); settle(600)
        compose.onNode(androidx.compose.ui.test.hasText("Group stats") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        settle(200)
        press("ok"); settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Watched by the group") and androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "the first part is focused" }
    }) { c -> dev.raven.tv.ui.partners.GroupScreen(c, "g2", null, onPlay = {}) { _, _ -> } }

    /** The menu's Watch groups stop with several groups: each group's poster and who's in it (the first focused), Watch something with someone and Invites and privacy below. */
    @Test fun watchGroups() = shoot("tv-watch-groups", setup = { c -> c.refreshCompanionForTests() }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Watch groups")).fetchSemanticsNodes().isNotEmpty()) { "the list is titled Watch groups" }
    }) { c ->
        dev.raven.tv.ui.partners.WatchGroupsScreen(c, onOpenGroup = {}, onManage = {})
    }

    @Test fun partnerRequest() = shoot("tv-partner-request", setup = { c -> c.refreshCompanionForTests() }) { c ->
        dev.raven.tv.ui.partners.InviteAnswerDialog(c, (c.server as dev.raven.testing.FakeServer).partnerInfo.incoming.first()) {}
    }

    /** An invite into a group with a full schedule: labelled lines, the schedule as points, Accept focused. */
    @Test fun partnerRequestScheduled() = shoot("tv-partner-request-scheduled", setup = { c -> c.refreshCompanionForTests() }, act = {
        compose.onNode(androidx.compose.ui.test.hasText("Accept") and androidx.compose.ui.test.hasClickAction()).assertIsFocusedOrHasFocusedChild()
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("The group's schedule")).fetchSemanticsNodes().isNotEmpty())
    }) { c ->
        val r = (c.server as dev.raven.testing.FakeServer).partnerInfo.incoming.first()
        dev.raven.tv.ui.partners.InviteAnswerDialog(c, r.copy(schedule = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY, day = 4, hour = 19, together = true, locked = true,
                party = dev.raven.core.partners.PartyTime(listOf(5), 21, 0)))) {}
    }

    /** A watch party's reminder: Join first and focused; the postponements and Not tonight beside it. */
    @Test fun watchParty() = shoot("tv-watch-party", act = {
        compose.onNode(androidx.compose.ui.test.hasText("Join") and androidx.compose.ui.test.hasClickAction()).assertIsFocusedOrHasFocusedChild()
    }) { c ->
        dev.raven.tv.ui.partners.WatchPartyDialog((c.server as dev.raven.testing.FakeServer).samplePartyPrompt(), onDismiss = {}, onChoose = {})
    }

    /** A session's time has come: start it (focused), or choose something else for it to play. */
    @Test fun sessionReady() = shoot("tv-session-ready", act = {
        compose.onNode(androidx.compose.ui.test.hasText("Start live session") and androidx.compose.ui.test.hasClickAction()).assertIsFocusedOrHasFocusedChild()
    }) { c ->
        dev.raven.tv.ui.partners.WatchPartyDialog((c.server as dev.raven.testing.FakeServer).sampleStartPrompt(), onDismiss = {}, onChoose = {})
    }

    @Test fun sessionParts() = shoot("tv-session-parts", act = {
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription("Raven, Chosen now")).fetchSemanticsNodes().isNotEmpty()) { "focused: ${focusedNodes()}" }
    }) { c ->
        dev.raven.tv.ui.partners.SessionPartDialog(c, (c.server as dev.raven.testing.FakeServer).sampleParts(), onBack = {}, onChoose = {})
    }

    /** Someone's schedule change: the question with Yes focused, No and Later beside it. */
    @Test fun scheduleAsk() = shoot("tv-schedule-ask", act = {
        compose.onNode(androidx.compose.ui.test.hasText("Yes") and androidx.compose.ui.test.hasClickAction()).assertIsFocusedOrHasFocusedChild()
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Sam asks to change the schedule of The Night Reel and Raven to Every Thursday, 7:00\u202FPM, keep pace. Agree?")).fetchSemanticsNodes().isNotEmpty()) { "the question" }
    }) { c ->
        dev.raven.tv.ui.partners.ScheduleAskDialog((c.server as dev.raven.testing.FakeServer).sampleSchedulePrompt(), onLater = {}, onAnswer = {})
    }

    /**
     * The guided setup: step 1 picks titles (focus in the search), two from the Recently watched panel
     * (several picks while it stays open; Back closes it, focus back on its button); Next goes on to
     * Who, focus on the first person; Back steps back with the picks kept.
     */
    @Test fun groupSetupBack() = shoot("tv-group-setup-what", setup = { c -> c.refreshCompanionForTests() }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Step 1 of 5 · What to watch")).fetchSemanticsNodes().isNotEmpty()) { "the first step" }
        fun click(text: String) {
            compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText(text, substring = true)).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settle(600)
        }
        fun clickPoster(description: String) {
            compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasContentDescription(description, substring = true)).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settle(600)
        }
        click("Recently watched")
        settleUntil("the panel's posters") { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Raven, 2023", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        clickPoster("The Night Reel")
        clickPoster("Raven, 2023")
        // Back on the panel's own window.
        compose.onNode(androidx.compose.ui.test.hasText("Recently watched") and androidx.compose.ui.test.hasClickAction().not()).performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Back) }
        settleUntil("Back closes the panel only") { compose.onAllNodes(androidx.compose.ui.test.isDialog()).fetchSemanticsNodes().size == 1 }
        settleUntil("focus back on the button; focused: ${focusedNodes()}") { focusedHasText("Recently watched") }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Picked: The Night Reel and Raven")).fetchSemanticsNodes().isNotEmpty()) { "both picked" }
        click("Next")
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Step 2 of 5 · Who with")).fetchSemanticsNodes().isNotEmpty()) { "on to Who" }
        check(focusedHasText("People")) { "focus on the people line; focused: ${focusedNodes()}" }
        press("ok")
        settleUntil("the people beside it") { panelOpen() && focusedHasText("Will") }
        press("ok")
        press("back")
        settleUntil("Back closes the people only, focus on their line; focused: ${focusedNodes()}") { panelClosed() && focusedHasText("People") && focusedHasText("Will") }
        check(shows("Step 2 of 5 · Who with")) { "still on Who" }
        pressInDialog("back")
        settle(600)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Step 1 of 5 · What to watch")).fetchSemanticsNodes().isNotEmpty()) { "Back steps back one page" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Picked: The Night Reel and Raven")).fetchSemanticsNodes().isNotEmpty()) { "the picks are kept" }
    }) { c -> dev.raven.tv.ui.partners.GroupSetupDialog(c) {} }

    /**
     * The picker's Browse: the libraries (shows and films), Playlists and Collections and the Recently
     * watched button, nothing loaded until one is opened; ▼ from the search reaches them.
     */
    @Test fun titlePickerBrowse() = shoot("tv-title-picker-browse", setup = { c -> c.refreshCompanionForTests() }, act = {
        settleUntil("the libraries") { shows("Library") }
        listOf("Library", "Recently watched", "Choose a library.").forEach { t -> check(shows(t)) { "shows $t" } }
        check(compose.onAllNodes(androidx.compose.ui.test.hasStateDescription("Not picked")).fetchSemanticsNodes().isEmpty()) { "no posters before a library is opened" }
        openLibraries()
        listOf("Movies", "Shows", "Playlists", "Collections").forEach { t -> check(shows(t)) { "offers $t" } }
    }) { c -> dev.raven.tv.ui.partners.GroupSetupDialog(c) {} }

    /**
     * A library opened by D-pad: A–Z and Recently added, the letters, its posters; ▼ reaches the first
     * poster, OK picks it, and ▲ climbs back through the letters and the order to the libraries and
     * the search box.
     */
    @Test fun titlePickerLibrary() = shoot("tv-title-picker-library", setup = { c -> c.refreshCompanionForTests() }, act = {
        settleUntil("the libraries") { shows("Library") }
        openLibraries()
        repeat(6) { if (!focusedHasText("Movies")) press("down") }
        press("ok")
        settleUntil("the library's posters") { compose.onAllNodes(androidx.compose.ui.test.hasStateDescription("Not picked")).fetchSemanticsNodes().size > 7 }
        settleUntil("focus back on the library's line; focused: ${focusedNodes()}") { panelClosed() && focusedHasText("Library") && focusedHasText("Movies") }
        press("right")
        check(focusedHasText("A–Z")) { "▶ reaches the order; focused: ${focusedNodes()}" }
        press("left")
        press("down")
        check((listOf("Numbers and symbols") + ('A'..'Z').map(Char::toString)).any(::focusedHasDescription)) { "then the letters; focused: ${focusedNodes()}" }
        press("down")
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasStateDescription("Not picked")).fetchSemanticsNodes().isNotEmpty()) { "then the first poster; focused: ${focusedNodes()}" }
        press("ok")
        settle(400)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Picked: ", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "OK picks it" }
        // Next is above the posters, one ▶ from the end of a row, and ▼ goes back into the picker.
        fun onPoster() = compose.onAllNodes(androidx.compose.ui.test.isFocused() and (androidx.compose.ui.test.hasStateDescription("Picked") or androidx.compose.ui.test.hasStateDescription("Not picked"))).fetchSemanticsNodes().isNotEmpty()
        press("down")
        check(onPoster()) { "▼ to the second row; focused: ${focusedNodes()}" }
        press("up")
        check(onPoster()) { "▲ to the row above, scrolled away or not, before the header; focused: ${focusedNodes()}" }
        press("down")
        repeat(7) { if (!focusedHasText("Next")) press("right") }
        check(focusedHasText("Next")) { "▶ from a row's end reaches Next; focused: ${focusedNodes()}" }
        val posters = compose.onAllNodes(androidx.compose.ui.test.hasStateDescription("Picked") or androidx.compose.ui.test.hasStateDescription("Not picked")).fetchSemanticsNodes()
        val next = compose.onNode(androidx.compose.ui.test.isFocused()).fetchSemanticsNode().boundsInRoot
        check(posters.map { it.boundsInRoot }.filter { it.height > 0f }.all { it.top >= next.bottom }) { "Next is above every poster" }
        press("down")
        check(!focusedHasText("Next") && !focusedHasText("Cancel") && compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "▼ back into the picker; focused: ${focusedNodes()}" }
        repeat(4) { if (!focusedHasText("Recently watched") && !focusedHasText("A–Z") && !focusedHasText("Movies")) press("up") }
        repeat(2) { if (!focusedHasText("Movies")) press("left") }
        check(focusedHasText("Movies")) { "▲ back to the libraries; focused: ${focusedNodes()}" }
        press("up")
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() || focusedHasText("Find a show")) { "and the search box; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.partners.GroupSetupDialog(c) {} }

    /** Playlists: square pictures shown whole, five across, and names long enough to tell two orders of one series apart. */
    @Test fun titlePickerPlaylists() = shoot("tv-title-picker-playlists", server = dev.raven.testing.SquarePlaylistsServer(), setup = { c -> c.refreshCompanionForTests() }, act = {
        settleUntil("the libraries") { shows("Library") }
        openLibraries()
        repeat(8) { if (!focusedHasText("Playlists")) press("down") }
        press("ok")
        settleUntil("the playlists") { compose.onAllNodes(androidx.compose.ui.test.hasStateDescription("Not picked")).fetchSemanticsNodes().size == 6 }
        press("down", "down")
        val focused = compose.onNode(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasStateDescription("Not picked")).fetchSemanticsNode().size
        check(kotlin.math.abs(focused.width - focused.height) <= 2) { "a square card; $focused" }
    }) { c -> dev.raven.tv.ui.partners.GroupSetupDialog(c) {} }

    /** Watch groups on playlists: the list and the group's own page show the square pictures whole beside a show's poster. */
    @Test fun watchGroupsPlaylists() = shoot("tv-watch-groups-playlists", server = dev.raven.testing.SquarePlaylistsServer(), setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }) { c ->
        dev.raven.tv.ui.partners.WatchGroupsScreen(c, onOpenGroup = {}, onManage = {})
    }

    @Test fun groupPagePlaylists() = shoot("tv-group-page-playlists", server = dev.raven.testing.SquarePlaylistsServer(), setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }) { c ->
        dev.raven.tv.ui.partners.GroupScreen(c, "g0", null, onPlay = {}) { _, _ -> }
    }

    /** A playlist of the group's that the account can't read: it says so, and never offers to play the playlist itself. The group's other title still plays. */
    @Test fun groupPagePlaylistRefused() {
        val fake = FakeServer().apply { companionFeatures += listOf("notes", "threads", "groupconversation") }
        val lists = dev.raven.testing.PlaylistsServer(fake).apply { starts = 14; groupOnBothWays() }
        // Someone else's playlist, not shared with the user.
        val server = object : dev.raven.core.MediaServer by lists {
            override suspend fun titleItems(titleId: String) = if (titleId == "reel-films") throw dev.raven.core.ItemUnavailable(titleId) else lists.titleItems(titleId)
        }
        shoot("tv-group-page-refused", server = server, setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }, act = {
            check(shows("Your account cannot open Night Reel Essentials")) { "it says why" }
            check(!shows("Play ") && !shows("Everything here is watched") && !shows("Open the title")) { "nothing to play or open" }
            check(focusedHasText("Schedule")) { "and focus has somewhere to be: ${focusedNodes()}" }
            check(shows("About Night Reel Essentials")) { "whose conversation it is" }
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Night Reel Complete")).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(1_200)
            check(shows("Play S")) { "the other title plays its next part" }
            check(!shows("cannot open") && shows("About Night Reel Complete")) { "with no problem, and its own conversation" }
        }) { c -> dev.raven.tv.ui.partners.GroupScreen(c, "g1~reel-films", null, onPlay = {}) { _, _ -> } }
    }

    /** An invite waiting as the app opens is asked about once, Accept focused; never over a player. */
    @Test fun partnerInvitePrompt() {
        val inPlayer = androidx.compose.runtime.mutableStateOf(true)
        lateinit var container: AppContainer
        shoot("tv-partner-invite-prompt", setup = { c -> container = c; c.refreshCompanionForTests(); c.refreshPartners() }, act = {
            check(!shows("Accept")) { "not over the player" }
            inPlayer.value = false; settle(800)
            check(focusedHasText("Accept")) { "asked, Accept focused: ${focusedNodes()}" }
            container.partnerInviteSeen("rq1"); settle(600)
            check(!shows("Accept")) { "put off: not asked again" }
        }) { c -> dev.raven.tv.ui.partners.PartnerInvitePrompt(c, inPlayer.value) }
    }

    /** Nothing written in the group yet: the conversation is only as tall as its words. */
    @Test fun groupPageNothingWritten() {
        val fake = FakeServer().apply { companionFeatures += listOf("notes", "threads", "groupconversation") }
        val server = object : dev.raven.core.MediaServer by fake {
            override suspend fun groupConversation(groupId: String, titleId: String, threadId: String?) = fake.groupConversation(groupId, titleId, threadId)?.copy(notes = emptyList())
        }
        shoot("tv-group-page-nothing-written", server = server, setup = { c -> c.refreshCompanionForTests() }, act = {
            check(shows("No messages yet")) { "it says so" }
        }) { c -> dev.raven.tv.ui.partners.GroupScreen(c, "g2", null, onPlay = {}) { _, _ -> } }
    }

    /** A cover near a card's shape fills it; a square or wide one is shown whole. */
    @Test fun coverScale() {
        val card = androidx.compose.ui.geometry.Size(120f, 180f)
        fun drawn(w: Float, h: Float) = dev.raven.showviews.look.CoverScale.computeScaleFactor(androidx.compose.ui.geometry.Size(w, h), card).let { w * it.scaleX to h * it.scaleY }
        check(drawn(300f, 400f).let { (w, h) -> w >= 119.9f && h >= 179.9f }) { "a 3:4 poster fills" }
        check(drawn(480f, 480f).let { (w, h) -> w <= 120.1f && h <= 120.1f }) { "a square is whole" }
        check(drawn(1600f, 900f).let { (w, _) -> w <= 120.1f }) { "a wide one is whole" }
    }

    /** Recently watched as a side panel over the picker: focus on its first poster, OK picks (the panel stays open). */
    @Test fun titlePickerRecent() = shoot("tv-title-picker-recent", setup = { c -> c.refreshCompanionForTests() }, act = {
        settleUntil("the libraries") { shows("Library") }
        press("down")
        repeat(6) { if (!focusedHasText("Recently watched")) press("right") }
        check(focusedHasText("Recently watched")) { "the button is reachable; focused: ${focusedNodes()}" }
        press("ok")
        settleUntil("focus on the panel's first poster; focused: ${focusedNodes()}") { compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription("The Night Reel", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        press("ok")
        settle(400)
        check(compose.onAllNodes(androidx.compose.ui.test.isDialog()).fetchSemanticsNodes().size == 2) { "the panel stays open" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Picked: The Night Reel")).fetchSemanticsNodes().isNotEmpty()) { "picked" }
    }) { c -> dev.raven.tv.ui.partners.GroupSetupDialog(c) {} }

    /** ▼ from the search to the library's line, and OK: the libraries under it, the first focused. */
    private fun openLibraries() {
        press("down")
        repeat(3) { if (!focusedHasText("Library")) press("left") }
        check(focusedHasText("Library")) { "▼ from the search reaches the library's line; focused: ${focusedNodes()}" }
        press("ok")
        settleUntil("the libraries, focused") { panelOpen() && (focusedHasText("Movies") || focusedHasText("Shows")) }
    }

    private fun dialogs() = compose.onAllNodes(androidx.compose.ui.test.isDialog()).fetchSemanticsNodes().size

    /** A line's choices are open over the form and hold focus (the line behind keeps its own, so each window has one). */
    private fun panelOpen() = dialogs() == 2 && compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().size == 2

    private fun panelClosed() = dialogs() == 1

    /** Typing in the search shows what's found as posters in place of Browse. */
    @Test fun titlePickerSearch() = shoot("tv-title-picker-search", setup = { c -> c.refreshCompanionForTests() }, act = {
        press("ok")
        settle(400)
        typed("Raven")
        settleUntil("found") { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Raven, 2023", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Found")).fetchSemanticsNodes().isNotEmpty()) { "found" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Recently watched")).fetchSemanticsNodes().isEmpty()) { "Browse gives way to what's found" }
    }) { c -> dev.raven.tv.ui.partners.GroupSetupDialog(c) {} }

    /** The last step: the Together switch (focused) with what on means, what's chosen, and Send. */
    @Test fun groupSetupTogether() = shoot("tv-group-setup-together", setup = { c -> c.refreshCompanionForTests() }, act = {
        check(focusedHasText("Keep pace with the group: Off")) { "focus on the switch; focused: ${focusedNodes()}" }
        press("ok")
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Keep pace with the group: On")).fetchSemanticsNodes().isNotEmpty()) { "OK turns it on" }
    }) { c ->
        val start = dev.raven.core.partners.GroupSetup(
            dev.raven.core.partners.GroupSetup.Step.TOGETHER,
            listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel"), dev.raven.core.partners.GroupTitle("m1", "Raven")), people = listOf("user-2"),
            schedule = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY, party = dev.raven.core.partners.PartyTime(listOf(5), 21)),
        )
        dev.raven.tv.ui.partners.GroupSetupDialog(c, start) {}
    }

    /** The pace step with two titles: weekly on two days, two parts a release, Sequential with the titles in order; ▼ reaches each choice. */
    @Test fun groupSetupPace() = shoot("tv-group-setup-pace", setup = { c -> c.refreshCompanionForTests() }, act = {
        check(focusedHasText("How often") && focusedHasText("Weekly")) { "focus on the first line; focused: ${focusedNodes()}" }
        listOf("Mon and Thu", "Every week", "2 parts", "Open now").forEach { t -> check(shows(t)) { "says $t" } }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Sequential")).fetchSemanticsNodes().isNotEmpty()) { "Separate or Sequential with two titles" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Raven, The Night Reel")).fetchSemanticsNodes().isNotEmpty()) { "the titles in the schedule's order" }
        repeat(6) { press("down") }
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "▼ keeps focus in the picker" }
    }) { c -> PaceStep(c) }

    /** A line's choices beside it: the chosen one focused; choosing closes them with focus back on the line, which says it. */
    @Test fun groupSetupPaceChoices() = shoot("tv-group-setup-pace-choices", setup = { c -> c.refreshCompanionForTests() }, act = {
        press("ok")
        settleUntil("the choices") { panelOpen() }
        press("up", "up", "up")
        check(focusedHasText("Binge")) { "up to Binge; focused: ${focusedNodes()}" }
        press("ok")
        settleUntil("focus back on the line; focused: ${focusedNodes()}") { panelClosed() && focusedHasText("How often") && focusedHasText("Binge") }
        check(!shows("Each release opens")) { "Binge has nothing more to set" }
        press("ok")
        settleUntil("open again") { panelOpen() }
    }) { c -> PaceStep(c) }

    /** The time: its hour and minutes stepped with ◀ ▶ in the line's panel, and Back closes only that. */
    @Test fun groupSetupTime() = shoot("tv-group-setup-time", setup = { c -> c.refreshCompanionForTests() }, act = {
        repeat(5) { if (!focusedHasText("Time")) press("down") }
        press("ok")
        settleUntil("the hour focused; focused: ${focusedNodes()}") { focusedHasText("Hour") }
        press("right")
        check(shows("9:30")) { "▶ an hour on" }
        press("down", "left")
        check(focusedHasText("Minutes") && shows("9:15")) { "◀ a quarter back; focused: ${focusedNodes()}" }
        press("back")
        settleUntil("focus back on the time; focused: ${focusedNodes()}") { panelClosed() && focusedHasText("Time") }
        check(shows("Step 3 of 5")) { "still on the same step" }
        press("ok")
        settleUntil("open again") { focusedHasText("Hour") }
    }) { c -> PaceStep(c) }

    /** The group's Change the schedule page: the same lines, with Ask the group focused. */
    @Test fun scheduleChange() = shoot("tv-schedule-change", setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }, act = {
        check(focusedHasText("Ask the group")) { "focused: ${focusedNodes()}" }
        listOf("How often", "Live Group Session").forEach { t -> check(shows(t)) { "shows $t" } }
        repeat(20) { if (!focusedHasText("How often")) press("up") }
        check(focusedHasText("How often")) { "▲ reaches the first line; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.partners.ScheduleChangeDialog(c, c.partners.value!!.groups.first()) {} }

    /** An invite with a title on its broadcast schedule and one at the pace: which goes which way. */
    @Test fun partnerRequestBroadcast() = shoot("tv-partner-request-broadcast", setup = { c -> c.refreshCompanionForTests() }, act = {
        check(shows("Raven Reels: broadcast schedule, starting in 2026") && shows("The Night Reel: Daily")) { "each title's way" }
    }) { c ->
        val g = dev.raven.core.partners.GroupSchedule
        dev.raven.tv.ui.partners.InviteAnswerDialog(c, (c.server as FakeServer).partnerInfo.incoming.first().copy(
            groupId = null, titles = listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel"), dev.raven.core.partners.GroupTitle("p1", "Raven Reels")),
            schedule = dev.raven.core.partners.GroupSchedule(g.DAILY, hour = 16, together = true).broadcasting("p1", 2026),
        )) {}
    }

    @Composable private fun PaceStep(c: AppContainer) {
        val start = dev.raven.core.partners.GroupSetup(
            dev.raven.core.partners.GroupSetup.Step.PACE,
            listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel"), dev.raven.core.partners.GroupTitle("m1", "Raven")), people = listOf("user-2"),
            schedule = dev.raven.core.partners.GroupSchedule(
                dev.raven.core.partners.GroupSchedule.WEEKLY, weekdays = listOf(1, 4), hour = 20, minute = 30, perRelease = 2,
                sequential = true, titleOrder = listOf("m1", "series-1"),
            ),
        )
        dev.raven.tv.ui.partners.GroupSetupDialog(c, start) {}
    }

    /** The group's name: typed or one at random, another each press. */
    @Test fun groupSetupName() {
        val fake = FakeServer().apply { companionFeatures += dev.raven.core.partners.GroupNames.FEATURE }
        val names = dev.raven.core.partners.GroupNames.RANDOM.map { it.en() }
        shoot("tv-group-setup-name", server = fake, setup = { c -> c.refreshCompanionForTests() }, act = {
            check(shows("Step 6 of 6 · Group name") && focusedHasText("Group name")) { "focus on the name; focused: ${focusedNodes()}" }
            press("right")
            check(focusedHasText("Random name")) { "▶ reaches it; focused: ${focusedNodes()}" }
            press("ok"); settle(300)
            val one = names.single(::shows)
            press("ok"); settle(300)
            check(names.single(::shows) != one) { "another each press" }
        }) { c ->
            val start = dev.raven.core.partners.GroupSetup(
                dev.raven.core.partners.GroupSetup.Step.NAME,
                listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel")), people = listOf("user-2"),
                schedule = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.DAILY, hour = 21),
            )
            dev.raven.tv.ui.partners.GroupSetupDialog(c, start) {}
        }
    }

    /** A daily release's live sessions: every day, or with each release, in one choice; from then at the time parts open. */
    @Test fun groupSetupSessionWithReleases() = shoot("tv-group-setup-session", server = FakeServer().apply { companionFeatures += dev.raven.core.partners.PartyTime.RELEASES }, setup = { c -> c.refreshCompanionForTests() }, act = {
        check(focusedHasText("Days") && focusedHasText("None")) { "focus on the days; focused: ${focusedNodes()}" }
        press("ok")
        settleUntil("the days") { panelOpen() }
        press("down", "down")
        check(focusedHasText("With each release")) { "after None and Every day; focused: ${focusedNodes()}" }
        press("ok")
        settleUntil("focus back on the line; focused: ${focusedNodes()}") { panelClosed() && focusedHasText("Days") && focusedHasText("With each release") }
        check(shows("9:00")) { "at the time parts open" }
        press("ok")
        settleUntil("open again, on what is chosen; focused: ${focusedNodes()}") { panelOpen() && focusedHasText("With each release") }
    }) { c ->
        val start = dev.raven.core.partners.GroupSetup(
            dev.raven.core.partners.GroupSetup.Step.SESSION,
            listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel")), people = listOf("user-2"),
            schedule = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.DAILY, hour = 21),
        )
        dev.raven.tv.ui.partners.GroupSetupDialog(c, start) {}
    }

    /** Sending the invite: Done takes focus (the Send button it replaces had it), plainly focused. */
    @Test fun groupSetupSentFocusesDone() = shoot("tv-group-setup-sent", setup = { c -> c.refreshCompanionForTests() }, act = {
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Send the invitation"))
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Send the invitation"))
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        runCatching { compose.waitUntil(timeoutMillis = 10_000) { settle(100); focusedHasText("Done") } }
        check(focusedHasText("Done")) { "Done should have focus after sending; focused: ${focusedNodes()}" }
    }) { c ->
        val start = dev.raven.core.partners.GroupSetup(
            dev.raven.core.partners.GroupSetup.Step.TOGETHER,
            listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel")), people = listOf("user-2"),
            schedule = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY),
        )
        dev.raven.tv.ui.partners.GroupSetupDialog(c, start) {}
    }

    /** The last step with a paced schedule: "If someone plays ahead" under the switch, reached with ▼; Do not allow shows in the summary. */
    @Test fun groupSetupPlayAhead() = shoot("tv-group-setup-play-ahead", setup = { c -> c.refreshCompanionForTests() }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText(dev.raven.core.partners.GroupSchedule.PLAY_AHEAD.en())).fetchSemanticsNodes().isNotEmpty()) { "the play-ahead line" }
        check(focusedHasText("Keep pace with the group: Off")) { "focus on the switch; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("Ask first")) { "▼ reaches the line; focused: ${focusedNodes()}" }
        press("ok")
        settleUntil("its choices") { panelOpen() }
        check(shows("Do not allow: a part that is not out yet")) { "what Do not allow means" }
        press("down")
        check(focusedHasText("Do not allow")) { "Do not allow is reachable; focused: ${focusedNodes()}" }
        press("ok")
        settleUntil("focus back on the line; focused: ${focusedNodes()}") { panelClosed() && focusedHasText("If someone plays ahead") && focusedHasText("Do not allow") }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Every Thursday, 7:00\u202FPM, locked", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "the summary says locked" }
    }) { c ->
        val start = dev.raven.core.partners.GroupSetup(
            dev.raven.core.partners.GroupSetup.Step.TOGETHER,
            listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel")), people = listOf("user-2"),
            schedule = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY),
        )
        dev.raven.tv.ui.partners.GroupSetupDialog(c, start) {}
    }

    /** A group whose schedule doesn't allow playing ahead, from anywhere: "Opens Thursday 7pm", why, and only OK, focused. */
    @Test fun playAheadRefused() = shoot("tv-play-ahead-refused", setup = { c ->
        (c.server as FakeServer).partnerInfo = dev.raven.core.partners.PartnersInfo(
            listOf(
                dev.raven.core.partners.WatchGroup(
                    "g1", "series-1", "The Night Reel", listOf(dev.raven.core.writing.UserRef("user-2", "Will")), 0,
                    dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY, day = 4, hour = 19, locked = true),
                    lockedFromId = "s2e1", opensDay = 4,
                ),
            ),
            emptyList(), emptyList(),
        )
    }, act = {
        // The guard reads the groups and the title's parts first.
        repeat(40) {
            if (compose.onAllNodes(androidx.compose.ui.test.hasText("Opens Thursday " + dev.raven.android.words.clockText(19, 0))).fetchSemanticsNodes().isEmpty()) {
                Thread.sleep(50); settle(200)
            }
        }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Opens Thursday " + dev.raven.android.words.clockText(19, 0))).fetchSemanticsNodes().isNotEmpty()) { "says when it opens" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("does not allow playing ahead", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "says why" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Watch as Individual")).fetchSemanticsNodes().isEmpty()) { "nothing to watch for oneself" }
        // Focus is asked for over the dialog's first frames.
        repeat(20) { if (!focusedHasText("OK")) { settle(100) } }
        check(focusedHasText("OK")) { "focus on OK; focused: ${focusedNodes()}" }
    }) { c ->
        val gate = dev.raven.tv.plugins.core.rememberPlaybackGate(c.plugins) { _, _, _ -> }
        androidx.compose.runtime.LaunchedEffect(Unit) { gate.play(c.server.getItem("s2e1")) }
        dev.raven.tv.plugins.core.PlaybackGateDialog(gate)
    }

    /** From a franchise's page, a film ahead of where the user is: asked first, something safe from it focused. */
    @Test fun aheadInACollection() = shoot("tv-ahead-in-list", server = dev.raven.testing.CollectionsServer(FakeServer()), act = {
        repeat(40) { if (!shows("This is ahead of where you are")) { Thread.sleep(50); settle(200) } }
        repeat(20) { if (!focusedHasText("Play Tomorrow 1 instead")) settle(100) }
        check(focusedHasText("Play Tomorrow 1 instead")) { "focus on the safe one; focused: ${focusedNodes()}" }
        check(shows("Tomorrow 4 has not been watched")) { "says what's before it" }
    }) { c ->
        val gate = dev.raven.tv.plugins.core.rememberPlaybackGate(c.plugins) { _, _, _ -> }
        androidx.compose.runtime.LaunchedEffect(Unit) { gate.play(c.server.getItem("cin5").copy(collectionId = "c-cinema")) }
        dev.raven.tv.plugins.core.PlaybackGateDialog(gate)
    }

    /** After a playback from a group's card that's next in another group too: the question, "Just this group" focused. */
    @Test fun countingPrompt() = shoot("tv-counting-prompt", act = {
        check(focusedHasText("Just this group")) { "focus on Just this group; focused: ${focusedNodes()}" }
    }) { c ->
        val info = (c.server as dev.raven.testing.FakeServer).partnerInfo
        val counting = dev.raven.core.partners.Counting(dev.raven.core.partners.PlayOrigin.GroupCard("g1"), listOf(info.groups[0]), listOf(info.groups[1]))
        dev.raven.tv.ui.partners.CountingDialog(dev.raven.core.partners.CountAsk(listOf("s1e2"), "S1:E2 · Episode 2", counting)) {}
    }

    @Test fun togetherChoices() = shoot("tv-together-choices", setup = { c -> c.refreshCompanionForTests() }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Watching in the same room", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "the same room is offered" }
        check(shows("Mark S1:E4 watched · Group") || shows("Mark watched for the group")) { "marking it is offered" }
        check(!shows("Add a title to the group") && !shows("Leave the group")) { "what is the whole group's is on its page" }
    }) { c ->
        val info by c.partners.collectAsState()
        val episode = dev.raven.core.model.MediaItem("ep-together", "The Long Night", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = 4)
        dev.raven.tv.ui.partners.TogetherChoicesDialog(c, episode, info, onPlay = {}, onOpenShow = { _, _ -> }, onStart = {}, onCustomize = {}) {}
    }

    /** Held on a Watching together card: each group's page is offered ("Open the group page"). */
    @Test fun togetherChoicesGroupPage() = shoot("tv-together-choices-group-page", setup = { c -> c.refreshCompanionForTests() }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Open the group page", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "the group page is offered" }
    }) { c ->
        val info by c.partners.collectAsState()
        val episode = dev.raven.core.model.MediaItem("ep-together", "The Long Night", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = 4)
        dev.raven.tv.ui.partners.TogetherChoicesDialog(c, episode, info, onPlay = {}, onOpenShow = { _, _ -> }, onStart = {}, onCustomize = {}, onOpenGroup = { _, _ -> }) {}
    }

    /** One group's card held: under headings; "Watch live together…" opens its two ways and Back returns; "Spoilers" says what it does, and choosing shows on the panel. */
    @Test fun togetherChoicePages() = shoot("tv-together-choice-pages", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).let { f ->
            f.companionFeatures += listOf("sessions", "asks")
            f.partnerInfo = f.partnerInfo.copy(groups = f.partnerInfo.groups.map { it.copy(schedule = dev.raven.core.partners.GroupSchedule(together = true)) })
        }
        c.refreshCompanionForTests(); c.refreshPartners()
    }, act = {
        waitFor { shows("Watch live together…") }
        check(shows("This episode") && shows("More") && shows("Open the group page")) { "under headings" }
        chooseExactly("Watch live together…"); settle(600)
        check(focusedHasText("Start now") && shows("to join you.") && shows("Now, or in 15, 30 or 60 minutes.")) { "both ways, said; focused: ${focusedNodes()}" }
        compose.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/tv-together-watch-live.png")
        compose.runOnUiThread { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed() }; settle(600)
        check(shows("Open the group page") && somethingFocused()) { "Back returns to the choices" }
        chooseExactly("Spoilers: Group's progress"); settle(600)
        check(shows("Hides only episodes you have not seen.") && shows("Nobody else is affected.")) { "what each does, and how far" }
        compose.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/tv-together-spoilers.png")
        chooseExactly("My progress"); settle(1_500)
        waitFor { shows("Spoilers: My progress") }
    }) { c ->
        val info by c.partners.collectAsState()
        val prefs by c.displaySettings.prefs("user-1").collectAsState(dev.raven.core.pages.DisplayPrefs())
        val episode = dev.raven.core.model.MediaItem("ep-together", "The Long Night", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = 4, watchGroupId = "g1")
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.components.LocalDisplayPrefs provides prefs) {
            dev.raven.tv.ui.partners.TogetherChoicesDialog(c, episode, info, onPlay = {}, onOpenShow = { _, _ -> }, onStart = {}, onCustomize = {}, onOpenGroup = { _, _ -> }) {}
        }
    }

    /** The group page's options: add a title, and with several, remove the one shown (asked first, Cancel focused). */
    @Test fun groupPageTitles() {
        shoot("tv-group-title-removed", setup = { c -> withSampleGroups(c) }, act = {
            waitFor { shows("Group options") }
            chooseExactly("Group options"); settle(600)
            check(shows("Add a title")) { "a title can be added" }
            chooseExactly("Remove The Night Reel from the group"); settle(600)
            check(focusedHasText("Cancel") && shows("Remove The Night Reel from the group?")) { "asked first; focused: ${focusedNodes()}" }
            compose.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/tv-group-title-remove.png")
            chooseExactly("Remove"); settle(1_500)
            waitFor { !shows("The Night Reel") && shows("Second Feature") }
            check(!shows("The Night Reel") && shows("Second Feature") && somethingFocused()) { "the page is on the title left; focused: ${focusedNodes()}" }
        }) { c -> dev.raven.tv.ui.partners.GroupScreen(c, "movies~series-1", null, onPlay = {}) { _, _ -> } }
    }

    /** The group's page with the whole conversation open, and OK pressed on a message: the quick reactions and Reply. */
    @Test fun groupMessageChoices() = shoot("tv-group-message-choices", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads", "groupconversation", "notereactions", "notereplies")
        c.refreshCompanionForTests()
    }, act = {
        val click = androidx.compose.ui.semantics.SemanticsActions.OnClick
        compose.onNode(androidx.compose.ui.test.hasText("Open the whole conversation") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(click)
        settle(500)
        compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("That ending!")).onFirst().performSemanticsAction(click)
        settle(500)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Reply")).fetchSemanticsNodes().isNotEmpty()) { "Reply is offered" }
    }) { c ->
        dev.raven.tv.ui.partners.GroupScreen(c, "g2", null, onPlay = {}) { _, _ -> }
    }

    private fun fakeWithPictures(c: AppContainer) = (c.server as dev.raven.testing.FakeServer).apply { catchUpPictures = true }

    /** Catch up: it opens on the last picture, the strip focused; Left goes back through them, OK plays from there, Down is Play. */
    @Test fun catchUp() {
        val from = mutableListOf<Pair<Long, Long>>()
        var played = 0
        shoot("tv-catch-up", setup = { c -> c.openingCatchUp(fakeWithPictures(c).catchUpNext()) }, act = {
            press("left", "left", "left")
            settle(600)
            press("ok")
            check(from.size == 1 && from[0].first in 1 until from[0].second) { "OK plays from the picture in front: $from" }
            press("down")
            check(focusedHasText("Play S2:E4")) { "Down is Play; focused: ${focusedNodes()}" }
            press("ok")
            check(played == 1)
            press("up", "left")
            settle(600)
            press("ok")
            check(from.size == 2 && from[1].first < from[0].first) { "Up goes back to the picture it was on: $from" }
        }) { c -> dev.raven.tv.ui.player.CatchUpScreen(c, onPlay = { played++ }, onWatchFrom = { _, a, b -> from += a to b }, onBack = {}) }
    }

    /** On the way to playing after a break: Play has focus, so a second OK carries on; Up goes to the last picture. */
    @Test fun catchUpBeforePlaying() {
        val from = mutableListOf<Long>()
        var played = 0
        shoot("tv-catch-up-before", setup = { c -> check(c.catchUpDue(fakeWithPictures(c).catchUpNext())) }, act = {
            check(focusedHasText("Play S2:E4")) { "Play has focus; focused: ${focusedNodes()}" }
            press("ok")
            check(played == 1)
            press("up", "ok")
            check(from.size == 1) { "Up, OK plays from the last picture" }
            press("down")
        }) { c -> dev.raven.tv.ui.player.CatchUpScreen(c, onPlay = { played++ }, onWatchFrom = { _, a, _ -> from += a }, onBack = {}) }
    }

    /** An episode's page. */
    /** An episode entered from Will's group: the group's own mark beside Watched, "✓ with Will" on the episodes the group has, and the group page beside the pill. */
    @Test fun episodeDetailsFromAGroup() {
        val opened = mutableListOf<Pair<String, String?>>()
        shoot("tv-episode-details-group", setup = { c ->
        val server = c.server as dev.raven.testing.FakeServer
        server.partnerInfo = server.partnerInfo.copy(groups = server.partnerInfo.groups.map { if (it.id == "g1") it.copy(ownRecord = setOf("s1e1")) else it })
        c.refreshCompanionForTests()
    }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Not watched · Group · Will")).fetchSemanticsNodes().size == 1) { "Group: the people mark, read out in full" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Mark watched")).fetchSemanticsNodes().isEmpty()) { "and not the check" }
        check(!shows("Schedule")) { "the group's schedule is on its own page only" }
        check(shows("Will")) { "the pill says the page is the group's" }
        compose.onNode(androidx.compose.ui.test.hasText("Group page") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        check(opened.lastOrNull() == ("g1" to "series-1")) { "the group page opens on the show: $opened" }
    }) { c ->
        var viewing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>("g1") }
        dev.raven.tv.ui.partners.ProvideGroupMarks(c, viewing, onSwitch = { viewing = it }, onOpenGroup = { g, t -> opened += g to t }) {
            dev.raven.tv.ui.details.DetailsScreen(c.server, "s1e2", null, onPlay = { _, _ -> }, onOpen = {}, onManage = {})
        }
    }
    }

    /** A show's page as the app's own routes give it: the group, or the rewatch, it's viewed as. */
    @Composable private fun RewatchedShow(c: AppContainer, seasonId: String? = null) {
        var viewing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(c.playlists.viewingOf("series-1", null, null)) }
        val records by c.playlists.recordsNow.collectAsState()
        dev.raven.tv.ui.partners.ProvideGroupMarks(c, null, onSwitch = { viewing = it }, rewatch = c.playlists.shownApart(records, viewing)) {
            dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", seasonId, onPlay = { _, _ -> }, onOpen = {})
        }
    }

    /** A show being watched again: its own next episode, the pill back to the user's own marks, and Stop rewatch, asked first and leaving something focused. */
    @Test fun showRewatch() {
        fun tap(text: String) { compose.onAllNodes(androidx.compose.ui.test.hasText(text) and androidx.compose.ui.test.hasClickAction()).onLast().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(800) }
        shoot("tv-show-rewatch", setup = { c -> check(c.playlists.startRewatch("series-1")) }, act = {
            check(shows("S1:E1")) { "the rewatch begins with the first episode" }
            check(!shows("Last watched")) { "started isn't watched" }
            tap("Individual (rewatch)  ▾")
            check(shows("S2:E4") && !shows("Stop rewatch")) { "the pill goes back to the user's own marks" }
            tap("Individual  ▾")
            check(shows("Stop rewatch")) { "and to the rewatch" }
        }) { c -> RewatchedShow(c) }
        tap("Stop rewatch")
        check(shows("Stop this rewatch?") && somethingFocused()) { "asked first, with Cancel focused" }
        compose.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/tv-show-rewatch-stop.png")
        tap("Stop rewatch")
        settleUntil("stopped: the page is the user's own again") { !shows("Stop rewatch") && shows("S2:E4") }
        settle(800)
        check(somethingFocused()) { "the button pressed is gone: Play has focus" }
    }

    /** A season's page: its check is that season's, not the whole show's. */
    @Test fun seasonCheckMarksTheSeason() {
        val marked = mutableListOf<Pair<String, Boolean>>()
        val fake = FakeServer()
        shoot("tv-season-check", server = object : dev.raven.core.MediaServer by fake {
            override suspend fun setPlayed(itemId: String, played: Boolean, before: dev.raven.core.model.UserState?, inside: Map<String, dev.raven.core.model.UserState>): Boolean { marked += itemId to played; return true }
        }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", "season-2", onPlay = { _, _ -> }, onOpen = {}) }
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Mark watched")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(600)
        check(marked == listOf("season-2" to true)) { "$marked" }
    }

    @Test fun episodeDetails() = shoot("tv-episode-details") { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "s1e2", null, onPlay = { _, _ -> }, onOpen = {}, onManage = {}) }

    @Test fun movieDetails() = shoot("tv-movie-details") { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "m1", null, onPlay = { _, _ -> }, onOpen = {}, onManage = {}) }

    /** A details page on its way: placeholders in its own shape, no bare "Loading…". */
    @Test fun detailsLoading() = shoot("tv-details-loading") { c ->
        val waiting = object : dev.raven.core.MediaServer by c.server {
            override suspend fun getItem(id: String): dev.raven.core.model.MediaItem = kotlinx.coroutines.awaitCancellation()
        }
        dev.raven.tv.ui.details.DetailsScreen(waiting, "never", null, onPlay = { _, _ -> }, onOpen = {})
    }

    /** A season's page: the show as a button, the season, how far through it, Play for that season, then its episodes one under another. */
    @Test fun seasonDetails() {
        val opened = mutableListOf<MediaItem>()
        // Classic: the season's episodes one under another (a look puts them first as pictures: seasonLook).
        shoot("tv-season-details", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style)) }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", "season-2", onPlay = { _, _ -> }, onOpen = { opened += it }) }
        compose.onAllNodesWithText("watched", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("Play S2:E4").onFirst().assertExists()
        compose.onAllNodesWithText("1. Episode title 1").onFirst().assertExists()
        compose.onAllNodesWithText("6. ", substring = true).onFirst().assertExists()
        compose.onNode(androidx.compose.ui.test.hasText("The Night Reel") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        check(opened.lastOrNull()?.id == "series-1") { "the show's button opens the show" }
    }

    /** A show's page: Play its next episode at the top, then its seasons as cards, each saying how far through it is. */
    @Test fun showDetails() {
        val opened = mutableListOf<MediaItem>()
        shoot("tv-series-details") { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", null, onPlay = { _, _ -> }, onOpen = { opened += it }) }
        compose.onAllNodesWithText("Play S2:E4").onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToKeyAction()).onFirst().performScrollToKey("seasons")
        compose.onAllNodesWithText("Seasons").onFirst().assertExists()
        compose.onAllNodesWithText("3 of 6 watched").onFirst().assertExists()
        compose.onAllNodesWithText("6 episodes").onFirst().assertExists()
        check(compose.onAllNodesWithText("Episode title 1", substring = true).fetchSemanticsNodes().isEmpty()) { "no episodes on the show's page" }
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("Season 3")), useUnmergedTree = true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        check(opened.lastOrNull().let { it?.id == "season-3" && it.kind == ItemKind.SEASON && it.seriesId == "series-1" }) { "a season card opens its season's page" }
    }

    /**
     * A show's page: the buttons' row is never squeezed (More reached along it shows whole, on the
     * screen), and coming back up from the seasons puts the page at its top again, the title whole.
     */
    @Test fun showDetailsButtonsAndTop() = shoot("tv-series-details-buttons", act = {
        fun titleTop() = compose.onAllNodes(androidx.compose.ui.test.hasText("Continuing", substring = true), useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
        settle(800)
        val top = titleTop()
        repeat(8) { press("right") }
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("More")), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) { "▶ along the row should reach More" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-series-details-buttons-more.png")
        // Its own size and place (the header's text column may end before it: the row runs on past it).
        val more = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("More"), useUnmergedTree = true).fetchSemanticsNodes().first()
        val width = compose.onRoot().fetchSemanticsNode().size.width
        check(more.positionInRoot.x + more.size.width <= width && more.size.width >= more.size.height * 0.9f) { "More should show whole on the screen: ${more.positionInRoot} ${more.size} (screen $width wide)" }
        press("down")
        settle(600)
        press("up")
        settle(800)
        check(kotlin.math.abs(titleTop() - top) < 2f) { "back in the buttons the page should be at its top: ${titleTop()} vs $top" }
        // The trailer is one of More's choices, not a button in the row.
        check(compose.onAllNodesWithText("Trailer").fetchSemanticsNodes().isEmpty()) { "the row should have no Trailer button" }
        compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("More")), useUnmergedTree = true).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(800)
        compose.onAllNodesWithText("Trailer").onFirst().assertExists()
    }) { c ->
        // The longest row: Continue part-way, From start, the time it ends, the marks and More (which has the trailer).
        val server = androidx.compose.runtime.remember {
            object : dev.raven.core.MediaServer by c.server {
                override suspend fun getItem(id: String) = c.server.getItem(id).let {
                    if (id == "series-1") it.copy(remoteTrailers = listOf(dev.raven.core.model.RemoteTrailer("https://example.com/trailer"))) else it
                }
                override suspend fun nextUpFor(seriesId: String) = c.server.nextUpFor(seriesId)?.let { it.copy(user = it.user.copy(positionMs = 600_000)) }
            }
        }
        dev.raven.tv.ui.details.DetailsScreen(server, "series-1", null, onPlay = { _, _ -> }, onOpen = {})
    }

    /** A show's page with every part on: airing and the next new episode, network and creators, how far through it. */
    @Test fun showDetailsParts() {
        shoot("tv-series-parts") { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", null, onPlay = { _, _ -> }, onOpen = {}) }
        compose.onAllNodesWithText("Continuing · Sundays 21:00", substring = true).onFirst().assertExists()
        // The next one by number and day only, never its title.
        compose.onAllNodesWithText("Next: S3:E7 · Fri 4 Jan", substring = true).onFirst().assertExists()
        // Where it airs shares the airing line.
        compose.onAllNodesWithText("Sundays 21:00   ·   Next: S3:E7 · Fri 4 Jan   ·   Raven Pictures · Created by Lena Frame", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("10 of 19 watched", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("left", substring = true).onFirst().assertExists()
    }

    /** Minimal: none of the parts; Time left alone off: the rest stay. */
    @Test fun showDetailsMinimal() {
        shoot("tv-series-minimal", setup = { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(detailsOff = dev.raven.core.details.DetailsPreset.MINIMAL.off))
        }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", null, onPlay = { _, _ -> }, onOpen = {}) }
        listOf("Continuing", "Created by", "left", "Ends").forEach { gone ->
            check(compose.onAllNodesWithText(gone, substring = true).fetchSemanticsNodes().isEmpty()) { "Minimal still shows \"$gone\"" }
        }
        // How far through the show ("10 of 19 watched"); the Mark watched button stays.
        val progress = Regex("""\d+ of \d+ watched""")
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("watched", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
            .none { n -> n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }.orEmpty().any { progress.containsMatchIn(it.text) } }) { "Minimal still shows the show's progress" }
    }

    @Test fun showDetailsWithoutTimeLeft() {
        shoot("tv-series-no-time-left", setup = { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(detailsOff = setOf(dev.raven.core.details.DetailsPart.TIME_LEFT)))
        }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", null, onPlay = { _, _ -> }, onOpen = {}) }
        compose.onAllNodesWithText("10 of 19 watched", substring = true).onFirst().assertExists()
        check(compose.onAllNodesWithText("left", substring = true).fetchSemanticsNodes().isEmpty()) { "time left still shown" }
    }

    /** Spoilers hidden: the show's cast is only who's been met (Sam first turns up in an episode not watched yet). */
    @Test fun showCastSoFar() {
        shoot("tv-series-cast-so-far", setup = { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(hideSpoilers = true))
        }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", null, onPlay = { _, _ -> }, onOpen = {}) }
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToKeyAction()).onFirst().performScrollToKey("cast")
        compose.onAllNodesWithText("Cast so far").onFirst().assertExists()
        compose.onAllNodesWithText("Maya Ortiz").onFirst().assertExists()
        check(compose.onAllNodesWithText("Sam Reel").fetchSemanticsNodes().isEmpty()) { "someone not met yet is listed" }
    }

    /** A show's page: coming down into its seasons lands on the season Play is in (Season 2 here), not the first card. */
    @Test fun showSeasonsLandOnCurrent() = shoot("tv-series-seasons-current", act = {
        fun focusedSays() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
            .flatMap { n -> n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null }.orEmpty() + n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }.orEmpty().map { it.text } }
        repeat(6) { if (focusedSays().none { it.startsWith("Season ") }) press("down") }
        check(focusedSays().any { it.startsWith("Season 2") }) { "coming down should land on Season 2; focused: ${focusedSays()}" }
    }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", null, onPlay = { _, _ -> }, onOpen = {}) }

    /** A season under way: the episode Play starts is marked Next up, and coming down into the list lands on it, never on episode 1. */
    /**
     * A season's page in a look: its show's artwork behind, the seasons as one bar with how far through each,
     * then its episodes as large pictures, the next one larger and marked, those watched quieter; no chips.
     */
    @Test fun seasonLook() {
        shoot("tv-season-look") { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", "season-2", onPlay = { _, _ -> }, onOpen = {}) }
        compose.onAllNodesWithText("Play S2:E4").onFirst().assertExists()
        compose.onAllNodesWithText("Next episode", substring = true).onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Season 3")).onFirst().assertExists()
    }

    /** The look's season page, coming down from Play: through the seasons bar onto the next episode, not episode 1. */
    @Test fun seasonLookLandsOnNextEpisode() = seasonLayout("tv-season-look-next-up", dev.raven.core.pages.SeasonLayout.CLASSIC, look = true)

    @Test fun seasonLandsOnNextEpisode() = shoot("tv-season-next-up", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style)) }, act = {
        repeat(6) {
            if (focusedHasText("Next episode")) return@repeat
            check(!focusedHasText("1. Episode title 1")) { "coming down landed on episode 1; focused: ${focusedNodes()}" }
            press("down")
        }
        check(focusedHasText("Next episode") && focusedHasText("4. Episode title 4")) { "coming down should land on episode 4, Next up; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", "season-2", onPlay = { _, _ -> }, onOpen = {}) }

    /** Every other page with the Steady style picked. */
    private fun steadyPage(name: String, id: String? = null, seasonId: String? = null, act: () -> Unit = {}, page: (@Composable (AppContainer) -> Unit)? = null) =
        shoot("tv-steady-page-$name", settleMs = 2_000, setup = { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(rowsHome, dev.raven.core.pages.AppStyle.STEADY))
        }, act = act) { c ->
            if (page != null) WithMenu(c) { page(c) } else dev.raven.tv.ui.details.DetailsScreen(c.server, id!!, seasonId, onPlay = { _, _ -> }, onOpen = {}, trackSetup = { c.trackSetup(it) })
        }
    /** A heading (or a row's part) whole on the first screen. */
    private fun onFirstScreen(what: String, node: androidx.compose.ui.test.SemanticsMatcher) =
        check(compose.onAllNodes(node).fetchSemanticsNodes().any { it.positionInRoot.y + it.size.height <= 1080f }) { "$what shows at the foot of the first screen" }
    @Test fun steadyPageShow() = steadyPage("show", "series-1", act = {
        onFirstScreen("Seasons", androidx.compose.ui.test.hasText("Seasons"))
        check(shows("10 of 19 watched")) { "how far through is under the buttons" }
    })
    @Test fun steadyPageFilmFile() = steadyPage("film-file") { c ->
        val server = androidx.compose.runtime.remember {
            object : dev.raven.core.MediaServer by c.server {
                override suspend fun getItem(itemId: String) = c.server.getItem(itemId).let { if (itemId == "m1") it.copy(facts = c.server.getItem("s1e2").facts) else it }
            }
        }
        dev.raven.tv.ui.details.DetailsScreen(server, "m1", null, onPlay = { _, _ -> }, onOpen = {}, trackSetup = { c.trackSetup(it) })
    }
    @Test fun steadyPageShowDown() = steadyPage("show-down", "series-1", act = { press("down"); settle(800); check(shows("Raven Pictures")) { "the network is under the seasons" } })
    @Test fun steadyPageSeason() = steadyPage("season", "series-1", "season-2", act = { onFirstScreen("the seasons bar", androidx.compose.ui.test.hasContentDescription("Season 3")) })
    @Test fun steadyPageSeasonDown() = steadyPage("season-down", "series-1", "season-2", act = { press("down", "down"); settle(800) })
    @Test fun steadyPageEpisode() = steadyPage("episode", "s1e2")
    @Test fun steadyPageEpisodeDown() = steadyPage("episode-down", "s1e2", act = { press("down", "down"); settle(800); check(shows("Technical details")) { "the file is under the season" } })
    @Test fun steadyPageCollection() = steadyPage("collection", "c1")
    @Test fun steadyPagePlaylist() = steadyPage("playlist") { c ->
        dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "p1", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists)
    }
    /** A playlist's own page under the Top bar: its artwork behind the bar, its header clear of it; among the entries the bar gives way. */
    private fun playlistInMenu(name: String, look: dev.raven.core.details.DetailsStyle, menu: dev.raven.core.pages.TvMenuStyle = dev.raven.core.pages.TvMenuStyle.TOP, act: () -> Unit = {}) = shoot(
        "tv-playlist-in-menu-$name", server = dev.raven.testing.PlaylistsServer(), act = act,
        setup = { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenu = menu, detailsStyle = look)) },
    ) { c ->
        WithMenu(c) {
            dev.raven.tv.ui.playlist.PlaylistInMenu("reel-all") { header, onTop ->
                dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "reel-all", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists, header = header, onTop = onTop)
            }
        }
    }
    @Test fun playlistInMenuClassic() = playlistInMenu("classic", dev.raven.core.details.DetailsStyle(top = dev.raven.core.details.DetailsTop.CLASSIC))
    @Test fun playlistInMenuSteady() = playlistInMenu("steady", dev.raven.core.details.DetailsStyle(top = dev.raven.core.details.DetailsTop.STEADY))
    @Test fun playlistInMenuDefault() = playlistInMenu("default", dev.raven.core.pages.DisplayPrefs().detailsStyle)
    @Test fun playlistInMenuRail() = playlistInMenu("rail", dev.raven.core.pages.DisplayPrefs().detailsStyle, dev.raven.core.pages.TvMenuStyle.LEFT)
    @Test fun playlistInMenuEntries() = playlistInMenu("entries", dev.raven.core.pages.DisplayPrefs().detailsStyle, act = {
        check(shows("Home")) { "the bar shows at the page's top" }
        repeat(5) { press("down") }
        settle(600)
        check(!shows("Home")) { "the bar gives way to the entries" }
    })
    @Test fun steadyPagePerson() = steadyPage("person", act = { check(somethingFocused()) { "a person's page opens on its first title" }; press("right"); settle(800) }) { c ->
        dev.raven.tv.ui.search.PersonScreen(c.server, dev.raven.core.model.Person("", "Lena Frame"), onOpen = {}, year = 2023, displaySettings = c.displaySettings)
    }
    @Test fun steadyPageSearch() = steadyPage("search") { c -> dev.raven.tv.ui.search.SearchScreen(c.server, c.searchHistory, initialQuery = "re", onOpen = {}, onPerson = {}) }
    /** On a result: its words and artwork in their place at the top, the search still there. */
    @Test fun steadyPageSearchResult() = steadyPage("search-result", act = {
        repeat(3) { press("down") }
        press("right"); settle(1_000)
        check(shows("Search")) { "the search stays at the top" }
        onFirstScreen("Episodes, the row in use,", androidx.compose.ui.test.hasText("Episodes"))
    }) { c -> dev.raven.tv.ui.search.SearchScreen(c.server, c.searchHistory, initialQuery = "re", onOpen = {}, onPerson = {}) }
    private fun steadyPlaylists(name: String, view: dev.raven.core.rows.PlaylistLibraryView, act: () -> Unit) = steadyPage(name, act = act) { c ->
        val lib = dev.raven.core.model.MediaItem("lib-playlists", "Playlists", dev.raven.core.model.ItemKind.LIBRARY, collection = dev.raven.core.model.CollectionKind.PLAYLISTS)
        androidx.compose.runtime.LaunchedEffect(Unit) { c.displaySettings.saveView("user-1", "library/lib-playlists", view) }
        dev.raven.tv.ui.library.PlaylistsLibrary(c.server, c.displaySettings, lib, onOpen = {}, onPlay = {})
    }
    @Test fun steadyPagePlaylists() = steadyPlaylists("playlists", dev.raven.core.rows.PlaylistLibraryView()) {
        check(somethingFocused()) { "opens on a playlist" }; press("right"); settle(800)
    }
    @Test fun steadyPagePlaylistGroups() = steadyPlaylists("playlist-groups", dev.raven.core.rows.PlaylistLibraryView(image = dev.raven.core.rows.PlaylistTileImage.SQUARE, groupByTag = true)) {
        settle(800); press("right"); settle(600)
    }
    /** The Playlists page with real contents: versions of one series stacked, a stack opened, and progress hidden. */
    private fun playlistStacks(name: String, view: dev.raven.core.rows.PlaylistLibraryView = dev.raven.core.rows.PlaylistLibraryView(), played: MutableList<String> = mutableListOf(), opened: MutableList<String> = mutableListOf(), prefs: DisplayPrefs = rowsHome, several: Boolean = false, act: () -> Unit) {
        val server = dev.raven.testing.PlaylistsServer()
        shoot("tv-playlist-stacks-$name", server = server, setup = { c ->
            c.displaySettings.savePrefs("user-1", prefs)
            c.displaySettings.saveView("user-1", "library/lib-playlists", view)
            if (several) for ((list, title) in listOf("reel-all" to "reel4", "booth-release" to "saga1", "rainy" to "m3")) { c.playlists.stoppedOffline(list, title, 6_000_000, 6_000_000, played = true); Thread.sleep(3) }
            c.playlists.markUpTo("booth-timeline", "saga11", true)
            c.playlists.stoppedOffline("booth-timeline", "saga10", 7_200_000, 7_200_000, played = true)
        }, act = act) { c ->
            WithMenu(c) {
                dev.raven.tv.ui.library.PlaylistsLibrary(c.server, c.displaySettings, server.library, onOpen = { opened += it.id }, onPlay = { played += it.id }, playlists = c.playlists, onPlayFrom = { p, i -> played += "${p.id}/${i.id}" })
            }
        }
    }
    private fun playlistBreak(name: String, act: () -> Unit, over: Boolean = false, server: dev.raven.testing.PlaylistsServer = dev.raven.testing.PlaylistsServer().apply { breakAfter("booth-timeline", "saga10") }) =
        shoot("tv-playlist-break$name", server = server, settleMs = 2_000, setup = { c ->
            c.playlists.markUpTo("booth-timeline", "saga11", true)
            c.playlists.stoppedOffline("booth-timeline", "saga10", 7_200_000, 7_200_000, played = true)
            if (over) c.playlists.stoppedOffline("booth-timeline", "saga9", 7_200_000, 7_200_000, played = true)
        }, act = act) { c ->
            dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "booth-timeline", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists)
        }

    /** A break in a playlist stands in Continue's place; its details mark it watched, and what follows is next. */
    @Test fun playlistBreak() = playlistBreak("", {
        check(shows("Break: 7 days left") && shows("Recommended") && shows("3 missing")) { "the break in Continue's place" }
        press("ok"); settle(800)
        check(shows("Next: Booth 9") && shows("Mark as watched")) { "its details" }
        choose("Mark as watched")
        check(shows("Continue: Booth 9") && !shows("7 days left")) { "passed: what follows is next" }
    })
    @Test fun playlistBreakDetails() = playlistBreak("-details", { press("ok"); settle(800) })
    @Test fun playlistBreakInTheList() = playlistBreak("-list", { repeat(4) { press("down"); settle(300) }; check(shows("1-week break")) { "in the list, after its title" } })
    /** Presses a round button by the name it's read out as. */
    private fun chooseIcon(name: String) = compose.onNode(androidx.compose.ui.test.hasClickAction() and (androidx.compose.ui.test.hasContentDescription(name) or androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription(name)))).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    /** Night Reel Complete, on its broadcast schedule for the user where it's [followed], its first title [startedDaysAgo] days ago. */
    private fun schedulePage(name: String, startedDaysAgo: Int = 1, watched: String? = null, followed: Boolean = true, own: String? = null, server: dev.raven.testing.PlaylistsServer = dev.raven.testing.PlaylistsServer(), act: (AppContainer) -> Unit) {
        lateinit var kept: AppContainer
        shoot("tv-schedule-$name", server = server.apply { if (followed) starts = startedDaysAgo }, settleMs = 2_000, setup = { c ->
            kept = c
            c.refreshCompanionForTests()
            if (own != null) c.playlists.markUpTo("reel-all", own, true)
            if (followed) c.playlists.follow("reel-all", server.thisYear)
            if (watched != null) c.playlists.markUpTo(dev.raven.core.playlists.PlaylistRuns.broadcast("reel-all"), watched, true)
        }, act = { act(kept) }) { c ->
            WithMenu(c) { dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "reel-all", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists) }
        }
    }
    /** On its broadcast schedule: titles waiting are Continue's, with how many, and joining late can start from what's on now. */
    @Test fun scheduleToCatchUpOn() = schedulePage("catch-up", startedDaysAgo = 14) {
        check(shows("Continue") && shows("3 to catch up on") && !shows("Play from the start")) { "what's waiting" }
        chooseIcon("3 to catch up on"); settle(800)
        check(shows("Coming weeks") && shows("Start from what is on now") && shows("Night Reel S1:E4")) { "the coming weeks" }
        choose("Start from what is on now")
        settleUntil("from what's on now") { shows("2 of 10 watched") && shows("Due tonight") }
    }
    /** Nothing due: when the next one is stands in Continue's place; it can still be watched ahead, and the schedule changed: at one's own pace again, from the same place. */
    @Test fun scheduleWaiting() = schedulePage("waiting", watched = "reel1") { c ->
        check(shows("Next: ") && !shows("Continue")) { "when the next is" }
        press("ok"); settle(800)
        check(shows("Watch S1:E2 now")) { "and watching ahead" }
        choose("Change the schedule"); settle(1_200)
        check(focusedHasText("Follow the broadcast schedule")) { "the choice made has focus: ${focusedNodes()}" }
        choose("Watch at your own pace"); settle(300)
        choose("Save"); settle(1_000)
        check(c.playlists.followedFrom("reel-all") == null && shows("Continue") && !shows("Next: ") && shows("1 of 10 watched")) { "their own pace, from where they were" }
    }
    /** From Schedule on a playlist's page: its dates from a year chosen, saved for the user alone. */
    @Test fun scheduleFollowed() = schedulePage("follow", followed = false) { c ->
        chooseExactly("Schedule"); settle(600)
        check(focusedHasText("Watch at your own pace")) { "as it is now: ${focusedNodes()}" }
        choose("Follow the broadcast schedule"); settle(1_500)
        check(shows("March 8")) { "its dates" }
        followedIn = c
    }.also {
        choose("Save"); settle(1_000)
        check(followedIn!!.playlists.followedFrom("reel-all") != null) { "followed" }
    }
    private var followedIn: AppContainer? = null
    /** Both ways at once: the page's switch goes between them, each with its own progress. */
    @Test fun scheduleBesideOwnPace() = schedulePage("beside", startedDaysAgo = 14, own = "reel5") {
        check(shows("Broadcast schedule") && shows("3 to catch up on") && !shows("5 of 10 watched")) { "the schedule, begun fresh" }
        choose("Broadcast schedule"); settle(1_200)
        check(shows("Your own pace") && shows("5 of 10 watched") && !shows("to catch up on")) { "the user's own pace, as it was" }
    }
    /** Starting it with something watched already: begun fresh unless that's carried over. */
    @Test fun scheduleCarriedOver() = schedulePage("carry", followed = false, own = "reel3") { c ->
        chooseExactly("Schedule"); settle(600)
        choose("Follow the broadcast schedule"); settle(1_500)
        check(shows("Begin fresh")) { "asked which" }
        choose("Carry over what has been watched"); settle(300)
        followedIn = c
    }.also {
        choose("Save"); settle(1_200)
        check(followedIn!!.playlists.followedFrom("reel-all") != null && shows("Broadcast schedule") && shows("3 of 10 watched")) { "on the schedule, from there" }
    }
    /** A group's schedule: each title can follow its broadcast schedule, from a year of the group's own. */
    @Test fun scheduleOfAGroup() = shoot("tv-schedule-group", settleMs = 1_500, server = dev.raven.testing.PlaylistsServer(), setup = { c -> c.refreshCompanionForTests() }, act = {
        choose("Night Reel Complete"); settle(600)
        choose("Follow the broadcast schedule"); settle(1_200)
        check(shows("March 8") && shows("Starts in") && shows("From 20")) { "its dates, and the line says its year" }
        check(!shows("Booth in story order")) { "only what has one" }
    }) { c ->
        WithMenu(c) { dev.raven.tv.ui.partners.GroupSetupDialog(c, dev.raven.core.partners.GroupSetup(step = dev.raven.core.partners.GroupSetup.Step.PACE)
            .toggle(MediaItem("reel-all", "Night Reel Complete", ItemKind.PLAYLIST)).toggle(MediaItem("booth-timeline", "Booth in story order", ItemKind.PLAYLIST))) {} }
    }
    /** A group's playlist both ways: the page's pill chooses between them, and each has its own progress. */
    @Test fun scheduleBesideAGroupsOwnPace() = shoot("tv-schedule-group-beside", settleMs = 2_000, server = dev.raven.testing.PlaylistsServer().apply { starts = 14; groupOnBothWays() },
        setup = { c -> c.refreshCompanionForTests(); c.refreshPartners(); c.playlists.loadSchedules() }, act = {
            listOf("Will (broadcast schedule)", "1 of 10 watched", "2 to catch up on").forEach { w -> check(shows(w)) { "on the schedule: $w" } }
            choose("Will (broadcast schedule)  ▾"); settle(600)
            check(shows("Individual")) { "the choices" }
        }) { c ->
        var on by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>("g1~reel-all~broadcast") }
        WithMenu(c) { dev.raven.tv.ui.partners.ProvideGroupMarks(c, on, onSwitch = { on = it }, onOpenGroup = { _, _ -> }) {
            dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "reel-all", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists)
        } }
    }
    private fun chooseExactly(text: String) = compose.onNode(androidx.compose.ui.test.hasTextExactly(text) and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    /** The user's own schedule and a group at once: one pill lists every way, each with its own progress. */
    @Test fun schedulePillWithAGroup() = shoot("tv-schedule-pill", settleMs = 2_000, server = dev.raven.testing.PlaylistsServer().apply { starts = 14; groupOnBothWays() },
        setup = { c -> c.refreshCompanionForTests(); c.refreshPartners(); c.playlists.markUpTo("reel-all", "reel5", true); c.playlists.follow("reel-all", dev.raven.testing.PlaylistsServer().thisYear); c.playlists.loadSchedules() }, act = {
            check(shows("Individual (broadcast schedule)") && !shows("Your own pace")) { "one pill" }
            choose("Individual (broadcast schedule)  ▾"); settle(600)
            chooseExactly("Will"); settle(1_500)
            check(shows("3 of 10 watched")) { "the group's" }
            choose("Will  ▾"); settle(600)
            chooseExactly("Individual"); settle(1_500)
            check(shows("5 of 10 watched") && !shows("to catch up on")) { "the user's own pace" }
            choose("Individual  ▾"); settle(600)
        }) { c ->
        var on by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
        WithMenu(c) { dev.raven.tv.ui.partners.ProvideGroupMarks(c, on, onSwitch = { on = it }, onOpenGroup = { _, _ -> }) {
            dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "reel-all", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists)
        } }
    }
    /** A playlist's More: a few choices, where it appears and editing one step in. */
    private fun playlistMore(name: String, server: dev.raven.testing.PlaylistsServer = dev.raven.testing.PlaylistsServer(), page: String = "reel-all", act: () -> Unit) = shoot("tv-playlist-more$name", server = server, settleMs = 2_000,
        setup = { c -> c.refreshCompanionForTests(); c.playlists.markUpTo("reel-all", "reel5", true) }, act = { chooseIcon("More"); settle(600); act() }) { c ->
        WithMenu(c) { dev.raven.tv.ui.playlist.PlaylistScreen(
            c.server, c.displaySettings, page, onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists,
            onCatchUp = { _, _ -> }, onStoryOrder = { _, _ -> },
            pinning = dev.raven.tv.ui.playlist.PlaylistPinning(onHome = true, inMenu = false, setHome = { _, _, _ -> }, setMenu = { _, _, _ -> }),
        ) }
    }
    @Test fun playlistMoreShort() = playlistMore("") {
        listOf("Play from the start", "Shuffle", "Where it appears", "Edit playlist", "Reset watched status").forEach { w -> check(shows(w)) { "has $w" } }
        listOf("Rename", "Pin to Home", "In story order", "Hide watched titles", "Carry on from").forEach { w -> check(!shows(w)) { "not $w" } }
        check(focusedHasText("Play from the start")) { "the first has focus: ${focusedNodes()}" }
    }
    /** One the plugin keeps isn't a viewer's to change; one of their own is. */
    @Test fun playlistMoreForAViewer() = playlistMore("-viewer", dev.raven.testing.PlaylistsServer().asViewer()) {
        check(shows("Reset watched status") && !shows("Edit playlist")) { "no editing" }
    }
    @Test fun playlistMoreForAViewersOwn() = playlistMore("-viewer-own", dev.raven.testing.PlaylistsServer().asViewer(), page = "rainy") {
        check(shows("Edit playlist") && !shows("Shuffle")) { "their own, whose Shuffle is on the page" }
    }
    @Test fun playlistMoreAppears() = playlistMore("-appears") {
        choose("Where it appears"); settle(600)
        check(focusedHasText("Pin to Home") && shows("Add to the menu") && !shows("Keep separate")) { "its places: ${focusedNodes()}" }
    }
    @Test fun playlistMoreEdit() = playlistMore("-edit") {
        choose("Edit playlist"); settle(600)
        check(focusedHasText("Move or remove titles") && shows("Rename") && shows("Delete playlist")) { "changing it: ${focusedNodes()}" }
    }
    /** The group's page has a title once for each way, and progress of its own in each. */
    @Test fun groupPageOfSeveralTitles() = shoot("tv-group-page-titles", settleMs = 1_500, server = dev.raven.testing.PlaylistsServer().apply { starts = 14; groupOnBothWays() },
        setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }, act = {
            compose.onAllNodes(androidx.compose.ui.test.hasScrollToKeyAction()).onFirst().performScrollToKey("titles")
            settle(300)
            listOf("Night Reel Complete", "Night Reel Complete (broadcast schedule)", "Night Reel Essentials").forEach { w ->
                check(compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(w)).fetchSemanticsNodes().isNotEmpty()) { "its title $w" }
            }
            press("down"); settle(400)
            check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription("Night Reel", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "on a title; focused: ${focusedNodes()}" }
            press("up"); settle(1_000)
            compose.onAllNodesWithText("Watch group", substring = true).onFirst().assertIsDisplayed()
        }) { c -> dev.raven.tv.ui.partners.GroupScreen(c, "g1~reel-films", null, onPlay = {}) { _, _ -> } }
    private fun groupBreak(name: String, finish: dev.raven.core.partners.GroupFinish, act: (dev.raven.testing.PlaylistsServer) -> Unit) {
        val server = dev.raven.testing.PlaylistsServer().apply { breakAfter("booth-timeline", "saga10"); groupOn("booth-timeline", listOf("saga12", "saga11", "saga10"), finish) }
        shoot("tv-playlist-group-break$name", server = server, settleMs = 2_000, setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }, act = { act(server) }) { c ->
            dev.raven.tv.ui.partners.ProvideGroupMarks(c, "g1", onSwitch = {}, onOpenGroup = { _, _ -> }) {
                dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "booth-timeline", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists)
            }
        }
    }

    /** A group's playlist: the break counts from when the last of them finished, and marked watched it's passed for all of them. */
    @Test fun playlistGroupBreak() = groupBreak("", dev.raven.core.partners.GroupFinish(System.currentTimeMillis() - 86_400_000L)) { server ->
        check(shows("Break: 6 days left")) { "from when Will finished, with nothing in the user's own record" }
        press("ok"); settle(800)
        check(shows("Next: Booth 9") && shows("Marks it for everyone in the group: you and Will")) { "says who it's for" }
        choose("Mark as watched")
        check(server.passed == listOf("g1 saga10 true")) { "for the group: ${server.passed}" }
        check(shows("Continue: Booth 9")) { "and what follows is next" }
    }

    /** Reset in a group: the user's marks there, and the break back for everyone. */
    @Test fun playlistGroupReset() = groupBreak("-reset", dev.raven.core.partners.GroupFinish(System.currentTimeMillis() - 86_400_000L)) { server ->
        press("ok"); settle(800); choose("Mark as watched")
        chooseMore(); choose("Reset watched status")
        check(shows("unwatched for you in the group")) { "says whose marks" }
        chooseExact("Reset")
        check(server.passed.last() == "g1 saga10 false") { "the break comes back: ${server.passed}" }
        check(server.marked == listOf("[g1] [saga12, saga11, saga10] unwatched")) { "their marks: ${server.marked}" }
    }
    private fun chooseMore() {
        compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and (androidx.compose.ui.test.hasContentDescription("More") or androidx.compose.ui.test.hasText("More"))).onFirst()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(800)
    }
    /** What's watched is one line: what's next is first; opened, the last one watched has focus, and closed again the line; the entry in focus marked watched goes, and focus moves to the one after it. */
    private fun playlistHideWatched(name: String, prefs: DisplayPrefs) = shoot("tv-playlist-hide-watched$name", server = dev.raven.testing.PlaylistsServer(), settleMs = 2_000, setup = { c ->
        c.displaySettings.savePrefs("user-1", prefs)
        c.playlists.markUpTo("booth-timeline", "saga11", true)
        c.playlists.stoppedOffline("booth-timeline", "saga10", 7_200_000, 7_200_000, played = true)
    }, act = {
        check(shows("3 of 8 watched") && !shows("Booth 12") && shows("Booth 9") && !shows("Play from the start")) { "watched ones folded away" }
        for (i in 0 until 4) { if (focusedHasText("Show")) break; press("down"); settle(300) }
        check(focusedHasText("3 watched")) { "the line comes first: ${focusedNodes()}" }
        press("ok"); settle(1_000)
        check(focusedHasText("Booth 10") && !focusedHasText("Continue")) { "on the last one watched: ${focusedNodes()}" }
        for (i in 0 until 4) { if (focusedHasText("Hide")) break; press("up"); settle(300) }
        check(focusedHasText("Hide")) { "back up to the line: ${focusedNodes()}" }
        press("ok"); settle(1_000)
        check(focusedHasText("Show") && !shows("Booth 10")) { "folded again: ${focusedNodes()}" }
        for (i in 0 until 6) { if (focusedHasText("Booth 9") && !focusedHasText("Continue")) break; press("down"); settle(300) }
        check(focusedHasText("Booth 9")) { "on the first entry: ${focusedNodes()}" }
        compose.onAllNodes(androidx.compose.ui.test.isFocused()).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick); settle(800)
        choose("Mark watched up to here"); settle(1_500)
        check(!shows("Booth 9") && focusedHasText("Booth 8")) { "the one after it: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "booth-timeline", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists) }
    @Test fun playlistHideWatchedClassic() = playlistHideWatched("-classic", rowsHome.copy(detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style))
    @Test fun playlistHideWatchedInALook() = playlistHideWatched("-look", rowsHome.copy(detailsStyle = dev.raven.core.details.DetailsLook.FULL_FRAME.style))

    /** More → Reset watched status asks first (Cancel focused), then the playlist starts from the beginning. */
    @Test fun playlistReset() {
        shoot("tv-playlist-reset", server = dev.raven.testing.PlaylistsServer(), settleMs = 2_000, setup = { c ->
            c.playlists.markUpTo("booth-timeline", "saga11", true)
            c.playlists.stoppedOffline("booth-timeline", "saga10", 7_200_000, 7_200_000, played = true)
        }, act = {
            check(shows("3 of 8 watched")) { "under way" }
            chooseMore(); choose("Reset watched status")
            check(shows("Reset watched status?") && focusedHasText("Cancel")) { "asks first" }
        }) { c -> dev.raven.tv.ui.playlist.PlaylistScreen(c.server, c.displaySettings, "booth-timeline", onPlayQueue = {}, onOpen = {}, onPlayFrom = { _, _ -> }, playlists = c.playlists) }
        chooseExact("Reset"); settle(800)
        check(!shows("of 8 watched") && shows("Play from the start") && !shows("Continue")) { "from the beginning" }
        check(focusedHasText("Play from the start")) { "on the first button: ${focusedNodes()}" }
    }

    /** Will isn't there yet: it says who it's waiting for, and hasn't started. */
    @Test fun playlistGroupBreakWaiting() = groupBreak("-waiting", dev.raven.core.partners.GroupFinish(null, listOf("Will"))) {
        check(shows("Break: waiting for Will")) { "who it's waiting for" }
        press("ok"); settle(800)
        check(shows("Starts when Will finishes the title before it")) { "when it starts" }
    }

    /** A break that's over: its details have something to press. */
    @Test fun playlistBreakOver() = playlistBreak("-over", {
        // With the watched titles, as it's further back than what's next.
        for (i in 0 until 4) { if (focusedHasText("Show")) break; press("down"); settle(300) }
        press("ok"); settle(1_000)
        compose.onAllNodesWithText("1-week break").onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(800)
        check(shows("Over") && shows("Close") && !shows("Mark as watched")) { "over" }
    }, over = true)

    /** On the Playlists page a playlist on a break says how long is left; OK there opens it. */
    @Test fun playlistsOnABreak() {
        val server = dev.raven.testing.PlaylistsServer().apply { breakAfter("booth-timeline", "saga10") }
        val opened = mutableListOf<String>()
        shoot("tv-playlists-break", server = server, setup = { c ->
            c.playlists.markUpTo("booth-timeline", "saga11", true)
            c.playlists.stoppedOffline("booth-timeline", "saga10", 7_200_000, 7_200_000, played = true)
        }, act = {
            check(shows("Break: 7 days left")) { "in Continue's place" }
            press("left"); settle(300); press("ok"); settle(300)
            check(opened == listOf("booth-timeline")) { "opens the playlist: $opened" }
        }) { c ->
            WithMenu(c) { dev.raven.tv.ui.library.PlaylistsLibrary(c.server, c.displaySettings, server.library, onOpen = { opened += it.id }, onPlay = {}, playlists = c.playlists, onPlayFrom = { _, _ -> }) }
        }
    }
    @Test fun playlistStacks() {
        val played = mutableListOf<String>()
        playlistStacks("page", played = played) {
            check(somethingFocused()) { "opens on a playlist" }
            check(shows("3 versions") && shows("You are watching: Sacred Timeline") && shows("3 of 8 watched")) { "the stack in front says where the user is" }
            check(!shows("Booth Saga: Release Order")) { "its versions aren't tiles of their own" }
            check(shows("3 missing") && shows("12 missing")) { "an admin sees what playlists lack, a stack by its versions" }
            // Continue is reached from the tiles, and carries on in the version being watched.
            press("left"); settle(300)
            press("ok"); settle(300)
            check(played == listOf("booth-timeline/saga9")) { "Continue carries on in the playlist: $played" }
            press("right"); settle(300)
            check(shows("You are watching: Sacred Timeline")) { "Right goes back to the tile the buttons are about" }
        }
    }
    /** The page begins with every playlist being watched, the last played first, wherever it is in the library. */
    @Test fun playlistsUnderWayRow() {
        val opened = mutableListOf<String>()
        val played = mutableListOf<String>()
        playlistStacks("under-way", played = played, opened = opened, several = true) {
            check(shows("Continue your playlists") && shows("All playlists")) { "the row, then the rest" }
            check(shows("You are watching: Sacred Timeline")) { "opens on the one played last" }
            press("right"); settle(300)
            check(shows("Rainy day")) { "then the one before it" }
            press("right"); settle(300)
            check(shows("You are watching: Release Order")) { "another version of the same series is there on its own" }
            press("ok"); settle(300)
            check(opened == listOf("booth-release")) { "OK opens that playlist: $opened" }
            press("right"); settle(500); check(shows("You are watching: Complete")) { "the row goes on past the screen's edge" }
            press("left"); press("left"); press("left"); settle(300); press("left"); settle(300); press("ok"); settle(300)
            check(played == listOf("booth-timeline/saga9")) { "Continue under the words: $played" }
            press("right"); settle(500)
        }
    }
    @Test fun playlistStackOpened() {
        val opened = mutableListOf<String>()
        playlistStacks("versions", opened = opened) {
            press("down"); settle(500); press("ok"); settle(1_000)
            check(shows("Leaves out 4 films. In the order the story happens.")) { "says how each version differs" }
            check(shows("3 of 8 watched") && shows("Not started")) { "and how far through each is" }
            press("down"); settle(300); press("ok"); settle(300)
            check(opened == listOf("booth-release")) { "OK opens a version: $opened" }
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle(1_000)
            check(shows("You are watching: Sacred Timeline") && somethingFocused()) { "Back returns to the stack's tile" }
            press("ok"); settle(1_000)
        }
    }
    @Test fun playlistStacksProgressHidden() = playlistStacks("no-progress", dev.raven.core.rows.PlaylistLibraryView(progress = dev.raven.core.rows.PlaylistProgress.NONE)) {
        check(!shows("3 of 8 watched")) { "no progress in the words" }
        press("down"); settle(500); press("ok"); settle(1_000)
        check(shows("Sacred Timeline") && !shows("3 of 8 watched") && !shows("Not started")) { "nor on the versions" }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle(1_000)
    }
    @Test fun playlistStacksGroupedAndOptions() = playlistStacks("options", dev.raven.core.rows.PlaylistLibraryView(groupByTag = true)) {
        check(shows("Long watches") && shows("3 versions")) { "the groups, and the stacks in them" }
        fun push(button: String) { compose.onAllNodesWithText(button).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(600) }
        fun windows() = compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size
        push("Groups")
        check(windows() == 2) { "the groups to go to" }
        press("down"); press("ok"); settle(1_000)
        check(windows() == 1 && shows("Halloween") && somethingFocused()) { "goes to the group" }
        push("View options")
        check(windows() == 2 && shows("Stack versions together")) { "View options" }
    }
    @Test fun steadyPageLiveTv() = steadyPage("live-tv") { c ->
        dev.raven.tv.ui.livetv.LiveTvScreen(c.server, header = { androidx.tv.material3.Text("Live TV", style = androidx.tv.material3.MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 58.dp, top = 24.dp)) }, onPlay = {})
    }
    private fun steadyTab(name: String, kind: dev.raven.core.pages.LibraryTabKind, act: () -> Unit = {}) =
        shoot("tv-steady-page-$name", settleMs = 2_000, setup = { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(rowsLibrary, dev.raven.core.pages.AppStyle.STEADY))
            c.displaySettings.saveLibraryTabs("user-1", "lib-movies", listOf(dev.raven.core.pages.LibraryTab(name, kind), dev.raven.core.pages.LibraryTab("all", dev.raven.core.pages.LibraryTabKind.ALL)))
        }, act = act) { c -> MoviesWithMenu(c) }
    @Test fun steadyPageGenres() = steadyTab("genres", dev.raven.core.pages.LibraryTabKind.GENRES)
    @Test fun steadyPageCollections() = steadyTab("collections", dev.raven.core.pages.LibraryTabKind.COLLECTIONS) { check(shows("Collections  ·  1 / 2")) { "Collections follows the libraries' Steady view" } }

    /** Customize's show-page arrangements: Cinematic and Poster and tabs put the rows under tabs, Magazine adds the numbers. */
    @Test fun showCinematic() = showLayout("tv-show-cinematic", dev.raven.core.pages.ShowLayout.CINEMATIC) { compose.onAllNodesWithText("Season 2").onFirst().assertExists() }
    @Test fun showPosterTabs() = showLayout("tv-show-poster", dev.raven.core.pages.ShowLayout.POSTER) { compose.onAllNodesWithText("Seasons").onFirst().assertExists() }
    @Test fun showMagazine() = showLayout("tv-show-magazine", dev.raven.core.pages.ShowLayout.MAGAZINE) { compose.onAllNodesWithText("Episodes").onFirst().assertExists() }
    private fun showLayout(name: String, layout: dev.raven.core.pages.ShowLayout, check: () -> Unit) {
        shoot(name, setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(showLayout = layout, detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style)) }) { c ->
            dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", null, onPlay = { _, _ -> }, onOpen = {})
        }
        check()
    }

    /** Customize's season-page arrangements: each lands on the episode Play starts, coming down into them. */
    @Test fun seasonListPreview() = seasonLayout("tv-season-list", dev.raven.core.pages.SeasonLayout.LIST)
    @Test fun seasonTimeline() = seasonLayout("tv-season-timeline", dev.raven.core.pages.SeasonLayout.TIMELINE)
    @Test fun seasonGrid() = seasonLayout("tv-season-grid", dev.raven.core.pages.SeasonLayout.GRID)
    private fun seasonLayout(name: String, layout: dev.raven.core.pages.SeasonLayout, look: Boolean = false) = shoot(name, setup = { c ->
        c.displaySettings.savePrefs("user-1", if (look) DisplayPrefs(seasonLayout = layout) else DisplayPrefs(seasonLayout = layout, detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style))
    }, act = {
        fun onFour() = focusedHasText("Episode title 4") || compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
            .any { n -> n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null }.orEmpty().any { it.contains("episode 4", ignoreCase = true) || it.contains("Episode title 4") } }
        repeat(8) { if (!onFour()) press("down") }
        check(onFour()) { "coming down should land on episode 4, Next up; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", "season-2", onPlay = { _, _ -> }, onOpen = {}) }

    /** A season's page: its facts, the special that aired before it at the top, air dates and ratings on each episode. */
    @Test fun seasonDetailsParts() {
        shoot("tv-season-parts", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style)) }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", "season-2", onPlay = { _, _ -> }, onOpen = {}) }
        compose.onAllNodesWithText("2021 · 6 episodes · 4h 30m", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("Special · The Lost Reel").onFirst().assertExists()
        compose.onAllNodesWithText("Aired", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("★", substring = true).onFirst().assertExists()
    }

    /** Spoilers hidden: an unwatched episode's line has no rating. */
    @Test fun seasonRatingsRespectSpoilers() {
        shoot("tv-season-spoilers", setup = { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(hideSpoilers = true))
        }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "series-1", "season-3", onPlay = { _, _ -> }, onOpen = {}) }
        check(compose.onAllNodesWithText("★", substring = true).fetchSemanticsNodes().isEmpty()) { "an unwatched episode's rating shows" }
        check(compose.onAllNodesWithText("Episode title", substring = true).fetchSemanticsNodes().isEmpty()) { "an unwatched episode's name shows" }
    }

    /** An episode's page: previous and next, its credits, the file, chapters and who's in it. */
    @Test fun episodeDetailsParts() {
        val opened = mutableListOf<MediaItem>()
        shoot("tv-episode-parts") { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "s1e2", null, onPlay = { _, _ -> }, onOpen = { opened += it }, onManage = {}) }
        compose.onAllNodesWithText("Directed by Ana Bell · Written by Lena Frame").onFirst().assertExists()
        compose.onAllNodesWithText("4K · HDR10 · HEVC 10-bit · 23.976 fps").onFirst().assertExists()
        compose.onAllNodesWithText("English · Dolby Digital Plus Atmos · 5.1").onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToKeyAction()).onFirst().performScrollToKey("chapters")
        compose.onAllNodesWithText("Chapters").onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToKeyAction()).onFirst().performScrollToKey("cast")
        compose.onAllNodesWithText("In this episode").onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToKeyAction()).onFirst().performScrollToKey("header")
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Next episode: S1:E3") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        check(opened.lastOrNull()?.id == "s1e3") { "next opens the next episode" }
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Previous episode: S1:E1")).onFirst().assertExists()
    }

    /**
     * A film's page, More → Customize this page: the look in focus is tried on the page beside and saved with OK, its
     * parts are in Fine-tune, Information has the parts shown; closed, the page has focus again.
     */
    @Test fun titlePageCustomize() {
        lateinit var container: AppContainer
        fun prefs() = runBlocking { container.displaySettings.prefs("user-1").first() }
        val looks = dev.raven.core.details.DetailsLook.entries
        shoot("tv-customize-film", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(DisplayPrefs(), dev.raven.core.pages.AppStyle.GLASS).copy(detailsStyle = dev.raven.core.details.DetailsLook.STEADY.style))
        }, act = {
            customizeTitle()
            wholeScreen("tv-customize-film-questions")
            press("ok"); settle(900)
            check(focusedHasText("Steady") && shows("Every film, show, season and episode page") && shows("Season pages")) { "it opens on the look in use; focused: ${focusedNodes()}" }
            line("Drenched poster", "up"); settle(1000)
            check(prefs().detailsStyle == dev.raven.core.details.DetailsLook.STEADY.style) { "trying saves nothing" }
            wholeScreen("tv-customize-film-try")
            press("back"); settle(600)
            check(focusedHasText("Layout") && focusedHasText("Steady")) { "Back leaves it as it was; focused: ${focusedNodes()}" }
            press("ok"); settle(900)
            line("Drenched poster", "up"); press("ok")
            settleUntil("the look is kept") { prefs().detailsStyle == dev.raven.core.details.DetailsLook.POSTER.style }
            settle(600)
            check(focusedHasText("Drenched poster")) { "focus stays; focused: ${focusedNodes()}" }
            line("Fine-tune"); press("ok"); settle(900)
            check(focusedHasText("Top of the page") && shows("Extras")) { "each part; focused: ${focusedNodes()}" }
            press("down"); press("ok"); settle(500)
            line("Bold"); settle(600)
            wholeScreen("tv-customize-film-fine")
            press("ok")
            settleUntil("the title's type") { prefs().detailsStyle.title == dev.raven.core.details.DetailsTitleStyle.BOLD }
            settle(600); press("back"); settle(700); press("back"); settle(700)
            check(focusedHasText("Layout") && focusedHasText("Your own")) { "a mix reads Your own; focused: ${focusedNodes()}" }
            question("Information")
            line("Minimal", "up"); press("ok")
            settleUntil("the parts are gone") { prefs().detailsOff == dev.raven.core.details.DetailsPreset.MINIMAL.off }
            settle(500)
            wholeScreen("tv-customize-film-information")
            line("Fine-tune"); press("ok"); settle(900)
            check(focusedHasText("Chapters")) { "a film's own parts first; focused: ${focusedNodes()}" }
            wholeScreen("tv-customize-film-parts")
            press("ok")
            settleUntil("chapters back") { prefs().shows(dev.raven.core.details.DetailsPart.CHAPTERS) }
            press("back"); settle(700); press("back"); settle(700)
            question("Atmosphere")
            check(focusedHasText("Theme music") && shows("Theme videos") && shows("Character art")) { "focused: ${focusedNodes()}" }
            wholeScreen("tv-customize-film-atmosphere")
            press("back"); settle(600); press("back"); settle(1500)
            check(!shows("Atmosphere") && somethingFocused()) { "closed, and the page has focus; focused: ${focusedNodes()}" }
            check(looks.size == 7) { "every look is listed: ${looks.size}" }
        }) { c -> TitlePage(c, "m1") }
    }

    /** A season's page: its own arrangement is tried beside the panel, and in Classic Fine-tune has the page's and the show's instead of a look's parts. */
    @Test fun seasonPageCustomize() {
        lateinit var container: AppContainer
        fun prefs() = runBlocking { container.displaySettings.prefs("user-1").first() }
        shoot("tv-customize-season", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style))
        }, act = {
            customizeTitle()
            press("ok"); settle(900)
            check(focusedHasText("Classic")) { "focused: ${focusedNodes()}" }
            line("Season pages"); press("ok"); settle(600)
            line("Poster and grid"); settle(1000)
            wholeScreen("tv-customize-season-try")
            press("ok")
            settleUntil("the arrangement is kept") { prefs().seasonLayout == dev.raven.core.pages.SeasonLayout.GRID }
            settle(600)
            line("Fine-tune"); press("ok"); settle(900)
            check(focusedHasText("Page arrangement") && shows("Show pages") && !shows("Extras")) { "Classic's own arrangements; focused: ${focusedNodes()}" }
            press("back"); settle(500); press("back"); settle(500)
            question("Information")
            line("Fine-tune"); press("ok"); settle(900)
            check(focusedHasText("Season facts")) { "a season's own parts first; focused: ${focusedNodes()}" }
            repeat(3) { press("back"); settle(700) }
            settle(1000)
            check(!shows("Information") && somethingFocused()) { "focused: ${focusedNodes()}" }
        }) { c -> TitlePage(c, "series-1", "season-2") }
    }

    /** Asked for from Settings: the panel opens on the page once it shows, straight at what was asked for. */
    @Test fun customizeAskedForElsewhere() {
        val door = dev.raven.tv.ui.pages.CustomizeDoor()
        fun ask(place: dev.raven.core.settings.SettingsPlace) = dev.raven.tv.ui.pages.CustomizeDoor.leadsTo(place)!!.let { door.ask(it.first, it.second) }
        shoot("tv-customize-asked", setup = { c -> c.displaySettings.savePrefs("user-1", rowsHome) }, act = {
            settle(2000)
            ask(dev.raven.core.settings.SettingsPlace.CUSTOMIZE_LAYOUT_FINE)
            settleUntil("Layout's Fine-tune opens") { shows("Fine-tune: Layout") }
            settle(900)
            check(focusedHasText("Caption corner")) { "focused: ${focusedNodes()}" }
            line("Library list layout")
            repeat(3) { press("back"); settle(700) }
            check(!shows("Atmosphere") && somethingFocused()) { "closed; focused: ${focusedNodes()}" }
            // For another page: this one leaves it alone.
            ask(dev.raven.core.settings.SettingsPlace.CUSTOMIZE_TITLES); settle(2500)
            check(!shows("Season pages")) { "it waits for a title's page" }
            check(door.take(PageKeys.DETAILS) != null && door.take(PageKeys.DETAILS) == null) { "which takes it, once" }
        }) { c -> androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.pages.LocalCustomizeDoor provides door) { WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } } }
    }

    /**
     * Help me choose: a question at a time with pictures of Home, nothing saved until Use this look; the rows aren't
     * asked about where one title fills the screen; Back goes a question back; the result shows on the page itself.
     */
    @Test fun customizeGuide() {
        lateinit var container: AppContainer
        fun prefs() = runBlocking { container.displaySettings.prefs("user-1").first() }
        fun rowLooks() = runBlocking { container.displaySettings.rowLooks("user-1").first() }
        shoot("tv-guide-closed", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(DisplayPrefs(), dev.raven.core.pages.AppStyle.GLASS))
            c.displaySettings.save("user-1", dev.raven.core.rows.MediaRow("home/next_up", dev.raven.core.words.Words.plain("Next up"), emptyList(), dev.raven.core.rows.RowDisplay()), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.FILM_STRIP))
        }, act = {
            settle(800)
            openCustomize()
            val start = prefs()
            line("Help me choose"); press("ok"); settle(1500)
            check(shows("Which look do you like?") && shows("Question 1 of 4") && focusedSays("Glass.")) { "it opens on the style in use, with no question about rows; focused: ${focusedNodes()}" }
            wholeScreen("tv-guide-style")
            // More styles come into the same line, focus on the first added.
            press("down"); check(focusedHasText("More styles")) { "Glass is a picture: nothing else to keep; focused: ${focusedNodes()}" }
            press("ok"); settle(1500)
            check(focusedSays("Marquee.") || focusedSays("Editorial.")) { "focused: ${focusedNodes()}" }
            wholeScreen("tv-guide-style-more")
            press("ok"); settle(1500)
            check(shows("How should pages be laid out?") && prefs() == start) { "on to the layout, nothing saved" }
            press("back"); settle(1200)
            check(shows("Which look do you like?") && focusedSays("Editorial.")) { "Back is a question back, on the answer given; focused: ${focusedNodes()}" }
            press("ok"); settle(1500)
            wholeScreen("tv-guide-layout")
            press("right"); settle(400)
            check(focusedSays("Stacked rows.")) { "focused: ${focusedNodes()}" }
            press("ok"); settle(1500)
            check(shows("What should rows look like?") && shows("Question 3 of 5")) { "a layout with cards asks about them" }
            wholeScreen("tv-guide-rows")
            press("right"); settle(300); press("ok"); settle(1500)
            check(shows("How much should be written")) { "then the information" }
            wholeScreen("tv-guide-information")
            press("ok"); settle(1500)
            wholeScreen("tv-guide-atmosphere")
            press("right"); settle(300); press("ok"); settle(2000)
            check(focusedHasText("Use this look") && shows("Editorial") && shows("Artwork with logos") && prefs() == start) { "the result, on Use this look, still unsaved; focused: ${focusedNodes()}" }
            wholeScreen("tv-guide-result")
            // A line opens its question again, and comes back here.
            line("Information", "up"); press("ok"); settle(1500)
            check(shows("How much should be written")) { "the question again" }
            press("right"); settle(300); press("ok"); settle(2000)
            check(focusedHasText("Use this look")) { "back to the result; focused: ${focusedNodes()}" }
            press("ok"); settle(800)
            wholeScreen("tv-guide-everywhere")
            check(shows("Use this look on these too?") && shows("1 row") && focusedHasText("Use this look everywhere")) { "the row with its own look is asked about; focused: ${focusedNodes()}" }
            press("ok")
            settleUntil("all saved") { prefs().style == dev.raven.core.pages.AppStyle.EDITORIAL && rowLooks().isEmpty() }
            val now = prefs()
            check(dev.raven.core.rows.RowPick.matching(now.rowLook!!) == dev.raven.core.rows.RowPick.ARTWORK_LOGOS && now.pageBackdrops[PageKeys.EVERY] != null) { "$now" }
            check(dev.raven.core.pages.PageLooks.defaults(now, PageKeys.HOME).shape == dev.raven.core.pages.LayoutPreset.STACKED.look) { "the layout chosen, not the style's" }
            settle(1500)
            check(focusedHasText("Help me choose") && shows("Every page")) { "back at the five questions; focused: ${focusedNodes()}" }
            press("back"); settle(1500)
            check(!shows("Atmosphere") && somethingFocused()) { "closed, the page has focus; focused: ${focusedNodes()}" }
        }) { c -> WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } }
    }

    /** Leaving it changes nothing: Back on the first question, or Leave things as they were after Finish now. */
    @Test fun customizeGuideLeave() {
        lateinit var container: AppContainer
        fun prefs() = runBlocking { container.displaySettings.prefs("user-1").first() }
        val door = dev.raven.tv.ui.pages.CustomizeDoor()
        shoot("tv-guide-left", setup = { c ->
            container = c
            c.displaySettings.savePrefs("user-1", DisplayPrefs(style = dev.raven.core.pages.AppStyle.PAPER, tvArrangement = dev.raven.core.pages.PageArrangement.STACKED, overview = false))
        }, act = {
            settle(2000)
            val start = prefs()
            dev.raven.tv.ui.pages.CustomizeDoor.leadsTo(dev.raven.core.settings.SettingsPlace.CUSTOMIZE_GUIDE)!!.let { door.ask(it.first, it.second) }
            settleUntil("Settings search opens it") { shows("Which look do you like?") }
            settle(1200)
            press("down")
            check(focusedHasText("Keep Paper")) { "Paper isn't one of the first pictures; focused: ${focusedNodes()}" }
            press("ok"); settle(1200)
            press("down")
            check(focusedHasText("Keep your own choices")) { "a layout with no name; focused: ${focusedNodes()}" }
            press("back"); settle(1200); press("back"); settle(1200)
            check(focusedHasText("Help me choose")) { "out at the first question, on its line; focused: ${focusedNodes()}" }
            press("ok"); settle(1200)
            press("right"); settle(300); press("ok"); settle(1200)
            press("down"); settle(200)
            repeat(4) { if (!focusedHasText("Finish now")) { press("right"); settle(150) } }
            press("ok"); settle(2000)
            check(focusedHasText("Use this look")) { "focused: ${focusedNodes()}" }
            press("down"); press("ok"); settle(1500)
            check(focusedHasText("Help me choose") && prefs() == start) { "nothing changed; focused: ${focusedNodes()}" }
        }) { c -> androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.pages.LocalCustomizeDoor provides door) { WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) } } }
    }

    /** Every setting Settings search finds in Customize on the TV leads somewhere there. */
    @Test fun searchLeadsIntoCustomize() {
        dev.raven.core.settings.SettingsPlace.entries.filter { it.name.startsWith("CUSTOMIZE") }.forEach {
            check(dev.raven.tv.ui.pages.CustomizeDoor.leadsTo(it) != null) { "$it leads nowhere" }
        }
    }

    /** An episode's More: Go to show and Go to season first. */
    @Test fun episodeMoreGoesToItsShow() {
        val opened = mutableListOf<MediaItem>()
        shoot("tv-episode-more", act = {
            compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("More")), useUnmergedTree = true)
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "s1e2", null, onPlay = { _, _ -> }, onOpen = { opened += it }, onManage = {}) }
        compose.onAllNodesWithText("Go to season").onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.hasText("Go to show") and androidx.compose.ui.test.hasClickAction()).onFirst()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.waitForIdle()
        check(opened.lastOrNull()?.id == "series-1") { "Go to show opens the show" }
    }

    /** Choices open as a panel down the right edge, the page still in view beside it. */
    @Test fun sidePanel() {
        shoot("tv-panel-page", act = {
            compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("More")), useUnmergedTree = true)
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "s1e2", null, onPlay = { _, _ -> }, onOpen = {}, onManage = {}) }
        compose.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().captureRoboImage("build/outputs/roborazzi/tv-panel.png")
    }

    /** The side panel in a theme's edge: Velvet's double line, Poster board's thick outline and square corners. */
    private fun themedSidePanel(theme: dev.raven.core.look.AppTheme) {
        val name = "tv-panel-${theme.name.lowercase()}"
        shoot("$name-page", { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = theme)) }, act = {
            compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("More")), useUnmergedTree = true)
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        }) { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "s1e2", null, onPlay = { _, _ -> }, onOpen = {}, onManage = {}) }
        compose.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test fun sidePanelVelvet() = themedSidePanel(dev.raven.core.look.AppTheme.VELVET)
    @Test fun sidePanelPosterBoard() = themedSidePanel(dev.raven.core.look.AppTheme.POSTER_BOARD)

    /** The details page's More panel: everything the action row leaves out. */
    @Test fun detailsMore() {
        shoot("tv-details-actions", act = {
            compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("More")), useUnmergedTree = true)
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        }) { c ->
            dev.raven.tv.ui.details.DetailsScreen(c.server, "m1", null, onPlay = { _, _ -> }, onOpen = {}, onManage = {})
        }
        compose.onAllNodesWithText("How it plays").onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().captureRoboImage("build/outputs/roborazzi/tv-details-more.png")
    }

    /** More offers Customize with the look in use; not in Easy mode, whose pages have fewer choices. */
    @Test fun detailsMoreEasyMode() = shoot("tv-details-more-easy", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs().withEasyMode(true)) }, act = {
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("More")), useUnmergedTree = true)
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(500)
        check(shows("How it plays") && !shows("Customize this page")) { "no Customize in Easy mode" }
    }) { c -> TitlePage(c, "m1") }

    /**
     * A part watched in a watch group (the page's pill on Group): "What it starts with" has a Chat button reading On
     * (the user's setting); its Chat choice lists Off, On and that group's older thread to replay
     * (with its heart) and New thread, open to anyone in the group; picking a replay shows on the
     * line, and Play hands it to that playback only.
     */
    @Test fun detailsChatChoice() {
        shoot("tv-details-chat-line", setup = { c ->
            (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads")
            c.refreshCompanionForTests()
        }, act = {
            settle(600)
            // The details look's Chat button (Chat over On) opens its choices at once.
            check(compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Chat") and androidx.compose.ui.test.hasText("On")).fetchSemanticsNodes().isNotEmpty()) { "Chat starts On (the user's setting)" }
            chooseExact("Chat")
            settle(600)
            check(textMatches(Regex("\\d{4}/\\d{2}/\\d{2}"))) { "the older thread to replay, by its day" }
            check(compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Favorite")).fetchSemanticsNodes().isNotEmpty()) { "with its heart" }
            check(compose.onAllNodes(androidx.compose.ui.test.hasText("New thread")).fetchSemanticsNodes().isNotEmpty()) { "anyone in the group can start a new one" }
            compose.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().captureRoboImage("build/outputs/roborazzi/tv-details-chat-choice.png")
            choose("/")
            check(compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Chat") and androidx.compose.ui.test.hasText("Replay", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "the Chat button says what replays" }
        }) { c ->
            dev.raven.tv.ui.details.DetailsScreen(c.server, "s1e2", null, onPlay = { _, _ -> }, onOpen = {}, chat = c.detailsChat("g1"))
        }
        check(dev.raven.android.playback.ChatChoices.chosen("s1e2") is dev.raven.core.companion.ChatPick.Replay)
        dev.raven.android.playback.ChatChoices.arm("s1e2")
        check(dev.raven.android.playback.ChatChoices.take("s1e2") is dev.raven.core.companion.ChatPick.Replay)
    }

    /**
     * Individual chat (`solothreads`): the Chat choice lists the user's own Individual chats under the
     * check ("Now: …" first, an older one "Shared with Will") and Will's chat shared with them to
     * replay; ▶ from one of the user's own reaches its choices, and Share… lists their groups and
     * people as switches (on, and not changeable, where it's shared already).
     */
    @Test fun detailsIndividualChats() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("tv-details-individual-chats", setup = { c ->
            fake = c.server as dev.raven.testing.FakeServer
            fake.companionFeatures += listOf("notes", "threads", "solothreads")
            c.refreshCompanionForTests()
        }, act = {
            settle(600)
            // The details look's Chat button (Chat over On) opens its choices at once.
            check(compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Chat") and androidx.compose.ui.test.hasText("On")).fetchSemanticsNodes().isNotEmpty()) { "Chat starts On (the user's setting)" }
            chooseExact("Chat")
            settle(600)
            check(compose.onAllNodes(androidx.compose.ui.test.hasText("Individual")).fetchSemanticsNodes().isNotEmpty()) { "the user's own, under the check" }
            check(compose.onAllNodes(androidx.compose.ui.test.hasText("Now · ", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "the current one" }
            check(compose.onAllNodes(androidx.compose.ui.test.hasText("Shared with Will", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "an older one, shared" }
            compose.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().captureRoboImage("build/outputs/roborazzi/tv-details-individual-chat-list.png")
            // Further down the list: Will's, shared with the user.
            compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog()))
                .performScrollToNode(androidx.compose.ui.test.hasText("Will · ", substring = true))
            settle(300)
            check(compose.onAllNodes(androidx.compose.ui.test.hasText("Will · ", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "Will's, shared with the user, under Shared" }
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Chat choices"))[1].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settle(600)
            check(focusedHasText("Share…")) { "the choices open on Share…; focused: ${focusedNodes()}" }
            check(compose.onAllNodes(androidx.compose.ui.test.hasText("Stop sharing")).fetchSemanticsNodes().isNotEmpty()) { "shared: Stop sharing" }
            press("ok")
            settle(600)
            check(compose.onAllNodes(androidx.compose.ui.test.hasText("Tommy")).fetchSemanticsNodes().isNotEmpty()) { "people the user can see" }
            compose.onAllNodes(androidx.compose.ui.test.isDialog()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/tv-details-individual-chat-share.png")
            chooseExact("Tommy")
            chooseExact("Share")
        }) { c ->
            dev.raven.tv.ui.details.DetailsScreen(c.server, "s1e2", null, onPlay = { _, _ -> }, onOpen = {}, chat = c.detailsChat(null))
        }
        check(fake.soloShares["solo-old"].orEmpty().any { it.userId == "user-5" }) { "shared with Tommy: ${fake.soloShares}" }
        dev.raven.android.playback.ChatChoices.choose("s1e2", dev.raven.core.companion.ChatPick.On)
    }

    @Test fun album() = shoot("tv-album") { c -> dev.raven.tv.ui.details.DetailsScreen(c.server, "al1", null, onPlay = { _, _ -> }, onOpen = {}) }

    @Test fun liveTv() = shoot("tv-live-tv") { c ->
        dev.raven.tv.ui.livetv.LiveTvScreen(c.server, header = { androidx.tv.material3.Text("Live TV", style = androidx.tv.material3.MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 58.dp, top = 24.dp)) }, onPlay = {})
    }

    /** One of the decorative row styles, on its own, with the first item focused. */
    private fun artRow(name: String, draw: @Composable (dev.raven.core.rows.MediaRow, dev.raven.core.MediaServer, dev.raven.tv.ui.rows.RowActions) -> Unit) = shoot(name) { c ->
        val rows = androidx.compose.runtime.produceState<List<dev.raven.core.rows.MediaRow>>(emptyList()) { value = c.server.homeRows() }.value
        val row = rows.firstOrNull { it.key == "home/latest/lib-movies" } ?: return@shoot
        val actions = androidx.compose.runtime.remember { dev.raven.tv.ui.rows.RowActions({}, {}, {}, {}) }
        val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.foundation.layout.Box(Modifier.padding(top = 48.dp).focusRequester(focus).focusGroup()) { draw(row, c.server, actions) }
        androidx.compose.runtime.LaunchedEffect(row) { runCatching { focus.requestFocus() } }
    }

    @Test fun filmStripRow() = artRow("tv-row-film-strip") { r, s, a -> dev.raven.tv.ui.rows.FilmStripRow(r, s, a) }
    @Test fun lightningRow() = artRow("tv-row-lightning") { r, s, a -> dev.raven.tv.ui.rows.LightningRow(r, s, a) }
    /** Long names wrap onto a second line with room between the lines, never one line over the other. */
    @Test fun lightningRowLongTitles() = artRow("tv-row-lightning-long") { r, s, a ->
        val long = listOf("Dexter: Resurrection", "The Pendragon Cycle", "A Very Long Title for the Second Line")
        dev.raven.tv.ui.rows.LightningRow(r.copy(items = r.items.mapIndexed { i, it -> it.copy(name = long[i % long.size]) }), s, a)
    }
    /** Cressida's designs in a row's settings: a few as chips, More designs adding the rest with the first of them focused. */
    @Test fun rowSettingsInkMore() = shoot("tv-row-settings-ink", act = {
        repeat(12) { if (!focusedHasText("Ivy")) press("down") }
        check(focusedHasText("Ivy")) { "the designs are chips; focused: ${focusedNodes()}" }
        repeat(4) { if (!focusedHasText("Songbird") && !focusedHasText("More designs")) press("down") }
        repeat(4) { if (!focusedHasText("More designs")) press("right") }
        check(focusedHasText("More designs")) { "focused: ${focusedNodes()}" }
        press("ok")
        settle(400)
        check(focusedHasText("Tribal")) { "the first design added has focus; focused: ${focusedNodes()}" }
    }) { c ->
        val row = androidx.compose.runtime.produceState<List<dev.raven.core.rows.MediaRow>>(emptyList()) { value = c.server.homeRows() }.value.firstOrNull() ?: return@shoot
        var display by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(dev.raven.core.rows.RowDisplay(style = dev.raven.core.rows.RowStyle.CRESSIDA)) }
        val first = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.foundation.layout.Box(Modifier.padding(48.dp).width(420.dp)) {
            androidx.compose.foundation.lazy.LazyColumn { rowLookItems(row, display, { display = it }, first) }
        }
        androidx.compose.runtime.LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos {}; runCatching { first.requestFocus() } }
    }

    @Test fun cressidaRow() = artRow("tv-row-cressida") { r, s, a -> dev.raven.tv.ui.rows.CressidaRow(r, s, a) }

    @Test fun cressidaDragonRow() = shoot("tv-row-cressida-dragon") { c ->
        val rows = androidx.compose.runtime.produceState<List<dev.raven.core.rows.MediaRow>>(emptyList()) { value = c.server.homeRows() }.value
        val row = rows.firstOrNull { it.key == "home/latest/lib-movies" } ?: return@shoot
        androidx.compose.foundation.layout.Box(Modifier.padding(top = 48.dp)) {
            dev.raven.tv.ui.rows.CressidaRow(row, c.server, dev.raven.tv.ui.rows.RowActions({}, {}, {}, {}), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.CRESSIDA, ink = dev.raven.core.rows.CressidaInk.DRAGON))
        }
    }

    @Test fun manageItem() = shoot("tv-manage-item") { c -> dev.raven.tv.ui.admin.ManageItemScreen(c.server, "m1") }

    /** Manage → Details with the Raven Metadata DB plugin: values that are the database's marked with their source, others with the database's and Use. */
    @Test fun manageItemDatabase() = shoot("tv-manage-item-database", setup = { c -> (c.server as FakeServer).metadataDbMatched = true }, act = {
        compose.onAllNodesWithText("From Raven Metadata DB: Wikidata").onFirst().assertExists()
        compose.onAllNodesWithText("Raven Metadata DB has: Raven").onFirst().assertExists()
        compose.onNodeWithText("Raven Metadata DB has: Japanese").assertExists()
    }) { c -> dev.raven.tv.ui.admin.ManageItemScreen(c.server, "m1") }

    /** A show's Manage → Details: when it ended, its status and the order its episodes are numbered in. */
    @Test fun manageItemShow() = shoot("tv-manage-item-show", act = {
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText("Episode order"))
        compose.onNodeWithText("Aired").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(400)
        compose.onNodeWithText("Absolute").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(400)
        compose.onNodeWithText("Absolute").assertExists()
        compose.onAllNodesWithText("Critics").onFirst().assertExists()
        // A new order replaces hand edits, so it asks.
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText("Save changes"))
        compose.onNodeWithText("Save changes").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(500)
        compose.onNodeWithText("Change the episode order?").assertExists()
    }) { c -> dev.raven.tv.ui.admin.ManageItemScreen(c.server, "series-1") }

    /** The Episode order list with the Raven Metadata DB: the show's versions with their episodes per season. */
    @Test fun manageItemVersions() = shoot("tv-manage-item-versions", setup = { c -> (c.server as FakeServer).let { it.metadataDbMatched = true; it.episodeVersions = it.recutVersions } }, act = {
        fun press(text: String) { compose.onNodeWithText(text).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(500) }
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText("Episode order"))
        press("Aired")
        compose.onNodeWithText("Episodes per season: 13, 9, 8, 8, 10").assertExists()
        press("Netflix version (re-cut)")
        press("Netflix version (re-cut)") // opens again, at the one chosen
        compose.onNodeWithText("Episodes per season: 9, 6, 8, 8, 10").assertExists()
    }) { c -> dev.raven.tv.ui.admin.ManageItemScreen(c.server, "series-1") }

    /** Manage → Details → Original language: the server's languages to choose from. */
    @Test fun manageItemLanguage() = shoot("tv-manage-item-language", act = {
        compose.onNodeWithText("Not set").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(400)
        compose.onNodeWithText("Japanese").assertExists()
    }) { c -> dev.raven.tv.ui.admin.ManageItemScreen(c.server, "m1") }

    /** A library's metadata settings: how often it refreshes, from its line. */
    @Test fun libraryRefresh() = shoot("tv-library-refresh", act = {
        settle(500)
        compose.onAllNodesWithText("Movies").onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(800)
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onLast().performScrollToNode(androidx.compose.ui.test.hasText("Refresh automatically"))
        pressLine("Refresh automatically")
    }) { c -> dev.raven.tv.ui.admin.ServerAdminScreen(c.server, startTab = 4) }

    @Test fun serverAdmin() = shoot("tv-server-admin") { c -> dev.raven.tv.ui.admin.ServerAdminScreen(c.server) }

    /** Manage → Refresh for an admin with the Companion's credits report: the Credits check in a few words (Copy is on the phone). */
    @Test fun manageCreditsCheck() = shoot("tv-manage-credits-check", act = {
        compose.onAllNodesWithText("Refresh").onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(300)
        compose.waitForIdle()
        compose.onAllNodesWithText("Credits check").onFirst().performScrollTo()
        compose.onAllNodesWithText("Credits check").onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(500)
        compose.waitForIdle()
        compose.onAllNodesWithText("Credits start at 1:50:00.", substring = true).onFirst().performScrollTo()
        compose.onAllNodesWithText("Credits start at 1:50:00.", substring = true).onFirst().assertExists()
    }) { c -> dev.raven.tv.ui.admin.ManageItemScreen(c.server, "m1", creditsCheck = true) }

    /** Signs the test account in as a metadata editor (Companion feature `metadata`) in the Movies library. */
    private suspend fun asEditor(c: AppContainer) {
        (c.server as dev.raven.testing.FakeServer).signInAsEditor()
        c.refreshCompanionForTests()
        c.refreshAccount()
    }

    /** A metadata editor's More on a film in their library: Manage is there (and not on a show outside it). */
    @Test fun editorDetailsMore() {
        var canManageShow = true
        shoot("tv-editor-details", setup = { c -> asEditor(c); canManageShow = c.canManageMetadata("s1e2") }, act = {
            compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("More")), useUnmergedTree = true)
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        }) { c ->
            val canManage = androidx.compose.runtime.produceState(false) { value = c.canManageMetadata("m1") }.value
            DetailsScreen(c.server, "m1", null, onPlay = { _, _ -> }, onOpen = {}, onManage = if (canManage) { _ -> } else null)
        }
        compose.onAllNodesWithText("Manage").onFirst().assertExists()
        check(!canManageShow) { "an episode outside the editor's libraries offered Manage" }
        compose.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().captureRoboImage("build/outputs/roborazzi/tv-editor-details-more.png")
    }

    /** An editor's Manage: the same tabs with the note that admins see their changes; a refused save says why. */
    @Test fun editorManageRefused() = shoot("tv-editor-manage-refused", setup = { c ->
        asEditor(c)
        (c.server as dev.raven.testing.FakeServer).metadataRefusal = "You cannot edit this title"
    }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Save changes"))
        compose.onAllNodesWithText("Save changes").onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(500)
        compose.waitForIdle()
        compose.onAllNodesWithText("Could not save: You cannot edit this title").onFirst().assertExists()
    }) { c -> dev.raven.tv.ui.admin.ManageItemScreen(c.server, "m1", asEditor = true) }

    /** Users with the Companion's metadata editors: Sam's "Metadata editor" switch and the libraries it covers. */
    @Test fun serverAdminEditors() = shoot("tv-server-admin-editors", setup = { c -> c.refreshCompanionForTests() }, act = {
        compose.onAllNodesWithText("Sam").onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(500)
        compose.waitForIdle()
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction())[1].performScrollToNode(androidx.compose.ui.test.hasText("Libraries they may edit"))
        compose.onAllNodesWithText("Metadata editor").onFirst().assertExists()
        pressLine("Libraries they may edit")
        check(shows("All libraries") && shows("Done")) { "its choices; focused: ${focusedNodes()}" }
        press("ok"); settle(800)
        check(shows("Done")) { "stays open as it saves; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.admin.ServerAdminScreen(c.server, metadataEditors = true, startTab = 3) }

    /** Manage server → Metadata edits: newest first, Undo where it can be undone, asked first. */
    @Test fun metadataEdits() {
        shoot("tv-metadata-edits") { c -> dev.raven.tv.ui.admin.ServerAdminScreen(c.server, metadataEditors = true, startTab = 5) }
        compose.onAllNodesWithText("Undo").assertCountEquals(2)
        compose.onAllNodesWithText("Raven · Details").onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(500)
        compose.waitForIdle()
        compose.onAllNodesWithText("Undo this change?").onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().captureRoboImage("build/outputs/roborazzi/tv-metadata-undo.png")
    }

    @Test fun seriesNoRatings() = shoot("tv-series-trimmed", { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(communityRating = false, overview = false, officialRating = false))
    }) { c -> DetailsScreen(c.server, "series-1", null, onPlay = { _, _ -> }, onOpen = {}) }

    @Test fun backupPrompt() = shoot("tv-backup-prompt", act = { focusOn(dev.raven.testing.SampleBackups.list.first().deviceName) }) { c ->
        dev.raven.tv.ui.settings.RestoreChooser("Set this TV up like…", null,
            dev.raven.testing.SampleBackups.list, c.backups, "Not now", {}, {})
    }

    @Test fun backupDifferences() = shoot("tv-backup-differences", act = { focusOn("Apply") }) { dev.raven.tv.ui.settings.DifferencesDialog(dev.raven.testing.SampleBackups.preview, {}, {}) }

    /** Another home's TV and sound system come only once "Same TV and sound system" is turned on, just above Apply. */
    @Test fun backupSameRoom() {
        var applied: dev.raven.android.backup.RestorePreview? = null
        val sample = dev.raven.testing.SampleBackups.preview
        shoot("tv-backup-same-room", act = {
            focusOn("Apply")
            check(!shows("Speakers on DENON-AVR")) { "the other TV's speakers aren't brought" }
            press("up")
            check(focusedHasText("Same TV and sound system")) { "the choice is above Apply; focused: ${focusedNodes()}" }
            press("ok")
            settle(400)
            press("down")
            check(focusedHasText("Apply ${sample.withRoom!!.differences.size} changes")) { "the count follows; focused: ${focusedNodes()}" }
            press("ok")
            check(applied == sample.withRoom) { "what was chosen is applied" }
        }) { dev.raven.tv.ui.settings.DifferencesDialog(sample, { applied = it }, {}) }
    }

    /** The same through the backups themselves: this device's own backup asks nothing, another home's keeps this one's TV. */
    @Test fun backupFromAnotherHome() = shoot("tv-backup-another-home", act = {}) { c ->
        val lines = androidx.compose.runtime.produceState<String?>(null) {
            c.playbackSettings.update { it.copy(tvBrand = "Sony", nightMode = false) }
            val mine = dev.raven.core.backup.DeviceBackups.json.decodeFromString(dev.raven.core.backup.DeviceBackup.serializer(), c.backups.exportFile().decodeToString())
            fun file(b: dev.raven.core.backup.DeviceBackup) = dev.raven.core.backup.DeviceBackups.json.encodeToString(dev.raven.core.backup.DeviceBackup.serializer(), b).encodeToByteArray()
            val theirs = mine.settings.copy(playback = mine.settings.playback.copy(tvBrand = "LG", nightMode = true))
            val own = c.backups.previewFile(file(mine.copy(settings = theirs)))!!
            check(own.withRoom == null && own.next.playback.tvBrand == "LG") { "its own backup brings everything: $own" }
            val other = c.backups.previewFile(file(mine.copy(deviceId = "another-stick", settings = theirs)))!!
            check(other.next.playback.tvBrand == "Sony" && other.next.playback.nightMode) { "the same model elsewhere: $other" }
            check(other.withRoom?.next?.playback?.tvBrand == "LG") { "offered as a choice" }
            value = "checked"
        }.value
        androidx.tv.material3.Text(lines ?: "…")
    }

    @Test fun displayProfiles() = shoot("tv-display-profiles", { c ->
        c.displaySettings.useProfile("user-1", "tv")
        c.displaySettings.createProfile("user-1", "Bedroom TV", from = "tv")
        c.displaySettings.createProfile("user-1", "Living room", from = "tv")
    }) { c -> dev.raven.tv.ui.settings.DisplayProfilesScreen(c) }

    @Test fun dialImportDifferences() = shoot("tv-dial-import") {
        dev.raven.tv.ui.settings.DifferencesPanel(
            "From Living room",
            listOf(
                dev.raven.core.backup.Difference(Words.plain("Radial menu"), Words.plain("Ring 1, up"), Words.plain("Home"), Words.plain("Search")),
                dev.raven.core.backup.Difference(Words.plain("Radial menu"), Words.plain("Ring 1, right"), Words.plain("Search"), Words.plain("Movies")),
                dev.raven.core.backup.Difference(Words.plain("Radial menu"), Words.plain("Ring 2, up"), Words.plain("Empty"), Words.plain("Live TV")),
            ),
            {}, {},
        )
    }

    @Test fun cressidaWesternDragonRow() = shoot("tv-row-cressida-western-dragon") { c ->
        val rows = androidx.compose.runtime.produceState<List<dev.raven.core.rows.MediaRow>>(emptyList()) { value = c.server.homeRows() }.value
        val row = rows.firstOrNull { it.key.startsWith("home/latest/") } ?: return@shoot
        androidx.compose.foundation.layout.Box(Modifier.padding(top = 48.dp)) {
            dev.raven.tv.ui.rows.CressidaRow(row, c.server, dev.raven.tv.ui.rows.RowActions({}, {}, {}, {}), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.CRESSIDA, ink = dev.raven.core.rows.CressidaInk.WESTERN_DRAGON))
        }
    }

    @Test fun cressidaPhoenixRow() = shoot("tv-row-cressida-phoenix") { c ->
        val rows = androidx.compose.runtime.produceState<List<dev.raven.core.rows.MediaRow>>(emptyList()) { value = c.server.homeRows() }.value
        val row = rows.firstOrNull { it.key.startsWith("home/latest/") } ?: return@shoot
        androidx.compose.foundation.layout.Box(Modifier.padding(top = 48.dp)) {
            dev.raven.tv.ui.rows.CressidaRow(row, c.server, dev.raven.tv.ui.rows.RowActions({}, {}, {}, {}), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.CRESSIDA, ink = dev.raven.core.rows.CressidaInk.PHOENIX))
        }
    }

    @Test fun addToLists() = shoot("tv-add-to-lists") { c ->
        dev.raven.tv.ui.lists.AddToListDialog(c.server, dev.raven.core.model.MediaItem("m1", "Raven", dev.raven.core.model.ItemKind.MOVIE), canCollect = true) {}
    }

    @Test fun speedCheck() = shoot("tv-speed-check") { c -> dev.raven.tv.ui.settings.SpeedCheckScreen(c, startNow = true) }

    /** Restore my marks with the remote: a second OK never restores, and a restore left alone is followed to its end. */
    @Test fun restoreMarks() {
        lateinit var c: AppContainer
        lateinit var server: dev.raven.testing.FakeServer
        shoot("tv-restore-marks", setup = {
            c = it
            server = it.server as dev.raven.testing.FakeServer
            server.marks = dev.raven.core.diagnostics.MarksCopies(listOf(
                dev.raven.core.diagnostics.MarksCopy("2", 1_798_600_000_000, true, 1_640, 3, 31),
                dev.raven.core.diagnostics.MarksCopy("1", 1_798_510_000_000, false, 1_204, 12, 30),
            ))
            server.marksWork = { job ->
                if (job.stage == dev.raven.core.diagnostics.MarksJob.Stage.LOOKING) job.copy(stage = dev.raven.core.diagnostics.MarksJob.Stage.READY, total = 440, changes = dev.raven.core.diagnostics.MarksChanges(watched = 2, unwatched = 436, resume = 2, played = 3))
                else job.copy(total = 440, done = 12)
            }
        }, act = {
            check(focusedHasText("1640 watched · 3 part-way · 31 favorites")) { "the newest copy has focus" }
            press("down", "ok")
            compose.onNodeWithText("Marked unwatched again: 436").assertExists()
            check(focusedHasText("Cancel")) { "the panel opens on Cancel" }
            press("ok")
            check(server.marks.job?.stage == dev.raven.core.diagnostics.MarksJob.Stage.READY) { "nothing restored" }
            check(focusedHasText("1204 watched · 12 part-way · 30 favorites")) { "back on the copy it was opened from; focused: ${focusedNodes()}" }
            press("ok")
            check(server.marks.job?.copyId == "1")
        }) { dev.raven.tv.ui.settings.RestoreMarksScreen(it) }
        press("right", "ok")
        compose.onNodeWithText("Restoring 12 of 440…").assertExists()
        check(focusedHasText("Close")) { "the same button keeps focus" }
        press("ok")
        compose.onNodeWithText("Restoring 12 of 440…").assertDoesNotExist()
        server.marks = server.marks.copy(job = server.marks.job!!.copy(stage = dev.raven.core.diagnostics.MarksJob.Stage.DONE, done = 440))
        // The app's own clock, not the page's: it's the app that follows it.
        org.robolectric.shadows.ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
        check(c.marksRestoring.state.value.job?.stage == dev.raven.core.diagnostics.MarksJob.Stage.DONE) { "followed with the panel closed" }
    }

    /** Admins with the Companion: "Why is Watched slow?" names the plugin that holds every save up, reachable with the D-pad. */
    @Test fun watchTiming() = shoot("tv-watch-timing", { c ->
        val s = c.server as dev.raven.testing.FakeServer
        s.companionFeatures += dev.raven.core.diagnostics.WatchTiming.FEATURE
        s.watchTiming = sampleWatchTiming
        c.refreshCompanionForTests()
        c.refreshAccount()
    }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Why is Watched slow?")).fetchSemanticsNodes().isNotEmpty()) { "The section should show for admins" }
        repeat(12) { if (!focusedHasText("Time them again")) press("down") }
        check(focusedHasText("Time them again")) { "Its button should be reachable with the D-pad" }
    }) { c -> dev.raven.tv.ui.settings.SpeedCheckScreen(c) }

    /** The query analyzer: costliest kinds of request first, with where they came from and hints. */
    @Test fun queryAnalyzer() = shoot("tv-query-analyzer") { c -> dev.raven.tv.ui.settings.QueryAnalyzerScreen(c) }

    // The overlay menu (the default), the side rail and the profile corner.

    private fun focusedName() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().firstOrNull()?.config?.toString()
        ?.substringAfter("{")?.replace(Regex("@[0-9a-f]+"), "")

    private fun focusedSays(words: String) =
        compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription(words, substring = true), useUnmergedTree = false)
            .fetchSemanticsNodes().isNotEmpty()

    /** A dialog opened with [words] focused, so the remote's OK answers it at once. */
    private fun focusOn(words: String) = check(compose.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText(words, substring = true)).fetchSemanticsNodes().isNotEmpty()) { "$words takes focus as it opens" }

    private fun shows(text: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    /** The page's where-you-are label says [words] ("Movies, All"): the section showing. */
    private fun labelSays(words: String) = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(words)).fetchSemanticsNodes().isNotEmpty()

    /** Something on screen has focus (it's never left nowhere). */
    private fun somethingFocused() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()

    /** The remote's Channel up (or down): the page's next (previous) section. */
    private fun channel(up: Boolean = true) {
        val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot())
        val code = if (up) android.view.KeyEvent.KEYCODE_CHANNEL_UP else android.view.KeyEvent.KEYCODE_CHANNEL_DOWN
        listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP).forEach { a ->
            roots[roots.fetchSemanticsNodes().size - 1].performKeyPress(androidx.compose.ui.input.key.KeyEvent(android.view.KeyEvent(0, 0, a, code, 0)))
        }
        settle(800)
    }

    private fun menuHome(name: String, prefs: dev.raven.core.pages.DisplayPrefs, check: () -> Unit) =
        shoot(name, { c -> c.displaySettings.savePrefs("user-1", prefs) }, act = check) { c ->
            WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
        }

    private fun focusedBounds() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot

    private fun avatars() = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Joe, account")).fetchSemanticsNodes().size

    /**
     * The overlay pop-up: nothing shows while browsing (no profile corner either); Left off a row's
     * first card opens a card in the middle with focus on Home's tile, Search and the avatar in its
     * top row; the arrows move round the grid and stop at its edges; Back comes back to the card left.
     */
    @Test fun overlayOpensOnLeft() = menuHome("tv-overlay-open", rowsHome) {
        check(!shows("Movies")) { "the overlay shows nothing until called" }
        check(avatars() == 0) { "the overlay has no profile corner on the page" }
        press("down")
        val card = focusedName()
        repeat(8) { press("left") }
        check(!menuOpen()) { "Left at the page's edge doesn't open it" }
        press("menu")
        check(focusedHasText("Home")) { "Menu should open the pop-up on its own stop; focused: ${focusedNodes()}" }
        val home = focusedBounds()
        check(home.left > 100f && home.top > 100f) { "the pop-up sits in the middle, not down the edge: $home" }
        check(shows("Movies") && shows("Search")) { "the pop-up has the libraries and Search in words" }
        check(avatars() == 1) { "the avatar is in the pop-up's top row" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Settings")).fetchSemanticsNodes().isEmpty()) { "Settings is behind the avatar, not a tile" }
        check(!shows("Switch user")) { "Switch user is behind the avatar, not a tile" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-overlay-opened.png")
        press("left")
        check(focusedHasText("Home")) { "Left past the list's edge goes nowhere" }
        press("down")
        check(focusedHasText("Coming up")) { "Coming up follows Home; focused: ${focusedNodes()}" }
        press("down")
        check(focusedHasText("Movies")) { "Down moves down the list; focused: ${focusedNodes()}" }
        check(shows("OK opens Movies")) { "the right side shows the stop in focus" }
        repeat(8) { if (!focusedHasText("Customize this page")) press("down") }
        check(focusedHasText("Customize this page")) { "Customize this page is a line of the list; focused: ${focusedNodes()}" }
        repeat(12) { press("down") }
        val last = focusedName()
        press("down")
        check(focusedName() == last && menuOpen()) { "Down past the last line goes nowhere" }
        repeat(10) { if (!focusedHasText("Home")) press("up") }
        press("up")
        check(focusedHasText("Search")) { "Up from Home reaches Search at the list's top; focused: ${focusedNodes()}" }
        press("up")
        check(focusedHasText("Search") && menuOpen()) { "Up past the top goes nowhere" }
        press("down")
        check(focusedHasText("Home")) { "Down from Search comes back to the list; focused: ${focusedNodes()}" }
        press("back")
        check(!menuOpen()) { "Back closes the pop-up" }
        check(focusedName() == card) { "focus should come back to the card left: ${focusedName()} vs $card" }
    }

    /**
     * Focus landing on the edge's invisible catcher without Left being pressed (a page swapped for
     * another before it has anything to focus) doesn't open the pop-up; Left off the page still does.
     */
    @Test fun overlayStaysShutWhenFocusLandsOnTheEdgeByItself() = menuHome("tv-overlay-stays-shut", rowsHome) {
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Menu")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); compose.waitForIdle()
        check(!menuOpen()) { "the pop-up opened with no key pressed; focused: ${focusedNodes()}" }
        repeat(8) { if (!menuOpen()) press("up") }
        check(focusedHasText("Home")) { "Up past the page's top still opens it; focused: ${focusedNodes()}" }
    }

    /** Menu opens the pop-up from mid-page and closes it again; Back closes it too, focus back on the card left. */
    @Test fun overlayMenuKeyAndBack() = menuHome("tv-overlay-menu-key", rowsHome) {
        press("down", "right")
        val card = focusedName()
        press("menu")
        check(focusedHasText("Home")) { "Menu should open the pop-up on Home; focused: ${focusedNodes()}" }
        press("menu")
        check(!shows("Movies")) { "Menu again closes it" }
        check(focusedName() == card) { "focus goes back to the card left: ${focusedName()} vs $card" }
        press("menu")
        check(focusedHasText("Home"))
        press("down")
        check(!focusedHasText("Home") && menuOpen()) { "Down moves within the grid" }
        press("back")
        check(!shows("Movies")) { "Back closes it" }
        check(focusedName() == card) { "focus goes back to the card left after Back too: ${focusedName()} vs $card" }
    }

    /** More's stops are a section of the pop-up under a "More" heading (no More tile); Down reaches them. */
    @Test fun overlayMoreSection() = menuHome("tv-overlay-more", rowsHome) {
        press("menu")
        check(focusedHasText("Home"))
        check(!shows("Your pages")) { "More's stops wait behind More's line" }
        repeat(12) { if (!focusedHasText("More")) press("down") }
        check(focusedHasText("More")) { "Down the list reaches More, a line like the rest; focused: ${focusedNodes()}" }
        check(shows("Your pages")) { "More's stops show on the right" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-overlay-more-line.png")
        repeat(6) { press("down") }
        check(menuOpen() && focusedHasText("More")) { "Down past the bottom goes nowhere" }
        press("ok")
        settle(300)
        check(focusedHasText("Your pages") || focusedHasText("Comic catalogs")) { "OK on More goes to its first stop; focused: ${focusedNodes()}" }
    }

    /** A page kept in More (Your pages): the pop-up opens on More's line, and ▶ goes to the page's own button. */
    @Test fun overlayOpensOnMoreStop() = shoot("tv-overlay-more-current", act = {
        check(focusedHasText("New page")) { "Your pages should open on its first tile" }
        press("menu")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); compose.waitForIdle()
        check(focusedHasText("More")) { "the pop-up opens on More, which holds Your pages; focused: ${focusedNodes()}" }
        press("right")
        check(focusedHasText("Your pages")) { "▶ goes to the page you're on; focused: ${focusedNodes()}" }
    }) { c ->
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, groupLibraries, emptyList(), dev.raven.tv.ui.home.MenuActions(onPages = {}), current = "")
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.PAGES, overlay = false) {
                dev.raven.tv.ui.pages.PagesScreen(c) { _, _ -> }
            }
        }
    }

    /** A group opens in the pop-up with its pages in a row, focus on the first; Back steps back to the group's line, Back again closes. */
    @Test fun overlayGroupOpens() = shoot("tv-overlay-group", { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(tvMenuGroups = listOf(animeGroup)))
    }, act = {
        press("menu")
        check(focusedHasText("Movies")) { "the pop-up opens on the page's line: ${focusedNodes()}" }
        press("down", "down")
        check(focusedHasText("Anime")) { "Down twice from Movies reaches the Anime group; focused: ${focusedNodes()}" }
        check(shows("2 inside")) { "the right side shows the group in focus" }
        check(shows("More")) { "Collections is kept in More, its own line at the bottom" }
        press("ok")
        settle(600)
        check(focusedHasText("Movies") && !focusedHasText("Anime")) { "OK on the group goes to its first member: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-overlay-group-open.png")
        press("right")
        check(focusedHasText("TV Shows")) { "Right moves to the group's next page; focused: ${focusedNodes()}" }
        press("back")
        settle(300)
        check(focusedHasText("Anime") && shows("Kids Movies")) { "Back steps back to the group's line; focused: ${focusedNodes()}" }
        press("back")
        check(!shows("Kids Movies")) { "Back again closes the pop-up" }
        check(focusedHasText("Movies page")) { "focus is back on the page; focused: ${focusedNodes()}" }
    }) { c ->
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, groupLibraries, emptyList(), dev.raven.tv.ui.home.MenuActions(), current = "")
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.library("m"), overlay = false) {
                val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                androidx.tv.material3.Button(onClick = {}, modifier = Modifier.padding(200.dp).focusRequester(focus)) { androidx.tv.material3.Text("Movies page") }
                androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            }
        }
    }

    /** Many stops: the grid scrolls inside the card, the focused tile always brought into view. */
    @Test fun overlayScrollsManyStops() = shoot("tv-overlay-many", act = {
        press("menu")
        check(focusedHasText("Home")) { "Menu opens the pop-up on Home" }
        repeat(30) { if (!focusedHasText("More")) press("down") }
        val at = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().boundsInRoot
        check(focusedHasText("More")) { "Down reaches More at the bottom; focused: ${focusedNodes()}" }
        check(at.top >= 0f && at.bottom <= 1080f) { "the focused tile is on screen: $at" }
    }) { c ->
        val many = (1..24).map { library("x$it", "Library $it", dev.raven.core.model.CollectionKind.MOVIES) }
        val catalog = dev.raven.tv.ui.home.menuCatalog(org.robolectric.RuntimeEnvironment.getApplication().resources, many, emptyList(), dev.raven.tv.ui.home.MenuActions(), current = "")
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalMenuCatalog provides catalog, dev.raven.tv.ui.pages.LocalTvContainer provides c) {
            dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.HOME, overlay = false) {
                val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                androidx.tv.material3.Button(onClick = {}, modifier = Modifier.padding(200.dp).focusRequester(focus)) { androidx.tv.material3.Text("Home page") }
                androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            }
        }
    }

    /** As the dial: Up off the page's top opens the pop-up; Left at the edge doesn't. */
    @Test fun overlayOpensWithUp() = menuHome("tv-overlay-up", rowsHome) {
        repeat(6) { press("left") }
        check(!menuOpen()) { "Left doesn't open it" }
        var card = focusedName()
        repeat(4) { if (!menuOpen()) { card = focusedName(); press("up") } }
        check(menuOpen() && focusedHasText("Home")) { "Up from the top opens the pop-up on Home; focused: ${focusedNodes()}" }
        press("back")
        check(!menuOpen()) { "Back closes it" }
        check(focusedName() == card) { "focus goes back where it was: ${focusedName()} vs $card" }
    }

    private var nudged = false

    /**
     * Run what's due from start to end: the strip says where it is, Next goes on (speakers with no
     * output to ask about, then the phone's audio sync hand-off), Finish gives the summary with
     * what changed in Picture & Sound since the sitting began and Undo.
     */
    @Test fun checkupRun() = shoot("tv-checkup-run", setup = { c ->
        c.playbackSettings.forgetSnapshot()
        c.playbackSettings.update { it.copy(audioDelayMs = 0) }
    }, act = {
        check(shows("Checkup · 1 of 2")) { "the strip says where the run is" }
        check(shows("Next: Audio sync check")) { "Next names what comes" }
        // Up from the speakers step reaches the strip's Next; OK goes on.
        repeat(4) { if (!focusedHasText("Next: Audio sync check")) press("up") }
        check(focusedHasText("Next: Audio sync check")) { "Up reaches the strip's Next; focused: ${focusedNodes()}" }
        press("ok")
        settle(300)
        check(shows("Checkup · 2 of 2")) { "on to the phone's part" }
        check(shows("On your phone: Raven › Settings › Tools › Checkup › Check with your phone")) { "where to start it on the phone" }
        repeat(20) { if (!focusedHasText("Ask my phone")) { Thread.sleep(25); settle(100) } }
        check(focusedHasText("Ask my phone")) { "asking the phones takes focus; focused: ${focusedNodes()}" }
        // Asking: the waiting panel, its Cancel focused (audio sync has no going on without a phone); Back closes it, focus back on Ask my phone.
        press("ok")
        settle(300)
        check(shows("Waiting for your phone · open Raven on your phone")) { "the TV waits for a phone" }
        check(focusedHasText("Cancel")) { "Cancel takes focus; focused: ${focusedNodes()}" }
        press("back")
        settle(300)
        check(!shows("Waiting for your phone · open Raven on your phone")) { "Back closes the waiting" }
        check(focusedHasText("Ask my phone")) { "focus back where it was; focused: ${focusedNodes()}" }
        repeat(4) { if (!focusedHasText("Finish")) press("up") }
        check(focusedHasText("Finish")) { "Up reaches Finish while the phone does its part; focused: ${focusedNodes()}" }
        // Meanwhile the phone's check saved a correction here.
        kotlinx.coroutines.runBlocking { runContainer!!.playbackSettings.updateBy(dev.raven.core.playback.SetBySource.SOUND_SYNC) { it.copy(audioDelayMs = 40) } }
        settle(300)
        press("ok")
        settle(800)
        check(shows("Checkup done")) { "the summary" }
        check(shows("Changed in Picture & Sound")) { "what the sitting changed" }
        check(shows("Undo these changes")) { "and a way back" }
    }) { c ->
        runContainer = c
        dev.raven.tv.ui.settings.CheckupRunScreen(
            c, onDone = {},
            fixed = listOf(
                dev.raven.core.setup.CheckupItem(dev.raven.core.setup.CheckupPart.SPEAKERS, dev.raven.core.setup.CheckupState.TO_DO),
                dev.raven.core.setup.CheckupItem(dev.raven.core.setup.CheckupPart.AUDIO_SYNC, dev.raven.core.setup.CheckupState.TO_DO),
            ),
        )
    }

    private var runContainer: AppContainer? = null
    private var testNav: androidx.navigation.NavHostController? = null

    /**
     * Settings → Checkup with the TV check and audio sync due: Check with your phone beside Run
     * what's due (Right reaches it), the due parts saying the phone can do them, and OK on it asks
     * the phones: "Waiting for your phone", what it'll run, Continue without it focused, then Cancel.
     */
    @Test fun checkupPhoneWaiting() = shoot("tv-checkup-phone-waiting", setup = { c ->
        c.playbackSettings.update { it.copy(deviceCheck = null, measuredSync = emptyMap()) }
    }, act = {
        repeat(60) { if (!shows("Check with your phone") || !focusedHasText("Run due checks")) { Thread.sleep(25); settle(100) } }
        check(focusedHasText("Run due checks")) { "Run what's due takes focus; focused: ${focusedNodes()}" }
        check(shows("With your phone: fewer questions")) { "the TV check says the phone can do it" }
        press("right")
        check(focusedHasText("Check with your phone")) { "Right reaches Check with your phone; focused: ${focusedNodes()}" }
        press("ok")
        settle(300)
        check(shows("Waiting for your phone · open Raven on your phone")) { "the TV waits for a phone" }
        check(shows("TV & receiver check, then audio sync")) { "what the phone will run" }
        check(focusedHasText("Continue without it")) { "going on without it takes focus; focused: ${focusedNodes()}" }
        press("right")
        check(focusedHasText("Cancel")) { "Right reaches Cancel; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.settings.CheckupScreen(c, onOpen = {}, onFromPlays = {}) }

    /** Back closes the waiting (the phones stop being asked) and focus goes back to the button that opened it. */
    @Test fun checkupPhoneWaitingBack() = shoot("tv-checkup-phone-waiting-back", setup = { c ->
        c.playbackSettings.update { it.copy(deviceCheck = null, measuredSync = emptyMap()) }
    }, act = {
        repeat(60) { if (!shows("Check with your phone") || !focusedHasText("Run due checks")) { Thread.sleep(25); settle(100) } }
        press("right", "ok")
        settle(300)
        check(shows("Waiting for your phone")) { "waiting" }
        press("back")
        settle(300)
        check(!shows("Waiting for your phone")) { "Back closes it" }
        check(focusedHasText("Check with your phone")) { "focus back on the button; focused: ${focusedNodes()}" }
    }) { c -> dev.raven.tv.ui.settings.CheckupScreen(c, onOpen = {}, onFromPlays = {}) }

    /**
     * A phone's sitting moving on from the TV check to its sync clips: the check, left by the phone,
     * goes under the first clip; coming back to it neither starts it again nor takes the phone that
     * left as still watching (the phone's audio sync goes on without a press here).
     */
    @Test fun tvCheckUnderSyncClips() = shoot("tv-tv-check-after-phone", setup = { c ->
        c.playbackSettings.update { it.copy(deviceCheck = null) }
        c.remote.start()
    }, act = {
        repeat(60) { if (!shows("Your phone is watching · Pixel 8")) { Thread.sleep(25); settle(100) } }
        check(shows("Your phone is watching · Pixel 8")) { "the phone watches the run" }
        // The phone's part 1 is over (its UNWATCH; the TV's own at the end of the run is the same).
        (runContainer!!.server as dev.raven.testing.FakeServer).serverEvents.tryEmit(
            dev.raven.core.events.ServerEvent.General("DisplayMessage", mapOf(
                "Header" to dev.raven.core.remote.RemoteSync.HEADER,
                "Text" to dev.raven.core.remote.RemoteSync.encode(dev.raven.core.remote.RemoteSync(dev.raven.core.remote.RemoteSync.Kind.UNWATCH, "run-1")),
            )),
        )
        repeat(40) { if (shows("Your phone is watching")) { Thread.sleep(25); settle(100) } }
        check(!shows("Your phone is watching")) { "the phone has left" }
        // Its first sync clip opens over the check, then closes back to it.
        testNav!!.navigate("clip")
        settle(500)
        check(shows("Sync clip")) { "the clip's page" }
        testNav!!.popBackStack()
        settle(1_500)
        check(shows("TV & receiver check")) { "back on the check" }
        check(!shows("Your phone is watching")) { "the phone that left isn't taken as watching again" }
        check(!shows("Back to stop")) { "and the check doesn't start again" }
    }) { c ->
        runContainer = c
        val nav = androidx.navigation.compose.rememberNavController()
        testNav = nav
        androidx.navigation.compose.NavHost(nav, startDestination = "check") {
            composable("check") {
                dev.raven.tv.ui.settings.TvCheckScreen(c, start = true, phone = dev.raven.tv.ui.settings.WatchingPhone("phone-1", "run-1", "Pixel 8"))
            }
            composable("clip") { androidx.tv.material3.Text("Sync clip") }
        }
    }

    /** Checks to run: a dot on the rail's Settings stop (said as "Checks to run"), never a pop-up. */
    @Test fun railSettingsCheckupDot() = shoot("tv-rail-checkup-dot", { c ->
        c.displaySettings.savePrefs("user-1", rowsHome.copy(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT))
        // Stored settings outlive a test: nothing seen yet here.
        c.playbackSettings.markCheckupSeen(emptySet())
        c.refreshCheckupNudge()
        nudged = c.checkupNudge.value
    }, act = {
        press("down")
        repeat(8) { if (!focusedHasText("Home")) press("left") }
        check(focusedHasText("Home")) { "the rail opens; focused: ${focusedNodes()}" }
        val marked = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Checks to run"), useUnmergedTree = true).fetchSemanticsNodes().size +
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("checks to run", substring = true, ignoreCase = true), useUnmergedTree = true).fetchSemanticsNodes().size
        check(marked > 0) { "Settings (or the avatar holding it) carries the Checkup's mark while checks are due; nudge: ${nudged}" }
    }) { c ->
        WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
    }

    /** The side rail: hidden until called, then at once a column of icons and words; Right and Back close it. */
    @Test fun railOpensWithWords() = menuHome("tv-rail-open", rowsHome.copy(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT)) {
        check(!shows("Movies")) { "the rail shows nothing until called" }
        press("down")
        val card = focusedName()
        repeat(8) { if (!focusedHasText("Home")) press("left") }
        check(focusedHasText("Home")) { "Left should open the rail on Home; focused: ${focusedNodes()}" }
        check(shows("Movies")) { "the rail has words, never icons alone" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-rail-opened.png")
        press("right")
        check(!shows("Movies")) { "Right closes the rail" }
        check(focusedName() == card) { "focus goes back to the card left: ${focusedName()} vs $card" }
        press("menu")
        check(focusedHasText("Home")) { "Menu opens the rail" }
        press("back")
        check(!shows("Movies")) { "Back closes it" }
        check(focusedName() == card) { "and focus is back on the card" }
    }

    /** The rail on the right opens with Right and closes with Left. */
    @Test fun railRight() = menuHome("tv-rail-right", rowsHome.copy(tvMenu = dev.raven.core.pages.TvMenuStyle.RIGHT)) {
        press("menu")
        check(focusedHasText("Home")) { "Menu opens the rail on Home" }
        press("left")
        check(!shows("Movies")) { "Left (towards the page) closes it" }
    }

    /** Up from the page's top reaches the profile corner; the avatar opens the account panel, and Back returns to the avatar. */
    @Test fun profileCorner() = menuHome("tv-profile-corner", rowsHome.copy(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT)) {
        press("down", "up")
        repeat(3) { if (!focusedSays("account")) press("up") }
        check(focusedSays("Joe, account")) { "Up from the top should reach the avatar; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-profile-corner-avatar.png")
        press("left")
        check(focusedSays("Search")) { "Search sits beside the avatar" }
        press("right", "ok")
        settle(500)
        check(shows("You") && shows("Switch user") && shows("Settings") && shows("Sign out")) { "the account panel offers You, Switch user, Settings and Sign out" }
        check(focusedHasText("You")) { "the panel opens on its first choice, You; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-profile-corner-panel.png")
        press("back")
        settle(500)
        check(!shows("Sign out")) { "Back closes the panel" }
        check(focusedSays("Joe, account")) { "and focus is back on the avatar; focused: ${focusedNodes()}" }
        press("down")
        check(!focusedSays("account")) { "Down goes back to the page" }
        check(compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()) { "something on the page has focus" }
    }

    /** You (the account panel's first line): Your year first and focused, the diary, trips and watch groups below. */
    @Test fun youPage() = shoot("tv-you", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf(dev.raven.core.diary.Diary.FEATURE)
        c.refreshCompanionForTests()
    }, act = {
        check(focusedHasText("Coming up")) { "Coming up takes focus; focused: ${focusedNodes()}" }
        check(shows("Your year") && shows("Watch diary") && shows("Packing for a trip") && shows("Watch groups")) { "the diary, trips and watch groups" }
    }) { c ->
        dev.raven.tv.ui.home.YouScreen(c, dev.raven.tv.ui.home.YouActions(onYear = {}, onComingUp = {}, onTrips = {}, onWatchlists = {}, onDiary = {}, onWatchGroups = {}))
    }

    /** The account panel lists the other users here, each switched to in one press (what holding OK on Switch user does). */
    @Test fun profileCornerUsers() {
        var chosen: String? = null
        shoot("tv-profile-corner-users", { c -> c.displaySettings.savePrefs("user-1", rowsHome.copy(tvMenu = dev.raven.core.pages.TvMenuStyle.LEFT)) }, act = {
            press("down", "up")
            repeat(3) { if (!focusedSays("account")) press("up") }
            press("ok")
            settle(500)
            check(shows("Sam") && shows("Kids")) { "the other users on this server are listed" }
            check(shows("Switch to this user on Cabin")) { "another server's user says which server" }
            press("down", "down")
            check(focusedHasText("Sam")) { "the next user is a press below Switch user; focused: ${focusedNodes()}" }
            press("ok")
            settle(300)
            check(chosen == "home|sam") { "OK switches to that user: $chosen" }
        }) { c ->
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.home.LocalSwitchTo provides { a -> chosen = a.key }) {
                WithMenu(c) { HomeScreen(c.server, c.displaySettings, onOpen = {}, onPlay = {}, onSignOut = {}) }
            }
        }
    }

    /**
     * Easy mode: the pop-up has no Customize; its avatar (top row) is the way to Settings, Back from
     * the account panel returns to the avatar, and Sign out asks first.
     */
    @Test fun easyModeCornerAndOverlay() = menuHome("tv-easy-corner", rowsHome.copy(easyMode = true)) {
        press("menu")
        check(focusedHasText("Home")) { "Menu opens the pop-up in easy mode too" }
        check(!shows("Customize this page")) { "no Customize in easy mode" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-easy-overlay.png")
        press("up")
        check(focusedHasText("Search")) { "Up from Home reaches Search; focused: ${focusedNodes()}" }
        press("right")
        check(focusedSays("Joe, account")) { "the avatar sits beside Search; focused: ${focusedNodes()}" }
        press("ok")
        settle(500)
        check(shows("Sign out") && compose.onAllNodes(androidx.compose.ui.test.hasText("Settings")).fetchSemanticsNodes().isNotEmpty()) { "Settings is in the account panel" }
        press("back")
        settle(500)
        check(!shows("Sign out")) { "Back closes the panel" }
        check(focusedSays("Joe, account") && shows("Movies")) { "focus is back on the avatar, the pop-up still open; focused: ${focusedNodes()}" }
        press("ok")
        settle(500)
        repeat(6) { if (!focusedHasText("Sign out")) press("down") }
        check(focusedHasText("Sign out"))
        press("ok")
        check(shows("Sign out?")) { "easy mode asks before signing out" }
        check(focusedHasText("Cancel")) { "the question opens on Cancel" }
        check(!signedOut)
    }

    /**
     * Top bar: Search and the avatar are the end of the same line, each there once; ▶ past the last
     * stop reaches them, ◀ comes back, ▼ goes to the page, and Back from the account panel to the avatar.
     */
    @Test fun topBarCorner() = menuHome("tv-top-bar-corner", rowsHome.copy(tvMenu = dev.raven.core.pages.TvMenuStyle.TOP)) {
        press("up")
        check(focusedHasText("Home")) { "Up from the first row reaches the bar" }
        check(!shows("Search") && !shows("Settings") && !shows("Switch user")) { "Search, Settings and Switch user are at the bar's end, not stops too" }
        val stop = focusedBounds()
        repeat(12) { if (!focusedHasText("Customize")) press("right") }
        check(focusedHasText("Customize")) { "the last stop; focused: ${focusedNodes()}" }
        press("right")
        check(focusedSays("Search")) { "▶ past the last stop reaches Search; focused: ${focusedNodes()}" }
        check(kotlin.math.abs(focusedBounds().center.y - stop.center.y) < 2f) { "Search is level with the stops: ${focusedBounds()} vs $stop" }
        press("right")
        check(focusedSays("Joe, account")) { "▶ again reaches the avatar; focused: ${focusedNodes()}" }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tv-top-bar-avatar.png")
        press("right")
        check(focusedSays("Joe, account")) { "▶ past the avatar goes nowhere; focused: ${focusedNodes()}" }
        press("left", "left")
        settle(200)
        check(focusedHasText("Customize")) { "◀ from Search comes back to the last stop; focused: ${focusedNodes()}" }
        press("right", "down")
        check(somethingFocused() && !focusedSays("Search")) { "▼ from the bar's end goes to the page; focused: ${focusedNodes()}" }
    }

    /** Brought in by Menu on a later row over full-screen artwork, the bar stays while its account panel is open, and Back comes back to the avatar. */
    @Test fun topBarAccountMidPage() = menuShot("tv-top-bar-account-mid-page", dev.raven.core.pages.TvMenuStyle.TOP) {
        press("down", "menu")
        repeat(14) { if (!focusedSays("Joe, account")) press("right") }
        check(focusedSays("Joe, account")) { "▶ along the bar reaches the avatar; focused: ${focusedNodes()}" }
        press("ok")
        settle(500)
        check(shows("Switch user")) { "the avatar opens the account panel" }
        press("back")
        settle(500)
        check(focusedSays("Joe, account")) { "Back comes back to the avatar; focused: ${focusedNodes()}" }
        press("back")
        check(!menuOpen() && somethingFocused()) { "Back again leaves the bar; focused: ${focusedNodes()}" }
    }
}

/** Focus is on this node or inside it (a button's text sits inside the focused button). */
private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertIsFocusedOrHasFocusedChild() {
    val node = fetchSemanticsNode()
    fun focused(n: androidx.compose.ui.semantics.SemanticsNode): Boolean =
        (androidx.compose.ui.semantics.SemanticsProperties.Focused in n.config && n.config[androidx.compose.ui.semantics.SemanticsProperties.Focused]) || n.children.any(::focused)
    var p: androidx.compose.ui.semantics.SemanticsNode? = node
    while (p != null) {
        if (focused(p)) return
        p = p.parent
    }
    error("Not focused: ${node.config}")
}

/** "Why is Watched slow?" as the server would have it: a slow plugin among Jellyfin's and the Companion's own listeners. */
private val sampleWatchTiming = dev.raven.core.diagnostics.WatchTimingReport(
    supported = true, running = false, endsAtMs = 0,
    presses = listOf(1900.0, 2100.0, 2000.0).map { dev.raven.core.diagnostics.TimedPress(0, true, it) },
    saves = List(3) { dev.raven.core.diagnostics.TimedSave(0, "Raven", "TogglePlayed", 1810.0, emptyList()) },
    listeners = listOf(
        dev.raven.core.diagnostics.ListenerSummary("Trakt (ServerEntryPoint)", 3, 1800.0, 2000.0),
        dev.raven.core.diagnostics.ListenerSummary("Raven Companion (ChangeStamps)", 3, 0.4, 0.9),
        dev.raven.core.diagnostics.ListenerSummary("Jellyfin (UserDataChangeNotifier)", 3, 0.2, 0.3),
    ),
)
