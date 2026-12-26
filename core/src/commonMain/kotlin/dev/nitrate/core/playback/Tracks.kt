package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.joinedAll
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.formatOneDecimal

/**
 * One choice in a track list; [index] is the server stream index (-1 for "Off", which the apps name
 * from their strings files). The apps show its [pills] on the first line (each in their own words),
 * and the track's own [name] in the file, as it is, on the second. [title] is the same in one short
 * line ("English · Full") for places with room for only that.
 */
data class TrackChoice(
    val index: Int,
    val title: Words,
    val pills: List<TrackPill> = emptyList(),
    val name: String? = null,
    /** For a track Nitrate made: the change that made it (undoing it removes the track), where the Companion knows it. */
    val madeFix: String? = null,
    /** Its place (from 1, in file order) among tracks that would otherwise look exactly the same (inside the file, no title or the same one); null when it looks like no other. */
    val alike: Int? = null,
) {
    val off: Boolean get() = index < 0
}

/** One label on a track, from what Nitrate knows of it; the apps put each into their own words. */
sealed interface TrackPill {
    /** The track's language ([code], ISO 639). */
    data class Language(val code: String) : TrackPill

    /** What a subtitle track holds, from its contents (a partial track whose kind isn't known shows [TrackMark.FORCED] instead). */
    data class Kind(val kind: SubtitleContent) : TrackPill

    data class Mark(val mark: TrackMark) : TrackPill

    /** The format and, for audio, the channels, as the field names them ("SRT", "EAC3", "5.1"). */
    data class Format(val text: Words) : TrackPill
}

/** What the apps say about a track, each in their strings files' words. */
enum class TrackMark {
    /** A subtitle track Nitrate made. */
    NITRATE,

    /** Audio in the title's original language, where there's a choice of languages. */
    ORIGINAL,

    /** Audio in another language than the title's original. */
    DUB,

    /** Tagged default in the file. */
    DEFAULT,

    /** Tagged forced in the file, or a partial subtitle track whose kind (signs and songs, or foreign lines) isn't known: Jellyfin's word for both. */
    FORCED,

    /** A file beside the video (Jellyfin's word), whoever made it. */
    EXTERNAL,

    /** An audio track of commentary. */
    COMMENTARY,

    /** An audio track describing the picture, for people who are blind or have low vision. */
    AUDIO_DESCRIPTION,

    /** A subtitle kind guessed from the track's name and tags: the Companion hasn't scanned what it holds yet. */
    NOT_SCANNED,
}

/** What the track lists know beyond the file's own labels: each subtitle track's kind (from what it holds) and the title's original language. */
data class TrackLabels(
    val kinds: Map<Int, KnownSubtitle> = emptyMap(),
    val originalLanguage: String? = null,
    /** Mark subtitle kinds guessed from a track's name and tags ([TrackMark.NOT_SCANNED]): where the Companion reads tracks, so a guess is the exception. */
    val markUnread: Boolean = false,
)

/** A format as people know it: "SRT" for SubRip, "PGS" for Blu-ray pictures; others as the server names them, in capitals. */
fun formatName(codec: String?): String? = when (val c = codec?.lowercase()?.removePrefix("s_")?.removePrefix("a_")) { // Matroska writes "S_HDMV/PGS", "A_TRUEHD".
    null, "" -> null
    "subrip", "srt", "text/utf8" -> "SRT"
    "text/ass" -> "ASS"
    "text/ssa" -> "SSA"
    "hdmv/pgs", "pgssub", "hdmv_pgs_subtitle", "pgs", "sup" -> "PGS"
    "dvdsub", "dvd_subtitle", "vobsub" -> "VobSub"
    "dvbsub", "dvb_subtitle" -> "DVB"
    "webvtt", "vtt", "text/webvtt" -> "WebVTT"
    "mov_text" -> "MOV_TEXT"
    else -> c.uppercase()
}

