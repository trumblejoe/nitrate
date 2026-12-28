package dev.nitrate.tv.ui.channels

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.nitrate.android.viewmodel.ChannelsViewModel
import dev.nitrate.core.MediaServer
import dev.nitrate.core.channels.ChannelGuide
import dev.nitrate.core.channels.ChannelProgram
import dev.nitrate.core.channels.Channels
import dev.nitrate.core.livetv.Guide
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.lists.TvDialog
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private val PagePadding = 58.dp
private val ChannelColumn = 190.dp
private fun time(ms: Long) = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

/**
 * The household's channels on TV: a guide of the next three hours. Selecting a channel (or
 * what's on) tunes in: what's on plays from its beginning, then the rest of the lineup in order.
 * A later program can be watched from there on. With a watch group chosen in the page's pill
 * (Individual / Will), tuning in joins the channel live with them: where it has got to, in a
 * Live Group Session that goes from program to program. Programs are shows, films and franchises to
 * find something in, never named episodes: tuning in gives each person theirs. Admins hold OK on a
 * channel to edit it, and turn the channels made by themselves on or off at the page's foot.
 */
@Composable
fun ChannelsScreen(
    server: MediaServer,
    admin: Boolean,
    onPlayQueue: (List<String>) -> Unit,
    onEdit: (channelId: String?) -> Unit,
    /** The user's watch groups, to tune in with. */
    groups: List<dev.nitrate.core.partners.WatchGroup> = emptyList(),
    /** Tunes a group (its id) in to a channel (its id) live and plays it; returns what went wrong. */
    onTuneTogether: suspend (groupId: String, channelId: String) -> String? = { _, _ -> null },
    /** Offers joining a group already watching a channel. */
    onJoin: (dev.nitrate.core.partners.GroupWatchSession) -> Unit = {},
) {
    val vm = viewModel(key = "house-channels") { ChannelsViewModel(server) }
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf<Pair<ChannelGuide, ChannelProgram>?>(null) }
    var pickingEdit by remember { mutableStateOf(false) }
    var askingAutomatic by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val guides = state.guides
    val windowMs = ChannelsViewModel.WINDOW_MS
    val slots = (windowMs / Guide.SLOT_MS).toInt()
    // Back from the editor (or the player): the guide may have changed.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        vm.shown()
        onPauseOrDispose {}
    }
    var viewing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val company = dev.nitrate.core.channels.Channels.groupsToTuneInWith(groups).takeIf { state.withGroups }.orEmpty()
    val with = company.firstOrNull { it.id == viewing }
    fun tuneIn(g: ChannelGuide) {
        when {
            with != null -> scope.launch { vm.say(onTuneTogether(with.id, g.channel.id)) }
            else -> scope.launch { vm.tune(g.channel)?.let(onPlayQueue) }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 32.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Column(Modifier.padding(horizontal = PagePadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.channels_screen_title), style = MaterialTheme.typography.headlineMedium)
            }
        }
        item {
            Row(Modifier.padding(horizontal = PagePadding, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (company.isNotEmpty()) dev.nitrate.tv.ui.partners.ViewingChoice(company, with) { viewing = it }
                OutlinedButton(onClick = { vm.shift(-slots / 2) }, enabled = state.windowStartMs > Guide.windowStart(state.nowMs)) { Text(stringResource(R.string.channels_screen_earlier)) }
                OutlinedButton(onClick = { vm.shift(slots / 2) }) { Text(stringResource(R.string.channels_screen_later)) }
                if (admin) OutlinedButton(onClick = { onEdit(null) }) { Text(stringResource(R.string.channels_screen_new)) }
                // The visible way to what holding OK on a channel does.
                if (admin && guides.orEmpty().any { !it.channel.personal }) OutlinedButton(onClick = { pickingEdit = true }) { Text(stringResource(R.string.channels_screen_edit_a_channel)) }
                Text("${time(state.windowStartMs)} – ${time(state.windowStartMs + windowMs)}", style = MaterialTheme.typography.titleMedium)
            }
        }
        // On a line of its own: the buttons can fill theirs.
        state.message?.let { said -> item { Text(said, Modifier.padding(horizontal = PagePadding, vertical = 4.dp), color = MaterialTheme.colorScheme.primary) } }
        // A group already watching one: straight in with them.
        val watching = state.live.mapNotNull { s -> groups.firstOrNull { it.id == s.groupId }?.let { it to s } }
        if (watching.isNotEmpty()) item {
            Row(Modifier.padding(horizontal = PagePadding, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                watching.forEach { (g, s) ->
                    Button(onClick = { onJoin(s) }) { Text(dev.nitrate.core.words.words("channels_join_group", dev.nitrate.core.partners.Viewing.name(g), s.title).text()) }
                }
            }
        }
        when {
            guides == null -> item { Text(stringResource(R.string.channels_screen_loading), Modifier.padding(horizontal = PagePadding)) }
            guides.isEmpty() -> item {
                Text(
                    state.error ?: stringResource(R.string.channels_screen_empty),
                    Modifier.padding(horizontal = PagePadding),
                )
            }
            else -> {
                item {
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = PagePadding + ChannelColumn, end = PagePadding)) {
                        val slotWidth = maxWidth / slots
                        Row { repeat(slots) { i -> Text(time(state.windowStartMs + i * Guide.SLOT_MS), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(slotWidth)) } }
                    }
                }
                items(guides, key = { it.channel.id }) { g ->
                    ChannelRow(
                        guide = g,
                        fromMs = state.windowStartMs,
                        toMs = state.windowStartMs + windowMs,
                        nowMs = state.nowMs,
                        focus = if (g == guides.first()) first else null,
                        onChannel = { tuneIn(g) },
                        onEdit = if (admin && !g.channel.personal) ({ onEdit(g.channel.id) }) else null,
                        onProgram = { p -> if (p.isOn(state.nowMs)) tuneIn(g) else chosen = g to p },
                    )
                }
            }
        }
        // At the foot: for admins, and seldom.
        val automatic = state.automatic
        if (admin && automatic != null && guides != null) item {
            OutlinedButton(onClick = { if (!state.changing) askingAutomatic = true }, modifier = Modifier.padding(horizontal = PagePadding, vertical = 12.dp)) {
                Text(stringResource(when {
                    state.changing -> R.string.channels_screen_automatic_changing
                    automatic -> R.string.channels_screen_automatic_on
                    else -> R.string.channels_screen_automatic_off
                }))
            }
        }
    }
    if (askingAutomatic) {
        val focus = remember { FocusRequester() }
        val on = state.automatic == true
        TvDialog({ askingAutomatic = false }, width = 680) {
            Text(stringResource(R.string.channels_screen_automatic_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(if (on) R.string.channels_screen_automatic_off_note else R.string.channels_screen_automatic_on_note))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { askingAutomatic = false }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.channels_screen_close)) }
                Button(onClick = { askingAutomatic = false; vm.setAutomatic(!on) }) { Text(stringResource(if (on) R.string.channels_screen_automatic_turn_off else R.string.channels_screen_automatic_turn_on)) }
            }
            TakeFocus(focus)
        }
    }
    LaunchedEffect(guides?.isNotEmpty()) { if (guides?.isNotEmpty() == true) runCatching { first.requestFocus() } }

    chosen?.let { (g, p) ->
        val focus = remember { FocusRequester() }
        val now = Channels.onNow(g.programs, state.nowMs)
        TvDialog({ chosen = null }, width = 680) {
            Text(p.shownTitle.text(), style = MaterialTheme.typography.headlineSmall)
            p.subtitle?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            Text("${g.channel.shownName.text()} · ${time(p.startMs)} – ${time(p.endMs)}" + (p.block?.let { " · $it" } ?: ""), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!p.available) Text(stringResource(R.string.channels_screen_not_available), color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (p.available && with == null) Button(onClick = {
                    chosen = null
                    // From this program on, in the channel's order.
                    scope.launch { vm.tune(g.channel, p.startMs)?.let(onPlayQueue) }
                }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.channels_screen_watch_from_here)) }
                OutlinedButton(onClick = { chosen = null; tuneIn(g) }, modifier = if (p.available && with == null) Modifier else Modifier.focusRequester(focus)) {
                    Text(now?.let { stringResource(R.string.channels_screen_tune_in_now, it.shownTitle.text()) } ?: stringResource(R.string.channels_screen_tune_in))
                }
                if (admin && !g.channel.personal) OutlinedButton(onClick = { chosen = null; onEdit(g.channel.id) }) { Text(stringResource(R.string.channels_screen_edit_this)) }
                OutlinedButton(onClick = { chosen = null }) { Text(stringResource(R.string.channels_screen_close)) }
            }
            TakeFocus(focus)
        }
    }
    if (pickingEdit) {
        val focus = remember { FocusRequester() }
        TvDialog({ pickingEdit = false }) {
            Text(stringResource(R.string.channels_screen_edit_which), style = MaterialTheme.typography.headlineSmall)
            guides.orEmpty().filterNot { it.channel.personal }.forEachIndexed { i, g ->
                androidx.tv.material3.ListItem(
                    selected = false,
                    onClick = { pickingEdit = false; onEdit(g.channel.id) },
                    headlineContent = { Text(g.channel.shownName.text()) },
                    modifier = if (i == 0) Modifier.focusRequester(focus) else Modifier,
                )
            }
        }
        TakeFocus(focus)
    }
}

