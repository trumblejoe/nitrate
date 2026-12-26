package dev.nitrate.tv.ui.home

import dev.nitrate.android.words.text
import dev.nitrate.tv.ui.rows.PageEditor
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.tv.ui.components.tabKeys
import dev.nitrate.android.viewmodel.RowsState
import dev.nitrate.android.viewmodel.RowsViewModel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.MediaServer
import dev.nitrate.android.storage.DisplaySettingsStore
import dev.nitrate.tv.ui.rows.RowsPage
import kotlinx.coroutines.launch
import dev.nitrate.core.model.MediaItem
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

@Composable
fun HomeScreen(
    repository: MediaServer,
    displaySettings: DisplaySettingsStore,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    onSignOut: () -> Unit,
    /** Switches to the offline home when the server can't be reached. */
    onOffline: () -> Unit = {},
    /** The user's custom pages: pinned ones show above the classic rows. */
    customPages: List<dev.nitrate.core.pages.CustomPage> = emptyList(),
    /** Server pushes (new items, watch changes) that reload the rows. */
    changes: kotlinx.coroutines.flow.Flow<Unit> = kotlinx.coroutines.flow.emptyFlow(),
    /** Rows as last loaded, shown at once while fresh ones load. */
    dataCache: dev.nitrate.android.storage.DataCache? = null,
    /** A playlist pinned to Home (`DisplayPrefs.homePlaylists`) as one of its tabs: its page, [header] (the tabs) above it. */
    playlistPage: (@Composable (playlistId: String, header: @Composable () -> Unit) -> Unit)? = null,
) {
    val playlistOrders = dev.nitrate.tv.ui.pages.LocalTvContainer.current?.playlists
    val vm = viewModel(key = "home") { RowsViewModel(PageKeys.HOME, repository::homeRows, displaySettings, repository, changes, cache = dataCache, loadProgressSkipping = dev.nitrate.android.viewmodel.homeRowsLoader(repository, displaySettings, playlistOrders)) }
    val state by vm.state.collectAsStateWithLifecycle()
    // Continue Watching and Next Up as one row or two: the page is loaded again when that changes.
    val combineRows = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.combineContinueNextUp
    var combineSeen by remember { mutableStateOf(combineRows) }
    LaunchedEffect(combineRows) { if (combineRows != combineSeen) { combineSeen = combineRows; vm.refresh() } }
    // What's coming up, for the menu's stop: read once Home shows, never before it.
    val container = dev.nitrate.tv.ui.pages.LocalTvContainer.current
    val partners = container?.partners?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(state is RowsState.Loaded, partners) { if (state is RowsState.Loaded) container?.refreshComingWeek() }
    val overrides by vm.overrides.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    if (editing) PageEditor(stringResource(R.string.home_screen_title), vm, repository, libraryId = null, onDone = { editing = false })
    val signOut: () -> Unit = onSignOut

    // Refresh "Continue Watching" when returning from the player or details.
    // Saved with the screen, so coming back (from the player) counts as coming back.
    var firstResume by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        if (!firstResume) vm.refresh()
        firstResume = false
        onPauseOrDispose { }
    }

    val content = remember { FocusRequester() }
    // Saved with the page: coming back (from a details page) leaves focus to the rows, which put it on the card left.
    var focusedOnce by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var homeHasFocus by remember { mutableStateOf(false) }
    // Home's own layout (it may differ from every page's: core PageLooks).
    val prefs = dev.nitrate.core.pages.PageLooks.forPage(dev.nitrate.tv.ui.components.LocalDisplayPrefs.current, PageKeys.HOME)
    val fullArt = prefs.tvArrangement.fullArt
    // Home's sections: Home, then the pages pinned to it, then the playlists pinned to it. They're
    // shown in the menu (under Home's stop) and changed from the page's switcher.
    val pinnedPlaylists = if (playlistPage == null) emptyMap() else dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.homePlaylists
    val sections = dev.nitrate.core.pages.PageSections.forHome(customPages, pinnedPlaylists)
    val start = LocalStartSection.current
    var switched by remember { mutableStateOf<String?>(null) }
    var sectionId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(start.take(dev.nitrate.core.pages.MenuStops.HOME)) }
    LaunchedEffect(start.version) { start.take(dev.nitrate.core.pages.MenuStops.HOME)?.let { sectionId = it; switched = "start#" + System.nanoTime() } }
    val section = dev.nitrate.core.pages.PageSections.showing(sections, sectionId) ?: sections.first()
    val openPage = section.customPageId?.let { id -> customPages.firstOrNull { it.id == id } }
    val openPlaylist = section.playlistId
    LaunchedEffect(switched) {
        if (switched == null) return@LaunchedEffect
        // The new section is composed a frame or two later, and a grid's titles may take a few seconds
        // to arrive: focus goes into it as soon as there's something to take it, never left nowhere.
        // Asked again until Home really has it (a first card can take it and then be replaced).
        repeat(100) {
            kotlinx.coroutines.delay(48)
            if (homeHasFocus) return@LaunchedEffect
            runCatching { content.requestFocus() }
        }
    }
    // Stepped with ◀▶ on the switcher ([keep]): focus stays on it; otherwise it goes into the new section.
    fun select(id: String, keep: Boolean = false) { if (id != section.id) { sectionId = id.takeIf { it != dev.nitrate.core.pages.PageSection.HOME }; if (!keep) switched = id + "#" + System.nanoTime() } }
    // Back on a pinned page goes to Home itself first (as on a library's other sections).
    androidx.activity.compose.BackHandler(enabled = !section.isHome) { select(dev.nitrate.core.pages.PageSection.HOME) }
    // Where you are and the way to another section, small at the top left, once Home has sections to
    // tell apart; reached with ▲ from the page's top.
    val tabs: (@Composable () -> Unit)? = if (sections.size < 2) null else {
        {
            SectionSwitcher(
                stringResource(R.string.home_screen_title), sections, section,
                onStep = { select(it, keep = true) }, onSelect = { select(it) },
                Modifier.padding(start = 58.dp, end = 58.dp, top = 24.dp, bottom = 8.dp),
                sectionName = section.label.text().takeIf { !section.isHome },
            )
        }
    }
    MainMenu(dev.nitrate.core.pages.MenuStops.HOME, overlay = fullArt) { insets ->
    ReportSections(sections, section.id, ::select, content)
    // Channel/Page keys step through Home and its pinned pages from anywhere on the page.
    Box(Modifier.fillMaxSize()
        .tabKeys(sections.map { it.id }, section.id, ::select)
        .onFocusChanged { homeHasFocus = it.hasFocus }.focusRequester(content).focusGroup()) {
    if (openPlaylist != null && playlistPage != null) {
        key(openPlaylist) { playlistPage(openPlaylist) { Box(Modifier.padding(top = insets.top, start = insets.start)) { tabs!!() } } }
    } else if (openPage != null) {
        // The page is drawn again as it goes from loading to its rows: focus goes into it through that
        // (only just after choosing it, so later reloads never take focus).
        var chosenAt by remember(openPage.id) { mutableStateOf(System.currentTimeMillis()) }
        key(openPage.id) {
        PinnedPage(openPage, repository, displaySettings, changes, dataCache, fullArt, insets, tabs!!, onOpen, onPlay, content,
            onRedrawn = { if (System.currentTimeMillis() - chosenAt < 4_000) switched = openPage.id + "#" + System.nanoTime() })
        }
    } else when (val s = state) {
        RowsState.Loading -> dev.nitrate.tv.ui.components.RowsPlaceholder()
        is RowsState.Error -> Box(Modifier.fillMaxSize(), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(s.message, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = vm::refresh) { Text(stringResource(R.string.home_screen_retry)) }
                    OutlinedButton(onClick = onOffline) { Text(stringResource(R.string.home_screen_work_offline)) }
                    OutlinedButton(onClick = signOut) { Text(stringResource(R.string.home_screen_sign_out)) }
                }
            }
        }
        is RowsState.Loaded -> {
            val page: @Composable (header: (@Composable () -> Unit)?) -> Unit = { header ->
                if (fullArt) FullArtPage(
                    rows = s.rows, overrides = overrides, repository = repository, onOpen = onOpen, onPlay = onPlay,
                    onSaveDisplay = vm::save, onEditPage = { editing = true }, insets = insets, header = header,
                ) else RowsPage(
                    rows = s.rows, overrides = overrides, repository = repository, onOpen = onOpen, onPlay = onPlay,
                    onSaveDisplay = vm::save, onEditPage = { editing = true }, header = header, startOnRows = true,
                )
            }
            // Home itself is always its rows, under the tabs (pinned pages) when it has them: the View
            // button (titles in a view) is only on the other tabs.
            androidx.compose.runtime.CompositionLocalProvider(dev.nitrate.tv.ui.pages.LocalPageRows provides vm) { page(tabs) }
        }
    }
    }
    }
    // Start on the rows, not the menu (the menu is a press to the left).
    LaunchedEffect(state is RowsState.Loaded) {
        if (state !is RowsState.Loaded) return@LaunchedEffect
        if (!focusedOnce) {
            kotlinx.coroutines.delay(50)
            focusedOnce = runCatching { content.requestFocus() }.getOrDefault(false)
        } else {
            // Back on Home: the rows put focus on the card left; with none to go back to, the first row.
            kotlinx.coroutines.delay(1_200)
            if (!homeHasFocus) runCatching { content.requestFocus() }
        }
    }
}

