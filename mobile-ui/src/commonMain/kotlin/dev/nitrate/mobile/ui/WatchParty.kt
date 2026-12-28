package dev.nitrate.mobile.ui

import dev.nitrate.core.words.Words
import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import dev.nitrate.android.partners.PartyOutcome
import dev.nitrate.core.partners.GroupSchedule
import dev.nitrate.core.partners.PartyChoice
import dev.nitrate.core.partners.PartyPrompt
import dev.nitrate.core.partners.PartyTime
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.watch_party_decides
import dev.nitrate.mobile.ui.res.watch_party_later
import dev.nitrate.mobile.ui.res.watch_party_no
import dev.nitrate.mobile.ui.res.watch_party_none
import dev.nitrate.mobile.ui.res.watch_party_ok
import dev.nitrate.mobile.ui.res.watch_party_title
import dev.nitrate.mobile.ui.res.watch_party_yes
import org.jetbrains.compose.resources.stringResource

/**
 * The schedule picker's watch party: none, or one or more days at a time ("Thursdays 8pm"). It
 * holds nothing back; changing it later passes by majority like the rest of the schedule. With several
 * [titles], how the sessions share them out as well: one for all of them, in turn, or one each at its own time.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PartyTimePicker(schedule: GroupSchedule, titles: List<dev.nitrate.core.partners.GroupTitle> = emptyList(), onChange: (GroupSchedule) -> Unit) {
    val party = schedule.party
    Text(stringResource(Res.string.watch_party_title), style = MaterialTheme.typography.labelLarge)
    Text(GroupSchedule.SESSION_NOTE.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val all = titles.distinctBy { it.id }
    if (party != null && all.size > 1) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PartyTime.WAYS.forEach { (id, name, _) -> FilterChip(party.titles == id, { onChange(schedule.copy(party = party.sharing(id, all))) }, label = { Text(name.text()) }) }
        }
        PartyTime.WAYS.firstOrNull { it.first == party.titles }?.let { Text(it.third.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (party?.separate == true) all.forEach { t ->
        val time = party.of(t.id) ?: PartyTime(emptyList(), party.hour, party.minute)
        Text(t.name, style = MaterialTheme.typography.titleSmall)
        DaysAndTime(time) { onChange(schedule.copy(party = party.with(t, it))) }
    } else DaysAndTime(party ?: PartyTime(emptyList())) { onChange(schedule.copy(party = it.takeIf { p -> p.days.isNotEmpty() })) }
    schedule.partyLabel?.let { Text(it.text(), style = MaterialTheme.typography.titleSmall) }
}

/** A session's days (none: no session) and, with any, its hour. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DaysAndTime(time: PartyTime, onChange: (PartyTime) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(time.days.isEmpty(), { onChange(time.copy(days = emptyList())) }, label = { Text(stringResource(Res.string.watch_party_none)) })
        GroupSchedule.DAYS.forEachIndexed { i, d ->
            val on = i in time.days
            FilterChip(on, { onChange(time.copy(days = (if (on) time.days - i else time.days + i).sorted())) }, label = { Text(Words("", listOf(d.copy(short = true))).text()) })
        }
    }
    if (time.days.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GroupSchedule.HOURS.forEach { h ->
            FilterChip(time.hour == h && time.minute == 0, { onChange(time.copy(hour = h, minute = 0)) }, label = { Text(GroupSchedule.clockOf(h, 0).text()) })
        }
    }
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
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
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
private fun SessionPartSheet(actions: AppActions, options: List<dev.nitrate.core.partners.PartyOption>, onBack: () -> Unit, onChoose: (dev.nitrate.core.partners.PartyOption) -> Unit) {
    NitrateSheet(onDismissRequest = onBack) { SessionPartChoices(actions, options, onChoose) }
}

/** The sheet's contents (also shot on its own in the screenshot tests). */
@Composable
fun SessionPartChoices(actions: AppActions, options: List<dev.nitrate.core.partners.PartyOption>, onChoose: (dev.nitrate.core.partners.PartyOption) -> Unit) {
    val server = actions.container.server
    val ids = options.map { it.coverId }
    val covers by androidx.compose.runtime.produceState(emptyMap<String, dev.nitrate.core.model.MediaItem>(), ids) { value = dev.nitrate.android.partners.groupCovers(server, ids) }
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(dev.nitrate.core.words.words("partners_party_choose_title").text(), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
        ) {
            items(options.size, key = { options[it].runId + options[it].partId }) { i ->
                val o = options[i]
                SessionCover(covers[o.coverId]?.let { server.imageUrl(it, dev.nitrate.core.model.ImageKind.PRIMARY, 320) }, o.name, o.note?.text()) { onChoose(o) }
            }
        }
    }
}

/** The prompt as a sheet: who and when, then its buttons (Join first). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WatchPartySheet(prompt: PartyPrompt, onDismiss: () -> Unit, onChoose: (PartyChoice) -> Unit) {
    NitrateSheet(onDismissRequest = onDismiss) {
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
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    val scope = rememberCoroutineScope()
    val n = news ?: return
    // Over the player too (it plays on); after a watch party's prompt.
    if (party != null) return
    val prompt = dev.nitrate.core.partners.SchedulePrompt.of(n) ?: return
    NitrateSheet(onDismissRequest = { container.scheduleAsks.dismiss(n) }) {
        ScheduleChangeChoices(prompt, onLater = { container.scheduleAsks.dismiss(n) }) { yes ->
            scope.launch { container.scheduleAsks.answer(n, yes)?.let(platform.toast) }
        }
    }
}

/** The schedule sheet's contents (also shot on its own in the screenshot tests): the question with Yes, No and Later, or the outcome with OK. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleChangeChoices(prompt: dev.nitrate.core.partners.SchedulePrompt, onLater: () -> Unit, onAnswer: (Boolean) -> Unit) {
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
