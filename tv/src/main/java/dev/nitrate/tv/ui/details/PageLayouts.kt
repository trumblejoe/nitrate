package dev.nitrate.tv.ui.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.viewmodel.DetailsState
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.details.DetailsFacts
import dev.nitrate.core.details.DetailsPart
import dev.nitrate.core.details.ShowPages
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.Person
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.components.MediaCard
import dev.nitrate.tv.ui.components.onPlayKey
import dev.nitrate.tv.ui.partners.descriptionHidden
import dev.nitrate.tv.ui.partners.plotOf
import dev.nitrate.tv.ui.partners.spoilerSafe
import dev.nitrate.tv.ui.partners.spoilerStill
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton

/*
 * The arrangements a show's page and a season's page can take besides Classic (Settings → Display → Details
 * pages → Show pages / Season pages, `DisplayPrefs.showLayout` / `seasonLayout`). They use the same
 * header (Play, More and the rest) and the same rows; only where things sit changes.
 */

/** A show page's parts under tabs (Cinematic, Poster and tabs). */
internal enum class ShowTab { EPISODES, SEASONS, CAST, EXTRAS, SIMILAR }

/**
 * Chips that choose what shows under them. Moving along them chooses (the D-pad alone browses);
 * coming in from above or below lands on the one chosen, so it doesn't change on the way in.
 */
@Composable
internal fun ChipTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val selectedChip = remember { FocusRequester() }
    var entered by remember { mutableStateOf(false) }
    LazyRow(
        modifier = Modifier.focusRestorer(selectedChip).onFocusChanged { entered = it.hasFocus },
        contentPadding = PaddingValues(horizontal = PagePadding),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(labels) { index, label ->
            FilterChip(
                selected = index == selected,
                onClick = { onSelect(index) },
                modifier = Modifier
                    .then(if (index == selected) Modifier.focusRequester(selectedChip) else Modifier)
                    .onFocusChanged { if (it.isFocused && entered) onSelect(index) },
            ) { Text(label) }
        }
    }
}

/** A show's episodes, seasons, cast, extras and similar titles, one at a time under [ChipTabs]. */
@Composable
internal fun ShowTabs(
    show: MediaItem,
    state: DetailsState,
    repository: MediaServer,
    people: List<Person>,
    peopleTitle: String,
    first: ShowTab,
    current: String?,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem, Boolean) -> Unit,
) {
    val prefs = LocalDisplayPrefs.current
    val tabs = buildList {
        if (state.episodes.isNotEmpty()) add(ShowTab.EPISODES)
        if (state.seasons.isNotEmpty()) add(ShowTab.SEASONS)
        if (people.isNotEmpty()) add(ShowTab.CAST)
        if (state.extras.isNotEmpty()) add(ShowTab.EXTRAS)
        if (state.similar.isNotEmpty() && prefs.similar) add(ShowTab.SIMILAR)
    }
    if (tabs.isEmpty()) return
    var chosen by rememberSaveable { mutableStateOf(first) }
    val shown = chosen.takeIf { it in tabs } ?: first.takeIf { it in tabs } ?: tabs.first()
    val season = state.seasons.getOrNull(state.selectedSeason)
    val labels = tabs.map { tab ->
        when (tab) {
            ShowTab.EPISODES -> season?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.layouts_episodes)
            ShowTab.SEASONS -> stringResource(R.string.details_rows_seasons)
            ShowTab.CAST -> peopleTitle
            ShowTab.EXTRAS -> stringResource(R.string.details_screen_extras)
            ShowTab.SIMILAR -> stringResource(R.string.details_screen_more_like_this)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ChipTabs(labels, tabs.indexOf(shown)) { chosen = tabs[it] }
        when (shown) {
            ShowTab.EPISODES -> EpisodeCardsRow(state, repository, onOpen, onPlay)
            ShowTab.SEASONS -> SeasonsRow(show, state.seasons, repository, onOpen, current, titled = false)
            ShowTab.CAST -> CastRow(people, repository, title = null)
            ShowTab.EXTRAS -> ExtrasRow(state.extras, repository, onPlay, title = null)
            ShowTab.SIMILAR -> SimilarRow(state.similar, repository, onOpen, title = null)
        }
    }
}

