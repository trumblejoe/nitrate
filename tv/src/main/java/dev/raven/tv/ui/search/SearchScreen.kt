package dev.raven.tv.ui.search

import dev.raven.android.words.text
import androidx.compose.ui.res.stringResource
import dev.raven.core.pages.yearOf
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.raven.tv.ui.theme.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.storage.SearchHistoryStore
import dev.raven.core.MediaServer
import dev.raven.core.model.ImageKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.Person
import dev.raven.core.model.SearchResults
import dev.raven.tv.R
import dev.raven.tv.ui.components.MediaCard
import dev.raven.tv.ui.components.retained
import dev.raven.tv.ui.components.TvTextField
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val PagePadding = 58.dp

/**
 * Search on TV: type with the line of letters under the box (`ui/keyboard` `KeyboardStrip`; the TV's own
 * keyboard where Settings → Display → Keyboard says so) or press Speak (the remote's mic button also
 * lands here). Results update as you type, in rows per kind; recent searches are offered.
 */
@Composable
fun SearchScreen(
    repository: MediaServer,
    history: SearchHistoryStore,
    initialQuery: String = "",
    startWithVoice: Boolean = false,
    onOpen: (MediaItem) -> Unit,
    onPerson: (Person) -> Unit,
    /** "Search what people say" (Companion plugin): lines said, played from just before. */
    linesOn: Boolean = false,
    onPlayLine: (dev.raven.core.lines.SpokenLine) -> Unit = {},
    /** Beyond films and shows: the user's music, books, videos and channels ([dev.raven.core.search.SearchScope]). */
    areas: () -> Set<dev.raven.core.search.SearchArea> = { emptySet() },
    /** A song or a channel: plays at once (through the guards). */
    onPlay: (MediaItem) -> Unit = onOpen,
) {
    // Kept while a result is open: Back from it comes to the same search.
    var query by retained("search-query") { initialQuery }
    var results by retained<SearchResults?>("search-results") { null }
    var resultsFor by retained("search-results-for") { "" }
    // Names close to what was typed (Companion plugin), where the search itself found little.
    var closest by retained("search-close") { dev.raven.core.search.CloseMatches() }
    val close = closest.beside(results)
    var searching by remember { mutableStateOf(false) }
    val recent by history.recent.collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val field = remember { FocusRequester() }
    val letters = remember { FocusRequester() }
    val system = dev.raven.tv.ui.keyboard.LocalSystemKeyboard.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val voiceAvailable = remember { context.packageManager.queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isNotEmpty() }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode == Activity.RESULT_OK && !heard.isNullOrBlank()) query = heard
    }
    fun listen() = voice.launch(
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, context.getString(R.string.search_screen_voice_prompt)),
    )

    // Search as the query settles.
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            results = null
            closest = dev.raven.core.search.CloseMatches()
            return@LaunchedEffect
        }
        // Back from a result: what was shown is still right.
        if (q == resultsFor && results != null) return@LaunchedEffect
        delay(200)
        searching = true
        var failed = false
        // Quick matches first (names and pictures, cheap for the server), then the full results.
        // A newer query cancels this one (keep what's shown until its results arrive).
        try { results = dev.raven.core.diagnostics.withQueryOrigin("Search") { repository.searchHints(q) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
        results = try { dev.raven.core.diagnostics.withQueryOrigin("Search") { repository.search(q, areas()) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { results.also { failed = true } }
        closest = if (!dev.raven.core.search.CloseMatches.wanted(q, results)) dev.raven.core.search.CloseMatches()
        else try { dev.raven.core.diagnostics.withQueryOrigin("Search") { repository.closeMatches(q) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { dev.raven.core.search.CloseMatches() }
        if (!failed) resultsFor = q
        searching = false
    }
    var lines by remember { mutableStateOf<List<dev.raven.core.lines.SpokenLine>>(emptyList()) }
    LaunchedEffect(query, linesOn) {
        lines = emptyList()
        val q = query.trim()
        if (!linesOn || q.length < dev.raven.core.lines.SpokenLines.MIN_QUERY) return@LaunchedEffect
        delay(350)
        lines = try { repository.searchLines(q) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
    }
    val speaking = startWithVoice && voiceAvailable
    LaunchedEffect(Unit) { if (speaking) listen() }
    if (!speaking) dev.raven.tv.ui.lists.TakeFocus(if (system) field else letters)
    fun open(item: MediaItem) {
        scope.launch { history.add(query) }
        onOpen(item)
    }

    // Steady (Home's layout): the search stays at the top, the focused title's words and artwork under it, the results below.
    val prefs = dev.raven.tv.ui.components.LocalDisplayPrefs.current
    val wordsEnd = dev.raven.core.pages.Steady.wordsEnd(prefs)
    // The title in front: the one focused (or last focused), else the first found.
    var front by remember(query) { mutableStateOf<MediaItem?>(null) }
    val found = results?.run { movies + shows + episodes + collections + playlists + artists + albums + songs + audiobooks + books + videos + channels + close.titles }?.firstOrNull()
    // The search itself stays put as results come and go, so typing is never interrupted.
    val steady = wordsEnd != null
    val shown = if (!steady) null else dev.raven.tv.ui.partners.spoilerSafe(listOfNotNull(front ?: found)).firstOrNull()

    val top: @Composable () -> Unit = {
            Column(Modifier.padding(horizontal = PagePadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.search_screen_title), style = MaterialTheme.typography.headlineMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvTextField(
                        query,
                        { query = it },
                        placeholder = stringResource(R.string.search_screen_placeholder),
                        modifier = Modifier.width(620.dp).focusRequester(field),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { scope.launch { history.add(query) } }),
                        onOpen = if (system) null else ({ runCatching { letters.requestFocus() } }),
                    )
                    if (voiceAvailable) Button(onClick = ::listen) { Text(stringResource(R.string.search_screen_speak)) }
                }
                if (!system) dev.raven.tv.ui.keyboard.KeyboardStrip(
                    query, { query = it }, first = letters,
                    onDone = { scope.launch { history.add(query) }; focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) },
                )
                when {
                    query.trim().length < 2 && recent.isNotEmpty() -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.search_screen_recent), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        recent.take(6).forEach { r -> FilterChip(selected = false, onClick = { query = r }) { Text(r) } }
                    }
                    searching && (results == null || results?.isEmpty == true && close.isEmpty) -> Text(stringResource(R.string.search_screen_searching), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    results?.isEmpty == true && lines.isEmpty() && close.isEmpty -> Text(stringResource(R.string.search_screen_nothing_found, query.trim()), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
    }
    Box(Modifier.fillMaxSize()) {
    if (steady) dev.raven.tv.ui.components.SteadyBackdrop(shown?.let { repository.backdropUrl(it) }, wordsEnd == true)
    Column(Modifier.fillMaxSize()) {
    if (steady) {
        Box(Modifier.padding(top = 24.dp)) { top() }
        if (shown != null) Box(
            Modifier.fillMaxWidth().padding(horizontal = PagePadding).padding(top = 10.dp).height(SteadySearchWords),
            contentAlignment = if (wordsEnd == true) Alignment.TopEnd else Alignment.TopStart,
        ) {
            dev.raven.tv.ui.components.ArtCaption(
                shown, label = null, end = wordsEnd == true, logoUrl = null, compact = true, steady = true,
            )
        }
    }
    // In Steady the row in use sits right under the words, its heading in sight: the list goes to it, rather than a card pulling it up partway.
    val rows = rememberLazyListState()
    // The rows' keys in the order they're listed: a row ▼ reaches may not be on screen yet.
    val order = remember { mutableListOf<String>() }
    val sideways = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    fun inPlace(key: String): Modifier = if (!steady) Modifier else Modifier.onFocusChanged { focus ->
        if (focus.hasFocus && key in order) scope.launch { rows.animateScrollToItem(order.indexOf(key)) }
    }
    @Composable
    fun Sideways(content: @Composable () -> Unit) = androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides sideways, content = content)
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides if (steady) dev.raven.tv.ui.rows.RowStaysPut else sideways) {
    LazyColumn(Modifier.fillMaxWidth().weight(1f), state = rows, contentPadding = PaddingValues(top = if (steady) 12.dp else 32.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        order.clear()
        if (!steady) item { top() }
        val r = results ?: return@LazyColumn
        fun row(title: String, list: List<MediaItem>, wide: Boolean = false, square: Boolean = false, key: String = title, onClick: (MediaItem) -> Unit = ::open) {
            if (list.isEmpty()) return
            order += key
            item(key = key) {
                Column(inPlace(key), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = PagePadding))
                    Sideways { LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        items(list, key = { it.id }) { item ->
                            val episode = item.kind == dev.raven.core.model.ItemKind.EPISODE
                            MediaCard(
                                item = item,
                                imageUrl = if (wide) repository.imageUrl(item, ImageKind.THUMB, 240) ?: repository.imageUrl(item, ImageKind.PRIMARY, 360) ?: repository.backdropUrl(item)
                                else repository.imageUrl(item, ImageKind.PRIMARY, 360),
                                width = if (wide) 260.dp else if (square) 150.dp else 140.dp,
                                aspectRatio = if (wide) 16f / 9f else if (square) 1f else 2f / 3f,
                                title = if (episode) item.seriesName ?: item.name else item.name,
                                subtitle = when {
                                    episode -> item.episodeLabel
                                    item.kind == dev.raven.core.model.ItemKind.MUSIC_ALBUM || item.kind == dev.raven.core.model.ItemKind.AUDIOBOOK -> item.albumArtist ?: item.artists.firstOrNull()
                                    item.kind == dev.raven.core.model.ItemKind.AUDIO -> item.runtimeMs?.let { ms -> "${ms / 60_000}:${(ms / 1000 % 60).toString().padStart(2, '0')}" }
                                    item.kind == dev.raven.core.model.ItemKind.MUSIC_ARTIST || item.kind == dev.raven.core.model.ItemKind.PLAYLIST || item.kind == dev.raven.core.model.ItemKind.TV_CHANNEL -> null
                                    else -> dev.raven.tv.ui.components.LocalDisplayPrefs.current.yearOf(item)
                                },
                                onClick = { onClick(item) },
                                modifier = Modifier.onFocusChanged { if (it.hasFocus) front = item },
                            )
                        }
                    } }
                }
            }
        }
        // Lines said, first when the search reads like a quote.
        val quoteFirst = dev.raven.core.lines.SpokenLines.looksLikeQuote(query)
        fun saidIn() {
            if (lines.isNotEmpty()) order += "lines"
            if (lines.isNotEmpty()) item(key = "lines") {
                Column(inPlace("lines"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.search_screen_said_in), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = PagePadding))
                    Sideways { LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(lines, key = { "${it.itemId}-${it.startMs}" }) { line -> SaidInCard(line) { scope.launch { history.add(query) }; onPlayLine(line) } }
                    } }
                }
            }
        }
        if (quoteFirst) saidIn()
        row(context.getString(R.string.search_screen_movies), r.movies, key = "Movies")
        row(context.getString(R.string.search_screen_shows), r.shows, key = "Shows")
        row(context.getString(R.string.search_screen_episodes), r.episodes, wide = true, key = "Episodes")
        row(context.getString(R.string.search_screen_collections), r.collections, key = "Collections")
        row(context.getString(R.string.search_screen_playlists), r.playlists, square = true, key = "Playlists")
        row(context.getString(R.string.search_screen_artists), r.artists, square = true, key = "Artists")
        row(context.getString(R.string.search_screen_albums), r.albums, square = true, key = "Albums")
        // Songs, a row per artist and album (OK plays the song; the album is in Albums, or on the song's page).
        r.songsByArtist.forEach { artist ->
            artist.albums.forEach { album ->
                row(context.getString(R.string.search_screen_songs_row, artist.name ?: context.getString(R.string.search_screen_unknown_artist), album.name ?: context.getString(R.string.search_screen_singles)), album.songs, square = true, key = "songs-${artist.name}-${album.name}") { song ->
                    scope.launch { history.add(query) }
                    onPlay(song)
                }
            }
        }
        row(context.getString(R.string.search_screen_audiobooks), r.audiobooks, square = true, key = "Audiobooks")
        row(context.getString(R.string.search_screen_books), r.books, key = "Books")
        row(context.getString(R.string.search_screen_videos), r.videos, wide = true, key = "Videos")
        row(context.getString(R.string.search_screen_channels), r.channels, wide = true, key = "Channels") { ch -> scope.launch { history.add(query) }; onPlay(ch) }
        if (!quoteFirst) saidIn()
        fun people(title: Int, list: List<Person>, key: String) {
            if (list.isEmpty()) return
            order += key
            item(key = key) {
            Column(inPlace(key), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = PagePadding))
                Sideways { LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(list, key = { it.id }) { p ->
                        FilterChip(selected = false, onClick = { scope.launch { history.add(query) }; onPerson(p) }) { Text(p.name) }
                    }
                } }
            }
            }
        }
        people(R.string.search_screen_people, r.people, "people")
        row(context.getString(R.string.search_screen_close), close.titles, key = "close")
        people(R.string.search_screen_close_people, close.people, "close-people")
    }
    }
    }
    }
}

