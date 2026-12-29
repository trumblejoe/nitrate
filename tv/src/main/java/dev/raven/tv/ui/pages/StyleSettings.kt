package dev.raven.tv.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.android.words.text
import dev.raven.core.look.AppTheme
import dev.raven.core.pages.AppStyle
import dev.raven.core.pages.BrowseView
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.OwnRowLook
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.StyleChange
import dev.raven.core.pages.StyleSetting
import dev.raven.core.pages.Styles
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.R
import dev.raven.tv.ui.theme.themeName
import kotlinx.coroutines.launch

/** A style's name: its own, else its theme's. */
@Composable
internal fun styleName(style: AppStyle): String = style.label?.text() ?: stringResource(themeName(style.theme ?: AppTheme.GLASS))

/** Settings → Display's Style line: the style and how many changes since, or Your own; OK opens the picker. */
@Composable
internal fun StyleLine(prefs: DisplayPrefs, libraryViews: LibraryViews, rowLooks: List<OwnRowLook>, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val state = Styles.state(prefs, tv = true, libraryViews, rowLooks.map { it.key })
    val now = state.style?.let { s ->
        val name = styleName(s)
        if (state.changes.isEmpty()) name else pluralStringResource(R.plurals.style_with_changes, state.changes.size, name, state.changes.size)
    } ?: stringResource(R.string.style_your_own)
    ListItem(
        selected = false,
        onClick = onOpen,
        modifier = modifier,
        headlineContent = { Text(stringResource(R.string.style_title)) },
        supportingContent = { Text(stringResource(R.string.style_detail)) },
        trailingContent = { Text("$now  ›", color = dev.raven.tv.ui.theme.accentText()) },
    )
}

/** How many of each changed, briefly: "3 settings · 2 pages · 14 rows". Never the names, so it stays short however much is set up. */
@Composable
private fun changesCount(changes: List<StyleChange>): String {
    val settings = changes.count { it is StyleChange.Setting }
    val rows = changes.count { it is StyleChange.Row }
    val pages = changes.size - settings - rows
    return listOfNotNull(
        if (settings > 0) pluralStringResource(R.plurals.style_count_settings, settings, settings) else null,
        if (pages > 0) pluralStringResource(R.plurals.style_count_pages, pages, pages) else null,
        if (rows > 0) pluralStringResource(R.plurals.style_count_rows, rows, rows) else null,
    ).joinToString(" · ")
}

/** Under the Style line: everything changed since the style was picked as one line, however much there is; OK opens [StyleChangesPanel]. */
internal fun LazyListScope.styleChanges(prefs: DisplayPrefs, libraryViews: LibraryViews, rowLooks: List<OwnRowLook>, onOpen: () -> Unit) {
    val state = Styles.state(prefs, tv = true, libraryViews, rowLooks.map { it.key })
    if (state.style == null || state.changes.isEmpty()) return
    item(key = "style-changes") {
        ListItem(
            selected = false,
            onClick = onOpen,
            headlineContent = { Text(stringResource(R.string.style_changes_title)) },
            supportingContent = { Text(changesCount(state.changes)) },
            trailingContent = { Text(stringResource(R.string.style_changes_review), color = dev.raven.tv.ui.theme.accentText()) },
        )
    }
}

/** One line of [StyleChangesPanel]: a page's own line, "Undo all" under it, or a change on it. */
private data class ChangeLine(val page: String?, val change: StyleChange? = null, val all: Boolean = false)

/** The line to focus once [from] is gone: the next on its page, the one before it there, else the next page's. */
private fun nextFocus(from: ChangeLine, before: List<ChangeLine>, now: List<ChangeLine>): ChangeLine? {
    if (from in now) return from
    val i = before.indexOf(from).coerceAtLeast(0)
    val after = before.drop(i + 1)
    val earlier = before.take(i).reversed()
    val near = after.filter { it.page == from.page } + earlier.filter { it.page == from.page } + after + earlier
    return near.firstOrNull { it in now } ?: now.firstOrNull()
}

/**
 * What's changed since the style was picked, by page: the settings every page shares, then each page with its layout
 * or view and its rows. A page is one line saying how much changed on it; OK unfolds it, each change with its own
 * Undo and, where there are several, one for them all. First, Back to the style, which undoes everything. Those two
 * ask before they do. Pages start folded (unless there's only one), and the panel closes once nothing is left.
 */
