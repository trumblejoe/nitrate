package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.AppContainer
import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.android.words.text
import dev.nitrate.core.channels.BroadcastChannel
import dev.nitrate.core.channels.BroadcastPace
import dev.nitrate.core.channels.BroadcastPreview
import dev.nitrate.core.channels.BroadcastWords
import dev.nitrate.core.channels.ChannelSource
import dev.nitrate.core.channels.Channels
import dev.nitrate.core.channels.HouseChannel
import dev.nitrate.core.channels.SourceKind
import dev.nitrate.core.effects.Day
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.words.DayDate
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.coroutines.launch

/**
 * A broadcast channel's coming weeks, opened from the line saying where the user is: what comes round
 * each day, watching the next one ahead of its day, and, joining late, starting from what's on now.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun BroadcastSheet(pace: BroadcastPace, today: Long, onWatchNow: (MediaItem) -> Unit, onJoinNow: (MediaItem) -> Unit, onDismiss: () -> Unit) {
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(BroadcastWords.coming.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(pace.line.text(), style = MaterialTheme.typography.titleMedium)
            pace.coming.forEach { d ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text((if (d.day == today) BroadcastWords.today else Words("", listOf(DayDate(d.day, short = true)))).text(), Modifier.width(130.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(d.items.joinToString(", ") { BroadcastWords.title(it) }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                }
            }
            pace.next?.takeIf { !pace.isDue }?.let { next ->
                PillButton(BroadcastWords.watchNow(next).text(), null, primary = false, modifier = Modifier.fillMaxWidth(), onClick = { onDismiss(); onWatchNow(next) })
            }
            pace.joinAfter?.let { join ->
                PillButton(BroadcastWords.joinNow.text(), null, primary = false, modifier = Modifier.fillMaxWidth(), onClick = { onDismiss(); onJoinNow(join) })
                Text(BroadcastWords.joinNote.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A start year and what it gives: earlier or later, the first day and the last (or that it doesn't suit). */
@Composable
internal fun StartYear(container: AppContainer, source: ChannelSource?, year: Int, onYear: (Int) -> Unit, onSuits: (Boolean) -> Unit, fresh: Boolean = false) {
    // A new one whose first day this year has gone by is offered from next year (once: an earlier year can still be chosen).
    var offered by remember(source?.id) { mutableStateOf(!fresh) }
    var preview by remember(source?.id) { mutableStateOf<BroadcastPreview?>(null) }
    LaunchedEffect(source?.id, year) {
        // A few taps in a row ask once.
        kotlinx.coroutines.delay(250)
        preview = source?.let { runCatching { container.server.broadcastPreview(it, year) }.getOrNull() }
        onSuits(preview?.suits == true)
        preview?.firstDay?.let { first -> if (!offered && first < (container.playlists.today())) onYear(year + 1) }
        if (preview != null) offered = true
    }
    val years = BroadcastChannel.years(Day.fromEpochDay(container.playlists.today()).year)
    val earlier = BroadcastWords.earlier.text()
    val later = BroadcastWords.later.text()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onYear(year - 1) }, enabled = year > years.first, modifier = Modifier.semantics { contentDescription = earlier }) { Text("−") }
        Text(BroadcastWords.startsIn(year).text(), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = { onYear(year + 1) }, enabled = year < years.last, modifier = Modifier.semantics { contentDescription = later }) { Text("+") }
    }
    preview?.let { p ->
        if (!p.suits) Text(BroadcastWords.notSuited.text(), color = MaterialTheme.colorScheme.error)
        else BroadcastWords.dates(p)?.let { Text(it.text(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/**
 * "Follow at broadcast pace" on a playlist's page: the channels already made from it to open, and, for
 * administrators ([canMake]), a new one with its start year. The playlist itself stays as it is.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun FollowBroadcastSheet(container: AppContainer, playlist: MediaItem, channels: List<HouseChannel>, canMake: Boolean, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var year by remember { mutableIntStateOf(Day.fromEpochDay(container.playlists.today()).year) }
    var suits by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val source = remember(playlist.id) { ChannelSource(SourceKind.PLAYLIST, playlist.id, playlist.name) }
    fun make() {
        if (busy) return
        busy = true
        scope.launch {
            runCatching {
                val all = container.server.houseChannels()
                container.server.saveChannel(HouseChannel(name = playlist.name, number = Channels.nextNumber(all), sources = listOf(source), startYear = year))
                    .also { container.playlists.channelsChanged(it.id) }
            }.onSuccess { onOpen(it.id) }.onFailure { error = it.said() ?: words("action_did_not_work").string() }
            busy = false
        }
    }
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(BroadcastWords.follow.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(BroadcastWords.about.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            channels.forEach { c ->
                Column(Modifier.fillMaxWidth().pressable({ onOpen(c.id) }).padding(vertical = 8.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium)
                    c.startYear?.let { Text(BroadcastWords.startsIn(it).text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            if (canMake) {
                if (channels.isNotEmpty()) Text(BroadcastWords.newChannel.text(), style = MaterialTheme.typography.titleMedium)
                StartYear(container, source, year, { year = it }, { suits = it }, fresh = true)
                androidx.compose.material3.Button(onClick = ::make, enabled = suits && !busy, modifier = Modifier.fillMaxWidth()) { Text(BroadcastWords.create.text()) }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
