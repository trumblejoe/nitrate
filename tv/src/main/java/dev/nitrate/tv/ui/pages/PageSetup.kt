package dev.nitrate.tv.ui.pages

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.viewmodel.RowsViewModel
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.LibraryTab
import dev.nitrate.core.pages.LibraryTabKind
import dev.nitrate.core.pages.LibraryTabs
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.pages.CustomPage
import dev.nitrate.core.effects.PageTheme
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.rows.PageEditor
import dev.nitrate.tv.ui.effects.withTheme
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

private val Padding = 58.dp

/**
 * Settings → Display → Pages: every page with a look of its own to set (Home, each library, More
 * from… pages), each saying how it's laid out and its theme. Each opens that page's Customize panel at
 * This page (its sections, theme, background and layout): the same choices as on the page itself, not
 * a second copy of them.
 */
@Composable
fun PageSetupScreen(container: AppContainer) {
    val first = remember { FocusRequester() }
    val prefs = rememberStoredPrefs(container)
    val libraries by produceState(emptyList<MediaItem>()) { value = runCatching { container.server.views() }.getOrDefault(emptyList()) }
    val shown = libraries.filter { it.collection != CollectionKind.LIVE_TV && it.collection != CollectionKind.PLAYLISTS }
    @Composable
    fun summary(key: String) = listOf(
        if (dev.nitrate.core.pages.PageLooks.hasOwn(prefs, key)) stringResource(R.string.page_setup_own_layout) else stringResource(R.string.page_setup_default_layout),
        stringResource(R.string.page_setup_theme_line, (prefs.pageThemes[key] ?: PageTheme.NONE).label.text()),
    ).joinToString(" · ")
    var customizing by remember { mutableStateOf<String?>(null) }
    @Composable
    fun PageLine(key: String, name: String, modifier: Modifier = Modifier) = ListItem(
        selected = false, onClick = { customizing = key },
        headlineContent = { Text(name) },
        supportingContent = { Text(summary(key)) },
        trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
        modifier = modifier,
    )
    LazyColumn(contentPadding = PaddingValues(horizontal = Padding, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
        item { SetupHeader(stringResource(R.string.page_setup_pages), null) }
        item { PageLine(PageKeys.HOME, stringResource(R.string.page_setup_home), Modifier.focusRequester(first)) }
        items(shown, key = { it.id }) { lib -> PageLine(PageKeys.library(lib.id), lib.name) }
        // The pages a title's studio, year or cast open: one look for them all.
        item { PageLine(PageKeys.MORE_FROM, stringResource(R.string.page_setup_more_from)) }
    }
    customizing?.let { key ->
        CustomizePanel(container, key, CustomizeRequest(null, null, CustomizeSection.PAGE), only = setOf(CustomizeSection.PAGE)) { customizing = null }
    }
    // Onto Home as the page opens (the list places its lines a frame or two later: asked until it's there).
    LaunchedEffect(Unit) {
        repeat(20) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(50) }
    }
}

/**
 * Home's setup, laid out like a library's: its theme, then its tabs. "Home" (its own rows) comes
 * first and always shows; the user's own pages follow, shown as tabs when switched on (pinned), and
 * "Add your own section" makes a new one.
 */
