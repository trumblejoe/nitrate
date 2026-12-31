package dev.raven.tv.ui.pages

import dev.raven.android.words.text
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import dev.raven.core.pages.TvMenuStyle
import dev.raven.core.pages.applyEverywhere
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.theme.Button
import androidx.tv.material3.Card
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.raven.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.android.viewmodel.RowsState
import dev.raven.android.viewmodel.RowsViewModel
import dev.raven.core.model.MediaItem
import dev.raven.core.pages.AccentMode
import dev.raven.core.pages.CardTitles
import dev.raven.core.pages.CustomPage
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.PageKeys
import dev.raven.tv.ui.components.LocalDisplayPrefs
import dev.raven.tv.ui.components.TvTextField
import dev.raven.tv.ui.rows.PageEditor
import dev.raven.tv.ui.rows.RowsPage
import dev.raven.tv.ui.rows.newId
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.raven.tv.R

private val PagePadding = 58.dp

@Composable
fun rememberCustomPages(container: AppContainer): List<CustomPage> {
    val user = container.server.userId
    val flow = remember(user) { user?.let { container.displaySettings.customPages(it) } ?: flowOf(emptyList()) }
    return flow.collectAsState(emptyList()).value
}

/** Every custom page, and a way to make one. */
@Composable
fun PagesScreen(container: AppContainer, onOpen: (String, Boolean) -> Unit) {
    val pages = rememberCustomPages(container)
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    // Laid out like the menu's other pages (More): same margins, same size of heading.
    Column(Modifier.fillMaxSize().padding(horizontal = PagePadding, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.pages_your_pages), style = MaterialTheme.typography.headlineMedium)
        // Tiles in a grid like More's (a row of cards kept Left from reaching the menu).
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            androidx.compose.foundation.lazy.grid.GridCells.Adaptive(260.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(key = "new") { PageTile(stringResource(R.string.pages_new_page), null, androidx.compose.material.icons.Icons.Filled.Add, Modifier.focusRequester(first)) { creating = true } }
            items(pages.size, key = { pages[it].id }) { i -> val page = pages[i]; PageTile(page.title, if (page.pinned) stringResource(R.string.pages_home_section) else null, dev.raven.tv.ui.home.NavIcons.pages) { onOpen(page.id, false) } }
        }
    }
    // Once the grid has placed its first tile (asking at once found nothing and left focus nowhere).
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(50); runCatching { first.requestFocus() } }
    if (creating) NameDialog(stringResource(R.string.pages_new_page), "", onDismiss = { creating = false }) { name ->
        creating = false
        val user = container.server.userId ?: return@NameDialog
        val page = CustomPage(newId(), name)
        scope.launch {
            container.displaySettings.saveCustomPages(user, pages + page)
            onOpen(page.id, true)
        }
    }
}

@Composable
private fun PageTile(title: String, note: String?, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.tv.material3.Surface(
        onClick = onClick,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.tv.material3.MaterialTheme.shapes.medium),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.08f),
            contentColor = Color.White,
            focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseSurface,
            focusedContentColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface,
        ),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        modifier = modifier.height(140.dp),
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.tv.material3.Icon(icon, contentDescription = null, modifier = Modifier.padding(bottom = 10.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
internal fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val first = remember { FocusRequester() }
    dev.raven.tv.ui.lists.TvDialog(onDismiss, width = 480) {
        Column(
            Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            TvTextField(name, { name = it }, placeholder = stringResource(R.string.pages_name_example), modifier = Modifier.focusRequester(first))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { if (name.isNotBlank()) onSave(name.trim()) }) { Text(stringResource(R.string.pages_save)) }
                OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.pages_cancel)) }
            }
        }
    }
    TakeFocus(first)
}

