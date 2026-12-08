package dev.nitrate.core.diagnostics

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.StreamInfo
import dev.nitrate.core.playback.CapabilityRules
import dev.nitrate.core.playback.DeviceCapabilities
import dev.nitrate.core.playback.PlaybackSettings

/** One movie or show as the health check reads it from the server. */
data class HealthTitle(
    val item: MediaItem,
    val hasOverview: Boolean,
    /** Matched to an online database (TMDB, IMDb, TVDB...). */
    val matched: Boolean,
    /** The streams of each file: a movie's own, a show's per episode (with the episode). */
    val files: List<Pair<MediaItem, StreamInfo>>,
    /** Each file's audio and subtitle tracks with their tags (a movie's own, a show's per episode), for the tracks check. */
    val tracks: List<Pair<MediaItem, List<dev.nitrate.core.model.MediaStream>>> = emptyList(),
)

/** What a health check read: titles, and episodes the server knows are missing. */
data class HealthScan(val titles: List<HealthTitle>, val missingEpisodes: List<MediaItem>)

/** What the check looks for, in the order shown. */
enum class HealthCheck(val title: Words, val explain: Words) {
    ALWAYS_CONVERTS(words("hcheck_always_converts"), words("hcheck_always_converts_explain")),
    TIMING(words("hcheck_timing"), words("hcheck_timing_explain")),
    NO_SEEKING(words("hcheck_no_seeking"), words("hcheck_no_seeking_explain")),
    VARIABLE_RATE(words("hcheck_variable_rate"), words("hcheck_variable_rate_explain")),
    DUPLICATES(words("hcheck_duplicates"), words("hcheck_duplicates_explain")),
    NO_ARTWORK(words("hcheck_no_artwork"), words("hcheck_no_artwork_explain")),
    UNMATCHED(words("hcheck_unmatched"), words("hcheck_unmatched_explain")),
    NO_DESCRIPTION(words("hcheck_no_description"), words("hcheck_no_description_explain")),
    MISSING_EPISODES(words("hcheck_missing_episodes"), words("hcheck_missing_episodes_explain")),
    TRACK_TAGS(words("hcheck_track_tags"), words("hcheck_track_tags_explain")),
    SIGNS_TRACK(words("hcheck_signs_track"), words("hcheck_signs_track_explain")),
    ORIGINAL_UNKNOWN(words("hcheck_original_unknown"), words("hcheck_original_unknown_explain")),
}

/** What can be done about a finding (the ones changing the server need an admin). */
enum class HealthFix(val label: Words, val needsAdmin: Boolean) {
    FIND_IMAGES(words("hfix_find_images"), true),
    FIND_METADATA(words("hfix_find_metadata"), true),
    IDENTIFY(words("hfix_identify"), true),
    MERGE(words("hfix_merge"), true),
    HOW_IT_PLAYS(words("hfix_how_it_plays"), false),
    OPEN(words("hfix_open"), false),
    /** Set the tracks' default and forced tags to match their contents, in the file (MKV, Companion `trackfixes`). */
    FIX_TAGS(words("hfix_fix_tags"), true),
    /** Make a signs and songs track from the full one, beside the video (Companion `trackfixes`). */
    MAKE_SIGNS(words("hfix_make_signs"), true),
}

data class HealthFinding(
    val check: HealthCheck,
    val item: MediaItem,
    val detail: Words,
    /** Other items it concerns (the other copies of a duplicate). */
    val related: List<MediaItem> = emptyList(),
    val fixes: List<HealthFix> = emptyList(),
    /** What Nitrate does instead (the tracks checks). */
    val instead: Words? = null,
    /** The tag changes [HealthFix.FIX_TAGS] makes, per file (item id). */
    val tagFixes: Map<String, List<TagChange>> = emptyMap(),
    /** The full subtitle track [HealthFix.MAKE_SIGNS] makes a forced subtitles track from, per file (item id → stream index). */
    val signsFrom: Map<String, Int> = emptyMap(),
) {
    /**
     * The name shown for it, never an episode's own name (spoilers): "Show · S2 E5", or
     * "Show · S2 E6–E12" for a run of episodes; a film with its year.
     */
    val label: Words get() = HealthLabels.of(item, related)

    /** Its place in a list: by show or title, then season and episode. */
    val sortKey: String get() = (if (item.kind == ItemKind.EPISODE) item.seriesName.orEmpty() else item.name).lowercase() +
        "\u0000" + (item.seasonNumber ?: 0).toString().padStart(4, '0') + (item.indexNumber ?: 0).toString().padStart(5, '0')
}

