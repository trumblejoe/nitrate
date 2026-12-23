package dev.nitrate.tv.ui.pages

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.words.text
import dev.nitrate.core.pages.LayoutPreset
import dev.nitrate.core.pages.PageLook
import dev.nitrate.core.pages.SavedLayout
import dev.nitrate.core.pages.SavedLayouts
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.rows.newId
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The user's saved layouts, by name, as they change. */
@Composable
internal fun rememberSavedLayouts(container: AppContainer): List<SavedLayout> {
    val user = container.server.userId
    val flow = remember(user) { user?.let { u -> container.displaySettings.entriesStartingWith(u, SavedLayouts.PREFIX).map { SavedLayouts.read(it) } } ?: flowOf(emptyList()) }
    return flow.collectAsState(emptyList()).value
}

/** Saves [layout] (one with its id is replaced), or with [delete] removes it; outlives the dialog that asked. */
private fun AppContainer.keepLayout(layout: SavedLayout, delete: Boolean = false) {
    val user = server.userId ?: return
    saveScope.launch { displaySettings.saveEntry(user, SavedLayouts.entry(layout.id), if (delete) null else SavedLayouts.encode(layout)) }
}

/** What a full [look] is called: the user's own name for it, a built-in one's, or "Your own" once fine-tuned. */
@Composable
internal fun layoutName(saved: List<SavedLayout>, look: PageLook): String =
    SavedLayouts.matching(saved, look)?.name ?: LayoutPreset.matching(look)?.label?.text() ?: stringResource(R.string.customize_panel_your_own)

