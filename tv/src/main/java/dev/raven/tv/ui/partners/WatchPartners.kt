package dev.raven.tv.ui.partners

import dev.raven.android.words.said
import dev.raven.core.words.Words
import dev.raven.android.words.text
import dev.raven.android.words.string
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.theme.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import dev.raven.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.partners.PartnerProgress
import dev.raven.core.partners.WatchPartners
import dev.raven.tv.R
import dev.raven.tv.ui.components.LocalDisplayPrefs
import dev.raven.tv.ui.components.TvTextField
import dev.raven.tv.ui.lists.ChoiceLine
import dev.raven.tv.ui.lists.OptionLine
import dev.raven.tv.ui.lists.PanelDone
import dev.raven.tv.ui.lists.PlainLine
import dev.raven.tv.ui.lists.QuietButton
import dev.raven.tv.ui.lists.SettingLine
import dev.raven.tv.ui.lists.SettingLineWidth
import dev.raven.tv.ui.lists.SettingLines
import dev.raven.tv.ui.lists.TvDialog
import dev.raven.tv.ui.lists.lineEdge
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where the user's watch partners are in the show on screen (empty: none); spoiler hiding keeps only Together groups' ([WatchPartners.spoilerProgress]). */
val LocalPartnerProgress = staticCompositionLocalOf<List<PartnerProgress>> { emptyList() }

/**
 * Home's "Watching together" row's own handling of its cards (null: no watch partners here).
 * [select]: OK on a card; true when it took it (an invite, the start card), else the card opens
 * or plays as usual. [hold]: holding OK on a card, with the row's usual Customize to offer too.
 */
class TogetherCards(
    val select: (MediaItem) -> Boolean,
    val hold: (MediaItem, customize: () -> Unit) -> Unit,
    /** Whether a card is about watching together (an invite, a shared title): only those answer here. */
    val shares: (MediaItem) -> Boolean = { true },
    /** Which of its groups the row shows. */
    val choice: dev.raven.showviews.GroupChoice,
    /** OK on a group's name: its page (an invite's: the answer). Null: names only lead to their cards. */
    val openGroup: ((dev.raven.core.partners.TogetherTab) -> Unit)? = null,
    /** Holding OK on a group's name: the whole group's own choices ([GroupMenuDialog]). */
    val holdGroup: ((dev.raven.core.partners.TogetherTab) -> Unit)? = null,
)

/** The groups the Watching together row among [rows] is of, by name; empty with nothing to choose between ([dev.raven.core.partners.TogetherTabs]). */
@Composable
fun togetherTabs(rows: List<dev.raven.core.rows.MediaRow>): List<dev.raven.core.partners.TogetherTab> =
    if (LocalTogetherCards.current == null) emptyList()
    else dev.raven.showviews.rememberTogetherTabs(rows, dev.raven.tv.ui.components.LocalPartnersInfo.current, dev.raven.tv.ui.components.LocalGroupStandings.current)

/** The names above [rows]' rows, by row key: Watching together's groups, and the user's watchlists in Continue Watching and Next Up. */
@Composable
fun rowNames(rows: List<dev.raven.core.rows.MediaRow>): Map<String, dev.raven.showviews.RowNames> {
    val cards = LocalTogetherCards.current
    val tabs = togetherTabs(rows)
    val groups = rows.firstOrNull { it.key in dev.raven.core.partners.TogetherRow.ROW_KEYS }?.let { row ->
        val shown = dev.raven.core.partners.TogetherTabs.shown(tabs, cards?.choice?.id) ?: return@let null
        row.key to dev.raven.showviews.RowNames(
            tabs, shown, choose = { cards?.choice?.choose(it.id) }, use = { cards?.choice?.choose(shown.id) },
            open = { tab -> cards?.openGroup?.let { it(tab); true } ?: false }, hold = cards?.holdGroup?.let { hold -> { tab, _ -> hold(tab) } },
        )
    }
    // Easy mode: holding a list's name customizes the row, as holding one of its cards does.
    val easy = LocalDisplayPrefs.current.easyMode
    val lists = dev.raven.showviews.rememberWatchlistNames(rows)?.let { (key, n) ->
        key to if (easy) dev.raven.showviews.RowNames(n.tabs, n.shown, n.choose, n.use, n.open, hold = { _, customize -> customize?.invoke() }) else n
    }
    return listOfNotNull(groups, lists).toMap()
}

val LocalTogetherCards = staticCompositionLocalOf<TogetherCards?> { null }

/**
 * Whether an episode still is blurred: unwatched by the user, or (on a shared show) by a partner;
 * and, whatever the user's spoiler settings, anything a group's schedule locks for them now.
 */
@Composable
fun spoilerStill(item: MediaItem): Boolean {
    val info = dev.raven.tv.ui.components.LocalPartnersInfo.current
    val progress = WatchPartners.spoilerProgress(LocalPartnerProgress.current, info)
    return dev.raven.core.partners.Spoilers.picture(LocalDisplayPrefs.current, item, progress, info, lockedNow(item))
}

/** Whether a description waits behind "Show": by the same rules as [spoilerStill] (films too). */
@Composable
fun descriptionHidden(item: MediaItem): Boolean {
    val info = dev.raven.tv.ui.components.LocalPartnersInfo.current
    val progress = WatchPartners.spoilerProgress(LocalPartnerProgress.current, info)
    return dev.raven.core.partners.Spoilers.description(LocalDisplayPrefs.current, item, progress, info, lockedNow(item))
}

/** [item]'s story where it's shown at all: What's shown's Plot overviews on and nothing held back for spoilers; else null. */
@Composable
fun plotOf(item: MediaItem): String? =
    item.overview?.takeIf { LocalDisplayPrefs.current.overview && !descriptionHidden(item) }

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
    val info = dev.raven.tv.ui.components.LocalPartnersInfo.current
    val standings = dev.raven.tv.ui.components.LocalGroupStandings.current
    val progress = WatchPartners.spoilerProgress(LocalPartnerProgress.current, info)
    // A hidden episode's name, written here once: "Episode 5" with the number put in.
    val numbered = dev.raven.core.words.words("spoiler_episode_n", NUMBER_MARK).text()
    val plain = dev.raven.core.words.words("spoiler_episode").text()
    val startName = dev.raven.core.partners.TogetherRow.START_NAME.text()
    val startAbout = dev.raven.core.partners.TogetherRow.START_ABOUT.text()
    val written: (dev.raven.core.words.Words) -> String = { w ->
        when (w) {
            dev.raven.core.partners.TogetherRow.START_NAME -> startName
            dev.raven.core.partners.TogetherRow.START_ABOUT -> startAbout
            else -> (w.args.firstOrNull() as? Int)?.let { numbered.replace(NUMBER_MARK.toString(), it.toString()) } ?: plain
        }
    }
    return androidx.compose.runtime.remember(items, prefs, info, standings, progress, numbered, plain, startName) {
        // Blur needs Android 12; before it a spoiler shows the show's picture (or none), never its own.
        items.map { i -> dev.raven.core.partners.Spoilers.safe(i, prefs, progress, info, blurs = android.os.Build.VERSION.SDK_INT >= 31, written = written) { dev.raven.core.partners.PartLock.of(it, info, standings) != null } }
    }
}

/** Blurs a picture of [item] when it's shown spoiler-safe ([spoilerSafe]); any picture of a title goes through this. */
fun Modifier.spoilerBlur(item: MediaItem): Modifier = if (item.spoiler) this.then(Modifier.blur(dev.raven.core.partners.Spoilers.BLUR_DP.dp)) else this

/** One item as screens show it (see the list form). */
@Composable
fun spoilerSafe(item: MediaItem): MediaItem = spoilerSafe(listOf(item)).first()

/** Rows as screens show them: each row's titles spoiler-safe. */
@Composable
fun spoilerSafeRows(rows: List<dev.raven.core.rows.MediaRow>): List<dev.raven.core.rows.MediaRow> {
    @Suppress("NAME_SHADOWING") val rows = rows.map { dev.raven.core.partners.TogetherRow.liveFirst(it, dev.raven.tv.ui.components.LocalPartnersInfo.current) }
    // Several groups: the row has one group's cards at a time, its names above them.
        .let { r -> val tabs = togetherTabs(r); val chosen = LocalTogetherCards.current?.choice?.id; r.map { dev.raven.core.partners.TogetherTabs.only(it, tabs, chosen) } }
        // The same with the user's watchlists in Continue Watching and Next Up.
        .let { dev.raven.showviews.shownWatchlist(it) }
    val all = spoilerSafe(rows.flatMap { it.items })
    return androidx.compose.runtime.remember(rows, all) {
        var at = 0
        rows.map { r -> r.copy(items = all.subList(at, at + r.items.size).also { at += r.items.size }) }
    }
}

