package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.player_shared_device
import dev.nitrate.mobile.ui.res.player_shared_download_failed
import dev.nitrate.mobile.ui.res.player_shared_downloading
import dev.nitrate.mobile.ui.res.player_shared_downloads
import dev.nitrate.mobile.ui.res.player_shared_forced
import dev.nitrate.mobile.ui.res.player_shared_language_arabic
import dev.nitrate.mobile.ui.res.player_shared_language_chinese
import dev.nitrate.mobile.ui.res.player_shared_language_danish
import dev.nitrate.mobile.ui.res.player_shared_language_dutch
import dev.nitrate.mobile.ui.res.player_shared_language_english
import dev.nitrate.mobile.ui.res.player_shared_language_finnish
import dev.nitrate.mobile.ui.res.player_shared_language_french
import dev.nitrate.mobile.ui.res.player_shared_language_german
import dev.nitrate.mobile.ui.res.player_shared_language_hebrew
import dev.nitrate.mobile.ui.res.player_shared_language_hindi
import dev.nitrate.mobile.ui.res.player_shared_language_italian
import dev.nitrate.mobile.ui.res.player_shared_language_japanese
import dev.nitrate.mobile.ui.res.player_shared_language_korean
import dev.nitrate.mobile.ui.res.player_shared_language_norwegian
import dev.nitrate.mobile.ui.res.player_shared_language_polish
import dev.nitrate.mobile.ui.res.player_shared_language_portuguese
import dev.nitrate.mobile.ui.res.player_shared_language_russian
import dev.nitrate.mobile.ui.res.player_shared_language_spanish
import dev.nitrate.mobile.ui.res.player_shared_language_swedish
import dev.nitrate.mobile.ui.res.player_shared_language_turkish
import dev.nitrate.mobile.ui.res.player_shared_machine_translated
import dev.nitrate.mobile.ui.res.player_shared_matches_file
import dev.nitrate.mobile.ui.res.player_shared_no_devices
import dev.nitrate.mobile.ui.res.player_shared_no_subtitles
import dev.nitrate.mobile.ui.res.player_shared_search_failed
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Languages offered for subtitle search (ISO 639-2), most common first. */
val SUBTITLE_LANGUAGES = listOf("eng" to Res.string.player_shared_language_english, "spa" to Res.string.player_shared_language_spanish, "fre" to Res.string.player_shared_language_french, "ger" to Res.string.player_shared_language_german, "ita" to Res.string.player_shared_language_italian, "por" to Res.string.player_shared_language_portuguese,
    "dut" to Res.string.player_shared_language_dutch, "swe" to Res.string.player_shared_language_swedish, "nor" to Res.string.player_shared_language_norwegian, "dan" to Res.string.player_shared_language_danish, "fin" to Res.string.player_shared_language_finnish, "pol" to Res.string.player_shared_language_polish, "rus" to Res.string.player_shared_language_russian,
    "jpn" to Res.string.player_shared_language_japanese, "kor" to Res.string.player_shared_language_korean, "chi" to Res.string.player_shared_language_chinese, "ara" to Res.string.player_shared_language_arabic, "heb" to Res.string.player_shared_language_hebrew, "tur" to Res.string.player_shared_language_turkish, "hin" to Res.string.player_shared_language_hindi)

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
            SUBTITLE_LANGUAGES.take(8).forEach { (code, name) -> FilterChip(selected = language == code, onClick = { language = code }, label = { Text(stringResource(name)) }) }
        }
        val list = results?.getOrNull()
        when {
            results == null -> CircularProgressIndicator()
            list == null -> Text(stringResource(Res.string.player_shared_search_failed, results?.exceptionOrNull()?.message.orEmpty()), color = MaterialTheme.colorScheme.error)
            list.isEmpty() -> Text(stringResource(Res.string.player_shared_no_subtitles))
            else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(list, key = { it.id }) { sub ->
                    Column(
                        Modifier.fillMaxWidth().clickable(enabled = downloading == null) {
                            downloading = sub.id
                            scope.launch {
                                runCatching { server.downloadSubtitle(itemId!!, sub.id) }
                                    .onSuccess { onDone(language) }
                                    .onFailure { error = it.said(); downloading = null }
                            }
                        }.padding(vertical = 8.dp),
                    ) {
                        Text(sub.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                        Text(
                            listOfNotNull(
                                sub.provider, sub.format?.uppercase(), stringResource(Res.string.player_shared_matches_file).takeIf { sub.hashMatch }, sub.downloads?.let { pluralStringResource(Res.plurals.player_shared_downloads, it, it) },
                                stringResource(Res.string.player_shared_forced).takeIf { sub.forced }, "SDH".takeIf { sub.hearingImpaired }, stringResource(Res.string.player_shared_machine_translated).takeIf { sub.machineTranslated },
                                stringResource(Res.string.player_shared_downloading).takeIf { downloading == sub.id },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (sub.hashMatch) accentColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        error?.let { Text(stringResource(Res.string.player_shared_download_failed, it), color = MaterialTheme.colorScheme.error) }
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
    val there = actions.container.playThere
    val targets = rememberRemoteDevices(actions)
    val list = targets?.getOrNull()
    when {
        targets == null -> CircularProgressIndicator()
        list.isNullOrEmpty() -> Text(stringResource(Res.string.player_shared_no_devices))
        else -> Column {
            list.forEach { t ->
                PlayerMenuRow(t.deviceName ?: t.client ?: stringResource(Res.string.player_shared_device), listOfNotNull(t.userName, t.client).joinToString(" · ")) {
                    val current = item ?: return@PlayerMenuRow
                    val at = positionMs()
                    val p = plan()
                    scope.launch {
                        // The guards first, asked here: nothing is sent unless they allow it.
                        val send = actions.checkBeforeSending(current) ?: return@launch
                        val same = send.id == current.id
                        // A playlist's or a rewatch's sitting goes on as one there. This player closes first, so its
                        // stop isn't taken for the other device's; it opens again here when that can't be reached.
                        val run = actions.container.playlists.sittingNow(current.id)
                        if (same && run != null) {
                            actions.scope.launch {
                                there.handOver(current, onPlayed)
                                runCatching { there.play(t.id, current.copy(playlistId = run, watchGroupId = null), at, p?.audioIndex, p?.subtitleIndex, p?.mediaSourceId) }
                                    .onSuccess { actions.nav.navigate(RemoteRoute(t.id)) }
                                    .onFailure {
                                        actions.container.playlists.startedFrom(run, current.id)
                                        actions.nav.navigate(PlayerRoute(current.id, startMs = at))
                                    }
                            }
                            return@launch
                        }
                        runCatching {
                            if (same) there.play(t.id, send, at, p?.audioIndex, p?.subtitleIndex, p?.mediaSourceId)
                            else there.play(t.id, send, there.startMs(send))
                        }.onSuccess { onPlayed(); actions.nav.navigate(RemoteRoute(t.id)) }
                    }
                }
            }
        }
    }
}