/** The chosen season's episodes as pictures in a row; coming down into it lands on the one Play starts. */
@Composable
private fun EpisodeCardsRow(state: DetailsState, repository: MediaServer, onOpen: (MediaItem) -> Unit, onPlay: (MediaItem, Boolean) -> Unit) {
    val playable = state.episodes.filter { !it.isMissing }
    val target = playable.firstOrNull { it.id == state.nextUp?.id } ?: playable.firstOrNull { !it.user.played } ?: playable.firstOrNull()
    val start = state.episodes.indexOfFirst { it.id == target?.id }.coerceAtLeast(0)
    val here = remember { FocusRequester() }
    val safe = spoilerSafe(state.episodes)
    LazyRow(
        state = rememberLazyListState((start - 1).coerceAtLeast(0)),
        contentPadding = PaddingValues(horizontal = PagePadding),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.focusRestorer(here),
    ) {
        items(safe, key = { it.id }) { episode ->
            MediaCard(
                item = episode,
                imageUrl = repository.imageUrl(episode, ImageKind.PRIMARY, 360),
                width = 260.dp,
                aspectRatio = 16f / 9f,
                title = episodeTitle(episode),
                subtitle = episodeSubtitle(episode, upNext = episode.id == target?.id && playable.any { it.user.played || it.user.positionMs > 0 }),
                onClick = { onOpen(episode) },
                onPlay = { if (episode.isPlayable) onPlay(episode, false) },
                modifier = if (episode.id == state.episodes.getOrNull(start)?.id) Modifier.focusRequester(here) else Modifier,
            )
        }
    }
}

/** "4. Nitrate Burns", "Special · The Lost Reel", or "Episode 4" while it's a spoiler. */
@Composable
internal fun episodeTitle(episode: MediaItem): String = when {
    DetailsFacts.isSpecial(episode) -> listOfNotNull(stringResource(R.string.details_rows_special), episode.name.takeIf { !episode.spoiler && it.isNotBlank() }).joinToString(" · ")
    episode.spoiler -> episode.name
    else -> listOfNotNull(episode.indexNumber?.let { "$it." }, episode.name).joinToString(" ")
}

/** "Next up · 42m", the runtime, or when it airs. */
@Composable
private fun episodeSubtitle(episode: MediaItem, upNext: Boolean): String? {
    val facts = (dev.nitrate.core.model.AirDates.status(episode, System.currentTimeMillis()) ?: episode.runtimeMs?.let(::formatRuntime))?.text()
    return listOfNotNull(stringResource(R.string.details_rows_next_up).takeIf { upNext }, facts).joinToString(" · ").ifEmpty { null }
}

