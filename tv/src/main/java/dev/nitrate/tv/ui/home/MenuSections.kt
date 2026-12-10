package dev.nitrate.tv.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import dev.nitrate.android.AppContainer
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.CustomPage
import dev.nitrate.core.pages.LibraryTabKind
import dev.nitrate.core.pages.LibraryTabs
import dev.nitrate.core.pages.MenuPreview
import dev.nitrate.core.pages.MenuStops
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.pages.PageSection
import dev.nitrate.core.pages.PageSections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first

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
    // What was last loaded for each section that's a page of rows, as the page shows it: its rows in
    // the user's order, hidden ones left out (the page's own layout, core PageComposer).
    val cached by produceState<Map<String, List<dev.nitrate.core.rows.MediaRow>>>(emptyMap(), base, account) {
        value = withContext(Dispatchers.IO) {
            val keys = base.flatMap { (_, v) -> v.second.mapNotNull { s -> sectionPageKey(v.first.orEmpty(), s) } }.toSet()
            keys.mapNotNull { key ->
                val page = runCatching { container.dataCache.read(account, key) }.getOrNull() ?: return@mapNotNull null
                val layout = user?.let { runCatching { container.displaySettings.layout(it, key).first() }.getOrNull() } ?: dev.nitrate.core.pages.PageLayout()
                key to shownRows(page, layout)
            }.toMap()
        }
    }
    // A Playlists library has no sections: its preview row is the playlists its page last showed.
    val playlistLibs = remember(libraries) { libraries.filter { it.collection == dev.nitrate.core.model.CollectionKind.PLAYLISTS } }
    // Read again whenever something new is kept (the Playlists page keeps its list as it loads).
    val kept by container.dataCache.kept.collectAsState()
    val playlistPreviews by produceState<Map<String, List<MediaItem>>>(emptyMap(), playlistLibs, account, kept) {
        value = withContext(Dispatchers.IO) {
            playlistLibs.mapNotNull { lib ->
                val page = runCatching { container.dataCache.read(account, dev.nitrate.tv.ui.library.playlistsPreviewKey(lib.id)) }.getOrNull() ?: return@mapNotNull null
                lib.id to page.builtIn.flatMap { it.items }.distinctBy { it.id }
            }.toMap()
        }
    }
    // Each library's whole list as its page last kept a random handful of it: the preview row where its
    // sections have nothing of their own (a Collections library is one list, no rows).
    val listPreviews by produceState<Map<String, List<MediaItem>>>(emptyMap(), withSections, account, kept) {
        value = withContext(Dispatchers.IO) {
            withSections.mapNotNull { lib ->
                val page = runCatching { container.dataCache.read(account, dev.nitrate.tv.ui.library.libraryListPreviewKey(lib.id)) }.getOrNull() ?: return@mapNotNull null
                lib.id to page.builtIn.flatMap { it.items }.distinctBy { it.id }
            }.toMap()
        }
    }
    val res = androidx.compose.ui.platform.LocalContext.current.resources
    return remember(base, cached, libraries, playlistPreviews, listPreviews, res) {
        base.mapValues { (stop, v) ->
            val (libraryId, sections) = v
            val lib = libraries.firstOrNull { it.id == libraryId }
            fun page(s: PageSection) = sectionPageKey(libraryId.orEmpty(), s)?.let { cached[it] }
            // Each section's titles as its rows show them: what's in progress, next up and recently
            // added leads, the rest picked from (core MenuPreview).
            val details = sections.mapNotNull { s ->
                page(s)?.count { it.items.isNotEmpty() }?.takeIf { it > 0 }?.let { n -> s.id to res.getQuantityString(dev.nitrate.tv.R.plurals.menu_popup_rows, n, n) }
            }.toMap()
            val previews = sections.associate { s -> s.id to MenuPreview.pool(page(s).orEmpty()) }.filterValues { !it.isEmpty }
            // For sections with no rows of their own (All, Unwatched, Collections): the whole page's,
            // else (a Collections library, or a library whose list is all it shows) its list as last kept.
            val whole = MenuPreview.pool(sections.flatMap { s -> page(s).orEmpty() })
                .or(MenuPreview.of(libraryId?.let { listPreviews[it] }.orEmpty()))
            val inProgress = sections.firstOrNull()?.let(::page)?.flatMap { it.items }?.filter { it.user.positionMs > 0 && !it.user.played }?.map { it.id }?.distinct()?.size ?: 0
            MenuStopInfo(
                sections = sections,
                art = lib?.let { server.backdropUrl(it) ?: server.imageUrl(it) },
                readout = listOfNotNull(
                    lib?.childCount?.takeIf { it > 0 }?.let { res.getQuantityString(dev.nitrate.tv.R.plurals.menu_popup_titles, it, it) },
                    inProgress.takeIf { it > 0 }?.let { res.getString(dev.nitrate.tv.R.string.menu_popup_in_progress_count, it) },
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
                    if (n >= dev.nitrate.tv.ui.library.PLAYLIST_PREVIEW_KEPT) res.getString(dev.nitrate.tv.R.string.menu_popup_playlists_many, n)
                    else res.getQuantityString(dev.nitrate.tv.R.plurals.menu_popup_playlists, n, n)
                },
                previews = playlistPreviews[lib.id]?.takeIf { it.isNotEmpty() }?.let { mapOf(MenuStopInfo.PAGE_PREVIEW to MenuPreview.of(it)) }.orEmpty(),
            )
        }
    }
}

/** A cached page's rows as the page shows them: the user's order, hidden rows left out, built-in and own rows alike. */
internal fun shownRows(page: dev.nitrate.android.storage.CachedPage, layout: dev.nitrate.core.pages.PageLayout): List<dev.nitrate.core.rows.MediaRow> =
    dev.nitrate.core.pages.PageComposer.entries(page.builtIn.map { it.key }, layout).filterNot { it.hidden }.mapNotNull { e ->
        if (e.isCustom) page.custom[e.id] else page.builtIn.firstOrNull { it.key == e.rowKey }
    }
