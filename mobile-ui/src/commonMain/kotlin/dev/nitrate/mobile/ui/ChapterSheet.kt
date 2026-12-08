package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.Chapters
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.chapter_sheet_next
import dev.nitrate.mobile.ui.res.chapter_sheet_previous
import dev.nitrate.mobile.ui.res.chapter_sheet_title
import dev.nitrate.mobile.ui.res.close
import org.jetbrains.compose.resources.stringResource

/** The title's chapters with their pictures, the one playing marked, and previous/next chapter (the phone's and the PC's players). */
@Composable
internal fun ChapterSheet(item: MediaItem, server: MediaServer, positionMs: Long, onSeek: (Long) -> Unit, onDismiss: () -> Unit) {
    val chapters = item.chapters
    val now = Chapters.current(chapters, positionMs).coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (now - 1).coerceAtLeast(0))
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.chapter_sheet_title)) },
        text = {
            LazyColumn(state = list, modifier = Modifier.heightIn(max = 440.dp)) {
                items(chapters.size) { i ->
                    val c = chapters[i]
                    Row(
                        Modifier.fillMaxWidth().clickable { onSeek(c.startMs) }.padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(
                            server.chapterImageUrl(item, i, 320), null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.08f)),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(Chapters.title(chapters, i).text(), fontWeight = if (i == now) FontWeight.Bold else null, color = if (i == now) accentColor() else Color.Unspecified)
                            Text(dev.nitrate.core.model.formatClock(c.startMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                Chapters.previous(chapters, positionMs)?.let { at -> TextButton(onClick = { onSeek(at) }) { Text(stringResource(Res.string.chapter_sheet_previous)) } }
                Chapters.next(chapters, positionMs)?.let { at -> TextButton(onClick = { onSeek(at) }) { Text(stringResource(Res.string.chapter_sheet_next)) } }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}
