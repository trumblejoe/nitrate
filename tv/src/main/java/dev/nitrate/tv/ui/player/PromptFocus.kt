package dev.nitrate.tv.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay

/** One button of a prompt in the action corner: whether it has focus now, and whether it ever had it. */
@Stable
internal class PromptFocus {
    val requester = FocusRequester()
    var held by mutableStateOf(false)
        private set
    var ever = false
        private set

    /** On the button. */
    val modifier: Modifier = Modifier.focusRequester(requester).onFocusChanged {
        held = it.isFocused
        if (it.isFocused) ever = true
    }

    /** Whether it took is read from [ever] and [held], never from the asking. */
    fun ask() { runCatching { requester.requestFocus() } }
}

/**
 * A prompt's button in the action corner (Up Next, Skip intro/recap/credits, a scene in the
 * credits, Lower the quality) taking focus as it appears ([take], once per [key]), and keeping it:
 * asked over the first frames until it has it (it slides in, so the first ask can come before it's
 * placed), never again once it has had it (the user may have moved on); and asked again when
 * [layout] changes while it had it, since the prompt is drawn anew (Up Next turning compact as the
 * controls come up, and back), which would otherwise leave focus nowhere and the controls taking it.
 */
@Composable
internal fun rememberPromptFocus(key: Any?, take: Boolean, layout: Any? = Unit): PromptFocus {
    val f = remember { PromptFocus() }
    LaunchedEffect(key, take) {
        if (!take) return@LaunchedEffect
        for (wait in longArrayOf(0, 16, 50, 100, 200, 400)) {
            if (wait > 0) delay(wait)
            if (f.ever) return@LaunchedEffect
            f.ask()
        }
    }
    // Read as the layout changes, before the old one goes: did it have focus then?
    val heldAtChange = remember(layout) { f.held }
    LaunchedEffect(layout) {
        if (!heldAtChange) return@LaunchedEffect
        for (wait in longArrayOf(16, 50, 100)) {
            delay(wait)
            if (f.held) return@LaunchedEffect
            f.ask()
        }
    }
    return f
}
