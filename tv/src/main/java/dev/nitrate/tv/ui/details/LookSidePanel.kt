package dev.nitrate.tv.ui.details

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.viewmodel.DetailsState
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.details.DetailsStyle
import dev.nitrate.core.details.DetailsTitleStyle
import dev.nitrate.core.details.DetailsTouch
import dev.nitrate.core.details.LookWords
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.showviews.look.LookColours
import dev.nitrate.showviews.look.rememberDrift
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.components.MediaCard

/*
 * Side panel (core `DetailsTop.SIDE_PANEL`): the words and everything to do in a solid panel down the left, the
 * whole artwork beside it with nothing over it, and under that what belongs with the title: the season's
 * episodes, a show's seasons, a film's cast. The rest of the page scrolls in the right-hand column only.
 */

/** The panel's width: the title and the buttons in one column, a little over a third of the screen. */
private val PanelWidth = 340.dp

private val PanelTop = 28.dp
private val PanelBottom = 28.dp

/** Between the words and Play, at the least. */
private val WordsGap = 16.dp

/** From the artwork's edge to the rows under it. */
internal val SidePagePadding = 24.dp

/** Four whole cards across the right-hand column. */
private val StripCard = 134.dp

/** The panel's own colour: the page's ground a step up, towards the title's colour where the page takes it. */
@Composable
private fun panelColour(style: DetailsStyle, tint: Color?): Color {
    val ground = lookGround(style, tint)
    return if (style.has(DetailsTouch.DRENCH) && tint != null) lerp(ground, tint, 0.12f) else lerp(ground, MaterialTheme.colorScheme.onBackground, 0.07f)
}

/**
 * The page in its two columns. Right from the panel goes to [strip] while [stripReady] (it is on the screen),
 * Left from the rows comes back to what was last focused in the panel (Play at first); Up and Down stay in
 * their own column.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SidePanelPage(
    style: DetailsStyle,
    tint: Color?,
    playFocus: FocusRequester,
    strip: FocusRequester,
    stripReady: () -> Boolean,
    onPanelFocused: (Boolean) -> Unit,
    panel: @Composable () -> Unit,
    rows: @Composable () -> Unit,
) {
    fun stays(d: FocusDirection) = d == FocusDirection.Up || d == FocusDirection.Down
    Row(Modifier.fillMaxSize()) {
        Box(
            Modifier.width(PanelWidth).fillMaxHeight().background(panelColour(style, tint))
                .onFocusChanged { onPanelFocused(it.hasFocus) }
                .focusProperties {
                    exit = { d -> if (stays(d)) FocusRequester.Cancel else if (d == FocusDirection.Right && stripReady()) strip else FocusRequester.Default }
                }
                .focusRestorer(playFocus).focusGroup(),
        ) { panel() }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds().focusProperties { exit = { d -> if (stays(d)) FocusRequester.Cancel else FocusRequester.Default } }.focusGroup()) {
            CompositionLocalProvider(LocalPagePadding provides SidePagePadding) { rows() }
        }
    }
}

/** What the panel gives up, in this order, until its words and buttons fit the screen's height together. */
internal object SideFit {
    const val SHORTER_STORY = 1
    const val SMALLER_TITLE = 2
    /** Credits, history and the end of a show's own lines go to the foot of the page's rows ([SideDetails]). */
    const val NO_CREDITS = 3
    const val ONE_LINE_STORY = 4
}

/** How far [SideFit] has gone in the panel (0: all of it); null outside a side panel. */
internal val LocalSideFit = compositionLocalOf<Int?> { null }

/**
 * The panel: the words from its top, everything to do along its bottom. Where both don't fit, the words give way
 * ([SideFit]); where that isn't enough (much bigger text), it scrolls just far enough to show what's focused, and
 * back to its top as soon as that shows it.
 */
@Composable
internal fun SidePanelColumn(words: @Composable () -> Unit, actions: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    val spec = remember(scroll) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
                offset + scroll.value + size <= containerSize -> -scroll.value.toFloat()
                offset + size > containerSize -> offset + size - containerSize
                offset < 0f -> offset
                else -> 0f
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen = maxHeight
        var fit by remember { mutableIntStateOf(0) }
        var wordsHeight by remember { mutableIntStateOf(0) }
        var actionsHeight by remember { mutableIntStateOf(0) }
        val room = with(LocalDensity.current) { (screen - PanelTop - PanelBottom - WordsGap).roundToPx() }
        LaunchedEffect(wordsHeight, actionsHeight, fit) { if (wordsHeight + actionsHeight > room && fit < SideFit.ONE_LINE_STORY) fit++ }
        val type = LocalLookType.current?.withStory(when { fit >= SideFit.ONE_LINE_STORY -> 1; fit >= SideFit.SHORTER_STORY -> 2; else -> 3 })
        CompositionLocalProvider(LocalBringIntoViewSpec provides spec, LocalSideFit provides fit, LocalLookType provides type) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = screen).padding(start = 48.dp, end = 28.dp, top = PanelTop, bottom = PanelBottom),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.fillMaxWidth().onSizeChanged { wordsHeight = it.height }, verticalArrangement = Arrangement.spacedBy(6.dp)) { words() }
                Column(Modifier.fillMaxWidth().padding(top = WordsGap).onSizeChanged { actionsHeight = it.height }, verticalArrangement = Arrangement.spacedBy(10.dp)) { actions() }
            }
        }
    }
}

