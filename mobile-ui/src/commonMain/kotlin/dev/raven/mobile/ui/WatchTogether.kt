package dev.raven.mobile.ui

import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import dev.raven.android.words.string
import dev.raven.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.raven.android.AppContainer
import dev.raven.android.partners.SessionPlayback
import dev.raven.core.partners.SessionChoice
import dev.raven.core.partners.SessionNotice
import dev.raven.core.partners.SessionPrompt
import kotlinx.coroutines.launch
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.watch_together_invite_title
import dev.raven.mobile.ui.res.watch_together_join
import dev.raven.mobile.ui.res.watch_together_not_now
import dev.raven.mobile.ui.res.watch_together_ok
import dev.raven.mobile.ui.res.watch_together_session
import dev.raven.mobile.ui.res.watch_together_start_failed
import dev.raven.mobile.ui.res.watch_together_start_it_now
import dev.raven.mobile.ui.res.watch_together_start_now
import dev.raven.mobile.ui.res.watch_together_starting_in
import org.jetbrains.compose.resources.stringResource

/**
 * "Tommy started a Live Group Session · S1:E4 of The Bear": someone in a group started a Live Group
 * Session. Join (late: "Join at 12:30", "Start from the beginning") opens the player, which waits
 * for the countdown; Not now. Over the player too ([inPlayer]): it plays on meanwhile, and Join
 * closes it (its place kept) for the session's part.
 */
@Composable
fun SessionJoinPrompt(actions: AppActions, inPlayer: Boolean) {
    val container = actions.container
    val asking by container.groupSessions.asking.collectAsState()
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    val s = asking ?: return
    val prompt = SessionPrompt.of(s, container.groupSessions.serverNow(), LocalDisplayPrefs.current.easyMode, onMyOwn = container.groupSessions.offersOwnWay) ?: return
    SessionJoinDialog(prompt, problem, onDismiss = { container.groupSessions.dismiss() }) { c ->
        scope.launch { problem = container.groupSessions.choose(s, c) }
    }
}

