package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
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
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import dev.nitrate.tv.ui.theme.accentText
import dev.nitrate.tv.ui.theme.errorText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
fun ScheduledTasksScreen(container: AppContainer, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(start = 58.dp, end = 58.dp, top = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.tasks_title), style = MaterialTheme.typography.headlineMedium)
        TaskList(container.server, takeFocus = true, onOpen = onOpen)
    }
}

/** The tasks with when each runs and how it last went; also Manage server's Tasks tab. */
@Composable
internal fun TaskList(server: MediaServer, takeFocus: Boolean = false, onOpen: (String) -> Unit) {
    val first = remember { FocusRequester() }
    val read = tasksOf(server)
    val tasks = read?.getOrNull()?.companionFirst()
    if (takeFocus) LaunchedEffect(tasks == null) { hold(first) }
    if (tasks == null) {
        Text(read?.exceptionOrNull()?.let { it.saidText() ?: stringResource(R.string.unwanted_failed) } ?: stringResource(R.string.working), Modifier.focusRequester(first).focusable())
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 48.dp)) {
        itemsIndexed(tasks, key = { _, t -> t.id }) { i, t ->
            ListItem(
                selected = false, onClick = { onOpen(t.id) },
                headlineContent = { Text(t.name) },
                supportingContent = { Text(listOfNotNull(t.category, t.schedule.text(), status(t)).joinToString(" · "), color = t.color()) },
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
            )
        }
    }
}

/** How a task is going, or how it last went. */
@Composable
private fun status(t: ServerTask): String = when (t.state) {
    TaskState.RUNNING -> t.progress?.let { stringResource(R.string.admin_task_running_progress, it.toInt()) } ?: stringResource(R.string.admin_task_running)
    TaskState.CANCELLING -> stringResource(R.string.admin_task_stopping)
    TaskState.IDLE -> listOfNotNull(
        t.lastResult?.let { stringResource(R.string.admin_task_last_run, it) } ?: stringResource(R.string.admin_task_never_run),
        t.lastError?.takeIf { t.lastResult == "Failed" },
    ).joinToString(" · ")
}

@Composable
private fun ServerTask.color() = if (lastResult == "Failed" && state == TaskState.IDLE) errorText() else Color.Unspecified

/** One task: what it does, Run now or Stop, its schedule, and its own settings where Nitrate has them. */
@Composable
fun ScheduledTaskScreen(container: AppContainer, id: String, onOpenTitle: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var again by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf<Throwable?>(null) }
    // The line of the schedule being changed; its size: a new one.
    var editing by remember { mutableStateOf<Int?>(null) }
    val first = remember { FocusRequester() }
    val read = tasksOf(container.server, again)
    val task = read?.getOrNull()?.firstOrNull { it.id == id }
    fun ask(what: suspend () -> Unit) {
        scope.launch {
            failed = runCatching { what() }.exceptionOrNull()
            again++
        }
    }
    LaunchedEffect(task == null) { hold(first) }
    if (task == null) {
        Text(if (read == null) stringResource(R.string.working) else stringResource(R.string.unwanted_failed), Modifier.padding(58.dp).focusRequester(first).focusable())
        return
    }
    val parts = TaskParts(
        task, first, failed,
        onRun = { ask { if (task.state == TaskState.IDLE) container.server.startTask(id) else container.server.stopTask(id) } },
        onEdit = { editing = it },
    )
    when (task.key) {
        TrackTasks.CHECK -> UnwantedCheckScreen(container, parts, onOpenTitle)
        TrackTasks.REMOVE -> UnwantedRemoveScreen(container, parts)
        else -> TaskPage { head(parts, run = parts.onRun, runFocus = first); schedule(parts) }
    }
    editing?.let { at ->
        ScheduleDialog(
            task.triggers.getOrNull(at),
            onSave = { t -> editing = null; ask { container.server.setTaskTriggers(id, if (at < task.triggers.size) task.triggers.mapIndexed { i, was -> if (i == at) t else was } else task.triggers + t) } },
            onDelete = { editing = null; ask { container.server.setTaskTriggers(id, task.triggers.filterIndexed { i, _ -> i != at }) } },
            onDismiss = { editing = null },
        )
    }
}

