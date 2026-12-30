package dev.raven.tv.ui.keyboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setText
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.raven.core.keyboard.Capitals
import dev.raven.core.keyboard.KeyPage
import dev.raven.core.keyboard.KeyboardKind
import dev.raven.core.keyboard.Shift
import dev.raven.core.keyboard.TvKey
import dev.raven.core.keyboard.TvKeyboard
import dev.raven.core.keyboard.Typed
import dev.raven.core.look.DarkGlass
import dev.raven.showviews.look.surfaceEdge
import dev.raven.tv.R
import dev.raven.tv.ui.components.RemoteTyping
import dev.raven.tv.ui.lists.LocalDialogTint
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.theme.LocalThemeTokens

/** Whether this TV types with its own keyboard rather than Raven's (Settings → Display → Keyboard). */
val LocalSystemKeyboard = compositionLocalOf { false }

/** What's being typed, and which keys show. Kept here rather than read back from the page, so keys pressed quickly all count. */
private class Typing(text: String, val kind: KeyboardKind, val capitals: Capitals) {
    var typed by mutableStateOf(Typed(text))
    var page by mutableStateOf(KeyPage.LETTERS)
    var shift by mutableStateOf(if (capitals.dueAfter(text)) Shift.ONCE else Shift.OFF)

    /** The last key came from a real keyboard: its Enter finishes, where the remote's is OK on a key. */
    var byHand = false
    var onChange: (String) -> Unit = {}
    var onDone: () -> Unit = {}

    fun change(next: Typed) {
        val changed = next.text != typed.text
        typed = next
        if (changed) onChange(next.text)
    }

    fun insert(text: String) { change(typed.insert(text)); settleShift(shift.used()) }
    fun delete() { change(typed.delete()); settleShift(if (shift == Shift.ONCE) Shift.OFF else shift) }
    private fun settleShift(otherwise: Shift) { shift = if (otherwise == Shift.OFF && capitals.dueAfter(typed.before)) Shift.ONCE else otherwise }

    fun press(key: TvKey) {
        when (key) {
            is TvKey.Type -> insert(key.text)
            is TvKey.Space -> insert(" ")
            is TvKey.Delete -> delete()
            is TvKey.Page -> page = if (page == key.to) KeyPage.LETTERS else key.to
            TvKey.Shift -> shift = shift.next()
            TvKey.Left -> typed = typed.left()
            TvKey.Right -> typed = typed.right()
            is TvKey.Done -> onDone()
            is TvKey.Show -> Unit
        }
    }

    /**
     * The remote's ⏪ deletes, ⏩ is a space and ▶ finishes; a real keyboard types. Finishing waits for the
     * key to come up: closed as it goes down, the page under the keyboard would take the rest of the press.
     */
    fun take(e: KeyEvent): Boolean {
        val down = e.type == KeyEventType.KeyDown
        when (e.key) {
            Key.MediaRewind, Key.Backspace -> if (down) delete()
            Key.MediaFastForward -> if (down && kind != KeyboardKind.ADDRESS) insert(" ")
            Key.MediaPlayPause, Key.MediaPlay -> if (!down) onDone()
            Key.MoveHome -> if (down) typed = typed.start()
            Key.MoveEnd -> if (down) typed = typed.end()
            Key.Enter, Key.NumPadEnter -> if (!byHand) return false else if (!down) onDone()
            else -> {
                val c = e.nativeKeyEvent.unicodeChar
                // (Dead keys, waiting for the letter they go on, are negative.)
                if (c < ' '.code || e.isCtrlPressed || e.isAltPressed || e.isMetaPressed) {
                    if (down && e.key in ARROWS) byHand = false
                    return false
                }
                if (down) { byHand = true; insert(String(Character.toChars(c))) }
            }
        }
        return true
    }

    private companion object {
        val ARROWS = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter)
    }
}

/** The keyboard's state for a box holding [value], following it when the page keeps something else (cut to its length, or typed on a phone's remote). */
@Composable
private fun rememberTyping(value: String, kind: KeyboardKind, capitals: Capitals, onChange: (String) -> Unit, onDone: () -> Unit): Typing {
    val typing = remember { Typing(value, kind, capitals) }
    SideEffect { typing.onChange = onChange; typing.onDone = onDone }
    LaunchedEffect(value, typing.typed.text) { if (value != typing.typed.text) typing.typed = typing.typed.became(value) }
    return typing
}

/**
 * Raven's keyboard over the page: a small pane of dark glass at the foot of the screen, with the line being typed
 * at its top. Back ([onDismiss]) keeps what's typed; [onDone] is the box's own action, named [done].
 */
