package dev.nitrate.tv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.core.playback.TrackChoice

@Composable
fun TrackDialog(
    title: String,
    choices: List<TrackChoice>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvPanel(onDismiss, width = 520) {
        Column(Modifier.fillMaxWidth()) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
            if (choices.isEmpty()) Text("No tracks available", color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn {
                items(choices, key = { it.index }) { choice ->
                    val isSelected = choice.index == selected
                    ListItem(
                        selected = isSelected,
                        onClick = { onSelect(choice.index) },
                        headlineContent = { Text(choice.title) },
                        // "Recommended": what the household's starting way picks here (an admin's choice), for everyone.
                        supportingContent = if (choice.detail == null && !choice.recommended) null else ({
                            Text(listOfNotNull(choice.detail, "Recommended".takeIf { choice.recommended }).joinToString(" · "))
                        }),
                        trailingContent = if (isSelected) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                        modifier = if (isSelected || (selected == null && choice == choices.first())) Modifier.focusRequester(focus) else Modifier,
                    )
                }
            }
        }
        // Inside the panel: its window composes after the caller, so asked from outside, focus has nothing to land on.
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

/**
 * "How you watch <show>": each way the show offers in plain words, focus on the current one (else
 * the first), the household's recommended way labelled "Recommended" for everyone. One choice for
 * every episode, on every device.
 */
@Composable
fun WayOfWatchingPanel(
    show: String,
    setup: dev.nitrate.core.playback.TrackSetup,
    onChoose: (dev.nitrate.core.playback.WayOfWatching) -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvPanel(onDismiss, width = 520) {
        Column(Modifier.fillMaxWidth()) {
            Text("How you watch $show", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
            setup.ways.forEachIndexed { i, way ->
                val chosen = way == setup.way
                ListItem(
                    selected = chosen,
                    onClick = { onChoose(way) },
                    headlineContent = { Text(way.label) },
                    supportingContent = { Text(setup.describe(way) + if (way == setup.recommended.way) " · Recommended" else "") },
                    trailingContent = if (chosen) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                    modifier = if (chosen || (setup.way !in setup.ways && i == 0)) Modifier.focusRequester(focus) else Modifier,
                )
            }
            Text("Applies to every episode, on all your devices.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}
