package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.playlists.OwnListState
import dev.nitrate.android.playlists.WatchOrderAdminState
import dev.nitrate.android.playlists.rememberListTitles
import dev.nitrate.android.playlists.rememberOwnList
import dev.nitrate.android.playlists.rememberWatchOrderAdmin
import dev.nitrate.android.words.text
import dev.nitrate.core.playlists.AdminWatchOrder
import dev.nitrate.core.playlists.BreakUnit
import dev.nitrate.core.playlists.ListStep
import dev.nitrate.core.playlists.ListSteps
import dev.nitrate.core.playlists.ListTitle
import dev.nitrate.mobile.ui.res.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

private val PageWidth = 720.dp

/** A page of the admins' settings for watch orders: its lines once they are read, or why there are none. */
@Composable
private fun AdminPage(actions: AppActions, title: String, state: WatchOrderAdminState, topActions: @Composable () -> Unit = {}, content: @Composable (PaddingValues) -> Unit) =
    BackScaffold(title, onBack = { actions.nav.popBackStack() }, topActions = { topActions() }) { padding ->
        when {
            state.missing -> Text(stringResource(Res.string.orders_no_companion), Modifier.padding(padding).padding(ScreenPadding))
            state.now == null && state.error != null -> Box(Modifier.padding(padding)) { ErrorMessage(state.error!!) }
            state.now == null -> ListPlaceholder(Modifier.padding(padding))
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { content(padding) }
        }
    }

