package dev.nitrate.core.pages

/**
 * A long list of choices kept short: the [recommended] ones first and the [current] one, the rest of
 * [all] only once [everything] is asked for (a press on More, in their own order). Nothing is taken
 * away, and the order stays put as More opens, except that [current] joins its own place in the rest.
 */
fun <T> shortList(all: List<T>, recommended: List<T>, current: T?, everything: Boolean): List<T> =
    recommended.filter { it in all } + all.filter { it !in recommended && (everything || it == current) }
