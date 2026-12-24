package dev.nitrate.tv.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.CaptionSize
import dev.nitrate.core.pages.Steady
import dev.nitrate.tv.ui.components.ArtCaption
import dev.nitrate.tv.ui.components.HeldCrossfade
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.components.SteadyFrame
import dev.nitrate.tv.ui.components.captionLogo

/*
 * A list of titles in the Steady frame (core `pages/Steady`, `BrowseView.STEADY`): the focused title's words
 * down one side, at the height Home and a film's page have them, its artwork fading in above them, the
 * list's buttons under them, and the posters filling the rest from top to bottom.
 */

/** From the screen's edge to the words. */
private val Edge = 58.dp
/** The words' width, and the side's: the edge and the words. */
private val SideWords = 282.dp
internal val SteadySideWidth = Edge + SideWords

/** Between the edge of the posters' side and the posters (room for a focused one to grow). */
internal val SteadyPostersSide = 14.dp
/** Above and below the posters. */
internal val SteadyPostersFoot = 12.dp
/** Above the posters (and the letters) when the clock is in their corner. */
internal val SteadyClockRoom = 40.dp

/** The focused title's artwork in the words' top corner, fading out before the words and the posters. */
@Composable
internal fun BoxScope.SteadyCorner(url: String?, wordsEnd: Boolean) {
    fun kept(stops: List<Pair<Float, Float>>) = stops.map { (at, shown) -> at to Color.Black.copy(alpha = shown) }.toTypedArray()
    val across = if (wordsEnd) Steady.CORNER_ACROSS.map { (at, shown) -> 1f - at to shown }.reversed() else Steady.CORNER_ACROSS
    HeldCrossfade(
        url,
        Modifier.align(if (wordsEnd) Alignment.TopEnd else Alignment.TopStart).fillMaxWidth(Steady.CORNER_WIDE).fillMaxHeight(Steady.CORNER_TALL)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(*kept(Steady.CORNER_DOWN)), blendMode = BlendMode.DstIn)
                drawRect(Brush.horizontalGradient(*kept(across)), blendMode = BlendMode.DstIn)
            },
    ) { target, loaded, layer ->
        AsyncImage(target, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            onSuccess = { loaded() }, onError = { loaded() }, modifier = layer.fillMaxWidth().fillMaxHeight())
    }
}

/**
 * The words' side of the frame: the page's name ([header], as every section has it) at the top, the words about
 * [shown] at the frame's height with [kicker] over them (or the page's own [words]), and [buttons] under them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SteadySide(repository: MediaServer, shown: MediaItem?, kicker: String?, wordsEnd: Boolean, header: @Composable () -> Unit, words: (@Composable () -> Unit)? = null, buttons: @Composable () -> Unit) {
    val size = LocalDisplayPrefs.current.tvCaptionSize
    Box(Modifier.width(SteadySideWidth).fillMaxHeight()) {
        // The header keeps the page's own margins either side: let it run past the words' width.
        Box(Modifier.wrapContentWidth(if (wordsEnd) Alignment.End else Alignment.Start, unbounded = true).width(if (wordsEnd) SideWords + Edge * 2 else SteadySideWidth + Edge)) { header() }
        Column(Modifier.padding(start = if (wordsEnd) 0.dp else Edge, end = if (wordsEnd) Edge else 0.dp, top = SteadyFrame.WordsTop)) {
            Box(Modifier.height(SteadyFrame.WordsHeight)) {
                if (words != null) words() else if (shown != null) ArtCaption(
                    shown, label = kicker, end = false, logoUrl = captionLogo(repository, shown, size = size),
                    size = size, compact = size != CaptionSize.NORMAL, steady = true,
                )
            }
            Box(Modifier.padding(top = SteadyFrame.Gap)) { buttons() }
        }
    }
}

/** The list's buttons under the words: on more lines when they don't fit on one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ButtonsWrapped(modifier: Modifier, content: @Composable () -> Unit) =
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
