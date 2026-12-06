package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.playback.HouseholdLines
import dev.nitrate.core.playback.HouseholdWays
import dev.nitrate.core.playback.WayOfWatching
import kotlinx.coroutines.launch

/**
 * Settings → Tools → Starting ways of watching (admins, with the Companion): one line per
 * original language, the way someone who hasn't chosen for a show starts with ("Recommended" in
 * every track picker), or "Follow the household" (what most people here choose). Counts are of
 * people, never who or which titles.
 */
@Composable
fun WaysOfWatchingScreen(actions: AppActions) {
    val companion by actions.container.companion.collectAsState()
    val available = companion?.features?.contains(HouseholdLines.FEATURE) == true
    var ways by remember { mutableStateOf<HouseholdWays?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<HouseholdLines.Line?>(null) }
    val scope = rememberCoroutineScope()
    suspend fun reload() {
        runCatching { actions.container.householdWays(fresh = true) ?: error("No answer") }.onSuccess { ways = it; error = null }.onFailure { error = "Could not reach the server: ${it.message}" }
    }
    LaunchedEffect(available) { if (available) reload() }
    val easy = LocalDisplayPrefs.current.easyMode
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Starting ways of watching", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Used for shows a person has not chosen a way of watching for", color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    !available -> Text("Requires the Nitrate Companion on your server", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    ways == null -> CircularProgressIndicator()
                }
            }
        }
        if (available && ways != null) items(HouseholdLines.lines(ways), key = { it.language }) { line ->
            ListItem(
                modifier = Modifier.pressable(onClick = { editing = line }),
                headlineContent = { Text(line.name) },
                supportingContent = { Text(line.summary) },
                trailingContent = { Text("Change", color = accentColor()) },
            )
        }
        if (available && ways != null && !easy) item {
            Text(
                "A way of watching set here is marked Recommended in every track list. A person's own choices take precedence once they have watched five shows in that language the same way.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp),
            )
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = NavBarClearance)) }
    }
    editing?.let { line ->
        val choices = listOf<WayOfWatching?>(null) + WayOfWatching.entries
        NitrateDialog(
            onDismissRequest = { editing = null },
            title = { Text(line.name) },
            text = {
                Column {
                    choices.forEach { way ->
                        val selected = way == line.way
                        ListItem(
                            modifier = Modifier.selectable(selected = selected, role = Role.RadioButton) {
                                editing = null
                                scope.launch {
                                    runCatching { actions.container.setHouseholdWay(line.language, way) }.onFailure { error = "Could not save: ${it.message}" }
                                    reload()
                                }
                            },
                            leadingContent = { RadioButton(selected = selected, onClick = null) },
                            headlineContent = { Text(way?.label ?: "Follow the household") },
                            supportingContent = if (way == null) ({ Text("Uses the way most of the household chooses") }) else null,
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editing = null }) { Text("Close") } },
        )
    }
}
