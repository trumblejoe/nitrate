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
 * "Openings behind details pages"), never in Easy mode or with Reduce motion; nothing is asked of the
 * server while it's off, and without the Companion there are none.
 */
object TitleOpenings {
    /** The pages that play one: a show's, and its seasons' and episodes' (the show's opening). */
    val KINDS = setOf(ItemKind.SERIES, ItemKind.SEASON, ItemKind.EPISODE)

    /** Whether [item]'s details page plays its show's opening behind it. */
    fun wanted(prefs: DisplayPrefs, item: MediaItem): Boolean =
        prefs.titleOpenings && !prefs.easyMode && !prefs.effects.reduceMotion && item.kind in KINDS && showOf(item) != null

    /** The show [item] belongs to (itself, for a show). */
    fun showOf(item: MediaItem): String? = if (item.kind == ItemKind.SERIES) item.id else item.seriesId
}

/**
 * Clips behind the focused title on TV Home and library pages: once focus has rested on a title for
 * [DWELL_MS], its clip (for now its show's opening, [TitleOpenings]) fades in over its picture,
 * silently, and stops the moment focus moves; one at a time, downloaded only while focus rests
 * (app-core `themes/OpeningClips`). Off unless chosen (Settings: "Clips behind titles on Home and
 * library pages"), never in Easy mode or with Reduce motion.
 */
object FocusClips {
    /** How long focus rests on a title before its clip is looked for. */
    const val DWELL_MS = 1_500L

    /** Whether [item], focused on a page, plays a clip behind it. */
    fun wanted(prefs: DisplayPrefs, item: MediaItem): Boolean =
        prefs.focusClips && !prefs.easyMode && !prefs.effects.reduceMotion && item.kind in TitleOpenings.KINDS && TitleOpenings.showOf(item) != null

    /** What a clip follows: the show (moving between its episodes keeps the same clip playing). */
    fun keyOf(item: MediaItem): String = TitleOpenings.showOf(item) ?: item.id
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

    /** No clips here: the admin turned them off, or there's no Companion. */
    OFF,
}

/** A show's opening clip: where it stands and, when made, its id (a new id is a new clip), address and size. */
data class OpeningClipAnswer(val status: OpeningStatus, val id: String? = null, val url: String? = null, val bytes: Long = 0)

/** One show's line in the list of opening clips. */
data class OpeningShow(val showId: String, val name: String, val status: OpeningStatus, val bytes: Long) {
    /** Its clip's size in megabytes, to one decimal place ("7.4"). */
    val megabytes: String get() = ((bytes * 10 + 524_288) / 1_048_576).let { "${it / 10}.${it % 10}" }
}

/** The opening clips of the shows this account can see, and the server's hours for making them. */
data class OpeningsReport(val on: Boolean, val startHour: Int, val endHour: Int, val shows: List<OpeningShow>) {
    /** How many shows stand at [status]. */
    fun count(status: OpeningStatus) = shows.count { it.status == status }
}
