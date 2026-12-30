package dev.raven.core.playback

import dev.raven.core.words.Words
import dev.raven.core.words.words

import dev.raven.core.model.MediaSource
import dev.raven.core.model.MediaStream
import dev.raven.core.model.StreamKind
import kotlinx.serialization.Serializable

/*
 * Ways of watching: which sound and subtitles a show starts with, by the kind of each track (read
 * from what it holds, not its label), per show and per person, whatever each file's track order or
 * tags. The order of choice is [TrackChooser.choose]; the Companion reads the subtitles' contents
 * nightly ([TrackFacts]); [TrackKinds] turns those readings into kinds.
 */

/** What the Companion read from one subtitle track of a file (`GET /Raven/Tracks/{itemId}`). */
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
    /** The subtitle tracks Raven made (Make a track, Save as a track), named even before the Companion reads them. */
    val made: List<MadeTrack> = emptyList(),
) {
    fun of(index: Int): SubtitleFacts? = subtitles.firstOrNull { it.index == index }

    fun madeOf(index: Int): MadeTrack? = made.firstOrNull { it.index == index }
}

/** A subtitle track Raven made: its stream index, [kind] ("signs", "foreign" or "styled"), and the change that made it ([fixId]: undoing it removes the track; null when known only by its file's name). */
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
enum class SubtitleContent(val words: Words) {
    FULL(words("subcontent_full")),
    SIGNS(words("subcontent_signs")),
    /** A few lines in a film otherwise in the track's own language (the Elvish in an English film). */
    FOREIGN_LINES(words("subcontent_foreign")),
    HEARING_IMPAIRED(words("subcontent_hi")),
    COMMENTARY(words("subcontent_commentary")),
    /** No lines, or nearly none in a track not meant to be short: nothing to show. */
    EMPTY(words("subcontent_empty")),
    ;

    /** A track meant to be shown with sound in its own language (it translates only what isn't). */
    val partial: Boolean get() = this == SIGNS || this == FOREIGN_LINES

    /** A track carrying the dialogue. */
    val dialogue: Boolean get() = this == FULL || this == HEARING_IMPAIRED
}

/**
 * A subtitle track's kind, whether it was read from its contents or only guessed from its name and
 * tags, and whether Raven [made] it (its kind is then what it was made to hold until it's read:
 * once read, what it holds wins, so a made track that is really a copy shows as one).
 */
data class KnownSubtitle(
    val stream: MediaStream,
    val kind: SubtitleContent,
    val fromContents: Boolean,
    val made: Boolean = false,
    val madeFix: String? = null,
    /** A partial track's kind (signs and songs, or foreign lines) is known, not guessed: Raven made it as that kind. */
    val partialKnown: Boolean = false,
)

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

/** Jellyfin's subtitle mode (profile → Subtitles); stored by Jellyfin's own names. */
@Serializable
enum class SubtitleMode {
    /** Follow the file's default and forced tags. */
    DEFAULT,

    /** Subtitles when the audio isn't in the person's language. */
    SMART,

    /** Only forced subtitles. */
    ONLY_FORCED,

    /** Always subtitles in the person's language. */
    ALWAYS,

    /** No subtitles. */
    NONE,
    ;

    companion object {
        /** Jellyfin's name ("OnlyForced") as a mode; DEFAULT for anything else. */
        fun of(name: String?): SubtitleMode = when (name?.lowercase()) {
            "smart" -> SMART
            "onlyforced" -> ONLY_FORCED
            "always" -> ALWAYS
            "none" -> NONE
            else -> DEFAULT
        }
    }
}

/**
 * The account's playback settings on the server (Jellyfin's profile → Playback and Subtitles):
 * preferred [audio] and [subtitle] languages, the [subtitleMode], and whether the file's default
 * audio plays whatever its language ([playDefaultAudio], Jellyfin's default) or the preferred
 * language comes first.
 */
@Serializable
data class AccountLanguages(
    val audio: String? = null,
    val subtitle: String? = null,
    val subtitleMode: SubtitleMode = SubtitleMode.DEFAULT,
    val playDefaultAudio: Boolean = true,
) {
    /** The language this person reads and listens in: their audio language, else their subtitle language. */
    val own: String? get() = Languages.normal(audio) ?: Languages.normal(subtitle)

    /** They speak [language] (their audio language is it), so its original sound needs no subtitles. */
    fun speaks(language: String?): Boolean = Languages.same(audio, language)
}

