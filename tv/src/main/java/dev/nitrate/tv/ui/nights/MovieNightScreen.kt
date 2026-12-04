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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import dev.nitrate.core.nights.Mood
import dev.nitrate.core.nights.NightTime
import dev.nitrate.core.nights.Pick
import dev.nitrate.core.nights.Votes
import dev.nitrate.tv.ui.components.MediaCard
import dev.nitrate.tv.ui.partners.spoilerSafe
import kotlinx.coroutines.launch

/**
 * "What should we watch?" (docs/features/partners.md "Movie night"): who's here, how long, the
 * mood (not in easy mode), then three picks. Focus starts on the first choice of each page; Back on
 * the picks returns to the choices, then leaves. OK on a pick plays it through the guards
 * ([onPlay]); a group's part plays in the room with the group (Group), anything else Individual.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MovieNightScreen(container: AppContainer, easy: Boolean, onPlay: (MediaItem) -> Unit) {
    val nights = container.movieNights
    LaunchedEffect(Unit) { nights.open() }
    val state by nights.state.collectAsState()
    if (state.dealt || state.note != null) Picks(container, state, easy, onPlay)
    else Choices(state, easy, onDeal = nights::deal, onToggle = nights::toggle, onTime = nights::setTime, onMood = nights::setMood)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(state: NightState, easy: Boolean, onDeal: () -> Unit, onToggle: (String) -> Unit, onTime: (NightTime) -> Unit, onMood: (Mood) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(state.people.isNotEmpty()) { if (state.people.isNotEmpty()) runCatching { first.requestFocus() } }
    val gap = Arrangement.spacedBy(10.dp)
    Column(Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text("What should we watch?", style = MaterialTheme.typography.headlineMedium)
        Text("Who's here", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
            state.people.forEachIndexed { i, p ->
                FilterChip(p.id in state.here, onClick = { onToggle(p.id) }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) {
                    Text(if (i == 0) "${p.name} (you)" else p.name)
                }
            }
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
        Button(onClick = onDeal, enabled = !state.dealing) { Text(if (state.dealing) "Dealing…" else "Deal three picks") }
    }
}

@Composable
private fun Picks(container: AppContainer, state: NightState, easy: Boolean, onPlay: (MediaItem) -> Unit) {
    val nights = container.movieNights
    val scope = androidx.compose.runtime.rememberCoroutineScope()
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
        Text("Tonight's three", style = MaterialTheme.typography.headlineMedium)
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
                    if (state.votes.isNotEmpty()) Text(Votes.words(tally[pick.id] ?: 0), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state.votes.isNotEmpty()) Button(onClick = { nights.winner(focused)?.let(::play) }) { Text("Play the winner") }
            OutlinedButton(onClick = nights::deal, enabled = !state.dealing, modifier = Modifier.focusRequester(dealAgain)) { Text(if (state.dealing) "Dealing…" else "Deal again") }
            if (!easy) OutlinedButton(onClick = nights::change) { Text("Change who, time or mood") }
        }
    }
}
