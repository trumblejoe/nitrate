package dev.nitrate.core.companion

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.words
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * What the Companion says, as words. It never sends the apps English to show: everything it says
 * is a `Said` (`{"Code": …, "Args": […], "English": …}` inside an answer, [SaidDto]) or, for a
 * refusal, its `Refusal` body (`{"Code": …, "Args": […], "Message": …}`). The code is the shared
 * strings' entry `srv_<code>` (the Companion's `Said.It` codes and those entries are kept in step by
 * `CompanionRefusalsTest`), its values go into the placeholders, and the English is shown where this
 * app's strings have no such entry (a Companion newer than the app). Other refusals read as the
 * server's own text: a problem's `detail`/`title`, a `message`, a JSON string, or short plain text.
 */
object CompanionSaid {
    private val json = Json { ignoreUnknownKeys = true }

    /** What [body] (a refusal's answer) says, or null when it says nothing usable. */
    fun said(body: String?): Words? {
        val text = body?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (text.startsWith("{") || text.startsWith("\"")) {
            return when (val e = runCatching { json.parseToJsonElement(text) }.getOrNull()) {
                is JsonObject -> of(e)
                is JsonPrimitive -> e.contentOrNull?.takeIf { it.isNotBlank() }?.let(Words::plain)
                else -> null
            }
        }
        return text.takeIf { it.length < 300 && !it.startsWith("<") && !it.startsWith("[") }?.let(Words::plain)
    }

    /** A refusal already read as JSON. */
    fun of(o: JsonObject): Words? {
        // Sentences that follow it (`Said.More`), each a Said; its English already holds them.
        val more = (o.ci("more") as? JsonArray).orEmpty().mapNotNull { m ->
            (m as? JsonObject)?.let { of(it.ci("code")?.text(), (it.ci("args") as? JsonArray)?.map { a -> a.text().orEmpty() }, it.ci("english")?.text()) }
        }
        val first = of(
            o.ci("code")?.text(),
            (o.ci("args") as? JsonArray)?.map { it.text().orEmpty() },
            (o.ci("message") ?: o.ci("detail") ?: o.ci("title"))?.text(),
            more = more.isNotEmpty(),
        ) ?: return null
        return if (more.isEmpty()) first else (listOf(first) + more).joined(words("words_space"))
    }

    /** A refusal from its parts ([code] and [args] for the apps, [english] for an app without the code); null when it says nothing. */
    fun of(code: String?, args: List<String>?, english: String?, more: Boolean = false): Words? {
        val said = english?.takeIf { it.isNotBlank() }
        val known = code?.takeIf { CODE.matches(it) } ?: return said?.let(Words::plain)
        // With sentences following, the English fallback would say them twice: the code's own only.
        return Words("srv_$known", args.orEmpty().map(::value), otherwise = if (more) null else said)
    }

    /** A value for a placeholder: "lang:jpn" is a language, named in the app's language; anything else as it is. */
    private fun value(arg: String): Any = if (arg.startsWith("lang:")) dev.nitrate.core.playback.languageName(arg.removePrefix("lang:")) else arg

    private val CODE = Regex("[a-z0-9_]+")

    private fun JsonObject.ci(name: String): JsonElement? = entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    private fun JsonElement.text(): String? = (this as? JsonPrimitive)?.contentOrNull
}

/** A `Said` inside a Companion answer (a clip's title, a note): its code, values and English. */
@kotlinx.serialization.Serializable
data class SaidDto(val code: String? = null, val english: String? = null, val args: List<String> = emptyList()) {
    /** As words: `srv_<code>`, or the English. */
    fun words(): Words = CompanionSaid.of(code, args, english) ?: Words.NONE
}

/** Several Saids in a row as one line ([separator] between them); null when there are none. */
fun List<SaidDto>.said(separator: Words = words("words_space")): Words? = takeIf { it.isNotEmpty() }?.map { it.words() }?.joined(separator)
