package dev.raven.android

import dev.raven.core.model.ItemKind
import dev.raven.core.pages.ItemQuery
import dev.raven.core.pages.PageComposer
import dev.raven.core.pages.PageKeys
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.words.Words
import kotlinx.coroutines.flow.first

/** Home's rows as they were last loaded, for pictures of it where the page isn't there to ask; else [sampleRows]. Nothing of Home's is loaded again. */
suspend fun AppContainer.homeRows(): List<MediaRow> {
    val user = server.userId ?: return emptyList()
    val kept = runCatching {
        val page = dataCache.read(server.currentAccountKey ?: "${server.serverUrl}|$user", PageKeys.HOME)
        val layout = displaySettings.layout(user, PageKeys.HOME).first()
        page?.let { PageComposer.rows(PageComposer.entries(it.builtIn.map { r -> r.key }, layout), it.builtIn, it.custom) }
    }.getOrNull().orEmpty().filter { it.items.isNotEmpty() }
    return kept.ifEmpty { sampleRows() }
}

/** A few films (or shows, on a server without any) as three rows without names, for pictures of a page with nothing on it yet; none on an empty server. */
suspend fun AppContainer.sampleRows(): List<MediaRow> {
    val titles = listOf(ItemKind.MOVIE, ItemKind.SERIES).firstNotNullOfOrNull { kind ->
        runCatching { server.queryItems(ItemQuery(types = listOf(kind), limit = 12)) }.getOrNull()?.takeIf { it.isNotEmpty() }
    } ?: return emptyList()
    return List(3) { MediaRow("$SAMPLE$it", Words.plain(""), titles.drop(it * 3) + titles.take(it * 3), RowDisplay()) }
}

/** Not a real row: never named after one, nor with one's look or its See all. */
val MediaRow.isSample: Boolean get() = key.startsWith(SAMPLE)

private const val SAMPLE = "sample/"
