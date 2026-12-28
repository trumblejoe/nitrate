package dev.nitrate.mobile.ui

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.vector.ImageVector
import dev.nitrate.mobile.ui.res.home_screen_previous_title
import dev.nitrate.mobile.ui.res.home_screen_next_title
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.layout.layout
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
    val pointer = remember { MutableInteractionSource() }
    AlwaysDark { Box(Modifier.fillMaxWidth().height(height).hoverable(pointer)) {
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
                    TitleButtons(words[i], current, onPlay = { actions.playOrOpen(item) }, onDetails = { actions.open(item, sharedKey, details = true) })
                }
            }
        }
        TitleTurns(pager, pointer, dotsUp = 25.dp) { on ->
            Box(Modifier.width(if (on) 18.dp else 5.dp).height(5.dp).background(Color.White.copy(alpha = if (on) 0.95f else 0.4f), if (on) RoundedCornerShape(3.dp) else CircleShape))
        }
    } }
}

/**
 * The first title of a library's list in Steady (core `BrowseView.STEADY`): its artwork fading into the page, and its
 * name, facts and buttons in the same place whatever it is. On a narrow screen the artwork runs edge to edge, past the
 * list's own margins, with the words at its foot; on a wide one it's in the far top corner with the words beside it.
 * [playing] off (picking titles to edit): no buttons, and a tap anywhere is [onOpen].
 */
@Composable
internal fun SteadyFirst(item: MediaItem, actions: AppActions, onOpen: () -> Unit, playing: Boolean) {
    val words = titleWords(listOf(item), actions).first()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        val wide = maxWidth >= 600.dp
        val url = actions.server.largeTitleImage(item)
        // A title without artwork: just its words, with no empty space held over them.
        val picture = if (url == null) 0.dp else if (wide) 300.dp else (maxWidth + ScreenPadding * 2) * 9f / 16f
        if (url != null) Box(
            Modifier.align(Alignment.TopEnd).then(if (wide) Modifier.fillMaxWidth(0.62f).offset(x = ScreenPadding) else Modifier.pastMargins(ScreenPadding)).height(picture)
                .focusProperties { canFocus = false }.pressable(onOpen).semantics { contentDescription = item.spokenTitle }.fadeAround(side = wide),
        ) {
            AsyncImage(
                url, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().spoilerBlur(item),
            )
        }
        Column(
            Modifier.align(if (wide) Alignment.BottomStart else Alignment.TopStart).fillMaxWidth(if (wide) 0.46f else 1f).padding(top = if (url == null) 8.dp else if (wide) 96.dp else picture * 0.76f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(item.displayTitle, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = onPage(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (words.line.isNotEmpty()) Text(words.line, style = MaterialTheme.typography.bodyMedium, color = onPage().copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            // On a light page the bright button would be lost: the accent there.
            val light = pageGround().luminance() >= 0.5f
            if (playing) Box(Modifier.padding(top = 4.dp)) {
                TitleButtons(
                    words, true, onPlay = { actions.playOrOpen(item) }, onDetails = onOpen,
                    face = if (light) accentColor() else LookColours.BrightFace, ink = if (light) contentOn(accentColor()) else LookColours.BrightInk,
                )
            }
        }
    }
}

/** As wide as the screen from inside a list with [margin] either side. */
private fun Modifier.pastMargins(margin: Dp): Modifier = layout { measurable, constraints ->
    val extra = margin.roundToPx()
    val placed = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + extra * 2, maxWidth = constraints.maxWidth + extra * 2))
    layout(constraints.maxWidth, placed.height) { placed.place(-extra, 0) }
}

/** The picture itself fading out where the words are (its foot; with [side] its near side too), so it meets any page with no line. */
private fun Modifier.fadeAround(side: Boolean): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        fun kept(alpha: Float) = Color.Black.copy(alpha = alpha)
        drawRect(Brush.verticalGradient(0f to kept(0f), 0.1f to kept(1f), 0.5f to kept(0.95f), 0.72f to kept(0.4f), 0.88f to kept(0.1f), 1f to kept(0f)), blendMode = BlendMode.DstIn)
        if (side) drawRect(Brush.horizontalGradient(0f to kept(0f), 0.25f to kept(0.3f), 0.55f to kept(1f), 1f to kept(1f)), blendMode = BlendMode.DstIn)
    }

