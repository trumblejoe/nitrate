package dev.nitrate.android.writing

import dev.nitrate.core.writing.ScriptEdit
import dev.nitrate.core.writing.TextOperation
import dev.nitrate.core.writing.UserRef
import dev.nitrate.core.writing.story.RecordChange
import dev.nitrate.core.writing.story.Scene
import dev.nitrate.core.writing.story.Story

/** A shared script's history, for the activity list, versions and restoring. */
interface StoryHistory {
    suspend fun log(): List<ScriptEdit>
    suspend fun textAt(version: Long): String
    suspend fun recordAt(version: Long, id: String): dev.nitrate.core.writing.story.StoryRecord?
}

/** What the story screens work on: the script, its scenes and story data, and how to change them. */
class StoryContext(
    val text: String,
    val scenes: List<Scene>,
    val story: Story,
    val selfId: String?,
    val selfName: String,
    /** Who scenes can be assigned to (the script's writers). */
    val people: List<UserRef>,
    val changeStory: (List<RecordChange>) -> Unit,
    /** Changes the script's text (moving and adding scenes, restoring a version). */
    val applyText: (TextOperation) -> Unit,
    /** Shows a scene in the script. */
    val openInScript: (Scene) -> Unit,
    /** Null for an unshared script (no history kept). */
    val history: StoryHistory?,
    /** Plays a reference clip from its moment; null where nothing can play. */
    val playReference: ((dev.nitrate.core.writing.story.Reference) -> Unit)? = null,
)

/** Renames character [from] to [to] across the script and in its list entry (core `FindReplace.renameCharacter`); null when nothing changed. */
fun StoryContext.renameCharacter(from: String, to: String): dev.nitrate.core.writing.FindReplace.Renamed? {
    val r = dev.nitrate.core.writing.FindReplace.renameCharacter(text, from, to, story)
    if (r.text == text && r.story.isEmpty()) return null
    if (r.text != text) applyText(TextOperation.diff(text, r.text))
    if (r.story.isNotEmpty()) changeStory(r.story)
    return r
}
