package dev.nitrate.mobile.ui

import androidx.compose.ui.focus.focusRequester
import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nitrate.android.viewmodel.RowsState
import dev.nitrate.android.viewmodel.RowsViewModel
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.LibraryTab
import dev.nitrate.core.pages.LibraryTabKind
import dev.nitrate.core.pages.LibraryTabs
import dev.nitrate.core.pages.PageSection
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.sections_add_own
import dev.nitrate.mobile.ui.res.sections_change
import dev.nitrate.mobile.ui.res.sections_edit
import dev.nitrate.mobile.ui.res.sections_edit_rows
import dev.nitrate.mobile.ui.res.sections_heading
import dev.nitrate.mobile.ui.res.sections_move_down
import dev.nitrate.mobile.ui.res.sections_move_up
import dev.nitrate.mobile.ui.res.sections_name
import dev.nitrate.mobile.ui.res.sections_no_rows
import dev.nitrate.mobile.ui.res.sections_nothing_here
import dev.nitrate.mobile.ui.res.sections_own_default_name
import dev.nitrate.mobile.ui.res.sections_own_title
import dev.nitrate.mobile.ui.res.sections_remove
import dev.nitrate.mobile.ui.res.sections_rename
import dev.nitrate.mobile.ui.res.sections_rename_title
import dev.nitrate.mobile.ui.res.sections_save
import dev.nitrate.mobile.ui.res.sections_show
import dev.nitrate.mobile.ui.res.sections_title
import org.jetbrains.compose.resources.stringResource

/**
 * A page's name as the way to its sections ("Films ⌄", core `PageSections`): tapping it opens the
 * sections ([onClick]); the section showing sits under it in small capitals. With one section (or
 * none), just the name.
 */
