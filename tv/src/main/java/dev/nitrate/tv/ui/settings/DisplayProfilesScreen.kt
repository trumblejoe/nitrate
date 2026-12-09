package dev.nitrate.tv.ui.settings

import dev.nitrate.core.words.Words
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.backup.Difference
import dev.nitrate.core.pages.DisplayProfile
import dev.nitrate.core.pages.DisplayProfiles
import dev.nitrate.core.pages.MenuStops
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.home.MenuActions
import dev.nitrate.tv.ui.home.MenuCatalog
import dev.nitrate.tv.ui.home.menuCatalog
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.pages.rememberCustomPages
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What importing [from]'s radial menu would change, spot by spot. */
internal fun dialDifferences(current: List<String?>, from: List<String?>, catalog: MenuCatalog, emptySpot: String, radialMenu: String, spot: (Int) -> String): List<Difference> =
    (0 until maxOf(current.size, from.size)).mapNotNull { i ->
        val a = current.getOrNull(i)?.let { catalog.entries[it]?.label } ?: emptySpot
        val b = from.getOrNull(i)?.let { catalog.entries[it]?.label } ?: emptySpot
        if (a == b) null else Difference(Words.plain(radialMenu), Words.plain(spot(i)), Words.plain(a), Words.plain(b))
    }

/**
 * Settings → Display profile: which profile this TV uses, starting a new one (from a built-in
 * one, which always asks for a name so the built-ins never change, or from one of yours), renaming
 * or deleting one, and taking just the radial menu from another profile.
 */
@Composable
fun DisplayProfilesScreen(container: AppContainer) {
    val user = container.server.userId ?: return
    val store = container.displaySettings
    val scope = rememberCoroutineScope()
    val mine by store.profiles(user).collectAsState(emptyList())
    val active by store.activeProfile(user).collectAsState(store.deviceKind.builtInId)
    var naming by remember { mutableStateOf<Pair<String, String>?>(null) } // (start from, suggested name)
    var renaming by remember { mutableStateOf<DisplayProfile?>(null) }
    var importing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val context = LocalContext.current
    val activeName = (DisplayProfiles.BUILT_IN + mine).firstOrNull { it.id == active }?.name ?: "?"
    val onBuiltIn = DisplayProfiles.isBuiltIn(active)

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(Modifier.padding(bottom = 12.dp).widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.display_profiles_title), style = MaterialTheme.typography.headlineMedium)
                Text(
                    if (onBuiltIn) stringResource(R.string.display_profiles_this_tv_built_in, activeName) else stringResource(R.string.display_profiles_this_tv, activeName),
                    style = MaterialTheme.typography.titleMedium,
                )
                status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            }
        }
        if (mine.isNotEmpty()) item { Section(stringResource(R.string.display_profiles_yours)) }
        items(mine, key = { "mine:" + it.id }) { p ->
            ListItem(
                selected = p.id == active,
                onClick = { container.childTime.leave { scope.launch { store.useProfile(user, p.id); status = context.getString(R.string.display_profiles_now_uses, p.name) } } },
                headlineContent = { Text(p.name) },
                supportingContent = if (p.id == active) { { Text(stringResource(R.string.display_profiles_in_use)) } } else null,
                modifier = Modifier.widthIn(max = 760.dp).then(if (p.id == mine.first().id) Modifier.focusRequester(first) else Modifier),
            )
        }
        if (!onBuiltIn) {
            item { Section(stringResource(R.string.display_profiles_this_profile)) }
            item { Action(stringResource(R.string.display_profiles_rename_action, activeName)) { renaming = mine.firstOrNull { it.id == active } } }
            item { Action(stringResource(R.string.display_profiles_import_action)) { importing = true } }
            item {
                Action(stringResource(R.string.display_profiles_delete_action, activeName), stringResource(R.string.display_profiles_delete_action_detail)) { deleting = true }
            }
        }
        item { Section(stringResource(R.string.display_profiles_start_new)) }
        items(DisplayProfiles.BUILT_IN + mine, key = { "from:" + it.id }) { p ->
            val builtIn = DisplayProfiles.isBuiltIn(p.id)
            ListItem(
                selected = false,
                onClick = { naming = p.id to if (builtIn) "" else context.getString(R.string.display_profiles_copy_name, p.name) },
                headlineContent = { Text(if (builtIn) stringResource(R.string.display_profiles_from_built_in, p.name) else stringResource(R.string.display_profiles_copy_of, p.name)) },
                modifier = Modifier.widthIn(max = 760.dp).then(if (mine.isEmpty() && p.id == DisplayProfiles.BUILT_IN.first().id) Modifier.focusRequester(first) else Modifier),
            )
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    naming?.let { (from, suggested) ->
        NameDialog(stringResource(R.string.display_profiles_name_new), suggested, onDismiss = { naming = null }) { name ->
            container.childTime.leave { scope.launch { store.createProfile(user, name, from); naming = null; status = context.getString(R.string.display_profiles_now_uses, name) } }
        }
    }
    renaming?.let { p ->
        NameDialog(stringResource(R.string.display_profiles_rename_title), p.name, onDismiss = { renaming = null }) { name ->
            scope.launch { store.renameProfile(user, p.id, name); renaming = null }
        }
    }
    if (deleting) {
        val confirm = remember { FocusRequester() }
        TvDialog({ deleting = false }) {
            Text(stringResource(R.string.display_profiles_delete_title, activeName), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.display_profiles_delete_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
            ListItem(selected = false, onClick = { deleting = false }, headlineContent = { Text(stringResource(R.string.display_profiles_keep)) }, modifier = Modifier.focusRequester(confirm))
            ListItem(selected = false, onClick = { val n = activeName; scope.launch { store.deleteProfile(user, active); deleting = false; status = context.getString(R.string.display_profiles_deleted, n) } }, headlineContent = { Text(stringResource(R.string.display_profiles_delete)) })
        }
        LaunchedEffect(Unit) { runCatching { confirm.requestFocus() } }
    }
    if (importing) {
        DialImport(container, user, mine.filter { it.id != active }, onDone = { msg -> importing = false; msg?.let { status = it } })
    }
}

@Composable
private fun Section(title: String) =
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))