@Composable
fun HomeSetupScreen(container: AppContainer) {
    val server = container.server
    val user = server.userId
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    val prefs = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
    val stored = rememberStoredPrefs(container)
    val pages by remember(user) { user?.let { container.displaySettings.customPages(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()) }.collectAsState(emptyList())
    fun save(next: List<CustomPage>) { val u = user ?: return; scope.launch { container.displaySettings.saveCustomPages(u, next) } }
    var choosingTheme by remember { mutableStateOf(false) }
    var actingHome by remember { mutableStateOf(false) }
    var acting by remember { mutableStateOf<CustomPage?>(null) }
    var renaming by remember { mutableStateOf<CustomPage?>(null) }
    var adding by remember { mutableStateOf(false) }
    var editingHome by remember { mutableStateOf(false) }
    var editingPage by remember { mutableStateOf<CustomPage?>(null) }
    if (choosingTheme) ThemeChoice(container, PageKeys.HOME, stringResource(R.string.page_setup_home)) { choosingTheme = false }
    var choosingBackground by remember { mutableStateOf(false) }
    if (choosingBackground) BackgroundChoice(container, PageKeys.HOME, stringResource(R.string.page_setup_home)) { choosingBackground = false }

    // Only the sections: the page's theme, background and layout are beside them in Customize → This page.
    SetupPage(stringResource(R.string.page_setup_home), first) {
        item { TabsLabel() }
        item { TabItem(stringResource(R.string.page_setup_home), null, shown = null, modifier = Modifier.focusRequester(first)) { actingHome = true } }
        items(pages, key = { it.id }) { page ->
            TabItem(page.title, stringResource(R.string.page_setup_your_page), shown = page.pinned) { acting = page }
        }
        // Playlists pinned to Home from their page's More: unpinned here too.
        items(stored.homePlaylists.entries.toList(), key = { "playlist-" + it.key }) { (id, name) ->
            TabItem(name, stringResource(R.string.page_setup_playlist), shown = true) {
                val u = user ?: return@TabItem
                scope.launch { container.displaySettings.savePrefs(u, stored.copy(homePlaylists = stored.homePlaylists - id)) }
            }
        }
        item { AddTabItem { adding = true } }
    }

    if (actingHome) TabActions(stringResource(R.string.page_setup_home), hidden = null, upEnabled = false, downEnabled = false, onDismiss = { actingHome = false },
        onRows = { actingHome = false; editingHome = true })
    acting?.let { page ->
        val i = pages.indexOfFirst { it.id == page.id }
        TabActions(
            page.title, hidden = !page.pinned, upEnabled = i > 0, downEnabled = i in 0 until pages.lastIndex,
            onDismiss = { acting = null },
            onToggle = { save(pages.map { if (it.id == page.id) it.copy(pinned = !it.pinned) else it }); acting = null },
            onMove = { by -> save(movePage(pages, page.id, by)); acting = null },
            onRename = { renaming = page; acting = null },
            onRows = { editingPage = page; acting = null },
            removeLabel = stringResource(R.string.page_setup_delete_page),
            onRemove = { user?.let { scope.launch { container.displaySettings.deleteCustomPage(it, page.id) } }; acting = null },
        )
    }
    renaming?.let { page ->
        NameDialog(stringResource(R.string.page_setup_rename_section), page.title, onDismiss = { renaming = null }) { name ->
            save(pages.map { if (it.id == page.id) it.copy(title = name.trim().ifEmpty { it.title }) else it })
            renaming = null
        }
    }
    if (adding) {
        val defaultPageName = stringResource(R.string.page_setup_default_page_name)
        NameDialog(stringResource(R.string.page_setup_own_section), "", onDismiss = { adding = false }) { name ->
            val made = CustomPage(dev.nitrate.tv.ui.rows.newId(), name.trim().ifEmpty { defaultPageName }, pinned = true)
            save(pages + made)
            adding = false
            // Straight on to its rows: an empty tab shows nothing.
            editingPage = made
        }
    }
    if (editingHome) {
        val vm = viewModel(key = "home-setup") {
            RowsViewModel(PageKeys.HOME, server::homeRows, container.displaySettings, server, container.serverChanges, cache = container.dataCache)
        }
        PageEditor(stringResource(R.string.page_setup_home), vm, server, libraryId = null, onDone = { editingHome = false })
    }
    editingPage?.let { page ->
        val vm = viewModel(key = "custom-setup-${page.id}") {
            RowsViewModel(PageKeys.custom(page.id), { emptyList() }, container.displaySettings, server, container.serverChanges, cache = container.dataCache)
        }
        PageEditor(page.title, vm, server, libraryId = null, onDone = { editingPage = null })
    }
}

private fun movePage(pages: List<CustomPage>, id: String, by: Int): List<CustomPage> {
    val i = pages.indexOfFirst { it.id == id }
    val j = i + by
    if (i < 0 || j !in pages.indices) return pages
    return pages.toMutableList().apply { add(j, removeAt(i)) }
}

// ---- The frame every page's setup shares ----

@Composable
private fun SetupHeader(title: String, intro: String?) {
    Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.displaySmall)
        if (intro != null) Text(intro, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One page's setup: its name, then [content] (theme, tabs), the same for Home and every library. */
@Composable
private fun SetupPage(title: String, first: FocusRequester, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyColumn(contentPadding = PaddingValues(horizontal = Padding, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
        item { SetupHeader(title, null) }
        content()
    }
    // Focus onto the first section as the page opens (the list loads a moment later: asked until it's there).
    LaunchedEffect(Unit) {
        repeat(20) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(50) }
    }
}

@Composable
internal fun ThemeItem(theme: PageTheme?, focus: FocusRequester?, onClick: () -> Unit) {
    // Focus starts here, once: asked for after the row is built (asking earlier does nothing), and
    // never again (a list loading later used to pull focus back here, even out of an open picker).
    var taken by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (focus != null) LaunchedEffect(Unit) { if (!taken) { kotlinx.coroutines.android.awaitFrame(); runCatching { focus.requestFocus() }; taken = true } }
    val modifier = if (focus != null) Modifier.focusRequester(focus) else Modifier
    ListItem(
        selected = false, onClick = onClick,
        headlineContent = { Text(stringResource(R.string.page_setup_theme)) },
        trailingContent = { Text("${(theme ?: PageTheme.NONE).label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
        modifier = modifier,
    )
}

@Composable
private fun TabsLabel() {
    Text(stringResource(R.string.page_setup_sections), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
}

/** A tab: [shown] is its switch (null for one that always shows). */
@Composable
private fun TabItem(label: String, detail: String?, shown: Boolean?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    ListItem(
        selected = false, onClick = onClick,
        headlineContent = { Text(label) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { if (shown != null) dev.nitrate.tv.ui.theme.ThemedSwitch(checked = shown, onCheckedChange = null) else Text(stringResource(R.string.page_setup_always), color = MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = modifier,
    )
}

@Composable
private fun AddTabItem(onClick: () -> Unit) {
    ListItem(
        selected = false, onClick = onClick,
        headlineContent = { Text(stringResource(R.string.page_setup_add_section)) },
        supportingContent = { Text(stringResource(R.string.page_setup_add_section_examples)) },
        trailingContent = { Text("+", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
}

/** What can be done to a tab, the same choices on Home and in libraries; null leaves a choice out. */
@Composable
private fun TabActions(
    label: String,
    hidden: Boolean?,
    upEnabled: Boolean,
    downEnabled: Boolean,
    onDismiss: () -> Unit,
    onToggle: (() -> Unit)? = null,
    onMove: ((Int) -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onRows: (() -> Unit)? = null,
    removeLabel: String = stringResource(R.string.page_setup_remove_section),
    onRemove: (() -> Unit)? = null,
) {
    val focus = remember { FocusRequester() }
    TvDialog(onDismiss = onDismiss, width = 520) {
        Text(label, style = MaterialTheme.typography.headlineSmall)
        // The first choice takes focus, whichever it is.
        var focusTaken = false
        fun first(): Modifier = if (focusTaken) Modifier else { focusTaken = true; Modifier.focusRequester(focus) }
        if (hidden != null && onToggle != null) Button(onClick = onToggle, modifier = first()) { Text(if (hidden) stringResource(R.string.page_setup_show_section) else stringResource(R.string.page_setup_hide_section)) }
        if (onRows != null) OutlinedButton(onClick = onRows, modifier = first()) { Text(stringResource(R.string.page_setup_rows)) }
        if (onMove != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onMove(-1) }, enabled = upEnabled, modifier = if (upEnabled) first() else Modifier) { Text(stringResource(R.string.page_setup_move_up)) }
            OutlinedButton(onClick = { onMove(1) }, enabled = downEnabled, modifier = if (downEnabled) first() else Modifier) { Text(stringResource(R.string.page_setup_move_down)) }
        }
        if (onRename != null) OutlinedButton(onClick = onRename, modifier = first()) { Text(stringResource(R.string.page_setup_rename)) }
        if (onRemove != null) OutlinedButton(onClick = onRemove, modifier = first()) { Text(removeLabel) }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

/**
 * One library's tabs: every kind it offers and the user's own, in order. OK on a tab: show or hide
 * it, move it, rename it, edit its rows (row tabs), or remove it (your own). "Add your own section" at
 * the end.
 */
@Composable
fun LibraryTabsScreen(container: AppContainer, libraryId: String) {
    val server = container.server
    val user = server.userId
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    val library by produceState<MediaItem?>(null, libraryId) { value = runCatching { server.getItem(libraryId) }.getOrNull() }
    val lib = library
    val saved by remember(user, libraryId) {
        user?.let { container.displaySettings.libraryTabs(it, libraryId) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(emptyList())
    val hasRecommended = lib?.collection == CollectionKind.MOVIES || lib?.collection == CollectionKind.TV_SHOWS
    val tabs = LibraryTabs.resolve(saved, hasRecommended, music = lib?.collection == CollectionKind.MUSIC)
    fun save(next: List<LibraryTab>) { val u = user ?: return; scope.launch { container.displaySettings.saveLibraryTabs(u, libraryId, next) } }
    var acting by remember { mutableStateOf<LibraryTab?>(null) }
    var renaming by remember { mutableStateOf<LibraryTab?>(null) }
    var adding by remember { mutableStateOf(false) }
    var editingRows by remember { mutableStateOf<LibraryTab?>(null) }
    var choosingTheme by remember { mutableStateOf(false) }
    val prefs = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
    if (choosingTheme) ThemeChoice(container, PageKeys.library(libraryId), lib?.name ?: stringResource(R.string.page_setup_library)) { choosingTheme = false }
    var choosingBackground by remember { mutableStateOf(false) }
    if (choosingBackground) BackgroundChoice(container, PageKeys.library(libraryId), lib?.name ?: stringResource(R.string.page_setup_library)) { choosingBackground = false }

    // Only the sections: the page's theme, background and layout are beside them in Customize → This page.
    SetupPage(lib?.name ?: stringResource(R.string.page_setup_library), first) {
        item { TabsLabel() }
        items(tabs, key = { it.id }) { tab ->
            TabItem(tab.label.text(), if (tab.title != null && tab.kind != LibraryTabKind.OWN) tab.kind.label.text() else null, shown = !tab.hidden,
                modifier = if (tab == tabs.firstOrNull()) Modifier.focusRequester(first) else Modifier) { acting = tab }
        }
        item { AddTabItem { adding = true } }
    }

    acting?.let { tab ->
        val rows = tab.kind in setOf(LibraryTabKind.RECOMMENDED, LibraryTabKind.GENRES, LibraryTabKind.STUDIOS, LibraryTabKind.DECADES, LibraryTabKind.OWN)
        fun act(change: (List<LibraryTab>) -> List<LibraryTab>) { save(change(tabs)); acting = null }
        TabActions(
            tab.label.text(), hidden = tab.hidden, upEnabled = tabs.first().id != tab.id, downEnabled = tabs.last().id != tab.id,
            onDismiss = { acting = null },
            onToggle = { act { list -> list.map { if (it.id == tab.id) it.copy(hidden = !it.hidden) else it } } },
            onMove = { by -> act { LibraryTabs.move(it, tab.id, by) } },
            onRename = { renaming = tab; acting = null },
            onRows = if (rows) ({ editingRows = tab; acting = null }) else null,
            onRemove = if (tab.kind == LibraryTabKind.OWN) ({ act { list -> list.filterNot { it.id == tab.id } } }) else null,
        )
    }

    val kindNames = LibraryTabKind.entries.associateWith { it.label.text() }
    renaming?.let { tab ->
        NameDialog(stringResource(R.string.page_setup_rename_section), tab.label.text(), onDismiss = { renaming = null }) { name ->
            save(tabs.map { if (it.id == tab.id) it.copy(title = name.trim().takeIf { n -> n.isNotEmpty() && n != kindNames[it.kind] }) else it })
            renaming = null
        }
    }
    if (adding) {
        val defaultSectionName = stringResource(R.string.page_setup_default_section_name)
        NameDialog(stringResource(R.string.page_setup_own_section), "", onDismiss = { adding = false }) { name ->
            val made = LibraryTabs.newOwn(tabs, name.trim().ifEmpty { defaultSectionName })
            save(tabs + made)
            adding = false
            // Straight on to its rows: an empty tab shows nothing.
            editingRows = made
        }
    }
    editingRows?.let { tab ->
        if (lib != null) {
            val types = LibraryTabs.typesFor(lib.collection)
            val vm = viewModel(key = "tab-setup-${lib.id}-${tab.id}") {
                RowsViewModel(
                    LibraryTabs.pageKey(lib.id, tab),
                    {
                        when (tab.kind) {
                            LibraryTabKind.RECOMMENDED -> server.libraryRows(lib)
                            LibraryTabKind.OWN -> emptyList()
                            else -> LibraryTabs.rows(lib.id, tab.kind, types, { server.genres(lib.id) }, { server.studios(lib.id) }, { server.libraryFilters(lib.id, types).years }, server::queryItems, limit = server.rowLimit)
                        }
                    },
                    container.displaySettings, server, container.serverChanges,
                )
            }
            PageEditor("${lib.name} · ${tab.label.text()}", vm, server, libraryId = lib.id, onDone = { editingRows = null })
        }
    }
}

/** Picks [pageKey]'s theme and saves it in the display profile. */
@Composable
internal fun ThemeChoice(container: AppContainer, pageKey: String, name: String, onDone: () -> Unit) {
    // What's stored, not the page's view of it (this opens from inside a page).
    val prefs = rememberStoredPrefs(container)
    dev.nitrate.tv.ui.effects.PageThemePicker(name, prefs.pageThemes[pageKey] ?: dev.nitrate.core.effects.PageTheme.NONE, onPick = { theme ->
        // The stored settings, not a page's own view of them (this can open from inside a page).
        container.changePrefs { it.withTheme(pageKey, theme) }
        onDone()
    }, onDismiss = onDone)
}

/** The page's background: the title's picture, a colour from it, a gradient or a flat colour. */
@Composable
internal fun TitleThemeItem(on: Boolean, onClick: () -> Unit) {
    // The focused title's own cutout standing in the page's picture (core themes/TitleThemes), on or off for this page.
    ListItem(
        selected = false, onClick = onClick,
        headlineContent = { Text(stringResource(R.string.page_setup_title_theme)) },
        trailingContent = { Text(stringResource(if (on) R.string.page_setup_title_theme_on else R.string.page_setup_title_theme_off), color = dev.nitrate.tv.ui.theme.accentText()) },
    )
}

@Composable
internal fun BackgroundItem(choice: dev.nitrate.core.effects.PageBackdrop?, onClick: () -> Unit) {
    val c = choice ?: dev.nitrate.core.effects.PageBackdrop.ARTWORK
    ListItem(
        selected = false, onClick = onClick,
        headlineContent = { Text(stringResource(R.string.page_setup_background)) },
        leadingContent = { Swatch(c) },
        trailingContent = { Text("${c.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
}

/** A small sample of a background (the smart ones in a stand-in colour). */
@Composable
private fun Swatch(choice: dev.nitrate.core.effects.PageBackdrop) {
    Box(Modifier.size(width = 54.dp, height = 32.dp).clip(androidx.tv.material3.MaterialTheme.shapes.small).background(androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant)) {
        when (choice.kind) {
            dev.nitrate.core.effects.PageBackdrop.Kind.ARTWORK -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF6B4A2B), Color(0xFF24324A)))))
            dev.nitrate.core.effects.PageBackdrop.Kind.SMART_GRADIENT -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF7A3B52), Color(0xFF2E1520), Color(0xFF050608)))))
            dev.nitrate.core.effects.PageBackdrop.Kind.SMART_COLOUR -> Box(Modifier.fillMaxSize().background(Color(0xFF3A2131)))
            else -> dev.nitrate.tv.ui.effects.PageBackground(choice, null)
        }
    }
}

/** Picks [pageKey]'s background and saves it in the display profile. */
@Composable
internal fun BackgroundChoice(container: AppContainer, pageKey: String, name: String, onDone: () -> Unit) {
    val prefs = rememberStoredPrefs(container)
    val now = prefs.pageBackdrops[pageKey] ?: dev.nitrate.core.effects.PageBackdrop.ARTWORK
    val focus = remember { FocusRequester() }
    TvDialog(onDismiss = onDone, width = 640) {
        Text(stringResource(R.string.page_setup_background_title, name), style = MaterialTheme.typography.headlineSmall)
        dev.nitrate.core.effects.PageBackdrop.entries.forEach { b ->
            ListItem(
                selected = b == now,
                onClick = {
                    container.changePrefs { p -> p.copy(pageBackdrops = if (b == dev.nitrate.core.effects.PageBackdrop.ARTWORK) p.pageBackdrops - pageKey else p.pageBackdrops + (pageKey to b)) }
                    onDone()
                },
                headlineContent = { Text(b.label.text()) },
                supportingContent = { Text(b.detail.text()) },
                leadingContent = { Swatch(b) },
                modifier = if (b == now) Modifier.focusRequester(focus) else Modifier,
            )
        }
    }
    LaunchedEffect(Unit) { kotlinx.coroutines.android.awaitFrame(); runCatching { focus.requestFocus() } }
}

/** A page's layout from its setup: the same choices as the Customize panel's Layout. */
@Composable
internal fun LayoutItem(container: AppContainer, pageKey: String) {
    val prefs = rememberStoredPrefs(container)
    var open by remember { mutableStateOf(false) }
    ListItem(
        selected = false, onClick = { open = true },
        headlineContent = { Text(stringResource(R.string.page_setup_layout)) },
        supportingContent = { Text(if (dev.nitrate.core.pages.PageLooks.hasOwn(prefs, pageKey)) stringResource(R.string.page_setup_its_own) else stringResource(R.string.page_setup_default_layout)) },
        trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (open) {
        val focus = remember { FocusRequester() }
        TvDialog(onDismiss = { open = false }, width = 620) {
            Text(stringResource(R.string.page_setup_layout), style = MaterialTheme.typography.headlineSmall)
            LazyColumn(Modifier.heightIn(max = 520.dp)) { layoutItems(container, pageKey, focus) }
        }
        LaunchedEffect(Unit) { kotlinx.coroutines.android.awaitFrame(); runCatching { focus.requestFocus() } }
    }
}
