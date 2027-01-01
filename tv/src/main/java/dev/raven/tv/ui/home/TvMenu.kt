package dev.raven.tv.ui.home

import dev.raven.tv.ui.library.enterPage
import dev.raven.android.words.rememberSay
import dev.raven.android.words.text
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.foundation.focusable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import dev.raven.core.pages.TvMenuStyle
import dev.raven.core.pages.MenuStops
import dev.raven.core.pages.CustomPage
import dev.raven.core.pages.DisplayPrefs
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import dev.raven.core.pages.MenuGroups
import dev.raven.core.pages.MenuLayout
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.MediaItem
import androidx.compose.ui.res.stringResource
import dev.raven.tv.R

/** One stop in the side menu. */
data class NavEntry(
    val label: String,
    val icon: ImageVector,
    val selected: Boolean = false,
    val id: String = label,
    /** A long press (held OK): a quicker version of what [onClick] opens, when there is one. */
    val onLongClick: (() -> Unit)? = null,
    /** A group (`group:<id>`): OK opens it in place onto these stops instead of going anywhere. */
    val children: List<NavEntry> = emptyList(),
    /** The page's sections (a library's Recommended, All…; Home's pinned pages), shown under the stop. */
    val sections: List<NavSection> = emptyList(),
    /** The page's own picture (a library's), behind its sections in the overlay. */
    val art: String? = null,
    /** A short readout about the page known without asking the server ("412 titles · 3 in progress"). */
    val readout: String? = null,
    /** What the page is for, in a sentence: the overlay shows it where the page has no titles to show. */
    val about: String? = null,
    /** Titles from across the page's cached rows, for a section with none of its own (the pop-up's preview row). */
    val preview: dev.raven.core.pages.MenuPreview.Pool = dev.raven.core.pages.MenuPreview.Pool(),
    val onClick: () -> Unit,
)

/**
 * A menu stop's icon. Settings carries a small dot while the Checkup has something new to run
 * ([dev.raven.android.AppContainer.checkupNudge]), until the Checkup is opened: never a pop-up.
 */
@Composable
internal fun StopIcon(entry: NavEntry, modifier: Modifier, tint: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified, contentDescription: String? = null) {
    val checksToRun = stringResource(R.string.tv_menu_checks_to_run)
    val nudge = if (entry.id == dev.raven.core.pages.MenuStops.SETTINGS) {
        dev.raven.tv.ui.pages.LocalTvContainer.current?.checkupNudge?.collectAsState()?.value == true
    } else false
    androidx.compose.foundation.layout.Box(
        if (nudge) Modifier.semantics { stateDescription = checksToRun } else Modifier,
    ) {
        if (tint == androidx.compose.ui.graphics.Color.Unspecified) Icon(entry.icon, contentDescription = contentDescription, modifier = modifier)
        else Icon(entry.icon, contentDescription = contentDescription, tint = tint, modifier = modifier)
        if (nudge) CheckupDot(Modifier.align(androidx.compose.ui.Alignment.TopEnd))
    }
}

/** The Checkup's mark: a small white dot with a dark ring at an icon's corner, plain on any avatar colour. */
@Composable
internal fun CheckupDot(modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Box(
        modifier.size(13.dp)
            .background(androidx.tv.material3.MaterialTheme.colorScheme.background, androidx.compose.foundation.shape.CircleShape)
            .padding(2.5.dp)
            .background(androidx.compose.ui.graphics.Color.White, androidx.compose.foundation.shape.CircleShape),
    )
}

/** Standard icons for the menu; kept here so screens don't each pick their own. */
object NavIcons {
    val search = Icons.Filled.Search
    val home = Icons.Filled.Home
    val pages = Icons.AutoMirrored.Filled.List
    val customize = Icons.Filled.Edit
    val together = Icons.Filled.Face
    val settings = Icons.Filled.Settings
    val profile = Icons.Filled.AccountCircle
    val channels by lazy { drawn("LiveTv", LIVE_TV) }
    val tonight = Icons.Filled.ThumbUp
    val comingUp = Icons.Filled.DateRange
    val comics = Icons.Filled.Star
    val music by lazy { drawn("MusicNote", MUSIC_NOTE) }
    val more = Icons.Filled.MoreVert
    val playlist = Icons.AutoMirrored.Filled.List

    private val movie by lazy { drawn("Movie", MOVIE) }
    private val tv by lazy { drawn("Tv", TV) }
    private val photo by lazy { drawn("Photo", PHOTO) }

    private val anime by lazy { drawn("AutoAwesome", ANIME) }
    private val kids by lazy { drawn("ChildCare", KIDS, KIDS_EYE_LEFT, KIDS_EYE_RIGHT) }
    private val documentaries by lazy { drawn("Public", DOCUMENTARIES) }
    private val comedy by lazy { drawn("TheaterComedy", COMEDY_LEFT, COMEDY_RIGHT) }
    private val sports by lazy { drawn("EmojiEvents", SPORTS) }
    private val holiday by lazy { drawn("AcUnit", HOLIDAY) }
    private val books by lazy { drawn("Book", BOOK) }
    /** A group whose stops are of different kinds. */
    val mixed by lazy { drawn("VideoLibrary", MIXED) }

    /** A library's icon: what its name says it's about (Anime, Kids…), else its type (core `LibraryIcons`). */
    fun library(item: MediaItem): ImageVector = of(dev.raven.core.pages.LibraryIcons.of(item.name, item.collection))

