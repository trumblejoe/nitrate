package dev.nitrate.showviews.look

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.nitrate.core.look.AppTheme
import dev.nitrate.core.look.FocusMark
import dev.nitrate.core.look.SurfaceStyle
import dev.nitrate.core.look.ThemeTokens

/**
 * The theme in use, as each app draws it (the TV always its dark tokens, the phone light or dark):
 * provided by both apps' `NitrateTheme`, read here, by the shared views and by each app's own parts.
 */
val LocalThemeTokens = staticCompositionLocalOf { AppTheme.DEFAULT.darkTokens }

/**
 * How a card shows focus in a theme, as numbers each app hands to its own card (TV `Card`'s scale,
 * border and glow) or draws itself; what a frame can't say (bars, the traced frame, the jump) is
 * [focusMarkExtras]. Rest values are for themes whose cards are always edged (Poster board).
 */
class CardMark(
    val scale: Float,
    val frameWidth: Dp,
    val frameColor: Color,
    val restFrameWidth: Dp,
    val restFrameColor: Color,
    val glowRadius: Dp,
    val glowColor: Color,
    /** Whether [focusMarkExtras] draws something too. */
    val extras: Boolean,
)

/** A card's focus in theme [t]. */
fun cardMark(t: ThemeTokens): CardMark {
    val focus = Color(t.focus)
    val none = Color.Transparent
    val w = t.focusWidth.dp
    return when (t.focusMark) {
        // A glow of the focus colour, a fine frame and a little growth.
        FocusMark.GLOW -> CardMark(1.05f, 2.dp, focus.copy(alpha = 0.85f), 0.dp, none, 20.dp, focus.copy(alpha = 0.5f), extras = false)
        // A solid frame and a small lift.
        FocusMark.FRAME -> CardMark(1.03f, w, focus, 0.dp, none, 0.dp, none, extras = false)
        // Cards framed in the focus colour (buttons fill: the apps' colour schemes).
        FocusMark.FILL -> CardMark(1.02f, w, focus, 0.dp, none, 0.dp, none, extras = false)
        // Nothing round the picture: a bar of ink beneath it.
        FocusMark.INVERT -> CardMark(1f, 0.dp, none, 0.dp, none, 0.dp, none, extras = true)
        // A thin ink frame, and the focus colour's bar beneath.
        FocusMark.UNDERLINE -> CardMark(1f, 1.dp, Color(t.ink), 0.dp, none, 0.dp, none, extras = true)
        // A fine frame drawn round it, with a gap.
        FocusMark.DRAWN -> CardMark(1f, 0.dp, none, 0.dp, none, 0.dp, none, extras = true)
        // Always outlined; focus jumps up and left and the shadow grows.
        FocusMark.JUMP -> CardMark(1f, t.lineWidth.dp, Color(t.line), t.lineWidth.dp, Color(t.line), 0.dp, none, extras = true)
    }
}

/**
 * What a frame can't draw of a theme's focus mark, animated in and out with [focused]: Editorial's
 * ink bar and Paper's red one under the card, Velvet's frame tracing itself round it, Poster board's
 * jump and growing hard shadow. Nothing for the other marks. Put it on the focusable itself,
 * outside any clip; [shape] is its corners.
 */
@Composable
fun Modifier.focusMarkExtras(focused: Boolean, shape: Shape, t: ThemeTokens = LocalThemeTokens.current): Modifier {
    val mark = t.focusMark
    if (!cardMark(t).extras) return this
    val progress by animateFloatAsState(if (focused) 1f else 0f, tween(if (mark == FocusMark.DRAWN) 320 else 160), label = "focusMark")
    val focus = Color(t.focus)
    val width = t.focusWidth.dp
    return when (mark) {
        FocusMark.INVERT, FocusMark.UNDERLINE -> {
            val bar = if (mark == FocusMark.INVERT) Color(t.ink) else focus
            drawWithContent {
                drawContent()
                if (progress > 0f) {
                    // Thin and close under the picture, clear of the title beneath; grows out from the middle.
                    val h = minOf(width, 3.dp).toPx()
                    val w = size.width * progress
                    drawRect(bar, topLeft = Offset((size.width - w) / 2f, size.height + 3.dp.toPx()), size = Size(w, h))
                }
            }
        }
        FocusMark.DRAWN -> drawWithContent {
            drawContent()
            if (progress > 0f) traced(shape, gap = 5.dp.toPx(), fraction = progress, color = focus, stroke = maxOf(1.dp.toPx(), width.toPx()))
        }
        FocusMark.JUMP -> {
            val rest = Color(t.raisedHigh)
            graphicsLayer {
                translationX = -6.dp.toPx() * progress
                translationY = -6.dp.toPx() * progress
            }.drawBehind {
                // At rest a short grey shadow (4 dp); focused, it grows to the theme's focus width from the card and turns the focus colour.
                val off = 4.dp.toPx() + (width.toPx() - 4.dp.toPx()) * progress
                val outline = shape.createOutline(size, layoutDirection, this)
                translate(off, off) { drawPath(Path().apply { addOutline(outline) }, lerp(rest, focus, progress)) }
            }
        }
        else -> this
    }
}

