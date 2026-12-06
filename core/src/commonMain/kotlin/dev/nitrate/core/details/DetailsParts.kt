package dev.nitrate.core.details

import kotlinx.serialization.Serializable

/** Which details page a part shows on (Settings groups the switches by it). */
enum class DetailsPageKind(val label: String) { SHOW("Show pages"), SEASON("Season pages"), EPISODE("Episode and film pages"), EVERY("Every page") }

/**
 * The parts of a details page the user can turn off one by one (`DisplayPrefs.detailsOff`; all on
 * to begin with). Stored by name: never rename an entry. Spoilers still apply to every part.
 */
@Serializable
enum class DetailsPart(val label: String, val detail: String, val page: DetailsPageKind) {
    AIRING("Airing", "Continuing · Sundays 21:00, and the next new episode", DetailsPageKind.SHOW),
    NETWORK("Network and creators", "HBO · Created by …", DetailsPageKind.SHOW),
    PROGRESS("Watched so far", "34 of 62 watched, with a bar; each season's too", DetailsPageKind.SHOW),
    CAST_SO_FAR("Cast so far", "With spoilers hidden: only people from episodes you have seen", DetailsPageKind.SHOW),
    SEASON_FACTS("Season facts", "2018–2019 · 10 episodes · 7h 30m", DetailsPageKind.SEASON),
    SPECIALS("Specials in their season", "Where they aired, marked Special", DetailsPageKind.SEASON),
    AIR_DATES("Air dates", "On each episode", DetailsPageKind.SEASON),
    EPISODE_RATINGS("Episode ratings", "★ 8.4 on each episode", DetailsPageKind.SEASON),
    CHAPTERS("Chapters", "Play from one", DetailsPageKind.EPISODE),
    CREDITS("Episode credits", "Director, writers and guest stars", DetailsPageKind.EPISODE),
    NEIGHBOURS("Previous and next", "◀ S2:E3   S2:E5 ▶", DetailsPageKind.EPISODE),
    TECHNICAL("Technical details", "4K · Dolby Vision · TrueHD Atmos 7.1, subtitles, file size", DetailsPageKind.EPISODE),
    TIME_LEFT("Time left", "18h left on a show, 4h 12m on a season", DetailsPageKind.EVERY),
    HISTORY("Watch history", "Watched twice · last 12 Mar 2025", DetailsPageKind.EVERY),
    FINISH("Finish time", "Ends 22:42, beside Play", DetailsPageKind.EVERY),
}

/** Named sets of [DetailsPart]s: what each turns off. */
enum class DetailsPreset(val label: String, val off: Set<DetailsPart>) {
    MINIMAL("Minimal", DetailsPart.entries.toSet()),
    STANDARD(
        "Standard",
        setOf(DetailsPart.NETWORK, DetailsPart.EPISODE_RATINGS, DetailsPart.CREDITS, DetailsPart.TECHNICAL, DetailsPart.TIME_LEFT, DetailsPart.HISTORY),
    ),
    EVERYTHING("Everything", emptySet());

    companion object {
        /** The preset [off] is exactly, if any ("Your own" otherwise). */
        fun matching(off: Set<DetailsPart>): DetailsPreset? = entries.firstOrNull { it.off == off }
    }
}
