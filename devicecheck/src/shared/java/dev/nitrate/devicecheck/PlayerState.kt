package dev.nitrate.devicecheck

import org.json.JSONObject

/** The player on screen as it is now, from Nitrate itself (the door's `player`). */
class PlayerState(json: JSONObject) {
    val open = json.getBoolean("open")
    val id: String = json.optString("id")
    /** The picture is moving: false while paused, and also while it waits for data. */
    val playing = json.optBoolean("playing")
    /** Paused by a key or a tap, not only waiting for data (a Nitrate from before it said so: not playing). */
    val paused = json.optBoolean("paused", !playing)
    val at = json.optLong("positionMs")
    val length = json.optLong("durationMs")
    val audio = json.optInt("audio", -1)
    val subtitle = json.optInt("subtitle", -1)

    /** Where Up Next comes: 30 seconds before the end of a long file, at 90 % of a shorter one (core `PlaybackMoments`). */
    val upNextAt get() = maxOf(length - 30_000, length * 9 / 10)
}

/** The test episode's second audio and subtitle track (tools/live-library.sh), shown only in the lists of tracks. */
const val OTHER_LANGUAGE = "Spanish"
