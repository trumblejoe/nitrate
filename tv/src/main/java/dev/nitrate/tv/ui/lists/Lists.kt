package dev.nitrate.tv.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaKind
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.components.fadingEdges
import dev.nitrate.tv.ui.rows.ignoreHeldSelect
import kotlinx.coroutines.launch

/**
 * A solid panel down the right edge of the screen, full height, the page still in view beside it (a light
 * shade over it, no more): choices, confirmations and short forms. It slides in, holds focus until it
 * closes, and Back closes it. [width] is the panel's width (never more than the screen less a margin);
 * the contents scroll (a `LazyColumn` inside needs a set height).
 */
@Composable
fun TvDialog(onDismiss: () -> Unit, width: Int = 520, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        SidePanel(width) {
            val scroll = rememberScrollState()
            Column(
                // Some open from a long press: the held OK mustn't click the first choice.
                // The whole panel's height scrolls (not just the content's): a focused button growing at
                // the end isn't clipped at the bottom of its row.
                Modifier.ignoreHeldSelect().fillMaxSize().fadingEdges(scroll).verticalScroll(scroll).padding(horizontal = 32.dp, vertical = 40.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { content() }
        }
    }
}

/**
 * A side panel like [TvDialog] whose [content] arranges and scrolls itself (a `LazyColumn` of choices
 * takes the panel's height): track lists, fixes, Add to.
 */
@Composable
fun TvPanel(onDismiss: () -> Unit, width: Int = 520, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        SidePanel(width) {
            androidx.compose.foundation.layout.Box(Modifier.ignoreHeldSelect().fillMaxSize().padding(horizontal = 32.dp, vertical = 40.dp)) { content() }
        }
    }
}

/**
 * The frame of a side panel inside a `Dialog` window: the window's own dimming turned down to a light
 * shade, and the panel ([width] dp, full height) sliding in from the right with [content] in it.
 */
/** The title a dialog belongs to tints it (its artwork's colour): set by details pages; null elsewhere (the focused title's, else plain dark glass). */
val LocalDialogTint = androidx.compose.runtime.compositionLocalOf<androidx.compose.ui.graphics.Color?> { null }

@Composable
fun SidePanel(width: Int, content: @Composable () -> Unit) {
    // The page beside the panel stays readable: a light shade, not the platform's heavy dim.
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
            w.setDimAmount(0.3f)
            w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val panel = width.dp.coerceAtMost(maxWidth - 80.dp)
        androidx.compose.animation.AnimatedVisibility(
            visibleState = shown,
            enter = androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(220)) { it } +
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)),
            modifier = Modifier.align(androidx.compose.ui.Alignment.CenterEnd),
        ) {
            // Dark glass, tinted with the title's colour where there is one (a details page, the focused title).
            val tint = LocalDialogTint.current ?: dev.nitrate.tv.ui.effects.rememberArtColor(dev.nitrate.tv.ui.effects.LocalThemeBehind.current?.artwork)
            val glass by androidx.compose.animation.animateColorAsState(
                androidx.compose.ui.graphics.Color(dev.nitrate.core.look.DarkGlass.tinted(tint?.let { dev.nitrate.tv.ui.effects.argbOf(it) })[0]), label = "glass",
            )
            val pane = dev.nitrate.core.look.DarkGlass.tinted(tint?.let { dev.nitrate.tv.ui.effects.argbOf(it) }).map { androidx.compose.ui.graphics.Color(it) }
            val shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
            androidx.compose.foundation.layout.Box(
                Modifier.width(panel).fillMaxHeight()
                    // Solid underneath: the page's words never show through the panel's own.
                    .background(androidx.compose.ui.graphics.Color(dev.nitrate.core.look.DarkGlass.PLAIN[2] or 0xFF000000), shape)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(glass) + pane.drop(1)), shape)
                    .border(1.dp, androidx.compose.ui.graphics.Brush.verticalGradient(dev.nitrate.core.look.DarkGlass.EDGE.map { androidx.compose.ui.graphics.Color(it) }), shape),
            ) { content() }
        }
    }
}

