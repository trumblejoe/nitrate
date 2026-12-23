package dev.nitrate.tv.ui.pages

import dev.nitrate.android.words.text
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import dev.nitrate.core.pages.applyToPage
import dev.nitrate.core.pages.applyEverywhere
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.viewmodel.RowsViewModel
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.pages.PageLook
import dev.nitrate.core.pages.PageLooks
import dev.nitrate.core.pages.RowExtent
import dev.nitrate.core.pages.RowPlace
import dev.nitrate.core.pages.PageArrangement
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.tv.ui.rows.ChoiceItem
import dev.nitrate.tv.ui.rows.ignoreHeldSelect
import dev.nitrate.tv.ui.rows.rowLookItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import dev.nitrate.tv.R

/** The app's container, for screens deep in a page that save settings (the Customize panel). */
val LocalTvContainer = staticCompositionLocalOf<AppContainer?> { null }

/** The rows of the page (or tab) showing, provided by whoever owns them, for the Customize panel. */
val LocalPageRows = compositionLocalOf<RowsViewModel?> { null }

/** The top-level page a page frame shows (its theme, background and layout go by it). */
val LocalLayoutPage = staticCompositionLocalOf<String?> { null }

/** Where the Customize panel opens from: the page frame ([dev.nitrate.tv.ui.home.ThemedPage]) holds it. */
val LocalCustomizeHost = staticCompositionLocalOf<CustomizeHost?> { null }

/** The panel's tabs, by how far a change reaches: this row, this page, or every library and the display profile. */
/** How far a change in Customize reaches, nearest first. This section only on pages with sections (Home, libraries). */
enum class CustomizeSection(val label: Int) { ROW(R.string.customize_panel_tab_row), SECTION(R.string.customize_panel_tab_section), PAGE(R.string.customize_panel_tab_page), MENU(R.string.customize_panel_tab_menu), EVERYWHERE(R.string.customize_panel_tab_everywhere) }

/**
 * The view of the tab showing (a library's All, Unwatched, Collections, Genres, Studios, Decades or
 * own tab, or a page pinned to Home), told by the tab while it shows ([ReportTabView]) so the panel's
 * View acts on it, saving where the tab keeps it. [rows] is whether it shows as its rows now (null: a
 * list tab, with no Rows choice); [columns] is the count shown now.
 */
class TabViewChoice(
    val tab: String,
    val rows: Boolean?,
    val view: dev.nitrate.core.pages.BrowseView,
    /** The user's count; null for Automatic (posters: decided by the room there is). */
    val columns: Int?,
    val onRows: () -> Unit,
    val onView: (dev.nitrate.core.pages.BrowseView) -> Unit,
    /** A count, or null for Automatic. */
    val onColumns: (Int?) -> Unit,
    /** This tab's Composition pattern and Collage lines (offered under the view when it's chosen). */
    val composition: dev.nitrate.core.pages.Composition = dev.nitrate.core.pages.Composition.HIERARCHICAL,
    val lines: dev.nitrate.core.pages.CollageLines = dev.nitrate.core.pages.CollageLines.GENRE,
    val onComposition: (dev.nitrate.core.pages.Composition) -> Unit = {},
    val onLines: (dev.nitrate.core.pages.CollageLines) -> Unit = {},
    /** This list laid out with details and artwork, not posters first (null: the Default Layout's); [onGridDetails] null where it has no grid of its own. */
    val gridDetails: Boolean? = null,
    val onGridDetails: ((Boolean?) -> Unit)? = null,
)

/**
 * Tells the page's Customize panel the view of the tab showing (while it shows). Changing the view
 * from the panel rebuilds the tab behind it; once the panel closes, focus goes to [refocus] (the
 * bar's first button, else the chosen tab) so it's never left on nothing.
 */
