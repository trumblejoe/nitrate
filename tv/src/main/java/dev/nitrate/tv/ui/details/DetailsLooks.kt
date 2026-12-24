package dev.nitrate.tv.ui.details

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedIconButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.viewmodel.DetailsState
import dev.nitrate.android.viewmodel.DetailsViewModel
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.details.DetailsLookFacts
import dev.nitrate.core.details.DetailsFacts
import dev.nitrate.core.details.DetailsPart
import dev.nitrate.core.details.DetailsStyle
import dev.nitrate.core.details.DetailsTitleStyle
import dev.nitrate.core.details.DetailsTop
import dev.nitrate.core.details.DetailsTouch
import dev.nitrate.core.details.ResumeStyle
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.Person
import dev.nitrate.core.model.formatClock
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.GenreLine
import dev.nitrate.tv.ui.components.ItemMetaLine
import dev.nitrate.tv.ui.components.LocalCentred
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.components.TitleOrLogo
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.core.details.LookPages
import dev.nitrate.core.details.LookWords
import dev.nitrate.showviews.look.LookButtonBar
import dev.nitrate.showviews.look.LookColours
import dev.nitrate.showviews.look.LookWrapping
import dev.nitrate.showviews.look.lookDrench
import dev.nitrate.showviews.look.lookShade
import dev.nitrate.showviews.look.posterGlow
import dev.nitrate.showviews.look.ratingRing
import dev.nitrate.showviews.look.rememberDrift
import dev.nitrate.showviews.look.sprockets

/*
 * The details-page looks other than Classic (core `details/DetailsLooks`): what's behind the page, the
 * header in each top's arrangement (artwork, poster, letterbox, side panel: `LookSidePanel.kt`), the title set in its style, Resume as a
 * button or a frame, the labelled buttons, and the touches (rings, faces, filmstrip, billing block).
 * Everything the classic header does still happens here: the guards, the Group or Individual pill and its
 * marks, what Play starts with, More, spoilers.
 */

/** The page's ground in a look: the theme's background, or with Colour from the artwork, the title's own colour darkened. */
@Composable
internal fun lookGround(style: DetailsStyle, tint: Color?): Color =
    dev.nitrate.showviews.look.lookGround(style, tint, MaterialTheme.colorScheme.background)

/** Whether the look moves (Moving artwork, unless Easy mode or reduced motion holds pages still). */
@Composable
internal fun moving(style: DetailsStyle): Boolean =
    style.has(DetailsTouch.MOTION) && !dev.nitrate.core.themes.TitleThemes.still(LocalDisplayPrefs.current)

