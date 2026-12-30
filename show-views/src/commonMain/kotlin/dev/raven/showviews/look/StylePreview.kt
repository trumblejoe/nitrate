package dev.raven.showviews.look

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.raven.core.details.DetailsTop
import dev.raven.core.details.DetailsTouch
import dev.raven.core.look.AppTheme
import dev.raven.core.look.ThemeTokens
import dev.raven.core.pages.AppStyle
import dev.raven.core.pages.CaptionCorner
import dev.raven.core.pages.CardCorners
import dev.raven.core.pages.CardSpacing
import dev.raven.core.pages.CardTitles
import dev.raven.core.pages.DetailsLayout
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.PageArrangement
import dev.raven.core.pages.Steady
import dev.raven.core.pages.TvMenuStyle

/**
 * A style shown before it's picked (`docs/features/styles.md`): a small Home and a small film page side by
 * side, drawn in the style's theme (its dark tokens, as the TV and pages over artwork use) and laid out as
 * its settings say: Home's arrangement, captions, cards and menu; the film page's look. Pictures only, no
 * words ([own]: the user's theme, for a style that keeps it): the style's name and description sit beside it, so a screen reader reads those.
 */
@Composable
fun StylePreview(style: AppStyle, modifier: Modifier = Modifier, gap: Dp = 12.dp, own: AppTheme = AppTheme.GLASS) =
    StylePreview(style.settings, style.theme ?: own, modifier, gap)

/** The same of [p]'s own settings, in [theme]: what a user has now. */
@Composable
fun StylePreview(p: DisplayPrefs, theme: AppTheme, modifier: Modifier = Modifier, gap: Dp = 12.dp) {
    val t = theme.darkTokens
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap)) {
        Canvas(Modifier.weight(1f).aspectRatio(16f / 9f)) { screen(t) { home(p, t) } }
        Canvas(Modifier.weight(1f).aspectRatio(16f / 9f)) { screen(t) { film(p, t) } }
    }
}

/** The same small Home alone, for where one picture stands for the style until the user's own Home can be drawn. */
@Composable
fun StyleHome(style: AppStyle, modifier: Modifier = Modifier, own: AppTheme = AppTheme.GLASS) {
    val t = (style.theme ?: own).darkTokens
    Canvas(modifier.aspectRatio(16f / 9f)) { screen(t) { home(style.settings, t) } }
}

/** The sample title's artwork: a warm sky over a dark ground, the same in every style so only the style differs. */
private val ArtTop = Color(0xFFD9814A)
private val ArtMiddle = Color(0xFF7A3B4E)
private val ArtBottom = Color(0xFF1B1830)
private val PosterColours = listOf(Color(0xFF3F6FB5), Color(0xFFC0643A), Color(0xFF3E8F74), Color(0xFF8C4A9E), Color(0xFFB59A3A), Color(0xFF4E5D8C))

private fun c(argb: Long) = Color(argb)

/** The screen: its ground, its edge in the theme's line, clipped to a TV's corners. */
private fun DrawScope.screen(t: ThemeTokens, content: DrawScope.() -> Unit) {
    val r = CornerRadius(size.minDimension * 0.04f)
    drawRoundRect(c(t.ground), cornerRadius = r)
    content()
    drawRoundRect(c(t.line), cornerRadius = r, style = Stroke(width = 1.dp.toPx()))
}

private fun DrawScope.art(top: Float, height: Float, left: Float = 0f, width: Float = size.width) {
    drawRect(Brush.verticalGradient(listOf(ArtTop, ArtMiddle, ArtBottom), startY = top, endY = top + height), Offset(left, top), Size(width, height))
}

/** A line of words, as a bar in [colour]. */
private fun DrawScope.words(x: Float, y: Float, w: Float, h: Float, colour: Color) =
    drawRoundRect(colour, Offset(x, y), Size(w, h), CornerRadius(h / 2f))