@Composable
fun SectionTitle(name: String, section: String?, onClick: (() -> Unit)?, modifier: Modifier = Modifier, /** The section is said but not written (a full list: the page speaks for itself). */ quiet: Boolean = false) {
    val accent = accentColor()
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = stringResource(Res.string.sections_change), onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = listOfNotNull(name, section).joinToString(", ") }
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, color = onPage(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (onClick != null) Icon(Icons.Default.KeyboardArrowDown, null, tint = onPage(), modifier = Modifier.padding(start = 2.dp).size(26.dp))
        }
        if (section != null && !quiet) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.padding(top = 1.dp)) {
            Box(Modifier.width(3.dp).height(13.dp).background(accent, RoundedCornerShape(2.dp)))
            Text(section.uppercase(), style = MaterialTheme.typography.labelMedium, letterSpacing = 1.6.sp, fontWeight = FontWeight.SemiBold, color = onPage().copy(alpha = 0.68f), maxLines = 1)
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
/** The sections of [name]'s page in a sheet: the one showing ticked; [onEdit] (not in easy mode) at the end. */
@Composable
fun SectionSheet(name: String, sections: List<PageSection>, current: String?, onChoose: (String) -> Unit, onEdit: (() -> Unit)?, onDismiss: () -> Unit) {
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(bottom = 24.dp)) {
            Text(name, style = glassTitleStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp))
            Text(
                stringResource(Res.string.sections_heading), style = MaterialTheme.typography.labelMedium, letterSpacing = 1.6.sp, fontWeight = FontWeight.SemiBold,
                color = accentColor(), modifier = Modifier.padding(start = 24.dp, top = 2.dp, bottom = 8.dp),
            )
            sections.forEach { s ->
                val on = s.id == current
                Row(
                    Modifier.fillMaxWidth().selectable(selected = on, role = Role.RadioButton, onClick = { onChoose(s.id); onDismiss() })
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        s.label.text(), style = MaterialTheme.typography.titleMedium, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        color = if (on) accentTextColor() else Color.White, modifier = Modifier.weight(1f),
                    )
                    if (on) Icon(Icons.Default.Check, null, tint = accentTextColor())
                }
            }
            if (onEdit != null) TextButton(onClick = { onDismiss(); onEdit() }, modifier = Modifier.padding(start = 12.dp, top = 6.dp)) {
                Text(stringResource(Res.string.sections_edit), color = accentTextColor(), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Wide windows (tablets, iPad, desktop): a page's sections as a column down its left, the one
 * showing marked, in place of the sheet.
 */
@Composable
fun SectionColumn(sections: List<PageSection>, current: String?, onChoose: (String) -> Unit, onEdit: (() -> Unit)?, modifier: Modifier = Modifier) {
    val accent = accentColor()
    Column(modifier.width(220.dp).fillMaxHeight().padding(start = 12.dp, top = 8.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        sections.forEach { s ->
            val on = s.id == current
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
                    .background(if (on) accent.copy(alpha = 0.22f) else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab, onClick = { onChoose(s.id) })
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(s.label.text(), style = MaterialTheme.typography.titleSmall, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) accentTextColor() else onPage(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (on) Box(Modifier.size(6.dp).background(accent, CircleShape))
            }
        }
        if (onEdit != null) TextButton(onClick = onEdit) { Text(stringResource(Res.string.sections_edit), color = accentTextColor()) }
    }
}

/**
 * A section that's a page of rows (a library's Genres, Studios, Decades or own section, a page pinned
 * to Home): its rows as Home's, each with its own look, arranged from the page's Customize ([customizing]).
 */
@Composable
fun SectionRows(
    actions: AppActions,
    vmKey: String,
    pageKey: String,
    pageName: String,
    libraryId: String?,
    loadBuiltIn: suspend () -> List<dev.nitrate.core.rows.MediaRow>,
    loadProgress: ((Set<String>) -> kotlinx.coroutines.flow.Flow<dev.nitrate.core.rows.RowsProgress>)?,
    empty: String = stringResource(Res.string.sections_no_rows),
    contentPadding: PaddingValues = PaddingValues(top = 16.dp, bottom = bottomInset(16.dp)),
    top: (@Composable () -> Unit)? = null,
    customizing: Boolean = false,
    onCustomized: () -> Unit = {},
    list: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
) {
    val c = actions.container
    val vm = viewModel(key = vmKey) { RowsViewModel(pageKey, loadBuiltIn, c.displaySettings, c.server, c.serverChanges, cache = c.dataCache, loadProgressSkipping = loadProgress) }
    val state by vm.state.collectAsStateWithLifecycle()
    val overrides by vm.overrides.collectAsStateWithLifecycle()
    if (customizing) CustomizeSheet(null, PagePanel(pageName, vm, libraryId), actions, onDismiss = onCustomized)
    when (val s = state) {
        RowsState.Loading -> Column { top?.invoke(); RowsPlaceholder() }
        is RowsState.Error -> Column { top?.invoke(); ErrorMessage(s.message, vm::refresh) }
        is RowsState.Loaded -> {
            PrefetchRows(list, s.rows, overrides, actions.server)
            val shown = s.rows.filter { it.items.isNotEmpty() }
            LazyColumn(state = list, contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(26.dp)) {
                if (top != null) item(key = "top") { top() }
                if (shown.isEmpty()) item(key = "empty") {
                    Text(empty, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = ScreenPadding))
                }
                items(shown, key = { it.key }) { row ->
                    Box(Modifier.animateItem()) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalPagePanel provides remember(vm) { PagePanel(pageName, vm, libraryId) }, LocalTitleThemePage provides dev.nitrate.core.pages.PageLooks.ownerOf(pageKey)) {
                            CinematicRow(row, overrides[row.key] ?: row.defaultDisplay, actions, onDisplay = { vm.save(row, it) })
                        }
                    }
                }
            }
        }
    }
}

/** Titles [load]ed once, as a grid of Home's cards (a library's Collections, a music library's Playlists). */
@Composable
fun ItemsGrid(actions: AppActions, key: String, square: Boolean = false, empty: String = stringResource(Res.string.sections_nothing_here), load: suspend () -> List<MediaItem>) {
    val items by produceState<List<MediaItem>?>(null, key) { value = runCatching { load() }.getOrDefault(emptyList()) }
    val shape = if (square) CardShape.SQUARE else CardShape.POSTER
    val list = items
    val prefs = LocalDisplayPrefs.current
    when {
        list == null -> GridPlaceholder(minWidth = if (square) 150.dp else POSTER_MIN, aspect = if (square) 1f else 2f / 3f)
        list.isEmpty() -> Text(empty, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(ScreenPadding))
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = if (square) 150.dp else POSTER_MIN),
            contentPadding = screenListPadding(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Steady where the libraries are (core `Steady.listView`): the first large, as in the library's own list.
            val steady = !square && dev.nitrate.core.pages.Steady.listView(prefs) == dev.nitrate.core.pages.BrowseView.STEADY
            if (steady) item(key = "large", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { SteadyFirst(list.first(), actions, onOpen = { actions.open(list.first()) }, playing = true) }
            items(if (steady) list.drop(1) else list, key = { it.id }) { item ->
                MediaCard(item = item, imageUrl = actions.server.cardImage(item, shape), shape = shape, title = item.name, onClick = { actions.open(item) }, onPlay = actions.cardPlay(item))
            }
        }
    }
}

