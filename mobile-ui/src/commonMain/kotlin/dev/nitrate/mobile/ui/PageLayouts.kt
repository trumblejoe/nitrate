package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.android.viewmodel.DetailsState
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.details.DetailsFacts
import dev.nitrate.core.details.DetailsPart
import dev.nitrate.core.details.ShowPages
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.model.formatOneDecimal
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.season_bar_label
import dev.nitrate.mobile.ui.res.season_bar_watched
import dev.nitrate.mobile.ui.res.details_screen_play
import dev.nitrate.mobile.ui.res.details_screen_resume_from
import dev.nitrate.mobile.ui.res.details_screen_season_number
import dev.nitrate.mobile.ui.res.details_screen_special
import dev.nitrate.mobile.ui.res.details_screen_watched
import dev.nitrate.mobile.ui.res.details_screen_watched_in_group
import dev.nitrate.mobile.ui.res.details_screen_not_watched_in_group
import dev.nitrate.mobile.ui.res.layouts_episode_details
import dev.nitrate.mobile.ui.res.layouts_fact_rated
import dev.nitrate.mobile.ui.res.layouts_fact_year
import dev.nitrate.mobile.ui.res.layouts_next_up
import dev.nitrate.mobile.ui.res.layouts_stat_episodes
import dev.nitrate.mobile.ui.res.layouts_stat_percent
import dev.nitrate.mobile.ui.res.layouts_stat_rating
import dev.nitrate.mobile.ui.res.layouts_stat_seasons
import dev.nitrate.mobile.ui.res.layouts_stat_watched
import org.jetbrains.compose.resources.stringResource

// The arrangements a show's and a season's page can take (Display → Details pages → Show pages,
// Season pages), drawn the TV's way for touch: the same choices on every app.

/** Poster and tabs: which of the show's rows is shown under the tabs. */
internal enum class ShowTab { SEASONS, CAST, EXTRAS, SIMILAR }

