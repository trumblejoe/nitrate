package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import coil3.compose.AsyncImage
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.music.Listening
import dev.nitrate.core.music.Repeat
import dev.nitrate.mobile.platform.rememberArtworkColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.now_playing_bookmark
import dev.nitrate.mobile.ui.res.now_playing_bookmark_at
import dev.nitrate.mobile.ui.res.now_playing_bookmarks
import dev.nitrate.mobile.ui.res.now_playing_chapter_numbered
import dev.nitrate.mobile.ui.res.now_playing_chapters
import dev.nitrate.mobile.ui.res.now_playing_download
import dev.nitrate.mobile.ui.res.now_playing_download_album
import dev.nitrate.mobile.ui.res.now_playing_download_playlist
import dev.nitrate.mobile.ui.res.now_playing_downloaded
import dev.nitrate.mobile.ui.res.now_playing_downloading
import dev.nitrate.mobile.ui.res.now_playing_keep
import dev.nitrate.mobile.ui.res.now_playing_lyrics
import dev.nitrate.mobile.ui.res.now_playing_next_chapter
import dev.nitrate.mobile.ui.res.now_playing_next_song
import dev.nitrate.mobile.ui.res.now_playing_note
import dev.nitrate.mobile.ui.res.now_playing_note_optional
import dev.nitrate.mobile.ui.res.now_playing_pause
import dev.nitrate.mobile.ui.res.now_playing_play
import dev.nitrate.mobile.ui.res.now_playing_position
import dev.nitrate.mobile.ui.res.now_playing_previous_chapter
import dev.nitrate.mobile.ui.res.now_playing_previous_song
import dev.nitrate.mobile.ui.res.now_playing_queue
import dev.nitrate.mobile.ui.res.now_playing_remove
import dev.nitrate.mobile.ui.res.now_playing_remove_bookmark
import dev.nitrate.mobile.ui.res.now_playing_remove_downloads_album
import dev.nitrate.mobile.ui.res.now_playing_remove_downloads_playlist
import dev.nitrate.mobile.ui.res.now_playing_remove_from_queue
import dev.nitrate.mobile.ui.res.now_playing_remove_text
import dev.nitrate.mobile.ui.res.now_playing_remove_title
import dev.nitrate.mobile.ui.res.now_playing_save
import dev.nitrate.mobile.ui.res.now_playing_shuffle_off
import dev.nitrate.mobile.ui.res.now_playing_shuffle_on
import dev.nitrate.mobile.ui.res.now_playing_skip
import dev.nitrate.mobile.ui.res.now_playing_sleep
import dev.nitrate.mobile.ui.res.now_playing_sleep_off
import dev.nitrate.mobile.ui.res.now_playing_speed
import dev.nitrate.mobile.ui.res.now_playing_title
import dev.nitrate.mobile.ui.res.now_playing_up_next
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The listening player's full screen. */
@Serializable object NowPlayingRoute

/** Where the listening player is in its song, read often enough for a progress bar. */
@Composable
private fun rememberPosition(listening: Listening): Long {
    val position by produceState(listening.positionMs(), listening) {
        while (true) { value = listening.positionMs(); delay(500) }
    }
    return position
}

/**
 * The song playing, above the nav pill wherever you are: its cover, title and artist, play/pause
 * and next, a thin line for how far through. A tap opens Now Playing.
 */
@Composable
fun MiniPlayer(actions: AppActions, modifier: Modifier = Modifier, onShown: (Boolean) -> Unit = {}, player: Listening? = actions.container.listening) {
    val listening = player ?: return
    val state by listening.state.collectAsState()
    androidx.compose.runtime.LaunchedEffect(state.active) { onShown(state.active) }
    val song = state.current ?: return
    val position = rememberPosition(listening)
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .pressable({ actions.nav.navigate(NowPlayingRoute) }),
    ) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.fillMaxHeight().aspectRatio(1f).clip(MaterialTheme.shapes.small).background(Color.White.copy(alpha = 0.08f))) {
                actions.server.imageUrl(song, ImageKind.PRIMARY, 160)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(song.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artists.joinToString(", ").ifEmpty { song.album ?: "" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = listening::toggle) {
                if (state.playing) Icon(NitrateIcons.Pause, stringResource(Res.string.now_playing_pause)) else Icon(Icons.Default.PlayArrow, stringResource(Res.string.now_playing_play))
            }
            IconButton(onClick = listening::next, enabled = state.index < state.queue.lastIndex || state.repeat != Repeat.OFF) { Icon(NitrateIcons.SkipNext, stringResource(Res.string.now_playing_next_song)) }
        }
        val fraction = if (state.durationMs > 0) (position.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
        Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.1f))) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(accentColor()))
        }
    }
}

