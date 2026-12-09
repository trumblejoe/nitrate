package dev.nitrate.tv.ui.comics

import dev.nitrate.android.words.text
import dev.nitrate.android.words.said
import dev.nitrate.android.words.saidText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.Card
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.AppContainer
import dev.nitrate.core.catalogs.CatalogBook
import dev.nitrate.core.catalogs.CatalogItem
import dev.nitrate.core.catalogs.CatalogKind
import dev.nitrate.core.catalogs.CatalogPage
import dev.nitrate.core.catalogs.ComicCatalog
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.lists.TvDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

private val PagePadding = 48.dp

/**
 * The comic catalogs (OPDS, CLU) the server's admin set up in the Nitrate Companion plugin. The
 * server signs in to them and keeps where each person is in a book.
 */
@Composable
fun CatalogsScreen(container: AppContainer, onOpen: (String) -> Unit) {
    val catalogs by produceState<Result<List<ComicCatalog>>?>(null) { value = runCatching { container.catalogs.catalogs() } }
    val first = remember { FocusRequester() }
    val list = catalogs?.getOrNull().orEmpty()
    LaunchedEffect(catalogs) { if (catalogs != null) { delay(80); runCatching { first.requestFocus() } } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(PagePadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.catalogs_title), style = MaterialTheme.typography.headlineMedium)
                when {
                    catalogs == null -> stringResource(R.string.catalogs_loading)
                    catalogs?.isFailure == true -> stringResource(R.string.catalogs_server_failed, catalogs?.exceptionOrNull()?.saidText().toString())
                    list.isEmpty() -> ComicCatalog.NONE_SET_UP.text()
                    else -> null
                }?.let { note -> Text(
                    note,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(900.dp),
                ) }
            }
        }
        items(list, key = { it.id }) { c ->
            Card(onClick = { onOpen(c.id) }, modifier = Modifier.width(720.dp).let { if (c == list.first()) it.focusRequester(first) else it }) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleLarge)
                    Text(c.kind.label.text(), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** One page of a catalog: sections across the top, books as covers, search where the catalog has it, more as you go down. */
@Composable
fun CatalogFeedScreen(container: AppContainer, catalogId: String, target: String?, onOpen: (String) -> Unit, onRead: (CatalogBook) -> Unit) {
    val catalog by produceState<ComicCatalog?>(null, catalogId) { value = container.catalogs.catalog(catalogId) }
    val c = catalog ?: return
    val client = remember(c) { container.catalogs.client(c) }
    var page by remember(c, target) { mutableStateOf<CatalogPage?>(null) }
    var error by remember(c, target) { mutableStateOf<String?>(null) }
    val items = remember(c, target) { mutableStateListOf<CatalogItem>() }
    var next by remember(c, target) { mutableStateOf<String?>(null) }
    var loadingMore by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    val noResponse = stringResource(R.string.catalogs_feed_failed)

    suspend fun show(load: suspend () -> CatalogPage?) {
        error = null
        runCatching { load() }
            .onSuccess { p -> if (p != null) { page = p; items.clear(); items += p.items; next = p.next } }
            .onFailure { error = it.said() ?: noResponse }
    }
    LaunchedEffect(c, target) {
        show { if (target == null) client.root() else client.open(target) }
        delay(80)
        runCatching { first.requestFocus() }
    }

    val grid = rememberLazyGridState()
    val nearEnd by remember { derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= grid.layoutInfo.totalItemsCount - 8 } }
    LaunchedEffect(nearEnd, next) {
        val n = next
        if (nearEnd && n != null && !loadingMore) {
            loadingMore = true
            runCatching { client.open(n) }.onSuccess { p -> items += p.items; next = p.next }
            loadingMore = false
        }
    }
    val sections = items.filter { !it.isBook }
    val books = items.filter { it.isBook }

    LazyVerticalGrid(
        GridCells.Adaptive(170.dp), Modifier.fillMaxSize(), grid, PaddingValues(PagePadding),
        horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                var qr by remember { mutableStateOf(false) }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(page?.title?.text() ?: c.name, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // Tagging, converting and the rest of managing a library happen in CLU itself: on a phone or computer.
                    if (c.kind == CatalogKind.CLU && target == null) OutlinedButton(onClick = { qr = true }) { Text(stringResource(R.string.catalogs_open_clu_on_phone)) }
                }
                if (qr) TvDialog({ qr = false }) {
                    Text(stringResource(R.string.catalogs_open_clu), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.catalogs_scan_with_phone), style = MaterialTheme.typography.bodyMedium)
                    dev.nitrate.tv.ui.components.QrCode(c.url)
                    Text(c.url, style = MaterialTheme.typography.bodySmall)
                    val close = remember { FocusRequester() }
                    Button(onClick = { qr = false }, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.catalogs_done)) }
                    LaunchedEffect(Unit) { delay(80); runCatching { close.requestFocus() } }
                }
                if (page?.searchable == true) TvTextField(
                    query, { query = it }, stringResource(R.string.catalogs_search, c.name), Modifier.width(640.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) scope.launch { show { client.search(query.trim()) } } }),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (page == null && error == null) Text(stringResource(R.string.catalogs_loading))
                if (page != null && items.isEmpty()) Text(stringResource(R.string.catalogs_no_items))
            }
        }
        items(sections, key = { "s" + it.id }, span = { GridItemSpan(2) }) { s ->
            val i = sections.indexOf(s)
            Card(
                onClick = { s.target?.let(onOpen) },
                modifier = Modifier.height(96.dp).let { if (i == 0) it.focusRequester(first) else it },
            ) {
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.Center) {
                    Text(s.title.text(), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    s.subtitle?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        items(books, key = { "b" + it.id }) { b ->
            val i = books.indexOf(b)
            Column {
                Card(
                    onClick = { b.book?.let(onRead) },
                    modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).let { if (i == 0 && sections.isEmpty()) it.focusRequester(first) else it },
                ) { CatalogCover(container, c, b.cover) }
                Text(b.title.text(), style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

/** A catalog's picture, fetched through the server. */
@Composable
private fun CatalogCover(container: AppContainer, catalog: ComicCatalog, url: String?) {
    val path by produceState<String?>(null, catalog, url) { value = url?.let { container.catalogs.image(catalog, it, container.platform.cacheDir) } }
    Box(Modifier.fillMaxSize().background(androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant)) {
        path?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}
