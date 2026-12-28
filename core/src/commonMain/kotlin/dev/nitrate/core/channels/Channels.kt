package dev.nitrate.core.channels

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.words
import dev.nitrate.core.livetv.TvProgram
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.plugins.NitratePlugin

/** What a lineup entry plays. [wire] is the Companion plugin's name for it. */
enum class SourceKind(val wire: String, val label: Words) {
    SERIES("Series", words("channel_source_series")),
    ITEM("Item", words("channel_source_item")),
    COLLECTION("Collection", words("channel_source_collection")),
    PLAYLIST("Playlist", words("channel_source_playlist")),
    LIBRARY("Library", words("channel_source_library")),
    ;

    companion object {
        fun of(wire: String) = entries.firstOrNull { it.wire.equals(wire, ignoreCase = true) } ?: ITEM

        /** The kind for something picked from the library. */
        fun forItem(item: MediaItem): SourceKind = when (item.kind) {
            ItemKind.SERIES -> SERIES
            ItemKind.BOX_SET -> COLLECTION
            ItemKind.PLAYLIST -> PLAYLIST
            ItemKind.LIBRARY -> LIBRARY
            else -> ITEM
        }
    }
}

/** How a lineup's sources take turns. */
enum class ChannelMix(val wire: String, val label: Words) {
    ROTATE("Rotate", words("channel_mix_rotate")),
    SEQUENTIAL("Sequential", words("channel_mix_sequential")),
    SHUFFLE("Shuffle", words("channel_mix_shuffle")),
    ;

    companion object {
        fun of(wire: String) = entries.firstOrNull { it.wire.equals(wire, ignoreCase = true) } ?: ROTATE
    }
}

/** One entry in a lineup; [shuffle] plays its own titles in a new random order each round. */
data class ChannelSource(val kind: SourceKind, val id: String, val name: String, val shuffle: Boolean = false)

/**
 * A time slot with its own lineup. [days] 0 = Sunday … 6 = Saturday; minutes after midnight in
 * the server's time; an end at or before the start runs past midnight.
 */
data class ChannelBlock(
    val name: String,
    val days: List<Int>,
    val startMinute: Int,
    val endMinute: Int,
    val sources: List<ChannelSource>,
    val mix: ChannelMix = ChannelMix.ROTATE,
)

/**
 * One of the household's channels (Nitrate Companion): an on-demand TV schedule made from the
 * library. [sources], [blocks] and [users] (who it's granted to, besides admins) are only filled in
 * for admins, and not in the guide. An empty [id] is a channel not saved yet. [automatic]: the Companion
 * makes and keeps it, from collections and playlists; [word] is what its name is worded from, until an
 * admin renames it. [personal]: only this user sees it, and it isn't edited.
 */
data class HouseChannel(
    val id: String = "",
    val name: String = "",
    val number: Int = 1,
    val sources: List<ChannelSource> = emptyList(),
    val mix: ChannelMix = ChannelMix.ROTATE,
    val alignMinutes: Int = 30,
    val blocks: List<ChannelBlock> = emptyList(),
    val everyone: Boolean = true,
    val users: List<String> = emptyList(),
    val automatic: Boolean = false,
    val word: String? = null,
    val personal: Boolean = false,
) {
    /** Its name for the screen. */
    val shownName: Words
        get() = when {
            word == "family" -> words("channel_auto_family")
            word == "yours" -> words("channel_auto_yours")
            word == "new" -> words("channel_auto_new")
            word?.startsWith("decade:") == true -> words("channel_auto_decade", word.substringAfter(':'))
            else -> Words.plain(name)
        }
}

/**
 * A program on a channel. In the guide it's what's recommended: a show, a film or a franchise, never which
 * episode. Tuning in chooses that for whoever watches, and [itemId] is then what plays. [available]: this viewer may watch it (else it's skipped when tuning in).
 */
data class ChannelProgram(
    val itemId: String,
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val subtitle: String?,
    val kind: String,
    val block: String?,
    val available: Boolean,
) {
    fun isOn(nowMs: Long) = nowMs in startMs until endMs

    /** Its title for the screen (the Companion sends none for a title that's left the library). */
    val shownTitle: dev.nitrate.core.words.Words
        get() = if (title.isEmpty()) dev.nitrate.core.words.words("channels_gone_from_library") else dev.nitrate.core.words.Words.plain(title)
}