@Composable
fun ReportTabView(choice: TabViewChoice, refocus: FocusRequester?) {
    val host = LocalCustomizeHost.current ?: return
    val reported = remember { arrayOfNulls<TabViewChoice>(1) }
    androidx.compose.runtime.SideEffect { reported[0] = choice; host.view = choice }
    androidx.compose.runtime.DisposableEffect(host) {
        onDispose { if (host.view != null && host.view === reported[0]) host.view = null }
    }
    val latest by androidx.compose.runtime.rememberUpdatedState(choice)
    val open = host.request != null
    var atOpen by remember { mutableStateOf<Pair<Boolean?, dev.nitrate.core.pages.BrowseView>?>(null) }
    LaunchedEffect(open) {
        if (open) { atOpen = latest.rows to latest.view; return@LaunchedEffect }
        val before = atOpen ?: return@LaunchedEffect
        atOpen = null
        if (before == (latest.rows to latest.view) || refocus == null) return@LaunchedEffect
        repeat(30) {
            kotlinx.coroutines.delay(40)
            if (runCatching { refocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
}

/** What the panel was opened for: a row (with the rows it's in), or just the page. */
data class CustomizeRequest(val row: MediaRow?, val vm: RowsViewModel?, val section: CustomizeSection)

/**
 * Held by the page frame, so the panel stays open while the page behind it changes (a row's style,
 * or the page going from rows to full-screen artwork and back).
 */
class CustomizeHost {
    var request by mutableStateOf<CustomizeRequest?>(null)

    /** The view of the tab showing, when it has one (for This page → View). */
    var view by mutableStateOf<TabViewChoice?>(null)

    /** The row the page last had focus in (and the rows it's in), told by the page as focus moves. */
    var lastRow: MediaRow? = null
    var lastRows: RowsViewModel? = null

    /** Holding OK on a row: the panel on that row. */
    fun openRow(row: MediaRow, vm: RowsViewModel) { request = CustomizeRequest(row, vm, CustomizeSection.ROW) }

    /** The menu's Customize: the panel on the page, with the row last used for "This row". */
    fun openPage() { request = CustomizeRequest(lastRow, lastRows, CustomizeSection.PAGE) }
}

/**
 * Saves the stored display settings changed by [change] (never a page's own view of them), on the
 * app's own scope: a picker closes on the press that chose, and a save tied to it would sometimes
 * be cancelled before it was written (a theme that "sometimes doesn't change").
 */
internal fun AppContainer.changePrefs(change: (DisplayPrefs) -> DisplayPrefs) {
    val u = server.userId ?: return
    saveScope.launch { displaySettings.savePrefs(u, change(displaySettings.prefs(u).first())) }
}

/** The stored display settings, as they change (not a page's own view of them). */
@Composable
internal fun rememberStoredPrefs(container: AppContainer): DisplayPrefs {
    val u = container.server.userId
    val flow = remember(u) { u?.let { container.displaySettings.prefs(it) } ?: kotlinx.coroutines.flow.flowOf(DisplayPrefs()) }
    return flow.collectAsState(dev.nitrate.tv.ui.components.LocalDisplayPrefs.current).value
}

/** The page frame's panel, when it's asked for. */
@Composable
fun CustomizeLayer(host: CustomizeHost, pageKey: String) {
    val container = LocalTvContainer.current ?: return
    val request = host.request ?: return
    CustomizePanel(container, pageKey, request, view = host.view, onClose = { host.request = null })
}

/**
 * Customize: a panel down the right with the page live beside it, so every change shows at once.
 * This row (its look, place, name, hide), this page (the tab's [view], rows, tabs, theme, background)
 * and its layout (this page only, or every page). Back closes it.
 */
@Composable
fun CustomizePanel(
    container: AppContainer, pageKey: String, request: CustomizeRequest, view: TabViewChoice? = null,
    /** Only these tabs (Settings → Display → Pages shows a page's This page alone); null: every tab that applies. */
    only: Set<CustomizeSection>? = null,
    onClose: () -> Unit,
) {
    val owner = PageLooks.ownerOf(pageKey)
    // Pages with sections (Home and its pinned pages, a library's tabs): what belongs to the one showing is This section.
    val hasSections = owner == PageKeys.HOME || owner.startsWith("library/")
    val sections = CustomizeSection.entries.filter {
        when (it) {
            CustomizeSection.ROW -> request.row != null && request.vm != null
            CustomizeSection.SECTION -> hasSections
            else -> true
        } && (only == null || it in only)
    }
    // Asked for the page where the section showing has a view to choose: that section comes first.
    val asked = if (request.section == CustomizeSection.PAGE && hasSections && view != null) CustomizeSection.SECTION else request.section
    var section by remember { mutableStateOf(asked.takeIf { it in sections } ?: CustomizeSection.PAGE) }
    // The section showing, by name, as the page tells the menu.
    val sectionHost = dev.nitrate.tv.ui.home.LocalSectionHost.current
    val sectionName = sectionHost?.let { h -> h.sections.firstOrNull { it.id == h.current }?.label?.text() } ?: view?.tab
    val context = LocalContext.current
    val name by produceState(pageName(context, owner, null), owner) {
        val id = owner.removePrefix("library/").takeIf { owner.startsWith("library/") } ?: owner.removePrefix("custom/").takeIf { owner.startsWith("custom/") }
        if (id != null) value = pageName(context, owner, runCatching { container.server.getItem(id).name }.getOrNull())
    }
    val first = remember { FocusRequester() }
    val chips = remember { CustomizeSection.entries.associateWith { FocusRequester() } }
    // The row's look as it's saved now (it changes as choices are made).
    val emptyOverrides = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyMap<String, dev.nitrate.core.rows.RowDisplay>()) }
    val overrides by (request.vm?.overrides ?: emptyOverrides).collectAsState()
    val emptyEntries = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<dev.nitrate.core.pages.RowEntry>()) }
    val entries by (request.vm?.entries ?: emptyEntries).collectAsState()
    var renaming by remember { mutableStateOf(false) }
    var listFocused by remember { mutableStateOf(false) }
    // Main menu: the stored settings it changes, and Menu stops opened over the panel.
    val storedPrefs = rememberStoredPrefs(container)
    var menuStops by remember { mutableStateOf(false) }
    if (menuStops) androidx.compose.ui.window.Dialog(
        onDismissRequest = { menuStops = false },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // A fixed size: the stops page is a lazy list, which can't sit in an endlessly tall column.
        Box(Modifier.size(width = 1000.dp, height = 640.dp).background(MaterialTheme.colorScheme.surface, androidx.tv.material3.MaterialTheme.shapes.medium)) {
            dev.nitrate.tv.ui.settings.MenuStopsScreen(container)
        }
    }
    val entry = request.row?.let { r -> entries.firstOrNull { it.rowKey == r.key } }
    if (renaming && entry != null && request.vm != null) NameDialog(stringResource(R.string.customize_panel_rename_row), request.vm.titleOf(entry).text(), onDismiss = { renaming = false }) { request.vm.rename(entry.id, it); renaming = false }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // The page stays in full view beside the panel: no dimming.
        (LocalView.current.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
        // Back closes the panel (taken as a key, as the player's panels do: the dialog's own Back
        // handling isn't always reached).
        Box(Modifier.fillMaxSize().onKeyEvent { e ->
            if (e.key == androidx.compose.ui.input.key.Key.Back) { if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) onClose(); true } else false
        }) {
            Column(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(500.dp).ignoreHeldSelect()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)).padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.customize_panel_title), style = MaterialTheme.typography.headlineSmall)
                Text(
                    when (section) {
                        CustomizeSection.ROW -> request.row?.title?.text().orEmpty()
                        CustomizeSection.SECTION -> listOfNotNull(name, sectionName).joinToString(" · ")
                        CustomizeSection.PAGE -> name
                        CustomizeSection.MENU -> stringResource(R.string.customize_panel_every_page)
                        CustomizeSection.EVERYWHERE -> stringResource(R.string.customize_panel_every_page)
                    },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Up to five tabs: wider than the panel, so they slide sideways (the focused one comes into
                // sight) rather than squeezing the last into a sliver.
                Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sections.forEach { s ->
                        FilterChip(selected = s == section, onClick = { section = s }, modifier = Modifier.focusRequester(chips.getValue(s))) { Text(stringResource(s.label)) }
                    }
                }
                LazyColumn(Modifier.weight(1f).onFocusChanged { listFocused = it.hasFocus }) {
                    when (section) {
                        CustomizeSection.ROW -> if (request.row != null && request.vm != null) rowSection(
                            request.row, request.vm, (overrides[request.row.key] ?: request.row.defaultDisplay).normalized(), entry, first,
                            onRename = { renaming = true }, onClose = onClose,
                        )
                        CustomizeSection.SECTION -> sectionSection(container, owner, name, sectionName, view, request.vm, first)
                        CustomizeSection.PAGE -> pageSection(container, owner, name, request.vm.takeIf { !hasSections }, first)
                        CustomizeSection.MENU -> menuSettingItems(storedPrefs, { change -> container.changePrefs(change) }, onMenuStops = { menuStops = true }, first = first)
                        CustomizeSection.EVERYWHERE -> everywhereSection(container, first)
                    }
                }
            }
        }
    }
    // Into the section's first choice whenever it changes (the chips stay a press up).
    LaunchedEffect(section) {
        // The dialog places its own first focus a moment after opening: ask until the list has it.
        repeat(20) {
            kotlinx.coroutines.delay(50)
            runCatching { first.requestFocus() }
            kotlinx.coroutines.delay(20)
            if (listFocused) return@LaunchedEffect
        }
        runCatching { chips.getValue(section).requestFocus() }
    }
}

