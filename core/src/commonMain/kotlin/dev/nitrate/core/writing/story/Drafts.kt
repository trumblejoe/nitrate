package dev.nitrate.core.writing.story

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.writing.LineDiff
import dev.nitrate.core.writing.ScreenplayPdf

/**
 * A named copy of the whole script ("First draft"), kept with the script's story data so it syncs,
 * is shared and backed up like the rest. The text is kept in pieces (a story field holds at most
 * 50,000 characters on the Companion), and a draft saved when a revision starts remembers which.
 */
data class Draft(
    val id: String,
    /** The writer's name for it; empty for one saved when a revision started. */
    val name: String,
    /** The revision that started from it ([Revisions] colour), if it was saved for one. */
    val revisionColor: Int?,
    val text: String,
    val savedAt: Long,
    val savedBy: String?,
    val record: StoryRecord,
) {
    /** What screens call it: its name, else "Before the Blue revision". */
    val shownName: Words get() = when {
        name.isNotBlank() -> Words.plain(name)
        revisionColor != null -> words("drafts_before_revision", Revisions.colorName(revisionColor))
        else -> words("drafts_unnamed")
    }
}

/** Which revision is being marked: its colour, the draft changes are counted from, and the day it started ("2026-12-21"). */
data class RevisionState(val color: Int, val sinceDraftId: String, val day: String, val record: StoryRecord)

/** An idea card: a beat not yet written into the script. */
data class Idea(val id: String, val text: String, val color: Int, val createdAt: Long, val record: StoryRecord)

/** Characters per piece of a draft's text (under the Companion's 50,000 per field). */
private const val PIECE = 40_000

fun Story.drafts(): List<Draft> = records.values.filter { it.type == RecordTypes.DRAFT && !it.deleted }.map { r ->
    val parts = r["parts"]?.toIntOrNull() ?: 0
    Draft(
        id = r.id,
        name = r["name"].orEmpty(),
        revisionColor = r["revision"]?.toIntOrNull(),
        text = (0 until parts).joinToString("") { r["t$it"].orEmpty() },
        savedAt = r.createdAt,
        savedBy = r.updatedByName,
        record = r,
    )
}.sortedByDescending { it.savedAt }

fun Story.draft(id: String): Draft? = drafts().firstOrNull { it.id == id }

fun Story.revision(): RevisionState? {
    val r = records[Revisions.RECORD_ID]?.takeIf { !it.deleted && it.type == RecordTypes.REVISION } ?: return null
    val color = r["color"]?.toIntOrNull() ?: return null
    val since = r["since"] ?: return null
    return RevisionState(color, since, r["day"].orEmpty(), r)
}

fun Story.ideas(): List<Idea> = records.values.filter { it.type == RecordTypes.IDEA && !it.deleted }
    .map { Idea(it.id, it["text"].orEmpty(), it["color"]?.toIntOrNull() ?: 0, it.createdAt, it) }
    .sortedBy { it.createdAt }

object Drafts {
    /** Saves [text] as a draft called [name] (or, with [revisionColor], the one a revision is counted from). */
    fun save(id: String, name: String, text: String, revisionColor: Int? = null): RecordChange {
        val pieces = mutableListOf<String>()
        var at = 0
        while (at < text.length) {
            var end = minOf(text.length, at + PIECE)
            // Never split a character made of two UTF-16 units between pieces.
            if (end < text.length && text[end - 1].isHighSurrogate()) end--
            pieces += text.substring(at, end)
            at = end
        }
        val set = buildMap<String, String?> {
            put("name", name.trim())
            put("parts", pieces.size.toString())
            pieces.forEachIndexed { i, p -> put("t$i", p) }
            revisionColor?.let { put("revision", it.toString()) }
        }
        return RecordChange(id, RecordTypes.DRAFT, set)
    }

    /** Deletes a draft, its text included (a deleted record keeps its fields otherwise). */
    fun delete(draft: Draft): List<RecordChange> = listOf(
        RecordChange(draft.id, RecordTypes.DRAFT, draft.record.fields.keys.filter { it.startsWith("t") || it == "parts" }.associateWith { null }),
        RecordChange(draft.id, RecordTypes.DRAFT, delete = true),
    )

    fun rename(id: String, name: String) = RecordChange(id, RecordTypes.DRAFT, mapOf("name" to name.trim()))

    /** Lines of [now] changed since [draftText] (scene ids ignored), for comparing with a draft. */
    fun changedLines(draftText: String, now: String): Set<Int> = LineDiff.changed(Outline.stripMarkers(draftText), Outline.stripMarkers(now))
}

