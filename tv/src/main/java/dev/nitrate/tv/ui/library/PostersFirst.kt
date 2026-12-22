package dev.nitrate.tv.ui.library

import androidx.compose.ui.focus.focusProperties
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.words.text
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.JumpStop
import dev.nitrate.core.pages.LetterBarPlace

/** Posters first: how much of the next row shows at the foot of the page, so it's plain there's more. */
internal val NextRowPeek = 20.dp

/** The plain ground behind posters: near-black under a dark theme (as on the phone), the page's own colour under a light one. */
@Composable
internal fun plainGround(): Color {
    val bg = MaterialTheme.colorScheme.background
    return if (bg.luminance() < 0.5f) lerp(bg, Color.Black, 0.5f) else bg
}

/** Posters first: the focused title's name and facts on one line above the posters; whole facts only, those that don't fit left off. */
@Composable
internal fun FocusedTitleLine(shown: MediaItem?, side: Dp) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 34.dp).padding(horizontal = side),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (shown == null) return@Row
        Text(shown.displayTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        dev.nitrate.tv.ui.components.ItemMetaLine(shown)
    }
}

/**
 * Whether the titles are going by quickly: a direction held, or three presses each soon after the last.
 * [moving] stays on for a moment after the last one.
 */
internal class Hurry {
    var moving by mutableStateOf(false)
        internal set
    internal var tick by mutableIntStateOf(0)
    private var last = 0L
    private var run = 0

    /** A direction pressed (or repeating, [held]) at [at], the key's own time: a page slow to draw doesn't make quick presses look slow. */
    fun pressed(held: Boolean, at: Long) {
        run = if (at - last < SOON_MS) run + 1 else 1
        last = at
        if (held || run >= PRESSES) { moving = true; tick++ }
    }

    private companion object {
        const val SOON_MS = 450L
        const val PRESSES = 3
    }
}

@Composable
internal fun rememberHurry(): Hurry {
    val hurry = remember { Hurry() }
    LaunchedEffect(hurry.tick) {
        if (!hurry.moving) return@LaunchedEffect
        kotlinx.coroutines.delay(1_400)
        hurry.moving = false
    }
    return hurry
}

/**
 * Posters first: the jump bar over the page's margin, seen only while the titles go by quickly (with the
 * letter they're at, large, beside it) or while it has focus: Back from the posters, or ▶ past the last one.
 */
@Composable
internal fun BoxScope.JumpOverlay(
    place: LetterBarPlace, hurry: Hurry, stops: List<JumpStop>, current: String?,
    focus: FocusRequester, onFocused: (Boolean) -> Unit, onStop: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val left = place == LetterBarPlace.LEFT
    val margin = if (left) modifier.padding(start = 36.dp) else modifier.padding(end = 36.dp)
    JumpColumn(stops, current, focus, onFocused, onStop, margin.align(if (left) Alignment.CenterStart else Alignment.CenterEnd), overlay = true, showing = hurry.moving)
    val at = stops.indexOfFirst { it.key == current }
    // Decades and the like say themselves in full on the bar.
    if (at < 0 || !stops.all { it.short }) return
    val alpha by animateFloatAsState(if (hurry.moving) 1f else 0f, label = "letter")
    if (alpha == 0f) return
    val down = (at + 0.5f) / stops.size * 2f - 1f
    Box(
        Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd).fillMaxHeight().padding(vertical = 28.dp)
            .then(if (left) Modifier.padding(start = 70.dp) else Modifier.padding(end = 70.dp)).graphicsLayer { this.alpha = alpha }.clearAndSetSemantics { },
        contentAlignment = BiasAlignment(0f, down),
    ) {
        Box(Modifier.size(64.dp).background(Color(0xEB0E1014), CircleShape), contentAlignment = Alignment.Center) {
            Text(stops[at].label.text(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}

/** True only while the app itself puts focus on a page ([enterPage]); set and read on the main thread, within one call. */
private var enteringPage = false

/**
 * Focus into a page (as it opens, after a section change, as the menu closes): on its titles, never on the letters
 * beside or above them, which would be found first ([notOnEntering]).
 */
internal fun androidx.compose.ui.focus.FocusRequester.enterPage(): Boolean {
    enteringPage = true
    return try { requestFocus() } finally { enteringPage = false }
}

/** Passed over when the app puts focus on the page; the remote's keys and Back reach it at any time. */
internal fun Modifier.notOnEntering(): Modifier = focusProperties { canFocus = !enteringPage }
