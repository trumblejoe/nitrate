package dev.nitrate.showviews.look

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.text
import dev.nitrate.core.playback.SampleLine
import dev.nitrate.core.playback.SubtitleBackground
import dev.nitrate.core.playback.SubtitleEdge
import dev.nitrate.core.playback.SubtitleStyle
import dev.nitrate.core.playback.barsAround
import dev.nitrate.core.playback.sample

/** A widescreen film's height as a share of the 16:9 screen around it. */
private const val PICTURE = 0.744f

/** The letters' height as a share of the screen's, at 100%. */
private const val LETTERS = 0.052f

/**
 * Sample subtitles in [style] on a widescreen film, to scale: the size, place, colours and edges they
 * have on the screen, the black bars included. [font] is the typeface they're drawn in
 * ([dev.nitrate.core.playback.SubtitleSample.font]; null: the player's own). Decoration to a screen reader.
 */
@Composable
fun SubtitleSampleView(style: SubtitleStyle, font: FontFamily?, modifier: Modifier = Modifier) {
    val sample = style.sample()
    BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black).clearAndSetSemantics { }) {
        val high = maxHeight
        val bar = high * ((1 - PICTURE) / 2)
        // Dusk over hills: light sky and dark ground, so every colour is judged against both.
        Box(
            Modifier.offset(y = bar).fillMaxWidth().height(high * PICTURE).background(
                Brush.verticalGradient(0f to Color(0xFF39506E), 0.55f to Color(0xFFB98A6A), 0.62f to Color(0xFF4A4038), 1f to Color(0xFF20242A)),
            ),
        )
        val units = 10_000
        val top = (units * (1 - PICTURE) / 2).toInt()
        val placed = style.barsAround(units, top, units - 2 * top)
        val margin = if (sample.bottom.size > 1) placed.margin else placed.oneLine
        val fromBottom = (top - placed.below + margin).toFloat() / units
        val fromTop = (top - placed.above).toFloat() / units + 0.02f
        val size = with(LocalDensity.current) { (high * LETTERS * style.scale).toSp() }
        sample.top?.let { Line(it, style, font, size, Modifier.align(Alignment.TopCenter).padding(top = high * fromTop)) }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = high * fromBottom), horizontalAlignment = Alignment.CenterHorizontally) {
            sample.bottom.forEach { Line(it, style, font, size, Modifier) }
        }
    }
}

@Composable
private fun Line(line: SampleLine, style: SubtitleStyle, font: FontFamily?, size: androidx.compose.ui.unit.TextUnit, modifier: Modifier) {
    val box = when (style.background) {
        SubtitleBackground.NONE -> Color.Transparent
        SubtitleBackground.SHADED -> Color(0x99000000)
        SubtitleBackground.SOLID -> Color.Black
    }
    val px = with(LocalDensity.current) { size.toPx() }
    val bare = style.background == SubtitleBackground.NONE
    val base = TextStyle(
        fontSize = size * line.scale, lineHeight = size * 1.25f, fontFamily = font, textAlign = TextAlign.Center,
        fontStyle = if (line.italic) FontStyle.Italic else FontStyle.Normal,
    )
    val words = line.text.text()
    Box(modifier.background(box).padding(horizontal = 4.dp)) {
        // The outline drawn under the letters, as the players do.
        if (bare && style.edge == SubtitleEdge.OUTLINE) {
            BasicText(words, style = base.copy(color = Color.Black, drawStyle = Stroke(width = px * 0.16f, join = StrokeJoin.Round)))
        }
        val shadow = if (bare && style.edge == SubtitleEdge.SHADOW) Shadow(Color.Black, Offset(px * 0.07f, px * 0.07f), px * 0.06f) else null
        BasicText(words, style = base.copy(color = Color(line.colour), shadow = shadow))
    }
}
