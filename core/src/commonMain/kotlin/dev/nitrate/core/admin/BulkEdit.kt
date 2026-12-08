package dev.nitrate.core.admin

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.MediaItem

/**
 * One change made to many titles at once (admins): genres, tags and studios added or removed,
 * the age rating set or cleared, fields locked or unlocked, the whole item locked or unlocked.
 * Each title's own metadata is read, changed and saved back (never rebuilt), so nothing else
 * about it is touched.
 */
data class BulkEdit(
    val addGenres: Set<String> = emptySet(),
    val removeGenres: Set<String> = emptySet(),
    val addTags: Set<String> = emptySet(),
    val removeTags: Set<String> = emptySet(),
    val addStudios: Set<String> = emptySet(),
    val removeStudios: Set<String> = emptySet(),
    /** null: unchanged; "": cleared; else set to it. */
    val officialRating: String? = null,
    val lock: Set<LockableField> = emptySet(),
    val unlock: Set<LockableField> = emptySet(),
    /** null: unchanged. */
    val lockItem: Boolean? = null,
) {
    val isEmpty get() = this == BulkEdit()

    fun apply(m: ItemMetadata): ItemMetadata {
        fun edit(list: List<String>, add: Set<String>, remove: Set<String>): List<String> {
            val removed = list.filterNot { e -> remove.any { it.equals(e, ignoreCase = true) } }
            return removed + add.filter { a -> removed.none { it.equals(a, ignoreCase = true) } }
        }
        val locked = m.lockedFields.mapNotNull(LockableField::of).toSet()
        return m.copy(
            genres = edit(m.genres, addGenres, removeGenres),
            tags = edit(m.tags, addTags, removeTags),
            studios = edit(m.studios, addStudios, removeStudios),
            officialRating = when (officialRating) { null -> m.officialRating; "" -> null; else -> officialRating },
            lockedFields = ((locked - unlock) + lock).sortedBy { it.ordinal }.map { it.wire },
            lockData = lockItem ?: m.lockData,
        )
    }

    /** What it will do, in words, for the review before applying. */
    fun describe(): List<Words> = buildList {
        fun quoted(s: Set<String>) = s.map { words("bulk_quoted", it) }.joined(words("words_comma"))
        if (addGenres.isNotEmpty()) add(plural("bulk_add_genre", addGenres.size, quoted(addGenres)))
        if (removeGenres.isNotEmpty()) add(plural("bulk_remove_genre", removeGenres.size, quoted(removeGenres)))
        if (addTags.isNotEmpty()) add(plural("bulk_add_tag", addTags.size, quoted(addTags)))
        if (removeTags.isNotEmpty()) add(plural("bulk_remove_tag", removeTags.size, quoted(removeTags)))
        if (addStudios.isNotEmpty()) add(plural("bulk_add_studio", addStudios.size, quoted(addStudios)))
        if (removeStudios.isNotEmpty()) add(plural("bulk_remove_studio", removeStudios.size, quoted(removeStudios)))
        officialRating?.let { add(if (it.isEmpty()) words("bulk_clear_rating") else words("bulk_set_rating", it)) }
        if (lock.isNotEmpty()) add(words("bulk_lock", lock.map { it.label }.joined(words("words_comma"))))
        if (unlock.isNotEmpty()) add(words("bulk_unlock", unlock.map { it.label }.joined(words("words_comma"))))
        lockItem?.let { add(if (it) words("bulk_lock_item") else words("bulk_unlock_item")) }
    }

    data class Failure(val item: MediaItem, val reason: String)
    data class Result(val changed: Int, val unchanged: Int, val failed: List<Failure>)

    /** Applies it to [items] one by one, telling [onProgress] (done, total) as it goes. */
    suspend fun run(server: MediaServer, items: List<MediaItem>, onProgress: (Int, Int) -> Unit = { _, _ -> }): Result {
        var changed = 0
        var unchanged = 0
        val failed = mutableListOf<Failure>()
        items.forEachIndexed { i, item ->
            try {
                val now = server.metadata(item.id)
                val next = apply(now)
                if (next == now) unchanged++ else { server.saveMetadata(next); changed++ }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += Failure(item, e.message ?: e::class.simpleName ?: "failed")
            }
            onProgress(i + 1, items.size)
        }
        return Result(changed, unchanged, failed)
    }
}
