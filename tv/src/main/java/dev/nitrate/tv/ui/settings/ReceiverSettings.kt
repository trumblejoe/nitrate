package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.receiver.ReceiverLink
import dev.nitrate.core.receiver.ReceiverReader
import dev.nitrate.core.receiver.ReceiverSignal
import kotlinx.coroutines.delay

/**
 * Picture & sound → Receiver on the network: a Denon, Marantz, Yamaha, Onkyo, Pioneer or Integra
 * receiver to ask what it's playing (the TV & receiver check then reads it instead of asking).
 * What it says now shows under the line while the page is open.
 */
@Composable
internal fun ReceiverRow(settings: PlaybackSettings, update: ((PlaybackSettings) -> PlaybackSettings) -> Unit, reader: ReceiverReader) {
    var open by remember { mutableStateOf(false) }
    val link = settings.receiver
    val now by produceState<ReceiverSignal?>(null, link) {
        value = null
        if (link == null) return@produceState
        while (true) {
            value = reader.signal(link)
            delay(3_000)
        }
    }
    ListItem(
        selected = false,
        onClick = { open = true },
        headlineContent = { Text("Receiver on the network") },
        supportingContent = link?.let { { Text(now?.let { "Now: ${it.label}" } ?: "Not answering") } },
        trailingContent = { Text("${link?.let { it.name.ifBlank { it.brand.label } } ?: "None"}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (open) dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { open = false }, width = 640) {
        var looked by remember { mutableStateOf(0) }
        val found by produceState<List<ReceiverLink>?>(null, looked) {
            value = null
            value = reader.find()
        }
        val first = remember { FocusRequester() }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Text("Receiver on the network", style = MaterialTheme.typography.headlineSmall)
            OutlinedButton(onClick = { looked++ }, modifier = Modifier.focusRequester(first)) { Text("Look again") }
            val list = found
            when {
                list == null -> Text("Looking…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                list.isEmpty() -> Text("None found · Denon, Marantz, Yamaha, Onkyo, Pioneer, Integra", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            list.orEmpty().forEach { r ->
                ListItem(
                    selected = r.host == link?.host,
                    onClick = { update { it.copy(receiver = r) }; open = false },
                    headlineContent = { Text(r.name.ifBlank { r.brand.label }) },
                    supportingContent = { Text("${r.brand.label} · ${r.host}") },
                )
            }
            if (link != null) ListItem(
                selected = false,
                onClick = { update { it.copy(receiver = null) }; open = false },
                headlineContent = { Text("None") },
            )
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}
