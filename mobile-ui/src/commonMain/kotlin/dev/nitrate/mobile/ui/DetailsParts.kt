package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.android.viewmodel.DetailsState
import dev.nitrate.core.details.DetailsFacts
import dev.nitrate.core.details.DetailsPart
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatClock
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.details_parts_chapter
import dev.nitrate.mobile.ui.res.details_parts_chapters
import dev.nitrate.mobile.ui.res.details_parts_ends
import dev.nitrate.mobile.ui.res.details_parts_watched
import dev.nitrate.mobile.ui.res.details_parts_technical
import dev.nitrate.mobile.ui.res.details_mix_body
import dev.nitrate.mobile.ui.res.details_mix_dialogue
import dev.nitrate.mobile.ui.res.details_mix_loudness
import dev.nitrate.mobile.ui.res.details_mix_others
import dev.nitrate.mobile.ui.res.details_mix_title
import dev.nitrate.mobile.ui.res.details_mix_usual
import org.jetbrains.compose.resources.stringResource

/*
 * The parts of a details page each user can turn off (Settings → Display → Details pages, core
 * `details/DetailsPart`); every line comes from core `details/DetailsFacts`, and anything about an
 * episode goes through the spoiler rules first. The same parts as the TV's `details/DetailsParts.kt`.
 */

@Composable
private fun Quiet(text: String) =
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)

/** The viewer's offset from UTC now, so "today" and "yesterday" are theirs. */
private fun offset(): Long = dev.nitrate.mobile.platform.timeZoneOffsetMs()

/** A show page's lines: airing and the next new episode, network and creators, how far through it the user is. */
@Composable
internal fun ShowFacts(show: MediaItem, state: DetailsState, centred: Boolean = false) {
    val prefs = LocalDisplayPrefs.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
        if (prefs.shows(DetailsPart.AIRING)) {
            DetailsFacts.airingLine(show, state.seasons)?.let { Quiet(it.text()) }
            DetailsFacts.nextAiringLine(state.nextAiring)?.let { Text(it.text(), style = MaterialTheme.typography.labelLarge, color = accentTextColor(), fontWeight = FontWeight.SemiBold) }
        }
        if (prefs.shows(DetailsPart.NETWORK)) DetailsFacts.networkLine(show)?.let { Quiet(it.text()) }
        val progress = DetailsFacts.progress(state.allEpisodes) ?: return@Column
        val line = listOfNotNull(
            DetailsFacts.progressLine(progress).takeIf { prefs.shows(DetailsPart.PROGRESS) },
            DetailsFacts.leftLine(progress.leftMs).takeIf { prefs.shows(DetailsPart.TIME_LEFT) && progress.watched > 0 },
            DetailsFacts.lastWatchedLine(progress.lastWatchedMs, dev.nitrate.android.nowMs(), offset()).takeIf { prefs.shows(DetailsPart.HISTORY) },
        )
        if (line.isNotEmpty()) Quiet(line.map { it.text() }.joinToString("  ·  "))
        if (prefs.shows(DetailsPart.PROGRESS) && progress.watched in 1 until progress.total) {
            Box(Modifier.fillMaxWidth(0.7f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxWidth(progress.share).height(4.dp).background(accentColor()))
            }
        }
    }
}

/** A season page's line: "2018–2019 · 10 episodes · 7h 30m · 3 watched", time left when wanted. */
@Composable
internal fun SeasonFactsLine(episodes: List<MediaItem>) {
    val prefs = LocalDisplayPrefs.current
    if (!prefs.shows(DetailsPart.SEASON_FACTS)) return
    val facts = DetailsFacts.seasonFacts(episodes, withLeft = prefs.shows(DetailsPart.TIME_LEFT)) ?: return
    val watched = episodes.count { !it.isMissing && it.user.played }
    Quiet(listOfNotNull(facts.text(), stringResource(Res.string.details_parts_watched, watched).takeIf { watched > 0 }).joinToString(" · "))
}

/** "Directed by … · Written by …" for a film or episode (nothing for an episode still a spoiler). */
@Composable
internal fun CreditsLine(item: MediaItem) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.CREDITS) || spoilerSafe(item).spoiler) return
    DetailsFacts.creditLine(DetailsFacts.credits(item))?.let { Quiet(it.text()) }
}

/** "Watched twice · last 12 Mar 2025" for a film or episode. */
@Composable
internal fun HistoryLine(item: MediaItem) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.HISTORY)) return
    DetailsFacts.historyLine(item.user, dev.nitrate.android.nowMs(), offset())?.let { Quiet(it.text()) }
}

/** "Ends 22:42" for what Play starts, from where it was left. */
@Composable
internal fun FinishTime(target: MediaItem?) {
    // What's shown's End time, and the details page's own part.
    val prefs = LocalDisplayPrefs.current
    if (!prefs.endTime || !prefs.shows(DetailsPart.FINISH)) return
    val at = DetailsFacts.endsAtMs(target, dev.nitrate.android.nowMs()) ?: return
    Quiet(stringResource(Res.string.details_parts_ends, dev.nitrate.mobile.platform.formatTime(at)))
}

/** A film's or episode's file in a few quiet lines. */
@Composable
internal fun TechnicalLines(item: MediaItem) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.TECHNICAL)) return
    val lines = item.facts?.let(DetailsFacts::technical).orEmpty()
    if (lines.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEach { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/**
 * Catalogue's panel: the file's technical facts (picture, each audio track, subtitles, container and
 * size) under a heading, on the theme's raised surface. Nothing when the file says nothing.
 */
@Composable
internal fun TechnicalPanel(item: MediaItem) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.TECHNICAL)) return
    val lines = item.facts?.let(DetailsFacts::technical).orEmpty()
    if (lines.isEmpty()) return
    val shape = MaterialTheme.shapes.medium
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(Res.string.details_parts_technical), style = MaterialTheme.typography.labelLarge, color = accentTextColor())
        lines.forEach { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface) }
    }
}

