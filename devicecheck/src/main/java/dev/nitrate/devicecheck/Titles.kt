package dev.nitrate.devicecheck

import org.json.JSONArray
import org.json.JSONObject

/** A file worth playing on a real device, and why. */
data class Pick(val format: String, val id: String, val name: String, val runtimeMs: Long, val file: String)

/** Chooses, from the server's own library, one title for each format that decoders and receivers handle differently. */
object Titles {
    private class Format(val name: String, val matches: (video: JSONObject?, audio: JSONObject?, all: List<JSONObject>) -> Boolean)

    private val formats = listOf(
        Format("H.264 4:2:2 or 4:4:4") { v, _, _ -> v.codec() == "h264" && v.chroma() },
        Format("H.264 10-bit") { v, _, _ -> v.codec() == "h264" && v.bits() == 10 && !v.chroma() },
        Format("VC-1") { v, _, _ -> v.codec() == "vc1" },
        Format("Dolby Vision") { v, _, _ -> v.range().startsWith("DOVI") },
        Format("HDR10") { v, _, _ -> v.codec() == "hevc" && v.range().startsWith("HDR10") },
        Format("AV1") { v, _, _ -> v.codec() == "av1" },
        Format("DTS sound") { _, a, _ -> a.codec() == "dts" },
        Format("Dolby TrueHD sound") { _, a, _ -> a.codec() == "truehd" },
        Format("Dolby Digital Plus sound") { _, a, _ -> a.codec() == "eac3" },
        Format("ASS subtitles") { _, _, all -> all.any { it.optString("Type") == "Subtitle" && it.codec() in setOf("ass", "ssa") } },
        Format("H.264") { v, _, _ -> v.codec() == "h264" && v.bits() <= 8 && !v.chroma() },
    )

    val formatNames: List<String> get() = formats.map { it.name }

    /** Adds to [chosen] (by format) the first title in [items] for each format still without one, never the same title twice. */
    fun choose(items: JSONArray, chosen: MutableMap<String, Pick>) {
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val runtimeMs = item.optLong("RunTimeTicks") / 10_000
            if (runtimeMs < MIN_RUNTIME_MS) continue
            val id = item.getString("Id")
            if (chosen.values.any { it.id == id }) continue
            val streams = item.optJSONArray("MediaStreams")?.objects().orEmpty()
            val video = streams.firstOrNull { it.optString("Type") == "Video" }
            val audio = streams.filter { it.optString("Type") == "Audio" }.let { all -> all.firstOrNull { it.optBoolean("IsDefault") } ?: all.firstOrNull() }
            val format = formats.firstOrNull { it.name !in chosen && it.matches(video, audio, streams) } ?: continue
            val name = item.optString("SeriesName").takeIf { it.isNotEmpty() }?.let { "$it: ${item.optString("Name")}" } ?: item.optString("Name")
            chosen[format.name] = Pick(format.name, id, name, runtimeMs, listOf(
                "${video?.optString("Codec")} ${video?.optInt("Width")}x${video?.optInt("Height")} ${video?.optString("VideoRangeType")}".trim(),
                "${audio?.optString("Codec")} ${audio?.optInt("Channels")}ch",
            ).joinToString(", "))
        }
    }

    fun complete(chosen: Map<String, Pick>) = chosen.size == formats.size

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONObject?.codec() = this?.optString("Codec").orEmpty().lowercase()
    private fun JSONObject?.bits() = this?.optInt("BitDepth", 8) ?: 8
    private fun JSONObject?.range() = this?.optString("VideoRangeType").orEmpty().uppercase()
    private fun JSONObject?.chroma() = this != null && ("4:2:2" in optString("Profile") || "4:4:4" in optString("Profile") ||
        "422" in optString("PixelFormat") || "444" in optString("PixelFormat"))

    /** Shorter files end before anything is measured. */
    private const val MIN_RUNTIME_MS = 25_000L
}
