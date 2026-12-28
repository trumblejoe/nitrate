package dev.nitrate.core.recap

import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.Chapter
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaKind
import dev.nitrate.core.model.MediaSegment
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.SegmentKind
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.TrickplayInfo
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.model.subtitleMimeType
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.playback.Cue
import dev.nitrate.core.playback.SecondSubtitles
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One title Catch up can flip through: something the user has watched, or the part of it they have
 * ([untilMs]; null: all of it). Nothing past that point is ever shown.
 */
data class CatchUpTitle(val item: MediaItem, val untilMs: Long? = null)

/**
 * "Catch up": pictures from what was watched before [next], each with a line spoken at that moment,
 * to flip through after a break. Made only of what the user has watched, so it can't spoil anything.
 */
data class CatchUp(
    /** "Catch up · Silo", or in a playlist "Catch up before Thor". */
    val heading: Words,
    /** The titles to flip through, in viewing order (at least one, [CatchUps.TITLES] at most). */
    val titles: List<CatchUpTitle>,
    /** The one it opens on. */
    val open: Int,
    /** What Play starts. */
    val next: MediaItem,
    /** When something in it was last watched. */
    val lastWatchedMs: Long?,
)

/** A picture to stop at, and what's said there ([line]; null: nothing known). */
data class CatchUpMoment(val atMs: Long, val line: String? = null) {
    /** Where "Watch from here" starts: a moment before, so the line is heard whole. */
    val playFromMs: Long get() = (atMs - 2_000).coerceAtLeast(0)
}

/**
 * A title's pictures: [moments] in order, [endMs] where "Watch from here" ends (before the credits). [kept]: the
 * Companion keeps them all, small and large, so nothing is waited for and no disk woken.
 */
data class CatchUpReel(val title: CatchUpTitle, val moments: List<CatchUpMoment>, val endMs: Long, val trickplay: TrickplayInfo?, val kept: Boolean = false)

/** Choices for "Offer Catch up after", in days (0: never). */
val RECAP_CHOICES = listOf(0 to "Never", 8 to "8 days", 14 to "2 weeks", 30 to "1 month", 182 to "6 months", 365 to "1 year")

object CatchUps {
    /** How many titles there are to choose from at most. */
    const val TITLES = 3

    /** Fewer kept pictures than this up to where the user got (they're shared with someone who watched further) aren't used. */
    const val KEPT_ENOUGH = 8

    /** How many pictures a title gets. (The Companion's `StillMoments` chooses the same way: change both together.) */
    const val MOMENTS = 20

    /** A title left partway counts as something to catch up on from here in. */
    const val PART_WATCHED_MS = 5 * 60_000L

    /** When nothing marks the credits, they're taken to be this long. */
    const val CREDITS_GUESS_MS = 60_000L

    /** The next title's first so many in the cast are its main cast. */
    private const val MAIN_CAST = 10

    /** Earlier titles in a playlist whose casts are compared (the latest ones). */
    private const val COMPARED = 60

    /** How long the pictures wait for the lines; later ones are added to the pictures already shown. */
    private const val LINES_WAIT_MS = 3_000L

    private const val DAY_MS = 24 * 60 * 60_000L

    /** Whether it's offered: the setting is on and the last watch is that long ago or longer (to the millisecond). */
    fun due(prefs: DisplayPrefs, lastWatchedMs: Long?, nowMs: Long, playlist: Boolean = false): Boolean {
        val days = if (playlist) prefs.playlistRecapAfterDays else prefs.recapAfterDays
        return days > 0 && lastWatchedMs != null && nowMs - lastWatchedMs >= days * DAY_MS
    }

    /** "today", "yesterday", "5 days ago", "3 weeks ago", "2 months ago". */
    fun since(lastMs: Long, nowMs: Long): Words {
        val days = ((nowMs - lastMs) / DAY_MS).toInt()
        return when {
            days <= 0 -> words("recap_today")
            days == 1 -> words("recap_yesterday")
            days < 14 -> plural("recap_days_ago", days, days)
            days < 60 -> (days / 7).let { plural("recap_weeks_ago", it, it) }
            days < 730 -> (days / 30).let { plural("recap_months_ago", it, it) }
            else -> (days / 365).let { plural("recap_years_ago", it, it) }
        }
    }

    /** "S2 E4 · Thaw" for an episode, else the title. */
    fun label(item: MediaItem): Words =
        if (item.kind == ItemKind.EPISODE) words("recap_episode_label", item.seasonNumber ?: 0, item.indexNumber ?: 0, item.name) else Words.plain(item.name)

