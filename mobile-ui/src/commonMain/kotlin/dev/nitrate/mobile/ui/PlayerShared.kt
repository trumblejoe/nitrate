package dev.nitrate.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.playback.RemoteSubtitle
import kotlinx.coroutines.launch

/** Languages offered for subtitle search (ISO 639-2), most common first. */
val SUBTITLE_LANGUAGES = listOf("eng" to "English", "spa" to "Spanish", "fre" to "French", "ger" to "German", "ita" to "Italian", "por" to "Portuguese",
    "dut" to "Dutch", "swe" to "Swedish", "nor" to "Norwegian", "dan" to "Danish", "fin" to "Finnish", "pol" to "Polish", "rus" to "Russian",
    "jpn" to "Japanese", "kor" to "Korean", "chi" to "Chinese", "ara" to "Arabic", "heb" to "Hebrew", "tur" to "Turkish", "hin" to "Hindi")

/** A line in a player's More that opens something: its title and, under it, what it says. */
@Composable
internal fun PlayerMenuRow(title: String, detail: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        detail?.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/**
 * More → Find subtitles (the phone's and the PC's players): the server's subtitle providers searched
 * for [itemId] in a language; picking one has the server download it, then [onDone] with the
 * language, for the player to reload with it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SubtitleSearch(server: MediaServer, itemId: String?, onDone: (String) -> Unit) {
    var language by remember { mutableStateOf("eng") }
    var downloading by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val results by produceState<Result<List<RemoteSubtitle>>?>(null, language, itemId) {
        value = null
        if (itemId != null) value = runCatching { server.searchSubtitles(itemId, language) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SUBTITLE_LANGUAGES.take(8).forEach { (code, name) -> FilterChip(selected = language == code, onClick = { language = code }, label = { Text(name) }) }
        }
        val list = results?.getOrNull()
        when {
            results == null -> CircularProgressIndicator()
            list == null -> Text("Search failed. The server requires a subtitle provider plugin (e.g. OpenSubtitles). ${results?.exceptionOrNull()?.message.orEmpty()}", color = MaterialTheme.colorScheme.error)
            list.isEmpty() -> Text("No subtitles found in that language.")
            else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(list, key = { it.id }) { sub ->
                    Column(
                        Modifier.fillMaxWidth().clickable(enabled = downloading == null) {
                            downloading = sub.id
                            scope.launch {
                                runCatching { server.downloadSubtitle(itemId!!, sub.id) }
                                    .onSuccess { onDone(language) }
                                    .onFailure { error = it.message; downloading = null }
                            }
                        }.padding(vertical = 8.dp),
                    ) {
                        Text(sub.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                        Text(
                            listOfNotNull(
                                sub.provider, sub.format?.uppercase(), "Matches this file".takeIf { sub.hashMatch }, sub.downloads?.let { "$it downloads" },
                                "Forced".takeIf { sub.forced }, "SDH".takeIf { sub.hearingImpaired }, "Machine translated".takeIf { sub.machineTranslated },
                                "Downloading…".takeIf { downloading == sub.id },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (sub.hashMatch) accentColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        error?.let { Text("Could not download: $it", color = MaterialTheme.colorScheme.error) }
    }
}

/**
 * More → Play on another device (the phone's and the PC's players): the devices this account can
 * send to; picking one carries on there from [positionMs] with the same audio, subtitles and
 * version ([plan]), after the guards ([AppActions.checkBeforeSending]), then [onPlayed] and the remote.
 */
@Composable
internal fun PlayOnDevices(actions: AppActions, item: MediaItem?, positionMs: () -> Long, plan: () -> PlaybackPlan?, onPlayed: () -> Unit) {
    val scope = rememberCoroutineScope()
    val targets = rememberRemoteDevices(actions)
    val list = targets?.getOrNull()
    when {
        targets == null -> CircularProgressIndicator()
        list.isNullOrEmpty() -> Text("No devices · open Nitrate or Jellyfin on your TV")
        else -> Column {
            list.forEach { t ->
                PlayerMenuRow(t.deviceName ?: t.client ?: "Device", listOfNotNull(t.userName, t.client).joinToString(" · ")) {
                    val current = item ?: return@PlayerMenuRow
                    val at = positionMs()
                    val p = plan()
                    scope.launch {
                        // The guards first, asked here: nothing is sent unless they allow it.
                        val send = actions.checkBeforeSending(current) ?: return@launch
                        val same = send.id == current.id
                        runCatching {
                            if (same) actions.server.playOn(t.id, listOf(send.id), at, p?.audioIndex, p?.subtitleIndex, p?.mediaSourceId)
                            else actions.server.playOn(t.id, listOf(send.id), send.user.positionMs, null, null, null)
                        }.onSuccess { onPlayed(); actions.nav.navigate(RemoteRoute(t.id)) }
                    }
                }
            }
        }
    }
}
