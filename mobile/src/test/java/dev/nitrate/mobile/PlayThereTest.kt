package dev.nitrate.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.nitrate.android.playlists.PlaylistPlaying
import dev.nitrate.android.remote.PlayThere
import dev.nitrate.android.remote.RemoteControlHub
import dev.nitrate.core.MediaServer
import dev.nitrate.core.admin.ServerSession
import dev.nitrate.core.events.ServerEvent
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.PlayStop
import dev.nitrate.core.model.RemoteUserData
import dev.nitrate.core.model.UserState
import dev.nitrate.core.partners.PlayOrigin
import dev.nitrate.core.playlists.PlaylistRuns
import dev.nitrate.core.remote.RemotePrompt
import dev.nitrate.core.remote.RemoteSitting
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** A playlist's or rewatch's title sent to another device counts for it there, whatever app that device runs. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlayThereTest {
    private val now = 1_800_000_000_000L
    private val run = PlaylistRuns.rewatch("series-1")
    private val done = mutableListOf<String>()
    private val stops = MutableSharedFlow<PlayStop>(extraBufferCapacity = 4)
    private val heard = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 16)

    private fun episode(n: Int) = MediaItem("s1e$n", "Episode $n", ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonId = "season-1", seasonNumber = 1, indexNumber = n)

    private val server = object : MediaServer by FakeServer() {
        override val userId = "user-1"
        override suspend fun controllableSessions() = listOf(
            ServerSession("tv", "Joe", "Nitrate", "Living room TV", "tv-1", null, null, false, null, null, null, true, true, userId = "user-1"),
            ServerSession("web", "Joe", "Jellyfin Web", "Firefox", "web-1", episode(1), 0, false, null, null, null, true, true, userId = "user-1"),
        )
        override suspend fun sendMessage(sessionId: String, header: String, text: String) { done += "say $sessionId $header $text" }
        override suspend fun playOn(sessionId: String, itemIds: List<String>, startMs: Long, audioIndex: Int?, subtitleIndex: Int?, mediaSourceId: String?) { done += "play $sessionId ${itemIds.single()} $startMs" }
        override suspend fun sittingElsewhere(itemId: String, playlistId: String, before: UserState): Boolean { done += "sitting $itemId $playlistId ${before.played}"; return true }
        override suspend fun groupPlayElsewhere(itemId: String, groupId: String, present: List<String>, before: UserState): Boolean { done += "group $itemId $groupId $present ${before.played}"; return true }
        override suspend fun allEpisodes(seriesId: String) = (1..4).map { episode(it) }
        override suspend fun userData(itemId: String) = RemoteUserData(played = true, positionMs = 0, lastPlayedMs = null)
        override fun events() = heard
        override val playStops = stops
    }
    private val playing = PlaylistPlaying(server, null, nowMs = { now })
    private var here: String? = null
    private var answer: PlayOrigin? = null
    private var groupHere: String? = null
    private val groups = object : PlayThere.Groups {
        override fun answered(item: MediaItem) = answer.also { answer = null }
        override fun playingFor(item: MediaItem) = groupHere.takeIf { item.seriesId == "series-1" }
        override fun startMs(groupId: String, item: MediaItem) = 42_000L
        override fun holds(groupId: String, item: MediaItem) = item.seriesId == "series-1"
        override fun present(groupId: String, item: MediaItem) = if (groupId == "g2") listOf("user-2") else emptyList()
        override fun startsFor(item: MediaItem, groupId: String?, present: List<String>) { done += "starts ${item.id} $groupId $present" }
    }
    private val there: PlayThere by lazy { PlayThere(server, playing, groups) { hub } }
    private val hub: RemoteControlHub by lazy { RemoteControlHub(server, onPlay = { p, said -> there.asked(p, said, here) }) }

    @Test fun nitrateIsToldBeforeAndTheCompanionForAnyOther() = runBlocking {
        val e = episode(2).copy(playlistId = run)
        there.play("tv", e, 60_000)
        assertEquals(listOf("say tv ${RemoteSitting.HEADER} ${RemoteSitting.encode(RemoteSitting("s1e2", run, showId = "series-1"))}", "play tv s1e2 60000"), done)
        done.clear()
        there.play("web", episode(1).copy(playlistId = run), 0)
        assertEquals(listOf("play web s1e1 0", "sitting s1e1 $run true"), done)
        done.clear()
        // The next one picked on that device's remote goes on with it; a film doesn't belong to it.
        there.play("web", episode(2), 0, alongside = true)
        assertEquals(listOf("play web s1e2 0", "sitting s1e2 $run true"), done)
        done.clear()
        there.play("web", MediaItem("m1", "Nitrate", ItemKind.MOVIE), 5_000, alongside = true)
        assertEquals(listOf("play web m1 5000"), done)
        done.clear()
        // On its own: nothing to say.
        there.play("tv", episode(2), 0)
        assertEquals(listOf("play tv s1e2 0"), done)
    }

    @Test fun aGroupsPlayStaysTheGroups() = runBlocking {
        val e = episode(2).copy(watchGroupId = "g1", playlistId = "p1")
        assertEquals(42_000, there.startMs(e))
        there.play("tv", e, 42_000)
        assertEquals(RemoteSitting("s1e2", showId = "series-1", groupId = "g1"), RemoteSitting.decode(done.first().substringAfter("${RemoteSitting.HEADER} ")))
        done.clear()
        there.play("web", episode(1).copy(watchGroupId = "g1"), 0)
        there.play("web", episode(2), 0, alongside = true)
        assertEquals(listOf("play web s1e1 0", "group s1e1 g1 [] true", "play web s1e2 42000", "group s1e2 g1 [] true"), done)
        done.clear()
        // The guard's answer decides: in the same room with another group, or on their own.
        answer = PlayOrigin.GroupCard("g2")
        there.play("web", episode(1), 0)
        answer = PlayOrigin.ForMyself
        there.play("web", e, 0)
        assertEquals(listOf("play web s1e1 0", "group s1e1 g2 [user-2] true", "play web s1e2 0"), done)
        // What plays here goes on elsewhere as the group's.
        groupHere = "g1"
        assertEquals("g1", there.asPlaying(episode(3))?.watchGroupId)
        assertNull(there.asPlaying(MediaItem("m1", "Nitrate", ItemKind.MOVIE)))
        done.clear()
        // And here, asked for by a phone: for the group it says, that of what plays here, or none.
        val play = ServerEvent.Play(listOf("s1e2"), 7_000, "PlayNow", null, null)
        assertEquals(7_000L, there.asked(play, RemoteSitting("s1e2", showId = "series-1", groupId = "g2", present = listOf("user-2")), null).startMs)
        assertEquals(42_000L, there.asked(play, RemoteSitting("s1e2", showId = "series-1", alongside = true), "s1e1").startMs)
        assertEquals(7_000L, there.asked(play, null, "s1e1").startMs)
        assertEquals(listOf("starts s1e2 g2 [user-2]", "starts s1e2 g1 []", "starts s1e2 null []"), done)
    }

    @Test fun whatIsAskedForHereCountsForWhatWasSaid() = runBlocking {
        assertTrue(playing.startRewatch("series-1"))
        hub.start()
        val passedOn = mutableListOf<ServerEvent>()
        val watching = CoroutineScope(Dispatchers.Main.immediate).launch(start = CoroutineStart.UNDISPATCHED) { hub.events.collect { passedOn += it } }
        suspend fun hear(id: String, said: RemoteSitting?) {
            said?.let { heard.emit(ServerEvent.General("DisplayMessage", mapOf("Header" to RemoteSitting.HEADER, "Text" to RemoteSitting.encode(it)))) }
            heard.emit(ServerEvent.Play(listOf(id), 7_000, "PlayNow", null, null))
            ShadowLooper.idleMainLooper()
        }
        hear("s1e1", RemoteSitting("s1e1", run))
        assertEquals(run, playing.startingFrom("s1e1"))
        assertEquals("the next one rolls on in it", "s1e2", playing.contextOf(episode(1))?.next?.id)
        // Picked on the remote while that plays: the same rewatch, from where it left that episode.
        here = "s1e1"
        hear("s1e3", RemoteSitting("s1e3", alongside = true))
        assertEquals(run, playing.startingFrom("s1e3"))
        assertEquals(listOf<Long?>(7_000, 0), passedOn.map { (it as ServerEvent.Play).startMs })
        // Asked for on its own afterwards, or with word of another title: the user's own.
        hear("s1e3", null)
        assertNull(playing.startingFrom("s1e3"))
        hear("s1e4", RemoteSitting("s1e2", run))
        assertNull(playing.startingFrom("s1e4"))
        assertTrue(RemotePrompt.isOurs(RemoteSitting.HEADER))
        watching.cancel()
        hub.stop()
    }

    @Test fun handingOverWaitsForThisPlayersStop() = runBlocking {
        val order = mutableListOf<String>()
        there.handOver(episode(1)) {
            order += "closed"
            launch { kotlinx.coroutines.delay(50); order += "stopped"; stops.emit(PlayStop("s1e1", 1_000, forGroup = false, recordedByServer = true)) }
        }
        assertEquals(listOf("closed", "stopped"), order)
    }
}
