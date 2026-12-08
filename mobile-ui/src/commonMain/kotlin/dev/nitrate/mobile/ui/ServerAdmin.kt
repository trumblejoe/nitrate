package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.FilterChip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.core.admin.ActivityEntry
import dev.nitrate.core.admin.ServerSession
import dev.nitrate.core.admin.ServerTask
import dev.nitrate.core.admin.SessionCommand
import dev.nitrate.core.admin.TaskState
import dev.nitrate.core.admin.UserAccount
import dev.nitrate.core.admin.UserPermissions
import dev.nitrate.core.model.formatClock
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.save_failed
import dev.nitrate.mobile.ui.res.server_admin_activity_load_failed
import dev.nitrate.mobile.ui.res.server_admin_add
import dev.nitrate.mobile.ui.res.server_admin_add_done
import dev.nitrate.mobile.ui.res.server_admin_add_failed
import dev.nitrate.mobile.ui.res.server_admin_add_name
import dev.nitrate.mobile.ui.res.server_admin_add_password
import dev.nitrate.mobile.ui.res.server_admin_add_user
import dev.nitrate.mobile.ui.res.server_admin_back
import dev.nitrate.mobile.ui.res.server_admin_delete
import dev.nitrate.mobile.ui.res.server_admin_delete_failed
import dev.nitrate.mobile.ui.res.server_admin_delete_note
import dev.nitrate.mobile.ui.res.server_admin_delete_title
import dev.nitrate.mobile.ui.res.server_admin_delete_user
import dev.nitrate.mobile.ui.res.server_admin_deleted
import dev.nitrate.mobile.ui.res.server_admin_devices_load_failed
import dev.nitrate.mobile.ui.res.server_admin_devices_message
import dev.nitrate.mobile.ui.res.server_admin_devices_paused
import dev.nitrate.mobile.ui.res.server_admin_devices_playing
import dev.nitrate.mobile.ui.res.server_admin_devices_someone
import dev.nitrate.mobile.ui.res.server_admin_editor_all
import dev.nitrate.mobile.ui.res.server_admin_editor_libraries
import dev.nitrate.mobile.ui.res.server_admin_editor_logged
import dev.nitrate.mobile.ui.res.server_admin_editor_switch
import dev.nitrate.mobile.ui.res.server_admin_edits_a_title
import dev.nitrate.mobile.ui.res.server_admin_edits_empty
import dev.nitrate.mobile.ui.res.server_admin_edits_load_failed
import dev.nitrate.mobile.ui.res.server_admin_message_failed
import dev.nitrate.mobile.ui.res.server_admin_message_header
import dev.nitrate.mobile.ui.res.server_admin_message_placeholder
import dev.nitrate.mobile.ui.res.server_admin_message_send
import dev.nitrate.mobile.ui.res.server_admin_message_sent
import dev.nitrate.mobile.ui.res.server_admin_message_title
import dev.nitrate.mobile.ui.res.server_admin_new_password
import dev.nitrate.mobile.ui.res.server_admin_overview_failed
import dev.nitrate.mobile.ui.res.server_admin_overview_no_tasks
import dev.nitrate.mobile.ui.res.server_admin_overview_playing
import dev.nitrate.mobile.ui.res.server_admin_overview_sessions
import dev.nitrate.mobile.ui.res.server_admin_overview_tasks_running
import dev.nitrate.mobile.ui.res.server_admin_password_changed
import dev.nitrate.mobile.ui.res.server_admin_password_failed
import dev.nitrate.mobile.ui.res.server_admin_password_set
import dev.nitrate.mobile.ui.res.server_admin_perm_administrator
import dev.nitrate.mobile.ui.res.server_admin_perm_all_libraries
import dev.nitrate.mobile.ui.res.server_admin_perm_audio_transcoding
import dev.nitrate.mobile.ui.res.server_admin_perm_collections
import dev.nitrate.mobile.ui.res.server_admin_perm_delete_media
import dev.nitrate.mobile.ui.res.server_admin_perm_disabled
import dev.nitrate.mobile.ui.res.server_admin_perm_downloads
import dev.nitrate.mobile.ui.res.server_admin_perm_hidden
import dev.nitrate.mobile.ui.res.server_admin_perm_live_tv
import dev.nitrate.mobile.ui.res.server_admin_perm_playback
import dev.nitrate.mobile.ui.res.server_admin_perm_remote_access
import dev.nitrate.mobile.ui.res.server_admin_perm_remote_control
import dev.nitrate.mobile.ui.res.server_admin_perm_remuxing
import dev.nitrate.mobile.ui.res.server_admin_perm_subtitles
import dev.nitrate.mobile.ui.res.server_admin_perm_video_transcoding
import dev.nitrate.mobile.ui.res.server_admin_save
import dev.nitrate.mobile.ui.res.server_admin_saved
import dev.nitrate.mobile.ui.res.server_admin_scan_all
import dev.nitrate.mobile.ui.res.server_admin_scan_failed
import dev.nitrate.mobile.ui.res.server_admin_scan_started
import dev.nitrate.mobile.ui.res.server_admin_stop
import dev.nitrate.mobile.ui.res.server_admin_tab_activity
import dev.nitrate.mobile.ui.res.server_admin_tab_devices
import dev.nitrate.mobile.ui.res.server_admin_tab_edits
import dev.nitrate.mobile.ui.res.server_admin_tab_libraries
import dev.nitrate.mobile.ui.res.server_admin_tab_overview
import dev.nitrate.mobile.ui.res.server_admin_tab_tasks
import dev.nitrate.mobile.ui.res.server_admin_tab_users
import dev.nitrate.mobile.ui.res.server_admin_task_last_run
import dev.nitrate.mobile.ui.res.server_admin_task_never_run
import dev.nitrate.mobile.ui.res.server_admin_task_run
import dev.nitrate.mobile.ui.res.server_admin_task_running
import dev.nitrate.mobile.ui.res.server_admin_task_start_failed
import dev.nitrate.mobile.ui.res.server_admin_task_stop_failed
import dev.nitrate.mobile.ui.res.server_admin_task_stopping
import dev.nitrate.mobile.ui.res.server_admin_tasks_load_failed
import dev.nitrate.mobile.ui.res.server_admin_tasks_other
import dev.nitrate.mobile.ui.res.server_admin_title
import dev.nitrate.mobile.ui.res.server_admin_undo
import dev.nitrate.mobile.ui.res.server_admin_undo_failed
import dev.nitrate.mobile.ui.res.server_admin_undo_title
import dev.nitrate.mobile.ui.res.server_admin_undone
import dev.nitrate.mobile.ui.res.server_admin_user_administrator
import dev.nitrate.mobile.ui.res.server_admin_user_disabled
import dev.nitrate.mobile.ui.res.server_admin_user_home_only
import dev.nitrate.mobile.ui.res.server_admin_user_last_seen
import dev.nitrate.mobile.ui.res.server_admin_user_last_sign_in
import dev.nitrate.mobile.ui.res.server_admin_user_metadata_editor
import dev.nitrate.mobile.ui.res.server_admin_user_no_downloads
import dev.nitrate.mobile.ui.res.server_admin_user_no_password
import dev.nitrate.mobile.ui.res.server_admin_users_load_failed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private enum class AdminTab(val label: StringResource) { OVERVIEW(Res.string.server_admin_tab_overview), TASKS(Res.string.server_admin_tab_tasks), ACTIVITY(Res.string.server_admin_tab_activity), DEVICES(Res.string.server_admin_tab_devices), USERS(Res.string.server_admin_tab_users), LIBRARIES(Res.string.server_admin_tab_libraries), EDITS(Res.string.server_admin_tab_edits) }