/** The join prompt: who started it and what, then Join, the beginning for a late joiner, Not now. */
@Composable
fun SessionJoinDialog(prompt: SessionPrompt, problem: String? = null, onDismiss: () -> Unit, onChoose: (SessionChoice) -> Unit) {
    RavenDialog(
        onDismissRequest = onDismiss,
        title = { Text(prompt.title.text()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(prompt.text.text())
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        // Each choice its own button: side by side when they fit, else stacked (RavenDialog).
        confirmButton = { prompt.choices.reversed().forEach { c -> TextButton(onClick = { onChoose(c) }) { Text(c.label.text()) } } },
    )
}

/**
 * A part the group watched live has ended here: what it goes on with, chosen by whoever is first for
 * everyone in the session, over the ended player. With no choice in time (or put away), the player closes.
 */
@Composable
fun ContinuePrompt(actions: AppActions) {
    val sessions = actions.container.groupSessions
    val choosing by sessions.choosing.collectAsState()
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    val c = choosing ?: run { problem = null; return }
    ContinueDialog(actions, c, problem, onEnd = { sessions.endForMe() }) { o -> scope.launch { problem = sessions.continueWith(o) } }
}

/** Something a session can play: its cover, and its name and [part] under it. */
@Composable
internal fun SessionCover(url: String?, name: String, part: String?, onClick: () -> Unit) {
    Column(Modifier.width(104.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.width(104.dp).height(156.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant)) {
            GroupCover(url, "") // The name is under it.
        }
        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        part?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
    }
}

/** The group's titles by their covers, each with its next part, and how long there is to choose. */
@Composable
fun ContinueDialog(actions: AppActions, choosing: dev.raven.core.partners.SessionChoosing, problem: String? = null, onEnd: () -> Unit, onChoose: (dev.raven.core.partners.SessionOption) -> Unit) {
    val container = actions.container
    val ids = choosing.options.map { it.titleId }
    val covers by androidx.compose.runtime.produceState(emptyMap<String, dev.raven.core.model.MediaItem>(), ids) { value = dev.raven.android.partners.groupCovers(container.server, ids) }
    val left by androidx.compose.runtime.produceState(choosing.untilMs - container.groupSessions.serverNow(), choosing.untilMs) {
        while (value > 0) { kotlinx.coroutines.delay(1_000); value = choosing.untilMs - container.groupSessions.serverNow() }
    }
    val groups = container.partners.collectAsState().value?.groups.orEmpty()
    RavenDialog(
        onDismissRequest = onEnd,
        title = { Text(dev.raven.core.words.words("partners_continue_title").text()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(dev.raven.core.words.words("partners_continue_text", dev.raven.core.partners.SessionSync.clock(left)).text())
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(choosing.options, key = { it.runId }) { o ->
                        val name = groups.firstOrNull { it.id == o.runId }?.let { groupTitleName(it) } ?: o.title
                        SessionCover(covers[o.titleId]?.let { container.server.imageUrl(it, dev.raven.core.model.ImageKind.PRIMARY, 320) }, name, o.part?.text()) { onChoose(o) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onEnd) { Text(dev.raven.core.words.words("partners_continue_end").text()) } },
    )
}

/**
 * This player's part in the device's Live Group Session, while it plays the session's part:
 * held at the start until the countdown ends, reporting where it is, the others' pauses and jumps
 * offered as notices. Null outside a session. Leaving the player (or moving on) leaves the session.
 */
@Composable
fun rememberSessionPlayback(
    container: AppContainer,
    itemId: String?,
    enabled: Boolean,
    position: () -> Long,
    paused: () -> Boolean,
    play: () -> Unit,
    pause: () -> Unit,
    seekTo: (Long) -> Unit,
): SessionPlayback? {
    if (!enabled || itemId == null) return null
    val current by container.groupSessions.current.collectAsState()
    val inIt = current?.itemId == itemId
    val scope = rememberCoroutineScope()
    val playback = remember(itemId, inIt, current?.program) {
        if (!inIt) null else SessionPlayback(container.groupSessions, scope, itemId, { dev.raven.android.nowMs() }, position, paused, play, pause, seekTo)
    }
    DisposableEffect(playback) {
        playback?.begin()
        onDispose { playback?.close() }
    }
    return playback
}

/**
 * The session over the video: the countdown in the middle ("Starting together in 3", or while it
 * gathers "Waiting for Suzy to join" with the starter's Start now), and the others' news at the
 * top ("Sam paused · Pause too", "12 s behind Sam · Catch up") with its action as a button. Who is
 * in it and what they react with are above the timeline ([scene]), with the controls ([controlsUp]).
 */
@Composable
fun SessionOverlay(
    playback: SessionPlayback?,
    container: AppContainer,
    modifier: Modifier = Modifier,
    scene: dev.raven.showviews.SessionScene? = null,
    controlsUp: () -> Boolean = { false },
) {
    val p = playback ?: return
    val notice by p.notice.collectAsState()
    val countdown by p.countdown.collectAsState()
    val waiting by p.waiting.collectAsState()
    val session by p.session.collectAsState()
    val groups by container.partners.collectAsState()
    androidx.compose.foundation.layout.Box(modifier) {
        scene?.let { SessionScenePeople(it, session?.id.orEmpty(), container, controlsUp) }
        SessionCountdown(
            countdown,
            if (waiting) session?.let { s -> SessionPrompt.waiting(s, groups?.wholeGroup(s.groupId)) }?.text() else null,
            onStartNow = if (waiting && session?.startedByMe == true) p::startNow else null,
            modifier = Modifier.align(Alignment.Center),
        )
        SessionNoticeCard(notice, onAct = { p.act() }, onDismiss = { p.dismiss() }, modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp, start = 16.dp, end = 16.dp))
    }
}

/** Who is in the session, above the timeline, and the reactions that fill the screen. */
@Composable
fun androidx.compose.foundation.layout.BoxScope.SessionScenePeople(scene: dev.raven.showviews.SessionScene, sessionId: String, container: AppContainer, controlsUp: () -> Boolean) {
    val moves = dev.raven.core.discover.Discover.moves(LocalDisplayPrefs.current)
    dev.raven.showviews.SessionBursts(scene, moves, Modifier.matchParentSize())
    dev.raven.showviews.SessionPeople(
        scene, controlsUp, { container.server.userImageUrl(it.id, sessionId) },
        dev.raven.showviews.SessionPeopleStyle(MaterialTheme.typography.labelMedium.copy(color = Color.White), 38.dp, 26f),
        Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 16.dp, bottom = 104.dp), moves,
    )
}

/** "Starting together in 3", or "Waiting for Suzy to join" (with Start now for whoever started it). */
@Composable
fun SessionCountdown(seconds: Int?, waiting: String?, onStartNow: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    if (seconds == null && waiting == null) return
    Column(
        modifier.widthIn(max = 420.dp).clip(MaterialTheme.shapes.large).background(scrim(0.9f)).padding(horizontal = 28.dp, vertical = 20.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(Res.string.watch_together_session), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.8f))
        if (seconds != null) {
            Text(stringResource(Res.string.watch_together_starting_in), style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text("$seconds", fontSize = 64.sp, fontWeight = FontWeight.Bold, color = Color.White)
        } else {
            Text(waiting!!, style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center)
            onStartNow?.let { TextButton(onClick = it) { Text(stringResource(Res.string.watch_together_start_now)) } }
        }
    }
}

/** What the others did, with its one action ("Pause too", "Jump too", "Catch up"); never done by itself. */
@Composable
fun SessionNoticeCard(notice: SessionNotice?, onAct: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val n = notice ?: return
    Row(
        modifier.clip(MaterialTheme.shapes.large).background(scrim(0.9f)).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(n.text.text(), style = MaterialTheme.typography.bodyMedium, color = Color.White, modifier = Modifier.padding(vertical = 10.dp))
        n.action?.let { a -> TextButton(onClick = onAct) { Text(a.text()) } }
        TextButton(onClick = onDismiss) { Text(if (n.action == null) stringResource(Res.string.watch_together_ok) else stringResource(Res.string.watch_together_not_now), color = Color.White.copy(alpha = 0.8f)) }
    }
}

/**
 * A watch-together invite from an older Raven app (checked every two minutes while the app is open, and as it comes back into view),
 * kept for compatibility: Join puts this device in that session (a Live Group Session's, else the
 * older app's SyncPlay group), Not now turns it down. Raven's own Live Group Session sends no
 * invites: the group's apps are told at once ([SessionJoinPrompt]).
 */
@Composable
fun WatchInvitePrompt(actions: AppActions) {
    val container = actions.container
    val companion by container.companion.collectAsState()
    val shown by container.appShown.collectAsState()
    androidx.compose.runtime.LaunchedEffect(companion, shown) {
        while (true) {
            container.refreshInvites()
            kotlinx.coroutines.delay(dev.raven.core.partners.WatchInvite.CHECK_MS)
        }
    }
    val invites by container.watchInvites.collectAsState()
    val scope = rememberCoroutineScope()
    val invite = invites.firstOrNull() ?: return
    RavenDialog(
        onDismissRequest = { scope.launch { container.dismissInvite(invite) } },
        title = { Text(stringResource(Res.string.watch_together_invite_title)) },
        text = { Text(invite.text.text()) },
        confirmButton = { TextButton(onClick = { scope.launch { runCatching { container.joinInvite(invite) } } }) { Text(stringResource(Res.string.watch_together_join)) } },
        dismissButton = { TextButton(onClick = { scope.launch { container.dismissInvite(invite) } }) { Text(stringResource(Res.string.watch_together_not_now)) } },
    )
}

/**
 * Asks to watch together on the phone: someone's ask ("Grandma would like to watch together ·
 * S1:E4 of The Bear · now", Start it / Not now), the reminder when a later one this user took is due,
 * what the user's own asks came to (said in passing), and starting one here as host (the session,
 * then its part plays through the guards). Questions wait while the player is open.
 */
@Composable
fun WatchAskPrompt(actions: AppActions, inPlayer: Boolean) {
    val container = actions.container
    val asks = container.groupAsks
    val asking by asks.asking.collectAsState()
    val due by asks.due.collectAsState()
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    val platform = dev.raven.mobile.platform.rememberPlatformActions()
    LaunchedEffect(asks) { asks.toAsker.collect { platform.toast(it.string()) } }
    LaunchedEffect(asks) {
        asks.starts.collect { a ->
            val (item, error) = container.startAsked(a)
            if (item != null) actions.play(item, false) else problem = error
        }
    }
    problem?.takeIf { asking == null && due == null }?.let { p ->
        RavenDialog(
            onDismissRequest = { problem = null },
            title = { Text(stringResource(Res.string.watch_together_start_failed)) },
            text = { Text(p) },
            confirmButton = { TextButton(onClick = { problem = null }) { Text(stringResource(Res.string.watch_together_ok)) } },
        )
    }
    if (inPlayer) return
    due?.let { a ->
        val (title, text) = dev.raven.core.partners.AskPrompt.due(a)
        RavenDialog(
            onDismissRequest = { asks.startDue(false) },
            title = { Text(title.text()) },
            text = { Text(text.text()) },
            confirmButton = { TextButton(onClick = { asks.startDue(true) }) { Text(stringResource(Res.string.watch_together_start_it_now)) } },
            dismissButton = { TextButton(onClick = { asks.startDue(false) }) { Text(stringResource(Res.string.watch_together_not_now)) } },
        )
        return
    }
    val a = asking ?: return
    WatchAskDialog(a, problem, onStart = { scope.launch { problem = asks.take(a) } }, onNotNow = { asks.decline(a) })
}

/** Someone's ask to watch together: who, what and when, then "Start it" (this user hosts it) or Not now. */
@Composable
fun WatchAskDialog(ask: dev.raven.core.partners.WatchAsk, problem: String? = null, onStart: () -> Unit, onNotNow: () -> Unit) {
    val clock = { ms: Long -> dev.raven.mobile.platform.formatTime(ms) }
    val (title, text) = dev.raven.core.partners.AskPrompt.question(ask, clock)
    RavenDialog(
        onDismissRequest = onNotNow,
        title = { Text(title.text()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text.text())
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onStart) { Text(dev.raven.core.partners.AskPrompt.startLabel(ask, clock).text()) } },
        dismissButton = { TextButton(onClick = onNotNow) { Text(stringResource(Res.string.watch_together_not_now)) } },
    )
}
