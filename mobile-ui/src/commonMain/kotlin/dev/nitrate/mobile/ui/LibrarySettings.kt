package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.admin.LibraryFetcher
import dev.nitrate.core.admin.LibraryMetadata
import dev.nitrate.core.admin.LibraryMetadataSettings
import dev.nitrate.core.admin.MetadataPlace
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.library_settings_artwork_local
import dev.nitrate.mobile.ui.res.library_settings_details_from
import dev.nitrate.mobile.ui.res.library_settings_every_days
import dev.nitrate.mobile.ui.res.library_settings_find
import dev.nitrate.mobile.ui.res.library_settings_images_from
import dev.nitrate.mobile.ui.res.library_settings_language_country
import dev.nitrate.mobile.ui.res.library_settings_language_named
import dev.nitrate.mobile.ui.res.library_settings_never
import dev.nitrate.mobile.ui.res.library_settings_nfo_files
import dev.nitrate.mobile.ui.res.library_settings_no_refresh
import dev.nitrate.mobile.ui.res.library_settings_pick_country
import dev.nitrate.mobile.ui.res.library_settings_pick_language
import dev.nitrate.mobile.ui.res.library_settings_read_failed
import dev.nitrate.mobile.ui.res.library_settings_refresh_auto
import dev.nitrate.mobile.ui.res.library_settings_refreshes_every
import dev.nitrate.mobile.ui.res.library_settings_save
import dev.nitrate.mobile.ui.res.library_settings_save_artwork
import dev.nitrate.mobile.ui.res.library_settings_saved
import dev.nitrate.mobile.ui.res.library_settings_saving
import dev.nitrate.mobile.ui.res.library_settings_server_country
import dev.nitrate.mobile.ui.res.library_settings_server_language
import dev.nitrate.mobile.ui.res.library_settings_server_own
import dev.nitrate.mobile.ui.res.library_settings_type_album
import dev.nitrate.mobile.ui.res.library_settings_type_artist
import dev.nitrate.mobile.ui.res.library_settings_type_audio
import dev.nitrate.mobile.ui.res.library_settings_type_book
import dev.nitrate.mobile.ui.res.library_settings_type_box_set
import dev.nitrate.mobile.ui.res.library_settings_type_episode
import dev.nitrate.mobile.ui.res.library_settings_type_movie
import dev.nitrate.mobile.ui.res.library_settings_type_music_video
import dev.nitrate.mobile.ui.res.library_settings_type_person
import dev.nitrate.mobile.ui.res.library_settings_type_season
import dev.nitrate.mobile.ui.res.library_settings_type_series
import dev.nitrate.mobile.ui.res.library_settings_type_video
import dev.nitrate.mobile.ui.res.library_settings_write_nfo
import dev.nitrate.mobile.ui.res.library_settings_write_nfo_note
import dev.nitrate.mobile.ui.res.save_failed
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.getString

/** The words Jellyfin's item kinds go by in a library's settings. */
@Composable
internal fun typeLabel(type: String) = when (type) {
    "Movie" -> stringResource(Res.string.library_settings_type_movie); "Series" -> stringResource(Res.string.library_settings_type_series); "Season" -> stringResource(Res.string.library_settings_type_season); "Episode" -> stringResource(Res.string.library_settings_type_episode)
    "MusicAlbum" -> stringResource(Res.string.library_settings_type_album); "MusicArtist" -> stringResource(Res.string.library_settings_type_artist); "Audio" -> stringResource(Res.string.library_settings_type_audio); "MusicVideo" -> stringResource(Res.string.library_settings_type_music_video)
    "BoxSet" -> stringResource(Res.string.library_settings_type_box_set); "Book" -> stringResource(Res.string.library_settings_type_book); "Video" -> stringResource(Res.string.library_settings_type_video); "Person" -> stringResource(Res.string.library_settings_type_person)
    else -> type
}

/**
 * Manage server → Libraries (admins): each library's metadata settings, as Jellyfin's dashboard
 * has them under Manage library: language and country, where artwork and NFO files go, how often
 * it refreshes, and which providers each kind of item asks, in order.
 */
