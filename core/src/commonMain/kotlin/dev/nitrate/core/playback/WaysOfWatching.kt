package dev.nitrate.core.playback

import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import kotlinx.serialization.Serializable

/*
 * Ways of watching: which sound and subtitles a show starts with, by the kind of each track (read
 * from what it holds, not its label), per show and per person, whatever each file's track order or
 * tags. The order of choice is [TrackChooser.choose]; the Companion reads the subtitles' contents
 * nightly ([TrackFacts]); [TrackKinds] turns those readings into kinds.
 */

/** What the Companion read from one subtitle track of a file (`GET /Nitrate/Tracks/{itemId}`). */
@Serializable
data class SubtitleFacts(
    /** The server's stream index. */
    val index: Int,
    /** How many lines (cues) it has. */
    val lines: Int,
    /** How long its lines are on screen in all, overlaps counted once (ms). */
    val spokenMs: Long,
    /** The share (0–1) of the running time's tenths holding at least one line: 1 is all the way through. */
    val spread: Float,
    /** The share (0–1) of lines describing sounds or naming speakers ("[door slams]", "JOHN:", music notes). */
    val sounds: Float = 0f,
    /** A picture-based track (PGS, VobSub): lines and timing are read, the words aren't, so [sounds] is unknown. */
    val picture: Boolean = false,
)

/** What the Companion read from a file's subtitles, once per file version. */
@Serializable
data class TrackFacts(
    val itemId: String,
    /** The running time it was read against (ms). */
    val runtimeMs: Long,
    val subtitles: List<SubtitleFacts> = emptyList(),
    /** The subtitle tracks Nitrate made (Make a track, Save as a track), named even before the Companion reads them. */
    val made: List<MadeTrack> = emptyList(),
) {
    fun of(index: Int): SubtitleFacts? = subtitles.firstOrNull { it.index == index }

    fun madeOf(index: Int): MadeTrack? = made.firstOrNull { it.index == index }
}

/** A subtitle track Nitrate made: its stream index, [kind] ("signs", "foreign" or "styled"), and the change that made it ([fixId]: undoing it removes the track; null when known only by its file's name). */
@Serializable
data class MadeTrack(val index: Int, val kind: String, val fixId: String? = null) {
    /** What it was made to hold; null for forced subtitles taken from a picture track (signs or foreign lines, by its language). */
    val content: SubtitleContent?
        get() = when (kind) {
            "signs" -> SubtitleContent.SIGNS
            "foreign" -> SubtitleContent.FOREIGN_LINES
            "forced" -> null
            else -> SubtitleContent.FULL
        }
}

/** What a subtitle track holds. Stored names are not; [words] are what the apps show. */
enum class SubtitleContent(val words: String) {
    FULL("Full"),
    SIGNS("Signs and songs"),
    /** A few lines in a film otherwise in the track's own language (the Elvish in an English film). */
    FOREIGN_LINES("Foreign lines only"),
    HEARING_IMPAIRED("Hearing-impaired"),
    COMMENTARY("Commentary"),
    /** No lines, or nearly none: nothing to show. */
    EMPTY("Empty"),
    ;

    /** A track meant to be shown with sound in its own language (it translates only what isn't). */
    val partial: Boolean get() = this == SIGNS || this == FOREIGN_LINES

    /** A track carrying the dialogue. */
    val dialogue: Boolean get() = this == FULL || this == HEARING_IMPAIRED
}

/**
 * A subtitle track's kind, whether it was read from its contents or only guessed from its name and
 * tags, and whether Nitrate [made] it (its kind is then what it was made to hold until it's read:
 * once read, what it holds wins, so a made track that is really a copy shows as one).
 */
data class KnownSubtitle(val stream: MediaStream, val kind: SubtitleContent, val fromContents: Boolean, val made: Boolean = false, val madeFix: String? = null)

/** Language codes compared whatever their form: "ja" (TMDB's) and "jpn" (the file's) are one language. */
object Languages {
    private val TWO_TO_THREE = mapOf(
        "en" to "eng", "ja" to "jpn", "es" to "spa", "fr" to "fra", "de" to "deu", "it" to "ita", "pt" to "por", "ko" to "kor",
        "zh" to "zho", "ru" to "rus", "nl" to "nld", "sv" to "swe", "no" to "nor", "nb" to "nor", "nn" to "nor", "da" to "dan",
        "fi" to "fin", "pl" to "pol", "hi" to "hin", "ar" to "ara", "th" to "tha", "vi" to "vie", "tr" to "tur", "he" to "heb",
        "id" to "ind", "uk" to "ukr", "cs" to "ces", "hu" to "hun", "el" to "ell", "ro" to "ron", "tl" to "tgl", "ms" to "msa",
        "bn" to "ben", "ta" to "tam", "te" to "tel", "fa" to "fas", "ca" to "cat", "hr" to "hrv", "sr" to "srp", "bg" to "bul",
        "sk" to "slk", "sl" to "slv", "et" to "est", "lv" to "lav", "lt" to "lit", "is" to "isl", "ga" to "gle", "cy" to "cym",
        "ml" to "mal", "kn" to "kan", "mr" to "mar", "ur" to "urd", "pa" to "pan", "gu" to "guj", "cn" to "zho",
    )