/**
 * The Mix panel (Companion feature `mix`): how a film's or episode's dialogue sits in its mix, as the
 * server measured it overnight: four figures, a line on what they mean (and whether Fuller dialogue
 * helps), and two unmarked charts through the whole title (core [dev.nitrate.core.playback.MixFacts],
 * show-views [dev.nitrate.showviews.MixChart]). Nothing in it names or marks a scene. Nothing shows
 * until the title has been measured.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MixPanel(server: dev.nitrate.core.MediaServer, item: MediaItem) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.MIX)) return
    if (item.kind != dev.nitrate.core.model.ItemKind.MOVIE && item.kind != dev.nitrate.core.model.ItemKind.EPISODE) return
    val report = androidx.compose.runtime.produceState<dev.nitrate.core.playback.MixReport?>(null, item.id) {
        value = runCatching { server.mixReport(item.id) }.getOrNull()
    }.value ?: return
    val facts = dev.nitrate.core.playback.MixFacts
    val shape = MaterialTheme.shapes.medium
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val dialogue = accentTextColor()
    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(Res.string.details_mix_title), style = MaterialTheme.typography.labelLarge, color = dialogue)
        Text(facts.summary(report).text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            facts.figures(report).forEach { f ->
                Column(Modifier.width(140.dp)) {
                    Text(f.value.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(f.label.text(), style = MaterialTheme.typography.bodySmall, color = muted)
                }
            }
        }
        val spoken = facts.spoken(report).text()
        Text(stringResource(Res.string.details_mix_loudness), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        MixLegend(listOf(dialogue to stringResource(Res.string.details_mix_dialogue), muted to stringResource(Res.string.details_mix_others)))
        dev.nitrate.showviews.MixChart(
            report.points,
            listOf(dev.nitrate.showviews.MixLine(muted) { it.othersLufs }, dev.nitrate.showviews.MixLine(dialogue) { it.dialogueLufs }),
            facts.LOUD_LO, facts.LOUD_HI, 10.0, listOf(report.dialogueLufs), grid, muted, spoken,
        )
        MixTimes(report)
        Text(stringResource(Res.string.details_mix_body), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        MixLegend(listOf(dialogue to stringResource(Res.string.details_mix_dialogue), muted to stringResource(Res.string.details_mix_usual)))
        dev.nitrate.showviews.MixChart(
            report.points, listOf(dev.nitrate.showviews.MixLine(dialogue) { it.bodyDb }),
            facts.BODY_LO, facts.BODY_HI, 4.0, listOf(report.bodyDb), grid, muted, spoken, height = 100.dp,
        )
        MixTimes(report)
        Text(facts.source(report).text(), style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MixLegend(entries: List<Pair<Color, String>>) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        entries.forEach { (color, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(16.dp).height(2.dp).background(color, RoundedCornerShape(1.dp)))
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun MixTimes(report: dev.nitrate.core.playback.MixReport) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatClock(report.points.firstOrNull()?.atMs ?: 0), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(formatClock(report.points.lastOrNull()?.atMs ?: 0), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "◀ S2:E3" and "S2:E5 ▶": the episodes either side in viewing order, by number only. */
@Composable
internal fun EpisodeNeighbours(actions: AppActions, item: MediaItem, state: DetailsState) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.NEIGHBOURS)) return
    val (before, after) = DetailsFacts.neighbours(item, state.allEpisodes)
    if (before == null && after == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        before?.let { b -> NeighbourButton("◀  " + DetailsFacts.label(b).text()) { actions.open(b) } }
        after?.let { a -> NeighbourButton(DetailsFacts.label(a).text() + "  ▶") { actions.open(a) } }
    }
}

@Composable
private fun NeighbourButton(text: String, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(pillShape()).border(1.dp, Color.White.copy(alpha = 0.5f), pillShape())
            .pressable(onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** A film's or episode's chapters: tap plays from one. An episode still a spoiler shows them blurred and numbered only. */
@Composable
internal fun ChaptersRow(actions: AppActions, item: MediaItem) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.CHAPTERS) || item.chapters.size < 2) return
    val hidden = spoilerStill(item) || spoilerSafe(item).spoiler || descriptionHidden(item)
    Column(Modifier.padding(top = 28.dp)) {
        SectionHeader(stringResource(Res.string.details_parts_chapters))
        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(item.chapters) { i, chapter ->
                val name = if (hidden || chapter.name.isBlank()) stringResource(Res.string.details_parts_chapter, i + 1) else chapter.name
                Column(Modifier.width(160.dp).pressable({ dev.nitrate.android.playback.ChatChoices.arm(item.id); actions.playFrom(item, chapter.startMs) })) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
                        val url = chapter.imageTag?.let { actions.server.chapterImageUrl(item, i, 320) }
                        if (url != null) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(if (hidden) Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp) else Modifier))
                        else Text("${i + 1}", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(formatClock(chapter.startMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** A loaded logo too small to read (core `look/Logos`): the title shows in words instead. */
internal fun unreadableLogo(state: coil3.compose.AsyncImagePainter.State.Success): Boolean =
    !dev.nitrate.core.look.Logos.readable(state.result.image.width, state.result.image.height)
