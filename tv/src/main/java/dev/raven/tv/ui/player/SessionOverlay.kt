package dev.raven.tv.ui.player

import dev.raven.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.android.partners.SessionPlayback
import dev.raven.core.partners.SessionNotice
import dev.raven.tv.R

/**
 * This player's part in the device's Live Group Session, while it plays the session's part:
 * held at the start until the countdown ends, reporting where it is, the others' pauses and jumps
 * offered as notices (null outside a session, in "Watch from here" and test plays). Leaving the player
 * (or moving on to another item) leaves the session.
 */
@Composable
internal fun rememberSessionPlayback(container: AppContainer?, itemId: String?, player: Player, enabled: Boolean, seekTo: (Long) -> Unit = { player.seekTo(it) }): SessionPlayback? {
    if (container == null || !enabled || itemId == null) return null
    val current by container.groupSessions.current.collectAsState()
    val inIt = current?.itemId == itemId
    val scope = rememberCoroutineScope()
    val playback = remember(itemId, inIt, current?.program) {
        if (!inIt) null else SessionPlayback(
            container.groupSessions, scope, itemId, System::currentTimeMillis,
            position = { player.currentPosition }, paused = { !player.playWhenReady },
            play = { player.play() }, pause = { player.pause() }, seekTo = seekTo,
        )
    }
    DisposableEffect(playback) {
        playback?.begin()
        onDispose { playback?.close() }
    }
    return playback
}

/**
 * Who is in the session and what they react with (`:show-views`), above the controls' title whether
 * or not they're up, clear of the subtitles and the action corner. Never focusable.
 */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.SessionScenePeople(scene: dev.raven.showviews.SessionScene, sessionId: String, server: dev.raven.core.MediaServer, controlsUp: () -> Boolean) {
    val moves = dev.raven.core.discover.Discover.moves(dev.raven.tv.ui.components.LocalDisplayPrefs.current)
    dev.raven.showviews.SessionBursts(scene, moves, Modifier.matchParentSize())
    dev.raven.showviews.SessionPeople(
        scene, controlsUp, { server.userImageUrl(it.id, sessionId) },
        dev.raven.showviews.SessionPeopleStyle(MaterialTheme.typography.labelMedium.copy(color = Color.White), 44.dp, 30f),
        Modifier.align(Alignment.BottomStart).padding(start = 48.dp, end = 48.dp, bottom = CONTROLS_HEIGHT), moves,
    )
}

/**
 * The countdown before a Live Group Session starts ("Starting together in 3"), or while it gathers
 * "Waiting for Suzy to join" (the starter's Start now is a button in the controls). Never focusable.
 */
@Composable
fun SessionCountdown(seconds: Int?, waiting: String?, starter: Boolean, modifier: Modifier = Modifier) {
    if (seconds == null && waiting == null) return
    Column(
        modifier.widthIn(max = 760.dp).clip(androidx.tv.material3.MaterialTheme.shapes.large).background(androidx.tv.material3.MaterialTheme.colorScheme.background.copy(alpha = 0.9f)).padding(horizontal = 48.dp, vertical = 28.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.session_overlay_title), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.8f))
        if (seconds != null) {
            Text(stringResource(R.string.session_overlay_starting), style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text("$seconds", fontSize = 96.sp, fontWeight = FontWeight.Bold, color = Color.White)
        } else {
            Text(waiting!!, style = MaterialTheme.typography.headlineSmall, color = Color.White, textAlign = TextAlign.Center)
            if (starter) Text(
                stringResource(R.string.session_overlay_start_now_hint),
                style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * What the others in the session did ("Sam paused", "12 s behind Sam"), over the video, top
 * right. It never takes focus: its action ("Pause too", "Catch up") is a button in the controls,
 * which OK brings up; [controlsUp] says so in the note.
 */
@Composable
fun SessionNoticeBanner(notice: SessionNotice?, controlsUp: Boolean, modifier: Modifier = Modifier) {
    val n = notice ?: return
    Column(
        modifier.clip(androidx.tv.material3.MaterialTheme.shapes.large).background(androidx.tv.material3.MaterialTheme.colorScheme.background.copy(alpha = 0.9f)).padding(horizontal = 24.dp, vertical = 14.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(n.text.text(), style = MaterialTheme.typography.titleMedium, color = Color.White)
        n.action?.let { a ->
            Text(
                if (controlsUp) stringResource(R.string.session_overlay_action_controls_up, a.text()) else stringResource(R.string.session_overlay_action_press_ok, a.text()),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** The key of the notice's button in the controls (its place is kept as the label changes). */
internal const val SESSION_KEY = "session"
