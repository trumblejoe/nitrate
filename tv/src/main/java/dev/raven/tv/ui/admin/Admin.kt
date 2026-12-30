package dev.raven.tv.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Card
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.raven.android.words.said
import dev.raven.android.words.saidText
import dev.raven.android.words.string
import dev.raven.android.words.text
import dev.raven.core.MediaServer
import dev.raven.core.admin.ImageType
import dev.raven.core.admin.ItemImage
import dev.raven.core.admin.ItemMetadata
import dev.raven.core.admin.RefreshMode
import dev.raven.core.admin.RemoteImage
import dev.raven.core.admin.RemoteMatch
import dev.raven.core.admin.ServerSession
import dev.raven.core.admin.SessionCommand
import dev.raven.core.admin.UserAccount
import dev.raven.core.admin.UserPermissions
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.formatClock
import dev.raven.tv.R
import dev.raven.tv.ui.components.TvTextField
import dev.raven.tv.ui.components.fadingEdges
import dev.raven.tv.ui.lists.ChoiceLine
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.lists.TicksLine
import dev.raven.tv.ui.theme.Button
import dev.raven.tv.ui.theme.OutlinedButton
import dev.raven.tv.ui.theme.errorText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val PagePadding = 58.dp

@Composable
private fun <T> polled(everyMs: Long, key: Any? = null, load: suspend () -> T): Result<T>? =
    produceState<Result<T>?>(null, key) {
        while (true) {
            value = runCatching { load() }
            delay(everyMs)
        }
    }.value

@Composable
private fun Tabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, first: FocusRequester) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        labels.forEachIndexed { i, l -> FilterChip(selected = i == selected, onClick = { onSelect(i) }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { Text(l) } }
    }
}

@Composable
private fun Status(message: String?) {
    if (message != null) Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
}

// ---- One item ----

/**
 * Metadata tools for one item, with the remote: details, identify, images and refresh. Admins and
 * metadata editors ([asEditor]: the Companion checks and logs each change, and its refusals show
 * in the status line) get the same tabs; nothing here deletes the title or touches library settings.
 */
@Composable
fun ManageItemScreen(
    repository: MediaServer,
    itemId: String,
    /** Plays (true) or stops (false) an item's theme music, for the preview on Details. */
    themePreview: ((String, Boolean) -> Unit)? = null,
    asEditor: Boolean = false,
    /** Admins with the Companion's `creditsreport`: Refresh has a "Credits check" line. */
    creditsCheck: Boolean = false,
    /** Opens on Images (from the Library images overview). */
    images: Boolean = false,
    /** The overview's "Fix these": titles in turn, each on Images with the found pictures it needs; picking one moves on. */
    fixRun: List<dev.raven.core.admin.FixStep> = emptyList(),
) {
    var at by remember { mutableIntStateOf(0) }
    val step = fixRun.getOrNull(at)
    val shownId = step?.itemId ?: itemId
    val item by produceState<MediaItem?>(null, shownId) { value = null; value = runCatching { repository.getItem(shownId) }.getOrNull() }
    var tab by remember { mutableIntStateOf(if (images || fixRun.isNotEmpty()) 2 else 0) }
    var status by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(start = PagePadding, end = PagePadding, top = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.admin_manage), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Text(item?.let { it.episodeLabel ?: it.name }.orEmpty(), style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (asEditor) Text(
                    stringResource(R.string.admin_editor_note),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                )
            }
            Tabs(listOf(stringResource(R.string.admin_tab_details), stringResource(R.string.admin_tab_identify), stringResource(R.string.admin_tab_images), stringResource(R.string.admin_tab_refresh)), tab, { tab = it; status = null }, first)
        }
        if (fixRun.isNotEmpty()) FixRunBar(at, fixRun) { at++ }
        Status(status)
        if (fixRun.isNotEmpty() && step == null) { Text(pluralStringResource(R.plurals.admin_fix_run_done, fixRun.size, fixRun.size), style = MaterialTheme.typography.titleMedium); return@Column }
        val i = item ?: run { Text(stringResource(R.string.admin_loading)); return@Column }
        when (tab) {
            0 -> MetadataTab(repository, i, themePreview) { status = it }
            1 -> IdentifyTab(repository, i) { status = it }
            2 -> androidx.compose.runtime.key(i.id) { ImagesTab(repository, i, openOn = step?.type, onPlaced = { if (step != null) at++ }) { status = it } }
            else -> RefreshTab(repository, i, creditsCheck && (i.kind == ItemKind.MOVIE || i.kind == ItemKind.EPISODE)) { status = it }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun LabeledField(label: String, value: String, modifier: Modifier = Modifier, below: (@Composable () -> Unit)? = null, onChange: (String) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TvTextField(value, onChange, placeholder = label)
        below?.invoke()
    }
}

/**
 * Under a field: whether its value is the Raven Metadata DB's (and where the database got it), or
 * what the database has instead, with Use. Nothing when the database has no value for it.
 */
@Composable
private fun DbLine(db: dev.raven.core.admin.DatabaseValues, field: dev.raven.core.admin.DbField, meta: ItemMetadata, label: String, said: (String) -> String = { it }, onUse: (ItemMetadata) -> Unit) {
    val mark = db.mark(field, meta) ?: return
    when (mark) {
        is dev.raven.core.admin.DbMark.Same -> Text(dbSource(mark.source), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        is dev.raven.core.admin.DbMark.Differs -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.admin_db_differs, said(mark.theirs)), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            val useFor = stringResource(R.string.admin_db_use_for, label)
            OutlinedButton(
                onClick = { onUse(db.use(field, meta)) },
                modifier = Modifier.semantics { contentDescription = useFor },
            ) { Text(stringResource(R.string.admin_db_use)) }
        }
    }
}

/** The title's original language, chosen from the server's list so that it is always one the server knows. */
@Composable
private fun OriginalLanguage(languages: List<dev.raven.core.admin.MetadataPlace>, db: dev.raven.core.admin.DatabaseValues, meta: ItemMetadata, onChange: (ItemMetadata) -> Unit) {
    val label = stringResource(R.string.admin_field_original_language)
    fun same(code: String?) = languages.firstOrNull { dev.raven.core.playback.Languages.same(it.code, code) }
    PickField(label, same(meta.originalLanguage)?.code ?: meta.originalLanguage, stringResource(R.string.admin_language_not_set), languages.map { it.code to it.name }, below = {
        DbLine(db, dev.raven.core.admin.DbField.ORIGINAL_LANGUAGE, meta, label, said = { same(it)?.name ?: it }, onUse = onChange)
    }) { onChange(meta.copy(originalLanguage = it)) }
}

/** A value chosen from a list ([choices]: what's stored, and its name), or none, said as [none]. */
@Composable
private fun PickField(label: String, value: String?, none: String, choices: List<Pair<String, String>>, below: (@Composable () -> Unit)? = null, onPick: (String?) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val said = value?.let { v -> choices.firstOrNull { it.first == v }?.second ?: v } ?: none
        OutlinedButton(onClick = { picking = true }, modifier = Modifier.semantics { contentDescription = "$label, $said" }) { Text(said) }
        below?.invoke()
    }
    if (picking) {
        val current = remember { choices.indexOfFirst { it.first == value } }
        val top = remember { FocusRequester() }
        // Opens at the one chosen, with the one above it in view.
        val list = androidx.compose.foundation.lazy.rememberLazyListState(current.coerceAtLeast(0))
        dev.raven.tv.ui.lists.TvDialog({ picking = false }, width = 560) {
            Text(label, style = MaterialTheme.typography.headlineSmall)
            LazyColumn(Modifier.height(420.dp), state = list) {
                item {
                    ListItem(selected = value == null, onClick = { onPick(null); picking = false }, headlineContent = { Text(none) }, modifier = if (current < 0) Modifier.focusRequester(top) else Modifier)
                }
                itemsIndexed(choices, key = { _, c -> c.first }) { i, (code, name) ->
                    ListItem(selected = i == current, onClick = { onPick(code); picking = false }, headlineContent = { Text(name) }, modifier = if (i == current) Modifier.focusRequester(top) else Modifier)
                }
            }
            TakeFocus(top)
        }
    }
}

