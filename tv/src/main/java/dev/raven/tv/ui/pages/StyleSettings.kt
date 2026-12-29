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
import dev.raven.core.pages.PageLooks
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

/**
 * What's changed since the style was picked, under the Style line: each setting with what it is now, and
 * each page or library with a layout or view of its own, each with its own Undo; then Back to the style, undoing them all.
 */
internal fun LazyListScope.styleChanges(prefs: DisplayPrefs, libraryViews: LibraryViews, rowLooks: List<OwnRowLook>, container: AppContainer, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    val state = Styles.state(prefs, tv = true, libraryViews, rowLooks.map { it.key })
    val style = state.style ?: return
    if (state.changes.isEmpty()) return
    item(key = "style-changes") {
        Text(
            stringResource(R.string.style_changes_heading, styleName(style)),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 6.dp),
        )
    }
    items(state.changes, key = { "style-change-" + it.toString() }) { change ->
        val line = when (change) {
            is StyleChange.Setting -> stringResource(R.string.style_change_line, change.setting.label.text(), settingValue(change.setting, prefs))
            is StyleChange.Page -> stringResource(R.string.style_change_page, pageCalled(container, change.pageKey))
            is StyleChange.Library -> stringResource(R.string.style_change_library, pageCalled(container, PageKeys.library(change.libraryId)))
            is StyleChange.Row -> stringResource(R.string.style_change_row, rowCalled(container, change.key, rowLooks), rowLooks.firstOrNull { it.key == change.key }?.display?.styleLabel?.text().orEmpty())
        }
        ListItem(
            selected = false,
            onClick = {
                when (change) {
                    is StyleChange.Library -> container.useLibraryView(setOf(change.libraryId), style)
                    is StyleChange.Row -> container.clearRowLooks(setOf(change.key))
                    else -> update { Styles.undo(it, change) }
                }
            },
            headlineContent = { Text(line) },
            trailingContent = { Text(stringResource(R.string.style_undo), color = dev.raven.tv.ui.theme.accentText()) },
            modifier = Modifier.padding(start = 16.dp),
        )
    }
    item(key = "style-back") {
        ListItem(
            selected = false,
            onClick = { container.backToStyle(style, state.changes) },
            headlineContent = { Text(stringResource(R.string.style_back_to, styleName(style))) },
            modifier = Modifier.padding(start = 16.dp),
        )
    }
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

/** Every row, on every page, takes [display]; none keeps a look of its own. */
internal fun AppContainer.useOnEveryRow(display: dev.raven.core.rows.RowDisplay) {
    val user = server.userId ?: return
    saveScope.launch {
        displaySettings.updatePrefs(user) { dev.raven.core.pages.RowLooks.useOnEveryRow(it, display) }
        displaySettings.clearRowLooks(user)
    }
}

/** The rows with a look of their own, as they change. */
@Composable
internal fun rememberRowLooks(container: AppContainer): List<OwnRowLook> {
    val user = container.server.userId
    val flow = remember(user) { user?.let { container.displaySettings.rowLooks(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()) }
    return flow.collectAsState(emptyList()).value
}

/** A row by name; one of a library's with the library's, since each has the same rows. */
@Composable
internal fun rowCalled(container: AppContainer, key: String, looks: List<OwnRowLook>): String {
    val title = looks.firstOrNull { it.key == key }?.title?.text() ?: key.substringAfterLast('/').replace('_', ' ').replaceFirstChar(Char::uppercase)
    val library = PageLooks.ownerOf(key).takeIf { key.startsWith("library/") } ?: return title
    return stringResource(R.string.style_row_in_library, pageCalled(container, library), title)
}

/**
 * A style was just picked and [changes] (pages, libraries and rows set up on their own) don't follow it: whether to use it
 * there too, by name. Back or Keep leaves them, listed under the Style line as before.
 */
@Composable
internal fun StyleEverywhere(container: AppContainer, style: AppStyle, changes: List<StyleChange>, onAnswer: (everywhere: Boolean) -> Unit) {
    val rowLooks = rememberRowLooks(container)
    val names = changes.mapNotNull { c ->
        when (c) {
            is StyleChange.Page -> pageCalled(container, c.pageKey)
            is StyleChange.Library -> pageCalled(container, PageKeys.library(c.libraryId))
            is StyleChange.Row -> rowCalled(container, c.key, rowLooks)
            is StyleChange.Setting -> null
        }
    }.distinct()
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

/** A page with a layout of its own, by name (a library's from the server). */
@Composable
private fun pageCalled(container: AppContainer, key: String): String {
    val context = LocalContext.current
    val name by produceState(pageName(context, key, null), key) {
        val id = key.removePrefix("library/").takeIf { key.startsWith("library/") }
        if (id != null) value = pageName(context, key, runCatching { container.server.getItem(id).name }.getOrNull())
    }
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
