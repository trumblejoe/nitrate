package dev.raven.tv.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import dev.raven.android.AppContainer
import dev.raven.android.nowMs
import dev.raven.android.storage.CachedPage
import dev.raven.android.storage.DataCache
import dev.raven.android.storage.keepLibraryCount
import dev.raven.android.storage.libraryCount
import dev.raven.core.MediaServer
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.MediaItem
import dev.raven.core.pages.CustomPage
import dev.raven.core.pages.LibraryCount
import dev.raven.core.pages.LibraryTabKind
import dev.raven.core.pages.LibraryTabs
import dev.raven.core.pages.MenuPreview
import dev.raven.core.pages.MenuStops
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.PageSection
import dev.raven.core.pages.PageSections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Whether a library's page has sections at all (Live TV and the playlists library are pages of their own). */
fun hasSections(lib: MediaItem): Boolean = lib.collection != CollectionKind.LIVE_TV && lib.collection != CollectionKind.PLAYLISTS

/** A library with Recommended (films and shows), and a music library (All as Albums and Artists). */
fun libraryKinds(lib: MediaItem): Pair<Boolean, Boolean> =
    (lib.collection == CollectionKind.MOVIES || lib.collection == CollectionKind.TV_SHOWS) to (lib.collection == CollectionKind.MUSIC)

/** The page key a section's rows are saved and cached under, when it's a page of rows. */
fun sectionPageKey(libraryId: String, section: PageSection): String? {
    section.customPageId?.let { return PageKeys.custom(it) }
    if (section.isHome) return PageKeys.HOME
    val tab = section.tab ?: return null
    return when (tab.kind) {
        LibraryTabKind.RECOMMENDED, LibraryTabKind.GENRES, LibraryTabKind.STUDIOS, LibraryTabKind.DECADES, LibraryTabKind.OWN -> LibraryTabs.pageKey(libraryId, tab)
        else -> null
    }
}

/**
 * Every page's sections for the menu, by stop id (Home and each library), from what's stored on
 * this device: a library's tabs, Home's pinned pages and playlists. Counts and preview titles come
 * only from rows as they were last loaded (the [AppContainer.dataCache]), read off the main thread;
 * nothing here asks the server, so the menu never waits and never adds to its load.
 */
