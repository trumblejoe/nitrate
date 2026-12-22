package dev.nitrate.showviews

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.recap.CatchUp
import dev.nitrate.core.recap.CatchUpMoment
import dev.nitrate.core.recap.CatchUpReel
import dev.nitrate.core.recap.CatchUps
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/*
 * Catch up (core `recap/CatchUp`), what every app shares: which title and picture it's on, and how a
 * picture is drawn. Each app lays the page out for its own screen and input.
 */

/** Where Catch up is: the title chosen, its pictures once known, and the picture in front (it opens on the last). */
class CatchUpState internal constructor(val catchUp: CatchUp) {
    var title by mutableIntStateOf(catchUp.open)
        private set

    /** The chosen title's pictures; null while they're being found. */
    var reel by mutableStateOf<CatchUpReel?>(null)
        internal set

    /** Looked for, and there's nothing to show. */
    var nothing by mutableStateOf(false)
        internal set

    var at by mutableIntStateOf(0)
        private set

    val moment: CatchUpMoment? get() = reel?.moments?.getOrNull(at)

    fun choose(index: Int) {
        if (index == title) return
        reel = null
        nothing = false
        title = index
    }

    fun go(index: Int) { at = index.coerceIn(0, (reel?.moments?.lastIndex ?: 0).coerceAtLeast(0)) }

    internal fun found(next: CatchUpReel) {
        val first = reel == null
        reel = next
        nothing = next.moments.isEmpty()
        // The lines coming after the pictures leave the place as it is.
        if (first) go(next.moments.lastIndex)
    }
}

@Composable
fun rememberCatchUp(server: MediaServer, catchUp: CatchUp): CatchUpState {
    val state = remember(catchUp) { CatchUpState(catchUp) }
    LaunchedEffect(state, state.title) {
        runCatching { CatchUps.reel(server, catchUp.titles[state.title]).collect { state.found(it) } }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        if (state.reel == null) state.nothing = true
    }
    return state
}

/**
 * One picture of [reel] at [moment]: the server's small preview at once, and for the [large] one, a sharp
 * picture from the video itself over it where the Companion takes them (asked for once the picture has
 * been in front for a moment, so flipping past asks for nothing). With no previews made for the title,
 * the small ones come from the Companion too; with neither, the title's own artwork. Pictures the Companion
 * keeps ([CatchUpReel.kept]) come at once in both sizes.
 */
@Composable
fun CatchUpPicture(server: MediaServer, reel: CatchUpReel, moment: CatchUpMoment, modifier: Modifier = Modifier, large: Boolean = false, contentScale: ContentScale = ContentScale.Crop) {
    val item = reel.title.item
    val info = reel.trickplay
    val context = LocalPlatformContext.current
    fun request(url: String) = ImageRequest.Builder(context).data(url)
        .httpHeaders(NetworkHeaders.Builder().set("Authorization", server.authorizationHeader()).build())
    val still by produceState<String?>(null, item.id, moment.atMs, large, info == null) {
        value = null
        if (!large && info != null) return@produceState
        if (large && !reel.kept) delay(SETTLED_MS)
        value = runCatching { server.stillUrl(item.id, moment.atMs, if (large) LARGE_WIDTH else SMALL_WIDTH) }.getOrNull()
    }
    // A kept picture's small size, already there for the strip, until the large one is.
    val first by produceState<String?>(null, item.id, moment.atMs, large, reel.kept) {
        value = if (large && reel.kept) runCatching { server.stillUrl(item.id, moment.atMs, SMALL_WIDTH) }.getOrNull() else null
    }
    Box(modifier) {
        val tile = info?.tileFor(moment.atMs)
        if (info != null && tile != null) {
            // A whole sheet of previews, its one tile drawn: smaller in the strip, so a film's sheets stay light on a TV's memory.
            val url = server.trickplaySheetUrl(item.id, info, tile.sheet)
            val share = if (large) 1f else STRIP_SHARE
            val sheet = rememberAsyncImagePainter(
                remember(url, large) {
                    request(url).size((info.width * info.tileColumns * share).roundToInt(), (info.height * info.tileRows * share).roundToInt()).build()
                },
                contentScale = ContentScale.FillBounds,
            )
            Box(Modifier.fillMaxSize().drawBehind {
                // Filling the frame, the picture's own shape kept.
                val aspect = info.width.toFloat() / info.height
                val wide = size.width / size.height > aspect
                val crop = contentScale == ContentScale.Crop
                val w = if (wide == crop) size.width else size.height * aspect
                val h = w / aspect
                val left = (size.width - w) / 2
                val top = (size.height - h) / 2
                clipRect(maxOf(0f, left), maxOf(0f, top), minOf(size.width, left + w), minOf(size.height, top + h)) {
                    translate(left - tile.column * w, top - tile.row * h) {
                        with(sheet) { draw(Size(w * info.tileColumns, h * info.tileRows)) }
                    }
                }
            })
        } else {
            (server.imageUrl(item, ImageKind.PRIMARY, if (large) LARGE_WIDTH else SMALL_WIDTH) ?: server.backdropUrl(item))?.let {
                AsyncImage(it, contentDescription = null, contentScale = contentScale, modifier = Modifier.fillMaxSize())
            }
        }
        first?.let { url ->
            Image(
                rememberAsyncImagePainter(remember(url) { request(url).build() }, contentScale = contentScale),
                contentDescription = null, contentScale = contentScale, modifier = Modifier.fillMaxSize(),
            )
        }
        still?.let { url ->
            Image(
                rememberAsyncImagePainter(remember(url) { request(url).crossfade(true).build() }, contentScale = contentScale),
                contentDescription = null, contentScale = contentScale, modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private const val SETTLED_MS = 250L
private const val LARGE_WIDTH = 1280
private const val SMALL_WIDTH = 320
private const val STRIP_SHARE = 0.67f
