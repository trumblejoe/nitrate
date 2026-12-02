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
import dev.nitrate.core.pages.MenuStops
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.pages.PageSection
import dev.nitrate.core.pages.PageSections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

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
    // What was last loaded for each section that's a page of rows: how many rows, and a few titles.
    val cached by produceState<Map<String, dev.nitrate.android.storage.CachedPage>>(emptyMap(), base, account) {
        value = withContext(Dispatchers.IO) {
            val keys = base.flatMap { (_, v) -> v.second.mapNotNull { s -> sectionPageKey(v.first.orEmpty(), s) } }.toSet()
            keys.mapNotNull { key -> runCatching { container.dataCache.read(account, key) }.getOrNull()?.let { key to it } }.toMap()
        }
    }
    return remember(base, cached, libraries) {
        base.mapValues { (stop, v) ->
            val (libraryId, sections) = v
            val lib = libraries.firstOrNull { it.id == libraryId }
            fun page(s: PageSection) = sectionPageKey(libraryId.orEmpty(), s)?.let { cached[it] }
            fun titles(p: dev.nitrate.android.storage.CachedPage?) =
                p?.let { (it.builtIn + it.custom.values).firstOrNull { r -> r.items.size >= 3 }?.items?.take(8) }.orEmpty()
            val details = sections.mapNotNull { s -> page(s)?.let { p -> (p.builtIn.count { it.items.isNotEmpty() } + p.custom.size).takeIf { it > 0 }?.let { n -> s.id to (if (n == 1) "1 row" else "$n rows") } } }.toMap()
            val previews = sections.associate { s -> s.id to titles(page(s)) }.filterValues { it.isNotEmpty() }
            val whole = titles(sections.firstOrNull()?.let(::page))
            val inProgress = sections.firstOrNull()?.let(::page)?.builtIn?.flatMap { it.items }?.filter { it.user.positionMs > 0 && !it.user.played }?.map { it.id }?.distinct()?.size ?: 0
            MenuStopInfo(
                sections = sections,
                art = lib?.let { server.backdropUrl(it) ?: server.imageUrl(it) },
                readout = listOfNotNull(
                    lib?.childCount?.takeIf { it > 0 }?.let { "$it titles" },
                    inProgress.takeIf { it > 0 }?.let { "$it in progress" },
                ).joinToString(" · ").ifEmpty { null },
                details = details,
                previews = if (whole.isEmpty()) previews else previews + (MenuStopInfo.PAGE_PREVIEW to whole),
            )
        }
    }
}
