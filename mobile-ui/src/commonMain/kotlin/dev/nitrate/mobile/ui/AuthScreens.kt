package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.nitrate.core.model.DiscoveredServer
import dev.nitrate.core.model.InvalidCredentialsException
import dev.nitrate.core.model.ServerUser
import dev.nitrate.core.model.SessionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.auth_screens_cannot_reach
import dev.nitrate.mobile.ui.res.auth_screens_incorrect
import dev.nitrate.mobile.ui.res.auth_screens_no_browser
import dev.nitrate.mobile.ui.res.auth_screens_quick_connect_failed
import dev.nitrate.mobile.ui.res.auth_screens_sign_in_failed
import dev.nitrate.mobile.ui.res.auth_screens_sign_in_with
import dev.nitrate.mobile.ui.res.auth_screens_unreachable
import dev.nitrate.mobile.ui.res.auth_screens_your_server
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import dev.nitrate.mobile.ui.res.auth_screens_address_hint
import dev.nitrate.mobile.ui.res.auth_screens_checking
import dev.nitrate.mobile.ui.res.auth_screens_connect
import dev.nitrate.mobile.ui.res.auth_screens_connect_title
import dev.nitrate.mobile.ui.res.auth_screens_connecting
import dev.nitrate.mobile.ui.res.auth_screens_downloads
import dev.nitrate.mobile.ui.res.auth_screens_finish_in_browser
import dev.nitrate.mobile.ui.res.auth_screens_found
import dev.nitrate.mobile.ui.res.auth_screens_none_found
import dev.nitrate.mobile.ui.res.auth_screens_offline
import dev.nitrate.mobile.ui.res.auth_screens_open_again
import dev.nitrate.mobile.ui.res.auth_screens_or_password
import dev.nitrate.mobile.ui.res.auth_screens_password
import dev.nitrate.mobile.ui.res.auth_screens_quick_connect
import dev.nitrate.mobile.ui.res.auth_screens_quick_connect_where
import dev.nitrate.mobile.ui.res.auth_screens_search_again
import dev.nitrate.mobile.ui.res.auth_screens_searching
import dev.nitrate.mobile.ui.res.auth_screens_server_address
import dev.nitrate.mobile.ui.res.auth_screens_server_addresses
import dev.nitrate.mobile.ui.res.auth_screens_sign_in
import dev.nitrate.mobile.ui.res.auth_screens_signing_in
import dev.nitrate.mobile.ui.res.auth_screens_try_again
import dev.nitrate.mobile.ui.res.auth_screens_use_password
import dev.nitrate.mobile.ui.res.auth_screens_use_quick_connect
import dev.nitrate.mobile.ui.res.auth_screens_username
import dev.nitrate.mobile.ui.res.auth_screens_waiting_approval
import dev.nitrate.mobile.ui.res.auth_screens_waiting_sign_in
import dev.nitrate.mobile.ui.res.auth_screens_writing

/** Centred, width-limited column so forms read well on tablets too. */
@Composable
internal fun FormPage(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().fadingScroll().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) { content() }
    }
}

