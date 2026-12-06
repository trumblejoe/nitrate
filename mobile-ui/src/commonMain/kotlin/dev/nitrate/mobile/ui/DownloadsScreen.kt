package dev.nitrate.mobile.ui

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
import kotlinx.coroutines.launch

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
    val groups = remember(done, status) { hereGroups(done, status) }
    // Read once per change: the files aren't large in number.
    val used = remember(records) { downloads.bytesUsed() }
    val free = remember(records) { actions.container.downloadSpaceFree() }
    val keptUsed = remember(records) { dev.nitrate.core.downloads.Keeping.used(records) }
    val now = remember { dev.nitrate.android.nowMs() }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        item {
            Row(Modifier.padding(start = if (onBack != null) 4.dp else ScreenPadding, end = ScreenPadding, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Column(Modifier.weight(1f)) {
                    Text("Downloads", style = MaterialTheme.typography.headlineMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Black)
                    Text(
                        "${DownloadSizing.formatBytes(used)} used · ${DownloadSizing.formatBytes(free)} free",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        // Offered once: keep the next episodes of what the user's watching.
        if (!settings.follow && !settings.followOffered) item {
            Column(
                Modifier.padding(ScreenPadding).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(NitrateIcons.Auto, null, tint = accentColor(), modifier = Modifier.padding(end = 8.dp))
                    Text("Shows you are watching", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                }
                Text(
                    "Next ${settings.followCount} episodes of each, kept here · ${if (settings.wifiOnly) "Wi-Fi only" else "any network"} · up to ${DownloadSizing.formatBytes(settings.keepLimitBytes)}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.Button(onClick = { scope.launch { downloads.setFollow(true) } }) { Text("Turn on") }
                    TextButton(onClick = { scope.launch { downloads.declineFollow() } }) { Text("Not now") }
                }
            }
        }
        if (active.isNotEmpty()) {
            item { SectionTitle("In progress", Modifier.padding(top = 16.dp)) }
            items(active, key = { "a-${it.itemId}" }) { r ->
                ActiveRow(r, actions, onRemove = { removing = r }, onPause = { scope.launch { downloads.pause(r.itemId) } }, onResume = { scope.launch { downloads.resume(r.itemId) } })
            }
        }

        // Kept automatically.
        item { SectionTitle("Keep downloaded", Modifier.padding(top = 16.dp)) }
        item {
            SwitchRow(
                "Shows you are watching",
                if (settings.follow) followWords(settings) else null,
                settings.follow,
                Modifier.padding(horizontal = ScreenPadding),
            ) { on -> scope.launch { downloads.setFollow(on) } }
        }
        if (settings.follow || rules.isNotEmpty()) item {
            Text(
                "${DownloadSizing.formatBytes(keptUsed)} of ${DownloadSizing.formatBytes(settings.keepLimitBytes)} used" +
                    (status?.heldBack?.takeIf { it > 0 }?.let { " · $it more need room" } ?: ""),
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
                listOfNotNull("Next ${rule.keep}", rule.quality.label, "keeps watched ones".takeIf { !rule.deleteWatched }, src?.heldBack?.takeIf { it > 0 }?.let { "$it need room" }).joinToString(" · "),
                action = "Change",
            ) { changing = MediaItem(rule.seriesId, rule.seriesName, ItemKind.SERIES) }
        }
        if (settings.follow) items(sources.filter { !it.chosen && it.key !in chosenKeys }, key = { "src-${it.key}" }) { src ->
            KeptLine(
                src.name,
                listOfNotNull(
                    when (src.kind) {
                        dev.nitrate.core.downloads.KeepKind.SHOW -> "Next ${src.wanted}"
                        dev.nitrate.core.downloads.KeepKind.PLAYLIST -> "Playlist · next ${src.wanted}"
                        // Its name already says the group ("… · Group · Sam").
                        dev.nitrate.core.downloads.KeepKind.GROUP -> "Next ${src.wanted}"
                    },
                    src.heldBack.takeIf { it > 0 }?.let { "$it need room" },
                ).joinToString(" · "),
                action = if (src.kind == dev.nitrate.core.downloads.KeepKind.SHOW) "Stop" else null,
            ) { scope.launch { downloads.skipFollowing(src.key.removePrefix("show:"), skip = true) } }
        }
        item {
            Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { addShow = true }) { Text("Add a show") }
                if (settings.follow) TextButton(onClick = { followOptions = true }) { Text("Options") }
            }
        }

        // Trips this device packs for.
        item { SectionTitle("Trips", Modifier.padding(top = 8.dp)) }
        items(trips.filter { it.returnMs > now }, key = { "trip-${it.id}" }) { trip ->
            val ready = actions.container.trips.readinessHere(trip)
            ListItem(
                modifier = Modifier.pressable({ actions.nav.navigate(TripRoute(trip.id)) }),
                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                headlineContent = { Text(trip.name) },
                supportingContent = {
                    Column {
                        Text(tripDates(trip))
                        ready?.let { Text(it.describe(now, "this ${actions.container.trips.here?.kind ?: "device"}"), color = if (it.late) MaterialTheme.colorScheme.error else accentColor()) }
                    }
                },
            )
        }
        item {
            Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { actions.nav.navigate(TripRoute()) }) { Text("Plan a trip") }
                if (trips.any { it.returnMs <= now }) TextButton(onClick = { actions.nav.navigate(TripsRoute) }) { Text("Past trips") }
            }
        }

        // What's on this device.
        item { SectionTitle("On this device", Modifier.padding(top = 8.dp)) }
        if (records.isEmpty()) {
            item {
                Text(
                    "Nothing downloaded yet",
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
        item { SectionTitle("Settings", Modifier.padding(top = 16.dp)) }
        item { DownloadSettingsCard(actions, settings) }
    }

    removing?.let { r ->
        NitrateDialog(
            onDismissRequest = { removing = null },
            title = { Text(if (r.state == DownloadState.COMPLETED) "Delete download?" else "Cancel download?") },
            text = { Text(if (r.keptFor != null) "It stays on your server. Kept downloads may download it again while it is next." else "It stays on your server.") },
            confirmButton = { TextButton(onClick = { scope.launch { downloads.remove(r.itemId) }; removing = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep") } },
        )
    }
    if (followOptions) FollowOptionsSheet(actions, settings) { followOptions = false }
    if (addShow) ShowPickerSheet(actions, onDismiss = { addShow = false }) { changing = it }
    changing?.let { show -> SmartDownloadDialog(actions, show, rules.firstOrNull { it.seriesId == show.id }) { changing = null } }
}

/** "Next 3 · up to 10 GB · playlists and groups too". */
private fun followWords(s: DownloadSettings) = listOfNotNull(
    "Next ${s.followCount}",
    "up to ${DownloadSizing.formatBytes(s.keepLimitBytes)}",
    when {
        s.followPlaylists && s.followGroups -> "playlists and groups too"
        s.followPlaylists -> "playlists too"
        s.followGroups -> "groups too"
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
private fun hereGroups(done: List<DownloadRecord>, status: dev.nitrate.core.downloads.KeepStatus?): List<HereGroup> {
    val byKey = status?.sources.orEmpty().associateBy { it.key }
    val (inPlaylists, rest) = done.partition { it.keptFor?.startsWith("playlist:") == true }
    val out = mutableListOf<HereGroup>()
    inPlaylists.groupBy { it.keptFor!! }.forEach { (key, list) ->
        out += HereGroup(key, byKey[key]?.name ?: "Playlist", "Kept: a playlist you are part-way through", list.sortedBy { it.createdAtMs }, playlistId = key.removePrefix("playlist:"))
    }
    rest.filter { it.item.kind == ItemKind.EPISODE }
        .groupBy { it.item.seriesName ?: "Other" }
        .toList().sortedBy { it.first.lowercase() }
        .forEach { (series, eps) ->
            out += HereGroup("s-$series", series, null, eps.sortedWith(compareBy({ it.item.seasonNumber ?: 0 }, { it.item.indexNumber ?: 0 })))
        }
    rest.filter { it.item.kind != ItemKind.EPISODE }.sortedBy { it.item.name }.takeIf { it.isNotEmpty() }?.let { out += HereGroup("films", "Films and videos", null, it) }
    return out
}

/** Why one download is here, in a few words: "Kept", "Trip: Italy", "You downloaded" (null where its heading says it). */
private fun why(r: DownloadRecord, trips: List<dev.nitrate.core.downloads.Trip>, group: HereGroup): String? = when {
    group.why != null -> null
    r.tripId != null -> "Trip: " + (trips.firstOrNull { it.id == r.tripId }?.name ?: "past trip")
    r.keptFor != null || r.auto -> "Kept"
    else -> "You downloaded"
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
            Text("Shows you are watching", style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Text("Episodes kept · ${settings.followCount}", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.nitrate.core.downloads.Keeping.EPISODE_CHOICES.forEach { n -> FilterChip(selected = settings.followCount == n, onClick = { save { it.copy(followCount = n) } }, label = { Text("$n") }) }
            }
            Text("Room · ${DownloadSizing.formatBytes(settings.keepLimitBytes)}", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.nitrate.core.downloads.Keeping.LIMITS.forEach { b -> FilterChip(selected = settings.keepLimitBytes == b, onClick = { save { it.copy(keepLimitBytes = b) } }, label = { Text(DownloadSizing.formatBytes(b)) }) }
            }
            SwitchRow("Playlists you are part-way through", null, settings.followPlaylists) { on -> save { it.copy(followPlaylists = on) } }
            if (groupsThere) SwitchRow("Your watch groups' titles", "Counted for the group", settings.followGroups) { on -> save { it.copy(followGroups = on) } }
            if (settings.followSkip.isNotEmpty()) {
                Text("Stopped", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                settings.followSkip.forEach { id ->
                    val name by androidx.compose.runtime.produceState<String?>(null, id) { value = runCatching { actions.server.getItem(id).name }.getOrNull() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name ?: "A show", Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { downloads.skipFollowing(id, skip = false) } }) { Text("Follow again") }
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
            androidx.compose.material3.OutlinedTextField(query, { query = it }, label = { Text("Find a show") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
        Modifier.padding(ScreenPadding).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Default quality", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DownloadQuality.entries.forEach { q ->
                FilterChip(selected = settings.quality == q, onClick = { scope.launch { downloads.updateSettings { it.copy(quality = q) } } }, label = { Text(q.label) })
            }
        }
        SwitchRow("Download on Wi-Fi only", null, settings.wifiOnly) { on -> scope.launch { downloads.updateSettings { it.copy(wifiOnly = on) } } }
        if (hevcCapable) {
            SwitchRow("Smaller files (HEVC)", "About 40% smaller · slower to make", settings.hevc) { on ->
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
    Box(Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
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
            group?.let { dev.nitrate.core.partners.Viewing.group(it) } ?: dev.nitrate.core.partners.Viewing.GROUP,
            when {
                r.groupPlayed -> "Watched"
                r.groupPositionMs > 0 -> "Resume at ${formatClock(r.groupPositionMs)}"
                else -> null
            },
        ).joinToString(" · ")
        user.played -> "Watched"
        user.positionMs > 0 -> "Resume at ${formatClock(user.positionMs)}"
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
                Text(listOfNotNull(why, r.quality.label, r.totalBytes?.let(DownloadSizing::formatBytes), status, "Not synced".takeIf { r.unsent }).joinToString(" · "))
            }
        },
        trailingContent = {
            Row {
                IconButton(onClick = onPlay) { Icon(Icons.Default.PlayArrow, "Play") }
                IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, "Delete") }
            }
        },
    )
}

@Composable
private fun ActiveRow(r: DownloadRecord, actions: AppActions, onRemove: () -> Unit, onPause: () -> Unit, onResume: () -> Unit) {
    val status = when (r.state) {
        DownloadState.DOWNLOADING -> listOfNotNull(
            DownloadSizing.formatBytes(r.bytesDownloaded),
            r.totalBytes?.let { (if (r.quality.isOriginal) "of " else "of about ") + DownloadSizing.formatBytes(it) },
        ).joinToString(" ")
        DownloadState.QUEUED -> r.error ?: "Queued"
        DownloadState.PAUSED -> "Paused"
        DownloadState.FAILED -> r.error ?: "Failed"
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
                Text("${r.quality.label} · $status", color = if (r.state == DownloadState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        trailingContent = {
            Row {
                when (r.state) {
                    DownloadState.DOWNLOADING, DownloadState.QUEUED -> IconButton(onClick = onPause) { Icon(NitrateIcons.Pause, "Pause") }
                    DownloadState.PAUSED -> IconButton(onClick = onResume) { Icon(NitrateIcons.Download, "Resume") }
                    DownloadState.FAILED -> IconButton(onClick = onResume) { Icon(Icons.Default.Refresh, "Retry") }
                    DownloadState.COMPLETED -> Unit
                }
                IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, "Cancel") }
            }
        },
    )
}

/**
 * Download action for a movie or episode: progress while downloading, a tick when done. Tapping
 * opens the quality picker, or offers to delete a download.
 */
@Composable
fun DownloadAction(actions: AppActions, item: MediaItem) {
    val downloads = actions.container.downloads
    val records by downloads.downloads.collectAsState(emptyList())
    val record = records.firstOrNull { it.itemId == item.id }
    var picking by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val accent = accentColor()

    val label = when (record?.state) {
        null -> "Download"
        DownloadState.COMPLETED -> "Downloaded"
        DownloadState.DOWNLOADING -> record.progress?.let { "${(it * 100).toInt()}%" } ?: "Downloading"
        DownloadState.FAILED -> "Failed"
        else -> "Queued"
    }
    // Sound (an audiobook, a song) is kept as it is: no quality or tracks to choose.
    val sound = item.kind == dev.nitrate.core.model.ItemKind.AUDIOBOOK || item.kind == dev.nitrate.core.model.ItemKind.AUDIO
    RoundAction(NitrateIcons.Download, label, onClick = {
        when {
            record != null -> confirmRemove = true
            sound -> scope.launch { downloads.enqueue(listOf(item), dev.nitrate.core.downloads.DownloadQuality.ORIGINAL, hevc = false) }
            else -> picking = true
        }
    }, active = record?.state == DownloadState.COMPLETED) {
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
            title = { Text(if (record.state == DownloadState.COMPLETED) "Delete download?" else "Cancel download?") },
            text = { Text("It stays on your server.") },
            confirmButton = { TextButton(onClick = { scope.launch { downloads.remove(item.id) }; confirmRemove = false }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Keep") } },
        )
    }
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
        title = { Text("Keep ${series.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Episodes to keep", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 5, 10).forEach { n -> FilterChip(selected = keep == n, onClick = { keep = n }, label = { Text("$n") }) }
                }
                Text("Quality", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DownloadQuality.entries.forEach { q -> FilterChip(selected = quality == q, onClick = { quality = q }, label = { Text(q.label) }) }
                }
                SwitchRow("Keep watched ones", null, keepWatched) { keepWatched = it }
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
            }) { Text(if (rule == null) "Turn on" else "Save") }
        },
        dismissButton = {
            if (rule != null) {
                TextButton(onClick = { scope.launch { downloads.removeSmartRule(series.id); onDismiss() } }) { Text("Turn off") }
            } else {
                TextButton(onClick = onDismiss) { Text("Cancel") }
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
        title = { Text(if (items.size > 1) "Download ${items.size} episodes" else "Download") },
        text = {
            Column {
                Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                when {
                    options == null -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator() }
                    list == null -> Text("Could not reach the server: ${options?.exceptionOrNull()?.message}", color = MaterialTheme.colorScheme.error)
                    else -> list.forEach { o ->
                        val size = o.estimatedBytes?.let { (if (o.quality.isOriginal) "" else "about ") + DownloadSizing.formatBytes(it) }
                        val detail = when {
                            !o.worthwhile -> "Not smaller than the original"
                            o.quality.isOriginal -> listOfNotNull(size, "full quality").joinToString(" · ")
                            else -> listOfNotNull(size, "converted by your server").joinToString(" · ")
                        }
                        Row(
                            Modifier.fillMaxWidth().selectable(o.quality == selected, enabled = o.worthwhile, role = Role.RadioButton) { chosen = o.quality }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = o.quality == selected, onClick = null, enabled = o.worthwhile)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(o.quality.label, style = MaterialTheme.typography.bodyLarge, color = if (o.worthwhile) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                tracks?.takeIf { it.hasChoices }?.let { t ->
                    Text("Tracks", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TrackPill("Audio", t.audioName) { picking = dev.nitrate.core.model.StreamKind.AUDIO }
                        TrackPill("Subtitles", t.subtitleName) { picking = dev.nitrate.core.model.StreamKind.SUBTITLE }
                    }
                    if (!selected.isOriginal) {
                        Text(
                            "A smaller copy keeps only this audio.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
                        )
                        if (t.subtitleIndex >= 0) Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Burn in subtitles", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "Drawn into the picture · cannot be turned off",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            androidx.compose.material3.Switch(checked = burnIn, onCheckedChange = { burnIn = it }, modifier = Modifier.labelled("Burn-in subtitles"))
                        }
                    }
                }
                if (settings.wifiOnly) {
                    Text("Starts when connected to Wi-Fi.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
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
            ) { Text("Download") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    picking?.let { kind ->
        val t = tracks ?: return@let
        val audio = kind == dev.nitrate.core.model.StreamKind.AUDIO
        TrackPicker(
            if (audio) "Audio" else "Subtitles",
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
