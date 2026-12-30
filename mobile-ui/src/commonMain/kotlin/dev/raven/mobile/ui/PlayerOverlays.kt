package dev.raven.mobile.ui

import dev.raven.android.words.text
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import dev.raven.core.MediaServer
import dev.raven.core.model.MediaItem
import dev.raven.core.model.MediaSegment
import dev.raven.core.model.TrickplayInfo
import dev.raven.core.model.formatClock
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.player_overlays_brightness
import dev.raven.mobile.ui.res.player_overlays_buffering
import dev.raven.mobile.ui.res.player_overlays_cannot_skip
import dev.raven.mobile.ui.res.player_overlays_fill
import dev.raven.mobile.ui.res.player_overlays_fit
import dev.raven.mobile.ui.res.player_overlays_go_back
import dev.raven.mobile.ui.res.player_overlays_hide
import dev.raven.mobile.ui.res.player_overlays_keep_watching
import dev.raven.mobile.ui.res.player_overlays_last_pressed
import dev.raven.mobile.ui.res.player_overlays_last_pressed_unmarks
import dev.raven.mobile.ui.res.player_overlays_lower_to
import dev.raven.mobile.ui.res.player_overlays_not_now
import dev.raven.mobile.ui.res.player_overlays_play_now
import dev.raven.mobile.ui.res.player_overlays_repackage
import dev.raven.mobile.ui.res.player_overlays_set_middle
import dev.raven.mobile.ui.res.player_overlays_skip_to_it
import dev.raven.mobile.ui.res.player_overlays_still_watching
import dev.raven.mobile.ui.res.player_overlays_stop
import dev.raven.mobile.ui.res.player_overlays_up_next
import dev.raven.mobile.ui.res.player_overlays_volume
import dev.raven.mobile.ui.res.player_overlays_watch_credits
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

/** What a gesture just did, shown briefly in the middle or at the side of the picture. */
sealed interface GestureFeedback {
    data class Seek(val totalMs: Long) : GestureFeedback
    data class Level(val brightness: Boolean, val level: Float) : GestureFeedback
    data class Zoom(val fill: Boolean) : GestureFeedback
}

