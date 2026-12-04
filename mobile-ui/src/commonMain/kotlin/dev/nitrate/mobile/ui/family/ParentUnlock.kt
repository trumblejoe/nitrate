package dev.nitrate.mobile.ui.family

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.nitrate.android.family.FamilyLock
import dev.nitrate.core.model.MediaItem
import dev.nitrate.mobile.ui.NitrateDialog
import dev.nitrate.mobile.ui.PinDialog

/**
 * A locked title asking for the parent PIN (`FamilyLock.mayPlay`): the PIN headed with its rating,
 * then "Just this title" or "Everything for 2 hours"; Cancel leaves it locked. Place once, near the
 * root. Leaving the app (the screen off) locks everything again.
 */
@Composable
fun ParentUnlockHost(family: FamilyLock) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { family.relock() }
    val ask by family.asking.collectAsState()
    val current = ask ?: return
    var pinOk by remember(current) { mutableStateOf(false) }
    if (!pinOk) {
        PinDialog(
            title = "${current.label}. Parent PIN",
            check = family::checkParent,
            onDone = { pinOk = true },
            onDismiss = { family.answer(current, null) },
            tryAgainAt = family.tryAgainAt,
        )
    } else {
        NitrateDialog(
            onDismissRequest = { family.answer(current, null) },
            title = { Text("Unlock") },
            text = { Text("Either locks again when this device sleeps.") },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { family.answer(current, FamilyLock.Unlock.TITLE) }) { Text("Just this title") }
                    TextButton(onClick = { family.answer(current, FamilyLock.Unlock.EVERYTHING) }) { Text("Everything for 2 hours") }
                }
            },
            dismissButton = { TextButton(onClick = { family.answer(current, null) }) { Text("Cancel") } },
        )
    }
}

/**
 * The player's own check: black until [itemId] may play here, then [content]; Cancel on the PIN
 * calls [onRefused]. Queues, Up Next, another app's Play on, SyncPlay and downloads all reach the
 * player, so none can slip past. [check] is false for Settings' own test plays.
 */
@Composable
fun UnlockedOnly(family: FamilyLock, itemId: String, load: suspend (String) -> MediaItem?, onRefused: () -> Unit, check: Boolean = true, quick: Boolean = false, allow: (suspend (String) -> Boolean)? = null, content: @Composable () -> Unit) {
    var allowed by remember(itemId, check) { mutableStateOf(if (!check || (quick && !family.on.value)) true else null) }
    LaunchedEffect(itemId, check) { if (check && allowed != true) allowed = allow?.invoke(itemId) ?: family.mayPlayId(itemId, load) }
    when (allowed) {
        true -> content()
        false -> LaunchedEffect(Unit) { onRefused() }
        null -> Box(Modifier.fillMaxSize().background(Color.Black))
    }
}

/**
 * On a child's profile, what would leave it (switching account or display profile, signing out) asks
 * for the parent PIN first; Cancel calls [onRefused]. On a grown-up's profile, [content] at once.
 */
@Composable
fun ParentOnlyOnChild(container: dev.nitrate.android.AppContainer, onRefused: () -> Unit, content: @Composable () -> Unit) {
    var ok by remember { mutableStateOf(container.childTime.state.value == null) }
    var asked by remember { mutableStateOf(ok) }
    LaunchedEffect(Unit) { if (!ok) { ok = !container.childTime.childActive(); asked = true } }
    when {
        ok -> content()
        asked -> PinDialog("Parent PIN", check = container.family::checkParent, onDone = { ok = true }, onDismiss = onRefused, tryAgainAt = container.family.tryAgainAt)
    }
}
