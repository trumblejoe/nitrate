package dev.raven.android

import dev.raven.core.pages.DisplayProfiles
import kotlinx.coroutines.flow.first

/**
 * A display profile just made on this device ([name], from the one called [from]), until it's said how it should look
 * (`docs/features/settings.md`). It's in use already, so leaving the question keeps it as it started.
 */
data class NewProfile(val userId: String, val name: String, val from: String, val start: Start) {
    /** What it started as: a copy of the profile in use until now, a copy of another one, or Raven's defaults (a built-in profile). */
    enum class Start { IN_USE, OTHER, DEFAULTS }
}

/** Starts a display profile called [name] from [from], uses it here and asks how it should look. */
suspend fun AppContainer.startProfile(name: String, from: String) {
    val user = server.userId ?: return
    val using = displaySettings.activeProfile(user).first()
    val called = (DisplayProfiles.BUILT_IN + displaySettings.profiles(user).first()).firstOrNull { it.id == from }?.name ?: return
    displaySettings.createProfile(user, name, from)
    newProfile.value = NewProfile(
        user, name.trim(), called,
        when { DisplayProfiles.isBuiltIn(from) -> NewProfile.Start.DEFAULTS; from == using -> NewProfile.Start.IN_USE; else -> NewProfile.Start.OTHER },
    )
}
