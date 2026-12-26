package dev.nitrate.tv.ui.pages

import dev.nitrate.android.words.text
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import dev.nitrate.core.pages.TvMenuStyle
import dev.nitrate.core.pages.applyEverywhere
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.Card
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.viewmodel.RowsState
import dev.nitrate.android.viewmodel.RowsViewModel
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.AccentMode
import dev.nitrate.core.pages.CardTitles
import dev.nitrate.core.pages.CustomPage
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.rows.PageEditor
import dev.nitrate.tv.ui.rows.RowsPage
import dev.nitrate.tv.ui.rows.newId
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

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
            items(pages.size, key = { pages[it].id }) { i -> val page = pages[i]; PageTile(page.title, if (page.pinned) stringResource(R.string.pages_home_section) else null, dev.nitrate.tv.ui.home.NavIcons.pages) { onOpen(page.id, false) } }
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
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss, width = 480) {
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
    insets: dev.nitrate.tv.ui.home.MenuInsets = dev.nitrate.tv.ui.home.MenuInsets(),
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
            androidx.compose.runtime.CompositionLocalProvider(dev.nitrate.tv.ui.pages.LocalPageRows provides vm) {
                if (dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.tvArrangement.fullArt)
                    dev.nitrate.tv.ui.home.FullArtPage(s.rows, overrides, container.server, onOpen, onPlay, vm::save, onEditPage = { editing = true }, insets = insets)
                else RowsPage(s.rows, overrides, container.server, onOpen, onPlay, vm::save, header = title, onEditPage = { editing = true })
            }
        }
        is RowsState.Error -> Column { header(); Text(s.message, Modifier.padding(PagePadding), color = MaterialTheme.colorScheme.error) }
        RowsState.Loading -> Column { header(); dev.nitrate.tv.ui.components.RowsPlaceholder(top = 40.dp) }
    }
    if (renaming && page != null) NameDialog(stringResource(R.string.pages_rename_page), page.title, onDismiss = { renaming = false }) { name ->
        renaming = false
        save(pages.map { if (it.id == pageId) it.copy(title = name) else it })
    }
}

/** Settings pages over the display profile: Display (how things look), While watching, What's shown. */
enum class DisplayPage { LOOK, WATCHING, SHOWN, DETAILS }

private typealias PrefToggle = Triple<String, (DisplayPrefs) -> Boolean, (DisplayPrefs, Boolean) -> DisplayPrefs>

