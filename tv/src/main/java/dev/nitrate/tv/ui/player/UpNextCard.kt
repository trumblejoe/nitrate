package dev.nitrate.tv.ui.player

import androidx.compose.foundation.layout.fillMaxWidth
import dev.nitrate.android.words.text
import dev.nitrate.core.playlists.upNextHeading
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.MediaItem
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * What plays next, near the end: the next episode (playing by itself after [seconds]) or the
 * next film in a collection ([seconds] null: only when asked, since a film can have scenes in its
 * credits). One small strip, the same in the corner and docked in the controls' row: a thumbnail
 * that never spoils ([upNextPicture]), the heading with the countdown and the name, then Play now
 * (focus lands there as it appears, [rememberPromptFocus]) and Hide (or Back) to keep watching.
 */
@Composable
fun UpNextCard(
    next: MediaItem, server: MediaServer, seconds: Int?, onPlay: () -> Unit, onHide: () -> Unit, modifier: Modifier = Modifier, onCountdownEnd: () -> Unit = onPlay,
    /** The playlist whose order this follows ("Next in Kids Bedtime"); null: the show's next episode (or the collection's next film). */
    playlist: String? = null,
) {
    var left by remember(next.id) { mutableIntStateOf(seconds ?: 0) }
    val play = rememberPromptFocus(next.id, take = true)
    val hide = rememberPromptFocus(next.id, take = false)
    LaunchedEffect(next.id) {
        if (seconds == null) return@LaunchedEffect
        while (left > 0) {
            delay(1_000)
            left--
        }
        onCountdownEnd()
    }
    // Spoiler-safe: an episode not seen yet shows as "S1:E5", with the show's picture.
    val shownNext = dev.nitrate.tv.ui.partners.spoilerSafe(next)
    // Which order it follows, said plainly: the playlist's, the show's or the collection's.
    val heading = upNextHeading(seconds?.let { left }, playlist, next).text().uppercase()
    val name = shownNext.episodeLabel ?: (shownNext.name + (shownNext.productionYear?.let { " ($it)" } ?: ""))
    Row(
        modifier.clip(androidx.tv.material3.MaterialTheme.shapes.large).background(androidx.tv.material3.MaterialTheme.colorScheme.background.copy(alpha = 0.9f)).padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(96.dp).aspectRatio(16f / 9f).clip(androidx.tv.material3.MaterialTheme.shapes.medium).background(androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant)) {
            upNextPicture(next, shownNext.spoiler, server)?.let {
                AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.widthIn(max = 190.dp)) {
            Text(heading, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(name, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button(onClick = onPlay, modifier = play.modifier) { Text(stringResource(R.string.up_next_card_play_now)) }
        OutlinedButton(onClick = onHide, modifier = hide.modifier) { Text(stringResource(R.string.up_next_card_hide)) }
    }
}

/** Up Next over the small picture (writing beside it): the heading with its countdown above, Play now and Hide below, waiting for the remote to come to them. */
@Composable
internal fun SmallUpNext(next: MediaItem, seconds: Int?, onPlay: () -> Unit, onCountdownEnd: () -> Unit, onHide: () -> Unit, playlist: String?, modifier: Modifier = Modifier) {
    var left by remember(next.id) { mutableIntStateOf(seconds ?: 0) }
    LaunchedEffect(next.id) {
        if (seconds == null) return@LaunchedEffect
        while (left > 0) {
            delay(1_000)
            left--
        }
        onCountdownEnd()
    }
    Box(modifier) {
        Text(
            upNextHeading(seconds?.let { left }, playlist, next).text(), style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 10.dp, vertical = 6.dp),
        )
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPlay) { Text(stringResource(R.string.up_next_card_play_now)) }
            OutlinedButton(onClick = onHide, modifier = Modifier.background(Color.Black.copy(alpha = 0.7f), dev.nitrate.tv.ui.theme.pillShape())) { Text(stringResource(R.string.up_next_card_hide)) }
        }
    }
}

/**
 * Up Next's thumbnail, never a spoiler: an episode not seen yet ([spoiler]) shows its show's picture
 * (the show's backdrop, never the episode's own still or backdrop); one seen, or a film, its own
 * still or backdrop.
 */
internal fun upNextPicture(next: MediaItem, spoiler: Boolean, server: MediaServer): String? = when {
    spoiler -> server.backdropUrl(next.copy(images = next.images.copy(backdrops = emptyList())), 240)
    next.isEpisode -> server.imageUrl(next, dev.nitrate.core.model.ImageKind.PRIMARY, 240) ?: server.backdropUrl(next, 240)
    else -> server.backdropUrl(next, 240) ?: server.imageUrl(next, dev.nitrate.core.model.ImageKind.PRIMARY, 240)
}
