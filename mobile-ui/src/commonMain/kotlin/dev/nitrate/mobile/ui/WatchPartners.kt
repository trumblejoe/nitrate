package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.core.words.Words
import dev.nitrate.android.words.text
import dev.nitrate.android.words.string
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.PartnerProgress
import dev.nitrate.core.partners.WatchPartners
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.watch_partners_accept
import dev.nitrate.mobile.ui.res.watch_partners_add
import dev.nitrate.mobile.ui.res.watch_partners_add_to_title
import dev.nitrate.mobile.ui.res.watch_partners_answer
import dev.nitrate.mobile.ui.res.watch_partners_ask_group
import dev.nitrate.mobile.ui.res.watch_partners_ask_title
import dev.nitrate.mobile.ui.res.watch_partners_ask_when
import dev.nitrate.mobile.ui.res.watch_partners_asked_toast
import dev.nitrate.mobile.ui.res.watch_partners_asks
import dev.nitrate.mobile.ui.res.watch_partners_back
import dev.nitrate.mobile.ui.res.watch_partners_binge
import dev.nitrate.mobile.ui.res.watch_partners_change_schedule_title
import dev.nitrate.mobile.ui.res.watch_partners_choose_library
import dev.nitrate.mobile.ui.res.watch_partners_counted_with
import dev.nitrate.mobile.ui.res.watch_partners_decline
import dev.nitrate.mobile.ui.res.watch_partners_done
import dev.nitrate.mobile.ui.res.watch_partners_each_release
import dev.nitrate.mobile.ui.res.watch_partners_every_days
import dev.nitrate.mobile.ui.res.watch_partners_every_other_week
import dev.nitrate.mobile.ui.res.watch_partners_every_week
import dev.nitrate.mobile.ui.res.watch_partners_find_hint
import dev.nitrate.mobile.ui.res.watch_partners_first_part
import dev.nitrate.mobile.ui.res.watch_partners_found
import dev.nitrate.mobile.ui.res.watch_partners_group_session
import dev.nitrate.mobile.ui.res.watch_partners_hour_earlier
import dev.nitrate.mobile.ui.res.watch_partners_hour_later
import dev.nitrate.mobile.ui.res.watch_partners_invitations
import dev.nitrate.mobile.ui.res.watch_partners_no_invitations
import dev.nitrate.mobile.ui.res.watch_partners_invite_into
import dev.nitrate.mobile.ui.res.watch_partners_invite_schedule
import dev.nitrate.mobile.ui.res.watch_partners_leave
import dev.nitrate.mobile.ui.res.watch_partners_live_ask_about
import dev.nitrate.mobile.ui.res.watch_partners_live_start
import dev.nitrate.mobile.ui.res.watch_partners_live_title
import dev.nitrate.mobile.ui.res.watch_partners_spoilers_title
import dev.nitrate.mobile.ui.res.watch_partners_leave_last
import dev.nitrate.mobile.ui.res.watch_partners_leave_others
import dev.nitrate.mobile.ui.res.watch_partners_leave_title
import dev.nitrate.mobile.ui.res.watch_partners_loading
import dev.nitrate.mobile.ui.res.watch_partners_move_down
import dev.nitrate.mobile.ui.res.watch_partners_move_up
import dev.nitrate.mobile.ui.res.watch_partners_new_group
import dev.nitrate.mobile.ui.res.watch_partners_next
import dev.nitrate.mobile.ui.res.watch_partners_no_groups
import dev.nitrate.mobile.ui.res.watch_partners_no_titles
import dev.nitrate.mobile.ui.res.watch_partners_not_now
import dev.nitrate.mobile.ui.res.watch_partners_nothing_found
import dev.nitrate.mobile.ui.res.watch_partners_nothing_recent
import dev.nitrate.mobile.ui.res.watch_partners_numbers_symbols
import dev.nitrate.mobile.ui.res.watch_partners_outgoing_expire
import dev.nitrate.mobile.ui.res.watch_partners_outgoing_line
import dev.nitrate.mobile.ui.res.watch_partners_from_titles
import dev.nitrate.mobile.ui.res.watch_partners_people
import dev.nitrate.mobile.ui.res.watch_partners_pick_many
import dev.nitrate.mobile.ui.res.watch_partners_picked
import dev.nitrate.mobile.ui.res.watch_partners_private
import dev.nitrate.mobile.ui.res.watch_partners_private_by_admin
import dev.nitrate.mobile.ui.res.watch_partners_private_detail
import dev.nitrate.mobile.ui.res.watch_partners_recently_watched
import dev.nitrate.mobile.ui.res.watch_partners_release_schedule
import dev.nitrate.mobile.ui.res.watch_partners_now_most_agree
import dev.nitrate.mobile.ui.res.watch_partners_now_one_agrees
import dev.nitrate.mobile.ui.res.watch_partners_screen_title
import dev.nitrate.mobile.ui.res.watch_partners_send
import dev.nitrate.mobile.ui.res.watch_partners_send_failed
import dev.nitrate.mobile.ui.res.watch_partners_send_invite
import dev.nitrate.mobile.ui.res.watch_partners_sent
import dev.nitrate.mobile.ui.res.watch_partners_start
import dev.nitrate.mobile.ui.res.watch_partners_stay
import dev.nitrate.mobile.ui.res.watch_partners_time_at
import dev.nitrate.mobile.ui.res.watch_partners_titles
import dev.nitrate.mobile.ui.res.watch_partners_together
import dev.nitrate.mobile.ui.res.watch_partners_together_off
import dev.nitrate.mobile.ui.res.watch_partners_together_on
import dev.nitrate.mobile.ui.res.watch_partners_user_name
import dev.nitrate.mobile.ui.res.watch_partners_user_names
import dev.nitrate.mobile.ui.res.watch_partners_waiting
import dev.nitrate.mobile.ui.res.watch_partners_watch_with_title
import dev.nitrate.mobile.ui.res.watch_partners_with
import dev.nitrate.mobile.ui.res.watch_partners_would_see_you
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.getString

/** Where the user's watch partners are in the show on screen (empty: none); spoiler hiding keeps only Together groups' ([WatchPartners.spoilerProgress]). */
val LocalPartnerProgress = staticCompositionLocalOf<List<PartnerProgress>> { emptyList() }

/** The user's watch groups and invites (null: none known, or no watch partners). */
val LocalPartnersInfo = compositionLocalOf<dev.nitrate.core.partners.PartnersInfo?> { null }

/** Where the user stands in each title they watch with a group, by title id (empty without any). */
val LocalGroupStandings = compositionLocalOf { emptyMap<String, dev.nitrate.core.partners.KeepUp>() }

/**
 * Whether an episode still is blurred: unwatched by the user, or (on a shared show) by a partner;
 * and, whatever the user's spoiler settings, anything a group's schedule locks for them now.
 */
@Composable
fun spoilerStill(item: MediaItem): Boolean {
    val info = LocalPartnersInfo.current
    val progress = WatchPartners.spoilerProgress(LocalPartnerProgress.current, info)
    return dev.nitrate.core.partners.Spoilers.picture(LocalDisplayPrefs.current, item, progress, info, lockedNow(item))
}

/** Whether a description waits behind "Show": by the same rules as [spoilerStill] (films too). */
@Composable
fun descriptionHidden(item: MediaItem): Boolean {
    val info = LocalPartnersInfo.current
    val progress = WatchPartners.spoilerProgress(LocalPartnerProgress.current, info)
    return dev.nitrate.core.partners.Spoilers.description(LocalDisplayPrefs.current, item, progress, info, lockedNow(item))
}

/**
 * [items] as every screen shows them (core `Spoilers.safe`): an episode that would give something
 * away named "Episode 5", without its description and blurred; a film's description held back. Rows,
 * details pages, the player and playlists all show these, so none can skip the rule.
 */
/** Stands in for the episode number while the name is written ([spoilerSafe]). */
private const val NUMBER_MARK = 987654321

