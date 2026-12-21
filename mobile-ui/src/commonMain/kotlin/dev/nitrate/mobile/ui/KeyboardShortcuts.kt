package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nitrate.mobile.ui.res.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A keyboard on the pages (the PC; `docs/features/windows.md` "Keys"). The window hands over the
 * keys nothing on the page took ([handle]: a text field keeps its own arrows, Backspace and letters),
 * and the app answers them: arrows move focus, P plays the page's title, Backspace goes back,
 * Ctrl+F searches, F1 lists them all. A focused card takes Enter (open), P (play) and Shift+F10
 * (its menu) itself, so those reach the card under focus first.
 */
object PageKeys {
    /** Set by `MobileApp` while it shows: what each key does there. */
    internal var handler: ((KeyEvent) -> Boolean)? = null

    /** M: the app's menu (the rail, or the bar along the bottom) takes focus once the main screen shows. */
    internal val menuAsked = kotlinx.coroutines.flow.MutableStateFlow(false)

    /**
     * The card opened from the keyboard (Enter on a focused card): it takes focus again when its
     * page comes back, as on the TV, so the arrows carry on from there. Never set by touch or a
     * mouse (a tap or click doesn't focus cards); dropped once the main screen has settled without it.
     */
    internal var returnTo: String? = null

    /** A page's own Play for P (a title's page: its Play or Resume), set while that page shows. */
    internal var play: (() -> Unit)? = null

    /** Whether the list of keys is showing (F1, ?, or Settings → Keyboard shortcuts). */
    val listShowing = kotlinx.coroutines.flow.MutableStateFlow(false)

    /**
     * How many text fields are taking typed words now (the PC's window counts them). A field doesn't
     * say it took a letter's key press, only the letter typed, so the press comes here too.
     */
    var typing = 0

    fun handle(event: KeyEvent): Boolean = if (typing > 0 && isTyped(event)) false else handler?.invoke(event) ?: false

    /** The page's keys that are also typed into a text field: P, M, / (and ?) and Backspace. */
    private fun isTyped(e: KeyEvent): Boolean =
        !e.isCtrlPressed && !e.isAltPressed && !e.isMetaPressed &&
            (e.key == Key.P || e.key == Key.M || e.key == Key.Slash || e.key == Key.Backspace)

    /** P, or the keyboard's Play key: play what has focus (a card), or the page's title. */
    internal fun isPlay(e: KeyEvent): Boolean =
        e.type == KeyEventType.KeyDown && !e.isCtrlPressed && !e.isAltPressed && !e.isMetaPressed &&
            (e.key == Key.P || e.key == Key.MediaPlay)

    /** Page Up/Down, Home, End (no Ctrl or Alt): through the page by focus. */
    internal fun isPageMove(e: KeyEvent): Boolean =
        e.type == KeyEventType.KeyDown && !e.isCtrlPressed && !e.isAltPressed && !e.isMetaPressed &&
            (e.key == Key.PageUp || e.key == Key.PageDown || e.key == Key.MoveHome || e.key == Key.MoveEnd)

    /** Shift+M, Shift+F10, or the keyboard's menu key: what a right-click shows. */
    internal fun isMenu(e: KeyEvent): Boolean =
        e.type == KeyEventType.KeyDown && !e.isCtrlPressed && !e.isAltPressed && !e.isMetaPressed &&
            (e.key == Key.Menu || (e.isShiftPressed && (e.key == Key.F10 || e.key == Key.M)))
}

/** What a page does with a key nothing on it took (see [PageKeys]). */
internal enum class PageKey { UP, DOWN, LEFT, RIGHT, PAGE_UP, PAGE_DOWN, TOP, END, PLAY, MENU, BACK, SEARCH, HOME, SETTINGS, SHORTCUTS }