    /** What Play starts, in few words: "S2:E1" (an episode's name can give things away), else the title. */
    fun short(item: MediaItem): Words =
        if (item.kind == ItemKind.EPISODE) words("catch_up_episode", item.seasonNumber ?: 0, item.indexNumber ?: 0) else Words.plain(item.name)

    /** A title among the ones to choose from: "S2:E1" beside others of its show, else the show's or film's name. */
    fun tab(titles: List<CatchUpTitle>, title: CatchUpTitle): Words {
        val sameShow = titles.count { it.item.seriesId != null && it.item.seriesId == title.item.seriesId } > 1
        return if (sameShow) short(title.item) else Words.plain(title.item.seriesName?.takeIf { title.item.kind == ItemKind.EPISODE } ?: title.item.name)
    }

    /** Under a picture: what it's from, when that was watched, and where in it. */
    fun facts(title: CatchUpTitle, moment: CatchUpMoment, nowMs: Long): Words {
        val item = title.item
        val name = if (item.kind == ItemKind.EPISODE && item.name.isNotEmpty()) label(item) else short(item)
        val at = formatClock(moment.atMs)
        return item.user.lastPlayedMs?.let { words("catch_up_facts", name, since(it, nowMs), at) } ?: words("catch_up_facts_undated", name, at)
    }

    /**
     * Catching up with a show before playing [next]: the last episode watched before it, and the part
     * of [next] already watched. Null when nothing before it has been watched.
     */
    fun forSeries(seriesName: String, episodes: List<MediaItem>, next: MediaItem): CatchUp? {
        val ordered = episodes.filter { !it.isMissing }
        val upTo = ordered.indexOfFirst { it.id == next.id }.takeIf { it >= 0 } ?: ordered.size
        val watched = ordered.take(upTo).filter { it.user.played }
        val titles = listOfNotNull(watched.lastOrNull()?.let { CatchUpTitle(it) }, partOf(next))
        if (titles.isEmpty()) return null
        val heading = if (seriesName.isNotEmpty()) words("catch_up_with", seriesName) else words("catch_up")
        return CatchUp(heading, titles, titles.lastIndex, next, (watched + next).mapNotNull { it.user.lastPlayedMs }.maxOrNull())
    }

    /**
     * Catching up in a playlist before playing [next]: from what was watched before it there, the titles
     * that share most of [next]'s main cast (a show once, by the last episode watched) and the last one
     * watched. [cast]: each title's actors in billing order, by its id (an episode's by its show's).
     * It opens on the one with most of the cast.
     */
    fun forPlaylist(entries: List<MediaItem>, next: MediaItem, cast: Map<String, List<String>>): CatchUp? {
        val at = entries.indexOfFirst { it.id == next.id }.takeIf { it >= 0 } ?: return null
        val part = partOf(next)
        val earlier = earlier(entries, next)
        if (earlier.isEmpty() && part == null) return null
        val main = cast[castKey(next)].orEmpty().take(MAIN_CAST).toSet()
        fun shared(item: MediaItem) = if (castKey(item) == castKey(next)) Int.MAX_VALUE else cast[castKey(item)].orEmpty().count { it in main }
        // The most of the cast first; of equals, the one watched later.
        val related = earlier.withIndex().filter { shared(it.value) > 0 }.sortedWith(compareByDescending<IndexedValue<MediaItem>> { shared(it.value) }.thenByDescending { it.index }).map { it.value }
        val room = TITLES - (if (part != null) 1 else 0)
        val last = earlier.lastOrNull()
        val chosen = (related.filter { it.id != last?.id }.take(room - 1) + listOfNotNull(last)).map { it.id }.toSet()
        val titles = earlier.filter { it.id in chosen }.map { CatchUpTitle(it) } + listOfNotNull(part)
        val open = if (part != null) titles.lastIndex else titles.indexOfFirst { it.item.id == related.firstOrNull()?.id }.takeIf { it >= 0 } ?: titles.lastIndex
        return CatchUp(words("catch_up_before", next.seriesName?.takeIf { next.kind == ItemKind.EPISODE } ?: next.name), titles, open, next, entries.take(at + 1).mapNotNull { it.user.lastPlayedMs }.maxOrNull())
    }

    /** When something was last watched in a playlist up to [next], or null when there's nothing there to catch up on. */
    fun lastWatched(entries: List<MediaItem>, next: MediaItem): Long? {
        if (entries.none { it.id == next.id } || (earlier(entries, next).isEmpty() && partOf(next) == null)) return null
        return entries.takeWhile { it.id != next.id }.plus(next).mapNotNull { it.user.lastPlayedMs }.maxOrNull()
    }

