package dev.raven.mobile.ui

import dev.raven.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.raven.android.partners.PartyOutcome
import dev.raven.core.partners.GroupSchedule
import dev.raven.core.partners.PartyChoice
import dev.raven.core.partners.PartyPrompt
import dev.raven.core.partners.PartyTime
import kotlinx.coroutines.launch
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.watch_party_titles
import dev.raven.mobile.ui.res.close
import dev.raven.mobile.ui.res.watch_party_decides
import dev.raven.mobile.ui.res.watch_party_later
import dev.raven.mobile.ui.res.watch_party_no
import dev.raven.mobile.ui.res.watch_party_ok
import dev.raven.mobile.ui.res.watch_party_title
import dev.raven.mobile.ui.res.watch_party_yes
import org.jetbrains.compose.resources.stringResource

/**
 * The schedule picker's watch party: none, every day, with each release ([releases]: the server keeps
 * that) or one or more days, at a time ("Thursdays 8pm"). It
 * holds nothing back; changing it later passes by majority like the rest of the schedule. With several
 * [titles], how the sessions share them out as well: one for all of them, in turn, or one each at its own time.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PartyTimePicker(schedule: GroupSchedule, titles: List<dev.raven.core.partners.GroupTitle> = emptyList(), releases: Boolean = false, onChange: (GroupSchedule) -> Unit) {
    val party = schedule.party
    Text(stringResource(Res.string.watch_party_title), style = MaterialTheme.typography.labelLarge)
    Text(GroupSchedule.SESSION_NOTE.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val all = titles.distinctBy { it.id }
    if (party != null && all.size > 1) {
        ChoiceLine(stringResource(Res.string.watch_party_titles), PartyTime.WAYS.map { (id, name, _) -> id to name.text() }, party.titles, note = PartyTime.WAYS.firstOrNull { it.first == party.titles }?.third?.text()) {
            onChange(schedule.copy(party = party.sharing(it, all)))
        }
    }
    if (party?.separate == true) all.forEach { t ->
        val time = party.of(t.id) ?: PartyTime(emptyList(), party.hour, party.minute)
        Text(t.name, style = MaterialTheme.typography.titleSmall)
        DaysAndTime(time, schedule, releases) { onChange(schedule.copy(party = party.with(t, it))) }
    } else DaysAndTime(party ?: PartyTime(emptyList()), schedule, releases) { onChange(schedule.copy(party = it.takeIf { p -> p.meets })) }
    schedule.partyLabel?.let { Text(it.text(), style = MaterialTheme.typography.titleSmall) }
}

/** A session's days (none: no session) and, with any, its time. */
@Composable
private fun DaysAndTime(time: PartyTime, schedule: GroupSchedule, releases: Boolean, onChange: (PartyTime) -> Unit) = SettingLines {
    DaysLine(time.days, time.answers(schedule, releases).map { (name, on, to) -> Triple(name.text(), on) { onChange(to) } }) { onChange(time.toggled(it)) }
    if (time.meets) TimeLine(time.hour, time.minute) { h, m -> onChange(time.copy(hour = h, minute = m)) }
}

/**
 * What the Companion says about the user's groups' watch parties as it happens (the reminder,
 * postponements, requests to agree to, the start-without question), or tonight's party opened by
 * hand: an in-app sheet. Join starts the watch party when the user is first (through the guards);
 * easy mode keeps Join and Not tonight. Over the player too ([inPlayer]): it plays on meanwhile, and
 * starting the party closes it (its place kept) for the party's part.
 */
@Composable
fun WatchPartyPrompt(actions: AppActions, inPlayer: Boolean) {
    val container = actions.container
    val news by container.parties.asking.collectAsState()
    val easy = LocalDisplayPrefs.current.easyMode
    val platform = dev.raven.mobile.platform.rememberPlatformActions()
    val scope = rememberCoroutineScope()
    val n = news ?: return
    val prompt = container.parties.prompt(n, easy) ?: return
    val options by container.parties.options.collectAsState()
    options?.let { found ->
        SessionPartSheet(actions, found, onBack = { container.parties.keepChoice() }) { o -> scope.launch { container.parties.pick(o)?.let(platform.toast) } }
        return
    }
    WatchPartySheet(prompt, onDismiss = { container.parties.dismiss() }) { choice ->
        scope.launch {
            when (val out = container.parties.choose(n, choice)) {
                is PartyOutcome.Start -> {
                    val error = container.startParty(out)
                    if (error != null) platform.toast(error) else {
                        // In place of what's playing (its place kept as the player closes).
                        if (inPlayer) actions.nav.popBackStack()
                        actions.play(out.choice.episode, false)
                    }
                }
                is PartyOutcome.Done -> out.message?.let(platform.toast)
                is PartyOutcome.Failed -> platform.toast(out.message)
                PartyOutcome.Joined -> Unit
            }
        }
    }
}