@Composable
fun spoilerSafe(items: List<MediaItem>): List<MediaItem> {
    val prefs = LocalDisplayPrefs.current
    val info = LocalPartnersInfo.current
    val standings = LocalGroupStandings.current
    val progress = WatchPartners.spoilerProgress(LocalPartnerProgress.current, info)
    // A hidden episode's name, written here once: "Episode 5" with the number put in.
    val numbered = dev.nitrate.core.words.words("spoiler_episode_n", NUMBER_MARK).text()
    val plain = dev.nitrate.core.words.words("spoiler_episode").text()
    val startName = dev.nitrate.core.partners.TogetherRow.START_NAME.text()
    val startAbout = dev.nitrate.core.partners.TogetherRow.START_ABOUT.text()
    val written: (dev.nitrate.core.words.Words) -> String = { w ->
        when (w) {
            dev.nitrate.core.partners.TogetherRow.START_NAME -> startName
            dev.nitrate.core.partners.TogetherRow.START_ABOUT -> startAbout
            else -> (w.args.firstOrNull() as? Int)?.let { numbered.replace(NUMBER_MARK.toString(), it.toString()) } ?: plain
        }
    }
    return androidx.compose.runtime.remember(items, prefs, info, standings, progress, numbered, plain, startName) {
        items.map { i -> dev.nitrate.core.partners.Spoilers.safe(i, prefs, progress, info, blurs = dev.nitrate.mobile.platform.pictureBlurWorks, written = written) { dev.nitrate.core.partners.PartLock.of(it, info, standings) != null } }
    }
}

/** [item]'s story where it's shown at all: What's shown's Plot overviews on and nothing held back for spoilers; else null. */
@Composable
fun plotOf(item: MediaItem): String? =
    item.overview?.takeIf { LocalDisplayPrefs.current.overview && !descriptionHidden(item) }

/** Blurs a picture of [item] when it's shown spoiler-safe ([spoilerSafe]). */
fun androidx.compose.ui.Modifier.spoilerBlur(item: MediaItem): androidx.compose.ui.Modifier =
    if (item.spoiler) this.then(androidx.compose.ui.Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp)) else this

/** One item as screens show it (see the list form). */
@Composable
fun spoilerSafe(item: MediaItem): MediaItem = spoilerSafe(listOf(item)).first()

/** Rows as screens show them: each row's titles spoiler-safe. */
@Composable
fun spoilerSafeRows(rows: List<dev.nitrate.core.rows.MediaRow>): List<dev.nitrate.core.rows.MediaRow> {
    // A group watching now comes first in Watching together.
    @Suppress("NAME_SHADOWING") val rows = rows.map { dev.nitrate.core.partners.TogetherRow.liveFirst(it, LocalPartnersInfo.current) }
        // Several groups: the row has one group's cards at a time, its names above them.
        .let { r -> val tabs = togetherTabs(r); val chosen = LocalTogetherCards.current?.choice?.id; r.map { dev.nitrate.core.partners.TogetherTabs.only(it, tabs, chosen) } }
    val all = spoilerSafe(rows.flatMap { it.items })
    return androidx.compose.runtime.remember(rows, all) {
        var at = 0
        rows.map { r -> r.copy(items = all.subList(at, at + r.items.size).also { at += r.items.size }) }
    }
}

/** Whether a group's schedule locks [item] for the user now (not out yet, or for watching together). */
@Composable
private fun lockedNow(item: MediaItem): Boolean =
    dev.nitrate.core.partners.PartLock.of(item, LocalPartnersInfo.current, LocalGroupStandings.current) != null

/** Whether this server has watch partners (the Companion plugin). */
@Composable
fun partnersAvailable(actions: AppActions): Boolean {
    val companion by actions.container.companion.collectAsState()
    val enabled by actions.container.plugins.enabledIds.collectAsState(emptySet())
    return companion?.features?.contains(WatchPartners.FEATURE) == true && dev.nitrate.core.partners.WatchPartnersPlugin.ID in enabled
}

/**
 * Whether the Watching together row's cards are handled (and the row shown): Watch groups on for this
 * device, and the server not known to lack watch partners. Before the server's answer this run (it's
 * asked for as the app starts) the row shows at once, as it loaded: it only exists where the server has them.
 */
@Composable
fun togetherRowOn(actions: AppActions): Boolean {
    val companion by actions.container.companion.collectAsState()
    val enabled by actions.container.plugins.enabledIds.collectAsState(emptySet())
    return dev.nitrate.core.partners.WatchPartnersPlugin.ID in enabled && (companion == null || companion?.features?.contains(WatchPartners.FEATURE) == true)
}

/** The partners' progress on a show, for its details pages. */
@Composable
fun rememberPartnerProgress(actions: AppActions, seriesId: String?): List<PartnerProgress> {
    val available = partnersAvailable(actions)
    val partners by actions.container.partners.collectAsState()
    return produceState(emptyList<PartnerProgress>(), seriesId, available, partners) {
        value = if (seriesId == null || !available) emptyList() else runCatching { actions.server.partnerProgress(seriesId) }.getOrDefault(emptyList())
    }.value
}

/**
 * Invites someone to watch a show together: into one of the user's groups for it, or as a new
 * group. Someone listed (people who aren't private), or anyone by exact user name.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WatchWithDialog(actions: AppActions, series: MediaItem, groupId: String? = null, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val info by actions.container.partners.collectAsState()
    val people by produceState(emptyList<dev.nitrate.core.writing.UserRef>()) { value = runCatching { actions.server.partnerPeople() }.getOrDefault(emptyList()) }
    val groups = info?.whole.orEmpty().filter { it.watches(series.id) }
    var target by remember { mutableStateOf(groupId?.let(dev.nitrate.core.partners.GroupIds::whole)) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var typed by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    val sentText = stringResource(Res.string.watch_partners_sent)
    var error by remember { mutableStateOf<String?>(null) }
    var schedule by remember { mutableStateOf(dev.nitrate.core.partners.GroupSchedule()) }
    val inGroup = groups.firstOrNull { it.id == target }?.others?.map { it.id }.orEmpty().toSet()
    // People known from other groups (private ones too: they already shared a group), then everyone listed.
    val known = info?.groups.orEmpty().flatMap { it.others }
    val everyone = (known + people).distinctBy { it.id }.filter { it.id !in inGroup }
    fun send() {
        error = null
        scope.launch {
            val titles = groups.firstOrNull { it.id == target }?.titles?.distinctBy { it.id } ?: listOf(dev.nitrate.core.partners.GroupTitle(series.id, series.name))
            runCatching { actions.server.askPartner(chosen, typed.takeIf { chosen == null }, series.id, series.name, target, schedule.takeIf { target == null }, titles) }
                .onSuccess {
                    result = sentText
                    actions.container.refreshPartners()
                }
                .onFailure { error = it.said() }
        }
    }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.watch_partners_watch_with_title, groups.firstOrNull { it.id == target }?.titleNames?.text() ?: series.name)) },
        text = {
            Column(Modifier.fadingScroll(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (result != null) Text(result!!) else {
                    if (groups.isNotEmpty()) {
                        Text(stringResource(Res.string.watch_partners_invite_into), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(target == null, { target = null }, label = { Text(stringResource(Res.string.watch_partners_new_group)) })
                            groups.forEach { g -> FilterChip(target == g.id, { target = g.id }, label = { Text(stringResource(Res.string.watch_partners_with, g.label.text())) }) }
                        }
                    }
                    if (everyone.isNotEmpty()) {
                        Text(stringResource(Res.string.watch_partners_people), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            everyone.forEach { u -> FilterChip(chosen == u.id, { chosen = if (chosen == u.id) null else u.id; typed = "" }, label = { Text(u.name) }) }
                        }
                    }
                    OutlinedTextField(
                        typed, { typed = it; if (it.isNotBlank()) chosen = null },
                        label = { Text(stringResource(Res.string.watch_partners_user_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    // A new group's schedule is the inviter's choice; accepting agrees to it.
                    if (target == null) SchedulePicker(schedule, lockable(actions)) { schedule = it }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            if (result != null) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.watch_partners_done)) }
            else TextButton(onClick = ::send, enabled = chosen != null || typed.isNotBlank()) { Text(stringResource(Res.string.watch_partners_send)) }
        },
        dismissButton = { if (result == null) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/**
 * A group's schedule: the release schedule (Binge, every 2 days, every 3 days or weekly with its
 * day, and the time new parts open), the Live Group Session (optional days and time), the
 * Together switch and, where the server keeps it ([lockable]), "If someone plays ahead", with what
 * they mean.
 */
