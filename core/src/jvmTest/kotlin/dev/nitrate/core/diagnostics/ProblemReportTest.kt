package dev.nitrate.core.diagnostics

import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.StreamKind
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProblemReportTest {
    private fun report(vararg parts: ReportPart, note: String = "") = ProblemReport(
        number = "7KQ2", app = "Nitrate 1.0 (desktop)", device = "PC", atMs = 0, sentAt = "2026-12-05 10:00",
        crash = true, crashAtMs = null, crashedAt = "09:58", note = note, parts = parts.toList(),
    )

    @Test fun signInsPasswordsAndTheUsersNameAreTakenOut() {
        val text = """
            Authorization: MediaBrowser Client="Nitrate", Device="PC", Token="abc123secret"
            GET http://server/Videos/1/stream?api_key=deadbeef&Static=true
            X-Emby-Token: cafe0001
            Authorization: Bearer eyJhbGciOi.payload.sig
            {"Pw":"hunter2","Name":"sam"}
            C:\Users\Sam Smith\AppData\Local\Nitrate\logs\nitrate.log
            /home/sam/.local/share/nitrate
        """.trimIndent()
        val out = Redact.text(text)
        listOf("abc123secret", "deadbeef", "cafe0001", "eyJhbGciOi", "hunter2", "Sam Smith", "/home/sam").forEach {
            assertFalse(it in out, "$it should be gone:\n$out")
        }
        assertTrue("Static=true" in out)
        assertTrue("""C:\Users\%USERNAME%\AppData""" in out)
        assertTrue("\"Name\":\"sam\"" in out)
        assertEquals("Spin=3 opinion: fine", Redact.text("Spin=3 opinion: fine"))
    }

    @Test fun theHomeFolderIsShortened() {
        val out = Redact.text("""D:\Profiles\jo\nitrate.log and D:/Profiles/jo/x""", home = """D:\Profiles\jo""")
        assertEquals("""%USERPROFILE%\nitrate.log and %USERPROFILE%/x""", out)
    }

    @Test fun shortPartsStayWholeAndLongOnesShareTheRest() {
        assertEquals(listOf(10, 45, 45), ProblemReport.fairShares(listOf(10, 1000, 2000), 100))
        assertEquals(listOf(10, 20), ProblemReport.fairShares(listOf(10, 20), 100))
    }

    @Test fun aLogKeepsItsEndAndACrashReportItsStart() {
        val log = (1..5000).joinToString("\n") { "line $it" }
        val text = report(ReportPart("Log", log), ReportPart("Crash", "FIRST\n" + "x".repeat(50_000), keepEnd = false), note = "It froze").render(maxChars = 20_000)
        assertTrue(text.length <= 20_000)
        assertTrue("line 5000" in text)
        assertFalse("line 1\n" in text)
        assertTrue("FIRST" in text)
        assertTrue("characters left out" in text)
        assertTrue("What happened: It froze" in text)
        assertTrue("Nitrate closed on its own (09:58)" in text)
        assertTrue("===== Log =====" in text)
    }

    @Test fun numbersAreFourReadableCharacters() {
        val r = Random(1)
        repeat(200) {
            val n = ProblemReport.number(r)
            assertEquals(4, n.length)
            assertTrue(n.none { it in "01OIL" }, n)
        }
    }

    @Test fun thePlayedFileInOneLine() {
        val plan = PlaybackPlan(
            itemId = "i", url = "u", method = PlayMethod.DIRECT_PLAY, playSessionId = null,
            source = MediaSource(
                "s", "mkv", 40_000_000,
                listOf(
                    MediaStream(0, StreamKind.VIDEO, codec = "hevc", profile = "Main 10", width = 3840, height = 2160, bitDepth = 10, rangeType = "DOVIWithHDR10", frameRate = 23.976f),
                    MediaStream(1, StreamKind.AUDIO, codec = "truehd", channelLayout = "7.1"),
                ),
            ),
            isHls = false, audioIndex = 1, subtitleIndex = -1, externalSubtitles = emptyList(), transcodeReasons = emptyList(),
        )
        assertEquals("Direct play · hevc Main 10, 3840×2160, 10-bit, DOVIWithHDR10, 23.976 fps · truehd 7.1 · mkv, 40.0 Mbps", PlayedFile.describe(plan))
    }
}
