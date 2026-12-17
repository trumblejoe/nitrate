package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.TextButton
import coil3.compose.AsyncImage
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.nitrate.android.AppContainer
import dev.nitrate.core.companion.Moments
import dev.nitrate.core.themes.OpeningStatus
import dev.nitrate.core.themes.TitleClipDetail
import dev.nitrate.core.themes.TitleClipLine
import dev.nitrate.core.themes.TitleClipPart
import dev.nitrate.core.themes.TitleClipsOverview
import dev.nitrate.core.themes.TitleCutoutItem
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.openings_status_failed
import dev.nitrate.mobile.ui.res.openings_status_kept_out
import dev.nitrate.mobile.ui.res.openings_status_none
import dev.nitrate.mobile.ui.res.openings_status_ready
import dev.nitrate.mobile.ui.res.openings_status_refused
import dev.nitrate.mobile.ui.res.openings_status_waiting
import dev.nitrate.mobile.ui.res.title_clips_admin_only
import dev.nitrate.mobile.ui.res.title_clips_all_off
import dev.nitrate.mobile.ui.res.title_clips_asking
import dev.nitrate.mobile.ui.res.title_clips_at
import dev.nitrate.mobile.ui.res.title_clips_calm
import dev.nitrate.mobile.ui.res.title_clips_cutouts
import dev.nitrate.mobile.ui.res.title_clips_cutouts_counts
import dev.nitrate.mobile.ui.res.title_clips_cutouts_last
import dev.nitrate.mobile.ui.res.title_clips_cutouts_problem
import dev.nitrate.mobile.ui.res.title_clips_failed
import dev.nitrate.mobile.ui.res.title_clips_from
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.title_clips_cutout_backdrop
import dev.nitrate.mobile.ui.res.title_clips_cutout_frame
import dev.nitrate.mobile.ui.res.title_clips_cutout_frame_from
import dev.nitrate.mobile.ui.res.title_clips_cutouts_choose
import dev.nitrate.mobile.ui.res.title_clips_heading_cutouts
import dev.nitrate.mobile.ui.res.title_clips_heading_later
import dev.nitrate.mobile.ui.res.title_clips_later_detail
import dev.nitrate.mobile.ui.res.title_clips_later_none
import dev.nitrate.mobile.ui.res.title_clips_remove
import dev.nitrate.mobile.ui.res.title_clips_remove_clip
import dev.nitrate.mobile.ui.res.title_clips_remove_clip_detail
import dev.nitrate.mobile.ui.res.title_clips_remove_clip_title
import dev.nitrate.mobile.ui.res.title_clips_remove_cutout_detail
import dev.nitrate.mobile.ui.res.title_clips_remove_cutout_title
import dev.nitrate.mobile.ui.res.title_clips_heading_moment
import dev.nitrate.mobile.ui.res.title_clips_heading_opening
import dev.nitrate.mobile.ui.res.title_clips_kind_off
import dev.nitrate.mobile.ui.res.title_clips_make_now
import dev.nitrate.mobile.ui.res.title_clips_make_now_detail
import dev.nitrate.mobile.ui.res.title_clips_making_line
import dev.nitrate.mobile.ui.res.title_clips_making_now
import dev.nitrate.mobile.ui.res.title_clips_moment
import dev.nitrate.mobile.ui.res.title_clips_moment_none
import dev.nitrate.mobile.ui.res.title_clips_no_companion
import dev.nitrate.mobile.ui.res.title_clips_none_listed
import dev.nitrate.mobile.ui.res.title_clips_off_line
import dev.nitrate.mobile.ui.res.title_clips_opening
import dev.nitrate.mobile.ui.res.title_clips_ready
import dev.nitrate.mobile.ui.res.title_clips_refused
import dev.nitrate.mobile.ui.res.title_clips_restore
import dev.nitrate.mobile.ui.res.title_clips_restore_detail
import dev.nitrate.mobile.ui.res.title_clips_shown_all
import dev.nitrate.mobile.ui.res.title_clips_shown_left_out
import dev.nitrate.mobile.ui.res.title_clips_shown_off
import dev.nitrate.mobile.ui.res.title_clips_shown_with_clips
import dev.nitrate.mobile.ui.res.title_clips_summary
import dev.nitrate.mobile.ui.res.title_clips_switch
import dev.nitrate.mobile.ui.res.title_clips_switch_detail
import dev.nitrate.mobile.ui.res.title_clips_title
import dev.nitrate.mobile.ui.res.title_clips_unreachable
import dev.nitrate.mobile.ui.res.title_clips_why
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Which titles the overview lists. */
internal enum class TitleClipsShown { ALL, WITH_CLIPS, LEFT_OUT, OFF }

