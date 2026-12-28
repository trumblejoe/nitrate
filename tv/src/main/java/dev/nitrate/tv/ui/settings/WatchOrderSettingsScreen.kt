package dev.nitrate.tv.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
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
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.lists.ChoiceLine
import dev.nitrate.tv.ui.lists.OptionLine
import dev.nitrate.tv.ui.lists.StepLine
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.playlist.AboutPane
import dev.nitrate.tv.ui.playlist.OrderHeading
import dev.nitrate.tv.ui.playlist.RecommendedPill
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import dev.nitrate.tv.ui.theme.ThemedSwitch
import kotlinx.coroutines.launch

private const val MAIN = "main"
private const val NAMES = "names"
private const val OWN = "own"
private const val EDIT = "edit"

/** The line focus is on, of a page of them: given back when the page is come back to. */
private class Focus(val at: String?, val requester: FocusRequester, val onAt: (String) -> Unit) {
    fun line(key: String, first: Boolean = false): Modifier =
        (if (at == key || (at == null && first)) Modifier.focusRequester(requester) else Modifier).onFocusChanged { if (it.isFocused) onAt(key) }
}

/**
 * Settings → Watch orders (admins, Companion feature `watchordersadmin`): whether they are kept, names that
 * don't match, the admins' own lists, and each list with titles here, about the focused one beside them.
 */
@Composable
fun WatchOrderSettingsScreen(container: AppContainer) {
    val state = rememberWatchOrderAdmin(container)
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf(MAIN) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    // Where focus was on the main page, for coming back to it.
    var mainAt by rememberSaveable { mutableStateOf<String?>(null) }
    val mainList = rememberLazyListState()
    val back: () -> Unit = { page = if (page == EDIT) OWN else MAIN }
    BackHandler(enabled = page != MAIN) { back() }
    if (state.now == null) {
        Column(Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.orders_title), style = MaterialTheme.typography.headlineMedium)
            if (state.missing) Text(stringResource(R.string.orders_no_companion)) else state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        return
    }
    val edit: (String?) -> Unit = { editing = it; page = EDIT }
    when (page) {
        NAMES -> NamesPage(container, state)
        OWN -> OwnPage(state, edit)
        EDIT -> EditPage(container, editing) { scope.launch { state.load() }; page = OWN }
        else -> MainPage(state, mainList, mainAt, { mainAt = it }, onPage = { page = it }, onEdit = edit)
    }
}

/** A page's lines, and [about] what's focused beside them. */
@Composable
private fun Lines(title: String, list: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(), about: @Composable () -> Unit, content: LazyListScope.() -> Unit) =
    Row(Modifier.fillMaxSize().padding(horizontal = 46.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), list, contentPadding = PaddingValues(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item { Text(title, Modifier.padding(start = 12.dp, bottom = 10.dp), style = MaterialTheme.typography.headlineMedium) }
            content()
        }
        Box(Modifier.width(330.dp).fillMaxHeight().padding(vertical = 32.dp)) { about() }
    }

@Composable
private fun Line(label: String, value: String?, modifier: Modifier, recommended: Boolean = false, onClick: () -> Unit) = DenseListItem(
    selected = false, onClick = onClick, modifier = modifier.fillMaxWidth(),
    headlineContent = {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f, fill = false))
            if (recommended) RecommendedPill()
        }
    },
    trailingContent = value?.let { { Text(it) } },
)

@Composable
private fun Toggle(label: String, note: String?, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) = DenseListItem(
    selected = false, onClick = { onChange(!on) }, modifier = modifier.fillMaxWidth(),
    headlineContent = { Text(label) }, supportingContent = note?.let { { Text(it) } },
    trailingContent = { ThemedSwitch(checked = on, onCheckedChange = null) },
)

