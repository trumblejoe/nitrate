package dev.nitrate.core.words

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Every code the code uses (`words("…")`) has its entry in the shared strings file, and every entry is used (the Companion's `srv_` ones by it: [CompanionRefusalsTest]). */
class SharedStringsTest {
    private val root = SharedStrings.file.parentFile.parentFile.parentFile.parentFile.parentFile.parentFile
    private val sources = listOf("core/src/commonMain", "app-core/src", "tv/src/main", "mobile-ui/src", "show-views/src", "core-android/src/main", "desktop/src/main", "ios-app/src", "mobile/src/main")
        .map { File(root, it) }.filter { it.exists() }
        .flatMap { d -> d.walkTopDown().filter { it.extension == "kt" }.toList() }

    private val used: Set<String> by lazy {
        val call = Regex("""\b(?:words|plural)\(\s*"([a-z0-9_]+)"""")
        // Code only: doc comments show examples.
        val code = { f: File -> f.readLines().filterNot { it.trimStart().let { l -> l.startsWith("*") || l.startsWith("/**") || l.startsWith("//") } }.joinToString("\n") }
        sources.flatMap { f -> call.findAll(code(f)).map { it.groupValues[1] }.toList() }.toSet()
    }

    @Test fun everyCodeHasWords() {
        val missing = used - SharedStrings.entries.keys - SharedStrings.plurals.keys
        assertTrue(missing.isEmpty(), "strings_shared.xml is missing: ${missing.sorted()}")
    }

    @Test fun everyEntryIsUsed() {
        // srv_ entries are the Companion's codes (CompanionRefusalsTest).
        val unused = (SharedStrings.entries.keys + SharedStrings.plurals.keys - used).filterNot { it.startsWith("srv_") }
        assertTrue(unused.isEmpty(), "strings_shared.xml has entries nothing uses: ${unused.sorted()}")
    }

    @Test fun placeholdersAreNumbered() {
        val bare = SharedStrings.entries.filterValues { Regex("""%[sd]""").containsMatchIn(it) }.keys
        assertTrue(bare.isEmpty(), "use %1\$s / %1\$d, never bare %s: $bare")
    }
}
