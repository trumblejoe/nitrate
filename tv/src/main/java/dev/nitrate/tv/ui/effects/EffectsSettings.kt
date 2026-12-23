package dev.nitrate.tv.ui.effects

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.effects.Day
import dev.nitrate.core.effects.EffectsPrefs
import dev.nitrate.core.effects.Occasion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import dev.nitrate.core.effects.Occasions
import dev.nitrate.core.effects.OccasionDates
import dev.nitrate.core.effects.MonthDay
import dev.nitrate.core.effects.PageTheme
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import kotlinx.coroutines.launch

private val Padding = 58.dp
@Composable
internal fun Day.short() = stringResource(R.string.effects_settings_day, day, stringArrayResource(R.array.effects_settings_months_short)[month - 1])

/** When [o] is next on, from [today]: "On now" or its first day. */
@Composable
internal fun whenNext(o: Occasion, today: Day, dates: OccasionDates? = null): String {
    val next = Occasions.next(o, today, dates)
    return if (next == today) stringResource(R.string.effects_settings_on_now) else stringResource(R.string.effects_settings_next, next.short())
}

/** "18 Dec – 26 Dec" (or one day). */
@Composable
internal fun spanText(span: Pair<Day, Day>) = if (span.first == span.second) span.first.short() else "${span.first.short()} – ${span.second.short()}"

/**
 * Settings → Display → Effects: every effect on or off, Reduce motion, how much, and the calendar's
 * occasions (each with its next date and a preview). Page themes are chosen per page (Pages), card
 * effects per row (the row's settings).
 */
