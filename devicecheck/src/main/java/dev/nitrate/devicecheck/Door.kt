package dev.nitrate.devicecheck

import org.json.JSONArray
import org.json.JSONObject

/** Nitrate's side of the checks (the TV app's `DeviceCheckDoor`), asked as the developer connection. */
class Door(private val app: String, private val shell: (String) -> String) {
    fun ask(what: String, id: String? = null): JSONObject {
        val said = shell("content read --uri content://$app.devicecheck/$what" + if (id == null) "" else "?id=$id").trim()
        val answer = runCatching { JSONObject(said) }.getOrNull() ?: error("Nitrate didn't answer the checks. Is the newest version on the TV? (${said.take(200)})")
        answer.optString("error").takeIf { it.isNotEmpty() }?.let { error("Nitrate couldn't answer \"$what\": $it") }
        return answer
    }
}

fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
fun JSONArray?.strings(): List<String> = this?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

/** Addresses in the player's log may carry the sign-in: never kept. */
fun clean(line: String) = line.replace(Regex("""(?i)((?:api_?key|token)["']?\s*[=:]\s*["']?)[^&"'\s,]+"""), "$1…")