/**
 * A library's sections arranged (the same stored list as the TV's Settings → Display → Pages): each
 * shown or hidden, moved, renamed, its rows edited (rows sections), your own removed, and "Add your
 * own section". At least one stays shown (core `LibraryTabs.shown`).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun EditSectionsSheet(actions: AppActions, library: MediaItem, saved: List<LibraryTab>, hasRecommended: Boolean, music: Boolean, onDismiss: () -> Unit) {
    val user = actions.server.userId ?: return onDismiss()
    val scope = rememberCoroutineScope()
    val tabs = LibraryTabs.resolve(saved, hasRecommended, music)
    fun save(next: List<LibraryTab>) { scope.launch { actions.container.displaySettings.saveLibraryTabs(user, library.id, next) } }
    var renaming by remember { mutableStateOf<LibraryTab?>(null) }
    var adding by remember { mutableStateOf(false) }
    var editingRows by remember { mutableStateOf<LibraryTab?>(null) }
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(bottom = 24.dp)) {
            Text(stringResource(Res.string.sections_title, library.name), style = glassTitleStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
            tabs.forEachIndexed { i, tab ->
                val shownCount = tabs.count { !it.hidden }
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tab.label.text(), style = MaterialTheme.typography.titleMedium, color = if (tab.hidden) Color.White.copy(alpha = 0.55f) else Color.White)
                        Text(tab.kind.detail.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { save(LibraryTabs.move(tabs, tab.id, -1)) }, enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, stringResource(Res.string.sections_move_up, tab.label.text())) }
                    IconButton(onClick = { save(LibraryTabs.move(tabs, tab.id, 1)) }, enabled = i < tabs.lastIndex) { Icon(Icons.Default.KeyboardArrowDown, stringResource(Res.string.sections_move_down, tab.label.text())) }
                    Switch(
                        checked = !tab.hidden,
                        // The last one shown stays.
                        onCheckedChange = { on -> if (on || shownCount > 1) save(tabs.map { if (it.id == tab.id) it.copy(hidden = !on) else it }) },
                        modifier = Modifier.labelled(stringResource(Res.string.sections_show, tab.label.text())),
                    )
                }
                Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = { renaming = tab }) { Text(stringResource(Res.string.sections_rename), color = accentTextColor()) }
                    if (tab.kind in setOf(LibraryTabKind.OWN, LibraryTabKind.GENRES, LibraryTabKind.STUDIOS, LibraryTabKind.DECADES)) {
                        TextButton(onClick = { editingRows = tab }) { Text(stringResource(Res.string.sections_edit_rows), color = accentTextColor()) }
                    }
                    if (tab.kind == LibraryTabKind.OWN) TextButton(onClick = { save(tabs.filterNot { it.id == tab.id }) }) { Text(stringResource(Res.string.sections_remove), color = accentTextColor()) }
                }
            }
            TextButton(onClick = { adding = true }, modifier = Modifier.padding(start = 12.dp, top = 8.dp)) {
                Text(stringResource(Res.string.sections_add_own), color = accentTextColor(), fontWeight = FontWeight.SemiBold)
            }
        }
    }
    val kindNames = dev.nitrate.core.pages.LibraryTabKind.entries.associateWith { it.label.text() }
    renaming?.let { tab ->
        SectionNameDialog(stringResource(Res.string.sections_rename_title), tab.label.text(), onDismiss = { renaming = null }) { name ->
            save(tabs.map { if (it.id == tab.id) it.copy(title = name.trim().takeIf { n -> n.isNotEmpty() && n != kindNames[it.kind] }) else it })
            renaming = null
        }
    }
    val defaultOwnName = stringResource(Res.string.sections_own_default_name)
    if (adding) SectionNameDialog(stringResource(Res.string.sections_own_title), "", onDismiss = { adding = false }) { name ->
        save(tabs + LibraryTabs.newOwn(tabs, name.trim().ifEmpty { defaultOwnName }))
        adding = false
    }
    editingRows?.let { tab ->
        val c = actions.container
        val pageKey = LibraryTabs.pageKey(library.id, tab)
        val vm = viewModel(key = "section-setup-${library.id}-${tab.id}") { RowsViewModel(pageKey, { emptyList() }, c.displaySettings, c.server, c.serverChanges, cache = c.dataCache) }
        PageEditor("${library.name} · ${tab.label.text()}", vm, actions, libraryId = library.id, onDone = { editingRows = null })
    }
}

@Composable
private fun SectionNameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(Res.string.sections_name)) }) },
        confirmButton = { TextButton(onClick = { onSave(name) }) { Text(stringResource(Res.string.sections_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** A page's sections, told by the page ([ReportSections]) to what shows them outside it (the wide rail). */