/** Behind a page in a look: the artwork across the screen, the poster's colour, or dark for the letterbox. */
@Composable
internal fun LookBackdrop(style: DetailsStyle, item: MediaItem, repository: MediaServer, tint: Color?, faded: () -> Float = { 0f }) {
    val ground = lookGround(style, tint)
    val drench = style.has(DetailsTouch.DRENCH) && tint != null
    Box(Modifier.fillMaxSize().background(if (style.top == DetailsTop.LETTERBOX && !drench) Color.Black else ground)) {
        // (Side panel: one even colour, so the panel stands a step above the rows rather than beside a glow.)
        if (drench && style.top != DetailsTop.SIDE_PANEL) Box(Modifier.fillMaxSize().lookDrench(ground, tint!!))
        if (style.top == DetailsTop.ARTWORK || style.top == DetailsTop.FULL_FRAME) {
            val url = safeArtUrl(item, repository)
            val scale = rememberDrift(moving(style))
            if (url != null) AsyncImage(
                url, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale(); scaleY = scale(); transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.7f, 0.4f) },
            )
            dev.nitrate.tv.ui.effects.ThemeVideoLayer(item, strength = 0.7f, centred = false)
            // Lighter than Classic's shade: the picture is the point, the words keep a dark side (core
            // `LookPages.Shade`). Left alone (Artwork alone when idle), the shade lifts with the words.
            val shade = if (style.top == DetailsTop.FULL_FRAME) listOf(LookPages.Shade.FULL_FRAME_BOTTOM to true, LookPages.Shade.FULL_FRAME_SIDE to false)
                else listOf(LookPages.Shade.ARTWORK_SIDE to false, LookPages.Shade.ARTWORK_BOTTOM to true)
            Box(Modifier.fillMaxSize().lookShade(shade, ground, faded))
        } else if (style.top == DetailsTop.STEADY) {
            // In the far top corner, fading out before it reaches the words (core `pages/Steady`), over the drench where chosen.
            val scale = rememberDrift(moving(style))
            dev.nitrate.tv.ui.components.SteadyArt(seeThrough = drench) {
                Box(Modifier.fillMaxSize().clipToBounds()) {
                    safeArtUrl(item, repository)?.let { url ->
                        AsyncImage(
                            url, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale(); scaleY = scale(); transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.7f, 0.4f) },
                        )
                    }
                    dev.nitrate.tv.ui.effects.ThemeVideoLayer(item, strength = 0f, centred = false)
                }
            }
        } else if (style.top == DetailsTop.POSTER) {
            // The artwork itself across the right of the page (never a faint wash over all of it), fading into
            // the ground under the poster and the words, and at the foot where the rows begin.
            safeArtUrl(item, repository)?.let { url ->
                // The picture itself fades out (a mask, not a colour laid over it), so it melts into the
                // drench or the ground behind with no edge.
                AsyncImage(
                    url, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(Brush.horizontalGradient(0.3f to Color.Transparent, 0.6f to Color.Black.copy(alpha = 0.24f), 0.78f to Color.Black.copy(alpha = 0.6f), 1f to Color.Black.copy(alpha = 0.9f)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                            drawRect(Brush.verticalGradient(0.35f to Color.Black, 0.92f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                        },
                )
            }
        }
    }
}

/**
 * The artwork behind a page in a look: the title's own, except that an episode still a spoiler shows its
 * show's (a sharp picture that gives nothing away, rather than a blur).
 */
internal fun safeArtUrl(item: MediaItem, repository: MediaServer, hidden: Boolean): String? = LookPages.safeArtUrl(item, repository, hidden)

@Composable
internal fun safeArtUrl(item: MediaItem, repository: MediaServer): String? =
    safeArtUrl(item, repository, item.kind == ItemKind.EPISODE && dev.nitrate.tv.ui.partners.spoilerStill(item))

/**
 * The header of a page in a look: films, episodes and shows ([DetailsStyle.appliesTo]). [onFocused] says
 * when focus is in it, so the page sits at its top.
 */
@Composable
internal fun LookHeader(
    style: DetailsStyle,
    item: MediaItem,
    repository: MediaServer,
    state: DetailsState,
    vm: DetailsViewModel,
    playFocus: FocusRequester,
    onPlay: (MediaItem, Boolean) -> Unit,
    onManage: ((String) -> Unit)?,
    canCollect: Boolean,
    onOpen: (MediaItem) -> Unit,
    onBrowse: (String, String?, Int?) -> Unit,
    checkPlayback: (suspend (MediaItem) -> dev.nitrate.core.playback.PlaybackDiagnosis)?,
    applyPlaybackFix: suspend (MediaItem, dev.nitrate.core.playback.PlaybackFix) -> Unit,
    trackSetup: (suspend (MediaItem) -> dev.nitrate.core.playback.TrackSetup)?,
    pickTrack: suspend (MediaItem, dev.nitrate.core.playback.TrackSetup, dev.nitrate.core.model.StreamKind, Int) -> dev.nitrate.core.playback.TrackSetup,
    onPlayFrom: (MediaItem, Long) -> Unit,
    chat: dev.nitrate.android.playback.DetailsChat?,
    removeMadeTrack: (suspend (MediaItem, dev.nitrate.core.playback.TrackSetup, dev.nitrate.core.playback.TrackChoice) -> dev.nitrate.core.playback.TrackSetup)?,
    people: List<Person>,
    /** The season a show's page was opened at (a season's page): its name is the title, the show a quiet link above it. */
    season: MediaItem? = null,
    /** Steady: the page has a row under this for the file's details to go below ([SteadyDetails]), so its heading shows on the first screen. */
    detailsBelow: Boolean = false,
) {
    val prefs = LocalDisplayPrefs.current
    // What Play starts: the film or episode itself, a show's next episode, a season's first unwatched.
    val target: MediaItem? = LookPages.playTarget(item, state.nextUp, state.episodes, seasonPage = season != null).let { if (item.kind == ItemKind.SERIES || item.isPlayable) it else item }
    // The side panel's buttons fill it from edge to edge: their choices open to its right.
    androidx.compose.runtime.CompositionLocalProvider(dev.nitrate.tv.ui.lists.LocalChoicesToTheRight provides (style.top == DetailsTop.SIDE_PANEL)) {
    var moreOpen by remember { mutableStateOf(false) }
    // Where More is, so its list opens beside it.
    val moreAt = remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val parts = LookParts(
        style, item, target, repository, state, vm, playFocus, onPlay, onOpen, people, season,
        openMore = { moreOpen = true }, moreAt = moreAt, trackSetup = trackSetup, pickTrack = pickTrack, chat = chat, removeMadeTrack = removeMadeTrack, detailsBelow = detailsBelow,
    )
    // Every look reads the same way: the words above, everything to do in one glass bar under them
    // (docs/design.md).
    LookFrame(
        style, poster = season?.takeIf { it.images.primary != null } ?: item, letterbox = item, repository = repository,
        title = { parts.Title() },
        words = { inBand ->
            if (inBand) {
                // The letterbox has the title in its band: the rest, centred, under the buttons.
                if (item.kind == ItemKind.EPISODE) EpisodePlace(item, state, onOpen)
                if (season != null) QuietLink(item.displayTitle) { onOpen(item) }
                if (style.has(DetailsTouch.BILLING_BLOCK)) BillingBlock(item, centred = true)
                parts.FactsLine()
                if (parts.rings) RatingRings(item)
                parts.Overview()
                parts.MoreFacts()
            } else parts.Words()
        },
        actions = { parts.Actions() },
        below = { parts.Below() },
        tuck = if (season != null) SteadySeasonTuck else 0.dp,
    )
    if (moreOpen) MorePanel(item, repository, target, canCollect, onManage, onBrowse, checkPlayback, applyPlaybackFix, onPlayFrom, onPlay = { onPlay(it, false) },
        onOpenShow = { id -> onOpen(MediaItem(id, "", ItemKind.SERIES)) }, places = placesOf(item, season, state, onOpen), anchor = moreAt.value) { moreOpen = false }
    }
}

/**
 * How a page in a look is arranged by its top (core `DetailsTop`), whatever the page is (a title, a season, a
 * collection, a playlist): the words above, everything to do under them, then [below]. [words] is told whether
 * the title sits in the letterbox's band (it then leaves the title out and is centred under the buttons).
 */
@Composable
internal fun LookFrame(
    style: DetailsStyle,
    poster: MediaItem,
    letterbox: MediaItem,
    repository: MediaServer,
    title: @Composable () -> Unit,
    words: @Composable (inBand: Boolean) -> Unit,
    actions: @Composable () -> Unit,
    below: @Composable () -> Unit,
    /** Steady: how far what's under the header comes up beneath the buttons, when it has room of its own above it (a season's bar). */
    tuck: androidx.compose.ui.unit.Dp = 0.dp,
) = androidx.compose.runtime.CompositionLocalProvider(LocalLookType provides lookTypeFor(style.top)) {
    when (style.top) {
        DetailsTop.POSTER -> Column(Modifier.fillMaxWidth().padding(start = PagePadding + 12.dp, end = PagePadding, top = 32.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                PosterCard(poster, repository, LocalTint.current)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { words(false) }
            }
            actions()
            below()
        }
        DetailsTop.LETTERBOX -> CompositionLocalCentred {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Letterbox(letterbox, repository) { title() }
                Box(Modifier.padding(horizontal = PagePadding)) { actions() }
                Column(Modifier.padding(horizontal = PagePadding + 96.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    words(true)
                    below()
                }
            }
        }
        // Full screen: the picture has the screen; the words and the bar sit along its bottom, and what's
        // under them (the file's details, partners) waits below the first screen.
        DetailsTop.FULL_FRAME -> Column(Modifier.fillMaxWidth().padding(horizontal = PagePadding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val screen = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
            Column(
                Modifier.fillMaxWidth().heightIn(min = screen).padding(top = 48.dp, bottom = 44.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.Bottom),
            ) {
                Column(Modifier.fillMaxWidth(0.8f), verticalArrangement = Arrangement.spacedBy(8.dp)) { words(false) }
                Column(Modifier.padding(top = ActionsGap - 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { actions() }
            }
            below()
        }
        // Steady: the words and the buttons exactly where a Steady page of rows has its words and cards, and the
        // next section's heading showing at the bottom of the first screen.
        DetailsTop.STEADY -> {
            val frame = dev.nitrate.tv.ui.components.SteadyFrame
            val screen = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
            Column(Modifier.fillMaxWidth().layout { measurable, limits ->
                val placed = measurable.measure(limits)
                layout(placed.width, (placed.height - tuck.roundToPx()).coerceAtLeast(0)) { placed.place(0, 0) }
            }.heightIn(min = screen - SteadyPeek - tuck).padding(start = PagePadding, end = PagePadding, top = frame.WordsTop)) {
                Column(Modifier.widthIn(max = frame.WordsWidth).heightIn(min = frame.WordsHeight), verticalArrangement = Arrangement.spacedBy(4.dp)) { words(false) }
                Column(Modifier.padding(top = frame.Gap + 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { actions(); below() }
            }
        }
        DetailsTop.SIDE_PANEL -> SidePanelColumn({ words(false) }) { actions(); below() }
        else -> Column(Modifier.padding(start = PagePadding, end = PagePadding, top = 48.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.fillMaxWidth(0.66f), verticalArrangement = Arrangement.spacedBy(8.dp)) { words(false) }
            Column(Modifier.padding(top = ActionsGap - 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { actions() }
            Column(Modifier.fillMaxWidth(0.7f), verticalArrangement = Arrangement.spacedBy(14.dp)) { below() }
        }
    }
}

/**
 * The sizes of a look's words, one step apart under the title: the story, the facts (credits, history and what
 * Play starts with alike), then the file's details; and the facts' and details' strengths of the page's one ink.
 */
internal class LookType(
    val story: androidx.compose.ui.text.TextStyle,
    val fact: androidx.compose.ui.text.TextStyle,
    val file: androidx.compose.ui.text.TextStyle,
    val quiet: Color,
    val faint: Color,
    /** How many lines of the description show before it opens. */
    val storyLines: Int = 2,
) {
    fun withStory(lines: Int) = LookType(story, fact, file, quiet, faint, lines)
}

/** Set by [LookFrame]; null on Classic and on Steady, whose words keep the sizes of its page of rows. */
internal val LocalLookType = androidx.compose.runtime.compositionLocalOf<LookType?> { null }

/** The sizes in use here: the look's, else the theme's own. */
internal val lookType: LookType
    @Composable get() = LocalLookType.current ?: MaterialTheme.typography.let {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        LookType(it.bodyLarge, it.titleSmall, it.bodySmall, quiet, quiet)
    }

@Composable
private fun lookTypeFor(top: DetailsTop): LookType? = if (top == DetailsTop.STEADY) null else MaterialTheme.typography.let {
    val ink = MaterialTheme.colorScheme.onBackground
    LookType(
        story = it.bodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp, letterSpacing = 0.sp),
        fact = it.titleSmall.copy(fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
        file = it.bodySmall.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        quiet = ink.copy(alpha = 0.82f), faint = ink.copy(alpha = 0.66f),
    )
}

/** Between the buttons: room for the focused one to grow without touching the next. */
internal val ButtonGap = 12.dp

/** Every button's height, Play's included. */
private val ButtonHeight = 48.dp

/** The previous and next arrows beside an episode's title: smaller than the page's buttons, so the title leads. */
private val NeighbourSize = 40.dp

/** The side panel's row of marks: as wide as the panel between them, a little lower than Play. */
private val SideMarkHeight = 44.dp

/** How far the words stand from what there is to do under them: more than between any two lines of words. */
private val ActionsGap = 22.dp

/** How much of the first screen a Steady page leaves for what's under it: the page's gap and the next section's heading. */
private val SteadyPeek = 76.dp

/** A season's bar has 24 dp above it for when it's at the top of the screen: most of that goes under the buttons. */
private val SteadySeasonTuck = 20.dp

/** The title's colour, for the poster's glow (set by the page). */
internal val LocalTint = androidx.compose.runtime.compositionLocalOf<Color?> { null }

@Composable
internal fun CompositionLocalCentred(content: @Composable () -> Unit) =
    androidx.compose.runtime.CompositionLocalProvider(LocalCentred provides true) { content() }

/** The pieces of a look's header, each placed by the top's arrangement. */
private class LookParts(
    val style: DetailsStyle,
    val item: MediaItem,
    val target: MediaItem?,
    val repository: MediaServer,
    val state: DetailsState,
    val vm: DetailsViewModel,
    val playFocus: FocusRequester,
    val onPlay: (MediaItem, Boolean) -> Unit,
    val onOpen: (MediaItem) -> Unit,
    val people: List<Person>,
    val season: MediaItem?,
    val openMore: () -> Unit,
    val moreAt: androidx.compose.runtime.MutableState<androidx.compose.ui.geometry.Rect?>,
    val trackSetup: (suspend (MediaItem) -> dev.nitrate.core.playback.TrackSetup)?,
    val pickTrack: suspend (MediaItem, dev.nitrate.core.playback.TrackSetup, dev.nitrate.core.model.StreamKind, Int) -> dev.nitrate.core.playback.TrackSetup,
    val chat: dev.nitrate.android.playback.DetailsChat?,
    val removeMadeTrack: (suspend (MediaItem, dev.nitrate.core.playback.TrackSetup, dev.nitrate.core.playback.TrackChoice) -> dev.nitrate.core.playback.TrackSetup)?,
    val detailsBelow: Boolean,
) {
    /** The title, facts, rings and description, top to bottom. */
    @Composable
    fun Words() {
        // An episode: where it belongs in a quiet line above, its own name as the title; a season: its show
        // above its name (docs/design.md).
        if (item.kind == ItemKind.EPISODE) Above { EpisodePlace(item, state, onOpen) }
        if (season != null) Above { Box(Modifier.offset(x = (-12).dp)) { QuietLink(item.displayTitle) { onOpen(item) } } }
        // Steady: the genres in the quiet line every page has over its title.
        if (steady && item.kind != ItemKind.EPISODE && season == null)
            dev.nitrate.tv.ui.components.SteadyKicker(item.genres.orEmpty().take(3).takeIf { LocalDisplayPrefs.current.genres }?.joinToString(", "))
        Title()
        // What it is, the facts on one line, the story, then who made it (docs/design.md).
        FactsLine()
        if (rings) RatingRings(item)
        if (style.has(DetailsTouch.BILLING_BLOCK)) BillingBlock(item, centred = false)
        Overview()
        // Steady keeps the words to the frame's room: who made it goes under the buttons.
        if (!steady && (item.kind == ItemKind.SERIES || (LocalSideFit.current ?: 0) < SideFit.NO_CREDITS)) MoreFacts()
    }

    /** The links above a title: on Steady in the quiet line's own room, so the title is where every page has it. */
    @Composable
    private fun Above(links: @Composable () -> Unit) {
        if (steady) Box(Modifier.height(dev.nitrate.tv.ui.components.SteadyFrame.KickerHeight).wrapContentHeight(unbounded = true)) { links() } else links()
    }

    private val steady: Boolean get() = style.top == DetailsTop.STEADY
    private val side: Boolean get() = style.top == DetailsTop.SIDE_PANEL

    /** Rings, except on Full screen, where the ratings stay in the facts line and the picture keeps the room. */
    val rings: Boolean get() = LookPages.rings(style) && season == null

    @Composable
    fun Title() {
        val prefs = LocalDisplayPrefs.current
        val studio = item.studios.firstOrNull()
        // An episode's title is its own name (spoiler-safe: "Episode 4" while it's hidden); the show is above.
        val name = when {
            season != null -> season.name.ifBlank { stringResource(R.string.details_header_season_number, "${season.indexNumber}") }
            item.kind == ItemKind.EPISODE -> dev.nitrate.tv.ui.partners.spoilerSafe(item).name
            else -> item.displayTitle
        }
        val own = item.kind != ItemKind.EPISODE && season == null
        // The side panel sets it to its own width; the episodes either side are in the row beside it, so no arrows.
        if (side) {
            val logo = repository.logoUrl(item).takeIf { own && style.title == DetailsTitleStyle.PLAIN && prefs.logos }
            if (logo != null) TitleOrLogo(item, logo) else SidePanelTitle(item, name, style.title, studio, item.tagline?.takeIf { prefs.tagline && own })
            return
        }
        if (item.kind != ItemKind.EPISODE) { LookTitle(item, name, style.title, repository.logoUrl(item).takeIf { own }, studio, item.tagline?.takeIf { prefs.tagline && own }); return }
        // An episode: the ones either side as a pair after its name, so moving through a season turns pages and the
        // name starts on the edge every other line does. Centred (the letterbox), one each side keeps it in the middle.
        val (before, after) = if (prefs.shows(DetailsPart.NEIGHBOURS)) DetailsFacts.neighbours(item, state.allEpisodes) else null to null
        val previous = @Composable { before?.let { b -> RoundAction(androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.details_looks_previous_episode, DetailsFacts.label(b).text()), size = NeighbourSize) { onOpen(b) } }; Unit }
        val centred = LocalCentred.current
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (centred) previous()
            Box(Modifier.weight(1f, fill = false)) { LookTitle(item, name, style.title, null, studio, null) }
            if (!centred && (before != null || after != null)) Spacer(Modifier.width(4.dp))
            if (!centred) previous()
            after?.let { a -> RoundAction(androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.details_looks_next_episode, DetailsFacts.label(a).text()), size = NeighbourSize) { onOpen(a) } }
        }
    }

    /** The facts on one line, the genres in it (rings stand in for the ratings in words). */
    @Composable
    fun FactsLine() {
        // A season: how many episodes, how many watched and how long.
        if (season != null) { SeasonFactsLine(state.episodes); return }
        // An episode named in its title leads with its number; one still hidden is already "Episode 4".
        val safe = if (item.kind == ItemKind.EPISODE) dev.nitrate.tv.ui.partners.spoilerSafe(item) else null
        val lead = safe?.takeIf { !it.spoiler }?.indexNumber?.let { LookWords.episodeNumber(it).text() }
        ItemMetaLine(item, showRatings = !rings, withGenres = !steady || item.kind == ItemKind.EPISODE, lead = lead,
            color = if (steady) dev.nitrate.tv.ui.components.steadyQuiet else lookType.quiet, style = lookType.fact, separator = if (steady) "   ·   " else "  ·  ", lines = if (side) 2 else 1)
    }

    @Composable
    fun MoreFacts() {
        // A show's airing, network and how far through it; a film's or episode's credits (unless the
        // billing block names them) and history.
        if (season != null) return
        if (item.kind == ItemKind.SERIES) ShowFacts(item, state)
        else if (item.isPlayable) {
            // Close together: both are quiet lines about the title.
            val lines = @Composable {
                if (!style.has(DetailsTouch.BILLING_BLOCK)) CreditsLine(item)
                HistoryLine(item, state.watches)
            }
            if (steady) lines()
            else Column(verticalArrangement = Arrangement.spacedBy(2.dp), horizontalAlignment = if (LocalCentred.current) Alignment.CenterHorizontally else Alignment.Start) { lines() }
        }
    }

    @Composable
    fun Overview() {
        val prefs = LocalDisplayPrefs.current
        // A season's own description when it has one, else the show's; spoilers go by what the page is about.
        val about = season ?: item
        (season?.overview?.takeIf { it.isNotBlank() } ?: item.overview)?.takeIf { prefs.overview && it.isNotBlank() }?.let { overview ->
            var revealed by remember(item.id, season?.id) { mutableStateOf(false) }
            if (!dev.nitrate.tv.ui.partners.descriptionHidden(about) || revealed) Box(Modifier.widthIn(max = 640.dp)) { Description(overview, about.name) }
            else Box(Modifier.offset(x = (-12).dp)) { QuietLink(stringResource(R.string.details_header_plot_hidden), HiddenIcon) { revealed = true } }
        }
    }

    /**
     * Everything to do, together under the words: Resume (or Play) and the buttons beside it, each with its
     * name inside it, then what Play starts with (on a line of its own where there isn't room).
     */
    @Composable
    fun Actions() {
        val centred = LocalCentred.current
        val marks = dev.nitrate.tv.ui.partners.LocalGroupMarks.current
        val resumeMs = target?.user?.positionMs ?: 0L
        val frame = style.resume == ResumeStyle.FRAME && target != null
        // Group or Individual, for a title in one of the user's groups.
        dev.nitrate.tv.ui.partners.ViewingPill(item)
        val play = { target?.let { onPlay(it, false) }; Unit }
        if (side) {
            // As wide as the panel, each a row of its own: Play, the marks side by side, then what Play starts with.
            if (frame) ResumeFrame(target, item, resumeMs, repository, playFocus, Modifier.fillMaxWidth().aspectRatio(2.1f), play)
            else ResumeButton(item, target, resumeMs, playFocus, play, wide = true)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Marks(resumeMs, Modifier.weight(1f).height(SideMarkHeight)) }
            StartsWithLine(item, target, trackSetup, pickTrack, chat, removeMadeTrack, asButtons = true, stacked = true)
        } else LookButtonBar(
            centred,
            // Steady's page is its own dark ground beside the buttons, with its room under them spoken for; on every
            // other look a line beside them would run out over the artwork.
            beside = steady, gap = if (steady) 16.dp else 24.dp,
            choicesInset = 12.dp,
            choices = {
                // What Play starts with, in the same glass as the buttons; a show's finish time last.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StartsWithLine(item, target, trackSetup, pickTrack, chat, removeMadeTrack, asButtons = true)
                }
            },
        ) {
            LookWrapping(gap = if (steady) 8.dp else ButtonGap) {
                if (frame) ResumeFrame(target, item, resumeMs, repository, playFocus, onClick = play)
                else ResumeButton(item, target, resumeMs, playFocus, play)
                Marks(resumeMs)
            }
        }
        val actionError = vm.state.collectAsState().value.actionError
        actionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    }

    /** The buttons after Play: From start, Trailer, Watched (or the group's mark), Favourite and More. [cell]: each by its icon alone in this room (the side panel). */
    @Composable
    private fun Marks(resumeMs: Long, cell: Modifier? = null) {
        val marks = dev.nitrate.tv.ui.partners.LocalGroupMarks.current
        val trailer = state.extras.firstOrNull { it.extraType == "Trailer" }
        val context = androidx.compose.ui.platform.LocalContext.current
        val named = @Composable { icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit ->
            if (cell != null) RoundAction(icon, label, active, modifier = cell, onClick = onClick) else PillAction(icon, label, active, onClick)
        }
        if (resumeMs > 0 && target != null) RoundAction(Icons.Filled.Refresh, stringResource(R.string.details_header_from_start), modifier = cell) { onPlay(target, true) }
        if (trailer != null || item.remoteTrailers.isNotEmpty()) named(TrailerIcon, stringResource(R.string.details_header_trailer), false) {
            if (trailer != null) onPlay(trailer, true)
            else runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(item.remoteTrailers.first().url))) }
        }
        // Individual: the check; Group: the people mark (never both).
        // Watched and Favourite by their marks alone (their names spoken): the page's words come first.
        if (marks == null) RoundAction(
            Icons.Filled.Check,
            if (item.user.played) stringResource(R.string.details_header_watched) else stringResource(R.string.details_header_mark_watched),
            active = item.user.played, modifier = cell, onClick = vm::togglePlayed,
        )
        dev.nitrate.tv.ui.partners.groupMarkFor(item)?.let { g ->
            named(
                dev.nitrate.tv.ui.partners.GroupIcon, dev.nitrate.core.partners.GroupMarks.label(g, item).text(),
                dev.nitrate.core.partners.GroupMarks.watched(g, item),
            ) { marks?.toggle(g, item) }
        }
        RoundAction(
            if (item.user.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            stringResource(R.string.details_header_favourite), active = item.user.isFavorite, modifier = cell, onClick = vm::toggleFavorite,
        )
        RoundAction(Icons.Filled.MoreVert, stringResource(R.string.details_header_more), at = { moreAt.value = it }, modifier = cell, onClick = openMore)
    }

    /** Under the buttons: the file's details and partners' progress (the faces are the page's own row, under the bar). */
    @Composable
    fun Below() {
        // On one line where they fit, so the next section's heading still shows at the foot of the first screen.
        if (steady && season == null) { if (item.kind == ItemKind.SERIES) SteadyShowLine(item, state) else LookWrapping(gap = 28.dp) { MoreFacts() } }
        if (item.isPlayable && !(steady && detailsBelow)) TechnicalLines(item)
        val partners = dev.nitrate.tv.ui.partners.LocalPartnerProgress.current
        val notStarted = stringResource(R.string.details_header_not_started)
        partners.groupBy { it.groupId }.values.forEach { group ->
            Text(
                stringResource(R.string.details_header_watching_with, group.joinToString(", ") { "${it.userName} (${it.last ?: notStarted})" }),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** The title in the look's type: the logo or bold name, a title card, a serif, or marquee capitals. */
@Composable
internal fun LookTitle(item: MediaItem, name: String, style: DetailsTitleStyle, logoUrl: String?, studio: String?, tagline: String?) {
    val centred = LocalCentred.current
    val align = if (centred) TextAlign.Center else null
    when (style) {
        DetailsTitleStyle.PLAIN -> if (logoUrl != null || item.kind != dev.nitrate.core.model.ItemKind.EPISODE) TitleOrLogo(item, logoUrl)
            else Text(name, style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = align)
        DetailsTitleStyle.BOLD -> dev.nitrate.tv.ui.components.SteadyTitle(name, align = align)
        DetailsTitleStyle.TITLE_CARD -> Column(horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
            studio?.let {
                Text(LookWords.studioLine(item, it).text().uppercase(), style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.36.em), color = LookColours.TitleCardGold)
                Box(Modifier.padding(top = 10.dp).width(220.dp).height(1.dp).background(Brush.horizontalGradient(listOf(LookColours.TitleCardGold, Color.Transparent))))
            }
            Text(
                name.uppercase(), style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Light, letterSpacing = 0.2.em, fontSize = 56.sp, lineHeight = 60.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = align, modifier = Modifier.padding(top = 8.dp),
            )
            tagline?.let { Text(it, style = MaterialTheme.typography.titleLarge.copy(fontStyle = FontStyle.Italic, fontWeight = FontWeight.Light), color = LookColours.TitleCardTagline, modifier = Modifier.padding(top = 6.dp)) }
        }
        DetailsTitleStyle.SERIF -> Text(
            name, style = MaterialTheme.typography.displayMedium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, fontSize = 52.sp, lineHeight = 56.sp, letterSpacing = (-0.01).em),
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = align,
        )
        DetailsTitleStyle.BILLING -> Column(horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
            studio?.let { Text(LookWords.presents(it).text().uppercase(), style = MaterialTheme.typography.labelLarge.copy(fontFamily = Condensed, letterSpacing = 0.45.em), color = LookColours.Presents) }
            Text(
                name.uppercase(), style = MaterialTheme.typography.displayLarge.copy(fontFamily = Condensed, fontWeight = FontWeight.Medium, fontSize = 80.sp, lineHeight = 84.sp, letterSpacing = 0.1.em),
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align, color = LookColours.Marquee,
            )
        }
    }
}

/** Condensed capitals for marquee titles and billing blocks (the system's own condensed face). */
internal val Condensed: FontFamily by lazy {
    FontFamily(androidx.compose.ui.text.font.Typeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL)))
}

/** Play or Resume as the page's one bright button, with the time left beside its name. */
@Composable
private fun ResumeButton(item: MediaItem, target: MediaItem?, resumeMs: Long, focus: FocusRequester, onClick: () -> Unit, wide: Boolean = false) {
    val label = when {
        target == null -> stringResource(R.string.details_header_play)
        item.kind == ItemKind.SERIES -> dev.nitrate.core.details.ShowPages.playLabel(target)
        resumeMs > 0 -> LookWords.resume.text()
        else -> stringResource(R.string.details_header_play)
    }
    // Beside its name: the time left, or for a show when what it starts would end.
    val left = LookPages.left(target, resumeMs)?.text() ?: finishText(target).takeIf { item.kind == ItemKind.SERIES }
    BrightButton(label, left, enabled = target != null && (item.kind == ItemKind.SERIES || item.isPlayable), focus = focus, wide = wide, progress = if (wide) LookPages.progress(target) else null, onClick = onClick)
}

/** The page's one bright button (docs/design.md): [label], with [sub] (the time left) beside it. [wide]: as wide as its column, [sub] at its far end and [progress] along its foot. */
@Composable
internal fun BrightButton(label: String, sub: String?, enabled: Boolean = true, focus: FocusRequester? = null, wide: Boolean = false, progress: Float? = null, icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Filled.PlayArrow, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = (if (focus != null) Modifier.focusRequester(focus) else Modifier).then(if (wide) Modifier.fillMaxWidth().height(ButtonHeight + 2.dp) else Modifier.height(ButtonHeight)),
        contentPadding = if (wide) PaddingValues(0.dp) else PaddingValues(start = 14.dp, end = 20.dp),
        // It is wide: the usual tenth would carry its ends into its neighbour.
        scale = androidx.tv.material3.ButtonDefaults.scale(focusedScale = if (wide) 1.02f else 1.04f),
        // The page's one bright button, light whether or not it has focus (focus grows it and rings it).
        colors = androidx.tv.material3.ButtonDefaults.colors(
            containerColor = BrightFace.copy(alpha = 0.9f), contentColor = BrightInk,
            focusedContainerColor = BrightFace, focusedContentColor = BrightInk,
        ),
        border = androidx.tv.material3.ButtonDefaults.border(
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, BrightFace.copy(alpha = 0.45f)), inset = (-5).dp),
        ),
    ) {
        if (wide) {
            val done = LookColours.Progress
            val name = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold)
            val measurer = androidx.compose.ui.text.rememberTextMeasurer()
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                val room = constraints.maxWidth - with(androidx.compose.ui.platform.LocalDensity.current) { 74.dp.roundToPx() }
                fun width(words: String, style: androidx.compose.ui.text.TextStyle) = measurer.measure(words, style, maxLines = 1, softWrap = false).size.width
                val subStyle = listOf(16, 14).map { MaterialTheme.typography.titleSmall.copy(fontSize = it.sp, letterSpacing = 0.sp) }.firstOrNull { sub != null && width(label, name) + width(sub, it) <= room }
                Row(
                    Modifier.fillMaxSize().drawBehind {
                        if (progress == null) return@drawBehind
                        val h = 4.dp.toPx()
                        drawRect(BrightInk.copy(alpha = 0.16f), androidx.compose.ui.geometry.Offset(0f, size.height - h), androidx.compose.ui.geometry.Size(size.width, h))
                        drawRect(done, androidx.compose.ui.geometry.Offset(0f, size.height - h), androidx.compose.ui.geometry.Size(size.width * progress, h))
                    }.padding(start = 14.dp, end = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
                    Text(label, style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp, end = 8.dp).weight(1f))
                    // The name whole first: the time left goes a size down, or out, before "Play S2:E4" is cut short.
                    if (sub != null && subStyle != null) Text(sub, style = subStyle, color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.72f), maxLines = 1)
                }
            }
            return@Button
        }
        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp).align(Alignment.CenterVertically))
        // As tall as the button, so everything in the line centres on its middle.
        Spacer(Modifier.fillMaxHeight().width(8.dp))
        Text(label, style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1, modifier = Modifier.align(Alignment.CenterVertically))
        sub?.let {
            Text(it, style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp, letterSpacing = 0.sp), color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.72f), maxLines = 1,
                modifier = Modifier.padding(start = 10.dp).align(Alignment.CenterVertically))
        }
    }
}

