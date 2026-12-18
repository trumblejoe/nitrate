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

/** Where a clip (an opening or a moment) stands on the Companion (feature `titleclips`). */
enum class OpeningStatus {
    /** Made, and ready to play. */
    READY,

    /** Not made yet: the server makes it in its next working hours. */
    WAITING,

    /** Nothing to make it from (an opening: none of its first season's first episodes has one marked for Skip Intro). */
    NONE,

    /** Its files couldn't be made into a clip; the server tries again a week later. */
    FAILED,

    /** What it would be cut from shows violence or nudity (the Companion's filter): none is made from it. */
    KEPT_OUT,

    /** An administrator removed it: nothing is made in its place until Restore. */
    REMOVED,

    /** No clips here: the admin turned them off, or there's no Companion. */
    OFF,
}

/** The two kinds of clip the Companion makes: a show's opening, a title's moment. */
enum class ClipKind { OPENING, MOMENT }

/**
 * What plays behind a title for this user (`GET /Nitrate/TitleClips/{itemId}/Playing`): a show's latest
 * later moment they've reached, else its opening, else its first moment; a film's moment. Where it
 * stands and, when ready, its [kind], id (a new id is a new clip), address and size, and whether it's
 * calm enough for a child's profile ([calm]).
 */
data class PlayingClip(
    val status: OpeningStatus,
    val kind: ClipKind? = null,
    val id: String? = null,
    val url: String? = null,
    val bytes: Long = 0,
    val calm: Boolean = false,
    /** The clips that take turns, one each visit (a film's moments), the first the one above; empty means only that one. */
    val turns: List<ClipTurn> = emptyList(),
    /** Where the people are in it, when the Companion found them ([ClipDrift] frames it there). */
    val focus: ClipFocus? = null,
)

/** One clip taking its turn behind a title: its id, address, size, whether it's calm and where its people are. */
data class ClipTurn(val id: String, val url: String, val bytes: Long = 0, val calm: Boolean = false, val focus: ClipFocus? = null)

/** A size in megabytes, to one decimal place ("7.4"). */
fun megabytesOf(bytes: Long): String = ((bytes * 10 + 524_288) / 1_048_576).let { "${it / 10}.${it % 10}" }

/**
 * One title's line in Clips and cutouts' overview (`GET /Nitrate/TitleClips`): where its opening
 * (a show's only; null for a film) and first moment stand, how many moments are ready ([moments]:
 * its first and a show's later ones) and how many cutouts it has, whether an admin turned them off
 * for it, and whether Make now is on it.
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
    val moments: Int = if (moment == OpeningStatus.READY) 1 else 0,
    /** Its place in the order clips are made in; administrators only. */
    val tier: TitleClipTier? = null,
)

/**
 * Where a title stands in the order the Companion makes clips in (administrators see it): being
 * watched or a favourite, acclaimed (or in a collection whose best is), recently added, the rest, and
 * finished by everyone. [full] tiers get a film's every moment and a show's later ones.
 */
enum class TitleClipTier(val code: String) {
    WATCHING("watching"), ACCLAIMED("acclaimed"), RECENT("recent"), REST("rest"), FINISHED("finished");

    val full: Boolean get() = this == WATCHING || this == ACCLAIMED

    companion object {
        fun of(code: String?): TitleClipTier? = entries.firstOrNull { it.code == code }
    }
}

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
    val withClips: Int get() = titles.count { it.opening == OpeningStatus.READY || it.moments > 0 }
}

/** The kinds of thing the Companion makes for a title. */
enum class TitleClipItemKind { OPENING, MOMENT, CUTOUT }

/**
 * One thing made for a title, every kind alike (`GET /Nitrate/TitleClips/{itemId}`): an opening, a
 * moment or a cutout, where it stands, and [url] to look at it when there's something to see (a
 * ready clip, which needs the account's sign-in; a cutout's picture). [from] the episode it's from
 * ("S1E2"); [first] the title's first moment; [backdrop] a cutout from a backdrop rather than a
 * frame; [reached] whether this user has watched that far (what they haven't is listed only to
 * administrators); [hidden] whether they chose Hide for me; [why] the filter's or ffmpeg's own words
 * for why it was left out or couldn't be made (English, technical: "blood 0.62 at 12:04").
 */
data class TitleClipItem(
    val kind: TitleClipItemKind,
    val status: OpeningStatus,
    val id: String? = null,
    val url: String? = null,
    val from: String? = null,
    val startMs: Long = 0,
    val bytes: Long = 0,
    val calm: Boolean = false,
    val first: Boolean = false,
    val backdrop: Boolean = false,
    val reached: Boolean = true,
    val hidden: Boolean = false,
    val why: String? = null,
    /** Waiting because it gave up its room to a title ranked clearly higher. */
    val forRoom: Boolean = false,
) {
    val megabytes: String get() = megabytesOf(bytes)

    /** A clip (an opening or a moment) rather than a cutout. */
    val clip: Boolean get() = kind != TitleClipItemKind.CUTOUT

    /** Whether there's something to look at, and so to remove or hide. */
    val ready: Boolean get() = status == OpeningStatus.READY && id != null
}

/**
 * Everything made for one title (`GET /Nitrate/TitleClips/{itemId}`): its opening, moments and
 * cutouts as one list ([items]), which clip plays behind it for this user ([playing]), how many
 * things an administrator removed ([removed], for Restore) and how many clips this user hid ([hidden],
 * for Show hidden clips); [cutoutsSaid] and [cutoutsProblem] are the server's own words (English).
 */
data class TitleClipDetail(
    val id: String,
    val name: String,
    val film: Boolean,
    val off: Boolean,
    val making: Boolean,
    val admin: Boolean,
    val items: List<TitleClipItem> = emptyList(),
    val playing: String? = null,
    val removed: Int = 0,
    val hidden: Int = 0,
    val openingsOn: Boolean = true,
    val momentsOn: Boolean = true,
    val cutoutsOn: Boolean = true,
    val cutoutsSaid: String? = null,
    val cutoutsProblem: String? = null,
    /** The clips that take turns behind the title for this user, one each visit (a film's moments). */
    val turns: List<String> = emptyList(),
    /** Its place in the order clips are made in; administrators only. */
    val tier: TitleClipTier? = null,
) {
    val opening: TitleClipItem? get() = items.firstOrNull { it.kind == TitleClipItemKind.OPENING }
    val moments: List<TitleClipItem> get() = items.filter { it.kind == TitleClipItemKind.MOMENT }
    val cutouts: List<TitleClipItem> get() = items.filter { it.kind == TitleClipItemKind.CUTOUT }
}