@Composable
private fun MainPage(state: WatchOrderAdminState, list: androidx.compose.foundation.lazy.LazyListState, at: String?, onAt: (String) -> Unit, onPage: (String) -> Unit, onEdit: (String?) -> Unit) {
    val now = state.now ?: return
    val requester = remember { FocusRequester() }
    // Which line to begin on is settled as the page opens; moving about it doesn't hand the requester on.
    val begin = remember { at }
    val focus = Focus(begin, requester, onAt)
    var open by remember { mutableStateOf<String?>(null) }
    val shown = now.orders.firstOrNull { "o" + it.name == at }
    LaunchedEffect(shown?.name) { shown?.let { kotlinx.coroutines.delay(250); state.loadDetail(it.name) } }
    Lines(stringResource(R.string.orders_title), list, about = { shown?.let { AboutList(it, state) } }) {
        state.error?.let { item { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) } }
        if (now.oldPlugin) item { Text(stringResource(R.string.orders_old_plugin), Modifier.padding(12.dp)) }
        item {
            Toggle(stringResource(R.string.orders_keep), stringResource(if (now.on) R.string.orders_keep_note else R.string.orders_off_note), now.on, focus.line("keep", first = true)) {
                if (now.on || !now.oldPlugin) state.turn(it)
            }
        }
        if (!now.on) return@Lines
        item { Line(stringResource(R.string.orders_names), stringResource(R.string.orders_names_count, now.notFound.size), focus.line(NAMES)) { onPage(NAMES) } }
        item { Line(stringResource(R.string.orders_own), now.own.size.toString(), focus.line(OWN)) { onPage(OWN) } }
        if (now.orders.isEmpty()) {
            if (!now.oldPlugin) item { Text(stringResource(R.string.orders_not_here_yet), Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            return@Lines
        }
        item { OrderHeading(stringResource(R.string.orders_lists)) }
        items(now.orders, key = { it.name }) { o -> Line(o.name, stringResource(R.string.orders_of, o.here, o.titles), focus.line("o" + o.name), o.recommended) { open = o.name } }
    }
    TakeFocus(requester)
    now.orders.firstOrNull { it.name == open }?.let { ListDialog(it, state, onEdit) { open = null } }
}

/** About a list: what it is, how it is marked, and what the library lacks of it (numbers only). */
@Composable
private fun AboutList(order: AdminWatchOrder, state: WatchOrderAdminState) = AboutPane(Modifier.fillMaxWidth()) {
    val on = stringResource(R.string.orders_on)
    val off = stringResource(R.string.orders_off)
    Text(order.name, style = MaterialTheme.typography.titleLarge)
    order.description?.let { Text(it) }
    Fact(stringResource(R.string.orders_recommended), if (order.recommended) on else off)
    Fact(stringResource(R.string.orders_show_missing), if (order.showMissing) on else off)
    val detail = state.detail(order.name)
    Text(
        if (order.missing > 0) pluralStringResource(R.plurals.orders_missing, order.missing, order.missing) else stringResource(R.string.orders_missing_none),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    detail?.shows?.take(SHOWS)?.forEach { Fact(it.show, if (it.here) it.codes.joinToString(", ") else stringResource(R.string.orders_missing_show)) }
    detail?.shows?.drop(SHOWS)?.takeIf { it.isNotEmpty() }?.let { Text(pluralStringResource(R.plurals.orders_missing_more, it.size, it.size)) }
    detail?.films?.takeIf { it > 0 }?.let { Text(pluralStringResource(R.plurals.orders_missing_films, it, it)) }
    detail?.breaks?.takeIf { it > 0 }?.let { Text(pluralStringResource(R.plurals.orders_breaks_count, it, it)) }
}

/** The shows the panel has room for. */
private const val SHOWS = 5

@Composable
private fun Fact(label: String, value: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(label, Modifier.weight(1f))
    Text(value, Modifier.weight(0.8f), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
}

/** What can be set about a list; one of the admins' own is edited and deleted here too. */
@Composable
private fun ListDialog(order: AdminWatchOrder, state: WatchOrderAdminState, onEdit: (String?) -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    var deleting by remember { mutableStateOf(false) }
    if (!deleting) TvDialog(onDismiss) {
        Text(order.name, style = MaterialTheme.typography.headlineSmall)
        Toggle(stringResource(R.string.orders_recommended), stringResource(R.string.orders_recommended_note), order.recommended, Modifier.focusRequester(first)) { state.mark(order.name, recommended = it) }
        Toggle(stringResource(R.string.orders_show_missing), stringResource(R.string.orders_show_missing_note), order.showMissing) { state.mark(order.name, showMissing = it) }
        if (order.own) {
            OptionLine(stringResource(R.string.orders_own_edit), false) { onDismiss(); onEdit(order.name) }
            OptionLine(stringResource(R.string.orders_own_delete), false) { deleting = true }
        }
        TakeFocus(first)
    } else AskDialog(
        stringResource(R.string.orders_own_delete_title, order.name), stringResource(R.string.orders_own_delete_note), stringResource(R.string.orders_own_keep), stringResource(R.string.orders_own_delete),
        onDismiss = { deleting = false },
    ) { state.delete(order.name) {}; onDismiss() }
}

/** Asks before something is lost: [stay] has focus. */
@Composable
private fun AskDialog(title: String, note: String, stay: String, go: String, onDismiss: () -> Unit, onGo: () -> Unit) {
    val first = remember { FocusRequester() }
    TvDialog(onDismiss) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(note)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(stay) }
            OutlinedButton(onClick = onGo) { Text(go) }
        }
        TakeFocus(first)
    }
}

