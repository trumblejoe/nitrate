package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.coming_up_back
import dev.nitrate.mobile.ui.res.coming_up_empty_every
import dev.nitrate.mobile.ui.res.coming_up_empty_yours
import dev.nitrate.mobile.ui.res.coming_up_every
import dev.nitrate.mobile.ui.res.coming_up_failed
import dev.nitrate.mobile.ui.res.coming_up_note
import dev.nitrate.mobile.ui.res.coming_up_reading
import dev.nitrate.mobile.ui.res.coming_up_title
import dev.nitrate.mobile.ui.res.coming_up_try_again
import dev.nitrate.mobile.ui.res.coming_up_yours
import org.jetbrains.compose.resources.stringResource

/**
 * Coming up (You → Coming up): day by day for four weeks, the episodes airing and what the user's
 * watch groups have planned (core `comingup/ComingUp`). An episode opens its show, a group's line
 * the group's page.
 */
@Composable
fun ComingUpScreen(actions: AppActions) {
    val container = actions.container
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

    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(vertical = ScreenPadding),
    ) {
        item("head") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { actions.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.coming_up_back)) }
                    Text(stringResource(Res.string.coming_up_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                }
                Column(Modifier.padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!everyShow, { everyShow = false }, label = { Text(stringResource(Res.string.coming_up_yours)) })
                        FilterChip(everyShow, { everyShow = true }, label = { Text(stringResource(Res.string.coming_up_every)) })
                    }
                    val failed = answer?.exceptionOrNull()
                    when {
                        answer == null -> Text(stringResource(Res.string.coming_up_reading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        failed != null -> {
                            Text(stringResource(Res.string.coming_up_failed, failed.saidText() ?: failed::class.simpleName.orEmpty()), color = MaterialTheme.colorScheme.error)
                            OutlinedButton(onClick = { tries++ }) { Text(stringResource(Res.string.coming_up_try_again)) }
                        }
                        days.isEmpty() -> Text(stringResource(if (everyShow) Res.string.coming_up_empty_every else Res.string.coming_up_empty_yours))
                    }
                }
            }
        }
        days.forEach { day ->
            item("day/${day.day}") {
                Text(
                    ComingUp.dayLabel(day.day, today).text(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 18.dp, bottom = 4.dp).semantics { heading() },
                )
            }
            items(day.entries, key = { it.key }) { e ->
                EntryLine(actions, page!!, e) {
                    when (e) {
                        is EpisodesAiring -> actions.nav.navigate(DetailsRoute(e.seriesId ?: e.episodes.first().id))
                        is SessionPlanned -> actions.nav.navigate(GroupRoute(e.groupId))
                        is PartOpens -> actions.nav.navigate(GroupRoute(e.groupId, e.titleId))
                    }
                }
            }
        }
        if (page != null) item("note") {
            Text(
                stringResource(Res.string.coming_up_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 20.dp),
            )
        }
    }
}

@Composable
private fun EntryLine(actions: AppActions, page: ComingUpPage, entry: ComingUpEntry, onClick: () -> Unit) {
    // An episode as the spoiler settings let it be shown: its name and its picture.
    val picture = page.pictureOf(entry)?.let { spoilerSafe(it) }
    val name = picture?.takeIf { entry is EpisodesAiring }?.name
    Row(
        Modifier.fillMaxWidth().pressable(onClick).padding(horizontal = ScreenPadding, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(96.dp).height(54.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
            picture?.let { p ->
                val shown = LocalDisplayPrefs.current.cardPicture(p)
                AsyncImage(actions.server.cardImage(shown, CardShape.WIDE), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(shown))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(entry.title.text(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.detail(name).text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