    /** What was watched before [next] in a playlist, a show once (the last episode watched), in its order. */
    private fun earlier(entries: List<MediaItem>, next: MediaItem): List<MediaItem> =
        entries.takeWhile { it.id != next.id }.filter { it.user.played && !it.isMissing && it.mediaKind != MediaKind.AUDIO }.withIndex()
            .groupBy { castKey(it.value) }.map { it.value.last() }.sortedBy { it.index }.map { it.value }.takeLast(COMPARED)

    private fun castKey(item: MediaItem) = item.seriesId ?: item.id

    private fun partOf(next: MediaItem): CatchUpTitle? =
        if (!next.user.played && next.user.positionMs >= PART_WATCHED_MS) CatchUpTitle(next, next.user.positionMs) else null

    /**
     * Catching up before playing [next]: in its playlist ([entries], when that's marked in story order),
     * else in its show. Reads the server; null when there's nothing to go through. [allowed]: whether a
     * title may be shown here (the lock on grown-up titles).
     */
    suspend fun before(server: MediaServer, next: MediaItem, entries: List<MediaItem>? = null, allowed: suspend (MediaItem) -> Boolean = { true }): CatchUp? {
        if (entries != null) {
            val open = entries.filter { it.id == next.id || !it.user.played || allowed(it) }
            val keys = (earlier(open, next).map(::castKey) + castKey(next)).distinct()
            return forPlaylist(open, next, runCatching { server.castOf(keys) }.getOrDefault(emptyMap()))
        }
        val seriesId = next.seriesId?.takeIf { next.kind == ItemKind.EPISODE }
            // A film has nothing before it, but may be partly watched.
            ?: return partOf(next)?.let { CatchUp(words("catch_up_with", next.name), listOf(it), 0, next, next.user.lastPlayedMs) }
        return forSeries(next.seriesName.orEmpty(), server.episodesForPlay(seriesId), next)
    }

    // ---- The pictures ----

    /** Where a title's story ends: before its credits and any look ahead at the next one, and never past what was watched. */
    fun endOf(title: CatchUpTitle, runtimeMs: Long, segments: List<MediaSegment>, chapters: List<Chapter>): Long {
        val marked = segments.filter { (it.kind == SegmentKind.OUTRO || it.kind == SegmentKind.PREVIEW) && it.startMs > runtimeMs / 2 }.minOfOrNull { it.startMs }
            ?: chapters.lastOrNull { c -> CREDIT_NAMES.any { c.name.contains(it, ignoreCase = true) } }?.startMs?.takeIf { it > runtimeMs / 2 }
            ?: (runtimeMs - CREDITS_GUESS_MS)
        return minOf(marked, title.untilMs ?: Long.MAX_VALUE).coerceIn(0, runtimeMs)
    }

    private val CREDIT_NAMES = listOf("credit", "end titles", "closing")

    /**
     * [MOMENTS] stops spread evenly up to [endMs], each at the best line said around there ([cues]), else
     * in the middle of its stretch; the last at the last line before the end. The opening titles, a recap
     * and adverts are left out ([segments]).
     */
    fun moments(endMs: Long, segments: List<MediaSegment>, cues: List<Cue>): List<CatchUpMoment> {
        if (endMs < MOMENTS * 1_000L) return emptyList()
        val skipped = segments.filter { it.kind != SegmentKind.OUTRO && it.kind != SegmentKind.UNKNOWN }
        fun out(ms: Long) = skipped.any { ms >= it.startMs && ms < it.endMs }
        val lines = cues.mapNotNull { c -> line(c.text)?.let { c.startMs to it } }.filter { it.first < endMs && !out(it.first) }
        val slot = endMs / MOMENTS
        return (0 until MOMENTS).mapNotNull { i ->
            val from = i * slot
            val here = lines.filter { it.first >= from && it.first < from + slot }
            val best = if (i == MOMENTS - 1) here.lastOrNull() else here.maxByOrNull { worth(it.second) }
            when {
                best != null -> CatchUpMoment(best.first, best.second)
                out(from + slot / 2) -> null
                else -> CatchUpMoment(from + slot / 2)
            }
        }
    }

    /** Lines that came after the pictures were shown: each picture keeps its place and takes the nearest one said within [NEAR_MS]. */
    fun withLines(moments: List<CatchUpMoment>, cues: List<Cue>, endMs: Long): List<CatchUpMoment> {
        val lines = cues.mapNotNull { c -> line(c.text)?.let { c.startMs to it } }.filter { it.first < endMs }
        return moments.map { m ->
            if (m.line != null) return@map m
            val near = lines.minByOrNull { kotlin.math.abs(it.first - m.atMs) }?.takeIf { kotlin.math.abs(it.first - m.atMs) <= NEAR_MS }
            m.copy(line = near?.second)
        }
    }

