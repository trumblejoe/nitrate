package dev.nitrate.core.details

import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.words.words

/*
 * What every app's pages in a look (core `DetailsStyle`) work out the same way, so the TV and the phone,
 * tablet, iPhone and Windows draw the same thing: which pages a look draws, what Play starts, which picture
 * sits behind the page, where the words are shaded, and the ratings drawn as rings. The drawing itself is
 * `:show-views` `look/LookArt` (no Material) and each app's own words and buttons.
 */

/** The pages a look draws: a title's own page, a season's, a collection's and a playlist's. */
enum class LookPage { TITLE, SEASON, COLLECTION, PLAYLIST }

object LookPages {
    /**
     * Whether [style] draws [page] (Classic draws none of them). A title's page in a look is a film's, an
     * episode's or a show's; music and books keep their own pages.
     */
    fun draws(style: DetailsStyle, page: LookPage, item: MediaItem? = null): Boolean = when {
        style.classic -> false
        page == LookPage.TITLE -> item != null && item.kind in DetailsStyle.KINDS
        else -> true
    }

    /**
     * A season's page in [style]: the show's artwork is the page (a poster or a letterbox band would only
     * repeat the show's), so Poster and Letterbox draw it as Artwork; Full screen keeps the whole screen.
     */
    /**
     * A page's look as drawn for [item]: a season's page ([seasonPage]) and an episode's lead with a wide picture
     * (the show's artwork, the episode's own still), so a poster or letterbox top becomes Artwork.
     */
    fun forPage(style: DetailsStyle, item: MediaItem, seasonPage: Boolean): DetailsStyle =
        if (seasonPage || item.kind == ItemKind.EPISODE) forSeason(style) else style

    fun forSeason(style: DetailsStyle): DetailsStyle =
        if (style.top == DetailsTop.POSTER || style.top == DetailsTop.LETTERBOX) style.copy(top = DetailsTop.ARTWORK) else style

    /** A collection's or playlist's page in [style]: its titles are a long list that needs the page's width, so Side panel draws it as Artwork. */
    fun forList(style: DetailsStyle): DetailsStyle =
        if (style.top == DetailsTop.SIDE_PANEL) style.copy(top = DetailsTop.ARTWORK) else style

    /**
     * How a season's episodes are laid out: in a look, the season's episodes come first, as large pictures
     * with the next one marked and the seasons as one bar above them (Timeline), unless Season pages
     * names another layout; Classic keeps its own.
     */
    fun seasonLayout(style: DetailsStyle?, layout: dev.nitrate.core.pages.SeasonLayout): dev.nitrate.core.pages.SeasonLayout =
        if (style != null && !style.classic && layout == dev.nitrate.core.pages.SeasonLayout.CLASSIC) dev.nitrate.core.pages.SeasonLayout.TIMELINE else layout

    /**
     * What Play starts on [item]'s page: a film or episode itself; a show's next episode (else its first that
     * isn't missing); on a season's page, the season's first unwatched episode (else its first).
     */
    fun playTarget(item: MediaItem, nextUp: MediaItem?, episodes: List<MediaItem>, seasonPage: Boolean = false): MediaItem? = when {
        seasonPage -> episodes.filter { !it.isMissing }.let { s -> s.firstOrNull { !it.user.played } ?: s.firstOrNull() }
        item.kind == ItemKind.SERIES -> nextUp ?: episodes.firstOrNull { !it.isMissing }
        item.isPlayable -> item
        else -> null
    }

    /**
     * The poster a list's page (a collection, a playlist) shows: its own, else the next entry's (an episode's
     * show's poster, never its still), else the first entry with one; the page itself when none has one.
     */
    fun listPoster(page: MediaItem, entries: List<MediaItem>, next: MediaItem?): MediaItem {
        if (page.images.primary != null) return page
        fun poster(e: MediaItem): MediaItem? = when {
            e.kind == ItemKind.EPISODE -> e.takeIf { it.images.seriesPrimary != null }?.let { it.copy(images = it.images.copy(primary = null)) }
            e.images.primary != null -> e
            else -> null
        }
        return (listOfNotNull(next) + entries).firstNotNullOfOrNull(::poster) ?: page
    }

    /** The artwork behind a list's page: its own, else the next entry's, else the first entry with some. */
    fun listArt(page: MediaItem, entries: List<MediaItem>, next: MediaItem?, hasBackdrop: (MediaItem) -> Boolean): MediaItem =
        page.takeIf(hasBackdrop) ?: next?.takeIf(hasBackdrop) ?: entries.firstOrNull(hasBackdrop) ?: next ?: entries.firstOrNull() ?: page

    /**
     * The picture behind a page in a look: the title's own (an episode's own still), except that an episode
     * still a spoiler shows its show's (a sharp picture that gives nothing away, never a blur: docs/design.md).
     */
    fun safeArtUrl(item: MediaItem, server: MediaServer, hidden: Boolean): String? = when {
        item.kind == ItemKind.EPISODE && hidden -> server.backdropUrl(item.copy(images = item.images.copy(backdrops = emptyList())))
        item.kind == ItemKind.EPISODE && item.images.primary != null -> server.imageUrl(item, ImageKind.PRIMARY, 1080)
        else -> server.backdropUrl(item)
    }

    /** How long is left of [target] once it was stopped at [resumeMs] ("1h 21m left"), or null when it hasn't been started. */
    fun left(target: MediaItem?, resumeMs: Long) =
        target?.takeIf { resumeMs > 0 }?.runtimeMs?.let { DetailsFacts.leftLine(it - resumeMs) }

