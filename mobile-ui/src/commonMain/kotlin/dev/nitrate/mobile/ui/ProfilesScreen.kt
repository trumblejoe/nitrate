package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import dev.nitrate.android.words.string
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.profiles_add_account
import dev.nitrate.mobile.ui.res.profiles_ask_at_start
import dev.nitrate.mobile.ui.res.profiles_ask_at_start_detail
import dev.nitrate.mobile.ui.res.profiles_change_pin
import dev.nitrate.mobile.ui.res.profiles_done
import dev.nitrate.mobile.ui.res.profiles_enter_pin
import dev.nitrate.mobile.ui.res.profiles_lock_pin
import dev.nitrate.mobile.ui.res.profiles_manage
import dev.nitrate.mobile.ui.res.profiles_new_pin
import dev.nitrate.mobile.ui.res.profiles_ok
import dev.nitrate.mobile.ui.res.profiles_pin_again
import dev.nitrate.mobile.ui.res.profiles_pin_incorrect
import dev.nitrate.mobile.ui.res.profiles_pin_label
import dev.nitrate.mobile.ui.res.profiles_pin_length
import dev.nitrate.mobile.ui.res.profiles_pin_mismatch
import dev.nitrate.mobile.ui.res.profiles_remove
import dev.nitrate.mobile.ui.res.profiles_remove_from_device
import dev.nitrate.mobile.ui.res.profiles_remove_pin
import dev.nitrate.mobile.ui.res.profiles_remove_text
import dev.nitrate.mobile.ui.res.profiles_remove_title
import dev.nitrate.mobile.ui.res.profiles_title
import dev.nitrate.mobile.ui.res.profiles_unreachable
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.nitrate.android.storage.ProfileStore
import dev.nitrate.core.model.SavedAccount
import dev.nitrate.core.model.SessionState
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * "Who's watching?": every account signed in on this device, across servers. Pick one to switch
 * (a locked profile asks for its PIN), add another, or manage PINs and remove accounts.
 */
