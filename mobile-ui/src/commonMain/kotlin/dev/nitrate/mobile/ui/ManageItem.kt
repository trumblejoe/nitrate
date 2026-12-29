package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.android.words.text
import dev.nitrate.core.admin.ImageType
import dev.nitrate.core.admin.ItemImage
import dev.nitrate.core.admin.ItemMetadata
import dev.nitrate.core.admin.PersonCredit
import dev.nitrate.core.admin.RefreshMode
import dev.nitrate.core.admin.RemoteImage
import dev.nitrate.core.admin.RemoteMatch
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.library_settings_find
import dev.nitrate.mobile.ui.res.manage_item_add
import dev.nitrate.mobile.ui.res.manage_item_add_found
import dev.nitrate.mobile.ui.res.manage_item_add_yours
import dev.nitrate.mobile.ui.res.manage_item_all_done
import dev.nitrate.mobile.ui.res.manage_item_all_languages
import dev.nitrate.mobile.ui.res.manage_item_all_providers
import dev.nitrate.mobile.ui.res.manage_item_apply
import dev.nitrate.mobile.ui.res.manage_item_apply_failed
import dev.nitrate.mobile.ui.res.manage_item_as_library
import dev.nitrate.mobile.ui.res.manage_item_back
import dev.nitrate.mobile.ui.res.manage_item_best_size
import dev.nitrate.mobile.ui.res.manage_item_cast_crew
import dev.nitrate.mobile.ui.res.manage_item_check_now
import dev.nitrate.mobile.ui.res.manage_item_checking
import dev.nitrate.mobile.ui.res.manage_item_chip_add
import dev.nitrate.mobile.ui.res.manage_item_copy
import dev.nitrate.mobile.ui.res.manage_item_copy_report
import dev.nitrate.mobile.ui.res.manage_item_could_not_check
import dev.nitrate.mobile.ui.res.manage_item_credits_check
import dev.nitrate.mobile.ui.res.manage_item_credits_check_failed
import dev.nitrate.mobile.ui.res.manage_item_db_differs
import dev.nitrate.mobile.ui.res.manage_item_db_entry
import dev.nitrate.mobile.ui.res.manage_item_db_from
import dev.nitrate.mobile.ui.res.manage_item_db_from_ai
import dev.nitrate.mobile.ui.res.manage_item_db_from_contributor
import dev.nitrate.mobile.ui.res.manage_item_db_from_unknown
import dev.nitrate.mobile.ui.res.manage_item_db_use
import dev.nitrate.mobile.ui.res.manage_item_db_use_for
import dev.nitrate.mobile.ui.res.manage_item_delete
import dev.nitrate.mobile.ui.res.manage_item_delete_failed
import dev.nitrate.mobile.ui.res.manage_item_done
import dev.nitrate.mobile.ui.res.manage_item_external_ids
import dev.nitrate.mobile.ui.res.manage_item_field_age_rating
import dev.nitrate.mobile.ui.res.manage_item_field_airs_after_season
import dev.nitrate.mobile.ui.res.manage_item_field_airs_before_episode
import dev.nitrate.mobile.ui.res.manage_item_field_airs_before_season
import dev.nitrate.mobile.ui.res.manage_item_field_critics
import dev.nitrate.mobile.ui.res.manage_item_field_ended
import dev.nitrate.mobile.ui.res.manage_item_field_episode
import dev.nitrate.mobile.ui.res.manage_item_field_episode_order
import dev.nitrate.mobile.ui.res.manage_item_field_lock
import dev.nitrate.mobile.ui.res.manage_item_field_locked
import dev.nitrate.mobile.ui.res.manage_item_field_metadata_country
import dev.nitrate.mobile.ui.res.manage_item_field_metadata_language
import dev.nitrate.mobile.ui.res.manage_item_field_original_language
import dev.nitrate.mobile.ui.res.manage_item_field_original_title
import dev.nitrate.mobile.ui.res.manage_item_field_overview
import dev.nitrate.mobile.ui.res.manage_item_field_rating
import dev.nitrate.mobile.ui.res.manage_item_field_released
import dev.nitrate.mobile.ui.res.manage_item_field_season
import dev.nitrate.mobile.ui.res.manage_item_field_sort_title
import dev.nitrate.mobile.ui.res.manage_item_field_status
import dev.nitrate.mobile.ui.res.manage_item_field_tagline
import dev.nitrate.mobile.ui.res.manage_item_field_title
import dev.nitrate.mobile.ui.res.manage_item_field_year
import dev.nitrate.mobile.ui.res.manage_item_file
import dev.nitrate.mobile.ui.res.manage_item_find
import dev.nitrate.mobile.ui.res.manage_item_fix_run_finished
import dev.nitrate.mobile.ui.res.manage_item_fixing
import dev.nitrate.mobile.ui.res.manage_item_from_link
import dev.nitrate.mobile.ui.res.manage_item_from_provider
import dev.nitrate.mobile.ui.res.manage_item_from_providers
import dev.nitrate.mobile.ui.res.manage_item_genres
import dev.nitrate.mobile.ui.res.manage_item_hide_small
import dev.nitrate.mobile.ui.res.manage_item_how_it_looks
import dev.nitrate.mobile.ui.res.manage_item_id_hint_movie
import dev.nitrate.mobile.ui.res.manage_item_id_hint_series
import dev.nitrate.mobile.ui.res.manage_item_id_not_recognised
import dev.nitrate.mobile.ui.res.manage_item_id_or_link
import dev.nitrate.mobile.ui.res.manage_item_identified_as
import dev.nitrate.mobile.ui.res.manage_item_identify_unsupported
import dev.nitrate.mobile.ui.res.manage_item_image_address
import dev.nitrate.mobile.ui.res.manage_item_image_at_address
import dev.nitrate.mobile.ui.res.manage_item_image_main
import dev.nitrate.mobile.ui.res.manage_item_image_set
import dev.nitrate.mobile.ui.res.manage_item_image_small
import dev.nitrate.mobile.ui.res.manage_item_language_not_set
import dev.nitrate.mobile.ui.res.manage_item_link
import dev.nitrate.mobile.ui.res.manage_item_load_images_failed
import dev.nitrate.mobile.ui.res.manage_item_load_metadata_failed
import dev.nitrate.mobile.ui.res.manage_item_lock_item
import dev.nitrate.mobile.ui.res.manage_item_locked_against_refreshes
import dev.nitrate.mobile.ui.res.manage_item_logged_for_admins
import dev.nitrate.mobile.ui.res.manage_item_main_backdrop_set
import dev.nitrate.mobile.ui.res.manage_item_make_main
import dev.nitrate.mobile.ui.res.manage_item_manage
import dev.nitrate.mobile.ui.res.manage_item_move_failed
import dev.nitrate.mobile.ui.res.manage_item_new_image
import dev.nitrate.mobile.ui.res.manage_item_no_matches
import dev.nitrate.mobile.ui.res.manage_item_none
import dev.nitrate.mobile.ui.res.manage_item_none_filtered
import dev.nitrate.mobile.ui.res.manage_item_none_found
import dev.nitrate.mobile.ui.res.manage_item_none_in_language
import dev.nitrate.mobile.ui.res.manage_item_numbering
import dev.nitrate.mobile.ui.res.manage_item_on_dark
import dev.nitrate.mobile.ui.res.manage_item_on_light
import dev.nitrate.mobile.ui.res.manage_item_open_on
import dev.nitrate.mobile.ui.res.manage_item_order_aired
import dev.nitrate.mobile.ui.res.manage_item_order_change_action
import dev.nitrate.mobile.ui.res.manage_item_order_change_body
import dev.nitrate.mobile.ui.res.manage_item_order_change_title
import dev.nitrate.mobile.ui.res.manage_item_order_others
import dev.nitrate.mobile.ui.res.manage_item_order_others_note
import dev.nitrate.mobile.ui.res.manage_item_person_name
import dev.nitrate.mobile.ui.res.manage_item_person_role
import dev.nitrate.mobile.ui.res.manage_item_picked
import dev.nitrate.mobile.ui.res.manage_item_placement_done
import dev.nitrate.mobile.ui.res.manage_item_play
import dev.nitrate.mobile.ui.res.manage_item_provider
import dev.nitrate.mobile.ui.res.manage_item_reading_it
import dev.nitrate.mobile.ui.res.manage_item_refresh
import dev.nitrate.mobile.ui.res.manage_item_refresh_failed
import dev.nitrate.mobile.ui.res.manage_item_refresh_started
import dev.nitrate.mobile.ui.res.manage_item_regenerate_thumbnails
import dev.nitrate.mobile.ui.res.manage_item_remove
import dev.nitrate.mobile.ui.res.manage_item_replace_images
import dev.nitrate.mobile.ui.res.manage_item_replaces_current
import dev.nitrate.mobile.ui.res.manage_item_save_changes
import dev.nitrate.mobile.ui.res.manage_item_saved
import dev.nitrate.mobile.ui.res.manage_item_saving
import dev.nitrate.mobile.ui.res.manage_item_search
import dev.nitrate.mobile.ui.res.manage_item_search_failed
import dev.nitrate.mobile.ui.res.manage_item_search_images_failed
import dev.nitrate.mobile.ui.res.manage_item_searching_by
import dev.nitrate.mobile.ui.res.manage_item_set_image_failed
import dev.nitrate.mobile.ui.res.manage_item_skip
import dev.nitrate.mobile.ui.res.manage_item_specials_order
import dev.nitrate.mobile.ui.res.manage_item_stop
import dev.nitrate.mobile.ui.res.manage_item_studios
import dev.nitrate.mobile.ui.res.manage_item_tab_details
import dev.nitrate.mobile.ui.res.manage_item_tab_identify
import dev.nitrate.mobile.ui.res.manage_item_tab_images
import dev.nitrate.mobile.ui.res.manage_item_tab_refresh
import dev.nitrate.mobile.ui.res.manage_item_tags
import dev.nitrate.mobile.ui.res.manage_item_textless_only
import dev.nitrate.mobile.ui.res.manage_item_the_image
import dev.nitrate.mobile.ui.res.manage_item_theme_music
import dev.nitrate.mobile.ui.res.manage_item_theme_none
import dev.nitrate.mobile.ui.res.manage_item_theme_one_own
import dev.nitrate.mobile.ui.res.manage_item_theme_one_series
import dev.nitrate.mobile.ui.res.manage_item_theme_songs_own
import dev.nitrate.mobile.ui.res.manage_item_theme_songs_series
import dev.nitrate.mobile.ui.res.manage_item_upload
import dev.nitrate.mobile.ui.res.manage_item_use_it
import dev.nitrate.mobile.ui.res.manage_item_use_match
import dev.nitrate.mobile.ui.res.manage_item_use_this
import dev.nitrate.mobile.ui.res.save_failed
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private enum class ManageTab(val label: StringResource) { DETAILS(Res.string.manage_item_tab_details), IDENTIFY(Res.string.manage_item_tab_identify), IMAGES(Res.string.manage_item_tab_images), REFRESH(Res.string.manage_item_tab_refresh) }

