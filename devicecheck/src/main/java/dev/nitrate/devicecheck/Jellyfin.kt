package dev.nitrate.devicecheck

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** The few server calls the checks need, as the test account: what to open and play, and what the server sees playing. */
class Jellyfin(server: String, private val user: String, private val password: String) {
    private val base = (if ("://" in server) server else "http://$server").trimEnd('/')
    private var token: String? = null
    private lateinit var userId: String

    fun signIn() {
        val answer = JSONObject(call("POST", "/Users/AuthenticateByName", JSONObject().put("Username", user).put("Pw", password)))
        token = answer.getString("AccessToken")
        userId = answer.getJSONObject("User").getString("Id")
    }

    fun signOut() { runCatching { call("POST", "/Sessions/Logout") }; token = null }

    /** The account's libraries: name to kind ("movies", "tvshows"…). */
    fun libraries(): List<Pair<String, String>> = JSONObject(call("GET", "/UserViews?userId=$userId")).getJSONArray("Items").let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.map { it.getString("Name") to it.optString("CollectionType") }
    }

    fun first(kind: String): Pair<String, String>? =
        items("includeItemTypes=$kind&limit=1&sortBy=SortName&enableTotalRecordCount=false").let { a ->
            if (a.length() == 0) null else a.getJSONObject(0).let { it.getString("Id") to it.getString("Name") }
        }

    /** One title per format. Read in pages, stopping once each format has one, and at [MAX_TITLES]. */
    fun picks(): List<Pick> {
        val chosen = mutableMapOf<String, Pick>()
        var start = 0
        while (start < MAX_TITLES && !Titles.complete(chosen)) {
            val page = items("includeItemTypes=Movie,Episode&fields=MediaStreams&sortBy=SortName&enableImages=false&enableTotalRecordCount=false&isMissing=false&startIndex=$start&limit=$PAGE")
            Titles.choose(page, chosen)
            if (page.length() < PAGE) break
            start += PAGE
        }
        return Titles.formatNames.mapNotNull { chosen[it] }
    }

    /** What the server hears about [itemId] being played by this account: position (ms) and method, or null. */
    fun playing(itemId: String): Pair<Long, String>? {
        val sessions = JSONArray(call("GET", "/Sessions?activeWithinSeconds=120"))
        for (i in 0 until sessions.length()) {
            val s = sessions.getJSONObject(i)
            if (!s.optString("UserName").equals(user, ignoreCase = true)) continue
            if (s.optJSONObject("NowPlayingItem")?.optString("Id") != itemId) continue
            val state = s.optJSONObject("PlayState") ?: continue
            return state.optLong("PositionTicks") / 10_000 to state.optString("PlayMethod")
        }
        return null
    }

    /** Where the test account's next play of [itemId] starts; 0 also puts it back as never played. */
    fun startAt(itemId: String, ms: Long) {
        call("POST", "/UserItems/$itemId/UserData?userId=$userId", JSONObject().put("PlaybackPositionTicks", ms * 10_000).put("Played", false))
    }

    private fun items(query: String) = JSONObject(call("GET", "/Items?userId=$userId&recursive=true&$query")).getJSONArray("Items")

    private fun call(method: String, path: String, body: JSONObject? = null): String {
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.setRequestProperty("Authorization", "MediaBrowser Client=\"Nitrate device checks\", Device=\"Device checks\", DeviceId=\"nitrate-device-checks\", Version=\"1\"" + (token?.let { ", Token=\"$it\"" } ?: ""))
        if (method == "POST") {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write((body?.toString() ?: "").toByteArray()) }
        }
        val code = c.responseCode
        if (code !in 200..299) error("The server answered $code to ${path.substringBefore('?')}")
        return c.inputStream.use { it.readBytes().decodeToString() }
    }

    companion object {
        private const val PAGE = 300
        private const val MAX_TITLES = 6_000

        /** Jellyfin's ids as Nitrate has them: dashed. */
        fun dashed(id: String) = if ('-' in id || id.length != 32) id else
            "${id.substring(0, 8)}-${id.substring(8, 12)}-${id.substring(12, 16)}-${id.substring(16, 20)}-${id.substring(20)}"
    }
}
