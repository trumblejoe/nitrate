package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.companion.SkipCounts
import dev.nitrate.core.companion.SkipDetail
import dev.nitrate.core.companion.SkipEpisode
import dev.nitrate.core.companion.SkipHint
import dev.nitrate.core.companion.SkipMark
import dev.nitrate.core.companion.SkipMarks
import dev.nitrate.core.companion.SkipOverview
import dev.nitrate.core.companion.SkipTitle
import dev.nitrate.tv.ui.components.TvTextField
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Settings → Tools → Skip marks (admins, Companion feature `skips`): intros, recaps and final
 * credits found, by library and by show or film (most missing first, or by name, or found by
 * typing). OK on a library narrows the list to it; OK on a title opens [SkipDetailScreen].
 */
@Composable
fun SkipMarksScreen(container: AppContainer, onOpen: (String) -> Unit) {
    val companion by container.companion.collectAsState()
    val available = companion?.features?.contains(SkipMarks.FEATURE) == true
    var overview by remember { mutableStateOf<SkipOverview?>(null) }
    var titles by remember { mutableStateOf<List<SkipTitle>?>(null) }
    var libraryId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var gaps by rememberSaveable { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(available) {
        if (available) runCatching { container.server.skipOverview() }.onSuccess { overview = it }.onFailure { error = "Could not reach the server: ${it.message}" }
    }
    LaunchedEffect(available, libraryId, query, gaps) {
        if (!available) return@LaunchedEffect
        delay(300)
        runCatching { container.server.skipTitles(libraryId, query, gaps) }.onSuccess { titles = it }.onFailure { error = "Could not reach the server: ${it.message}" }
    }
    LaunchedEffect(overview != null) { repeat(5) { runCatching { first.requestFocus() }; delay(60) } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Text("Skip marks", style = MaterialTheme.typography.headlineMedium)
                when {
                    !available -> Text("Requires the Nitrate Companion on your server", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    overview == null -> Text("Contacting the server…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> overview!!.creditEpisodesWaiting.takeIf { it > 0 }?.let {
                        Text(
                            "Episode credits: $it waiting · read newest first, ${overview!!.creditHoursPerNight.toInt()} h a night",
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        overview?.libraries?.forEachIndexed { n, l ->
            item(key = "lib-" + l.id) {
                ListItem(
                    selected = libraryId == l.id,
                    onClick = { libraryId = if (libraryId == l.id) null else l.id },
                    headlineContent = { Text((if (libraryId == l.id) "✓ " else "") + l.name) },
                    supportingContent = {
                        Column {
                            l.intros?.let { Text("Intros: " + it.summary(), style = MaterialTheme.typography.bodySmall) }
                            if (l.episodes > 0) Text("Recaps: ${l.recaps}", style = MaterialTheme.typography.bodySmall)
                            Text("Credits: " + l.credits.summary(), style = MaterialTheme.typography.bodySmall)
                            if (l.withScenes > 0) Text("Scenes in the credits: " + count(l.withScenes, if (l.episodes > 0) "title" else "film"), style = MaterialTheme.typography.bodySmall)
                            if (l.off) Text("Warning: switched off in this library's media segment providers, so no app receives these", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    },
                    trailingContent = { Text(listOfNotNull(l.shows.takeIf { it > 0 }?.let { "$it shows" }, l.films.takeIf { it > 0 }?.let { "$it films" }).joinToString(" · ")) },
                    modifier = Modifier.widthIn(max = 1200.dp).then(if (n == 0) Modifier.focusRequester(first) else Modifier),
                )
            }
        }
        if (available) {
            item {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvTextField(query, { query = it }, placeholder = "Find a show or film", modifier = Modifier.widthIn(max = 600.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(gaps, { gaps = true }) { Text("Most missing first") }
                        FilterChip(!gaps, { gaps = false }) { Text("By name") }
                    }
                }
            }
            items(titles.orEmpty(), key = { "t-" + it.id }) { t ->
                ListItem(
                    selected = false,
                    onClick = { onOpen(t.id) },
                    headlineContent = { Text(t.name + (t.year?.let { " ($it)" } ?: "")) },
                    supportingContent = { Text(titleLine(t), style = MaterialTheme.typography.bodySmall) },
                    trailingContent = { Text(if (t.show) "${t.episodes} episodes" else "Film") },
                    modifier = Modifier.widthIn(max = 1200.dp),
                )
            }
            if (titles?.isEmpty() == true) item { Text("Nothing by that name", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** "Intros 4 of 34 · Recaps 0 · Credits 30 of 36 · 2 with scenes in the credits" for a show; "Credits ✓ · Scene in the credits" for a film. */
internal fun titleLine(t: SkipTitle): String = listOfNotNull(
    t.intros?.let { "Intros ${it.found} of ${it.possible}" },
    t.intros?.let { "Recaps ${t.recaps}" },
    if (t.show) "Credits ${t.credits.found} of ${t.credits.possible}" else "Credits " + creditsWord(t.credits),
    t.withScenes.takeIf { it > 0 }?.let { if (t.show) "$it with scenes in the credits" else "Scene in the credits" },
).joinToString(" · ")

/** "1 episode", "3 episodes". */
private fun count(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

private fun creditsWord(c: SkipCounts) = when {
    c.found > 0 -> "✓"
    c.none > 0 -> "none"
    c.missing > 0 -> "Warning: file not on disk"
    c.unreadable > 0 -> "Warning: could not read"
    c.short > 0 -> "too short"
    else -> "not read yet"
}

/**
 * One show's (or film's) skip marks, season by season: each episode's intro, recap and final
 * credits, why it has none, and what Jellyfin holds for it. Episodes are listed by number; OK on
 * one shows its name and file. "Why no intro?" asks how close each episode came; Check now has
 * the server read the show again.
 */
@Composable
fun SkipDetailScreen(container: AppContainer, itemId: String) {
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<SkipDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var asked by remember { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var hints by remember { mutableStateOf(mapOf<String, SkipHint>()) }
    var hinting by remember { mutableStateOf<Int?>(null) }
    val first = remember { FocusRequester() }
    suspend fun load() {
        runCatching { container.server.skipDetail(itemId) }.onSuccess { detail = it; error = null }.onFailure { error = "Could not reach the server: ${it.message}" }
    }
    LaunchedEffect(itemId) { load() }
    LaunchedEffect(detail?.checking, asked) {
        if (detail?.checking == true || asked) {
            delay(15_000)
            asked = false
            load()
        }
    }
    LaunchedEffect(detail != null) { repeat(5) { runCatching { first.requestFocus() }; delay(60) } }
    val d = detail
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Text(d?.let { it.name + (it.year?.let { y -> " ($y)" } ?: "") } ?: "Skip marks", style = MaterialTheme.typography.headlineMedium)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (d == null && error == null) Text("Contacting the server…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (d != null) {
                    if (d.off) Text("Warning: switched off in this library's media segment providers, so no app receives these", color = MaterialTheme.colorScheme.error)
                    OutlinedButton(
                        enabled = !d.checking && !asked,
                        onClick = { scope.launch { runCatching { container.server.checkSkipsNow(itemId) }.onSuccess { asked = true } } },
                        modifier = Modifier.focusRequester(first),
                    ) { Text(if (d.checking || asked) "Checking on the server…" else "Check now") }
                }
            }
        }
        d?.film?.let { film -> item(key = film.id) { EpisodeMarks(film, open == film.id, null) { open = if (open == film.id) null else film.id } } }
        d?.seasons?.forEach { season ->
            item(key = "s-${season.number}-${season.name}") {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(season.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Intros: " + season.intros.summary(), style = MaterialTheme.typography.bodySmall)
                    Text("Recaps: ${season.recaps} · Credits: " + season.credits.summary(), style = MaterialTheme.typography.bodySmall)
                    if (season.withScenes > 0) Text("Scenes in the credits: " + count(season.withScenes, "episode"), style = MaterialTheme.typography.bodySmall)
                    if (season.intros.found < season.intros.possible) {
                        OutlinedButton(enabled = hinting == null, onClick = {
                            hinting = season.number ?: -1
                            scope.launch {
                                runCatching { container.server.skipHints(d.id, season.number) }.onSuccess { found -> hints = hints + found.associateBy { it.episodeId } }
                                hinting = null
                            }
                        }) { Text(if (hinting == (season.number ?: -1)) "Checking…" else "Why no intro?") }
                    }
                }
            }
            items(season.episodes, key = { it.id }) { e -> EpisodeMarks(e, open == e.id, hints[e.id]) { open = if (open == e.id) null else e.id } }
        }
    }
}

@Composable
private fun EpisodeMarks(e: SkipEpisode, open: Boolean, hint: SkipHint?, onToggle: () -> Unit) {
    // Names only when opened on purpose: the list never shows an unwatched episode's name.
    val label = if (e.season == null && e.number == null) e.name else "S${e.season ?: 0} E${e.number ?: 0}"
    ListItem(
        selected = open,
        onClick = onToggle,
        headlineContent = { Text(if (open) SkipMarks.label(e) else label) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val small = MaterialTheme.typography.bodySmall
                e.intro?.let { Text("Intro: ${it.mark}${it.words}" + (it.why?.takeIf { _ -> !it.found }?.let { w -> " · $w" } ?: ""), style = small) }
                hint?.let { Text("  " + it.why, style = small, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                e.recap?.let { if (it.state != SkipMark.NONE) Text("Recap: ${it.mark}${it.words}", style = small) }
                Text(
                    "Credits: ${e.credits.mark}${e.credits.words}" + (e.credits.why?.takeIf { !e.credits.found }?.let { " · $it" } ?: ""),
                    style = small,
                )
                e.scenes.forEach { Text(it.words, style = small) }
                if (open) {
                    Text("Jellyfin holds: " + (e.held.joinToString(" · ") { it.words }.ifEmpty { "nothing" }), style = small)
                    e.path?.let { Text(it, style = small, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        },
        modifier = Modifier.widthIn(max = 1200.dp),
    )
}
