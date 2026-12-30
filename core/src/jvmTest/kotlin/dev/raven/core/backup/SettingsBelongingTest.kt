package dev.raven.core.backup

import dev.raven.core.playback.PlaybackSettings
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsBelongingTest {
    private val json = Json { encodeDefaults = false }

    /** Something other than the default for every setting a restore can bring. */
    private val other = mapOf(
        "maxBitrate" to "4000000", "awayMaxBitrate" to "4000000", "mobileMaxBitrate" to "4000000", "autoLowerQuality" to "true",
        "maxResolution" to "\"FHD\"", "systemKeyboard" to "true", "allowDirectPlay" to "false", "allowDirectStream" to "false", "subtitleStyle" to """{"scale":1.5}""",
        "backgroundAudio" to "true", "swipeControls" to "false", "pictureInPicture" to "false", "frameRateMatch" to "\"ALWAYS\"",
        "nightMode" to "true", "dialogueBoost" to "true", "fullerDialogue" to "true", "upmixStereo" to "false",
        "askStillWatching" to "false", "levelling" to "\"OFF\"", "refreshHold" to null, "shareWithAdmin" to "false",
        "convertProfile7" to "false", "writingSplit" to "\"STACKED\"", "autoResync" to "false", "convertSize" to "\"FHD\"",
        "overrides" to """{"hevc":"NEVER"}""", "deviceCheck" to """{"atMs":5,"model":"Box"}""", "ravenDecoder" to """["dts"]""",
        "codecMaxHeight" to """{"av1":1080}""", "codecMaxLevel" to """{"hevc":150}""", "codecMaxRefs" to """{"h264":4}""",
        "eightBitOnly" to """["hevc"]""", "tenBitAllowed" to """["h264"]""", "burnInSubtitles" to """["pgs"]""", "tunneling" to "true",
        "deinterlaceOnServer" to "true", "ownMeterCorrection" to "12",
        "audioDelayMs" to "80", "speakerLayouts" to """{"HDMI:DENON-AVR":"FIVE_ONE"}""", "threeD" to "\"AS_FILE\"",
        "decodeHere" to """["truehd"]""", "dtsCoreOnly" to "true", "processedAsDolby" to "true",
        "measuredSync" to """{"HDMI:DENON-AVR":{"sound":{"pcm":20}}}""", "receiver" to """{"brand":"DENON","host":"192.168.1.40"}""",
        "receiverBrands" to """{"HDMI:DENON-AVR":"Denon"}""", "receiverModels" to """{"HDMI:DENON-AVR":"AVR-S540BT"}""",
        "tvBrand" to "\"LG\"", "tvModel" to "\"OLED65C3PUA\"", "wiring" to "\"RECEIVER_THEN_TV\"", "tvHdr" to "true",
        "meterCorrections" to """{"iPhone 15":10}""",
    )

    /** A new playback setting has to be put in a group, so nobody else's room is ever copied by oversight. */
    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun everySettingBelongsSomewhere() {
        assertEquals(PlaybackSettings.serializer().descriptor.elementNames.toSet(), SettingsBelonging.OF.keys)
    }

    /** Whatever a restore changes is in the list shown before it's applied. */
    @Test
    fun everySettingARestoreBringsIsListed() {
        for ((name, _) in SettingsBelonging.OF.filterValues { it != Belongs.HERE }) {
            val changed = if (name == "refreshHold") {
                PlaybackSettings(refreshHold = dev.raven.core.playback.RefreshHold.entries.first { it != PlaybackSettings().refreshHold })
            } else {
                json.decodeFromString(PlaybackSettings.serializer(), """{"$name":${other.getValue(name)}}""")
            }
            val here = DeviceSettings()
            val next = DeviceBackups.restored(here, DeviceSettings(changed), sameModel = true, sameRoom = true)
            assertEquals(changed, next.playback, name)
            assertTrue(DeviceBackups.differences(here, next).isNotEmpty(), "$name is copied but not listed")
        }
    }
}
