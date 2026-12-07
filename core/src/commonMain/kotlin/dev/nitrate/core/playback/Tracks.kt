package dev.nitrate.core.playback

import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.formatOneDecimal

/**
 * One choice in a track list; [index] is the server stream index (-1 for "Off", which the apps name
 * from their strings files). Under its [title] the apps show, in this order, its [marks] in their
 * own words, the file's own [name] for it in quotes (where it says more than the language), its
 * [format] as it is ("SRT", "AAC · 5.1"), and "Recommended" when [recommended] (what the household's
 * recommended way picks here, an admin's choice).
 */
data class TrackChoice(
    val index: Int,
    val title: String,
    val marks: List<TrackMark> = emptyList(),
    val name: String? = null,
    val format: String? = null,
    val recommended: Boolean = false,
    /** For a track Nitrate made: the change that made it (undoing it removes the track), where the Companion knows it. */
    val madeFix: String? = null,
) {
    val off: Boolean get() = index < 0
}

/** What the apps say about a track beside its title, each in their strings files' words. */
enum class TrackMark {
    /** A subtitle track Nitrate made. */
    MADE_BY_NITRATE,

    /** Audio in the title's original language, where there's a choice of languages. */
    ORIGINAL,

    /** Tagged default in the file. */
    DEFAULT,

    /** Tagged forced in the file (Jellyfin's word: shown even with subtitles off). */
    FORCED,

    /** A file beside the video (Jellyfin's word), whoever made it. */
    EXTERNAL,

    /** An audio track of commentary. */
    COMMENTARY,

    /** An audio track describing the picture, for people who are blind or have low vision. */
    AUDIO_DESCRIPTION,

    /** A subtitle kind guessed from the track's name and tags: the Companion hasn't read what it holds yet. */
    NOT_READ,
}

/**
 * What the track lists know beyond the file's own labels: each subtitle track's kind (from what
 * it holds), the title's original language, and what the household's recommended way picks.
 */
data class TrackLabels(
    val kinds: Map<Int, KnownSubtitle> = emptyMap(),
    val originalLanguage: String? = null,
    val recommendedAudio: Int? = null,
    val recommendedSubtitle: Int? = null,
    /** Mark subtitle kinds guessed from a track's name and tags ([TrackMark.NOT_READ]): where the Companion reads tracks, so a guess is the exception. */
    val markUnread: Boolean = false,
)

/** Audio choices with "Original" marked and the household's recommended track. */
fun MediaSource.audioChoices(labels: TrackLabels?): List<TrackChoice> {
    labels ?: return audioChoices()
    val soundChoice = TrackKinds.hasSoundChoice(this)
    return streams.filter { it.kind == StreamKind.AUDIO }.map { s ->
        val base = s.toChoice()
        val original = soundChoice && TrackKinds.isOriginal(s, labels.originalLanguage) && !TrackKinds.isCommentary(s) && !AudioDescription.isDescribed(s)
        base.copy(
            marks = listOfNotNull(
                TrackMark.ORIGINAL.takeIf { original },
                TrackMark.COMMENTARY.takeIf { TrackKinds.isCommentary(s) },
                TrackMark.AUDIO_DESCRIPTION.takeIf { AudioDescription.isDescribed(s) },
            ) + base.marks,
            recommended = labels.recommendedAudio == s.index,
        )
    }
}

