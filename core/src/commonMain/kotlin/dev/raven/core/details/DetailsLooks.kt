package dev.raven.core.details

import dev.raven.core.model.Chapter
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.Person
import dev.raven.core.words.Words
import dev.raven.core.words.words
import kotlinx.serialization.Serializable

/*
 * How a details page looks (`DisplayPrefs.detailsStyle`): a look picked whole (Classic, Moments, Drenched poster,
 * Opening credits, Full frame, Steady, Side panel) or mixed from its parts (the top of the page, the title, Resume and the touches).
 * Classic is the page as it was, with its own layouts (`DetailsLayout`, `ShowLayout`); the others draw films,
 * episodes, shows, seasons, collections and playlists their own way (`appliesTo`, `LookPages.draws`). Every name
 * here is stored: never rename an entry.
 */

/** What fills the top of the page. */
@Serializable
enum class DetailsTop(val label: Words, val detail: Words) {
    CLASSIC(words("dlook_top_classic"), words("dlook_top_classic_detail")),
    ARTWORK(words("dlook_top_artwork"), words("dlook_top_artwork_detail")),
    POSTER(words("dlook_top_poster"), words("dlook_top_poster_detail")),
    LETTERBOX(words("dlook_top_letterbox"), words("dlook_top_letterbox_detail")),
    /** The artwork across the whole screen, the words and the button bar along the bottom (an unseen episode shows its show's artwork, never a blur). */
    FULL_FRAME(words("dlook_top_full_frame"), words("dlook_top_full_frame_detail")),
    /** TV: the words and buttons where a Steady page of rows has its words and cards (core `pages/Steady`); a phone draws it as [ARTWORK]. */
    STEADY(words("dlook_top_steady"), words("dlook_top_steady_detail")),
    /** TV: the words and buttons in a solid panel down the left, the whole artwork beside it with the season or the cast under it; lists ([LookPages.forList]) and a phone draw it as [ARTWORK]. */
    SIDE_PANEL(words("dlook_top_side_panel"), words("dlook_top_side_panel_detail")),
}

/** How the title is set (a logo, where the title has one, is used by none of these: each sets the name in its own type). */
@Serializable
enum class DetailsTitleStyle(val label: Words, val detail: Words) {
    PLAIN(words("dlook_title_plain"), words("dlook_title_plain_detail")),
    TITLE_CARD(words("dlook_title_card"), words("dlook_title_card_detail")),
    SERIF(words("dlook_title_serif"), words("dlook_title_serif_detail")),
    BILLING(words("dlook_title_billing"), words("dlook_title_billing_detail")),
    /** The name, bold in the app's own typeface, never a logo. */
    BOLD(words("dlook_title_bold"), words("dlook_title_bold_detail")),
}

/** Resume: a button, or the frame where it was left (its chapter's picture). */
@Serializable
enum class ResumeStyle(val label: Words, val detail: Words) {
    BUTTON(words("dlook_resume_button"), words("dlook_resume_button_detail")),
    FRAME(words("dlook_resume_frame"), words("dlook_resume_frame_detail")),
}

/** The touches each look adds, any of them with any top. */
@Serializable
enum class DetailsTouch(val label: Words, val detail: Words) {
    MOTION(words("dlook_touch_motion"), words("dlook_touch_motion_detail")),
    DRENCH(words("dlook_touch_drench"), words("dlook_touch_drench_detail")),
    RINGS(words("dlook_touch_rings"), words("dlook_touch_rings_detail")),
    FACES(words("dlook_touch_faces"), words("dlook_touch_faces_detail")),
    FILMSTRIP(words("dlook_touch_filmstrip"), words("dlook_touch_filmstrip_detail")),
    BILLING_BLOCK(words("dlook_touch_billing"), words("dlook_touch_billing_detail")),
    /** Artwork first: the page opens on its artwork alone, the words and buttons fading in at a press and out again when left alone (tops that fill the screen with it: [DetailsStyle.fades]). */
    IDLE_FADE(words("dlook_touch_idle_fade"), words("dlook_touch_idle_fade_detail")),
}

/** A details page's look, part by part. */
@Serializable
data class DetailsStyle(
    val top: DetailsTop = DetailsTop.POSTER,
    val title: DetailsTitleStyle = DetailsTitleStyle.SERIF,
    val resume: ResumeStyle = ResumeStyle.BUTTON,
    val touches: Set<DetailsTouch> = setOf(DetailsTouch.DRENCH, DetailsTouch.RINGS, DetailsTouch.FACES),
) {
    /** The page as it was, with its own layouts; the other parts are kept for when a look is picked again. */
    val classic: Boolean get() = top == DetailsTop.CLASSIC

    fun has(touch: DetailsTouch): Boolean = !classic && touch in touches

    /** Whether the page rests on its artwork (Artwork first): only where the artwork fills the screen. */
    val fades: Boolean get() = has(DetailsTouch.IDLE_FADE) && (top == DetailsTop.FULL_FRAME || top == DetailsTop.ARTWORK)

    fun toggled(touch: DetailsTouch): DetailsStyle = copy(touches = if (touch in touches) touches - touch else touches + touch)

    /** Whether [item]'s page is drawn in this look: films, episodes, shows and seasons (collections and playlists too: [LookPages.draws]). */
    fun appliesTo(item: MediaItem): Boolean = LookPages.draws(this, LookPage.TITLE, item)

    companion object {
        val KINDS = setOf(ItemKind.MOVIE, ItemKind.EPISODE, ItemKind.SERIES)
    }
}

