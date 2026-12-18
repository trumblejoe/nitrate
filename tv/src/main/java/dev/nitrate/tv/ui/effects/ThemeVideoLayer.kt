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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.tv.material3.MaterialTheme
import dev.nitrate.android.themes.ThemeVideoView
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.viewinterop.AndroidView
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.themes.ThemeVideos
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.components.backdropShade
import dev.nitrate.tv.ui.pages.LocalTvContainer
import kotlinx.coroutines.launch

/**
 * [item]'s theme video, else its show's opening (core `themes/ThemeVideos`, `themes/TitleOpenings`;
 * each off unless chosen), over its details page's artwork:
 * silent and looping, shaded as the artwork is ([strength], [centred]), faded in once its first frame
 * is drawn; nothing shows (and nothing is asked) while it's off or the title has none.
 */
@Composable
internal fun ThemeVideoLayer(item: MediaItem, strength: Float, centred: Boolean) {
    val container = LocalTvContainer.current ?: return
    val prefs = LocalDisplayPrefs.current
    val videos = ThemeVideos.wanted(prefs, item)
    val openings = dev.nitrate.core.themes.TitleOpenings.wanted(prefs, item)
    if (!videos && !openings) return
    val finder = container.themeVideos
    // Looked for again after "Not this clip".
    val changes by finder.changes.collectAsState()
    val video by produceState(finder.known(item, videos, openings), item.id, videos, openings, changes) { value = finder.find(item, videos, openings) }
    val v = video ?: return
    val drift = dev.nitrate.core.themes.ClipDrift.moves(prefs)
    var shown by remember(v.url) { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(ThemeVideos.FADE_IN_MS), label = "theme video")
    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
        val show = rememberUpdatedState({ shown = true })
        val fail = rememberUpdatedState({ shown = false; scope.launch { finder.failed(item, v) } })
        androidx.compose.runtime.key(v.url) {
            AndroidView(factory = { ThemeVideoView(it, v, onShown = { show.value() }, onFailed = { fail.value() }, drift = drift) }, modifier = Modifier.fillMaxSize(), onRelease = { it.release() })
        }
        Box(Modifier.fillMaxSize().drawBehind { backdropShade(bg, strength, centred) })
    }
}
