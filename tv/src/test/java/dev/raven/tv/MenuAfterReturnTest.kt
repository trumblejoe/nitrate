package dev.raven.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import dev.raven.android.AppContainer
import dev.raven.core.MediaServer
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.MenuStops
import dev.raven.core.pages.PageArrangement
import dev.raven.core.pages.TvMenuStyle
import dev.raven.testing.CollectionsServer
import dev.raven.testing.FakeServer
import dev.raven.testing.PlaylistsServer
import dev.raven.tv.ui.RavenNavHost
import dev.raven.tv.ui.home.UnfocusedMenuKey
import dev.raven.tv.ui.pages.LocalTvContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The whole app: after Settings or a title's page and back, the menu opens with the Menu key and
 * with Up, however soon it's pressed, and stays open. Keys go to the activity, as the remote's do,
 * so a page left with nothing focused fails too.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi", application = android.app.Application::class)
class MenuAfterReturnTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer
    private lateinit var style: TvMenuStyle
    private val requests = kotlinx.coroutines.flow.MutableStateFlow<dev.raven.tv.ui.TvRequest?>(null)

    /** Its last change, still to be sent, would be written over the next test's settings: they share the file. */
    @org.junit.After fun stopSyncing() { if (::container.isInitialized) container.settingsSync.stop() }

    private fun settle(ms: Long) {
        repeat((ms / 100).toInt()) { compose.mainClock.advanceTimeBy(100); Thread.sleep(5); compose.waitForIdle() }
    }

    /**
     * Until [there]: what's read from disk or the server comes in real time, which a quick run of the test clock gets
     * ahead of (the menu then still in its default style, or the page before still up).
     */
    private fun await(what: String, there: () -> Boolean) {
        val until = System.nanoTime() + 15_000_000_000
        while (!there()) {
            check(System.nanoTime() < until) { "$what should have come by now; focused: ${focused()}" }
            compose.mainClock.advanceTimeBy(100); Thread.sleep(20); compose.waitForIdle()
        }
    }

    /** [settle], with time for what's loading to come. */
    private fun load(ms: Long) = repeat((ms / 100).toInt()) { settle(100); Thread.sleep(15) }

    private fun open(id: String) {
        requests.value = dev.raven.tv.ui.TvRequest.Open(id)
        await("the page of $id") { requests.value == null }
        load(2_500)
    }

    /** To the activity, and what nothing focused took to the menu, as MainActivity does. */
    private fun send(code: Int) = compose.runOnUiThread {
        val at = android.os.SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val event = KeyEvent(at, at, action, code, 0)
            if (!compose.activity.dispatchKeyEvent(event)) UnfocusedMenuKey.take(event)
        }
    }

    private fun press(code: Int) { send(code); settle(800) }

    private fun there(what: SemanticsMatcher) = compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty()

    private fun click(what: SemanticsMatcher) {
        compose.onAllNodes(what and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        settle(500)
    }

    private fun focused() = compose.onAllNodes(isFocused()).fetchSemanticsNodes().map {
        "${it.config.getOrNull(SemanticsProperties.Text)} ${it.config.getOrNull(SemanticsProperties.ContentDescription)}"
    }

    /** Focus on the open page's stop, or on the account corner (where Up leads beside a rail); the dial by its stops. */
    private fun menuOpen(stop: String) =
        if (style == TvMenuStyle.RADIAL) there(hasText("Movies") or hasContentDescription("Movies"))
        else there(isFocused() and (hasText(stop, substring = true) or hasContentDescription("Joe, account", substring = true)))

    private fun start(prefs: DisplayPrefs, serve: (FakeServer) -> MediaServer = { it }) {
        style = prefs.tvMenu
        val server = FakeServer().apply { partnerInfo = partnerInfo.copy(incoming = emptyList(), groups = emptyList()) }
        container = AppContainer(dev.raven.android.AndroidPlatform(compose.activity, "test", "0"), "test", "0", serverOverride = serve(server))
        runBlocking {
            container.displaySettings.import("user-1", emptyMap())
            container.displaySettings.savePrefs("user-1", prefs)
            container.setup.finish()
        }
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(compose.activity).coroutineContext(Dispatchers.Unconfined)
                .fetcherCoroutineContext(Dispatchers.Unconfined).decoderCoroutineContext(Dispatchers.Unconfined).build(),
        )
        @OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
        org.jetbrains.compose.resources.setResourceReaderAndroidContext(compose.activity)
        compose.setContent { CompositionLocalProvider(LocalTvContainer provides container) { RavenNavHost(container, requests) } }
        await("the account") { container.account.value != null }
        await("Home") { focused().isNotEmpty() }
        check(runBlocking { container.displaySettings.prefs("user-1").first() }.tvMenu == style) { "the menu's style should be stored" }
        load(4_000)
    }

    private fun opensMenu(whenever: String, stop: String, key: Int) {
        press(key)
        // Up may have rows or the section switcher to pass first.
        if (key == KeyEvent.KEYCODE_DPAD_UP) repeat(5) { if (!menuOpen(stop)) press(key) }
        settle(1_500)
        check(menuOpen(stop)) { "$whenever, ${KeyEvent.keyCodeToString(key)} should open the menu and leave it open; focused: ${focused()}" }
        press(KeyEvent.KEYCODE_BACK)
        settle(400)
    }

    private fun toSettings() {
        if (style == TvMenuStyle.OVERLAY || style == TvMenuStyle.TOP) press(KeyEvent.KEYCODE_MENU)
        click(hasContentDescription("Joe, account", substring = true))
        click(hasText("Settings"))
        settle(1_000)
        check(there(hasText("Picture & Sound", substring = true))) { "Settings should be open; focused: ${focused()}" }
    }

    private fun roundTrips(style: TvMenuStyle, arrangement: PageArrangement) {
        start(DisplayPrefs(tvMenu = style, tvArrangement = arrangement))
        for (key in listOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_DPAD_UP)) for (wait in listOf(100L, 2_000L)) {
            toSettings()
            send(KeyEvent.KEYCODE_BACK); settle(wait)
            opensMenu("$wait ms back from Settings", "Home", key)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            settle(500)
            send(KeyEvent.KEYCODE_BACK); settle(wait)
            opensMenu("$wait ms back from a title", "Home", key)
        }
    }

    @Test fun overlayFullArt() = roundTrips(TvMenuStyle.OVERLAY, PageArrangement.FULL_ART)
    @Test fun overlayRows() = roundTrips(TvMenuStyle.OVERLAY, PageArrangement.ROWS)
    @Test fun railFullArt() = roundTrips(TvMenuStyle.LEFT, PageArrangement.FULL_ART)
    @Test fun topBarRows() = roundTrips(TvMenuStyle.TOP, PageArrangement.ROWS)
    @Test fun dialStacked() = roundTrips(TvMenuStyle.RADIAL, PageArrangement.STACKED)

    /** A library asks for focus for longer than Home as it settles. */
    @Test fun library() {
        start(DisplayPrefs(tvArrangement = PageArrangement.FULL_ART))
        press(KeyEvent.KEYCODE_MENU)
        click(hasText("Movies"))
        settle(2_000)
        for (key in listOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_DPAD_UP)) for (wait in listOf(100L, 1_000L)) {
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            settle(500)
            send(KeyEvent.KEYCODE_BACK); settle(wait)
            opensMenu("$wait ms back in the library", "Movies", key)
        }
    }

    /** What had focus replaced under it: the page gets it back, and the menu still opens. */
    @Test fun layoutChangedUnderneath() {
        start(DisplayPrefs(tvArrangement = PageArrangement.FULL_ART))
        runBlocking { container.displaySettings.savePrefs("user-1", DisplayPrefs(tvArrangement = PageArrangement.ROWS)) }
        settle(1_500)
        check(focused().isNotEmpty()) { "the page should have focus again" }
        opensMenu("after the change", "Home", KeyEvent.KEYCODE_MENU)
    }

    /**
     * A bar with more stops than fit: the open page's may be scrolled out of view (one far along it, or Home's
     * once back from there, as the bar was left), and the Menu key still goes to it.
     */
    private fun farAlongTheBar(arrangement: PageArrangement, fades: Boolean) {
        val fillers = (1..9).associate { "list$it" to "A playlist with a long name $it" }
        start(
            DisplayPrefs(
                tvMenu = TvMenuStyle.TOP, tvMenuAutoHide = fades, tvArrangement = arrangement, menuPlaylists = fillers, tvMoreStops = emptyList(),
                tvMenuStops = listOf(MenuStops.HOME) + fillers.keys.map(MenuStops::playlist) + listOf(MenuStops.COMING_UP, MenuStops.library("lib-boxsets"), MenuStops.SETTINGS),
            ),
        ) { CollectionsServer(it) }
        for (stop in listOf("Coming up", "Collections")) for (wait in listOf(100L, 2_000L)) {
            opensMenu("before $stop", "Home", KeyEvent.KEYCODE_MENU)
            press(KeyEvent.KEYCODE_MENU)
            repeat(14) { if (!there(isFocused() and hasText(stop, substring = true))) press(KeyEvent.KEYCODE_DPAD_RIGHT) }
            check(there(isFocused() and hasText(stop, substring = true))) { "$stop should be on the bar; focused: ${focused()}" }
            // Down to the page and back up: the open page's stop again, however far along the bar was left.
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            opensMenu("after moving along the bar", "Home", KeyEvent.KEYCODE_MENU)
            press(KeyEvent.KEYCODE_MENU)
            repeat(14) { if (!there(isFocused() and hasText(stop, substring = true))) press(KeyEvent.KEYCODE_DPAD_RIGHT) }
            send(KeyEvent.KEYCODE_DPAD_CENTER); settle(wait)
            opensMenu("$wait ms on $stop", stop, KeyEvent.KEYCODE_MENU)
            opensMenu("on $stop", stop, KeyEvent.KEYCODE_DPAD_UP)
            send(KeyEvent.KEYCODE_BACK); settle(wait)
            opensMenu("$wait ms back from $stop", "Home", KeyEvent.KEYCODE_MENU)
        }
    }

    @Test fun farAlongTheBarRows() = farAlongTheBar(PageArrangement.ROWS, fades = false)
    @Test fun farAlongTheBarFullArt() = farAlongTheBar(PageArrangement.FULL_ART, fades = false)
    @Test fun farAlongTheFadingBar() = farAlongTheBar(PageArrangement.ROWS, fades = true)

    /** A playlist's own page has the menu: at its top, down among its entries, with Up from its top, and at Home once back. */
    private fun playlistPage(menu: TvMenuStyle, inMenu: Boolean, look: dev.raven.core.details.DetailsStyle = DisplayPrefs().detailsStyle) {
        val name = "Halloween"
        start(
            DisplayPrefs(tvMenu = menu, detailsStyle = look, menuPlaylists = if (inMenu) mapOf("halloween" to name) else emptyMap()),
        ) { PlaylistsServer(it) }
        open("halloween")
        val here = when { inMenu -> name; menu == TvMenuStyle.OVERLAY -> "Search"; else -> "Home" }
        for (key in listOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_DPAD_UP)) opensMenu("on the playlist", here, key)
        repeat(3) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        val entry = focused()
        opensMenu("among its entries", here, KeyEvent.KEYCODE_MENU)
        check(focused().isNotEmpty()) { "focus should be back on the page, from $entry" }
        send(KeyEvent.KEYCODE_BACK); settle(600)
        opensMenu("back from the playlist", "Home", KeyEvent.KEYCODE_MENU)
    }

    @Test fun playlistOverlay() = playlistPage(TvMenuStyle.OVERLAY, inMenu = false)
    @Test fun playlistBar() = playlistPage(TvMenuStyle.TOP, inMenu = true)
    @Test fun playlistBarNotInMenu() = playlistPage(TvMenuStyle.TOP, inMenu = false)
    @Test fun playlistBarClassic() = playlistPage(TvMenuStyle.TOP, inMenu = true, look = dev.raven.core.details.DetailsStyle(top = dev.raven.core.details.DetailsTop.CLASSIC))
    @Test fun playlistRail() = playlistPage(TvMenuStyle.LEFT, inMenu = true)
    @Test fun playlistDial() = playlistPage(TvMenuStyle.RADIAL, inMenu = true)

    /**
     * Pages laid out for the whole screen have the menu only when called: nothing of it before, then with the Menu key
     * and past the page's top, focus back on the page as it closes, and Home's menu after them.
     */
    private fun calledOn(menu: TvMenuStyle, vararg titles: String) {
        start(DisplayPrefs(tvMenu = menu)) { CollectionsServer(it) }
        val first = if (menu == TvMenuStyle.OVERLAY) "Search" else "Home"
        fun called(page: String, stop: String = first) {
            check(focused().isNotEmpty()) { "$page should have something focused" }
            if (menu == TvMenuStyle.TOP) check(!there(hasText("Movie night") and hasClickAction())) { "no bar on $page until it's called" }
            opensMenu("on $page", stop, KeyEvent.KEYCODE_MENU)
            check(focused().isNotEmpty()) { "focus should be back on $page" }
            opensMenu("past the top of $page", stop, KeyEvent.KEYCODE_DPAD_UP)
            check(focused().isNotEmpty()) { "focus should be back on $page" }
        }
        for (id in titles) {
            open(id)
            called(id)
            send(KeyEvent.KEYCODE_BACK); settle(800)
            opensMenu("back from $id", "Home", KeyEvent.KEYCODE_MENU)
        }
        toSettings()
        called("settings", if (menu == TvMenuStyle.TOP) "Settings" else first)
        // A page of Settings, and back.
        click(hasText("Picture & Sound", substring = true)); settle(1_500)
        called("picture")
        send(KeyEvent.KEYCODE_BACK); settle(600); send(KeyEvent.KEYCODE_BACK); settle(800)
        requests.value = dev.raven.tv.ui.TvRequest.Search("re", voice = false); load(2_500)
        called("search", if (menu == TvMenuStyle.TOP) "Search" else first)
        send(KeyEvent.KEYCODE_BACK); settle(800)
        opensMenu("back from Search", "Home", KeyEvent.KEYCODE_MENU)
    }

    @Test fun calledOverlay() = calledOn(TvMenuStyle.OVERLAY, "m1", "c-booth")
    @Test fun calledBar() = calledOn(TvMenuStyle.TOP, "m1", "series-1", "c-booth")
    @Test fun calledRail() = calledOn(TvMenuStyle.LEFT, "m1", "c-booth")
    @Test fun calledDial() = calledOn(TvMenuStyle.RADIAL, "m1", "c-booth")
}
