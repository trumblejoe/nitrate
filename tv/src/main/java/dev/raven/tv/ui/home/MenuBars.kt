package dev.raven.tv.ui.home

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
import androidx.compose.ui.draw.drawWithContent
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import dev.raven.core.pages.TvMenuStyle
import dev.raven.core.pages.MenuStops
import dev.raven.core.pages.CustomPage
import dev.raven.core.pages.DisplayPrefs
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import dev.raven.core.pages.MenuGroups
import dev.raven.core.pages.MenuLayout
import dev.raven.tv.R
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
import kotlinx.coroutines.launch
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.MediaItem


internal val BarHeight = 76.dp

/**
 * The side rail (and [large]: a wider panel of big stops over the dimmed page, which the overlay
 * used to be before it became the centred pop-up, `MenuPopup`): nothing on screen until called,
 * then a full-height column of stops at the edge ([end]: the right), each its icon and its words,
 * laid over the page (never pushing it). Focus starts on the current page's stop ([menuFocus]); ▲▼
 * move, a group opens in place (its stops indented under it, focus on the first; moving off it or
 * Back folds it, and the page's own group shows open with its stop marked), and towards the page
 * ([exitKey]) closes it, as Back and Menu do (`TvMenu`). Choosing a stop closes it first ([onClose]).
 */