    private const val NEAR_MS = 10_000L

    private val SPEAKER = Regex("""^[\p{Lu}][\p{Lu}\d .'’-]*:\s*""")

    /** A subtitle line as something said (its speaker's name taken off), or null for songs, sounds, scraps and two people at once. */
    fun line(text: String): String? {
        val one = text.replace(Regex("\\s+"), " ").trim()
        if (one.any { it in "♪♫[]()#" }) return null
        val dashes = Regex("""(^|\s)[-–—]\s?(?=\S)""").findAll(one).count()
        if (dashes > 1) return null
        val said = one.replace(Regex("""^[-–—]\s?"""), "").replace(SPEAKER, "").trim()
        val letters = said.filter { it.isLetter() }
        // Writing on screen is usually all capitals.
        if (letters.length < 4 || said.length > 110 || (letters.length > 6 && letters.any { it.isLowerCase() || it.isUpperCase() } && letters.none { it.isLowerCase() })) return null
        return said
    }

    /** How well a line stands on its own: a whole sentence of a comfortable length. */
    private fun worth(line: String): Int {
        val whole = if (line.last() in ".!?。！？…\"”") 40 else 0
        val begins = if (line.first().isLowerCase() || line.startsWith("...") || line.startsWith("…")) -30 else 0
        return whole + begins - kotlin.math.abs(line.length - 45)
    }

    /**
     * [title]'s pictures and lines: the pictures as soon as the server says where they are, with the
     * lines when those come quickly (the Companion keeps them), else added after (a sleeping disk
     * has to wake for a subtitle file beside the video). Emits nothing for a title with no length.
     */
    fun reel(server: MediaServer, title: CatchUpTitle): Flow<CatchUpReel> = channelFlow {
        val id = title.item.id
        val cues = async { runCatching { linesOf(server, id) }.getOrDefault(emptyList()) }
        val full = async { runCatching { server.getItem(id) }.getOrDefault(title.item) }
        val segments = async { runCatching { server.mediaSegments(id) }.getOrDefault(emptyList()) }
        val keptAt = async { runCatching { server.keptStills(id) }.getOrDefault(emptyList()) }
        val runtime = (full.await().runtimeMs ?: title.item.runtimeMs)?.takeIf { it > 0 } ?: return@channelFlow
        val end = endOf(title, runtime, segments.await(), full.await().chapters)
        val early = withTimeoutOrNull(LINES_WAIT_MS) { cues.await() }
        val kept = keptAt.await().filter { it < end }.takeIf { it.size >= KEPT_ENOUGH }
        val first = if (kept != null) CatchUpReel(title, withLines(kept.map { CatchUpMoment(it) }, early.orEmpty(), end), end, trickplay = null, kept = true)
        else CatchUpReel(title, moments(end, segments.await(), early.orEmpty()), end, runCatching { server.trickplay(id, null) }.getOrNull())
        send(first)
        if (early == null) send(first.copy(moments = withLines(first.moments, cues.await(), end)))
    }

    /**
     * What's said in [itemId], in the language the user reads or hears it in: the Companion's kept lines, else a
     * subtitle file beside the video. Never a track inside the video: the server would read the whole file to take it out.
     */
    private suspend fun linesOf(server: MediaServer, itemId: String): List<Cue> {
        val source = runCatching { server.mediaSource(itemId) }.getOrNull()
        val language = source?.let(::language)
        runCatching { server.titleLines(itemId, language) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        val track = source?.let { textTrack(it, language) } ?: return emptyList()
        return SecondSubtitles.parse(server.subtitleText(itemId, source, track, "srt"))
    }

    /** The language of the subtitles the user would have on, else of the audio they'd hear. */
    fun language(source: MediaSource): String? {
        fun of(kind: StreamKind, index: Int?) = source.streams.firstOrNull { it.kind == kind && it.index == index }?.takeIf { !it.isForced }?.language
        return of(StreamKind.SUBTITLE, source.defaultSubtitleIndex) ?: of(StreamKind.AUDIO, source.defaultAudioIndex)
            ?: source.streams.firstOrNull { it.kind == StreamKind.AUDIO }?.language
    }

    /** A full text subtitle file beside the video in [language] (not one of signs or foreign lines only), or null. */
    fun textTrack(source: MediaSource, language: String?): Int? = source.streams.firstOrNull {
        it.kind == StreamKind.SUBTITLE && it.isExternal && !it.isForced && subtitleMimeType(it.codec) != null && (language == null || it.language == language)
    }?.index
}
