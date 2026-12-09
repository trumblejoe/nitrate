package dev.nitrate.tv.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.Text
import dev.nitrate.core.model.MediaSegment
import dev.nitrate.core.model.SegmentKind
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/** The words on the skip button for a segment (a string resource), or null for kinds the TV doesn't offer to skip. */
fun skipLabel(segment: MediaSegment): Int? = when (segment.kind) {
    SegmentKind.INTRO -> R.string.skip_segment_intro
    SegmentKind.RECAP -> R.string.skip_segment_recap
    else -> null
}

/**
 * "Skip intro" / "Skip recap" over the video. It takes focus when it appears with nothing else in
 * use ([takeFocus]), so one press of OK skips; otherwise it's reachable like the other buttons.
 */
@Composable
fun SkipSegmentButton(segment: MediaSegment, takeFocus: Boolean, onSkip: () -> Unit, onFocus: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(skipLabel(segment) ?: return)
    val focus = rememberPromptFocus(segment, takeFocus)
    Button(onClick = onSkip, modifier = modifier.then(focus.modifier).onFocusChanged { onFocus(it.isFocused) }) { Text(label) }
}
