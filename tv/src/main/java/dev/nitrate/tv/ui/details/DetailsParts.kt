package dev.nitrate.tv.ui.details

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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import dev.nitrate.tv.ui.lists.glassPanel
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.viewmodel.DetailsState
import dev.nitrate.core.MediaServer
import dev.nitrate.core.details.DetailsFacts
import dev.nitrate.core.details.DetailsPart
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatClock
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/*
 * The parts of a details page each user can turn off (Display → Details pages, core
 * `details/DetailsPart`); every line here comes from core `details/DetailsFacts`, and anything
 * about an episode goes through the spoiler rules first.
 */

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier, maxLines: Int = 1) =
    Text(text, style = lookType.fact, color = lookType.quiet, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)

/** A show page's lines: airing and the next new episode, network and creators, how far through it the user is. */
@Composable
internal fun ShowFacts(show: MediaItem, state: DetailsState) {
    val prefs = LocalDisplayPrefs.current
    // Whether it's still airing and where, on one line (each its own line left the header taller
    // than the screen and pushed the rest down).
    val about = listOfNotNull(
        DetailsFacts.airingLine(show, state.seasons).takeIf { prefs.shows(DetailsPart.AIRING) },
        DetailsFacts.nextAiringLine(state.nextAiring).takeIf { prefs.shows(DetailsPart.AIRING) },
        DetailsFacts.networkLine(show).takeIf { prefs.shows(DetailsPart.NETWORK) },
    ).map { it.text() }.filter { it.isNotBlank() }
    val progress = DetailsFacts.progress(state.allEpisodes)
    val line = progress?.let { p ->
        listOfNotNull(
            DetailsFacts.progressLine(p).takeIf { prefs.shows(DetailsPart.PROGRESS) },
            DetailsFacts.leftLine(p.leftMs).takeIf { prefs.shows(DetailsPart.TIME_LEFT) && p.watched > 0 },
            DetailsFacts.lastWatchedLine(p.lastWatchedMs, System.currentTimeMillis(), offset()).takeIf { prefs.shows(DetailsPart.HISTORY) },
        ).map { w -> w.text() }
    }.orEmpty()
    // Nothing watched yet: how many episodes joins the line above; once started, how far is a line of its own, with its bar.
    if (progress == null || progress.watched == 0) {
        QuietParts(about + line)
        return
    }
    QuietParts(about)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (line.isNotEmpty()) Quiet(line.joinToString("   ·   "))
        if (prefs.shows(DetailsPart.PROGRESS) && progress.watched in 1 until progress.total) ProgressLine(progress.share, 260.dp)
    }
}

/**
 * Parts of one line ("Continuing · Sundays 21:00", "Nitrate Pictures · Created by …"), wrapping only
 * between parts when they don't fit, so no part is split across two lines. Read out as one line.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun QuietParts(parts: List<String>) {
    if (parts.isEmpty()) return
    // (The side panel, short of room: whether it's airing and when there's more; the network is at the foot of its rows, [SideDetails].)
    LocalSideFit.current?.let { fit -> dev.nitrate.tv.ui.components.PackedLines(parts, "  ·  ", lookType.fact, lookType.quiet, if (fit < SideFit.NO_CREDITS) 4 else 2); return }
    val whole = parts.joinToString("   ·   ")
    androidx.compose.foundation.layout.FlowRow(
        Modifier.clearAndSetSemantics { text = androidx.compose.ui.text.AnnotatedString(whole) },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        parts.forEachIndexed { i, part -> Quiet(if (i < parts.lastIndex) "$part   ·   " else part) }
    }
}

/**
 * A show's one line under a Steady page's buttons: how far through it (its bar, how many, how long is left), then
 * when there's more. One line, so Seasons still shows at the foot of the first screen; the rest is [SteadyDetails].
 */