@Composable
fun EffectsSettingsScreen(container: AppContainer) {
    val prefs = LocalDisplayPrefs.current
    val fx = prefs.effects
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    val user = container.server.userId
    val profileName by remember(user) { user?.let { container.displaySettings.activeProfileName(it) } ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsState(null)
    fun update(change: (EffectsPrefs) -> EffectsPrefs) {
        val u = container.server.userId ?: return
        scope.launch { container.displaySettings.savePrefs(u, prefs.copy(effects = change(prefs.effects))) }
    }
    val today = remember { todayDay() }
    var previewing by remember { mutableStateOf<Pair<PageTheme?, Occasion?>?>(null) }
    var everyTheme by remember { mutableStateOf(false) }
    var editingDates by remember { mutableStateOf<Occasion?>(null) }

    @Composable
    fun Toggle(label: String, detail: String?, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, flip: () -> Unit) = ListItem(
        selected = false, onClick = flip, enabled = enabled,
        headlineContent = { Text(label) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
        modifier = modifier,
    )

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = Padding, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.effects_settings_title), style = MaterialTheme.typography.displaySmall)
                dev.nitrate.tv.ui.settings.ScopeTag(dev.nitrate.core.settings.SettingScope.PROFILE, profileName)
            }
        }
        item { Toggle(stringResource(R.string.effects_settings_effects), null, fx.on, Modifier.focusRequester(first)) { update { it.copy(on = !it.on) } } }
        item { Toggle(stringResource(R.string.effects_settings_reduce_motion), null, fx.reduceMotion, enabled = fx.on) { update { it.copy(reduceMotion = !it.reduceMotion) } } }
        item {
            ListItem(
                selected = false, enabled = fx.on,
                onClick = { update { it.copy(intensity = it.intensity.cycle()) } },
                headlineContent = { Text(stringResource(R.string.effects_settings_amount)) },
                trailingContent = { Text("${fx.intensity.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        item {
            Text(stringResource(R.string.effects_settings_occasions), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
        }
        item { Toggle(stringResource(R.string.effects_settings_seasonal), null, fx.seasonal, enabled = fx.on) { update { it.copy(seasonal = !it.seasonal) } } }
        items(Occasion.entries, key = { it.name }) { o ->
            val dates = fx.datesOf(o)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ListItem(
                    selected = false, enabled = fx.on && fx.seasonal,
                    onClick = { update { it.with(o, !it.isOn(o)) } },
                    headlineContent = { Text(o.label.text()) },
                    // The dates it falls on (the user's own, when set) and what it shows.
                    supportingContent = {
                        Text(
                            if (dates == null) "${o.detail.text()} · ${whenNext(o, today, dates)}"
                            else stringResource(R.string.effects_settings_your_dates_line, spanText(Occasions.current(o, today, dates)), o.look, whenNext(o, today, dates)),
                        )
                    },
                    trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = fx.isOn(o), onCheckedChange = null) },
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { editingDates = o }) { Text(stringResource(R.string.effects_settings_dates)) }
                OutlinedButton(onClick = { previewing = null to o }) { Text(stringResource(R.string.effects_settings_preview)) }
            }
        }
        item {
            Text(stringResource(R.string.effects_settings_page_themes), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
        }
        val themes = dev.nitrate.core.pages.shortList(PageTheme.entries, PageTheme.RECOMMENDED, null, everyTheme).filter { it != PageTheme.NONE }
        itemsIndexed(themes, key = { _, t -> "theme-" + t.name }) { i, t ->
            // The first theme More adds takes the focus the button had.
            val added = remember { FocusRequester() }
            val firstAdded = everyTheme && i == PageTheme.RECOMMENDED.size - 1
            if (firstAdded) LaunchedEffect(Unit) { kotlinx.coroutines.android.awaitFrame(); runCatching { added.requestFocus() } }
            ListItem(
                modifier = if (firstAdded) Modifier.focusRequester(added) else Modifier,
                selected = false,
                onClick = { previewing = t to null },
                headlineContent = { Text(t.label.text()) },
                supportingContent = { Text(t.detail.text()) },
                trailingContent = { Text(stringResource(R.string.effects_settings_preview_more), color = dev.nitrate.tv.ui.theme.accentText()) },
            )
        }
        if (!everyTheme) item(key = "themes-more") {
            ListItem(selected = false, onClick = { everyTheme = true }, headlineContent = { Text(stringResource(R.string.effects_settings_more_themes)) })
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    previewing?.let { (theme, occasion) ->
        EffectPreview(theme, occasion, fx, onDismiss = { previewing = null })
    }
    editingDates?.let { o ->
        OccasionDatesDialog(o, fx.datesOf(o), today, onSave = { d -> update { it.withDates(o, d) }; editingDates = null }, onDismiss = { editingDates = null })
    }
}

/**
 * When an occasion shows: its usual dates (moving ones included: Easter, Thanksgiving, Labor Day),
 * started earlier or ended later by some days, or the user's own dates every year (which may run on
 * past New Year). Shows the dates it'll actually cover next as the choices change.
 */
@Composable
internal fun OccasionDatesDialog(o: Occasion, current: OccasionDates?, today: Day, onSave: (OccasionDates?) -> Unit, onDismiss: () -> Unit) {
    val usualSpan = remember(o) { Occasions.current(o, today) }
    var own by remember { mutableStateOf(current?.own == true) }
    var earlier by remember { mutableStateOf(current?.takeIf { !it.own }?.earlier ?: 0) }
    var later by remember { mutableStateOf(current?.takeIf { !it.own }?.later ?: 0) }
    var from by remember { mutableStateOf(current?.from ?: usualSpan.first.monthDay) }
    var to by remember { mutableStateOf(current?.to ?: usualSpan.second.monthDay) }
    val chosen = if (own) OccasionDates(from, to) else OccasionDates(earlier = earlier, later = later)
    val first = remember { FocusRequester() }
    val res = LocalContext.current.resources
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss, width = 720) {
        Text(stringResource(R.string.effects_settings_dates_title, o.label.text()), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.effects_settings_usually, o.usual.text()), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            androidx.tv.material3.FilterChip(selected = !own, onClick = { own = false }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.effects_settings_usual_dates)) }
            androidx.tv.material3.FilterChip(selected = own, onClick = { own = true }) { Text(stringResource(R.string.effects_settings_own_dates)) }
        }
        if (own) {
            DayStepper(stringResource(R.string.effects_settings_from), from) { from = it }
            DayStepper(stringResource(R.string.effects_settings_to), to) { to = it }
            if (to.let { t -> Day(2001, t.month, t.day.coerceAtMost(28)) < Day(2001, from.month, from.day.coerceAtMost(28)) }) {
                Text(stringResource(R.string.effects_settings_past_new_year), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            CountStepper(stringResource(R.string.effects_settings_start_earlier), earlier, { res.getQuantityString(R.plurals.effects_settings_days_before, it, it) }) { earlier = it }
            CountStepper(stringResource(R.string.effects_settings_end_later), later, { res.getQuantityString(R.plurals.effects_settings_days_after, it, it) }) { later = it }
        }
        Text(stringResource(R.string.effects_settings_covers, spanText(Occasions.current(o, today, chosen))), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            dev.nitrate.tv.ui.theme.Button(onClick = { onSave(chosen) }) { Text(stringResource(R.string.effects_settings_save)) }
            if (current != null) OutlinedButton(onClick = { onSave(null) }) { Text(stringResource(R.string.effects_settings_back_to_usual)) }
            OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.effects_settings_cancel)) }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** "From  « ‹ 18 Dec › »": a day of the year stepped by days (‹ ›) or months (« »). */
