package dev.nitrate.tv.ui.effects

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import coil3.compose.AsyncImage
import dev.nitrate.core.themes.TitleCutoutItem
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.companion.Moments
import dev.nitrate.core.themes.OpeningStatus
import dev.nitrate.core.themes.TitleClipDetail
import dev.nitrate.core.themes.TitleClipLine
import dev.nitrate.core.themes.TitleClipPart
import dev.nitrate.core.themes.TitleClipsOverview
import dev.nitrate.tv.R
import kotlinx.coroutines.launch

/** Which titles the overview lists. */
internal enum class TitleClipsShown { ALL, WITH_CLIPS, LEFT_OUT, OFF }

/** Whether [line] is listed under [shown]. */
internal fun TitleClipsShown.lists(line: TitleClipLine): Boolean = when (this) {
    TitleClipsShown.ALL -> true
    TitleClipsShown.WITH_CLIPS -> line.opening == OpeningStatus.READY || line.moment == OpeningStatus.READY
    TitleClipsShown.LEFT_OUT -> line.opening == OpeningStatus.KEPT_OUT || line.moment == OpeningStatus.KEPT_OUT
    TitleClipsShown.OFF -> line.off
}

/**
 * Clips and cutouts' "Titles on the server": how many titles have a clip and the server's hours, and
 * (opened) every show and film with its opening, moment and cutouts, filtered by kind; choosing one
 * opens [TitleClipPanel]. Asked of the server while this is on screen, and again after a change.
 */
