package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.downloads.DownloadQuality
import dev.nitrate.core.downloads.DownloadSizing
import dev.nitrate.core.downloads.PickKind
import dev.nitrate.core.downloads.Trip
import dev.nitrate.core.downloads.TripDevice
import dev.nitrate.core.downloads.TripPick
import dev.nitrate.core.downloads.TripPlanner
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.lists.TvDialog
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** "Sat 20 Dec": trips run in whole days (midnight UTC, as the phone's date picker gives them). */
private fun day(ms: Long): String = SimpleDateFormat("EEE d MMM", Locale.getDefault()).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

@androidx.compose.runtime.Composable
private fun dates(trip: Trip) = pluralStringResource(R.plurals.trips_screen_dates, trip.days, day(trip.leaveMs), day(trip.returnMs), trip.days)

private val ROOMS: List<Long?> = listOf(null, 4_000_000_000, 8_000_000_000, 16_000_000_000, 32_000_000_000, 64_000_000_000, 128_000_000_000)
private val QUALITIES: List<DownloadQuality?> = listOf(null) + DownloadQuality.entries
private fun <T> List<T>.after(current: T): T = this[(indexOf(current) + 1).mod(size)]

/**
 * Settings → Your watching → Packing for a trip, on the TV: plan here with the remote; the phones,
 * tablets and laptop on the trip download their share (the TV itself streams with the travel
 * quality settings). The list of trips, with each device's share.
 */
@Composable
fun TripsScreen(container: AppContainer, onOpen: (String) -> Unit) {
    val list by container.trips.trips().collectAsState(emptyList())
    val first = remember { FocusRequester() }
    val now = remember { System.currentTimeMillis() }
    LaunchedEffect(Unit) { runCatching { container.settingsSync.syncNow() }; runCatching { first.requestFocus() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.trips_screen_title), style = MaterialTheme.typography.headlineMedium)
                Button(onClick = { onOpen("") }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.trips_screen_plan)) }
            }
        }
        items(list, key = { it.id }) { trip ->
            ListItem(
                selected = false,
                onClick = { onOpen(trip.id) },
                headlineContent = { Text(trip.name) },
                supportingContent = {
                    Text(stringResource(R.string.trips_screen_trip_line, dates(trip),
                        if (now >= trip.returnMs) stringResource(R.string.trips_screen_over) else if (now >= trip.leaveMs) stringResource(R.string.trips_screen_under_way) else TripPlanner.days(now, trip.leaveMs).let { pluralStringResource(R.plurals.trips_screen_days_to_go, it, it) },
                        trip.devices.joinToString { it.name }.ifEmpty { stringResource(R.string.trips_screen_no_device) }))
                },
            )
        }
    }
}

