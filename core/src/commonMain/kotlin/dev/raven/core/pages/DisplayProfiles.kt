package dev.raven.core.pages

import kotlinx.serialization.Serializable

/** A named set of display settings a device uses. Built-in ones are never changed. */
@Serializable
data class DisplayProfile(val id: String, val name: String)

/** Which built-in profile a device starts on. */
enum class DeviceKind(val builtInId: String) { TV("tv"), PHONE("phone"), TABLET("tablet") }

/**
 * Display profiles: each device uses one profile (its choice is kept on the device), so the TV,
 * a phone and a tablet can each look their own way. A user's display settings are a flat map of
 * names to JSON (synced to the server); profile settings are stored under "p:<profile>:<name>",
 * and a few things stay the same on every device ([isShared]).
 *
 * The built-in profiles (TV, Phone, Tablet) hold Raven's defaults and nothing is ever saved to
 * them: choosing one starts a new named profile from it, and a change made while a device is still
 * on one saves into a new profile instead.
 */
object DisplayProfiles {
    val BUILT_IN = listOf(DisplayProfile("tv", "TV"), DisplayProfile("phone", "Phone"), DisplayProfile("tablet", "Tablet"))

    /** The list of the user's own profiles. */
    const val PROFILES = "profiles"
    /** Settings that follow the user everywhere (spoiler hiding). */
    const val SHARED = "shared"
    /** The profile made from settings saved before profiles existed. */
    const val MIGRATED_ID = "migrated"

    private const val ROWS = "rows"
    private const val PREFS = "prefs"
    private const val VIEW = "view:"
    private const val LAYOUT = "layout:"
    private const val PAGES = "pages"
    private const val TRACKS = "tracks"
    /** One entry per audiobook ("bookmarks:<item id>"), so devices adding at once merge book by book. */
    const val BOOKMARKS = "bookmarks:"
    /** One entry per trip being packed for ("trip:<id>"), and one per device that can pack ("packer:<device id>"). */
    const val TRIP = "trip:"
    const val PACKER = "packer:"
    /**
     * One entry per playlist with its own record ("plrecord:<playlist id>": watched entries, resume
     * points, where it's at). Was "plrec:", whose records started from the user's own watching; those
     * are dropped ([OLD_PLAYLIST_RECORD]).
     */
    const val PLAYLIST_RECORD = "plrecord:"
    /** One entry per watchlist ("watchlist:<list id>": its name and titles, core `playlists/Watchlist`); each title's place on it is a [PLAYLIST_RECORD]. */
    const val WATCHLIST = "watchlist:"
    /** One entry per show or film with its own title-theme choices ("ttheme:<id>", core `themes/TitleThemeChoice`); belongs to the profile. */
    const val TITLE_THEME = "ttheme:"
    /**
     * Writing that follows the writer ("writing:goal", the daily goal; "writing:words", their own
     * spelling words; "writing:days:<device id>", what each device counted, added together).
     */
    const val WRITING = "writing:"
    /** How often each quick reply was sent (core `companion/QuickReplies`), for the most used ones on every device. */
    const val REPLIES = "replies"
    /** The old records' entries, removed wherever they're found. */
    const val OLD_PLAYLIST_RECORD = "plrec:"

    /** Entries holding many choices of their own: display settings, each row's look, shared settings, each show's languages, each reply's count. */
    private val MADE_OF_CHOICES = setOf(PREFS, ROWS, SHARED, TRACKS, REPLIES)

    fun isBuiltIn(id: String) = BUILT_IN.any { it.id == id }

    /**
     * Stays the same on every device: custom pages (and their rows), per-series languages,
     * audiobook bookmarks, saved layouts, the profile list and shared settings. Everything else belongs to a profile.
     */
    fun isShared(name: String) = name == PAGES || name == TRACKS || name == PROFILES || name == SHARED || name == REPLIES || name.startsWith(BOOKMARKS) || name.startsWith(TRIP) || name.startsWith(PACKER) || name.startsWith(PLAYLIST_RECORD) || name.startsWith(WATCHLIST) || name.startsWith(WRITING) ||
        name.startsWith(SavedLayouts.PREFIX) ||
        name.startsWith(LAYOUT + PageKeys.custom(""))

