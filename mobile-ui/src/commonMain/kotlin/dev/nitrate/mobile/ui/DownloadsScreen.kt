package dev.nitrate.mobile.ui

import dev.nitrate.mobile.ui.res.downloads_as_you_watch_on

import dev.nitrate.mobile.ui.res.downloads_as_you_watch

import dev.nitrate.core.words.Words
import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.core.downloads.DownloadOption
import dev.nitrate.core.downloads.DownloadQuality
import dev.nitrate.core.playback.audioChoices
import dev.nitrate.core.playback.subtitleChoices
import dev.nitrate.core.downloads.DownloadRecord
import dev.nitrate.core.downloads.DownloadSettings
import dev.nitrate.core.downloads.DownloadSizing
import dev.nitrate.core.downloads.DownloadState
import dev.nitrate.core.downloads.SmartRule
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatClock
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.downloads_action_download
import dev.nitrate.mobile.ui.res.downloads_action_downloaded
import dev.nitrate.mobile.ui.res.downloads_action_downloading
import dev.nitrate.mobile.ui.res.downloads_add_show
import dev.nitrate.mobile.ui.res.downloads_back
import dev.nitrate.mobile.ui.res.downloads_dialog_about
import dev.nitrate.mobile.ui.res.downloads_dialog_audio
import dev.nitrate.mobile.ui.res.downloads_dialog_burn_in
import dev.nitrate.mobile.ui.res.downloads_dialog_burn_in_detail
import dev.nitrate.mobile.ui.res.downloads_dialog_burn_in_label
import dev.nitrate.mobile.ui.res.downloads_dialog_converted
import dev.nitrate.mobile.ui.res.downloads_dialog_download
import dev.nitrate.mobile.ui.res.downloads_dialog_full_quality
import dev.nitrate.mobile.ui.res.downloads_dialog_not_smaller
import dev.nitrate.mobile.ui.res.downloads_dialog_smaller_audio
import dev.nitrate.mobile.ui.res.downloads_dialog_subtitles
import dev.nitrate.mobile.ui.res.downloads_dialog_title
import dev.nitrate.mobile.ui.res.downloads_dialog_title_episodes
import dev.nitrate.mobile.ui.res.downloads_dialog_tracks
import dev.nitrate.mobile.ui.res.downloads_dialog_wifi_note
import dev.nitrate.mobile.ui.res.downloads_empty
import dev.nitrate.mobile.ui.res.downloads_follow_any_network
import dev.nitrate.mobile.ui.res.downloads_follow_groups_too
import dev.nitrate.mobile.ui.res.downloads_follow_not_now
import dev.nitrate.mobile.ui.res.downloads_follow_offer
import dev.nitrate.mobile.ui.res.downloads_follow_options
import dev.nitrate.mobile.ui.res.downloads_follow_playlists_groups_too
import dev.nitrate.mobile.ui.res.downloads_follow_playlists_too
import dev.nitrate.mobile.ui.res.downloads_follow_title
import dev.nitrate.mobile.ui.res.downloads_follow_turn_on
import dev.nitrate.mobile.ui.res.downloads_follow_up_to
import dev.nitrate.mobile.ui.res.downloads_follow_wifi_only
import dev.nitrate.mobile.ui.res.downloads_group_films
import dev.nitrate.mobile.ui.res.downloads_group_other
import dev.nitrate.mobile.ui.res.downloads_group_playlist
import dev.nitrate.mobile.ui.res.downloads_group_playlist_why
import dev.nitrate.mobile.ui.res.downloads_kept_change
import dev.nitrate.mobile.ui.res.downloads_kept_keeps_watched
import dev.nitrate.mobile.ui.res.downloads_kept_more_need_room
import dev.nitrate.mobile.ui.res.downloads_kept_need_room
import dev.nitrate.mobile.ui.res.downloads_kept_next
import dev.nitrate.mobile.ui.res.downloads_kept_playlist_next
import dev.nitrate.mobile.ui.res.downloads_kept_stop
import dev.nitrate.mobile.ui.res.downloads_kept_used
import dev.nitrate.mobile.ui.res.downloads_options_a_show
import dev.nitrate.mobile.ui.res.downloads_options_episodes
import dev.nitrate.mobile.ui.res.downloads_options_follow_again
import dev.nitrate.mobile.ui.res.downloads_options_groups
import dev.nitrate.mobile.ui.res.downloads_options_groups_detail
import dev.nitrate.mobile.ui.res.downloads_options_playlists
import dev.nitrate.mobile.ui.res.downloads_options_room
import dev.nitrate.mobile.ui.res.downloads_options_stopped
import dev.nitrate.mobile.ui.res.downloads_picker_find
import dev.nitrate.mobile.ui.res.downloads_remove_cancel_title
import dev.nitrate.mobile.ui.res.downloads_remove_delete
import dev.nitrate.mobile.ui.res.downloads_remove_delete_title
import dev.nitrate.mobile.ui.res.downloads_remove_keep
import dev.nitrate.mobile.ui.res.downloads_remove_note
import dev.nitrate.mobile.ui.res.downloads_remove_note_kept
import dev.nitrate.mobile.ui.res.downloads_row_cancel
import dev.nitrate.mobile.ui.res.downloads_row_delete
import dev.nitrate.mobile.ui.res.downloads_row_not_synced
import dev.nitrate.mobile.ui.res.downloads_row_of
import dev.nitrate.mobile.ui.res.downloads_row_of_about
import dev.nitrate.mobile.ui.res.downloads_row_pause
import dev.nitrate.mobile.ui.res.downloads_row_play
import dev.nitrate.mobile.ui.res.downloads_row_resume
import dev.nitrate.mobile.ui.res.downloads_row_resume_at
import dev.nitrate.mobile.ui.res.downloads_row_retry
import dev.nitrate.mobile.ui.res.downloads_row_watched
import dev.nitrate.mobile.ui.res.downloads_section_here
import dev.nitrate.mobile.ui.res.downloads_section_in_progress
import dev.nitrate.mobile.ui.res.downloads_section_keep
import dev.nitrate.mobile.ui.res.downloads_section_settings
import dev.nitrate.mobile.ui.res.downloads_section_trips
import dev.nitrate.mobile.ui.res.downloads_settings_hevc
import dev.nitrate.mobile.ui.res.downloads_settings_hevc_detail
import dev.nitrate.mobile.ui.res.downloads_settings_quality
import dev.nitrate.mobile.ui.res.downloads_settings_wifi_only
import dev.nitrate.mobile.ui.res.downloads_smart_episodes
import dev.nitrate.mobile.ui.res.downloads_smart_keep_watched
import dev.nitrate.mobile.ui.res.downloads_smart_quality
import dev.nitrate.mobile.ui.res.downloads_smart_save
import dev.nitrate.mobile.ui.res.downloads_smart_title
import dev.nitrate.mobile.ui.res.downloads_smart_turn_off
import dev.nitrate.mobile.ui.res.downloads_smart_turn_on
import dev.nitrate.mobile.ui.res.downloads_space
import dev.nitrate.mobile.ui.res.downloads_state_failed
import dev.nitrate.mobile.ui.res.downloads_state_paused
import dev.nitrate.mobile.ui.res.downloads_state_queued
import dev.nitrate.mobile.ui.res.downloads_title
import dev.nitrate.mobile.ui.res.downloads_trip_device
import dev.nitrate.mobile.ui.res.downloads_trip_past
import dev.nitrate.mobile.ui.res.downloads_trip_plan
import dev.nitrate.mobile.ui.res.downloads_trip_this_device
import dev.nitrate.mobile.ui.res.downloads_why_kept
import dev.nitrate.mobile.ui.res.downloads_why_past_trip
import dev.nitrate.mobile.ui.res.downloads_why_trip
import dev.nitrate.mobile.ui.res.downloads_why_you
import dev.nitrate.mobile.ui.res.server_unreachable
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Everything kept on this device, in one place (works without a connection): what's downloading,
 * what's kept automatically ("Shows you're watching" and the shows set by hand, each with what
 * didn't fit), the trips being packed, then what's here, grouped, each saying why it's here, and
 * the download settings.
 */
