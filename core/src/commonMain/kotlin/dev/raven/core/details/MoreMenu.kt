package dev.raven.core.details

import dev.raven.core.words.Words
import dev.raven.core.words.words

/*
 * A details page's More, the same in every app: what it offers falls into a few groups, each under its heading,
 * in a fixed order (docs/design.md: More opens beside its button, its choices grouped). Each app words and draws
 * the entries itself (its icons, its dialogs); which group an entry sits in and the order are decided here.
 */

/** More's groups, in the order they're shown. */
enum class MoreGroup(val label: Words) {
    /** Where it belongs (its show, its season) and where the user is in it (Catch up). */
    PLACES(words("more_group_places")),
    SAVE_AND_SHARE(words("more_group_share")),
    LOOK_AND_SOUND(words("more_group_look")),
    FIND_MORE(words("more_group_find")),
    ADMIN(words("more_group_admin")),
}

/** What More can offer, in the order shown within its group. */
enum class MoreEntry(val group: MoreGroup) {
    PLACE(MoreGroup.PLACES),
    CATCH_UP(MoreGroup.PLACES),
    /** Watching the show again, beside the user's own Watched marks (core `Rewatches`). */
    REWATCH(MoreGroup.PLACES),
    ADD_TO_LIST(MoreGroup.SAVE_AND_SHARE),
    /** On one of the user's watchlists (core `Watchlists`). */
    WATCHLIST(MoreGroup.SAVE_AND_SHARE),
    WATCH_GROUP(MoreGroup.SAVE_AND_SHARE),
    GROUP_NOTES(MoreGroup.SAVE_AND_SHARE),
    HOW_IT_PLAYS(MoreGroup.LOOK_AND_SOUND),
    TITLE_THEME(MoreGroup.LOOK_AND_SOUND),
    /** How this kind of page looks: Customize, on the page. */
    PAGE_LOOK(MoreGroup.LOOK_AND_SOUND),
    /** The title's trailer: the server's own file, else one on the web. */
    TRAILER(MoreGroup.FIND_MORE),
    MORE_FROM_STUDIO(MoreGroup.FIND_MORE),
    MORE_FROM_YEAR(MoreGroup.FIND_MORE),
    MANAGE(MoreGroup.ADMIN),
    COMIC_DETAILS(MoreGroup.ADMIN),
    MAKE_TRACKS(MoreGroup.ADMIN),
    /** What the Unwanted tracks rules would remove from this title. */
    UNWANTED_TRACKS(MoreGroup.ADMIN),
}

object MoreMenu {
    /**
     * [choices] under their groups' headings: groups in [MoreGroup]'s order, each group's choices in [MoreEntry]'s
     * order (choices of the same kind, such as two places, keep the order given). Empty groups are left out.
     */
    fun <T> grouped(choices: List<T>, entry: (T) -> MoreEntry): List<Pair<MoreGroup, List<T>>> =
        choices.withIndex().sortedWith(compareBy({ entry(it.value).ordinal }, { it.index })).map { it.value }
            .groupBy { entry(it).group }.toList().sortedBy { it.first.ordinal }
}