/** Resume as a picture: the chapter it was left in (else the title's own picture), with where and how far. */
@Composable
private fun ResumeFrame(target: MediaItem, item: MediaItem, resumeMs: Long, repository: MediaServer, focus: FocusRequester, shape: Modifier = Modifier.width(240.dp).aspectRatio(16f / 9f), onClick: () -> Unit) {
    val chapter = DetailsLookFacts.chapterAt(target.chapters, resumeMs)
    val url = chapter?.takeIf { target.chapters[it].imageTag != null }?.let { repository.chapterImageUrl(target, it, 640) }
        ?: if (target.kind == ItemKind.EPISODE) repository.imageUrl(target, ImageKind.PRIMARY, 360) else repository.backdropUrl(target)
    val hidden = dev.nitrate.tv.ui.partners.spoilerStill(target)
    val label = when {
        item.kind == ItemKind.SERIES -> dev.nitrate.core.details.ShowPages.playLabel(target)
        resumeMs > 0 -> stringResource(R.string.details_header_resume_from, formatClock(resumeMs))
        else -> stringResource(R.string.details_header_play)
    }
    val where = chapter?.takeIf { resumeMs > 0 && !hidden }?.let { i -> target.chapters[i].name.takeIf { it.isNotBlank() } ?: stringResource(R.string.details_parts_chapter_number, i + 1) }
    val pct = target.user.playedPercentage?.toFloat()?.div(100f)?.takeIf { resumeMs > 0 }
    Surface(
        onClick = onClick,
        modifier = Modifier.focusRequester(focus).then(shape).semantics { contentDescription = label },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        border = ClickableSurfaceDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(12.dp))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(containerColor = LookColours.FrameGround, focusedContainerColor = LookColours.FrameGround),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(if (hidden) Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp) else Modifier))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
            Row(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(30.dp).background(Color.White, CircleShape), Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color(0xFF0A0D16), modifier = Modifier.size(20.dp))
                }
                Column {
                    Text(label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    where?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            if (pct != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.25f))) {
                Box(Modifier.fillMaxWidth(pct.coerceIn(0f, 1f)).height(3.dp).background(LookColours.Progress))
            }
        }
    }
}