@Composable
fun DownloadsScreen(actions: AppActions, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    val downloads = actions.container.downloads
    val records by downloads.downloads.collectAsState(emptyList())
    val settings by downloads.settings.collectAsState(DownloadSettings())
    val rules by downloads.rules.collectAsState(emptyList())
    val status by downloads.keepStatus.collectAsState()
    val trips by actions.container.trips.trips().collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var removing by remember { mutableStateOf<DownloadRecord?>(null) }
    var followOptions by remember { mutableStateOf(false) }
    var addShow by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf<MediaItem?>(null) }
    // Once when the page opens: what's kept, against the server (quietly; offline it keeps the last).
    LaunchedEffect(Unit) { runCatching { downloads.refreshSmart() } }

    val active = records.filter { it.state != DownloadState.COMPLETED }
    val done = records.filter { it.state == DownloadState.COMPLETED }
    val groupPlaylist = stringResource(Res.string.downloads_group_playlist)
    val groupPlaylistWhy = stringResource(Res.string.downloads_group_playlist_why)
    val groupOther = stringResource(Res.string.downloads_group_other)
    val groupFilms = stringResource(Res.string.downloads_group_films)
    val groups = remember(done, status) { hereGroups(done, status, groupPlaylist, groupPlaylistWhy, groupOther, groupFilms) }
    // Read once per change: the files aren't large in number.
    val used = remember(records) { downloads.bytesUsed() }
    val free = remember(records) { actions.container.downloadSpaceFree() }
    val keptUsed = remember(records) { dev.nitrate.core.downloads.Keeping.used(records) }
    val now = remember { dev.nitrate.android.nowMs() }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        item {
            Row(Modifier.padding(start = if (onBack != null) 4.dp else ScreenPadding, end = ScreenPadding, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.downloads_back)) }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.downloads_title), style = MaterialTheme.typography.headlineMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Black)
                    Text(
                        stringResource(Res.string.downloads_space, DownloadSizing.formatBytes(used).text(), DownloadSizing.formatBytes(free).text()),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        // Offered once: keep the next episodes of what the user's watching.
        if (!settings.follow && !settings.followOffered) item {
            Column(
                Modifier.padding(ScreenPadding).fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(NitrateIcons.Auto, null, tint = accentColor(), modifier = Modifier.padding(end = 8.dp))
                    Text(stringResource(Res.string.downloads_follow_title), style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                }
                Text(
                    pluralStringResource(Res.plurals.downloads_follow_offer, settings.followCount, settings.followCount, if (settings.wifiOnly) stringResource(Res.string.downloads_follow_wifi_only) else stringResource(Res.string.downloads_follow_any_network), DownloadSizing.formatBytes(settings.keepLimitBytes).text()),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.Button(onClick = { scope.launch { downloads.setFollow(true) } }) { Text(stringResource(Res.string.downloads_follow_turn_on)) }
                    TextButton(onClick = { scope.launch { downloads.declineFollow() } }) { Text(stringResource(Res.string.downloads_follow_not_now)) }
                }
            }
        }
        if (active.isNotEmpty()) {
            item { SectionTitle(stringResource(Res.string.downloads_section_in_progress), Modifier.padding(top = 16.dp)) }
            items(active, key = { "a-${it.itemId}" }) { r ->
                ActiveRow(r, actions, onRemove = { removing = r }, onPause = { scope.launch { downloads.pause(r.itemId) } }, onResume = { scope.launch { downloads.resume(r.itemId) } })
            }
        }

        // Kept automatically.
        item { SectionTitle(stringResource(Res.string.downloads_section_keep), Modifier.padding(top = 16.dp)) }
        item {
            SwitchRow(
                stringResource(Res.string.downloads_follow_title),
                if (settings.follow) followWords(settings) else null,
                settings.follow,
                Modifier.padding(horizontal = ScreenPadding),
            ) { on -> scope.launch { downloads.setFollow(on) } }
        }
        if (settings.follow || rules.isNotEmpty()) item {
            Text(
                stringResource(Res.string.downloads_kept_used, DownloadSizing.formatBytes(keptUsed).text(), DownloadSizing.formatBytes(settings.keepLimitBytes).text()) +
                    (status?.heldBack?.takeIf { it > 0 }?.let { " · " + pluralStringResource(Res.plurals.downloads_kept_more_need_room, it, it) } ?: ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = ScreenPadding),
            )
        }
        val sources = status?.sources.orEmpty()
        val chosenKeys = rules.map { dev.nitrate.core.downloads.Keeping.showKey(it.seriesId) }.toSet()
        // The shows set by hand first (always listed, even before the first refresh), then what's followed.
        items(rules, key = { "rule-${it.seriesId}" }) { rule ->
            val src = sources.firstOrNull { it.key == dev.nitrate.core.downloads.Keeping.showKey(rule.seriesId) }
            KeptLine(
                rule.seriesName,
                listOfNotNull(stringResource(Res.string.downloads_kept_next, rule.keep), rule.quality.label.text(), stringResource(Res.string.downloads_kept_keeps_watched).takeIf { !rule.deleteWatched }, src?.heldBack?.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.downloads_kept_need_room, it, it) }).joinToString(" · "),
                action = stringResource(Res.string.downloads_kept_change),
            ) { changing = MediaItem(rule.seriesId, rule.seriesName, ItemKind.SERIES) }
        }
        if (settings.follow) items(sources.filter { !it.chosen && it.key !in chosenKeys }, key = { "src-${it.key}" }) { src ->
            KeptLine(
                src.name,
                listOfNotNull(
                    when (src.kind) {
                        dev.nitrate.core.downloads.KeepKind.SHOW -> stringResource(Res.string.downloads_kept_next, src.wanted)
                        dev.nitrate.core.downloads.KeepKind.PLAYLIST -> stringResource(Res.string.downloads_kept_playlist_next, src.wanted)
                        // Its name already says the group ("… · Group · Sam").
                        dev.nitrate.core.downloads.KeepKind.GROUP -> stringResource(Res.string.downloads_kept_next, src.wanted)
                    },
                    src.heldBack.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.downloads_kept_need_room, it, it) },
                ).joinToString(" · "),
                action = if (src.kind == dev.nitrate.core.downloads.KeepKind.SHOW) stringResource(Res.string.downloads_kept_stop) else null,
            ) { scope.launch { downloads.skipFollowing(src.key.removePrefix("show:"), skip = true) } }
        }
        item {
            Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { addShow = true }) { Text(stringResource(Res.string.downloads_add_show)) }
                if (settings.follow) TextButton(onClick = { followOptions = true }) { Text(stringResource(Res.string.downloads_follow_options)) }
            }
        }

        // Trips this device packs for.
        item { SectionTitle(stringResource(Res.string.downloads_section_trips), Modifier.padding(top = 8.dp)) }
        items(trips.filter { it.returnMs > now }, key = { "trip-${it.id}" }) { trip ->
            val ready = actions.container.trips.readinessHere(trip)
            ListItem(
                modifier = Modifier.pressable({ actions.nav.navigate(TripRoute(trip.id)) }),
                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                headlineContent = { Text(trip.name) },
                supportingContent = {
                    Column {
                        Text(tripDates(trip))
                        ready?.let { Text(it.describe(now, Words.plain(stringResource(Res.string.downloads_trip_this_device, actions.container.trips.here?.kind ?: stringResource(Res.string.downloads_trip_device)))).text(), color = if (it.late) MaterialTheme.colorScheme.error else accentColor()) }
                    }
                },
            )
        }
        item {
            Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { actions.nav.navigate(TripRoute()) }) { Text(stringResource(Res.string.downloads_trip_plan)) }
                if (trips.any { it.returnMs <= now }) TextButton(onClick = { actions.nav.navigate(TripsRoute) }) { Text(stringResource(Res.string.downloads_trip_past)) }
            }
        }

        // What's on this device.
        item { SectionTitle(stringResource(Res.string.downloads_section_here), Modifier.padding(top = 8.dp)) }
        if (records.isEmpty()) {
            item {
                Text(
                    stringResource(Res.string.downloads_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(ScreenPadding),
                )
            }
        }
        groups.forEach { g ->
            item(key = "h-${g.key}") {
                Column(Modifier.padding(horizontal = ScreenPadding).padding(top = 12.dp)) {
                    Text(g.title, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    g.why?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accentColor()) }
                }
            }
            items(g.records, key = { "d-${g.key}-${it.itemId}" }) { r ->
                DoneRow(r, actions, why = why(r, trips, g), onPlay = {
                    // From a playlist's place: a sitting of that playlist, as playing it from the playlist is.
                    g.playlistId?.let { actions.container.playlists.startedFrom(it, r.itemId) }
                    actions.play(r.item, false)
                }, onRemove = { removing = r })
            }
        }
        item { SectionTitle(stringResource(Res.string.downloads_section_settings), Modifier.padding(top = 16.dp)) }
        item { DownloadSettingsCard(actions, settings) }
    }

    removing?.let { r ->
        NitrateDialog(
            onDismissRequest = { removing = null },
            title = { Text(if (r.state == DownloadState.COMPLETED) stringResource(Res.string.downloads_remove_delete_title) else stringResource(Res.string.downloads_remove_cancel_title)) },
            text = { Text(if (r.keptFor != null) stringResource(Res.string.downloads_remove_note_kept) else stringResource(Res.string.downloads_remove_note)) },
            confirmButton = { TextButton(onClick = { scope.launch { downloads.remove(r.itemId) }; removing = null }) { Text(stringResource(Res.string.downloads_remove_delete)) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(Res.string.downloads_remove_keep)) } },
        )
    }
    if (followOptions) FollowOptionsSheet(actions, settings) { followOptions = false }
    if (addShow) ShowPickerSheet(actions, onDismiss = { addShow = false }) { changing = it }
    changing?.let { show -> SmartDownloadDialog(actions, show, rules.firstOrNull { it.seriesId == show.id }) { changing = null } }
}

