package dev.nitrate.tv.ui.home

import dev.nitrate.showviews.look.surfaceEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.tv.ui.partners.spoilerBlur
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

private val RowHeight = 42.dp
private val PillHeight = 46.dp
private val ArtHeight = 300.dp
/** How many titles the preview row shows. */
private const val PreviewCount = 6
private val CardPadding = 22.dp
private val ListWidth = 280.dp

/**
 * The overlay menu (`TvMenuStyle.OVERLAY`): a card in the middle of the dimmed page that scales and
 * fades up as it opens (focus is asked for at once, never after the animation), in two columns.
 *
 * On the left, one list: Search and the avatar ([onAvatar]: the account panel with Switch user,
 * Settings, the display profile and Sign out), then the menu's [stops] in the user's order, then
 * More's stops ([more]) under a "More" heading: every line the same size. On the right, the stop in
 * focus: its picture faded into the card, its name and a readout (known without asking the server),
 * its sections as tiles of one size (a group's members likewise), and a row of a few titles from the
 * section in focus, from what was last loaded. Moving down the list shows each stop's sections.
 *
 * Focus starts on the section showing when the page has sections, else on the current page's line
 * ([menuFocus]). ▶ goes from a line into its tiles, ◀ from the tiles' first column back to the line,
 * Back in the tiles steps back to the line (Back on the list is the menu's: it closes). Nothing past
 * the card's edges leaves it (only moves are held, so closing can hand focus back to the page). OK on
 * a group's line goes into its members; on any other line it goes there; on a tile it goes there.
 * Choosing closes the card first ([onClose]), then goes.
 */