@Composable
private fun ChannelRow(
    guide: ChannelGuide,
    fromMs: Long,
    toMs: Long,
    nowMs: Long,
    focus: FocusRequester?,
    onChannel: () -> Unit,
    onEdit: (() -> Unit)?,
    onProgram: (ChannelProgram) -> Unit,
) {
    val programs = remember(guide) { Channels.asTvPrograms(guide) }
    Row(Modifier.padding(horizontal = PagePadding).height(76.dp)) {
        Surface(
            onClick = onChannel,
            onLongClick = onEdit,
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
            modifier = Modifier.width(ChannelColumn - 8.dp).fillMaxHeight().then(if (focus != null) Modifier.focusRequester(focus) else Modifier),
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.Center) {
                Text(guide.channel.number.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(guide.channel.shownName.text(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        BoxWithConstraints(Modifier.padding(start = 8.dp).fillMaxSize()) {
            val total = maxWidth
            val cells = Guide.cells(programs, fromMs, toMs)
            if (cells.isEmpty()) Text(stringResource(R.string.channels_screen_off_air), Modifier.align(Alignment.CenterStart), color = MaterialTheme.colorScheme.onSurfaceVariant)
            cells.forEach { cell ->
                val program = guide.programs.first { it.startMs == cell.program.startMs }
                val on = program.isOn(nowMs)
                Surface(
                    onClick = { onProgram(program) },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceVariant,
                    ),
                    modifier = Modifier.offset(x = total * cell.startFraction).width(total * cell.widthFraction).fillMaxHeight().padding(end = 4.dp),
                ) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.Center) {
                        Text(program.shownTitle.text(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (program.available) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(program.subtitle ?: "${time(program.startMs)} – ${time(program.endMs)}", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
