package dev.nitrate.tv.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.tv.material3.MaterialTheme
import coil3.compose.AsyncImage

/**
 * Full-bleed artwork with gradients so text on the left and rows at the bottom stay readable.
 * Cross-fades when [url] changes, once the new picture has loaded ([HeldCrossfade]).
 */
@Composable
fun Backdrop(url: String?, modifier: Modifier = Modifier, strength: Float = 1f, centred: Boolean = false) {
    val bg = MaterialTheme.colorScheme.background
    HeldCrossfade(url, modifier) { target, loaded, layer ->
        run {
            AsyncImage(
                model = target,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                onSuccess = { loaded() },
                onError = { loaded() },
                modifier = layer.fillMaxSize().drawWithContent {
                    drawContent()
                    // Words centred on the page (a centred details page): an even shade instead of one from the left.
                    if (centred) drawRect(bg.copy(alpha = 0.6f * strength))
                    // Held dark across the words' column (they run to about 60% of the width), so grey facts
                    // stay readable over bright skies too, then clearing over the picture's right third.
                    else drawRect(
                        Brush.horizontalGradient(
                            0f to bg.copy(alpha = 0.92f * strength),
                            0.4f to bg.copy(alpha = 0.84f * strength),
                            0.62f to bg.copy(alpha = 0.55f * strength),
                            0.82f to bg.copy(alpha = 0.12f * strength),
                            1f to Color.Transparent,
                        ),
                    )
                    drawRect(Brush.verticalGradient(0.45f to Color.Transparent, 1f to bg.copy(alpha = 0.95f)))
                },
            )
        }
    }
}

/**
 * Full-bleed artwork drawn as the screensaver draws it: centred, whole and unwashed, for pages whose
 * caption brings its own shade (`ArtCaptionShade`). Cross-fades when [url] changes, once the new picture has loaded.
 */
@Composable
fun CleanBackdrop(url: String?, modifier: Modifier = Modifier) {
    HeldCrossfade(url, modifier) { target, loaded, layer ->
        AsyncImage(model = target, contentDescription = null, contentScale = ContentScale.Crop, onSuccess = { loaded() }, onError = { loaded() }, modifier = layer.fillMaxSize())
    }
}

/**
 * A cross-fade that keeps the picture showing until the next one has loaded, then fades the new one
 * in over it (a plain Crossfade fades the old one out while the new is still empty, so the page
 * flashes black between titles whose pictures aren't cached yet). Going to no picture fades the old
 * one out. [layer] draws one picture with the modifier it's given and calls its `loaded` once its
 * picture is there (or failed).
 */
@Composable
private fun HeldCrossfade(url: String?, modifier: Modifier, durationMs: Int = 400, layer: @Composable (String, () -> Unit, Modifier) -> Unit) {
    var shown by remember { mutableStateOf(url) }
    var ready by remember { mutableStateOf<String?>(null) }
    var fadingIn by remember { mutableStateOf(false) }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(url, ready) {
        if (url == shown) return@LaunchedEffect
        if (url != null && ready != url) return@LaunchedEffect
        fade.snapTo(0f)
        fadingIn = true
        try {
            fade.animateTo(1f, tween(durationMs))
            shown = url
        } finally {
            // Moved on mid-fade: keep whichever picture was mostly showing, so it never jumps back.
            if (shown != url && fade.value > 0.5f) shown = url
            fadingIn = false
        }
    }
    Box(modifier) {
        listOfNotNull(shown, url).distinct().forEach { u ->
            key(u) {
                layer(u, { if (u == url) ready = u }, Modifier.graphicsLayer {
                    alpha = when {
                        u == shown -> if (url == null && fadingIn) 1f - fade.value else 1f
                        fadingIn -> fade.value
                        else -> 0f
                    }
                })
            }
        }
    }
}
