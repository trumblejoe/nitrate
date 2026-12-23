package dev.nitrate.tv.ui.pages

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
import androidx.compose.runtime.LaunchedEffect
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
import dev.nitrate.android.AppContainer
import dev.nitrate.android.words.text
import dev.nitrate.core.look.AppTheme
import dev.nitrate.core.pages.AppStyle
import dev.nitrate.core.pages.BrowseView
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.pages.StyleChange
import dev.nitrate.core.pages.StyleSetting
import dev.nitrate.core.pages.Styles
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.theme.themeName
import kotlinx.coroutines.launch

/** A style's name: its own, else its theme's. */
@Composable
internal fun styleName(style: AppStyle): String = style.label?.text() ?: stringResource(themeName(style.theme ?: AppTheme.GLASS))

/** Settings → Display's Style line: the style and how many changes since, or Your own; OK opens the picker. */
@Composable
internal fun StyleLine(prefs: DisplayPrefs, libraryViews: LibraryViews, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val state = Styles.state(prefs, tv = true, libraryViews)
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
        trailingContent = { Text("$now  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
}

/**
 * What's changed since the style was picked, under the Style line: each setting with what it is now, and
 * each page or library with a layout or view of its own, each with its own Undo; then Back to the style, undoing them all.
 */
internal fun LazyListScope.styleChanges(prefs: DisplayPrefs, libraryViews: LibraryViews, container: AppContainer, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    val state = Styles.state(prefs, tv = true, libraryViews)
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
        }
        ListItem(
            selected = false,
            onClick = { if (change is StyleChange.Library) container.useLibraryView(setOf(change.libraryId), style) else update { Styles.undo(it, change) } },
            headlineContent = { Text(line) },
            trailingContent = { Text(stringResource(R.string.style_undo), color = dev.nitrate.tv.ui.theme.accentText()) },
            modifier = Modifier.padding(start = 16.dp),
        )
    }
    item(key = "style-back") {
        ListItem(
            selected = false,
            onClick = { update { Styles.reset(it) }; container.useLibraryView(state.changes.libraries(), style) },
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

/**
 * A style was just picked and [changes] (pages and libraries set up on their own) don't follow it: whether to use it
 * there too, by name. Back or Keep leaves them, listed under the Style line as before.
 */
@Composable
internal fun StyleEverywhere(container: AppContainer, style: AppStyle, changes: List<StyleChange>, onAnswer: (everywhere: Boolean) -> Unit) {
    val names = changes.mapNotNull { c ->
        when (c) {
            is StyleChange.Page -> pageCalled(container, c.pageKey)
            is StyleChange.Library -> pageCalled(container, PageKeys.library(c.libraryId))
            is StyleChange.Setting -> null
        }
    }.distinct()
    val use = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvDialog({ onAnswer(false) }, width = 620) {
        Text(stringResource(R.string.style_own_title, styleName(style)), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.style_own_detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(names.joinToString(" · "), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            dev.nitrate.tv.ui.theme.Button(onClick = { onAnswer(true) }, modifier = Modifier.focusRequester(use)) { Text(stringResource(R.string.style_own_use, styleName(style))) }
            dev.nitrate.tv.ui.theme.OutlinedButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.style_own_keep)) }
        }
        LaunchedEffect(Unit) { runCatching { use.requestFocus() } }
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
    LaunchedEffect(Unit) { repeat(10) { if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect; kotlinx.coroutines.delay(30) } }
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
                            leadingContent = { dev.nitrate.tv.ui.theme.ThemeSwatch(s.theme ?: theme) },
                            headlineContent = { Text(styleName(s)) },
                            trailingContent = if (s == current) ({ Text(stringResource(R.string.style_in_use), style = MaterialTheme.typography.labelMedium) }) else null,
                        )
                    }
                }
            }
            Column(Modifier.weight(0.64f).padding(top = 52.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                dev.nitrate.showviews.look.StylePreview(shown, Modifier.fillMaxWidth(), own = theme)
                Text(styleName(shown), style = MaterialTheme.typography.headlineSmall)
                Text(shown.detail.text(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.style_pick_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Easy mode just turned on: suggests its style, once ([dev.nitrate.core.pages.StyleSuggestion]); it never switches by itself. */
@Composable
internal fun EasyStyleSuggestion(onAnswer: (take: Boolean) -> Unit) {
    val easy = AppStyle.EASY
    val use = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvDialog({ onAnswer(false) }, width = 620) {
        Text(stringResource(R.string.style_easy_title, styleName(easy)), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.style_easy_detail, styleName(easy)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        dev.nitrate.showviews.look.StylePreview(easy, Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            dev.nitrate.tv.ui.theme.Button(onClick = { onAnswer(true) }, modifier = Modifier.focusRequester(use)) { Text(stringResource(R.string.style_easy_use, styleName(easy))) }
            dev.nitrate.tv.ui.theme.OutlinedButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.style_easy_not_now)) }
        }
        LaunchedEffect(Unit) { runCatching { use.requestFocus() } }
    }
}
