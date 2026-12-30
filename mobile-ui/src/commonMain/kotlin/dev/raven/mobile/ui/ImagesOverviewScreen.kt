package dev.raven.mobile.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.raven.android.words.said
import dev.raven.android.words.text
import dev.raven.core.admin.ImageFlawKind
import dev.raven.core.admin.ImageGuide
import dev.raven.core.admin.ImageOverview
import dev.raven.core.admin.ImageOverviewAsk
import dev.raven.core.admin.ImageType
import dev.raven.core.admin.RefreshMode
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.MediaItem
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.images_overview_all_libraries
import dev.raven.mobile.ui.res.images_overview_anything
import dev.raven.mobile.ui.res.images_overview_biggest_files
import dev.raven.mobile.ui.res.images_overview_by_image_type
import dev.raven.mobile.ui.res.images_overview_by_title_type
import dev.raven.mobile.ui.res.images_overview_companion_needed
import dev.raven.mobile.ui.res.images_overview_count_to_review
import dev.raven.mobile.ui.res.images_overview_every_kind
import dev.raven.mobile.ui.res.images_overview_find_missing
import dev.raven.mobile.ui.res.images_overview_find_missing_count
import dev.raven.mobile.ui.res.images_overview_first_of
import dev.raven.mobile.ui.res.images_overview_fix_these
import dev.raven.mobile.ui.res.images_overview_images
import dev.raven.mobile.ui.res.images_overview_library
import dev.raven.mobile.ui.res.images_overview_nothing_to_review
import dev.raven.mobile.ui.res.images_overview_picture
import dev.raven.mobile.ui.res.images_overview_problem
import dev.raven.mobile.ui.res.images_overview_read_again
import dev.raven.mobile.ui.res.images_overview_read_failed
import dev.raven.mobile.ui.res.images_overview_reading
import dev.raven.mobile.ui.res.images_overview_request_failed
import dev.raven.mobile.ui.res.images_overview_request_sent
import dev.raven.mobile.ui.res.images_overview_sending
import dev.raven.mobile.ui.res.images_overview_sent
import dev.raven.mobile.ui.res.images_overview_summary
import dev.raven.mobile.ui.res.images_overview_summary_opaque
import dev.raven.mobile.ui.res.images_overview_title
import dev.raven.mobile.ui.res.images_overview_to_review
import dev.raven.mobile.ui.res.images_sources_checking
import dev.raven.mobile.ui.res.images_sources_logos
import dev.raven.mobile.ui.res.images_sources_logos_first
import dev.raven.mobile.ui.res.images_sources_logos_note
import dev.raven.mobile.ui.res.images_sources_no_fanart
import dev.raven.mobile.ui.res.images_sources_replace
import dev.raven.mobile.ui.res.images_sources_show_all
import dev.raven.mobile.ui.res.images_sources_title
import dev.raven.mobile.ui.res.images_sources_use_full
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** The libraries the overview offers: those holding films, shows or other videos. */
internal val IMAGE_LIBRARIES = setOf(CollectionKind.MOVIES, CollectionKind.TV_SHOWS, CollectionKind.MIXED, CollectionKind.HOME_VIDEOS, CollectionKind.MUSIC_VIDEOS, CollectionKind.BOX_SETS)

/**
 * Settings → Tools → Library images overview (admins, Companion feature `imagesurvey`): every
 * film, show, season, episode and collection's images, how much space they take, and which are
 * missing, small, the wrong shape or gone, by the size guide (core `admin/ImageGuide`).
 */
