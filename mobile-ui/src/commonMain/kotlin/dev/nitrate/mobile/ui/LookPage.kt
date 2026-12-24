package dev.nitrate.mobile.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import dev.nitrate.mobile.ui.res.details_screen_back
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.details.DetailsLookFacts
import dev.nitrate.core.details.DetailsPart
import dev.nitrate.core.details.DetailsStyle
import dev.nitrate.core.details.DetailsTitleStyle
import dev.nitrate.core.details.DetailsTop
import dev.nitrate.core.details.DetailsTouch
import dev.nitrate.core.details.LookPages
import dev.nitrate.core.details.LookWords
import dev.nitrate.core.details.ResumeStyle
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.Person
import dev.nitrate.core.model.formatClock
import dev.nitrate.showviews.look.LookColours
import dev.nitrate.showviews.look.lookDrench
import dev.nitrate.showviews.look.lookShade
import dev.nitrate.showviews.look.posterGlow
import dev.nitrate.showviews.look.ratingRing
import dev.nitrate.showviews.look.rememberDrift
import dev.nitrate.showviews.look.sprockets

/*
 * The details-page looks other than Classic on the phone, tablet, iPhone and Windows (core `details/DetailsLooks`,
 * the same looks as the TV's): what's behind the page, the header in each top's arrangement (artwork, poster,
 * letterbox, the whole screen), the title in its style, Resume as the page's one bright button or the frame
 * where it was left, and the touches (rings, faces, filmstrip, billing block, Artwork first). The rules (what
 * plays, which picture is safe, the shades, the words) are core `LookPages`/`LookWords`, the drawing shared with
 * the TV is show-views `look/LookArt`; this file only places them at phone sizes.
 */

/** The page's ground in a look: the theme's background, or with Colour from the artwork, the title's own colour darkened. */
@Composable
internal fun lookGround(style: DetailsStyle, tint: Color?): Color =
    dev.nitrate.showviews.look.lookGround(style, tint, MaterialTheme.colorScheme.background)

/** Whether the look moves (Moving artwork, unless Easy mode or reduced motion holds pages still). */
@Composable
private fun moving(style: DetailsStyle): Boolean =
    style.has(DetailsTouch.MOTION) && !dev.nitrate.core.themes.TitleThemes.still(LocalDisplayPrefs.current)

/** The artwork behind a page in a look: the title's own, or an unseen episode's show's (never a blur). */
@Composable
internal fun lookArtUrl(item: MediaItem, server: MediaServer): String? =
    LookPages.safeArtUrl(item, server, item.kind == ItemKind.EPISODE && spoilerStill(item))

/**
 * A page in a look: its ground (with Colour from the artwork, drenched in the title's colour), and for the tops
 * that fill the screen with the artwork, the artwork behind everything, shaded where the words sit. [faded]
 * (Artwork first) lifts the shade with the words.
 */
@Composable
internal fun LookBackdrop(style: DetailsStyle, art: MediaItem, server: MediaServer, tint: Color?, modifier: Modifier = Modifier, faded: () -> Float = { 0f }, content: @Composable BoxScope.() -> Unit) {
    val ground = lookGround(style, tint)
    val drench = style.has(DetailsTouch.DRENCH) && tint != null
    Box(modifier.fillMaxSize().background(if (style.top == DetailsTop.LETTERBOX && !drench) Color.Black else ground)) {
        if (drench) Box(Modifier.fillMaxSize().lookDrench(ground, tint!!))
        if (style.top == DetailsTop.FULL_FRAME) {
            val url = lookArtUrl(art, server)
            val scale = rememberDrift(moving(style))
            if (url != null) AsyncImage(
                url, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale(); scaleY = scale(); transformOrigin = TransformOrigin(0.6f, 0.4f) },
            )
            Box(Modifier.fillMaxSize().lookShade(listOf(LookPages.Shade.NARROW_BOTTOM to true, LookPages.Shade.NARROW_TOP to true), ground, faded))
        } else if (style.top == DetailsTop.POSTER) {
            // The artwork behind the poster, full across the top and melting into the page below it (masked, so
            // there's no edge where it ends), with the title's colour still showing through when drenched.
            lookArtUrl(art, server)?.let {
                AsyncImage(
                    it, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxWidth().height(520.dp)
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen; alpha = if (drench) 0.55f else 0.75f }
                        .drawWithContent {
                            drawContent()
                            drawRect(Brush.verticalGradient(0f to Color.Black, 0.35f to Color.Black.copy(alpha = 0.7f), 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                        },
                )
            }
            // Shaded where the words sit, fading out with the picture so there's no edge where either ends.
            Box(Modifier.fillMaxWidth().height(520.dp).background(Brush.verticalGradient(0f to ground.copy(alpha = 0.15f), 0.6f to ground.copy(alpha = 0.45f), 1f to Color.Transparent)))
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalLookType provides lookTypeOf()) { content() }
    }
}

