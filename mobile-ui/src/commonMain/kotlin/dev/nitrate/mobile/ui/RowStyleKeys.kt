package dev.nitrate.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import dev.nitrate.core.rows.RowDisplay

/**
 * A keyboard's [ and ] on a row of a page: its previous or next look, there and then, as the TV's
 * Rewind and Fast-forward do on the focused row (`RowDisplay.stepped`). On a PC the row is the one
 * under the mouse ([hovered] on each row that can change); the window passes its keys to [key]
 * first. A library page's own [ ] (its view) is left alone when no row is under the mouse.
 */
object RowStyleKeys {
    private class Target(val display: () -> RowDisplay, val onDisplay: (RowDisplay) -> Unit)

    // Set and read on the UI thread only (pointer and key events).
    private var target: Target? = null

    /** [ or ] with a row under the mouse: that row's look stepped; true when it was taken. */
    fun key(event: KeyEvent): Boolean = key(event.key, down = event.type == KeyEventType.KeyDown)

    /** [key] by the key alone ([down]: pressed, not let go). */
    fun key(key: Key, down: Boolean): Boolean {
        val by = when (key) {
            Key.LeftBracket -> -1
            Key.RightBracket -> 1
            else -> return false
        }
        val t = target ?: return false
        if (down) t.onDisplay(t.display().stepped(by))
        return true
    }

    /** This row takes [ and ] while the mouse is over it (and not after it's gone from the page). */
    @Composable
    fun Modifier.hovered(display: RowDisplay, onDisplay: ((RowDisplay) -> Unit)?): Modifier {
        if (onDisplay == null) return this
        val now = rememberUpdatedState(display)
        val change = rememberUpdatedState(onDisplay)
        val me = androidx.compose.runtime.remember { Target({ now.value }, { change.value(it) }) }
        DisposableEffect(me) { onDispose { if (target === me) target = null } }
        return this.pointerInput(me) {
            awaitPointerEventScope {
                while (true) {
                    when (awaitPointerEvent().type) {
                        PointerEventType.Enter, PointerEventType.Move -> target = me
                        PointerEventType.Exit -> if (target === me) target = null
                    }
                }
            }
        }
    }
}
