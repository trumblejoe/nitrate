package dev.nitrate.mobile.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.themes.ThemeVideos
import dev.nitrate.mobile.platform.ThemeVideoSurface
import dev.nitrate.mobile.platform.playsThemeVideos

/**
 * [item]'s theme video over the details page's artwork (core `themes/ThemeVideos`; off unless chosen):
 * silent and looping, fading in once its first frame is drawn, darkening to [ground] at its foot like
 * the artwork; nothing shows (and nothing is asked) while it's off, on a platform without it, or when
 * the title has none.
 */
@Composable
internal fun ThemeVideoLayer(actions: AppActions, item: MediaItem, ground: Color, modifier: Modifier = Modifier) {
    if (!playsThemeVideos || !ThemeVideos.wanted(LocalDisplayPrefs.current, item)) return
    val finder = actions.container.themeVideos
    val video by produceState(finder.known(item.id), item.id) { value = finder.get(item.id) }
    val v = video ?: return
    var shown by remember(v.url) { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(ThemeVideos.FADE_IN_MS), label = "theme video")
    Box(modifier.graphicsLayer { this.alpha = alpha }) {
        ThemeVideoSurface(v, Modifier.fillMaxSize(), onShown = { shown = true }, onFailed = { shown = false })
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to ground)))
    }
}
