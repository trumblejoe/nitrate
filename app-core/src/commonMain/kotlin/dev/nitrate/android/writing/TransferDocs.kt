package dev.nitrate.android.writing

/** Lets the transfer page (core `writing/TransferServer`, every app) list, download and add scripts. */
fun WritingStore.asTransferDocs(): dev.nitrate.core.writing.TransferDocs = object : dev.nitrate.core.writing.TransferDocs {
    override fun list(): List<dev.nitrate.core.writing.WritingDoc> = docs.value

    // Only ids of existing scripts: the id comes from a URL, so it must never reach other files.
    override suspend fun read(id: String): String? =
        if (docs.value.any { it.id == id }) this@asTransferDocs.read(id) else null

    override suspend fun create(text: String): String = this@asTransferDocs.create(text)
}