@Composable
fun ConnectScreen(actions: AppActions, onConnected: (serverUrl: String, serverName: String) -> Unit) {
    var address by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(true) }
    var searchRun by remember { mutableStateOf(0) }
    val found = remember { mutableStateListOf<DiscoveredServer>() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(searchRun) {
        searching = true
        runCatching { actions.server.discoverServers().collect { s -> if (found.none { it.id == s.id }) found += s } }
        searching = false
    }

    fun connect(input: String) {
        if (input.isBlank() || busy) return
        busy = true
        error = null
        scope.launch {
            runCatching { actions.server.findServer(input.trim()) }
                .onSuccess { onConnected(it.address, it.name) }
                .onFailure { error = it.said() ?: getString(Res.string.auth_screens_unreachable) }
            busy = false
        }
    }

    FormPage {
        Text("Nitrate", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        Text(stringResource(Res.string.auth_screens_connect_title), style = MaterialTheme.typography.titleMedium)
        Text(
            when {
                found.isNotEmpty() -> stringResource(Res.string.auth_screens_found)
                searching -> stringResource(Res.string.auth_screens_searching)
                else -> stringResource(Res.string.auth_screens_none_found)
            },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        found.forEach { server ->
            Card(Modifier.fillMaxWidth().clickable { connect(server.address) }) {
                ListItem(headlineContent = { Text(server.name) }, supportingContent = { Text(server.address) })
            }
        }
        if (!searching && found.isEmpty()) OutlinedButton(onClick = { searchRun++ }) { Text(stringResource(Res.string.auth_screens_search_again)) }
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            label = { Text(stringResource(Res.string.auth_screens_server_address)) },
            placeholder = { Text(stringResource(Res.string.auth_screens_address_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { connect(address) }),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { connect(address) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) stringResource(Res.string.auth_screens_connecting) else stringResource(Res.string.auth_screens_connect))
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
fun LoginScreen(actions: AppActions, serverUrl: String, serverName: String, userName: String = "", onLoggedIn: () -> Unit) {
    var username by remember { mutableStateOf(userName) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var quickConnect by remember { mutableStateOf(false) }
    var sso by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val users by produceState(emptyList<ServerUser>(), serverUrl) { value = actions.server.publicUsers(serverUrl) }
    val quickConnectAvailable by produceState(false, serverUrl) { value = actions.server.quickConnectEnabled(serverUrl) }
    val provider by produceState<dev.nitrate.core.model.SsoProvider?>(null, serverUrl) { value = actions.server.ssoProvider(serverUrl) }

    fun signIn() {
        if (username.isBlank() || busy) return
        busy = true
        error = null
        scope.launch {
            runCatching { actions.server.login(serverUrl, username.trim(), password) }
                .onSuccess { onLoggedIn() }
                .onFailure { error = if (it is InvalidCredentialsException) getString(Res.string.auth_screens_incorrect) else it.said() ?: getString(Res.string.auth_screens_sign_in_failed) }
            busy = false
        }
    }

    if (quickConnect) {
        QuickConnect(actions, serverUrl, onLoggedIn) { quickConnect = false }
        return
    }
    provider?.takeIf { sso }?.let {
        SingleSignOn(actions, serverUrl, it, onLoggedIn) { sso = false }
        return
    }

    FormPage {
        Text(stringResource(Res.string.auth_screens_sign_in), style = MaterialTheme.typography.headlineMedium)
        Text(serverName, color = MaterialTheme.colorScheme.onSurfaceVariant)
        provider?.let { p ->
            Button(onClick = { sso = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.auth_screens_sign_in_with, p.name)) }
            Text(stringResource(Res.string.auth_screens_or_password), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (users.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(users, key = { it.id }) { user ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable {
                            username = user.name
                            if (!user.hasPassword) signIn()
                        },
                    ) {
                        Box(Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
                            if (user.imageUrl != null) {
                                AsyncImage(user.imageUrl, user.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Text(user.name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        Text(user.name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
        OutlinedTextField(username, { username = it }, label = { Text(stringResource(Res.string.auth_screens_username)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
        OutlinedTextField(password, { password = it }, label = { Text(stringResource(Res.string.auth_screens_password)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { signIn() }))
        Button(onClick = ::signIn, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) stringResource(Res.string.auth_screens_signing_in) else stringResource(Res.string.auth_screens_sign_in)) }
        if (quickConnectAvailable) {
            OutlinedButton(onClick = { quickConnect = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.auth_screens_use_quick_connect)) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun QuickConnect(actions: AppActions, serverUrl: String, onLoggedIn: () -> Unit, onCancel: () -> Unit) {
    var code by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(attempt) {
        error = null
        code = null
        runCatching {
            val request = actions.server.startQuickConnect(serverUrl)
            code = request.code
            while (!actions.server.quickConnectApproved(request.secret)) delay(3_000)
            actions.server.finishQuickConnect(serverUrl, request.secret)
        }.onSuccess { onLoggedIn() }.onFailure { error = it.said() ?: getString(Res.string.auth_screens_quick_connect_failed) }
    }
    FormPage {
        Text(stringResource(Res.string.auth_screens_quick_connect), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(Res.string.auth_screens_quick_connect_where),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(code?.chunked(3)?.joinToString(" ") ?: "…", fontSize = 48.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        if (error == null) Text(stringResource(Res.string.auth_screens_waiting_approval), color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (error != null) Button(onClick = { attempt++ }) { Text(stringResource(Res.string.auth_screens_try_again)) }
            TextButton(onClick = onCancel) { Text(stringResource(Res.string.auth_screens_use_password)) }
        }
    }
}

/**
 * Single sign-on: opens the server's sign-in page in the browser (confirm the code, sign in with
 * the identity provider) and signs in here once that's done.
 */
@Composable
private fun SingleSignOn(actions: AppActions, serverUrl: String, provider: dev.nitrate.core.model.SsoProvider, onLoggedIn: () -> Unit, onCancel: () -> Unit) {
    val platformActions = dev.nitrate.mobile.platform.rememberPlatformActions()
    var request by remember { mutableStateOf<dev.nitrate.core.model.SsoRequest?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val noBrowser = stringResource(Res.string.auth_screens_no_browser)
    fun open(url: String) {
        if (!platformActions.openUrl(url)) error = noBrowser
    }
    LaunchedEffect(attempt) {
        error = null
        request = null
        runCatching {
            val started = actions.server.startSso(serverUrl)
            request = started
            open(started.url)
            while (true) {
                delay(2_000)
                when (val status = runCatching { actions.server.pollSso(serverUrl, started) }.getOrElse { dev.nitrate.core.model.SsoStatus.Waiting }) {
                    dev.nitrate.core.model.SsoStatus.Waiting -> Unit
                    dev.nitrate.core.model.SsoStatus.Done -> return@runCatching
                    is dev.nitrate.core.model.SsoStatus.Failed -> throw dev.nitrate.core.words.WordsException(status.why)
                }
            }
        }.onSuccess { onLoggedIn() }.onFailure { error = it.said() ?: getString(Res.string.auth_screens_sign_in_failed) }
    }
    FormPage {
        Text(stringResource(Res.string.auth_screens_sign_in_with, provider.name), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(Res.string.auth_screens_finish_in_browser),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(request?.code ?: "…", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, letterSpacing = 4.sp)
        if (error == null) Text(stringResource(Res.string.auth_screens_waiting_sign_in), color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (error != null) Button(onClick = { attempt++ }) { Text(stringResource(Res.string.auth_screens_try_again)) }
            else request?.let { r -> OutlinedButton(onClick = { open(r.url) }) { Text(stringResource(Res.string.auth_screens_open_again)) } }
            TextButton(onClick = onCancel) { Text(stringResource(Res.string.auth_screens_use_password)) }
        }
    }
}

/** Shown when the server can't be reached; writing still works. Re-checks every 30 s. */
@Composable
fun OfflineScreen(actions: AppActions, onOnline: () -> Unit, onSignedOut: () -> Unit, onServers: () -> Unit = {}) {
    var checking by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    var downloads by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun check() {
        checking = true
        // Every saved address (local, VPN, remote), not just the one that stopped answering.
        when (actions.server.reconnect()) {
            SessionState.VALID -> onOnline()
            SessionState.EXPIRED, SessionState.NONE -> onSignedOut()
            SessionState.UNREACHABLE -> Unit
        }
        checking = false
    }
    LaunchedEffect(Unit) {
        // Straight away too: coming back from the server addresses, a new one may answer.
        delay(1_000)
        check()
        while (true) {
            delay(30_000)
            check()
        }
    }
    // Back closes these views (this page is the only one: Back would otherwise leave the app).
    dev.nitrate.mobile.platform.PlatformBackHandler(enabled = writing || downloads) { writing = false; downloads = false }
    if (writing) {
        WritingScreen(actions, onBack = { writing = false })
        return
    }
    if (downloads) {
        DownloadsScreen(actions, onBack = { downloads = false })
        return
    }
    FormPage {
        Text(stringResource(Res.string.auth_screens_offline), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(Res.string.auth_screens_cannot_reach, actions.server.serverUrl ?: stringResource(Res.string.auth_screens_your_server)),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = { downloads = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.auth_screens_downloads)) }
        OutlinedButton(onClick = { writing = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.auth_screens_writing)) }
        OutlinedButton(onClick = onServers, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.auth_screens_server_addresses)) }
        OutlinedButton(onClick = { scope.launch { check() } }, enabled = !checking, modifier = Modifier.fillMaxWidth()) {
            Text(if (checking) stringResource(Res.string.auth_screens_checking) else stringResource(Res.string.auth_screens_try_again))
        }
    }
}
