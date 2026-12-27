package dev.nitrate.core.writing

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/**
 * A saved screenplay. [sharedId] when it's synced with the signed-in account's server (privately,
 * or shared with [sharedWith]); [ownerName] when someone else owns it and shared it.
 */
data class WritingDoc(
    val id: String,
    val title: String,
    val modifiedMs: Long,
    val sharedId: String? = null,
    val sharedWith: List<String> = emptyList(),
    val ownerName: String? = null,
    /** A second version, kept because this device and another had both changed the script. */
    val keptCopy: Boolean = false,
) {
    /** The title for screens: the script's own, else "Untitled". */
    val shownTitle: Words get() = Scripts.shown(title)

    /** Others write in it too (shared by or with this user). */
    val isShared get() = sharedId != null && (sharedWith.isNotEmpty() || ownerName != null)

    /** Where it lives, for document lists: someone's, shared, synced, or only here. */
    val placeLabel: Words get() = when {
        ownerName != null -> words("writing_place_from", ownerName)
        keptCopy -> words("writing_place_copy")
        isShared -> words("writing_place_shared", sharedWith.joinToString())
        sharedId != null -> words("writing_place_synced")
        else -> words("writing_place_device")
    }
}

/** A script deleted on this device not long ago, which can still be brought back. */
data class DeletedScript(val id: String, val title: String, val deletedMs: Long) {
    val shownTitle: Words get() = Scripts.shown(title)
}

/**
 * When an editor saves: a moment after typing stops, and every few seconds while it goes on
 * without a pause, so a long burst is never at risk.
 */
class SaveTiming(private val now: () -> Long) {
    private var since: Long? = null

    /** The text changed: how long to wait before saving it (0: now). */
    fun changed(): Long {
        val t = now()
        val first = since ?: t.also { since = it }
        return (first + AT_LEAST_MS - t).coerceIn(0, QUIET_MS)
    }

    /** What's written is being saved. */
    fun saving() { since = null }

    companion object {
        const val QUIET_MS = 800L
        const val AT_LEAST_MS = 5_000L
    }
}

object Scripts {
    /** The Title: from the title page, else the first line with text; null for an empty script. */
    fun titleOf(text: String): String? {
        val lines = text.lineSequence().map { it.trim() }
        return lines.firstOrNull { it.startsWith("Title:", ignoreCase = true) }?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }
            ?: lines.firstOrNull { it.isNotEmpty() }?.take(60)
    }

    /** A script's title for screens: its own, else "Untitled". */
    fun shownTitle(text: String): Words = shown(titleOf(text))

    /** [title] for screens, or "Untitled" when there's none. */
    fun shown(title: String?): Words = title?.takeIf { it.isNotBlank() }?.let { Words.plain(it) } ?: words("writing_untitled")

    fun fileName(text: String, format: ExportFormat): String =
        titleOf(text).orEmpty().replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "Untitled" } + "." + format.extension // English on purpose: a file name, never shown as a sentence

    /** Fountain text from an imported file: Final Draft `.fdx`, `.fadein` ZIPs and OSF XML are converted, anything else is read as text. */
    fun importText(bytes: ByteArray): String {
        if (FinalDraft.looksLike(bytes)) return FinalDraft.import(bytes)
        val head = bytes.take(64).toByteArray().decodeToString().trimStart()
        val isZip = bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        return if (isZip || head.startsWith("<?xml") || head.startsWith("<document")) FadeIn.import(bytes) else bytes.decodeToString()
    }
}

enum class ExportFormat(val extension: String, val mime: String) {
    FOUNTAIN("fountain", "text/plain"),
    FADE_IN("fadein", "application/octet-stream"),
    PDF("pdf", "application/pdf"),
    FINAL_DRAFT("fdx", "application/xml"),
    ;

    /**
     * The file for [text]. A PDF is printed as [options] say; a PDF and a Final Draft file mark
     * [ScreenplayPdf.Options.revision]'s changes when one is given (core `story/Revisions.forPdf`).
     */
    fun bytes(text: String, options: ScreenplayPdf.Options = ScreenplayPdf.Options()): ByteArray = when (this) {
        // Scene ids are Nitrate's own bookkeeping: never in a file for other apps.
        FOUNTAIN -> dev.nitrate.core.writing.story.Outline.stripMarkers(text).encodeToByteArray()
        FADE_IN -> FadeIn.export(dev.nitrate.core.writing.story.Outline.stripMarkers(text))
        PDF -> ScreenplayPdf.export(text, options)
        FINAL_DRAFT -> FinalDraft.export(dev.nitrate.core.writing.story.Outline.stripMarkers(text), options.revision)
    }
}
