package dev.nitrate.core.details

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.joinedAll
import dev.nitrate.core.words.listed
import dev.nitrate.core.words.Weekday
import dev.nitrate.core.episodes.EpisodeOrder
import dev.nitrate.core.episodes.UpNext
import dev.nitrate.core.episodes.UpNext.toRef
import dev.nitrate.core.model.AirDates
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaFacts
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.Person
import dev.nitrate.core.model.UserState
import dev.nitrate.core.model.formatOneDecimal
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.core.playback.languageName
import kotlin.math.roundToLong

/**
 * The lines a details page can show beyond its title and description ([DetailsPart]), worked out
 * from what the page already has (no I/O). Episodes are named by number only here ("S2:E5",
 * "Special 3"), never by title, so nothing these lines say gives a plot away.
 */
object DetailsFacts {
    // ---- Airing (show) ----

    /** "Continuing · Sundays 21:00", "Ended · 5 seasons", or just when it airs; null when the server says nothing. */
    fun airingLine(show: MediaItem, seasons: List<MediaItem>): Words? {
        val a = show.airing ?: return null
        val count = seasons.count { (it.seasonNumber ?: it.indexNumber ?: 0) > 0 }
        val day = days(a.days)
        val time = a.time?.takeIf { it.isNotBlank() }
        val whenAirs = when {
            day != null && time != null -> words("df_airs_day_time", day, time)
            else -> day ?: time?.let(Words::plain)
        }
        return when {
            a.ended -> listOfNotNull(words("df_ended"), count.takeIf { it > 0 }?.let { plural("df_seasons", it, it) }).joined()
            a.continuing -> listOfNotNull(words("df_continuing"), whenAirs).joined()
            else -> whenAirs
        }
    }

    /** "Sundays", "Mon, Wed and Fri", "Every day". */
    internal fun days(days: List<String>): Words? {
        val known = days.filter { it.isNotBlank() }
        val numbers = known.map { d -> DAY_NAMES.indexOfFirst { it.equals(d.take(3), ignoreCase = true) } }
        return when {
            known.isEmpty() -> null
            known.size == 7 -> words("df_every_day")
            numbers.any { it < 0 } -> Words.plain(known.joinToString(", "))
            known.size == 1 -> WEEKLY[numbers[0]]
            else -> listed(numbers.map { Weekday(it, short = true) })
        }
    }

    private val DAY_NAMES = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")
    private val WEEKLY = listOf(
        words("df_sundays"), words("df_mondays"), words("df_tuesdays"), words("df_wednesdays"),
        words("df_thursdays"), words("df_fridays"), words("df_saturdays"),
    )

    /** "Next: S3:E5 · Fri 12 Dec" for the next episode still to air; null without one. */
    fun nextAiringLine(next: MediaItem?): Words? {
        val at = next?.premiereDateMs ?: return null
        return words("df_next_airing", label(next), AirDates.short(at))
    }

    // ---- Where the user is (show) ----

    data class Progress(val watched: Int, val total: Int, val leftMs: Long, val lastWatchedMs: Long?) {
        val share: Float get() = if (total == 0) 0f else watched / total.toFloat()
        val all: Boolean get() = total > 0 && watched == total
    }

    /** Episodes watched of how many, a double episode (one file) counted as the two it holds; those the library is missing left out. */
    fun counts(episodes: List<MediaItem>): Pair<Int, Int> {
        val here = episodes.filterNot { it.isMissing }
        return here.filter { it.user.played }.sumOf { it.episodeCount } to here.sumOf { it.episodeCount }
    }

    /** How far through a show the user is, from its episodes in viewing order ([UpNext.inOrder]); null without any. */
    fun progress(inOrder: List<MediaItem>): Progress? {
        val parts = inOrder.filterNot { it.isMissing }
        if (parts.isEmpty()) return null
        val left = parts.filterNot { it.user.played }.sumOf { ((it.runtimeMs ?: 0L) - it.user.positionMs).coerceAtLeast(0L) }
        val (watched, total) = counts(parts)
        return Progress(watched, total, left, parts.mapNotNull { it.user.lastPlayedMs }.maxOrNull())
    }

    /** "34 of 62 watched", "All 62 watched", "62 episodes" (none yet). */
    fun progressLine(p: Progress): Words = when {
        p.all -> plural("df_all_watched", p.total, p.total)
        p.watched == 0 -> plural("df_episodes", p.total, p.total)
        else -> words("df_some_watched", p.watched, p.total)
    }

    /** "18h 20m left"; null when nothing is left. */
    fun leftLine(ms: Long): Words? = ms.takeIf { it >= 60_000L }?.let { words("df_left", formatRuntime(it)) }