/** Audio choices: language, Original or Dub where the original is known, commentary and description, the file's tags, format and channels. */
fun MediaSource.audioChoices(labels: TrackLabels?): List<TrackChoice> {
    labels ?: return audioChoices()
    val soundChoice = TrackKinds.hasSoundChoice(this)
    return streams.filter { it.kind == StreamKind.AUDIO }.map { s ->
        val base = s.toChoice()
        val extra = TrackKinds.isCommentary(s) || AudioDescription.isDescribed(s)
        val known = soundChoice && !extra && Languages.normal(labels.originalLanguage) != null && Languages.normal(s.language) != null
        val marks = listOfNotNull(
            TrackMark.ORIGINAL.takeIf { known && TrackKinds.isOriginal(s, labels.originalLanguage) },
            TrackMark.DUB.takeIf { known && !TrackKinds.isOriginal(s, labels.originalLanguage) },
            TrackMark.COMMENTARY.takeIf { TrackKinds.isCommentary(s) },
            TrackMark.AUDIO_DESCRIPTION.takeIf { AudioDescription.isDescribed(s) },
        )
        base.copy(pills = languagePill(s) + marks.map { TrackPill.Mark(it) } + base.pills.filterNot { it is TrackPill.Language })
    }
}

/** Subtitle choices: language and kind (from what each holds), what Nitrate knows of it, and the format; the track's own title underneath. */
fun MediaSource.subtitleChoices(labels: TrackLabels?): List<TrackChoice> {
    labels ?: return subtitleChoices()
    val off = TrackChoice(-1, words("track_off"))
    return told(listOf(off) + streams.filter { it.kind == StreamKind.SUBTITLE }.map { s ->
        val known = labels.kinds[s.index]
        val kind = known?.kind
        val language = s.language?.let { Languages.normal(it) }?.let(::languageName) ?: s.title?.let { Words.plain(it) } ?: words("track_number", s.index)
        // A partial track says "Forced" (Jellyfin's word) unless Nitrate knows what it holds (it made it as one kind).
        val shownKind = kind?.takeIf { !it.partial || known.partialKnown }
        val forced = s.isForced || (kind?.partial == true && shownKind == null)
        val pills = buildList {
            addAll(languagePill(s))
            shownKind?.let { add(TrackPill.Kind(it)) }
            if (forced) add(TrackPill.Mark(TrackMark.FORCED))
            if (labels.markUnread && known != null && !known.fromContents && !known.made) add(TrackPill.Mark(TrackMark.NOT_SCANNED))
            if (known?.made == true) add(TrackPill.Mark(TrackMark.NITRATE))
            if (s.isExternal) add(TrackPill.Mark(TrackMark.EXTERNAL))
            formatName(s.codec)?.let { add(TrackPill.Format(Words.plain(it))) }
        }
        TrackChoice(
            s.index,
            when {
                shownKind != null -> listOf(language, shownKind.words).joined()
                kind != null -> listOf(language, words("track_forced")).joined()
                else -> s.toChoice().title
            },
            pills,
            name = s.fileTitle?.trim()?.takeIf { it.isNotEmpty() },
            madeFix = known?.madeFix,
        )
    })
}

private fun languagePill(s: MediaStream): List<TrackPill> = listOfNotNull(Languages.normal(s.language)?.let { TrackPill.Language(it) })

fun PlaybackPlan.audioChoices(): List<TrackChoice> = source.audioChoices()

fun PlaybackPlan.subtitleChoices(): List<TrackChoice> = source.subtitleChoices()

fun MediaSource.audioChoices(): List<TrackChoice> = streams.filter { it.kind == StreamKind.AUDIO }.map { it.toChoice() }

fun MediaSource.subtitleChoices(): List<TrackChoice> =
    told(listOf(TrackChoice(-1, words("track_off"))) + streams.filter { it.kind == StreamKind.SUBTITLE }.map { it.toChoice() })

