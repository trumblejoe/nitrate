package dev.nitrate.tv.ui.previews

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.AppContainer
import dev.nitrate.android.themes.ThemeVideoView
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.previews.Previews
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.ItemMetaLine
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.delay

/**
 * Previews (docs/features/browsing.md "Previews"): the library's trailers full screen with sound, one
 * after another (app-core `PreviewsModel`). Read above, act below: the title, its facts line and two
 * lines of its description over a shade at the bottom, then Play (through the guards, [onPlay]),
 * Details, the web trailer where that's all there is, and Next. While a trailer plays the words fade
 * after a few seconds; the next press brings them back (and does nothing else). Media Next and
 * Previous keys move between titles.
 */
@Composable
fun PreviewsScreen(container: AppContainer, onPlay: (MediaItem) -> Unit, onDetails: (MediaItem) -> Unit) {
    val model = container.previews
    DisposableEffect(model) {
        model.open()
        onDispose { model.close() }
    }
    val state by model.now.collectAsState()
    var pressedAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    model.hold = { System.currentTimeMillis() - pressedAt < Previews.STILL_MS }
    val title = state.current
    var playing by remember(state.video?.url) { mutableStateOf(false) }
    // The words fade while a trailer plays and nobody has pressed anything for a while.
    var wordsShown by remember { mutableStateOf(true) }
    LaunchedEffect(pressedAt, playing) {
        wordsShown = true
        if (playing) { delay(WORDS_MS); wordsShown = false }
    }
    val wordsAlpha by animateFloatAsState(if (wordsShown) 1f else 0f, tween(600), label = "words")
    val first = remember { FocusRequester() }
    Box(
        Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val hidden = !wordsShown
            pressedAt = System.currentTimeMillis()
            when (e.key) {
                Key.MediaNext -> { model.next(); true }
                Key.MediaPrevious -> { model.previous(); true }
                Key.Back -> false
                else -> hidden
            }
        },
    ) {
        if (title != null) {
            val backdrop = container.server.imageUrl(title, ImageKind.BACKDROP, 1920) ?: container.server.imageUrl(title, ImageKind.PRIMARY, 1280)
            val pictureAlpha by animateFloatAsState(if (playing) 0f else 1f, tween(600), label = "artwork")
            backdrop?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = pictureAlpha }) }
            state.video?.let { v ->
                val shown = rememberUpdatedState({ playing = true })
                val failed = rememberUpdatedState({ model.failed() })
                val ended = rememberUpdatedState({ model.ended() })
                androidx.compose.runtime.key(v.url) {
                    AndroidView(
                        factory = { ThemeVideoView(it, v, onShown = { shown.value() }, onFailed = { failed.value() }, onEnded = { ended.value() }) },
                        modifier = Modifier.fillMaxSize(), onRelease = { it.release() },
                    )
                }
            }
            Words(container, title, Modifier.align(Alignment.BottomStart).graphicsLayer { alpha = wordsAlpha }, first, onPlay, onDetails, onNext = model::next)
            LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
        } else {
            Column(Modifier.align(Alignment.Center).padding(58.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(if (state.loading) R.string.previews_finding else R.string.previews_none),
                    style = MaterialTheme.typography.headlineSmall,
                )
                if (!state.loading) Text(stringResource(R.string.previews_none_detail), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** How long the words stay over a playing trailer after the last press. */
private const val WORDS_MS = 6_000L

@Composable
private fun Words(container: AppContainer, title: MediaItem, modifier: Modifier, first: FocusRequester, onPlay: (MediaItem) -> Unit, onDetails: (MediaItem) -> Unit, onNext: () -> Unit) {
    val context = LocalContext.current
    val web = Previews.webTrailer(title).takeIf { !Previews.playsHere(title) }
    Box(modifier.fillMaxWidth()) {
        // Shaded only where the words sit.
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.85f)))))
        Column(Modifier.padding(start = 58.dp, end = 58.dp, top = 96.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val logo = container.server.logoUrl(title)
            if (logo != null) AsyncImage(logo, title.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, modifier = Modifier.height(96.dp).widthIn(max = 420.dp))
            else Text(title.name, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            ItemMetaLine(title, withGenres = true)
            title.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 720.dp))
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { onPlay(title) }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.previews_play)) }
                OutlinedButton(onClick = { onDetails(title) }) { Text(stringResource(R.string.previews_details)) }
                if (web != null) OutlinedButton(onClick = {
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(web))) }
                }) { Text(stringResource(R.string.previews_web_trailer)) }
                OutlinedButton(onClick = onNext) { Text(stringResource(R.string.previews_next)) }
            }
        }
    }
}
