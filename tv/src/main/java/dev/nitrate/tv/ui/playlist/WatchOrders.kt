package dev.nitrate.tv.ui.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButtonDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.AppContainer
import dev.nitrate.android.playlists.WatchOrdersState
import dev.nitrate.android.playlists.rememberWatchOrders
import dev.nitrate.android.words.text
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playlists.WatchOrder
import dev.nitrate.core.playlists.WatchOrderShelf
import dev.nitrate.showviews.look.LookColours
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.home.onGloballyPositionedBounds
import dev.nitrate.tv.ui.lists.AnchoredPanel
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.theme.OutlinedButton
import dev.nitrate.tv.ui.theme.ThemedSwitch
import kotlinx.coroutines.delay

/** Opens the user's watch orders; null where there are none to open (a test's page on its own). */
val LocalOpenWatchOrders = staticCompositionLocalOf<(() -> Unit)?> { null }

/** A numbered list: a watch order (Material "Format list numbered", Apache 2.0). */
val OrderedIcon: ImageVector by lazy {
    ImageVector.Builder("Ordered", 24.dp, 24.dp, 24f, 24f).addPath(
        PathParser().parsePathString("M2,17h2v0.5H3v1h1v0.5H2v1h3v-4H2v1zM3,8h1V4H2v1h1v3zM2,11h1.8L2,13.1v0.9h3v-1H3.2L5,10.9V10H2v1zM7,5v2h14V5H7zM7,19h14v-2H7v2zM7,13h14v-2H7v2z").toNodes(),
        fill = SolidColor(Color.White),
    ).build()
}

/** The user's playlist of this order, as a page opens it. */
internal fun WatchOrder.playlist(): MediaItem? = playlistId?.let { MediaItem(it, name, ItemKind.PLAYLIST) }

/**
 * On a franchise's page: "Watch orders", which opens the orders its titles can be watched in beside the
 * button; OK on one follows it and opens its playlist. Not there when it has none, nor in Easy mode.
 */
@Composable
internal fun WatchOrdersButton(collectionId: String, glass: Boolean, onOpen: (MediaItem) -> Unit) {
    val container = dev.nitrate.tv.ui.pages.LocalTvContainer.current ?: return
    val state = rememberWatchOrders(container.server, container.playlists, collectionId, on = !LocalDisplayPrefs.current.easyMode)
    if (state.orders.isNullOrEmpty()) return
    var open by remember { mutableStateOf(false) }
    var closed by remember { mutableIntStateOf(0) }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var focused by remember { mutableStateOf(false) }
    val own = remember { FocusRequester() }
    OutlinedButton(
        onClick = { open = true },
        modifier = Modifier.focusRequester(own).onFocusChanged { focused = it.isFocused }.onGloballyPositionedBounds { anchor = it }
            .then(if (glass) Modifier.height(dev.nitrate.tv.ui.details.ButtonHeight) else Modifier),
        colors = if (glass) OutlinedButtonDefaults.colors(containerColor = LookColours.ButtonGlass, contentColor = Color.White) else OutlinedButtonDefaults.colors(),
        border = if (glass) dev.nitrate.tv.ui.theme.glassEdge() else dev.nitrate.tv.ui.theme.themedOutline(),
        // A height of its own (glass): no padding above and below, and the words in its middle.
        contentPadding = if (glass) PaddingValues(start = 16.dp, end = 20.dp) else OutlinedButtonDefaults.ContentPadding,
    ) {
        Row(if (glass) Modifier.fillMaxHeight() else Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(OrderedIcon, null, Modifier.size(20.dp))
            Text(stringResource(R.string.orders_title))
        }
    }
    if (open) AnchoredPanel(anchor, { open = false; closed += 1 }, width = 420) { OrdersPanel(state) { open = false; it.playlist()?.let(onOpen) } }
    // Focus back on it, asked until it has it: its window takes focus a moment after the panel's closes.
    LaunchedEffect(closed) {
        if (closed == 0) return@LaunchedEffect
        repeat(30) { delay(40); if (focused) return@LaunchedEffect; runCatching { own.requestFocus() } }
    }
}

@Composable
private fun OrdersPanel(state: WatchOrdersState, onOpen: (WatchOrder) -> Unit) {
    val first = remember { FocusRequester() }
    var at by remember { mutableIntStateOf(0) }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        state.error?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
        WatchOrderShelf.first(state.orders.orEmpty()).forEachIndexed { i, order ->
            OrderLine(order, state, onOpen, Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier), about = at == i) { at = i }
        }
    }
    TakeFocus(first)
}

/** What OK on [order] does, said where it's focused. */
@Composable
private fun okSays(order: WatchOrder, state: WatchOrdersState): String = stringResource(
    when {
        state.working == order.name -> R.string.orders_making
        order.following -> R.string.orders_ok_open
        order.before -> R.string.orders_ok_again
        else -> R.string.orders_ok_follow
    },
)

