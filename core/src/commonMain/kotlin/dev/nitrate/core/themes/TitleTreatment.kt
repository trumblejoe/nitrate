package dev.nitrate.core.themes

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.serialization.Serializable
import kotlin.random.Random

/**
 * How a title theme's cutout is drawn. Each is generic: it works on any title's picture, coloured
 * from that title's own art. Saved by name in each show's choice: never rename one.
 */
@Serializable
enum class TitleTreatment(val label: Words) {
    /**
     * Standing in the scene rather than on it: the cutout's own soft edges, graded toward the
     * title's colour, light from behind wrapping its edges, and its lower part fading into the page
     * (no outline). The default for every title.
     */
    SCENE(words("ttheme_scene")),
    /** Two colours from the title's art, dark to light. */
    DUOTONE(words("ttheme_duotone")),
    /** Printed dots with an ink outline. */
    HALFTONE(words("ttheme_halftone")),
    /** A glow along the cutout's edge. */
    RIM_LIGHT(words("ttheme_rim_light")),
    /** Lines drawn behind, out from the cutout. */
    SPEED_LINES(words("ttheme_speed_lines")),
    /** Embers rising round it (still in Easy mode). */
    PARTICLES(words("ttheme_particles")),
}

/**
 * A show's (or film's) own title-theme choices, kept in its `ttheme:<id>` display-settings entry,
 * apart from the per-page switch. [treatment] null: a different one each visit; the default, standing
 * in the scene, removes the entry.
 */
@Serializable
data class TitleThemeChoice(val treatment: TitleTreatment? = TitleTreatment.SCENE) {
    /** What it's called on screen: the treatment, or "Changes each visit". */
    val label: Words get() = treatment?.label ?: words("ttheme_each_visit")

    companion object {
        /** Every choice, as offered: the default (in the scene) first, then changing each visit, then the other treatments. */
        val offered: List<TitleThemeChoice> = listOf(TitleThemeChoice(), TitleThemeChoice(null)) +
            TitleTreatment.entries.filter { it != TitleTreatment.SCENE }.map { TitleThemeChoice(it) }
    }
}

/**
 * Which treatment each visit to a title's page gets: the show's own choice (in the scene unless one
 * was made), or with "Changes each visit" a different one from last time (remembered while the app
 * runs, per show).
 */
class TitleThemeVisits(private val random: Random = Random.Default) {
    private val last = HashMap<String, TitleTreatment>()
    private val lastPose = HashMap<String, Int>()

    /**
     * Which of [pool] (a title's cutouts, `TitleThemes.pool`) this visit shows: the next one after
     * last time's, so every pose comes round before any repeats; null with none.
     */
    fun pose(showId: String, pool: List<String>): String? {
        if (pool.isEmpty()) return null
        val index = lastPose[showId]?.let { (it + 1) % pool.size } ?: 0
        lastPose[showId] = index
        return pool[index]
    }

    fun next(showId: String, choice: TitleThemeChoice = TitleThemeChoice(null)): TitleTreatment {
        choice.treatment?.let { return it }
        val previous = last[showId]
        val picked = TitleTreatment.entries.filter { it != previous }.random(random)
        last[showId] = picked
        return picked
    }

    companion object {
        /** The app's own, for every page. */
        val shared = TitleThemeVisits()
    }
}

/** The id a title's theme choices go by: a season's or episode's show, else the title itself. */
fun themeOwnerId(item: dev.nitrate.core.model.MediaItem): String = item.seriesId ?: item.id

/**
 * The treatment as shown where something else may be moving: with a page theme or occasion on the
 * same page, the title theme's own particles give way to it (rim light in their place).
 */
fun TitleTreatment.besidePageTheme(pageThemeShowing: Boolean): TitleTreatment =
    if (pageThemeShowing && this == TitleTreatment.PARTICLES) TitleTreatment.RIM_LIGHT else this
