package dev.nitrate.tv.ui.components

import dev.nitrate.android.words.text
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.draw.blur
import dev.nitrate.core.pages.CardTitles
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import dev.nitrate.showviews.look.focusMarkExtras
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.core.model.MediaItem
import dev.nitrate.tv.ui.effects.cardFx
import dev.nitrate.tv.ui.rows.returnFocus

/** Remote "Play" keys, so any card can start playback without opening details first. */
fun Modifier.onPlayKey(onPlay: (() -> Unit)?): Modifier =
    if (onPlay == null) this else onPreviewKeyEvent { event ->
        val isPlay = event.key == Key.MediaPlay || event.key == Key.MediaPlayPause
        if (isPlay && event.type == KeyEventType.KeyUp) onPlay()
        isPlay
    }

@Composable
fun MediaCard(
    item: MediaItem,
    imageUrl: String?,
    /** Fixed width, or null to fill the parent (grid cells). */
    width: Dp?,
    aspectRatio: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    onFocus: () -> Unit = {},
    onPlay: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    showProgress: Boolean = true,
    /** Titles under the card only while it has focus (the room kept, so nothing moves). */
    titleOnFocus: Boolean = false,
    /** The title's logo over the picture instead of words under it; words come back when it won't load. */
    logoUrl: String? = null,
) {
    // On a page entered from a watch group, its parts' tick and progress are the group's (pressing still acts on the item).
    // A group's card (Watching together) or a part on a Group page: the people mark, not the check.
    val onGroupPage = dev.nitrate.tv.ui.partners.groupMarkFor(item)
    val grouped = item.watchGroupId != null || onGroupPage != null
    // Lit only by the group's own record (a Group page's part watched in the group), never by the user's own Watched.
    val groupLit = onGroupPage?.let { dev.nitrate.core.partners.GroupMarks.watched(it, item) } == true
    @Suppress("NAME_SHADOWING") val item = dev.nitrate.tv.ui.partners.asShownHere(item)
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var logoFailed by androidx.compose.runtime.remember(logoUrl) { androidx.compose.runtime.mutableStateOf(false) }
    val logoShown = logoUrl != null && !logoFailed
    val prefs = LocalDisplayPrefs.current
    // The Watching together row's words on the card; the start card has its own below.
    val stands = dev.nitrate.core.partners.TogetherRow.cardLine(item, LocalPartnersInfo.current, LocalGroupStandings.current, LocalInTogetherRow.current)
    val start = dev.nitrate.core.partners.TogetherRow.isStart(item)
    // The page captions the focused card in full: the card keeps to a word or two, so its picture shows.
    // A playlist's card keeps both: which playlist, and what's due.
    val captioned = !dev.nitrate.tv.ui.rows.LocalRowTitle.current && !dev.nitrate.core.partners.TogetherRow.ofPlaylist(item)
    val playlist = item.kind == dev.nitrate.core.model.ItemKind.PLAYLIST
    val progress = item.user.playedPercentage?.toFloat()?.div(100f)?.takeIf { prefs.progress != dev.nitrate.core.pages.ProgressStyle.NONE }
    val shownTitle = when (prefs.cardTitles) {
        CardTitles.NEVER -> null
        CardTitles.ALWAYS -> title ?: item.displayTitle
        CardTitles.BY_ROW -> title
    }
    val shownSubtitle = subtitle.takeIf { prefs.cardTitles != CardTitles.NEVER }
    Column(modifier.then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())) {
        val look = cardFocusLook(prefs.tvFocusStyle, square = prefs.tvCardCorners == dev.nitrate.core.pages.CardCorners.SQUARE)
        Card(
            onClick = onClick,
            onLongClick = onLongClick,
            shape = look.shape,
            scale = look.scale,
            border = look.border,
            glow = look.glow,
            modifier = Modifier
                .cardFx(item.cardId).returnFocus(item.cardId)
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .then(if (look.marked) Modifier.focusMarkExtras(focused, look.corners) else Modifier)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
                .onPlayKey(onPlay),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                if (imageUrl != null) {
                    AsyncImage(
                        imageUrl,
                        contentDescription = item.spokenTitle,
                        // A playlist's picture is often square with its name on it: whole, and clear of the words at the start.
                        contentScale = if (playlist) dev.nitrate.showviews.look.CoverScale else ContentScale.Crop,
                        alignment = if (playlist && stands != null && aspectRatio > 1f) Alignment.CenterEnd else Alignment.Center,
                        modifier = Modifier.fillMaxSize().then(if (dev.nitrate.tv.ui.partners.spoilerStill(item)) Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp) else Modifier),
                    )
                    // Logo cards: the title's logo low on the picture, over a soft shade.
                    if (logoUrl != null && !logoFailed) {
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().fillMaxHeight(0.55f)
                            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, dev.nitrate.tv.ui.theme.scrim(0.69f)))))
                        AsyncImage(
                            logoUrl, contentDescription = null, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                            onError = { logoFailed = true }, onSuccess = { if (unreadableLogo(it)) logoFailed = true },
                            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).fillMaxWidth(0.62f).fillMaxHeight(0.36f),
                        )
                    }
                } else if (start && (width == null || width >= 90.dp)) {
                    Column(Modifier.align(Alignment.Center).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        androidx.tv.material3.Icon(dev.nitrate.tv.ui.partners.GroupIcon, null, Modifier.size(24.dp))
                        Text(item.name.orEmpty(), style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        stands?.partners?.let {
                            Text(it.text(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else if (width != null && width < 90.dp) {
                    // Too narrow for words (a word would break mid-way): the title's initials instead.
                    Text(
                        item.name.orEmpty().split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() },
                        Modifier.align(Alignment.Center),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                    )
                } else {
                    Text(
                        item.name.orEmpty(),
                        Modifier.align(Alignment.Center).padding(8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (showProgress && progress != null && progress > 0f) {
                    if (prefs.progress == dev.nitrate.core.pages.ProgressStyle.CIRCLE) ProgressCircle(progress, Modifier.align(Alignment.BottomEnd).padding(7.dp))
                    else Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(dev.nitrate.tv.ui.theme.scrim(0.60f))) {
                        Box(Modifier.fillMaxWidth(progress).height(4.dp).background(MaterialTheme.colorScheme.primary))
                    }
                }
                Column(Modifier.align(Alignment.TopStart).padding(6.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
                    InProgressLabel(item)
                    if (prefs.qualityBadges) {
                        item.badges.firstOrNull { it == "4K" || it == "Dolby Vision" || it.startsWith("HDR") }?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.background(dev.nitrate.tv.ui.theme.scrim(0.67f), MaterialTheme.shapes.small).padding(horizontal = 5.dp),
                            )
                        }
                    }
                }
                // Watched with a group: the standing (the user's word, each partner's) only on the
                // Watching together row's cards; anywhere else just the people mark, below.
                stands?.takeIf { !start }?.let { st ->
                    androidx.compose.foundation.layout.Column(
                        Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 10.dp, end = 6.dp)
                            .background(dev.nitrate.tv.ui.theme.scrim(0.80f), MaterialTheme.shapes.small).padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        // Bright, with the people mark: the group watches at a set time (or now). Plain: watch when you like.
                        val ink = if (st.bright) androidx.tv.material3.MaterialTheme.colorScheme.onPrimary else Color.White
                        androidx.compose.foundation.layout.Row(
                            Modifier.background(if (st.bright) androidx.tv.material3.MaterialTheme.colorScheme.primary else Color.Transparent, MaterialTheme.shapes.small).padding(horizontal = if (st.bright) 4.dp else 0.dp),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (st.bright) androidx.tv.material3.Icon(dev.nitrate.tv.ui.partners.GroupIcon, null, tint = ink, modifier = Modifier.size(14.dp))
                            Text(
                                (if (captioned) st.brief else st.tag ?: st.word).text(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                color = ink,
                                // Two lines on a narrow poster ("Next: Tue 12 Oct 2027").
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // With a label of its own ("Watch live"), when it is comes first here.
                        (if (captioned) null else if (st.tag == null) st.partners else st.short)?.text()?.takeIf { it.isNotEmpty() }?.let { partners -> Text(partners, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                }
                // The marks, side by side at the top right so none sits on another: the user's own
                // (the check, or a show's unwatched count) and, for a title watched with a group, the
                // people mark at the end. A group's card or a part on a Group page has only the people
                // mark, lit by the group's record.
                val withAGroup = !grouped && dev.nitrate.core.partners.Viewing.withAGroup(item, LocalPartnersInfo.current, LocalGroupStandings.current)
                androidx.compose.foundation.layout.Row(
                    Modifier.align(Alignment.TopEnd).padding(6.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!grouped) {
                        if (item.user.played && prefs.watchedMarks) {
                            Text(
                                "✓",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small).padding(horizontal = 6.dp),
                            )
                        } else if (prefs.unwatchedCounts && !item.user.played) {
                            item.user.unplayedCount?.takeIf { it > 0 && item.kind == dev.nitrate.core.model.ItemKind.SERIES }?.let {
                                Text(
                                    "$it",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small).padding(horizontal = 6.dp),
                                )
                            }
                        }
                    }
                    if (grouped || withAGroup) {
                        androidx.tv.material3.Icon(
                            dev.nitrate.tv.ui.partners.GroupIcon, null,
                            tint = if (groupLit) MaterialTheme.colorScheme.onPrimary else Color.White,
                            modifier = Modifier
                                .background(if (groupLit) MaterialTheme.colorScheme.primary else dev.nitrate.tv.ui.theme.scrim(0.67f), MaterialTheme.shapes.small)
                                .padding(horizontal = 4.dp, vertical = 1.dp).size(18.dp),
                        )
                    }
                }
            }
        }
        val wordsAlpha = if (!titleOnFocus || focused) 1f else 0f
        if (shownTitle != null && !logoShown) {
            // A name shown only on focus (posters in a library list) scrolls sideways when it's too long
            // to fit, so it's read whole; others stop at an ellipsis.
            val scrolling = titleOnFocus && focused
            Text(
                shownTitle,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = if (scrolling) TextOverflow.Clip else TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp).graphicsLayer { alpha = wordsAlpha }
                    .then(if (scrolling) Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 900, repeatDelayMillis = 1_500) else Modifier),
            )
        }
        if (shownSubtitle != null && !logoShown) {
            Text(
                shownSubtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer { alpha = wordsAlpha },
            )
        }
    }
}


/**
 * How a card shows focus ([dev.nitrate.core.pages.FocusStyle]): its scale, frame and glow, and with
 * the theme's own mark what a frame can't draw ([marked]: put show-views `focusMarkExtras` on the
 * card with [corners]).
 */
class CardFocusLook(
    val shape: androidx.tv.material3.CardShape,
    val scale: androidx.tv.material3.CardScale,
    val border: androidx.tv.material3.CardBorder,
    val glow: androidx.tv.material3.CardGlow,
    val corners: androidx.compose.ui.graphics.Shape = androidx.compose.ui.graphics.RectangleShape,
    val marked: Boolean = false,
)

/** How a card shows focus, and its corners ([square]: the frame follows the square edge too). */
@Composable
fun cardFocusLook(style: dev.nitrate.core.pages.FocusStyle, square: Boolean = false): CardFocusLook {
    val accent = MaterialTheme.colorScheme.primary
    // The theme's focus colour (white for Glass, amber for Marquee...).
    val focus = Color(dev.nitrate.tv.ui.theme.LocalThemeTokens.current.focus)
    val corners: androidx.compose.ui.graphics.Shape = if (square) androidx.compose.ui.graphics.RectangleShape else MaterialTheme.shapes.medium
    val frame = { width: Dp, color: Color -> androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(width, color), shape = corners) }
    val shape = androidx.tv.material3.CardDefaults.shape(shape = corners)
    return when (style) {
        // The app theme's focus mark (show-views `cardMark`).
        dev.nitrate.core.pages.FocusStyle.THEME -> {
            val m = dev.nitrate.showviews.look.cardMark(dev.nitrate.tv.ui.theme.LocalThemeTokens.current)
            val clear = androidx.compose.ui.graphics.Color.Transparent
            CardFocusLook(
                shape,
                androidx.tv.material3.CardDefaults.scale(focusedScale = m.scale),
                androidx.tv.material3.CardDefaults.border(
                    border = if (m.restFrameWidth > 0.dp) frame(m.restFrameWidth, m.restFrameColor) else androidx.tv.material3.Border.None,
                    focusedBorder = if (m.frameWidth > 0.dp) frame(m.frameWidth, m.frameColor) else frame(0.dp, clear),
                ),
                if (m.glowRadius > 0.dp) androidx.tv.material3.CardDefaults.glow(focusedGlow = androidx.tv.material3.Glow(m.glowColor, m.glowRadius))
                else androidx.tv.material3.CardDefaults.glow(),
                corners, m.extras,
            )
        }
        // The TV's own: grows a little with a frame in the theme's focus colour (the theme's slate border was lost on artwork).
        dev.nitrate.core.pages.FocusStyle.GROW -> CardFocusLook(
            shape, androidx.tv.material3.CardDefaults.scale(),
            androidx.tv.material3.CardDefaults.border(focusedBorder = frame(3.dp, focus)),
            androidx.tv.material3.CardDefaults.glow(),
        )
        dev.nitrate.core.pages.FocusStyle.OUTLINE -> CardFocusLook(
            shape,
            androidx.tv.material3.CardDefaults.scale(focusedScale = 1f),
            androidx.tv.material3.CardDefaults.border(focusedBorder = frame(4.dp, focus)),
            androidx.tv.material3.CardDefaults.glow(),
        )
        dev.nitrate.core.pages.FocusStyle.GLOW -> CardFocusLook(
            shape,
            androidx.tv.material3.CardDefaults.scale(focusedScale = 1f),
            androidx.tv.material3.CardDefaults.border(focusedBorder = frame(2.dp, accent)),
            androidx.tv.material3.CardDefaults.glow(focusedGlow = androidx.tv.material3.Glow(accent.copy(alpha = 0.9f), 18.dp)),
        )
        dev.nitrate.core.pages.FocusStyle.LIFT -> CardFocusLook(
            shape,
            androidx.tv.material3.CardDefaults.scale(focusedScale = 1.04f),
            androidx.tv.material3.CardDefaults.border(focusedBorder = frame(2.dp, focus.copy(alpha = 0.8f))),
            androidx.tv.material3.CardDefaults.glow(focusedGlow = androidx.tv.material3.Glow(Color.Black, 24.dp)),
        )
    }
}


/** Progress as a small ring in a card's corner ([dev.nitrate.core.pages.ProgressStyle.CIRCLE]). */
@Composable
fun ProgressCircle(fraction: Float, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val middle = dev.nitrate.tv.ui.theme.scrim(0.69f)
    androidx.compose.foundation.Canvas(modifier.size(24.dp)) {
        val stroke = 3.dp.toPx()
        drawCircle(middle)
        val inset = stroke / 2 + 2.dp.toPx()
        val arc = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2)
        val at = androidx.compose.ui.geometry.Offset(inset, inset)
        drawArc(Color(0x55FFFFFF), 0f, 360f, false, at, arc, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        drawArc(accent, -90f, 360f * fraction.coerceIn(0f, 1f), false, at, arc, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}
