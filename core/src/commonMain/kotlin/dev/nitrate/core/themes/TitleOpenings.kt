package dev.nitrate.core.themes

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DisplayPrefs

/**
 * Openings behind details pages: a show's opening titles (the intro its first season's episodes mark
 * for Skip Intro) played silently and looping behind the show's, its seasons' and its episodes'
 * details pages. The Companion makes each show's into a short, silent 720p H.264 clip overnight
 * (feature `openings`, in the hours its admin sets, stopping whenever anyone plays); each device
 * downloads a show's clip once, the first time one of its pages opens, and keeps it (app-core
 * `themes/OpeningClips`), so nothing is read from the episode's file while anyone watches, and every
 * device plays the clip in hardware. Always the first season's, so nothing later in the show is given
 * away. A theme video, when on and the title has one, comes first. Off unless chosen (Settings:
 * "Background clips: On details pages"), never in Easy mode or with Reduce motion; nothing is asked of the
 * server while it's off, and without the Companion there are none.
 */
object TitleOpenings {
    /** The pages that play one: a show's, and its seasons' and episodes' (the show's opening, else its moment), and a film's (its moment). */
    val KINDS = setOf(ItemKind.SERIES, ItemKind.SEASON, ItemKind.EPISODE, ItemKind.MOVIE)

    /** Whether [item]'s details page plays a clip behind it. */
    fun wanted(prefs: DisplayPrefs, item: MediaItem): Boolean =
        prefs.titleOpenings && !prefs.easyMode && !prefs.effects.reduceMotion && item.kind in KINDS && ownerOf(item) != null

    /** The show [item] belongs to (itself, for a show); null for a film. */
    fun showOf(item: MediaItem): String? = when (item.kind) {
        ItemKind.SERIES -> item.id
        ItemKind.MOVIE -> null
        else -> item.seriesId
    }

    /**
     * Whose moment clip plays behind [item] (feature `momentclips`): a film's own, else its show's. A
     * moment is a short clip from early in the film, or in the show's first episode, chosen by the
     * Companion overnight and checked for violence and nudity; never a trailer.
     */
    fun ownerOf(item: MediaItem): String? = if (item.kind == ItemKind.MOVIE) item.id else showOf(item)
}

/**
 * Background clips behind the focused title on TV Home and library pages: once focus has rested on a title for
 * [DWELL_MS], its clip (its show's opening, else its moment; a film's moment: [TitleOpenings]) fades in over its picture,
 * silently, and stops the moment focus moves; one at a time, downloaded only while focus rests
 * (app-core `themes/OpeningClips`). Off unless chosen (Settings: Background clips, "On Home and
 * library pages"), never in Easy mode or with Reduce motion.
 */
object FocusClips {
    /** How long focus rests on a title before its clip is looked for. */
    const val DWELL_MS = 1_500L

    /** Whether [item], focused on a page, plays a clip behind it. */
    fun wanted(prefs: DisplayPrefs, item: MediaItem): Boolean =
        prefs.focusClips && !prefs.easyMode && !prefs.effects.reduceMotion && item.kind in TitleOpenings.KINDS && TitleOpenings.ownerOf(item) != null

    /** What a clip follows: the show (moving between its episodes keeps the same clip playing), or the film. */
    fun keyOf(item: MediaItem): String = TitleOpenings.ownerOf(item) ?: item.id
}

/** Where a show's opening clip stands on the Companion (`GET /Nitrate/Openings/{itemId}`). */
enum class OpeningStatus {
    /** Made: [OpeningClipAnswer.url] is the clip. */
    READY,

    /** Not made yet: the server makes it in its next working hours. */
    WAITING,

    /** None of its first season's first episodes has an opening marked for Skip Intro. */
    NONE,

    /** Its files couldn't be made into a clip; the server tries again a week later. */
    FAILED,

    /** What it would be cut from shows violence or nudity (the Companion's filter): none is made from it. */
    KEPT_OUT,

    /** Someone chose "Not this clip": an opening isn't made again from the same episode; a moment is made from another part. */
    REFUSED,

