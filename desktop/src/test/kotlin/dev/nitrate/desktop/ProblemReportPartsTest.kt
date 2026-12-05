package dev.nitrate.desktop

import dev.nitrate.mobile.ui.DesktopPlayerSettings
import dev.nitrate.mobile.ui.DrawingCrash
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

    @AfterTest fun cleanUp() { DrawingCrash.report = null; StartGuard.folder = null; StartGuard.safe.value = false; dir.deleteRecursively() }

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

    @Test fun aCrashInSkiasDrawingIsKnown() {
        assertTrue(DrawingCrash.inDrawing(hsErr("C  [skiko-windows-x64.dll+0x4c72b]")))
        assertFalse(DrawingCrash.inDrawing(hsErr("C  [libmpv-2.dll+0x1234]")))
        assertFalse(DrawingCrash.inDrawing("no report here"))
    }

    @Test fun gatheringACrashReportFromDrawingSaysSo() {
        val logs = File(dir, "logs").apply { mkdirs() }
        val start = File(dir, "start").apply { mkdirs() }
        File(start, "hs_err_pid4242.log").writeText(hsErr("C  [skiko-windows-x64.dll+0x4c72b]"))
        DesktopLog.gatherCrashReports(logs, dir, listOf(start))
        assertEquals("hs_err_pid4242.log", DrawingCrash.report)
    }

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

    @Test fun aChangeForThisRunIsNeverSaved() {
        val settings = DesktopPlayerSettings.shared(File(dir, "run-only").absolutePath)
        settings.update { it.copy(output = VideoOutput.WINDOW) }
        settings.forThisRun { it.copy(output = VideoOutput.SOFTWARE) }
        settings.update { it.copy(volume = 42) }
        assertEquals(VideoOutput.SOFTWARE, settings.values.value.output)
        val saved = java.util.Properties().apply { File(dir, "run-only/player.properties").inputStream().use(::load) }
        assertEquals("WINDOW", saved.getProperty("output"))
        assertEquals("42", saved.getProperty("volume"))
        // The person's own choice wins this run too.
        settings.update { it.copy(output = VideoOutput.WINDOW) }
        assertEquals(VideoOutput.WINDOW, settings.values.value.output)
    }
}