/**
 * [choices] with any that would look the same as another (the same labels and title: two fansub
 * groups' files both titled "English", or untitled) told apart by their external file's own words,
 * what's left of its name after the part the files share and the extension ("Episode 01.en.Commie.ass"
 * beside "Episode 01.en.Erai.ass": "Commie" and "Erai"); those still alike (tracks inside the file,
 * which have no file name) get their place among them in file order ([TrackChoice.alike]: the apps
 * say "English 1", "English 2"). Choices that already differ are left as they are.
 */
fun MediaSource.told(choices: List<TrackChoice>): List<TrackChoice> {
    val fileNames = streams.filter { it.kind == StreamKind.SUBTITLE }.associate { it.index to it.fileName }
    val alike = choices.filter { it.index >= 0 }.groupBy { it.pills to it.name }.values.filter { it.size > 1 }
    if (alike.isEmpty()) return choices
    val words = mutableMapOf<Int, String>()
    for (group in alike) {
        val parts = group.mapNotNull { c -> fileNames[c.index]?.let { c.index to it.substringBeforeLast('.').split('.') } }.toMap()
        if (parts.size < 2) continue
        val shared = parts.values.reduce { a, b -> a.zip(b).takeWhile { (x, y) -> x == y }.map { it.first } }.size
        for ((index, segments) in parts) {
            // Nothing left after the shared part: the last shared word ("en"), so it still says something.
            val own = segments.drop(shared).joinToString(".").ifEmpty { segments.lastOrNull().orEmpty() }
            if (own.isNotBlank()) words[index] = own
        }
    }
    val named = choices.map { c -> words[c.index]?.let { own -> c.copy(name = listOfNotNull(c.name, own).joinToString(" · ")) } ?: c }
    // Still alike (tracks inside the file have no file name): numbered in file order, "English 1", "English 2".
    val places = named.filter { it.index >= 0 }.groupBy { it.pills to it.name }.values.filter { it.size > 1 }
        .flatMap { group -> group.mapIndexed { i, c -> c.index to i + 1 } }.toMap()
    return named.map { c -> places[c.index]?.let { c.copy(alike = it) } ?: c }
}

/** A short name for stream [index] ("Japanese · 5.1", "English (Signs)"), or "Off" for -1. */
fun MediaSource.trackName(index: Int?): Words {
    if (index == null) return words("track_default")
    if (index < 0) return words("track_off")
    val s = streams.firstOrNull { it.index == index } ?: return words("track_number", index)
    val language = s.language?.let(::englishLanguageName)
    // Without a language: the track's own title, else its format ("AAC"), never the server's made-up
    // label ("AAC - Stereo - Default (Forced)"), which repeats the channels and marks shown elsewhere.
    val base = s.language?.let(::languageName) ?: (s.fileTitle ?: formatName(s.codec))?.let { Words.plain(it) } ?: words("track_number", index)
    val extra = listOfNotNull(s.title?.takeIf { language != null && !it.equals(language, ignoreCase = true) && !it.contains(language, ignoreCase = true) }?.let { Words.plain(it) }, words("track_forced").takeIf { s.isForced })
    val named = if (extra.isEmpty()) base else words("track_with_extra", base, extra.joined(words("words_comma")))
    return s.channelLayout?.let { listOf(named, layoutName(it)).joined() } ?: named
}

/** "stereo" and "mono" in the app's words ("Stereo"); other layouts ("5.1", "7.1(side)") as the file has them. */
private fun layoutName(layout: String): Words = when {
    layout.equals("stereo", ignoreCase = true) -> words("track_stereo")
    layout.equals("mono", ignoreCase = true) -> words("track_mono")
    else -> Words.plain(layout)
}