/** One order: its cover, name and size; with [about], what it is and what OK does. OK follows it, or opens its playlist once followed. */
@Composable
private fun OrderLine(order: WatchOrder, state: WatchOrdersState, onOpen: (WatchOrder) -> Unit, modifier: Modifier = Modifier, about: Boolean = false, onFocus: () -> Unit = {}) = DenseListItem(
    selected = false,
    onClick = { if (order.following) onOpen(order) else state.follow(order, true) { if (it.playlistId != null) onOpen(it) } },
    modifier = modifier.onFocusChanged { if (it.isFocused) onFocus() },
    leadingContent = { OrderCover(order.cover) },
    headlineContent = {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(order.name, Modifier.weight(1f, fill = false))
            if (order.recommended) RecommendedPill()
        }
    },
    supportingContent = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text((order.progress?.let(::listOf) ?: order.facts).map { it.text() }.joinToString("  ·  "))
            if (about) {
                order.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text(okSays(order, state), style = MaterialTheme.typography.labelMedium)
            }
        }
    },
    trailingContent = if (order.following) ({
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
            Text(stringResource(R.string.orders_following))
        }
    }) else null,
)

/** An order's own cover (text and shapes), or the mark every order has. */
@Composable
internal fun OrderCover(cover: String?, size: Int = 48) = Box(Modifier.size(size.dp).clip(RoundedCornerShape(6.dp)).background(LookColours.ButtonGlass), contentAlignment = Alignment.Center) {
    Icon(OrderedIcon, null, Modifier.size((size / 2.2f).dp), tint = Color.White.copy(alpha = 0.8f))
    if (cover != null) AsyncImage(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
}

/** A quiet heading among a page's lines. */
@Composable
internal fun OrderHeading(text: String) = Text(
    text, Modifier.padding(start = 12.dp, top = 18.dp, bottom = 4.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** The page's far side: about what's focused, in the glass every panel has. */
@Composable
internal fun AboutPane(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(16.dp)).background(LookColours.ButtonGlass).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) { content() }

/** Your watch orders: those followed, those followed before (their place kept), how the playlists begin in other apps, and all the others. */
@Composable
fun WatchOrdersScreen(container: AppContainer, onOpen: (MediaItem) -> Unit) {
    val state = rememberWatchOrders(container.server, container.playlists)
    val open: (WatchOrder) -> Unit = { it.playlist()?.let(onOpen) }
    val first = remember { FocusRequester() }
    var at by remember { mutableStateOf<String?>(null) }
    val orders = state.orders
    val shelf = WatchOrderShelf.of(orders.orEmpty())
    val top = (shelf.following + shelf.before).firstOrNull()?.name
    Row(Modifier.fillMaxSize().padding(horizontal = 46.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item { Text(stringResource(R.string.orders_yours_title), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.headlineMedium) }
            state.error?.let { item { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) } }
            if (orders == null) return@LazyColumn
            if (orders.isEmpty()) { item { Text(stringResource(R.string.orders_none), Modifier.padding(12.dp)) }; return@LazyColumn }
            item { OrderHeading(stringResource(R.string.orders_you_follow)) }
            if (shelf.following.isEmpty()) item { Text(stringResource(R.string.orders_you_follow_none), Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            fun lines(list: List<WatchOrder>) = items(list, key = { it.name }) { order ->
                OrderLine(order, state, open, Modifier.fillMaxWidth().then(if (order.name == top) Modifier.focusRequester(first) else Modifier)) { at = order.name }
            }
            lines(shelf.following)
            if (shelf.before.isNotEmpty()) { item { OrderHeading(stringResource(R.string.orders_before)) }; lines(shelf.before) }
            item { OrderHeading(stringResource(R.string.orders_other_apps)) }
            item {
                DenseListItem(
                    selected = false, onClick = { state.changeStart(!state.startAtNext) },
                    modifier = Modifier.fillMaxWidth().then(if (top == null) Modifier.focusRequester(first) else Modifier).onFocusChanged { if (it.isFocused) at = null },
                    headlineContent = { Text(stringResource(R.string.orders_start_next)) },
                    supportingContent = { Text(stringResource(R.string.orders_start_next_note)) },
                    trailingContent = { ThemedSwitch(checked = state.startAtNext, onCheckedChange = null) },
                )
            }
            if (shelf.others.isNotEmpty()) { item { OrderHeading(stringResource(R.string.orders_all)) }; lines(shelf.others) }
        }
        val about = orders?.firstOrNull { it.name == at }
        Box(Modifier.width(330.dp).fillMaxHeight().padding(vertical = 32.dp)) {
            if (about != null) AboutPane(Modifier.fillMaxWidth()) {
                Text(about.name, style = MaterialTheme.typography.titleLarge)
                if (about.recommended) RecommendedPill()
                Text(about.facts.map { it.text() }.joinToString("  ·  "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                about.description?.let { Text(it) }
                Text(okSays(about, state), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (!orders.isNullOrEmpty()) TakeFocus(first)
}
