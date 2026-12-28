package dev.nitrate.testing

import dev.nitrate.android.writing.FadeInPages
import dev.nitrate.core.writing.FadeIn

/** Fade In's own files, by key, each with how often it has been saved. */
class FakeFadeIn : FadeInPages {
    val files = mutableMapOf<String, Triple<String, String, Int>>()
    val visits = mutableSetOf<String>()
    var downloads = 0
    var answer: FadeInPages.Fetched? = null
    override var open: String? = null
    var refuses: FadeInPages.Sent? = null
    var uploads = 0
    /** What someone does in Fade In between the script being fetched and sent. */
    var meanwhile: () -> Unit = {}
    override suspend fun send(account: String, key: String?, known: String?, name: String, file: ByteArray): FadeInPages.Sent {
        meanwhile()
        refuses?.let { return it }
        if (key != null && known != "${files.getValue(key).third}") return FadeInPages.Sent.Changed
        uploads++
        val at = key ?: "f=new"
        files[at] = Triple(name, FadeIn.import(file), (files[at]?.third ?: 0) + 1)
        return FadeInPages.Sent.Done(at, name, "${files.getValue(at).third}")
    }
    fun write(key: String, text: String, name: String = "Low Water") { files[key] = Triple(name, text, (files[key]?.third ?: 0) + 1); open = key; visits += key }
    override fun visited(account: String) = visits.toSet()
    override fun seen(account: String, key: String) { visits -= key }
    override suspend fun fetch(account: String, key: String, known: String?): FadeInPages.Fetched {
        answer?.let { return it }
        val (name, text, saves) = files[key] ?: return FadeInPages.Fetched.Missing
        if (known == "$saves") return FadeInPages.Fetched.Same
        downloads++
        return FadeInPages.Fetched.File(name, "$saves", FadeIn.export(text))
    }
}
