package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.partners.GroupWatchSession
import dev.nitrate.core.partners.SessionStatus
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.remote_session_choose
import dev.nitrate.mobile.ui.res.remote_session_group
import dev.nitrate.mobile.ui.res.remote_session_end_for_everyone
import dev.nitrate.mobile.ui.res.remote_session_end_it
import dev.nitrate.mobile.ui.res.remote_session_end_question
import dev.nitrate.mobile.ui.res.remote_session_failed
import dev.nitrate.mobile.ui.res.remote_session_keep_going
import dev.nitrate.mobile.ui.res.remote_session_start
import dev.nitrate.mobile.ui.res.remote_session_start_now
import dev.nitrate.mobile.ui.res.remote_session_title
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** How often the remote looks at the Group Watch Session again. */
private const val SESSION_LOOK_MS = 3_000L

/**
 * The remote's Group Watch Session card, for a TV running Nitrate (with the Companion's sessions and
 * a watch group): start one hosted on the TV before anything plays (who, then what, chosen on
 * this phone), and while it gathers or plays, who's in and who it waits for, Start now and End
 * for everyone (its starter: this account, whichever device).
 */
@Composable
fun RemoteSessionCard(actions: AppActions, sessionId: String, deviceName: String) {
    val container = actions.container
    if (!container.sessionsAvailable()) return
    val info by container.partners.collectAsState()
    val groups = info?.groups.orEmpty()
    if (groups.isEmpty()) return
    var tick by remember { mutableIntStateOf(0) }
    val live by produceState<GroupWatchSession?>(null, tick) {
        while (true) {
            value = runCatching { container.server.watchSessions() }.getOrNull()?.firstOrNull { it.live && it.joined }
            delay(SESSION_LOOK_MS)
        }
    }
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    var ending by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun act(block: suspend () -> Unit) = scope.launch {
        problem = runCatching { block() }.exceptionOrNull()?.let { it.said() ?: getString(Res.string.remote_session_failed) }
        tick++
    }

    Column(
        Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.08f)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(Res.string.remote_session_title), style = MaterialTheme.typography.labelLarge, color = accentColor())
        val s = live
        if (s == null) {
            if (!picking) {
                Button(onClick = { picking = true }) { Text(stringResource(Res.string.remote_session_start)) }
            } else {
                Text(stringResource(Res.string.remote_session_choose), fontWeight = FontWeight.SemiBold)
                groups.forEach { g ->
                    val names = g.label.text()
                    OutlinedButton(onClick = {
                        picking = false
                        ChooseForTv.start(sessionId, deviceName, g.id, names)
                        actions.nav.popBackStack()
                    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.remote_session_group, names, g.seriesName)) }
                }
                TextButton(onClick = { picking = false }) { Text(stringResource(Res.string.cancel)) }
            }
        } else {
            val group = groups.firstOrNull { it.id == s.groupId }
            Text(s.what.text(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(SessionStatus.line(s, group).text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (ending) {
                Text(stringResource(Res.string.remote_session_end_question), fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { ending = false; act { container.server.endWatchSession(s.id) } }) { Text(stringResource(Res.string.remote_session_end_it)) }
                    TextButton(onClick = { ending = false }) { Text(stringResource(Res.string.remote_session_keep_going)) }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (SessionStatus.canStartNow(s)) Button(onClick = { act { container.server.startWatchSessionNow(s.id) } }) { Text(stringResource(Res.string.remote_session_start_now)) }
                    if (SessionStatus.canEnd(s)) OutlinedButton(onClick = { ending = true }) { Text(stringResource(Res.string.remote_session_end_for_everyone)) }
                }
            }
        }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}