/** Whether a group's schedule locks [item] for the user now (not out yet, or for watching together). */
@Composable
private fun lockedNow(item: MediaItem): Boolean =
    dev.raven.core.partners.PartLock.of(item, dev.raven.tv.ui.components.LocalPartnersInfo.current, dev.raven.tv.ui.components.LocalGroupStandings.current) != null

/** Invites someone to watch a show together: into one of the user's groups for it, or a new group. */
@Composable
fun WatchWithDialog(container: AppContainer, series: MediaItem, groupId: String? = null, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val info by container.partners.collectAsState()
    val people by produceState(emptyList<dev.raven.core.writing.UserRef>()) { value = runCatching { container.server.partnerPeople() }.getOrDefault(emptyList()) }
    val groups = info?.whole.orEmpty().filter { it.watches(series.id) }
    var target by remember { mutableStateOf(groupId?.let(dev.raven.core.partners.GroupIds::whole)) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var typed by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var schedule by remember { mutableStateOf(dev.raven.core.partners.GroupSchedule()) }
    var name by remember { mutableStateOf("") }
    val naming = canName(container)
    val taken = info?.whole.orEmpty().map { it.name }
    val focus = remember { FocusRequester() }
    var resultFocused by remember { mutableStateOf(false) }
    val inGroup = groups.firstOrNull { it.id == target }?.others?.map { it.id }.orEmpty().toSet()
    val everyone = (info?.groups.orEmpty().flatMap { it.others } + people).distinctBy { it.id }.filter { it.id !in inGroup }
    val sentText = stringResource(R.string.watch_partners_sent)
    fun send() {
        error = null
        scope.launch {
            val titles = groups.firstOrNull { it.id == target }?.titles?.distinctBy { it.id } ?: listOf(dev.raven.core.partners.GroupTitle(series.id, series.name))
            runCatching { container.server.askPartner(chosen, typed.takeIf { chosen == null }, series.id, series.name, target, schedule.takeIf { target == null }, titles, name = name.trim().takeIf { naming && target == null && it.isNotEmpty() }) }
                .onSuccess { result = sentText; container.refreshPartners() }
                .onFailure { error = it.said() }
        }
    }
    TvDialog(onDismiss, width = 900) {
        Text(stringResource(R.string.watch_partners_watch_with, groups.firstOrNull { it.id == target }?.titleNames?.text() ?: series.name), style = MaterialTheme.typography.headlineSmall)
        if (result != null) {
            Text(result!!)
            Box(Modifier.padding(vertical = 8.dp, horizontal = 4.dp)) {
                Button(onClick = onDismiss, modifier = Modifier.focusRequester(focus).onFocusChanged { resultFocused = it.isFocused }) { Text(stringResource(R.string.watch_partners_done)) }
            }
        } else {
            SettingLines {
                if (groups.isNotEmpty()) {
                    val newGroup = stringResource(R.string.watch_partners_new_group)
                    val places = listOf("" to newGroup) + groups.map { it.id to stringResource(R.string.watch_partners_with_label, it.label.text()) }
                    ChoiceLine(stringResource(R.string.watch_partners_invite_to), places, target.orEmpty(), none = newGroup) { target = it.ifEmpty { null } }
                }
                if (everyone.isNotEmpty()) PeopleLine(everyone, listOfNotNull(chosen), several = false) { chosen = if (chosen == it) null else it; typed = "" }
            }
            TvTextField(typed, { typed = it; if (it.isNotBlank()) chosen = null }, stringResource(R.string.watch_partners_user_name), modifier = Modifier.width(620.dp))
            // A new group's schedule is the inviter's choice; accepting agrees to it.
            if (target == null) {
                if (naming) GroupNameField(name, taken) { name = it }
                SchedulePicker(schedule, lockable(container), releases = container.sessionReleases()) { schedule = it }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = ::send, enabled = chosen != null || typed.isNotBlank()) { Text(stringResource(R.string.watch_partners_send)) }
                QuietButton(onDismiss, Modifier.focusRequester(focus)) { Text(stringResource(R.string.watch_partners_cancel)) }
            }
        }
    }
    // After sending, Done takes focus, asked until it has it (the Send button it replaces had it).
    LaunchedEffect(result) {
        repeat(20) {
            delay(50)
            runCatching { focus.requestFocus() }
            if (result == null || resultFocused) return@LaunchedEffect
        }
    }
}

/**
 * A group's schedule: the release schedule (Binge, every 2 days, every 3 days or weekly with its
 * day, and the time new parts open), the Live Group Session (optional days and time), the
 * Together switch and, where the server keeps it ([lockable]), "If someone plays ahead", with what
 * they mean.
 */
