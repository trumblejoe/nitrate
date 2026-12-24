package dev.nitrate.tv

import dev.nitrate.android.checks.CheckDoor
import dev.nitrate.android.playback.PlaybackSession
import dev.nitrate.android.words.string
import dev.nitrate.tv.channels.HomeChannels
import dev.nitrate.tv.ui.TvRequest
import org.json.JSONArray
import org.json.JSONObject

/**
 * The TV app's door for the device checks ([CheckDoor]), with test plays: started as from the playback
 * overview, never reported to the server, so nobody's history changes, and how they went.
 */
class DeviceCheckDoor : CheckDoor(BuildConfig.VERSION_NAME) {
    private val app get() = context!!.applicationContext as NitrateApp
    override val container get() = app.container
    @Volatile private var askedAt = 0L

    override suspend fun answer(what: String?, id: String?): JSONObject? = when (what) {
        "play" -> play(id!!)
        "played" -> played(id!!)
        // How many titles Nitrate has on the TV's own home screen.
        "homescreen" -> JSONObject().put("titles", HomeChannels(app, container).showing())
        else -> null
    }

    private fun play(id: String): JSONObject {
        askedAt = System.currentTimeMillis()
        app.requests.value = TvRequest.TestPlay(id)
        return JSONObject()
    }

    /** The test play of [id] asked for last: the player's log while it's open, and the result once there is one. */
    private suspend fun played(id: String): JSONObject {
        val session = container.remote.active as? PlaybackSession
        val answer = JSONObject().put("open", session != null)
        session?.let { answer.put("log", JSONArray(it.eventLog())) }
        val result = container.testPlays.value[id]?.takeIf { it.atMs >= askedAt } ?: return answer
        return answer.put("result", JSONObject().apply {
            put("summary", result.summary.string())
            put("failed", result.error != null || result.trail == null)
            put("ok", result.ok)
            put("dropped", result.droppedFrames)
            put("playedMs", result.playedMs)
            put("differences", JSONArray(result.trail?.differences.orEmpty().map { it.string() }))
            result.trail?.let { put("trail", it.render { w -> w.string() }) }
        })
    }
}
