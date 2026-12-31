package dev.raven.tv.ui.player

import dev.raven.android.words.said
import dev.raven.android.words.text
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.res.stringResource
import dev.raven.core.playback.withSoundMode
import dev.raven.core.playback.soundMode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.core.playback.SoundMode
import dev.raven.tv.R
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch

/** One tab of the More panel: [key] is remembered between openings, [label] is shown. */
internal class MoreTab(val key: String, val label: String, val content: @Composable () -> Unit)

/**
 * "More": a panel across the bottom of the player, the video still showing above. Tabs along the
 * top (◀▶ moves between them, a tab shows as soon as it's focused), one tab's content below (▼ goes
 * into it, ▲ back to the tabs). Opens on [initial] (the tab used last, never the episodes or collection), else the first.
 */
@Composable
internal fun MoreSheet(tabs: List<MoreTab>, initial: String?, onTab: (String) -> Unit, modifier: Modifier = Modifier) {
    if (tabs.isEmpty()) return
    var current by remember { mutableStateOf(tabs.firstOrNull { it.key == initial }?.key ?: tabs.first().key) }
    val tabFocus = remember { mutableMapOf<String, FocusRequester>() }
    fun focusOf(key: String) = tabFocus.getOrPut(key) { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusOf(current).requestFocus() } }
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, androidx.tv.material3.MaterialTheme.colorScheme.background.copy(alpha = 0.95f), androidx.tv.material3.MaterialTheme.colorScheme.background.copy(alpha = 0.98f))))
            .padding(start = 48.dp, end = 48.dp, top = 40.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            Modifier.focusRestorer(focusOf(current)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            tabs.forEach { tab ->
                TabChip(tab.label, selected = tab.key == current, modifier = Modifier.focusRequester(focusOf(tab.key))) {
                    current = tab.key
                    onTab(tab.key)
                }
            }
            Box(Modifier.weight(1f))
            Text(stringResource(R.string.more_sheet_hint), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.5f))
        }
        // ▲ from the content's top line lands on the tab row, which puts focus on the tab showing.
        Box(Modifier.fillMaxWidth().height(MORE_CONTENT_HEIGHT)) {
            tabs.first { it.key == current }.content()
        }
    }
}

private val MORE_CONTENT_HEIGHT = 228.dp

/** A tab: white when it's the one showing, a bright outline when focused. */
@Composable
private fun TabChip(label: String, selected: Boolean, modifier: Modifier, onFocus: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    androidx.tv.material3.Surface(
        onClick = onFocus,
        modifier = modifier.onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() },
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(dev.raven.tv.ui.theme.pillShape()),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = if (selected) androidx.tv.material3.MaterialTheme.colorScheme.inverseSurface else Color.White.copy(alpha = 0.10f),
            contentColor = if (selected) androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface else Color.White.copy(alpha = 0.8f),
            focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseSurface,
            focusedContentColor = androidx.tv.material3.MaterialTheme.colorScheme.inverseOnSurface,
        ),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, MaterialTheme.colorScheme.primary), inset = (-4).dp),
        ),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    }
}

/**
 * A row of cards that opens on item [start]. With [wrap], ▶ on the last goes round to the first
 * and ◀ on the first to the last (the season's episodes).
 */
@Composable
internal fun CardRow(count: Int, start: Int, wrap: Boolean = false, item: @Composable (index: Int, modifier: Modifier) -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = start.coerceIn(0, (count - 1).coerceAtLeast(0)))
    val requesters = remember(count) { List(count) { FocusRequester() } }
    val scope = rememberCoroutineScope()
    var focusedIndex by remember { mutableStateOf(start) }
    fun goTo(index: Int) {
        scope.launch {
            list.scrollToItem(index)
            awaitFrame()
            runCatching { requesters[index].requestFocus() }
        }
    }
    LazyRow(
        state = list,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp),
        modifier = Modifier
            .focusRestorer(requesters.getOrElse(start) { FocusRequester.Default })
            .onPreviewKeyEvent { e ->
                if (!wrap || count < 2 || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    e.key == Key.DirectionRight && focusedIndex == count - 1 -> { goTo(0); true }
                    e.key == Key.DirectionLeft && focusedIndex == 0 -> { goTo(count - 1); true }
                    else -> false
                }
            },
    ) {
        items(count) { i ->
            item(i, Modifier.focusRequester(requesters[i]).onFocusChanged { if (it.isFocused) focusedIndex = i })
        }
    }
}

