package dev.raven.tv.ui.settings

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.android.words.said
import dev.raven.android.words.text
import dev.raven.core.admin.ImageFlawKind
import dev.raven.core.admin.ImageGuide
import dev.raven.core.admin.ImageOverviewAsk
import dev.raven.core.admin.ImageType
import dev.raven.core.admin.RefreshMode
import dev.raven.core.admin.bytesLabel
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.MediaItem
import dev.raven.tv.R
import dev.raven.tv.ui.lists.ChoiceLine
import dev.raven.tv.ui.lists.SettingLines
import dev.raven.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.launch

private val IMAGE_LIBRARIES = setOf(CollectionKind.MOVIES, CollectionKind.TV_SHOWS, CollectionKind.MIXED, CollectionKind.HOME_VIDEOS, CollectionKind.MUSIC_VIDEOS, CollectionKind.BOX_SETS)
private val Amber = Color(0xFFFFC266)

/** How many reduced logos are listed before "Show all". */
private const val LOGOS_SHOWN = 5

/**
 * Settings → Tools → Library images overview (admins, Companion feature `imagesurvey`): every
 * title's images, the space they take, and which are missing, small, the wrong shape or gone.
 * A kind of picture narrows the list to it, a kind of title to what it's missing; each title opens
 * Manage on Images.
 */
