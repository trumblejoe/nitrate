package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.nights.NightPlay
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.showPictured
import dev.nitrate.core.nights.Mood
import dev.nitrate.core.nights.NightPerson
import dev.nitrate.core.nights.NightTime
import dev.nitrate.core.nights.NightWords
import dev.nitrate.core.nights.Pick
import dev.nitrate.core.nights.Votes
import dev.nitrate.mobile.platform.PlatformBackHandler
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.movie_night_age_limit
import dev.nitrate.mobile.ui.res.movie_night_any_age
import dev.nitrate.mobile.ui.res.movie_night_deal_again
import dev.nitrate.mobile.ui.res.movie_night_browse_more
import dev.nitrate.mobile.ui.res.movie_night_deal_three
import dev.nitrate.mobile.ui.res.movie_night_dealing
import dev.nitrate.mobile.ui.res.movie_night_guest_line
import dev.nitrate.mobile.ui.res.movie_night_guests_can_join
import dev.nitrate.mobile.ui.res.movie_night_guests_cannot_join
import dev.nitrate.mobile.ui.res.movie_night_hosts_not_dealt
import dev.nitrate.mobile.ui.res.movie_night_hosts_tap
import dev.nitrate.mobile.ui.res.movie_night_person_waiting
import dev.nitrate.mobile.ui.res.movie_night_person_you
import dev.nitrate.mobile.ui.res.movie_night_play
import dev.nitrate.mobile.ui.res.movie_night_play_title
import dev.nitrate.mobile.ui.res.movie_night_remove
import dev.nitrate.mobile.ui.res.movie_night_remove_guest
import dev.nitrate.mobile.ui.res.movie_night_remove_title
import dev.nitrate.mobile.ui.res.movie_night_tonights_three
import dev.nitrate.mobile.ui.res.movie_night_what_to_watch
import dev.nitrate.mobile.ui.res.movie_night_with_host
import org.jetbrains.compose.resources.stringResource
import dev.nitrate.mobile.ui.res.movie_night_age
import dev.nitrate.mobile.ui.res.movie_night_back
import dev.nitrate.mobile.ui.res.movie_night_change
import dev.nitrate.mobile.ui.res.movie_night_copy_link
import dev.nitrate.mobile.ui.res.movie_night_ended
import dev.nitrate.mobile.ui.res.movie_night_from
import dev.nitrate.mobile.ui.res.movie_night_guests
import dev.nitrate.mobile.ui.res.movie_night_guests_note
import dev.nitrate.mobile.ui.res.movie_night_how_long
import dev.nitrate.mobile.ui.res.movie_night_join_and_vote
import dev.nitrate.mobile.ui.res.movie_night_leave
import dev.nitrate.mobile.ui.res.movie_night_mood
import dev.nitrate.mobile.ui.res.movie_night_not_tonight
import dev.nitrate.mobile.ui.res.movie_night_one_of_three
import dev.nitrate.mobile.ui.res.movie_night_play_winner
import dev.nitrate.mobile.ui.res.movie_night_queue
import dev.nitrate.mobile.ui.res.movie_night_queue_empty
import dev.nitrate.mobile.ui.res.movie_night_title
import dev.nitrate.mobile.ui.res.movie_night_vote
import dev.nitrate.mobile.ui.res.movie_night_who_is_here
import dev.nitrate.mobile.ui.res.movie_night_your_vote

