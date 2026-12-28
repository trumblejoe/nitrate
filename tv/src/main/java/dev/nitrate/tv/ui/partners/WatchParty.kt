package dev.nitrate.tv.ui.partners

import dev.nitrate.core.words.Words
import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.partners.PartyOutcome
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.GroupSchedule
import dev.nitrate.core.partners.PartyChoice
import dev.nitrate.core.partners.PartyPrompt
import dev.nitrate.core.partners.PartyTime
import dev.nitrate.tv.ui.lists.ChoiceLine
import dev.nitrate.tv.ui.lists.SettingLines
import dev.nitrate.tv.ui.lists.TvDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * The schedule picker's watch party: none, or one or more days at a time ("Thursdays 8pm"). It
 * holds nothing back; changing it later passes by majority like the rest of the schedule. With several
 * [titles], how the sessions share them out as well: one for all of them, in turn, or one each at its own time.
 */
@Composable
fun PartyTimePicker(schedule: GroupSchedule, onChange: (GroupSchedule) -> Unit, first: Modifier = Modifier, titles: List<dev.nitrate.core.partners.GroupTitle> = emptyList()) {
    val party = schedule.party
    Text(GroupSchedule.SESSION_NOTE.text(), Modifier.widthIn(max = 620.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val all = titles.distinctBy { it.id }
    // Above the days in every way, so it stays where it is (and keeps focus) as the way changes.
    if (party != null && all.size > 1) SettingLines {
        ChoiceLine(
            stringResource(R.string.watch_party_titles), PartyTime.WAYS.map { (id, name, _) -> id to name.text() }, party.titles,
            modifier = if (party.separate) first else Modifier, note = PartyTime.WAYS.firstOrNull { it.first == party.titles }?.third?.text(),
        ) { onChange(schedule.copy(party = party.sharing(it, all))) }
    }
    if (party?.separate == true) {
        all.forEach { t ->
            val time = party.of(t.id) ?: PartyTime(emptyList(), party.hour, party.minute)
            fun set(to: PartyTime) = onChange(schedule.copy(party = party.with(t, to)))
            LinesHeading(t.name)
            SettingLines {
                DaysLine(time.days, none = { set(time.copy(days = emptyList())) }) { i -> set(time.copy(days = (if (i in time.days) time.days - i else time.days + i).sorted())) }
                if (time.days.isNotEmpty()) ChoiceLine(
                    stringResource(R.string.watch_partners_time), GroupSchedule.HOURS.map { it to GroupSchedule.clockOf(it, 0).text() }, time.hour.takeIf { time.minute == 0 },
                    none = GroupSchedule.clockOf(time.hour, time.minute).text(),
                ) { set(time.copy(hour = it, minute = 0)) }
            }
        }
        return
    }
    SettingLines {
        DaysLine(party?.days.orEmpty(), none = { onChange(schedule.copy(party = null)) }, first) { i ->
            val now = party?.days.orEmpty()
            val days = (if (i in now) now - i else now + i).sorted()
            onChange(schedule.copy(party = if (days.isEmpty()) null else (party ?: PartyTime(emptyList())).copy(days = days)))
        }
        if (party != null) ChoiceLine(
            stringResource(R.string.watch_partners_time), GroupSchedule.HOURS.map { it to GroupSchedule.clockOf(it, 0).text() }, party.hour.takeIf { party.minute == 0 },
            none = GroupSchedule.clockOf(party.hour, party.minute).text(),
        ) { onChange(schedule.copy(party = party.copy(hour = it, minute = 0))) }
    }
}

/**
 * What the Companion says about the user's groups' watch parties, as it happens (reminders,
 * postponements, requests to agree to, the start-without question), or tonight's party opened by
 * hand: a dialog (Join first, focused), in the player too ([inPlayer]), which plays on meanwhile;
 * starting the party there closes it (its place kept) for the party's part. Easy mode keeps Join
 * and Not tonight.
 */
@Composable
fun WatchPartyPrompt(container: AppContainer, inPlayer: Boolean, easy: Boolean, onPlay: (MediaItem) -> Unit) {
    val news by container.parties.asking.collectAsState()
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    note?.let { text ->
        val ok = remember { FocusRequester() }
        TvDialog({ note = null }, width = 560) {
            Text(text)
            Button(onClick = { note = null }, modifier = Modifier.focusRequester(ok)) { Text(stringResource(R.string.watch_party_ok)) }
        }
        TakeFocus(ok, text)
        LaunchedEffect(text) { delay(6_000); note = null }
    }
    val n = news ?: return
    // Over the player too ([inPlayer]), taking focus: it plays on meanwhile, and closing the prompt gives focus back to the player.
    val prompt = container.parties.prompt(n, easy) ?: return
    val options by container.parties.options.collectAsState()
    options?.let { found ->
        var problem by remember { mutableStateOf<String?>(null) }
        SessionPartDialog(container, found, problem, onBack = { container.parties.keepChoice() }) { o -> scope.launch { problem = container.parties.pick(o) } }
        return
    }
    WatchPartyDialog(prompt, onDismiss = { container.parties.dismiss() }) { choice ->
        scope.launch {
            when (val out = container.parties.choose(n, choice)) {
                is PartyOutcome.Start -> {
                    val error = container.startParty(out)
                    if (error != null) note = error else onPlay(out.choice.episode)
                }
                is PartyOutcome.Done -> note = out.message
                is PartyOutcome.Failed -> note = out.message
                PartyOutcome.Joined -> Unit
            }
        }
    }
}

/** What the session could play instead, by cover: what the group has yet to watch first, then what it has (the one it plays now focused). */
@Composable
fun SessionPartDialog(container: AppContainer, options: List<dev.nitrate.core.partners.PartyOption>, problem: String? = null, onBack: () -> Unit, onChoose: (dev.nitrate.core.partners.PartyOption) -> Unit) {
    val first = remember { FocusRequester() }
    val start = options.indexOfFirst { it.plays }.coerceAtLeast(0)
    val ids = options.map { it.coverId }
    val covers by androidx.compose.runtime.produceState(emptyMap<String, MediaItem>(), ids) { value = dev.nitrate.android.partners.groupCovers(container.server, ids) }
    TvDialog(onBack, width = 860) {
        Text(dev.nitrate.core.words.words("partners_party_choose_title").text(), style = MaterialTheme.typography.headlineSmall)
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        androidx.compose.foundation.lazy.LazyRow(
            state = androidx.compose.foundation.lazy.rememberLazyListState(start),
            horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 14.dp),
        ) {
            itemsIndexed(options, key = { _, o -> o.runId + o.partId }) { i, o ->
                SessionCover(
                    covers[o.coverId]?.let { container.server.imageUrl(it, dev.nitrate.core.model.ImageKind.PRIMARY, 420) }, o.name, o.note?.text(),
                    if (i == start) Modifier.focusRequester(first) else Modifier,
                ) { onChoose(o) }
            }
        }
        OutlinedButton(onClick = onBack) { Text(stringResource(R.string.close)) }
    }
    TakeFocus(first)
}

/** Something a session can play: its cover, and its name and [part] under it. */
@Composable
private fun SessionCover(url: String?, name: String, part: String?, modifier: Modifier, onClick: () -> Unit) {
    Column(Modifier.width(128.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        androidx.tv.material3.Card(
            onClick = onClick,
            modifier = Modifier.width(128.dp).height(192.dp).semantics { contentDescription = listOfNotNull(name, part).joinToString(", ") }.then(modifier),
            shape = androidx.tv.material3.CardDefaults.shape(MaterialTheme.shapes.medium),
            border = themedCardFrame(),
        ) { GroupCover(url, name) }
        Column(Modifier.clearAndSetSemantics {}) {
            Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            part?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
        }
    }
}

/** The prompt's dialog: who and when, then its buttons (Join first, focused). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WatchPartyDialog(prompt: PartyPrompt, onDismiss: () -> Unit, onChoose: (PartyChoice) -> Unit) {
    val first = remember(prompt) { FocusRequester() }
    TvDialog(onDismiss, width = 760) {
        Text(prompt.title.text(), style = MaterialTheme.typography.headlineSmall)
        prompt.text.text().lines().forEachIndexed { i, line ->
            Text(line, color = if (i == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            prompt.choices.forEachIndexed { i, c ->
                val m = if (i == 0) Modifier.focusRequester(first) else Modifier
                if (i == 0) Button(onClick = { onChoose(c) }, modifier = m) { Text(c.label.text()) }
                else OutlinedButton(onClick = { onChoose(c) }, modifier = m) { Text(c.label.text()) }
            }
            if (prompt.choices.none { it == PartyChoice.Ok }) OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
    }
    TakeFocus(first, prompt)
}

/**
 * A schedule change someone in one of the user's groups asked for ("Sam asks to change the
 * schedule of The Bear to Thursdays 7pm. Agree?": Yes focused, No, Later), or a note when one
 * passes, fails or lapses (OK). Back (or Later) puts the question away: it stays first in the
 * card's choices and in Settings → Watch groups. In the player too ([inPlayer]), which plays on.
 * Waits while a watch party prompt shows.
 */
@Composable
fun ScheduleChangePrompt(container: AppContainer, inPlayer: Boolean) {
    val news by container.scheduleAsks.showing.collectAsState()
    val party by container.parties.asking.collectAsState()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val n = news ?: return
    val prompt = dev.nitrate.core.partners.SchedulePrompt.of(n) ?: return
    // Over the player too (it plays on); after a watch party's prompt.
    if (party != null) return
    ScheduleAskDialog(prompt, error, onLater = { error = null; container.scheduleAsks.dismiss(n) }) { yes ->
        scope.launch { error = container.scheduleAsks.answer(n, yes) }
    }
}

/** The schedule prompt's dialog: the question with Yes (focused), No and Later, or the outcome with OK. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleAskDialog(prompt: dev.nitrate.core.partners.SchedulePrompt, error: String? = null, onLater: () -> Unit, onAnswer: (Boolean) -> Unit) {
    val first = remember(prompt) { FocusRequester() }
    TvDialog(onLater, width = 640) {
        Text(prompt.title.text(), style = MaterialTheme.typography.headlineSmall)
        Text(prompt.text.text())
        if (prompt.asks) Text(
            stringResource(R.string.watch_party_majority_decides),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (prompt.asks) {
                Button(onClick = { onAnswer(true) }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.watch_party_yes)) }
                OutlinedButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.watch_party_no)) }
                OutlinedButton(onClick = onLater) { Text(stringResource(R.string.watch_party_later)) }
            } else Button(onClick = onLater, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.watch_party_ok)) }
        }
    }
    TakeFocus(first, prompt)
}


/**
 * "Tommy started a Live Group Session · S1:E4 of The Bear": someone in a group started a Live Group Session.
 * Off the player a dialog with Join focused (late: "Join at 12:30", "Start from the beginning");
 * Join opens the player, which waits for the countdown. In a player too, taking focus while it plays
 * on; Join there closes it (its place kept) for the session's part.
 */
@Composable
fun SessionJoinPrompt(container: AppContainer, inPlayer: Boolean, easy: Boolean) {
    val asking by container.groupSessions.asking.collectAsState()
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    val s = asking ?: return
    // Over the player too, taking focus: it plays on meanwhile; Join closes it (its place kept) for the session's part.
    val prompt = dev.nitrate.core.partners.SessionPrompt.of(s, container.groupSessions.serverNow(), easy, onMyOwn = container.groupSessions.offersOwnWay) ?: return
    SessionJoinDialog(prompt, problem, onDismiss = { container.groupSessions.dismiss() }) { c ->
        scope.launch { problem = container.groupSessions.choose(s, c) }
    }
}

/** The join prompt's dialog: who started it and what, then Join (focused), the beginning for a late joiner, Not now. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionJoinDialog(prompt: dev.nitrate.core.partners.SessionPrompt, problem: String? = null, onDismiss: () -> Unit, onChoose: (dev.nitrate.core.partners.SessionChoice) -> Unit) {
    val first = remember(prompt) { FocusRequester() }
    TvDialog(onDismiss, width = 760) {
        Text(prompt.title.text(), style = MaterialTheme.typography.headlineSmall)
        Text(prompt.text.text())
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            prompt.choices.forEachIndexed { i, c ->
                val m = if (i == 0) Modifier.focusRequester(first) else Modifier
                if (i == 0) Button(onClick = { onChoose(c) }, modifier = m) { Text(c.label.text()) }
                else OutlinedButton(onClick = { onChoose(c) }, modifier = m) { Text(c.label.text()) }
            }
        }
    }
    TakeFocus(first, prompt.sessionId)
}

/**
 * A part the group watched live has ended here: what it goes on with, chosen by whoever is first for
 * everyone in the session, over the ended player. With no choice in time (or Back), the player closes.
 */
@Composable
fun ContinuePrompt(container: AppContainer) {
    val choosing by container.groupSessions.choosing.collectAsState()
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    val c = choosing ?: run { problem = null; return }
    ContinueDialog(container, c, problem, onEnd = { container.groupSessions.endForMe() }) { o -> scope.launch { problem = container.groupSessions.continueWith(o) } }
}

/** The group's titles by their covers, each with its next part (the first focused), and how long there is to choose. */
@Composable
fun ContinueDialog(container: AppContainer, choosing: dev.nitrate.core.partners.SessionChoosing, problem: String? = null, onEnd: () -> Unit, onChoose: (dev.nitrate.core.partners.SessionOption) -> Unit) {
    val first = remember { FocusRequester() }
    val ids = choosing.options.map { it.titleId }
    val covers by androidx.compose.runtime.produceState(emptyMap<String, MediaItem>(), ids) { value = dev.nitrate.android.partners.groupCovers(container.server, ids) }
    val left by androidx.compose.runtime.produceState(choosing.untilMs - container.groupSessions.serverNow(), choosing.untilMs) {
        while (value > 0) { delay(1_000); value = choosing.untilMs - container.groupSessions.serverNow() }
    }
    val groups = container.partners.collectAsState().value?.groups.orEmpty()
    TvDialog(onEnd, width = 860) {
        Text(dev.nitrate.core.words.words("partners_continue_title").text(), style = MaterialTheme.typography.headlineSmall)
        Text(dev.nitrate.core.words.words("partners_continue_text", dev.nitrate.core.partners.SessionSync.clock(left)).text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 14.dp)) {
            itemsIndexed(choosing.options, key = { _, o -> o.runId }) { i, o ->
                val name = groups.firstOrNull { it.id == o.runId }?.let { groupTitleName(it) } ?: o.title
                SessionCover(
                    covers[o.titleId]?.let { container.server.imageUrl(it, dev.nitrate.core.model.ImageKind.PRIMARY, 420) }, name, o.part?.text(),
                    if (i == 0) Modifier.focusRequester(first) else Modifier,
                ) { onChoose(o) }
            }
        }
        OutlinedButton(onClick = onEnd) { Text(dev.nitrate.core.words.words("partners_continue_end").text()) }
    }
    TakeFocus(first)
}

/**
 * Asks to watch together on the TV: someone's ask ("Grandma would like to watch together · S1:E4 of
 * The Bear · now"; "Start it" focused, then Not now), over the player too, taking focus while it plays
 * on; the reminder when a later one this user took is due; what the user's own asks came to (a short
 * message); and starting one here as host ([onPlay] plays its part, in place of a player open).
 */
@Composable
fun WatchAskPrompt(container: AppContainer, onPlay: (dev.nitrate.core.model.MediaItem) -> Unit) {
    val asks = container.groupAsks
    val asking by asks.asking.collectAsState()
    val due by asks.due.collectAsState()
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    var said by remember { mutableStateOf<Words?>(null) }
    LaunchedEffect(asks) { asks.toAsker.collect { said = it } }
    LaunchedEffect(asks) {
        asks.starts.collect { a ->
            val (item, error) = container.startAsked(a)
            if (item != null) onPlay(item) else problem = error
        }
    }
    said?.let { text ->
        TvDialog({ said = null }, width = 640) {
            Text(stringResource(R.string.watch_party_watch_together), style = MaterialTheme.typography.headlineSmall)
            Text(text.text())
            val ok = remember { FocusRequester() }
            Button(onClick = { said = null }, modifier = Modifier.focusRequester(ok)) { Text(stringResource(R.string.watch_party_ok)) }
            TakeFocus(ok, text)
        }
        LaunchedEffect(text) { delay(8_000); said = null }
        return
    }
    due?.let { a ->
        val (title, text) = dev.nitrate.core.partners.AskPrompt.due(a)
        AskDialog(a.id + "due", title.text(), text.text(), problem, stringResource(R.string.watch_party_start_now), onYes = { asks.startDue(true) }, onNo = { asks.startDue(false) })
        return
    }
    val a = asking ?: run {
        problem?.let { p -> AskDialog("problem", stringResource(R.string.watch_party_start_failed), p, null, stringResource(R.string.watch_party_ok), onYes = { problem = null }, onNo = null) }
        return
    }
    val clock = { ms: Long -> java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(ms)) }
    val (title, text) = dev.nitrate.core.partners.AskPrompt.question(a, clock)
    AskDialog(a.id, title.text(), text.text(), problem, dev.nitrate.core.partners.AskPrompt.startLabel(a, clock).text(), onYes = { scope.launch { problem = asks.take(a) } }, onNo = { asks.decline(a) })
}

/** An ask's dialog: the question, its yes (focused at once), and Not now (Back too) when there's one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskDialog(key: String, title: String, text: String, problem: String?, yes: String, onYes: () -> Unit, onNo: (() -> Unit)?) {
    val first = remember(key) { FocusRequester() }
    TvDialog(onNo ?: onYes, width = 760) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(text)
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onYes, modifier = Modifier.focusRequester(first)) { Text(yes) }
            if (onNo != null) OutlinedButton(onClick = onNo) { Text(stringResource(R.string.watch_party_not_now)) }
        }
    }
    TakeFocus(first, key)
}