object TrackKinds {
    /** The Companion feature that serves track readings (`GET /Raven/Tracks/{id}`). */
    const val FEATURE = "tracks"

    /**
     * Fewer lines than this is an empty track (a default flag on one is ignored), unless it's tagged
     * or named as a forced or signs track: an episode can need only a line or two translated, so
     * those are empty only with no lines at all.
     */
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
                // Read: what it holds wins (a made copy of a full track shows as full); a partial one keeps the kind it was made as.
                known.fromContents -> known.copy(
                    kind = made.content?.takeIf { known.kind.partial && it.partial } ?: known.kind,
                    made = true, madeFix = made.fixId, partialKnown = known.kind.partial && made.content?.partial == true,
                )
                else -> KnownSubtitle(s, made.content ?: known.kind, fromContents = false, made = true, madeFix = made.fixId, partialKnown = made.content?.partial == true)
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
        if (facts.lines < EMPTY_LINES) {
            val meantShort = stream.isForced || SIGNS_WORDS.containsMatchIn(title) || FOREIGN_WORDS.containsMatchIn(title)
            return KnownSubtitle(stream, if (facts.lines > 0 && meantShort) partialKind(stream, originalLanguage) else SubtitleContent.EMPTY, true)
        }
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

    /**
     * The original language when Jellyfin doesn't know it: the language of the main audio the file
     * marks default, when there is audio in more than one language (encoders mark the original so);
     * null otherwise.
     */
    fun originalFromDefault(source: MediaSource): String? {
        val main = mainAudio(source)
        if (main.mapNotNull { Languages.normal(it.language) }.distinct().size < 2) return null
        return main.singleOrNull { it.isDefault }?.language?.let { Languages.normal(it) }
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
 * How a person watches a show: original audio with full subtitles, the dub (with any forced, that is
 * short, track in its language: signs, songs or lines in another language, which Raven can't tell
 * apart), or the original with no subtitles (offered only to those who speak it). Stored by name in
 * track memory (display settings, synced, per display profile): never rename.
 */
enum class WayOfWatching {
    ORIGINAL_SUBTITLES,

    /** No longer offered: read as [DUB], which now shows the dub's forced track (choices made before still work). */
    DUB_SIGNS,
    DUB,
    ORIGINAL_ONLY,
    ;

    val original: Boolean get() = this == ORIGINAL_SUBTITLES || this == ORIGINAL_ONLY


    companion object {
        /**
         * The ways a show offers this person: none when its sound has no choice of language or
         * its original language isn't known; the original with no subtitles only when they speak it.
         */
        fun offered(source: MediaSource, originalLanguage: String?, languages: AccountLanguages): List<WayOfWatching> {
            if (Languages.normal(originalLanguage) == null || !TrackKinds.hasSoundChoice(source)) return emptyList()
            val main = TrackKinds.mainAudio(source)
            if (main.none { TrackKinds.isOriginal(it, originalLanguage) } || main.all { TrackKinds.isOriginal(it, originalLanguage) }) return emptyList()
            return listOfNotNull(ORIGINAL_SUBTITLES, DUB, ORIGINAL_ONLY.takeIf { languages.speaks(originalLanguage) })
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
                subtitle.kind.partial && sameLanguage -> DUB
                else -> null
            }
        }
    }
}

/** Which step of the order of choice decided a track, as the log says it. */
enum class TrackStep(val words: String) {
    PICKED("the track picked for this show"),
    WAY("the way of watching chosen for this show"),
    SETTINGS("this person's Jellyfin playback settings"),
    FLAGS("the file's own tags"),
    SERVER("the server's choice"),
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
        // The log names tracks as the file does (language code, title), not in the apps' words.
        fun named(i: Int): String = source.streams.firstOrNull { it.index == i }
            ?.let { s -> listOfNotNull(s.language, s.title?.let { "\"$it\"" }, "forced".takeIf { s.isForced }).joinToString(" ").ifEmpty { "untagged" } } ?: "missing"
        fun sub(): String = if (subtitleIndex < 0) "off" else "#$subtitleIndex ${named(subtitleIndex)}" +
            (kinds[subtitleIndex]?.let { " [${it.kind.name}${if (it.fromContents) ", read from its contents" else ", from its name"}]" } ?: "")
        return buildString {
            append("Tracks: audio ")
            append(audioIndex?.let { "#$it ${named(it)}" } ?: "none")
            append(" by ").append(audioStep.words)
            if (describedMove) append(" (moved by the audio-description setting)")
            append("; subtitles ").append(sub()).append(" by ").append(subtitleStep.words)
            way?.let { append("; way of watching: ").append(it.name) }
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
        // A dub with signs and songs, chosen before the two dubbed ways became one, is the dub.
        val showWay = choice?.way?.let { if (it == WayOfWatching.DUB_SIGNS) WayOfWatching.DUB else it }?.takeIf { it in offered }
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
            // Subtitles turned off are settled below, once the audio is known.
            if (subtitle == null && s != null && !choice.subtitlesOff && !(choice.subtitleForced && kinds[s]?.let { it.fromContents && it.kind.dialogue } == true)) {
                subtitle = s; subtitleStep = TrackStep.PICKED
            }
        }
        // 2. This person's Jellyfin playback settings, read with what each track holds.
        val settings = input.languages
        if (audio == null && !settings.playDefaultAudio) {
            Languages.normal(settings.audio)?.let { preferred ->
                best(TrackKinds.mainAudio(source).filter { Languages.same(it.language, preferred) }, null)?.let { audio = it.index; audioStep = TrackStep.SETTINGS }
            }
        }
        // 3. The file's own default audio (when exactly one main track is), else the server's.
        if (audio == null) {
            trustedDefaultAudio(source, notes)?.let { audio = it; audioStep = TrackStep.FLAGS }
        }
        if (audio == null) { audio = serverAudio(source); audioStep = TrackStep.SERVER }
        val audioLanguage = source.streams.firstOrNull { it.kind == StreamKind.AUDIO && it.index == audio }?.language
        // Subtitles turned off for the show: none with the dialogue, but an episode's forced track still
        // shows (it translates only what the audio doesn't say), unless those were turned off too.
        if (subtitle == null && choice?.subtitlesOff == true) {
            subtitle = if (noForced(choice, settings)) -1 else partial(kinds, audioLanguage) ?: -1
            subtitleStep = TrackStep.PICKED
        }
        if (subtitle == null) {
            byMode(source, kinds, settings, audioLanguage)?.let { subtitle = it; subtitleStep = TrackStep.SETTINGS }
        }
        // The file's own subtitle tags (the Default mode), where its tracks' contents agree; else none.
        if (subtitle == null) {
            trustedSubtitle(source, kinds, audioLanguage, input.originalLanguage, notes)?.let { subtitle = it; subtitleStep = TrackStep.FLAGS }
        }

