package dev.nitrate.showviews.look

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.nitrate.core.details.DetailsStyle
import dev.nitrate.core.details.DetailsTouch
import dev.nitrate.core.details.LookPages
import dev.nitrate.core.pages.Steady

/*
 * How every app draws a page in a look (core `details/DetailsStyle`, `details/LookPages`): the ground and its
 * drench, the shade where the words sit, the drift, the poster's glow, rating rings, a filmstrip's sprockets
 * and the button bar's arrangement. No Material and no words: each app sets its own type and buttons on these
 * (TV `details/DetailsLooks.kt`, phone `LookPage.kt`), so the TV, the phone, the iPhone and Windows match.
 */

object LookColours {
    /** The page's one bright button (Resume or Play) and the ink on it. */
    val BrightFace = Color(0xFFFFF6EA)
    val BrightInk = Color(0xFF14100C)

    /** The fill of every other button while not focused: dark glass, never see-through, so names read over any artwork. */
    val ButtonGlass = Color(0xFF0B0F14).copy(alpha = 0.62f)

    /** How far Resume has got, on its frame and the filmstrip. */
    val Progress = Color(0xFFFF9F43)

    /** A title card's studio line and rule. */
    val TitleCardGold = Color(0xFFD9B48A)
    val TitleCardTagline = Color(0xFFEFE3D2)

    /** Marquee capitals and the billing block. */
    val Marquee = Color(0xFFFFF7EA)
    val Presents = Color(0xFFE8CFAE)
    val BillingStars = Color(0xFFD9CDBB)
    val BillingCrew = Color(0xFFA89C8C)

    /** The rings: community and critics, on a faint track. */
    val CommunityRing = Color(0xFFFFC061)
    val CriticRing = Color(0xFFFF7A59)
    val RingTrack = Color.White.copy(alpha = 0.14f)

    /** Behind a poster, a frame or a filmstrip while its picture loads. */
    val PosterGround = Color(0xFF1A0C07)
    val FrameGround = Color(0xFF1A1310)
    val FilmGround = Color(0xFF050608)

    fun ring(kind: LookPages.RingKind): Color = if (kind == LookPages.RingKind.COMMUNITY) CommunityRing else CriticRing
}

/** The page's ground in a look: the theme's [background], or with Colour from the artwork, the title's own colour darkened. */
fun lookGround(style: DetailsStyle, tint: Color?, background: Color): Color =
    if (style.has(DetailsTouch.DRENCH) && tint != null) lerp(Color.Black, tint, 0.28f) else background

/** The drench's glow: the title's colour brightest near the title, fading into [ground]. */
fun Modifier.lookDrench(ground: Color, tint: Color): Modifier = drawBehind {
    drawRect(
        Brush.radialGradient(
            listOf(lerp(ground, tint, 0.55f), ground),
            center = Offset(size.width * 0.17f, size.height * 0.48f),
            radius = maxOf(size.width, size.height) * 0.78f,
        ),
    )
}

/** A shade drawn from core `LookPages.Shade` stops: vertical (top to bottom) or horizontal (start to end), in [ground]. */
fun shadeBrush(stops: List<Pair<Float, Float>>, ground: Color, vertical: Boolean): Brush {
    val colours = stops.map { (at, dark) -> at to (if (dark <= 0f) Color.Transparent else ground.copy(alpha = dark)) }.toTypedArray()
    return if (vertical) Brush.verticalGradient(*colours) else Brush.horizontalGradient(*colours)
}

/**
 * The shade over a look's artwork, dark only where the words sit. [faded] (0 to 1, read only in drawing, so it
 * never rebuilds the page) lifts it as the words fade out (Artwork first).
 */
fun Modifier.lookShade(layers: List<Pair<List<Pair<Float, Float>>, Boolean>>, ground: Color, faded: () -> Float = { 0f }): Modifier = drawBehind {
    val strength = 1f - (1f - LookPages.Shade.RESTING) * faded()
    layers.forEach { (stops, vertical) ->
        drawRect(shadeBrush(stops, ground, vertical), alpha = strength)
    }
}