@Composable
internal fun SideMenu(
    stops: List<NavEntry>,
    large: Boolean,
    end: Boolean,
    menuFocus: FocusRequester,
    exitKey: Key,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val black = dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvMenuBlack
    val target = stops.firstOrNull { it.selected } ?: stops.firstOrNull()
    // The group opened with OK (the page's own group shows open anyway).
    var openGroup by remember { mutableStateOf<String?>(null) }
    // Coming up in focus: how far down it is, for its week in a panel beside the rail.
    var comingUp by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val onComingUp: (androidx.compose.ui.geometry.Rect?) -> Unit = { comingUp = it }
    val choose: (NavEntry) -> () -> Unit = { e -> { onClose(); e.onClick() } }
    Box(
        Modifier.fillMaxSize()
            // The overlay dims the whole page; the rail only shades its own column.
            .then(if (large) Modifier.background(if (black) Color.Black.copy(alpha = 0.8f) else dev.raven.tv.ui.theme.scrim(0.55f)) else Modifier),
        contentAlignment = if (end) Alignment.TopEnd else Alignment.TopStart,
    ) {
        comingUp?.let { at ->
            ComingUpCard(
                Modifier.padding(horizontal = (if (large) 440.dp else 280.dp) + 16.dp)
                    // Level with its stop, moved up as far as it needs to stay on the screen.
                    .layout { measurable, constraints ->
                        val card = measurable.measure(constraints)
                        val top = at.top.toInt().coerceAtMost(constraints.maxHeight - card.height - 28.dp.roundToPx()).coerceAtLeast(0)
                        layout(card.width, top + card.height) { card.place(0, top) }
                    },
            )
        }
        // A soft shade along the rail's open edge, so it reads as lying over the page.
        if (!large) Box(
            Modifier.fillMaxHeight().padding(start = if (end) 0.dp else 280.dp, end = if (end) 280.dp else 0.dp).width(56.dp)
                .background(Brush.horizontalGradient(listOf(dev.raven.tv.ui.theme.scrim(0.55f), Color.Transparent).let { if (end) it.reversed() else it })),
        )
        Column(
            modifier.fillMaxHeight().width(if (large) 440.dp else 280.dp)
                .background(
                    if (black) Brush.horizontalGradient(listOf(Color.Black, Color.Black))
                    else Brush.horizontalGradient(
                        // Solid, in the theme's ground and raised colours: the page's words beneath never show through the stops'.
                        listOf(androidx.tv.material3.MaterialTheme.colorScheme.background, androidx.tv.material3.MaterialTheme.colorScheme.surface).let { if (end) it.reversed() else it },
                    ),
                )
                .onPreviewKeyEvent { e ->
                    if (e.key != exitKey) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown) onClose()
                    true
                }
                // Nothing past its ends: ▲▼ stop at the first and last stop, the far side goes nowhere
                // (only moves are held; closing hands focus back to the page by request).
                .focusProperties {
                    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                    exit = { d ->
                        val move = d == androidx.compose.ui.focus.FocusDirection.Up || d == androidx.compose.ui.focus.FocusDirection.Down ||
                            d == androidx.compose.ui.focus.FocusDirection.Left || d == androidx.compose.ui.focus.FocusDirection.Right
                        if (move) FocusRequester.Cancel else FocusRequester.Default
                    }
                }
                .focusGroup()
                .verticalScroll(rememberScrollState())
                .padding(vertical = if (large) 48.dp else 28.dp, horizontal = if (large) 28.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (large) 10.dp else 4.dp),
        ) {
            val prefs = dev.raven.tv.ui.components.LocalDisplayPrefs.current
            // A page's sections, indented under its stop (the open page's; every page's when asked for).
            // The section showing takes the menu's focus in place of its stop.
            @Composable
            fun Sections(entry: NavEntry, depth: Int) {
                menuSections(entry, prefs).forEach { section ->
                    SectionLine(
                        section, large, depth, onClick = { onClose(); section.onClick() },
                        modifier = if (entry.selected && section.selected) Modifier.focusRequester(menuFocus) else Modifier,
                    )
                }
            }
            stops.forEach { entry ->
                if (entry.children.isEmpty()) {
                    val sectionTakesFocus = entry.selected && menuSections(entry, prefs).any { it.selected }
                    MenuPanelItem(
                        entry, large, indent = false, onClick = choose(entry), onComingUp = onComingUp,
                        onLongClick = entry.onLongClick?.let { l -> { onClose(); l() } },
                        modifier = if (entry == target && !sectionTakesFocus) Modifier.focusRequester(menuFocus) else Modifier,
                    )
                    Sections(entry, 1)
                } else {
                    val here = entry.children.any { it.selected }
                    val open = openGroup == entry.id || here
                    val groupFocus = remember(entry.id) { FocusRequester() }
                    val firstChild = remember(entry.id) { FocusRequester() }
                    var focusFirst by remember(entry.id) { mutableStateOf(false) }
                    // Folds once focus has really left: handing focus from the group to its first stop
                    // passes through "nothing focused here" for a moment, which mustn't close it.
                    var inGroup by remember(entry.id) { mutableStateOf(false) }
                    LaunchedEffect(inGroup) { if (!inGroup) { kotlinx.coroutines.delay(48); if (openGroup == entry.id) openGroup = null } }
                    Column(
                        Modifier
                            .onFocusChanged { inGroup = it.hasFocus }
                            .onPreviewKeyEvent { e ->
                                if (e.key != Key.Back || openGroup != entry.id || here) return@onPreviewKeyEvent false
                                if (e.type == KeyEventType.KeyUp) { openGroup = null; runCatching { groupFocus.requestFocus() } }
                                true
                            },
                        verticalArrangement = Arrangement.spacedBy(if (large) 10.dp else 4.dp),
                    ) {
                        MenuPanelItem(
                            entry.copy(selected = entry.selected && !open), large, indent = false,
                            label = entry.label + if (open) "  ▾" else "  ▸",
                            onClick = { if (openGroup == entry.id) openGroup = null else { openGroup = entry.id; focusFirst = true } },
                            modifier = Modifier.focusRequester(groupFocus).then(if (entry == target && !here) Modifier.focusRequester(menuFocus) else Modifier),
                        )
                        if (open) entry.children.forEachIndexed { i, child ->
                            val sectionTakesFocus = child.selected && menuSections(child, prefs).any { it.selected }
                            MenuPanelItem(
                                child, large, indent = true, onClick = choose(child), onComingUp = onComingUp,
                                onLongClick = child.onLongClick?.let { l -> { onClose(); l() } },
                                modifier = Modifier
                                    .then(if (i == 0) Modifier.focusRequester(firstChild) else Modifier)
                                    .then(if (child.selected && !sectionTakesFocus) Modifier.focusRequester(menuFocus) else Modifier),
                            )
                            Sections(child, 2)
                        }
                    }
                    LaunchedEffect(focusFirst, open) {
                        if (focusFirst && open) { kotlinx.coroutines.delay(16); runCatching { firstChild.requestFocus() }; focusFirst = false }
                    }
                }
            }
        }
    }
}