@Composable
fun KeyboardPanel(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    kind: KeyboardKind,
    capitals: Capitals,
    done: String,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    val typing = rememberTyping(value, kind, capitals, onValueChange, onDone)
    var reveal by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                // The page stays as it is, not dimmed: it's what's being typed into.
                w.setDimAmount(0f)
                w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            }
        }
        val start = remember { FocusRequester() }
        val shown = remember { MutableTransitionState(false).apply { targetState = true } }
        Box(Modifier.fillMaxSize().padding(bottom = 24.dp), Alignment.BottomCenter) {
            AnimatedVisibility(shown, enter = slideInVertically(tween(180)) { it / 3 } + fadeIn(tween(180))) {
                Glass(Modifier.width(620.dp)) {
                    Column(
                        Modifier.onPreviewKeyEvent(typing::take).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        TypedLine(typing, placeholder, hidden = kind == KeyboardKind.PASSWORD && !reveal, secret = kind == KeyboardKind.PASSWORD)
                        TvKeyboard.rows(kind, typing.page, typing.shift).forEachIndexed { r, row ->
                            Row(Modifier.fillMaxWidth().focusGroup(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                row.forEachIndexed { i, k ->
                                    // By its place, so focus stays as the page or the capitals change.
                                    key(i) {
                                        KeyCap(
                                            k, typing, 34.dp, done = done, reveal = reveal,
                                            modifier = if (r == TvKeyboard.START_ROW && i == TvKeyboard.START_KEY) Modifier.focusRequester(start) else Modifier,
                                        ) { if (k is TvKey.Show) reveal = !reveal else typing.press(k) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        TakeFocus(start)
    }
}

/**
 * Search's keyboard: one line of letters on the page itself, the results filling in below it. ◀ from the first
 * key goes round to the last and ▶ back, so no letter is far; ▲ and ▼ leave it, and coming back is to the key left.
 * [onDone] is the remote's ▶ (or a real keyboard's Enter).
 */
@Composable
fun KeyboardStrip(value: String, onValueChange: (String) -> Unit, onDone: () -> Unit, first: FocusRequester, modifier: Modifier = Modifier) {
    val typing = rememberTyping(value, KeyboardKind.TEXT, Capitals.NONE, onValueChange, onDone)
    val change by rememberUpdatedState(onValueChange)
    // What a phone's remote types comes here while the page is open.
    DisposableEffect(Unit) {
        RemoteTyping.fields.value++
        onDispose { RemoteTyping.fields.value-- }
    }
    LaunchedEffect(Unit) { RemoteTyping.typed.collect { change(it) } }
    val last = remember { FocusRequester() }
    val keys = TvKeyboard.strip(typing.page)
    Row(
        modifier.fillMaxWidth().onPreviewKeyEvent(typing::take).focusRestorer(first).focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        keys.forEachIndexed { i, k ->
            key(i) {
                val at = when (i) {
                    0 -> Modifier.focusRequester(first).focusProperties { left = last }
                    keys.lastIndex -> Modifier.focusRequester(last).focusProperties { right = first }
                    else -> Modifier
                }
                KeyCap(k, typing, 34.dp, modifier = at, strip = true) { typing.press(k) }
            }
        }
    }
}

/** The line being typed, with its caret; a password as dots unless it's shown. */
@Composable
private fun TypedLine(typing: Typing, placeholder: String, hidden: Boolean, secret: Boolean) {
    val colors = MaterialTheme.colorScheme
    val text = typing.typed.text
    // (A dot for each half of a character too, so the caret's place is the same.)
    val shown = if (hidden) "•".repeat(text.length) else text
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val scroll = rememberScrollState()
    fun caretX(): Float = layout?.let { l -> l.getCursorRect(typing.typed.caret.coerceAtMost(l.layoutInput.text.length)).left } ?: 0f
    LaunchedEffect(layout, typing.typed.caret) {
        val x = caretX().toInt()
        val margin = 24
        if (x < scroll.value + margin) scroll.scrollTo((x - margin).coerceAtLeast(0))
        else if (x > scroll.value + scroll.viewportSize - margin) scroll.scrollTo(x - scroll.viewportSize + margin)
    }
    Box(
        Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 6.dp).clearAndSetSemantics {
            contentDescription = placeholder
            editableText = AnnotatedString(shown)
            if (secret) password()
            setText { typing.change(Typed(it.text)); true }
        },
        Alignment.CenterStart,
    ) {
        if (text.isEmpty()) Text(placeholder, style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
        Text(
            shown, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1, softWrap = false,
            onTextLayout = { layout = it },
            modifier = Modifier.horizontalScroll(scroll).padding(end = 3.dp).drawWithContent {
                drawContent()
                val x = caretX() + 1.dp.toPx()
                drawLine(colors.primary, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            },
        )
    }
}

@Composable
private fun RowScope.KeyCap(
    key: TvKey, typing: Typing, height: Dp, modifier: Modifier = Modifier, done: String = "", reveal: Boolean = false, strip: Boolean = false, onPress: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val on = key is TvKey.Page && typing.page == key.to || key == TvKey.Shift && typing.shift != Shift.OFF || key is TvKey.Show && reveal
    val says: String? = when (key) {
        is TvKey.Space -> stringResource(R.string.keyboard_space)
        is TvKey.Delete -> stringResource(R.string.keyboard_delete)
        is TvKey.Page -> stringResource(
            when {
                on -> R.string.keyboard_letters
                strip -> R.string.keyboard_numbers
                key.to == KeyPage.SYMBOLS -> R.string.keyboard_symbols
                else -> R.string.keyboard_accents
            },
        )
        TvKey.Shift -> stringResource(R.string.keyboard_capitals)
        TvKey.Left -> stringResource(R.string.keyboard_left)
        TvKey.Right -> stringResource(R.string.keyboard_right)
        else -> null
    }
    val shiftSays = if (key != TvKey.Shift) null else stringResource(
        when (typing.shift) { Shift.OFF -> R.string.keyboard_capitals_off; Shift.ONCE -> R.string.keyboard_capitals_once; Shift.LOCKED -> R.string.keyboard_capitals_locked },
    )
    // Held, these go on: the others press once.
    val repeats = key is TvKey.Delete || key == TvKey.Left || key == TvKey.Right
    val rest = when {
        key is TvKey.Done -> colors.primary
        on -> colors.primary.copy(alpha = 0.35f)
        else -> colors.onSurface.copy(alpha = if (key is TvKey.Type) 0.08f else 0.14f)
    }
    Surface(
        onClick = onPress,
        shape = ClickableSurfaceDefaults.shape(MaterialTheme.shapes.extraSmall),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = rest, contentColor = if (key is TvKey.Done) colors.onPrimary else colors.onSurface,
            focusedContainerColor = colors.onSurface, focusedContentColor = colors.surface,
            pressedContainerColor = colors.onSurface, pressedContentColor = colors.surface,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = if (key.width > 1f) 1.06f else 1.14f),
        modifier = modifier.weight(key.width).height(height)
            .then(if (!repeats) Modifier else Modifier.onPreviewKeyEvent { e -> (e.nativeKeyEvent.repeatCount > 0 && e.type == KeyEventType.KeyDown && (e.key == Key.DirectionCenter || e.key == Key.Enter)).also { if (it) onPress() } })
            .semantics {
                says?.let { contentDescription = it }
                shiftSays?.let { stateDescription = it }
            },
    ) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            val icon = Modifier.size(18.dp)
            when (key) {
                is TvKey.Type -> KeyText(if (strip) key.text.uppercase() else key.text, small = key.width > 1f)
                is TvKey.Space -> if (strip) Icon(SpaceIcon, null, icon) else KeyText(stringResource(R.string.keyboard_space), small = true)
                is TvKey.Done -> KeyText(done, small = true)
                is TvKey.Show -> KeyText(stringResource(if (reveal) R.string.keyboard_hide else R.string.keyboard_show), small = true)
                // (What the key says aloud is in its description.)
                is TvKey.Page -> KeyText(stringResource(if (on) R.string.keyboard_letters_key else if (strip) R.string.keyboard_numbers_key else if (key.to == KeyPage.SYMBOLS) R.string.keyboard_symbols_key else R.string.keyboard_accents_key), small = true)
                is TvKey.Delete -> Icon(DeleteIcon, null, icon)
                TvKey.Shift -> Icon(if (typing.shift == Shift.LOCKED) CapitalsLockedIcon else CapitalsIcon, null, icon)
                TvKey.Left -> Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, icon)
                TvKey.Right -> Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, icon)
            }
        }
    }
}

@Composable
private fun KeyText(text: String, small: Boolean) =
    Text(text, style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)

/** The side panels' dark glass (`SidePanel`), standing free: tinted with the title's colour where there is one, in the theme's corners and edge. */
@Composable
private fun Glass(modifier: Modifier, content: @Composable () -> Unit) {
    val tokens = LocalThemeTokens.current
    val tint = LocalDialogTint.current ?: dev.raven.tv.ui.effects.rememberArtColor(dev.raven.tv.ui.effects.LocalThemeBehind.current?.artwork)
    val base = DarkGlass.plainFor(tokens)
    val pane = DarkGlass.tinted(tint?.let { dev.raven.tv.ui.effects.argbOf(it) }, base).map { Color(it) }
    val shape = RoundedCornerShape(tokens.cornerLarge.dp)
    Box(
        modifier.background(Color(base[2] or 0xFF000000), shape).background(Brush.verticalGradient(pane), shape)
            .surfaceEdge(tokens, shape, DarkGlass.EDGE.map { Color(it) }),
    ) { CompositionLocalProvider(androidx.tv.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content) }
}

private fun drawn(name: String, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.White)).build()

/** An arrow back with a cross in it: the core icon set has none. */
private val DeleteIcon by lazy {
    drawn("Delete", "M8,5L21,5L21,19L8,19L2,12zM10,8.4L13.6,12L10,15.6L11.4,17L15,13.4L18.6,17L20,15.6L16.4,12L20,8.4L18.6,7L15,10.6L11.4,7z")
}
private val SpaceIcon by lazy { drawn("Space", "M3,10L3,16L21,16L21,10L19,10L19,14L5,14L5,10z") }
private val CapitalsIcon by lazy { drawn("Capitals", "M12,4L4,12L8.5,12L8.5,19L15.5,19L15.5,12L20,12z") }
private val CapitalsLockedIcon by lazy { drawn("CapitalsLocked", "M12,3L4,11L8.5,11L8.5,16L15.5,16L15.5,11L20,11zM8.5,18L15.5,18L15.5,20.5L8.5,20.5z") }