/**
 * The sizes of a look's words, one step apart under the title (docs/design.md, the TV's `LookType` at phone sizes):
 * the story, the facts (places, credits, history and what Play starts with alike), then the file's details; and
 * the facts' and details' strengths of the page's one ink.
 */
internal class LookType(
    val story: androidx.compose.ui.text.TextStyle,
    val fact: androidx.compose.ui.text.TextStyle,
    val file: androidx.compose.ui.text.TextStyle,
    val quiet: Color,
    val faint: Color,
)

/** Set by [LookBackdrop]; null on Classic, whose words keep the theme's sizes. */
internal val LocalLookType = compositionLocalOf<LookType?> { null }

/** Centre under the letterbox's band, for a line that wraps; null elsewhere. */
internal val LocalLookAlign = compositionLocalOf<TextAlign?> { null }

@Composable
private fun lookTypeOf(): LookType = MaterialTheme.typography.let {
    LookType(
        story = it.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.sp),
        fact = it.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        file = it.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
        quiet = Color.White.copy(alpha = 0.82f), faint = Color.White.copy(alpha = 0.66f),
    )
}

/** Between two of a look's lines, and the larger step from the words to everything to do. */
private val WordsGap = 10.dp
private val ActionsGap = 20.dp

/** The title's colour, for the poster's glow (set by the page). */
internal val LocalLookTint = compositionLocalOf<Color?> { null }

/**
 * How a page in a look is arranged by its top, whatever the page is (a title, a season, a collection, a
 * playlist): the words above ([words], told whether the title sits in the letterbox's band, when it leaves the
 * title out and is centred), then everything to do ([actions]). [wide] is the tablet's left column.
 */
@Composable
internal fun LookFrame(
    style: DetailsStyle,
    poster: MediaItem,
    art: MediaItem,
    server: MediaServer,
    wide: Boolean,
    title: @Composable () -> Unit,
    words: @Composable ColumnScope.(inBand: Boolean) -> Unit,
    actions: @Composable ColumnScope.() -> Unit,
    faded: () -> Float = { 0f },
) {
    val shown = Modifier.graphicsLayer { alpha = 1f - faded() }
    val top = Modifier.windowInsetsPadding(WindowInsets.statusBars)
    when (style.top) {
        DetailsTop.POSTER -> Column(Modifier.fillMaxWidth().then(top).padding(horizontal = ScreenPadding).padding(top = 56.dp)) {
            // The poster, glowing in the title's colour, centred over the words on a phone.
            Box(Modifier.fillMaxWidth(), Alignment.Center) { LookPoster(poster, server, LocalLookTint.current, if (wide) 200.dp else 170.dp) }
            Spacer(Modifier.height(18.dp))
            Column(verticalArrangement = Arrangement.spacedBy(WordsGap)) { words(false) }
            Spacer(Modifier.height(ActionsGap))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { actions() }
        }
        DetailsTop.LETTERBOX -> Column(Modifier.fillMaxWidth().then(top).padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            LookLetterbox(art, server) { title() }
            Column(Modifier.padding(horizontal = ScreenPadding), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ActionsGap)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { actions() }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(WordsGap)) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalLookAlign provides TextAlign.Center) { words(true) }
                }
            }
        }
        // The whole first screen is the picture (drawn behind the page); the words and buttons sit along its bottom.
        DetailsTop.FULL_FRAME -> BoxWithConstraints(Modifier.fillMaxWidth()) {
            val screen = dev.nitrate.mobile.platform.windowSizeDp().height
            Column(
                Modifier.fillMaxWidth().heightIn(min = if (wide) screen else screen - 24.dp).padding(horizontal = ScreenPadding).padding(top = 64.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(ActionsGap, Alignment.Bottom),
            ) {
                Column(shown, verticalArrangement = Arrangement.spacedBy(WordsGap)) { words(false) }
                Column(shown, verticalArrangement = Arrangement.spacedBy(12.dp)) { actions() }
            }
        }
        // The artwork across the top, moving where chosen, fading into the page under the title.
        else -> Column(Modifier.fillMaxWidth()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val height = if (wide) (maxWidth * 0.7f).coerceIn(260.dp, 440.dp) else (maxWidth * 1.1f).coerceIn(340.dp, 560.dp)
                val ground = lookGround(style, LocalLookTint.current)
                val scale = rememberDrift(moving(style))
                // Masked into the page rather than shaded to a colour, so it melts into whatever is behind
                // (the title's colour when drenched) with no edge where the picture ends.
                Box(
                    Modifier.fillMaxWidth().height(height)
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(Brush.verticalGradient(0.5f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                        },
                ) {
                    lookArtUrl(art, server)?.let {
                        AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale(); scaleY = scale(); transformOrigin = TransformOrigin(0.6f, 0.4f) })
                    }
                    Box(Modifier.fillMaxSize().lookShade(listOf(LookPages.Shade.NARROW_TOP to true), ground, faded))
                }
            }
            // The title rises into the artwork's foot, taking no room where it rose from.
            Column(
                Modifier.padding(horizontal = ScreenPadding).then(shown).layout { measurable, constraints ->
                    val placed = measurable.measure(constraints)
                    val rise = 64.dp.roundToPx()
                    layout(placed.width, (placed.height - rise).coerceAtLeast(0)) { placed.place(0, -rise) }
                },
                verticalArrangement = Arrangement.spacedBy(ActionsGap),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(WordsGap)) { words(false) }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { actions() }
            }
        }
    }
}

