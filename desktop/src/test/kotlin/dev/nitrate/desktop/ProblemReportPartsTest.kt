package dev.nitrate.desktop

import dev.nitrate.mobile.ui.DesktopPlayerSettings
import dev.nitrate.mobile.ui.StartGuard
import dev.nitrate.mobile.ui.VideoOutput
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProblemReportPartsTest {
    private val dir: File = Files.createTempDirectory("nitrate-report").toFile()

    @AfterTest fun cleanUp() { StartGuard.folder = null; StartGuard.safe.value = false; dir.deleteRecursively() }

    private val wer = """
        Version=1
        EventType=APPCRASH
        EventTime=133780000000000000
        Sig[0].Name=Application Name
        Sig[0].Value=Nitrate.exe
        Sig[3].Name=Fault Module Name
        Sig[3].Value=nvoglv64.dll
        Sig[6].Name=Exception Code
        Sig[6].Value=c0000005
        AppPath=C:\Program Files\Nitrate\Nitrate.exe
    """.trimIndent()

    @Test fun aWindowsErrorReportSaysWhatFailed() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + wer.replace("\n", "\r\n").toByteArray(Charsets.UTF_16LE)
        val summary = WindowsReport.werSummary(WindowsReport.readWer(bytes))
        assertTrue(summary.startsWith("Event: APPCRASH\nWhen: 2024-"), summary)
        assertTrue("Application Name: Nitrate.exe" in summary)
        assertTrue("Fault Module Name: nvoglv64.dll" in summary)
        assertTrue("Exception Code: c0000005" in summary)
        assertTrue(summary.endsWith("Program: C:\\Program Files\\Nitrate\\Nitrate.exe"))
    }

    @Test fun onlyRecentReportsAboutNitrateOrJava() {
        val now = System.currentTimeMillis()
        fun report(name: String, ageDays: Int) = File(dir, "Microsoft/Windows/WER/ReportArchive/$name").apply {
            mkdirs(); File(this, "Report.wer").writeText(wer); setLastModified(now - ageDays * 86_400_000L)
        }
        report("AppCrash_Nitrate.exe_abc", 1)
        report("AppCrash_java.exe_def", 2)
        report("AppCrash_notepad.exe_ghi", 1)
        report("AppCrash_Nitrate.exe_old", 30)
        val found = WindowsReport.werReports(dir, now).map { it.first }
        assertEquals(listOf("AppCrash_Nitrate.exe_abc", "AppCrash_java.exe_def"), found)
        assertEquals(emptyList(), WindowsReport.werReports(null, now))
    }

    @Test fun twoStartsThatDiedMakeTheNextOneSafe() {
        StartGuard.folder = dir
        assertFalse(StartGuard.begin()) // died
        assertFalse(StartGuard.begin()) // died
        assertTrue(StartGuard.begin())
        assertTrue(StartGuard.safe.value)
        StartGuard.settled()
        assertFalse(StartGuard.begin())
        StartGuard.settled()
        assertFalse(StartGuard.begin())
    }

    @Test fun aSafeStartsPlayerSettings() {
        val safe = StartGuard.safeValues(DesktopPlayerSettings.Values())
        assertEquals(VideoOutput.SOFTWARE, safe.output)
        assertFalse(safe.hardwareDecoding)
        assertFalse(safe.mediaOverlay)
    }
}