/** A pinned page as one of Home's sections: its rows, laid out as Home is, the page's label above them. */
@Composable
private fun PinnedPage(
    page: dev.nitrate.core.pages.CustomPage,
    repository: MediaServer,
    displaySettings: DisplaySettingsStore,
    changes: kotlinx.coroutines.flow.Flow<Unit>,
    dataCache: dev.nitrate.android.storage.DataCache?,
    fullArt: Boolean,
    insets: MenuInsets,
    tabs: @Composable () -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem) -> Unit,
    /** Home's own focus: where focus goes after the page's view changes in Customize. */
    tabFocus: FocusRequester,
    onRedrawn: () -> Unit,
) {
    val vm = viewModel(key = "custom-${page.id}") { RowsViewModel(PageKeys.custom(page.id), { emptyList() }, displaySettings, repository, changes, cache = dataCache) }
    val state by vm.state.collectAsStateWithLifecycle()
    val overrides by vm.overrides.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    if (editing) PageEditor(page.title, vm, repository, libraryId = null, onDone = { editing = false })
    val shape = when (val s = state) { is RowsState.Loaded -> if (s.rows.isEmpty()) "empty" else "rows"; is RowsState.Error -> "error"; RowsState.Loading -> "loading" }
    LaunchedEffect(shape) { onRedrawn() }
    // The label where it is on the full page: top left.
    val placedTabs: @Composable () -> Unit = {
        Box(Modifier.fillMaxWidth().padding(start = insets.start), contentAlignment = Alignment.TopStart) { tabs() }
    }
    when (val s = state) {
        is RowsState.Loaded -> when {
            s.rows.isEmpty() -> Column(Modifier.fillMaxSize().padding(top = insets.top)) {
                placedTabs()
                Text(stringResource(R.string.home_screen_no_rows),
                    Modifier.padding(horizontal = 58.dp, vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { editing = true }, modifier = Modifier.padding(horizontal = 58.dp)) { Text(stringResource(R.string.home_screen_edit_rows)) }
            }
            else -> dev.nitrate.tv.ui.library.RowsOrTitles("rows/${PageKeys.custom(page.id)}", s.rows, repository, displaySettings, tabs, onOpen, onPlay, tabName = page.title, upTo = tabFocus) { header ->
                androidx.compose.runtime.CompositionLocalProvider(dev.nitrate.tv.ui.pages.LocalPageRows provides vm) {
                if (fullArt) FullArtPage(s.rows, overrides, repository, onOpen, onPlay, vm::save, onEditPage = { editing = true }, insets = insets, header = header)
                else RowsPage(s.rows, overrides, repository, onOpen, onPlay, vm::save, header = header, onEditPage = { editing = true })
                }
            }
        }
        is RowsState.Error -> Column(Modifier.padding(top = insets.top)) { placedTabs(); Text(s.message, Modifier.padding(58.dp), color = MaterialTheme.colorScheme.error) }
        RowsState.Loading -> Column(Modifier.padding(top = insets.top)) { placedTabs(); dev.nitrate.tv.ui.components.RowsPlaceholder(top = 40.dp) }
    }
}