@Composable
internal fun MenuPopup(
    stops: List<NavEntry>,
    more: List<NavEntry>,
    account: CornerAccount,
    onSearch: (() -> Unit)?,
    onAvatar: (() -> Unit)?,
    menuFocus: FocusRequester,
    avatarFocus: FocusRequester,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val black = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.tvMenuBlack
    val all = stops + more
    val current = all.firstOrNull { it.selected }
    // Focus starts on a tile when there's one for where you are: the section showing (a page with
    // sections), or the page's tile among its group's members; else on the current page's line.
    val startTile: String? = current?.let { c ->
        if (c.children.isNotEmpty()) c.children.firstOrNull { it.selected }?.let { m -> groupTileId(m, m.sections.firstOrNull { it.selected }) }
        else c.sections.firstOrNull { it.selected }?.id
    }
    // The stop in focus on the left: the right side shows it.
    var paneId by remember { mutableStateOf(current?.id ?: all.firstOrNull()?.id) }
    val pane = all.firstOrNull { it.id == paneId }
    // The section (or group member) in focus on the right: the preview row shows its titles.
    var tileId by remember { mutableStateOf(startTile) }
    val lines = remember { mutableMapOf<String, FocusRequester>() }
    fun line(id: String) = lines.getOrPut(id) { FocusRequester() }
    val firstTile = remember { FocusRequester() }
    val choose: (NavEntry) -> Unit = { e ->
        if (e.children.isNotEmpty()) runCatching { firstTile.requestFocus() } else { onClose(); e.onClick() }
    }
    val held: (NavEntry) -> (() -> Unit)? = { e -> e.onLongClick?.let { l -> { onClose(); l() } } }
    var inTiles by remember { mutableStateOf(false) }
    // Back in the tiles steps back to the list only once the list has been used: opened on a tile
    // (the section showing), the first Back closes the menu, as everywhere else.
    var listUsed by remember { mutableStateOf(false) }
    // Picked once per opening: the preview rows show a different handful of titles next time.
    val shuffle = remember { kotlin.random.Random.nextInt() }
    val searchFocus = remember { FocusRequester() }

    // Opening: the page dims and the card scales and fades up, quickly.
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(160)) }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Only the dimming fades; the card itself is solid from the first frame, so the page never shows through it.
        Box(Modifier.matchParentSize().graphicsLayer { alpha = appear.value }.background(if (black) Color.Black.copy(alpha = 0.8f) else dev.nitrate.tv.ui.theme.scrim(0.62f)))
        val cardWidth = min(maxWidth - 80.dp, 1040.dp)
        val cardHeight = maxHeight - 48.dp
        val shape = RoundedCornerShape((dev.nitrate.tv.ui.theme.LocalThemeTokens.current.cornerLarge * 7 / 6).dp)
        val cardColour = if (black) Color.Black else androidx.tv.material3.MaterialTheme.colorScheme.background // the theme's ground
        Row(
            modifier
                .width(cardWidth)
                .height(cardHeight)
                .graphicsLayer { val s = 0.9f + 0.1f * appear.value; scaleX = s; scaleY = s }
                .clip(shape)
                .background(cardColour)
                // The theme's edge (Velvet's double line, Poster board's outline...); a black menu keeps its faint white one.
                .then(if (black) Modifier.border(1.dp, Color.White.copy(alpha = 0.18f), shape) else Modifier.surfaceEdge(dev.nitrate.tv.ui.theme.LocalThemeTokens.current, shape, dev.nitrate.core.look.DarkGlass.EDGE.map { Color(it) }))
                // Back in the tiles steps back to their line (the menu's own Back closes it from the list).
                .onPreviewKeyEvent { e ->
                    if (e.key != Key.Back || !inTiles || !listUsed) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyUp) paneId?.let { runCatching { line(it).requestFocus() } }
                    true
                }
                // Nothing past the card's edges: only moves are held, so closing can hand focus back.
                .focusProperties {
                    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                    exit = { d ->
                        val move = d == FocusDirection.Up || d == FocusDirection.Down || d == FocusDirection.Left || d == FocusDirection.Right
                        if (move) FocusRequester.Cancel else FocusRequester.Default
                    }
                }
                .focusGroup(),
        ) {
            // ---- The menu, one list ----
            Column(
                Modifier.width(ListWidth).fillMaxHeight()
                    .focusProperties { right = if (pane != null && (pane.sections.isNotEmpty() || pane.children.isNotEmpty())) firstTile else FocusRequester.Cancel }
                    .focusGroup()
                    .verticalScroll(rememberScrollState())
                    .padding(start = CardPadding, top = CardPadding, bottom = CardPadding, end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (onSearch != null || onAvatar != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                    if (onSearch != null) HeaderPill(stringResource(R.string.menu_popup_search), Modifier.weight(1f).focusRequester(searchFocus).then(if (current == null) Modifier.focusRequester(menuFocus) else Modifier), onClick = { onClose(); onSearch() }) {
                        Icon(NavIcons.search, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                    if (onAvatar != null) HeaderPill(
                        account.name.ifBlank { stringResource(R.string.menu_popup_account) }, Modifier.weight(1.4f).focusRequester(avatarFocus), spoken = account.spoken, onClick = onAvatar,
                    ) { Avatar(account, 26.dp) }
                }
                stops.forEach { entry ->
                    StopLine(entry, onClick = { choose(entry) }, onLongClick = held(entry),
                        modifier = Modifier.focusRequester(line(entry.id))
                            .then(if (entry == current && startTile == null) Modifier.focusRequester(menuFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) { paneId = entry.id; inTiles = false; listUsed = true; tileId = entry.sections.firstOrNull { s -> s.selected }?.id } }
                            // Up from the first line: Search (not whichever of the two pills is nearer).
                            .then(if (entry == stops.first() && onSearch != null) Modifier.focusProperties { up = searchFocus } else Modifier))
                }
                if (more.isNotEmpty()) {
                    Text(
                        stringResource(R.string.menu_popup_more), style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold),
                        color = Color.White.copy(alpha = 0.55f), modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 2.dp),
                    )
                    more.forEach { entry ->
                        StopLine(entry, onClick = { choose(entry) }, onLongClick = held(entry),
                            modifier = Modifier.focusRequester(line(entry.id))
                                .then(if (entry == current && startTile == null) Modifier.focusRequester(menuFocus) else Modifier)
                                .onFocusChanged { if (it.isFocused) { paneId = entry.id; inTiles = false; listUsed = true; tileId = null } })
                    }
                }
            }
            // ---- The stop in focus ----
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (pane != null) StopPane(
                    pane, cardColour, startTile.takeIf { pane == current },
                    tileId,
                    firstTile = firstTile, menuFocus = menuFocus,
                    lineFocus = line(pane.id),
                    onTile = { id -> tileId = id; inTiles = true },
                    onChoose = { action -> onClose(); action() },
                    held = held,
                    shuffle = shuffle,
                )
            }
        }
    }
}

/**
 * The right side for [entry]: its picture faded into the card, its name and readout, then its
 * sections (or a group's members) in one row of pills under its name (a group: a row per page), and a row of titles from the
 * section in focus ([focusedTile]). [showing] is the section the page shows (focus starts there).
 */
