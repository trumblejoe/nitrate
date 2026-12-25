package dev.nitrate.core.stats

import dev.nitrate.core.words.Weekday
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/** One of a group's titles: how many of its [parts] [everyone] has watched with the group, and how many only [some] of its people have. */
data class GroupTitleStats(val id: String, val name: String, val parts: Int, val everyone: Int, override val some: Int, val broadcast: Boolean = false) : UseSplit {
    override val titles get() = parts
    override val most get() = everyone
    override val none get() = (parts - everyone - some).coerceAtLeast(0)

    /** "Everyone has watched 8 of 19 · 3 more by some of you"; "Finished by everyone". */
    val said: Words get() = when {
        everyone >= parts -> words("group_stats_finished")
        some > 0 -> listOf(words("group_stats_everyone", everyone, parts), words("group_stats_some", some)).joined()
        else -> words("group_stats_everyone", everyone, parts)
    }
}

/** How much one person has watched with the group; [userId] null: the user. */
data class GroupPersonStats(val userId: String?, val name: String, val parts: Int)

/**
 * A watch group's own numbers (Companion feature `groupstats`), told only to the people in it.
 * Every part counts once in [parts]; the together figures are what the user was there for, so
 * nobody learns from them when the others met.
 */
data class GroupStats(
    val sinceMs: Long,
    val parts: Int,
    val watchedMs: Long,
    val together: Int,
    val togetherMs: Long,
    val togetherDays: Int,
    /** The day they most often watch together (0 = Sunday); null: too few to say. */
    val weekday: Int?,
    val titles: List<GroupTitleStats>,
    val people: List<GroupPersonStats>,
) {
    /** "38 episodes and films · 29 hours". */
    val watchedSaid: Words get() = listOf(plural("group_stats_parts", parts, parts), ServerStats.time(watchedMs)).joined()

    /** "24 episodes and films · 18 hours · on 15 days"; null: none yet. */
    val togetherSaid: Words? get() = if (together == 0) null
    else listOf(plural("group_stats_parts", together, together), ServerStats.time(togetherMs), plural("group_stats_days", togetherDays, togetherDays)).joined()

    /** "Most often on a Friday". */
    val weekdaySaid: Words? get() = weekday?.let { words("group_stats_weekday", Weekday(it)) }

    companion object {
        const val FEATURE = "groupstats"
    }
}