/** The bright button's face and the ink on it. */
private val BrightFace = LookColours.BrightFace
private val BrightInk = LookColours.BrightInk

/** A button with its icon and name inside it, the same height as every other in the bar. */
@Composable
internal fun PillAction(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    dev.nitrate.tv.ui.theme.OutlinedButton(
        onClick = onClick, modifier = Modifier.height(ButtonHeight),
        contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
        // Filled with dark glass, never see-through: the name stays clear over busy, bright artwork.
        colors = androidx.tv.material3.OutlinedButtonDefaults.colors(containerColor = ButtonGlass, contentColor = Color.White),
        border = dev.nitrate.tv.ui.theme.glassEdge(),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp).align(Alignment.CenterVertically),
            tint = if (active) MaterialTheme.colorScheme.primary else androidx.tv.material3.LocalContentColor.current)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp), maxLines = 1, modifier = Modifier.align(Alignment.CenterVertically))
    }
}

/** A round button for what everyone knows by its mark (Watched, Favourite, More); its name is spoken, [active] in the accent. */
@Composable
internal fun RoundAction(icon: ImageVector, label: String, active: Boolean = false, at: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null, size: androidx.compose.ui.unit.Dp = ButtonHeight, modifier: Modifier? = null, onClick: () -> Unit) {
    OutlinedIconButton(
        onClick = onClick,
        modifier = (modifier ?: Modifier.size(size)).then(if (at != null) Modifier.onGloballyPositioned { at(it.boundsInWindow()) } else Modifier),
        colors = androidx.tv.material3.OutlinedIconButtonDefaults.colors(containerColor = ButtonGlass, contentColor = Color.White),
        shape = dev.nitrate.tv.ui.theme.themedIconShape(),
        border = dev.nitrate.tv.ui.theme.glassEdge(icon = true),
    ) { Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp), tint = if (active) MaterialTheme.colorScheme.primary else androidx.tv.material3.LocalContentColor.current) }
}

