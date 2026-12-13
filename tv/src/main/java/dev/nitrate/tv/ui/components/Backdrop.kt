package dev.nitrate.tv.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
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

/** One picture in a [HeldCrossfade], at its own strength. */
private class Faded(val url: String, start: Float) { val alpha = Animatable(start) }

/**
 * A cross-fade that keeps the picture showing until the next one has loaded, then fades the new one
 * in over it (a plain Crossfade fades the old one out while the new is still empty, so the page
 * flashes black between titles whose pictures aren't cached yet). Moving on mid-fade leaves what's on
 * screen exactly as it is, half-faded picture included, and fades the next one in over all of it
 * (dropping or finishing the half-faded one made the pictures jump at a second quick press); what's
 * underneath goes once a picture is fully in. Going to no picture fades everything out. [layer] draws
 * one picture with the modifier it's given and calls its `loaded` once its picture is there (or failed).
 */
@Composable
internal fun HeldCrossfade(url: String?, modifier: Modifier, durationMs: Int = 400, layer: @Composable (String, () -> Unit, Modifier) -> Unit) {
    // Bottom to top; the first picture is simply there.
    val stack = remember { androidx.compose.runtime.mutableStateListOf<Faded>().apply { url?.let { add(Faded(it, 1f)) } } }
    val loaded = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val wanted = url != null && loaded[url] == true
    LaunchedEffect(url, wanted) {
        if (url == null) {
            kotlinx.coroutines.coroutineScope { stack.toList().forEach { f -> launch { f.alpha.animateTo(0f, tween(durationMs)) } } }
            stack.clear()
            return@LaunchedEffect
        }
        val top = stack.lastOrNull()
        val coming = if (top?.url == url) top else {
            if (!wanted) return@LaunchedEffect
            // At most three at once: the one least seen goes (they're full-screen pictures, each one a cost).
            while (stack.size >= 3) stack.remove(stack.minBy { seen(stack, it) })
            Faded(url, 0f).also { stack.add(it) }
        }
        coming.alpha.animateTo(1f, tween((durationMs * (1f - coming.alpha.value)).toInt().coerceAtLeast(1)))
        // Fully in: nothing under it shows any more.
        stack.retainAll { it === coming }
        loaded.keys.retainAll { it == url }
    }
    Box(modifier) {
        stack.forEach { f ->
            key(f) { layer(f.url, { loaded[f.url] = true }, Modifier.graphicsLayer { alpha = f.alpha.value }) }
        }
        // The next picture, loading unseen until it's ready to fade in.
        if (url != null && stack.lastOrNull()?.url != url) key(url) {
            layer(url, { loaded[url] = true }, Modifier.graphicsLayer { alpha = 0f })
        }
    }
}

/** How much of [f] shows through the pictures over it. */
private fun seen(stack: List<Faded>, f: Faded): Float {
    var share = f.alpha.value
    for (i in stack.indexOf(f) + 1 until stack.size) share *= 1f - stack[i].alpha.value
    return share
}
