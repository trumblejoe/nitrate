package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.core.pages.yearOf
import dev.nitrate.core.partners.TogetherRow
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.home_screen_details_of
import dev.nitrate.mobile.ui.res.home_screen_play
import dev.nitrate.mobile.ui.res.home_screen_resume
import dev.nitrate.mobile.ui.res.home_screen_resume_left
import dev.nitrate.mobile.ui.res.home_screen_watch
import dev.nitrate.showviews.look.LookColours
import org.jetbrains.compose.resources.stringResource

/** Home's large title: how tall it stands in a window of this size (most of an upright phone, nearly all of one on its side). */
internal fun largeTitleHeight(width: Dp, height: Dp): Dp =
    if (width > height) height * 0.86f else (height * 0.62f).coerceIn(380.dp, 720.dp)

/** What the large title fills with: its clean backdrop, else (none on the server) its poster. */
private fun MediaServer.largeTitleImage(item: MediaItem): String? = backdropUrl(item, 1920) ?: fullShowcaseImage(item, portrait = true)

/**
 * The top of Home on a phone or an upright tablet (`MobileHome.LARGE_TITLE`): the title to carry on with, its artwork
 * edge to edge behind the bar and melting into the page, with its logo (or name), one line of facts, Resume with the
 * time left (or Play) and Details. Swiped for the next one, with dots under it. Shaded only where words sit.
 */
@Composable
internal fun LargeTitle(titles: List<Pair<MediaItem, MediaRow>>, rowActions: AppActions, height: Dp) {
    val server = rowActions.server
    val prefs = LocalDisplayPrefs.current
    // What's watched with a group answers here as its card in the row does (a hold offers its choices).
    val together = LocalTogetherCards.current
    fun actionsFor(row: MediaRow) = if (together != null && row.key in TogetherRow.ROW_KEYS) rowActions.withCards(together) else rowActions
    val items = spoilerSafe(titles.map { it.first })
    val pager = rememberPagerState { items.size }
    val context = coil3.compose.LocalPlatformContext.current
    LaunchedEffect(pager.currentPage, items) {
        ImagePrefetch.enqueue(context, items.drop(pager.currentPage + 1).take(2).flatMap { listOf(server.largeTitleImage(it), server.logoUrl(it)) })
    }
    val words = titleWords(items, rowActions)
    // The page's own colour under a dark page, so there's no seam; the theme's dark ground under a light one.
    val page = pageGround()
    val lightPage = page.luminance() >= 0.5f
    val ground = if (lightPage) scrim() else page
    // Over a light page the picture keeps its colour at the foot, rather than ending in a dark band.
    val foot = if (lightPage) 0.62f else 1f
    AlwaysDark { Box(Modifier.fillMaxWidth().height(height)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { items[it].id + ":" + it }) { i ->
            val item = items[i]
            val actions = actionsFor(titles[i].second)
            val sharedKey = "large-${item.id}"
            val current = i == pager.currentPage
            // The picture answers touch and the mouse; arrows (keyboard, the phone remote) go to its buttons.
            Box(Modifier.fillMaxSize().focusProperties { canFocus = false }.cardPress(actions, item) { actions.open(item, sharedKey) }) {
                Box(Modifier.fillMaxSize().fadeFootOf(22.dp)) {
                    AsyncImage(
                        server.largeTitleImage(item), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().sharedArtwork(sharedKey).spoilerBlur(item),
                    )
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        0f to ground.copy(alpha = 0.55f), 0.2f to Color.Transparent, 0.45f to Color.Transparent, 0.8f to ground.copy(alpha = 0.86f * foot), 1f to ground.copy(alpha = foot),
                    )))
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, bottom = 46.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    var logoFailed by remember(item.id) { mutableStateOf(false) }
                    val logo = server.logoUrl(item)?.takeIf { prefs.logos && !logoFailed }
                    if (logo != null) AsyncImage(
                        logo, item.displayTitle, contentScale = ContentScale.Fit, alignment = Alignment.BottomCenter,
                        onSuccess = { if (unreadableLogo(it)) logoFailed = true }, onError = { logoFailed = true },
                        modifier = Modifier.widthIn(max = 280.dp).heightIn(max = 96.dp),
                    ) else Text(
                        item.displayTitle, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black, color = Color.White,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 480.dp),
                    )
                    if (words[i].line.isNotEmpty()) Text(
                        words[i].line, color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    // Only the title in front takes focus: a focused page beside it would pull the pager along.
                    TitleButtons(words[i], current, onPlay = { actions.playOrOpen(item) }, onDetails = { actions.open(item, sharedKey) })
                }
            }
        }
        // Which one this is, when there's more than one.
        if (items.size > 1) Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 25.dp).clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(items.size) { i ->
                val on = i == pager.currentPage
                Box(Modifier.width(if (on) 18.dp else 5.dp).height(5.dp).background(Color.White.copy(alpha = if (on) 0.95f else 0.4f), if (on) RoundedCornerShape(3.dp) else CircleShape))
            }
        }
    } }
}

