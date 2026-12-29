package dev.raven.android.writing

import dev.raven.core.writing.ExportFormat
import dev.raven.core.writing.WritingSettings
import dev.raven.core.writing.story.Story

/**
 * Lets the transfer page (core `writing/TransferServer`, every app) list, download and add
 * scripts; downloads print as [settings] say, with the revision being marked.
 */
fun WritingStore.asTransferDocs(settings: suspend () -> WritingSettings = { WritingSettings() }): dev.raven.core.writing.TransferDocs = object : dev.raven.core.writing.TransferDocs {
    override fun list(): List<dev.raven.core.writing.WritingDoc> = docs.value

    // Only ids of existing scripts: the id comes from a URL, so it must never reach other files.
    override suspend fun read(id: String): String? =
        if (docs.value.any { it.id == id }) this@asTransferDocs.read(id) else null

    override suspend fun create(text: String): String = this@asTransferDocs.create(text)

    override suspend fun export(id: String, text: String, format: ExportFormat): ByteArray =
        ScriptExports.bytes(format, text, settings(), storyOf(id)).also { if (format != ExportFormat.PDF) downloaded(id, text) }
}

/** A script's story as last kept on this device: a shared script's from its link, else its own. */
suspend fun WritingStore.storyOf(id: String): Story = Story(link(id)?.state?.records ?: readStory(id))