/** A custom page: its rows, plus edit, rename, pin and delete. */
@Composable
fun CustomPageScreen(
    container: AppContainer, pageId: String, editNow: Boolean, onOpen: (MediaItem) -> Unit, onPlay: (MediaItem) -> Unit, onDeleted: () -> Unit,
    insets: dev.raven.tv.ui.home.MenuInsets = dev.raven.tv.ui.home.MenuInsets(),
    /** Whether the page is a stop in the menu itself, and putting it there or taking it out (null: not offered). */
    inMenu: Boolean? = null,
    setMenu: (Boolean) -> Unit = {},
) {
    val pages = rememberCustomPages(container)
    val page = pages.firstOrNull { it.id == pageId }
    val vm = viewModel(key = "custom-$pageId") { RowsViewModel(PageKeys.custom(pageId), { emptyList() }, container.displaySettings, container.server, container.serverChanges, cache = container.dataCache) }
    val state by vm.state.collectAsStateWithLifecycle()
    val overrides by vm.overrides.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(editNow) }
    var renaming by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val user = container.server.userId
    fun save(list: List<CustomPage>) {
        user ?: return
        scope.launch { container.displaySettings.saveCustomPages(user, list) }
    }

    if (editing) PageEditor(page?.title.orEmpty(), vm, container.server, libraryId = null, onDone = { editing = false })
    // Laid out like Home: its name above its rows (or top right on full art); its rows, look and
    // layout are changed by holding OK on a row (Customize), its name and place in Settings → Display → Pages.
    val title: @Composable () -> Unit = {
        Text(page?.title.orEmpty(), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = PagePadding, top = 24.dp, end = PagePadding))
    }
    val header: @Composable () -> Unit = {
        Row(Modifier.padding(start = PagePadding, top = 24.dp, end = PagePadding), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(page?.title.orEmpty(), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(end = 16.dp))
            Button(onClick = { editing = true }) { Text(stringResource(R.string.pages_edit_rows)) }
            OutlinedButton(onClick = { renaming = true }) { Text(stringResource(R.string.pages_rename)) }
            OutlinedButton(onClick = { save(pages.map { if (it.id == pageId) it.copy(pinned = !it.pinned) else it }) }) {
                Text(if (page?.pinned == true) stringResource(R.string.pages_unpin_home) else stringResource(R.string.pages_pin_home))
            }
            // Pinned the same two ways as a playlist: to Home, and to the menu.
            if (inMenu != null) OutlinedButton(onClick = { setMenu(!inMenu) }) {
                Text(if (inMenu) stringResource(R.string.pages_remove_menu) else stringResource(R.string.pages_add_menu))
            }
            OutlinedButton(onClick = {
                user?.let { scope.launch { container.displaySettings.deleteCustomPage(it, pageId) } }
                onDeleted()
            }) { Text(stringResource(R.string.pages_delete_page)) }
        }
    }
    when (val s = state) {
        is RowsState.Loaded -> if (s.rows.isEmpty()) {
            Column(Modifier.fillMaxSize()) {
                header()
                Text(stringResource(R.string.pages_no_rows),
                    Modifier.padding(PagePadding), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.pages.LocalPageRows provides vm) {
                if (dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvArrangement.fullArt)
                    dev.raven.tv.ui.home.FullArtPage(s.rows, overrides, container.server, onOpen, onPlay, vm::save, onEditPage = { editing = true }, insets = insets)
                else RowsPage(s.rows, overrides, container.server, onOpen, onPlay, vm::save, header = title, onEditPage = { editing = true })
            }
        }
        is RowsState.Error -> Column { header(); Text(s.message, Modifier.padding(PagePadding), color = MaterialTheme.colorScheme.error) }
        RowsState.Loading -> Column { header(); dev.raven.tv.ui.components.RowsPlaceholder(top = 40.dp) }
    }
    if (renaming && page != null) NameDialog(stringResource(R.string.pages_rename_page), page.title, onDismiss = { renaming = false }) { name ->
        renaming = false
        save(pages.map { if (it.id == pageId) it.copy(title = name) else it })
    }
}

/** Settings pages over the display profile: Display (Customize, Easy mode, text size, the menu and this TV), While watching. */
enum class DisplayPage { LOOK, WATCHING }

internal typealias PrefToggle = Triple<String, (DisplayPrefs) -> Boolean, (DisplayPrefs, Boolean) -> DisplayPrefs>