/** Fields that can be locked against metadata refreshes, by Jellyfin's names. */
/** Locks one field against refreshes (or shows it's locked with the whole item). */
@Composable
private fun LockButton(meta: ItemMetadata, field: dev.nitrate.core.admin.LockableField, onChange: (ItemMetadata) -> Unit) {
    val locked = meta.lockData || meta.lockedFields.any { dev.nitrate.core.admin.LockableField.of(it) == field }
    IconButton(enabled = !meta.lockData, onClick = {
        val now = meta.lockedFields.mapNotNull(dev.nitrate.core.admin.LockableField::of).toSet()
        onChange(meta.copy(lockedFields = (if (field in now) now - field else now + field).sortedBy { it.ordinal }.map { it.wire }))
    }) {
        Icon(
            androidx.compose.material.icons.Icons.Default.Lock,
            if (locked) stringResource(Res.string.manage_item_field_locked, field.label.text()) else stringResource(Res.string.manage_item_field_lock, field.label.text()),
            tint = if (locked) accentColor() else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
        )
    }
}

/**
 * Where the title's file is on the server, read only: folder and file names often say which film,
 * year or edition it is, which helps when correcting a match. Copy puts it on the clipboard.
 */
@Composable
private fun FilePathRow(path: String) {
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(Res.string.manage_item_file), style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.text.selection.SelectionContainer(Modifier.weight(1f)) {
                Text(path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.TextButton(onClick = { platform.copy(path, "File path") }) { Text(stringResource(Res.string.manage_item_copy)) }
        }
    }
}

/** A title's theme music (its own, or its series'), with a preview; how to add some when there's none. */
@Composable
private fun ThemeMusicInfoRow(actions: AppActions, item: MediaItem) {
    val info by androidx.compose.runtime.produceState<Result<dev.nitrate.core.model.ThemeMusicInfo>?>(null, item.id) {
        value = runCatching { actions.server.themeMusicInfo(item.id) }
    }
    var playing by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(item.id) { onDispose { if (playing) actions.container.themeMusic.stop() } }
    val i = info?.getOrNull()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(Res.string.manage_item_theme_music), style = MaterialTheme.typography.titleSmall)
        when {
            info == null -> Text(stringResource(Res.string.manage_item_checking), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            i == null -> Text(stringResource(Res.string.manage_item_could_not_check), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            i.songs.isEmpty() -> Text(
                stringResource(Res.string.manage_item_theme_none),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (i.inheritedFrom(item.id) != null) {
                        if (i.songs.size == 1) stringResource(Res.string.manage_item_theme_one_series, i.songs.first().name) else pluralStringResource(Res.plurals.manage_item_theme_songs_series, i.songs.size, i.songs.size)
                    } else {
                        if (i.songs.size == 1) stringResource(Res.string.manage_item_theme_one_own, i.songs.first().name) else pluralStringResource(Res.plurals.manage_item_theme_songs_own, i.songs.size, i.songs.size)
                    },
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    if (playing) actions.container.themeMusic.stop() else actions.container.themeMusic.show(item.id)
                    playing = !playing
                }) { Text(if (playing) stringResource(Res.string.manage_item_stop) else stringResource(Res.string.manage_item_play)) }
            }
        }
    }
}

/**
 * Admins and metadata editors (Companion feature `metadata`, which checks and logs each change and
 * says why when it refuses one): edit an item's metadata, identify it, manage its images, refresh
 * it. Nothing here deletes the title or touches library settings.
 */
