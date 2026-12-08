package dev.nitrate.core.diagnostics

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeedCheckTest {
    private fun step(id: String, vararg ms: Long, mbps: Double? = null) = SpeedStep(id, Words.plain(id), Words.NONE, ms.toList(), mbps = mbps)

    @Test
    fun medianIgnoresOneHiccup() {
        val s = step(SpeedCheck.PING, 20, 900, 25)
        assertEquals(25, s.medianMs)
        assertEquals(Rating.GOOD, s.rating)
        assertEquals("25 ms (20–900)", s.result.english())
    }

    @Test
    fun allWellSaysSo() {
        val f = SpeedCheck.findings(listOf(step(SpeedCheck.PING, 20, 22, 25), step(SpeedCheck.SEARCH, 200, 210, 230), step(SpeedCheck.DOWNLOAD, 100, mbps = 85.0)))
        assertEquals(listOf("All normal from this device."), f.english())
    }

    @Test
    fun pointsAtTheNetworkTheServerAndTheDevice() {
        val f = SpeedCheck.findings(
            listOf(
                step(SpeedCheck.PING, 240, 250, 260),
                step(SpeedCheck.SEARCH, 1900, 2000, 2100),
                step(SpeedCheck.PARSE, 400, 420, 410),
                step(SpeedCheck.DOWNLOAD, 100, mbps = 4.2),
            ),
        )
        assertTrue(f[0].english().startsWith("Slow network: 250 ms"))
        assertTrue(f[1].english().startsWith("Slow search: 1750 ms"))
        assertTrue(f[2].english().startsWith("This device reads slowly: 410 ms"))
        assertTrue(f[3].english().startsWith("Download: 4.2 Mbps"))
    }

    @Test
    fun failuresAreReported() {
        val s = SpeedStep(SpeedCheck.HOME, Words.plain("Home page"), Words.NONE, error = "timeout")
        assertEquals(Rating.FAILED, s.rating)
        assertEquals("Home page failed: timeout", SpeedCheck.findings(listOf(s)).first().english())
    }

    @Test
    fun `a slow library list says whether plugin channels are the cause`() {
        val ping = step(SpeedCheck.PING, 120, 123, 110)
        val plugins = SpeedCheck.findings(listOf(ping, step(SpeedCheck.LIBRARIES, 2727, 2718, 2903), step(SpeedCheck.LIBRARIES_NO_CHANNELS, 180, 170, 190)))
        assertTrue(plugins.single().english().startsWith("Slow library list: 2607 ms"), plugins.toString())
        assertTrue("Dashboard → Plugins" in plugins.single().english())
        val server = SpeedCheck.findings(listOf(ping, step(SpeedCheck.LIBRARIES, 2727, 2718, 2903), step(SpeedCheck.LIBRARIES_NO_CHANNELS, 2600, 2650, 2700)))
        assertTrue("No quicker without plugin channels" in server.single().english(), server.toString())
        // A quick list says nothing.
        assertEquals(listOf("All normal from this device."), SpeedCheck.findings(listOf(ping, step(SpeedCheck.LIBRARIES, 150, 160, 170))).english())
    }
}
