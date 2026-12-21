package dev.nitrate.android.writing

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** Android's text-to-speech for table reads: started the first time it's needed, voices that work without the network. */
class AndroidSpeech(context: Context) : Speech {
    private val app = context.applicationContext
    private val lock = Mutex()
    private var tts: TextToSpeech? = null
    private var ready: CompletableDeferred<Boolean>? = null
    private val waiting = ConcurrentHashMap<String, (Boolean) -> Unit>()

    private suspend fun engine(): TextToSpeech? = lock.withLock {
        tts?.let { if (ready?.await() == true) return it }
        val done = CompletableDeferred<Boolean>()
        ready = done
        val t = TextToSpeech(app) { status -> done.complete(status == TextToSpeech.SUCCESS) }
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit
            override fun onDone(utteranceId: String) { waiting.remove(utteranceId)?.invoke(true) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) { waiting.remove(utteranceId)?.invoke(false) }
            override fun onError(utteranceId: String, errorCode: Int) { waiting.remove(utteranceId)?.invoke(false) }
            override fun onStop(utteranceId: String, interrupted: Boolean) { waiting.remove(utteranceId)?.invoke(false) }
        })
        tts = t
        if (done.await()) t else { t.shutdown(); tts = null; null }
    }

    override suspend fun voices(): List<Voice> {
        val t = engine() ?: return emptyList()
        val language = Locale.getDefault().language
        return runCatching { t.voices.orEmpty() }.getOrDefault(emptySet())
            .filter { !it.isNetworkConnectionRequired && it.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true }
            .sortedWith(compareBy({ it.locale.language != language }, { it.locale.toLanguageTag() }, { it.name }))
            .map { Voice(it.name, it.name, it.locale.toLanguageTag()) }
    }

    override suspend fun say(text: String, voice: String?, rate: Float): Boolean {
        val t = engine() ?: return false
        if (voice != null) t.voices?.firstOrNull { it.name == voice }?.let { t.voice = it }
        t.setSpeechRate(rate)
        val id = UUID.randomUUID().toString()
        return suspendCancellableCoroutine { c ->
            waiting[id] = { ok -> if (c.isActive) c.resume(ok) }
            c.invokeOnCancellation { waiting.remove(id); t.stop() }
            if (t.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id) != TextToSpeech.SUCCESS) waiting.remove(id)?.invoke(false)
        }
    }

    override fun stop() { tts?.stop() }
}