/** A row of cards from [x] along [y], as many as fit; their corners, spacing and titles as the style has them. */
private fun DrawScope.cards(p: DisplayPrefs, t: ThemeTokens, x: Float, y: Float, cardH: Float, tall: Boolean = true) {
    val w = if (tall) cardH * 2f / 3f else cardH * 16f / 9f
    val gap = size.width * when (p.tvCardSpacing) { CardSpacing.TIGHT -> 0.008f; CardSpacing.NORMAL -> 0.016f; CardSpacing.ROOMY -> 0.03f }
    val corner = if (p.tvCardCorners == CardCorners.SQUARE) 0f else size.width * t.cornerMedium / 960f
    val titled = p.cardTitles == CardTitles.ALWAYS
    var at = x
    var i = 0
    while (at + w <= size.width) {
        drawRoundRect(PosterColours[i % PosterColours.size], Offset(at, y), Size(w, cardH), CornerRadius(corner))
        if (i == 0) drawRoundRect(c(t.focus), Offset(at, y), Size(w, cardH), CornerRadius(corner), style = Stroke(width = t.focusWidth.dp.toPx() * 0.6f))
        if (titled) words(at, y + cardH + cardH * 0.06f, w * 0.8f, cardH * 0.07f, c(t.inkMuted))
        at += w + gap
        i++
    }
}

/** The title's caption: a name and a facts line, in the corner the style puts them. */
private fun DrawScope.caption(p: DisplayPrefs, t: ThemeTokens, top: Float, bottom: Float) {
    val scale = when (p.tvCaptionSize) { dev.raven.core.pages.CaptionSize.NORMAL -> 1f; dev.raven.core.pages.CaptionSize.COMPACT -> 0.75f; dev.raven.core.pages.CaptionSize.MINIMAL -> 0.55f }
    val w = size.width * 0.3f * scale
    val h = size.height * 0.05f * scale
    val m = size.width * 0.05f
    val x = when (p.tvCaptionCorner) {
        CaptionCorner.TOP_RIGHT, CaptionCorner.BOTTOM_RIGHT -> size.width - m - w
        CaptionCorner.BOTTOM_CENTRE -> (size.width - w) / 2f
        else -> m
    }
    val y = when (p.tvCaptionCorner) { CaptionCorner.TOP_LEFT, CaptionCorner.TOP_RIGHT -> top + m * 0.6f; else -> bottom - h * 3.2f }
    words(x, y, w, h, c(t.ink))
    words(x + if (p.tvCaptionCorner == CaptionCorner.BOTTOM_CENTRE) w * 0.15f else 0f, y + h * 1.6f, w * 0.7f, h * 0.55f, c(t.inkMuted))
}

/** Where the menu shows while browsing: a bar along the top, or the rail kept at the side (the others show nothing until opened). */
private fun DrawScope.menu(p: DisplayPrefs, t: ThemeTokens): Pair<Float, Float> = when {
    p.tvMenu == TvMenuStyle.TOP -> {
        val h = size.height * 0.08f
        drawRect(c(t.raised), size = Size(size.width, h))
        repeat(4) { words(size.width * (0.05f + it * 0.1f), h * 0.4f, size.width * 0.07f, h * 0.2f, if (it == 0) c(t.accent) else c(t.inkMuted)) }
        0f to h
    }
    (p.tvMenu == TvMenuStyle.LEFT || p.tvMenu == TvMenuStyle.RIGHT) && p.tvRailStays -> {
        val w = size.width * 0.06f
        drawRect(c(t.raised), size = Size(w, size.height))
        repeat(5) { drawCircle(if (it == 0) c(t.accent) else c(t.inkMuted), w * 0.16f, Offset(w / 2f, size.height * (0.2f + it * 0.13f))) }
        w to 0f
    }
    else -> 0f to 0f
}

private fun DrawScope.home(p: DisplayPrefs, t: ThemeTokens) {
    val (left, top) = menu(p, t)
    val x = left + size.width * 0.05f
    when (p.tvArrangement) {
        PageArrangement.FULL_ART -> {
            art(top, size.height - top, left, size.width - left)
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, c(t.ground).copy(alpha = 0.85f)), startY = size.height * 0.45f, endY = size.height), Offset(left, top), Size(size.width - left, size.height - top))
            caption(p, t, top, size.height * 0.72f)
            cards(p, t, x, size.height * 0.74f, size.height * 0.2f, tall = false)
        }
        PageArrangement.ROWS -> {
            art(top, size.height * 0.55f, left, size.width - left)
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, c(t.ground)), startY = top + size.height * 0.3f, endY = top + size.height * 0.55f), Offset(left, top), Size(size.width - left, size.height * 0.55f))
            caption(p, t, top, top + size.height * 0.55f)
            words(x, size.height * 0.6f, size.width * 0.14f, size.height * 0.035f, c(t.ink))
            cards(p, t, x, size.height * 0.67f, size.height * 0.28f)
        }
        PageArrangement.STEADY -> {
            val end = p.tvCaptionCorner == CaptionCorner.BOTTOM_RIGHT
            steadyArt(t, top, left, end)
            val w = size.width * 0.3f
            val wx = if (end) size.width - size.width * 0.05f - w else x
            words(wx, size.height * 0.44f, w * 0.4f, size.height * 0.025f, c(t.inkMuted))
            words(wx, size.height * 0.5f, w, size.height * 0.065f, c(t.ink))
            words(wx, size.height * 0.61f, w * 0.75f, size.height * 0.028f, c(t.inkMuted))
            cards(p, t, x, size.height * 0.71f, size.height * 0.18f, tall = false)
            words(x, size.height * 0.94f, size.width * 0.1f, size.height * 0.025f, c(t.inkMuted))
        }
        PageArrangement.STACKED -> {
            val rowH = (size.height - top) / 3.1f
            repeat(3) { r ->
                val y = top + size.height * 0.05f + r * rowH
                words(x, y, size.width * 0.14f, rowH * 0.09f, c(t.ink))
                cards(p, t, x, y + rowH * 0.18f, rowH * if (p.cardTitles == CardTitles.ALWAYS) 0.62f else 0.72f, tall = r != 0)
            }
        }
    }
}

