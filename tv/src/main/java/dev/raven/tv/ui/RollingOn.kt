package dev.raven.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.composable
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.core.model.MediaItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * From Play to the player, and from one player to the next (Up Next, a session's part): the checks
 * before a play can take a moment, or ask something. A dark page opens at once meanwhile
 * ([RollingOnRoute]): a press is answered straight away, and between two players the page the first
 * was opened from never shows. Whatever then opens takes the dark page's place
 * ([inPlace]); when nothing does (turned down, or Back), it closes and leaves that page.
 */
class RollingOn(
    private val nav: NavController,
    /** Back was pressed before the next player opened: a Live Group Session it was opening for is left. */
    private val onGivenUp: () -> Unit = {},
) {
    private var work: Job? = null
    private var givenUp: () -> Unit = onGivenUp

    /** What is opening, named on the dark page; null: not known yet. */
    internal var title by mutableStateOf<String?>(null)
        private set
    private var onScreen: CompletableDeferred<Unit>? = null

    /** The dark page opened last has been on screen. */
    internal val drawn get() = onScreen?.isCompleted == true

    /**
     * Waits until the dark page has been drawn once. Every play waits for this before its checks:
     * quick ones would otherwise put the player in its place unseen, and the page Play was pressed
     * on stayed there, still, for as long as the player took to build.
     */
    suspend fun shown() {
        withTimeoutOrNull(DRAWN_WITHIN_MS) { onScreen?.await() }
    }

    internal fun nowOnScreen() { onScreen?.complete(Unit) }

    private fun cover(what: String?, options: NavOptionsBuilder.() -> Unit = {}) {
        title = what
        onScreen = CompletableDeferred()
        nav.navigate(RollingOnRoute, options)
    }

    /** Runs [play] (a play through the guards), behind the dark page when a player is open. */
    fun play(play: () -> Job?) {
        if (nav.currentBackStackEntry?.destination?.hasRoute(PlayerRoute::class) != true) { play(); return }
        cover(null) { popUpTo<PlayerRoute> { inclusive = true } }
        givenUp = onGivenUp
        work = play()
    }

    /**
     * Runs [play], which plays [item], behind the dark page, from any page; already behind it (an Up Next's play), just
     * runs it. [onGivenUp]: Back was pressed before the player opened.
     */
    fun open(item: MediaItem, onGivenUp: () -> Unit, play: () -> Job?): Job? {
        if (nav.currentBackStackEntry?.destination?.isPlayer() == true) {
            title = item.displayTitle
            return play()
        }
        cover(item.displayTitle)
        givenUp = onGivenUp
        return play().also { work = it }
    }

    /** Once the play has opened something or come to nothing (or there is none, as after a restart): closes if still showing. */
    internal suspend fun finish() {
        work?.join()
        close()
    }

    /** Back: the play is given up. */
    internal fun giveUp() {
        work?.cancel()
        givenUp()
        close()
    }

    private fun close() {
        if (nav.currentBackStackEntry?.destination?.hasRoute(RollingOnRoute::class) == true) nav.popBackStack()
    }

    companion object {
        /** Drawing takes a frame; should none come (the app out of sight), the play goes on all the same. */
        private const val DRAWN_WITHIN_MS = 500L

        /** For everything a play opens: in place of the dark page, when it's there. */
        val inPlace: NavOptionsBuilder.() -> Unit = { popUpTo<RollingOnRoute> { inclusive = true } }
    }
}

/** The player is there at once, wherever it opens from (a queue or a channel has no dark page first): fading in left the old page showing while it was built. */
internal val playerEnters: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition? = { EnterTransition.None }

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
        // The frame after the one this page was drawn in.
        LaunchedEffect(Unit) { withFrameNanos { }; rolling.nowOnScreen() }
        BackHandler { rolling.giveUp() }
        // Holds focus, so the remote's keys reach nothing else.
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Box(Modifier.fillMaxSize().background(Color.Black).focusRequester(focus).focusable(), contentAlignment = Alignment.Center) {
            rolling.title?.let { Text(it, style = MaterialTheme.typography.headlineSmall, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 48.dp)) }
        }
    }
}
