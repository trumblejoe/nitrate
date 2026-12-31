package dev.raven.tv.ui.partners

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.raven.android.words.text
import dev.raven.core.model.MediaItem
import dev.raven.core.partners.TogetherTab
import dev.raven.core.partners.WatchPartners
import dev.raven.showviews.PersonInk
import dev.raven.showviews.look.LookColours
import dev.raven.showviews.personColour
import dev.raven.tv.ui.components.LocalGroupStandings
import dev.raven.tv.R

/**
 * The names above a row (Watching together's groups; the user's watchlists), each with its one status, and who is
 * in the group shown. Moving along the names shows that one's cards below as it goes; ▼ goes to them ([toCards]),
 * past the people, who are only there to read. OK opens the group's or list's page, holding a group's offers the
 * group's own choices, a list's its own.
 */
@Composable
internal fun GroupNames(
    names: dev.raven.showviews.RowNames,
    /** The card in use: the people say where each of them is on it. */
    item: MediaItem?,
    /** Takes the name of the group shown. */
    requester: FocusRequester,
    onFocused: (Boolean) -> Unit,
    toCards: () -> Unit,
    /** The row's own Customize, offered with a held list's choices. */
    customize: () -> Unit,
    modifier: Modifier = Modifier,
    /** Room at each end of the line, which runs to the screen's edge. */
    edge: Dp,
) {
    val tabs = names.tabs
    val shown = names.shown
    Column(modifier.fillMaxWidth()) {
        val state = rememberLazyListState()
        KeepInView(state, tabs, shown)
        LazyRow(
            state = state, contentPadding = PaddingValues(horizontal = (edge - NamePad).coerceAtLeast(0.dp), vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(NameGap),
            modifier = Modifier.onFocusChanged { onFocused(it.hasFocus) }.onPreviewKeyEvent { e ->
                if (e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) toCards()
                true
            },
        ) {
            itemsIndexed(tabs, key = { _, t -> t.id }) { _, tab ->
                val chosen = tab.id == shown.id
                Surface(
                    onClick = { if (!names.open(tab)) toCards() },
                    onLongClick = names.hold?.let { hold -> { hold(tab, customize) } },
                    shape = ClickableSurfaceDefaults.shape(MaterialTheme.shapes.small),
                    colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, contentColor = Color.White, focusedContainerColor = LookColours.ButtonGlass, focusedContentColor = Color.White),
                    border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = MaterialTheme.shapes.small)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    modifier = Modifier.then(if (chosen) Modifier.focusRequester(requester) else Modifier)
                        .onFocusChanged { if (it.isFocused && !chosen) names.choose(tab) }.semantics { selected = chosen },
                ) { NameWords(tab, chosen) }
            }
        }
        if (names.hasPeople) GroupPeople(shown, item, Modifier.padding(start = edge, end = edge, top = 6.dp, bottom = 8.dp)) else Spacer(Modifier.height(8.dp))
    }
}

/**
 * The names over full-screen artwork, there only while one is being chosen: one line on dark glass where the
 * caption's label was, the shown one bright. Only drawn: the page itself takes the keys. A name waiting on the user
 * (an invite, a session live now) has a dot.
 */
@Composable
internal fun GroupNamesOnArt(names: dev.raven.showviews.RowNames, modifier: Modifier = Modifier) {
    NamesLine(names, modifier) { _, chosen, words ->
        Box((if (chosen) Modifier.background(Color.White, MaterialTheme.shapes.small) else Modifier).semantics(mergeDescendants = true) { selected = chosen }) { words() }
    }
}

/**
 * [GroupNamesOnArt] where the names take focus themselves (a row with its cards hidden): always there to take it,
 * seen and read out only once they have ([open]). ▼ and [GroupNamesStayMs] with nothing pressed go back to the title.
 */
@Composable
internal fun GroupNamesOnArtFocusable(
    names: dev.raven.showviews.RowNames, open: Boolean, requester: FocusRequester, onFocused: (Boolean) -> Unit, toCards: () -> Unit, customize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var presses by remember { mutableIntStateOf(0) }
    NamesGoByThemselves(open, presses, toCards)
    NamesLine(
        names,
        modifier.alpha(if (open) 1f else 0f).then(if (open) Modifier else Modifier.clearAndSetSemantics {}).onFocusChanged { onFocused(it.hasFocus) }.onPreviewKeyEvent { e ->
            presses++
            if (e.key != Key.DirectionDown) return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyDown) toCards()
            true
        },
    ) { tab, chosen, words ->
        Surface(
            onClick = { if (!names.open(tab)) toCards() },
            onLongClick = names.hold?.let { hold -> { hold(tab, customize) } },
            shape = ClickableSurfaceDefaults.shape(MaterialTheme.shapes.small),
            colors = ClickableSurfaceDefaults.colors(containerColor = if (chosen) Color.White else Color.Transparent, focusedContainerColor = Color.White, pressedContainerColor = Color.White),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            modifier = Modifier.then(if (chosen) Modifier.focusRequester(requester) else Modifier)
                .onFocusChanged { if (it.isFocused && !chosen) names.choose(tab) }.semantics { selected = chosen },
        ) { words() }
    }
}

