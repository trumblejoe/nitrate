package dev.nitrate.showviews.look

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import kotlin.math.cos
import kotlin.math.sin

/**
 * A title theme's cutout (the title's ClearArt) standing on its page, with a rim light in the
 * title's colour [glow]: tinted copies of the cutout round its edge, the cutout itself on top. The
 * whole is drawn into a layer of its own, so it's drawn once, not every frame, and needs no blur
 * (which older Android TVs don't have). Nothing shows until the picture has loaded, then it fades
 * in; a picture that fails to load shows nothing. Decoration only: screen readers skip it.
 */
@Composable
fun TitleCutout(url: String, glow: Color?, modifier: Modifier = Modifier, alignment: Alignment = Alignment.BottomEnd, rim: Dp = 6.dp) {
    val painter = rememberAsyncImagePainter(url)
    val state by painter.state.collectAsState()
    val loaded = state is AsyncImagePainter.State.Success
    val shown by animateFloatAsState(if (loaded) 1f else 0f, tween(FadeMs), label = "cutout")
    if (state is AsyncImagePainter.State.Error) return
    val light = lerp(glow ?: Color.White, Color.White, 0.35f)
    Box(modifier.graphicsLayer { alpha = shown; compositingStrategy = CompositingStrategy.Offscreen }) {
        for (ring in Rings) for (step in 0 until Steps) {
            val angle = step * (2 * kotlin.math.PI / Steps)
            Image(
                painter, null, contentScale = ContentScale.Fit, alignment = alignment,
                colorFilter = ColorFilter.tint(light.copy(alpha = ring.alpha), BlendMode.SrcIn),
                modifier = Modifier.matchParentSize().offset(rim * ring.reach * cos(angle).toFloat(), rim * ring.reach * sin(angle).toFloat()),
            )
        }
        Image(painter, null, contentScale = ContentScale.Fit, alignment = alignment, modifier = Modifier.matchParentSize())
    }
}

private class Ring(val reach: Float, val alpha: Float)

/** The rim light: a soft outer ring and a brighter inner one. */
private val Rings = listOf(Ring(1f, 0.18f), Ring(0.5f, 0.32f))
private const val Steps = 8
private const val FadeMs = 600