@Composable
internal fun SteadyShowLine(show: MediaItem, state: DetailsState) {
    val prefs = LocalDisplayPrefs.current
    val progress = DetailsFacts.progress(state.allEpisodes)
    val parts = listOfNotNull(
        progress?.let { DetailsFacts.progressLine(it) }?.takeIf { prefs.shows(DetailsPart.PROGRESS) },
        progress?.takeIf { it.watched > 0 && prefs.shows(DetailsPart.TIME_LEFT) }?.let { DetailsFacts.leftLine(it.leftMs) },
        DetailsFacts.nextAiringLine(state.nextAiring).takeIf { prefs.shows(DetailsPart.AIRING) },
        DetailsFacts.airingLine(show, state.seasons).takeIf { prefs.shows(DetailsPart.AIRING) },
    ).map { it.text() }.filter { it.isNotBlank() }
    if (parts.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (progress != null && prefs.shows(DetailsPart.PROGRESS) && progress.watched in 1 until progress.total) ProgressLine(progress.share, 90.dp)
        Text(parts.joinToString("   ·   "), style = MaterialTheme.typography.titleSmall, color = dev.nitrate.tv.ui.components.steadyQuiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ProgressLine(share: Float, width: androidx.compose.ui.unit.Dp) {
    Box(Modifier.width(width).height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f))) {
        Box(Modifier.fillMaxWidth(share).height(4.dp).background(MaterialTheme.colorScheme.primary))
    }
}

/** Whether a Steady page has anything for [SteadyDetails]. */
@Composable
internal fun hasSteadyDetails(item: MediaItem, state: DetailsState): Boolean {
    val prefs = LocalDisplayPrefs.current
    return if (item.kind == ItemKind.SERIES) steadyShowDetails(item, state).isNotEmpty()
    else item.isPlayable && prefs.shows(DetailsPart.TECHNICAL) && item.facts?.let(DetailsFacts::technical).orEmpty().isNotEmpty()
}

@Composable
private fun steadyShowDetails(show: MediaItem, state: DetailsState): List<String> {
    val prefs = LocalDisplayPrefs.current
    return listOfNotNull(
        DetailsFacts.networkLine(show).takeIf { prefs.shows(DetailsPart.NETWORK) },
        DetailsFacts.progress(state.allEpisodes)?.takeIf { prefs.shows(DetailsPart.HISTORY) }?.let { DetailsFacts.lastWatchedLine(it.lastWatchedMs, System.currentTimeMillis(), offset()) },
    ).map { it.text() }.filter { it.isNotBlank() }
}

/** What a Steady page keeps off its first screen, under its first row: a show's network and creators and when it was last watched, a film's or episode's file. */
@Composable
internal fun SteadyDetails(item: MediaItem, state: DetailsState, modifier: Modifier = Modifier) {
    if (item.kind == ItemKind.SERIES) { Quiet(steadyShowDetails(item, state).joinToString("   ·   "), modifier.fillMaxWidth(), maxLines = 2); return }
    Column(modifier) {
        Text(stringResource(R.string.details_parts_technical), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp))
        TechnicalLines(item)
    }
}

/** At the foot of a side panel page's rows: all of what its panel had only part of the room for (who made it, when it was watched, the file; a show's network and creators). */
@Composable
internal fun SideDetails(item: MediaItem, state: DetailsState, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (item.isPlayable) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { CreditsLine(item); HistoryLine(item, state.watches) }
        SteadyDetails(item, state)
    }
}

/** The device's offset from UTC now, so "today" and "yesterday" are the viewer's. */
internal fun offset(): Long = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()).toLong()

/** A season page's line: "2018–2019 · 10 episodes · 7h 30m · 3 watched", time left when wanted. */
@Composable
internal fun SeasonFactsLine(episodes: List<MediaItem>) {
    val prefs = LocalDisplayPrefs.current
    if (!prefs.shows(DetailsPart.SEASON_FACTS)) return
    val facts = DetailsFacts.seasonFacts(episodes, withLeft = prefs.shows(DetailsPart.TIME_LEFT)) ?: return
    val watched = episodes.count { !it.isMissing && it.user.played }
    val line = listOfNotNull(facts.text(), pluralStringResource(R.plurals.details_parts_watched, watched, watched).takeIf { watched > 0 }).joinToString(" · ")
    if (LocalSideFit.current != null) dev.nitrate.tv.ui.components.PackedLines(line.split(" · "), "  ·  ", lookType.fact, lookType.quiet, 2)
    else Text(
        line,
        style = LocalLookType.current?.fact ?: MaterialTheme.typography.titleMedium, color = lookType.quiet,
    )
}

/** An episode's line under its title: "Directed by … · Written by …" (nothing for an episode still a spoiler). */
@Composable
internal fun CreditsLine(item: MediaItem) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.CREDITS)) return
    if (dev.nitrate.tv.ui.partners.spoilerSafe(item).spoiler) return
    DetailsFacts.creditLine(DetailsFacts.credits(item))?.let { Quiet(it.text()) }
}

