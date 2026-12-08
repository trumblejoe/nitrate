package dev.nitrate.core.admin

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.WordsException
import dev.nitrate.core.words.words
/**
 * Metadata editors (Companion feature [FEATURE]): accounts that aren't server admins but may edit
 * titles' metadata (details, field locks, external IDs, Identify, refresh, images) in some or all
 * libraries. Their changes go through the Companion, which checks each one and keeps a log admins
 * can read and undo (`docs/features/admin.md`).
 */
object MetadataEditors {
    /** The Companion feature that offers metadata editors. */
    const val FEATURE = "metadata"

    /**
     * A library chip on the Users page: from "All" it narrows to just [libraryId]; otherwise it adds
     * or takes away [libraryId], and taking away the last one goes back to all of them.
     */
    fun toggle(scope: MetadataEditorScope, libraryId: String): MetadataEditorScope = when {
        scope.allLibraries -> scope.copy(allLibraries = false, libraryIds = listOf(libraryId))
        scope.libraryIds.any { it.equals(libraryId, ignoreCase = true) } -> {
            val rest = scope.libraryIds.filterNot { it.equals(libraryId, ignoreCase = true) }
            if (rest.isEmpty()) scope.copy(allLibraries = true, libraryIds = emptyList()) else scope.copy(libraryIds = rest)
        }
        else -> scope.copy(libraryIds = scope.libraryIds + libraryId)
    }
}

/** What an account may edit as a metadata editor: nothing, every library, or [libraryIds]. */
data class MetadataEditorScope(
    val isEditor: Boolean,
    val allLibraries: Boolean = false,
    /** Dashed lowercase ids, as everywhere in Nitrate. */
    val libraryIds: List<String> = emptyList(),
) {
    /** Whether titles in [libraryId] are in scope. */
    fun covers(libraryId: String?): Boolean =
        isEditor && (allLibraries || (libraryId != null && libraryIds.any { it.equals(libraryId, ignoreCase = true) }))

    companion object {
        val NONE = MetadataEditorScope(isEditor = false)
    }
}

/** One account with the metadata editor role, as admins see it. */
data class MetadataEditor(
    val userId: String,
    val userName: String,
    val allLibraries: Boolean,
    val libraryIds: List<String>,
) {
    val scope: MetadataEditorScope get() = MetadataEditorScope(true, allLibraries, libraryIds)
}

/** What a logged change was. */
enum class MetadataEditKind(val wire: String, val label: Words) {
    DETAILS("details", words("meta_edit_details")),
    MATCH("match", words("meta_edit_match")),
    REFRESH("refresh", words("meta_edit_refresh")),
    IMAGE("image", words("meta_edit_image")),
    ;

    companion object {
        fun of(wire: String?): MetadataEditKind = entries.firstOrNull { it.wire.equals(wire, ignoreCase = true) } ?: DETAILS
    }
}

/** One change in the Companion's log of metadata edits (newest first). */
data class MetadataEdit(
    val id: String,
    val atMs: Long,
    val userId: String,
    val userName: String,
    val itemId: String,
    val itemName: String,
    val kind: MetadataEditKind,
    /** What changed, in the server's words ("Overview, Genres"). */
    val summary: String,
    /** Details edits can be put back as they were. */
    val canUndo: Boolean,
)

/**
 * The Companion turned a metadata change down; [message] is the server's own reason ("You can't
 * edit this title", "Too many changes: wait a minute"), shown as it is.
 */
class MetadataEditRefused(why: Words, val status: Int) : WordsException(why) {
    companion object {
        /** The words shown when the server gave none. */
        fun defaultMessage(status: Int): Words = when (status) {
            401 -> words("meta_refused_401")
            403 -> words("meta_refused_403")
            404 -> words("meta_refused_404")
            413 -> words("meta_refused_413")
            415 -> words("meta_refused_415")
            429 -> words("meta_refused_429")
            else -> words("meta_refused_other")
        }
    }
}