/** Asks a dialog's [target] to take focus until its window is up. */
@Composable
private fun FocusWhenUp(target: FocusRequester, key: Any? = Unit) = LaunchedEffect(key) {
    repeat(12) {
        kotlinx.coroutines.android.awaitFrame()
        if (runCatching { target.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        kotlinx.coroutines.delay(30)
    }
}

/**
 * The Look list: the user's saved layouts, then the built-in ones. OK on one applies it ([onPick]) and
 * the list stays, so the page beside it shows each as it's tried; Back closes. Under them, saving the
 * layout in use ([look]) under a name, and renaming or deleting saved ones.
 */
@Composable
internal fun LayoutPicker(container: AppContainer, look: PageLook, onPick: (PageLook) -> Unit, onDismiss: () -> Unit) {
    val saved = rememberSavedLayouts(container)
    var saving by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    // The one in use takes focus as the list opens, else the first.
    val start = SavedLayouts.matching(saved, look)?.id ?: LayoutPreset.matching(look)?.name ?: saved.firstOrNull()?.id ?: LayoutPreset.entries.first().name
    // The heading comes back into view with the first line (its own focus only just shows the line).
    val heading = remember { BringIntoViewRequester() }
    val aboveHeading = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.geometry.Rect(0f, -40.dp.toPx(), 1f, 32.dp.toPx()) }
    val scope = rememberCoroutineScope()
    val topLine = saved.firstOrNull()?.id ?: LayoutPreset.entries.first().name
    fun line(id: String) = Modifier
        .then(if (id == start) Modifier.focusRequester(first) else Modifier)
        .then(if (id == topLine) Modifier.onFocusChanged { if (it.isFocused) scope.launch { kotlinx.coroutines.android.awaitFrame(); heading.bringIntoView(aboveHeading) } } else Modifier)
    TvDialog(onDismiss) {
        Text(stringResource(R.string.customize_panel_look), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.bringIntoViewRequester(heading))
        if (saved.isNotEmpty()) {
            Group(stringResource(R.string.layout_picker_yours))
            saved.forEach { l ->
                Line(l.name, null, l.look == look, line(l.id)) { onPick(l.look) }
            }
            Group(stringResource(R.string.layout_picker_built_in))
        }
        LayoutPreset.entries.forEach { p ->
            Line(p.label.text(), p.detail.text(), p.look == look, line(p.name)) { onPick(p.look) }
        }
        ButtonLine { first ->
            OutlinedButton(onClick = { saving = true }, modifier = first) { Text(stringResource(R.string.layout_save_more)) }
            if (saved.isNotEmpty()) OutlinedButton(onClick = { managing = true }) { Text(stringResource(R.string.layout_manage_more)) }
        }
        // Again when a layout is saved or deleted from here: what had focus may have gone.
        FocusWhenUp(first, saved.map { it.id })
    }
    if (saving) SaveLayoutDialog(container, look, saved) { saving = false }
    if (managing) ManageLayouts(container, saved) { managing = false }
}

/**
 * Buttons under a list or a field: Down onto them always lands on the first (the nearest to the
 * middle of the wide line above would be the second). [content] gives the first button its focus.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonLine(content: @Composable (first: Modifier) -> Unit) {
    val first = remember { FocusRequester() }
    FlowRow(
        Modifier.padding(top = 10.dp).focusProperties { onEnter = { first.requestFocus() } }.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content(Modifier.focusRequester(first)) }
}

@Composable
private fun Group(title: String) =
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, start = 12.dp))

@Composable
private fun Line(name: String, detail: String?, inUse: Boolean, modifier: Modifier, onClick: () -> Unit) = ListItem(
    selected = inUse,
    onClick = onClick,
    headlineContent = { Text(name) },
    supportingContent = detail?.let { { Text(it) } },
    trailingContent = if (inUse) ({ Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(20.dp)) }) else null,
    modifier = modifier,
)

/** Names the layout in use and saves it; a name already in use asks before replacing that layout. */
@Composable
internal fun SaveLayoutDialog(container: AppContainer, look: PageLook, saved: List<SavedLayout>, onDone: () -> Unit) {
    var replacing by remember { mutableStateOf<SavedLayout?>(null) }
    LayoutNameDialog(
        title = stringResource(R.string.layout_save_title), initial = "", note = stringResource(R.string.layout_save_note),
        problem = { null }, onDismiss = onDone,
    ) { name ->
        val there = SavedLayouts.named(saved, name)
        if (there != null) replacing = there else { container.keepLayout(SavedLayout(newId(), name, look)); onDone() }
    }
    replacing?.let { l ->
        ConfirmChange(
            stringResource(R.string.layout_replace_title, l.name),
            listOf(stringResource(R.string.layout_replace_body)),
            action = stringResource(R.string.layout_replace),
            onConfirm = { container.keepLayout(l.copy(look = look)); onDone() },
            onDismiss = { replacing = null },
        )
    }
}

/** The saved layouts, to rename or delete one. */
@Composable
private fun ManageLayouts(container: AppContainer, saved: List<SavedLayout>, onDone: () -> Unit) {
    var editing by remember { mutableStateOf<SavedLayout?>(null) }
    var deleting by remember { mutableStateOf<SavedLayout?>(null) }
    val first = remember { FocusRequester() }
    TvDialog(onDone) {
        Text(stringResource(R.string.layout_manage_title), style = MaterialTheme.typography.headlineSmall)
        saved.forEachIndexed { i, l -> Line(l.name, null, false, if (i == 0) Modifier.focusRequester(first) else Modifier) { editing = l } }
        FocusWhenUp(first)
    }
    editing?.let { l ->
        val taken = stringResource(R.string.layout_name_taken)
        LayoutNameDialog(
            title = stringResource(R.string.layout_rename_title), initial = l.name, note = null,
            problem = { name -> taken.takeIf { SavedLayouts.named(saved, name, except = l.id) != null } },
            onDelete = { deleting = l }, onDismiss = { editing = null },
        ) { name -> container.keepLayout(l.copy(name = name)); onDone() }
    }
    deleting?.let { l ->
        ConfirmChange(
            stringResource(R.string.layout_delete_title, l.name),
            listOf(stringResource(R.string.layout_delete_body)),
            action = stringResource(R.string.layout_delete),
            onConfirm = { container.keepLayout(l, delete = true); onDone() },
            onDismiss = { deleting = null },
        )
    }
}

/** Asks for a layout's name: one is required, and neither a built-in look's nor one [problem] objects to. */
@Composable
private fun LayoutNameDialog(
    title: String, initial: String, note: String?, problem: (String) -> String?, onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null, onSave: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    val field = remember { FocusRequester() }
    val builtIn = LayoutPreset.entries.map { it.label.text() }
    val builtInTaken = stringResource(R.string.layout_name_built_in)
    val wrong = if (builtIn.any { it.equals(name.trim(), ignoreCase = true) }) builtInTaken else problem(name)
    TvDialog(onDismiss) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        TvTextField(name, { name = it }, placeholder = stringResource(R.string.layout_name_example), modifier = Modifier.focusRequester(field))
        wrong?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        ButtonLine { first ->
            Button(onClick = { if (name.isNotBlank() && wrong == null) onSave(name.trim()) }, modifier = first) { Text(stringResource(R.string.pages_save)) }
            if (onDelete != null) OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.layout_delete_more)) }
            OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
        FocusWhenUp(field)
    }
}