/** What's shown's switches: each fact about a title, on or off (Customize → Information). */
@Composable
internal fun shownToggles(titlePages: Boolean = true): List<PrefToggle> = listOfNotNull(
    Triple(stringResource(R.string.pages_shown_community_rating), { p -> p.communityRating }, { p, v -> p.copy(communityRating = v) }),
    Triple(stringResource(R.string.pages_shown_critic_rating), { p -> p.criticRating }, { p, v -> p.copy(criticRating = v) }),
    Triple(stringResource(R.string.pages_shown_age_rating), { p -> p.officialRating }, { p, v -> p.copy(officialRating = v) }),
    Triple(stringResource(R.string.pages_shown_year), { p -> p.year }, { p, v -> p.copy(year = v) }),
    Triple(stringResource(R.string.pages_shown_runtime), { p -> p.runtime }, { p, v -> p.copy(runtime = v) }),
    Triple(stringResource(R.string.pages_shown_end_time), { p -> p.endTime }, { p, v -> p.copy(endTime = v) }),
    Triple(stringResource(R.string.pages_shown_genres), { p -> p.genres }, { p, v -> p.copy(genres = v) }),
    Triple(stringResource(R.string.pages_shown_overviews), { p -> p.overview }, { p, v -> p.copy(overview = v) }),
    if (!titlePages) null else Triple(stringResource(R.string.pages_shown_taglines), { p -> p.tagline }, { p, v -> p.copy(tagline = v) }),
    Triple(stringResource(R.string.pages_shown_quality_labels), { p -> p.qualityBadges }, { p, v -> p.copy(qualityBadges = v) }),
    Triple(stringResource(R.string.pages_shown_watched_ticks), { p -> p.watchedMarks }, { p, v -> p.copy(watchedMarks = v) }),
    Triple(stringResource(R.string.pages_shown_unwatched_counts), { p -> p.unwatchedCounts }, { p, v -> p.copy(unwatchedCounts = v) }),
    Triple(stringResource(R.string.pages_shown_logos), { p -> p.logos }, { p, v -> p.copy(logos = v) }),
    if (!titlePages) null else Triple(stringResource(R.string.pages_shown_cast), { p -> p.cast }, { p, v -> p.copy(cast = v) }),
    if (!titlePages) null else Triple(stringResource(R.string.pages_shown_similar), { p -> p.similar }, { p, v -> p.copy(similar = v) }),
)