/**
 * The fill of the looks' quieter buttons (the round ones, Audio, Subtitles…) while not focused: dark glass,
 * so what's on them reads over any artwork behind (focused, they take the theme's own light face).
 */
internal val ButtonGlass = LookColours.ButtonGlass

/** The poster, large, glowing in the title's colour. */
@Composable
internal fun PosterCard(item: MediaItem, repository: MediaServer, tint: Color?) {
    Box(Modifier.width(186.dp).aspectRatio(2f / 3f)) {
        // A radial fade rather than Modifier.blur, which older TVs (before Android 12) draw as a hard box.
        Box(Modifier.fillMaxSize().posterGlow(tint))
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(LookColours.PosterGround).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))) {
            repository.imageUrl(item, ImageKind.PRIMARY, 720)?.let { AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
    }
}

private fun Modifier.fillMaxSize(): Modifier = this.fillMaxSize()

/** The theme video playing silently in a widescreen frame (the artwork where there's none), the title low on it. */
@Composable
internal fun Letterbox(item: MediaItem, repository: MediaServer, title: @Composable () -> Unit) {
    val prefs = LocalDisplayPrefs.current
    Box(Modifier.fillMaxWidth().padding(top = 28.dp).height(320.dp).background(Color.Black)) {
        repository.backdropUrl(item)?.let { AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        // The letterbox is where a title's own video plays: wanted here whatever Theme videos says elsewhere.
        androidx.compose.runtime.CompositionLocalProvider(LocalDisplayPrefs provides prefs.copy(themeVideos = true)) {
            dev.nitrate.tv.ui.effects.ThemeVideoLayer(item, strength = 0.3f, centred = true)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.92f))))
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp, start = PagePadding, end = PagePadding)) { title() }
    }
}

