package dev.raven.core.jellyfin

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Answers are read into models away from the thread that asked ([unpacked]): asked from a screen, that
 * is the thread the app draws on. Every client's own `decode` must go by it.
 */
class AnswersReadAsideTest {
    @Test fun everyDecodeReadsAside() {
        val folder = listOf("src/commonMain", "core/src/commonMain").map { File(it, "kotlin/dev/raven/core/jellyfin") }.first { it.isDirectory }
        val decodes = folder.walk().filter { it.extension == "kt" }.flatMap { f -> f.readLines().filter { "HttpResponse.decode()" in it }.map { f.name to it } }.toList()
        assert(decodes.size > 5)
        assertEquals(emptyList<Pair<String, String>>(), decodes.filter { "unpacked()" !in it.second })
    }
}