@Composable
fun ProfilesScreen(
    actions: AppActions,
    onOpened: () -> Unit,
    onSignInAgain: (SavedAccount) -> Unit,
    onAdd: () -> Unit,
) {
    val c = actions.container
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val accounts by produceState(emptyList<SavedAccount>(), refresh) { value = c.server.savedAccounts() }
    val locked by c.profiles.locked.collectAsState(emptySet())
    val askAtStart by c.profiles.askAtStart.collectAsState(false)
    var editing by remember { mutableStateOf(false) }
    var unlocking by remember { mutableStateOf<SavedAccount?>(null) }
    var managing by remember { mutableStateOf<SavedAccount?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun open(account: SavedAccount) {
        message = null
        scope.launch {
            when (c.switchAccount(account.key)) {
                SessionState.VALID -> onOpened()
                SessionState.EXPIRED -> onSignInAgain(account)
                SessionState.UNREACHABLE -> message = getString(Res.string.profiles_unreachable, account.serverName)
                SessionState.NONE -> refresh++
            }
        }
    }

    TintedBackdrop(null) {
        LazyVerticalGrid(
            GridCells.Adaptive(120.dp),
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 16.dp, bottom = bottomInset(16.dp)),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    Spacer(Modifier.height(40.dp))
                    Text(if (editing) stringResource(Res.string.profiles_manage) else stringResource(Res.string.profiles_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
            items(accounts, key = { it.key }) { account ->
                Avatar(
                    account,
                    locked = account.key in locked,
                    current = account.key == c.server.currentAccountKey,
                    editing = editing,
                    showServer = accounts.map { it.serverUrl }.distinct().size > 1,
                    onClick = {
                        when {
                            editing -> managing = account
                            account.key in locked -> unlocking = account
                            else -> open(account)
                        }
                    },
                )
            }
            if (!editing) {
                item {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.pressable(onAdd)) {
                        Box(Modifier.size(96.dp).clip(CircleShape).border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape), Alignment.Center) {
                            Icon(Icons.Filled.Add, null, Modifier.size(40.dp))
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(Res.string.profiles_add_account), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (editing) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(Res.string.profiles_ask_at_start), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(Res.string.profiles_ask_at_start_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(askAtStart, { scope.launch { c.profiles.setAskAtStart(it) } }, Modifier.labelled(stringResource(Res.string.profiles_ask_at_start)))
                        }
                    }
                    PillButton(if (editing) stringResource(Res.string.profiles_done) else stringResource(Res.string.profiles_manage), null, primary = editing, onClick = { editing = !editing })
                }
            }
        }
    }

    unlocking?.let { account ->
        PinDialog(
            title = stringResource(Res.string.profiles_enter_pin, account.userName),
            check = { pin -> c.profiles.check(account.key, pin) },
            onDone = { unlocking = null; open(account) },
            tryAgainAt = c.profiles.tryAgainAt,
            onDismiss = { unlocking = null },
        )
    }
    managing?.let { account ->
        ManageProfile(actions, account, hasPin = account.key in locked, onChanged = { managing = null; refresh++ }, onDismiss = { managing = null })
    }
}

@Composable
private fun Avatar(account: SavedAccount, locked: Boolean, current: Boolean, editing: Boolean, showServer: Boolean, onClick: () -> Unit) {
    val accent = accentColor()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.pressable(onClick)) {
        Box(contentAlignment = Alignment.BottomEnd) {
            Box(
                Modifier.size(96.dp).clip(CircleShape).background(accent.copy(alpha = 0.35f))
                    .border(if (current) 3.dp else 0.dp, if (current) accent else Color.Transparent, CircleShape),
                Alignment.Center,
            ) {
                Text(account.userName.take(1).uppercase(), fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Color.White)
                if (account.imageUrl != null) AsyncImage(account.imageUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (locked || editing) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface), Alignment.Center) {
                    Icon(if (editing) Icons.Filled.Edit else Icons.Filled.Lock, null, Modifier.size(16.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(account.userName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        if (showServer) Text(account.serverName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Set, change or remove a profile's PIN, or remove the account from this device. */
@Composable
private fun ManageProfile(actions: AppActions, account: SavedAccount, hasPin: Boolean, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val c = actions.container
    val scope = rememberCoroutineScope()
    // Changing or removing a PIN needs the current one first.
    var step by remember { mutableStateOf(if (hasPin) "verify" else "menu") }
    var then by remember { mutableStateOf("") }
    when (step) {
        "verify" -> PinDialog(stringResource(Res.string.profiles_enter_pin, account.userName), check = { c.profiles.check(account.key, it) }, onDone = { step = "menu" }, onDismiss = onDismiss, tryAgainAt = c.profiles.tryAgainAt)
        "new" -> PinDialog(stringResource(Res.string.profiles_new_pin, account.userName), confirm = true, check = { true }, onDone = { pin ->
            scope.launch { c.profiles.setPin(account.key, pin); onChanged() }
        }, onDismiss = onDismiss)
        "menu" -> NitrateDialog(
            onDismissRequest = onDismiss,
            title = { Text(account.userName) },
            text = {
                Column {
                    Text(account.serverName, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { step = "new" }) { Text(if (hasPin) stringResource(Res.string.profiles_change_pin) else stringResource(Res.string.profiles_lock_pin)) }
                    if (hasPin) TextButton(onClick = { scope.launch { c.profiles.setPin(account.key, null); onChanged() } }) { Text(stringResource(Res.string.profiles_remove_pin)) }
                    TextButton(onClick = { then = "remove"; step = "confirm" }) { Text(stringResource(Res.string.profiles_remove_from_device), color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
        )
        "confirm" -> NitrateDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.profiles_remove_title, account.userName)) },
            text = { Text(stringResource(Res.string.profiles_remove_text)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        if (account.key == c.server.currentAccountKey) c.signOut() else c.forgetAccount(account.key)
                        onChanged()
                    }
                }) { Text(stringResource(Res.string.profiles_remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

/**
 * Asks for a 4–8 digit PIN. [check] says whether it's right (for unlocking); with [confirm],
 * it's a new PIN typed twice.
 */
@Composable
fun PinDialog(
    title: String, check: suspend (String) -> Boolean, onDone: (String) -> Unit, onDismiss: () -> Unit, confirm: Boolean = false,
    /** When the pad may be tried again after wrong tries (`ProfileStore.tryAgainAt`), to say how long to wait. */
    tryAgainAt: kotlinx.coroutines.flow.Flow<Long>? = null,
) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var again by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val badLength = stringResource(Res.string.profiles_pin_length)
    val mismatch = stringResource(Res.string.profiles_pin_mismatch)
    fun submit() {
        if (!ProfileStore.isValid(pin)) {
            error = badLength
            return
        }
        if (confirm) {
            val first = again
            when {
                first == null -> { again = pin; pin = ""; error = null }
                first == pin -> onDone(pin)
                else -> { again = null; pin = ""; error = mismatch }
            }
            return
        }
        scope.launch {
            if (check(pin)) onDone(pin) else {
                val wait = (tryAgainAt?.first() ?: 0L) - dev.nitrate.android.nowMs()
                error = if (wait > 0) dev.nitrate.core.family.PinTries.message(wait).string() else getString(Res.string.profiles_pin_incorrect)
                pin = ""
            }
        }
    }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (confirm && again != null) stringResource(Res.string.profiles_pin_again) else title) },
        text = {
            Column {
                OutlinedTextField(
                    pin,
                    { pin = it.filter(Char::isDigit).take(8); error = null },
                    singleLine = true,
                    label = { Text(stringResource(Res.string.profiles_pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.width(200.dp),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = ::submit) { Text(stringResource(Res.string.profiles_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