/** The community and critic ratings drawn as rings (each only when shown and known). */
@Composable
internal fun RatingRings(item: MediaItem) {
    val prefs = LocalDisplayPrefs.current
    val rings = LookPages.ringsOf(item, prefs.communityRating, prefs.criticRating)
    if (rings.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
        rings.forEach { r ->
            Ring(r.share, LookWords.ringValue(r).text(), LookWords.ringName(r.kind).text(), LookWords.ringSpoken(r).text(), LookColours.ring(r.kind))
        }
    }
}

@Composable
private fun Ring(share: Float, value: String, name: String, spoken: String, colour: Color) {
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = spoken }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.size(44.dp).ratingRing(share, colour),
            Alignment.Center,
        ) { Text(value, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)) }
        Text(name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Cast, writers and director, set like a poster's billing block. */
@Composable
private fun BillingBlock(item: MediaItem, centred: Boolean) {
    // The same rules as the credits line: Credits switched off, or an episode not seen yet, names no one;
    // with the cast switched off, only the writers and directors.
    val prefs = LocalDisplayPrefs.current
    if (!prefs.shows(DetailsPart.CREDITS) || dev.nitrate.tv.ui.partners.spoilerSafe(item).spoiler) return
    val billing = DetailsLookFacts.billing(item.people).let { if (prefs.cast) it else it.copy(starring = emptyList()) }
    if (billing.starring.isEmpty() && billing.writers.isEmpty() && billing.directors.isEmpty()) return
    val align = if (centred) TextAlign.Center else null
    Column(horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (billing.starring.isNotEmpty()) Text(
            billing.starring.joinToString("  ·  ").uppercase(), textAlign = align, color = LookColours.BillingStars,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = Condensed, fontWeight = FontWeight.Light, letterSpacing = 0.22.em),
        )
        val crew = LookWords.crew(billing).map { it.text() }
        if (crew.isNotEmpty()) Text(
            crew.joinToString("  ·  ").uppercase(), textAlign = align, color = LookColours.BillingCrew,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = Condensed, letterSpacing = 0.18.em),
        )
    }
}

