package dev.nitrate.tv.ui.nights

import dev.nitrate.android.words.text
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.nights.NightPlay
import dev.nitrate.android.nights.NightState
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.showPictured
import dev.nitrate.core.nights.Mood
import dev.nitrate.core.nights.NightPerson
import dev.nitrate.core.nights.NightTime
import dev.nitrate.core.nights.NightWords
import dev.nitrate.core.nights.Pick
import dev.nitrate.core.nights.Votes
import dev.nitrate.tv.ui.components.MediaCard
import dev.nitrate.tv.ui.components.QrCode
import dev.nitrate.tv.ui.partners.spoilerSafe
import kotlinx.coroutines.launch
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * Tonight (docs/features/partners.md "Movie night"): who's here, how long, the
 * mood (not in easy mode), then three picks. With the Companion's movie nights, a QR code for guests
 * (beside the choices, not focusable; Guests can join and Tonight's queue beside it; not in easy mode),
 * votes from everyone's phones on the picks, and Play the winner. Focus starts on the first choice of
 * each page; Back on the picks or the queue returns to the page before, then leaves. A pick plays
 * through the guards ([onPlay]); a group's part plays in the room with the group (Group), anything else Individual.
 * On the picks, Browse more opens the rest of what fits as a slideshow of artwork in place
 * (`discover/DiscoverScreen`; Back returns to the picks), its Details through [onDetails].
 */
@Composable
fun MovieNightScreen(container: AppContainer, easy: Boolean, onPlay: (MediaItem) -> Unit, onDetails: (MediaItem) -> Unit = {}) {
    val nights = container.movieNights
    LaunchedEffect(Unit) { nights.open() }
    val state by nights.state.collectAsState()
    var page by remember { mutableStateOf(Page.CHOICES) }
    val scope = rememberCoroutineScope()
    when {
        page == Page.DISCOVER && state.dealt -> {
            BackHandler { page = Page.CHOICES }
            dev.nitrate.tv.ui.discover.DiscoverScreen(container, onPlay = { pick -> playPick(container, pick, onPlay, scope) {} }, onDetails = onDetails)
        }
        page == Page.QUEUE -> Queue(state, onBack = { page = Page.CHOICES }, onPlay = { id -> scope.launch { nights.playable(id)?.let(onPlay) } }, onRemove = nights::removeQueued, onRemoveGuest = nights::removeGuest)
        state.dealt || state.note != null -> Picks(container, state, easy, onPlay, onQueue = { page = Page.QUEUE }, onMore = {
            container.discover.open(state.more)
            page = Page.DISCOVER
        })
        else -> Choices(state, easy, onDeal = nights::deal, onToggle = nights::toggle, onTime = nights::setTime, onMood = nights::setMood, onAge = nights::setAge, onWatched = nights::setWatched, onLibrary = nights::toggleLibrary, onGuestsOpen = nights::setGuestsOpen, onQueue = { page = Page.QUEUE })
    }
}

private enum class Page { CHOICES, QUEUE, DISCOVER }

/**
 * Plays [pick] as tonight plays it: Individual, or with a group's part everyone from the group who's
 * here counts it with them (Watching in the same room) and it plays from the group's card.
 */
private fun playPick(container: AppContainer, pick: Pick, onPlay: (MediaItem) -> Unit, scope: kotlinx.coroutines.CoroutineScope, onError: (String) -> Unit) {
    when (val how = container.movieNights.playAs(pick)) {
        is NightPlay.Individual -> onPlay(pick.item)
        is NightPlay.InTheRoom -> scope.launch {
            val e = container.runTogether(how.choice)
            if (e != null) onError(e) else onPlay(pick.item.copy(watchGroupId = how.choice.groupId))
        }
    }
}

/** "Joe (you)", "Tommy · waiting to join", "Kim". */
@Composable
private fun label(p: NightPerson, first: Boolean) = when {
    first -> stringResource(R.string.movie_night_person_you, p.name)
    p.kind == NightPerson.Kind.WAITING -> stringResource(R.string.movie_night_person_waiting, p.name)
    else -> p.name
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(state: NightState, easy: Boolean, onDeal: () -> Unit, onToggle: (String) -> Unit, onTime: (NightTime) -> Unit, onMood: (Mood) -> Unit, onAge: (dev.nitrate.core.nights.AgeLimit) -> Unit, onWatched: (dev.nitrate.core.nights.WatchedBefore) -> Unit, onLibrary: (String) -> Unit, onGuestsOpen: (Boolean) -> Unit, onQueue: () -> Unit) {
    val first = remember { FocusRequester() }
    var landed by remember { mutableStateOf(false) }
    LaunchedEffect(state.people.isNotEmpty()) {
        if (state.people.isEmpty()) return@LaunchedEffect
        for (wait in longArrayOf(0, 16, 50, 100, 200, 400)) {
            if (wait > 0) kotlinx.coroutines.delay(wait)
            if (landed) return@LaunchedEffect
            runCatching { first.requestFocus() }
        }
    }
    val gap = Arrangement.spacedBy(10.dp)
    Row(Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 36.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
        Column(Modifier.weight(1.6f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(stringResource(R.string.movie_night_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.movie_night_who_is_here), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                state.people.forEachIndexed { i, p ->
                    val on = p.id in state.here || p.kind == NightPerson.Kind.WAITING
                    FilterChip(on, onClick = { onToggle(p.id) }, modifier = if (i == 0) Modifier.focusRequester(first).onFocusChanged { if (it.isFocused) landed = true } else Modifier) { Text(label(p, i == 0)) }
                }
                state.night?.guests?.takeIf { it.isNotEmpty() }?.let { g -> Text(pluralStringResource(R.plurals.movie_night_guests, g.size, g.size), style = MaterialTheme.typography.bodyMedium) }
            }
            // From: the libraries the deal draws from, and guests add from (the last one stays ticked).
            if (state.libraries.size > 1) {
                Text(stringResource(R.string.movie_night_from), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                    state.libraries.forEach { (id, name) -> FilterChip(id in state.from, onClick = { onLibrary(id) }) { Text(name) } }
                }
            }
            Text(stringResource(R.string.movie_night_how_long), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                NightTime.entries.forEach { t -> FilterChip(state.time == t, onClick = { onTime(t) }) { Text(t.label.text()) } }
            }
            if (!easy) {
                Text(stringResource(R.string.movie_night_mood), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                    Mood.entries.forEach { m -> FilterChip(state.mood == m, onClick = { onMood(m) }) { Text(m.label.text()) } }
                }
            }
            if (!easy) {
                // Watched before, for everyone here: one heavy watcher can't empty the deal unless it's Unwatched only.
                Text(dev.nitrate.core.nights.WatchedBefore.heading.text(), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                    dev.nitrate.core.nights.WatchedBefore.entries.forEach { w -> FilterChip(state.watched == w, onClick = { onWatched(w) }) { Text(w.label.text()) } }
                }
            }
            // Guests or not: the oldest age a pick may be rated for.
            Text(stringResource(R.string.movie_night_age), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                dev.nitrate.core.nights.AgeLimit.entries.forEach { a -> val ageDescription = if (a == dev.nitrate.core.nights.AgeLimit.ANY) stringResource(R.string.movie_night_any_age) else stringResource(R.string.movie_night_age_limit, a.label.text()); FilterChip(state.age == a, onClick = { onAge(a) }, modifier = Modifier.semantics { contentDescription = ageDescription }) { Text(a.label.text()) } }
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = onDeal, enabled = !state.dealing) { Text(if (state.dealing) stringResource(R.string.movie_night_dealing) else stringResource(R.string.movie_night_deal_three)) }
        }
        val url = state.guestUrl
        val night = state.night
        if (!easy && url != null && night != null) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.movie_night_guests_scan), style = MaterialTheme.typography.titleMedium)
                val codeDescription = stringResource(R.string.movie_night_code_description)
                if (night.rules?.open != false) QrCode(url, size = 220.dp, modifier = Modifier.semantics { contentDescription = codeDescription })
                Text(NightWords.rules(night.rules, state.libraries, night.guests.size).text(), style = MaterialTheme.typography.bodySmall)
                // Guests add from the same libraries and age as the deal: their only setting is whether they may join.
                val open = night.rules?.open != false
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(open, onClick = { onGuestsOpen(!open) }) { Text(if (open) stringResource(R.string.movie_night_guests_can_join) else stringResource(R.string.movie_night_guests_cannot_join)) }
                    OutlinedButton(onClick = onQueue) { Text(stringResource(R.string.movie_night_queue_count, night.queue.size)) }
                }
            }
        }
    }
}

