package dev.nitrate.core.diagnostics

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.playback.AccountLanguages
import dev.nitrate.core.playback.KnownSubtitle
import dev.nitrate.core.playback.Languages
import dev.nitrate.core.playback.SubtitleContent
import dev.nitrate.core.playback.TrackFacts
import dev.nitrate.core.playback.TrackKinds
import dev.nitrate.core.playback.languageName

/**
 * The library check's tracks parts: files whose default and forced tags contradict what their
 * tracks hold (from the Companion's readings, [TrackFacts]), each with what Nitrate does instead;
 * dubbed releases that would need a signs and songs track; titles whose original language isn't
 * known. Only finds: Nitrate never changes files.
 */
object TrackTagHealth {
    private val SIGNS_TITLE = Regex("""(?i)\b(signs?|songs?|s\s*&\s*s)\b""")

    fun findings(scan: HealthScan, facts: Map<String, TrackFacts>, languages: AccountLanguages): List<HealthFinding> {
        val out = mutableListOf<HealthFinding>()
        for (t in scan.titles) {
            if (t.tracks.isEmpty()) continue
            val original = t.item.originalLanguage
            val perFile = t.tracks.map { (file, streams) ->
                val source = MediaSource(file.id, null, null, streams)
                Triple(file, source, TrackKinds.subtitles(source, facts[file.id], original))
            }
            val raw = mutableListOf<HealthFinding>()
            for ((file, source, kinds) in perFile) raw += fileFindings(file, source, kinds, original, languages)
            raw += missingSigns(perFile, original)
            out += grouped(raw)
            if (Languages.normal(original) == null && perFile.any { TrackKinds.hasSoundChoice(it.second) }) {
                val sounds = perFile.flatMap { TrackKinds.mainAudio(it.second) }.mapNotNull { Languages.normal(it.language) }.distinct()
                out += HealthFinding(
                    HealthCheck.ORIGINAL_UNKNOWN, t.item, "Sound in ${sounds.joinToString(", ") { languageName(it) }}",
                    fixes = listOf(HealthFix.FIND_METADATA, HealthFix.OPEN),
                    instead = "Nitrate keeps each person's picks by language; refreshing its details may fill the original language in",
                )
            }
        }
        return out
    }

    private fun lang(s: MediaStream) = s.language?.let { Languages.normal(it) }?.let(::languageName) ?: "untagged"

    private fun fileFindings(file: MediaItem, source: MediaSource, kinds: Map<Int, KnownSubtitle>, original: String?, languages: AccountLanguages): List<HealthFinding> {
        val out = mutableListOf<HealthFinding>()
        fun add(check: HealthCheck, detail: String, instead: String) =
            out.add(HealthFinding(check, file, detail, fixes = listOf(HealthFix.HOW_IT_PLAYS, HealthFix.OPEN), instead = instead))
        val audio = source.streams.filter { it.kind == StreamKind.AUDIO }
        val defaultAudio = audio.singleOrNull { it.isDefault } ?: audio.firstOrNull()
        val hasDub = Languages.normal(original) != null && TrackKinds.mainAudio(source).any { !TrackKinds.isOriginal(it, original) && Languages.normal(it.language) != null }
        for (k in kinds.values) {
            val s = k.stream
            when {
                // A "signs" track holding every line, in a dubbed release: no real signs track.
                k.fromContents && k.kind.dialogue && hasDub && (SIGNS_TITLE.containsMatchIn(s.title.orEmpty()) || s.isForced) &&
                    kinds.values.none { it.kind == SubtitleContent.SIGNS && Languages.same(it.stream.language, s.language) } ->
                    add(HealthCheck.SIGNS_TRACK, "The only ${lang(s)} \"${if (s.isForced && !SIGNS_TITLE.containsMatchIn(s.title.orEmpty())) "forced" else "signs"}\" track holds every line",
                        "Nitrate treats it as full subtitles: people watching dubbed with signs get no subtitles")
                k.fromContents && k.kind.dialogue && s.isForced ->
                    add(HealthCheck.TRACK_TAGS, "\"Forced\" on a full ${lang(s)} subtitle", "Nitrate treats it as full subtitles")
                k.kind == SubtitleContent.EMPTY && (s.isDefault || s.isForced) ->
                    add(HealthCheck.TRACK_TAGS, "${if (s.isDefault) "Default" else "Forced"} on an empty ${lang(s)} subtitle", "Nitrate ignores the tag")
                k.fromContents && k.kind == SubtitleContent.FOREIGN_LINES && !s.isForced ->
                    add(HealthCheck.TRACK_TAGS, "The ${lang(s)} foreign-lines track isn't tagged forced", "Nitrate shows it with ${lang(s)} sound")
                k.kind == SubtitleContent.SIGNS && s.isDefault && defaultAudio != null && TrackKinds.isOriginal(defaultAudio, original) && !Languages.same(s.language, defaultAudio.language) ->
                    add(HealthCheck.TRACK_TAGS, "Signs track set as default with ${lang(defaultAudio)} sound",
                        "Nitrate shows full subtitles for people who watch with subtitles")
            }
        }
        // Sound in a language the household doesn't speak, tagged default, with no subtitles tagged to show.
        val own = languages.own
        if (own != null && defaultAudio != null && Languages.normal(defaultAudio.language) != null && !Languages.same(defaultAudio.language, own) &&
            kinds.values.none { (it.stream.isDefault || it.stream.isForced) && it.kind != SubtitleContent.EMPTY }
        ) {
            val ownFull = kinds.values.any { it.kind.dialogue && Languages.same(it.stream.language, own) }
            if (ownFull) add(HealthCheck.TRACK_TAGS, "${lang(defaultAudio)} sound is default, no subtitles shown",
                "Nitrate adds ${languageName(own)} subtitles for people who don't speak ${lang(defaultAudio)}")
        }
        return out
    }