/** "Next 3 · up to 10 GB · playlists and groups too". */
@Composable
private fun followWords(s: DownloadSettings) = listOfNotNull(
    stringResource(Res.string.downloads_kept_next, s.followCount),
    stringResource(Res.string.downloads_follow_up_to, DownloadSizing.formatBytes(s.keepLimitBytes).text()),
    when {
        s.followPlaylists && s.followGroups -> stringResource(Res.string.downloads_follow_playlists_groups_too)
        s.followPlaylists -> stringResource(Res.string.downloads_follow_playlists_too)
        s.followGroups -> stringResource(Res.string.downloads_follow_groups_too)
        else -> null
    },
).joinToString(" · ")

/** One source kept automatically, with its one action (Change for a show set by hand, Stop for a followed show). */
@Composable
private fun KeptLine(name: String, detail: String, action: String?, onAction: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        leadingContent = { Icon(NitrateIcons.Auto, null, tint = accentColor()) },
        headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(detail) },
        trailingContent = action?.let { a -> { TextButton(onClick = onAction) { Text(a) } } },
    )
}

/** A heading of what's here: a film list, a show, a playlist kept, each saying why where it's one reason. */
private data class HereGroup(val key: String, val title: String, val why: String?, val records: List<DownloadRecord>, val playlistId: String? = null)

