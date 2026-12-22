package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nitrate.android.viewmodel.RowsViewModel
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.core.rows.RowSize
import dev.nitrate.core.rows.RowStyle
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.customize_sheet_display_profile
import dev.nitrate.mobile.ui.res.customize_sheet_display_profile_named
import dev.nitrate.mobile.ui.res.customize_sheet_ink_colour
import org.jetbrains.compose.resources.stringResource
import dev.nitrate.mobile.ui.res.cancel
import androidx.compose.foundation.clickable
import dev.nitrate.mobile.ui.res.customize_sheet_edit_rows
import dev.nitrate.mobile.ui.res.customize_sheet_home_opens
import dev.nitrate.mobile.ui.res.customize_sheet_rows
import dev.nitrate.mobile.ui.res.customize_sheet_everywhere
import dev.nitrate.mobile.ui.res.customize_sheet_full_list
import dev.nitrate.mobile.ui.res.customize_sheet_hide_row
import dev.nitrate.mobile.ui.res.customize_sheet_ink
import dev.nitrate.mobile.ui.res.customize_sheet_lines_join
import dev.nitrate.mobile.ui.res.customize_sheet_move_down
import dev.nitrate.mobile.ui.res.customize_sheet_move_up
import dev.nitrate.mobile.ui.res.customize_sheet_on_every_page
import dev.nitrate.mobile.ui.res.customize_sheet_pattern
import dev.nitrate.mobile.ui.res.customize_sheet_rename
import dev.nitrate.mobile.ui.res.customize_sheet_rename_row
import dev.nitrate.mobile.ui.res.customize_sheet_reset_row
import dev.nitrate.mobile.ui.res.customize_sheet_save
import dev.nitrate.mobile.ui.res.customize_sheet_show_cards
import dev.nitrate.mobile.ui.res.customize_sheet_show_details
import dev.nitrate.mobile.ui.res.customize_sheet_show_logo
import dev.nitrate.mobile.ui.res.customize_sheet_show_overview
import dev.nitrate.mobile.ui.res.customize_sheet_show_ratings
import dev.nitrate.mobile.ui.res.customize_sheet_size
import dev.nitrate.mobile.ui.res.customize_sheet_style
import dev.nitrate.mobile.ui.res.customize_sheet_this_page
import dev.nitrate.mobile.ui.res.customize_sheet_title_theme
import dev.nitrate.mobile.ui.res.customize_sheet_title_theme_detail
import dev.nitrate.mobile.ui.res.customize_sheet_this_row
import dev.nitrate.mobile.ui.res.customize_sheet_this_section
import dev.nitrate.mobile.ui.res.customize_sheet_title
import dev.nitrate.mobile.ui.res.customize_sheet_titles_under
import dev.nitrate.mobile.ui.res.customize_sheet_view
import dev.nitrate.mobile.ui.res.customize_sheet_what_is_shown

/** The page a row is on, for the Customize sheet: its name, its rows, and the library it's in. */
class PagePanel(val title: String, val vm: RowsViewModel, val libraryId: String?)

/** Provided by each page of rows (Home, a library, your own pages), so a row's header opens Customize. */
val LocalPagePanel = compositionLocalOf<PagePanel?> { null }

/**
 * A library's full list showing (its All tab, or the list of a library without Recommended), for the
 * Customize sheet: its [title], the library, and the list's own options (its view among them).
 */
class ListPanel(val title: String, val libraryId: String, val vm: dev.nitrate.android.viewmodel.BrowseViewModel)