    /** Bibliographic codes some files use, as the terminology ones. */
    private val B_TO_T = mapOf(
        "fre" to "fra", "ger" to "deu", "chi" to "zho", "dut" to "nld", "cze" to "ces", "gre" to "ell", "rum" to "ron",
        "may" to "msa", "per" to "fas", "ice" to "isl", "slo" to "slk", "wel" to "cym", "nob" to "nor", "nno" to "nor",
    )

    /** "ja", "jpn", "ja-JP" → "jpn"; null for nothing or "und" (undetermined). */
    fun normal(code: String?): String? {
        val c = code?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_')?.takeIf { it.isNotEmpty() } ?: return null
        if (c == "und" || c == "unk" || c == "mul" || c == "zxx" || c == "xx") return null
        return TWO_TO_THREE[c] ?: B_TO_T[c] ?: c
    }

    fun same(a: String?, b: String?): Boolean {
        val x = normal(a) ?: return false
        return x == normal(b)
    }
}

/** The account's language settings on the server (Jellyfin's profile → Playback and Subtitles). */
@Serializable
data class AccountLanguages(val audio: String? = null, val subtitle: String? = null) {
    /** The language this person reads and listens in: their audio language, else their subtitle language. */
    val own: String? get() = Languages.normal(audio) ?: Languages.normal(subtitle)

    /** They speak [language] (their audio language is it), so its original sound needs no subtitles. */
    fun speaks(language: String?): Boolean = Languages.same(audio, language)
}

object TrackKinds {
    /** Fewer lines than this is an empty track (a default flag on one is ignored). */
    const val EMPTY_LINES = 3

    /** A track spread through at least this share of the running time, and… */
    const val FULL_SPREAD = 0.6f

    /** …with lines on screen at least this share of it, carries the dialogue. */
    const val FULL_SPOKEN = 0.12f

    /** Next to a fuller track in the same file, one with at most this share of its lines is partial whatever its spread. */
    const val PARTIAL_OF_FULLEST = 0.35f

    /** A full track with at least this share of lines describing sounds or speakers is for the hearing-impaired. */
    const val HEARING_IMPAIRED_SOUNDS = 0.08f

    private val SIGNS_WORDS = Regex("""(?i)\b(signs?|songs?|s\s*&\s*s|s\s*/\s*s|karaoke|on-?screen|titles only|lyrics)\b""")
    private val FOREIGN_WORDS = Regex("""(?i)\b(forced|foreign|non-?english|alien|elvish)\b""")
    private val HI_WORDS = Regex("""(?i)\b(sdh|hoh|hi|cc|hearing[ -]?impaired|deaf|closed captions?)\b""")
    private val COMMENTARY_WORDS = Regex("""(?i)\b(commentary|commentaries|kommentar|commentaire)\b""")

    /** Each subtitle track of [source] with its kind, from [facts] where the Companion read the file. */
    fun subtitles(source: MediaSource, facts: TrackFacts?, originalLanguage: String?): Map<Int, KnownSubtitle> {
        val subs = source.streams.filter { it.kind == StreamKind.SUBTITLE }
        val fullest = subs.mapNotNull { facts?.of(it.index)?.lines }.maxOrNull() ?: 0
        return subs.associate { s ->
            val known = subtitle(s, facts?.of(s.index), facts?.runtimeMs ?: 0L, originalLanguage, fullest)
            val made = facts?.madeOf(s.index)
            s.index to when {
                made == null -> known
                known.fromContents -> known.copy(made = true, madeFix = made.fixId)
                else -> KnownSubtitle(s, made.content ?: known.kind, fromContents = false, made = true, madeFix = made.fixId)
            }
        }
    }

    /**
     * What [stream] holds: from its [facts] (the lines, how they spread, how much of [runtimeMs]
     * they cover, next to the [fullest] track of the same file), with the track's title only as a
     * second clue; without facts, from the title and tags alone.
     */
    fun subtitle(stream: MediaStream, facts: SubtitleFacts?, runtimeMs: Long, originalLanguage: String?, fullest: Int = 0): KnownSubtitle {
        val title = stream.title.orEmpty()
        if (COMMENTARY_WORDS.containsMatchIn(title)) return KnownSubtitle(stream, SubtitleContent.COMMENTARY, facts != null)
        if (facts == null || runtimeMs <= 0) return KnownSubtitle(stream, byName(stream, originalLanguage), false)
        if (facts.lines < EMPTY_LINES) return KnownSubtitle(stream, SubtitleContent.EMPTY, true)
        val spoken = facts.spokenMs.toFloat() / runtimeMs
        val small = fullest > 0 && facts.lines < fullest * PARTIAL_OF_FULLEST
        val full = facts.spread >= FULL_SPREAD && spoken >= FULL_SPOKEN && !small
        val kind = when {
            full && (facts.sounds >= HEARING_IMPAIRED_SOUNDS || (facts.picture && HI_WORDS.containsMatchIn(title))) -> SubtitleContent.HEARING_IMPAIRED
            full -> SubtitleContent.FULL
            else -> partialKind(stream, originalLanguage)
        }
        return KnownSubtitle(stream, kind, true)
    }

