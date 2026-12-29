package dev.nitrate.core.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A question the TV is asking on screen ("Still watching?", Up Next, a scene in the credits, its
 * Checkup asking for a phone), sent to the user's phones so it can be answered from the remote too. Carried as Jellyfin messages
 * between the user's own sessions (headers [PROMPT], [PROMPT_GONE], [ANSWER]), so no plugin is
 * needed; apps never show these as messages.
 */
@Serializable
data class RemotePrompt(
    /** Unique per question, so a late answer to an old one is ignored. */
    val id: String,
    val kind: Kind,
    /** The asking device's id (the phone matches it to the session it's controlling). */
    val deviceId: String,
    /**
     * Data, never sentences (the phone words the question in its own language): UP_NEXT and
     * STILL_WATCHING the next title's name, [detail] its episode label; CREDIT_SCENE the scene's
     * [dev.nitrate.core.playback.CreditSkipper.code]; LOCKED_ON_TV the rating; CHECK_WITH_PHONE the TV's name.
     */
    val title: String,
    val detail: String? = null,
    val choices: List<Choice>,
    /** CHECK_WITH_PHONE: what the phone runs for this TV ([dev.nitrate.core.setup.PhoneCheck]). */
    val check: dev.nitrate.core.setup.PhoneCheckPlan? = null,
) {
    /**
     * CHECK_WITH_PHONE: the TV's Checkup asks a phone to open "Check with your phone" for it (not a
     * question about what plays: the phone asks it over any page, and opening the page answers it).
     */
    /** LOCKED_ON_TV: a locked title waits for the parent PIN on the TV (no choices: the PIN never leaves the TV). */
    enum class Kind { STILL_WATCHING, UP_NEXT, CREDIT_SCENE, CHECK_WITH_PHONE, LOCKED_ON_TV }

    /** A choice by its id; the phone words it from the prompt's kind (so each device shows its own language). */
    @Serializable data class Choice(val id: String)

    companion object {
        const val PROMPT = "Nitrate.Prompt"
        const val PROMPT_GONE = "Nitrate.PromptGone"
        const val ANSWER = "Nitrate.Answer"

        /** The phone app's client name: prompts go only to phones running Nitrate. */
        const val PHONE_CLIENT = ClientNames.PHONE

        /** The TV sends a question again this often while it's showing, for phones opening the remote meanwhile. */
        const val REPEAT_MS = 12_000L
        /** A phone forgets a question not heard again in this long (the TV went away). */
        const val FORGET_MS = 30_000L

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun isOurs(header: String?) = header == PROMPT || header == PROMPT_GONE || header == ANSWER || header == RemoteSessionStart.HEADER ||
            header == RemoteChatState.STATE || header == RemoteChatState.GONE || header == RemoteChatDo.HEADER ||
            header == RemoteSync.HEADER || header == RemoteSitting.HEADER

        /** The TV's question while a locked title waits for the parent PIN there: its rating only, never its name (the phone words the rest). */
        fun lockedOnTv(id: String, deviceId: String, ratedLabel: String) =
            RemotePrompt(id, Kind.LOCKED_ON_TV, deviceId, ratedLabel, null, emptyList())

        fun encode(p: RemotePrompt) = json.encodeToString(serializer(), p)
        fun decode(text: String): RemotePrompt? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()

        fun answer(promptId: String, choiceId: String) = "$promptId|$choiceId"
        /** (prompt id, choice id) from an answer's text. */
        fun readAnswer(text: String): Pair<String, String>? = text.split('|', limit = 2).takeIf { it.size == 2 && it.all(String::isNotEmpty) }?.let { it[0] to it[1] }
    }
}

/**
 * A phone's remote asking the user's TV to start a Live Group Session of [groupId] on [itemId],
 * hosted there (it plays there, gathering for [dev.nitrate.core.partners.GroupWatchSession.REMOTE_GATHER_MINUTES]).
 * Sent like [RemotePrompt]s, between the user's own sessions.
 */
@Serializable
data class RemoteSessionStart(val groupId: String, val itemId: String) {
    companion object {
        const val HEADER = "Nitrate.StartSession"
        private val json = Json { ignoreUnknownKeys = true }
        fun encode(s: RemoteSessionStart) = json.encodeToString(serializer(), s)
        fun decode(text: String): RemoteSessionStart? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}