/** A show's episode order: the database's versions of it, each with its episodes per season, then Jellyfin's other orders. */
@Composable
private fun EpisodeOrderField(choices: List<dev.raven.core.admin.OrderChoice>, onPick: (ItemMetadata) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val label = stringResource(R.string.admin_field_episode_order)
    val said = choices.firstOrNull { it.chosen }?.name?.text() ?: stringResource(R.string.admin_order_aired)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { picking = true }, modifier = Modifier.semantics { contentDescription = "$label, $said" }) { Text(said, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
    if (picking) {
        val top = remember { FocusRequester() }
        val ours = choices.count { it.version != null }
        val current = choices.indexOfFirst { it.chosen }.coerceAtLeast(0)
        // Opens at the one chosen (past the others' heading, where there is one), with the line above it in view.
        val list = androidx.compose.foundation.lazy.rememberLazyListState(((if (ours in 1..current) current + 1 else current) - 1).coerceAtLeast(0))
        dev.raven.tv.ui.lists.TvDialog({ picking = false }, width = 640) {
            Text(label, style = MaterialTheme.typography.headlineSmall)
            LazyColumn(Modifier.height(440.dp), state = list) {
                choices.forEachIndexed { i, choice ->
                    if (i == ours && ours > 0) item(key = "others") {
                        Column(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp)) {
                            Text(stringResource(R.string.admin_order_others), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.admin_order_others_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    item(key = choice.id) {
                        ListItem(
                            selected = choice.chosen, onClick = { onPick(choice.result); picking = false }, headlineContent = { Text(choice.name.text()) },
                            supportingContent = choice.version?.let { v ->
                                {
                                    Column {
                                        Text(v.counts.text())
                                        v.about?.let { Text(it.text(), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                                    }
                                }
                            },
                            modifier = if (i == current) Modifier.focusRequester(top) else Modifier,
                        )
                    }
                }
            }
            TakeFocus(top)
        }
    }
}

/** Where a database value came from, in words. */
@Composable
private fun dbSource(source: dev.raven.core.admin.FieldSource?): String = when {
    source == null -> stringResource(R.string.admin_db_from_unknown)
    source.byContributor -> stringResource(R.string.admin_db_from_contributor)
    source.aiGenerated -> stringResource(R.string.admin_db_from_ai, source.name.orEmpty())
    else -> stringResource(R.string.admin_db_from, source.name.orEmpty())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetadataTab(repository: MediaServer, item: MediaItem, themePreview: ((String, Boolean) -> Unit)?, notify: (String) -> Unit) {
    var m by remember { mutableStateOf<ItemMetadata?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // The show as the server has it: changing its order of episodes asks first.
    var stored by remember { mutableStateOf<ItemMetadata?>(null) }
    var reordering by remember { mutableStateOf(false) }
    LaunchedEffect(item.id) { runCatching { repository.metadata(item.id) }.onSuccess { m = it; stored = it }.onFailure { error = it.said() } }
    // What the Raven Metadata DB plugin would fill, to mark the values that are the database's (none without it).
    val db by produceState(dev.raven.core.admin.DatabaseValues.NONE, item.id) {
        value = runCatching { repository.databaseValues(item.id) }.getOrDefault(dev.raven.core.admin.DatabaseValues.NONE)
    }
    // The show's versions in the database, for the Episode order list (none without the plugin).
    val versions by produceState(emptyList<dev.raven.core.admin.EpisodeVersion>(), db.entryId) {
        value = db.entryId?.takeIf { item.kind == ItemKind.SERIES }?.let { runCatching { repository.episodeVersions(it) }.getOrNull() }.orEmpty()
    }
    val meta = m ?: run { Text(error?.let { stringResource(R.string.admin_load_failed, it) } ?: stringResource(R.string.admin_loading)); return }
    var newGenre by remember { mutableStateOf("") }
    val theme by produceState<Result<dev.raven.core.model.ThemeMusicInfo>?>(null, item.id) { value = runCatching { repository.themeMusicInfo(item.id) } }
    var previewing by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(item.id) { onDispose { if (previewing) themePreview?.invoke(item.id, false) } }
    val locked = meta.lockedFields.mapNotNull(dev.raven.core.admin.LockableField::of).toSet()
    fun toggleLock(f: dev.raven.core.admin.LockableField) {
        m = meta.copy(lockedFields = (if (f in locked) locked - f else locked + f).sortedBy { it.ordinal }.map { it.wire })
    }
    fun mark(field: dev.raven.core.admin.DbField, label: String): @Composable () -> Unit = { DbLine(db, field, meta, label) { m = it } }
    suspend fun isAdmin() = runCatching { repository.account().isAdmin }.getOrDefault(true)
    suspend fun save() {
        runCatching { repository.saveMetadata(meta) }
            .onSuccess {
                val again = dev.raven.core.admin.EpisodeOrders.needsRefresh(stored, meta) && isAdmin()
                stored = meta
                notify(context.getString(R.string.admin_saved))
                if (again) runCatching { repository.refreshItem(item.id, dev.raven.core.admin.RefreshMode.REPLACE_ALL, replaceImages = false, regenerateTrickplay = false) }
                    .onFailure { notify(context.getString(R.string.admin_refresh_failed, it.said().toString())) }
            }
            .onFailure { notify(context.getString(R.string.save_failed, it.said().toString())) }
    }
    if (reordering) dev.raven.tv.ui.pages.ConfirmChange(
        stringResource(R.string.admin_order_change_title), listOf(stringResource(R.string.admin_order_change_body)), stringResource(R.string.admin_order_change_action),
        onConfirm = { scope.launch { save() } }, onDismiss = { reordering = false },
    )
    val languages by produceState(emptyList<dev.raven.core.admin.MetadataPlace>()) { value = runCatching { repository.metadataLanguages() }.getOrDefault(emptyList()) }
    val countries by produceState(emptyList<dev.raven.core.admin.MetadataPlace>()) { value = runCatching { repository.metadataCountries() }.getOrDefault(emptyList()) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().fadingEdges(listState), state = listState, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp)) {
        db.entryId?.let { entry ->
            item { Text(stringResource(R.string.admin_db_entry, entry), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        // Where the file is on the server: folder and file names often say which film or edition it is.
        meta.path?.let { path ->
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.admin_file), style = MaterialTheme.typography.titleSmall)
                    Text(path, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            // Whether the title has theme music: its own, or its series'.
            val t = theme?.getOrNull()
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        theme == null -> stringResource(R.string.admin_theme_checking)
                        t == null -> stringResource(R.string.admin_theme_failed)
                        t.songs.isEmpty() -> stringResource(R.string.admin_theme_none)
                        t.inheritedFrom(item.id) != null -> if (t.songs.size == 1) stringResource(R.string.admin_theme_song_series, t.songs.first().name) else stringResource(R.string.admin_theme_songs_series, t.songs.size)
                        else -> if (t.songs.size == 1) stringResource(R.string.admin_theme_song_own, t.songs.first().name) else stringResource(R.string.admin_theme_songs_own, t.songs.size)
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (t != null && t.songs.isNotEmpty() && themePreview != null) OutlinedButton(onClick = {
                    themePreview(item.id, !previewing)
                    previewing = !previewing
                }) { Text(if (previewing) stringResource(R.string.admin_stop) else stringResource(R.string.admin_play)) }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LabeledField(stringResource(R.string.admin_field_title), meta.name, Modifier.weight(2f), below = mark(dev.raven.core.admin.DbField.NAME, stringResource(R.string.admin_field_title))) { m = meta.copy(name = it) }
                LabeledField(stringResource(R.string.admin_field_sort_title), meta.sortName.orEmpty(), Modifier.weight(1f)) { m = meta.copy(sortName = it) }
                LabeledField(stringResource(R.string.admin_field_original_title), meta.originalTitle.orEmpty(), Modifier.weight(1f), below = mark(dev.raven.core.admin.DbField.ORIGINAL_TITLE, stringResource(R.string.admin_field_original_title))) { m = meta.copy(originalTitle = it) }
            }
        }
        if (item.kind == ItemKind.MOVIE || item.kind == ItemKind.SERIES || item.kind == ItemKind.EPISODE) item { OriginalLanguage(languages, db, meta) { m = it } }
        item { LabeledField(stringResource(R.string.admin_field_tagline), meta.tagline.orEmpty(), below = mark(dev.raven.core.admin.DbField.TAGLINE, stringResource(R.string.admin_field_tagline))) { m = meta.copy(tagline = it) } }
        item { LabeledField(stringResource(R.string.admin_field_overview), meta.overview.orEmpty(), below = mark(dev.raven.core.admin.DbField.OVERVIEW, stringResource(R.string.admin_field_overview))) { m = meta.copy(overview = it) } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LabeledField(stringResource(R.string.admin_field_year), meta.productionYear?.toString().orEmpty(), Modifier.weight(1f), below = mark(dev.raven.core.admin.DbField.YEAR, stringResource(R.string.admin_field_year))) { m = meta.copy(productionYear = it.toIntOrNull()) }
                LabeledField(stringResource(R.string.admin_field_released), meta.premiereDate.orEmpty(), Modifier.weight(1.4f), below = mark(dev.raven.core.admin.DbField.PREMIERE_DATE, stringResource(R.string.admin_field_released))) { m = meta.copy(premiereDate = it) }
                LabeledField(stringResource(R.string.admin_field_age_rating), meta.officialRating.orEmpty(), Modifier.weight(1f), below = mark(dev.raven.core.admin.DbField.OFFICIAL_RATING, stringResource(R.string.admin_field_age_rating))) { m = meta.copy(officialRating = it) }
                LabeledField(stringResource(R.string.admin_field_rating), meta.communityRating?.toString().orEmpty(), Modifier.weight(1f)) { m = meta.copy(communityRating = it.toFloatOrNull()) }
                LabeledField(stringResource(R.string.admin_field_critics), meta.criticRating?.toInt()?.toString().orEmpty(), Modifier.weight(1f)) { m = meta.copy(criticRating = it.toFloatOrNull()) }
            }
        }
        if (item.kind == ItemKind.SERIES) item {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LabeledField(stringResource(R.string.admin_field_ended), meta.endDate.orEmpty(), Modifier.width(260.dp), below = mark(dev.raven.core.admin.DbField.END_DATE, stringResource(R.string.admin_field_ended))) { m = meta.copy(endDate = it) }
                PickField(stringResource(R.string.admin_field_status), meta.status, stringResource(R.string.admin_language_not_set), dev.raven.core.admin.SeriesState.choices.map { (key, name) -> key to name.text() }) { m = meta.copy(status = it) }
                EpisodeOrderField(dev.raven.core.admin.EpisodeOrders.choices(versions, meta)) { m = it }
            }
        }
        if (item.kind == ItemKind.EPISODE) item {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LabeledField(stringResource(R.string.admin_field_season), meta.parentIndexNumber?.toString().orEmpty(), Modifier.weight(1f), below = mark(dev.raven.core.admin.DbField.SEASON, stringResource(R.string.admin_field_season))) { m = meta.copy(parentIndexNumber = it.toIntOrNull()) }
                LabeledField(stringResource(R.string.admin_field_episode), meta.indexNumber?.toString().orEmpty(), Modifier.weight(1f), below = mark(dev.raven.core.admin.DbField.NUMBER, stringResource(R.string.admin_field_episode))) { m = meta.copy(indexNumber = it.toIntOrNull()) }
                LabeledField(stringResource(R.string.admin_field_airs_before_season), meta.airsBeforeSeason?.toString().orEmpty(), Modifier.weight(1f), below = mark(dev.raven.core.admin.DbField.AIRS_BEFORE_SEASON, stringResource(R.string.admin_field_airs_before_season))) { m = meta.copy(airsBeforeSeason = it.toIntOrNull()) }
                LabeledField(stringResource(R.string.admin_field_airs_before_episode), meta.airsBeforeEpisode?.toString().orEmpty(), Modifier.weight(1f), below = mark(dev.raven.core.admin.DbField.AIRS_BEFORE_EPISODE, stringResource(R.string.admin_field_airs_before_episode))) { m = meta.copy(airsBeforeEpisode = it.toIntOrNull()) }
                LabeledField(stringResource(R.string.admin_field_airs_after_season), meta.airsAfterSeason?.toString().orEmpty(), Modifier.weight(1f), below = mark(dev.raven.core.admin.DbField.AIRS_AFTER_SEASON, stringResource(R.string.admin_field_airs_after_season))) { m = meta.copy(airsAfterSeason = it.toIntOrNull()) }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.admin_genres_remove), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    meta.genres.forEach { g -> FilterChip(selected = true, onClick = { m = meta.copy(genres = meta.genres - g) }) { Text("$g  ✕") } }
                }
                mark(dev.raven.core.admin.DbField.GENRES, stringResource(R.string.admin_genres_remove))()
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(320.dp)) { TvTextField(newGenre, { newGenre = it }, placeholder = stringResource(R.string.admin_add_genre)) }
                    OutlinedButton(onClick = { if (newGenre.isNotBlank()) m = meta.copy(genres = meta.genres + newGenre.trim()); newGenre = "" }) { Text(stringResource(R.string.admin_add)) }
                }
            }
        }
        if (item.kind == ItemKind.MOVIE || item.kind == ItemKind.SERIES) item {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val own = stringResource(R.string.admin_as_library)
                PickField(stringResource(R.string.admin_field_metadata_language), meta.metadataLanguage, own, languages.map { it.code to it.name }) { m = meta.copy(metadataLanguage = it) }
                PickField(stringResource(R.string.admin_field_metadata_country), meta.metadataCountry, own, countries.map { it.code to it.name }) { m = meta.copy(metadataCountry = it) }
            }
        }
        item {
            // The title's IDs on the providers: the IDs the server's providers accept for this kind of
            // title (Jellyfin's ExternalIdInfos), then any other the title has.
            val accepted by produceState(emptyList<dev.raven.core.admin.ExternalIdField>(), item.id) { value = runCatching { repository.externalIdFields(item.id) }.getOrDefault(emptyList()) }
            val fields = dev.raven.core.admin.ExternalIds.fields(accepted.ifEmpty { listOf("Tmdb", "Imdb", "Tvdb").map { dev.raven.core.admin.ExternalIdField(it, it, null) } }, meta.providerIds)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.admin_external_ids), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    fields.forEach { f ->
                        val ids = meta.providerIds
                        val value = ids.entries.firstOrNull { it.key.equals(f.key, ignoreCase = true) }?.value.orEmpty()
                        LabeledField(f.label, value, Modifier.width(260.dp)) { v ->
                            m = meta.copy(providerIds = ids.filterKeys { !it.equals(f.key, ignoreCase = true) } + (if (v.isBlank()) emptyMap() else mapOf(f.key to v.trim())))
                        }
                    }
                }
                if (meta.links.isNotEmpty()) Text(
                    meta.links.joinToString("   ·   ") { "${it.first}: ${it.second}" },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            ListItem(selected = false, onClick = { m = meta.copy(lockData = !meta.lockData) }, headlineContent = { Text(stringResource(R.string.admin_lock_item)) },
                trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = meta.lockData, onCheckedChange = null) })
        }
        if (!meta.lockData) item {
            // Fields Jellyfin can lock one by one: refreshes and identifying leave them as they are.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.admin_locked_fields), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    dev.raven.core.admin.LockableField.entries.forEach { f ->
                        FilterChip(selected = f in locked, onClick = { toggleLock(f) }) { Text(if (f in locked) stringResource(R.string.admin_locked_field, f.label.text()) else f.label.text()) }
                    }
                }
            }
        }
        item {
            Button(onClick = {
                scope.launch {
                    // An admin's change of order makes Jellyfin fetch the whole show again at once; an editor's goes through the Companion, which doesn't.
                    if (dev.raven.core.admin.EpisodeOrders.changed(stored, meta) && isAdmin()) reordering = true else save()
                }
            }) { Text(stringResource(R.string.admin_save_changes)) }
        }
    }
}

