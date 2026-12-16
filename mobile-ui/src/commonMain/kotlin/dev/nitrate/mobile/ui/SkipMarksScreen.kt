package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.core.words.joined
import dev.nitrate.android.words.text
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import dev.nitrate.core.companion.SkipLibrary
import dev.nitrate.core.companion.SkipLibraryName
import dev.nitrate.core.companion.SkipMarks
import dev.nitrate.core.companion.SkipOverview
import dev.nitrate.core.companion.SkipTitle
import dev.nitrate.core.companion.SkipTitleName
import dev.nitrate.core.companion.SkipFinds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.companion_required
import dev.nitrate.mobile.ui.res.server_unreachable
import dev.nitrate.mobile.ui.res.skip_marks_by_name
import dev.nitrate.mobile.ui.res.skip_marks_check_now
import dev.nitrate.mobile.ui.res.skip_marks_checking
import dev.nitrate.mobile.ui.res.skip_marks_credits_line
import dev.nitrate.mobile.ui.res.skip_marks_credits_mark
import dev.nitrate.mobile.ui.res.skip_marks_credits_missing
import dev.nitrate.mobile.ui.res.skip_marks_credits_none
import dev.nitrate.mobile.ui.res.skip_marks_credits_not_read
import dev.nitrate.mobile.ui.res.skip_marks_credits_short
import dev.nitrate.mobile.ui.res.skip_marks_credits_unreadable
import dev.nitrate.mobile.ui.res.skip_marks_credits_waiting
import dev.nitrate.mobile.ui.res.skip_marks_counting_now
import dev.nitrate.mobile.ui.res.skip_marks_not_counted
import dev.nitrate.mobile.ui.res.skip_marks_episodes
import dev.nitrate.mobile.ui.res.skip_marks_film
import dev.nitrate.mobile.ui.res.skip_marks_films
import dev.nitrate.mobile.ui.res.skip_marks_find
import dev.nitrate.mobile.ui.res.skip_marks_found_nothing
import dev.nitrate.mobile.ui.res.skip_marks_found_scene
import dev.nitrate.mobile.ui.res.skip_marks_found_credits
import dev.nitrate.mobile.ui.res.skip_marks_found_recap
import dev.nitrate.mobile.ui.res.skip_marks_found_intro
import dev.nitrate.mobile.ui.res.skip_marks_held
import dev.nitrate.mobile.ui.res.skip_marks_held_nothing
import dev.nitrate.mobile.ui.res.skip_marks_intro_mark
import dev.nitrate.mobile.ui.res.skip_marks_intros_line
import dev.nitrate.mobile.ui.res.skip_marks_most_missing
import dev.nitrate.mobile.ui.res.skip_marks_nothing_by_name
import dev.nitrate.mobile.ui.res.skip_marks_recap_mark
import dev.nitrate.mobile.ui.res.skip_marks_recaps_line
import dev.nitrate.mobile.ui.res.skip_marks_scenes_episodes
import dev.nitrate.mobile.ui.res.skip_marks_scenes_films
import dev.nitrate.mobile.ui.res.skip_marks_scenes_titles
import dev.nitrate.mobile.ui.res.skip_marks_searching
import dev.nitrate.mobile.ui.res.skip_marks_season_recaps_credits
import dev.nitrate.mobile.ui.res.skip_marks_shows
import dev.nitrate.mobile.ui.res.skip_marks_show
import dev.nitrate.mobile.ui.res.skip_marks_switched_off
import dev.nitrate.mobile.ui.res.skip_marks_title
import dev.nitrate.mobile.ui.res.skip_marks_title_credits
import dev.nitrate.mobile.ui.res.skip_marks_title_credits_of
import dev.nitrate.mobile.ui.res.skip_marks_title_intros
import dev.nitrate.mobile.ui.res.skip_marks_title_recaps
import dev.nitrate.mobile.ui.res.skip_marks_title_scene
import dev.nitrate.mobile.ui.res.skip_marks_title_with_scenes
import dev.nitrate.mobile.ui.res.skip_marks_why_no_intro
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Settings → Tools → Skip marks (admins, Companion feature `skips`): how many episodes have an
 * intro, recap and final credits found, by library and by show or film, the ones missing most
 * first or found by name. A show opens [SkipDetailScreen]. With `skipslibraries` the libraries
 * are named at once and only the chosen one is counted and listed (the first to begin with), so a
 * large server never makes the page wait for all of them.
 */
