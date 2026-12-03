package dev.nitrate.mobile.ui

import dev.nitrate.core.pages.cardPicture
import coil3.PlatformContext
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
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
 * Fetches pictures before they're on screen (into the disk cache, not memory) so a card's picture
 * is ready when it scrolls in. Each address is asked for once per app run.
 */
object ImagePrefetch {
    // Addresses already asked for (the oldest forgotten past 4,000); only touched on the UI thread.
    private val asked = LinkedHashSet<String>()

    fun enqueue(context: PlatformContext, urls: List<String?>) {
        val fresh = urls.filterNotNull().filter { asked.add(it) }
        while (asked.size > 4000) asked.remove(asked.first())
        if (fresh.isEmpty()) return
        val loader = SingletonImageLoader.get(context)
        // What matters is the download into the disk cache; decoding a tiny copy keeps the CPU free.
        fresh.forEach { url ->
            loader.enqueue(ImageRequest.Builder(context).data(url).memoryCachePolicy(CachePolicy.DISABLED).size(64, 64).build())
        }
    }
}

/** The widest picture for an item: backdrop, then thumb, then its poster (the art rows). */
fun MediaServer.wideArtwork(item: MediaItem): String? =
    backdropUrl(item, 1280) ?: imageUrl(item, ImageKind.THUMB, 720) ?: imageUrl(item, maxHeight = 720)

/** The picture a row card in [display] shows: the same address the card asks for, so it's ready. */
fun MediaServer.rowCardImage(item: MediaItem, display: RowDisplay, portrait: Boolean = true): String? = display.normalized().let { d ->
    when {
        d.cardsHidden -> fullShowcaseImage(item, portrait)
        d.style == RowStyle.POSTER -> cardImage(item, CardShape.POSTER)
        d.style == RowStyle.WIDE -> cardImage(item, CardShape.WIDE)
        else -> wideArtwork(item)
    }
}

/** Within a row: the next [ahead] cards past the last one on screen. */
@Composable
fun PrefetchAlongRow(state: LazyListState, items: List<MediaItem>, ahead: Int = 6, urls: (MediaItem) -> List<String?>) {
    val context = coil3.compose.LocalPlatformContext.current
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

/** Down the page: the first [perRow] cards of the [rowsAhead] rows below the last one on screen. */
@Composable
fun PrefetchRows(
    state: LazyListState,
    rows: List<MediaRow>,
    overrides: Map<String, RowDisplay>,
    server: MediaServer,
    rowsAhead: Int = 3,
    perRow: Int = 8,
) {
    val context = coil3.compose.LocalPlatformContext.current
    val window = dev.nitrate.mobile.platform.windowSizeDp()
    val portrait = window.height >= window.width
    val prefs = LocalDisplayPrefs.current
    LaunchedEffect(state, rows, overrides, portrait) {
        val keys = rows.map { it.key }
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull { it.key in keys }?.key }
            .distinctUntilChanged()
            .collect { lastKey ->
                val last = keys.indexOf(lastKey)
                rows.drop(last + 1).take(rowsAhead).forEach { row ->
                    val display = overrides[row.key] ?: row.defaultDisplay
                    ImagePrefetch.enqueue(context, row.items.take(perRow).map { server.rowCardImage(prefs.cardPicture(it), display, portrait) })
                }
            }
    }
}

/**
 * The background of a cards-hidden Artwork row's page, filling the screen: upright, the poster (an episode
 * uses its show's backdrop, so an unwatched still never shows); sideways, the 1920px backdrop.
 */
fun MediaServer.fullShowcaseImage(item: MediaItem, portrait: Boolean): String? =
    if (portrait && !item.isEpisode) imageUrl(item, ImageKind.PRIMARY, 1920) ?: backdropUrl(item, 1920)
    else backdropUrl(item, 1920) ?: imageUrl(item, ImageKind.THUMB, 1080) ?: imageUrl(item, maxHeight = 1920)
