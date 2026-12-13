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
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.core.rows.RowStyle
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Fetches pictures into the disk cache before they're on screen, so a card further along a row
 * doesn't wait on the network. Down the page needs none of this: the page builds the rows just
 * past the screen ahead, cards and pictures included (`PageCacheWindow` in RowsPage).
 * Each address is asked for once per app run.
 */
object ImagePrefetch {
    private val asked = object : LinkedHashMap<String, Unit>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > 4000
    }

    fun enqueue(context: Context, urls: List<String?>) {
        val fresh = synchronized(asked) { urls.filterNotNull().filter { asked.put(it, Unit) == null } }
        if (fresh.isEmpty()) return
        val loader = SingletonImageLoader.get(context)
        fresh.forEach { url ->
            // What matters is the download into the disk cache; decoding a tiny copy keeps the CPU free.
            loader.enqueue(ImageRequest.Builder(context).data(url).memoryCachePolicy(CachePolicy.DISABLED).size(64, 64).build())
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