@Composable
private fun Picks(container: AppContainer, state: NightState, easy: Boolean, onPlay: (MediaItem) -> Unit, onQueue: () -> Unit, onMore: () -> Unit) {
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
    // Focus is asked over the first frames until the first pick (or Deal again, with none) has it: asked once, while
    // the page is still being placed, it can land nowhere, and the remote's first press then goes anywhere.
    var landed by remember(state.picks) { mutableStateOf(false) }
    LaunchedEffect(state.picks) {
        for (wait in longArrayOf(0, 16, 50, 100, 200, 400)) {
            if (wait > 0) kotlinx.coroutines.delay(wait)
            if (landed) return@LaunchedEffect
            runCatching { if (state.picks.isEmpty()) dealAgain.requestFocus() else first.requestFocus() }
        }
    }
    fun play(pick: Pick) = playPick(container, pick, onPlay, scope) { error = it }
    val tally = state.tally()
    var plots by remember { mutableStateOf(false) }
    if (plots) PlotsPanel(state.picks, safe, startAt = focused, onPlay = { plots = false; play(it) }, onDismiss = { plots = false })
    Column(Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Text(stringResource(R.string.movie_night_tonights_three), style = MaterialTheme.typography.headlineMedium)
            if (state.night != null && state.picks.isNotEmpty()) Text(state.voted.text(), style = MaterialTheme.typography.bodyMedium)
        }
        state.note?.let { Text(it.text(), style = MaterialTheme.typography.bodyLarge) }
        // The buttons under the picks always keep their room: the cards take what's left, so on a TV's 540 dp
        // the posters shrink rather than pushing Deal again and the others off the screen.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val cardHeight = (maxHeight - PICK_WORDS).coerceIn(150.dp, 330.dp)
        val cardWidth = cardHeight * (2f / 3f)
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            state.picks.forEachIndexed { i, pick ->
                val shown = safe.getOrElse(i) { pick.item }.showPictured()
                val pickDescription = stringResource(R.string.movie_night_pick_description, shown.spokenTitle, pick.why.text())
                Column(Modifier.width(maxOf(cardWidth, 220.dp)), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MediaCard(
                        item = shown,
                        imageUrl = container.server.imageUrl(shown, ImageKind.PRIMARY, 480),
                        width = cardWidth, aspectRatio = 2f / 3f,
                        onClick = { play(pick) }, onPlay = { play(pick) },
                        onFocus = { focused = pick.id },
                        modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .onFocusChanged { if (it.isFocused) { focused = pick.id; landed = true } }
                            .semantics { contentDescription = pickDescription },
                    )
                    Text(pick.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(pick.facts.text(), style = MaterialTheme.typography.bodySmall)
                    Text(pick.why.text(), style = MaterialTheme.typography.bodySmall)
                    Text(pick.viewing(groups).text(), style = MaterialTheme.typography.labelMedium)
                    if (state.anyVotes) Text(Votes.words(tally[pick.id] ?: 0).text(), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state.anyVotes) Button(onClick = { nights.winner(focused)?.let(::play) }) { Text(stringResource(R.string.movie_night_play_winner)) }
            if (state.picks.isNotEmpty()) OutlinedButton(onClick = { plots = true }) { Text(dev.nitrate.core.nights.PickPlots.button.text()) }
            OutlinedButton(onClick = nights::deal, enabled = !state.dealing, modifier = Modifier.focusRequester(dealAgain).onFocusChanged { if (it.isFocused) landed = true }) { Text(if (state.dealing) stringResource(R.string.movie_night_dealing) else stringResource(R.string.movie_night_deal_again)) }
            // The rest of what fits, as a slideshow of artwork.
            if (state.more.isNotEmpty()) OutlinedButton(onClick = onMore) { Text(stringResource(R.string.movie_night_browse_more)) }
            state.night?.let { n -> if (!easy) OutlinedButton(onClick = onQueue) { Text(stringResource(R.string.movie_night_queue_count, n.queue.size)) } }
            if (!easy) OutlinedButton(onClick = nights::change) { Text(stringResource(R.string.movie_night_change)) }
        }
    }
}

/**
 * Show plots (core `PickPlots`, shared with the other apps): the three picks' plot overviews together in a side panel,
 * so they can be compared before voting. Each is a stop of its own (focus starts on the pick last focused on the page,
 * and moving through them scrolls the panel); OK on one plays it, as its card does.
 */
@Composable
private fun PlotsPanel(picks: List<Pick>, safe: List<MediaItem>, startAt: String?, onPlay: (Pick) -> Unit, onDismiss: () -> Unit) {
    val start = remember { FocusRequester() }
    // The panel's window opens over the first frames: focus is asked until it lands.
    var landed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { repeat(20) { if (landed) return@LaunchedEffect; runCatching { start.requestFocus() }; kotlinx.coroutines.delay(50) } }
    val plots = safe.map { dev.nitrate.tv.ui.partners.plotOf(it) }
    val entries = dev.nitrate.core.nights.PickPlots.entries(picks, plots)
    val startIndex = dev.nitrate.core.nights.PickPlots.startIndex(picks, startAt)
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss, width = 640) {
        Text(dev.nitrate.core.nights.PickPlots.heading.text(), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
        entries.forEachIndexed { i, entry ->
            androidx.tv.material3.Surface(
                onClick = { onPlay(entry.pick) },
                shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)),
                colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    focusedContainerColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f),
                    contentColor = MaterialTheme.colorScheme.onSurface, focusedContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1f),
                modifier = Modifier.fillMaxWidth().then(if (i == startIndex) Modifier.focusRequester(start).onFocusChanged { if (it.isFocused) landed = true } else Modifier),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.title, style = MaterialTheme.typography.titleLarge)
                    Text(entry.facts.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        entry.plot.text(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (entry.hasPlot) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/** Room under each pick's poster for its name (two lines), facts, why, Group or Individual, and votes. */
private val PICK_WORDS = 150.dp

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
        Text(stringResource(R.string.movie_night_queue_title), style = MaterialTheme.typography.headlineMedium)
        if (queue.isEmpty()) Text(stringResource(R.string.movie_night_queue_empty), style = MaterialTheme.typography.bodyLarge)
        queue.forEachIndexed { i, q ->
            val removeDescription = stringResource(R.string.movie_night_remove_title, q.name)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("${i + 1}", style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f)) {
                    Text(q.name, style = MaterialTheme.typography.titleMedium)
                    Text(q.line.text(), style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = { onPlay(q.itemId) }, modifier = if (i == 0) firstHolds else Modifier) { Text(stringResource(R.string.movie_night_play)) }
                OutlinedButton(onClick = { onRemove(q.itemId) }, modifier = Modifier.semantics { contentDescription = removeDescription }) { Text(stringResource(R.string.movie_night_remove)) }
            }
        }
        if (guests.isNotEmpty()) {
            Text(stringResource(R.string.movie_night_guests_here), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                guests.forEach { g -> val guestDescription = stringResource(R.string.movie_night_remove_guest_description, g.name); OutlinedButton(onClick = { onRemoveGuest(g.id) }, modifier = Modifier.semantics { contentDescription = guestDescription }) { Text(stringResource(R.string.movie_night_remove_guest, g.name)) } }
            }
        }
        OutlinedButton(onClick = onBack, modifier = if (queue.isEmpty()) firstHolds else Modifier) { Text(stringResource(R.string.movie_night_back)) }
    }
}