/**
 * Tonight on phones, tablets and desktop (docs/features/partners.md "Movie night"):
 * who's here, how long, the mood (not in easy mode), Deal; then the three picks, each played with
 * a tap through the guards ([AppActions.play]: to the TV when choosing for one). A group's part plays
 * in the room with the group (Group), anything else Individual. With the Companion's movie nights:
 * the guests' link (Copy), whether guests can join, and tonight's queue (not in easy mode), and votes from
 * everyone's phones. Back from the picks returns to the choices. On the picks, Browse more opens the rest
 * of what fits as a slideshow of artwork ([DiscoverScreen]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MovieNightScreen(actions: AppActions) {
    val container = actions.container
    val nights = container.movieNights
    LaunchedEffect(Unit) { nights.open() }
    val state by nights.state.collectAsState()
    val partners by container.partners.collectAsState()
    val easy = LocalDisplayPrefs.current.easyMode
    val scope = rememberCoroutineScope()
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    var error by remember { mutableStateOf<String?>(null) }
    val showingPicks = state.dealt || state.note != null
    PlatformBackHandler(enabled = showingPicks) { nights.change() }
    val safe = spoilerSafe(state.picks.map { it.item })
    val tally = state.tally()
    fun play(pick: Pick) = playPick(actions, pick, scope) { error = it }
    val gap = Arrangement.spacedBy(8.dp)
    val night = state.night
    var plots by remember { mutableStateOf(false) }
    if (plots && state.picks.isNotEmpty()) PlotsSheet(state.picks, safe, onPlay = { plots = false; play(it) }, onDismiss = { plots = false })
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (showingPicks) nights.change() else actions.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.movie_night_back)) }
                Text(if (showingPicks) stringResource(Res.string.movie_night_tonights_three) else stringResource(Res.string.movie_night_what_to_watch), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
            }
        }
        if (!showingPicks) {
            item {
                Column(verticalArrangement = gap) {
                    Text(stringResource(Res.string.movie_night_who_is_here), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = gap) {
                        state.people.forEachIndexed { i, p ->
                            val label = when {
                                i == 0 -> stringResource(Res.string.movie_night_person_you, p.name)
                                p.kind == NightPerson.Kind.WAITING -> stringResource(Res.string.movie_night_person_waiting, p.name)
                                else -> p.name
                            }
                            FilterChip(p.id in state.here || p.kind == NightPerson.Kind.WAITING, onClick = { nights.toggle(p.id) }, label = { Text(label) })
                        }
                    }
                    // From: the libraries the deal draws from, and guests add from (the last one stays ticked).
                    if (state.libraries.size > 1) {
                        Text(stringResource(Res.string.movie_night_from), style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = gap) {
                            state.libraries.forEach { (id, name) -> FilterChip(id in state.from, onClick = { nights.toggleLibrary(id) }, label = { Text(name) }) }
                        }
                    }
                    Text(stringResource(Res.string.movie_night_how_long), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = gap) {
                        NightTime.entries.forEach { t -> FilterChip(state.time == t, onClick = { nights.setTime(t) }, label = { Text(t.label.text()) }) }
                    }
                    if (!easy) {
                        Text(stringResource(Res.string.movie_night_mood), style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = gap) {
                            Mood.entries.forEach { m -> FilterChip(state.mood == m, onClick = { nights.setMood(m) }, label = { Text(m.label.text()) }) }
                        }
                    }
                    if (!easy) {
                        // Watched before, for everyone here: one heavy watcher can't empty the deal unless it's Unwatched only.
                        Text(dev.nitrate.core.nights.WatchedBefore.heading.text(), style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = gap) {
                            dev.nitrate.core.nights.WatchedBefore.entries.forEach { w -> FilterChip(state.watched == w, onClick = { nights.setWatched(w) }, label = { Text(w.label.text()) }) }
                        }
                    }
                    // Guests or not: the oldest age a pick may be rated for.
                    Text(stringResource(Res.string.movie_night_age), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = gap) {
                        dev.nitrate.core.nights.AgeLimit.entries.forEach { a ->
                            val ageDescription = if (a == dev.nitrate.core.nights.AgeLimit.ANY) stringResource(Res.string.movie_night_any_age) else stringResource(Res.string.movie_night_age_limit, a.label.text())
                            FilterChip(state.age == a, onClick = { nights.setAge(a) }, label = { Text(a.label.text()) },
                                modifier = Modifier.semantics { contentDescription = ageDescription })
                        }
                    }
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(onClick = nights::deal, enabled = !state.dealing, modifier = Modifier.fillMaxWidth()) { Text(if (state.dealing) stringResource(Res.string.movie_night_dealing) else stringResource(Res.string.movie_night_deal_three)) }
                }
            }
            val url = state.guestUrl
            if (!easy && night != null && url != null) item {
                Column(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)).padding(16.dp),
                    verticalArrangement = gap,
                ) {
                    Text(stringResource(Res.string.movie_night_guests), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(Res.string.movie_night_guests_note), style = MaterialTheme.typography.bodySmall)
                    Text(url, style = MaterialTheme.typography.bodySmall, color = accentColor())
                    Text(NightWords.rules(night.rules, state.libraries, night.guests.size).text(), style = MaterialTheme.typography.bodySmall)
                    // Guests add from the same libraries and age as the deal: their only setting is whether they may join.
                    val open = night.rules?.open != false
                    FlowRow(horizontalArrangement = gap) {
                        OutlinedButton(onClick = { platform.copy(url, "Movie night link") }) { Text(stringResource(Res.string.movie_night_copy_link)) }
                        FilterChip(open, onClick = { nights.setGuestsOpen(!open) }, label = { Text(if (open) stringResource(Res.string.movie_night_guests_can_join) else stringResource(Res.string.movie_night_guests_cannot_join)) })
                    }
                }
            }
        } else {
            state.note?.let { note -> item { Text(note.text(), style = MaterialTheme.typography.bodyLarge) } }
            if (night != null && state.picks.isNotEmpty()) item { Text(state.voted.text(), style = MaterialTheme.typography.bodyMedium) }
            state.picks.forEachIndexed { i, pick ->
                val shown = safe.getOrElse(i) { pick.item }.showPictured()
                item(key = pick.id) {
                    PickRow(actions, shown, pick, partners?.groups.orEmpty().let(pick::viewing).text(), if (state.anyVotes) Votes.words(tally[pick.id] ?: 0).text() else null) {
                        Button(onClick = { play(pick) }) { Text(stringResource(Res.string.movie_night_play)) }
                    }
                }
            }
            error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
            item {
                FlowRow(horizontalArrangement = gap) {
                    if (state.anyVotes) Button(onClick = { nights.winner()?.let(::play) }) { Text(stringResource(Res.string.movie_night_play_winner)) }
                    if (state.picks.isNotEmpty()) OutlinedButton(onClick = { plots = true }) { Text(dev.nitrate.core.nights.PickPlots.button.text()) }
                    OutlinedButton(onClick = nights::deal, enabled = !state.dealing) { Text(if (state.dealing) stringResource(Res.string.movie_night_dealing) else stringResource(Res.string.movie_night_deal_again)) }
                    // The rest of what fits, as a slideshow of artwork.
                    if (state.more.isNotEmpty()) OutlinedButton(onClick = { container.discover.open(state.more); actions.nav.navigate(DiscoverRoute) }) { Text(stringResource(Res.string.movie_night_browse_more)) }
                    if (!easy) OutlinedButton(onClick = nights::change) { Text(stringResource(Res.string.movie_night_change)) }
                }
            }
        }
        val queue = night?.queue.orEmpty()
        if (!easy && night != null) {
            item { Text(stringResource(Res.string.movie_night_queue), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            if (queue.isEmpty()) item { Text(stringResource(Res.string.movie_night_queue_empty), style = MaterialTheme.typography.bodySmall) }
            queue.forEach { q ->
                item(key = "q" + q.itemId) {
                    val playDescription = stringResource(Res.string.movie_night_play_title, q.name)
                    val removeDescription = stringResource(Res.string.movie_night_remove_title, q.name)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
                        Column(Modifier.weight(1f)) {
                            Text(q.name, style = MaterialTheme.typography.titleSmall)
                            Text(q.line.text(), style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { scope.launch { nights.playable(q.itemId)?.let { actions.play(it, false) } } }, modifier = Modifier.semantics { contentDescription = playDescription }) { Text(stringResource(Res.string.movie_night_play)) }
                        TextButton(onClick = { nights.removeQueued(q.itemId) }, modifier = Modifier.semantics { contentDescription = removeDescription }) { Text(stringResource(Res.string.movie_night_remove)) }
                    }
                }
            }
            night.guests.forEach { g ->
                item(key = "g" + g.id) {
                    val removeGuestDescription = stringResource(Res.string.movie_night_remove_guest, g.name)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.movie_night_guest_line, g.name), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { nights.removeGuest(g.id) }, modifier = Modifier.semantics { contentDescription = removeGuestDescription }) { Text(stringResource(Res.string.movie_night_remove)) }
                    }
                }
            }
        }
    }
}

/**
 * Show plots (core `PickPlots`, shared with the TV): the picks' plot overviews together in a sheet, so they can be
 * compared before voting, each with its name, facts line and Play (through the same path as the pick's own Play).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PlotsSheet(picks: List<Pick>, safe: List<MediaItem>, onPlay: (Pick) -> Unit, onDismiss: () -> Unit) {
    val plots = safe.map { plotOf(it) }
    val entries = dev.nitrate.core.nights.PickPlots.entries(picks, plots)
    NitrateSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = ScreenPadding).padding(top = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(dev.nitrate.core.nights.PickPlots.heading.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            entries.forEach { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(entry.facts.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        entry.plot.text(), style = MaterialTheme.typography.bodyMedium,
                        color = if (entry.hasPlot) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    val playDescription = stringResource(Res.string.movie_night_play_title, entry.title)
                    TextButton(onClick = { onPlay(entry.pick) }, modifier = Modifier.semantics { contentDescription = playDescription }) { Text(stringResource(Res.string.movie_night_play)) }
                }
            }
        }
    }
}

/** One pick: its poster, title, facts, why, Group or Individual and the votes, then [action]. Read out as one. */
@Composable
private fun PickRow(actions: AppActions, shown: MediaItem, pick: Pick, viewing: String, votes: String?, action: @Composable () -> Unit) {
    val why = pick.why.text()
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "${shown.spokenTitle}. $why. $viewing" },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MediaCard(shown, actions.server.cardImage(shown, CardShape.POSTER), CardShape.POSTER, onClick = {}, width = 96.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(pick.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(pick.facts.text(), style = MaterialTheme.typography.bodySmall)
            Text(pick.why.text(), style = MaterialTheme.typography.bodySmall)
            if (viewing.isNotBlank()) Text(viewing, style = MaterialTheme.typography.labelMedium, color = accentColor())
            votes?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
            action()
        }
    }
}