    fun of(icon: dev.raven.core.pages.LibraryIcon): ImageVector = when (icon) {
        dev.raven.core.pages.LibraryIcon.MOVIES -> movie
        dev.raven.core.pages.LibraryIcon.SHOWS -> tv
        dev.raven.core.pages.LibraryIcon.ANIME -> anime
        dev.raven.core.pages.LibraryIcon.KIDS -> kids
        dev.raven.core.pages.LibraryIcon.DOCUMENTARIES -> documentaries
        dev.raven.core.pages.LibraryIcon.COMEDY -> comedy
        dev.raven.core.pages.LibraryIcon.SPORTS -> sports
        dev.raven.core.pages.LibraryIcon.HOLIDAY -> holiday
        dev.raven.core.pages.LibraryIcon.MUSIC -> music
        dev.raven.core.pages.LibraryIcon.LIVE_TV -> channels
        dev.raven.core.pages.LibraryIcon.LISTS -> Icons.AutoMirrored.Filled.List
        dev.raven.core.pages.LibraryIcon.PHOTOS -> photo
        dev.raven.core.pages.LibraryIcon.BOOKS -> books
        dev.raven.core.pages.LibraryIcon.MIXED -> mixed
    }

    // Material Icons (Apache 2.0, as Compose's core set) not in that core set: their 24 × 24 shapes.
    private const val MOVIE = "M18,4l2,4h-3l-2,-4h-2l2,4h-3l-2,-4H8l2,4H7L5,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V4h-4z"
    private const val TV = "M21,3H3c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h5v2h8v-2h5c1.1,0 1.99,-0.9 1.99,-2L23,5c0,-1.1 -0.9,-2 -2,-2zM21,17H3V5h18v12z"
    private const val LIVE_TV = "M21,6h-7.59l3.29,-3.29L16,2l-4,4 -4,-4 -0.71,0.71L10.59,6H3c-1.1,0 -2,0.89 -2,2v12c0,1.1 0.9,2 2,2h18c1.1,0 2,-0.9 2,-2V8c0,-1.11 -0.9,-2 -2,-2zM21,20H3V8h18v12zM9,10v8l7,-4z"
    private const val MUSIC_NOTE = "M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z"
    private const val PHOTO = "M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2zM8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z"

    private const val ANIME = "M19 9l1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zm-7.5.5L9 4 6.5 9.5 1 12l5.5 2.5L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z"
    private const val KIDS = "M22.94 12.66c.04-.21.06-.43.06-.66s-.02-.45-.06-.66c-.25-1.51-1.36-2.74-2.81-3.17-.53-1.12-1.28-2.1-2.19-2.91C16.36 3.85 14.28 3 12 3s-4.36.85-5.94 2.26c-.92.81-1.67 1.8-2.19 2.91-1.45.43-2.56 1.65-2.81 3.17-.04.21-.06.43-.06.66s.02.45.06.66c.25 1.51 1.36 2.74 2.81 3.17.52 1.11 1.27 2.09 2.17 2.89C7.62 20.14 9.71 21 12 21s4.38-.86 5.97-2.28c.9-.8 1.65-1.79 2.17-2.89 1.44-.43 2.55-1.65 2.8-3.17zM19 14c-.1 0-.19-.02-.29-.03-.2.67-.49 1.29-.86 1.86C16.6 17.74 14.45 19 12 19s-4.6-1.26-5.85-3.17c-.37-.57-.66-1.19-.86-1.86-.1.01-.19.03-.29.03-1.1 0-2-.9-2-2s.9-2 2-2c.1 0 .19.02.29.03.2-.67.49-1.29.86-1.86C7.4 6.26 9.55 5 12 5s4.6 1.26 5.85 3.17c.37.57.66 1.19.86 1.86.1-.01.19-.03.29-.03 1.1 0 2 .9 2 2s-.9 2-2 2zM7.5 14c.76 1.77 2.49 3 4.5 3s3.74-1.23 4.5-3h-9z"
    private const val KIDS_EYE_LEFT = "M8.25 10.5a1.25 1.25 0 1 0 2.5 0a1.25 1.25 0 1 0 -2.5 0z"
    private const val KIDS_EYE_RIGHT = "M13.25 10.5a1.25 1.25 0 1 0 2.5 0a1.25 1.25 0 1 0 -2.5 0z"
    private const val DOCUMENTARIES = "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-1 17.93c-3.95-.49-7-3.85-7-7.93 0-.62.08-1.21.21-1.79L9 15v1c0 1.1.9 2 2 2v1.93zm6.9-2.54c-.26-.81-1-1.39-1.9-1.39h-1v-3c0-.55-.45-1-1-1H8v-2h2c.55 0 1-.45 1-1V7h2c1.1 0 2-.9 2-2v-.41c2.93 1.19 5 4.06 5 7.41 0 2.08-.8 3.97-2.1 5.39z"
    private const val COMEDY_LEFT = "M2,16.5C2,19.54,4.46,22,7.5,22s5.5-2.46,5.5-5.5V10H2V16.5z M7.5,18.5C6.12,18.5,5,17.83,5,17h5C10,17.83,8.88,18.5,7.5,18.5z M10,13c0.55,0,1,0.45,1,1c0,0.55-0.45,1-1,1s-1-0.45-1-1C9,13.45,9.45,13,10,13z M5,13c0.55,0,1,0.45,1,1c0,0.55-0.45,1-1,1s-1-0.45-1-1C4,13.45,4.45,13,5,13z"
    private const val COMEDY_RIGHT = "M11,3v6h3v2.5c0-0.83,1.12-1.5,2.5-1.5c1.38,0,2.5,0.67,2.5,1.5h-5V14v0.39c0.75,0.38,1.6,0.61,2.5,0.61c3.04,0,5.5-2.46,5.5-5.5V3H11z M14,8.08c-0.55,0-1-0.45-1-1c0-0.55,0.45-1,1-1s1,0.45,1,1C15,7.64,14.55,8.08,14,8.08z M19,8.08c-0.55,0-1-0.45-1-1c0-0.55,0.45-1,1-1s1,0.45,1,1C20,7.64,19.55,8.08,19,8.08z"
    private const val SPORTS = "M19,5h-2V3H7v2H5C3.9,5,3,5.9,3,7v1c0,2.55,1.92,4.63,4.39,4.94c0.63,1.5,1.98,2.63,3.61,2.96V19H7v2h10v-2h-4v-3.1c1.63-0.33,2.98-1.46,3.61-2.96C19.08,12.63,21,10.55,21,8V7C21,5.9,20.1,5,19,5z M5,8V7h2v3.82C5.84,10.4,5,9.3,5,8z M19,8c0,1.3-0.84,2.4-2,2.82V7h2V8z"
    private const val HOLIDAY = "M22 11h-4.17l3.24-3.24-1.41-1.42L15 11h-2V9l4.66-4.66-1.42-1.41L13 6.17V2h-2v4.17L7.76 2.93 6.34 4.34 11 9v2H9L4.34 6.34 2.93 7.76 6.17 11H2v2h4.17l-3.24 3.24 1.41 1.42L9 13h2v2l-4.66 4.66 1.42 1.41L11 17.83V22h2v-4.17l3.24 3.24 1.42-1.41L13 15v-2h2l4.66 4.66 1.41-1.42L17.83 13H22z"
    private const val BOOK = "M18 2H6c-1.1 0-2 .9-2 2v16c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zM6 4h5v8l-2.5-1.5L6 12V4z"
    private const val MIXED = "M4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6zm16-4H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-8 12.5v-9l6 4.5-6 4.5z"

