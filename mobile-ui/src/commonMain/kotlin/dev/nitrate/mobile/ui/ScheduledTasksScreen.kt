package dev.nitrate.mobile.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.saidText
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.admin.ServerTask
import dev.nitrate.core.admin.TaskState
import dev.nitrate.core.admin.TaskTrigger
import dev.nitrate.core.admin.TrackTasks
import dev.nitrate.core.admin.TriggerKind
import dev.nitrate.core.admin.companionFirst
import dev.nitrate.core.admin.schedule
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.server_admin_task_last_run
import dev.nitrate.mobile.ui.res.server_admin_task_never_run
import dev.nitrate.mobile.ui.res.server_admin_task_running
import dev.nitrate.mobile.ui.res.server_admin_task_stopping
import dev.nitrate.mobile.ui.res.server_admin_tasks_other
import dev.nitrate.mobile.ui.res.tasks_add_schedule
import dev.nitrate.mobile.ui.res.tasks_day
import dev.nitrate.mobile.ui.res.tasks_how_often
import dev.nitrate.mobile.ui.res.tasks_interval
import dev.nitrate.mobile.ui.res.tasks_run_now
import dev.nitrate.mobile.ui.res.tasks_save
import dev.nitrate.mobile.ui.res.tasks_schedule
import dev.nitrate.mobile.ui.res.tasks_time
import dev.nitrate.mobile.ui.res.tasks_title
import dev.nitrate.mobile.ui.res.unwanted_cancel
import dev.nitrate.mobile.ui.res.unwanted_delete
import dev.nitrate.mobile.ui.res.unwanted_failed
import dev.nitrate.mobile.ui.res.unwanted_stop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** The server's tasks, read again while shown and whenever [again] changes. */
@Composable
private fun tasksOf(server: MediaServer, again: Int = 0): Result<List<ServerTask>>? = produceState<Result<List<ServerTask>>?>(null, again) {
    while (true) {
        val read = runCatching { server.tasks() }
        // One answer missed keeps what was shown.
        if (read.isSuccess || value?.isSuccess != true) value = read
        delay(2_000)
    }
}.value

/** Settings → Tools → Scheduled tasks (admins): what the server runs by itself, each opening its page. */
@Composable
fun ScheduledTasksScreen(actions: AppActions) {
    Column(Modifier.fillMaxSize()) {
        Text(stringResource(Res.string.tasks_title), Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        TaskList(actions)
    }
}

/** The tasks by category, with when each runs and how it last went; also Manage server's Tasks tab. */
@Composable
internal fun TaskList(actions: AppActions) {
    val read = tasksOf(actions.server)
    val tasks = read?.getOrNull()?.companionFirst()
    if (tasks == null) return if (read == null) Loading() else ErrorMessage(read.exceptionOrNull()?.saidText() ?: stringResource(Res.string.unwanted_failed))
    val other = stringResource(Res.string.server_admin_tasks_other)
    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        tasks.groupBy { it.category ?: other }.forEach { (category, list) ->
            item(key = "c-$category") { Text(category, Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp), style = MaterialTheme.typography.titleSmall, color = accentColor()) }
            items(list, key = { it.id }) { t ->
                Column(Modifier.fillMaxWidth().pressable({ actions.nav.navigate(ScheduledTaskRoute(t.id)) }).padding(horizontal = ScreenPadding, vertical = 10.dp)) {
                    Text(t.name, style = MaterialTheme.typography.titleMedium)
                    Text(t.schedule.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Status(t)
                }
            }
        }
    }
}

