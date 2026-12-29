package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import dev.nitrate.core.details.DetailsTrail
import dev.nitrate.core.details.DetailsTrail.Stop
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.back_hold_home
import org.jetbrains.compose.resources.stringResource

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
fun NavController.noteShown(entry: NavBackStackEntry, show: String, seasonId: String?) {
    entry.savedStateHandle[SHOW] = show
    if (seasonId == null) return
    val beneath = currentBackStack.value.takeWhile { it.id != entry.id }
    beneath.lastOrNull { it.destination.hasRoute(DetailsRoute::class) && it.toRoute<DetailsRoute>().let { r -> r.itemId == show && r.seasonId == null } }
        ?.savedStateHandle?.set(SEASON, seasonId)
}

/** The season last looked at from this show's page. */
fun NavBackStackEntry.lastSeason() = savedStateHandle.getStateFlow<String?>(SEASON, null)

/** Straight to Home, closing every page over it; null where there's no app around the page. */
val LocalGoHome = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * A page's Back button: a press goes back a step, holding it goes Home (the owner's choice: a
 * shortcut with no button of its own). [onHome] null: only Back, for a page with changes to ask about.
 */
@Composable
internal fun BackButton(
    description: String, onBack: () -> Unit, modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current, container: Color = Color.Transparent, onHome: (() -> Unit)? = LocalGoHome.current,
) {
    Box(
        modifier.size(48.dp).clip(CircleShape).combinedClickable(
            role = Role.Button, onClick = onBack, onLongClick = onHome, onLongClickLabel = if (onHome != null) stringResource(Res.string.back_hold_home) else null,
        ).then(if (onHome != null) Modifier.secondaryClick(onHome) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(40.dp).background(container, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, description, tint = tint)
        }
    }
}
