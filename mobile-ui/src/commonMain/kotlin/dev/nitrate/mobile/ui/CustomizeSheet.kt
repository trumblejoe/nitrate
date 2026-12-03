package dev.nitrate.mobile.ui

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
import androidx.compose.material3.PrimaryTabRow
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
 * Customize, from a row's header: This row (its look, where it sits, its name, hiding it) and This
 * page (its rows). From a library's full list ([row] and [panel] null, [list] set: the top bar's
 * pencil) This page, with the list's View, and Everywhere: every library's choices and the display
 * profile's What's shown.
 * The page shows the changes as they're made.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CustomizeSheet(row: MediaRow?, panel: PagePanel?, actions: AppActions, onDismiss: () -> Unit, list: ListPanel? = null) {
    if (row != null && panel != null) RowCustomizeSheet(row, panel, actions, onDismiss)
    else NitrateSheet(onDismissRequest = onDismiss) {
        var tab by remember { mutableIntStateOf(0) }
        val libraryPage = list != null || panel?.libraryId != null
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text("Customize", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
            Text(if (tab == 0) list?.title ?: panel?.title.orEmpty() else "Every library, and your display profile", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            PrimaryTabRow(selectedTabIndex = tab) {
                NitrateTab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("This page") })
                NitrateTab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Everywhere") })
            }
            Column(Modifier.fillMaxWidth().fadingScroll().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (tab == 0) ListSections(list, actions, divider = false) { tab = 1 }
                else EverywhereSection(actions, libraryPage, onDismiss)
            }
        }
    }
}

