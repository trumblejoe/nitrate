package dev.nitrate.mobile

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.nitrate.mobile.ui.DetailsRoute
import dev.nitrate.mobile.ui.PersonRoute
import dev.nitrate.mobile.ui.lastSeason
import dev.nitrate.mobile.ui.noteShown
import dev.nitrate.mobile.ui.openDetails
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Back through titles' pages, over the app's own navigation (the rule itself: core `DetailsTrailTest`). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class BackStepsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Serializable object Start
    @Serializable object Player

    private lateinit var nav: NavHostController

    @Before fun pages() {
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, Start) {
                composable<Start> { }
                composable<Player> { }
                composable<PersonRoute> { }
                composable<DetailsRoute> { }
            }
        }
        compose.waitForIdle()
    }

    private fun open(vararg routes: DetailsRoute) = routes.forEach { r -> compose.runOnUiThread { nav.openDetails(r) }; compose.waitForIdle() }
    private fun go(route: Any) { compose.runOnUiThread { nav.navigate(route) }; compose.waitForIdle() }

    /** The pages open, the first page and the graph itself left out. */
    private fun open() = nav.currentBackStack.value.filter { it.destination.route != null && !it.destination.hasRoute(Start::class) }.mapNotNull { e ->
        if (e.destination.hasRoute(DetailsRoute::class)) e.toRoute<DetailsRoute>().let { it.seasonId ?: it.itemId } else if (e.destination.hasRoute(Player::class)) "player" else if (e.destination.hasRoute(PersonRoute::class)) "person" else null
    }

    private val show = DetailsRoute("show")
    private fun season(n: Int) = DetailsRoute("show", seasonId = "s$n")
    private fun ep(n: Int) = DetailsRoute("e$n", show = "show")

    @Test fun nextEpisodesTakeThePagesPlace() { open(ep(3), ep(4), ep(5)); assertEquals(listOf("e5"), open()) }

    @Test fun theShowsPageStaysBeneath() {
        open(show, season(2), ep(3), ep(4))
        assertEquals(listOf("show", "e4"), open())
        open(show)
        assertEquals(listOf("show"), open())
    }

    @Test fun otherTitlesAreSteps() {
        open(DetailsRoute("a"), DetailsRoute("b"), DetailsRoute("c"))
        assertEquals(listOf("a", "b", "c"), open())
        open(DetailsRoute("a"))
        assertEquals(listOf("a"), open())
        open(DetailsRoute("a"))
        assertEquals(listOf("a"), open())
    }

    /** A rewatch's or a group's page has more in its address (a colon, a slash), and is found again all the same. */
    @Test fun openedFromSomewhere() {
        open(show.copy(group = "run/1 & 2", playlist = "rewatch:show"), ep(1).copy(group = "run/1 & 2", playlist = "rewatch:show"), ep(2).copy(group = "run/1 & 2", playlist = "rewatch:show"))
        assertEquals(listOf("show", "e2"), open())
        open(show.copy(group = "run/1 & 2", playlist = "rewatch:show"))
        assertEquals(listOf("show"), open())
    }

    @Test fun nothingUnderAPlayerCloses() {
        open(ep(1)); go(Player); open(ep(2))
        assertEquals(listOf("e1", "player", "e2"), open())
    }

    @Test fun aPersonsPageIsPassedOnTheWayBack() {
        open(DetailsRoute("a")); go(PersonRoute("p", "Ana")); open(DetailsRoute("b"))
        assertEquals(listOf("a", "person", "b"), open())
        open(DetailsRoute("a"))
        assertEquals(listOf("a"), open())
    }

    /** An episode opened by its id alone says whose it is once read; its show's page then hears of its season. */
    @Test fun pagesSayWhatTheyShow() {
        open(show, DetailsRoute("e9"))
        compose.runOnUiThread { nav.noteShown(nav.currentBackStackEntry!!, "show", "s3") }
        open(ep(10))
        assertEquals(listOf("show", "e10"), open())
        open(show)
        assertEquals("s3", nav.currentBackStackEntry!!.lastSeason().value)
    }
}