    private fun drawn(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder("Filled.$name", 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { addPath(androidx.compose.ui.graphics.vector.addPathNodes(it), fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Black)) }
        }.build()
}

/**
 * Pages that draw over the whole screen call this when the D-pad runs off their edge; it moves to
 * the menu if the menu is that way and says whether it did.
 */
val LocalMenuEdge = androidx.compose.runtime.staticCompositionLocalOf<(Key) -> Boolean> { { false } }

/** Whether the menu is that way from the page's edge (without moving there), e.g. so a row wraps round only when it isn't. */
val LocalMenuSide = androidx.compose.runtime.staticCompositionLocalOf<(Key) -> Boolean> { { false } }

/**
 * Pages that step through rows themselves (the full-screen Home) report whether they're on the
 * first row: the Top bar shows over it, and leaves the artwork clear on the rest.
 */
val LocalMenuRows = androidx.compose.runtime.staticCompositionLocalOf<(first: Boolean) -> Unit> { { } }

/**
 * The TV's main menu in the user's chosen [style], around [content]. [stops] are the menu in the
 * user's order; [dial] the dial's spots (`ring * 4 + spoke`, null = empty). [overlay] draws the
 * Top bar over the content (full-screen art) instead of above it; [content] gets the space
 * the menu keeps clear at each edge.
 *
 * The overlay (the default) and the side rail show nothing while you browse: moving off the page's
 * edge (the rail's side; for the overlay, as for the dial, Up past the page's top) or the
 * Menu key opens them over the page, focus on the current page's stop, and Back or Menu close them
 * (the rail also towards the page), focus going back where it was on the page. The overlay is a
 * pop-up card in the middle ([MenuPopup]) with Search and the avatar in its top row and More's
 * stops ([more]) below the menu's own. The fade-in bar and the dial wait at the top edge; the Top bar over
 * full-screen artwork shows on the first row, and Menu brings it in on the others. The remote's Menu key opens and closes the
 * menu from anywhere, and Back from the menu returns to the page. Back on the page is never taken over.
 *
 * With [corner], the profile corner sits top right (Search and the avatar, [ProfileCorner]): Up from
 * the page's top reaches it (on the dial, Up past the dial's top). The overlay and the Top bar show no
 * corner of their own: the pop-up's top row and the bar's end hold Search and the avatar.
 */