    /**
     * Signs and songs or foreign lines, for a track known to be partial: foreign lines when the
     * title is in the track's own language (an English film's Elvish), signs and songs when the
     * track translates another language's title (an anime's English signs); the name decides when
     * the title's language isn't known.
     */
    private fun partialKind(stream: MediaStream, originalLanguage: String?): SubtitleContent = when {
        originalLanguage != null && stream.language != null ->
            if (Languages.same(stream.language, originalLanguage)) SubtitleContent.FOREIGN_LINES else SubtitleContent.SIGNS
        FOREIGN_WORDS.containsMatchIn(stream.title.orEmpty()) && !SIGNS_WORDS.containsMatchIn(stream.title.orEmpty()) -> SubtitleContent.FOREIGN_LINES
        else -> SubtitleContent.SIGNS
    }

    /** A guess from the name and tags only (the Companion hasn't read the file). */
    private fun byName(stream: MediaStream, originalLanguage: String?): SubtitleContent {
        val title = stream.title.orEmpty()
        return when {
            SIGNS_WORDS.containsMatchIn(title) -> SubtitleContent.SIGNS
            stream.isForced || FOREIGN_WORDS.containsMatchIn(title) -> partialKind(stream, originalLanguage)
            HI_WORDS.containsMatchIn(title) -> SubtitleContent.HEARING_IMPAIRED
            else -> SubtitleContent.FULL
        }
    }

    /**
     * Every audio track's language is known and none is [subtitle]'s (a film with only foreign
     * audio): full subtitles tagged forced are then right, shown even with subtitles off.
     */
    fun onlyOtherAudio(source: MediaSource, subtitle: MediaStream): Boolean {
        val audio = source.streams.filter { it.kind == StreamKind.AUDIO }
        return audio.isNotEmpty() && Languages.normal(subtitle.language) != null &&
            audio.all { Languages.normal(it.language) != null } && audio.none { Languages.same(it.language, subtitle.language) }
    }

    fun isCommentary(audio: MediaStream): Boolean = COMMENTARY_WORDS.containsMatchIn(audio.title.orEmpty())

    /** Audio tracks that are the title itself (not commentary or audio description). */
    fun mainAudio(source: MediaSource): List<MediaStream> = source.streams.filter {
        it.kind == StreamKind.AUDIO && !isCommentary(it) && !AudioDescription.isDescribed(it)
    }

    /** The show offers a real choice of sound: main audio in more than one language. */
    fun hasSoundChoice(source: MediaSource): Boolean =
        mainAudio(source).mapNotNull { Languages.normal(it.language) }.distinct().size > 1

    fun isOriginal(audio: MediaStream, originalLanguage: String?): Boolean = Languages.same(audio.language, originalLanguage)
}

/**
 * How a person watches a show: original sound with full subtitles, a dub with its signs and songs
 * translated, a dub alone, or the original with no subtitles (offered only to those who speak it).
 * Stored by name in track memory (display settings, synced, per display profile): never rename.
 */
enum class WayOfWatching(val label: String) {
    ORIGINAL_SUBTITLES("Original with subtitles"),
    DUB_SIGNS("Dubbed, with signs and songs"),
    DUB("Dubbed"),
    ORIGINAL_ONLY("Original, no subtitles"),
    ;

    val original: Boolean get() = this == ORIGINAL_SUBTITLES || this == ORIGINAL_ONLY

    /** What it means for this show in plain words ("Japanese audio, English subtitles"). */
    fun describe(originalLanguage: String?, ownLanguage: String?): String {
        val orig = originalLanguage?.let(::languageName) ?: "Original"
        val own = ownLanguage?.let(::languageName)
        return when (this) {
            ORIGINAL_SUBTITLES -> "$orig audio, ${own?.let { "$it subtitles" } ?: "subtitles"}"
            DUB_SIGNS -> "${own ?: "Dubbed"} audio, on-screen text translated"
            DUB -> "${own ?: "Dubbed"} audio, no subtitles"
            ORIGINAL_ONLY -> "$orig audio, no subtitles"
        }
    }