@Composable
internal fun TitleClipsOverview(container: AppContainer) {
    var asked by remember { mutableIntStateOf(0) }
    var report by remember { mutableStateOf<Result<TitleClipsOverview?>?>(null) }
    LaunchedEffect(asked) { report = runCatching { container.server.titleClips() } }
    var open by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(TitleClipsShown.ALL) }
    var chosen by remember { mutableStateOf<String?>(null) }
    val r = report
    val overview = r?.getOrNull()
    val anyOn = overview != null && (overview.cutoutsOn || overview.openingsOn || overview.momentsOn)
    val summary = when {
        r == null -> stringResource(R.string.title_clips_asking)
        r.isFailure -> stringResource(R.string.title_clips_unreachable)
        overview == null -> stringResource(R.string.title_clips_no_companion)
        !anyOn -> stringResource(R.string.title_clips_all_off)
        else -> stringResource(R.string.title_clips_summary, overview.withClips, overview.titles.size, overview.startHour, overview.endHour)
    }
    val titles = overview?.takeIf { anyOn }?.titles.orEmpty()
    ListItem(
        selected = false, onClick = { if (titles.isNotEmpty()) open = true },
        headlineContent = { Text(stringResource(R.string.title_clips_title)) },
        supportingContent = { Text(summary) },
        trailingContent = { if (titles.isNotEmpty()) Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (open) {
        val first = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvPanel({ open = false }, width = 680) {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item { Text(stringResource(R.string.title_clips_title), style = MaterialTheme.typography.headlineSmall) }
                item { Text(summary, style = MaterialTheme.typography.bodyMedium) }
                item(key = "shown") {
                    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TitleClipsShown.entries.forEach { s ->
                            FilterChip(
                                selected = shown == s, onClick = { shown = s },
                                modifier = if (s == TitleClipsShown.ALL) Modifier.focusRequester(first) else Modifier,
                            ) { Text(stringResource(shownName(s))) }
                        }
                    }
                }
                val listed = titles.filter { shown.lists(it) }
                if (listed.isEmpty()) item { Text(stringResource(R.string.title_clips_none_listed), style = MaterialTheme.typography.bodyMedium) }
                items(listed, key = { it.id }) { line ->
                    ListItem(
                        selected = false, onClick = { chosen = line.id },
                        headlineContent = { Text(line.name) },
                        supportingContent = { TitleClipLineText(line, overview!!) },
                        trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    )
                }
            }
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
    chosen?.let { id -> TitleClipPanel(container, id, onDismiss = { chosen = null }, onChanged = { asked++ }) }
}

@Composable
private fun shownName(s: TitleClipsShown) = when (s) {
    TitleClipsShown.ALL -> R.string.title_clips_shown_all
    TitleClipsShown.WITH_CLIPS -> R.string.title_clips_shown_with_clips
    TitleClipsShown.LEFT_OUT -> R.string.title_clips_shown_left_out
    TitleClipsShown.OFF -> R.string.title_clips_shown_off
}

/** A title's line under its name: turned off, or its opening, moment and cutouts each on a line of their own. */
@Composable
private fun TitleClipLineText(line: TitleClipLine, overview: TitleClipsOverview) {
    Column {
        when {
            line.off -> Text(stringResource(R.string.title_clips_off_line))
            else -> {
                if (line.making) Text(stringResource(R.string.title_clips_making_line), color = dev.nitrate.tv.ui.theme.accentText())
                line.opening?.let { Text(stringResource(R.string.title_clips_opening, statusWords(it, opening = true, megabytes = null))) }
                Text(stringResource(R.string.title_clips_moment, statusWords(line.moment, opening = false, megabytes = null)))
                if (overview.cutoutsOn) Text(stringResource(R.string.title_clips_cutouts, line.cutouts))
            }
        }
    }
}

/** A clip's status in words; [megabytes] given, a ready one says its size. */
@Composable
internal fun statusWords(status: OpeningStatus, opening: Boolean, megabytes: String?): String = when (status) {
    OpeningStatus.READY -> if (megabytes != null) stringResource(R.string.openings_status_ready, megabytes) else stringResource(R.string.title_clips_ready)
    OpeningStatus.WAITING -> stringResource(R.string.openings_status_waiting)
    OpeningStatus.NONE -> if (opening) stringResource(R.string.openings_status_none) else stringResource(R.string.title_clips_moment_none)
    OpeningStatus.FAILED -> stringResource(R.string.openings_status_failed)
    OpeningStatus.KEPT_OUT -> stringResource(R.string.openings_status_kept_out)
    OpeningStatus.REFUSED -> stringResource(R.string.openings_status_refused)
    OpeningStatus.OFF -> stringResource(R.string.title_clips_kind_off)
}

/**
 * Everything made for one title ([itemId]: a show, film, season or episode): its opening, moment and
 * cutouts, with the filter's reason when one was left out; for an administrator, Make now, the
 * per-title switch, Restore, a show's later moments, each cutout, and removing one clip or one
 * cutout (each asked first). [onChanged] after an action, so a list behind it asks again.
 */
@Composable
internal fun TitleClipPanel(container: AppContainer, itemId: String, onDismiss: () -> Unit, onChanged: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var asked by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<Result<TitleClipDetail?>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var removingClip by remember { mutableStateOf<String?>(null) }
    var removingCutout by remember { mutableStateOf<TitleCutoutItem?>(null) }
    LaunchedEffect(itemId, asked) { detail = runCatching { container.server.titleClip(itemId) } }
    val first = remember { FocusRequester() }
    fun act(action: suspend () -> Unit) {
        scope.launch {
            failed = runCatching { action() }.isFailure
            asked++
            onChanged()
        }
    }
    dev.nitrate.tv.ui.lists.TvPanel(onDismiss, width = 620) {
        val d = detail?.getOrNull()
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Without the actions (not an admin, or still asking), the name holds focus, so it's never nowhere.
            item(key = "name") {
                Text(
                    d?.name ?: stringResource(R.string.title_clips_title), style = MaterialTheme.typography.headlineSmall,
                    modifier = if (d?.admin == true) Modifier else Modifier.focusRequester(first).focusable(),
                )
            }
            when {
                detail == null -> item { Text(stringResource(R.string.title_clips_asking)) }
                detail!!.isFailure -> item { Text(stringResource(R.string.title_clips_unreachable)) }
                d == null -> item { Text(stringResource(R.string.title_clips_no_companion)) }
                else -> {
                    if (failed) item { Text(stringResource(R.string.title_clips_failed), color = MaterialTheme.colorScheme.error) }
                    if (d.admin) {
                        item(key = "make") {
                            ListItem(
                                selected = false, enabled = !d.off && !d.making,
                                onClick = { act { container.server.makeTitleClipsNow(d.id); container.themeVideos.forget(d.id) } },
                                headlineContent = { Text(stringResource(if (d.making) R.string.title_clips_making_now else R.string.title_clips_make_now)) },
                                supportingContent = { Text(stringResource(R.string.title_clips_make_now_detail)) },
                                modifier = Modifier.focusRequester(first),
                            )
                        }
                        item(key = "switch") {
                            ListItem(
                                selected = false,
                                onClick = { act { container.server.setTitleClipsOff(d.id, !d.off) } },
                                headlineContent = { Text(stringResource(R.string.title_clips_switch)) },
                                supportingContent = { Text(stringResource(R.string.title_clips_switch_detail)) },
                                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = !d.off, onCheckedChange = null) },
                            )
                        }
                        if (d.anyRefused) item(key = "restore") {
                            ListItem(
                                selected = false,
                                onClick = { act { container.server.restoreTitleClips(d.id) } },
                                headlineContent = { Text(stringResource(R.string.title_clips_restore)) },
                                supportingContent = { Text(stringResource(R.string.title_clips_restore_detail)) },
                            )
                        }
                    } else {
                        item { Text(stringResource(R.string.title_clips_admin_only), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    if (d.off) {
                        item { Text(stringResource(R.string.title_clips_off_line), Modifier.padding(top = 12.dp)) }
                    } else {
                        val remove = { part: TitleClipPart -> part.id?.takeIf { d.admin && part.status == OpeningStatus.READY }?.let { id -> { removingClip = id } } }
                        d.opening?.let { o -> item(key = "opening") { ClipPart(stringResource(R.string.title_clips_heading_opening), o, opening = true, onRemove = remove(o)) } }
                        item(key = "moment") { ClipPart(stringResource(R.string.title_clips_heading_moment), d.moment, opening = false, onRemove = remove(d.moment)) }
                        if (d.admin && !d.film) {
                            item(key = "later") {
                                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(stringResource(R.string.title_clips_heading_later), style = MaterialTheme.typography.titleMedium)
                                    Text(stringResource(R.string.title_clips_later_detail), style = MaterialTheme.typography.bodySmall)
                                    if (d.later.isEmpty()) Text(stringResource(R.string.title_clips_later_none))
                                }
                            }
                            items(d.later.size, key = { "later-$it" }) { i ->
                                val part = d.later[i]
                                ClipPart(part.from.orEmpty(), part, opening = false, onRemove = remove(part), small = true)
                            }
                        }
                        item(key = "cutouts") {
                            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(stringResource(R.string.title_clips_heading_cutouts), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.title_clips_cutouts_counts, d.cutouts.backdrops, d.cutouts.frames))
                                d.cutouts.said?.let { Text(stringResource(R.string.title_clips_cutouts_last, it), style = MaterialTheme.typography.bodySmall) }
                                d.cutouts.problem?.let { Text(stringResource(R.string.title_clips_cutouts_problem, it), style = MaterialTheme.typography.bodySmall) }
                                if (d.cutouts.items.isNotEmpty()) Text(stringResource(R.string.title_clips_cutouts_choose), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (d.cutouts.items.isNotEmpty()) item(key = "cutout-pictures") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp)) {
                                items(d.cutouts.items, key = { it.id }) { c ->
                                    val said = cutoutWords(c)
                                    androidx.tv.material3.Card(onClick = { removingCutout = c }, modifier = Modifier.size(96.dp).semantics { contentDescription = said }) {
                                        AsyncImage(c.url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Focus lands on Make now once the title is in; else on the panel's first line.
        LaunchedEffect(d?.admin) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { first.requestFocus() }
        }
    }
    removingClip?.let { id ->
        val keep = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ removingClip = null }) {
            Text(stringResource(R.string.title_clips_remove_clip_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.title_clips_remove_clip_detail))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { removingClip = null }, modifier = Modifier.focusRequester(keep)) { Text(stringResource(R.string.cancel)) }
                Button(onClick = {
                    removingClip = null
                    act { container.server.removeTitleClip(itemId, id); container.themeVideos.forget(itemId) }
                }) { Text(stringResource(R.string.title_clips_remove)) }
            }
            LaunchedEffect(Unit) { runCatching { keep.requestFocus() } }
        }
    }
    removingCutout?.let { c ->
        val keep = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ removingCutout = null }) {
            Text(stringResource(R.string.title_clips_remove_cutout_title), style = MaterialTheme.typography.headlineSmall)
            AsyncImage(c.url, cutoutWords(c), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp))
            Text(stringResource(R.string.title_clips_remove_cutout_detail))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { removingCutout = null }, modifier = Modifier.focusRequester(keep)) { Text(stringResource(R.string.cancel)) }
                Button(onClick = {
                    removingCutout = null
                    act { container.server.removeTitleCutout(itemId, c.id) }
                }) { Text(stringResource(R.string.title_clips_remove)) }
            }
            LaunchedEffect(Unit) { runCatching { keep.requestFocus() } }
        }
    }
}