/** What's here grouped: playlists kept for (their entries in order), each show's episodes, then films. */
private fun hereGroups(done: List<DownloadRecord>, status: dev.nitrate.core.downloads.KeepStatus?, playlist: String, playlistWhy: String, other: String, films: String): List<HereGroup> {
    val byKey = status?.sources.orEmpty().associateBy { it.key }
    val (inPlaylists, rest) = done.partition { it.keptFor?.startsWith("playlist:") == true }
    val out = mutableListOf<HereGroup>()
    inPlaylists.groupBy { it.keptFor!! }.forEach { (key, list) ->
        out += HereGroup(key, byKey[key]?.name ?: playlist, playlistWhy, list.sortedBy { it.createdAtMs }, playlistId = key.removePrefix("playlist:"))
    }
    rest.filter { it.item.kind == ItemKind.EPISODE }
        .groupBy { it.item.seriesName ?: other }
        .toList().sortedBy { it.first.lowercase() }
        .forEach { (series, eps) ->
            out += HereGroup("s-$series", series, null, eps.sortedWith(compareBy({ it.item.seasonNumber ?: 0 }, { it.item.indexNumber ?: 0 })))
        }
    rest.filter { it.item.kind != ItemKind.EPISODE }.sortedBy { it.item.name }.takeIf { it.isNotEmpty() }?.let { out += HereGroup("films", films, null, it) }
    return out
}

/** Why one download is here, in a few words: "Kept", "Trip: Italy", "You downloaded" (null where its heading says it). */
@Composable
private fun why(r: DownloadRecord, trips: List<dev.nitrate.core.downloads.Trip>, group: HereGroup): String? = when {
    group.why != null -> null
    r.tripId != null -> stringResource(Res.string.downloads_why_trip, trips.firstOrNull { it.id == r.tripId }?.name ?: stringResource(Res.string.downloads_why_past_trip))
    r.keptFor != null || r.auto -> stringResource(Res.string.downloads_why_kept)
    else -> stringResource(Res.string.downloads_why_you)
}