/** Keeps a server list fresh while shown: loaded now, then every [everyMs]. */
@Composable
private fun <T> polled(everyMs: Long, key: Any? = null, load: suspend () -> T): Result<T>? =
    produceState<Result<T>?>(null, key) {
        while (true) {
            value = runCatching { load() }
            delay(everyMs)
        }
    }.value

/**
 * Admin tools for the whole server. With the Companion's metadata editors (feature `metadata`),
 * Users gains the "Metadata editor" switch and "Metadata edits" reads and undoes their changes.
 */
@Composable
fun ServerAdminScreen(actions: AppActions) {
    var tab by rememberSaveable { mutableStateOf(AdminTab.OVERVIEW) }
    val account by actions.container.account.collectAsState()
    val companion by actions.container.companion.collectAsState()
    val editors = account?.isAdmin == true && companion?.features?.contains(dev.nitrate.core.admin.MetadataEditors.FEATURE) == true
    val tabs = AdminTab.entries.filter { it != AdminTab.EDITS || editors }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun notify(message: String) = scope.launch { snack.showSnackbar(message) }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { actions.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.server_admin_back)) }
                Column {
                    Text(stringResource(Res.string.server_admin_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(actions.server.serverUrl.orEmpty().substringAfter("://"), maxLines = 1, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            PrimaryScrollableTabRow(selectedTabIndex = tabs.indexOf(tab).coerceAtLeast(0), edgePadding = ScreenPadding) {
                tabs.forEach { t -> NitrateTab(tab == t, onClick = { tab = t }, text = { Text(stringResource(t.label)) }) }
            }
            when (tab) {
                AdminTab.OVERVIEW -> Overview(actions, ::notify) { tab = it }
                AdminTab.TASKS -> TasksPane(actions, ::notify)
                AdminTab.ACTIVITY -> ActivityPane(actions)
                AdminTab.DEVICES -> DevicesPane(actions, ::notify)
                AdminTab.USERS -> UsersPane(actions, editors, ::notify)
                AdminTab.LIBRARIES -> LibrariesPane(actions) { notify(it) }
                AdminTab.EDITS -> if (editors) MetadataEditsPane(actions, ::notify) else Overview(actions, ::notify) { tab = it }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

@Composable
private fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
private fun Overview(actions: AppActions, notify: (String) -> Unit, go: (AdminTab) -> Unit) {
    val scope = rememberCoroutineScope()
    val sessions = polled(5_000) { actions.server.sessions() }?.getOrNull().orEmpty()
    val tasks = polled(3_000) { actions.server.tasks() }?.getOrNull().orEmpty()
    val playing = sessions.filter { it.nowPlaying != null }
    LazyColumn(contentPadding = PaddingValues(ScreenPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            PillButton(stringResource(Res.string.server_admin_scan_all), Icons.Default.Refresh, primary = true, modifier = Modifier.fillMaxWidth(), onClick = {
                scope.launch { runCatching { actions.server.scanAllLibraries() }.onSuccess { notify(getString(Res.string.server_admin_scan_started)) }.onFailure { notify(getString(Res.string.server_admin_scan_failed, it.said().toString())) } }
            })
        }
        item {
            Card(onClick = { go(AdminTab.DEVICES) }) {
                Text(stringResource(Res.string.server_admin_overview_sessions, playing.size, sessions.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                playing.take(3).forEach { s -> Text(stringResource(Res.string.server_admin_overview_playing, s.userName.toString(), s.nowPlaying?.let { it.episodeLabel ?: it.name }.toString(), s.deviceName.toString()), style = MaterialTheme.typography.bodySmall, maxLines = 1) }
            }
        }
        val running = tasks.filter { it.state != TaskState.IDLE }
        val failed = tasks.filter { it.lastResult == "Failed" }
        item {
            Card(onClick = { go(AdminTab.TASKS) }) {
                Text(if (running.isEmpty()) stringResource(Res.string.server_admin_overview_no_tasks) else pluralStringResource(Res.plurals.server_admin_overview_tasks_running, running.size, running.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                running.forEach { t -> TaskProgress(t) }
                if (failed.isNotEmpty()) Text(stringResource(Res.string.server_admin_overview_failed, failed.joinToString { it.name }), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun TaskProgress(t: ServerTask) {
    Column {
        Text(t.name + (t.progress?.let { " · ${it.toInt()}%" } ?: ""), style = MaterialTheme.typography.bodySmall)
        val p = t.progress
        if (p != null) LinearProgressIndicator(progress = { (p / 100).toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}

@Composable
private fun TasksPane(actions: AppActions, notify: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val result = polled(2_000, tick) { actions.server.tasks() }
    val tasks = result?.getOrNull()
    if (tasks == null) {
        if (result?.isFailure == true) ErrorMessage(stringResource(Res.string.server_admin_tasks_load_failed, result.exceptionOrNull()?.message.toString())) else Loading()
        return
    }
    val otherCategory = stringResource(Res.string.server_admin_tasks_other)
    LazyColumn(contentPadding = PaddingValues(ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tasks.groupBy { it.category ?: otherCategory }.forEach { (category, list) ->
            item(key = "c-$category") { Text(category, style = MaterialTheme.typography.titleSmall, color = accentColor(), modifier = Modifier.padding(top = 8.dp)) }
            items(list, key = { it.id }) { t ->
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                when {
                                    t.state == TaskState.RUNNING -> stringResource(Res.string.server_admin_task_running) + (t.progress?.let { " · ${it.toInt()}%" } ?: "")
                                    t.state == TaskState.CANCELLING -> stringResource(Res.string.server_admin_task_stopping)
                                    t.lastResult != null -> stringResource(Res.string.server_admin_task_last_run, t.lastResult.toString()) + (t.lastRunEnded?.let { " · ${it.take(16).replace('T', ' ')}" } ?: "")
                                    else -> stringResource(Res.string.server_admin_task_never_run)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (t.lastResult == "Failed" && t.state == TaskState.IDLE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (t.state == TaskState.IDLE) {
                            TextButton(onClick = { scope.launch { runCatching { actions.server.startTask(t.id) }.onFailure { notify(getString(Res.string.server_admin_task_start_failed, it.said().toString())) }; tick++ } }) { Text(stringResource(Res.string.server_admin_task_run)) }
                        } else {
                            TextButton(onClick = { scope.launch { runCatching { actions.server.stopTask(t.id) }.onFailure { notify(getString(Res.string.server_admin_task_stop_failed, it.said().toString())) }; tick++ } }) { Text(stringResource(Res.string.server_admin_stop)) }
                        }
                    }
                    if (t.state == TaskState.RUNNING) TaskProgress(t)
                    t.lastError?.takeIf { t.lastResult == "Failed" }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

@Composable
private fun ActivityPane(actions: AppActions) {
    val result = polled(10_000) { actions.server.activity(100) }
    val list = result?.getOrNull()
    if (list == null) {
        if (result?.isFailure == true) ErrorMessage(stringResource(Res.string.server_admin_activity_load_failed, result.exceptionOrNull()?.message.toString())) else Loading()
        return
    }
    LazyColumn(contentPadding = PaddingValues(ScreenPadding), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items(list, key = { it.id }) { e: ActivityEntry ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(
                    when (e.severity) {
                        "Error", "Critical" -> MaterialTheme.colorScheme.error
                        "Warning" -> Color(0xFFE8A33D)
                        else -> accentColor()
                    },
                ))
                Column(Modifier.padding(start = 12.dp)) {
                    Text(e.name, style = MaterialTheme.typography.bodyMedium)
                    Text(listOfNotNull(e.date.take(16).replace('T', ' '), e.overview).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun DevicesPane(actions: AppActions, notify: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val result = polled(4_000, tick) { actions.server.sessions() }
    val list = result?.getOrNull()
    var messaging by remember { mutableStateOf<ServerSession?>(null) }
    if (list == null) {
        if (result?.isFailure == true) ErrorMessage(stringResource(Res.string.server_admin_devices_load_failed, result.exceptionOrNull()?.message.toString())) else Loading()
        return
    }
    LazyColumn(contentPadding = PaddingValues(ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { s ->
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val np = s.nowPlaying
                    if (np != null) {
                        Box(Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                            actions.server.cardImage(np, CardShape.POSTER, 200)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        }
                    }
                    Column(Modifier.weight(1f).padding(start = if (np != null) 12.dp else 0.dp)) {
                        Text("${s.userName ?: stringResource(Res.string.server_admin_devices_someone)} · ${s.deviceName ?: s.client}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(s.client, s.remoteAddress).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (np != null) {
                            Text(
                                (if (s.isPaused) stringResource(Res.string.server_admin_devices_paused, np.episodeLabel?.let { "${np.displayTitle} $it" } ?: np.name) else stringResource(Res.string.server_admin_devices_playing, np.episodeLabel?.let { "${np.displayTitle} $it" } ?: np.name)) +
                                    (s.positionMs?.let { " · ${formatClock(it)}" } ?: "") + (s.playMethod?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall, color = accentColor(), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (s.supportsRemoteControl) TextButton(onClick = { messaging = s }) { Text(stringResource(Res.string.server_admin_devices_message)) }
                    if (s.nowPlaying != null && s.supportsMediaControl) {
                        val cmd = if (s.isPaused) SessionCommand.UNPAUSE else SessionCommand.PAUSE
                        TextButton(onClick = { scope.launch { runCatching { actions.server.sessionCommand(s.id, cmd) }.onFailure { notify("${it.said()}") }; tick++ } }) { Text(cmd.label) }
                        TextButton(onClick = { scope.launch { runCatching { actions.server.sessionCommand(s.id, SessionCommand.STOP) }.onFailure { notify("${it.said()}") }; tick++ } }) { Text(stringResource(Res.string.server_admin_stop)) }
                    }
                }
            }
        }
    }
    messaging?.let { s ->
        var text by remember { mutableStateOf("") }
        NitrateDialog(
            onDismissRequest = { messaging = null },
            title = { Text(stringResource(Res.string.server_admin_message_title, (s.deviceName ?: s.userName).toString())) },
            text = { OutlinedTextField(text, { text = it }, placeholder = { Text(stringResource(Res.string.server_admin_message_placeholder)) }) },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    messaging = null
                    scope.launch { runCatching { actions.server.sendMessage(s.id, getString(Res.string.server_admin_message_header), text) }.onSuccess { notify(getString(Res.string.server_admin_message_sent)) }.onFailure { notify(getString(Res.string.server_admin_message_failed, it.said().toString())) } }
                }) { Text(stringResource(Res.string.server_admin_message_send)) }
            },
            dismissButton = { TextButton(onClick = { messaging = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

@Composable
private fun UsersPane(actions: AppActions, metadataEditors: Boolean, notify: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val result = produceState<Result<List<UserAccount>>?>(null, tick) { value = runCatching { actions.server.users() } }.value
    // Metadata editors (Companion): who has the role, in which libraries.
    val editors = produceState(emptyList<dev.nitrate.core.admin.MetadataEditor>(), tick, metadataEditors) {
        value = if (metadataEditors) runCatching { actions.server.metadataEditors() }.getOrDefault(emptyList()) else emptyList()
    }.value
    val libraries = produceState(emptyList<dev.nitrate.core.model.MediaItem>(), metadataEditors) {
        value = if (metadataEditors) runCatching { actions.server.views() }.getOrDefault(emptyList()) else emptyList()
    }.value
    var editing by remember { mutableStateOf<UserAccount?>(null) }
    var adding by remember { mutableStateOf(false) }
    val list = result?.getOrNull()
    if (list == null) {
        if (result?.isFailure == true) ErrorMessage(stringResource(Res.string.server_admin_users_load_failed, result.exceptionOrNull()?.message.toString())) else Loading()
        return
    }
    LazyColumn(contentPadding = PaddingValues(ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { u ->
            Card(onClick = { editing = u }) {
                Text(u.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(
                        stringResource(Res.string.server_admin_user_administrator).takeIf { u.permissions.isAdministrator },
                        stringResource(Res.string.server_admin_user_metadata_editor).takeIf { !u.permissions.isAdministrator && editors.any { it.userId == u.id } },
                        stringResource(Res.string.server_admin_user_disabled).takeIf { u.permissions.isDisabled },
                        stringResource(Res.string.server_admin_user_no_password).takeIf { !u.hasPassword },
                        stringResource(Res.string.server_admin_user_no_downloads).takeIf { !u.permissions.enableContentDownloading },
                        stringResource(Res.string.server_admin_user_home_only).takeIf { !u.permissions.enableRemoteAccess },
                        u.lastActivity?.let { stringResource(Res.string.server_admin_user_last_seen, it.take(10)) } ?: u.lastLogin?.let { stringResource(Res.string.server_admin_user_last_sign_in, it.take(10)) },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            PillButton(stringResource(Res.string.server_admin_add_user), Icons.Default.Add, primary = false, modifier = Modifier.fillMaxWidth(), onClick = { adding = true })
        }
    }
    editing?.let { u ->
        UserDialog(
            actions, u, isSelf = u.id == actions.server.userId,
            // Administrators edit everything anyway: the role is for everyone else.
            editor = if (metadataEditors && !u.permissions.isAdministrator) (editors.firstOrNull { it.userId == u.id }?.scope ?: dev.nitrate.core.admin.MetadataEditorScope.NONE) else null,
            libraries = libraries,
            onDone = { message -> editing = null; message?.let(notify); tick++ },
        )
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        var pw by remember { mutableStateOf("") }
        NitrateDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(Res.string.server_admin_add_user)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.server_admin_add_name)) }, singleLine = true)
                    OutlinedTextField(pw, { pw = it }, label = { Text(stringResource(Res.string.server_admin_add_password)) }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    adding = false
                    scope.launch { runCatching { actions.server.createUser(name.trim(), pw) }.onSuccess { notify(getString(Res.string.server_admin_add_done, it.name)); tick++ }.onFailure { notify(getString(Res.string.server_admin_add_failed, it.said().toString())) } }
                }) { Text(stringResource(Res.string.server_admin_add)) }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

private val PERMISSIONS: List<Triple<StringResource, (UserPermissions) -> Boolean, (UserPermissions, Boolean) -> UserPermissions>> = listOf(
    Triple(Res.string.server_admin_perm_administrator, { p -> p.isAdministrator }, { p, v -> p.copy(isAdministrator = v) }),
    Triple(Res.string.server_admin_perm_disabled, { p -> p.isDisabled }, { p, v -> p.copy(isDisabled = v) }),
    Triple(Res.string.server_admin_perm_hidden, { p -> p.isHidden }, { p, v -> p.copy(isHidden = v) }),
    Triple(Res.string.server_admin_perm_remote_access, { p -> p.enableRemoteAccess }, { p, v -> p.copy(enableRemoteAccess = v) }),
    Triple(Res.string.server_admin_perm_playback, { p -> p.enableMediaPlayback }, { p, v -> p.copy(enableMediaPlayback = v) }),
    Triple(Res.string.server_admin_perm_video_transcoding, { p -> p.enableVideoTranscoding }, { p, v -> p.copy(enableVideoTranscoding = v) }),
    Triple(Res.string.server_admin_perm_audio_transcoding, { p -> p.enableAudioTranscoding }, { p, v -> p.copy(enableAudioTranscoding = v) }),
    Triple(Res.string.server_admin_perm_remuxing, { p -> p.enableRemuxing }, { p, v -> p.copy(enableRemuxing = v) }),
    Triple(Res.string.server_admin_perm_downloads, { p -> p.enableContentDownloading }, { p, v -> p.copy(enableContentDownloading = v) }),
    Triple(Res.string.server_admin_perm_delete_media, { p -> p.enableContentDeletion }, { p, v -> p.copy(enableContentDeletion = v) }),
    Triple(Res.string.server_admin_perm_live_tv, { p -> p.enableLiveTvAccess }, { p, v -> p.copy(enableLiveTvAccess = v) }),
    Triple(Res.string.server_admin_perm_collections, { p -> p.enableCollectionManagement }, { p, v -> p.copy(enableCollectionManagement = v) }),
    Triple(Res.string.server_admin_perm_subtitles, { p -> p.enableSubtitleManagement }, { p, v -> p.copy(enableSubtitleManagement = v) }),
    Triple(Res.string.server_admin_perm_remote_control, { p -> p.enableRemoteControlOfOtherUsers }, { p, v -> p.copy(enableRemoteControlOfOtherUsers = v) }),
    Triple(Res.string.server_admin_perm_all_libraries, { p -> p.enableAllFolders }, { p, v -> p.copy(enableAllFolders = v) }),
)

@Composable
private fun UserDialog(
    actions: AppActions,
    user: UserAccount,
    isSelf: Boolean,
    /** The account's metadata editor scope, when the Companion offers the role (null: no switch). */
    editor: dev.nitrate.core.admin.MetadataEditorScope? = null,
    libraries: List<dev.nitrate.core.model.MediaItem> = emptyList(),
    onDone: (String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var perms by remember { mutableStateOf(user.permissions) }
    var editorScope by remember(editor) { mutableStateOf(editor) }
    var password by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    NitrateDialog(
        onDismissRequest = { onDone(null) },
        title = { Text(user.name) },
        text = {
            LazyColumn {
                items(PERMISSIONS, key = { it.first.key }) { (label, get, set) ->
                    // Your own admin and enabled switches stay put, so you can't lock yourself out.
                    val locked = isSelf && (label == Res.string.server_admin_perm_administrator || label == Res.string.server_admin_perm_disabled)
                    Row(Modifier.fillMaxWidth().clickable(enabled = !locked) { perms = set(perms, !get(perms)) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(label), modifier = Modifier.weight(1f), color = if (locked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                        Switch(checked = get(perms), onCheckedChange = null, enabled = !locked)
                    }
                }
                editorScope?.let { e ->
                    item(key = "editor") {
                        // The whole line is the switch (its words are its name).
                        Row(
                            Modifier.fillMaxWidth().toggleable(e.isEditor, role = Role.Switch) { on ->
                                editorScope = if (on) dev.nitrate.core.admin.MetadataEditorScope(true, allLibraries = true) else dev.nitrate.core.admin.MetadataEditorScope.NONE
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(Res.string.server_admin_editor_switch), color = MaterialTheme.colorScheme.onSurface)
                                Text(stringResource(Res.string.server_admin_editor_logged), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = e.isEditor, onCheckedChange = null)
                        }
                    }
                    if (e.isEditor) item(key = "editor-libraries") {
                        Column(Modifier.padding(top = 4.dp)) {
                            Text(stringResource(Res.string.server_admin_editor_libraries), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = e.allLibraries, onClick = { editorScope = e.copy(allLibraries = true, libraryIds = emptyList()) }, label = { Text(stringResource(Res.string.server_admin_editor_all)) })
                                libraries.forEach { lib ->
                                    FilterChip(
                                        selected = !e.allLibraries && lib.id in e.libraryIds,
                                        onClick = { editorScope = dev.nitrate.core.admin.MetadataEditors.toggle(e, lib.id) },
                                        label = { Text(lib.name) },
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedTextField(password, { password = it }, label = { Text(stringResource(Res.string.server_admin_new_password)) }, singleLine = true, modifier = Modifier.weight(1f))
                        TextButton(enabled = password.isNotEmpty(), onClick = {
                            scope.launch { runCatching { actions.server.setPassword(user.id, password) }.onSuccess { onDone(getString(Res.string.server_admin_password_changed)) }.onFailure { onDone(getString(Res.string.server_admin_password_failed, it.said().toString())) } }
                        }) { Text(stringResource(Res.string.server_admin_password_set)) }
                    }
                }
                if (!isSelf) item { TextButton(onClick = { confirmDelete = true }) { Text(stringResource(Res.string.server_admin_delete_user), color = MaterialTheme.colorScheme.error) } }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    runCatching {
                        actions.server.setPermissions(user.id, perms)
                        editorScope?.takeIf { it != editor }?.let { actions.server.setMetadataEditor(user.id, it) }
                    }.onSuccess { onDone(getString(Res.string.server_admin_saved)) }.onFailure { onDone(getString(Res.string.save_failed, it.said().toString())) }
                }
            }) { Text(stringResource(Res.string.server_admin_save)) }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text(stringResource(Res.string.cancel)) } },
    )
    if (confirmDelete) NitrateDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(Res.string.server_admin_delete_title, user.name)) },
        text = { Text(stringResource(Res.string.server_admin_delete_note)) },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                scope.launch { runCatching { actions.server.deleteUser(user.id) }.onSuccess { onDone(getString(Res.string.server_admin_deleted, user.name)) }.onFailure { onDone(getString(Res.string.server_admin_delete_failed, it.said().toString())) } }
            }) { Text(stringResource(Res.string.server_admin_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(Res.string.cancel)) } },
    )
}

/**
 * The metadata editors' changes, newest first (Companion feature `metadata`): when, who, the title
 * and what changed; Undo (asked first) puts a details edit back, or says why the server wouldn't.
 */
@Composable
private fun MetadataEditsPane(actions: AppActions, notify: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val result = produceState<Result<List<dev.nitrate.core.admin.MetadataEdit>>?>(null, tick) { value = runCatching { actions.server.metadataEdits(100) } }.value
    var undoing by remember { mutableStateOf<dev.nitrate.core.admin.MetadataEdit?>(null) }
    val list = result?.getOrNull()
    if (list == null) {
        if (result?.isFailure == true) ErrorMessage(stringResource(Res.string.server_admin_edits_load_failed, result.exceptionOrNull()?.message.toString())) else Loading()
        return
    }
    if (list.isEmpty()) {
        Text(
            stringResource(Res.string.server_admin_edits_empty),
            Modifier.padding(ScreenPadding), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val now = dev.nitrate.android.nowMs()
    LazyColumn(contentPadding = PaddingValues(ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { e ->
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.itemName.ifBlank { stringResource(Res.string.server_admin_edits_a_title) }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(e.kind.label.text(), e.summary).filter { it.isNotBlank() }.joinToString(": "),
                            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOf(dev.nitrate.core.playback.agoLabel(e.atMs, now).text(), e.userName).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (e.canUndo) TextButton(onClick = { undoing = e }) { Text(stringResource(Res.string.server_admin_undo)) }
                }
            }
        }
    }
    undoing?.let { e ->
        NitrateDialog(
            onDismissRequest = { undoing = null },
            title = { Text(stringResource(Res.string.server_admin_undo_title)) },
            text = { Text("${e.userName} · ${e.itemName} · ${e.summary}") },
            confirmButton = {
                TextButton(onClick = {
                    undoing = null
                    scope.launch {
                        runCatching { actions.server.undoMetadataEdit(e.id) }
                            .onSuccess { notify(getString(Res.string.server_admin_undone, e.itemName)); tick++ }
                            .onFailure { notify(getString(Res.string.server_admin_undo_failed, it.said().toString())) }
                    }
                }) { Text(stringResource(Res.string.server_admin_undo)) }
            },
            dismissButton = { TextButton(onClick = { undoing = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}
