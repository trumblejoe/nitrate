package dev.raven.core.backup

import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.words.code
import dev.raven.core.words.isBlank
import dev.raven.core.words.joined
import dev.raven.core.playback.Equipment
import dev.raven.core.playback.PlaybackSettings
import dev.raven.core.playback.SubtitleStyle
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
    const val INDEX_PREFS = "raven-devices"
    /** Key of the backup inside a device's own display preferences. */
    const val BACKUP_KEY = "backup"
    /** Suffix for the copy kept when a reinstalled device starts backing up again. */
    const val EARLIER_SUFFIX = "-earlier"

    val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    /** Display-preferences id for one device's backup. */
    fun prefsId(deviceId: String) = "raven-device-" + deviceId.filter { it.isLetterOrDigit() || it == '-' }.take(64)

    /** Whether hardware results (codec tests, format choices) carry over. */
    fun sameModel(backup: BackupSummary, model: String) = backup.model.isNotBlank() && backup.model.equals(model, ignoreCase = true)

    /** Whether [backupId] is [deviceId]'s own backup, the one kept from before a reinstall included. */
    fun ownDevice(backupId: String, deviceId: String) = deviceId.isNotBlank() && backupId.removeSuffix(EARLIER_SUFFIX) == deviceId

    /**
     * This device's settings after restoring [backup]. Its own backup ([ownDevice]) brings everything.
     * Another device's brings the user's preferences, the hardware's results only from the same model,
     * and what belongs to the TV and sound system only when the user says they're the same ones
     * ([sameRoom]; which is which: [SettingsBelonging]). Plugins the backup doesn't mention keep their
     * settings here.
     */
    fun restored(current: DeviceSettings, backup: DeviceSettings, sameModel: Boolean, sameRoom: Boolean = false, ownDevice: Boolean = false): DeviceSettings = DeviceSettings(
        playback = if (ownDevice) {
            // The HDMI device this one is plugged into now stays.
            backup.playback.copy(hdmi = current.playback.hdmi, versions = current.playback.versions)
        } else {
            SettingsBelonging.restored(current.playback, backup.playback, sameModel, sameRoom)
        },
        pluginsEnabled = current.pluginsEnabled + backup.pluginsEnabled,
        pluginSettings = current.pluginSettings + backup.pluginSettings,
        displayProfile = backup.displayProfile ?: current.displayProfile,
    )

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
        // Always listed when [changed], even where both would read the same.
        fun line(section: Words, setting: Words, changed: Boolean, from: Words, to: Words) {
            if (!changed) return
            if (from != to) add(Difference(section, setting, from, to))
            else add(Difference(section, setting, words("backup_current_settings"), words("backup_different_values")))
        }
        fun tested(setting: Words, changed: Boolean, from: Words, to: Words) = line(words("backup_section_hardware"), setting, changed, from, to)
        fun room(setting: Words, changed: Boolean, from: Words, to: Words) = line(words("backup_section_room"), setting, changed, from, to)

        playback(words("backup_max_bitrate"), dev.raven.core.playback.formatBitrate(a.maxBitrate), dev.raven.core.playback.formatBitrate(n.maxBitrate))
        playback(words("backup_quality_away"), dev.raven.core.playback.formatBitrate(a.awayMaxBitrate), dev.raven.core.playback.formatBitrate(n.awayMaxBitrate))
        playback(words("backup_quality_mobile"), dev.raven.core.playback.formatBitrate(a.mobileMaxBitrate), dev.raven.core.playback.formatBitrate(n.mobileMaxBitrate))
        playback(words("backup_lower_quality"), onOff(a.autoLowerQuality), onOff(n.autoLowerQuality))
        playback(words("backup_max_resolution"), a.maxResolution.label, n.maxResolution.label)
        playback(words("backup_direct_play"), onOff(a.allowDirectPlay), onOff(n.allowDirectPlay))
        playback(words("backup_direct_stream"), onOff(a.allowDirectStream), onOff(n.allowDirectStream))
        playback(words("backup_sound"), dev.raven.core.playback.SoundMode.of(a).label, dev.raven.core.playback.SoundMode.of(n).label)
        if (dev.raven.core.playback.SoundMode.of(a) == dev.raven.core.playback.SoundMode.of(n)) {
            playback(words("checkup_undo_night_mode"), onOff(a.nightMode), onOff(n.nightMode))
            playback(words("checkup_undo_dialogue_boost"), onOff(a.dialogueBoost), onOff(n.dialogueBoost))
            playback(words("checkup_undo_fuller_dialogue"), onOff(a.fullerDialogue), onOff(n.fullerDialogue))
        }
        playback(words("backup_levelling"), a.levelling.label, n.levelling.label)
        playback(words("checkup_undo_resync"), onOff(a.autoResync), onOff(n.autoResync))
        playback(words("backup_convert_size"), a.convertSize.label, n.convertSize.label)
        playback(words("backup_share_admin"), onOff(a.shareWithAdmin), onOff(n.shareWithAdmin))
        playback(words("backup_upmix_stereo"), onOff(a.upmixStereo), onOff(n.upmixStereo))
        playback(words("backup_still_watching"), onOff(a.askStillWatching), onOff(n.askStillWatching))
        playback(words("backup_match_frame_rate"), a.frameRateMatch.label, n.frameRateMatch.label)
        playback(words("backup_stay_film_rate"), a.refreshHold.label, n.refreshHold.label)
        playback(words("backup_profile7"), onOff(a.convertProfile7), onOff(n.convertProfile7))
        playback(words("backup_pip"), onOff(a.pictureInPicture), onOff(n.pictureInPicture))
        playback(words("backup_swipe"), onOff(a.swipeControls), onOff(n.swipeControls))
        playback(words("backup_background_audio"), onOff(a.backgroundAudio), onOff(n.backgroundAudio))
        playback(words("backup_writing_split"), a.writingSplit.label, n.writingSplit.label)
        playback(words("backup_system_keyboard"), onOff(a.systemKeyboard), onOff(n.systemKeyboard))
        subtitles(a.subtitleStyle, n.subtitleStyle).forEach { (s, f, t) -> add(Difference(words("backup_section_subtitles"), s, f, t)) }

        hardware(words("backup_format_choices"), choices(a.overrides), choices(n.overrides))
        hardware(words("backup_height_limits"), list(a.codecMaxHeight.entries.map { "${it.key} ${it.value}p" }), list(n.codecMaxHeight.entries.map { "${it.key} ${it.value}p" }))
        hardware(words("backup_eight_bit_only"), list(a.eightBitOnly), list(n.eightBitOnly))
        hardware(words("backup_ten_bit_allowed"), list(a.tenBitAllowed), list(n.tenBitAllowed))
        hardware(words("backup_raven_decoder"), list(a.ravenDecoder), list(n.ravenDecoder))
        hardware(words("backup_level_limits"), limits(a.codecMaxLevel), limits(n.codecMaxLevel))
        hardware(words("backup_ref_limits"), limits(a.codecMaxRefs), limits(n.codecMaxRefs))
        hardware(words("backup_burn_in"), list(a.burnInSubtitles), list(n.burnInSubtitles))
        hardware(words("backup_tunneled"), onOff(a.tunneling), onOff(n.tunneling))
        hardware(words("backup_deinterlaces"), onOff(a.deinterlaceOnServer), onOff(n.deinterlaceOnServer))
        tested(words("backup_test_results"), a.deviceCheck != n.deviceCheck, day(a.deviceCheck), day(n.deviceCheck))
        tested(words("backup_phone_timing"), a.ownMeterCorrection != n.ownMeterCorrection, ms(a.ownMeterCorrection), ms(n.ownMeterCorrection))

        room(words("backup_tv_model"), a.tvBrand != n.tvBrand || a.tvModel != n.tvModel, plainOrNotSet(Equipment.tvLabel(a)), plainOrNotSet(Equipment.tvLabel(n)))
        room(words("backup_tv_hdr"), a.tvHdr != n.tvHdr, yesNo(a.tvHdr), yesNo(n.tvHdr))
        room(words("backup_wiring"), a.wiring != n.wiring, a.wiring?.label ?: words("backup_not_set"), n.wiring?.label ?: words("backup_not_set"))
        room(words("backup_three_d"), a.threeD != n.threeD, a.threeD.label, n.threeD.label)
        (a.speakerLayouts.keys + n.speakerLayouts.keys).sorted().forEach { k ->
            room(words("backup_speakers_on", k.substringAfter(':').ifBlank { k.substringBefore(':') }), a.speakerLayouts[k] != n.speakerLayouts[k], a.speakerLayouts[k]?.label ?: words("backup_not_set"), n.speakerLayouts[k]?.label ?: words("backup_not_set"))
        }
        room(words("checkup_undo_receiver_models"), a.receiverBrands != n.receiverBrands || a.receiverModels != n.receiverModels, receivers(a), receivers(n))
        room(words("backup_network_receiver"), a.receiver != n.receiver, plainOrNotSet(a.receiver?.label), plainOrNotSet(n.receiver?.label))
        room(words("backup_audio_sync"), a.audioDelayMs != n.audioDelayMs, Words.of(dev.raven.core.playback.AudioSync.label(a.audioDelayMs)), Words.of(dev.raven.core.playback.AudioSync.label(n.audioDelayMs)))
        room(words("checkup_undo_measured_sync"), a.measuredSync != n.measuredSync, measured(a), measured(n))
        room(words("backup_phone_corrections"), a.meterCorrections != n.meterCorrections, limits(a.meterCorrections), limits(n.meterCorrections))
        room(words("checkup_undo_decoded_here"), a.decodeHere != n.decodeHere, list(a.decodeHere), list(n.decodeHere))
        room(words("checkup_undo_dts"), a.dtsCoreOnly != n.dtsCoreOnly || a.dtsOutput != n.dtsOutput, a.dtsOutput.label, n.dtsOutput.label)
        room(words("backup_processed_as_dolby"), a.processedAsDolby != n.processedAsDolby, onOff(a.processedAsDolby), onOff(n.processedAsDolby))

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

    private fun limits(entries: Map<String, Int>): Words = list(entries.map { "${it.key} ${it.value}" })
    private fun plainOrNotSet(text: String?): Words = text?.takeIf { it.isNotBlank() }?.let { Words.plain(it) } ?: words("backup_not_set")
    private fun yesNo(answer: Boolean?): Words = when (answer) { null -> words("backup_not_set"); true -> words("backup_yes"); false -> words("backup_no") }
    private fun ms(value: Int?): Words = value?.let { Words.of(dev.raven.core.playback.AudioSync.label(it)) } ?: words("backup_not_set")
    private fun day(check: dev.raven.core.playback.DeviceCheck?): Words = check?.let { Words.of(dev.raven.core.model.AirDates.full(it.atMs)) } ?: words("backup_none")
    private fun receivers(s: PlaybackSettings): Words = list((s.receiverBrands.keys + s.receiverModels.keys).map { Equipment.receiverLabel(s, it).ifBlank { Equipment.OTHER } })
    private fun measured(s: PlaybackSettings): Words {
        val labels = s.measuredSync.map { (key, m) -> if (m.label.isBlank) Words.plain(key) else m.label }
        return if (labels.isEmpty()) words("backup_none") else labels.sortedBy { it.code() }.joined(words("words_comma"))
    }

    private fun choices(overrides: Map<String, dev.raven.core.playback.Override>): Words =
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