/** [fraction] of the outline of [shape] grown by [gap] all round, drawn from its top left. */
private fun DrawScope.traced(shape: Shape, gap: Float, fraction: Float, color: Color, stroke: Float) {
    val grown = Size(size.width + gap * 2, size.height + gap * 2)
    val path = Path().apply { addOutline(shape.createOutline(grown, layoutDirection, this@traced)) }
    val measure = PathMeasure().apply { setPath(path, true) }
    val piece = Path()
    measure.getSegment(0f, measure.length * fraction, piece, true)
    translate(-gap, -gap) { drawPath(piece, color, style = Stroke(stroke)) }
}

/** Which side an open panel's line goes on (Editorial draws lines, not boxes). */
enum class OpenSide { TOP, START }

/**
 * The edge of a panel, sheet or raised part in a theme ([SurfaceStyle]), over whatever fills it:
 * Glass its light glass edge ([glassEdge], top to bottom), a solid panel a fine line, Editorial a
 * single line on [openSide] and no box, Velvet a double line (the theme's line, then the accent
 * inside it), Poster board a thick outline.
 */
fun Modifier.surfaceEdge(t: ThemeTokens, shape: Shape, glassEdge: List<Color>, openSide: OpenSide = OpenSide.TOP): Modifier {
    val line = Color(t.line)
    return when (t.surfaceStyle) {
        SurfaceStyle.GLASS -> border(1.dp, Brush.verticalGradient(glassEdge), shape)
        SurfaceStyle.SOLID -> border(t.lineWidth.dp, line, shape)
        SurfaceStyle.OPEN -> drawBehind {
            val w = t.lineWidth.dp.toPx()
            when (openSide) {
                OpenSide.TOP -> drawRect(line, size = Size(size.width, w))
                OpenSide.START -> drawRect(line, size = Size(w, size.height))
            }
        }
        SurfaceStyle.RULED -> border(1.dp, line, shape).drawWithContent {
            drawContent()
            val inset = 4.dp.toPx()
            val inner = Size(size.width - inset * 2, size.height - inset * 2)
            val path = Path().apply { addOutline(shape.createOutline(inner, layoutDirection, this@drawWithContent)) }
            translate(inset, inset) { drawPath(path, Color(t.accent).copy(alpha = 0.55f), style = Stroke(1.dp.toPx())) }
        }
        SurfaceStyle.OUTLINED -> border(t.lineWidth.dp, line, shape)
    }
}

/**
 * Colours for words and fades over artwork and video, which stay light on dark in every theme so the
 * picture reads; the fade settles into the theme's own ground (Marquee's warm black, Velvet's plum)
 * rather than plain black. [video] keeps plain black, under a playing picture.
 */
object OnArt {
    val ink = Color.White
    val inkMuted = Color.White.copy(alpha = 0.8f)
    val inkQuiet = Color.White.copy(alpha = 0.6f)

    /**
     * The fade's colour, [alpha] of it. [dark] is the theme's dark tokens (`AppTheme.darkTokens`:
     * artwork always fades to dark, Paper to its twin's ink).
     */
    fun scrim(dark: ThemeTokens, alpha: Float, video: Boolean = false): Color =
        (if (video) Color.Black else Color(dark.ground)).copy(alpha = alpha)
}