@Composable
fun ManageItemScreen(actions: AppActions, itemId: String, images: Boolean = false, fixRun: List<dev.nitrate.core.admin.FixStep> = emptyList()) {
    val server = actions.server
    val account by actions.container.account.collectAsState()
    // The overview's "Fix these": titles in turn, each on Images with the found pictures it needs; picking one moves on.
    var at by rememberSaveable { mutableIntStateOf(0) }
    val step = fixRun.getOrNull(at)
    val shownId = step?.itemId ?: itemId
    val item by produceState<MediaItem?>(null, shownId) { value = null; value = runCatching { server.getItem(shownId) }.getOrNull() }
    var tab by rememberSaveable { mutableStateOf(if (images || fixRun.isNotEmpty()) ManageTab.IMAGES else ManageTab.DETAILS) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun notify(message: String) = scope.launch { snack.showSnackbar(message) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                BackButton(stringResource(Res.string.manage_item_back), onBack = { actions.nav.popBackStack() })
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.manage_item_manage), style = MaterialTheme.typography.labelLarge, color = accentColor())
                    Text(item?.let { it.episodeLabel ?: it.name }.orEmpty(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (account?.let { !it.isAdmin && it.metadataEditor.isEditor } == true) Text(
                        stringResource(Res.string.manage_item_logged_for_admins),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TaskTabs(ManageTab.entries.map { stringResource(it.label) }, tab.ordinal, onSelect = { tab = ManageTab.entries[it] })
            if (fixRun.isNotEmpty()) Row(
                Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 6.dp).background(accentColor().copy(alpha = 0.14f), MaterialTheme.shapes.small).padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (step == null) pluralStringResource(Res.plurals.manage_item_fix_run_finished, fixRun.size, fixRun.size) else stringResource(Res.string.manage_item_fixing, at + 1, fixRun.size, step.title.text(), step.type.lower.text()),
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (step != null) TextButton(onClick = { at++ }) { Text(stringResource(Res.string.manage_item_skip)) } else TextButton(onClick = { actions.nav.popBackStack() }) { Text(stringResource(Res.string.manage_item_done)) }
            }
            val i = item
            if (fixRun.isNotEmpty() && step == null) Text(stringResource(Res.string.manage_item_all_done), modifier = Modifier.padding(ScreenPadding))
            else if (i == null) Loading() else when (tab) {
                ManageTab.DETAILS -> MetadataEditor(actions, i, ::notify)
                ManageTab.IDENTIFY -> IdentifyPane(actions, i, ::notify)
                ManageTab.IMAGES -> androidx.compose.runtime.key(i.id) { ImagesPane(actions, i, openOn = step?.type, onPlaced = { if (step != null) at++ }, notify = ::notify) }
                ManageTab.REFRESH -> RefreshPane(actions, i, ::notify)
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

@Composable
private fun MetadataEditor(actions: AppActions, item: MediaItem, notify: (String) -> Unit) {
    val server = actions.server
    var loaded by remember { mutableStateOf<Result<ItemMetadata>?>(null) }
    var m by remember { mutableStateOf<ItemMetadata?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(item.id) {
        loaded = runCatching { server.metadata(item.id) }
        m = loaded?.getOrNull()
    }
    // What the Nitrate Metadata DB plugin would fill, to mark the values that are the database's (none without it).
    val db by produceState(dev.nitrate.core.admin.DatabaseValues.NONE, item.id) {
        value = runCatching { server.databaseValues(item.id) }.getOrDefault(dev.nitrate.core.admin.DatabaseValues.NONE)
    }
    // The show's versions in the database, for the Episode order list (none without the plugin).
    val versions by produceState(emptyList<dev.nitrate.core.admin.EpisodeVersion>(), db.entryId) {
        value = db.entryId?.takeIf { item.kind == ItemKind.SERIES }?.let { runCatching { server.episodeVersions(it) }.getOrNull() }.orEmpty()
    }
    val meta = m
    when {
        loaded == null -> { Loading(); return }
        meta == null -> { ErrorMessage(stringResource(Res.string.manage_item_load_metadata_failed, loaded?.exceptionOrNull()?.message.toString())); return }
    }
    meta!!
    val episodic = item.kind == ItemKind.EPISODE || item.kind == ItemKind.SEASON
    val account by actions.container.account.collectAsState()
    var reordering by remember { mutableStateOf(false) }
    fun save() {
        saving = true
        scope.launch {
            val again = account?.isAdmin != false && dev.nitrate.core.admin.EpisodeOrders.needsRefresh(loaded?.getOrNull(), meta)
            runCatching { server.saveMetadata(meta) }
                .onSuccess {
                    loaded = Result.success(meta)
                    notify(getString(Res.string.manage_item_saved))
                    if (again) runCatching { server.refreshItem(item.id, dev.nitrate.core.admin.RefreshMode.REPLACE_ALL, replaceImages = false, regenerateTrickplay = false) }
                        .onFailure { notify(getString(Res.string.manage_item_refresh_failed, it.said().toString())) }
                }
                .onFailure { notify(getString(Res.string.save_failed, it.said().toString())) }
            saving = false
        }
    }
    if (reordering) NitrateDialog(
        onDismissRequest = { reordering = false },
        title = { Text(stringResource(Res.string.manage_item_order_change_title)) },
        text = { Text(stringResource(Res.string.manage_item_order_change_body)) },
        confirmButton = { TextButton(onClick = { reordering = false; save() }) { Text(stringResource(Res.string.manage_item_order_change_action)) } },
        dismissButton = { TextButton(onClick = { reordering = false }) { Text(stringResource(Res.string.cancel)) } },
    )
    val languages by produceState(emptyList<dev.nitrate.core.admin.MetadataPlace>()) { value = runCatching { server.metadataLanguages() }.getOrDefault(emptyList()) }
    val countries by produceState(emptyList<dev.nitrate.core.admin.MetadataPlace>()) { value = runCatching { server.metadataCountries() }.getOrDefault(emptyList()) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fadingScroll().padding(ScreenPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            meta.path?.let { FilePathRow(it) }
            db.entryId?.let { Text(stringResource(Res.string.manage_item_db_entry, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            ThemeMusicInfoRow(actions, item)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(stringResource(Res.string.manage_item_field_title), meta.name, Modifier.weight(1f)) { m = meta.copy(name = it) }
                LockButton(meta, dev.nitrate.core.admin.LockableField.NAME) { m = it }
            }
            DbLine(db, dev.nitrate.core.admin.DbField.NAME, meta, stringResource(Res.string.manage_item_field_title)) { m = it }
            Field(stringResource(Res.string.manage_item_field_original_title), meta.originalTitle.orEmpty()) { m = meta.copy(originalTitle = it) }
            DbLine(db, dev.nitrate.core.admin.DbField.ORIGINAL_TITLE, meta, stringResource(Res.string.manage_item_field_original_title)) { m = it }
            if (item.kind in ORIGINAL_LANGUAGE_KINDS) OriginalLanguage(languages, db, meta) { m = it }
            Field(stringResource(Res.string.manage_item_field_sort_title), meta.sortName.orEmpty()) { m = meta.copy(sortName = it) }
            Field(stringResource(Res.string.manage_item_field_tagline), meta.tagline.orEmpty()) { m = meta.copy(tagline = it) }
            DbLine(db, dev.nitrate.core.admin.DbField.TAGLINE, meta, stringResource(Res.string.manage_item_field_tagline)) { m = it }
            Row(verticalAlignment = Alignment.Top) {
                Field(stringResource(Res.string.manage_item_field_overview), meta.overview.orEmpty(), Modifier.weight(1f), lines = 5) { m = meta.copy(overview = it) }
                LockButton(meta, dev.nitrate.core.admin.LockableField.OVERVIEW) { m = it }
            }
            DbLine(db, dev.nitrate.core.admin.DbField.OVERVIEW, meta, stringResource(Res.string.manage_item_field_overview)) { m = it }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(stringResource(Res.string.manage_item_field_year), meta.productionYear?.toString().orEmpty(), Modifier.weight(1f), number = true) { m = meta.copy(productionYear = it.toIntOrNull()) }
                Field(stringResource(Res.string.manage_item_field_released), meta.premiereDate.orEmpty(), Modifier.weight(2f)) { m = meta.copy(premiereDate = it) }
            }
            DbLine(db, dev.nitrate.core.admin.DbField.YEAR, meta, stringResource(Res.string.manage_item_field_year)) { m = it }
            DbLine(db, dev.nitrate.core.admin.DbField.PREMIERE_DATE, meta, stringResource(Res.string.manage_item_field_released)) { m = it }
            if (item.kind == ItemKind.SERIES) {
                Field(stringResource(Res.string.manage_item_field_ended), meta.endDate.orEmpty()) { m = meta.copy(endDate = it) }
                DbLine(db, dev.nitrate.core.admin.DbField.END_DATE, meta, stringResource(Res.string.manage_item_field_ended)) { m = it }
                val states = dev.nitrate.core.admin.SeriesState.choices.map { (key, name) -> key to name.text() }
                PickLine(stringResource(Res.string.manage_item_field_status), meta.status?.let { v -> states.firstOrNull { it.first == v }?.second ?: v }, stringResource(Res.string.manage_item_language_not_set), states) { m = meta.copy(status = it) }
                EpisodeOrderLine(dev.nitrate.core.admin.EpisodeOrders.choices(versions, meta)) { m = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(stringResource(Res.string.manage_item_field_age_rating), meta.officialRating.orEmpty(), Modifier.weight(1f)) { m = meta.copy(officialRating = it) }
                LockButton(meta, dev.nitrate.core.admin.LockableField.OFFICIAL_RATING) { m = it }
                Field(stringResource(Res.string.manage_item_field_rating), meta.communityRating?.toString().orEmpty(), Modifier.weight(1f), number = true) { m = meta.copy(communityRating = it.toFloatOrNull()) }
                Field(stringResource(Res.string.manage_item_field_critics), meta.criticRating?.toInt()?.toString().orEmpty(), Modifier.weight(1f), number = true) { m = meta.copy(criticRating = it.toFloatOrNull()) }
            }
            DbLine(db, dev.nitrate.core.admin.DbField.OFFICIAL_RATING, meta, stringResource(Res.string.manage_item_field_age_rating)) { m = it }
            if (episodic) {
                Text(stringResource(Res.string.manage_item_numbering), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (item.kind == ItemKind.EPISODE) Field(stringResource(Res.string.manage_item_field_season), meta.parentIndexNumber?.toString().orEmpty(), Modifier.weight(1f), number = true) { m = meta.copy(parentIndexNumber = it.toIntOrNull()) }
                    Field(if (item.kind == ItemKind.EPISODE) stringResource(Res.string.manage_item_field_episode) else stringResource(Res.string.manage_item_field_season), meta.indexNumber?.toString().orEmpty(), Modifier.weight(1f), number = true) { m = meta.copy(indexNumber = it.toIntOrNull()) }
                }
                DbLine(db, dev.nitrate.core.admin.DbField.SEASON, meta, stringResource(Res.string.manage_item_field_season)) { m = it }
                DbLine(db, dev.nitrate.core.admin.DbField.NUMBER, meta, if (item.kind == ItemKind.EPISODE) stringResource(Res.string.manage_item_field_episode) else stringResource(Res.string.manage_item_field_season)) { m = it }
                if (item.kind == ItemKind.EPISODE) {
                    Text(stringResource(Res.string.manage_item_specials_order), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Field(stringResource(Res.string.manage_item_field_airs_before_season), meta.airsBeforeSeason?.toString().orEmpty(), Modifier.weight(1f), number = true) { m = meta.copy(airsBeforeSeason = it.toIntOrNull()) }
                        Field(stringResource(Res.string.manage_item_field_airs_before_episode), meta.airsBeforeEpisode?.toString().orEmpty(), Modifier.weight(1f), number = true) { m = meta.copy(airsBeforeEpisode = it.toIntOrNull()) }
                        Field(stringResource(Res.string.manage_item_field_airs_after_season), meta.airsAfterSeason?.toString().orEmpty(), Modifier.weight(1f), number = true) { m = meta.copy(airsAfterSeason = it.toIntOrNull()) }
                    }
                    DbLine(db, dev.nitrate.core.admin.DbField.AIRS_BEFORE_SEASON, meta, stringResource(Res.string.manage_item_field_airs_before_season)) { m = it }
                    DbLine(db, dev.nitrate.core.admin.DbField.AIRS_BEFORE_EPISODE, meta, stringResource(Res.string.manage_item_field_airs_before_episode)) { m = it }
                    DbLine(db, dev.nitrate.core.admin.DbField.AIRS_AFTER_SEASON, meta, stringResource(Res.string.manage_item_field_airs_after_season)) { m = it }
                }
            }
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) { ChipList(stringResource(Res.string.manage_item_genres), meta.genres) { m = meta.copy(genres = it) } }
                LockButton(meta, dev.nitrate.core.admin.LockableField.GENRES) { m = it }
            }
            DbLine(db, dev.nitrate.core.admin.DbField.GENRES, meta, stringResource(Res.string.manage_item_genres)) { m = it }
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) { ChipList(stringResource(Res.string.manage_item_tags), meta.tags) { m = meta.copy(tags = it) } }
                LockButton(meta, dev.nitrate.core.admin.LockableField.TAGS) { m = it }
            }
            DbLine(db, dev.nitrate.core.admin.DbField.TAGS, meta, stringResource(Res.string.manage_item_tags)) { m = it }
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) { ChipList(stringResource(Res.string.manage_item_studios), meta.studios) { m = meta.copy(studios = it) } }
                LockButton(meta, dev.nitrate.core.admin.LockableField.STUDIOS) { m = it }
            }
            DbLine(db, dev.nitrate.core.admin.DbField.STUDIOS, meta, stringResource(Res.string.manage_item_studios)) { m = it }
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) { PeopleEditor(meta.people) { m = meta.copy(people = it) } }
                LockButton(meta, dev.nitrate.core.admin.LockableField.CAST) { m = it }
            }
            if (item.kind == ItemKind.MOVIE || item.kind == ItemKind.SERIES) {
                val own = stringResource(Res.string.manage_item_as_library)
                PickLine(stringResource(Res.string.manage_item_field_metadata_language), meta.metadataLanguage?.let { v -> languages.firstOrNull { it.code == v }?.name ?: v }, own, languages.map { it.code to it.name }) { m = meta.copy(metadataLanguage = it) }
                PickLine(stringResource(Res.string.manage_item_field_metadata_country), meta.metadataCountry?.let { v -> countries.firstOrNull { it.code == v }?.name ?: v }, own, countries.map { it.code to it.name }) { m = meta.copy(metadataCountry = it) }
            }
            ProviderIdsEditor(actions, item, meta.providerIds, meta.links) { m = meta.copy(providerIds = it) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.manage_item_lock_item), style = MaterialTheme.typography.bodyLarge)
                }
                Switch(checked = meta.lockData, onCheckedChange = { m = meta.copy(lockData = it) }, modifier = Modifier.labelled(stringResource(Res.string.manage_item_lock_item)))
            }
            if (!meta.lockData) {
                // Every field Jellyfin can lock on its own (the lock icons above, plus two not edited here).
                Text(stringResource(Res.string.manage_item_locked_against_refreshes), style = MaterialTheme.typography.titleSmall)
                val locked = meta.lockedFields.mapNotNull(dev.nitrate.core.admin.LockableField::of).toSet()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    dev.nitrate.core.admin.LockableField.entries.forEach { f ->
                        FilterChip(selected = f in locked, onClick = {
                            m = meta.copy(lockedFields = (if (f in locked) locked - f else locked + f).sortedBy { it.ordinal }.map { it.wire })
                        }, label = { Text(f.label.text()) })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Box(Modifier.fillMaxWidth().padding(ScreenPadding)) {
            PillButton(if (saving) stringResource(Res.string.manage_item_saving) else stringResource(Res.string.manage_item_save_changes), null, primary = true, modifier = Modifier.fillMaxWidth(), onClick = {
                if (saving) return@PillButton
                // An admin's change of order makes Jellyfin fetch the whole show again at once; an editor's goes through the Companion, which doesn't.
                if (account?.isAdmin != false && dev.nitrate.core.admin.EpisodeOrders.changed(loaded?.getOrNull(), meta)) reordering = true else save()
            })
        }
    }
}

