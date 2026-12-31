package dev.raven.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From one episode to the next, the page the player was opened from never shows in between. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class RollingOnTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var nav: NavHostController
    private lateinit var rolling: RollingOn
    private var homeDrawn = 0
    private val checks = CompletableDeferred<Boolean>()
    private val open = MutableStateFlow(0)

    /** Home, an episode playing on it, and the next one's checks under way. */
    private fun rollOn() {
        compose.setContent {
            nav = rememberNavController()
            rolling = RollingOn(nav)
            NavHost(nav, startDestination = HomeRoute) {
                composable<HomeRoute> { SideEffect { homeDrawn++ } }
                rollingOnPage(rolling, open)
                composable<PlayerRoute> { }
            }
        }
        compose.runOnIdle { nav.navigate(PlayerRoute("one")) }
        compose.waitForIdle()
        homeDrawn = 0
        compose.runOnIdle {
            rolling.play { CoroutineScope(Dispatchers.Main).launch { if (checks.await()) nav.navigate(PlayerRoute("two"), RollingOn.inPlace) } }
        }
        compose.waitForIdle()
        assertTrue(nav.currentBackStackEntry!!.destination.hasRoute(RollingOnRoute::class))
        assertEquals("counted as a player", 1, open.value)
        assertEquals("Home stays covered while the next one is checked", 0, homeDrawn)
    }

    private fun atHome() {
        compose.waitForIdle()
        assertTrue(nav.currentBackStackEntry!!.destination.hasRoute(HomeRoute::class))
    }

    @Test fun nextEpisodeOpensWithoutHome() {
        rollOn()
        compose.runOnIdle { checks.complete(true) }
        compose.waitForIdle()
        assertEquals("two", nav.currentBackStackEntry!!.toRoute<PlayerRoute>().itemId)
        assertEquals(0, homeDrawn)
        assertEquals(0, open.value)
        // Back from it leads home, not to the dark page.
        compose.runOnIdle { nav.popBackStack() }
        atHome()
    }

    /** Play pressed on Home, its checks under way. */
    private fun press(givenUp: () -> Unit = {}) {
        compose.setContent {
            nav = rememberNavController()
            rolling = RollingOn(nav)
            NavHost(nav, startDestination = HomeRoute) {
                composable<HomeRoute> { }
                rollingOnPage(rolling, open)
                composable<PlayerRoute>(enterTransition = playerEnters) { }
            }
        }
        compose.runOnIdle {
            rolling.open(MediaItem("one", "The Long Night", ItemKind.MOVIE), givenUp) { CoroutineScope(Dispatchers.Main).launch { if (checks.await()) nav.navigate(PlayerRoute("one"), RollingOn.inPlace) } }
        }
        compose.waitForIdle()
        assertTrue("answered before the checks are done", nav.currentBackStackEntry!!.destination.hasRoute(RollingOnRoute::class))
    }

    @Test fun aPressIsAnsweredAtOnce() {
        press()
        compose.runOnIdle { checks.complete(true) }
        compose.waitForIdle()
        assertEquals("one", nav.currentBackStackEntry!!.toRoute<PlayerRoute>().itemId)
        compose.runOnIdle { nav.popBackStack() }
        atHome()
    }

    /** Checks that are done at once (nothing to ask the server) still leave the press answered on screen before the player, which takes long to build. */
    @Test fun quickChecksDontSkipTheAnswer() {
        val built = mutableListOf<String>()
        compose.setContent {
            nav = rememberNavController()
            rolling = RollingOn(nav)
            NavHost(nav, startDestination = HomeRoute) {
                composable<HomeRoute> { }
                rollingOnPage(rolling, open)
                composable<PlayerRoute>(enterTransition = playerEnters) { SideEffect { built += "player, page drawn: ${rolling.drawn}" } }
            }
        }
        compose.runOnIdle {
            rolling.open(MediaItem("one", "The Long Night", ItemKind.MOVIE), {}) {
                CoroutineScope(Dispatchers.Main.immediate).launch { rolling.shown(); nav.navigate(PlayerRoute("one"), RollingOn.inPlace) }
            }
            assertTrue("the dark page first", nav.currentBackStackEntry!!.destination.hasRoute(RollingOnRoute::class))
        }
        compose.waitForIdle()
        assertEquals("one", nav.currentBackStackEntry!!.toRoute<PlayerRoute>().itemId)
        assertEquals("player, page drawn: true", built.first())
    }

    /** The page is black alone; only a screen reader hears what is opening. */
    @Test fun thePageShowsNoWords() {
        press()
        compose.onNodeWithText("The Long Night").assertDoesNotExist()
        compose.onNodeWithContentDescription("The Long Night").assertExists()
    }

    @Test fun aPressTurnedDownGoesBack() {
        press()
        compose.runOnIdle { checks.complete(false) }
        atHome()
    }

    @Test fun aPressGivenUpSaysSo() {
        var given = 0
        press { given++ }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { checks.complete(true) }
        atHome()
        assertEquals(1, given)
    }

    @Test fun turnedDownGoesHome() {
        rollOn()
        compose.runOnIdle { checks.complete(false) }
        atHome()
    }

    @Test fun backGivesItUp() {
        rollOn()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { checks.complete(true) }
        atHome()
    }
}