/**
 * Customize, from a page's bar: This page (how Home opens, each row's look, its rows) and Everywhere. On one row ([row]:
 * chosen there, or its title held): This row (its look, where it sits, its name, hiding it) too. From a library's full
 * list ([row] and [panel] null, [list] set) This page, with the list's View, and Everywhere: every library's choices and the display
 * profile's What's shown.
 * The page shows the changes as they're made.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CustomizeSheet(row: MediaRow?, panel: PagePanel?, actions: AppActions, onDismiss: () -> Unit, list: ListPanel? = null) {
    var chosen by remember { mutableStateOf<MediaRow?>(null) }
    var editingRows by remember { mutableStateOf(false) }
    if (editingRows && panel != null) PageEditor(panel.title, panel.vm, actions, libraryId = panel.libraryId, onDone = { editingRows = false })
    val one = row ?: chosen
    if (one != null && panel != null) RowCustomizeSheet(one, panel, actions, onDismiss = { if (row == null) chosen = null else onDismiss() })
    else NitrateSheet(onDismissRequest = onDismiss) {
        var tab by remember { mutableIntStateOf(0) }
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(stringResource(Res.string.customize_sheet_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
            Text(if (tab == 0) list?.title ?: panel?.title.orEmpty() else stringResource(Res.string.customize_sheet_on_every_page), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            // A library's list (a section of the library) is This section; any other page, This page.
            TaskTabs(
                listOf(if (list != null) stringResource(Res.string.customize_sheet_this_section) else stringResource(Res.string.customize_sheet_this_page), stringResource(Res.string.customize_sheet_everywhere)),
                tab, onSelect = { tab = it },
            )
            Column(Modifier.fillMaxWidth().fadingScroll().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (tab == 0) {
                    ListSections(list, actions, divider = false)
                    if (list == null && panel != null) {
                        if (panel.vm.pageKey == dev.nitrate.core.pages.PageKeys.HOME) HomeOpens(actions)
                        PageRows(panel, onRow = { chosen = it }, onEdit = { editingRows = true })
                        TitleThemeSwitch(panel.vm.pageKey, actions)
                    }
                }
                else EverywhereSection(actions, onDismiss)
            }
        }
    }
}

/**
 * This page's section for a library's full list: View (the list showing, saved with its sort and
 * filters under its own key, as the bar's View pill once did), and with Composition or Collage chosen,
 * this list's own pattern or lines.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ListSections(list: ListPanel?, actions: AppActions, divider: Boolean) {
    if (list == null) return
    val state by list.vm.state.collectAsStateWithLifecycle()
    // TV-only views (Bouncing box…) show as Posters here, as the list draws them.
    val view = state.options.view.let { if (it.tvOnly) dev.nitrate.core.pages.BrowseView.GRID else it }
    if (divider) HorizontalDivider()
    Text(stringResource(Res.string.customize_sheet_view), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        dev.nitrate.core.pages.BrowseView.entries.filterNot { it.tvOnly }.forEach { v ->
            FilterChip(selected = view == v, onClick = { list.vm.update { it.copy(view = v) } }, label = { Text(v.label.text()) })
        }
    }
    // This list's own pattern and lines, as its view.
    if (view == dev.nitrate.core.pages.BrowseView.COMPOSITION) {
        Text(stringResource(Res.string.customize_sheet_pattern), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.pages.Composition.entries.forEach { c ->
                FilterChip(selected = state.options.composition == c, onClick = { list.vm.update { it.copy(composition = c) } }, label = { Text(c.label.text()) })
            }
        }
        Text(state.options.composition.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (view == dev.nitrate.core.pages.BrowseView.COLLAGE) {
        Text(stringResource(Res.string.customize_sheet_lines_join), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.pages.CollageLines.entries.forEach { l ->
                FilterChip(selected = state.options.collageLines == l, onClick = { list.vm.update { it.copy(collageLines = l) } }, label = { Text(l.label.text()) })
            }
        }
        Text(state.options.collageLines.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    // This list's bar: pinned, or scrolling away with the posters.
    Text(stringResource(Res.string.customize_sheet_full_list), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        dev.nitrate.core.pages.GridLayout.entries.forEach { g ->
            FilterChip(selected = state.options.gridLayout == g, onClick = { list.vm.update { it.copy(gridLayout = g) } }, label = { Text(g.label.text()) })
        }
    }
    Text(state.options.gridLayout.phoneDetail.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** How Home opens ([dev.nitrate.core.pages.MobileHome]): on a large title, or on its rows in large artwork. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun HomeOpens(actions: AppActions) {
    val now = LocalDisplayPrefs.current.mobileHome
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Text(stringResource(Res.string.customize_sheet_home_opens), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        dev.nitrate.core.pages.MobileHome.entries.forEach { h ->
            FilterChip(selected = now == h, label = { Text(h.label.text()) }, onClick = {
                val user = actions.server.userId ?: return@FilterChip
                val settings = actions.container.displaySettings
                scope.launch { settings.savePrefs(user, settings.prefs(user).first().copy(mobileHome = h)) }
            })
        }
    }
    Text(now.detail.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The page's rows as shown, each with its look (a tap changes it), then Edit rows (order, hiding, your own). */
