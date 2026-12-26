package dev.nitrate.android.playlists

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.playlists.PlaylistPauses
import dev.nitrate.core.playlists.PlaylistRuns

/** What the Watch Order Playlists plugin says about playlists, and where the user is with their breaks, kept up as time passes and records change. */
class PauseReader(private val playing: PlaylistPlaying?) {
    fun recommended(playlistId: String): Boolean = playing?.guides?.value?.get(PlaylistRuns.playlist(playlistId))?.recommended == true

    /** Whether the plugin keeps it: made to be watched in its order. */
    fun kept(playlistId: String): Boolean = playing?.guides?.value?.containsKey(PlaylistRuns.playlist(playlistId)) == true

    /** How many of its titles aren't in the library: 0 for anyone but an admin (the plugin tells nobody else). */
    fun missing(playlistId: String): Int = playing?.guides?.value?.get(PlaylistRuns.playlist(playlistId))?.missing ?: 0

    /** A stack's tile: the most any of its versions lacks (they share most of their titles). */
    fun missing(stack: dev.nitrate.core.playlists.PlaylistStack): Int = stack.versions.maxOfOrNull { missing(it.playlist.id) } ?: 0
    fun of(playlistId: String, entries: List<MediaItem>?, group: WatchGroup? = null): PlaylistPauses =
        if (playing == null || entries == null) PlaylistPauses.NONE else playing.pausesOf(playlistId, entries, group)

    /** Where [group] ([entries] by its record), else the user, is with the playlist's broadcast schedule; null: watched at their own pace. */
    fun pace(playlistId: String, entries: List<MediaItem>?, group: WatchGroup? = null): dev.nitrate.core.playlists.BroadcastPace? =
        entries?.let { playing?.paceOf(playlistId, it, group) }

    /** The year [group], else the user, follows the playlist's broadcast schedule from, whichever way is on screen; null: they don't. */
    fun followedFrom(playlistId: String, group: WatchGroup? = null): Int? = playing?.followedFrom(playlistId, group)

    /** The way of watching the playlist to show where nothing says which ([PlaylistPlaying.currentRun]). */
    fun currentRun(playlistId: String): String = playing?.currentRun(playlistId) ?: playlistId
}

/** [group]: whose page it is, when it is a group's. [fresh]: read again as the page opens (a playlist's own page); else as last read, a few minutes old at most. */
@Composable
fun followPauses(playing: PlaylistPlaying?, fresh: Boolean = false, group: WatchGroup? = null): PauseReader {
    if (playing == null) return remember { PauseReader(null) }
    val guides by playing.guides.collectAsState()
    val records by playing.recordsNow.collectAsState()
    var minute by remember { mutableIntStateOf(0) }
    val schedules by playing.schedules.collectAsState()
    var today by remember { androidx.compose.runtime.mutableLongStateOf(playing.today()) }
    LaunchedEffect(playing) { playing.loadGuides(fresh) }
    val followed = records.values.mapNotNull { r -> r.startYear?.let { r.playlistId to it } }.toSet()
    LaunchedEffect(playing, followed, group?.schedule?.broadcasts) { playing.loadSchedules() }
    // Left open past midnight: what was next is due.
    LaunchedEffect(schedules.isNotEmpty()) {
        while (schedules.isNotEmpty()) {
            kotlinx.coroutines.delay(60_000)
            today = playing.today()
        }
    }
    val counting = guides.values.any { g -> g.breaks.any { it.timed } }
    LaunchedEffect(counting) {
        while (counting) {
            kotlinx.coroutines.delay(30_000)
            minute++
        }
    }
    return remember(playing, guides, records, minute, schedules, today, group) { PauseReader(playing) }
}