/**
 * Someone's movie night this user is asked to join (from the host's watch groups): Join and vote
 * (opens the vote page) or Not tonight. Waits while the player is open, like the other questions.
 */
@Composable
fun MovieNightAskPrompt(actions: AppActions, inPlayer: Boolean) {
    val nights = actions.container.movieNights
    val asking by nights.asking.collectAsState()
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    if (inPlayer) return
    val n = asking ?: return
    NitrateDialog(
        onDismissRequest = { scope.launch { nights.answer(n, join = false) } },
        title = { Text(stringResource(Res.string.movie_night_title)) },
        text = { Text(problem ?: NightWords.asked(n).text()) },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    problem = nights.answer(n, join = true)
                    if (problem == null) actions.nav.navigate(JoinedNightRoute)
                }
            }) { Text(stringResource(Res.string.movie_night_join_and_vote)) }
        },
        dismissButton = { TextButton(onClick = { scope.launch { nights.answer(n, join = false) } }) { Text(stringResource(Res.string.movie_night_not_tonight)) } },
    )
}

/** A night this user joined from their phone: tonight's three to vote on (one vote, changeable), and Leave. */
@Composable
fun JoinedNightScreen(actions: AppActions) {
    val nights = actions.container.movieNights
    val joined by nights.joined.collectAsState()
    val safe = spoilerSafe(joined?.items.orEmpty())
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { actions.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.movie_night_back)) }
                Text(stringResource(Res.string.movie_night_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
            }
        }
        val j = joined
        if (j == null) {
            item { Text(stringResource(Res.string.movie_night_ended), style = MaterialTheme.typography.bodyLarge) }
            return@LazyColumn
        }
        item { Text(if (j.items.isEmpty()) stringResource(Res.string.movie_night_hosts_not_dealt, j.night.hostName) else stringResource(Res.string.movie_night_hosts_tap, j.night.hostName), style = MaterialTheme.typography.bodyMedium) }
        j.items.forEachIndexed { i, item ->
            val shown = safe.getOrElse(i) { item }.showPictured()
            val votes = j.night.tally[item.id] ?: 0
            val mine = j.night.myVote == item.id
            item(key = item.id) {
                PickRow(actions, shown, Pick(listOf(item), dev.nitrate.core.words.Words.plain(stringResource(Res.string.movie_night_one_of_three))), "", Votes.words(votes).text()) {
                    if (mine) Text(stringResource(Res.string.movie_night_your_vote), style = MaterialTheme.typography.labelLarge, color = accentColor()) else OutlinedButton(onClick = { nights.voteJoined(item.id) }) { Text(stringResource(Res.string.movie_night_vote)) }
                }
            }
        }
        item { OutlinedButton(onClick = { nights.leaveJoined(); actions.nav.popBackStack() }) { Text(stringResource(Res.string.movie_night_leave)) } }
    }
}

