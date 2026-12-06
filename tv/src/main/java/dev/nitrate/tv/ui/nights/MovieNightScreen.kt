package dev.nitrate.tv.ui.nights

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.nights.NightPlay
import dev.nitrate.android.nights.NightState
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.showPictured
import dev.nitrate.core.nights.GuestRules
import dev.nitrate.core.nights.Mood
import dev.nitrate.core.nights.NightPerson
import dev.nitrate.core.nights.NightTime
import dev.nitrate.core.nights.NightWords
import dev.nitrate.core.nights.Pick
import dev.nitrate.core.nights.Votes
import dev.nitrate.tv.ui.components.MediaCard
import dev.nitrate.tv.ui.components.QrCode
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.partners.spoilerSafe
import kotlinx.coroutines.launch

/**
 * "What should we watch?" (docs/features/partners.md "Movie night"): who's here, how long, the
 * mood (not in easy mode), then three picks. With the Companion's movie nights, a QR code for guests
 * (beside the choices, not focusable; Guest rules and Tonight's queue as buttons; not in easy mode),
 * votes from everyone's phones on the picks, and Play the winner. Focus starts on the first choice of
 * each page; Back on the picks or the queue returns to the page before, then leaves. A pick plays
 * through the guards ([onPlay]); a group's part plays in the room with the group (Group), anything else Individual.
 */
@Composable
fun MovieNightScreen(container: AppContainer, easy: Boolean, onPlay: (MediaItem) -> Unit) {
    val nights = container.movieNights
    LaunchedEffect(Unit) { nights.open() }
    val state by nights.state.collectAsState()
    var page by remember { mutableStateOf(Page.CHOICES) }
    var rules by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (rules) GuestRulesDialog(state, onSave = { nights.setRules(it); rules = false }, onDismiss = { rules = false })
    when {
        page == Page.QUEUE -> Queue(state, onBack = { page = Page.CHOICES }, onPlay = { id -> scope.launch { nights.playable(id)?.let(onPlay) } }, onRemove = nights::removeQueued, onRemoveGuest = nights::removeGuest)
        state.dealt || state.note != null -> Picks(container, state, easy, onPlay, onQueue = { page = Page.QUEUE })
        else -> Choices(state, easy, onDeal = nights::deal, onToggle = nights::toggle, onTime = nights::setTime, onMood = nights::setMood, onAge = nights::setAge, onRules = { rules = true }, onQueue = { page = Page.QUEUE })
    }
}

private enum class Page { CHOICES, QUEUE }

/** "Joe (you)", "Tommy · waiting to join", "Kim". */
private fun label(p: NightPerson, first: Boolean) = when {
    first -> "${p.name} (you)"
    p.kind == NightPerson.Kind.WAITING -> "${p.name} · waiting to join"
    else -> p.name
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(state: NightState, easy: Boolean, onDeal: () -> Unit, onToggle: (String) -> Unit, onTime: (NightTime) -> Unit, onMood: (Mood) -> Unit, onAge: (dev.nitrate.core.nights.AgeLimit) -> Unit, onRules: () -> Unit, onQueue: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(state.people.isNotEmpty()) { if (state.people.isNotEmpty()) runCatching { first.requestFocus() } }
    val gap = Arrangement.spacedBy(10.dp)
    Row(Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 36.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
        Column(Modifier.weight(1.6f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("What should we watch?", style = MaterialTheme.typography.headlineMedium)
            Text("Who's here", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                state.people.forEachIndexed { i, p ->
                    val on = p.id in state.here || p.kind == NightPerson.Kind.WAITING
                    FilterChip(on, onClick = { onToggle(p.id) }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { Text(label(p, i == 0)) }
                }
                state.night?.guests?.takeIf { it.isNotEmpty() }?.let { g -> Text(if (g.size == 1) "1 guest" else "${g.size} guests", style = MaterialTheme.typography.bodyMedium) }
            }
            Text("How long", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                NightTime.entries.forEach { t -> FilterChip(state.time == t, onClick = { onTime(t) }) { Text(t.label) } }
            }
            if (!easy) {
                Text("Mood", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                    Mood.entries.forEach { m -> FilterChip(state.mood == m, onClick = { onMood(m) }) { Text(m.label) } }
                }
            }
            // Guests or not: the oldest age a pick may be rated for.
            Text("Age", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                dev.nitrate.core.nights.AgeLimit.entries.forEach { a -> FilterChip(state.age == a, onClick = { onAge(a) }, modifier = Modifier.semantics { contentDescription = if (a == dev.nitrate.core.nights.AgeLimit.ANY) "Any age" else "Age ${a.label}" }) { Text(a.label) } }
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = onDeal, enabled = !state.dealing) { Text(if (state.dealing) "Dealing…" else "Deal three picks") }
        }
        val url = state.guestUrl
        val night = state.night
        if (!easy && url != null && night != null) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Guests: scan to add titles and vote", style = MaterialTheme.typography.titleMedium)
                if (night.rules?.open != false) QrCode(url, size = 220.dp, modifier = Modifier.semantics { contentDescription = "A code for guests to scan with their phones" })
                Text(NightWords.rules(night.rules, state.libraries, night.guests.size), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onRules) { Text("Guest rules") }
                    OutlinedButton(onClick = onQueue) { Text("Tonight's queue (${night.queue.size})") }
                }
            }
        }
    }
}

