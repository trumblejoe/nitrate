package dev.nitrate.core.words

import java.io.File
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

/**
 * The shared strings file read straight from app-core (core can't use Compose resources), so core's
 * tests can still say what a screen would show: `assertEquals("Direct play", w.english())`.
 */
object SharedStrings {
    val file: File = listOf("../app-core", "app-core").map { File(it, "src/commonMain/composeResources/values/strings_shared.xml") }.first { it.exists() }

    private fun unescape(s: String) = s.replace("\n", "\n").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")

    /** Every `<string>`, by name. */
    val entries: Map<String, String> by lazy {
        Regex("""<string name="([a-z0-9_]+)">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(file.readText()).associate { m -> m.groupValues[1] to unescape(m.groupValues[2]) }
    }

    /** Every `<plurals>`, by name: its forms by quantity ("one", "other"). */
    val plurals: Map<String, Map<String, String>> by lazy {
        Regex("""<plurals name="([a-z0-9_]+)">(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL).findAll(file.readText()).associate { m ->
            m.groupValues[1] to Regex("""<item quantity="([a-z]+)">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL).findAll(m.groupValues[2]).associate { it.groupValues[1] to unescape(it.groupValues[2]) }
        }
    }
}

/** [this] as the English apps would show it (US English: "7:00 PM", "Thursday"). */
fun Words.english(): String {
    val parts = args.map { arg ->
        when (arg) {
            is Words -> arg.english()
            is Clock -> LocalTime.of(arg.hour, arg.minute).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.US)).replace(' ', ' ')
            is Weekday -> DayOfWeek.of(if (arg.day.mod(7) == 0) 7 else arg.day.mod(7)).getDisplayName(if (arg.short) TextStyle.SHORT else TextStyle.FULL, Locale.US)
            else -> arg.toString()
        }
    }
    if (key.isEmpty()) return parts.joinToString("")
    val pattern = count?.let { n ->
        val forms = SharedStrings.plurals[key] ?: error("strings_shared.xml has no plurals \"$key\"")
        (if (n == 1) forms["one"] else null) ?: forms["other"] ?: error("\"$key\" has no form for $n")
    } ?: SharedStrings.entries[key] ?: error("strings_shared.xml has no \"$key\"")
    return Regex("""%(\d+)\$[sd]""").replace(pattern) { m -> parts.getOrNull(m.groupValues[1].toInt() - 1) ?: error("\"$key\" wants argument ${m.groupValues[1]}; given $parts") }
}

/** Each, in English. */
@JvmName("englishAll")
fun List<Words>.english(): List<String> = map { it.english() }

/** Both, in English. */
@JvmName("englishPair")
fun Pair<Words, Words>.english(): Pair<String, String> = first.english() to second.english()

/** `assertEquals("Watched", words)`: [actual] in English against [expected] (imported beside kotlin.test's). */
fun assertEquals(expected: String?, actual: Words?, message: String? = null) = kotlin.test.assertEquals(expected, actual?.english(), message)

/** `assertEquals(listOf("Join", "Not now"), choices.map { it.label })`, in English. */
@JvmName("assertEqualsAll")
fun assertEquals(expected: List<String?>, actual: List<Words?>, message: String? = null) = kotlin.test.assertEquals(expected, actual.map { it?.english() }, message)