/**
 * What the Settings tab shows and changes, for this playback. Each default comes from the device's
 * own settings (Settings → Picture & Sound) and is marked as such; a change here is for this
 * playback only unless "Make default" saves it there.
 */
internal class PlayerChoices(
    /** The quality line; null: nothing to choose (music, a test play). */
    val quality: QualityChoice? = null,
    val speed: Float,
    val onSpeed: (Float) -> Unit,
    val sound: SoundMode,
    val defaultSound: SoundMode,
    val onSound: (SoundMode) -> Unit,
    val onSoundAsDefault: () -> Unit,
    val sleepAt: Long?,
    val sleepAtEnd: Boolean,
    val onSleep: (Long?, Boolean) -> Unit,
    val subtitleOffsetMs: Long,
    val onSubtitleOffset: (Long) -> Unit,
    val audioDelayMs: Int,
    val defaultAudioDelayMs: Int,
    val onAudioDelay: (Int) -> Unit,
    val onAudioDelayAsDefault: () -> Unit,
    /** Matching the TV's refresh rate for this playback (null: not on this device). */
    val frameRate: dev.raven.core.playback.FrameRateMatch? = null,
    val defaultFrameRate: dev.raven.core.playback.FrameRateMatch? = null,
    val onFrameRate: (dev.raven.core.playback.FrameRateMatch) -> Unit = {},
    val onFrameRateAsDefault: () -> Unit = {},
    /** What the video's frame rate looks like at the TV's rate now, e.g. "23.976 fps at 59.94 Hz: slight judder". */
    val refreshNote: String? = null,
    /** Pages of their own (Speakers, Second subtitles, Find subtitles, Watch party): label → content. */
    val pages: List<Pair<String, @Composable (onBack: () -> Unit) -> Unit>> = emptyList(),
)

/** More's Quality: what plays now ([now]), what's [offered] beside Automatic, and which is [chosen] (null: Automatic). */
internal class QualityChoice(
    val now: dev.raven.core.words.Words,
    val offered: List<dev.raven.core.downloads.DownloadQuality>,
    val chosen: dev.raven.core.downloads.DownloadQuality?,
    val onChoose: (dev.raven.core.downloads.DownloadQuality?) -> Unit,
)

internal val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
internal val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90)

