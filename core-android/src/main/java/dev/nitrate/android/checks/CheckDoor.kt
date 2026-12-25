package dev.nitrate.android.checks

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.nitrate.android.AppContainer
import dev.nitrate.android.playback.PlaybackSession
import dev.nitrate.core.episodes.UpNext
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.pages.Browse
import dev.nitrate.core.playback.CheckTitles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the device checks ask of the Nitrate they drive (docs/features/device-tests.md), alike in the TV and
 * the phone app: titles to open and play, and what the player on screen is doing. Only a developer
 * connection reaches it: each app's manifest asks for android.permission.DUMP, which apps can't be given on
 * their own and the ADB shell has. It never gives out the sign-in. Read with
 * `content read --uri content://<app id>.devicecheck/<what>`. [version]: the app's own.
 */
abstract class CheckDoor(private val version: String) : ContentProvider() {
    protected abstract val container: AppContainer

    /** What only this app answers; null for anything it doesn't know. */
    protected open suspend fun answer(what: String?, id: String?): JSONObject? = null

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val answer = runCatching {
            runBlocking {
                when (uri.lastPathSegment) {
                    "about" -> about()
                    "titles" -> titles()
                    "player" -> player()
                    else -> answer(uri.lastPathSegment, uri.getQueryParameter("id")) ?: JSONObject().put("error", "unknown")
                }
            }
        }.getOrElse { JSONObject().put("error", it.toString()) }
        return openPipeHelper(uri, "application/json", null, answer.toString().toByteArray()) { out, _, _, _, bytes ->
            ParcelFileDescriptor.AutoCloseOutputStream(out).use { runCatching { it.write(bytes) } }
        }
    }

    private fun about() = JSONObject().put("version", version).put("signedIn", container.server.userId != null)

    private suspend fun titles(): JSONObject {
        val server = container.server
        val chosen = mutableMapOf<String, Pair<MediaItem, MediaSource>>()
        var film: MediaItem? = null
        var episode: MediaItem? = null
        var read = 0
        // A letter at a time, as the overview reads, so a big library isn't read whole once each kind has a title.
        for (letter in Browse.LETTERS) {
            val some = server.playbackSources(null, letter = letter)
            CheckTitles.choose(some, chosen)
            film = film ?: some.firstOrNull { it.first.kind == ItemKind.MOVIE }?.first
            episode = episode ?: some.firstOrNull { it.first.kind == ItemKind.EPISODE && it.first.seriesId != null }?.first
            read += some.size
            if (read >= MOST_TITLES || (chosen.size == CheckTitles.names.size && film != null && episode != null)) break
        }
        return JSONObject().apply {
            film?.let { put("film", JSONObject().put("id", it.id).put("name", it.name)) }
            episode?.let { e ->
                put("show", JSONObject().put("id", e.seriesId).put("name", e.seriesName.orEmpty()))
                // Where watching the show starts, so playing it never asks about an earlier episode.
                UpNext.inOrder(server.allEpisodes(e.seriesId!!)).firstOrNull()?.let { put("start", JSONObject().put("id", it.id).put("name", it.name)) }
                e.seasonId?.let { put("season", JSONObject().put("id", it).put("name", e.seriesName.orEmpty())) }
            }
            put("libraries", JSONArray(server.views().filter { it.collection != null }.map { JSONObject().put("name", it.name).put("kind", it.collection!!.name) }))
            put("plays", JSONArray(CheckTitles.names.mapNotNull { kind ->
                chosen[kind]?.let { (item, source) ->
                    JSONObject().put("kind", kind).put("id", item.id).put("name", listOfNotNull(item.seriesName, item.name).joinToString(": ")).put("file", CheckTitles.file(source))
                }
            }))
            put("without", JSONArray(CheckTitles.names.filter { it !in chosen }))
        }
    }

    /** The player on screen as it is now: what the remote's keys did to it. */
    private suspend fun player(): JSONObject = withContext(Dispatchers.Main) {
        val session = container.remote.active as? PlaybackSession
        val now = session?.nowPlaying() ?: return@withContext JSONObject().put("open", session != null)
        JSONObject().put("open", true).put("id", now.item.id).put("name", now.item.name).put("playing", now.playing)
            // Paused by someone, unlike a moment's wait for data, when it isn't playing either.
            .put("paused", !session.player.playWhenReady)
            .put("positionMs", now.positionMs).put("durationMs", now.durationMs).apply {
                session.plan.value?.let { put("audio", it.audioIndex ?: -1).put("subtitle", it.subtitleIndex) }
            }
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = "application/json"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    private companion object {
        const val MOST_TITLES = 6_000
    }
}
