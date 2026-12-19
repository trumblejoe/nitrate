package dev.nitrate.tv.ui.home

import dev.nitrate.android.words.rememberSay
import dev.nitrate.android.words.text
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
import dev.nitrate.core.pages.TvMenuStyle
import dev.nitrate.core.pages.MenuStops
import dev.nitrate.core.pages.CustomPage
import dev.nitrate.core.pages.DisplayPrefs
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import dev.nitrate.core.pages.MenuGroups
import dev.nitrate.core.pages.MenuLayout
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
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.MediaItem
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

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
    /** Titles from across the page's cached rows, for a section with none of its own (the pop-up's preview row). */
    val preview: dev.nitrate.core.pages.MenuPreview.Pool = dev.nitrate.core.pages.MenuPreview.Pool(),
    val onClick: () -> Unit,
)

/**
 * A menu stop's icon. Settings carries a small dot while the Checkup has something new to run
 * ([dev.nitrate.android.AppContainer.checkupNudge]), until the Checkup is opened: never a pop-up.
 */
@Composable
internal fun StopIcon(entry: NavEntry, modifier: Modifier, tint: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified, contentDescription: String? = null) {
    val checksToRun = stringResource(R.string.tv_menu_checks_to_run)
    val nudge = if (entry.id == dev.nitrate.core.pages.MenuStops.SETTINGS) {
        dev.nitrate.tv.ui.pages.LocalTvContainer.current?.checkupNudge?.collectAsState()?.value == true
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
    val discover by lazy { drawn("Explore", EXPLORE) }
    val comics = Icons.Filled.Star
    val music by lazy { drawn("MusicNote", MUSIC_NOTE) }
    val more = Icons.Filled.MoreVert
    val playlist = Icons.AutoMirrored.Filled.List

    private val movie by lazy { drawn("Movie", MOVIE) }
    private val tv by lazy { drawn("Tv", TV) }
    private val photo by lazy { drawn("Photo", PHOTO) }

    fun library(item: MediaItem): ImageVector = when (item.collection) {
        CollectionKind.TV_SHOWS -> tv
        CollectionKind.MUSIC, CollectionKind.MUSIC_VIDEOS -> music
        CollectionKind.LIVE_TV -> channels
        CollectionKind.BOX_SETS, CollectionKind.PLAYLISTS -> Icons.AutoMirrored.Filled.List
        CollectionKind.PHOTOS, CollectionKind.HOME_VIDEOS -> photo
        else -> movie
    }

    // Material Icons (Apache 2.0, as Compose's core set) not in that core set: their 24 × 24 shapes.
    private const val EXPLORE = "M12,10.9c-0.61,0 -1.1,0.49 -1.1,1.1s0.49,1.1 1.1,1.1c0.61,0 1.1,-0.49 1.1,-1.1s-0.49,-1.1 -1.1,-1.1zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM14.19,14.19L6,18l3.81,-8.19L18,6l-3.81,8.19z"
    private const val MOVIE = "M18,4l2,4h-3l-2,-4h-2l2,4h-3l-2,-4H8l2,4H7L5,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V4h-4z"
    private const val TV = "M21,3H3c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h5v2h8v-2h5c1.1,0 1.99,-0.9 1.99,-2L23,5c0,-1.1 -0.9,-2 -2,-2zM21,17H3V5h18v12z"
    private const val LIVE_TV = "M21,6h-7.59l3.29,-3.29L16,2l-4,4 -4,-4 -0.71,0.71L10.59,6H3c-1.1,0 -2,0.89 -2,2v12c0,1.1 0.9,2 2,2h18c1.1,0 2,-0.9 2,-2V8c0,-1.11 -0.9,-2 -2,-2zM21,20H3V8h18v12zM9,10v8l7,-4z"
    private const val MUSIC_NOTE = "M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z"
    private const val PHOTO = "M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2zM8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z"

    private fun drawn(name: String, path: String): ImageVector =
        ImageVector.Builder("Filled.$name", 24.dp, 24.dp, 24f, 24f)
            .addPath(androidx.compose.ui.graphics.vector.addPathNodes(path), fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Black))
            .build()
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
 * first and last row, so the Top/Bottom bar can sit where you can reach it.
 */
val LocalMenuRows = androidx.compose.runtime.staticCompositionLocalOf<(first: Boolean, last: Boolean) -> Unit> { { _, _ -> } }

internal enum class Edge { TOP, BOTTOM }


/**
 * The TV's main menu in the user's chosen [style], around [content]. [stops] are the menu in the
 * user's order; [dial] the dial's spots (`ring * 4 + spoke`, null = empty). [overlay] draws the
 * Top/Bottom bar over the content (full-screen art) instead of above it; [content] gets the space
 * the menu keeps clear at each edge.
 *
 * The overlay (the default) and the side rail show nothing while you browse: moving off the page's
 * edge (the rail's side; for the overlay, as for the dial, Up past the page's top) or the
 * Menu key opens them over the page, focus on the current page's stop, and Back or Menu close them
 * (the rail also towards the page), focus going back where it was on the page. The overlay is a
 * pop-up card in the middle ([MenuPopup]) with Search and the avatar in its top row and More's
 * stops ([more]) below the menu's own. The fade-in bar and the dial wait at the top edge, and the Top/Bottom bar is at
 * the top on the first row and at the bottom on the last. The remote's Menu key opens and closes the
 * menu from anywhere, and Back from the menu returns to the page. Back on the page is never taken over.
 *
 * With [corner], the profile corner sits top right (Search and the avatar, [ProfileCorner]): Up from
 * the page's top reaches it (on the Top bar and the dial, Up from the bar or past the dial's top).
 * The overlay shows no corner: its pop-up holds Search and the avatar itself.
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
    /** The overlay: asks for titles for a stop it shows with none kept. */
    wantPreview: ((String) -> Unit)? = null,
    content: @Composable (MenuInsets) -> Unit,
) {
    // A hidden menu takes no room of its own: it fades in over the page on every page, not only
    // over Home's full-screen art (a column of its own left a blank strip while hidden).
    @Suppress("NAME_SHADOWING") val overlay = overlay || autoHide
    // The overlay and the rail: nothing on screen until called, then a column over the page.
    val panel = style == TvMenuStyle.OVERLAY || style.rail
    // The overlay is a pop-up in the middle, which holds Search and the account itself: no corner.
    val popup = style == TvMenuStyle.OVERLAY
    val showCorner = corner != null && !popup
    val contentFocus = remember { FocusRequester() }
    val menuFocus = remember { FocusRequester() }
    var inMenu by remember { mutableStateOf(false) }
    var dialOpen by remember { mutableStateOf(false) }
    var panelOpen by remember { mutableStateOf(false) }
    var focusPanel by remember { mutableStateOf(0) }
    // Top/Bottom: which rows the page is on, and where the bar is (kept while you're in it).
    var onFirst by remember { mutableStateOf(true) }
    var onLast by remember { mutableStateOf(true) }
    var forcedTop by remember { mutableStateOf(false) }
    var focusBar by remember { mutableStateOf(0) }
    // The profile corner and its account panel.
    val searchFocus = remember { FocusRequester() }
    val avatarFocus = remember { FocusRequester() }
    var inCorner by remember { mutableStateOf(false) }
    var accountOpen by remember { mutableStateOf(false) }
    var focusAvatar by remember { mutableStateOf(0) }
    // Back to the page where it was left (the card in the row, not the first thing on the page) when
    // the page can say where that was (dev.nitrate.tv.ui.rows.FocusReturn), else to its start.
    val focusReturn = remember { dev.nitrate.tv.ui.rows.FocusReturn() }
    val toContent: () -> Unit = {
        dialOpen = false; forcedTop = false
        if (focusReturn.restore?.invoke() != true) runCatching { contentFocus.requestFocus() }
        panelOpen = false
    }
    val toMenu: () -> Unit = {
        when (style) {
            TvMenuStyle.RADIAL -> dialOpen = true
            // On the first or last row the bar is already there; elsewhere Menu brings it to the top first.
            TvMenuStyle.TOP, TvMenuStyle.FADE -> if (onFirst || onLast) runCatching { menuFocus.requestFocus() } else { forcedTop = true; focusBar++ }
            // Shown at once, focus on the current page's stop as soon as it's there.
            else -> { panelOpen = true; focusPanel++ }
        }
    }
    val toCorner: () -> Unit = {
        dialOpen = false; forcedTop = false; panelOpen = false
        if (!runCatching { avatarFocus.requestFocus() }.getOrDefault(false)) focusAvatar++
    }
    // The bar may only just have been placed: focus it once it's there.
    LaunchedEffect(focusBar) { if (focusBar > 0) runCatching { kotlinx.coroutines.delay(16); menuFocus.requestFocus() } }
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
    BackHandler(enabled = inMenu || dialOpen || panelOpen || inCorner, onBack = toContent)

    val side: (Key) -> Boolean = { key ->
        when (style) {
            TvMenuStyle.OVERLAY -> key == opensWith
            TvMenuStyle.LEFT -> key == Key.DirectionLeft
            TvMenuStyle.RIGHT -> key == Key.DirectionRight
            // With one row the bar is only at the top.
            TvMenuStyle.TOP, TvMenuStyle.FADE -> (key == Key.DirectionUp && onFirst) || (key == Key.DirectionDown && onLast && !onFirst)
            else -> key == Key.DirectionUp
        }
    }
    // Past the page's top (where the menu isn't): the profile corner.
    val reach: (Key) -> Boolean = { key ->
        when {
            side(key) -> { toMenu(); true }
            key == Key.DirectionUp && showCorner -> { toCorner(); true }
            else -> false
        }
    }
    val rows: (Boolean, Boolean) -> Unit = { first, last -> onFirst = first; onLast = last }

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
                        key != null && side(key) -> { mainHandler.post { toMenu() }; FocusRequester.Cancel }
                        key == Key.DirectionUp && showCorner -> { mainHandler.post { toCorner() }; FocusRequester.Cancel }
                        else -> FocusRequester.Default
                    }
                }
            }
            .focusRequester(contentFocus).focusGroup(),
    ) {
        CompositionLocalProvider(
            LocalMenuEdge provides reach, LocalMenuSide provides side, LocalMenuRows provides rows,
            dev.nitrate.tv.ui.rows.LocalFocusReturn provides focusReturn,
            LocalCornerRoom provides if (showCorner) CornerRoom else 0.dp,
        ) { content(insets) }
    }
    val shown by animateFloatAsState(if (!autoHide || inMenu) 1f else 0f, label = "menu-fade")
    val trackMenu = Modifier.alpha(shown).onFocusChanged { inMenu = it.hasFocus; if (!it.hasFocus) forcedTop = false }
    val account = if (corner != null) rememberCornerAccount() else null

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown) arrows.pressed(e.key)
            if (e.key != Key.Menu) return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyUp) { if (inMenu || dialOpen || panelOpen) toContent() else toMenu() }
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
            TvMenuStyle.TOP, TvMenuStyle.FADE -> if (overlay) {
                // At the top on the first row (and when there's only one), at the bottom on the last.
                var edge by remember { mutableStateOf<Edge?>(Edge.TOP) }
                if (!inMenu) edge = when {
                    forcedTop || onFirst -> Edge.TOP
                    onLast -> Edge.BOTTOM
                    else -> null
                }
                val barRoom = barHeight(stops)
                Box(Modifier.fillMaxSize()) {
                    page(when {
                        autoHide || edge == null -> MenuInsets()
                        edge == Edge.TOP -> MenuInsets(top = barRoom)
                        else -> MenuInsets(bottom = barRoom)
                    })
                    edge?.let { e ->
                        MenuBar(
                            stops, e, overlay = true, menuFocus, toContent, Modifier.align(if (e == Edge.TOP) Alignment.TopStart else Alignment.BottomStart).then(trackMenu),
                            endRoom = if (e == Edge.TOP && corner != null) CornerRoom else 0.dp, toCorner = toCorner.takeIf { corner != null },
                        )
                    }
                }
            } else {
                // The classic rows scroll on their own, so the bar stays at the top.
                Column(Modifier.fillMaxSize()) {
                    MenuBar(stops, Edge.TOP, overlay = false, menuFocus, toContent, trackMenu, endRoom = if (corner != null) CornerRoom else 0.dp, toCorner = toCorner.takeIf { corner != null })
                    Box(Modifier.weight(1f)) { page(MenuInsets()) }
                }
            }
            TvMenuStyle.RADIAL -> Box(Modifier.fillMaxSize()) {
                page(MenuInsets())
                // Moving up past the top lands here and opens the dial.
                Box(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(1.dp)
                        .onFocusChanged { if (it.isFocused) { if (arrows.just(Key.DirectionUp)) dialOpen = true else toContent() } }
                        .focusable(enabled = !dialOpen),
                )
            }
        }
        // The profile corner, top right on every page; under the open menu (its dimming covers it).
        if (showCorner && account != null) {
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
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 26.dp)
                    .onFocusChanged { inCorner = it.hasFocus },
            )
        }
        if (accountOpen && corner != null && account != null) AccountPanel(
            account, corner,
            // From the pop-up, choosing something closes the pop-up too (back to the page, then on).
            onChosen = if (popup) ({ accountOpen = false; toContent() }) else null,
        ) {
            accountOpen = false
            // Back on the avatar (the corner's or the pop-up's) once the panel's window has gone.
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
 * Without a catalog (tests, previews) the page shows alone.
 */
@Composable
fun MainMenu(current: String, overlay: Boolean, content: @Composable (MenuInsets) -> Unit) {
    val catalog = LocalMenuCatalog.current ?: return content(MenuInsets())
    val prefs = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
    val marked = remember(catalog, current) { catalog.current(current) }
    // "Fade in" used to be its own menu: it's the top/bottom bar, hidden.
    val style = if (prefs.tvMenu == TvMenuStyle.FADE) TvMenuStyle.TOP else prefs.tvMenu
    val pageKey = dev.nitrate.core.effects.PageThemes.pageKeyFor(current)
    // While music plays, a "Now playing" stop first: the way back to it from anywhere.
    val listening = dev.nitrate.tv.ui.pages.LocalTvContainer.current?.listening
    val music = listening?.state?.collectAsState()?.value?.active == true
    // The page's Customize panel, held here so the menu's Customize stop can open it.
    val customize = remember { dev.nitrate.tv.ui.pages.CustomizeHost() }
    // "Customize" (a pencil) just before Settings (at the end where Settings is in the corner) on
    // every page with a layout of its own: the way to change the page without knowing to hold OK
    // on a row. Not in easy mode.
    val customizeStop = if (pageKey != null && !prefs.easyMode) NavEntry(stringResource(R.string.tv_menu_customize_page), NavIcons.customize, id = CUSTOMIZE_STOP, onClick = { customize.openPage() }) else null
    // The overlay's pop-up shows More's stops in a section of their own, so it has no More stop.
    val popup = style == TvMenuStyle.OVERLAY
    // The open page's sections, as the page tells them (which shows, switching in place), over the
    // stored ones the catalog has for its stop.
    val sectionHost = remember { SectionHost() }
    val liveSections = sectionHost.sections
    val liveCurrent = sectionHost.current
    val say = rememberSay(*dev.nitrate.core.pages.PageSections.labelKeys)
    fun NavEntry.live(): NavEntry = when {
        id == current && liveSections.size > 1 -> copy(sections = liveSections.map { s ->
            sections.firstOrNull { it.id == s.id }.let { stored ->
                NavSection(s.id, say(s.label), selected = s.id == liveCurrent, detail = stored?.detail, preview = stored?.preview ?: dev.nitrate.core.pages.MenuPreview.Pool()) { sectionHost.onSelect(s.id) }
            }
        })
        id == current -> copy(sections = emptyList())
        children.isNotEmpty() -> copy(children = children.map { it.live() })
        else -> this
    }
    val more = if (popup) marked.more(prefs).map { it.live() } else emptyList()
    val stops = marked.stops(prefs).map { it.live() }
        .let { s -> if (popup) s.filter { it.id != MenuStops.MORE } else s }
        .let { s -> if (customizeStop == null) s else s.indexOfFirst { it.id == dev.nitrate.core.pages.MenuStops.SETTINGS }.let { at -> if (at < 0) s + customizeStop else s.take(at) + customizeStop + s.drop(at) } }
        .let { s -> if (music && marked.nowPlaying != null) listOf(marked.nowPlaying) + s else s }
    // The profile corner: Search, and the account panel's Switch user, Settings and Sign out.
    val corner = remember(marked) {
        CornerActions(
            onSearch = marked.entries[MenuStops.SEARCH]?.onClick,
            onSettings = marked.entries[MenuStops.SETTINGS]?.onClick,
            onProfiles = marked.entries[MenuStops.PROFILES]?.onClick,
            onQuickSwitch = marked.entries[MenuStops.PROFILES]?.onLongClick,
            onSignOut = marked.signOut,
        )
    }
    TvMenu(
        style, stops, marked.dial(prefs).map { it?.live() }, overlay, autoHide = prefs.tvMenuAutoHide || prefs.tvMenu == TvMenuStyle.FADE, corner = corner,
        more = more, railStays = prefs.tvRailStays, openTitle = marked.openTitle, playTitle = marked.playTitle, wantPreview = marked.wantPreview,
    ) { insets ->
        CompositionLocalProvider(LocalSectionHost provides sectionHost) {
            ThemedPage(pageKey, insets, customize) { content(insets) }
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
 * itself after choosing a page) goes back to the page ([elsewhere]).
 */
@Composable
private fun EdgeCatcher(name: String, modifier: Modifier, enabled: Boolean, arrows: ArrowPress, key: Key, onFocus: () -> Unit, elsewhere: () -> Unit) {
    Box(
        modifier
            .onFocusChanged { if (it.isFocused) { if (arrows.just(key)) onFocus() else elsewhere() } }
            .semantics { contentDescription = name }
            .focusable(enabled = enabled),
    )
}
