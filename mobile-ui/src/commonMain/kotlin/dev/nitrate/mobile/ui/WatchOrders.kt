package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.android.playlists.WatchOrdersState
import dev.nitrate.android.playlists.rememberWatchOrders
import dev.nitrate.android.words.text
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playlists.WatchOrder
import dev.nitrate.core.playlists.WatchOrderShelf
import dev.nitrate.mobile.ui.res.*
import dev.nitrate.showviews.look.LookColours
import org.jetbrains.compose.resources.stringResource

/** Opens the user's playlist of [order]. */
internal fun AppActions.openOrder(order: WatchOrder) {
    val id = order.playlistId ?: return
    open(MediaItem(id, order.name, ItemKind.PLAYLIST))
}

/**
 * On a franchise's page: "Watch orders", which opens the orders its titles can be watched in, each with
 * Follow. Not there when it has none, nor in Easy mode.
 */
@Composable
internal fun WatchOrdersButton(actions: AppActions, collectionId: String) {
    val state = rememberWatchOrders(actions.server, actions.container.playlists, collectionId, on = !LocalDisplayPrefs.current.easyMode)
    if (state.orders.isNullOrEmpty()) return
    var open by remember { mutableStateOf(false) }
    RoundAction(NitrateIcons.Ordered, stringResource(Res.string.orders_title), onClick = { open = true })
    if (open) WatchOrdersSheet(state, onOpen = { open = false; actions.openOrder(it) }) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchOrdersSheet(state: WatchOrdersState, onOpen: (WatchOrder) -> Unit, onDismiss: () -> Unit) {
    NitrateSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(stringResource(Res.string.orders_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            WatchOrderShelf.first(state.orders.orEmpty()).forEach { OrderEntry(it, state, onOpen) }
        }
    }
}

/** One order to choose: its cover, what it is, and Follow (or its playlist, once followed). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrderEntry(order: WatchOrder, state: WatchOrdersState, onOpen: (WatchOrder) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    OrderCover(order.cover)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(order.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (order.recommended) RecommendedPill()
        }
        Text(
            (order.facts + listOfNotNull(order.progress)).map { it.text() }.joinToString("  ·  "),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        order.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        OrderButton(order, state, Modifier.padding(top = 4.dp), bright = order.recommended, onOpen)
    }
}

/** Follow, Follow again or Open playlist, saying which order it is for to a screen reader; the playlist opens once it is made. */
@Composable
internal fun OrderButton(order: WatchOrder, state: WatchOrdersState, modifier: Modifier = Modifier, bright: Boolean = false, onOpen: (WatchOrder) -> Unit) {
    val making = state.working == order.name
    val said = stringResource(when { making -> Res.string.orders_making_said; order.following -> Res.string.orders_open_said; else -> Res.string.orders_follow_said }, order.name)
    val fill = if (bright) LookColours.BrightFace else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Box(
        modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(fill)
            .clickable(enabled = state.working == null, role = Role.Button) { if (order.following) onOpen(order) else state.follow(order, true) { if (it.playlistId != null) onOpen(it) } }
            .semantics { contentDescription = said }.padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(
                when {
                    making -> Res.string.orders_making
                    order.following -> Res.string.orders_open_playlist
                    order.before -> Res.string.orders_follow_again
                    else -> Res.string.orders_follow
                },
            ),
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = if (bright) LookColours.BrightInk else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** An order's own cover (text and shapes), or the mark every order has. */
@Composable
internal fun OrderCover(cover: String?, modifier: Modifier = Modifier, size: Int = 72) = Box(
    modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).background(LookColours.ButtonGlass), contentAlignment = Alignment.Center,
) {
    Icon(NitrateIcons.Ordered, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size((size / 2.4f).dp))
    if (cover != null) AsyncImage(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
}

/** A quiet heading among lines. */
@Composable
internal fun OrderHeading(text: String) = Text(
    text, Modifier.padding(top = 20.dp, bottom = 4.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** A switch with what it does under its name; the whole line switches it. */
@Composable
internal fun NotedSwitch(label: String, note: String?, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    Switch(on, onCheckedChange = null, enabled = enabled)
}

/** One of the user's orders on a line: opened by a tap, with [end] beside it. */
@Composable
private fun OrderLine(order: WatchOrder, onOpen: (() -> Unit)?, end: (@Composable () -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onOpen) else Modifier).padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
) {
    OrderCover(order.cover, size = 56)
    Column(Modifier.weight(1f)) {
        Text(order.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text((order.progress ?: order.facts.first()).text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    end?.invoke()
}

/** Your watch orders: those followed, those followed before (with their place kept), all there are ([all]: that page), and how the playlists begin in other apps. */
@Composable
fun WatchOrdersScreen(actions: AppActions, all: Boolean = false) {
    val state = rememberWatchOrders(actions.server, actions.container.playlists)
    BackScaffold(stringResource(if (all) Res.string.orders_all else Res.string.orders_yours_title), onBack = { actions.nav.popBackStack() }) { padding ->
        val orders = state.orders
        when {
            orders == null && state.error != null -> Box(Modifier.padding(padding)) { ErrorMessage(state.error!!) }
            orders == null -> ListPlaceholder(Modifier.padding(padding))
            orders.isEmpty() -> Text(stringResource(Res.string.orders_none), Modifier.padding(padding).padding(ScreenPadding))
            all -> LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = orderPadding(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                items(WatchOrderShelf.first(orders), key = { it.name }) { OrderEntry(it, state, actions::openOrder) }
            }
            else -> OrdersPage(padding) {
                val shelf = WatchOrderShelf.of(orders)
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                OrderHeading(stringResource(Res.string.orders_you_follow))
                if (shelf.following.isEmpty()) Text(stringResource(Res.string.orders_you_follow_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                shelf.following.forEach { OrderLine(it, onOpen = { actions.openOrder(it) }) }
                if (shelf.before.isNotEmpty()) {
                    OrderHeading(stringResource(Res.string.orders_before))
                    shelf.before.forEach { OrderLine(it, onOpen = null) { OrderButton(it, state, onOpen = actions::openOrder) } }
                }
                Box(Modifier.padding(top = 12.dp)) { PlainLine(stringResource(Res.string.orders_all), orders.size.toString()) { actions.nav.navigate(WatchOrdersRoute(all = true)) } }
                OrderHeading(stringResource(Res.string.orders_other_apps))
                NotedSwitch(stringResource(Res.string.orders_start_next), stringResource(Res.string.orders_start_next_note), state.startAtNext, onChange = state::changeStart)
            }
        }
    }
}

/** A page of lines, no wider than reads well on a tablet or in a window. */
@Composable
internal fun OrdersPage(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) = Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 720.dp).fillMaxSize().fadingScroll().padding(start = ScreenPadding, end = ScreenPadding, top = 4.dp, bottom = 32.dp), content = content)
}

@Composable
internal fun orderPadding() = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 8.dp, bottom = bottomInset(24.dp))
