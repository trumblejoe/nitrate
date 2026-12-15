package dev.nitrate.core.backup

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.joined
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.SubtitleStyle
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The settings that belong to one device rather than to the user: playback and plugins. */
@Serializable
data class DeviceSettings(
    val playback: PlaybackSettings = PlaybackSettings(),
    /** Plugins switched on or off here (absent: the plugin's default). */
    val pluginsEnabled: Map<String, Boolean> = emptyMap(),
    /** Each plugin's settings, as the plugin's own JSON. */
    val pluginSettings: Map<String, String> = emptyMap(),
    /** The display profile this device uses (its choice is kept on the device). */
    val displayProfile: String? = null,
)

/**
 * A copy of one device's [DeviceSettings], kept in the user's Jellyfin data so a new or reset
 * device can be set up the same way. Never applied without the user choosing it. PINs and the
 * "who's watching" choice are never in it; scripts have their own backup.
 */
@Serializable
data class DeviceBackup(
    val deviceId: String,
    val deviceName: String,
    /** Manufacturer and model, to tell whether hardware test results apply. */
    val model: String,
    /** "tv" or "mobile". */
    val app: String,
    val appVersion: String = "",
    val savedAtMs: Long,
    val settings: DeviceSettings,
) {
    val summary get() = BackupSummary(deviceId, deviceName, model, app, savedAtMs)
}

/** What the list of backups shows before the whole backup is fetched. */
@Serializable
data class BackupSummary(val deviceId: String, val deviceName: String, val model: String, val app: String, val savedAtMs: Long) {
    val appLabel: Words get() = if (app == "tv") words("backup_app_tv") else words("backup_app_phone")
}

/** One line of the Differences list: [setting] goes from [from] to [to]. */
data class Difference(val section: Words, val setting: Words, val from: Words, val to: Words)

object DeviceBackups {
    /** Display-preferences id holding the list of the user's backed-up devices. */
    const val INDEX_PREFS = "nitrate-devices"
    /** Key of the backup inside a device's own display preferences. */
    const val BACKUP_KEY = "backup"
    /** Suffix for the copy kept when a reinstalled device starts backing up again. */
    const val EARLIER_SUFFIX = "-earlier"

    val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    /** Display-preferences id for one device's backup. */
    fun prefsId(deviceId: String) = "nitrate-device-" + deviceId.filter { it.isLetterOrDigit() || it == '-' }.take(64)

    /** Whether hardware results (codec tests, format choices) carry over. */
    fun sameModel(backup: BackupSummary, model: String) = backup.model.isNotBlank() && backup.model.equals(model, ignoreCase = true)

    /**
     * This device's settings after restoring [backup]: every preference from the backup; the
     * hardware results only when the backup came from the same model, otherwise this device keeps
     * its own. Plugins the backup doesn't mention keep their settings here.
     */
    fun restored(current: DeviceSettings, backup: DeviceSettings, sameModel: Boolean): DeviceSettings {
        val b = backup.playback
        val playback = if (sameModel) b else b.copy(
            overrides = current.playback.overrides,
            learnedFailures = emptyMap(),
            failedTitles = emptyMap(),
            deviceCheck = current.playback.deviceCheck,
            codecMaxHeight = current.playback.codecMaxHeight,
            eightBitOnly = current.playback.eightBitOnly,
            tenBitAllowed = current.playback.tenBitAllowed,
            speakerLayouts = current.playback.speakerLayouts,
        )
        return DeviceSettings(
            // The HDMI device this one is plugged into stays this one's.
            playback = playback.copy(hdmi = current.playback.hdmi, versions = current.playback.versions),
            pluginsEnabled = current.pluginsEnabled + backup.pluginsEnabled,
            pluginSettings = current.pluginSettings + backup.pluginSettings,
            displayProfile = backup.displayProfile ?: current.displayProfile,
        )
    }