    // ---- Network and creators (show) ----

    /** "HBO · Created by Ana Bell and Sam Reel"; null with neither. */
    fun networkLine(show: MediaItem): Words? {
        val creators = show.people.filter { it.type.equals("Creator", ignoreCase = true) }.map { it.name }.filter { it.isNotBlank() }.distinct()
        val parts = show.studios.take(2).filter { it.isNotBlank() }.map(Words::plain) +
            listOfNotNull(creators.takeIf { it.isNotEmpty() }?.let { words("df_created_by", listed(it.take(3))) })
        return parts.takeIf { it.isNotEmpty() }?.joined()
    }

    // ---- Cast so far (show, spoilers hidden) ----

    /**
     * The show's people as far as [seen] goes: those in an episode that's no spoiler (in viewing
     * order), each with the role from the first such episode; the show's own cast first, in its
     * order. Null when the server has no one listed on episodes at all (then nothing can be said).
     */
    fun castSoFar(show: MediaItem, inOrder: List<MediaItem>, episodePeople: Map<String, List<Person>>, seen: (MediaItem) -> Boolean): List<Person>? {
        if (episodePeople.values.none { list -> list.any { isCast(it) } }) return null
        val firstRole = LinkedHashMap<String, Person>()
        for (e in inOrder) {
            if (!seen(e)) continue
            for (p in episodePeople[e.id].orEmpty()) if (isCast(p) && p.id !in firstRole) firstRole[p.id] = p
        }
        val showCast = show.people.filter { isCast(it) && it.id in firstRole }.map { p -> p.copy(role = firstRole[p.id]?.role ?: p.role) }
        val rest = firstRole.values.filter { p -> showCast.none { it.id == p.id } }
        return showCast + rest
    }

    private fun isCast(p: Person) = p.type == null || p.type.equals("Actor", true) || p.type.equals("GuestStar", true)

    // ---- Season ----

    /** "2018–2019 · 10 episodes · 7h 30m", with "· 4h 12m left" when [withLeft]; null for an empty season. */
    fun seasonFacts(episodes: List<MediaItem>, withLeft: Boolean): Words? {
        val here = episodes.filterNot { it.isMissing }
        if (here.isEmpty()) return null
        val years = here.mapNotNull { it.premiereDateMs }.map { AirDates.year(it) }
        val span = if (years.isEmpty()) null else years.min().let { a -> years.max().let { b -> if (a == b) Words.plain("$a") else words("df_years", a, b) } }
        val total = here.sumOf { it.runtimeMs ?: 0L }
        val left = here.filterNot { it.user.played }.sumOf { ((it.runtimeMs ?: 0L) - it.user.positionMs).coerceAtLeast(0L) }
        return listOfNotNull(
            span,
            counts(here).second.let { plural("df_episodes", it, it) },
            total.takeIf { it >= 60_000L }?.let { formatRuntime(it) },
            leftLine(left)?.takeIf { withLeft && left < total },
        ).joined()
    }

    /** Whether [e] is a special (season 0). */
    fun isSpecial(e: MediaItem) = e.kind == ItemKind.EPISODE && e.seasonNumber == 0

    /**
     * A season's list with the specials that aired in it (before or after it) where they aired,
     * from the show's episodes in viewing order ([allInOrder]); the season's own when it has none.
     * The specials season itself lists as it is.
     */
    fun seasonWithSpecials(season: MediaItem, seasonEpisodes: List<MediaItem>, allInOrder: List<MediaItem>): List<MediaItem> {
        val n = season.indexNumber ?: season.seasonNumber ?: return seasonEpisodes
        if (n == 0) return seasonEpisodes
        val specials = allInOrder.filter { isSpecial(it) && (it.airsBeforeSeason ?: it.airsAfterSeason) == n && seasonEpisodes.none { e -> e.id == it.id } }
        if (specials.isEmpty()) return seasonEpisodes
        val all = seasonEpisodes + specials
        val byId = all.associateBy { it.id }
        val ordered = EpisodeOrder.viewingOrder(all.map { it.toRef() }).mapNotNull { byId[it.id] }
        // Anything the order can't place (no numbers) keeps its place at the end.
        return ordered + all.filter { e -> ordered.none { it.id == e.id } }
    }

    /** "Aired 4 Mar 2018" (or "Airs …" ahead); null without a date. */
    fun airDate(e: MediaItem, nowMs: Long): Words? {
        val at = e.premiereDateMs ?: return null
        return if (at > nowMs) words("df_airs_on", AirDates.full(at)) else words("df_aired_on", AirDates.full(at))
    }