/** What a cutout's picture is, for those who hear the screen. */
@Composable
private fun cutoutWords(c: TitleCutoutItem): String = when {
    c.backdrop -> stringResource(R.string.title_clips_cutout_backdrop)
    c.from != null -> stringResource(R.string.title_clips_cutout_frame_from, c.from!!)
    else -> stringResource(R.string.title_clips_cutout_frame)
}

@Composable
private fun ClipPart(heading: String, part: TitleClipPart, opening: Boolean, onRemove: (() -> Unit)? = null, small: Boolean = false) {
    Column(Modifier.padding(top = if (small) 6.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(heading, style = if (small) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
        Text(statusWords(part.status, opening, part.megabytes.takeIf { part.status == OpeningStatus.READY }))
        if (part.status == OpeningStatus.READY) {
            val at = Moments.clock(part.startMs)
            Text(part.from?.let { stringResource(R.string.title_clips_from, it, at) } ?: stringResource(R.string.title_clips_at, at), style = MaterialTheme.typography.bodySmall)
            if (part.calm) Text(stringResource(R.string.title_clips_calm), style = MaterialTheme.typography.bodySmall)
        }
        part.why?.let { Text(stringResource(R.string.title_clips_why, it), style = MaterialTheme.typography.bodySmall) }
        if (part.refused > 0) Text(stringResource(R.string.title_clips_refused, part.refused), style = MaterialTheme.typography.bodySmall)
        onRemove?.let {
            ListItem(selected = false, onClick = it, headlineContent = { Text(stringResource(R.string.title_clips_remove_clip)) })
        }
    }
}
