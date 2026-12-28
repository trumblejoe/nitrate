package dev.nitrate.core.collections

import dev.nitrate.core.details.CollectionPageView
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/** What choosing something on a collection's page changes. The order and the missing titles are kept; a film series or a kind is only for this visit. */
sealed interface CollectionPick {
    /** Null: as released. */
    data class Order(val name: String?) : CollectionPick
    data class Kind(val kind: ItemKind?) : CollectionPick
    data class Missing(val shown: Boolean) : CollectionPick
    data class Part(val name: String?) : CollectionPick
}

data class CollectionOption(val words: Words, val pick: CollectionPick, val chosen: Boolean)

/** One thing to choose: "Order  Release". */
data class CollectionChoice(val label: Words, val options: List<CollectionOption>) {
    val chosen: CollectionOption get() = options.firstOrNull { it.chosen } ?: options.first()

    /** Shown or hidden: a press changes it, with nothing to open. */
    val switch: CollectionOption? get() = options.firstOrNull { !it.chosen }?.takeIf { it.pick is CollectionPick.Missing }
}

object CollectionChoices {
    /** The choices a page has, only those there's something to choose in. */
    fun of(view: CollectionPageView, settings: CollectionsView, part: String?, kind: ItemKind?): List<CollectionChoice> = buildList {
        if (view.orders.isNotEmpty()) add(CollectionChoice(words("coll_choice_order"),
            listOf(CollectionOption(words("coll_order_release"), CollectionPick.Order(null), view.order == null)) + view.orders.map { CollectionOption(Words.plain(it), CollectionPick.Order(it), it == view.order) }))
        if (view.kinds) add(CollectionChoice(words("coll_choice_kind"), listOf(
            CollectionOption(words("coll_kind_all"), CollectionPick.Kind(null), kind == null),
            CollectionOption(words("coll_kind_films"), CollectionPick.Kind(ItemKind.MOVIE), kind == ItemKind.MOVIE),
            CollectionOption(words("coll_kind_shows"), CollectionPick.Kind(ItemKind.SERIES), kind == ItemKind.SERIES),
        )))
        if (view.missing > 0) add(CollectionChoice(words("coll_missing"), listOf(
            CollectionOption(words("coll_missing_shown"), CollectionPick.Missing(true), settings.showMissing),
            CollectionOption(words("coll_missing_hidden"), CollectionPick.Missing(false), !settings.showMissing),
        )))
        if (view.parts.isNotEmpty()) add(CollectionChoice(words("coll_series"),
            listOf(CollectionOption(words("coll_part_all"), CollectionPick.Part(null), part == null)) +
                view.parts.map { (name, n) -> CollectionOption(listOf(Words.plain(name), plural("coll_films", n, n)).joined(), CollectionPick.Part(name), name == part) }))
    }
}