/** The title in the panel's width: as large as it fits on one line, else on two, never breaking a word. */
@Composable
internal fun SidePanelTitle(item: MediaItem, name: String, style: DetailsTitleStyle, studio: String?, tagline: String?) {
    val caps = style == DetailsTitleStyle.TITLE_CARD || style == DetailsTitleStyle.BILLING
    val shown = if (caps) name.uppercase() else name
    val base = when (style) {
        DetailsTitleStyle.SERIF -> TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, letterSpacing = (-0.01).em)
        DetailsTitleStyle.TITLE_CARD -> TextStyle(fontWeight = FontWeight.Light, letterSpacing = 0.12.em)
        DetailsTitleStyle.BILLING -> TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Medium, letterSpacing = 0.08.em)
        DetailsTitleStyle.PLAIN, DetailsTitleStyle.BOLD -> TextStyle(fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em)
    }.let { MaterialTheme.typography.displaySmall.merge(it) }
    fun at(size: Int) = base.copy(fontSize = size.sp, lineHeight = (size * 1.08f).sp)
    val measurer = rememberTextMeasurer()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        studio?.takeIf { caps }?.let {
            val card = style == DetailsTitleStyle.TITLE_CARD
            Text((if (card) LookWords.studioLine(item, it) else LookWords.presents(it)).text().uppercase(),
                style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.16.em), color = if (card) LookColours.TitleCardGold else LookColours.Presents, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BoxWithConstraints {
            val room = constraints.maxWidth
            fun width(words: String, size: Int) = measurer.measure(words, at(size), maxLines = 1, softWrap = false).size.width
            val longest = shown.split(' ').maxBy { it.length }
            val small = (LocalSideFit.current ?: 0) >= SideFit.SMALLER_TITLE
            val one = listOf(46, 42, 38).firstOrNull { width(shown, it) <= room }
            val two = (if (small) listOf(30, 26) else listOf(38, 34, 30, 26)).firstOrNull { width(longest, it) <= room && measurer.measure(shown, at(it), constraints = Constraints(maxWidth = room)).lineCount <= 2 }
            Text(shown, style = at(one ?: two ?: 26), color = if (style == DetailsTitleStyle.BILLING) LookColours.Marquee else MaterialTheme.colorScheme.onBackground, maxLines = if (one != null) 1 else if (two != null) 2 else 3, overflow = TextOverflow.Ellipsis)
        }
        tagline?.takeIf { style == DetailsTitleStyle.TITLE_CARD }?.let { Text(it, style = lookType.fact, color = LookColours.TitleCardTagline, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

/** The first of the right-hand column: the whole artwork, uncropped and with nothing over it, and [strip] under it. */
@Composable
internal fun SideTop(style: DetailsStyle, item: MediaItem, repository: MediaServer, onStripFocused: (Boolean) -> Unit, strip: (@Composable () -> Unit)?) {
    Column {
        val scale = rememberDrift(moving(style))
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clipToBounds().background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.05f))) {
            safeArtUrl(item, repository)?.let { url ->
                AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale(); scaleY = scale() })
            }
            dev.nitrate.tv.ui.effects.ThemeVideoLayer(item, strength = 0f, centred = false)
        }
        if (strip != null) Box(Modifier.padding(top = 14.dp).onFocusChanged { onStripFocused(it.hasFocus) }) { strip() }
    }
}

/**
 * The season's episodes under the artwork, its seasons as chips above them. Coming in lands on [here] (the
 * page's own episode, or the one Play starts), which is marked: [thisId] is the episode the page is about.
 */
@Composable
internal fun EpisodeStrip(
    state: DetailsState,
    episodes: List<MediaItem>,
    here: MediaItem?,
    thisId: String?,
    /** The season is under way and [here] is next in it: it says so. */
    marksNext: Boolean,
    focus: FocusRequester,
    repository: MediaServer,
    onSelectSeason: (Int) -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem, Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.seasons.size > 1) SeasonSelector(state.seasons, state.selectedSeason, onSelectSeason)
        else state.seasons.firstOrNull()?.let { only ->
            Text(only.name.ifBlank { stringResource(R.string.details_rows_season_number, only.indexNumber.toString()) }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = SidePagePadding))
        }
        val safe = dev.nitrate.tv.ui.partners.spoilerSafe(episodes)
        // Another season starts at its own beginning, not where the last one was scrolled to.
        key(state.selectedSeason, safe.isEmpty()) {
            val start = safe.indexOfFirst { it.id == here?.id }.coerceAtLeast(0)
            val landing = remember { FocusRequester() }
            LazyRow(
                state = rememberLazyListState((start - 1).coerceAtLeast(0)),
                contentPadding = PaddingValues(horizontal = SidePagePadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                // Its room kept while another season's episodes are on their way.
                modifier = Modifier.heightIn(min = 122.dp).focusRequester(focus).focusRestorer(landing),
            ) {
                items(safe, key = { it.id }) { episode ->
                    val thisOne = episode.id == thisId
                    MediaCard(
                        item = episode,
                        imageUrl = repository.imageUrl(episode, ImageKind.PRIMARY, 300),
                        width = StripCard,
                        aspectRatio = 16f / 9f,
                        title = if (episode.spoiler) episode.name else "${episode.indexNumber ?: "–"}. ${episode.name}",
                        subtitle = if (thisOne) stringResource(R.string.details_screen_this_one)
                            else if (marksNext && episode.id == here?.id) stringResource(R.string.details_rows_next_up)
                            else (dev.nitrate.core.model.AirDates.status(episode, System.currentTimeMillis()) ?: episode.runtimeMs?.let(::formatRuntime))?.text(),
                        onClick = { if (!thisOne) onOpen(episode) else if (episode.isPlayable) onPlay(episode, false) },
                        onPlay = { if (episode.isPlayable) onPlay(episode, false) },
                        modifier = if (episode.id == safe[start].id) Modifier.focusRequester(landing) else Modifier,
                    )
                }
            }
        }
    }
}