/** The room for the words about the title in front, in Steady: whatever they are, the results never move. */
private val SteadySearchWords = 104.dp

/**
 * Everything a person appears in (or, with [studio] or [year], everything from that studio or year):
 * one row laid out as Home's rows are, its look a press away (Fast-forward/Rewind, held OK) and kept for
 * every More from page, over the background and theme set for them in Settings → Display → Pages.
 */
@Composable
fun PersonScreen(
    repository: MediaServer,
    person: Person,
    onOpen: (MediaItem) -> Unit,
    studio: String? = null,
    year: Int? = null,
    displaySettings: dev.raven.android.storage.DisplaySettingsStore? = null,
    onPlay: (MediaItem) -> Unit = onOpen,
) {
    var items by retained<List<MediaItem>?>("person/${person.id}/$studio/$year") { null }
    LaunchedEffect(person.id, studio, year) {
        if (items != null) return@LaunchedEffect
        items = runCatching {
            when {
                studio != null -> repository.queryItems(dev.raven.core.pages.Browse.byStudio(studio))
                year != null -> repository.queryItems(dev.raven.core.pages.Browse.byYear(year))
                else -> repository.itemsWithPerson(person.id)
            }
        }.getOrDefault(emptyList())
    }
    val user = repository.userId
    val overrides by remember(user, displaySettings) {
        if (user != null && displaySettings != null) displaySettings.overrides(user) else kotlinx.coroutines.flow.flowOf(emptyMap())
    }.collectAsState(emptyMap())
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val header: @Composable () -> Unit = {
        Text(person.name, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = PagePadding, top = 24.dp, bottom = 8.dp))
    }
    // The row's look through the Customize panel (holding OK): a rows model that only saves looks
    // (the page has one row, so nothing to move, hide or add).
    val moreFromRows = displaySettings?.let { store ->
        androidx.lifecycle.viewmodel.compose.viewModel(key = "more-from") {
            dev.raven.android.viewmodel.RowsViewModel(dev.raven.core.pages.PageKeys.MORE_FROM, { emptyList() }, store, repository)
        }
    }
    // Focus starts on the first title (coming back, on the one left): with nothing focused there's no picture, and
    // the remote has nothing to move from.
    val page = remember { FocusRequester() }
    LaunchedEffect(items?.isNotEmpty()) {
        if (items?.isNotEmpty() == true) repeat(12) { if (runCatching { page.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(40) }
    }
    dev.raven.tv.ui.home.ThemedPage(dev.raven.core.pages.PageKeys.MORE_FROM) {
        val list = items
        when {
            list == null -> Column { header(); Text(stringResource(R.string.search_screen_loading), Modifier.padding(start = PagePadding)) }
            list.isEmpty() -> Column { header(); Text(stringResource(R.string.search_screen_no_titles), Modifier.padding(start = PagePadding)) }
            else -> androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.pages.LocalPageRows provides moreFromRows) {
                val named = MORE_FROM_ROW in overrides || dev.raven.core.pages.Steady.wordsEnd(dev.raven.tv.ui.components.LocalDisplayPrefs.current) == null
                dev.raven.tv.ui.rows.RowsPage(
                    rows = listOf(dev.raven.core.rows.MediaRow(MORE_FROM_ROW, dev.raven.core.words.Words.plain(person.name), list, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.POSTER))),
                    overrides = overrides, repository = repository, onOpen = onOpen, onPlay = onPlay,
                    onSaveDisplay = { row, display -> if (user != null && displaySettings != null) scope.launch { displaySettings.save(user, row, display) } },
                    modifier = Modifier.focusRequester(page),
                    // In the Steady frame the name is the quiet line over each title already.
                    header = header.takeIf { named }, startOnRows = true,
                )
            }
        }
    }
}

/** The More from pages' one row: its look is kept under this key for them all. */
private const val MORE_FROM_ROW = "more-from/titles"

/** A line someone says (OK: play from just before it). */
@Composable
private fun SaidInCard(line: dev.raven.core.lines.SpokenLine, onPlay: () -> Unit) {
    androidx.tv.material3.Card(onClick = onPlay, modifier = Modifier.width(420.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            line.before?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
            Text(stringResource(R.string.search_screen_quoted_line, line.text), style = MaterialTheme.typography.titleMedium, maxLines = 3)
            line.after?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
            Text(
                listOfNotNull(line.title, line.where, dev.raven.core.model.formatClock(line.startMs)).joinToString(" · "),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp), maxLines = 1,
            )
        }
    }
}