/** "jpn"/"ja" → "Japanese" (in the app's language) for the common ones; anything else as it is. */
fun languageName(code: String): Words = when (LANGUAGES[code.lowercase()]) {
    "English" -> words("lang_english")
    "Japanese" -> words("lang_japanese")
    "Spanish" -> words("lang_spanish")
    "French" -> words("lang_french")
    "German" -> words("lang_german")
    "Italian" -> words("lang_italian")
    "Portuguese" -> words("lang_portuguese")
    "Korean" -> words("lang_korean")
    "Chinese" -> words("lang_chinese")
    "Russian" -> words("lang_russian")
    "Dutch" -> words("lang_dutch")
    "Swedish" -> words("lang_swedish")
    "Norwegian" -> words("lang_norwegian")
    "Danish" -> words("lang_danish")
    "Finnish" -> words("lang_finnish")
    "Polish" -> words("lang_polish")
    "Hindi" -> words("lang_hindi")
    "Arabic" -> words("lang_arabic")
    "Czech" -> words("lang_czech")
    "Slovak" -> words("lang_slovak")
    "Slovenian" -> words("lang_slovenian")
    "Hungarian" -> words("lang_hungarian")
    "Romanian" -> words("lang_romanian")
    "Bulgarian" -> words("lang_bulgarian")
    "Croatian" -> words("lang_croatian")
    "Serbian" -> words("lang_serbian")
    "Bosnian" -> words("lang_bosnian")
    "Macedonian" -> words("lang_macedonian")
    "Albanian" -> words("lang_albanian")
    "Greek" -> words("lang_greek")
    "Turkish" -> words("lang_turkish")
    "Hebrew" -> words("lang_hebrew")
    "Persian" -> words("lang_persian")
    "Urdu" -> words("lang_urdu")
    "Bengali" -> words("lang_bengali")
    "Tamil" -> words("lang_tamil")
    "Telugu" -> words("lang_telugu")
    "Malayalam" -> words("lang_malayalam")
    "Kannada" -> words("lang_kannada")
    "Marathi" -> words("lang_marathi")
    "Gujarati" -> words("lang_gujarati")
    "Punjabi" -> words("lang_punjabi")
    "Thai" -> words("lang_thai")
    "Vietnamese" -> words("lang_vietnamese")
    "Indonesian" -> words("lang_indonesian")
    "Malay" -> words("lang_malay")
    "Filipino" -> words("lang_filipino")
    "Ukrainian" -> words("lang_ukrainian")
    "Estonian" -> words("lang_estonian")
    "Latvian" -> words("lang_latvian")
    "Lithuanian" -> words("lang_lithuanian")
    "Icelandic" -> words("lang_icelandic")
    "Irish" -> words("lang_irish")
    "Welsh" -> words("lang_welsh")
    "Catalan" -> words("lang_catalan")
    "Basque" -> words("lang_basque")
    "Galician" -> words("lang_galician")
    "Georgian" -> words("lang_georgian")
    "Armenian" -> words("lang_armenian")
    "Kazakh" -> words("lang_kazakh")
    "Latin" -> words("lang_latin")
    else -> Words.plain(code)
}

/**
 * Whether a track's own [name] adds anything to what is already said of it: not "Forced" beside its
 * Forced mark, nor "English (SDH)" beside English and SDH.
 */
internal fun saysMore(name: String, language: String?, codec: String?, forced: Boolean, sdh: Boolean): Boolean {
    val said = buildSet {
        language?.let { add(englishLanguageName(it).lowercase()); add(it.lowercase()) }
        formatName(codec)?.let { add(it.lowercase()) }
        if (forced) add("forced")
        if (sdh) addAll(listOf("sdh", "cc", "hi", "hearing", "impaired"))
    }
    return name.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).any { it.isNotEmpty() && it !in said }
}

/** The language's English name, for matching track titles (written in English by most files); the code as it is when unknown. */
internal fun englishLanguageName(code: String): String = LANGUAGES[code.lowercase()] ?: code

