package dev.nitrate.showviews.look

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import dev.nitrate.core.look.AppTheme
import dev.nitrate.core.look.Drench
import dev.nitrate.core.look.ThemeTokens

/**
 * Drench's moving colour (core `look/Drench`), drawn the same way in both apps. Pages report the
 * colour of the title in front with [DrenchFrom] (the latest page to report wins, so a details page
 * over Home leads until it closes); each app's theme asks [rememberDrenched] for its tokens. The
 * first theme in the tree holds the [DrenchState]; nested themes (dark pages, dialogs) share it.
 */
class DrenchState {
    private val reports = mutableStateListOf<Pair<Any, Color?>>()
    val colour: Color? get() = reports.lastOrNull()?.second

    fun report(key: Any, colour: Color?) {
        val at = reports.indexOfFirst { it.first === key }
        if (at >= 0) { if (reports[at].second != colour) reports[at] = key to colour } else reports.add(key to colour)
    }

    fun drop(key: Any) { reports.removeAll { it.first === key } }
}

val LocalDrench = staticCompositionLocalOf<DrenchState?> { null }

/** The page's title colour for Drench (null: none in front, Drench's own wine). Nothing happens in other themes. */
@Composable
fun DrenchFrom(colour: Color?) {
    val state = LocalDrench.current ?: return
    val key = remember { Any() }
    SideEffect { state.report(key, colour) }
    DisposableEffect(state) { onDispose { state.drop(key) } }
}

/**
 * [base] as drawn now: in Drench, its surfaces in the hue of the title in front, once focus has rested
 * a moment (so scrolling past titles doesn't wash the screen) and eased in; any other theme, [base].
 */
@Composable
fun rememberDrenched(theme: AppTheme, base: ThemeTokens, state: DrenchState?): ThemeTokens {
    if (state == null || !Drench.moves(theme) || base.light) return base
    val target = state.colour ?: Color(base.ground)
    var settled by remember { mutableStateOf(target) }
    LaunchedEffect(target) {
        kotlinx.coroutines.delay(250)
        settled = target
    }
    val eased by animateColorAsState(settled, tween(700), label = "drench")
    return remember(eased, base) { Drench.drenched(base, eased.toArgb().toLong() and 0xFFFFFFFFL) }
}