    companion object {
        /**
         * The ways a show offers this person: none when its sound has no choice of language or
         * its original language isn't known; the original with no subtitles only when they speak it.
         */
        fun offered(source: MediaSource, originalLanguage: String?, languages: AccountLanguages): List<WayOfWatching> {
            if (Languages.normal(originalLanguage) == null || !TrackKinds.hasSoundChoice(source)) return emptyList()
            val main = TrackKinds.mainAudio(source)
            if (main.none { TrackKinds.isOriginal(it, originalLanguage) } || main.all { TrackKinds.isOriginal(it, originalLanguage) }) return emptyList()
            return listOfNotNull(ORIGINAL_SUBTITLES, DUB_SIGNS, DUB, ORIGINAL_ONLY.takeIf { languages.speaks(originalLanguage) })
        }

        /**
         * The way someone's track picks say they watch (after a change in the player or on a details
         * page): null when the picks don't say (a dub with full subtitles, a commentary track), so
         * the show's way stays as it was.
         */
        fun fromPicks(audio: MediaStream?, subtitle: KnownSubtitle?, originalLanguage: String?): WayOfWatching? {
            audio ?: return null
            if (Languages.normal(originalLanguage) == null || TrackKinds.isCommentary(audio)) return null
            val original = TrackKinds.isOriginal(audio, originalLanguage)
            val sameLanguage = subtitle != null && (subtitle.stream.language == null || Languages.same(subtitle.stream.language, audio.language))
            return when {
                original && subtitle == null -> ORIGINAL_ONLY
                original && subtitle!!.kind.dialogue && !sameLanguage -> ORIGINAL_SUBTITLES
                original && subtitle!!.kind == SubtitleContent.FOREIGN_LINES && sameLanguage -> ORIGINAL_ONLY
                original -> null
                subtitle == null -> DUB
                subtitle.kind.partial && sameLanguage -> DUB_SIGNS
                else -> null
            }
        }
    }
}

/**
 * The household's starting way for one original language ("*": every other language), as the
 * Companion keeps it (`GET /Nitrate/Ways`): the admin's choice, if any, and how many people here
 * watch that language each way (counts only, never who or which titles).
 */
@Serializable
data class HouseholdWay(
    val language: String,
    /** Set by an admin: the "Recommended" way. Null: follow what the household chooses. */
    val way: WayOfWatching? = null,
    val people: Map<WayOfWatching, Int> = emptyMap(),
) {
    /** The way most people here chose for this language (null on a tie or with nobody). */
    val mostChosen: WayOfWatching?
        get() {
            val top = people.entries.filter { it.value > 0 }.sortedByDescending { it.value }
            if (top.isEmpty() || (top.size > 1 && top[0].value == top[1].value)) return null
            return top[0].key
        }

    /**
     * Where someone who hasn't chosen starts: the admin's way, unless at least
     * [StartingWays.HOUSEHOLD_OVERRIDE_PEOPLE] people chose for this language and most of them
     * chose another way; with no admin choice, the way most people chose.
     */
    val starting: WayOfWatching?
        get() {
            val set = way ?: return mostChosen
            val total = people.values.sum()
            val most = mostChosen ?: return set
            val count = people[most] ?: 0
            return if (most != set && total >= StartingWays.HOUSEHOLD_OVERRIDE_PEOPLE && count * 2 > total) most else set
        }
}

@Serializable
data class HouseholdWays(val languages: List<HouseholdWay> = emptyList()) {
    /** The line for [language], else the "every other language" line. */
    fun forLanguage(language: String?): HouseholdWay? {
        val code = Languages.normal(language) ?: return null
        return languages.firstOrNull { Languages.normal(it.language) == code } ?: languages.firstOrNull { it.language == OTHER }
    }

    companion object {
        const val OTHER = "*"
    }
}

/** Where someone starts with a show they haven't chosen a way for. */
object StartingWays {
    /** Own past choices count only once this many shows of one original language were watched the same way. */
    const val OWN_SHOWS = 5

    /** The household's choices outweigh the admin's only once this many people chose for the language. */
    const val HOUSEHOLD_OVERRIDE_PEOPLE = 3

    /** The way this person watched at least [OWN_SHOWS] shows of [language] (null: not enough to go on, or a tie). */
    fun own(choices: Collection<LanguageChoice>, language: String?): WayOfWatching? {
        val code = Languages.normal(language) ?: return null
        val counts = choices.filter { it.way != null && Languages.normal(it.originalLanguage) == code }.groupingBy { it.way!! }.eachCount()
        val top = counts.entries.sortedByDescending { it.value }
        if (top.isEmpty() || top[0].value < OWN_SHOWS || (top.size > 1 && top[0].value == top[1].value)) return null
        return top[0].key
    }