private val LANGUAGES = mapOf(
    "eng" to "English", "en" to "English", "jpn" to "Japanese", "ja" to "Japanese", "spa" to "Spanish", "es" to "Spanish",
    "fre" to "French", "fra" to "French", "fr" to "French", "ger" to "German", "deu" to "German", "de" to "German",
    "ita" to "Italian", "it" to "Italian", "por" to "Portuguese", "pt" to "Portuguese", "kor" to "Korean", "ko" to "Korean",
    "chi" to "Chinese", "zho" to "Chinese", "zh" to "Chinese", "rus" to "Russian", "ru" to "Russian", "dut" to "Dutch", "nld" to "Dutch",
    "nl" to "Dutch", "swe" to "Swedish", "sv" to "Swedish", "nor" to "Norwegian", "no" to "Norwegian", "dan" to "Danish", "da" to "Danish",
    "fin" to "Finnish", "fi" to "Finnish", "pol" to "Polish", "pl" to "Polish", "hin" to "Hindi", "hi" to "Hindi", "ara" to "Arabic", "ar" to "Arabic",
    "cs" to "Czech", "ces" to "Czech", "cze" to "Czech", "sk" to "Slovak", "slk" to "Slovak", "slo" to "Slovak", "sl" to "Slovenian",
    "slv" to "Slovenian", "hu" to "Hungarian", "hun" to "Hungarian", "ro" to "Romanian", "ron" to "Romanian", "rum" to "Romanian", "bg" to "Bulgarian",
    "bul" to "Bulgarian", "hr" to "Croatian", "hrv" to "Croatian", "scr" to "Croatian", "sr" to "Serbian", "srp" to "Serbian", "scc" to "Serbian",
    "bs" to "Bosnian", "bos" to "Bosnian", "mk" to "Macedonian", "mkd" to "Macedonian", "mac" to "Macedonian", "sq" to "Albanian", "sqi" to "Albanian",
    "alb" to "Albanian", "el" to "Greek", "ell" to "Greek", "gre" to "Greek", "tr" to "Turkish", "tur" to "Turkish", "he" to "Hebrew",
    "heb" to "Hebrew", "fa" to "Persian", "fas" to "Persian", "per" to "Persian", "ur" to "Urdu", "urd" to "Urdu", "bn" to "Bengali",
    "ben" to "Bengali", "ta" to "Tamil", "tam" to "Tamil", "te" to "Telugu", "tel" to "Telugu", "ml" to "Malayalam", "mal" to "Malayalam",
    "kn" to "Kannada", "kan" to "Kannada", "mr" to "Marathi", "mar" to "Marathi", "gu" to "Gujarati", "guj" to "Gujarati", "pa" to "Punjabi",
    "pan" to "Punjabi", "th" to "Thai", "tha" to "Thai", "vi" to "Vietnamese", "vie" to "Vietnamese", "id" to "Indonesian", "ind" to "Indonesian",
    "ms" to "Malay", "msa" to "Malay", "may" to "Malay", "tl" to "Filipino", "tgl" to "Filipino", "fil" to "Filipino", "uk" to "Ukrainian",
    "ukr" to "Ukrainian", "et" to "Estonian", "est" to "Estonian", "lv" to "Latvian", "lav" to "Latvian", "lt" to "Lithuanian", "lit" to "Lithuanian",
    "is" to "Icelandic", "isl" to "Icelandic", "ice" to "Icelandic", "ga" to "Irish", "gle" to "Irish", "cy" to "Welsh", "cym" to "Welsh",
    "wel" to "Welsh", "ca" to "Catalan", "cat" to "Catalan", "eu" to "Basque", "eus" to "Basque", "baq" to "Basque", "gl" to "Galician",
    "glg" to "Galician", "nb" to "Norwegian", "nob" to "Norwegian", "nn" to "Norwegian", "nno" to "Norwegian", "ka" to "Georgian", "kat" to "Georgian",
    "geo" to "Georgian", "hy" to "Armenian", "hye" to "Armenian", "arm" to "Armenian", "kk" to "Kazakh", "kaz" to "Kazakh", "la" to "Latin",
    "lat" to "Latin",
)

