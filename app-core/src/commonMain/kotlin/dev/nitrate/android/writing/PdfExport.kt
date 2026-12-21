package dev.nitrate.android.writing

import dev.nitrate.core.writing.ExportFormat
import dev.nitrate.core.writing.ScreenplayPdf
import dev.nitrate.core.writing.WritingSettings
import dev.nitrate.core.writing.story.Revisions
import dev.nitrate.core.writing.story.Story

/** How a revision being marked prints: marked on every page, only its changed pages, or not at all. */
enum class RevisionPrint { MARKED, REVISED_PAGES, CLEAN }

/** Exports for every app: the writing settings' PDF choices and the revision being marked (from the script's story). */
object ScriptExports {
    /** What a PDF of [text] prints with: [settings]' choices and [story]'s revision as [print] says. */
    fun options(text: String, settings: WritingSettings, story: Story?, print: RevisionPrint = RevisionPrint.MARKED): ScreenplayPdf.Options {
        val revision = if (print == RevisionPrint.CLEAN || story == null) null else Revisions.forPdf(story, text)
        return ScreenplayPdf.Options(
            paper = settings.pdfPaper,
            sceneNumbers = settings.pdfSceneNumbers,
            continueds = settings.pdfContinueds,
            revision = revision,
            revisedPagesOnly = revision != null && print == RevisionPrint.REVISED_PAGES,
        )
    }

    /** The file of [text] in [format]: a PDF printed as [options] says, a Final Draft file with [story]'s revision marked unless [print] is clean. */
    suspend fun bytes(format: ExportFormat, text: String, settings: WritingSettings, story: Story?, print: RevisionPrint = RevisionPrint.MARKED): ByteArray =
        when (format) {
            ExportFormat.PDF, ExportFormat.FINAL_DRAFT -> format.bytes(text, options(text, settings, story, print))
            else -> format.bytes(text)
        }
}