internal fun pageKey(e: KeyEvent): PageKey? {
    if (e.type != KeyEventType.KeyDown) return null
    val ctrl = e.isCtrlPressed || e.isMetaPressed
    val plain = !ctrl && !e.isAltPressed
    return when {
        plain && !e.isShiftPressed && e.key == Key.DirectionUp -> PageKey.UP
        plain && !e.isShiftPressed && e.key == Key.DirectionDown -> PageKey.DOWN
        plain && !e.isShiftPressed && e.key == Key.DirectionLeft -> PageKey.LEFT
        plain && !e.isShiftPressed && e.key == Key.DirectionRight -> PageKey.RIGHT
        plain && e.key == Key.PageUp -> PageKey.PAGE_UP
        plain && e.key == Key.PageDown -> PageKey.PAGE_DOWN
        plain && e.key == Key.MoveHome -> PageKey.TOP
        plain && e.key == Key.MoveEnd -> PageKey.END
        PageKeys.isPlay(e) -> PageKey.PLAY
        plain && !e.isShiftPressed && e.key == Key.M -> PageKey.MENU
        plain && e.key == Key.Backspace -> PageKey.BACK
        e.isAltPressed && e.key == Key.DirectionLeft -> PageKey.BACK
        e.key == Key.NavigateOut -> PageKey.BACK
        ctrl && e.key == Key.F -> PageKey.SEARCH
        plain && !e.isShiftPressed && e.key == Key.Slash -> PageKey.SEARCH
        e.isAltPressed && e.key == Key.MoveHome -> PageKey.HOME
        ctrl && e.key == Key.Comma -> PageKey.SETTINGS
        e.key == Key.F1 -> PageKey.SHORTCUTS
        plain && e.isShiftPressed && e.key == Key.Slash -> PageKey.SHORTCUTS
        else -> null
    }
}

/** One line of the list: the keys (each a key cap; a list of them is "any of these") and what they do. */
private class Shortcut(val keys: List<KeyCaps>, val does: StringResource)

/** Keys pressed together ("Ctrl" "F"), shown as caps joined by +. */
private class KeyCaps(vararg val parts: Cap)

/** A key's name: a word to translate (Ctrl, Space), or a symbol printed on the key itself (P, F11, [). */
private sealed interface Cap {
    class Named(val name: StringResource) : Cap
    class Printed(val symbol: String) : Cap
}

private fun named(name: StringResource) = Cap.Named(name)
// English on purpose: these are the symbols printed on the keys themselves, the same in every language.
private fun printed(symbol: String) = Cap.Printed(symbol)

private val CTRL = named(Res.string.keys_cap_ctrl)
private val SHIFT = named(Res.string.keys_cap_shift)
private val ALT = named(Res.string.keys_cap_alt)

private val PAGE_SHORTCUTS = listOf(
    Shortcut(listOf(KeyCaps(named(Res.string.keys_cap_arrows))), Res.string.keys_move),
    Shortcut(listOf(KeyCaps(named(Res.string.keys_cap_page_up)), KeyCaps(named(Res.string.keys_cap_page_down))), Res.string.keys_page),
    Shortcut(listOf(KeyCaps(named(Res.string.keys_cap_home)), KeyCaps(named(Res.string.keys_cap_end))), Res.string.keys_top_end),
    Shortcut(listOf(KeyCaps(named(Res.string.keys_cap_enter)), KeyCaps(named(Res.string.keys_cap_space))), Res.string.keys_open),
    Shortcut(listOf(KeyCaps(printed("P"))), Res.string.keys_play),
    Shortcut(listOf(KeyCaps(printed("M"))), Res.string.keys_app_menu),
    Shortcut(listOf(KeyCaps(SHIFT, printed("M")), KeyCaps(SHIFT, printed("F10")), KeyCaps(named(Res.string.keys_cap_menu))), Res.string.keys_menu),
    Shortcut(listOf(KeyCaps(named(Res.string.keys_cap_esc)), KeyCaps(named(Res.string.keys_cap_backspace)), KeyCaps(ALT, named(Res.string.keys_cap_left))), Res.string.keys_back),
    Shortcut(listOf(KeyCaps(named(Res.string.keys_cap_tab)), KeyCaps(SHIFT, named(Res.string.keys_cap_tab))), Res.string.keys_tab),
    Shortcut(listOf(KeyCaps(CTRL, printed("F")), KeyCaps(printed("/"))), Res.string.keys_search),
    Shortcut(listOf(KeyCaps(ALT, named(Res.string.keys_cap_home))), Res.string.keys_home),
    Shortcut(listOf(KeyCaps(CTRL, printed(","))), Res.string.keys_settings),
    Shortcut(listOf(KeyCaps(printed("[")), KeyCaps(printed("]"))), Res.string.keys_row_look),
    Shortcut(listOf(KeyCaps(printed("F11"))), Res.string.keys_full_screen),
    Shortcut(listOf(KeyCaps(printed("F1")), KeyCaps(printed("?"))), Res.string.keys_this_list),
)