/** Display settings, in this TV's display profile and synced for the user; [page] picks which. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DisplaySettingsScreen(container: AppContainer, page: DisplayPage = DisplayPage.LOOK, onMenuStops: () -> Unit = {}, onShown: () -> Unit = {}, onDetails: () -> Unit = {}, onEffects: () -> Unit = {}, onPrerolls: () -> Unit = {}) {
    val prefs = LocalDisplayPrefs.current
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    val user = container.server.userId
    val profileName by remember(user) { user?.let { container.displaySettings.activeProfileName(it) } ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsState(null)
    fun update(change: (DisplayPrefs) -> DisplayPrefs) {
        container.changePrefs(change)
    }
    val shown: List<PrefToggle> = listOf(
        Triple(stringResource(R.string.pages_shown_community_rating), { p -> p.communityRating }, { p, v -> p.copy(communityRating = v) }),
        Triple(stringResource(R.string.pages_shown_critic_rating), { p -> p.criticRating }, { p, v -> p.copy(criticRating = v) }),
        Triple(stringResource(R.string.pages_shown_age_rating), { p -> p.officialRating }, { p, v -> p.copy(officialRating = v) }),
        Triple(stringResource(R.string.pages_shown_year), { p -> p.year }, { p, v -> p.copy(year = v) }),
        Triple(stringResource(R.string.pages_shown_runtime), { p -> p.runtime }, { p, v -> p.copy(runtime = v) }),
        Triple(stringResource(R.string.pages_shown_end_time), { p -> p.endTime }, { p, v -> p.copy(endTime = v) }),
        Triple(stringResource(R.string.pages_shown_genres), { p -> p.genres }, { p, v -> p.copy(genres = v) }),
        Triple(stringResource(R.string.pages_shown_overviews), { p -> p.overview }, { p, v -> p.copy(overview = v) }),
        Triple(stringResource(R.string.pages_shown_taglines), { p -> p.tagline }, { p, v -> p.copy(tagline = v) }),
        Triple(stringResource(R.string.pages_shown_quality_labels), { p -> p.qualityBadges }, { p, v -> p.copy(qualityBadges = v) }),
        Triple(stringResource(R.string.pages_shown_watched_ticks), { p -> p.watchedMarks }, { p, v -> p.copy(watchedMarks = v) }),
        Triple(stringResource(R.string.pages_shown_unwatched_counts), { p -> p.unwatchedCounts }, { p, v -> p.copy(unwatchedCounts = v) }),
        Triple(stringResource(R.string.pages_shown_logos), { p -> p.logos }, { p, v -> p.copy(logos = v) }),
        Triple(stringResource(R.string.pages_shown_cast), { p -> p.cast }, { p, v -> p.copy(cast = v) }),
        Triple(stringResource(R.string.pages_shown_similar), { p -> p.similar }, { p, v -> p.copy(similar = v) }),
    )
    @Composable
    fun Toggle(label: String, detail: String?, on: Boolean, modifier: Modifier = Modifier, flip: () -> Unit) = ListItem(
        selected = false,
        onClick = flip,
        headlineContent = { Text(label) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
        modifier = modifier,
    )
    @Composable
    fun Heading(title: String, scope: dev.nitrate.core.settings.SettingScope? = null) = Column(Modifier.padding(top = 20.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        scope?.let { dev.nitrate.tv.ui.settings.ScopeTag(it, profileName) }
    }
    // Choosing a style takes the screen (its preview needs the room); Back returns here unchanged.
    val libraryViews by remember(user) { user?.let { container.displaySettings.libraryViews(it) } ?: kotlinx.coroutines.flow.flowOf(emptyMap()) }.collectAsState(emptyMap())
    var askEverywhere by remember { mutableStateOf<Pair<dev.nitrate.core.pages.AppStyle, List<dev.nitrate.core.pages.StyleChange>>?>(null) }
    var pickingStyle by remember { mutableStateOf(false) }
    var suggestEasyStyle by remember { mutableStateOf(false) }
    if (pickingStyle) {
        StylePicker(prefs.style, prefs.appTheme, onPick = { s ->
            update { dev.nitrate.core.pages.Styles.pick(it, s) }
            // Pages and libraries set up on their own don't follow: offered, never done unasked.
            val own = dev.nitrate.core.pages.Styles.state(dev.nitrate.core.pages.Styles.pick(prefs, s), tv = true, libraryViews).changes
            if (own.isNotEmpty()) askEverywhere = s to own
        }, onClose = { pickingStyle = false })
        return
    }
    askEverywhere?.let { (style, own) ->
        StyleEverywhere(container, style, own) { everywhere ->
            askEverywhere = null
            if (everywhere) { update { dev.nitrate.core.pages.Styles.reset(it) }; container.useLibraryView(own.libraries(), style) }
        }
    }
    if (suggestEasyStyle) EasyStyleSuggestion { take -> suggestEasyStyle = false; update { dev.nitrate.core.pages.StyleSuggestion.answer(it, take) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(PagePadding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (page) {
            DisplayPage.LOOK -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.pages_display), style = MaterialTheme.typography.displaySmall)
                        dev.nitrate.tv.ui.settings.ScopeTag(dev.nitrate.core.settings.SettingScope.PROFILE, profileName)
                    }
                }
                // The style first: one choice for the whole look, what's changed since listed under it.
                item(key = "style") { StyleLine(prefs, libraryViews, Modifier.focusRequester(first)) { pickingStyle = true } }
                styleChanges(prefs, libraryViews, container, ::update)
                item {
                    Toggle(stringResource(R.string.pages_easy_mode), stringResource(R.string.pages_easy_mode_detail), prefs.easyMode) {
                        val after = prefs.withEasyMode(!prefs.easyMode)
                        if (dev.nitrate.core.pages.StyleSuggestion.due(prefs, after)) suggestEasyStyle = true
                        update { it.withEasyMode(!it.easyMode) }
                    }
                }
                item(key = "theme") {
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.pages_theme), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.pages_theme_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // Ten themes wrap onto two lines on the TV's 960 dp.
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            dev.nitrate.core.look.AppTheme.entries.forEach { t ->
                                FilterChip(selected = prefs.appTheme == t, onClick = { update { it.copy(appTheme = t) } }) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        dev.nitrate.tv.ui.theme.ThemeSwatch(t)
                                        Text(stringResource(dev.nitrate.tv.ui.theme.themeName(t)), Modifier.padding(start = 8.dp))
                                    }
                                }
                            }
                        }
                    }
                }
        item {
            // Every page's layout; a page can have its own (Customize → Layout, or Pages below).
            Column(Modifier.padding(top = 14.dp, bottom = 2.dp)) {
                Text(stringResource(R.string.pages_default_layout), style = MaterialTheme.typography.titleMedium)
            }
        }
        item {
            // A named look for the Default Layout (the pages using it change, pages with their own keep
            // it); the choices below fine-tune it.
            val look = dev.nitrate.core.pages.PageLooks.defaults(prefs, dev.nitrate.core.pages.PageKeys.HOME)
            var picking by remember { mutableStateOf(false) }
            ListItem(
                selected = false,
                onClick = { picking = true },
                headlineContent = { Text(stringResource(R.string.pages_look)) },
                trailingContent = { Text("${layoutName(rememberSavedLayouts(container), look)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
            if (picking) LayoutPicker(container, look, onPick = { picked -> update { dev.nitrate.core.pages.PageLooks.applyEverywhere(it, picked) } }) { picking = false }
        }
        item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvArrangement = it.tvArrangement.next()) } },
                headlineContent = { Text(stringResource(R.string.pages_arrangement)) },
                trailingContent = { Text("${prefs.tvArrangement.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvCaptionCorner = dev.nitrate.core.pages.CaptionCorner.entries[(it.tvCaptionCorner.ordinal + 1) % dev.nitrate.core.pages.CaptionCorner.entries.size]) } },
                headlineContent = { Text(stringResource(R.string.pages_caption_corner)) },
                trailingContent = { Text("${prefs.tvCaptionCorner.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvCaptionSize = dev.nitrate.core.pages.CaptionSize.entries[(it.tvCaptionSize.ordinal + 1) % dev.nitrate.core.pages.CaptionSize.entries.size]) } },
                headlineContent = { Text(stringResource(R.string.pages_caption_size)) },
                trailingContent = { Text("${prefs.tvCaptionSize.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        if (prefs.tvArrangement != dev.nitrate.core.pages.PageArrangement.FULL_ART) {
            item {
                ListItem(
                    selected = false,
                    onClick = { update { it.copy(tvFocusStyle = dev.nitrate.core.pages.FocusStyle.entries[(it.tvFocusStyle.ordinal + 1) % dev.nitrate.core.pages.FocusStyle.entries.size]) } },
                    headlineContent = { Text(stringResource(R.string.pages_focus_style)) },
                    trailingContent = { Text("${prefs.tvFocusStyle.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = { update { it.copy(tvCardCorners = dev.nitrate.core.pages.CardCorners.entries[(it.tvCardCorners.ordinal + 1) % dev.nitrate.core.pages.CardCorners.entries.size]) } },
                    headlineContent = { Text(stringResource(R.string.pages_card_corners)) },
                    trailingContent = { Text("${prefs.tvCardCorners.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = { update { it.copy(tvCardSpacing = dev.nitrate.core.pages.CardSpacing.entries[(it.tvCardSpacing.ordinal + 1) % dev.nitrate.core.pages.CardSpacing.entries.size]) } },
                    headlineContent = { Text(stringResource(R.string.pages_card_spacing)) },
                    trailingContent = { Text("${prefs.tvCardSpacing.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                )
            }
        }
        item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvRowMarker = !it.tvRowMarker) } },
                headlineContent = { Text(stringResource(R.string.pages_row_marker)) },
                supportingContent = { Text("3 / 9") },
                trailingContent = { Text("${if (prefs.tvRowMarker) stringResource(R.string.pages_on) else stringResource(R.string.pages_off)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvClock = !it.tvClock) } },
                headlineContent = { Text(stringResource(R.string.pages_clock)) },
                trailingContent = { Text("${if (prefs.tvClock) stringResource(R.string.pages_on) else stringResource(R.string.pages_off)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvCaptionBox = !it.tvCaptionBox) } },
                headlineContent = { Text(stringResource(R.string.pages_caption_box)) },
                trailingContent = { Text("${if (prefs.tvCaptionBox) stringResource(R.string.pages_on) else stringResource(R.string.pages_off)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        if (prefs.tvArrangement == dev.nitrate.core.pages.PageArrangement.FULL_ART) {
            item {
                ListItem(
                    selected = false,
                    onClick = { update { it.copy(tvUpDownAlong = !it.tvUpDownAlong) } },
                    headlineContent = { Text(stringResource(R.string.pages_updown)) },
                    trailingContent = { Text("${if (prefs.tvUpDownAlong) stringResource(R.string.pages_updown_along) else stringResource(R.string.pages_updown_between)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                )
            }
        }
        if (prefs.tvArrangement.oneAtATime) {
            item {
                ListItem(
                    selected = false,
                    onClick = { update { it.copy(tvRowPlace = dev.nitrate.core.pages.RowPlace.entries[(it.tvRowPlace.ordinal + 1) % dev.nitrate.core.pages.RowPlace.entries.size]) } },
                    headlineContent = { Text(stringResource(R.string.pages_row_position)) },
                    trailingContent = { Text("${prefs.tvRowPlace.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = { update { it.copy(tvRowExtent = dev.nitrate.core.pages.RowExtent.entries[(it.tvRowExtent.ordinal + 1) % dev.nitrate.core.pages.RowExtent.entries.size]) } },
                    headlineContent = { Text(stringResource(R.string.pages_row_length)) },
                    trailingContent = { Text("${prefs.tvRowExtent.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                )
            }
        }
        item {
            val places = dev.nitrate.core.pages.LetterBarPlace.entries
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvLetterBar = places[(it.tvLetterBar.ordinal + 1) % places.size]) } },
                headlineContent = { Text(stringResource(R.string.pages_letter_bar)) },
                trailingContent = { Text("${prefs.tvLetterBar.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        item {
            // Every page's rows: how many titles each loads at first (`rows/RowTitles`).
            val titles = dev.nitrate.core.rows.RowTitles.of(prefs.rowTitles)
            ListItem(
                selected = false,
                onClick = { update { it.copy(rowTitles = dev.nitrate.core.rows.RowTitles.next(titles)) } },
                headlineContent = { Text(stringResource(R.string.pages_row_titles)) },
                supportingContent = { Text(stringResource(R.string.pages_row_titles_detail)) },
                trailingContent = { Text("$titles  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        item {
            // A library's full list: posters first, or details and artwork.
            val on = prefs.tvGridDetails
            val chosen = if (on) stringResource(R.string.customize_panel_layout_details) else stringResource(R.string.customize_panel_layout_posters)
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvGridDetails = !it.tvGridDetails) } },
                headlineContent = { Text(stringResource(R.string.pages_grid_details)) },
                supportingContent = { Text(if (on) stringResource(R.string.pages_grid_details_on) else stringResource(R.string.pages_grid_details_off)) },
                trailingContent = { Text("$chosen  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                modifier = Modifier.semantics { stateDescription = chosen },
            )
        }
        // The menu: its kind, side, fading, sections, black, and its stops (only here: Customize links to this page).
        item {
            Column(Modifier.padding(top = 14.dp, bottom = 2.dp)) {
                Text(stringResource(R.string.pages_main_menu), style = MaterialTheme.typography.titleMedium)
            }
        }
        menuSettingItems(prefs, ::update, onMenuStops)
        item {
            Column(Modifier.padding(top = 14.dp, bottom = 2.dp)) {
                Text(stringResource(R.string.pages_pages_cards), style = MaterialTheme.typography.titleMedium)
            }
        }
        // A page is customized on the page itself (its theme, background, layout and rows): said here, for whoever looks for it.
        item {
            Text(
                stringResource(R.string.pages_customize_on_page), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        item {
            ListItem(
                selected = false,
                onClick = onEffects,
                headlineContent = { Text(stringResource(R.string.pages_effects)) },
                supportingContent = { Text(if (prefs.effects.on) stringResource(R.string.pages_on) else stringResource(R.string.pages_off)) },
                trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(cardTitles = CardTitles.entries[(it.cardTitles.ordinal + 1) % CardTitles.entries.size]) } },
                headlineContent = { Text(stringResource(R.string.pages_card_titles)) },
                trailingContent = { Text("${prefs.cardTitles.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        // A Home layout choice (it was in What's shown).
        item { Toggle(stringResource(R.string.pages_combine_rows), stringResource(R.string.pages_on_home), prefs.combineContinueNextUp) { update { it.copy(combineContinueNextUp = !it.combineContinueNextUp) } } }
        if (prefs.combineContinueNextUp) item { Toggle(stringResource(R.string.pages_in_progress_labels), stringResource(R.string.pages_in_progress_labels_detail), prefs.inProgressLabels) { update { it.copy(inProgressLabels = !it.inProgressLabels) } } }
                item(key = "accent") {
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.pages_accent), style = MaterialTheme.typography.titleMedium, )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AccentMode.entries.forEachIndexed { i, m ->
                        FilterChip(selected = prefs.accent == m, onClick = { update { it.copy(accent = m) } }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                m.argb?.let { Box(Modifier.width(12.dp).height(12.dp).background(Color(it), RoundedCornerShape(6.dp))) }
                                Text(m.label.text(), Modifier.padding(start = if (m.argb != null) 8.dp else 0.dp))
                            }
                        }
                    }
                }
                    }
                }
                item { Toggle(stringResource(R.string.pages_true_black), stringResource(R.string.pages_true_black_detail), prefs.trueBlack) { update { it.copy(trueBlack = !it.trueBlack) } } }
                item(key = "ambient") {
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.pages_screensaver), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            dev.nitrate.core.ambient.Ambient.CHOICES.forEach { m ->
                                FilterChip(selected = prefs.tvAmbientMinutes == m, onClick = { update { it.copy(tvAmbientMinutes = m) } }) { Text(if (m == 0) stringResource(R.string.pages_off) else stringResource(R.string.pages_minutes, m)) }
                            }
                        }
                    }
                }
                item(key = "shown") {
                    ListItem(
                        selected = false,
                        onClick = onShown,
                        headlineContent = { Text(stringResource(R.string.pages_whats_shown)) },
                        trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    )
                }
                item(key = "details") {
                    ListItem(
                        selected = false,
                        onClick = onDetails,
                        headlineContent = { Text(stringResource(R.string.pages_details_pages)) },
                        supportingContent = { Text(dev.nitrate.core.details.DetailsLook.matching(prefs.detailsStyle)?.label?.text() ?: stringResource(R.string.pages_your_own)) },
                        trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    )
                }
                item { Heading(stringResource(R.string.pages_heading_account), dev.nitrate.core.settings.SettingScope.EVERYWHERE) }
                item { MissingEpisodesToggle(container) }
            }
            DisplayPage.SHOWN -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.pages_whats_shown), style = MaterialTheme.typography.displaySmall)
                        dev.nitrate.tv.ui.settings.ScopeTag(dev.nitrate.core.settings.SettingScope.PROFILE, profileName)
                    }
                }
                itemsIndexed(shown, key = { _, t -> t.first }) { i, (label, get, set) ->
                    Toggle(label, null, get(prefs), if (i == 0) Modifier.focusRequester(first) else Modifier) { update { set(it, !get(it)) } }
                }
                item(key = "progress") {
                    // How far into something you are: a bar along the card, a small circle in its corner, or nothing.
                    ListItem(
                        selected = false,
                        onClick = { update { it.withProgress(dev.nitrate.core.pages.ProgressStyle.entries[(it.progress.ordinal + 1) % dev.nitrate.core.pages.ProgressStyle.entries.size]) } },
                        headlineContent = { Text(stringResource(R.string.pages_progress)) },
                        trailingContent = { Text("${prefs.progress.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    )
                }
                item {
                    // An episode's card: its show's poster (its own picture where the show has none), or its own picture.
                    ListItem(
                        selected = false,
                        onClick = { update { it.copy(episodePictures = dev.nitrate.core.pages.EpisodePictures.entries[(it.episodePictures.ordinal + 1) % dev.nitrate.core.pages.EpisodePictures.entries.size]) } },
                        headlineContent = { Text(stringResource(R.string.pages_episode_pictures)) },
                        supportingContent = { Text(stringResource(R.string.pages_episode_pictures_detail)) },
                        trailingContent = { Text("${prefs.episodePictures.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    )
                }
            }
            DisplayPage.DETAILS -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.pages_details_pages), style = MaterialTheme.typography.displaySmall)
                        dev.nitrate.tv.ui.settings.ScopeTag(dev.nitrate.core.settings.SettingScope.PROFILE, profileName)
                    }
                }
                // The look of a film's, show's and episode's page: the ready-made looks, then each part to mix
                // (any part changed reads "Your own"). Classic keeps the layouts below.
                item(key = "look-heading") { Heading(stringResource(R.string.pages_look)) }
                item(key = "looks") {
                    val style = prefs.detailsStyle
                    val matching = dev.nitrate.core.details.DetailsLook.matching(style)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            dev.nitrate.core.details.DetailsLook.entries.forEachIndexed { i, look ->
                                FilterChip(
                                    selected = matching == look,
                                    onClick = { update { it.copy(detailsStyle = look.style) } },
                                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                                ) { Text(look.label.text()) }
                            }
                        }
                        Text(
                            matching?.detail?.text() ?: stringResource(R.string.pages_your_own),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!prefs.detailsStyle.classic) {
                    item(key = "look-top") {
                        val tops = dev.nitrate.core.details.DetailsTop.entries.filter { it != dev.nitrate.core.details.DetailsTop.CLASSIC }
                        val top = prefs.detailsStyle.top
                        ListItem(
                            selected = false,
                            onClick = { update { it.copy(detailsStyle = it.detailsStyle.copy(top = tops[(tops.indexOf(top) + 1) % tops.size])) } },
                            headlineContent = { Text(stringResource(R.string.pages_look_top)) },
                            supportingContent = { Text(top.detail.text()) },
                            trailingContent = { Text("${top.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                        )
                    }
                    item(key = "look-title") {
                        val titles = dev.nitrate.core.details.DetailsTitleStyle.entries
                        val title = prefs.detailsStyle.title
                        ListItem(
                            selected = false,
                            onClick = { update { it.copy(detailsStyle = it.detailsStyle.copy(title = titles[(title.ordinal + 1) % titles.size])) } },
                            headlineContent = { Text(stringResource(R.string.pages_look_title)) },
                            supportingContent = { Text(title.detail.text()) },
                            trailingContent = { Text("${title.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                        )
                    }
                    item(key = "look-resume") {
                        val resumes = dev.nitrate.core.details.ResumeStyle.entries
                        val resume = prefs.detailsStyle.resume
                        ListItem(
                            selected = false,
                            onClick = { update { it.copy(detailsStyle = it.detailsStyle.copy(resume = resumes[(resume.ordinal + 1) % resumes.size])) } },
                            headlineContent = { Text(stringResource(R.string.pages_look_play)) },
                            supportingContent = { Text(resume.detail.text()) },
                            trailingContent = { Text("${resume.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                        )
                    }
                    dev.nitrate.core.details.DetailsTouch.entries.forEach { touch ->
                        item(key = "look-touch-${touch.name}") {
                            Toggle(touch.label.text(), touch.detail.text(), prefs.detailsStyle.has(touch)) {
                                update { it.copy(detailsStyle = it.detailsStyle.toggled(touch)) }
                            }
                        }
                    }
                }
                // Three ready-made sets of what the page shows, then each part on its own (spoilers still apply to all of them).
                item(key = "shown-heading") { Heading(stringResource(R.string.pages_details_shown)) }
                item(key = "presets") {
                    val matching = dev.nitrate.core.details.DetailsPreset.matching(prefs.detailsOff)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                        dev.nitrate.core.details.DetailsPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = matching == preset,
                                onClick = { update { it.copy(detailsOff = preset.off) } },
                            ) { Text(preset.label.text()) }
                        }
                    }
                }
                // The classic page's layout: standard, centred, or with the file's facts in a panel (any theme).
                if (prefs.detailsStyle.classic) item(key = "layout") {
                    val layouts = dev.nitrate.core.pages.DetailsLayout.entries
                    ListItem(
                        selected = false,
                        onClick = { update { it.copy(detailsLayout = layouts[(it.detailsLayout.ordinal + 1) % layouts.size]) } },
                        headlineContent = { Text(stringResource(R.string.pages_details_layout)) },
                        supportingContent = { Text(prefs.detailsLayout.detail.text()) },
                        trailingContent = { Text("${prefs.detailsLayout.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    )
                }
                // How a classic show's page and any season's page are arranged (any theme).
                if (prefs.detailsStyle.classic) item(key = "show-layout") {
                    val layouts = dev.nitrate.core.pages.ShowLayout.entries
                    ListItem(
                        selected = false,
                        onClick = { update { it.copy(showLayout = layouts[(it.showLayout.ordinal + 1) % layouts.size]) } },
                        headlineContent = { Text(stringResource(R.string.pages_show_layout)) },
                        supportingContent = { Text(prefs.showLayout.detail.text()) },
                        trailingContent = { Text("${prefs.showLayout.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    )
                }
                item(key = "season-layout") {
                    val layouts = dev.nitrate.core.pages.SeasonLayout.entries
                    ListItem(
                        selected = false,
                        onClick = { update { it.copy(seasonLayout = layouts[(it.seasonLayout.ordinal + 1) % layouts.size]) } },
                        headlineContent = { Text(stringResource(R.string.pages_season_layout)) },
                        supportingContent = { Text(prefs.seasonLayout.detail.text()) },
                        trailingContent = { Text("${prefs.seasonLayout.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    )
                }
                dev.nitrate.core.details.DetailsPageKind.entries.forEach { kind ->
                    val parts = dev.nitrate.core.details.DetailsPart.entries.filter { it.page == kind }
                    item(key = "heading-${kind.name}") { Heading(kind.label.text()) }
                    parts.forEach { part ->
                        item(key = "part-${part.name}") {
                            Toggle(part.label.text(), part.detail.text(), prefs.shows(part)) {
                                update { p -> p.copy(detailsOff = if (p.shows(part)) p.detailsOff + part else p.detailsOff - part) }
                            }
                        }
                    }
                }
            }
            DisplayPage.WATCHING -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.pages_while_watching), style = MaterialTheme.typography.displaySmall)
                    }
                }
                item { Heading(stringResource(R.string.pages_heading_profile), dev.nitrate.core.settings.SettingScope.PROFILE) }
                item {
                    ListItem(
                        selected = false, onClick = onPrerolls,
                        headlineContent = { Text(stringResource(R.string.pages_prerolls)) },
                        supportingContent = { Text(if (prefs.prerolls.on) stringResource(R.string.pages_on) else stringResource(R.string.pages_off)) },
                        trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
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
                            dev.nitrate.core.recap.RECAP_CHOICES.forEach { (days, label) ->
                                FilterChip(selected = prefs.recapAfterDays == days, onClick = { update { it.copy(recapAfterDays = days) } }) { Text(label) }
                            }
                        }
                        Text(stringResource(R.string.pages_recap_playlists), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            dev.nitrate.core.recap.RECAP_CHOICES.forEach { (days, label) ->
                                FilterChip(selected = prefs.playlistRecapAfterDays == days, onClick = { update { it.copy(playlistRecapAfterDays = days) } }) { Text(label) }
                            }
                        }
                    }
                }
                item(key = "hide-watched-playlists") {
                    Toggle(stringResource(R.string.pages_hide_watched_playlists), stringResource(R.string.pages_hide_watched_playlists_detail), prefs.hideWatchedInPlaylists) {
                        update { it.copy(hideWatchedInPlaylists = !it.hideWatchedInPlaylists) }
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
                        trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    )
                    if (testing) dev.nitrate.tv.ui.effects.BackdropTest(onDismiss = { testing = false })
                }
                item {
                    val details = dev.nitrate.core.pages.PageKeys.DETAILS
                    Toggle(stringResource(R.string.pages_title_themes), stringResource(R.string.pages_title_themes_detail), dev.nitrate.core.themes.TitleThemes.on(prefs, details)) {
                        update { dev.nitrate.core.themes.TitleThemes.set(it, details, !dev.nitrate.core.themes.TitleThemes.on(it, details)) }
                    }
                }
                item {
                    val playlists = dev.nitrate.core.pages.PageKeys.PLAYLISTS
                    Toggle(stringResource(R.string.pages_title_themes_playlists), stringResource(R.string.pages_title_themes_playlists_detail), dev.nitrate.core.themes.TitleThemes.on(prefs, playlists)) {
                        update { dev.nitrate.core.themes.TitleThemes.set(it, playlists, !dev.nitrate.core.themes.TitleThemes.on(it, playlists)) }
                    }
                }
                item {
                    val collections = dev.nitrate.core.pages.PageKeys.COLLECTIONS
                    Toggle(stringResource(R.string.pages_title_themes_collections), stringResource(R.string.pages_title_themes_collections_detail), dev.nitrate.core.themes.TitleThemes.on(prefs, collections)) {
                        update { dev.nitrate.core.themes.TitleThemes.set(it, collections, !dev.nitrate.core.themes.TitleThemes.on(it, collections)) }
                    }
                }
                item {
                    val home = dev.nitrate.core.pages.PageKeys.HOME
                    Toggle(stringResource(R.string.pages_title_themes_home), stringResource(R.string.pages_title_themes_home_detail), dev.nitrate.core.themes.TitleThemes.on(prefs, home)) {
                        update { dev.nitrate.core.themes.TitleThemes.set(it, home, !dev.nitrate.core.themes.TitleThemes.on(it, home)) }
                    }
                }
                // The group's conversation in the player (it was in What's shown).
                item { Toggle(stringResource(R.string.pages_group_chat), stringResource(R.string.pages_group_chat_detail), prefs.chatOn) { update { it.copy(chatOn = !it.chatOn) } } }
                item { Heading(stringResource(R.string.pages_heading_everywhere), dev.nitrate.core.settings.SettingScope.EVERYWHERE) }
                item { Toggle(stringResource(R.string.pages_hide_spoilers), null, prefs.hideSpoilers) { update { it.copy(hideSpoilers = !it.hideSpoilers) } } }
                item { Heading(stringResource(R.string.pages_heading_this_tv), dev.nitrate.core.settings.SettingScope.DEVICE) }
                item { StillWatchingToggle(container) }
                item { PictureInPictureToggle(container) }
            }
        }
    }
    // The page opens on its first line (the Style line on Display), asked again until the list has laid it out.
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
    val settings by container.playbackSettings.settings.collectAsState(dev.nitrate.core.playback.PlaybackSettings())
    ListItem(
        selected = false,
        onClick = { scope.launch { container.playbackSettings.update { it.copy(askStillWatching = !it.askStillWatching) } } },
        headlineContent = { Text(stringResource(R.string.pages_still_watching)) },
        trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = settings.askStillWatching, onCheckedChange = null) },
    )
}

/** Home while a video plays keeps it in a corner window: a playback setting, this TV only. */
@Composable
private fun PictureInPictureToggle(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val settings by container.playbackSettings.settings.collectAsState(dev.nitrate.core.playback.PlaybackSettings())
    ListItem(
        selected = false,
        onClick = { scope.launch { container.playbackSettings.update { it.copy(pictureInPicture = !it.pictureInPicture) } } },
        headlineContent = { Text(stringResource(R.string.pages_pip)) },
        trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = settings.pictureInPicture, onCheckedChange = null) },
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
        trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = on == true, onCheckedChange = null) },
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
                trailingContent = { Text("${menuKindName(kind)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        if (now.rail) item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvMenu = if (it.tvMenu == TvMenuStyle.RIGHT) TvMenuStyle.LEFT else TvMenuStyle.RIGHT) } },
                headlineContent = { Text(stringResource(R.string.pages_rail_side)) },
                trailingContent = { Text("${if (now == TvMenuStyle.RIGHT) stringResource(R.string.pages_right) else stringResource(R.string.pages_left)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        // The rail kept in view as a column of icons beside the page (◀ or ▶ still opens it whole).
        if (now.rail) item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvRailStays = !it.tvRailStays) } },
                headlineContent = { Text(stringResource(R.string.pages_rail_stays)) },
                supportingContent = { Text(stringResource(R.string.pages_rail_stays_detail)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = prefs.tvRailStays, onCheckedChange = null) },
            )
        }
        // The overlay and the rail are hidden until called already; the dial only opens when asked.
        if (now == TvMenuStyle.TOP) item {
            val on = prefs.tvMenuAutoHide || prefs.tvMenu == TvMenuStyle.FADE
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvMenu = TvMenuStyle.TOP, tvMenuAutoHide = !on) } },
                headlineContent = { Text(stringResource(R.string.pages_fade_in)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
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
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = prefs.tvMenuShowAllSections, onCheckedChange = null) },
            )
        }
        item {
            ListItem(
                selected = false,
                onClick = { update { it.copy(tvMenuBlack = !it.tvMenuBlack) } },
                headlineContent = { Text(stringResource(R.string.pages_black_menu)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = prefs.tvMenuBlack, onCheckedChange = null) },
            )
        }
        item {
            ListItem(
                selected = false,
                onClick = onMenuStops,
                headlineContent = { Text(stringResource(R.string.pages_menu_stops)) },
                trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
}