@Composable
fun TvMenu(
    style: TvMenuStyle,
    stops: List<NavEntry>,
    dial: List<NavEntry?>,
    overlay: Boolean,
    /** Keep the menu invisible until focus reaches it, fading in over the page (as on Home). */
    autoHide: Boolean = false,
    corner: CornerActions? = null,
    /** The overlay pop-up's "More" section: the stops kept in More (other styles reach them through the More page). */
    more: List<NavEntry> = emptyList(),
    /** The overlay: the arrow that opens it past the page's edge (Up past the top, as the dial). */
    opensWith: Key = Key.DirectionUp,
    /** The side rail: keep a column of its stops' icons in view at its edge, the open page's marked (Customize's "Keep the rail in view"). */
    railStays: Boolean = false,
    /** The overlay: opens a title from its preview row (null: the row only shows). */
    openTitle: ((MediaItem) -> Unit)? = null,
    /** The overlay: plays a title from its preview row with the remote's Play key. */
    playTitle: ((MediaItem) -> Unit)? = null,
    /** The overlay: asks for what a stop it shows lacks (its count, and titles when it has none kept). */
    wantPreview: ((String, Boolean) -> Unit)? = null,
    /** Up off the page's top: the page's own top first (its section switcher); says whether it went there. */
    toPageTop: () -> Boolean = { false },
    /** Whether the Top bar is on screen (one that fades in, or over full-screen art, comes and goes). */
    onBarShown: (Boolean) -> Unit = {},
    /**
     * Nothing of it on screen until called (the Menu key, or off the page's edge), the bar and the profile corner too:
     * for pages laid out for the whole screen (a title's, Settings).
     */
    onlyCalled: Boolean = false,
    content: @Composable (MenuInsets) -> Unit,
) {
    // A hidden menu takes no room of its own: it fades in over the page on every page, not only
    // over Home's full-screen art (a column of its own left a blank strip while hidden).
    @Suppress("NAME_SHADOWING") val overlay = overlay || autoHide || onlyCalled
    // The overlay and the rail: nothing on screen until called, then a column over the page.
    val panel = style == TvMenuStyle.OVERLAY || style.rail
    // The overlay is a pop-up in the middle, which holds Search and the account itself: no corner.
    val popup = style == TvMenuStyle.OVERLAY
    // The Top bar holds them at its own end, on the same line as its stops.
    val bar = style == TvMenuStyle.TOP || style == TvMenuStyle.FADE
    val showCorner = corner != null && !popup && !bar
    val contentFocus = remember { FocusRequester() }
    val menuFocus = remember { FocusRequester() }
    var inMenu by remember { mutableStateOf(false) }
    var dialOpen by remember { mutableStateOf(false) }
    var panelOpen by remember { mutableStateOf(false) }
    var focusPanel by remember { mutableStateOf(0) }
    // Top bar: whether the page is on its first row, and whether Menu brought the bar in on another.
    var onFirst by remember { mutableStateOf(true) }
    var forcedTop by remember { mutableStateOf(false) }
    var focusBar by remember { mutableStateOf(0) }
    // The profile corner and its account panel.
    val searchFocus = remember { FocusRequester() }
    val avatarFocus = remember { FocusRequester() }
    var inCorner by remember { mutableStateOf(false) }
    var accountOpen by remember { mutableStateOf(false) }
    var focusAvatar by remember { mutableStateOf(0) }
    // Back to the page where it was left (the card in the row, not the first thing on the page) when
    // the page can say where that was (dev.raven.tv.ui.rows.FocusReturn), else to its start.
    val focusReturn = remember { dev.raven.tv.ui.rows.FocusReturn() }
    // The menu keeps the focus it was given until it's closed or something is chosen: a page still
    // settling (just come back to, its rows arriving) asks for focus on its own, which closed the
    // menu under the user (see the page's onEnter).
    val hold = remember { MenuHold() }
    @Suppress("NAME_SHADOWING") val stops = stops.map { it.releasing(hold) }
    @Suppress("NAME_SHADOWING") val dial = dial.map { it?.releasing(hold) }
    @Suppress("NAME_SHADOWING") val more = more.map { it.releasing(hold) }
    val toPage: () -> Unit = { if (focusReturn.restore?.invoke() != true) runCatching { contentFocus.enterPage() } }
    val toContent: () -> Unit = {
        hold.on = false
        dialOpen = false; forcedTop = false
        toPage()
        panelOpen = false
    }
    val toMenu: () -> Unit = {
        hold.on = true
        when (style) {
            TvMenuStyle.RADIAL -> dialOpen = true
            // On the first row the bar is already there; elsewhere it's brought in first.
            TvMenuStyle.TOP, TvMenuStyle.FADE -> { forcedTop = true; focusBar++ }
            // Shown at once, focus on the current page's stop as soon as it's there.
            else -> { panelOpen = true; focusPanel++ }
        }
    }
    val toCorner: () -> Unit = {
        hold.on = true
        dialOpen = false; forcedTop = false; panelOpen = false
        if (!runCatching { avatarFocus.requestFocus() }.getOrDefault(false)) focusAvatar++
    }
    // The bar may only just have been placed: focus it once it's there, its stop brought into view first.
    val barReach = remember { BarReach() }
    LaunchedEffect(focusBar) {
        if (focusBar > 0) repeat(10) {
            runCatching { barReach.bring?.invoke() }
            if (runCatching { menuFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            kotlinx.coroutines.delay(16)
        }
    }
    // The panel's stops are composed when it opens: focus the current one at once (asked again for a
    // few frames in case the column isn't placed yet; nothing waits on an animation).
    LaunchedEffect(focusPanel) {
        if (focusPanel > 0) repeat(10) {
            if (runCatching { menuFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            kotlinx.coroutines.delay(16)
        }
    }
    LaunchedEffect(focusAvatar) {
        if (focusAvatar > 0) repeat(10) {
            if (runCatching { avatarFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            kotlinx.coroutines.delay(16)
        }
    }
    // Focus gone from the open panel for good (not just handed between stops): it closes. Not while
    // the pop-up's account panel is open over it (a window of its own has focus then).
    LaunchedEffect(panelOpen, inMenu, accountOpen) {
        if (panelOpen && !inMenu && !accountOpen) { kotlinx.coroutines.delay(250); if (!inMenu && !accountOpen) panelOpen = false }
    }
    // The Top bar: the open page's stop and where it is, while its sections are listed under it.
    var sectionsOf by remember { mutableStateOf<Pair<NavEntry, androidx.compose.ui.geometry.Rect?>?>(null) }
    // The bar: where its Coming up stop is while it's in focus (the week is shown under it).
    var comingUpAt by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val openSections: (NavEntry, androidx.compose.ui.geometry.Rect?) -> Unit = { entry, at -> sectionsOf = entry to at }
    sectionsOf?.let { (entry, at) ->
        SectionList(
            entry.label, entry.sections.map { it.id to it.label }, entry.sections.firstOrNull { it.selected }?.id, at,
            onDismiss = { sectionsOf = null },
            onChoose = { id ->
                sectionsOf = null
                // A new section takes focus itself as it opens; the one already showing gets it back.
                val chosen = entry.sections.firstOrNull { it.id == id }
                if (chosen == null || chosen.selected) toContent() else { forcedTop = false; chosen.onClick() }
            },
        )
    }
    BackHandler(enabled = inMenu || dialOpen || panelOpen || inCorner, onBack = toContent)

    val side: (Key) -> Boolean = { key ->
        when (style) {
            TvMenuStyle.OVERLAY -> key == opensWith
            TvMenuStyle.LEFT -> key == Key.DirectionLeft
            TvMenuStyle.RIGHT -> key == Key.DirectionRight
            else -> key == Key.DirectionUp
        }
    }
    // Past the page's top (where the menu isn't): the profile corner.
    val reach: (Key) -> Boolean = { key ->
        when {
            // Up off the page's top goes to its section switcher first, when it has one.
            key == Key.DirectionUp && toPageTop() -> true
            side(key) -> { toMenu(); true }
            key == Key.DirectionUp && showCorner -> { toCorner(); true }
            else -> false
        }
    }
    val rows: (Boolean) -> Unit = { first -> onFirst = first }

    // Leaving the page towards the menu always lands on the menu (its current stop, or the dial),
    // and leaving it upwards elsewhere on the profile corner, whatever the page is (rows, a grid, a
    // list), instead of whichever piece of it happens to be nearest. Moves within the page are left
    // alone; a page that handles its own edges (full art) never lets focus leave this way.
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    // The arrow just pressed: the edges' catchers act only on it (see EdgeCatcher).
    val arrows = remember { ArrowPress() }
    @Composable
    fun page(insets: MenuInsets) = Box(
        Modifier.fillMaxSize()
            .focusProperties {
                @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                @Suppress("DEPRECATION")
                exit = { direction ->
                    val key = when (direction) {
                        androidx.compose.ui.focus.FocusDirection.Left -> Key.DirectionLeft
                        androidx.compose.ui.focus.FocusDirection.Right -> Key.DirectionRight
                        androidx.compose.ui.focus.FocusDirection.Up -> Key.DirectionUp
                        androidx.compose.ui.focus.FocusDirection.Down -> Key.DirectionDown
                        else -> null
                    }
                    when {
                        key == Key.DirectionUp && toPageTop() -> FocusRequester.Cancel
                        key != null && side(key) -> { mainHandler.post { toMenu() }; FocusRequester.Cancel }
                        key == Key.DirectionUp && showCorner -> { mainHandler.post { toCorner() }; FocusRequester.Cancel }
                        else -> FocusRequester.Default
                    }
                }
                // Asked for by the page itself (not an arrow) while the menu is in use: not now.
                onEnter = {
                    if (requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Enter && hold.on && (inMenu || dialOpen || panelOpen || inCorner || accountOpen)) cancelFocusChange()
                }
            }
            .focusRequester(contentFocus).focusGroup(),
    ) {
        CompositionLocalProvider(
            LocalMenuEdge provides reach, LocalMenuSide provides side, LocalMenuRows provides rows,
            dev.raven.tv.ui.rows.LocalFocusReturn provides focusReturn,
            // A bar that fades in over the page needs its end kept clear too (the clock sits beside it).
            LocalCornerRoom provides if (onlyCalled) 0.dp else if (showCorner || (bar && autoHide && corner != null)) CornerRoom else 0.dp,
        ) { content(insets) }
    }
    val shown by animateFloatAsState(if (!autoHide || inMenu || sectionsOf != null) 1f else 0f, label = "menu-fade")
    val trackMenu = Modifier.alpha(shown).onFocusChanged { inMenu = it.hasFocus; if (!it.hasFocus) forcedTop = false }
    val account = if (corner != null) rememberCornerAccount() else null

    val menuKey: () -> Unit = { if (inMenu || dialOpen || panelOpen) toContent() else toMenu() }
    var focusedHere by remember { mutableStateOf(false) }
    KeepPageFocused(focusedHere, menuKey) { if (!panelOpen && !dialOpen) toPage() }
    Box(
        Modifier.fillMaxSize().onFocusChanged { focusedHere = it.hasFocus }.onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown) arrows.pressed(e.key)
            if (e.key != Key.Menu) return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyUp) menuKey()
            true
        }
            // Back from the menu or the corner, taken as a key too (as well as BackHandler) once what's
            // inside (an open group) has passed on it: back to the page.
            .onKeyEvent { e ->
                if (e.key != Key.Back || !(inMenu || dialOpen || panelOpen || inCorner)) return@onKeyEvent false
                if (e.type == KeyEventType.KeyUp) toContent()
                true
            },
    ) {
        when (style) {
            TvMenuStyle.OVERLAY, TvMenuStyle.LEFT, TvMenuStyle.RIGHT -> Box(Modifier.fillMaxSize()) {
                // The rail kept in view: its icons in a strip of their own beside the page (shown only;
                // ◀ or ▶ off the page still opens the whole rail over it, focus on the open page's stop).
                if (railStays && style.rail) androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
                    if (style == TvMenuStyle.RIGHT) Box(Modifier.weight(1f)) { page(MenuInsets()) }
                    RailStrip(stops)
                    if (style != TvMenuStyle.RIGHT) Box(Modifier.weight(1f)) { page(MenuInsets()) }
                } else page(MenuInsets())
                // Hidden, the menu has nothing focus could move to: these slivers at the edges are
                // where moving off the page goes (the page's exit sends it on to the menu or corner).
                // (The overlay's: on the edge its arrow leads to; along the top for Up.)
                val (catcher, catchKey) = when {
                    style == TvMenuStyle.RIGHT || (popup && opensWith == Key.DirectionRight) -> Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(1.dp) to Key.DirectionRight
                    popup && opensWith == Key.DirectionUp -> Modifier.align(Alignment.TopCenter).fillMaxWidth().height(1.dp) to Key.DirectionUp
                    else -> Modifier.align(Alignment.CenterStart).fillMaxHeight().width(1.dp) to Key.DirectionLeft
                }
                EdgeCatcher(stringResource(R.string.tv_menu_menu), catcher, enabled = !panelOpen, arrows, catchKey, onFocus = toMenu, elsewhere = toContent)
                if (showCorner) EdgeCatcher(stringResource(R.string.tv_menu_account_search), Modifier.align(Alignment.TopCenter).fillMaxWidth().height(1.dp), enabled = !panelOpen, arrows, Key.DirectionUp, onFocus = toCorner, elsewhere = toContent)
            }
            TvMenuStyle.TOP, TvMenuStyle.FADE -> {
                val barCorner: (@Composable (() -> Unit) -> Unit)? = if (corner == null || account == null) null else { toStops ->
                    ProfileCorner(
                        account, onSearch = corner.onSearch, onAvatar = { accountOpen = true },
                        searchFocus = searchFocus, avatarFocus = avatarFocus,
                        onKey = { key -> if (key == Key.DirectionDown) toContent() else if (key == Key.DirectionLeft) toStops() },
                    )
                }
                val cornerFocus = if (corner?.onSearch != null) searchFocus else avatarFocus
                if (overlay) {
                    // Over full-screen artwork: on the first row, or brought in by Menu; kept while it (or
                    // the account panel it opened) is in use.
                    val barShown = (onFirst && !onlyCalled) || forcedTop || inMenu || accountOpen || sectionsOf != null
                    androidx.compose.runtime.SideEffect { onBarShown(barShown && (!autoHide || inMenu || sectionsOf != null)) }
                    Box(Modifier.fillMaxSize()) {
                        // Called over a page with words at its top: the page moves down for it, whole, and back up after.
                        val makesRoom by animateFloatAsState(if (onlyCalled && barShown) 1f else 0f, label = "bar-room")
                        Box(Modifier.fillMaxSize().graphicsLayer { translationY = makesRoom * BarHeight.toPx() }) {
                            page(if (autoHide || onlyCalled || !barShown) MenuInsets() else MenuInsets(top = BarHeight))
                        }
                        // Off the page's top with no bar there to go to.
                        if (onlyCalled) EdgeCatcher(
                            stringResource(R.string.tv_menu_menu), Modifier.align(Alignment.TopCenter).fillMaxWidth().height(1.dp), enabled = !barShown,
                            arrows, Key.DirectionUp, onFocus = toMenu, elsewhere = toContent,
                        )
                        if (barShown) MenuBar(stops, overlay = true, menuFocus, toContent, Modifier.align(Alignment.TopStart).then(trackMenu), barCorner, cornerFocus, openSections, onComingUp = { comingUpAt = it }, reach = barReach, solid = onlyCalled)
                    }
                } else {
                    // The classic rows scroll on their own, so the bar stays at the top.
                    Column(Modifier.fillMaxSize()) {
                        MenuBar(stops, overlay = false, menuFocus, toContent, trackMenu, barCorner, cornerFocus, openSections, onComingUp = { comingUpAt = it }, reach = barReach)
                        Box(Modifier.weight(1f)) { page(MenuInsets()) }
                    }
                }
            }
            TvMenuStyle.RADIAL -> Box(Modifier.fillMaxSize()) {
                page(MenuInsets())
                // Moving up past the top lands here and opens the dial.
                EdgeCatcher(
                    stringResource(R.string.tv_menu_menu), Modifier.align(Alignment.TopCenter).fillMaxWidth().height(1.dp), enabled = !dialOpen,
                    arrows, Key.DirectionUp, onFocus = toMenu, elsewhere = toContent,
                )
            }
        }
        if (bar && inMenu) comingUpAt?.let { at ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val left = with(androidx.compose.ui.platform.LocalDensity.current) { at.left.toDp() }
                ComingUpCard(Modifier.padding(start = left.coerceIn(0.dp, maxWidth - 380.dp - 26.dp), top = BarHeight + 4.dp))
            }
        }
        // The profile corner, top right on every page; under the open menu (its dimming covers it).
        if (showCorner && account != null) {
            // Called with the menu, where the page has the whole screen.
            val cornerShown by animateFloatAsState(if (!onlyCalled || inCorner || accountOpen || panelOpen || dialOpen) 1f else 0f, label = "corner-fade")
            ProfileCorner(
                account,
                onSearch = corner.onSearch,
                onAvatar = { accountOpen = true },
                searchFocus = searchFocus,
                avatarFocus = avatarFocus,
                onKey = { key ->
                    when {
                        key == Key.DirectionDown -> toContent()
                        // Left from Search (or Right from the avatar) when the menu is that way.
                        panel && side(key) -> toMenu()
                    }
                },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 26.dp).alpha(cornerShown)
                    .onFocusChanged { inCorner = it.hasFocus },
            )
        }
        if (accountOpen && corner != null && account != null) AccountPanel(
            account, corner,
            // From the pop-up, choosing something closes the pop-up too (back to the page, then on).
            onChosen = if (popup) ({ accountOpen = false; toContent() }) else null,
        ) {
            accountOpen = false
            // Back on the avatar (the corner's, the bar's or the pop-up's) once the panel's window has gone.
            if (bar) forcedTop = true
            focusAvatar++
        }
        if (popup && panelOpen) {
            MenuPopup(
                stops, more,
                account = account ?: CornerAccount("", null),
                onSearch = corner?.onSearch,
                onAvatar = if (corner != null) ({ accountOpen = true }) else null,
                menuFocus = menuFocus,
                avatarFocus = avatarFocus,
                onClose = toContent,
                modifier = Modifier.onFocusChanged { inMenu = it.hasFocus },
                openTitle = openTitle,
                playTitle = playTitle,
                wantPreview = wantPreview,
            )
        } else if (panel && panelOpen) {
            SideMenu(
                stops,
                large = false,
                end = style == TvMenuStyle.RIGHT,
                menuFocus = menuFocus,
                exitKey = if (style == TvMenuStyle.RIGHT) Key.DirectionLeft else Key.DirectionRight,
                onClose = toContent,
                modifier = Modifier.onFocusChanged { inMenu = it.hasFocus },
            )
        }
        if (style == TvMenuStyle.RADIAL && dialOpen) Dial(dial, onClose = toContent, onCorner = toCorner.takeIf { corner != null })
    }
}