/** The Library tab's way in: Tonight, or the movie night this user joined. */
@Composable
fun MovieNightEntry(actions: AppActions) {
    val joined by actions.container.movieNights.joined.collectAsState()
    val j = joined
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .pressable({ actions.nav.navigate(if (j != null) JoinedNightRoute else MovieNightRoute) }).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (j != null) stringResource(Res.string.movie_night_with_host, j.night.hostName) else stringResource(Res.string.movie_night_what_to_watch), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text("›", style = MaterialTheme.typography.headlineSmall, color = accentColor())
    }
}

/**
 * Plays [pick] as tonight plays it (through the guards, [AppActions.play]): Individual, or with a
 * group's part everyone from the group who's here counts it with them (Watching in the same room) and
 * it plays from the group's card; [onError] when that can't be started.
 */
internal fun playPick(actions: AppActions, pick: Pick, scope: kotlinx.coroutines.CoroutineScope, onError: (String) -> Unit) {
    when (val how = actions.container.movieNights.playAs(pick)) {
        is NightPlay.Individual -> actions.play(pick.item, false)
        is NightPlay.InTheRoom -> scope.launch {
            val e = actions.container.runTogether(how.choice)
            if (e != null) onError(e) else actions.play(pick.item.copy(watchGroupId = how.choice.groupId), false)
        }
    }
}
