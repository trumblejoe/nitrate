package dev.nitrate.core.pages

import dev.nitrate.core.model.CollectionKind

/** What a library (or a group of menu stops) is about, for its icon in the menu. */
enum class LibraryIcon { MOVIES, SHOWS, ANIME, KIDS, DOCUMENTARIES, COMEDY, SPORTS, HOLIDAY, MUSIC, LIVE_TV, LISTS, PHOTOS, BOOKS, MIXED }

/**
 * Picks a library's icon: from its name first (a film library called "Anime" or "Kids" is about
 * that, which Jellyfin's library type can't say), else from its type. A group of stops goes by its
 * own name, else by its members' icon when they share one, else [LibraryIcon.MIXED].
 */
object LibraryIcons {
    fun of(name: String, kind: CollectionKind?): LibraryIcon = byName(name) ?: byKind(kind)

    /** A group's icon: its name's, else the one its members share, else mixed. */
    fun <T> group(name: String, members: List<T>, nameIcon: (LibraryIcon) -> T, mixed: T): T =
        byName(name)?.let(nameIcon) ?: members.distinct().singleOrNull() ?: mixed

    /** The icon a name asks for, or null when it says nothing (matched on whole words). */
    fun byName(name: String): LibraryIcon? {
        // English on purpose: matching keywords for library names, not words shown.
        val words = name.lowercase().replace("-", "").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        fun has(vararg w: String) = words.any { it in w }
        fun starts(vararg w: String) = words.any { word -> w.any { word.startsWith(it) } }
        return when {
            has("anime") -> LibraryIcon.ANIME
            has("kids", "kid", "children", "childrens", "family", "cartoon", "cartoons", "toddler", "toddlers") -> LibraryIcon.KIDS
            starts("documentar", "docuseries") || has("docs", "docu") -> LibraryIcon.DOCUMENTARIES
            has("comedy", "standup", "comedies") -> LibraryIcon.COMEDY
            starts("sport") || has("wrestling", "football", "racing") -> LibraryIcon.SPORTS
            has("christmas", "xmas") -> LibraryIcon.HOLIDAY
            starts("concert") -> LibraryIcon.MUSIC
            else -> null
        }
    }

    fun byKind(kind: CollectionKind?): LibraryIcon = when (kind) {
        CollectionKind.TV_SHOWS -> LibraryIcon.SHOWS
        CollectionKind.MUSIC, CollectionKind.MUSIC_VIDEOS -> LibraryIcon.MUSIC
        CollectionKind.LIVE_TV -> LibraryIcon.LIVE_TV
        CollectionKind.BOX_SETS, CollectionKind.PLAYLISTS -> LibraryIcon.LISTS
        CollectionKind.PHOTOS, CollectionKind.HOME_VIDEOS -> LibraryIcon.PHOTOS
        CollectionKind.BOOKS -> LibraryIcon.BOOKS
        CollectionKind.MIXED -> LibraryIcon.MIXED
        else -> LibraryIcon.MOVIES
    }
}