/** "◀ S2:E3" and "S2:E5 ▶": the episodes either side in viewing order, by number only. */
@Composable
internal fun EpisodeNeighbours(item: MediaItem, state: DetailsState, onOpen: (MediaItem) -> Unit) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.NEIGHBOURS)) return
    val (before, after) = DetailsFacts.neighbours(item, state.allEpisodes)
    if (before == null && after == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        before?.let { b -> OutlinedButton(onClick = { onOpen(b) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp), modifier = Modifier.height(36.dp)) { Text("◀  " + DetailsFacts.label(b).text(), style = MaterialTheme.typography.titleSmall) } }
        after?.let { a -> OutlinedButton(onClick = { onOpen(a) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp), modifier = Modifier.height(36.dp)) { Text(DetailsFacts.label(a).text() + "  ▶", style = MaterialTheme.typography.titleSmall) } }
    }
}

/** A film's or episode's file in a few quiet lines. */
@Composable
internal fun TechnicalLines(item: MediaItem) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.TECHNICAL)) return
    val lines = item.facts?.let(DetailsFacts::technical).orEmpty()
    if (lines.isEmpty()) return
    // The side panel has room for what matters most, the picture; the rest is at the foot of its rows ([SideDetails]).
    if (LocalSideFit.current != null) { Text(lines.first().text(), style = lookType.file, color = lookType.faint, maxLines = 1, overflow = TextOverflow.Ellipsis); return }
    // In a look, side by side as far as they fit: one or two calm lines rather than a list.
    if (LocalLookType.current != null) dev.nitrate.showviews.look.LookWrapping(gap = 24.dp, lineGap = 2.dp, centred = dev.nitrate.tv.ui.components.LocalCentred.current) {
        lines.forEach { Text(it.text(), style = lookType.file, color = lookType.faint, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    } else Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEach { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/**
 * Catalogue's panel: the file's technical facts (picture, each audio track, subtitles, container and
 * size) under a heading, on the theme's raised surface. Nothing when the file says nothing.
 */
@Composable
internal fun TechnicalPanel(item: MediaItem, modifier: Modifier = Modifier) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.TECHNICAL)) return
    val lines = item.facts?.let(DetailsFacts::technical).orEmpty()
    if (lines.isEmpty()) return
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f), shape)
            .border(1.dp, MaterialTheme.colorScheme.border, shape)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(R.string.details_parts_technical), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        lines.forEach { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

/** "Watched twice · last 12 Mar 2025" for a film or episode. */
@Composable
internal fun HistoryLine(item: MediaItem, watches: dev.nitrate.core.diary.OwnWatches?) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.HISTORY)) return
    DetailsFacts.historyLine(item.user, watches, System.currentTimeMillis(), offset())?.let { Quiet(it.text()) }
}

/** "Ends 22:42" for what Play starts, from where it was left. */
@Composable
internal fun FinishTime(target: MediaItem?) {
    finishText(target)?.let { Quiet(it) }
}

/** "Ends 8:32 PM": when what Play starts would end, where End time and the page's own part say so. */
@Composable
internal fun finishText(target: MediaItem?): String? {
    // What's shown's End time, and the details page's own part.
    val prefs = LocalDisplayPrefs.current
    if (!prefs.endTime || !prefs.shows(DetailsPart.FINISH)) return null
    val at = DetailsFacts.endsAtMs(target, System.currentTimeMillis()) ?: return null
    return stringResource(R.string.details_parts_ends_at, android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(java.util.Date(at)))
}