@Composable
fun ImagesOverviewScreen(actions: AppActions) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    val companion by container.companion.collectAsState()
    val available = companion?.features?.contains(ImageGuide.FEATURE) == true
    val libraries by produceState(emptyList<MediaItem>()) {
        value = runCatching { actions.server.views() }.getOrDefault(emptyList()).filter { it.collection in IMAGE_LIBRARIES }
    }
    val kept = container.lastImageOverview
    var libraryId by rememberSaveable { mutableStateOf(kept?.first?.libraryId) }
    var only by rememberSaveable { mutableStateOf(kept?.first?.only) }
    var onlyType by rememberSaveable { mutableStateOf(kept?.first?.onlyType) }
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
                finding = getString(Res.string.images_overview_sending, n + 1, ids.size)
                runCatching { actions.server.refreshItem(id, RefreshMode.MISSING, replaceImages = false, regenerateTrickplay = false) }.onSuccess { asked = asked + id }
            }
            sending = false
            finding = getString(Res.string.images_overview_sent, ids.size)
        }
    }
    fun load() {
        val ask = ImageOverviewAsk(libraryId, only, onlyType)
        reading = true
        error = null
        scope.launch {
            runCatching { container.imageOverview(ask) }
                .onSuccess { overview = it }
                .onFailure { error = getString(Res.string.images_overview_read_failed, (it.said() ?: it::class.simpleName).toString()) }
            reading = false
        }
    }
    LaunchedEffect(available, libraryId, only, onlyType) {
        if (available && container.lastImageOverview?.first != ImageOverviewAsk(libraryId, only, onlyType)) load()
    }

    // The server's image providers, and logos saved shrunken: looked at beside the overview, never waited for.
    val sources = remember { dev.raven.android.admin.ImageSourcesModel(actions.server) }
    val hasSources = companion?.features?.contains(dev.raven.core.admin.ImageProvidersCheck.FEATURE) == true
    var allLogos by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(hasSources) { if (hasSources) sources.look() }
    LaunchedEffect(hasSources, libraryId) { if (hasSources) sources.readLogos(libraryId) }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.images_overview_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (!available) {
                    Text(
                        stringResource(Res.string.images_overview_companion_needed),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    return@Column
                }
                ChoiceLine(stringResource(Res.string.images_overview_library), listOf<Pair<String?, String>>(null to stringResource(Res.string.images_overview_all_libraries)) + libraries.map { it.id to it.name }, libraryId) { libraryId = it }
                if (reading) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.padding(4.dp))
                    Text(stringResource(Res.string.images_overview_reading), style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        if (hasSources) {
            item(key = "sources") { Sources(sources) { kind -> scope.launch { sources.useFullSize(kind) } } }
            if (sources.logos.isNotEmpty() || sources.status != null) {
                item(key = "logos") {
                    Heading(stringResource(Res.string.images_sources_logos))
                    Column(Modifier.padding(horizontal = ScreenPadding, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (sources.logos.isNotEmpty()) {
                            Text(stringResource(Res.string.images_sources_logos_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (sources.check?.logosShrunk == true) Text(stringResource(Res.string.images_sources_logos_first), style = MaterialTheme.typography.bodySmall, color = Amber)
                            OutlinedButton(onClick = { scope.launch { sources.replaceLogos() } }, enabled = sources.canReplace) { Text(stringResource(Res.string.images_sources_replace, sources.logos.size)) }
                        }
                        sources.status?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = accentColor()) }
                    }
                }
                items(if (allLogos) sources.logos else sources.logos.take(LOGOS_SHOWN), key = { "l-${it.itemId}" }) { logo ->
                    Column(Modifier.pressable({ actions.nav.navigate(ManageItemRoute(logo.itemId, images = true)) }).padding(horizontal = ScreenPadding, vertical = 6.dp)) {
                        Text(logo.name, style = MaterialTheme.typography.titleSmall)
                        Text(logo.size.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!allLogos && sources.logos.size > LOGOS_SHOWN) item(key = "logos-all") {
                    TextButton(onClick = { allLogos = true }, modifier = Modifier.padding(horizontal = ScreenPadding)) { Text(stringResource(Res.string.images_sources_show_all, sources.logos.size)) }
                }
            }
        }
        val o = overview?.takeIf { available } ?: return@LazyColumn
        item { Summary(o) { load() } }
        item { Heading(stringResource(Res.string.images_overview_by_image_type)) }
        items(o.types, key = { "t-${it.typeName}" }) { t ->
            Line(t.label.text(), t.detail.text(), warn = t.small + t.misshapen + t.gone + t.opaque > 0)
        }
        item { Heading(stringResource(Res.string.images_overview_by_title_type)) }
        items(o.kinds, key = { "k-${it.kindName}" }) { k ->
            Line(k.label.text(), listOfNotNull(k.detail.text(), k.missingLine?.text()).joinToString("\n"), warn = k.missingLine != null)
        }
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.images_overview_to_review), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                SettingLines {
                    ChoiceLine(stringResource(Res.string.images_overview_problem), listOf<Pair<ImageFlawKind?, String>>(null to stringResource(Res.string.images_overview_anything)) + ImageFlawKind.entries.map { it to it.label.text() }, only) { only = it }
                    ChoiceLine(stringResource(Res.string.images_overview_picture), listOf<Pair<ImageType?, String>>(null to stringResource(Res.string.images_overview_every_kind)) + ImageType.entries.map { it to it.label.text() }, onlyType) { onlyType = it }
                }
                if (o.problems.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // One title after another on Manage → Images, the found pictures it needs open; picking one moves on.
                    androidx.compose.material3.Button(onClick = {
                        val steps = dev.raven.core.admin.ImageFixRun.steps(o.problems, onlyType)
                        if (steps.isNotEmpty()) {
                            container.imageFixRun = steps
                            actions.nav.navigate(ManageItemRoute(steps.first().itemId, images = true, run = true))
                        }
                    }) { Text(stringResource(Res.string.images_overview_fix_these)) }
                    val missing = dev.raven.core.admin.ImageFixRun.missingIds(o.problems).filter { it !in asked }
                    if (missing.isNotEmpty()) OutlinedButton(onClick = { findMissing(missing) }, enabled = !sending) { Text(stringResource(Res.string.images_overview_find_missing_count, missing.size)) }
                }
                finding?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accentColor()) }
                Text(
                    when {
                        o.problemsTotal == 0 -> stringResource(Res.string.images_overview_nothing_to_review)
                        o.problems.size < o.problemsTotal -> stringResource(Res.string.images_overview_first_of, o.problems.size, o.problemsTotal)
                        else -> stringResource(Res.string.images_overview_count_to_review, o.problemsTotal)
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(o.problems, key = { "p-${it.itemId}" }) { p ->
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp)) {
                Text(p.title.text(), style = MaterialTheme.typography.titleSmall)
                Text(p.line.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { actions.nav.navigate(ManageItemRoute(p.itemId, images = true)) }) { Text(stringResource(Res.string.images_overview_images)) }
                    if (p.missing.isNotEmpty()) {
                        val done = p.itemId in asked
                        TextButton(enabled = !done, onClick = {
                            scope.launch {
                                runCatching { actions.server.refreshItem(p.itemId, RefreshMode.MISSING, replaceImages = false, regenerateTrickplay = false) }
                                    .onSuccess { asked = asked + p.itemId }
                                    .onFailure { error = getString(Res.string.images_overview_request_failed, it.said().toString()) }
                            }
                        }) { Text(if (done) stringResource(Res.string.images_overview_request_sent) else stringResource(Res.string.images_overview_find_missing)) }
                    }
                }
            }
        }
        if (o.largest.isNotEmpty()) {
            item { Heading(stringResource(Res.string.images_overview_biggest_files)) }
            items(o.largest, key = { "b-${it.itemId}-${it.typeName}-${it.index}" }) { b ->
                Column(Modifier.pressable({ actions.nav.navigate(ManageItemRoute(b.itemId, images = true)) }).padding(horizontal = ScreenPadding, vertical = 6.dp)) {
                    Text(b.title.text(), style = MaterialTheme.typography.titleSmall)
                    Text(b.detail.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private val Amber = Color(0xFFFFC266)

/** How many reduced logos are listed before "Show all". */
private const val LOGOS_SHOWN = 5

/** Who answers, what's wrong, and each kind TMDb's plugin shrinks with the way to put it right. */
@Composable
private fun Sources(sources: dev.raven.android.admin.ImageSourcesModel, onFullSize: (dev.raven.core.admin.ShrunkKind) -> Unit) {
    Heading(stringResource(Res.string.images_sources_title))
    Column(Modifier.padding(horizontal = ScreenPadding, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val c = sources.check
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        if (c == null && sources.busy) Text(stringResource(Res.string.images_sources_checking), style = MaterialTheme.typography.bodySmall, color = quiet)
        sources.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        c?.answering?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium) }
        c?.providers?.forEach { p -> p.line?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = if (p.warns) Amber else quiet) } }
        if (c?.fanartMissing == true) Text(stringResource(Res.string.images_sources_no_fanart), style = MaterialTheme.typography.bodySmall, color = quiet)
        sources.restored.forEach { Text(it.restoredLine.text(), style = MaterialTheme.typography.bodyMedium) }
        c?.shrunk?.forEach { kind ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(kind.line.text(), style = MaterialTheme.typography.bodyMedium, color = Amber, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { onFullSize(kind) }, enabled = !sources.busy) { Text(stringResource(Res.string.images_sources_use_full)) }
            }
        }
    }
}

@Composable
private fun Summary(o: ImageOverview, onReadAgain: () -> Unit) {
    Column(Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(dev.raven.core.admin.bytesLabel(o.bytes).text(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(o.summary.text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (o.opaque > 0) stringResource(Res.string.images_overview_summary_opaque, o.complete, o.items, o.missing, o.small, o.misshapen, o.gone, o.opaque) else stringResource(Res.string.images_overview_summary, o.complete, o.items, o.missing, o.small, o.misshapen, o.gone),
            style = MaterialTheme.typography.bodySmall, color = accentColor(),
        )
        OutlinedButton(onClick = onReadAgain) { Text(stringResource(Res.string.images_overview_read_again)) }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = ScreenPadding, top = 14.dp, bottom = 4.dp))
}

@Composable
private fun Line(title: String, detail: String, warn: Boolean) {
    Column(Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = if (warn) Color(0xFFFFC266) else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