/** One trip's plan on the TV: name and dates, the devices carrying it, what to pack, top-ups. */
@Composable
fun TripScreen(container: AppContainer, tripId: String, onDone: () -> Unit) {
    val trips = container.trips
    val scope = rememberCoroutineScope()
    val stored by trips.trips().collectAsState(null)
    val packers by trips.packers().collectAsState(emptyList())
    val now = remember { System.currentTimeMillis() }
    var draft by remember { mutableStateOf<Trip?>(null) }
    LaunchedEffect(stored) {
        if (draft != null) return@LaunchedEffect
        val list = stored ?: return@LaunchedEffect
        val today = now - now.mod(TripPlanner.DAY_MS)
        draft = list.firstOrNull { it.id == tripId } ?: Trip(
            id = java.util.UUID.randomUUID().toString().replace("-", "").take(12), name = "",
            leaveMs = today + 7 * TripPlanner.DAY_MS, returnMs = today + 14 * TripPlanner.DAY_MS, createdMs = now,
        )
    }
    val trip = draft ?: return
    val isNew = stored?.none { it.id == trip.id } != false
    var dateFor by remember { mutableStateOf<String?>(null) }
    var pickOpen by remember { mutableStateOf<TripPick?>(null) }
    var adding by remember { mutableStateOf(false) }
    var filling by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    fun change(t: Trip) { draft = t }
    val defaultName = stringResource(R.string.trips_screen_default_name)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (isNew) stringResource(R.string.trips_screen_plan) else trip.name, style = MaterialTheme.typography.headlineMedium)
                TvTextField(trip.name, { change(trip.copy(name = it)) }, placeholder = stringResource(R.string.trips_screen_name_placeholder), modifier = Modifier.width(480.dp))
                Text(TripPlanner.summary(trip).text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { scope.launch { trips.save(trip.copy(name = trip.name.ifBlank { defaultName })); onDone() } }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.trips_screen_save)) }
                    if (!isNew) OutlinedButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.trips_screen_delete)) }
                }
            }
        }
        item { ListItem(selected = false, onClick = { dateFor = "leave" }, headlineContent = { Text(stringResource(R.string.trips_screen_leaving)) }, trailingContent = { Text(day(trip.leaveMs)) }) }
        item { ListItem(selected = false, onClick = { dateFor = "return" }, headlineContent = { Text(stringResource(R.string.trips_screen_back)) }, trailingContent = { Text(day(trip.returnMs)) }) }

        item { Text(stringResource(R.string.trips_screen_who_carries), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp)) }
        if (packers.isEmpty()) item {
            Text(stringResource(R.string.trips_screen_no_devices), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        packers.forEach { packer ->
            val device = trip.device(packer.deviceId)
            item(key = "p-${packer.deviceId}") {
                ListItem(
                    selected = false,
                    onClick = {
                        change(trip.copy(devices = if (device == null) trip.devices + TripDevice(packer.deviceId, packer.name) else trip.devices.filterNot { it.deviceId == packer.deviceId }))
                    },
                    headlineContent = { Text(packer.name) },
                    supportingContent = {
                        val free = packer.freeBytes?.let { stringResource(R.string.trips_screen_free, DownloadSizing.formatBytes(it).text()) } ?: stringResource(R.string.trips_screen_free_unknown)
                        val share = device?.let { TripPlanner.share(trip, it, packer.freeBytes, computer = packer.kind == "computer") }
                        Text("${packer.kind.replaceFirstChar { it.uppercase() }} · $free" + (share?.let { "\n" + it.describe().text() } ?: ""))
                    },
                    trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = device != null, onCheckedChange = null) },
                )
            }
            if (device != null) {
                item(key = "q-${packer.deviceId}") {
                    ListItem(
                        selected = false, onClick = { change(trip.copy(devices = trip.devices.map { if (it.deviceId == device.deviceId) it.copy(quality = QUALITIES.after(it.quality)) else it })) },
                        headlineContent = { Text(stringResource(R.string.trips_screen_quality_on, packer.name)) },
                        trailingContent = { Text(device.quality?.label?.text() ?: stringResource(R.string.trips_screen_quality_auto)) }, modifier = Modifier.padding(start = 32.dp),
                    )
                }
                item(key = "r-${packer.deviceId}") {
                    ListItem(
                        selected = false, onClick = { change(trip.copy(devices = trip.devices.map { if (it.deviceId == device.deviceId) it.copy(roomBytes = ROOMS.after(it.roomBytes)) else it })) },
                        headlineContent = { Text(stringResource(R.string.trips_screen_space_on, packer.name)) },
                        trailingContent = { Text(device.roomBytes?.let { DownloadSizing.formatBytes(it).text() } ?: stringResource(R.string.trips_screen_all_free_space)) }, modifier = Modifier.padding(start = 32.dp),
                    )
                }
            }
        }

        item {
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.trips_screen_what_to_pack), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(enabled = !filling, onClick = {
                    filling = true
                    scope.launch {
                        val plan = runCatching { trips.plan(trip.name, trip.leaveMs, trip.returnMs, trip.devices) }.getOrNull()
                        if (plan != null) change(trip.copy(hoursPerDay = plan.hoursPerDay, picks = trip.picks.filterNot { it.suggested } + plan.picks.filter { p -> trip.picks.none { it.id == p.id } }))
                        filling = false
                    }
                }) { Text(if (filling) stringResource(R.string.trips_screen_filling) else stringResource(R.string.trips_screen_fill)) }
                OutlinedButton(onClick = { adding = true }) { Text(stringResource(R.string.trips_screen_add)) }
            }
        }
        items(trip.picks, key = { "k-${it.id}" }) { pick ->
            ListItem(
                selected = false, onClick = { pickOpen = pick },
                headlineContent = { Text(pick.name) },
                supportingContent = {
                    val on = pick.devices?.let { ids -> trip.devices.filter { it.deviceId in ids }.joinToString { it.name } }
                    val words = on?.let { stringResource(R.string.trips_screen_pick_only_on, TripPlanner.pickWords(pick).text(), it) } ?: TripPlanner.pickWords(pick).text()
                    Text(if (pick.suggested) stringResource(R.string.trips_screen_pick_suggested, words) else words)
                },
            )
        }
        item {
            ListItem(
                selected = false, onClick = { change(trip.copy(topUpOnWifi = !trip.topUpOnWifi)) },
                headlineContent = { Text(stringResource(R.string.trips_screen_top_up)) },
                supportingContent = { Text(stringResource(R.string.trips_screen_top_up_detail)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = trip.topUpOnWifi, onCheckedChange = null) },
            )
        }
    }

    dateFor?.let { which ->
        val today = now - now.mod(TripPlanner.DAY_MS)
        val from = if (which == "leave") today else trip.leaveMs + TripPlanner.DAY_MS
        val current = if (which == "leave") trip.leaveMs else trip.returnMs
        val focus = remember { FocusRequester() }
        TvDialog(onDismiss = { dateFor = null }) {
            Text(if (which == "leave") stringResource(R.string.trips_screen_leaving) else stringResource(R.string.trips_screen_back), style = MaterialTheme.typography.titleLarge)
            LazyColumn(Modifier.height(560.dp)) {
                items((0 until 180).map { from + it * TripPlanner.DAY_MS }) { d ->
                    ListItem(
                        selected = d == current,
                        onClick = {
                            change(if (which == "leave") trip.copy(leaveMs = d, returnMs = maxOf(trip.returnMs, d + TripPlanner.DAY_MS)) else trip.copy(returnMs = d))
                            dateFor = null
                        },
                        headlineContent = { Text(day(d)) },
                        modifier = if (d == current || (current < from && d == from)) Modifier.focusRequester(focus) else Modifier,
                    )
                }
            }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        }
    }
    pickOpen?.let { open ->
        val pick = trip.picks.firstOrNull { it.id == open.id } ?: run { pickOpen = null; return }
        val focus = remember { FocusRequester() }
        fun edit(p: TripPick) = change(trip.copy(picks = trip.picks.map { if (it.id == p.id) p else it }))
        TvDialog(onDismiss = { pickOpen = null }) {
            Text(pick.name, style = MaterialTheme.typography.titleLarge)
            Text(TripPlanner.pickWords(pick).text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (pick.kind == PickKind.SHOW) {
                ListItem(selected = false, onClick = { edit(pick.copy(episodes = (pick.episodes ?: 1) + 1)) }, headlineContent = { Text(stringResource(R.string.trips_screen_one_more)) }, modifier = Modifier.focusRequester(focus))
                ListItem(selected = false, onClick = { edit(pick.copy(episodes = ((pick.episodes ?: 1) - 1).coerceAtLeast(1))) }, headlineContent = { Text(stringResource(R.string.trips_screen_one_fewer)) })
            }
            if (trip.devices.size > 1) trip.devices.forEach { d ->
                val on = pick.devices?.contains(d.deviceId) ?: true
                ListItem(
                    selected = false,
                    onClick = {
                        val now = pick.devices ?: trip.devices.map { it.deviceId }
                        val next = if (on) now - d.deviceId else now + d.deviceId
                        edit(pick.copy(devices = next.takeIf { it.toSet() != trip.devices.map { x -> x.deviceId }.toSet() }))
                    },
                    headlineContent = { Text(stringResource(R.string.trips_screen_on_device, d.name)) },
                    trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
                    modifier = if (pick.kind != PickKind.SHOW && d == trip.devices.first()) Modifier.focusRequester(focus) else Modifier,
                )
            }
            ListItem(
                selected = false, onClick = { change(trip.copy(picks = trip.picks.filterNot { it.id == pick.id })); pickOpen = null },
                headlineContent = { Text(stringResource(R.string.trips_screen_remove)) },
                modifier = if (pick.kind != PickKind.SHOW && trip.devices.size <= 1) Modifier.focusRequester(focus) else Modifier,
            )
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        }
    }
    if (adding) AddToTripPanel(container, onDismiss = { adding = false }) { item ->
        scope.launch {
            val pick = trips.pickFor(item)
            draft = draft?.let { t -> if (t.picks.any { it.id == pick.id }) t else t.copy(picks = t.picks + pick) }
        }
    }
    if (confirmDelete) TvDialog(onDismiss = { confirmDelete = false }) {
        val focus = remember { FocusRequester() }
        Text(stringResource(R.string.trips_screen_delete_title, trip.name), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.trips_screen_delete_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { confirmDelete = false }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.trips_screen_cancel)) }
            Button(onClick = { scope.launch { trips.delete(trip.id); onDone() } }) { Text(stringResource(R.string.trips_screen_delete)) }
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

