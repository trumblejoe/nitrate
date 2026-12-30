package dev.raven.mobile

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.raven.android.playlists.PlaylistPlaying
import dev.raven.android.storage.DataCache
import dev.raven.core.MediaServer
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.testing.FakeServer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Playlists keep their own record, apart from the user's own: a playlist is watched through only by
 * sittings started from it (never guessed from what was played), its place moves only by those, and
 * Home's playlists under way read only the records and the playlists' kept contents.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlaylistPlayingTest {
    private val day = 24 * 60 * 60_000L
    private val now = 1_800_000_000_000L
    private val asked = mutableListOf<String>()
    private val fake = FakeServer()
    private val kept = mutableListOf<String>()
    private val stops = kotlinx.coroutines.flow.MutableSharedFlow<dev.raven.core.model.PlayStop>(extraBufferCapacity = 4)

    private fun episode(s: Int, n: Int, playedDaysAgo: Int?) = MediaItem(
        "s${s}e$n", "Episode $n", ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonId = "season-$s", seasonNumber = s, indexNumber = n,
    ).let { e -> if (playedDaysAgo == null) e else e.copy(user = e.user.copy(played = true, lastPlayedMs = now - playedDaysAgo * day)) }

    private val server = object : MediaServer by fake {
        override suspend fun playlists(): List<MediaItem> { asked += "playlists"; return (1..20).map { MediaItem("p$it", "Playlist $it", ItemKind.PLAYLIST) } }
        override suspend fun playlistItems(playlistId: String): List<MediaItem> {
            asked += "items:$playlistId"
            return if (playlistId == "p1") listOf(MediaItem("m1", "Raven", ItemKind.MOVIE), MediaItem("series-1", "The Night Reel", ItemKind.SERIES)) else emptyList()
        }
        override suspend fun allEpisodes(seriesId: String): List<MediaItem> { asked += "episodes:$seriesId"; return (1..4).map { episode(1, it, null) } }
        override suspend fun recentlyPlayed(limit: Int): List<MediaItem> { asked += "recent"; return listOf(episode(1, 2, 1), episode(1, 1, 3)) }
        override suspend fun cardsFor(ids: List<String>): List<MediaItem> { asked += "names"; return ids.map { MediaItem(it, "Marathon", ItemKind.PLAYLIST) } }
        override suspend fun userData(itemId: String) = dev.raven.core.model.RemoteUserData(played = false, positionMs = 0, lastPlayedMs = null)
        override suspend fun keepOwnState(itemId: String, playlistId: String, before: dev.raven.core.model.UserState) { kept += itemId }
        override val playStops = stops
    }


    @Test
    fun watchingOnYourOwnNeverPutsAPlaylistInTheRow() = runBlocking {
        // S1 E1 and E2 (in p1, as part of a whole show) watched on their own: p1 isn't being watched.
        val playing = PlaylistPlaying(server, DataCache(ApplicationProvider.getApplicationContext<Context>()), nowMs = { now })
        assertEquals(emptyList<Any>(), playing.cards())
        // Nothing asked of the server to know it: the row reads only the playlists' own records.
        assertEquals(emptyList<String>(), asked)
    }

    /** On a channel: the Companion is told once as it plays, it's no playlist's, and played from its own page it's the user's own. */
    @Test
    fun whatAChannelPlaysIsSaidOnceAndIsNoPlaylists() = runBlocking {
        val playing = PlaylistPlaying(server, null, nowMs = { now })
        playing.startedFrom("p1", "s1e1")
        fun on(channel: String, item: String) = playing.startedOnChannel(dev.raven.core.channels.ChannelPlaying(channel, 0, item))
        on("c1", "s1e1")
        assertEquals(null, playing.contextOf(episode(1, 1, null)))
        assertEquals(null, playing.contextOf(episode(1, 1, null)))
        assertEquals(listOf("s1e1"), fake.onChannels.map { it.first })
        assertEquals(listOf("c1"), fake.onWhichChannel)
        on("c1", "s1e2")
        playing.playsOnItsOwn("s1e2")
        playing.contextOf(episode(1, 2, null))
        assertEquals(listOf("s1e1"), fake.onChannels.map { it.first })
        // Another channel tuned in to: what the last one had left is dropped.
        on("c1", "m1")
        on("c2", "s1e3")
        playing.contextOf(MediaItem("m1", "Raven", ItemKind.MOVIE))
        assertEquals(1, fake.onChannels.size)
        assertEquals(emptyList<String>(), kept)
    }

    /** What follows is asked for once a program has ended, saying which: nothing is queued ahead of what was watched. */
    @Test
    fun aChannelsNextProgramIsAskedForAsTheLastOneEnds() = runBlocking {
        val playing = PlaylistPlaying(server, null, nowMs = { now })
        val first = dev.raven.core.channels.ChannelPlaying(fake.houseChannels.first().id, 0, "s1e1")
        val next = playing.nextOnChannel(first)!!
        assertEquals(listOf<Any?>(first), fake.tunedAfter)
        assertEquals(first.channelId, next.channelId)
        playing.contextOf(MediaItem(next.itemId, "Next", ItemKind.EPISODE))
        assertEquals(listOf(next.itemId), fake.onChannels.map { it.first })
    }

    @Test
    fun aSittingPutsItsPlaylistInTheRowAndItsCardOpensThePlaylist() = runBlocking {
        val playing = PlaylistPlaying(server, null, nowMs = { now })
        val following = launch(kotlinx.coroutines.Dispatchers.Unconfined) { playing.followStops() }
        playing.startedFrom("p1", "s1e2")
        playing.contextOf(episode(1, 2, null))
        stops.emit(dev.raven.core.model.PlayStop("s1e2", 1_200_000, forGroup = false))
        kotlinx.coroutines.delay(50)
        val card = playing.cards().single()
        // Carries on where the sitting left it, standing for p1: opening it opens p1 there.
        assertEquals("s1e2", card.id)
        assertEquals("p1", card.playlistId)
        assertTrue(card.playlistCard)
        assertEquals("Marathon", card.playlistName)
        asked.clear()
        // Every reload after that: nothing asked of the server (records, and contents kept).
        repeat(3) { playing.cards() }
        assertEquals(emptyList<String>(), asked)
        following.cancel()
    }

    /** The same show on two watchlists: each its own place, moved on only by plays from it; never the user's own, a rewatch's or a playlist's. */
    @Test
    fun eachWatchlistKeepsItsOwnPlace() = runBlocking {
        val timed = object : MediaServer by server {
            override suspend fun allEpisodes(seriesId: String) = server.allEpisodes(seriesId).map { it.copy(runtimeMs = 1_250_000) }
        }
        val playing = PlaylistPlaying(timed, null, nowMs = { now })
        val following = launch(kotlinx.coroutines.Dispatchers.Unconfined) { playing.followStops() }
        val show = dev.raven.core.playlists.WatchlistTitle("series-1", ItemKind.SERIES, "The Night Reel")
        val order = dev.raven.core.playlists.WatchlistTitle("p1", ItemKind.PLAYLIST, "Marathon")
        val mornings = dev.raven.core.playlists.Watchlist("mornings1", "Mornings", listOf(show, order))
        val evenings = dev.raven.core.playlists.Watchlist("evenings1", "Evenings", listOf(show))
        val run = mornings.run(show)
        // Put on one from its third episode, on the other from the first (made by itself).
        playing.startOnList(run, "s1e3")
        suspend fun cards() = playing.listCards(listOf(mornings, evenings)).associateBy { it.playlistId }
        assertEquals("s1e3", cards()[run]?.id)
        assertEquals("s1e1", cards()[evenings.run(show)]?.id)
        // The playlist is one card, said by name, with how far through it is.
        val set = cards()[mornings.run(order)]!!
        assertEquals(listOf("m1", "Marathon", 1, 5), listOf(set.id, set.playlistName, set.playlistPlace?.at, set.playlistPlace?.of))
        assertTrue(set.opensPlaylist && !cards()[run]!!.opensPlaylist)

        // Played from the mornings: only its place moves on.
        playing.startedFrom(run, "s1e3")
        assertEquals("s1e4", playing.contextOf(episode(1, 3, null))!!.next?.id)
        assertEquals(listOf("s1e3"), kept)
        stops.emit(dev.raven.core.model.PlayStop("s1e3", 1_200_000, forGroup = false))
        kotlinx.coroutines.delay(50)
        assertEquals("s1e4", cards()[run]?.id)
        assertEquals("s1e1", cards()[evenings.run(show)]?.id)
        assertEquals("the user's own row never has them", emptyList<Any>(), playing.cards())
        assertEquals(null, playing.rewatchOf("series-1"))

        // Finished: off Home, still on its list, and may be started again.
        playing.markIn(run, episode(1, 4, null), watched = true)
        assertEquals(null, cards()[run])
        assertEquals("watchlist_finished", playing.placeOnList(run)?.key)
        playing.startOnList(run)
        assertEquals("s1e1", cards()[run]?.id)

        // Taken off while it plays: what's playing doesn't bring it back.
        playing.startedFrom(run, "s1e1")
        playing.contextOf(episode(1, 1, null))
        playing.takenOff(run)
        stops.emit(dev.raven.core.model.PlayStop("s1e1", 1_200_000, forGroup = false))
        kotlinx.coroutines.delay(50)
        assertTrue(playing.loadRecords().none { it.playlistId == run })
        following.cancel()
    }

    /** A show watched again: a record of its own, on Home as its next episode, moved by plays and marks, gone once it's over or stopped. */
    @Test
    fun aRewatchKeepsItsOwnPlaceAndEndsByItself() = runBlocking {
        val timed = object : MediaServer by server {
            override suspend fun allEpisodes(seriesId: String) = server.allEpisodes(seriesId).map { it.copy(runtimeMs = 1_250_000) }
        }
        val playing = PlaylistPlaying(timed, null, nowMs = { now })
        val following = launch(kotlinx.coroutines.Dispatchers.Unconfined) { playing.followStops() }
        val run = dev.raven.core.playlists.PlaylistRuns.rewatch("series-1")
        // Nothing until it's started: a play tagged with it is the user's own.
        playing.startedFrom(run, "s1e1")
        assertEquals(null, playing.contextOf(episode(1, 1, null)))
        assertEquals(emptyList<String>(), kept)

        assertTrue(playing.startRewatch("series-1"))
        assertEquals(run, playing.viewingOf("series-1", null, null))
        val card = playing.cards().single()
        assertEquals("s1e1", card.id)
        assertTrue(card.isRewatch && card.playlistCard)

        // Played from it: the rewatch says what follows, and moves on.
        playing.startedFrom(run, "s1e1")
        val ctx = playing.contextOf(episode(1, 1, 3))!!
        assertEquals("s1e2", ctx.next?.id)
        assertEquals(null, ctx.name)
        assertEquals(listOf("s1e1"), kept)
        stops.emit(dev.raven.core.model.PlayStop("s1e1", 1_200_000, forGroup = false))
        kotlinx.coroutines.delay(50)
        assertEquals("s1e2", playing.nextInRewatch("series-1")?.id)

        // Marked ahead, and back again; the user's own marks are never asked for.
        playing.markIn(run, episode(1, 3, 1), watched = true)
        assertEquals("s1e4", playing.nextInRewatch("series-1")?.id)
        playing.markIn(run, episode(1, 2, 1), watched = false)
        assertEquals("s1e2", playing.nextInRewatch("series-1")?.id)

        // Looked at as the user's own: the page opens that way until switched back.
        playing.showAs("series-1", rewatch = false)
        assertEquals(null, playing.viewingOf("series-1", null, null))

        // Never one of the evening's playlists.
        assertEquals(emptyList<Any>(), playing.underWay())

        playing.markIn(run, episode(1, 4, 1), watched = true)
        assertEquals("over after the last episode", null, playing.rewatchOf("series-1"))
        assertEquals(emptyList<Any>(), playing.cards())

        // Stopped while it's playing: what's playing doesn't bring it back.
        playing.startRewatch("series-1", "s1e2")
        playing.startedFrom(run, "s1e2")
        playing.contextOf(episode(1, 2, 1))
        playing.stopRewatch("series-1")
        stops.emit(dev.raven.core.model.PlayStop("s1e2", 1_200_000, forGroup = false))
        kotlinx.coroutines.delay(50)
        assertEquals(null, playing.rewatchOf("series-1"))
        following.cancel()
    }

    /** The Playlists page, a day later: a playlist that hasn't changed isn't read again; one that has is, and so is one holding a whole show. */
    @Test
    fun onlyPlaylistsThatChangedAreReadAgain() = runBlocking {
        var clock = now
        val films = object : MediaServer by server {
            override suspend fun playlistItems(playlistId: String): List<MediaItem> =
                if (playlistId == "p1") server.playlistItems("p1") else { asked += "items:$playlistId"; listOf(MediaItem("m-$playlistId", "Film", ItemKind.MOVIE)) }
        }
        val ids = listOf("p1", "p2", "p3")
        val playing = PlaylistPlaying(films, null, nowMs = { clock })
        suspend fun read(versions: Map<String, String>): List<String> {
            asked.clear()
            // What's kept comes first; the last answer needed is the one after everything was read.
            val job = launch(kotlinx.coroutines.Dispatchers.Unconfined) { playing.contentsOf(ids, versions).collect {} }
            kotlinx.coroutines.delay(50)
            job.cancel()
            return asked.filter { it.startsWith("items:") }.sorted()
        }
        assertEquals(listOf("items:p1", "items:p2", "items:p3"), read(mapOf("p1" to "a", "p2" to "a", "p3" to "a")))
        clock += day
        assertEquals(listOf("items:p1", "items:p3"), read(mapOf("p1" to "a", "p2" to "a", "p3" to "b")))
        clock += 8 * day
        assertEquals("a week at most", ids.map { "items:$it" }, read(mapOf("p1" to "a", "p2" to "a", "p3" to "b")))
    }

    /** The Playlists page opens with the list as it was last shown, while the server is still answering, then shows the server's. */
    @Test
    fun theListOpensAsItWasKept() = runBlocking {
        val dispatcher = kotlinx.coroutines.Dispatchers.Unconfined
        kotlinx.coroutines.Dispatchers.setMain(dispatcher)
        try {
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            var names = listOf("Halloween", "Rainy day")
            var wait = false
            val lists = object : MediaServer by fake {
                override val currentAccountKey = "kept-list"
                override suspend fun libraryPage(library: MediaItem, sort: dev.raven.core.LibrarySort, startIndex: Int, limit: Int, includeTags: Boolean): Pair<List<MediaItem>, Int> {
                    if (wait) gate.await()
                    return names.map { MediaItem(it, it, ItemKind.PLAYLIST) } to names.size
                }
            }
            val library = MediaItem("lib", "Playlists", ItemKind.LIBRARY, collection = dev.raven.core.model.CollectionKind.PLAYLISTS)
            val cache = DataCache(ApplicationProvider.getApplicationContext<Context>())
            fun page() = dev.raven.android.viewmodel.LibraryGridViewModel(lists, library, dev.raven.core.LibrarySort.NAME, kept = cache)
            suspend fun shows(vm: dev.raven.android.viewmodel.LibraryGridViewModel, expected: List<String>) =
                kotlinx.coroutines.withTimeout(5_000) { vm.state.first { s -> s.complete && s.items.map { it.name } == expected } }
            shows(page(), names)
            // Kept just after it's shown.
            kotlinx.coroutines.withTimeout(5_000) { cache.kept.first { it > 0 } }
            wait = true
            val again = page()
            shows(again, listOf("Halloween", "Rainy day"))
            names = listOf("Halloween", "Road trip")
            gate.complete(Unit)
            shows(again, listOf("Halloween", "Road trip"))
            Unit
        } finally {
            kotlinx.coroutines.Dispatchers.resetMain()
        }
    }

    /** On its broadcast schedule: on Home with what is due, else when the next one is, in the order titles come round, playback stopping at one not out yet; stopped, with nothing watched at the user's own pace, that carries on from there. */
    @Test
    fun aPlaylistOnItsBroadcastScheduleGoesByItsDates() = runBlocking {
        var clock = now
        val first = now / day
        val playing = PlaylistPlaying(dated, null, nowMs = { clock })
        playing.follow("p1", 2027)
        assertEquals("on its first night", listOf(run to "s1e1"), playing.cards().map { it.playlistId to it.id })
        assertEquals(listOf("s1e1", "m1", "s1e2", "s1e3", "s1e4"), playing.inOrder(run).map { it.id })
        playing.startedFrom(run, "s1e1")
        assertEquals("the next is a week off", null, playing.contextOf(episode(1, 1, null))!!.next)
        playing.markUpTo(run, "s1e1", true)
        playing.stoppedOffline(run, "s1e1", 1_200_000, 1_200_000, played = true)
        assertEquals("nothing due: only in Coming up and on its page", emptyList<Any>(), playing.cards())
        assertEquals("looked at again once the day turns", (first + 1) * day, playing.underWayOnHome().keepUntilMs)
        clock = now + 14 * day
        assertTrue(playing.cards().single().playsNow)
        assertEquals("two waiting: the earlier first", "m1", playing.cards().single().id)
        assertEquals("the coming month", listOf("s1e2", "s1e3", "s1e4"), playing.comingRound(first + 14, 28).single().items.map { it.second.id })
        // Stopped, with nothing watched at their own pace: that carries on from there, in the playlist's own order.
        playing.follow("p1", null)
        assertEquals(null, playing.scheduleOf(run))
        assertEquals(setOf("s1e1"), playing.entries("p1").filter { it.user.played }.map { it.id }.toSet())
        assertEquals("m1", playing.inOrder("p1").first().id)
        // Begun again, the schedule stays as it was chosen.
        playing.follow("p1", 2027)
        playing.reset(run)
        assertEquals(2027, playing.startYearOf(run))
    }

    private val run = dev.raven.core.playlists.PlaylistRuns.broadcast("p1")

    /** One title a week from today; the film came out between the first two episodes. */
    private val dated = object : MediaServer by server {
        override suspend fun broadcastSchedule(titleId: String, startYear: Int) = dev.raven.core.playlists.BroadcastSchedule(
            titleId, startYear, listOf("s1e1", "m1", "s1e2", "s1e3", "s1e4").mapIndexed { i, id -> dev.raven.core.playlists.BroadcastPart(id, now / day + i * 7) },
        )
        override suspend fun titleItems(titleId: String) = server.playlistItems(titleId).filter { it.kind != ItemKind.SERIES } + server.allEpisodes("series-1")
    }

    /** The playlists' cards in Home's Continue Watching and Next Up. */
    private suspend fun PlaylistPlaying.cards() = underWayOnHome().places.map { it.card }

    private suspend fun PlaylistPlaying.seen(id: String) = entries(id).filter { it.user.played }.map { it.id }.toSet()

    /** Both ways at once: each has its own progress and its own card, whichever is watched. */
    @Test
    fun aPlaylistIsWatchedAtOnesOwnPaceAndOnItsScheduleSideBySide() = runBlocking {
        val playing = PlaylistPlaying(dated, null, nowMs = { now })
        playing.startedFrom("p1", "s1e2")
        playing.markUpTo("p1", "s1e2", true)
        playing.stoppedOffline("p1", "s1e2", 1_200_000, 1_200_000, played = true)
        playing.follow("p1", 2027)
        assertEquals("begun fresh", emptySet<String>(), playing.seen(run))
        assertEquals("own pace as it was", setOf("m1", "s1e1", "s1e2"), playing.seen("p1"))
        assertEquals(listOf(run to "s1e1", "p1" to "s1e3"), playing.cards().map { it.playlistId to it.id })
        // Watched on the schedule: only that moves on; what follows stays on it.
        playing.stoppedOffline(run, "s1e1", 1_200_000, 1_200_000, played = true)
        assertEquals(setOf("s1e1"), playing.seen(run))
        assertEquals(setOf("m1", "s1e1", "s1e2"), playing.seen("p1"))
        assertEquals("up to date on the schedule: only the own pace's", listOf("p1" to "s1e3"), playing.cards().map { it.playlistId to it.id })
        // Stopped: the own pace keeps its own; started again, it's fresh.
        playing.follow("p1", null)
        assertEquals(setOf("m1", "s1e1", "s1e2"), playing.seen("p1"))
        assertEquals("p1", playing.currentRun("p1"))
        playing.follow("p1", 2028)
        assertEquals(emptySet<String>(), playing.seen(run))
    }

    /** Started with what was watched so far carried over; from then on each goes its own way, and another year keeps it. */
    @Test
    fun aScheduleCanStartWithWhatWasWatched() = runBlocking {
        val playing = PlaylistPlaying(dated, null, nowMs = { now })
        assertEquals("nothing to carry", false, playing.canCarryOver("p1"))
        playing.markUpTo("p1", "s1e1", true)
        assertTrue(playing.canCarryOver("p1"))
        playing.follow("p1", 2027, carry = true)
        assertEquals(setOf("m1", "s1e1"), playing.seen(run))
        playing.markUpTo("p1", "s1e4", true)
        assertEquals(setOf("m1", "s1e1"), playing.seen(run))
        playing.follow("p1", 2028)
        assertEquals("another year keeps it", setOf("m1", "s1e1"), playing.seen(run))
        assertEquals(2028, playing.followedFrom("p1"))
    }

    /** A week off after S1 E3: playback stops there, Home leaves the playlist out until it's over, and marking it watched passes it. */
    @Test
    fun aBreakStopsPlaybackAndKeepsThePlaylistOffHomeUntilItIsOver() = runBlocking {
        var clock = now
        val week = dev.raven.core.playlists.PlaylistBreak("b1", "s1e3", 1, dev.raven.core.playlists.BreakUnit.WEEK)
        val guided = object : MediaServer by server {
            override suspend fun playlistGuides() = listOf(dev.raven.core.playlists.PlaylistGuide("p1", breaks = listOf(week)))
        }
        val playing = PlaylistPlaying(guided, null, nowMs = { clock })
        playing.startedFrom("p1", "s1e2")
        assertEquals("s1e3", playing.contextOf(episode(1, 2, null))!!.next?.id)
        playing.startedFrom("p1", "s1e3")
        val there = playing.contextOf(episode(1, 3, null))!!
        assertEquals("p1", there.playlistId)
        assertEquals("nothing follows by itself", null, there.next)

        playing.markUpTo("p1", "s1e3", true)
        playing.stoppedOffline("p1", "s1e3", 1_200_000, 1_200_000, played = true)
        assertEquals(emptyList<Any>(), playing.cards())
        assertEquals("s1e4", playing.pausesOf("p1", playing.entries("p1")).now?.next?.id)
        // Marked watched: what follows is on Home at once; and not after all.
        playing.markBreak("p1", "b1", true)
        assertEquals("s1e4", playing.cards().single().id)
        playing.markBreak("p1", "b1", false)
        assertEquals(emptyList<Any>(), playing.cards())
        // Run out: back by itself, for 60 days from then.
        clock = now + 65 * day
        assertEquals("s1e4", playing.cards().single().id)
        clock = now + 68 * day
        assertEquals(emptyList<Any>(), playing.cards())
    }

    /** Played for a watch group from its playlist: the playlist's order follows, a break stops it unless the group passed it, and it's never the user's own sitting. */
    @Test
    fun aGroupsPlayFollowsThePlaylistWithoutBeingASitting() = runBlocking {
        val guided = object : MediaServer by server {
            override suspend fun playlistGuides() = listOf(dev.raven.core.playlists.PlaylistGuide("p1", breaks = listOf(dev.raven.core.playlists.PlaylistBreak("b1", "s1e3", 1))))
        }
        var group = dev.raven.core.partners.WatchGroup("g1", "p1", "Playlist 1", listOf(dev.raven.core.writing.UserRef("will", "Will")), 0)
        val playing = PlaylistPlaying(guided, null, nowMs = { now }, groups = { listOf(group) })
        // From the film into the show put in after it: the playlist's order, not the film's collection.
        playing.startedForGroup("p1", "m1", "g1")
        assertEquals("s1e1", playing.contextOf(MediaItem("m1", "Raven", ItemKind.MOVIE))!!.next?.id)
        playing.startedForGroup("p1", "s1e3", "g1")
        assertEquals("the break", null, playing.contextOf(episode(1, 3, null))!!.next)
        group = group.copy(breaksPassed = setOf("s1e3"))
        val on = playing.contextOf(episode(1, 3, null))!!.next!!
        assertEquals("the next one is the group's too", listOf("s1e4", "p1", "g1"), listOf(on.id, on.playlistId, on.watchGroupId))
        assertEquals("the user's own state isn't kept for it: the group's play does that", emptyList<String>(), kept)
        playing.playsOnItsOwn("s1e3")
        assertEquals(null, playing.contextOf(episode(1, 3, null)))
    }

    @Test
    fun onlyAPlayStartedFromAPlaylistIsASittingOfIt() = runBlocking {
        val playing = PlaylistPlaying(server, null, nowMs = { now })
        // S1 E3 is in p1, but played from Continue Watching: not a sitting, nothing guessed.
        assertEquals(null, playing.contextOf(episode(1, 3, null)))
        assertEquals(emptyList<String>(), kept)
        // Started from the playlist (its card, its page): a sitting, the user's own state kept, the next in its order.
        playing.startedFrom("p1", "s1e3")
        val ctx = playing.contextOf(episode(1, 3, null))!!
        assertEquals("s1e4", ctx.next?.id)
        assertEquals("p1", ctx.next?.playlistId)
        assertEquals(listOf("s1e3"), kept)
        // Played on its own after all: not a sitting any more.
        playing.playsOnItsOwn("s1e3")
        assertEquals(null, playing.contextOf(episode(1, 3, null)))
    }

    @Test
    fun aSittingsStopGoesToThePlaylistsOwnRecord() = runBlocking {
        val playing = PlaylistPlaying(server, null, nowMs = { now })
        val following = launch(kotlinx.coroutines.Dispatchers.Unconfined) { playing.followStops() }
        playing.startedFrom("p1", "s1e3")
        playing.contextOf(episode(1, 3, null))
        // Stopped 20 minutes in (runtime unknown here): its resume point in the playlist.
        stops.emit(dev.raven.core.model.PlayStop("s1e3", 1_200_000, forGroup = false))
        kotlinx.coroutines.delay(50)
        assertEquals(1_200_000L, playing.resumeIn("p1", "s1e3"))
        val entries = playing.entries("p1")
        assertEquals(1_200_000L, entries.first { it.id == "s1e3" }.user.positionMs)
        // A group's playback is never a playlist's.
        playing.startedFrom("p1", "s1e4")
        playing.contextOf(episode(1, 4, null))
        stops.emit(dev.raven.core.model.PlayStop("s1e4", 1_200_000, forGroup = true))
        kotlinx.coroutines.delay(50)
        assertEquals(0L, playing.resumeIn("p1", "s1e4"))
        following.cancel()
    }

    /** With the Companion, the server moved the record on as it heard the stop: the app reads it, it doesn't work it out. */
    @Test
    fun aStopTheServerRecordedIsReadBack() = runBlocking {
        val store = dev.raven.android.playlists.PlaylistRecordStore.InMemory()
        val playing = PlaylistPlaying(server, null, nowMs = { now }, records = store)
        val following = launch(kotlinx.coroutines.Dispatchers.Unconfined) { playing.followStops() }
        playing.startedFrom("p1", "s1e3")
        playing.contextOf(episode(1, 3, null))
        // As the Companion leaves it: watched to the end in the playlist.
        val before = store.get("p1") ?: dev.raven.core.playlists.PlaylistRecord("p1")
        store.put(before.copy(watched = before.watched + "s1e3", lastId = "s1e3", lastAtMs = now))
        // The app's own stop said 20 minutes in, but the server's record is what counts.
        stops.emit(dev.raven.core.model.PlayStop("s1e3", 1_200_000, forGroup = false, recordedByServer = true))
        kotlinx.coroutines.delay(50)
        assertTrue(playing.seenInPlaylists("s1e3"))
        assertEquals(0L, playing.resumeIn("p1", "s1e3"))
        following.cancel()
    }

    /** Reset: nothing watched in it, no resume points, off Home, and only that playlist's record; the user's own marks aren't touched. */
    @Test
    fun resettingStartsThePlaylistFromTheBeginning() = runBlocking {
        var setPlayed = 0
        var marked = 0
        val counting = object : MediaServer by server {
            override suspend fun setPlayed(itemId: String, played: Boolean) { setPlayed++ }
        }
        val playing = PlaylistPlaying(counting, null, nowMs = { now }, onMarked = { marked++ })
        playing.markUpTo("p1", "s1e1", watched = true)
        playing.stoppedOffline("p1", "s1e2", 1_200_000, null, played = false)
        assertEquals("s1e2", playing.cards().single().id)
        assertTrue(dev.raven.core.playlists.PlaylistPlaces.started(playing.entries("p1")))
        marked = 0
        playing.reset("p1")
        val entries = playing.entries("p1")
        assertEquals(false, dev.raven.core.playlists.PlaylistPlaces.started(entries))
        assertEquals("m1", dev.raven.core.playlists.PlaylistPlaces.nextUp(entries)?.id)
        assertEquals(0L, playing.resumeIn("p1", "s1e2"))
        assertEquals(emptyList<Any>(), playing.cards())
        assertEquals("Home is told", 1, marked)
        assertEquals(0, setPlayed)
    }

    @Test
    fun markingInThePlaylistLeavesTheUsersOwnMarks() = runBlocking {
        var setPlayed = 0
        val counting = object : MediaServer by server {
            override suspend fun setPlayed(itemId: String, played: Boolean) { setPlayed++ }
        }
        val playing = PlaylistPlaying(counting, null, nowMs = { now })
        playing.markUpTo("p1", "s1e3", watched = true)
        assertEquals(0, setPlayed)
        assertTrue(playing.entries("p1").first { it.id == "s1e3" }.user.played)
        assertTrue(playing.seenInPlaylists("s1e3"))
    }
}