/** A row of pills, one chosen: the show's tabs. */
@Composable
internal fun PillTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val accent = accentColor()
    LazyRow(modifier, contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(labels) { i, label ->
            val chosen = i == selected
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                color = if (chosen) contentOn(accent) else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clip(pillShape())
                    .background(if (chosen) accent else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .pressable({ onSelect(i) }, role = androidx.compose.ui.semantics.Role.Tab)
                    .semantics { this.selected = chosen }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }
}

/** An episode's name as the lists give it: "Special · Name", "Episode 5" while a spoiler, else "5. Name". */
@Composable
internal fun episodeTitle(episode: MediaItem): String = when {
    DetailsFacts.isSpecial(episode) -> listOfNotNull(stringResource(Res.string.details_screen_special), episode.name.takeIf { !episode.spoiler && it.isNotBlank() }).joinToString(" · ")
    episode.spoiler -> episode.name
    else -> "${episode.indexNumber ?: "–"}. ${episode.name}"
}

/** "Next up · 24m", or when it airs, or its length. */
@Composable
internal fun episodeSubtitle(episode: MediaItem, upNext: Boolean): String? {
    val facts = (dev.nitrate.core.model.AirDates.status(episode, dev.nitrate.android.nowMs()) ?: episode.runtimeMs?.let(::formatRuntime))?.text()
    return listOfNotNull(stringResource(Res.string.layouts_next_up).takeIf { upNext }, facts).joinToString(" · ").ifEmpty { null }
}

/** Poster and tabs: the show's poster beside its title and a few facts. */
@Composable
internal fun PosterHeader(show: MediaItem, state: DetailsState, server: MediaServer, wide: Boolean, title: @Composable () -> Unit) {
    val prefs = LocalDisplayPrefs.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(top = 72.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier.width(if (wide) 150.dp else 124.dp).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, Color.White.copy(alpha = 0.18f), MaterialTheme.shapes.medium),
        ) {
            server.imageUrl(show, ImageKind.PRIMARY, 480)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            title()
            val years = show.productionYear?.let { y -> show.endYear?.takeIf { it != y }?.let { "$y–$it" } ?: "$y" }
            val seasons = state.seasons.count { it.indexNumber != 0 }
            listOfNotNull(
                years?.let { stringResource(Res.string.layouts_fact_year) to it },
                show.officialRating?.let { stringResource(Res.string.layouts_fact_rated) to it },
                seasons.takeIf { it > 0 }?.let { stringResource(Res.string.layouts_stat_seasons) to "$it" },
                show.communityRating?.takeIf { prefs.communityRating }?.let { stringResource(Res.string.layouts_stat_rating) to formatOneDecimal(it.toDouble()) },
            ).chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { (label, value) -> Fact(label, value, Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Magazine: the show's artwork framed at the top, the title in large type and its numbers in a row. */
@Composable
internal fun MagazineHeader(show: MediaItem, state: DetailsState, art: String?, title: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 64.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Box(
            Modifier.padding(horizontal = ScreenPadding).fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(18.dp)),
        ) {
            if (art != null) AsyncImage(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.padding(horizontal = ScreenPadding)) { title() }
        ShowStats(show, state)
    }
}

/** The show's numbers in a row: seasons, episodes, rating and how much of it is watched. */
@Composable
private fun ShowStats(show: MediaItem, state: DetailsState) {
    val prefs = LocalDisplayPrefs.current
    val numbered = state.seasons.filter { it.indexNumber != 0 }
    val progress = DetailsFacts.progress(state.allEpisodes)
    val episodes = progress?.total ?: numbered.sumOf { it.childCount ?: 0 }.takeIf { it > 0 }
    val stats = listOfNotNull(
        numbered.size.takeIf { it > 0 }?.let { "$it" to stringResource(Res.string.layouts_stat_seasons) },
        episodes?.let { "$it" to stringResource(Res.string.layouts_stat_episodes) },
        show.communityRating?.takeIf { prefs.communityRating }?.let { formatOneDecimal(it.toDouble()) to stringResource(Res.string.layouts_stat_rating) },
        progress?.takeIf { prefs.shows(DetailsPart.PROGRESS) }?.let { stringResource(Res.string.layouts_stat_percent, (it.share * 100).toInt()) to stringResource(Res.string.layouts_stat_watched) },
    )
    if (stats.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), verticalAlignment = Alignment.CenterVertically) {
        stats.forEachIndexed { i, (number, label) ->
            if (i > 0) Box(Modifier.padding(horizontal = 14.dp).width(1.dp).height(40.dp).background(Color.White.copy(alpha = 0.2f)))
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(number, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/**
 * An episode's picture: blurred while a spoiler, the user's check when watched and how far in when
 * started. [width] null fills what it's given.
 */
@Composable
internal fun EpisodePicture(actions: AppActions, episode: MediaItem, modifier: Modifier = Modifier, play: Boolean = false) {
    val prefs = LocalDisplayPrefs.current
    Box(
        modifier.aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant).border(1.dp, Color.White.copy(alpha = 0.06f), MaterialTheme.shapes.medium),
    ) {
        val spoiler = spoilerStill(episode)
        actions.server.cardImage(episode, CardShape.WIDE, 360)?.let {
            AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(if (spoiler) Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp) else Modifier))
        }
        if (play && episode.isPlayable) Box(
            Modifier.align(Alignment.Center).size(40.dp).clip(CircleShape).background(scrim(0.53f)).pressable({ actions.playFromDetails(episode, false) }),
            Alignment.Center,
        ) { Icon(Icons.Default.PlayArrow, stringResource(Res.string.details_screen_play), tint = Color.White) }
        val pct = episode.user.playedPercentage?.toFloat()?.div(100f)
        if (pct != null && pct > 0f && !episode.user.played && prefs.progressBars) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(scrim(0.60f))) {
                Box(Modifier.fillMaxWidth(pct).height(3.dp).background(accentColor()))
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { WatchedMark(actions, episode) }
    }
}

/** An episode in a grid or a strip: its picture, name and "Next up · 24m"; tapping it does [onClick]. */
@Composable
internal fun EpisodeTile(actions: AppActions, episode: MediaItem, upNext: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, chosen: Boolean = false, described: Boolean = false) {
    Column(
        modifier.clip(MaterialTheme.shapes.medium)
            .then(if (chosen) Modifier.border(2.dp, Color.White, MaterialTheme.shapes.medium) else Modifier)
            .pressable(onClick).padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Described (Timeline's chosen episode): Play on its picture and its description under its name, so
        // everything about it sits together rather than in a block further down the page.
        EpisodePicture(actions, episode, Modifier.fillMaxWidth(), play = described && chosen)
        Column(Modifier.padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(episodeTitle(episode), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            episodeSubtitle(episode, upNext)?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = if (upNext) accentTextColor() else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (described && chosen) plotOf(episode)?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/**
 * List with preview, and Timeline's chosen episode: the episode large, with its facts, description,
 * Play (or Resume) and Episode details.
 */
@Composable
internal fun EpisodePreview(actions: AppActions, episode: MediaItem, upNext: Boolean, withPicture: Boolean, modifier: Modifier = Modifier) {
    val prefs = LocalDisplayPrefs.current
    Column(modifier.fillMaxWidth().padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (withPicture) EpisodePicture(actions, episode, Modifier.fillMaxWidth())
        Text(episodeTitle(episode), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val now = dev.nitrate.android.nowMs()
        listOfNotNull(
            stringResource(Res.string.layouts_next_up).takeIf { upNext },
            episode.runtimeMs?.let { formatRuntime(it).text() },
            DetailsFacts.airDate(episode, now)?.text().takeIf { !episode.isMissing && prefs.shows(DetailsPart.AIR_DATES) },
            DetailsFacts.rating(episode).takeIf { prefs.shows(DetailsPart.EPISODE_RATINGS) && prefs.communityRating },
        ).joinToString("  ·  ").ifBlank { null }?.let {
            Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        plotOf(episode)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (episode.isPlayable) {
                val resume = episode.user.positionMs.takeIf { it > 0 && !episode.user.played }
                PillButton(
                    resume?.let { stringResource(Res.string.details_screen_resume_from, formatClock(it)) } ?: stringResource(Res.string.details_screen_play),
                    Icons.Default.PlayArrow, primary = true, onClick = { actions.playFromDetails(episode, false) },
                )
            }
            PillButton(stringResource(Res.string.layouts_episode_details), null, primary = false, onClick = { actions.open(episode, "ep-${episode.id}") })
        }
    }
}

/** List with preview: an episode as one short line; the chosen one lit. */
@Composable
internal fun EpisodeLine(actions: AppActions, episode: MediaItem, upNext: Boolean, chosen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding - 8.dp, vertical = 2.dp).clip(MaterialTheme.shapes.small)
            .background(if (chosen) Color.White.copy(alpha = 0.10f) else Color.Transparent)
            .pressable(onClick).semantics { selected = chosen }.padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(episodeTitle(episode), style = MaterialTheme.typography.bodyLarge, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (upNext) Text(stringResource(Res.string.layouts_next_up), style = MaterialTheme.typography.labelMedium, color = accentTextColor())
        else if (hasWatchedMark(actions, episode)) WatchedMark(actions, episode)
        else episode.runtimeMs?.let { Text(formatRuntime(it).text(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Timeline: the episodes as large pictures in a row; tapping one chooses it, tapping the chosen one opens it. */
@Composable
internal fun EpisodeStrip(actions: AppActions, listed: List<MediaItem>, upNext: MediaItem?, chosen: MediaItem?, onChoose: (MediaItem) -> Unit, tileWidth: Dp) {
    val start = listed.indexOfFirst { it.id == (chosen ?: upNext)?.id }.coerceAtLeast(0)
    val row = rememberLazyListState(start)
    LazyRow(state = row, contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        itemsIndexed(listed, key = { _, e -> "strip-${e.id}" }) { _, episode ->
            val isChosen = episode.id == chosen?.id
            val next = episode.id == upNext?.id
            // The next one larger, the ones already seen dimmed: where the season is at a glance.
            EpisodeTile(
                actions, episode, upNext = next, chosen = isChosen, described = true,
                modifier = Modifier.width(if (next) tileWidth * 1.25f else tileWidth)
                    .graphicsLayer { alpha = if (episode.user.played && !isChosen) 0.6f else 1f },
                onClick = { if (isChosen) actions.open(episode, "ep-${episode.id}") else onChoose(episode) },
            )
        }
    }
}

/**
 * Timeline: the seasons as a short row of numbers after "Season", each ringed as far as it's watched (a full
 * ring: seen), the chosen one filled. Specials are a star.
 */
@Composable
internal fun SeasonBar(seasons: List<MediaItem>, selected: Int, onSelect: (Int) -> Unit, after: @Composable () -> Unit = {}) {
    val accent = accentColor()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(Res.string.season_bar_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        seasons.forEachIndexed { index, season ->
            val counts = ShowPages.watched(season)
            val share = counts?.let { (seen, total) -> seen / total.toFloat() } ?: if (season.user.played) 1f else 0f
            val isChosen = index == selected
            val name = season.name.ifBlank { stringResource(Res.string.details_screen_season_number, season.indexNumber.toString()) }
            val progress = counts?.let { (seen, total) -> stringResource(Res.string.season_bar_watched, seen, total) }
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .pressable({ onSelect(index) }, role = androidx.compose.ui.semantics.Role.Tab)
                    .semantics(mergeDescendants = true) { this.selected = isChosen; contentDescription = name; progress?.let { stateDescription = it } }
                    .drawBehind {
                        val stroke = 2.5.dp.toPx()
                        val inset = stroke / 2
                        val arc = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
                        val at = androidx.compose.ui.geometry.Offset(inset, inset)
                        if (isChosen) drawCircle(Color.White)
                        else drawArc(Color.White.copy(alpha = 0.18f), 0f, 360f, false, at, arc, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                        if (share > 0f) drawArc(accent, -90f, 360f * share, false, at, arc, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    },
                Alignment.Center,
            ) {
                val number = season.indexNumber?.takeIf { it > 0 }
                val ink = if (isChosen) Color.Black else Color.White
                if (number != null) Text(number.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = ink)
                else Icon(Icons.Default.Star, null, tint = ink, modifier = Modifier.size(18.dp))
            }
        }
        // Something for the season itself (Download), after its numbers.
        Spacer(Modifier.width(4.dp))
        after()
    }
}

/** Poster and grid: the season's poster beside its name, facts and how far through it is. */
@Composable
internal fun SeasonPosterLine(actions: AppActions, show: MediaItem, season: MediaItem, episodes: List<MediaItem>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(96.dp).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant).border(1.dp, Color.White.copy(alpha = 0.18f), MaterialTheme.shapes.medium),
        ) {
            (actions.server.cardImage(season, CardShape.POSTER) ?: actions.server.cardImage(show, CardShape.POSTER))?.let {
                AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(season.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            SeasonFactsLine(episodes)
            val shown = episodes.filter { !it.isMissing }
            val share = if (shown.isEmpty()) 0f else shown.count { it.user.played } / shown.size.toFloat()
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.2f))) {
                if (share > 0f) Box(Modifier.fillMaxWidth(share).height(4.dp).background(accentColor()))
            }
        }
    }
}

/** Entered from a watch group: the group's own record of [episode] (its people mark); else null. */
@Composable
private fun groupSees(actions: AppActions, episode: MediaItem): MediaItem? =
    groupMarkFor(actions, episode)?.let { dev.nitrate.core.partners.GroupMarks.asGroupSees(it, episode) }

@Composable
private fun hasWatchedMark(actions: AppActions, episode: MediaItem): Boolean =
    groupSees(actions, episode) != null || (episode.user.played && LocalDisplayPrefs.current.watchedMarks)

/** Group: the people mark (lit when watched in the group); Individual: the check when watched. Never both. */
@Composable
internal fun WatchedMark(actions: AppActions, episode: MediaItem) {
    val group = groupSees(actions, episode)
    if (group != null) Badge(NitrateIcons.Group, if (group.user.played) stringResource(Res.string.details_screen_watched_in_group) else stringResource(Res.string.details_screen_not_watched_in_group), lit = group.user.played)
    else if (episode.user.played && LocalDisplayPrefs.current.watchedMarks) Badge(Icons.Default.Check, stringResource(Res.string.details_screen_watched))
}