/** A channel and its programs in a stretch of time. */
data class ChannelGuide(val channel: HouseChannel, val programs: List<ChannelProgram>)

/** The channels plugin: switched on per device in Settings → Plugins; needs the Companion plugin's "channels". */
object ChannelsPlugin : NitratePlugin {
    override val id = "channels"
    override val name = dev.nitrate.core.words.words("plugin_channels_name")
    override val description = dev.nitrate.core.words.words("plugin_channels_description")
    override val enabledByDefault = true

    /** The Companion feature it needs. */
    const val FEATURE = "channels"

    /** The Companion makes channels by itself, and keeps what each person watches on channels apart from their own marks. */
    const val AUTOMATIC = "autochannels"
}

/** Guide and editor helpers for channels. */
object Channels {
    /** How many programs a tune-in queues. */
    const val TUNE_COUNT = 20

    private val DAY_NAMES = listOf(words("channel_day_sun"), words("channel_day_mon"), words("channel_day_tue"), words("channel_day_wed"), words("channel_day_thu"), words("channel_day_fri"), words("channel_day_sat"))

    /** "7:30" / "19:30"-style time for minutes after midnight. */
    fun time(minute: Int): String {
        val m = ((minute % 1440) + 1440) % 1440
        return "${m / 60}:${(m % 60).toString().padStart(2, '0')}"
    }

    /** "Sat 8:00–10:00", "Weekdays 18:00–20:00", "Every day 23:00–1:00". */
    fun describe(block: ChannelBlock): Words {
        val days = block.days.toSet()
        val dayText = when (days) {
            (0..6).toSet() -> words("channel_every_day")
            (1..5).toSet() -> words("channel_weekdays")
            setOf(0, 6) -> words("channel_weekends")
            else -> days.sorted().map { DAY_NAMES[it] }.joined(words("words_comma"))
        }
        return words("channel_slot_time", dayText, time(block.startMinute), time(block.endMinute))
    }

    fun dayName(day: Int): Words = DAY_NAMES[day]

    /** The guide's programs as Live TV-style programs, so the guide layout ([dev.nitrate.core.livetv.Guide]) works on them. */
    fun asTvPrograms(guide: ChannelGuide): List<TvProgram> = guide.programs.map { p ->
        TvProgram(
            id = "${guide.channel.id}:${p.startMs}",
            channelId = guide.channel.id,
            title = p.title,
            startMs = p.startMs,
            endMs = p.endMs,
            episodeTitle = p.subtitle,
            isMovie = p.kind == "Movie",
            isSeries = p.kind == "Series",
        )
    }

    /** The program on [channel] at [nowMs], or the next one (between programs). */
    fun onNow(programs: List<ChannelProgram>, nowMs: Long): ChannelProgram? =
        programs.firstOrNull { it.isOn(nowMs) } ?: programs.filter { it.startMs >= nowMs }.minByOrNull { it.startMs }

    /** Adds [item] to a lineup (once). */
    fun add(sources: List<ChannelSource>, item: MediaItem): List<ChannelSource> =
        if (sources.any { it.id == item.id }) sources else sources + ChannelSource(SourceKind.forItem(item), item.id, item.name)

    /** Moves the source at [from] by [by] places. */
    fun move(sources: List<ChannelSource>, from: Int, by: Int): List<ChannelSource> {
        val to = (from + by).coerceIn(0, sources.lastIndex)
        if (from == to) return sources
        return sources.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** What's wrong with [channel] before saving, or null. */
    fun problem(channel: HouseChannel): Words? = when {
        channel.name.isBlank() -> words("channel_problem_name")
        channel.sources.isEmpty() && channel.blocks.all { it.sources.isEmpty() } -> words("channel_problem_sources")
        channel.blocks.any { it.days.isEmpty() } -> words("channel_problem_days")
        !channel.everyone && channel.users.isEmpty() -> words("channel_problem_who")
        else -> null
    }

    /** The groups to watch a channel live with. */
    fun groupsToTuneInWith(groups: List<dev.nitrate.core.partners.WatchGroup>) = groups.filter { it.others.isNotEmpty() }

    /** The next free channel number. */
    fun nextNumber(channels: List<HouseChannel>) = (channels.maxOfOrNull { it.number } ?: 0) + 1
}