private val PLAYER_SHORTCUTS = listOf(
    Shortcut(listOf(KeyCaps(named(Res.string.keys_cap_space)), KeyCaps(printed("K"))), Res.string.keys_play_pause),
    Shortcut(listOf(KeyCaps(named(Res.string.keys_cap_left)), KeyCaps(printed("J"))), Res.string.keys_back_10),
    Shortcut(listOf(KeyCaps(named(Res.string.keys_cap_right)), KeyCaps(printed("L"))), Res.string.keys_forward_10),
    Shortcut(listOf(KeyCaps(SHIFT, named(Res.string.keys_cap_left)), KeyCaps(SHIFT, named(Res.string.keys_cap_right))), Res.string.keys_skip_30),
    Shortcut(listOf(KeyCaps(named(Res.string.keys_cap_up)), KeyCaps(named(Res.string.keys_cap_down))), Res.string.keys_volume),
    Shortcut(listOf(KeyCaps(printed("M"))), Res.string.keys_mute),
    Shortcut(listOf(KeyCaps(printed("F")), KeyCaps(printed("F11"))), Res.string.keys_full_screen),
    Shortcut(listOf(KeyCaps(printed("P"))), Res.string.keys_pip),
    Shortcut(listOf(KeyCaps(CTRL, printed("E"))), Res.string.keys_writing),
    Shortcut(listOf(KeyCaps(named(Res.string.keys_cap_esc))), Res.string.keys_leave_player),
)

/** Settings → Keyboard shortcuts, F1 or ? on a page: every key, the pages' and the player's. */
@Composable
fun KeyboardShortcutsDialog(onDismiss: () -> Unit) {
    NitrateDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.keys_done)) } },
        title = { Text(stringResource(Res.string.keys_title)) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ShortcutGroup(stringResource(Res.string.keys_on_pages), PAGE_SHORTCUTS)
                Spacer(Modifier.padding(top = 6.dp))
                ShortcutGroup(stringResource(Res.string.keys_in_player), PLAYER_SHORTCUTS)
            }
        },
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ShortcutGroup(heading: String, shortcuts: List<Shortcut>) {
    Text(heading, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { heading() })
    shortcuts.forEach { s ->
        val does = stringResource(s.does)
        val keys = s.keys.map { capsText(it) }
        val said = stringResource(Res.string.keys_line_spoken, keys.joinToString(" ${stringResource(Res.string.keys_or_short)} "), does)
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = said }, verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.width(220.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                s.keys.forEachIndexed { i, caps ->
                    if (i > 0) Text(stringResource(Res.string.keys_or_short), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterVertically))
                    caps.parts.forEachIndexed { j, cap ->
                        if (j > 0) Text("+", style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterVertically)) // English on purpose: the sign joining keys pressed together
                        KeyCap(capText(cap))
                    }
                }
            }
            Text(does, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(start = 12.dp))
        }
    }
}

@Composable
private fun capText(cap: Cap): String = when (cap) {
    is Cap.Named -> stringResource(cap.name)
    is Cap.Printed -> cap.symbol
}

@Composable
private fun capsText(caps: KeyCaps): String = caps.parts.map { capText(it) }.joinToString("+") // English on purpose: the sign joining keys pressed together

@Composable
private fun KeyCap(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), MaterialTheme.shapes.small)
            .padding(horizontal = 7.dp, vertical = 3.dp)
            .widthIn(min = 14.dp),
    )
}