@Composable
fun SchedulePicker(schedule: dev.raven.core.partners.GroupSchedule, lockable: Boolean = true, titles: List<dev.raven.core.partners.GroupTitle> = emptyList(), started: Set<String> = emptySet(), shared: Boolean = true, releases: Boolean = false, onChange: (dev.raven.core.partners.GroupSchedule) -> Unit) {
    LinesHeading(stringResource(R.string.watch_partners_release_schedule))
    PacePicker(schedule, onChange, titles = titles, started = started)
    LinesHeading(stringResource(R.string.watch_party_picker_title))
    PartyTimePicker(schedule, onChange, titles = if (shared) titles else emptyList(), releases = releases)
    TogetherSwitch(schedule, onChange)
    if (lockable) PlayAheadPicker(schedule, onChange)
    Text(schedule.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A heading over a group of lines, set apart from the group before it and starting where the lines' words do. */
@Composable
internal fun LinesHeading(text: String) =
    Text(text, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Whether the server takes a new group's name with its invites ([dev.raven.core.partners.GroupNames.FEATURE]). */
@Composable
private fun canName(container: AppContainer): Boolean =
    container.companion.collectAsState().value?.features?.contains(dev.raven.core.partners.GroupNames.FEATURE) == true

/** A new group's name: typed, or one at random (another each press, none of those [taken] by the user's groups); left empty, it goes by its people. */
@Composable
private fun GroupNameField(name: String, taken: List<String>, first: Modifier = Modifier, onChange: (String) -> Unit) {
    val names = dev.raven.core.partners.GroupNames.RANDOM.map { it.text() }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        TvTextField(
            name, { onChange(it.take(WatchPartners.NAME_LENGTH)) }, stringResource(R.string.group_name_field), first.width(520.dp),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
        )
        OutlinedButton(onClick = { onChange(dev.raven.core.partners.GroupNames.another(names, name, taken)) }) { Text(stringResource(R.string.group_name_random)) }
    }
    Text(stringResource(R.string.group_name_about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Whether the server keeps a schedule's "If someone plays ahead" (Companion feature `schedulelock`; older plugins drop it). */
@Composable
fun lockable(container: AppContainer): Boolean =
    container.companion.collectAsState().value?.features?.contains(dev.raven.core.partners.GroupSchedule.LOCK_FEATURE) == true

/**
 * "If someone plays ahead": Ask first (the default) or Don't allow, as one line; its choices say what each means.
 * Only while the schedule holds something back (paced, or Together on): binge with Together off has nothing to lock.
 */
@Composable
fun PlayAheadPicker(schedule: dev.raven.core.partners.GroupSchedule, onChange: (dev.raven.core.partners.GroupSchedule) -> Unit, first: Modifier = Modifier) {
    if (!schedule.active) return
    val g = dev.raven.core.partners.GroupSchedule
    // Both answers explained together, each by its name.
    val note = listOf(false, true).map { schedule.copy(locked = it).lockNote.text() }.joinToString("\n\n")
    ChoiceLine(g.PLAY_AHEAD.text(), g.LOCK_CHOICES.map { (locked, label) -> locked to label.text() }, schedule.locked, first, note = note) { onChange(schedule.copy(locked = it)) }
}

/**
 * The release schedule: Binge, Daily, Every few days (2–7), Weekly (any days, every week or every
 * other week) or Monthly (a day of the month); the time new parts open (its hour, and the
 * minutes in 15-minute steps), how many each release opens, whether the first part waits for the
 * first release, and with several [titles] Separate or Sequential (in an order set here with ▲ ▼),
 * each a quiet line opening its choices beside it.
 * Then the titles followed on their broadcast schedule instead, each from its own year.
 */
@Composable
fun PacePicker(
    schedule: dev.raven.core.partners.GroupSchedule,
    onChange: (dev.raven.core.partners.GroupSchedule) -> Unit,
    first: Modifier = Modifier,
    titles: List<dev.raven.core.partners.GroupTitle> = emptyList(),
    /** Those the group has watched some of at its own pace: their broadcast schedule can begin with that. */
    started: Set<String> = emptySet(),
) {
    PaceChoices(schedule, onChange, first, titles)
    dev.raven.tv.ui.playlist.BroadcastPicker(schedule, titles, started, onChange)
}

@Composable
private fun PaceChoices(
    schedule: dev.raven.core.partners.GroupSchedule,
    onChange: (dev.raven.core.partners.GroupSchedule) -> Unit,
    first: Modifier,
    titles: List<dev.raven.core.partners.GroupTitle>,
) {
    val g = dev.raven.core.partners.GroupSchedule
    val cadence = g.pickerCadence(schedule.cadence)
    SettingLines {
        ChoiceLine(stringResource(R.string.watch_partners_how_often), g.CADENCES.map { (id, name) -> id to name.text() }, cadence, first, note = g.CADENCE_NOTE.text()) { onChange(schedule.picked(it)) }
        if (!schedule.paced) return@SettingLines
        when (cadence) {
            g.EVERY_FEW_DAYS -> {
                val every = when (schedule.cadence) { g.DAYS2 -> 2; g.DAYS3 -> 3; else -> schedule.everyDays }
                ChoiceLine(stringResource(R.string.watch_partners_interval), (2..7).map { it to pluralStringResource(R.plurals.watch_partners_every_days, it, it) }, every) { onChange(schedule.copy(cadence = g.EVERY_FEW_DAYS, everyDays = it)) }
            }
            g.WEEKLY -> {
                DaysLine(schedule.days) { onChange(schedule.toggleDay(it)) }
                ChoiceLine(stringResource(R.string.watch_partners_repeats), listOf(1 to stringResource(R.string.watch_partners_every_week), 2 to stringResource(R.string.watch_partners_every_other_week)), schedule.everyWeeks) { onChange(schedule.copy(everyWeeks = it)) }
            }
            g.MONTHLY -> ChoiceLine(stringResource(R.string.watch_partners_month_day), (1..28).map { it to it.toString() }, schedule.monthDay) { onChange(schedule.copy(monthDay = it)) }
        }
        TimeLine(schedule.hour, schedule.minute) { h, m -> onChange(schedule.copy(hour = h, minute = m)) }
        ChoiceLine(stringResource(R.string.watch_partners_each_release), g.PER_RELEASE.map { (n, name) -> n to name.text() }, schedule.perRelease) { onChange(schedule.copy(perRelease = it)) }
        ChoiceLine(stringResource(R.string.watch_partners_first_part), g.FIRST_CHOICES.map { (on, name) -> on to name.text() }, schedule.firstLocked) { onChange(schedule.copy(firstLocked = it)) }
        if (titles.size > 1) {
            ChoiceLine(stringResource(R.string.watch_partners_titles), g.ORDER_CHOICES.map { (on, name) -> on to name.text() }, schedule.sequential, note = g.ORDER_NOTE.text()) { onChange(schedule.copy(sequential = it)) }
            if (schedule.sequential) OrderLine(schedule, titles, onChange)
        }
    }
}

/** Days of the week, any number of them, ticked in a panel that stays open, after the [answers] that are more or less than single days (each its name, whether it's chosen, and choosing it, which closes the panel). */
@Composable
internal fun DaysLine(days: List<Int>, modifier: Modifier = Modifier, answers: List<Triple<String, Boolean, () -> Unit>> = emptyList(), onToggle: (Int) -> Unit) {
    val value = answers.firstOrNull { it.second }?.first ?: dev.raven.core.words.listed(days.sorted().map { dev.raven.core.words.Weekday(it, short = true) }).text()
    SettingLine(stringResource(R.string.watch_partners_days), value, modifier) { close ->
        val first = remember { FocusRequester() }
        // Focus starts on what's chosen: an answer, else the first day.
        val answer = remember { answers.indexOfFirst { it.second } }
        val at = remember { if (answer >= 0) -1 else days.minOrNull() ?: 0 }
        answers.forEachIndexed { i, (name, on, choose) -> OptionLine(name, on, if (i == answer) Modifier.focusRequester(first) else Modifier) { choose(); close() } }
        dev.raven.core.partners.GroupSchedule.DAYS.forEachIndexed { i, d ->
            OptionLine(Words("", listOf(d)).text(), i in days, if (i == at) Modifier.focusRequester(first) else Modifier) { onToggle(i) }
        }
        PanelDone(onClose = close)
        TakeFocus(first)
    }
}

/** A schedule's time of day (new parts opening, a live session): any hour, in 15-minute steps. */
@Composable
internal fun TimeLine(hour: Int, minute: Int, onChange: (hour: Int, minute: Int) -> Unit) = dev.raven.tv.ui.lists.ClockLine(
    stringResource(R.string.watch_partners_time), hour * 60 + minute, { dev.raven.core.partners.GroupSchedule.clockOf(it / 60, it % 60).text() }, minutes = dev.raven.core.partners.GroupSchedule.MINUTES,
) { onChange(it / 60, it % 60) }

/** The order the titles go in, one after another: each moved up or down in its panel. */
@Composable
private fun OrderLine(schedule: dev.raven.core.partners.GroupSchedule, titles: List<dev.raven.core.partners.GroupTitle>, onChange: (dev.raven.core.partners.GroupSchedule) -> Unit) {
    val ordered = schedule.ordered(titles)
    SettingLine(stringResource(R.string.watch_partners_order), ordered.joinToString(", ") { it.name }) { close ->
        val done = remember { FocusRequester() }
        ordered.forEachIndexed { i, t ->
            Row(Modifier.padding(start = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}. ${t.name}", Modifier.weight(1f), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                val moveUp = stringResource(R.string.watch_partners_move_up, t.name)
                val moveDown = stringResource(R.string.watch_partners_move_down, t.name)
                // Buttons that can't move it further still take focus (so ◀▶ along the line never jumps away), and do nothing.
                QuietButton({ if (i > 0) onChange(schedule.moved(titles, t.id, -1)) }, Modifier.semantics { contentDescription = moveUp }) { Text("▲") }
                QuietButton({ if (i < ordered.lastIndex) onChange(schedule.moved(titles, t.id, 1)) }, Modifier.semantics { contentDescription = moveDown }) { Text("▼") }
            }
        }
        PanelDone(Modifier.focusRequester(done), close)
        TakeFocus(done)
    }
}

/** People listed, ticked in a panel; with [several] it stays open for more, else the one chosen closes it. */
@Composable
private fun PeopleLine(people: List<dev.raven.core.writing.UserRef>, picked: List<String>, several: Boolean, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    val names = people.filter { it.id in picked }.map { it.name }
    SettingLine(stringResource(R.string.watch_partners_people), if (names.isEmpty()) stringResource(R.string.watch_party_none) else WatchPartners.names(names).text(), modifier) { close ->
        val first = remember { FocusRequester() }
        val at = remember { people.indexOfFirst { it.id in picked }.coerceAtLeast(0) }
        people.forEachIndexed { i, u ->
            OptionLine(u.name, u.id in picked, if (i == at) Modifier.focusRequester(first) else Modifier) { onPick(u.id); if (!several) close() }
        }
        if (several) PanelDone(onClose = close)
        TakeFocus(first)
    }
}

/** The Keep pace switch: the whole line toggles it, and says what it does. */
@Composable
fun TogetherSwitch(schedule: dev.raven.core.partners.GroupSchedule, onChange: (dev.raven.core.partners.GroupSchedule) -> Unit, modifier: Modifier = Modifier) {
    androidx.tv.material3.DenseListItem(
        selected = false,
        onClick = { onChange(schedule.copy(together = !schedule.together)) },
        headlineContent = { Text(if (schedule.together) stringResource(R.string.watch_partners_together_on) else stringResource(R.string.watch_partners_together_off)) },
        supportingContent = { Text(schedule.togetherNote.text(), style = MaterialTheme.typography.bodyMedium) },
        trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = schedule.together, onCheckedChange = null) },
        modifier = modifier.lineEdge().width(SettingLineWidth),
    )
}

/** Asks the group to change its schedule: it takes effect once most of the group agrees (both, in a pair). */
@Composable
fun ScheduleChangeDialog(container: AppContainer, group: dev.raven.core.partners.WatchGroup, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    // The whole group's, whichever of its titles this was opened from.
    @Suppress("NAME_SHADOWING") val group = remember { container.partners.value?.wholeGroup(group.id) ?: group }
    var schedule by remember { mutableStateOf(group.schedule ?: dev.raven.core.partners.GroupSchedule()) }
    var error by remember { mutableStateOf<String?>(null) }
    var asked by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    if (asked) {
        TvDialog(onDismiss, width = 640) {
            val done = remember { FocusRequester() }
            Text(dev.raven.core.playlists.BroadcastWords.asked.text(), style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(done)) { Text(stringResource(R.string.close)) }
            TakeFocus(done)
        }
        return
    }
    TvDialog(onDismiss, width = 900) {
        Text(stringResource(R.string.watch_partners_change_schedule, dev.raven.core.partners.Viewing.name(group).text()), style = MaterialTheme.typography.headlineSmall)
        Text((group.schedule?.label?.text() ?: stringResource(R.string.watch_partners_binge)).let { now -> if (group.others.size == 1) stringResource(R.string.watch_partners_now_one_agrees, now, group.label.text()) else stringResource(R.string.watch_partners_now_most_agree, now) }, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SchedulePicker(schedule, lockable(container), group.allTitles.distinctBy { it.id }, remember(group) { container.startedInGroup(group) }, container.sessionTitles(), container.sessionReleases()) { schedule = it }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { scope.launch { error = container.proposeSchedule(group.id, schedule); if (error == null) { if (container.askedGroup(group.id)) asked = true else onDismiss() } } }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.watch_partners_ask_group)) }
            QuietButton(onDismiss) { Text(stringResource(R.string.watch_partners_cancel)) }
        }
    }
    TakeFocus(focus)
}

