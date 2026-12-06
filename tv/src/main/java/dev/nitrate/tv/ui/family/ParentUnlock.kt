package dev.nitrate.tv.ui.family

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.family.FamilyLock
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.profiles.PinPad

/**
 * A locked title asking for the parent PIN (`FamilyLock.mayPlay`): the PIN pad headed with its
 * rating, then "Just this title" or "Everything for 2 hours". Back at either step leaves it locked.
 * Place once, near the root: every play path and the player ask through it.
 */
@Composable
fun ParentUnlockHost(family: FamilyLock, remote: dev.nitrate.android.remote.RemoteControlHub? = null, deviceId: String? = null) {
    val ask by family.asking.collectAsState()
    val current = ask ?: return
    var pinOk by remember(current) { mutableStateOf(false) }
    // A phone's remote says it's waiting for the PIN here (sent from a phone, say): its rating, never its name.
    val prompt = remember(current) { deviceId?.let { dev.nitrate.core.remote.RemotePrompt.lockedOnTv("locked-${current.item.id}-${dev.nitrate.android.nowMs()}", it, current.label) } }
    dev.nitrate.tv.ui.player.AskPhones(remote, prompt) {}
    if (!pinOk) {
        PinPad(
            title = stringResource(R.string.parent_unlock_pin_title, current.label),
            check = family::checkParent,
            onDone = { pinOk = true },
            onDismiss = { family.answer(current, null) },
            tryAgainAt = family.tryAgainAt,
        )
    } else {
        UnlockChoice(onChoose = { family.answer(current, it) })
    }
}

/** After the PIN: how long it's unlocked. */
@Composable
fun UnlockChoice(onChoose: (FamilyLock.Unlock?) -> Unit) {
    val first = remember { FocusRequester() }
    TvDialog({ onChoose(null) }) {
        Text(stringResource(R.string.parent_unlock_title), style = MaterialTheme.typography.headlineSmall)
        ListItem(selected = false, onClick = { onChoose(FamilyLock.Unlock.TITLE) }, headlineContent = { Text(stringResource(R.string.parent_unlock_title_only)) },
            supportingContent = { Text(stringResource(R.string.parent_unlock_title_only_detail)) }, modifier = Modifier.focusRequester(first))
        ListItem(selected = false, onClick = { onChoose(FamilyLock.Unlock.EVERYTHING) }, headlineContent = { Text(stringResource(R.string.parent_unlock_everything)) },
            supportingContent = { Text(stringResource(R.string.parent_unlock_everything_detail)) })
    }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
}

/**
 * The player's own check: shows nothing (a black screen behind the PIN pad) until [itemId] may play
 * here, then [content]; Back on the PIN pad calls [onRefused]. Queues, Up Next, another app's Play on,
 * SyncPlay and recaps all reach the player, so none can slip past.
 */
@Composable
fun UnlockedOnly(
    family: FamilyLock, itemId: String, load: suspend (String) -> dev.nitrate.core.model.MediaItem?, onRefused: () -> Unit,
    /** False for test plays and sound checks, which are Settings' own tools. */
    check: Boolean = true,
    /** Pages (not the player): shown at once while the lock is off, rather than after asking. */
    quick: Boolean = false,
    /** The player's whole check (`AppContainer.mayPlayId`: the lock, then a child's time); else the lock alone. */
    allow: (suspend (String) -> Boolean)? = null,
    content: @Composable () -> Unit,
) {
    var allowed by remember(itemId, check) { mutableStateOf(if (!check || (quick && !family.on.value)) true else null) }
    LaunchedEffect(itemId, check) { if (check && allowed != true) allowed = allow?.invoke(itemId) ?: family.mayPlayId(itemId, load) }
    when (allowed) {
        true -> content()
        false -> LaunchedEffect(Unit) { onRefused() }
        null -> Box(Modifier.fillMaxSize().background(Color.Black))
    }
}

/**
 * On a child's profile, what would leave it (switching user or display profile, signing out) asks for
 * the parent PIN first; Back calls [onRefused]. On a grown-up's profile, [content] at once.
 */
@Composable
fun ParentOnlyOnChild(container: dev.nitrate.android.AppContainer, onRefused: () -> Unit, content: @Composable () -> Unit) {
    var ok by remember { mutableStateOf(container.childTime.state.value == null) }
    var asked by remember { mutableStateOf(ok) }
    LaunchedEffect(Unit) { if (!ok) { ok = !container.childTime.childActive(); asked = true } }
    when {
        ok -> content()
        asked -> PinPad(stringResource(R.string.parent_unlock_pin), check = container.family::checkParent, onDone = { ok = true }, onDismiss = onRefused, tryAgainAt = container.family.tryAgainAt)
    }
}
