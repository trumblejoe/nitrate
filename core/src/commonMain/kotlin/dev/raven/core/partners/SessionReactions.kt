package dev.raven.core.partners

import dev.raven.core.model.MediaSegment
import dev.raven.core.model.SegmentKind
import dev.raven.core.words.Words
import dev.raven.core.words.listed
import dev.raven.core.words.plural

/** Someone in a Live Group Session as the player shows them: their name, and their picture by [id]. */
data class SessionPerson(val id: String, val name: String)

/**
 * A reaction on screen in a Live Group Session: [emoji] and who left it. The same one from several
 * people within [SessionReactions.SHOW_MS] of each other is one, larger ([size]).
 */
data class SessionReaction(
    val emoji: String,
    val people: List<SessionPerson>,
    /** When it was last added to (this device's clock). */
    val atMs: Long,
    /** It fills the screen for a moment ([SessionReactions.big]). */
    val big: Boolean = false,
    /** Goes up each time one fills the screen, so another starts the effect again. */
    val burst: Int = 0,
) {
    /** How many times its usual size it's drawn: it grows with each person who joins in. */
    val size: Float get() = (1f + 0.45f * (people.size - 1)).coerceAtMost(2.35f)
}

/**
 * The reactions showing in a Live Group Session's player (no I/O, no clock of its own). Each person
 * has one at a time, their latest; the same emoji from someone else while it shows joins it.
 */
object SessionReactions {
    /** How long a reaction shows after it was last added to. */
    const val SHOW_MS = 5_000L

    /** How long one that fills the screen takes. */
    const val BURST_MS = 3_200

    /** What can fill the screen, in the order offered: hearts, applause, laughter, celebration, fire. */
    val BIG = listOf("❤️", "👏", "😂", "🎉", "🔥")

    /** How a reaction that fills the screen is sent: its emoji twice, which the Companion takes as a reaction and older apps show as it is. */
    fun big(emoji: String): String = emoji + emoji

    /** The emoji of a reaction sent with [big]; null: an ordinary one. */
    fun bigOf(text: String): String? = BIG.firstOrNull { text == big(it) }

    /** [shown] with [person]'s reaction [text], at [nowMs]. */
    fun add(shown: List<SessionReaction>, person: SessionPerson, text: String, nowMs: Long): List<SessionReaction> {
        val big = bigOf(text)
        val emoji = big ?: text
        val now = current(shown, nowMs)
        // Their earlier one gives way; one they share with others stays, without them.
        val others = now.mapNotNull { r ->
            if (r.emoji == emoji) r else r.copy(people = r.people.filter { it.id != person.id }).takeIf { it.people.isNotEmpty() }
        }
        val same = others.firstOrNull { it.emoji == emoji }
            ?: return others + SessionReaction(emoji, listOf(person), nowMs, big != null, if (big != null) 1 else 0)
        val joined = same.copy(
            people = if (same.people.any { it.id == person.id }) same.people else same.people + person,
            atMs = nowMs, big = same.big || big != null, burst = same.burst + if (big != null) 1 else 0,
        )
        return others.map { if (it === same) joined else it }
    }

    /** Whose it is: "Will, Suzy and Frank", and from four on "Will, Suzy and 10 others". */
    fun names(people: List<SessionPerson>): Words =
        if (people.size <= 3) listed(people.map { Words.plain(it.name) })
        else plural("session_names_others", people.size - 2, people[0].name, people[1].name, people.size - 2)

    /** Those of [shown] still showing at [nowMs]. */
    fun current(shown: List<SessionReaction>, nowMs: Long): List<SessionReaction> = shown.filter { nowMs - it.atMs < SHOW_MS }
}

/**
 * When a Live Group Session's player says who's there without being asked: for a few seconds as it
 * starts playing, and once more as the credits begin. In between only with the player's controls.
 */
class SessionGreeting {
    private var playingSince: Long? = null
    private var endSince: Long? = null
    private var lastMs: Long? = null

    /**
     * Whether they show at [nowMs], with the player at [positionMs] of [durationMs]. [held]: waiting
     * for the start, when they stay up. Call it a few times a second.
     */
    fun showing(nowMs: Long, positionMs: Long, durationMs: Long, segments: List<MediaSegment>, held: Boolean): Boolean {
        if (held) { playingSince = null; return true }
        val since = playingSince ?: nowMs.also { playingSince = it }
        val end = endAtMs(durationMs, segments)
        val before = lastMs
        lastMs = positionMs
        // Played into the credits: not jumped into, and only once.
        if (end != null && endSince == null && before != null && before < end && positionMs >= end && positionMs - before < STEP_MS) endSince = nowMs
        return nowMs - since < SHOW_MS || endSince?.let { nowMs - it < SHOW_MS } == true
    }

    companion object {
        const val SHOW_MS = 6_000L

        /** Without marked credits: this long before the end. */
        const val LAST_MS = 20_000L

        private const val STEP_MS = 5_000L

        /** Where the end is: the marked credits in the second half, else shortly before the last frame; null while the length isn't known. */
        fun endAtMs(durationMs: Long, segments: List<MediaSegment>): Long? {
            if (durationMs <= 0) return null
            return segments.filter { it.kind == SegmentKind.OUTRO && it.startMs > durationMs / 2 }.minOfOrNull { it.startMs }
                ?: (durationMs - LAST_MS).takeIf { it > SHOW_MS }
        }
    }
}