/** The poster, large, glowing in the title's colour. */
@Composable
internal fun LookPoster(item: MediaItem, server: MediaServer, tint: Color?, width: androidx.compose.ui.unit.Dp) {
    Box(Modifier.width(width).aspectRatio(2f / 3f)) {
        Box(Modifier.fillMaxSize().posterGlow(tint))
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(LookColours.PosterGround).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))) {
            server.imageUrl(item, ImageKind.PRIMARY, 720)?.let { AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
    }
}

/** The artwork (the title's own video playing silently where it has one) in a widescreen band, the title low on it. */
@Composable
internal fun LookLetterbox(item: MediaItem, server: MediaServer, title: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
        server.backdropUrl(item)?.let { AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.92f))))
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp, start = ScreenPadding, end = ScreenPadding)) { title() }
    }
}

/** The title in the look's type: the logo or bold name, a title card, a serif, or marquee capitals. */
@Composable
internal fun LookTitle(item: MediaItem, name: String, style: DetailsTitleStyle, logoUrl: String?, studio: String?, tagline: String?, centred: Boolean = false) {
    val align = if (centred) TextAlign.Center else null
    val across = if (centred) Alignment.CenterHorizontally else Alignment.Start
    when (style) {
        DetailsTitleStyle.PLAIN -> Column(horizontalAlignment = across, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            var logoFailed by remember(logoUrl) { mutableStateOf(false) }
            if (logoUrl != null && !logoFailed) AsyncImage(
                logoUrl, name, contentScale = ContentScale.Fit, alignment = if (centred) Alignment.BottomCenter else Alignment.BottomStart,
                onSuccess = { if (unreadableLogo(it)) logoFailed = true }, onError = { logoFailed = true },
                modifier = Modifier.fillMaxWidth(0.8f).heightIn(max = 100.dp),
            ) else Text(name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = align)
            tagline?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontStyle = FontStyle.Italic, color = Color.White.copy(alpha = 0.85f), textAlign = align) }
        }
        DetailsTitleStyle.BOLD -> Text(name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = align)
        DetailsTitleStyle.TITLE_CARD -> Column(horizontalAlignment = across) {
            studio?.let {
                Text(LookWords.studioLine(item, it).text().uppercase(), style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.3.em), color = LookColours.TitleCardGold, textAlign = align)
                Box(Modifier.padding(top = 8.dp).width(160.dp).height(1.dp).background(Brush.horizontalGradient(listOf(LookColours.TitleCardGold, Color.Transparent))))
            }
            Text(
                name.uppercase(), style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Light, letterSpacing = 0.16.em, fontSize = 32.sp, lineHeight = 38.sp),
                color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = align, modifier = Modifier.padding(top = 6.dp),
            )
            tagline?.let { Text(it, style = MaterialTheme.typography.titleMedium.copy(fontStyle = FontStyle.Italic, fontWeight = FontWeight.Light), color = LookColours.TitleCardTagline, textAlign = align, modifier = Modifier.padding(top = 4.dp)) }
        }
        DetailsTitleStyle.SERIF -> Column(horizontalAlignment = across, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                name, style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-0.01).em),
                color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = align,
            )
            tagline?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontStyle = FontStyle.Italic, color = Color.White.copy(alpha = 0.8f), textAlign = align) }
        }
        DetailsTitleStyle.BILLING -> Column(horizontalAlignment = across) {
            studio?.let { Text(LookWords.presents(it).text().uppercase(), style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.4.em), color = LookColours.Presents, textAlign = align) }
            Text(
                name.uppercase(), style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Medium, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = 0.08.em),
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = align, color = LookColours.Marquee,
            )
        }
    }
}