@Composable
private fun Picks(container: AppContainer, state: NightState, easy: Boolean, onPlay: (MediaItem) -> Unit, onQueue: () -> Unit) {
    val nights = container.movieNights
    val scope = rememberCoroutineScope()
    val partners by container.partners.collectAsState()
    val groups = partners?.groups.orEmpty()
    val safe = spoilerSafe(state.picks.map { it.item })
    val first = remember { FocusRequester() }
    val dealAgain = remember { FocusRequester() }
    var focused by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler { nights.change() }
    LaunchedEffect(state.picks) { runCatching { if (state.picks.isEmpty()) dealAgain.requestFocus() else first.requestFocus() } }
    fun play(pick: Pick) {
        when (val how = nights.playAs(pick)) {
            is NightPlay.Individual -> onPlay(pick.item)
            // Everyone from the group who's here counts it with them (We're in the same room), then it plays from the group's card.
            is NightPlay.InTheRoom -> scope.launch {
                val e = container.runTogether(how.choice)
                if (e != null) error = e else onPlay(pick.item.copy(watchGroupId = how.choice.groupId))
            }
        }
    }
    val tally = state.tally()
    Column(Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Text("Tonight's three", style = MaterialTheme.typography.headlineMedium)
            if (state.night != null && state.picks.isNotEmpty()) Text(state.voted, style = MaterialTheme.typography.bodyMedium)
        }
        state.note?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            state.picks.forEachIndexed { i, pick ->
                val shown = safe.getOrElse(i) { pick.item }.showPictured()
                Column(Modifier.width(220.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MediaCard(
                        item = shown,
                        imageUrl = container.server.imageUrl(shown, ImageKind.PRIMARY, 480),
                        width = 220.dp, aspectRatio = 2f / 3f,
                        onClick = { play(pick) }, onPlay = { play(pick) },
                        onFocus = { focused = pick.id },
                        modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .onFocusChanged { if (it.isFocused) focused = pick.id }
                            .semantics { contentDescription = "${shown.spokenTitle}. ${pick.why}. Play it" },
                    )
                    Text(pick.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                    Text(pick.facts, style = MaterialTheme.typography.bodySmall)
                    Text(pick.why, style = MaterialTheme.typography.bodySmall)
                    Text(pick.viewing(groups), style = MaterialTheme.typography.labelMedium)
                    if (state.anyVotes) Text(Votes.words(tally[pick.id] ?: 0), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state.anyVotes) Button(onClick = { nights.winner(focused)?.let(::play) }) { Text("Play the winner") }
            OutlinedButton(onClick = nights::deal, enabled = !state.dealing, modifier = Modifier.focusRequester(dealAgain)) { Text(if (state.dealing) "Dealing…" else "Deal again") }
            state.night?.let { n -> if (!easy) OutlinedButton(onClick = onQueue) { Text("Tonight's queue (${n.queue.size})") } }
            if (!easy) OutlinedButton(onClick = nights::change) { Text("Change who, time or mood") }
        }
    }
}

/** Tonight's queue: most-voted first, Play (through the guards) or Remove each; the guests, each removable. Back returns. */
@Composable
private fun Queue(state: NightState, onBack: () -> Unit, onPlay: (String) -> Unit, onRemove: (String) -> Unit, onRemoveGuest: (String) -> Unit) {
    val first = remember { FocusRequester() }
    BackHandler(onBack = onBack)
    val queue = state.night?.queue.orEmpty()
    val guests = state.night?.guests.orEmpty()
    var held by remember { mutableStateOf(false) }
    // The page replaces the one whose button opened it: focus is asked over the first frames until
    // the first Play (or Back, with nothing queued) has it, as the action corner's prompts do.
    LaunchedEffect(Unit) {
        for (wait in longArrayOf(0, 16, 50, 100, 200, 400)) {
            if (wait > 0) kotlinx.coroutines.delay(wait)
            if (held) return@LaunchedEffect
            runCatching { first.requestFocus() }
        }
    }
    val firstHolds = Modifier.focusRequester(first).onFocusChanged { if (it.isFocused) held = true }
    Column(Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 36.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Tonight's queue", style = MaterialTheme.typography.headlineMedium)
        if (queue.isEmpty()) Text("Nothing yet. Guests add titles from their phones.", style = MaterialTheme.typography.bodyLarge)
        queue.forEachIndexed { i, q ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("${i + 1}", style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f)) {
                    Text(q.name, style = MaterialTheme.typography.titleMedium)
                    Text(q.line, style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = { onPlay(q.itemId) }, modifier = if (i == 0) firstHolds else Modifier) { Text("Play") }
                OutlinedButton(onClick = { onRemove(q.itemId) }, modifier = Modifier.semantics { contentDescription = "Remove ${q.name}" }) { Text("Remove") }
            }
        }
        if (guests.isNotEmpty()) {
            Text("Guests here", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                guests.forEach { g -> OutlinedButton(onClick = { onRemoveGuest(g.id) }, modifier = Modifier.semantics { contentDescription = "Remove guest ${g.name}" }) { Text("Remove ${g.name}") } }
            }
        }
        OutlinedButton(onClick = onBack, modifier = if (queue.isEmpty()) firstHolds else Modifier) { Text("Back") }
    }
}

/** Guest rules: which libraries guests add from, the highest rating, and whether guests may join now. Save focused last; Back cancels. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GuestRulesDialog(state: NightState, onSave: (GuestRules) -> Unit, onDismiss: () -> Unit) {
    val now = state.night?.rules ?: GuestRules()
    var libraries by remember { mutableStateOf(now.libraryIds.toSet()) }
    var rating by remember { mutableStateOf(now.maxRating) }
    var open by remember { mutableStateOf(now.open) }
    val first = remember { FocusRequester() }
    TvDialog(onDismiss) {
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        val gap = Arrangement.spacedBy(8.dp)
        Text("Guest rules", style = MaterialTheme.typography.headlineSmall)
        FilterChip(open, onClick = { open = !open }, modifier = Modifier.focusRequester(first)) { Text(if (open) "Guests can join" else "Guests can't join") }
        Text("Add from", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
            state.libraries.forEach { (id, name) -> FilterChip(id in libraries, onClick = { libraries = if (id in libraries) libraries - id else libraries + id }) { Text(name) } }
        }
        Text("Highest rating", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
            FilterChip(rating == null, onClick = { rating = null }) { Text("Any") }
            GuestRules.RATINGS.forEach { r -> FilterChip(rating == r, onClick = { rating = r }) { Text(r) } }
        }
        Button(onClick = { onSave(GuestRules(libraries.toList(), rating, open)) }) { Text("Save") }
    }
}