@Composable
private fun StopPane(
    entry: NavEntry,
    cardColour: Color,
    showing: String?,
    focusedTile: String?,
    firstTile: FocusRequester,
    menuFocus: FocusRequester,
    lineFocus: FocusRequester,
    onTile: (String) -> Unit,
    onChoose: (() -> Unit) -> Unit,
    held: (NavEntry) -> (() -> Unit)?,
    /** This opening's shuffle: the preview row's handful of titles changes each time the menu opens. */
    shuffle: Int,
) {
    val server = dev.nitrate.tv.ui.pages.LocalTvContainer.current?.server
    Box(Modifier.fillMaxSize()) {
        // The page's own picture, faded into the card from the top and the left.
        if (entry.art != null) {
            AsyncImage(entry.art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(ArtHeight).graphicsLayer { alpha = 0.6f })
            Box(Modifier.fillMaxWidth().height(ArtHeight + 2.dp).background(Brush.verticalGradient(listOf(cardColour.copy(alpha = 0.05f), cardColour.copy(alpha = 0.25f), cardColour.copy(alpha = 0.8f), cardColour))))
            Box(Modifier.width(80.dp).height(ArtHeight + 2.dp).background(Brush.horizontalGradient(listOf(cardColour, Color.Transparent))))
        }
        Column(Modifier.fillMaxSize().padding(start = 18.dp, end = CardPadding, top = CardPadding, bottom = CardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.width(4.dp).height(40.dp).background(MaterialTheme.colorScheme.secondary, RoundedCornerShape(2.dp)))
                Text(entry.label, style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val readout = entry.readout ?: entry.children.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.menu_popup_inside_count, it.size) }
            if (readout != null) Text(readout, style = Mono(), color = Color.White.copy(alpha = 0.62f), modifier = Modifier.padding(start = 16.dp))
            Spacer(Modifier.height(4.dp))
            // Tiles, one size: the page's sections; for a group, each of its pages on a line of its own,
            // its name over its sections (a page with one section, a single tile), so any section of
            // any page in the group is one press away.
            val lines: List<Pair<String?, List<PaneTile>>> = if (entry.children.isNotEmpty()) entry.children.map { m ->
                m.label to (m.sections.takeIf { it.isNotEmpty() }?.map { sec -> PaneTile(groupTileId(m, sec), sec.label, sec.detail, sec.selected && m.selected, sec.preview, sec.onClick, held(m)) }
                    ?: listOf(PaneTile(groupTileId(m, null), stringResource(R.string.menu_popup_open_page, m.label), if (m.selected) stringResource(R.string.menu_popup_here_now) else null, m.selected, emptyList(), m.onClick, held(m))))
            } else listOf(null to entry.sections.map { sec -> PaneTile(sec.id, sec.label, sec.detail, sec.selected, sec.preview, sec.onClick, null) })
            val allTiles = lines.flatMap { it.second }
            if (allTiles.isEmpty()) Text(
                stringResource(R.string.menu_popup_ok_opens, entry.label), style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.62f), modifier = Modifier.padding(start = 16.dp),
            ) else Box(Modifier.weight(1f).fillMaxWidth()) {
                // The pills take what they need from the top; the space under them is the picture's, the
                // preview row sits at the bottom.
                Column(
                    Modifier
                        .focusProperties {
                            @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                            exit = { d -> if (d == FocusDirection.Left) lineFocus else FocusRequester.Default }
                        }
                        .focusGroup()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    lines.forEach { (heading, tiles) ->
                        if (heading != null) Text(
                            heading.uppercase(), style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold),
                            color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                        )
                        // One row of pills per page: as many sections as there are, along the row (it
                        // scrolls sideways, fading at the edge, when they don't all fit).
                        PillRow {
                            tiles.forEach { t ->
                                SectionPill(
                                    t.label, selected = t.selected,
                                    onClick = { onChoose(t.onClick) },
                                    onLongClick = t.onLongClick,
                                    modifier = Modifier
                                        .then(if (t == allTiles.first()) Modifier.focusRequester(firstTile) else Modifier)
                                        .then(if (t.id == showing) Modifier.focusRequester(menuFocus) else Modifier)
                                        .onFocusChanged { if (it.isFocused) onTile(t.id) },
                                )
                            }
                        }
                    }
                    // The section in focus and its count, under the pills (when a count is known).
                    val inFocus = allTiles.firstOrNull { it.id == (focusedTile ?: showing) }
                    if (inFocus?.detail != null) Text(
                        "${inFocus.label} · ${inFocus.detail}",
                        style = Mono(), color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(start = 6.dp, top = 2.dp),
                    )
                }
            }
            // A look inside: a few titles from the section in focus (else the page as a whole), from what was last loaded.
            val focusedOne = allTiles.firstOrNull { it.id == (focusedTile ?: showing) } ?: allTiles.firstOrNull { it.selected } ?: allTiles.firstOrNull()
            val section = focusedOne?.let { PreviewOf(it.label, it.preview) }
            val own = section?.titles.orEmpty()
            // A different handful each time the menu opens (the same while it's open, so moving back
            // to a tile shows what it showed): picked from the section's titles, else the page's.
            val pool = own.ifEmpty { entry.preview.ifEmpty { allTiles.firstOrNull()?.preview.orEmpty() } }
            val picked = remember(pool, focusedOne?.id, shuffle) {
                pool.shuffled(kotlin.random.Random(shuffle xor (focusedOne?.id ?: entry.id).hashCode())).take(PreviewCount)
            }
            val titles = dev.nitrate.tv.ui.partners.spoilerSafe(picked)
            if (titles.isNotEmpty() && server != null) {
                if (allTiles.isEmpty()) Spacer(Modifier.weight(1f))
                Text(
                    stringResource(R.string.menu_popup_in_section, if (own.isNotEmpty() && section != null) section.label else entry.label).uppercase(),
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.secondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    titles.forEach { item ->
                        Box(Modifier.weight(1f).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.06f))) {
                            server.imageUrl(item)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item)) }
                        }
                    }
                    repeat(PreviewCount - titles.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** A tile on the popup's right: a section (or, in a group, a page's section or the page itself). */