/**
 * The main menu around a top-level page ([current] is its [MenuStops] id), in the user's style and
 * arrangement, with the profile corner top right. [overlay] for pages that fill the screen with art.
 * Without a catalog (tests, previews) the page shows alone. [onlyCalled]: see [CalledMenu].
 */
@Composable
fun MainMenu(current: String, overlay: Boolean, onlyCalled: Boolean = false, content: @Composable (MenuInsets) -> Unit) {
    val catalog = LocalMenuCatalog.current ?: return content(MenuInsets())
    val prefs = dev.raven.tv.ui.components.LocalDisplayPrefs.current
    val marked = remember(catalog, current) { catalog.current(current) }
    // "Fade in" used to be its own menu: it's the top/bottom bar, hidden.
    val style = if (prefs.tvMenu == TvMenuStyle.FADE) TvMenuStyle.TOP else prefs.tvMenu
    val pageKey = dev.raven.core.effects.PageThemes.pageKeyFor(current)
    // While music plays, a "Now playing" stop first: the way back to it from anywhere.
    val listening = dev.raven.tv.ui.pages.LocalTvContainer.current?.listening
    val music = listening?.state?.collectAsState()?.value?.active == true
    // The page's Customize panel, held here so the menu's Customize stop can open it.
    val customize = remember { dev.raven.tv.ui.pages.CustomizeHost() }
    // "Customize" (a pencil) just before Settings (at the end where Settings is in the corner) on
    // every page with a layout of its own: the way to change the page without knowing to hold OK
    // on a row. Not in easy mode. Just "Customize" on the Top bar, where room is short.
    val customizeStop = if (pageKey != null && !prefs.easyMode) NavEntry(stringResource(if (style == TvMenuStyle.TOP) R.string.tv_menu_customize_bar else R.string.tv_menu_customize_page), NavIcons.customize, id = CUSTOMIZE_STOP, about = stringResource(R.string.menu_about_customize), onClick = { customize.openPage() }) else null
    // The overlay's pop-up shows More's stops in a section of their own, so it has no More stop.
    val popup = style == TvMenuStyle.OVERLAY
    // The open page's sections, as the page tells them (which shows, switching in place), over the
    // stored ones the catalog has for its stop.
    val sectionHost = remember { SectionHost() }
    val bar = style == TvMenuStyle.TOP
    val barFades = prefs.tvMenuAutoHide || prefs.tvMenu == TvMenuStyle.FADE
    remember(bar, barFades) { sectionHost.inBar = bar; sectionHost.barHides = barFades; sectionHost.barShown = !barFades }
    val liveSections = sectionHost.sections
    val liveCurrent = sectionHost.current
    val say = rememberSay(*dev.raven.core.pages.PageSections.labelKeys)
    fun NavEntry.live(): NavEntry = when {
        id == current && liveSections.size > 1 -> copy(sections = liveSections.map { s ->
            sections.firstOrNull { it.id == s.id }.let { stored ->
                NavSection(s.id, say(s.label), selected = s.id == liveCurrent, detail = stored?.detail, preview = stored?.preview ?: dev.raven.core.pages.MenuPreview.Pool()) { sectionHost.onSelect(s.id) }
            }
        })
        id == current -> copy(sections = emptyList())
        children.isNotEmpty() -> copy(children = children.map { it.live() })
        else -> this
    }
    val more = if (popup) marked.more(prefs).map { it.live() } else emptyList()
    val stops = marked.stops(prefs).map { it.live() }
        .let { s -> if (popup) s.filter { it.id != MenuStops.MORE } else s }
        // A page kept in More has no stop of its own: on the bar it gets one before More while it's open, to say its section and change it.
        .let { s ->
            val here = marked.entries[current]
            if (!bar || here == null || s.any { it.id == current || it.children.any { c -> c.id == current } }) s
            else s.indexOfFirst { it.id == MenuStops.MORE }.let { at -> if (at < 0) s + here.live() else s.take(at) + here.live() + s.drop(at).map { it.copy(selected = false) } }
        }
        .let { s -> if (customizeStop == null) s else s.indexOfFirst { it.id == dev.raven.core.pages.MenuStops.SETTINGS }.let { at -> if (at < 0) s + customizeStop else s.take(at) + customizeStop + s.drop(at) } }
        .let { s -> if (music && marked.nowPlaying != null) listOf(marked.nowPlaying) + s else s }
    // The profile corner: Search, and the account panel's Switch user, Settings and Sign out.
    val corner = remember(marked) {
        CornerActions(
            onSearch = marked.entries[MenuStops.SEARCH]?.onClick,
            onSettings = marked.entries[MenuStops.SETTINGS]?.onClick,
            onProfiles = marked.entries[MenuStops.PROFILES]?.onClick,
            onQuickSwitch = marked.entries[MenuStops.PROFILES]?.onLongClick,
            onSignOut = marked.signOut,
            onYou = marked.you,
        )
    }
    dev.raven.tv.ui.pages.BesideCustomize(customize.request != null) { TvMenu(
        style, stops, marked.dial(prefs).map { it?.live() }, overlay, autoHide = barFades, corner = corner,
        onBarShown = { sectionHost.barShown = it },
        more = more, railStays = prefs.tvRailStays && !onlyCalled, openTitle = marked.openTitle, playTitle = marked.playTitle, wantPreview = marked.wantPreview,
        toPageTop = sectionHost::toSwitcher, onlyCalled = onlyCalled,
    ) { insets ->
        // Such a page draws its own background, clock and effects, if any.
        if (onlyCalled) content(insets) else
        CompositionLocalProvider(LocalSectionHost provides sectionHost) {
            ThemedPage(pageKey, insets, customize) { content(insets) }
        }
    } }
}