    /** Each original language's most chosen way in [choices], for the household's counts (what's sent to the Companion). */
    fun summary(choices: Collection<LanguageChoice>): Map<String, WayOfWatching> =
        choices.filter { it.way != null && Languages.normal(it.originalLanguage) != null }
            .groupBy { Languages.normal(it.originalLanguage)!! }
            .mapNotNull { (language, list) ->
                val top = list.groupingBy { it.way!! }.eachCount().entries.sortedByDescending { it.value }
                if (top.size > 1 && top[0].value == top[1].value) null else language to top[0].key
            }.toMap()

    /** The starting way and where it came from: own history first, then the household. */
    fun starting(choices: Collection<LanguageChoice>, household: HouseholdWays?, language: String?): Pair<WayOfWatching, TrackStep>? =
        own(choices, language)?.let { it to TrackStep.OWN_HISTORY }
            ?: household?.forLanguage(language)?.starting?.let { it to TrackStep.HOUSEHOLD }
}

/** Which step of the order of choice decided a track, as the log says it. */
enum class TrackStep(val words: String) {
    PICKED("the track picked for this show"),
    WAY("the way of watching chosen for this show"),
    OWN_HISTORY("the way this person watches their other shows in this language"),
    HOUSEHOLD("the household starting point for this language"),
    FLAGS("the file's own tags"),
    SERVER("the server's language settings"),
}

/** What a title starts with and why, step by step, for the log. -1 subtitles: off. */
data class TrackDecision(
    val audioIndex: Int?,
    val subtitleIndex: Int,
    val audioStep: TrackStep,
    val subtitleStep: TrackStep,
    /** The way of watching applied (the show's, or the starting one), if any. */
    val way: WayOfWatching? = null,
    /** Tags passed over because the track's contents contradict them, and other notes. */
    val notes: List<String> = emptyList(),
    /** Audio moved to (or away from) a described track by the audio-description setting. */
    val describedMove: Boolean = false,
) {
    /** One line for the log: what started and which step chose it. */
    fun describe(source: MediaSource, kinds: Map<Int, KnownSubtitle> = emptyMap()): String {
        fun sub(): String = if (subtitleIndex < 0) "off" else "#$subtitleIndex ${source.trackName(subtitleIndex)}" +
            (kinds[subtitleIndex]?.let { " [${it.kind.words}${if (it.fromContents) ", read from its contents" else ", from its name"}]" } ?: "")
        return buildString {
            append("Tracks: audio ")
            append(audioIndex?.let { "#$it ${source.trackName(it)}" } ?: "none")
            append(" by ").append(audioStep.words)
            if (describedMove) append(" (moved by the audio-description setting)")
            append("; subtitles ").append(sub()).append(" by ").append(subtitleStep.words)
            way?.let { append("; way of watching: ").append(it.label) }
            if (notes.isNotEmpty()) append("; ").append(notes.joinToString("; "))
        }
    }
}

/** Everything the order of choice reads for one title. */
data class TrackInputs(
    val source: MediaSource,
    /** What this person picked for the show (or film). */
    val choice: LanguageChoice? = null,
    /** The Companion's readings of the file's subtitles (null: none, so kinds come from names and tags). */
    val facts: TrackFacts? = null,
    /** The show's (or film's) original language, from Jellyfin's details. */
    val originalLanguage: String? = null,
    /** Where to start when nothing was chosen for the show ([StartingWays.starting]). */
    val starting: Pair<WayOfWatching, TrackStep>? = null,
    val describedAudio: Boolean = false,
    val languages: AccountLanguages = AccountLanguages(),
)

/**
 * The order of choice for each title: (1) what this person picked for the show or film (its way
 * of watching, applied by kind of track; else their picks by language), or, with nothing picked,
 * their starting way; (2) the file's own default and forced tags, only where the track's contents
 * agree with them; (3) the server's choice from the account's language settings. Whatever doesn't
 * fit falls to the next step, silently. The audio-description setting then moves the sound to (or
 * away from) a described track in the same language, unless a track was picked for the show.
 */