    /** "★ 8.4" for an episode's own rating; null without one. Spoilers hide it (callers pass the safe item). */
    fun rating(e: MediaItem): String? = e.communityRating?.takeIf { it > 0f && !e.spoiler }?.let { "★ " + formatOneDecimal(it.toDouble()) }

    // ---- Episode ----

    /** "S2:E5", or "Special 3" for season 0. */
    fun label(e: MediaItem): Words = when {
        isSpecial(e) -> e.indexNumber?.let { words("df_special_number", it) } ?: words("df_special")
        else -> Words.plain("S${e.seasonNumber ?: "?"}:E${e.indexNumber ?: "?"}")
    }

    /** The episodes before and after [item] in its show's viewing order ([UpNext.inOrder]). */
    fun neighbours(item: MediaItem, allInOrder: List<MediaItem>): Pair<MediaItem?, MediaItem?> {
        val at = allInOrder.indexOfFirst { it.id == item.id }
        if (at < 0) return null to null
        return allInOrder.getOrNull(at - 1) to allInOrder.getOrNull(at + 1)
    }

    data class Credits(val directors: List<String>, val writers: List<String>, val guests: List<Person>) {
        val isEmpty get() = directors.isEmpty() && writers.isEmpty() && guests.isEmpty()
    }

    /** An episode's (or film's) own credits. */
    fun credits(item: MediaItem): Credits {
        fun named(type: String) = item.people.filter { it.type.equals(type, ignoreCase = true) }.map { it.name }.filter { it.isNotBlank() }.distinct()
        return Credits(named("Director"), named("Writer"), item.people.filter { it.type.equals("GuestStar", ignoreCase = true) })
    }

    /** "Directed by A · Written by B and C"; null with neither. */
    fun creditLine(c: Credits): Words? = listOfNotNull(
        c.directors.takeIf { it.isNotEmpty() }?.let { words("df_directed_by", listed(it.take(3))) },
        c.writers.takeIf { it.isNotEmpty() }?.let { words("df_written_by", listed(it.take(3))) },
    ).takeIf { it.isNotEmpty() }?.joined()

    // ---- Technical ----

    /**
     * The file in a few lines: "4K · Dolby Vision 8 · HEVC 10-bit · 23.976 fps", each sound track
     * ("English · TrueHD Atmos 7.1", three at most, then "+2 more"), "Subtitles: English, Spanish +3",
     * "MKV · 12.4 GB · 18 Mbps".
     */
    fun technical(f: MediaFacts): List<Words> = buildList<Any> {
        f.video?.let { v ->
            listOfNotNull(
                resolution(v.width, v.height),
                range(v.range, v.dvProfile),
                listOfNotNull(videoCodec(v.codec), v.bitDepth?.takeIf { it > 8 }?.let { "$it-bit" }).joinToString(" ").ifBlank { null },
                v.fps?.takeIf { it > 0f }?.let { if (v.interlaced) words("df_fps_interlaced", fps(it)) else words("df_fps", fps(it)) },
            ).takeIf { it.isNotEmpty() }?.joinedAll()?.let(::add)
        }
        val tracks = f.audio.sortedByDescending { it.isDefault }
        tracks.take(3).forEach { a ->
            listOfNotNull(a.language?.takeIf { it.isNotBlank() && it != "und" }?.let(::languageName), audioCodec(a.codec, a.profile, a.title), channels(a.channels))
                .takeIf { it.isNotEmpty() }?.joinedAll()?.let(::add)
        }
        if (tracks.size > 3) add(plural("df_more_audio", tracks.size - 3, tracks.size - 3))
        val subs = f.subtitles.map(::languageName).distinct()
        if (subs.isNotEmpty()) {
            val shown = subs.take(4).joined(words("words_comma"))
            add(if (subs.size > 4) words("df_subtitles_more", shown, subs.size - 4) else words("df_subtitles", shown))
        }
        listOfNotNull(
            f.container?.uppercase(),
            f.sizeBytes?.takeIf { it > 0 }?.let(::size),
            f.bitrate?.takeIf { it > 0 }?.let { words("df_mbps", (it / 1_000_000.0).roundToLong().coerceAtLeast(1)) },
        ).takeIf { it.isNotEmpty() }?.joinedAll()?.let(::add)
    }.map { Words.of(it) }

    private fun resolution(w: Int?, h: Int?): String? {
        val width = w ?: 0
        val height = h ?: 0
        return when {
            width >= 3200 || height >= 2000 -> "4K"
            width >= 1800 || height >= 1000 -> "1080p"
            width >= 1200 || height >= 700 -> "720p"
            height > 0 -> "${height}p"
            else -> null
        }
    }