/** Shows the lists have under a name of their own: which show each one is here. */
@Composable
private fun NamesPage(container: AppContainer, state: WatchOrderAdminState) {
    val now = state.now ?: return
    val first = remember { FocusRequester() }
    var naming by remember { mutableStateOf<String?>(null) }
    val top = (now.names.map { it.listed } + now.notFound).firstOrNull()
    fun line(name: String) = if (name == top) Modifier.focusRequester(first) else Modifier
    Lines(stringResource(R.string.orders_names), about = {}) {
        state.error?.let { item { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) } }
        item { Text(stringResource(R.string.orders_names_note), Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (now.names.isNotEmpty()) {
            item { OrderHeading(stringResource(R.string.orders_names_here)) }
            items(now.names, key = { "n" + it.listed }) { n -> Line(n.listed, stringResource(R.string.orders_names_here_as, n.here), line(n.listed)) { naming = n.listed } }
        }
        if (now.notFound.isNotEmpty()) {
            item { OrderHeading(stringResource(R.string.orders_names_not_found)) }
            items(now.notFound, key = { "f$it" }) { n -> Line(n, null, line(n)) { naming = n } }
        }
        if (top == null) item { DenseListItem(selected = false, onClick = {}, modifier = Modifier.focusRequester(first), headlineContent = { Text(stringResource(R.string.orders_names_none)) }) }
    }
    if (naming == null) TakeFocus(first, top)
    naming?.let { listed ->
        SearchDialog(container, listed, stringResource(R.string.orders_names_choose), stringResource(R.string.orders_search_shows), startWith = listed, showsOnly = true, onDismiss = { naming = null }, above = {
            if (now.names.any { it.listed == listed }) OptionLine(stringResource(R.string.orders_names_forget), false) { naming = null; state.name(listed, null) }
        }) { naming = null; state.name(listed, it.line.removePrefix("@").trim()) }
    }
}

/** The lists the admins made here. */
@Composable
private fun OwnPage(state: WatchOrderAdminState, onEdit: (String?) -> Unit) {
    val first = remember { FocusRequester() }
    var open by remember { mutableStateOf<String?>(null) }
    val own = state.now?.own.orEmpty()
    Lines(stringResource(R.string.orders_own), about = {}) {
        state.error?.let { item { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) } }
        item { Text(stringResource(R.string.orders_own_note), Modifier.padding(start = 12.dp, bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Line(stringResource(R.string.orders_own_new), null, Modifier.focusRequester(first)) { onEdit(null) } }
        items(own, key = { it.name }) { o -> Line(o.name, stringResource(R.string.orders_of, o.here, o.titles), Modifier, o.recommended) { open = o.name } }
    }
    TakeFocus(first, own.size)
    own.firstOrNull { it.name == open }?.let { ListDialog(it, state, onEdit) { open = null } }
}

/** A list of the admins' own being put together ([name] null: a new one). OK on a step opens what can be done with it. */
@Composable
private fun EditPage(container: AppContainer, name: String?, onDone: () -> Unit) {
    val state = rememberOwnList(container, name)
    val first = remember { FocusRequester() }
    var adding by remember { mutableStateOf(false) }
    var beginning by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf<Int?>(null) }
    var leaving by remember { mutableStateOf(false) }
    BackHandler(enabled = state.changed) { leaving = true }
    Lines(if (state.made) stringResource(R.string.orders_own_title) else state.list.name, about = {
        AboutPane(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.orders_own_steps_help))
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.skipped > 0) Text(pluralStringResource(R.plurals.orders_own_skipped, state.skipped, state.skipped))
        }
    }) {
        if (!state.ready) return@Lines
        // Its name is what people follow it by, so it is chosen once.
        if (state.made) item {
            TvTextField(state.list.name, { n -> state.edit { it.copy(name = n) } }, stringResource(R.string.orders_own_name), Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).focusRequester(first))
        }
        item {
            TvTextField(
                state.list.description, { d -> state.edit { it.copy(description = d) } }, stringResource(R.string.orders_own_description),
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).then(if (state.made) Modifier else Modifier.focusRequester(first)),
            )
        }
        // Above the steps, so saving a long list isn't a walk to its end.
        item {
            Row(Modifier.padding(start = 12.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { adding = true }) { Text(stringResource(R.string.orders_own_add)) }
                OutlinedButton(onClick = { state.add(listOf(ListStep.Pause(1, BreakUnit.WEEK))); step = state.list.steps.lastIndex }) { Text(stringResource(R.string.orders_own_break)) }
                if (state.made && state.list.steps.isEmpty()) OutlinedButton(onClick = { beginning = true }) { Text(stringResource(R.string.orders_own_from)) }
                else Button(onClick = { state.save(onDone) }, enabled = state.canSave) { Text(stringResource(R.string.orders_own_save)) }
            }
        }
        item { OrderHeading(stringResource(R.string.orders_own_steps)) }
        if (state.list.steps.isEmpty()) item { Text(stringResource(R.string.orders_own_empty), Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        itemsIndexed(state.list.steps) { i, s ->
            DenseListItem(
                selected = false, onClick = { step = i }, modifier = Modifier.fillMaxWidth(),
                leadingContent = { Text((i + 1).toString(), Modifier.width(32.dp)) },
                headlineContent = { Text(s.title.text()) }, supportingContent = s.detail?.let { { Text(it.text()) } },
            )
        }
    }
    if (state.ready) TakeFocus(first)
    if (adding) AddDialog(container, onDismiss = { adding = false }) { state.add(it); adding = false }
    if (beginning) PlaylistsDialog(container, onDismiss = { beginning = false }) { beginning = false; state.beginFrom(it) }
    step?.let { at -> StepDialog(state, at, onMoved = { step = it }) { step = null } }
    if (leaving) AskDialog(
        stringResource(R.string.orders_own_leave_title), stringResource(R.string.orders_own_leave_note), stringResource(R.string.orders_own_stay), stringResource(R.string.orders_own_leave),
        onDismiss = { leaving = false }, onGo = onDone,
    )
}

