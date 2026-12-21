package dev.nitrate.tv.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.AppContainer
import dev.nitrate.android.nowMs
import dev.nitrate.android.words.saidText
import dev.nitrate.android.words.text
import dev.nitrate.core.comingup.ComingUp
import dev.nitrate.core.comingup.ComingUpEntry
import dev.nitrate.core.comingup.ComingUpPage
import dev.nitrate.core.comingup.EpisodesAiring
import dev.nitrate.core.comingup.PartOpens
import dev.nitrate.core.comingup.SessionPlanned
import dev.nitrate.core.comingup.detail
import dev.nitrate.core.comingup.title
import dev.nitrate.core.pages.cardPicture
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.partners.spoilerBlur
import dev.nitrate.tv.ui.partners.spoilerSafe
import dev.nitrate.tv.ui.rows.wideImage
import dev.nitrate.tv.ui.theme.OutlinedButton

/**
 * Coming up (You → Coming up): day by day for four weeks, the episodes airing and what the user's
 * watch groups have planned (core `comingup/ComingUp`). OK on an episode opens its show, on a
 * group's line the group's page.
 */
@Composable
fun ComingUpScreen(container: AppContainer, onOpenShow: (String) -> Unit, onOpenGroup: (group: String, title: String?) -> Unit) {
    val partners by container.partners.collectAsState()
    var everyShow by rememberSaveable { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    val answer by produceState<Result<ComingUpPage>?>(null, partners, tries) {
        if (value?.isFailure == true) value = null
        // Asked again meanwhile (a group changed): that one answers, and this one's end is no error.
        value = runCatching { container.comingUp() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }
    val page = answer?.getOrNull()
    val now = remember(answer) { nowMs() }
    val today = ComingUp.today(now, container.platform.utcOffsetMs())
    val days = remember(page, everyShow, today) { page?.let { ComingUp.days(it.upcoming, it.groups, now, today, everyShow) }.orEmpty() }
    val first = remember { FocusRequester() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.coming_up_title), style = MaterialTheme.typography.headlineMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!everyShow, { everyShow = false }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.coming_up_yours)) }
                    FilterChip(everyShow, { everyShow = true }) { Text(stringResource(R.string.coming_up_every)) }
                }
                val failed = answer?.exceptionOrNull()
                when {
                    answer == null -> Text(stringResource(R.string.coming_up_reading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    failed != null -> {
                        Text(stringResource(R.string.coming_up_failed, failed.saidText() ?: failed::class.simpleName.orEmpty()), color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = { tries++ }) { Text(stringResource(R.string.coming_up_try_again)) }
                    }
                    days.isEmpty() -> Text(stringResource(if (everyShow) R.string.coming_up_empty_every else R.string.coming_up_empty_yours), modifier = Modifier.widthIn(max = 760.dp))
                }
            }
        }
        days.forEach { day ->
            item(key = "day/${day.day}") {
                Text(
                    ComingUp.dayLabel(day.day, today).text(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 18.dp, bottom = 4.dp).semantics { heading() },
                )
            }
            items(day.entries, key = { it.key }) { e ->
                EntryLine(container, page!!, e) {
                    when (e) {
                        is EpisodesAiring -> onOpenShow(e.seriesId ?: e.episodes.first().id)
                        is SessionPlanned -> onOpenGroup(e.groupId, null)
                        is PartOpens -> onOpenGroup(e.groupId, e.titleId)
                    }
                }
            }
        }
        if (page != null) item(key = "note") {
            Text(
                stringResource(R.string.coming_up_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 20.dp).widthIn(max = 760.dp),
            )
        }
    }
    LaunchedEffect(Unit) {
        repeat(20) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(50) }
    }
}

@Composable
private fun EntryLine(container: AppContainer, page: ComingUpPage, entry: ComingUpEntry, onClick: () -> Unit) {
    // An episode as the spoiler settings let it be shown: its name and its picture.
    val picture = page.pictureOf(entry)?.let { spoilerSafe(it) }
    val name = picture?.takeIf { entry is EpisodesAiring }?.name
    ListItem(
        selected = false,
        onClick = onClick,
        headlineContent = { Text(entry.title.text(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(entry.detail(name).text(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = {
            Box(Modifier.width(96.dp).height(54.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
                picture?.let { p ->
                    val shown = LocalDisplayPrefs.current.cardPicture(p)
                    AsyncImage(wideImage(container.server, shown), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(shown))
                }
            }
        },
        modifier = Modifier.widthIn(max = 860.dp),
    )
}
