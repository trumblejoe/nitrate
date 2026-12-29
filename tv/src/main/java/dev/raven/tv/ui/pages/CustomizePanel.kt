package dev.raven.tv.ui.pages

import dev.raven.android.words.text
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import dev.raven.core.pages.applyToPage
import dev.raven.core.pages.applyEverywhere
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
import dev.raven.android.AppContainer
import dev.raven.android.viewmodel.RowsViewModel
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.PageLook
import dev.raven.core.pages.PageLooks
import dev.raven.core.pages.RowExtent
import dev.raven.core.pages.RowLooks
import dev.raven.core.pages.RowPlace
import dev.raven.core.pages.PageArrangement
import dev.raven.core.rows.MediaRow
import dev.raven.tv.ui.rows.ignoreHeldSelect
import dev.raven.tv.ui.rows.rowLookItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import dev.raven.tv.R

/** The app's container, for screens deep in a page that save settings (the Customize panel). */
val LocalTvContainer = staticCompositionLocalOf<AppContainer?> { null }

/** Opens a page of Settings from wherever something points to it (Customize, a details page's More); null where there is nowhere to go. */
val LocalOpenSettings = staticCompositionLocalOf<((dev.raven.core.settings.SettingsPlace) -> Unit)?> { null }

/** The rows of the page (or tab) showing, provided by whoever owns them, for the Customize panel. */
val LocalPageRows = compositionLocalOf<RowsViewModel?> { null }

/** The top-level page a page frame shows (its theme, background and layout go by it). */
val LocalLayoutPage = staticCompositionLocalOf<String?> { null }

/** Where the Customize panel opens from: the page frame ([dev.raven.tv.ui.home.ThemedPage]) holds it. */
val LocalCustomizeHost = staticCompositionLocalOf<CustomizeHost?> { null }

/** How far a change in Customize reaches, nearest first. This section only on pages with sections (Home, libraries). */
enum class CustomizeSection(val label: Int) { ROW(R.string.customize_panel_tab_row), SECTION(R.string.customize_panel_tab_section), PAGE(R.string.customize_panel_tab_page) }

/**
 * The view of the tab showing (a library's All, Unwatched, Collections, Genres, Studios, Decades or
 * own tab, or a page pinned to Home), told by the tab while it shows ([ReportTabView]) so the panel's
 * View acts on it, saving where the tab keeps it. [rows] is whether it shows as its rows now (null: a
 * list tab, with no Rows choice); [columns] is the count shown now.
 */
class TabViewChoice(
    val tab: String,
    val rows: Boolean?,
    val view: dev.raven.core.pages.BrowseView,
    /** The user's count; null for Automatic (posters: decided by the room there is). */
    val columns: Int?,
    val onRows: () -> Unit,
    val onView: (dev.raven.core.pages.BrowseView) -> Unit,
    /** A count, or null for Automatic. */
    val onColumns: (Int?) -> Unit,
    /** This tab's Composition pattern and Collage lines (offered under the view when it's chosen). */
    val composition: dev.raven.core.pages.Composition = dev.raven.core.pages.Composition.HIERARCHICAL,
    val lines: dev.raven.core.pages.CollageLines = dev.raven.core.pages.CollageLines.GENRE,
    val onComposition: (dev.raven.core.pages.Composition) -> Unit = {},
    val onLines: (dev.raven.core.pages.CollageLines) -> Unit = {},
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
    var atOpen by remember { mutableStateOf<Pair<Boolean?, dev.raven.core.pages.BrowseView>?>(null) }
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

    /** The choice in focus, tried on the page before it's made. */
    val preview = PrefsPreview()

    /** The row the page last had focus in (and the rows it's in), told by the page as focus moves. */
    var lastRow: MediaRow? = null
    var lastRows: RowsViewModel? = null

    /** Holding OK on a row: the panel on that row. */
    fun openRow(row: MediaRow, vm: RowsViewModel) { request = CustomizeRequest(row, vm, CustomizeSection.ROW) }

    /** The menu's Customize: the panel on the page, with the row last used for "This row". */
    fun openPage() { request = CustomizeRequest(lastRow, lastRows, CustomizeSection.PAGE) }
}

