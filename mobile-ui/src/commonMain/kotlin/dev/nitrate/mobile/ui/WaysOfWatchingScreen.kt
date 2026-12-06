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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.companion_required
import dev.nitrate.mobile.ui.res.save_failed
import dev.nitrate.mobile.ui.res.server_unreachable
import dev.nitrate.mobile.ui.res.ways_admin_change
import dev.nitrate.mobile.ui.res.ways_admin_note
import dev.nitrate.mobile.ui.res.ways_admin_subtitle
import dev.nitrate.mobile.ui.res.ways_admin_title
import dev.nitrate.mobile.ui.res.ways_follow_household
import dev.nitrate.mobile.ui.res.ways_follow_household_detail
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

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
        runCatching { actions.container.householdWays(fresh = true) ?: error("No answer") }.onSuccess { ways = it; error = null }.onFailure { error = getString(Res.string.server_unreachable, it.message.orEmpty()) }
    }
    LaunchedEffect(available) { if (available) reload() }
    val easy = LocalDisplayPrefs.current.easyMode
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.ways_admin_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(stringResource(Res.string.ways_admin_subtitle), color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    !available -> Text(stringResource(Res.string.companion_required), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                trailingContent = { Text(stringResource(Res.string.ways_admin_change), color = accentColor()) },
            )
        }
        if (available && ways != null && !easy) item {
            Text(
                stringResource(Res.string.ways_admin_note),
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
                                    runCatching { actions.container.setHouseholdWay(line.language, way) }.onFailure { error = getString(Res.string.save_failed, it.message.orEmpty()) }
                                    reload()
                                }
                            },
                            leadingContent = { RadioButton(selected = selected, onClick = null) },
                            headlineContent = { Text(way?.label ?: stringResource(Res.string.ways_follow_household)) },
                            supportingContent = if (way == null) ({ Text(stringResource(Res.string.ways_follow_household_detail)) }) else null,
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editing = null }) { Text(stringResource(Res.string.close)) } },
        )
    }
}
