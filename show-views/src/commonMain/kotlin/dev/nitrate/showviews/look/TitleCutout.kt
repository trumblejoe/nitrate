package dev.nitrate.showviews.look

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import dev.nitrate.core.themes.TitleTreatment
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A title theme's cutout (the title's ClearArt) standing on its page, drawn with a [treatment]
 * coloured from the title's colour [glow] (core `themes/TitleTreatment`): duotone, halftone with an
 * ink outline, a rim light, speed lines behind it, or embers rising round it. The cutout and its
 * treatment are drawn into a layer of their own, so they're drawn once, not every frame, with no
 * blur (which older Android TVs don't have); only the embers move, in their own layer, and [still]
 * (Easy mode, Reduce motion) holds them where they are. Nothing shows until the picture has loaded,
 * then it fades in; a picture that fails to load shows nothing. Decoration only: screen readers skip it.
 */
@Composable
fun TitleCutout(
    url: String,
    glow: Color?,
    modifier: Modifier = Modifier,
    treatment: TitleTreatment = TitleTreatment.RIM_LIGHT,
    alignment: Alignment = Alignment.BottomEnd,
    rim: Dp = 6.dp,
    still: Boolean = false,
) {
    val painter = rememberAsyncImagePainter(url)
    val state by painter.state.collectAsState()
    val loaded = state is AsyncImagePainter.State.Success
    val shown by animateFloatAsState(if (loaded) 1f else 0f, tween(FadeMs), label = "cutout")
    if (state is AsyncImagePainter.State.Error) return
    val colour = glow ?: Color.White
    val light = lerp(colour, Color.White, 0.35f)
    Box(modifier.graphicsLayer { alpha = shown }) {
        if (treatment == TitleTreatment.SPEED_LINES) Box(Modifier.matchParentSize().drawBehind { speedLines(lerp(colour, Color.White, 0.6f).copy(alpha = 0.16f)) })
        Box(
            Modifier.matchParentSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .then(if (treatment == TitleTreatment.HALFTONE) Modifier.drawWithContent { drawContent(); halftone(rim.toPx() * 1.5f) } else Modifier),
        ) {
            when (treatment) {
                TitleTreatment.RIM_LIGHT, TitleTreatment.PARTICLES -> rimOf(painter, light, rim, alignment, if (treatment == TitleTreatment.PARTICLES) 0.7f else 1f)
                TitleTreatment.HALFTONE, TitleTreatment.SPEED_LINES -> rimOf(painter, Color(0xFF0A0A0A), rim * 0.45f, alignment, 3f)
                TitleTreatment.DUOTONE -> Unit
            }
            Image(
                painter, null, contentScale = ContentScale.Fit, alignment = alignment,
                colorFilter = if (treatment == TitleTreatment.DUOTONE) duotone(lerp(colour, Color.Black, 0.72f), lerp(colour, Color.White, 0.82f)) else null,
                modifier = Modifier.matchParentSize(),
            )
        }
        if (treatment == TitleTreatment.PARTICLES) Embers(lerp(colour, Color(0xFFFFC266), 0.55f), still, Modifier.matchParentSize())
    }
}

/** Copies of the cutout tinted to [colour] round its edge: a soft outer ring and a brighter inner one, [strength] times as strong. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.rimOf(painter: Painter, colour: Color, rim: Dp, alignment: Alignment, strength: Float) {
    for (ring in Rings) for (step in 0 until Steps) {
        val angle = step * (2 * PI / Steps)
        Image(
            painter, null, contentScale = ContentScale.Fit, alignment = alignment,
            colorFilter = ColorFilter.tint(colour.copy(alpha = (ring.alpha * strength).coerceAtMost(1f)), BlendMode.SrcIn),
            modifier = Modifier.matchParentSize().offset(rim * ring.reach * cos(angle).toFloat(), rim * ring.reach * sin(angle).toFloat()),
        )
    }
}

/** Two colours, dark to light, by the picture's brightness; transparency kept. */
private fun duotone(dark: Color, light: Color): ColorFilter {
    fun row(d: Float, l: Float) = floatArrayOf((l - d) * 0.2126f, (l - d) * 0.7152f, (l - d) * 0.0722f, 0f, d * 255f)
    return ColorFilter.colorMatrix(ColorMatrix(row(dark.red, light.red) + row(dark.green, light.green) + row(dark.blue, light.blue) + floatArrayOf(0f, 0f, 0f, 1f, 0f)))
}

/** Printed dots over what's drawn so far, only where it's drawn (the cutout and its outline). */
private fun DrawScope.halftone(step: Float) {
    val dot = Color(0x8C000000)
    val r = step * 0.26f
    var y = 0f
    var row = 0
    while (y < size.height) {
        var x = if (row % 2 == 0) 0f else step / 2
        while (x < size.width) { drawCircle(dot, r, Offset(x, y), blendMode = BlendMode.SrcAtop); x += step }
        y += step * 0.87f; row++
    }
}

/** Thin wedges out from behind the cutout, fading toward the edges. */
private fun DrawScope.speedLines(colour: Color) {
    val centre = Offset(size.width * 0.6f, size.height * 0.45f)
    val reach = size.maxDimension * 1.2f
    val count = 72
    for (i in 0 until count) {
        val a = i * (2 * PI / count) + (i % 3) * 0.01
        val w = 0.006 + (i % 4) * 0.003
        val path = Path().apply {
            moveTo(centre.x, centre.y)
            lineTo(centre.x + (reach * cos(a - w)).toFloat(), centre.y + (reach * sin(a - w)).toFloat())
            lineTo(centre.x + (reach * cos(a + w)).toFloat(), centre.y + (reach * sin(a + w)).toFloat())
            close()
        }
        drawPath(path, colour)
    }
}

/** Embers rising round the cutout, read only while drawing, so only this layer redraws as they move. */
@Composable
private fun Embers(colour: Color, still: Boolean, modifier: Modifier) {
    val sparks = remember { List(EmberCount) { i -> Spark(seed(i, 1), seed(i, 2), 0.4f + seed(i, 3) * 0.6f, 2f + seed(i, 4) * 4f) } }
    val time: State<Float> = if (still) remember { mutableFloatStateOf(0.35f) } else {
        rememberInfiniteTransition(label = "embers").animateFloat(0f, 1f, infiniteRepeatable(tween(EmberLoopMs, easing = LinearEasing), RepeatMode.Restart), label = "embers")
    }
    Box(modifier.drawBehind {
        val t = time.value
        for (s in sparks) {
            val y = ((s.y - t * s.speed) % 1f + 1f) % 1f
            val x = s.x + 0.02f * sin((t * 6f + s.x * 10f).toDouble()).toFloat()
            val fade = (minOf(y, 1f - y) * 4f).coerceIn(0f, 1f)
            val at = Offset(size.width * (0.25f + x * 0.75f), size.height * y)
            drawCircle(colour.copy(alpha = 0.25f * fade), s.size.dp.toPx() * 2.4f, at)
            drawCircle(colour.copy(alpha = 0.9f * fade), s.size.dp.toPx() * 0.6f, at)
        }
    })
}

private class Spark(val x: Float, val y: Float, val speed: Float, val size: Float)

/** A fixed spread for each ember (the same every time, so a still frame is always the same). */
private fun seed(i: Int, salt: Int): Float {
    var h = i * 374761393 + salt * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
}

private class Ring(val reach: Float, val alpha: Float)

/** The rim: a soft outer ring and a brighter inner one. */
private val Rings = listOf(Ring(1f, 0.18f), Ring(0.5f, 0.32f))
private const val Steps = 8
private const val FadeMs = 600
private const val EmberCount = 28
private const val EmberLoopMs = 14_000

/**
 * The treatment for this visit to [ownerId]'s title (core `themes/TitleThemeVisits`): the show's own
 * choice from [choices] when it has one, else a different one from last time. Kept while [visit] is
 * the same (saved with the page, so coming back from the player is the same visit).
 */
@Composable
fun rememberTitleTreatment(choices: dev.nitrate.android.themes.TitleThemeChoices?, ownerId: String, visit: Any = ownerId): TitleTreatment {
    val flow = remember(choices, ownerId) { choices?.choice(ownerId) ?: kotlinx.coroutines.flow.flowOf(dev.nitrate.core.themes.TitleThemeChoice()) }
    val choice by flow.collectAsState(dev.nitrate.core.themes.TitleThemeChoice())
    val name = androidx.compose.runtime.saveable.rememberSaveable(visit, choice.treatment) { dev.nitrate.core.themes.TitleThemeVisits.shared.next(ownerId, choice).name }
    return TitleTreatment.valueOf(name)
}

/**
 * The cutout this visit to [ownerId]'s title shows (core `themes/TitleThemeVisits.pose`): from its
 * ClearArt ([clearArt]) and the Companion's cutouts ([cutouts]), the next one after last time's.
 * Chosen once per [visit] (saved with the page); null with none, or while the Companion is asked
 * for the first time (up to three seconds).
 */
@Composable
fun rememberTitleCutout(cutouts: dev.nitrate.android.themes.TitleCutouts?, ownerId: String, clearArt: String?, visit: Any = ownerId): String? {
    var chosen by androidx.compose.runtime.saveable.rememberSaveable(visit) {
        androidx.compose.runtime.mutableStateOf((if (cutouts == null) emptyList() else cutouts.known(ownerId))?.let { dev.nitrate.core.themes.TitleThemeVisits.shared.pose(ownerId, dev.nitrate.core.themes.TitleThemes.pool(clearArt, it)) })
    }
    androidx.compose.runtime.LaunchedEffect(visit, cutouts) {
        if (chosen != null) return@LaunchedEffect
        val got = cutouts?.let { kotlinx.coroutines.withTimeoutOrNull(3_000) { it.get(ownerId) } }.orEmpty()
        chosen = dev.nitrate.core.themes.TitleThemeVisits.shared.pose(ownerId, dev.nitrate.core.themes.TitleThemes.pool(clearArt, got))
    }
    return chosen
}
