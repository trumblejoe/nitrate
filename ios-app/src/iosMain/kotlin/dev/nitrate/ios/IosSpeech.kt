package dev.nitrate.ios

import dev.nitrate.android.writing.Speech
import dev.nitrate.android.writing.Voice
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.languageCode
import platform.darwin.NSObject
import kotlin.coroutines.resume

/** Apple's speech synthesizer for table reads. */
@OptIn(ExperimentalForeignApi::class)
class IosSpeech : Speech {
    private val synth = AVSpeechSynthesizer()
    private var finish: ((Boolean) -> Unit)? = null

    private val delegate = object : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        @kotlinx.cinterop.ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) {
            finish?.invoke(true); finish = null
        }

        @kotlinx.cinterop.ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didCancelSpeechUtterance: AVSpeechUtterance) {
            finish?.invoke(false); finish = null
        }
    }

    init {
        synth.delegate = delegate
    }

    override suspend fun voices(): List<Voice> {
        val language = NSLocale.currentLocale.languageCode
        return AVSpeechSynthesisVoice.speechVoices().filterIsInstance<AVSpeechSynthesisVoice>()
            .map { Voice(it.identifier, it.name, it.language) }
            .sortedWith(compareBy({ !it.language.startsWith(language) }, { it.language }, { it.name }))
    }

    override suspend fun say(text: String, voice: String?, rate: Float): Boolean = suspendCancellableCoroutine { c ->
        val u = AVSpeechUtterance(string = text)
        voice?.let { AVSpeechSynthesisVoice.voiceWithIdentifier(it) }?.let { u.voice = it }
        u.rate = (AVSpeechUtteranceDefaultSpeechRate * rate).coerceIn(0f, 1f)
        finish?.invoke(false)
        finish = { ok -> if (c.isActive) c.resume(ok) }
        c.invokeOnCancellation { synth.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate) }
        synth.speakUtterance(u)
    }

    override fun stop() {
        synth.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
    }
}