/**
 * The menu around a page laid out for the whole screen (a title's, a person's, Settings and its pages): the page is
 * as it is without one, and the menu comes over it when called, with the Menu key or off the page's edge, in every
 * style. [current]: its stop, for a page the menu leads to; empty for the rest.
 */
@Composable
fun CalledMenu(current: String = "", content: @Composable () -> Unit) = MainMenu(current, overlay = true, onlyCalled = true) { content() }

/** Whether the menu keeps focus from the page: from when it's opened until it's closed or something in it is chosen. */
internal class MenuHold { var on = false }

/** This stop, letting go of the menu's focus as it (or what's under it) is chosen: where it leads takes focus itself. */
private fun NavEntry.releasing(hold: MenuHold): NavEntry = copy(
    children = children.map { it.releasing(hold) },
    sections = sections.map { s -> s.copy(onClick = { hold.on = false; s.onClick() }) },
    onLongClick = onLongClick?.let { l -> { hold.on = false; l() } },
    onClick = { hold.on = false; onClick() },
)

/**
 * The remote's Menu key while nothing on the page has focus (just come back to, or still loading):
 * Compose only hands keys to what's focused, so the activity passes on the ones nothing took.
 */
object UnfocusedMenuKey {
    internal var page: (() -> Boolean)? = null

