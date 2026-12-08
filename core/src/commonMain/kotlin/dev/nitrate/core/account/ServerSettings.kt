package dev.nitrate.core.account

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/** Where a server-side setting matters. */
enum class SettingReach(val label: Words) {
    /** The server applies it to what Nitrate asks for, or Nitrate reads it. */
    APPLIES(words("ss_reach_applies")),
    /** Only Jellyfin's own apps (web, its Android app) use it; Nitrate has its own way. */
    JELLYFIN_APPS(words("ss_reach_jellyfin_apps")),
    /** About the account or server, for reference. */
    INFO(words("ss_reach_info")),
}

/** One setting kept on the Jellyfin server, as the user's account has it. */
data class ServerSetting(val label: Words, val value: Words, val reach: SettingReach, val note: Words? = null)

data class ServerSettingsGroup(val title: Words, val where: Words?, val settings: List<ServerSetting>)

/** Everything about the signed-in account that's set on the Jellyfin server rather than on this device. */
data class ServerSettings(val groups: List<ServerSettingsGroup>) {
    /** As plain text, for copying, with [say] putting the words into the app's language. */
    suspend fun render(say: suspend (Words) -> String): String = buildString {
        groups.forEach { g ->
            append("== ${say(g.title)} ==\n")
            g.where?.let { append(say(words("ss_render_where", it))).append('\n') }
            g.settings.forEach { s ->
                append(say(words("ss_render_line", s.label, s.value, s.reach.label))).append('\n')
                s.note?.let { append("  ").append(say(it)).append('\n') }
            }
            append('\n')
        }
    }.trimEnd() + "\n"
}
