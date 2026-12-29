package dev.nitrate.tv.ui.details

import dev.nitrate.android.words.text
import dev.nitrate.tv.ui.components.onPlayKey
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.tv.material3.ListItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import kotlinx.coroutines.launch
import dev.nitrate.core.playback.audioChoices
import dev.nitrate.core.playback.subtitleChoices
import androidx.compose.runtime.rememberCoroutineScope
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.android.viewmodel.DetailsState
import dev.nitrate.android.viewmodel.DetailsViewModel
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.focusable
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.tv.ui.player.PlaybackInfoPanel
import dev.nitrate.core.model.MediaKind
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.Card
import coil3.compose.AsyncImage
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.MediaServer
import dev.nitrate.tv.ui.components.Backdrop
import dev.nitrate.tv.ui.components.GenreLine
import dev.nitrate.tv.ui.components.ItemMetaLine
import dev.nitrate.tv.ui.components.MediaCard
import dev.nitrate.tv.ui.components.TitleOrLogo
import dev.nitrate.tv.ui.components.RoundAction
import dev.nitrate.tv.ui.components.Crumb
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.Person
import dev.nitrate.core.model.ImageKind
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

@Composable
internal fun SeasonSelector(seasons: List<MediaItem>, selected: Int, onSelect: (Int) -> Unit) {
    val selectedChip = remember { FocusRequester() }
    var rowEntered by remember { mutableStateOf(false) }
    LazyRow(
        // Coming in from above lands on the season shown (then the last one focused).
        modifier = Modifier.focusRestorer(selectedChip).onFocusChanged { rowEntered = it.hasFocus },
        contentPadding = PaddingValues(horizontal = PagePadding),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(seasons, key = { _, s -> s.id }) { index, season ->
            // Moving along the chips switches season, so the D-pad alone browses them; arriving
            // from above lands on the season already shown, so it doesn't switch on the way in.
            FilterChip(
                selected = index == selected,
                onClick = { onSelect(index) },
                modifier = Modifier
                    .then(if (index == selected) Modifier.focusRequester(selectedChip) else Modifier)
                    .onFocusChanged { if (it.isFocused && rowEntered) onSelect(index) },
            ) {
                Text(season.name.ifBlank { stringResource(R.string.details_rows_season_number, season.indexNumber.toString()) })
            }
        }
    }
}

/** Opens a person's page from the cast on a details page; provided where the page is shown (`NitrateNavHost`). */
val LocalOpenPerson = androidx.compose.runtime.staticCompositionLocalOf<((Person) -> Unit)?> { null }

@Composable
internal fun PersonCard(person: Person, imageUrl: String?, modifier: Modifier = Modifier) {
    val openPerson = LocalOpenPerson.current
    Column {
        Card(
            onClick = { openPerson?.invoke(person) },
            modifier = modifier.padding(bottom = 6.dp).height(150.dp).aspectRatio(2f / 3f),
        ) {
            if (imageUrl != null) {
                AsyncImage(
                    imageUrl,
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Text(person.name.orEmpty().split(" ").mapNotNull { it.firstOrNull() }.take(2).joinToString(""), style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        Text(person.name.orEmpty(), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(100.dp))
        person.role?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(100.dp))
        }
    }
}

@Composable
internal fun RowTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = PagePadding, bottom = 12.dp))
}

/**
 * A show's page: its seasons as cards, each with how far through it the user is; OK opens the season's
 * page. Coming down into the row lands on [current] (the season of the episode Play starts), not
 * whichever card happens to sit under the button above; after that, on the card last focused there.
 */