/** Whether [line] is listed under this choice. */
internal fun TitleClipsShown.lists(line: TitleClipLine): Boolean = when (this) {
    TitleClipsShown.ALL -> true
    TitleClipsShown.WITH_CLIPS -> line.opening == OpeningStatus.READY || line.moment == OpeningStatus.READY
    TitleClipsShown.LEFT_OUT -> line.opening == OpeningStatus.KEPT_OUT || line.moment == OpeningStatus.KEPT_OUT
    TitleClipsShown.OFF -> line.off
}

/**
 * Clips and cutouts' "Titles on the server": how many titles have a clip and the server's hours, and
 * (tapped) every show and film with its opening, moment and cutouts, filtered by kind; tapping one
 * opens [TitleClipSheet]. Asked of the server while this is on screen, and again after a change.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TitleClipsOverview() {
    val container = LocalAppContainer.current ?: return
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
        r == null -> stringResource(Res.string.title_clips_asking)
        r.isFailure -> stringResource(Res.string.title_clips_unreachable)
        overview == null -> stringResource(Res.string.title_clips_no_companion)
        !anyOn -> stringResource(Res.string.title_clips_all_off)
        else -> stringResource(Res.string.title_clips_summary, overview.withClips, overview.titles.size, overview.startHour, overview.endHour)
    }
    val titles = overview?.takeIf { anyOn }?.titles.orEmpty()
    ListItem(
        modifier = if (titles.isNotEmpty()) Modifier.clickable { open = true } else Modifier,
        headlineContent = { Text(stringResource(Res.string.title_clips_title)) },
        supportingContent = { Text(summary) },
    )
    if (open) {
        NitrateSheet(onDismissRequest = { open = false }) {
            Text(stringResource(Res.string.title_clips_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
            Text(summary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TitleClipsShown.entries.forEach { s ->
                    FilterChip(selected = shown == s, onClick = { shown = s }, label = { Text(stringResource(shownName(s))) })
                }
            }
            val listed = titles.filter { shown.lists(it) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                if (listed.isEmpty()) item { Text(stringResource(Res.string.title_clips_none_listed), modifier = Modifier.padding(16.dp)) }
                items(listed, key = { it.id }) { line ->
                    ListItem(
                        modifier = Modifier.clickable { chosen = line.id },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(line.name) },
                        supportingContent = { TitleClipLineText(line, overview!!) },
                    )
                }
            }
        }
    }
    chosen?.let { id -> TitleClipSheet(container, id, onDismiss = { chosen = null }, onChanged = { asked++ }) }
}

private fun shownName(s: TitleClipsShown) = when (s) {
    TitleClipsShown.ALL -> Res.string.title_clips_shown_all
    TitleClipsShown.WITH_CLIPS -> Res.string.title_clips_shown_with_clips
    TitleClipsShown.LEFT_OUT -> Res.string.title_clips_shown_left_out
    TitleClipsShown.OFF -> Res.string.title_clips_shown_off
}

/** A title's line under its name: turned off, or its opening, moment and cutouts each on a line of their own. */
@Composable
private fun TitleClipLineText(line: TitleClipLine, overview: TitleClipsOverview) {
    Column {
        if (line.off) {
            Text(stringResource(Res.string.title_clips_off_line))
        } else {
            if (line.making) Text(stringResource(Res.string.title_clips_making_line), color = MaterialTheme.colorScheme.primary)
            line.opening?.let { Text(stringResource(Res.string.title_clips_opening, statusWords(it, opening = true, megabytes = null))) }
            Text(stringResource(Res.string.title_clips_moment, statusWords(line.moment, opening = false, megabytes = null)))
            if (overview.cutoutsOn) Text(stringResource(Res.string.title_clips_cutouts, line.cutouts))
        }
    }
}