/** The Settings tab: one line per setting, its default marked; bigger things open a page of their own. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerChoicesTab(choices: PlayerChoices, tools: List<PlayerAction> = emptyList()) {
    var page by remember { mutableStateOf<String?>(null) }
    // The page last opened, so closing it puts focus back on its chip.
    var opened by remember { mutableStateOf<String?>(null) }
    val chipFocus = remember { mutableMapOf<String, FocusRequester>() }
    fun chip(label: String) = chipFocus.getOrPut(label) { FocusRequester() }
    BackHandler(enabled = page != null) { page = null }
    val open = choices.pages.firstOrNull { it.first == page }
    if (open != null) {
        // Into the page as it opens (the chip that had focus is gone with the list); Back (as a key)
        // goes back one step to the list, not out of More.
        val pageFocus = remember { FocusRequester() }
        var inside by remember { mutableStateOf(false) }
        LaunchedEffect(open.first) {
            repeat(30) {
                kotlinx.coroutines.android.awaitFrame()
                if (inside) return@LaunchedEffect
                runCatching { pageFocus.requestFocus() }
                kotlinx.coroutines.delay(30)
            }
        }
        Column(
            Modifier.focusRequester(pageFocus).onFocusChanged { inside = it.hasFocus }.focusGroup()
                .onKeyEvent { e ->
                    if (e.key != Key.Back && e.key != Key.Escape) return@onKeyEvent false
                    if (e.type == KeyEventType.KeyUp) page = null
                    true
                }
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            open.second { page = null }
        }
        return
    }
    // Back from a page: focus to the chip that opened it.
    LaunchedEffect(opened, page) {
        val label = opened?.takeIf { page == null } ?: return@LaunchedEffect
        repeat(20) {
            kotlinx.coroutines.android.awaitFrame()
            if (runCatching { chip(label).requestFocus() }.getOrDefault(false)) { opened = null; return@LaunchedEffect }
            kotlinx.coroutines.delay(30)
        }
    }
    val scroll = rememberScrollState()
    val first = remember { FocusRequester() }
    Column(
        // ▼ from the tabs lands on Info, the first tool (without tools, on the speed that's on), not whichever chip is nearest.
        // (Not while coming back from a page: focus goes to that page's chip.)
        Modifier.then(if (opened == null) Modifier.focusRestorer(first) else Modifier).verticalScroll(scroll).padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (tools.isNotEmpty()) Line(stringResource(R.string.more_sheet_tools)) {
            tools.forEachIndexed { i, t -> DefaultChip(t.label, selected = false, isDefault = false, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { t.onClick() } }
        }
        Line(stringResource(R.string.more_sheet_speed), if (choices.speed == 1f) stringResource(R.string.more_sheet_speed_normal) else "${choices.speed}×") {
            SPEEDS.forEach { s ->
                DefaultChip(if (s == 1f) stringResource(R.string.more_sheet_speed_normal) else "$s×", selected = choices.speed == s, isDefault = s == 1f,
                    modifier = if (tools.isEmpty() && (s == choices.speed || (s == 1f && choices.speed !in SPEEDS))) Modifier.focusRequester(first) else Modifier) { choices.onSpeed(s) }
            }
        }
        choices.quality?.let { q ->
            Line(stringResource(R.string.more_sheet_quality), q.now.text()) {
                DefaultChip(stringResource(R.string.more_sheet_quality_automatic), selected = q.chosen == null, isDefault = true) { q.onChoose(null) }
                q.offered.forEach { o -> DefaultChip(dev.raven.core.playback.PlayerQuality.label(o).text(), selected = q.chosen == o, isDefault = false) { q.onChoose(o) } }
            }
        }
        Line(stringResource(R.string.more_sheet_sound), choices.sound.label.text()) {
            SoundMode.entries.forEach { m ->
                DefaultChip(m.label.text(), selected = choices.sound == m, isDefault = m == choices.defaultSound) { choices.onSound(m) }
            }
            if (choices.sound != choices.defaultSound) MakeDefault(choices.onSoundAsDefault)
        }
        Line(stringResource(R.string.more_sheet_sleep_timer), when { choices.sleepAtEnd -> stringResource(R.string.more_sheet_sleep_end); choices.sleepAt != null -> stringResource(R.string.more_sheet_on); else -> stringResource(R.string.more_sheet_off) }) {
            DefaultChip(stringResource(R.string.more_sheet_off), selected = choices.sleepAt == null && !choices.sleepAtEnd, isDefault = true) { choices.onSleep(null, false) }
            SLEEP_MINUTES.forEach { m -> DefaultChip(stringResource(R.string.more_sheet_sleep_minutes, m), selected = false, isDefault = false) { choices.onSleep(System.currentTimeMillis() + m * 60_000L, false) } }
            DefaultChip(stringResource(R.string.more_sheet_sleep_end), selected = choices.sleepAtEnd, isDefault = false) { choices.onSleep(null, true) }
            choices.sleepAt?.let {
                Text(stringResource(R.string.more_sheet_stops_at, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(it))),
                    style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.CenterVertically))
            }
        }
        Line(stringResource(R.string.more_sheet_subtitle_timing), if (choices.subtitleOffsetMs == 0L) stringResource(R.string.more_sheet_in_sync) else "${if (choices.subtitleOffsetMs > 0) "+" else "−"}${kotlin.math.abs(choices.subtitleOffsetMs) / 1000.0}s") {
            listOf(-1000L, -250L, 250L, 1000L).forEach { d ->
                DefaultChip((if (d > 0) "+" else "−") + "${kotlin.math.abs(d) / 1000.0}s", selected = false, isDefault = false) { choices.onSubtitleOffset(choices.subtitleOffsetMs + d) }
            }
            DefaultChip(if (choices.subtitleOffsetMs == 0L) stringResource(R.string.more_sheet_in_sync) else stringResource(R.string.more_sheet_offset_reset, "${if (choices.subtitleOffsetMs > 0) "+" else "−"}${kotlin.math.abs(choices.subtitleOffsetMs) / 1000.0}s"),
                selected = choices.subtitleOffsetMs == 0L, isDefault = true) { choices.onSubtitleOffset(0) }
        }
        Line(stringResource(R.string.more_sheet_audio_sync), dev.raven.core.playback.AudioSync.label(choices.audioDelayMs).text()) {
            dev.raven.core.playback.AudioSync.STEPS.forEach { d ->
                DefaultChip((if (d > 0) "+" else "−") + "${kotlin.math.abs(d)} ms", selected = false, isDefault = false) { choices.onAudioDelay(choices.audioDelayMs + d) }
            }
            DefaultChip(dev.raven.core.playback.AudioSync.label(choices.defaultAudioDelayMs).text(), selected = choices.audioDelayMs == choices.defaultAudioDelayMs, isDefault = true) {
                choices.onAudioDelay(choices.defaultAudioDelayMs)
            }
            if (choices.audioDelayMs != choices.defaultAudioDelayMs) {
                Text(stringResource(R.string.more_sheet_audio_now, dev.raven.core.playback.AudioSync.label(choices.audioDelayMs).text()), style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.7f), modifier = Modifier.align(Alignment.CenterVertically))
                MakeDefault(choices.onAudioDelayAsDefault)
            }
        }
        val frameRate = choices.frameRate
        if (frameRate != null) {
            // Named as in Settings → Picture & Sound.
            Line(stringResource(R.string.more_sheet_match_frame_rate), frameRate.shortLabel.text()) {
                dev.raven.core.playback.FrameRateMatch.entries.forEach { m ->
                    DefaultChip(m.shortLabel.text(), selected = frameRate == m, isDefault = m == choices.defaultFrameRate) { choices.onFrameRate(m) }
                }
                if (frameRate != choices.defaultFrameRate) MakeDefault(choices.onFrameRateAsDefault)
                choices.refreshNote?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.align(Alignment.CenterVertically))
                }
            }
        }
        if (choices.pages.isNotEmpty()) {
            Line(stringResource(R.string.more_sheet_more)) {
                choices.pages.forEach { (label, _) -> DefaultChip("$label  ›", selected = false, isDefault = false, modifier = Modifier.focusRequester(chip(label))) { opened = label; page = label } }
            }
        }
    }
}

/**
 * A setting's line, read like a Settings row: its name with what's on now under it (as Settings
 * shows a value beside each setting), then its choices.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Line(title: String, value: String? = null, content: @Composable androidx.compose.foundation.layout.FlowRowScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Column(Modifier.width(170.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.85f))
            if (value != null) Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/**
 * A choice. [selected] is what's on now; [isDefault] marks the device's own setting with a small
 * "DEFAULT" tag, so it's clear what this playback started from and what "Make default" would change.
 */
