package dev.nitrate.android.writing

import dev.nitrate.android.words.string
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.writing.FadeIn
import dev.nitrate.core.writing.FadeInAccess
import dev.nitrate.core.writing.FadeInPatch
import dev.nitrate.core.writing.FileUpdate
import dev.nitrate.core.writing.Fountain
import dev.nitrate.core.writing.Element
import dev.nitrate.core.writing.Scripts
import dev.nitrate.core.writing.story.Outline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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

    sealed interface Sent {
        /** Fade In has it, as its script [key]. */
        class Done(val key: String, val name: String, val stamp: String) : Sent
        /** Changed there since [send] was told how it was: nothing was sent. */
        data object Changed : Sent
        data object SignedOut : Sent
        data object Missing : Sent
        /** Locked or shared there: nothing was sent. */
        data object Locked : Sent
        /** Fade In said no, in its own words. */
        class Refused(val why: String) : Sent
        /** Nothing was sent. */
        data object Failed : Sent
        /** Handed to Fade In, which never said it has it. */
        data object Unsure : Sent
    }

    /** The script open there now; null for the list of files, or when no page is. */
    val open: String?

    /** The scripts opened there since each was last [seen]: they may have changed. */
    fun visited(account: String): Set<String>
    fun seen(account: String, key: String)

    /** Has Fade In save, then downloads [key] with its own Download, unless it's still as [known] says. */
    suspend fun fetch(account: String, key: String, known: String?): Fetched

    /**
     * Puts [file] over the script [key] with Fade In's own upload, which keeps the one before as a version, as long as
     * it's still as [known] says; or in its list as a new script called [name], with no [key].
     */
    suspend fun send(account: String, key: String?, known: String?, name: String, file: ByteArray): Sent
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
        /** Fade In has what's written here; with [same], it had it already. */
        data class Sent(val same: Boolean = false) : Outcome
        /** Nothing was sent, for the reason [why]: the writer may [send] it as a new script instead. */
        data class AsNew(val id: String, val why: Words) : Outcome
    }

    /** What to tell the writer about a copy brought in; null while there's still something to choose. */
    fun said(outcome: Outcome): Words? = when (outcome) {
        is Outcome.Failed -> outcome.why
        is Outcome.Sent -> if (outcome.same) words("writing_fadein_same") else words("writing_fadein_sent")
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

    private val _sending = MutableStateFlow<String?>(null)
    /** The script being sent to Fade In now. */
    val sending: StateFlow<String?> = _sending

    /**
     * Sends a script, as last saved here, to Fade In: into its own file there, where only what was changed here is
     * touched, or with [asNew] as a new one. What's new in Fade In is brought in first, so when both changed the same
     * passage it's [Outcome.Waiting] and nothing is sent. It carries on when the page that asked has gone.
     */
    suspend fun send(id: String, backup: Boolean, asNew: Boolean = false): Outcome {
        if (_sending.value != null) return Outcome.Failed(words("writing_fadein_sending_other"))
        _sending.value = id
        return scope.async { try { one { put(id, backup, asNew) } } finally { _sending.value = null } }.await()
    }

    private suspend fun put(id: String, backup: Boolean, asNew: Boolean): Outcome {
        val a = account() ?: return Outcome.Failed(words("writing_fadein_send_failed"))
        if (Outline.stripMarkers(store.read(id)).isBlank()) return Outcome.Failed(words("writing_fadein_empty"))
        if (asNew) return putNew(a, id, backup)
        repeat(TRIES) {
            val pair = store.pairs.value[id] ?: return Outcome.AsNew(id, words("writing_fadein_new_why"))
            if (id in store.waiting.value) return Outcome.Waiting(id)
            val got = when (val f = pages.fetch(a, pair.key, null)) {
                is FadeInPages.Fetched.File -> f
                FadeInPages.Fetched.SignedOut -> return Outcome.Failed(words("writing_fadein_signed_out"))
                FadeInPages.Fetched.Missing -> return Outcome.AsNew(id, words("writing_fadein_gone_why"))
                FadeInPages.Fetched.Unsaved -> return Outcome.Failed(words("writing_fadein_unsaved"))
                FadeInPages.Fetched.Same, FadeInPages.Fetched.Failed -> return Outcome.Failed(words("writing_fadein_send_failed"))
            }
            val file = withContext(Dispatchers.Default) { runCatching { Scripts.importText(got.bytes) }.getOrNull() } ?: return Outcome.Failed(words("writing_fadein_unreadable"))
            val base = store.lastExchanged(id)
            into(id, pair.key, got.name, got.stamp, file, backup).let { if (it is Outcome.Waiting) return it }
            val text = store.read(id)
            val bytes = withContext(Dispatchers.Default) { FadeInPatch.apply(got.bytes, text, base, got.name) } ?: return Outcome.AsNew(id, words("writing_fadein_unsafe_why"))
            val same = bytes === got.bytes
            when (val sent = if (same) FadeInPages.Sent.Done(pair.key, got.name, got.stamp) else pages.send(a, pair.key, got.stamp, got.name, bytes)) {
                is FadeInPages.Sent.Done -> return done(id, text, sent, same, backup)
                FadeInPages.Sent.Changed -> Unit // Written in there meanwhile: what's new comes in first.
                FadeInPages.Sent.Missing -> return Outcome.AsNew(id, words("writing_fadein_gone_why"))
                FadeInPages.Sent.Locked -> return Outcome.AsNew(id, words("writing_fadein_locked_why"))
                else -> return Outcome.Failed(why(sent))
            }
        }
        return Outcome.Failed(words("writing_fadein_send_failed"))
    }

    private suspend fun putNew(a: String, id: String, backup: Boolean): Outcome {
        val text = store.read(id)
        val name = FadeInAccess.fileName(Scripts.titleOf(Outline.stripMarkers(text)).orEmpty())
        val bytes = withContext(Dispatchers.Default) { FadeIn.export(text, FadeIn.ACCESS_VERSION) }
        return when (val sent = pages.send(a, null, null, name, bytes)) {
            is FadeInPages.Sent.Done -> done(id, text, sent, same = false, backup)
            else -> Outcome.Failed(why(sent))
        }
    }

    private suspend fun done(id: String, text: String, sent: FadeInPages.Sent.Done, same: Boolean, backup: Boolean): Outcome {
        store.sent(id, text, FadeInPair(sent.key, sent.name, dev.nitrate.android.nowMs(), sent.stamp), backup)
        return Outcome.Sent(same)
    }

    private fun why(sent: FadeInPages.Sent): Words = when (sent) {
        FadeInPages.Sent.SignedOut -> words("writing_fadein_signed_out")
        FadeInPages.Sent.Unsure -> words("writing_fadein_send_unsure")
        is FadeInPages.Sent.Refused -> if (sent.why.isBlank()) words("writing_fadein_send_failed") else words("writing_fadein_refused", Words.plain(sent.why))
        else -> words("writing_fadein_send_failed")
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

        /** How often a script that keeps changing in Fade In is fetched again before giving up. */
        private const val TRIES = 3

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