@Composable
internal fun LibrariesPane(actions: AppActions, notify: (String) -> Unit) {
    var reload by remember { mutableStateOf(0) }
    val libraries by produceState<Result<List<LibraryMetadataSettings>>?>(null, reload) { value = runCatching { actions.server.libraryMetadataSettings() } }
    var editing by remember { mutableStateOf<LibraryMetadataSettings?>(null) }
    val savedText = stringResource(Res.string.library_settings_saved)
    val e = editing
    if (e != null) return LibraryEditor(actions, e, onDone = { saved -> editing = null; if (saved) { notify(savedText); reload++ } }, notify = notify)
    val list = libraries?.getOrNull()
    when {
        libraries == null -> Loading()
        list == null -> ErrorMessage(stringResource(Res.string.library_settings_read_failed, libraries?.exceptionOrNull()?.message.toString()))
        else -> LazyColumn(contentPadding = PaddingValues(ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.libraryId }) { lib ->
                Column(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).clickable { editing = lib }.padding(14.dp),
                ) {
                    Text(lib.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull(
                            lib.language?.let { stringResource(Res.string.library_settings_language_named, it) } ?: stringResource(Res.string.library_settings_server_language), lib.country,
                            if (lib.refreshDays > 0) pluralStringResource(Res.plurals.library_settings_refreshes_every, lib.refreshDays, lib.refreshDays) else stringResource(Res.string.library_settings_no_refresh),
                            stringResource(Res.string.library_settings_nfo_files).takeIf { lib.nfo == true }, stringResource(Res.string.library_settings_artwork_local).takeIf { lib.saveLocal },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryEditor(actions: AppActions, start: LibraryMetadataSettings, onDone: (Boolean) -> Unit, notify: (String) -> Unit) {
    var s by remember { mutableStateOf(start) }
    var saving by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<String?>(null) }
    val languages by produceState(emptyList<MetadataPlace>()) { value = runCatching { actions.server.metadataLanguages() }.getOrDefault(emptyList()) }
    val countries by produceState(emptyList<MetadataPlace>()) { value = runCatching { actions.server.metadataCountries() }.getOrDefault(emptyList()) }
    val scope = rememberCoroutineScope()
    dev.nitrate.mobile.platform.PlatformBackHandler { onDone(false) }
    LazyColumn(contentPadding = PaddingValues(ScreenPadding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { onDone(false) }) { Text(stringResource(Res.string.cancel)) }
                Button(enabled = !saving, onClick = {
                    saving = true
                    scope.launch {
                        runCatching { actions.server.saveLibraryMetadataSettings(s) }
                            .onSuccess { onDone(true) }
                            .onFailure { notify(getString(Res.string.save_failed, it.said().toString())); saving = false }
                    }
                }) { Text(if (saving) stringResource(Res.string.library_settings_saving) else stringResource(Res.string.library_settings_save)) }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.library_settings_language_country), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picking = "language" }) { Text(languages.firstOrNull { it.code == s.language }?.name ?: s.language ?: stringResource(Res.string.library_settings_server_language)) }
                    OutlinedButton(onClick = { picking = "country" }) { Text(countries.firstOrNull { it.code == s.country }?.name ?: s.country ?: stringResource(Res.string.library_settings_server_country)) }
                }
            }
        }
        item {
            SwitchLine(stringResource(Res.string.library_settings_save_artwork), null, s.saveLocal) { s = s.copy(saveLocal = it) }
        }
        s.nfo?.let { nfo -> item { SwitchLine(stringResource(Res.string.library_settings_write_nfo), stringResource(Res.string.library_settings_write_nfo_note), nfo) { s = s.copy(nfo = it) } } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.library_settings_refresh_auto), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LibraryMetadataSettings.REFRESH_DAYS.forEach { d -> FilterChip(s.refreshDays == d, { s = s.copy(refreshDays = d) }, label = { Text(if (d == 0) stringResource(Res.string.library_settings_never) else pluralStringResource(Res.plurals.library_settings_every_days, d, d)) }) }
                }
            }
        }
        s.types.forEachIndexed { ti, t ->
            item(key = "type-${t.type}") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(typeLabel(t.type), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (t.metadata.isNotEmpty()) FetcherList(stringResource(Res.string.library_settings_details_from), t.metadata) { list -> s = s.copy(types = s.types.mapIndexed { i, x -> if (i == ti) x.copy(metadata = list) else x }) }
                    if (t.images.isNotEmpty()) FetcherList(stringResource(Res.string.library_settings_images_from), t.images) { list -> s = s.copy(types = s.types.mapIndexed { i, x -> if (i == ti) x.copy(images = list) else x }) }
                }
            }
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = NavBarClearance)) }
    }
    picking?.let { what ->
        val options = if (what == "language") languages else countries
        var filter by remember { mutableStateOf("") }
        NitrateDialog(
            onDismissRequest = { picking = null },
            title = { Text(if (what == "language") stringResource(Res.string.library_settings_pick_language) else stringResource(Res.string.library_settings_pick_country)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(filter, { filter = it }, singleLine = true, label = { Text(stringResource(Res.string.library_settings_find)) }, modifier = Modifier.fillMaxWidth())
                    FadingLazyColumn(Modifier.heightIn(max = 360.dp)) {
                        item {
                            Text(stringResource(Res.string.library_settings_server_own), Modifier.fillMaxWidth().clickable {
                                s = if (what == "language") s.copy(language = null) else s.copy(country = null); picking = null
                            }.padding(vertical = 10.dp), color = accentColor())
                        }
                        items(options.filter { filter.isBlank() || it.name.contains(filter, true) || it.code.equals(filter, true) }, key = { it.code }) { o ->
                            Text("${o.name} (${o.code})", Modifier.fillMaxWidth().clickable {
                                s = if (what == "language") s.copy(language = o.code) else s.copy(country = o.code); picking = null
                            }.padding(vertical = 10.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

@Composable
private fun SwitchLine(title: String, note: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(on, onChange, Modifier.labelled(title))
    }
}

/** Providers in order, each on or off, moved with the arrows. */
@Composable
private fun FetcherList(title: String, list: List<LibraryFetcher>, onChange: (List<LibraryFetcher>) -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        list.forEachIndexed { i, f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(f.enabled, { onChange(LibraryMetadata.toggle(list, i)) }, Modifier.labelled(f.name))
                Text(f.name, Modifier.weight(1f).padding(start = 10.dp))
                TextButton(enabled = i > 0, onClick = { onChange(LibraryMetadata.move(list, i, -1)) }) { Text("▲") }
                TextButton(enabled = i < list.lastIndex, onClick = { onChange(LibraryMetadata.move(list, i, 1)) }) { Text("▼") }
            }
        }
    }
}
