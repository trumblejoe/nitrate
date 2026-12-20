package dev.nitrate.core.nights

import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/**
 * Show plots on Tonight's three, the same in every app: the picks' plot overviews together, so they can be
 * compared before voting. Each app draws the panel (TV a side panel, the others a sheet) from these entries.
 */
object PickPlots {
    /** One pick in the panel: its name, its facts line and its plot (or why there's none to show). */
    data class Entry(val pick: Pick, val title: String, val facts: Words, val plot: Words, val hasPlot: Boolean)

    val button: Words get() = words("nights_show_plots")
    val heading: Words get() = words("nights_plot_overviews")

    /**
     * [picks] with their plots: [plots] is each pick's plot as its app shows it (What's shown's Plot overviews
     * and the spoiler rules already applied to the spoiler-safe pick), null where it's kept back or there is none.
     */
    fun entries(picks: List<Pick>, plots: List<String?>): List<Entry> = picks.mapIndexed { i, pick ->
        val plot = plots.getOrNull(i)?.takeIf { it.isNotBlank() }
        Entry(pick, pick.title, pick.facts, plot?.let(Words::plain) ?: words("nights_no_plot"), plot != null)
    }

    /** Where the panel opens: on the pick last focused (TV) or chosen, else the first. */
    fun startIndex(picks: List<Pick>, focusedId: String?): Int = picks.indexOfFirst { it.id == focusedId }.coerceAtLeast(0)

    /** The plots for [items] (the spoiler-safe picks), each through the app's own [plotOf]. */
    fun plotsOf(items: List<MediaItem>, plotOf: (MediaItem) -> String?): List<String?> = items.map(plotOf)
}