    /**
     * What changes going from [current] to [next], in words. [pluginNames] names plugins by id;
     * [pluginDefaults] says whether a plugin is on when nobody has chosen.
     */
    fun differences(
        current: DeviceSettings,
        next: DeviceSettings,
        pluginNames: Map<String, String> = emptyMap(),
        pluginDefaults: Map<String, Boolean> = emptyMap(),
        /** Display profile names by id. */
        profileNames: Map<String, String> = emptyMap(),
    ): List<Difference> = buildList {
        if (current.displayProfile != next.displayProfile && next.displayProfile != null) {
            add(Difference(words("backup_section_display"), words("backup_display_profile"), current.displayProfile?.let { Words.plain(profileNames[it] ?: it) } ?: words("backup_built_in"), Words.plain(profileNames[next.displayProfile] ?: next.displayProfile)))
        }
        val a = current.playback
        val n = next.playback
        fun playback(setting: Words, from: Any, to: Any) { if (Words.of(from) != Words.of(to)) add(Difference(words("backup_section_playback"), setting, Words.of(from), Words.of(to))) }
        fun hardware(setting: Words, from: Any, to: Any) { if (Words.of(from) != Words.of(to)) add(Difference(words("backup_section_hardware"), setting, Words.of(from), Words.of(to))) }

        playback(words("backup_max_bitrate"), dev.nitrate.core.playback.formatBitrate(a.maxBitrate), dev.nitrate.core.playback.formatBitrate(n.maxBitrate))
        playback(words("backup_quality_away"), dev.nitrate.core.playback.formatBitrate(a.awayMaxBitrate), dev.nitrate.core.playback.formatBitrate(n.awayMaxBitrate))
        playback(words("backup_quality_mobile"), dev.nitrate.core.playback.formatBitrate(a.mobileMaxBitrate), dev.nitrate.core.playback.formatBitrate(n.mobileMaxBitrate))
        playback(words("backup_lower_quality"), onOff(a.autoLowerQuality), onOff(n.autoLowerQuality))
        playback(words("backup_max_resolution"), a.maxResolution.label, n.maxResolution.label)
        playback(words("backup_direct_play"), onOff(a.allowDirectPlay), onOff(n.allowDirectPlay))
        playback(words("backup_direct_stream"), onOff(a.allowDirectStream), onOff(n.allowDirectStream))
        playback(words("backup_sound"), dev.nitrate.core.playback.SoundMode.of(a).label, dev.nitrate.core.playback.SoundMode.of(n).label)
        playback(words("backup_upmix_stereo"), onOff(a.upmixStereo), onOff(n.upmixStereo))
        playback(words("backup_processed_as_dolby"), onOff(a.processedAsDolby), onOff(n.processedAsDolby))
        (a.speakerLayouts.keys + n.speakerLayouts.keys).sorted().forEach { k ->
            hardware(words("backup_speakers_on", k.substringAfter(':').ifBlank { k.substringBefore(':') }), a.speakerLayouts[k]?.label ?: words("backup_not_set"), n.speakerLayouts[k]?.label ?: words("backup_not_set"))
        }
        playback(words("backup_still_watching"), onOff(a.askStillWatching), onOff(n.askStillWatching))
        playback(words("backup_tunneled"), onOff(a.tunneling), onOff(n.tunneling))
        playback(words("backup_deinterlaces"), onOff(a.deinterlaceOnServer), onOff(n.deinterlaceOnServer))
        playback(words("backup_match_frame_rate"), a.frameRateMatch.label, n.frameRateMatch.label)
        playback(words("backup_stay_film_rate"), a.refreshHold.label, n.refreshHold.label)
        playback(words("backup_three_d"), a.threeD.label, n.threeD.label)
        playback(words("backup_profile7"), onOff(a.convertProfile7), onOff(n.convertProfile7))
        playback(words("backup_audio_sync"), dev.nitrate.core.playback.AudioSync.label(a.audioDelayMs), dev.nitrate.core.playback.AudioSync.label(n.audioDelayMs))
        playback(words("backup_pip"), onOff(a.pictureInPicture), onOff(n.pictureInPicture))
        playback(words("backup_swipe"), onOff(a.swipeControls), onOff(n.swipeControls))
        playback(words("backup_background_audio"), onOff(a.backgroundAudio), onOff(n.backgroundAudio))
        playback(words("backup_writing_split"), a.writingSplit.label, n.writingSplit.label)
        subtitles(a.subtitleStyle, n.subtitleStyle).forEach { (s, f, t) -> add(Difference(words("backup_section_subtitles"), s, f, t)) }

        hardware(words("backup_format_choices"), choices(a.overrides), choices(n.overrides))
        hardware(words("backup_height_limits"), list(a.codecMaxHeight.entries.map { "${it.key} ${it.value}p" }), list(n.codecMaxHeight.entries.map { "${it.key} ${it.value}p" }))
        hardware(words("backup_eight_bit_only"), list(a.eightBitOnly), list(n.eightBitOnly))
        hardware(words("backup_ten_bit_allowed"), list(a.tenBitAllowed), list(n.tenBitAllowed))

        val plugins = (current.pluginsEnabled.keys + next.pluginsEnabled.keys + current.pluginSettings.keys + next.pluginSettings.keys).sorted()
        for (id in plugins) {
            val name = pluginNames[id] ?: id
            val default = pluginDefaults[id] ?: false
            val wasOn = current.pluginsEnabled[id] ?: default
            val isOn = next.pluginsEnabled[id] ?: default
            if (wasOn != isOn) add(Difference(words("backup_section_plugins"), Words.plain(name), onOff(wasOn), onOff(isOn)))
            val before = objectOf(current.pluginSettings[id])
            val after = objectOf(next.pluginSettings[id])
            for (key in (before.keys + after.keys).sorted()) {
                val f = before[key]?.let(::show) ?: words("backup_default")
                val t = after[key]?.let(::show) ?: words("backup_default")
                if (f != t) add(Difference(words("backup_section_plugins"), words("backup_plugin_setting", name, settingName(key)), f, t))
            }
        }
    }

