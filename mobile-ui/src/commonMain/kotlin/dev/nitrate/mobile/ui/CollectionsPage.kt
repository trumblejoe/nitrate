package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.nitrate.android.viewmodel.CollectionPageState
import dev.nitrate.android.viewmodel.CollectionsViewModel
import dev.nitrate.android.viewmodel.DetailsViewModel
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.collections.CollectionChoice
import dev.nitrate.core.collections.CollectionFacts
import dev.nitrate.core.collections.CollectionPick
import dev.nitrate.core.collections.CollectionSection
import dev.nitrate.core.collections.CollectionShelf
import dev.nitrate.core.collections.CollectionSort
import dev.nitrate.core.collections.CollectionsView
import dev.nitrate.core.collections.ShelfCollection
import dev.nitrate.core.details.LookPages
import dev.nitrate.core.model.MediaItem
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.collection_page_behind
import dev.nitrate.mobile.ui.res.collection_page_behind_missing
import dev.nitrate.mobile.ui.res.collection_page_behind_seen
import dev.nitrate.mobile.ui.res.collection_page_hide_behind
import dev.nitrate.mobile.ui.res.collection_page_next_badge
import dev.nitrate.mobile.ui.res.collection_page_remove_title
import dev.nitrate.mobile.ui.res.collection_page_show_behind
import dev.nitrate.mobile.ui.res.collection_page_watched
import dev.nitrate.mobile.ui.res.collections_page_continue
import dev.nitrate.mobile.ui.res.collections_page_empty
import dev.nitrate.mobile.ui.res.collections_page_missing
import dev.nitrate.mobile.ui.res.collections_page_missing_note
import dev.nitrate.mobile.ui.res.collections_page_more
import dev.nitrate.mobile.ui.res.collections_page_options
import dev.nitrate.mobile.ui.res.collections_page_see_all
import dev.nitrate.mobile.ui.res.collections_page_sort
import dev.nitrate.mobile.ui.res.collections_page_such_as
import dev.nitrate.showviews.look.LookColours
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The page's name: the library's, or the one section it shows. */
@Composable
internal fun collectionsTitle(library: MediaItem, section: String?): String = sectionOf(section)?.label?.text() ?: library.name

private fun sectionOf(name: String?): CollectionSection? = CollectionSection.entries.firstOrNull { it.name == name }

/** The sections that are rows of posters on the front page; the rest are lines under "More collections". */
private val ROWS = listOf(CollectionSection.FRANCHISE, CollectionSection.SERIES)

/**
 * The Collections library: the collection last played large at the top with its play button, the others being
 * watched, then a row each for franchises and film series and a line for each other sort, every one with its own
 * page ([section]). Without the Companion (or with one sort only) it's all of them as posters.
 */