/** "Shows you're watching": how many next parts, the room, and whether playlists and groups count. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun FollowOptionsSheet(actions: AppActions, settings: DownloadSettings, onDismiss: () -> Unit) {
    val downloads = actions.container.downloads
    val scope = rememberCoroutineScope()
    val groupsThere = actions.container.companion.collectAsState().value?.features?.contains("groupwatch") == true
    fun save(change: (DownloadSettings) -> DownloadSettings) = scope.launch { downloads.updateSettings(change); runCatching { downloads.refreshSmart(force = true) } }
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.downloads_follow_title), style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Text(stringResource(Res.string.downloads_options_episodes, settings.followCount), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.nitrate.core.downloads.Keeping.EPISODE_CHOICES.forEach { n -> FilterChip(selected = settings.followCount == n, onClick = { save { it.copy(followCount = n) } }, label = { Text("$n") }) }
            }
            Text(stringResource(Res.string.downloads_options_room, DownloadSizing.formatBytes(settings.keepLimitBytes).text()), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.nitrate.core.downloads.Keeping.LIMITS.forEach { b -> FilterChip(selected = settings.keepLimitBytes == b, onClick = { save { it.copy(keepLimitBytes = b) } }, label = { Text(DownloadSizing.formatBytes(b).text()) }) }
            }
            SwitchRow(stringResource(Res.string.downloads_options_playlists), null, settings.followPlaylists) { on -> save { it.copy(followPlaylists = on) } }
            if (groupsThere) SwitchRow(stringResource(Res.string.downloads_options_groups), stringResource(Res.string.downloads_options_groups_detail), settings.followGroups) { on -> save { it.copy(followGroups = on) } }
            if (settings.followSkip.isNotEmpty()) {
                Text(stringResource(Res.string.downloads_options_stopped), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                settings.followSkip.forEach { id ->
                    val name by androidx.compose.runtime.produceState<String?>(null, id) { value = runCatching { actions.server.getItem(id).name }.getOrNull() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name ?: stringResource(Res.string.downloads_options_a_show), Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { downloads.skipFollowing(id, skip = false) } }) { Text(stringResource(Res.string.downloads_options_follow_again)) }
                    }
                }
            }
        }
    }
}

/** "Add a show": find a show to keep its next episodes here (then its own settings). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ShowPickerSheet(actions: AppActions, onDismiss: () -> Unit, onPick: (MediaItem) -> Unit) {
    var query by remember { mutableStateOf("") }
    val results by androidx.compose.runtime.produceState<List<MediaItem>?>(null, query) {
        if (query.length < 2) { value = null; return@produceState }
        kotlinx.coroutines.delay(300)
        value = runCatching { actions.server.search(query, emptySet()).shows }.getOrNull()
    }
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            androidx.compose.material3.OutlinedTextField(query, { query = it }, label = { Text(stringResource(Res.string.downloads_picker_find)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            LazyColumn(Modifier.padding(top = 8.dp)) {
                items(results.orEmpty().take(30), key = { it.id }) { show ->
                    ListItem(
                        modifier = Modifier.pressable({ onPick(show); onDismiss() }),
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        headlineContent = { Text(show.name) },
                        supportingContent = show.productionYear?.let { y -> { Text("$y") } },
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadSettingsCard(actions: AppActions, settings: DownloadSettings) {
    val downloads = actions.container.downloads
    val scope = rememberCoroutineScope()
    val hevcCapable = remember { "hevc" in actions.container.capabilities.video }
    Column(
        Modifier.padding(ScreenPadding).fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(Res.string.downloads_settings_quality), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DownloadQuality.entries.forEach { q ->
                FilterChip(selected = settings.quality == q, onClick = { scope.launch { downloads.updateSettings { it.copy(quality = q) } } }, label = { Text(q.label.text()) })
            }
        }
        SwitchRow(stringResource(Res.string.downloads_settings_wifi_only), null, settings.wifiOnly) { on -> scope.launch { downloads.updateSettings { it.copy(wifiOnly = on) } } }
        if (hevcCapable) {
            SwitchRow(stringResource(Res.string.downloads_settings_hevc), stringResource(Res.string.downloads_settings_hevc_detail), settings.hevc) { on ->
                scope.launch { downloads.updateSettings { it.copy(hevc = on) } }
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, detail: String?, checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(
        modifier.fillMaxWidth().selectable(checked, role = Role.Switch) { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun Thumb(r: DownloadRecord, actions: AppActions) {
    val local = actions.container.downloads.imagePath(r, poster = true)
    Box(Modifier.width(56.dp).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
        val model: Any? = local?.let { okio.Path.Companion.run { it.toPath() } } ?: actions.server.cardImage(r.item, CardShape.POSTER, 200)
        if (model != null) AsyncImage(model, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

private fun DownloadRecord.title() = if (item.kind == ItemKind.EPISODE) "S${item.seasonNumber ?: "?"}:E${item.indexNumber ?: "?"} · ${item.name}" else item.name

@Composable
private fun DoneRow(r: DownloadRecord, actions: AppActions, why: String?, onPlay: () -> Unit, onRemove: () -> Unit) {
    val user = r.item.user
    // A group's download: the group's state and its people mark; else the user's own.
    val group = r.watchGroupId?.let { id -> actions.container.partners.collectAsState().value?.groups?.firstOrNull { it.id == id } }
    val status = when {
        r.watchGroupId != null -> listOfNotNull(
            (group?.let { dev.nitrate.core.partners.Viewing.group(it) } ?: dev.nitrate.core.partners.Viewing.GROUP).text(),
            when {
                r.groupPlayed -> stringResource(Res.string.downloads_row_watched)
                r.groupPositionMs > 0 -> stringResource(Res.string.downloads_row_resume_at, formatClock(r.groupPositionMs))
                else -> null
            },
        ).joinToString(" · ")
        user.played -> stringResource(Res.string.downloads_row_watched)
        user.positionMs > 0 -> stringResource(Res.string.downloads_row_resume_at, formatClock(user.positionMs))
        else -> null
    }
    ListItem(
        modifier = Modifier.clickable(onClick = onPlay),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        leadingContent = { Thumb(r, actions) },
        headlineContent = { Text(r.title(), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (r.watchGroupId != null) Icon(NitrateIcons.Group, null, Modifier.padding(end = 4.dp).size(14.dp), tint = accentColor())
                Text(listOfNotNull(why, r.quality.label.text(), r.totalBytes?.let { DownloadSizing.formatBytes(it).text() }, status, stringResource(Res.string.downloads_row_not_synced).takeIf { r.unsent }).joinToString(" · "))
            }
        },
        trailingContent = {
            Row {
                IconButton(onClick = onPlay) { Icon(Icons.Default.PlayArrow, stringResource(Res.string.downloads_row_play)) }
                IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, stringResource(Res.string.downloads_row_delete)) }
            }
        },
    )
}

@Composable
private fun ActiveRow(r: DownloadRecord, actions: AppActions, onRemove: () -> Unit, onPause: () -> Unit, onResume: () -> Unit) {
    val status = when (r.state) {
        DownloadState.DOWNLOADING -> listOfNotNull(
            DownloadSizing.formatBytes(r.bytesDownloaded).text(),
            r.totalBytes?.let { if (r.quality.isOriginal) stringResource(Res.string.downloads_row_of, DownloadSizing.formatBytes(it).text()) else stringResource(Res.string.downloads_row_of_about, DownloadSizing.formatBytes(it).text()) },
        ).joinToString(" ")
        DownloadState.QUEUED -> r.error?.text() ?: stringResource(Res.string.downloads_state_queued)
        DownloadState.PAUSED -> stringResource(Res.string.downloads_state_paused)
        DownloadState.FAILED -> r.error?.text() ?: stringResource(Res.string.downloads_state_failed)
        DownloadState.COMPLETED -> ""
    }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        leadingContent = { Thumb(r, actions) },
        headlineContent = { Text(r.title(), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                val progress = r.progress
                if (r.state == DownloadState.DOWNLOADING && progress != null) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else if (r.state == DownloadState.DOWNLOADING) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Text("${r.quality.label.text()} · $status", color = if (r.state == DownloadState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        trailingContent = {
            Row {
                when (r.state) {
                    DownloadState.DOWNLOADING, DownloadState.QUEUED -> IconButton(onClick = onPause) { Icon(NitrateIcons.Pause, stringResource(Res.string.downloads_row_pause)) }
                    DownloadState.PAUSED -> IconButton(onClick = onResume) { Icon(NitrateIcons.Download, stringResource(Res.string.downloads_row_resume)) }
                    DownloadState.FAILED -> IconButton(onClick = onResume) { Icon(Icons.Default.Refresh, stringResource(Res.string.downloads_row_retry)) }
                    DownloadState.COMPLETED -> Unit
                }
                IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, stringResource(Res.string.downloads_row_cancel)) }
            }
        },
    )
}

/**
 * Download action for a movie or episode: progress while downloading, a tick when done. Tapping
 * opens the quality picker, or offers to delete a download.
 */
