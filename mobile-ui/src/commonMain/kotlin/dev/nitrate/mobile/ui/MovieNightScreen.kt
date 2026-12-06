package dev.nitrate.mobile.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.nights.NightPlay
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.showPictured
import dev.nitrate.core.nights.GuestRules
import dev.nitrate.core.nights.Mood
import dev.nitrate.core.nights.NightPerson
import dev.nitrate.core.nights.NightTime
import dev.nitrate.core.nights.NightWords
import dev.nitrate.core.nights.Pick
import dev.nitrate.core.nights.Votes
import dev.nitrate.mobile.platform.PlatformBackHandler
import kotlinx.coroutines.launch

/**
 * "What should we watch?" on phones, tablets and desktop (docs/features/partners.md "Movie night"):
 * who's here, how long, the mood (not in easy mode), Deal; then the three picks, each played with
 * a tap through the guards ([AppActions.play]: to the TV when choosing for one). A group's part plays
 * in the room with the group (Group), anything else Individual. With the Companion's movie nights:
 * the guests' link (Copy), guest rules and tonight's queue (not in easy mode), and votes from
 * everyone's phones. Back from the picks returns to the choices.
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
    var rules by remember { mutableStateOf(false) }
    val showingPicks = state.dealt || state.note != null
    PlatformBackHandler(enabled = showingPicks) { nights.change() }
    if (rules) GuestRulesSheet(state.night?.rules ?: GuestRules(), state.libraries, onSave = { nights.setRules(it); rules = false }, onDismiss = { rules = false })
    val safe = spoilerSafe(state.picks.map { it.item })
    val tally = state.tally()
    fun play(pick: Pick) {
        when (val how = nights.playAs(pick)) {
            is NightPlay.Individual -> actions.play(pick.item, false)
            is NightPlay.InTheRoom -> scope.launch {
                val e = container.runTogether(how.choice)
                if (e != null) error = e else actions.play(pick.item.copy(watchGroupId = how.choice.groupId), false)
            }
        }
    }
    val gap = Arrangement.spacedBy(8.dp)
    val night = state.night
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (showingPicks) nights.change() else actions.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Text(if (showingPicks) "Tonight's three" else "What should we watch?", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
            }
        }
        if (!showingPicks) {
            item {
                Column(verticalArrangement = gap) {
                    Text("Who's here", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = gap) {
                        state.people.forEachIndexed { i, p ->
                            val label = when {
                                i == 0 -> "${p.name} (you)"
                                p.kind == NightPerson.Kind.WAITING -> "${p.name} · waiting to join"
                                else -> p.name
                            }
                            FilterChip(p.id in state.here || p.kind == NightPerson.Kind.WAITING, onClick = { nights.toggle(p.id) }, label = { Text(label) })
                        }
                    }
                    Text("How long", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = gap) {
                        NightTime.entries.forEach { t -> FilterChip(state.time == t, onClick = { nights.setTime(t) }, label = { Text(t.label) }) }
                    }
                    if (!easy) {
                        Text("Mood", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = gap) {
                            Mood.entries.forEach { m -> FilterChip(state.mood == m, onClick = { nights.setMood(m) }, label = { Text(m.label) }) }
                        }
                    }
                    // Guests or not: the oldest age a pick may be rated for.
                    Text("Age", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = gap) {
                        dev.nitrate.core.nights.AgeLimit.entries.forEach { a ->
                            FilterChip(state.age == a, onClick = { nights.setAge(a) }, label = { Text(a.label) },
                                modifier = Modifier.semantics { contentDescription = if (a == dev.nitrate.core.nights.AgeLimit.ANY) "Any age" else "Age ${a.label}" })
                        }
                    }
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(onClick = nights::deal, enabled = !state.dealing, modifier = Modifier.fillMaxWidth()) { Text(if (state.dealing) "Dealing…" else "Deal three picks") }
                }
            }
            val url = state.guestUrl
            if (!easy && night != null && url != null) item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)).padding(16.dp),
                    verticalArrangement = gap,
                ) {
                    Text("Guests", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Send this link to guests: they add titles and vote from their phones, no account needed.", style = MaterialTheme.typography.bodySmall)
                    Text(url, style = MaterialTheme.typography.bodySmall, color = accentColor())
                    Text(NightWords.rules(night.rules, state.libraries, night.guests.size), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = gap) {
                        OutlinedButton(onClick = { platform.copy(url, "Movie night link") }) { Text("Copy link") }
                        OutlinedButton(onClick = { rules = true }) { Text("Guest rules") }
                    }
                }
            }
        } else {
            state.note?.let { note -> item { Text(note, style = MaterialTheme.typography.bodyLarge) } }
            if (night != null && state.picks.isNotEmpty()) item { Text(state.voted, style = MaterialTheme.typography.bodyMedium) }
            state.picks.forEachIndexed { i, pick ->
                val shown = safe.getOrElse(i) { pick.item }.showPictured()
                item(key = pick.id) {
                    PickRow(actions, shown, pick, partners?.groups.orEmpty().let(pick::viewing), if (state.anyVotes) Votes.words(tally[pick.id] ?: 0) else null) {
                        Button(onClick = { play(pick) }) { Text("Play") }
                    }
                }
            }
            error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
            item {
                FlowRow(horizontalArrangement = gap) {
                    if (state.anyVotes) Button(onClick = { nights.winner()?.let(::play) }) { Text("Play the winner") }
                    OutlinedButton(onClick = nights::deal, enabled = !state.dealing) { Text(if (state.dealing) "Dealing…" else "Deal again") }
                    if (!easy) OutlinedButton(onClick = nights::change) { Text("Change") }
                }
            }
        }
        val queue = night?.queue.orEmpty()
        if (!easy && night != null) {
            item { Text("Tonight's queue", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            if (queue.isEmpty()) item { Text("Nothing yet. Guests add titles from their phones.", style = MaterialTheme.typography.bodySmall) }
            queue.forEach { q ->
                item(key = "q" + q.itemId) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
                        Column(Modifier.weight(1f)) {
                            Text(q.name, style = MaterialTheme.typography.titleSmall)
                            Text(q.line, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { scope.launch { nights.playable(q.itemId)?.let { actions.play(it, false) } } }, modifier = Modifier.semantics { contentDescription = "Play ${q.name}" }) { Text("Play") }
                        TextButton(onClick = { nights.removeQueued(q.itemId) }, modifier = Modifier.semantics { contentDescription = "Remove ${q.name}" }) { Text("Remove") }
                    }
                }
            }
            night.guests.forEach { g ->
                item(key = "g" + g.id) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Guest · ${g.name}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { nights.removeGuest(g.id) }, modifier = Modifier.semantics { contentDescription = "Remove guest ${g.name}" }) { Text("Remove") }
                    }
                }
            }
        }
    }
}

/** One pick: its poster, title, facts, why, Group or Individual and the votes, then [action]. Read out as one. */
@Composable
private fun PickRow(actions: AppActions, shown: MediaItem, pick: Pick, viewing: String, votes: String?, action: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "${shown.spokenTitle}. ${pick.why}. $viewing" },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MediaCard(shown, actions.server.cardImage(shown, CardShape.POSTER), CardShape.POSTER, onClick = {}, width = 96.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(pick.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(pick.facts, style = MaterialTheme.typography.bodySmall)
            Text(pick.why, style = MaterialTheme.typography.bodySmall)
            if (viewing.isNotBlank()) Text(viewing, style = MaterialTheme.typography.labelMedium, color = accentColor())
            votes?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
            action()
        }
    }
}