/** Now Playing: the cover large, the song, a seek bar, the controls, then the queue or the lyrics. */
@Composable
fun NowPlayingScreen(
    actions: AppActions, onBack: () -> Unit, player: Listening? = actions.container.listening,
    bookmarkStore: dev.nitrate.core.music.BookmarkStore = actions.container.bookmarks,
) {
    val listening = player ?: return onBack()
    val state by listening.state.collectAsState()
    val song = state.current
    if (song == null) {
        androidx.compose.runtime.LaunchedEffect(Unit) { onBack() }
        return
    }
    val position = rememberPosition(listening)
    var lyricsShown by remember { mutableStateOf(false) }
    val lyrics by produceState<dev.nitrate.core.music.Lyrics?>(null, song.id) { value = runCatching { actions.server.lyrics(song.id) }.getOrNull() }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val book = dev.nitrate.core.music.Audiobooks.isBook(song)
    // A book's bookmarks (synced, the same on every device), and the one whose note is being written.
    val marks by remember(song.id) { bookmarkStore.bookmarks(song.id) }.collectAsState(emptyList())
    var noting by remember { mutableStateOf<dev.nitrate.core.music.Bookmark?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun saveMarks(list: List<dev.nitrate.core.music.Bookmark>) { scope.launch { bookmarkStore.save(song.id, list) } }
    noting?.let { mark ->
        var note by remember(mark.id) { mutableStateOf(mark.note) }
        NitrateDialog(
            onDismissRequest = { noting = null },
            title = { Text(stringResource(Res.string.now_playing_bookmark_at, dev.nitrate.core.music.Bookmarks.place(mark, song.chapters).text())) },
            text = { androidx.compose.material3.OutlinedTextField(note, { note = it }, label = { Text(stringResource(Res.string.now_playing_note_optional)) }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { saveMarks(dev.nitrate.core.music.Bookmarks.edit(marks, mark.id, note)); noting = null }) { Text(stringResource(Res.string.now_playing_save)) } },
            dismissButton = { TextButton(onClick = { noting = null }) { Text(stringResource(Res.string.now_playing_skip)) } },
        )
    }
    val tint by rememberArtworkColor(actions.server.imageUrl(song, ImageKind.PRIMARY, 300))
    TintedBackdrop(tint) {
        LazyColumn(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.Default.Close, stringResource(Res.string.close)) }
                    Text(stringResource(Res.string.now_playing_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (lyrics != null) TextButton(onClick = { lyricsShown = !lyricsShown }) { Text(if (lyricsShown) stringResource(Res.string.now_playing_queue) else stringResource(Res.string.now_playing_lyrics)) }
                }
            }
            item {
                Box(
                    Modifier.padding(horizontal = 32.dp, vertical = 12.dp).widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f)
                        .clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.06f)),
                ) {
                    actions.server.imageUrl(song, ImageKind.PRIMARY, 900)?.let { AsyncImage(it, song.album ?: song.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
            }
            item {
                Column(Modifier.padding(horizontal = ScreenPadding).widthIn(max = 520.dp).fillMaxWidth()) {
                    Text(song.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(song.artists.joinToString(", ").ifEmpty { null }, song.album).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val duration = state.durationMs.coerceAtLeast(1)
                    Slider(
                        value = dragging ?: (position.toFloat() / duration).coerceIn(0f, 1f),
                        onValueChange = { dragging = it },
                        onValueChangeFinished = { dragging?.let { listening.seekTo((it * duration).toLong()) }; dragging = null },
                        modifier = Modifier.padding(top = 12.dp).labelled(stringResource(Res.string.now_playing_position)),
                    )
                    Row {
                        Text(formatClock(dragging?.let { (it * duration).toLong() } ?: position), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        Text(formatClock(state.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        if (!book) IconButton(onClick = { listening.setShuffle(!state.shuffle) }) {
                            Icon(NitrateIcons.Shuffle, if (state.shuffle) stringResource(Res.string.now_playing_shuffle_on) else stringResource(Res.string.now_playing_shuffle_off), tint = if (state.shuffle) accentColor() else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (book) TextButton(onClick = { listening.skipBy(-dev.nitrate.core.music.Audiobooks.BACK_MS) }) { Text("−15 s") }
                        IconButton(onClick = listening::previous) { Icon(NitrateIcons.SkipPrevious, if (book) stringResource(Res.string.now_playing_previous_chapter) else stringResource(Res.string.now_playing_previous_song), Modifier.size(32.dp)) }
                        Box(
                            Modifier.size(68.dp).clip(RoundedCornerShape(34.dp)).background(accentColor()).pressable(listening::toggle).labelled(if (state.playing) stringResource(Res.string.now_playing_pause) else stringResource(Res.string.now_playing_play)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (state.playing) Icon(NitrateIcons.Pause, null, tint = Color.Black, modifier = Modifier.size(34.dp))
                            else Icon(Icons.Default.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(38.dp))
                        }
                        IconButton(onClick = listening::next) { Icon(NitrateIcons.SkipNext, if (book) stringResource(Res.string.now_playing_next_chapter) else stringResource(Res.string.now_playing_next_song), Modifier.size(32.dp)) }
                        if (book) TextButton(onClick = { listening.skipBy(dev.nitrate.core.music.Audiobooks.FORWARD_MS) }) { Text("+30 s") }
                        val next = Repeat.entries[(state.repeat.ordinal + 1) % Repeat.entries.size]
                        if (!book) IconButton(onClick = { listening.setRepeat(next) }) {
                            Icon(
                                if (state.repeat == Repeat.ONE) NitrateIcons.RepeatOne else NitrateIcons.Repeat, state.repeat.label.text(),
                                tint = if (state.repeat != Repeat.OFF) accentColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    state.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    if (book) BookChoices(listening, state, position)
                    if (book) PillButton(stringResource(Res.string.now_playing_bookmark), null, primary = false, onClick = {
                        val mark = dev.nitrate.core.music.Bookmark(kotlin.random.Random.nextLong().toULong().toString(36), position, createdMs = dev.nitrate.android.nowMs())
                        // One tap marks the place; a note can be added from the list.
                        saveMarks(dev.nitrate.core.music.Bookmarks.add(marks, mark))
                    }, modifier = Modifier.padding(top = 8.dp))
                }
            }
            if (book) {
                // Bookmarks: a tap goes there; the note can be changed, or the bookmark removed.
                if (marks.isNotEmpty()) {
                    item { Column(Modifier.fillMaxWidth().padding(top = 16.dp)) { SectionHeader(stringResource(Res.string.now_playing_bookmarks)) } }
                    items(marks.size, key = { "bm-" + marks[it].id }) { i ->
                        val m = marks[i]
                        Row(
                            Modifier.fillMaxWidth().pressable({ listening.seekTo(m.positionMs) }).padding(start = ScreenPadding, end = 8.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(m.note.ifBlank { stringResource(Res.string.now_playing_bookmark) }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(dev.nitrate.core.music.Bookmarks.place(m, song.chapters).text(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { noting = m }) { Text(stringResource(Res.string.now_playing_note)) }
                            IconButton(onClick = { saveMarks(dev.nitrate.core.music.Bookmarks.remove(marks, m.id)) }) { Icon(Icons.Default.Close, stringResource(Res.string.now_playing_remove_bookmark, m.note.ifBlank { formatClock(m.positionMs) })) }
                        }
                    }
                }
                // A book's chapters in place of what's up next: the one playing marked, a tap goes there.
                val chapters = song.chapters
                if (chapters.isNotEmpty()) {
                    item { Column(Modifier.fillMaxWidth().padding(top = 16.dp)) { SectionHeader(stringResource(Res.string.now_playing_chapters)) } }
                    val at = dev.nitrate.core.music.Audiobooks.chapterAt(chapters, position)
                    itemsIndexed(chapters, key = { i, c -> "ch$i-${c.startMs}" }) { i, c ->
                        Row(
                            Modifier.fillMaxWidth().pressable({ listening.seekTo(c.startMs) }).padding(horizontal = ScreenPadding, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(c.name.ifBlank { stringResource(Res.string.now_playing_chapter_numbered, i + 1) }, style = MaterialTheme.typography.bodyMedium, fontWeight = if (i == at) FontWeight.Bold else FontWeight.Normal,
                                color = if (i == at) accentColor() else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(formatClock(c.startMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                item { Spacer(Modifier.height(32.dp)) }
                return@LazyColumn
            }
            val shownLyrics = lyrics
            if (lyricsShown && shownLyrics != null) {
                item { LyricsView(shownLyrics, position, onSeek = listening::seekTo, modifier = Modifier.fillMaxWidth().height(420.dp)) }
            } else {
                item { Column(Modifier.fillMaxWidth().padding(top = 16.dp)) { SectionHeader(stringResource(Res.string.now_playing_up_next)) } }
                itemsIndexed(state.queue, key = { i, s -> "$i-${s.id}" }) { i, s ->
                    if (i <= state.index) return@itemsIndexed
                    Row(
                        Modifier.fillMaxWidth().pressable({ listening.skipTo(i) }).padding(horizontal = ScreenPadding, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(s.artists.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { listening.remove(i) }) { Icon(Icons.Default.Close, stringResource(Res.string.now_playing_remove_from_queue, s.name)) }
                    }
                }
                item { Spacer(Modifier.height(32.dp)) }
            }
        }
    }
}


/**
 * Downloads an album's or playlist's songs as they are (no conversion: music is small), for the
 * listening player to play from the device. Says how many are down; tapping again when all are
 * removes them.
 */
@Composable
fun MusicDownloadButton(actions: AppActions, songs: List<dev.nitrate.core.model.MediaItem>, playlist: Boolean) {
    val records by actions.container.downloads.downloads.collectAsState(emptyList())
    val ids = remember(songs) { songs.map { it.id }.toSet() }
    val mine = records.filter { it.itemId in ids }
    val done = mine.count { it.state == dev.nitrate.core.downloads.DownloadState.COMPLETED }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val label = when {
        done == songs.size -> stringResource(Res.string.now_playing_downloaded)
        mine.isNotEmpty() -> stringResource(Res.string.now_playing_downloading, done, songs.size)
        else -> stringResource(Res.string.now_playing_download)
    }
    var confirming by remember { mutableStateOf(false) }
    PillButton(label, NitrateIcons.Download, primary = false, onClick = {
        if (done == songs.size) confirming = true
        else scope.launch { actions.container.downloads.enqueue(songs, dev.nitrate.core.downloads.DownloadQuality.ORIGINAL, hevc = false) }
    }, modifier = Modifier.labelled(if (done == songs.size) stringResource(if (playlist) Res.string.now_playing_remove_downloads_playlist else Res.string.now_playing_remove_downloads_album) else stringResource(if (playlist) Res.string.now_playing_download_playlist else Res.string.now_playing_download_album)))
    if (confirming) NitrateDialog(
        onDismissRequest = { confirming = false },
        title = { Text(stringResource(Res.string.now_playing_remove_title)) },
        text = { Text(pluralStringResource(Res.plurals.now_playing_remove_text, songs.size, songs.size)) },
        confirmButton = { TextButton(onClick = { confirming = false; scope.launch { songs.forEach { actions.container.downloads.remove(it.id) } } }) { Text(stringResource(Res.string.now_playing_remove)) } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(Res.string.now_playing_keep)) } },
    )
}


/** A book's speed and sleep timer, and how long is left at that speed. */
@Composable
private fun BookChoices(listening: Listening, state: dev.nitrate.core.music.ListenState, position: Long) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(dev.nitrate.core.music.Audiobooks.timeLeft(position, state.durationMs, state.speed).text(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Each heading on its own line, its chips below (as in the player's own sheet).
        Text(stringResource(Res.string.now_playing_speed), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            dev.nitrate.core.music.Audiobooks.SPEEDS.forEach { s ->
                androidx.compose.material3.FilterChip(state.speed == s, { listening.setSpeed(s) }, label = { Text(dev.nitrate.core.music.Audiobooks.speedLabel(s)) })
            }
        }
        Text(stringResource(Res.string.now_playing_sleep), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            androidx.compose.material3.FilterChip(state.sleep == null, { listening.setSleep(null) }, label = { Text(stringResource(Res.string.now_playing_sleep_off)) })
            dev.nitrate.core.music.Sleep.CHOICES.forEach { s ->
                androidx.compose.material3.FilterChip(state.sleep == s, { listening.setSleep(s) }, label = { Text(s.label.text()) })
            }
        }
    }
}