@Composable
fun SchedulePicker(schedule: dev.nitrate.core.partners.GroupSchedule, lockable: Boolean = true, titles: List<dev.nitrate.core.partners.GroupTitle> = emptyList(), started: Set<String> = emptySet(), shared: Boolean = true, onChange: (dev.nitrate.core.partners.GroupSchedule) -> Unit) {
    PacePicker(schedule, titles, started, onChange)
    PartyTimePicker(schedule, if (shared) titles else emptyList(), onChange)
    TogetherSwitch(schedule, onChange)
    if (lockable) PlayAheadPicker(schedule, onChange)
}

/** Whether the server keeps a schedule's "If someone plays ahead" (Companion feature `schedulelock`; older plugins drop it). */
@Composable
fun lockable(actions: AppActions): Boolean =
    actions.container.companion.collectAsState().value?.features?.contains(dev.nitrate.core.partners.GroupSchedule.LOCK_FEATURE) == true

/**
 * "If someone plays ahead": Ask first (the default) or Don't allow, with what the choice means.
 * Only while the schedule holds something back (paced, or Together on): binge with Together off has nothing to lock.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayAheadPicker(schedule: dev.nitrate.core.partners.GroupSchedule, onChange: (dev.nitrate.core.partners.GroupSchedule) -> Unit) {
    if (!schedule.active) return
    val g = dev.nitrate.core.partners.GroupSchedule
    Text(g.PLAY_AHEAD.text(), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        g.LOCK_CHOICES.forEach { (locked, label) -> FilterChip(schedule.locked == locked, { onChange(schedule.copy(locked = locked)) }, label = { Text(label.text()) }) }
    }
    Text(schedule.lockNote.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * The release schedule: Binge, Daily, Every few days (2–7), Weekly (any days, every week or every
 * other week) or Monthly (a day of the month); the time new parts open (any hour, in 15-minute
 * steps), how many each release opens, whether the first part waits for the first release, and with
 * several [titles] Separate or Sequential (in an order set here).
 * Then the titles followed on their broadcast schedule instead, each from its own year.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PacePicker(schedule: dev.nitrate.core.partners.GroupSchedule, titles: List<dev.nitrate.core.partners.GroupTitle> = emptyList(), started: Set<String> = emptySet(), onChange: (dev.nitrate.core.partners.GroupSchedule) -> Unit) {
    PaceChoices(schedule, titles, onChange)
    BroadcastPicker(schedule, titles, started, onChange)
}

/** A schedule's time of day (new parts opening, a live session): an hour back or on, and the minutes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TimeOfDay(hour: Int, minute: Int, onChange: (hour: Int, minute: Int) -> Unit) {
    val g = dev.nitrate.core.partners.GroupSchedule
    val hourEarlier = stringResource(Res.string.watch_partners_hour_earlier)
    val hourLater = stringResource(Res.string.watch_partners_hour_later)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(Res.string.watch_partners_time_at), Modifier.padding(end = 8.dp))
        TextButton(onClick = { onChange((hour - 1).mod(24), minute) }, modifier = Modifier.semantics { contentDescription = hourEarlier }) { Text("−") }
        Text(g.clockOf(hour, minute).text(), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = { onChange((hour + 1).mod(24), minute) }, modifier = Modifier.semantics { contentDescription = hourLater }) { Text("+") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        g.MINUTES.forEach { m -> FilterChip(minute == m, { onChange(hour, m) }, label = { Text(":" + m.toString().padStart(2, '0')) }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaceChoices(schedule: dev.nitrate.core.partners.GroupSchedule, titles: List<dev.nitrate.core.partners.GroupTitle>, onChange: (dev.nitrate.core.partners.GroupSchedule) -> Unit) {
    val g = dev.nitrate.core.partners.GroupSchedule
    @Composable fun label(text: String) = Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
    label(stringResource(Res.string.watch_partners_release_schedule))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        g.CADENCES.forEach { (id, name) -> FilterChip(g.pickerCadence(schedule.cadence) == id, { onChange(schedule.picked(id)) }, label = { Text(name.text()) }) }
    }
    Text(schedule.paceNote.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!schedule.paced) return
    when (g.pickerCadence(schedule.cadence)) {
        g.EVERY_FEW_DAYS -> {
            val every = when (schedule.cadence) { g.DAYS2 -> 2; g.DAYS3 -> 3; else -> schedule.everyDays }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (2..7).forEach { n -> FilterChip(every == n, { onChange(schedule.copy(cadence = g.EVERY_FEW_DAYS, everyDays = n)) }, label = { Text(pluralStringResource(Res.plurals.watch_partners_every_days, n, n)) }) }
            }
        }
        g.WEEKLY -> {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                g.DAYS.forEachIndexed { i, d -> FilterChip(i in schedule.days, { onChange(schedule.toggleDay(i)) }, label = { Text(Words("", listOf(d.copy(short = true))).text()) }) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1 to stringResource(Res.string.watch_partners_every_week), 2 to stringResource(Res.string.watch_partners_every_other_week)).forEach { (n, name) -> FilterChip(schedule.everyWeeks == n, { onChange(schedule.copy(everyWeeks = n)) }, label = { Text(name) }) }
            }
        }
        g.MONTHLY -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(g.monthDayLine(schedule.monthDay).text(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp))
            TextButton(onClick = { onChange(schedule.copy(monthDay = (schedule.monthDay - 2).mod(28) + 1)) }) { Text("−") }
            TextButton(onClick = { onChange(schedule.copy(monthDay = schedule.monthDay % 28 + 1)) }) { Text("+") }
        }
    }
    TimeOfDay(schedule.hour, schedule.minute) { h, m -> onChange(schedule.copy(hour = h, minute = m)) }
    label(stringResource(Res.string.watch_partners_each_release))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        g.PER_RELEASE.forEach { (n, name) -> FilterChip(schedule.perRelease == n, { onChange(schedule.copy(perRelease = n)) }, label = { Text(name.text()) }) }
    }
    label(stringResource(Res.string.watch_partners_first_part))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        g.FIRST_CHOICES.forEach { (on, name) -> FilterChip(schedule.firstLocked == on, { onChange(schedule.copy(firstLocked = on)) }, label = { Text(name.text()) }) }
    }
    if (titles.size > 1) {
        label(stringResource(Res.string.watch_partners_titles))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            g.ORDER_CHOICES.forEach { (on, name) -> FilterChip(schedule.sequential == on, { onChange(schedule.copy(sequential = on)) }, label = { Text(name.text()) }) }
        }
        if (schedule.sequential) {
            val ordered = schedule.ordered(titles)
            ordered.forEachIndexed { i, t ->
                val moveUp = stringResource(Res.string.watch_partners_move_up, t.name)
                val moveDown = stringResource(Res.string.watch_partners_move_down, t.name)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ${t.name}", Modifier.weight(1f))
                    TextButton(onClick = { onChange(schedule.moved(titles, t.id, -1)) }, enabled = i > 0, modifier = Modifier.semantics { contentDescription = moveUp }) { Text("▲") }
                    TextButton(onClick = { onChange(schedule.moved(titles, t.id, 1)) }, enabled = i < ordered.lastIndex, modifier = Modifier.semantics { contentDescription = moveDown }) { Text("▼") }
                }
            }
        }
    }
}

/** The Keep pace switch: the whole line toggles it, and says what it does. */
@Composable
fun TogetherSwitch(schedule: dev.nitrate.core.partners.GroupSchedule, onChange: (dev.nitrate.core.partners.GroupSchedule) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(schedule.together, role = androidx.compose.ui.semantics.Role.Switch) { onChange(schedule.copy(together = it)) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(Res.string.watch_partners_together), style = MaterialTheme.typography.titleMedium)
            Text(schedule.togetherNote.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(schedule.together, onCheckedChange = null)
    }
}

