package dev.nitrate.core.partners

/**
 * A watch group keeps its progress apart for each of its titles, and for a title's broadcast schedule
 * apart from the group's own pace. The apps have each as a [WatchGroup] of its own
 * ([PartnersInfo.groups]), whose id says which: "group~title" or "group~title~broadcast", or the
 * group's id alone while that's all it has. What belongs to the whole group (its people, chat,
 * schedule and sessions) goes by the first part ([PartnersInfo.whole]).
 */
object GroupIds {
    /** The whole group's id. */
    fun whole(id: String): String = id.substringBefore('~')

    /** The title [id] says it's for; null when it doesn't. */
    fun title(id: String): String? = id.split('~').getOrNull(1)

    /** Whether [id] says it's for a title's broadcast schedule. */
    fun isBroadcast(id: String): Boolean = id.split('~').getOrNull(2) == "broadcast"

    /** Whether both are the same people's: one group, whichever of its titles. */
    fun same(a: String?, b: String?): Boolean = a != null && b != null && whole(a) == whole(b)
}

/** The group with [id]; when it's no longer among them under that (a title was added or removed since), the same people's first. */
fun List<WatchGroup>.withId(id: String?): WatchGroup? = if (id == null) null else firstOrNull { it.id == id } ?: firstOrNull { GroupIds.same(it.id, id) }
