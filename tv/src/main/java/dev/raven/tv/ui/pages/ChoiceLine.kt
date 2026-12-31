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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
    var kept by mutableStateOf(false)
        private set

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

/** A line's value, with a dot before it where it isn't as the style has it. */
@Composable
internal fun ChangedValue(value: String, changed: Boolean) = androidx.compose.foundation.layout.Row(
    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
) {
    if (changed) Box(Modifier.size(8.dp).background(dev.raven.tv.ui.theme.accentText(), androidx.compose.foundation.shape.CircleShape))
    Text("$value  ›", color = dev.raven.tv.ui.theme.accentText())
}

/** The dot of [ChangedValue], for a screen reader. */
@Composable
internal fun Modifier.saysChanged(changed: Boolean): Modifier {
    if (!changed) return this
    val says = androidx.compose.ui.res.stringResource(dev.raven.tv.R.string.customize_changed)
    return semantics { stateDescription = says }
}

/**
 * A setting with several choices: a line saying the one in use, which opens under itself into the list of them.
 * Moving through the list tries each ([onTry], shown on the page beside); OK chooses ([onPick]); Back, or moving off
 * the list, leaves the setting as it was ([onTry] with null). [current] null: none of them is in use, [shown] says what is.
 * [few]: those listed first, the rest (but the one in use, which always shows) coming under [more].
 */
@Composable
internal fun <T> ChoiceLine(
    label: String,
    choices: List<Choice<T>>,
    current: T?,
    modifier: Modifier = Modifier,
    shown: String? = null,
    /** Not as the style has it: marked with a dot, and said. */
    changed: Boolean = false,
    few: List<T>? = null,
    more: String = "",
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
            trailingContent = { ChangedValue(shown ?: choices.firstOrNull { it.value == current }?.name.orEmpty(), changed) },
            modifier = modifier.focusRequester(line).saysChanged(changed),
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
                // As the list opened: choosing one never moves the lines.
                val rest = remember { if (few == null) emptyList() else choices.filter { it.value !in few && it.value != current }.map { it.value } }
                var everything by remember { mutableStateOf(false) }
                // What More adds takes the focus it had; More goes only once that has moved.
                var adding by remember { mutableStateOf(false) }
                val added = remember { FocusRequester() }
                val listed = choices.filter { it.value !in rest } + if (everything) choices.filter { it.value in rest } else emptyList()
                val at = listed.indexOfFirst { it.value == current }.coerceAtLeast(0)
                listed.forEachIndexed { i, c -> androidx.compose.runtime.key(c.value) {
                    c.group?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp)) }
                    val inUse = c.value == current
                    DenseListItem(
                        selected = inUse,
                        onClick = { picked[0] = true; tried(c.value); onPick(c.value); line.requestFocus() },
                        headlineContent = { Text(c.name) },
                        trailingContent = if (inUse) ({ Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }) else null,
                        modifier = Modifier.then(if (i == at) Modifier.focusRequester(start) else Modifier)
                            .then(if (adding && c.value == rest.firstOrNull()) Modifier.focusRequester(added) else Modifier)
                            .onFocusChanged { if (it.isFocused) { note?.value = ChoiceNote(c.name, c.detail); tried(c.value) } },
                    )
                } }
                if (rest.isNotEmpty() && (!everything || adding)) DenseListItem(
                    selected = false,
                    onClick = { everything = true; adding = true },
                    headlineContent = { Text(more) },
                    trailingContent = { Text("${rest.size}  ›", color = dev.raven.tv.ui.theme.accentText()) },
                    modifier = Modifier.onFocusChanged { if (it.isFocused) { note?.value = null; tried(null) } },
                )
                LaunchedEffect(adding) {
                    if (!adding) return@LaunchedEffect
                    repeat(20) {
                        androidx.compose.runtime.withFrameNanos { }
                        if (runCatching { added.requestFocus() }.getOrDefault(false)) { adding = false; return@LaunchedEffect }
                    }
                    adding = false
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

/**
 * A question's choices, listed at once, the one in use ticked: moving through them tries each on the page beside
 * ([onTry]; null as focus leaves, putting it back), OK chooses ([onPick]) and focus stays, so others can still be
 * tried. [few]: those listed first, the rest (and the one in use, which always shows) coming under [more].
 */
@Composable
internal fun <T> ChoiceList(
    choices: List<Choice<T>>,
    current: T?,
    /** Given to the choice in use (else the first), for the page to focus. */
    focus: FocusRequester?,
    few: List<T>? = null,
    more: String = "",
    /** [onPick] asks before it saves: until then the choice is still only tried, and is put back as focus leaves. */
    asks: Boolean = false,
    onTry: (T?) -> Unit = {},
    onPick: (T) -> Unit,
) {
    val note = LocalChoiceNote.current
    val tried by rememberUpdatedState(onTry)
    val picked = remember { booleanArrayOf(false) }
    // Whether the page shows one that was only tried: put back when focus leaves, or the list goes (Back).
    val trying = remember { booleanArrayOf(false) }
    fun putBack() { if (trying[0] && !picked[0]) tried(null); trying[0] = false; picked[0] = false }
    var everything by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(few == null) }
    // The one in use as the list opened: choosing another never moves the lines.
    val start = remember { current }
    val rest = if (few == null) emptyList() else choices.filter { it.value !in few && it.value != start }
    val shown = if (few == null) choices else choices.filter { it.value !in rest.map { r -> r.value } } + if (everything) rest else emptyList()
    // What More adds takes the focus it had; More goes only once that has moved.
    var adding by remember { mutableStateOf(false) }
    val added = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    // Focus is nowhere for a moment between two choices: put back once it has come to rest elsewhere.
    LaunchedEffect(hasFocus) {
        if (hasFocus) return@LaunchedEffect
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        putBack()
    }
    DisposableEffect(Unit) { onDispose { note?.value = null; putBack() } }
    Column(Modifier.onFocusChanged { if (hasFocus && !it.hasFocus) note?.value = null; hasFocus = it.hasFocus }) {
        val at = shown.indexOfFirst { it.value == current }.coerceAtLeast(0)
        shown.forEachIndexed { i, c -> androidx.compose.runtime.key(c.value) {
            c.group?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp)) }
            val inUse = c.value == current
            DenseListItem(
                selected = inUse,
                onClick = { picked[0] = !asks; onPick(c.value) },
                headlineContent = { Text(c.name) },
                trailingContent = if (inUse) ({ Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }) else null,
                modifier = Modifier.then(if (i == at && focus != null) Modifier.focusRequester(focus) else Modifier)
                    .then(if (adding && c.value == rest.firstOrNull()?.value) Modifier.focusRequester(added) else Modifier)
                    .onFocusChanged { if (it.isFocused) { note?.value = ChoiceNote(c.name, c.detail); picked[0] = false; trying[0] = true; tried(c.value) } },
            )
        } }
        if (rest.isNotEmpty() && (!everything || adding)) DenseListItem(
            selected = false,
            onClick = { everything = true; adding = true },
            headlineContent = { Text(more) },
            trailingContent = { Text("${rest.size}  ›", color = dev.raven.tv.ui.theme.accentText()) },
            modifier = Modifier.onFocusChanged { if (it.isFocused) { note?.value = null; tried(null) } },
        )
        LaunchedEffect(adding) {
            if (!adding) return@LaunchedEffect
            repeat(20) {
                androidx.compose.runtime.withFrameNanos { }
                if (runCatching { added.requestFocus() }.getOrDefault(false)) { adding = false; return@LaunchedEffect }
            }
            adding = false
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