/** The stored display settings, as they change (not a page's own view of them). */
@Composable
internal fun rememberStoredPrefs(container: AppContainer): DisplayPrefs {
    val u = container.server.userId
    val flow = remember(u) { u?.let { container.displaySettings.prefs(it) } ?: kotlinx.coroutines.flow.flowOf(DisplayPrefs()) }
    return flow.collectAsState(dev.raven.tv.ui.components.LocalDisplayPrefs.current).value
}

/** The page frame's panel, when it's asked for. */
@Composable
fun CustomizeLayer(host: CustomizeHost, pageKey: String) {
    val container = LocalTvContainer.current ?: return
    val request = host.request ?: return
    CustomizePanel(container, pageKey, request, view = host.view, preview = host.preview, onClose = { host.preview.show(null); request.vm?.let { vm -> request.row?.let { vm.tryLook(it, null) } }; host.request = null })
}

/**
 * Customize: a panel down the right with the page live beside it, so every change shows at once.
 * This row (its look, place, name, hide), this page (the tab's [view], rows, tabs, theme, background)
 * and its layout. What every page shares is in Settings → Display, linked after the tabs. Back closes it.
 */
@Composable
fun CustomizePanel(
    container: AppContainer, pageKey: String, request: CustomizeRequest, view: TabViewChoice? = null,
    /** Only these tabs (Settings → Display → Pages shows a page's This page alone); null: every tab that applies. */
    only: Set<CustomizeSection>? = null,
    /** Shows a choice in focus on the page beside; null where no page frame holds the panel. */
    preview: PrefsPreview? = null,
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
    val sectionHost = dev.raven.tv.ui.home.LocalSectionHost.current
    val sectionName = sectionHost?.let { h -> h.sections.firstOrNull { it.id == h.current }?.label?.text() } ?: view?.tab
    val context = LocalContext.current
    val name by produceState(pageName(context, owner, null), owner) {
        val id = owner.removePrefix("library/").takeIf { owner.startsWith("library/") } ?: owner.removePrefix("custom/").takeIf { owner.startsWith("custom/") }
        if (id != null) value = pageName(context, owner, runCatching { container.server.getItem(id).name }.getOrNull())
    }
    val openSettings = LocalOpenSettings.current
    val first = remember { FocusRequester() }
    val chips = remember { CustomizeSection.entries.associateWith { FocusRequester() } }
    // The row's look as it's saved now (it changes as choices are made).
    val emptyOverrides = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyMap<String, dev.raven.core.rows.RowDisplay>()) }
    val saved by (request.vm?.saved ?: emptyOverrides).collectAsState()
    // The row as it is now: the look it starts from changes when one is used on every row.
    val emptyRows = remember { kotlinx.coroutines.flow.MutableStateFlow<dev.raven.android.viewmodel.RowsState>(dev.raven.android.viewmodel.RowsState.Loading) }
    val rowsNow by (request.vm?.state ?: emptyRows).collectAsState()
    val storedPrefs = rememberStoredPrefs(container)
    val row = request.row?.let { r ->
        val now = (rowsNow as? dev.raven.android.viewmodel.RowsState.Loaded)?.rows?.firstOrNull { it.key == r.key } ?: r
        dev.raven.core.pages.Steady.rows(PageLooks.forPage(storedPrefs, owner), listOf(now)).first()
    }
    val said = remember { mutableStateOf<ChoiceNote?>(null) }
    val fullArt = PageLooks.resolved(storedPrefs, owner).arrangement == PageArrangement.FULL_ART
    val emptyEntries = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<dev.raven.core.pages.RowEntry>()) }
    val entries by (request.vm?.entries ?: emptyEntries).collectAsState()
    var renaming by remember { mutableStateOf(false) }
    var listFocused by remember { mutableStateOf(false) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    var panelFocused by remember { mutableStateOf(true) }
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
            // Under the page: what the choice in focus is, and the keys.
            if (preview != null) ChoiceSaid(
                said.value, stringResource(if (said.value != null) R.string.customize_panel_hint_choice else R.string.customize_panel_hint),
                Modifier.align(Alignment.TopStart).padding(start = CustomizePageMargin, end = CustomizePanelWidth + 40.dp, top = 344.dp),
            )
            // The line that had focus gone (Reset to default, once pressed): to the section's first choice, else its tab. Nothing in focus, Back wouldn't close the panel.
            LaunchedEffect(panelFocused) {
                if (panelFocused) return@LaunchedEffect
                kotlinx.coroutines.delay(150)
                list.scrollToItem(0)
                androidx.compose.runtime.withFrameNanos { }
                if (!runCatching { first.requestFocus() }.getOrDefault(false)) runCatching { chips.getValue(section).requestFocus() }
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalChoiceNote provides said.takeIf { preview != null }) { Column(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(CustomizePanelWidth).onFocusChanged { panelFocused = it.hasFocus }.ignoreHeldSelect()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)).padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.customize_panel_title), style = MaterialTheme.typography.headlineSmall)
                Text(
                    when (section) {
                        CustomizeSection.ROW -> request.row?.title?.text().orEmpty()
                        CustomizeSection.SECTION -> listOfNotNull(name, sectionName).joinToString(" · ")
                        CustomizeSection.PAGE -> name
                    },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // The tabs and the way to Settings: wider than the panel, so they slide sideways (the focused one comes into
                // sight) rather than squeezing the last into a sliver.
                Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sections.forEach { s ->
                        FilterChip(selected = s == section, onClick = { section = s }, modifier = Modifier.focusRequester(chips.getValue(s))) { Text(stringResource(s.label)) }
                    }
                    // What every page shares (theme, menu, clock, What's shown) has one home, in Settings: the way there.
                    if (openSettings != null && only == null) FilterChip(selected = false, onClick = { onClose(); openSettings(dev.raven.core.settings.SettingsPlace.DISPLAY) }) { Text(stringResource(R.string.customize_panel_every_page)) }
                }
                val cardsNote = stringResource(R.string.customize_panel_also_layout, RowLooks.LAYOUT.label.text()).takeIf { fullArt }
                LazyColumn(Modifier.weight(1f).onFocusChanged { listFocused = it.hasFocus }, state = list) {
                    when (section) {
                        CustomizeSection.ROW -> if (row != null && request.vm != null) rowSection(
                            container, owner, storedPrefs, preview, cardsNote,
                            row, request.vm, (saved[row.key] ?: row.defaultDisplay).normalized(), entry, first,
                            onRename = { renaming = true }, onClose = onClose,
                        )
                        CustomizeSection.SECTION -> sectionSection(container, owner, name, sectionName, view, request.vm, first)
                        CustomizeSection.PAGE -> pageSection(container, owner, name, request.vm.takeIf { !hasSections }, first, preview)
                    }
                }
            } }
        }
    }
    // Into the section's first choice whenever it changes (the chips stay a press up).
    // (Again where a row's choices are replaced by those of another layout: the line that had focus is gone.)
    LaunchedEffect(section, fullArt.takeIf { section == CustomizeSection.ROW }) {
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
    container: AppContainer,
    owner: String,
    prefs: DisplayPrefs,
    preview: PrefsPreview?,
    /** The page is full art, which has no cards: what choosing a card style says it changes too. */
    cardsNote: String?,
    row: MediaRow,
    vm: RowsViewModel,
    display: dev.raven.core.rows.RowDisplay,
    entry: dev.raven.core.pages.RowEntry?,
    first: FocusRequester,
    onRename: () -> Unit,
    onClose: () -> Unit,
) {
    fun tried(d: dev.raven.core.rows.RowDisplay?) { if (preview != null) vm.tryLook(row, d) }
    rowLookItems(
        row, display, onChange = { vm.save(row, it) }, first, fullArt = cardsNote != null, onTry = ::tried,
        cardStyles = cardsNote?.let { note ->
            dev.raven.tv.ui.rows.CardStyles(
                note,
                onTry = { d -> tried(d); preview?.show(d?.let { { p: DisplayPrefs -> RowLooks.showOnPage(p, owner, it) } }) },
                onPick = { d -> vm.save(row, d); container.changePrefs { RowLooks.showOnPage(it, owner, d) }; preview?.keep() },
            )
        },
    )
    // This look reaching every row. Not from full art: it shows no row's cards.
    if (cardsNote == null) item(key = "every-row") { EveryRow(container, owner, prefs, row, display) }
    if (entry == null) return
    item { ListItem(selected = false, onClick = { vm.move(entry.id, -1) }, headlineContent = { Text(stringResource(R.string.customize_panel_move_up)) }) }
    item { ListItem(selected = false, onClick = { vm.move(entry.id, 1) }, headlineContent = { Text(stringResource(R.string.customize_panel_move_down)) }) }
    item { ListItem(selected = false, onClick = onRename, headlineContent = { Text(stringResource(R.string.customize_panel_rename)) }, trailingContent = { Text("${vm.titleOf(entry)}  ›", color = dev.raven.tv.ui.theme.accentText()) }) }
    item { ListItem(selected = false, onClick = { vm.setHidden(entry.id, true); onClose() }, headlineContent = { Text(stringResource(R.string.customize_panel_hide_row)) }) }
}