object HealthLabels {
    fun of(item: MediaItem, related: List<MediaItem> = emptyList()): Words {
        if (item.kind != ItemKind.EPISODE) return item.productionYear?.takeIf { item.kind == ItemKind.MOVIE }?.let { words("hlabel_film_year", item.name, it) } ?: Words.plain(item.name)
        val show = item.seriesName?.let { Words.plain(it) } ?: words("hlabel_a_show")
        val all = (listOf(item) + related).filter { it.kind == ItemKind.EPISODE }
        val seasons = all.mapNotNull { it.seasonNumber }.distinct()
        if (all.size == 1) return words("hlabel_episode", show, item.seasonNumber ?: 0, item.indexNumber ?: 0)
        if (seasons.size != 1) return plural("hlabel_episodes", all.size, show, all.size)
        val numbers = all.mapNotNull { it.indexNumber }.sorted()
        val consecutive = numbers.size == all.size && numbers.zipWithNext().all { (a, b) -> b == a + 1 }
        return if (consecutive) words("hlabel_run", show, seasons[0], numbers.first(), numbers.last()) else plural("hlabel_season_episodes", all.size, show, seasons[0], all.size)
    }
}

/**
 * The library health check: titles missing artwork, descriptions or a match, copies of one
 * title not merged as versions, files this device can never play as they are, and episodes the
 * server knows are missing. Pure: the server is read by [dev.nitrate.core.MediaServer.healthScan].
 */
object LibraryHealth {

    fun findings(
        scan: HealthScan, caps: DeviceCapabilities, settings: PlaybackSettings, timing: List<FileTiming> = emptyList(),
        /** The Companion's readings of each file's subtitles (by item id), for the tracks checks. */
        trackFacts: Map<String, dev.nitrate.core.playback.TrackFacts> = emptyMap(),
        /** The checking admin's language settings: whose language "foreign" sound is foreign to. */
        languages: dev.nitrate.core.playback.AccountLanguages = dev.nitrate.core.playback.AccountLanguages(),
    ): Map<HealthCheck, List<HealthFinding>> {
        val out = mutableMapOf<HealthCheck, MutableList<HealthFinding>>()
        fun add(f: HealthFinding) { out.getOrPut(f.check) { mutableListOf() } += f }
        TrackTagHealth.findings(scan, trackFacts, languages).forEach(::add)

        // The server's timing check, for the files of this scan (a film, or each of a show's episodes).
        if (timing.isNotEmpty()) {
            val byId = timing.associateBy { it.itemId }
            for (t in scan.titles) {
                val files = if (t.files.isEmpty()) listOf(t.item) else t.files.map { it.first }
                for (file in files.distinctBy { it.id }) {
                    val found = byId[file.id] ?: continue
                    // Each kind under its own heading: skipping and frame rate apart from sound and picture timing.
                    for ((check, issues) in found.issues.groupBy { FileTimings.check(it) }) {
                        add(HealthFinding(check, file, Words.plain(issues.joinToString(" ") { it.text }), fixes = listOf(HealthFix.HOW_IT_PLAYS, HealthFix.OPEN)))
                    }
                }
            }
        }

        for (t in scan.titles) {
            val i = t.item
            val noPoster = i.images.primary == null
            val noBackdrop = i.images.backdrops.isEmpty()
            if (noPoster || noBackdrop) add(HealthFinding(HealthCheck.NO_ARTWORK, i, when {
                noPoster && noBackdrop -> words("health_no_poster_background")
                noPoster -> words("health_no_poster")
                else -> words("health_no_background")
            }, fixes = listOf(HealthFix.FIND_IMAGES)))
            if (!t.matched) add(HealthFinding(HealthCheck.UNMATCHED, i, words("health_no_match"), fixes = listOf(HealthFix.IDENTIFY)))
            else if (!t.hasOverview) add(HealthFinding(HealthCheck.NO_DESCRIPTION, i, words("health_no_description"), fixes = listOf(HealthFix.FIND_METADATA)))

            // A device reporting no video decoders at all hasn't been read properly: say nothing rather than everything.
            val converting = if (caps.video.isEmpty()) emptyList() else t.files.mapNotNull { (file, streams) -> whyConverts(streams, caps, settings)?.let { file to it } }
            if (converting.isNotEmpty()) {
                val reasons = converting.map { it.second }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.joined(words("words_semicolon"))
                val detail = if (i.kind == ItemKind.SERIES) plural("health_episodes_convert", t.files.size, converting.size, t.files.size, reasons) else reasons
                add(HealthFinding(HealthCheck.ALWAYS_CONVERTS, i, detail, fixes = listOf(HealthFix.HOW_IT_PLAYS)))
            }
        }

        // The same movie as separate titles (not versions of one): same name and year.
        scan.titles.filter { it.item.kind == ItemKind.MOVIE }
            .groupBy { key(it.item.name) to it.item.productionYear }
            .values.filter { it.size > 1 }
            .forEach { copies ->
                val first = copies.first().item
                add(HealthFinding(
                    HealthCheck.DUPLICATES, first,
                    first.productionYear?.let { plural("health_copies_year", copies.size, copies.size, it) } ?: plural("health_copies", copies.size, copies.size),
                    related = copies.drop(1).map { it.item },
                    fixes = listOf(HealthFix.MERGE),
                ))
            }

        scan.missingEpisodes.filter { it.seriesId != null }.groupBy { it.seriesId!! }.forEach { (seriesId, episodes) ->
            val sorted = episodes.sortedWith(compareBy({ it.seasonNumber ?: 0 }, { it.indexNumber ?: 0 }))
            val shown = sorted.take(6).map { words("hlabel_short", it.seasonNumber ?: 0, it.indexNumber ?: 0) }.joined(words("words_comma"))
            val labels = if (sorted.size > 6) plural("health_and_more", sorted.size - 6, shown, sorted.size - 6) else shown
            val series = MediaItem(seriesId, sorted.first().seriesName.orEmpty(), ItemKind.SERIES)
            add(HealthFinding(HealthCheck.MISSING_EPISODES, series, plural("health_missing", episodes.size, episodes.size, labels), fixes = listOf(HealthFix.OPEN)))
        }

        return HealthCheck.entries.mapNotNull { c -> out[c]?.sortedBy { it.sortKey }?.let { c to it } }.toMap()
    }