@Composable
fun DownloadAction(actions: AppActions, item: MediaItem, iconOnly: Boolean = false) {
    val downloads = actions.container.downloads
    val records by downloads.downloads.collectAsState(emptyList())
    val record = records.firstOrNull { it.itemId == item.id }
    var picking by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val accent = accentColor()

    val label = when (record?.state) {
        null -> stringResource(Res.string.downloads_action_download)
        DownloadState.COMPLETED -> stringResource(Res.string.downloads_action_downloaded)
        DownloadState.DOWNLOADING -> record.progress?.let { "${(it * 100).toInt()}%" } ?: stringResource(Res.string.downloads_action_downloading)
        DownloadState.FAILED -> stringResource(Res.string.downloads_state_failed)
        else -> stringResource(Res.string.downloads_state_queued)
    }
    // Sound (an audiobook, a song) is kept as it is: no quality or tracks to choose.
    val sound = item.kind == dev.nitrate.core.model.ItemKind.AUDIOBOOK || item.kind == dev.nitrate.core.model.ItemKind.AUDIO
    RoundAction(NitrateIcons.Download, label, onClick = {
        when {
            record != null -> confirmRemove = true
            sound -> scope.launch { downloads.enqueue(listOf(item), dev.nitrate.core.downloads.DownloadQuality.ORIGINAL, hevc = false) }
            else -> picking = true
        }
    }, active = record?.state == DownloadState.COMPLETED, iconOnly = iconOnly) {
        when (record?.state) {
            DownloadState.COMPLETED -> Icon(NitrateIcons.DownloadDone, label, tint = accent)
            DownloadState.DOWNLOADING -> {
                val p = record.progress
                if (p != null) CircularProgressIndicator(progress = { p }, modifier = Modifier.size(26.dp), strokeWidth = 3.dp, color = accent)
                else CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp, color = accent)
            }
            null -> Icon(NitrateIcons.Download, label, tint = androidx.compose.ui.graphics.Color.White)
            else -> Icon(NitrateIcons.Download, label, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (picking) DownloadDialog(actions, listOf(item), item.episodeLabel ?: item.name) { picking = false }
    if (confirmRemove && record != null) {
        NitrateDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(if (record.state == DownloadState.COMPLETED) stringResource(Res.string.downloads_remove_delete_title) else stringResource(Res.string.downloads_remove_cancel_title)) },
            text = { Text(stringResource(Res.string.downloads_remove_note)) },
            confirmButton = { TextButton(onClick = { scope.launch { downloads.remove(item.id) }; confirmRemove = false }) { Text(stringResource(Res.string.downloads_remove_delete)) } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(Res.string.downloads_remove_keep)) } },
        )
    }
}

