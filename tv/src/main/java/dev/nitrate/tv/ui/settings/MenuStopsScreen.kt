package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.MenuStops
import dev.nitrate.core.pages.TvMenuStyle
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.home.DialFace
import dev.nitrate.tv.ui.home.MenuActions
import dev.nitrate.tv.ui.home.MenuCatalog
import dev.nitrate.tv.ui.home.menuCatalog
import dev.nitrate.tv.ui.pages.rememberCustomPages
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/** Where a slot is, in words: "Ring 2, left" on the dial, "Stop 3" otherwise. */
internal fun spotName(res: android.content.res.Resources, index: Int, dial: Boolean): String =
    if (dial) res.getString(SpokeNames[index % MenuStops.SPOKES], index / MenuStops.SPOKES + 1)
    else res.getString(R.string.menu_spot_stop, index + 1)

/** One whole sentence per spoke, so each language can order the ring and the direction its own way. */
private val SpokeNames = listOf(R.string.menu_spot_ring_up, R.string.menu_spot_ring_right, R.string.menu_spot_ring_down, R.string.menu_spot_ring_left)

/**
 * Arranging the menu: choose a spot, then what goes there. The dial is arranged on a picture of
 * the dial (D-pad around it, OK on a spot); the rail and bars as a numbered list. Choosing a stop
 * that's already somewhere moves it, and whatever was in the spot takes its old place.
 */
@Composable
fun MenuStopsScreen(container: AppContainer) {
    // The stored settings (not a page's view of them), since they're saved back.
    val prefs = dev.nitrate.tv.ui.pages.rememberStoredPrefs(container)
    val scope = rememberCoroutineScope()
    val libraries = dev.nitrate.tv.ui.home.rememberLibraries(container)
    val pages = rememberCustomPages(container)
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    val catalog = remember(libraries, pages, prefs.menuPlaylists) { menuCatalog(resources, libraries, pages, MenuActions(), current = "", playlists = prefs.menuPlaylists) }
    MenuStopsEditor(prefs, catalog) { change ->
        val user = container.server.userId ?: return@MenuStopsEditor
        scope.launch { container.displaySettings.savePrefs(user, change(prefs)) }
    }
}

@Composable
internal fun MenuStopsEditor(prefs: DisplayPrefs, catalog: MenuCatalog, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    val dial = prefs.tvMenu == TvMenuStyle.RADIAL
    val available = catalog.available(prefs)
    val lookup: (String) -> dev.nitrate.tv.ui.home.NavEntry? = { catalog.entry(it, prefs) }
    val slots = MenuStops.arrange(prefs.tvDialStops, available, catalog.defaults)
    fun saveDial(next: List<String?>?) = update { p -> p.copy(tvDialStops = next) }
    var picking by remember { mutableStateOf<Int?>(null) }
    var placesOpen by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }

    val intro: @Composable () -> Unit = {
        Text(stringResource(R.string.menu_stops_title), style = MaterialTheme.typography.headlineMedium)
        Text(
            dev.nitrate.tv.ui.pages.menuKindName(prefs.tvMenu),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (dial) OutlinedButton(onClick = { placesOpen = true }) { Text(stringResource(R.string.menu_stops_places)) }
            OutlinedButton(onClick = { update { p -> if (dial) p.copy(tvDialStops = null) else p.copy(tvMenuStops = null, tvMoreStops = null) } }) { Text(stringResource(R.string.menu_stops_reset)) }
        }
    }
    if (dial) {
        // Words on the left, the dial filling the right.
        Row(Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 32.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { intro() }
            DialEditor(slots, lookup, Modifier.weight(1f).fillMaxSize(), first) { picking = it }
        }
    } else {
        Column(Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            intro()
            StopsList(prefs, catalog, canMove = true, first = first, update = update, modifier = Modifier.weight(1f))
        }
    }
    // The list's items are composed a frame later: ask until the first one has it.
    LaunchedEffect(Unit) { repeat(20) { if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(32) } }

    if (placesOpen) dev.nitrate.tv.ui.lists.TvPanel({ placesOpen = false }, width = 620) {
        val panelFirst = remember { FocusRequester() }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.menu_stops_places), style = MaterialTheme.typography.headlineSmall)
            StopsList(prefs, catalog, canMove = false, first = panelFirst, update = update, modifier = Modifier.weight(1f))
        }
        LaunchedEffect(Unit) { repeat(20) { if (runCatching { panelFirst.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(32) } }
    }
    picking?.let { index ->
        StopPicker(
            title = spotName(androidx.compose.ui.platform.LocalContext.current.resources, index, true),
            current = slots.getOrNull(index),
            slots = slots,
            dial = true,
            entries = (catalog.entries.keys + prefs.tvMenuGroups.map { MenuStops.group(it.id) }).filter { prefs.tvMenuGroups.none { g -> it in g.stops } }.mapNotNull(lookup),
            onPick = { id -> saveDial(MenuStops.place(slots, index, id)); picking = null },
            onClear = { saveDial(MenuStops.remove(slots, index)); picking = null },
            onDismiss = { picking = null },
        )
    }
}