    private val RANGE_TYPES = mapOf("sdr" to "SDR", "hdr10" to "HDR10", "hdr10plus" to "HDR10Plus", "hlg" to "HLG", "dovi" to "DOVI",
        "hdr10base" to "HDR10", "hlgbase" to "HLG", "sdrbase" to "SDR")
    private val RANGE_NAMES = mapOf("dovi" to "Dolby Vision", "hdr10plus" to "HDR10+", "hdr10" to "HDR10", "hlg" to "HLG")

    private fun key(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Why a file can never play as it is on this device (null: it can, at least sometimes):
     * a video codec, bit depth or HDR format this device doesn't take, or no audio track it plays.
     */
    fun whyConverts(streams: StreamInfo, caps: DeviceCapabilities, settings: PlaybackSettings): Words? {
        val video = streams.video.firstOrNull()
        if (video != null) {
            val codec = video.codec
            val limit = CapabilityRules.videoLimits(caps, settings).firstOrNull { it.codec == codec }
            if (codec != null && limit == null) return words("health_conv_video", codecName(codec))
            if (limit != null && (video.bitDepth ?: 8) > 8 && !limit.tenBit) return words("health_conv_ten_bit", codecName(codec))
            val ranges = CapabilityRules.allowedRangeTypes(caps, settings).toSet()
            // Shown as is when any of its forms (Dolby Vision's HDR10 base layer, say) is one the display takes.
            if (video.ranges.isNotEmpty() && video.ranges.none { RANGE_TYPES[it] in ranges }) {
                val best = listOf("dovi", "hdr10plus", "hdr10", "hlg").firstOrNull { it in video.ranges }
                return words("health_conv_range", RANGE_NAMES[best] ?: "HDR")
            }
        }
        if (streams.audio.isNotEmpty()) {
            val allowed = CapabilityRules.audioCodecs(caps, settings).filter { it.allowed }.map { it.id }.toSet()
            if (streams.audio.none { it in allowed }) return words("health_conv_audio", streams.audio.joinToString("/") { codecName(it) })
        }
        return null
    }

    private fun codecName(codec: String?) = when (codec) {
        "hevc" -> "HEVC"
        "h264" -> "H.264"
        "av1" -> "AV1"
        "vp9" -> "VP9"
        "mpeg2video" -> "MPEG-2"
        "mpeg4" -> "MPEG-4"
        "vc1" -> "VC-1"
        "truehd" -> "TrueHD"
        "dts" -> "DTS"
        "eac3" -> "Dolby Digital Plus"
        "ac3" -> "Dolby Digital"
        null -> "?"
        else -> codec.uppercase()
    }
}
