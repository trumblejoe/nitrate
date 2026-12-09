package dev.nitrate.core.words

import dev.nitrate.core.companion.CompanionSaid
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Companion's refusals and the apps' words for them agree: every code it sends (`Said.It("code"`,
 * and the shell's `Refused("code"`) has its `srv_<code>` entry in the shared strings file, every
 * `srv_` entry is a code it sends, each entry's English is the Companion's where that's a plain
 * sentence, and [CompanionSaid] reads its answers.
 */
class CompanionRefusalsTest {
    private val companion = File(SharedStrings.file.parentFile.parentFile.parentFile.parentFile.parentFile.parentFile, "companion")
    private val call = Regex("""(?:Said\.It|Refused)\(\s*"([a-z0-9_]+)",\s*"((?:[^"\\]|\\.)*)"\s*([,)])""")
    private val anyCall = Regex("""(?:Said\.It|Refused)\(\s*"([a-z0-9_]+)"""")

    private val sources by lazy {
        companion.walkTopDown()
            .filter { it.extension == "cs" && it.path.split(File.separatorChar).none { p -> p == "obj" || p == "bin" || p.endsWith(".Tests") } }
            .map { it.readText() }.toList()
    }

    private val sent: Set<String> by lazy { sources.flatMap { s -> anyCall.findAll(s).map { it.groupValues[1] }.toList() }.toSet() }

    private val entries get() = SharedStrings.entries.filterKeys { it.startsWith("srv_") }.mapKeys { it.key.removePrefix("srv_") }

    @Test fun everyCodeHasWords() {
        assertTrue(sent.size > 100, "found only ${sent.size} codes in $companion")
        val missing = sent - entries.keys
        assertTrue(missing.isEmpty(), "strings_shared.xml is missing srv_ entries for: ${missing.sorted()}")
    }

    @Test fun everyEntryIsSent() {
        val unused = entries.keys - sent
        assertTrue(unused.isEmpty(), "strings_shared.xml has srv_ entries the Companion never sends: ${unused.sorted()}")
    }

    @Test fun plainSentencesMatchTheCompanions() {
        val wrong = sources.flatMap { s -> call.findAll(s).toList() }
            .filter { it.groupValues[3] == ")" }
            .mapNotNull { m ->
                val english = m.groupValues[2].replace("\\\"", "\"")
                val said = entries[m.groupValues[1]]
                if (said != english) "${m.groupValues[1]}: Companion \"$english\", strings \"$said\"" else null
            }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test fun noRefusalIsPlainEnglish() {
        val literal = listOf(
            Regex("""\b(?:BadRequest|NotFound|Conflict|Unauthorized|UnprocessableEntity|Problem)\(\s*\$?""""),
            Regex("""\bStatusCode\(\s*[^,()]+,\s*\$?""""),
            Regex("""\bnew SsoPoll\([^,()]+,\s*\$?""""),
        )
        val found = sources.flatMap { s -> s.lines().filter { l -> literal.any { it.containsMatchIn(l) } && !l.trimStart().startsWith("//") }.map { it.trim() } }
        assertTrue(found.isEmpty(), "Refusals the apps can't translate (answer with Said.It(\"code\", \"English\").Body):\n" + found.joinToString("\n"))
    }

    @Test fun saidInsideAnAnswerReadsAsItsCode() {
        val json = """{"Code":"clip_hdr10","English":"HDR10 · 4K","Args":[]}"""
        val said = dev.nitrate.core.jellyfin.JellyfinJson.decodeFromString<dev.nitrate.core.companion.SaidDto>(json).words()
        assertEquals("srv_clip_hdr10", said.key)
        assertEquals("HDR10 · 4K", said.otherwise)
    }

    @Test fun sentencesThatFollowAndLanguagesAreWorded() {
        val body = """{"Code":"trackfix_no_signs_found","Args":[],"Message":"No signs… The audio was not listened to.","More":[{"Code":"pick_note_not_listened","English":"The audio was not listened to.","Args":[]}]}"""
        assertEquals("No signs, songs or lines in another language could be identified for this audio. The audio was not listened to.", CompanionSaid.said(body)!!.english())
        val lang = """{"Code":"trackfix_forced_no_audio","Args":["lang:jpn"],"Message":"This title has no Japanese audio track…"}"""
        assertTrue(CompanionSaid.said(lang)!!.english().startsWith("This title has no Japanese audio track"))
    }

    @Test fun refusalsReadAsTheirCode() {
        val w = CompanionSaid.said("""{"Code":"partner_already_in_group","Args":["Sam"],"Message":"Sam is already in this group."}""")
        assertEquals("Sam is already in this group.", w?.english())
        assertEquals("Sam is already in this group.", w?.otherwise)
        // A code this app doesn't know falls back to the English it was sent.
        assertEquals(Words("srv_from_a_newer_companion", emptyList(), otherwise = "Something new."), CompanionSaid.said("""{"code":"from_a_newer_companion","args":[],"message":"Something new."}"""))
        // Other answers read as the server's own text.
        assertEquals(Words.plain("No such group."), CompanionSaid.said("\"No such group.\""))
        assertEquals(Words.plain("Gone."), CompanionSaid.said("""{"title":"Not Found","detail":"Gone."}""".replace("\"title\":\"Not Found\",", "")))
        assertEquals(Words.plain("Plain words"), CompanionSaid.said("Plain words"))
        assertNull(CompanionSaid.said(""))
        assertNull(CompanionSaid.said("<html>error</html>"))
    }
}