@Composable
private fun PageRows(panel: PagePanel, onRow: (MediaRow) -> Unit, onEdit: () -> Unit) {
    val state by panel.vm.state.collectAsStateWithLifecycle()
    val overrides by panel.vm.overrides.collectAsStateWithLifecycle()
    val rows = (state as? dev.nitrate.android.viewmodel.RowsState.Loaded)?.rows.orEmpty().filter { it.items.isNotEmpty() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(Res.string.customize_sheet_rows), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = onEdit) { Text(stringResource(Res.string.customize_sheet_edit_rows)) }
    }
    Column {
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { onRow(r) }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.title.text(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text((overrides[r.key] ?: r.defaultDisplay).normalized().styleLabel.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}

/** This page's title theme: the ClearArt of the title shown full screen standing in its picture (core `themes/TitleThemes`), on or off. */
@Composable
private fun TitleThemeSwitch(pageKey: String, actions: AppActions) {
    val owner = dev.nitrate.core.pages.PageLooks.ownerOf(pageKey)
    val on = dev.nitrate.core.themes.TitleThemes.on(LocalDisplayPrefs.current, owner)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Toggle(stringResource(Res.string.customize_sheet_title_theme), stringResource(Res.string.customize_sheet_title_theme_detail), on) { v ->
        val user = actions.server.userId ?: return@Toggle
        val settings = actions.container.displaySettings
        scope.launch { settings.savePrefs(user, dev.nitrate.core.themes.TitleThemes.set(settings.prefs(user).first(), owner, v)) }
    }
}

/**
 * Everywhere: what reaches past this page: your display profile's What's shown (its settings page).
 * Everything about a library's list (view, pattern, lines, Full list) is that list's own, on This page.
 */
@Composable
private fun EverywhereSection(actions: AppActions, onDismiss: () -> Unit) {
    val user = actions.server.userId
    val profile by remember(user) { user?.let { actions.container.displaySettings.activeProfileName(it) } ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsStateWithLifecycle(null)
    Text(profile?.let { stringResource(Res.string.customize_sheet_display_profile_named, it) } ?: stringResource(Res.string.customize_sheet_display_profile), style = MaterialTheme.typography.titleMedium, color = accentTextColor())
    val openSettings = rememberOpenSettingsPage(actions)
    TextButton(onClick = { onDismiss(); openSettings(SettingsPage.SHOWN) }) {
        Text(stringResource(Res.string.customize_sheet_what_is_shown))
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RowCustomizeSheet(row: MediaRow, panel: PagePanel, actions: AppActions, onDismiss: () -> Unit) {
    val vm = panel.vm
    val overrides by vm.overrides.collectAsStateWithLifecycle()
    val entries by vm.entries.collectAsStateWithLifecycle()
    val display = (overrides[row.key] ?: row.defaultDisplay).normalized()
    val entry = entries.firstOrNull { it.rowKey == row.key }
    fun save(d: RowDisplay) = vm.save(row, d)
    var tab by remember { mutableIntStateOf(0) }
    var colouring by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var editingRows by remember { mutableStateOf(false) }
    if (colouring) InkColourDialog(display, onSave = { save(it); colouring = false }, onDismiss = { colouring = false })
    if (editingRows) PageEditor(panel.title, vm, actions, libraryId = panel.libraryId, onDone = { editingRows = false })
    if (renaming && entry != null) {
        val title = vm.titleOf(entry).text()
        var name by remember(title) { mutableStateOf(title) }
        NitrateDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(Res.string.customize_sheet_rename_row)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(entry.id, name); renaming = false }) { Text(stringResource(Res.string.customize_sheet_save)) } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(stringResource(Res.string.customize_sheet_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
            Text(when (tab) { 0 -> row.title.text(); 1 -> panel.title; else -> stringResource(Res.string.customize_sheet_on_every_page) }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            // A library's rows are one of its sections: their page is This section there.
            TaskTabs(
                listOf(
                    stringResource(Res.string.customize_sheet_this_row),
                    if (panel.libraryId != null) stringResource(Res.string.customize_sheet_this_section) else stringResource(Res.string.customize_sheet_this_page),
                    stringResource(Res.string.customize_sheet_everywhere),
                ),
                tab, onSelect = { tab = it },
            )
            Column(Modifier.fillMaxWidth().fadingScroll().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (tab == 0) {
                    Text(stringResource(Res.string.customize_sheet_style), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RowStyle.choices.forEach { s -> FilterChip(selected = display.style == s, onClick = { save(display.copy(style = s, cards = true)) }, label = { Text(s.label.text()) }) }
                    }
                    Text(stringResource(Res.string.customize_sheet_size), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RowSize.entries.forEach { s -> FilterChip(selected = display.size == s, onClick = { save(display.copy(size = s)) }, label = { Text(s.label.text()) }) }
                    }
                    if (display.style == RowStyle.WIDE) SwitchLine(stringResource(Res.string.customize_sheet_show_cards), null, display.cards) { save(display.copy(cards = it)) }
                    val prefs = LocalDisplayPrefs.current
                    val by = dev.nitrate.core.pages.ShownBy
                    if (display.style == RowStyle.POSTER || (display.style == RowStyle.WIDE && display.cards)) {
                        SwitchLine(stringResource(Res.string.customize_sheet_titles_under), by.titles(prefs)?.text(), display.showTitles) { save(display.copy(showTitles = it)) }
                    }
                    if (display.cardsHidden) {
                        // One title at a time: what its caption shows (What's shown is the base; this only hides more).
                        fun showcase(change: dev.nitrate.core.rows.ShowcaseOptions.() -> dev.nitrate.core.rows.ShowcaseOptions) = save(display.copy(showcase = display.showcase.change()))
                        SwitchLine(stringResource(Res.string.customize_sheet_show_logo), by.logos(prefs)?.text(), display.showcase.showLogo) { showcase { copy(showLogo = it) } }
                        SwitchLine(stringResource(Res.string.customize_sheet_show_details), null, display.showcase.showDetails) { showcase { copy(showDetails = it) } }
                        SwitchLine(stringResource(Res.string.customize_sheet_show_ratings), by.ratings(prefs)?.text(), display.showcase.showRatings) { showcase { copy(showRatings = it) } }
                        SwitchLine(stringResource(Res.string.customize_sheet_show_overview), by.overview(prefs)?.text(), display.showcase.showOverview) { showcase { copy(showOverview = it) } }
                    }
                    if (display.style == RowStyle.CRESSIDA) {
                        Text(stringResource(Res.string.customize_sheet_ink), style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            dev.nitrate.core.rows.CressidaInk.entries.forEach { i -> FilterChip(selected = display.ink == i, onClick = { save(display.copy(ink = i)) }, label = { Text(i.label.text()) }) }
                        }
                        TextButton(onClick = { colouring = true }) { Text(stringResource(Res.string.customize_sheet_ink_colour, display.inkColourLabel())) }
                    }
                    if (entry != null) {
                        HorizontalDivider()
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { vm.move(entry.id, -1) }) { Text(stringResource(Res.string.customize_sheet_move_up)) }
                            TextButton(onClick = { vm.move(entry.id, 1) }) { Text(stringResource(Res.string.customize_sheet_move_down)) }
                            TextButton(onClick = { renaming = true }) { Text(stringResource(Res.string.customize_sheet_rename)) }
                        }
                        TextButton(onClick = { vm.setHidden(entry.id, true); onDismiss() }) { Text(stringResource(Res.string.customize_sheet_hide_row)) }
                    }
                    if (display != row.defaultDisplay.normalized()) TextButton(onClick = { save(row.defaultDisplay.normalized()) }) { Text(stringResource(Res.string.customize_sheet_reset_row)) }
                } else if (tab == 1) {
                    TextButton(onClick = { editingRows = true }) { Text(stringResource(Res.string.customize_sheet_edit_rows)) }
                } else {
                    EverywhereSection(actions, onDismiss)
                }
            }
        }
    }
}

@Composable
private fun SwitchLine(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.labelled(title))
    }
}