/**
 * Play or Resume as the page's one bright button, across the page: its name, the time left beside it, and how
 * far through a thin line along its foot (docs/design.md).
 */
@Composable
internal fun LookPlayButton(label: String, left: String?, progress: Float?, enabled: Boolean = true, icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Default.PlayArrow, onClick: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier.fillMaxWidth().height(56.dp).clip(shape).background(LookColours.BrightFace.copy(alpha = if (enabled) 1f else 0.5f))
            .then(if (enabled) Modifier.pressable(onClick) else Modifier),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, null, tint = LookColours.BrightInk, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = LookColours.BrightInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            left?.let {
                Text("  ·  $it", style = MaterialTheme.typography.titleSmall, color = LookColours.BrightInk.copy(alpha = 0.65f), maxLines = 1)
            }
        }
        if (progress != null) Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 28.dp, vertical = 7.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(LookColours.BrightInk.copy(alpha = 0.15f))) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp).background(LookColours.BrightInk.copy(alpha = 0.75f)))
        }
    }
}

/** Play or Resume for [target] in the look's way: the bright button, or the frame where it was left. */
@Composable
internal fun LookPlay(style: DetailsStyle, page: MediaItem, target: MediaItem?, server: MediaServer, onPlay: () -> Unit) {
    val resumeMs = target?.user?.positionMs ?: 0L
    if (style.resume == ResumeStyle.FRAME && target != null) { LookResumeFrame(page, target, resumeMs, server, onPlay); return }
    val label = when {
        target == null -> LookWords.play.text()
        page.kind == ItemKind.SERIES -> dev.nitrate.core.details.ShowPages.playLabel(target)
        resumeMs > 0 -> LookWords.resume.text()
        else -> LookWords.play.text()
    }
    // Beside its name: the time left, or for a show when what it starts would end.
    val beside = LookPages.left(target, resumeMs)?.text() ?: finishText(target).takeIf { page.kind == ItemKind.SERIES }
    LookPlayButton(label, beside, LookPages.progress(target), enabled = target != null, onClick = onPlay)
}

/** Resume as a picture across the page: the chapter it was left in (else the title's own picture), with where and how far. */
@Composable
private fun LookResumeFrame(page: MediaItem, target: MediaItem, resumeMs: Long, server: MediaServer, onClick: () -> Unit) {
    val chapter = DetailsLookFacts.chapterAt(target.chapters, resumeMs)
    val url = chapter?.takeIf { target.chapters[it].imageTag != null }?.let { server.chapterImageUrl(target, it, 640) }
        ?: if (target.kind == ItemKind.EPISODE) server.imageUrl(target, ImageKind.PRIMARY, 360) else server.backdropUrl(target)
    val hidden = spoilerStill(target)
    val label = when {
        page.kind == ItemKind.SERIES -> dev.nitrate.core.details.ShowPages.playLabel(target)
        resumeMs > 0 -> LookWords.resumeFrom(formatClock(resumeMs)).text()
        else -> LookWords.play.text()
    }
    val where = chapter?.takeIf { resumeMs > 0 && !hidden }?.let { i -> target.chapters[i].name.takeIf { it.isNotBlank() } ?: LookWords.chapter(i + 1).text() }
    val pct = LookPages.progress(target)
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(LookColours.FrameGround)
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp)).pressable(onClick).semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().then(if (hidden) Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp) else Modifier))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
        Row(Modifier.align(Alignment.BottomStart).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(LookColours.BrightFace, CircleShape), Alignment.Center) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = LookColours.BrightInk, modifier = Modifier.size(26.dp))
            }
            Column {
                Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                where?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (pct != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxWidth(pct).height(3.dp).background(LookColours.Progress))
        }
    }
}

