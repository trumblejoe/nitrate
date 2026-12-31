package dev.raven.tv.ui.effects

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.floor

/*
 * What the Dudeist holiday effects are drawn with. They were laid out on a page 1280 by 720, so the
 * pen works in those units whatever the screen: always 720 tall, and as wide as the page is.
 */

internal const val PI_F = PI.toFloat()
internal const val TURN = 2 * PI_F
internal const val TALL = 720f
internal const val LAID_OUT = 1280f

internal fun fr(x: Float) = x - floor(x)
internal fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
internal fun sm(a: Float, b: Float, x: Float): Float { val k = ((x - a) / (b - a)).coerceIn(0f, 1f); return k * k * (3 - 2 * k) }
internal fun rgb(hex: Int, a: Float = 1f) = Color(hex or (0xFF shl 24)).let { if (a >= 1f) it else it.copy(alpha = a.coerceAtLeast(0f)) }

// Kept by color, shared by scenes drawing on background threads at once.
private val lights = java.util.concurrent.ConcurrentHashMap<Int, Brush>()

internal class Pen(private val d: DrawScope) {
    private val unit = d.size.height / TALL
    /** The page's width in the pen's units (1280 on a whole 16:9 screen, less beside a menu). */
    val wide = if (unit > 0f) d.size.width / unit else LAID_OUT
    private val canvas get() = d.drawContext.canvas.nativeCanvas

    fun page(draw: Pen.() -> Unit) = at(0f, 0f, sx = unit) { draw() }

    fun at(x: Float, y: Float, turn: Float = 0f, sx: Float = 1f, sy: Float = sx, draw: () -> Unit) {
        val c = canvas
        val n = c.save()
        c.translate(x, y)
        if (turn != 0f) c.rotate(turn * 180f / PI_F)
        if (sx != 1f || sy != 1f) c.scale(sx, sy)
        draw()
        c.restoreToCount(n)
    }

    fun clipped(x: Float, y: Float, right: Float, bottom: Float, draw: () -> Unit) {
        val c = canvas
        val n = c.save()
        c.clipRect(x, y, right, bottom)
        draw()
        c.restoreToCount(n)
    }

    fun clipped(shape: Path.() -> Unit, draw: () -> Unit) {
        val c = canvas
        val n = c.save()
        c.clipPath(Path().apply(shape).asAndroidPath())
        draw()
        c.restoreToCount(n)
    }

    fun fill(brush: Brush, alpha: Float = 1f, blend: BlendMode = BlendMode.SrcOver, shape: Path.() -> Unit) =
        d.drawPath(Path().apply(shape), brush, alpha.coerceIn(0f, 1f), blendMode = blend)
    fun fill(hex: Int, alpha: Float = 1f, blend: BlendMode = BlendMode.SrcOver, shape: Path.() -> Unit) =
        d.drawPath(Path().apply(shape), rgb(hex), alpha.coerceIn(0f, 1f), blendMode = blend)

    fun line(brush: Brush, width: Float, alpha: Float = 1f, blend: BlendMode = BlendMode.SrcOver, cap: StrokeCap = StrokeCap.Round, shape: Path.() -> Unit) =
        d.drawPath(Path().apply(shape), brush, alpha.coerceIn(0f, 1f), Stroke(width, cap = cap, join = StrokeJoin.Round), blendMode = blend)
    fun line(hex: Int, width: Float, alpha: Float = 1f, blend: BlendMode = BlendMode.SrcOver, cap: StrokeCap = StrokeCap.Round, shape: Path.() -> Unit) =
        line(SolidColor(rgb(hex)), width, alpha, blend, cap, shape)
    /** A line through [points] (x, y, x, y…). */
    fun joints(hex: Int, width: Float, vararg points: Float) = line(hex, width) { through(*points) }

    fun oval(x: Float, y: Float, rx: Float, ry: Float, brush: Brush, alpha: Float = 1f, blend: BlendMode = BlendMode.SrcOver) {
        if (rx > 0f && ry > 0f) d.drawOval(brush, Offset(x - rx, y - ry), Size(rx * 2, ry * 2), alpha.coerceIn(0f, 1f), blendMode = blend)
    }
    fun oval(x: Float, y: Float, rx: Float, ry: Float, hex: Int, alpha: Float = 1f, turn: Float = 0f, blend: BlendMode = BlendMode.SrcOver) {
        if (rx <= 0f || ry <= 0f) return
        if (turn != 0f) at(x, y, turn) { oval(0f, 0f, rx, ry, hex, alpha, 0f, blend) }
        else d.drawOval(rgb(hex), Offset(x - rx, y - ry), Size(rx * 2, ry * 2), alpha.coerceIn(0f, 1f), blendMode = blend)
    }
    fun ring(x: Float, y: Float, rx: Float, ry: Float, hex: Int, width: Float, alpha: Float = 1f, from: Float = 0f, to: Float = TURN, turn: Float = 0f) =
        at(x, y, turn) { d.drawArc(rgb(hex), from * 180f / PI_F, (to - from) * 180f / PI_F, false, Offset(-rx, -ry), Size(rx * 2, ry * 2), alpha.coerceIn(0f, 1f), Stroke(width, cap = StrokeCap.Round)) }

