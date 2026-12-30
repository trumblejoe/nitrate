package dev.raven.mobile.ui

import androidx.compose.foundation.lazy.itemsIndexed
import dev.raven.android.words.text
import dev.raven.core.pages.cardPicture
import dev.raven.core.pages.yearOf
import dev.raven.core.pages.facts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.raven.core.MediaServer
import dev.raven.core.model.ImageKind
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.formatRuntime
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowStyle
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.components_critics
import dev.raven.mobile.ui.res.components_group
import dev.raven.mobile.ui.res.components_play
import dev.raven.mobile.ui.res.components_retry
import dev.raven.mobile.ui.res.components_watched
import org.jetbrains.compose.resources.stringResource

val ScreenPadding = 16.dp

/** Card pictures' height in pixels (see [cardImage]). */
const val CARD_IMAGE_PX = 540

enum class CardShape(val ratio: Float) { POSTER(2f / 3f), WIDE(16f / 9f), SQUARE(1f) }

/**
 * The image a card of [shape] should show for [item], with sensible fallbacks. [height] is in
 * pixels: the default suits a poster card on a high-density phone (about 175 dp tall at 3×), so
 * the picture is never stretched up and soft.
 */
fun MediaServer.cardImage(item: MediaItem, shape: CardShape, height: Int = CARD_IMAGE_PX): String? = when (shape) {
    CardShape.WIDE -> imageUrl(item, ImageKind.THUMB, height) ?: backdropUrl(item, 720) ?: imageUrl(item, ImageKind.PRIMARY, height)
    else -> imageUrl(item, ImageKind.PRIMARY, height)
}

/** Cards drawn in a row whose started titles say "In progress" (core `ContinueAndNext.marks`); false everywhere else. */
val LocalInProgressLabels = androidx.compose.runtime.staticCompositionLocalOf { false }

/** A group's card's label ([GroupTag]), or "In progress" on a started title, in a row that labels them ([LocalInProgressLabels]); else nothing. */
@Composable
internal fun InProgressLabel(item: MediaItem, modifier: Modifier = Modifier) {
    if (groupTag(item) != null) GroupTag(item, modifier) else StartedLabel(item, modifier)
}