@Composable
internal fun SeasonsRow(show: MediaItem, seasons: List<MediaItem>, repository: MediaServer, onOpen: (MediaItem) -> Unit, current: String? = null, lastSeason: String? = null, titled: Boolean = true, cardWidth: androidx.compose.ui.unit.Dp = 150.dp) {
    Column {
        if (titled) RowTitle(stringResource(R.string.details_rows_seasons))
        // How far through each season goes with "Watched so far" (off: just its size).
        val progress = LocalDisplayPrefs.current.shows(dev.nitrate.core.details.DetailsPart.PROGRESS)
        val start = seasons.indexOfFirst { it.id == current }.coerceAtLeast(0)
        // Another season to land on (back from looking at it): the row starts there afresh, not where it was left.
        androidx.compose.runtime.key(lastSeason) {
        val here = remember { FocusRequester() }
        LazyRow(
            state = androidx.compose.foundation.lazy.rememberLazyListState((start - 1).coerceAtLeast(0)),
            contentPadding = PaddingValues(horizontal = PagePadding),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.focusRestorer(here),
        ) {
            items(seasons, key = { it.id }) { season ->
                MediaCard(
                    modifier = if (season.id == seasons[start].id) Modifier.focusRequester(here) else Modifier,
                    item = dev.nitrate.core.details.ShowPages.seasonCard(season, withProgress = progress),
                    imageUrl = repository.imageUrl(season, ImageKind.PRIMARY, 360) ?: repository.imageUrl(show, ImageKind.PRIMARY, 360),
                    width = cardWidth,
                    aspectRatio = 2f / 3f,
                    title = season.name.ifBlank { stringResource(R.string.details_rows_season_number, season.indexNumber.toString()) },
                    // How long it is where a small card (the side panel's) has no room for how far through it: its bar says that.
                    subtitle = (if (progress && (cardWidth >= 120.dp || season.user.played)) dev.nitrate.core.details.ShowPages.seasonLine(season) else dev.nitrate.core.details.ShowPages.seasonSize(season)).text().ifEmpty { null },
                    onClick = { onOpen(season.copy(kind = ItemKind.SEASON, seriesId = season.seriesId ?: show.id)) },
                )
            }
        }
        }
    }
}

/** The page's people (cast and crew, cast so far, or an episode's), headed by [title] when given. */
@Composable
internal fun CastRow(people: List<Person>, repository: MediaServer, title: String?) {
    Column {
        title?.let { RowTitle(it) }
        val first = remember { FocusRequester() }
        LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.focusRestorer(first)) {
            itemsIndexed(people, key = { i, it -> "$i:${it.id}" }) { i, person -> PersonCard(person, repository.personImageUrl(person), if (i == 0) Modifier.focusRequester(first) else Modifier) }
        }
    }
}

/** Trailers and other extras; OK plays one. */
@Composable
internal fun ExtrasRow(extras: List<MediaItem>, repository: MediaServer, onPlay: (MediaItem, Boolean) -> Unit, title: String?) {
    Column {
        title?.let { RowTitle(it) }
        val first = remember { FocusRequester() }
        LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.focusRestorer(first)) {
            items(extras, key = { it.id }) { x ->
                MediaCard(
                    modifier = if (x.id == extras.first().id) Modifier.focusRequester(first) else Modifier,
                    item = x,
                    imageUrl = repository.imageUrl(x, ImageKind.THUMB, 360) ?: repository.backdropUrl(x, 640) ?: repository.imageUrl(x, ImageKind.PRIMARY, 360),
                    width = 260.dp,
                    aspectRatio = 16f / 9f,
                    title = x.name,
                    subtitle = listOfNotNull(x.extraType, x.runtimeMs?.let { formatRuntime(it).text() }).joinToString(" · "),
                    onClick = { onPlay(x, true) },
                )
            }
        }
    }
}

/** More like this. */
@Composable
internal fun SimilarRow(similar: List<MediaItem>, repository: MediaServer, onOpen: (MediaItem) -> Unit, title: String?) {
    Column {
        title?.let { RowTitle(it) }
        val first = remember { FocusRequester() }
        LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.focusRestorer(first)) {
            items(similar, key = { it.id }) { one ->
                MediaCard(modifier = if (one.id == similar.first().id) Modifier.focusRequester(first) else Modifier, item = one, imageUrl = repository.imageUrl(one, ImageKind.PRIMARY, 360), width = 140.dp, aspectRatio = 2f / 3f, onClick = { onOpen(one) })
            }
        }
    }
}