/**
 * Under a field: whether its value is the Nitrate Metadata DB's (and where the database got it), or
 * what the database has instead, with Use. Nothing when the database has no value for it.
 */
@Composable
private fun DbLine(db: dev.nitrate.core.admin.DatabaseValues, field: dev.nitrate.core.admin.DbField, meta: ItemMetadata, label: String, said: (String) -> String = { it }, onUse: (ItemMetadata) -> Unit) {
    val mark = db.mark(field, meta) ?: return
    when (mark) {
        is dev.nitrate.core.admin.DbMark.Same -> Text(
            dbSource(mark.source), style = MaterialTheme.typography.labelSmall, color = accentColor(),
            modifier = Modifier.padding(start = 4.dp),
        )
        is dev.nitrate.core.admin.DbMark.Differs -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 4.dp)) {
            Text(
                stringResource(Res.string.manage_item_db_differs, said(mark.theirs)), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            val useFor = stringResource(Res.string.manage_item_db_use_for, label)
            TextButton(onClick = { onUse(db.use(field, meta)) }, modifier = Modifier.semantics { contentDescription = useFor }) {
                Text(stringResource(Res.string.manage_item_db_use))
            }
        }
    }
}

/** The kinds of title made in a language: what decides which audio is the original and which tracks are kept. */
private val ORIGINAL_LANGUAGE_KINDS = setOf(ItemKind.MOVIE, ItemKind.SERIES, ItemKind.EPISODE)