@Composable
private fun DayStepper(label: String, value: MonthDay, onChange: (MonthDay) -> Unit) {
    val months = stringArrayResource(R.array.effects_settings_months)
    val monthEarlier = stringResource(R.string.effects_settings_month_earlier, label)
    val dayEarlier = stringResource(R.string.effects_settings_day_earlier, label)
    val dayLater = stringResource(R.string.effects_settings_day_later, label)
    val monthLater = stringResource(R.string.effects_settings_month_later, label)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(110.dp))
        OutlinedButton(onClick = { onChange(value.plusMonths(-1)) }) { Text("«", modifier = Modifier.semantics { contentDescription = monthEarlier }) }
        OutlinedButton(onClick = { onChange(value.plus(-1)) }) { Text("‹", modifier = Modifier.semantics { contentDescription = dayEarlier }) }
        Text(stringResource(R.string.effects_settings_day, value.day, months[value.month - 1]), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(170.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        OutlinedButton(onClick = { onChange(value.plus(1)) }) { Text("›", modifier = Modifier.semantics { contentDescription = dayLater }) }
        OutlinedButton(onClick = { onChange(value.plusMonths(1)) }) { Text("»", modifier = Modifier.semantics { contentDescription = monthLater }) }
    }
}

/** "Start sooner  − 3 days before +": a count of days, 0 up to [OccasionDates.MAX_SHIFT]. */
@Composable
private fun CountStepper(label: String, value: Int, text: (Int) -> String, onChange: (Int) -> Unit) {
    val dayFewer = stringResource(R.string.effects_settings_day_fewer, label)
    val dayMore = stringResource(R.string.effects_settings_day_more, label)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(160.dp))
        OutlinedButton(onClick = { onChange((value - 1).coerceAtLeast(0)) }, enabled = value > 0) { Text("−", modifier = Modifier.semantics { contentDescription = dayFewer }) }
        Text(text(value), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(170.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        OutlinedButton(onClick = { onChange((value + 1).coerceAtMost(OccasionDates.MAX_SHIFT)) }, enabled = value < OccasionDates.MAX_SHIFT) { Text("+", modifier = Modifier.semantics { contentDescription = dayMore }) }
    }
}

/** A full-screen look at one theme or occasion over a stand-in page; any key closes it. */
@Composable
fun EffectPreview(theme: PageTheme?, occasion: Occasion?, prefs: EffectsPrefs, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        EffectStage(theme, occasion, prefs, onDismiss)
    }
}

/** A theme or occasion over a stand-in page, titled, with Close; [at] holds it at one moment (screenshots). */
@Composable
fun EffectStage(theme: PageTheme?, occasion: Occasion?, prefs: EffectsPrefs, onDismiss: () -> Unit, at: Float? = null) {
    val focus = remember { FocusRequester() }
    run {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1C2230), Color(0xFF0B0D12))))) {
            StandInPage()
            // Shown even when effects are off: that's what a preview is for.
            EffectsLayer(theme, occasion, prefs.copy(on = true, reduceMotion = false), at = at)
            Column(Modifier.align(Alignment.TopStart).padding(Padding)) {
                Text((occasion?.label ?: theme?.label)?.text().orEmpty(), style = MaterialTheme.typography.headlineMedium, color = Color.White)
                Text(stringResource(R.string.effects_settings_press_back), style = MaterialTheme.typography.bodyMedium, color = Color(0xCCFFFFFF))
            }
            // Top right, by the heading: verses and captions use the bottom of the screen.
            OutlinedButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(Padding).focusRequester(focus)) { Text(stringResource(R.string.effects_settings_close)) }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** Grey cards where a page's rows would be, so a preview shows how a theme sits over them. */
