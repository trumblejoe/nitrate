package dev.nitrate.android.writing

import dev.nitrate.android.words.string
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.writing.FileUpdate
import dev.nitrate.core.writing.Fountain
import dev.nitrate.core.writing.Element
import dev.nitrate.core.writing.Scripts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Fade In Access's page on this device, as far as copying scripts from it goes; keys are core `FadeInAccess.key`s. */
interface FadeInPages {
    sealed interface Fetched {
        class File(val name: String, val stamp: String, val bytes: ByteArray) : Fetched
        /** Unchanged since the stamp given. */
        data object Same : Fetched
        data object SignedOut : Fetched
        data object Missing : Fetched
        /** Fade In hasn't confirmed it saved what was just written. */
        data object Unsaved : Fetched
        data object Failed : Fetched
    }

    /** The script open there now; null for the list of files, or when no page is. */
    val open: String?

    /** The scripts opened there since each was last [seen]: they may have changed. */
    fun visited(account: String): Set<String>
    fun seen(account: String, key: String)

    /** Has Fade In save, then downloads [key] with its own Download, unless it's still as [known] says. */
    suspend fun fetch(account: String, key: String, known: String?): Fetched
}

/**
 * Nitrate's copies of scripts in Fade In Access: each is paired with its script there the first time it's
 * brought in, and brought up to date from then on by a press, or on leaving Fade In.
 */
class FadeInCopies(private val store: WritingStore, private val pages: FadeInPages, private val scope: CoroutineScope, private val account: () -> String?) {
    sealed interface Outcome {
        /** The copy is up to date: [created], [updated], or it already was. */
        data class Ready(val id: String, val created: Boolean = false, val updated: Boolean = false) : Outcome
        /** The copy's editor has it open, or both changed: what's new waits in [WritingStore.waiting]. */
        data class Waiting(val id: String) : Outcome
        /** Never brought in, but the script here called [title] looks like the same one: [finish] with it, or as a new one. */
        class Which(val id: String, val title: Words, internal val key: String, internal val name: String, internal val stamp: String, internal val file: String) : Outcome
        data class Failed(val why: Words) : Outcome
    }

    /** What to tell the writer about a copy brought in; null while there's still something to choose. */
    fun said(outcome: Outcome): Words? = when (outcome) {
        is Outcome.Failed -> outcome.why
        is Outcome.Ready -> if (outcome.created) words("writing_fadein_created") else if (outcome.updated) words("writing_fadein_updated") else words("writing_fadein_same")
        else -> null
    }

    /** The copy of the script open in Fade In now, if it has one here. */
    fun copyOfOpen(): String? = pages.open?.let { key -> store.pairs.value.entries.filter { it.value.key == key }.maxByOrNull { it.value.broughtMs }?.key }

    private val busy = Mutex()
    private val _working = MutableStateFlow(false)
    /** A script is being brought in now. */
    val working: StateFlow<Boolean> = _working

    /** Brings the script open in Fade In into Nitrate. */
    suspend fun bringOpen(backup: Boolean): Outcome {
        val key = pages.open ?: return Outcome.Failed(words("writing_fadein_none_open"))
        return one { bring(key, backup) }
    }

    /** Finishes a [Outcome.Which]: into the script it named, or a [new] one. */
    suspend fun finish(which: Outcome.Which, new: Boolean, backup: Boolean): Outcome = one {
        if (new) create(which.key, which.name, which.stamp, which.file, backup) else into(which.id, which.key, which.name, which.stamp, which.file, backup)
    }

    /**
     * Fade In was left (for Nitrate's script, or altogether): the copies of the scripts opened there are brought up
     * to date in the background. One never brought in stays only in Fade In, and what fails is tried the next time.
     */
    fun left(backup: Boolean) {
        val a = account() ?: return
        scope.launch {
            one {
                val copied = store.pairs.value.values.map { it.key }.toSet()
                pages.visited(a).filter { it in copied }.forEach { bring(it, backup) }
            }
        }
    }

    private suspend fun <T> one(block: suspend () -> T): T = busy.withLock {
        _working.value = true
        try { block() } finally { _working.value = false }
    }

    private suspend fun bring(key: String, backup: Boolean): Outcome {
        val a = account() ?: return Outcome.Failed(words("writing_fadein_failed"))
        val (id, pair) = store.pairs.value.entries.filter { it.value.key == key }.maxByOrNull { it.value.broughtMs }?.toPair() ?: (null to null)
        return when (val got = pages.fetch(a, key, pair?.stamp)) {
            FadeInPages.Fetched.Same -> {
                pages.seen(a, key)
                if (id == null) Outcome.Failed(words("writing_fadein_failed")) else if (id in store.waiting.value) Outcome.Waiting(id) else Outcome.Ready(id)
            }
            FadeInPages.Fetched.SignedOut -> Outcome.Failed(words("writing_fadein_signed_out"))
            FadeInPages.Fetched.Missing -> Outcome.Failed(words("writing_fadein_missing"))
            FadeInPages.Fetched.Unsaved -> Outcome.Failed(words("writing_fadein_unsaved"))
            FadeInPages.Fetched.Failed -> Outcome.Failed(words("writing_fadein_failed"))
            is FadeInPages.Fetched.File -> {
                val file = withContext(Dispatchers.Default) { runCatching { Scripts.importText(got.bytes) }.getOrNull() } ?: return Outcome.Failed(words("writing_fadein_unreadable"))
                pages.seen(a, key)
                if (id != null) return into(id, key, got.name, got.stamp, file, backup)
                val like = withContext(Dispatchers.Default) {
                    store.docs.value.filter { it.id !in store.pairs.value }.map { it to FileUpdate.likeness(store.read(it.id), file) }.maxByOrNull { it.second }?.takeIf { it.second >= ALIKE }?.first
                }
                if (like != null) Outcome.Which(like.id, like.shownTitle, key, got.name, got.stamp, file) else create(key, got.name, got.stamp, file, backup)
            }
        }
    }

    private suspend fun create(key: String, name: String, stamp: String, file: String, backup: Boolean): Outcome {
        val id = store.create(titled(file, name))
        into(id, key, name, stamp, file, backup)
        return Outcome.Ready(id, created = true)
    }

    private suspend fun into(id: String, key: String, name: String, stamp: String, file: String, backup: Boolean): Outcome =
        when (store.receive(id, file, FadeInPair(key, name, dev.nitrate.android.nowMs(), stamp), words("writing_fadein_draft").string(), backup)) {
            WritingStore.Received.SAME -> Outcome.Ready(id)
            WritingStore.Received.UPDATED -> Outcome.Ready(id, updated = true)
            WritingStore.Received.WAITING, WritingStore.Received.REVIEW -> Outcome.Waiting(id)
        }

    companion object {
        /** Scripts with this much of the shorter one in common are taken for the same. */
        private const val ALIKE = 0.5f

        /** Where a copy stands, for the list of scripts: [at] is when the two were last together. */
        fun note(waiting: Boolean, changedHere: Boolean, at: String): Words = when {
            waiting -> words("writing_fadein_waiting")
            changedHere -> words("writing_fadein_changed", at)
            else -> words("writing_fadein_brought", at)
        }

        /** A file without a title page is called what it's called in Fade In. */
        internal fun titled(file: String, name: String): String =
            if (name.isBlank() || Fountain.classify(file).firstOrNull() == Element.TITLE_PAGE) file else "Title: $name\n\n" + file.trimStart('\n')
    }
}
