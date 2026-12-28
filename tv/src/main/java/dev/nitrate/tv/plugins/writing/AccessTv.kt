package dev.nitrate.tv.plugins.writing

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.nitrate.android.writing.AccessPage
import dev.nitrate.android.writing.FadeInSignIn
import dev.nitrate.core.plugins.PlaybackControls
import dev.nitrate.core.writing.RemoteOrKeyboard
import dev.nitrate.core.writing.RemotePointer
import dev.nitrate.tv.R
import dev.nitrate.tv.plugins.core.LocalPanelPicture
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.delay

/**
 * Fade In Access, Fade In's own website, in the script's place. The remote's arrows move a pointer, past an edge
 * they scroll, and OK is a finger on the page (held, a long press). A keyboard's keys go to the page, except the few
 * for its menus, the video ([playback]) and leaving.
 */
@Composable
internal fun AccessTv(account: String, playback: PlaybackControls?, signIn: FadeInSignIn?, onFile: (ByteArray) -> Unit, /** Back on the page: to the buttons over it. */ onBack: () -> Unit, /** To Nitrate's own script (Alt+E without a video). */ onNitrate: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val file by rememberUpdatedState(onFile)
    var noPicker by remember { mutableStateOf(false) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { AccessPage.chosen(it) }
    DisposableEffect(context, account) {
        AccessPage.onFile = { file(it) }
        AccessPage.onChoose = { runCatching { chooser.launch(arrayOf("*/*")) }.onFailure { noPicker = true }.isSuccess }
        AccessPage.show(context, account, wide = true)
        onDispose { AccessPage.hide(context) }
    }
    // The app may be closed at any time once it's out of sight.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { AccessPage.save() }
    if (signIn != null) AccessSignInTv(account, signIn)
    val window = AccessPage.window
    val back = { if (AccessPage.window != null) AccessPage.closeWindow() else onBack() }
    // Back anywhere else (the buttons, a page that failed) leaves Writing as it does from a script.
    BackHandler(enabled = window != null, onBack = back)
    // How to use it shows over the page for a while, then leaves the room to the page: the remote's way as it opens,
    // the keyboard's at its first key (and again for Ctrl+/).
    var keyboard by remember { mutableStateOf(false) }
    var hint by remember { mutableIntStateOf(1) }
    LaunchedEffect(hint, window) {
        if (hint == 0) return@LaunchedEffect
        delay(HINT_MS)
        hint = 0
    }
    Column(modifier.fillMaxWidth().imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // What stands in the way stays up.
        val problem = if (window != null && AccessPage.google) R.string.writing_access_google else if (window == null && noPicker) R.string.writing_access_no_picker else null
        if (problem != null) Text(stringResource(problem), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val web = window ?: AccessPage.page.takeIf { !AccessPage.failed }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (web != null) key(web) {
                PointedPage(web, playback, back, onLeave = onNitrate, onKeyboard = { if (!keyboard) { keyboard = true; hint++ } }, onKeys = { keyboard = true; hint++ })
            }
            else if (AccessPage.failed) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val retry = remember { FocusRequester() }
                TakeFocus(retry)
                Text(stringResource(R.string.writing_access_failed))
                OutlinedButton(onClick = { AccessPage.retry(context) }, modifier = Modifier.focusRequester(retry)) { Text(stringResource(R.string.writing_access_retry)) }
            }
            if (web != null && hint > 0 && problem == null) Text(
                stringResource(
                    when {
                        window != null -> R.string.writing_access_window_hint
                        !keyboard -> R.string.writing_access_hint
                        playback != null -> R.string.writing_access_keys_hint_video
                        else -> R.string.writing_access_keys_hint
                    },
                ),
                style = MaterialTheme.typography.labelLarge, color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp).background(Color.Black.copy(alpha = 0.85f), MaterialTheme.shapes.small).padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun PointedPage(
    web: WebView, playback: PlaybackControls?, onBack: () -> Unit, onLeave: () -> Unit,
    /** A keyboard was used. */ onKeyboard: () -> Unit, /** Its keys were asked for. */ onKeys: () -> Unit,
) {
    val density = LocalDensity.current.density
    val picture = LocalPanelPicture.current
    val focus = remember { FocusRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var at by remember { mutableStateOf<Offset?>(null) }
    var focused by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    // The arrow held down, as a direction.
    var held by remember { mutableStateOf<Offset?>(null) }
    val host = remember { arrayOfNulls<PageHost>(1) }
    val devices = remember { RemoteOrKeyboard() }
    val name = stringResource(R.string.writing_access_title)

    fun move(by: Offset) {
        val from = at ?: return
        val to = RemotePointer.move(from.x, from.y, by.x, by.y, size.width / density, size.height / density)
        at = Offset(to.x, to.y)
        host[0]?.moved(to.x * density, to.y * density)
        if (to.overX != 0f || to.overY != 0f) host[0]?.scroll(to.x * density, to.y * density, to.overX * density, to.overY * density)
    }
    LaunchedEffect(held) {
        val way = held ?: return@LaunchedEffect
        val start = withFrameMillis { it }
        var last = start
        while (true) {
            val now = withFrameMillis { it }
            // A tap of the arrow stays the small step it made.
            if (now - start > HOLD_MS) move(way * (RemotePointer.speed(now - start - HOLD_MS) * (now - last).coerceAtMost(50) / 1000f))
            last = now
        }
    }
    TakeFocus(focus, web)
    DisposableEffect(picture) { onDispose { picture?.keepsShortcut = false } }

    /** The keys that stay Nitrate's: Alt for the video and leaving, as Ctrl with the same letters is Fade In's. */
    fun ownKey(e: KeyEvent): (() -> Unit)? {
        val code = e.keyCode
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> return playback?.let { { it.togglePlay() } }
            KeyEvent.KEYCODE_MEDIA_PLAY -> return playback?.let { { if (!it.isPlaying) it.togglePlay() } }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> return playback?.let { { if (it.isPlaying) it.togglePlay() } }
            KeyEvent.KEYCODE_MEDIA_REWIND -> return playback?.let { { it.seekBy(-10_000) } }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> return playback?.let { { it.seekBy(30_000) } }
        }
        // The right Alt writes characters on many keyboards.
        val alt = e.isAltPressed && !e.isCtrlPressed && e.metaState and KeyEvent.META_ALT_RIGHT_ON == 0
        val ctrl = e.isCtrlPressed && !e.isAltPressed
        return when {
            alt && code == KeyEvent.KEYCODE_K -> playback?.let { { it.togglePlay() } }
            alt && code == KeyEvent.KEYCODE_J -> playback?.let { { it.seekBy(-10_000) } }
            alt && code == KeyEvent.KEYCODE_L -> playback?.let { { it.seekBy(30_000) } }
            alt && code == KeyEvent.KEYCODE_E -> { { if (picture != null) picture.close() else onLeave() } }
            ctrl && code == KeyEvent.KEYCODE_SLASH -> onKeys
            code == KeyEvent.KEYCODE_F10 || (ctrl && code == KeyEvent.KEYCODE_M) -> { {
                AccessPage.openMenu(web) { x, y -> host[0]?.tap(x * size.width, y * size.height) }
            } }
            else -> null
        }
    }

    fun onKey(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        // An Escape the page had no use for comes round again as Back: it isn't a wish to leave.
        if (code == KeyEvent.KEYCODE_BACK && e.flags and KeyEvent.FLAG_FALLBACK != 0) return true
        ownKey(e)?.let { act -> if (down && e.repeatCount == 0) act(); return true }
        if (code == KeyEvent.KEYCODE_BACK) { if (!down) onBack(); return true }
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER
        val keyboard = devices.isKeyboard(e.deviceId, e.device?.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC, ok, code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z || code == KeyEvent.KEYCODE_SPACE)
        if (keyboard) {
            typing = true
            if (!KeyEvent.isModifierKey(code)) onKeyboard()
            // On a page where nothing has the keys yet, the arrow is said again once its list or script has them.
            if (down && e.repeatCount == 0 && code in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) AccessPage.takeKeys(web) {
                web.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                web.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }
            return false
        }
        val way = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> Offset(-1f, 0f)
            KeyEvent.KEYCODE_DPAD_RIGHT -> Offset(1f, 0f)
            KeyEvent.KEYCODE_DPAD_UP -> Offset(0f, -1f)
            KeyEvent.KEYCODE_DPAD_DOWN -> Offset(0f, 1f)
            else -> null
        }
        when {
            way != null -> {
                typing = false
                if (!down) held = null
                else if (e.repeatCount == 0) {
                    // Pressed again at the right edge beside a video: on to the small picture.
                    if (way.x > 0 && picture != null && (at?.x ?: 0f) >= size.width / density - 2) { runCatching { picture.picture.requestFocus() }; return true }
                    move(way * RemotePointer.NUDGE)
                    held = way
                }
            }
            ok || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                typing = false
                val p = at ?: return true
                if (!down) host[0]?.release() else if (e.repeatCount == 0) host[0]?.press(p.x * density, p.y * density)
            }
            else -> return false
        }
        return true
    }

    Box(
        Modifier.fillMaxSize()
            .then(if (picture != null) Modifier.focusRequester(picture.main).focusRequester(picture.beside) else Modifier)
            .focusRequester(focus)
            .onFocusChanged {
                focused = it.hasFocus
                picture?.keepsShortcut = it.hasFocus
                if (!it.hasFocus) { held = null; host[0]?.release() }
                // Typing needs the page itself to have the keys, not the frame round it.
                if (it.isFocused) web.post { web.requestFocus() }
            }
            .onPreviewKeyEvent { onKey(it.nativeKeyEvent) }
            // What the page leaves alone mustn't move focus off it, or close writing.
            .onKeyEvent { typing && it.nativeKeyEvent.keyCode.let { c -> c == KeyEvent.KEYCODE_ESCAPE || c == KeyEvent.KEYCODE_TAB || c in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT } }
            .focusable()
            .semantics { contentDescription = name }
            .border(2.dp, if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, MaterialTheme.shapes.small)
            .padding(3.dp)
            .clipToBounds()
            .onSizeChanged { s ->
                size = s
                val w = s.width / density
                val h = s.height / density
                at = at?.let { p -> RemotePointer.move(p.x, p.y, 0f, 0f, w, h).let { Offset(it.x, it.y) } } ?: Offset(w / 2, h / 2)
            },
    ) {
        AndroidView(factory = { PageHost(it, web, density).also { h -> host[0] = h } }, modifier = Modifier.fillMaxSize(), onRelease = { it.release(); it.removeView(web) })
        val p = at
        if (p != null && focused && !typing) Canvas(Modifier.fillMaxSize()) {
            translate(p.x * density, p.y * density) {
                drawPath(arrow(density), Color.White)
                drawPath(arrow(density), Color.Black, style = Stroke(1.5f * density))
            }
        }
    }
}

/** The page in its frame, at least [MIN_WIDTH_DP] wide for the full editor (drawn smaller where there's less room), and the touches the remote makes on it. */
@SuppressLint("ViewConstructor")
private class PageHost(context: Context, private val web: WebView, private val density: Float) : FrameLayout(context) {
    private var pressedAt = 0L
    private var pressed = false
    private var last = Offset.Zero

    init {
        (web.parent as? ViewGroup)?.removeView(web)
        web.pivotX = 0f
        web.pivotY = 0f
        addView(web, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val scale = (w / (MIN_WIDTH_DP * density)).coerceIn(0.5f, 1f)
        web.scaleX = scale
        web.scaleY = scale
        web.measure(MeasureSpec.makeMeasureSpec((w / scale).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((h / scale).toInt(), MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) = web.layout(0, 0, web.measuredWidth, web.measuredHeight)

    fun press(x: Float, y: Float) {
        if (pressed) return
        pressed = true
        last = Offset(x, y)
        pressedAt = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN)
    }

    fun tap(x: Float, y: Float) {
        press(x, y)
        postDelayed(::release, TAP_MS)
    }

    /** Moving with OK held drags. */
    fun moved(x: Float, y: Float) {
        if (!pressed) return
        last = Offset(x, y)
        touch(MotionEvent.ACTION_MOVE)
    }

    fun release() {
        if (!pressed) return
        touch(MotionEvent.ACTION_UP)
        pressed = false
    }

    private fun touch(action: Int) {
        val e = MotionEvent.obtain(pressedAt, SystemClock.uptimeMillis(), action, last.x, last.y, 0)
        e.source = InputDevice.SOURCE_TOUCHSCREEN
        dispatchTouchEvent(e)
        e.recycle()
    }

    /** Scrolls whatever is under the pointer, as a mouse wheel would. */
    fun scroll(x: Float, y: Float, byX: Float, byY: Float) {
        if (pressed) return
        val now = SystemClock.uptimeMillis()
        val notch = WHEEL_DP * density
        val e = MotionEvent.obtain(
            now, now, MotionEvent.ACTION_SCROLL, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }),
            arrayOf(MotionEvent.PointerCoords().apply {
                this.x = x / web.scaleX; this.y = y / web.scaleY
                setAxisValue(MotionEvent.AXIS_VSCROLL, -byY / notch)
                setAxisValue(MotionEvent.AXIS_HSCROLL, byX / notch)
            }),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0,
        )
        web.dispatchGenericMotionEvent(e)
        e.recycle()
    }
}

/** A script downloaded in Fade In Access: into the script open here (each change shown first), or a new one. */
@Composable
internal fun FromAccessTv(openTitle: String, onUpdate: () -> Unit, onNew: () -> Unit, title: String = stringResource(R.string.writing_access_file_title), onDismiss: () -> Unit) {
    TvDialog(onDismiss) {
        val first = remember { FocusRequester() }
        TakeFocus(first)
        Text(title, style = MaterialTheme.typography.titleLarge)
        OutlinedButton(onClick = onUpdate, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.writing_access_file_update, openTitle)) }
        OutlinedButton(onClick = onNew) { Text(stringResource(R.string.writing_access_file_new)) }
        OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.writing_access_file_cancel)) }
    }
}

/** Why a script can't go into its own file in Fade In, and whether to send it as a new one. */
@Composable
internal fun SendAsNewTv(why: String, onSend: () -> Unit, onDismiss: () -> Unit) {
    TvDialog(onDismiss) {
        val first = remember { FocusRequester() }
        TakeFocus(first)
        Text(stringResource(R.string.writing_fadein_as_new_title), style = MaterialTheme.typography.titleLarge)
        Text(why, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onSend) { Text(stringResource(R.string.writing_fadein_as_new)) }
        OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.writing_fadein_as_new_cancel)) }
    }
}

private fun arrow(d: Float) = Path().apply {
    moveTo(0f, 0f); lineTo(0f, 20 * d); lineTo(5 * d, 15.5f * d); lineTo(8.5f * d, 23 * d); lineTo(12 * d, 21.5f * d); lineTo(8.5f * d, 14 * d); lineTo(15 * d, 14 * d); close()
}

private const val HOLD_MS = 180L
private const val TAP_MS = 60L
private const val HINT_MS = 12_000L
private const val MIN_WIDTH_DP = 880f
private const val WHEEL_DP = 64f
