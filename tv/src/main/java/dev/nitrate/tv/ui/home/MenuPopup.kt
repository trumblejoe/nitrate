package dev.nitrate.tv.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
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

private val RowHeight = 42.dp
private val TileHeight = 66.dp
private val TileGap = 12.dp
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
        if (c.children.isNotEmpty()) c.children.firstOrNull { it.selected }?.id else c.sections.firstOrNull { it.selected }?.id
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
    val searchFocus = remember { FocusRequester() }

    // Opening: the page dims and the card scales and fades up, quickly.
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(160)) }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Only the dimming fades; the card itself is solid from the first frame, so the page never shows through it.
        Box(Modifier.matchParentSize().graphicsLayer { alpha = appear.value }.background(Color.Black.copy(alpha = if (black) 0.8f else 0.62f)))
        val cardWidth = min(maxWidth - 80.dp, 1040.dp)
        val cardHeight = maxHeight - 48.dp
        val shape = RoundedCornerShape(28.dp)
        val cardColour = if (black) Color.Black else Color(0xFF121218)
        Row(
            modifier
                .width(cardWidth)
                .height(cardHeight)
                .graphicsLayer { val s = 0.9f + 0.1f * appear.value; scaleX = s; scaleY = s }
                .clip(shape)
                .background(cardColour)
                .border(1.dp, Color.White.copy(alpha = if (black) 0.18f else 0.1f), shape)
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
                    if (onSearch != null) HeaderPill("Search", Modifier.weight(1f).focusRequester(searchFocus).then(if (current == null) Modifier.focusRequester(menuFocus) else Modifier), onClick = { onClose(); onSearch() }) {
                        Icon(NavIcons.search, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                    if (onAvatar != null) HeaderPill(
                        account.name.ifBlank { "Account" }, Modifier.weight(1.4f).focusRequester(avatarFocus), spoken = account.spoken, onClick = onAvatar,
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
                        "More", style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold),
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
                )
            }
        }
    }
}

/**
 * The right side for [entry]: its picture faded into the card, its name and readout, then its
 * sections (or a group's members) as tiles of one size, three across, and a row of titles from the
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
) {
    val server = dev.nitrate.tv.ui.pages.LocalTvContainer.current?.server
    Box(Modifier.fillMaxSize()) {
        // The page's own picture, faded into the card from the top and the left.
        if (entry.art != null) {
            AsyncImage(entry.art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(230.dp).graphicsLayer { alpha = 0.55f })
            Box(Modifier.fillMaxWidth().height(232.dp).background(Brush.verticalGradient(listOf(cardColour.copy(alpha = 0.1f), cardColour.copy(alpha = 0.85f), cardColour))))
            Box(Modifier.width(80.dp).height(232.dp).background(Brush.horizontalGradient(listOf(cardColour, Color.Transparent))))
        }
        Column(Modifier.fillMaxSize().padding(start = 18.dp, end = CardPadding, top = CardPadding, bottom = CardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.width(4.dp).height(40.dp).background(MaterialTheme.colorScheme.secondary, RoundedCornerShape(2.dp)))
                Text(entry.label, style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val readout = entry.readout ?: entry.children.takeIf { it.isNotEmpty() }?.let { "${it.size} inside" }
            if (readout != null) Text(readout, style = Mono(), color = Color.White.copy(alpha = 0.62f), modifier = Modifier.padding(start = 16.dp))
            Spacer(Modifier.height(4.dp))
            // Tiles: the page's sections, or a group's members; one size.
            val tiles: List<Triple<String, String, Pair<String?, () -> Unit>>> = when {
                entry.children.isNotEmpty() -> entry.children.map { m -> Triple(m.id, m.label, (if (m.selected) "Here now" else null) to m.onClick) }
                else -> entry.sections.map { s -> Triple(s.id, s.label, s.detail to s.onClick) }
            }
            val selectedId = if (entry.children.isNotEmpty()) entry.children.firstOrNull { it.selected }?.id else entry.sections.firstOrNull { it.selected }?.id
            if (tiles.isEmpty()) Text(
                "OK opens ${entry.label}", style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.62f), modifier = Modifier.padding(start = 16.dp),
            ) else Column(
                Modifier.focusProperties {
                    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                    exit = { d -> if (d == FocusDirection.Left) lineFocus else FocusRequester.Default }
                }.focusGroup(),
                verticalArrangement = Arrangement.spacedBy(TileGap),
            ) {
                tiles.chunked(3).forEachIndexed { r, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(TileGap)) {
                        row.forEachIndexed { c, (id, label, rest) ->
                            val (detail, action) = rest
                            val member = entry.children.firstOrNull { it.id == id }
                            SectionTile(
                                label, detail, selected = id == selectedId,
                                onClick = { onChoose(action) },
                                onLongClick = member?.let(held),
                                modifier = Modifier.weight(1f)
                                    .then(if (r == 0 && c == 0) Modifier.focusRequester(firstTile) else Modifier)
                                    .then(if (id == showing) Modifier.focusRequester(menuFocus) else Modifier)
                                    .onFocusChanged { if (it.isFocused) onTile(id) },
                            )
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            // A look inside: a few titles from the section in focus (else the page as a whole), from what was last loaded.
            val section = entry.sections.firstOrNull { it.id == (focusedTile ?: showing) } ?: entry.sections.firstOrNull { it.selected } ?: entry.sections.firstOrNull()
            val own = section?.preview.orEmpty()
            val titles = dev.nitrate.tv.ui.partners.spoilerSafe(own.ifEmpty { entry.sections.firstOrNull()?.preview.orEmpty() }).take(7)
            if (titles.isNotEmpty() && server != null) {
                Spacer(Modifier.weight(1f))
                Text(
                    ("In " + (if (own.isNotEmpty() && section != null) section.label else entry.label)).uppercase(),
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.secondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    titles.forEach { item ->
                        Box(Modifier.weight(1f).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.06f))) {
                            server.imageUrl(item)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item)) }
                        }
                    }
                    repeat(7 - titles.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Mono() = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace)

/** One line of the menu: icon and words (never the icon alone), the current page marked; a group says how many it holds. */
@Composable
private fun StopLine(entry: NavEntry, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.secondary
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (entry.selected) Color.White.copy(alpha = 0.12f) else Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        modifier = modifier.fillMaxWidth().height(RowHeight).semantics { if (entry.selected) stateDescription = "You're here" },
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(8.dp).background(if (entry.selected) accent else Color.Transparent, CircleShape))
            StopIcon(entry, Modifier.size(22.dp))
            Text(entry.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (entry.children.isNotEmpty()) Text("${entry.children.size}  ›", style = MaterialTheme.typography.bodySmall, modifier = Modifier.graphicsLayer { alpha = 0.7f })
        }
    }
}

/** A section (or a group's member) on the right: its name and a short count, the one showing marked. */
@Composable
private fun SectionTile(label: String, detail: String?, selected: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.secondary
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(16.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF23232C).copy(alpha = 0.94f),
            contentColor = Color.White,
            focusedContainerColor = MaterialTheme.colorScheme.onSurface,
            focusedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        modifier = modifier.height(TileHeight).semantics { if (selected) stateDescription = "Showing now" },
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.Center) {
                Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, style = Mono(), maxLines = 1, modifier = Modifier.graphicsLayer { alpha = 0.65f })
            }
            if (selected) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(8.dp).background(accent, CircleShape))
        }
    }
}

/** Search and the account at the list's top: low pills, the picture or icon beside the words. */
@Composable
private fun HeaderPill(label: String, modifier: Modifier, spoken: String? = null, onClick: () -> Unit, leading: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.08f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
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
