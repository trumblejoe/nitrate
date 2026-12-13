package dev.nitrate.tv.ui.rows

import android.content.Context
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.core.rows.RowStyle
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Fetches pictures before they're on screen so a card's picture is ready when it scrolls in: into
 * the disk cache, or for what's about to slide in ([ready]) decoded into memory too, so the card
 * draws its picture at once instead of empty while the picture is read and decoded (on a Fire TV
 * Stick that showed as the row arriving dark). Each address is asked for once per app run in
 * each way.
 */
object ImagePrefetch {
    private val asked = object : LinkedHashMap<String, Unit>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > 4000
    }
    private val decoded = object : LinkedHashMap<String, Unit>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > 200
    }

    fun enqueue(context: Context, urls: List<String?>, ready: Boolean = false) {
        val seen = if (ready) decoded else asked
        val fresh = synchronized(seen) { urls.filterNotNull().filter { seen.put(it, Unit) == null } }
        if (fresh.isEmpty()) return
        // Decoded into memory goes through the disk cache too: no need to download it again.
        if (ready) synchronized(asked) { fresh.forEach { asked[it] = Unit } }
        val loader = SingletonImageLoader.get(context)
        fresh.forEach { url ->
            loader.enqueue(
                // Ready: the server already sized the picture for its card (the address asks for it),
                // so it's decoded whole and the card finds it in memory. Else what matters is the
                // download into the disk cache; decoding a tiny copy keeps the CPU free.
                if (ready) ImageRequest.Builder(context).data(url).build()
                else ImageRequest.Builder(context).data(url).memoryCachePolicy(CachePolicy.DISABLED).size(64, 64).build(),
            )
        }
    }
}

/** The picture a row card shows for [item] in [display]: the same address the card asks for. */
internal fun MediaServer.rowCardImages(item: MediaItem, display: RowDisplay): List<String?> = display.normalized().let { d ->
    when {
        // Cards hidden: the picture behind the page, and the logo a Minimal caption shows.
        d.cardsHidden -> listOf(backdropUrls(item).firstOrNull() ?: backdropUrl(item), logoUrl(item))
        d.style == RowStyle.POSTER -> listOf(imageUrl(item, ImageKind.PRIMARY, d.size.posterHeightDp * 2))
        d.style == RowStyle.WIDE -> listOf(wideImage(this, item))
        else -> listOf(artwork(item))
    }
}

/** Within a row: the next [ahead] cards past the last one on screen. */
@Composable
fun <T> PrefetchAlongRow(state: LazyListState, items: List<T>, ahead: Int = 6, urls: (T) -> List<String?>) {
    val context = LocalContext.current
    val urlsFor by rememberUpdatedState(urls)
    LaunchedEffect(state, items) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last ->
                val from = (last + 1).coerceAtMost(items.size)
                ImagePrefetch.enqueue(context, items.subList(from, (from + ahead).coerceAtMost(items.size)).flatMap(urlsFor))
            }
    }
}

/**
 * Down the page: the first [perRow] cards of the [rowsAhead] rows below the last one on screen,
 * and the full-screen backdrop of each one's first title (what focus lands on moving down).
 */
@Composable
fun PrefetchRows(
    state: LazyListState,
    rows: List<MediaRow>,
    overrides: Map<String, RowDisplay>,
    server: MediaServer,
    rowsAhead: Int = 3,
    perRow: Int = 8,
) {
    val context = LocalContext.current
    LaunchedEffect(state, rows, overrides) {
        val keys = rows.map { it.key }
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull { it.key in keys }?.key }
            .distinctUntilChanged()
            .collect { lastKey ->
                val last = keys.indexOf(lastKey)
                rows.drop(last + 1).take(rowsAhead).forEachIndexed { i, row ->
                    val display = overrides[row.key] ?: row.defaultDisplay
                    // The next row is the one that slides in: its first cards decoded, ready to draw.
                    ImagePrefetch.enqueue(context, row.items.take(perRow).flatMap { server.rowCardImages(it, display) }, ready = i == 0)
                    row.items.firstOrNull()?.let { ImagePrefetch.enqueue(context, listOf(server.backdropUrl(it))) }
                }
            }
    }
}