/**
 * "Use on every row…", asking first, or that every row has this look already; and, while one look is used on every
 * row, going back to each row's own.
 */
@Composable
private fun EveryRow(container: AppContainer, owner: String, prefs: DisplayPrefs, row: MediaRow, display: dev.raven.core.rows.RowDisplay) {
    val looks = rememberRowLooks(container)
    var asking by remember { mutableStateOf(false) }
    val everywhere = prefs.rowLook?.normalized() == display && looks.isEmpty()
    val own = { container.changePrefs { it.copy(rowLook = null) } }
    Column {
        // One line that turns into the other as it's pressed, so focus is never left on nothing.
        ListItem(
            selected = false, onClick = { if (everywhere) own() else asking = true },
            headlineContent = { Text(stringResource(if (everywhere) R.string.customize_panel_rows_own else R.string.customize_panel_every_row_more)) },
            supportingContent = if (everywhere) ({ Text(stringResource(R.string.customize_panel_every_row_now)) }) else null,
        )
        if (prefs.rowLook != null && !everywhere) ListItem(selected = false, onClick = own, headlineContent = { Text(stringResource(R.string.customize_panel_rows_own)) })
    }
    if (asking) {
        val others = looks.filter { it.key != row.key }.map { rowCalled(container, it.key, looks) }
        val changesLayout = RowLooks.changesDefaultLayout(prefs, display)
        ConfirmChange(
            stringResource(R.string.customize_panel_every_row_title),
            buildList {
                add(stringResource(R.string.customize_panel_every_row_body, display.styleLabel.text(), display.size.label.text()))
                if (others.isNotEmpty()) add(stringResource(R.string.customize_panel_every_row_others, others.joinToString(", ")))
                if (changesLayout) add(stringResource(R.string.customize_panel_every_row_layout, RowLooks.LAYOUT.label.text()))
            } + if (changesLayout) defaultLayoutLines(container, prefs, except = owner) else emptyList(),
            action = stringResource(R.string.customize_panel_every_row),
            onConfirm = { container.useOnEveryRow(display) },
            onDismiss = { asking = false },
        )
    }
}

