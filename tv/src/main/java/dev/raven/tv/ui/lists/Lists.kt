package dev.raven.tv.ui.lists

import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.focusGroup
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.raven.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.raven.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.raven.core.MediaServer
import dev.raven.core.model.MediaItem
import dev.raven.core.model.MediaKind
import dev.raven.tv.ui.components.TvTextField
import dev.raven.tv.ui.components.fadingEdges
import dev.raven.tv.ui.rows.ignoreHeldSelect
import kotlinx.coroutines.launch
import dev.raven.showviews.look.surfaceEdge
import androidx.compose.ui.res.stringResource
import dev.raven.tv.R

/**
 * Puts focus on [on] as a dialog opens, and again whenever one of [keys] changes. A dialog is a window
 * of its own, drawn a moment after the page asks for it: asked once from the page, nothing is there yet
 * and the dialog opens with nothing focused. So it's asked every 20 ms until it takes, and once more a
 * moment later, since the window can place its own first focus as it appears.
 */
@Composable
fun TakeFocus(on: FocusRequester, vararg keys: Any?) {
    androidx.compose.runtime.LaunchedEffect(on, *keys) {
        repeat(40) {
            if (runCatching { on.requestFocus() }.getOrDefault(false)) {
                kotlinx.coroutines.delay(60)
                runCatching { on.requestFocus() }
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(20)
        }
    }
}

/**
 * A solid panel down the right edge of the screen, full height, the page still in view beside it (a light
 * shade over it, no more): choices, confirmations and short forms. It slides in, holds focus until it
 * closes, and Back closes it. [width] is the panel's width (never more than the screen less a margin);
 * the contents scroll (a `LazyColumn` inside needs a set height). [header] stays put above them: for
 * a long page's title and buttons, in view however far it's scrolled.
 */
@Composable
fun TvDialog(onDismiss: () -> Unit, width: Int = 520, header: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        SidePanel(width) {
            val scroll = rememberScrollState()
            // Some open from a long press: the held OK mustn't click the first choice.
            Column(Modifier.ignoreHeldSelect().fillMaxSize()) {
                header?.let { androidx.compose.foundation.layout.Box(Modifier.padding(start = 32.dp, end = 32.dp, top = 32.dp, bottom = 4.dp)) { it() } }
                Column(
                    // The whole panel's height scrolls (not just the content's): a focused button growing at
                    // the end isn't clipped at the bottom of its row. A focus group, so ▲ goes to what's
                    // scrolled away above before it goes to the header.
                    Modifier.weight(1f).fillMaxWidth().focusGroup().fadingEdges(scroll).verticalScroll(scroll)
                        .padding(start = 32.dp, end = 32.dp, top = if (header == null) 40.dp else 8.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) { content() }
            }
        }
    }
}

/**
 * A side panel like [TvDialog] whose [content] arranges and scrolls itself (a `LazyColumn` of choices
 * takes the panel's height): track lists, fixes, Add to. [inPage]: see [PanelHolder].
 */
@Composable
fun TvPanel(onDismiss: () -> Unit, width: Int = 520, inPage: Boolean = false, content: @Composable () -> Unit) {
    PanelHolder(onDismiss, inPage, shade = 0.3f) {
        SidePanel(width) {
            androidx.compose.foundation.layout.Box(Modifier.ignoreHeldSelect().fillMaxSize().padding(horizontal = 32.dp, vertical = 40.dp)) { content() }
        }
    }
}

/**
 * What a panel stands in: a window of its own, or ([inPage]) the page itself, filling the box it's called in.
 * The player's panels are in the page: over pictures Raven's own decoder draws, a second window and its
 * dimming made the panel blink on a Fire TV. In the page it does what the window would: shades what's
 * behind ([shade]), holds focus until it closes (its own while there's nothing in it to focus yet), and Back closes it.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun PanelHolder(onDismiss: () -> Unit, inPage: Boolean, shade: Float, content: @Composable () -> Unit) {
    if (!inPage) {
        Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false), content = content)
        return
    }
    val holder = remember { FocusRequester() }
    val inside = remember { booleanArrayOf(false) }
    val dark = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { dark.animateTo(shade, androidx.compose.animation.core.tween(160)) }
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize()
            .semantics { dialog() }
            .drawBehind { drawRect(androidx.compose.ui.graphics.Color.Black, alpha = dark.value) }
            .onKeyEvent { e ->
                if (e.key != Key.Back && e.key != Key.Escape) return@onKeyEvent false
                if (e.type == KeyEventType.KeyUp) onDismiss()
                true
            }
            .onFocusChanged { inside[0] = it.hasFocus }
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusRequester(holder)
            .focusable(),
    ) { content() }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (!inside[0]) runCatching { holder.requestFocus() } }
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
            val tint = LocalDialogTint.current ?: dev.raven.tv.ui.effects.rememberArtColor(dev.raven.tv.ui.effects.LocalThemeBehind.current?.artwork)
            // The glass in the app theme's own colours.
            val base = dev.raven.core.look.DarkGlass.plainFor(dev.raven.tv.ui.theme.LocalThemeTokens.current)
            val glass by androidx.compose.animation.animateColorAsState(
                androidx.compose.ui.graphics.Color(dev.raven.core.look.DarkGlass.tinted(tint?.let { dev.raven.tv.ui.effects.argbOf(it) }, base)[0]), label = "glass",
            )
            val pane = dev.raven.core.look.DarkGlass.tinted(tint?.let { dev.raven.tv.ui.effects.argbOf(it) }, base).map { androidx.compose.ui.graphics.Color(it) }
            // The theme's panel corners (none in the square themes) and edge (show-views `surfaceEdge`).
            val tokens = dev.raven.tv.ui.theme.LocalThemeTokens.current
            val shape = RoundedCornerShape(topStart = tokens.cornerLarge.dp, bottomStart = tokens.cornerLarge.dp)
            androidx.compose.foundation.layout.Box(
                Modifier.width(panel).fillMaxHeight()
                    // Solid underneath: the page's words never show through the panel's own.
                    .background(androidx.compose.ui.graphics.Color(base[2] or 0xFF000000), shape)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(glass) + pane.drop(1)), shape)
                    .surfaceEdge(tokens, shape, dev.raven.core.look.DarkGlass.EDGE.map { androidx.compose.ui.graphics.Color(it) }, dev.raven.showviews.look.OpenSide.START),
            ) { content() }
        }
    }
}

/** Set where the buttons sit in a column of their own (the details looks' side panel): their choices open to its right, over the page, rather than over the buttons above or below. */
val LocalChoicesToTheRight = androidx.compose.runtime.compositionLocalOf { false }

/**
 * Choices that open beside the button they belong to, rather than as a panel at the screen's edge: dark
 * glass like [SidePanel], under [anchor] (the button's bounds in the window, `boundsInWindow`) or over it
 * when there's more room there (or to its right: [LocalChoicesToTheRight]), kept on the screen, with a small point aimed at the button. Like the
 * side panels it holds focus until it closes and Back closes it. The [content] gets a bounded height:
 * a `LazyColumn` inside takes what's left (`Modifier.weight(1f, fill = false)` in a column).
 * [inPage]: see [PanelHolder].
 */
@Composable
fun AnchoredPanel(anchor: androidx.compose.ui.geometry.Rect, onDismiss: () -> Unit, width: Int = 440, inPage: Boolean = false, content: @Composable () -> Unit) {
    PanelHolder(onDismiss, inPage, shade = 0.2f) {
        // The page stays in view around it: the lightest shade, the button it points at still readable.
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.SideEffect {
            (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
                w.setDimAmount(0.2f)
                w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            }
        }
        val density = androidx.compose.ui.platform.LocalDensity.current
        val tokens = dev.raven.tv.ui.theme.LocalThemeTokens.current
        val tint = LocalDialogTint.current ?: dev.raven.tv.ui.effects.rememberArtColor(dev.raven.tv.ui.effects.LocalThemeBehind.current?.artwork)
        val base = dev.raven.core.look.DarkGlass.plainFor(tokens)
        val pane = dev.raven.core.look.DarkGlass.tinted(tint?.let { dev.raven.tv.ui.effects.argbOf(it) }, base).map { androidx.compose.ui.graphics.Color(it) }
        val solid = androidx.compose.ui.graphics.Color(base[2] or 0xFF000000)
        val shape = RoundedCornerShape(tokens.cornerLarge.dp)
        val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
        val right = LocalChoicesToTheRight.current
        // Where the panel's top landed (to its right only), for its point: read as it's drawn.
        val placedTop = remember { androidx.compose.runtime.mutableIntStateOf(0) }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val screenW = constraints.maxWidth
            val screenH = constraints.maxHeight
            with(density) {
                val margin = 32.dp.roundToPx()
                val gap = 14.dp.roundToPx()
                val point = 9.dp.toPx()
                val w = width.dp.roundToPx().coerceAtMost(screenW - 2 * margin)
                val roomBelow = (screenH - anchor.bottom.toInt() - gap - margin).coerceAtLeast(0)
                val roomAbove = (anchor.top.toInt() - gap - margin).coerceAtLeast(0)
                val below = roomBelow >= 360.dp.roundToPx() || roomBelow >= roomAbove
                val maxH = if (right) screenH - 2 * margin else if (below) roomBelow else roomAbove
                val x = (if (right) anchor.right.toInt() + 36.dp.roundToPx() else anchor.left.toInt()).coerceIn(margin, (screenW - w - margin).coerceAtLeast(margin))
                // The point's colour: the glass's own at the edge it sits on.
                val edge = if (below) pane.first() else pane.last()
                androidx.compose.ui.layout.Layout(
                    content = {
                        androidx.compose.animation.AnimatedVisibility(
                            visibleState = shown,
                            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)) +
                                androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(160), initialScale = 0.96f,
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (right) 0f else 0.1f, if (right) 0.5f else if (below) 0f else 1f)),
                        ) {
                            androidx.compose.foundation.layout.Box(
                                Modifier
                                    // The point at the button, in the glass's colour, drawn just outside the panel's edge.
                                    .drawBehind {
                                        val cx = (anchor.center.x - x).coerceIn(point * 2, size.width - point * 2)
                                        val cy = (anchor.center.y - placedTop.intValue).coerceIn(point * 3, (size.height - point * 3).coerceAtLeast(point * 3))
                                        val path = androidx.compose.ui.graphics.Path().apply {
                                            if (right) { moveTo(1f, cy - point); lineTo(-point, cy); lineTo(1f, cy + point) }
                                            else if (below) { moveTo(cx - point, 1f); lineTo(cx, -point); lineTo(cx + point, 1f) }
                                            else { moveTo(cx - point, size.height - 1f); lineTo(cx, size.height + point); lineTo(cx + point, size.height - 1f) }
                                            close()
                                        }
                                        drawPath(path, solid)
                                        drawPath(path, if (right) androidx.compose.ui.graphics.lerp(pane.first(), pane.last(), (cy / size.height).coerceIn(0f, 1f)) else edge)
                                    }
                                    .clip(shape)
                                    .background(solid, shape)
                                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(pane), shape)
                                    .surfaceEdge(tokens, shape, dev.raven.core.look.DarkGlass.EDGE.map { androidx.compose.ui.graphics.Color(it) }, dev.raven.showviews.look.OpenSide.START)
                                    .ignoreHeldSelect()
                                    .padding(horizontal = 24.dp, vertical = 20.dp),
                            ) { content() }
                        }
                    },
                ) { measurables, _ ->
                    val panel = measurables.first().measure(androidx.compose.ui.unit.Constraints(minWidth = w, maxWidth = w, maxHeight = maxH.coerceAtLeast(1)))
                    // To the right: level with the button, up as far as it needs to stay on the screen.
                    val top = (anchor.center.y.toInt() - panel.height / 2).coerceIn(margin, (screenH - margin - panel.height).coerceAtLeast(margin))
                    placedTop.intValue = top
                    layout(screenW, screenH) {
                        if (right) panel.place(x, top) else panel.place(x, if (below) anchor.bottom.toInt() + gap else anchor.top.toInt() - gap - panel.height)
                    }
                }
            }
        }
    }
}

