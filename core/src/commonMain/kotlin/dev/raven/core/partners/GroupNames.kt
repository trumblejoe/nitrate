package dev.raven.core.partners

import dev.raven.core.words.Words
import dev.raven.core.words.words
import kotlin.random.Random

/** Names for a new watch group: any the user types, or one of these at random. */
object GroupNames {
    /** The Companion takes a new group's name with its invites (`MediaServer.askPartner`). */
    const val FEATURE = "invitename"

    /** What a random name is drawn from, in the user's language (each at most [WatchPartners.NAME_LENGTH]). */
    val RANDOM: List<Words> = listOf(
        words("partners_random_name_midnight_matinee"),
        words("partners_random_name_popcorn_society"),
        words("partners_random_name_sofa_senate"),
        words("partners_random_name_back_row"),
        words("partners_random_name_lights_down_club"),
        words("partners_random_name_remote_controllers"),
        words("partners_random_name_one_more_episode"),
        words("partners_random_name_cliffhangers"),
        words("partners_random_name_plot_twists"),
        words("partners_random_name_end_credits"),
        words("partners_random_name_opening_scene"),
        words("partners_random_name_couch_critics"),
        words("partners_random_name_night_owls"),
        words("partners_random_name_double_feature"),
        words("partners_random_name_snack_committee"),
        words("partners_random_name_rewind_club"),
        words("partners_random_name_silver_screeners"),
        words("partners_random_name_front_row"),
        words("partners_random_name_binge_bureau"),
        words("partners_random_name_season_finalists"),
        words("partners_random_name_spoiler_free_zone"),
        words("partners_random_name_intermission"),
        words("partners_random_name_late_show_crowd"),
        words("partners_random_name_reel_deal"),
        words("partners_random_name_directors_cut"),
        words("partners_random_name_blanket_fort"),
        words("partners_random_name_encore_club"),
        words("partners_random_name_screening_room"),
        words("partners_random_name_supporting_cast"),
        words("partners_random_name_matinee_idlers"),
        words("partners_random_name_post_credits_crew"),
        words("partners_random_name_previously_ons"),
        words("partners_random_name_pause_button"),
        words("partners_random_name_living_room_premiere"),
        words("partners_random_name_third_act"),
        words("partners_random_name_story_so_far"),
    )

    /** One of [names] at random: never [now], and none in [taken] (the user's other groups) while there are others. */
    fun another(names: List<String>, now: String, taken: Collection<String>, random: Random = Random): String {
        val others = names.filter { it != now }
        return others.filter { it !in taken }.ifEmpty { others }.random(random)
    }
}