object TrackChooser {
    fun choose(input: TrackInputs): TrackDecision {
        val source = input.source
        val kinds = TrackKinds.subtitles(source, input.facts, input.originalLanguage)
        val notes = mutableListOf<String>()
        val choice = input.choice?.takeIf { it.version >= TrackMemory.VERSION }
        val offered = WayOfWatching.offered(source, input.originalLanguage, input.languages)

        var audio: Int? = null
        var audioStep: TrackStep? = null
        var subtitle: Int? = null
        var subtitleStep: TrackStep? = null
        var way: WayOfWatching? = null

        // 1. The show's own way of watching, or the person's picks by language, or the starting way.
        val showWay = choice?.way?.takeIf { it in offered }
        if (showWay != null) {
            way = showWay
            val (a, s) = applyWay(showWay, input, kinds)
            a?.let { audio = it; audioStep = TrackStep.WAY }
            s?.let { subtitle = it; subtitleStep = TrackStep.WAY }
        }
        // Picks by language only where no way of watching applies (a show without a choice of sound,
        // or one whose original language isn't known): with a way, what doesn't fit falls through.
        if (choice != null && showWay == null) {
            val (a, s) = TrackMemory.pick(source.streams, choice)
            if (audio == null && a != null) { audio = a; audioStep = TrackStep.PICKED }
            // A picked "signs" track that holds every line isn't used as signs.
            if (subtitle == null && s != null && !(choice.subtitleForced && kinds[s]?.let { it.fromContents && it.kind.dialogue } == true)) {
                subtitle = s; subtitleStep = TrackStep.PICKED
            }
        }
        if (showWay == null && input.starting != null && input.starting.first in offered) {
            val (startWay, step) = input.starting
            val (a, s) = applyWay(startWay, input, kinds)
            if (audio == null && a != null) { audio = a; audioStep = step; way = startWay }
            if (subtitle == null && s != null) { subtitle = s; subtitleStep = step; way = startWay }
        }

        // 2. The file's own tags, where its tracks' contents agree.
        if (audio == null) {
            trustedDefaultAudio(source, notes)?.let { audio = it; audioStep = TrackStep.FLAGS }
        }
        val audioLanguage = source.streams.firstOrNull { it.kind == StreamKind.AUDIO && it.index == (audio ?: serverAudio(source)) }?.language
        if (subtitle == null) {
            trustedSubtitle(source, kinds, audioLanguage, input.originalLanguage, notes)?.let { subtitle = it; subtitleStep = TrackStep.FLAGS }
        }

        // 3. The server's choice from the account's language settings.
        if (audio == null) { audio = serverAudio(source); audioStep = TrackStep.SERVER }
        if (subtitle == null) {
            subtitle = serverSubtitle(source, kinds, audioLanguage, notes)
            subtitleStep = TrackStep.SERVER
        }

        // Audio description: the same language, a described track or not, unless a track was picked for the show.
        var moved = false
        val pickedTrack = audioStep == TrackStep.PICKED || (audioStep == TrackStep.WAY && choice?.audioTitle != null)
        if (!pickedTrack) {
            val describedTo = AudioDescription.apply(source, audio, input.describedAudio)
            if (describedTo != audio) { audio = describedTo; moved = true }
        }
        return TrackDecision(audio, subtitle ?: -1, audioStep ?: TrackStep.SERVER, subtitleStep ?: TrackStep.SERVER, way, notes, moved)
    }

    /**
     * The tracks [way] picks in this file (null for a part with nothing that fits): the original or
     * the dub by language, then full subtitles in the person's language, a signs and songs (or
     * foreign lines) track in the dub's language, or none. Earlier picks for the show (a track's
     * title, the subtitle language) steer the choice among tracks of the same kind.
     */
    fun applyWay(way: WayOfWatching, input: TrackInputs, kinds: Map<Int, KnownSubtitle> = TrackKinds.subtitles(input.source, input.facts, input.originalLanguage)): Pair<Int?, Int?> {
        val source = input.source
        val choice = input.choice
        val main = TrackKinds.mainAudio(source)
        val originals = main.filter { TrackKinds.isOriginal(it, input.originalLanguage) }
        val dubs = main.filter { !TrackKinds.isOriginal(it, input.originalLanguage) && Languages.normal(it.language) != null }
        val own = input.languages.own
        val audio: MediaStream? = if (way.original) best(originals, choice?.audioTitle) else {
            val dubLanguage = listOfNotNull(choice?.audioLanguage, own).firstOrNull { l -> dubs.any { Languages.same(it.language, l) } }
            val pool = if (dubLanguage != null) dubs.filter { Languages.same(it.language, dubLanguage) } else dubs
            best(pool, choice?.audioTitle)
        }
        val subtitleKinds = kinds.values.toList()
        val subtitle: Int? = when (way) {
            WayOfWatching.ORIGINAL_SUBTITLES -> {
                val language = listOfNotNull(choice?.subtitleLanguage, input.languages.subtitle, own).firstOrNull { l ->
                    subtitleKinds.any { it.kind.dialogue && Languages.same(it.stream.language, l) }
                }
                val pool = subtitleKinds.filter { it.kind.dialogue && (language == null || Languages.same(it.stream.language, language)) }
                    // Without a language to go by, only a file with one dialogue language decides.
                    .takeIf { language != null || it.mapNotNull { k -> Languages.normal(k.stream.language) }.distinct().size <= 1 }.orEmpty()
                // Hearing-impaired only when that's what was picked before; full subtitles first otherwise.
                val wantHi = choice?.subtitleTitle?.let { t -> pool.any { it.kind == SubtitleContent.HEARING_IMPAIRED && it.stream.title.equals(t, true) } } == true
                val ordered = pool.sortedBy { if ((it.kind == SubtitleContent.HEARING_IMPAIRED) == wantHi) 0 else 1 }
                bestSubtitle(ordered, choice?.subtitleTitle)?.index
            }
            WayOfWatching.DUB_SIGNS -> audio?.let { a ->
                // A "signs" track that holds every line counts as no signs track at all.
                bestSubtitle(subtitleKinds.filter { it.kind.partial && sameOrUnknown(it.stream.language, a.language) }, choice?.subtitleTitle)?.index
            }
            WayOfWatching.DUB, WayOfWatching.ORIGINAL_ONLY -> audio?.let { a ->
                // Lines in another language within the film (forced foreign lines) are still shown.
                subtitleKinds.firstOrNull { it.kind == SubtitleContent.FOREIGN_LINES && it.stream.language != null && Languages.same(it.stream.language, a.language) }?.stream?.index ?: -1
            }
        }
        return audio?.index to subtitle
    }

