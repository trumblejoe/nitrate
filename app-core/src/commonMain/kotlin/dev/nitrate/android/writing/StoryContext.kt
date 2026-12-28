package dev.nitrate.android.writing

import dev.nitrate.android.words.string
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

/** What updating this script from [file] (another app's file as Fountain) would change (core `FileUpdate`). */
suspend fun StoryContext.compareWithFile(file: String): dev.nitrate.core.writing.FileUpdate.Merge =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        dev.nitrate.core.writing.FileUpdate.compare(text, file, dev.nitrate.core.writing.Exchanges.bases(story))
    }

/**
 * Brings the file's changes in as [choose] says: the script as it was is saved as a draft called
 * [draftName] first, and the file's version kept to count the next changes from. What others
 * wrote in a shared script while the writer was choosing stays.
 */
fun StoryContext.updateFromFile(merge: dev.nitrate.core.writing.FileUpdate.Merge, file: String, draftName: String, draftId: String = kotlin.uuid.Uuid.random().toString(), choose: (dev.nitrate.core.writing.FileUpdate.Change) -> dev.nitrate.core.writing.FileUpdate.Side) {
    val op = merge.apply(choose)
    val now = if (text == merge.text) op else TextOperation.transform(op, TextOperation.diff(merge.text, text)).first
    val draft = if (now.isNoop) emptyList() else listOf(dev.nitrate.core.writing.story.Drafts.save(draftId, draftName, text))
    changeStory(draft + dev.nitrate.core.writing.Exchanges.add(story, file, kotlin.uuid.Uuid.random().toString()))
    if (!now.isNoop) applyText(now)
}

/**
 * Brings Fade In's version of the open script in, as [FadeInCopies] does for one that isn't open: straight away when
 * only Fade In's changed, else what to choose from comes back. [latest] is the script as it stands each time it's asked.
 */
suspend fun bringFromFadeIn(file: String, latest: () -> StoryContext): dev.nitrate.core.writing.FileUpdate.Merge? {
    val merge = latest().compareWithFile(file)
    if (merge.unrelated || merge.changes.any { it.conflict }) return merge
    val name = dev.nitrate.core.words.words("writing_fadein_draft").string()
    latest().updateFromFile(merge, file, name, WritingStore.FADE_IN_DRAFT) { dev.nitrate.core.writing.FileUpdate.Side.FILE }
    return null
}

/** [WritingStore.changedHere] for the open script, [text] as it's being written. */
suspend fun changedSinceFadeIn(story: dev.nitrate.core.writing.story.Story, text: String): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
    dev.nitrate.core.writing.Exchanges.texts(story).firstOrNull()?.let { !dev.nitrate.core.writing.FileUpdate.same(text, it) } ?: false
}

/** Keeps [text] as the version another app was given, to tell later what changed there and here. */
fun StoryContext.noteExported(text: String) {
    dev.nitrate.core.writing.Exchanges.add(story, text, kotlin.uuid.Uuid.random().toString()).takeIf { it.isNotEmpty() }?.let(changeStory)
}
