package dev.raven.tv.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.raven.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.raven.core.model.MediaItem
import dev.raven.core.pages.CaptionSize

/**
 * The caption on a full-screen picture (rows one at a time, Artwork with its cards hidden, full-art pages), laid out like the
 * screensaver's: a small label in capitals (the row, and where in it), the title in bold (or its logo,
 * kept modest), then a quiet line or two, in a bottom corner, [end] = the right one. Pages alternate
 * the side from one title to the next, so nothing sits in one place and the picture shows.
 */
@Composable
fun ArtCaption(
    item: MediaItem,
    label: String?,
    end: Boolean,
    logoUrl: String?,
    modifier: Modifier = Modifier,
    showDetails: Boolean = true,
    showRatings: Boolean = true,
    showOverview: Boolean = true,
    /** The row's own caption size, else the page's. */
    size: CaptionSize = LocalDisplayPrefs.current.tvCaptionSize,
    /** Captioning a card of the Watching together row: only then does it say where everyone stands. */
    inTogetherRow: Boolean = LocalInTogetherRow.current,
    compact: Boolean = size != CaptionSize.NORMAL,
    /** Minimal: the logo (passed as [logoUrl] when the title has one) and facts, never a description. */
    minimal: Boolean = size == CaptionSize.MINIMAL,
    /** Centred along the bottom (Caption place: Bottom centre): every line centred. */
    centred: Boolean = false,
    /** In the Steady frame: the label quiet and as written, the title on one line in the frame's type, and the frame's width. */
    steady: Boolean = false,
    /** No card is shown beside this caption: it says "In progress" itself, where the row does ([LocalInProgressLabels]). */
    labelStarted: Boolean = false,
    /** The group's people are named above the cards with where each one is: the caption leaves that out. */
    peopleNamed: Boolean = false,
    /** Alone on the picture, with no page shade under it (full art, a row with its cards hidden): its own shade carries the words. */
    alone: Boolean = false,
    /** An arrow after the label: Up from here opens the names of what else the row can show. */
    more: Boolean = false,
    /** One short line under the label: something elsewhere in the row that won't wait. */
    note: String? = null,
) {
    val prefs = LocalDisplayPrefs.current
    val align = if (centred) Alignment.CenterHorizontally else if (end) Alignment.End else Alignment.Start
    val textAlign = if (centred) TextAlign.Center else if (end) TextAlign.End else TextAlign.Start
    // The caption box (`DisplayPrefs.tvCaptionBox`): the words on a dark, rounded box instead of a shade.
    val boxed = LocalDisplayPrefs.current.tvCaptionBox
    val pool = dev.raven.tv.ui.theme.scrim()
    Column(
        modifier.then(if (boxed) Modifier.background(CaptionBoxColor, MaterialTheme.shapes.large).padding(horizontal = 18.dp, vertical = 12.dp) else if (steady) Modifier else if (alone) Modifier.wordsShade(pool) else Modifier.wordsPool(pool))
            .widthIn(max = LabelWidth),
        horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
    ) {
        if (steady) SteadyKicker(label)
        else label?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(it.uppercase(), style = MaterialTheme.typography.labelLarge, letterSpacing = 1.5.sp, color = Color.White.copy(alpha = 0.75f), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = textAlign, modifier = Modifier.weight(1f, fill = false))
                if (more) androidx.tv.material3.Icon(androidx.compose.material.icons.Icons.Filled.KeyboardArrowUp, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(20.dp))
            }
        }
        note?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = textAlign) }
      // The label may run past the words below it (a long row name on one line); they keep to the caption's width.
      Column(Modifier.widthIn(max = if (steady) SteadyFrame.WordsWidth else captionWidth(compact)), horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)) {
        if (labelStarted) InProgressLabel(item, Modifier.padding(vertical = 2.dp))
        var logoFailed by androidx.compose.runtime.remember(logoUrl) { androidx.compose.runtime.mutableStateOf(false) }
        if (logoUrl != null && prefs.logos && !logoFailed) {
            AsyncImage(
                logoUrl, item.displayTitle, contentScale = ContentScale.Fit,
                onSuccess = { if (unreadableLogo(it)) logoFailed = true }, onError = { logoFailed = true },
                alignment = if (centred) Alignment.BottomCenter else if (end) Alignment.BottomEnd else Alignment.BottomStart,
                modifier = Modifier.padding(vertical = 4.dp).widthIn(max = if (compact) 220.dp else 300.dp).heightIn(max = if (compact) 56.dp else 76.dp),
            )
        } else if (steady) {
            SteadyTitle(item.displayTitle, align = textAlign, sizes = if (compact) SteadyTitleSizesCompact else SteadyTitleSizes)
        } else {
            Text(item.displayTitle, style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = Color.White,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = textAlign)
        }
        item.episodeLabel?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (showDetails) { if (steady) ItemMetaLine(item, showRatings = showRatings, color = steadyQuiet) else ItemMetaLine(item, showRatings = showRatings, color = Color.White.copy(alpha = 0.88f)) }
        // Everyone's progress comes last in the line: it wraps rather than being cut off, and in the Steady frame takes a line of the description's, so the title stays put.
        var standingLines by androidx.compose.runtime.remember(item.cardId) { androidx.compose.runtime.mutableStateOf(1) }
        groupStanding(item, inTogetherRow, people = !peopleNamed)?.let { st ->
            // The user's word in bold, then each partner's ("Behind · Kevin 2 ahead · Kim 1 behind"): on one line, else
            // the word (or the day) on a line and everyone under it, else, too many for that, running on.
            val word = st.word.text()
            val partners = st.partners.text()
            // On a break, what follows goes under it and where everyone stands under that.
            val stands = st.stands.text()
            var broken by androidx.compose.runtime.remember(word, partners) { androidx.compose.runtime.mutableStateOf<Boolean?>(if (stands.isNotEmpty()) true else null) }
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    append(androidx.compose.ui.text.AnnotatedString(word, androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)))
                    if (partners.isNotEmpty()) append((if (broken == true) "\n" else "  ·  ") + partners)
                },
                style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = textAlign,
                onTextLayout = {
                    standingLines = it.lineCount
                    if (broken == null && it.lineCount > 1 && partners.isNotEmpty()) broken = true
                    else if (broken == true && it.hasVisualOverflow) broken = false
                },
                color = if (st.bright) androidx.tv.material3.MaterialTheme.colorScheme.primary else Color(0xDDFFFFFF),
            )
            if (stands.isNotEmpty()) Text(stands, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = textAlign, color = Color(0xDDFFFFFF))
        }
        if (!compact && !minimal && showOverview) dev.raven.tv.ui.partners.plotOf(item)?.let {
            Text(it, style = if (steady) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium, maxLines = if (steady && standingLines > 1) 1 else 2, overflow = TextOverflow.Ellipsis,
                color = Color.White.copy(alpha = 0.8f), textAlign = textAlign, modifier = Modifier.padding(top = 2.dp))
        }
      }
    }
}