/** One of a page's sections in the rail, indented under its stop, a line in the accent joining them; the one showing marked. */
@Composable
private fun SectionLine(section: NavSection, large: Boolean, depth: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.secondary
    val showingNow = stringResource(R.string.menu_bars_showing_now)
    Row(Modifier.padding(start = (if (large) 36.dp else 20.dp) * depth).height(androidx.compose.foundation.layout.IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(accent.copy(alpha = 0.55f)))
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(if (large) 14.dp else 10.dp)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = Color.White.copy(alpha = 0.85f),
                focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseSurface,
                focusedContentColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
            modifier = Modifier.padding(start = 8.dp).fillMaxWidth().then(modifier)
                .semantics { if (section.selected) stateDescription = showingNow },
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = if (large) 10.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(section.label, style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (section.selected) Box(Modifier.size(7.dp).background(accent, CircleShape))
            }
        }
    }
}

/** Says where this is while it has focus (following it as the menu scrolls), and null as it loses it. */
@Composable
private fun Modifier.reportWhileFocused(onPlace: (androidx.compose.ui.geometry.Rect?) -> Unit): Modifier {
    var focused by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    return onGloballyPositionedBounds { bounds = it; if (focused) onPlace(it) }.onFocusChanged { focused = it.isFocused; onPlace(bounds.takeIf { _ -> focused }) }
}