@Composable
private fun Action(label: String, detail: String? = null, onClick: () -> Unit) = ListItem(
    selected = false,
    onClick = onClick,
    headlineContent = { Text(label) },
    supportingContent = detail?.let { { Text(it) } },
    modifier = Modifier.widthIn(max = 760.dp),
)

/** Asks for a profile name; a name is required. */
@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val field = remember { FocusRequester() }
    TvDialog(onDismiss) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        TvTextField(name, { name = it }, placeholder = stringResource(R.string.display_profiles_name_placeholder), modifier = Modifier.focusRequester(field))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = name.isNotBlank(), onClick = { onSave(name.trim()) }) { Text(stringResource(R.string.display_profiles_save)) }
            OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.display_profiles_cancel)) }
        }
    }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
}

/** Picks a profile, shows how its radial menu differs from this one's, and copies just that. */
@Composable
private fun DialImport(container: AppContainer, user: String, others: List<DisplayProfile>, onDone: (String?) -> Unit) {
    val store = container.displaySettings
    val scope = rememberCoroutineScope()
    val libraries = dev.nitrate.tv.ui.home.rememberLibraries(container)
    val pages = rememberCustomPages(container)
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    val catalog = remember(libraries, pages) { menuCatalog(resources, libraries, pages, MenuActions(), current = "") }
    var chosen by remember { mutableStateOf<Pair<DisplayProfile, List<String?>>?>(null) }
    val first = remember { FocusRequester() }
    val current by store.prefs(user).collectAsState(null)
    val context = LocalContext.current

    val pick = chosen
    val now = current
    if (pick != null && now != null) {
        val mineDial = MenuStops.arrange(now.tvDialStops, catalog.entries.keys, catalog.defaults)
        DifferencesPanel(
            intro = stringResource(R.string.display_profiles_import_from, pick.first.name),
            differences = dialDifferences(mineDial, pick.second, catalog, stringResource(R.string.display_profiles_empty_spot), stringResource(R.string.display_profiles_radial_menu)) { spotName(resources, it, dial = true) },
            onApply = {
                scope.launch {
                    store.savePrefs(user, store.prefs(user).first().copy(tvDialStops = pick.second))
                    onDone(context.getString(R.string.display_profiles_imported, pick.first.name))
                }
            },
            onBack = { chosen = null },
        )
        return
    }
    TvDialog({ onDone(null) }) {
        Text(stringResource(R.string.display_profiles_import_title), style = MaterialTheme.typography.headlineSmall)
        if (others.isEmpty()) Text(stringResource(R.string.display_profiles_no_others), color = MaterialTheme.colorScheme.onSurfaceVariant)
        others.forEachIndexed { i, p ->
            ListItem(
                selected = false,
                onClick = {
                    scope.launch {
                        val theirs = store.prefsOf(user, p.id).first().tvDialStops
                        chosen = p to MenuStops.arrange(theirs, catalog.entries.keys, catalog.defaults)
                    }
                },
                headlineContent = { Text(p.name) },
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
            )
        }
        ListItem(selected = false, onClick = { onDone(null) }, headlineContent = { Text(stringResource(R.string.display_profiles_cancel)) }, modifier = if (others.isEmpty()) Modifier.focusRequester(first) else Modifier)
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}