private const val LONGEST = 99

/** What can be done with a step: which episodes, how long a break, its place, and taking it out. */
@Composable
private fun StepDialog(state: OwnListState, at: Int, onMoved: (Int) -> Unit, onDismiss: () -> Unit) {
    val step = state.list.steps.getOrNull(at) ?: return
    val first = remember { FocusRequester() }
    TvDialog(onDismiss) {
        Text(step.title.text(), style = MaterialTheme.typography.headlineSmall)
        step.detail?.let { Text(it.text(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        when (step) {
            is ListStep.Episodes -> {
                val back = stringResource(R.string.orders_own_earlier)
                val on = stringResource(R.string.orders_own_later)
                StepLine(stringResource(R.string.orders_own_first), step.first.toString(), back, on) { by -> (step.first + by).let { if (it in 1..step.last) state.replace(at, step.copy(first = it)) } }
                StepLine(stringResource(R.string.orders_own_last), step.last.toString(), back, on) { by -> (step.last + by).let { if (it >= step.first) state.replace(at, step.copy(last = it)) } }
            }
            is ListStep.Pause -> {
                StepLine(stringResource(R.string.orders_own_length), step.amount.toString(), stringResource(R.string.orders_own_shorter), stringResource(R.string.orders_own_longer)) { by ->
                    (step.amount + by).let { if (it in 0..LONGEST) state.replace(at, step.copy(amount = it)) }
                }
                val units = listOf(BreakUnit.DAY to R.string.orders_own_days, BreakUnit.WEEK to R.string.orders_own_weeks, BreakUnit.MONTH to R.string.orders_own_months)
                ChoiceLine(stringResource(R.string.orders_own_unit), units.map { (u, name) -> u to stringResource(name) }, step.unit) { state.replace(at, step.copy(unit = it)) }
                Text(stringResource(R.string.orders_own_break_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {}
        }
        // Both always there, so focus stays on the one being pressed.
        OptionLine(stringResource(R.string.orders_own_move_up), false, Modifier.focusRequester(first)) { if (at > 0) { state.move(at, at - 1); onMoved(at - 1) } }
        OptionLine(stringResource(R.string.orders_own_move_down), false) { if (at < state.list.steps.lastIndex) { state.move(at, at + 1); onMoved(at + 1) } }
        Text(stringResource(R.string.orders_own_place, at + 1, state.list.steps.size), Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OptionLine(stringResource(R.string.orders_own_remove), false) { onDismiss(); state.remove(at) }
        TakeFocus(first)
    }
}

/** Films and shows to add; a show asks which season. */
@Composable
private fun AddDialog(container: AppContainer, onDismiss: () -> Unit, onAdd: (List<ListStep>) -> Unit) {
    var show by remember { mutableStateOf<ListTitle?>(null) }
    val chosen = show
    if (chosen == null) {
        SearchDialog(container, stringResource(R.string.orders_own_add), null, stringResource(R.string.orders_own_search), onDismiss = onDismiss) {
            if ((it.seasons?.size ?: 0) > 1) show = it else onAdd(ListSteps.of(it, it.seasons?.firstOrNull()))
        }
        return
    }
    val first = remember { FocusRequester() }
    TvDialog({ show = null }) {
        Text(chosen.name, style = MaterialTheme.typography.headlineSmall)
        OptionLine(stringResource(R.string.orders_own_every_season), false, Modifier.focusRequester(first)) { onAdd(ListSteps.of(chosen)) }
        chosen.seasons.orEmpty().forEach { s ->
            OptionLine(if (s.number == 0) stringResource(R.string.orders_own_specials) else stringResource(R.string.orders_own_season, s.number.toString()), false) { onAdd(ListSteps.of(chosen, s)) }
        }
        TakeFocus(first)
    }
}

/** The library's films and shows by name, for a list. */
@Composable
private fun SearchDialog(
    container: AppContainer, title: String, note: String?, label: String, startWith: String = "", showsOnly: Boolean = false,
    onDismiss: () -> Unit, above: @Composable () -> Unit = {}, onChoose: (ListTitle) -> Unit,
) {
    val first = remember { FocusRequester() }
    var term by remember { mutableStateOf(startWith) }
    val found = rememberListTitles(container.server, term).filter { !showsOnly || it.seasons != null }
    TvDialog(onDismiss) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        note?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        TvTextField(term, { term = it }, label, Modifier.fillMaxWidth().focusRequester(first))
        above()
        found.forEach { t -> OptionLine(listOfNotNull(t.name, t.year?.toString()).joinToString("  ·  "), false) { onChoose(t) } }
        TakeFocus(first)
    }
}

/** The admin's own playlists, one to begin a list from. */
@Composable
private fun PlaylistsDialog(container: AppContainer, onDismiss: () -> Unit, onChoose: (String) -> Unit) {
    var lists by remember { mutableStateOf<List<dev.nitrate.core.model.MediaItem>?>(null) }
    LaunchedEffect(Unit) { lists = runCatching { container.server.playlists() }.getOrDefault(emptyList()) }
    val shown = lists ?: return
    val first = remember { FocusRequester() }
    TvDialog(onDismiss) {
        Text(stringResource(R.string.orders_own_from), style = MaterialTheme.typography.headlineSmall)
        if (shown.isEmpty()) OptionLine(stringResource(R.string.orders_own_no_playlists), false, Modifier.focusRequester(first), onDismiss)
        shown.forEachIndexed { i, p -> OptionLine(p.name, false, if (i == 0) Modifier.focusRequester(first) else Modifier) { onChoose(p.id) } }
        TakeFocus(first)
    }
}