/** The Steady frame's artwork: in the far top corner, fading into the ground on the words' side and at its foot. */
private fun DrawScope.steadyArt(t: ThemeTokens, top: Float, left: Float, wordsEnd: Boolean) {
    val w = (size.width - left) * Steady.ART_SHARE
    val h = (size.height - top) * Steady.ART_SHARE
    val x = if (wordsEnd) left else size.width - w
    art(top, h, x, w)
    val clear = Steady.ART_SIDE.last().first * w
    val dark = c(t.ground)
    drawRect(Brush.horizontalGradient(if (wordsEnd) listOf(Color.Transparent, dark) else listOf(dark, Color.Transparent), startX = if (wordsEnd) x + w - clear else x, endX = if (wordsEnd) x + w else x + clear), Offset(x, top), Size(w, h))
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, dark), startY = top + h * Steady.ART_BOTTOM.first().first, endY = top + h), Offset(x, top), Size(w, h))
}

private fun DrawScope.buttons(t: ThemeTokens, x: Float, y: Float, h: Float) {
    words(x, y, h * 3.2f, h, Color(0xFFFFF6EA))
    repeat(3) { drawCircle(c(t.raisedHigh), h / 2f, Offset(x + h * 3.9f + it * h * 1.25f, y + h / 2f)) }
}

