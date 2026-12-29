package dev.nitrate.tv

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
import dev.nitrate.android.AppContainer
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.PageArrangement
import dev.nitrate.core.pages.TvMenuStyle
import dev.nitrate.testing.FakeServer
import dev.nitrate.tv.ui.NitrateNavHost
import dev.nitrate.tv.ui.home.UnfocusedMenuKey
import dev.nitrate.tv.ui.pages.LocalTvContainer
import kotlinx.coroutines.Dispatchers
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

    private fun settle(ms: Long) {
        repeat((ms / 100).toInt()) { compose.mainClock.advanceTimeBy(100); Thread.sleep(5); compose.waitForIdle() }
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

    private fun start(prefs: DisplayPrefs) {
        style = prefs.tvMenu
        val server = FakeServer().apply { partnerInfo = partnerInfo.copy(incoming = emptyList(), groups = emptyList()) }
        container = AppContainer(dev.nitrate.android.AndroidPlatform(compose.activity, "test", "0"), "test", "0", serverOverride = server)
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
        compose.setContent { CompositionLocalProvider(LocalTvContainer provides container) { NitrateNavHost(container) } }
        settle(4_000)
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
}
