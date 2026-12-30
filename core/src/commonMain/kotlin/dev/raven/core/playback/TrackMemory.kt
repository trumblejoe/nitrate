package dev.raven.core.playback

import dev.raven.core.model.MediaStream
import dev.raven.core.model.StreamKind
import kotlinx.serialization.Serializable

/** The audio and subtitle languages someone picked for a show, reused for its other episodes. */
@Serializable
data class LanguageChoice(
    val audioLanguage: String? = null,
    val subtitleLanguage: String? = null,
    /** Subtitles were turned off: none carrying the dialogue. A forced (short) track still shows, unless [forcedOff]. */
    val subtitlesOff: Boolean = false,
    /** A forced (short) track was itself turned off, so Off means none at all, until one is picked again. */
    val forcedOff: Boolean = false,
    /** They picked a forced (signs and songs) track rather than full subtitles. */
    val subtitleForced: Boolean = false,
    /** The picked tracks' titles ("Commentary", "Signs & Songs"), so the same kind is found again. */
    val audioTitle: String? = null,
    val subtitleTitle: String? = null,
    /** How this person watches the show ([WayOfWatching]), applied to every episode by kind of track. */
    val way: WayOfWatching? = null,
    /** The show's original language when the choice was made, for the starting point of other shows in it. */
    val originalLanguage: String? = null,
    /** The subtitle look picked in the player for this show ([SubtitleLook]); null follows the device's. */
    val subtitleLook: SubtitleLook? = null,
    /** The colour picked for this show's foreign lines and songs (ARGB); null takes the household's, else the artwork's. */
    val subtitleAccent: Long? = null,
    /**
     * 2: only what the user picked is set, the rest is left to the server's settings. Earlier
     * choices (0) also pinned whatever happened to be playing for the other kind, so they're ignored.
     */
    val version: Int = 0,
)

/**
 * Where track choices are kept (per user, synced): per show for episodes, per title for anything
 * else ([TrackSelection.memoryKey]).
 */
interface TrackMemoryStore {
    suspend fun get(seriesId: String): LanguageChoice?
    suspend fun set(seriesId: String, choice: LanguageChoice)

    /** Every show's and title's choice. */
    suspend fun all(): Map<String, LanguageChoice> = emptyMap()
}

object TrackMemory {
    const val VERSION = 2

    /**
     * What to remember after the user picks stream [index] of [kind] (-1 turns subtitles off).
     * Only that kind changes: the other stays as the user last picked it, or the server's to decide.
     * [shortBefore]: the subtitles showing until now were a forced (short) track, so turning them off
     * turns those off too; [shortNow]: the picked track is one, so they are wanted again.
     */
    fun remember(
        kind: StreamKind, streams: List<MediaStream>, index: Int, previous: LanguageChoice?,
        shortBefore: Boolean = false, shortNow: Boolean = false,
    ): LanguageChoice {
        val base = previous?.takeIf { it.version >= VERSION } ?: LanguageChoice(version = VERSION)
        val stream = streams.firstOrNull { it.kind == kind && it.index == index }
        return when (kind) {
            StreamKind.AUDIO -> base.copy(audioLanguage = stream?.language ?: base.audioLanguage, audioTitle = stream?.title)
            StreamKind.SUBTITLE ->
                if (index == -1) base.copy(subtitleLanguage = null, subtitlesOff = true, forcedOff = base.forcedOff || shortBefore, subtitleForced = false, subtitleTitle = null)
                else base.copy(subtitleLanguage = stream?.language, subtitlesOff = false, forcedOff = base.forcedOff && !shortNow, subtitleForced = stream?.isForced == true, subtitleTitle = stream?.title)
            else -> base
        }
    }

    /**
     * [choice] with the way of watching the picks now say ([WayOfWatching.fromPicks]), or as it was
     * when they don't say (a switch between two tracks of the same kind keeps the way and only the
     * preferred track changes).
     */
    /** The subtitle look for a title: the show's own when one was picked, else the device's ([SubtitleStyle.look]). */
    fun lookFor(choice: LanguageChoice?, style: SubtitleStyle): SubtitleLook = choice?.subtitleLook ?: style.look

    fun withWay(choice: LanguageChoice, way: WayOfWatching?, originalLanguage: String?): LanguageChoice =
        choice.copy(way = way ?: choice.way, originalLanguage = Languages.normal(originalLanguage) ?: choice.originalLanguage)

