package dev.raven.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.raven.android.viewmodel.RowsViewModel
import dev.raven.android.words.text
import dev.raven.core.pages.BrowseOptions
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowPick
import dev.raven.core.rows.RowSize
import dev.raven.core.rows.RowStyle
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.customize_look
import dev.raven.mobile.ui.res.customize_more_views
import dev.raven.mobile.ui.res.customize_sheet_full_list
import dev.raven.mobile.ui.res.customize_sheet_ink
import dev.raven.mobile.ui.res.customize_sheet_ink_colour
import dev.raven.mobile.ui.res.customize_sheet_lines_join
import dev.raven.mobile.ui.res.customize_sheet_pattern
import dev.raven.mobile.ui.res.customize_sheet_show_details
import dev.raven.mobile.ui.res.customize_sheet_show_logo
import dev.raven.mobile.ui.res.customize_sheet_show_overview
import dev.raven.mobile.ui.res.customize_sheet_show_ratings
import dev.raven.mobile.ui.res.customize_sheet_size
import dev.raven.mobile.ui.res.customize_sheet_titles_under
import dev.raven.mobile.ui.res.customize_sheet_view
import org.jetbrains.compose.resources.stringResource

/** The page a row is on, for Customize: its name, its rows, and the library it's in. */
class PagePanel(val title: String, val vm: RowsViewModel, val libraryId: String?)

/** Provided by each page of rows (Home, a library, your own pages), so a row's header opens Customize. */
val LocalPagePanel = compositionLocalOf<PagePanel?> { null }

/**
 * A library's full list showing (its All tab, or the list of a library without Recommended), for
 * Customize: its [title], the library, and the list's own options (its view among them).
 */
class ListPanel(val title: String, val libraryId: String, val vm: dev.raven.android.viewmodel.BrowseViewModel)

