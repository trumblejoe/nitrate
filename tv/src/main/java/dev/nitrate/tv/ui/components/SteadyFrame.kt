package dev.nitrate.tv.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.core.pages.Steady
import dev.nitrate.showviews.look.steadyFade

/*
 * The Steady frame (core `pages/Steady`), the same on a page of rows and a details page: where the words start
 * and how much room they have, the title's type, and the artwork fading in from the far top corner.
 */
object SteadyFrame {
    /** From the top of the screen to the words. */
    val WordsTop = 214.dp

    /** The words' room, whatever they are, so the cards or buttons under them never move. */
    val WordsHeight = 172.dp
    val WordsWidth = 420.dp

    /** The quiet line over the title. */
    val KickerHeight = 22.dp

    /** Under the words, before the cards or buttons. */
    val Gap = 6.dp

    /** Along the bottom of the screen: what comes next. */
    val NextHeight = 24.dp
    val NextFoot = 14.dp
}

/** The artwork's place in the frame: [picture] in the top corner away from the words ([wordsEnd]: they're on the right), fading into the page. [seeThrough] fades it out rather than into the page's colour, for a page whose ground isn't one flat colour. */
@Composable
fun SteadyArt(modifier: Modifier = Modifier, wordsEnd: Boolean = false, seeThrough: Boolean = false, picture: @Composable BoxScope.() -> Unit) {
    val ground = MaterialTheme.colorScheme.background
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier.align(if (wordsEnd) Alignment.TopStart else Alignment.TopEnd)
                .fillMaxWidth(Steady.ART_SHARE).fillMaxHeight(Steady.ART_SHARE)
                .steadyFade(ground.takeIf { !seeThrough }, wordsEnd),
            content = picture,
        )
    }
}

/** The focused title's picture in the frame, cross-fading as focus moves. */
@Composable
fun SteadyBackdrop(url: String?, wordsEnd: Boolean, modifier: Modifier = Modifier) {
    SteadyArt(modifier, wordsEnd) {
        HeldCrossfade(url, Modifier.fillMaxSize()) { target, loaded, layer ->
            AsyncImage(target, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                onSuccess = { loaded() }, onError = { loaded() }, modifier = layer.fillMaxSize())
        }
    }
}

/** The frame's quiet words (the line over the title, the facts, what's next): the page's own ink, a little softer, so they read on a coloured page too. */
val steadyQuiet: androidx.compose.ui.graphics.Color @Composable get() = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)

/** The quiet line over the title (the row's name, a film's genres); its room is kept when there's nothing to say, so the title never moves. */
@Composable
fun SteadyKicker(text: String?) {
    Box(Modifier.heightIn(min = SteadyFrame.KickerHeight), Alignment.CenterStart) {
        if (!text.isNullOrBlank()) Text(
            text, style = MaterialTheme.typography.titleMedium, color = steadyQuiet, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The title, bold in the app's own typeface: on one line as large as it fits, else smaller on two. */
@Composable
fun SteadyTitle(name: String, modifier: Modifier = Modifier, align: TextAlign? = null, sizes: List<Int> = SteadyTitleSizes) {
    val measurer = rememberTextMeasurer()
    val base = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em)
    fun at(size: Int) = base.copy(fontSize = size.sp, lineHeight = (size * 1.08f).sp)
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val one = sizes.firstOrNull { measurer.measure(name, at(it), maxLines = 1, softWrap = false).size.width <= room }
        Text(name, style = at(one ?: (sizes.last() - 6)), color = MaterialTheme.colorScheme.onBackground, maxLines = if (one != null) 1 else 2, overflow = TextOverflow.Ellipsis, textAlign = align)
    }
}

val SteadyTitleSizes = listOf(44, 36, 30)
val SteadyTitleSizesCompact = listOf(28, 24)

/** What's below, along the bottom of the screen: the next row's name with an arrow (words, never a stop). */
@Composable
fun SteadyNext(name: String?, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Row(modifier.heightIn(min = SteadyFrame.NextHeight), verticalAlignment = Alignment.CenterVertically) {
        if (name == null) return@Row
        Text(name, style = MaterialTheme.typography.titleSmall, color = steadyQuiet, maxLines = 1)
        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = steadyQuiet)
    }
}
