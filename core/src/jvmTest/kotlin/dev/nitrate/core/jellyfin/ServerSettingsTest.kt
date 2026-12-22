package dev.nitrate.core.jellyfin

import dev.nitrate.core.words.english
import dev.nitrate.core.account.SettingReach
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class ServerSettingsTest {
    private val me = Json.parseToJsonElement(
        """{"Name":"joe","Configuration":{"AudioLanguagePreference":"jpn","PlayDefaultAudioTrack":false,"SubtitleLanguagePreference":"eng",
        |"SubtitleMode":"Smart","RememberAudioSelections":true,"DisplayMissingEpisodes":true,"MyMediaExcludes":["aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"],
        |"OrderedViews":[],"EnableNextEpisodeAutoPlay":true},
        |"Policy":{"IsAdministrator":false,"EnableVideoPlaybackTranscoding":false,"RemoteClientBitrateLimit":8000000,"EnableContentDownloading":true,
        |"EnableAllFolders":true,"MaxParentalRating":13,"BlockedTags":["gore"],"SyncPlayAccess":"CreateAndJoinGroups"}}""".trimMargin(),
    ).jsonObject

    @Test fun `account settings read plainly and say where they apply`() {
        val settings = JellyfinServerSettings.from(me, null, mapOf("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa" to "Home videos"))
        fun value(label: String) = settings.groups.flatMap { it.settings }.single { it.label.english() == label }
        assertEquals("Japanese (jpn)", value("Preferred audio language").value.english())
        assertEquals("Smart", value("Subtitle mode").value.english())
        assertEquals(SettingReach.APPLIES, value("Subtitle mode").reach)
        // The server keeps the tracks Nitrate reports for each title, so it applies here too.
        assertEquals(SettingReach.APPLIES, value("Remember audio selections").reach)
        assertEquals(SettingReach.JELLYFIN_APPS, value("Play the next episode automatically").reach)
        assertEquals("No", value("Video can be converted").value.english())
        assertEquals("8 Mbps", value("Bitrate limit away from home").value.english())
        // Library ids are named.
        assertEquals("Home videos", value("Left out of My Media").value.english())
        assertEquals("gore", value("Blocked tags").value.english())
        assertEquals("Rating level 13", value("Highest age rating").value.english())
        assertEquals("Can create and join", value("Watch parties").value.english())
    }

    @Test fun `converting choices read as the dashboard writes them`() {
        val group = JellyfinServerSettings.converting(Json.parseToJsonElement(
            """{"EnableTonemapping":true,"TonemappingAlgorithm":"bt2390","TonemappingMode":"auto","TonemappingRange":"tv","EncoderPreset":"auto"}""",
        ).jsonObject)
        fun value(label: String) = group.settings.single { it.label.english() == label }.value.english()
        assertEquals("Auto / TV", value("Tone-mapping mode / range"))
        assertEquals("Auto", value("Encoder preset"))
    }
}
