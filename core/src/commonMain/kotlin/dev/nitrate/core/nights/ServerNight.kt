package dev.nitrate.core.nights

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
/**
 * A movie night as the Companion holds it (feature [FEATURE]), as the caller sees it: who's in it,
 * the guests, the three with their votes, tonight's queue and, for the host, the guests' code and rules.
 */
data class ServerNight(
    val id: String,
    val hostName: String,
    val isHost: Boolean,
    /** In it (the host, someone here, or someone who said yes); false: asked, not answered. */
    val joined: Boolean,
    val here: List<NightMember> = emptyList(),
    val guests: List<NightMember> = emptyList(),
    val picks: List<NightVoteCount> = emptyList(),
    val myVote: String? = null,
    val queue: List<NightQueued> = emptyList(),
    /** The guests' code (the host only). */
    val code: String? = null,
    val rules: GuestRules? = null,
    val expiresMs: Long = 0,
) {
    /** Pick id → votes. */
    val tally: Map<String, Int> get() = picks.associate { it.itemId to it.votes }
    val votes: Int get() = picks.sumOf { it.votes }

    companion object {
        const val FEATURE = "nights"
    }
}

/** Someone in a night: an account, or a guest by their first name. */
data class NightMember(val id: String, val name: String)

data class NightVoteCount(val itemId: String, val votes: Int)

/** A title in tonight's queue. [addedBy] a guest's first name or an account's name. */
data class NightQueued(
    val itemId: String,
    val name: String,
    val kind: String,
    val year: Int? = null,
    val runtimeMs: Long? = null,
    val addedBy: String? = null,
    val mine: Boolean = false,
    val ups: Int = 0,
    val upByMe: Boolean = false,
) {
    /** As the deal takes it ([QueuedTitle]: most ups first). */
    fun asQueued(order: Int) = QueuedTitle(itemId, name, addedBy ?: "a guest", ups, order.toLong())

    /** "Film · 1h 43m · added by Priya · 4 up". */
    val line: Words get() = listOfNotNull(
        if (kind == "Series") words("night_queued_show") else words("night_queued_film"),
        year?.let { Words.plain(it.toString()) },
        runtimeMs?.takeIf { it > 0 }?.let { Words.plain(dev.nitrate.core.model.formatRuntime(it)) },
        addedBy?.let { words("night_added_by", it) },
        plural("night_votes", ups, ups),
    ).joined()
}

/**
 * What guests may add: the libraries and age limit the host's picker deals from (one choice for both,
 * kept in step by the app), and [open], whether guests may join now: the only choice that's the guests' own.
 */
data class GuestRules(val libraryIds: List<String> = emptyList(), val maxAge: Int? = null, val open: Boolean = true)

/** News of a night (the "Nitrate.Party" message, kind [KIND]): only which night and what happened; the app reads it. */
data class NightNews(val nightId: String, val event: String) {
    companion object {
        const val KIND = "night"
        const val ASKED = "asked"
        const val CHANGED = "changed"
        const val ENDED = "ended"

        /** A "Nitrate.Party" message's text as a night's news, or null when it's another kind. */
        fun decode(text: String): NightNews? = dev.nitrate.core.jellyfin.decodeNightNews(text)
    }
}

/** The words of a night's prompts and lines. */
object NightWords {
    /** "Joe started a movie night. Join and vote?" */
    fun asked(night: ServerNight): Words = words("night_asked", night.hostName)

    /** "Guests: scan to add titles and vote" and the rules under it. */
    fun rules(rules: GuestRules?, libraryNames: Map<String, String>, guests: Int): Words {
        val r = rules ?: return words("night_guests_cannot_join")
        if (!r.open) return words("night_guests_closed")
        val names = r.libraryIds.mapNotNull { libraryNames[it] }
        val from = if (names.isEmpty()) words("night_nothing_yet") else Words.plain(names.joinToString(", "))
        val count = plural("night_guests_of", guests, guests, MAX_GUESTS)
        val age = r.maxAge?.let { a -> AgeLimit.entries.firstOrNull { it.maxAge == a }?.label ?: words("age_limit_up_to", a) }
        return if (age == null) words("night_adding_from", from, count) else words("night_adding_from_age", from, age, count)
    }

    const val MAX_GUESTS = 12
}