private fun MediaStream.toChoice(): TrackChoice {
    val marks = listOfNotNull(TrackMark.DEFAULT.takeIf { isDefault }, TrackMark.FORCED.takeIf { isForced }, TrackMark.EXTERNAL.takeIf { isExternal })
    val formats = listOfNotNull(formatName(codec)?.let { Words.plain(it) }, channelLayout?.let(::layoutName))
    return TrackChoice(
        index, (title ?: language)?.let { Words.plain(it) } ?: words("track_number", index),
        languagePill(this) + marks.map { TrackPill.Mark(it) } + formats.map { TrackPill.Format(it) },
        name = fileTitle?.trim()?.takeIf { it.isNotEmpty() },
    )
}

/** "VideoCodecNotSupported" -> "Video codec not supported". */
fun String.toReadableReason(): String =
    replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase().replaceFirstChar { it.uppercase() }

/** One part of the player's Info, in the order the picture travels: the file, the server, this device, the screen. */
data class InfoSection(val title: Words, val rows: List<Pair<Words, Words>>)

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
    pictureWords: Words? = null, soundWords: Words? = null,
    /** The quality limit this plays with (away, mobile data, lowered); a row only when it's more than home with no limit. */
    quality: QualityDecision? = null,
    video: VideoPath? = null,
    /** The server's report, for players without a [VideoPath] of their own (iPhone, Windows). */
    serverReport: ServerConversion? = null,
): List<InfoSection> {
    val fileVideo = source.streams.firstOrNull { it.kind == StreamKind.VIDEO }
    val fileAudio = source.streams.firstOrNull { it.index == audioIndex }
    val file = buildList {
        add(words("info_container") to Words.plain(source.container ?: "?"))
        source.bitrate?.let { add(words("info_bitrate") to words("videopath_mbps", formatOneDecimal(it / 1_000_000.0))) }
        fileVideo?.let {
            add(words("info_video") to listOfNotNull<Any>(it.codec?.uppercase(), it.profile, "${it.width}×${it.height}", it.rangeType, it.bitDepth?.let { b -> words("audiopath_bits", b) }).joinedAll())
        }
        fileAudio?.let { add(words("info_audio") to listOfNotNull(it.codec?.uppercase(), it.channelLayout, it.language).joinedAll()) }
    }
    val server = buildList {
        add(words("info_sends") to Decoders.sends(this@infoSections, video?.serverReport ?: serverReport))
        if (transcodeReasons.isNotEmpty()) add(words("info_why") to transcodeReasons.map { Words.plain(it.toReadableReason()) }.joined(words("words_comma")))
        quality?.takeIf { it.place != NetworkPlace.HOME || it.lowered || it.limitBps < PlaybackSettings.NO_LIMIT }?.let { add(words("info_quality") to it.describe()) }
        addAll(
            (video ?: serverReport?.let { r ->
                VideoPath(convertingTo = VideoPath.convertingTo(url).takeIf { method == PlayMethod.TRANSCODE }, serverReport = r)
            })?.serverRows().orEmpty(),
        )
    }
    val device = buildList {
        val rows = video?.deviceRows().orEmpty()
        rows.firstOrNull { it.first == VideoPath.RECEIVES }?.let(::add)
        (pictureWords ?: videoDecoder?.let(Decoders::describe))?.let { add(words("info_picture_decoder") to it) }
        (soundWords ?: Decoders.describeSound(audioDecoder, soundPassedThrough))?.let { add(words("info_sound_decoder") to it) }
        addAll(rows.filter { it.first != VideoPath.RECEIVES })
    }
    return listOf(
        InfoSection(words("info_file"), file),
        InfoSection(words("info_server"), server),
        InfoSection(words("info_this_device"), device),
        InfoSection(words("info_screen"), video?.screenRows().orEmpty()),
    ).filter { it.rows.isNotEmpty() }
}