/** Display settings, in this TV's display profile and synced for the user; [page] picks which. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DisplaySettingsScreen(container: AppContainer, page: DisplayPage = DisplayPage.LOOK, onMenuStops: () -> Unit = {}, onCustomize: () -> Unit = {}, onProfile: () -> Unit = {}, onPrerolls: () -> Unit = {}) {
    val prefs = LocalDisplayPrefs.current
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    val user = container.server.userId
    val profileName by remember(user) { user?.let { container.displaySettings.activeProfileName(it) } ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsState(null)
    fun update(change: (DisplayPrefs) -> DisplayPrefs) {
        container.changePrefs(change)
    }
    @Composable
    fun Toggle(label: String, detail: String?, on: Boolean, modifier: Modifier = Modifier, flip: () -> Unit) = ListItem(
        selected = false,
        onClick = flip,
        headlineContent = { Text(label) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
        modifier = modifier,
    )
    @Composable
    fun Heading(title: String, scope: dev.raven.core.settings.SettingScope? = null) = Column(Modifier.padding(top = 20.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        scope?.let { dev.raven.tv.ui.settings.ScopeTag(it, profileName) }
    }
    var suggestEasyStyle by remember { mutableStateOf(false) }
    if (suggestEasyStyle) EasyStyleSuggestion { take -> suggestEasyStyle = false; update { dev.raven.core.pages.StyleSuggestion.answer(it, take) } }
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val list: @Composable (Modifier) -> Unit = { modifier -> LazyColumn(modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(PagePadding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (page) {
            DisplayPage.LOOK -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.pages_display), style = MaterialTheme.typography.displaySmall)
                        dev.raven.tv.ui.settings.ScopeTag(dev.raven.core.settings.SettingScope.PROFILE, profileName)
                    }
                }
                // How everything looks is chosen on a page, with the page beside the choices.
                item(key = "customize") {
                    ListItem(
                        selected = false,
                        onClick = onCustomize,
                        headlineContent = { Text(stringResource(R.string.customize_panel_title)) },
                        supportingContent = { Text(stringResource(R.string.pages_customize_detail)) },
                        trailingContent = { Text("›", color = dev.raven.tv.ui.theme.accentText()) },
                        modifier = Modifier.focusRequester(first).onFocusChanged { if (it.isFocused) scope.launch { scroll.animateScrollToItem(0) } },
                    )
                }
                item {
                    Toggle(stringResource(R.string.pages_easy_mode), stringResource(R.string.pages_easy_mode_detail), prefs.easyMode) {
                        val after = prefs.withEasyMode(!prefs.easyMode)
                        if (dev.raven.core.pages.StyleSuggestion.due(prefs, after)) suggestEasyStyle = true
                        update { it.withEasyMode(!it.easyMode) }
                    }
                }
                item(key = "textsize") {
                    ListItem(
                        selected = false,
                        onClick = { update { it.copy(textSize = it.textShown.next()) } },
                        headlineContent = { Text(stringResource(R.string.pages_text_size)) },
                        trailingContent = { Text("${prefs.textShown.label.text()}  ›", color = dev.raven.tv.ui.theme.accentText()) },
                    )
                }
                // The menu: its kind, side, fading, sections, black, and its stops (only here: Customize links to this page).
                item { Heading(stringResource(R.string.pages_main_menu)) }
                menuSettingItems(prefs, ::update, onMenuStops)
                item { Heading(stringResource(R.string.pages_heading_this_tv)) }
                item(key = "ambient") {
                    ListItem(
                        selected = false,
                        onClick = { update { it.copy(tvAmbientMinutes = dev.raven.core.ambient.Ambient.CHOICES.let { c -> c[(c.indexOf(it.tvAmbientMinutes) + 1) % c.size] }) } },
                        headlineContent = { Text(stringResource(R.string.pages_screensaver)) },
                        trailingContent = { Text("${if (prefs.tvAmbientMinutes == 0) stringResource(R.string.pages_off) else stringResource(R.string.pages_minutes, prefs.tvAmbientMinutes)}  ›", color = dev.raven.tv.ui.theme.accentText()) },
                    )
                }
                item(key = "keyboard") {
                    val system = dev.raven.tv.ui.keyboard.LocalSystemKeyboard.current
                    ListItem(
                        selected = false,
                        onClick = { scope.launch { container.playbackSettings.update { it.copy(systemKeyboard = !system) } } },
                        headlineContent = { Text(stringResource(R.string.pages_keyboard)) },
                        supportingContent = { Text(stringResource(R.string.pages_keyboard_detail)) },
                        trailingContent = { Text("${stringResource(if (system) R.string.pages_keyboard_system else R.string.pages_keyboard_raven)}  ›", color = dev.raven.tv.ui.theme.accentText()) },
                    )
                }
                item(key = "profile") {
                    ListItem(
                        selected = false,
                        onClick = onProfile,
                        headlineContent = { Text(stringResource(R.string.settings_hub_display_profile)) },
                        trailingContent = { Text("${profileName.orEmpty()}  ›", color = dev.raven.tv.ui.theme.accentText()) },
                    )
                }
            }
            DisplayPage.WATCHING -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.pages_while_watching), style = MaterialTheme.typography.displaySmall)
                    }
                }
                item { Heading(stringResource(R.string.pages_heading_profile), dev.raven.core.settings.SettingScope.PROFILE) }
                item {
                    ListItem(
                        selected = false, onClick = onPrerolls,
                        headlineContent = { Text(stringResource(R.string.pages_prerolls)) },
                        supportingContent = { Text(if (prefs.prerolls.on) stringResource(R.string.pages_on) else stringResource(R.string.pages_off)) },
                        trailingContent = { Text("›", color = dev.raven.tv.ui.theme.accentText()) },
                        modifier = Modifier.focusRequester(first),
                    )
                }
                item {
                    Toggle(stringResource(R.string.pages_credit_scenes), null, prefs.creditScenes) {
                        update { it.copy(creditScenes = !it.creditScenes) }
                    }
                }
                item(key = "recaps") {
                    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.pages_recap_shows), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            dev.raven.core.recap.RECAP_CHOICES.forEach { (days, label) ->
                                FilterChip(selected = prefs.recapAfterDays == days, onClick = { update { it.copy(recapAfterDays = days) } }) { Text(label) }
                            }
                        }
                        Text(stringResource(R.string.pages_recap_playlists), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            dev.raven.core.recap.RECAP_CHOICES.forEach { (days, label) ->
                                FilterChip(selected = prefs.playlistRecapAfterDays == days, onClick = { update { it.copy(playlistRecapAfterDays = days) } }) { Text(label) }
                            }
                        }
                    }
                }
                item { Toggle(stringResource(R.string.pages_audio_description), null, prefs.describedAudio) { update { it.copy(describedAudio = !it.describedAudio) } } }
                item { Toggle(stringResource(R.string.pages_theme_music), null, prefs.themeMusic ?: true) { update { it.copy(themeMusic = !(it.themeMusic ?: true)) } } }
                item { Toggle(stringResource(R.string.pages_theme_videos), stringResource(R.string.pages_theme_videos_detail), prefs.themeVideos) { update { it.copy(themeVideos = !it.themeVideos) } } }
                item(key = "backdrop-test") {
                    var testing by remember { mutableStateOf(false) }
                    ListItem(
                        selected = false, onClick = { testing = true },
                        headlineContent = { Text(stringResource(R.string.pages_backdrop_test)) },
                        supportingContent = { Text(stringResource(R.string.pages_backdrop_test_detail)) },
                        trailingContent = { Text("›", color = dev.raven.tv.ui.theme.accentText()) },
                    )
                    if (testing) dev.raven.tv.ui.effects.BackdropTest(onDismiss = { testing = false })
                }
                item {
                    val details = dev.raven.core.pages.PageKeys.DETAILS
                    Toggle(stringResource(R.string.pages_title_themes), stringResource(R.string.pages_title_themes_detail), dev.raven.core.themes.TitleThemes.on(prefs, details)) {
                        update { dev.raven.core.themes.TitleThemes.set(it, details, !dev.raven.core.themes.TitleThemes.on(it, details)) }
                    }
                }
                item {
                    val playlists = dev.raven.core.pages.PageKeys.PLAYLISTS
                    Toggle(stringResource(R.string.pages_title_themes_playlists), stringResource(R.string.pages_title_themes_playlists_detail), dev.raven.core.themes.TitleThemes.on(prefs, playlists)) {
                        update { dev.raven.core.themes.TitleThemes.set(it, playlists, !dev.raven.core.themes.TitleThemes.on(it, playlists)) }
                    }
                }
                item {
                    val collections = dev.raven.core.pages.PageKeys.COLLECTIONS
                    Toggle(stringResource(R.string.pages_title_themes_collections), stringResource(R.string.pages_title_themes_collections_detail), dev.raven.core.themes.TitleThemes.on(prefs, collections)) {
                        update { dev.raven.core.themes.TitleThemes.set(it, collections, !dev.raven.core.themes.TitleThemes.on(it, collections)) }
                    }
                }
                item {
                    val home = dev.raven.core.pages.PageKeys.HOME
                    Toggle(stringResource(R.string.pages_title_themes_home), stringResource(R.string.pages_title_themes_home_detail), dev.raven.core.themes.TitleThemes.on(prefs, home)) {
                        update { dev.raven.core.themes.TitleThemes.set(it, home, !dev.raven.core.themes.TitleThemes.on(it, home)) }
                    }
                }
                // The group's conversation in the player (it was in What's shown).
                item { Toggle(stringResource(R.string.pages_group_chat), stringResource(R.string.pages_group_chat_detail), prefs.chatOn) { update { it.copy(chatOn = !it.chatOn) } } }
                item { Heading(stringResource(R.string.pages_heading_everywhere), dev.raven.core.settings.SettingScope.EVERYWHERE) }
                item { Toggle(stringResource(R.string.pages_hide_spoilers), null, prefs.hideSpoilers) { update { it.copy(hideSpoilers = !it.hideSpoilers) } } }
                item { Heading(stringResource(R.string.pages_heading_this_tv), dev.raven.core.settings.SettingScope.DEVICE) }
                item { StillWatchingToggle(container) }
                item { PictureInPictureToggle(container) }
                item { Heading(stringResource(R.string.pages_heading_account), dev.raven.core.settings.SettingScope.EVERYWHERE) }
                item { MissingEpisodesToggle(container) }
            }
        }
    } }
    if (page == DisplayPage.LOOK) Row(Modifier.fillMaxSize()) {
        list(Modifier.weight(1f))
        // How everything looks now, and what Customize does. Read out from its words: the picture has none.
        Column(Modifier.width(400.dp).padding(end = PagePadding, top = 128.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            dev.raven.showviews.look.StylePreview(prefs, prefs.appTheme, Modifier.fillMaxWidth())
            Text(styleNow(container, prefs), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
            Text(stringResource(R.string.pages_customize_where), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else list(Modifier)
    // The page opens on its first line (Customize on Display), asked again until the list has laid it out.
    LaunchedEffect(page) {
        repeat(30) {
            if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { }
        }
    }
}

/** "Still watching?" is a playback setting: this TV only. */
@Composable
private fun StillWatchingToggle(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val settings by container.playbackSettings.settings.collectAsState(dev.raven.core.playback.PlaybackSettings())
    ListItem(
        selected = false,
        onClick = { scope.launch { container.playbackSettings.update { it.copy(askStillWatching = !it.askStillWatching) } } },
        headlineContent = { Text(stringResource(R.string.pages_still_watching)) },
        trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = settings.askStillWatching, onCheckedChange = null) },
    )
}

