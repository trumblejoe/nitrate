package dev.nitrate.android.words

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import dev.nitrate.app.words.res.Res
import dev.nitrate.app.words.res.allPluralStringResources
import dev.nitrate.app.words.res.allStringResources
import dev.nitrate.core.words.Clock
import dev.nitrate.core.words.Weekday
import dev.nitrate.core.words.Words
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** [this] in the app's language, from the shared strings file (core `Words`); the code itself if the file has no such entry. */
@Composable
fun Words.text(): String {
    val parts = args.map { arg -> if (arg is Words) arg.text() else written(arg) }
    if (key.isEmpty()) return parts.joinToString("")
    count?.let { n -> return Res.allPluralStringResources[key]?.let { pluralStringResource(it, n, *parts.toTypedArray()) } ?: key }
    val entry = Res.allStringResources[key] ?: return key
    return stringResource(entry, *parts.toTypedArray())
}

/** [text] outside a composable (notifications, the clipboard, what's sent to another device). */
suspend fun Words.string(): String {
    val parts = args.map { arg -> if (arg is Words) arg.string() else written(arg) }
    if (key.isEmpty()) return parts.joinToString("")
    count?.let { n -> return Res.allPluralStringResources[key]?.let { getPluralString(it, n, *parts.toTypedArray()) } ?: key }
    val entry = Res.allStringResources[key] ?: return key
    return getString(entry, *parts.toTypedArray())
}

/** A [Clock] or [Weekday] the platform's way for the user's language; anything else as it is. */
private fun written(arg: Any): Any = when (arg) {
    is Clock -> clockText(arg.hour, arg.minute)
    is Weekday -> weekdayText(arg.day, arg.short)
    else -> arg
}

/** A time of day as the user's language and settings write it ("7:00 PM", "19:00"). */
expect fun clockText(hour: Int, minute: Int): String

/** A day of the week (0 = Sunday) in the user's language, in full or short. */
expect fun weekdayText(day: Int, short: Boolean): String

/**
 * A lookup of [all] in the app's language, for matching what someone types (settings search): read
 * once, off the main thread; words not read yet (the first moments) give nothing.
 */
@Composable
fun rememberWritten(all: List<Words>): (Words) -> String {
    val said by produceState(emptyMap<Words, String>(), all) { value = all.associateWith { it.string() } }
    return remember(said) { { w: Words -> said[w].orEmpty() } }
}
