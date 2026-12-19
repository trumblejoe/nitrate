package dev.nitrate.mobile.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import dev.nitrate.android.nowMs
import dev.nitrate.core.discover.Discover
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.nights.Pick
import dev.nitrate.android.words.text
import androidx.compose.runtime.rememberCoroutineScope
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.discover_back
import dev.nitrate.mobile.ui.res.discover_details
import dev.nitrate.mobile.ui.res.discover_keep
import dev.nitrate.mobile.ui.res.discover_next
import dev.nitrate.mobile.ui.res.discover_none
import dev.nitrate.mobile.ui.res.discover_play
import dev.nitrate.mobile.ui.res.discover_title
import org.jetbrains.compose.resources.stringResource

/**
 * Browse more on Tonight's picks, on phones, tablets and desktop (docs/features/partners.md "Movie
 * night"): the rest of what fits tonight's choices as a slideshow of artwork (app-core `DiscoverModel`,
 * opened by the picks page), each title's backdrops in turn, crossfading and drifting slowly closer
 * ([Discover.moves]). Only pictures Jellyfin keeps with its metadata, so no drive holding the library is
 * woken; an episode shows its show. Read above, act below: why it's here, the title, its facts line and
 * two lines of its description over a shade at the bottom, then Play (as a pick plays, [playPick]),
 * Details and Next. A tap keeps the picture a while longer.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscoverScreen(actions: AppActions) {
    val model = actions.container.discover
    DisposableEffect(model) { onDispose { model.close() } }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val state by model.now.collectAsState()
    var touchedAt by remember { mutableStateOf(0L) }
    model.hold = { nowMs() - touchedAt < Discover.PICTURE_MS }
    val pick = state.current
    val title = state.currentShown
    val server = actions.server
    val context = LocalPlatformContext.current
    val moves = Discover.moves(LocalDisplayPrefs.current)
    val keep = stringResource(Res.string.discover_keep)
    Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = keep) { touchedAt = nowMs() }) {
            if (pick != null && title != null) {
                val pictures = server.backdropUrls(title).ifEmpty { listOfNotNull(server.imageUrl(title, ImageKind.PRIMARY, 1280)) }
                val picture = pictures.getOrNull(state.picture) ?: pictures.firstOrNull()
                // The next picture, read ahead so the crossfade never shows black.
                LaunchedEffect(state.index, state.picture) {
                    val nextHere = pictures.getOrNull(state.picture + 1)?.takeIf { state.picture + 1 < Discover.pictures(pictures.size) }
                    val nextTitle = state.picks.getOrNull(Discover.next(state.index, state.picks.size))?.let { state.shown[it.id] }?.let { server.backdropUrls(it).firstOrNull() }
                    val loader = SingletonImageLoader.get(context)
                    listOfNotNull(nextHere, nextTitle).forEach { loader.enqueue(ImageRequest.Builder(context).data(it).build()) }
                }
                Crossfade(picture, animationSpec = tween(900), label = "picture") { url ->
                    val zoom = remember(url) { Animatable(1f) }
                    LaunchedEffect(url, moves) { if (moves) zoom.animateTo(1f + Discover.DRIFT, tween((Discover.PICTURE_MS * 1.3).toInt(), easing = LinearEasing)) }
                    if (url != null) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value })
                }
                Words(actions, pick, title, error, Modifier.align(Alignment.BottomStart), onPlay = { playPick(actions, pick, scope) { error = it } }, onNext = { touchedAt = nowMs(); error = null; model.next() })
            } else if (pick == null) {
                Text(
                    stringResource(Res.string.discover_none),
                    style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.align(Alignment.Center).padding(ScreenPadding),
                )
            }
            Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { actions.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.discover_back), tint = Color.White) }
                Text(stringResource(Res.string.discover_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = Color.White)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Words(actions: AppActions, pick: Pick, title: MediaItem, error: String?, modifier: Modifier, onPlay: () -> Unit, onNext: () -> Unit) {
    Box(modifier.fillMaxWidth()) {
        // Shaded only where the words sit.
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.85f)))))
        Column(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(start = ScreenPadding, end = ScreenPadding, top = 72.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(pick.why.text(), style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.8f))
            val logo = actions.server.logoUrl(title)?.takeIf { LocalDisplayPrefs.current.logos }
            if (logo != null) AsyncImage(logo, title.displayTitle, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, modifier = Modifier.height(72.dp).widthIn(max = 320.dp))
            else Text(title.displayTitle, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            FactsLine(title, null)
            title.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 640.dp))
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(Res.string.discover_play), Icons.Default.PlayArrow, primary = true, onClick = onPlay)
                RoundAction(Icons.Default.Info, stringResource(Res.string.discover_details), onClick = { actions.open(title) })
                RoundAction(NitrateIcons.SkipNext, stringResource(Res.string.discover_next), onClick = onNext)
            }
        }
    }
}