        // Audio description: the same language, a described track or not, unless a track was picked for the show.
        var moved = false
        val pickedTrack = audioStep == TrackStep.PICKED || (audioStep == TrackStep.WAY && choice?.audioTitle != null)
        if (!pickedTrack) {
            val describedTo = AudioDescription.apply(source, audio, input.describedAudio)
            if (describedTo != audio) { audio = describedTo; moved = true }
        }
        return TrackDecision(audio, subtitle ?: -1, audioStep ?: TrackStep.SERVER, subtitleStep ?: TrackStep.FLAGS, way, notes, moved)
    }

    /**
     * The subtitles this person's subtitle mode starts, by what each track holds (Jellyfin itself
     * goes by tags and names): -1 for none, null to leave it to the file's tags (the Default mode,
     * or nothing that fits). Smart: full subtitles in their language when the audio isn't in it,
     * else a forced (partial) track matching the audio; Only forced: a partial track matching the
     * audio, or a full one tagged forced when no audio is in its language; Always: full subtitles
     * in their language; None: off.
     */
    private fun byMode(source: MediaSource, kinds: Map<Int, KnownSubtitle>, settings: AccountLanguages, audioLanguage: String?): Int? {
        val language = Languages.normal(settings.subtitle) ?: settings.own
        fun full(): Int? = kinds.values.filter { it.kind.dialogue && (language == null || Languages.same(it.stream.language, language)) }
            .sortedBy { if (it.kind == SubtitleContent.HEARING_IMPAIRED) 1 else 0 }.firstOrNull()?.stream?.index
        fun partial(): Int? = partial(kinds, audioLanguage)
        fun forcedFull(): Int? = kinds.values.firstOrNull { it.kind.dialogue && it.stream.isForced && TrackKinds.onlyOtherAudio(source, it.stream) }?.stream?.index
        return when (settings.subtitleMode) {
            SubtitleMode.DEFAULT -> null
            SubtitleMode.NONE -> -1
            SubtitleMode.ALWAYS -> full()
            SubtitleMode.ONLY_FORCED -> partial() ?: forcedFull() ?: -1
            SubtitleMode.SMART ->
                if (language != null && audioLanguage != null && !Languages.same(audioLanguage, language)) full() ?: partial() ?: -1
                else partial() ?: -1
        }
    }