@Composable
internal fun StyleChangesPanel(prefs: DisplayPrefs, libraryViews: LibraryViews, rowLooks: List<OwnRowLook>, container: AppContainer, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit, onClose: () -> Unit) {
    val state = Styles.state(prefs, tv = true, libraryViews, rowLooks.map { it.key })
    val style = state.style
    if (style == null || state.changes.isEmpty()) {
        androidx.compose.runtime.LaunchedEffect(Unit) { onClose() }
        return
    }
    val groups = dev.raven.core.pages.RowLooks.byPage(state.changes, rowLooks)
    var open by remember { mutableStateOf(groups.singleOrNull()?.let { setOf(it.page) } ?: emptySet()) }
    val lines = groups.flatMap { g ->
        listOf(ChangeLine(g.page)) + if (g.page !in open) emptyList() else
            (if (g.changes.size > 1) listOf(ChangeLine(g.page, all = true)) else emptyList()) + g.changes.map { ChangeLine(g.page, it) }
    }
    var at by remember { mutableStateOf(lines.first()) }
    // What was listed when focus was last placed, to find its neighbour once a change is undone.
    val before = remember { arrayOf(lines) }
    val target = nextFocus(at, before[0], lines) ?: lines.first()
    val focus = remember { FocusRequester() }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    var confirmingStyle by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<dev.raven.core.pages.PageChanges?>(null) }
    fun undo(changes: List<StyleChange>) {
        val settings = changes.filter { it is StyleChange.Setting || it is StyleChange.Page }
        if (settings.isNotEmpty()) update { p -> settings.fold(p) { q, c -> Styles.undo(q, c) } }
        container.useLibraryView(changes.libraries(), style)
        container.clearRowLooks(changes.filterIsInstance<StyleChange.Row>().map { it.key }.toSet())
    }
    dev.raven.tv.ui.lists.TvPanel(onClose, width = 560) {
        var opened by remember { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(lines) {
            // Folding and unfolding leave focus where it is; only a line gone (or the panel opening) moves it.
            val moves = !opened || at !in lines
            val to = target
            before[0] = lines
            at = to
            if (!moves) return@LaunchedEffect
            repeat(12) { n ->
                kotlinx.coroutines.delay(40)
                if (runCatching { focus.requestFocus() }.getOrDefault(false)) { opened = true; return@LaunchedEffect }
                // Out of sight (many undone together): brought into the list first. One line above it is Back to the style.
                if (n == 3) list.scrollToItem(lines.indexOf(to) + 1)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.style_changes_heading, styleName(style)), style = MaterialTheme.typography.headlineSmall)
            LazyColumn(state = list, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item(key = "back") {
                    ListItem(selected = false, onClick = { confirmingStyle = true }, headlineContent = { Text(stringResource(R.string.style_back_to_more, styleName(style))) })
                }
                items(lines, key = { it.toString() }) { line ->
                    val group = groups.first { it.page == line.page }
                    val modifier = Modifier
                        .then(if (line == target) Modifier.focusRequester(focus) else Modifier)
                        .onFocusChanged { if (it.isFocused) at = line }
                    val change = line.change
                    when {
                        change != null -> ListItem(
                            selected = false, onClick = { undo(listOf(change)) }, modifier = modifier.padding(start = 20.dp),
                            headlineContent = { Text(changeCalled(change, rowLooks)) },
                            supportingContent = changeNow(change, prefs, rowLooks)?.let { { Text(it) } },
                            trailingContent = { Text(stringResource(R.string.style_undo), color = dev.raven.tv.ui.theme.accentText()) },
                        )
                        line.all -> ListItem(
                            selected = false, onClick = { confirming = group }, modifier = modifier.padding(start = 20.dp),
                            headlineContent = { Text(stringResource(R.string.style_undo_all, group.changes.size)) },
                        )
                        else -> {
                            val unfolded = line.page in open
                            val says = stringResource(if (unfolded) R.string.style_page_open else R.string.style_page_folded)
                            ListItem(
                                selected = false, onClick = { open = if (unfolded) open - line.page else open + line.page },
                                modifier = modifier.semantics { stateDescription = says },
                                headlineContent = { Text(groupCalled(container, line.page)) },
                                supportingContent = { Text(pageCount(group.changes)) },
                                trailingContent = {
                                    androidx.tv.material3.Icon(if (unfolded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = dev.raven.tv.ui.theme.accentText())
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    if (confirmingStyle) ConfirmChange(
        stringResource(R.string.style_back_question, styleName(style)), listOf(stringResource(R.string.style_back_question_detail, changesCount(state.changes))),
        stringResource(R.string.style_back_to, styleName(style)), onConfirm = { container.backToStyle(style, state.changes) }, onDismiss = { confirmingStyle = false },
    )
    confirming?.let { group ->
        ConfirmChange(
            stringResource(R.string.style_undo_all_question, groupCalled(container, group.page)), listOf(stringResource(R.string.style_undo_all_detail, pageCount(group.changes))),
            stringResource(R.string.style_undo_all_action), onConfirm = { undo(group.changes) }, onDismiss = { confirming = null },
        )
    }
}

/** A group's name: the page's, or "Every page" for the settings they share. */
@Composable
private fun groupCalled(container: AppContainer, page: String?): String = page?.let { pageCalled(container, it) } ?: stringResource(R.string.style_group_every_page)

/** What's changed on one page, briefly: "Layout · 8 rows", "3 settings". */
@Composable
private fun pageCount(changes: List<StyleChange>): String {
    val rows = changes.count { it is StyleChange.Row }
    val settings = changes.count { it is StyleChange.Setting }
    return listOfNotNull(
        if (settings > 0) pluralStringResource(R.plurals.style_count_settings, settings, settings) else null,
        if (changes.any { it is StyleChange.Page }) stringResource(R.string.style_change_page) else null,
        if (changes.any { it is StyleChange.Library }) stringResource(R.string.style_change_library) else null,
        if (rows > 0) pluralStringResource(R.plurals.style_count_rows, rows, rows) else null,
    ).joinToString(" · ")
}

/** A change under its page's name: the setting, Layout, View or the row. */
@Composable
private fun changeCalled(change: StyleChange, looks: List<OwnRowLook>): String = when (change) {
    is StyleChange.Setting -> change.setting.label.text()
    is StyleChange.Page -> stringResource(R.string.style_change_page)
    is StyleChange.Library -> stringResource(R.string.style_change_library)
    is StyleChange.Row -> looks.firstOrNull { it.key == change.key }?.title?.text() ?: change.key.substringAfterLast('/').replace('_', ' ').replaceFirstChar(Char::uppercase)
}

/** What a setting or a row's look is now. */
@Composable
private fun changeNow(change: StyleChange, prefs: DisplayPrefs, looks: List<OwnRowLook>): String? = when (change) {
    is StyleChange.Setting -> settingValue(change.setting, prefs)
    is StyleChange.Row -> looks.firstOrNull { it.key == change.key }?.display?.styleLabel?.text()
    else -> null
}

/** The views chosen in each library, by its id. */
internal typealias LibraryViews = Map<String, Set<BrowseView>>

/** The libraries among these changes. */
internal fun List<StyleChange>.libraries(): Set<String> = filterIsInstance<StyleChange.Library>().map { it.libraryId }.toSet()

/** Shows [libraries]' lists in [style]'s view, on the app's own scope (as [changePrefs]). */
internal fun AppContainer.useLibraryView(libraries: Set<String>, style: AppStyle) {
    val user = server.userId ?: return
    if (libraries.isNotEmpty()) saveScope.launch { displaySettings.useLibraryView(user, libraries, style.settings.libraryView) }
}

/** Everything as [style] has it: every setting it sets, and the pages, libraries and rows that have their own among [changes]. */
internal fun AppContainer.backToStyle(style: AppStyle, changes: List<StyleChange>) {
    changePrefs { Styles.reset(it) }
    useLibraryView(changes.libraries(), style)
    clearRowLooks(changes.filterIsInstance<StyleChange.Row>().map { it.key }.toSet())
}

/** The rows with these [keys] go back to the look they come with, on the app's own scope (as [AppContainer.changePrefs]). */
internal fun AppContainer.clearRowLooks(keys: Set<String>) {
    val user = server.userId ?: return
    if (keys.isNotEmpty()) saveScope.launch { displaySettings.clearRowLooks(user, keys) }
}

/** Every row, on every page, takes [display], chosen on [pageKey]'s page; none keeps a look of its own. */
internal fun AppContainer.useOnEveryRow(pageKey: String, display: dev.raven.core.rows.RowDisplay) {
    val user = server.userId ?: return
    saveScope.launch {
        displaySettings.updatePrefs(user) { dev.raven.core.pages.RowLooks.useOnEveryRow(it, pageKey, display) }
        displaySettings.clearRowLooks(user)
    }
}

/** The views chosen in each library, as they change. */
@Composable
internal fun rememberLibraryViews(container: AppContainer): LibraryViews {
    val user = container.server.userId
    val flow = remember(user) { user?.let { container.displaySettings.libraryViews(it) } ?: kotlinx.coroutines.flow.flowOf(emptyMap()) }
    return flow.collectAsState(emptyMap()).value
}

/** The rows with a look of their own, as they change. */
@Composable
internal fun rememberRowLooks(container: AppContainer): List<OwnRowLook> {
    val user = container.server.userId
    val flow = remember(user) { user?.let { container.displaySettings.rowLooks(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()) }
    return flow.collectAsState(emptyList()).value
}

/**
 * A style was just picked and [changes] (pages, libraries and rows set up on their own) don't follow it: whether to use it
 * there too, pages and libraries by name. Back or Keep leaves them, listed among the style's changes.
 */
@Composable
internal fun StyleEverywhere(container: AppContainer, style: AppStyle, changes: List<StyleChange>, onAnswer: (everywhere: Boolean) -> Unit) {
    val rows = changes.count { it is StyleChange.Row }
    val names = changes.mapNotNull { c ->
        when (c) {
            is StyleChange.Page -> pageCalled(container, c.pageKey)
            is StyleChange.Library -> pageCalled(container, PageKeys.library(c.libraryId))
            // Rows are counted, not named: there may be dozens.
            is StyleChange.Row, is StyleChange.Setting -> null
        }
    }.distinct() + listOfNotNull(if (rows > 0) pluralStringResource(R.plurals.style_count_rows, rows, rows) else null)
    val use = remember { FocusRequester() }
    dev.raven.tv.ui.lists.TvDialog({ onAnswer(false) }, width = 620) {
        Text(stringResource(R.string.style_own_title, styleName(style)), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.style_own_detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(names.joinToString(" · "), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            dev.raven.tv.ui.theme.Button(onClick = { onAnswer(true) }, modifier = Modifier.focusRequester(use)) { Text(stringResource(R.string.style_own_use, styleName(style))) }
            dev.raven.tv.ui.theme.OutlinedButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.style_own_keep)) }
        }
        TakeFocus(use)
    }
}

@Composable
private fun settingValue(setting: StyleSetting, prefs: DisplayPrefs): String =
    setting.value(prefs)?.text() ?: stringResource(themeName(prefs.appTheme))

/** A page by name (a library's from the server, one of the user's own by its title). */
@Composable
private fun pageCalled(container: AppContainer, key: String): String {
    val context = LocalContext.current
    val name by produceState(pageName(context, key, null), key) {
        val id = key.removePrefix("library/").takeIf { key.startsWith("library/") }
        if (id != null) value = pageName(context, key, runCatching { container.server.getItem(id).name }.getOrNull())
    }
    val own = rememberCustomPages(container)
    if (key.startsWith("custom/")) own.firstOrNull { PageKeys.custom(it.id) == key }?.let { return it.title }
    return name
}

/**
 * Choosing a style: all of them down the left, the one in focus shown on the right (a small Home and film page
 * in it, its name and what it's like), the one in use marked. OK picks it (pages with a layout of their own
 * keep it); Back leaves without changing anything.
 */
@Composable
internal fun StylePicker(current: AppStyle?, theme: AppTheme, onPick: (AppStyle) -> Unit, onClose: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    var shown by remember { mutableStateOf(current ?: AppStyle.GLASS) }
    val first = remember { FocusRequester() }
    TakeFocus(first)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxSize().padding(58.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            Column(Modifier.weight(0.36f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.style_pick_heading), style = MaterialTheme.typography.headlineMedium)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(AppStyle.entries) { s ->
                        // Dense, so they all fit on the screen at once.
                        androidx.tv.material3.DenseListItem(
                            selected = s == current,
                            onClick = { onPick(s); onClose() },
                            modifier = Modifier
                                .then(if (s == (current ?: AppStyle.GLASS)) Modifier.focusRequester(first) else Modifier)
                                .onFocusChanged { if (it.isFocused) shown = s },
                            leadingContent = { dev.raven.tv.ui.theme.ThemeSwatch(s.theme ?: theme) },
                            headlineContent = { Text(styleName(s)) },
                            trailingContent = if (s == current) ({ Text(stringResource(R.string.style_in_use), style = MaterialTheme.typography.labelMedium) }) else null,
                        )
                    }
                }
            }
            Column(Modifier.weight(0.64f).padding(top = 52.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                dev.raven.showviews.look.StylePreview(shown, Modifier.fillMaxWidth(), own = theme)
                Text(styleName(shown), style = MaterialTheme.typography.headlineSmall)
                Text(shown.detail.text(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.style_pick_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Easy mode just turned on: suggests its style, once ([dev.raven.core.pages.StyleSuggestion]); it never switches by itself. */
@Composable
internal fun EasyStyleSuggestion(onAnswer: (take: Boolean) -> Unit) {
    val easy = AppStyle.EASY
    val use = remember { FocusRequester() }
    dev.raven.tv.ui.lists.TvDialog({ onAnswer(false) }, width = 620) {
        Text(stringResource(R.string.style_easy_title, styleName(easy)), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.style_easy_detail, styleName(easy)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        dev.raven.showviews.look.StylePreview(easy, Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            dev.raven.tv.ui.theme.Button(onClick = { onAnswer(true) }, modifier = Modifier.focusRequester(use)) { Text(stringResource(R.string.style_easy_use, styleName(easy))) }
            dev.raven.tv.ui.theme.OutlinedButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.style_easy_not_now)) }
        }
        TakeFocus(use)
    }
}