/**
 * The menu's stops by where they are: group suggestions first ("Make “Anime”"), then In the menu (in
 * order), In More and Hidden. A stop opens its choices: move it (rail and bar), put it in the menu,
 * in More or hide it, and for a group rename it, change its libraries or split it up.
 */
@Composable
private fun StopsList(
    prefs: DisplayPrefs,
    catalog: MenuCatalog,
    canMove: Boolean,
    first: FocusRequester,
    update: ((DisplayPrefs) -> DisplayPrefs) -> Unit,
    modifier: Modifier,
) {
    val available = catalog.available(prefs)
    // As the menu has them: stops new since it was arranged (a library added, Playlists) in their default places.
    val arranged = catalog.arranged(prefs)
    val more = catalog.moreArranged(prefs)
    // The overlay and the rail: Search, Settings and Switch user are in the profile corner, not offered here.
    val notShown = if (prefs.tvMenu.cornerStops) MenuStops.IN_CORNER else emptySet()
    val shown = MenuStops.shownIn(dev.nitrate.core.pages.MenuLayout.main(arranged, prefs.tvMenuGroups, more), prefs.tvMenu).filter { it != MenuStops.MORE }
    val members = prefs.tvMenuGroups.flatMap { it.stops }.toSet()
    val hidden = available.filter { it !in shown && it !in more && it !in members && it != MenuStops.MORE && it !in notShown }
    val libraries = catalog.entries.filterKeys { it.startsWith("library:") }.mapValues { it.value.label }
    val suggestions = dev.nitrate.core.pages.MenuGroups.suggest(libraries, prefs.tvMenuGroups, prefs.tvGroupSuggestionsDismissed)
    var choosing by remember { mutableStateOf<String?>(null) }
    val inMenuTitle = stringResource(R.string.menu_stops_section_menu)
    val inMoreTitle = stringResource(R.string.menu_stops_section_more)
    val hiddenTitle = stringResource(R.string.menu_stops_section_hidden)
    // The first suggestion takes focus, else the menu's first stop (fixed, so items composed again keep it).
    fun takeFirst(isFirst: Boolean): Modifier = if (isFirst) Modifier.focusRequester(first) else Modifier

    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        suggestions.forEach { s ->
            item(key = "suggest-${s.key}") {
                Row(Modifier.widthIn(max = 760.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.menu_stops_create_suggested, s.name), style = MaterialTheme.typography.titleMedium)
                        Text(s.stops.mapNotNull(libraries::get).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    dev.nitrate.tv.ui.theme.Button(onClick = { update { p -> dev.nitrate.core.pages.MenuGroups.make(p, s.name, s.stops, arranged) } }, modifier = takeFirst(s == suggestions.first())) { Text(stringResource(R.string.menu_stops_create_group)) }
                    OutlinedButton(onClick = { update { p -> p.copy(tvGroupSuggestionsDismissed = p.tvGroupSuggestionsDismissed + s.key) } }) { Text(stringResource(R.string.menu_stops_not_now)) }
                }
            }
        }
        fun section(title: String, ids: List<String>, numbered: Boolean) {
            if (ids.isEmpty()) return
            item(key = "h-$title") { Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) }
            itemsIndexed(ids, key = { _, id -> "$title/$id" }) { i, id ->
                val entry = catalog.entry(id, prefs) ?: return@itemsIndexed
                ListItem(
                    selected = false,
                    onClick = { choosing = id },
                    leadingContent = { Icon(entry.icon, contentDescription = null) },
                    headlineContent = { Text((if (numbered) "${i + 1}.  " else "") + entry.label) },
                    supportingContent = if (entry.children.isNotEmpty()) ({ Text(stringResource(R.string.menu_stops_group_members, entry.children.joinToString(", ") { it.label })) }) else null,
                    trailingContent = { Text(stringResource(R.string.menu_stops_change), color = dev.nitrate.tv.ui.theme.accentText()) },
                    modifier = Modifier.widthIn(max = 760.dp).then(takeFirst(i == 0 && title == inMenuTitle && suggestions.isEmpty())),
                )
            }
        }
        section(inMenuTitle, shown, numbered = true)
        section(inMoreTitle, more.filter { it !in notShown }, numbered = false)
        section(hiddenTitle, hidden, numbered = false)
    }

    choosing?.let { id ->
        StopChoices(
            id, prefs, catalog, arranged, more, shown, canMove, update, notShown,
            onDismiss = { choosing = null },
        )
    }
}