/** What the session could play instead, by cover: what the group has yet to watch first, then what it has. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionPartSheet(actions: AppActions, options: List<dev.raven.core.partners.PartyOption>, onBack: () -> Unit, onChoose: (dev.raven.core.partners.PartyOption) -> Unit) {
    RavenSheet(onDismissRequest = onBack) { SessionPartChoices(actions, options, onChoose) }
}

/** The sheet's contents (also shot on its own in the screenshot tests). */
@Composable
fun SessionPartChoices(actions: AppActions, options: List<dev.raven.core.partners.PartyOption>, onChoose: (dev.raven.core.partners.PartyOption) -> Unit) {
    val server = actions.container.server
    val ids = options.map { it.coverId }
    val covers by androidx.compose.runtime.produceState(emptyMap<String, dev.raven.core.model.MediaItem>(), ids) { value = dev.raven.android.partners.groupCovers(server, ids) }
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(dev.raven.core.words.words("partners_party_choose_title").text(), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
        ) {
            items(options.size, key = { options[it].runId + options[it].partId }) { i ->
                val o = options[i]
                SessionCover(covers[o.coverId]?.let { server.imageUrl(it, dev.raven.core.model.ImageKind.PRIMARY, 320) }, o.name, o.note?.text()) { onChoose(o) }
            }
        }
    }
}

/** The prompt as a sheet: who and when, then its buttons (Join first). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WatchPartySheet(prompt: PartyPrompt, onDismiss: () -> Unit, onChoose: (PartyChoice) -> Unit) {
    RavenSheet(onDismissRequest = onDismiss) {
        WatchPartyChoices(prompt, onDismiss, onChoose)
    }
}

/** The sheet's contents (also shot on its own in the screenshot tests). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WatchPartyChoices(prompt: PartyPrompt, onDismiss: () -> Unit, onChoose: (PartyChoice) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(prompt.title.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        prompt.text.text().lines().forEachIndexed { i, line ->
            Text(line, style = if (i == 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium, color = if (i == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            prompt.choices.forEachIndexed { i, c ->
                if (i == 0) Button(onClick = { onChoose(c) }) { Text(c.label.text()) } else OutlinedButton(onClick = { onChoose(c) }) { Text(c.label.text()) }
            }
        }
        if (prompt.choices.none { it == PartyChoice.Ok }) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) }
    }
}

/**
 * A schedule change someone in one of the user's groups asked for, as the Companion tells it ("Sam
 * asks to change the schedule of The Bear to Thursdays 7pm. Agree?": Yes / No / Later), or how one
 * went (OK): an in-app sheet. Dismissing it is Later: the vote stays first in the title's group
 * choices and in Settings → Watch groups. Over the player too (it plays on); not while a watch
 * party prompt shows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleChangePrompt(actions: AppActions, inPlayer: Boolean) {
    val container = actions.container
    val news by container.scheduleAsks.showing.collectAsState()
    val party by container.parties.asking.collectAsState()
    val platform = dev.raven.mobile.platform.rememberPlatformActions()
    val scope = rememberCoroutineScope()
    val n = news ?: return
    // Over the player too (it plays on); after a watch party's prompt.
    if (party != null) return
    val prompt = dev.raven.core.partners.SchedulePrompt.of(n) ?: return
    RavenSheet(onDismissRequest = { container.scheduleAsks.dismiss(n) }) {
        ScheduleChangeChoices(prompt, onLater = { container.scheduleAsks.dismiss(n) }) { yes ->
            scope.launch { container.scheduleAsks.answer(n, yes)?.let(platform.toast) }
        }
    }
}

/** The schedule sheet's contents (also shot on its own in the screenshot tests): the question with Yes, No and Later, or the outcome with OK. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleChangeChoices(prompt: dev.raven.core.partners.SchedulePrompt, onLater: () -> Unit, onAnswer: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(prompt.title.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(prompt.text.text(), style = MaterialTheme.typography.bodyLarge)
        if (prompt.asks) Text(
            stringResource(Res.string.watch_party_decides),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (prompt.asks) {
                Button(onClick = { onAnswer(true) }) { Text(stringResource(Res.string.watch_party_yes)) }
                OutlinedButton(onClick = { onAnswer(false) }) { Text(stringResource(Res.string.watch_party_no)) }
                TextButton(onClick = onLater) { Text(stringResource(Res.string.watch_party_later)) }
            } else Button(onClick = onLater) { Text(stringResource(Res.string.watch_party_ok)) }
        }
    }
}
