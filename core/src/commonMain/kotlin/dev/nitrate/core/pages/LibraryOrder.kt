package dev.nitrate.core.pages

/**
 * The phone/tablet Library page's own order and hidden libraries ([DisplayPrefs.mobileLibraryOrder],
 * [DisplayPrefs.mobileHiddenLibraries]), apart from the TV menu's. Libraries the user arranged come
 * first in their order; any not in it (added since) follow in the server's order.
 */
object LibraryOrder {
    /** Every library in the user's order, hidden ones included (for arranging). */
    fun <T> arranged(libraries: List<T>, order: List<String>?, id: (T) -> String): List<T> {
        if (order.isNullOrEmpty()) return libraries
        val byId = libraries.associateBy(id)
        val placed = order.mapNotNull { byId[it] }
        val placedIds = placed.mapTo(HashSet(), id)
        return placed + libraries.filter { id(it) !in placedIds }
    }

    /** What the Library page shows: arranged, hidden ones left out. */
    fun <T> shown(libraries: List<T>, order: List<String>?, hidden: Set<String>, id: (T) -> String): List<T> =
        arranged(libraries, order, id).filter { id(it) !in hidden }

    /** The order after moving [moving] by [by] places among [arranged]'s ids. */
    fun move(arranged: List<String>, moving: String, by: Int): List<String> {
        val from = arranged.indexOf(moving)
        if (from < 0) return arranged
        val to = (from + by).coerceIn(0, arranged.lastIndex)
        return arranged.toMutableList().apply { add(to, removeAt(from)) }
    }
}