/**
 * This page's part for a library's full list: View (the list showing, saved with its sort and
 * filters under its own key, as the bar's View pill once did), and with Composition or Collage chosen,
 * this list's own pattern or lines.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ListSections(list: ListPanel, onChange: (name: String, detail: String?, change: (BrowseOptions) -> BrowseOptions) -> Unit) {
    val state by list.vm.state.collectAsStateWithLifecycle()
    // TV-only views (Bouncing box…) show as Posters here, as the list draws them.
    var all by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val view = state.options.view.let { if (it.tvOnly) dev.raven.core.pages.BrowseView.GRID else it }
    Text(stringResource(Res.string.customize_sheet_view), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        dev.raven.core.pages.BrowseView.choices(tv = false, view, all).forEach { v ->
            val name = v.label.text()
            FilterChip(selected = view == v, onClick = { onChange(name, null) { it.copy(view = v) } }, label = { Text(name) })
        }
        if (!all) FilterChip(selected = false, onClick = { all = true }, label = { Text(stringResource(Res.string.customize_more_views)) })
    }
    // This list's own pattern and lines, as its view.
    if (view == dev.raven.core.pages.BrowseView.COMPOSITION) {
        Text(stringResource(Res.string.customize_sheet_pattern), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.raven.core.pages.Composition.entries.forEach { c ->
                val name = c.label.text()
                val detail = c.note.text()
                FilterChip(selected = state.options.composition == c, onClick = { onChange(name, detail) { it.copy(composition = c) } }, label = { Text(name) })
            }
        }
        Text(state.options.composition.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (view == dev.raven.core.pages.BrowseView.COLLAGE) {
        Text(stringResource(Res.string.customize_sheet_lines_join), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.raven.core.pages.CollageLines.entries.forEach { l ->
                val name = l.label.text()
                val detail = l.note.text()
                FilterChip(selected = state.options.collageLines == l, onClick = { onChange(name, detail) { it.copy(collageLines = l) } }, label = { Text(name) })
            }
        }
        Text(state.options.collageLines.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    // This list's bar: pinned, or scrolling away with the posters.
    Text(stringResource(Res.string.customize_sheet_full_list), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        dev.raven.core.pages.GridLayout.entries.forEach { g ->
            val name = g.label.text()
            val detail = g.phoneDetail.text()
            FilterChip(selected = state.options.gridLayout == g, onClick = { onChange(name, detail) { it.copy(gridLayout = g) } }, label = { Text(name) })
        }
    }
    Text(state.options.gridLayout.phoneDetail.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * What a row's look is made of: its style (the ready-made looks first), its size and what's written. [current]: the look
 * chosen here (null: none of its own, which [first]'s chip says); [base]: what a change starts from. [onChange] gets the
 * new look and what the change is called.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun RowLookControls(current: RowDisplay?, base: RowDisplay, first: @Composable () -> Unit = {}, onChange: (RowDisplay, String) -> Unit) {
    var colouring by remember { mutableStateOf(false) }
    val ink = stringResource(Res.string.customize_sheet_ink)
    if (colouring) InkColourDialog(base, onSave = { onChange(it, ink); colouring = false }, onDismiss = { colouring = false })
    val pick = current?.let { RowPick.matching(it) }
    Text(stringResource(Res.string.customize_look), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        first()
        RowPick.entries.forEach { p ->
            val name = p.label.text()
            FilterChip(selected = pick == p, onClick = { onChange(p.apply(base), name) }, label = { Text(name) })
        }
        RowStyle.choices.filter { it != RowStyle.POSTER && it != RowStyle.WIDE }.forEach { s ->
            val name = s.label.text()
            FilterChip(selected = current?.style == s, onClick = { onChange(base.copy(style = s, cards = true), name) }, label = { Text(name) })
        }
    }
    val prefs = LocalDisplayPrefs.current
    val by = dev.raven.core.pages.ShownBy
    if (!base.cardsHidden) {
        Text(stringResource(Res.string.customize_sheet_size), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RowSize.entries.forEach { s ->
                val name = s.label.text()
                FilterChip(selected = base.size == s, onClick = { onChange(base.copy(size = s), name) }, label = { Text(name) })
            }
        }
        if (base.style == RowStyle.POSTER || (base.style == RowStyle.WIDE && !base.logoCards)) {
            val name = stringResource(Res.string.customize_sheet_titles_under)
            SwitchLine(name, by.titles(prefs)?.text(), base.showTitles) { onChange(base.copy(showTitles = it), name) }
        }
    } else {
        // One title at a time: what its caption shows (Information is the base; this only hides more).
        @Composable
        fun part(name: String, by: String?, on: Boolean, change: dev.raven.core.rows.ShowcaseOptions.(Boolean) -> dev.raven.core.rows.ShowcaseOptions) =
            SwitchLine(name, by, on) { onChange(base.copy(showcase = base.showcase.change(it)), name) }
        part(stringResource(Res.string.customize_sheet_show_logo), by.logos(prefs)?.text(), base.showcase.showLogo) { copy(showLogo = it) }
        part(stringResource(Res.string.customize_sheet_show_details), null, base.showcase.showDetails) { copy(showDetails = it) }
        part(stringResource(Res.string.customize_sheet_show_ratings), by.ratings(prefs)?.text(), base.showcase.showRatings) { copy(showRatings = it) }
        part(stringResource(Res.string.customize_sheet_show_overview), by.overview(prefs)?.text(), base.showcase.showOverview) { copy(showOverview = it) }
    }
    if (base.style == RowStyle.CRESSIDA) {
        Text(ink, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShortChips(dev.raven.core.rows.CressidaInk.entries, dev.raven.core.rows.CressidaInk.RECOMMENDED, base.ink, { it.label.text() }) { onChange(base.copy(ink = it), ink) }
        }
        TextButton(onClick = { colouring = true }) { Text(stringResource(Res.string.customize_sheet_ink_colour, base.inkColourLabel())) }
    }
}

/** A switch among chips, the whole line one thing to tap. */
@Composable
private fun SwitchLine(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
