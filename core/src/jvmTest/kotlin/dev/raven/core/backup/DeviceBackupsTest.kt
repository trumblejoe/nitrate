package dev.raven.core.backup

import dev.raven.core.playback.CheckedClip
import dev.raven.core.playback.DeviceCheck
import dev.raven.core.playback.LearnedFailure
import dev.raven.core.playback.MaxResolution
import dev.raven.core.playback.Outcome
import dev.raven.core.playback.Override
import dev.raven.core.playback.PlaybackSettings
import dev.raven.core.playback.SpeakerLayout
import dev.raven.core.playback.SubtitleStyle
import dev.raven.core.playback.Wiring
import dev.raven.core.playback.WritingSplit
import dev.raven.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeviceBackupsTest {
    private val stick = PlaybackSettings(
        maxBitrate = 20_000_000,
        nightMode = true,
        subtitleStyle = SubtitleStyle(scale = 1.5f, textColor = 0xFFFFE680),
        overrides = mapOf("hevc" to Override.NEVER),
        learnedFailures = mapOf("dts" to LearnedFailure(2, "decoder", 1L)),
        tenBitAllowed = setOf("hevc"),
    )
    private val backup = DeviceSettings(stick, mapOf("writing" to true), mapOf("writing" to """{"backupToServer":false}"""))
    private val phone = DeviceSettings(PlaybackSettings(overrides = mapOf("av1" to Override.ALWAYS)))

    @Test
    fun anotherModelGetsPreferencesButKeepsItsHardwareResults() {
        val next = DeviceBackups.restored(phone, backup, sameModel = false)
        assertEquals(20_000_000, next.playback.maxBitrate)
        assertTrue(next.playback.nightMode)
        assertEquals(1.5f, next.playback.subtitleStyle.scale)
        assertEquals(mapOf("av1" to Override.ALWAYS), next.playback.overrides)
        assertTrue(next.playback.learnedFailures.isEmpty())
        assertTrue(next.playback.tenBitAllowed.isEmpty())
        assertEquals(true, next.pluginsEnabled["writing"])
    }

    @Test
    fun sameModelGetsHardwareResultsToo() {
        val next = DeviceBackups.restored(phone, backup, sameModel = true)
        assertEquals(mapOf("hevc" to Override.NEVER), next.playback.overrides)
        assertEquals(setOf("hevc"), next.playback.tenBitAllowed)
    }

    /** The same model in another home: its decoder results come, the other home's TV and sound system don't. */
    @Test
    fun sameModelElsewhereKeepsItsOwnRoom() {
        val theirs = PlaybackSettings(
            nightMode = true, overrides = mapOf("hevc" to Override.NEVER, "range:DOVI" to Override.NEVER, "dts" to Override.NEVER),
            speakerLayouts = mapOf("HDMI:DENON-AVR" to SpeakerLayout.SEVEN_ONE), wiring = Wiring.RECEIVER_THEN_TV, tvBrand = "LG", tvHdr = true,
            audioDelayMs = 80, decodeHere = setOf("dts"),
            deviceCheck = DeviceCheck(5, "AFTKA", clips = mapOf("hevc" to CheckedClip(Outcome.PASSED), "dts" to CheckedClip(Outcome.PASSED, passthrough = true))),
        )
        val mine = PlaybackSettings(speakerLayouts = mapOf("HDMI:SONY TV" to SpeakerLayout.STEREO), overrides = mapOf("range:HDR10" to Override.ALWAYS))
        fun next(room: Boolean) = DeviceBackups.restored(DeviceSettings(mine), DeviceSettings(theirs), sameModel = true, sameRoom = room).playback
        val apart = next(room = false)
        assertTrue(apart.nightMode)
        assertEquals(mapOf("hevc" to Override.NEVER, "range:HDR10" to Override.ALWAYS), apart.overrides)
        assertEquals(mine.speakerLayouts, apart.speakerLayouts)
        assertEquals(listOf(null, "", null, 0, emptySet<String>()), listOf(apart.wiring, apart.tvBrand, apart.tvHdr, apart.audioDelayMs, apart.decodeHere))
        assertEquals(setOf("hevc"), apart.deviceCheck?.clips?.keys)
        val together = next(room = true)
        assertEquals(theirs.overrides, together.overrides)
        assertEquals(theirs.speakerLayouts, together.speakerLayouts)
        assertEquals(theirs.deviceCheck, together.deviceCheck)
        assertEquals(Wiring.RECEIVER_THEN_TV, together.wiring)
    }

    @Test
    fun itsOwnBackupBringsEverything() {
        val own = DeviceBackups.restored(DeviceSettings(), DeviceSettings(stick.copy(tvBrand = "LG", audioDelayMs = 40)), sameModel = true, ownDevice = true).playback
        assertEquals(stick.copy(tvBrand = "LG", audioDelayMs = 40), own)
        assertTrue(DeviceBackups.ownDevice("abc", "abc") && DeviceBackups.ownDevice("abc-earlier", "abc"))
        assertTrue(!DeviceBackups.ownDevice("abd", "abc") && !DeviceBackups.ownDevice("", ""))
    }

    @Test
    fun differencesListOnlyWhatChangesInWords() {
        val next = DeviceBackups.restored(phone, backup, sameModel = false)
        val diffs = DeviceBackups.differences(phone, next, mapOf("writing" to "Writing pane"))
        val lines = diffs.map { "${it.section.english()} | ${it.setting.english()} | ${it.from.english()} → ${it.to.english()}" }
        assertEquals(
            listOf(
                "Playback | Maximum bitrate | No limit → 20 Mbps",
                "Playback | Sound | Normal → Night",
                "Subtitles | Size | 100% → 150%",
                "Subtitles | Colour | White → Yellow",
                "Plugins | Writing pane | Off → On",
                "Plugins | Writing pane: Backup to server | Default → Off",
            ),
            lines,
        )
    }

    @Test
    fun nothingDifferentIsAnEmptyList() {
        val same = DeviceSettings(PlaybackSettings(maxResolution = MaxResolution.FHD, writingSplit = WritingSplit.STACKED))
        assertTrue(DeviceBackups.differences(same, same).isEmpty())
    }

    @Test
    fun sameModelIgnoresCaseAndNeedsAModel() {
        val s = BackupSummary("a", "Stick", "Amazon AFTKA", "tv", 1L)
        assertTrue(DeviceBackups.sameModel(s, "amazon aftka"))
        assertTrue(!DeviceBackups.sameModel(s.copy(model = ""), ""))
    }

    @Test
    fun prefsIdKeepsOnlySafeCharacters() {
        assertEquals("raven-device-abc-123", DeviceBackups.prefsId("abc/-1 2?3"))
    }
}