@Composable
private fun DefaultChip(label: String, selected: Boolean, isDefault: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label)
            if (isDefault) {
                Text(
                    stringResource(R.string.more_sheet_default_badge), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    }
}

/** Saves what's on now as the device's default (Settings → Picture & Sound). */
@Composable
private fun MakeDefault(onClick: () -> Unit) {
    dev.raven.tv.ui.theme.OutlinedButton(onClick = onClick, modifier = Modifier.padding(start = 8.dp)) { Text(stringResource(R.string.more_sheet_set_default)) }
}

/**
 * The More panel's tabs for what's playing: its episodes (or the rest of its collection), chapters,
 * cast, extras, then Settings. Tabs with nothing in them are left out.
 */
@Composable
internal fun moreTabs(
    current: dev.raven.core.model.MediaItem?,
    titleStrips: List<TitleStrip>,
    cast: List<dev.raven.core.model.Person>,
    chapterImage: (Int) -> String?,
    personImage: (dev.raven.core.model.Person) -> String?,
    /** The clock, read only in the chapters' row (through the chapter it's in, so it redraws at chapter changes). */
    position: () -> Long,
    onChapter: (Long) -> Unit,
    onPerson: (dev.raven.core.model.Person) -> Unit,
    choices: PlayerChoices,
    /** What opens from here: Info, Write, Send a report (the Settings tab's first line). */
    tools: List<PlayerAction> = emptyList(),
): List<MoreTab> {
    val chapters = current?.chapters.orEmpty()
    val extras = titleStrips.firstOrNull { it.label == EXTRAS }
    val siblings = titleStrips.firstOrNull { it.label != EXTRAS }
    // Settings first and the season's episodes (or the collection's films) last, so opening More
    // never lands on stills or titles further on: spoilers stay a few presses away.
    return listOfNotNull(
        MoreTab("settings", stringResource(R.string.more_sheet_tab_settings)) { PlayerChoicesTab(choices, tools) },
        chapters.takeIf { it.size > 1 }?.let { list ->
            MoreTab("chapters", stringResource(R.string.more_sheet_tab_chapters)) {
                val now by androidx.compose.runtime.remember(list) {
                    androidx.compose.runtime.derivedStateOf { dev.raven.core.playback.Chapters.current(list, position()).coerceAtLeast(0) }
                }
                CardRow(list.size, now) { i, modifier ->
                    ChapterCard(i, list[i], dev.raven.core.playback.Chapters.title(list, i).text(), chapterImage(i), playing = i == now, onClick = { onChapter(list[i].startMs) }, modifier = modifier)
                }
            }
        },
        cast.takeIf { it.isNotEmpty() }?.let { people ->
            MoreTab("cast", stringResource(R.string.more_sheet_tab_cast)) {
                CardRow(people.size, 0) { i, modifier -> CastCard(people[i], personImage(people[i]), onClick = { onPerson(people[i]) }, modifier = modifier) }
            }
        },
        extras?.let { strip ->
            MoreTab("extras", stringResource(R.string.more_sheet_tab_extras)) {
                CardRow(strip.cards.size, 0) { i, modifier -> strip.cards[i].let { c -> TitleCardView(c, onClick = { strip.onClick(c.item) }, modifier = modifier) } }
            }
        },
        siblings?.let { strip ->
            // The season goes round: ▶ on its last episode comes back to the first.
            MoreTab("siblings", if (current?.isEpisode == true) stringResource(R.string.more_sheet_tab_episodes) else stringResource(R.string.more_sheet_tab_collection)) {
                CardRow(strip.cards.size, strip.start, wrap = true) { i, modifier -> strip.cards[i].let { c -> TitleCardView(c, onClick = { strip.onClick(c.item) }, modifier = modifier) } }
            }
        },
    )
}

