package dev.nitrate.tv.ui.effects

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import dev.nitrate.android.themes.ThemeVideo
import dev.nitrate.android.themes.ThemeVideoView
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.themes.FocusClips
import dev.nitrate.core.themes.ThemeVideos
import dev.nitrate.tv.ui.pages.LocalTvContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The clip of the title the page reports as focused ([ThemeBehind.focused]), read here so focus moving rebuilds only this. */
@Composable
internal fun FocusClipBehind(behind: ThemeBehind, prefs: DisplayPrefs) = FocusClipLayer(behind.focused, prefs)

/**
 * The focused title's clip (core `themes/FocusClips`) over its picture: looked for once focus has
 * rested [FocusClips.DWELL_MS] on it, faded in once its first frame is drawn, silent and looping, and
 * gone the moment focus moves to another show (which also stops a download in progress). One at a
 * time; nothing while it's off or the title has none.
 */
@Composable
internal fun FocusClipLayer(item: MediaItem?, prefs: DisplayPrefs) {
    val container = LocalTvContainer.current ?: return
    val wanted = item?.takeIf { FocusClips.wanted(prefs, it) }
    val key = wanted?.let(FocusClips::keyOf)
    val finder = container.themeVideos
    val changes by finder.changes.collectAsState()
    val video by produceState<ThemeVideo?>(null, key, changes) {
        value = null
        if (wanted == null) return@produceState
        delay(FocusClips.DWELL_MS)
        value = finder.find(wanted, videos = false, openingsOn = true)
    }
    val v = video ?: return
    val drift = dev.nitrate.core.themes.ClipDrift.moves(prefs)
    var shown by remember(v.url) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(ThemeVideos.FADE_IN_MS), label = "focus clip")
    val show = rememberUpdatedState({ shown = true })
    val fail = rememberUpdatedState({ shown = false; wanted?.let { scope.launch { finder.failed(it, v) } }; Unit })
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
        androidx.compose.runtime.key(v.url) {
            AndroidView(factory = { ThemeVideoView(it, v, onShown = { show.value() }, onFailed = { fail.value() }, drift = drift) }, modifier = Modifier.fillMaxSize(), onRelease = { it.release() })
        }
    }
}