/** Home while a video plays keeps it in a corner window: a playback setting, this TV only. */
@Composable
private fun PictureInPictureToggle(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val settings by container.playbackSettings.settings.collectAsState(dev.raven.core.playback.PlaybackSettings())
    ListItem(
        selected = false,
        onClick = { scope.launch { container.playbackSettings.update { it.copy(pictureInPicture = !it.pictureInPicture) } } },
        headlineContent = { Text(stringResource(R.string.pages_pip)) },
        trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = settings.pictureInPicture, onCheckedChange = null) },
    )
}

/** Season lists include episodes you don't have (marked Missing, or with their air date): your server account's setting. */
@Composable
private fun MissingEpisodesToggle(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { on = runCatching { container.server.showsMissingEpisodes() }.getOrNull() }
    ListItem(
        selected = false,
        onClick = {
            val next = !(on ?: return@ListItem)
            on = next
            scope.launch { if (runCatching { container.server.setShowMissingEpisodes(next) }.isFailure) on = !next }
        },
        headlineContent = { Text(stringResource(R.string.pages_missing_episodes)) },
        trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = on == true, onCheckedChange = null) },
    )
}

/** The menu's kind as Settings → Display names it (the rail's side is a line of its own). */
@Composable
internal fun menuKindName(style: TvMenuStyle): String = when (style) {
    TvMenuStyle.OVERLAY -> stringResource(R.string.pages_menu_overlay)
    TvMenuStyle.LEFT, TvMenuStyle.RIGHT -> stringResource(R.string.pages_menu_rail)
    TvMenuStyle.TOP, TvMenuStyle.FADE -> stringResource(R.string.pages_menu_top)
    TvMenuStyle.RADIAL -> stringResource(R.string.pages_menu_dial)
}