/** How a task is going, or how it last went. */
@Composable
private fun Status(t: ServerTask) {
    val failed = t.state == TaskState.IDLE && t.lastResult == "Failed"
    Text(
        when (t.state) {
            TaskState.RUNNING -> stringResource(Res.string.server_admin_task_running) + (t.progress?.let { " · ${it.toInt()}%" } ?: "")
            TaskState.CANCELLING -> stringResource(Res.string.server_admin_task_stopping)
            TaskState.IDLE -> listOfNotNull(
                t.lastResult?.let { stringResource(Res.string.server_admin_task_last_run, it) } ?: stringResource(Res.string.server_admin_task_never_run),
                t.lastRunEnded?.take(16)?.replace('T', ' '), t.lastError?.takeIf { failed },
            ).joinToString(" · ")
        },
        style = MaterialTheme.typography.bodySmall, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (t.state == TaskState.RUNNING) t.progress?.let { p -> LinearProgressIndicator(progress = { (p / 100).toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) }
}

/** One task: what it does, Run now or Stop, its schedule, and its own settings where Nitrate has them. */
@Composable
fun ScheduledTaskScreen(actions: AppActions, id: String) {
    val scope = rememberCoroutineScope()
    var again by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf<Throwable?>(null) }
    // The line of the schedule being changed; its size: a new one.
    var editing by remember { mutableStateOf<Int?>(null) }
    val read = tasksOf(actions.server, again)
    val task = read?.getOrNull()?.firstOrNull { it.id == id }
        ?: return if (read == null) Loading() else ErrorMessage(stringResource(Res.string.unwanted_failed))
    fun ask(what: suspend () -> Unit) {
        scope.launch {
            failed = runCatching { what() }.exceptionOrNull()
            again++
        }
    }
    val parts = TaskParts(
        task, failed,
        onRun = { ask { if (task.state == TaskState.IDLE) actions.server.startTask(id) else actions.server.stopTask(id) } },
        onEdit = { editing = it },
    )
    when (task.key) {
        TrackTasks.CHECK -> UnwantedCheckScreen(actions, parts)
        TrackTasks.REMOVE -> UnwantedRemoveScreen(actions, parts)
        else -> LazyColumn(Modifier.fillMaxSize()) { head(parts, parts.onRun); schedule(parts) }
    }
    editing?.let { at ->
        ScheduleDialog(
            task.triggers.getOrNull(at),
            onSave = { t -> editing = null; ask { actions.server.setTaskTriggers(id, if (at < task.triggers.size) task.triggers.mapIndexed { i, was -> if (i == at) t else was } else task.triggers + t) } },
            onDelete = { editing = null; ask { actions.server.setTaskTriggers(id, task.triggers.filterIndexed { i, _ -> i != at }) } },
            onDismiss = { editing = null },
        )
    }
}

/** What every task's page shows, whichever page draws it. */
internal class TaskParts(val task: ServerTask, val failed: Throwable?, val onRun: () -> Unit, val onEdit: (Int) -> Unit) {
    val running: Boolean get() = task.state != TaskState.IDLE
}

/** The task's name, what it does and how it last went, then its button ([run]; null: it can't run now). */
internal fun LazyListScope.head(p: TaskParts, run: (() -> Unit)?) = item("head") {
    Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(p.task.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        p.task.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Column { Status(p.task) }
        p.failed?.let { Text(it.saidText() ?: stringResource(Res.string.unwanted_failed), color = MaterialTheme.colorScheme.error) }
        if (p.running) OutlinedButton(onClick = p.onRun) { Text(stringResource(Res.string.unwanted_stop)) }
        else if (run != null) Button(onClick = run) { Text(stringResource(Res.string.tasks_run_now)) }
    }
}

/** When it runs by itself: a line each, and one to add another. */
internal fun LazyListScope.schedule(p: TaskParts) = item("schedule") {
    Panel(stringResource(Res.string.tasks_schedule)) {
        if (p.task.triggers.isEmpty()) Text(p.task.schedule.text(), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        p.task.triggers.forEachIndexed { i, t -> Text(t.said.text(), Modifier.fillMaxWidth().pressable({ p.onEdit(i) }).padding(horizontal = 16.dp, vertical = 12.dp)) }
        TextButton(onClick = { p.onEdit(p.task.triggers.size) }, modifier = Modifier.padding(horizontal = 4.dp)) { Text(stringResource(Res.string.tasks_add_schedule)) }
    }
}

@Composable
private fun ScheduleDialog(now: TaskTrigger?, onSave: (TaskTrigger) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var t by remember { mutableStateOf(now ?: TaskTrigger(TriggerKind.DAILY)) }
    val minutes = remember { TaskTrigger.minutes(t.minute) }
    val intervals = remember { TaskTrigger.intervals(t.everyMinutes) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(t.said.text()) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingLines {
                    ChoiceLine(stringResource(Res.string.tasks_how_often), TriggerKind.entries.map { it to it.label.text() }, t.kind) { t = t.copy(kind = it) }
                    if (t.kind == TriggerKind.WEEKLY) ChoiceLine(stringResource(Res.string.tasks_day), TaskTrigger.DAYS.map { it to TaskTrigger.dayName(it).text() }, t.day) { t = t.copy(day = it) }
                    if (t.kind == TriggerKind.DAILY || t.kind == TriggerKind.WEEKLY) ClockLine(
                        stringResource(Res.string.tasks_time), TaskTrigger.clock(t.minuteOfDay).text(), TaskTrigger.HOURS.map { it to TaskTrigger.clock(it * 60).text() }, t.hour,
                        minutes.map { it to ":" + it.toString().padStart(2, '0') }, t.minute, onHour = { t = t.atHour(it) }, onMinute = { t = t.atMinute(it) },
                    )
                    if (t.kind == TriggerKind.INTERVAL) ChoiceLine(stringResource(Res.string.tasks_interval), intervals.map { it to t.copy(everyMinutes = it).said.text() }, t.everyMinutes) { t = t.copy(everyMinutes = it) }
                }
            }
        },
        confirmButton = {
            if (now != null) TextButton(onClick = onDelete) { Text(stringResource(Res.string.unwanted_delete), color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = { onSave(t) }) { Text(stringResource(Res.string.tasks_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.unwanted_cancel)) } },
    )
}

/** Choices side by side, scrolled sideways when they don't fit. */
@Composable
internal fun <T> Choices(all: List<T>, chosen: (T) -> Boolean, label: @Composable (T) -> String, onChoose: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        all.forEach { c -> FilterChip(chosen(c), { onChoose(c) }, label = { Text(label(c)) }) }
    }
}

@Composable
internal fun ReadingOr(error: Throwable?) {
    if (error == null) CircularProgressIndicator(Modifier.padding(horizontal = 16.dp))
    else Text(error.saidText() ?: stringResource(Res.string.unwanted_failed), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
}