/** The community and critic ratings drawn as rings (each only when shown and known; none on Full screen). */
@Composable
internal fun LookRings(style: DetailsStyle, item: MediaItem) {
    if (!LookPages.rings(style)) return
    val prefs = LocalDisplayPrefs.current
    val rings = LookPages.ringsOf(item, prefs.communityRating, prefs.criticRating)
    if (rings.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
        rings.forEach { r ->
            val spoken = LookWords.ringSpoken(r).text()
            Row(Modifier.semantics(mergeDescendants = true) { contentDescription = spoken }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(40.dp).ratingRing(r.share, LookColours.ring(r.kind)), Alignment.Center) {
                    Text(LookWords.ringValue(r).text(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Text(LookWords.ringName(r.kind).text(), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.72f))
            }
        }
    }
}

/** Cast, writers and director, set like a poster's billing block (no one for an episode not seen yet). */
@Composable
internal fun LookBillingBlock(style: DetailsStyle, item: MediaItem, centred: Boolean) {
    val prefs = LocalDisplayPrefs.current
    if (!style.has(DetailsTouch.BILLING_BLOCK) || !prefs.shows(DetailsPart.CREDITS) || spoilerSafe(item).spoiler) return
    val billing = DetailsLookFacts.billing(item.people).let { if (prefs.cast) it else it.copy(starring = emptyList()) }
    if (billing.starring.isEmpty() && billing.writers.isEmpty() && billing.directors.isEmpty()) return
    val align = if (centred) TextAlign.Center else null
    Column(horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (billing.starring.isNotEmpty()) Text(
            billing.starring.joinToString("  ·  ").uppercase(), textAlign = align, color = LookColours.BillingStars,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Light, letterSpacing = 0.18.em),
        )
        val crew = LookWords.crew(billing).map { it.text() }
        if (crew.isNotEmpty()) Text(
            crew.joinToString("  ·  ").uppercase(), textAlign = align, color = LookColours.BillingCrew,
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.14.em),
        )
    }
}

/** The leading cast as faces: their pictures (initials where they have none), name and part; a tap opens their page. */
@Composable
internal fun LookFaces(actions: AppActions, people: List<Person>, title: String) {
    val shown = DetailsLookFacts.faces(people)
    if (shown.isEmpty()) return
    Column(Modifier.padding(top = 28.dp)) {
        SectionHeader(title)
        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(shown, key = { i, p -> "$i:${p.id}" }) { _, person ->
                Column(
                    Modifier.width(80.dp).pressable({ actions.nav.navigate(PersonRoute(person.id, person.name)) }),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(Modifier.size(64.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)), Alignment.Center) {
                        val url = person.imageTag?.let { actions.server.personImageUrl(person) }
                        if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Text(DetailsLookFacts.initials(person.name), style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif), color = Color.White)
                    }
                    Text(person.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    person.role?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
                }
            }
        }
    }
}

/**
 * The chapters as a filmstrip: a dark band with sprocket holes, a frame per chapter (a tap plays from it), those
 * already seen dimmed, the one Resume starts in outlined with how far through it is. An episode still a spoiler
 * shows them blurred and numbered only, as the Chapters row does.
 */
@Composable
internal fun LookFilmstrip(actions: AppActions, item: MediaItem, title: String) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.CHAPTERS) || item.chapters.size < 2) return
    val hidden = spoilerStill(item) || spoilerSafe(item).spoiler || descriptionHidden(item)
    val at = item.user.positionMs
    val current = DetailsLookFacts.chapterAt(item.chapters, at)?.takeIf { at > 0 }
    Column(Modifier.padding(top = 28.dp)) {
        SectionHeader(title)
        Box(Modifier.fillMaxWidth().height(112.dp).background(LookColours.FilmGround)) {
            Box(Modifier.align(Alignment.TopStart).padding(top = 4.dp).sprockets())
            Box(Modifier.align(Alignment.BottomStart).padding(bottom = 4.dp).sprockets())
            LazyRow(
                state = rememberLazyListState(((current ?: 0) - 1).coerceAtLeast(0)),
                contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.align(Alignment.Center),
            ) {
                itemsIndexed(item.chapters) { i, chapter ->
                    val name = if (hidden || chapter.name.isBlank()) LookWords.chapter(i + 1).text() else chapter.name
                    val done = DetailsLookFacts.chapterDone(item.chapters, i, at, item.runtimeMs)
                    val seen = at > 0 && done >= 1f
                    val shape = RoundedCornerShape(4.dp)
                    Box(
                        Modifier.width(132.dp).aspectRatio(16f / 9f).clip(shape).background(Color(0xFF1C1612))
                            .then(if (i == current) Modifier.border(2.dp, LookColours.Progress, shape) else Modifier)
                            .pressable({ dev.nitrate.android.playback.ChatChoices.arm(item.id); actions.playFrom(item, chapter.startMs) })
                            .semantics(mergeDescendants = true) { contentDescription = name }
                            .graphicsLayer { alpha = if (seen) 0.55f else 1f },
                    ) {
                        val url = chapter.imageTag?.let { actions.server.chapterImageUrl(item, i, 320) }
                        if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().then(if (hidden) Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp) else Modifier))
                        else Text("${i + 1}", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.align(Alignment.Center))
                        Row(
                            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))).padding(horizontal = 6.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(name, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Text(formatClock(chapter.startMs), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(start = 4.dp))
                        }
                        if (at > 0 && done > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(done).height(3.dp).background(LookColours.Progress))
                    }
                }
            }
        }
    }
}