object Ideas {
    fun set(id: String, text: String, color: Int = 0) = RecordChange(id, RecordTypes.IDEA, mapOf("text" to text.trim(), "color" to color.toString()))
}

/**
 * Production revisions: once a script is locked, each round of changes gets the next colour
 * (Blue, Pink, Yellow…, the order the Writers Guild and studios use) and every changed line is
 * marked with an asterisk in the PDF's right margin, with the revision and its date at the top of
 * each page. A revision counts changes from a draft saved as it starts, so starting the next one
 * keeps only the newer changes marked.
 */
object Revisions {
    const val RECORD_ID = "revision"

    /** The colours in order; after Cherry they go round again as "Double Blue" and so on. */
    val COLORS: List<Long> = listOf(0xFF8FB8F0, 0xFFF2A7C3, 0xFFF3E27A, 0xFF9AD69A, 0xFFDDB04A, 0xFFE8D7B0, 0xFFF2A68A, 0xFFD9475E)

    private val ENGLISH = listOf("Blue", "Pink", "Yellow", "Green", "Goldenrod", "Buff", "Salmon", "Cherry") // English on purpose: printed in the PDF's revision header

    /** The swatch colour (ARGB) for revision [color]. */
    fun swatch(color: Int): Long = COLORS[color.mod(COLORS.size)]

    fun colorName(color: Int): Words {
        val base = when (color.mod(COLORS.size)) {
            0 -> words("revision_color_blue")
            1 -> words("revision_color_pink")
            2 -> words("revision_color_yellow")
            3 -> words("revision_color_green")
            4 -> words("revision_color_goldenrod")
            5 -> words("revision_color_buff")
            6 -> words("revision_color_salmon")
            else -> words("revision_color_cherry")
        }
        return if (color >= COLORS.size) words("revision_color_double", base) else base
    }

    /** The colour the next revision takes. */
    fun next(story: Story): Int = (story.revision()?.color ?: -1) + 1

    /**
     * The changes that start the next revision today ([day], "2026-12-21"): the script as it is
     * now saved as a draft (id [draftId]), and the revision counting changes from it.
     */
    fun start(story: Story, text: String, draftId: String, day: String): List<RecordChange> {
        val color = next(story)
        return listOf(
            Drafts.save(draftId, "", text, revisionColor = color),
            RecordChange(RECORD_ID, RecordTypes.REVISION, mapOf("color" to color.toString(), "since" to draftId, "day" to day)),
        )
    }

    /** Stops marking revisions (the drafts stay). */
    fun stop() = RecordChange(RECORD_ID, RecordTypes.REVISION, delete = true)

    /** Lines of [text] changed in the revision being marked; empty when none is. */
    fun changedLines(story: Story, text: String): Set<Int> {
        val r = story.revision() ?: return emptySet()
        val base = story.draft(r.sinceDraftId)?.text ?: return emptySet()
        return Drafts.changedLines(base, text)
    }

    /** Scenes (by id) with a line changed in the revision being marked. */
    fun changedScenes(story: Story, text: String, scenes: List<Scene>): Set<String> {
        val lines = changedLines(story, text)
        if (lines.isEmpty()) return emptySet()
        val starts = IntArray(text.count { it == '\n' } + 1)
        var n = 1
        for ((i, c) in text.withIndex()) if (c == '\n') starts[n++] = i + 1
        return scenes.filter { s -> s.id != null && lines.any { starts[it] >= s.start && starts[it] < s.end } }.mapNotNull { it.id }.toSet()
    }

    /** What the PDF prints for the revision being marked, or null when none is. */
    fun forPdf(story: Story, text: String): ScreenplayPdf.Revision? {
        val r = story.revision() ?: return null
        val name = ENGLISH[r.color.mod(ENGLISH.size)].let { if (r.color >= ENGLISH.size) "Double $it" else it } // English on purpose: printed in the PDF
        return ScreenplayPdf.Revision("$name Revision${usDate(r.day)?.let { " ($it)" }.orEmpty()}", changedLines(story, text), (swatch(r.color) and 0xFFFFFF).toInt()) // English on purpose: the PDF's revision header
    }

    /** "2026-12-21" as an American screenplay dates a revision: "12/21/26". */
    internal fun usDate(day: String): String? {
        val p = day.split('-')
        if (p.size != 3) return null
        val (y, m, d) = p
        if (y.length != 4) return null
        return "${m.toIntOrNull() ?: return null}/${d.toIntOrNull() ?: return null}/${y.takeLast(2)}"
    }
}