/** Subtitle choices named by language and kind ("English · Signs and songs"), not the file's label, with the recommended one marked. */
fun MediaSource.subtitleChoices(labels: TrackLabels?): List<TrackChoice> {
    labels ?: return subtitleChoices()
    val off = TrackChoice(-1, "Off", recommended = labels.recommendedSubtitle == -1)
    return listOf(off) + streams.filter { it.kind == StreamKind.SUBTITLE }.map { s ->
        val known = labels.kinds[s.index]
        val kind = known?.kind
        val language = s.language?.let { Languages.normal(it) }?.let(::languageName) ?: s.title ?: "Track ${s.index}"
        // The file's own title for the track, not the server's name built from it and the flags.
        val ownName = s.fileTitle?.trim()?.takeIf { t ->
            t.isNotEmpty() && known?.made != true && !t.equals(language, ignoreCase = true) && !t.equals(kind?.words, ignoreCase = true)
        }
        TrackChoice(
            s.index,
            if (kind != null) "$language · ${kind.words}" else s.toChoice().title,
            marks = listOfNotNull(
                TrackMark.NOT_READ.takeIf { labels.markUnread && known != null && !known.fromContents && known.made != true },
                TrackMark.MADE_BY_NITRATE.takeIf { known?.made == true },
                TrackMark.FORCED.takeIf { s.isForced },
                TrackMark.EXTERNAL.takeIf { s.isExternal },
            ),
            // Where the file's name for it says more than the language ("Latin America"), so two tracks of one kind can be told apart.
            name = if (kind != null) ownName else null,
            format = s.codec?.uppercase(),
            recommended = labels.recommendedSubtitle == s.index,
            madeFix = known?.madeFix,
        )
    }
}

fun PlaybackPlan.audioChoices(): List<TrackChoice> = source.audioChoices()

fun PlaybackPlan.subtitleChoices(): List<TrackChoice> = source.subtitleChoices()

fun MediaSource.audioChoices(): List<TrackChoice> = streams.filter { it.kind == StreamKind.AUDIO }.map { it.toChoice() }

fun MediaSource.subtitleChoices(): List<TrackChoice> =
    listOf(TrackChoice(-1, "Off")) + streams.filter { it.kind == StreamKind.SUBTITLE }.map { it.toChoice() }

/** A short name for stream [index] ("Japanese · 5.1", "English (Signs)"), or "Off" for -1. */
fun MediaSource.trackName(index: Int?): String {
    if (index == null) return "Default"
    if (index < 0) return "Off"
    val s = streams.firstOrNull { it.index == index } ?: return "Track $index"
    val language = s.language?.let(::languageName)
    val base = language ?: s.title ?: "Track $index"
    val extra = listOfNotNull(s.title?.takeIf { language != null && !it.equals(language, ignoreCase = true) && !it.contains(language, ignoreCase = true) }, "Forced".takeIf { s.isForced })
    return base + (if (extra.isEmpty()) "" else " (${extra.joinToString(", ")})") + (s.channelLayout?.let { " · $it" } ?: "")
}

/** "jpn"/"ja" → "Japanese" for the common ones; anything else as it is. */
fun languageName(code: String): String = LANGUAGES[code.lowercase()] ?: code

private val LANGUAGES = mapOf(
    "eng" to "English", "en" to "English", "jpn" to "Japanese", "ja" to "Japanese", "spa" to "Spanish", "es" to "Spanish",
    "fre" to "French", "fra" to "French", "fr" to "French", "ger" to "German", "deu" to "German", "de" to "German",
    "ita" to "Italian", "it" to "Italian", "por" to "Portuguese", "pt" to "Portuguese", "kor" to "Korean", "ko" to "Korean",
    "chi" to "Chinese", "zho" to "Chinese", "zh" to "Chinese", "rus" to "Russian", "ru" to "Russian", "dut" to "Dutch", "nld" to "Dutch",
    "nl" to "Dutch", "swe" to "Swedish", "sv" to "Swedish", "nor" to "Norwegian", "no" to "Norwegian", "dan" to "Danish", "da" to "Danish",
    "fin" to "Finnish", "fi" to "Finnish", "pol" to "Polish", "pl" to "Polish", "hin" to "Hindi", "hi" to "Hindi", "ara" to "Arabic", "ar" to "Arabic",
)

