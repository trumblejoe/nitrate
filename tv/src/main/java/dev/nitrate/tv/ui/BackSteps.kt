package dev.nitrate.tv.ui

import android.view.KeyEvent
import android.view.ViewConfiguration
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import dev.nitrate.core.details.DetailsTrail
import dev.nitrate.core.details.DetailsTrail.Stop

/** Kept with a details page: the show it turned out to belong to, and on a show's page the season last looked at from it. */
private const val SHOW = "trail_show"
private const val SEASON = "trail_season"

private fun DetailsRoute.stop(noted: String? = null) = Stop.Title(itemId, show ?: noted ?: itemId.takeIf { seasonId != null }, seasonId, group, playlist, collection)

private fun NavBackStackEntry.stop(): Stop = when {
    destination.hasRoute(DetailsRoute::class) -> toRoute<DetailsRoute>().stop(savedStateHandle.get<String>(SHOW))
    destination.hasRoute(PersonRoute::class) || destination.hasRoute(PlaylistRoute::class) || destination.hasRoute(LibraryRoute::class) -> Stop.List
    else -> Stop.Other
}

/** Opens a title's page so that Back goes to the last different title (core [DetailsTrail]). */
fun NavController.openDetails(route: DetailsRoute) {
    val trail = currentBackStack.value
    when (val step = DetailsTrail.step(trail.map { it.stop() }, route.stop())) {
        DetailsTrail.Step.Add -> navigate(route)
        is DetailsTrail.Step.Return -> if (step.index < trail.lastIndex) popBackStack(trail[step.index].toRoute<DetailsRoute>(), inclusive = false)
        is DetailsTrail.Step.Replace -> navigate(route) { popUpTo(trail[step.index].toRoute<DetailsRoute>()) { inclusive = true } }
    }
}

/** [entry]'s page shows [show]'s season [seasonId]: Back to the show's page opens it at that season. */
internal fun NavController.noteShown(entry: NavBackStackEntry, show: String, seasonId: String?) {
    entry.savedStateHandle[SHOW] = show
    if (seasonId == null) return
    val beneath = currentBackStack.value.takeWhile { it.id != entry.id }
    beneath.lastOrNull { it.destination.hasRoute(DetailsRoute::class) && it.toRoute<DetailsRoute>().let { r -> r.itemId == show && r.seasonId == null } }
        ?.savedStateHandle?.set(SEASON, seasonId)
}

/** The season last looked at from this show's page. */
internal fun NavBackStackEntry.lastSeason() = savedStateHandle.getStateFlow<String?>(SEASON, null)

/**
 * Holding Back goes Home, from any page (the owner's choice: a shortcut with no button of its own).
 * The activity hands it every Back key; once it has gone Home the rest of the hold is swallowed, so
 * letting go isn't a Back on Home as well. Where it can't go ([home] says no) Back is only Back.
 */
object HoldBack {
    internal var home: (() -> Boolean)? = null
    private var gone = false

    fun take(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) { gone = false; return false }
        if (gone) { if (event.action == KeyEvent.ACTION_UP) gone = false; return true }
        val held = event.action == KeyEvent.ACTION_DOWN && (event.isLongPress || event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout())
        if (held && home?.invoke() == true) gone = true
        return gone
    }
}
