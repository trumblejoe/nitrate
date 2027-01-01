package dev.raven.tv.ui.home

import dev.raven.showviews.look.surfaceEdge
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
import dev.raven.tv.ui.components.onPlayKey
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.raven.tv.ui.partners.spoilerBlur
import androidx.compose.ui.res.stringResource
import dev.raven.tv.R

private val RowHeight = 42.dp
private val PillHeight = 46.dp
/** How many titles the preview row shows. */
private const val PreviewCount = 5
private val CardPadding = 22.dp
private val ListWidth = 280.dp

/**
 * The overlay menu (`TvMenuStyle.OVERLAY`): a card in the middle of the dimmed page that scales and
 * fades up as it opens (focus is asked for at once, never after the animation), in two columns.
 *
 * On the left, one list: Search and the avatar ([onAvatar]: the account panel with Switch user,
 * Settings, the display profile and Sign out), then the menu's [stops] in the user's order, then
 * More as one line like the rest, its stops ([more]) on the right as a group's are: every line the
 * same size, the page you're on marked by its dot and brighter words. Focus fills a line; while focus
 * is on the right, the line it belongs to keeps a quiet fill, so what's shown there is never in doubt. On the right, the stop in
 * focus: its picture faded into the card, its name and a readout (known without asking the server),
 * its sections as tiles of one size (a group's members likewise), and a row of a few titles from the
 * section in focus, from what was last loaded. Moving down the list shows each stop's sections.
 *
 * Focus always starts on the current page's line ([menuFocus]; its group's when it's in one), so ▲▼
 * and OK reach any other page. ▶ goes from a line into its tiles (the page you're on: the section
 * showing), ◀ from the tiles' first column back to the line,
 * Back in the tiles steps back to the line (Back on the list is the menu's: it closes). Nothing past
 * the card's edges leaves it (only moves are held, so closing can hand focus back to the page). OK on
 * a group's line goes into its members; on any other line it goes there; on a tile it goes there. OK on the page you're on closes the menu, leaving the page as it was.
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
    /** Opens a title from the preview row (null: the row only shows). */
    openTitle: ((dev.raven.core.model.MediaItem) -> Unit)? = null,
    /** Plays a title from the preview row with the remote's Play key (null: Play does nothing there). */
    playTitle: ((dev.raven.core.model.MediaItem) -> Unit)? = null,
    /** Asks for what a stop shown lacks: its count, and titles (true) when it has none kept (its page never opened on this device). */
    wantPreview: ((String, Boolean) -> Unit)? = null,
) {
    val black = dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvMenuBlack
    // More is one line like any other, its stops shown on the right as a group's are (a group kept in
    // More gives its own stops, so every tile there opens a page).
    val moreLabel = stringResource(R.string.menu_popup_more)
    val moreEntry = remember(more, moreLabel) {
        val flat = more.flatMap { if (it.children.isNotEmpty()) it.children else listOf(it) }
        if (flat.isEmpty()) null
        else NavEntry(moreLabel, NavIcons.more, selected = flat.any { it.selected }, id = POPUP_MORE, children = flat, onClick = {})
    }
    val all = stops + listOfNotNull(moreEntry)
    val current = all.firstOrNull { it.selected }
    // The tile for where you are, which ▶ from the current page's line goes to: the section showing (a
    // page with sections), or the page's own among its group's members.
    val startTile: String? = current?.let { c ->
        if (c.children.isNotEmpty()) c.children.firstOrNull { it.selected }?.let { m -> groupTileId(m, null) }
        else c.sections.firstOrNull { it.selected }?.id
    }
    // The stop in focus on the left: the right side shows it.
    var paneId by remember { mutableStateOf(current?.id ?: all.firstOrNull()?.id) }
    val pane = all.firstOrNull { it.id == paneId }
    // A library shown with no titles kept asks for a few, and for its count where that isn't known or is
    // old, once the stop is settled on (not while scrolling past it); they appear when they arrive. A
    // group asks for its pages'.
    LaunchedEffect(paneId) {
        val want = wantPreview ?: return@LaunchedEffect
        val p = pane ?: return@LaunchedEffect
        kotlinx.coroutines.delay(300)
        (listOf(p) + p.children).forEach { want(it.id, it.preview.isEmpty) }
    }
    // The section (or group member) in focus on the right: the preview row shows its titles.
    var tileId by remember { mutableStateOf(startTile) }
    val lines = remember { mutableMapOf<String, FocusRequester>() }
    fun line(id: String) = lines.getOrPut(id) { FocusRequester() }
    val firstTile = remember { FocusRequester() }
    val showingTile = remember { FocusRequester() }
    // Where ▶ (and OK on a group) goes from a line with buttons.
    fun tilesOf(e: NavEntry) = if (e == current && startTile != null) showingTile else firstTile
    val choose: (NavEntry) -> Unit = { e ->
        when {
            e.children.isNotEmpty() -> runCatching { tilesOf(e).requestFocus() }
            // Already here: the menu closes and the page stays as it was.
            e.selected -> onClose()
            else -> { onClose(); e.onClick() }
        }
    }
    val held: (NavEntry) -> (() -> Unit)? = { e -> e.onLongClick?.let { l -> { onClose(); l() } } }
    // The first title in the pane's row (its titles, when it has no buttons: Home without sections).
    val firstTitle = remember { FocusRequester() }
    // ▶ from a line: its pane's first button (the one showing, on the page you're on), never whichever button is nearest;
    // without buttons, its first title; else nowhere.
    val toPane: (NavEntry) -> Modifier = { e ->
        Modifier.focusProperties {
            right = when {
                e.sections.isNotEmpty() || e.children.isNotEmpty() -> tilesOf(e)
                !e.preview.isEmpty && openTitle != null -> firstTitle
                else -> FocusRequester.Cancel
            }
        }
    }
    var inTiles by remember { mutableStateOf(false) }
    // Picked once per opening: the preview rows show a different handful of titles next time.
    val shuffle = remember { kotlin.random.Random.nextInt() }
    val searchFocus = remember { FocusRequester() }

    // Opening: the page dims and the card scales and fades up, quickly.
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(160)) }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Only the dimming fades; the card itself is solid from the first frame, so the page never shows through it.
        Box(Modifier.matchParentSize().graphicsLayer { alpha = appear.value }.background(if (black) Color.Black.copy(alpha = 0.8f) else dev.raven.tv.ui.theme.scrim(0.62f)))
        val cardWidth = min(maxWidth - 80.dp, 1040.dp)
        // Inside the TV's safe area (5 % at each edge), so no TV crops the list's last line.
        val cardHeight = maxHeight - maxHeight / 10
        val shape = RoundedCornerShape((dev.raven.tv.ui.theme.LocalThemeTokens.current.cornerLarge * 7 / 6).dp)
        val cardColour = if (black) Color.Black else androidx.tv.material3.MaterialTheme.colorScheme.background // the theme's ground
        Row(
            modifier
                .width(cardWidth)
                .height(cardHeight)
                .graphicsLayer { val s = 0.9f + 0.1f * appear.value; scaleX = s; scaleY = s }
                .clip(shape)
                .background(cardColour)
                // The theme's edge (Velvet's double line, Poster board's outline...); a black menu keeps its faint white one.
                .then(if (black) Modifier.border(1.dp, Color.White.copy(alpha = 0.18f), shape) else Modifier.surfaceEdge(dev.raven.tv.ui.theme.LocalThemeTokens.current, shape, dev.raven.core.look.DarkGlass.EDGE.map { Color(it) }))
                // Back in the tiles steps back to their line (the menu's own Back closes it from the list).
                .onPreviewKeyEvent { e ->
                    if (e.key != Key.Back || !inTiles) return@onPreviewKeyEvent false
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
                all.forEach { entry ->
                    StopLine(entry, paneShown = inTiles && entry.id == paneId, onClick = { choose(entry) }, onLongClick = held(entry),
                        modifier = Modifier.focusRequester(line(entry.id)).then(toPane(entry))
                            .then(if (entry == current) Modifier.focusRequester(menuFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) { paneId = entry.id; inTiles = false; tileId = entry.sections.firstOrNull { s -> s.selected }?.id } }
                            // Up from the first line: Search (not whichever of the two pills is nearer).
                            .then(if (entry == all.first() && onSearch != null) Modifier.focusProperties { up = searchFocus } else Modifier))
                }
            }
            // ---- The stop in focus ----
            // Anywhere on the right (buttons or titles): Back steps back to the line.
            Box(Modifier.weight(1f).fillMaxHeight().onFocusChanged { inTiles = it.hasFocus }) {
                if (pane != null) StopPane(
                    pane, cardColour, startTile.takeIf { pane == current },
                    tileId,
                    firstTile = firstTile, showingTile = showingTile,
                    lineFocus = line(pane.id),
                    onTile = { id -> tileId = id; inTiles = true },
                    onChoose = { action -> onClose(); action() },
                    held = held,
                    shuffle = shuffle,
                    openTitle = openTitle,
                    playTitle = playTitle,
                    rowFocus = firstTitle,
                )
            }
        }
    }
}