/**
 * A show's page (and its seasons' and episodes'): "Download as you watch", the show's own rule for
 * keeping its next episodes here ([SmartDownloadDialog], as Downloads' "Add a show" sets it), or,
 * once set, what it keeps, to change it.
 */
@Composable
fun DownloadAsYouWatch(actions: AppActions, showId: String, showName: String, modifier: Modifier = Modifier) {
    val rules by actions.container.downloads.rules.collectAsState(emptyList())
    val rule = rules.firstOrNull { it.seriesId == showId }
    var open by remember { mutableStateOf(false) }
    val words = rule?.let { pluralStringResource(Res.plurals.downloads_as_you_watch_on, it.keep, it.keep) } ?: stringResource(Res.string.downloads_as_you_watch)
    Row(
        modifier.clip(pillShape()).pressable({ open = true }).padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(NitrateIcons.Auto, null, tint = accentColor(), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(words, color = accentTextColor(), style = MaterialTheme.typography.labelLarge)
    }
    if (open) SmartDownloadDialog(actions, MediaItem(showId, showName, ItemKind.SERIES), rule) { open = false }
}

/** "Auto" action on a show: keeps its next episodes downloaded. */

@Composable
fun SmartDownloadDialog(actions: AppActions, series: MediaItem, rule: SmartRule?, onDismiss: () -> Unit) {
    val downloads = actions.container.downloads
    val settings by downloads.settings.collectAsState(DownloadSettings())
    val scope = rememberCoroutineScope()
    var keep by remember { mutableStateOf(rule?.keep ?: 3) }
    var keepWatched by remember { mutableStateOf(rule?.deleteWatched == false) }
    var quality by remember { mutableStateOf(rule?.quality ?: settings.quality) }
    var working by remember { mutableStateOf(false) }
    val platformActions = dev.nitrate.mobile.platform.rememberPlatformActions()
    val askNotifications = dev.nitrate.mobile.platform.rememberNotificationPermission { }

    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.downloads_smart_title, series.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.downloads_smart_episodes), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 5, 10).forEach { n -> FilterChip(selected = keep == n, onClick = { keep = n }, label = { Text("$n") }) }
                }
                Text(stringResource(Res.string.downloads_smart_quality), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DownloadQuality.entries.forEach { q -> FilterChip(selected = quality == q, onClick = { quality = q }, label = { Text(q.label.text()) }) }
                }
                SwitchRow(stringResource(Res.string.downloads_smart_keep_watched), null, keepWatched) { keepWatched = it }
            }
        },
        confirmButton = {
            TextButton(enabled = !working, onClick = {
                // Progress shows as a notification: ask for that permission where needed.
                askNotifications { }
                working = true
                // Closed once saved: closing first would cancel this scope.
                scope.launch {
                    runCatching { downloads.setSmartRule(series, keep, quality, settings.hevc && !quality.isOriginal, deleteWatched = !keepWatched) }
                    onDismiss()
                }
            }) { Text(if (rule == null) stringResource(Res.string.downloads_smart_turn_on) else stringResource(Res.string.downloads_smart_save)) }
        },
        dismissButton = {
            if (rule != null) {
                TextButton(onClick = { scope.launch { downloads.removeSmartRule(series.id); onDismiss() } }) { Text(stringResource(Res.string.downloads_smart_turn_off)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            }
        },
    )
}