/** Guest rules: whether guests may join now, the libraries they add from, the highest rating. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GuestRulesSheet(now: GuestRules, libraries: Map<String, String>, onSave: (GuestRules) -> Unit, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf(now.libraryIds.toSet()) }
    var rating by remember { mutableStateOf(now.maxRating) }
    var open by remember { mutableStateOf(now.open) }
    val gap = Arrangement.spacedBy(8.dp)
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text("Guest rules") },
        text = {
            Column(verticalArrangement = gap) {
                FilterChip(open, onClick = { open = !open }, label = { Text(if (open) "Guests can join" else "Guests can't join") })
                Text("Add from", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = gap) {
                    libraries.forEach { (id, name) -> FilterChip(id in chosen, onClick = { chosen = if (id in chosen) chosen - id else chosen + id }, label = { Text(name) }) }
                }
                Text("Highest rating", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = gap) {
                    FilterChip(rating == null, onClick = { rating = null }, label = { Text("Any") })
                    GuestRules.RATINGS.forEach { r -> FilterChip(rating == r, onClick = { rating = r }, label = { Text(r) }) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(GuestRules(chosen.toList(), rating, open)) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
        title = { Text("Movie night") },
        text = { Text(problem ?: NightWords.asked(n)) },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    problem = nights.answer(n, join = true)
                    if (problem == null) actions.nav.navigate(JoinedNightRoute)
                }
            }) { Text("Join and vote") }
        },
        dismissButton = { TextButton(onClick = { scope.launch { nights.answer(n, join = false) } }) { Text("Not tonight") } },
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
                IconButton(onClick = { actions.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Text("Movie night", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
            }
        }
        val j = joined
        if (j == null) {
            item { Text("This movie night has ended.", style = MaterialTheme.typography.bodyLarge) }
            return@LazyColumn
        }
        item { Text("${j.night.hostName} hosts · ${if (j.items.isEmpty()) "the picks aren't dealt yet" else "tap the one you'd watch"}", style = MaterialTheme.typography.bodyMedium) }
        j.items.forEachIndexed { i, item ->
            val shown = safe.getOrElse(i) { item }.showPictured()
            val votes = j.night.tally[item.id] ?: 0
            val mine = j.night.myVote == item.id
            item(key = item.id) {
                PickRow(actions, shown, Pick(listOf(item), "One of tonight's three"), "", Votes.words(votes)) {
                    if (mine) Text("Your vote", style = MaterialTheme.typography.labelLarge, color = accentColor()) else OutlinedButton(onClick = { nights.voteJoined(item.id) }) { Text("Vote") }
                }
            }
        }
        item { OutlinedButton(onClick = { nights.leaveJoined(); actions.nav.popBackStack() }) { Text("Leave movie night") } }
    }
}

/** The Library tab's way in: "What should we watch?", or the movie night this user joined. */
@Composable
fun MovieNightEntry(actions: AppActions) {
    val joined by actions.container.movieNights.joined.collectAsState()
    val j = joined
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .pressable({ actions.nav.navigate(if (j != null) JoinedNightRoute else MovieNightRoute) }).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (j != null) "Movie night with ${j.night.hostName}" else "What should we watch?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text("›", style = MaterialTheme.typography.headlineSmall, color = accentColor())
    }
}
