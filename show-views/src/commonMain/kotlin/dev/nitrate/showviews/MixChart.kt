package dev.nitrate.showviews

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.nitrate.core.playback.MixPoint

/** One line on a [MixChart]: what it reads from each point, and its colour. */
class MixLine(val color: Color, val value: (MixPoint) -> Double?)

/**
 * A Mix panel's chart, drawn the same in every app: time across (the whole title, unmarked: no
 * scene is named or picked out, so it spoils nothing), [lines] between [lo] and [hi], quiet grid
 * lines every [step], and dashed [references] (the title's own usual). A line breaks where a point
 * has nothing to say. Not focusable: [description] is what screen readers say for it.
 */
@Composable
fun MixChart(
    points: List<MixPoint>,
    lines: List<MixLine>,
    lo: Double,
    hi: Double,
    step: Double,
    references: List<Double>,
    grid: Color,
    reference: Color,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 140.dp,
) {
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        if (points.size < 2) return@Canvas
        val start = points.first().atMs.toFloat()
        val span = (points.last().atMs - points.first().atMs).coerceAtLeast(1).toFloat()
        fun x(p: MixPoint) = (p.atMs - start) / span * size.width
        fun y(v: Double) = ((hi - v.coerceIn(lo, hi)) / (hi - lo) * size.height).toFloat()
        var g = lo
        while (g <= hi + 1e-9) {
            drawLine(grid, Offset(0f, y(g)), Offset(size.width, y(g)), strokeWidth = 1.dp.toPx())
            g += step
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
        for (r in references) drawLine(reference, Offset(0f, y(r)), Offset(size.width, y(r)), strokeWidth = 1.dp.toPx(), pathEffect = dash)
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        for (line in lines) {
            val path = Path()
            var pen = false
            for (p in points) {
                val v = line.value(p)
                if (v == null) {
                    pen = false
                    continue
                }
                if (pen) path.lineTo(x(p), y(v)) else path.moveTo(x(p), y(v))
                pen = true
            }
            drawPath(path, line.color, style = stroke)
        }
    }
}
