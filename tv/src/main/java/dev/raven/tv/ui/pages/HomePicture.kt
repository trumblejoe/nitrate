package dev.raven.tv.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.raven.android.words.text
import dev.raven.core.effects.PageBackdrop
import dev.raven.core.model.ImageKind
import dev.raven.core.model.ItemKind
import dev.raven.android.AppContainer
import dev.raven.android.homeRows
import dev.raven.android.isSample
import dev.raven.android.sampleRows
import dev.raven.core.model.MediaItem
import dev.raven.core.rows.MediaRow
import dev.raven.core.pages.Atmosphere
import dev.raven.core.pages.CaptionCorner
import dev.raven.core.pages.CaptionSize
import dev.raven.core.pages.CardCorners
import dev.raven.core.pages.CardSpacing
import dev.raven.core.pages.CardTitles
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.PageArrangement
import dev.raven.core.pages.Steady
import dev.raven.core.pages.TvMenuStyle
import dev.raven.core.pages.cardPicture
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowSize
import dev.raven.core.rows.RowStyle
import dev.raven.tv.ui.components.LocalDisplayPrefs
import dev.raven.tv.ui.components.factsOf
import dev.raven.tv.ui.effects.EffectsLayer
import dev.raven.tv.ui.effects.PageBackground
import dev.raven.tv.ui.partners.plotOf
import dev.raven.tv.ui.partners.spoilerBlur
import dev.raven.tv.ui.partners.spoilerSafe
import dev.raven.tv.ui.theme.LocalThemeTokens
import dev.raven.tv.ui.theme.RavenTheme

/** A row in a [HomePicture]: its name, a few of its titles, and the look it comes with (null: by what's in it). */
internal class SampleRow(val title: String, val items: List<MediaItem>, val display: RowDisplay?)

/** What the pictures are drawn from: the page's own rows, spoiler-safe. */
internal class Sample(val rows: List<SampleRow>) {
    /** The title in front: the first with artwork. */
    val front: MediaItem? = rows.firstOrNull()?.items?.firstOrNull()
}

/** The page's first rows, or on a page of none, a few films. */
@Composable
internal fun rememberSample(scope: CustomizeScope, rows: RowsNow): Sample {
    val own = rows.all.filter { it.items.isNotEmpty() }
    val films = produceState(emptyList<MediaRow>(), own.isEmpty()) {
        // The page's rows can still be on their way: asked for only when there are none a moment later.
        if (own.isNotEmpty()) return@produceState
        kotlinx.coroutines.delay(600)
        value = scope.container.sampleRows()
    }.value
    return sampleOf(own.ifEmpty { films })
}

/** Home as it was last loaded, else a few films, where the page itself isn't there to ask; null while it's read. */
@Composable
internal fun rememberHomeSample(container: AppContainer): Sample? {
    val rows by produceState<List<MediaRow>?>(null, container.server.userId) { value = container.homeRows() }
    return rows?.let { sampleOf(it) }
}

@Composable
private fun sampleOf(rows: List<MediaRow>): Sample {
    val own = rows.take(3)
    val counts = own.map { it.items.take(8).size }
    val safe = spoilerSafe(own.flatMap { it.items.take(8) })
    var at = 0
    return Sample(own.mapIndexed { i, r -> SampleRow(r.title.text(), safe.subList(at, at + counts[i]).also { at += counts[i] }, r.defaultDisplay.takeUnless { r.isSample }) })
}

/**
 * Home with [prefs], as a picture: the user's own titles, in the look's theme, laid out as it says. Drawn at a TV's
 * size (960 × 540 dp) and shown as small as there's room for. Not the page itself, which is too much to have several of;
 * it says nothing to a screen reader, whose words are the choice's own.
 */
@Composable
internal fun HomePicture(scope: LookPlace, prefs: DisplayPrefs, stored: DisplayPrefs, sample: Sample) = BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clipToBounds().clearAndSetSemantics { }) {
    val scale = maxWidth / 960.dp
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density * scale, 1f), LocalDisplayPrefs provides prefs) {
        RavenTheme { Box(Modifier.requiredSize(960.dp, 540.dp)) { Home(scope, prefs, stored, sample) } }
    }
}