/**
 * The Steady frame's fade over a picture in the page's far top corner (core `pages/Steady`): into [ground] on the
 * words' side ([wordsEnd]: the right) and at the foot. With no [ground] the picture itself fades out, over a ground
 * that isn't one flat colour (a drenched page).
 */
fun Modifier.steadyFade(ground: Color?, wordsEnd: Boolean = false): Modifier {
    val side = if (wordsEnd) Steady.ART_SIDE.map { (at, dark) -> 1f - at to dark }.reversed() else Steady.ART_SIDE
    // Just where the words are, a long low pool of shade from the words' edge.
    fun DrawScope.pool(shade: (Float) -> Color, blend: BlendMode) {
        val at = Offset(if (wordsEnd) size.width else 0f, size.height * Steady.WORDS_SHADE_AT)
        val brush = Brush.radialGradient(*Steady.WORDS_SHADE.map { (out, dark) -> out to shade(dark) }.toTypedArray(), center = at, radius = size.width * Steady.WORDS_SHADE_REACH)
        clipRect { withTransform({ scale(1f, Steady.WORDS_SHADE_TALL, at) }) { drawRect(brush, Offset(0f, -size.height * 2), Size(size.width, size.height * 6), blendMode = blend) } }
    }
    if (ground != null) return drawWithContent {
        drawContent()
        pool({ ground.copy(alpha = it) }, BlendMode.SrcOver)
        drawRect(shadeBrush(side, ground, vertical = false))
        drawRect(shadeBrush(Steady.ART_BOTTOM, ground, vertical = true))
    }
    fun kept(stops: List<Pair<Float, Float>>) = stops.map { (at, dark) -> at to Color.Black.copy(alpha = 1f - dark) }.toTypedArray()
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        pool({ Color.Black.copy(alpha = 1f - it) }, BlendMode.DstIn)
        drawRect(Brush.horizontalGradient(*kept(side)), blendMode = BlendMode.DstIn)
        drawRect(Brush.verticalGradient(*kept(Steady.ART_BOTTOM)), blendMode = BlendMode.DstIn)
    }
}

/** The artwork's slow drift (Moving artwork): its scale, between 1 and 1.08 over half a minute; 1 when [moving] is off. */
@Composable
fun rememberDrift(moving: Boolean): () -> Float {
    if (!moving) return { 1f }
    val drift = rememberInfiniteTransition(label = "drift")
    val scale = drift.animateFloat(1f, 1.08f, infiniteRepeatable(tween(30_000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
    return { scale.value }
}

/** The poster's glow in [tint]: a radial fade, not a blur (older TVs draw `Modifier.blur` as a hard box). */
fun Modifier.posterGlow(tint: Color?): Modifier = if (tint == null) this else drawBehind {
    val r = size.maxDimension * 0.85f
    drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.5f), tint.copy(alpha = 0.18f), Color.Transparent), center = center, radius = r), radius = r, center = center)
}

/** A rating ring: [share] of it filled in [colour] over a faint track, starting at the top. */
fun Modifier.ratingRing(share: Float, colour: Color, width: Dp = 4.dp): Modifier = drawBehind {
    val stroke = Stroke(width = width.toPx(), cap = StrokeCap.Round)
    val inset = width.toPx() / 2
    val box = Size(size.width - inset * 2, size.height - inset * 2)
    val at = Offset(inset, inset)
    drawArc(LookColours.RingTrack, 0f, 360f, false, at, box, style = stroke)
    drawArc(colour, -90f, 360f * share.coerceIn(0f, 1f), false, at, box, style = stroke)
}

