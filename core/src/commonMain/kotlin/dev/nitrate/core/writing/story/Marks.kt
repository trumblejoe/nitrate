package dev.nitrate.core.writing.story

/**
 * A bookmark in a script: a [name] and the line it marks, kept as its scene and the line's words
 * ([quote]) so it stays on the line as the script around it changes. Shared with everyone writing
 * the script, like comments.
 */
data class Bookmark(val id: String, val name: String, val sceneId: String, val quote: String, val record: StoryRecord)

/**
 * A reference clip: a moment of something in the library ([itemId] at [positionMs]) saved to a
 * script while watching it beside the script, with a [note] and, when one was chosen, the scene
 * it's for. [title] is the title as it was saved (to show without asking the server).
 */
data class Reference(
    val id: String,
    val itemId: String,
    val title: String,
    val positionMs: Long,
    val note: String,
    val sceneId: String?,
    val authorName: String?,
    val createdAt: Long,
    val record: StoryRecord,
)

fun Story.bookmarks(): List<Bookmark> = records.values.filter { it.type == RecordTypes.BOOKMARK && !it.deleted }
    .map { Bookmark(it.id, it["name"].orEmpty(), it["scene"].orEmpty(), it["quote"].orEmpty(), it) }
    .sortedBy { it.record.createdAt }

fun Story.references(): List<Reference> = records.values.filter { it.type == RecordTypes.REFERENCE && !it.deleted }
    .mapNotNull { r ->
        val item = r["item"]?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        Reference(r.id, item, r["title"].orEmpty(), r["at"]?.toLongOrNull() ?: 0, r["note"].orEmpty(), r["scene"]?.takeIf { it.isNotEmpty() }, r["authorName"], r.createdAt, r)
    }
    .sortedBy { it.createdAt }

object Marks {
    /** Where [cursor] is in [text]: the scene (with an id) it's in and the words of its line, or null before the first scene. */
    fun lineAt(text: String, cursor: Int, scenes: List<Scene> = Outline.scenes(text)): Pair<Scene, String>? {
        val scene = scenes.lastOrNull { it.start <= cursor && it.id != null } ?: return null
        val c = cursor.coerceIn(0, text.length)
        val start = if (c == 0) 0 else text.lastIndexOf('\n', c - 1) + 1
        val end = text.indexOf('\n', c).let { if (it < 0) text.length else it }
        return scene to Outline.stripMarkers(text.substring(start, end)).trim()
    }

    /** Where [bookmark] is now: its line in its scene, else the scene's start; null once the scene is gone. */
    fun offsetOf(text: String, bookmark: Bookmark, scenes: List<Scene> = Outline.scenes(text)): Int? {
        val scene = scenes.firstOrNull { it.id == bookmark.sceneId } ?: return null
        if (bookmark.quote.isEmpty()) return scene.start
        var at = scene.start
        while (at < scene.end) {
            val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
            if (Outline.stripMarkers(text.substring(at, end)).trim() == bookmark.quote) return at
            at = end + 1
        }
        return scene.start
    }

    /** The bookmark on the line at [cursor], if there is one. */
    fun bookmarkAt(text: String, cursor: Int, story: Story, scenes: List<Scene> = Outline.scenes(text)): Bookmark? {
        val (scene, quote) = lineAt(text, cursor, scenes) ?: return null
        return story.bookmarks().firstOrNull { it.sceneId == scene.id && it.quote == quote }
    }

    fun bookmark(id: String, name: String, sceneId: String, quote: String) =
        RecordChange(id, RecordTypes.BOOKMARK, mapOf("name" to name.trim(), "scene" to sceneId, "quote" to quote))

    fun reference(id: String, itemId: String, title: String, positionMs: Long, note: String, sceneId: String?, authorName: String) =
        RecordChange(id, RecordTypes.REFERENCE, buildMap {
            put("item", itemId); put("title", title); put("at", positionMs.toString()); put("note", note.trim()); put("authorName", authorName)
            sceneId?.let { put("scene", it) }
        })
}
