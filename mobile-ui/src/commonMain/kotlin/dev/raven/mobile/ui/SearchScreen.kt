package dev.raven.mobile.ui

import dev.raven.mobile.ui.res.search_screen_unknown_artist
import dev.raven.mobile.ui.res.search_screen_singles
import dev.raven.mobile.ui.res.search_screen_artist_album
import dev.raven.core.pages.yearOf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.raven.core.model.MediaItem
import dev.raven.core.model.Person
import dev.raven.core.model.SearchResults
import dev.raven.core.search.CloseMatches
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.search_screen_albums
import dev.raven.mobile.ui.res.search_screen_artists
import dev.raven.mobile.ui.res.search_screen_audiobooks
import dev.raven.mobile.ui.res.search_screen_back
import dev.raven.mobile.ui.res.search_screen_books
import dev.raven.mobile.ui.res.search_screen_channels
import dev.raven.mobile.ui.res.search_screen_clear
import dev.raven.mobile.ui.res.search_screen_close
import dev.raven.mobile.ui.res.search_screen_close_people
import dev.raven.mobile.ui.res.search_screen_collections
import dev.raven.mobile.ui.res.search_screen_episodes
import dev.raven.mobile.ui.res.search_screen_failed
import dev.raven.mobile.ui.res.search_screen_load_failed
import dev.raven.mobile.ui.res.search_screen_movies
import dev.raven.mobile.ui.res.search_screen_nothing_matches
import dev.raven.mobile.ui.res.search_screen_people
import dev.raven.mobile.ui.res.search_screen_placeholder
import dev.raven.mobile.ui.res.search_screen_play_from_here
import dev.raven.mobile.ui.res.search_screen_playlists
import dev.raven.mobile.ui.res.search_screen_recent
import dev.raven.mobile.ui.res.search_screen_said_in
import dev.raven.mobile.ui.res.search_screen_shows
import dev.raven.mobile.ui.res.search_screen_songs
import dev.raven.mobile.ui.res.search_screen_title
import dev.raven.mobile.ui.res.search_screen_videos
import org.jetbrains.compose.resources.stringResource