private fun MediaStream.toChoice(): TrackChoice {
    val marks = listOfNotNull(TrackMark.DEFAULT.takeIf { isDefault }, TrackMark.FORCED.takeIf { isForced }, TrackMark.EXTERNAL.takeIf { isExternal })
    return TrackChoice(index, title ?: language ?: "Track $index", marks, format = listOfNotNull(codec?.uppercase(), channelLayout).joinToString(" · ").ifEmpty { null })
}

/** "VideoCodecNotSupported" -> "Video codec not supported". */
fun String.toReadableReason(): String =
    replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase().replaceFirstChar { it.uppercase() }

/** One part of the player's Info, in the order the picture travels: the file, the server, this device, the screen. */
data class InfoSection(val title: String, val rows: List<Pair<String, String>>)

/**
 * The player's Info in the order the picture travels, so each decoder is read in its place: what
 * the file has; what the server does with it (sends it as it is, repackaged, or converted, and how
 * it's converting, [VideoPath.serverRows]); what this device receives and who decodes it here, in
 * plain words with the decoder's name in brackets ([Decoders]; [soundPassedThrough]: the sound goes
 * on untouched to the TV or receiver); and the screen. When the server converts, both decode: it
 * decodes the file and encodes something new, and this device decodes that.
 */
fun PlaybackPlan.infoSections(
    videoDecoder: String?, audioDecoder: String?, soundPassedThrough: Boolean = false,
    /** Already in plain words (mpv's, Apple's player): shown as they are in place of [videoDecoder]/[audioDecoder]. */
    pictureWords: String? = null, soundWords: String? = null,
    /** The quality limit this plays with (away, mobile data, lowered); a row only when it's more than home with no limit. */
    quality: QualityDecision? = null,
    video: VideoPath? = null,
    /** The server's report, for players without a [VideoPath] of their own (iPhone, Windows). */
    serverReport: ServerConversion? = null,
): List<InfoSection> {
    val fileVideo = source.streams.firstOrNull { it.kind == StreamKind.VIDEO }
    val fileAudio = source.streams.firstOrNull { it.index == audioIndex }
    val file = buildList {
        add("Container" to (source.container ?: "?"))
        source.bitrate?.let { add("Bitrate" to "${formatOneDecimal(it / 1_000_000.0)} Mbps") }
        fileVideo?.let {
            add("Video" to listOfNotNull(it.codec?.uppercase(), it.profile, "${it.width}×${it.height}", it.rangeType, it.bitDepth?.let { b -> "$b-bit" }).joinToString(" · "))
        }
        fileAudio?.let { add("Audio" to listOfNotNull(it.codec?.uppercase(), it.channelLayout, it.language).joinToString(" · ")) }
    }
    val server = buildList {
        add("Sends" to Decoders.sends(this@infoSections, video?.serverReport ?: serverReport))
        if (transcodeReasons.isNotEmpty()) add("Why" to transcodeReasons.joinToString(", ") { it.toReadableReason() })
        quality?.takeIf { it.place != NetworkPlace.HOME || it.lowered || it.limitBps < PlaybackSettings.NO_LIMIT }?.let { add("Quality" to it.describe()) }
        addAll(
            (video ?: serverReport?.let { r ->
                VideoPath(convertingTo = VideoPath.convertingTo(url).takeIf { method == PlayMethod.TRANSCODE }, serverReport = r)
            })?.serverRows().orEmpty(),
        )
    }
    val device = buildList {
        val rows = video?.deviceRows().orEmpty()
        rows.firstOrNull { it.first == "Receives" }?.let(::add)
        (pictureWords ?: videoDecoder?.let(Decoders::describe))?.let { add("Picture decoder" to it) }
        (soundWords ?: Decoders.describeSound(audioDecoder, soundPassedThrough))?.let { add("Sound decoder" to it) }
        addAll(rows.filter { it.first != "Receives" })
    }
    return listOf(
        InfoSection("File", file),
        InfoSection("Server", server),
        InfoSection("This device", device),
        InfoSection("Screen", video?.screenRows().orEmpty()),
    ).filter { it.rows.isNotEmpty() }
}