/** A film's or episode's chapters: OK plays from one. An episode still a spoiler shows them blurred and numbered only. */
@Composable
internal fun ChaptersRow(item: MediaItem, repository: MediaServer, onPlayFrom: (MediaItem, Long) -> Unit) {
    if (!LocalDisplayPrefs.current.shows(DetailsPart.CHAPTERS) || item.chapters.size < 2) return
    val hidden = dev.nitrate.tv.ui.partners.spoilerStill(item) || dev.nitrate.tv.ui.partners.spoilerSafe(item).spoiler || dev.nitrate.tv.ui.partners.descriptionHidden(item)
    Column {
        RowTitle(stringResource(R.string.details_parts_chapters))
        // No chapter has a picture (the server made none): a row of empty frames said nothing, so
        // each chapter is a small button with its name and where it starts.
        if (item.chapters.none { it.imageTag != null }) {
            LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(item.chapters) { i, chapter ->
                    val name = if (hidden || chapter.name.isBlank()) stringResource(R.string.details_parts_chapter_number, i + 1) else chapter.name
                    OutlinedButton(onClick = { onPlayFrom(item, chapter.startMs) }, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
                        Column(Modifier.widthIn(max = 240.dp)) {
                            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // The button's own colour, faded: readable on its focused fill too.
                            Text(formatClock(chapter.startMs), style = MaterialTheme.typography.labelSmall, color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.72f))
                        }
                    }
                }
            }
            return@Column
        }
        LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(item.chapters) { i, chapter ->
                val name = if (hidden || chapter.name.isBlank()) stringResource(R.string.details_parts_chapter_number, i + 1) else chapter.name
                Column(Modifier.width(220.dp)) {
                    Card(onClick = { onPlayFrom(item, chapter.startMs) }, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
                            val url = chapter.imageTag?.let { repository.chapterImageUrl(item, i, 440) }
                            if (url != null) AsyncImage(url, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(if (hidden) Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp) else Modifier))
                            else Text("${i + 1}", style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                    Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(formatClock(chapter.startMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * The Mix panel (Companion feature `mix`): how a film's or episode's dialogue sits in its mix, as the
 * server measured it overnight: four figures, a line on what they mean, and one unmarked chart
 * through the whole title (core [dev.nitrate.core.playback.MixFacts], show-views
 * [dev.nitrate.showviews.MixChart]); OK switches between how loud the dialogue is and how much body
 * the voice has. Focusable, so the D-pad brings it into view. Nothing in it names or marks a scene,
 * and nothing shows until the title has been measured.
 */
@Composable
internal fun MixPanel(report: dev.nitrate.core.playback.MixReport, modifier: Modifier = Modifier) {
    val facts = dev.nitrate.core.playback.MixFacts
    val bodyShown = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val body = bodyShown.value
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val dialogue = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.border.copy(alpha = 0.5f)
    val spoken = facts.spoken(report).text()
    // Dark glass in the title's colour, like every panel (docs/design.md), never the theme's own surface,
    // which on a bright theme turned the panel into a slab of its colour. Full width, so focus frames it
    // in the theme's focus colour rather than growing it past the page's edges.
    val tokens = dev.nitrate.tv.ui.theme.LocalThemeTokens.current
    val corners = RoundedCornerShape(tokens.cornerLarge.dp)
    val clear = androidx.compose.ui.graphics.Color.Transparent
    Card(
        onClick = { bodyShown.value = !bodyShown.value },
        modifier = modifier.fillMaxWidth().then(Modifier.glassPanel()),
        shape = androidx.tv.material3.CardDefaults.shape(corners),
        colors = androidx.tv.material3.CardDefaults.colors(containerColor = clear, focusedContainerColor = clear, pressedContainerColor = clear),
        scale = androidx.tv.material3.CardDefaults.scale(focusedScale = 1f),
        border = androidx.tv.material3.CardDefaults.border(
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, androidx.compose.ui.graphics.Color(tokens.focus)), shape = corners),
        ),
    ) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.details_mix_title), style = MaterialTheme.typography.labelLarge, color = dialogue)
            Text(facts.summary(report).text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                facts.figures(report).forEach { f ->
                    Column(Modifier.weight(1f)) {
                        Text(f.value.text(), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(f.label.text(), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Text(
                stringResource(if (body) R.string.details_mix_body else R.string.details_mix_loudness) + "  ·  " +
                    stringResource(if (body) R.string.details_mix_ok_loudness else R.string.details_mix_ok_body),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                val entries = if (body) listOf(dialogue to R.string.details_mix_dialogue, muted to R.string.details_mix_usual)
                else listOf(dialogue to R.string.details_mix_dialogue, muted to R.string.details_mix_others)
                entries.forEach { (color, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(18.dp).height(2.dp).background(color, RoundedCornerShape(1.dp)))
                        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            if (body) dev.nitrate.showviews.MixChart(
                report.points, listOf(dev.nitrate.showviews.MixLine(dialogue) { it.bodyDb }),
                facts.BODY_LO, facts.BODY_HI, 4.0, listOf(report.bodyDb), grid, muted, spoken, height = 120.dp,
            ) else dev.nitrate.showviews.MixChart(
                report.points,
                listOf(dev.nitrate.showviews.MixLine(muted) { it.othersLufs }, dev.nitrate.showviews.MixLine(dialogue) { it.dialogueLufs }),
                facts.LOUD_LO, facts.LOUD_HI, 10.0, listOf(report.dialogueLufs), grid, muted, spoken, height = 120.dp,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatClock(report.points.firstOrNull()?.atMs ?: 0), style = MaterialTheme.typography.labelSmall, color = muted)
                Text(facts.source(report).text(), style = MaterialTheme.typography.labelSmall, color = muted)
                Text(formatClock(report.points.lastOrNull()?.atMs ?: 0), style = MaterialTheme.typography.labelSmall, color = muted)
            }
        }
    }
}