    /** No clips here: the admin turned them off, or there's no Companion. */
    OFF,
}

/**
 * A show's opening clip, or a title's moment: where it stands and, when made, its id (a new id is a
 * new clip), address and size, and whether it's calm enough for a child's profile ([calm]).
 */
data class OpeningClipAnswer(val status: OpeningStatus, val id: String? = null, val url: String? = null, val bytes: Long = 0, val calm: Boolean = false)

/** The two kinds of clip the Companion makes: a show's opening, a title's moment. */
enum class ClipKind { OPENING, MOMENT }

/** A size in megabytes, to one decimal place ("7.4"). */
fun megabytesOf(bytes: Long): String = ((bytes * 10 + 524_288) / 1_048_576).let { "${it / 10}.${it % 10}" }

/**
 * One title's line in Clips and cutouts' overview (`GET /Nitrate/TitleClips`): where its opening
 * (a show's only; null for a film), moment and cutouts stand, whether an admin turned them off for
 * it, and whether Make now is on it.
 */
data class TitleClipLine(
    val id: String,
    val name: String,
    val film: Boolean,
    val off: Boolean,
    val making: Boolean,
    val opening: OpeningStatus?,
    val moment: OpeningStatus,
    val cutouts: Int,
)

/** Everything the Companion makes overnight for the titles this account can see, how it's set, and whether this account may act on a title. */
data class TitleClipsOverview(
    val cutoutsOn: Boolean,
    val openingsOn: Boolean,
    val momentsOn: Boolean,
    val startHour: Int,
    val endHour: Int,
    val admin: Boolean,
    val titles: List<TitleClipLine>,
) {
    /** How many titles have a clip (an opening or a moment) ready. */
    val withClips: Int get() = titles.count { it.opening == OpeningStatus.READY || it.moment == OpeningStatus.READY }
}

/**
 * One clip of a title as the overview shows it: [id] when ready (for an administrator's Remove),
 * [from] the episode it came from ("S1E2"), [why] the filter's or ffmpeg's own words for why it was
 * left out or couldn't be made (English, technical: "blood 0.62 at 12:04", "[GUNSHOTS]"), and how
 * often someone chose "Not this clip" ([refused]).
 */
data class TitleClipPart(
    val status: OpeningStatus,
    val bytes: Long = 0,
    val calm: Boolean = false,
    val from: String? = null,
    val startMs: Long = 0,
    val why: String? = null,
    val refused: Int = 0,
    val id: String? = null,
) {
    val megabytes: String get() = megabytesOf(bytes)
}

/** One cutout, as an administrator's overview lists it: its picture's address, and the episode a frame came from ("S1E2"). */
data class TitleCutoutItem(val id: String, val url: String, val backdrop: Boolean, val from: String? = null)

/**
 * A title's cutouts as the overview shows them; [said] and [problem] are the server's own words
 * (English); [items] each cutout, for an administrator only (frames could spoil).
 */
data class TitleCutoutsPart(
    val backdrops: Int = 0,
    val frames: Int = 0,
    val said: String? = null,
    val problem: String? = null,
    val items: List<TitleCutoutItem> = emptyList(),
)

/** Everything made for one title (`GET /Nitrate/TitleClips/{itemId}`). */
data class TitleClipDetail(
    val id: String,
    val name: String,
    val film: Boolean,
    val off: Boolean,
    val making: Boolean,
    val admin: Boolean,
    val opening: TitleClipPart?,
    val moment: TitleClipPart,
    val cutouts: TitleCutoutsPart,
    /** A show's later moments, in airing order (for an administrator only: they could spoil); each is shown to a person once they've watched that far. */
    val later: List<TitleClipPart> = emptyList(),
) {
    /** Whether anything was taken by "Not this clip" (an admin can bring it back). */
    val anyRefused: Boolean get() = listOfNotNull(opening, moment).plus(later).any { it.refused > 0 || it.status == OpeningStatus.REFUSED }
}