    /** Dubbed episodes with no signs track where other episodes of the show have one. */
    private fun missingSigns(perFile: List<Triple<MediaItem, MediaSource, Map<Int, KnownSubtitle>>>, original: String?): List<HealthFinding> {
        if (Languages.normal(original) == null) return emptyList()
        fun dubLanguages(source: MediaSource) = TrackKinds.mainAudio(source).filter { !TrackKinds.isOriginal(it, original) }.mapNotNull { Languages.normal(it.language) }.toSet()
        fun signsIn(kinds: Map<Int, KnownSubtitle>, language: String) = kinds.values.any { it.kind == SubtitleContent.SIGNS && Languages.same(it.stream.language, language) }
        val withSigns = perFile.flatMap { (_, source, kinds) -> dubLanguages(source).filter { signsIn(kinds, it) } }.toSet()
        if (withSigns.isEmpty()) return emptyList()
        return perFile.mapNotNull { (file, source, kinds) ->
            if (file.kind != ItemKind.EPISODE) return@mapNotNull null
            val lacking = dubLanguages(source).filter { it in withSigns && !signsIn(kinds, it) }
            // Already said: a "signs" track holding every line.
            if (lacking.isEmpty() || kinds.values.any { it.fromContents && it.kind.dialogue && (SIGNS_TITLE.containsMatchIn(it.stream.title.orEmpty()) || it.stream.isForced) }) return@mapNotNull null
            HealthFinding(
                HealthCheck.SIGNS_TRACK, file, "No ${lacking.joinToString("/") { languageName(it) }} signs track, though other episodes have one",
                fixes = listOf(HealthFix.HOW_IT_PLAYS, HealthFix.OPEN),
                instead = "People watching dubbed with signs get no subtitles in these",
            )
        }
    }

    /** One finding per run of a show's episodes with the same problem in a season ("S2 E6–E12"). */
    private fun grouped(findings: List<HealthFinding>): List<HealthFinding> {
        val (episodes, others) = findings.partition { it.item.kind == ItemKind.EPISODE && it.item.seriesId != null }
        return others + episodes.groupBy { Triple(it.item.seriesId, it.item.seasonNumber, it.check to it.detail) }.values.map { group ->
            val sorted = group.sortedBy { it.item.indexNumber ?: 0 }
            sorted.first().copy(related = sorted.drop(1).map { it.item })
        }
    }
}