/**
 * Which large title this is, as dots ([dot], lit for the one in front) [dotsUp] from the foot, when there's more than
 * one. A finger swipes; a mouse can't, so a click on a dot goes to its title and, while the pointer ([pointer], the
 * picture's own hover) is over the picture, an arrow at each side goes to the one before or after. Not stops for the
 * arrow keys: the rows hold the same titles.
 */
@Composable
internal fun BoxScope.TitleTurns(pager: PagerState, pointer: MutableInteractionSource, dotsUp: Dp, /** Where the picture's end fades out: the arrow there keeps clear of it. */ endFade: Dp = 0.dp, dot: @Composable (Boolean) -> Unit) {
    val previous = stringResource(Res.string.home_screen_previous_title)
    val next = stringResource(Res.string.home_screen_next_title)
    if (pager.pageCount < 2) return
    val scope = rememberCoroutineScope()
    fun go(page: Int) { scope.launch { pager.animateScrollToPage(page) } }
    val target = 24.dp
    Row(
        Modifier.align(Alignment.BottomCenter).padding(bottom = dotsUp - 8.dp).clearAndSetSemantics { }
            // One place to click, each dot its share of it: nothing for a screen reader to stop at.
            .pointerInput(pager.pageCount) { detectTapGestures { at -> go((at.x / size.width * pager.pageCount).toInt().coerceIn(0, pager.pageCount - 1)) } },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(pager.pageCount) { i ->
            Box(Modifier.height(target).padding(horizontal = 3.dp), contentAlignment = Alignment.Center) { dot(i == pager.currentPage) }
        }
    }
    val over by pointer.collectIsHoveredAsState()
    if (!over) return
    val at = pager.targetPage
    if (at > 0) TurnArrow(Icons.AutoMirrored.Filled.KeyboardArrowLeft, previous, Modifier.align(Alignment.CenterStart)) { go(at - 1) }
    if (at < pager.pageCount - 1) TurnArrow(Icons.AutoMirrored.Filled.KeyboardArrowRight, next, Modifier.align(Alignment.CenterEnd).padding(end = endFade)) { go(at + 1) }
}

@Composable
private fun TurnArrow(icon: ImageVector, spoken: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.padding(horizontal = 12.dp).focusProperties { canFocus = false }.size(44.dp).clip(CircleShape).background(LookColours.ButtonGlass)
            .pressable(onClick).semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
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
        val stands = if (item.watchGroupId != null || TogetherRow.ofPlaylist(item) || together?.shares?.invoke(item) == true) TogetherRow.line(item, partners, standings) else null
        val button = when {
            // Its group is watching now: the button asks to join them.
            stands?.live == true && partners?.liveOn(item.watchGroupId)?.joined == false -> dev.nitrate.core.words.words("partners_party_join").text()
            // Its session waits to be started: the button asks to.
            TogetherRow.readyOn(item, partners) != null -> dev.nitrate.core.words.words("partners_party_start").text()
            item.kind == ItemKind.SERIES -> watch
            left != null -> stringResource(Res.string.home_screen_resume_left, left)
            item.user.positionMs > 0 -> resume
            else -> play
        }
        val group = stands?.let { listOfNotNull(it.tag?.text(), it.short.text()).distinct().joinToString("  ·  ") }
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
internal fun TitleButtons(words: TitleWords, focusable: Boolean, onPlay: () -> Unit, onDetails: () -> Unit, face: Color = LookColours.BrightFace, ink: Color = LookColours.BrightInk) {
    val focus = Modifier.focusProperties { canFocus = focusable }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            focus.weight(1f, fill = false).heightIn(min = 48.dp).clip(pillShape()).background(face).pressable(onPlay).padding(start = 20.dp, end = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.PlayArrow, null, tint = ink, modifier = Modifier.padding(end = 8.dp).size(24.dp))
            Text(words.button, color = ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