@Composable
private fun IdentifyTab(repository: MediaServer, item: MediaItem, notify: (String) -> Unit) {
    var name by remember { mutableStateOf(item.displayTitle) }
    var year by remember { mutableStateOf(item.productionYear?.toString().orEmpty()) }
    // Identify by ID: an IMDb, TMDb or TVDb ID (or a link) finds exactly that title.
    var byId by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<Result<List<RemoteMatch>>?>(null) }
    var replaceImages by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val supported = item.kind in setOf(ItemKind.MOVIE, ItemKind.SERIES, ItemKind.BOX_SET, ItemKind.MUSIC_VIDEO)
    fun search() = scope.launch {
        results = null
        val id = dev.raven.core.admin.ExternalIds.guess(byId, digitsAre = if (item.kind == ItemKind.SERIES) "Tvdb" else "Tmdb")
        results = runCatching { if (id != null) repository.remoteSearch(item, name, year.toIntOrNull(), mapOf(id)) else repository.remoteSearch(item, name, year.toIntOrNull()) }
    }
    LaunchedEffect(Unit) { if (supported) search() }
    if (!supported) {
        Text(stringResource(R.string.admin_identify_unsupported))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            LabeledField(stringResource(R.string.admin_field_title), name, Modifier.weight(2f)) { name = it }
            LabeledField(stringResource(R.string.admin_field_year), year, Modifier.weight(1f)) { year = it }
            LabeledField(if (item.kind == ItemKind.SERIES) stringResource(R.string.admin_identify_by_id_tvdb) else stringResource(R.string.admin_identify_by_id_tmdb), byId, Modifier.weight(1.5f)) { byId = it }
            Button(onClick = { search() }) { Text(stringResource(R.string.admin_search)) }
            FilterChip(selected = replaceImages, onClick = { replaceImages = !replaceImages }) { Text(stringResource(R.string.admin_replace_images)) }
        }
        val list = results?.getOrNull()
        when {
            results == null -> Text(stringResource(R.string.admin_searching))
            list == null -> Text(stringResource(R.string.admin_search_failed, results?.exceptionOrNull()?.message.toString()), color = MaterialTheme.colorScheme.error)
            list.isEmpty() -> Text(stringResource(R.string.admin_no_matches))
            else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                items(list) { r ->
                    Card(onClick = {
                        scope.launch { runCatching { repository.applyMatch(item.id, r, replaceImages) }.onSuccess { notify(context.getString(R.string.admin_identified_as, r.name)) }.onFailure { notify(context.getString(R.string.admin_apply_failed, it.said().toString())) } }
                    }, modifier = Modifier.width(200.dp)) {
                        Column {
                            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).background(MaterialTheme.colorScheme.surfaceVariant)) {
                                r.imageUrl?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                            }
                            Text(r.name + (r.year?.let { " ($it)" } ?: ""), Modifier.padding(8.dp), maxLines = 2)
                            Text(r.providerName.orEmpty(), Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The title's images by kind; OK on one asks what to do (make it the main backdrop, delete). Kinds
 * with one image are replaced from the providers; backdrops are a set Raven rotates through, so
 * found ones are added. Sizes show on each, with small ones (blocky on a TV) marked.
 */
@OptIn(ExperimentalLayoutApi::class)
/** A found picture's card, 280 high: as wide as its shape asks, up to two to a page for wide ones (most logos, banners). */
private fun foundWidth(type: ImageType, img: RemoteImage): Float {
    val shape = img.width?.let { w -> img.height?.takeIf { it > 0 }?.let { h -> w.toFloat() / h } }
        ?: dev.raven.core.admin.RemoteImages.spec(type).ratio?.toFloat() ?: 2f
    return (280f * shape).coerceIn(140f, 440f)
}

@Composable
private fun ImagesTab(repository: MediaServer, item: MediaItem, openOn: ImageType? = null, onPlaced: () -> Unit = {}, notify: (String) -> Unit) {
    var reload by remember { mutableIntStateOf(0) }
    val images by produceState<List<ItemImage>?>(null, reload) { value = runCatching { repository.itemImages(item.id) }.getOrDefault(emptyList()) }
    val providers by produceState(emptyList<dev.raven.core.admin.ImageProvider>(), item.id) { value = runCatching { repository.imageProviders(item.id) }.getOrDefault(emptyList()) }
    // In a fix run: straight to the found pictures of the kind this title needs.
    var browsing by remember { mutableStateOf(openOn) }
    var linking by remember { mutableStateOf<ImageType?>(null) }
    var choosing by remember { mutableStateOf<ItemImage?>(null) }
    // A found backdrop waiting to be placed: replace the main one, add as main, or just add.
    var placing by remember { mutableStateOf<Pair<ImageType, String>?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun place(type: ImageType, url: String, placement: dev.raven.core.admin.ImagePlacement) {
        scope.launch {
            runCatching { dev.raven.core.admin.ImagePlacing.place(repository, item.id, type, placement) { repository.downloadRemoteImage(item.id, type, url) } }
                .onSuccess { notify(if (dev.raven.core.admin.ImagePlacing.holdsSeveral(type)) context.getString(R.string.admin_placement_done, placement.label.string()) else context.getString(R.string.admin_image_set)); reload++; onPlaced() }
                .onFailure { notify("${it.said()}") }
        }
    }
    val offered = providers.flatMap { it.types }.toSet()
    val kinds = ImageType.entries.filter { if (providers.isEmpty()) it in setOf(ImageType.PRIMARY, ImageType.BACKDROP, ImageType.LOGO, ImageType.THUMB, ImageType.BANNER) else it in offered || images.orEmpty().any { i -> i.type == it } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(bottom = 48.dp)) {
        items(kinds, key = { it.name }) { type ->
            val ofType = images.orEmpty().filter { it.type == type }.sortedBy { it.index ?: 0 }
            val several = type == ImageType.BACKDROP
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(type.label.text(), style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { browsing = type }) { Text(if (several) stringResource(R.string.admin_add_backdrops) else stringResource(R.string.admin_find_image, type.lower.text())) }
                    OutlinedButton(onClick = { linking = type }) { Text(stringResource(R.string.admin_from_link)) }
                }
                // The size guide for this kind.
                Text(stringResource(R.string.admin_best_size, dev.raven.core.admin.RemoteImages.spec(type, item.kind == ItemKind.EPISODE).line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (ofType.isEmpty()) item { Text(stringResource(R.string.admin_none), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(ofType, key = { "${it.type}-${it.index}" }) { img ->
                        Card(onClick = { choosing = img }, modifier = Modifier.height(140.dp).aspectRatio(img.width?.let { w -> img.height?.let { h -> w.toFloat() / h } } ?: 1f)) {
                            Box {
                                AsyncImage(img.url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                val shortfall = dev.raven.core.admin.RemoteImages.shortfall(type, img.width, img.height, item.kind == ItemKind.EPISODE)
                                val small = shortfall != null
                                Text(
                                    listOfNotNull(dev.raven.core.admin.RemoteImages.size(img.width, img.height), shortfall?.let { stringResource(R.string.admin_image_small, it) }, stringResource(R.string.admin_image_main).takeIf { several && (img.index ?: 0) == 0 }).joinToString(" · "),
                                    Modifier.align(Alignment.BottomStart).background(dev.raven.tv.ui.theme.scrim(0.6f)).padding(4.dp),
                                    style = MaterialTheme.typography.labelSmall, color = if (small) Color(0xFFFFC266) else Color.White,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    linking?.let { type ->
        FromLink(repository, item, type, onUse = { url ->
            linking = null
            if (dev.raven.core.admin.ImagePlacing.holdsSeveral(type)) placing = type to url
            else place(type, url, dev.raven.core.admin.ImagePlacement.REPLACE_MAIN)
        }, onCancel = { linking = null })
    }
    choosing?.let { img ->
        val keep = remember { FocusRequester() }
        dev.raven.tv.ui.lists.TvDialog({ choosing = null }, width = 520) {
            Text("${img.type.one.text()}${listOfNotNull(img.width, img.height).joinToString("×").ifBlank { null }?.let { " · $it" } ?: ""}", style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { choosing = null }, modifier = Modifier.focusRequester(keep)) { Text(stringResource(R.string.admin_keep)) }
                val index = img.index
                if (img.type == ImageType.BACKDROP && index != null && index > 0) Button(onClick = {
                    choosing = null
                    scope.launch { runCatching { repository.moveImage(item.id, img.type, index, 0) }.onSuccess { notify(context.getString(R.string.admin_main_backdrop_set)); reload++ }.onFailure { notify("${it.said()}") } }
                }) { Text(stringResource(R.string.admin_set_as_main)) }
                OutlinedButton(onClick = {
                    choosing = null
                    scope.launch { runCatching { repository.deleteImage(item.id, img.type, img.index) }.onSuccess { notify(context.getString(R.string.admin_deleted)); reload++ }.onFailure { notify("${it.said()}") } }
                }) { Text(stringResource(R.string.admin_delete)) }
            }
            TakeFocus(keep)
        }
    }
    browsing?.let { type ->
        var provider by remember(type) { mutableStateOf<String?>(null) }
        var allLanguages by remember(type) { mutableStateOf(false) }
        var textlessOnly by remember(type) { mutableStateOf(false) }
        var hideSmall by remember(type) { mutableStateOf(false) }
        var previewing by remember(type) { mutableStateOf<RemoteImage?>(null) }
        val episode = item.kind == ItemKind.EPISODE
        val added = remember(type) { androidx.compose.runtime.mutableStateListOf<String>() }
        val found by produceState<Result<List<RemoteImage>>?>(null, type, provider, allLanguages) {
            value = null
            val listed = runCatching { dev.raven.core.admin.RemoteImages.best(repository.remoteImages(item.id, type, provider, allLanguages)) }
            value = listed
            // Sizes the provider left out (Fanart.tv) and logos' transparency, read from the files, then sorted again.
            listed.getOrNull()?.takeIf { l -> l.any { dev.raven.core.admin.RemoteImages.needsReading(type, it) } }?.let { l ->
                value = Result.success(dev.raven.core.admin.RemoteImages.measured(type, l, repository::remoteImageFacts))
            }
        }
        fun pick(img: RemoteImage) {
            if (img.url in added) return
            if (dev.raven.core.admin.ImagePlacing.holdsSeveral(type)) placing = type to img.url
            else { added += img.url; browsing = null; place(type, img.url, dev.raven.core.admin.ImagePlacement.REPLACE_MAIN) }
        }
        val first = remember { FocusRequester() }
        Dialog(onDismissRequest = { browsing = null }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.width(1000.dp).height(600.dp).background(MaterialTheme.colorScheme.surface, androidx.tv.material3.MaterialTheme.shapes.medium).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.admin_from_providers, type.label.text()), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { browsing = null }, modifier = Modifier.focusRequester(first)) { Text(if (type == ImageType.BACKDROP) stringResource(R.string.admin_done) else stringResource(R.string.close)) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceLine(
                        stringResource(R.string.admin_provider), listOf<Pair<String?, String>>(null to stringResource(R.string.admin_all_providers)) + providers.filter { type in it.types }.map { it.name to it.name },
                        provider, width = 340.dp, below = true,
                    ) { provider = it }
                    FilterChip(selected = allLanguages, onClick = { allLanguages = !allLanguages }, modifier = Modifier.padding(start = 12.dp)) { Text(stringResource(R.string.admin_all_languages)) }
                    // No language on TMDb (and the others) means no words on the picture.
                    FilterChip(selected = textlessOnly, onClick = { textlessOnly = !textlessOnly }) { Text(stringResource(R.string.admin_textless_only)) }
                    FilterChip(selected = hideSmall, onClick = { hideSmall = !hideSmall }) { Text(stringResource(R.string.admin_hide_small)) }
                }
                Text(stringResource(R.string.admin_best_size, dev.raven.core.admin.RemoteImages.spec(type, episode).line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Which providers gave nothing: one that failed looks the same to the server as one with nothing.
                if (provider == null) found?.getOrNull()?.let { all ->
                    dev.raven.core.admin.RemoteImages.silent(providers.filter { type in it.types }.map { it.name }, all, allLanguages)
                }?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                val list = found?.getOrNull()?.filter {
                    (!textlessOnly || dev.raven.core.admin.RemoteImages.isTextless(it)) && !(hideSmall && dev.raven.core.admin.RemoteImages.isSmall(type, it.width, it.height, episode))
                }
                when {
                    found == null -> Text(stringResource(R.string.admin_searching))
                    list.isNullOrEmpty() -> Text(
                        if (textlessOnly || hideSmall) stringResource(R.string.admin_images_none_filtered)
                        else if (allLanguages) stringResource(R.string.admin_images_none_found)
                        else stringResource(R.string.admin_images_none_language),
                    )
                    // Room around the row for a picture growing as it's focused.
                    else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(24.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 20.dp, horizontal = 16.dp)) {
                        items(list, key = { it.url }) { img ->
                            val small = dev.raven.core.admin.RemoteImages.isSmall(type, img.width, img.height, episode) || dev.raven.core.admin.RemoteImages.isOpaque(type, img)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Card(onClick = {
                                    // Logos and clear art are seen first over the title's own picture.
                                    if (type in dev.raven.core.admin.RemoteImages.PREVIEWED && img.url !in added) previewing = img else pick(img)
                                }, modifier = Modifier.height(280.dp).width(foundWidth(type, img).dp)) {
                                    Box {
                                        // Whole: a wide logo or banner is as wide as its card, never cut off by it.
                                        AsyncImage(img.thumbnailUrl ?: img.url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                                        if (img.url in added) Text(stringResource(R.string.admin_picked), Modifier.align(Alignment.Center).background(dev.raven.tv.ui.theme.scrim(0.8f), androidx.tv.material3.MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 4.dp), color = Color.White)
                                        // Its source, language (or Textless) and size on a band inside the picture: it grows with it, never covered.
                                        Text(
                                            dev.raven.core.admin.RemoteImages.band(type, img, episode).text(),
                                            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(dev.raven.tv.ui.theme.scrim(0.8f)).padding(horizontal = 8.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelMedium, color = if (small) Color(0xFFFFC266) else Color.White, maxLines = 2,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        TakeFocus(first, type)
        previewing?.let { img ->
            LogoPreview(repository, item, type, img, episode, onUse = { previewing = null; pick(img) }, onBack = { previewing = null })
        }
        placing?.let { (t, url) ->
            val cancel = remember { FocusRequester() }
            dev.raven.tv.ui.lists.TvDialog({ placing = null }, width = 640) {
                Text(stringResource(R.string.admin_new_backdrop), style = MaterialTheme.typography.headlineSmall)
                dev.raven.core.admin.ImagePlacement.entries.forEach { p ->
                    ListItem(selected = false, onClick = { placing = null; added += url; place(t, url, p) },
                        headlineContent = { Text(p.label.text()) }, supportingContent = { Text(p.note.text()) })
                }
                OutlinedButton(onClick = { placing = null }, modifier = Modifier.focusRequester(cancel)) { Text(stringResource(R.string.cancel)) }
                TakeFocus(cancel)
            }
        }
    }
}

@Composable
private fun RefreshTab(repository: MediaServer, item: MediaItem, creditsCheck: Boolean, notify: (String) -> Unit) {
    var mode by remember { mutableStateOf(RefreshMode.MISSING) }
    var images by remember { mutableStateOf(false) }
    var trickplay by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    Column(Modifier.width(640.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RefreshMode.entries.forEach { r ->
            ListItem(selected = mode == r, onClick = { mode = r }, headlineContent = { Text(r.label.text()) }, trailingContent = { if (mode == r) Text("✓", color = dev.raven.tv.ui.theme.accentText()) })
        }
        ListItem(selected = false, onClick = { images = !images }, headlineContent = { Text(stringResource(R.string.admin_replace_existing_images)) }, trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = images, onCheckedChange = null) })
        ListItem(selected = false, onClick = { trickplay = !trickplay }, headlineContent = { Text(stringResource(R.string.admin_regenerate_trickplay)) }, trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = trickplay, onCheckedChange = null) })
        Button(onClick = {
            scope.launch { runCatching { repository.refreshItem(item.id, mode, images, trickplay) }.onSuccess { notify(context.getString(R.string.admin_refresh_started)) }.onFailure { notify(context.getString(R.string.admin_refresh_failed, it.said().toString())) } }
        }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.admin_refresh)) }
        if (creditsCheck) CreditsCheck(repository, item)
    }
}

/**
 * Admins: the Companion's credits reader on this title, in a few words (where the credits start,
 * any scene during or after them, and why). The TV has no clipboard to hand the frame-by-frame
 * report on, and it's too long for a QR code, so the phone app's Manage → Refresh copies it.
 */
@Composable
private fun CreditsCheck(repository: MediaServer, item: MediaItem) {
    val scope = rememberCoroutineScope()
    var report by remember(item.id) { mutableStateOf<dev.raven.core.playback.CreditsReport?>(null) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var asking by remember(item.id) { mutableStateOf(false) }
    val context = LocalContext.current
    fun ask() {
        asking = true
        scope.launch {
            runCatching { repository.creditsReport(item.id) }.onSuccess { report = it; error = null }.onFailure { error = context.getString(R.string.admin_credits_failed, it.said().toString()) }
            asking = false
        }
    }
    LaunchedEffect(report) {
        if (report?.reading == true) { delay(dev.raven.core.playback.CreditsReport.RECHECK_MS); ask() }
    }
    ListItem(
        selected = false,
        onClick = { if (!asking) ask() },
        modifier = Modifier.padding(top = 12.dp),
        headlineContent = { Text(if (asking) stringResource(R.string.admin_checking) else stringResource(R.string.admin_credits_check)) },
    )
    report?.let { r ->
        Text(r.summary().text(), style = MaterialTheme.typography.bodyMedium)
    }
    error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
}

// ---- Whole server ----

/**
 * Admin tools for the server: scan, tasks, activity, devices, users. With [metadataEditors] (the
 * Companion's feature `metadata`), Users gains the "Metadata editor" switch and a "Metadata edits"
 * tab reads and undoes the editors' changes.
 */
@Composable
fun ServerAdminScreen(repository: MediaServer, metadataEditors: Boolean = false, startTab: Int = 0, onOpenTask: (String) -> Unit = {}) {
    var tab by remember { mutableIntStateOf(startTab) }
    var status by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val tabs = listOf(stringResource(R.string.admin_tab_tasks), stringResource(R.string.admin_tab_activity), stringResource(R.string.admin_tab_devices), stringResource(R.string.admin_tab_users), stringResource(R.string.admin_tab_libraries)) + listOfNotNull(stringResource(R.string.admin_tab_metadata_edits).takeIf { metadataEditors })
    Column(Modifier.fillMaxSize().padding(start = PagePadding, end = PagePadding, top = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column {
                Text(stringResource(R.string.admin_server), style = MaterialTheme.typography.headlineMedium)
                // The address on one line, without "http://" (never broken mid-address).
                Text(
                    repository.serverUrl.orEmpty().substringAfter("://"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1, softWrap = false,
                )
            }
            // The tabs take the room left and scroll when it's short (focus brings each into view).
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp)) { Tabs(tabs, tab, { tab = it; status = null }, first) }
            Button(onClick = { scope.launch { runCatching { repository.scanAllLibraries() }.onSuccess { status = context.getString(R.string.admin_scan_started) }.onFailure { status = "${it.said()}" } } }) { Text(stringResource(R.string.admin_scan_libraries)) }
        }
        Status(status)
        when (tab) {
            0 -> dev.raven.tv.ui.settings.TaskList(repository, onOpen = onOpenTask)
            1 -> ActivityTab(repository)
            2 -> DevicesTab(repository) { status = it }
            3 -> UsersTab(repository, metadataEditors) { status = it }
            4 -> LibrariesTab(repository) { status = it }
            else -> MetadataEditsTab(repository) { status = it }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun ActivityTab(repository: MediaServer) {
    val list = polled(10_000) { repository.activity(100) }?.getOrNull() ?: run { Text(stringResource(R.string.admin_loading)); return }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 48.dp)) {
        items(list, key = { it.id }) { e ->
            ListItem(
                selected = false,
                onClick = {},
                headlineContent = { Text(e.name) },
                supportingContent = { Text(listOfNotNull(e.date.take(16).replace('T', ' '), e.overview).joinToString(" · "), maxLines = 2) },
                leadingContent = { Text(if (e.severity == "Error") "!" else "•", color = if (e.severity == "Error") errorText() else MaterialTheme.colorScheme.primary) },
            )
        }
    }
}

@Composable
private fun DevicesTab(repository: MediaServer, notify: (String) -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    val list = polled(4_000, tick) { repository.sessions() }?.getOrNull() ?: run { Text(stringResource(R.string.admin_loading)); return }
    var messaging by remember { mutableStateOf<ServerSession?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 48.dp)) {
        items(list, key = { it.id }) { s ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("${s.userName ?: stringResource(R.string.admin_someone)} · ${s.deviceName ?: s.client}", style = MaterialTheme.typography.titleMedium)
                    Text(listOfNotNull(s.client, s.remoteAddress).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    s.nowPlaying?.let { np ->
                        Text(((np.episodeLabel?.let { "${np.displayTitle} $it" } ?: np.name) + (s.positionMs?.let { " · ${formatClock(it)}" } ?: "")).let { if (s.isPaused) stringResource(R.string.admin_session_paused, it) else stringResource(R.string.admin_session_playing, it) },
                            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (s.supportsRemoteControl) OutlinedButton(onClick = { messaging = s }) { Text(stringResource(R.string.admin_message)) }
                if (s.nowPlaying != null && s.supportsMediaControl) {
                    val cmd = if (s.isPaused) SessionCommand.UNPAUSE else SessionCommand.PAUSE
                    OutlinedButton(onClick = { scope.launch { runCatching { repository.sessionCommand(s.id, cmd) }.onFailure { notify("${it.said()}") }; tick++ } }) { Text(cmd.label) }
                    OutlinedButton(onClick = { scope.launch { runCatching { repository.sessionCommand(s.id, SessionCommand.STOP) }.onFailure { notify("${it.said()}") }; tick++ } }) { Text(stringResource(R.string.admin_stop)) }
                }
            }
        }
    }
    messaging?.let { s ->
        var text by remember { mutableStateOf("") }
        val first = remember { FocusRequester() }
        dev.raven.tv.ui.lists.TvDialog({ messaging = null }, width = 520) {
            Column(
                Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.admin_message_title, (s.deviceName ?: s.userName).toString()), style = MaterialTheme.typography.headlineSmall)
                TvTextField(text, { text = it }, placeholder = stringResource(R.string.admin_message_placeholder), modifier = Modifier.focusRequester(first))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        messaging = null
                        scope.launch { runCatching { repository.sendMessage(s.id, context.getString(R.string.admin_message_header), text) }.onSuccess { notify(context.getString(R.string.admin_sent)) }.onFailure { notify("${it.said()}") } }
                    }) { Text(stringResource(R.string.admin_send)) }
                    OutlinedButton(onClick = { messaging = null }) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
        TakeFocus(first, s.id)
    }
}

private val PERMISSIONS: List<Triple<Int, (UserPermissions) -> Boolean, (UserPermissions, Boolean) -> UserPermissions>> = listOf(
    Triple(R.string.admin_perm_administrator, { p -> p.isAdministrator }, { p, v -> p.copy(isAdministrator = v) }),
    Triple(R.string.admin_perm_disabled, { p -> p.isDisabled }, { p, v -> p.copy(isDisabled = v) }),
    Triple(R.string.admin_perm_remote_access, { p -> p.enableRemoteAccess }, { p, v -> p.copy(enableRemoteAccess = v) }),
    Triple(R.string.admin_perm_transcoding, { p -> p.enableVideoTranscoding }, { p, v -> p.copy(enableVideoTranscoding = v) }),
    Triple(R.string.admin_perm_downloads, { p -> p.enableContentDownloading }, { p, v -> p.copy(enableContentDownloading = v) }),
    Triple(R.string.admin_perm_delete_media, { p -> p.enableContentDeletion }, { p, v -> p.copy(enableContentDeletion = v) }),
    Triple(R.string.admin_perm_live_tv, { p -> p.enableLiveTvAccess }, { p, v -> p.copy(enableLiveTvAccess = v) }),
    Triple(R.string.admin_perm_collections, { p -> p.enableCollectionManagement }, { p, v -> p.copy(enableCollectionManagement = v) }),
    Triple(R.string.admin_perm_all_libraries, { p -> p.enableAllFolders }, { p, v -> p.copy(enableAllFolders = v) }),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsersTab(repository: MediaServer, metadataEditors: Boolean, notify: (String) -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    val users by produceState<List<UserAccount>?>(null, tick) { value = runCatching { repository.users() }.getOrNull() }
    // Metadata editors (Companion): who has the role, in which libraries.
    val editors by produceState<List<dev.raven.core.admin.MetadataEditor>>(emptyList(), tick, metadataEditors) {
        value = if (metadataEditors) runCatching { repository.metadataEditors() }.getOrDefault(emptyList()) else emptyList()
    }
    val libraries by produceState<List<MediaItem>>(emptyList(), metadataEditors) {
        value = if (metadataEditors) runCatching { repository.views() }.getOrDefault(emptyList()) else emptyList()
    }
    var selected by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val list = users ?: run { Text(stringResource(R.string.admin_loading)); return }
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        LazyColumn(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(list, key = { it.id }) { u ->
                ListItem(selected = selected == u.id, onClick = { selected = u.id }, headlineContent = { Text(u.name) },
                    supportingContent = {
                        Text(
                            when {
                                u.permissions.isAdministrator -> stringResource(R.string.admin_role_administrator)
                                u.permissions.isDisabled -> stringResource(R.string.admin_role_disabled)
                                editors.any { it.userId == u.id } -> stringResource(R.string.admin_role_editor)
                                else -> stringResource(R.string.admin_role_user)
                            },
                        )
                    })
            }
        }
        val u = list.firstOrNull { it.id == selected }
        if (u == null) {
            Text(stringResource(R.string.admin_choose_user), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            val self = u.id == repository.userId
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 48.dp)) {
                items(PERMISSIONS, key = { it.first }) { (label, get, set) ->
                    val locked = self && (label == R.string.admin_perm_administrator || label == R.string.admin_perm_disabled)
                    ListItem(
                        selected = false,
                        enabled = !locked,
                        onClick = { scope.launch { runCatching { repository.setPermissions(u.id, set(u.permissions, !get(u.permissions))) }.onFailure { notify("${it.said()}") }; tick++ } },
                        headlineContent = { Text(stringResource(label)) },
                        trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = get(u.permissions), onCheckedChange = null) },
                    )
                }
                // Administrators edit everything anyway: the role is for everyone else.
                if (metadataEditors && !u.permissions.isAdministrator) {
                    val scope0 = editors.firstOrNull { it.userId == u.id }?.scope ?: dev.raven.core.admin.MetadataEditorScope.NONE
                    fun set(next: dev.raven.core.admin.MetadataEditorScope) {
                        scope.launch { runCatching { repository.setMetadataEditor(u.id, next) }.onFailure { notify("${it.said()}") }; tick++ }
                    }
                    item(key = "editor") {
                        ListItem(
                            selected = false,
                            onClick = { set(if (scope0.isEditor) dev.raven.core.admin.MetadataEditorScope.NONE else dev.raven.core.admin.MetadataEditorScope(true, allLibraries = true)) },
                            headlineContent = { Text(stringResource(R.string.admin_role_editor)) },
                            supportingContent = { Text(stringResource(R.string.admin_every_change_logged), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                            trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = scope0.isEditor, onCheckedChange = null) },
                        )
                    }
                    if (scope0.isEditor) item(key = "editor-libraries") {
                        // Unticking the last one goes back to all of them (MetadataEditors.toggle).
                        TicksLine(
                            stringResource(R.string.admin_in_these_libraries), libraries.map { it.id to it.name }, if (scope0.allLibraries) emptyList() else scope0.libraryIds,
                            stringResource(R.string.admin_all_libraries), Modifier.padding(start = 28.dp, top = 6.dp),
                            onClear = { set(scope0.copy(allLibraries = true, libraryIds = emptyList())) },
                        ) { set(dev.raven.core.admin.MetadataEditors.toggle(scope0, it)) }
                    }
                }
            }
        }
    }
}

/**
 * The metadata editors' changes, newest first (Companion feature `metadata`): when, who, the title
 * and what changed; OK on one that can be undone asks first, then puts it back (or says why not).
 */
@Composable
private fun MetadataEditsTab(repository: MediaServer, notify: (String) -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    val result by produceState<Result<List<dev.raven.core.admin.MetadataEdit>>?>(null, tick) { value = runCatching { repository.metadataEdits(100) } }
    var undoing by remember { mutableStateOf<dev.raven.core.admin.MetadataEdit?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val list = result?.getOrNull() ?: run {
        Text(result?.exceptionOrNull()?.let { stringResource(R.string.admin_edits_load_failed, it.saidText().toString()) } ?: stringResource(R.string.admin_loading))
        return
    }
    if (list.isEmpty()) {
        Text(stringResource(R.string.admin_no_changes), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val now = System.currentTimeMillis()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 48.dp)) {
        items(list, key = { it.id }) { e ->
            ListItem(
                selected = false,
                onClick = { if (e.canUndo) undoing = e },
                headlineContent = { Text(stringResource(R.string.admin_edit_headline, e.itemName.ifBlank { stringResource(R.string.admin_a_title) }, e.kind.label.text()), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(listOf(dev.raven.core.playback.agoLabel(e.atMs, now).text(), e.userName, e.summary).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
                },
                trailingContent = { if (e.canUndo) Text(stringResource(R.string.admin_undo), color = dev.raven.tv.ui.theme.accentText()) },
            )
        }
    }
    undoing?.let { e ->
        val confirm = remember { FocusRequester() }
        dev.raven.tv.ui.lists.TvDialog({ undoing = null }, width = 560) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.admin_undo_title), style = MaterialTheme.typography.headlineSmall)
                Text(listOf(e.userName, e.itemName, e.summary).filter { it.isNotBlank() }.joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        undoing = null
                        scope.launch {
                            runCatching { repository.undoMetadataEdit(e.id) }
                                .onSuccess { notify(context.getString(R.string.admin_undone, e.itemName)); tick++ }
                                .onFailure { notify(context.getString(R.string.admin_undo_failed, it.said().toString())) }
                        }
                    }, modifier = Modifier.focusRequester(confirm)) { Text(stringResource(R.string.admin_undo)) }
                    OutlinedButton(onClick = { undoing = null }) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
        TakeFocus(confirm, e.id)
    }
}

/**
 * A logo (or clear art) seen before it's picked: over the title's own backdrop as its pages show it,
 * and on plain dark and light, so a white logo that vanishes on bright art shows up here.
 */
@Composable
internal fun LogoPreview(repository: MediaServer, item: MediaItem, type: ImageType, img: RemoteImage, episode: Boolean, onUse: () -> Unit, onBack: () -> Unit) {
    val use = remember { FocusRequester() }
    Dialog(onDismissRequest = onBack, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(940.dp).background(MaterialTheme.colorScheme.surface, androidx.tv.material3.MaterialTheme.shapes.medium).padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.admin_logo_preview_title, type.lower.text()), style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.width(600.dp).height(338.dp).clip(androidx.tv.material3.MaterialTheme.shapes.small).background(Color.Black)) {
                    AsyncImage(repository.backdropUrl(item), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0x99000000), Color.Transparent))))
                    AsyncImage(img.url, stringResource(R.string.admin_image_description, type.lower.text()), contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                        modifier = Modifier.align(Alignment.BottomStart).padding(24.dp).width(270.dp).height(110.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(stringResource(R.string.admin_on_dark) to Color(0xFF101114), stringResource(R.string.admin_on_light) to Color(0xFFE9E6E0)).forEach { (label, bg) ->
                        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(Modifier.width(250.dp).height(135.dp).clip(androidx.tv.material3.MaterialTheme.shapes.small).background(bg).padding(12.dp)) {
                            AsyncImage(img.url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
            Text(dev.raven.core.admin.RemoteImages.band(type, img, episode).text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onUse, modifier = Modifier.focusRequester(use)) { Text(stringResource(R.string.admin_use_this, type.lower.text())) }
                OutlinedButton(onClick = onBack) { Text(stringResource(R.string.admin_back)) }
            }
        }
    }
    TakeFocus(use)
}

/**
 * An image from a link (sites with no Jellyfin provider, such as MediUX or ThePosterDB): paste its
 * address, see it with its size and band (read from the file, as found images are), then use it;
 * the server downloads it like a found image.
 */
@Composable
private fun FromLink(repository: MediaServer, item: MediaItem, type: ImageType, onUse: (String) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val url = text.trim()
    val problem = dev.raven.core.admin.RemoteImages.linkProblem(url)
    val facts by produceState<dev.raven.core.admin.ImageFacts?>(null, url, problem) {
        value = null
        if (problem == null) { kotlinx.coroutines.delay(400); value = repository.remoteImageFacts(url) }
    }
    val episode = item.kind == ItemKind.EPISODE
    val shown = dev.raven.core.admin.RemoteImages.sized(RemoteImage(url, null, "Link", null, null, null, null), facts)
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onCancel, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(900.dp).background(MaterialTheme.colorScheme.surface, androidx.tv.material3.MaterialTheme.shapes.medium).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.admin_from_link_title, type.label.text()), style = MaterialTheme.typography.headlineSmall)
            Text(".jpg · .png · .webp", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            dev.raven.tv.ui.components.TvTextField(text, { text = it }, "https://…", Modifier.fillMaxWidth().focusRequester(first))
            if (url.isNotEmpty() && problem != null) Text(problem.text(), color = MaterialTheme.colorScheme.error)
            if (problem == null) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.height(220.dp).aspectRatio(shown.width?.let { w -> shown.height?.let { h -> w.toFloat() / h } } ?: 1f).clip(androidx.tv.material3.MaterialTheme.shapes.small).background(androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant)) {
                    AsyncImage(url, stringResource(R.string.admin_image_at_address, type.lower.text()), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (facts == null) stringResource(R.string.admin_loading_image) else dev.raven.core.admin.RemoteImages.band(type, shown, episode, source = false).text(), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.admin_best_size, dev.raven.core.admin.RemoteImages.spec(type, episode).line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { onUse(url) }, enabled = problem == null) { Text(stringResource(R.string.admin_use_it)) }
                OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
    TakeFocus(first)
}

/** Where a fix run is: "Fixing 3 of 24 · Show · S1E2", and Skip to move on without picking. */
@Composable
private fun FixRunBar(at: Int, run: List<dev.raven.core.admin.FixStep>, onSkip: () -> Unit) {
    val step = run.getOrNull(at)
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), androidx.tv.material3.MaterialTheme.shapes.small).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            if (step == null) stringResource(R.string.admin_fix_run_finished) else stringResource(R.string.admin_fixing, at + 1, run.size, step.title.text(), step.type.lower.text()),
            style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (step != null) OutlinedButton(onClick = onSkip) { Text(stringResource(R.string.admin_skip)) }
    }
}
