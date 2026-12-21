package dev.nitrate.core.writing

import dev.nitrate.core.plugins.NitratePlugin
import kotlinx.serialization.Serializable

@Serializable
data class WritingSettings(
    val backupToServer: Boolean = true,
    /** Suggestions while typing, Enter leaving the blank lines a screenplay needs, Tab changing the line (core `ScriptAssist`). */
    val typingHelp: Boolean = true,
    /** A daily writing goal ([goalUnit]s a day; 0 for none), counted on each device (core `WritingGoals`). */
    val goal: Int = 0,
    val goalUnit: GoalUnit = GoalUnit.WORDS,
    /** How PDFs print (core `ScreenplayPdf.Options`): the paper, numbered scenes, and "(CONT'D)" after action. */
    val pdfPaper: ScreenplayPdf.Paper = ScreenplayPdf.Paper.LETTER,
    val pdfSceneNumbers: Boolean = false,
    val pdfContinueds: Boolean = true,
)

/** A Fountain screenplay editor for a keyboard; each app provides the editor screens. */
object WritingPlugin : NitratePlugin {
    override val id = "writing"
    override val name = dev.nitrate.core.words.words("plugin_writing_name")
    override val description = dev.nitrate.core.words.words("plugin_writing_description")
}
