package dev.nitrate.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.composable
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * From one player to the next (Up Next, a session's part): the checks before a play can take a
 * moment, or ask something. The player gives way to a dark page meanwhile ([RollingOnRoute]), so the
 * page it was opened from never shows in between. Whatever then opens takes the dark page's place
 * ([inPlace]); when nothing does (turned down, or Back), it closes and leaves that page.
 */
class RollingOn(
    private val nav: NavController,
    /** Back was pressed before the next player opened: a Group Watch Session it was opening for is left. */
    private val onGivenUp: () -> Unit = {},
) {
    private var work: Job? = null

    /** Runs [play] (a play through the guards), behind the dark page when a player is open. */
    fun play(play: () -> Job?) {
        if (nav.currentBackStackEntry?.destination?.hasRoute(PlayerRoute::class) != true) { play(); return }
        nav.navigate(RollingOnRoute) { popUpTo<PlayerRoute> { inclusive = true } }
        work = play()
    }

    /** Once the play has opened something or come to nothing (or there is none, as after a restart): closes if still showing. */
    internal suspend fun finish() {
        work?.join()
        close()
    }

    /** Back: the play is given up. */
    internal fun giveUp() {
        work?.cancel()
        onGivenUp()
        close()
    }

    private fun close() {
        if (nav.currentBackStackEntry?.destination?.hasRoute(RollingOnRoute::class) == true) nav.popBackStack()
    }

    companion object {
        /** For everything a play opens: in place of the dark page, when it's there. */
        val inPlace: NavOptionsBuilder.() -> Unit = { popUpTo<RollingOnRoute> { inclusive = true } }
    }
}

/** A player is open, or about to be again: what waits for the player to close waits here too. */
internal fun NavDestination.isPlayer() = hasRoute(PlayerRoute::class) || hasRoute(RollingOnRoute::class)

/** [playersOpen]: counted as a player, so an update never installs in between (`AppContainer.busyPlaying`). */
internal fun NavGraphBuilder.rollingOnPage(rolling: RollingOn, playersOpen: MutableStateFlow<Int>) {
    // Dark at once, and until the next player is fully there: fading would let the app's background through.
    composable<RollingOnRoute>(enterTransition = { EnterTransition.None }, exitTransition = { ExitTransition.KeepUntilTransitionsFinished }) {
        DisposableEffect(Unit) {
            playersOpen.value++
            onDispose { playersOpen.value-- }
        }
        LaunchedEffect(Unit) { rolling.finish() }
        BackHandler { rolling.giveUp() }
        // Holds focus, so the remote's keys reach nothing else.
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Box(Modifier.fillMaxSize().background(Color.Black).focusRequester(focus).focusable())
    }
}
