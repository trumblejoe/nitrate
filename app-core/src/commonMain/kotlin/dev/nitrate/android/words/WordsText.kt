package dev.nitrate.android.words

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import dev.nitrate.app.words.res.Res
import dev.nitrate.app.words.res.allPluralStringResources
import dev.nitrate.app.words.res.allStringResources
import dev.nitrate.core.words.Clock
import dev.nitrate.core.words.DayDate
import dev.nitrate.core.words.Weekday
import dev.nitrate.core.words.Words
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** [this] in the app's language, from the shared strings file (core `Words`); else its `otherwise`, else the code itself. */
@Composable
fun Words.text(): String {
    val parts = args.map { arg -> if (arg is Words) arg.text() else written(arg) }
    if (key.isEmpty()) return parts.joinToString("")
    count?.let { n -> return Res.allPluralStringResources[key]?.let { pluralStringResource(it, n, *parts.toTypedArray()) } ?: otherwise ?: key }
    val entry = Res.allStringResources[key] ?: return otherwise ?: key
    return stringResource(entry, *parts.toTypedArray())
}

/** [text] outside a composable (notifications, the clipboard, what's sent to another device). */
suspend fun Words.string(): String {
    val parts = args.map { arg -> if (arg is Words) arg.string() else written(arg) }
    if (key.isEmpty()) return parts.joinToString("")
    count?.let { n -> return Res.allPluralStringResources[key]?.let { getPluralString(it, n, *parts.toTypedArray()) } ?: otherwise ?: key }
    val entry = Res.allStringResources[key] ?: return otherwise ?: key
    return getString(entry, *parts.toTypedArray())
}

/** A [Clock], [Weekday] or [DayDate] the platform's way for the user's language; anything else as it is. */
private fun written(arg: Any): Any = when (arg) {
    is Clock -> clockText(arg.hour, arg.minute)
    is Weekday -> weekdayText(arg.day, arg.short)
    is DayDate -> dateText(arg.epochDay, arg.short)
    else -> arg
}

/** A time of day as the user's language and settings write it ("7:00 PM", "19:00"). */
expect fun clockText(hour: Int, minute: Int): String

/** A day of the week (0 = Sunday) in the user's language, in full or short. */
expect fun weekdayText(day: Int, short: Boolean): String

/** A day (since 1 January 1970) with its weekday in the user's language ("Tuesday 12 October"), and its year when that isn't this one. */
expect fun dateText(epochDay: Long, short: Boolean): String

/**
 * A lookup of [all] in the app's language, for matching what someone types (settings search): read
 * once, off the main thread; words not read yet (the first moments) give nothing.
 */
@Composable
fun rememberWritten(all: List<Words>): (Words) -> String {
    val said by produceState(emptyMap<Words, String>(), all) { value = all.associateWith { it.string() } }
    return remember(said) { { w: Words -> said[w].orEmpty() } }
}

/**
 * Words written outside composition (a lambda a shared view calls while it draws), from the templates
 * of [keys] read once off the main thread; words of another key, or before the templates are read,
 * come out empty. Plurals are not read here: use [text] or [string] for those.
 */
@Composable
fun rememberSay(vararg keys: String): (Words) -> String {
    val list = keys.toList()
    val templates by produceState(emptyMap<String, String>(), list) {
        value = list.mapNotNull { k -> Res.allStringResources[k]?.let { k to getString(it) } }.toMap()
    }
    return remember(templates) { { w: Words -> w.fill(templates) } }
}

private val PLACEHOLDER = Regex("%(\\d+)\\$[sd]")

private fun Words.fill(templates: Map<String, String>): String {
    val parts = args.map { arg -> if (arg is Words) arg.fill(templates) else written(arg).toString() }
    if (key.isEmpty()) return parts.joinToString("")
    if (count != null) return ""
    val template = templates[key] ?: return otherwise.orEmpty()
    return PLACEHOLDER.replace(template) { m -> parts.getOrNull(m.groupValues[1].toInt() - 1) ?: m.value }
}

/** What a failure says to the user: its words when it carries them ([dev.nitrate.core.words.WordsException]), else its message. */
suspend fun Throwable.said(): String? = (this as? dev.nitrate.core.words.WordsException)?.words?.string() ?: message

/** [said] where a composable shows it. */
@androidx.compose.runtime.Composable
fun Throwable.saidText(): String? = (this as? dev.nitrate.core.words.WordsException)?.words?.text() ?: message