/** The leading cast as faces: their pictures (initials where they have none), name and part. */
@Composable
internal fun Faces(people: List<Person>, repository: MediaServer, padded: Boolean, title: String? = null) {
    val shown = DetailsLookFacts.faces(people)
    if (shown.isEmpty()) return
    Column {
        title?.let { RowTitle(it) }
        val first = remember { FocusRequester() }
        val openPerson = LocalOpenPerson.current
        LazyRow(
            contentPadding = PaddingValues(horizontal = if (padded) PagePadding else 0.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.focusRestorer(first),
        ) {
            itemsIndexed(shown, key = { i, p -> "$i:${p.id}" }) { i, person ->
                Column(Modifier.width(84.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        onClick = { openPerson?.invoke(person) },
                        modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier).size(64.dp).semantics { contentDescription = person.name },
                        shape = ClickableSurfaceDefaults.shape(CircleShape),
                        border = ClickableSurfaceDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), shape = CircleShape)),
                        colors = ClickableSurfaceDefaults.colors(containerColor = Color.White.copy(alpha = 0.1f), focusedContainerColor = Color.White.copy(alpha = 0.1f)),
                    ) {
                        val url = person.imageTag?.let { repository.personImageUrl(person) }
                        if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Box(Modifier.fillMaxSize(), Alignment.Center) { Text(DetailsLookFacts.initials(person.name), style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif)) }
                    }
                    Text(person.name, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    person.role?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
                }
            }
        }
    }
}