@Composable
private fun StandInPage() {
    Column(Modifier.fillMaxSize().padding(start = Padding, top = 200.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                repeat(7) {
                    Box(Modifier.width(100.dp).fillMaxHeight(0.36f).background(Color(0xFF2A3142), androidx.compose.foundation.shape.RoundedCornerShape(8.dp)))
                }
            }
        }
    }
}

/**
 * The page themes to pick from for one page, the focused one playing behind the list, so each can
 * be seen before it's chosen.
 */
@Composable
fun PageThemePicker(pageName: String, current: PageTheme, onPick: (PageTheme) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        PageThemeChoices(pageName, current, onPick)
    }
}

/** The picker's contents: the stand-in page with the focused theme playing, and the list of themes. */
@Composable
internal fun PageThemeChoices(pageName: String, current: PageTheme, onPick: (PageTheme) -> Unit) {
    val prefs = LocalDisplayPrefs.current
    var focused by remember { mutableStateOf(current) }
    val focus = remember { FocusRequester() }
    var focusTaken by remember { mutableStateOf(false) }
    // Open scrolled to the theme in use: the list only builds the rows on screen, and focus can only
    // go to a row that's built (themes far down the list used to leave the picker with no focus, so
    // nothing could be chosen until the page was set back to None).
    // The recommended few and the one in use; More themes puts the rest in its place.
    var everything by remember { mutableStateOf(false) }
    val themes = dev.nitrate.core.pages.shortList(PageTheme.entries, PageTheme.RECOMMENDED, current, everything)
    val currentIndex = remember { themes.indexOf(current) + 1 }
    val added = remember { FocusRequester() }
    val list = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1C2230), Color(0xFF0B0D12))))) {
        StandInPage()
        EffectsLayer(focused, null, prefs.effects.copy(on = true))
        LazyColumn(
            Modifier.align(Alignment.CenterEnd).width(400.dp).fillMaxHeight().background(Color(0xE6101218)),
            state = list,
            contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item { Text(stringResource(R.string.effects_settings_page_theme_title, pageName), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp)) }
            itemsIndexed(themes, key = { _, t -> t.name }) { i, t ->
                val firstAdded = everything && i == PageTheme.RECOMMENDED.size + (if (themes[PageTheme.RECOMMENDED.size] == current) 1 else 0)
                ListItem(
                    selected = t == current,
                    onClick = { onPick(t) },
                    headlineContent = { Text(t.label.text()) },
                    supportingContent = { Text(t.detail.text()) },
                    modifier = Modifier.onFocusChanged { if (it.isFocused) focused = t }
                        .then(if (t == current) Modifier.focusRequester(focus) else Modifier)
                        .then(if (firstAdded) Modifier.focusRequester(added) else Modifier),
                )
                // The first theme More adds takes the focus the button had.
                if (firstAdded) LaunchedEffect(Unit) { kotlinx.coroutines.android.awaitFrame(); runCatching { added.requestFocus() } }
                // The row in use takes focus itself once it's built and placed (asking from outside
                // the list could come before it exists, and that leaves the picker with no focus).
                if (t == current) LaunchedEffect(Unit) {
                    if (!focusTaken) { kotlinx.coroutines.android.awaitFrame(); runCatching { focus.requestFocus() }; focusTaken = true }
                }
            }
            if (!everything) item(key = "more") {
                ListItem(selected = false, onClick = { everything = true }, headlineContent = { Text(stringResource(R.string.effects_settings_more_themes)) })
            }
        }
    }
}

private inline fun <reified E : Enum<E>> E.cycle(): E = enumValues<E>().let { it[(ordinal + 1) % it.size] }

/** [prefs] with [page]'s theme set ([PageTheme.NONE] clears it). */
fun DisplayPrefs.withTheme(page: String, theme: PageTheme): DisplayPrefs =
    copy(pageThemes = if (theme == PageTheme.NONE) pageThemes - page else pageThemes + (page to theme))