    /** Where [name] is stored for [profileId]. */
    fun scoped(profileId: String, name: String) = if (isShared(name)) name else "p:$profileId:$name"

    /** The prefix of every entry in [profileId]. */
    fun prefix(profileId: String) = "p:$profileId:"

    /** True when [entries] are from before profiles (profile settings stored without a prefix). */
    fun isLegacy(entries: Map<String, String>) = PROFILES !in entries && entries.keys.any { !it.startsWith("p:") && !isShared(it) }

    /**
     * Turns settings saved before profiles into one profile named [name] ("My settings" in English): profile settings move
     * under its prefix, shared ones stay; [hideSpoilers] (read from the old prefs) becomes shared.
     */
    fun migrate(entries: Map<String, String>, name: String, sharedJson: (Map<String, String>) -> String?): Map<String, String> {
        if (!isLegacy(entries)) return entries
        val out = mutableMapOf<String, String>()
        entries.forEach { (name, raw) -> if (isShared(name) || name.startsWith("p:")) out[name] = raw else out[prefix(MIGRATED_ID) + name] = raw }
        sharedJson(entries)?.let { out[SHARED] = it }
        out[PROFILES] = profilesJson(listOf(DisplayProfile(MIGRATED_ID, name)))
        return out
    }

    /** A copy of every entry of [from] under [to] (nothing, for a built-in). */
    fun copy(entries: Map<String, String>, from: String, to: String): Map<String, String> =
        entries.filterKeys { it.startsWith(prefix(from)) }.mapKeys { (k, _) -> prefix(to) + k.removePrefix(prefix(from)) }

    /** The entries without any of [profileId]'s. */
    fun without(entries: Map<String, String>, profileId: String): Map<String, String> = entries.filterKeys { !it.startsWith(prefix(profileId)) }

    fun profilesJson(list: List<DisplayProfile>): String =
        kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(DisplayProfile.serializer()), list)

    fun profilesOf(entries: Map<String, String>): List<DisplayProfile> = entries[PROFILES]
        ?.let { runCatching { kotlinx.serialization.json.Json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(DisplayProfile.serializer()), it) }.getOrNull() }
        .orEmpty()

    /**
     * Three-way merge of a user's settings, entry by entry: what changed here since the last sync
     * ([base]) wins, everything else comes from the server. So two devices changing different
     * settings never undo each other. An entry both changed merges choice by choice where it's made of
     * choices ([MADE_OF_CHOICES]), and title by title where it's a list or a playlist's record
     * ([ListEntries]). A null value is "removed".
     */
    fun merge(base: Map<String, String>, local: Map<String, String>, remote: Map<String, String>): Map<String, String> {
        val out = remote.toMutableMap()
        for (key in base.keys + local.keys) {
            val mine = local[key]
            if (mine == base[key]) continue
            val theirs = remote[key]
            out[key] = when {
                mine == null -> { out.remove(key); continue }
                theirs != null && theirs != base[key] && key.substringAfterLast(':') in MADE_OF_CHOICES ->
                    dev.raven.core.settings.SettingsJson.merge(base[key], mine, theirs) ?: mine
                theirs != null && theirs != base[key] -> ListEntries.merge(key, base[key], mine, theirs) ?: mine
                else -> mine
            }
        }
        // The profile list merges profile by profile too: added on either side, removed on either
        // side, renamed here or there.
        val b = profilesOf(base).associateBy { it.id }
        val l = profilesOf(local).associateBy { it.id }
        val r = profilesOf(remote).associateBy { it.id }
        val gone = (b.keys - l.keys) + (b.keys - r.keys)
        val merged = (r.keys + l.keys).filter { it !in gone }.map { id -> l[id]?.takeIf { it != b[id] } ?: r[id] ?: l.getValue(id) }
        if (merged.isNotEmpty()) out[PROFILES] = profilesJson(merged) else out.remove(PROFILES)
        return out
    }
}
