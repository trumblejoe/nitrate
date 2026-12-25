package dev.nitrate.core.words

/**
 * Words for the screen that shared code decides, as a code ([key]) and what goes into it ([args]):
 * shared code never writes English for the screen. Each app puts them into its language from the
 * shared strings file (app-core `composeResources/values/strings_shared.xml`, read with app-core
 * `Words.text()` in a composable and `Words.string()` elsewhere).
 *
 * [args] are names and numbers (from the server, the file or the user), more [Words] (put into words
 * first), a [Clock], a [Weekday] or a [DayDate] (written the platform's way for the user's language). With a
 * [count] the entry is a plural (`<plurals>`), chosen by it. A [key] that's empty joins its [args]
 * as they are ([plain], [joined]). [otherwise] is shown where the strings file has no [key] (words
 * whose code came from elsewhere: the Companion's refusals, `srv_` entries, from a newer Companion).
 * They can be stored as JSON ([WordsSerializer]).
 */
@kotlinx.serialization.Serializable(with = WordsSerializer::class)
data class Words(val key: String, val args: List<Any> = emptyList(), val count: Int? = null, val otherwise: String? = null) {
    companion object {
        /** Text that's already words (a library's name, a title): shown as it is, in every language. */
        fun plain(text: String) = Words("", listOf(text))

        /** Nothing to show. */
        val NONE = Words("", emptyList())

        /** [x] as words: itself when it's [Words] already, else shown as it is (a name, a number, a codec). */
        fun of(x: Any): Words = x as? Words ?: Words("", listOf(x))
    }
}

/** `words("details_runtime", minutes)`: the shared strings file's entry [key] with [args] in its placeholders. */
fun words(key: String, vararg args: Any): Words = Words(key, args.toList())

/** `plural("partners_episodes", n, n)`: the shared file's `<plurals>` [key], the form for [count], with [args]. */
fun plural(key: String, count: Int, vararg args: Any): Words = Words(key, args.toList(), count)

/** A time of day, written as the user's language and settings write it ("7 PM", "19:00"). */
data class Clock(val hour: Int, val minute: Int)

/** A day of the week (0 = Sunday), written in the user's language, in full or [short] ("Thursday", "Thu"). */
data class Weekday(val day: Int, val short: Boolean = false)

/** A day ([epochDay]: days since 1 January 1970), written the platform's way for the user's language with its weekday: "Tuesday 12 October", and its year when that isn't this one. */
data class DayDate(val epochDay: Long, val short: Boolean = false)

/** Several [Words] one after another, with [separator] between them (by default " · "). */
fun List<Words>.joined(separator: Words = words("words_dot")): Words =
    when (size) {
        0 -> Words.NONE
        1 -> first()
        else -> Words("", flatMapIndexed { i, w -> if (i == 0) listOf(w) else listOf(separator, w) })
    }

/**
 * These words followed directly by [other]. Only for pieces that can't be one sentence (a clause
 * added when something applies): whole sentences in the strings file are preferred, since word order
 * differs between languages.
 */
operator fun Words.plus(other: Words): Words = Words("", listOf(this, other))

/** The words as a code ("devplays_tv_showed(HDR10)"), the same in every language: for keys that must not change with the language. */
fun Words.code(): String = if (args.isEmpty()) key else key + args.joinToString(",", "(", ")") { if (it is Words) it.code() else it.toString() }

/** Whether [text] is among the values in these words (a name, a codec), at any depth; the words of the entries themselves aren't searched. */
fun Words.mentions(text: String): Boolean = args.any { if (it is Words) it.mentions(text) else text in it.toString() }

/** Words and plain values (names, numbers, codecs) one after another, with [separator] between them. */
@kotlin.jvm.JvmName("joinedAll")
fun List<Any>.joinedAll(separator: Words = words("words_dot")): Words = map { Words.of(it) }.joined(separator)

/** Names (or other words) as a list in a sentence: "Sam", "Sam and Tommy", "Frank, Tommy and Jane". */
fun listed(items: List<Any>): Words = when (items.size) {
    0 -> Words.NONE
    1 -> Words("", listOf(items[0]))
    2 -> words("words_list_pair", items[0], items[1])
    else -> words("words_list_more", items[0], listed(items.drop(1)))
}

/** Whether these words say nothing (no key, and only blank text inside). */
val Words.isBlank: Boolean get() = key.isEmpty() && args.all { if (it is Words) it.isBlank else it.toString().isBlank() }

/** A failure whose [words] say why, for the user; its message is their [code] (for logs). Apps show it with `said()`. */
open class WordsException(val words: Words) : Exception(words.code())