/**
 * This page, by what's being changed: what's on it (rows, tabs), how it looks (theme, background,
 * tab style) and how it's laid out (with "Use this layout on every page"). What reaches further is
 * in Settings → Display, a press away at the end of the tabs.
 */
private fun LazyListScope.pageSection(container: AppContainer, owner: String, name: String, vm: RowsViewModel?, first: FocusRequester, preview: PrefsPreview? = null) {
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
                trailingContent = { Text("›", color = dev.raven.tv.ui.theme.accentText()) },
                modifier = Modifier.focusRequester(first),
            )
            if (hasTabs) ListItem(
                selected = false, onClick = { open = "tabs" },
                headlineContent = { Text(stringResource(R.string.customize_panel_sections)) },
                trailingContent = { Text("›", color = dev.raven.tv.ui.theme.accentText()) },
                modifier = if (!hasRows) Modifier.focusRequester(first) else Modifier,
            )
        }
        when (open) {
            "rows" -> vm?.let { dev.raven.tv.ui.rows.PageEditor(name, it, container.server, libraryId = libraryId, onDone = { open = null }) }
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
            val titleTheme = dev.raven.core.themes.TitleThemes.on(prefs, owner)
            TitleThemeItem(titleTheme) { container.changePrefs { dev.raven.core.themes.TitleThemes.set(it, owner, !dev.raven.core.themes.TitleThemes.on(it, owner)) } }
        }
        when (open) {
            "theme" -> ThemeChoice(container, owner, name) { open = null }
            "background" -> BackgroundChoice(container, owner, name) { open = null }
        }
    }
    item {
        Heading(stringResource(R.string.customize_panel_how_laid_out))
    }
    layoutItems(container, owner, null, preview)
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
                trailingContent = { Text("›", color = dev.raven.tv.ui.theme.accentText()) },
                modifier = if (view == null) Modifier.focusRequester(first) else Modifier,
            )
            if (open) dev.raven.tv.ui.rows.PageEditor(sectionName ?: name, vm, container.server, libraryId = libraryId, onDone = { open = false })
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
            dev.raven.tv.ui.library.ViewChoices(choice.view.takeIf { choice.rows != true }, first, choice.onView)
        }
    }
    // Composition's pattern and Collage's lines: this tab's own, as its columns.
    if (choice.rows != true && choice.view == dev.raven.core.pages.BrowseView.COMPOSITION) item {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.customize_panel_pattern), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.raven.core.pages.Composition.entries.forEach { c -> FilterChip(selected = choice.composition == c, onClick = { choice.onComposition(c) }) { Text(c.label.text()) } }
            }
            Text(choice.composition.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (choice.rows != true && choice.view == dev.raven.core.pages.BrowseView.COLLAGE) item {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.customize_panel_lines_join), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.raven.core.pages.CollageLines.entries.forEach { l -> FilterChip(selected = choice.lines == l, onClick = { choice.onLines(l) }) { Text(l.label.text()) } }
            }
            Text(choice.lines.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    // The plain grids: posters first, or details and artwork (this section's own, else the Default Layout's).
    val details = choice.onGridDetails
    if (choice.rows != true && !choice.view.isShow && choice.view != dev.raven.core.pages.BrowseView.STEADY && details != null) item {
        val default = dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvGridDetails
        val on = choice.gridDetails ?: default
        val chosen = if (on) stringResource(R.string.customize_panel_layout_details) else stringResource(R.string.customize_panel_layout_posters)
        ListItem(
            selected = false,
            onClick = { details(!on) },
            headlineContent = { Text(stringResource(R.string.customize_panel_grid_details)) },
            supportingContent = { Text((if (on) stringResource(R.string.customize_panel_grid_details_on) else stringResource(R.string.customize_panel_grid_details_off)).let { if (choice.gridDetails == null) stringResource(R.string.customize_panel_default_layouts, it) else it }) },
            trailingContent = { Text("$chosen  ›", color = dev.raven.tv.ui.theme.accentText()) },
            modifier = Modifier.semantics { stateDescription = chosen },
        )
    }
    // The plain grids: how many titles across (kept per view).
    if (choice.rows != true && !choice.view.columnChoices.isEmpty()) item {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.customize_panel_columns), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Posters can leave it to the room there is (two big rows, posters first).
                if (choice.view == dev.raven.core.pages.BrowseView.GRID) FilterChip(selected = choice.columns == null, onClick = { choice.onColumns(null) }) { Text(stringResource(R.string.customize_panel_automatic)) }
                choice.view.columnChoices.forEach { n -> FilterChip(selected = n == choice.columns, onClick = { choice.onColumns(n) }) { Text("$n") } }
            }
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
internal fun LazyListScope.layoutItems(container: AppContainer, owner: String, first: FocusRequester?, preview: PrefsPreview? = null) {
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
            @Composable
            fun <T> line(label: String, choices: List<Choice<T>>, current: T?, modifier: Modifier = Modifier, shown: String? = null, change: (PageLook, T) -> PageLook) = ChoiceLine(
                label, choices, current, modifier, shown,
                onTry = { v -> preview?.show(v?.let { { p: DisplayPrefs -> PageLooks.change(p, owner) { l -> change(l, v) } } }) },
            ) { v -> set { change(it, v) }; preview?.keep() }
            // A named look (the user's saved ones, then the built-in) sets everything below at once; the choices under it fine-tune it.
            val yours = stringResource(R.string.layout_picker_yours)
            val builtIn = stringResource(R.string.layout_picker_built_in)
            val named = saved.mapIndexed { i, l -> Choice(l.look, l.name, group = yours.takeIf { i == 0 }) } +
                dev.raven.core.pages.LayoutPreset.entries.mapIndexed { i, p -> Choice(p.look, p.label.text(), p.detail.text(), builtIn.takeIf { i == 0 && saved.isNotEmpty() }) }
            line(stringResource(R.string.customize_panel_look), named, look.takeIf { l -> named.any { it.value == l } }, first?.let { Modifier.focusRequester(it) } ?: Modifier, shown = layoutName(saved, look)) { _, v -> v }
            line(stringResource(R.string.customize_panel_arrangement), PageArrangement.entries.map { Choice(it, it.label.text(), it.note.text()) }, look.arrangement ?: PageArrangement.ROWS) { l, v -> l.copy(arrangement = v) }
            // Stacked rows keep their summary at the top left: no corner to choose there.
            if (arrangement != PageArrangement.STACKED) line(stringResource(R.string.customize_panel_caption_corner), dev.raven.core.pages.CaptionCorner.entries.map { Choice(it, it.label.text()) }, look.captionCorner ?: dev.raven.core.pages.CaptionCorner.ALTERNATE) { l, v -> l.copy(captionCorner = v) }
            line(stringResource(R.string.customize_panel_caption_size), dev.raven.core.pages.CaptionSize.entries.map { Choice(it, it.label.text(), it.detail.text()) }, look.captionSize ?: dev.raven.core.pages.CaptionSize.NORMAL) { l, v -> l.copy(captionSize = v) }
            if (arrangement != PageArrangement.FULL_ART) {
                line(stringResource(R.string.customize_panel_focus_style), dev.raven.core.pages.FocusStyle.entries.map { Choice(it, it.label.text(), it.note.text()) }, look.focusStyle ?: dev.raven.core.pages.FocusStyle.THEME) { l, v -> l.copy(focusStyle = v) }
                line(stringResource(R.string.customize_panel_card_corners), dev.raven.core.pages.CardCorners.entries.map { Choice(it, it.label.text()) }, look.cardCorners ?: dev.raven.core.pages.CardCorners.ROUNDED) { l, v -> l.copy(cardCorners = v) }
                line(stringResource(R.string.customize_panel_card_spacing), dev.raven.core.pages.CardSpacing.entries.map { Choice(it, it.label.text()) }, look.cardSpacing ?: dev.raven.core.pages.CardSpacing.NORMAL) { l, v -> l.copy(cardSpacing = v) }
            }
            if (arrangement == PageArrangement.FULL_ART) line(
                stringResource(R.string.customize_panel_up_down),
                listOf(Choice(false, stringResource(R.string.customize_panel_between_rows)), Choice(true, stringResource(R.string.customize_panel_along_row))),
                look.upDownAlong == true,
            ) { l, v -> l.copy(upDownAlong = v) }
            if (arrangement.oneAtATime) {
                line(stringResource(R.string.customize_panel_row_position), RowPlace.entries.map { Choice(it, it.label.text()) }, look.rowPlace ?: RowPlace.BOTTOM) { l, v -> l.copy(rowPlace = v) }
                line(stringResource(R.string.customize_panel_row_length), RowExtent.entries.map { Choice(it, it.label.text()) }, look.rowExtent ?: RowExtent.FULL) { l, v -> l.copy(rowExtent = v) }
            }
            // Changes that reach past this page's own choices: buttons, each asking first.
            // One under the other, so ▼ meets them in order.
            Column(
                Modifier.padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                dev.raven.tv.ui.theme.OutlinedButton(onClick = { asking = "save" }) { Text(stringResource(R.string.layout_save_more)) }
                if (saved.isNotEmpty()) dev.raven.tv.ui.theme.OutlinedButton(onClick = { asking = "manage" }) { Text(stringResource(R.string.layout_manage_more)) }
                // Says so once it is saved (and still as it was saved).
                dev.raven.core.pages.SavedLayouts.matching(saved, look)?.let {
                    Text(stringResource(R.string.layout_saved_as, it.name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                dev.raven.tv.ui.theme.OutlinedButton(onClick = { asking = "every" }) { Text(stringResource(R.string.customize_panel_save_default_more)) }
                if (own) dev.raven.tv.ui.theme.OutlinedButton(onClick = { asking = "back" }) { Text(stringResource(R.string.customize_panel_reset_default_more)) }
            }
        }
        when (asking) {
            "manage" -> ManageLayouts(container, saved) { asking = null }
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