@Composable
fun rememberMenuSections(
    container: AppContainer,
    libraries: List<MediaItem>,
    customPages: List<CustomPage>,
    homePlaylists: Map<String, String>,
): Map<String, MenuStopInfo> {
    val server = container.server
    val user = server.userId
    val withSections = remember(libraries) { libraries.filter(::hasSections) }
    val tabsFlow = remember(user, withSections) {
        if (user == null || withSections.isEmpty()) flowOf(emptyMap())
        else combine(withSections.map { lib -> container.displaySettings.libraryTabs(user, lib.id) }) { all ->
            withSections.mapIndexed { i, lib -> lib.id to all[i] }.toMap()
        }
    }
    val tabs by tabsFlow.collectAsState(emptyMap())
    val base: Map<String, Pair<String?, List<PageSection>>> = remember(withSections, tabs, customPages, homePlaylists) {
        buildMap {
            put(MenuStops.HOME, null to PageSections.forHome(customPages, homePlaylists))
            withSections.forEach { lib ->
                val (recommended, music) = libraryKinds(lib)
                put(MenuStops.library(lib.id), lib.id to PageSections.forLibrary(tabs[lib.id].orEmpty(), recommended, music))
            }
        }
    }
    val account = server.currentAccountKey ?: "${server.serverUrl}|${server.userId}"
    // Read again whenever something new is kept (a page loading, the menu's own fetch below).
    val kept by container.dataCache.kept.collectAsState()
    // What was last loaded for each section that's a page of rows, as the page shows it: its rows in
    // the user's order, hidden ones left out (the page's own layout, core PageComposer).
    val cached by produceState<Map<String, List<dev.raven.core.rows.MediaRow>>>(emptyMap(), base, account, kept) {
        value = withContext(Dispatchers.IO) {
            val keys = base.flatMap { (_, v) -> v.second.mapNotNull { s -> sectionPageKey(v.first.orEmpty(), s) } }.toSet()
            keys.mapNotNull { key ->
                val page = runCatching { container.dataCache.read(account, key) }.getOrNull() ?: return@mapNotNull null
                val layout = user?.let { runCatching { container.displaySettings.layout(it, key).first() }.getOrNull() } ?: dev.raven.core.pages.PageLayout()
                key to shownRows(page, layout)
            }.toMap()
        }
    }
    // A Playlists library has no sections: its preview row is the playlists its page last showed.
    val playlistLibs = remember(libraries) { libraries.filter { it.collection == dev.raven.core.model.CollectionKind.PLAYLISTS } }
    val playlistPreviews by produceState<Map<String, List<MediaItem>>>(emptyMap(), playlistLibs, account, kept) {
        value = withContext(Dispatchers.IO) {
            playlistLibs.mapNotNull { lib ->
                val page = runCatching { container.dataCache.read(account, dev.raven.tv.ui.library.playlistsPreviewKey(lib.id)) }.getOrNull()
                    ?: runCatching { container.dataCache.read(account, menuPreviewKey(lib.id)) }.getOrNull()
                    ?: return@mapNotNull null
                lib.id to page.builtIn.flatMap { it.items }.distinctBy { it.id }
            }.toMap()
        }
    }
    // Each library's whole list as its page last kept a random handful of it: the preview row where its
    // sections have nothing of their own (a Collections library is one list, no rows).
    val listPreviews by produceState<Map<String, List<MediaItem>>>(emptyMap(), withSections, account, kept) {
        value = withContext(Dispatchers.IO) {
            withSections.mapNotNull { lib ->
                val page = runCatching { container.dataCache.read(account, dev.raven.tv.ui.library.libraryListPreviewKey(lib.id)) }.getOrNull() ?: return@mapNotNull null
                lib.id to page.builtIn.flatMap { it.items }.distinctBy { it.id }
            }.toMap()
        }
    }
    // What the menu fetched itself for a library with nothing else kept (rememberMenuPreviewFetch):
    // its newest titles, as a Recently added row.
    val fetched by produceState<Map<String, List<dev.raven.core.rows.MediaRow>>>(emptyMap(), withSections, account, kept) {
        value = withContext(Dispatchers.IO) {
            withSections.mapNotNull { lib ->
                val page = runCatching { container.dataCache.read(account, menuPreviewKey(lib.id)) }.getOrNull() ?: return@mapNotNull null
                lib.id to page.builtIn
            }.toMap()
        }
    }
    // Each library's number of titles as last counted (its whole list loading, or the menu's own fetch).
    val counts by produceState<Map<String, Int>>(emptyMap(), withSections, account, kept) {
        value = withContext(Dispatchers.IO) {
            withSections.mapNotNull { lib -> container.dataCache.libraryCount(account, lib.id)?.let { lib.id to it.titles } }.toMap()
        }
    }
    val res = androidx.compose.ui.platform.LocalContext.current.resources
    // Titles moved to a watchlist are out of these as they are on the pages.
    val moved by container.watchlists.lists.collectAsState()
    return remember(base, cached, moved, libraries, playlistPreviews, listPreviews, fetched, counts, res) {
        base.mapValues { (stop, v) ->
            val (libraryId, sections) = v
            val lib = libraries.firstOrNull { it.id == libraryId }
            fun page(s: PageSection) = sectionPageKey(libraryId.orEmpty(), s)?.let { cached[it] }?.map { dev.raven.core.partners.WatchlistTabs.own(it, moved) }
            // Each section's titles as its rows show them: what's in progress, next up and recently
            // added leads, the rest picked from (core MenuPreview).
            val details = sections.mapNotNull { s ->
                page(s)?.count { it.items.isNotEmpty() }?.takeIf { it > 0 }?.let { n -> s.id to res.getQuantityString(dev.raven.tv.R.plurals.menu_popup_rows, n, n) }
            }.toMap()
            val previews = sections.associate { s -> s.id to MenuPreview.pool(page(s).orEmpty()) }.filterValues { !it.isEmpty }
            // For sections with no rows of their own (All, Unwatched, Collections): the whole page's,
            // else (a Collections library, or a library whose list is all it shows) its list as last kept.
            val whole = MenuPreview.pool(sections.flatMap { s -> page(s).orEmpty() })
                .or(MenuPreview.of(libraryId?.let { listPreviews[it] }.orEmpty()))
                .or(MenuPreview.pool(libraryId?.let { fetched[it] }.orEmpty()))
            val inProgress = sections.firstOrNull()?.let(::page)?.flatMap { it.items }?.filter { it.user.positionMs > 0 && !it.user.played }?.map { it.id }?.distinct()?.size ?: 0
            MenuStopInfo(
                sections = sections,
                art = lib?.let { server.backdropUrl(it) ?: server.imageUrl(it) },
                readout = listOfNotNull(
                    lib?.let { counts[it.id] }?.takeIf { it > 0 }?.let { n ->
                        val noun = when (lib.collection) {
                            CollectionKind.MUSIC -> dev.raven.tv.R.plurals.menu_popup_albums
                            CollectionKind.BOX_SETS -> dev.raven.tv.R.plurals.menu_popup_collections
                            else -> dev.raven.tv.R.plurals.menu_popup_titles
                        }
                        res.getQuantityString(noun, n, n)
                    },
                    inProgress.takeIf { it > 0 }?.let { res.getString(dev.raven.tv.R.string.menu_popup_in_progress_count, it) },
                ).joinToString(" · ").ifEmpty { null },
                details = details,
                previews = if (whole.isEmpty) previews else previews + (MenuStopInfo.PAGE_PREVIEW to whole),
            )
        } + playlistLibs.associate { lib ->
            val count = playlistPreviews[lib.id]?.size ?: 0
            MenuStops.library(lib.id) to MenuStopInfo(
                sections = emptyList(),
                art = server.backdropUrl(lib) ?: server.imageUrl(lib),
                readout = count.takeIf { it > 0 }?.let { n ->
                    if (n >= dev.raven.tv.ui.library.PLAYLIST_PREVIEW_KEPT) res.getString(dev.raven.tv.R.string.menu_popup_playlists_many, n)
                    else res.getQuantityString(dev.raven.tv.R.plurals.menu_popup_playlists, n, n)
                },
                previews = playlistPreviews[lib.id]?.takeIf { it.isNotEmpty() }?.let { mapOf(MenuStopInfo.PAGE_PREVIEW to MenuPreview.of(it)) }.orEmpty(),
            )
        }
    }
}