/** Choices beside their button when it's known ([AnchoredPanel]), else in the side panel ([TvPanel]). */
@Composable
fun ChoicesPanel(anchor: androidx.compose.ui.geometry.Rect?, onDismiss: () -> Unit, width: Int = 520, inPage: Boolean = false, content: @Composable () -> Unit) {
    if (anchor != null) AnchoredPanel(anchor, onDismiss, width.coerceAtMost(480), inPage, content) else TvPanel(onDismiss, width, inPage, content)
}

/**
 * The side panel's dark glass for a panel that sits on the page rather than in a dialog (the
 * player's chat column): the same glass in the theme's colours, tinted like [SidePanel], with the
 * theme's large corner all round and its edge. Below 1, [opacity] lets what's behind (the film) show through.
 */
@Composable
fun Modifier.glassPanel(opacity: Float = 1f): Modifier {
    val tint = LocalDialogTint.current ?: dev.raven.tv.ui.effects.rememberArtColor(dev.raven.tv.ui.effects.LocalThemeBehind.current?.artwork)
    val tokens = dev.raven.tv.ui.theme.LocalThemeTokens.current
    val base = dev.raven.core.look.DarkGlass.plainFor(tokens)
    val pane = dev.raven.core.look.DarkGlass.tinted(tint?.let { dev.raven.tv.ui.effects.argbOf(it) }, base).map { c -> androidx.compose.ui.graphics.Color(c).let { it.copy(alpha = it.alpha * opacity) } }
    val shape = RoundedCornerShape(tokens.cornerLarge.dp)
    return this.clip(shape)
        .then(if (opacity < 1f) Modifier else Modifier.background(androidx.compose.ui.graphics.Color(base[2] or 0xFF000000), shape))
        .background(androidx.compose.ui.graphics.Brush.verticalGradient(pane), shape)
        .surfaceEdge(tokens, shape, dev.raven.core.look.DarkGlass.EDGE.map { androidx.compose.ui.graphics.Color(it) }, dev.raven.showviews.look.OpenSide.START)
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
    val selected = remember { androidx.compose.runtime.mutableStateListOf<dev.raven.core.lists.ListTarget>() }
    val created = remember { androidx.compose.runtime.mutableStateListOf<dev.raven.core.lists.ListTarget>() }
    var naming by remember { mutableStateOf<dev.raven.core.lists.ListKind?>(null) }
    var reviewing by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<dev.raven.core.lists.ListResult>?>(null) }
    var working by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }

    fun toggle(t: dev.raven.core.lists.ListTarget) { if (selected.any { it.key == t.key }) selected.removeAll { it.key == t.key } else selected += t }

    TvPanel(onDismiss, width = if (canCollect) 820 else 560) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val done = results
            when {
                done != null -> {
                    Text(stringResource(R.string.lists_added_title, item.displayTitle), style = MaterialTheme.typography.headlineSmall)
                    Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        done.forEach { r ->
                            Text(
                                r.error?.let { stringResource(R.string.lists_result_failed, r.target.kind.label.replaceFirstChar(Char::uppercase), r.target.name, it) } ?: stringResource(R.string.lists_result_added, r.target.kind.label.replaceFirstChar(Char::uppercase), r.target.name),
                                color = if (r.error == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    Button(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.lists_done)) }
                    TakeFocus(first)
                }
                reviewing -> {
                    Text(stringResource(R.string.lists_review_title, item.displayTitle, dev.raven.core.lists.AddToLists.summary(selected)), style = MaterialTheme.typography.headlineSmall)
                    Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        dev.raven.core.lists.ListKind.entries.forEach { kind ->
                            val these = selected.filter { it.kind == kind }
                            if (these.isNotEmpty()) {
                                Text(kind.plural, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                                these.forEach { t -> Text(if (t.isNew) stringResource(R.string.lists_review_line_new, t.name) else stringResource(R.string.lists_review_line, t.name)) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = !working, onClick = {
                            working = true
                            scope.launch { results = dev.raven.core.lists.AddToLists.apply(server, item, selected.toList(), item.mediaKind == MediaKind.AUDIO); working = false }
                        }, modifier = Modifier.focusRequester(first)) { Text(if (working) stringResource(R.string.lists_adding) else stringResource(R.string.lists_add)) }
                        OutlinedButton(enabled = !working, onClick = { reviewing = false }) { Text(stringResource(R.string.lists_back)) }
                    }
                    TakeFocus(first)
                }
                naming != null -> {
                    val kind = naming!!
                    var name by remember(kind) { mutableStateOf("") }
                    Text(stringResource(R.string.lists_new_title, kind.label), style = MaterialTheme.typography.headlineSmall)
                    TvTextField(name, { name = it }, placeholder = stringResource(R.string.lists_name_placeholder, kind.label.replaceFirstChar(Char::uppercase)), modifier = Modifier.focusRequester(first))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = name.isNotBlank(), onClick = {
                            val t = dev.raven.core.lists.ListTarget(kind, null, name.trim())
                            if (created.none { it.key == t.key }) created += t
                            if (selected.none { it.key == t.key }) selected += t
                            naming = null
                        }) { Text(stringResource(R.string.lists_add_to_selection)) }
                        OutlinedButton(onClick = { naming = null }) { Text(stringResource(R.string.lists_cancel)) }
                    }
                    TakeFocus(first, kind)
                }
                else -> {
                    Text(stringResource(R.string.lists_choose_title, item.displayTitle), style = MaterialTheme.typography.headlineSmall)
                    Row(Modifier.height(360.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        val kinds = if (canCollect) dev.raven.core.lists.ListKind.entries else listOf(dev.raven.core.lists.ListKind.PLAYLIST)
                        kinds.forEachIndexed { i, kind ->
                            val existing = choices?.let { if (kind == dev.raven.core.lists.ListKind.PLAYLIST) it.playlists else it.collections }
                            Column(Modifier.weight(1f)) {
                                Text(existing?.let { stringResource(R.string.lists_kind_count, kind.plural, it.size) } ?: kind.plural, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                                androidx.compose.foundation.lazy.LazyColumn(Modifier.padding(top = 6.dp)) {
                                    item(key = "new") {
                                        ListItem(
                                            selected = false,
                                            onClick = { naming = kind },
                                            headlineContent = { Text(stringResource(R.string.lists_new_entry, kind.label)) },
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
                                            headlineContent = { Text(if (t.isNew) stringResource(R.string.lists_target_new, t.name) else t.name) },
                                        )
                                    }
                                    if (existing == null) item(key = "loading") {
                                        Text(stringResource(R.string.lists_loading), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                                    } else if (existing.isEmpty() && created.none { it.kind == kind }) item(key = "none") {
                                        Text(stringResource(R.string.lists_none_yet), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                                    }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = selected.isNotEmpty(), onClick = { reviewing = true }) {
                            Text(if (selected.isEmpty()) stringResource(R.string.lists_review) else stringResource(R.string.lists_review_count, selected.size))
                        }
                        OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.lists_cancel)) }
                    }
                    TakeFocus(first)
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
        ListItem(selected = false, enabled = canMoveUp, onClick = { onMove(-1) }, headlineContent = { Text(stringResource(R.string.lists_move_up)) }, modifier = Modifier.focusRequester(first))
        ListItem(selected = false, enabled = canMoveDown, onClick = { onMove(1) }, headlineContent = { Text(stringResource(R.string.lists_move_down)) })
        ListItem(selected = false, onClick = onRemove, headlineContent = { Text(stringResource(R.string.lists_remove_from_playlist)) })
        ListItem(selected = false, onClick = onOpen, headlineContent = { Text(stringResource(R.string.lists_open_details)) })
        if (onMark != null) {
            ListItem(selected = false, onClick = { onMark(true) }, headlineContent = { Text(stringResource(R.string.lists_mark_watched)) })
            ListItem(selected = false, onClick = { onMark(false) }, headlineContent = { Text(stringResource(R.string.lists_mark_unwatched)) })
        }
        TakeFocus(first)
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
            .border(2.dp, if (focused) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent, androidx.tv.material3.MaterialTheme.shapes.small)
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
        if (scroll.maxValue > 0) Text(stringResource(R.string.lists_scroll_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
    if (takeFocus) TakeFocus(focus)
}

