package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.playback.HouseholdLines
import dev.nitrate.core.playback.HouseholdWays
import dev.nitrate.core.playback.WayOfWatching
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Settings → Tools → Starting ways of watching (admins, with the Companion): one line per
 * original language, the way someone who hasn't chosen for a show starts with ("Recommended" in
 * every track picker), or "Follow the household". Counts are of people, never who or which titles.
 */
@Composable
fun WaysOfWatchingScreen(container: AppContainer) {
    val companion by container.companion.collectAsState()
    val available = companion?.features?.contains(HouseholdLines.FEATURE) == true
    var ways by remember { mutableStateOf<HouseholdWays?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<HouseholdLines.Line?>(null) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    suspend fun reload() {
        runCatching { container.householdWays(fresh = true) ?: error("No response") }.onSuccess { ways = it; error = null }.onFailure { error = "Could not reach the server: ${it.message}" }
    }
    LaunchedEffect(available) { if (available) reload() }
    // Focus lands on the first language once they're in (never left nowhere).
    LaunchedEffect(ways != null) { repeat(5) { runCatching { first.requestFocus() }; delay(60) } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Text("Starting ways of watching", style = MaterialTheme.typography.headlineMedium)
                Text("Used for shows a person has not chosen a way of watching for", color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    !available -> Text("Requires the Nitrate Companion on your server", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    ways == null -> Text("Contacting the server…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (available && ways != null) {
            HouseholdLines.lines(ways).forEachIndexed { n, line ->
                item(key = line.language) {
                    ListItem(
                        selected = false,
                        onClick = { editing = line },
                        headlineContent = { Text(line.name) },
                        supportingContent = { Text(line.summary) },
                        trailingContent = { Text("Change", color = dev.nitrate.tv.ui.theme.accentText()) },
                        modifier = Modifier.widthIn(max = 1000.dp).then(if (n == 0) Modifier.focusRequester(first) else Modifier),
                    )
                }
            }
        }
    }
    editing?.let { line ->
        val focus = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvPanel({ editing = null }, width = 520) {
            Column(Modifier.fillMaxWidth()) {
                Text(line.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
                (listOf<WayOfWatching?>(null) + WayOfWatching.entries).forEachIndexed { i, way ->
                    val selected = way == line.way
                    ListItem(
                        selected = selected,
                        onClick = {
                            editing = null
                            scope.launch {
                                runCatching { container.setHouseholdWay(line.language, way) }.onFailure { error = "Could not save: ${it.message}" }
                                reload()
                            }
                        },
                        headlineContent = { Text(way?.label ?: "Follow the household") },
                        supportingContent = if (way == null) ({ Text("Uses the way most of the household chooses") }) else null,
                        trailingContent = if (selected) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                        modifier = if (selected) Modifier.focusRequester(focus) else Modifier,
                    )
                }
            }
        }
        LaunchedEffect(line) { runCatching { focus.requestFocus() } }
    }
}