/**
 * The main menu's settings: its kind (overlay, side rail, top bar, dial), the rail's side, fading in,
 * every library's sections, a black menu, and Menu stops ([onMenuStops]). Shown in Settings → Display.
 */
internal fun androidx.compose.foundation.lazy.LazyListScope.menuSettingItems(
    prefs: DisplayPrefs, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit, onMenuStops: () -> Unit, first: FocusRequester? = null,
) {
        // Four kinds of menu: the overlay (default), the side rail, the top bar and the dial.
        // "Fade in" is a switch below (the old FADE style reads as the top bar with it on).
        val now = if (prefs.tvMenu == TvMenuStyle.FADE) TvMenuStyle.TOP else prefs.tvMenu
        item {
            val kinds = listOf(TvMenuStyle.OVERLAY, TvMenuStyle.LEFT, TvMenuStyle.TOP, TvMenuStyle.RADIAL)
            val kind = if (now == TvMenuStyle.RIGHT) TvMenuStyle.LEFT else now
            ListItem(
                selected = false,
                onClick = {
                    update {
                        val next = kinds[(kinds.indexOf(kind) + 1) % kinds.size]
                        it.copy(tvMenu = next, tvMenuAutoHide = it.tvMenuAutoHide || it.tvMenu == TvMenuStyle.FADE)
                    }
                },
                headlineContent = { Text(stringResource(R.string.pages_menu)) },
                modifier = first?.let { Modifier.focusRequester(it) } ?: Modifier,
                trailingContent = { Text("${menuKindName(kind)}  ›", color = dev.raven.tv.ui.theme.accentText()) },
            )
        }
        if (now.rail) item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvMenu = if (it.tvMenu == TvMenuStyle.RIGHT) TvMenuStyle.LEFT else TvMenuStyle.RIGHT) } },
                headlineContent = { Text(stringResource(R.string.pages_rail_side)) },
                trailingContent = { Text("${if (now == TvMenuStyle.RIGHT) stringResource(R.string.pages_right) else stringResource(R.string.pages_left)}  ›", color = dev.raven.tv.ui.theme.accentText()) },
            )
        }
        // The rail kept in view as a column of icons beside the page (◀ or ▶ still opens it whole).
        if (now.rail) item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvRailStays = !it.tvRailStays) } },
                headlineContent = { Text(stringResource(R.string.pages_rail_stays)) },
                supportingContent = { Text(stringResource(R.string.pages_rail_stays_detail)) },
                trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = prefs.tvRailStays, onCheckedChange = null) },
            )
        }
        // The overlay and the rail are hidden until called already; the dial only opens when asked.
        if (now == TvMenuStyle.TOP) item {
            val on = prefs.tvMenuAutoHide || prefs.tvMenu == TvMenuStyle.FADE
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvMenu = TvMenuStyle.TOP, tvMenuAutoHide = !on) } },
                headlineContent = { Text(stringResource(R.string.pages_fade_in)) },
                trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
            )
        }
        // The pop-up shows the sections of whichever page is in focus anyway, and the bar shows none
        // (the page's own switcher has them); the rail and dial show the open page's, or every page's
        // with this. Not in easy mode.
        if ((now.rail || now == TvMenuStyle.RADIAL) && !prefs.easyMode) item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvMenuShowAllSections = !it.tvMenuShowAllSections) } },
                headlineContent = { Text(stringResource(R.string.pages_all_sections)) },
                supportingContent = { Text(if (prefs.tvMenuShowAllSections) stringResource(R.string.pages_all_sections_on) else stringResource(R.string.pages_all_sections_off)) },
                trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = prefs.tvMenuShowAllSections, onCheckedChange = null) },
            )
        }
        item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvMenuBlack = !it.tvMenuBlack) } },
                headlineContent = { Text(stringResource(R.string.pages_black_menu)) },
                trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = prefs.tvMenuBlack, onCheckedChange = null) },
            )
        }
        item {
            ListItem(
                selected = false,
                onClick = onMenuStops,
                headlineContent = { Text(stringResource(R.string.pages_menu_stops)) },
                trailingContent = { Text("›", color = dev.raven.tv.ui.theme.accentText()) },
            )
        }
}
