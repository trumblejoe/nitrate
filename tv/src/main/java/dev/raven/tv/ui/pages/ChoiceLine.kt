package dev.raven.tv.ui.pages

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.core.pages.DisplayPrefs

/** One of a [ChoiceLine]'s choices: its name, what it's like ([detail], said beside the page), and the [group] it starts (a heading above it). */
internal class Choice<T>(val value: T, val name: String, val detail: String? = null, val group: String? = null)

/** What the choice in focus is, said under the page beside the Customize panel; null where there's no page beside (Settings). */
internal class ChoiceNote(val name: String, val detail: String?)

internal val LocalChoiceNote = compositionLocalOf<MutableState<ChoiceNote?>?> { null }

/**
 * Display settings being tried on the page behind Customize: a choice in focus shows there at once and is saved
 * only when it's chosen. Held by the page frame's [CustomizeHost].
 */
class PrefsPreview {
    private var trying by mutableStateOf<((DisplayPrefs) -> DisplayPrefs)?>(null)
    private var kept by mutableStateOf(false)

    /** [stored] as the page shows them while a choice is tried. */
    fun on(stored: DisplayPrefs): DisplayPrefs = trying?.invoke(stored) ?: stored

    /** Shows [change] without saving it; null: back as it was. */
    fun show(change: ((DisplayPrefs) -> DisplayPrefs)?) { trying = change; kept = false }

    /** The one tried was chosen: it keeps showing until what's saved says the same, so the page never flicks back. */
    fun keep() { kept = true }

    /** Lets go of a choice once [stored] has it. */
    @Composable
    fun Settle(stored: DisplayPrefs) = LaunchedEffect(stored, kept) { if (kept && on(stored) == stored) show(null) }
}

/**
 * A setting with several choices: a line saying the one in use, which opens under itself into the list of them.
 * Moving through the list tries each ([onTry], shown on the page beside); OK chooses ([onPick]); Back, or moving off
 * the list, leaves the setting as it was ([onTry] with null). [current] null: none of them is in use, [shown] says what is.
 */
@Composable
internal fun <T> ChoiceLine(
    label: String,
    choices: List<Choice<T>>,
    current: T?,
    modifier: Modifier = Modifier,
    shown: String? = null,
    onTry: (T?) -> Unit = {},
    onPick: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    // Read as focus leaves, where a chosen setting must not be put back.
    val picked = remember { booleanArrayOf(false) }
    val line = remember { FocusRequester() }
    val start = remember { FocusRequester() }
    val note = LocalChoiceNote.current
    val tried by rememberUpdatedState(onTry)
    fun close() {
        if (!open) return
        open = false
        note?.value = null
        if (!picked[0]) tried(null)
    }
    Column {
        ListItem(
            selected = false,
            onClick = { if (open) close() else { picked[0] = false; open = true } },
            headlineContent = { Text(label) },
            trailingContent = { Text("${shown ?: choices.firstOrNull { it.value == current }?.name.orEmpty()}  ›", color = dev.raven.tv.ui.theme.accentText()) },
            modifier = modifier.focusRequester(line),
        )
        if (open) {
            var inside by remember { mutableStateOf(false) }
            var hasFocus by remember { mutableStateOf(false) }
            // Off the list closes it: once focus has come to rest, since it's nowhere for a moment between two choices.
            LaunchedEffect(hasFocus) {
                if (hasFocus || !inside) return@LaunchedEffect
                repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                close()
            }
            Column(
                Modifier.padding(start = 16.dp, bottom = 8.dp)
                    .onFocusChanged { hasFocus = it.hasFocus; if (it.hasFocus) inside = true }
                    .onPreviewKeyEvent { e ->
                        if (e.key != Key.Back) false
                        // Focus back on the line first: leaving the list closes it.
                        else { if (e.type == KeyEventType.KeyUp) line.requestFocus(); true }
                    },
            ) {
                val at = choices.indexOfFirst { it.value == current }.coerceAtLeast(0)
                choices.forEachIndexed { i, c ->
                    c.group?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp)) }
                    val inUse = c.value == current
                    DenseListItem(
                        selected = inUse,
                        onClick = { picked[0] = true; tried(c.value); onPick(c.value); line.requestFocus() },
                        headlineContent = { Text(c.name) },
                        trailingContent = if (inUse) ({ Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }) else null,
                        modifier = Modifier.then(if (i == at) Modifier.focusRequester(start) else Modifier)
                            .onFocusChanged { if (it.isFocused) { note?.value = ChoiceNote(c.name, c.detail); tried(c.value) } },
                    )
                }
            }
            LaunchedEffect(Unit) {
                repeat(20) {
                    androidx.compose.runtime.withFrameNanos { }
                    if (inside || runCatching { start.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                }
            }
            // The panel closed with the list open: nothing was chosen.
            DisposableEffect(Unit) { onDispose { close() } }
        }
    }
}

/** How wide the Customize panel is, and the room round the page beside it. */
internal val CustomizePanelWidth = 372.dp
internal val CustomizePageMargin = 28.dp

/** The page beside the Customize panel, as part of its full size. */
internal const val CustomizePageScale = 0.55f

/** The page while Customize is open: whole, made smaller to fit beside the panel, so a change anywhere on it can be seen. */
@Composable
internal fun BesideCustomize(open: Boolean, content: @Composable () -> Unit) {
    val shrunk by animateFloatAsState(if (open) 1f else 0f, tween(220), label = "beside customize")
    val corners = remember { RoundedCornerShape(16.dp) }
    Box(Modifier.fillMaxSize().then(if (open) Modifier.background(MaterialTheme.colorScheme.background) else Modifier)) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                if (shrunk == 0f) return@graphicsLayer
                val scale = 1f - (1f - CustomizePageScale) * shrunk
                scaleX = scale; scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = CustomizePageMargin.toPx() * shrunk
                translationY = CustomizePageMargin.toPx() * shrunk
                shape = corners
                clip = true
            },
        ) { content() }
    }
}

/** Under the page beside Customize: the choice in focus, what it's like, and the keys. */
@Composable
internal fun ChoiceSaid(note: ChoiceNote?, hint: String, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    if (note != null) {
        Text(note.name, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
        note.detail?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
}
