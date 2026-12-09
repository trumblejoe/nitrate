package dev.nitrate.tv.ui.preroll

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.poetry.Poems
import dev.nitrate.core.preroll.PrerollPrefs
import dev.nitrate.core.preroll.PrerollScene
import dev.nitrate.core.preroll.PrerollSource
import dev.nitrate.core.preroll.PrerollStep
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.lists.TvDialog
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * Settings → While watching → Before it plays: whether anything plays before titles, for films and/or
 * episodes, and what: a verse (or a line of your own) on black, a scene, the server's intros, your own
 * pre-roll videos. Each verse and scene can be previewed.
 */
@Composable
fun PrerollSettingsScreen(container: AppContainer) {
    val prefs = LocalDisplayPrefs.current
    val pre = prefs.prerolls
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    val user = container.server.userId
    val profileName by remember(user) { user?.let { container.displaySettings.activeProfileName(it) } ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsState(null)
    val shipped = remember { shippedClips(context) }
    fun update(change: (PrerollPrefs) -> PrerollPrefs) {
        val u = container.server.userId ?: return
        scope.launch { container.displaySettings.savePrefs(u, prefs.copy(prerolls = change(prefs.prerolls))) }
    }
    var preview by remember { mutableStateOf<PrerollStep?>(null) }
    var choosingVideos by remember { mutableStateOf(false) }
    var addingLine by remember { mutableStateOf(false) }

    @Composable
    fun Toggle(label: String, detail: String?, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, flip: () -> Unit) = ListItem(
        selected = false, enabled = enabled, onClick = flip,
        headlineContent = { Text(label) }, supportingContent = detail?.let { { Text(it) } },
        trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) }, modifier = modifier,
    )
    @Composable
    fun Choice(label: String, detail: String?, value: String, enabled: Boolean = true, next: () -> Unit) = ListItem(
        selected = false, enabled = enabled, onClick = next,
        headlineContent = { Text(label) }, supportingContent = detail?.let { { Text(it) } },
        trailingContent = { Text("$value  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    @Composable
    fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))

    val live = pre.on
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.preroll_settings_title), style = MaterialTheme.typography.displaySmall)
                dev.nitrate.tv.ui.settings.ScopeTag(dev.nitrate.core.settings.SettingScope.PROFILE, profileName)
                Text(stringResource(R.string.preroll_settings_never_resuming),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { Toggle(stringResource(R.string.preroll_settings_play_first), null, pre.on, Modifier.focusRequester(first)) { update { it.copy(on = !it.on) } } }
        item { Toggle(stringResource(R.string.preroll_settings_before_films), null, pre.films, enabled = live) { update { it.copy(films = !it.films) } } }
        item { Toggle(stringResource(R.string.preroll_settings_before_episodes), stringResource(R.string.preroll_settings_before_episodes_detail), pre.episodes, enabled = live) { update { it.copy(episodes = !it.episodes) } } }

        item { Heading(stringResource(R.string.preroll_settings_on_black)) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ListItem(
                    selected = false, enabled = live, onClick = { update { it.copy(verses = !it.verses) } },
                    headlineContent = { Text(stringResource(R.string.preroll_settings_verse)) },
                    supportingContent = { Text(stringResource(R.string.preroll_settings_verse_detail, Poems.all.size)) },
                    trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = pre.verses, onCheckedChange = null) },
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { preview = PrerollStep.Verse(Poems.pick(kotlin.random.Random.Default)) }) { Text(stringResource(R.string.preroll_settings_preview)) }
            }
        }
        item { Choice(stringResource(R.string.preroll_settings_how_long), null, stringResource(R.string.preroll_settings_seconds, pre.verseSeconds), enabled = live) { update { it.copy(verseSeconds = listOf(8, 12, 16, 20).let { l -> l[(l.indexOf(it.verseSeconds) + 1).mod(l.size)] }) } } }
        itemsIndexed(pre.ownLines) { i, line ->
            ListItem(
                selected = false, enabled = live, onClick = { update { it.copy(ownLines = it.ownLines.filterIndexed { j, _ -> j != i }) } },
                headlineContent = { Text(line, maxLines = 2) }, supportingContent = { Text(stringResource(R.string.preroll_settings_your_line)) },
                trailingContent = { Text("✕", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        item {
            ListItem(
                selected = false, enabled = live, onClick = { addingLine = true },
                headlineContent = { Text(stringResource(R.string.preroll_settings_add_line)) },
                trailingContent = { Text("+", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }

        item { Heading(stringResource(R.string.preroll_settings_scene)) }
        item { Choice(stringResource(R.string.preroll_settings_how_long), null, stringResource(R.string.preroll_settings_seconds, pre.sceneSeconds), enabled = live) { update { it.copy(sceneSeconds = listOf(8, 12, 20, 30).let { l -> l[(l.indexOf(it.sceneSeconds) + 1).mod(l.size)] }) } } }
        items(PrerollScene.entries, key = { it.name }) { scene ->
            val hasClip = scene.clip in shipped
            val usable = hasClip || scene.drawn
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ListItem(
                    selected = false, enabled = live && usable,
                    onClick = { update { it.copy(scenes = if (scene in it.scenes) it.scenes - scene else it.scenes + scene) } },
                    headlineContent = { Text(scene.label.text()) },
                    supportingContent = { Text(when { hasClip -> stringResource(R.string.preroll_settings_scene_film, scene.detail.text()); scene.drawn -> stringResource(R.string.preroll_settings_scene_drawn, scene.detail.text()); else -> stringResource(R.string.preroll_settings_scene_needs_clip, scene.detail.text()) }) },
                    trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = scene in pre.scenes, onCheckedChange = null) },
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { preview = PrerollStep.Scene(scene) }, enabled = usable) { Text(stringResource(R.string.preroll_settings_preview)) }
            }
        }

        item { Heading(stringResource(R.string.preroll_settings_videos)) }
        item { Toggle(stringResource(R.string.preroll_settings_server_intros), stringResource(R.string.preroll_settings_server_intros_detail), pre.serverIntros, enabled = live) { update { it.copy(serverIntros = !it.serverIntros) } } }
        item { Choice(stringResource(R.string.preroll_settings_at_most), null, "${pre.maxIntros}", enabled = live && pre.serverIntros) { update { it.copy(maxIntros = it.maxIntros % 3 + 1) } } }
        item { Choice(stringResource(R.string.preroll_settings_own_videos), stringResource(R.string.preroll_settings_own_videos_detail), pre.ownVideos?.name ?: stringResource(R.string.preroll_settings_none), enabled = live) { choosingVideos = true } }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    preview?.let { step ->
        Dialog(onDismissRequest = { preview = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            PrerollScreen(listOf(step), pre) { preview = null }
        }
    }
    if (addingLine) {
        var text by remember { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        TvDialog(onDismiss = { addingLine = false }, width = 620) {
            Text(stringResource(R.string.preroll_settings_line_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.preroll_settings_line_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TvTextField(value = text, onValueChange = { text = it }, placeholder = stringResource(R.string.preroll_settings_line_placeholder), modifier = Modifier.focusRequester(focus))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val line = text.split(" / ").joinToString("\n") { it.trim() }.trim()
                    if (line.isNotEmpty()) update { it.copy(ownLines = it.ownLines + line) }
                    addingLine = false
                }) { Text(stringResource(R.string.preroll_settings_add)) }
                OutlinedButton(onClick = { addingLine = false }) { Text(stringResource(R.string.preroll_settings_cancel)) }
            }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        }
    }
    if (choosingVideos) {
        val sources by produceState<List<PrerollSource>?>(null) {
            val server = container.server
            val playlists = runCatching { server.playlists() }.getOrDefault(emptyList()).map { PrerollSource(it.id, it.name.orEmpty(), playlist = true) }
            val collections = runCatching { server.collections() }.getOrDefault(emptyList()).map { PrerollSource(it.id, it.name.orEmpty(), playlist = false) }
            value = playlists + collections
        }
        val focus = remember { FocusRequester() }
        TvDialog(onDismiss = { choosingVideos = false }, width = 620) {
            Text(stringResource(R.string.preroll_settings_own_videos), style = MaterialTheme.typography.headlineSmall)
            ListItem(selected = pre.ownVideos == null, onClick = { update { it.copy(ownVideos = null) }; choosingVideos = false }, headlineContent = { Text(stringResource(R.string.preroll_settings_none)) }, modifier = Modifier.focusRequester(focus))
            val list = sources
            if (list == null) Text(stringResource(R.string.preroll_settings_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else list.forEach { src ->
                ListItem(
                    selected = pre.ownVideos?.id == src.id,
                    onClick = { update { it.copy(ownVideos = src) }; choosingVideos = false },
                    headlineContent = { Text(src.name) },
                    supportingContent = { Text(if (src.playlist) stringResource(R.string.preroll_settings_playlist) else stringResource(R.string.preroll_settings_collection)) },
                )
            }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        }
    }
}