    private fun sameOrUnknown(a: String?, b: String?) = a == null || b == null || Languages.normal(a) == null || Languages.same(a, b)

    /** The track titled like the one picked before, else the one the file marks default, else the most channels. */
    private fun best(pool: List<MediaStream>, title: String?): MediaStream? {
        if (pool.isEmpty()) return null
        title?.let { t -> pool.firstOrNull { it.title.equals(t, ignoreCase = true) }?.let { return it } }
        return pool.firstOrNull { it.isDefault } ?: pool.maxByOrNull { it.channels ?: 0 }
    }

    private fun bestSubtitle(pool: List<KnownSubtitle>, title: String?): MediaStream? {
        if (pool.isEmpty()) return null
        title?.let { t -> pool.firstOrNull { it.stream.title.equals(t, ignoreCase = true) }?.let { return it.stream } }
        return pool.first().stream
    }

    /** The audio the file marks default, when exactly one main track is. */
    private fun trustedDefaultAudio(source: MediaSource, notes: MutableList<String>): Int? {
        val defaults = source.streams.filter { it.kind == StreamKind.AUDIO && it.isDefault }
        if (defaults.size > 1) notes += "${defaults.size} audio tracks tagged default: tags ignored"
        return defaults.singleOrNull()?.index
    }

    /**
     * The subtitle the file's tags start, where its contents agree: a forced track only if partial
     * and in the sound's language (a "forced" full track is ignored), a partial track that holds
     * foreign lines in the sound's language even untagged, and a default track only if it isn't
     * empty, and, for a partial one, only with sound in its own language.
     */
    private fun trustedSubtitle(source: MediaSource, kinds: Map<Int, KnownSubtitle>, audioLanguage: String?, originalLanguage: String?, notes: MutableList<String>): Int? {
        val subs = source.streams.filter { it.kind == StreamKind.SUBTITLE }
        for (s in subs.filter { it.isForced }) {
            val k = kinds[s.index] ?: continue
            when {
                k.fromContents && k.kind.dialogue && TrackKinds.onlyOtherAudio(source, s) -> {
                    notes += "forced tag on #${s.index} kept (full track, no audio in its language)"
                    return s.index
                }
                k.fromContents && (k.kind.dialogue || k.kind == SubtitleContent.EMPTY) -> notes += "forced tag on #${s.index} ignored (${k.kind.words.lowercase()} track)"
                sameOrUnknown(s.language, audioLanguage) -> return s.index
            }
        }
        kinds.values.firstOrNull { it.fromContents && it.kind == SubtitleContent.FOREIGN_LINES && !it.stream.isForced && it.stream.language != null && Languages.same(it.stream.language, audioLanguage) }?.let {
            notes += "#${it.stream.index} holds foreign lines but isn't tagged forced: shown as forced"
            return it.stream.index
        }
        for (s in subs.filter { it.isDefault && !it.isForced }) {
            val k = kinds[s.index] ?: continue
            when {
                k.kind == SubtitleContent.EMPTY -> notes += "default tag on #${s.index} ignored (empty track)"
                k.kind.partial && !sameOrUnknown(s.language, audioLanguage) -> notes += "default tag on #${s.index} ignored (${k.kind.words.lowercase()} with sound in another language)"
                else -> return s.index
            }
        }
        return null
    }

    /** The audio the server picked from the account's settings (or, when it didn't say, the file's default or first). */
    fun serverAudio(source: MediaSource): Int? {
        val audio = source.streams.filter { it.kind == StreamKind.AUDIO }
        return source.defaultAudioIndex?.takeIf { i -> audio.any { it.index == i } }
            ?: (audio.firstOrNull { it.isDefault } ?: audio.firstOrNull())?.index
    }

    /** The subtitles the server picked from the account's settings, unless it picked a "forced" track that holds every line. */
    private fun serverSubtitle(source: MediaSource, kinds: Map<Int, KnownSubtitle>, audioLanguage: String?, notes: MutableList<String>): Int {
        if (!source.defaultsKnown) return -1
        val pick = source.defaultSubtitleIndex ?: return -1
        if (pick < 0 || source.streams.none { it.kind == StreamKind.SUBTITLE && it.index == pick }) return -1
        val k = kinds[pick]
        if (k != null && k.fromContents && k.stream.isForced && k.kind.dialogue && !TrackKinds.onlyOtherAudio(source, k.stream)) {
            notes += "the server's pick #$pick is tagged forced but holds every line: not shown"
            return -1
        }
        return pick
    }