@Composable
internal fun CollectionsPage(actions: AppActions, library: MediaItem, section: String?, options: Boolean, onOptions: (Boolean) -> Unit) {
    val c = actions.container
    val vm = viewModel(key = "collections") { CollectionsViewModel(actions.server, c.displaySettings, c.dataCache, c.serverChanges) }
    val state by vm.state.collectAsStateWithLifecycle()
    val kept by vm.view.collectAsStateWithLifecycle()
    var resumed by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { if (resumed) vm.load(); resumed = true; onPauseOrDispose { } }
    val shelf = state.shelf
    val view = kept
    if (shelf == null || view == null) {
        if (state.error != null) ErrorMessage(state.error!!, vm::load) else RowsPlaceholder()
        return
    }
    if (options) CollectionsOptions(shelf, view, vm::set) { onOptions(false) }
    if (shelf.collections.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(ScreenPadding), Alignment.Center) { Text(stringResource(Res.string.collections_page_empty), textAlign = TextAlign.Center) }
        return
    }
    val only = sectionOf(section)
    val under = if (only == null) shelf.underWay else emptyList()
    val hero: @Composable () -> Unit = {
        val first = under.first()
        LaunchedEffect(first.id, first.status.next?.id, state.episodes) { vm.findNext(first) }
        HeroCollection(actions, first, state.next(first))
    }
    if (only != null || shelf.sections.isEmpty()) {
        val list = remember(shelf, only, view.sort) { shelf.shown(only, view.sort) }
        LazyVerticalGrid(
            GridCells.Adaptive(minSize = 108.dp), contentPadding = screenListPadding(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (under.isNotEmpty()) item(key = "hero", span = { GridItemSpan(maxLineSpan) }) { hero() }
            items(list, key = { it.id }) { StackedPoster(actions, it, Modifier.fillMaxWidth()) }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = bottomInset(24.dp)), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        if (under.isNotEmpty()) item(key = "hero") { Box(Modifier.padding(horizontal = ScreenPadding)) { hero() } }
        if (under.size > 1) item(key = "continue") { CollectionsRow(actions, stringResource(Res.string.collections_page_continue), under.drop(1), null, null) }
        shelf.sections.filter { it.first in ROWS }.forEach { (s, n) ->
            // Those above aren't said twice.
            item(key = s.name) {
                val list = remember(shelf, s, view.sort) { shelf.shown(s, view.sort).let { all -> all.filterNot { it in under }.ifEmpty { all } }.take(ROW_LENGTH) }
                CollectionsRow(actions, s.label.text(), list, n) { actions.nav.navigate(LibraryRoute(library.id, s.name)) }
            }
        }
        val more = shelf.sections.filter { it.first !in ROWS }
        if (more.isNotEmpty()) item(key = "more") {
            Column(Modifier.padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.collections_page_more), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
                more.forEach { (s, n) ->
                    val first = shelf.shown(s, view.sort).first()
                    Row(
                        Modifier.fillMaxWidth().pressable({ actions.nav.navigate(LibraryRoute(library.id, s.name)) }).padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        AsyncImage(actions.server.posterOf(first), null, contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp, 60.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                        Column(Modifier.weight(1f)) {
                            Text(s.label.text(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(pluralStringResource(Res.plurals.collections_page_such_as, n, n, first.item.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** How many of a section its row shows; the rest are behind See all. */
private const val ROW_LENGTH = 20

private fun MediaServer.posterOf(c: ShelfCollection): String? = cardImage(LookPages.listPoster(c.item, c.titles, c.status.next), CardShape.POSTER)

@Composable
private fun CollectionsRow(actions: AppActions, title: String, list: List<ShelfCollection>, count: Int?, onAll: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (onAll != null && count != null) Text(
                stringResource(Res.string.collections_page_see_all, count), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.pressable(onAll).padding(vertical = 8.dp),
            )
        }
        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.id }) { StackedPoster(actions, it, Modifier.width(112.dp)) }
        }
    }
}

/** A collection as a poster with others behind it, its name and "10 of 14" (or "9 titles") under it. */
@Composable
private fun StackedPoster(actions: AppActions, c: ShelfCollection, modifier: Modifier) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val image = remember(c) { actions.server.posterOf(c) }
    Column(modifier.pressable({ actions.open(c.item) }).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(0.78f).height(4.dp).background(quiet.copy(alpha = 0.3f), RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
        Box(Modifier.fillMaxWidth(0.9f).height(4.dp).background(quiet.copy(alpha = 0.55f), RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (c.underWay && LocalDisplayPrefs.current.progress != dev.nitrate.core.pages.ProgressStyle.NONE) CollectionBar(c.status.share, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp))
        }
        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(c.item.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            c.short?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = quiet, maxLines = 1) }
        }
    }
}

@Composable
private fun CollectionBar(share: Float, modifier: Modifier) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(LookColours.Progress))
    }
}

/** The collection last played, over its artwork: how far through, and the one bright button carrying on in it. A tap elsewhere opens it. */
@Composable
private fun HeroCollection(actions: AppActions, c: ShelfCollection, next: MediaItem?) {
    val server = actions.server
    val art = remember(c) { LookPages.listArt(c.item, c.titles, c.status.next) { server.backdropUrl(it) != null } }
    AlwaysDark {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(LookColours.ButtonGlass).pressable({ actions.open(c.item) }), contentAlignment = Alignment.BottomStart) {
            AsyncImage(server.backdropUrl(art), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            // Dark only where the words are.
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 0.85f to Color.Black.copy(alpha = 0.85f))))
            Column(Modifier.fillMaxWidth().heightIn(min = 320.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
                Text(c.item.name, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(c.facts?.text(), c.status.line.text()).joinToString("  ·  "), style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                CollectionBar(c.status.share, Modifier.fillMaxWidth())
                if (next != null) Box(Modifier.padding(top = 6.dp)) { LookPlayButton(CollectionFacts.next(next).text(), null, null) { actions.play(next, false) } }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun CollectionsOptions(shelf: CollectionShelf, view: CollectionsView, set: ((CollectionsView) -> CollectionsView) -> Unit, onDismiss: () -> Unit) {
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.collections_page_options), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            // Without the Companion only their names are known.
            if (shelf.detailed) {
                SettingLines { ChoiceLine(stringResource(Res.string.collections_page_sort), CollectionSort.entries.map { it to it.label.text() }, view.sort) { s -> set { it.copy(sort = s) } } }
                Row(
                    Modifier.fillMaxWidth().toggleable(view.showMissing, role = Role.Switch) { on -> set { it.copy(showMissing = on) } }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.collections_page_missing), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(Res.string.collections_page_missing_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = view.showMissing, onCheckedChange = null)
                }
            } else SettingLines { ChoiceLine(stringResource(Res.string.collections_page_sort), listOf(CollectionSort.NAME to CollectionSort.NAME.label.text()), CollectionSort.NAME) { } }
        }
    }
}

