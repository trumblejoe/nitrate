package dev.nitrate.android.themes

import dev.nitrate.android.storage.DisplaySettingsStore
import dev.nitrate.core.pages.DisplayProfiles
import dev.nitrate.core.themes.TitleThemeChoice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.Json

/**
 * Each show's (or film's) own title-theme choices, in its `ttheme:<id>` display-settings entry
 * (per display profile, synced like the rest of them), kept apart from the per-page switch: turning
 * title themes off and on again leaves these as they were. The default choice removes the entry.
 */
class TitleThemeChoices(private val settings: DisplaySettingsStore, private val userId: () -> String?) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    /** [ownerId]'s choice (core `themes/themeOwnerId`), the default until one is made. */
    fun choice(ownerId: String): Flow<TitleThemeChoice> {
        val user = userId() ?: return flowOf(TitleThemeChoice())
        return settings.stored(user, DisplayProfiles.TITLE_THEME + ownerId, TitleThemeChoice())
    }

    suspend fun save(ownerId: String, choice: TitleThemeChoice) {
        val user = userId() ?: return
        val raw = if (choice == TitleThemeChoice()) null else json.encodeToString(TitleThemeChoice.serializer(), choice)
        settings.saveEntry(user, DisplayProfiles.TITLE_THEME + ownerId, raw)
    }
}
