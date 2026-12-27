package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.text
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSegment
import dev.nitrate.core.playback.SmallPicture
import dev.nitrate.core.plugins.PlaybackControls
import dev.nitrate.core.writing.story.Scene
import dev.nitrate.mobile.ui.res.*
import dev.nitrate.mobile.ui.res.Res
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/**
 * Over the small picture while writing: a tap pauses and plays (paused shows the play mark), and one
 * thing at a time along the bottom: what plays next, counting down ([nextSeconds]) with a way to
 * stop it, else [skip], else a scene in the credits ([offer]).
 */
@Composable
fun BoxScope.SmallPictureOverlay(
    controls: PlaybackControls,
    next: MediaItem?, nextSeconds: Int?, onPlayNext: () -> Unit, onHideNext: () -> Unit, onCountdownEnd: () -> Unit,
    skip: MediaSegment?, onSkip: (MediaSegment) -> Unit,
    offer: Pair<String, () -> Unit>? = null,
    error: String? = null,
    /** After a tap, e.g. to hand the keys back to the script. */
    onTapped: () -> Unit = {},
) {
    var playing by remember { mutableStateOf(controls.isPlaying) }
    LaunchedEffect(controls) { while (true) { delay(500); playing = controls.isPlaying } }
    val label = stringResource(if (playing) Res.string.writing_picture_pause else Res.string.writing_picture_play)
    Box(
        Modifier.matchParentSize().background(Color.Black.copy(alpha = if (playing) 0.004f else 0.35f))
            .clickable(onClickLabel = label) { controls.togglePlay(); playing = !playing; onTapped() },
        Alignment.Center,
    ) {
        Icon(Icons.Default.PlayArrow, label, tint = Color.White.copy(alpha = if (playing || error != null) 0f else 1f), modifier = Modifier.size(40.dp))
    }
    if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall, maxLines = 4, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.8f)).padding(6.dp))
    val bottom = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
    when {
        next != null -> {
            var left by remember(next.id) { mutableIntStateOf(nextSeconds ?: 0) }
            LaunchedEffect(next.id) {
                if (nextSeconds == null) return@LaunchedEffect
                while (left > 0) { delay(1_000); left-- }
                onCountdownEnd()
            }
            Row(bottom, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                PicturePill(if (nextSeconds != null) stringResource(Res.string.writing_picture_next_in, left) else stringResource(Res.string.writing_picture_next), onPlayNext)
                Box(Modifier.size(32.dp).clip(pillShape()).background(Color.White).clickable(onClick = onHideNext), Alignment.Center) {
                    Icon(Icons.Default.Close, stringResource(Res.string.writing_picture_keep), tint = Color.Black, modifier = Modifier.size(18.dp))
                }
            }
        }
        skip != null -> PicturePill(skip.kind.skipLabel.text(), { onSkip(skip) }, bottom)
        offer != null -> PicturePill(offer.first, offer.second, bottom)
    }
}

@Composable
private fun PicturePill(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.height(32.dp).clip(pillShape()).background(Color.White).clickable(onClick = onClick).padding(horizontal = 12.dp), Alignment.Center) {
        Text(label, color = Color.Black, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** The title playing and how far in it is; the clock redraws only this. */
@Composable
private fun PlayingLine(playback: PlaybackControls, modifier: Modifier = Modifier) {
    val item = playback.item ?: return
    var at by remember { mutableLongStateOf(playback.positionMs) }
    LaunchedEffect(playback) { while (true) { at = playback.positionMs; delay(1_000) } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(item.displayTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val total = item.runtimeMs?.takeIf { it > 0 }
        val time = if (total != null) stringResource(Res.string.writing_picture_time, previewTime(at), previewTime(total)) else previewTime(at)
        Text(
            listOfNotNull(item.episodeLabel?.substringBefore(" · "), time).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
        if (total != null) LinearProgressIndicator(progress = { (at.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(3.dp), drawStopIndicator = {})
    }
}

/** Along the top of an upright or narrow window: the picture's place, what's playing and Save this moment. */
@Composable
internal fun PictureStrip(spot: SmallPicture, playback: PlaybackControls?, onSaveMoment: (MediaItem) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(spot.height.dp + PICTURE_GAP * 2).padding(start = PICTURE_GAP * 2 + spot.width.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (playback != null) PlayingLine(playback, Modifier.weight(1f))
        playback?.item?.let { playing ->
            androidx.compose.material3.IconButton(onClick = { onSaveMoment(playing) }) { Icon(NitrateIcons.Bookmark, stringResource(Res.string.writing_screen_save_moment)) }
        }
    }
}

/** Down the right of a wide window, under the picture's place: what's playing, Save this moment and the scenes. */
@Composable
internal fun PictureColumn(spot: SmallPicture, playback: PlaybackControls?, scenes: List<Scene>, cursor: Int, onSaveMoment: (MediaItem) -> Unit, onScene: (Scene) -> Unit) {
    Column(
        Modifier.width(spot.width.dp + PICTURE_GAP * 2).fillMaxHeight().padding(start = PICTURE_GAP, top = spot.height.dp + PICTURE_GAP * 2, end = PICTURE_GAP),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (playback != null) PlayingLine(playback, Modifier.fillMaxWidth())
        playback?.item?.let { playing -> OutlinedButton(onClick = { onSaveMoment(playing) }) { Text(stringResource(Res.string.writing_screen_save_moment)) } }
        if (scenes.isNotEmpty()) {
            val current = scenes.indexOfLast { it.start <= cursor }
            val list = rememberLazyListState()
            LaunchedEffect(current) { list.scrollToItem((current - 1).coerceAtLeast(0)) }
            Text(stringResource(Res.string.writing_screen_tab_scenes), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.weight(1f), state = list) {
                itemsIndexed(scenes) { i, scene ->
                    Text(
                        stringResource(Res.string.writing_picture_scene, scene.index + 1, scene.heading),
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (i == current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                            .background(if (i == current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .clickable { onScene(scene) }.padding(horizontal = 10.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}
