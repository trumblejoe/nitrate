package dev.nitrate.android.writing

import dev.nitrate.app.words.res.Res
import dev.nitrate.core.writing.ExportFormat
import dev.nitrate.core.writing.ScreenplayPdf
import dev.nitrate.core.writing.WritingSettings
import dev.nitrate.core.writing.story.Revisions
import dev.nitrate.core.writing.story.Story
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How a revision being marked prints: marked on every page, only its changed pages, or not at all. */
enum class RevisionPrint { MARKED, REVISED_PAGES, CLEAN }

/**
 * Exports for every app: the writing settings' PDF choices, the revision being marked (from the
 * script's story) and, for text with letters the standard PDF fonts can't print, the bundled
 * Noto Sans Mono (read once, only when needed).
 */
object ScriptExports {
    private val lock = Mutex()
    private var font: ByteArray? = null

    private suspend fun font(): ByteArray? = lock.withLock {
        font ?: runCatching { Res.readBytes("files/fonts/NotoSansMono-Regular.ttf") }.getOrNull()?.also { font = it }
    }

    /** What a PDF of [text] prints with: [settings]' choices, [story]'s revision as [print] says, and the font when needed. */
    suspend fun options(text: String, settings: WritingSettings, story: Story?, print: RevisionPrint = RevisionPrint.MARKED): ScreenplayPdf.Options {
        val revision = if (print == RevisionPrint.CLEAN || story == null) null else Revisions.forPdf(story, text)
        return ScreenplayPdf.Options(
            paper = settings.pdfPaper,
            sceneNumbers = settings.pdfSceneNumbers,
            continueds = settings.pdfContinueds,
            revision = revision,
            revisedPagesOnly = revision != null && print == RevisionPrint.REVISED_PAGES,
            font = if (ScreenplayPdf.needsFont(text)) font() else null,
        )
    }

    /** The file of [text] in [format]: a PDF printed as [options] says, a Final Draft file with [story]'s revision marked unless [print] is clean. */
    suspend fun bytes(format: ExportFormat, text: String, settings: WritingSettings, story: Story?, print: RevisionPrint = RevisionPrint.MARKED): ByteArray =
        when (format) {
            ExportFormat.PDF, ExportFormat.FINAL_DRAFT -> format.bytes(text, options(text, settings, story, print))
            else -> format.bytes(text)
        }
}
