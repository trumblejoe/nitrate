package dev.nitrate.tv.ui.connect

import dev.nitrate.android.words.said
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.MediaServer
import dev.nitrate.tv.ui.components.TvTextField
import kotlinx.coroutines.launch
import dev.nitrate.core.model.DiscoveredServer
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

@Composable
fun ConnectScreen(
    repository: MediaServer,
    onConnected: (serverUrl: String, serverName: String) -> Unit,
) {
    var address by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(true) }
    var searchRun by remember { mutableStateOf(0) }
    val found = remember { mutableStateListOf<DiscoveredServer>() }
    val firstServer = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val unreachable = stringResource(R.string.connect_screen_unreachable)

    // Broadcast discovery: servers on the same network answer within a few seconds.
    LaunchedEffect(searchRun) {
        searching = true
        runCatching {
            repository.discoverServers().collect { server ->
                if (found.none { it.id == server.id }) {
                    found += server
                    if (found.size == 1) runCatching { firstServer.requestFocus() }
                }
            }
        }
        searching = false
    }

    fun connect(input: String) {
        if (input.isBlank() || busy) return
        busy = true
        error = null
        scope.launch {
            runCatching { repository.findServer(input.trim()) }
                .onSuccess { server ->
                    val name = server.name
                    onConnected(server.address, name)
                }
                .onFailure { error = it.said() ?: unreachable }
            busy = false
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Nitrate", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.connect_screen_title), style = MaterialTheme.typography.titleLarge)

            Text(
                when {
                    found.isNotEmpty() -> stringResource(R.string.connect_screen_found)
                    searching -> stringResource(R.string.connect_screen_searching)
                    else -> stringResource(R.string.connect_screen_none_found)
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            found.forEachIndexed { i, server ->
                ListItem(
                    selected = false,
                    onClick = { connect(server.address) },
                    headlineContent = { Text(server.name) },
                    supportingContent = { Text(server.address) },
                    modifier = if (i == 0) Modifier.focusRequester(firstServer) else Modifier,
                )
            }
            if (!searching && found.isEmpty()) {
                OutlinedButton(onClick = { searchRun++ }) { Text(stringResource(R.string.connect_screen_search_again)) }
            }

            Text(stringResource(R.string.connect_screen_enter_address), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            TvTextField(
                value = address,
                onValueChange = { address = it },
                placeholder = stringResource(R.string.connect_screen_address_placeholder),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { connect(address) }),
            )
            Button(onClick = { connect(address) }, enabled = !busy) {
                Text(if (busy) stringResource(R.string.connect_screen_connecting) else stringResource(R.string.connect_screen_connect))
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