/**
 * The right side for [entry], in three bands so nothing sits over the picture:
 *
 * - On top, on the card's own ground: the name and readout, then the buttons. A page's sections in
 *   one row; a group's pages in one row and, under it, the sections of the page in focus there (the
 *   same two rows however many pages the group holds). OK on a page opens it; on a section, that.
 * - The picture: the focused title's, else the first title's; the page's own only where it has no titles.
 * - What's waiting there (core `MenuPreview`: in progress, next up, recently added, then a few picked
 *   at random), from what was last loaded for the page or section in focus. Down from the buttons
 *   reaches them; OK opens the title's page ([openTitle]; without it they only show), Play plays it ([playTitle]).
 *
 * [showing] is the section the page shows (▶ from its line goes there); [focusedTile] the button in focus.
 */
@Composable
private fun StopPane(
    entry: NavEntry,
    cardColour: Color,
    showing: String?,
    focusedTile: String?,
    firstTile: FocusRequester,
    showingTile: FocusRequester,
    lineFocus: FocusRequester,
    onTile: (String) -> Unit,
    onChoose: (() -> Unit) -> Unit,
    held: (NavEntry) -> (() -> Unit)?,
    /** This opening's shuffle: the titles picked at random change each time the menu opens. */
    shuffle: Int,
    openTitle: ((dev.raven.core.model.MediaItem) -> Unit)?,
    playTitle: ((dev.raven.core.model.MediaItem) -> Unit)?,
    /** The row's first title (▶ from a line with no buttons, ▼ from the buttons). */
    rowFocus: FocusRequester,
) {
    val server = dev.raven.tv.ui.pages.LocalTvContainer.current?.server
    val group = entry.children.isNotEmpty()
    val tileNow = focusedTile ?: showing
    // A group's page in focus (its own button, or one of its sections), else the one showing, else the first.
    val member = if (!group) null else entry.children.firstOrNull { m -> tileNow == m.id || tileNow?.startsWith("${m.id}/") == true }
        ?: entry.children.firstOrNull { it.selected } ?: entry.children.first()
    val pages = entry.children.map { m -> PaneTile(groupTileId(m, null), m.label, null, m.selected, m.preview, m.onClick, held(m)) }
    val sections = if (member != null) member.sections.map { sec -> PaneTile(groupTileId(member, sec), sec.label, sec.detail, sec.selected && member.selected, sec.preview, sec.onClick, held(member)) }
        else entry.sections.map { sec -> PaneTile(sec.id, sec.label, sec.detail, sec.selected, sec.preview, sec.onClick, null) }
    val allTiles = pages + sections
    val inFocus = allTiles.firstOrNull { it.id == tileNow }
    // The titles: the button in focus's, else its page's, else the stop's as a whole.
    val empty = dev.raven.core.pages.MenuPreview.Pool()
    val pool = (inFocus?.preview ?: empty).or(member?.preview ?: empty).or(entry.preview).or(sections.firstOrNull()?.preview ?: empty)
    val heading = when {
        inFocus != null && !inFocus.preview.isEmpty -> inFocus.label
        member != null && !member.preview.isEmpty -> member.label
        else -> entry.label
    }
    val picks = remember(pool, inFocus?.id, shuffle) { pool.pick(PreviewCount, shuffle xor (inFocus?.id ?: entry.id).hashCode()) }
    val safe = dev.raven.tv.ui.partners.spoilerSafe(picks.map { it.item })
    // The title in focus in the row (by id), for the picture and the line over the row.
    var cardFocus by remember(entry.id) { mutableStateOf<String?>(null) }
    val focusedPick = picks.indexOfFirst { it.item.id == cardFocus }.takeIf { it >= 0 }
    val pageArt = member?.art ?: entry.art
    // The title in focus's picture, else the first title's (what's waiting there, not the library's
    // own fixed artwork); the page's own picture only where it has no titles to show.
    val pictureItem = focusedPick?.let { picks[it].item } ?: picks.firstOrNull()?.item
    val picture = pictureItem?.let { server?.backdropUrl(it) } ?: pageArt
    val canOpen = picks.isNotEmpty() && openTitle != null && server != null

    Column(
        Modifier.fillMaxSize()
            .padding(start = 18.dp, end = CardPadding, top = CardPadding, bottom = CardPadding)
            // Leaving the pane: the picture and the line go back to the page's.
            .onFocusChanged { if (!it.hasFocus) cardFocus = null }
            // Off the pane's start goes back to the stop's line on the left.
            .focusProperties {
                @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                exit = { d -> if (d == FocusDirection.Left) lineFocus else FocusRequester.Default }
            }
            .focusGroup(),
    ) {
        // ---- The name, the readout and the buttons, on the card's own ground ----
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(4.dp).height(32.dp).background(MaterialTheme.colorScheme.secondary, RoundedCornerShape(2.dp)))
            Text(entry.label, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            val readout = entry.readout ?: member?.readout ?: entry.children.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.menu_popup_inside_count, it.size) }
            if (readout != null) Text(readout, style = Mono(), color = Color.White.copy(alpha = 0.62f), maxLines = 1)
        }
        Spacer(Modifier.height(8.dp))
        if (allTiles.isEmpty()) Text(
            if (isComingUp(entry)) stringResource(R.string.menu_popup_ok_opens_calendar) else stringResource(R.string.menu_popup_ok_opens, entry.label), style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.62f), modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
        ) else {
            val pills: @Composable (List<PaneTile>, Boolean) -> Unit = { tiles, toRow ->
                PillRow {
                    tiles.forEach { t ->
                        SectionPill(
                            t.label, selected = t.selected,
                            onClick = { onChoose(t.onClick) },
                            onLongClick = t.onLongClick,
                            modifier = Modifier
                                .then(if (t == allTiles.first()) Modifier.focusRequester(firstTile) else Modifier)
                                .then(if (t.id == showing) Modifier.focusRequester(showingTile) else Modifier)
                                .onFocusChanged { if (it.isFocused) { onTile(t.id); cardFocus = null } }
                                // Down from the last row of buttons: into the titles, at their start.
                                .then(if (toRow && canOpen) Modifier.focusProperties { down = rowFocus } else Modifier),
                        )
                    }
                }
            }
            if (group) pills(pages, sections.isEmpty())
            // A group's second row keeps its place while the page in focus has no sections, so nothing moves (none kept where no page has any: More).
            if (sections.isNotEmpty()) pills(sections, true) else if (entry.children.any { it.sections.isNotEmpty() }) Spacer(Modifier.height(PillHeight + 8.dp))
        }
        Spacer(Modifier.height(10.dp))

        // ---- The picture, with nothing over it ----
        // Nothing to picture (a page without titles, or none loaded yet): the same band says what's
        // there, with its icon and a line of words, so the card never stands empty.
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.04f))) {
            val week = (member ?: entry).takeIf(::isComingUp)?.let { dev.raven.tv.ui.pages.LocalTvContainer.current }
            // Coming up: the next seven days, in place of a picture.
            if (week != null) ComingUpDays(week, lines = 6, dayWidth = 130.dp, modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp))
            else if (picture == null) AboutStop(entry, member.takeIf { focusedTile != null })
            else androidx.compose.animation.Crossfade(picture to pictureItem, animationSpec = tween(300), label = "menuPicture") { (url, item) ->
                AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(if (item != null) Modifier.spoilerBlur(item) else Modifier))
            }
        }

        // ---- What's waiting there ----
        if (picks.isNotEmpty() && server != null) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val label = if (focusedPick != null) {
                    val p = picks[focusedPick]
                    val why = when (p.why) {
                        dev.raven.core.pages.MenuPreview.Why.IN_PROGRESS -> stringResource(R.string.menu_preview_in_progress)
                        dev.raven.core.pages.MenuPreview.Why.NEXT_UP -> stringResource(R.string.menu_preview_next_up)
                        dev.raven.core.pages.MenuPreview.Why.RECENT -> stringResource(R.string.menu_preview_recent)
                        dev.raven.core.pages.MenuPreview.Why.PICKED -> null
                    }
                    val name = safe[focusedPick].let { it.seriesName ?: it.name }
                    if (why != null) stringResource(R.string.menu_preview_why_title, why, name) else name
                } else stringResource(R.string.menu_popup_in_section, heading)
                Text(
                    label.uppercase(), style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                // The section in focus's count ("14 rows"), when known.
                inFocus?.detail?.takeIf { focusedPick == null }?.let { Text(it, style = Mono(), color = Color.White.copy(alpha = 0.5f), maxLines = 1) }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth()
                    // Into the row from above: its first title.
                    .focusProperties {
                        @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                        enter = { rowFocus }
                    }
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                picks.forEachIndexed { i, p ->
                    PreviewCard(
                        safe[i], server.imageUrlWide(p.item), p.why == dev.raven.core.pages.MenuPreview.Why.IN_PROGRESS,
                        onClick = openTitle?.let { open -> { onChoose { open(p.item) } } },
                        modifier = Modifier.weight(1f)
                            .then(if (i == 0) Modifier.focusRequester(rowFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) cardFocus = p.item.id }
                            .then(if (openTitle != null) Modifier.onPlayKey(playTitle?.let { play -> { onChoose { play(p.item) } } }) else Modifier)
                            .then(if (i == picks.lastIndex) Modifier.focusProperties { right = FocusRequester.Cancel } else Modifier),
                    )
                }
                repeat(PreviewCount - picks.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * What a stop is, where it has no picture and no titles to show: its icon (a group's, those of the
 * pages in it, or the one in focus, [member]) over a line of words ([NavEntry.about]).
 */
@Composable
private fun AboutStop(entry: NavEntry, member: NavEntry?) {
    val about = member ?: entry
    val icons = if (member == null && entry.children.isNotEmpty()) entry.children.take(AboutIcons) else listOf(about)
    Column(
        Modifier.fillMaxSize().padding(horizontal = 40.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            icons.forEach { StopIcon(it, Modifier.size(if (icons.size == 1) 72.dp else 48.dp), tint = Color.White.copy(alpha = 0.3f)) }
        }
        about.about?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.7f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/** How many of a group's pages [AboutStop] draws. */
private const val AboutIcons = 6

/** A title's wide picture for the preview row: an episode's still, else its thumb or backdrop, else its poster. */
private fun dev.raven.core.MediaServer.imageUrlWide(item: dev.raven.core.model.MediaItem): String? =
    if (item.isEpisode) imageUrl(item, dev.raven.core.model.ImageKind.PRIMARY, 360)
    else imageUrl(item, dev.raven.core.model.ImageKind.THUMB, 360) ?: backdropUrl(item, 640) ?: imageUrl(item, dev.raven.core.model.ImageKind.PRIMARY, 360)

/** One title in the preview row: its wide picture (a bar for how far in), said by its spoken title; OK opens it. */
@Composable
private fun PreviewCard(item: dev.raven.core.model.MediaItem, url: String?, inProgress: Boolean, onClick: (() -> Unit)?, modifier: Modifier) {
    val content: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.06f))) {
            if (url != null) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item))
            val done = item.user.playedPercentage?.toFloat()?.div(100f)?.takeIf { inProgress && it > 0f }
            if (done != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.5f))) {
                Box(Modifier.fillMaxWidth(done.coerceIn(0f, 1f)).fillMaxHeight().background(MaterialTheme.colorScheme.secondary))
            }
        }
    }
    val shaped = modifier.aspectRatio(16f / 9f)
    if (onClick == null) Box(shaped.clip(RoundedCornerShape(8.dp))) { content() }
    else Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        border = ClickableSurfaceDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, Color.White))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        modifier = shaped.semantics { contentDescription = item.spokenTitle },
    ) { content() }
}

