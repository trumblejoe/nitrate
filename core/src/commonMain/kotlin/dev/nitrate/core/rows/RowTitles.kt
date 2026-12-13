package dev.nitrate.core.rows

/**
 * How many titles a row loads at first, the same on every page (`DisplayPrefs.rowTitles`,
 * Display → Titles per row): the server's own rows, a library's Genres, Studios and Decades
 * sections, and playlist rows. A custom row built from a search keeps its own count. A row with
 * Load more still fetches further titles as its end is reached.
 */
object RowTitles {
    const val DEFAULT = 24
    val CHOICES = listOf(12, 24, 36, 48)

    /** [n] within the choices' range (a value stored by hand, or from a newer app). */
    fun of(n: Int): Int = n.coerceIn(CHOICES.first(), CHOICES.last())

    /** The choice after [n], round to the first after the last. */
    fun next(n: Int): Int = CHOICES.firstOrNull { it > n } ?: CHOICES.first()
}