/** A filmstrip's edge of sprocket holes. */
fun Modifier.sprockets(hole: Dp = 9.dp): Modifier = fillMaxWidth().height(6.dp).drawBehind {
    val w = hole.toPx()
    val colour = Color.White.copy(alpha = 0.14f)
    var x = 0f
    while (x < size.width) {
        drawRoundRect(colour, Offset(x, 0f), Size(w, size.height), CornerRadius(1.5f.dp.toPx()))
        x += w * 2
    }
}

/**
 * The looks' buttons, standing on their own over the page (no slab behind them: docs/design.md): Resume and
 * the buttons beside it, then what Play starts with on a line of its own under them ([beside]: on the same line,
 * a little apart, where there's room). [choicesInset] draws that line further out, so its words (not the glass
 * they take when focused) start where the buttons do. Laid out directly (no subcomposition), so Play is there to take focus as
 * the page opens.
 */
@Composable
fun LookButtonBar(
    centred: Boolean,
    choices: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    gap: Dp = 24.dp,
    lineGap: Dp = 10.dp,
    beside: Boolean = false,
    choicesInset: Dp = 0.dp,
    buttons: @Composable () -> Unit,
) {
    // Each side in a box of its own, so there are always two to measure (a page with no choices has an empty one).
    Layout({ Box { buttons() }; Box { choices() } }, modifier.then(if (centred) Modifier.wrapContentWidth() else Modifier.fillMaxWidth())) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val (b, c) = measurables.map { it.measure(loose) }
        val gapPx = gap.roundToPx(); val lineGapPx = lineGap.roundToPx()
        val max = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val any = c.width > 0
        val sameLine = beside && any && b.width + gapPx + c.width <= max
        val natural = when { !any -> b.width; sameLine -> b.width + gapPx + c.width; else -> maxOf(b.width, c.width) }
        val width = if (centred || !constraints.hasBoundedWidth) natural.coerceIn(constraints.minWidth, max) else max
        val height = if (sameLine || !any) maxOf(b.height, c.height) else b.height + lineGapPx + c.height
        layout(width, height) {
            val start = if (centred) (width - natural) / 2 else 0
            if (sameLine || !any) {
                b.placeRelative(start, (height - b.height) / 2)
                if (any) c.placeRelative(start + b.width + gapPx, (height - c.height) / 2)
            } else {
                b.placeRelative(if (centred) (width - b.width) / 2 else 0, 0)
                c.placeRelative(if (centred) (width - c.width) / 2 else -choicesInset.roundToPx(), b.height + lineGapPx)
            }
        }
    }
}

/**
 * Its children left to right, wrapping to a new line where the next doesn't fit, each line's children sharing
 * its middle ([centred]: each line centred). Children that take no room are left out.
 */
@Composable
fun LookWrapping(modifier: Modifier = Modifier, gap: Dp = 8.dp, lineGap: Dp = 6.dp, centred: Boolean = false, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }.filter { it.width > 0 }
        val gapPx = gap.roundToPx(); val lineGapPx = lineGap.roundToPx()
        val max = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val lines = mutableListOf<MutableList<Placeable>>()
        var x = 0
        placeables.forEach { p ->
            if (lines.isEmpty() || x + gapPx + p.width > max) { lines += mutableListOf(p); x = p.width }
            else { lines.last() += p; x += gapPx + p.width }
        }
        val widths = lines.map { l -> l.sumOf { it.width } + gapPx * (l.size - 1) }
        val heights = lines.map { l -> l.maxOf { it.height } }
        val width = if (centred && constraints.hasBoundedWidth) max else (widths.maxOrNull() ?: 0).coerceIn(constraints.minWidth, max)
        val height = (heights.sum() + lineGapPx * (lines.size - 1).coerceAtLeast(0)).coerceAtLeast(constraints.minHeight)
        layout(width, height) {
            var y = 0
            lines.forEachIndexed { i, l ->
                var px = if (centred) (width - widths[i]) / 2 else 0
                l.forEach { p -> p.placeRelative(px, y + (heights[i] - p.height) / 2); px += p.width + gapPx }
                y += heights[i] + lineGapPx
            }
        }
    }
}