/** The logo a caption shows: always with the Minimal caption, else as [wanted]. */
@Composable
fun captionLogo(repository: dev.raven.core.MediaServer, item: MediaItem, wanted: Boolean = false, size: CaptionSize = LocalDisplayPrefs.current.tvCaptionSize): String? =
    if (wanted || size == CaptionSize.MINIMAL) repository.logoUrl(item) else null

/** How far a caption's label (the row's name and place) may run on one line, where there's room; past it, two lines. */
private val LabelWidth = 560.dp

/** How wide a caption may run: kept narrow so the picture shows. */
fun captionWidth(compact: Boolean): Dp = if (compact) 260.dp else 340.dp

/**
 * The screensaver's shade under a caption: along the bottom of a full-screen picture by default, or
 * along the [top]; [side] (start/end, null = the whole width) adds a shade from that edge for a caption
 * set beside a column of cards. [cards]: that column is on this side, its names on the picture, so the shade is
 * even across it.
 */
@Composable
fun ArtCaptionShade(modifier: Modifier = Modifier, top: Boolean = false, side: Boolean? = null, cards: Boolean = false) {
    // With the caption box the words carry their own contrast: the picture stays whole.
    if (LocalDisplayPrefs.current.tvCaptionBox) return
    val dark = dev.raven.tv.ui.theme.scrim(0.75f)
    // Reaching up past the caption's top line (its row label sits about 60% down), so the label stays
    // readable over light pictures too.
    val mid = dev.raven.tv.ui.theme.scrim(0.42f)
    // Each shade covers only the part of the screen it darkens (the rest of it was clear), drawn with
    // the same gradient over that part: the same look, a fraction of the screen for the TV to fill.
    // Along the bottom: clear down to 40%, the mid shade at 62%, dark at the edge (the top the same, mirrored at 60%).
    val reach = 0.6f
    val brush = if (top) Brush.verticalGradient(0f to dark, 0.38f / reach to mid, 1f to Color.Transparent)
    else Brush.verticalGradient(0f to Color.Transparent, (0.62f - 0.4f) / reach to mid, 1f to dark)
    Box(modifier.fillMaxSize()) {
        Box(Modifier.align(if (top) Alignment.TopCenter else Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(reach).background(brush))
        // From the side: clear across 60% of the width, then darkening to the edge.
        side?.let { end ->
            val b = if (cards) Brush.horizontalGradient(*(if (end) listOf(0f to Color.Transparent, 0.22f to dark, 1f to dark) else listOf(0f to dark, 0.78f to dark, 1f to Color.Transparent)).toTypedArray())
            else if (end) Brush.horizontalGradient(0f to Color.Transparent, 1f to dark.copy(alpha = 0.6f))
            else Brush.horizontalGradient(0f to dark.copy(alpha = 0.6f), 1f to Color.Transparent)
            Box(Modifier.align(if (end) Alignment.CenterEnd else Alignment.CenterStart).fillMaxHeight().fillMaxWidth(0.4f).background(b))
        }
    }
}

/**
 * A soft pool of shade just behind a caption's words, over the page's own shade, so they read over white or busy
 * artwork while the picture around them stays clear. It eases off past the words, so no edge shows.
 */
private fun Modifier.wordsPool(dark: Color): Modifier = drawBehind {
    val across = size.width * 0.72f + 48.dp.toPx()
    val down = size.height * 0.72f + 36.dp.toPx()
    val brush = Brush.radialGradient(*WordsPool.map { (out, alpha) -> out to dark.copy(alpha = alpha) }.toTypedArray(), center = center, radius = across)
    withTransform({ scale(1f, down / across, center) }) { drawCircle(brush, across, center) }
}

/**
 * The whole of the shade for words standing alone on a picture: even behind all of them, corners included, easing off
 * to nothing around them, so the rest of the picture keeps its own colours. Not under the caption box setting's words.
 */
internal fun Modifier.wordsShade(dark: Color): Modifier = drawBehind {
    // On whole pixels, so the pieces meet with no line between them.
    val across = kotlin.math.ceil(WordsEaseAcross.toPx())
    val down = kotlin.math.ceil(WordsEaseDown.toPx())
    val right = kotlin.math.ceil(size.width)
    val bottom = kotlin.math.ceil(size.height)
    val out = Array(WordsShade.size) { i -> WordsShade[i].let { (at, alpha) -> at to dark.copy(alpha = alpha) } }
    val back = Array(out.size) { i -> out[out.lastIndex - i].let { (at, c) -> 1f - at to c } }
    fun piece(brush: Brush, x: Float, y: Float, w: Float, h: Float) = drawRect(brush, Offset(x, y), Size(w, h))
    drawRect(out.first().second, Offset.Zero, Size(right, bottom))
    piece(Brush.verticalGradient(*back, startY = -down, endY = 0f), 0f, -down, right, down)
    piece(Brush.verticalGradient(*out, startY = bottom, endY = bottom + down), 0f, bottom, right, down)
    piece(Brush.horizontalGradient(*back, startX = -across, endX = 0f), -across, 0f, across, bottom)
    piece(Brush.horizontalGradient(*out, startX = right, endX = right + across), right, 0f, across, bottom)
    // The corners: a quarter of an oval each.
    for (x in listOf(0f, right)) for (y in listOf(0f, bottom)) withTransform({ scale(1f, down / across, Offset(x, y)) }) {
        piece(Brush.radialGradient(*out, center = Offset(x, y), radius = across), if (x == 0f) -across else x, if (y == 0f) -across else y, across, across)
    }
}

/** How far past the words their shade takes to ease off: long enough that it never looks like a box. */
private val WordsEaseAcross = 150.dp
private val WordsEaseDown = 84.dp

/** From the words' edge (0) outwards (1), curved at both ends so neither shows as a line. */
private val WordsShade = listOf(0f to 0.58f, 0.1f to 0.55f, 0.25f to 0.45f, 0.4f to 0.32f, 0.55f to 0.2f, 0.7f to 0.1f, 0.85f to 0.03f, 1f to 0f)

private val WordsPool = listOf(0f to 0.6f, 0.5f to 0.55f, 0.72f to 0.36f, 0.88f to 0.12f, 1f to 0f)

/**
 * The shade over the picture behind rows stacked down the page ([ArtCaptionShade] is for one caption): the summary's
 * at the top as ever, then an even one, as every row below has its own heading and names to read. Lighter over the
 * top right while a holiday's scene stands there, where the page has no words.
 */
@Composable
fun StackedRowsShade() {
    if (LocalDisplayPrefs.current.tvCaptionBox) return
    val stops = StackedShade.map { (at, alpha) -> at to dev.raven.tv.ui.theme.scrim(alpha) }.toTypedArray()
    if (dev.raven.tv.ui.effects.LocalThemeBehind.current?.scene != true) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(*stops)))
        return
    }
    val color = dev.raven.tv.ui.theme.scrim()
    // Small and stretched: cheaper on a slow TV than cutting it out of a layer the size of the screen.
    val shade = androidx.compose.runtime.remember(color) { sceneShade(color) }
    Box(Modifier.fillMaxSize().drawBehind {
        drawImage(shade, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium)
    })
}