@Composable
fun ImagesOverviewScreen(container: AppContainer, onManage: (String) -> Unit, onFixRun: (String) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val companion by container.companion.collectAsState()
    val available = companion?.features?.contains(ImageGuide.FEATURE) == true
    val libraries by produceState(emptyList<MediaItem>()) {
        value = runCatching { container.server.views() }.getOrDefault(emptyList()).filter { it.collection in IMAGE_LIBRARIES }
    }
    val kept = container.lastImageOverview
    var libraryId by remember { mutableStateOf(kept?.first?.libraryId) }
    var only by remember { mutableStateOf(kept?.first?.only) }
    var onlyType by remember { mutableStateOf(kept?.first?.onlyType) }
    var overview by remember { mutableStateOf(kept?.second) }
    var reading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var asked by remember { mutableStateOf(setOf<String>()) }
    // "Find missing for these": how far the asking has got.
    var finding by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    fun findMissing(ids: List<String>) {
        scope.launch {
            sending = true
            ids.forEachIndexed { n, id ->
                finding = context.getString(R.string.images_overview_sending, n + 1, ids.size)
                runCatching { container.server.refreshItem(id, RefreshMode.MISSING, replaceImages = false, regenerateTrickplay = false) }.onSuccess { asked = asked + id }
            }
            sending = false
            finding = context.getString(R.string.images_overview_requested, ids.size)
        }
    }
    val first = remember { FocusRequester() }
    fun load() {
        val ask = ImageOverviewAsk(libraryId, only, onlyType)
        reading = true
        error = null
        scope.launch {
            runCatching { container.imageOverview(ask) }
                .onSuccess { overview = it }
                .onFailure { error = context.getString(R.string.images_overview_read_failed, (it.said() ?: it::class.simpleName).toString()) }
            reading = false
        }
    }
    LaunchedEffect(available, libraryId, only, onlyType) {
        if (available && container.lastImageOverview?.first != ImageOverviewAsk(libraryId, only, onlyType)) load()
    }

    // The server's image providers, and logos saved shrunken: looked at beside the overview, never waited for.
    val sources = remember { dev.raven.android.admin.ImageSourcesModel(container.server) }
    val hasSources = companion?.features?.contains(dev.raven.core.admin.ImageProvidersCheck.FEATURE) == true
    var allLogos by remember { mutableStateOf(false) }
    LaunchedEffect(hasSources) { if (hasSources) sources.look() }
    LaunchedEffect(hasSources, libraryId) { if (hasSources) sources.readLogos(libraryId) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.images_overview_title), style = MaterialTheme.typography.headlineMedium)
                if (!available) {
                    // Focus has somewhere to be.
                    Text(
                        stringResource(R.string.companion_required),
                        modifier = Modifier.focusRequester(first).focusable(),
                    )
                    return@Column
                }
                ChoiceLine(
                    stringResource(R.string.images_overview_library), listOf<Pair<String?, String>>(null to stringResource(R.string.images_overview_all_libraries)) + libraries.map { it.id to it.name },
                    libraryId, Modifier.focusRequester(first),
                ) { libraryId = it }
                if (reading) Text(stringResource(R.string.images_overview_reading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        if (hasSources) {
            item(key = "sources") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Heading(stringResource(R.string.images_sources_title))
                    val c = sources.check
                    if (c == null && sources.busy) Text(stringResource(R.string.images_sources_checking), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    sources.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    c?.answering?.let { Text(it.text()) }
                    c?.providers?.forEach { p -> p.line?.let { Text(it.text(), color = if (p.warns) Amber else MaterialTheme.colorScheme.onSurfaceVariant) } }
                    if (c?.fanartMissing == true) Text(stringResource(R.string.images_sources_no_fanart), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // A line stays once it's put right, so focus stays with it.
            items(sources.restored + sources.check?.shrunk.orEmpty(), key = { "s-${it.wire}" }) { kind ->
                val done = kind in sources.restored
                ListItem(
                    selected = false,
                    onClick = { if (!done) scope.launch { sources.useFullSize(kind) } },
                    headlineContent = { Text((if (done) kind.restoredLine else kind.line).text(), color = if (done) Color.Unspecified else Amber) },
                    trailingContent = { if (!done) Text(stringResource(R.string.images_sources_use_full), color = dev.raven.tv.ui.theme.accentText()) },
                )
            }
            if (sources.logos.isNotEmpty() || sources.status != null) {
                item(key = "logos") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Heading(stringResource(R.string.images_sources_logos))
                        if (sources.logos.isNotEmpty()) Text(stringResource(R.string.images_sources_logos_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (sources.logos.isNotEmpty() && sources.check?.logosShrunk == true) Text(stringResource(R.string.images_sources_logos_first), color = Amber)
                        sources.status?.let { Text(it.text(), color = MaterialTheme.colorScheme.primary) }
                    }
                }
                item(key = "logos-replace") {
                    ListItem(
                        selected = false,
                        onClick = { if (sources.canReplace) scope.launch { sources.replaceLogos() } },
                        headlineContent = { Text(stringResource(R.string.images_sources_replace, sources.logos.size), color = if (sources.canReplace) dev.raven.tv.ui.theme.accentText() else MaterialTheme.colorScheme.onSurfaceVariant) },
                    )
                }
                items(if (allLogos) sources.logos else sources.logos.take(LOGOS_SHOWN), key = { "l-${it.itemId}" }) { logo ->
                    ListItem(
                        selected = false,
                        onClick = { onManage(logo.itemId) },
                        headlineContent = { Text(logo.name) },
                        supportingContent = { Text(logo.size.text()) },
                        trailingContent = { Text(stringResource(R.string.images_overview_images_link), color = dev.raven.tv.ui.theme.accentText()) },
                    )
                }
                if (!allLogos && sources.logos.size > LOGOS_SHOWN) item(key = "logos-all") {
                    OutlinedButton(onClick = { allLogos = true }) { Text(stringResource(R.string.images_sources_show_all, sources.logos.size)) }
                }
            }
        }
        val o = overview?.takeIf { available } ?: return@LazyColumn
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                Text(bytesLabel(o.bytes).text(), style = MaterialTheme.typography.displaySmall)
                Column(Modifier.weight(1f)) {
                    Text(o.summary.text())
                    Text(
                        if (o.opaque > 0) stringResource(R.string.images_overview_totals_opaque, o.complete, o.items, o.missing, o.small, o.misshapen, o.gone, o.opaque) else stringResource(R.string.images_overview_totals, o.complete, o.items, o.missing, o.small, o.misshapen, o.gone),
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall,
                    )
                }
                OutlinedButton(onClick = ::load, enabled = !reading) { Text(stringResource(R.string.images_overview_read_again)) }
            }
        }
        item { Heading(stringResource(R.string.images_overview_by_picture)) }
        items(o.types, key = { "t-${it.typeName}" }) { t ->
            ListItem(
                selected = onlyType != null && onlyType == t.type,
                onClick = { t.type?.let { onlyType = if (onlyType == it) null else it } },
                headlineContent = { Text(t.label.text()) },
                supportingContent = { Text(t.detail.text(), color = if (t.small + t.misshapen + t.gone + t.opaque > 0) Amber else Color.Unspecified) },
            )
        }
        item { Heading(stringResource(R.string.images_overview_by_title)) }
        items(o.kinds, key = { "k-${it.kindName}" }) { k ->
            ListItem(
                selected = false,
                onClick = { only = ImageFlawKind.MISSING; onlyType = null },
                headlineContent = { Text(k.label.text()) },
                supportingContent = {
                    Column {
                        Text(k.detail.text())
                        k.missingLine?.let { Text(it.text(), color = Amber) }
                    }
                },
            )
        }
        item {
            Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.images_overview_to_look_at), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                SettingLines {
                    ChoiceLine(stringResource(R.string.images_overview_problem), listOf<Pair<ImageFlawKind?, String>>(null to stringResource(R.string.images_overview_anything)) + ImageFlawKind.entries.map { it to it.label.text() }, only) { only = it }
                    ChoiceLine(stringResource(R.string.images_overview_picture), listOf<Pair<ImageType?, String>>(null to stringResource(R.string.images_overview_every_kind)) + ImageType.entries.map { it to it.label.text() }, onlyType) { onlyType = it }
                }
                if (o.problems.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // One title after another on Manage → Images, the found pictures it needs open; picking one moves on.
                    dev.raven.tv.ui.theme.Button(onClick = {
                        val steps = dev.raven.core.admin.ImageFixRun.steps(o.problems, onlyType)
                        if (steps.isNotEmpty()) { container.imageFixRun = steps; onFixRun(steps.first().itemId) }
                    }) { Text(stringResource(R.string.images_overview_fix_these)) }
                    val missing = dev.raven.core.admin.ImageFixRun.missingIds(o.problems).filter { it !in asked }
                    if (missing.isNotEmpty()) OutlinedButton(onClick = { findMissing(missing) }, enabled = !sending) { Text(stringResource(R.string.images_overview_find_missing_count, missing.size)) }
                }
                finding?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                Text(
                    when {
                        o.problemsTotal == 0 -> stringResource(R.string.images_overview_nothing_to_review)
                        o.problems.size < o.problemsTotal -> stringResource(R.string.images_overview_first_of, o.problems.size, o.problemsTotal)
                        else -> stringResource(R.string.images_overview_to_look_at_count, o.problemsTotal)
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(o.problems, key = { "p-${it.itemId}" }) { p ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ListItem(
                    selected = false,
                    onClick = { onManage(p.itemId) },
                    headlineContent = { Text(p.title.text()) },
                    supportingContent = { Text(p.line.text()) },
                    trailingContent = { Text(stringResource(R.string.images_overview_images_link), color = dev.raven.tv.ui.theme.accentText()) },
                    modifier = Modifier.weight(1f),
                )
                if (p.missing.isNotEmpty()) {
                    val done = p.itemId in asked
                    OutlinedButton(enabled = !done, onClick = {
                        scope.launch {
                            runCatching { container.server.refreshItem(p.itemId, RefreshMode.MISSING, replaceImages = false, regenerateTrickplay = false) }
                                .onSuccess { asked = asked + p.itemId }
                                .onFailure { error = context.getString(R.string.images_overview_request_failed, it.said().toString()) }
                        }
                    }) { Text(if (done) stringResource(R.string.images_overview_request_sent) else stringResource(R.string.images_overview_find_missing)) }
                }
            }
        }
        if (o.largest.isNotEmpty()) {
            item { Heading(stringResource(R.string.images_overview_biggest_files)) }
            items(o.largest, key = { "b-${it.itemId}-${it.typeName}-${it.index}" }) { b ->
                ListItem(
                    selected = false,
                    onClick = { onManage(b.itemId) },
                    headlineContent = { Text(b.title.text()) },
                    supportingContent = { Text(b.detail.text()) },
                )
            }
        }
    }
    // The list places its first line a frame or more later: asked until it takes.
    LaunchedEffect(available) { hold(first) }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
}
