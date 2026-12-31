package dev.raven.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import dev.raven.android.AppContainer
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.partners.GroupResume
import dev.raven.testing.FakeServer
import dev.raven.tv.ui.RavenNavHost
import dev.raven.tv.ui.HoldBack
import dev.raven.tv.ui.TvRequest
import dev.raven.tv.ui.pages.LocalTvContainer
import dev.raven.tv.ui.player.PlayerBuilds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The whole app with a title playing: the player is rebuilt only for what it shows (each time is a pause of its controls on a slow TV). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi", application = android.app.Application::class)
class PlayerPageAloneTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var fakeServer: FakeServer
    private lateinit var container: AppContainer
    private val requests = kotlinx.coroutines.flow.MutableStateFlow<TvRequest?>(null)

    /** Its last change, still to be sent, would be written over the next test's settings: they share the file. */
    @org.junit.After fun stopSyncing() { if (::container.isInitialized) container.settingsSync.stop() }

    private fun settle(ms: Long) {
        repeat((ms / 100).toInt()) { compose.mainClock.advanceTimeBy(100); Thread.sleep(5); compose.waitForIdle() }
    }

    private fun send(event: KeyEvent) = compose.runOnUiThread { if (!HoldBack.take(event)) compose.activity.dispatchKeyEvent(event) }

    private fun there(what: SemanticsMatcher) = compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty()

    private fun start(prefs: DisplayPrefs) {
        val server = FakeServer().apply { companionFeatures += listOf("notes", "threads", "sessions") }
        fakeServer = server
        container = AppContainer(dev.raven.android.AndroidPlatform(compose.activity, "test", "0"), "test", "0", serverOverride = server)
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
        settle(4_000)
        check(atHome()) { "starts on Home: ${shown()}" }
    }

    private fun shown() = compose.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes().flatMap { n ->
        n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.map { it.text } + n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { emptyList() }
    }.distinct().take(60)

    private fun atHome() = there(hasText("CONTINUE WATCHING AND NEXT UP", substring = true))


    private fun key(code: Int) {
        val at = android.os.SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) send(KeyEvent(at, at, action, code, 0))
        settle(1_200)
    }

    private fun builds(during: () -> Unit): Int {
        val before = PlayerBuilds.count
        during()
        return PlayerBuilds.count - before
    }

    /** What the app hears from the server while a title plays draws its frame again, never the player in it. */
    @Test fun newsFromTheServerLeavesThePlayerAlone() {
        start(DisplayPrefs())
        requests.value = TvRequest.Play("s1e2")
        settle(5_000)
        key(KeyEvent.KEYCODE_MENU)
        check(there(hasText("Subtitles"))) { "the player is open with its controls up: ${shown()}" }
        val news = builds {
            fakeServer.partnerInfo = fakeServer.partnerInfo.let { i -> i.copy(groups = i.groups.map { it.copy(resume = mapOf("s1e2" to GroupResume(77_000, 5))) }) }
            runBlocking { container.refreshPartners() }
            settle(1_200)
            check(container.partners.value!!.groups.first().resume["s1e2"]?.positionMs == 77_000L) { "the news arrived" }
        }
        check(news == 0) { "a watch group's news rebuilt the whole player $news times" }
        val controls = builds {
            key(KeyEvent.KEYCODE_MENU)
            check(!there(hasText("Subtitles"))) { "Menu hides the controls" }
            key(KeyEvent.KEYCODE_MENU)
            check(there(hasText("Subtitles"))) { "Menu shows them again" }
        }
        check(controls == 0) { "the controls going and coming rebuilt the whole player $controls times" }
    }

    /** Once it's there it stays as it was built: the page's opening ending doesn't build it again. */
    @Test fun openingBuildsThePlayerOnlyAsItLoads() {
        start(DisplayPrefs())
        val opened = builds { requests.value = TvRequest.Play("s1e2"); settle(8_000) }
        check(opened in 1..2) { "once as it opens and once with the title loaded, not $opened times" }
    }
}