@Composable
fun SkipMarksScreen(actions: AppActions) {
    val companion by actions.container.companion.collectAsState()
    val available = companion?.features?.contains(SkipMarks.FEATURE) == true
    val oneAtATime = companion?.features?.contains(SkipMarks.LIBRARIES_FEATURE) == true
    var overview by remember { mutableStateOf<SkipOverview?>(null) }
    var names by remember { mutableStateOf<List<SkipLibraryName>?>(null) }
    var counted by remember { mutableStateOf(mapOf<String, SkipLibrary>()) }
    // One library's overview at a time says how many of its episodes' credits are waiting.
    var waiting by remember { mutableStateOf(mapOf<String, SkipOverview>()) }
    var titles by remember { mutableStateOf<List<SkipTitle>?>(null) }
    var libraryId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var gapsChosen by rememberSaveable { mutableStateOf<Boolean?>(null) }
    // By name to begin with where the Companion lists names at once; most missing first needs the library counted.
    val gaps = gapsChosen ?: !oneAtATime
    var byName by remember { mutableStateOf<List<SkipTitleName>?>(null) }
    // Each library's titles with something found (absent: nothing yet), kept while the page is open.
    var finds by remember { mutableStateOf(mapOf<String, Map<String, SkipFinds>>()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(available, oneAtATime) {
        if (!available) return@LaunchedEffect
        if (oneAtATime) {
            runCatching { actions.server.skipLibraries() }
                .onSuccess { names = it; if (libraryId == null) libraryId = it.firstOrNull()?.id }
                .onFailure { error = getString(Res.string.server_unreachable, it.said().toString()) }
        } else {
            runCatching { actions.server.skipOverview() }.onSuccess { overview = it; names = it.libraries.map { l -> SkipLibraryName(l.id, l.name, l.off) }; counted = it.libraries.associateBy { l -> l.id } }.onFailure { error = getString(Res.string.server_unreachable, it.said().toString()) }
        }
    }
    LaunchedEffect(oneAtATime, libraryId) {
        val id = libraryId ?: return@LaunchedEffect
        if (!oneAtATime || id in finds) return@LaunchedEffect
        runCatching { actions.server.skipFinds(id) }.onSuccess { found -> finds = finds + (id to found.associateBy { it.id }) }
    }
    LaunchedEffect(oneAtATime, libraryId, gaps) {
        val id = libraryId ?: return@LaunchedEffect
        if (!oneAtATime || !gaps || id in counted) return@LaunchedEffect
        runCatching { actions.server.skipOverview(id) }
            .onSuccess { o -> waiting = waiting + (id to o); counted = counted + o.libraries.associateBy { it.id } }
            .onFailure { error = getString(Res.string.server_unreachable, it.said().toString()) }
    }
    LaunchedEffect(available, libraryId, query, gaps) {
        if (!available) return@LaunchedEffect
        // Every library at once walks every episode on the server: only one library at a time.
        if (oneAtATime && libraryId == null) return@LaunchedEffect
        titles = null
        byName = null
        delay(300) // typing settles first
        val id = libraryId
        if (oneAtATime && !gaps && id != null) {
            // Names only: Jellyfin reads the shows and films, never their episodes, so this answers at once.
            runCatching { actions.server.skipNames(id, query) }.onSuccess { byName = it }.onFailure { error = getString(Res.string.server_unreachable, it.said().toString()) }
            return@LaunchedEffect
        }
        runCatching { actions.server.skipTitles(libraryId, query, gaps) }.onSuccess { titles = it }.onFailure { error = getString(Res.string.server_unreachable, it.said().toString()) }
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.skip_marks_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                when {
                    !available -> Text(stringResource(Res.string.companion_required), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    names == null -> CircularProgressIndicator()
                    else -> (if (oneAtATime) waiting[libraryId] else overview)?.let { o -> o.creditEpisodesWaiting.takeIf { it > 0 }?.let { it to o.creditHoursPerNight } }?.let { (count, hours) ->
                        Text(
                            stringResource(Res.string.skip_marks_credits_waiting, count, hours.toInt()),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        names?.let { libraries ->
            items(libraries, key = { "lib-" + it.id }) { named ->
                val l = counted[named.id]
                ListItem(
                    modifier = Modifier.clickable { libraryId = if (libraryId == named.id && !oneAtATime) null else named.id },
                    headlineContent = { Text((if (libraryId == named.id) "✓ " else "") + named.name) },
                    supportingContent = {
                        if (l == null) Column {
                            Text(stringResource(if (libraryId == named.id && gaps) Res.string.skip_marks_counting_now else Res.string.skip_marks_not_counted))
                            if (named.off) Text(stringResource(Res.string.skip_marks_switched_off), color = MaterialTheme.colorScheme.error)
                        } else Column {
                            l.intros?.let { Text(stringResource(Res.string.skip_marks_intros_line, it.summary().text())) }
                            if (l.episodes > 0) Text(stringResource(Res.string.skip_marks_recaps_line, l.recaps))
                            Text(stringResource(Res.string.skip_marks_credits_line, l.credits.summary().text()))
                            if (l.withScenes > 0) Text(if (l.episodes > 0) pluralStringResource(Res.plurals.skip_marks_scenes_titles, l.withScenes, l.withScenes) else pluralStringResource(Res.plurals.skip_marks_scenes_films, l.withScenes, l.withScenes))
                            if (l.off) Text(stringResource(Res.string.skip_marks_switched_off), color = MaterialTheme.colorScheme.error)
                        }
                    },
                    trailingContent = { if (l != null) Text(listOfNotNull(l.shows.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.skip_marks_shows, it, it) }, l.films.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.skip_marks_films, it, it) }).joinToString("\n"), style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
        if (available) {
            item {
                Column(Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { query = it }, label = { Text(stringResource(Res.string.skip_marks_find)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(gaps, { gapsChosen = true }, label = { Text(stringResource(Res.string.skip_marks_most_missing)) })
                        FilterChip(!gaps, { gapsChosen = false }, label = { Text(stringResource(Res.string.skip_marks_by_name)) })
                    }
                }
            }
            items(titles.orEmpty(), key = { "t-" + it.id }) { t ->
                ListItem(
                    modifier = Modifier.clickable { actions.nav.navigate(SkipDetailRoute(t.id)) },
                    headlineContent = { Text(t.name + (t.year?.let { " ($it)" } ?: "")) },
                    supportingContent = { Text(titleLine(t)) },
                    trailingContent = { Text(if (t.show) pluralStringResource(Res.plurals.skip_marks_episodes, t.episodes, t.episodes) else stringResource(Res.string.skip_marks_film), style = MaterialTheme.typography.labelMedium) },
                )
            }
            items(byName.orEmpty(), key = { "n-" + it.id }) { t ->
                ListItem(
                    modifier = Modifier.clickable { actions.nav.navigate(SkipDetailRoute(t.id)) },
                    headlineContent = { Text(t.name + (t.year?.let { " ($it)" } ?: "")) },
                    supportingContent = finds[libraryId]?.let { found -> { FoundMarks(found[t.id]) } },
                    trailingContent = { Text(stringResource(if (t.show) Res.string.skip_marks_show else Res.string.skip_marks_film), style = MaterialTheme.typography.labelMedium) },
                )
            }
            if (titles?.isEmpty() == true || byName?.isEmpty() == true) item { Text(stringResource(Res.string.skip_marks_nothing_by_name), Modifier.padding(ScreenPadding), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** What a title has had found, as marks ("Intro", "Credits"…), or that nothing has been found yet. */
@Composable
private fun FoundMarks(found: SkipFinds?) {
    val marks = listOfNotNull(
        found?.intro?.takeIf { it }?.let { stringResource(Res.string.skip_marks_found_intro) },
        found?.recap?.takeIf { it }?.let { stringResource(Res.string.skip_marks_found_recap) },
        found?.credits?.takeIf { it }?.let { stringResource(Res.string.skip_marks_found_credits) },
        found?.scenes?.takeIf { it }?.let { stringResource(Res.string.skip_marks_found_scene) },
    )
    if (marks.isEmpty()) {
        Text(stringResource(Res.string.skip_marks_found_nothing), color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
        marks.forEach { mark ->
            Text(
                mark,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/** "Intros 4 of 34 · Recaps 0 · Credits 30 of 36 · 2 with scenes in the credits" for a show; "Credits ✓ · Scene in the credits" for a film. */
@Composable
internal fun titleLine(t: SkipTitle): String = listOfNotNull(
    t.intros?.let { stringResource(Res.string.skip_marks_title_intros, it.found, it.possible) },
    t.intros?.let { stringResource(Res.string.skip_marks_title_recaps, t.recaps) },
    if (t.show) stringResource(Res.string.skip_marks_title_credits_of, t.credits.found, t.credits.possible) else stringResource(Res.string.skip_marks_title_credits, creditsWord(t.credits)),
    t.withScenes.takeIf { it > 0 }?.let { if (t.show) stringResource(Res.string.skip_marks_title_with_scenes, it) else stringResource(Res.string.skip_marks_title_scene) },
).joinToString(" · ")

@Composable
private fun creditsWord(c: SkipCounts) = when {
    c.found > 0 -> "✓"
    c.none > 0 -> stringResource(Res.string.skip_marks_credits_none)
    c.missing > 0 -> stringResource(Res.string.skip_marks_credits_missing)
    c.unreadable > 0 -> stringResource(Res.string.skip_marks_credits_unreadable)
    c.short > 0 -> stringResource(Res.string.skip_marks_credits_short)
    else -> stringResource(Res.string.skip_marks_credits_not_read)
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
        runCatching { actions.server.skipDetail(itemId) }.onSuccess { detail = it; error = null }.onFailure { error = getString(Res.string.server_unreachable, it.said().toString()) }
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
                Text(d?.let { it.name + (it.year?.let { y -> " ($y)" } ?: "") } ?: stringResource(Res.string.skip_marks_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (d == null && error == null) CircularProgressIndicator()
                if (d != null) {
                    if (d.off) Text(stringResource(Res.string.skip_marks_switched_off), color = MaterialTheme.colorScheme.error)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(enabled = !d.checking && !asked, onClick = {
                            scope.launch { runCatching { actions.server.checkSkipsNow(itemId) }.onSuccess { asked = true } }
                        }) { Text(if (d.checking || asked) stringResource(Res.string.skip_marks_checking) else stringResource(Res.string.skip_marks_check_now)) }
                    }
                }
            }
        }
        d?.film?.let { film -> item(key = film.id) { EpisodeMarks(film, open == film.id, null) { open = if (open == film.id) null else film.id } } }
        d?.seasons?.forEach { season ->
            item(key = "s-${season.number}-${season.name}") {
                Column(Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(season.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(Res.string.skip_marks_intros_line, season.intros.summary().text()), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(Res.string.skip_marks_season_recaps_credits, season.recaps, season.credits.summary().text()), style = MaterialTheme.typography.bodySmall)
                    if (season.withScenes > 0) Text(pluralStringResource(Res.plurals.skip_marks_scenes_episodes, season.withScenes, season.withScenes), style = MaterialTheme.typography.bodySmall)
                    if (season.intros.found < season.intros.possible) {
                        TextButton(enabled = hinting == null, onClick = {
                            hinting = season.number ?: -1
                            scope.launch {
                                runCatching { actions.server.skipHints(d.id, season.number) }
                                    .onSuccess { found -> hints = hints + found.associateBy { it.episodeId } }
                                hinting = null
                            }
                        }) { Text(if (hinting == (season.number ?: -1)) stringResource(Res.string.skip_marks_searching) else stringResource(Res.string.skip_marks_why_no_intro)) }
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
        headlineContent = { Text(if (open) SkipMarks.label(e).text() else label) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                e.intro?.let { Text(stringResource(Res.string.skip_marks_intro_mark, it.mark, it.words.text()) + (it.reason?.takeIf { _ -> !it.found }?.let { w -> " · " + w.text() } ?: "")) }
                hint?.let { Text("  " + it.reason.text(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                e.recap?.let { if (it.state != dev.nitrate.core.companion.SkipMark.NONE) Text(stringResource(Res.string.skip_marks_recap_mark, it.mark, it.words.text())) }
                Text(stringResource(Res.string.skip_marks_credits_mark, e.credits.mark, e.credits.words.text()) + (e.credits.reason?.takeIf { !e.credits.found }?.let { " · " + it.text() } ?: ""))
                e.scenes.forEach { Text(it.words.text()) }
                if (open) {
                    Text(stringResource(Res.string.skip_marks_held, e.held.map { it.words }.joined().text().ifEmpty { stringResource(Res.string.skip_marks_held_nothing) }), style = MaterialTheme.typography.bodySmall)
                    e.path?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        },
    )
}
