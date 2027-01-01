package dev.raven.core.pages

import dev.raven.core.model.CollectionKind
import dev.raven.core.model.MediaItem

/**
 * How many titles a library holds: films in a film library, shows in a show library, albums in a
 * music library, as its All list has them. Never the library's own [MediaItem.childCount], which
 * Jellyfin counts from its top folders (a library kept in subfolders says "2" over its 11 films).
 */
object LibraryCount {
    /**
     * The list whose total is [library]'s count, newest first (so its first page is also what's new
     * there); null for libraries with no such list (books, photos, Live TV, and playlists, counted
     * from the playlists themselves).
     */
    fun query(library: MediaItem): ItemQuery? = when (library.collection) {
        CollectionKind.PLAYLISTS, CollectionKind.BOOKS, CollectionKind.PHOTOS, CollectionKind.LIVE_TV -> null
        else -> BrowseOptions().withSort(QuerySort.DATE_ADDED).query(library.id, library.collection)
    }
}
