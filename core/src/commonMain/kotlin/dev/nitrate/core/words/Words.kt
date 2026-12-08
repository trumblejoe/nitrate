package dev.nitrate.core.words

/**
 * Words for the screen that shared code decides, as a code ([key]) and what goes into it ([args]):
 * shared code never writes English for the screen. Each app puts them into its language from the
 * shared strings file (app-core `composeResources/values/strings_shared.xml`, read with app-core
 * `Words.text()` in a composable and `Words.string()` elsewhere).
 *
 * [args] are names and numbers (from the server, the file or the user), more [Words] (put into words
 * first), a [Clock] or a [Weekday] (written the platform's way for the user's language). With a
 * [count] the entry is a plural (`<plurals>`), chosen by it. A [key] that's empty joins its [args]
 * as they are ([plain], [joined]).
 */
data class Words(val key: String, val args: List<Any> = emptyList(), val count: Int? = null) {
    companion object {
        /** Text that's already words (a library's name, a title): shown as it is, in every language. */
        fun plain(text: String) = Words("", listOf(text))

        /** Nothing to show. */
        val NONE = Words("", emptyList())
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

/** Several [Words] one after another, with [separator] between them (by default " · "). */
fun List<Words>.joined(separator: Words = words("words_dot")): Words =
    when (size) {
        0 -> Words.NONE
        1 -> first()
        else -> Words("", flatMapIndexed { i, w -> if (i == 0) listOf(w) else listOf(separator, w) })
    }

/** Names (or other words) as a list in a sentence: "Sam", "Sam and Tommy", "Frank, Tommy and Jane". */
fun listed(items: List<Any>): Words = when (items.size) {
    0 -> Words.NONE
    1 -> Words("", listOf(items[0]))
    2 -> words("words_list_pair", items[0], items[1])
    else -> words("words_list_more", items[0], listed(items.drop(1)))
}