private data class PaneTile(
    val id: String,
    val label: String,
    val detail: String?,
    val selected: Boolean,
    val preview: List<dev.nitrate.core.model.MediaItem>,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)?,
)

private data class PreviewOf(val label: String, val titles: List<dev.nitrate.core.model.MediaItem>)

/** A group's tile id: its page and section (unique across the group's pages), or the page alone. */
private fun groupTileId(member: NavEntry, section: NavSection?) = if (section == null) member.id else "${member.id}/${section.id}"

@Composable
private fun Mono() = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace)

/** One line of the menu: icon and words (never the icon alone), the current page marked; a group says how many it holds. */
@Composable
private fun StopLine(entry: NavEntry, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.secondary
    val hereState = stringResource(R.string.menu_popup_you_are_here)
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(dev.nitrate.tv.ui.theme.pillShape()),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (entry.selected) Color.White.copy(alpha = 0.12f) else Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseSurface,
            focusedContentColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        modifier = modifier.fillMaxWidth().height(RowHeight).semantics { if (entry.selected) stateDescription = hereState },
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(8.dp).background(if (entry.selected) accent else Color.Transparent, CircleShape))
            StopIcon(entry, Modifier.size(22.dp))
            Text(entry.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (entry.children.isNotEmpty()) Text("${entry.children.size}  ›", style = MaterialTheme.typography.bodySmall, modifier = Modifier.graphicsLayer { alpha = 0.7f })
        }
    }
}

/** A row of pills that scrolls sideways when they don't all fit, its far edge fading while there's more. */
@Composable
private fun PillRow(content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth()
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val fade = 48.dp.toPx()
                if (scroll.canScrollForward) drawRect(
                    Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fade, endX = size.width),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
                if (scroll.canScrollBackward) drawRect(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = fade),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            }
            .horizontalScroll(scroll)
            // Room for the focused pill's growth, so it's never clipped.
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

/** A section (or, in a group, a page's section or the page itself) on the right: its name, the one showing marked. */
@Composable
private fun SectionPill(label: String, selected: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.secondary
    val showingState = stringResource(R.string.menu_popup_showing_now)
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(dev.nitrate.tv.ui.theme.pillShape()),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            contentColor = Color.White,
            focusedContainerColor = MaterialTheme.colorScheme.onSurface,
            focusedContentColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        modifier = modifier.height(PillHeight).semantics { if (selected) stateDescription = showingState },
    ) {
        Row(Modifier.fillMaxHeight().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The pill's own colour (dark once focused on its light face): the theme's type styles carry a grey of their own.
            val ink = androidx.tv.material3.LocalContentColor.current
            Text(label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = ink, maxLines = 1)
            if (selected) Box(Modifier.size(7.dp).background(accent, CircleShape))
        }
    }
}

/** Search and the account at the list's top: low pills, the picture or icon beside the words. */
@Composable
private fun HeaderPill(label: String, modifier: Modifier, spoken: String? = null, onClick: () -> Unit, leading: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(dev.nitrate.tv.ui.theme.pillShape()),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.08f),
            contentColor = Color.White,
            focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseSurface,
            focusedContentColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        modifier = modifier.height(40.dp).then(if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            leading()
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
