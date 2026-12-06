package dev.nitrate.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.companion.SkipCounts
import dev.nitrate.core.companion.SkipDetail
import dev.nitrate.core.companion.SkipEpisode
import dev.nitrate.core.companion.SkipHint
import dev.nitrate.core.companion.SkipMarks
import dev.nitrate.core.companion.SkipOverview
import dev.nitrate.core.companion.SkipTitle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Settings → Tools → Skip marks (admins, Companion feature `skips`): how many episodes have an
 * intro, recap and final credits found, by library and by show or film, the ones missing most
 * first or found by name. A show opens [SkipDetailScreen].
 */
@Composable
fun SkipMarksScreen(actions: AppActions) {
    val companion by actions.container.companion.collectAsState()
    val available = companion?.features?.contains(SkipMarks.FEATURE) == true
    var overview by remember { mutableStateOf<SkipOverview?>(null) }
    var titles by remember { mutableStateOf<List<SkipTitle>?>(null) }
    var libraryId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var gaps by rememberSaveable { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(available) {
        if (available) runCatching { actions.server.skipOverview() }.onSuccess { overview = it }.onFailure { error = "Could not reach the server: ${it.message}" }
    }
    LaunchedEffect(available, libraryId, query, gaps) {
        if (!available) return@LaunchedEffect
        delay(300) // typing settles first
        runCatching { actions.server.skipTitles(libraryId, query, gaps) }.onSuccess { titles = it }.onFailure { error = "Could not reach the server: ${it.message}" }
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Skip marks", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                when {
                    !available -> Text("Requires the Nitrate Companion on your server", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    overview == null -> CircularProgressIndicator()
                    else -> overview!!.creditEpisodesWaiting.takeIf { it > 0 }?.let {
                        Text(
                            "Episodes' credits: $it waiting · read newest first, ${overview!!.creditHoursPerNight.toInt()} h a night",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        overview?.libraries?.let { libraries ->
            items(libraries, key = { "lib-" + it.id }) { l ->
                ListItem(
                    modifier = Modifier.clickable { libraryId = if (libraryId == l.id) null else l.id },
                    headlineContent = { Text((if (libraryId == l.id) "✓ " else "") + l.name) },
                    supportingContent = {
                        Column {
                            l.intros?.let { Text("Intros: " + it.summary()) }
                            if (l.episodes > 0) Text("Recaps: ${l.recaps}")
                            Text("Credits: " + l.credits.summary())
                            if (l.withScenes > 0) Text("Scenes in the credits: " + count(l.withScenes, if (l.episodes > 0) "title" else "film"))
                            if (l.off) Text("Warning: switched off in this library's media segment providers, so no app receives these", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    trailingContent = { Text(listOfNotNull(l.shows.takeIf { it > 0 }?.let { "$it shows" }, l.films.takeIf { it > 0 }?.let { "$it films" }).joinToString("\n"), style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
        if (available) {
            item {
                Column(Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { query = it }, label = { Text("Find a show or film") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(gaps, { gaps = true }, label = { Text("Most missing first") })
                        FilterChip(!gaps, { gaps = false }, label = { Text("By name") })
                    }
                }
            }
            items(titles.orEmpty(), key = { "t-" + it.id }) { t ->
                ListItem(
                    modifier = Modifier.clickable { actions.nav.navigate(SkipDetailRoute(t.id)) },
                    headlineContent = { Text(t.name + (t.year?.let { " ($it)" } ?: "")) },
                    supportingContent = { Text(titleLine(t)) },
                    trailingContent = { Text(if (t.show) "${t.episodes} episodes" else "Film", style = MaterialTheme.typography.labelMedium) },
                )
            }
            if (titles?.isEmpty() == true) item { Text("Nothing by that name", Modifier.padding(ScreenPadding), color = MaterialTheme.colorScheme.onSurfaceVariant) }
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
 * credits, why it has none, and what Jellyfin holds for it (what every app is given). Episodes are
 * listed by number; tapping one shows its name and file. "Why none?" asks the server how close
 * each episode without an intro came; Check now has the server read the show again.
 */
@Composable
fun SkipDetailScreen(actions: AppActions, itemId: String) {
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<SkipDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var asked by remember { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var hints by remember { mutableStateOf(mapOf<String, SkipHint>()) }
    var hinting by remember { mutableStateOf<Int?>(null) }
    suspend fun load() {
        runCatching { actions.server.skipDetail(itemId) }.onSuccess { detail = it; error = null }.onFailure { error = "Could not reach the server: ${it.message}" }
    }
    LaunchedEffect(itemId) { load() }
    // While the server checks, look again now and then.
    LaunchedEffect(detail?.checking, asked) {
        if (detail?.checking == true || asked) {
            delay(15_000)
            asked = false
            load()
        }
    }
    val d = detail
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(d?.let { it.name + (it.year?.let { y -> " ($y)" } ?: "") } ?: "Skip marks", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (d == null && error == null) CircularProgressIndicator()
                if (d != null) {
                    if (d.off) Text("Warning: switched off in this library's media segment providers, so no app receives these", color = MaterialTheme.colorScheme.error)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(enabled = !d.checking && !asked, onClick = {
                            scope.launch { runCatching { actions.server.checkSkipsNow(itemId) }.onSuccess { asked = true } }
                        }) { Text(if (d.checking || asked) "Checking on the server…" else "Check now") }
                    }
                }
            }
        }
        d?.film?.let { film -> item(key = film.id) { EpisodeMarks(film, open == film.id, null) { open = if (open == film.id) null else film.id } } }
        d?.seasons?.forEach { season ->
            item(key = "s-${season.number}-${season.name}") {
                Column(Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(season.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text("Intros: " + season.intros.summary(), style = MaterialTheme.typography.bodySmall)
                    Text("Recaps: ${season.recaps} · Credits: " + season.credits.summary(), style = MaterialTheme.typography.bodySmall)
                    if (season.withScenes > 0) Text("Scenes in the credits: " + count(season.withScenes, "episode"), style = MaterialTheme.typography.bodySmall)
                    if (season.intros.found < season.intros.possible) {
                        TextButton(enabled = hinting == null, onClick = {
                            hinting = season.number ?: -1
                            scope.launch {
                                runCatching { actions.server.skipHints(d.id, season.number) }
                                    .onSuccess { found -> hints = hints + found.associateBy { it.episodeId } }
                                hinting = null
                            }
                        }) { Text(if (hinting == (season.number ?: -1)) "Searching…" else "Why no intro?") }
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
        modifier = Modifier.clickable(onClick = onToggle),
        headlineContent = { Text(if (open) SkipMarks.label(e) else label) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                e.intro?.let { Text("Intro: ${it.mark}${it.words}" + (it.why?.takeIf { _ -> !it.found }?.let { w -> " · $w" } ?: "")) }
                hint?.let { Text("  " + it.why, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                e.recap?.let { if (it.state != dev.nitrate.core.companion.SkipMark.NONE) Text("Recap: ${it.mark}${it.words}") }
                Text("Credits: ${e.credits.mark}${e.credits.words}" + (e.credits.why?.takeIf { !e.credits.found }?.let { " · $it" } ?: ""))
                e.scenes.forEach { Text(it.words) }
                if (open) {
                    Text("Jellyfin holds: " + (e.held.joinToString(" · ") { it.words }.ifEmpty { "nothing" }), style = MaterialTheme.typography.bodySmall)
                    e.path?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        },
    )
}