    /** Whether the press was the menu's (it opens as the key comes up, as with something focused). */
    fun take(event: android.view.KeyEvent): Boolean {
        if (event.keyCode != android.view.KeyEvent.KEYCODE_MENU) return false
        return if (event.action == android.view.KeyEvent.ACTION_UP) page?.invoke() == true else page != null
    }
}

/**
 * Focus is never left nowhere on a menu's page: the Menu key works without it ([UnfocusedMenuKey]),
 * and once the page has had focus, losing it to nothing (coming back from Settings or a title, what
 * had it replaced) puts it back ([refocus]) until something takes it. Never while anything else in
 * the app has focus, a dialog is open, or the page is on its way out for another.
 */
@Composable
private fun KeepPageFocused(focused: Boolean, onMenu: () -> Unit, refocus: () -> Unit) {
    val press by androidx.compose.runtime.rememberUpdatedState(onMenu)
    val back by androidx.compose.runtime.rememberUpdatedState(refocus)
    val view = androidx.compose.ui.platform.LocalView.current
    val page = androidx.lifecycle.compose.LocalLifecycleOwner.current
    // Resumed here and no longer: another page is opening over it. (One come back to isn't resumed until its transition ends.)
    val shown = remember { booleanArrayOf(false) }
    fun leaving() = shown[0] && !page.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    androidx.compose.runtime.DisposableEffect(page) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) shown[0] = true }
        page.lifecycle.addObserver(watch)
        val key = { if (leaving()) false else { press(); true } }
        UnfocusedMenuKey.page = key
        onDispose {
            page.lifecycle.removeObserver(watch)
            if (UnfocusedMenuKey.page === key) UnfocusedMenuKey.page = null
        }
    }
    var hadFocus by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val inWindow = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, inWindow) {
        if (focused) hadFocus = true
        if (focused || !hadFocus || !inWindow) return@LaunchedEffect
        // The page's own way back (the card left) comes first.
        while (true) {
            kotlinx.coroutines.delay(300)
            if (!view.hasFocus() && !leaving()) back()
        }
    }
}