@androidx.compose.runtime.Stable
class SectionHost {
    var sections by mutableStateOf<List<PageSection>>(emptyList())
    var current by mutableStateOf<String?>(null)
    var onSelect: (String) -> Unit = {}
}

val LocalSectionHost = androidx.compose.runtime.staticCompositionLocalOf<SectionHost?> { null }

/** Whether the main screen shows its rail down the left (a wide window) instead of the floating pill. */
val LocalNavRail = androidx.compose.runtime.compositionLocalOf { false }

@Composable
fun ReportSections(sections: List<PageSection>, current: String?, onSelect: (String) -> Unit) {
    val host = LocalSectionHost.current ?: return
    androidx.compose.runtime.SideEffect { host.sections = sections; host.current = current; host.onSelect = onSelect }
    androidx.compose.runtime.DisposableEffect(host) { onDispose { host.sections = emptyList(); host.current = null; host.onSelect = {} } }
}

/**
 * Wide windows: the main screen's tabs as a rail down the left in place of the floating pill, each
 * its icon and words; the selected tab's page sections ([host], Home's pinned pages) indented under it.
 */
@Composable
fun SideRail(tabs: List<NavTab>, selected: Int, onSelect: (Int) -> Unit, host: SectionHost, modifier: Modifier = Modifier, focus: androidx.compose.ui.focus.FocusRequester? = null) {
    val accent = accentColor()
    // The theme's own colours (light or dark), never fixed white: the rail is part of the page, on its own ground.
    val words = MaterialTheme.colorScheme.onSurface
    val chosen = accentTextColor()
    Column(
        modifier.width(240.dp).fillMaxHeight()
            .background(pageGround())
            .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars)
            .padding(horizontal = 12.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Wordmark(Modifier.padding(start = 12.dp, bottom = 16.dp))
        tabs.forEachIndexed { i, tab ->
            val on = i == selected
            val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(if (on) accent.copy(alpha = 0.22f) else Color.Transparent)
                    .then(if (on && focus != null) Modifier.focusRequester(focus) else Modifier)
                    .focusRing(source, 24.dp)
                    .selectable(selected = on, interactionSource = source, indication = androidx.compose.material3.ripple(), role = Role.Tab, onClick = { onSelect(i) })
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(tab.icon, null, tint = if (on) chosen else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(tab.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = if (on) chosen else words)
            }
            if (on && host.sections.size > 1) host.sections.forEach { s ->
                val here = s.id == host.current
                val sectionSource = remember(s.id) { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Row(Modifier.padding(start = 30.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(2.dp).fillMaxHeight().background(accent.copy(alpha = 0.5f)))
                    Row(
                        Modifier.padding(start = 6.dp).fillMaxWidth().clip(MaterialTheme.shapes.medium)
                            .focusRing(sectionSource, 16.dp)
                            .selectable(selected = here, interactionSource = sectionSource, indication = androidx.compose.material3.ripple(), role = Role.Tab, onClick = { host.onSelect(s.id) })
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(s.label.text(), style = MaterialTheme.typography.bodyMedium, fontWeight = if (here) FontWeight.Bold else FontWeight.Normal, color = if (here) chosen else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (here) Box(Modifier.size(6.dp).background(accent, CircleShape))
                    }
                }
            }
        }
    }
}
