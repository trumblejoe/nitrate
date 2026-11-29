package dev.nitrate.mobile.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
 * Fades a scrolling list out at the top and bottom wherever there's more to scroll to, so text cut
 * by its edge reads as "more this way" instead of sliced. Put it on the scrolling container itself.
 */
fun Modifier.fadingEdges(state: ScrollableState, size: Dp = 32.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = size.toPx().coerceAtMost(this.size.height / 3)
        if (state.canScrollBackward) drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = fade),
            blendMode = BlendMode.DstIn,
        )
        if (state.canScrollForward) drawRect(
            Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = this.size.height - fade, endY = this.size.height),
            blendMode = BlendMode.DstIn,
        )
    }

/** A vertical scroll with [fadingEdges]: the usual `verticalScroll(rememberScrollState())`, faded where there's more. */
@Composable
fun Modifier.fadingScroll(): Modifier {
    val state = rememberScrollState()
    return this.fadingEdges(state).verticalScroll(state)
}