    private fun subtitles(a: SubtitleStyle, n: SubtitleStyle): List<Triple<Words, Words, Words>> = listOf<Triple<Words, Words, Words>>(
        Triple(words("backup_sub_size"), Words.plain("${(a.scale * 100).toInt()}%"), Words.plain("${(n.scale * 100).toInt()}%")),
        Triple(words("backup_sub_colour"), colour(a.textColor), colour(n.textColor)),
        Triple(words("backup_sub_background"), a.background.label, n.background.label),
        Triple(words("backup_sub_edge"), a.edge.label, n.edge.label),
        Triple(words("backup_sub_height"), Words.plain("${(a.bottomMargin * 100).toInt()}%"), Words.plain("${(n.bottomMargin * 100).toInt()}%")),
        Triple(words("backup_sub_styled"), a.styled.label, n.styled.label),
        Triple(words("backup_sub_in_bars"), onOff(a.inBars), onOff(n.inBars)),
    ).filter { it.second != it.third }

    private fun colour(argb: Long): Words = SubtitleStyle.COLORS.firstOrNull { it.first == argb }?.second ?: Words.plain("#" + (argb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase())
    private fun onOff(on: Boolean): Words = if (on) words("backup_on") else words("backup_off")
    private fun list(items: Collection<String>): Words = if (items.isEmpty()) words("backup_none") else Words.plain(items.sorted().joinToString(", "))

    private fun choices(overrides: Map<String, dev.nitrate.core.playback.Override>): Words =
        if (overrides.isEmpty()) words("backup_none") else overrides.entries.sortedBy { it.key }.map { words("backup_format_choice", it.key, it.value.label) }.joined(words("words_comma"))

    private fun objectOf(raw: String?): Map<String, JsonElement> =
        raw?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }.orEmpty()

    private fun show(e: JsonElement): Words = when {
        e is JsonPrimitive && e.content == "true" -> words("backup_on")
        e is JsonPrimitive && e.content == "false" -> words("backup_off")
        e is JsonPrimitive -> Words.plain(e.content)
        else -> Words.plain(e.toString())
    }

    /** "backupToServer" → "Backup to server". */
    private fun settingName(key: String): String =
        key.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2").lowercase().replaceFirstChar { it.uppercase() }
}