/** Find a film, show or collection to pack, typed with the remote's keyboard. */
@Composable
private fun AddToTripPanel(container: AppContainer, onDismiss: () -> Unit, onPick: (MediaItem) -> Unit) {
    var query by remember { mutableStateOf("") }
    val results by produceState<List<MediaItem>>(emptyList(), query) {
        if (query.length < 2) { value = emptyList(); return@produceState }
        kotlinx.coroutines.delay(300)
        value = runCatching { container.server.search(query, container.searchAreas() - dev.nitrate.core.search.SearchArea.MUSIC - dev.nitrate.core.search.SearchArea.LIVE_TV) }.getOrNull()
            ?.let { it.shows + it.movies + it.collections + it.playlists + it.videos + it.episodes }.orEmpty().take(20)
    }
    val focus = remember { FocusRequester() }
    TvDialog(onDismiss = onDismiss, width = 640) {
        Text(stringResource(R.string.trips_screen_add_title), style = MaterialTheme.typography.titleLarge)
        TvTextField(query, { query = it }, placeholder = stringResource(R.string.trips_screen_find_placeholder), modifier = Modifier.fillMaxWidth().focusRequester(focus))
        results.forEach { item ->
            ListItem(
                selected = false, onClick = { onPick(item); onDismiss() },
                // An episode by its show and number only (no spoilers).
                headlineContent = { Text(if (item.kind == ItemKind.EPISODE) item.seriesName ?: stringResource(R.string.trips_screen_episode) else item.name) },
                supportingContent = {
                    Text(when (item.kind) {
                        ItemKind.SERIES -> stringResource(R.string.trips_screen_kind_show)
                        ItemKind.BOX_SET -> stringResource(R.string.trips_screen_kind_collection)
                        ItemKind.PLAYLIST -> stringResource(R.string.trips_screen_kind_playlist)
                        ItemKind.VIDEO, ItemKind.MUSIC_VIDEO -> stringResource(R.string.trips_screen_kind_video)
                        ItemKind.EPISODE -> "${item.seriesName ?: ""} · S${item.seasonNumber ?: "?"}:E${item.indexNumber ?: "?"}"
                        else -> listOfNotNull(stringResource(R.string.trips_screen_kind_film), item.productionYear?.toString()).joinToString(" · ")
                    })
                },
            )
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}