@Composable
private fun BoxScope.Home(scope: LookPlace, prefs: DisplayPrefs, stored: DisplayPrefs, sample: Sample) {
    val ground = MaterialTheme.colorScheme.background
    val server = scope.container.server
    val front = sample.front
    val steady = prefs.tvArrangement == PageArrangement.STEADY
    val wordsEnd = Steady.wordsEnd(prefs)
    Box(Modifier.fillMaxSize().background(ground))
    val art = front?.takeIf { !it.spoiler }?.let { server.backdropUrl(it, 640) ?: server.imageUrl(it, ImageKind.THUMB, 360) }
    PageBackground(Atmosphere.backdrop(prefs, scope.owner) ?: PageBackdrop.ARTWORK, art, clean = true, steadyEnd = wordsEnd)
    EffectsLayer(Atmosphere.theme(prefs, scope.owner), null, prefs.effects, at = 3f)
    // The words' side and the foot, shaded as a page's are.
    if (!steady) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        if (prefs.tvArrangement == PageArrangement.STACKED) listOf(ground.copy(alpha = 0.55f), ground.copy(alpha = 0.8f)) else listOf(Color.Transparent, ground.copy(alpha = 0.15f), ground.copy(alpha = 0.85f)),
    )))
    Menu(prefs)
    val rows = sample.rows
    if (front == null) return
    val rail = (prefs.tvMenu == TvMenuStyle.LEFT || prefs.tvMenu == TvMenuStyle.RIGHT) && prefs.tvRailStays
    val left = if (rail) 100.dp else 48.dp
    val top = if (prefs.tvMenu == TvMenuStyle.TOP) 64.dp else 36.dp
    fun look(r: SampleRow): RowDisplay = (prefs.rowLook
        ?: r.display.takeIf { stored.rowLook == null }
        ?: RowDisplay(if (r.items.first().kind == ItemKind.EPISODE) RowStyle.WIDE else RowStyle.POSTER)).normalized()
    when (prefs.tvArrangement) {
        PageArrangement.FULL_ART -> Caption(prefs, front, rows[0].title, Modifier.align(corner(prefs)).padding(start = left, end = 48.dp, top = top, bottom = 44.dp))
        // Running off the foot, as on the page.
        PageArrangement.STACKED -> Column(Modifier.padding(start = left, top = top).wrapContentHeight(Alignment.Top, unbounded = true), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Caption(prefs, front, null, Modifier, lines = 1)
            rows.take(2).forEachIndexed { i, r -> Cards(scope, prefs, r, look(r), front = i == 0) }
        }
        PageArrangement.ROWS -> {
            Caption(prefs, front, null, Modifier.align(if (corner(prefs) == Alignment.TopEnd || corner(prefs) == Alignment.BottomEnd) Alignment.TopEnd else Alignment.TopStart).padding(start = left, end = 48.dp, top = top), lines = 1)
            Box(Modifier.align(Alignment.BottomStart).padding(start = left, bottom = 34.dp)) { Cards(scope, prefs, rows[0], look(rows[0]), front = true) }
        }
        PageArrangement.STEADY -> Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = left, bottom = 34.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Caption(prefs, front, rows[0].title, Modifier.align(if (wordsEnd == true) Alignment.End else Alignment.Start).padding(end = 48.dp), lines = 1)
            Cards(scope, prefs, rows[0], Steady.display(look(rows[0]), prefs), front = true, named = false)
        }
    }
}

/** In Steady, a row without a look chosen for them all is wide cards without titles. */
private fun Steady.display(look: RowDisplay, prefs: DisplayPrefs): RowDisplay = if (prefs.rowLook != null) look else look.copy(style = RowStyle.WIDE, showTitles = false)

private fun corner(prefs: DisplayPrefs): Alignment = when (prefs.tvCaptionCorner) {
    CaptionCorner.TOP_LEFT -> Alignment.TopStart
    CaptionCorner.TOP_RIGHT -> Alignment.TopEnd
    CaptionCorner.BOTTOM_RIGHT -> Alignment.BottomEnd
    CaptionCorner.BOTTOM_CENTRE -> Alignment.BottomCenter
    else -> Alignment.BottomStart
}

/** The words about the title, larger than on the page so they can be told apart this small. */
@Composable
private fun Caption(prefs: DisplayPrefs, item: MediaItem, kicker: String?, modifier: Modifier, lines: Int = 2) {
    val big = when (prefs.tvCaptionSize) { CaptionSize.NORMAL -> 1f; CaptionSize.COMPACT -> 0.8f; CaptionSize.MINIMAL -> 0.7f }
    val centred = prefs.tvArrangement == PageArrangement.FULL_ART && prefs.tvCaptionCorner == CaptionCorner.BOTTOM_CENTRE
    val align = if (centred) TextAlign.Center else TextAlign.Start
    val ink = MaterialTheme.colorScheme.onBackground
    @Composable fun line(text: String, style: TextStyle, size: Float, color: Color, max: Int = 1) =
        Text(text, style = style.copy(fontSize = (size * big).sp, lineHeight = (size * big * 1.2f).sp), color = color, maxLines = max, overflow = TextOverflow.Ellipsis, textAlign = align)
    Column(modifier.width(700.dp), horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!kicker.isNullOrBlank()) line(kicker, MaterialTheme.typography.titleMedium, 20f, ink.copy(alpha = 0.8f))
        line(item.displayTitle, MaterialTheme.typography.displaySmall, 50f, ink)
        val facts = factsOf(item) + item.genres.orEmpty().take(2).takeIf { prefs.genres }.orEmpty()
        if (prefs.tvCaptionSize != CaptionSize.MINIMAL) {
            if (facts.isNotEmpty()) line(facts.joinToString(" · "), MaterialTheme.typography.titleMedium, 21f, ink.copy(alpha = 0.9f))
            item.tagline?.takeIf { prefs.tagline && it.isNotBlank() }?.let { line(it, MaterialTheme.typography.titleMedium, 20f, ink.copy(alpha = 0.8f)) }
            plotOf(item)?.let { line(it, MaterialTheme.typography.bodyLarge, 20f, ink.copy(alpha = 0.75f), lines) }
        }
    }
}