    /**
     * The audio and subtitle stream indices matching [choice] in an episode's [streams]:
     * null leaves the server's default, -1 turns subtitles off.
     */
    fun pick(streams: List<MediaStream>, choice: LanguageChoice): Pair<Int?, Int?> {
        if (choice.version < VERSION) return null to null
        fun candidates(kind: StreamKind, language: String?, title: String?) = streams.filter { it.kind == kind }.let { all ->
            when {
                language != null -> all.filter { it.language.equals(language, ignoreCase = true) }
                title != null -> all
                else -> emptyList()
            }
        }
        val audio = candidates(StreamKind.AUDIO, choice.audioLanguage, choice.audioTitle).let { matches ->
            sameTitle(matches, choice.audioTitle) ?: matches.firstOrNull { it.isDefault } ?: matches.maxByOrNull { it.channels ?: 0 }
        }?.index
        val subtitle = when {
            choice.subtitlesOff -> -1
            choice.subtitleLanguage == null && choice.subtitleTitle == null -> null
            else -> candidates(StreamKind.SUBTITLE, choice.subtitleLanguage, choice.subtitleTitle).let { matches ->
                sameTitle(matches, choice.subtitleTitle) ?: matches.firstOrNull { it.isForced == choice.subtitleForced } ?: matches.firstOrNull()
            }?.index
        }
        return audio to subtitle
    }

    /**
     * The stream whose title is [title], or shares its telling words ("Commentary", "Signs"), or
     * null when none does (or there's no title to match).
     */
    private fun sameTitle(streams: List<MediaStream>, title: String?): MediaStream? {
        title ?: return null
        streams.firstOrNull { it.title.equals(title, ignoreCase = true) }?.let { return it }
        val words = words(title)
        if (words.isEmpty()) return null
        return streams.map { it to (words intersect words(it.title.orEmpty())).size }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
    }

    private fun words(text: String) = text.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }.toSet()
}

/** Which audio and subtitles a title starts with, wherever it's played or downloaded from. */
object TrackSelection {
    /** Where choices are remembered: the show for an episode (so the next one follows), else the title. */
    fun memoryKey(item: dev.raven.core.model.MediaItem): String = item.seriesId ?: item.id

    /**
     * What starts, by the order of choice ([TrackChooser.choose]): what the user picked for this
     * show or title (its way of watching), the starting way, the file's tags where its tracks agree,
     * then the server's picks. -1 is subtitles off.
     */
    fun initial(source: dev.raven.core.model.MediaSource, choice: LanguageChoice?, describedAudio: Boolean = false): Pair<Int?, Int> =
        decide(TrackInputs(source, choice, describedAudio = describedAudio)).let { it.audioIndex to it.subtitleIndex }

    fun decide(inputs: TrackInputs): TrackDecision = TrackChooser.choose(inputs)
}

/**
 * A title's file and the audio and subtitles it will start with (-1: subtitles off), with what
 * the screens show about its way of watching: the ways it offers, the one applied, whether the
 * person chose it for this show, and the household's recommendation.
 */
data class TrackSetup(
    val source: dev.raven.core.model.MediaSource,
    val audioIndex: Int?,
    val subtitleIndex: Int,
    val labels: TrackLabels? = null,
    val ways: List<WayOfWatching> = emptyList(),
    val way: WayOfWatching? = null,
    /** The person chose [way] for this show (else it's none). */
    val wayIsOwn: Boolean = false,
    val originalLanguage: String? = null,
    val ownLanguage: String? = null,
    val decision: TrackDecision? = null,
) {
    val audioName: dev.raven.core.words.Words get() = source.trackName(audioIndex)
    val subtitleName: dev.raven.core.words.Words get() = labels?.let { l -> source.subtitleChoices(l).firstOrNull { it.index == subtitleIndex }?.title } ?: source.trackName(subtitleIndex)
    val hasChoices: Boolean get() = source.streams.count { it.kind == StreamKind.AUDIO } > 1 || source.streams.any { it.kind == StreamKind.SUBTITLE }


    fun audioChoices(): List<TrackChoice> = source.audioChoices(labels)
    fun subtitleChoices(): List<TrackChoice> = source.subtitleChoices(labels)
}
