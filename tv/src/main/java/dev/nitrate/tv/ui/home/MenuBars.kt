package dev.nitrate.tv.ui.home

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import dev.nitrate.core.pages.TvMenuStyle
import dev.nitrate.core.pages.MenuStops
import dev.nitrate.core.pages.CustomPage
import dev.nitrate.core.pages.DisplayPrefs
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import dev.nitrate.core.pages.MenuGroups
import dev.nitrate.core.pages.MenuLayout
import dev.nitrate.tv.R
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
    val black = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.tvMenuBlack
    val target = stops.firstOrNull { it.selected } ?: stops.firstOrNull()
    // The group opened with OK (the page's own group shows open anyway).
    var openGroup by remember { mutableStateOf<String?>(null) }
    val choose: (NavEntry) -> () -> Unit = { e -> { onClose(); e.onClick() } }
    Box(
        Modifier.fillMaxSize()
            // The overlay dims the whole page; the rail only shades its own column.
            .then(if (large) Modifier.background(if (black) Color.Black.copy(alpha = 0.8f) else dev.nitrate.tv.ui.theme.scrim(0.55f)) else Modifier),
        contentAlignment = if (end) Alignment.TopEnd else Alignment.TopStart,
    ) {
        // A soft shade along the rail's open edge, so it reads as lying over the page.
        if (!large) Box(
            Modifier.fillMaxHeight().padding(start = if (end) 0.dp else 280.dp, end = if (end) 280.dp else 0.dp).width(56.dp)
                .background(Brush.horizontalGradient(listOf(dev.nitrate.tv.ui.theme.scrim(0.55f), Color.Transparent).let { if (end) it.reversed() else it })),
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
            val prefs = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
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
                        entry, large, indent = false, onClick = choose(entry),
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
                                child, large, indent = true, onClick = choose(child),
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

/** One stop in the overlay or rail: its icon and words (never the icon alone), the current page marked. */
@Composable
private fun MenuPanelItem(
    entry: NavEntry,
    large: Boolean,
    indent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = entry.label,
    onLongClick: (() -> Unit)? = null,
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
        modifier = Modifier.padding(start = if (indent) (if (large) 36.dp else 20.dp) else 0.dp).fillMaxWidth().then(modifier),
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

/**
 * A row of icon-and-word stops with the current page underlined. Pressing towards the page from
 * any stop goes back to it; Up from the top bar goes to the profile corner ([toCorner]), which sits
 * at the bar's end ([endRoom] kept clear for it).
 */
@Composable
internal fun MenuBar(entries: List<NavEntry>, edge: Edge, overlay: Boolean, menuFocus: FocusRequester, toContent: () -> Unit, modifier: Modifier, endRoom: androidx.compose.ui.unit.Dp = 0.dp, toCorner: (() -> Unit)? = null) {
    // The current page's sections, on a row of their own nearer the page (several may not fit beside
    // the stops): ▲ from the page reaches them first, then the stops, then the corner.
    val prefs = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
    val withSections = currentWithSections(entries, prefs)
    val sections = withSections?.let { menuSections(it, prefs) }.orEmpty()
    if (sections.isEmpty()) return StopsBar(entries, edge, overlay, menuFocus, toContent, modifier, endRoom, toCorner, towardsSections = null, stopsFocus = null)
    val stopsFocus = remember { FocusRequester() }
    val sectionsFocus = remember { FocusRequester() }
    val shade = dev.nitrate.tv.ui.theme.scrim(0.6f)
    val background = when {
        prefs.tvMenuBlack -> Modifier.background(Color.Black)
        !overlay -> Modifier
        edge == Edge.TOP -> Modifier.background(Brush.verticalGradient(listOf(shade, shade.copy(alpha = 0.35f), Color.Transparent)))
        else -> Modifier.background(Brush.verticalGradient(listOf(Color.Transparent, shade.copy(alpha = 0.35f), shade)))
    }
    val sectionsRow: @Composable () -> Unit = {
        SectionsBar(
            sections, edge, menuFocus = menuFocus, ownFocus = sectionsFocus,
            toStops = { runCatching { stopsFocus.requestFocus() } }, toContent = toContent, endRoom = endRoom,
        )
    }
    Column(modifier.fillMaxWidth().then(background)) {
        if (edge == Edge.BOTTOM) sectionsRow()
        StopsBar(entries, edge, overlay = false, menuFocus = null, toContent, Modifier, endRoom, toCorner, towardsSections = { runCatching { sectionsFocus.requestFocus() } }, stopsFocus = stopsFocus)
        if (edge == Edge.TOP) sectionsRow()
    }
}

/** How tall the bar is: [BarHeight], and a row of sections under (or over) it when the current page shows them. */
@Composable
internal fun barHeight(entries: List<NavEntry>): androidx.compose.ui.unit.Dp =
    if (currentWithSections(entries, dev.nitrate.tv.ui.components.LocalDisplayPrefs.current) != null) BarHeight + SectionsBarHeight else BarHeight

internal val SectionsBarHeight = 56.dp

/**
 * The bar's row of the current page's sections, joined to its stop by a line in the accent: the one
 * showing takes the menu's focus ([menuFocus]); towards the stops goes to them ([toStops]), towards
 * the page back to it. Many sections scroll along it, fading at the edge.
 */
@Composable
private fun SectionsBar(sections: List<NavSection>, edge: Edge, menuFocus: FocusRequester, ownFocus: FocusRequester, toStops: () -> Unit, toContent: () -> Unit, endRoom: androidx.compose.ui.unit.Dp) {
    val accent = MaterialTheme.colorScheme.secondary
    val towardsPage = if (edge == Edge.TOP) Key.DirectionDown else Key.DirectionUp
    val towardsStops = if (edge == Edge.TOP) Key.DirectionUp else Key.DirectionDown
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val showingNow = stringResource(R.string.menu_bars_showing_now)
    val showing = sections.indexOfFirst { it.selected }.coerceAtLeast(0)
    LaunchedEffect(showing) { runCatching { listState.scrollToItem(showing) } }
    Row(Modifier.fillMaxWidth().height(SectionsBarHeight).padding(end = endRoom), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(start = 58.dp).width(18.dp).height(2.dp).background(accent.copy(alpha = 0.7f)))
        LazyRow(
            Modifier.weight(1f)
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val fade = 56.dp.toPx()
                    if (listState.canScrollForward) drawRect(
                        Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fade, endX = size.width),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                }
                .focusRequester(ownFocus)
                .focusProperties {
                    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                    enter = { menuFocus }
                }
                .focusGroup()
                .onPreviewKeyEvent { e ->
                    when (e.key) {
                        towardsStops -> { if (e.type == KeyEventType.KeyDown) toStops(); true }
                        towardsPage -> { if (e.type == KeyEventType.KeyDown) toContent(); true }
                        else -> false
                    }
                },
            state = listState,
            contentPadding = PaddingValues(start = 8.dp, end = 50.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(sections, key = { _, s -> s.id }) { _, section ->
                Surface(
                    onClick = section.onClick,
                    shape = ClickableSurfaceDefaults.shape(dev.nitrate.tv.ui.theme.pillShape()),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (section.selected) Color.White.copy(alpha = 0.14f) else Color.Transparent,
                        contentColor = Color.White.copy(alpha = 0.85f),
                        focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseSurface,
                        focusedContentColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface,
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                    modifier = Modifier.then(if (section.selected) Modifier.focusRequester(menuFocus) else Modifier)
                        .semantics { if (section.selected) stateDescription = showingNow },
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(section.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        if (section.selected) Box(Modifier.size(6.dp).background(accent, CircleShape))
                    }
                }
            }
        }
    }
}

/**
 * The bar's row of stops. With [towardsSections], the page's sections are a row of their own between
 * the stops and the page: moving towards the page goes there instead of to the page, and [stopsFocus]
 * brings focus back to the current page's stop.
 */
@Composable
private fun StopsBar(entries: List<NavEntry>, edge: Edge, overlay: Boolean, menuFocus: FocusRequester?, toContent: () -> Unit, modifier: Modifier, endRoom: androidx.compose.ui.unit.Dp, toCorner: (() -> Unit)?, towardsSections: (() -> Unit)?, stopsFocus: FocusRequester?) {
    val ownFocus = remember { FocusRequester() }
    @Suppress("NAME_SHADOWING") val menuFocus = menuFocus ?: ownFocus
    val shade = dev.nitrate.tv.ui.theme.scrim(0.6f)
    val background = when {
        dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.tvMenuBlack -> Modifier.background(Color.Black)
        !overlay -> Modifier
        edge == Edge.TOP -> Modifier.background(Brush.verticalGradient(listOf(shade, Color.Transparent)))
        else -> Modifier.background(Brush.verticalGradient(listOf(Color.Transparent, shade)))
    }
    val towardsPage = if (edge == Edge.TOP) Key.DirectionDown else Key.DirectionUp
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
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyRow(
        // The bar's shade runs the whole width; its stops stop short of the corner, fading out where
        // more of them are scrolled out of view (never sliced off against the corner).
        modifier.fillMaxWidth().height(BarHeight).then(background).padding(end = endRoom)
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
                if (edge == Edge.TOP && e.key == Key.DirectionUp && toCorner != null) {
                    if (e.type == KeyEventType.KeyDown) toCorner()
                    return@onPreviewKeyEvent true
                }
                if (e.key != towardsPage) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) (towardsSections ?: toContent)()
                true
            }
            .then(if (stopsFocus != null) Modifier.focusRequester(stopsFocus).focusProperties {
                @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                enter = { ownFocus }
            }.focusGroup() else Modifier),
        state = listState,
        contentPadding = PaddingValues(start = 50.dp, end = if (endRoom > 0.dp) 12.dp else 50.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(shown, key = { _, e -> e.id }) { _, entry ->
            val member = entry.id.contains('/')
            val group = entry.children.isNotEmpty()
            val firstOfGroup = member && shown.getOrNull(shown.indexOf(entry) - 1)?.children?.isNotEmpty() == true
            val focusTarget = if (member) entry.selected else entry == target && !(group && entry.children.any { it.selected })
            BarItem(
                if (group) entry.copy(label = entry.label + if (isOpen(entry)) "  ▾" else "  ▸", onClick = {
                    if (openGroup == entry.id) openGroup = null else { openGroup = entry.id; focusFirst = true }
                }) else entry,
                emphasis = member,
                modifier = Modifier.onFocusChanged { if (it.isFocused) focusedId = entry.id }
                    .then(if (firstOfGroup) Modifier.focusRequester(firstChild) else Modifier)
                    .then(if (focusTarget) Modifier.focusRequester(menuFocus) else Modifier),
            )
        }
    }
}

@Composable
internal fun BarItem(entry: NavEntry, emphasis: Boolean = false, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        onClick = entry.onClick,
        onLongClick = entry.onLongClick,
        shape = ClickableSurfaceDefaults.shape(dev.nitrate.tv.ui.theme.pillShape()),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (emphasis) Color.White.copy(alpha = 0.12f) else Color.Transparent,
            contentColor = Color.White.copy(alpha = 0.85f),
            focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseSurface,
            focusedContentColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        modifier = modifier,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StopIcon(entry, Modifier.size(20.dp))
                Text(entry.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            }
            Box(Modifier.padding(top = 4.dp).width(24.dp).height(2.dp).background(if (entry.selected) accent else Color.Transparent, RoundedCornerShape(1.dp)))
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
    val black = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.tvMenuBlack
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
