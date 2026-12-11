package dev.nitrate.android.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * The version (media source) chosen for a title on its details page, until the app closes; the
 * player plays that one. No choice means the server's best for this device (see resolvePlayback).
 */
object VersionChoices {
    private val chosen = MutableStateFlow(emptyMap<String, String>())

    operator fun get(itemId: String): String? = chosen.value[itemId]

    /** [versionId] null goes back to automatic. */
    fun set(itemId: String, versionId: String?) = chosen.update { if (versionId == null) it - itemId else it + (itemId to versionId) }
}

/** The chat picked on details pages, for the playback each starts (see [dev.nitrate.core.companion.ChatPicks]). */
val ChatChoices = dev.nitrate.core.companion.ChatPicks()

/**
 * A details page's Chat choice ("What it starts with"), following the page's Group/Individual pill
 * ([viewing]: the watch group, null for Individual): whether it's offered for the part Play starts
 * ([choosable]), that viewing's conversations on it (older ones to replay, hearts, Start a new
 * conversation, open to anyone in the group), asked for only when the choice is opened
 * ([threads]), and what it starts on ([chatOn]: the user's setting).
 */
class DetailsChat(
    val choosable: (dev.nitrate.core.model.MediaItem) -> Boolean,
    /** Group: that group's threads; Individual: the user's own and those shared with them. One request. */
    val threads: suspend (dev.nitrate.core.model.MediaItem) -> dev.nitrate.core.companion.ChatLists,
    val chatOn: (dev.nitrate.core.pages.DisplayPrefs) -> Boolean,
    /** Makes a thread a favourite of the user's, or not (never deleted by the server's time rules). */
    val favourite: suspend (dev.nitrate.core.model.MediaItem, String, Boolean) -> Unit = { _, _, _ -> },
    /** Someone in the group starts a new thread on the title (a rewatch). */
    val startThread: suspend (dev.nitrate.core.model.MediaItem, String) -> Unit = { _, _ -> },
    /** The user starts a new Individual thread on the title. */
    val startSolo: suspend (dev.nitrate.core.model.MediaItem) -> Unit = { },
    /** Who the user can share an Individual thread with (never private accounts). */
    val shareChoices: suspend (threadId: String) -> dev.nitrate.core.companion.ShareChoices = { dev.nitrate.core.companion.ShareChoices(emptyList(), emptyList()) },
    /** Shares the user's Individual thread (a live link) with groups, people and typed names; the answer is always "Shared". */
    val share: suspend (threadId: String, groupIds: List<String>, userIds: List<String>, names: List<String>) -> Unit = { _, _, _, _ -> },
    /** Stops sharing it with these groups and people (both null: everyone). */
    val unshare: suspend (threadId: String, groupIds: List<String>?, userIds: List<String>?) -> Unit = { _, _, _ -> },
    /** Deletes the user's Individual thread (gone for everyone it was shared with). */
    val delete: suspend (threadId: String) -> Unit = { },
    /** The watch group the page is watched in (null: Individual): what the lists are kept against. */
    val viewing: String? = null,
)