/** The title's original language, chosen from the server's list so that it is always one the server knows. */
@Composable
private fun OriginalLanguage(languages: List<dev.nitrate.core.admin.MetadataPlace>, db: dev.nitrate.core.admin.DatabaseValues, meta: ItemMetadata, onChange: (ItemMetadata) -> Unit) {
    val label = stringResource(Res.string.manage_item_field_original_language)
    fun named(code: String) = languages.firstOrNull { dev.nitrate.core.playback.Languages.same(it.code, code) }?.name ?: code
    PickLine(label, meta.originalLanguage?.let(::named), stringResource(Res.string.manage_item_language_not_set), languages.map { it.code to it.name }) { onChange(meta.copy(originalLanguage = it)) }
    DbLine(db, dev.nitrate.core.admin.DbField.ORIGINAL_LANGUAGE, meta, label, said = ::named, onUse = onChange)
}

/** A show's episode order: the database's versions of it, each with its episodes per season, then Jellyfin's other orders. */
@Composable
private fun EpisodeOrderLine(choices: List<dev.nitrate.core.admin.OrderChoice>, onPick: (ItemMetadata) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val label = stringResource(Res.string.manage_item_field_episode_order)
    val current = choices.firstOrNull { it.chosen }
    Row(Modifier.fillMaxWidth().clickable { picking = true }.padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(current?.name?.text() ?: stringResource(Res.string.manage_item_order_aired), color = accentColor())
    }
    if (picking) NitrateDialog(
        onDismissRequest = { picking = false },
        title = { Text(label) },
        text = {
            FadingLazyColumn(Modifier.heightIn(max = 420.dp)) {
                val (ours, others) = choices.partition { it.version != null }
                items(ours, key = { it.id }) { OrderRow(it) { onPick(it.result); picking = false } }
                if (ours.isNotEmpty()) item {
                    Column(Modifier.padding(top = 14.dp, bottom = 4.dp)) {
                        Text(stringResource(Res.string.manage_item_order_others), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(Res.string.manage_item_order_others_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(others, key = { it.id }) { OrderRow(it) { onPick(it.result); picking = false } }
            }
        },
        confirmButton = { TextButton(onClick = { picking = false }) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun OrderRow(choice: dev.nitrate.core.admin.OrderChoice, onPick: () -> Unit) {
    Column(Modifier.fillMaxWidth().selectable(selected = choice.chosen, onClick = onPick).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(choice.name.text(), color = if (choice.chosen) accentColor() else Color.Unspecified)
        choice.version?.let { v ->
            Text(v.counts.text(), style = MaterialTheme.typography.bodySmall)
            v.about?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** A value chosen from a list ([choices]: what's stored, and its name), or none, said as [none]; a long list can be searched. */
@Composable
private fun PickLine(label: String, value: String?, none: String, choices: List<Pair<String, String>>, onPick: (String?) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { picking = true }.padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(value ?: none, color = accentColor())
    }
    if (picking) {
        var filter by remember { mutableStateOf("") }
        NitrateDialog(
            onDismissRequest = { picking = false },
            title = { Text(label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (choices.size > 12) OutlinedTextField(filter, { filter = it }, singleLine = true, label = { Text(stringResource(Res.string.library_settings_find)) }, modifier = Modifier.fillMaxWidth())
                    FadingLazyColumn(Modifier.heightIn(max = 360.dp)) {
                        item {
                            Text(none, Modifier.fillMaxWidth().clickable { onPick(null); picking = false }.padding(vertical = 10.dp), color = accentColor())
                        }
                        items(choices.filter { (code, name) -> filter.isBlank() || name.contains(filter, true) || code.equals(filter, true) }, key = { it.first }) { (code, name) ->
                            Text(name, Modifier.fillMaxWidth().clickable { onPick(code); picking = false }.padding(vertical = 10.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

/** Where a database value came from, in words. */
@Composable
private fun dbSource(source: dev.nitrate.core.admin.FieldSource?): String = when {
    source == null -> stringResource(Res.string.manage_item_db_from_unknown)
    source.byContributor -> stringResource(Res.string.manage_item_db_from_contributor)
    source.aiGenerated -> stringResource(Res.string.manage_item_db_from_ai, source.name.orEmpty())
    else -> stringResource(Res.string.manage_item_db_from, source.name.orEmpty())
}

@Composable
private fun Field(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(), lines: Int = 1, number: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value,
        onChange,
        label = { Text(label) },
        singleLine = lines == 1,
        minLines = lines,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        modifier = modifier,
    )
}

/** Editable list of words as chips, with a field to add more. */
@Composable
private fun ChipList(title: String, values: List<String>, onChange: (List<String>) -> Unit) {
    var adding by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            values.forEach { v -> InputChip(selected = false, onClick = { onChange(values - v) }, label = { Text(v) }, trailingIcon = { Icon(Icons.Default.Close, stringResource(Res.string.manage_item_remove, v), Modifier.size(16.dp)) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(adding, { adding = it }, placeholder = { Text(stringResource(Res.string.manage_item_chip_add, title.lowercase().removeSuffix("s"))) }, singleLine = true, modifier = Modifier.weight(1f))
            IconButton(onClick = {
                val v = adding.trim()
                if (v.isNotEmpty() && v !in values) onChange(values + v)
                adding = ""
            }) { Icon(Icons.Default.Add, stringResource(Res.string.manage_item_add)) }
        }
    }
}

@Composable
private fun PeopleEditor(people: List<PersonCredit>, onChange: (List<PersonCredit>) -> Unit) {
    var name by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("Actor") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.manage_item_cast_crew), style = MaterialTheme.typography.titleSmall)
        people.forEachIndexed { i, p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.bodyLarge)
                    Text(listOfNotNull(p.type, p.role).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { onChange(people.filterIndexed { j, _ -> j != i }) }) { Icon(Icons.Default.Delete, stringResource(Res.string.manage_item_remove, p.name)) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, placeholder = { Text(stringResource(Res.string.manage_item_person_name)) }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(role, { role = it }, placeholder = { Text(stringResource(Res.string.manage_item_person_role)) }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Actor", "Director", "Writer", "Producer", "GuestStar").forEach { t -> FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t) }) }
            }
            TextButton(enabled = name.isNotBlank(), onClick = {
                onChange(people + PersonCredit(name.trim(), role.trim().ifBlank { null }, type))
                name = ""; role = ""
            }) { Text(stringResource(Res.string.manage_item_add)) }
        }
    }
}

/**
 * The title's IDs on the providers: the fields are the IDs the server's providers accept for this
 * kind of title (Jellyfin's ExternalIdInfos), then any other the title has; each title page the
 * server knows opens in the browser.
 */
@Composable
private fun ProviderIdsEditor(actions: AppActions, item: MediaItem, ids: Map<String, String>, links: List<Pair<String, String>>, onChange: (Map<String, String>) -> Unit) {
    val accepted by produceState(emptyList<dev.nitrate.core.admin.ExternalIdField>(), item.id) { value = runCatching { actions.server.externalIdFields(item.id) }.getOrDefault(emptyList()) }
    val fields = dev.nitrate.core.admin.ExternalIds.fields(accepted.ifEmpty { listOf("Tmdb", "Imdb", "Tvdb").map { dev.nitrate.core.admin.ExternalIdField(it, it, null) } }, ids)
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.manage_item_external_ids), style = MaterialTheme.typography.titleSmall)
        fields.forEach { f ->
            val value = ids.entries.firstOrNull { it.key.equals(f.key, ignoreCase = true) }?.value.orEmpty()
            Field(f.label, value) { v -> onChange(ids.filterKeys { !it.equals(f.key, ignoreCase = true) } + (if (v.isBlank()) emptyMap() else mapOf(f.key to v.trim()))) }
        }
        if (links.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            links.forEach { (name, url) -> androidx.compose.material3.AssistChip(onClick = { platform.openUrl(url) }, label = { Text(stringResource(Res.string.manage_item_open_on, name)) }) }
        }
    }
}

@Composable
private fun IdentifyPane(actions: AppActions, item: MediaItem, notify: (String) -> Unit) {
    val server = actions.server
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(item.displayTitle) }
    var year by remember { mutableStateOf(item.productionYear?.toString().orEmpty()) }
    // Identify by ID: an IMDb, TMDb or TVDb ID (or a link to the title's page) finds exactly that title.
    var byId by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<Result<List<RemoteMatch>>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf<RemoteMatch?>(null) }
    val supported = item.kind in setOf(ItemKind.MOVIE, ItemKind.SERIES, ItemKind.BOX_SET, ItemKind.MUSIC_VIDEO)
    fun search() {
        searching = true
        scope.launch {
            val id = dev.nitrate.core.admin.ExternalIds.guess(byId, digitsAre = if (item.kind == ItemKind.SERIES) "Tvdb" else "Tmdb")
            results = runCatching {
                if (id != null) server.remoteSearch(item, name, year.toIntOrNull(), mapOf(id)) else server.remoteSearch(item, name, year.toIntOrNull())
            }
            searching = false
        }
    }
    LaunchedEffect(Unit) { if (supported) search() }
    if (!supported) {
        ErrorMessage(stringResource(Res.string.manage_item_identify_unsupported))
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.manage_item_field_title)) }, singleLine = true, modifier = Modifier.weight(2f))
            OutlinedTextField(year, { year = it }, label = { Text(stringResource(Res.string.manage_item_field_year)) }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            IconButton(onClick = ::search) { if (searching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Search, stringResource(Res.string.manage_item_search)) }
        }
        OutlinedTextField(
            byId, { byId = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenPadding),
            label = { Text(stringResource(Res.string.manage_item_id_or_link)) },
            placeholder = { Text(if (item.kind == ItemKind.SERIES) stringResource(Res.string.manage_item_id_hint_series) else stringResource(Res.string.manage_item_id_hint_movie)) },
            supportingText = if (byId.isBlank()) null else ({
                val id = dev.nitrate.core.admin.ExternalIds.guess(byId, digitsAre = if (item.kind == ItemKind.SERIES) "Tvdb" else "Tmdb")
                Text(id?.let { stringResource(Res.string.manage_item_searching_by, it.first, it.second) } ?: stringResource(Res.string.manage_item_id_not_recognised))
            }),
            keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { search() }),
        )
        val list = results?.getOrNull()
        when {
            results?.isFailure == true -> ErrorMessage(stringResource(Res.string.manage_item_search_failed, results?.exceptionOrNull()?.message.toString()))
            list != null && list.isEmpty() -> Text(stringResource(Res.string.manage_item_no_matches), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(ScreenPadding))
            list != null -> LazyColumn(contentPadding = PaddingValues(ScreenPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(list) { r ->
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).clickable { applying = r }.padding(10.dp)) {
                        Box(Modifier.width(70.dp).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
                            r.imageUrl?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        }
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(r.name + (r.year?.let { " ($it)" } ?: ""), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(listOfNotNull(r.providerName, r.providerIds.entries.joinToString { "${it.key} ${it.value}" }.ifBlank { null }).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            r.overview?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)) }
                        }
                    }
                }
            }
            else -> Loading()
        }
    }
    applying?.let { match ->
        var replaceImages by remember { mutableStateOf(true) }
        NitrateDialog(
            onDismissRequest = { applying = null },
            title = { Text(stringResource(Res.string.manage_item_use_match, match.name)) },
            text = {
                Column {
                    match.providerName?.let { Text(stringResource(Res.string.manage_item_from_provider, it)) }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                        Text(stringResource(Res.string.manage_item_replace_images), modifier = Modifier.weight(1f))
                        Switch(checked = replaceImages, onCheckedChange = { replaceImages = it }, modifier = Modifier.labelled(stringResource(Res.string.manage_item_replace_images)))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    applying = null
                    scope.launch {
                        runCatching { server.applyMatch(item.id, match, replaceImages) }
                            .onSuccess { notify(getString(Res.string.manage_item_identified_as, match.name)) }
                            .onFailure { notify(getString(Res.string.manage_item_apply_failed, it.said().toString())) }
                    }
                }) { Text(stringResource(Res.string.manage_item_apply)) }
            },
            dismissButton = { TextButton(onClick = { applying = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

/**
 * The title's images by kind. Kinds with one image (poster, logo…) are replaced by finding or
 * uploading another; backdrops are a set Nitrate rotates through, so found and uploaded ones are
 * added, and any can be made the main one (the first, which every app shows when only one is).
 * Sizes show on each, with small ones (blocky on a TV) marked.
 */
@Composable
private fun ImagesPane(actions: AppActions, item: MediaItem, openOn: ImageType? = null, onPlaced: () -> Unit = {}, notify: (String) -> Unit) {
    val server = actions.server
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val images by produceState<Result<List<ItemImage>>?>(null, reload) { value = runCatching { server.itemImages(item.id) } }
    val providers by produceState(emptyList<dev.nitrate.core.admin.ImageProvider>(), item.id) { value = runCatching { server.imageProviders(item.id) }.getOrDefault(emptyList()) }
    // In a fix run: straight to the found pictures of the kind this title needs.
    var browsing by remember { mutableStateOf(openOn) }
    var linking by remember { mutableStateOf<ImageType?>(null) }
    var uploadType by remember { mutableStateOf(ImageType.PRIMARY) }
    // A backdrop waiting to be placed: replace the main one, add as main, or just add.
    var placing by remember { mutableStateOf<Pair<ImageType, suspend () -> Unit>?>(null) }
    fun place(type: ImageType, placement: dev.nitrate.core.admin.ImagePlacement, add: suspend () -> Unit) {
        scope.launch {
            runCatching { dev.nitrate.core.admin.ImagePlacing.place(server, item.id, type, placement, add) }
                .onSuccess { notify(if (dev.nitrate.core.admin.ImagePlacing.holdsSeveral(type)) getString(Res.string.manage_item_placement_done, placement.label.string()) else getString(Res.string.manage_item_image_set)); reload++; onPlaced() }
                .onFailure { notify(getString(Res.string.manage_item_set_image_failed, it.said().toString())) }
        }
    }
    val picker = dev.nitrate.mobile.platform.rememberImagePicker { bytes, mime ->
        val type = uploadType
        val upload: suspend () -> Unit = { server.uploadImage(item.id, type, bytes, mime) }
        if (dev.nitrate.core.admin.ImagePlacing.holdsSeveral(type)) placing = type to upload
        else place(type, dev.nitrate.core.admin.ImagePlacement.REPLACE_MAIN, upload)
    }
    val list = images?.getOrNull()
    if (list == null) {
        if (images?.isFailure == true) ErrorMessage(stringResource(Res.string.manage_item_load_images_failed, images?.exceptionOrNull()?.message.toString())) else Loading()
        return
    }
    // The kinds the providers have for this title, and any the title already has.
    val offered = providers.flatMap { it.types }.toSet()
    val kinds = ImageType.entries.filter { providers.isEmpty() || it in offered || list.any { i -> i.type == it } }
    LazyColumn(contentPadding = PaddingValues(ScreenPadding), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        items(kinds, key = { it.name }) { type ->
            val ofType = list.filter { it.type == type }.sortedBy { it.index ?: 0 }
            val several = type == ImageType.BACKDROP
            val episode = item.kind == ItemKind.EPISODE
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(type.label.text(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { browsing = type }) { Text(if (several) stringResource(Res.string.manage_item_add_found) else stringResource(Res.string.manage_item_find)) }
                    TextButton(onClick = { linking = type }) { Text(stringResource(Res.string.manage_item_link)) }
                    TextButton(onClick = {
                        uploadType = type
                        picker()
                    }) { Text(if (several) stringResource(Res.string.manage_item_add_yours) else stringResource(Res.string.manage_item_upload)) }
                }
                Text(stringResource(Res.string.manage_item_best_size, dev.nitrate.core.admin.RemoteImages.spec(type, episode).line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (ofType.isEmpty()) {
                    Text(stringResource(Res.string.manage_item_none), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(ofType, key = { "${it.type}-${it.index}" }) { img ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.height(140.dp).aspectRatio(img.width?.let { w -> img.height?.let { h -> w.toFloat() / h } } ?: 1f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
                                    AsyncImage(img.url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    val short = dev.nitrate.core.admin.RemoteImages.shortfall(type, img.width, img.height, episode)
                                    val small = short != null
                                    Text(
                                        listOfNotNull(dev.nitrate.core.admin.RemoteImages.size(img.width, img.height), short?.let { stringResource(Res.string.manage_item_image_small, it) }, stringResource(Res.string.manage_item_image_main).takeIf { several && (img.index ?: 0) == 0 }).joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall, color = if (small) Color(0xFFFFC266) else Color.White,
                                        modifier = Modifier.align(Alignment.BottomStart).background(scrim(0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                    IconButton(onClick = {
                                        scope.launch {
                                            runCatching { server.deleteImage(item.id, img.type, img.index) }.onSuccess { reload++ }.onFailure { notify(getString(Res.string.manage_item_delete_failed, it.said().toString())) }
                                        }
                                    }, modifier = Modifier.align(Alignment.TopEnd)) {
                                        Icon(Icons.Default.Delete, stringResource(Res.string.manage_item_delete), tint = Color.White, modifier = Modifier.background(scrim(0.6f), androidx.compose.foundation.shape.CircleShape).padding(4.dp))
                                    }
                                }
                                val index = img.index
                                if (several && index != null && index > 0) TextButton(onClick = {
                                    scope.launch {
                                        runCatching { server.moveImage(item.id, type, index, 0) }.onSuccess { notify(getString(Res.string.manage_item_main_backdrop_set)); reload++ }.onFailure { notify(getString(Res.string.manage_item_move_failed, it.said().toString())) }
                                    }
                                }) { Text(stringResource(Res.string.manage_item_make_main)) }
                            }
                        }
                    }
                }
            }
        }
    }
    browsing?.let { type ->
        RemoteImagesDialog(actions, item, type, providers.filter { type in it.types }.map { it.name }, onPick = { url ->
            val download: suspend () -> Unit = { server.downloadRemoteImage(item.id, type, url) }
            // Backdrops ask where the new one goes, and the list stays open to add more; other kinds replace and close.
            if (dev.nitrate.core.admin.ImagePlacing.holdsSeveral(type)) placing = type to download
            else { browsing = null; place(type, dev.nitrate.core.admin.ImagePlacement.REPLACE_MAIN, download) }
        }, onDismiss = { browsing = null })
    }
    linking?.let { type ->
        FromLink(actions, item, type, onUse = { url ->
            linking = null
            val download: suspend () -> Unit = { server.downloadRemoteImage(item.id, type, url) }
            if (dev.nitrate.core.admin.ImagePlacing.holdsSeveral(type)) placing = type to download
            else place(type, dev.nitrate.core.admin.ImagePlacement.REPLACE_MAIN, download)
        }, onCancel = { linking = null })
    }
    placing?.let { (type, add) ->
        NitrateDialog(
            onDismissRequest = { placing = null },
            title = { Text(stringResource(Res.string.manage_item_new_image, type.lower.text())) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    dev.nitrate.core.admin.ImagePlacement.entries.forEach { p ->
                        Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { placing = null; place(type, p, add) }.padding(vertical = 10.dp, horizontal = 8.dp)) {
                            Text(p.label.text(), style = MaterialTheme.typography.titleSmall)
                            Text(p.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { placing = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

/**
 * What the providers have: in the server's metadata language (and images with none, like most
 * backdrops) unless "All languages", from one provider or all, biggest first, small ones marked.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RemoteImagesDialog(actions: AppActions, item: MediaItem, type: ImageType, providers: List<String>, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var provider by remember { mutableStateOf<String?>(null) }
    var allLanguages by remember { mutableStateOf(false) }
    var textlessOnly by remember { mutableStateOf(false) }
    var hideSmall by remember { mutableStateOf(false) }
    var previewing by remember { mutableStateOf<RemoteImage?>(null) }
    val episode = item.kind == ItemKind.EPISODE
    val picked = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val found by produceState<Result<List<RemoteImage>>?>(null, type, provider, allLanguages) {
        value = null
        val listed = runCatching { dev.nitrate.core.admin.RemoteImages.best(actions.server.remoteImages(item.id, type, provider, allLanguages)) }
        value = listed
        // Sizes the provider left out (Fanart.tv) and logos' transparency, read from the files, then sorted again.
        listed.getOrNull()?.takeIf { l -> l.any { dev.nitrate.core.admin.RemoteImages.needsReading(type, it) } }?.let { l ->
            value = Result.success(dev.nitrate.core.admin.RemoteImages.measured(type, l, actions.server::remoteImageFacts))
        }
    }
    fun pick(img: RemoteImage) { if (img.url !in picked) { picked += img.url; onPick(img.url) } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = dev.nitrate.mobile.platform.fullScreenDialog()) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(Res.string.close)) }
                // The title keeps the line's width; the note goes under it rather than squeezing it onto two lines.
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.manage_item_from_providers, type.label.text()), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (type != ImageType.BACKDROP) Text(stringResource(Res.string.manage_item_replaces_current), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (type == ImageType.BACKDROP) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.manage_item_done)) }
            }
            Column(Modifier.padding(horizontal = ScreenPadding)) {
                ChoiceLine(stringResource(Res.string.manage_item_provider), listOf<Pair<String?, String>>(null to stringResource(Res.string.manage_item_all_providers)) + providers.map { it to it }, provider) { provider = it }
            }
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.FilterChip(allLanguages, { allLanguages = !allLanguages }, label = { Text(stringResource(Res.string.manage_item_all_languages)) })
                androidx.compose.material3.FilterChip(textlessOnly, { textlessOnly = !textlessOnly }, label = { Text(stringResource(Res.string.manage_item_textless_only)) })
                androidx.compose.material3.FilterChip(hideSmall, { hideSmall = !hideSmall }, label = { Text(stringResource(Res.string.manage_item_hide_small)) })
            }
            Text(stringResource(Res.string.manage_item_best_size, dev.nitrate.core.admin.RemoteImages.spec(type, episode).line),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 4.dp))
            val list = found?.getOrNull()?.filter {
                (!textlessOnly || dev.nitrate.core.admin.RemoteImages.isTextless(it)) && !(hideSmall && dev.nitrate.core.admin.RemoteImages.isSmall(type, it.width, it.height, episode))
            }
            when {
                found == null -> Loading()
                list == null -> ErrorMessage(stringResource(Res.string.manage_item_search_images_failed, found?.exceptionOrNull()?.message.toString()))
                list.isEmpty() -> Text(
                    if (textlessOnly || hideSmall) stringResource(Res.string.manage_item_none_filtered)
                    else if (allLanguages) stringResource(Res.string.manage_item_none_found, type.lower.text())
                    else stringResource(Res.string.manage_item_none_in_language),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(ScreenPadding),
                )
                else -> LazyVerticalGrid(GridCells.Adaptive(if (type == ImageType.PRIMARY) 110.dp else 200.dp), contentPadding = PaddingValues(ScreenPadding),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(list, key = { it.url }) { img ->
                        val small = dev.nitrate.core.admin.RemoteImages.isSmall(type, img.width, img.height, episode) || dev.nitrate.core.admin.RemoteImages.isOpaque(type, img)
                        // Logos and clear art are seen first over the title's own picture.
                        Column(Modifier.pressable({ if (type in dev.nitrate.core.admin.RemoteImages.PREVIEWED && img.url !in picked) previewing = img else pick(img) })) {
                            Box(Modifier.fillMaxWidth().aspectRatio(img.width?.let { w -> img.height?.let { h -> w.toFloat() / h } } ?: 1f).clip(MaterialTheme.shapes.small)
                                .background(MaterialTheme.colorScheme.surfaceVariant).border(1.dp, pageWash(0.06f), MaterialTheme.shapes.small)) {
                                AsyncImage(img.thumbnailUrl ?: img.url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                if (img.url in picked) Text(stringResource(Res.string.manage_item_picked), style = MaterialTheme.typography.labelMedium, color = Color.White,
                                    modifier = Modifier.align(Alignment.Center).background(scrim(0.8f), MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 4.dp))
                                Text(dev.nitrate.core.admin.RemoteImages.band(type, img, episode).text(), style = MaterialTheme.typography.labelSmall,
                                    color = if (small) Color(0xFFFFC266) else Color.White, maxLines = 2,
                                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(scrim(0.8f)).padding(horizontal = 6.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    previewing?.let { img -> LogoPreview(actions, item, type, img, episode, onUse = { previewing = null; pick(img) }, onBack = { previewing = null }) }
}

/**
 * An image from a link (sites with no Jellyfin provider, such as MediUX or ThePosterDB): paste its
 * address, see it with its size and band (read from the file, as found images are), then use it;
 * the server downloads it like a found image.
 */
@Composable
private fun FromLink(actions: AppActions, item: MediaItem, type: ImageType, onUse: (String) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val url = text.trim()
    val problem = dev.nitrate.core.admin.RemoteImages.linkProblem(url)
    val facts by produceState<dev.nitrate.core.admin.ImageFacts?>(null, url, problem) {
        value = null
        if (problem == null) { kotlinx.coroutines.delay(400); value = actions.server.remoteImageFacts(url) }
    }
    val episode = item.kind == ItemKind.EPISODE
    val shown = dev.nitrate.core.admin.RemoteImages.sized(RemoteImage(url, null, "Link", null, null, null, null), facts)
    NitrateDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(Res.string.manage_item_from_link, type.label.text())) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.OutlinedTextField(text, { text = it }, singleLine = true, label = { Text(stringResource(Res.string.manage_item_image_address)) }, placeholder = { Text("https://…") }, modifier = Modifier.fillMaxWidth())
                if (url.isNotEmpty() && problem != null) Text(problem.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (problem == null) {
                    Box(Modifier.fillMaxWidth().aspectRatio(shown.width?.let { w -> shown.height?.let { h -> (w.toFloat() / h).coerceIn(0.5f, 3f) } } ?: 1.5f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        AsyncImage(url, stringResource(Res.string.manage_item_image_at_address, type.lower.text()), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    }
                    Text(if (facts == null) stringResource(Res.string.manage_item_reading_it) else dev.nitrate.core.admin.RemoteImages.band(type, shown, episode, source = false).text(), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(Res.string.manage_item_best_size, dev.nitrate.core.admin.RemoteImages.spec(type, episode).line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onUse(url) }, enabled = problem == null) { Text(stringResource(Res.string.manage_item_use_it)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(Res.string.cancel)) } },
    )
}

/**
 * A logo (or clear art) seen before it's picked: over the title's own backdrop as its pages show it,
 * and on plain dark and light, so a white logo that vanishes on bright art shows up here.
 */
@Composable
fun LogoPreview(actions: AppActions, item: MediaItem, type: ImageType, img: RemoteImage, episode: Boolean, onUse: () -> Unit, onBack: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onBack, properties = dev.nitrate.mobile.platform.fullScreenDialog()) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing).fadingScroll().padding(ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.Close, stringResource(Res.string.manage_item_back)) }
                Text(stringResource(Res.string.manage_item_how_it_looks, type.lower.text()), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(Color.Black)) {
                AsyncImage(actions.server.backdropUrl(item), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0x99000000), Color.Transparent))))
                AsyncImage(img.url, stringResource(Res.string.manage_item_the_image, type.lower.text()), contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp).fillMaxWidth(0.5f).aspectRatio(2.6f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(stringResource(Res.string.manage_item_on_dark) to Color(0xFF101114), stringResource(Res.string.manage_item_on_light) to Color(0xFFE9E6E0)).forEach { (label, bg) ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small).background(bg).padding(10.dp)) {
                            AsyncImage(img.url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
            Text(dev.nitrate.core.admin.RemoteImages.band(type, img, episode).text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.Button(onClick = onUse) { Text(stringResource(Res.string.manage_item_use_this, type.lower.text())) }
                androidx.compose.material3.OutlinedButton(onClick = onBack) { Text(stringResource(Res.string.manage_item_back)) }
            }
        }
    }
}

@Composable
private fun RefreshPane(actions: AppActions, item: MediaItem, notify: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(RefreshMode.MISSING) }
    var replaceImages by remember { mutableStateOf(false) }
    var trickplay by remember { mutableStateOf(false) }
    Column(Modifier.fadingScroll().padding(ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RefreshMode.entries.forEach { r ->
            Row(Modifier.fillMaxWidth().selectable(mode == r) { mode = r }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = mode == r, onClick = null)
                Text(r.label.text(), modifier = Modifier.padding(start = 12.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.manage_item_replace_images), modifier = Modifier.weight(1f))
            Switch(checked = replaceImages, onCheckedChange = { replaceImages = it }, modifier = Modifier.labelled(stringResource(Res.string.manage_item_replace_images)))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.manage_item_regenerate_thumbnails), Modifier.weight(1f))
            Switch(checked = trickplay, onCheckedChange = { trickplay = it }, modifier = Modifier.labelled(stringResource(Res.string.manage_item_regenerate_thumbnails)))
        }
        PillButton(stringResource(Res.string.manage_item_refresh), Icons.Default.Refresh, primary = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = {
            scope.launch {
                runCatching { actions.server.refreshItem(item.id, mode, replaceImages, trickplay) }
                    .onSuccess { notify(getString(Res.string.manage_item_refresh_started)) }
                    .onFailure { notify(getString(Res.string.manage_item_refresh_failed, it.said().toString())) }
            }
        })
        val account by actions.container.account.collectAsState()
        val companion by actions.container.companion.collectAsState()
        if (account?.isAdmin == true && companion?.features?.contains(dev.nitrate.core.playback.CreditsReport.FEATURE) == true &&
            (item.kind == ItemKind.MOVIE || item.kind == ItemKind.EPISODE)
        ) CreditsCheck(actions, item)
    }
}

/**
 * Admins: the Companion's credits reader on this title (where the credits start, any scene during
 * or after them, and why), with the whole frame-by-frame report to copy for tuning. While the
 * server reads the title it asks again every [CreditsReport.RECHECK_MS].
 */
@Composable
private fun CreditsCheck(actions: AppActions, item: MediaItem) {
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    val scope = rememberCoroutineScope()
    var report by remember(item.id) { mutableStateOf<dev.nitrate.core.playback.CreditsReport?>(null) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var asking by remember(item.id) { mutableStateOf(false) }
    fun ask() {
        asking = true
        scope.launch {
            runCatching { actions.server.creditsReport(item.id) }
                .onSuccess { report = it; error = null }
                .onFailure { error = getString(Res.string.manage_item_credits_check_failed, it.said().toString()) }
            asking = false
        }
    }
    LaunchedEffect(report) {
        if (report?.reading == true) { kotlinx.coroutines.delay(dev.nitrate.core.playback.CreditsReport.RECHECK_MS); ask() }
    }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.manage_item_credits_check), style = MaterialTheme.typography.titleSmall)
        PillButton(if (asking) stringResource(Res.string.manage_item_checking) else stringResource(Res.string.manage_item_check_now), null, primary = false, modifier = Modifier.fillMaxWidth(), onClick = { if (!asking) ask() })
        report?.let { r ->
            Text(r.summary().text(), style = MaterialTheme.typography.bodyMedium)
            if (r.rows > 0) PillButton(stringResource(Res.string.manage_item_copy_report), null, primary = false, modifier = Modifier.fillMaxWidth(), onClick = { platform.copy(r.json, "Credits report") })
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}
