package dev.nitrate.mobile.ui

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.android.nowMs
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.previews.Previews
import dev.nitrate.mobile.platform.ThemeVideoSurface
import dev.nitrate.mobile.platform.playsThemeVideos
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.previews_back
import dev.nitrate.mobile.ui.res.previews_details
import dev.nitrate.mobile.ui.res.previews_entry_detail
import dev.nitrate.mobile.ui.res.previews_finding
import dev.nitrate.mobile.ui.res.previews_next
import dev.nitrate.mobile.ui.res.previews_none
import dev.nitrate.mobile.ui.res.previews_none_detail
import dev.nitrate.mobile.ui.res.previews_play
import dev.nitrate.mobile.ui.res.previews_show_words
import dev.nitrate.mobile.ui.res.previews_title
import dev.nitrate.mobile.ui.res.previews_web_trailer
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/**
 * Previews on phones, tablets and desktop (docs/features/browsing.md "Previews"): the library's
 * trailers full screen with sound, one after another (app-core `PreviewsModel`). Read above, act
 * below: the title, its facts line and two lines of its description over a shade at the bottom, then
 * Play (through the guards, [AppActions.play]), Details, the web trailer where that's all there is,
 * and Next. While a trailer plays the words fade after a few seconds; a tap brings them back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PreviewsScreen(actions: AppActions) {
    val model = actions.container.previews
    DisposableEffect(model) {
        model.open()
        onDispose { model.close() }
    }
    val state by model.now.collectAsState()
    var touched by remember { mutableIntStateOf(0) }
    var touchedAt by remember { mutableStateOf(nowMs()) }
    model.hold = { nowMs() - touchedAt < Previews.STILL_MS }
    val title = state.current
    var playing by remember(state.video?.url) { mutableStateOf(false) }
    var wordsShown by remember { mutableStateOf(true) }
    LaunchedEffect(touched, playing) {
        wordsShown = true
        if (playing) { delay(WORDS_MS); wordsShown = false }
    }
    // Where trailers can't play (desktop without mpv), each title's artwork stands in.
    LaunchedEffect(state.video) { if (state.video != null && !playsThemeVideos) model.failed() }
    val wordsAlpha by animateFloatAsState(if (wordsShown) 1f else 0f, tween(600), label = "words")
    fun touch() { touched++; touchedAt = nowMs() }
    val showWords = stringResource(Res.string.previews_show_words)
    Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = showWords) { touch() },
        ) {
            if (title != null) {
                val server = actions.server
                val backdrop = server.imageUrl(title, ImageKind.BACKDROP, 1920) ?: server.imageUrl(title, ImageKind.PRIMARY, 1280)
                val pictureAlpha by animateFloatAsState(if (playing) 0f else 1f, tween(600), label = "artwork")
                backdrop?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = pictureAlpha }) }
                state.video?.takeIf { playsThemeVideos }?.let { v ->
                    ThemeVideoSurface(v, Modifier.fillMaxSize(), onShown = { playing = true }, onFailed = { model.failed() }, onEnded = { model.ended() })
                }
                Words(actions, title, Modifier.align(Alignment.BottomStart).graphicsLayer { alpha = wordsAlpha }, wordsShown, onNext = { touch(); model.next() })
            } else {
                Column(Modifier.align(Alignment.Center).padding(ScreenPadding), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(if (state.loading) Res.string.previews_finding else Res.string.previews_none),
                        style = MaterialTheme.typography.titleLarge, color = Color.White,
                    )
                    if (!state.loading) Text(stringResource(Res.string.previews_none_detail), color = Color.White.copy(alpha = 0.72f), modifier = Modifier.padding(top = 8.dp))
                }
            }
            Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(4.dp).graphicsLayer { alpha = if (title == null) 1f else wordsAlpha }, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { actions.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.previews_back), tint = Color.White) }
                Text(stringResource(Res.string.previews_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = Color.White)
            }
        }
    }
}

/** How long the words stay over a playing trailer after the last tap. */
private const val WORDS_MS = 6_000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Words(actions: AppActions, title: MediaItem, modifier: Modifier, shown: Boolean, onNext: () -> Unit) {
    val uri = LocalUriHandler.current
    val web = Previews.webTrailer(title).takeIf { !Previews.playsHere(title) }
    Box(modifier.fillMaxWidth()) {
        // Shaded only where the words sit.
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.85f)))))
        Column(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(start = ScreenPadding, end = ScreenPadding, top = 72.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val logo = actions.server.logoUrl(title)?.takeIf { LocalDisplayPrefs.current.logos }
            if (logo != null) AsyncImage(logo, title.displayTitle, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, modifier = Modifier.height(72.dp).widthIn(max = 320.dp))
            else Text(title.displayTitle, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            FactsLine(title, null)
            title.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 640.dp))
            }
            // Hidden words take no taps: the first tap only brings them back.
            if (shown) FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(Res.string.previews_play), Icons.Default.PlayArrow, primary = true, onClick = { actions.play(title, false) })
                RoundAction(Icons.Default.Info, stringResource(Res.string.previews_details), onClick = { actions.open(title) })
                if (web != null) RoundAction(Icons.Default.PlayArrow, stringResource(Res.string.previews_web_trailer), onClick = { runCatching { uri.openUri(web) } })
                RoundAction(NitrateIcons.SkipNext, stringResource(Res.string.previews_next), onClick = onNext)
            }
        }
    }
}

/** The Library tab's way in to Previews. */
@Composable
fun PreviewsEntry(actions: AppActions) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .pressable({ actions.nav.navigate(PreviewsRoute) }).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.previews_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(Res.string.previews_entry_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Default.PlayArrow, null, tint = accentColor())
    }
}