    /** The forced (short) track for sound in [audioLanguage], one tagged forced first. */
    private fun partial(kinds: Map<Int, KnownSubtitle>, audioLanguage: String?): Int? =
        kinds.values.filter { it.kind.partial && sameOrUnknown(it.stream.language, audioLanguage) }
            .sortedBy { if (it.stream.isForced) 0 else 1 }.firstOrNull()?.stream?.index

    /** Off means no forced track either: one was itself turned off, or the account's subtitle mode is None. */
    private fun noForced(choice: LanguageChoice, settings: AccountLanguages): Boolean =
        choice.subtitlesOff && (choice.forcedOff || settings.subtitleMode == SubtitleMode.NONE)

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
            // The dub, or the original for those who speak it: a forced (short) track in the audio's
            // language, whatever it holds (signs, songs or foreign lines), unless those were turned off.
            WayOfWatching.DUB_SIGNS, WayOfWatching.DUB, WayOfWatching.ORIGINAL_ONLY -> audio?.let { a ->
                if (choice != null && noForced(choice, input.languages)) -1
                else bestSubtitle(subtitleKinds.filter { it.kind.partial && sameOrUnknown(it.stream.language, a.language) }.sortedBy { if (it.stream.isForced) 0 else 1 }, choice?.subtitleTitle)?.index ?: -1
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
                k.fromContents && (k.kind.dialogue || k.kind == SubtitleContent.EMPTY) -> notes += "forced tag on #${s.index} ignored (${k.kind.name.lowercase()} track)"
                sameOrUnknown(s.language, audioLanguage) -> return s.index
            }
        }
        kinds.values.firstOrNull { it.fromContents && it.kind.partial && !it.stream.isForced && it.stream.language != null && Languages.same(it.stream.language, audioLanguage) }?.let {
            notes += "#${it.stream.index} is a short track in the audio's language but isn't tagged forced: shown as forced"
            return it.stream.index
        }
        for (s in subs.filter { it.isDefault && !it.isForced }) {
            val k = kinds[s.index] ?: continue
            when {
                k.kind == SubtitleContent.EMPTY -> notes += "default tag on #${s.index} ignored (empty track)"
                k.kind.partial && !sameOrUnknown(s.language, audioLanguage) -> notes += "default tag on #${s.index} ignored (${k.kind.name.lowercase()} with sound in another language)"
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

}

/**
 * Where players get a title's tracks and hand back a pick (the app's `AppContainer.decideTracks`
 * and `rememberPick`), so every player chooses by the same order of choice and every pick updates
 * the show's way of watching the same way.
 */
interface TrackDecider {
    /** The tracks [item] starts with from [source] ([facts] and [originalLanguage]: what a download kept). */
    suspend fun decide(item: dev.raven.core.model.MediaItem, source: MediaSource, facts: TrackFacts? = null, originalLanguage: String? = null): TrackSetup

    /** [setup] holds the tracks as they were until the pick. The person picked stream [index] of [kind]; [audioIndex] and [subtitleIndex] are the tracks after it. */
    suspend fun picked(item: dev.raven.core.model.MediaItem, setup: TrackSetup, kind: StreamKind, index: Int, audioIndex: Int?, subtitleIndex: Int)

    /** The subtitle look picked in the player for [item]'s show, or null to follow the device's ([SubtitleStyle.look]). */
    suspend fun subtitleLook(item: dev.raven.core.model.MediaItem): SubtitleLook? = null

    /** Remembers [look] for [item]'s show (null: back to the device's). */
    suspend fun setSubtitleLook(item: dev.raven.core.model.MediaItem, look: SubtitleLook?) {}

    /** [item]'s show's own look for smart subtitles: its artwork's accent and its genres. */
    suspend fun showLook(item: dev.raven.core.model.MediaItem): ShowLook = ShowLook.of(item.genres, null)

    /** The colour picked for [item]'s show (ARGB), or null for the household's or the artwork's. */
    suspend fun subtitleAccent(item: dev.raven.core.model.MediaItem): Long? = null

    /** Remembers [argb] as [item]'s show's colour (null: back to the household's or the artwork's). */
    suspend fun setSubtitleAccent(item: dev.raven.core.model.MediaItem, argb: Long?) {}

    /** Whether [item]'s show's look comes from the household (nothing picked by this person). */
    suspend fun lookFromHousehold(item: dev.raven.core.model.MediaItem): Boolean = false
}
