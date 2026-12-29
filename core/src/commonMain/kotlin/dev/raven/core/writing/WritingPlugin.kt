package dev.raven.core.writing

import dev.raven.core.plugins.RavenPlugin
import kotlinx.serialization.Serializable

@Serializable
data class WritingSettings(
    val backupToServer: Boolean = true,
    /** Suggestions while typing, Enter leaving the blank lines a screenplay needs, Tab changing the line (core `ScriptAssist`). */
    val typingHelp: Boolean = true,
    /** Misspelt words underlined, with suggestions (core `SpellCheck`). */
    val spellCheck: Boolean = true,
    /** How PDFs print (core `ScreenplayPdf.Options`): the paper, numbered scenes, and "(CONT'D)" after action. */
    val pdfPaper: ScreenplayPdf.Paper = ScreenplayPdf.Paper.LETTER,
    val pdfSceneNumbers: Boolean = false,
    val pdfContinueds: Boolean = true,
    /** Writing opens in Fade In Access while signed in there and online, else in Raven's own script. */
    val opensInFadeIn: Boolean = true,
    /** Leaving Fade In Access brings what changed there into the Raven copies of the scripts that have one. */
    val followsFadeIn: Boolean = true,
)

/** A Fountain screenplay editor for a keyboard; each app provides the editor screens. */
object WritingPlugin : RavenPlugin {
    override val id = "writing"
    override val name = dev.raven.core.words.words("plugin_writing_name")
    override val description = dev.raven.core.words.words("plugin_writing_description")
}