/** What every task's page shows, whichever page draws it. */
internal class TaskParts(val task: ServerTask, val first: FocusRequester, val failed: Throwable?, val onRun: () -> Unit, val onEdit: (Int) -> Unit) {
    val running: Boolean get() = task.state != TaskState.IDLE
}

@Composable
internal fun TaskPage(state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(), content: LazyListScope.() -> Unit) =
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)

/** The task's name, what it does and how it last went, then its button ([run]; null: it can't run now). */
internal fun LazyListScope.head(p: TaskParts, run: (() -> Unit)?, runFocus: FocusRequester?) = item(key = "head") {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(p.task.name, style = MaterialTheme.typography.headlineMedium)
        p.task.description?.takeIf { it.isNotBlank() }?.let { Text(it, Modifier.widthIn(max = 820.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(status(p.task), color = p.task.color())
        p.failed?.let { Text(it.saidText() ?: stringResource(R.string.unwanted_failed), color = MaterialTheme.colorScheme.error) }
        // One button for both, so focus stays on it as the task starts and ends.
        if (run != null) Button(onClick = run, modifier = if (runFocus != null) Modifier.focusRequester(runFocus) else Modifier) { Text(stringResource(if (p.running) R.string.unwanted_stop else R.string.tasks_run_now)) }
    }
}

/** When it runs by itself: a line each, and one to add another. */
internal fun LazyListScope.schedule(p: TaskParts) = item(key = "schedule") {
    Panel(stringResource(R.string.tasks_schedule)) {
        p.task.triggers.forEachIndexed { i, t -> ListItem(selected = false, onClick = { p.onEdit(i) }, headlineContent = { Text(t.said.text()) }) }
        ListItem(
            selected = false, onClick = { p.onEdit(p.task.triggers.size) }, headlineContent = { Text(stringResource(R.string.tasks_add_schedule), color = accentText()) },
            supportingContent = if (p.task.triggers.isEmpty()) ({ Text(p.task.schedule.text()) }) else null,
        )
    }
}

@Composable
private fun ScheduleDialog(now: TaskTrigger?, onSave: (TaskTrigger) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var t by remember { mutableStateOf(now ?: TaskTrigger(TriggerKind.DAILY)) }
    val minutes = remember { TaskTrigger.minutes(t.minute) }
    val intervals = remember { TaskTrigger.intervals(t.everyMinutes) }
    val first = remember { FocusRequester() }
    TvDialog(onDismiss, width = 640) {
        TakeFocus(first)
        Text(t.said.text(), style = MaterialTheme.typography.headlineSmall)
        Chips { itemsIndexed(TriggerKind.entries) { i, k -> FilterChip(t.kind == k, { t = t.copy(kind = k) }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { Text(k.label.text()) } } }
        if (t.kind == TriggerKind.WEEKLY) Chips { itemsIndexed(TaskTrigger.DAYS) { _, d -> FilterChip(t.day == d, { t = t.copy(day = d) }) { Text(TaskTrigger.dayName(d).text()) } } }
        if (t.kind == TriggerKind.DAILY || t.kind == TriggerKind.WEEKLY) {
            Text(stringResource(R.string.tasks_hour))
            Chips(startAt = t.hour) { itemsIndexed(TaskTrigger.HOURS) { _, h -> FilterChip(t.hour == h, { t = t.atHour(h) }) { Text(TaskTrigger.clock(h * 60).text()) } } }
            Text(stringResource(R.string.tasks_minutes))
            Chips { itemsIndexed(minutes) { _, m -> FilterChip(t.minute == m, { t = t.atMinute(m) }) { Text(pluralStringResource(R.plurals.tasks_minutes_past, m, m)) } } }
        }
        if (t.kind == TriggerKind.INTERVAL) Chips { itemsIndexed(intervals) { _, m -> FilterChip(t.everyMinutes == m, { t = t.copy(everyMinutes = m) }) { Text(t.copy(everyMinutes = m).said.text()) } } }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { onSave(t) }) { Text(stringResource(R.string.tasks_save)) }
            if (now != null) OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.unwanted_delete)) }
            OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.unwanted_cancel)) }
        }
    }
}

/** The page places what takes focus a frame or more later: asked again until it takes. */
internal suspend fun hold(what: FocusRequester) {
    repeat(20) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { what.requestFocus() }.getOrDefault(false)) return; delay(50) }
}