/** A tile on the popup's right: a section (or, in a group, a page's section or the page itself). */
private data class PaneTile(
    val id: String,
    val label: String,
    val detail: String?,
    val selected: Boolean,
    val preview: dev.raven.core.pages.MenuPreview.Pool,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)?,
)

private data class PreviewOf(val label: String, val titles: List<dev.raven.core.model.MediaItem>)

/** A group's tile id: its page and section (unique across the group's pages), or the page alone. */
private fun groupTileId(member: NavEntry, section: NavSection?) = if (section == null) member.id else "${member.id}/${section.id}"

@Composable
private fun Mono() = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace)

/** More's line in the pop-up (not a stop of its own: it stands for the stops kept in More). */
private const val POPUP_MORE = "popup:more"

/**
 * One line of the menu: icon and words (never the icon alone), the current page marked by its dot; a
 * group (and More) an arrow. [paneShown]: focus is on the right, among this line's own buttons.
 */
@Composable
private fun StopLine(entry: NavEntry, paneShown: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.secondary
    val hereState = stringResource(R.string.menu_popup_you_are_here)
    val inside = if (entry.children.isNotEmpty()) stringResource(R.string.menu_popup_inside_count, entry.children.size) else null
    val state = listOfNotNull(hereState.takeIf { entry.selected }, inside).joinToString(", ").ifEmpty { null }
    // Focus fills a line brightly; the line whose buttons have focus, quietly. The page you're on is only the dot and brighter words.
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(dev.raven.tv.ui.theme.pillShape()),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (paneShown) Color.White.copy(alpha = 0.16f) else Color.Transparent,
            contentColor = if (entry.selected || paneShown) Color.White else Color.White.copy(alpha = 0.78f),
            focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseSurface,
            focusedContentColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        modifier = modifier.fillMaxWidth().height(RowHeight).semantics { if (state != null) stateDescription = state },
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(8.dp).background(if (entry.selected) accent else Color.Transparent, CircleShape))
            StopIcon(entry, Modifier.size(22.dp))
            Text(stopLabel(entry), style = MaterialTheme.typography.titleSmall.let { if (entry.selected) it.copy(fontWeight = FontWeight.Bold) else it }, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            // A group (and More) opens onto its stops: an arrow, its count said rather than shown.
            if (entry.children.isNotEmpty()) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(22.dp).graphicsLayer { alpha = 0.7f })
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
        shape = ClickableSurfaceDefaults.shape(dev.raven.tv.ui.theme.pillShape()),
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
        shape = ClickableSurfaceDefaults.shape(dev.raven.tv.ui.theme.pillShape()),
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