@Composable
fun BoxScope.GestureFeedbackView(feedback: GestureFeedback?, onMiddle: (brightness: Boolean) -> Unit = {}) {
    when (feedback) {
        null -> Unit
        is GestureFeedback.Seek -> {
            // A soft half-moon on the side that was tapped, with the running total.
            val forward = feedback.totalMs > 0
            Box(
                Modifier.align(if (forward) Alignment.CenterEnd else Alignment.CenterStart).fillMaxHeight().fillMaxWidth(0.3f)
                    .clip(if (forward) RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50) else RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50))
                    .background(Color.White.copy(alpha = 0.12f)),
                Alignment.Center,
            ) {
                Text((if (forward) "+" else "−") + "${kotlin.math.abs(feedback.totalMs) / 1000}s", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
            }
        }
        is GestureFeedback.Level -> Column(
            Modifier.align(Alignment.Center).clip(pillShape()).background(Color(0xCC000000)).padding(horizontal = 22.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(if (feedback.brightness) stringResource(Res.string.player_overlays_brightness) else stringResource(Res.string.player_overlays_volume), color = Color.White, style = MaterialTheme.typography.labelLarge)
            Box(Modifier.padding(top = 10.dp).width(160.dp).height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
                Box(Modifier.fillMaxWidth(feedback.level).height(6.dp).background(accentColor()))
            }
            Text("${(feedback.level * 100).roundToInt()}%", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
            // A big target back to the middle, for after an overshoot.
            if (kotlin.math.abs(feedback.level - 0.5f) > 0.05f) {
                androidx.compose.material3.FilledTonalButton(
                    onClick = { onMiddle(feedback.brightness) },
                    modifier = Modifier.padding(top = 12.dp).heightIn(min = 48.dp),
                ) { Text(stringResource(Res.string.player_overlays_set_middle)) }
            }
        }
        is GestureFeedback.Zoom -> Text(
            if (feedback.fill) stringResource(Res.string.player_overlays_fill) else stringResource(Res.string.player_overlays_fit),
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.align(Alignment.Center).clip(pillShape()).background(Color(0xCC000000)).padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
}

/** "Skip intro" / "Skip credits" in the corner while a segment plays. */
@Composable
fun BoxScope.SkipButton(segment: MediaSegment?, onSkip: (MediaSegment) -> Unit) {
    AnimatedVisibility(
        segment != null,
        enter = slideInHorizontally { it / 2 } + fadeIn(),
        exit = slideOutHorizontally { it / 2 } + fadeOut(),
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 96.dp),
    ) {
        val s = segment ?: return@AnimatedVisibility
        Row(
            Modifier.clip(pillShape()).background(Color.White).pressable({ onSkip(s) }).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(s.kind.skipLabel.text(), color = Color.Black, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Default.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * It kept buffering: "Lower the quality" in the corner ([toBps] null hides it). The press plays on
 * from here at that quality for this title; ✕ puts it aside (it comes back if the buffering does).
 */
@Composable
fun BoxScope.LowerQualityPrompt(toBps: Int?, onLower: (Int) -> Unit, onDismiss: () -> Unit, headline: String = stringResource(Res.string.player_overlays_buffering)) {
    AnimatedVisibility(
        toBps != null,
        enter = slideInHorizontally { it / 2 } + fadeIn(),
        exit = slideOutHorizontally { it / 2 } + fadeOut(),
        modifier = Modifier.align(Alignment.BottomEnd).padding(start = 16.dp, end = 16.dp, bottom = 96.dp),
    ) {
        val to = toBps ?: return@AnimatedVisibility
        Row(
            Modifier.clip(pillShape()).background(scrim(0.9f)).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(headline, color = Color.White, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(Res.string.player_overlays_lower_to, dev.raven.core.playback.formatBitrate(to).text()),
                color = Color.Black, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                modifier = Modifier.clip(pillShape()).background(Color.White).pressable({ onLower(to) }).padding(horizontal = 16.dp, vertical = 10.dp),
            )
            androidx.compose.material3.IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, stringResource(Res.string.player_overlays_not_now), tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * A skip in a file that can't be skipped through (no index where the player looks): "Repackage" in
 * the corner ([show] false hides it). The press has the server pass the same picture and sound on
 * in a stream that can be skipped, for this title; ✕ puts it aside until the next skip.
 */
@Composable
fun BoxScope.RepackagePrompt(show: Boolean, onRepackage: () -> Unit, onDismiss: () -> Unit) {
    AnimatedVisibility(
        show,
        enter = slideInHorizontally { it / 2 } + fadeIn(),
        exit = slideOutHorizontally { it / 2 } + fadeOut(),
        modifier = Modifier.align(Alignment.BottomEnd).padding(start = 16.dp, end = 16.dp, bottom = 96.dp),
    ) {
        Row(
            Modifier.clip(pillShape()).background(scrim(0.9f)).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.player_overlays_cannot_skip), color = Color.White, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(Res.string.player_overlays_repackage),
                color = Color.Black, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                modifier = Modifier.clip(pillShape()).background(Color.White).pressable(onRepackage).padding(horizontal = 16.dp, vertical = 10.dp),
            )
            androidx.compose.material3.IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, stringResource(Res.string.player_overlays_not_now), tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * The picture plainly stuttering in a picture decoded here ([dev.raven.core.playback.StutterOffer];
 * null hides it): why, then "Convert this time" and the lasting fix ("Always convert H.264 4:2:2 and
 * 4:4:4"); ✕ puts it aside for this title.
 */
@Composable
fun BoxScope.StutterPrompt(offer: dev.raven.core.playback.StutterOffer?, onFix: (dev.raven.core.playback.PlaybackFix) -> Unit, onDismiss: () -> Unit) {
    AnimatedVisibility(
        offer != null,
        enter = slideInHorizontally { it / 2 } + fadeIn(),
        exit = slideOutHorizontally { it / 2 } + fadeOut(),
        modifier = Modifier.align(Alignment.BottomEnd).padding(start = 16.dp, end = 16.dp, bottom = 96.dp),
    ) {
        val o = offer ?: return@AnimatedVisibility
        androidx.compose.foundation.layout.Column(
            Modifier.widthIn(max = 520.dp).clip(RoundedCornerShape(20.dp)).background(scrim(0.9f)).padding(start = 18.dp, end = 6.dp, top = 10.dp, bottom = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Text(o.headline.text(), color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f).padding(top = 4.dp))
                androidx.compose.material3.IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, stringResource(Res.string.player_overlays_not_now), tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
            Row(Modifier.padding(top = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                listOfNotNull(o.now, o.always).forEachIndexed { i, fix ->
                    if (i > 0) Spacer(Modifier.width(8.dp))
                    Text(
                        fix.label.text(),
                        color = Color.Black, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, maxLines = 2,
                        modifier = Modifier.weight(1f, fill = false).clip(pillShape()).background(Color.White).pressable({ onFix(fix) }).padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

/**
 * The next episode's card with a countdown ring; plays it when the ring completes.
 * [seconds] counts down from when the card appears; null (the next film in a collection) waits
 * for "Play now", since a film can have scenes during its credits.
 */
@Composable
fun BoxScope.UpNextCard(
    next: MediaItem, server: MediaServer, seconds: Int?, onPlay: () -> Unit, onHide: () -> Unit, onCountdownEnd: () -> Unit = onPlay,
    /** The playlist whose order this follows ("Next in Kids Bedtime"); null: the show's (or the collection's). */
    playlist: String? = null,
) {
    // Spoiler-safe: an episode not seen yet shows as "S1:E5", blurred.
    @Suppress("NAME_SHADOWING") val next = spoilerSafe(next)
    var left by androidx.compose.runtime.remember(next.id) { mutableIntStateOf(seconds ?: 0) }
    LaunchedEffect(next.id) {
        if (seconds == null) return@LaunchedEffect
        while (left > 0) {
            delay(1_000)
            left--
        }
        onCountdownEnd()
    }
    val accent = accentColor()
    androidx.compose.animation.AnimatedVisibility(true, enter = slideInHorizontally { it } + fadeIn(), modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 88.dp)) {
        Row(
            Modifier.width(380.dp).clip(MaterialTheme.shapes.large).background(scrim(0.9f))
                .border(1.dp, Color.White.copy(alpha = 0.1f), MaterialTheme.shapes.large).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(150.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(Color.DarkGray).pressable(onPlay), Alignment.Center) {
                server.cardImage(next, CardShape.WIDE, 240)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(next)) }
                Box(Modifier.fillMaxSize().background(Color(0x55000000)))
                // Countdown ring around a play icon.
                Canvas(Modifier.size(46.dp)) {
                    val stroke = 4.dp.toPx()
                    drawCircle(Color.White.copy(alpha = 0.25f), style = Stroke(stroke))
                    if (seconds != null) drawArc(accent, -90f, 360f * left / seconds, false, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Icon(Icons.Default.PlayArrow, stringResource(Res.string.player_overlays_play_now), tint = Color.White)
            }
            Column(Modifier.padding(start = 14.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(dev.raven.core.playlists.upNextHeading(seconds?.let { left }, playlist, next).text().uppercase(), color = accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text(next.episodeLabel ?: (next.name + (next.productionYear?.let { " ($it)" } ?: "")), color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    Text(stringResource(Res.string.player_overlays_play_now), color = contentOn(accent), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(pillShape()).background(accent).pressable(onPlay).padding(horizontal = 12.dp, vertical = 6.dp))
                    Text(stringResource(Res.string.player_overlays_hide), color = Color.White, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clip(pillShape()).background(Color.White.copy(alpha = 0.14f)).pressable(onHide).padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
        }
    }
}

/** A frame preview above the seek bar while scrubbing, from the server's trickplay sheets. */
@Composable
fun BoxScope.TrickplayPreview(server: MediaServer, itemId: String, info: TrickplayInfo?, positionMs: Long, x: Float, barTop: Float) {
    val density = LocalDensity.current
    val width = 200.dp
    val widthPx = with(density) { width.toPx() }
    val tile = info?.tileFor(positionMs)
    val sheet = tile?.let { rememberTrickplaySheet(server, server.trickplaySheetUrl(itemId, info, it.sheet)) }
    val heightPx = if (info != null) widthPx * info.height / info.width else 0f
    // Kept whole at both ends of the bar, once how much room there is has been measured.
    var room by remember { mutableStateOf(0) }
    Spacer(Modifier.matchParentSize().onSizeChanged { room = it.width })
    val edge = with(density) { 8.dp.toPx() }
    val left = (x - widthPx / 2).coerceAtMost(if (room > 0) room - widthPx - edge else Float.MAX_VALUE).coerceAtLeast(edge)
    val top = barTop - heightPx - with(density) { 36.dp.toPx() }
    Column(Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }, horizontalAlignment = Alignment.CenterHorizontally) {
        if (info != null && tile != null) {
            Canvas(
                Modifier.width(width).aspectRatio(info.width.toFloat() / info.height).clip(MaterialTheme.shapes.small)
                    .background(Color.Black).border(2.dp, Color.White, MaterialTheme.shapes.small),
            ) {
                sheet?.let { img ->
                    drawImage(img, srcOffset = IntOffset(tile.column * info.width, tile.row * info.height), srcSize = IntSize(info.width, info.height),
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                }
            }
        }
        Text(formatClock(positionMs), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(top = 6.dp).clip(MaterialTheme.shapes.small).background(Color(0xCC000000)).padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

/** One trickplay sheet as a bitmap (sheets need the auth header, so they go through Coil by hand). */
@Composable
private fun rememberTrickplaySheet(server: MediaServer, url: String): ImageBitmap? {
    val context = coil3.compose.LocalPlatformContext.current
    val cache = remember { HashMap<String, ImageBitmap>() }
    val state = produceState(cache[url], url) {
        cache[url]?.let { value = it; return@produceState }
        val request = dev.raven.mobile.platform.softwareImage(ImageRequest.Builder(context).data(url))
            .httpHeaders(NetworkHeaders.Builder().set("Authorization", server.authorizationHeader()).build())
            .build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return@produceState
        value = dev.raven.mobile.platform.toImageBitmap(result.image).also { cache[url] = it }
    }
    return state.value
}

/**
 * A scene during or after the credits: "Skipped the credits" with "Watch credits" (undo), the
 * scene offered with "Skip to it", or a heads-up to stay. Goes away by itself after a while.
 */
@Composable
fun BoxScope.CreditSceneBanner(action: dev.raven.core.playback.CreditSkipper.Action?, onAct: (dev.raven.core.playback.CreditSkipper.Action) -> Unit, onDone: () -> Unit) {
    LaunchedEffect(action) {
        if (action == null) return@LaunchedEffect
        delay(if (action is dev.raven.core.playback.CreditSkipper.Action.HeadsUp) 6_000 else 10_000)
        onDone()
    }
    AnimatedVisibility(
        action != null,
        enter = slideInHorizontally { -it / 2 } + fadeIn(),
        exit = slideOutHorizontally { -it / 2 } + fadeOut(),
        modifier = Modifier.align(Alignment.BottomStart).padding(start = 32.dp, bottom = 96.dp),
    ) {
        val a = action ?: return@AnimatedVisibility
        val button = when (a) {
            is dev.raven.core.playback.CreditSkipper.Action.Skip -> stringResource(Res.string.player_overlays_watch_credits)
            is dev.raven.core.playback.CreditSkipper.Action.Offer -> stringResource(Res.string.player_overlays_skip_to_it)
            is dev.raven.core.playback.CreditSkipper.Action.HeadsUp -> null
        }
        Row(
            Modifier.clip(pillShape()).background(scrim(0.9f)).border(1.dp, Color.White.copy(alpha = 0.1f), pillShape())
                .padding(start = 18.dp, end = if (button != null) 6.dp else 18.dp, top = 6.dp, bottom = 6.dp).heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(dev.raven.core.playback.CreditSkipper.message(a).text(), color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 2)
            if (button != null) {
                Spacer(Modifier.width(12.dp))
                Text(
                    button, color = Color.Black, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(pillShape()).background(Color.White).pressable({ onAct(a); onDone() }).padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
}

/**
 * "Still watching?": episodes have played on with nothing pressed, so the next one waits. Keep
 * watching, go back to where the last press was (undoing what played since), or stop. No answer
 * for a while: back to the last press, and stop.
 */
@Composable
fun StillWatchingPrompt(
    next: MediaItem,
    rewind: dev.raven.core.playback.StillWatching.Rewind?,
    onKeepWatching: () -> Unit,
    onGoBack: () -> Unit,
    onStop: () -> Unit,
    onNoAnswer: () -> Unit,
) {
    LaunchedEffect(next.id) {
        delay(dev.raven.core.playback.StillWatching.PROMPT_MS)
        onNoAnswer()
    }
    RavenDialog(
        onDismissRequest = {},
        title = { Text(stringResource(Res.string.player_overlays_still_watching)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.player_overlays_up_next, next.displayTitle) + (if (next.isEpisode) " · S${next.seasonNumber ?: "?"}:E${next.indexNumber ?: "?"}" else ""))
                if (rewind != null) Text(
                    if (rewind.unwatch.isNotEmpty()) stringResource(Res.string.player_overlays_last_pressed_unmarks, dev.raven.core.model.formatClock(rewind.back.positionMs))
                    else stringResource(Res.string.player_overlays_last_pressed, dev.raven.core.model.formatClock(rewind.back.positionMs)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onKeepWatching) { Text(stringResource(Res.string.player_overlays_keep_watching)) } },
        dismissButton = {
            Row {
                if (rewind != null) androidx.compose.material3.TextButton(onClick = onGoBack) { Text(stringResource(Res.string.player_overlays_go_back)) }
                androidx.compose.material3.TextButton(onClick = onStop) { Text(stringResource(Res.string.player_overlays_stop)) }
            }
        },
    )
}

