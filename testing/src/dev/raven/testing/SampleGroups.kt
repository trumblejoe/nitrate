package dev.raven.testing

import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.UserState
import dev.raven.core.partners.GroupTitle
import dev.raven.core.partners.IncomingRequest
import dev.raven.core.partners.KeepUp
import dev.raven.core.partners.PartnerProgress
import dev.raven.core.partners.PartnersInfo
import dev.raven.core.partners.TogetherRow
import dev.raven.core.partners.WatchGroup
import dev.raven.core.partners.WatchParty
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowStyle
import dev.raven.core.writing.UserRef

/**
 * Several watch groups at once: Will's "Sci-Fi Shows" waiting for Will, Suzy and Kim's (not named) with a
 * part 24 minutes from its end, and "Sunday Night Movies" of two titles, watching live today. The row
 * holds them the way Home loads it, the live one last.
 */
class SampleGroups(invited: Boolean = false) {
    private val now = System.currentTimeMillis()
    private fun people(vararg names: String) = names.map { UserRef("u-$it", it) }
    private fun part(show: String, name: String, n: Int, group: String? = null, positionMs: Long = 0) = MediaItem(
        "$show-e$n", "Part $n", ItemKind.EPISODE, seriesId = show, seriesName = name, seasonNumber = 1, indexNumber = n,
        runtimeMs = 40 * 60_000L, watchGroupId = group, user = UserState(positionMs = positionMs), overview = "The booth has been dark for a year.",
    )

    private val titles = listOf(GroupTitle("series-1", "The Night Reel"), GroupTitle("series-4", "Second Feature"))
    private val live = WatchParty("movies~series-1", now + 60_000L, now + 60_000L)
    private val movies = WatchGroup("movies~series-1", "series-1", "The Night Reel", people("Will", "Kim"), 0, party = live, groupTitles = titles, name = "Sunday Night Movies")
    private val feature = movies.copy(id = "movies~series-4", seriesId = "series-4", seriesName = "Second Feature", party = null)
    private val both = WatchGroup("both", "series-2", "Harbour Lights", people("Suzy", "Kim"), 0)
    private val scifi = WatchGroup("scifi", "series-3", "Far Signal", people("Will"), 0, name = "Sci-Fi Shows")

    val info = PartnersInfo(
        listOf(scifi, both, movies, feature),
        if (invited) listOf(IncomingRequest("rq1", "u-Jane", "Jane", "series-5", "Paper Moons", "horror", listOf("Jane", "Tom"), 0, groupName = "Horror Club")) else emptyList(), emptyList(),
    )

    private fun stand(g: WatchGroup, mine: Int, vararg theirs: Int) = g.seriesId to KeepUp.of(
        g.seriesId, (1..6).map { part(g.seriesId, g.seriesName, it) },
        g.others.zip(theirs.toList()).map { (p, n) -> PartnerProgress(g.id, p.id, p.name, (1..n).map { "${g.seriesId}-e$it" }.toSet(), null, null) },
    ).copy(own = mapOf(g.id to (1..mine).map { "${g.seriesId}-e$it" }.toSet()))

    val standings = mapOf(stand(scifi, 3, 1), stand(both, 1, 1, 1), stand(movies, 2, 3, 1), stand(feature, 0, 0, 0))

    /** [row] with Will's group on a break in a playlist, 28 days of it left. */
    fun resting(style: RowStyle = RowStyle.WIDE) = row(style).let { r ->
        val note = dev.raven.core.model.BreakNote(now + 28 * 86_400_000L - 60_000L, next = dev.raven.core.words.Words.plain("Far Signal: The Return"))
        r.copy(items = listOf(MediaItem("series-3", "Far Signal in Release Order", ItemKind.PLAYLIST, watchGroupId = "scifi", onBreak = note)) + r.items.drop(1))
    }

    fun row(style: RowStyle = RowStyle.WIDE) = MediaRow(
        TogetherRow.KEY, TogetherRow.TITLE,
        listOf(part("series-3", "Far Signal", 4, "scifi"), part("series-2", "Harbour Lights", 2, "both", 16 * 60_000L), part("series-1", "The Night Reel", 3, movies.id), part("series-4", "Second Feature", 1, feature.id)) +
            (if (info.incoming.isEmpty()) emptyList() else listOf(MediaItem("series-5", "Paper Moons", ItemKind.SERIES))) + TogetherRow.start,
        RowDisplay(style),
    )
}
