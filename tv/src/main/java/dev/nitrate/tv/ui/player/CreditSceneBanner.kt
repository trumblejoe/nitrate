package dev.nitrate.tv.ui.player

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.core.playback.CreditSkipper
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * A scene during or after the credits: "Skipped the credits" with "Watch credits" (undo), the
 * scene offered with "Skip to it", or a heads-up to stay. The button takes focus so one press of
 * OK acts; it goes away by itself after a while (or with Back).
 */
@Composable
fun CreditSceneBanner(action: CreditSkipper.Action, onAct: (CreditSkipper.Action) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier, takeFocus: Boolean = true, /** Over the small picture: only its button. */ small: Boolean = false) {
    val button = when (action) {
        is CreditSkipper.Action.Skip -> stringResource(R.string.credit_scene_banner_watch_credits)
        is CreditSkipper.Action.Offer -> stringResource(R.string.credit_scene_banner_skip_to_it)
        is CreditSkipper.Action.HeadsUp -> null
    }
    val focus = rememberPromptFocus(action, button != null && takeFocus)
    LaunchedEffect(action) {
        delay(if (button == null) 6_000 else 10_000)
        onDone()
    }
    if (small) {
        if (button != null) Button(onClick = { onAct(action); onDone() }) { Text(button) }
        return
    }
    Row(
        modifier.clip(androidx.tv.material3.MaterialTheme.shapes.large).background(androidx.tv.material3.MaterialTheme.colorScheme.background.copy(alpha = 0.9f)).padding(start = 24.dp, end = if (button != null) 10.dp else 24.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(CreditSkipper.message(action).text(), style = MaterialTheme.typography.titleMedium, color = Color.White)
        if (button != null) {
            Spacer(Modifier.width(18.dp))
            Button(onClick = { onAct(action); onDone() }, modifier = focus.modifier) { Text(button) }
        }
    }
}

/** Dual subtitles: the second subtitle's current line, at the top of the picture. */
@Composable
fun SecondSubtitleLine(session: dev.nitrate.android.playback.PlaybackSession, scale: Float, modifier: Modifier = Modifier) {
    val second by session.secondSubtitle.collectAsState()
    val s = second ?: return
    // Drawn by libass with the main subtitles, which keeps the two apart.
    val ass by session.assTrack.collectAsState()
    if (ass?.second == s.index) return
    // Below the main subtitles while one of them sits at the top.
    val topShare by session.mainTopShare.collectAsState()
    val below = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * topShare).dp
    val line by androidx.compose.runtime.produceState<String?>(null, s) {
        while (true) {
            value = dev.nitrate.core.playback.SecondSubtitles.at(s.cues, session.player.currentPosition)
            delay(100)
        }
    }
    line?.let {
        Text(
            it, color = Color.White, style = MaterialTheme.typography.headlineSmall.copy(fontSize = MaterialTheme.typography.headlineSmall.fontSize * scale),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = modifier.padding(top = below).clip(androidx.tv.material3.MaterialTheme.shapes.small).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}
