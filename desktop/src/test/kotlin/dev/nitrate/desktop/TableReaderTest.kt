package dev.nitrate.desktop

import dev.nitrate.android.writing.Reader
import dev.nitrate.android.writing.ReadingLink
import dev.nitrate.android.writing.Speech
import dev.nitrate.android.writing.TableReader
import dev.nitrate.android.writing.Voice
import dev.nitrate.core.writing.ReadingPresence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** The table read's logic (app-core `TableReader`), run on the desktop's JVM with a fake voice. */
class TableReaderTest {
    private val script = "INT. ROOM - DAY\n\nMaya sits.\n\nMAYA\nHello.\n\nBEN\nHi.\n\nMAYA\nBye."

    private class FakeSpeech : Speech {
        val said: MutableList<Pair<String, String?>> = Collections.synchronizedList(mutableListOf())
        override suspend fun voices() = listOf(Voice("n", "Narrator", "en"), Voice("a", "A", "en"), Voice("b", "B", "en"))
        override suspend fun say(text: String, voice: String?, rate: Float): Boolean { said += text to voice; delay(5); return true }
        override fun stop() = Unit
    }

    private class FakeLink(override val selfId: String) : ReadingLink {
        override val readers = MutableStateFlow<List<Reader>>(emptyList())
        val shared = MutableStateFlow<ReadingPresence?>(null)
        override fun share(reading: ReadingPresence?) { shared.value = reading }
    }

    private suspend fun until(what: () -> Boolean) = withTimeout(5_000) { while (!what()) delay(5) }

    @Test
    fun `alone, every line is read in its voice`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val speech = FakeSpeech()
        val reader = TableReader(speech, scope)
        reader.prepare()
        until { reader.state.value.voices.isNotEmpty() }
        reader.setScript(script)
        reader.play()
        until { !reader.state.value.playing }
        assertEquals(listOf("Interior. ROOM. DAY", "Maya sits.", "Hello.", "Hi.", "Bye."), speech.said.map { it.first })
        // The narrator keeps its own voice; the characters share the others.
        assertEquals(listOf("n", "n", "a", "b", "a"), speech.said.map { it.second })
        scope.cancel()
    }

    @Test
    fun `alone, a part of your own waits for you and the narrator can be left out`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val speech = FakeSpeech()
        val reader = TableReader(speech, scope)
        reader.prepare()
        until { reader.state.value.voices.isNotEmpty() }
        reader.setScript(script)
        reader.setNarrator(false)
        reader.takePart("MAYA", true)
        reader.play()
        until { reader.state.value.yourLine }
        assertEquals(2, reader.state.value.line)
        reader.doneMyLine()
        until { reader.state.value.yourLine && reader.state.value.line == 4 }
        assertEquals(listOf("Hi."), speech.said.map { it.first })
        reader.doneMyLine()
        until { !reader.state.value.playing }
        scope.cancel()
    }

    @Test
    fun `leading, someone else's part waits until they've read it`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val speech = FakeSpeech()
        val link = FakeLink("lead")
        val reader = TableReader(speech, scope, link)
        reader.prepare()
        until { reader.state.value.voices.isNotEmpty() }
        reader.setScript(script)
        reader.lead()
        link.readers.value = listOf(Reader("sam", "Sam", ReadingPresence(follow = "lead", parts = listOf("BEN"))))
        until { reader.state.value.othersParts == mapOf("BEN" to "Sam") }
        reader.play()
        until { reader.state.value.waitingFor == "Sam" }
        assertEquals(3, reader.state.value.line)
        assertEquals(ReadingPresence(leads = true, line = 3, playing = true), link.shared.value)
        link.readers.value = listOf(Reader("sam", "Sam", ReadingPresence(follow = "lead", parts = listOf("BEN"), done = 3)))
        until { !reader.state.value.playing }
        assertTrue(speech.said.none { it.first == "Hi." })
        assertEquals("Bye.", speech.said.last().first)
        scope.cancel()
    }

    @Test
    fun `following, the leader's place is followed and your line is shown`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val speech = FakeSpeech()
        val link = FakeLink("sam")
        val reader = TableReader(speech, scope, link)
        reader.prepare()
        until { reader.state.value.voices.isNotEmpty() }
        reader.setScript(script)
        val lead = Reader("lead", "Mina", ReadingPresence(leads = true, line = 0, playing = false))
        link.readers.value = listOf(lead)
        until { reader.state.value.offers.isNotEmpty() }
        reader.follow(lead)
        reader.takePart("BEN", true)
        assertEquals(ReadingPresence(follow = "lead", parts = listOf("BEN")), link.shared.value)
        link.readers.value = listOf(lead.copy(reading = ReadingPresence(leads = true, line = 2, playing = true)))
        until { speech.said.any { it.first == "Hello." } }
        link.readers.value = listOf(lead.copy(reading = ReadingPresence(leads = true, line = 3, playing = true)))
        until { reader.state.value.yourLine }
        reader.doneMyLine()
        assertEquals(3, link.shared.value?.done)
        // The leader stopping ends it here.
        link.readers.value = emptyList()
        until { reader.state.value.mode == TableReader.Mode.ALONE }
        scope.cancel()
    }
}