/** A collection's titles on its page: what there is to choose, those behind the user folded into one line, then each. */
internal fun LazyListScope.collectionTitles(
    actions: AppActions, collection: MediaItem, page: CollectionPageState, titles: List<MediaItem>, easy: Boolean, editing: Boolean, unfolded: Boolean, onUnfold: (Boolean) -> Unit, vm: DetailsViewModel,
) {
    if (page.choices.isNotEmpty() && !easy) item(key = "choices") { CollectionChoicesBar(page.choices, page.pick) }
    val behind = if (editing) 0 else page.view.behind.coerceAtMost(titles.size)
    if (behind > 0) item(key = "behind") {
        val run = titles.take(behind)
        val years = run.mapNotNull { it.productionYear }
        val missing = run.count { it.isMissing }
        Row(
            Modifier.fillMaxWidth().pressable({ onUnfold(!unfolded) }).padding(horizontal = ScreenPadding, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                if (years.isNotEmpty()) Text(stringResource(Res.string.collection_page_behind, "${years.min()}", "${years.max()}"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(
                        stringResource(Res.string.collection_page_behind_seen, run.size - missing),
                        missing.takeIf { it > 0 }?.let { stringResource(Res.string.collection_page_behind_missing, it) },
                    ).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                if (unfolded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                stringResource(if (unfolded) Res.string.collection_page_hide_behind else Res.string.collection_page_show_behind), tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val nextId = page.view.status.next?.id?.takeIf { page.view.canContinue }
    items(if (unfolded) titles else titles.drop(behind), key = { it.id }) { CollectionTitle(actions, collection, it, editing, it.id == nextId, vm) }
}

/** The order as two or three side by side; everything else as a pill opening its choices (the missing titles' turns them on and off). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun CollectionChoicesBar(choices: List<CollectionChoice>, onPick: (CollectionPick) -> Unit) {
    var open by remember { mutableStateOf<Int?>(null) }
    val ink = MaterialTheme.colorScheme.onSurface
    val order = choices.firstOrNull { it.options.first().pick is CollectionPick.Order && it.options.size <= 3 }
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (order != null) Row(
            Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).clip(RoundedCornerShape(26.dp)).background(ink.copy(alpha = 0.08f)).padding(4.dp).selectableGroup(),
        ) {
            order.options.forEach { o ->
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(22.dp)).background(if (o.chosen) ink.copy(alpha = 0.18f) else Color.Transparent)
                        .selectable(o.chosen, role = Role.RadioButton) { onPick(o.pick) },
                    Alignment.Center,
                ) { Text(o.words.text(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = if (o.chosen) ink else ink.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        val rest = choices.filter { it !== order }
        if (rest.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rest.forEach { c ->
                val at = choices.indexOf(c)
                Row(
                    Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(ink.copy(alpha = 0.08f)).pressable({ c.switch?.let { onPick(it.pick) } ?: run { open = at } }).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(c.label.text(), style = MaterialTheme.typography.labelLarge, color = ink.copy(alpha = 0.7f))
                    Text(c.chosen.words.text(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = ink)
                }
            }
        }
    }
    open?.let { choices.getOrNull(it) }?.let { c ->
        NitrateSheet(onDismissRequest = { open = null }) {
            Column(Modifier.fillMaxWidth().fadingScroll().padding(start = 20.dp, end = 20.dp, bottom = 24.dp).selectableGroup()) {
                Text(c.label.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                c.options.forEach { o -> OptionLine(o.words.text(), o.chosen) { onPick(o.pick); open = null } }
            }
        }
    }
}

/** One of a collection's titles: its poster, name, year and what it is, then checked, Next or (dimmed, with a dashed edge) not in the library. Edit: remove it. */
@Composable
private fun CollectionTitle(actions: AppActions, collection: MediaItem, item: MediaItem, editing: Boolean, isNext: Boolean, vm: DetailsViewModel) {
    val prefs = LocalDisplayPrefs.current
    Row(
        Modifier.fillMaxWidth().then(if (editing || item.isMissing) Modifier else Modifier.pressable({ actions.open(item, "collection-${collection.id}-${item.id}") }))
            .padding(horizontal = ScreenPadding, vertical = 8.dp).then(if (item.isMissing) Modifier.alpha(0.65f) else Modifier),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(52.dp, 76.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant).then(if (item.isMissing) Modifier.dashedEdge() else Modifier)) {
            if (!item.isMissing) AsyncImage(actions.server.cardImage(item, CardShape.POSTER, 260), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(CollectionFacts.under(item).text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val share = ((item.user.playedPercentage ?: 0.0) / 100).toFloat()
            if (!item.user.played && share > 0f && prefs.progress != dev.nitrate.core.pages.ProgressStyle.NONE) CollectionBar(share, Modifier.padding(top = 4.dp).width(150.dp))
        }
        when {
            editing && !item.isMissing -> IconButton(onClick = { vm.removeFromCollection(item) }) { Icon(Icons.Default.Close, stringResource(Res.string.collection_page_remove_title, item.spokenTitle)) }
            isNext -> Text(
                stringResource(Res.string.collection_page_next_badge), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.Black,
                modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Color.White).padding(horizontal = 9.dp, vertical = 2.dp),
            )
            item.user.played && prefs.watchedMarks -> Icon(Icons.Default.Check, stringResource(Res.string.collection_page_watched), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun Modifier.dashedEdge() = drawWithContent {
    drawContent()
    drawRoundRect(Color.White.copy(alpha = 0.7f), cornerRadius = CornerRadius(8.dp.toPx()), style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
}