/** Settings → Watch orders (admins, Companion feature `watchordersadmin`): whether they are kept, names that don't match, the admins' own lists, and each list with titles here. */
@Composable
fun WatchOrderSettingsScreen(actions: AppActions) {
    val state = rememberWatchOrderAdmin(actions.container)
    var term by remember { mutableStateOf("") }
    AdminPage(actions, stringResource(Res.string.orders_title), state) { padding ->
        val now = state.now ?: return@AdminPage
        val found = now.orders.filter { it.name.contains(term.trim(), ignoreCase = true) }
        LazyColumn(Modifier.padding(padding).widthIn(max = PageWidth).fillMaxSize(), contentPadding = orderPadding()) {
            state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            if (now.oldPlugin) item { Text(stringResource(Res.string.orders_old_plugin), Modifier.padding(bottom = 12.dp)) }
            item {
                NotedSwitch(
                    stringResource(Res.string.orders_keep), stringResource(if (now.on) Res.string.orders_keep_note else Res.string.orders_off_note), now.on,
                    enabled = !state.working && (now.on || !now.oldPlugin), onChange = { state.turn(it) },
                )
            }
            if (!now.on) return@LazyColumn
            item { PlainLine(stringResource(Res.string.orders_names), stringResource(Res.string.orders_names_count, now.notFound.size.toString())) { actions.nav.navigate(WatchOrderNamesRoute) } }
            item { PlainLine(stringResource(Res.string.orders_own), now.own.size.toString()) { actions.nav.navigate(OwnListsRoute) } }
            if (now.orders.isEmpty()) {
                if (!now.oldPlugin) item { Text(stringResource(Res.string.orders_not_here_yet), Modifier.padding(top = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                return@LazyColumn
            }
            item { OrderHeading(stringResource(Res.string.orders_lists)) }
            if (now.orders.size > FEW) item {
                OutlinedTextField(term, { term = it }, Modifier.fillMaxWidth().padding(vertical = 6.dp), singleLine = true, label = { Text(stringResource(Res.string.orders_search)) })
            }
            if (found.isEmpty()) item { Text(stringResource(Res.string.orders_search_none), Modifier.padding(vertical = 8.dp)) }
            items(found, key = { it.name }) { ListLine(it) { actions.nav.navigate(WatchOrderListRoute(it.name)) } }
        }
    }
}

/** More lists than this are searched rather than looked through. */
private const val FEW = 8

@Composable
private fun ListLine(order: AdminWatchOrder, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onOpen).heightIn(min = 56.dp).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(order.name, style = MaterialTheme.typography.bodyLarge)
            if (order.recommended) RecommendedPill()
        }
        Text(order.line.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Chevron()
}

/** One list, for admins: whether it is the recommended one, whether its playlists say what is missing, and what is. */
@Composable
fun WatchOrderListScreen(actions: AppActions, name: String) {
    val state = rememberWatchOrderAdmin(actions.container)
    LaunchedEffect(name, state.now != null) { if (state.now != null) state.loadDetail(name) }
    var deleting by remember { mutableStateOf(false) }
    AdminPage(actions, name, state) { padding ->
        val order = state.now?.orders?.firstOrNull { it.name == name } ?: return@AdminPage
        val detail = state.detail(name)
        OrdersPage(padding) {
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            order.description?.let { Text(it, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyLarge) }
            Text(order.line.text(), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            NotedSwitch(stringResource(Res.string.orders_recommended), stringResource(Res.string.orders_recommended_note), order.recommended) { state.mark(name, recommended = it) }
            NotedSwitch(stringResource(Res.string.orders_show_missing), stringResource(Res.string.orders_show_missing_note), order.showMissing) { state.mark(name, showMissing = it) }
            if (order.own) {
                ActionLine(stringResource(Res.string.orders_own_edit)) { actions.nav.navigate(OwnListRoute(name)) }
                ActionLine(stringResource(Res.string.orders_own_delete), enabled = !state.working) { deleting = true }
            }
            OrderHeading(if (order.missing > 0) pluralStringResource(Res.plurals.orders_missing, order.missing, order.missing) else stringResource(Res.string.orders_missing_none))
            detail?.shows?.forEach { FactLine(it.show, if (it.here) it.codes.joinToString(", ") else stringResource(Res.string.orders_missing_show)) }
            detail?.films?.takeIf { it > 0 }?.let { Text(pluralStringResource(Res.plurals.orders_missing_films, it, it), Modifier.padding(vertical = 6.dp)) }
            detail?.breaks?.takeIf { it > 0 }?.let {
                OrderHeading(stringResource(Res.string.orders_breaks))
                Text(pluralStringResource(Res.plurals.orders_breaks_count, it, it))
            }
        }
    }
    if (deleting) NitrateDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(Res.string.orders_own_delete_title, name)) },
        text = { Text(stringResource(Res.string.orders_own_delete_note)) },
        confirmButton = {
            TextButton(onClick = { deleting = false; state.delete(name) { actions.nav.popBackStack() } }) { Text(stringResource(Res.string.orders_own_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** A name, and what is said of it at the line's far end, on more lines when it is long. */
@Composable
private fun FactLine(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(label, Modifier.weight(1f))
    Text(value, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End)
}

/** Shows the lists have under a name of their own: which show each one is here. */
@Composable
fun WatchOrderNamesScreen(actions: AppActions) {
    val state = rememberWatchOrderAdmin(actions.container)
    var naming by remember { mutableStateOf<String?>(null) }
    AdminPage(actions, stringResource(Res.string.orders_names), state) { padding ->
        val now = state.now ?: return@AdminPage
        LazyColumn(Modifier.padding(padding).widthIn(max = PageWidth).fillMaxSize(), contentPadding = orderPadding()) {
            state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            item { Text(stringResource(Res.string.orders_names_note), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (now.names.isNotEmpty()) {
                item { OrderHeading(stringResource(Res.string.orders_names_here)) }
                items(now.names, key = { "n" + it.listed }) { NameLine(it.listed, stringResource(Res.string.orders_names_here_as, it.here)) { naming = it.listed } }
            }
            if (now.notFound.isNotEmpty()) {
                item { OrderHeading(stringResource(Res.string.orders_names_not_found)) }
                items(now.notFound, key = { "f$it" }) { NameLine(it, null) { naming = it } }
            }
            if (now.names.isEmpty() && now.notFound.isEmpty()) item { Text(stringResource(Res.string.orders_names_none), Modifier.padding(top = 16.dp)) }
        }
    }
    naming?.let { listed ->
        TitleSearchSheet(
            actions, listed, stringResource(Res.string.orders_names_choose), stringResource(Res.string.orders_search_shows), startWith = listed, showsOnly = true,
            onDismiss = { naming = null },
            above = {
                if (state.now?.names?.any { it.listed == listed } == true) ActionLine(stringResource(Res.string.orders_names_forget)) { naming = null; state.name(listed, null) }
            },
        ) { naming = null; state.name(listed, it.line.removePrefix("@").trim()) }
    }
}

@Composable
private fun NameLine(name: String, detail: String?, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(name, style = MaterialTheme.typography.bodyLarge)
        detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    Chevron()
}

/** The lists the admins made here. */
@Composable
fun OwnListsScreen(actions: AppActions) {
    val state = rememberWatchOrderAdmin(actions.container)
    AdminPage(actions, stringResource(Res.string.orders_own), state) { padding ->
        OrdersPage(padding) {
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text(stringResource(Res.string.orders_own_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.now?.own?.forEach { order -> ListLine(order) { actions.nav.navigate(WatchOrderListRoute(order.name)) } }
            WideButton(stringResource(Res.string.orders_own_new), Modifier.padding(top = 12.dp).fillMaxWidth()) { actions.nav.navigate(OwnListRoute()) }
        }
    }
}

@Composable
private fun WideButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
    contentAlignment = Alignment.Center,
) { Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }

/** A list of the admins' own being put together ([name] null: a new one): its name, what it is, and its steps in order. */
@Composable
fun OwnListScreen(actions: AppActions, name: String?) {
    val state = rememberOwnList(actions.container, name)
    var adding by remember { mutableStateOf(false) }
    var beginning by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf<Int?>(null) }
    var leaving by remember { mutableStateOf(false) }
    dev.nitrate.mobile.platform.PlatformBackHandler(enabled = state.changed) { leaving = true }
    BackScaffold(
        stringResource(Res.string.orders_own_title), onBack = { if (state.changed) leaving = true else actions.nav.popBackStack() },
        topActions = { TextButton(onClick = { state.save { actions.nav.popBackStack() } }, enabled = state.canSave) { Text(stringResource(Res.string.orders_own_save)) } },
    ) { padding ->
        if (!state.ready) {
            if (state.error != null) Box(Modifier.padding(padding)) { ErrorMessage(state.error!!) } else ListPlaceholder(Modifier.padding(padding))
            return@BackScaffold
        }
        // The step held by its handle, and where it has got to.
        var held by remember { mutableStateOf<Int?>(null) }
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = PageWidth).fillMaxSize(), contentPadding = orderPadding()) {
                state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                if (state.skipped > 0) item { Text(pluralStringResource(Res.plurals.orders_own_skipped, state.skipped, state.skipped)) }
                item {
                    // Its name is what people follow it by, so it is chosen once.
                    OutlinedTextField(
                        state.list.name, { n -> state.edit { it.copy(name = n) } }, Modifier.fillMaxWidth().padding(top = 4.dp), enabled = state.made, singleLine = true,
                        label = { Text(stringResource(Res.string.orders_own_name)) },
                    )
                }
                item {
                    OutlinedTextField(
                        state.list.description, { d -> state.edit { it.copy(description = d) } }, Modifier.fillMaxWidth().padding(top = 8.dp),
                        label = { Text(stringResource(Res.string.orders_own_description)) },
                    )
                }
                item { OrderHeading(stringResource(Res.string.orders_own_steps)) }
                if (state.list.steps.isEmpty()) item { Text(stringResource(Res.string.orders_own_empty), Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                itemsIndexed(state.list.steps) { i, s -> StepRow(s, i, held == i, onHeld = { held = it }, onMove = state::move, onOpen = { step = i }) }
                item {
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WideButton(stringResource(Res.string.orders_own_add), Modifier.weight(1f)) { adding = true }
                        WideButton(stringResource(Res.string.orders_own_break), Modifier.weight(1f)) { state.add(listOf(ListStep.Pause(1, BreakUnit.WEEK))); step = state.list.steps.lastIndex }
                    }
                }
                if (state.made && state.list.steps.isEmpty()) item { WideButton(stringResource(Res.string.orders_own_from), Modifier.padding(top = 10.dp).fillMaxWidth()) { beginning = true } }
            }
        }
    }
    if (adding) AddTitlesSheet(actions, onDismiss = { adding = false }) { state.add(it); adding = false }
    if (beginning) PlaylistsSheet(actions, onDismiss = { beginning = false }) { beginning = false; state.beginFrom(it) }
    step?.let { at -> StepSheet(state, at, onMoved = { step = it }) { step = null } }
    if (leaving) NitrateDialog(
        onDismissRequest = { leaving = false },
        title = { Text(stringResource(Res.string.orders_own_leave_title)) },
        text = { Text(stringResource(Res.string.orders_own_leave_note)) },
        confirmButton = { TextButton(onClick = { leaving = false; actions.nav.popBackStack() }) { Text(stringResource(Res.string.orders_own_leave), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text(stringResource(Res.string.orders_own_stay)) } },
    )
}

/** A step on its line: a tap opens what can be done with it; dragged by its handle, it moves. */
@Composable
private fun StepRow(step: ListStep, at: Int, held: Boolean, onHeld: (Int?) -> Unit, onMove: (Int, Int) -> Unit, onOpen: () -> Unit) {
    var height by remember { mutableIntStateOf(1) }
    // The line stays where it is as the steps pass through it, so the drag is counted from here in lines.
    val here by rememberUpdatedState(at)
    val move by rememberUpdatedState(onMove)
    val hold by rememberUpdatedState(onHeld)
    Row(
        Modifier.fillMaxWidth().onSizeChanged { height = it.height.coerceAtLeast(1) }.clip(RoundedCornerShape(8.dp))
            .background(if (held) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onOpen).heightIn(min = 60.dp).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            if (step is ListStep.Pause) Icon(NitrateIcons.Pause, null, Modifier.size(20.dp)) else Text((at + 1).toString(), style = MaterialTheme.typography.labelLarge)
        }
        Column(Modifier.weight(1f)) {
            Text(step.title.text(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            step.detail?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Box(
            Modifier.size(48.dp).pointerInput(Unit) {
                var start = 0
                var now = 0
                var by = 0f
                detectVerticalDragGestures(
                    onDragStart = { start = here; now = here; by = 0f; hold(now) },
                    onDragEnd = { hold(null) }, onDragCancel = { hold(null) },
                ) { change, dy ->
                    change.consume()
                    by += dy
                    val to = (start + (by / height).roundToInt()).coerceAtLeast(0)
                    while (now != to) {
                        val next = if (to > now) now + 1 else now - 1
                        move(now, next)
                        now = next
                    }
                    hold(now)
                }
            },
            contentAlignment = Alignment.Center,
        ) { Icon(NitrateIcons.Handle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** What can be done with a step: which episodes, how long a break, its place, and taking it out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StepSheet(state: OwnListState, at: Int, onMoved: (Int) -> Unit, onDismiss: () -> Unit) {
    val step = state.list.steps.getOrNull(at) ?: return
    NitrateSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text(step.title.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            step.detail?.let { PanelNote(it.text()) }
            when (step) {
                is ListStep.Episodes -> {
                    val back = stringResource(Res.string.orders_own_earlier)
                    val on = stringResource(Res.string.orders_own_later)
                    StepLine(stringResource(Res.string.orders_own_first), step.first.toString(), back, on, step.first > 1, step.first < step.last) { state.replace(at, step.copy(first = step.first + it)) }
                    StepLine(stringResource(Res.string.orders_own_last), step.last.toString(), back, on, step.last > step.first) { state.replace(at, step.copy(last = step.last + it)) }
                }
                is ListStep.Pause -> {
                    StepLine(
                        stringResource(Res.string.orders_own_length), step.amount.toString(), stringResource(Res.string.orders_own_shorter), stringResource(Res.string.orders_own_longer),
                        step.amount > 0, step.amount < LONGEST,
                    ) { state.replace(at, step.copy(amount = step.amount + it)) }
                    ChoiceLine(stringResource(Res.string.orders_own_unit), breakUnits(), step.unit) { state.replace(at, step.copy(unit = it)) }
                    PanelNote(stringResource(Res.string.orders_own_break_note))
                }
                else -> {}
            }
            ActionLine(stringResource(Res.string.orders_own_move_up), enabled = at > 0) { state.move(at, at - 1); onMoved(at - 1) }
            ActionLine(stringResource(Res.string.orders_own_move_down), enabled = at < state.list.steps.lastIndex) { state.move(at, at + 1); onMoved(at + 1) }
            ActionLine(stringResource(Res.string.orders_own_remove)) { onDismiss(); state.remove(at) }
            PanelDone(onDismiss)
        }
    }
}

private const val LONGEST = 99

@Composable
private fun breakUnits() = listOf(
    BreakUnit.DAY to stringResource(Res.string.orders_own_days), BreakUnit.WEEK to stringResource(Res.string.orders_own_weeks), BreakUnit.MONTH to stringResource(Res.string.orders_own_months),
)

/** Films and shows to add; a show asks which season. */
@Composable
private fun AddTitlesSheet(actions: AppActions, onDismiss: () -> Unit, onAdd: (List<ListStep>) -> Unit) {
    var show by remember { mutableStateOf<ListTitle?>(null) }
    val chosen = show
    if (chosen == null) TitleSearchSheet(actions, stringResource(Res.string.orders_own_add), null, stringResource(Res.string.orders_own_search), onDismiss = onDismiss) {
        if ((it.seasons?.size ?: 0) > 1) show = it else onAdd(ListSteps.of(it, it.seasons?.firstOrNull()))
    } else ChoiceSheet(chosen.name, onDismiss) { choice ->
        if (chosen.seasons.orEmpty().count { it.number > 0 } > 1) choice(stringResource(Res.string.orders_own_every_season), null) { onAdd(ListSteps.of(chosen)) }
        chosen.seasons.orEmpty().forEach { s ->
            val name = if (s.number == 0) stringResource(Res.string.orders_own_specials) else stringResource(Res.string.orders_own_season, s.number.toString())
            choice(name, null) { onAdd(ListSteps.of(chosen, s)) }
        }
    }
}

/** The library's films and shows by name, for a list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TitleSearchSheet(
    actions: AppActions, title: String, note: String?, label: String, startWith: String = "", showsOnly: Boolean = false,
    onDismiss: () -> Unit, above: @Composable () -> Unit = {}, onChoose: (ListTitle) -> Unit,
) {
    var term by remember { mutableStateOf(startWith) }
    val found = rememberListTitles(actions.server, term).filter { !showsOnly || it.seasons != null }
    NitrateSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            note?.let { PanelNote(it) }
            above()
            OutlinedTextField(term, { term = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), singleLine = true, label = { Text(label) })
            found.forEach { ActionLine(listOfNotNull(it.name, it.year?.toString()).joinToString("  ·  ")) { onChoose(it) } }
        }
    }
}

/** The admin's own playlists, one to begin a list from. */
@Composable
private fun PlaylistsSheet(actions: AppActions, onDismiss: () -> Unit, onChoose: (String) -> Unit) {
    var lists by remember { mutableStateOf<List<dev.nitrate.core.model.MediaItem>>(emptyList()) }
    LaunchedEffect(Unit) { runCatching { actions.server.playlists() }.onSuccess { lists = it } }
    ChoiceSheet(stringResource(Res.string.orders_own_from), onDismiss) { choice -> lists.forEach { choice(it.name, null) { onChoose(it.id) } } }
}
