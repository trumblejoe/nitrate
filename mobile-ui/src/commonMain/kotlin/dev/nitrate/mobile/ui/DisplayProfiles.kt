package dev.nitrate.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.core.pages.DisplayProfile
import dev.nitrate.core.pages.DisplayProfiles
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.display_profiles_built_in
import dev.nitrate.mobile.ui.res.display_profiles_copy
import dev.nitrate.mobile.ui.res.display_profiles_copy_name
import dev.nitrate.mobile.ui.res.display_profiles_delete
import dev.nitrate.mobile.ui.res.display_profiles_delete_everywhere
import dev.nitrate.mobile.ui.res.display_profiles_delete_text
import dev.nitrate.mobile.ui.res.display_profiles_delete_title
import dev.nitrate.mobile.ui.res.display_profiles_keep
import dev.nitrate.mobile.ui.res.display_profiles_more
import dev.nitrate.mobile.ui.res.display_profiles_name_hint
import dev.nitrate.mobile.ui.res.display_profiles_name_new
import dev.nitrate.mobile.ui.res.display_profiles_rename
import dev.nitrate.mobile.ui.res.display_profiles_rename_title
import dev.nitrate.mobile.ui.res.display_profiles_row
import dev.nitrate.mobile.ui.res.display_profiles_save
import dev.nitrate.mobile.ui.res.display_profiles_title
import dev.nitrate.mobile.ui.res.display_profiles_used_here
import dev.nitrate.mobile.ui.res.display_profiles_yours
import org.jetbrains.compose.resources.stringResource

/** Settings → Display: which display profile this device uses, and managing profiles. */
@Composable
fun DisplayProfileRow(actions: AppActions) {
    val user = actions.server.userId ?: return
    val store = actions.container.displaySettings
    val mine by store.profiles(user).collectAsState(emptyList())
    val active by store.activeProfile(user).collectAsState(store.deviceKind.builtInId)
    var open by remember { mutableStateOf(false) }
    val name = (DisplayProfiles.BUILT_IN + mine).firstOrNull { it.id == active }?.name ?: "?"
    ListItem(
        modifier = Modifier.clickable { open = true },
        headlineContent = { Text(stringResource(Res.string.display_profiles_row, name)) },
        supportingContent = if (DisplayProfiles.isBuiltIn(active)) ({ Text(stringResource(Res.string.display_profiles_built_in)) }) else null,
        trailingContent = { Text("›", color = MaterialTheme.colorScheme.primary) },
    )
    if (open) DisplayProfilesDialog(actions, user, mine, active) { open = false }
}

@Composable
private fun DisplayProfilesDialog(actions: AppActions, user: String, mine: List<DisplayProfile>, active: String, onDismiss: () -> Unit) {
    val store = actions.container.displaySettings
    val scope = rememberCoroutineScope()
    var naming by remember { mutableStateOf<Pair<String, String>?>(null) } // (start from, suggested name)
    var renaming by remember { mutableStateOf<DisplayProfile?>(null) }
    var deleting by remember { mutableStateOf<DisplayProfile?>(null) }

    deleting?.let { p ->
        NitrateDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(Res.string.display_profiles_delete_title, p.name)) },
            text = { Text(stringResource(Res.string.display_profiles_delete_text)) },
            confirmButton = { TextButton(onClick = { scope.launch { store.deleteProfile(user, p.id); deleting = null } }) { Text(stringResource(Res.string.display_profiles_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(Res.string.display_profiles_keep)) } },
        )
        return
    }
    naming?.let { (from, suggested) ->
        NameDialog(stringResource(Res.string.display_profiles_name_new), suggested, onDismiss = { naming = null }) { n ->
            actions.container.childTime.leave { scope.launch { store.createProfile(user, n, from); naming = null; onDismiss() } }
        }
        return
    }
    renaming?.let { p ->
        NameDialog(stringResource(Res.string.display_profiles_rename_title), p.name, onDismiss = { renaming = null }) { n -> scope.launch { store.renameProfile(user, p.id, n); renaming = null } }
        return
    }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.display_profiles_title)) },
        text = {
            FadingLazyColumn(Modifier.heightIn(max = 460.dp)) {
                if (mine.isNotEmpty()) item { Label(stringResource(Res.string.display_profiles_yours)) }
                items(mine, key = { "mine:" + it.id }) { p ->
                    var menu by remember { mutableStateOf(false) }
                    val copyName = stringResource(Res.string.display_profiles_copy_name, p.name)
                    ListItem(
                        modifier = Modifier.clickable { actions.container.childTime.leave { scope.launch { store.useProfile(user, p.id); onDismiss() } } },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { if (p.id == active) Icon(Icons.Default.Check, stringResource(Res.string.display_profiles_used_here), tint = accentColor()) },
                        headlineContent = { Text(p.name) },
                        trailingContent = {
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(Res.string.display_profiles_more)) }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(Res.string.display_profiles_rename)) }, onClick = { menu = false; renaming = p })
                                    DropdownMenuItem(text = { Text(stringResource(Res.string.display_profiles_copy)) }, onClick = { menu = false; naming = p.id to copyName })
                                    DropdownMenuItem(text = { Text(stringResource(Res.string.display_profiles_delete_everywhere)) }, onClick = { menu = false; deleting = p })
                                }
                            }
                        },
                    )
                }
                item { Label(stringResource(Res.string.display_profiles_built_in)) }
                items(DisplayProfiles.BUILT_IN, key = { "builtin:" + it.id }) { p ->
                    ListItem(
                        modifier = Modifier.clickable { naming = p.id to "" },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { if (p.id == active) Icon(Icons.Default.Check, stringResource(Res.string.display_profiles_used_here), tint = accentColor()) },
                        headlineContent = { Text(p.name) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}

@Composable
private fun Label(text: String) =
    Text(text, style = MaterialTheme.typography.labelLarge, color = accentColor(), modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text(stringResource(Res.string.display_profiles_name_hint)) })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(Res.string.display_profiles_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