/**
 * What an invite means ([dev.raven.core.partners.InviteSummary]): what, with whom and exactly who
 * learns the user's name and progress, as labelled lines; then the group's schedule as short points.
 */
@Composable
fun InviteDetails(summary: dev.raven.core.partners.InviteSummary, note: Words?) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        summary.lines.forEach { (label, value) ->
            Column {
                Text(label.text(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(value.text(), style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (summary.rules.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.watch_partners_groups_schedule), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                summary.rules.forEach { rule ->
                    Row {
                        Text("•", Modifier.width(20.dp), style = MaterialTheme.typography.bodyLarge)
                        Text(rule.text(), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
        summary.agrees?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        note?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary) }
    }
}

/**
 * Invites and privacy (Settings → Your watching, and the Watch groups page): whether others can find
 * the user, invitations waiting for an answer, and the user's own invitations still waiting. Each
 * group's own buttons (schedule, invite, leave) are on its group page.
 */
@Composable
fun WatchPartnersScreen(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val info by container.partners.collectAsState()
    var privacy by remember { mutableStateOf<dev.raven.core.partners.Privacy?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var answeringInvite by remember { mutableStateOf<dev.raven.core.partners.IncomingRequest?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        container.refreshPartners()
        privacy = runCatching { container.server.privacy() }.getOrNull()
    }
    fun act(block: suspend () -> Unit) = scope.launch {
        error = null
        runCatching { block() }.onFailure { error = it.said() }
        container.refreshPartners()
    }
    answeringInvite?.let { r -> InviteAnswerDialog(container, r) { answeringInvite = null; act { } } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.watch_partners_title), style = MaterialTheme.typography.headlineMedium)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        item {
            val p = privacy
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(p?.isPrivate == true, { p?.let { act { privacy = container.server.setPrivacy(!it.isPrivate) } } }, enabled = p != null && !p.byAdmin, modifier = Modifier.focusRequester(first)) {
                    Text(stringResource(R.string.watch_partners_keep_private))
                }
                Text(
                    if (p?.byAdmin == true) stringResource(R.string.watch_partners_private_by_admin)
                    else stringResource(R.string.watch_partners_private_note),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val incoming = info?.incoming.orEmpty()
        item { Text(stringResource(R.string.watch_partners_invitations), style = MaterialTheme.typography.titleLarge) }
        if (incoming.isEmpty()) item {
            Text(if (info == null) stringResource(R.string.watch_partners_loading) else stringResource(R.string.watch_partners_no_invitations), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        incoming.forEach { r ->
            item(key = "in-${r.id}") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f, fill = false).then(Modifier.widthIn(max = 560.dp))) {
                        Text(stringResource(R.string.watch_partners_from_titles, r.fromName, r.titleNames.text()))
                        Text(r.schedule?.takeIf { it.kept }?.let { stringResource(R.string.watch_partners_would_see_schedule, WatchPartners.names(r.willSee).text(), it.label.text()) } ?: stringResource(R.string.watch_partners_would_see, WatchPartners.names(r.willSee).text()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val note by androidx.compose.runtime.produceState<Words?>(null, r.id) { value = WatchPartners.unopenableNote(WatchPartners.unopenable(container.server, r.titles)) }
                        note?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
                    }
                    // Answered in the invite's own prompt, which shows what accepting agrees to (the schedule too).
                    Button(onClick = { answeringInvite = r }) { Text(stringResource(R.string.watch_partners_answer)) }
                }
            }
        }
        val outgoing = info?.outgoing.orEmpty()
        if (outgoing.isNotEmpty()) {
            item { Text(stringResource(R.string.watch_partners_waiting), style = MaterialTheme.typography.titleLarge) }
            outgoing.forEach { r ->
                item(key = "out-${r.id}") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.watch_partners_outgoing, r.titleNames.text(), r.to), modifier = Modifier.width(560.dp))
                        OutlinedButton(onClick = { act { container.server.cancelPartnerRequest(r.id) } }) { Text(stringResource(R.string.watch_partners_cancel)) }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
}

/** Leaving a group, asked first: Stay focused, Leave beside it. */
@Composable
fun LeaveGroupDialog(container: AppContainer, g: dev.raven.core.partners.WatchGroup, onDismiss: () -> Unit, onLeft: () -> Unit = onDismiss) {
    val scope = rememberCoroutineScope()
    val stay = remember { FocusRequester() }
    TvDialog(onDismiss) {
        Text(stringResource(R.string.watch_partners_leave_title, g.titleNames.text(), g.label.text()), style = MaterialTheme.typography.headlineSmall)
        Text(if (g.others.size == 1) stringResource(R.string.watch_partners_leave_pair) else stringResource(R.string.watch_partners_leave_group))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(stay)) { Text(stringResource(R.string.watch_partners_stay)) }
            Button(onClick = { scope.launch { container.runTogether(dev.raven.core.partners.TogetherChoice.Leave(g)); onLeft() } }) { Text(stringResource(R.string.watch_partners_leave)) }
        }
        TakeFocus(stay)
    }
}

/**
 * Provides [LocalTogetherCards] for Home and shows what its cards open: an invite's answer, the
 * choices for a shared show, picking a show to start with, inviting, leaving.
 */
@Composable
fun TogetherHost(
    container: AppContainer,
    enabled: Boolean,
    onPlay: (MediaItem) -> Unit,
    onOpenShow: (String, String?) -> Unit,
    onOpenGroup: ((groupId: String, titleId: String?) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var answering by remember { mutableStateOf<dev.raven.core.partners.IncomingRequest?>(null) }
    var holding by remember { mutableStateOf<Pair<MediaItem, () -> Unit>?>(null) }
    var holdingGroup by remember { mutableStateOf<String?>(null) }
    var starting by remember { mutableStateOf(false) }
    val info by container.partners.collectAsState()
    val scope = rememberCoroutineScope()
    val currentPlay by androidx.compose.runtime.rememberUpdatedState(onPlay)
    val currentOpen by androidx.compose.runtime.rememberUpdatedState(onOpenShow)
    val currentGroup by androidx.compose.runtime.rememberUpdatedState(onOpenGroup)
    val opensGroups = onOpenGroup != null
    val choice = dev.raven.showviews.rememberGroupChoice()
    // An invite's name stands for the invite: pressed or held, its answer.
    fun invited(tab: dev.raven.core.partners.TogetherTab): Boolean {
        if (tab.opens != null) return false
        answering = container.partners.value?.incoming?.firstOrNull { dev.raven.core.partners.TogetherTabs.INVITE + it.id == tab.id }
        return true
    }
    val cards = remember(enabled, choice, opensGroups) {
        if (!enabled) null else TogetherCards(
            select = { item ->
                when {
                    dev.raven.core.partners.TogetherRow.isStart(item) -> { starting = true; true }
                    else -> dev.raven.core.partners.TogetherRow.inviteFor(item, container.partners.value)?.let { answering = it; true }
                        // Its group is watching now: joining them is asked first, on its own only when chosen.
                        ?: container.partners.value?.liveOn(item.watchGroupId)?.takeIf { !it.joined }?.let { live ->
                            scope.launch {
                                val alone = container.groupSessions.joinFirst(live)
                                if (alone == false) return@launch
                                if (alone == true && item.playsNow && (item.isPlayable || dev.raven.core.playback.PlayTargets.needsEpisode(item))) currentPlay(item) else currentOpen(item.id, item.watchGroupId)
                            }
                            true
                        }
                        // Its session's time has come: starting it is asked first.
                        ?: dev.raven.core.partners.TogetherRow.readyOn(item, container.partners.value)?.let { container.parties.open(it); true } ?: false
                }
            },
            hold = { item, customize -> holding = item to customize },
            shares = { item -> dev.raven.core.partners.TogetherRow.isShared(item, container.partners.value, container.groupStandings.value) },
            choice = choice,
            openGroup = if (!opensGroups) null else { tab -> if (!invited(tab)) currentGroup?.invoke(tab.opens ?: tab.id, null) },
            holdGroup = if (!opensGroups) null else { tab -> if (!invited(tab)) holdingGroup = tab.id },
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalTogetherCards provides cards) { content() }
    answering?.let { r -> InviteAnswerDialog(container, r) { answering = null } }
    holding?.let { (item, customize) ->
        TogetherChoicesDialog(container, item, info, onPlay = onPlay, onOpenShow = onOpenShow, onStart = { starting = true }, onCustomize = customize, onOpenGroup = onOpenGroup) { holding = null }
    }
    holdingGroup?.let { id ->
        val group = info?.wholeGroup(id)
        if (group == null || onOpenGroup == null) holdingGroup = null else GroupMenuDialog(container, group, onOpenGroup) { holdingGroup = null }
    }
    if (starting) StartTogetherDialog(container) { starting = false }
}

/** OK on an invite's card: who's asking, who'd see the user, and the answer. */
@Composable
fun InviteAnswerDialog(container: AppContainer, r: dev.raven.core.partners.IncomingRequest, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    fun answer(choice: dev.raven.core.partners.TogetherChoice) = scope.launch { container.runTogether(choice); onDismiss() }
    TvDialog(onDismiss, width = 720) {
        val summary = remember(r) { dev.raven.core.partners.InviteSummary.of(r) }
        Text(summary.heading.text(), style = MaterialTheme.typography.headlineSmall)
        val note by androidx.compose.runtime.produceState<Words?>(null, r.id) { value = WatchPartners.unopenableNote(WatchPartners.unopenable(container.server, r.titles)) }
        InviteDetails(summary, note)
        // Accept first (focused), Not now, and Decline last in the error colour (it can't be undone).
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { answer(dev.raven.core.partners.TogetherChoice.Accept(r)) }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.watch_partners_accept)) }
            QuietButton(onDismiss) { Text(stringResource(R.string.watch_partners_not_now)) }
            QuietButton({ answer(dev.raven.core.partners.TogetherChoice.Decline(r)) }) { Text(stringResource(R.string.watch_partners_decline), color = MaterialTheme.colorScheme.error) }
        }
    }
    TakeFocus(focus)
}

/**
 * An invite into a watch group as it arrives, or as the app opens with one waiting: once each time the app
 * is started, until answered. Never over a player; its card on Home and Invites and privacy keep it too.
 */
@Composable
fun PartnerInvitePrompt(container: AppContainer, inPlayer: Boolean) {
    val invite by container.partnerInvite.collectAsState(null)
    val r = invite ?: return
    if (!inPlayer) androidx.compose.runtime.key(r.id) { InviteAnswerDialog(container, r) { container.partnerInviteSeen(r.id) } }
}

/** Holding OK on a "Watching together" card: [dev.raven.core.partners.TogetherRow.choices], then Customize this row. */
@Composable
fun TogetherChoicesDialog(
    container: AppContainer,
    item: MediaItem,
    info: dev.raven.core.partners.PartnersInfo?,
    onPlay: (MediaItem) -> Unit,
    /** "Open the show": its id, and the group whose card it was held on (its details page then plays for that group). */
    onOpenShow: (String, String?) -> Unit,
    onStart: () -> Unit,
    /** Holding OK on a row's card: "Customize this row" last. Null (from a details page): left out. */
    onCustomize: (() -> Unit)?,
    /** Opens a group's page on a title (Home's Watching together row); null: not offered (a details page). */
    onOpenGroup: ((groupId: String, titleId: String?) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val standings by container.groupStandings.collectAsState()
    val prefs = LocalDisplayPrefs.current
    val series = dev.raven.core.partners.TogetherRow.titleOf(item, standings)
    val episodes by produceState(emptyList<MediaItem>(), series) {
        value = if (series == null || dev.raven.core.partners.TogetherRow.isStart(item)) emptyList()
        else runCatching { container.server.titleItems(series) }.getOrDefault(emptyList())
    }
    val choices = dev.raven.core.partners.TogetherRow.choices(item, info, standings, episodes, container.sessionsAvailable(), prefs.ownSpoilerShows, System.currentTimeMillis(), canAsk = container.asksAvailable(), groupPages = onOpenGroup != null)
    ChoicesPanel(
        container, item.seriesName ?: item.name, dev.raven.core.partners.TogetherRow.panelLines(item, info, standings), choices,
        onPlay = onPlay, onOpenShow = onOpenShow, onStart = onStart, onCustomize = onCustomize, onOpenGroup = onOpenGroup, onDismiss = onDismiss,
    )
}

/** Holding OK on a group's name in Home's row: the whole group's own choices ([dev.raven.core.partners.TogetherRow.groupChoices]). */
@Composable
fun GroupMenuDialog(container: AppContainer, group: dev.raven.core.partners.WatchGroup, onOpenGroup: (groupId: String, titleId: String?) -> Unit, onDismiss: () -> Unit) {
    val about = listOfNotNull(group.label.takeIf { group.name.isNotBlank() }, dev.raven.core.words.Words.plain(groupLine(group, withNames = false)))
    ChoicesPanel(
        container, group.called.text(), about, dev.raven.core.partners.TogetherRow.groupChoices(group, System.currentTimeMillis(), LocalDisplayPrefs.current.easyMode),
        onOpenGroup = onOpenGroup, onDismiss = onDismiss,
    )
}

/** Watch groups' [choices] in a side panel, under their headings, with what each of them opens. */
@Composable
private fun ChoicesPanel(
    container: AppContainer,
    title: String,
    about: List<dev.raven.core.words.Words>,
    choices: List<dev.raven.core.partners.TogetherChoice>,
    onPlay: (MediaItem) -> Unit = {},
    onOpenShow: (String, String?) -> Unit = { _, _ -> },
    onStart: () -> Unit = {},
    onCustomize: (() -> Unit)? = null,
    onOpenGroup: ((groupId: String, titleId: String?) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val info by container.partners.collectAsState()
    var live by remember { mutableStateOf<dev.raven.core.partners.TogetherChoice.WatchLive?>(null) }
    var spoilers by remember { mutableStateOf(false) }
    var askingWhen by remember { mutableStateOf<dev.raven.core.partners.TogetherChoice.AskToWatch?>(null) }
    var asked by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf<dev.raven.core.partners.WatchGroup?>(null) }
    var inviting by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf<dev.raven.core.partners.WatchGroup?>(null) }
    var scheduling by remember { mutableStateOf<dev.raven.core.partners.WatchGroup?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val context = LocalContext.current
    fun run(c: dev.raven.core.partners.TogetherChoice) {
        error = null
        when (c) {
            is dev.raven.core.partners.TogetherChoice.WatchLive -> live = c
            is dev.raven.core.partners.TogetherChoice.SpoilersBy -> spoilers = true
            is dev.raven.core.partners.TogetherChoice.Schedule -> scheduling = c.group
            is dev.raven.core.partners.TogetherChoice.AddTitle -> adding = c.group
            // Everyone in the group here, then it plays from the group's card (it counts for them too).
            is dev.raven.core.partners.TogetherChoice.InTheRoom -> scope.launch {
                val e = container.runTogether(c)
                if (e != null) error = e else { onDismiss(); onPlay(c.item.copy(watchGroupId = c.groupId)) }
            }
            // Tonight's watch party: the same prompt as its reminder.
            is dev.raven.core.partners.TogetherChoice.Party -> { onDismiss(); container.parties.open(c.group) }
            is dev.raven.core.partners.TogetherChoice.Start -> { onDismiss(); onStart() }
            is dev.raven.core.partners.TogetherChoice.OpenShow -> { onDismiss(); onOpenShow(c.seriesId, c.groupId) }
            is dev.raven.core.partners.TogetherChoice.GroupPage -> { onDismiss(); onOpenGroup?.invoke(c.groupId, c.titleId) }
            is dev.raven.core.partners.TogetherChoice.Invite -> inviting = c.groupId
            is dev.raven.core.partners.TogetherChoice.Leave -> leaving = c.group
            is dev.raven.core.partners.TogetherChoice.AskToWatch -> askingWhen = c
            is dev.raven.core.partners.TogetherChoice.WatchNow -> scope.launch {
                val e = container.runTogether(c)
                // Played for the group the live session was started for (no question about watching together).
                if (e != null) error = e else { onDismiss(); onPlay(c.episode.copy(watchGroupId = c.groupId)) }
            }
            // Back to the choices, which say what it is now.
            is dev.raven.core.partners.TogetherChoice.OwnSpoilers -> scope.launch { val e = container.runTogether(c); if (e != null) error = e else spoilers = false }
            else -> scope.launch { val e = container.runTogether(c); if (e != null) error = e else onDismiss() }
        }
    }
    asked?.let { text ->
        TvDialog(onDismiss, width = 640) {
            Text(text)
            val ok = remember { FocusRequester() }
            Button(onClick = onDismiss, modifier = Modifier.focusRequester(ok)) { Text(stringResource(R.string.watch_partners_ok)) }
            TakeFocus(ok, text)
        }
        return
    }
    askingWhen?.let { ask ->
        AskWhenDialog(ask, error, onBack = { askingWhen = null; error = null }) { minutes ->
            scope.launch {
                val e = container.groupAsks.ask(ask.groupId, ask.episode.id, minutes)
                if (e != null) error = e else asked = context.getString(R.string.watch_partners_asked, ask.names.string())
            }
        }
        return
    }
    live?.let { c ->
        val first = remember { FocusRequester() }
        TvDialog({ live = null; error = null }, width = 720) {
            Text(stringResource(R.string.watch_partners_live_title), style = MaterialTheme.typography.headlineSmall)
            Text(c.ask.what.text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            ChoiceWithAbout(stringResource(R.string.watch_partners_live_start), c.startAbout.text(), Modifier.focusRequester(first)) { run(c.now) }
            ChoiceWithAbout(c.askLabel.text(), stringResource(R.string.watch_partners_live_ask_about)) { run(c.ask) }
        }
        TakeFocus(first)
        return
    }
    // Read from the choices, so it shows what is set now.
    choices.filterIsInstance<dev.raven.core.partners.TogetherChoice.SpoilersBy>().firstOrNull()?.takeIf { spoilers }?.let { c ->
        val current = remember { FocusRequester() }
        TvDialog({ spoilers = false; error = null }, width = 720) {
            Text(stringResource(R.string.watch_partners_spoilers_title), style = MaterialTheme.typography.headlineSmall)
            Text(c.reach.text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            c.options.forEach { o ->
                val on = o.on == c.own
                ChoiceWithAbout(o.label.text(), o.about.text(), (if (on) Modifier.focusRequester(current) else Modifier).semantics { selected = on }, chosen = on) { run(o) }
            }
        }
        TakeFocus(current)
        return
    }
    adding?.let { g -> AddTitlesDialog(container, g) { adding = null; onDismiss() }; return }
    scheduling?.let { g -> ScheduleChangeDialog(container, g) { scheduling = null; onDismiss() }; return }
    if (leaving == null && inviting == null) TvDialog(onDismiss, width = 720) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        about.forEach { Text(it.text(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        dev.raven.core.partners.TogetherRow.sections(choices).forEach { section ->
            section.heading?.let { Text(it.text(), Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
            section.choices.forEach { c ->
                val m = if (c == choices.firstOrNull()) Modifier.focusRequester(focus) else Modifier
                if (c is dev.raven.core.partners.TogetherChoice.Leave) OutlinedButton(onClick = { run(c) }, modifier = m) { Text(c.label.text()) }
                else Button(onClick = { run(c) }, modifier = m) { Text(c.label.text()) }
            }
        }
        if (onCustomize != null) OutlinedButton(onClick = { onDismiss(); onCustomize() }, modifier = if (choices.isEmpty()) Modifier.focusRequester(focus) else Modifier) { Text(stringResource(R.string.watch_partners_customize_row)) }
    }
    TakeFocus(focus, choices.size, leaving, inviting)
    leaving?.let { g -> LeaveGroupDialog(container, g, onDismiss = { leaving = null }, onLeft = { leaving = null; onDismiss() }) }
    inviting?.let { groupId ->
        val g = info?.group(groupId)
        WatchWithDialog(container, MediaItem(g?.seriesId ?: groupId, g?.seriesName ?: title, dev.raven.core.model.ItemKind.SERIES), groupId) { inviting = null; onDismiss() }
    }
}

/** A choice with what it does under it; [chosen]: the one in use, marked. */
@Composable
private fun ChoiceWithAbout(label: String, about: String, modifier: Modifier = Modifier, chosen: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(onClick = onClick, modifier = modifier) { Text(if (chosen) "✓ $label" else label) }
        Text(about, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Taking a title out of the group, asked first: it goes for everyone in it. */
@Composable
fun RemoveTitleDialog(container: AppContainer, choice: dev.raven.core.partners.TogetherChoice.RemoveTitle, onDismiss: () -> Unit, onRemoved: () -> Unit) {
    val scope = rememberCoroutineScope()
    val keep = remember { FocusRequester() }
    var error by remember { mutableStateOf<String?>(null) }
    TvDialog(onDismiss) {
        Text(choice.question.text(), style = MaterialTheme.typography.headlineSmall)
        Text(choice.about.text())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(keep)) { Text(stringResource(R.string.watch_partners_cancel)) }
            Button(onClick = { scope.launch { val e = container.runTogether(choice); if (e != null) error = e else onRemoved() } }) { Text(stringResource(R.string.group_page_remove)) }
        }
        TakeFocus(keep)
    }
}

/** "Watch something with someone": the guided setup ([GroupSetupDialog]). */
@Composable
fun StartTogetherDialog(container: AppContainer, onDismiss: () -> Unit) = GroupSetupDialog(container, onDismiss = onDismiss)

/** A group's line in lists: "With Tommy · Thursdays 7pm · Live Group Session: Fridays 9pm · Together on". */
@Composable
fun groupLine(g: dev.raven.core.partners.WatchGroup, withNames: Boolean = true): String {
    val s = g.schedule ?: dev.raven.core.partners.GroupSchedule()
    return listOfNotNull(if (withNames) stringResource(R.string.watch_partners_with_label, g.label.text()) else null, g.paceLine.text(), s.partyLabel?.text(), if (s.together) stringResource(R.string.watch_partners_together_on_short) else stringResource(R.string.watch_partners_together_off_short)).joinToString(" · ")
}

/**
 * Picks one or more titles (shows, films, playlists, collections): found by name in the search box,
 * or browsed (core `partners/TitleBrowse`): the user's libraries in their menu's order, Playlists and
 * Collections; one opened shows its posters A–Z (a letter jumps there) or Recently added, more
 * loading as focus reaches the last row. "Recently watched" opens its own side panel over the
 * picker. A poster toggles its title; what's picked shows above. Nothing loads until opened. Easy
 * mode: no order, letters or hints. [onward] is the page's own button above the posters: ▶ from the
 * end of any row of them goes straight to it.
 */
@Composable
fun TitlePicker(container: AppContainer, isPicked: (String) -> Boolean, picked: List<String>, onToggle: (MediaItem) -> Unit, field: Modifier = Modifier, onward: FocusRequester? = null) {
    val prefs = LocalDisplayPrefs.current
    val easy = prefs.easyMode
    var query by remember { mutableStateOf("") }
    val found by produceState(emptyList<MediaItem>(), query) {
        if (query.isBlank()) { value = emptyList(); return@produceState }
        delay(350)
        value = container.togetherShows(query)
    }
    val places by produceState(emptyList<dev.raven.core.partners.TitleBrowse.Place>(), prefs.tvMenuStops, prefs.tvMoreStops, prefs.tvHiddenStops) {
        value = container.togetherPlaces(prefs)
    }
    var place by remember { mutableStateOf<dev.raven.core.partners.TitleBrowse.Place?>(null) }
    var order by remember { mutableStateOf(dev.raven.core.partners.TitleBrowse.Order.NAME) }
    var letter by remember { mutableStateOf<String?>(null) }
    var pages by remember { mutableStateOf(dev.raven.core.partners.TitleBrowse.Pages()) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // The first page of what's opened; a later answer for something no longer open is dropped.
    LaunchedEffect(place, order, letter) {
        pages = dev.raven.core.partners.TitleBrowse.Pages()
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
    var recentClosed by remember { mutableStateOf(0) }
    val recentButton = remember { FocusRequester() }
    var recentButtonFocused by remember { mutableStateOf(false) }

    TvTextField(query, { query = it }, stringResource(R.string.watch_partners_find_title), modifier = field.width(620.dp))
    if (picked.isNotEmpty()) Text(stringResource(R.string.watch_partners_picked, WatchPartners.names(picked).text()), color = MaterialTheme.colorScheme.primary)
    if (query.isNotBlank()) {
        Text(stringResource(R.string.watch_partners_found), style = MaterialTheme.typography.titleSmall)
        if (found.isEmpty()) Text(stringResource(R.string.watch_partners_nothing_found), color = MaterialTheme.colorScheme.onSurfaceVariant)
        PosterPicks(container, spoilerSafe(found), 7, isPicked, onToggle, onward = onward)
    } else {
        // What the posters show, on one line: the library, its order, and what was watched lately in a panel of its own.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (places.isNotEmpty()) ChoiceLine(
                stringResource(R.string.watch_partners_library), places.map { it.id to it.name.text() }, place?.id, width = 300.dp, below = true, none = stringResource(R.string.watch_party_none),
            ) { id -> if (place?.id != id) { place = places.first { it.id == id }; letter = null } }
            if (place != null && !easy) ChoiceLine(
                stringResource(R.string.watch_partners_order), dev.raven.core.partners.TitleBrowse.Order.entries.map { it to it.label.text() }, order, width = 250.dp, below = true,
            ) { if (order != it) { order = it; letter = null } }
            PlainLine(stringResource(R.string.watch_partners_recently_watched), null, { recentOpen = true }, Modifier.focusRequester(recentButton).onFocusChanged { recentButtonFocused = it.isFocused }, width = 230.dp)
        }
        val open = place
        if (open == null) {
            if (!easy) Text(stringResource(R.string.watch_partners_choose_library), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            if (!easy) {
                if (order == dev.raven.core.partners.TitleBrowse.Order.NAME) LetterJump(letter ?: "#") { letter = it }
            }
            PosterPicks(container, spoilerSafe(pages.items), 7, isPicked, onToggle, onLastRow = ::more, onward = onward)
            when {
                loading -> Text(stringResource(R.string.watch_partners_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                pages.items.isEmpty() -> Text(stringResource(R.string.watch_partners_no_titles), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (recentOpen) RecentlyWatchedPanel(container, isPicked, onToggle) { recentOpen = false; recentClosed++ }
    // Back from the panel: focus back on its button, asked until it has it (the picker's window
    // takes focus back a moment after the panel's closes).
    LaunchedEffect(recentClosed) {
        if (recentClosed == 0) return@LaunchedEffect
        repeat(30) {
            delay(60)
            if (recentButtonFocused) return@LaunchedEffect
            runCatching { recentButton.requestFocus() }
        }
    }
}

/** A–Z on one line: each letter a stop (the one jumped to marked), "#" back to the start. */
@Composable
private fun LetterJump(current: String, onJump: (String) -> Unit) {
    val numbersAndSymbols = stringResource(R.string.watch_partners_numbers_symbols)
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        dev.raven.core.partners.TitleBrowse.LETTERS.forEach { l ->
            val on = l == current
            androidx.tv.material3.Surface(
                onClick = { onJump(l) },
                modifier = Modifier.width(26.dp).semantics {
                    contentDescription = if (l == "#") numbersAndSymbols else l
                    selected = on
                },
                shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.tv.material3.MaterialTheme.shapes.small),
                colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
                    containerColor = if (on) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    focusedContainerColor = MaterialTheme.colorScheme.onSurface,
                    focusedContentColor = MaterialTheme.colorScheme.surface,
                ),
                scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.15f),
            ) {
                Text(l, style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
            }
        }
    }
}

/**
 * Titles as a grid of posters, [columns] across: OK toggles one; a picked one has an outline and a
 * tick, and says "Picked". [onLastRow] when focus reaches the last row (to load more); [first] on the
 * first poster; ▶ from a row's end goes to [onward]. Playlists on their own are square, as their pictures are, and at most five across, so
 * their long, much alike names can be read.
 */
@Composable
private fun PosterPicks(
    container: AppContainer, items: List<MediaItem>, columns: Int, isPicked: (String) -> Boolean, onToggle: (MediaItem) -> Unit,
    onLastRow: () -> Unit = {}, first: Modifier = Modifier, onward: FocusRequester? = null,
) {
    val square = items.isNotEmpty() && items.all { it.kind == ItemKind.PLAYLIST }
    val across = if (square) minOf(columns, 5) else columns
    val rows = items.chunked(across)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        rows.forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEachIndexed { c, item ->
                    PosterPick(
                        container, item, square, isPicked(item.id), { onToggle(item) },
                        (if (r == 0 && c == 0) first else Modifier)
                            .then(if (onward != null && c == row.lastIndex) Modifier.focusProperties { right = onward } else Modifier).weight(1f),
                        onFocus = { if (r == rows.lastIndex) onLastRow() },
                    )
                }
                repeat(across - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PosterPick(container: AppContainer, item: MediaItem, square: Boolean, on: Boolean, onClick: () -> Unit, modifier: Modifier, onFocus: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val spoken = listOfNotNull(item.name, item.productionYear?.toString(), dev.raven.core.partners.TogetherRow.kindLabel(item)?.text()).joinToString(", ")
    val pickedState = stringResource(R.string.watch_partners_picked_state)
    val notPickedState = stringResource(R.string.watch_partners_not_picked_state)
    Column(modifier) {
        androidx.tv.material3.Card(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().aspectRatio(if (square) 1f else 2f / 3f)
                .onFocusChanged { if (it.isFocused) onFocus() }
                .semantics {
                    contentDescription = spoken
                    selected = on
                    stateDescription = if (on) pickedState else notPickedState
                },
            scale = androidx.tv.material3.CardDefaults.scale(focusedScale = 1.06f),
            border = androidx.tv.material3.CardDefaults.border(
                focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, androidx.compose.ui.graphics.Color.White)),
            ),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                val url = container.server.imageUrl(item, dev.raven.core.model.ImageKind.PRIMARY, 360)
                if (url != null) coil3.compose.AsyncImage(url, contentDescription = null, contentScale = dev.raven.showviews.look.CoverScale, modifier = Modifier.fillMaxSize().spoilerBlur(item))
                else Text(item.name, Modifier.align(Alignment.Center).padding(6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 3, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                if (on) {
                    Box(Modifier.matchParentSize().border(3.dp, accent, MaterialTheme.shapes.medium))
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp)
                            .background(accent, androidx.compose.foundation.shape.CircleShape)
                            .border(1.5.dp, androidx.compose.ui.graphics.Color.White, androidx.compose.foundation.shape.CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Text("✓", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
        // Clear of the focused card, which grows over what's right under it.
        Text(item.name, style = MaterialTheme.typography.labelMedium, maxLines = if (item.kind == ItemKind.PLAYLIST) 3 else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
    }
}

/**
 * "Recently watched": a side panel over the picker with what was watched lately as posters, each
 * toggling its title; it stays open for several picks, and Back (or Done) closes it.
 */
@Composable
private fun RecentlyWatchedPanel(container: AppContainer, isPicked: (String) -> Boolean, onToggle: (MediaItem) -> Unit, onDismiss: () -> Unit) {
    val easy = LocalDisplayPrefs.current.easyMode
    val shows by produceState<List<MediaItem>?>(null) { value = container.togetherShows("") }
    val first = remember { FocusRequester() }
    val done = remember { FocusRequester() }
    var firstFocused by remember { mutableStateOf(false) }
    var inside by remember { mutableStateOf(false) }
    dev.raven.tv.ui.lists.TvPanel(onDismiss, width = 480) {
        val scroll = androidx.compose.foundation.rememberScrollState()
        Column(
            Modifier.fillMaxSize()
                .onFocusChanged { inside = it.hasFocus }
                // Back as a key too (as the picker's own panel does), so one press always closes it.
                .onKeyEvent { e ->
                    if (e.key != androidx.compose.ui.input.key.Key.Back && e.key != androidx.compose.ui.input.key.Key.Escape) return@onKeyEvent false
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) onDismiss()
                    true
                },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Done stays above the posters, in reach however far they're scrolled.
            HeadedButtons(stringResource(R.string.watch_partners_recently_watched)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(done)) { Text(stringResource(R.string.watch_partners_done)) }
            }
            Column(Modifier.weight(1f).fillMaxWidth().focusGroup().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!easy) Text(stringResource(R.string.watch_partners_pick_many), color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    shows == null -> Text(stringResource(R.string.watch_partners_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    shows!!.isEmpty() -> Text(stringResource(R.string.watch_partners_nothing_recent), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> PosterPicks(container, spoilerSafe(shows!!), 4, isPicked, onToggle, first = Modifier.focusRequester(first).onFocusChanged { firstFocused = it.hasFocus }, onward = done)
                }
            }
        }
    }
    // Focus on the first poster once they're in; Done until then (never nowhere). Asked until it
    // has it: the panel's window takes focus a moment after it opens.
    LaunchedEffect(shows) {
        val posters = !shows.isNullOrEmpty()
        repeat(30) {
            delay(60)
            if (if (posters) firstFocused else inside) return@LaunchedEffect
            runCatching { (if (posters) first else done).requestFocus() }
        }
    }
}

/**
 * "Watch something with someone", step by step ([dev.raven.core.partners.GroupSetup]): what
 * (one or more titles), who, the release schedule, the Live Group Session (optional), Together on
 * or off, the group's name (optional); then the invite is sent. A side panel: focus on each page's first choice, Back steps
 * back a page (from the first, closes). Easy mode: the same steps, without the explanations.
 */
@Composable
fun GroupSetupDialog(container: AppContainer, start: dev.raven.core.partners.GroupSetup = dev.raven.core.partners.GroupSetup(), onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val easy = LocalDisplayPrefs.current.easyMode
    val info by container.partners.collectAsState()
    val people by produceState(emptyList<dev.raven.core.writing.UserRef>()) { value = runCatching { container.server.partnerPeople() }.getOrDefault(emptyList()) }
    // Several people into one group when the server can (feature `invitebatch`), else one as before.
    val several = container.companion.collectAsState().value?.features?.contains("invitebatch") == true
    var setup by remember { mutableStateOf(start) }
    if (setup.several != several) setup = setup.copy(several = several)
    val naming = canName(container)
    if (setup.naming != naming) setup = setup.copy(naming = naming)
    var sent by remember { mutableStateOf(false) }
    var doneFocused by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember(setup.step, sent) { FocusRequester() }
    val back = { if (sent) onDismiss() else setup.back()?.let { setup = it; error = null } ?: onDismiss() }
    val sendFailed = stringResource(R.string.watch_partners_send_failed)
    fun go() {
        if (!setup.last) { setup = setup.next(); return }
        sending = true
        error = null
        scope.launch {
            runCatching { setup.send(container.server) }
                .onSuccess { sent = true; container.refreshPartners() }
                .onFailure { error = it.said() ?: sendFailed }
            sending = false
        }
    }
    // Back as a key too (a page steps back one), so one press always does it.
    val backKey = Modifier.onKeyEvent { e ->
        if (e.key != androidx.compose.ui.input.key.Key.Back && e.key != androidx.compose.ui.input.key.Key.Escape) return@onKeyEvent false
        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) back()
        true
    }
    val onward = remember { FocusRequester() }
    val buttons = @Composable {
        // Kept focusable while sending (a disabled button lets focus fall out of the dialog); a second press does nothing.
        Button(onClick = { if (!sending) go() }, enabled = setup.canGoOn, modifier = Modifier.focusRequester(onward)) { Text(if (setup.last) (if (sending) stringResource(R.string.watch_partners_sending) else stringResource(R.string.watch_partners_send_invitation)) else stringResource(R.string.watch_partners_next)) }
        QuietButton({ back() }) { Text(if (setup.back() == null) stringResource(R.string.watch_partners_cancel) else stringResource(R.string.watch_partners_back)) }
    }
    // The posters go on and on, so on their page the buttons stay above them; the short pages have them below.
    val above = !sent && setup.step == dev.raven.core.partners.GroupSetup.Step.WHAT
    TvDialog(back, width = 900, header = {
        Box(backKey) { HeadedButtons(stringResource(R.string.watch_partners_watch_something)) { if (above) buttons() } }
    }) {
        Column(backKey, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sent) {
                Text(dev.raven.core.partners.GroupSetup.SENT.text())
                // Room around it so its focused (larger) look isn't cut off at the dialog's edge.
                Box(Modifier.padding(vertical = 8.dp, horizontal = 4.dp)) {
                    Button(onClick = onDismiss, modifier = Modifier.focusRequester(first).onFocusChanged { doneFocused = it.isFocused }) { Text(stringResource(R.string.watch_partners_done)) }
                }
                return@Column
            }
            Text(setup.heading.text(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            // The first page says how a group counts: a track of its own for each of you, apart from your own.
            setup.note?.let { Text(it.text(), color = MaterialTheme.colorScheme.onSurface) }
            when (setup.step) {
                dev.raven.core.partners.GroupSetup.Step.WHAT -> {
                    TitlePicker(container, setup::picked, setup.titles.map { it.name }, { setup = setup.toggle(it) }, Modifier.focusRequester(first), onward.takeIf { setup.canGoOn })
                }
                dev.raven.core.partners.GroupSetup.Step.WHO -> {
                    // People known from other groups, then everyone listed (never private accounts).
                    val everyone = (info?.groups.orEmpty().flatMap { it.others } + people).distinctBy { it.id }
                    if (everyone.isNotEmpty()) PeopleLine(everyone, setup.people, setup.several, Modifier.focusRequester(first)) { setup = setup.pick(it) }
                    TvTextField(setup.typed, { setup = setup.type(it) }, if (setup.several) stringResource(R.string.watch_partners_user_names) else stringResource(R.string.watch_partners_user_name), modifier = (if (everyone.isEmpty()) Modifier.focusRequester(first) else Modifier).width(620.dp))
                }
                dev.raven.core.partners.GroupSetup.Step.PACE -> {
                    PacePicker(setup.schedule, { setup = setup.copy(schedule = it) }, Modifier.focusRequester(first), setup.titles)
                }
                dev.raven.core.partners.GroupSetup.Step.SESSION -> {
                    PartyTimePicker(setup.schedule, { setup = setup.copy(schedule = it) }, Modifier.focusRequester(first), if (container.sessionTitles()) setup.titles else emptyList(), container.sessionReleases())
                }
                dev.raven.core.partners.GroupSetup.Step.TOGETHER -> {
                    TogetherSwitch(setup.schedule, { setup = setup.copy(schedule = it) }, Modifier.focusRequester(first))
                    // Whether anyone may play ahead of what the schedule and Together hold back (shown once something is held back).
                    if (lockable(container)) PlayAheadPicker(setup.schedule, { setup = setup.copy(schedule = it) })
                }
                dev.raven.core.partners.GroupSetup.Step.NAME -> {
                    GroupNameField(setup.name, info?.whole.orEmpty().map { it.name }, Modifier.focusRequester(first)) { setup = setup.copy(name = it) }
                }
            }
            if (setup.last) Text(setup.summary.text(), style = MaterialTheme.typography.titleSmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!above) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { buttons() }
        }
    }
    // Each page's first thing takes focus, asked until it has it (after sending, Done: the Send button it
    // replaces had focus, and one early ask could land before Done was placed, leaving focus nowhere clear).
    LaunchedEffect(setup.step, sent) {
        repeat(20) {
            delay(60)
            runCatching { first.requestFocus() }
            if (!sent || doneFocused) return@LaunchedEffect
        }
    }
}

/** A panel's title with its buttons at the end of the same line, for a panel whose contents scroll under them. */
@Composable
internal fun HeadedButtons(title: String, buttons: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        buttons()
    }
}

/** "Add a title to the group": pick one or more, then they're added (any member may). Its buttons stay above the posters. */
@Composable
fun AddTitlesDialog(container: AppContainer, group: dev.raven.core.partners.WatchGroup, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf(emptyList<MediaItem>()) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val onward = remember { FocusRequester() }
    TvDialog(onDismiss, width = 900, header = {
        HeadedButtons(stringResource(R.string.watch_partners_add_to_group, group.titleNames.text(), group.label.text())) {
            Button(onClick = { scope.launch { val e = container.addGroupTitles(group.id, picked); if (e != null) error = e else onDismiss() } }, enabled = picked.isNotEmpty(), modifier = Modifier.focusRequester(onward)) { Text(stringResource(R.string.watch_partners_add)) }
            QuietButton(onDismiss) { Text(stringResource(R.string.watch_partners_cancel)) }
        }
    }) {
        // Above the posters, by the button that failed.
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TitlePicker(
            container, { id -> picked.any { it.id == id } || group.hasAtOwnPace(id) }, picked.map { it.name },
            { s -> if (!group.hasAtOwnPace(s.id)) picked = if (picked.any { it.id == s.id }) picked.filter { it.id != s.id } else picked + s },
            Modifier.focusRequester(focus), onward.takeIf { picked.isNotEmpty() },
        )
    }
    TakeFocus(focus)
}

/**
 * "Also count it for Suzy, where it's next too?" after a playback from a group's card that's
 * next in other groups too: Just this group (focused) / All groups where it's next. Shown once
 * the player has closed; Back keeps it to this group.
 */
@Composable
fun CountingPrompt(container: AppContainer) {
    val asks by container.countAsks.collectAsState()
    val ask = asks.firstOrNull() ?: return
    CountingDialog(ask) { all -> container.saveScope.launch { container.answerCounting(ask, all) } }
}

/** [CountingPrompt]'s panel: the question, Just this group (focused), All groups where it's next. */
@Composable
fun CountingDialog(ask: dev.raven.core.partners.CountAsk, onAnswer: (all: Boolean) -> Unit) {
    val focus = remember(ask) { FocusRequester() }
    TvDialog({ onAnswer(false) }, width = 640) {
        Text(ask.question.text(), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.watch_partners_counted, ask.what, WatchPartners.names(ask.counting.groups.map { it.label }).text()), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { onAnswer(false) }, modifier = Modifier.focusRequester(focus)) { Text(dev.raven.core.partners.CountAsk.JUST_THIS.text()) }
        OutlinedButton(onClick = { onAnswer(true) }) { Text(dev.raven.core.partners.CountAsk.ALL.text()) }
    }
    TakeFocus(focus, ask)
}


/** "Ask … to watch together": when (Now focused, then the postpone steps); Back steps back to the choices. */
@Composable
fun AskWhenDialog(ask: dev.raven.core.partners.TogetherChoice.AskToWatch, error: String?, onBack: () -> Unit, onWhen: (Int) -> Unit) {
    val first = remember { FocusRequester() }
    TvDialog(onBack, width = 720) {
        Text(stringResource(R.string.watch_partners_ask_to_watch, ask.names.text()), style = MaterialTheme.typography.headlineSmall)
        Text(ask.what.text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text(stringResource(R.string.watch_partners_when), style = MaterialTheme.typography.titleMedium)
        dev.raven.core.partners.WatchAsk.WHEN.forEachIndexed { i, m ->
            Button(onClick = { onWhen(m) }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { Text(dev.raven.core.partners.WatchAsk.whenLabel(m).text()) }
        }
    }
    TakeFocus(first)
}