/** [StackedShade] with a soft opening at the top right. */
private fun sceneShade(color: Color): androidx.compose.ui.graphics.ImageBitmap {
    val image = androidx.compose.ui.graphics.ImageBitmap(ShadeWide, ShadeTall)
    val area = Size(ShadeWide.toFloat(), ShadeTall.toFloat())
    androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), area) {
        drawRect(Brush.verticalGradient(*StackedShade.map { (at, alpha) -> at to color.copy(alpha = alpha) }.toTypedArray()))
        withTransform({ scale(1f, 0.62f, Offset(area.width * 0.81f, 0f)) }) {
            drawCircle(
                Brush.radialGradient(0f to Color.Black.copy(alpha = 0.8f), 0.55f to Color.Black.copy(alpha = 0.72f), 1f to Color.Transparent, center = Offset(area.width * 0.81f, area.height * 0.2f), radius = area.width * 0.28f),
                radius = area.width * 0.28f, center = Offset(area.width * 0.81f, area.height * 0.2f), blendMode = androidx.compose.ui.graphics.BlendMode.DstOut,
            )
        }
    }
    return image
}
private const val ShadeWide = 320
private const val ShadeTall = 180

private val StackedShade = listOf(0f to 0.75f, 0.3f to 0.62f, 0.5f to 0.56f, 1f to 0.68f)

/** The caption box's colour: dark enough for white words over any picture, the picture still seen through it. */
/** The caption box (Display → Caption box): the theme's ground, see-through, with the theme's large corners. */
val CaptionBoxColor: Color @androidx.compose.runtime.Composable get() = Color(dev.raven.tv.ui.theme.LocalThemeTokens.current.ground).copy(alpha = 0.65f)