/** Picks a quality for [items] (one item, or a season's episodes) and queues them. */
@Composable
fun DownloadDialog(actions: AppActions, items: List<MediaItem>, title: String, onDismiss: () -> Unit) {
    val downloads = actions.container.downloads
    val settings by downloads.settings.collectAsState(DownloadSettings())
    val platformActions = dev.nitrate.mobile.platform.rememberPlatformActions()
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf<Result<List<DownloadOption>>?>(null) }
    var chosen by remember { mutableStateOf<DownloadQuality?>(null) }
    val askNotifications = dev.nitrate.mobile.platform.rememberNotificationPermission { }
    // Tracks: what it would start with (the show's or title's pick, else the server's), changeable
    // here; a season shows its first episode's and passes the choice on as the show's languages.
    var tracks by remember { mutableStateOf<dev.nitrate.core.playback.TrackSetup?>(null) }
    var picking by remember { mutableStateOf<dev.nitrate.core.model.StreamKind?>(null) }
    var burnIn by remember { mutableStateOf(false) }
    LaunchedEffect(items) { tracks = runCatching { actions.container.trackSetup(items.first()) }.getOrNull() }

    LaunchedEffect(items, settings.hevc) {
        // Sizes from the first item; for a season they're scaled by total runtime.
        options = runCatching {
            val first = downloads.options(items.first(), settings.hevc)
            if (items.size == 1) first else {
                val runtime = items.sumOf { it.runtimeMs ?: 0 }
                first.map { o ->
                    val bitrate = o.quality.totalBitrate(settings.hevc)
                    o.copy(estimatedBytes = if (bitrate != null) DownloadSizing.estimate(bitrate, runtime) else null)
                }
            }
        }
    }
    val list = options?.getOrNull()
    val selected = chosen ?: list?.firstOrNull { it.quality == settings.quality && it.worthwhile }?.quality ?: DownloadQuality.ORIGINAL

    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (items.size > 1) pluralStringResource(Res.plurals.downloads_dialog_title_episodes, items.size, items.size) else stringResource(Res.string.downloads_dialog_title)) },
        text = {
            Column {
                Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                when {
                    options == null -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator() }
                    list == null -> Text(stringResource(Res.string.server_unreachable, options?.exceptionOrNull()?.message.toString()), color = MaterialTheme.colorScheme.error)
                    else -> list.forEach { o ->
                        val size = o.estimatedBytes?.let { if (o.quality.isOriginal) DownloadSizing.formatBytes(it).text() else stringResource(Res.string.downloads_dialog_about, DownloadSizing.formatBytes(it).text()) }
                        val detail = when {
                            !o.worthwhile -> stringResource(Res.string.downloads_dialog_not_smaller)
                            o.quality.isOriginal -> listOfNotNull(size, stringResource(Res.string.downloads_dialog_full_quality)).joinToString(" · ")
                            else -> listOfNotNull(size, stringResource(Res.string.downloads_dialog_converted)).joinToString(" · ")
                        }
                        Row(
                            Modifier.fillMaxWidth().selectable(o.quality == selected, enabled = o.worthwhile, role = Role.RadioButton) { chosen = o.quality }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = o.quality == selected, onClick = null, enabled = o.worthwhile)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(o.quality.label.text(), style = MaterialTheme.typography.bodyLarge, color = if (o.worthwhile) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                tracks?.takeIf { it.hasChoices }?.let { t ->
                    Text(stringResource(Res.string.downloads_dialog_tracks), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TrackPill(stringResource(Res.string.downloads_dialog_audio), t.audioName.text()) { picking = dev.nitrate.core.model.StreamKind.AUDIO }
                        TrackPill(stringResource(Res.string.downloads_dialog_subtitles), t.subtitleName.text()) { picking = dev.nitrate.core.model.StreamKind.SUBTITLE }
                    }
                    if (!selected.isOriginal) {
                        Text(
                            stringResource(Res.string.downloads_dialog_smaller_audio),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
                        )
                        if (t.subtitleIndex >= 0) Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(Res.string.downloads_dialog_burn_in), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    stringResource(Res.string.downloads_dialog_burn_in_detail),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            androidx.compose.material3.Switch(checked = burnIn, onCheckedChange = { burnIn = it }, modifier = Modifier.labelled(stringResource(Res.string.downloads_dialog_burn_in_label)))
                        }
                    }
                }
                if (settings.wifiOnly) {
                    Text(stringResource(Res.string.downloads_dialog_wifi_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = list != null,
                onClick = {
                    askNotifications { }
                    // Closed once queued: closing first would cancel this scope.
                    scope.launch {
                        downloads.updateSettings { it.copy(quality = selected) }
                        val t = tracks
                        val request = dev.nitrate.core.downloads.TrackRequest(
                            audioIndex = t?.audioIndex, subtitleIndex = t?.subtitleIndex,
                            burnIn = burnIn && !selected.isOriginal && (t?.subtitleIndex ?: -1) >= 0,
                        )
                        // On a page entered from a watch group: the download is the group's (its plays count there).
                        downloads.enqueue(items.map { i -> actions.groupOf(i)?.let { g -> i.copy(watchGroupId = g) } ?: i }, selected, settings.hevc && !selected.isOriginal, request)
                        onDismiss()
                    }
                },
            ) { Text(stringResource(Res.string.downloads_dialog_download)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
    picking?.let { kind ->
        val t = tracks ?: return@let
        val audio = kind == dev.nitrate.core.model.StreamKind.AUDIO
        TrackPicker(
            if (audio) stringResource(Res.string.downloads_dialog_audio) else stringResource(Res.string.downloads_dialog_subtitles),
            if (audio) t.audioChoices() else t.subtitleChoices(),
            if (audio) t.audioIndex else t.subtitleIndex,
            onSelect = { index ->
                picking = null
                // Remembered for the show (or title), like a pick in the player.
                scope.launch { tracks = actions.container.pickTrack(items.first(), t, kind, index) }
            },
        ) { picking = null }
    }
}