/** Search as you type, across movies, shows, episodes, collections and people. */
@Composable
fun SearchScreen(actions: AppActions, modifier: Modifier = Modifier, initialQuery: String = "", autoFocus: Boolean = true) {
    val history = actions.container.searchHistory
    val recent by history.recent.collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var results by retained<Result<SearchResults>?>("search-results") { null }
    var resultsFor by retained("search-results-for") { "" }
    // Names close to what was typed (Companion plugin), where the search itself found little.
    var closest by retained("search-close") { CloseMatches() }
    val close = closest.beside(results?.getOrNull())
    var loading by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            results = null
            closest = CloseMatches()
            return@LaunchedEffect
        }
        // Back from a result: what was shown is still right.
        if (query == resultsFor && results?.isSuccess == true) return@LaunchedEffect
        delay(150) // A short pause in typing.
        loading = true
        var failed = false
        // Quick matches first (names and pictures, cheap for the server), then the full results.
        // A newer query cancels this one: not an error to show.
        try { results = Result.success(dev.raven.core.diagnostics.withQueryOrigin("Search") { actions.server.searchHints(query) }) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
        results = try { Result.success(dev.raven.core.diagnostics.withQueryOrigin("Search") { actions.server.search(query, actions.container.searchAreas()) }) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed = true; results?.takeIf { it.isSuccess } ?: Result.failure(e) }
        closest = if (!CloseMatches.wanted(query, results?.getOrNull())) CloseMatches()
        else try { dev.raven.core.diagnostics.withQueryOrigin("Search") { actions.server.closeMatches(query) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { CloseMatches() }
        if (!failed) resultsFor = query
        loading = false
    }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // "Search what people say" (Companion plugin): lines said in films and episodes.
    val companion by actions.container.companion.collectAsState()
    val linesOn = companion?.features?.contains(dev.raven.core.lines.SpokenLines.FEATURE) == true
    var lines by remember { mutableStateOf<List<dev.raven.core.lines.SpokenLine>>(emptyList()) }
    LaunchedEffect(query, linesOn) {
        lines = emptyList()
        if (!linesOn || query.trim().length < dev.raven.core.lines.SpokenLines.MIN_QUERY) return@LaunchedEffect
        delay(300)
        lines = try { actions.server.searchLines(query) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
    }

    fun openFromResults(item: MediaItem, key: String) {
        scope.launch { history.add(query) }
        actions.open(item, key)
    }

    TintedBackdrop(null, modifier, strength = 0.22f) {
        LazyColumn(contentPadding = PaddingValues(bottom = NavBarClearance + 24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            item {
                Column(Modifier.padding(horizontal = ScreenPadding)) {
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    Text(stringResource(Res.string.search_screen_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 12.dp, bottom = 14.dp))
                    SearchField(query, { query = it }, focus, loading, onSubmit = { scope.launch { history.add(query) } })
                }
            }
            val r = results?.getOrNull()
            when {
                query.isBlank() -> if (recent.isNotEmpty()) item {
                    Column {
                        SectionHeader(stringResource(Res.string.search_screen_recent), trailing = { TextButton(onClick = { scope.launch { history.clear() } }) { Text(stringResource(Res.string.search_screen_clear)) } })
                        FlowRow(Modifier.padding(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            recent.forEach { q ->
                                Text(
                                    q,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .pressable({ query = q }).padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                } else Unit
                results?.isFailure == true -> item { Text(stringResource(Res.string.search_screen_failed, results?.exceptionOrNull()?.message.toString()), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = ScreenPadding)) }
                r == null -> Unit
                // Not said until the close matches are in: the ring in the search box turns meanwhile.
                r.isEmpty && lines.isEmpty() && close.isEmpty -> if (loading) Unit else item { Text(stringResource(Res.string.search_screen_nothing_matches, query), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = ScreenPadding)) }
                else -> {
                    // Lines said, first when the search reads like a quote.
                    val quoteFirst = dev.raven.core.lines.SpokenLines.looksLikeQuote(query)
                    fun saidIn() {
                        if (lines.isNotEmpty()) {
                            item { SectionHeader(stringResource(Res.string.search_screen_said_in), Modifier.padding(bottom = 0.dp)) }
                            items(lines, key = { "line-${it.itemId}-${it.startMs}" }) { line ->
                                SaidInResult(line) {
                                    scope.launch { history.add(query) }
                                    actions.scope.launch {
                                        runCatching { actions.server.getItem(line.itemId) }.getOrNull()?.let { actions.playFrom(it, dev.raven.core.lines.SpokenLines.startAt(line)) }
                                    }
                                }
                            }
                        }
                    }
                    if (quoteFirst) saidIn()
                    if (r.movies.isNotEmpty()) item { PosterResults(stringResource(Res.string.search_screen_movies), r.movies, actions, ::openFromResults) }
                    if (r.shows.isNotEmpty()) item { PosterResults(stringResource(Res.string.search_screen_shows), r.shows, actions, ::openFromResults) }
                    if (r.people.isNotEmpty()) item { PeopleResults(stringResource(Res.string.search_screen_people), r.people, actions) { scope.launch { history.add(query) } } }
                    if (r.collections.isNotEmpty()) item { PosterResults(stringResource(Res.string.search_screen_collections), r.collections, actions, ::openFromResults) }
                    if (r.playlists.isNotEmpty()) item { PosterResults(stringResource(Res.string.search_screen_playlists), r.playlists, actions, ::openFromResults, CardShape.SQUARE) }
                    if (r.artists.isNotEmpty()) item { PosterResults(stringResource(Res.string.search_screen_artists), r.artists, actions, ::openFromResults, CardShape.SQUARE) }
                    if (r.albums.isNotEmpty()) item { PosterResults(stringResource(Res.string.search_screen_albums), r.albums, actions, ::openFromResults, CardShape.SQUARE) }
                    if (r.songs.isNotEmpty()) {
                        item { SectionHeader(stringResource(Res.string.search_screen_songs), Modifier.padding(bottom = 0.dp)) }
                        r.songsByArtist.forEach { artist ->
                            artist.albums.forEach { album ->
                                item(key = "album-${artist.name}-${album.name}") {
                                    // "Artist · Album": tap the album's name for the album itself.
                                    Text(
                                        stringResource(Res.string.search_screen_artist_album, artist.name ?: stringResource(Res.string.search_screen_unknown_artist), album.name ?: stringResource(Res.string.search_screen_singles)), style = MaterialTheme.typography.titleSmall, color = accentColor(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth().then(album.albumId?.let { id -> Modifier.pressable({ scope.launch { history.add(query) }; actions.nav.openDetails(DetailsRoute(id)) }) } ?: Modifier)
                                            .padding(horizontal = ScreenPadding, vertical = 6.dp),
                                    )
                                }
                                items(album.songs, key = { "song-${it.id}" }) { song ->
                                    SongResult(song, actions) { scope.launch { history.add(query) }; actions.playOrOpen(song) }
                                }
                            }
                        }
                    }
                    if (r.audiobooks.isNotEmpty()) item { PosterResults(stringResource(Res.string.search_screen_audiobooks), r.audiobooks, actions, ::openFromResults, CardShape.SQUARE) }
                    if (r.books.isNotEmpty()) item { PosterResults(stringResource(Res.string.search_screen_books), r.books, actions, ::openFromResults) }
                    if (r.videos.isNotEmpty()) item { PosterResults(stringResource(Res.string.search_screen_videos), r.videos, actions, ::openFromResults, CardShape.WIDE) }
                    if (r.channels.isNotEmpty()) item { PosterResults(stringResource(Res.string.search_screen_channels), r.channels, actions, { item, _ -> scope.launch { history.add(query) }; actions.playOrOpen(item) }, CardShape.WIDE) }
                    if (r.episodes.isNotEmpty()) {
                        item { SectionHeader(stringResource(Res.string.search_screen_episodes), Modifier.padding(bottom = 0.dp)) }
                        items(r.episodes.take(20), key = { "ep-${it.id}" }) { ep -> EpisodeResult(ep, actions) { openFromResults(ep, "search-${ep.id}") } }
                    }
                    if (!quoteFirst) saidIn()
                    if (close.titles.isNotEmpty()) item { PosterResults(stringResource(Res.string.search_screen_close), close.titles, actions, ::openFromResults) }
                    if (close.people.isNotEmpty()) item { PeopleResults(stringResource(Res.string.search_screen_close_people), close.people, actions) { scope.launch { history.add(query) } } }
                }
            }
        }
    }
}

@Composable
/** The search box every search shares (Search, Settings): a rounded field, the accent once something is typed. */
internal fun SearchField(query: String, onChange: (String) -> Unit, focus: FocusRequester, loading: Boolean, onSubmit: () -> Unit, placeholder: String? = null, clearLabel: String? = null) {
    val accent = accentColor()
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, if (query.isNotEmpty()) accent.copy(alpha = 0.5f) else pageWash(0.08f), MaterialTheme.shapes.large)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Search, null, tint = if (query.isNotEmpty()) accent else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(placeholder ?: stringResource(Res.string.search_screen_placeholder), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            BasicTextField(
                query,
                onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        when {
            loading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = accent)
            query.isNotEmpty() -> IconButton(onClick = { onChange("") }, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Close, clearLabel ?: stringResource(Res.string.search_screen_clear)) }
        }
    }
}

@Composable
private fun PosterResults(title: String, items: List<MediaItem>, actions: AppActions, open: (MediaItem, String) -> Unit, shape: CardShape = CardShape.POSTER) {
    Column {
        SectionHeader(title)
        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.id }) { item ->
                val key = "search-${item.id}"
                MediaCard(item, actions.server.cardImage(item, shape), shape, onClick = { open(item, key) }, width = if (shape == CardShape.WIDE) 200.dp else if (shape == CardShape.SQUARE) 132.dp else 116.dp,
                    title = item.name, subtitle = resultSubtitle(item, LocalDisplayPrefs.current), sharedKey = key, onPlay = actions.cardPlay(item))
            }
        }
    }
}

@Composable
private fun PeopleResults(title: String, people: List<Person>, actions: AppActions, onOpen: () -> Unit) {
    Column {
        SectionHeader(title)
        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(people, key = { it.id }) { person -> PersonBubble(person, actions) { onOpen(); actions.nav.navigate(PersonRoute(person.id, person.name)) } }
        }
    }
}

@Composable
fun PersonBubble(person: Person, actions: AppActions, onClick: () -> Unit) {
    Column(Modifier.width(84.dp).pressable(onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(76.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).border(2.dp, accentColor().copy(alpha = 0.5f), CircleShape), Alignment.Center) {
            val url = actions.server.personImageUrl(person)
            if (url != null) AsyncImage(url, person.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text(person.name.split(" ").mapNotNull { it.firstOrNull() }.take(2).joinToString(""), fontWeight = FontWeight.Bold)
        }
        Text(person.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        person.role?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Under a card: the year, or for music and books who made it. */
private fun resultSubtitle(item: MediaItem, prefs: dev.raven.core.pages.DisplayPrefs): String? = when (item.kind) {
    dev.raven.core.model.ItemKind.MUSIC_ALBUM, dev.raven.core.model.ItemKind.AUDIOBOOK -> item.albumArtist ?: item.artists.firstOrNull() ?: prefs.yearOf(item)
    dev.raven.core.model.ItemKind.MUSIC_ARTIST, dev.raven.core.model.ItemKind.PLAYLIST, dev.raven.core.model.ItemKind.TV_CHANNEL -> null
    else -> prefs.yearOf(item)
}

/** A song found: its number on the album, its name and length; tap plays it. */
@Composable
private fun SongResult(song: MediaItem, actions: AppActions, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().pressable(onClick).padding(horizontal = ScreenPadding, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(song.indexNumber?.toString() ?: "♪", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(32.dp))
        Text(song.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        song.runtimeMs?.let { ms -> Text("${ms / 60_000}:${(ms / 1000 % 60).toString().padStart(2, '0')}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun EpisodeResult(found: MediaItem, actions: AppActions, onClick: () -> Unit) {
    // Spoiler-safe as every screen shows episodes: an unseen one "Episode 5", its still blurred.
    val ep = spoilerSafe(found)
    Row(Modifier.fillMaxWidth().pressable(onClick).padding(horizontal = ScreenPadding, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(132.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
            actions.server.cardImage(ep, CardShape.WIDE, 240)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(ep)) }
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(ep.seriesName.orEmpty(), style = MaterialTheme.typography.labelMedium, color = accentColor(), maxLines = 1)
            Text(ep.episodeLabel.orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Everything a person appears in, newest first (or, with [studio] or [year], everything from that studio or year). */
@Composable
fun PersonScreen(actions: AppActions, personId: String, name: String, studio: String? = null, year: Int? = null) {
    var items by retained<Result<List<MediaItem>>?>("person/$personId/$studio/$year") { null }
    LaunchedEffect(personId, studio, year) {
        if (items?.isSuccess == true) return@LaunchedEffect
        items = runCatching {
            when {
                studio != null -> actions.server.queryItems(dev.raven.core.pages.Browse.byStudio(studio))
                year != null -> actions.server.queryItems(dev.raven.core.pages.Browse.byYear(year))
                else -> actions.server.itemsWithPerson(personId)
            }
        }
    }
    TintedBackdrop(null, strength = 0.25f) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(110.dp),
            contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = bottomInset(32.dp)),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Column {
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        BackButton(stringResource(Res.string.search_screen_back), onBack = { actions.nav.popBackStack() })
                        Text(name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val list = items?.getOrNull()
            when {
                items == null -> item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { CircularProgressIndicator() } }
                list == null -> item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { Text(stringResource(Res.string.search_screen_load_failed, items?.exceptionOrNull()?.message.toString()), color = MaterialTheme.colorScheme.error) }
                else -> items(list.size, key = { list[it].id }) { i ->
                    val item = list[i]
                    MediaCard(item, actions.server.cardImage(item, CardShape.POSTER), CardShape.POSTER, onClick = { actions.open(item, "person-${item.id}") },
                        title = item.name, subtitle = LocalDisplayPrefs.current.yearOf(item), sharedKey = "person-${item.id}", onPlay = actions.cardPlay(item))
                }
            }
        }
    }
}

/** A line someone says: the words, the lines either side, and where (tap: play from just before it). */
@Composable
private fun SaidInResult(line: dev.raven.core.lines.SpokenLine, onPlay: () -> Unit) {
    val accent = accentColor()
    Row(
        Modifier.padding(horizontal = ScreenPadding).fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .pressable(onPlay).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            line.before?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
            Text("“${line.text}”", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            line.after?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
            Text(
                listOfNotNull(line.title, line.where, dev.raven.core.model.formatClock(line.startMs)).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium, color = accent, modifier = Modifier.padding(top = 4.dp),
            )
        }
        Icon(Icons.Default.PlayArrow, stringResource(Res.string.search_screen_play_from_here), tint = accent, modifier = Modifier.padding(start = 10.dp))
    }
}
