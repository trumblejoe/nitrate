package dev.nitrate.tv.ui.components

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Fades a scrolling list out at the top and bottom wherever there's more to scroll to, so text cut by
 * the list's edge reads as "more this way" instead of sliced (the usual TV practice). Put it on the
 * scrolling container itself, with its [state] (a `ScrollState` or `LazyListState`); [reversed] for one laid out from the bottom.
 */
fun Modifier.fadingEdges(state: ScrollableState, size: Dp = 48.dp, reversed: Boolean = false): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = size.toPx().coerceAtMost(this.size.height / 3)
        if (if (reversed) state.canScrollForward else state.canScrollBackward) drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = fade),
            blendMode = BlendMode.DstIn,
        )
        if (if (reversed) state.canScrollBackward else state.canScrollForward) drawRect(
            Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = this.size.height - fade, endY = this.size.height),
            blendMode = BlendMode.DstIn,
        )
    }
