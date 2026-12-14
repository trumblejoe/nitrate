package dev.nitrate.core.details

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.serialization.Serializable

/** Which details page a part shows on (Settings groups the switches by it). */
enum class DetailsPageKind(val label: Words) { SHOW(words("dparts_show_pages")), SEASON(words("dparts_season_pages")), EPISODE(words("dparts_episode_film_pages")), EVERY(words("dparts_every_page")) }

/**
 * The parts of a details page the user can turn off one by one (`DisplayPrefs.detailsOff`; all on
 * to begin with). Stored by name: never rename an entry. Spoilers still apply to every part.
 */
@Serializable
enum class DetailsPart(val label: Words, val detail: Words, val page: DetailsPageKind) {
    AIRING(words("dparts_airing"), words("dparts_airing_detail"), DetailsPageKind.SHOW),
    NETWORK(words("dparts_network_creators"), words("dparts_network_detail"), DetailsPageKind.SHOW),
    PROGRESS(words("dparts_progress"), words("dparts_progress_detail"), DetailsPageKind.SHOW),
    CAST_SO_FAR(words("dparts_cast_so_far"), words("dparts_cast_detail"), DetailsPageKind.SHOW),
    SEASON_FACTS(words("dparts_season_facts"), words("dparts_season_facts_detail"), DetailsPageKind.SEASON),
    SPECIALS(words("dparts_specials"), words("dparts_specials_detail"), DetailsPageKind.SEASON),
    AIR_DATES(words("dparts_air_dates"), words("dparts_air_dates_detail"), DetailsPageKind.SEASON),
    EPISODE_RATINGS(words("dparts_episode_ratings"), words("dparts_ratings_detail"), DetailsPageKind.SEASON),
    CHAPTERS(words("dparts_chapters"), words("dparts_chapters_detail"), DetailsPageKind.EPISODE),
    CREDITS(words("dparts_episode_credits"), words("dparts_credits_detail"), DetailsPageKind.EPISODE),
    NEIGHBOURS(words("dparts_previous_next"), Words.plain("◀ S2:E3   S2:E5 ▶"), DetailsPageKind.EPISODE),
    TECHNICAL(words("dparts_technical_details"), words("dparts_technical_detail"), DetailsPageKind.EPISODE),
    MIX(words("dparts_mix"), words("dparts_mix_detail"), DetailsPageKind.EPISODE),
    TIME_LEFT(words("dparts_time_left"), words("dparts_time_left_detail"), DetailsPageKind.EVERY),
    HISTORY(words("dparts_watch_history"), words("dparts_history_detail"), DetailsPageKind.EVERY),
    FINISH(words("dparts_finish_time"), words("dparts_finish_detail"), DetailsPageKind.EVERY),
}

/** Named sets of [DetailsPart]s: what each turns off. */
enum class DetailsPreset(val label: Words, val off: Set<DetailsPart>) {
    MINIMAL(words("dparts_minimal"), DetailsPart.entries.toSet()),
    STANDARD(
        words("dparts_standard"),
        setOf(DetailsPart.NETWORK, DetailsPart.EPISODE_RATINGS, DetailsPart.CREDITS, DetailsPart.TECHNICAL, DetailsPart.TIME_LEFT, DetailsPart.HISTORY),
    ),
    EVERYTHING(words("dparts_everything"), emptySet());

    companion object {
        /** The preset [off] is exactly, if any ("Your own" otherwise). */
        fun matching(off: Set<DetailsPart>): DetailsPreset? = entries.firstOrNull { it.off == off }
    }
}