/** A cached page's rows as the page shows them: the user's order, hidden rows left out, built-in and own rows alike. */
internal fun shownRows(page: dev.raven.android.storage.CachedPage, layout: dev.raven.core.pages.PageLayout): List<dev.raven.core.rows.MediaRow> =
    dev.raven.core.pages.PageComposer.entries(page.builtIn.map { it.key }, layout).filterNot { it.hidden }.mapNotNull { e ->
        if (e.isCustom) page.custom[e.id] else page.builtIn.firstOrNull { it.key == e.rowKey }
    }

/** Where the menu keeps what it fetched itself for a library's pop-up (one Recently added row). */
fun menuPreviewKey(libraryId: String): String = "menu-preview/$libraryId"

/** How many of a library's newest titles the menu fetches for its pop-up. */
const val MENU_PREVIEW_FETCHED = 12

/**
 * Fetches what the menu's pop-up lacks for the library it shows ([fetchForMenu]). Made only when the
 * user lands on that stop and never awaited (the count and the row appear when they arrive).
 */
@Composable
fun rememberMenuPreviewFetch(container: AppContainer, libraries: List<MediaItem>): (String, Boolean) -> Unit {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val asking = remember { mutableSetOf<String>() }
    // Libraries whose titles were asked for this run: one that has none isn't asked again at every stop.
    val titlesAsked = remember { mutableSetOf<String>() }
    return remember(container, libraries) {
        { stopId, noTitles ->
            val lib = libraries.firstOrNull { MenuStops.library(it.id) == stopId && (hasSections(it) || it.collection == CollectionKind.PLAYLISTS) }
            if (lib != null && asking.add(lib.id)) scope.launch {
                try {
                    val server = container.server
                    val account = server.currentAccountKey ?: "${server.serverUrl}|${server.userId}"
                    val titles = noTitles && lib.id !in titlesAsked
                    if (withContext(Dispatchers.IO) { fetchForMenu(server, container.dataCache, account, lib, titles, nowMs()) } && titles) titlesAsked.add(lib.id)
                } finally {
                    asking.remove(lib.id)
                }
            }
        }
    }
}

/**
 * At most one small request for [lib], kept with the device's rows so it isn't made each time the menu
 * opens. With [noTitles] (its page never opened here) and none fetched before, its newest titles (a
 * Playlists library's newest playlists), whose answer also says how many the library holds; opening the
 * library's page replaces them with the page's own. Otherwise, when the count was never had or is old,
 * only the count. False when the server didn't answer: asked again the next time the menu stops there.
 */
internal suspend fun fetchForMenu(server: MediaServer, cache: DataCache, account: String, lib: MediaItem, noTitles: Boolean, nowMs: Long): Boolean {
    val counted = LibraryCount.query(lib)
    val wantTitles = noTitles && cache.read(account, menuPreviewKey(lib.id)) == null
    val wantCount = counted != null && cache.libraryCount(account, lib.id)?.old(nowMs) != false
    if (!wantTitles && !wantCount) return true
    val (items, total) = try {
        if (counted != null) server.queryPage(counted, 0, if (wantTitles) MENU_PREVIEW_FETCHED else 0)
        else server.libraryPage(lib, dev.raven.core.LibrarySort.DATE_ADDED, 0, MENU_PREVIEW_FETCHED)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        return false
    }
    if (counted != null && total >= 0) cache.keepLibraryCount(account, lib.id, total, nowMs)
    if (!wantTitles || items.isEmpty()) return true
    val row = dev.raven.core.rows.MediaRow("library/${lib.id}/recently_added", dev.raven.core.words.Words.plain(lib.name), items, dev.raven.core.rows.RowDisplay())
    cache.write(account, menuPreviewKey(lib.id), CachedPage(listOf(row)))
    return true
}
