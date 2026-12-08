package dev.nitrate.core.account

import dev.nitrate.core.companion.CompanionInfo
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/**
 * The Nitrate Companion plugin as server-side settings show it: whether it's installed and
 * answering, its version, which of its features are on, and how much spoken-line search has
 * indexed (which tells the nightly task is running).
 */
object CompanionStatus {
    /** A feature Nitrate knows: its id in the plugin's answer, what it's called and what it does. */
    data class Feature(val id: String, val label: Words, val what: Words)

    /** Every feature Nitrate knows. */
    val FEATURES = listOf(
        Feature("chat", words("cs_chat"), words("cs_chat_what")),
        Feature("scripts", words("cs_scripts"), words("cs_scripts_what")),
        Feature("channels", words("cs_channels"), words("cs_channels_what")),
        Feature("partners", words("cs_partners"), words("cs_partners_what")),
        Feature("sso", words("cs_sso"), words("cs_sso_what")),
        Feature("lines", words("cs_lines"), words("cs_lines_what")),
        Feature("diary", words("cs_diary"), words("cs_diary_what")),
        Feature("together", words("cs_together"), words("cs_together_what")),
        Feature("devices", words("cs_devices"), words("cs_devices_what")),
        Feature("reports", words("cs_reports"), words("cs_reports_what")),
        Feature("testclips", words("cs_testclips"), words("cs_testclips_what")),
        Feature("credits", words("cs_credits"), words("cs_credits_what")),
        Feature("comics", words("cs_comics"), words("cs_comics_what")),
        Feature("intros", words("cs_intros"), words("cs_intros_what")),
    )

    /**
     * [info]: the plugin's answer (null: not installed, the server doesn't know its address) or
     * the failure asking; [indexed]: titles and lines spoken-line search has so far, when known.
     */
    fun group(info: Result<CompanionInfo?>, indexed: Pair<Int, Long>? = null): ServerSettingsGroup {
        val title = words("cs_title")
        val where = words("cs_where")
        val companion = info.getOrElse { e ->
            val why = e.message?.let(Words::plain) ?: words("cs_no_answer")
            return ServerSettingsGroup(
                title, where,
                listOf(ServerSetting(words("cs_plugin"), words("cs_not_answering"), SettingReach.APPLIES, words("cs_not_answering_note", why))),
            )
        } ?: return ServerSettingsGroup(
            title, where,
            listOf(ServerSetting(words("cs_plugin"), words("cs_not_installed"), SettingReach.APPLIES, words("cs_not_installed_note"))),
        )
        val known = FEATURES.map { it.id }.toSet()
        val features = FEATURES.map { f ->
            val on = f.id in companion.features
            val note = when {
                on && f.id == "lines" -> indexed?.let { (titles, lines) ->
                    if (titles == 0) words("cs_lines_none") else words("cs_lines_indexed", titles, lines)
                }
                on -> f.what
                f.id == "sso" -> words("cs_off_sso", f.what)
                else -> words("cs_off", f.what)
            }
            ServerSetting(f.label, if (on) words("ss_on") else words("ss_off"), SettingReach.APPLIES, note)
        }
        val unknown = (companion.features - known).sorted()
        return ServerSettingsGroup(
            title, where,
            listOf(ServerSetting(words("cs_plugin"), words("cs_answering"), SettingReach.APPLIES), ServerSetting(words("cs_version"), Words.plain(companion.version), SettingReach.INFO)) +
                features +
                listOfNotNull(unknown.takeIf { it.isNotEmpty() }?.let { ServerSetting(words("cs_newer"), Words.plain(it.joinToString()), SettingReach.INFO, words("cs_newer_note")) }),
        )
    }
}