/** Asks the group to change its schedule: it takes effect once most of the group agrees (both, in a pair). */
@Composable
fun ScheduleChangeDialog(actions: AppActions, group: dev.nitrate.core.partners.WatchGroup, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    // The whole group's, whichever of its titles this was opened from.
    @Suppress("NAME_SHADOWING") val group = remember { actions.container.partners.value?.wholeGroup(group.id) ?: group }
    var schedule by remember { mutableStateOf(group.schedule ?: dev.nitrate.core.partners.GroupSchedule()) }
    var error by remember { mutableStateOf<String?>(null) }
    var asked by remember { mutableStateOf(false) }
    if (asked) {
        NitrateDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.watch_partners_change_schedule_title, dev.nitrate.core.partners.Viewing.name(group).text())) },
            text = { Text(dev.nitrate.core.playlists.BroadcastWords.asked.text()) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
        )
        return
    }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.watch_partners_change_schedule_title, dev.nitrate.core.partners.Viewing.name(group).text())) },
        text = {
            Column(Modifier.fadingScroll(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    (group.schedule?.label?.text() ?: stringResource(Res.string.watch_partners_binge)).let { now ->
                        if (group.others.size == 1) stringResource(Res.string.watch_partners_now_one_agrees, now, group.label.text()) else stringResource(Res.string.watch_partners_now_most_agree, now)
                    }, style = MaterialTheme.typography.bodySmall,
                )
                SchedulePicker(schedule, lockable(actions), group.allTitles.distinctBy { it.id }, remember(group) { actions.container.startedInGroup(group) }, actions.container.sessionTitles()) { schedule = it }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { scope.launch { error = actions.container.proposeSchedule(group.id, schedule); if (error == null) { if (actions.container.askedGroup(group.id)) asked = true else onDismiss() } } }) { Text(stringResource(Res.string.watch_partners_ask_group)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/**
 * What an invite means ([dev.nitrate.core.partners.InviteSummary]): what, with whom and exactly who
 * learns the user's name and progress, as labelled lines; then the group's schedule as short points.
 */
@Composable
fun InviteDetails(summary: dev.nitrate.core.partners.InviteSummary, note: dev.nitrate.core.words.Words?) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        summary.lines.forEach { (label, value) ->
            Column {
                Text(label.text(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(value.text(), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (summary.rules.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.watch_partners_invite_schedule), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                summary.rules.forEach { rule ->
                    Row {
                        Text("•", Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
                        Text(rule.text(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        summary.agrees?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        note?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
    }
}

/** Settings → Watch partners: privacy, invites, and the user's groups. */
@OptIn(ExperimentalLayoutApi::class)
/**
 * Invites and privacy (Settings → Your watching, and the Watch groups page): whether others can find
 * the user, invitations waiting for an answer, and the user's own invitations still waiting. Each
 * group's own buttons (schedule, invite, leave) are on its group page.
 */
@Composable
fun WatchPartnersScreen(actions: AppActions) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    val info by container.partners.collectAsState()
    var privacy by remember { mutableStateOf<dev.nitrate.core.partners.Privacy?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var answeringInvite by remember { mutableStateOf<dev.nitrate.core.partners.IncomingRequest?>(null) }
    LaunchedEffect(Unit) {
        container.refreshPartners()
        privacy = runCatching { container.server.privacy() }.getOrNull()
    }
    fun act(block: suspend () -> Unit) = scope.launch {
        error = null
        runCatching { block() }.onFailure { error = it.said() }
        container.refreshPartners()
    }
    Column(Modifier.fillMaxSize().fadingScroll().padding(horizontal = ScreenPadding, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.watch_partners_screen_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        privacy?.let { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.watch_partners_private), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (p.byAdmin) stringResource(Res.string.watch_partners_private_by_admin) else stringResource(Res.string.watch_partners_private_detail),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(p.isPrivate, { on -> act { privacy = container.server.setPrivacy(on) } }, Modifier.labelled(stringResource(Res.string.watch_partners_private)), enabled = !p.byAdmin)
            }
        }

        val incoming = info?.incoming.orEmpty()
        SectionTitleSmall(stringResource(Res.string.watch_partners_invitations))
        if (incoming.isEmpty()) Text(
            if (info == null) stringResource(Res.string.watch_partners_loading) else stringResource(Res.string.watch_partners_no_invitations),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        run {
            // Each opens the invite's own prompt (what it agrees to, the schedule included) to answer there.
            incoming.forEach { r ->
                androidx.compose.material3.ListItem(
                    modifier = Modifier.clickable(onClick = { answeringInvite = r }),
                    headlineContent = { Text(stringResource(Res.string.watch_partners_from_titles, r.fromName, r.titleNames.text())) },
                    supportingContent = {
                        Text(stringResource(Res.string.watch_partners_would_see_you, WatchPartners.names(r.willSee).text()) + (r.schedule?.takeIf { it.kept }?.let { " · " + it.label.text() } ?: ""))
                    },
                    trailingContent = { Text(stringResource(Res.string.watch_partners_answer), color = MaterialTheme.colorScheme.primary) },
                )
            }
            answeringInvite?.let { r -> InviteAnswerDialog(actions, r) { answeringInvite = null; act { } } }
        }

        val outgoing = info?.outgoing.orEmpty()
        if (outgoing.isNotEmpty()) {
            SectionTitleSmall(stringResource(Res.string.watch_partners_waiting))
            outgoing.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.watch_partners_outgoing_line, r.titleNames.text(), r.to), modifier = Modifier.weight(1f))
                    TextButton(onClick = { act { container.server.cancelPartnerRequest(r.id) } }) { Text(stringResource(Res.string.cancel)) }
                }
            }
            Text(stringResource(Res.string.watch_partners_outgoing_expire), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.padding(bottom = 24.dp))
    }
}

/**
 * Home's "Watching together" row's own handling of its cards. [select]: a tap; true when it took
 * it (an invite, the start card), else the card opens as usual. [hold]: a long press.
 */
class TogetherCards(
    val select: (MediaItem) -> Boolean,
    val hold: (MediaItem) -> Unit,
    /** Whether a card is about watching together (an invite, a shared title): only those answer here. */
    val shares: (MediaItem) -> Boolean = { true },
    /** Which of its groups the row shows. */
    val choice: dev.nitrate.showviews.GroupChoice,
    /** A tap on the name of the group shown: its page (an invite's: the answer). */
    val openGroup: (dev.nitrate.core.partners.TogetherTab) -> Unit = {},
    /** A long press on a group's name: the whole group's own choices ([GroupMenuSheet]). */
    val holdGroup: (dev.nitrate.core.partners.TogetherTab) -> Unit = {},
) {
    /** The same, with [select] in place of its own. */
    fun selecting(select: (MediaItem) -> Boolean) = TogetherCards(select, hold, shares, choice, openGroup, holdGroup)
}

/** The groups the Watching together row among [rows] is of, by name; empty with nothing to choose between ([dev.nitrate.core.partners.TogetherTabs]). */
@Composable
fun togetherTabs(rows: List<dev.nitrate.core.rows.MediaRow>): List<dev.nitrate.core.partners.TogetherTab> =
    if (LocalTogetherCards.current == null) emptyList()
    else dev.nitrate.showviews.rememberTogetherTabs(rows, LocalPartnersInfo.current, LocalGroupStandings.current)

val LocalTogetherCards = staticCompositionLocalOf<TogetherCards?> { null }

/** Provides [LocalTogetherCards] for Home and shows what the row's cards open. */
@Composable
fun TogetherHost(actions: AppActions, enabled: Boolean, content: @Composable () -> Unit) {
    val container = actions.container
    var answering by remember { mutableStateOf<dev.nitrate.core.partners.IncomingRequest?>(null) }
    var holding by remember { mutableStateOf<MediaItem?>(null) }
    var holdingGroup by remember { mutableStateOf<String?>(null) }
    var starting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val currentActions by androidx.compose.runtime.rememberUpdatedState(actions)
    val choice = dev.nitrate.showviews.rememberGroupChoice()
    val info by container.partners.collectAsState()
    // An invite's name stands for the invite: tapped or held, its answer.
    fun invited(tab: dev.nitrate.core.partners.TogetherTab): Boolean {
        if (tab.opens != null) return false
        answering = container.partners.value?.incoming?.firstOrNull { dev.nitrate.core.partners.TogetherTabs.INVITE + it.id == tab.id }
        return true
    }
    val cards = remember(enabled, choice) {
        if (!enabled) null else TogetherCards(
            select = { item ->
                when {
                    dev.nitrate.core.partners.TogetherRow.isStart(item) -> { starting = true; true }
                    else -> dev.nitrate.core.partners.TogetherRow.inviteFor(item, container.partners.value)?.let { answering = it; true }
                        // Its group is watching now: joining them is asked first, on its own only when chosen.
                        ?: container.partners.value?.liveOn(item.watchGroupId)?.takeIf { !it.joined }?.let { live ->
                            scope.launch {
                                when (container.groupSessions.joinFirst(live)) {
                                    true -> currentActions.playOrOpen(item)
                                    null -> currentActions.open(item)
                                    false -> Unit
                                }
                            }
                            true
                        }
                        // Its session's time has come: starting it is asked first.
                        ?: dev.nitrate.core.partners.TogetherRow.readyOn(item, container.partners.value)?.let { container.parties.open(it); true } ?: false
                }
            },
            hold = { holding = it },
            shares = { item -> dev.nitrate.core.partners.TogetherRow.isShared(item, container.partners.value, container.groupStandings.value) },
            choice = choice,
            openGroup = { tab -> if (!invited(tab)) currentActions.nav.navigate(GroupRoute(tab.opens ?: tab.id)) },
            holdGroup = { tab -> if (!invited(tab)) holdingGroup = tab.id },
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalTogetherCards provides cards) { content() }
    answering?.let { r -> InviteAnswerDialog(actions, r) { answering = null } }
    holding?.let { item -> TogetherChoicesSheet(actions, item, onStart = { starting = true }, groupPages = true) { holding = null } }
    holdingGroup?.let { id ->
        val group = info?.wholeGroup(id)
        if (group == null) holdingGroup = null else GroupMenuSheet(actions, group) { holdingGroup = null }
    }
    if (starting) StartTogetherDialog(actions) { starting = false }
}

/** A tap on an invite's card: who's asking, who'd see the user, and the answer. */
@Composable
fun InviteAnswerDialog(actions: AppActions, r: dev.nitrate.core.partners.IncomingRequest, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    fun answer(choice: dev.nitrate.core.partners.TogetherChoice) = scope.launch { actions.container.runTogether(choice); onDismiss() }
    val summary = remember(r) { dev.nitrate.core.partners.InviteSummary.of(r) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(summary.heading.text()) },
        text = {
            val note by androidx.compose.runtime.produceState<Words?>(null, r.id) { value = WatchPartners.unopenableNote(WatchPartners.unopenable(actions.container.server, r.titles)) }
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) { InviteDetails(summary, note) }
        },
        // Accept, and on its own line Not now beside Decline (in the error colour: it can't be undone).
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                androidx.compose.material3.Button(onClick = { answer(dev.nitrate.core.partners.TogetherChoice.Accept(r)) }) { Text(stringResource(Res.string.watch_partners_accept)) }
                Row {
                    TextButton(onClick = { answer(dev.nitrate.core.partners.TogetherChoice.Decline(r)) }) { Text(stringResource(Res.string.watch_partners_decline), color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = onDismiss) { Text(stringResource(Res.string.watch_partners_not_now)) }
                }
            }
        },
    )
}

/**
 * An invite into a watch group as it arrives, or as the app opens with one waiting: once each time the app
 * is started, until answered. Never over a player; its card on Home and Invites and privacy keep it too.
 */
@Composable
fun PartnerInvitePrompt(actions: AppActions, inPlayer: Boolean) {
    val invite by actions.container.partnerInvite.collectAsState(null)
    val r = invite ?: return
    if (!inPlayer) androidx.compose.runtime.key(r.id) { InviteAnswerDialog(actions, r) { actions.container.partnerInviteSeen(r.id) } }
}

/** A long press on a "Watching together" card: [dev.nitrate.core.partners.TogetherRow.choices] in a sheet. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TogetherChoicesSheet(actions: AppActions, item: MediaItem, onStart: () -> Unit, groupPages: Boolean = false, onDismiss: () -> Unit) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    val info by container.partners.collectAsState()
    val standings by container.groupStandings.collectAsState()
    val prefs = LocalDisplayPrefs.current
    val series = dev.nitrate.core.partners.TogetherRow.titleOf(item, standings)
    val episodes by produceState(emptyList<MediaItem>(), series) {
        value = if (series == null || dev.nitrate.core.partners.TogetherRow.isStart(item)) emptyList()
        else runCatching { container.server.titleItems(series) }.getOrDefault(emptyList())
    }
    val choices = dev.nitrate.core.partners.TogetherRow.choices(item, info, standings, episodes, container.sessionsAvailable(), prefs.ownSpoilerShows, dev.nitrate.android.nowMs(), canAsk = container.asksAvailable(), groupPages = groupPages)
    ChoicesSheet(actions, item.seriesName ?: item.name, dev.nitrate.core.partners.TogetherRow.panelLines(item, info, standings), choices, onStart, onDismiss)
}

/** A long press on a group's name in Home's row: the whole group's own choices ([dev.nitrate.core.partners.TogetherRow.groupChoices]). */
@Composable
fun GroupMenuSheet(actions: AppActions, group: dev.nitrate.core.partners.WatchGroup, onDismiss: () -> Unit) {
    val about = listOfNotNull(group.label.takeIf { group.name.isNotBlank() }, Words.plain(groupLine(group, withNames = false)))
    ChoicesSheet(actions, group.called.text(), about, dev.nitrate.core.partners.TogetherRow.groupChoices(group, dev.nitrate.android.nowMs(), LocalDisplayPrefs.current.easyMode), onDismiss = onDismiss)
}

/** Watch groups' [choices] in a sheet, with what each of them opens. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ChoicesSheet(actions: AppActions, title: String, about: List<Words>, choices: List<dev.nitrate.core.partners.TogetherChoice>, onStart: () -> Unit = {}, onDismiss: () -> Unit) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    val info by container.partners.collectAsState()
    var live by remember { mutableStateOf<dev.nitrate.core.partners.TogetherChoice.WatchLive?>(null) }
    var spoilers by remember { mutableStateOf(false) }
    var scheduling by remember { mutableStateOf<dev.nitrate.core.partners.WatchGroup?>(null) }
    var leaving by remember { mutableStateOf<dev.nitrate.core.partners.WatchGroup?>(null) }
    var inviting by remember { mutableStateOf<String?>(null) }
    var askingWhen by remember { mutableStateOf<dev.nitrate.core.partners.TogetherChoice.AskToWatch?>(null) }
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    var adding by remember { mutableStateOf<dev.nitrate.core.partners.WatchGroup?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(c: dev.nitrate.core.partners.TogetherChoice) {
        error = null
        when (c) {
            is dev.nitrate.core.partners.TogetherChoice.WatchLive -> live = c
            is dev.nitrate.core.partners.TogetherChoice.SpoilersBy -> spoilers = true
            is dev.nitrate.core.partners.TogetherChoice.Schedule -> scheduling = c.group
            // Back to the choices, which say what it is now.
            is dev.nitrate.core.partners.TogetherChoice.OwnSpoilers -> scope.launch { val e = container.runTogether(c); if (e != null) error = e else spoilers = false }
            is dev.nitrate.core.partners.TogetherChoice.AddTitle -> adding = c.group
            // Everyone in the group here, then it plays from the group's card (it counts for them too).
            is dev.nitrate.core.partners.TogetherChoice.InTheRoom -> scope.launch {
                val e = container.runTogether(c)
                if (e != null) error = e else { onDismiss(); actions.play(c.item.copy(watchGroupId = c.groupId), false) }
            }
            // Tonight's watch party: the same sheet as its reminder.
            is dev.nitrate.core.partners.TogetherChoice.Party -> { onDismiss(); container.parties.open(c.group) }
            is dev.nitrate.core.partners.TogetherChoice.Start -> { onDismiss(); onStart() }
            is dev.nitrate.core.partners.TogetherChoice.OpenShow -> { onDismiss(); actions.nav.navigate(DetailsRoute(c.seriesId, group = c.groupId)) }
            is dev.nitrate.core.partners.TogetherChoice.GroupPage -> { onDismiss(); actions.nav.navigate(GroupRoute(c.groupId, c.titleId)) }
            is dev.nitrate.core.partners.TogetherChoice.Invite -> inviting = c.groupId
            is dev.nitrate.core.partners.TogetherChoice.Leave -> leaving = c.group
            is dev.nitrate.core.partners.TogetherChoice.AskToWatch -> askingWhen = c
            is dev.nitrate.core.partners.TogetherChoice.WatchNow -> scope.launch {
                val e = container.runTogether(c)
                // Played for the group the live session was started for (no question about watching together).
                if (e != null) error = e else { onDismiss(); actions.play(c.episode.copy(watchGroupId = c.groupId), false) }
            }
            else -> scope.launch { val e = container.runTogether(c); if (e != null) error = e else onDismiss() }
        }
    }
    adding?.let { g -> AddTitlesDialog(actions, g) { adding = null; onDismiss() }; return }
    scheduling?.let { g -> ScheduleChangeDialog(actions, g) { scheduling = null; onDismiss() }; return }
    NitrateSheet(onDismissRequest = onDismiss) {
        val ask = askingWhen
        val by = choices.filterIsInstance<dev.nitrate.core.partners.TogetherChoice.SpoilersBy>().firstOrNull()?.takeIf { spoilers }
        val start = live
        if (ask != null) AskWhenList(ask, error, onBack = { askingWhen = null }) { minutes ->
            scope.launch {
                val e = container.groupAsks.ask(ask.groupId, ask.episode.id, minutes)
                if (e != null) error = e else { onDismiss(); platform.toast(getString(Res.string.watch_partners_asked_toast, ask.names.string())) }
            }
        } else if (start != null) WatchLiveList(start, error, onBack = { live = null; error = null }, onChoose = ::run)
        else if (by != null) SpoilersByList(by, error, onBack = { spoilers = false; error = null }, onChoose = ::run)
        else TogetherChoicesList(title, about, choices, error, ::run)
    }
    leaving?.let { g ->
        NitrateDialog(
            onDismissRequest = { leaving = null },
            title = { Text(stringResource(Res.string.watch_partners_leave_title, g.titleNames.text(), g.label.text())) },
            text = { Text(if (g.others.size == 1) stringResource(Res.string.watch_partners_leave_last) else stringResource(Res.string.watch_partners_leave_others)) },
            confirmButton = { TextButton(onClick = { scope.launch { container.runTogether(dev.nitrate.core.partners.TogetherChoice.Leave(g)); leaving = null; onDismiss() } }) { Text(stringResource(Res.string.watch_partners_leave)) } },
            dismissButton = { TextButton(onClick = { leaving = null }) { Text(stringResource(Res.string.watch_partners_stay)) } },
        )
    }
    inviting?.let { groupId ->
        val g = info?.group(groupId)
        WatchWithDialog(actions, MediaItem(g?.seriesId ?: groupId, g?.seriesName ?: title, dev.nitrate.core.model.ItemKind.SERIES), groupId) { inviting = null; onDismiss() }
    }
}

/** "Ask … to watch together": when (now, or the postpone steps). Someone in the group hosts it. */
@Composable
fun AskWhenList(ask: dev.nitrate.core.partners.TogetherChoice.AskToWatch, error: String? = null, onBack: () -> Unit, onWhen: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(Res.string.watch_partners_ask_title, ask.names.text()), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(ask.what.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text(stringResource(Res.string.watch_partners_ask_when), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        dev.nitrate.core.partners.WatchAsk.WHEN.forEach { m ->
            TextButton(onClick = { onWhen(m) }) { Text(dev.nitrate.core.partners.WatchAsk.whenLabel(m).text()) }
        }
        TextButton(onClick = onBack) { Text(stringResource(Res.string.watch_partners_back)) }
    }
}

/** "Watch live together…": start it, or ask someone in the group to. */
@Composable
fun WatchLiveList(c: dev.nitrate.core.partners.TogetherChoice.WatchLive, error: String? = null, onBack: () -> Unit, onChoose: (dev.nitrate.core.partners.TogetherChoice) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(Res.string.watch_partners_live_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(c.ask.what.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        ChoiceWithAbout(stringResource(Res.string.watch_partners_live_start), c.startAbout.text()) { onChoose(c.now) }
        ChoiceWithAbout(c.askLabel.text(), stringResource(Res.string.watch_partners_live_ask_about)) { onChoose(c.ask) }
        TextButton(onClick = onBack) { Text(stringResource(Res.string.watch_partners_back)) }
    }
}

/** "Spoilers": whose progress hides this show's, what each does and how far it goes. */
@Composable
fun SpoilersByList(c: dev.nitrate.core.partners.TogetherChoice.SpoilersBy, error: String? = null, onBack: () -> Unit, onChoose: (dev.nitrate.core.partners.TogetherChoice) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(Res.string.watch_partners_spoilers_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(c.reach.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        c.options.forEach { o -> ChoiceWithAbout(o.label.text(), o.about.text(), chosen = o.on == c.own) { onChoose(o) } }
        TextButton(onClick = onBack) { Text(stringResource(Res.string.watch_partners_back)) }
    }
}

/** A line to tap with what it does under it; [chosen] (null: not one of several to pick from): the one in use, marked. */
@Composable
private fun ChoiceWithAbout(label: String, about: String, chosen: Boolean? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
            .then(if (chosen != null) Modifier.selectable(chosen, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick) else Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (chosen == true) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
    }
}

/** A panel's contents: its title, where everyone stands, and the choices under their headings (also shot on their own). */
@Composable
fun TogetherChoicesList(title: String, about: List<Words>, choices: List<dev.nitrate.core.partners.TogetherChoice>, error: String? = null, onChoose: (dev.nitrate.core.partners.TogetherChoice) -> Unit) {
    Column(Modifier.fillMaxWidth().fadingScroll().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        about.forEach { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        dev.nitrate.core.partners.TogetherRow.sections(choices).forEach { section ->
            section.heading?.let { Text(it.text(), Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
            section.choices.forEach { c ->
                TextButton(onClick = { onChoose(c) }) {
                    Text(c.label.text(), color = if (c is dev.nitrate.core.partners.TogetherChoice.Leave) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/** "Watch something with someone": the guided setup ([GroupSetupSheet]). */
@Composable
fun StartTogetherDialog(actions: AppActions, onDismiss: () -> Unit) = GroupSetupSheet(actions, onDismiss = onDismiss)

/** A group's line in lists: "With Tommy · Thursdays 7pm · Live Group Session Fridays 9pm · Together on". */
@Composable
fun groupLine(g: dev.nitrate.core.partners.WatchGroup, withNames: Boolean = true): String {
    val s = g.schedule ?: dev.nitrate.core.partners.GroupSchedule()
    return listOfNotNull(if (withNames) stringResource(Res.string.watch_partners_with, g.label.text()) else null, g.paceLine.text(), s.partyLabel?.text(), if (s.together) stringResource(Res.string.watch_partners_together_on) else stringResource(Res.string.watch_partners_together_off)).joinToString(" · ")
}

/**
 * Picks one or more titles (shows, films, playlists, collections): found by name in the search box,
 * or browsed (core `partners/TitleBrowse`): the user's libraries in the Library page's order,
 * Playlists and Collections; one opened shows its posters A–Z (a letter jumps there) or Recently
 * added, more loading as the last row scrolls into view. "Recently watched" opens a sheet. A
 * poster toggles its title; what's picked shows above. Nothing loads until opened. Easy mode: no
 * order, letters or hints.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TitlePicker(actions: AppActions, isPicked: (String) -> Boolean, picked: List<String>, onToggle: (MediaItem) -> Unit) {
    val container = actions.container
    val prefs = LocalDisplayPrefs.current
    val easy = prefs.easyMode
    var query by remember { mutableStateOf("") }
    val found by produceState(emptyList<MediaItem>(), query) {
        if (query.isBlank()) { value = emptyList(); return@produceState }
        kotlinx.coroutines.delay(350)
        value = container.togetherShows(query)
    }
    val places by produceState(emptyList<dev.nitrate.core.partners.TitleBrowse.Place>(), prefs.mobileLibraryOrder, prefs.mobileHiddenLibraries) {
        value = container.togetherPlaces(prefs)
    }
    var place by remember { mutableStateOf<dev.nitrate.core.partners.TitleBrowse.Place?>(null) }
    var order by remember { mutableStateOf(dev.nitrate.core.partners.TitleBrowse.Order.NAME) }
    var letter by remember { mutableStateOf<String?>(null) }
    var pages by remember { mutableStateOf(dev.nitrate.core.partners.TitleBrowse.Pages()) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // The first page of what's opened; a later answer for something no longer open is dropped.
    LaunchedEffect(place, order, letter) {
        pages = dev.nitrate.core.partners.TitleBrowse.Pages()
        val p = place ?: return@LaunchedEffect
        loading = true
        pages = container.togetherPage(p, order, letter, pages)
        loading = false
    }
    fun more() {
        val p = place ?: return
        if (loading || !pages.more) return
        val key = Triple(p, order, letter)
        loading = true
        scope.launch {
            val next = container.togetherPage(p, order, letter, pages)
            if (key == Triple(place, order, letter)) pages = next
            loading = false
        }
    }
    var recentOpen by remember { mutableStateOf(false) }

    OutlinedTextField(query, { query = it }, label = { Text(stringResource(Res.string.watch_partners_find_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    if (picked.isNotEmpty()) Text(stringResource(Res.string.watch_partners_picked, WatchPartners.names(picked).text()), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
    if (query.isNotBlank()) {
        Text(stringResource(Res.string.watch_partners_found), style = MaterialTheme.typography.labelLarge)
        if (found.isEmpty()) Text(stringResource(Res.string.watch_partners_nothing_found), color = MaterialTheme.colorScheme.onSurfaceVariant)
        PosterPicks(actions, spoilerSafe(found), isPicked, onToggle)
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            places.forEach { p ->
                FilterChip(place?.id == p.id, { if (place?.id != p.id) { place = p; letter = null } }, label = { Text(p.name.text()) })
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (place != null && !easy) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dev.nitrate.core.partners.TitleBrowse.Order.entries.forEach { o ->
                    FilterChip(order == o, { if (order != o) { order = o; letter = null } }, label = { Text(o.label.text()) })
                }
            } else Spacer(Modifier.weight(1f))
            androidx.compose.material3.FilledTonalButton(onClick = { recentOpen = true }) { Text(stringResource(Res.string.watch_partners_recently_watched)) }
        }
        if (place == null) {
            if (!easy) Text(stringResource(Res.string.watch_partners_choose_library), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            if (!easy && order == dev.nitrate.core.partners.TitleBrowse.Order.NAME) LetterJump(letter ?: "#") { letter = it }
            PosterPicks(actions, spoilerSafe(pages.items), isPicked, onToggle, onLastRowSeen = ::more)
            when {
                loading -> Text(stringResource(Res.string.watch_partners_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                pages.items.isEmpty() -> Text(stringResource(Res.string.watch_partners_no_titles), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (recentOpen) RecentlyWatchedSheet(actions, isPicked, onToggle) { recentOpen = false }
}

/** A–Z on one scrolling line: each letter jumps there (the one jumped to marked), "#" back to the start. */
@Composable
private fun LetterJump(current: String, onJump: (String) -> Unit) {
    val numbersLabel = stringResource(Res.string.watch_partners_numbers_symbols)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        dev.nitrate.core.partners.TitleBrowse.LETTERS.forEach { l ->
            val on = l == current
            Box(
                Modifier.size(width = 32.dp, height = 36.dp)
                    .background(if (on) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent, MaterialTheme.shapes.small)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button) { onJump(l) }
                    .semantics { contentDescription = if (l == "#") numbersLabel else l; selected = on },
                contentAlignment = Alignment.Center,
            ) { Text(l, style = MaterialTheme.typography.labelLarge, color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/**
 * Titles as a grid of posters, three across: a tap toggles one; a picked one has an outline and a
 * tick, and says "Picked". [onLastRowSeen] when the last row scrolls into view (to load more).
 * Playlists on their own are square, as their pictures are.
 */
@Composable
private fun PosterPicks(actions: AppActions, items: List<MediaItem>, isPicked: (String) -> Boolean, onToggle: (MediaItem) -> Unit, onLastRowSeen: () -> Unit = {}) {
    val square = items.isNotEmpty() && items.all { it.kind == ItemKind.PLAYLIST }
    val rows = items.chunked(3)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        rows.forEachIndexed { r, row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().then(
                    if (r == rows.lastIndex) Modifier.onGloballyPositioned { if (it.boundsInWindow().height > 0f) onLastRowSeen() } else Modifier,
                ),
            ) {
                row.forEach { item -> PosterPick(actions, item, square, isPicked(item.id), { onToggle(item) }, Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PosterPick(actions: AppActions, item: MediaItem, square: Boolean, on: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val spoken = listOfNotNull(item.name, item.productionYear?.toString(), dev.nitrate.core.partners.TogetherRow.kindLabel(item)?.text()).joinToString(", ")
    val shape = MaterialTheme.shapes.medium
    Column(modifier.toggleable(on, role = androidx.compose.ui.semantics.Role.Checkbox) { onClick() }.semantics { contentDescription = spoken }) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (square) 1f else 2f / 3f).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
                .then(if (on) Modifier.border(3.dp, accent, shape) else Modifier.border(1.dp, pageWash(0.06f), shape)),
        ) {
            val url = actions.container.server.imageUrl(item, dev.nitrate.core.model.ImageKind.PRIMARY, 480)
            if (url != null) coil3.compose.AsyncImage(
                url, contentDescription = null, contentScale = dev.nitrate.showviews.look.CoverScale,
                modifier = Modifier.fillMaxSize().then(if (spoilerStill(item)) Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp) else Modifier),
            ) else Text(item.name, Modifier.align(Alignment.Center).padding(6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 3)
            if (on) Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp)
                    .background(accent, androidx.compose.foundation.shape.CircleShape)
                    .border(1.5.dp, androidx.compose.ui.graphics.Color.White, androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Check, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(16.dp)) }
        }
        Text(item.name, style = MaterialTheme.typography.labelMedium, maxLines = if (item.kind == ItemKind.PLAYLIST) 3 else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}

/** "Recently watched" as a sheet over the picker: what was watched lately as posters, each toggling its title; it stays open for several picks. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun RecentlyWatchedSheet(actions: AppActions, isPicked: (String) -> Boolean, onToggle: (MediaItem) -> Unit, onDismiss: () -> Unit) {
    NitrateSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        RecentlyWatchedPicks(actions, isPicked, onToggle)
    }
}

/** [RecentlyWatchedSheet]'s contents (also shot on their own in the screenshot tests). */
@Composable
fun RecentlyWatchedPicks(actions: AppActions, isPicked: (String) -> Boolean, onToggle: (MediaItem) -> Unit) {
    val easy = LocalDisplayPrefs.current.easyMode
    val shows by produceState<List<MediaItem>?>(null) { value = actions.container.togetherShows("") }
    Column(Modifier.fillMaxWidth().fadingScroll().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.watch_partners_recently_watched), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (!easy) Text(stringResource(Res.string.watch_partners_pick_many), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when {
            shows == null -> Text(stringResource(Res.string.watch_partners_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
            shows!!.isEmpty() -> Text(stringResource(Res.string.watch_partners_nothing_recent), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> PosterPicks(actions, spoilerSafe(shows!!), isPicked, onToggle)
        }
    }
}

/**
 * "Watch something with someone", step by step ([dev.nitrate.core.partners.GroupSetup]), as a
 * full-screen sheet: what (one or more titles), who, the release schedule, the Live Group Session
 * (optional), Together on or off; then the invite is sent. Back steps back a page (from the first,
 * closes). Easy mode: the same steps, without the explanations.
 */
@Composable
fun GroupSetupSheet(actions: AppActions, start: dev.nitrate.core.partners.GroupSetup = dev.nitrate.core.partners.GroupSetup(), onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = dev.nitrate.mobile.platform.fullScreenDialog()) {
        GroupSetupPages(actions, start, onDismiss)
    }
}

/** [GroupSetupSheet]'s pages (also shot on their own in the screenshot tests). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupSetupPages(actions: AppActions, start: dev.nitrate.core.partners.GroupSetup = dev.nitrate.core.partners.GroupSetup(), onDismiss: () -> Unit) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    val info by container.partners.collectAsState()
    val people by produceState(emptyList<dev.nitrate.core.writing.UserRef>()) { value = runCatching { container.server.partnerPeople() }.getOrDefault(emptyList()) }
    // Several people into one group when the server can (feature `invitebatch`), else one as before.
    val several = container.companion.collectAsState().value?.features?.contains("invitebatch") == true
    var setup by remember { mutableStateOf(start) }
    if (setup.several != several) setup = setup.copy(several = several)
    var sent by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val back = { if (sent) onDismiss() else setup.back()?.let { setup = it; error = null } ?: onDismiss() }
    dev.nitrate.mobile.platform.PlatformBackHandler(enabled = true) { back() }
    fun go() {
        if (!setup.last) { setup = setup.next(); return }
        sending = true
        error = null
        scope.launch {
            runCatching { setup.send(container.server) }
                .onSuccess { sent = true; container.refreshPartners() }
                .onFailure { error = it.said() ?: getString(Res.string.watch_partners_send_failed) }
            sending = false
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(Res.string.close)) }
            Text(stringResource(Res.string.watch_partners_start), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        Column(Modifier.weight(1f).fadingScroll().padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (sent) {
                Text(stringResource(Res.string.watch_partners_sent))
                return@Column
            }
            Text(setup.heading.text(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            when (setup.step) {
                dev.nitrate.core.partners.GroupSetup.Step.WHAT -> {
                    TitlePicker(actions, setup::picked, setup.titles.map { it.name }) { setup = setup.toggle(it) }
                }
                dev.nitrate.core.partners.GroupSetup.Step.WHO -> {
                    // People known from other groups, then everyone listed (never private accounts).
                    val everyone = (info?.groups.orEmpty().flatMap { it.others } + people).distinctBy { it.id }
                    if (everyone.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        everyone.forEach { u -> FilterChip(setup.picked(u.id), { setup = setup.pick(u.id) }, label = { Text(u.name) }) }
                    }
                    OutlinedTextField(
                        setup.typed, { setup = setup.type(it) },
                        label = { Text(if (setup.several) stringResource(Res.string.watch_partners_user_names) else stringResource(Res.string.watch_partners_user_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
                dev.nitrate.core.partners.GroupSetup.Step.PACE -> {
                    PacePicker(setup.schedule, setup.titles) { setup = setup.copy(schedule = it) }
                }
                dev.nitrate.core.partners.GroupSetup.Step.SESSION -> {
                    PartyTimePicker(setup.schedule, if (actions.container.sessionTitles()) setup.titles else emptyList()) { setup = setup.copy(schedule = it) }
                }
                dev.nitrate.core.partners.GroupSetup.Step.TOGETHER -> {
                    TogetherSwitch(setup.schedule) { setup = setup.copy(schedule = it) }
                    // Whether anyone may play ahead of what the schedule and Together hold back (shown once something is held back).
                    if (lockable(actions)) PlayAheadPicker(setup.schedule) { setup = setup.copy(schedule = it) }
                    Text(setup.summary.text(), style = MaterialTheme.typography.titleSmall)
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            if (sent) Button(onClick = onDismiss) { Text(stringResource(Res.string.watch_partners_done)) }
            else {
                TextButton(onClick = back) { Text(if (setup.back() == null) stringResource(Res.string.cancel) else stringResource(Res.string.watch_partners_back)) }
                Button(onClick = ::go, enabled = setup.canGoOn && !sending) { Text(if (setup.last) stringResource(Res.string.watch_partners_send_invite) else stringResource(Res.string.watch_partners_next)) }
            }
        }
    }
}

/**
 * "Add a title to the group": pick one or more, then they're added (any member may). Full screen,
 * like the guided setup, for the picker's posters.
 */
@Composable
fun AddTitlesDialog(actions: AppActions, group: dev.nitrate.core.partners.WatchGroup, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = dev.nitrate.mobile.platform.fullScreenDialog()) {
        AddTitlesPage(actions, group, onDismiss)
    }
}

/** [AddTitlesDialog]'s page (also shot on its own in the screenshot tests). */
@Composable
fun AddTitlesPage(actions: AppActions, group: dev.nitrate.core.partners.WatchGroup, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf(emptyList<MediaItem>()) }
    var error by remember { mutableStateOf<String?>(null) }
    dev.nitrate.mobile.platform.PlatformBackHandler(enabled = true) { onDismiss() }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(Res.string.close)) }
            Text(stringResource(Res.string.watch_partners_add_to_title, group.titleNames.text()), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 2)
        }
        Column(Modifier.weight(1f).fadingScroll().padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TitlePicker(actions, { id -> picked.any { it.id == id } || group.hasAtOwnPace(id) }, picked.map { it.name }) { s ->
                if (!group.hasAtOwnPace(s.id)) picked = if (picked.any { it.id == s.id }) picked.filter { it.id != s.id } else picked + s
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            Button(onClick = { scope.launch { val e = actions.container.addGroupTitles(group.id, picked); if (e != null) error = e else onDismiss() } }, enabled = picked.isNotEmpty()) { Text(stringResource(Res.string.watch_partners_add)) }
        }
    }
}

/**
 * "Also count it for Suzy, where it's next too?" after a playback from a group's card that's
 * next in other groups too, as a sheet once the player has closed ([inPlayer]: it waits).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CountingPrompt(actions: AppActions, inPlayer: Boolean) {
    val asks by actions.container.countAsks.collectAsState()
    val ask = asks.firstOrNull() ?: return
    if (inPlayer) return
    fun answer(all: Boolean) { actions.container.saveScope.launch { actions.container.answerCounting(ask, all) } }
    NitrateSheet(onDismissRequest = { answer(false) }) {
        CountingChoices(ask, ::answer)
    }
}

/** [CountingPrompt]'s sheet contents: the question, Just this group, All groups where it's next. */
@Composable
fun CountingChoices(ask: dev.nitrate.core.partners.CountAsk, onAnswer: (all: Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(ask.question.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(Res.string.watch_partners_counted_with, ask.what, WatchPartners.names(ask.counting.groups.map { it.label }).text()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onAnswer(false) }) { Text(dev.nitrate.core.partners.CountAsk.JUST_THIS.text()) }
            androidx.compose.material3.OutlinedButton(onClick = { onAnswer(true) }) { Text(dev.nitrate.core.partners.CountAsk.ALL.text()) }
        }
    }
}

@Composable
private fun SectionTitleSmall(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))

/**
 * Opens one of group [groupId]'s titles as from its card (Watch groups' list): its page is in the
 * group (its own marks, plays counting for it), whatever kind of title it is (a show, a film, a
 * playlist, a collection).
 */
fun openInGroup(actions: AppActions, groupId: String, titleId: String) {
    actions.scope.launch {
        val title = runCatching { actions.server.getItem(titleId) }.getOrNull()
        if (title == null) actions.nav.navigate(DetailsRoute(titleId, group = groupId))
        else actions.fromGroup(groupId).open(title.copy(watchGroupId = groupId))
    }
}
