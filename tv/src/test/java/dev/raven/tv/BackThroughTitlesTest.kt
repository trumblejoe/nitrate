package dev.raven.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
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
import dev.raven.core.pages.DisplayPrefs
import dev.raven.testing.FakeServer
import dev.raven.tv.ui.RavenNavHost
import dev.raven.tv.ui.HoldBack
import dev.raven.tv.ui.TvRequest
import dev.raven.tv.ui.pages.LocalTvContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The whole app: Back from a show's episodes, and Back held, with the remote's keys as the activity hands them on. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi", application = android.app.Application::class)
class BackThroughTitlesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer
    private val requests = kotlinx.coroutines.flow.MutableStateFlow<TvRequest?>(null)

    /** Its last change, still to be sent, would be written over the next test's settings: they share the file. */
    @org.junit.After fun stopSyncing() { if (::container.isInitialized) container.settingsSync.stop() }

    private fun settle(ms: Long) {
        repeat((ms / 100).toInt()) { compose.mainClock.advanceTimeBy(100); Thread.sleep(5); compose.waitForIdle() }
    }

    private fun send(event: KeyEvent) = compose.runOnUiThread { if (!HoldBack.take(event)) compose.activity.dispatchKeyEvent(event) }

    private fun back(heldMs: Long = 0) {
        val at = android.os.SystemClock.uptimeMillis()
        send(KeyEvent(at, at, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
        for ((n, ms) in (100..heldMs step 100).withIndex()) send(KeyEvent(at, at + ms, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, n + 1))
        send(KeyEvent(at, at + heldMs, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
        settle(1_500)
    }

    private fun says(words: String) = hasText(words, substring = true) or hasContentDescription(words, substring = true)
    private fun there(what: SemanticsMatcher) = compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty()

    private fun click(what: SemanticsMatcher) {
        compose.onAllNodes(what and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        settle(1_500)
    }

    private fun open(id: String) { requests.value = TvRequest.Open(id); settle(2_500) }

    private fun start(prefs: DisplayPrefs) {
        val server = FakeServer().apply { partnerInfo = partnerInfo.copy(incoming = emptyList(), groups = emptyList()) }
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

    @Test fun backFromASeasonsEpisodesIsTheShowThenHome() {
        start(DisplayPrefs())
        open("series-1"); open("s3e1")
        check(!atHome()) { "a title is open" }
        // On through the season: each takes the page's place.
        click(says("S3:E2")); click(says("S3:E3"))
        check(there(says("S3:E4")) && there(says("S3:E2"))) { "episode 3 is open" }
        back()
        check(there(hasText("Season 1")) && there(hasText("Season 3")) && !there(says("S3:E4"))) { "Back is the show's page" }
        // Down from Play: the season last looked at, not the one with the next episode (2).
        repeat(4) {
            if (!there(isFocused() and says("Season 3"))) {
                val at = android.os.SystemClock.uptimeMillis()
                for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) send(KeyEvent(at, at, action, KeyEvent.KEYCODE_DPAD_DOWN, 0))
                settle(600)
            }
            check(!there(isFocused() and says("Season 2"))) { "the season last looked at comes first" }
        }
        check(there(isFocused() and says("Season 3"))) { "down lands on the season last looked at" }
        back()
        check(atHome()) { "and then Home: ${shown()}" }
    }

    @Test fun holdingBackGoesHomeOnce() {
        start(DisplayPrefs())
        open("m2"); open("m3"); open("s2e4")
        back(heldMs = 1_500)
        check(atHome()) { "held, Back is Home from three titles in: ${shown()}" }
        check(!compose.activity.isFinishing) { "letting go isn't another Back" }
        open("m2"); open("m3")
        back()
        check(!atHome()) { "pressed, it's one title back" }
        back()
        check(atHome()) { "and then Home: ${shown()}" }
    }
}