/** One stop's choices: move it, where it goes, and for a group its name, libraries or splitting it up. */
@Composable
private fun StopChoices(
    id: String,
    prefs: DisplayPrefs,
    catalog: MenuCatalog,
    arranged: List<String>,
    more: List<String>,
    shown: List<String>,
    canMove: Boolean,
    update: ((DisplayPrefs) -> DisplayPrefs) -> Unit,
    notShown: Set<String>,
    onDismiss: () -> Unit,
) {
    val entry = catalog.entry(id, prefs) ?: return
    val group = prefs.tvMenuGroups.firstOrNull { MenuStops.group(it.id) == id }
    val place = dev.nitrate.core.pages.MenuLayout.placeOf(id, shown, more)
    var renaming by remember { mutableStateOf(false) }
    var members by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    if (renaming && group != null) {
        var name by remember { mutableStateOf(group.name) }
        dev.nitrate.tv.ui.lists.TvDialog({ renaming = false }) {
            Text(stringResource(R.string.menu_stops_rename_title, group.name), style = MaterialTheme.typography.headlineSmall)
            dev.nitrate.tv.ui.components.TvTextField(name, { name = it }, placeholder = stringResource(R.string.menu_stops_name))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                dev.nitrate.tv.ui.theme.Button(enabled = name.isNotBlank(), onClick = { update { p -> dev.nitrate.core.pages.MenuGroups.rename(p, group.id, name.trim()) }; renaming = false }) { Text(stringResource(R.string.menu_stops_save)) }
                OutlinedButton(onClick = { renaming = false }) { Text(stringResource(R.string.menu_stops_cancel)) }
            }
        }
        return
    }
    if (members && group != null) {
        val libraryIds = catalog.entries.keys.filter { it.startsWith("library:") }
        val inner = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ members = false }) {
            Text(stringResource(R.string.menu_stops_libraries_title, group.name), style = MaterialTheme.typography.headlineSmall)
            libraryIds.forEachIndexed { i, lib ->
                val on = lib in group.stops
                ListItem(
                    selected = on,
                    onClick = { update { p -> dev.nitrate.core.pages.MenuGroups.setStops(p, group.id, if (on) group.stops - lib else group.stops + lib) } },
                    headlineContent = { Text(catalog.entries[lib]?.label.orEmpty()) },
                    trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
                    modifier = if (i == 0) Modifier.focusRequester(inner) else Modifier,
                )
            }
            OutlinedButton(onClick = { members = false }) { Text(stringResource(R.string.menu_stops_done)) }
        }
        LaunchedEffect(Unit) { runCatching { inner.requestFocus() } }
        return
    }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss) {
        Text(entry.label, style = MaterialTheme.typography.headlineSmall)
        val fixed = id in dev.nitrate.core.pages.MenuLayout.NEVER_MORE
        var firstUsed = false
        fun takeFirst(): Modifier = if (!firstUsed) { firstUsed = true; Modifier.focusRequester(first) } else Modifier
        if (canMove && place == dev.nitrate.core.pages.StopPlace.MENU) {
            val at = shown.indexOf(id)
            if (at > 0) ListItem(selected = false, onClick = { update { p -> p.copy(tvMenuStops = dev.nitrate.core.pages.MenuLayout.move(arranged, p.tvMenuGroups, more, id, -1, notShown)) } }, headlineContent = { Text(stringResource(R.string.menu_stops_move_up)) }, modifier = takeFirst())
            if (at in 0 until shown.lastIndex) ListItem(selected = false, onClick = { update { p -> p.copy(tvMenuStops = dev.nitrate.core.pages.MenuLayout.move(arranged, p.tvMenuGroups, more, id, +1, notShown)) } }, headlineContent = { Text(stringResource(R.string.menu_stops_move_down)) }, modifier = takeFirst())
        }
        if (fixed) Text(stringResource(R.string.menu_stops_always_fixed), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else dev.nitrate.core.pages.StopPlace.entries.forEach { p ->
            ListItem(
                selected = p == place,
                onClick = { update { prefs2 -> dev.nitrate.core.pages.MenuLayout.setPlace(prefs2, id, p, arranged, more) }; onDismiss() },
                headlineContent = { Text(p.label.text()) },
                supportingContent = {
                    Text(
                        when (p) {
                            dev.nitrate.core.pages.StopPlace.MENU -> stringResource(R.string.menu_stops_place_menu)
                            dev.nitrate.core.pages.StopPlace.MORE -> stringResource(R.string.menu_stops_place_more)
                            dev.nitrate.core.pages.StopPlace.HIDDEN -> stringResource(R.string.menu_stops_place_hidden)
                        },
                    )
                },
                trailingContent = { if (p == place) Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) },
                modifier = takeFirst(),
            )
        }
        if (id.startsWith("playlist:")) {
            val playlistId = id.removePrefix("playlist:")
            ListItem(
                selected = false,
                onClick = { update { p -> p.copy(menuPlaylists = p.menuPlaylists - playlistId, tvMenuStops = p.tvMenuStops?.minus(id), tvMoreStops = p.tvMoreStops?.minus(id)) }; onDismiss() },
                headlineContent = { Text(stringResource(R.string.menu_stops_remove_from_menu)) },
            )
        }
        if (group != null) {
            ListItem(selected = false, onClick = { renaming = true }, headlineContent = { Text(stringResource(R.string.menu_stops_rename)) })
            ListItem(selected = false, onClick = { members = true }, headlineContent = { Text(stringResource(R.string.menu_stops_change_libraries)) }, supportingContent = { Text(entry.children.joinToString(", ") { it.label }) })
            ListItem(selected = false, onClick = { update { p -> dev.nitrate.core.pages.MenuGroups.split(p, group.id) }; onDismiss() }, headlineContent = { Text(stringResource(R.string.menu_stops_ungroup)) })
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** The dial with every spot visible (empty ones as +), one more ring than is used. */
@Composable
private fun DialEditor(slots: List<String?>, lookup: (String) -> dev.nitrate.tv.ui.home.NavEntry?, modifier: Modifier, focus: FocusRequester, onPick: (Int) -> Unit) {
    val rings = maxOf(2, (slots.size + MenuStops.SPOKES - 1) / MenuStops.SPOKES + 1)
    var at by remember { mutableStateOf(0 to 0) }
    var focused by remember { mutableStateOf(false) }
    fun idAt(spoke: Int, ring: Int) = slots.getOrNull(ring * MenuStops.SPOKES + spoke)
    val selected = idAt(at.first, at.second)?.let(lookup)
    DialFace(
        rings = rings,
        stop = { s, r -> idAt(s, r)?.let(lookup) },
        at = at.takeIf { focused },
        centre = "${spotName(androidx.compose.ui.platform.LocalContext.current.resources, at.second * MenuStops.SPOKES + at.first, true)}\n${selected?.label ?: stringResource(R.string.menu_stops_empty)}",
        showEmpty = true,
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.4f), androidx.tv.material3.MaterialTheme.shapes.large)
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                val dir = listOf(Key.DirectionUp, Key.DirectionRight, Key.DirectionDown, Key.DirectionLeft).indexOf(e.key)
                when {
                    dir >= 0 -> {
                        val (s, r) = at
                        // Left from the outermost left spot leaves the dial (for Reset).
                        if (dir == 3 && s == 3 && r == rings - 1) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyDown) at = when {
                            dir == s -> s to minOf(r + 1, rings - 1)
                            dir == (s + 2) % 4 -> if (r > 0) s to r - 1 else dir to 0
                            else -> dir to r
                        }
                        true
                    }
                    e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter -> {
                        if (e.type == KeyEventType.KeyUp) onPick(at.second * MenuStops.SPOKES + at.first)
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    )
}

/** What can go in a spot: every stop (saying where it is now), or nothing. */
@Composable
private fun StopPicker(
    title: String,
    current: String?,
    slots: List<String?>,
    dial: Boolean,
    entries: List<dev.nitrate.tv.ui.home.NavEntry>,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvPanel(onDismiss, width = 520) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.menu_stops_choose_here), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.padding(top = 8.dp)) {
                items(entries, key = { it.id }) { entry ->
                    val where = slots.indexOf(entry.id)
                    ListItem(
                        selected = entry.id == current,
                        onClick = { onPick(entry.id) },
                        leadingContent = { Icon(entry.icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
                        headlineContent = { Text(entry.label) },
                        supportingContent = {
                            Text(
                                when {
                                    entry.id == current -> stringResource(R.string.menu_stops_here_now)
                                    where >= 0 -> stringResource(R.string.menu_stops_will_move, spotName(androidx.compose.ui.platform.LocalContext.current.resources, where, dial))
                                    entry.id == MenuStops.SETTINGS -> stringResource(R.string.menu_stops_always)
                                    else -> stringResource(R.string.menu_stops_not_in_menu)
                                },
                            )
                        },
                        modifier = if (entry.id == (current ?: entries.firstOrNull()?.id)) Modifier.focusRequester(first) else Modifier,
                    )
                }
                if (current != null && current != MenuStops.SETTINGS) {
                    item {
                        ListItem(
                            selected = false,
                            onClick = onClear,
                            headlineContent = { Text(if (dial) stringResource(R.string.menu_stops_leave_empty) else stringResource(R.string.menu_stops_remove_from_menu)) },
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}