/** The looks, each a whole [DetailsStyle]; changing a part afterwards makes the user's own. */
enum class DetailsLook(val label: Words, val detail: Words, val style: DetailsStyle) {
    CLASSIC(
        words("dlook_classic"), words("dlook_classic_detail"),
        DetailsStyle(DetailsTop.CLASSIC, DetailsTitleStyle.PLAIN, ResumeStyle.BUTTON, emptySet()),
    ),
    MOMENTS(
        words("dlook_moments"), words("dlook_moments_detail"),
        DetailsStyle(DetailsTop.ARTWORK, DetailsTitleStyle.TITLE_CARD, ResumeStyle.FRAME, setOf(DetailsTouch.MOTION, DetailsTouch.FILMSTRIP)),
    ),
    POSTER(words("dlook_poster"), words("dlook_poster_detail"), DetailsStyle()),
    CREDITS(
        words("dlook_credits"), words("dlook_credits_detail"),
        DetailsStyle(DetailsTop.LETTERBOX, DetailsTitleStyle.BILLING, ResumeStyle.BUTTON, setOf(DetailsTouch.BILLING_BLOCK)),
    ),
    FULL_FRAME(
        words("dlook_full_frame"), words("dlook_full_frame_detail"),
        DetailsStyle(DetailsTop.FULL_FRAME, DetailsTitleStyle.SERIF, ResumeStyle.BUTTON, setOf(DetailsTouch.DRENCH, DetailsTouch.IDLE_FADE)),
    ),
    STEADY(
        words("dlook_steady"), words("dlook_steady_detail"),
        DetailsStyle(DetailsTop.STEADY, DetailsTitleStyle.BOLD, ResumeStyle.BUTTON, emptySet()),
    ),
    SIDE_PANEL(
        words("dlook_side_panel"), words("dlook_side_panel_detail"),
        DetailsStyle(DetailsTop.SIDE_PANEL, DetailsTitleStyle.SERIF, ResumeStyle.BUTTON, setOf(DetailsTouch.DRENCH, DetailsTouch.FACES)),
    );

    companion object {
        /** The looks offered first on the phone; the rest are under More looks. */
        val RECOMMENDED = listOf(CLASSIC, MOMENTS, POSTER)

        /** The look [style] is exactly (any Classic is Classic), if any ("Your own" otherwise). */
        fun matching(style: DetailsStyle): DetailsLook? =
            if (style.classic) CLASSIC else entries.firstOrNull { it.style == style }
    }
}

/** What the looks show, worked out from the title alone so both apps draw the same. */
object DetailsLookFacts {
    /** The chapter Resume starts in (the last one starting at or before [positionMs]), or null with no chapters. */
    fun chapterAt(chapters: List<Chapter>, positionMs: Long): Int? =
        chapters.indices.lastOrNull { chapters[it].startMs <= positionMs }

    /** How far through chapter [index] [positionMs] is (0 to 1), or 1 for one already past, 0 for one ahead. */
    fun chapterDone(chapters: List<Chapter>, index: Int, positionMs: Long, runtimeMs: Long?): Float {
        val start = chapters[index].startMs
        val end = chapters.getOrNull(index + 1)?.startMs ?: runtimeMs ?: return if (positionMs >= start) 1f else 0f
        return when {
            positionMs >= end -> 1f
            positionMs <= start -> 0f
            else -> ((positionMs - start).toFloat() / (end - start)).coerceIn(0f, 1f)
        }
    }

    /** The billing block's names: the leading actors, then who wrote and directed it. */
    fun billing(people: List<Person>, actors: Int = 4): Billing = Billing(
        starring = people.filter { it.type == null || it.type == "Actor" || it.type == "GuestStar" }.take(actors).map { it.name },
        writers = people.filter { it.type == "Writer" }.take(2).map { it.name },
        directors = people.filter { it.type == "Director" }.take(2).map { it.name },
    )

    /** The faces row: the cast first (with a picture where they have one), at most [max]. */
    fun faces(people: List<Person>, max: Int = 8): List<Person> =
        people.filter { it.type == null || it.type == "Actor" || it.type == "GuestStar" }.sortedBy { if (it.imageTag != null) 0 else 1 }.take(max)

    /** A person's initials, for a face without a picture ("Ada Moreno" → "AM"). */
    fun initials(name: String): String =
        name.split(' ', '-').filter { it.isNotBlank() }.let { parts -> (parts.take(1) + parts.drop(1).takeLast(1)) }.joinToString("") { it.take(1).uppercase() }

    data class Billing(val starring: List<String>, val writers: List<String>, val directors: List<String>)
}
