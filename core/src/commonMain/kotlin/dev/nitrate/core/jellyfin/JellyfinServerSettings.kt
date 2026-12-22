package dev.nitrate.core.jellyfin

import dev.nitrate.core.account.ServerSetting
import dev.nitrate.core.account.ServerSettings
import dev.nitrate.core.account.ServerSettingsGroup
import dev.nitrate.core.account.SettingReach.APPLIES
import dev.nitrate.core.account.SettingReach.INFO
import dev.nitrate.core.account.SettingReach.JELLYFIN_APPS
import dev.nitrate.core.playback.languageName
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * The signed-in user's settings as Jellyfin keeps them (`Users/Me`: Configuration and Policy) and
 * the server's own details, in plain words, each marked with whether it applies in Nitrate.
 * [libraries] names library ids (id → name).
 */
internal object JellyfinServerSettings {
    private fun plain(s: String) = Words.plain(s)
    private fun onOff(v: Boolean?) = when (v) { true -> words("ss_on"); false -> words("ss_off"); null -> words("ss_not_set") }
    private fun yesNo(v: Boolean?) = when (v) { true -> words("ss_yes"); false -> words("ss_no"); null -> words("ss_not_set") }

    fun from(me: JsonObject, info: JsonObject?, libraries: Map<String, String>): ServerSettings {
        val config = me["Configuration"] as? JsonObject ?: JsonObject(emptyMap())
        val policy = me["Policy"] as? JsonObject ?: JsonObject(emptyMap())
        fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull
        fun JsonObject.list(key: String) = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        fun language(code: String?) = code?.let { words("ss_language", languageName(it), it) } ?: words("ss_language_any")
        fun names(ids: List<String>, empty: Words = words("ss_none")) = if (ids.isEmpty()) empty else plain(ids.joinToString(", ") { id -> libraries[normalizeId(id)] ?: id })

        val subtitleMode = config.text("SubtitleMode")
        val languages = ServerSettingsGroup(
            words("ss_group_languages"), words("ss_where_playback_subtitles"),
            listOf(
                ServerSetting(words("ss_audio_language"), language(config.text("AudioLanguagePreference")), APPLIES, words("ss_audio_language_note")),
                ServerSetting(words("ss_default_audio"), onOff(config.flag("PlayDefaultAudioTrack")), APPLIES, words("ss_default_audio_note")),
                ServerSetting(words("ss_subtitle_language"), language(config.text("SubtitleLanguagePreference")), APPLIES, words("ss_subtitle_language_note")),
                ServerSetting(words("ss_subtitle_mode"), subtitleModeLabel(subtitleMode), APPLIES, subtitleModeNote(subtitleMode)),
                ServerSetting(words("ss_remember_audio"), onOff(config.flag("RememberAudioSelections")), APPLIES, words("ss_remember_note")),
                ServerSetting(words("ss_remember_subtitles"), onOff(config.flag("RememberSubtitleSelections")), APPLIES, words("ss_remember_note")),
            ),
        )
        val bitrate = policy.text("RemoteClientBitrateLimit")?.toLongOrNull()
        val mbps = bitrate?.let { (it / 1_000_000.0).toString().removeSuffix(".0") }
        val playback = ServerSettingsGroup(
            words("ss_group_playback"), words("ss_where_user_profile"),
            listOf(
                ServerSetting(words("ss_playback_allowed"), yesNo(policy.flag("EnableMediaPlayback")), APPLIES),
                ServerSetting(words("ss_video_transcoding"), yesNo(policy.flag("EnableVideoPlaybackTranscoding")), APPLIES, words("ss_video_transcoding_note")),
                ServerSetting(words("ss_audio_transcoding"), yesNo(policy.flag("EnableAudioPlaybackTranscoding")), APPLIES),
                ServerSetting(words("ss_remuxing"), yesNo(policy.flag("EnablePlaybackRemuxing")), APPLIES),
                ServerSetting(words("ss_force_remote_transcoding"), yesNo(policy.flag("ForceRemoteSourceTranscoding")), APPLIES),
                ServerSetting(words("ss_remote_bitrate"), if (bitrate == null || bitrate <= 0) words("ss_no_limit") else words("ss_mbps", mbps!!), APPLIES, words("ss_remote_bitrate_note")),
                ServerSetting(words("ss_downloads"), yesNo(policy.flag("EnableContentDownloading")), APPLIES, words("ss_downloads_note")),
            ),
        )
        val home = ServerSettingsGroup(
            words("ss_group_home"), words("ss_where_home_display"),
            listOf(
                ServerSetting(words("ss_missing_episodes"), onOff(config.flag("DisplayMissingEpisodes")), APPLIES, words("ss_missing_episodes_note")),
                ServerSetting(words("ss_hide_watched_latest"), onOff(config.flag("HidePlayedInLatest")), APPLIES),
                ServerSetting(words("ss_library_order"), names(config.list("OrderedViews"), words("ss_server_order")), APPLIES, words("ss_library_order_note")),
                ServerSetting(words("ss_my_media_excludes"), names(config.list("MyMediaExcludes")), APPLIES),
                ServerSetting(words("ss_latest_excludes"), names(config.list("LatestItemsExcludes")), APPLIES),
                ServerSetting(words("ss_grouped_folders"), names(config.list("GroupedFolders")), JELLYFIN_APPS),
                ServerSetting(words("ss_collections_view"), onOff(config.flag("DisplayCollectionsView")), JELLYFIN_APPS),
                ServerSetting(words("ss_next_episode_autoplay"), onOff(config.flag("EnableNextEpisodeAutoPlay")), JELLYFIN_APPS, words("ss_next_episode_autoplay_note")),
            ),
        )
        val folders = policy.list("EnabledFolders")
        val blocked = policy.list("BlockedTags")
        val account = ServerSettingsGroup(
            words("ss_group_account"), words("ss_where_user"),
            listOfNotNull(
                ServerSetting(words("ss_name"), plain(me.text("Name") ?: "?"), INFO),
                ServerSetting(words("ss_administrator"), yesNo(policy.flag("IsAdministrator")), APPLIES, words("ss_administrator_note")),
                ServerSetting(words("ss_libraries"), if (policy.flag("EnableAllFolders") != false) words("ss_all") else names(folders), APPLIES),
                ServerSetting(words("ss_max_rating"), policy.text("MaxParentalRating")?.let { words("ss_rating_level", it) } ?: words("ss_no_limit"), APPLIES, words("ss_max_rating_note")),
                ServerSetting(words("ss_blocked_tags"), if (blocked.isEmpty()) words("ss_none") else plain(blocked.joinToString(", ")), APPLIES),
                ServerSetting(words("ss_live_tv"), yesNo(policy.flag("EnableLiveTvAccess")), APPLIES),
                ServerSetting(words("ss_syncplay"), groupAccessLabel(policy.text("SyncPlayAccess")), APPLIES),
                ServerSetting(words("ss_remote_access"), yesNo(policy.flag("EnableRemoteAccess")), APPLIES),
            ),
        )
        val server = info?.let { i ->
            ServerSettingsGroup(
                words("ss_group_server"), null,
                listOfNotNull(
                    i.text("ServerName")?.let { ServerSetting(words("ss_name"), plain(it), INFO) },
                    i.text("Version")?.let { ServerSetting(words("ss_jellyfin_version"), plain(it), INFO) },
                    i.text("Id")?.let { ServerSetting(words("ss_server_id"), plain(it), INFO) },
                ),
            )
        }
        return ServerSettings(listOfNotNull(languages, playback, home, account, server))
    }