internal fun pageName(context: android.content.Context, owner: String, name: String?): String = when {
    owner == PageKeys.HOME -> context.getString(R.string.customize_panel_page_home)
    owner == PageKeys.MORE_FROM -> context.getString(R.string.customize_panel_page_more_from)
    else -> name ?: context.getString(R.string.customize_panel_this_page)
}

/** This row: its look (live on the row beside the panel), then where it sits, its name, and hiding it. */
private fun LazyListScope.rowSection(
    row: MediaRow,
    vm: RowsViewModel,
    display: dev.nitrate.core.rows.RowDisplay,
    entry: dev.nitrate.core.pages.RowEntry?,
    first: FocusRequester,
    onRename: () -> Unit,
    onClose: () -> Unit,
) {
    rowLookItems(row, display, { vm.save(row, it) }, first)
    if (entry == null) return
    item { ListItem(selected = false, onClick = { vm.move(entry.id, -1) }, headlineContent = { Text(stringResource(R.string.customize_panel_move_up)) }) }
    item { ListItem(selected = false, onClick = { vm.move(entry.id, 1) }, headlineContent = { Text(stringResource(R.string.customize_panel_move_down)) }) }
    item { ListItem(selected = false, onClick = onRename, headlineContent = { Text(stringResource(R.string.customize_panel_rename)) }, trailingContent = { Text("${vm.titleOf(entry)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) }) }
    item { ListItem(selected = false, onClick = { vm.setHidden(entry.id, true); onClose() }, headlineContent = { Text(stringResource(R.string.customize_panel_hide_row)) }) }
}

/**
 * This page, by what's being changed: what's on it (rows, tabs), how it looks (theme, background,
 * tab style) and how it's laid out (with "Use this layout on every page"). What reaches further is
 * in Everywhere ([everywhereSection]).
 */
private fun LazyListScope.pageSection(container: AppContainer, owner: String, name: String, vm: RowsViewModel?, first: FocusRequester) {
    val libraryId = owner.removePrefix("library/").takeIf { owner.startsWith("library/") }
    val hasRows = vm != null && owner != PageKeys.MORE_FROM
    val hasTabs = owner == PageKeys.HOME || libraryId != null
    // More from… pages are one row: nothing on them to arrange.
    if (hasRows || hasTabs) item { Heading(stringResource(R.string.customize_panel_what_it_shows)) }
    item {
        var open by remember { mutableStateOf<String?>(null) }
        Column {
            if (hasRows) ListItem(
                selected = false, onClick = { open = "rows" },
                headlineContent = { Text(stringResource(R.string.customize_panel_edit_rows)) },
                trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                modifier = Modifier.focusRequester(first),
            )
            if (hasTabs) ListItem(
                selected = false, onClick = { open = "tabs" },
                headlineContent = { Text(stringResource(R.string.customize_panel_sections)) },
                trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                modifier = if (!hasRows) Modifier.focusRequester(first) else Modifier,
            )
        }
        when (open) {
            "rows" -> vm?.let { dev.nitrate.tv.ui.rows.PageEditor(name, it, container.server, libraryId = libraryId, onDone = { open = null }) }
            // A fixed-size dialog, not TvDialog: the tabs page is a lazy list, and TvDialog's
            // scrolling column would give it endless height, which Compose refuses (a crash).
            "tabs" -> androidx.compose.ui.window.Dialog(
                onDismissRequest = { open = null },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            ) {
                androidx.compose.foundation.layout.Box(
                    Modifier.size(width = 900.dp, height = 600.dp)
                        .background(MaterialTheme.colorScheme.surface, androidx.tv.material3.MaterialTheme.shapes.medium),
                ) {
                    if (owner == PageKeys.HOME) HomeSetupScreen(container) else LibraryTabsScreen(container, libraryId!!)
                }
            }
        }
    }
    item { Heading(stringResource(R.string.customize_panel_how_it_looks)) }
    item {
        val prefs = rememberStoredPrefs(container)
        var open by remember { mutableStateOf<String?>(null) }
        Column {
            ThemeItem(prefs.pageThemes[owner], first.takeIf { !hasRows && !hasTabs }) { open = "theme" }
            BackgroundItem(prefs.pageBackdrops[owner]) { open = "background" }
            val titleTheme = dev.nitrate.core.themes.TitleThemes.on(prefs, owner)
            TitleThemeItem(titleTheme) { container.changePrefs { dev.nitrate.core.themes.TitleThemes.set(it, owner, !dev.nitrate.core.themes.TitleThemes.on(it, owner)) } }
        }
        when (open) {
            "theme" -> ThemeChoice(container, owner, name) { open = null }
            "background" -> BackgroundChoice(container, owner, name) { open = null }
        }
    }
    item {
        Heading(stringResource(R.string.customize_panel_how_laid_out))
    }
    layoutItems(container, owner, null)
}

/**
 * This section: the section showing's own choices. Its view (a tab with a view choice: the view,
 * columns, pattern or lines, list layout) and its rows (Edit rows), named for it.
 */
private fun LazyListScope.sectionSection(container: AppContainer, owner: String, name: String, sectionName: String?, view: TabViewChoice?, vm: RowsViewModel?, first: FocusRequester) {
    if (view != null) viewItems(view, first)
    val libraryId = owner.removePrefix("library/").takeIf { owner.startsWith("library/") }
    if (vm != null) {
        item { Heading(stringResource(R.string.customize_panel_what_it_shows)) }
        item {
            var open by remember { mutableStateOf(false) }
            ListItem(
                selected = false, onClick = { open = true },
                headlineContent = { Text(stringResource(R.string.customize_panel_edit_rows)) },
                trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                modifier = if (view == null) Modifier.focusRequester(first) else Modifier,
            )
            if (open) dev.nitrate.tv.ui.rows.PageEditor(sectionName ?: name, vm, container.server, libraryId = libraryId, onDone = { open = false })
        }
    }
    if (view == null && vm == null) item {
        Text(stringResource(R.string.customize_panel_nothing_in_section), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
    }
}

/**
 * The tab's view, as its View button used to offer it: Rows (a tab of rows), the plain grids and the
 * show views, then how many across for a grid. Saved for that tab, shown behind the panel at once.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun LazyListScope.viewItems(choice: TabViewChoice, first: FocusRequester) {
    item { Heading(stringResource(R.string.customize_panel_view), choice.tab) }
    item {
        androidx.compose.foundation.layout.FlowRow(
            Modifier.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (choice.rows != null) FilterChip(selected = choice.rows, onClick = choice.onRows, modifier = if (choice.rows) Modifier.focusRequester(first) else Modifier) { Text(stringResource(R.string.customize_panel_rows)) }
            dev.nitrate.core.pages.BrowseView.entries.forEach { v ->
                val on = choice.rows != true && v == choice.view
                FilterChip(selected = on, onClick = { choice.onView(v) }, modifier = if (on) Modifier.focusRequester(first) else Modifier) { Text(v.label.text()) }
            }
        }
    }
    // Composition's pattern and Collage's lines: this tab's own, as its columns.
    if (choice.rows != true && choice.view == dev.nitrate.core.pages.BrowseView.COMPOSITION) item {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.customize_panel_pattern), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.nitrate.core.pages.Composition.entries.forEach { c -> FilterChip(selected = choice.composition == c, onClick = { choice.onComposition(c) }) { Text(c.label.text()) } }
            }
            Text(choice.composition.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (choice.rows != true && choice.view == dev.nitrate.core.pages.BrowseView.COLLAGE) item {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.customize_panel_lines_join), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.nitrate.core.pages.CollageLines.entries.forEach { l -> FilterChip(selected = choice.lines == l, onClick = { choice.onLines(l) }) { Text(l.label.text()) } }
            }
            Text(choice.lines.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    // The plain grids: posters first, or details and artwork (this section's own, else the Default Layout's).
    val details = choice.onGridDetails
    if (choice.rows != true && !choice.view.isShow && choice.view != dev.nitrate.core.pages.BrowseView.STEADY && details != null) item {
        val default = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.tvGridDetails
        val on = choice.gridDetails ?: default
        val chosen = if (on) stringResource(R.string.customize_panel_layout_details) else stringResource(R.string.customize_panel_layout_posters)
        ListItem(
            selected = false,
            onClick = { details(!on) },
            headlineContent = { Text(stringResource(R.string.customize_panel_grid_details)) },
            supportingContent = { Text((if (on) stringResource(R.string.customize_panel_grid_details_on) else stringResource(R.string.customize_panel_grid_details_off)).let { if (choice.gridDetails == null) stringResource(R.string.customize_panel_default_layouts, it) else it }) },
            trailingContent = { Text("$chosen  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            modifier = Modifier.semantics { stateDescription = chosen },
        )
    }
    // The plain grids: how many titles across (kept per view).
    if (choice.rows != true && !choice.view.columnChoices.isEmpty()) item {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.customize_panel_columns), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Posters can leave it to the room there is (two big rows, posters first).
                if (choice.view == dev.nitrate.core.pages.BrowseView.GRID) FilterChip(selected = choice.columns == null, onClick = { choice.onColumns(null) }) { Text(stringResource(R.string.customize_panel_automatic)) }
                choice.view.columnChoices.forEach { n -> FilterChip(selected = n == choice.columns, onClick = { choice.onColumns(n) }) { Text("$n") } }
            }
        }
    }
}

/**
 * Everywhere: what reaches past this page, under your display profile: What's shown, and the
 * marker, clock and caption box on every page.
 */
private fun LazyListScope.everywhereSection(container: AppContainer, first: FocusRequester) {
    item {
        val user = container.server.userId
        val profile by remember(user) { user?.let { container.displaySettings.activeProfileName(it) } ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsState(null)
        Heading(stringResource(R.string.customize_panel_your_profile), profile?.let { stringResource(R.string.customize_panel_profile_name, it) })
    }
    item {
        var shown by remember { mutableStateOf(false) }
        ListItem(
            selected = false, onClick = { shown = true },
            headlineContent = { Text(stringResource(R.string.customize_panel_whats_shown)) },
            supportingContent = { Text(stringResource(R.string.customize_panel_whats_shown_detail)) },
            trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
            modifier = Modifier.focusRequester(first),
        )
        if (shown) androidx.compose.ui.window.Dialog(
            onDismissRequest = { shown = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier.size(width = 820.dp, height = 600.dp)
                    .background(MaterialTheme.colorScheme.surface, androidx.tv.material3.MaterialTheme.shapes.medium).padding(8.dp),
            ) { DisplaySettingsScreen(container, page = DisplayPage.SHOWN) }
        }
    }
    item {
        val prefs = rememberStoredPrefs(container)
        Column {
            dev.nitrate.tv.ui.rows.ToggleItem(stringResource(R.string.customize_panel_row_marker), prefs.tvRowMarker) { on -> container.changePrefs { it.copy(tvRowMarker = on) } }
            dev.nitrate.tv.ui.rows.ToggleItem(stringResource(R.string.customize_panel_clock), prefs.tvClock) { on -> container.changePrefs { it.copy(tvClock = on) } }
            dev.nitrate.tv.ui.rows.ToggleItem(stringResource(R.string.customize_panel_caption_box), prefs.tvCaptionBox) { on -> container.changePrefs { it.copy(tvCaptionBox = on) } }
        }
    }
}

/** A group's heading in the panel, with an optional note beside it. */
@Composable
private fun Heading(text: String, note: String? = null) {
    Row(Modifier.padding(top = 14.dp, bottom = 4.dp, start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/**
 * The page's layout: how its rows are laid out and captioned. It says first whether the page uses the
 * Default Layout or has its own (changing anything below gives it its own); at the end, two buttons
 * that reach further, each asking first: Save as Default Layout (the pages using it change too, pages
 * with their own keep it) and Reset to Default Layout (this page's own is removed).
 */
internal fun LazyListScope.layoutItems(container: AppContainer, owner: String, first: FocusRequester?) {
    item {
        val scope = rememberCoroutineScope()
        val prefs = rememberStoredPrefs(container)
        val look = PageLooks.resolved(prefs, owner)
        val own = PageLooks.hasOwn(prefs, owner)
        fun set(change: (PageLook) -> PageLook) = container.changePrefs { PageLooks.change(it, owner, change) }
        val arrangement = look.arrangement ?: PageArrangement.ROWS
        var asking by remember { mutableStateOf<String?>(null) }
        val saved = rememberSavedLayouts(container)
        Column {
            // Where this page's layout comes from, before any of its choices.
            // Words, not a stop: nothing to press here.
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (own) stringResource(R.string.customize_panel_own_layout) else stringResource(R.string.customize_panel_uses_default), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (own) stringResource(R.string.customize_panel_own_layout_note) else stringResource(R.string.customize_panel_uses_default_note),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // A named look (built in, or saved by the user) sets everything below at once; the choices under it fine-tune it.
            ChoiceItem(stringResource(R.string.customize_panel_look), layoutName(saved, look), first?.let { Modifier.focusRequester(it) } ?: Modifier) { asking = "look" }
            ChoiceItem(stringResource(R.string.customize_panel_arrangement), arrangement.label.text()) {
                set { it.copy(arrangement = (it.arrangement ?: PageArrangement.ROWS).next()) }
            }
            // Stacked rows keep their summary at the top left: no corner to choose there.
            if (arrangement != PageArrangement.STACKED) ChoiceItem(stringResource(R.string.customize_panel_caption_corner), (look.captionCorner ?: dev.nitrate.core.pages.CaptionCorner.ALTERNATE).label.text()) {
                set { it.copy(captionCorner = (it.captionCorner ?: dev.nitrate.core.pages.CaptionCorner.ALTERNATE).cycleNext()) }
            }
            ChoiceItem(stringResource(R.string.customize_panel_caption_size), (look.captionSize ?: dev.nitrate.core.pages.CaptionSize.NORMAL).label.text()) {
                set { it.copy(captionSize = (it.captionSize ?: dev.nitrate.core.pages.CaptionSize.NORMAL).cycleNext()) }
            }
            if (arrangement != PageArrangement.FULL_ART) {
                ChoiceItem(stringResource(R.string.customize_panel_focus_style), (look.focusStyle ?: dev.nitrate.core.pages.FocusStyle.THEME).label.text()) {
                    set { it.copy(focusStyle = (it.focusStyle ?: dev.nitrate.core.pages.FocusStyle.THEME).cycleNext()) }
                }
                ChoiceItem(stringResource(R.string.customize_panel_card_corners), (look.cardCorners ?: dev.nitrate.core.pages.CardCorners.ROUNDED).label.text()) {
                    set { it.copy(cardCorners = (it.cardCorners ?: dev.nitrate.core.pages.CardCorners.ROUNDED).cycleNext()) }
                }
                ChoiceItem(stringResource(R.string.customize_panel_card_spacing), (look.cardSpacing ?: dev.nitrate.core.pages.CardSpacing.NORMAL).label.text()) {
                    set { it.copy(cardSpacing = (it.cardSpacing ?: dev.nitrate.core.pages.CardSpacing.NORMAL).cycleNext()) }
                }
            }
            if (arrangement == PageArrangement.FULL_ART) {
                ChoiceItem(stringResource(R.string.customize_panel_up_down), if (look.upDownAlong == true) stringResource(R.string.customize_panel_along_row) else stringResource(R.string.customize_panel_between_rows)) {
                    set { it.copy(upDownAlong = it.upDownAlong != true) }
                }
            }
            if (arrangement.oneAtATime) {
                ChoiceItem(stringResource(R.string.customize_panel_row_position), (look.rowPlace ?: RowPlace.BOTTOM).label.text()) { set { it.copy(rowPlace = (it.rowPlace ?: RowPlace.BOTTOM).cycleNext()) } }
                ChoiceItem(stringResource(R.string.customize_panel_row_length), (look.rowExtent ?: RowExtent.FULL).label.text()) { set { it.copy(rowExtent = (it.rowExtent ?: RowExtent.FULL).cycleNext()) } }
            }
            // Changes that reach past this page's own choices: buttons, each asking first.
            // One under the other, so ▼ meets them in order.
            Column(
                Modifier.padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                dev.nitrate.tv.ui.theme.OutlinedButton(onClick = { asking = "save" }) { Text(stringResource(R.string.layout_save_more)) }
                // Says so once it is saved (and still as it was saved).
                dev.nitrate.core.pages.SavedLayouts.matching(saved, look)?.let {
                    Text(stringResource(R.string.layout_saved_as, it.name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                dev.nitrate.tv.ui.theme.OutlinedButton(onClick = { asking = "every" }) { Text(stringResource(R.string.customize_panel_save_default_more)) }
                if (own) dev.nitrate.tv.ui.theme.OutlinedButton(onClick = { asking = "back" }) { Text(stringResource(R.string.customize_panel_reset_default_more)) }
            }
        }
        when (asking) {
            "look" -> LayoutPicker(container, look, onPick = { picked -> container.changePrefs { PageLooks.applyToPage(it, owner, picked) } }) { asking = null }
            "save" -> SaveLayoutDialog(container, look, saved) { asking = null }
            "every" -> ConfirmChange(
                stringResource(R.string.customize_panel_save_default_title),
                listOf(stringResource(R.string.customize_panel_save_default_body)) + defaultLayoutLines(container, prefs, except = owner),
                action = stringResource(R.string.customize_panel_save_default),
                onConfirm = { container.changePrefs { PageLooks.saveAsDefault(it, owner) } },
                onDismiss = { asking = null },
            )
            "back" -> ConfirmChange(
                stringResource(R.string.customize_panel_reset_default_title),
                listOf(stringResource(R.string.customize_panel_reset_default_body)),
                action = stringResource(R.string.customize_panel_reset_default),
                onConfirm = { container.changePrefs { PageLooks.reset(it, owner) } },
                onDismiss = { asking = null },
            )
        }
    }
}

private inline fun <reified E : Enum<E>> E.cycleNext(): E = enumValues<E>().let { it[(ordinal + 1) % it.size] }