/** How long the words and buttons of a page that rests on its artwork (Artwork first) stay with nothing touched. */
private const val IdleFadeMs = 10_000L

/**
 * Artwork first: the page opens on its artwork alone, the title small in its corner. A tap brings the words and
 * buttons in and does nothing else; after [IdleFadeMs] with nothing touched, while the page is at its top, they
 * fade out again. Never while a screen reader is on: what it reads must stay.
 */
internal class LookIdle(val on: Boolean) {
    var faded by mutableStateOf(on)
    var nudges by mutableIntStateOf(0)
    /** 0 (all shown) to 1 (the artwork alone), read only where drawn so fading never rebuilds the page. */
    lateinit var amount: androidx.compose.runtime.State<Float>
}

@Composable
internal fun rememberLookIdle(wanted: Boolean, atTop: () -> Boolean): LookIdle {
    val reader = dev.nitrate.mobile.platform.rememberScreenReaderOn()
    val idle = remember(wanted, reader) { LookIdle(wanted && !reader) }
    idle.amount = animateFloatAsState(if (idle.faded) 1f else 0f, tween(if (idle.faded) 1200 else 320), label = "idle")
    val top by remember { derivedStateOf(atTop) }
    LaunchedEffect(idle, idle.nudges, top) {
        if (!idle.on || !top) { idle.faded = false; return@LaunchedEffect }
        if (!idle.faded) { kotlinx.coroutines.delay(IdleFadeMs); idle.faded = true }
    }
    return idle
}

/** Any touch on the page counts as being there (it keeps the words in); while resting, a tap only brings them back. */
internal fun Modifier.lookIdle(idle: LookIdle): Modifier = if (!idle.on) this else pointerInput(idle) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            idle.nudges++
            if (idle.faded && event.changes.any { it.pressed }) {
                idle.faded = false
                // The touch that woke the page does nothing else.
                event.changes.forEach { it.consume() }
                while (true) {
                    val next = awaitPointerEvent(PointerEventPass.Initial)
                    next.changes.forEach { it.consume() }
                    if (next.changes.none { it.pressed }) break
                }
            }
        }
    }
}

/** The title small over the artwork while the page rests, and how to bring the rest in. */
@Composable
internal fun LookIdleTitle(title: String, idle: LookIdle, modifier: Modifier) {
    if (!idle.on) return
    Column(modifier.padding(start = ScreenPadding, end = ScreenPadding, bottom = 32.dp).graphicsLayer { alpha = idle.amount.value }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val shadow = Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 14f)
        Text(title, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif, shadow = shadow), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(LookWords.idleTap.text(), style = MaterialTheme.typography.bodyMedium.copy(shadow = shadow), color = Color.White.copy(alpha = 0.75f))
    }
}

/** A page in a look gives its dialogs and the poster's glow the title's colour. */
@Composable
internal fun LookTint(tint: Color?, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLookTint provides tint, LocalDialogTint provides tint) { content() }

/** Back, over a page in a look: a round button of dark glass in the corner, under the status bar. */
@Composable
internal fun BoxScope.LookBack(actions: AppActions) {
    androidx.compose.material3.IconButton(
        onClick = { actions.nav.popBackStack() },
        colors = androidx.compose.material3.IconButtonDefaults.iconButtonColors(containerColor = LookColours.ButtonGlass, contentColor = Color.White),
        modifier = Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.statusBars).padding(start = 8.dp, top = 4.dp),
    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, org.jetbrains.compose.resources.stringResource(dev.nitrate.mobile.ui.res.Res.string.details_screen_back)) }
}
