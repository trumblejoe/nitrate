package dev.nitrate.tv.ui.discover

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.AppContainer
import dev.nitrate.core.discover.Discover
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.nights.Pick
import dev.nitrate.android.words.text
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.ItemMetaLine
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.rows.ImagePrefetch
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.delay

/**
 * Browse more on Tonight's picks (docs/features/partners.md "Movie night"): the rest of what fits
 * tonight's choices as a slideshow of artwork (app-core `DiscoverModel`, opened by the picks page),
 * each title's backdrops in turn, crossfading and drifting slowly closer ([Discover.moves]). Only
 * pictures Jellyfin keeps with its metadata, so no drive holding the library is woken; an episode shows
 * its show. Read above, act below: why it's here, the title, its facts line and two lines of its
 * description over a shade at the bottom, then Play (as a pick plays, [onPlay]), Details and Next. Any
 * press keeps the picture a while longer; Media Next and Previous move between titles.
 */
@Composable
fun DiscoverScreen(container: AppContainer, onPlay: (Pick) -> Unit, onDetails: (MediaItem) -> Unit) {
    val model = container.discover
    DisposableEffect(model) { onDispose { model.close() } }
    val state by model.now.collectAsState()
    var pressedAt by remember { mutableLongStateOf(0L) }
    model.hold = { System.currentTimeMillis() - pressedAt < Discover.PICTURE_MS }
    val pick = state.current
    val title = state.currentShown
    val first = remember { FocusRequester() }
    val context = LocalContext.current
    val server = container.server
    val moves = Discover.moves(LocalDisplayPrefs.current)
    Box(
        Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            pressedAt = System.currentTimeMillis()
            when (e.key) {
                Key.MediaNext -> { model.next(); true }
                Key.MediaPrevious -> { model.previous(); true }
                else -> false
            }
        },
    ) {
        if (pick != null && title != null) {
            val pictures = server.backdropUrls(title).ifEmpty { listOfNotNull(server.imageUrl(title, ImageKind.PRIMARY, 1280)) }
            val picture = pictures.getOrNull(state.picture) ?: pictures.firstOrNull()
            // The next picture, read ahead so the crossfade never shows black.
            LaunchedEffect(state.index, state.picture) {
                val nextHere = pictures.getOrNull(state.picture + 1)?.takeIf { state.picture + 1 < Discover.pictures(pictures.size) }
                val nextTitle = state.picks.getOrNull(Discover.next(state.index, state.picks.size))?.let { state.shown[it.id] }?.let { server.backdropUrls(it).firstOrNull() }
                ImagePrefetch.enqueue(context, listOf(nextHere, nextTitle), ready = true)
            }
            Crossfade(picture, animationSpec = tween(900), label = "picture") { url ->
                val zoom = remember(url) { Animatable(1f) }
                LaunchedEffect(url, moves) { if (moves) zoom.animateTo(1f + Discover.DRIFT, tween((Discover.PICTURE_MS * 1.3).toInt(), easing = LinearEasing)) }
                if (url != null) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value })
            }
            Words(container, pick, title, Modifier.align(Alignment.BottomStart), first, onPlay, onDetails, onNext = model::next)
            LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
        } else if (pick == null) {
            Text(stringResource(R.string.discover_none), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.align(Alignment.Center).padding(58.dp))
        }
    }
}

@Composable
private fun Words(container: AppContainer, pick: Pick, title: MediaItem, modifier: Modifier, first: FocusRequester, onPlay: (Pick) -> Unit, onDetails: (MediaItem) -> Unit, onNext: () -> Unit) {
    Box(modifier.fillMaxWidth()) {
        // Shaded only where the words sit.
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.85f)))))
        Column(Modifier.padding(start = 58.dp, end = 58.dp, top = 96.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(pick.why.text(), style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.8f))
            val logo = container.server.logoUrl(title)?.takeIf { LocalDisplayPrefs.current.logos }
            if (logo != null) AsyncImage(logo, title.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, modifier = Modifier.height(96.dp).widthIn(max = 420.dp))
            else Text(title.name, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            ItemMetaLine(title, withGenres = true)
            title.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 720.dp))
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { onPlay(pick) }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.discover_play)) }
                OutlinedButton(onClick = { onDetails(title) }) { Text(stringResource(R.string.discover_details)) }
                OutlinedButton(onClick = onNext) { Text(stringResource(R.string.discover_next)) }
            }
        }
    }
}
