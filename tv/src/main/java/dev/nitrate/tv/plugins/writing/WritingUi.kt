package dev.nitrate.tv.plugins.writing

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.tv.material3.ListItem
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.core.plugins.PlaybackControls
import dev.nitrate.core.plugins.current
import dev.nitrate.core.plugins.settings
import dev.nitrate.core.plugins.update
import dev.nitrate.core.writing.WritingPlugin
import dev.nitrate.core.writing.WritingSettings
import dev.nitrate.tv.plugins.core.PlayerPanel
import dev.nitrate.tv.plugins.core.PluginContext
import dev.nitrate.tv.plugins.core.ScreenPlugin
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/** TV screens for [WritingPlugin]: a pane beside the video (Ctrl+E) and a full page from Home. */
object WritingUi : PlayerPanel, ScreenPlugin {
    override val pluginId = WritingPlugin.id
    override val panelLabel = R.string.writing_panel_label
    override val shortcut = Key.E
    override val screenLabel = R.string.writing_screen_label

    @Composable
    private fun Editor(context: PluginContext, playback: PlaybackControls?, modifier: Modifier) {
        val settings by context.store.settings(pluginId, WritingSettings()).collectAsState(WritingSettings())
        val account by context.container.account.collectAsState()
        val scope = rememberCoroutineScope()
        WritingEditor(
            context.container.writing, settings.backupToServer, playback, modifier, shared = context.container.sharedWriting, selfName = account?.name, typingHelp = settings.typingHelp,
            writingSync = context.container.writingSync,
            playFrom = context.playFrom,
            findItem = { id -> runCatching { context.server.getItem(id) }.getOrNull() },
            settings = settings,
            speech = context.container.speech,
            userId = context.container.server.userId,
            accountKey = context.container.server.currentAccountKey.orEmpty(),
            fadeInSignIn = context.container.fadeInSignIn,
            opensInFadeIn = { context.store.current(pluginId, WritingSettings()).opensInFadeIn },
            onOpensInFadeIn = { on -> scope.launch { context.store.update(pluginId, WritingSettings()) { it.copy(opensInFadeIn = on) } } },
            copies = context.container.fadeInCopies,
            onFollowsFadeIn = { on -> scope.launch { context.store.update(pluginId, WritingSettings()) { it.copy(followsFadeIn = on) } } },
        )
    }

    @Composable
    override fun Panel(context: PluginContext, playback: PlaybackControls, modifier: Modifier) =
        Editor(context, playback, modifier)

    @Composable
    override fun Screen(context: PluginContext) = Editor(context, null, Modifier.fillMaxSize())

    override val settings: (@Composable (PluginContext) -> Unit) = { context ->
        val s by context.store.settings(pluginId, WritingSettings()).collectAsState(WritingSettings())
        val scope = rememberCoroutineScope()
        ListItem(
            selected = false,
            onClick = { scope.launch { context.store.update(pluginId, WritingSettings()) { it.copy(backupToServer = !it.backupToServer) } } },
            headlineContent = { Text(stringResource(R.string.writing_ui_backup_to_server)) },
            trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = s.backupToServer, onCheckedChange = null) },
        )
        ListItem(
            selected = false,
            onClick = { scope.launch { context.store.update(pluginId, WritingSettings()) { it.copy(typingHelp = !it.typingHelp) } } },
            headlineContent = { Text(stringResource(R.string.writing_ui_typing_help)) },
            supportingContent = { Text(stringResource(R.string.writing_ui_typing_help_note)) },
            trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = s.typingHelp, onCheckedChange = null) },
        )
        ListItem(
            selected = false,
            onClick = { scope.launch { context.store.update(pluginId, WritingSettings()) { it.copy(spellCheck = !it.spellCheck) } } },
            headlineContent = { Text(stringResource(R.string.writing_ui_spell_check)) },
            supportingContent = { Text(stringResource(R.string.writing_ui_spell_check_note)) },
            trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = s.spellCheck, onCheckedChange = null) },
        )
        ListItem(
            selected = false,
            onClick = {
                scope.launch {
                    context.store.update(pluginId, WritingSettings()) {
                        it.copy(pdfPaper = dev.nitrate.core.writing.ScreenplayPdf.Paper.entries[(it.pdfPaper.ordinal + 1) % dev.nitrate.core.writing.ScreenplayPdf.Paper.entries.size])
                    }
                }
            },
            headlineContent = { Text(stringResource(R.string.writing_ui_pdf_paper)) },
            trailingContent = {
                Text(stringResource(if (s.pdfPaper == dev.nitrate.core.writing.ScreenplayPdf.Paper.A4) R.string.writing_ui_pdf_paper_a4 else R.string.writing_ui_pdf_paper_letter))
            },
        )
        ListItem(
            selected = false,
            onClick = { scope.launch { context.store.update(pluginId, WritingSettings()) { it.copy(pdfSceneNumbers = !it.pdfSceneNumbers) } } },
            headlineContent = { Text(stringResource(R.string.writing_ui_pdf_scene_numbers)) },
            supportingContent = { Text(stringResource(R.string.writing_ui_pdf_scene_numbers_note)) },
            trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = s.pdfSceneNumbers, onCheckedChange = null) },
        )
        ListItem(
            selected = false,
            onClick = { scope.launch { context.store.update(pluginId, WritingSettings()) { it.copy(pdfContinueds = !it.pdfContinueds) } } },
            headlineContent = { Text(stringResource(R.string.writing_ui_pdf_continueds)) },
            supportingContent = { Text(stringResource(R.string.writing_ui_pdf_continueds_note)) },
            trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = s.pdfContinueds, onCheckedChange = null) },
        )
        // Which accounts' scripts sync with their server (this TV only; Primary by default).
        val shared = context.container.sharedWriting
        var refresh by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0) }
        val options by androidx.compose.runtime.produceState(emptyList<dev.nitrate.android.writing.SharedWriting.SyncOption>(), refresh) {
            value = runCatching { shared.syncOptions() }.getOrDefault(emptyList())
        }
        val available by shared.available.collectAsState(false)
        if (!available) Text(
            stringResource(R.string.writing_ui_sync_requires_companion),
            style = androidx.tv.material3.MaterialTheme.typography.bodySmall,
        )
        options.forEach { o ->
            ListItem(
                selected = false,
                onClick = {
                    shared.setSync(o.account.key, !o.on)
                    refresh++
                    scope.launch { runCatching { shared.autoSync() } }
                },
                headlineContent = { Text(stringResource(R.string.writing_ui_sync_with, o.account.serverName, o.account.userName)) },
                supportingContent = { Text(if (o.primary) stringResource(R.string.writing_ui_primary_server) else stringResource(R.string.writing_ui_another_server)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = o.on, onCheckedChange = null) },
            )
        }
    }
}

/** Every plugin's TV screens. */
val TV_PLUGIN_UI: List<dev.nitrate.tv.plugins.core.TvPluginUi> = listOf(dev.nitrate.tv.plugins.previousepisode.PreviousEpisodeUi, WritingUi)