    fun box(x: Float, y: Float, w: Float, h: Float, brush: Brush, alpha: Float = 1f, blend: BlendMode = BlendMode.SrcOver) =
        d.drawRect(brush, Offset(x, y), Size(w, h), alpha.coerceIn(0f, 1f), blendMode = blend)
    fun box(x: Float, y: Float, w: Float, h: Float, hex: Int, alpha: Float = 1f, blend: BlendMode = BlendMode.SrcOver) =
        d.drawRect(rgb(hex), Offset(x, y), Size(w, h), alpha.coerceIn(0f, 1f), blendMode = blend)
    fun rounded(x: Float, y: Float, w: Float, h: Float, r: Float, brush: Brush, alpha: Float = 1f) =
        d.drawRoundRect(brush, Offset(x, y), Size(w, h), androidx.compose.ui.geometry.CornerRadius(r), alpha.coerceIn(0f, 1f))
    fun rounded(x: Float, y: Float, w: Float, h: Float, r: Float, hex: Int, alpha: Float = 1f) =
        rounded(x, y, w, h, r, SolidColor(rgb(hex)), alpha)

    /** A soft light of [r] in [hex], squashed by [sy]; added to what's under it unless [blend] says otherwise. */
    fun light(x: Float, y: Float, r: Float, hex: Int, alpha: Float, sy: Float = 1f, blend: BlendMode = BlendMode.Plus) {
        if (alpha <= 0.003f || r <= 0.3f) return
        val brush = lights.getOrPut(hex) {
            val c = rgb(hex)
            Brush.radialGradient(0f to c, 0.35f to c.copy(alpha = 0.42f), 0.7f to c.copy(alpha = 0.1f), 1f to c.copy(alpha = 0f), center = Offset.Zero, radius = 1f)
        }
        at(x, y, 0f, r, r * sy) { d.drawCircle(brush, 1f, Offset.Zero, alpha.coerceIn(0f, 1f), blendMode = blend) }
    }
    fun shadow(x: Float, y: Float, r: Float, alpha: Float, sy: Float = 0.16f) = light(x, y, r, 0x000000, alpha, sy, BlendMode.SrcOver)

    /** [tex]'s column from [from], [w] wide, drawn along (ax, ay) and down (bx, by) from (x, y). */
    fun strip(tex: ImageBitmap, from: Int, w: Int, x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float, shade: Float) {
        val c = canvas
        val n = c.save()
        c.concat(android.graphics.Matrix().apply { setValues(floatArrayOf(ax / w, bx / tex.height, x, ay / w, by / tex.height, y, 0f, 0f, 1f)) })
        val more = minOf(w + 1, tex.width - from)
        d.drawImage(tex, androidx.compose.ui.unit.IntOffset(from, 0), androidx.compose.ui.unit.IntSize(more, tex.height), dstSize = androidx.compose.ui.unit.IntSize(more, tex.height))
        if (shade > 0f) box(0f, 0f, more.toFloat(), tex.height.toFloat(), 0x080612, shade.coerceAtMost(0.75f))
        else box(0f, 0f, more.toFloat(), tex.height.toFloat(), 0xFFE2B4, (-shade * 0.5f).coerceAtMost(0.35f))
        c.restoreToCount(n)
    }

    fun picture(p: ImageBitmap, x: Float, y: Float, w: Float, h: Float) = at(x, y, 0f, w / p.width, h / p.height) { d.drawImage(p) }

    /** [text] centered on (x, y), made smaller where it's wider than [room]. */
    fun words(text: String, x: Float, y: Float, size: Float, room: Float, hex: Int) {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = hex or (0xFF shl 24)
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD)
            textSize = size
        }
        val wide = paint.measureText(text)
        if (wide > room) paint.textSize = size * room / wide
        canvas.drawText(text, x, y, paint)
    }
}

internal fun DrawScope.pen(draw: Pen.() -> Unit) = Pen(this).page(draw)

internal fun Path.m(x: Float, y: Float) = moveTo(x, y)
internal fun Path.l(x: Float, y: Float) = lineTo(x, y)
internal fun Path.q(x1: Float, y1: Float, x: Float, y: Float) = quadraticTo(x1, y1, x, y)
internal fun Path.c(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = cubicTo(x1, y1, x2, y2, x, y)
/** Straight on through [p] (x, y, x, y…), starting there. */
internal fun Path.through(vararg p: Float) { for (i in p.indices step 2) if (i == 0) moveTo(p[0], p[1]) else lineTo(p[i], p[i + 1]) }
internal fun Path.shape(vararg p: Float) { through(*p); close() }
internal fun Path.oval(x: Float, y: Float, rx: Float, ry: Float) = addOval(androidx.compose.ui.geometry.Rect(x - rx, y - ry, x + rx, y + ry))

internal fun lin(x0: Float, y0: Float, x1: Float, y1: Float, vararg stops: Pair<Float, Color>): Brush = Brush.linearGradient(*stops, start = Offset(x0, y0), end = Offset(x1, y1))
internal fun across(x0: Float, x1: Float, vararg stops: Pair<Float, Int>): Brush = lin(x0, 0f, x1, 0f, *stops.solid())
internal fun down(y0: Float, y1: Float, vararg stops: Pair<Float, Int>): Brush = lin(0f, y0, 0f, y1, *stops.solid())
/** A round shading of [r] about (x, y), brightest towards ([dx], [dy]) from the middle. */
internal fun orb(x: Float, y: Float, r: Float, dx: Float, dy: Float, vararg stops: Pair<Float, Int>): Brush =
    Brush.radialGradient(*stops.solid(), center = Offset(x + dx * 0.7f, y + dy * 0.7f), radius = (r + kotlin.math.hypot(dx, dy) * 0.5f).coerceAtLeast(0.01f))
private fun Array<out Pair<Float, Int>>.solid() = Array(size) { this[it].first to rgb(this[it].second) }

/** A picture drawn once and kept, for what never changes (the rug, the city's windows). */
internal fun drawnOnce(w: Int, h: Int, draw: Pen.() -> Unit): Lazy<ImageBitmap> = lazy {
    ImageBitmap(w, h).also { b ->
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(b), Size(w.toFloat(), h.toFloat())) { Pen(this).draw() }
    }
}