    private fun range(r: String?, dv: Int?): String? = when {
        r == null -> null
        r.startsWith("DOVI") -> "Dolby Vision" + (dv?.let { " $it" } ?: "") + (if (r.contains("HDR10")) " · HDR10" else "")
        r == "HDR10Plus" -> "HDR10+"
        r == "HDR10" || r == "HDR" -> "HDR10"
        r == "HLG" -> "HLG"
        else -> null
    }

    private fun videoCodec(c: String?): String? = when (c?.lowercase()) {
        null, "" -> null
        "hevc", "h265" -> "HEVC"
        "h264", "avc" -> "H.264"
        "av1" -> "AV1"
        "vp9" -> "VP9"
        "mpeg2video" -> "MPEG-2"
        "mpeg4" -> "MPEG-4"
        "vc1" -> "VC-1"
        else -> c.uppercase()
    }

    private fun audioCodec(c: String?, profile: String?, title: String?): String? {
        val text = "${profile.orEmpty()} ${title.orEmpty()}".lowercase()
        val atmos = if ("atmos" in text) " Atmos" else ""
        return when (c?.lowercase()) {
            null, "" -> null
            "truehd" -> "TrueHD$atmos"
            "eac3" -> "Dolby Digital Plus$atmos"
            "ac3" -> "Dolby Digital"
            "dts" -> when {
                "dts:x" in text || "dts-x" in text -> "DTS:X"
                "ma" in (profile?.lowercase() ?: "") || "hd ma" in text -> "DTS-HD MA"
                else -> "DTS"
            }
            "aac" -> "AAC"
            "flac" -> "FLAC"
            "opus" -> "Opus"
            "mp3" -> "MP3"
            else -> c.uppercase()
        }
    }

    private fun channels(n: Int?): Any? = when (n) {
        null, 0 -> null
        1 -> words("df_mono")
        2 -> words("df_stereo")
        6 -> "5.1"
        8 -> "7.1"
        else -> words("df_channels", n)
    }

    private fun fps(f: Float): String {
        val thousandths = (f * 1000).roundToLong()
        val whole = thousandths / 1000
        val rest = (thousandths % 1000).toString().padStart(3, '0').trimEnd('0')
        return if (rest.isEmpty()) "$whole" else "$whole.$rest"
    }

    private fun size(bytes: Long): Words {
        val gb = bytes / 1_000_000_000.0
        return if (gb >= 1) words("df_gb", formatOneDecimal(gb)) else words("df_mb", (bytes / 1_000_000.0).roundToLong())
    }

    // ---- History ----

    /**
     * "Watched twice · last 12 Mar 2025", "Watched · last yesterday"; null when never finished. The number
     * is the diary's finished [watches] (null: no diary); never Jellyfin's play count, which goes up each
     * time a playback starts. Jellyfin's last-played date is left out partway through, when it's this watch's.
     */
    fun historyLine(user: UserState, watches: dev.nitrate.core.diary.OwnWatches?, nowMs: Long, offsetMs: Long = 0): Words? {
        val count = watches?.count ?: 0
        if (!user.played && count == 0) return null
        val last = listOfNotNull(watches?.lastMs, user.lastPlayedMs?.takeIf { user.played && user.positionMs == 0L }).maxOrNull()
        val times = when (count) {
            0, 1 -> words("df_watched")
            2 -> words("df_watched_twice")
            else -> words("df_watched_times", count)
        }
        return listOfNotNull(times, last?.let { words("df_last", whenWas(it, nowMs, offsetMs)) }).joined()
    }

    /** "Last watched 3 days ago" for a show; null when nothing in it has been. */
    fun lastWatchedLine(lastMs: Long?, nowMs: Long, offsetMs: Long = 0): Words? = lastMs?.let { words("df_last_watched", whenWas(it, nowMs, offsetMs)) }

    /** "today", "yesterday", "3 days ago", else "12 Mar 2025". */
    fun whenWas(ms: Long, nowMs: Long, offsetMs: Long = 0): Words = when (val days = AirDates.dayNumber(nowMs, offsetMs) - AirDates.dayNumber(ms, offsetMs)) {
        0L -> words("df_today")
        1L -> words("df_yesterday")
        in 2L..6L -> words("df_days_ago", days)
        else -> AirDates.full(ms + offsetMs)
    }

    // ---- Finish time ----

    /** When [target] would end if played now (from where it was left); null without a runtime. */
    fun endsAtMs(target: MediaItem?, nowMs: Long): Long? {
        val runtime = target?.runtimeMs?.takeIf { it > 0 } ?: return null
        return nowMs + (runtime - target.user.positionMs).coerceAtLeast(0L)
    }
}