/**
 * The chapters as a filmstrip: a dark band with sprocket holes, a frame per chapter (OK plays from it),
 * those already seen dimmed, the one Resume starts in outlined with how far through it is. An episode still
 * a spoiler shows them blurred and numbered only, as the Chapters row does.
 */
@Composable
internal fun Filmstrip(item: MediaItem, repository: MediaServer, onPlayFrom: (MediaItem, Long) -> Unit) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.CHAPTERS) || item.chapters.size < 2) return
    val hidden = dev.nitrate.tv.ui.partners.spoilerStill(item) || dev.nitrate.tv.ui.partners.spoilerSafe(item).spoiler || dev.nitrate.tv.ui.partners.descriptionHidden(item)
    val at = item.user.positionMs
    val current = DetailsLookFacts.chapterAt(item.chapters, at)?.takeIf { at > 0 }
    val accent = LookColours.Progress
    Column {
        RowTitle(stringResource(R.string.details_parts_chapters))
        Box(Modifier.fillMaxWidth().height(126.dp).background(LookColours.FilmGround)) {
            Box(Modifier.align(Alignment.TopStart).padding(top = 4.dp).sprockets())
            Box(Modifier.align(Alignment.BottomStart).padding(bottom = 4.dp).sprockets())
            val here = remember { FocusRequester() }
            LazyRow(
                state = androidx.compose.foundation.lazy.rememberLazyListState(((current ?: 0) - 1).coerceAtLeast(0)),
                contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.align(Alignment.Center).focusRestorer(here),
            ) {
                itemsIndexed(item.chapters) { i, chapter ->
                    val name = if (hidden || chapter.name.isBlank()) stringResource(R.string.details_parts_chapter_number, i + 1) else chapter.name
                    val done = DetailsLookFacts.chapterDone(item.chapters, i, at, item.runtimeMs)
                    val seen = at > 0 && done >= 1f
                    Surface(
                        onClick = { onPlayFrom(item, chapter.startMs) },
                        modifier = (if (i == (current ?: 0)) Modifier.focusRequester(here) else Modifier).width(150.dp).aspectRatio(16f / 9f).semantics { contentDescription = name },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
                        border = ClickableSurfaceDefaults.border(
                            border = if (i == current) androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, accent), shape = RoundedCornerShape(4.dp)) else androidx.tv.material3.Border.None,
                            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(4.dp)),
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
                        colors = ClickableSurfaceDefaults.colors(containerColor = Color(0xFF1C1612), focusedContainerColor = Color(0xFF1C1612)),
                    ) {
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (seen) 0.55f else 1f }) {
                            val url = chapter.imageTag?.let { repository.chapterImageUrl(item, i, 320) }
                            if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().then(if (hidden) Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp) else Modifier))
                            else Text("${i + 1}", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.align(Alignment.Center))
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))).padding(horizontal = 6.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(name, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Text(formatClock(chapter.startMs), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(start = 4.dp))
                            }
                            if (at > 0 && done > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(done).height(3.dp).background(accent))
                        }
                    }
                }
            }
        }
    }
}

/** A strip of film (trailer): the core icon set has none. */
private val TrailerIcon: ImageVector by lazy {
    ImageVector.Builder("Trailer", 24.dp, 24.dp, 24f, 24f).addPath(
        androidx.compose.ui.graphics.vector.PathParser().parsePathString(
            "M18,4l2,4h-3l-2,-4h-2l2,4h-3l-2,-4H8l2,4H7L5,4H4C2.9,4 2,4.9 2,6v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V4h-4z",
        ).toNodes(),
        fill = androidx.compose.ui.graphics.SolidColor(Color.White),
    ).build()
}

/**
 * An episode's place, one quiet line above its title: the show and season (each opening its page), words
 * until focused (`QuietLink`); the episodes either side sit beside the title.
 */
@Composable
private fun EpisodePlace(item: MediaItem, state: DetailsState, onOpen: (MediaItem) -> Unit) {
    val seriesId = item.seriesId
    val season = state.seasons.firstOrNull { it.id == item.seasonId }
    val seasonName = season?.name ?: item.seasonNumber?.let { stringResource(R.string.details_header_season_number, "$it") }
    // Drawn 12dp to the left, so the words (not the links' focus glass) line up with the title.
    Row(Modifier.offset(x = (-12).dp), verticalAlignment = Alignment.CenterVertically) {
        if (seriesId != null) QuietLink(item.seriesName ?: stringResource(R.string.details_header_the_show)) { onOpen(MediaItem(seriesId, item.seriesName.orEmpty(), ItemKind.SERIES)) }
        if (seriesId != null && seasonName != null) {
            Text("·", style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.5f))
            QuietLink(seasonName) { onOpen(MediaItem(item.seasonId ?: seriesId, seasonName, ItemKind.SEASON, seriesId = seriesId)) }
        }
    }
}
