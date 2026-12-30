package dev.raven.core.backup

import dev.raven.core.playback.DeviceCapabilities
import dev.raven.core.playback.DeviceCheck
import dev.raven.core.playback.PlaybackSettings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * What a playback setting describes, which decides when a backup from another device brings it: two
 * devices of one model can stand in two homes, with different TVs and sound systems.
 */
enum class Belongs {
    /** The user's taste: always copied. */
    PREFERENCE,

    /** What this model's hardware does: copied only from the same model. */
    HARDWARE,

    /** The TV, receiver and speakers it's connected to: copied only when the user says they're the same ones. */
    ROOM,

    /** Facts noted on this device: never copied from another. */
    HERE,
}

object SettingsBelonging {
    /** Every field of [PlaybackSettings], by name (`SettingsBelongingTest` fails on one missing here). */
    val OF: Map<String, Belongs> = buildMap {
        fun put(b: Belongs, vararg names: String) = names.forEach { put(it, b) }
        put(
            Belongs.PREFERENCE,
            PlaybackSettings::maxBitrate.name, PlaybackSettings::awayMaxBitrate.name, PlaybackSettings::mobileMaxBitrate.name,
            PlaybackSettings::autoLowerQuality.name, PlaybackSettings::maxResolution.name, PlaybackSettings::allowDirectPlay.name,
            PlaybackSettings::allowDirectStream.name, PlaybackSettings::subtitleStyle.name, PlaybackSettings::backgroundAudio.name,
            PlaybackSettings::swipeControls.name, PlaybackSettings::pictureInPicture.name, PlaybackSettings::frameRateMatch.name,
            PlaybackSettings::nightMode.name, PlaybackSettings::dialogueBoost.name, PlaybackSettings::fullerDialogue.name,
            PlaybackSettings::upmixStereo.name, PlaybackSettings::askStillWatching.name, PlaybackSettings::levelling.name,
            PlaybackSettings::refreshHold.name, PlaybackSettings::shareWithAdmin.name, PlaybackSettings::convertProfile7.name,
            PlaybackSettings::writingSplit.name, PlaybackSettings::autoResync.name, PlaybackSettings::convertSize.name,
            PlaybackSettings::systemKeyboard.name,
        )
        put(
            Belongs.HARDWARE,
            // (Of these two only a part: [overrides], [deviceCheck] below.)
            PlaybackSettings::overrides.name, PlaybackSettings::deviceCheck.name,
            PlaybackSettings::ravenDecoder.name, PlaybackSettings::codecMaxHeight.name, PlaybackSettings::codecMaxLevel.name,
            PlaybackSettings::codecMaxRefs.name, PlaybackSettings::eightBitOnly.name, PlaybackSettings::tenBitAllowed.name,
            PlaybackSettings::burnInSubtitles.name, PlaybackSettings::tunneling.name, PlaybackSettings::deinterlaceOnServer.name,
            PlaybackSettings::ownMeterCorrection.name,
        )
        put(
            Belongs.ROOM,
            PlaybackSettings::audioDelayMs.name, PlaybackSettings::speakerLayouts.name, PlaybackSettings::threeD.name,
            PlaybackSettings::decodeHere.name, PlaybackSettings::dtsCoreOnly.name, PlaybackSettings::processedAsDolby.name,
            PlaybackSettings::measuredSync.name, PlaybackSettings::receiver.name, PlaybackSettings::receiverBrands.name,
            PlaybackSettings::receiverModels.name, PlaybackSettings::tvBrand.name, PlaybackSettings::tvModel.name,
            PlaybackSettings::wiring.name, PlaybackSettings::tvHdr.name, PlaybackSettings::meterCorrections.name,
        )
        put(
            Belongs.HERE,
            PlaybackSettings::hdmi.name, PlaybackSettings::versions.name, PlaybackSettings::wiringFound.name,
            PlaybackSettings::straightIn.name, PlaybackSettings::sheetKept.name, PlaybackSettings::troubles.name,
            PlaybackSettings::playQuality.name, PlaybackSettings::libraryFormats.name, PlaybackSettings::speakerAskLater.name,
            // (Stamped again as the restore is written: `FormatChoices.stamp`.)
            PlaybackSettings::setBy.name,
            PlaybackSettings::learnedFailures.name, PlaybackSettings::failedTitles.name, PlaybackSettings::useLearnedFailures.name,
        )
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    /** This device's settings ([current]) with what another device's [backup] brings here. */
    fun restored(current: PlaybackSettings, backup: PlaybackSettings, sameModel: Boolean, sameRoom: Boolean): PlaybackSettings {
        val here = json.encodeToJsonElement(PlaybackSettings.serializer(), current).jsonObject
        val there = json.encodeToJsonElement(PlaybackSettings.serializer(), backup).jsonObject
        val out = here.toMutableMap()
        for ((name, belongs) in OF) {
            val comes = when (belongs) {
                Belongs.PREFERENCE -> true
                Belongs.HARDWARE -> sameModel
                Belongs.ROOM -> sameRoom
                Belongs.HERE -> false
            }
            if (!comes) continue
            val value = there[name]
            // (Defaults are left out of the JSON, so nothing there is the default.)
            if (value == null) out.remove(name) else out[name] = value
        }
        val merged = json.decodeFromJsonElement(PlaybackSettings.serializer(), JsonObject(out))
        if (!sameModel) return merged
        return merged.copy(
            // HDR and audio formats depend on the TV and receiver too: only the picture codecs are the model's own.
            overrides = if (sameRoom) backup.overrides else current.overrides.filterKeys { !isPictureCodec(it) } + backup.overrides.filterKeys { isPictureCodec(it) },
            deviceCheck = if (sameRoom) backup.deviceCheck ?: current.deviceCheck else decoderResults(current.deviceCheck, backup.deviceCheck),
        )
    }

    private fun isPictureCodec(id: String) = id in DeviceCapabilities.VIDEO_CODECS

    /** The playback test's results from [there] that only the device decides (what it decoded itself); this device's own come first. */
    private fun decoderResults(here: DeviceCheck?, there: DeviceCheck?): DeviceCheck? {
        if (there == null) return here
        return there.copy(
            clips = there.clips.filterValues { it.passthrough != true } + here?.clips.orEmpty(),
            // What was seen on the TV, its refresh rate and the receiver's timing are found out here.
            refresh = here?.refresh, seen = here?.seen.orEmpty(), sound = here?.sound.orEmpty(),
        )
    }
}