@Composable
private fun StartedLabel(item: MediaItem, modifier: Modifier = Modifier) {
    if (!LocalInProgressLabels.current || !dev.raven.core.rows.ContinueAndNext.started(item)) return
    Text(
        dev.raven.core.rows.ContinueAndNext.IN_PROGRESS.text(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = contentOn(accentColor()), maxLines = 1, softWrap = false,
        modifier = modifier.background(accentColor(), pillShape()).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun groupTag(item: MediaItem): dev.raven.core.partners.Standing? =
    if (item.watchGroupId == null) null else dev.raven.core.partners.TogetherRow.line(item, LocalPartnersInfo.current, LocalGroupStandings.current)?.takeIf { it.tag != null }

/** On a wide card's picture: the title's [logo] at the foot, shaded there; its name where there is no logo to show. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.OnPicture(item: MediaItem, logo: String?) {
    var failed by androidx.compose.runtime.remember(logo) { androidx.compose.runtime.mutableStateOf(false) }
    Box(Modifier.matchParentSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.4f to Color.Transparent, 1f to scrim(0.8f))))
    // Clear of the progress line at the foot.
    val place = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
    if (logo != null && !failed) AsyncImage(
        logo, contentDescription = null, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
        onSuccess = { if (unreadableLogo(it)) failed = true }, onError = { failed = true },
        modifier = place.fillMaxWidth(0.62f).fillMaxHeight(0.42f),
    ) else Text(item.displayTitle, place, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/**
 * On a group's card, what its schedule asks: bright with the people mark for a set time ("Watch live", "Live now"),
 * plain for a part to watch when you like ("New episode"). When it is is in the line under the card.
 */
@Composable
private fun GroupTag(item: MediaItem, modifier: Modifier = Modifier) {
    val st = groupTag(item) ?: return
    val ink = if (st.bright) contentOn(accentColor()) else Color.White
    androidx.compose.foundation.layout.Row(
        modifier.background(if (st.bright) accentColor() else scrim(0.75f), pillShape()).padding(horizontal = 7.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (st.bright) Icon(RavenIcons.Group, null, tint = ink, modifier = Modifier.size(12.dp))
        Text(st.tag!!.text(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, softWrap = false)
    }
}

/** An artwork card with watched tick and progress bar; [width] null fills the parent (grids). */
@Composable
fun MediaCard(
    item: MediaItem,
    imageUrl: String?,
    shape: CardShape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    title: String? = null,
    subtitle: String? = null,
    /** How many lines [subtitle] may take: two where it says when (a date cut off says nothing). */
    subtitleLines: Int = 1,
    /** Lets the artwork morph into the page this card opens. */
    sharedKey: String? = null,
    /** Holding the card, or a mouse's right-click (the "Watching together" row's choices, a library's menu). */
    onLongClick: (() -> Unit)? = null,
    /**
     * Play, for a mouse: a round button over the picture while the pointer is over the card (never
     * on touch, where a tap opens the card), and a "Play" action for screen readers. [AppActions.cardPlay].
     */
    onPlay: (() -> Unit)? = null,
    /** "Artwork with logos": the title's logo, drawn on the picture; its name there instead where it has none ("") or it can't be read. Null: nothing on the picture. */
    logoUrl: String? = null,
) {
    val prefs = LocalDisplayPrefs.current
    // Titles follow the row unless the user always or never wants them.
    val shownTitle = when (prefs.cardTitles) {
        dev.raven.core.pages.CardTitles.NEVER -> null
        dev.raven.core.pages.CardTitles.ALWAYS -> title ?: item.displayTitle
        dev.raven.core.pages.CardTitles.BY_ROW -> title
    }
    val shownSubtitle = subtitle.takeIf { prefs.cardTitles != dev.raven.core.pages.CardTitles.NEVER }
    val hover = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val playAction = stringResource(Res.string.components_play)
    val hovered by hover.collectIsHoveredAsState()
    // A keyboard: the card opened with Enter takes focus again when its page comes back (`PageKeys.returnTo`).
    val keyFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    var keyFocused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(item.id) {
        if (PageKeys.returnTo == item.id) {
            PageKeys.returnTo = null
            runCatching { keyFocus.requestFocus() }
        }
    }
    val open: () -> Unit = { PageKeys.returnTo = if (keyFocused) item.id else null; onClick() }
    Column(
        modifier.then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .hoverable(hover, enabled = onPlay != null)
            .then(if (onPlay != null) Modifier.semantics { customActions = listOf(CustomAccessibilityAction(playAction) { onPlay(); true }) } else Modifier)
            // A keyboard: P (or the Play key) plays the focused card, as the mouse's round Play does.
            .then(if (onPlay != null) Modifier.onKeyEvent { e -> if (PageKeys.isPlay(e)) { onPlay(); true } else false } else Modifier)
            .focusRequester(keyFocus)
            .onFocusChanged { keyFocused = it.isFocused }
            .pressable(open, onLongClick = onLongClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(shape.ratio)
                .sharedArtwork(sharedKey)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, Color.White.copy(alpha = 0.06f), MaterialTheme.shapes.medium),
        ) {
            if (imageUrl != null) {
                AsyncImage(
                    imageUrl,
                    contentDescription = item.name,
                    // A playlist's picture is often square with its name on it: whole, not cut to the card.
                    contentScale = if (item.kind == dev.raven.core.model.ItemKind.PLAYLIST) dev.raven.showviews.look.CoverScale else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().then(if (spoilerStill(item)) Modifier.blur(dev.raven.core.partners.Spoilers.BLUR_DP.dp) else Modifier),
                )
            } else {
                Text(item.name, Modifier.align(Alignment.Center).padding(8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 3)
            }
            if (logoUrl != null && imageUrl != null) OnPicture(item, logoUrl.takeIf { prefs.logos && it.isNotEmpty() })
            val progress = item.user.playedPercentage?.toFloat()?.div(100f)?.takeIf { prefs.progress != dev.raven.core.pages.ProgressStyle.NONE }
            if (progress != null && progress > 0f) {
                if (prefs.progress == dev.raven.core.pages.ProgressStyle.CIRCLE) {
                    // A small ring in the corner.
                    val ring = accentColor()
                    val middle = scrim(0.69f)
                    androidx.compose.foundation.Canvas(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(22.dp)) {
                        val stroke = 3.dp.toPx()
                        drawCircle(middle)
                        val inset = stroke / 2 + 2.dp.toPx()
                        val arc = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2)
                        val at = androidx.compose.ui.geometry.Offset(inset, inset)
                        drawArc(Color(0x55FFFFFF), 0f, 360f, false, at, arc, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                        drawArc(ring, -90f, 360f * progress.coerceIn(0f, 1f), false, at, arc, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    }
                } else Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(scrim(0.60f))) {
                    Box(Modifier.fillMaxWidth(progress).height(4.dp).background(accentColor()))
                }
            }
            // At the foot, clear of the marks at the top right on a narrow poster.
            GroupTag(item, Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 10.dp))
            Column(Modifier.align(Alignment.TopStart).padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StartedLabel(item)
                if (prefs.qualityBadges) {
                    // The most notable quality label, e.g. 4K or Dolby Vision.
                    item.badges.firstOrNull { it == "4K" || it == "Dolby Vision" || it.startsWith("HDR") }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.background(scrim(0.67f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            if (onPlay != null) HoverPlay(hovered, item, onPlay, Modifier.align(Alignment.Center), size = if (shape == CardShape.POSTER && (width ?: 200.dp) < 110.dp) 40.dp else 52.dp)
            // The marks, side by side at the top right so none sits on another: the user's own (the
            // check, or a show's unwatched count) and, for a title watched with a group, the people
            // mark at the end. A group's card (Watching together) has only the people mark.
            val grouped = item.watchGroupId != null
            val withAGroup = !grouped && dev.raven.core.partners.Viewing.withAGroup(item, LocalPartnersInfo.current, LocalGroupStandings.current)
            androidx.compose.foundation.layout.Row(
                Modifier.align(Alignment.TopEnd).padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!grouped) {
                    if (item.user.played && prefs.watchedMarks) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = stringResource(Res.string.components_watched),
                            tint = Color.White,
                            modifier = Modifier.background(scrim(0.67f), pillShape()).padding(3.dp).size(14.dp),
                        )
                    } else if (prefs.unwatchedCounts && !item.user.played) {
                        item.user.unplayedCount?.takeIf { it > 0 && item.kind == ItemKind.SERIES }?.let {
                            Text(
                                "$it",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = contentOn(accentColor()),
                                modifier = Modifier.background(accentColor(), pillShape()).padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                if (grouped || withAGroup) androidx.compose.material3.Icon(
                    RavenIcons.Group, stringResource(Res.string.components_group),
                    tint = Color.White,
                    modifier = Modifier.background(scrim(0.67f), pillShape()).padding(3.dp).size(14.dp),
                )
            }
        }
        if (shownTitle != null) {
            Text(shownTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        }
        if (shownSubtitle != null) {
            Text(shownSubtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = subtitleLines, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A titled horizontal row of cards, sized from the row's display style. */
@Composable
fun CardRow(row: MediaRow, style: RowStyle, server: MediaServer, onOpen: (MediaItem) -> Unit) {
    // Phones show showcase rows as wide cards; the full-screen showcase is a TV layout.
    val shape = if (style == RowStyle.POSTER) CardShape.POSTER else CardShape.WIDE
    val width = if (shape == CardShape.WIDE) 240.dp else 120.dp
    Column {
        SectionTitle(row.title.text())
        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(row.items, key = { i, it -> "$i:${it.id}" }) { _, item ->
                MediaCard(
                    item = item,
                    imageUrl = server.cardImage(LocalDisplayPrefs.current.cardPicture(item), shape),
                    shape = shape,
                    width = width,
                    title = if (shape == CardShape.WIDE) item.displayTitle else null,
                    subtitle = if (shape == CardShape.WIDE) item.episodeLabel ?: LocalDisplayPrefs.current.yearOf(item) else null,
                    onClick = { onOpen(item) },
                )
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = modifier.padding(start = ScreenPadding, end = ScreenPadding, bottom = 8.dp))
}

/** Year, rating, runtime and ratings in one line. */
@Composable
fun MediaItem.metaLine(): String = buildList {
    if (kind == ItemKind.SERIES) {
        productionYear?.let { start -> add(if (endYear != null && endYear != start) "$start–$endYear" else "$start") }
    } else {
        productionYear?.let { add(it.toString()) }
    }
    officialRating?.let { add(it) }
    runtimeMs?.takeIf { kind != ItemKind.SERIES }?.let { add(formatRuntime(it).text()) }
    communityRating?.let { add("★ " + dev.raven.mobile.platform.formatDecimal(it.toDouble(), 1)) }
    criticRating?.let { add(stringResource(Res.string.components_critics, it.toInt())) }
}.joinToString("  ·  ")

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun ErrorMessage(message: String, onRetry: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge)
        if (onRetry != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRetry) { Text(stringResource(Res.string.components_retry)) }
        }
    }
}
