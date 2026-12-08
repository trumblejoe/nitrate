package dev.nitrate.core.settings

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/**
 * Where a setting applies, shown with it so it's clear what follows you: this device only
 * (playback settings, never synced), the display profile this device uses (synced to the devices
 * on that profile), or every device signed in as you.
 */
enum class SettingScope {
    DEVICE,
    PROFILE,
    EVERYWHERE,
    ;

    /** On a TV or another device ([tv]); [profile] the display profile's name. */
    fun label(tv: Boolean, profile: String?): Words = when (this) {
        DEVICE -> if (tv) words("scope_this_tv") else words("scope_this_phone")
        PROFILE -> if (profile != null) words("scope_profile_named", profile) else words("scope_profile")
        EVERYWHERE -> words("scope_everywhere")
    }
}