/** A clip's status in words; [megabytes] given, a ready one says its size. */
@Composable
internal fun statusWords(status: OpeningStatus, opening: Boolean, megabytes: String?): String = when (status) {
    OpeningStatus.READY -> if (megabytes != null) stringResource(Res.string.openings_status_ready, megabytes) else stringResource(Res.string.title_clips_ready)
    OpeningStatus.WAITING -> stringResource(Res.string.openings_status_waiting)
    OpeningStatus.NONE -> if (opening) stringResource(Res.string.openings_status_none) else stringResource(Res.string.title_clips_moment_none)
    OpeningStatus.FAILED -> stringResource(Res.string.openings_status_failed)
    OpeningStatus.KEPT_OUT -> stringResource(Res.string.openings_status_kept_out)
    OpeningStatus.REFUSED -> stringResource(Res.string.openings_status_refused)
    OpeningStatus.OFF -> stringResource(Res.string.title_clips_kind_off)
}

/**
 * Everything made for one title ([itemId]: a show, film, season or episode): its opening, moment and
 * cutouts, with the filter's reason when one was left out; for an administrator, Make now, the
 * per-title switch, Restore, a show's later moments, each cutout, and removing one clip or one
 * cutout (each asked first). [onChanged] after an action, so a list behind it asks again.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TitleClipSheet(container: AppContainer, itemId: String, onDismiss: () -> Unit, onChanged: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var asked by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<Result<TitleClipDetail?>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var removingClip by remember { mutableStateOf<String?>(null) }
    var removingCutout by remember { mutableStateOf<TitleCutoutItem?>(null) }
    LaunchedEffect(itemId, asked) { detail = runCatching { container.server.titleClip(itemId) } }
    fun act(action: suspend () -> Unit) {
        scope.launch {
            failed = runCatching { action() }.isFailure
            asked++
            onChanged()
        }
    }
    val clear = ListItemDefaults.colors(containerColor = Color.Transparent)
    NitrateSheet(onDismissRequest = onDismiss) {
        val d = detail?.getOrNull()
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(bottom = 16.dp)) {
            item { Text(d?.name ?: stringResource(Res.string.title_clips_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp)) }
            when {
                detail == null -> item { Text(stringResource(Res.string.title_clips_asking), modifier = Modifier.padding(16.dp)) }
                detail!!.isFailure -> item { Text(stringResource(Res.string.title_clips_unreachable), modifier = Modifier.padding(16.dp)) }
                d == null -> item { Text(stringResource(Res.string.title_clips_no_companion), modifier = Modifier.padding(16.dp)) }
                else -> {
                    if (failed) item { Text(stringResource(Res.string.title_clips_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    if (d.admin) {
                        item(key = "make") {
                            ListItem(
                                modifier = Modifier.clickable(enabled = !d.off && !d.making) { act { container.server.makeTitleClipsNow(d.id); container.themeVideos.forget(d.id) } },
                                colors = clear,
                                headlineContent = { Text(stringResource(if (d.making) Res.string.title_clips_making_now else Res.string.title_clips_make_now)) },
                                supportingContent = { Text(stringResource(Res.string.title_clips_make_now_detail)) },
                            )
                        }
                        item(key = "switch") {
                            ListItem(
                                modifier = Modifier.toggleable(value = !d.off, role = Role.Switch) { on -> act { container.server.setTitleClipsOff(d.id, !on) } },
                                colors = clear,
                                headlineContent = { Text(stringResource(Res.string.title_clips_switch)) },
                                supportingContent = { Text(stringResource(Res.string.title_clips_switch_detail)) },
                                trailingContent = { Switch(checked = !d.off, onCheckedChange = null) },
                            )
                        }
                        if (d.anyRefused) item(key = "restore") {
                            ListItem(
                                modifier = Modifier.clickable { act { container.server.restoreTitleClips(d.id) } },
                                colors = clear,
                                headlineContent = { Text(stringResource(Res.string.title_clips_restore)) },
                                supportingContent = { Text(stringResource(Res.string.title_clips_restore_detail)) },
                            )
                        }
                    } else {
                        item { Text(stringResource(Res.string.title_clips_admin_only), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    }
                    if (d.off) {
                        item { Text(stringResource(Res.string.title_clips_off_line), modifier = Modifier.padding(16.dp)) }
                    } else {
                        val remove = { part: TitleClipPart -> part.id?.takeIf { d.admin && part.status == OpeningStatus.READY }?.let { id -> { removingClip = id } } }
                        d.opening?.let { o -> item(key = "opening") { ClipPart(stringResource(Res.string.title_clips_heading_opening), o, opening = true, onRemove = remove(o)) } }
                        item(key = "moment") { ClipPart(stringResource(Res.string.title_clips_heading_moment), d.moment, opening = false, onRemove = remove(d.moment)) }
                        if (d.admin && !d.film) {
                            item(key = "later") {
                                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(stringResource(Res.string.title_clips_heading_later), style = MaterialTheme.typography.titleMedium)
                                    Text(stringResource(Res.string.title_clips_later_detail), style = MaterialTheme.typography.bodySmall)
                                    if (d.later.isEmpty()) Text(stringResource(Res.string.title_clips_later_none))
                                }
                            }
                            items(d.later.size, key = { "later-$it" }) { i ->
                                val part = d.later[i]
                                ClipPart(part.from.orEmpty(), part, opening = false, onRemove = remove(part), small = true)
                            }
                        }
                        item(key = "cutouts") {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(stringResource(Res.string.title_clips_heading_cutouts), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(Res.string.title_clips_cutouts_counts, d.cutouts.backdrops, d.cutouts.frames))
                                d.cutouts.said?.let { Text(stringResource(Res.string.title_clips_cutouts_last, it), style = MaterialTheme.typography.bodySmall) }
                                d.cutouts.problem?.let { Text(stringResource(Res.string.title_clips_cutouts_problem, it), style = MaterialTheme.typography.bodySmall) }
                                if (d.cutouts.items.isNotEmpty()) Text(stringResource(Res.string.title_clips_cutouts_choose), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (d.cutouts.items.isNotEmpty()) item(key = "cutout-pictures") {
                            LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(d.cutouts.items, key = { it.id }) { c ->
                                    val said = cutoutWords(c)
                                    AsyncImage(
                                        c.url, null, contentScale = ContentScale.Fit,
                                        modifier = Modifier.size(88.dp).clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                            .clickable { removingCutout = c }
                                            .semantics { contentDescription = said },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    removingClip?.let { id ->
        NitrateDialog(
            onDismissRequest = { removingClip = null },
            title = { Text(stringResource(Res.string.title_clips_remove_clip_title)) },
            text = { Text(stringResource(Res.string.title_clips_remove_clip_detail)) },
            confirmButton = {
                TextButton(onClick = {
                    removingClip = null
                    act { container.server.removeTitleClip(itemId, id); container.themeVideos.forget(itemId) }
                }) { Text(stringResource(Res.string.title_clips_remove)) }
            },
            dismissButton = { TextButton(onClick = { removingClip = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    removingCutout?.let { c ->
        NitrateDialog(
            onDismissRequest = { removingCutout = null },
            title = { Text(stringResource(Res.string.title_clips_remove_cutout_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AsyncImage(c.url, cutoutWords(c), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp))
                    Text(stringResource(Res.string.title_clips_remove_cutout_detail))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    removingCutout = null
                    act { container.server.removeTitleCutout(itemId, c.id) }
                }) { Text(stringResource(Res.string.title_clips_remove)) }
            },
            dismissButton = { TextButton(onClick = { removingCutout = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

/** What a cutout's picture is, for those who hear the screen. */
@Composable
private fun cutoutWords(c: TitleCutoutItem): String = when {
    c.backdrop -> stringResource(Res.string.title_clips_cutout_backdrop)
    c.from != null -> stringResource(Res.string.title_clips_cutout_frame_from, c.from!!)
    else -> stringResource(Res.string.title_clips_cutout_frame)
}

@Composable
private fun ClipPart(heading: String, part: TitleClipPart, opening: Boolean, onRemove: (() -> Unit)? = null, small: Boolean = false) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = if (small) 4.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(heading, style = if (small) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
        Text(statusWords(part.status, opening, part.megabytes.takeIf { part.status == OpeningStatus.READY }))
        if (part.status == OpeningStatus.READY) {
            val at = Moments.clock(part.startMs)
            Text(part.from?.let { stringResource(Res.string.title_clips_from, it, at) } ?: stringResource(Res.string.title_clips_at, at), style = MaterialTheme.typography.bodySmall)
            if (part.calm) Text(stringResource(Res.string.title_clips_calm), style = MaterialTheme.typography.bodySmall)
        }
        part.why?.let { Text(stringResource(Res.string.title_clips_why, it), style = MaterialTheme.typography.bodySmall) }
        if (part.refused > 0) Text(stringResource(Res.string.title_clips_refused, part.refused), style = MaterialTheme.typography.bodySmall)
        onRemove?.let { TextButton(onClick = it) { Text(stringResource(Res.string.title_clips_remove_clip)) } }
    }
}