/** A row: its name and its cards, as many as run off the edge; [front]: its first card is the one in focus. */
@Composable
private fun Cards(scope: LookPlace, prefs: DisplayPrefs, row: SampleRow, look: RowDisplay, front: Boolean, named: Boolean = true) {
    val server = scope.container.server
    val tokens = LocalThemeTokens.current
    val poster = look.style == RowStyle.POSTER
    val size = when (look.size) { RowSize.SMALL -> 0.8f; RowSize.MEDIUM -> 1f; RowSize.LARGE -> 1.35f }
    val width: Dp = (if (poster) 112.dp else 236.dp) * size
    val shape = if (prefs.tvCardCorners == CardCorners.SQUARE) RectangleShape else RoundedCornerShape(tokens.cornerMedium.dp)
    val titled = if (poster) prefs.cardTitles == CardTitles.ALWAYS else look.showTitles && !look.logoCards
    val gap = when (prefs.tvCardSpacing) { CardSpacing.TIGHT -> 10.dp; CardSpacing.NORMAL -> 18.dp; CardSpacing.ROOMY -> 30.dp }
    val ink = MaterialTheme.colorScheme.onBackground
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (named && row.title.isNotBlank()) Text(row.title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 21.sp, lineHeight = 25.sp), color = ink, maxLines = 1)
        Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(gap)) {
            // Only those there's room for: each is a picture to load.
            row.items.take((900.dp / (width + gap)).toInt() + 1).forEachIndexed { i, own ->
                val item = prefs.cardPicture(own)
                Column(Modifier.width(width)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(if (poster) 2f / 3f else 16f / 9f).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
                        .then(if (front && i == 0) Modifier.border(5.dp, Color(tokens.focus), shape) else Modifier)) {
                        val url = if (poster) server.imageUrl(item, ImageKind.PRIMARY, 240) else server.imageUrl(item, ImageKind.THUMB, 240) ?: server.backdropUrl(item, 320) ?: server.imageUrl(item, ImageKind.PRIMARY, 240)
                        AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item))
                        if (look.logoCards && !poster) {
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
                            val logo = server.imageUrl(item, ImageKind.LOGO, 120).takeIf { prefs.logos }
                            if (logo != null) AsyncImage(logo, contentDescription = null, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, modifier = Modifier.align(Alignment.BottomStart).padding(12.dp).size(width * 0.6f, 44.dp))
                            else Text(item.displayTitle, style = MaterialTheme.typography.titleMedium.copy(fontSize = 22.sp), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(12.dp))
                        }
                    }
                    if (titled) Text(item.displayTitle, style = MaterialTheme.typography.titleSmall.copy(fontSize = 17.sp, lineHeight = 21.sp), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

/** Where the menu shows while browsing (a bar along the top, or icons kept at the side), as marks: its words are for later. */
@Composable
private fun BoxScope.Menu(prefs: DisplayPrefs) {
    val quiet = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
    val accent = MaterialTheme.colorScheme.primary
    when {
        prefs.tvMenu == TvMenuStyle.TOP -> Row(Modifier.align(Alignment.TopStart).fillMaxWidth().height(46.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)).padding(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(4) { Box(Modifier.size(72.dp, 9.dp).background(if (it == 0) accent else quiet, CircleShape)) }
        }
        (prefs.tvMenu == TvMenuStyle.LEFT || prefs.tvMenu == TvMenuStyle.RIGHT) && prefs.tvRailStays -> Column(
            Modifier.align(Alignment.TopStart).fillMaxHeight().width(60.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)).wrapContentHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(26.dp),
        ) { repeat(5) { Box(Modifier.size(20.dp).background(if (it == 0) accent else quiet, CircleShape)) } }
        else -> {}
    }
}