@Composable
private fun NamesLine(names: dev.raven.showviews.RowNames, modifier: Modifier, name: @Composable (tab: TogetherTab, chosen: Boolean, words: @Composable () -> Unit) -> Unit) {
    val state = rememberLazyListState()
    KeepInView(state, names.tabs, names.shown)
    LazyRow(
        state = state, userScrollEnabled = false, horizontalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(3.dp),
        modifier = modifier.background(LookColours.ButtonGlass, MaterialTheme.shapes.small),
    ) {
        itemsIndexed(names.tabs, key = { _, t -> t.id }) { _, tab ->
            val chosen = tab.id == names.shown.id
            name(tab, chosen) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tab.name.text(), fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = if (chosen) Color.Black else Color.White.copy(alpha = 0.86f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 240.dp))
                    if (tab.urgent) {
                        val says = tab.status.text()
                        Box(Modifier.size(7.dp).background(if (chosen) Color.Black else MaterialTheme.colorScheme.primary, CircleShape).semantics { contentDescription = says })
                    }
                }
            }
        }
    }
}

/** [close]s the names over artwork once nothing has been pressed ([presses]) for a while; never while a screen reader is reading them out. */
@Composable
internal fun NamesGoByThemselves(open: Boolean, presses: Int, close: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val reader = remember { (context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true }
    val go by rememberUpdatedState(close)
    LaunchedEffect(open, presses) {
        if (!open || reader) return@LaunchedEffect
        kotlinx.coroutines.delay(GroupNamesStayMs)
        go()
    }
}

/** What a caption over full-screen artwork calls its [row]: the name shown; the user's own needs the row's name too. */
@Composable
internal fun shownNameOf(row: dev.raven.core.rows.MediaRow, names: dev.raven.showviews.RowNames?): String {
    val rowName = row.title.text()
    val shown = names?.shown ?: return rowName
    return if (shown.id == dev.raven.core.partners.WatchlistTabs.OWN) stringResource(R.string.full_art_row_of, rowName, shown.name.text()) else shown.name.text()
}

/** The line under that name: another of the [names] waiting on the user ("Horror Club · Jane invited you"); null: none is. */
@Composable
internal fun waitingElsewhere(names: dev.raven.showviews.RowNames?): String? =
    names?.let { dev.raven.core.partners.TogetherTabs.elsewhere(it.tabs, it.shown) }?.let { stringResource(R.string.full_art_elsewhere, it.name.text(), it.status.text()) }

/** The chosen name scrolled into sight, wherever it was chosen from. */
@Composable
private fun KeepInView(state: androidx.compose.foundation.lazy.LazyListState, tabs: List<TogetherTab>, shown: TogetherTab) {
    val at = tabs.indexOfFirst { it.id == shown.id }
    LaunchedEffect(at) {
        val seen = state.layoutInfo
        val whole = seen.visibleItemsInfo.any { it.index == at && it.offset >= 0 && it.offset + it.size <= seen.viewportEndOffset }
        if (at >= 0 && !whole) state.scrollToItem(at)
    }
}

@Composable
private fun NameWords(tab: TogetherTab, chosen: Boolean) {
    Column(Modifier.width(IntrinsicSize.Max).widthIn(max = 260.dp).padding(horizontal = NamePad, vertical = 5.dp)) {
        Text(tab.name.text(), fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = if (chosen) 1f else 0.74f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            tab.status.text(), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (tab.bright) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = if (chosen) 0.88f else 0.66f),
        )
        Box(Modifier.padding(top = 3.dp).fillMaxWidth().height(2.dp).background(if (chosen) Color.White else Color.Transparent, CircleShape))
    }
}

/** Who is in the group shown, each with where they are on [item]: to read, never a stop for the D-pad. */
@Composable
private fun GroupPeople(shown: TogetherTab, item: MediaItem?, modifier: Modifier) {
    val places = item?.watchGroupId?.let { WatchPartners.places(item, it, shown.people, LocalGroupStandings.current) }.orEmpty()
    // The room kept as the groups change, so the cards under it never move.
    Row(modifier.height(24.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        shown.people.take(PeopleShown).forEach { who ->
            Row(
                Modifier.height(24.dp).background(LookColours.ButtonGlass, CircleShape).padding(start = 3.dp, end = 10.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(18.dp).background(personColour(who.name), CircleShape).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                    Text(who.name.take(1).uppercase(), color = PersonInk, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 14.sp)
                }
                Text(who.name, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
                places[who.id]?.let { Text(it.text(), fontSize = 14.sp, lineHeight = 18.sp, color = Color.White.copy(alpha = 0.78f), maxLines = 1) }
            }
        }
        val more = shown.people.size - PeopleShown
        if (more > 0) Text(dev.raven.core.words.words("partners_says_more", more).text(), fontSize = 14.sp, color = Color.White.copy(alpha = 0.78f), maxLines = 1)
        Spacer(Modifier.width(0.dp))
    }
}

/** More people than this are counted. */
private const val PeopleShown = 5
private val NamePad = 10.dp
private val NameGap = 6.dp

/** The room the one line of names takes over full-screen artwork ([GroupNamesOnArt]), with the gap to the caption. */
internal val GroupNamesLine = 46.dp

/** With nothing pressed for this long, the names over full-screen artwork go and the caption's label is back. */
internal const val GroupNamesStayMs = 6_000L