    /**
     * How the server converts what a device can't play (Dashboard → Playback → Transcoding,
     * `System/Configuration/encoding`, admins only), with the settings that decide how HDR looks
     * when it's tone-mapped for a screen without it.
     */
    fun converting(enc: JsonObject): ServerSettingsGroup {
        fun text(key: String) = (enc[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        fun flag(key: String) = (enc[key] as? JsonPrimitive)?.booleanOrNull
        val accel = text("HardwareAccelerationType") ?: "none"
        val hardware = accel != "none"
        val decodes = (enc["HardwareDecodingCodecs"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }.orEmpty()
        val hevc = "hevc" in decodes
        val hevc10 = flag("EnableDecodingColorDepth10Hevc") == true
        val toneMapping = flag("EnableTonemapping") == true
        val vpp = flag("EnableVppTonemapping") == true && accel in setOf("qsv", "vaapi")
        val algorithm = text("TonemappingAlgorithm") ?: "none"
        return ServerSettingsGroup(
            words("ss_group_converting"), words("ss_where_transcoding"),
            listOfNotNull(
                ServerSetting(words("ss_hw_acceleration"), if (accel == "none") words("ss_hw_none") else plain(ACCELERATION[accel] ?: accel), APPLIES,
                    if (hardware) words("ss_hw_acceleration_on") else words("ss_hw_acceleration_off")),
                if (hardware) ServerSetting(words("ss_hw_decoding"), if (decodes.isEmpty()) words("ss_none") else plain(decodes.joinToString(", ") { CODECS[it] ?: it }), APPLIES,
                    if (!hevc) words("ss_hw_decoding_no_hevc") else null) else null,
                if (hardware && hevc) ServerSetting(words("ss_hevc10"), onOff(hevc10), APPLIES,
                    if (!hevc10) words("ss_hevc10_off") else null) else null,
                if (hardware) ServerSetting(words("ss_hw_encoding"), onOff(flag("EnableHardwareEncoding")), APPLIES) else null,
                ServerSetting(words("ss_tone_mapping"), onOff(toneMapping), APPLIES,
                    when {
                        hardware && !toneMapping -> words("ss_tone_mapping_off")
                        !hardware -> words("ss_tone_mapping_processor")
                        else -> words("ss_tone_mapping_on")
                    }),
                if (vpp) ServerSetting(words("ss_vpp"), words("ss_on"), APPLIES, words("ss_vpp_note")) else null,
                if (toneMapping) ServerSetting(words("ss_algorithm"), if (algorithm == "none") words("ss_none") else plain(ALGORITHMS[algorithm] ?: algorithm), APPLIES,
                    when (algorithm) {
                        "bt2390" -> words("ss_algorithm_bt2390")
                        "none", "clip", "linear" -> words("ss_algorithm_poor")
                        else -> words("ss_algorithm_other")
                    }) else null,
                if (toneMapping) ServerSetting(words("ss_tone_mode_range"), words("ss_mode_range", choice(text("TonemappingMode")), choice(text("TonemappingRange"))), APPLIES,
                    words("ss_tone_mode_range_note")) else null,
                if (toneMapping) text("TonemappingDesat")?.let { d ->
                    ServerSetting(words("ss_desaturation"), plain(d), APPLIES,
                        if ((d.toDoubleOrNull() ?: 0.0) > 0.5) words("ss_desaturation_high") else null)
                } else null,
                if (toneMapping) text("TonemappingPeak")?.let { ServerSetting(words("ss_peak"), plain(it), APPLIES, words("ss_peak_note")) } else null,
                ServerSetting(words("ss_hevc_encoding"), onOff(flag("AllowHevcEncoding")), APPLIES, words("ss_hevc_encoding_note")),
                text("EncoderPreset")?.let { ServerSetting(words("ss_encoder_preset"), choice(it), APPLIES, words("ss_encoder_preset_note")) },
            ),
        )
    }

    /** Product names: the same in every language. */
    private val ACCELERATION = mapOf(
        "qsv" to "Intel Quick Sync", "vaapi" to "VA-API", "nvenc" to "NVIDIA NVENC",
        "amf" to "AMD AMF", "videotoolbox" to "Apple VideoToolbox", "v4l2m2m" to "V4L2", "rkmpp" to "Rockchip MPP",
    )
    private val CODECS = mapOf("h264" to "H.264", "hevc" to "HEVC", "vp9" to "VP9", "av1" to "AV1", "mpeg2video" to "MPEG-2", "vc1" to "VC-1", "vp8" to "VP8", "mpeg4" to "MPEG-4")
    private val ALGORITHMS = mapOf(
        "bt2390" to "BT.2390", "hable" to "Hable", "reinhard" to "Reinhard", "mobius" to "Möbius",
        "gamma" to "Gamma", "linear" to "Linear", "clip" to "Clip",
    )

    /** What the user may do with Jellyfin's shared playback (`SyncPlayUserAccessType`). */
    private fun groupAccessLabel(access: String?): Words = when (access) {
        "CreateAndJoinGroups" -> words("ss_syncplay_create")
        "JoinGroups" -> words("ss_syncplay_join")
        "None" -> words("ss_syncplay_none")
        null -> words("ss_not_set")
        else -> plain(access)
    }

    /** One of the converter's own choices as Jellyfin's dashboard writes it; a preset keeps its name (`veryfast`). */
    private fun choice(value: String?): Words = when (value?.lowercase()) {
        null -> words("ss_not_set")
        "auto" -> words("ss_auto")
        "max" -> words("ss_tone_mode_max")
        "rgb", "lum", "itp", "tv", "pc" -> plain(value.uppercase())
        else -> plain(value)
    }

    private fun subtitleModeLabel(mode: String?): Words = when (mode) {
        "Default" -> words("ss_mode_default")
        "Always" -> words("ss_mode_always")
        "OnlyForced" -> words("ss_mode_only_forced")
        "None" -> words("ss_mode_none")
        "Smart" -> words("ss_mode_smart")
        null -> words("ss_not_set")
        else -> plain(mode)
    }

    private fun subtitleModeNote(mode: String?): Words? = when (mode) {
        "Default" -> words("ss_mode_default_note")
        "Always" -> words("ss_mode_always_note")
        "OnlyForced" -> words("ss_mode_only_forced_note")
        "None" -> words("ss_mode_none_note")
        "Smart" -> words("ss_mode_smart_note")
        else -> null
    }
}