/**
 * This page's section for a library's full list: View (the list showing, saved with its sort and
 * filters under its own key, as the bar's View pill once did). Collage's lines and Composition's
 * pattern are every library's, named here with the way to Everywhere ([onEverywhere]).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ListSections(list: ListPanel?, actions: AppActions, divider: Boolean, onEverywhere: () -> Unit) {
    if (list == null) return
    val state by list.vm.state.collectAsStateWithLifecycle()
    // TV-only views (Bouncing box…) show as Posters here, as the list draws them.
    val view = state.options.view.let { if (it.tvOnly) dev.nitrate.core.pages.BrowseView.GRID else it }
    if (divider) HorizontalDivider()
    Text("View", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        dev.nitrate.core.pages.BrowseView.entries.filterNot { it.tvOnly }.forEach { v ->
            FilterChip(selected = view == v, onClick = { list.vm.update { it.copy(view = v) } }, label = { Text(v.label) })
        }
    }
    if (view == dev.nitrate.core.pages.BrowseView.COLLAGE || view == dev.nitrate.core.pages.BrowseView.COMPOSITION) {
        val prefs = LocalDisplayPrefs.current
        val collage = view == dev.nitrate.core.pages.BrowseView.COLLAGE
        TextButton(onClick = onEverywhere) {
            Text((if (collage) "Lines join: ${prefs.collageLines.label}" else "Pattern: ${prefs.composition.label}") + " · every library's, in Everywhere")
        }
    }
}

/**
 * Everywhere: what reaches past this page, headed by how far. Every library (on a library's page):
 * Composition's pattern, Collage's lines and how the full list is laid out. Your display profile:
 * What's shown (its settings page).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun EverywhereSection(actions: AppActions, libraryPage: Boolean, onDismiss: () -> Unit) {
    val prefs = LocalDisplayPrefs.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun save(change: (dev.nitrate.core.pages.DisplayPrefs) -> dev.nitrate.core.pages.DisplayPrefs) {
        actions.server.userId?.let { u -> scope.launch { actions.container.displaySettings.savePrefs(u, change(prefs)) } }
    }
    if (libraryPage) {
        Text("Every library", style = MaterialTheme.typography.titleMedium, color = accentTextColor())
        Text("Composition's pattern", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.pages.Composition.entries.forEach { c ->
                FilterChip(selected = prefs.composition == c, onClick = { save { it.copy(composition = c) } }, label = { Text(c.label) })
            }
        }
        Text(prefs.composition.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Collage's lines join", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.pages.CollageLines.entries.forEach { l ->
                FilterChip(selected = prefs.collageLines == l, onClick = { save { it.copy(collageLines = l) } }, label = { Text(l.label) })
            }
        }
        Text("Full list", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.pages.GridLayout.entries.forEach { g ->
                FilterChip(selected = prefs.phoneGridLayout == g, onClick = { save { it.copy(phoneGridLayout = g) } }, label = { Text(g.label) })
            }
        }
        Text(prefs.phoneGridLayout.phoneDetail + ".", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
    }
    val user = actions.server.userId
    val profile by remember(user) { user?.let { actions.container.displaySettings.activeProfileName(it) } ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsStateWithLifecycle(null)
    Text("Your display profile" + (profile?.let { " “$it”" } ?: ""), style = MaterialTheme.typography.titleMedium, color = accentTextColor())
    TextButton(onClick = { onDismiss(); actions.nav.navigate(SettingsPageRoute(SettingsPage.SHOWN.name)) }) {
        Text("What's shown: ratings, year, runtime, end time, plots, logos…")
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
        var name by remember { mutableStateOf(vm.titleOf(entry)) }
        NitrateDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename row") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(entry.id, name); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }

    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text("Customize", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
            Text(when (tab) { 0 -> row.title; 1 -> panel.title; else -> "Every library, and your display profile" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            PrimaryTabRow(selectedTabIndex = tab) {
                NitrateTab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("This row") })
                NitrateTab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("This page") })
                NitrateTab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Everywhere") })
            }
            Column(Modifier.fillMaxWidth().fadingScroll().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (tab == 0) {
                    Text("Style", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RowStyle.choices.forEach { s -> FilterChip(selected = display.style == s, onClick = { save(display.copy(style = s, cards = true)) }, label = { Text(s.label) }) }
                    }
                    Text("Size", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RowSize.entries.forEach { s -> FilterChip(selected = display.size == s, onClick = { save(display.copy(size = s)) }, label = { Text(s.label) }) }
                    }
                    if (display.style == RowStyle.WIDE) SwitchLine("Show cards", null, display.cards) { save(display.copy(cards = it)) }
                    val prefs = LocalDisplayPrefs.current
                    val by = dev.nitrate.core.pages.ShownBy
                    if (display.style == RowStyle.POSTER || (display.style == RowStyle.WIDE && display.cards)) {
                        SwitchLine("Titles under pictures", by.titles(prefs), display.showTitles) { save(display.copy(showTitles = it)) }
                    }
                    if (display.cardsHidden) {
                        // One title at a time: what its caption shows (What's shown is the base; this only hides more).
                        fun showcase(change: dev.nitrate.core.rows.ShowcaseOptions.() -> dev.nitrate.core.rows.ShowcaseOptions) = save(display.copy(showcase = display.showcase.change()))
                        SwitchLine("Show logo", by.logos(prefs), display.showcase.showLogo) { showcase { copy(showLogo = it) } }
                        SwitchLine("Show details", null, display.showcase.showDetails) { showcase { copy(showDetails = it) } }
                        SwitchLine("Show ratings", by.ratings(prefs), display.showcase.showRatings) { showcase { copy(showRatings = it) } }
                        SwitchLine("Show overview", by.overview(prefs), display.showcase.showOverview) { showcase { copy(showOverview = it) } }
                    }
                    if (display.style == RowStyle.CRESSIDA) {
                        Text("Ink", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            dev.nitrate.core.rows.CressidaInk.entries.forEach { i -> FilterChip(selected = display.ink == i, onClick = { save(display.copy(ink = i)) }, label = { Text(i.label) }) }
                        }
                        TextButton(onClick = { colouring = true }) { Text("Ink colour: ${display.inkColourLabel()}") }
                    }
                    if (entry != null) {
                        HorizontalDivider()
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { vm.move(entry.id, -1) }) { Text("Move up") }
                            TextButton(onClick = { vm.move(entry.id, 1) }) { Text("Move down") }
                            TextButton(onClick = { renaming = true }) { Text("Rename") }
                        }
                        TextButton(onClick = { vm.setHidden(entry.id, true); onDismiss() }) { Text("Hide this row") }
                    }
                    if (display != row.defaultDisplay.normalized()) TextButton(onClick = { save(row.defaultDisplay.normalized()) }) { Text("Reset this row's look") }
                } else if (tab == 1) {
                    TextButton(onClick = { editingRows = true }) { Text("Edit rows") }
                } else {
                    EverywhereSection(actions, panel.libraryId != null, onDismiss)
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
