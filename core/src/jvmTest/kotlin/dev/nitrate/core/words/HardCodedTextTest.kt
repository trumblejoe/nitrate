package dev.nitrate.core.words

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * On-screen words live in strings files, never in code (CLAUDE.md "On-screen text lives in strings
 * files"): this fails on English written into the apps' or shared code where it would reach the
 * screen, so the apps stay translatable. Words go in the shared strings file (`words("key")` in shared
 * code), the phone's (`stringResource(Res.string.x)`) or the TV's (`stringResource(R.string.x)`); a
 * failure the user may read is a `WordsException`, never `error("A sentence")`.
 *
 * English on purpose (an internal fault only logs read, a file format, a name sent to the server)
 * says so on its line: `// English on purpose: <why>`. Licence texts (`OpenSource.kt`) are English.
 * The Companion's side is [CompanionRefusalsTest].
 */
class HardCodedTextTest {
    private val root = SharedStrings.file.parentFile.parentFile.parentFile.parentFile.parentFile.parentFile
    private val dirs = listOf(
        "core/src/commonMain", "app-core/src", "core-android/src/main", "tv/src/main", "mobile-ui/src", "show-views/src",
        "desktop/src/main", "ios-app/src", "mobile/src/main",
    )

    /** Names that are the same in every language. */
    private val names = setOf("Nitrate", "Chromecast", "Jellyfin", "Nitrate Companion")

    // A sentence or label: a capitalised word and at least one more.
    private val sentence = """"([A-Z][a-z']+(?: [A-Za-z'’,.:;!?()-]+)+)""""
    private val word = """"([A-Z][a-z]{2,}(?: [A-Za-z'’,.:;!?()-]+)*)""""
    private val patterns = listOf(
        Regex("""\b(?:Text|Button|TextButton|Label|Tab|Chip)\(\s*$word"""),
        Regex("""\b(?:text|label|title|subtitle|message|error|hint|placeholder|contentDescription|description|summary|detail|why|note|headline|supportingText)\s*=\s*$word"""),
        Regex("""\?:\s*$sentence"""),
        Regex("""\b(?:error|check|require|requireNotNull|checkNotNull)\(\s*$sentence"""),
        Regex("""\b(?:showToast|toast)\(\s*$sentence"""),
        Regex("""Toast\.makeText\([^,]+,\s*$sentence"""),
    )

    @Test fun noEnglishInCode() {
        val files = dirs.map { File(root, it) }.filter { it.exists() }
            .flatMap { d -> d.walkTopDown().filter { it.extension == "kt" && "test" !in it.path.lowercase().split(File.separatorChar) && !it.path.contains("Test${File.separator}") && it.name != "OpenSource.kt" }.toList() }
        assertTrue(files.size > 500, "read only ${files.size} source files under $root")
        val found = files
            .flatMap { f ->
                f.readLines().withIndex().flatMap { (i, line) ->
                    val t = line.trimStart()
                    if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") || "English on purpose" in line) emptyList()
                    else patterns.flatMap { p -> p.findAll(line).map { it.groupValues[1] }.toList() }
                        .filter { it !in names }
                        .map { "${f.relativeTo(root).invariantSeparatorsPath}:${i + 1}: \"$it\"" }
                }
            }
        assertTrue(
            found.isEmpty(),
            "English written into the code (put it in a strings file, or mark the line `// English on purpose: <why>`):\n" + found.joinToString("\n"),
        )
    }
}
