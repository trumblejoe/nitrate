package dev.raven.core.rows

import dev.raven.core.words.Words
import dev.raven.core.words.words
/**
 * One of the app's own rows that can go on any page (custom pages, library pages), as
 * [dev.raven.core.pages.RowSource.AppRow]. [library]: whether it can be narrowed to one library
 * ([LibraryUse.OPTIONAL]) or needs one ([LibraryUse.REQUIRED]).
 */
data class AppRowKind(val key: String, val title: Words, val description: Words, val library: LibraryUse = LibraryUse.NONE)

enum class LibraryUse { NONE, OPTIONAL, REQUIRED }

/** The app rows on offer and their keys (stored in layouts: never rename one). */
object AppRows {
    const val CONTINUE_WATCHING = "continue_watching"
    const val NEXT_UP = "next_up"
    const val CONTINUE_AND_NEXT = "continue_and_next"
    const val BECAUSE_1 = "because_you_watched_1"
    const val BECAUSE_2 = "because_you_watched_2"
    const val LATEST = "latest"
    const val CONTINUE_LISTENING = "continue_listening"
    const val CONTINUE_READING = "continue_reading"
    const val UNWATCHED_FAVORITES = "unwatched_favorites"
    const val WATCHING_TOGETHER = "watching_together"
    const val COMING_UP = "coming_up"

    val ALL = listOf(
        AppRowKind(CONTINUE_WATCHING, words("approw_continue_watching"), words("approw_continue_watching_what"), LibraryUse.OPTIONAL),
        AppRowKind(NEXT_UP, words("approw_next_up"), words("approw_next_up_what"), LibraryUse.OPTIONAL),
        AppRowKind(CONTINUE_AND_NEXT, words("approw_continue_and_next"), words("approw_continue_and_next_what")),
        AppRowKind(LATEST, words("approw_latest"), words("approw_latest_what"), LibraryUse.REQUIRED),
        AppRowKind(BECAUSE_1, words("approw_because_1"), words("approw_because_1_what")),
        AppRowKind(BECAUSE_2, words("approw_because_2"), words("approw_because_2_what")),
        AppRowKind(CONTINUE_LISTENING, words("approw_continue_listening"), words("approw_continue_listening_what")),
        AppRowKind(CONTINUE_READING, words("approw_continue_reading"), words("approw_continue_reading_what"), LibraryUse.OPTIONAL),
        AppRowKind(UNWATCHED_FAVORITES, words("approw_unwatched_favorites"), words("approw_unwatched_favorites_what"), LibraryUse.OPTIONAL),
        AppRowKind(WATCHING_TOGETHER, words("approw_watching_together"), words("approw_watching_together_what")),
        AppRowKind(COMING_UP, dev.raven.core.comingup.ComingUp.TITLE, words("approw_coming_up_what")),
    )

    fun kind(key: String): AppRowKind? = ALL.firstOrNull { it.key == key }

    /** What a row of this kind is called before it has loaded, with the library's name when narrowed. */
    fun title(key: String, libraryName: String?): Words {
        val kind = kind(key) ?: return Words.plain(key)
        return when {
            key == LATEST && libraryName != null -> words("approw_latest_in", libraryName)
            libraryName != null -> words("approw_in_library", kind.title, libraryName)
            else -> kind.title
        }
    }
}
