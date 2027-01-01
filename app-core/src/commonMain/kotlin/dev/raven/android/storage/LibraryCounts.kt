package dev.raven.android.storage

import kotlinx.serialization.Serializable

/** A library's number of titles as the server last counted it, and when. */
@Serializable
data class KeptCount(val titles: Int, val atMs: Long) {
    /** Counted long enough ago to ask again, when the count is next looked at. */
    fun old(nowMs: Long): Boolean = nowMs - atMs !in 0 until KEEP_MS

    private companion object {
        const val KEEP_MS = 6 * 60 * 60 * 1000L
    }
}

/** [libraryId]'s number of titles (core `LibraryCount`) as last kept; null when it was never counted here. */
suspend fun DataCache.libraryCount(account: String, libraryId: String): KeptCount? =
    read(account, "library-count/$libraryId", KeptCount.serializer())

suspend fun DataCache.keepLibraryCount(account: String, libraryId: String, titles: Int, nowMs: Long) =
    write(account, "library-count/$libraryId", KeptCount(titles, nowMs), KeptCount.serializer())