private fun DrawScope.film(p: DisplayPrefs, t: ThemeTokens) {
    val s = p.detailsStyle
    val m = size.width * 0.06f
    val h = size.height * 0.07f
    when {
        s.classic -> {
            art(0f, size.height)
            drawRect(Brush.horizontalGradient(listOf(c(t.ground), c(t.ground).copy(alpha = 0.2f)), endX = size.width * 0.7f))
            words(m, size.height * 0.3f, size.width * 0.34f, h, c(t.ink))
            words(m, size.height * 0.42f, size.width * 0.26f, h * 0.45f, c(t.inkMuted))
            words(m, size.height * 0.5f, size.width * 0.4f, h * 0.4f, c(t.inkMuted))
            buttons(t, m, size.height * 0.62f, h * 1.1f)
            if (p.detailsLayout == DetailsLayout.CATALOGUE) {
                val px = size.width * 0.62f
                drawRoundRect(c(t.raised).copy(alpha = 0.9f), Offset(px, size.height * 0.28f), Size(size.width * 0.32f, size.height * 0.46f), CornerRadius(t.cornerSmall.toFloat()))
                repeat(5) { words(px + m * 0.4f, size.height * (0.33f + it * 0.075f), size.width * (0.2f - it % 2 * 0.05f), h * 0.35f, c(t.inkMuted)) }
            }
        }
        s.top == DetailsTop.POSTER -> {
            val drench = s.has(DetailsTouch.DRENCH)
            if (drench) drawRect(Brush.verticalGradient(listOf(Color(0xFFB4532C), Color(0xFF5A2418))))
            else { art(0f, size.height); drawRect(c(t.ground).copy(alpha = 0.78f)) }
            val pw = size.width * 0.2f
            drawRoundRect(PosterColours[1], Offset(m, size.height * 0.12f), Size(pw, pw * 1.5f), CornerRadius(size.width * 0.01f))
            val tx = m + pw + m * 0.6f
            words(tx, size.height * 0.16f, size.width * 0.36f, h * if (s.title == dev.raven.core.details.DetailsTitleStyle.BILLING) 1.4f else 1f, c(t.ink))
            if (s.has(DetailsTouch.RINGS)) repeat(2) { drawCircle(if (it == 0) Color(0xFFF2B84B) else Color(0xFFF06A4E), h * 0.55f, Offset(tx + h * 0.6f + it * h * 2.2f, size.height * 0.36f), style = Stroke(h * 0.16f)) }
            words(tx, size.height * 0.46f, size.width * 0.4f, h * 0.4f, c(t.inkMuted))
            buttons(t, m, size.height * 0.68f, h * 1.1f)
            if (s.has(DetailsTouch.FACES)) repeat(5) { drawCircle(c(t.raisedHigh), h * 0.5f, Offset(m + h * 0.5f + it * h * 1.3f, size.height * 0.9f)) }
        }
        s.top == DetailsTop.LETTERBOX -> {
            drawRect(Color.Black, size = Size(size.width, size.height * 0.52f))
            art(size.height * 0.06f, size.height * 0.4f, m, size.width - 2 * m)
            val bw = size.width * 0.5f
            words((size.width - bw) / 2f, size.height * 0.6f, bw, h * 1.3f, c(t.ink))
            words((size.width - bw * 0.8f) / 2f, size.height * 0.75f, bw * 0.8f, h * 0.35f, c(t.inkMuted))
            buttons(t, (size.width - h * 1.1f * 7.6f) / 2f, size.height * 0.84f, h * 1.1f)
        }
        s.top == DetailsTop.STEADY -> {
            steadyArt(t, 0f, 0f, wordsEnd = false)
            words(m, size.height * 0.42f, size.width * 0.14f, h * 0.35f, c(t.inkMuted))
            words(m, size.height * 0.48f, size.width * 0.36f, h * 0.95f, c(t.ink))
            words(m, size.height * 0.6f, size.width * 0.26f, h * 0.35f, c(t.inkMuted))
            buttons(t, m, size.height * 0.73f, h * 1.1f)
        }
        s.top == DetailsTop.SIDE_PANEL -> {
            val panel = size.width * 0.35f
            val side = size.width * 0.03f
            drawRect(if (s.has(DetailsTouch.DRENCH)) Color(0xFF5A2418) else c(t.raised), size = Size(panel, size.height))
            art(0f, size.height * 0.64f, panel, size.width - panel)
            words(side, size.height * 0.12f, panel * 0.7f, h, c(t.ink))
            words(side, size.height * 0.27f, panel * 0.5f, h * 0.35f, c(t.inkMuted))
            words(side, size.height * 0.34f, panel * 0.76f, h * 0.35f, c(t.inkMuted))
            words(side, size.height * 0.58f, panel - 2 * side, h * 1.2f, Color(0xFFFFF6EA))
            repeat(4) { i -> val w = (panel - 2 * side) / 4.6f; words(side + i * w * 1.2f, size.height * 0.71f, w, h * 0.9f, c(t.raisedHigh)) }
            repeat(2) { words(side, size.height * (0.84f + it * 0.07f), panel - 2 * side, h * 0.35f, c(t.inkMuted)) }
            repeat(4) { val w = (size.width - panel) * 0.21f; words(panel + side + it * w * 1.1f, size.height * 0.74f, w, w * 0.56f, PosterColours[it]) }
        }
        s.top == DetailsTop.ARTWORK -> {
            art(0f, size.height)
            drawRect(Brush.horizontalGradient(listOf(c(t.ground).copy(alpha = 0.9f), Color.Transparent), endX = size.width * 0.6f))
            words(m, size.height * 0.22f, size.width * 0.18f, h * 0.35f, c(t.inkMuted))
            words(m, size.height * 0.3f, size.width * 0.42f, h * 0.9f, c(t.ink))
            words(m, size.height * 0.44f, size.width * 0.3f, h * 0.35f, c(t.inkMuted))
            buttons(t, m, size.height * 0.6f, h * 1.1f)
            if (s.has(DetailsTouch.FILMSTRIP)) repeat(5) { words(m + it * size.width * 0.17f, size.height * 0.8f, size.width * 0.15f, size.height * 0.12f, PosterColours[it]) }
        }
        else -> {
            // Full frame: the artwork fills the screen, the words and buttons along the bottom.
            art(0f, size.height)
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, c(t.ground).copy(alpha = 0.9f)), startY = size.height * 0.45f))
            words(m, size.height * 0.62f, size.width * 0.38f, h, c(t.ink))
            words(m, size.height * 0.74f, size.width * 0.3f, h * 0.4f, c(t.inkMuted))
            buttons(t, m, size.height * 0.82f, h * 1.1f)
        }
    }
}
