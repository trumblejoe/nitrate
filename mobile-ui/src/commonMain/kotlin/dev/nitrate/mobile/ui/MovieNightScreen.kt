package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.nights.NightPlay
import dev.nitrate.core.model.showPictured
import dev.nitrate.core.nights.Mood
import dev.nitrate.core.nights.NightTime
import dev.nitrate.core.nights.Pick
import dev.nitrate.core.nights.Votes
import dev.nitrate.mobile.platform.PlatformBackHandler
import kotlinx.coroutines.launch

/**
 * "What should we watch?" on phones, tablets and desktop (docs/features/partners.md "Movie night"):
 * who's here, how long, the mood (not in easy mode), Deal; then the three picks, each played with
 * a tap through the guards ([AppActions.play]: to the TV when choosing for one). A group's part plays
 * in the room with the group (Group), anything else Individual. Back from the picks returns to the choices.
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
    var error by remember { mutableStateOf<String?>(null) }
    val showingPicks = state.dealt || state.note != null
    PlatformBackHandler(enabled = showingPicks) { nights.change() }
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
                            FilterChip(p.id in state.here, onClick = { nights.toggle(p.id) }, label = { Text(if (i == 0) "${p.name} (you)" else p.name) })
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
                    Button(onClick = nights::deal, enabled = !state.dealing, modifier = Modifier.fillMaxWidth()) { Text(if (state.dealing) "Dealing…" else "Deal three picks") }
                }
            }
        } else {
            state.note?.let { note -> item { Text(note, style = MaterialTheme.typography.bodyLarge) } }
            state.picks.forEachIndexed { i, pick ->
                val shown = safe.getOrElse(i) { pick.item }.showPictured()
                item(key = pick.id) {
                    Row(
                        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "${shown.spokenTitle}. ${pick.why}. Play it" },
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MediaCard(shown, actions.server.cardImage(shown, CardShape.POSTER), CardShape.POSTER, onClick = { play(pick) }, width = 96.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(pick.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(pick.facts, style = MaterialTheme.typography.bodySmall)
                            Text(pick.why, style = MaterialTheme.typography.bodySmall)
                            Text(pick.viewing(partners?.groups.orEmpty()), style = MaterialTheme.typography.labelMedium, color = accentColor())
                            if (state.votes.isNotEmpty()) Text(Votes.words(tally[pick.id] ?: 0), style = MaterialTheme.typography.labelMedium)
                            Button(onClick = { play(pick) }) { Text("Play") }
                        }
                    }
                }
            }
            error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
            item {
                Row(horizontalArrangement = gap) {
                    OutlinedButton(onClick = nights::deal, enabled = !state.dealing) { Text(if (state.dealing) "Dealing…" else "Deal again") }
                    if (!easy) OutlinedButton(onClick = nights::change) { Text("Change") }
                }
            }
        }
    }
}

/** The Library tab's way in: "What should we watch?". */
@Composable
fun MovieNightEntry(actions: AppActions) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .pressable({ actions.nav.navigate(MovieNightRoute) }).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("What should we watch?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text("›", style = MaterialTheme.typography.headlineSmall, color = accentColor())
    }
}