    /** How far through [target] is (0 to 1), or null when it hasn't been started or is finished. */
    fun progress(target: MediaItem?): Float? =
        target?.takeIf { it.user.positionMs > 0 && !it.user.played }?.user?.playedPercentage?.toFloat()?.div(100f)?.coerceIn(0f, 1f)

    /** Whether the ratings are drawn as rings: Ratings as rings on, except on Full screen, where the picture keeps the room. */
    fun rings(style: DetailsStyle): Boolean = style.has(DetailsTouch.RINGS) && style.top != DetailsTop.FULL_FRAME

    /** The rings a title has, in order (community out of 10, critics out of 100), each only when [shown] and known. */
    fun ringsOf(item: MediaItem, community: Boolean, critics: Boolean): List<Ring> = listOfNotNull(
        item.communityRating?.takeIf { community }?.let { Ring(RingKind.COMMUNITY, (it / 10f).coerceIn(0f, 1f), it) },
        item.criticRating?.takeIf { critics }?.let { Ring(RingKind.CRITICS, (it / 100f).coerceIn(0f, 1f), it) },
    )

    enum class RingKind { COMMUNITY, CRITICS }

    /** A rating drawn as a ring: [share] of the ring filled, [value] as the server gave it. */
    data class Ring(val kind: RingKind, val share: Float, val value: Float)

    /**
     * Where a page's words are shaded over its artwork (docs/design.md: dark only where the words sit). Each a
     * list of (where, how dark) stops, 0 to 1 along the screen; the app draws them in the page's own ground.
     */
    object Shade {
        /** Full screen: dark along the bottom, where the words and buttons sit; the top of the picture clear. */
        val FULL_FRAME_BOTTOM = listOf(0f to 0f, 0.34f to 0f, 0.56f to 0.6f, 0.74f to 0.88f, 1f to 0.96f)

        /** Full screen: a little darker on the title's side. */
        val FULL_FRAME_SIDE = listOf(0f to 0.5f, 0.5f to 0f)

        /** Artwork: dark under the text column (to about half across), the picture clear beyond. */
        val ARTWORK_SIDE = listOf(0f to 0.95f, 0.4f to 0.86f, 0.56f to 0.68f, 0.8f to 0f)

        /** Artwork: the bottom fading into the page, where the rows begin. */
        val ARTWORK_BOTTOM = listOf(0.42f to 0f, 1f to 1f)

        /** A narrow screen (a phone held upright): the words sit under the picture, so only its bottom fades into the page. */
        val NARROW_BOTTOM = listOf(0f to 0f, 0.45f to 0f, 0.75f to 0.7f, 1f to 1f)

        /** A narrow screen's top: a little dark behind the back button and the status bar. */
        val NARROW_TOP = listOf(0f to 0.55f, 0.28f to 0f)

        /** Left alone (Artwork first, faded): how much of the shade stays as the words go. */
        const val RESTING = 0.2f
    }
}

/** The looks' own words, the same on every app (shared strings file, `look_`). */
object LookWords {
    /** Resume, on the page's bright button. */
    val resume: dev.nitrate.core.words.Words get() = words("look_resume")

    /** Play, on the page's bright button before it's been started. */
    val play: dev.nitrate.core.words.Words get() = words("look_play")

    /** "Resume from 42:10", on the frame where it was left. */
    fun resumeFrom(clock: String) = words("look_resume_from", clock)

    /** Artwork first, while the page rests on its artwork: how to bring the rest in (a remote's press, a tap). */
    val idlePress: dev.nitrate.core.words.Words get() = words("look_idle_press")
    val idleTap: dev.nitrate.core.words.Words get() = words("look_idle_tap")

    /** "Episode 4", leading the facts when the title is the episode's own name. */
    fun episodeNumber(n: Int) = words("look_episode_number", n)

    /** A title card's line over the name: "A Lumen Pictures film" (a series for a show). */
    fun studioLine(item: MediaItem, studio: String) =
        if (item.kind == ItemKind.MOVIE) words("look_a_film", studio) else words("look_a_series", studio)

    /** A marquee's line over the name: "Lumen Pictures presents". */
    fun presents(studio: String) = words("look_presents", studio)

    /** A ring's name under it. */
    fun ringName(kind: LookPages.RingKind) =
        if (kind == LookPages.RingKind.COMMUNITY) words("look_community") else words("look_critics")

    /** What's in a ring: "7.8", "91%". */
    fun ringValue(ring: LookPages.Ring) =
        if (ring.kind == LookPages.RingKind.COMMUNITY) dev.nitrate.core.words.Words.plain(dev.nitrate.core.model.formatOneDecimal(ring.value.toDouble()))
        else words("look_percent", ring.value.toInt().toString())

    /** What a screen reader says for a ring: "Community rating 7.8 out of 10". */
    fun ringSpoken(ring: LookPages.Ring) =
        if (ring.kind == LookPages.RingKind.COMMUNITY) words("look_community_spoken", dev.nitrate.core.model.formatOneDecimal(ring.value.toDouble()))
        else words("look_critics_spoken", ring.value.toInt().toString())

    /** The billing block's crew: "Written by Paul Brandt", "Directed by Iris Vance". */
    fun crew(billing: DetailsLookFacts.Billing): List<dev.nitrate.core.words.Words> = listOfNotNull(
        billing.writers.takeIf { it.isNotEmpty() }?.let { words("look_written_by", dev.nitrate.core.words.listed(it)) },
        billing.directors.takeIf { it.isNotEmpty() }?.let { words("look_directed_by", dev.nitrate.core.words.listed(it)) },
    )

    /** A chapter without a name: "Chapter 3". */
    fun chapter(number: Int) = words("look_chapter_number", number)
}
