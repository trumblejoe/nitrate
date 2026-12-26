package dev.nitrate.tv.ui.settings

import dev.nitrate.tv.ui.theme.errorText
import dev.nitrate.android.words.said
import dev.nitrate.core.words.joined
import dev.nitrate.android.words.text
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.companion.SkipCounts
import dev.nitrate.core.companion.SkipDetail
import dev.nitrate.core.companion.SkipEpisode
import dev.nitrate.core.companion.SkipHint
import dev.nitrate.core.companion.SkipLibrary
import dev.nitrate.core.companion.SkipLibraryName
import dev.nitrate.core.companion.SkipMark
import dev.nitrate.core.companion.SkipMarks
import dev.nitrate.core.companion.SkipOverview
import dev.nitrate.core.companion.SkipTitle
import dev.nitrate.core.companion.SkipTitleName
import dev.nitrate.core.companion.SkipFinds
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.TvTextField
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Settings → Tools → Skip marks (admins, Companion feature `skips`): intros, recaps and final
 * credits found, by library and by show or film (most missing first, or by name, or found by
 * typing). OK on a library narrows the list to it; OK on a title opens [SkipDetailScreen].
 * With `skipslibraries` the libraries are named at once and only the chosen one is counted and
 * listed (the first to begin with), so a large server never makes the page wait for all of them.
 */