/**
 * Adds [item] to any number of playlists and collections (collections when [canCollect]), new or
 * existing: tick them in two side-by-side columns (both always in view; "Loading…" until each list
 * arrives, so nothing moves under the cursor), review where it will go, then add.
 */
@Composable
fun AddToListDialog(server: MediaServer, item: MediaItem, canCollect: Boolean, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val choices by rememberListChoices(server, canCollect)
    val selected = remember { androidx.compose.runtime.mutableStateListOf<dev.nitrate.core.lists.ListTarget>() }
    val created = remember { androidx.compose.runtime.mutableStateListOf<dev.nitrate.core.lists.ListTarget>() }
    var naming by remember { mutableStateOf<dev.nitrate.core.lists.ListKind?>(null) }
    var reviewing by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<dev.nitrate.core.lists.ListResult>?>(null) }
    var working by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }

    fun toggle(t: dev.nitrate.core.lists.ListTarget) { if (selected.any { it.key == t.key }) selected.removeAll { it.key == t.key } else selected += t }

    TvPanel(onDismiss, width = if (canCollect) 820 else 560) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val done = results
            when {
                done != null -> {
                    Text("Added “${item.displayTitle}”", style = MaterialTheme.typography.headlineSmall)
                    Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        done.forEach { r ->
                            Text(
                                (if (r.error == null) "✓  " else "✗  ") + "${r.target.kind.label.replaceFirstChar(Char::uppercase)} “${r.target.name}”" + (r.error?.let { " — couldn't: $it" } ?: ""),
                                color = if (r.error == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    Button(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text("Done") }
                    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                }
                reviewing -> {
                    Text("Add “${item.displayTitle}” to ${dev.nitrate.core.lists.AddToLists.summary(selected)}?", style = MaterialTheme.typography.headlineSmall)
                    Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        dev.nitrate.core.lists.ListKind.entries.forEach { kind ->
                            val these = selected.filter { it.kind == kind }
                            if (these.isNotEmpty()) {
                                Text(kind.plural, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                                these.forEach { t -> Text("•  ${t.name}" + if (t.isNew) "  (new)" else "") }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = !working, onClick = {
                            working = true
                            scope.launch { results = dev.nitrate.core.lists.AddToLists.apply(server, item, selected.toList(), item.mediaKind == MediaKind.AUDIO); working = false }
                        }, modifier = Modifier.focusRequester(first)) { Text(if (working) "Adding…" else "Add") }
                        OutlinedButton(enabled = !working, onClick = { reviewing = false }) { Text("Back") }
                    }
                    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                }
                naming != null -> {
                    val kind = naming!!
                    var name by remember(kind) { mutableStateOf("") }
                    Text("New ${kind.label}", style = MaterialTheme.typography.headlineSmall)
                    TvTextField(name, { name = it }, placeholder = "${kind.label.replaceFirstChar(Char::uppercase)} name", modifier = Modifier.focusRequester(first))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = name.isNotBlank(), onClick = {
                            val t = dev.nitrate.core.lists.ListTarget(kind, null, name.trim())
                            if (created.none { it.key == t.key }) created += t
                            if (selected.none { it.key == t.key }) selected += t
                            naming = null
                        }) { Text("Add to selection") }
                        OutlinedButton(onClick = { naming = null }) { Text("Cancel") }
                    }
                    LaunchedEffect(kind) { runCatching { first.requestFocus() } }
                }
                else -> {
                    Text("Add “${item.displayTitle}” to…", style = MaterialTheme.typography.headlineSmall)
                    Row(Modifier.height(360.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        val kinds = if (canCollect) dev.nitrate.core.lists.ListKind.entries else listOf(dev.nitrate.core.lists.ListKind.PLAYLIST)
                        kinds.forEachIndexed { i, kind ->
                            val existing = choices?.let { if (kind == dev.nitrate.core.lists.ListKind.PLAYLIST) it.playlists else it.collections }
                            Column(Modifier.weight(1f)) {
                                Text(kind.plural + (existing?.let { " (${it.size})" } ?: ""), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                                androidx.compose.foundation.lazy.LazyColumn(Modifier.padding(top = 6.dp)) {
                                    item(key = "new") {
                                        ListItem(
                                            selected = false,
                                            onClick = { naming = kind },
                                            headlineContent = { Text("＋ New ${kind.label}") },
                                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                                        )
                                    }
                                    val all = created.filter { it.kind == kind } + existing.orEmpty()
                                    items(all.size, key = { all[it].key }) { idx ->
                                        val t = all[idx]
                                        val on = selected.any { it.key == t.key }
                                        ListItem(
                                            selected = on,
                                            onClick = { toggle(t) },
                                            leadingContent = { Text(if (on) "☑" else "☐", style = MaterialTheme.typography.titleMedium) },
                                            headlineContent = { Text(t.name + if (t.isNew) "  (new)" else "") },
                                        )
                                    }
                                    if (existing == null) item(key = "loading") {
                                        Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                                    } else if (existing.isEmpty() && created.none { it.kind == kind }) item(key = "none") {
                                        Text("None yet", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                                    }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = selected.isNotEmpty(), onClick = { reviewing = true }) {
                            Text(if (selected.isEmpty()) "Review" else "Review (${selected.size})")
                        }
                        OutlinedButton(onClick = onDismiss) { Text("Cancel") }
                    }
                    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                }
            }
        }
    }
}

/** What can be done with one playlist entry while editing. */
@Composable
fun PlaylistEntryDialog(
    item: MediaItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    /** A video playlist's entry: marks everything up to it watched (true), or it and after unwatched (false). */
    onMark: ((Boolean) -> Unit)? = null,
) {
    val first = remember { FocusRequester() }
    TvDialog(onDismiss, width = 520) {
        Text(item.displayTitle, style = MaterialTheme.typography.headlineSmall)
        item.episodeLabel?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        ListItem(selected = false, enabled = canMoveUp, onClick = { onMove(-1) }, headlineContent = { Text("Move up") }, modifier = Modifier.focusRequester(first))
        ListItem(selected = false, enabled = canMoveDown, onClick = { onMove(1) }, headlineContent = { Text("Move down") })
        ListItem(selected = false, onClick = onRemove, headlineContent = { Text("Remove from playlist") })
        ListItem(selected = false, onClick = onOpen, headlineContent = { Text("Open details") })
        if (onMark != null) {
            ListItem(selected = false, onClick = { onMark(true) }, headlineContent = { Text("Mark watched up to here") })
            ListItem(selected = false, onClick = { onMark(false) }, headlineContent = { Text("Mark unwatched from here on") })
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}


/**
 * Text that can be read on a TV however long it is: a box of at most [maxHeight] that takes focus
 * (text alone can't) and scrolls with ▲▼, handing focus on past its ends. Inside a dialog, put the
 * buttons after it, so the text stays in view above them.
 */
@Composable
fun ScrollBox(maxHeight: Int = 400, takeFocus: Boolean = false, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight.dp)
            .border(2.dp, if (focused) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(10.dp))
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { e ->
                if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    androidx.compose.ui.input.key.Key.DirectionDown -> if (scroll.value < scroll.maxValue) { scope.launch { scroll.animateScrollBy(160f) }; true } else false
                    androidx.compose.ui.input.key.Key.DirectionUp -> if (scroll.value > 0) { scope.launch { scroll.animateScrollBy(-160f) }; true } else false
                    else -> false
                }
            }
            .focusable()
            .verticalScroll(scroll)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (scroll.maxValue > 0) Text("▲▼ to scroll", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
    if (takeFocus) androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

