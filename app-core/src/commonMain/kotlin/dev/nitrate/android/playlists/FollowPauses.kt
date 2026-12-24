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

/** What the Watch Order Playlists plugin says about playlists, and where the user is with their breaks, kept up as time passes and records change. */
class PauseReader(private val playing: PlaylistPlaying?) {
    fun recommended(playlistId: String): Boolean = playing?.guides?.value?.get(playlistId)?.recommended == true

    /** How many of its titles aren't in the library: 0 for anyone but an admin (the plugin tells nobody else). */
    fun missing(playlistId: String): Int = playing?.guides?.value?.get(playlistId)?.missing ?: 0

    /** A stack's tile: the most any of its versions lacks (they share most of their titles). */
    fun missing(stack: dev.nitrate.core.playlists.PlaylistStack): Int = stack.versions.maxOfOrNull { missing(it.playlist.id) } ?: 0
    fun of(playlistId: String, entries: List<MediaItem>?, group: WatchGroup? = null): PlaylistPauses =
        if (playing == null || entries == null) PlaylistPauses.NONE else playing.pausesOf(playlistId, entries, group)
}

/** [fresh]: read again as the page opens (a playlist's own page); else as last read, a few minutes old at most. */
@Composable
fun followPauses(playing: PlaylistPlaying?, fresh: Boolean = false): PauseReader {
    if (playing == null) return remember { PauseReader(null) }
    val guides by playing.guides.collectAsState()
    val records by playing.recordsNow.collectAsState()
    var minute by remember { mutableIntStateOf(0) }
    LaunchedEffect(playing) { playing.loadGuides(fresh) }
    val counting = guides.values.any { g -> g.breaks.any { it.timed } }
    LaunchedEffect(counting) {
        while (counting) {
            kotlinx.coroutines.delay(30_000)
            minute++
        }
    }
    return remember(playing, guides, records, minute) { PauseReader(playing) }
}
