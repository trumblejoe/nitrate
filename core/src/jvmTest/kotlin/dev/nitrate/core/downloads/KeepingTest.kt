package dev.nitrate.core.downloads

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.partners.KeepUp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepingTest {
    private val now = 100L * 24 * 3_600_000

    private fun ep(series: String, n: Int, played: Boolean = false, lastPlayed: Long? = null, runtimeMs: Long = 45 * 60_000L) = MediaItem(
        id = "$series-e$n", name = "Episode $n", kind = ItemKind.EPISODE, seriesId = series, seriesName = series.uppercase(),
        seasonNumber = 1, indexNumber = n, runtimeMs = runtimeMs, user = UserState(played = played, lastPlayedMs = lastPlayed),
    )

    private fun rec(item: MediaItem, kept: String?, bytes: Long = 500_000_000, played: Boolean = false, positionMs: Long = 0, pending: Boolean = false, trip: String? = null) =
        DownloadRecord(item.id, "s", "u", item.copy(user = item.user.copy(played = played, positionMs = positionMs)), DownloadQuality.LOW, state = DownloadState.COMPLETED,
            totalBytes = bytes, auto = kept != null, keptFor = kept, pendingSync = pending, tripId = trip)

    private fun show(key: String, vararg items: MediaItem, chosen: Boolean = false, deleteWatched: Boolean = true) =
        KeepSource(Keeping.showKey(key), KeepKind.SHOW, key, items.toList(), DownloadQuality.LOW, hevc = false, chosen = chosen, deleteWatched = deleteWatched)

    @Test fun `next episodes count those played here and skip ahead of the last watched`() {
        val eps = listOf(ep("a", 1, played = true), ep("a", 2), ep("a", 3), ep("a", 4), ep("a", 5))
        assertEquals(listOf("a-e3", "a-e4"), Keeping.nextEpisodes(eps, playedHere = setOf("a-e2"), count = 2).map { it.id })
    }

    @Test fun `followed shows are the ones played within thirty days, newest first, skipped ones left out`() {
        val day = 24 * 3_600_000L
        val recent = listOf(
            ep("old", 1, lastPlayed = now - 40 * day),
            ep("b", 2, lastPlayed = now - 2 * day),
            ep("a", 3, lastPlayed = now - day),
            ep("a", 2, lastPlayed = now - 5 * day),
            ep("skip", 1, lastPlayed = now),
            MediaItem(id = "film", name = "Film", kind = ItemKind.MOVIE, user = UserState(lastPlayedMs = now)),
        )
        assertEquals(listOf("a", "b"), Keeping.followedShows(recent, now, excluded = setOf("skip")).map { it.first })
    }

    @Test fun `a watched kept episode goes, the next one comes, and nothing the user downloaded is touched`() {
        val e1 = ep("a", 1); val e2 = ep("a", 2); val e3 = ep("a", 3)
        val manual = rec(ep("m", 1), kept = null)
        val plan = Keeping.plan(listOf(show("a", e2, e3)), listOf(rec(e1, "show:a", played = true), rec(e2, "show:a"), manual), limitBytes = Long.MAX_VALUE)
        assertEquals(listOf("a-e1"), plan.remove.map { it.itemId })
        assertEquals(listOf("a-e3"), plan.queue.map { it.first.id })
    }

    @Test fun `unsent watch state, a started part and trip downloads are never let go`() {
        val records = listOf(
            rec(ep("a", 1), "show:a", played = true, pending = true),
            rec(ep("a", 2), "show:a", positionMs = 60_000),
            rec(ep("a", 3), null, trip = "t1"),
            rec(ep("a", 4), "group:g:a").copy(groupPendingId = "g", groupPlayed = true),
        )
        assertTrue(Keeping.plan(emptyList(), records, Long.MAX_VALUE).remove.isEmpty())
    }

    @Test fun `a show that keeps watched ones holds on to them`() {
        val e1 = ep("a", 1); val e2 = ep("a", 2)
        val plan = Keeping.plan(listOf(show("a", e2, chosen = true, deleteWatched = false)), listOf(rec(e1, "show:a", played = true)), Long.MAX_VALUE)
        assertTrue(plan.remove.isEmpty())
    }

    @Test fun `room is shared in turns, chosen shows first, and a source never skips ahead`() {
        // Each LOW episode of 45 min is about 0.4 GB at 1.2 Mbps; make room for three.
        val per = Keeping.estimate(ep("x", 1), DownloadQuality.LOW, false)
        val a = show("a", ep("a", 1), ep("a", 2), ep("a", 3))
        val b = show("b", ep("b", 1, runtimeMs = 200 * 60_000L), ep("b", 2))
        val chosen = show("c", ep("c", 1), chosen = true)
        val plan = Keeping.plan(listOf(a, b, chosen), emptyList(), limitBytes = per * 3)
        // c first (chosen), then a's first; b's long first doesn't fit, so b stops there; then a's second.
        assertEquals(listOf("c-e1", "a-e1", "a-e2"), plan.queue.map { it.first.id })
        assertEquals(2, plan.heldBack["show:b"])
        assertEquals(1, plan.heldBack["show:a"])
    }

    @Test fun `downloads staying count against the room`() {
        val per = Keeping.estimate(ep("x", 1), DownloadQuality.LOW, false)
        val e1 = ep("a", 1); val e2 = ep("a", 2)
        val plan = Keeping.plan(listOf(show("a", e1, e2)), listOf(rec(e1, "show:a", bytes = per)), limitBytes = per + per / 2)
        assertTrue(plan.queue.isEmpty())
        assertEquals(1, plan.heldBack["show:a"])
    }

    @Test fun `a part kept for two sources is fetched once and stays while either wants it`() {
        val e1 = ep("a", 1)
        val group = KeepSource(Keeping.groupKey("g", "a"), KeepKind.GROUP, "A", listOf(e1), DownloadQuality.LOW, false, groupId = "g")
        val plan = Keeping.plan(listOf(show("a", e1), group), emptyList(), Long.MAX_VALUE)
        assertEquals(1, plan.queue.size)
        val stays = Keeping.plan(listOf(group), listOf(rec(e1, "show:a")), Long.MAX_VALUE)
        assertTrue(stays.remove.isEmpty())
    }

    @Test fun `a group's next parts follow its own record`() {
        val k = KeepUp("a", order = listOf("1", "2", "3", "4"), mine = setOf("1", "2", "3"), progress = emptyList(), own = mapOf("g" to setOf("1")))
        assertEquals(listOf("2", "3"), Keeping.groupNext(k, "g", 2))
        assertEquals(listOf("4"), Keeping.groupNext(k, "other", 2))
    }
}
