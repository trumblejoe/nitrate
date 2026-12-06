package dev.nitrate.desktop

import dev.nitrate.android.storage.KeyValues
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The PC's notifications: the phone's checks, said through the tray, with what a click opens. */
class DesktopNotifierTest {
    private class Memory : KeyValues {
        val values = mutableMapOf<String, String>()
        override fun get(key: String) = values[key]
        override fun put(key: String, value: String) { values[key] = value }
    }

    private data class Said(val title: String, val text: String, val open: String?)

    private fun episode(id: String, series: String, n: Int, added: Long) =
        MediaItem(id, "Episode $n", ItemKind.EPISODE, seriesId = series, seriesName = "The Night Reel", seasonNumber = 2, indexNumber = n, dateAddedMs = added)

    @Test
    fun `new episodes of a followed show are said once, after the first look, and a click opens them`() = runBlocking {
        val said = mutableListOf<Said>()
        val server = FakeServer().apply { recent = listOf(episode("e4", "series-1", 4, 1_000)) }
        val notifier = DesktopNotifier(server, Memory(), { t, x, o -> said += Said(t, x, o) })
        notifier.setEnabled(true)

        notifier.check()
        assertTrue(said.isEmpty(), "the first look only notes what's there")

        server.recent = listOf(episode("e6", "series-1", 6, 3_000), episode("e5", "series-1", 5, 2_000), episode("x1", "other", 1, 2_500)) + server.recent
        notifier.check()
        val one = said.single()
        assertEquals("2 new episodes of The Night Reel", one.title)
        assertEquals("S2E5 · Episode 5, S2E6 · Episode 6", one.text)
        assertTrue(one.open != null, "a click opens the episodes")

        notifier.check()
        assertEquals(1, said.size, "nothing new, nothing more")
        notifier.setEnabled(false)
    }

    @Test
    fun `the switches are kept, new episodes off and what's for you on until changed`() = runBlocking {
        val store = Memory()
        val first = DesktopNotifier(FakeServer(), store, { _, _, _ -> })
        assertFalse(first.enabled.value)
        assertTrue(first.partyRemindersEnabled.value)
        first.setSeasonsEnabled(true)
        first.setPartyRemindersEnabled(false)
        first.setSeasonsEnabled(false)
        first.setSeasonsEnabled(true)
        val again = DesktopNotifier(FakeServer(), store, { _, _, _ -> })
        assertTrue(again.seasonsEnabled.value)
        assertFalse(again.partyRemindersEnabled.value)
        again.setSeasonsEnabled(false)
    }
}