/**
 * One episode on a season's page: its still, number and name, runtime (or when it airs) and
 * description, spoiler-safe (an episode not seen yet is "Episode 5", blurred, its description held
 * back). OK opens the episode's page; the remote's Play key plays it.
 */
@Composable
internal fun EpisodeLine(
    episode: MediaItem,
    imageUrl: String?,
    onOpen: () -> Unit,
    onPlay: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** The episode Play starts on its season's page: marked "Next up". */
    upNext: Boolean = false,
) {
    val prefs = LocalDisplayPrefs.current
    val blurred = dev.nitrate.tv.ui.partners.spoilerStill(episode)
    val hideText = dev.nitrate.tv.ui.partners.descriptionHidden(episode)
    val progress = episode.user.playedPercentage?.toFloat()?.div(100f)?.takeIf { it > 0f && it < 1f && prefs.progress != dev.nitrate.core.pages.ProgressStyle.NONE }
    androidx.tv.material3.Surface(
        onClick = onOpen,
        // Its picture lines up with the page's edge; the focus fill reaches a little past it.
        modifier = modifier.padding(horizontal = PagePadding - 10.dp).fillMaxWidth(0.82f).onPlayKey(onPlay),
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.tv.material3.MaterialTheme.shapes.medium),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
        ),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface)),
        ),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) {
        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.width(240.dp).aspectRatio(16f / 9f)
                    .clip(androidx.tv.material3.MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (imageUrl != null) AsyncImage(
                    imageUrl, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().then(if (blurred) Modifier.blur(dev.nitrate.core.partners.Spoilers.BLUR_DP.dp) else Modifier),
                )
                if (progress != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(dev.nitrate.tv.ui.theme.scrim(0.60f))) {
                    Box(Modifier.fillMaxWidth(progress).height(4.dp).background(MaterialTheme.colorScheme.primary))
                }
                if (episode.user.played && prefs.watchedMarks) Text(
                    "✓", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                        .background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small).padding(horizontal = 6.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val special = dev.nitrate.core.details.DetailsFacts.isSpecial(episode)
                Text(
                    when {
                        // A special placed in this season: marked, by its own number.
                        special -> listOfNotNull(stringResource(R.string.details_rows_special), episode.name.takeIf { !episode.spoiler && !it.isNullOrBlank() }).joinToString(" · ")
                        episode.spoiler -> episode.name.orEmpty()
                        else -> listOfNotNull(episode.indexNumber?.let { "$it." }, episode.name).joinToString(" ")
                    },
                    style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                // Runtime (or when it airs), the air date and its own rating, each only when wanted; no rating on a spoiler.
                val now = System.currentTimeMillis()
                listOfNotNull(
                    (dev.nitrate.core.model.AirDates.status(episode, now) ?: episode.runtimeMs?.let(::formatRuntime))?.text(),
                    dev.nitrate.core.details.DetailsFacts.airDate(episode, now)?.text().takeIf { !episode.isMissing && prefs.shows(dev.nitrate.core.details.DetailsPart.AIR_DATES) },
                    dev.nitrate.core.details.DetailsFacts.rating(episode).takeIf { prefs.shows(dev.nitrate.core.details.DetailsPart.EPISODE_RATINGS) && prefs.communityRating },
                ).joinToString("  ·  ").ifBlank { null }.let { facts ->
                    if (upNext || facts != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        if (upNext) Text(
                            stringResource(R.string.details_rows_next_up) + if (facts != null) "  ·  " else "",
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        )
                        if (facts != null) Text(facts, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                dev.nitrate.tv.ui.partners.plotOf(episode)?.takeIf { it.isNotBlank() && !hideText && !episode.spoiler }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