/** The last arrow pressed in the menu's page, and when (the edges' catchers ask). */
internal class ArrowPress {
    private var key: Key? = null
    private var at = 0L

    fun pressed(k: Key) {
        if (k == Key.DirectionLeft || k == Key.DirectionRight || k == Key.DirectionUp || k == Key.DirectionDown) { key = k; at = android.os.SystemClock.uptimeMillis() }
    }

    /** Whether [k] was the arrow pressed just now (this half second). */
    fun just(k: Key): Boolean = key == k && android.os.SystemClock.uptimeMillis() - at < 500
}

/**
 * An invisible sliver at the screen's edge that moving off the page can land on, named for where
 * it leads. Only [key] pressed just now leads there ([onFocus]): focus landing on it any other way
 * (a page swapped for another before it has anything to focus, which made the pop-up open by
 * itself after choosing a page) goes back to the page ([elsewhere]), asked again until something there
 * takes it: Home may still be loading. Nor do the arrows find their own way off it (full art fills the
 * screen, this edge included, so it is never "below"): [key] leads where it does, the others to the page.
 */
@Composable
private fun EdgeCatcher(name: String, modifier: Modifier, enabled: Boolean, arrows: ArrowPress, key: Key, onFocus: () -> Unit, elsewhere: () -> Unit) {
    var astray by remember { mutableStateOf(false) }
    val back by androidx.compose.runtime.rememberUpdatedState(elsewhere)
    LaunchedEffect(astray) { while (astray) { kotlinx.coroutines.delay(150); if (astray) back() } }
    Box(
        modifier
            .onFocusChanged {
                val led = it.isFocused && arrows.just(key)
                astray = it.isFocused && !led
                if (led) onFocus() else if (it.isFocused) elsewhere()
            }
            .onKeyEvent { e ->
                if (e.key != Key.DirectionUp && e.key != Key.DirectionDown && e.key != Key.DirectionLeft && e.key != Key.DirectionRight) return@onKeyEvent false
                if (e.type == KeyEventType.KeyDown) { if (e.key == key) { astray = false; onFocus() } else elsewhere() }
                true
            }
            .semantics { contentDescription = name }
            .focusable(enabled = enabled),
    )
}