/** What a large title says: its main button, its Details button (spoken) and its line of facts. */
internal class TitleWords(val button: String, val details: String, val line: String)

/**
 * The words of Home's large titles, on a phone and beside a wide window's rows. Read outside the pager: a page is
 * built while the pager measures, where waiting for a string's first load on the desktop could hold the window's
 * thread for good.
 */
@Composable
internal fun titleWords(items: List<MediaItem>, rowActions: AppActions): List<TitleWords> {
    val prefs = LocalDisplayPrefs.current
    val together = LocalTogetherCards.current
    val resume = stringResource(Res.string.home_screen_resume)
    val play = stringResource(Res.string.home_screen_play)
    val watch = stringResource(Res.string.home_screen_watch)
    val partners by rowActions.container.partners.collectAsState()
    val standings by rowActions.container.groupStandings.collectAsState()
    return items.map { item ->
        val left = timeLeft(item)
        val button = when {
            item.kind == ItemKind.SERIES -> watch
            left != null -> stringResource(Res.string.home_screen_resume_left, left)
            item.user.positionMs > 0 -> resume
            else -> play
        }
        val group = if (item.watchGroupId != null || together?.shares?.invoke(item) == true) TogetherRow.line(item, partners, standings)?.short?.text() else null
        val facts = if (item.isEpisode) listOfNotNull(item.episodeLabel) else listOfNotNull(
            prefs.yearOf(item),
            item.runtimeMs?.takeIf { prefs.runtime && item.kind != ItemKind.SERIES }?.let { formatRuntime(it).text() },
            item.genres.firstOrNull()?.takeIf { prefs.genres },
        )
        TitleWords(button, stringResource(Res.string.home_screen_details_of, item.displayTitle), (facts + listOfNotNull(group)).joinToString("  ·  "))
    }
}

/** A large title's bright main button and its round Details; [focusable] only on the title in front. */
@Composable
internal fun TitleButtons(words: TitleWords, focusable: Boolean, onPlay: () -> Unit, onDetails: () -> Unit) {
    val focus = Modifier.focusProperties { canFocus = focusable }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            focus.weight(1f, fill = false).heightIn(min = 48.dp).clip(pillShape()).background(LookColours.BrightFace).pressable(onPlay).padding(start = 20.dp, end = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.PlayArrow, null, tint = LookColours.BrightInk, modifier = Modifier.padding(end = 8.dp).size(24.dp))
            Text(words.button, color = LookColours.BrightInk, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            focus.size(48.dp).clip(pillShape()).background(LookColours.ButtonGlass).pressable(onDetails).semantics { contentDescription = words.details },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Info, null, tint = Color.White) }
    }
}

/** The last [height] fading out, so a picture meets the page under it with no line. */
private fun Modifier.fadeFootOf(height: Dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - height.toPx(), endY = size.height), blendMode = BlendMode.DstIn)
    }