@Composable
fun SkipMarksScreen(container: AppContainer, onOpen: (String) -> Unit) {
    val companion by container.companion.collectAsState()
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
    val first = remember { FocusRequester() }
    val context = LocalContext.current
    LaunchedEffect(available, oneAtATime) {
        if (!available) return@LaunchedEffect
        if (oneAtATime) {
            runCatching { container.server.skipLibraries() }
                .onSuccess { names = it; if (libraryId == null) libraryId = it.firstOrNull()?.id }
                .onFailure { error = context.getString(R.string.skip_marks_unreachable, it.said().toString()) }
        } else {
            runCatching { container.server.skipOverview() }.onSuccess { overview = it; names = it.libraries.map { l -> SkipLibraryName(l.id, l.name, l.off) }; counted = it.libraries.associateBy { l -> l.id } }.onFailure { error = context.getString(R.string.skip_marks_unreachable, it.said().toString()) }
        }
    }
    LaunchedEffect(oneAtATime, libraryId) {
        val id = libraryId ?: return@LaunchedEffect
        if (!oneAtATime || id in finds) return@LaunchedEffect
        runCatching { container.server.skipFinds(id) }.onSuccess { found -> finds = finds + (id to found.associateBy { it.id }) }
    }
    LaunchedEffect(oneAtATime, libraryId, gaps) {
        val id = libraryId ?: return@LaunchedEffect
        if (!oneAtATime || !gaps || id in counted) return@LaunchedEffect
        runCatching { container.server.skipOverview(id) }
            .onSuccess { o -> waiting = waiting + (id to o); counted = counted + o.libraries.associateBy { it.id } }
            .onFailure { error = context.getString(R.string.skip_marks_unreachable, it.said().toString()) }
    }
    LaunchedEffect(available, libraryId, query, gaps) {
        if (!available) return@LaunchedEffect
        // Every library at once walks every episode on the server: only one library at a time.
        if (oneAtATime && libraryId == null) return@LaunchedEffect
        titles = null
        byName = null
        delay(300)
        val id = libraryId
        if (oneAtATime && !gaps && id != null) {
            // Names only: Jellyfin reads the shows and films, never their episodes, so this answers at once.
            runCatching { container.server.skipNames(id, query) }.onSuccess { byName = it }.onFailure { error = context.getString(R.string.skip_marks_unreachable, it.said().toString()) }
            return@LaunchedEffect
        }
        runCatching { container.server.skipTitles(libraryId, query, gaps) }.onSuccess { titles = it }.onFailure { error = context.getString(R.string.skip_marks_unreachable, it.said().toString()) }
    }
    LaunchedEffect(names != null) { repeat(5) { runCatching { first.requestFocus() }; delay(60) } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Text(stringResource(R.string.skip_marks_title), style = MaterialTheme.typography.headlineMedium)
                when {
                    !available -> Text(stringResource(R.string.skip_marks_requires_companion), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    names == null -> Text(stringResource(R.string.skip_marks_contacting), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> (if (oneAtATime) waiting[libraryId] else overview)?.let { o -> o.creditEpisodesWaiting.takeIf { it > 0 }?.let { it to o.creditHoursPerNight } }?.let { (count, hours) ->
                        Text(
                            stringResource(R.string.skip_marks_credits_waiting, count, hours.toInt()),
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        names?.forEachIndexed { n, named ->
            val l = counted[named.id]
            item(key = "lib-" + named.id) {
                ListItem(
                    selected = libraryId == named.id,
                    onClick = { libraryId = if (libraryId == named.id && !oneAtATime) null else named.id },
                    headlineContent = { Text((if (libraryId == named.id) "✓ " else "") + named.name) },
                    supportingContent = {
                        if (l == null) {
                            Text(
                                stringResource(if (libraryId == named.id && gaps) R.string.skip_marks_counting_now else R.string.skip_marks_not_counted),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (named.off) Text(stringResource(R.string.skip_marks_switched_off), style = MaterialTheme.typography.bodySmall, color = errorText())
                        } else Column {
                            l.intros?.let { Text(stringResource(R.string.skip_marks_intros, it.summary().text()), style = MaterialTheme.typography.bodySmall) }
                            if (l.episodes > 0) Text(stringResource(R.string.skip_marks_recaps, l.recaps), style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.skip_marks_credits, l.credits.summary().text()), style = MaterialTheme.typography.bodySmall)
                            if (l.withScenes > 0) Text(pluralStringResource(if (l.episodes > 0) R.plurals.skip_marks_scenes_titles else R.plurals.skip_marks_scenes_films, l.withScenes, l.withScenes), style = MaterialTheme.typography.bodySmall)
                            if (l.off) Text(stringResource(R.string.skip_marks_switched_off), style = MaterialTheme.typography.bodySmall, color = errorText())
                        }
                    },
                    trailingContent = { if (l != null) Text(listOfNotNull(l.shows.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.skip_marks_shows, it, it) }, l.films.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.skip_marks_films, it, it) }).joinToString(" · ")) },
                    modifier = Modifier.widthIn(max = 1200.dp).then(if (n == 0) Modifier.focusRequester(first) else Modifier),
                )
            }
        }
        if (available) {
            item {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvTextField(query, { query = it }, placeholder = stringResource(R.string.skip_marks_find), modifier = Modifier.widthIn(max = 600.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(gaps, { gapsChosen = true }) { Text(stringResource(R.string.skip_marks_most_missing)) }
                        FilterChip(!gaps, { gapsChosen = false }) { Text(stringResource(R.string.skip_marks_by_name)) }
                    }
                }
            }
            items(titles.orEmpty(), key = { "t-" + it.id }) { t ->
                ListItem(
                    selected = false,
                    onClick = { onOpen(t.id) },
                    headlineContent = { Text(t.name + (t.year?.let { " ($it)" } ?: "")) },
                    supportingContent = { Text(titleLine(t), style = MaterialTheme.typography.bodySmall) },
                    trailingContent = { Text(if (t.show) pluralStringResource(R.plurals.skip_marks_episodes, t.episodes, t.episodes) else stringResource(R.string.skip_marks_film)) },
                    modifier = Modifier.widthIn(max = 1200.dp),
                )
            }
            items(byName.orEmpty(), key = { "n-" + it.id }) { t ->
                ListItem(
                    selected = false,
                    onClick = { onOpen(t.id) },
                    headlineContent = { Text(t.name + (t.year?.let { " ($it)" } ?: "")) },
                    supportingContent = finds[libraryId]?.let { found -> { FoundMarks(found[t.id]) } },
                    trailingContent = { Text(stringResource(if (t.show) R.string.skip_marks_show else R.string.skip_marks_film)) },
                    modifier = Modifier.widthIn(max = 1200.dp),
                )
            }
            if (titles?.isEmpty() == true || byName?.isEmpty() == true) item { Text(stringResource(R.string.skip_marks_nothing_by_name), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** What a title has had found, as marks ("Intro", "Credits"…), or that nothing has been found yet. */
@Composable
private fun FoundMarks(found: SkipFinds?) {
    val marks = listOfNotNull(
        found?.intro?.takeIf { it }?.let { stringResource(R.string.skip_marks_found_intro) },
        found?.recap?.takeIf { it }?.let { stringResource(R.string.skip_marks_found_recap) },
        found?.credits?.takeIf { it }?.let { stringResource(R.string.skip_marks_found_credits) },
        found?.scenes?.takeIf { it }?.let { stringResource(R.string.skip_marks_found_scene) },
    )
    if (marks.isEmpty()) {
        Text(stringResource(R.string.skip_marks_found_nothing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
    t.intros?.let { stringResource(R.string.skip_marks_line_intros, it.found, it.possible) },
    t.intros?.let { stringResource(R.string.skip_marks_line_recaps, t.recaps) },
    if (t.show) stringResource(R.string.skip_marks_line_credits_count, t.credits.found, t.credits.possible) else stringResource(R.string.skip_marks_line_credits, creditsWord(t.credits)),
    t.withScenes.takeIf { it > 0 }?.let { if (t.show) stringResource(R.string.skip_marks_line_with_scenes, it) else stringResource(R.string.skip_marks_line_scene) },
).joinToString(" · ")

@Composable
private fun creditsWord(c: SkipCounts) = when {
    c.found > 0 -> "✓"
    c.none > 0 -> stringResource(R.string.skip_marks_credits_none)
    c.missing > 0 -> stringResource(R.string.skip_marks_credits_missing)
    c.unreadable > 0 -> stringResource(R.string.skip_marks_credits_unreadable)
    c.short > 0 -> stringResource(R.string.skip_marks_credits_short)
    else -> stringResource(R.string.skip_marks_credits_not_read)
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
    val context = LocalContext.current
    suspend fun load() {
        runCatching { container.server.skipDetail(itemId) }.onSuccess { detail = it; error = null }.onFailure { error = context.getString(R.string.skip_marks_unreachable, it.said().toString()) }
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
                Text(d?.let { it.name + (it.year?.let { y -> " ($y)" } ?: "") } ?: stringResource(R.string.skip_marks_title), style = MaterialTheme.typography.headlineMedium)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (d == null && error == null) Text(stringResource(R.string.skip_marks_contacting), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (d != null) {
                    if (d.off) Text(stringResource(R.string.skip_marks_switched_off), color = MaterialTheme.colorScheme.error)
                    OutlinedButton(
                        enabled = !d.checking && !asked,
                        onClick = { scope.launch { runCatching { container.server.checkSkipsNow(itemId) }.onSuccess { asked = true } } },
                        modifier = Modifier.focusRequester(first),
                    ) { Text(if (d.checking || asked) stringResource(R.string.skip_marks_checking_server) else stringResource(R.string.skip_marks_check_now)) }
                }
            }
        }
        d?.film?.let { film -> item(key = film.id) { EpisodeMarks(film, open == film.id, null) { open = if (open == film.id) null else film.id } } }
        d?.seasons?.forEach { season ->
            item(key = "s-${season.number}-${season.name}") {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(season.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.skip_marks_intros, season.intros.summary().text()), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.skip_marks_season_recaps_credits, season.recaps, season.credits.summary().text()), style = MaterialTheme.typography.bodySmall)
                    if (season.withScenes > 0) Text(pluralStringResource(R.plurals.skip_marks_scenes_episodes, season.withScenes, season.withScenes), style = MaterialTheme.typography.bodySmall)
                    if (season.intros.found < season.intros.possible) {
                        OutlinedButton(enabled = hinting == null, onClick = {
                            hinting = season.number ?: -1
                            scope.launch {
                                runCatching { container.server.skipHints(d.id, season.number) }.onSuccess { found -> hints = hints + found.associateBy { it.episodeId } }
                                hinting = null
                            }
                        }) { Text(if (hinting == (season.number ?: -1)) stringResource(R.string.skip_marks_checking) else stringResource(R.string.skip_marks_why_no_intro)) }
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
        headlineContent = { Text(if (open) SkipMarks.label(e).text() else label) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val small = MaterialTheme.typography.bodySmall
                e.intro?.let { Text(it.reason?.takeIf { _ -> !it.found }?.let { w -> stringResource(R.string.skip_marks_intro_why, it.mark, it.words.text(), w.text()) } ?: stringResource(R.string.skip_marks_intro, it.mark, it.words.text()), style = small) }
                hint?.let { Text("  " + it.reason.text(), style = small, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                e.recap?.let { if (it.state != SkipMark.NONE) Text(stringResource(R.string.skip_marks_recap, it.mark, it.words.text()), style = small) }
                Text(
                    e.credits.reason?.takeIf { !e.credits.found }?.let { stringResource(R.string.skip_marks_episode_credits_why, e.credits.mark, e.credits.words.text(), it.text()) } ?: stringResource(R.string.skip_marks_episode_credits, e.credits.mark, e.credits.words.text()),
                    style = small,
                )
                e.scenes.forEach { Text(it.words.text(), style = small) }
                if (open) {
                    Text(stringResource(R.string.skip_marks_held, e.held.map { it.words }.joined().text().ifEmpty { stringResource(R.string.skip_marks_held_nothing) }), style = small)
                    e.path?.let { Text(it, style = small, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        },
        modifier = Modifier.widthIn(max = 1200.dp),
    )
}