/**
 * The player's subtitle look for this show: smart styling, the file's native styling, my style only,
 * or smart styling in my colours, remembered for every episode; and, for admins, Save as a track.
 */
@Composable
internal fun SubtitleLookPage(
    look: dev.raven.core.playback.SubtitleLook,
    onLook: (dev.raven.core.playback.SubtitleLook) -> Unit,
    onSave: (suspend () -> Unit)?,
    accent: Long? = null,
    onAccent: ((Long?) -> Unit)? = null,
    fromHousehold: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf<String?>(null) }
    val savingText = stringResource(R.string.subtitle_look_saving)
    val savedText = stringResource(R.string.subtitle_look_saved)
    Text(stringResource(R.string.subtitle_look_title), style = MaterialTheme.typography.titleSmall)
    listOf(
        Triple(dev.raven.core.playback.SubtitleLook.SMART, R.string.subtitle_look_smart, R.string.subtitle_look_smart_detail),
        Triple(dev.raven.core.playback.SubtitleLook.FILE, R.string.subtitle_look_file, R.string.subtitle_look_file_detail),
        Triple(dev.raven.core.playback.SubtitleLook.MINE, R.string.subtitle_look_mine, R.string.subtitle_look_mine_detail),
        Triple(dev.raven.core.playback.SubtitleLook.SMART_MINE, R.string.subtitle_look_smart_mine, R.string.subtitle_look_smart_mine_detail),
    ).forEach { (value, title, detail) ->
        androidx.tv.material3.ListItem(
            selected = look == value,
            onClick = { onLook(value) },
            headlineContent = { Text(stringResource(title)) },
            supportingContent = { Text(stringResource(detail)) },
            trailingContent = if (look == value) ({ Text("✓", color = dev.raven.tv.ui.theme.accentText()) }) else null,
        )
    }
    Text(stringResource(if (fromHousehold) R.string.subtitle_look_household else R.string.subtitle_look_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    // The show's colour, for the smart look: each press steps to the next (From the artwork first).
    if (onAccent != null && look == dev.raven.core.playback.SubtitleLook.SMART) {
        val choices = listOf<dev.raven.core.playback.SubtitleAccent?>(null) + dev.raven.core.playback.SubtitleAccent.entries
        val now = dev.raven.core.playback.SubtitleAccent.of(accent)
        androidx.tv.material3.ListItem(
            selected = false,
            onClick = { onAccent(choices[(choices.indexOf(now) + 1).mod(choices.size)]?.argb) },
            headlineContent = { Text(stringResource(R.string.subtitle_accent_title)) },
            supportingContent = { Text(stringResource(R.string.subtitle_accent_note)) },
            leadingContent = { AccentSwatch(now) },
            trailingContent = { Text(accentName(now) + "  ›", color = dev.raven.tv.ui.theme.accentText()) },
        )
    }
    if (onSave != null) {
        dev.raven.tv.ui.theme.OutlinedButton(enabled = saving == null || saving == savedText, onClick = {
            saving = savingText
            scope.launch { saving = runCatching { onSave() }.fold({ savedText }, { it.said() ?: "" }) }
        }) { Text(stringResource(R.string.subtitle_look_save)) }
        Text(saving ?: stringResource(R.string.subtitle_look_save_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A round sample of a show's subtitle colour (the artwork's as a two-colour stand-in). */
@Composable
private fun AccentSwatch(accent: dev.raven.core.playback.SubtitleAccent?) {
    val shape = androidx.compose.foundation.shape.CircleShape
    Box(
        Modifier.size(28.dp).clip(shape).background(
            if (accent == null) androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFFFFE9B0), Color(0xFF8CCBFF)))
            else androidx.compose.ui.graphics.SolidColor(Color(accent.argb.toInt())),
        ),
    )
}

/** A subtitle colour's name, from the strings file. */
@Composable
internal fun accentName(accent: dev.raven.core.playback.SubtitleAccent?): String = stringResource(
    when (accent) {
        null -> R.string.subtitle_accent_auto
        dev.raven.core.playback.SubtitleAccent.AMBER -> R.string.subtitle_accent_amber
        dev.raven.core.playback.SubtitleAccent.EMBER -> R.string.subtitle_accent_ember
        dev.raven.core.playback.SubtitleAccent.ROSE -> R.string.subtitle_accent_rose
        dev.raven.core.playback.SubtitleAccent.VIOLET -> R.string.subtitle_accent_violet
        dev.raven.core.playback.SubtitleAccent.SKY -> R.string.subtitle_accent_sky
        dev.raven.core.playback.SubtitleAccent.TEAL -> R.string.subtitle_accent_teal
        dev.raven.core.playback.SubtitleAccent.GREEN -> R.string.subtitle_accent_green
        dev.raven.core.playback.SubtitleAccent.IVORY -> R.string.subtitle_accent_ivory
    },
)

/** The [TitleStrip] label of a title's extras. */
internal const val EXTRAS = "Extras"

/**
 * The Settings tab's state for this playback: what's on in [session], the defaults from the device's
 * own settings, and the pages of their own (speakers, second subtitles, finding subtitles).
 * Changes are for this playback; "Make default" writes them to the device's settings.
 */
@Composable
internal fun rememberPlayerChoices(
    session: dev.raven.android.playback.PlaybackSession,
    settings: dev.raven.core.playback.PlaybackSettingsRepository,
    repository: dev.raven.core.MediaServer,
    sleepAt: Long?,
    sleepAtEnd: Boolean,
    onSleep: (Long?, Boolean) -> Unit,
    onDone: () -> Unit,
    /** This playback's refresh-rate choice (null: the device's own) and how to change it. */
    frameRate: dev.raven.core.playback.FrameRateMatch? = null,
    onFrameRate: (dev.raven.core.playback.FrameRateMatch) -> Unit = {},
    /** The TV's refresh rate now (null: unknown). */
    displayHz: Float? = null,
    /** Save as a track (admins with the Companion's track fixes): writes this title's subtitles in the smart look beside the video. */
    onSaveStyled: (suspend () -> Unit)? = null,
    /** Keeps the quality chosen here while the player is open; null: no choice (a test play, "Watch from here"). */
    app: dev.raven.android.AppContainer? = null,
): PlayerChoices {
    val scope = rememberCoroutineScope()
    val saved by settings.settings.collectAsState(dev.raven.core.playback.PlaybackSettings())
    val speed by session.speed.collectAsState()
    val sound by session.soundMode.collectAsState()
    val offset by session.subtitleOffsetMs.collectAsState()
    val audioDelay by session.audioDelayMs.collectAsState()
    val output by session.soundOutput.collectAsState()
    val plan by session.plan.collectAsState()
    val second by session.secondSubtitle.collectAsState()
    val seconds = plan?.let { dev.raven.core.playback.SecondSubtitles.choices(it.source, it.subtitleIndex) }.orEmpty()
    val speakersPage = stringResource(R.string.more_sheet_page_speakers)
    val secondSubtitlesPage = stringResource(R.string.more_sheet_page_second_subtitles)
    val findSubtitlesPage = stringResource(R.string.more_sheet_page_find_subtitles)
    val lookPage = stringResource(R.string.subtitle_look_page)
    val look by session.subtitleLook.collectAsState()
    val accent by session.subtitleAccent.collectAsState()
    val fromHousehold by session.lookFromHousehold.collectAsState()
    val subtitleOn = plan?.let { p -> p.source.streams.any { it.kind == dev.raven.core.model.StreamKind.SUBTITLE && it.index == p.subtitleIndex } } == true
    val plainText = plan?.let { p -> p.source.streams.firstOrNull { it.kind == dev.raven.core.model.StreamKind.SUBTITLE && it.index == p.subtitleIndex } }
        ?.let { dev.raven.core.playback.isPlainTextSubtitle(it.codec) } == true
    val pages = buildList<Pair<String, @Composable (() -> Unit) -> Unit>> {
        if (output?.stereoOnly == false) add(speakersPage to { _ -> SpeakersSettings(saved, output) { f -> scope.launch { settings.update(f) } } })
        if (seconds.isNotEmpty()) add(secondSubtitlesPage to { _ ->
            Text(stringResource(R.string.more_sheet_second_subtitles_title), style = MaterialTheme.typography.titleSmall)
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = second == null, onClick = { session.setSecondSubtitle(null) }) { Text(stringResource(R.string.more_sheet_off)) }
                seconds.forEach { c -> FilterChip(selected = second?.index == c.index, onClick = { session.setSecondSubtitle(c.index) }) { Text(trackTitle(c) + (trackDetail(c)?.let { " · $it" } ?: "")) } }
            }
        })
        if (subtitleOn) add(lookPage to { _ -> SubtitleLookPage(look, session::chooseSubtitleLook, onSaveStyled.takeIf { plainText && look != dev.raven.core.playback.SubtitleLook.FILE && look != dev.raven.core.playback.SubtitleLook.MINE }, accent, session::chooseSubtitleAccent, fromHousehold) })
        add(findSubtitlesPage to { back -> SubtitleSearch(repository, session, onDone = { lang -> session.reloadWithNewSubtitle(lang); onDone() }, onBack = back) })
    }
    val quality = app?.let { a ->
        val chosen by a.playerQuality.collectAsState()
        val runtimeMs = session.item.collectAsState().value?.runtimeMs
        plan?.let { p ->
            dev.raven.core.playback.PlayerQuality.offered(p, runtimeMs, chosen).takeIf { it.isNotEmpty() }?.let { offered ->
                QualityChoice(dev.raven.core.playback.PlayerQuality.now(p), offered, chosen) { q -> if (q != chosen) { a.choosePlayerQuality(q); session.qualityChosen() } }
            }
        }
    }
    return PlayerChoices(
        quality = quality,
        speed = speed,
        onSpeed = session::setSpeed,
        sound = sound,
        defaultSound = saved.soundMode,
        onSound = session::setSoundMode,
        onSoundAsDefault = { scope.launch { settings.update { it.withSoundMode(sound) } } },
        sleepAt = sleepAt,
        sleepAtEnd = sleepAtEnd,
        onSleep = onSleep,
        subtitleOffsetMs = offset,
        onSubtitleOffset = session::setSubtitleOffset,
        audioDelayMs = audioDelay,
        defaultAudioDelayMs = saved.audioDelayMs,
        onAudioDelay = { session.setAudioDelay(it) },
        onAudioDelayAsDefault = { scope.launch { settings.update { it.copy(audioDelayMs = audioDelay) } } },
        frameRate = frameRate ?: saved.frameRateMatch,
        defaultFrameRate = saved.frameRateMatch,
        onFrameRate = onFrameRate,
        onFrameRateAsDefault = { val m = frameRate ?: saved.frameRateMatch; scope.launch { settings.update { it.copy(frameRateMatch = m) } } },
        refreshNote = refreshNote(session.videoFrameRate.collectAsState().value, displayHz),
        pages = pages,
    )
}

/** "23.976 fps at 59.94 Hz: slight judder" and the like, for the Refresh rate line. */
@Composable
internal fun refreshNote(fps: Float?, hz: Float?): String? {
    if (fps == null || hz == null) return null
    fun f(v: Float) = if (v % 1f == 0f) v.toInt().toString() else "%.3f".format(v).trimEnd('0').trimEnd('.')
    val what = when (dev.raven.core.playback.DisplayModes.cadence(fps, hz)) {
        dev.raven.core.playback.DisplayModes.Cadence.EXACT -> R.string.more_sheet_refresh_smooth
        dev.raven.core.playback.DisplayModes.Cadence.NEAR -> R.string.more_sheet_refresh_nearly_smooth
        dev.raven.core.playback.DisplayModes.Cadence.JUDDER -> R.string.more_sheet_refresh_judder
        dev.raven.core.playback.DisplayModes.Cadence.UNKNOWN -> return null
    }
    return stringResource(what, f(fps), f(hz))
}

