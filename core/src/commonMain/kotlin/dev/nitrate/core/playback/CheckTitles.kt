package dev.nitrate.core.playback

import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind

/**
 * Which titles the device checks play (docs/features/device-tests.md): one for each kind of file that
 * decoders and receivers handle differently, from what the library has.
 */
object CheckTitles {
    private class Kind(val name: String, val matches: (video: MediaStream?, audio: MediaStream?, all: List<MediaStream>) -> Boolean)

    // Names for the checks' report, which is English like every copied-out report.
    private val kinds = listOf(
        Kind("H.264 4:2:2 or 4:4:4") { v, _, _ -> v.isA("h264") && v.fullerColour() },
        Kind("H.264 10-bit") { v, _, _ -> v.isA("h264") && v?.bitDepth == 10 && !v.fullerColour() },
        Kind("VC-1") { v, _, _ -> v.isA("vc1") },
        Kind("Dolby Vision") { v, _, _ -> v.range().startsWith("DOVI") },
        Kind("HDR10") { v, _, _ -> v.range().startsWith("HDR10") },
        Kind("AV1") { v, _, _ -> v.isA("av1") },
        Kind("DTS audio") { _, a, _ -> a.isA("dts") },
        Kind("Dolby TrueHD audio") { _, a, _ -> a.isA("truehd") },
        Kind("Dolby Digital Plus audio") { _, a, _ -> a.isA("eac3") },
        Kind("ASS subtitles") { _, _, all -> all.any { it.kind == StreamKind.SUBTITLE && (it.isA("ass") || it.isA("ssa")) } },
        Kind("H.264") { v, _, _ -> v.isA("h264") && (v?.bitDepth ?: 8) <= 8 && !v.fullerColour() },
    )

    val names: List<String> get() = kinds.map { it.name }

    /** Adds to [chosen] (by kind) the first of [titles] for each kind still without one, no title twice. */
    fun choose(titles: List<Pair<MediaItem, MediaSource>>, chosen: MutableMap<String, Pair<MediaItem, MediaSource>>) {
        for ((item, source) in titles) {
            if ((item.runtimeMs ?: 0) < TestPlay.END_MS || chosen.values.any { it.first.id == item.id }) continue
            val video = source.streams.firstOrNull { it.kind == StreamKind.VIDEO }
            val audio = source.streams.filter { it.kind == StreamKind.AUDIO }.let { all -> all.firstOrNull { it.isDefault } ?: all.firstOrNull() }
            val kind = kinds.firstOrNull { it.name !in chosen && it.matches(video, audio, source.streams) } ?: continue
            chosen[kind.name] = item to source
        }
    }

    /** The file in a few words ("h264 1920x1080 SDR, dts 6ch"). */
    fun file(source: MediaSource): String = listOfNotNull(
        source.streams.firstOrNull { it.kind == StreamKind.VIDEO }?.let { "${it.codec} ${it.width}x${it.height} ${it.rangeType.orEmpty()}".trim() },
        source.streams.firstOrNull { it.kind == StreamKind.AUDIO }?.let { "${it.codec} ${it.channels ?: 0}ch" },
    ).joinToString(", ")

    private fun MediaStream?.isA(codec: String) = this?.codec.equals(codec, ignoreCase = true)
    private fun MediaStream?.range() = this?.rangeType.orEmpty().uppercase()
    private fun MediaStream?.fullerColour() = this?.profile.orEmpty().let { "4:2:2" in it || "4:4:4" in it }
}