/** Poster and tabs: the show's poster with a few facts under it, beside the header. */
@Composable
internal fun PosterSide(show: MediaItem, state: DetailsState, repository: MediaServer, modifier: Modifier = Modifier) {
    val prefs = LocalDisplayPrefs.current
    Column(modifier.padding(start = PagePadding, top = 72.dp).width(210.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f), MaterialTheme.shapes.medium),
        ) {
            repository.imageUrl(show, ImageKind.PRIMARY, 480)?.let {
                AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        val years = show.productionYear?.let { y -> show.endYear?.takeIf { it != y }?.let { "$y–$it" } ?: "$y" }
        val seasons = state.seasons.count { it.indexNumber != 0 }
        listOfNotNull(
            years?.let { stringResource(R.string.layouts_fact_year) to it },
            show.officialRating?.let { stringResource(R.string.layouts_fact_rated) to it },
            seasons.takeIf { it > 0 }?.let { stringResource(R.string.layouts_stat_seasons) to "$it" },
            show.communityRating?.takeIf { prefs.communityRating }?.let { stringResource(R.string.layouts_stat_rating) to "%.1f".format(it) },
        ).chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { (label, value) -> Fact(label, value, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Magazine: the show's numbers in a row: seasons, episodes, rating and how much of it is watched. */
@Composable
internal fun ShowStats(show: MediaItem, state: DetailsState) {
    val prefs = LocalDisplayPrefs.current
    val numbered = state.seasons.filter { it.indexNumber != 0 }
    val progress = DetailsFacts.progress(state.allEpisodes)
    val episodes = progress?.total ?: numbered.sumOf { it.childCount ?: 0 }.takeIf { it > 0 }
    val stats = listOfNotNull(
        numbered.size.takeIf { it > 0 }?.let { "$it" to stringResource(R.string.layouts_stat_seasons) },
        episodes?.let { "$it" to stringResource(R.string.layouts_stat_episodes) },
        show.communityRating?.takeIf { prefs.communityRating }?.let { "%.1f".format(it) to stringResource(R.string.layouts_stat_rating) },
        progress?.takeIf { prefs.shows(DetailsPart.PROGRESS) }?.let { stringResource(R.string.layouts_stat_percent, (it.share * 100).toInt()) to stringResource(R.string.layouts_stat_watched) },
    )
    if (stats.isEmpty()) return
    Row(Modifier.padding(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
        stats.forEachIndexed { i, (number, label) ->
            if (i > 0) Box(Modifier.padding(horizontal = 28.dp).width(1.dp).height(56.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)))
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(number, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface)
                Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Magazine: the show's artwork as a framed picture beside the title, rather than behind it. */
@Composable
internal fun FramedArt(url: String?, modifier: Modifier = Modifier) {
    Box(
        modifier.padding(top = 96.dp, end = PagePadding).fillMaxWidth().aspectRatio(16f / 10f)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f), RoundedCornerShape(18.dp)),
    ) {
        if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/**
 * List with preview: the season's episodes as short lines at the left, the one focused (or last
 * focused) large at the right with its description, Play and Episode details. OK on a line opens the
 * episode; the remote's Play key plays it.
 */
@Composable
internal fun SeasonListPreview(
    listed: List<MediaItem>,
    upNext: MediaItem?,
    repository: MediaServer,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safe = spoilerSafe(listed)
    var previewId by remember { mutableStateOf(upNext?.id) }
    val preview = safe.firstOrNull { it.id == previewId } ?: safe.firstOrNull { it.id == upNext?.id } ?: safe.firstOrNull() ?: return
    val here = remember { FocusRequester() }
    val start = safe.indexOfFirst { it.id == upNext?.id }.coerceAtLeast(0)
    Row(modifier.padding(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
        LazyColumn(
            state = rememberLazyListState((start - 2).coerceAtLeast(0)),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            // Its own scrolling stays its own: near the end, what it can't scroll isn't handed on to the page.
            modifier = Modifier.weight(0.42f).fillMaxSize().nestedScroll(KeepScrollHere).focusRestorer(here),
        ) {
            items(safe, key = { it.id }) { episode ->
                EpisodeShortLine(
                    episode,
                    upNext = episode.id == upNext?.id,
                    onFocus = { previewId = episode.id },
                    onOpen = { onOpen(episode) },
                    onPlay = { onPlay(episode, false) }.takeIf { episode.isPlayable },
                    modifier = if (episode.id == safe[start].id) Modifier.focusRequester(here) else Modifier,
                )
            }
        }
        Column(Modifier.weight(0.58f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EpisodeStill(preview, repository.imageUrl(preview, ImageKind.PRIMARY, 720), Modifier.fillMaxWidth(0.8f))
            EpisodeAbout(preview, lines = 3)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val resume = preview.user.positionMs.takeIf { it > 0 && !preview.user.played }
                Button(onClick = { onPlay(preview, false) }, enabled = preview.isPlayable) {
                    Text(resume?.let { stringResource(R.string.details_header_resume_from, formatClock(it)) } ?: stringResource(R.string.details_header_play))
                }
                OutlinedButton(onClick = { onOpen(preview) }) { Text(stringResource(R.string.layouts_episode_details)) }
            }
        }
    }
}

/** Takes whatever scrolling is left over, so a list inside the page never moves the page itself. */
private object KeepScrollHere : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource) = available
    override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity) = available
}

/** "4   Nitrate Burns   42m   ✓": one episode in List with preview. */
@Composable
private fun EpisodeShortLine(episode: MediaItem, upNext: Boolean, onFocus: () -> Unit, onOpen: () -> Unit, onPlay: (() -> Unit)?, modifier: Modifier = Modifier) {
    val prefs = LocalDisplayPrefs.current
    val played = episode.user.played
    Surface(
        onClick = onOpen,
        modifier = modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onFocus() }.onPlayKey(onPlay),
        shape = ClickableSurfaceDefaults.shape(MaterialTheme.shapes.small),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (upNext) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
    ) {
        val faded = if (played && !upNext) 0.6f else 1f
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val special = DetailsFacts.isSpecial(episode)
            Text(
                if (special) "S" else episode.indexNumber?.toString() ?: "–",
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = faded),
                modifier = Modifier.width(28.dp),
            )
            Text(
                if (episode.spoiler) episode.name else episode.name.ifBlank { episodeTitle(episode) },
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = faded),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (upNext) Text(stringResource(R.string.details_rows_next_up), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            else episode.runtimeMs?.let { Text(formatRuntime(it).text(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = faded)) }
            if (played && prefs.watchedMarks) Text("✓", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** An episode's picture, blurred while it's a spoiler, with its progress along the bottom. */
@Composable
private fun EpisodeStill(episode: MediaItem, url: String?, modifier: Modifier = Modifier) {
    val prefs = LocalDisplayPrefs.current
    val progress = episode.user.playedPercentage?.toFloat()?.div(100f)?.takeIf { it > 0f && it < 1f && prefs.progress != dev.nitrate.core.pages.ProgressStyle.NONE }
    Box(modifier.aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (url != null) AsyncImage(
            url, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().then(if (spoilerStill(episode)) Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp) else Modifier),
        )
        if (progress != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(dev.nitrate.tv.ui.theme.scrim(0.60f))) {
            Box(Modifier.fillMaxWidth(progress).height(5.dp).background(MaterialTheme.colorScheme.primary))
        }
    }
}

/** An episode's name, facts and description (held back while it's a spoiler). */
@Composable
private fun EpisodeAbout(episode: MediaItem, lines: Int, modifier: Modifier = Modifier) {
    val prefs = LocalDisplayPrefs.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(episodeTitle(episode), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val now = System.currentTimeMillis()
        listOfNotNull(
            (dev.nitrate.core.model.AirDates.status(episode, now) ?: episode.runtimeMs?.let(::formatRuntime))?.text(),
            DetailsFacts.airDate(episode, now)?.text().takeIf { !episode.isMissing && prefs.shows(DetailsPart.AIR_DATES) },
            DetailsFacts.rating(episode).takeIf { prefs.shows(DetailsPart.EPISODE_RATINGS) && prefs.communityRating },
        ).joinToString("  ·  ").takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val plot = plotOf(episode)?.takeIf { it.isNotBlank() && !descriptionHidden(episode) && !episode.spoiler }
        Text(
            plot.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = lines, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height((lines * 20).dp),
        )
    }
}

/**
 * Timeline: the show's seasons as ringed numbers (moving along them switches season), then the season's
 * episodes as large pictures in a row, the focused one described under its own name.
 */
@Composable
internal fun SeasonTimeline(
    state: DetailsState,
    listed: List<MediaItem>,
    upNext: MediaItem?,
    repository: MediaServer,
    onSelectSeason: (Int) -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem, Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        if (state.seasons.size > 1) SeasonBar(state.seasons, state.selectedSeason, onSelectSeason)
        val safe = spoilerSafe(listed)
        var focusedId by remember { mutableStateOf(upNext?.id) }
        val start = safe.indexOfFirst { it.id == upNext?.id }.coerceAtLeast(0)
        val here = remember { FocusRequester() }
        LazyRow(
            state = rememberLazyListState((start - 1).coerceAtLeast(0)),
            contentPadding = PaddingValues(horizontal = PagePadding),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            // Lined up along their feet, so the larger next one rises above the rest rather than hanging below.
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.focusRestorer(here),
        ) {
            items(safe, key = { it.id }) { episode ->
                // The next one larger; those already watched quieter, until focused. The focused one's description
                // sits under its own name (room kept under every picture, so nothing moves): everything about an
                // episode in one place, and Down goes straight on to the rest of the page.
                val next = episode.id == upNext?.id
                val quiet = episode.user.played && episode.id != focusedId
                val width = if (next) 420.dp else 320.dp
                Column(Modifier.width(width).graphicsLayer { alpha = if (quiet) 0.6f else 1f }) {
                    MediaCard(
                        item = episode,
                        imageUrl = repository.imageUrl(episode, ImageKind.PRIMARY, 480),
                        width = width,
                        aspectRatio = 16f / 9f,
                        title = episodeTitle(episode),
                        subtitle = episodeSubtitle(episode, upNext = episode.id == upNext?.id),
                        onFocus = { focusedId = episode.id },
                        onClick = { onOpen(episode) },
                        onPlay = { if (episode.isPlayable) onPlay(episode, false) },
                        modifier = if (safe.isNotEmpty() && episode.id == safe[start].id) Modifier.focusRequester(here) else Modifier,
                    )
                    val plot = plotOf(episode)?.takeIf { it.isNotBlank() && !descriptionHidden(episode) && !episode.spoiler }
                    Text(
                        if (episode.id == focusedId) plot.orEmpty() else "",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp).height(60.dp),
                    )
                }
            }
        }
    }
}

/** The seasons as one bar, each part as wide as the season is long and filled as far as it's watched. */
@Composable
private fun SeasonBar(seasons: List<MediaItem>, selected: Int, onSelect: (Int) -> Unit) {
    // "Season" and the seasons' numbers, each ringed as far as it's watched (a full ring: seen), the chosen one
    // filled; Specials are a star. Moving along them changes season.
    val chosen = remember { FocusRequester() }
    var entered by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.padding(horizontal = PagePadding).focusRestorer(chosen).onFocusChanged { entered = it.hasFocus },
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.season_bar_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        seasons.forEachIndexed { index, season ->
            val counts = ShowPages.watched(season)
            val share = counts?.let { (seen, total) -> seen / total.toFloat() } ?: if (season.user.played) 1f else 0f
            val isChosen = index == selected
            val name = season.name.ifBlank { stringResource(R.string.details_rows_season_number, season.indexNumber.toString()) }
            val progress = counts?.let { (seen, total) -> stringResource(R.string.season_bar_watched, seen, total) }
            Surface(
                onClick = { onSelect(index) },
                modifier = Modifier.size(44.dp)
                    .then(if (isChosen) Modifier.focusRequester(chosen) else Modifier)
                    .onFocusChanged { if (it.isFocused && entered) onSelect(index) }
                    .semantics(mergeDescendants = true) { contentDescription = name; progress?.let { stateDescription = it } },
                shape = ClickableSurfaceDefaults.shape(CircleShape),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (isChosen) Color.White else Color.Transparent,
                    focusedContainerColor = if (isChosen) Color.White else Color.White.copy(alpha = 0.2f),
                    contentColor = if (isChosen) Color.Black else Color.White,
                    focusedContentColor = if (isChosen) Color.Black else Color.White,
                ),
                border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), inset = (-4).dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
            ) {
                Box(
                    Modifier.fillMaxSize().drawBehind {
                        val stroke = 3.dp.toPx()
                        val inset = stroke / 2
                        val arc = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
                        val at = androidx.compose.ui.geometry.Offset(inset, inset)
                        if (!isChosen) drawArc(Color.White.copy(alpha = 0.2f), 0f, 360f, false, at, arc, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                        if (share > 0f) drawArc(accent, -90f, 360f * share, false, at, arc, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    val number = season.indexNumber?.takeIf { it > 0 }
                    if (number != null) Text(number.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    else androidx.tv.material3.Icon(androidx.compose.material.icons.Icons.Default.Star, null, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/**
 * Poster and grid: the season's poster at the left, with how far through it is, and its episodes three
 * to a row beside it. Coming down into the grid lands on the episode Play starts.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun SeasonGrid(
    show: MediaItem,
    season: MediaItem?,
    listed: List<MediaItem>,
    upNext: MediaItem?,
    repository: MediaServer,
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem, Boolean) -> Unit,
    /** How far (px) the grid's top has gone above the page's top: the poster keeps beside what's in view. */
    scrolledPast: () -> Int = { 0 },
) {
    val safe = spoilerSafe(listed)
    val upNextFocus = remember { FocusRequester() }
    var whole by remember { mutableStateOf(0) }
    var poster by remember { mutableStateOf(0) }
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 32.dp.toPx() }
    Row(Modifier.padding(horizontal = PagePadding).onSizeChanged { whole = it.height }, horizontalArrangement = Arrangement.spacedBy(36.dp)) {
        Column(
            Modifier.width(190.dp).onSizeChanged { poster = it.height }.graphicsLayer {
                val past = scrolledPast()
                translationY = if (past <= 0) 0f else (past + margin).coerceAtMost((whole - poster).coerceAtLeast(0).toFloat())
            },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f), MaterialTheme.shapes.medium),
            ) {
                (season?.let { repository.imageUrl(it, ImageKind.PRIMARY, 480) } ?: repository.imageUrl(show, ImageKind.PRIMARY, 480))?.let {
                    AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            val played = listed.filter { !it.isMissing }
            if (played.isNotEmpty() && LocalDisplayPrefs.current.shows(DetailsPart.PROGRESS)) {
                val share = played.count { it.user.played } / played.size.toFloat()
                Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f))) {
                    if (share > 0f) Box(Modifier.fillMaxWidth(share).height(5.dp).background(MaterialTheme.colorScheme.primary))
                }
            }
        }
        Column(
            Modifier.weight(1f)
                .focusProperties { enter = { if (upNext != null && it == FocusDirection.Down) upNextFocus else FocusRequester.Default } }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            safe.chunked(3).forEach { three ->
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    three.forEach { episode ->
                        key(episode.id) {
                            val isNext = episode.id == upNext?.id
                            MediaCard(
                                item = episode,
                                imageUrl = repository.imageUrl(episode, ImageKind.PRIMARY, 360),
                                width = null,
                                aspectRatio = 16f / 9f,
                                title = episodeTitle(episode),
                                subtitle = episodeSubtitle(episode, upNext = isNext),
                                onClick = { onOpen(episode) },
                                onPlay = { if (episode.isPlayable) onPlay(episode, false) },
                                modifier = Modifier.weight(1f).then(if (isNext) Modifier.focusRequester(upNextFocus) else Modifier),
                            )
                        }
                    }
                    repeat(3 - three.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
