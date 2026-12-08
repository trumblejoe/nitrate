package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSource

/** One film or episode and how it would play here. */
data class OverviewEntry(val item: MediaItem, val prediction: PlaybackPrediction, val source: MediaSource? = null) {
    /** "Film (2021)" or "Show · S1 E2". */
    val name: String
        get() = if (item.kind == ItemKind.EPISODE)
            listOfNotNull(item.seriesName, "S${item.seasonNumber ?: "?"} E${item.indexNumber ?: "?"}").joinToString(" · ")
        else item.name + (item.productionYear?.let { " ($it)" } ?: "")
}

/** What the overview can be narrowed to. */
enum class OverviewFilter(val label: Words) {
    ALL(words("overview_everything")),
    DIRECT(words("overview_plays")),
    REMUX(words("overview_repackaged")),
    SOUND(words("overview_audio_converted")),
    PICTURE(words("overview_picture_converted")),
    SOFTWARE(words("overview_android_s_software_decoder")),
    NITRATE(words("overview_nitrate_s_decoder")),
    SOUND_DECODED(words("overview_surround_decoded_here"));

    fun matches(e: OverviewEntry): Boolean = when (this) {
        ALL -> true
        DIRECT -> e.prediction.delivery == PredictedDelivery.DIRECT
        REMUX -> e.prediction.delivery == PredictedDelivery.REMUX
        SOUND -> e.prediction.delivery == PredictedDelivery.SOUND_CONVERTED
        PICTURE -> e.prediction.delivery == PredictedDelivery.CONVERTED
        SOFTWARE -> e.prediction.decoder == DecoderTier.DEVICE_SOFTWARE
        NITRATE -> e.prediction.decoder == DecoderTier.NITRATE_SOFTWARE
        SOUND_DECODED -> e.prediction.sound == SoundRoute.DECODED && e.prediction.soundDetail?.key == "predict_decoded_because"
    }
}

/**
 * Every film and episode the user can see, and how each would play on this device (see
 * [PlaybackPredictor]): for Settings → Library playback overview, so anyone can see what's
 * converted and why, and send it to the server's logs for the admin.
 */
data class PlaybackOverview(
    val entries: List<OverviewEntry>,
    /** What it was worked out for: the app, the device, and its settings that matter. */
    val app: String,
    val device: String,
    val createdAt: String,
    val settings: List<Pair<Words, Words>>,
    val library: String,
) {
    fun count(filter: OverviewFilter) = entries.count(filter::matches)

    /**
     * The overview as text for the server's logs (Dashboard → Logs): settings, counts, then each
     * title not playing as it is, in the words [say] gives (the app's `Words.string`).
     */
    suspend fun report(tests: Collection<TestPlayResult> = emptyList(), say: suspend (Words) -> String): String = buildString {
        appendLine(say(words("overview_report_title")))
        appendLine(say(words("overview_report_app", app)))
        appendLine(say(words("overview_report_device", device)))
        appendLine(say(words("overview_report_library", library)))
        appendLine(say(words("overview_report_made", createdAt)))
        settings.forEach { (k, v) -> appendLine(say(words("overview_report_line", k, v))) }
        appendLine()
        appendLine(say(plural("overview_report_titles", entries.size, entries.size)))
        OverviewFilter.entries.drop(1).forEach { f -> appendLine("  " + say(words("overview_report_line", f.label, count(f)))) }
        for (f in listOf(OverviewFilter.PICTURE, OverviewFilter.SOUND, OverviewFilter.REMUX, OverviewFilter.SOFTWARE, OverviewFilter.NITRATE, OverviewFilter.SOUND_DECODED)) {
            val list = entries.filter(f::matches)
            if (list.isEmpty()) continue
            appendLine()
            appendLine("== ${say(f.label)} (${list.size}) ==")
            list.forEach { e ->
                appendLine("- ${e.name}: ${say(Words.of(e.prediction.summary))}")
                e.prediction.reasons.forEach { appendLine("    " + say(Words.of(it))) }
                if (f == OverviewFilter.SOUND_DECODED) e.prediction.soundDetail?.let { appendLine("    " + say(Words.of(it))) }
            }
        }
        if (tests.isNotEmpty()) {
            appendLine()
            appendLine("== ${say(words("overview_report_test_plays", tests.size))} ==")
            tests.sortedBy { it.name }.forEach { t ->
                appendLine("- ${t.name}: ${say(t.summary)}")
                TestPlay.questions(t).forEach { q -> t.answers[q.id]?.let { appendLine("    " + say(words("overview_report_asked", q.text, it.label))) } }
                t.trail?.render(say)?.lines()?.filter { it.isNotBlank() }?.forEach { appendLine("    $it") }
            }
        }
        appendLine()
        appendLine("== ${say(words("overview_report_every_title"))} ==")
        entries.forEach { e -> appendLine("- ${e.name}: ${say(Words.of(e.prediction.summary))}") }
    }

    companion object {
        /** Predicts every title in [sources] with [predict] (the profile check, for this device). */
        fun build(sources: List<Pair<MediaItem, MediaSource>>, predict: (MediaItem, MediaSource) -> PlaybackPrediction): List<OverviewEntry> =
            sources.map { (item, source) -> OverviewEntry(item, predict(item, source), source) }

        /** This device's settings that decide how things play, for the report's header. */
        fun settingsSummary(s: PlaybackSettings): List<Pair<Words, Words>> = buildList {
            fun onOff(b: Boolean) = if (b) words("overview_on") else words("overview_off")
            add(words("overview_bitrate_limit") to Words.of(formatBitrate(s.maxBitrate)))
            add(words("overview_refresh_rate") to Words.of(s.frameRateMatch.label))
            add(words("overview_sound") to Words.of(s.soundMode.label))
            add(words("overview_direct_play_stream") to words("overview_slash", onOff(s.allowDirectPlay), onOff(s.allowDirectStream)))
            if (s.overrides.isNotEmpty()) add(words("overview_format_choices") to s.overrides.entries.map { words("overview_format_choice", capabilityLabel(it.key), it.value.label) }.joined(words("words_comma")))
            add(words("overview_device_check") to (s.deviceCheck?.let { c ->
                if (c.refresh?.switched == true) words("overview_check_run_refresh", c.clips.size) else words("overview_check_run", c.clips.size)
            } ?: words("overview_check_not_run")))
        }
    }
}
