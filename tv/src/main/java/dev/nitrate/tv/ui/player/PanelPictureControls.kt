package dev.nitrate.tv.ui.player

import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import dev.nitrate.tv.plugins.core.PanelPictureFocus
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.tv.R

/**
 * Left (from the first button in a row) and down out of the small picture's controls; [prompt]: a
 * button of the picture's own (Skip, Play now) is below, and gets Down first.
 */
@Composable
internal fun Modifier.leavingPicture(ways: PanelPictureFocus, panel: FocusRequester, prompt: Boolean = false): Modifier {
    val focus = LocalFocusManager.current
    fun go(to: FocusRequester) = runCatching { to.requestFocus() }.getOrDefault(false)
    return onKeyEvent { e ->
        if (e.key != Key.DirectionLeft && e.key != Key.DirectionDown) return@onKeyEvent false
        if (e.type == KeyEventType.KeyDown) {
            if (e.key == Key.DirectionLeft) focus.moveFocus(FocusDirection.Left) || go(ways.beside) || go(panel)
            else (prompt && focus.moveFocus(FocusDirection.Down)) || go(ways.below) || go(panel)
        }
        true
    }
}

/**
 * The small picture's own controls while a panel (writing) has the screen: back, play or pause and
 * forward, over the picture with a white edge while focus is on it, and nothing the rest of the
 * time. Coming to the picture lands on play or pause.
 */
@Composable
internal fun PanelPictureControls(playing: () -> Boolean, onPlayPause: () -> Unit, onSeek: (Long) -> Unit, focus: FocusRequester, leaving: Modifier, modifier: Modifier = Modifier) {
    var on by remember { mutableStateOf(false) }
    val back = stringResource(R.string.player_panel_back, SEEK_BACK_MS / 1000)
    val forward = stringResource(R.string.player_panel_forward, SEEK_FORWARD_MS / 1000)
    Box(
        modifier
            .then(leaving)
            .onFocusChanged { on = it.hasFocus }
            .focusProperties { onEnter = { focus.requestFocus() } }
            .focusGroup(),
        contentAlignment = Alignment.Center,
    ) {
        if (on) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).border(3.dp, Color.White))
        Row(Modifier.alpha(if (on) 1f else 0f), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onSeek(-SEEK_BACK_MS) }, modifier = Modifier.size(44.dp).semantics { contentDescription = back }) {
                Text(stringResource(R.string.player_panel_back_short, SEEK_BACK_MS / 1000), style = MaterialTheme.typography.labelMedium)
            }
            val now = playing()
            val spoken = stringResource(if (now) R.string.player_controls_pause else R.string.player_controls_play)
            IconButton(onClick = onPlayPause, modifier = Modifier.size(52.dp).focusRequester(focus).semantics { contentDescription = spoken }) {
                if (now) PauseSymbol() else Icon(Icons.Filled.PlayArrow, contentDescription = null)
            }
            IconButton(onClick = { onSeek(SEEK_FORWARD_MS) }, modifier = Modifier.size(44.dp).semantics { contentDescription = forward }) {
                Text(stringResource(R.string.player_panel_forward_short, SEEK_FORWARD_MS / 1000), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