/** One stop in the overlay or rail: its icon and words (never the icon alone), the current page marked. */
@Composable
private fun MenuPanelItem(
    entry: NavEntry,
    large: Boolean,
    indent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = stopLabel(entry),
    onLongClick: (() -> Unit)? = null,
    /** Where the Coming up stop is once it takes focus; null as it loses it. */
    onComingUp: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(if (large) 16.dp else 12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (entry.selected) Color.White.copy(alpha = 0.12f) else Color.Transparent,
            contentColor = Color.White.copy(alpha = 0.9f),
            focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseSurface,
            focusedContentColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        modifier = Modifier.padding(start = if (indent) (if (large) 36.dp else 20.dp) else 0.dp).fillMaxWidth().then(modifier)
            .then(if (isComingUp(entry)) Modifier.reportWhileFocused(onComingUp) else Modifier),
    ) {
        Row(
            Modifier.padding(horizontal = if (large) 22.dp else 14.dp, vertical = if (large) 14.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (large) 20.dp else 12.dp),
        ) {
            StopIcon(entry, Modifier.size(if (indent) (if (large) 26.dp else 18.dp) else if (large) 32.dp else 22.dp))
            Text(
                label,
                style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // Where you are.
            if (entry.selected) Box(Modifier.size(if (large) 10.dp else 8.dp).background(accent, CircleShape))
        }
    }
}

/** The way to the top bar's stop for the open page, which may be scrolled out of view (and then isn't there to take focus). */
internal class BarReach {
    var bring: (suspend () -> Unit)? = null
}

/**
 * The top bar, one line: the stops with the current page underlined, then Search and the avatar at its
 * end ([corner], given the way back to the stops). ▶ from the last stop goes on to them
 * ([cornerFocus]), ◀ comes back, ▼ from anywhere goes to the page, and ▲ nowhere: there's nothing above.
 * The open page's stop is its section switcher too: it says the section showing ("Movies · All ⌄") and
 * OK on it lists them ([onSections], given where the stop is); other stops stay one word.
 * More stops than fit scroll: at rest the open page's is in view, and [reach] brings it there before focus is asked for.
 */
@Composable
internal fun MenuBar(
    entries: List<NavEntry>, overlay: Boolean, menuFocus: FocusRequester, toContent: () -> Unit, modifier: Modifier,
    corner: (@Composable (toStops: () -> Unit) -> Unit)? = null, cornerFocus: FocusRequester? = null,
    onSections: (NavEntry, androidx.compose.ui.geometry.Rect?) -> Unit = { _, _ -> },
    /** Where the Coming up stop is once it takes focus; null as it loses it. */
    onComingUp: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
    reach: BarReach? = null,
    /** On a page it's only called on, which moves down for it: on the theme's ground. */
    solid: Boolean = false,
) {
    val shade = dev.raven.tv.ui.theme.scrim(0.6f)
    val background = when {
        dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvMenuBlack -> Modifier.background(Color.Black)
        solid -> Modifier.background(MaterialTheme.colorScheme.background)
        !overlay -> Modifier
        else -> Modifier.background(Brush.verticalGradient(listOf(shade, Color.Transparent)))
    }
    val target = entries.firstOrNull { it.selected } ?: entries.firstOrNull()
    // A group opens in place: its stops follow it along the bar (tinted), focus on the first; moving
    // off the group and its stops (or Back) folds it. The page's own group stays open, its stop marked.
    var openGroup by remember { mutableStateOf<String?>(null) }
    var focusedId by remember { mutableStateOf<String?>(null) }
    val firstChild = remember { FocusRequester() }
    var focusFirst by remember { mutableStateOf(false) }
    fun isOpen(e: NavEntry) = openGroup == e.id || e.children.any { it.selected }
    val shown = entries.flatMap { e -> if (e.children.isNotEmpty() && isOpen(e)) listOf(e) + e.children.map { it.copy(id = "${e.id}/${it.id}") } else listOf(e) }
    LaunchedEffect(focusedId) {
        val g = openGroup ?: return@LaunchedEffect
        if (focusedId != null && focusedId != g && focusedId?.startsWith("$g/") != true) openGroup = null
    }
    // Folds once focus has really left the bar (not while it's handed from one stop to the next).
    var inBar by remember { mutableStateOf(false) }
    LaunchedEffect(inBar) { if (!inBar) { kotlinx.coroutines.delay(48); openGroup = null } }
    LaunchedEffect(focusFirst, openGroup) { if (focusFirst && openGroup != null) { kotlinx.coroutines.delay(16); runCatching { firstChild.requestFocus() }; focusFirst = false } }
    // Not saved with the page: come back to, the bar would be where it was left, the open page's stop out of view.
    val listState = remember { androidx.compose.foundation.lazy.LazyListState() }
    // The stop the menu's focus goes to.
    fun isFocusTarget(e: NavEntry) = if (e.id.contains('/')) e.selected else e == target && !(e.children.isNotEmpty() && e.children.any { it.selected })
    val targetIndex by androidx.compose.runtime.rememberUpdatedState(shown.indexOfFirst(::isFocusTarget))
    val bring: suspend () -> Unit = remember(listState) {
        {
            val info = listState.layoutInfo
            val at = info.visibleItemsInfo.firstOrNull { it.index == targetIndex }
            val whole = at != null && at.offset >= 0 && at.offset + at.size <= info.viewportEndOffset - info.afterContentPadding
            if (targetIndex >= 0 && !whole) listState.scrollToItem(targetIndex)
        }
    }
    if (reach != null) androidx.compose.runtime.DisposableEffect(reach, bring) {
        reach.bring = bring
        onDispose { if (reach.bring === bring) reach.bring = null }
    }
    // At rest it shows where you are (once focus has really left, as for the groups above).
    LaunchedEffect(inBar, targetIndex) { if (!inBar) { kotlinx.coroutines.delay(48); bring() } }
    val lastStop = remember { FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val lastIndex = shown.lastIndex
    // Back from the corner to the last stop, brought into view first when it was scrolled away.
    val toStops: () -> Unit = { scope.launch { runCatching { listState.scrollToItem(lastIndex) }; androidx.compose.runtime.withFrameNanos { }; runCatching { lastStop.requestFocus() } } }
    Row(modifier.fillMaxWidth().height(BarHeight).then(background), verticalAlignment = Alignment.CenterVertically) {
    LazyRow(
        // Its stops stop short of the corner, fading out where more of them are scrolled out of view
        // (never sliced off against it).
        Modifier.weight(1f).fillMaxHeight()
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val fade = 56.dp.toPx()
                if (listState.canScrollForward) drawRect(
                    Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fade, endX = size.width),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
                if (listState.canScrollBackward) drawRect(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = fade),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            }
            .onFocusChanged { inBar = it.hasFocus }
            .onPreviewKeyEvent { e ->
                if (e.key == Key.Back && openGroup != null) {
                    if (e.type == KeyEventType.KeyUp) { openGroup = null }
                    return@onPreviewKeyEvent true
                }
                if (e.key == Key.DirectionUp) return@onPreviewKeyEvent true
                if (e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) toContent()
                true
            },
        state = listState,
        contentPadding = PaddingValues(start = 50.dp, end = if (corner != null) 12.dp else 50.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(shown, key = { _, e -> e.id }) { index, entry ->
            val member = entry.id.contains('/')
            val group = entry.children.isNotEmpty()
            val firstOfGroup = member && shown.getOrNull(shown.indexOf(entry) - 1)?.children?.isNotEmpty() == true
            val focusTarget = isFocusTarget(entry)
            BarItem(
                if (group) entry.copy(label = entry.label + if (isOpen(entry)) "  ▾" else "  ▸", onClick = {
                    if (openGroup == entry.id) openGroup = null else { openGroup = entry.id; focusFirst = true }
                }) else entry,
                emphasis = member, onSections = onSections, onComingUp = onComingUp,
                modifier = Modifier.onFocusChanged { if (it.isFocused) focusedId = entry.id }
                    .then(if (firstOfGroup) Modifier.focusRequester(firstChild) else Modifier)
                    .then(if (focusTarget) Modifier.focusRequester(menuFocus) else Modifier)
                    .then(if (index == lastIndex) Modifier.focusRequester(lastStop).focusProperties { right = cornerFocus.takeIf { corner != null } ?: FocusRequester.Cancel } else Modifier),
            )
        }
    }
    if (corner != null) Box(Modifier.padding(start = 16.dp, end = 26.dp)) { corner(toStops) }
    }
}

@Composable
internal fun BarItem(
    entry: NavEntry, emphasis: Boolean = false, modifier: Modifier = Modifier,
    onSections: (NavEntry, androidx.compose.ui.geometry.Rect?) -> Unit = { _, _ -> },
    onComingUp: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
) {
    val switcher = entry.selected && entry.children.isEmpty() && entry.sections.size > 1
    // Home itself is just "Home ⌄"; its pinned pages are named after it.
    val section = if (switcher) entry.sections.firstOrNull { it.selected && it.id != dev.raven.core.pages.PageSection.HOME }?.label else null
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val changeLabel = androidx.compose.ui.res.stringResource(dev.raven.tv.R.string.section_switcher_change)
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        onClick = if (switcher) ({ onSections(entry, bounds) }) else entry.onClick,
        onLongClick = entry.onLongClick,
        shape = ClickableSurfaceDefaults.shape(dev.raven.tv.ui.theme.pillShape()),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (emphasis) Color.White.copy(alpha = 0.12f) else Color.Transparent,
            contentColor = Color.White.copy(alpha = 0.85f),
            focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseSurface,
            focusedContentColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        modifier = if (switcher) modifier.onGloballyPositionedBounds { bounds = it }.semantics { onClick(changeLabel) { onSections(entry, bounds); true } } else if (isComingUp(entry)) modifier.reportWhileFocused(onComingUp) else modifier,
    ) {
        // The underline sits under the words without pushing them up: every stop, Search and the avatar share one centre line.
        Box {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StopIcon(entry, Modifier.size(20.dp))
                Text(stopLabel(entry), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                if (switcher) {
                    val ink = androidx.tv.material3.LocalContentColor.current
                    if (section != null) Text("·  $section", style = MaterialTheme.typography.titleSmall, maxLines = 1, color = ink.copy(alpha = 0.7f))
                    androidx.tv.material3.Icon(
                        androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown, contentDescription = null,
                        tint = ink.copy(alpha = 0.8f), modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (entry.selected) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).width(24.dp).height(2.dp).background(accent, RoundedCornerShape(1.dp)))
        }
    }
}

/**
 * The side rail kept in view: a narrow strip of the stops' icons in the theme's raised colour, the
 * open page's filled with the focus colour (the theme's "you are here"). Only shown: nothing here
 * takes focus, so moving off the page still opens the whole rail as before.
 */
@Composable
internal fun RailStrip(stops: List<NavEntry>) {
    val scheme = androidx.tv.material3.MaterialTheme.colorScheme
    val black = dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvMenuBlack
    Column(
        Modifier.fillMaxHeight().width(RailStripWidth).background(if (black) Color.Black else scheme.surface)
            .padding(top = 40.dp, bottom = 24.dp).verticalScroll(rememberScrollState(), enabled = false),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        stops.forEach { entry ->
            val here = entry.selected || entry.children.any { it.selected }
            Box(
                Modifier.size(40.dp).background(if (here) scheme.inverseSurface else Color.Transparent, androidx.tv.material3.MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center,
            ) {
                StopIcon(entry, Modifier.size(22.dp), tint = if (here) scheme.inverseOnSurface else scheme.onSurfaceVariant)
            }
        }
    }
}

internal val RailStripWidth = 72.dp
