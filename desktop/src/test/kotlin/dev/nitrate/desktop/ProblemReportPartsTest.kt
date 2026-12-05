package dev.nitrate.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProblemReportPartsTest {
    private val dir: File = Files.createTempDirectory("nitrate-report").toFile()

    @AfterTest fun cleanUp() { dir.deleteRecursively() }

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

    private fun hsErr(frame: String) = """
        #
        # A fatal error has been detected by the Java Runtime Environment:
        #
        #  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x00007ffb1234c72b, pid=4242, tid=9876
        #
        # JRE version: OpenJDK Runtime Environment (21.0.5+11)
        # Problematic frame:
        # $frame
        #
    """.trimIndent()

    @Test fun aCrashReportIsCutBeforeItsRegisters() {
        val text = hsErr("C  [skiko-windows-x64.dll+0x4c72b]") + "\nJava frames:\nJ 1 org.jetbrains.skia.PictureRecorder.finishRecordingAsPicture()\n\nRegisters:\nRAX=0x1\n[MachCode]\n"
        val summary = DesktopLog.crashSummary(text.lineSequence())
        assertTrue("skiko-windows-x64.dll" in summary)
        assertTrue("finishRecordingAsPicture" in summary)
        assertFalse("RAX" in summary || "MachCode" in summary)
    }

    @Test fun powerShellsProgressRecordsAreTakenOut() {
        val out = "#< CLIXML\nWindows: Microsoft Windows 11 Pro\n<Objs Version=\"1.1.0.1\" xmlns=\"x\"><Obj S=\"progress\"><AV>Preparing modules for first use.</AV></Obj></Objs>\nGraphics: AMD Radeon(TM) Graphics"
        assertEquals("Windows: Microsoft Windows 11 Pro\nGraphics: AMD Radeon(TM) Graphics", WindowsReport.withoutClixml(out))
    }

}