    /**
     * The tracks the household's recommended way picks in this file (the admin's choice for the
     * title's original language), for the "Recommended" label in track lists; nothing when no
     * admin choice applies or the show offers no choice.
     */
    fun recommended(input: TrackInputs, household: HouseholdWays?): Recommended {
        val way = household?.forLanguage(input.originalLanguage)?.way ?: return Recommended()
        if (way !in WayOfWatching.offered(input.source, input.originalLanguage, input.languages)) return Recommended()
        // The admin's way for anyone: earlier picks of this person don't steer it.
        val (a, s) = applyWay(way, input.copy(choice = null))
        return Recommended(way, a, s)
    }
}

/** What the household's recommended way picks: the way, and its audio and subtitle (-1: off) in this file. */
data class Recommended(val way: WayOfWatching? = null, val audioIndex: Int? = null, val subtitleIndex: Int? = null)


/**
 * Where players get a title's tracks and hand back a pick (the app's `AppContainer.decideTracks`
 * and `rememberPick`), so every player chooses by the same order of choice and every pick updates
 * the show's way of watching the same way.
 */
interface TrackDecider {
    /** The tracks [item] starts with from [source] ([facts] and [originalLanguage]: what a download kept). */
    suspend fun decide(item: dev.nitrate.core.model.MediaItem, source: MediaSource, facts: TrackFacts? = null, originalLanguage: String? = null): TrackSetup

    /** The person picked stream [index] of [kind] while [audioIndex] and [subtitleIndex] are the current tracks (after the pick). */
    suspend fun picked(item: dev.nitrate.core.model.MediaItem, setup: TrackSetup, kind: StreamKind, index: Int, audioIndex: Int?, subtitleIndex: Int)

    /** The subtitle look picked in the player for [item]'s show, or null to follow the device's ([SubtitleStyle.look]). */
    suspend fun subtitleLook(item: dev.nitrate.core.model.MediaItem): SubtitleLook? = null

    /** Remembers [look] for [item]'s show (null: back to the device's). */
    suspend fun setSubtitleLook(item: dev.nitrate.core.model.MediaItem, look: SubtitleLook?) {}

    /** [item]'s show's own look for smart subtitles: its artwork's accent and its genres. */
    suspend fun showLook(item: dev.nitrate.core.model.MediaItem): ShowLook = ShowLook.of(item.genres, null)

    /** The colour picked for [item]'s show (ARGB), or null for the household's or the artwork's. */
    suspend fun subtitleAccent(item: dev.nitrate.core.model.MediaItem): Long? = null

    /** Remembers [argb] as [item]'s show's colour (null: back to the household's or the artwork's). */
    suspend fun setSubtitleAccent(item: dev.nitrate.core.model.MediaItem, argb: Long?) {}

    /** Whether [item]'s show's look comes from the household (nothing picked by this person). */
    suspend fun lookFromHousehold(item: dev.nitrate.core.model.MediaItem): Boolean = false
}


/** The admin's "Starting ways of watching" page (Settings → Tools), the same words on TV and phone. */
object HouseholdLines {
    /** The Companion feature that serves track readings and household ways. */
    const val FEATURE = "tracks"

    /** Languages always listed, so an admin can set one before anyone has watched it. */
    private val ALWAYS = listOf("jpn", "kor")

    /** One original language's line: its name, what's set or followed, and how many people watch which way. */
    data class Line(val language: String, val name: String, val summary: String, val way: WayOfWatching?)

    fun lines(ways: HouseholdWays?): List<Line> {
        val known = ways?.languages.orEmpty()
        val codes = (ALWAYS + known.map { it.language }.filter { it != HouseholdWays.OTHER }.mapNotNull { Languages.normal(it) }).distinct() + HouseholdWays.OTHER
        return codes.map { code ->
            val line = known.firstOrNull { (if (it.language == HouseholdWays.OTHER) it.language else Languages.normal(it.language)) == code } ?: HouseholdWay(code)
            Line(code, if (code == HouseholdWays.OTHER) "Other languages" else languageName(code), summary(line), line.way)
        }
    }

    fun summary(line: HouseholdWay): String {
        val total = line.people.values.sum()
        val set = line.way
        return if (set != null) {
            set.label + if (total > 0) " · chosen by ${line.people[set] ?: 0} of $total ${if (total == 1) "person" else "people"} in the household" else ""
        } else {
            "Follows the household" + (line.starting?.let { " (currently ${it.label})" } ?: "") + if (total > 0) " · ${if (total == 1) "1 person" else "$total people"}" else ""
        }
    }

}
